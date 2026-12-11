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
import inetsoft.uql.XDataSource;
import inetsoft.uql.XRepository;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.tabular.*;
import inetsoft.web.wiz.model.DatabaseTableInfo;
import inetsoft.web.wiz.model.DatasourceTablesResponse;
import inetsoft.web.wiz.model.osi.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Serves {@code GET /datasource/tables} and {@code POST /datasource/table/meta} for tabular data
 * sources that are not JDBC (e.g. OData) but implement {@link TabularCatalogProvider} on their
 * {@link TabularRuntime}.
 *
 * This class deliberately knows nothing about any specific connector. Its only inputs are the
 * neutral {@code Tabular*} records and {@link XDataSource#getType()} (an opaque string it copies
 * through, never branches on). If a future change needs a {@code switch}/{@code if} on data
 * source type here, that is the signal that the change belongs in a connector instead.
 */
@Service
public class TabularCatalogService {
   @Autowired
   public TabularCatalogService(XRepository xrepository, ObjectMapper objectMapper) {
      this(xrepository, objectMapper, TabularUtil::createRuntime);
   }

   // Test seam: lets a fake connector be supplied without Config, a plugin, or Spring.
   TabularCatalogService(XRepository xrepository, ObjectMapper objectMapper,
                         Function<String, TabularRuntime> runtimeResolver)
   {
      this.xrepository = xrepository;
      this.objectMapper = objectMapper;
      this.runtimeResolver = runtimeResolver;
   }

   /**
    * The non-JDBC counterpart of the JDBC {@code getDatabaseTables} path.
    */
   public DatasourceTablesResponse listTables(String dsName) throws Exception {
      TabularCatalogProvider provider = resolveProvider(dsName);
      TabularDataSource<?> tds = resolveTabularDataSource(dsName);

      TabularCatalog catalog = provider.listDatasets(tds);

      if(catalog == null || catalog.datasets() == null || catalog.datasets().isEmpty()) {
         throw new Exception("Data source '" + dsName + "' reported no datasets to annotate.");
      }
      if(catalog.relationships() == null) {
         throw new Exception("Data source '" + dsName + "' returned a catalog with a null " +
            "relationships list; TabularCatalogProvider implementations must return an empty " +
            "list, not null, when there are no relationships.");
      }

      validateDatasetIds(dsName, catalog.datasets());
      validateRelationshipEndpoints(dsName, catalog);

      return toTablesResponse(dsName, catalog);
   }

   /**
    * The paged counterpart of {@link #listTables(String)}, for a caller that wants to browse or
    * search a large catalog rather than receive everything (spec §3.1/§7). Unlike the full
    * listing, a page never carries relationships: a {@link TabularCatalogPage} has no
    * relationships field to validate, so {@link #validateRelationshipEndpoints} is not called
    * here -- see spec §5, which argues that check does not need relaxing precisely because the
    * paged path never feeds it a relationship whose endpoint could fall outside the caller's
    * current page.
    */
   public DatasourceTablesResponse listTables(String dsName, String nameContains, int limit,
                                              String cursor) throws Exception
   {
      TabularCatalogProvider provider = resolveProvider(dsName);
      TabularDataSource<?> tds = resolveTabularDataSource(dsName);

      TabularCatalogPage page =
         provider.listDatasets(tds, new TabularCatalogRequest(nameContains, limit, cursor));

      validateDatasetIds(dsName, page.datasets());

      return toPagedTablesResponse(dsName, page);
   }

   private static void validateDatasetIds(String dsName, List<TabularDatasetRef> datasets)
      throws Exception
   {
      Set<String> seen = new HashSet<>();

      for(TabularDatasetRef ref : datasets) {
         if(ref == null || ref.id() == null || ref.id().isBlank()) {
            throw new Exception("Data source '" + dsName + "' returned a dataset with a blank id.");
         }
         // No '.'-containing check here: a TabularDatasetRef.id is opaque, and an id genuinely
         // containing '.' (an Elasticsearch ILM/rollover index name, say) is legal. wiz's own
         // bareTableName/sourceMatches now treat a METADATA source as opaque instead of splitting
         // it, which is the fix this check used to stand in for -- see TabularDatasetRef.id's
         // javadoc.
         if(!seen.add(ref.id())) {
            // TabularDatasetRef.id's javadoc: "must be non-blank and unique within one catalog."
            // A duplicate becomes two DatabaseTableInfo rows with an identical table field, and a
            // later describeTable(dsName, thatId) has no way to know which one was meant.
            throw new Exception("Data source '" + dsName + "' returned the dataset id '" +
               ref.id() + "' more than once; every dataset id must be unique within one catalog.");
         }
      }
   }

   private static void validateRelationshipEndpoints(String dsName, TabularCatalog catalog)
      throws Exception
   {
      Set<String> ids = catalog.datasets().stream().map(TabularDatasetRef::id)
         .collect(Collectors.toSet());
      Set<String> seenNames = new HashSet<>();

      for(TabularRelationship rel : catalog.relationships()) {
         if(rel == null) {
            throw new Exception("Data source '" + dsName + "' returned a null relationship entry.");
         }
         if(rel.name() == null || rel.name().isBlank()) {
            throw new Exception("Data source '" + dsName + "' declared a relationship with a " +
               "blank name.");
         }
         if(!seenNames.add(rel.name())) {
            // TabularRelationship.name's javadoc: "stable identifier for this edge within the
            // catalog" — a duplicate is the same "which one did the connector mean" ambiguity
            // the dataset-id uniqueness check above exists to close.
            throw new Exception("Data source '" + dsName + "' declared the relationship name '" +
               rel.name() + "' more than once; every relationship name must be unique within one " +
               "catalog.");
         }
         if(!ids.contains(rel.fromDataset()) || !ids.contains(rel.toDataset())) {
            throw new Exception("Data source '" + dsName + "' declared relationship '" + rel.name() +
               "' referencing an unknown dataset ('" + rel.fromDataset() + "' -> '" +
               rel.toDataset() + "'); every relationship endpoint must be one of the datasets " +
               "returned by listDatasets.");
         }
         if(rel.fromColumns() == null || rel.fromColumns().isEmpty() ||
            rel.toColumns() == null || rel.toColumns().isEmpty())
         {
            throw new Exception("Data source '" + dsName + "' declared relationship '" +
               rel.name() + "' with an empty fromColumns/toColumns list; both must be non-empty " +
               "and positionally paired.");
         }
         if(rel.fromColumns().size() != rel.toColumns().size()) {
            throw new Exception("Data source '" + dsName + "' declared relationship '" +
               rel.name() + "' with fromColumns/toColumns of different sizes (" +
               rel.fromColumns().size() + " vs " + rel.toColumns().size() +
               "); they must be positionally paired.");
         }
      }
   }

   /**
    * The relationships the source declares among a caller-chosen SUBSET of its datasets -- the
    * tabular counterpart of {@link #listTables(String)}'s full relationship set, for a caller that
    * has already selected which datasets it wants. Serves {@code POST /datasource/relationships}.
    *
    * Unlike {@link #listTables(String)}, an out-of-scope endpoint here is DROPPED, not fatal (see
    * {@link #filterAndConvertSubsetRelationships} for why) -- {@link #validateRelationshipEndpoints}
    * is deliberately not reused and not modified.
    */
   public List<OsiRelationship> listRelationships(String dsName, Collection<String> datasetIds)
      throws Exception
   {
      TabularCatalogProvider provider = resolveProvider(dsName);
      TabularDataSource<?> tds = resolveTabularDataSource(dsName);

      List<TabularRelationship> relationships = provider.listRelationships(tds, datasetIds);

      if(relationships == null) {
         throw new Exception("Data source '" + dsName + "' returned a null relationships list " +
            "from listRelationships; TabularCatalogProvider implementations must return an empty " +
            "list, not null, when there are no relationships.");
      }

      return filterAndConvertSubsetRelationships(dsName, datasetIds, relationships);
   }

   /**
    * Validates and converts a SUBSET relationship answer to the wire type.
    *
    * Deliberately NOT {@link #validateRelationshipEndpoints}, and does not call it: that method
    * takes a full {@link TabularCatalog} and throws -- aborting the WHOLE call -- the moment one
    * endpoint falls outside the dataset id set, which is correct for the full listing (any dangling
    * endpoint there is a genuine connector defect) but wrong here. {@code listRelationships}'s own
    * contract already promises both endpoints inside {@code datasetIds}; a connector that violates
    * it (a bad override -- the default implementation cannot) should have that ONE edge silently
    * dropped, not take down every other edge in the caller's subset, because "an edge referencing a
    * dataset outside the current selection" is the EXPECTED case here (spec §5), not a corruption
    * signal the way it is for the full listing.
    *
    * Name-uniqueness and column-shape checks ARE still enforced (same failure mode as
    * {@link #validateRelationshipEndpoints}: throw, aborting the call) -- those indicate a genuinely
    * malformed relationship record, independent of subset semantics. The name-uniqueness check runs
    * over EVERY returned relationship, including ones later dropped for having an out-of-scope
    * endpoint: a duplicate name is a whole-catalog defect regardless of which subset was asked for,
    * same reasoning as the full-listing check above -- and the exact trap the tabular-catalog-spi-
    * connector skill names ("a duplicate relationship name makes TabularCatalogService throw,
    * taking down the whole catalog"), so the uniqueness check must not be moved after the
    * out-of-scope `continue` below.
    */
   private static List<OsiRelationship> filterAndConvertSubsetRelationships(
      String dsName, Collection<String> datasetIds, List<TabularRelationship> relationships)
      throws Exception
   {
      Set<String> ids = datasetIds == null ? Set.of() : new HashSet<>(datasetIds);
      Set<String> seenNames = new HashSet<>();
      List<OsiRelationship> result = new ArrayList<>();

      for(TabularRelationship rel : relationships) {
         if(rel == null) {
            throw new Exception("Data source '" + dsName + "' returned a null relationship entry " +
               "from listRelationships.");
         }
         if(rel.name() == null || rel.name().isBlank()) {
            throw new Exception("Data source '" + dsName + "' declared a relationship with a " +
               "blank name from listRelationships.");
         }
         if(!seenNames.add(rel.name())) {
            throw new Exception("Data source '" + dsName + "' declared the relationship name '" +
               rel.name() + "' more than once from listRelationships; every relationship name " +
               "must be unique within one catalog.");
         }

         if(!ids.contains(rel.fromDataset()) || !ids.contains(rel.toDataset())) {
            continue;   // Expected, not an error -- see this method's javadoc.
         }

         if(rel.fromColumns() == null || rel.fromColumns().isEmpty() ||
            rel.toColumns() == null || rel.toColumns().isEmpty())
         {
            throw new Exception("Data source '" + dsName + "' declared relationship '" +
               rel.name() + "' with an empty fromColumns/toColumns list; both must be non-empty " +
               "and positionally paired.");
         }
         if(rel.fromColumns().size() != rel.toColumns().size()) {
            throw new Exception("Data source '" + dsName + "' declared relationship '" +
               rel.name() + "' with fromColumns/toColumns of different sizes (" +
               rel.fromColumns().size() + " vs " + rel.toColumns().size() +
               "); they must be positionally paired.");
         }

         OsiRelationship osiRelationship = new OsiRelationship();
         osiRelationship.setName(rel.name());
         osiRelationship.setFrom(rel.fromDataset());
         osiRelationship.setTo(rel.toDataset());
         osiRelationship.setFromColumns(rel.fromColumns());
         osiRelationship.setToColumns(rel.toColumns());
         result.add(osiRelationship);
      }

      return result;
   }

   /**
    * The non-JDBC counterpart of the JDBC {@code getMetaData} path.
    */
   public OsiDataset describeTable(String dsName, String target) throws Exception {
      return describeTable(dsName, target, null);
   }

   /**
    * @param options optional read options (see {@code TabularCatalogProvider#describeDataset(
    *                TabularDataSource, String, Map)}); null/empty for the default call.
    */
   public OsiDataset describeTable(String dsName, String target, Map<String, String> options)
      throws Exception
   {
      TabularCatalogProvider provider = resolveProvider(dsName);
      TabularDataSource<?> tds = resolveTabularDataSource(dsName);

      TabularDatasetSchema schema = options == null || options.isEmpty()
         ? provider.describeDataset(tds, target)
         : provider.describeDataset(tds, target, options);

      if(schema == null || schema.columns() == null || schema.columns().isEmpty()) {
         throw new Exception("Data source '" + dsName + "' target '" + target +
            "' returned no columns — cannot annotate.");
      }
      validateDatasetIdEchoed(dsName, target, schema);
      validateColumnNames(dsName, target, schema.columns());
      validateKeyColumns(dsName, target, schema);
      validateParams(dsName, target, schema.params());

      return toDataset(dsName, xrepository.getDataSource(dsName).getType(), schema, objectMapper);
   }

   private static void validateDatasetIdEchoed(String dsName, String target,
                                               TabularDatasetSchema schema) throws Exception
   {
      if(!target.equals(schema.datasetId())) {
         // TabularDatasetSchema.datasetId's javadoc: "echoes the id that was asked for, so a
         // result is self-identifying." toDataset() below uses schema.datasetId(), not target, to
         // set OsiDataset.name/.source — a connector that answers with a different dataset's
         // schema would silently corrupt which dataset the annotation ends up labeled as.
         throw new Exception("Data source '" + dsName + "' was asked to describe target '" +
            target + "' but returned a schema for '" + schema.datasetId() + "' instead.");
      }
   }

   private static void validateColumnNames(String dsName, String target, List<TabularColumn> columns)
      throws Exception
   {
      for(TabularColumn column : columns) {
         if(column == null || column.name() == null || column.name().isBlank()) {
            throw new Exception("Data source '" + dsName + "' target '" + target +
               "' returned a column with a blank name.");
         }
         if(column.type() == null || !XSCHEMA_TYPE_CONSTANTS.contains(column.type())) {
            // TabularColumn.type's javadoc: "any XSchema type constant" — a closed vocabulary of
            // 21, not the handful the javadoc names as examples. This catches input
            // that never used the vocabulary at all ("varchar", a typo, null) — it cannot and does
            // not catch a semantically wrong but valid choice (a date column labeled STRING); no
            // whitelist can. Deliberately every declared constant, not a curated subset: a
            // narrower, hand-picked set would risk rejecting a legitimate future connector mapping
            // to e.g. XSchema.INTEGER or DECIMAL, which is the same "validator breaks a correct
            // connector" failure this check exists to avoid causing.
            throw new Exception("Data source '" + dsName + "' target '" + target +
               "' returned column '" + column.name() + "' with type '" + column.type() +
               "', which is not an XSchema type constant.");
         }
      }
   }

   // Every XSchema type constant, derived directly from XSchema's own declarations rather than
   // XSchema.isPrimitiveType (checked first, per review guidance: it doesn't fit — it excludes
   // NULL/COLOR/UNKNOWN and separately includes the non-constant legacy alias "bigdecimal" plus
   // the UI/role constants ENUM/USER_DEFINED/USER/ROLE, so its shape answers a different question
   // than "is this any declared XSchema constant").
   private static final Set<String> XSCHEMA_TYPE_CONSTANTS = Set.of(
      XSchema.NULL, XSchema.STRING, XSchema.BOOLEAN, XSchema.FLOAT, XSchema.DOUBLE,
      XSchema.DECIMAL, XSchema.CHAR, XSchema.CHARACTER, XSchema.BYTE, XSchema.SHORT,
      XSchema.INTEGER, XSchema.LONG, XSchema.TIME_INSTANT, XSchema.DATE, XSchema.TIME,
      XSchema.ENUM, XSchema.USER_DEFINED, XSchema.ROLE, XSchema.USER, XSchema.COLOR,
      XSchema.UNKNOWN);

   private static void validateKeyColumns(String dsName, String target, TabularDatasetSchema schema)
      throws Exception
   {
      if(schema.keyColumns() == null) {
         // Stated residual: TabularDatasetSchema.keyColumns is documented "Never null", but a null
         // here is tolerated rather than rejected. Unlike TabularCatalog.relationships() — also
         // documented "Never null", and enforced above (C1), because a null there is a real NPE in
         // toTablesResponse's for-each — a null keyColumns is fully absorbed by toDataset below:
         // `schema.keyColumns() == null || schema.keyColumns().isEmpty() ? null : ...` produces an
         // identical OsiDataset.primaryKey either way. Rejecting it would only punish a connector
         // that passed null instead of List.of() to no observable difference.
         return;
      }

      Set<String> columnNames = schema.columns().stream().map(TabularColumn::name)
         .collect(Collectors.toSet());

      for(String keyColumn : schema.keyColumns()) {
         if(!columnNames.contains(keyColumn)) {
            // TabularDatasetSchema.keyColumns' javadoc: "names, from columns, that the source
            // declares as this dataset's key." A dangling name mislabels the reported primary key
            // rather than causing an ambiguous lookup, but it is still a documented invariant this
            // validation layer should not silently trust.
            throw new Exception("Data source '" + dsName + "' target '" + target +
               "' declared key column '" + keyColumn + "', which is not one of its own reported " +
               "columns.");
         }
      }
   }

   private static void validateParams(String dsName, String target, Map<String, String> params)
      throws Exception
   {
      if(params == null) {
         return;   // Same "defensive but not enforced" treatment as validateKeyColumns: the
                    // compatibility constructor already guarantees non-null, this only guards
                    // against a third party calling the 4-arg constructor directly with null.
      }

      for(Map.Entry<String, String> e : params.entrySet()) {
         // Key and value are NOT symmetric here. A blank key is never legitimate -- a bean property
         // name cannot be blank -- so isBlank() is right for it. A blank VALUE can be entirely
         // legitimate: a connector may report an optional property whose empty value means "unset"
         // (e.g. OData's own Select/Filter/Expand). This method cannot tell an identity param from
         // an optional one -- it does not know the connector's property semantics -- so rejecting a
         // blank value here would reject a correct connector, not just a broken one.
         if(e.getKey() == null || e.getKey().isBlank() || e.getValue() == null) {
            throw new Exception("Data source '" + dsName + "' target '" + target +
               "' returned a params entry with a blank key or null value.");
         }
      }
   }

   /**
    * Resolves the data source's {@link TabularCatalogProvider}, or throws
    * {@link UnsupportedDatasourceException} for every way it can fail to be one: the source
    * doesn't exist, isn't tabular, or its runtime doesn't implement the SPI.
    */
   private TabularCatalogProvider resolveProvider(String dsName) throws Exception {
      XDataSource ds = xrepository.getDataSource(dsName);

      if(ds == null) {
         throw new Exception("Data source " + dsName + " not found.");
      }

      TabularRuntime runtime = runtimeResolver.apply(dsName);

      if(!(runtime instanceof TabularCatalogProvider provider)) {
         throw new UnsupportedDatasourceException(dsName, ds.getType());
      }

      return provider;
   }

   private TabularDataSource<?> resolveTabularDataSource(String dsName) throws Exception {
      XDataSource ds = xrepository.getDataSource(dsName);

      if(!(ds instanceof TabularDataSource<?> tds)) {
         throw new UnsupportedDatasourceException(dsName, ds == null ? null : ds.getType());
      }

      return tds;
   }

   private static String displayNameOf(TabularDatasetRef ref) {
      return ref.name() == null || ref.name().equals(ref.id()) ? null : ref.name();
   }

   static DatasourceTablesResponse toTablesResponse(String dsName, TabularCatalog catalog) {
      List<DatabaseTableInfo> tables = new ArrayList<>();

      for(TabularDatasetRef ref : catalog.datasets()) {
         DatabaseTableInfo info = new DatabaseTableInfo();
         info.setDatabase(dsName);
         info.setTable(ref.id());
         info.setDisplayName(displayNameOf(ref));
         tables.add(info);
      }

      List<OsiRelationship> relationships = new ArrayList<>();

      for(TabularRelationship rel : catalog.relationships()) {
         OsiRelationship osiRelationship = new OsiRelationship();
         osiRelationship.setName(rel.name());
         osiRelationship.setFrom(rel.fromDataset());
         osiRelationship.setTo(rel.toDataset());
         osiRelationship.setFromColumns(rel.fromColumns());
         osiRelationship.setToColumns(rel.toColumns());
         relationships.add(osiRelationship);
      }

      DatasourceTablesResponse response = new DatasourceTablesResponse();
      response.setTables(tables);
      response.setRelationships(relationships);
      response.setTruncated(catalog.truncated());
      return response;
   }

   static DatasourceTablesResponse toPagedTablesResponse(String dsName, TabularCatalogPage page) {
      List<DatabaseTableInfo> tables = new ArrayList<>();

      for(TabularDatasetRef ref : page.datasets()) {
         DatabaseTableInfo info = new DatabaseTableInfo();
         info.setDatabase(dsName);
         info.setTable(ref.id());
         info.setDisplayName(displayNameOf(ref));
         tables.add(info);
      }

      DatasourceTablesResponse response = new DatasourceTablesResponse();
      response.setTables(tables);
      response.setRelationships(List.of());
      response.setNextCursor(page.nextCursor());
      return response;
   }

   static OsiDataset toDataset(String dsName, String datasourceSubtype,
                               TabularDatasetSchema schema, ObjectMapper objectMapper)
   {
      List<OsiField> fields = new ArrayList<>();

      for(TabularColumn column : schema.columns()) {
         OsiField field = new OsiField();
         field.setName(column.name());

         if(XSchema.isDateType(column.type())) {
            field.setDimension(new OsiDimension(true));
         }

         if(column.label() != null && !column.label().isBlank()) {
            field.setLabel(column.label());
         }

         if(column.description() != null && !column.description().isBlank()) {
            field.setDescription(column.description());
         }

         field.setCustomExtensions(
            List.of(buildFieldExtension(column.type(), column.isDimension(), objectMapper)));
         fields.add(field);
      }

      OsiDataset dataset = new OsiDataset();
      dataset.setName(schema.datasetId());
      dataset.setSource(schema.datasetId());

      if(schema.description() != null && !schema.description().isBlank()) {
         dataset.setDescription(schema.description());
      }

      dataset.setPrimaryKey(schema.keyColumns() == null || schema.keyColumns().isEmpty() ?
         null : schema.keyColumns());
      dataset.setFields(fields);
      dataset.setCustomExtensions(
         List.of(buildDatasetExtension(dsName, datasourceSubtype, schema.params(),
            schema.columnsMayBeIncomplete(), schema.sampleable(), objectMapper)));
      return dataset;
   }

   /**
    * {@code declaredIsDimension} is the second half of this extension's existing "the column's
    * declared type as the source reports it" role (see {@code "type"} below): written only when
    * the source itself sorted the column into a dimension/measure list ({@code isDimension} is
    * non-null), never inferred and never defaulted to {@code false}. It lives ONLY here, in the
    * field-level COMMON extension — {@link OsiField} has no top-level key for it, and must not:
    * OSI's {@code Field} schema ({@code core-spec/ossie-schema.json}, {@code $defs/Field}) sets
    * {@code additionalProperties: false} over a fixed key list that does not include
    * {@code isDimension}, so a top-level key would make this a non-conformant Field.
    * {@code custom_extensions} is the spec's own sanctioned extension point, and it is also the
    * durable one: wiz's annotation merge overwrites a doc field's other properties with the LLM's
    * own judgment on every run (see {@code applyAnnotationToDoc} in wiz), but leaves
    * {@code custom_extensions} untouched. A save-time cross-check in wiz reads this key back to
    * confirm the annotation didn't contradict what the source declared.
    */
   private static OsiCustomExtension buildFieldExtension(String type, Boolean isDimension,
                                                          ObjectMapper objectMapper)
   {
      try {
         Map<String, Object> extData = new LinkedHashMap<>();
         extData.put("type", type);

         if(isDimension != null) {
            extData.put("declaredIsDimension", isDimension);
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
    * The dataset COMMON extension that tells wiz (and every StyleBI reader of
    * {@code datasourceType}) that this is not a SQL table — see charter assertion B7. The literal
    * {@code "tabular"} must match wiz's {@code TABULAR_DATASOURCE_TYPE} exactly; there is no shared
    * constant between the two repositories.
    *
    * {@code params}, when non-empty, is the connector's own query-bean property names mapped to
    * the string values that identify (METADATA targets) or help re-read (FILE targets — see wiz's
    * {@code parseOptions}) this dataset — see {@link TabularDatasetSchema#params()}. An empty map
    * (the compatibility constructor's default, or a connector that has not opted in) omits the
    * {@code "params"} key entirely rather than writing it out empty or null, so wiz's reader can't
    * tell "no params" apart from "not implemented yet" — which is exactly the point: both mean the
    * same thing to a consumer that only wants to know whether it has something to bind with.
    *
    * {@code columnsMayBeIncomplete} and {@code sampleable} are written only when true, unlike
    * {@code params}' "empty means absent" convention but for the opposite reason: every dataset
    * that predates either key, and every dataset from a connector that has not opted in, has no way
    * to ever produce a true value, and for those ABSENT must mean the false default — writing it
    * out as {@code false} unconditionally would say the same thing, so omitting it keeps this
    * method's convention (present only when it says something) uniform across all three keys — see
    * {@link TabularDatasetSchema#columnsMayBeIncomplete()} and {@link TabularDatasetSchema#sampleable()}.
    */
   private static OsiCustomExtension buildDatasetExtension(String dsName, String datasourceSubtype,
                                                            Map<String, String> params,
                                                            boolean columnsMayBeIncomplete,
                                                            boolean sampleable,
                                                            ObjectMapper objectMapper)
   {
      try {
         Map<String, Object> extData = new LinkedHashMap<>();
         extData.put("dsName", dsName);
         extData.put("path", dsName);
         extData.put("datasourceType", "tabular");
         extData.put("datasourceSubtype", datasourceSubtype);

         if(params != null && !params.isEmpty()) {
            extData.put("params", params);
         }

         if(columnsMayBeIncomplete) {
            extData.put("columnsMayBeIncomplete", true);
         }

         if(sampleable) {
            extData.put("sampleable", true);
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

   private final XRepository xrepository;
   private final ObjectMapper objectMapper;
   private final Function<String, TabularRuntime> runtimeResolver;
}
