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
import inetsoft.report.composition.event.AssetEventUtil;
import inetsoft.report.TableLens;
import inetsoft.report.XSessionManager;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.*;
import inetsoft.uql.jdbc.*;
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
import org.w3c.dom.Document;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.sql.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82379: worksheets saved before Bug #71789 (2025-07) store the old default
 * sqlType="12" (VARCHAR) on every ColumnRef, including the ref of an SQL expression column.
 * PreConditionListHandler copied that sqlType onto the condition field, and
 * ConditionListHandler.fixConditionValue (reached only by = and its negation) turned a numeric
 * value into a String, which PostgreSQL rejects ("integer = character varying") and MySQL
 * compares as a double. An expression has no database column behind it, so its condition
 * value must be bound with its typed Java value, like a worksheet built today. A real VARCHAR
 * physical column keeps its string coercion.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PreConditionExpressionColumnSqlTypeTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PreConditionExpressionColumnSqlTypeTest {
   private static final String DB = "memory:bug82379";
   /** The SQL text of each query sent to the database, before VarSQL. */
   private static final List<String> SENT = Collections.synchronizedList(new ArrayList<>());
   /** The condition values bound into the SQL ($(dataselcond*) entries of the variables). */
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

      // records the bound condition values, then runs the SQL on Derby with the real JDBCHandler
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

               if(vars != null) {
                  for(Enumeration<String> keys = vars.keys(); keys.hasMoreElements(); ) {
                     String key = keys.nextElement();

                     if(key.startsWith("dataselcond")) {
                        BOUND.add(vars.get(key));
                     }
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
            stmt.executeUpdate("drop table cats");
         }
         catch(SQLException ignore) {
            // first run in this JVM
         }

         stmt.executeUpdate("create table cats (id bigint, code varchar(40))");
         stmt.executeUpdate("insert into cats values (1, '1')");
         stmt.executeUpdate("insert into cats values (2, '2')");
         stmt.executeUpdate("insert into cats values (3, '3')");
         stmt.executeUpdate("insert into cats values (null, null)");
      }
   }

   @BeforeEach
   void setUp() {
      AssetDataCache.getCache().clearCache();
      SENT.clear();
      BOUND.clear();
   }

   @AfterEach
   void tearDown() {
      AssetDataCache.getCache().clearCache();
   }

   @Test
   void legacyConditionRefCarriesVarcharSqlType() throws Exception {
      ColumnRef ref = legacyRef(sqlTable(new Worksheet()), "TWICE");
      assertTrue(ref.isSqlTypeSet(), "legacy XML must load with its sqlType set");
      assertEquals(Types.VARCHAR, ref.getSqlType());
      assertTrue(ref.isExpression());
   }

   @Test
   void equalToOnLegacyExpressionColumnBindsInteger() throws Exception {
      assertEquals(List.of(2), ids("TWICE", 4, false), "sql " + lastSql());
      assertBound(Integer.class, 4);
   }

   @Test
   void notEqualToOnLegacyExpressionColumnBindsInteger() throws Exception {
      assertEquals(List.of(1, 3), ids("TWICE", 4, true), "sql " + lastSql());
      assertBound(Integer.class, 4);
   }

   @Test
   void equalToOnLegacyExpressionColumnKeepsLongAboveDoublePrecision() throws Exception {
      // 2^53 + 3, not representable as a double: a String bind makes MySQL compare doubles
      long value = 9007199254740995L;
      assertEquals(List.of(), ids("TWICE", value, false), "sql " + lastSql());
      assertBound(Long.class, value);
   }

   @Test
   void greaterThanOnLegacyExpressionColumnBindsInteger() throws Exception {
      assertEquals(List.of(3), ids("TWICE", 4, false, XCondition.GREATER_THAN), "sql " + lastSql());
      assertBound(Integer.class, 4);
   }

   /** Control: a real VARCHAR physical column still has its value coerced to a String. */
   @Test
   void equalToOnVarcharPhysicalColumnStillBindsString() throws Exception {
      assertEquals(List.of(2), ids("code", 2, false), "sql " + lastSql());
      assertBound(String.class, "2");
   }

   /**
    * Bug #83026: a viewsheet selection is set on the runtime mirror over the bound table, where
    * the expression column is a plain attribute of the source table; the value must still be
    * bound with its type.
    */
   @Test
   void equalToOnMirroredExpressionColumnBindsInteger() throws Exception {
      assertEquals(List.of(2), ids("TWICE", 4, false, XCondition.EQUAL_TO, true),
                   "sql " + lastSql());
      assertBound(Integer.class, 4);
   }

   @Test
   void equalToOnMirroredExpressionColumnKeepsLongAboveDoublePrecision() throws Exception {
      long value = 9007199254740995L;
      assertEquals(List.of(), ids("TWICE", value, false, XCondition.EQUAL_TO, true),
                   "sql " + lastSql());
      assertBound(Long.class, value);
   }

   /** Control: a VARCHAR physical column seen through a mirror still binds a String. */
   @Test
   void equalToOnMirroredVarcharColumnStillBindsString() throws Exception {
      assertEquals(List.of(2), ids("code", 2, false, XCondition.EQUAL_TO, true),
                   "sql " + lastSql());
      assertBound(String.class, "2");
   }

   /**
    * Bug #82976 (regression): a real VARCHAR database column whose worksheet type was changed to
    * Double keeps the string bind, PostgreSQL rejects "varchar = double precision".
    */
   @Test
   void doubleConditionOnRealVarcharColumnBindsString() throws Exception {
      ids("code", 3.0, false, XCondition.EQUAL_TO, XSchema.DOUBLE, Types.VARCHAR);
      assertBound(String.class, "3");
      ids("code", 3.0, true, XCondition.EQUAL_TO, XSchema.DOUBLE, Types.VARCHAR);
      assertBound(String.class, "3");
   }

   /**
    * Bug #82976: the aggregate output column of a mirror of a grouped table is not a database
    * column; it is the one whose floating point condition value is bound as a number (the
    * VARCHAR sql type it defaults to must not be applied to the value). The group column is not.
    */
   @Test
   void mirroredAggregateOutputColumnIsTraced() throws Exception {
      Method method = PreAssetQuery.class.getDeclaredMethod("isMirroredAggregate", ColumnRef.class);
      method.setAccessible(true);
      ColumnRef[] ref = new ColumnRef[1];
      PreAssetQuery query = aggregateMirrorQuery(ref, "id");
      assertEquals(Boolean.TRUE, method.invoke(query, ref[0]));
      query = aggregateMirrorQuery(ref, "code");
      assertEquals(Boolean.FALSE, method.invoke(query, ref[0]));
   }

   /**
    * Bug #82976: an aggregate output whose base column is an INTEGER database column (Sum of it
    * can exceed the int range, Average is fractional) must be traced as an aggregate output
    * whatever its formula, so that its INTEGER sql type is not applied to the condition value
    * (the equality would be rewritten to "col <> col" and match nothing).
    */
   @Test
   void aggregateOutputOfIntegerColumnIsTracedForEveryFormula() throws Exception {
      Method method = PreAssetQuery.class.getDeclaredMethod("isMirroredAggregate", ColumnRef.class);
      method.setAccessible(true);
      AggregateFormula[] formulas = {
         AggregateFormula.SUM, AggregateFormula.AVG, AggregateFormula.MIN, AggregateFormula.MAX,
         AggregateFormula.COUNT_ALL, AggregateFormula.COUNT_DISTINCT,
         AggregateFormula.VARIANCE, AggregateFormula.STANDARD_DEVIATION,
         AggregateFormula.MEDIAN
      };

      for(AggregateFormula formula : formulas) {
         ColumnRef[] ref = new ColumnRef[1];
         PreAssetQuery query = aggregateMirrorQuery(ref, "id", formula, Types.INTEGER);
         assertEquals(Boolean.TRUE, method.invoke(query, ref[0]), formula.getFormulaName());
         query = aggregateMirrorQuery(ref, "code", formula, Types.INTEGER);
         assertEquals(Boolean.FALSE, method.invoke(query, ref[0]), formula.getFormulaName());
      }
   }

   @Test
   void floatConditionOnVarcharSqlTypeBindsString() throws Exception {
      ids("id", 208.5f, false, XCondition.EQUAL_TO, XSchema.FLOAT, Types.VARCHAR);
      assertBound(String.class, "208.5");
   }

   @Test
   void stringConditionOnVarcharSqlTypeStillBindsString() throws Exception {
      ids("code", 2, false, XCondition.EQUAL_TO, XSchema.STRING, Types.VARCHAR);
      assertBound(String.class, "2");
   }

   @Test
   void integerConditionOnIntegerSqlTypeStillBindsInteger() throws Exception {
      ids("id", 2, false, XCondition.EQUAL_TO, XSchema.INTEGER, Types.INTEGER);
      assertBound(Integer.class, 2);
   }

   /**
    * Bug #83087: a selection on a mirror over a join / concatenation table, whose column is an
    * SQL expression of a sub-table, must bind the value with its type as well.
    */
   @Test
   void equalToOnMirrorOfJoinExpressionColumnBindsInteger() throws Exception {
      assertEquals(List.of(2), composite("mirrorOfJoin", "TWICE", 4, XSchema.INTEGER),
                   "sql " + lastSql());
      assertBound(Integer.class, 4);
   }

   @Test
   void equalToOnJoinExpressionColumnBindsInteger() throws Exception {
      assertEquals(List.of(2), composite("join", "TWICE", 4, XSchema.INTEGER), "sql " + lastSql());
      assertBound(Integer.class, 4);
   }

   @Test
   void equalToOnMirrorOfJoinExpressionColumnBindsLong() throws Exception {
      assertEquals(List.of(2), composite("mirrorOfJoin", "TWICE", 4L, XSchema.LONG),
                   "sql " + lastSql());
      assertBound(Long.class, 4L);
   }

   @Test
   void equalToOnMirrorOfJoinOfMirrorExpressionColumnBindsInteger() throws Exception {
      assertEquals(List.of(2), composite("mirrorOfJoinOfMirror", "TWICE", 4, XSchema.INTEGER),
                   "sql " + lastSql());
      assertBound(Integer.class, 4);
   }

   @Test
   void equalToOnMirrorOfMirrorOfJoinExpressionColumnBindsInteger() throws Exception {
      assertEquals(List.of(2), composite("mirrorOfMirrorOfJoin", "TWICE", 4, XSchema.INTEGER),
                   "sql " + lastSql());
      assertBound(Integer.class, 4);
   }

   @Test
   void equalToOnMirrorOfJoinAliasedExpressionColumnBindsInteger() throws Exception {
      assertEquals(List.of(2), composite("mirrorOfJoinAliased", "TW", 4, XSchema.INTEGER),
                   "sql " + lastSql());
      assertBound(Integer.class, 4);
   }

   /** Control: a VARCHAR physical column seen through a join still binds a String. */
   @Test
   void equalToOnJoinedVarcharColumnStillBindsString() throws Exception {
      assertEquals(List.of(2), composite("mirrorOfJoin", "code", 2, XSchema.INTEGER),
                   "sql " + lastSql());
      assertBound(String.class, "2");
   }

   /**
    * A concatenation is not merged into the SQL by every database (not by Derby), so check the
    * resolution of the column to the expression of the sub-table directly.
    */
   @Test
   void expressionColumnIsTracedThroughConcatenationAndJoin() throws Exception {
      assertNotNull(traced("concat", "TWICE"));
      assertNotNull(traced("mirrorOfConcat", "TWICE"));
      assertNotNull(traced("mirrorOfJoin", "TWICE"));
      assertNotNull(traced("mirrorOfConcatOfJoin", "TWICE"));
   }

   @Test
   void physicalColumnIsNotTracedAsExpression() throws Exception {
      assertNull(traced("concat", "code"));
      assertNull(traced("mirrorOfConcat", "code"));
      assertNull(traced("mirrorOfJoin", "code"));
      assertNull(traced("mirrorOfJoin", "id"));
   }

   /** The tables between the condition table and the table that holds the expression. */
   private static class Shape {
      Worksheet ws = new Worksheet();
      TableAssembly target;
      String name;
   }

   private Shape shape(String kind) throws Exception {
      Shape shape = new Shape();
      Worksheet ws = shape.ws;
      SQLBoundTableAssembly t1 = sqlTable(ws, "T1", Types.BIGINT);

      if(kind.endsWith("Aliased")) {
         ((ColumnRef) t1.getColumnSelection(false).getAttribute("TWICE")).setAlias("TW");
         ((ColumnRef) t1.getColumnSelection(true).getAttribute("TWICE")).setAlias("TW");
      }

      t1.setSQLMergeable(true);
      TableAssembly top;

      if(kind.contains("oncat")) {
         SQLBoundTableAssembly t2 = sqlTable(ws, "T2", Types.BIGINT);
         t2.setSQLMergeable(true);
         TableAssemblyOperator operator = new TableAssemblyOperator();
         TableAssemblyOperator.Operator op = new TableAssemblyOperator.Operator();
         op.setOperation(TableAssemblyOperator.UNION);
         op.setLeftTable("T1");
         op.setRightTable("T2");
         operator.addOperator(op);
         top = new ConcatenatedTableAssembly(ws, "C", new TableAssembly[] { t1, t2 },
                                             new TableAssemblyOperator[] { operator });
      }
      else {
         TableAssembly left = t1;

         if(kind.contains("OfMirror")) {
            left = new MirrorTableAssembly(ws, "ML", t1);
            ws.addAssembly(left);
            initColumns(ws, left);
         }

         SQLBoundTableAssembly r = sqlTableId2(ws);
         r.setSQLMergeable(true);
         TableAssemblyOperator operator = new TableAssemblyOperator();
         TableAssemblyOperator.Operator op = new TableAssemblyOperator.Operator();
         op.setOperation(TableAssemblyOperator.INNER_JOIN);
         op.setLeftTable(left.getName());
         op.setRightTable("R");
         op.setLeftAttribute(left.getColumnSelection(false).getAttribute("id"));
         op.setRightAttribute(r.getColumnSelection(false).getAttribute("id2"));
         operator.addOperator(op);
         top = new RelationalJoinTableAssembly(ws, "J", new TableAssembly[] { left, r },
                                               new TableAssemblyOperator[] { operator });
      }

      ws.addAssembly(top);
      initColumns(ws, top);

      if(kind.startsWith("mirrorOfConcatOfJoin")) {
         // a concatenation of the join with itself
         TableAssemblyOperator operator = new TableAssemblyOperator();
         TableAssemblyOperator.Operator op = new TableAssemblyOperator.Operator();
         op.setOperation(TableAssemblyOperator.UNION);
         op.setLeftTable("J");
         op.setRightTable("J");
         operator.addOperator(op);
         top = new ConcatenatedTableAssembly(ws, "CJ", new TableAssembly[] { top, top },
                                             new TableAssemblyOperator[] { operator });
         ws.addAssembly(top);
         initColumns(ws, top);
      }

      shape.target = top;
      shape.name = top.getName();

      if(kind.startsWith("mirror")) {
         MirrorTableAssembly m = new MirrorTableAssembly(ws, "V_MJ_T", top);
         ws.addAssembly(m);
         initColumns(ws, m);
         shape.target = m;
         shape.name = "V_MJ_T";

         if(kind.startsWith("mirrorOfMirror")) {
            MirrorTableAssembly m2 = new MirrorTableAssembly(ws, "V_M2", m);
            ws.addAssembly(m2);
            initColumns(ws, m2);
            shape.target = m2;
            shape.name = "V_M2";
         }
      }

      return shape;
   }

   private static void initColumns(Worksheet ws, TableAssembly table) throws Exception {
      table.update();
      AssetQuerySandbox init = new AssetQuerySandbox(ws);
      AssetEventUtil.initColumnSelection(init, table);
      init.dispose();
      table.setSQLMergeable(true);
   }

   /** The column of the table with the name or alias, as the viewsheet condition carries it. */
   private static ColumnRef shapeColumn(TableAssembly table, String column) {
      ColumnSelection cols = table.getColumnSelection(false);
      ColumnRef ref = null;

      for(int i = 0; i < cols.getAttributeCount(); i++) {
         ColumnRef c = (ColumnRef) cols.getAttribute(i);

         if(column.equals(c.getAttribute()) || column.equals(c.getAlias())) {
            ref = c;
         }
      }

      assertNotNull(ref, "column " + column + " in " + table.getName());
      return ref;
   }

   /** Runs "column = value" on the shape, the column ref carrying sqlType 12. */
   private List<Object> composite(String kind, String column, Object value, String condType)
      throws Exception
   {
      AssetDataCache.getCache().clearCache();
      SENT.clear();
      BOUND.clear();
      Shape shape = shape(kind);
      ColumnRef ref = shapeColumn(shape.target, column);
      StringWriter out = new StringWriter();

      try(PrintWriter writer = new PrintWriter(out)) {
         ref.writeXML(writer);
      }

      String xml = out.toString().replaceAll("sqlType=\"-?\\d+\"", "sqlType=\"12\"");
      ref = (ColumnRef) AbstractDataRef.createDataRef(
         Tool.parseXML(new StringReader(xml)).getDocumentElement());
      AssetCondition cond = new AssetCondition();
      cond.setOperation(XCondition.EQUAL_TO);
      cond.setType(condType);
      cond.addValue(value);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(ref, cond, 0));
      shape.target.setPreConditionList(list);
      AssetDataCache.getCache().clearCache();
      SENT.clear();
      BOUND.clear();

      AssetQuerySandbox box = new AssetQuerySandbox(shape.ws);
      TableLens lens = box.getTableLens(shape.name, AbstractSheet.SHEET_RUNTIME_MODE);
      assertNotNull(lens);
      lens.moreRows(Integer.MAX_VALUE);
      List<Object> ids = new ArrayList<>();
      int idCol = -1;

      for(int c = 0; c < lens.getColCount(); c++) {
         String header = String.valueOf(lens.getObject(0, c));

         if(header.equals("id") || header.endsWith(".id")) {
            idCol = c;
            break;
         }
      }

      assertTrue(idCol >= 0, "query failed, no id column; sql " + lastSql());

      for(int r = lens.getHeaderRowCount(); lens.moreRows(r); r++) {
         ids.add(((Number) lens.getObject(r, idCol)).intValue());
      }

      return ids;
   }

   /** The expression column the condition column of the shape resolves to, or null. */
   private Object traced(String kind, String column) throws Exception {
      Shape shape = shape(kind);
      ColumnRef ref = shapeColumn(shape.target, column);
      AssetQuerySandbox box = new AssetQuerySandbox(shape.ws);
      AssetQuery query = AssetQuery.createAssetQuery(
         shape.target, AbstractSheet.SHEET_RUNTIME_MODE, box, false, 0L, true, false);
      Method method = PreAssetQuery.class.getDeclaredMethod("getMirroredExpression", ColumnRef.class);
      method.setAccessible(true);
      return method.invoke(query, ref);
   }

   /** A bound table with the single column id2, to join to the others. */
   private static SQLBoundTableAssembly sqlTableId2(Worksheet ws) throws Exception {
      SQLBoundTableAssembly table = sqlTable(ws, "R", Types.BIGINT);
      ColumnSelection columns = new ColumnSelection();
      AttributeRef id2 = new AttributeRef("id2");
      id2.setSqlType(Types.BIGINT);
      ColumnRef ref = new ColumnRef(id2);
      ref.setDataType(XSchema.LONG);
      columns.addAttribute(ref);
      String text = "select cats.id as id2 from cats";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class, long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      usql.setDataSource((JDBCDataSource) info.getQuery().getDataSource());
      info.getQuery().setSQLDefinition(usql);
      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      return table;
   }

   /** A mirror of a table grouped by code summing id, and the query of the mirror. */
   private PreAssetQuery aggregateMirrorQuery(ColumnRef[] ref, String column) throws Exception {
      return aggregateMirrorQuery(ref, column, AggregateFormula.SUM, Types.BIGINT);
   }

   private PreAssetQuery aggregateMirrorQuery(ColumnRef[] ref, String column,
                                              AggregateFormula formula, int idSqlType)
      throws Exception
   {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly base = sqlTable(ws, "T1", idSqlType);
      base.setSQLMergeable(true);
      ColumnSelection cols = new ColumnSelection();
      cols.addAttribute(base.getColumnSelection(false).getAttribute("id"));
      cols.addAttribute(base.getColumnSelection(false).getAttribute("code"));
      AggregateInfo ainfo = new AggregateInfo();
      ainfo.addGroup(new GroupRef(cols.getAttribute("code")));
      ainfo.addAggregate(new AggregateRef(cols.getAttribute("id"), formula));
      base.setAggregateInfo(ainfo);
      base.setAggregate(true);
      base.setColumnSelection(cols, false);
      MirrorTableAssembly mirror = new MirrorTableAssembly(ws, "M", base);
      ws.addAssembly(mirror);
      initColumns(ws, mirror);
      ref[0] = shapeColumn(mirror, column);
      AssetQuerySandbox box = new AssetQuerySandbox(ws);
      return (PreAssetQuery) AssetQuery.createAssetQuery(
         mirror, AbstractSheet.SHEET_RUNTIME_MODE, box, false, 0L, true, false);
   }

   private static void assertBound(Class<?> type, Object value) {
      assertEquals(1, BOUND.size(), "one bound condition value expected: " + BOUND +
                   "; sql " + lastSql());
      Object bound = BOUND.get(0);
      assertNotNull(bound, "bound value; sql " + lastSql());
      assertEquals(type, bound.getClass(), "bound value " + bound + "; sql " + lastSql());
      assertEquals(value, bound);
   }

   private static String lastSql() {
      return SENT.isEmpty() ? "-" : SENT.get(SENT.size() - 1);
   }

   private List<Object> ids(String column, Object value, boolean negated) throws Exception {
      return ids(column, value, negated, XCondition.EQUAL_TO);
   }

   /**
    * Runs "column op value" as a pre-condition of a SQL-bound table. The condition's column
    * ref is loaded from XML carrying sqlType="12", as a worksheet saved before Bug #71789 has.
    */
   private List<Object> ids(String column, Object value, boolean negated, int op)
      throws Exception
   {
      return ids(column, value, negated, op, false);
   }

   /** @param mirror true to set the condition on a mirror table over the SQL-bound table. */
   private List<Object> ids(String column, Object value, boolean negated, int op, boolean mirror)
      throws Exception
   {
      return ids(column, value, negated, op, mirror, XSchema.INTEGER, -1);
   }

   private List<Object> ids(String column, Object value, boolean negated, int op,
                            String condType, int sqlType)
      throws Exception
   {
      return ids(column, value, negated, op, false, condType, sqlType);
   }

   private List<Object> ids(String column, Object value, boolean negated, int op,
                            boolean mirror, String condType, int sqlType)
      throws Exception
   {
      AssetDataCache.getCache().clearCache();
      SENT.clear();
      BOUND.clear();
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly base = sqlTable(ws, sqlType == -1 ? Types.BIGINT : sqlType);
      TableAssembly table = base;
      String name = "T1";

      if(mirror) {
         table = new MirrorTableAssembly(ws, "M", base);
         ws.addAssembly(table);
         name = "M";
      }

      AssetCondition cond = new AssetCondition();
      cond.setOperation(op);
      cond.setType(condType);
      cond.setNegated(negated);
      cond.addValue(value);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(legacyRef(table, column, sqlType), cond, 0));
      table.setPreConditionList(list);

      AssetQuerySandbox box = new AssetQuerySandbox(ws);
      TableLens lens = box.getTableLens(name, AbstractSheet.SHEET_RUNTIME_MODE);
      assertNotNull(lens);
      assertTrue(lastSql().contains("where"), "the condition must be merged into the SQL: " +
                 lastSql());

      List<Object> ids = new ArrayList<>();
      lens.moreRows(Integer.MAX_VALUE);
      assertTrue(lens.getColCount() >= 2, "query failed, placeholder lens returned");

      for(int r = lens.getHeaderRowCount(); lens.moreRows(r); r++) {
         ids.add(lens.getObject(r, 0));
      }

      ids.sort(Comparator.nullsFirst(Comparator.comparing(o -> ((Number) o).intValue())));
      return ids.stream().map(o -> o == null ? null : (Object) ((Number) o).intValue()).toList();
   }

   /**
    * The table's column re-read from XML whose sqlType attribute is "12", the value every
    * ColumnRef was written with before Bug #71789 changed the default from VARCHAR to unset.
    */
   private static ColumnRef legacyRef(TableAssembly table, String column) throws Exception {
      return legacyRef(table, column, -1);
   }

   private static ColumnRef legacyRef(TableAssembly table, String column, int sqlType)
      throws Exception
   {
      ColumnRef ref = (ColumnRef) table.getColumnSelection(false).getAttribute(column);
      StringWriter out = new StringWriter();

      try(PrintWriter writer = new PrintWriter(out)) {
         ref.writeXML(writer);
      }

      String xml = out.toString();
      assertTrue(xml.contains("sqlType=\""), "ColumnRef XML must carry a sqlType: " + xml);
      xml = sqlType == -1 ? xml.replaceFirst("sqlType=\"-?\\d+\"", "sqlType=\"12\"") :
         xml.replaceAll("sqlType=\"-?\\d+\"", "sqlType=\"" + sqlType + "\"");
      Document doc = Tool.parseXML(new StringReader(xml));
      return (ColumnRef) AbstractDataRef.createDataRef(doc.getDocumentElement());
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws) throws Exception {
      return sqlTable(ws, Types.BIGINT);
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws, int idSqlType) throws Exception {
      return sqlTable(ws, "T1", idSqlType);
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws, String name, int idSqlType)
      throws Exception
   {
      String text = "select cats.id, cats.code from cats";
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class, long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);

      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug82379");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      usql.setDataSource(ds);

      JDBCQuery query = new JDBCQuery();
      query.setName(name);
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(usql);

      SQLBoundTableAssembly table = new SQLBoundTableAssembly(ws, name);
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));

      ColumnSelection columns = new ColumnSelection();

      AttributeRef id = new AttributeRef("id");
      id.setSqlType(idSqlType);
      ColumnRef idRef = new ColumnRef(id);
      idRef.setDataType(XSchema.LONG);
      columns.addAttribute(idRef);

      // a varchar column whose worksheet data type the user set to integer
      AttributeRef code = new AttributeRef("code");
      code.setSqlType(Types.VARCHAR);
      ColumnRef codeRef = new ColumnRef(code);
      codeRef.setDataType(XSchema.INTEGER);
      columns.addAttribute(codeRef);

      // an SQL expression column, built the way ExpressionDialogService builds it
      ExpressionRef exp = new ExpressionRef(null, "TWICE");
      exp.setName("TWICE");
      exp.setExpression("field['id'] * 2");
      ColumnRef twice = new ColumnRef(exp);
      twice.setSQL(true);
      twice.setDataType(XSchema.INTEGER);
      columns.addAttribute(twice);

      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
      return table;
   }

   private static DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }
}
