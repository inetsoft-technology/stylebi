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
package inetsoft.report.composition.execution;

import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.vpm.VpmProcessor;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.DateComparisonInfo;
import inetsoft.util.ThreadContext;
import inetsoft.util.script.graal.pool.PoolConfig;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.security.Principal;
import java.sql.*;
import java.util.*;

import static inetsoft.report.composition.execution.PeriodChartFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The compared periods of a chart on a database table are read under the row security of the
 * chart. The community edition has no such security, so a stand-in adds the condition where the
 * enterprise one does.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  RowFetchFailureTest.JdbcConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartPeriodRowSecurityTest {
   @BeforeAll
   static void createTable() throws Exception {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");

      try(Connection conn = ds.getConnection(); Statement stmt = conn.createStatement()) {
         stmt.executeUpdate("create table period_orders (ordered timestamp, region varchar(10), " +
                               "customer varchar(10), amount int)");

         try(PreparedStatement insert =
                conn.prepareStatement("insert into period_orders values (?, ?, ?, ?)"))
         {
            for(Object[] row : PeriodChartFixture.rows()) {
               for(int i = 0; i < 3; i++) {
                  insert.setObject(i + 1, row[i]);
               }

               insert.setObject(4, row[3], Types.INTEGER);
               insert.executeUpdate();
            }
         }
      }
   }

   @BeforeEach
   void setUp() throws Exception {
      AssetDataCache.getCache().clearCache();
      SreeEnv.setProperty(PoolConfig.ENABLED, "false");
      oldPrincipal = ThreadContext.getPrincipal();
      ThreadContext.setPrincipal(SUtil.getPrincipal(
         new IdentityID(XPrincipal.SYSTEM, OrganizationManager.getInstance().getCurrentOrgID()),
         null, false));
      oldProcessor = VpmProcessor.getInstance();
      box = sandbox();
   }

   @AfterEach
   void tearDown() {
      ReflectionTestUtils.setField(VpmProcessor.class, "processor", oldProcessor);
      ThreadContext.setPrincipal(oldPrincipal);
      SreeEnv.remove(PoolConfig.ENABLED);
      box.dispose();
      AssetDataCache.getCache().clearCache();
   }

   @Test
   void allRowsWithoutSecurity() throws Exception {
      check("1010 / 500", "84.1667 / 166.6667", "4 / 4");
   }

   @Test
   void onlyTheRowsTheUserMaySee() throws Exception {
      Security security = new Security();
      ReflectionTestUtils.setField(VpmProcessor.class, "processor", security);
      box.getVGraphPair(CHART);
      Set<Principal> users = new HashSet<>(security.users);
      assertFalse(security.conditions.isEmpty(), "premise: the chart's own query");
      assertFalse(security.hidden.isEmpty(), "premise: the chart's own query");
      security.conditions.clear();
      security.hidden.clear();
      security.users.clear();

      check("610 / 380", "87.1429 / 190", "3 / 3");
      assertFalse(security.conditions.isEmpty());
      assertTrue(security.hidden.containsAll(security.conditions), "hidden columns too");
      assertEquals(users, security.users);
   }

   private void check(String... expected) throws Exception {
      box.getVGraphPair(CHART);
      DateComparisonPeriodValues values = box.getDateComparisonPeriods(CHART);
      assertEquals(List.of(expected), List.of(text(values, SUM), text(values, AVERAGE),
                                              text(values, DISTINCT)));
   }

   private static final class Security extends VpmProcessor {
      @Override
      public XQuery applyConditions(XQuery query, VariableTable vars, boolean checkVariable,
                                    Principal user)
      {
         JDBCQuery copy = (JDBCQuery) query.clone();
         UniformSQL sql = (UniformSQL) copy.getSQLDefinition();

         if(copy.getProperty("vpmCondition") == null) {
            // the table itself, or the query around it
            String region = sql.getSelectTable(0).getAlias() + ".region";
            sql.combineWhereByAnd(new XBinaryCondition(
               new XExpression(region, XExpression.EXPRESSION),
               new XExpression("'East'", XExpression.EXPRESSION), "="));
            sql.clearSQLString();
            copy.setProperty("vpmCondition", "true");
         }

         conditions.add(query.getName());
         users.add(user);
         return copy;
      }

      @Override
      public XQuery applyHiddenColumns(XQuery query, VariableTable vars, Principal user) {
         hidden.add(query.getName());
         users.add(user);
         return query;
      }

      private final Set<String> conditions = Collections.synchronizedSet(new HashSet<>());
      private final Set<String> hidden = Collections.synchronizedSet(new HashSet<>());
      private final Set<Principal> users = Collections.synchronizedSet(new HashSet<>());
   }

   private static ViewsheetSandbox sandbox() throws Exception {
      Worksheet ws = new Worksheet();
      SourceInfo source = new SourceInfo(XSourceInfo.ASSET, null, table(ws).getName());
      Viewsheet vs = new Viewsheet();
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, ws);
      addChart(vs, source, CHART,
               standard("Q-all-gM", "2021-08-17", false, true, DateComparisonInfo.CHANGE, 1),
               XConstants.MONTH_DATE_GROUP, SUM, AVERAGE, DISTINCT);
      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/periodrowsecurity", null,
         OrganizationManager.getInstance().getCurrentOrgID());
      ViewsheetSandbox box = new ViewsheetSandbox(
         vs, AbstractSheet.SHEET_RUNTIME_MODE, ThreadContext.getPrincipal(), false, entry);
      Field wbox = ViewsheetSandbox.class.getDeclaredField("wbox");
      wbox.setAccessible(true);
      AssetQuerySandbox tables = new AssetQuerySandbox(ws);
      tables.setBaseUser(ThreadContext.getPrincipal());
      wbox.set(box, tables);
      return box;
   }

   private static TableAssembly table(Worksheet ws) throws Exception {
      String text = "select period_orders.ordered as \"When\", period_orders.region as " +
         "\"Region\", period_orders.customer as \"Customer\", period_orders.amount as " +
         "\"Amount\" from period_orders";
      UniformSQL sql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class,
                                                        long.class);
      parse.setAccessible(true);
      // parse(String, int, long) is package private, PARSE_ALL is 0
      parse.invoke(sql, text, 0, 4000L);
      sql.setSQLString(text, false);
      assertEquals(UniformSQL.PARSE_SUCCESS, sql.getParseResult(), text);

      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("periodrowsecurity");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      sql.setDataSource(ds);
      JDBCQuery query = new JDBCQuery();
      query.setName("orders");
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(sql);

      SQLBoundTableAssembly table = new SQLBoundTableAssembly(ws, "orders");
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));
      table.setSQLEdited(true);
      ColumnSelection columns = new ColumnSelection();
      String[][] types = { { "When", XSchema.TIME_INSTANT }, { "Region", XSchema.STRING },
                           { "Customer", XSchema.STRING }, { "Amount", XSchema.INTEGER } };

      for(String[] type : types) {
         ColumnRef ref = new ColumnRef(new AttributeRef(type[0]));
         ref.setDataType(type[1]);
         columns.addAttribute(ref);
      }

      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
      return table;
   }

   // the Derby database of RowFetchFailureTest.JdbcConfig
   private static final String DB = "memory:rowfetchfailure";
   private Principal oldPrincipal;
   private VpmProcessor oldProcessor;
   private ViewsheetSandbox box;
}
