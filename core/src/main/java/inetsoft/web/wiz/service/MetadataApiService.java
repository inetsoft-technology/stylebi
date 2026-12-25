/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package inetsoft.web.wiz.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.jdbc.*;
import inetsoft.web.wiz.model.*;
import inetsoft.web.wiz.model.osi.*;
import inetsoft.web.wiz.request.GetDatabaseTableMetaRequest;
import inetsoft.uql.*;
import inetsoft.uql.path.XSelection;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.xmla.XMLADataSource;
import inetsoft.sree.security.IdentityID;
import inetsoft.util.Catalog;
import inetsoft.uql.erm.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.jdbc.util.JDBCUtil;
import inetsoft.uql.jdbc.util.SQLTypes;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.util.DefaultMetaDataProvider;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.util.XUtil;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.ThreadContext;
import inetsoft.util.Tool;
import inetsoft.web.composer.AssetTreeService;
import inetsoft.web.composer.model.LoadAssetTreeNodesEvent;
import inetsoft.web.composer.model.LoadAssetTreeNodesValidator;
import inetsoft.web.composer.model.TreeNodeModel;
import inetsoft.web.portal.controller.database.DataSourceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import inetsoft.web.wiz.request.SchemaSearchRequest;
import inetsoft.web.wiz.worksheet.WorksheetReadService;

import java.security.Principal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import java.util.regex.Matcher;

@Service
public class MetadataApiService {
   // Kept for existing callers/tests that predate the tabular catalog SPI (e.g.
   // MetadataApiServiceGetJDBCDatasourceTest, MetadataApiServiceGetMetaDataTest,
   // MetadataApiServiceNonJdbcTreeTest — none of which may be edited, see the charter's
   // regression requirement). Builds a default, non-injected TabularCatalogService from the
   // same XRepository/ObjectMapper rather than duplicating this class's whole body.
   public MetadataApiService(XRepository xrepository, DataSourceService dataSourceService,
                             AssetRepository assetRepository, AssetTreeService assetTreeService,
                             ObjectMapper objectMapper)
   {
      this(xrepository, dataSourceService, assetRepository, assetTreeService, objectMapper,
           new TabularCatalogService(xrepository, objectMapper));
   }

   @Autowired
   public MetadataApiService(XRepository xrepository, DataSourceService dataSourceService,
                             AssetRepository assetRepository, AssetTreeService assetTreeService,
                             ObjectMapper objectMapper, TabularCatalogService tabularCatalogService)
   {
      this.xrepository = xrepository;
      this.dataSourceService = dataSourceService;
      this.assetRepository = assetRepository;
      this.assetTreeService = assetTreeService;
      this.objectMapper = objectMapper;
      this.tabularCatalogService = tabularCatalogService;
   }

   /**
    * Gets the child nodes of the specified parent node.
    *
    * @return the child nodes.
    */
   public LoadAssetTreeNodesValidator getNodes(LoadAssetTreeNodesEvent event, Principal principal)
      throws Exception
   {
      LoadAssetTreeNodesValidator result =
         assetTreeService.getNodes(true, false, true,
                                   false, false, false,
                                   false, false,
                                   true, true, event, principal);
      TreeNodeModel filteredTree = markPhysicalTableAccess(
         filterWizTree(result.treeNodeModel()), principal, new Boolean[1]);
      AssetEntry target = event.targetEntry();

      // Bug #83590, the shared asset engine leaves XMLA (cube) data sources out of a data source
      // folder's children, because a binding tree cannot use them. The annotation picker must still
      // list them, shown as not annotatable, so the user can see the source exists. Only a
      // data-source-folder expansion is completed: its response holds that folder's children and
      // every nested data source folder's children, all loaded. The initial load (no target) holds
      // the unexpanded "Data Source" root, which must stay childless so the picker fetches it.
      if(filteredTree != null && target != null && target.isDataSourceFolder()) {
         filteredTree = addCubeDataSources(filteredTree, target.getPath(), principal);
      }

      return LoadAssetTreeNodesValidator.builder()
         .treeNodeModel(filteredTree)
         .parameters(result.parameters())
         .build();
   }

   /**
    * Adds the XMLA (cube) data sources of {@code folderPath} that the user may read to
    * {@code node}'s children, then does the same for every nested data source folder child. The
    * shared asset engine omits them from a data source folder's entries; existing children are kept
    * in their order and a cube is placed among the data sources by name.
    */
   private TreeNodeModel addCubeDataSources(TreeNodeModel node, String folderPath,
                                            Principal principal)
   {
      List<TreeNodeModel> children = new ArrayList<>();

      for(TreeNodeModel child : node.children()) {
         if(child.data() instanceof AssetEntry entry && entry.isDataSourceFolder()) {
            child = addCubeDataSources(child, entry.getPath(), principal);
         }

         children.add(child);
      }

      Set<String> listed = new HashSet<>();

      for(TreeNodeModel child : children) {
         if(child.data() instanceof AssetEntry entry && entry.isDataSource()) {
            listed.add(entry.getPath());
         }
      }

      String prefix = Tool.isEmptyString(folderPath) || "/".equals(folderPath) ? null : folderPath;
      String[] sources;

      try {
         sources = xrepository.getSubDataSourceNames(prefix);
      }
      catch(Exception e) {
         log.warn("Failed to list the data sources of folder '{}': {}", folderPath, e.getMessage());
         return TreeNodeModel.builder().from(node).children(children).build();
      }

      IdentityID user = principal == null ? null : IdentityID.getIdentityIDFromKey(principal.getName());
      Catalog catalog = Catalog.getCatalog();

      for(String source : sources == null ? new String[0] : sources) {
         if(source == null || listed.contains(source)) {
            continue;
         }

         try {
            XDataSource dataSource = xrepository.getDataSource(source);

            if(!(dataSource instanceof XMLADataSource) ||
               !dataSourceService.checkPermission(source, ResourceAction.READ, principal))
            {
               continue;
            }

            insertDataSourceNode(children, cubeNode(source, dataSource, user, catalog));
         }
         catch(Exception e) {
            log.warn("Failed to add cube data source '{}' to the annotation tree: {}",
                     source, e.getMessage());
         }
      }

      return TreeNodeModel.builder().from(node).children(children).build();
   }

   /** A data source node for a cube, built like the asset engine's own data source entries. */
   private static TreeNodeModel cubeNode(String source, XDataSource dataSource, IdentityID user,
                                         Catalog catalog)
   {
      AssetEntry entry = new AssetEntry(
         AssetRepository.QUERY_SCOPE, AssetEntry.Type.DATA_SOURCE, source, user);
      entry.setProperty(AssetEntry.PATH_ARRAY, source.replaceAll("/", "^_^"));
      entry.setProperty("prefix", source);
      entry.setProperty("source", source);
      String description = dataSource.getDescription();
      entry.setProperty("description", description);

      if(description != null) {
         entry.setProperty("Tooltip", description);
      }

      entry.setProperty(AssetEntry.DATA_SOURCE_TYPE, dataSource.getType());
      entry.setProperty("mainType", "data source");
      entry.setProperty("subType", dataSource.getType());

      return TreeNodeModel.builder()
         .label(AssetUtil.getEntryLabel(entry, catalog))
         .data(entry)
         .dataLabel(entry.toIdentifier())
         .dragName(entry.getType().name().toLowerCase())
         .leaf(true)
         .tooltip(entry.getProperty("Tooltip"))
         .build();
   }

   /**
    * Inserts a data source node before the first data source child whose path sorts after it
    * (case-insensitive), or at the end; folders and the existing order are left alone.
    */
   private static void insertDataSourceNode(List<TreeNodeModel> children, TreeNodeModel node) {
      String path = ((AssetEntry) node.data()).getPath();

      for(int i = 0; i < children.size(); i++) {
         if(children.get(i).data() instanceof AssetEntry entry && entry.isDataSource() &&
            String.CASE_INSENSITIVE_ORDER.compare(entry.getPath(), path) > 0)
         {
            children.add(i, node);
            return;
         }
      }

      children.add(node);
   }

   /**
    * Sets {@code physicalTableAccess} on every JDBC data source node, so the annotation picker can
    * grey out a source whose tables the user may not use. The permission is global, so it is
    * checked at most once per call ({@code checked} is a one-slot cache).
    */
   private TreeNodeModel markPhysicalTableAccess(TreeNodeModel node, Principal principal,
                                                 Boolean[] checked)
   {
      if(node == null) {
         return null;
      }

      TreeNodeModel.Builder builder = TreeNodeModel.builder().from(node);
      builder.children(new ArrayList<>());

      for(TreeNodeModel child : node.children()) {
         builder.addChildren(markPhysicalTableAccess(child, principal, checked));
      }

      if(node.data() instanceof AssetEntry entry &&
         entry.getType() == AssetEntry.Type.DATA_SOURCE &&
         dataSourceService.getDataSource(entry.getPath()) instanceof JDBCDataSource)
      {
         if(checked[0] == null) {
            try {
               checked[0] = dataSourceService.checkPhysicalTableAccess(principal);
            }
            catch(Exception e) {
               log.warn("Failed to check Physical Table access: {}", e.getMessage());
               checked[0] = false;
            }
         }

         builder.physicalTableAccess(checked[0]);
      }

      return builder.build();
   }

   public OsiDataset getMetaData(GetDatabaseTableMetaRequest data, Principal principal) throws Exception {
      String dsName = data.getDsName();

      if(!dataSourceService.checkPermission(dsName, ResourceAction.READ, principal)) {
         throw new SecurityException("Access denied to data source: " + dsName);
      }

      JDBCDataSource jdbcDataSource;

      try {
         jdbcDataSource = getJDBCDatasource(dsName);
      }
      catch(UnsupportedDatasourceException e) {
         // Not relational, but the connector may still be able to describe its own catalog
         // through TabularCatalogProvider. No line below this branch runs for a non-JDBC source,
         // and none of it changed.
         Map<String, String> options = new java.util.LinkedHashMap<>();

         if(data.getEncoding() != null && !data.getEncoding().isBlank()) {
            options.put("encoding", data.getEncoding());
         }

         if(data.getFirstRowHeader() != null) {
            options.put("firstRowHeader", data.getFirstRowHeader().toString());
         }

         return tabularCatalogService.describeTable(dsName, data.getTableName(), options);
      }

      return MetadataCallGuard.call(dsName, () -> getJdbcMetaData(data, dsName, jdbcDataSource));
   }

   private OsiDataset getJdbcMetaData(GetDatabaseTableMetaRequest data, String dsName,
                                      JDBCDataSource jdbcDataSource)
      throws Exception
   {
      JdbcTableLookup lookup = lookupJdbcTable(dsName, jdbcDataSource, data.getCatalog(),
                                               data.getSchema(), data.getTableName());
      XNode rootMetaData = lookup.rootMetaData();
      XNode tableData = lookup.tableData();
      XNode tableNode = lookup.tableNode();

      // Derive table name/catalog/schema from the request directly to avoid a second DB round-trip.
      String tableName = data.getTableName();
      String catalog = Tool.isEmptyString(data.getCatalog()) ? null : data.getCatalog();
      String schema = Tool.isEmptyString(data.getSchema()) ? null : data.getSchema();
      String source = buildSource(catalog, schema, tableName);

      OsiDataset dataset = new OsiDataset();
      dataset.setName(tableName);
      dataset.setSource(source);
      String datasourceType = SQLHelper.getProductName(jdbcDataSource);
      String datasourceVersion = null;

      try {
         datasourceVersion = SQLHelper.getSQLHelper(jdbcDataSource).getProductVersion();
      }
      catch(Exception e) {
         log.debug("Could not retrieve database product version for '{}': {}", dsName, e.getMessage());
      }

      dataset.setCustomExtensions(List.of(buildDatasetExtension(dsName, catalog, schema, source, datasourceType, datasourceVersion)));

      Object synonyms = tableData.getAttribute("synonyms");
      boolean hasSynonyms = synonyms instanceof String s ? !s.isEmpty()
         : synonyms instanceof Collection<?> c ? !c.isEmpty()
         : synonyms != null;

      if(hasSynonyms) {
         Map<String, Object> aiContext = new LinkedHashMap<>();
         aiContext.put("synonyms", synonyms);
         dataset.setAiContext(aiContext);
      }

      List<String> primaryKeys = new ArrayList<>();
      List<OsiField> fields = new ArrayList<>();

      for(int i = 0; i < tableNode.getChildCount(); i++) {
         XNode columnNode = tableNode.getChild(i);

         if(columnNode == null) {
            continue;
         }

         String columnName = columnNode.getName();
         String columnType = columnNode instanceof XTypeNode typeNode ? typeNode.getType() : null;
         boolean isPK = isPrimaryKeyColumn(columnNode);
         Integer length = (Integer) columnNode.getAttribute("length");
         String comment = (String) columnNode.getAttribute("comment");
         List<String[]> foreignKeys = extractForeignKeys(columnNode);

         if(isPK) {
            primaryKeys.add(columnName);
         }

         OsiField field = new OsiField();
         field.setName(columnName);
         field.setExpression(buildExpression(tableName, columnName));
         field.setDescription(Tool.isEmptyString(comment) ? null : comment);

         if(XSchema.isDateType(columnType)) {
            field.setDimension(new OsiDimension(true));
         }

         field.setCustomExtensions(List.of(buildFieldExtension(columnType, length, foreignKeys)));
         fields.add(field);
      }

      dataset.setPrimaryKey(primaryKeys.isEmpty() ? null : primaryKeys);
      dataset.setFields(fields);

      return dataset;
   }

   private record JdbcTableLookup(XNode rootMetaData, XNode qualifiedNode, XNode tableData,
                                  XNode tableNode) {
   }

   private JdbcTableLookup lookupJdbcTable(String dsName, JDBCDataSource jdbcDataSource,
                                           String catalog, String schema, String tableName)
      throws Exception
   {
      DefaultMetaDataProvider metaDataProvider = getMetaDataProvider(dsName);

      if(metaDataProvider == null) {
         throw new Exception("No meta data provider found for data source " + dsName);
      }

      XNode rootMetaData = MetadataCallGuard.requireMetaData(
         metaDataProvider.getRootMetaData(XUtil.OUTER_MOSE_LAYER_DATABASE), dsName);
      MetadataCallGuard.markConnected();

      if(rootMetaData == null) {
         throw new Exception("No meta data found for data source " + dsName);
      }

      SQLTypes sqlTypes = SQLTypes.getSQLTypes(jdbcDataSource);
      XNode node = sqlTypes.getQualifiedTableNode(tableName,
         "true".equals(rootMetaData.getAttribute("hasCatalog")),
         "true".equals(rootMetaData.getAttribute("hasSchema")),
         (String) rootMetaData.getAttribute("catalogSep"), jdbcDataSource,
         catalog, schema);

      if(rootMetaData.getAttribute("supportCatalog") != null) {
         node.setAttribute("supportCatalog", rootMetaData.getAttribute("supportCatalog"));
      }

      XNode tableData =
         MetadataCallGuard.requireMetaData(metaDataProvider.getMetaData(node, true), dsName);
      XNode tableNode = tableData != null ? tableData.getChild(0) : null;

      if(tableNode == null) {
         throw new Exception(Tool.buildString("Table ", tableName, " not found in data source ", dsName));
      }

      return new JdbcTableLookup(rootMetaData, node, tableData, tableNode);
   }

   /**
    * Locates a physical JDBC table from its annotated coordinates — the same resolution
    * /datasource/table/meta uses — and builds the table entry the raw-data export qualifies it with.
    */
   public ResolvedJdbcTable resolveJdbcTable(String dsName, String catalog, String schema,
                                             String tableName)
      throws Exception
   {
      JDBCDataSource jdbcDataSource = getJDBCDatasource(dsName);
      String cat = Tool.isEmptyString(catalog) ? null : catalog;
      String sch = Tool.isEmptyString(schema) ? null : schema;

      return MetadataCallGuard.call(dsName, () -> {
         JdbcTableLookup lookup = lookupJdbcTable(dsName, jdbcDataSource, cat, sch, tableName);
         AssetEntry entry = buildTableAssetEntry(jdbcDataSource, lookup.qualifiedNode(), dsName,
                                                 cat, sch, tableName, lookup.rootMetaData());
         return new ResolvedJdbcTable(jdbcDataSource, entry, lookup.tableNode());
      });
   }

   private String buildSource(String catalog, String schema, String table) {
      StringBuilder sb = new StringBuilder();

      if(!Tool.isEmptyString(catalog)) {
         sb.append(catalog).append(".");
      }

      if(!Tool.isEmptyString(schema)) {
         sb.append(schema).append(".");
      }

      sb.append(table);
      return sb.toString();
   }

   private OsiExpression buildExpression(String tableName, String columnName) {
      OsiDialectExpression dialectExpr = new OsiDialectExpression();
      // NOTE: ANSI_SQL double-quote quoting is used for all databases. Databases such as MySQL
      // (backtick) and SQL Server (square brackets) use different identifier quoting and will
      // require dialect-specific handling if multi-database support is added in the future.
      dialectExpr.setDialect("ANSI_SQL");
      // Escape embedded double-quotes by doubling them before wrapping in double-quotes.
      String quotedTable = "\"" + tableName.replace("\"", "\"\"") + "\"";
      String quotedColumn = "\"" + columnName.replace("\"", "\"\"") + "\"";
      dialectExpr.setExpression(quotedTable + "." + quotedColumn);

      OsiExpression expression = new OsiExpression();
      expression.setDialects(List.of(dialectExpr));
      return expression;
   }

   private OsiCustomExtension buildDatasetExtension(String dsName, String catalog,
                                                     String schema, String path,
                                                     String datasourceType,
                                                     String datasourceVersion)
   {
      try {
         Map<String, Object> extData = new LinkedHashMap<>();
         extData.put("dsName", dsName);

         // Only include catalog/schema when non-null to keep the extension compact.
         if(!Tool.isEmptyString(catalog)) {
            extData.put("catalog", catalog);
         }

         if(!Tool.isEmptyString(schema)) {
            extData.put("schema", schema);
         }

         extData.put("path", path);

         if(!Tool.isEmptyString(datasourceType)) {
            extData.put("datasourceType", datasourceType);
         }

         if(!Tool.isEmptyString(datasourceVersion)) {
            extData.put("datasourceVersion", datasourceVersion);
         }

         OsiCustomExtension ext = new OsiCustomExtension();
         ext.setVendorName("COMMON");
         ext.setData(objectMapper.writeValueAsString(extData));
         return ext;
      }
      catch(Exception e) {
         throw new RuntimeException("Failed to serialize dataset custom extension", e);
      }
   }

   private OsiCustomExtension buildFieldExtension(String type, Integer length,
                                                   List<String[]> foreignKeys)
   {
      try {
         Map<String, Object> extData = new LinkedHashMap<>();

         if(type != null) {
            extData.put("type", type);
         }

         if(length != null) {
            extData.put("length", length);
         }

         if(!foreignKeys.isEmpty()) {
            extData.put("foreignKeys", foreignKeys);
         }

         OsiCustomExtension ext = new OsiCustomExtension();
         ext.setVendorName("COMMON");
         ext.setData(objectMapper.writeValueAsString(extData));
         return ext;
      }
      catch(Exception e) {
         throw new RuntimeException("Failed to serialize field custom extension", e);
      }
   }

   /**
    * True when a column node is flagged as part of the table's primary key.
    *
    * <p>The attribute is written by {@code JDBCHandler} as a <b>boolean</b>
    * ({@code node.setAttribute("PrimaryKey", isPrimary)}), and
    * {@link XNode#setAttribute(String, Object)} stores the value as an {@code Object} without
    * coercing it. The previous test here was {@code "true".equals(getAttribute("PrimaryKey"))},
    * which compares a {@code String} to a {@code Boolean} and is therefore <b>always false</b> —
    * so every column was reported as a non-key and {@code dataset.primary_key} came back null for
    * every table on every datasource. The sibling {@code ForeignKey} attribute was unaffected
    * because {@link #extractForeignKeys} reads it as an object rather than string-comparing it,
    * which is why relationships worked while primary keys silently did not.</p>
    *
    * <p>A {@code String} is still accepted: an {@link XNode} that has round-tripped through XML
    * carries its attributes as text rather than as their original types.</p>
    */
   private static boolean isPrimaryKeyColumn(XNode columnNode) {
      Object attr = columnNode.getAttribute("PrimaryKey");

      if(attr instanceof Boolean flag) {
         return flag;
      }

      return attr != null && "true".equalsIgnoreCase(attr.toString());
   }

   private List<String[]> extractForeignKeys(XNode columnNode) {
      Object attr = columnNode.getAttribute("ForeignKey");

      if(attr instanceof Vector<?> vector) {
         List<String[]> foreignKeys = new ArrayList<>();

         for(Object item : vector) {
            if(item instanceof String[] arr) {
               foreignKeys.add(arr);
            }
         }

         return foreignKeys;
      }

      return Collections.emptyList();
   }

   public JDBCDataSource getJDBCDatasource(String dsName) throws Exception {
      XDataSource dataSource = xrepository.getDataSource(dsName);

      if(dataSource == null) {
         throw new DatasourceNotFoundException(dsName);
      }

      // The datasource exists but isn't relational (e.g. MongoDB and other tabular/NoSQL
      // sources extend TabularDataSource, not JDBCDataSource) — there's no catalog/schema/
      // table metadata to serve, so this is a distinct, expected condition, not a "not found".
      if(!(dataSource instanceof JDBCDataSource jdbcDataSource)) {
         throw new UnsupportedDatasourceException(dsName, dataSource.getType());
      }

      return jdbcDataSource;
   }

   public XNode getTableMetaData(JDBCDataSource jdbcDatasource, String catalog, String schema, String tableName) throws Exception {
      return MetadataCallGuard.call(
         jdbcDatasource.getFullName(),
         () -> getJdbcTableMetaData(jdbcDatasource, catalog, schema, tableName));
   }

   private XNode getJdbcTableMetaData(JDBCDataSource jdbcDatasource, String catalog,
                                      String schema, String tableName)
      throws Exception
   {
      DefaultMetaDataProvider metaDataProvider = getMetaDataProvider(jdbcDatasource);

      if(metaDataProvider == null) {
         throw new Exception("No meta data provider found for data source " + jdbcDatasource.getFullName());
      }

      XNode rootMetaData = MetadataCallGuard.requireMetaData(
         metaDataProvider.getRootMetaData(XUtil.OUTER_MOSE_LAYER_DATABASE), jdbcDatasource.getFullName());
      MetadataCallGuard.markConnected();

      if(rootMetaData == null) {
         throw new Exception("No meta data found for data source " + jdbcDatasource.getFullName());
      }

      return metaDataProvider.getTable(Tool.isEmptyString(catalog) ? null : catalog, Tool.isEmptyString(schema) ? null : schema, tableName, false);
   }

   public inetsoft.web.wiz.model.WorksheetMeta getWorksheetMetaData(String wsId, XPrincipal principal)
      throws Exception
   {
      if(wsId == null || Tool.isEmptyString(wsId)) {
         throw new Exception("Invalid request.");
      }

      AssetEntry entry = AssetEntry.createAssetEntry(wsId);
      AbstractSheet sheet = assetRepository.getSheet(entry, principal, true, AssetContent.ALL);

      if(!(sheet instanceof Worksheet worksheet)) {
         throw new Exception("Worksheet " + wsId + " not found.");
      }

      List<WorksheetTableMeta> tables = new ArrayList<>();

      for(Assembly assembly : sheet.getAssemblies()) {
         if(!(assembly instanceof TableAssembly tableAssembly)) {
            continue;
         }

         tables.add(getWorksheetTableMeta(tableAssembly));
      }

      inetsoft.web.wiz.model.WorksheetMeta worksheetMeta = new inetsoft.web.wiz.model.WorksheetMeta();
      worksheetMeta.setPath(entry.getPath());
      worksheetMeta.setName(entry.getName());
      worksheetMeta.setDescription(sheet.getDescription());
      worksheetMeta.setTables(tables);

      WSAssembly primaryAssembly = worksheet.getPrimaryAssembly();

      if(primaryAssembly != null) {
         worksheetMeta.setPrimaryTable(primaryAssembly.getName());
      }

      return worksheetMeta;
   }

   private WorksheetTableMeta getWorksheetTableMeta(TableAssembly tableAssembly) {
      WorksheetTableMeta tableMeta;

      switch(tableAssembly) {
      case AbstractJoinTableAssembly joinTable ->
         tableMeta = getJoinTableMetadata(joinTable);
      case UnpivotTableAssembly unpivotTable ->
         tableMeta = getUnpivotTableMetadata(unpivotTable);
      case MirrorTableAssembly mirrorTable ->
         tableMeta = getMirrorTableMetadata(mirrorTable);
      case RotatedTableAssembly rotatedTableAssembly ->
         tableMeta = getRotatedTableMetadata(rotatedTableAssembly);
      default -> tableMeta = new WorksheetTableMeta();
      }

      populateRegularTableMetadata(tableAssembly, tableMeta);

      return tableMeta;
   }

   /**
    * Populate metadata for regular table assemblies
    */
   private void populateRegularTableMetadata(TableAssembly tableAssembly,
                                             WorksheetTableMeta tableMeta)
   {
      tableMeta.setName(tableAssembly.getName());
      ColumnSelection columnSelection = tableAssembly.getColumnSelection(true);

      if(columnSelection != null) {
         List<WorksheetTableMeta.WSColumnMeta> columns = new ArrayList<>();
         int columnCount = columnSelection.getAttributeCount();

         for(int i = 0; i < columnCount; i++) {
            DataRef columnRef = columnSelection.getAttribute(i);

            if(columnRef != null) {
               WorksheetTableMeta.WSColumnMeta WSColumnMeta = createColumnMeta((ColumnRef) columnRef);
               columns.add(WSColumnMeta);
            }
         }

         tableMeta.setColumns(columns);
      }
   }

   /**
    * Populate metadata for join table assemblies
    */
   private JoinTableMeta getJoinTableMetadata(AbstractJoinTableAssembly joinTable) {
      JoinTableMeta joinTableMeta = new JoinTableMeta();
      Enumeration<TableAssemblyOperator> operators = joinTable.getOperators();

      if(operators != null) {
         List<JoinTableMeta.JoinInfo> joins = new ArrayList<>();

         while(operators.hasMoreElements()) {
            TableAssemblyOperator operator = operators.nextElement();

            if(operator == null) {
               continue;
            }

            for(TableAssemblyOperator.Operator operatorOperator : operator.getOperators()) {
               if(operatorOperator == null) {
                  continue;
               }

               String leftTable = operatorOperator.getLeftTable();
               String rightTable = operatorOperator.getRightTable();

               if(leftTable != null && rightTable != null) {
                  JoinTableMeta.JoinInfo joinInfo =
                     createJoinInfo(operatorOperator, leftTable, rightTable);
                  joins.add(joinInfo);
               }
            }
         }

         joinTableMeta.setJoins(joins);
      }

      return joinTableMeta;
   }

   /**
    * Populate metadata for unpivot table assemblies
    */
   private UnpivotTableMeta getUnpivotTableMetadata(UnpivotTableAssembly unpivotTable) {
      UnpivotTableMeta unpivotMeta = new UnpivotTableMeta();
      TableAssembly sourceTable = unpivotTable.getTableAssembly();

      if(sourceTable != null) {
         unpivotMeta.setSourceTable(sourceTable.getName());
      }

      unpivotMeta.setHeaderColumns(unpivotTable.getHeaderColumns());

      return unpivotMeta;
   }

   /**
    * Populate metadata for mirror table assemblies
    */
   private MirrorTableMeta getMirrorTableMetadata(MirrorTableAssembly mirrorTable) {
      MirrorTableMeta mirrorMeta = new MirrorTableMeta();
      Assembly baseAssembly = mirrorTable.getAssembly();

      if(baseAssembly != null) {
         mirrorMeta.setBaseTable(baseAssembly.getName());
      }

      return mirrorMeta;
   }

   /**
    * Populate metadata for rotated table assemblies
    */
   private RotatedTableMeta getRotatedTableMetadata(RotatedTableAssembly rotatedTable) {
      RotatedTableMeta rotatedTableMeta = new RotatedTableMeta();

      Assembly baseAssembly = rotatedTable.getTableAssembly();

      if(baseAssembly != null) {
         rotatedTableMeta.setSourceTable(baseAssembly.getName());
      }

      return rotatedTableMeta;
   }

   /**
    * Create column metadata from DataRef
    */
   private WorksheetTableMeta.WSColumnMeta createColumnMeta(ColumnRef columnRef) {
      WorksheetTableMeta.WSColumnMeta columnMeta = new WorksheetTableMeta.WSColumnMeta();
      columnMeta.setName(columnRef.getAttribute());
      columnMeta.setAlias(columnRef.getAlias());
      // ColumnRef.getDescription() returns "" (not null) when unset; normalize to null so an absent
      // description behaves like alias/expression (null when not applicable).
      columnMeta.setDescription(Tool.isEmptyString(columnRef.getDescription()) ? null : columnRef.getDescription());

      if(columnRef.getTypeNode() != null) {
         columnMeta.setType(columnRef.getTypeNode().getType());
      }

      if(columnRef.isExpression() &&
         columnRef.getDataRef() instanceof ExpressionRef expressionRef)
      {
         columnMeta.setExpression(expressionRef.getExpression());
      }

      columnMeta.setRefType(columnRef.getRefType());

      return columnMeta;
   }

   /**
    * Create join information from operator
    */
   private JoinTableMeta.JoinInfo createJoinInfo(TableAssemblyOperator.Operator operator, String leftTable, String rightTable) {
      JoinTableMeta.JoinInfo joinInfo = new JoinTableMeta.JoinInfo();

      joinInfo.setLeftTable(leftTable);
      joinInfo.setRightTable(rightTable);
      joinInfo.setJoinType(operator.getName());

      if(operator.getLeftAttribute() != null) {
         joinInfo.setLeftColumn(operator.getLeftAttribute().getAttribute());
      }

      if(operator.getRightAttribute() != null) {
         joinInfo.setRightColumn(operator.getRightAttribute().getAttribute());
      }

      return joinInfo;
   }

   /**
    * Walks a worksheet's table assemblies into a full structural description — columns,
    * source, base tables, joins, conditions, and aggregate — for the wiz worksheet-structure
    * introspection endpoint. Mirrors {@link #getWorksheetMetaData} but captures per-table
    * provenance detail rather than just names/columns.
    *
    * @param generation optional worksheet-table generation to scope the result to. When non-null,
    *    the result is that generation's tables (matched by their {@code _<generation>} name suffix)
    *    PLUS their transitive upstream dependency closure: a scoped table may reuse a prior
    *    generation's base table, which is pulled in and ordered ahead of its dependent so the
    *    returned structure is self-contained (baseTables/joins resolve within it — no cross-
    *    generation dangling references, and callers consume it without further filtering).
    *    primaryTable is reconciled to this generation's own tables (the seed), never a pulled-in
    *    upstream table. When null, every table is returned — the "no filter" contract used by MCP
    *    callers, whose in-place edits must see all tables, and by legacy callers that predate
    *    generation naming.
    */
   public WorksheetStructure getWorksheetStructure(String wsId, Integer generation, XPrincipal principal)
      throws Exception
   {
      if(wsId == null || Tool.isEmptyString(wsId)) {
         throw new Exception("Invalid request.");
      }

      AssetEntry entry = AssetEntry.createAssetEntry(wsId);
      AbstractSheet sheet = assetRepository.getSheet(entry, principal, true, AssetContent.ALL);

      if(sheet instanceof Worksheet worksheet) {
         return buildStructure(worksheet, entry, generation);
      }

      throw new Exception("Worksheet " + wsId + " not found.");
   }

   /**
    * #76519 — a viewsheet has no {@code /ws/structure} analogue of its own: when it has no base
    * worksheet (bound directly to a logical model or physical table), the only structural
    * description of what it queries is {@link Viewsheet#getBaseWorksheet()}, which the repository
    * ({@link inetsoft.uql.asset.AbstractAssetEngine#getSheet}, via {@code sheet.update(...)} on any
    * {@code AssetContent.ALL} load — the same load this method already performs) populates
    * automatically and generically for ALL three base kinds:
    *
    * <ul>
    *   <li>a real worksheet base ({@code getBaseEntry().isWorksheet()}) — {@code getBaseWorksheet()}
    *       is that worksheet itself, fetched by the repository;</li>
    *   <li>a physical table or logical model direct source ({@link Viewsheet#isDirectSource()}) —
    *       {@code getBaseWorksheet()} is a synthesized, single-table {@code Worksheet}
    *       ({@code Viewsheet.getWorksheet(...)}, private) whose one {@code TableAssembly}
    *       ({@code PhysicalBoundTableAssembly}/{@code BoundTableAssembly}) carries a real
    *       {@code ColumnSelection} built from the entry's own metadata — the exact same table-walk
    *       this method already performs against a real worksheet's assemblies applies to it
    *       unchanged, no new column-mapping logic needed.</li>
    * </ul>
    *
    * This is NOT itself the read/write query-execution path — {@code getBaseWorksheet()}'s
    * synthesized worksheet is never persisted as its own asset, so nothing here lets a caller open
    * it by a worksheet id of its own. Actually querying it (not just describing its columns) goes
    * through {@code RuntimeViewsheet.getRuntimeWorksheet()} (wraps the SAME
    * {@code getBaseWorksheet()} result together with the live viewsheet sandbox's
    * {@code AssetQuerySandbox}) + {@code WorksheetPreviewService.preview(...)} — confirmed to exist
    * and already exercised for the logical-model case specifically (see
    * {@code RuntimeViewsheet.getRuntimeWorksheet()}'s own {@code isLMSource()} shrink-table comment)
    * — but wiring that up is deliberately out of scope for this method; see
    * {@code docs/teams/2026-09-08-bug-76519-viewsheet-external-binding/04-fix.md} for the citations
    * and the follow-up this leaves specified.
    *
    * @param vsId the viewsheet asset entry identifier (as returned by, e.g.,
    *             {@code create_viewsheet}/{@code save_viewsheet}/{@code reload_saved_visualization}).
    * @throws Exception naming the specific reason: not a viewsheet, or a viewsheet with no base at
    *                    all (never attached to anything).
    */
   public WorksheetStructure getViewsheetStructure(String vsId, Integer generation, XPrincipal principal)
      throws Exception
   {
      if(vsId == null || Tool.isEmptyString(vsId)) {
         throw new Exception("Invalid request.");
      }

      AssetEntry entry = AssetEntry.createAssetEntry(vsId);
      AbstractSheet sheet = assetRepository.getSheet(entry, principal, true, AssetContent.ALL);

      if(!(sheet instanceof Viewsheet viewsheet)) {
         throw new Exception("Viewsheet " + vsId + " not found.");
      }

      AssetEntry baseEntry = viewsheet.getBaseEntry();

      if(baseEntry == null) {
         throw new Exception(
            "Viewsheet " + vsId + " has no base worksheet or direct binding (never attached).");
      }

      // #76519 P6 review round 1, Finding 2 — the read above only checked READ on the VIEWSHEET's
      // own entry (via assetRepository.getSheet). For a real-worksheet base specifically,
      // Viewsheet.update() (the method that load reaches to populate getBaseWorksheet()) loads that
      // worksheet with principal=null/permission=false — its own READ is never checked at all. A
      // principal with READ on the viewsheet but explicitly denied READ on its underlying
      // worksheet (a legitimate, existing StyleBI configuration — share a finished dashboard, keep
      // the raw query private) could otherwise read the full table/column/join/condition/aggregate
      // structure through this endpoint, which /ws/structure/{worksheetId} would never let that same
      // principal see directly. Check explicitly here, uniformly across all three base kinds
      // (worksheet / logical model / physical table) rather than relying on whatever the internal
      // synthesis path happens to enforce for each — same READ check /ws/structure performs on the
      // worksheet entry it's handed directly.
      assetRepository.checkAssetPermission(principal, baseEntry, ResourceAction.READ);

      Worksheet baseWorksheet = viewsheet.getBaseWorksheet();

      if(baseWorksheet == null) {
         throw new Exception(
            "Viewsheet " + vsId + " has a base (\"" + baseEntry.toView() +
            "\") that failed to load.");
      }

      WorksheetStructure structure = buildStructure(baseWorksheet, entry, generation);
      structure.setSourceKind(sourceKindOf(baseEntry));
      structure.setBaseEntryPath(baseEntry.getPath());
      return structure;
   }

   /**
    * Classifies a viewsheet's base entry for {@code WorksheetStructure.sourceKind} — "worksheet"
    * for a real worksheet base, "logicalModel"/"physicalTable" for a direct source ({@link
    * Viewsheet#isDirectSource()}'s own two non-query cases), "unknown" only if StyleBI ever adds a
    * base-entry type this method doesn't recognize (never observed; not reachable via
    * attach_base_worksheet, which only ever sets one of these three).
    */
   static String sourceKindOf(AssetEntry baseEntry) {
      if(baseEntry.isWorksheet()) {
         return "worksheet";
      }
      else if(baseEntry.isLogicModel()) {
         return "logicalModel";
      }
      else if(baseEntry.isPhysicalTable()) {
         return "physicalTable";
      }

      return "unknown";
   }

   /**
    * The table-walk shared by {@link #getWorksheetStructure} (a real, persisted worksheet asset)
    * and {@link #getViewsheetStructure} (a viewsheet's base worksheet, real or synthesized) —
    * operates purely on an in-memory {@link Worksheet} object, so it does not care which case
    * produced it.
    */
   private WorksheetStructure buildStructure(Worksheet worksheet, AssetEntry entry, Integer generation)
      throws Exception
   {
      // Enumerate table assemblies once in sheet order. That order is dependency order: a base /
      // upstream table is added to the sheet before the table that references it, so emitting the
      // kept tables in this order keeps an upstream table ahead of its dependents.
      List<TableAssembly> tableAssemblies = new ArrayList<>();

      for(Assembly assembly : worksheet.getAssemblies()) {
         if(assembly instanceof TableAssembly tableAssembly) {
            tableAssemblies.add(tableAssembly);
         }
      }

      // Decide which tables to build. With no generation this is every table (the MCP / legacy
      // "no filter" contract). With a generation it is that generation's own tables (the seed) PLUS
      // their transitive upstream dependency closure: a seed table may reuse a prior generation's
      // base table (see applyGenerationToTables — references to tables outside the build batch are
      // kept as-is), which must be pulled in — and ordered ahead of its dependent — so the returned
      // structure is self-contained (baseTables/joins resolve within it, no cross-generation
      // dangling references). wiz-services consumes this result directly without further filtering.
      Set<String> keep = null;         // null => keep every table (no filter)
      Set<String> seedNames = null;    // this generation's own tables — the primaryTable fallback scope

      if(generation != null) {
         List<String> enumerationOrder = new ArrayList<>();
         Map<String, Set<String>> upstream = new HashMap<>();
         seedNames = new LinkedHashSet<>();

         for(TableAssembly tableAssembly : tableAssemblies) {
            String name = tableAssembly.getName();
            enumerationOrder.add(name);
            upstream.put(name, collectUpstreamRefs(tableAssembly));

            if(matchesGeneration(name, generation)) {
               seedNames.add(name);
            }
         }

         keep = new HashSet<>(expandToUpstreamClosure(enumerationOrder, upstream, seedNames));
      }

      List<WorksheetStructure.StructureTable> tables = new ArrayList<>();
      List<WorksheetStructure.StructureTable> seedTables = new ArrayList<>();

      for(TableAssembly tableAssembly : tableAssemblies) {   // sheet order => upstream before dependents
         String name = tableAssembly.getName();

         if(keep != null && !keep.contains(name)) {
            continue;
         }

         WorksheetStructure.StructureTable built;

         try {
            built = buildStructureTable(tableAssembly);
         }
         catch(Exception ex) {
            // Best-effort: one malformed/unexpected assembly shouldn't fail the whole call.
            built = new WorksheetStructure.StructureTable();
            built.setName(name);
            log.debug("Failed to fully map worksheet assembly '{}'", name, ex);
         }

         tables.add(built);

         if(seedNames != null && seedNames.contains(name)) {
            seedTables.add(built);
         }
      }

      WorksheetStructure structure = new WorksheetStructure();
      structure.setPath(entry.getPath());
      structure.setName(entry.getName());
      structure.setTables(tables);

      WSAssembly primaryAssembly = worksheet.getPrimaryAssembly();

      if(primaryAssembly != null) {
         // Reconcile primaryTable within THIS generation's own tables (the seed), never a pulled-in
         // upstream table — so binding points at this generation's terminal table. Unfiltered, the
         // scope is the full list (a no-op, since primary is always present when nothing is filtered).
         List<WorksheetStructure.StructureTable> fallbackScope =
            (generation == null) ? tables : seedTables;
         structure.setPrimaryTable(
            resolveScopedPrimaryTable(primaryAssembly.getName(), tables, fallbackScope, generation));
      }

      return structure;
   }

   /**
    * The per-generation suffix wiz-services appends to a logical worksheet-table name
    * ({@code applyGenerationToTables} → {@code <name>_<generation>}). StyleBI itself does not assign
    * these; the tag is opaque to the backend and only parsed here to serve generation-scoped reads.
    */
   private static final java.util.regex.Pattern GENERATION_SUFFIX =
      java.util.regex.Pattern.compile("_(\\d+)$");

   /**
    * Extract the trailing {@code _<n>} generation number from a worksheet-table name, or {@code null}
    * when the name carries no such suffix (e.g. a table created before generation naming shipped).
    * Only the FINAL {@code _<n>} is the generation tag — a name may legitimately contain other
    * underscore+digit segments mid-name.
    */
   static Integer parseGeneration(String name) {
      if(name == null || name.isEmpty()) {
         return null;
      }

      Matcher matcher = GENERATION_SUFFIX.matcher(name);
      return matcher.find() ? Integer.valueOf(matcher.group(1)) : null;
   }

   /**
    * Whether a table with the given name should be included for the requested generation.
    * {@code generation == null} is the "no filter" contract (MCP / legacy callers): everything is
    * kept. Otherwise only tables whose name carries the matching {@code _<generation>} suffix pass;
    * an unsuffixed (legacy) table has no generation and is excluded from a specific-generation read.
    */
   static boolean matchesGeneration(String name, Integer generation) {
      return generation == null || generation.equals(parseGeneration(name));
   }

   /**
    * Resolve the primaryTable name to report after generation filtering. If the original primary
    * assembly survived the filter it is kept; otherwise it fell into a different generation, so fall
    * back to the last kept table (the terminal/binding table by convention). Returns the original
    * value unchanged when there is nothing to reconcile (null primary, or no tables left).
    */
   static String resolvePrimaryTable(String primary, List<WorksheetStructure.StructureTable> tables) {
      if(primary == null || tables == null || tables.isEmpty()) {
         return primary;
      }

      for(WorksheetStructure.StructureTable table : tables) {
         if(primary.equals(table.getName())) {
            return primary;
         }
      }

      return tables.get(tables.size() - 1).getName();
   }

   /**
    * The final primaryTable to report for a (possibly generation-scoped) response. A generation-scoped
    * read that matched no tables returns an empty {@code tables} list, so primaryTable is {@code null}:
    * the response is a self-contained subgraph and primaryTable must resolve within {@code tables} — a
    * non-null primary pointing outside an empty list would break that contract. Otherwise it reconciles
    * within {@code fallbackScope} (the seed for a scoped read, the full list when unfiltered), where an
    * unfiltered empty worksheet keeps its original primary per {@link #resolvePrimaryTable}.
    */
   static String resolveScopedPrimaryTable(String primary,
                                           List<WorksheetStructure.StructureTable> tables,
                                           List<WorksheetStructure.StructureTable> fallbackScope,
                                           Integer generation)
   {
      if(generation != null && (tables == null || tables.isEmpty())) {
         return null;
      }

      return resolvePrimaryTable(primary, fallbackScope);
   }

   /**
    * The names of the tables {@code tableAssembly} directly depends on — its composed base tables
    * plus each join edge's left/right table. Used to walk the upstream dependency closure during
    * generation-scoped filtering, so a kept table's referenced (possibly other-generation) base
    * tables are pulled into the result rather than left dangling.
    */
   static Set<String> collectUpstreamRefs(TableAssembly tableAssembly) {
      Set<String> refs = new LinkedHashSet<>(extractStructureBaseTables(tableAssembly));

      for(WorksheetStructure.JoinEdge join : extractStructureJoins(tableAssembly)) {
         if(join.getLeftTable() != null) {
            refs.add(join.getLeftTable());
         }

         if(join.getRightTable() != null) {
            refs.add(join.getRightTable());
         }
      }

      return refs;
   }

   /**
    * Expand a generation seed set into its full upstream dependency closure, returned in
    * {@code enumerationOrder}. Starting from the tables that matched the requested generation (seed),
    * it transitively pulls in every table they reference via baseTables/joins — even when a
    * referenced table belongs to another generation (a reused prior-generation base table) or
    * carries no generation suffix. A reference to a name not present in {@code enumerationOrder}
    * (a deleted orphan) is skipped. Emitting in enumeration order guarantees a pulled-in upstream
    * table (created in an earlier generation, hence earlier in the sheet) precedes the downstream
    * table that depends on it.
    *
    * @param enumerationOrder all table names in {@code sheet.getAssemblies()} order (dependency order)
    * @param upstream         name -> the names it directly references (baseTables + join left/right)
    * @param seed             names that matched the requested generation
    * @return the names to include (seed + transitive upstream), ordered by {@code enumerationOrder}
    */
   static List<String> expandToUpstreamClosure(
      List<String> enumerationOrder,
      Map<String, Set<String>> upstream,
      Set<String> seed)
   {
      Set<String> keep = new HashSet<>();
      Deque<String> pending = new ArrayDeque<>(seed);

      while(!pending.isEmpty()) {
         String name = pending.pop();

         if(!keep.add(name)) {
            continue;
         }

         for(String ref : upstream.getOrDefault(name, Set.of())) {
            if(!keep.contains(ref)) {
               pending.push(ref);
            }
         }
      }

      // Emit in enumeration order so upstream (earlier-created) tables precede their dependents; a
      // dangling ref to a name absent from the sheet is naturally dropped here (never in the order).
      List<String> ordered = new ArrayList<>();

      for(String name : enumerationOrder) {
         if(keep.contains(name)) {
            ordered.add(name);
         }
      }

      return ordered;
   }

   static WorksheetStructure.StructureTable buildStructureTable(TableAssembly tableAssembly) {
      WorksheetStructure.StructureTable table = new WorksheetStructure.StructureTable();
      table.setName(tableAssembly.getName());
      table.setTableType(structureTableType(tableAssembly));
      table.setColumns(extractStructureColumns(tableAssembly));
      table.setSource(extractStructureSource(tableAssembly));
      table.setBaseTables(extractStructureBaseTables(tableAssembly));
      table.setJoins(extractStructureJoins(tableAssembly));
      StructureConditions structureConditions =
         extractStructureConditionsAndCoverage(tableAssembly);
      table.setConditions(structureConditions.leaves());
      table.setConditionsCoverage(structureConditions.coverage());
      table.setAggregate(extractStructureAggregate(tableAssembly.getAggregateInfo()));
      table.setSqlAggregate(structureConditions.sqlAggregate());
      table.setSqlAggregateCoverage(structureConditions.sqlAggregateCoverage());
      return table;
   }

   /**
    * Mirrors {@link WorksheetTableService}'s private {@code getTableType} strings exactly, so
    * the construction and introspection endpoints speak the same vocabulary.
    */
   static String structureTableType(TableAssembly tableAssembly) {
      if(tableAssembly instanceof PhysicalBoundTableAssembly) {
         return "physical table";
      }
      // TabularTableAssembly extends BoundTableAssembly, not PhysicalBoundTableAssembly, so the
      // position of this branch is free; it is here to read in the same order as
      // WorksheetTableService's switch. Without it a tabular table falls through to the
      // getSimpleName() default and this endpoint answers "TabularTableAssembly", a type name
      // no caller of the construction endpoint knows.
      else if(tableAssembly instanceof TabularTableAssembly) {
         return "tabular table";
      }
      else if(tableAssembly instanceof MirrorTableAssembly) {
         return "mirror table";
      }
      else if(tableAssembly instanceof RelationalJoinTableAssembly) {
         return "relational join table";
      }
      else if(tableAssembly instanceof SQLBoundTableAssembly) {
         return "sql query table";
      }

      return tableAssembly.getClass().getSimpleName();
   }

   static List<WorksheetStructure.Column> extractStructureColumns(TableAssembly tableAssembly) {
      List<WorksheetStructure.Column> columns = new ArrayList<>();
      ColumnSelection selection = tableAssembly.getColumnSelection(true);

      if(selection == null) {
         return columns;
      }

      for(int i = 0; i < selection.getAttributeCount(); i++) {
         DataRef ref = selection.getAttribute(i);

         if(ref instanceof ColumnRef columnRef) {
            columns.add(createStructureColumn(columnRef));
         }
      }

      return columns;
   }

   private static WorksheetStructure.Column createStructureColumn(ColumnRef columnRef) {
      WorksheetStructure.Column column = new WorksheetStructure.Column();
      column.setName(columnRef.getAttribute());
      column.setAlias(columnRef.getAlias());
      column.setRefType(columnRef.getRefType());
      // ColumnRef.getDescription() returns "" (not null) when unset; normalize to null so an absent
      // description behaves like alias/expression (null when not applicable), matching createColumnMeta.
      column.setDescription(Tool.isEmptyString(columnRef.getDescription()) ? null : columnRef.getDescription());

      if(columnRef.getTypeNode() != null) {
         column.setType(columnRef.getTypeNode().getType());
      }

      if(columnRef.isExpression() && columnRef.getDataRef() instanceof ExpressionRef expressionRef) {
         column.setExpression(expressionRef.getExpression());
      }

      return column;
   }

   /**
    * Source of a bound/sql table. Returns {@code null} for tables with no direct physical
    * source (mirror/join/rotated/unpivot/embedded), matching {@code StructureTable.source}'s
    * documented "null unless a bound/sql table" contract.
    */
   static WorksheetStructure.SourceRef extractStructureSource(TableAssembly tableAssembly) {
      if(!(tableAssembly instanceof BoundTableAssembly boundTable) ||
         boundTable.getSourceInfo() == null)
      {
         return null;
      }

      SourceInfo sourceInfo = boundTable.getSourceInfo();
      WorksheetStructure.SourceRef source = new WorksheetStructure.SourceRef();
      source.setDatasource(sourceInfo.getPrefix());
      source.setTable(sourceInfo.getSource());
      source.setSourceType(sourceInfo.getType());

      if(tableAssembly instanceof SQLBoundTableAssembly &&
         tableAssembly.getInfo() instanceof SQLBoundTableAssemblyInfo sqlInfo &&
         sqlInfo.getQuery() != null && sqlInfo.getQuery().getSQLDefinition() != null)
      {
         source.setSqlText(sqlInfo.getQuery().getSQLDefinition().getSQLString());
      }

      return source;
   }

   /**
    * Names of the tables a composed assembly (mirror/join/rotated/unpivot) is built from.
    * Reuses the same {@code ComposedTableAssembly.getTableNames()} accessor as
    * {@code WorksheetTableService#getBaseTables}.
    */
   static List<String> extractStructureBaseTables(TableAssembly tableAssembly) {
      if(!(tableAssembly instanceof ComposedTableAssembly composed)) {
         return new ArrayList<>();
      }

      String[] names = composed.getTableNames();
      return names == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(names));
   }

   static List<WorksheetStructure.JoinEdge> extractStructureJoins(TableAssembly tableAssembly) {
      List<WorksheetStructure.JoinEdge> joins = new ArrayList<>();

      if(!(tableAssembly instanceof AbstractJoinTableAssembly joinTable)) {
         return joins;
      }

      Enumeration<TableAssemblyOperator> operators = joinTable.getOperators();

      if(operators == null) {
         return joins;
      }

      while(operators.hasMoreElements()) {
         TableAssemblyOperator operator = operators.nextElement();

         if(operator == null) {
            continue;
         }

         for(TableAssemblyOperator.Operator operatorOperator : operator.getOperators()) {
            if(operatorOperator == null || operatorOperator.getLeftTable() == null ||
               operatorOperator.getRightTable() == null)
            {
               continue;
            }

            WorksheetStructure.JoinEdge join = new WorksheetStructure.JoinEdge();
            join.setLeftTable(operatorOperator.getLeftTable());
            join.setRightTable(operatorOperator.getRightTable());

            if(operatorOperator.getLeftAttribute() != null) {
               join.setLeftColumn(operatorOperator.getLeftAttribute().getAttribute());
            }

            if(operatorOperator.getRightAttribute() != null) {
               join.setRightColumn(operatorOperator.getRightAttribute().getAttribute());
            }

            // Same accessor createJoinInfo() uses for its JoinInfo.joinType (operator display
            // name, e.g. "Inner Join"/"Left Outer Join").
            join.setJoinType(operatorOperator.getName());
            joins.add(join);
         }
      }

      return joins;
   }

   /**
    * The condition leaves of one table plus, for free-SQL tables only, how completely the SQL
    * text's WHERE/HAVING could be expressed as leaves ("full", "partial" or "unavailable").
    */
   record StructureConditions(List<WorksheetStructure.ConditionLeaf> leaves, String coverage,
                              WorksheetStructure.AggregateSummary sqlAggregate,
                              String sqlAggregateCoverage)
   {
   }

   static List<WorksheetStructure.ConditionLeaf> extractStructureConditions(
      TableAssembly tableAssembly)
   {
      return extractStructureConditionsAndCoverage(tableAssembly).leaves();
   }

   static StructureConditions extractStructureConditionsAndCoverage(TableAssembly tableAssembly)
   {
      List<WorksheetStructure.ConditionLeaf> conditions = new ArrayList<>();
      ColumnSelection selection = tableAssembly.getColumnSelection(true);
      ColumnSelection privateSelection = tableAssembly.getColumnSelection(false);
      collectStructureConditions(
         tableAssembly.getPreConditionList(), "pre", conditions, null, privateSelection);
      collectStructureConditions(
         tableAssembly.getPreRuntimeConditionList(), "preRuntime", conditions, null,
         privateSelection);
      collectStructureConditions(
         tableAssembly.getPostConditionList(), "post", conditions, null, selection);
      collectStructureConditions(
         tableAssembly.getRankingConditionList(), "ranking", conditions,
         tableAssembly.getAggregateInfo(), selection);
      String coverage = null;
      WorksheetStructure.AggregateSummary sqlAggregate = null;
      String sqlAggregateCoverage = null;

      if(tableAssembly instanceof SQLBoundTableAssembly sqlTable) {
         SqlParse parse = collectSqlConditions(sqlTable, conditions);
         coverage = parse.conditionsCoverage();
         sqlAggregate = parse.sqlAggregate();
         sqlAggregateCoverage = parse.sqlAggregateCoverage();
      }

      return new StructureConditions(conditions, coverage, sqlAggregate, sqlAggregateCoverage);
   }

   /**
    * What one parse of a free-SQL table's text yields: the WHERE/HAVING conditions coverage, and the
    * aggregate the text computes with its own coverage. Each coverage is "full", "partial" or
    * "unavailable".
    */
   record SqlParse(String conditionsCoverage, WorksheetStructure.AggregateSummary sqlAggregate,
                   String sqlAggregateCoverage)
   {
      static final SqlParse UNAVAILABLE = new SqlParse("unavailable", null, "unavailable");
   }

   /**
    * Appends the WHERE/HAVING conditions found in a free-SQL table's text and reads the aggregate
    * the text computes, from ONE parse. The text is parsed as a detached copy; the stored definition
    * is never touched (it is saved unparsed on purpose).
    */
   private static SqlParse collectSqlConditions(SQLBoundTableAssembly table,
                                                List<WorksheetStructure.ConditionLeaf> out)
   {
      if(!(table.getInfo() instanceof SQLBoundTableAssemblyInfo sqlInfo) ||
         sqlInfo.getQuery() == null || sqlInfo.getQuery().getSQLDefinition() == null)
      {
         return SqlParse.UNAVAILABLE;
      }

      List<WorksheetStructure.ConditionLeaf> found = new ArrayList<>();

      try {
         JDBCQuery query = sqlInfo.getQuery();
         String sqlText = query.getSQLDefinition().getSQLString();
         JDBCDataSource ds = query.getDataSource() instanceof JDBCDataSource jds ? jds : null;
         UniformSQL parsed = UniformSQL.parseSubquery(sqlText, ds);

         // null on any partial or lossy parse, including ROLLUP / CUBE / GROUPING SETS
         if(parsed == null) {
            return SqlParse.UNAVAILABLE;
         }

         SqlAggregate aggregate = analyzeSqlAggregateSafely(parsed, table);

         return sqlParse(aggregate, table.getName(), () -> {
            // join predicates are not filters (mirrors QueryManagerService.getQueryCondition)
            parsed.removeAllJoins();
            boolean[] degraded = { false };
            XSelection selection = parsed.getSelection();
            walkSqlCondition(effectiveSqlRoot(parsed.getWhere()), null, null, "pre", 0, selection,
                             degraded, found);
            walkSqlCondition(effectiveSqlRoot(parsed.getHaving()), null, null, "post", 0,
                             selection, degraded, found);
            out.addAll(found);
            return degraded[0] ? "partial" : "full";
         });
      }
      catch(Exception ex) {
         log.debug("Could not extract the SQL conditions of table {}", table.getName(), ex);
         return SqlParse.UNAVAILABLE;
      }
   }

   /**
    * Combines an already-read aggregate with the conditions walk. A walk failure makes only the
    * conditions coverage "unavailable"; the aggregate read from the same parse is kept.
    */
   static SqlParse sqlParse(SqlAggregate aggregate, String tableName,
                            java.util.concurrent.Callable<String> conditionsWalk)
   {
      try {
         return new SqlParse(conditionsWalk.call(), aggregate.summary(), aggregate.coverage());
      }
      catch(Exception ex) {
         log.debug("Could not extract the SQL conditions of table {}", tableName, ex);
         return new SqlParse("unavailable", aggregate.summary(), aggregate.coverage());
      }
   }

   /** The aggregate a free-SQL table's text computes, and how completely it was read. */
   record SqlAggregate(WorksheetStructure.AggregateSummary summary, String coverage) {
      static final SqlAggregate UNAVAILABLE = new SqlAggregate(null, "unavailable");
   }

   private static SqlAggregate analyzeSqlAggregateSafely(UniformSQL parsed, SQLBoundTableAssembly table) {
      try {
         return analyzeSqlAggregate(parsed, sqlWorksheetColumns(table));
      }
      catch(Exception ex) {
         log.debug("Could not read the SQL aggregate of table {}", table.getName(), ex);
         return SqlAggregate.UNAVAILABLE;
      }
   }

   /**
    * Reads the aggregate from the parsed select list and GROUP BY, text only (no AST). A select item
    * that is one aggregate call is a measure with its formula; any other item containing an
    * aggregate is an expression measure. GROUP BY items map to select items by ordinal, else alias,
    * else collapsed text, else unqualified column name. Each select item maps to a worksheet column
    * by name, else by position when the column counts are equal and that column is not taken (see
    * sqlOutputColumns); an unmapped item keeps its own name and, when the text aggregates anything,
    * makes the coverage "partial". DISTINCT groups
    * by every non-aggregate output column; aggregates without GROUP BY are a whole-table aggregate.
    * A window function or a {@code *} / {@code t.*} item, or a GROUP BY item matching no select item,
    * makes the coverage "partial". Null summary when the text aggregates nothing.
    */
   static SqlAggregate analyzeSqlAggregate(UniformSQL parsed, List<String> worksheetColumns) {
      XSelection selection = parsed.getSelection();
      int count = selection == null ? 0 : selection.getColumnCount();
      boolean partial = false;
      // an unmapped output name only matters when something is aggregated
      boolean mappingPartial = false;
      List<String> mapped = sqlOutputColumns(selection, worksheetColumns);
      List<String> outputs = new ArrayList<>();
      List<Boolean> measures = new ArrayList<>();
      WorksheetStructure.AggregateSummary summary = new WorksheetStructure.AggregateSummary();

      for(int i = 0; i < count; i++) {
         String text = collapseSqlText(selection.getColumn(i));
         String output = mapped.get(i);

         if(output == null) {
            // neither a name match nor a free positional match: keep the item's own name
            output = sqlItemName(selection, i);
            mappingPartial = true;
         }

         outputs.add(output);

         if("*".equals(text) || text.endsWith(".*") || isSqlWindowItem(text)) {
            partial = true;
         }

         SqlAggregateCall call = sqlAggregateCall(text);
         boolean expression = call == null && containsSqlAggregate(text);
         measures.add(call != null || expression);

         if(call != null) {
            WorksheetStructure.AggMeasure measure = new WorksheetStructure.AggMeasure();
            measure.setField(call.field());
            measure.setFormula(call.formula());
            measure.setColumn(output);
            summary.getAggregates().add(measure);
         }
         else if(expression) {
            WorksheetStructure.AggMeasure measure = new WorksheetStructure.AggMeasure();
            measure.setColumn(output);
            measure.setExpression(text);
            summary.getAggregates().add(measure);
         }
      }

      Set<String> grouped = new LinkedHashSet<>();
      Object[] groups = parsed.getGroupBy();

      for(int g = 0; groups != null && g < groups.length; g++) {
         String groupText = collapseSqlText(String.valueOf(groups[g]));
         int index = sqlGroupByIndex(selection, groupText);

         if(index >= 0) {
            grouped.add(outputs.get(index));
         }
         else {
            // an out-of-range ordinal names no column; say what it was
            grouped.add(groupText.matches("\\d{1,9}") ? "GROUP BY ordinal " + groupText : groupText);
            partial = true;
         }
      }

      if(parsed.isDistinct()) {
         for(int i = 0; i < count; i++) {
            if(!measures.get(i)) {
               grouped.add(outputs.get(i));
            }
         }
      }

      for(String field : grouped) {
         WorksheetStructure.AggGroupBy groupBy = new WorksheetStructure.AggGroupBy();
         groupBy.setField(field);
         summary.getGroupBy().add(groupBy);
      }

      boolean aggregated = !summary.getGroupBy().isEmpty() || !summary.getAggregates().isEmpty();
      partial = partial || aggregated && mappingPartial;
      return new SqlAggregate(aggregated ? summary : null, partial ? "partial" : "full");
   }

   /**
    * The select item a GROUP BY item names: by ordinal (the text "1" is the first item), else by
    * alias, else by collapsed text (case-insensitive, as sqlFieldName matches expressions). -1 when
    * none matches.
    */
   static int sqlGroupByIndex(XSelection selection, String groupText) {
      int count = selection == null ? 0 : selection.getColumnCount();

      if(groupText.matches("\\d{1,9}")) {
         int ordinal = Integer.parseInt(groupText) - 1;
         return ordinal >= 0 && ordinal < count ? ordinal : -1;
      }

      for(int i = 0; i < count; i++) {
         String alias = selection.getAlias(i);

         if(alias != null && !alias.isEmpty() && alias.equalsIgnoreCase(groupText)) {
            return i;
         }
      }

      for(int i = 0; i < count; i++) {
         if(collapseSqlText(selection.getColumn(i)).equalsIgnoreCase(groupText)) {
            return i;
         }
      }

      // last: a plain column compared by unqualified name, e.g. GROUP BY region for a.region. Only
      // when the GROUP BY text is itself unqualified or carries the item's own qualifier (so
      // GROUP BY a.region never matches b.region), and exactly one plain select item matches
      if(groupText.contains("(")) {
         return -1;
      }

      String bare = unqualifiedSqlName(groupText);
      String qualifier = sqlQualifier(groupText);
      int found = -1;

      for(int i = 0; i < count; i++) {
         String text = collapseSqlText(selection.getColumn(i));

         if(!text.contains("(") && unqualifiedSqlName(text).equalsIgnoreCase(bare) &&
            (qualifier.isEmpty() || qualifier.equalsIgnoreCase(sqlQualifier(text))))
         {
            if(found >= 0) {
               return -1;
            }

            found = i;
         }
      }

      return found;
   }

   /**
    * The qualifier of a column reference (the text before its last dot, quotes removed, as
    * unqualifiedSqlName splits it), or "" when it has none.
    */
   static String sqlQualifier(String text) {
      String name = text == null ? "" : text.trim();
      int dot = name.lastIndexOf('.');
      return dot < 0 ? "" : unqualifiedSqlName(name.substring(0, dot));
   }

   /**
    * The worksheet column each select item produces (null when unmapped). Name matches are
    * resolved first for every item: the worksheet column whose name equals the item's name
    * (case-insensitive, returned in the worksheet's spelling) and that no earlier item took. Then
    * a still-unmapped item takes the column at its own position, only when the worksheet and
    * select-list column counts are equal and that column was not already taken. No two items
    * ever map to the same column.
    */
   static List<String> sqlOutputColumns(XSelection selection, List<String> worksheetColumns) {
      int count = selection == null ? 0 : selection.getColumnCount();
      List<String> mapped = new ArrayList<>(Collections.nCopies(count, (String) null));
      Set<String> taken = new HashSet<>();

      for(int i = 0; i < count; i++) {
         String name = sqlItemName(selection, i);

         for(String column : worksheetColumns) {
            if(column != null && column.equalsIgnoreCase(name) &&
               taken.add(column.toUpperCase(Locale.ROOT)))
            {
               mapped.set(i, column);
               break;
            }
         }
      }

      if(worksheetColumns.size() == count) {
         for(int i = 0; i < count; i++) {
            String column = worksheetColumns.get(i);

            if(mapped.get(i) == null && column != null &&
               taken.add(column.toUpperCase(Locale.ROOT)))
            {
               mapped.set(i, column);
            }
         }
      }

      return mapped;
   }

   /**
    * A select item's own output name: its alias, else its unqualified column text for a plain
    * column, else its collapsed text (an unaliased expression).
    */
   static String sqlItemName(XSelection selection, int index) {
      String alias = selection.getAlias(index);

      if(alias != null && !alias.isEmpty()) {
         return alias;
      }

      String text = collapseSqlText(selection.getColumn(index));
      return text.contains("(") ? text : unqualifiedSqlName(text);
   }

   /** The table's private (full) column list in order: the SQL output columns come first. */
   private static List<String> sqlWorksheetColumns(SQLBoundTableAssembly table) {
      List<String> names = new ArrayList<>();
      ColumnSelection columns = table.getColumnSelection(false);

      for(int i = 0; columns != null && i < columns.getAttributeCount(); i++) {
         DataRef ref = columns.getAttribute(i);
         names.add(ref instanceof ColumnRef column ? column.getAttribute() : ref == null ? null : ref.getName());
      }

      return names;
   }

   /**
    * @param junction the junction joining this node to the element before it in the flat
    *                 leaf order (null for the first element of the phase). The first leaf of a
    *                 nested group carries the junction joining the group to its predecessor;
    *                 later leaves carry the group's own relation.
    * @param junctionLevel the depth of the set {@code junction} belongs to (null with no junction).
    *                 A set walked at {@code depth} gives its own relation that depth, so the first
    *                 leaf of a nested group keeps the outer set's depth.
    */
   private static void walkSqlCondition(XFilterNode node, String junction, Integer junctionLevel,
                                        String phase, int depth, XSelection selection,
                                        boolean[] degraded,
                                        List<WorksheetStructure.ConditionLeaf> out)
   {
      if(node == null) {
         return;
      }

      if(node instanceof XSet set) {
         String relation = set.getRelation();
         boolean and = XSet.AND.equalsIgnoreCase(relation);

         // a NOT group is not flattened (no De Morgan); neither is a set that is neither AND
         // nor OR (e.g. a truth test)
         if(set.isIsNot() || (!and && !XSet.OR.equalsIgnoreCase(relation))) {
            addSqlLeaf(textOnlySqlLeaf(node, phase), junction, junctionLevel, depth, out);
            degraded[0] = true;
            return;
         }

         String own = and ? "AND" : "OR";
         List<XFilterNode> children = effectiveSqlChildren(set);

         for(int i = 0; i < children.size(); i++) {
            walkSqlCondition(children.get(i), i == 0 ? junction : own,
                             i == 0 ? junctionLevel : Integer.valueOf(depth), phase, depth + 1,
                             selection, degraded, out);
         }

         return;
      }

      WorksheetStructure.ConditionLeaf leaf = sqlConditionLeaf(node, phase, selection);

      if(leaf.getOperation() == null || leaf.getField() == null) {
         degraded[0] = true;
      }

      addSqlLeaf(leaf, junction, junctionLevel, depth, out);
   }

   /**
    * The parser wraps a clause in several single-purpose sets (including empty ones) and chains
    * same-relation conditions right-nested; this finds the set the SQL text actually spells.
    */
   private static XFilterNode effectiveSqlRoot(XFilterNode root) {
      if(!(root instanceof XSet set) || !isPlainSqlSet(set)) {
         return root;
      }

      List<XFilterNode> children = effectiveSqlChildren(set);
      return children.size() == 1 ? children.get(0) : root;
   }

   private static boolean isPlainSqlSet(XSet set) {
      return !set.isIsNot() &&
         (XSet.AND.equalsIgnoreCase(set.getRelation()) || XSet.OR.equalsIgnoreCase(set.getRelation()));
   }

   /**
    * The children of a set with empty sets dropped, single-child sets unwrapped and sets of the
    * same relation spliced in, so only a genuinely parenthesised group stays a nested set.
    */
   private static List<XFilterNode> effectiveSqlChildren(XSet set) {
      List<XFilterNode> result = new ArrayList<>();

      for(int i = 0; i < set.getChildCount(); i++) {
         if(!(set.getChild(i) instanceof XFilterNode child)) {
            continue;
         }

         if(child instanceof XSet childSet) {
            if(childSet.getChildCount() == 0) {
               continue;
            }

            if(isPlainSqlSet(childSet)) {
               List<XFilterNode> inner = effectiveSqlChildren(childSet);

               if(inner.size() <= 1 ||
                  String.valueOf(set.getRelation()).equalsIgnoreCase(childSet.getRelation()))
               {
                  result.addAll(inner);
                  continue;
               }
            }
         }

         result.add(child);
      }

      return result;
   }

   private static void addSqlLeaf(WorksheetStructure.ConditionLeaf leaf, String junction,
                                  Integer junctionLevel, int depth,
                                  List<WorksheetStructure.ConditionLeaf> out)
   {
      leaf.setJunction(junction);
      leaf.setJunctionLevel(junction == null ? null : junctionLevel);

      // the WHERE/HAVING root set is depth 1; anything deeper sits in a nested group
      if(depth > 1) {
         leaf.setGrouped(true);
      }

      out.add(leaf);
   }

   private static WorksheetStructure.ConditionLeaf textOnlySqlLeaf(XFilterNode node,
                                                                    String phase)
   {
      WorksheetStructure.ConditionLeaf leaf = new WorksheetStructure.ConditionLeaf();
      leaf.setPhase(phase);
      leaf.setSource("sql");
      leaf.setText(normalizeSqlText(node.toString()));
      return leaf;
   }

   private static WorksheetStructure.ConditionLeaf sqlConditionLeaf(XFilterNode node,
                                                                     String phase,
                                                                     XSelection selection)
   {
      WorksheetStructure.ConditionLeaf leaf = textOnlySqlLeaf(node, phase);
      XExpression left = null;
      List<XExpression> operands = new ArrayList<>();
      String op = null;

      if(node instanceof XTrinaryCondition tri) {
         if("BETWEEN".equalsIgnoreCase(tri.getOp())) {
            op = "BETWEEN";
            left = tri.getExpression1();
            operands.add(tri.getExpression2());
            operands.add(tri.getExpression3());
         }
      }
      else if(node instanceof XBinaryCondition bin) {
         op = bin.getOp() == null ? null : bin.getOp().toUpperCase();
         left = bin.getExpression1();
         operands.add(bin.getExpression2());
      }
      else if(node instanceof XUnaryCondition un) {
         if("IS NULL".equalsIgnoreCase(un.getOp())) {
            op = "IS NULL";
            left = un.getExpression1();
         }
      }

      String operation = null;
      boolean negated = node.isIsNot();
      Boolean equal = null;

      if(op != null) {
         switch(op) {
         case "=" -> operation = structureOperationName(XCondition.EQUAL_TO);
         case "<>", "!=" -> {
            operation = structureOperationName(XCondition.EQUAL_TO);
            negated = !negated;
         }
         case ">" -> {
            operation = structureOperationName(XCondition.GREATER_THAN);
            equal = false;
         }
         case ">=" -> {
            operation = structureOperationName(XCondition.GREATER_THAN);
            equal = true;
         }
         case "<" -> {
            operation = structureOperationName(XCondition.LESS_THAN);
            equal = false;
         }
         case "<=" -> {
            operation = structureOperationName(XCondition.LESS_THAN);
            equal = true;
         }
         case "LIKE" -> operation = structureOperationName(XCondition.LIKE);
         case "IN" -> operation = structureOperationName(XCondition.ONE_OF);
         case "BETWEEN" -> operation = structureOperationName(XCondition.BETWEEN);
         case "IS NULL" -> operation = structureOperationName(XCondition.NULL);
         default -> { }
         }
      }

      String field = operation == null ? null : sqlFieldName(left, selection);

      if(operation == null || field == null) {
         return leaf;
      }

      leaf.setOperation(operation);
      leaf.setField(field);
      leaf.setNegated(negated);
      leaf.setEqual(equal);
      List<String> values = new ArrayList<>();

      for(XExpression operand : operands) {
         addSqlLiteralValues(operand, values);
      }

      leaf.setValues(values);
      return leaf;
   }

   /**
    * Only VALUE literals give raw values; subqueries, expressions, fields and variables stay
    * out (the leaf's text carries them), so a value-less leaf is never an equivalence proof.
    */
   private static void addSqlLiteralValues(XExpression operand, List<String> values) {
      if(operand == null || operand.getValue() == null) {
         return;
      }

      if(XExpression.EXPRESSION.equals(operand.getType())) {
         addSqlExpressionLiterals(operand, values);
         return;
      }

      if(!XExpression.VALUE.equals(operand.getType())) {
         return;
      }

      addSqlLiteralValues(operand.getValue(), values);
   }

   private static void addSqlLiteralValues(Object value, List<String> values) {
      if(value instanceof Object[] array) {
         for(Object item : array) {
            values.add(String.valueOf(item));
         }
      }
      else if(value instanceof java.util.Collection<?> collection) {
         for(Object item : collection) {
            values.add(String.valueOf(item));
         }
      }
      else if(value != null) {
         values.add(unquoteSqlLiteral(String.valueOf(value)));
      }
   }

   /**
    * The parser keeps the quotes of a string literal in the value; a comparison against the
    * data needs the literal itself.
    */
   private static String unquoteSqlLiteral(String text) {
      String t = text.trim();

      if(t.length() >= 2 && t.startsWith("'") && t.endsWith("'")) {
         return t.substring(1, t.length() - 1).replace("''", "'");
      }

      return text;
   }

   /**
    * LIKE patterns and IN lists arrive as EXPRESSION text rather than VALUE; a pure literal
    * (one quoted string, or a parenthesised list of quoted strings/numbers) is decoded, anything
    * else yields no values.
    */
   private static void addSqlExpressionLiterals(XExpression operand, List<String> values) {
      String text = String.valueOf(operand.getValue()).trim();

      if(text.startsWith("(") && text.endsWith(")")) {
         text = text.substring(1, text.length() - 1);
      }

      List<String> found = new ArrayList<>();
      java.util.regex.Matcher m = SQL_LITERAL_LIST.matcher(text);
      int end = 0;

      while(m.find()) {
         if(m.start() != end) {
            return;
         }

         String token = m.group(1);
         found.add(token.startsWith("'") ? unquoteSqlLiteral(token) : token);
         end = m.end();
      }

      if(end == text.length() && !found.isEmpty()) {
         values.addAll(found);
      }
   }

   private static final java.util.regex.Pattern SQL_LITERAL_LIST = java.util.regex.Pattern.compile(
      "\\s*('(?:[^']|'')*'|-?\\d+(?:\\.\\d+)?)\\s*(?:,|$)");

   private static String sqlFieldName(XExpression left, XSelection selection) {
      if(left == null || left.getValue() == null) {
         return null;
      }

      String text = String.valueOf(left.getValue());

      if(XExpression.FIELD.equals(left.getType())) {
         String bare = unqualifiedSqlName(text);

         for(int i = 0; selection != null && i < selection.getColumnCount(); i++) {
            String alias = selection.getAlias(i);

            if(alias != null && !alias.isEmpty() &&
               unqualifiedSqlName(selection.getColumn(i)).equalsIgnoreCase(bare))
            {
               return alias;
            }
         }

         return bare;
      }

      if(XExpression.EXPRESSION.equals(left.getType())) {
         String wanted = collapseSqlText(text);

         for(int i = 0; selection != null && i < selection.getColumnCount(); i++) {
            if(collapseSqlText(selection.getColumn(i)).equalsIgnoreCase(wanted)) {
               String alias = selection.getAlias(i);
               return alias != null && !alias.isEmpty() ? alias : selection.getColumn(i);
            }
         }
      }

      return null;
   }

   private static String normalizeSqlText(String text) {
      return collapseSqlText(text).replace("( ", "(").replace(" )", ")");
   }

   private static String collapseSqlText(String text) {
      return text == null ? "" : text.trim().replaceAll("\\s+", " ");
   }

   private static String unqualifiedSqlName(String text) {
      String name = text == null ? "" : text.trim();
      int dot = name.lastIndexOf('.');

      if(dot >= 0) {
         name = name.substring(dot + 1);
      }

      if(name.length() > 1 && (name.startsWith("\"") && name.endsWith("\"") ||
                               name.startsWith("`") && name.endsWith("`")))
      {
         name = name.substring(1, name.length() - 1);
      }

      return name;
   }

   /** The aggregate functions a free-SQL select item is read as (turn-provenance spec 3.7). */
   private static final Set<String> SQL_AGGREGATE_FUNCTIONS = Set.of("SUM", "AVG", "COUNT", "MIN", "MAX");

   /**
    * Resolves AggregateFormula lazily: its class init needs the Spring context, so it must not run
    * during MetadataApiService's own static init.
    */
   private static AggregateFormula sqlAggregateFormula(String function) {
      switch(function) {
      case "SUM": return AggregateFormula.SUM;
      case "AVG": return AggregateFormula.AVG;
      case "COUNT": return AggregateFormula.COUNT_ALL;
      case "MIN": return AggregateFormula.MIN;
      default: return AggregateFormula.MAX;
      }
   }

   private static final java.util.regex.Pattern SQL_AGGREGATE_TOKEN =
      java.util.regex.Pattern.compile("(?i)\\b(SUM|AVG|COUNT|MIN|MAX)\\s*\\(");

   private static final java.util.regex.Pattern SQL_WINDOW_TOKEN =
      java.util.regex.Pattern.compile("(?i)\\bover\\b\\s*(\\(|[a-z_])");

   /**
    * Whether a select item is a window function call: {@code OVER (...)}, {@code OVER(...)} or a
    * named window {@code OVER w}, case-insensitive, outside string literals and quoted identifiers.
    */
   static boolean isSqlWindowItem(String text) {
      return text != null && SQL_WINDOW_TOKEN.matcher(unquotedSqlText(text)).find();
   }

   /**
    * The text with every quoted literal or identifier ('...', "...", `...`, doubled quotes
    * included) replaced by spaces, so keyword matching never looks inside quotes.
    */
   static String unquotedSqlText(String text) {
      StringBuilder out = new StringBuilder(text.length());
      char quote = 0;

      for(int i = 0; i < text.length(); i++) {
         char c = text.charAt(i);

         if(quote != 0) {
            if(c == quote) {
               if(i + 1 < text.length() && text.charAt(i + 1) == quote) {
                  out.append(' ');
                  i++;
               }
               else {
                  quote = 0;
               }
            }

            out.append(' ');
            continue;
         }

         if(c == '\'' || c == '"' || c == '`') {
            quote = c;
            out.append(' ');
         }
         else {
            out.append(c);
         }
      }

      return out.toString();
   }

   private static final java.util.regex.Pattern SQL_DISTINCT_PREFIX =
      java.util.regex.Pattern.compile("(?i)^distinct\\b");

   /** One select item read as a single aggregate call: {@code formula} over {@code field}. */
   record SqlAggregateCall(String formula, String field) {
   }

   /**
    * Reads a select item as {@code FN(...)} with FN one of SUM / AVG / COUNT / MIN / MAX, only when
    * the paren matching the one after FN is the item's last character (balanced parens, string
    * literals skipped). {@code COUNT(DISTINCT x)} is a distinct count of {@code x}; any other inner
    * text, e.g. a CASE expression, is the field. Text only, no AST.
    */
   static SqlAggregateCall sqlAggregateCall(String text) {
      String item = collapseSqlText(text);
      int open = item.indexOf('(');

      if(open <= 0 || !item.endsWith(")")) {
         return null;
      }

      String function = item.substring(0, open).trim().toUpperCase(Locale.ROOT);

      if(!SQL_AGGREGATE_FUNCTIONS.contains(function) ||
         matchingSqlParen(item, open) != item.length() - 1)
      {
         return null;
      }

      AggregateFormula formula = sqlAggregateFormula(function);

      String inner = item.substring(open + 1, item.length() - 1).trim();

      Matcher distinct = SQL_DISTINCT_PREFIX.matcher(inner);

      if(formula == AggregateFormula.COUNT_ALL && distinct.find()) {
         String field = inner.substring(distinct.end()).trim();

         if(field.startsWith("(") && matchingSqlParen(field, 0) == field.length() - 1) {
            field = field.substring(1, field.length() - 1).trim();
         }

         return new SqlAggregateCall(AggregateFormula.COUNT_DISTINCT.getName(), field);
      }

      return new SqlAggregateCall(formula.getName(), inner);
   }

   /**
    * Whether the text contains an aggregate function call anywhere outside string literals and
    * quoted identifiers, so {@code 'SUM(x)' AS label} is not an aggregate expression.
    */
   static boolean containsSqlAggregate(String text) {
      return text != null && SQL_AGGREGATE_TOKEN.matcher(unquotedSqlText(text)).find();
   }

   /** The index of the paren closing the one at {@code open}, or -1; quoted literals and identifiers are skipped. */
   static int matchingSqlParen(String text, int open) {
      int depth = 0;
      char quote = 0;

      for(int i = open; i < text.length(); i++) {
         char c = text.charAt(i);

         if(quote != 0) {
            if(c == quote) {
               if(i + 1 < text.length() && text.charAt(i + 1) == quote) {
                  i++;
               }
               else {
                  quote = 0;
               }
            }

            continue;
         }

         if(c == '\'' || c == '"' || c == '`') {
            quote = c;
         }
         else if(c == '(') {
            depth++;
         }
         else if(c == ')' && --depth == 0) {
            return i;
         }
      }

      return -1;
   }

   /**
    * Walks one {@link ConditionListWrapper}'s alternating ConditionItem/JunctionOperator list.
    * Non-{@link Condition} {@link XCondition} implementations (e.g. correlated/asset conditions)
    * still yield a leaf with field/operation/negated/phase — just no values, since
    * {@code getValueCount()}/{@code getValue(int)} aren't declared on the {@code XCondition}
    * interface itself.
    */
   static void collectStructureConditions(ConditionListWrapper wrapper, String phase,
                                          List<WorksheetStructure.ConditionLeaf> out)
   {
      collectStructureConditions(wrapper, phase, out, null);
   }

   static void collectStructureConditions(ConditionListWrapper wrapper, String phase,
                                          List<WorksheetStructure.ConditionLeaf> out,
                                          AggregateInfo aggregateInfo)
   {
      collectStructureConditions(wrapper, phase, out, aggregateInfo, null);
   }

   /**
    * @param selection the owning table's column selection, used to resolve the exposed
    *                  {@code column} of a condition whose own ref carries no alias; may be null.
    */
   static void collectStructureConditions(ConditionListWrapper wrapper, String phase,
                                          List<WorksheetStructure.ConditionLeaf> out,
                                          AggregateInfo aggregateInfo, ColumnSelection selection)
   {
      if(wrapper == null || wrapper.getConditionList() == null) {
         return;
      }

      ConditionList list = wrapper.getConditionList();

      for(int i = 0; i < list.getSize(); i++) {
         if(!list.isConditionItem(i)) {
            continue;
         }

         ConditionItem item = list.getConditionItem(i);
         XCondition xCondition = item.getXCondition();

         if(xCondition == null) {
            continue;
         }

         WorksheetStructure.ConditionLeaf leaf = new WorksheetStructure.ConditionLeaf();
         leaf.setField(item.getAttribute() != null ? item.getAttribute().getAttribute() : null);
         leaf.setOperation(structureOperationName(xCondition.getOperation()));
         leaf.setNegated(xCondition.isNegated());
         leaf.setPhase(phase);
         leaf.setColumn(exposedConditionColumn(item.getAttribute(), leaf.getField(), selection));

         if(xCondition instanceof Condition eqCondition) {
            leaf.setEqual(eqCondition.isEqual());
         }

         if(xCondition instanceof RankingCondition rc) {
            leaf.setOf(WorksheetReadService.rankingOf(rc.getDataRef(), aggregateInfo));
         }

         // The junction PRECEDING this item (joining it to the previous leaf) sits at i - 1;
         // the first leaf in a phase has none.
         if(i > 0 && list.isJunctionOperator(i - 1)) {
            leaf.setJunction(list.getJunction(i - 1) == JunctionOperator.OR ? "OR" : "AND");
            // the junction's own level decides precedence, not the items' levels
            // (ConditionListHandler splits on the junctions of the current level)
            leaf.setJunctionLevel(list.getJunctionOperator(i - 1).getLevel());
         }

         if(xCondition instanceof Condition condition) {
            List<String> values = new ArrayList<>();
            List<WorksheetStructure.Operand> operands = new ArrayList<>();

            for(int v = 0; v < condition.getValueCount(); v++) {
               Object value = condition.getValue(v);

               // Only stringify plain scalar values; skip parameter/session/sub-query objects
               // (e.g. UserVariable, DataRef) rather than dumping an opaque toString().
               if(value instanceof String || value instanceof Number ||
                  value instanceof Boolean || value instanceof java.util.Date)
               {
                  values.add(String.valueOf(value));
               }
               else {
                  WorksheetStructure.Operand operand = structureOperand(value);

                  if(operand != null) {
                     operands.add(operand);
                  }
               }
            }

            leaf.setValues(values);

            if(!operands.isEmpty()) {
               leaf.setOperands(operands);
            }
         }

         out.add(leaf);
      }
   }

   /** The ref's own exposed name: its alias when it is a ColumnRef with one, else null. */
   private static String refAlias(DataRef ref) {
      if(ref instanceof ColumnRef column && column.getAlias() != null &&
         !column.getAlias().isEmpty())
      {
         return column.getAlias();
      }

      return null;
   }

   private static String exposedName(DataRef ref) {
      String alias = refAlias(ref);

      if(alias != null) {
         return alias;
      }

      String name = ref.getAttribute();
      name = name != null && !name.isEmpty() ? name : ref.getName();
      return name != null && !name.isEmpty() ? name : null;
   }

   /** The column the table exposes for a condition ref; null when it equals field or is unknown. */
   private static String exposedConditionColumn(DataRef ref, String field,
                                                ColumnSelection selection)
   {
      if(ref == null) {
         return null;
      }

      DataRef base = ref instanceof AggregateRef aggregate && aggregate.getDataRef() != null ?
         aggregate.getDataRef() : ref;
      String column = refAlias(base);

      if(column == null && selection != null) {
         column = refAlias(selection.findAttribute(base));
      }

      return column != null && !column.equals(field) ? column : null;
   }

   private static WorksheetStructure.Operand structureOperand(Object value) {
      if(value instanceof SubQueryValue sub) {
         String column = sub.getAttribute() != null ? exposedName(sub.getAttribute()) : null;

         if(sub.getQuery() == null || sub.getQuery().isEmpty() || column == null) {
            return null;
         }

         StringBuilder text = new StringBuilder("(SELECT ");
         text.append(column).append(" FROM ").append(sub.getQuery());

         if(sub.getSubAttribute() != null && sub.getMainAttribute() != null) {
            String subName = exposedName(sub.getSubAttribute());
            String mainName = exposedName(sub.getMainAttribute());

            if(subName != null && mainName != null) {
               text.append(" WHERE ").append(sub.getQuery()).append('.')
                  .append(subName).append(" = ").append(mainName);
            }
         }

         text.append(')');
         return new WorksheetStructure.Operand("subquery", text.toString(), null);
      }

      if(value instanceof DataRef ref) {
         String name = exposedName(ref);
         return name == null ? null : new WorksheetStructure.Operand("field", name, null);
      }

      if(value instanceof inetsoft.uql.schema.UserVariable variable) {
         return new WorksheetStructure.Operand("variable", "$(" + variable.getName() + ")", null);
      }

      if(value instanceof ExpressionValue expression) {
         return expression.getExpression() == null ? null : new WorksheetStructure.Operand(
            "expression", expression.getExpression(), expression.getType());
      }

      if(value != null) {
         String text = String.valueOf(value);

         if(!text.matches("[\\w.$]+@[0-9a-fA-F]+")) {
            return new WorksheetStructure.Operand("expression", text, null);
         }
      }

      return null;
   }

   /**
    * No StyleBI helper converts an {@link XCondition} operation int to a name (confirmed: no
    * {@code getOperationName} exists anywhere in this codebase; {@link Condition#toString()}
    * inlines a private, localized switch). Uses the {@link XCondition} constant names
    * themselves so the vocabulary is stable and self-documenting for API consumers.
    */
   private static String structureOperationName(int operation) {
      return switch(operation) {
         case XCondition.EQUAL_TO -> "EQUAL_TO";
         case XCondition.ONE_OF -> "ONE_OF";
         case XCondition.LESS_THAN -> "LESS_THAN";
         case XCondition.GREATER_THAN -> "GREATER_THAN";
         case XCondition.BETWEEN -> "BETWEEN";
         case XCondition.STARTING_WITH -> "STARTING_WITH";
         case XCondition.CONTAINS -> "CONTAINS";
         case XCondition.NULL -> "NULL";
         case XCondition.TOP_N -> "TOP_N";
         case XCondition.BOTTOM_N -> "BOTTOM_N";
         case XCondition.DATE_IN -> "DATE_IN";
         case XCondition.PSEUDO -> "PSEUDO";
         case XCondition.LIKE -> "LIKE";
         default -> "UNKNOWN(" + operation + ")";
      };
   }

   /**
    * Uses {@link WizDateLevelUtil#getDateGroupLevelName(int)} (package-private in this same
    * package) for date-level names, so the introspection endpoint reports the same vocabulary
    * as the rest of the wiz service layer.
    */
   static WorksheetStructure.AggregateSummary extractStructureAggregate(
      AggregateInfo aggregateInfo)
   {
      if(aggregateInfo == null || aggregateInfo.isEmpty()) {
         return null;
      }

      WorksheetStructure.AggregateSummary summary = new WorksheetStructure.AggregateSummary();

      for(GroupRef groupRef : aggregateInfo.getGroups()) {
         WorksheetStructure.AggGroupBy groupBy = new WorksheetStructure.AggGroupBy();
         groupBy.setField(groupRef.getName());
         groupBy.setDateLevel(WizDateLevelUtil.getDateGroupLevelName(groupRef.getDateGroup()));
         summary.getGroupBy().add(groupBy);
      }

      for(AggregateRef aggregateRef : aggregateInfo.getAggregates()) {
         WorksheetStructure.AggMeasure measure = new WorksheetStructure.AggMeasure();
         measure.setField(aggregateRef.getName());

         if(refAlias(aggregateRef.getDataRef()) != null) {
            String source = aggregateRef.getDataRef().getAttribute();

            if(source != null && !source.isEmpty() && !source.equals(measure.getField())) {
               measure.setSourceField(source);
            }
         }

         measure.setFormula(
            aggregateRef.getFormula() != null ? aggregateRef.getFormula().getName() : null);

         if(aggregateRef.getSecondaryColumn() != null) {
            measure.setSecondaryField(aggregateRef.getSecondaryColumn().getName());
         }

         if(aggregateRef.getN() > 0) {
            measure.setN(String.valueOf(aggregateRef.getN()));
         }

         summary.getAggregates().add(measure);
      }

      return summary;
   }

   /**
    * The declared relationships among a caller-chosen subset of one tabular data source's datasets.
    * Serves {@code POST /datasource/relationships} (item 2, scaled-annotation-target-selection).
    *
    * <p>Tabular-only by construction, with no JDBC branch: {@link TabularCatalogService#resolveProvider}
    * already throws {@link UnsupportedDatasourceException} (mapped to this controller's existing
    * 422 handler) for a JDBC data source, whose runtime never implements {@code TabularCatalogProvider}.
    * A caller passing a JDBC path gets a clean, already-wired 422 -- not a gap, since JDBC subset
    * annotation isn't even wired for paging yet (see {@link #getDatabaseTables}'s own doc).</p>
    *
    * @param dsPath     the datasource name/path.
    * @param datasetIds the caller's chosen dataset id subset. {@code null}/empty is legal and
    *                    answers with an empty relationships list.
    * @param principal  the current user; must have READ on {@code dsPath}.
    */
   public DatasourceRelationshipsResponse getDatasourceRelationships(
      String dsPath, List<String> datasetIds, Principal principal) throws Exception
   {
      if(!dataSourceService.checkPermission(dsPath, ResourceAction.READ, principal)) {
         throw new SecurityException("Access denied to data source: " + dsPath);
      }

      List<OsiRelationship> relationships = tabularCatalogService.listRelationships(dsPath, datasetIds);
      return new DatasourceRelationshipsResponse(relationships);
   }

   /**
    * Gets all tables and their FK relationships for the specified datasource.
    *
    * @param dsName       the datasource name/path.
    * @param nameContains optional case-insensitive substring filter that matches the dataset/table id or the display name.
    *                      {@code null} or blank matches everything. Ignored (as if {@code null})
    *                      when {@code limit} is {@code null}.
    * @param limit         optional page size. {@code null} means "no paging" -- this method
    *                      returns the full table list, exactly as it did before this parameter
    *                      existed. A non-null value switches to the paged path, which for a
    *                      tabular data source never returns relationships (see
    *                      {@link TabularCatalogService#listTables(String, String, int, String)})
    *                      and for a JDBC data source is rejected -- see below.
    * @param cursor        the exact {@code nextCursor} a previous paged call returned, or
    *                      {@code null} for the first page. Ignored when {@code limit} is
    *                      {@code null}.
    * @param principal     the current user.
    * @return tables with catalog/schema/type, plus foreign key relationships (paged responses
    *         carry none).
    * @throws IllegalArgumentException if {@code limit} is non-null for a JDBC data source: JDBC
    *         paging is not implemented yet (see
    *         {@code docs/teams/2026-09-07-tabular-catalog-paging-contract/09-design-dialog-and-persistence.md}
    *         A.5 in the wiz repo) -- a JDBC caller must omit {@code limit}/{@code cursor}/
    *         {@code nameContains} today rather than silently receiving an unpaged full listing.
    */
   public DatasourceTablesResponse getDatabaseTables(
      String dsName, String nameContains, Integer limit, String cursor, Principal principal)
      throws Exception
   {
      if(!dataSourceService.checkPermission(dsName, ResourceAction.READ, principal)) {
         throw new SecurityException("Access denied to data source: " + dsName);
      }

      boolean paged = limit != null;

      // getJDBCDatasource throws clearly if the source doesn't exist or isn't JDBC; call it
      // first so we fail fast before the more expensive metadata connection is opened.
      JDBCDataSource jdbcDataSource;

      try {
         jdbcDataSource = getJDBCDatasource(dsName);
      }
      catch(UnsupportedDatasourceException e) {
         // Not relational, but the connector may still be able to describe its own catalog
         // through TabularCatalogProvider. No line below this branch runs for a non-JDBC source,
         // and none of it changed.
         return paged
            ? tabularCatalogService.listTables(dsName, nameContains, limit, cursor)
            : tabularCatalogService.listTables(dsName);
      }

      if(paged) {
         // JDBC paging is a separate, larger change (skipping the per-table
         // buildRelationships/populatePrimaryKeys calls below, which today run unconditionally)
         // that this round does not implement. Failing loudly here keeps that a documented gap
         // rather than a silent degradation to the unpaged full listing.
         throw new IllegalArgumentException(
            "Paging (nameContains/limit/cursor) is not supported yet for JDBC data source '" +
            dsName + "'; omit these parameters to get the full, unpaged table list.");
      }

      return MetadataCallGuard.call(
         dsName, () -> getJdbcDatabaseTables(dsName, jdbcDataSource, principal));
   }

   /**
    * Lists the tables of a JDBC data source. Opens connections, so callers run it under
    * {@link MetadataCallGuard}.
    */
   private DatasourceTablesResponse getJdbcDatabaseTables(
      String dsName, JDBCDataSource jdbcDataSource, Principal principal)
      throws Exception
   {
      DefaultMetaDataProvider metaDataProvider = getMetaDataProvider(dsName);

      if(metaDataProvider == null) {
         throw new Exception("No meta data provider found for data source " + dsName);
      }

      // Partition probe: identify Postgres partition/inheritance children up-front
      // so we can drop them from the response (they're implementation detail,
      // not user-facing tables). On any probe error we fall open — log a warning
      // and proceed with an empty set, so a transient catalog issue doesn't block
      // the whole metadata fetch.
      Set<String> partitionChildren = Set.of();
      if(isPostgresDriver(jdbcDataSource)) {
         try(Connection probeConn = new JDBCHandler().getConnection(jdbcDataSource, principal)) {
            partitionChildren = findPostgresPartitionChildren(jdbcDataSource, probeConn);
         }
         catch(Exception e) {
            log.warn("Partition probe failed for '{}'; proceeding without partition filter", dsName, e);
         }
      }

      XNode rootMetaData = MetadataCallGuard.requireMetaData(
         metaDataProvider.getRootMetaData(XUtil.OUTER_MOSE_LAYER_DATABASE), dsName);
      MetadataCallGuard.markConnected();

      XNode typeQuery = new XNode();
      typeQuery.setAttribute("type", "TABLETYPES");
      XNode tableTypeList =
         MetadataCallGuard.requireMetaData(metaDataProvider.getMetaData(typeQuery, true), dsName);

      XNode schemaQuery = new XNode();
      schemaQuery.setAttribute("type", "SCHEMAS");
      XNode schemaList =
         MetadataCallGuard.requireMetaData(metaDataProvider.getMetaData(schemaQuery, true), dsName);
      schemaList = filterSystemSchemaTree(schemaList, jdbcDataSource);

      // If the database has no schema hierarchy, schemaList itself becomes the single leaf node
      // (with no schema attributes), which causes the table query to run without a schema filter.
      List<XNode> schemaNodes = new ArrayList<>();
      collectLeafNodes(schemaList, schemaNodes);

      List<DatabaseTableInfo> tables = new ArrayList<>();

      for(XNode schemaNode : schemaNodes) {
         for(int i = 0; i < tableTypeList.getChildCount(); i++) {
            XNode typeNode = tableTypeList.getChild(i);
            String tableType = typeNode.getName();

            if(!SUPPORTED_TABLE_TYPES.contains(tableType)) {
               continue;
            }

            XNode tableQuery = new XNode();
            tableQuery.setAttribute("type", "SCHEMATABLES_" + tableType);
            tableQuery.setAttribute("tableType", tableType);
            copySchemaAttribute(schemaNode, tableQuery, "supportCatalog");
            copySchemaAttribute(schemaNode, tableQuery, "catalog");
            copySchemaAttribute(schemaNode, tableQuery, "catalogSep");
            copySchemaAttribute(schemaNode, tableQuery, "schema");

            XNode tableList = MetadataCallGuard.requireMetaData(
               metaDataProvider.getMetaData(tableQuery, true), dsName);

            for(int j = 0; j < tableList.getChildCount(); j++) {
               XNode tableNode = tableList.getChild(j);
               String tableName = tableNode.getName();
               String catalog = (String) tableNode.getAttribute("catalog");
               String schema = (String) tableNode.getAttribute("schema");

               if(isPartitionChild(schema, tableName, partitionChildren)) {
                  continue;
               }

               DatabaseTableInfo info = new DatabaseTableInfo();
               info.setType(tableType);
               info.setDatabase(dsName);
               info.setCatalog(catalog);
               info.setSchema(schema);
               info.setTable(tableName);
               info.setAssetData(buildTableAssetEntry(
                  jdbcDataSource, tableNode, dsName, catalog, schema, tableName, rootMetaData));
               tables.add(info);
            }
         }
      }

      List<OsiRelationship> relationships = buildRelationships(metaDataProvider, tables);
      populatePrimaryKeys(metaDataProvider, tables);

      DatasourceTablesResponse response = new DatasourceTablesResponse();
      response.setTables(tables);
      response.setRelationships(relationships);
      return response;
   }

   // Package-private so a test can drive the real filter rather than only its helper.
   TreeNodeModel filterWizTree(TreeNodeModel node) {
      return filterWizTree(node, new HashMap<>(), new HashMap<>());
   }

   private TreeNodeModel filterWizTree(
      TreeNodeModel node,
      Map<String, SystemFilter> filterCache,
      Map<String, Set<String>> partitionCache)
   {
      if(node == null) {
         return null;
      }

      AssetEntry entry = node.data() instanceof AssetEntry assetEntry ? assetEntry : null;

      if(shouldHideWizTreeNode(entry, filterCache, partitionCache)) {
         return null;
      }

      TreeNodeModel.Builder builder = TreeNodeModel.builder().from(node);
      builder.children(new ArrayList<>());

      for(TreeNodeModel child : node.children()) {
         TreeNodeModel filteredChild = filterWizTree(child, filterCache, partitionCache);

         if(filteredChild != null) {
            builder.addChildren(filteredChild);
         }
      }

      return builder.build();
   }

   private boolean shouldHideWizTreeNode(
      AssetEntry entry,
      Map<String, SystemFilter> filterCache,
      Map<String, Set<String>> partitionCache)
   {
      if(entry == null || Tool.isEmptyString(entry.getPath())) {
         return false;
      }

      String[] parts = entry.getPath().split("/");

      if(parts.length < 3) {
         return false;
      }

      String tableType = parts[1];

      if(!"TABLE".equalsIgnoreCase(tableType) && !"VIEW".equalsIgnoreCase(tableType)) {
         return false;
      }

      String dsName = parts[0];

      // Partition-child check (Postgres only): TABLE leaves whose qualified name
      // appears in the per-datasource partition set are dropped. Cached lazily
      // because the asset tree can include many tables per datasource.
      if("TABLE".equalsIgnoreCase(tableType)) {
         Set<String> partitions = partitionCache.computeIfAbsent(
            dsName, this::probePartitionsForTree);
         if(isPartitionChild(entry.getPath(), partitions)) {
            return true;
         }
      }

      SystemFilter filter = getSystemFilter(dsName, filterCache);

      if(filter.isEmpty()) {
         return false;
      }

      String catalogOrSchema = parts[2];

      if(matchesSystemName(catalogOrSchema, filter.catalogs) ||
         matchesSystemName(catalogOrSchema, filter.schemas))
      {
         return true;
      }

      return parts.length > 3 && matchesSystemName(parts[3], filter.schemas);
   }

   /**
    * Lazy partition probe for the asset-tree filter. Fail-open: returns empty
    * set on any error so the tree still renders, mirroring getDatabaseTables.
    */
   private Set<String> probePartitionsForTree(String dsName) {
      try {
         JDBCDataSource ds = getJDBCDatasource(dsName);
         if(!isPostgresDriver(ds)) {
            return Set.of();
         }
         // Unlike getDatabaseTables, there's no Principal parameter here: this runs
         // inside a computeIfAbsent lambda during the tree walk, so we resolve the
         // caller from the request-scoped ThreadContext instead.
         try(Connection conn = new JDBCHandler()
               .getConnection(ds, ThreadContext.getContextPrincipal())) {
            return findPostgresPartitionChildren(ds, conn);
         }
      }
      catch(Exception e) {
         log.warn("Partition probe failed for asset tree '{}'; tree will include partitions", dsName, e);
         return Set.of();
      }
   }

   private XNode filterSystemSchemaTree(XNode schemas, JDBCDataSource jdbcDataSource) {
      Set<String> systemCatalogs = getSystemNameSet(jdbcDataSource.getSystemCatalogs());
      Set<String> systemSchemas = getSystemNameSet(jdbcDataSource.getSystemSchemas());

      if(systemCatalogs.isEmpty() && systemSchemas.isEmpty()) {
         return schemas;
      }

      XNode filtered = cloneNodeWithoutChildren(schemas);

      for(int i = 0; i < schemas.getChildCount(); i++) {
         XNode child = filterSystemSchemaNode(schemas.getChild(i), systemCatalogs, systemSchemas);

         if(child != null) {
            filtered.addChild(child, true, false);
         }
      }

      return filtered;
   }

   private XNode filterSystemSchemaNode(XNode node, Set<String> systemCatalogs,
                                        Set<String> systemSchemas)
   {
      String catalogName = (String) node.getAttribute("catalog");
      String schemaName = (String) node.getAttribute("schema");
      String nodeName = node.getName();

      if(matchesSystemName(catalogName, systemCatalogs) ||
         matchesSystemName(schemaName, systemSchemas) ||
         matchesSystemName(nodeName, systemCatalogs) ||
         matchesSystemName(nodeName, systemSchemas))
      {
         return null;
      }

      XNode filtered = cloneNodeWithoutChildren(node);

      for(int i = 0; i < node.getChildCount(); i++) {
         XNode child = filterSystemSchemaNode(node.getChild(i), systemCatalogs, systemSchemas);

         if(child != null) {
            filtered.addChild(child, true, false);
         }
      }

      return filtered;
   }

   private XNode cloneNodeWithoutChildren(XNode node) {
      XNode copy = new XNode(node.getName());
      Enumeration<String> attrNames = node.getAttributeNames();

      while(attrNames.hasMoreElements()) {
         String attrName = attrNames.nextElement();
         copy.setAttribute(attrName, node.getAttribute(attrName));
      }

      return copy;
   }

   private Set<String> getSystemNameSet(String[] values) {
      Set<String> result = new HashSet<>();

      if(values != null) {
         for(String value : values) {
            if(!Tool.isEmptyString(value)) {
               result.add(value.toUpperCase(Locale.ROOT));
            }
         }
      }

      return result;
   }

   private String[] getJdbcSystemCatalogs(String dsName) {
      try {
         return getJDBCDatasource(dsName).getSystemCatalogs();
      }
      catch(Exception e) {
         log.debug("Failed to get system catalogs for '{}'", dsName, e);
         return new String[0];
      }
   }

   private String[] getJdbcSystemSchemas(String dsName) {
      try {
         return getJDBCDatasource(dsName).getSystemSchemas();
      }
      catch(Exception e) {
         log.debug("Failed to get system schemas for '{}'", dsName, e);
         return new String[0];
      }
   }

   private boolean matchesSystemName(String name, Set<String> systemNames) {
      if(Tool.isEmptyString(name)) {
         return false;
      }

      String upper = name.toUpperCase(Locale.ROOT);

      for(String pattern : systemNames) {
         if(pattern.endsWith("*")) {
            if(upper.startsWith(pattern.substring(0, pattern.length() - 1))) {
               return true;
            }
         }
         else if(upper.equals(pattern)) {
            return true;
         }
      }

      return false;
   }

   private SystemFilter getSystemFilter(String dsName, Map<String, SystemFilter> filterCache) {
      return filterCache.computeIfAbsent(dsName, key -> new SystemFilter(
         getSystemNameSet(getJdbcSystemCatalogs(key)),
         getSystemNameSet(getJdbcSystemSchemas(key))));
   }

   private static final class SystemFilter {
      private final Set<String> catalogs;
      private final Set<String> schemas;

      private SystemFilter(Set<String> catalogs, Set<String> schemas) {
         this.catalogs = catalogs;
         this.schemas = schemas;
      }

      private boolean isEmpty() {
         return catalogs.isEmpty() && schemas.isEmpty();
      }
   }

   /**
    * Builds a PHYSICAL_TABLE AssetEntry from the given table node, mirroring the pattern
    * used in QueryManagerService when adding selected tables to a runtime query.
    */
   private AssetEntry buildTableAssetEntry(JDBCDataSource jdbcDataSource, XNode tableNode,
                                            String dsName, String catalog, String schema,
                                            String tableName, XNode rootMetaData)
   {
      String tablePath = JDBCUtil.getTablePath(jdbcDataSource, tableNode);
      String pathArray = buildTablePathArray(
         dsName, tableNode.getAttribute("type"), catalog, schema, tableName);

      AssetEntry entry = new AssetEntry(
         AssetRepository.QUERY_SCOPE, AssetEntry.Type.PHYSICAL_TABLE, tablePath, null);
      entry.setProperty("source", tableName);
      entry.setProperty("prefix", dsName);
      entry.setProperty(AssetEntry.PATH_ARRAY, pathArray);
      entry.setProperty(XSourceInfo.CATALOG, catalog);
      entry.setProperty(XSourceInfo.SCHEMA, schema);
      entry.setProperty("source_with_no_quote", tableName);

      if(rootMetaData != null) {
         entry.setProperty("hasSchema", Tool.toString(rootMetaData.getAttribute("hasSchema")));
         entry.setProperty("defaultSchema", Tool.toString(rootMetaData.getAttribute("defaultSchema")));
         entry.setProperty("supportCatalog", Tool.toString(rootMetaData.getAttribute("supportCatalog")));
         entry.setProperty("hasCatalog", Tool.toString(rootMetaData.getAttribute("hasCatalog")));
      }

      return entry;
   }

   private String buildTablePathArray(String datasource, Object type, Object catalog,
                                       Object schema, String tableName)
   {
      StringBuilder path = new StringBuilder()
         .append(datasource).append(AssetEntry.PATH_ARRAY_SEPARATOR)
         .append(type).append(AssetEntry.PATH_ARRAY_SEPARATOR);

      if(catalog != null) {
         path.append(catalog).append(AssetEntry.PATH_ARRAY_SEPARATOR);
      }

      if(schema != null) {
         path.append(schema).append(AssetEntry.PATH_ARRAY_SEPARATOR);
      }

      path.append(tableName);
      return path.toString();
   }

   /**
    * Queries KEYRELATION for each table and builds OSI Relationship objects from foreign key info.
    * Rows belonging to the same FK constraint (FK table, PK table, and FK constraint name) are
    * grouped together so that composite keys are represented as multi-column relationships.
    * When the driver does not populate FK_NAME (fkName is empty), rows are grouped by table pair
    * only — multiple unnamed constraints between the same pair will be merged as a known limitation.
    * System-generated constraint names (e.g. SYS_C007890, FK__orders__cust__3A81B327) are used
    * as-is since they faithfully reflect what the database reports.
    */
   private List<OsiRelationship> buildRelationships(DefaultMetaDataProvider metaDataProvider,
                                                     List<DatabaseTableInfo> tables)
   {
      // LinkedHashMap preserves insertion order.
      // Key is a List<String> of [fkTable, pkTable, pkCatalog, pkSchema, fkName] — avoids delimiter
      // collision that would occur with string concatenation when table names contain separators.
      Map<List<String>, OsiRelationship> relMap = new LinkedHashMap<>();

      for(DatabaseTableInfo table : tables) {
         XNode query = new XNode(table.getTable());
         query.setAttribute("type", "KEYRELATION");

         if(table.getCatalog() != null) {
            query.setAttribute("catalog", table.getCatalog());
         }

         if(table.getSchema() != null) {
            query.setAttribute("schema", table.getSchema());
         }

         XNode keyRelResult;

         try {
            keyRelResult = metaDataProvider.getMetaData(query, true);
         }
         catch(Exception e) {
            log.warn("Failed to get key relationships for table '{}'", table.getTable(), e);
            continue;
         }

         for(int i = 0; i < keyRelResult.getChildCount(); i++) {
            XNode keyNode = keyRelResult.getChild(i);
            String pkTableName = (String) keyNode.getAttribute("pkTableName");
            String pkColumnName = (String) keyNode.getAttribute("pkColumnName");
            String fkTableName = (String) keyNode.getAttribute("fkTableName");
            String fkColumnName = (String) keyNode.getAttribute("fkColumnName");

            if(Tool.isEmptyString(pkTableName) || Tool.isEmptyString(fkTableName)) {
               continue;
            }

            String fkName = Tool.defaultIfNull((String) keyNode.getAttribute("fkName"), "");

            // Group rows by (fkTable, pkTable, pkCatalog, pkSchema, fkName) to handle composite FK
            // constraints while keeping separate constraints between the same table pair distinct.
            List<String> relKey = List.of(
               fkTableName,
               pkTableName,
               Tool.defaultIfNull((String) keyNode.getAttribute("pkTableCat"), ""),
               Tool.defaultIfNull((String) keyNode.getAttribute("pkTableSchem"), ""),
               fkName);

            OsiRelationship rel = relMap.computeIfAbsent(relKey, k -> {
               OsiRelationship r = new OsiRelationship();
               r.setName(!fkName.isEmpty() ? fkName : fkTableName + "_" + pkTableName + "_fk");
               r.setFrom(fkTableName);
               r.setTo(pkTableName);
               r.setFromColumns(new ArrayList<>());
               r.setToColumns(new ArrayList<>());
               return r;
            });

            if(!Tool.isEmptyString(fkColumnName) && !rel.getFromColumns().contains(fkColumnName)) {
               rel.getFromColumns().add(fkColumnName);
            }

            if(!Tool.isEmptyString(pkColumnName) && !rel.getToColumns().contains(pkColumnName)) {
               rel.getToColumns().add(pkColumnName);
            }
         }
      }

      return new ArrayList<>(relMap.values());
   }

   /**
    * Populate each table's primary key columns, one JDBC catalog round trip per table -- same
    * cost class as the per-table KEYRELATION query buildRelationships already issues.
    */
   static void populatePrimaryKeys(DefaultMetaDataProvider metaDataProvider,
                                    List<DatabaseTableInfo> tables)
   {
      for(DatabaseTableInfo table : tables) {
         XNode query = new XNode(table.getTable());

         if(table.getCatalog() != null) {
            query.setAttribute("catalog", table.getCatalog());
         }

         if(table.getSchema() != null) {
            query.setAttribute("schema", table.getSchema());
         }

         List<String> primaryKeyColumns = new ArrayList<>();

         try {
            XNode pkResult = metaDataProvider.getPrimaryKeys(query);
            collectPrimaryKeyColumnNames(pkResult, primaryKeyColumns);
         }
         catch(Exception e) {
            log.warn("Failed to get primary keys for table '{}'", table.getTable(), e);
         }

         table.setPrimaryKeyColumns(primaryKeyColumns);
      }
   }

   /**
    * JDBCHandler.getPrimaryKeys builds one unnamed XNode per key-column row, so for a composite
    * (2+ column) primary key, XNode.addChild's own duplicate-name detection (every unnamed node
    * defaults to the same name) merges them into a single XSequenceNode child instead of leaving
    * them as separate top-level children -- the same quirk XUtil.isPrimaryKey already works
    * around. Unwrap one level so every key column is collected regardless of key width.
    */
   private static void collectPrimaryKeyColumnNames(XNode pkResult, List<String> out) {
      for(int i = 0; i < pkResult.getChildCount(); i++) {
         XNode keyNode = pkResult.getChild(i);

         if(keyNode instanceof XSequenceNode) {
            collectPrimaryKeyColumnNames(keyNode, out);
            continue;
         }

         String pkColumnName = (String) keyNode.getAttribute("pkColumnName");

         if(!Tool.isEmptyString(pkColumnName)) {
            out.add(pkColumnName);
         }
      }
   }

   private void collectLeafNodes(XNode node, List<XNode> leaves) {
      if(node.getChildCount() == 0) {
         leaves.add(node);
      }
      else {
         for(int i = 0; i < node.getChildCount(); i++) {
            collectLeafNodes(node.getChild(i), leaves);
         }
      }
   }

   private void copySchemaAttribute(XNode from, XNode to, String attribute) {
      Object value = from.getAttribute(attribute);

      if(value != null) {
         to.setAttribute(attribute, value);
      }
   }

   private DefaultMetaDataProvider getMetaDataProvider(String database) {
      try {
         JDBCDataSource dataSource = (JDBCDataSource) dataSourceService.getDataSource(database);
         return getMetaDataProvider(dataSource);
      }
      catch(Exception e) {
         log.warn("Failed to get meta data provider for data source '{}'", database, e);
         return null;
      }
   }

   private DefaultMetaDataProvider getMetaDataProvider(JDBCDataSource jdbcDatasource) {
      try {
         XDataModel dataModel = dataSourceService.getDataModel(jdbcDatasource.getFullName());
         return dataSourceService.getDefaultMetaDataProvider(jdbcDatasource, dataModel);
      }
      catch(Exception e) {
         log.warn("Failed to get meta data provider for data source '{}'", jdbcDatasource.getFullName(), e);
         return null;
      }
   }

   /**
    * Returns true when the datasource uses the Postgres JDBC driver. Package-private
    * (not private) so the partition filter unit tests can call it without standing
    * up the full service graph.
    */
   static boolean isPostgresDriver(JDBCDataSource ds) {
      if(ds == null) {
         return false;
      }
      String driver = ds.getDriver();
      return "org.postgresql.Driver".equals(driver);
   }

   /**
    * Authoritative partition-children probe for Postgres. Queries pg_inherits
    * (inheritance children, including pre-PG10 inheritance-based partitioning AND
    * PG10+ declarative partitioning). Returns lowercased "schema.table" keys.
    *
    * Package-private static for direct unit testing — the only side effect besides
    * returning is consuming the supplied Connection.
    *
    * On error: this method does NOT swallow exceptions. Callers must catch
    * SQLException and decide whether to log and continue with an empty filter
    * (current policy: leak partitions through rather than block the whole metadata
    * request).
    */
   static Set<String> findPostgresPartitionChildren(
      JDBCDataSource ds, Connection conn) throws SQLException
   {
      if(!isPostgresDriver(ds)) {
         return Set.of();
      }

      // pg_inherits is the implementation mechanism for both pre-PG10 inheritance-
      // based partitioning AND PG10+ declarative partitioning, so this single
      // subquery covers both eras without referencing pg_class.relispartition
      // (PG10+ only — would break catalog queries on older Postgres).
      // relkind IN ('r','p') restricts to ordinary and partitioned tables.
      // pg_inherits also records partitioned-index inheritance (PG11+), so without
      // this filter index oids would leak in as "schema.indexname" keys.
      String sql =
         "SELECT n.nspname || '.' || c.relname AS qualified " +
         "FROM pg_class c JOIN pg_namespace n ON c.relnamespace = n.oid " +
         "WHERE c.relkind IN ('r', 'p') " +
         "AND c.oid IN (SELECT inhrelid FROM pg_inherits)";

      Set<String> out = new HashSet<>();

      try(PreparedStatement ps = conn.prepareStatement(sql);
          ResultSet rs = ps.executeQuery())
      {
         while(rs.next()) {
            String qualified = rs.getString(1);
            if(qualified != null) {
               // Locale.ROOT avoids Turkish-locale "I" → dotless-ı conversion, which
               // would produce keys that don't match the comparison side downstream.
               out.add(qualified.toLowerCase(Locale.ROOT));
            }
         }
      }

      return Set.copyOf(out);
   }

   /**
    * True when (schema, tableName) refers to a row in the partition-children set.
    * Used by getDatabaseTables, which already has schema and table broken out.
    */
   static boolean isPartitionChild(String schema, String tableName, Set<String> partitions) {
      if(partitions == null || partitions.isEmpty() || tableName == null) {
         return false;
      }
      // Locale.ROOT matches the lowercasing convention used in findPostgresPartitionChildren.
      String qualified = ((schema == null ? "" : schema + ".") + tableName).toLowerCase(Locale.ROOT);
      return partitions.contains(qualified);
   }

   /**
    * True when a wiz asset path ("dsName/TABLE/schema/tableName") refers to a
    * partition child. Used by filterWizTree, which only has the path string.
    * Returns false for paths that aren't TABLE leaves (VIEW, folder paths, etc.)
    * so the predicate is safe to call on any node.
    */
   static boolean isPartitionChild(String assetPath, Set<String> partitions) {
      if(assetPath == null || assetPath.isEmpty() || partitions == null || partitions.isEmpty()) {
         return false;
      }
      String[] parts = assetPath.split("/");
      // Need at minimum: dsName/TABLE/schema/tableName
      if(parts.length < 4) {
         return false;
      }
      if(!"TABLE".equalsIgnoreCase(parts[1])) {
         return false;
      }
      return isPartitionChild(parts[2], parts[3], partitions);
   }

   /**
    * Gets column metadata for a specific table in a datasource.
    *
    * @param dsName    the datasource name.
    * @param tableName the fully qualified table name (may include catalog.schema.table).
    * @param catalog   optional catalog name.
    * @param schema    optional schema name.
    * @param principal the current user.
    * @return column metadata for the table.
    */
   public DatabaseTableMeta getTableDetails(String dsName, String tableName,
                                            String catalog, String schema,
                                            Principal principal)
      throws Exception
   {
      if(!dataSourceService.checkPermission(dsName, ResourceAction.READ, principal)) {
         throw new SecurityException("Access denied to data source: " + dsName);
      }

      JDBCDataSource jdbcDataSource = getJDBCDatasource(dsName);
      return MetadataCallGuard.call(
         dsName,
         () -> getJdbcTableDetails(dsName, tableName, catalog, schema, jdbcDataSource));
   }

   /**
    * Reads the columns of a table of a JDBC data source. Opens connections, so callers run it
    * under {@link MetadataCallGuard}.
    */
   private DatabaseTableMeta getJdbcTableDetails(String dsName, String tableName,
                                                 String catalog, String schema,
                                                 JDBCDataSource jdbcDataSource)
      throws Exception
   {
      DefaultMetaDataProvider metaDataProvider = getMetaDataProvider(dsName);

      if(metaDataProvider == null) {
         throw new Exception("No meta data provider found for data source " + dsName);
      }

      XNode rootMetaData = MetadataCallGuard.requireMetaData(
         metaDataProvider.getRootMetaData(XUtil.OUTER_MOSE_LAYER_DATABASE), dsName);
      MetadataCallGuard.markConnected();

      if(rootMetaData == null) {
         throw new Exception("No meta data found for data source " + dsName);
      }

      SQLTypes sqlTypes = SQLTypes.getSQLTypes(jdbcDataSource);
      XNode node = sqlTypes.getQualifiedTableNode(tableName,
         "true".equals(rootMetaData.getAttribute("hasCatalog")),
         "true".equals(rootMetaData.getAttribute("hasSchema")),
         (String) rootMetaData.getAttribute("catalogSep"), jdbcDataSource,
         catalog, schema);

      if(rootMetaData.getAttribute("supportCatalog") != null) {
         node.setAttribute("supportCatalog", rootMetaData.getAttribute("supportCatalog"));
      }

      XNode tableData =
         MetadataCallGuard.requireMetaData(metaDataProvider.getMetaData(node, true), dsName);
      XNode tableNode = tableData != null ? tableData.getChild(0) : null;

      if(tableNode == null) {
         throw new Exception(
            Tool.buildString("Table ", tableName, " not found in data source ", dsName));
      }

      if(tableNode.getChildCount() == 0 &&
         metaDataProvider.getTable(Tool.isEmptyString(catalog) ? null : catalog,
                                    Tool.isEmptyString(schema) ? null : schema,
                                    node.getName(), false) == null)
      {
         throw new Exception(Tool.buildString(
            "Table '", tableName, "' was not found as a datasource table in '", dsName, "'. ",
            "get_table_details only resolves real datasource tables from the JDBC catalog -- ",
            "it cannot look up worksheet-internal assemblies/tables (e.g. ones created by ",
            "add_table or add_sql_query). Use read_worksheet_model to inspect those instead."));
      }

      DatabaseTableMeta meta = new DatabaseTableMeta();
      meta.setName(tableName);
      meta.setCatalog(Tool.isEmptyString(catalog) ? null : catalog);
      meta.setSchema(Tool.isEmptyString(schema) ? null : schema);

      List<DatabaseTableMeta.ColumnMeta> columns = new ArrayList<>();

      for(int i = 0; i < tableNode.getChildCount(); i++) {
         XNode columnNode = tableNode.getChild(i);

         if(columnNode == null) {
            continue;
         }

         DatabaseTableMeta.ColumnMeta col = new DatabaseTableMeta.ColumnMeta();
         col.setName(columnNode.getName());
         col.setType(columnNode instanceof XTypeNode typeNode ? typeNode.getType() : null);
         col.setPrimaryKey(isPrimaryKeyColumn(columnNode));

         Integer length = (Integer) columnNode.getAttribute("length");
         col.setLength(length != null ? length : 0);

         String comment = (String) columnNode.getAttribute("comment");
         col.setComment(Tool.isEmptyString(comment) ? null : comment);

         List<String[]> foreignKeys = extractForeignKeys(columnNode);
         col.setForeignKeys(foreignKeys.isEmpty() ? null : foreignKeys);

         columns.add(col);
      }

      meta.setColumns(columns);
      return meta;
   }

   /**
    * Searches for tables and columns matching a keyword across all datasources.
    *
    * @param request   the search request containing query and optional field names.
    * @param principal the current user.
    * @return matching tables with their matched columns.
    */
   public SchemaSearchResponse searchSchema(SchemaSearchRequest request, Principal principal)
      throws Exception
   {
      String query = request.getQuery();
      List<String> fields = request.getFields();
      boolean searchColumns = fields != null && !fields.isEmpty();

      if(Tool.isEmptyString(query) && !searchColumns) {
         SchemaSearchResponse response = new SchemaSearchResponse();
         response.setResults(Collections.emptyList());
         return response;
      }

      String queryLower = Tool.isEmptyString(query) ? null : query.toLowerCase(Locale.ROOT);
      Set<String> fieldNamesLower = new HashSet<>();

      if(searchColumns) {
         for(String f : fields) {
            fieldNamesLower.add(f.toLowerCase(Locale.ROOT));
         }
      }

      String[] dsNames = xrepository.getDataSourceFullNames();
      List<String> warnings = new ArrayList<>();
      Map<String, MetadataCallGuard.Pending<List<SchemaSearchResponse.SchemaSearchResult>>>
         pending = new LinkedHashMap<>();

      // every source is searched concurrently under one shared deadline, so a source whose
      // connection blocks cannot consume the time of the sources after it
      long deadline = MetadataCallGuard.newDeadline();

      for(String dsName : dsNames) {
         try {
            if(!dataSourceService.checkPermission(dsName, ResourceAction.READ, principal)) {
               continue;
            }

            XDataSource dataSource = xrepository.getDataSource(dsName);

            if(dataSource instanceof inetsoft.uql.xmla.XMLADataSource) {
               warnings.add(xmlaSkippedWarning(dsName));
               continue;
            }

            if(!(dataSource instanceof JDBCDataSource)) {
               continue;
            }

            MetadataCallGuard.checkNotDown(dsName);
            pending.put(dsName, MetadataCallGuard.submit(
               dsName, () -> searchDatasource(
                  dsName, queryLower, fieldNamesLower, searchColumns, principal)));
         }
         catch(Exception e) {
            log.warn("Skipping datasource '{}' during schema search: {}", dsName, e.getMessage());
            warnings.add(skippedWarning(dsName, e));
         }
      }

      List<SchemaSearchResponse.SchemaSearchResult> results = new ArrayList<>();

      for(Map.Entry<String, MetadataCallGuard.Pending<List<SchemaSearchResponse.SchemaSearchResult>>>
          entry : pending.entrySet())
      {
         String dsName = entry.getKey();

         try {
            results.addAll(MetadataCallGuard.await(dsName, entry.getValue(), deadline));
         }
         catch(InterruptedException e) {
            throw e;
         }
         catch(Exception e) {
            log.warn("Skipping datasource '{}' during schema search: {}", dsName, e.getMessage());
            warnings.add(skippedWarning(dsName, e));
         }
      }

      SchemaSearchResponse response = new SchemaSearchResponse();
      response.setResults(results.size() > MAX_SEARCH_RESULTS
                             ? new ArrayList<>(results.subList(0, MAX_SEARCH_RESULTS)) : results);
      response.setWarnings(warnings.isEmpty() ? null : warnings);
      return response;
   }

   private static String xmlaSkippedWarning(String dsName) {
      return "Data source '" + dsName + "' is an XMLA (cube) source: it has cubes, not tables, " +
         "so it is not searched. Use list_cubes and get_cube_details to find its cubes, " +
         "dimensions, levels and measures.";
   }

   private static String skippedWarning(String dsName, Exception e) {
      return e instanceof DatasourceUnreachableException ||
         e instanceof DatasourceBudgetExceededException
         ? e.getMessage() + "; its tables are not in these results."
         : "Data source '" + dsName + "' was skipped: " + e.getMessage();
   }

   /**
    * Searches one JDBC data source. Opens connections, so it runs under
    * {@link MetadataCallGuard}.
    */
   private List<SchemaSearchResponse.SchemaSearchResult> searchDatasource(
      String dsName, String queryLower, Set<String> fieldNamesLower, boolean searchColumns,
      Principal principal)
      throws Exception
   {
      List<SchemaSearchResponse.SchemaSearchResult> results = new ArrayList<>();
      // runs on a guard thread, so these calls run inline under the same deadline
      DatasourceTablesResponse tablesResponse =
         getDatabaseTables(dsName, null, null, null, principal);

      for(DatabaseTableInfo tableInfo : tablesResponse.getTables()) {
         boolean tableMatches = queryLower != null && tableNameMatches(
            tableInfo.getTable().toLowerCase(Locale.ROOT), queryLower);

         // If searching by field names, look for column matches
         List<SchemaSearchResponse.ColumnMatch> columnMatches = null;

         if(searchColumns) {
            columnMatches = findColumnMatches(dsName, tableInfo, fieldNamesLower, principal);
         }

         // Include table if its name matches the query, or if any requested columns match
         if(tableMatches || (columnMatches != null && !columnMatches.isEmpty())) {
            SchemaSearchResponse.SchemaSearchResult result =
               new SchemaSearchResponse.SchemaSearchResult();
            result.setDatasource(dsName);
            result.setCatalog(tableInfo.getCatalog());
            result.setSchema(tableInfo.getSchema());
            result.setTable(tableInfo.getTable());
            result.setType(tableInfo.getType());
            result.setMatchedColumns(columnMatches);
            results.add(result);
         }

         if(results.size() >= MAX_SEARCH_RESULTS) {
            break;
         }
      }

      return results;
   }

   /**
    * Whether a (lowercased) table name matches a (lowercased) search query — a plain substring
    * check, plus a stemmed fallback so a singular/plural mismatch (bug #76350, PSD-001, e.g.
    * "category" searched against a table named "categories") isn't a silent miss.
    */
   static boolean tableNameMatches(String tableNameLower, String queryLower) {
      return tableNameLower.contains(queryLower) || stem(tableNameLower).contains(stem(queryLower));
   }

   /**
    * Reduces a lowercased word to a rough singular stem, so a search term and a
    * pluralized/singularized table name still match (bug #76350, PSD-001 -
    * "categories".contains("category") is false, a plain English -y -&gt; -ies plural). Not a
    * full stemmer - just closes the common regular-English-plural gap, applied in addition to
    * (not instead of) the existing plain substring check.
    */
   static String stem(String word) {
      if(word.length() > 3 && word.endsWith("ies")) {
         return word.substring(0, word.length() - 3) + "y";
      }

      // Only treat a trailing "es" as a plural suffix when it forms after a sibilant sound
      // (box -> boxes, glass -> glasses, church -> churches) - otherwise "es" is just "e" + "s"
      // (wine -> wines) and stripping both characters overshoots into the wrong stem, which is
      // how a naive "always strip -es" rule would collide two unrelated words (e.g. "wines" and
      // "win") that a sibilant check keeps apart.
      if(word.length() > 2 && word.endsWith("es")) {
         String base = word.substring(0, word.length() - 2);

         if(base.endsWith("s") || base.endsWith("x") || base.endsWith("z") ||
            base.endsWith("ch") || base.endsWith("sh"))
         {
            return base;
         }
      }

      if(word.length() > 1 && word.endsWith("s") && !word.endsWith("ss")) {
         return word.substring(0, word.length() - 1);
      }

      return word;
   }

   /**
    * Finds columns in a table that match the given field name set.
    */
   private List<SchemaSearchResponse.ColumnMatch> findColumnMatches(
      String dsName, DatabaseTableInfo tableInfo, Set<String> fieldNamesLower,
      Principal principal)
   {
      try {
         DatabaseTableMeta meta = getTableDetails(
            dsName, tableInfo.getTable(), tableInfo.getCatalog(),
            tableInfo.getSchema(), principal);

         List<SchemaSearchResponse.ColumnMatch> matches = new ArrayList<>();

         for(DatabaseTableMeta.ColumnMeta col : meta.getColumns()) {
            String colNameLower = col.getName().toLowerCase(Locale.ROOT);

            for(String fieldName : fieldNamesLower) {
               // One direction only: the column must carry the requested name. The reverse
               // (requested name contains the column name) made a short column such as "id"
               // match PRODUCT_ID, or RMA_NUMBER match RMA_NUMBER_SUFFIX.
               if(colNameLower.contains(fieldName)) {
                  SchemaSearchResponse.ColumnMatch match = new SchemaSearchResponse.ColumnMatch();
                  match.setName(col.getName());
                  match.setType(col.getType());
                  matches.add(match);
                  break;
               }
            }
         }

         return matches.isEmpty() ? null : matches;
      }
      catch(Exception e) {
         log.debug("Failed to get columns for table '{}' in '{}': {}",
            tableInfo.getTable(), dsName, e.getMessage());
         return null;
      }
   }

   private final XRepository xrepository;
   private final DataSourceService dataSourceService;
   private final AssetRepository assetRepository;
   private final AssetTreeService assetTreeService;
   private final ObjectMapper objectMapper;
   private final TabularCatalogService tabularCatalogService;
   // Only TABLE and VIEW are meaningful for data modelling; other types (PROCEDURE, SYNONYM,
   // ALIAS, GLOBAL TEMPORARY, etc.) are excluded.
   private static final Set<String> SUPPORTED_TABLE_TYPES = Set.of("TABLE", "VIEW");
   private static final int MAX_SEARCH_RESULTS = 100;
   private static final Logger log = LoggerFactory.getLogger(MetadataApiService.class);
}
