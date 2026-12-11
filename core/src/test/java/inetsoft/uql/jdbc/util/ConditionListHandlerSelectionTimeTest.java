/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.credential.CredentialService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.sql.Time;
import java.sql.Timestamp;
import java.util.*;
import java.util.regex.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82586: the selection of a time item (HH:mm:ss) must select every row of that second, also
 * when the condition is pushed to the database. The condition is {@code v >= second and
 * v < second + 1s}, so it doesn't depend on a driver or a column type keeping the milliseconds of
 * an upper bound (a SQL Server datetime would round .999 up to .997, a driver may drop the
 * milliseconds of a java.sql.Time). At 23:59:59 there is no upper bound.
 *
 * <p>Bug #82932: the same for a timestamp (TIME_INSTANT) item (yyyy-MM-dd HH:mm:ss), with
 * timestamp bounds; the next second always exists, so there is always an upper bound.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class,
                                  CredentialService.class,
                                  ConditionListHandlerSelectionTimeTest.Cfg.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionListHandlerSelectionTimeTest {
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

   private static final Time T1 = Time.valueOf("08:00:00");
   private static final Time T1_END = Time.valueOf("08:00:01");
   private static final Time T2 = Time.valueOf("13:45:30");
   private static final Time T2_END = Time.valueOf("13:45:31");

   private static final class Result {
      String text;
      List<Object> binds = new ArrayList<>();
   }

   private static JDBCDataSource dataSource(String name, String driver, String url,
                                            String product)
   {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug82586-" + name);
      ds.setDriver(driver);
      ds.setURL(url);
      ds.setRuntimeProductName(product);
      return ds;
   }

   private static JDBCDataSource mysql() {
      return dataSource("mysql", "com.mysql.cj.jdbc.Driver", "jdbc:mysql://localhost/x", "mysql");
   }

   private static JDBCDataSource sqlServer() {
      return dataSource("mssql", "com.microsoft.sqlserver.jdbc.SQLServerDriver",
                        "jdbc:sqlserver://localhost;databaseName=x", "sql server");
   }

   private static JDBCDataSource postgres() {
      return dataSource("pg", "org.postgresql.Driver", "jdbc:postgresql://localhost/x",
                        "postgresql");
   }

   private static ConditionList selection(Time... times) {
      ColumnRef ref = new ColumnRef(new AttributeRef("t", "v"));
      ref.setDataType(XSchema.TIME);
      List<Object> objs = new ArrayList<>(Arrays.asList((Object[]) times));
      return VSUtil.createSelectionConditionList(ref, objs);
   }

   private static Result generate(JDBCDataSource ds, ConditionList list) throws Exception {
      UniformSQL sql = new UniformSQL();
      sql.setDataSource(ds);
      sql.setParseSQL(true);

      synchronized(sql) {
         sql.setSQLString("select t.v from t");
         sql.wait();
      }

      VariableTable vars = new VariableTable();
      XFilterNode node = new ConditionListHandler().createXFilterNode(list, sql, vars);
      sql.setWhere(node);
      sql.clearSQLString();
      String text = sql.getSQLString().replaceAll("\\s+", " ").trim();
      text = text.substring(text.indexOf(" where ") + 7);

      Result result = new Result();
      Matcher m = Pattern.compile("\\$\\(([^)]+)\\)").matcher(text);

      while(m.find()) {
         result.binds.add(vars.get(m.group(1)));
      }

      result.text = text.replaceAll("\\$\\([^)]+\\)", "?");
      return result;
   }

   @Test
   void mysqlSecondIsHalfOpenRange() throws Exception {
      Result r = generate(mysql(), selection(T1));
      assertEquals("t.v >= ? and t.v < ?", r.text);
      assertEquals(List.of(T1, T1_END), r.binds);
   }

   @Test
   void postgresSecondIsHalfOpenRange() throws Exception {
      Result r = generate(postgres(), selection(T1));
      assertEquals("t.v >= ? and t.v < ?", r.text);
      assertEquals(List.of(T1, T1_END), r.binds);
   }

   @Test
   void sqlServerSecondIsHalfOpenRangeOfTimeCasts() throws Exception {
      Result r = generate(sqlServer(), selection(T1));
      assertEquals("t.v >= CAST(? AS TIME) and t.v < CAST(? AS TIME)", r.text);
      assertEquals(List.of(T1, T1_END), r.binds);
   }

   @Test
   void severalSecondsAreOredRanges() throws Exception {
      Result r = generate(mysql(), selection(T1, T2, T1));
      assertEquals("(t.v >= ? and t.v < ?) or (t.v >= ? and t.v < ?)", r.text);
      // the order of the or-ed ranges is not defined
      assertEquals(Set.of(T1, T1_END, T2, T2_END), new HashSet<>(r.binds));
      assertEquals(4, r.binds.size());
   }

   @Test
   void lastSecondOfTheDayHasNoUpperBound() throws Exception {
      Result r = generate(mysql(), selection(Time.valueOf("23:59:59")));
      assertEquals("t.v >= ?", r.text);
      assertEquals(List.of(Time.valueOf("23:59:59")), r.binds);
   }

   @Test
   void bindsHaveNoMilliseconds() throws Exception {
      // the selected value of an item has none, and a value with some is cut to the second
      Result r = generate(mysql(), selection(new Time(T1.getTime() + 500)));

      for(Object bind : r.binds) {
         assertEquals(0, ((Time) bind).getTime() % 1000);
      }
   }

   private static final Timestamp TS1 = Timestamp.valueOf("2026-01-01 08:00:00");
   private static final Timestamp TS1_END = Timestamp.valueOf("2026-01-01 08:00:01");
   private static final Timestamp TS2 = Timestamp.valueOf("2026-01-01 13:45:30");
   private static final Timestamp TS2_END = Timestamp.valueOf("2026-01-01 13:45:31");

   private static ConditionList timestampSelection(Timestamp... values) {
      ColumnRef ref = new ColumnRef(new AttributeRef("t", "v"));
      ref.setDataType(XSchema.TIME_INSTANT);
      List<Object> objs = new ArrayList<>(Arrays.asList((Object[]) values));
      return VSUtil.createSelectionConditionList(ref, objs);
   }

   @Test
   void mysqlTimestampSecondIsHalfOpenRange() throws Exception {
      Result r = generate(mysql(), timestampSelection(TS1));
      assertEquals("t.v >= ? and t.v < ?", r.text);
      assertEquals(List.of(TS1, TS1_END), r.binds);
   }

   @Test
   void postgresTimestampSecondIsHalfOpenRange() throws Exception {
      Result r = generate(postgres(), timestampSelection(TS1));
      assertEquals("t.v >= ? and t.v < ?", r.text);
      assertEquals(List.of(TS1, TS1_END), r.binds);
   }

   @Test
   void sqlServerTimestampSecondIsHalfOpenRange() throws Exception {
      Result r = generate(sqlServer(), timestampSelection(TS1));
      assertEquals("t.v >= ? and t.v < ?", r.text);
      assertEquals(List.of(TS1, TS1_END), r.binds);
   }

   @Test
   void severalTimestampSecondsAreOredRanges() throws Exception {
      Result r = generate(mysql(), timestampSelection(TS1, TS2, TS1));
      assertEquals("(t.v >= ? and t.v < ?) or (t.v >= ? and t.v < ?)", r.text);
      // the order of the or-ed ranges is not defined
      assertEquals(Set.of(TS1, TS1_END, TS2, TS2_END), new HashSet<>(r.binds));
      assertEquals(4, r.binds.size());
   }

   @Test
   void lastSecondOfTheDayTimestampHasUpperBound() throws Exception {
      Result r = generate(mysql(), timestampSelection(Timestamp.valueOf("2026-01-01 23:59:59")));
      assertEquals("t.v >= ? and t.v < ?", r.text);
      assertEquals(List.of(Timestamp.valueOf("2026-01-01 23:59:59"),
                           Timestamp.valueOf("2026-01-02 00:00:00")), r.binds);
   }

   @Test
   void timestampBindsHaveNoMilliseconds() throws Exception {
      Result r = generate(mysql(), timestampSelection(new Timestamp(TS1.getTime() + 500)));
      assertEquals(List.of(TS1, TS1_END), r.binds);
   }
}
