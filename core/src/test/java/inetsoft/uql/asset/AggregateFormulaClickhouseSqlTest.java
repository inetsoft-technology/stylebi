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
package inetsoft.uql.asset;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.erm.DataRef;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82307: on ClickHouse (before 22.3) Float64 + Decimal is an illegal type combination, so
 * the {@code 0.0E0 +} promotion in the hand-built statistical expressions fails on a Decimal
 * column. ClickHouse gets {@code toFloat64} instead, applied to each operand of a product; every
 * other database must keep the text it had.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AggregateFormulaClickhouseSqlTest {
   /** The text of every formula and form, captured before Bug #82307 for the other databases. */
   private static final String LEGACY = "aggregate-formula-legacy-sql.txt";

   /** A float promotion literal added to a value: 0.0+x, 0.0 + x, 0.0E0+x, 0.0E0 + x. */
   private static final Pattern FLOAT_PROMOTION = Pattern.compile("0\\.0(E0)?\\s*\\+");

   private static final String[] FORMULAS = {
      "COVARIANCE", "CORRELATION", "VARIANCE", "STANDARD_DEVIATION", "POPULATION_VARIANCE",
      "POPULATION_STANDARD_DEVIATION", "WEIGHTED_AVG", "SUMSQ", "SUMWT" };

   private static AggregateHelper helper(String type) {
      if(type == null) {
         return null;
      }

      return new AggregateHelper() {
         @Override
         public String getColumnString(DataRef column) {
            return null;
         }

         @Override
         public String getDBType() {
            return type;
         }

         @Override
         public String getAggregateFunction(String func) {
            return null;
         }
      };
   }

   private static AggregateFormula formula(String field) throws ReflectiveOperationException {
      return (AggregateFormula) AggregateFormula.class.getField(field).get(null);
   }

   private static String second(String name) {
      boolean pair = "COVARIANCE".equals(name) || "CORRELATION".equals(name) ||
         "WEIGHTED_AVG".equals(name) || "SUMWT".equals(name);
      return pair ? "t.b" : null;
   }

   /** E: plain column, X: expression columns, S: from the sub-aggregates. */
   private static String sql(String name, String form, AggregateHelper helper)
      throws ReflectiveOperationException
   {
      AggregateFormula f = formula(name);
      String c2 = second(name);

      switch(form) {
      case "E":
         return f.getExpression("t.a", c2, helper);
      case "X":
         return f.getExpression("t.a+1", c2 == null ? null : "t.b*2", helper);
      default:
         return f.getExpressionSub("t.a", c2, helper);
      }
   }

   private static List<String> legacy() throws Exception {
      List<String> lines = new ArrayList<>();

      try(InputStream in = AggregateFormulaClickhouseSqlTest.class.getResourceAsStream(LEGACY);
          BufferedReader reader = new BufferedReader(
             new InputStreamReader(in, StandardCharsets.UTF_8)))
      {
         String line;

         while((line = reader.readLine()) != null) {
            lines.add(line);
         }
      }

      return lines;
   }

   /**
    * Every formula and form, for the databases other than ClickHouse and for no helper, is
    * byte-identical to the text before the fix.
    */
   @Test
   void otherDatabasesKeepTheirText() throws Exception {
      List<String> lines = legacy();
      // 9 formulas x 3 forms x 6 helpers (mysql, db2, oracle, access, sql server, none)
      assertEquals(162, lines.size());

      for(String line : lines) {
         String[] parts = line.split("\\|", 4);
         String db = "NULL".equals(parts[1]) ? null : parts[1];

         assertEquals(parts[3], sql(parts[0], parts[2], helper(db)),
                      parts[0] + " " + parts[1] + " " + parts[2]);
      }
   }

   /**
    * No formula, form or ClickHouse text adds a floating point literal to a value, which
    * ClickHouse rejects for a Decimal, and each is balanced and still converts with toFloat64.
    */
   @Test
   void clickhouseCastsInsteadOfAddingLiteral() throws Exception {
      for(String name : FORMULAS) {
         for(String form : new String[] { "E", "X", "S" }) {
            String text = sql(name, form, helper("clickhouse"));
            String msg = name + " " + form + ": " + text;

            // the sub-aggregate of SUMSQ and SUMWT is a plain SUM of the alias column
            if(!"S".equals(form) || !name.startsWith("SUM")) {
               assertTrue(text.contains("toFloat64("), msg);
            }

            assertFalse(FLOAT_PROMOTION.matcher(text).find(), msg);
            assertEquals(count(text, '('), count(text, ')'), msg);
         }
      }
   }

   /**
    * A product casts each operand: Decimal * Decimal can overflow silently and Float32 * Decimal
    * stays Float32, so a cast of the product is too late.
    */
   @Test
   void clickhouseCastsEachOperandOfAProduct() throws Exception {
      String product = "SUM(toFloat64(t.a) * toFloat64(t.b))";
      AggregateHelper ch = helper("clickhouse");

      assertEquals(product, sql("SUMWT", "E", ch));
      assertEquals("SUM(toFloat64(t.a) * toFloat64(t.a))", sql("SUMSQ", "E", ch));
      assertTrue(sql("COVARIANCE", "E", ch).startsWith(product + " / "));
      assertTrue(sql("CORRELATION", "E", ch).contains(product));
      assertTrue(sql("WEIGHTED_AVG", "E", ch).contains("toFloat64(" + product + ")"));
      assertTrue(sql("VARIANCE", "E", ch).contains("SUM(toFloat64(t.a) * toFloat64(t.a))"));
      assertTrue(sql("CORRELATION", "E", ch).contains(
         "THEN toFloat64(t.a) * toFloat64(t.a) END"));
      assertTrue(sql("CORRELATION", "E", ch).contains(
         "THEN toFloat64(t.b) * toFloat64(t.b) END"));

      for(String name : FORMULAS) {
         for(String form : new String[] { "E", "X" }) {
            String text = sql(name, form, ch);
            assertFalse(text.contains("toFloat64(t.a * t.b)"), text);
            assertFalse(text.contains("toFloat64(t.a*"), text);
            assertFalse(text.contains("SUM(t.a * t.b)"), text);
            assertFalse(text.contains("SUM(t.a * t.a)"), text);
         }
      }
   }

   /** The sub-aggregate paths cast the sums, whose alias columns can be Decimal. */
   @Test
   void clickhouseSubAggregatesCastTheSums() throws Exception {
      AggregateHelper ch = helper("clickhouse");

      assertTrue(sql("COVARIANCE", "S", ch).startsWith("(toFloat64(SUM("), sql("COVARIANCE", "S", ch));
      assertTrue(sql("WEIGHTED_AVG", "S", ch).startsWith("toFloat64(SUM("),
                 sql("WEIGHTED_AVG", "S", ch));
      assertTrue(sql("VARIANCE", "S", ch).contains("toFloat64(SUM(Sum_t_a)) * " +
                                                   "toFloat64(SUM(Sum_t_a))"),
                 sql("VARIANCE", "S", ch));
   }

   private static int count(String text, char c) {
      int n = 0;

      for(int i = 0; i < text.length(); i++) {
         if(text.charAt(i) == c) {
            n++;
         }
      }

      return n;
   }
}
