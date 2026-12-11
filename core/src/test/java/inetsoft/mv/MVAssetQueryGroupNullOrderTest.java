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
package inetsoft.mv;

import inetsoft.report.TableLens;
import inetsoft.report.composition.execution.AssetQuery;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.Organization;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XConstants;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.jdbc.SQLHelper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Regression test for Redmine bug #80446. A grouped worksheet table with a max row count shows
 * different groups with and without a materialized view when the group column has NULLs: the MV
 * path sorts the groups in memory with NULL lowest and then truncates, while a database that
 * sorts NULL high (DB2, Oracle, PostgreSQL) returns the NULL group last. The MV group sort must
 * follow the source dialect, only for a grouped table with max rows.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, PluginsTestConfiguration.class,
                                SwapperTestConfiguration.class,
                                MVAssetQueryGroupNullOrderTest.RepositoryConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MVAssetQueryGroupNullOrderTest {
   @Configuration
   static class RepositoryConfig {
      // the query without the MV, built to find out if the database sorts, asks for the repository
      @Bean
      XRepository xRepository() {
         return mock(XRepository.class);
      }
   }

   @BeforeEach
   void setUp() {
      user = new XPrincipal(new IdentityID("u1", Organization.getDefaultOrganizationID()));
   }

   @AfterEach
   void tearDown() {
      DialectTable.helper = null;
      aggregateSort = false;
   }

   @Test
   void nullsHighDialectKeepsNonNullGroupsAndDropsNullGroup() throws Exception {
      DialectTable.helper = SQLHelper.getSQLHelper("db2");

      assertEquals(List.of("0.0", "0.01", "0.05", "0.1", "0.15"),
                   run(true, false, 5, XConstants.SORT_ASC));
   }

   @Test
   void nullsHighDialectDescendingPutsNullGroupFirst() throws Exception {
      DialectTable.helper = SQLHelper.getSQLHelper("oracle");

      assertEquals(List.of("null", "0.15", "0.1", "0.05", "0.01"),
                   run(true, false, 5, XConstants.SORT_DESC));
   }

   @Test
   void nullsLowDialectIsUnchanged() throws Exception {
      DialectTable.helper = SQLHelper.getSQLHelper("mysql");

      assertEquals(List.of("null", "0.0", "0.01", "0.05", "0.1"),
                   run(true, false, 5, XConstants.SORT_ASC));
   }

   @Test
   void unknownSourceIsUnchanged() throws Exception {
      DialectTable.helper = null;

      assertEquals(List.of("null", "0.0", "0.01", "0.05", "0.1"),
                   run(true, false, 5, XConstants.SORT_ASC));
   }

   @Test
   void noMaxRowsGroupSortFollowsDialect() throws Exception {
      // Bug #83216: the database sorts the groups without the MV, NULL high on these dialects
      for(String dialect : new String[] { "db2", "oracle", "postgresql" }) {
         DialectTable.helper = SQLHelper.getSQLHelper(dialect);

         assertEquals(List.of("0.0", "0.01", "0.05", "0.1", "0.15", "null"),
                      run(true, false, 0, XConstants.SORT_ASC), dialect);
         assertEquals(List.of("null", "0.15", "0.1", "0.05", "0.01", "0.0"),
                      run(true, false, 0, XConstants.SORT_DESC), dialect);
      }
   }

   @Test
   void noMaxRowsGroupSortNullsLowDialectIsUnchanged() throws Exception {
      DialectTable.helper = SQLHelper.getSQLHelper("mysql");

      assertEquals(List.of("null", "0.0", "0.01", "0.05", "0.1", "0.15"),
                   run(true, false, 0, XConstants.SORT_ASC));
   }

   @Test
   void detailSortNullsHighDialectAscendingPutsNullLast() throws Exception {
      for(String dialect : new String[] { "db2", "oracle", "postgresql" }) {
         DialectTable.helper = SQLHelper.getSQLHelper(dialect);

         assertEquals(List.of("0.0", "0.01", "0.05", "0.1", "0.15", "null"),
                      run(false, false, 0, XConstants.SORT_ASC), dialect);
      }
   }

   @Test
   void detailSortNullsHighDialectDescendingPutsNullFirst() throws Exception {
      for(String dialect : new String[] { "db2", "oracle", "postgresql" }) {
         DialectTable.helper = SQLHelper.getSQLHelper(dialect);

         assertEquals(List.of("null", "0.15", "0.1", "0.05", "0.01", "0.0"),
                      run(false, false, 0, XConstants.SORT_DESC), dialect);
      }
   }

   @Test
   void detailSortNullsLowDialectIsUnchanged() throws Exception {
      for(String dialect : new String[] { "mysql", "sql server" }) {
         DialectTable.helper = SQLHelper.getSQLHelper(dialect);

         assertEquals(List.of("null", "0.0", "0.01", "0.05", "0.1", "0.15"),
                      run(false, false, 0, XConstants.SORT_ASC), dialect);
         assertEquals(List.of("0.15", "0.1", "0.05", "0.01", "0.0", "null"),
                      run(false, false, 0, XConstants.SORT_DESC), dialect);
      }
   }

   @Test
   void detailSortUnknownSourceIsUnchanged() throws Exception {
      DialectTable.helper = null;

      assertEquals(List.of("null", "0.0", "0.01", "0.05", "0.1", "0.15"),
                   run(false, false, 0, XConstants.SORT_ASC));
   }

   @Test
   void subMVDetailSortFollowsDialect() throws Exception {
      DialectTable.helper = SQLHelper.getSQLHelper("db2");

      assertEquals(List.of("0.0", "0.01", "0.05", "0.1", "0.15", "null"),
                   run(false, true, 0, XConstants.SORT_ASC));
      assertEquals(List.of("null", "0.15", "0.1", "0.05", "0.01", "0.0"),
                   run(false, true, 0, XConstants.SORT_DESC));

      DialectTable.helper = SQLHelper.getSQLHelper("mysql");

      assertEquals(List.of("null", "0.0", "0.01", "0.05", "0.1", "0.15"),
                   run(false, true, 0, XConstants.SORT_ASC));
   }

   @Test
   void detailSortWithScriptColumnIsNotPushedAndKeepsNullLowest() throws Exception {
      // Bug #82322 round 2: one sort column that cannot be merged (a script) leaves the whole
      // sort, the plain column too, to the in-memory sort without MV, where NULL is lowest
      for(String dialect : new String[] { "db2", "oracle", "postgresql" }) {
         DialectTable.helper = SQLHelper.getSQLHelper(dialect);

         for(boolean sub : new boolean[] { false, true }) {
            for(int script : new int[] { SCRIPT_AFTER, SCRIPT_BEFORE }) {
               String msg = dialect + " sub=" + sub + " script=" + script;
               assertEquals(List.of("null", "0.0", "0.01", "0.05", "0.1", "0.15"),
                            run(false, sub, 0, XConstants.SORT_ASC, script), msg);
               assertEquals(List.of("0.15", "0.1", "0.05", "0.01", "0.0", "null"),
                            run(false, sub, 0, XConstants.SORT_DESC, script), msg);
            }
         }
      }
   }

   @Test
   void detailSortWithoutScriptColumnStaysPushed() throws Exception {
      // the same table with only the plain column in the sort is pushed: NULL last when ascending
      DialectTable.helper = SQLHelper.getSQLHelper("db2");

      assertEquals(List.of("0.0", "0.01", "0.05", "0.1", "0.15", "null"),
                   run(false, false, 0, XConstants.SORT_ASC, SCRIPT_NONE));
   }

   @Test
   void detailSortWithScriptColumnNullsLowDialectIsUnchanged() throws Exception {
      DialectTable.helper = SQLHelper.getSQLHelper("mysql");

      assertEquals(List.of("null", "0.0", "0.01", "0.05", "0.1", "0.15"),
                   run(false, false, 0, XConstants.SORT_ASC, SCRIPT_AFTER));
   }

   @Test
   void aggregateSortNullsHighDialectFollowsDialect() throws Exception {
      aggregateSort = true;

      for(String dialect : new String[] { "db2", "oracle", "postgresql", "derby" }) {
         DialectTable.helper = SQLHelper.getSQLHelper(dialect);

         assertEquals(List.of("0.0", "0.01", "0.05", "0.1", "0.15", "null"),
                      run(true, false, 0, XConstants.SORT_ASC), dialect);
         assertEquals(List.of("null", "0.15", "0.1", "0.05", "0.01", "0.0"),
                      run(true, false, 0, XConstants.SORT_DESC), dialect);
      }
   }

   @Test
   void aggregateSortSubMVFollowsDialect() throws Exception {
      aggregateSort = true;
      DialectTable.helper = SQLHelper.getSQLHelper("db2");

      assertEquals(List.of("0.0", "0.01", "0.05", "0.1", "0.15", "null"),
                   run(true, true, 0, XConstants.SORT_ASC));
   }

   @Test
   void aggregateSortNullsLowOrUnknownIsUnchanged() throws Exception {
      aggregateSort = true;

      for(String dialect : new String[] { "mysql", "sql server" }) {
         DialectTable.helper = SQLHelper.getSQLHelper(dialect);

         assertEquals(List.of("null", "0.0", "0.01", "0.05", "0.1", "0.15"),
                      run(true, false, 0, XConstants.SORT_ASC), dialect);
         assertEquals(List.of("0.15", "0.1", "0.05", "0.01", "0.0", "null"),
                      run(true, false, 0, XConstants.SORT_DESC), dialect);
      }

      DialectTable.helper = null;

      assertEquals(List.of("null", "0.0", "0.01", "0.05", "0.1", "0.15"),
                   run(true, false, 0, XConstants.SORT_ASC));
   }

   @Test
   void derbyGroupSortFollowsDialect() throws Exception {
      DialectTable.helper = SQLHelper.getSQLHelper("derby");

      assertEquals(List.of("0.0", "0.01", "0.05", "0.1", "0.15", "null"),
                   run(true, false, 0, XConstants.SORT_ASC));
      assertEquals(List.of("null", "0.15", "0.1", "0.05", "0.01", "0.0"),
                   run(true, false, 0, XConstants.SORT_DESC));
   }

   @Test
   void clickhouseNullsLastInBothDirections() throws Exception {
      DialectTable.helper = SQLHelper.getSQLHelper("clickhouse");

      for(boolean grouped : new boolean[] { true, false }) {
         assertEquals(List.of("0.0", "0.01", "0.05", "0.1", "0.15", "null"),
                      run(grouped, false, 0, XConstants.SORT_ASC), "grouped=" + grouped);
         assertEquals(List.of("0.15", "0.1", "0.05", "0.01", "0.0", "null"),
                      run(grouped, false, 0, XConstants.SORT_DESC), "grouped=" + grouped);
      }

      aggregateSort = true;

      assertEquals(List.of("0.0", "0.01", "0.05", "0.1", "0.15", "null"),
                   run(true, false, 0, XConstants.SORT_ASC));
      assertEquals(List.of("0.15", "0.1", "0.05", "0.01", "0.0", "null"),
                   run(true, false, 0, XConstants.SORT_DESC));
   }

   /**
    * Applies the MV post sorts and the max rows filter, in the order of
    * {@code MVAssetQuery.getTableLens()}, to a table of six groups (one of them NULL) in
    * scrambled order, and returns the first column of the result.
    */
   private List<String> run(boolean grouped, boolean sub, int maxRows, int order) throws Exception {
      return run(grouped, sub, maxRows, order, SCRIPT_NONE);
   }

   /**
    * @param script SCRIPT_NONE, or SCRIPT_AFTER/SCRIPT_BEFORE to add a script expression column
    *               to the sort after/before the DISCOUNT column.
    */
   private List<String> run(boolean grouped, boolean sub, int maxRows, int order, int script)
      throws Exception
   {
      Worksheet ws = new Worksheet();
      DialectTable table = new DialectTable(ws, "T1");
      table.setSourceInfo(new SourceInfo(SourceInfo.PHYSICAL_TABLE, "ds1", "T"));
      ColumnSelection sel = new ColumnSelection();
      ColumnRef discount = new ColumnRef(new AttributeRef(null, "DISCOUNT"));
      ColumnRef id = new ColumnRef(new AttributeRef(null, "ORDER_ID"));
      sel.addAttribute(discount);
      sel.addAttribute(id);
      ExpressionRef exp = new ExpressionRef();
      exp.setName("dx");
      exp.setExpression("0");
      ColumnRef dx = new ColumnRef(exp);
      // an expression column is a SQL expression by default; this one is a script
      dx.setSQL(false);

      if(script != SCRIPT_NONE) {
         sel.addAttribute(dx);
      }

      table.setColumnSelection(sel);

      if(aggregateSort) {
         // Bug #83671: group by ORDER_ID, Sum(DISCOUNT), sorted by the aggregate column
         AggregateInfo ainfo = new AggregateInfo();
         ainfo.addGroup(new GroupRef(id));
         ainfo.addAggregate(new AggregateRef(discount, AggregateFormula.SUM));
         table.setAggregateInfo(ainfo);
      }
      else if(grouped) {
         AggregateInfo ainfo = new AggregateInfo();
         ainfo.addGroup(new GroupRef(discount));
         ainfo.addAggregate(new AggregateRef(id, AggregateFormula.COUNT_ALL));
         table.setAggregateInfo(ainfo);
      }

      SortInfo sinfo = new SortInfo();
      SortRef sort = new SortRef(discount);
      sort.setOrder(order);
      SortRef dxSort = new SortRef(dx);
      dxSort.setOrder(order);

      if(script == SCRIPT_BEFORE) {
         sinfo.addSort(dxSort);
      }

      sinfo.addSort(sort);

      if(script == SCRIPT_AFTER) {
         sinfo.addSort(dxSort);
      }

      table.setSortInfo(sinfo);
      table.setMaxRows(maxRows);
      ws.addAssembly(table);

      AssetEntry wsEntry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                          AssetEntry.Type.WORKSHEET, "ws1", null);
      table.setRuntimeMV(new RuntimeMV(wsEntry, null, null, "T1", "MV1", sub, 0L, null));
      AssetQuery query = MVAssetQuery.createQuery(table, user, new VariableTable(), false,
                                                  AssetQuerySandbox.RUNTIME_MODE);
      DefaultTableLens base = new DefaultTableLens(7, script == SCRIPT_NONE ? 2 : 3);
      base.setObject(0, 0, aggregateSort ? "ORDER_ID" : "DISCOUNT");
      base.setObject(0, 1, aggregateSort ? "Sum(DISCOUNT)" : "Total");

      if(script != SCRIPT_NONE) {
         base.setObject(0, 2, "dx");
      }
      Object[] values = { 0.15, 0.05, null, 0.0, 0.1, 0.01 };

      for(int i = 0; i < values.length; i++) {
         base.setObject(i + 1, aggregateSort ? 1 : 0, values[i]);
         base.setObject(i + 1, aggregateSort ? 0 : 1, i + 1);

         if(script != SCRIPT_NONE) {
            base.setObject(i + 1, 2, 0);
         }
      }

      VariableTable vars = new VariableTable();
      query.merge(vars);
      TableLens result = (TableLens) invoke(query, "getSortTableLens", base, vars);
      result = (TableLens) invoke(query, "getSortSummaryTableLens", result, vars);
      result = (TableLens) invoke(query, "getMaxRowsTableLens", result, vars);
      List<String> rows = new ArrayList<>();

      result.moreRows(Integer.MAX_VALUE);

      for(int r = 1; r < result.getRowCount(); r++) {
         rows.add(String.valueOf(result.getObject(r, aggregateSort ? 1 : 0)));
      }

      return rows;
   }

   private static Object invoke(Object obj, String name, Object... args)
      throws Exception
   {
      for(Class<?> c = obj.getClass(); c != null; c = c.getSuperclass()) {
         for(Method m : c.getDeclaredMethods()) {
            if(m.getName().equals(name) && m.getParameterCount() == args.length) {
               m.setAccessible(true);

               try {
                  return m.invoke(obj, args);
               }
               catch(InvocationTargetException e) {
                  if(e.getCause() instanceof Exception cause) {
                     throw cause;
                  }

                  throw e;
               }
            }
         }
      }

      throw new NoSuchMethodException(name);
   }

   /** A physical table whose SQL helper (the source dialect) is set by the test. */
   public static class DialectTable extends PhysicalBoundTableAssembly {
      public DialectTable(Worksheet ws, String name) {
         super(ws, name);
      }

      @Override
      public SQLHelper getSQLHelper() {
         return helper;
      }

      static SQLHelper helper;
   }

   private static final int SCRIPT_NONE = 0;
   private static final int SCRIPT_AFTER = 1;
   private static final int SCRIPT_BEFORE = 2;
   private XPrincipal user;
   private boolean aggregateSort;
}
