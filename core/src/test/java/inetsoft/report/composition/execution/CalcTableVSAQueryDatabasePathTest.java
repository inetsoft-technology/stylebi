/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

package inetsoft.report.composition.execution;

import inetsoft.mv.MVManager;
import inetsoft.report.*;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.internal.binding.TopNInfo;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.Plugins;
import inetsoft.util.credential.CredentialService;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.sql.DataSource;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The quick path of a freehand table (the layout becomes temp crosstabs) can push its groups and
 * aggregates down to the database; the script path always aggregates in memory. The other path
 * comparisons of this family use an embedded worksheet, so the push-down is never compared. Here
 * the same layouts run on a table of a real (embedded Derby) database, on both paths, and each
 * group is compared with the value computed by hand from the rows.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  CalcTableVSAQueryDatabasePathTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class CalcTableVSAQueryDatabasePathTest {
   private static final String DB = "memory:calcdbpath";
   private static final String GROUP_CELL = "g1";

   @Configuration
   static class TestConfig {
      @Bean
      public CredentialService credentialService() throws Exception {
         Constructor<CredentialService> ctor = CredentialService.class.getDeclaredConstructor();
         ctor.setAccessible(true);
         return ctor.newInstance();
      }

      @Bean
      public Plugins plugins(BlobStorageManager blobStorageManager, Cluster cluster,
                             ApplicationEventPublisher eventPublisher)
      {
         return new Plugins(blobStorageManager.getStorage("plugins", true), cluster, eventPublisher);
      }

      @Bean
      public ConnectionPoolFactory connectionPoolFactory() {
         DataSource ds = derby();
         ConnectionPoolFactory factory = mock(ConnectionPoolFactory.class);
         when(factory.getConnectionPool(any(), any())).thenReturn(ds);
         return factory;
      }

      @Bean
      public Drivers drivers(Plugins plugins, ConnectionPoolFactory connectionPoolFactory) {
         return new Drivers(plugins, connectionPoolFactory);
      }

      @Bean
      public Config config(Plugins plugins) {
         return new Config(plugins);
      }

      @Bean
      public XRepository xRepository() {
         return mock(XRepository.class);
      }

      @Bean
      @SuppressWarnings("unchecked")
      public AssetDataCache assetDataCache() {
         ObjectProvider<DistributedTableCacheStore> provider = mock(ObjectProvider.class);
         when(provider.getObject()).thenReturn(mock(DistributedTableCacheStore.class));
         return new AssetDataCache(dataSourceRegistry(), provider);
      }

      @Bean
      public DataSourceRegistry dataSourceRegistry() {
         return mock(DataSourceRegistry.class);
      }

      @Bean
      public MVManager mvManager() {
         return mock(MVManager.class);
      }

      @Bean
      public XSessionManager xSessionManager(XSessionService sessionService) throws Exception {
         XRepository dataService = mock(XRepository.class);
         when(dataService.execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any()))
            .thenAnswer(inv -> {
               XQuery query = inv.getArgument(1);
               VariableTable vars = inv.getArgument(2);

               if(query instanceof JDBCQuery jq && jq.getSQLDefinition() instanceof UniformSQL u) {
                  Object[] gb = u.getGroupBy();
                  EXECUTED.add("groupBy=" + (gb == null ? 0 : gb.length));
               }

               JDBCHandler handler = new JDBCHandler();
               handler.connect(query.getDataSource(), vars);
               return handler.execute(query, vars, inv.getArgument(3), inv.getArgument(5));
            });
         return new XSessionManager(dataService, sessionService, mock(DataSourceRegistry.class));
      }
   }

   private static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }

   /** Drops and creates the table and inserts the rows. */
   private static void table(String name, String ddl, Object[][] rows) throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         try {
            stmt.executeUpdate("drop table " + name);
         }
         catch(SQLException e) {
            // 42Y55: the table does not exist yet (first run); anything else is a real failure
            if(!"42Y55".equals(e.getSQLState())) {
               throw e;
            }
         }

         stmt.executeUpdate("create table " + name + " (" + ddl + ")");
         int cols = rows[0].length;
         String marks = String.join(",", Collections.nCopies(cols, "?"));

         try(PreparedStatement ps =
            conn.prepareStatement("insert into " + name + " values (" + marks + ")"))
         {
            for(Object[] row : rows) {
               for(int c = 0; c < cols; c++) {
                  ps.setObject(c + 1, row[c]);
               }

               ps.executeUpdate();
            }
         }
      }
   }

   /** One entry per query that reached the database: how many group by columns it carries. */
   private static final List<String> EXECUTED = new java.util.concurrent.CopyOnWriteArrayList<>();

   private final List<String> boundTables = new ArrayList<>();
   private final List<String> findings = new ArrayList<>();
   private ViewsheetSandbox box;

   private static SQLBoundTableAssembly sqlTable(Worksheet ws, String table, String[] columns,
                                                 String[] types)
      throws Exception
   {
      StringBuilder text = new StringBuilder("select ");

      for(int i = 0; i < columns.length; i++) {
         text.append(i > 0 ? ", " : "").append(table).append('.').append(columns[i]);
      }

      text.append(" from ").append(table);
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class,
                                                        long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text.toString(), 0, 4000L);
      usql.setSQLString(text.toString(), false);
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("calcdbpath");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      usql.setDataSource(ds);
      JDBCQuery query = new JDBCQuery();
      query.setName("T1");
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(usql);
      SQLBoundTableAssembly assembly = new SQLBoundTableAssembly(ws, "T1");
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) assembly.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));
      assembly.setSQLEdited(false);
      ColumnSelection selection = new ColumnSelection();

      for(int i = 0; i < columns.length; i++) {
         ColumnRef ref = new ColumnRef(new AttributeRef(columns[i]));
         ref.setDataType(types[i]);
         selection.addAttribute(ref);
      }

      assembly.setColumnSelection(selection, false);
      assembly.setColumnSelection((ColumnSelection) selection.clone(), true);
      ws.addAssembly(assembly);
      return assembly;
   }

   private static TableCellBinding group(String column) {
      TableCellBinding b = TableCellBinding.getGroupBinding(column);
      b.setCellName(GROUP_CELL);
      return b;
   }

   private static TableCellBinding summary(String column, String formula) {
      TableCellBinding b = new TableCellBinding(CellBinding.BIND_COLUMN, column);
      b.setBType(CellBinding.SUMMARY);
      b.setFormula(formula);
      b.setRowGroup(GROUP_CELL);
      return b;
   }

   private static TopNInfo topN(int n, boolean others) {
      TopNInfo topn = new TopNInfo();
      topn.setTopN(n);
      topn.setTopNSummaryCol(0);
      topn.setOthers(others);
      return topn;
   }

   /** One group column and one summary of the table; the rows of the data table after the header. */
   private List<List<Object>> run(String table, String[] columns, String[] types,
                                  Consumer<TableLayout> layout, boolean script)
      throws Exception
   {
      boundTables.clear();
      EXECUTED.clear();
      AssetDataCache.getCache().clearCache();

      if(box != null) {
         box.dispose();
         box = null;
      }

      Worksheet ws = new Worksheet();
      sqlTable(ws, table, columns, types);
      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, ws);
      CalcTableVSAssembly calc = new CalcTableVSAssembly(vs, "Calc1");
      calc.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "T1"));
      TableLayout tl = calc.getTableLayout();
      tl.setColCount(3);
      layout.accept(tl);

      if(script) {
         // a constant in the header row forces the script path
         tl.setCellBinding(0, 2, new TableCellBinding(CellBinding.BIND_FORMULA, "1"));
      }

      vs.addAssembly(calc);
      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/CalcDb", null,
         OrganizationManager.getInstance().getCurrentOrgID());
      box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry) {
         @Override
         public TableAssembly getBoundTable(TableAssembly assembly, String vassembly,
                                            boolean detail)
            throws Exception
         {
            boundTables.add(vassembly + (detail ? " (detail)" : ""));
            return super.getBoundTable(assembly, vassembly, detail);
         }
      };
      Worksheet vws = box.getWorksheet();
      AssetQuerySandbox wbox = new AssetQuerySandbox(vws);
      Field wf = ViewsheetSandbox.class.getDeclaredField("wbox");
      wf.setAccessible(true);
      wf.set(box, wbox);
      box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);
      TableLens lens = new CalcTableVSAQuery(box, "Calc1", false).getTableLens();
      lens.moreRows(TableLens.EOT);
      List<List<Object>> rows = new ArrayList<>();

      for(int r = 1; r < lens.getRowCount(); r++) {
         rows.add(Arrays.asList(lens.getObject(r, 0), lens.getObject(r, 1)));
      }

      return rows;
   }

   private boolean quickRan() {
      return boundTables.stream().anyMatch(n -> n.startsWith(CalcTableVSAQuery.TEMP_ASSEMBLY_PREFIX));
   }

   private static String key(Object o) {
      return o == null || "".equals(o) ? "null" : String.valueOf(o).trim();
   }

   private static double number(Object o) {
      return o instanceof Number ? ((Number) o).doubleValue() : Double.NaN;
   }

   /**
    * Runs both paths and compares the groups (key -> value) with the expected ones.
    * A mismatch is added to {@link #findings}.
    */
   private void check(String label, String table, String[] columns, String[] types,
                      Consumer<TableLayout> layout, Map<String, Double> expected, double tolerance)
      throws Exception
   {
      for(boolean script : new boolean[] { false, true }) {
         String where = label + (script ? " script" : " quick");

         try {
            List<List<Object>> rows = run(table, columns, types, layout, script);

            if(!script && !quickRan()) {
               findings.add(where + ": the quick path did not run (" + boundTables + ")");
            }

            boolean pushed = EXECUTED.stream().anyMatch(s -> !s.equals("groupBy=0"));

            // Sum, Count, Max, Min and the Top N are pushed to the database; an average and a
            // distinct count are computed from the detail rows. Without this the test would
            // compare two in-memory paths and say nothing about the push-down.
            if(!script && !pushed && !label.startsWith("average") &&
               !label.startsWith("count distinct"))
            {
               findings.add(where + ": no group by reached the database " + EXECUTED);
            }

            Map<String, Double> got = new TreeMap<>();

            for(List<Object> row : rows) {
               if(got.put(key(row.get(0)), number(row.get(1))) != null) {
                  findings.add(where + ": the group " + key(row.get(0)) + " is listed twice");
               }
            }

            boolean same = got.keySet().equals(new TreeSet<>(expected.keySet()));

            for(Map.Entry<String, Double> e : expected.entrySet()) {
               Double v = got.get(e.getKey());
               same &= v != null && Math.abs(v - e.getValue()) <= tolerance;
            }

            if(!same) {
               findings.add(where + ": " + got + ", expected " + new TreeMap<>(expected));
            }
         }
         catch(Throwable e) {
            Throwable c = e;

            while(c.getCause() != null) {
               c = c.getCause();
            }

            findings.add(where + ": exception " + c);
         }
      }
   }

   /** The sums of the groups of one path, ascending; the group labels are not compared. */
   private List<Double> sums(String table, String[] columns, String[] types,
                             Consumer<TableLayout> layout, boolean script)
      throws Exception
   {
      List<Double> sums = new ArrayList<>();

      for(List<Object> row : run(table, columns, types, layout, script)) {
         sums.add(number(row.get(1)));
      }

      Collections.sort(sums);
      return sums;
   }

   private static Map<String, Double> map(Object... kv) {
      Map<String, Double> m = new LinkedHashMap<>();

      for(int i = 0; i < kv.length; i += 2) {
         m.put(String.valueOf(kv[i]), ((Number) kv[i + 1]).doubleValue());
      }

      return m;
   }

   @Test
   void theQuickPathPushedToTheDatabaseGivesTheValuesOfTheRows() throws Exception {
      String[] gsVi = { "gs", "vi" };
      String[] strInt = { XSchema.STRING, XSchema.INTEGER };
      table("t_int", "gs varchar(10), vi integer", new Object[][] {
         { "A", 1 }, { "A", 2 }, { "B", 3 }, { "B", 4 }, { "B", 4 }, { "C", 7 } });

      // the average of an integer column: some databases truncate it
      check("average of an integer column", "t_int", gsVi, strInt, l -> {
         l.setCellBinding(0, 0, new TableCellBinding(CellBinding.BIND_TEXT, "g"));
         l.setCellBinding(0, 1, new TableCellBinding(CellBinding.BIND_TEXT, "v"));
         l.setCellBinding(1, 0, group("gs"));
         l.setCellBinding(1, 1, summary("vi", "Average"));
      }, map("A", 1.5, "B", 11.0 / 3, "C", 7.0), 1e-9);

      check("sum of an integer column", "t_int", gsVi, strInt, l -> {
         l.setCellBinding(0, 0, new TableCellBinding(CellBinding.BIND_TEXT, "g"));
         l.setCellBinding(0, 1, new TableCellBinding(CellBinding.BIND_TEXT, "v"));
         l.setCellBinding(1, 0, group("gs"));
         l.setCellBinding(1, 1, summary("vi", "Sum"));
      }, map("A", 3, "B", 11, "C", 7), 1e-9);

      check("count distinct of an integer column", "t_int", gsVi, strInt, l -> {
         l.setCellBinding(0, 0, new TableCellBinding(CellBinding.BIND_TEXT, "g"));
         l.setCellBinding(0, 1, new TableCellBinding(CellBinding.BIND_TEXT, "v"));
         l.setCellBinding(1, 0, group("gs"));
         l.setCellBinding(1, 1, summary("vi", "DistinctCount"));
      }, map("A", 2, "B", 2, "C", 1), 1e-9);

      check("top 2 with others", "t_int", gsVi, strInt, l -> {
         l.setCellBinding(0, 0, new TableCellBinding(CellBinding.BIND_TEXT, "g"));
         l.setCellBinding(0, 1, new TableCellBinding(CellBinding.BIND_TEXT, "v"));
         TableCellBinding g = group("gs");
         g.setTopN(topN(2, true));
         l.setCellBinding(1, 0, g);
         l.setCellBinding(1, 1, summary("vi", "Sum"));
      }, map("B", 11, "C", 7, "Others", 3), 1e-9);

      // an integer sum above the range of an integer
      table("t_big", "gs varchar(10), vi integer", new Object[][] {
         { "A", 2147483647 }, { "A", 10 }, { "B", 5 } });
      check("sum above the integer range", "t_big", gsVi, strInt, l -> {
         l.setCellBinding(0, 0, new TableCellBinding(CellBinding.BIND_TEXT, "g"));
         l.setCellBinding(0, 1, new TableCellBinding(CellBinding.BIND_TEXT, "v"));
         l.setCellBinding(1, 0, group("gs"));
         l.setCellBinding(1, 1, summary("vi", "Sum"));
      }, map("A", 2147483657.0, "B", 5), 1e-9);

      // a fixed length text column is padded with blanks
      table("t_chr", "gc char(5), vi integer", new Object[][] { { "a", 1 }, { "a", 2 }, { "b", 4 } });
      check("char(5) group", "t_chr", new String[] { "gc", "vi" },
            new String[] { XSchema.STRING, XSchema.INTEGER }, l -> {
         l.setCellBinding(0, 0, new TableCellBinding(CellBinding.BIND_TEXT, "g"));
         l.setCellBinding(0, 1, new TableCellBinding(CellBinding.BIND_TEXT, "v"));
         l.setCellBinding(1, 0, group("gc"));
         l.setCellBinding(1, 1, summary("vi", "Sum"));
      }, map("a", 3, "b", 4), 1e-9);

      // a decimal column
      table("t_dec", "gs varchar(10), vd decimal(18,4)", new Object[][] {
         { "A", new java.math.BigDecimal("0.1") }, { "A", new java.math.BigDecimal("0.2") },
         { "B", new java.math.BigDecimal("123456789012.3456") },
         { "B", new java.math.BigDecimal("0.0001") } });
      check("sum of a decimal column", "t_dec", new String[] { "gs", "vd" },
            new String[] { XSchema.STRING, XSchema.DECIMAL }, l -> {
         l.setCellBinding(0, 0, new TableCellBinding(CellBinding.BIND_TEXT, "g"));
         l.setCellBinding(0, 1, new TableCellBinding(CellBinding.BIND_TEXT, "v"));
         l.setCellBinding(1, 0, group("gs"));
         l.setCellBinding(1, 1, summary("vd", "Sum"));
      }, map("A", 0.3, "B", 123456789012.3457), 1e-3);

      for(String f : new String[] { "Count", "Max", "Min" }) {
         Map<String, Double> expected = f.equals("Count") ? map("A", 2, "B", 3, "C", 1) :
            f.equals("Max") ? map("A", 2, "B", 4, "C", 7) : map("A", 1, "B", 3, "C", 7);
         check(f + " of an integer column", "t_int", gsVi, strInt, l -> {
            l.setCellBinding(0, 0, new TableCellBinding(CellBinding.BIND_TEXT, "g"));
            l.setCellBinding(0, 1, new TableCellBinding(CellBinding.BIND_TEXT, "v"));
            l.setCellBinding(1, 0, group("gs"));
            l.setCellBinding(1, 1, summary("vi", f));
         }, expected, 1e-9);
      }

      assertEquals(List.of(), findings);
   }

   private static final String[] GS_VI = { "gs", "vi" };
   private static final String[] STR_INT = { XSchema.STRING, XSchema.INTEGER };

   private static final Consumer<TableLayout> SUM_OF_GS = l -> {
      l.setCellBinding(0, 0, new TableCellBinding(CellBinding.BIND_TEXT, "g"));
      l.setCellBinding(0, 1, new TableCellBinding(CellBinding.BIND_TEXT, "v"));
      l.setCellBinding(1, 0, group("gs"));
      l.setCellBinding(1, 1, summary("vi", "Sum"));
   };

   /**
    * a / A / b on a database with a binary collation (Derby): the group by keeps a and A apart and
    * the quick path keeps them apart, like the script path. With the same rows in an embedded
    * worksheet the quick path merges a and A and the script path does not (#83010), so the
    * rows of a Freehand table depend on where the data comes from.
    */
   @Test
   void caseVariantsAreKeptApartOnBothPathsOnADatabaseWithABinaryCollation() throws Exception {
      table("t_case", "gs varchar(10), vi integer", new Object[][] {
         { "a", 1 }, { "A", 2 }, { "b", 4 } });
      assertEquals(List.of(1.0, 2.0, 4.0), sums("t_case", GS_VI, STR_INT, SUM_OF_GS, false));
      assertEquals(List.of(1.0, 2.0, 4.0), sums("t_case", GS_VI, STR_INT, SUM_OF_GS, true));
   }

   /**
    * Bug #82990 on a database: Derby keeps null and the empty string apart (Oracle does not). The
    * quick path shows one blank row (3.0). The script path shows two rows (1.0 and 2.0) until the
    * fix of #82990 is in, then one row like the quick path, so both results are accepted here and
    * the test does not have to change with that fix.
    */
   @Test
   void nullAndEmptyStringAreOneBlankRowOnTheQuickPathOnADatabase() throws Exception {
      table("t_nul", "gs varchar(10), vi integer", new Object[][] {
         { null, 1 }, { "", 2 }, { "x", 4 } });
      assertEquals(List.of(3.0, 4.0), sums("t_nul", GS_VI, STR_INT, SUM_OF_GS, false), "quick");
      List<Double> script = sums("t_nul", GS_VI, STR_INT, SUM_OF_GS, true);
      assertTrue(script.equals(List.of(1.0, 2.0, 4.0)) || script.equals(List.of(3.0, 4.0)),
                 "script " + script);
   }

   /**
    * a, "a " (trailing blank) and " a" (leading blank): Derby compares a varchar padded with blanks,
    * so the pushed group by merges a and "a " (3.0), the script path keeps all three apart. This is
    * the behavior of the database, not a defect of one path, but the table shows different rows
    * depending on the path (embedded worksheet: the paths agree and keep all three apart).
    * Pinned as the current behavior.
    */
   @Test
   void aTrailingBlankIsMergedByThePushedGroupByAndKeptByTheScriptPath() throws Exception {
      table("t_pad", "gs varchar(10), vi integer", new Object[][] {
         { "a", 1 }, { "a ", 2 }, { " a", 4 } });
      assertEquals(List.of(3.0, 4.0), sums("t_pad", GS_VI, STR_INT, SUM_OF_GS, false), "quick");
      assertEquals(List.of(1.0, 2.0, 4.0), sums("t_pad", GS_VI, STR_INT, SUM_OF_GS, true),
                   "script");
   }

   /**
    * Bug #83528: a leading blank is the first in the order on both paths (no trailing blank here,
    * Derby merges those, see above). The rows are compared in the order they are listed.
    */
   @Test
   void aLeadingBlankIsFirstOnBothPathsOnADatabase() throws Exception {
      table("t_lead", "gs varchar(10), vi integer", new Object[][] {
         { "a", 1 }, { " a", 2 }, { "b", 4 } });
      List<List<Object>> expected = List.of(List.of(" a", 2.0), List.of("a", 1.0),
                                            List.of("b", 4.0));

      for(boolean script : new boolean[] { false, true }) {
         List<List<Object>> rows = new ArrayList<>();

         for(List<Object> row : run("t_lead", GS_VI, STR_INT, SUM_OF_GS, script)) {
            rows.add(List.of(String.valueOf(row.get(0)), number(row.get(1))));
         }

         assertEquals(expected, rows, script ? "script" : "quick");
      }
   }

   /** A date column grouped by year: the sums are the same on both paths. */
   @Test
   void aDateColumnGroupedByYearGivesTheSameSumsOnBothPaths() throws Exception {
      table("t_date", "d date, vi integer", new Object[][] {
         { java.sql.Date.valueOf("2020-12-31"), 1 }, { java.sql.Date.valueOf("2021-01-01"), 2 },
         { java.sql.Date.valueOf("2021-06-01"), 4 } });
      String[] cols = { "d", "vi" };
      String[] types = { XSchema.DATE, XSchema.INTEGER };
      Consumer<TableLayout> layout = l -> {
         l.setCellBinding(0, 0, new TableCellBinding(CellBinding.BIND_TEXT, "g"));
         l.setCellBinding(0, 1, new TableCellBinding(CellBinding.BIND_TEXT, "v"));
         TableCellBinding g = group("d");
         g.getOrderInfo(true).setInterval(1, XConstants.YEAR_DATE_GROUP);
         l.setCellBinding(1, 0, g);
         l.setCellBinding(1, 1, summary("vi", "Sum"));
      };
      assertEquals(List.of(1.0, 6.0), sums("t_date", cols, types, layout, false), "quick");
      assertEquals(List.of(1.0, 6.0), sums("t_date", cols, types, layout, true), "script");
   }
}
