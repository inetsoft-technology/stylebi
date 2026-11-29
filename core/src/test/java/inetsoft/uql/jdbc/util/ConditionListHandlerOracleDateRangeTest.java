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

import java.sql.Date;
import java.sql.Timestamp;
import java.util.*;
import java.util.regex.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82476: a date typed condition compares by day in memory (DateComparer), but an Oracle DATE
 * holds a time of day, so the pushed exact comparison with the bound midnight value disagrees
 * for '=', 'one of', '<=', '>', 'between' and their negations. On Oracle those are pushed as day
 * ranges. Timestamp values, a Date with a time of day and the other dialects are unchanged.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class,
                                  CredentialService.class,
                                  ConditionListHandlerOracleDateRangeTest.Cfg.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionListHandlerOracleDateRangeTest {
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

   private static final Date D1 = Date.valueOf("2020-02-29");
   private static final Date D2 = Date.valueOf("2020-03-01");

   /** A generated where clause with placeholders replaced by "?" and the bound values. */
   private static final class Result {
      String text;
      List<Object> binds = new ArrayList<>();
   }

   private static JDBCDataSource oracle() {
      return dataSource("oracle", "oracle.jdbc.OracleDriver",
                        "jdbc:oracle:thin:@localhost:1521:x", "oracle");
   }

   private static JDBCDataSource dataSource(String name, String driver, String url,
                                            String product)
   {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug82476-" + name);
      ds.setDriver(driver);
      ds.setURL(url);
      ds.setRuntimeProductName(product);
      return ds;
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

   private static Condition condition(String type, int op, boolean negated, boolean equal,
                                      Object... values)
   {
      Condition cond = new Condition(type);
      cond.setOperation(op);
      cond.setNegated(negated);
      cond.setEqual(equal);

      for(Object value : values) {
         cond.addValue(value);
      }

      return cond;
   }

   private static ConditionList list(Condition cond) {
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new AttributeRef("t", "v"), cond, 0));
      return list;
   }

   private static ConditionList list(String type, int op, boolean negated, boolean equal,
                                     Object... values)
   {
      return list(condition(type, op, negated, equal, values));
   }

   private static Result oracleDate(int op, boolean negated, boolean equal, Object... values)
      throws Exception
   {
      return generate(oracle(), list(XSchema.DATE, op, negated, equal, values));
   }

   private static Date plus(Date d, int days) {
      return Date.valueOf(d.toLocalDate().plusDays(days));
   }

   @Test
   void equalToIsADayRange() throws Exception {
      Result r = oracleDate(XCondition.EQUAL_TO, false, false, D1);
      assertEquals("t.v >= ? and t.v < ?", r.text);
      assertEquals(List.of(D1, D2), r.binds);
   }

   @Test
   void negatedEqualToIsNotDayRange() throws Exception {
      Result r = oracleDate(XCondition.EQUAL_TO, true, false, D1);
      assertEquals("not (t.v >= ? and t.v < ?)", r.text);
      assertEquals(List.of(D1, D2), r.binds);
   }

   @Test
   void lessThanOrEqualUsesNextDay() throws Exception {
      Result r = oracleDate(XCondition.LESS_THAN, false, true, D1);
      assertEquals("t.v < ?", r.text);
      assertEquals(List.of(D2), r.binds);

      r = oracleDate(XCondition.LESS_THAN, true, true, D1);
      assertEquals("not t.v < ?", r.text);
      assertEquals(List.of(D2), r.binds);
   }

   @Test
   void greaterThanUsesNextDay() throws Exception {
      Result r = oracleDate(XCondition.GREATER_THAN, false, false, D1);
      assertEquals("t.v >= ?", r.text);
      assertEquals(List.of(D2), r.binds);

      r = oracleDate(XCondition.GREATER_THAN, true, false, D1);
      assertEquals("not t.v >= ?", r.text);
      assertEquals(List.of(D2), r.binds);
   }

   @Test
   void lessThanAndGreaterOrEqualAreUnchanged() throws Exception {
      Result r = oracleDate(XCondition.LESS_THAN, false, false, D1);
      assertEquals("t.v < ?", r.text);
      assertEquals(List.of(D1), r.binds);

      r = oracleDate(XCondition.GREATER_THAN, false, true, D1);
      assertEquals("t.v >= ?", r.text);
      assertEquals(List.of(D1), r.binds);
   }

   @Test
   void betweenIsADayRange() throws Exception {
      Result r = oracleDate(XCondition.BETWEEN, false, false, D1, D2);
      assertEquals("t.v >= ? and t.v < ?", r.text);
      assertEquals(List.of(D1, plus(D2, 1)), r.binds);

      r = oracleDate(XCondition.BETWEEN, true, false, D1, D2);
      assertEquals("not (t.v >= ? and t.v < ?)", r.text);
      assertEquals(List.of(D1, plus(D2, 1)), r.binds);
   }

   @Test
   void oneOfMergesAdjacentDaysSortsAndDeduplicates() throws Exception {
      Date d5 = Date.valueOf("2020-03-05");
      // unsorted, duplicated; 02-29 and 03-01 are adjacent, 03-05 stands alone
      Result r = oracleDate(XCondition.ONE_OF, false, false, d5, D2, D1, D2, d5);
      assertEquals("(t.v >= ? and t.v < ?) or (t.v >= ? and t.v < ?)", r.text);
      assertEquals(List.of(D1, plus(D2, 1), d5, plus(d5, 1)), r.binds);

      r = oracleDate(XCondition.ONE_OF, true, false, d5, D1);
      assertEquals("not ((t.v >= ? and t.v < ?) or (t.v >= ? and t.v < ?))", r.text);
      assertEquals(List.of(D1, plus(D1, 1), d5, plus(d5, 1)), r.binds);
   }

   @Test
   void oneOfOfAdjacentDaysIsOneRangeAndAnArrayValueIsFlattened() throws Exception {
      Result r = oracleDate(XCondition.ONE_OF, false, false, new Object[] { D2, D1 });
      assertEquals("t.v >= ? and t.v < ?", r.text);
      assertEquals(List.of(D1, plus(D2, 1)), r.binds);

      r = oracleDate(XCondition.ONE_OF, false, false, D1);
      assertEquals("t.v >= ? and t.v < ?", r.text);
      assertEquals(List.of(D1, D2), r.binds);
   }

   @Test
   void dayArithmeticIsCalendarBasedAcrossDstChanges() throws Exception {
      TimeZone old = TimeZone.getDefault();

      try {
         TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
         // 2020-03-08 has 23 hours, 2020-11-01 has 25 hours
         Date spring = Date.valueOf("2020-03-08");
         Date fall = Date.valueOf("2020-11-01");

         Result r = oracleDate(XCondition.EQUAL_TO, false, false, spring);
         assertEquals(List.of(spring, Date.valueOf("2020-03-09")), r.binds);

         r = oracleDate(XCondition.ONE_OF, false, false, fall, spring);
         assertEquals("(t.v >= ? and t.v < ?) or (t.v >= ? and t.v < ?)", r.text);
         assertEquals(List.of(spring, Date.valueOf("2020-03-09"), fall, Date.valueOf("2020-11-02")),
                      r.binds);
      }
      finally {
         TimeZone.setDefault(old);
      }
   }

   @Test
   void nullMarkerStillTurnsTheConditionIntoIsNull() throws Exception {
      Result r = oracleDate(XCondition.EQUAL_TO, false, false, XConstants.CONDITION_NULL_VALUE);
      assertTrue(r.text.toLowerCase().contains("is null"), r.text);
      assertTrue(r.binds.isEmpty(), r.text);
   }

   @Test
   void timestampTimeOfDayAndMixedEndpointsAreUnchanged() throws Exception {
      Timestamp ts = Timestamp.valueOf("2020-02-29 00:00:00");

      // timestamp values in a date typed condition and a timestamp typed condition
      Result r = oracleDate(XCondition.EQUAL_TO, false, false, ts);
      assertEquals("t.v = ?", r.text);
      assertEquals(List.of(ts), r.binds);

      r = generate(oracle(), list(XSchema.TIME_INSTANT, XCondition.EQUAL_TO, false, false, D1));
      assertEquals("t.v = ?", r.text);

      // a java.sql.Date with a time of day (a builtin 'to date' end): unchanged
      Date late = new Date(D2.getTime() + 13 * 3600_000L);
      r = oracleDate(XCondition.BETWEEN, false, false, D1, late);
      assertEquals("t.v BETWEEN ? and ?", r.text);
      assertEquals(List.of(D1, late), r.binds);

      // builtin date range: start midnight, end 23:59:59
      Date end = new Date(plus(D2, 1).getTime() - 1000);
      r = oracleDate(XCondition.BETWEEN, false, false, D1, end);
      assertEquals("t.v BETWEEN ? and ?", r.text);
      assertEquals(List.of(D1, end), r.binds);

      // one value with a time of day keeps the whole list exact
      r = oracleDate(XCondition.ONE_OF, false, false, D1, late);
      assertEquals("t.v IN (?,?)", r.text);

      // java.sql.Time
      r = oracleDate(XCondition.EQUAL_TO, false, false, java.sql.Time.valueOf("12:30:45"));
      assertEquals("t.v = ?", r.text);
   }

   @Test
   void otherDialectsAreByteIdentical() throws Exception {
      JDBCDataSource[] others = {
         dataSource("pg", "org.postgresql.Driver", "jdbc:postgresql://localhost/x", "postgresql"),
         dataSource("my", "com.mysql.cj.jdbc.Driver", "jdbc:mysql://localhost/x", "mysql"),
         dataSource("ms", "com.microsoft.sqlserver.jdbc.SQLServerDriver",
                    "jdbc:sqlserver://localhost;databaseName=x", "sql server")
      };

      for(JDBCDataSource ds : others) {
         Result eq = generate(ds, list(XSchema.DATE, XCondition.EQUAL_TO, false, false, D1));
         assertEquals("t.v = ?", eq.text);
         assertEquals(List.of(D1), eq.binds);

         Result in = generate(ds, list(XSchema.DATE, XCondition.ONE_OF, false, false, D1, D2));
         assertEquals("t.v IN (?,?)", in.text);

         Result le = generate(ds, list(XSchema.DATE, XCondition.LESS_THAN, false, true, D1));
         assertEquals("t.v <= ?", le.text);

         Result gt = generate(ds, list(XSchema.DATE, XCondition.GREATER_THAN, false, false, D1));
         assertEquals("t.v > ?", gt.text);

         Result bt = generate(ds, list(XSchema.DATE, XCondition.BETWEEN, false, false, D1, D2));
         assertEquals("t.v BETWEEN ? and ?", bt.text);
      }
   }

   /**
    * A selection list (VSUtil.createConditionList) and a date range slider use the same
    * generator method as the worksheet conditions.
    */
   @Test
   void selectionListAndRangeSliderConditionsArePushedAsDayRanges() throws Exception {
      AttributeRef ref = new AttributeRef("t", "v");
      ref.setDataType(XSchema.DATE);
      ConditionList sel = VSUtil.createConditionList(ref, Arrays.asList(D1, D2, null));
      Result r = generate(oracle(), sel);
      assertEquals("t.v IS NULL or (t.v >= ? and t.v < ?)", r.text);
      assertEquals(List.of(D1, plus(D2, 1)), r.binds);

      // range slider: inclusive lower bound '>=' is unchanged, inclusive upper bound moves
      ConditionList range = new ConditionList();
      range.append(new ConditionItem(
         new AttributeRef("t", "v"),
         condition(XSchema.DATE, XCondition.GREATER_THAN, false, true, D1), 0));
      range.append(new JunctionOperator(JunctionOperator.AND, 0));
      range.append(new ConditionItem(
         new AttributeRef("t", "v"),
         condition(XSchema.DATE, XCondition.LESS_THAN, false, true, D2), 0));
      r = generate(oracle(), range);
      assertEquals("t.v >= ? and t.v < ?", r.text);
      assertEquals(List.of(D1, plus(D2, 1)), r.binds);
   }


   /**
    * Plan / SQL preview mode: PreAssetQuery.PreConditionListHandler overrides the condition
    * aware getExpression to splice a literal instead of a variable. Every bound day value must
    * go through that overload, or the preview shows an unresolved $(variable).
    */
   @Test
   void planModeShowsDateLiteralsForEveryOperator() throws Exception {
      ConditionListHandler plan = new ConditionListHandler() {
         @Override
         protected XExpression getExpression(Condition cond, Object val, VariableTable vars,
                                             boolean forCondition)
         {
            return new XExpression(AbstractCondition.getValueSQLString(val),
                                   XExpression.EXPRESSION);
         }
      };

      String d1 = "To_Date('2020-02-29', 'YYYY-MM-DD')";
      String d2 = "To_Date('2020-03-01', 'YYYY-MM-DD')";
      String d3 = "To_Date('2020-03-02', 'YYYY-MM-DD')";
      Object[][] cases = {
         { XCondition.EQUAL_TO, false, new Object[] { D1 },
           "t.v >= " + d1 + " and t.v < " + d2 },
         { XCondition.ONE_OF, false, new Object[] { D1, D2 },
           "t.v >= " + d1 + " and t.v < " + d3 },
         { XCondition.LESS_THAN, true, new Object[] { D1 }, "t.v < " + d2 },
         { XCondition.GREATER_THAN, false, new Object[] { D1 }, "t.v >= " + d2 },
         { XCondition.BETWEEN, false, new Object[] { D1, D2 },
           "t.v >= " + d1 + " and t.v < " + d3 } };

      for(Object[] c : cases) {
         UniformSQL sql = new UniformSQL();
         sql.setDataSource(oracle());
         sql.setParseSQL(true);

         synchronized(sql) {
            sql.setSQLString("select t.v from t");
            sql.wait();
         }

         ConditionList list = list(condition(XSchema.DATE, (Integer) c[0], false, (Boolean) c[1],
                                             (Object[]) c[2]));
         sql.setWhere(plan.createXFilterNode(list, sql, new VariableTable()));
         sql.clearSQLString();
         String text = sql.getSQLString().replaceAll("\\s+", " ").trim();
         text = text.substring(text.indexOf(" where ") + 7);
         assertEquals(c[3], text);
      }
   }

   /**
    * The rows the pushed SQL selects equal the rows the in-memory date comparison selects
    * (the table of the bug report), for every operator, equal flag and negation.
    */
   @Test
   void pushedRowsEqualInMemoryRows() throws Exception {
      Timestamp[] rows = {
         ts("2020-02-29 00:00:00"), ts("2020-02-29 00:00:00"), ts("2020-02-29 13:45:30"),
         ts("2020-03-01 00:00:00"), ts("2020-02-28 00:00:00"), ts("2020-03-02 00:00:00"),
         ts("2020-01-15 08:00:00"), ts("2020-02-28 23:59:59"), ts("2020-02-29 13:45:30"),
         ts("2020-03-01 13:45:30"), ts("2020-03-05 00:00:00") };
      int[] ops = { XCondition.EQUAL_TO, XCondition.ONE_OF, XCondition.BETWEEN,
                    XCondition.LESS_THAN, XCondition.GREATER_THAN };

      for(int op : ops) {
         for(boolean equal : new boolean[] { false, true }) {
            for(boolean negated : new boolean[] { false, true }) {
               boolean single = op == XCondition.EQUAL_TO || op == XCondition.LESS_THAN ||
                  op == XCondition.GREATER_THAN;
               Condition cond = condition(XSchema.DATE, op, negated, equal,
                                          single ? new Object[] { D2 } : new Object[] { D1, D2 });
               Result r = generate(oracle(), list(cond));

               for(int i = 0; i < rows.length; i++) {
                  assertEquals(cond.evaluate(rows[i]), evaluate(r, rows[i]),
                               "op=" + op + " equal=" + equal + " not=" + negated + " row " +
                               (i + 1) + ": " + r.text);
               }
            }
         }
      }
   }

   private static Timestamp ts(String s) {
      return Timestamp.valueOf(s);
   }

   /** Evaluate a generated where clause of day ranges (and/or, optional not) on a row. */
   private static boolean evaluate(Result r, Timestamp row) {
      String text = r.text;
      boolean not = false;

      if(text.startsWith("not ")) {
         not = true;
         text = text.substring(4);
      }

      Iterator<Object> binds = r.binds.iterator();
      boolean result = false;

      for(String disjunct : text.split(" or ")) {
         boolean all = true;

         for(String term : disjunct.replace("(", "").replace(")", "").trim().split(" and ")) {
            Matcher m = Pattern.compile("t\\.v (>=|<|<=|>|=) \\?").matcher(term.trim());
            assertTrue(m.matches(), term);
            long bound = ((Date) binds.next()).getTime();
            long time = row.getTime();

            switch(m.group(1)) {
            case ">=": all &= time >= bound; break;
            case "<": all &= time < bound; break;
            case "<=": all &= time <= bound; break;
            case ">": all &= time > bound; break;
            default: all &= time == bound; break;
            }
         }

         result |= all;
      }

      return not != result;
   }
}
