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

import inetsoft.mv.MVManager;
import inetsoft.report.TableLens;
import inetsoft.report.XSessionManager;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.*;
import inetsoft.util.Plugins;
import inetsoft.util.Tool;
import inetsoft.util.credential.CredentialService;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.sql.DataSource;
import java.io.*;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.Statement;
import java.sql.Types;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #84665: a fractional condition value on an integral column must not be bound as a SQL
 * parameter, the database narrows it to the column type (Derby turns 4.5 into 4). The
 * conditions run through {@link AssetQuery}, whose pre and post condition handlers override
 * the method of ConditionListHandler that writes such a value into the SQL. The column holds
 * 1 to 20 once each, so the number of rows tells which value was compared.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PreAssetQueryFractionalConditionJdbcTest.JdbcConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PreAssetQueryFractionalConditionJdbcTest {
   private static final String DB = "memory:preassetqueryfractional";

   @Configuration
   static class JdbcConfig {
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
         return new Plugins(blobStorageManager.getStorage("plugins", true), cluster,
                            eventPublisher);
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
         return new AssetDataCache(mock(DataSourceRegistry.class), provider);
      }

      @Bean
      public MVManager mvManager() {
         return mock(MVManager.class);
      }

      // the data service stands in for XEngine.execute and runs the query on Derby
      @Bean
      public XSessionManager xSessionManager(XSessionService sessionService) throws Exception {
         XRepository dataService = mock(XRepository.class);
         when(dataService.execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any()))
            .thenAnswer(inv -> {
               XQuery query = inv.getArgument(1);
               VariableTable vars = inv.getArgument(2);
               JDBCHandler handler = new JDBCHandler();
               handler.connect(query.getDataSource(), vars);
               return handler.execute(query, vars, inv.getArgument(3), inv.getArgument(5));
            });
         XSessionManager manager =
            new XSessionManager(dataService, sessionService, mock(DataSourceRegistry.class));
         manager.setCacheData(false);
         return manager;
      }
   }

   @BeforeAll
   static void createTables() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         try {
            stmt.executeUpdate("drop table q");
         }
         catch(Exception ignore) {
            // first run
         }

         stmt.executeUpdate("create table q (id int, qty int)");

         for(int i = 1; i <= 20; i++) {
            stmt.executeUpdate("insert into q values (" + i + ", " + i + ")");
         }

         try {
            stmt.executeUpdate("drop table s");
         }
         catch(Exception ignore) {
            // first run
         }

         stmt.executeUpdate("create table s (id int, r real, name varchar(10), d decimal(10,2))");
         stmt.executeUpdate("insert into s values (1, 0.1, '1.5', 4)");
         stmt.executeUpdate("insert into s values (2, 2.5, 'abc', 5)");
      }
   }

   @Test
   void comparisonOperators() throws Exception {
      assertRows(16, condition(XCondition.GREATER_THAN, true, false, 4.5));
      assertRows(16, condition(XCondition.GREATER_THAN, false, false, "4.5"));
      assertRows(4, condition(XCondition.LESS_THAN, false, false, 4.5));
      assertRows(4, condition(XCondition.LESS_THAN, true, false, "4.5"));
      assertRows(0, condition(XCondition.EQUAL_TO, false, false, 4.5));
      assertRows(6, condition(XCondition.BETWEEN, false, false, 4.5, 10.5));
      assertRows(1, condition(XCondition.ONE_OF, false, false, 4.5, 5));
   }

   @Test
   void negatedConditions() throws Exception {
      assertRows(4, condition(XCondition.GREATER_THAN, true, true, 4.5));
      assertRows(20, condition(XCondition.EQUAL_TO, false, true, 4.5));
      assertRows(19, condition(XCondition.ONE_OF, false, true, 4.5, 5));
   }

   @Test
   void javaScriptExpressionOperand() throws Exception {
      ExpressionValue value = new ExpressionValue();
      value.setType(ExpressionValue.JAVASCRIPT);
      value.setExpression("3 * 1.5");

      assertRows(16, condition(XCondition.GREATER_THAN, true, false, value));
   }

   @Test
   void variableOperand() throws Exception {
      VariableTable vars = new VariableTable();
      vars.put("v", 4.5);

      assertEquals(16, run(condition(XCondition.GREATER_THAN, true, false, variable()),
                           vars, -1).rows);
      assertEquals(0, run(condition(XCondition.EQUAL_TO, false, false, variable()),
                          vars, -1).rows);
   }

   /** The values of a multi-value variable reach the condition as one array. */
   @Test
   void multiValueVariableOneOf() throws Exception {
      VariableTable vars = new VariableTable();
      vars.put("v", new Object[] { 4.5, 5.0 });

      assertEquals(1, run(condition(XCondition.ONE_OF, false, false, variable()),
                          vars, -1).rows);
      assertEquals(19, run(condition(XCondition.ONE_OF, false, true, variable()),
                           vars, -1).rows);
   }

   /**
    * A null in the array stays a null parameter, as in an array without a fraction. It must
    * not drop the condition, and "not in" with a null keeps no row either way.
    */
   @Test
   void multiValueVariableOneOfWithNull() throws Exception {
      // control: no fraction, the array is bound as a whole
      assertOneOf(1, 0, 5.0, null);
      assertOneOf(0, 0, 4.5, null);
      assertOneOf(1, 0, null, 4.5, 5.0);
   }

   private static void assertOneOf(int rows, int negatedRows, Object... values)
      throws Exception
   {
      VariableTable vars = new VariableTable();
      vars.put("v", values);
      String label = Arrays.toString(values);

      assertEquals(rows, run(condition(XCondition.ONE_OF, false, false, variable()),
                             vars, -1).rows, label);
      assertEquals(negatedRows, run(condition(XCondition.ONE_OF, false, true, variable()),
                                    vars, -1).rows, "not " + label);
   }

   /** An asset saved before Bug #71789 holds the VARCHAR default sql type on its columns. */
   @Test
   void columnWithDefaultVarcharSqlType() throws Exception {
      assertEquals(16, run(condition(XCondition.GREATER_THAN, true, false, 4.5),
                           new VariableTable(), Types.VARCHAR).rows);
      assertEquals(0, run(condition(XCondition.EQUAL_TO, false, false, 4.5),
                          new VariableTable(), Types.VARCHAR).rows);
   }

   @Test
   void havingConditions() throws Exception {
      assertEquals(16, runHaving(AggregateFormula.MAX,
                                 condition(XCondition.GREATER_THAN, true, false, 4.5)));
      assertEquals(0, runHaving(AggregateFormula.SUM,
                                condition(XCondition.EQUAL_TO, false, false, 4.5)));
      // every group holds one row
      assertEquals(0, runHaving(AggregateFormula.COUNT_ALL,
                                condition(XCondition.GREATER_THAN, true, false, 1.5)));
   }

   /**
    * Bug #85575: StyleBI declares the SUM and COUNT of an integer column double, while the
    * database returns an integer and types a "?" from it. Each group holds one row, so the
    * sum of a group is its qty.
    */
   @Test
   void havingDoubleConditions() throws Exception {
      // the composer puts the aggregate on the condition item, saved sheets may name the column
      for(boolean aggregateRef : new boolean[] { true, false }) {
         assertHaving(16, aggregateRef, XCondition.GREATER_THAN, true, false, 4.5);
         assertHaving(16, aggregateRef, XCondition.GREATER_THAN, false, false, "4.5");
         assertHaving(4, aggregateRef, XCondition.LESS_THAN, false, false, 4.5);
         assertHaving(4, aggregateRef, XCondition.LESS_THAN, true, false, 4.5);
         assertHaving(0, aggregateRef, XCondition.EQUAL_TO, false, false, 4.5);
         assertHaving(20, aggregateRef, XCondition.EQUAL_TO, false, true, 4.5);
         assertHaving(6, aggregateRef, XCondition.BETWEEN, false, false, 4.5, 10.5);
         assertHaving(1, aggregateRef, XCondition.ONE_OF, false, false, 4.5, 5.0);
         assertHaving(19, aggregateRef, XCondition.ONE_OF, false, true, 4.5, 5.0);

         ExpressionValue value = new ExpressionValue();
         value.setType(ExpressionValue.JAVASCRIPT);
         value.setExpression("3 * 1.5");
         assertHaving(16, aggregateRef, XCondition.GREATER_THAN, true, false, value);

         VariableTable vars = new VariableTable();
         vars.put("v", 4.5);
         assertEquals(16, having(AggregateFormula.SUM, aggregateRef, vars, doubleCondition(
            XCondition.GREATER_THAN, true, false, doubleVariable())).rows);

         vars = new VariableTable();
         vars.put("v", new Object[] { 4.5, 5.0 });
         assertEquals(1, having(AggregateFormula.SUM, aggregateRef, vars, doubleCondition(
            XCondition.ONE_OF, false, false, doubleVariable())).rows);

         assertEquals(0, having(AggregateFormula.COUNT_ALL, aggregateRef, new VariableTable(),
            doubleCondition(XCondition.GREATER_THAN, true, false, 1.5)).rows);
      }
   }

   /** An asset saved before Bug #71789 holds the VARCHAR default sql type on its columns. */
   @Test
   void havingOnColumnWithDefaultVarcharSqlType() throws Exception {
      Worksheet ws = new Worksheet();
      Result result = grouped(ws, table(ws, Types.VARCHAR), AggregateFormula.SUM, true,
                              new VariableTable(),
                              doubleCondition(XCondition.GREATER_THAN, true, false, 4.5));
      assertEquals(16, result.rows, result.sql);
   }

   /** A negative fraction, and a sum of a column whose integer sql type is known. */
   @Test
   void havingNegativeFractionAndKnownIntegerSource() throws Exception {
      for(int sqlType : new int[] { -1, Types.INTEGER }) {
         assertEquals(20, sumHaving(sqlType, XCondition.GREATER_THAN, false, -4.5).rows);
         assertEquals(0, sumHaving(sqlType, XCondition.LESS_THAN, true, -4.5).rows);
         assertEquals(16, sumHaving(sqlType, XCondition.GREATER_THAN, true, 4.5).rows);
         assertEquals(0, sumHaving(sqlType, XCondition.EQUAL_TO, false, 4.5).rows);
      }
   }

   private static Result sumHaving(int sqlType, int op, boolean equal, Object value)
      throws Exception
   {
      Worksheet ws = new Worksheet();
      return grouped(ws, table(ws, sqlType), AggregateFormula.SUM, true, new VariableTable(),
                     doubleCondition(op, equal, false, value));
   }

   /** Text with a type suffix is read as its number before the literal is written. */
   @Test
   void havingNumberTextWithTypeSuffix() throws Exception {
      for(String text : new String[] { "4.5d", "4.5f" }) {
         VariableTable vars = new VariableTable();
         vars.put("v", new Object[] { text, "5" });
         assertEquals(16, sumHaving(-1, XCondition.GREATER_THAN, false, text).rows, text);
         assertEquals(1, having(AggregateFormula.SUM, true, vars, doubleCondition(
            XCondition.ONE_OF, false, false, doubleVariable())).rows, text);
      }
   }

   /** A whole value is still bound as a parameter. */
   @Test
   void havingDoubleWholeValueIsBound() throws Exception {
      Result result = having(AggregateFormula.SUM, true, new VariableTable(),
                             doubleCondition(XCondition.GREATER_THAN, true, false, 4.0));
      assertEquals(17, result.rows, result.sql);
      assertTrue(result.sql.contains("$("), result.sql);
   }

   @Test
   void savedAndReloadedHavingDoubleCondition() throws Exception {
      for(Object value : new Object[] { 4.5, "4.5" }) {
         Condition ge = reload(doubleCondition(XCondition.GREATER_THAN, true, false, value));
         assertEquals(XSchema.DOUBLE, ge.getType());
         assertEquals(16, having(AggregateFormula.SUM, true, new VariableTable(), ge).rows);
      }
   }

   /**
    * The markings of Bug #82976 stay: a REAL aggregate and the MAX of a character column
    * are bound as before, and so is an aggregate of a column known to be decimal.
    */
   @Test
   void havingDoubleConditionOnOtherColumns() throws Exception {
      Result real = otherHaving("r", XSchema.FLOAT, Types.REAL, AggregateFormula.SUM,
                                doubleCondition(XCondition.EQUAL_TO, false, false, 0.1));
      assertEquals(1, real.rows, real.sql);
      assertTrue(real.sql.contains("$("), real.sql);

      Result text = otherHaving("name", XSchema.STRING, Types.VARCHAR, AggregateFormula.MAX,
                                doubleCondition(XCondition.EQUAL_TO, false, false, 1.5));
      assertEquals(1, text.rows, text.sql);
      assertTrue(text.sql.contains("$("), text.sql);

      Result decimal = otherHaving("d", XSchema.DOUBLE, Types.DECIMAL, AggregateFormula.SUM,
                                   doubleCondition(XCondition.GREATER_THAN, true, false, 4.5));
      assertEquals(1, decimal.rows, decimal.sql);
      assertTrue(decimal.sql.contains("$("), decimal.sql);
   }

   private static void assertHaving(int rows, boolean aggregateRef, int op, boolean equal,
                                    boolean negated, Object... values) throws Exception
   {
      Condition cond = doubleCondition(op, equal, negated, values);
      String label = (aggregateRef ? "aggregate " : "column ") + cond;
      Result result = having(AggregateFormula.SUM, aggregateRef, new VariableTable(), cond);
      assertEquals(rows, result.rows, label + ": " + result.sql);
   }

   private static Result having(AggregateFormula formula, boolean aggregateRef,
                                VariableTable vars, Condition cond) throws Exception
   {
      Worksheet ws = new Worksheet();
      return grouped(ws, table(ws, -1), formula, aggregateRef, vars, cond);
   }

   private static Result otherHaving(String column, String type, int sqlType,
                                     AggregateFormula formula, Condition cond) throws Exception
   {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly table = table(ws, "s", column, type, sqlType);
      return grouped(ws, table, formula, true, new VariableTable(), cond);
   }

   // a mirror of the SQL table, grouped by id, with a condition on the aggregate
   private static Result grouped(Worksheet ws, SQLBoundTableAssembly table,
                                 AggregateFormula formula, boolean aggregateRef,
                                 VariableTable vars, Condition cond) throws Exception
   {
      MirrorTableAssembly mirror = new MirrorTableAssembly(ws, "M1", null, false, table);
      ws.addAssembly(mirror);
      ColumnSelection columns = mirror.getColumnSelection(false);
      ColumnRef id = (ColumnRef) columns.getAttribute(0);
      ColumnRef value = (ColumnRef) columns.getAttribute(1);
      AggregateInfo info = new AggregateInfo();
      info.addGroup(new GroupRef(id));
      AggregateRef aggregate = new AggregateRef(value, formula);
      info.addAggregate(aggregate);
      mirror.setAggregateInfo(info);
      mirror.setAggregate(true);
      // a cached result has no sql and may be of the other shape of the condition
      mirror.setProperty("no_cache", "true");
      ConditionList conds = new ConditionList();
      conds.append(new ConditionItem(aggregateRef ? aggregate : value, cond, 0));
      mirror.setPostConditionList(conds);

      Result result = execute(ws, mirror, vars);
      assertTrue(result.sql.contains(" having "), aggregateRef + " " + cond + ": " + result.sql);
      return result;
   }

   /** The fraction must survive saving and reopening the asset. */
   @Test
   void savedAndReloadedCondition() throws Exception {
      for(Object value : new Object[] { 4.5, "4.5" }) {
         Condition ge = reload(condition(XCondition.GREATER_THAN, true, false, value));
         assertEquals(4.5, ge.getValue(0), "parsed value of " + value.getClass());
         assertRows(16, ge);
         assertRows(0, reload(condition(XCondition.EQUAL_TO, false, false, value)));
         assertRows(1, reload(condition(XCondition.ONE_OF, false, false, value, 5)));
      }

      // a whole value is read back as the column type, as before
      Condition whole = reload(condition(XCondition.GREATER_THAN, true, false, "4.0"));
      assertEquals(4, whole.getValue(0));
   }

   private static final class Result {
      String sql;
      int rows;
   }

   private static void assertRows(int expected, Condition cond) throws Exception {
      String label = cond.toString();
      Result result = run(cond, new VariableTable(), -1);
      assertEquals(expected, result.rows, label + ": " + result.sql);
   }

   private static Result run(Condition cond, VariableTable vars, int sqlType) throws Exception {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly table = table(ws, sqlType);
      table.setPreConditionList(list((ColumnRef) table.getColumnSelection(false)
         .getAttribute(1), cond));

      Result result = execute(ws, table, vars);
      // the condition is pushed to the SQL, or the database never saw the value
      assertTrue(result.sql.contains(" where "), result.sql);
      return result;
   }

   // a mirror of the SQL table, grouped by id, with a condition on the aggregate of qty
   private static int runHaving(AggregateFormula formula, Condition cond) throws Exception {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly table = table(ws, -1);
      MirrorTableAssembly mirror = new MirrorTableAssembly(ws, "M1", null, false, table);
      ws.addAssembly(mirror);
      ColumnSelection columns = mirror.getColumnSelection(false);
      ColumnRef id = (ColumnRef) columns.getAttribute(0);
      ColumnRef qty = (ColumnRef) columns.getAttribute(1);
      AggregateInfo info = new AggregateInfo();
      info.addGroup(new GroupRef(id));
      info.addAggregate(new AggregateRef(qty, formula));
      mirror.setAggregateInfo(info);
      mirror.setAggregate(true);
      // a cached result has no sql and may be of the other shape of the condition
      mirror.setProperty("no_cache", "true");
      mirror.setPostConditionList(list(qty, cond));

      Result result = execute(ws, mirror, new VariableTable());
      assertTrue(result.sql.contains(" having "), result.sql);
      return result.rows;
   }

   private static Result execute(Worksheet ws, TableAssembly table, VariableTable vars)
      throws Exception
   {
      AssetQuery query = AssetQuery.createAssetQuery(
         table, AssetQuerySandbox.RUNTIME_MODE, new AssetQuerySandbox(ws), false, -1L,
         true, false);
      TableLens lens = query.getTableLens(vars);
      assertNotNull(lens, "the query failed, see the log");
      lens.moreRows(Integer.MAX_VALUE);
      Result result = new Result();
      result.rows = lens.getRowCount() - 1;
      result.sql = ((PreAssetQuery) query).getUniformSQL().getSQLString().trim()
         .replaceAll("\\s+", " ");
      return result;
   }

   private static Condition condition(int op, boolean equal, boolean negated, Object... values) {
      AssetCondition cond = new AssetCondition(XSchema.INTEGER);
      cond.setOperation(op);
      cond.setEqual(equal);
      cond.setNegated(negated);

      for(Object value : values) {
         cond.addValue(value);
      }

      return cond;
   }

   private static Condition doubleCondition(int op, boolean equal, boolean negated,
                                           Object... values)
   {
      AssetCondition cond = (AssetCondition) condition(op, equal, negated);
      cond.setType(XSchema.DOUBLE);

      for(Object value : values) {
         cond.addValue(value);
      }

      return cond;
   }

   private static UserVariable doubleVariable() {
      UserVariable var = new UserVariable("v");
      var.setTypeNode(new inetsoft.uql.schema.XTypeNode(XSchema.DOUBLE));
      return var;
   }

   private static UserVariable variable() {
      UserVariable var = new UserVariable("v");
      var.setTypeNode(new inetsoft.uql.schema.XTypeNode(XSchema.INTEGER));
      return var;
   }

   private static ConditionList list(ColumnRef column, Condition cond) {
      ConditionList conds = new ConditionList();
      conds.append(new ConditionItem(column, cond, 0));
      return conds;
   }

   private static Condition reload(Condition cond) throws Exception {
      AttributeRef attr = new AttributeRef("qty");
      attr.setDataType(XSchema.INTEGER);
      StringWriter buffer = new StringWriter();

      try(PrintWriter writer = new PrintWriter(buffer)) {
         list(new ColumnRef(attr), cond).writeXML(writer);
      }

      ConditionList parsed = new ConditionList();
      parsed.parseXML(Tool.parseXML(new StringReader(buffer.toString())).getDocumentElement());
      return (Condition) parsed.getConditionItem(0).getXCondition();
   }

   private static SQLBoundTableAssembly table(Worksheet ws, int sqlType) throws Exception {
      return table(ws, "q", "qty", XSchema.INTEGER, sqlType);
   }

   private static SQLBoundTableAssembly table(Worksheet ws, String source, String column,
                                              String type, int sqlType) throws Exception
   {
      String text = "select " + source + ".id, " + source + "." + column + " from " + source;
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class,
                                                        long.class);
      parse.setAccessible(true);
      // parse(String, int, long) is package private, PARSE_ALL is 0
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);
      assertEquals(UniformSQL.PARSE_SUCCESS, usql.getParseResult(), text);

      JDBCDataSource ds = dataSource();
      usql.setDataSource(ds);
      JDBCQuery query = new JDBCQuery();
      query.setName("T1");
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(usql);

      SQLBoundTableAssembly table = new SQLBoundTableAssembly(ws, "T1");
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));
      table.setSQLEdited(true);
      table.setProperty("no_cache", "true");

      ColumnSelection columns = new ColumnSelection();

      for(String col : new String[] { "id", column }) {
         AttributeRef attr = new AttributeRef(col);
         String colType = "id".equals(col) ? XSchema.INTEGER : type;
         attr.setDataType(colType);

         if(sqlType != -1) {
            attr.setSqlType("id".equals(col) && !"qty".equals(column) ? Types.INTEGER : sqlType);
         }

         ColumnRef ref = new ColumnRef(attr);
         ref.setDataType(colType);
         columns.addAttribute(ref);
      }

      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
      return table;
   }

   private static JDBCDataSource dataSource() {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("preassetqueryfractional");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      return ds;
   }

   private static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }
}
