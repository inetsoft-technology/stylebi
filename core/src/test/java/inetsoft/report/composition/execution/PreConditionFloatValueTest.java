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
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.*;
import inetsoft.util.CoreTool;
import inetsoft.util.Plugins;
import inetsoft.util.credential.CredentialService;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.sql.DataSource;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.sql.*;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82410: a worksheet pre-condition on a DECIMAL column with a Float variable value
 * (0.15f) kept no 0.15 row: in memory the Float was compared as the widened double
 * 0.15000000596..., and in the SQL it was bound as a REAL, which Derby compares at that
 * precision too. Both sides must read the value as the decimal 0.15 for every operator.
 * The SQL side runs the real merge chain on embedded Derby (AssetQuerySandbox -> mergeWhere
 * -> PreConditionListHandler -> ConditionListHandler -> JDBCHandler) with a cold data cache;
 * the in-memory side filters a script column that is not merged into the SQL.
 * The same holds for a SQL expression column and an aggregate merged into HAVING, which have
 * no sqlType of their own, and for a String-typed script column holding "0.15"; a Float
 * compared with a REAL column (or an expression on one) is still bound as a REAL.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PreConditionFloatValueTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PreConditionFloatValueTest {
   private static final String DB = "memory:bug82410";
   /** The SQL text of each query sent to the database, before VarSQL. */
   private static final List<String> SENT = Collections.synchronizedList(new ArrayList<>());
   /** The condition values bound to each query sent to the database. */
   private static final List<Object> BOUND = Collections.synchronizedList(new ArrayList<>());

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
         return new AssetDataCache(mock(DataSourceRegistry.class), provider);
      }

      @Bean
      public MVManager mvManager() {
         return mock(MVManager.class);
      }

      // runs the query's SQL on the Derby table with the real JDBCHandler
      @Bean
      public XSessionManager xSessionManager(XSessionService sessionService) throws Exception {
         XDataService dataService = mock(XDataService.class);
         when(dataService.execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any()))
            .thenAnswer(inv -> {
               XQuery query = inv.getArgument(1);
               VariableTable vars = inv.getArgument(2);

               if(query instanceof JDBCQuery jquery) {
                  SENT.add(jquery.getSQLAsString());
               }

               for(Enumeration<String> e = vars.keys(); e.hasMoreElements();) {
                  String key = e.nextElement();

                  if(key.startsWith("dataselcond")) {
                     BOUND.add(vars.get(key));
                  }
               }

               JDBCHandler handler = new JDBCHandler();
               handler.connect(query.getDataSource(), vars);
               return handler.execute(query, vars, inv.getArgument(3), inv.getArgument(5));
            });
         return new XSessionManager(dataService, sessionService, mock(DataSourceRegistry.class));
      }
   }

   @BeforeAll
   static void createTable() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         try {
            stmt.executeUpdate("drop table orders");
         }
         catch(SQLException ignore) {
            // first run in this JVM
         }

         // the sample database's orders.discount is NUMERIC(3, 2)
         // rate holds the same values as a REAL column
         stmt.executeUpdate(
            "create table orders (order_id int, discount numeric(3, 2), rate real)");
         stmt.executeUpdate("insert into orders values (1, 0.10, 0.10)");
         stmt.executeUpdate("insert into orders values (2, 0.15, 0.15)");
         stmt.executeUpdate("insert into orders values (3, 0.15, 0.15)");
         stmt.executeUpdate("insert into orders values (4, 0.20, 0.20)");
      }
   }

   @BeforeEach
   void setUp() {
      DB_TYPE = 0;
      clearCaches();
      SENT.clear();
      BOUND.clear();
   }

   @AfterEach
   void tearDown() {
      clearCaches();
   }

   @AfterAll
   static void dropDatabase() {
      try {
         DriverManager.getConnection("jdbc:derby:" + DB + ";drop=true").close();
      }
      catch(SQLException ignore) {
         // Derby reports a successful drop as SQLState 08006
      }
   }

   /** label, operator, equal flag, variable values, expected order ids */
   static Stream<Arguments> cases() {
      return Stream.of(
         Arguments.of("= 0.15", XCondition.EQUAL_TO, false, new String[] { "0.15" }, List.of(2, 3)),
         Arguments.of("< 0.15", XCondition.LESS_THAN, false, new String[] { "0.15" }, List.of(1)),
         Arguments.of(">= 0.15", XCondition.GREATER_THAN, true, new String[] { "0.15" },
                      List.of(2, 3, 4)),
         Arguments.of("between 0.15 and 0.2", XCondition.BETWEEN, false,
                      new String[] { "0.15", "0.2" }, List.of(2, 3, 4)),
         Arguments.of("one of 0.15, 0.2", XCondition.ONE_OF, false,
                      new String[] { "0.15", "0.2" }, List.of(2, 3, 4)));
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("cases")
   void floatVariableInSql(String label, int op, boolean equal, String[] values,
                           List<Integer> expected) throws Exception
   {
      assertEquals(expected, ids(true, op, equal, XSchema.FLOAT, values),
                   label + "; sql " + lastSql() + " bound " + boundText());
      assertTrue(lastSql().contains("where"), "the condition must be merged into the SQL: " +
                 lastSql());
      assertBoundDecimals();
   }

   // one of with one multi-value variable: its value is a single array of Floats
   @Test
   void multiValueFloatVariableInSql() throws Exception {
      assertEquals(List.of(2, 3, 4), ids(true, XCondition.ONE_OF, false, XSchema.FLOAT,
                                         new String[] { "0.15", "0.2" }, true),
                   "sql " + lastSql() + " bound " + boundText());
      assertTrue(lastSql().contains("where"), "the condition must be merged into the SQL: " +
                 lastSql());
      assertEquals(1, BOUND.size(), "bound " + boundText());
      assertInstanceOf(Object[].class, BOUND.get(0), "bound " + boundText());
      assertEquals(2, ((Object[]) BOUND.get(0)).length, "bound " + boundText());
      assertBoundDecimals();
   }

   @Test
   void multiValueFloatVariableInMemory() throws Exception {
      assertEquals(List.of(2, 3, 4), ids(false, XCondition.ONE_OF, false, XSchema.FLOAT,
                                         new String[] { "0.15", "0.2" }, true));
   }

   @Test
   void multiValueDoubleVariable() throws Exception {
      String[] values = { "0.15", "0.2" };
      assertEquals(List.of(2, 3, 4), ids(true, XCondition.ONE_OF, false, XSchema.DOUBLE,
                                         values, true), "sql");
      assertEquals(List.of(2, 3, 4), ids(false, XCondition.ONE_OF, false, XSchema.DOUBLE,
                                         values, true), "memory");
   }

   // every bound condition value, and every element of a bound array, is a BigDecimal
   private static void assertBoundDecimals() {
      assertFalse(BOUND.isEmpty(), "no bound condition value");

      for(Object v : new ArrayList<>(BOUND)) {
         for(Object e : v instanceof Object[] arr ? arr : new Object[] { v }) {
            assertInstanceOf(BigDecimal.class, e, "bound " + boundText());
         }
      }
   }

   private static String boundText() {
      return BOUND.stream()
         .map(v -> v instanceof Object[] arr ? Arrays.deepToString(typed(arr)) : typed(v))
         .toList().toString();
   }

   private static Object[] typed(Object[] arr) {
      return Arrays.stream(arr).map(PreConditionFloatValueTest::typed).toArray();
   }

   private static String typed(Object v) {
      return v + (v == null ? "" : "(" + v.getClass().getSimpleName() + ")");
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("cases")
   void floatVariableInMemory(String label, int op, boolean equal, String[] values,
                              List<Integer> expected) throws Exception
   {
      assertEquals(expected, ids(false, op, equal, XSchema.FLOAT, values), label);
   }

   // control: a Double variable already matched on both sides and still does
   @ParameterizedTest(name = "{0}")
   @MethodSource("cases")
   void doubleVariable(String label, int op, boolean equal, String[] values,
                       List<Integer> expected) throws Exception
   {
      assertEquals(expected, ids(true, op, equal, XSchema.DOUBLE, values), "sql " + label);
      assertEquals(expected, ids(false, op, equal, XSchema.DOUBLE, values), "memory " + label);
   }

   /** label, operator, equal flag, variable values, multi-value variable */
   static Stream<Arguments> expressionCases() {
      return Stream.of(
         Arguments.of("= 0.15", XCondition.EQUAL_TO, false, new String[] { "0.15" }, false),
         Arguments.of(">= 0.15", XCondition.GREATER_THAN, true, new String[] { "0.15" }, false),
         Arguments.of("< 0.15", XCondition.LESS_THAN, false, new String[] { "0.15" }, false),
         Arguments.of("between 0.15 and 0.2", XCondition.BETWEEN, false,
                      new String[] { "0.15", "0.2" }, false),
         Arguments.of("one of 0.15, 0.2", XCondition.ONE_OF, false,
                      new String[] { "0.15", "0.2" }, false),
         Arguments.of("one of $(multi)", XCondition.ONE_OF, false,
                      new String[] { "0.15", "0.2" }, true));
   }

   // A SQL expression column has no sqlType on its condition field (Bug #82379), so the
   // decimal conversion has to come from the column the expression is built on.
   @ParameterizedTest(name = "DISC_SQL {0}")
   @MethodSource("expressionCases")
   void floatVariableOnSqlExpression(String label, int op, boolean equal, String[] values,
                                     boolean multi) throws Exception
   {
      assertSqlExpressionMatchesDouble("DISC_SQL", label, op, equal, values, multi);
   }

   // a computed expression over a NUMERIC column is converted the same way
   @ParameterizedTest(name = "DISC_CALC {0}")
   @MethodSource("expressionCases")
   void floatVariableOnComputedSqlExpression(String label, int op, boolean equal,
                                             String[] values, boolean multi) throws Exception
   {
      assertSqlExpressionMatchesDouble("DISC_CALC", label, op, equal, values, multi);
   }

   private void assertSqlExpressionMatchesDouble(String column, String label, int op,
                                                 boolean equal, String[] values, boolean multi)
      throws Exception
   {
      List<Integer> control = ids(column, XSchema.DOUBLE, op, equal, XSchema.DOUBLE, values,
                                  multi);
      assertFalse(control.isEmpty(), "double control " + label);
      assertEquals(control, ids(column, XSchema.DOUBLE, op, equal, XSchema.FLOAT, values, multi),
                   column + " " + label + "; sql " + lastSql() + " bound " + boundText());
      assertTrue(lastSql().contains("where"), "the condition must be merged into the SQL: " +
                 lastSql());
      assertBoundDecimals();
   }

   // A REAL column compared with a Float matches today because the Float is bound as a REAL;
   // a decimal 0.15 would not match the REAL 0.15f. The Float is left alone for an expression
   // built on a REAL column, whether a plain reference or computed.
   @ParameterizedTest(name = "{0}")
   @ValueSource(strings = { "RATE_SQL", "RATE_CALC", "RATE_CAST" })
   void floatVariableOnRealExpression(String column) throws Exception {
      assertEquals(List.of(2, 3), ids(column, XSchema.DOUBLE, XCondition.EQUAL_TO, false,
                                      XSchema.FLOAT, new String[] { "0.15" }, false),
                   column + "; sql " + lastSql() + " bound " + boundText());
      assertTrue(lastSql().contains("where"), "the condition must be merged into the SQL: " +
                 lastSql());
      assertInstanceOf(Float.class, BOUND.get(0), "bound " + boundText());
   }

   // Bug #83055: the runtime mirror over the bound table (selection list on a viewsheet)
   @ParameterizedTest(name = "mirror {0}")
   @ValueSource(strings = { "RATE_CAST" })
   void floatVariableOnDeclaredFloatExpressionThroughMirror(String column) throws Exception {
      assertEquals(List.of(2, 3), ids(column, XSchema.DOUBLE, XCondition.EQUAL_TO, false,
                                      XSchema.FLOAT, new String[] { "0.15" }, false, true),
                   column + "; sql " + lastSql() + " bound " + boundText());
      assertTrue(lastSql().contains("where"), "the condition must be merged into the SQL: " +
                 lastSql());
      assertInstanceOf(Float.class, BOUND.get(0), "bound " + boundText());
   }

   // Bug #83055: the declared type decides, not the expression text. A plain reference of a
   // NUMERIC column declared as float binds a Float (the rows are not asserted, the Float is
   // not the value of a NUMERIC column).
   @Test
   void floatVariableOnPlainReferenceDeclaredFloatBindsFloat() throws Exception {
      ids("RATE_PLAIN", XSchema.DOUBLE, XCondition.EQUAL_TO, false, XSchema.FLOAT,
          new String[] { "0.15" }, false);
      assertTrue(lastSql().contains("where"), "the condition must be merged into the SQL: " +
                 lastSql());
      assertInstanceOf(Float.class, BOUND.get(0), "bound " + boundText());
   }

   // Bug #83055: an aggregate over a declared float expression keeps the Float
   @Test
   void floatVariableInHavingOnDeclaredFloatExpression() throws Exception {
      havingRows("RATE_CAST", XCondition.EQUAL_TO, false, XSchema.FLOAT,
                 new String[] { "0.2" }, false);
      assertTrue(lastSql().contains("having"), "the condition must be merged into the SQL: " +
                 lastSql());
      assertInstanceOf(Float.class, BOUND.get(0), "bound " + boundText());
   }

   // a script column of the String type holds "0.15", the Float must compare as 0.15 with it
   @ParameterizedTest(name = "DISC_STR {0}")
   @MethodSource("expressionCases")
   void floatVariableOnStringColumnInMemory(String label, int op, boolean equal,
                                            String[] values, boolean multi) throws Exception
   {
      List<Integer> control = ids("DISC_STR", XSchema.STRING, op, equal, XSchema.DOUBLE, values,
                                  multi);
      assertFalse(control.isEmpty(), "double control " + label);
      assertFalse(lastSql().contains("where"), "the condition must be filtered in memory: " +
                  lastSql());
      assertEquals(control, ids("DISC_STR", XSchema.STRING, op, equal, XSchema.FLOAT, values,
                                multi), label);
   }

   /** label, operator, equal flag, variable values, multi-value variable; MAX(discount) is 0.2 */
   static Stream<Arguments> havingCases() {
      return Stream.of(
         Arguments.of("= 0.2", XCondition.EQUAL_TO, false, new String[] { "0.2" }, false),
         Arguments.of(">= 0.2", XCondition.GREATER_THAN, true, new String[] { "0.2" }, false),
         Arguments.of("between 0.2 and 0.3", XCondition.BETWEEN, false,
                      new String[] { "0.2", "0.3" }, false),
         Arguments.of("one of 0.15, 0.2", XCondition.ONE_OF, false,
                      new String[] { "0.15", "0.2" }, false),
         Arguments.of("one of $(multi)", XCondition.ONE_OF, false,
                      new String[] { "0.15", "0.2" }, true));
   }

   // an aggregate condition merged into the HAVING clause has no sqlType either
   @ParameterizedTest(name = "MAX(discount) {0}")
   @MethodSource("havingCases")
   void floatVariableInHaving(String label, int op, boolean equal, String[] values,
                              boolean multi) throws Exception
   {
      assertEquals(1, havingRows("discount", op, equal, XSchema.DOUBLE, values, multi),
                   "double control " + label);
      assertEquals(1, havingRows("discount", op, equal, XSchema.FLOAT, values, multi),
                   label + "; sql " + lastSql() + " bound " + boundText());
      assertTrue(lastSql().contains("having"), "the condition must be merged into the SQL: " +
                 lastSql());
      assertBoundDecimals();
   }

   // MAX(rate) is the REAL 0.2f, which a Float matches only when bound as a REAL
   @Test
   void floatVariableInHavingOnReal() throws Exception {
      assertEquals(1, havingRows("rate", XCondition.EQUAL_TO, false, XSchema.FLOAT,
                                 new String[] { "0.2" }, false),
                   "sql " + lastSql() + " bound " + boundText());
      assertTrue(lastSql().contains("having"), "the condition must be merged into the SQL: " +
                 lastSql());
      assertInstanceOf(Float.class, BOUND.get(0), "bound " + boundText());
   }

   // Bug #82976: the selection list of SUM/MIN/MAX of a REAL column gives a Double (the decimal
   // text of the REAL). PostgreSQL types these aggregates as real and compares a double
   // parameter with the widened real, so it never matches. Bind the Float it is the text of.
   @ParameterizedTest(name = "{0}")
   @ValueSource(strings = { "SUM", "MIN", "MAX" })
   void doubleVariableInHavingOnRealAggregateBindsFloat(String name) throws Exception {
      AggregateFormula formula = switch(name) {
         case "SUM" -> AggregateFormula.SUM;
         case "MIN" -> AggregateFormula.MIN;
         default -> AggregateFormula.MAX;
      };
      DB_TYPE = JDBCDataSource.JDBC_POSTGRESQL;
      havingRows("rate", formula, XCondition.EQUAL_TO, false, XSchema.DOUBLE,
                 new String[] { "0.2" }, false, cols -> {});
      assertFalse(BOUND.isEmpty(), "no bound condition value");
      assertEquals(0.2f, BOUND.get(0), "bound " + boundText());
      assertInstanceOf(Float.class, BOUND.get(0), "bound " + boundText());
   }

   @Test
   void doubleVariableInHavingOnRealAggregateOneOfBindsFloat() throws Exception {
      DB_TYPE = JDBCDataSource.JDBC_POSTGRESQL;
      havingRows("rate", AggregateFormula.MAX, XCondition.ONE_OF, false, XSchema.DOUBLE,
                 new String[] { "0.2", "0.15" }, true, cols -> {});
      assertFalse(BOUND.isEmpty(), "no bound condition value");
      Object[] arr = (Object[]) BOUND.get(0);
      assertArrayEquals(new Object[] { 0.2f, 0.15f }, arr, "bound " + boundText());
   }

   // other databases keep the Double
   @Test
   void doubleVariableInHavingOnRealAggregateStaysDoubleOffPostgreSql() throws Exception {
      havingRows("rate", AggregateFormula.SUM, XCondition.EQUAL_TO, false, XSchema.DOUBLE,
                 new String[] { "0.2" }, false, cols -> {});
      assertInstanceOf(Double.class, BOUND.get(0), "bound " + boundText());
   }

   // AVG of a REAL is double precision on PostgreSQL, a Double is what it must be compared with
   @Test
   void doubleVariableInHavingOnRealAverageStaysDouble() throws Exception {
      DB_TYPE = JDBCDataSource.JDBC_POSTGRESQL;
      havingRows("rate", AggregateFormula.AVG, XCondition.EQUAL_TO, false, XSchema.DOUBLE,
                 new String[] { "0.2" }, false, cols -> {});
      assertInstanceOf(Double.class, BOUND.get(0), "bound " + boundText());
   }

   // a Double that is not the decimal text of a Float (e.g. an exact widened real) stays a Double
   @Test
   void doubleVariableInHavingOnRealAggregateKeepsNonFloatDouble() throws Exception {
      DB_TYPE = JDBCDataSource.JDBC_POSTGRESQL;
      havingRows("rate", AggregateFormula.SUM, XCondition.EQUAL_TO, false, XSchema.DOUBLE,
                 new String[] { "0.30000000000000004" }, false, cols -> {});
      assertInstanceOf(Double.class, BOUND.get(0), "bound " + boundText());
   }

   // Bug #83055: a plain column of the JDBC FLOAT (double precision) type declared as float is
   // not an expression, the Float is still bound as the decimal it was typed as
   @Test
   void floatVariableInHavingOnPlainDoublePrecisionColumn() throws Exception {
      assertEquals(1, havingRows("discount", XCondition.EQUAL_TO, false, XSchema.FLOAT,
                                 new String[] { "0.2" }, false, cols -> {
         ColumnRef c = (ColumnRef) cols.getAttribute("discount");
         c.setDataType(XSchema.FLOAT);
         ((AttributeRef) c.getDataRef()).setSqlType(Types.FLOAT);
      }), "sql " + lastSql() + " bound " + boundText());
      assertTrue(lastSql().contains("having"), "the condition must be merged into the SQL: " +
                 lastSql());
      assertBoundDecimals();
   }

   /**
    * Runs "MAX(column) op $(v0) [, $(v1)]" as a post-condition of the whole table (no group
    * column, so the aggregate and its condition are merged into the SQL as a HAVING clause).
    *
    * @return the number of rows kept, 1 or 0.
    */
   private int havingRows(String column, int op, boolean equal, String varType,
                          String[] values, boolean multi) throws Exception
   {
      return havingRows(column, op, equal, varType, values, multi, cols -> {});
   }

   private int havingRows(String column, int op, boolean equal, String varType,
                          String[] values, boolean multi,
                          java.util.function.Consumer<ColumnSelection> prepare) throws Exception
   {
      return havingRows(column, AggregateFormula.MAX, op, equal, varType, values, multi, prepare);
   }

   private int havingRows(String column, AggregateFormula formula, int op, boolean equal,
                          String varType, String[] values, boolean multi,
                          java.util.function.Consumer<ColumnSelection> prepare) throws Exception
   {
      clearCaches();
      SENT.clear();
      BOUND.clear();
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly table = sqlTable(ws, true);
      ColumnSelection cols = table.getColumnSelection(false);
      prepare.accept(cols);
      AggregateInfo ainfo = new AggregateInfo();
      AggregateRef aggregate = new AggregateRef(cols.getAttribute(column), formula);
      ainfo.addAggregate(aggregate);
      table.setAggregateInfo(ainfo);
      table.setAggregate(true);

      AssetCondition cond = new AssetCondition();
      cond.setOperation(op);
      cond.setEqual(equal);
      cond.setType(XSchema.DOUBLE);
      AssetQuerySandbox box = new AssetQuerySandbox(ws);
      addValues(cond, box, varType, values, multi);

      ConditionList list = new ConditionList();
      list.append(new ConditionItem(aggregate, cond, 0));
      table.setPostConditionList(list);

      TableLens lens = box.getTableLens("T1", AbstractSheet.SHEET_RUNTIME_MODE);
      assertNotNull(lens);
      lens.moreRows(Integer.MAX_VALUE);
      return lens.getRowCount() - lens.getHeaderRowCount();
   }

   private static void addValues(AssetCondition cond, AssetQuerySandbox box, String varType,
                                 String[] values, boolean multi)
   {
      if(multi) {
         Object[] arr = new Object[values.length];

         for(int i = 0; i < values.length; i++) {
            arr[i] = CoreTool.getData(varType, values[i], true);
         }

         cond.addValue(new UserVariable("v0"));
         box.getVariableTable().put("v0", arr);
      }
      else {
         for(int i = 0; i < values.length; i++) {
            cond.addValue(new UserVariable("v" + i));
            box.getVariableTable().put("v" + i, CoreTool.getData(varType, values[i], true));
         }
      }
   }

   private static List<Integer> readIds(AssetQuerySandbox box, String name) throws Exception {
      TableLens lens = box.getTableLens(name, AbstractSheet.SHEET_RUNTIME_MODE);
      assertNotNull(lens);

      List<Integer> ids = new ArrayList<>();
      lens.moreRows(Integer.MAX_VALUE);
      assertTrue(lens.getColCount() >= 2, "query failed, placeholder lens returned");

      for(int r = lens.getHeaderRowCount(); lens.moreRows(r); r++) {
         ids.add(((Number) lens.getObject(r, 0)).intValue());
      }

      Collections.sort(ids);
      return ids;
   }

   // a cold cache for every query: JDBCHandler keys the query data cache by the bound values'
   // text only, so a Float 0.15 and a Double 0.15 query would share one entry
   private static void clearCaches() {
      AssetDataCache.getCache().clearCache();
      XSessionManager.clear();
   }

   private static String lastSql() {
      return SENT.isEmpty() ? "-" : SENT.get(SENT.size() - 1);
   }

   /**
    * Runs "column op $(v0) [, $(v1)]" as a pre-condition of a SQL-bound table, with each value
    * typed as a variable of the given type gets it. With sql, the condition is on the discount
    * column, which has the SQL type NUMERIC as a column dragged from the data source tree has,
    * and is merged into the SQL; otherwise it is on a script column copying discount, which is
    * filtered in memory.
    */
   private List<Integer> ids(boolean sql, int op, boolean equal, String varType, String[] values)
      throws Exception
   {
      return ids(sql, op, equal, varType, values, false);
   }

   /**
    * @param multi true to pass all values in one multi-value variable $(v0), whose value is an
    *              array, instead of one variable per value.
    */
   private List<Integer> ids(boolean sql, int op, boolean equal, String varType, String[] values,
                             boolean multi) throws Exception
   {
      return ids(sql ? "discount" : "DISC_JS", XSchema.DOUBLE, op, equal, varType, values, multi);
   }

   /**
    * Runs "column op $(v0) [, $(v1)]" on the named column, the condition typed as condType.
    */
   private List<Integer> ids(String column, String condType, int op, boolean equal,
                             String varType, String[] values, boolean multi) throws Exception
   {
      return ids(column, condType, op, equal, varType, values, multi, false);
   }

   private List<Integer> ids(String column, String condType, int op, boolean equal,
                             String varType, String[] values, boolean multi, boolean mirror)
      throws Exception
   {
      clearCaches();
      SENT.clear();
      BOUND.clear();
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly base = sqlTable(ws);
      TableAssembly table = base;

      if(mirror) {
         // script columns are evaluated in memory and keep the condition out of the SQL
         for(boolean pub : new boolean[] { false, true }) {
            ColumnSelection sel = base.getColumnSelection(pub);
            sel.removeAttribute(sel.getAttribute("DISC_JS"));
            sel.removeAttribute(sel.getAttribute("DISC_STR"));
            base.setColumnSelection(sel, pub);
         }

         table = new MirrorTableAssembly(ws, "M", base);
         ws.addAssembly(table);
      }

      AssetCondition cond = new AssetCondition();
      cond.setOperation(op);
      cond.setEqual(equal);
      cond.setType(condType);
      AssetQuerySandbox box = new AssetQuerySandbox(ws);
      addValues(cond, box, varType, values, multi);

      ConditionList list = new ConditionList();
      list.append(new ConditionItem(table.getColumnSelection(false).getAttribute(column), cond, 0));
      table.setPreConditionList(list);
      return readIds(box, mirror ? "M" : "T1");
   }

   // the database type given to the data source, 0 keeps the default (the Derby the SQL runs on)
   private static int DB_TYPE = 0;

   private static SQLBoundTableAssembly sqlTable(Worksheet ws) throws Exception {
      return sqlTable(ws, true);
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws, boolean expressions)
      throws Exception
   {
      String text = "select orders.order_id, orders.discount, orders.rate from orders";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class, long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);

      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug82410");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);

      if(DB_TYPE != 0) {
         ds.setDatabaseType(DB_TYPE);
      }

      ds.setRequireLogin(false);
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

      ColumnSelection columns = new ColumnSelection();
      AttributeRef idRef = new AttributeRef("order_id");
      idRef.setSqlType(Types.INTEGER);
      ColumnRef id = new ColumnRef(idRef);
      id.setDataType(XSchema.INTEGER);
      columns.addAttribute(id);

      AttributeRef discountRef = new AttributeRef("discount");
      discountRef.setSqlType(Types.NUMERIC);
      ColumnRef discount = new ColumnRef(discountRef);
      discount.setDataType(XSchema.DOUBLE);
      columns.addAttribute(discount);

      AttributeRef rateRef = new AttributeRef("rate");
      rateRef.setSqlType(Types.REAL);
      ColumnRef rate = new ColumnRef(rateRef);
      rate.setDataType(XSchema.FLOAT);
      columns.addAttribute(rate);

      if(expressions) {
         addExpressions(columns);
      }

      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
      return table;
   }

   private static void addExpressions(ColumnSelection columns) {
      ExpressionRef script = new ExpressionRef(null, "DISC_JS");
      script.setExpression("field['discount']");
      ColumnRef discountJs = new ColumnRef(script);
      discountJs.setDataType(XSchema.DOUBLE);
      discountJs.setSQL(false);
      columns.addAttribute(discountJs);

      // expression columns merged into the SQL (ColumnRef.isSQL() is true by default)
      columns.addAttribute(expression("DISC_SQL", "field['discount']", XSchema.DOUBLE, true));
      columns.addAttribute(expression("DISC_CALC", "field['discount'] * 1", XSchema.DOUBLE,
                                      true));
      columns.addAttribute(expression("RATE_SQL", "field['rate']", XSchema.FLOAT, true));
      columns.addAttribute(expression("RATE_CALC", "field['rate'] * 1", XSchema.DOUBLE, true));
      // Bug #83055: declared float expressions over a NUMERIC column
      columns.addAttribute(expression("RATE_CAST", "cast(field['discount'] as real)",
                                      XSchema.FLOAT, true));
      columns.addAttribute(expression("RATE_PLAIN", "field['discount']", XSchema.FLOAT, true));
      // a script column left at the String type, filtered in memory
      columns.addAttribute(expression("DISC_STR", "field['discount']", XSchema.STRING, false));
   }

   private static ColumnRef expression(String name, String exp, String type, boolean sql) {
      ExpressionRef ref = new ExpressionRef(null, name);
      ref.setExpression(exp);
      ColumnRef column = new ColumnRef(ref);
      column.setDataType(type);
      column.setSQL(sql);
      return column;
   }

   private static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }
}
