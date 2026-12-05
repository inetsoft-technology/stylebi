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
package inetsoft.uql.jdbc.util;

import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.*;
import inetsoft.util.credential.CredentialService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.sql.Types;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83055: DB2 types an expression built only on REAL columns (e.g. real_col * 1) as a
 * double holding the widened REAL values, so a Float condition value compared with it matches
 * only when bound as the widened double (0.1f -> 0.10000000149011612). Other databases keep the
 * Float (they compare it as a float4), as does any field the expression flag is not set on.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class,
                                  CredentialService.class,
                                  ConditionListHandlerDb2RealExpressionTest.Cfg.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionListHandlerDb2RealExpressionTest {
   @Configuration
   static class Cfg {
      @Bean
      XRepository repository() {
         return Mockito.mock(XRepository.class);
      }

      @Bean
      inetsoft.uql.service.DataSourceRegistry dataSourceRegistry() {
         return Mockito.mock(inetsoft.uql.service.DataSourceRegistry.class);
      }
   }

   /** Marks the field the way PreAssetQuery marks an expression built only on REAL columns. */
   private static final class RealMarking extends ConditionListHandler {
      private final boolean real;
      private final Integer sqlType;

      RealMarking(boolean real, Integer sqlType) {
         this.real = real;
         this.sqlType = sqlType;
      }

      @Override
      protected XFilterNode createCondNode(Condition cond, XExpression field, VariableTable vars) {
         field.setFloatAsReal(real);

         if(sqlType != null) {
            field.setSqlType(sqlType);
         }

         return super.createCondNode(cond, field, vars);
      }
   }

   private static JDBCDataSource dataSource(String driver, String url, String product) {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug83055-" + product);
      ds.setDriver(driver);
      ds.setURL(url);
      ds.setRuntimeProductName(product);
      return ds;
   }

   private static JDBCDataSource db2() {
      return dataSource("com.ibm.db2.jcc.DB2Driver", "jdbc:db2://localhost:50000/TESTDB", "db2");
   }

   private static JDBCDataSource postgres() {
      return dataSource("org.postgresql.Driver", "jdbc:postgresql://localhost:5432/t",
                        "postgresql");
   }

   /** The values bound to the condition, in order. */
   private static List<Object> bound(JDBCDataSource ds, ConditionListHandler handler, int op,
                                     Object... values) throws Exception
   {
      UniformSQL sql = new UniformSQL();
      sql.setDataSource(ds);
      sql.setParseSQL(true);

      synchronized(sql) {
         sql.setSQLString("select t.v from t");
         sql.wait();
      }

      Condition cond = new Condition("float");
      cond.setOperation(op);

      for(Object value : values) {
         cond.addValue(value);
      }

      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new AttributeRef("t", "v"), cond, 0));
      VariableTable vars = new VariableTable();
      sql.setWhere(handler.createXFilterNode(list, sql, vars));
      sql.clearSQLString();
      String text = sql.getSQLString();
      List<Object> binds = new ArrayList<>();
      java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\$\\(([^)]+)\\)").matcher(text);

      while(m.find()) {
         binds.add(vars.get(m.group(1)));
      }

      return binds;
   }

   @ParameterizedTest
   @ValueSource(ints = { XCondition.EQUAL_TO, XCondition.LESS_THAN, XCondition.GREATER_THAN })
   void db2BindsAFloatAsTheWidenedDouble(int op) throws Exception {
      List<Object> binds = bound(db2(), new RealMarking(true, null), op, 0.1f);
      assertEquals(List.of((double) 0.1f), binds);
      assertInstanceOf(Double.class, binds.get(0));
   }

   @Test
   void db2BindsEveryFloatOfABetween() throws Exception {
      assertEquals(List.of((double) 0.1f, (double) 0.15f),
                   bound(db2(), new RealMarking(true, null), XCondition.BETWEEN, 0.1f, 0.15f));
   }

   @Test
   void db2WidensTheFloatsOfAMultiValueOneOf() throws Exception {
      Object[] arr = bound(db2(), new RealMarking(true, null), XCondition.ONE_OF,
                           (Object) new Float[] { 0.1f, 0.15f }).stream().findFirst().map(
         o -> o instanceof Object[] a ? a : new Object[] { o }).orElseThrow();
      assertArrayEquals(new Object[] { (double) 0.1f, (double) 0.15f }, arr);
   }

   // a Double, or an exact value, is not changed
   @Test
   void db2KeepsOtherValues() throws Exception {
      assertEquals(List.of(0.1d), bound(db2(), new RealMarking(true, null), XCondition.EQUAL_TO,
                                        0.1d));
   }

   // the other databases compare a Float with an expression on REAL columns as a float4
   @Test
   void otherDatabasesKeepTheFloat() throws Exception {
      assertEquals(List.of(0.1f),
                   bound(postgres(), new RealMarking(true, null), XCondition.EQUAL_TO, 0.1f));
   }

   // an expression that is not built only on REAL columns (e.g. DB2 types a CAST ... AS REAL
   // or a column mix itself) keeps the Float, as does a field with a known sql type
   @Test
   void db2KeepsTheFloatWithoutTheRealMarking() throws Exception {
      assertEquals(List.of(0.1f),
                   bound(db2(), new RealMarking(false, null), XCondition.EQUAL_TO, 0.1f));
      assertEquals(List.of(0.1f),
                   bound(db2(), new RealMarking(true, Types.REAL), XCondition.EQUAL_TO, 0.1f));
   }
}
