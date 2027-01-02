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
package inetsoft.uql.asset.sync;

import inetsoft.report.*;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.Organization;
import inetsoft.storage.KeyValueStorageManager;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.erm.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.XMLTool;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Stores real sheets and bookmarks, renames in a worksheet as the composer does, and describes
 * the result. The state in a dashboard is Sum, in a bookmark Max.
 */
abstract class RenameTestSupport {
   static final String ORG = Organization.getDefaultOrganizationID();
   static final IdentityID ALICE = new IdentityID("alice", ORG);
   static final IdentityID BOB = new IdentityID("bob", ORG);
   private static int serial = 0;

   AssetRepository repository;
   int id;

   @BeforeEach
   void setUpRepository() {
      repository = AssetUtil.getAssetRepository(false);
      id = ++serial;
   }

   AssetEntry entry(AssetEntry.Type type, String name) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, type,
                            name + "_" + getClass().getSimpleName() + "_" + id, null, ORG);
   }

   /**
    * Store a worksheet with embedded tables of the columns region, amount and qty.
    */
   AssetEntry worksheet(String name, String... tables) throws Exception {
      return worksheet(name, new Object[][] { { "region", "amount", "qty" },
                                              { "E", 1, 2 }, { "E", 7, 3 }, { "W", 10, 9 } },
                       tables);
   }

   AssetEntry worksheet(String name, Object[][] data, String... tables) throws Exception {
      Worksheet ws = new Worksheet();
      String[] types = new String[data[0].length];
      Arrays.fill(types, XSchema.INTEGER);
      types[0] = XSchema.STRING;

      for(String table : tables) {
         EmbeddedTableAssembly assembly = new EmbeddedTableAssembly(ws, table);
         assembly.setEmbeddedData(new XEmbeddedTable(types, data));
         ws.addAssembly(assembly);
      }

      AssetEntry entry = entry(AssetEntry.Type.WORKSHEET, name);
      repository.setSheet(entry, ws, null, true);
      return entry;
   }

   static AssetEntry model(String prefix, String model) {
      AssetEntry base = new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.LOGIC_MODEL,
                                       prefix + "/" + model, null, ORG);
      base.setProperty("prefix", prefix);
      base.setProperty("source", model);
      base.setProperty("type", SourceInfo.MODEL + "");
      return base;
   }

   AssetEntry viewsheet(String name, Viewsheet vs) throws Exception {
      return store(entry(AssetEntry.Type.VIEWSHEET, name), vs);
   }

   /**
    * Store a sheet and record what it depends on, as a save in the composer does.
    */
   AssetEntry store(AssetEntry entry, AbstractSheet sheet) throws Exception {
      repository.setSheet(entry, sheet, null, true);
      new LocalDependencyHandler(null).updateSheetDependencies(sheet, null, entry);
      return entry;
   }

   /**
    * Record a dependent that the index would not have by itself.
    */
   static void depend(AssetEntry source, AssetEntry dependent) throws Exception {
      DependencyStorageService service = DependencyStorageService.getInstance();
      DependenciesInfo info = (DependenciesInfo) service.getWithOrg(source.toIdentifier(), ORG);
      info = info == null ? new DependenciesInfo() : info;
      List<AssetObject> dependents = new ArrayList<>(
         info.getDependencies() == null ? List.of() : info.getDependencies());
      dependents.add(dependent);
      info.setDependencies(dependents);
      service.put(source.toIdentifier(), info);
   }

   static SourceInfo table(String table) {
      return new SourceInfo(SourceInfo.ASSET, null, table);
   }

   /**
    * Add every kind of assembly whose state names its source.
    */
   static Viewsheet addAll(Viewsheet vs, String suffix, SourceInfo source, String measure) {
      addChart(vs, "Chart" + suffix, source, measure);
      addCrosstab(vs, "Crosstab" + suffix, source, measure);
      addCalcTable(vs, "Calc" + suffix, source, measure, "Sum");
      addContainer(vs, "Box" + suffix, source.getSource(), measure);
      addCalcField(vs, source.getSource(), "CF" + suffix, "field['" + measure + "']*2");
      return vs;
   }

   /**
    * The states of {@link #addAll} in a bookmark.
    */
   static Map<String, String> allStates(String prefix, String suffix, String table, String measure)
   {
      Map<String, String> states = new TreeMap<>();
      states.put(prefix + "Chart" + suffix, table + " Max(" + measure + ")");
      states.put(prefix + "Crosstab" + suffix, table + " Max(" + measure + ")");
      states.put(prefix + "Calc" + suffix, table + " " + measure + "/Sum");
      states.put(prefix + "Box" + suffix + "_list", table + " " + measure);
      states.put(prefix + "CF" + suffix, table + " field['" + measure + "']*2");
      return states;
   }

   static Map<String, String> inDashboard(Map<String, String> bookmark) {
      Map<String, String> states = new TreeMap<>(bookmark);
      states.replaceAll((name, state) -> state.replace("Max(", "Sum("));
      return states;
   }

   static void addChart(Viewsheet vs, String name, SourceInfo source, String measure) {
      ChartVSAssembly chart = new ChartVSAssembly(vs, name);
      chart.setSourceInfo(source);
      DefaultVSChartInfo info = new DefaultVSChartInfo();
      VSChartDimensionRef dimension = new VSChartDimensionRef();
      dimension.setGroupColumnValue("region");
      info.addXField(dimension);
      info.addYField((VSChartAggregateRef) sum(new VSChartAggregateRef(), measure));
      chart.setVSChartInfo(info);
      vs.addAssembly(chart);
   }

   static void addCrosstab(Viewsheet vs, String name, SourceInfo source, String measure) {
      CrosstabVSAssembly crosstab = new CrosstabVSAssembly(vs, name);
      crosstab.setSourceInfo(source);
      VSCrosstabInfo info = new VSCrosstabInfo();
      VSDimensionRef dimension = new VSDimensionRef();
      dimension.setGroupColumnValue("region");
      info.setDesignRowHeaders(new DataRef[] { dimension });
      info.setDesignAggregates(new DataRef[] { sum(new VSAggregateRef(), measure) });
      crosstab.setVSCrosstabInfo(info);
      vs.addAssembly(crosstab);
   }

   /**
    * Add a freehand table with the regions in cell (1, 0) and a summary in cell (1, 1).
    */
   static void addCalcTable(Viewsheet vs, String name, SourceInfo source, String value,
                            String formula)
   {
      CalcTableVSAssembly calc = new CalcTableVSAssembly(vs, name);
      calc.setSourceInfo(source);
      TableCellBinding group = TableCellBinding.getGroupBinding("region");
      group.setExpansion(GroupableCellBinding.EXPAND_V);
      calc.getTableLayout().setCellBinding(1, 0, group);
      TableCellBinding cell = new TableCellBinding(CellBinding.BIND_COLUMN, value);
      cell.setBType(CellBinding.SUMMARY);
      cell.setFormula(formula);
      calc.getTableLayout().setCellBinding(1, 1, cell);
      vs.addAssembly(calc);
   }

   static TableCellBinding getCell(Viewsheet vs, String name) {
      return (TableCellBinding) ((CalcTableVSAssembly) vs.getAssembly(name)).getTableLayout()
         .getCellBinding(1, 1);
   }

   // a selection container with one selection list
   static void addContainer(Viewsheet vs, String name, String table, String measure) {
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, name + "_list");
      list.setTableNames(List.of(table));
      list.setDataRef(new ColumnRef(new AttributeRef(null, "region")));
      ((SelectionListVSAssemblyInfo) list.getVSAssemblyInfo()).setMeasureValue(measure);
      vs.addAssembly(list);
      CurrentSelectionVSAssembly container = new CurrentSelectionVSAssembly(vs, name);
      vs.addAssembly(container);
      container.setAssemblies(new String[] { name + "_list" });
   }

   static void addCalcField(Viewsheet vs, String table, String name, String expression) {
      ExpressionRef ref = new ExpressionRef(null, name);
      ref.setExpression(expression);
      ref.setDataType(XSchema.DOUBLE);
      CalculateRef calc = new CalculateRef();
      calc.setDataRef(ref);
      calc.setName(name);
      vs.addCalcField(table, calc);
   }

   private static VSAggregateRef sum(VSAggregateRef aggregate, String measure) {
      aggregate.setColumnValue(measure);
      aggregate.setFormulaValue("Sum");
      return aggregate;
   }

   void embed(Viewsheet host, String name, AssetEntry entry) throws Exception {
      Viewsheet embedded = load(entry).createVSAssembly(name);
      embedded.setEntry(entry);
      host.addAssembly(embedded);
   }

   Viewsheet load(AssetEntry entry) throws Exception {
      return (Viewsheet) loadSheet(entry);
   }

   AbstractSheet loadSheet(AssetEntry entry) throws Exception {
      repository.clearCache(entry);
      return (AbstractSheet) repository.getSheet(entry, null, false, AssetContent.ALL).clone();
   }

   /**
    * Save a bookmark of the dashboard with Max instead of Sum.
    */
   void addBookmark(AssetEntry entry, IdentityID user) throws Exception {
      Viewsheet vs = load(entry);
      setMax(vs);
      VSBookmark bookmarks = repository.getVSBookmark(entry, new XPrincipal(user), true);
      bookmarks.addBookmark("b", vs, VSBookmarkInfo.PRIVATE, false, true);
      repository.setVSBookmark(entry, bookmarks, new XPrincipal(user));
   }

   private static void setMax(Viewsheet vs) {
      for(Assembly assembly : vs.getAssemblies()) {
         if(assembly instanceof ChartVSAssembly chart) {
            ((VSAggregateRef) chart.getVSChartInfo().getYField(0)).setFormulaValue("Max");
         }
         else if(assembly instanceof CrosstabVSAssembly crosstab) {
            ((VSAggregateRef) crosstab.getVSCrosstabInfo().getDesignAggregates()[0])
               .setFormulaValue("Max");
         }
         else if(assembly instanceof Viewsheet embedded) {
            setMax(embedded);
         }
      }
   }

   Viewsheet restore(AssetEntry entry, IdentityID user) throws Exception {
      return repository.getVSBookmark(entry, new XPrincipal(user), true)
         .getBookmark("b", load(entry));
   }

   String getBookmarkXml(AssetEntry entry, IdentityID user) throws Exception {
      return new String((byte[]) repository.getVSBookmark(entry, new XPrincipal(user), true)
         .getBookmarkData("b"), StandardCharsets.UTF_8);
   }

   String getXml(AssetEntry entry) throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      XMLTool.write(repository.getStorage(entry).getDocument(entry.toIdentifier(), ORG), out);
      return out.toString(StandardCharsets.UTF_8);
   }

   static RenameInfo tableRename(AssetEntry ws, String oname, String nname) {
      return new RenameInfo(oname, nname, RenameInfo.ASSET | RenameInfo.TABLE, ws.toIdentifier());
   }

   static RenameInfo columnRename(AssetEntry ws, String table, String oname, String nname) {
      return new RenameInfo(oname, nname, RenameInfo.ASSET | RenameInfo.COLUMN,
                            ws.toIdentifier(), table);
   }

   static RenameDependencyInfo task(List<RenameInfo> infos, AssetEntry... dependents) {
      RenameDependencyInfo dinfo = new RenameDependencyInfo();

      for(AssetEntry dependent : dependents) {
         dinfo.setRenameInfo(dependent, infos);
      }

      return dinfo;
   }

   static void transform(AssetEntry entry, RenameInfo... infos) {
      assertTrue(DependencyTransformer.renameDep(task(List.of(infos), entry), false));
   }

   /**
    * Rename as the composer does: change an open worksheet, collect the renames, store it and
    * run the transform.
    *
    * @param names pairs of old and new names, "table.column" for a column of a table that has its
    *              new name already.
    */
   void renameInWorksheet(AssetEntry entry, String... names) throws Exception {
      assertTrue(DependencyTransformer.renameDep(createRenames(entry, names), false));
   }

   RenameDependencyInfo createRenames(AssetEntry entry, String... names) throws Exception {
      Worksheet ws = (Worksheet) loadSheet(entry);

      for(Assembly assembly : ws.getAssemblies()) {
         ((AbstractWSAssembly) assembly).setOldName(assembly.getName());

         if(assembly instanceof AbstractTableAssembly table) {
            DependencyTransformer.initTableColumnOldNames(table, true);
         }
      }

      Map<ColumnRef, String> aliases = new IdentityHashMap<>();

      for(int i = 0; i < names.length; i += 2) {
         if(ws.getAssembly(names[i]) != null) {
            assertTrue(ws.renameAssembly(names[i], names[i + 1], true));
         }
         else {
            int dot = names[i].indexOf('.');
            AbstractTableAssembly table =
               (AbstractTableAssembly) ws.getAssembly(names[i].substring(0, dot));
            aliases.put((ColumnRef) table.getColumnSelection(false)
               .getAttribute(names[i].substring(dot + 1)), names[i + 1]);
         }
      }

      aliases.forEach(ColumnRef::setAlias);

      for(Assembly assembly : ws.getAssemblies()) {
         ((AbstractTableAssembly) assembly).resetColumnSelection();
      }

      RenameDependencyInfo dinfo =
         DependencyTransformer.createRenameInfo(ws, entry, entry.toIdentifier());
      assertTrue(dinfo.getAssetObjects().length > 0, "no dependents to rename");
      repository.setSheet(entry, ws, null, true);
      return dinfo;
   }

   /**
    * Check the names in a dashboard and in the bookmark of a user, and that no temporary name is
    * left in either.
    */
   void assertStates(Map<String, String> bookmark, AssetEntry entry, IdentityID user)
      throws Exception
   {
      assertEquals(inDashboard(bookmark), describe(load(entry)), "dashboard");
      assertEquals(new TreeMap<>(bookmark), describe(restore(entry, user)), "bookmark");
      assertNoTemporaryName(getXml(entry));
      assertNoTemporaryName(getBookmarkXml(entry, user));
   }

   static void assertNoTemporaryName(String xml) {
      assertFalse(xml.contains("__rename_temp"), "temporary table name");
      assertFalse(xml.chars().anyMatch(c -> Character.UnicodeScript.of(c) ==
                     Character.UnicodeScript.YI), "temporary column name");
   }

   /**
    * Get the source and binding of every assembly and calculated field by name. The names in an
    * embedded viewsheet start with its own name.
    */
   static Map<String, String> describe(Viewsheet vs) {
      Map<String, String> states = new TreeMap<>();

      for(Assembly assembly : vs.getAssemblies()) {
         String name = assembly.getName();

         if(assembly instanceof ChartVSAssembly chart) {
            states.put(name, describe(chart.getSourceInfo(), chart.getVSChartInfo().getYField(0)));
         }
         else if(assembly instanceof CrosstabVSAssembly crosstab) {
            states.put(name, describe(crosstab.getSourceInfo(),
                                      crosstab.getVSCrosstabInfo().getDesignAggregates()[0]));
         }
         else if(assembly instanceof CalcTableVSAssembly calc) {
            TableCellBinding cell = getCell(vs, name);
            states.put(name, calc.getSourceInfo().getSource() + " " + cell.getValue() + "/" +
               cell.getFormula());
         }
         else if(assembly instanceof SelectionListVSAssembly list) {
            SelectionListVSAssemblyInfo info =
               (SelectionListVSAssemblyInfo) list.getVSAssemblyInfo();
            states.put(name, String.join(",", info.getTableNames()) + " " +
               info.getMeasureValue());
         }
         else if(assembly instanceof Viewsheet embedded) {
            describe(embedded).forEach((key, value) -> states.put(name + "." + key, value));
         }
      }

      for(String table : vs.getCalcFieldSources()) {
         for(CalculateRef calc : vs.getCalcFields(table)) {
            states.put(calc.getName(),
                       table + " " + ((ExpressionRef) calc.getDataRef()).getExpression());
         }
      }

      return states;
   }

   private static String describe(SourceInfo source, DataRef ref) {
      VSAggregateRef aggregate = (VSAggregateRef) ref;
      return source.getSource() + " " + aggregate.getFormulaValue() + "(" +
         aggregate.getColumnValue() + ")";
   }

   @Configuration
   static class Beans {
      // the constructor is package private
      @Bean
      public DependencyStorageService dependencyStorageService(KeyValueStorageManager storage)
         throws Exception
      {
         Constructor<DependencyStorageService> ctor =
            DependencyStorageService.class.getDeclaredConstructor(KeyValueStorageManager.class);
         ctor.setAccessible(true);
         return ctor.newInstance(storage);
      }
   }
}
