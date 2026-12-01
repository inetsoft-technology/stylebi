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
package inetsoft.report.lens;

import inetsoft.report.internal.table.SelfJoinOperator;
import inetsoft.test.*;
import inetsoft.uql.XConstants;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A non-equal join (and an equal join next to one) done in memory filters a cross join with
 * {@link SelfJoinOperator}. Here the two join columns are number columns of different Java
 * types (Integer, Long, Double, BigDecimal), as when the tables come from different data
 * sources or a BIGINT column meets a DECIMAL one. Every operator must keep the pairs that the
 * values compared as exact decimals keep (independent reference, as SQL compares numbers).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SelfJoinOperatorMixedNumbersTest {
   private static final int[] OPS = {
      XConstants.INNER_JOIN, XConstants.NOT_EQUAL_JOIN, XConstants.GREATER_JOIN,
      XConstants.GREATER_EQUAL_JOIN, XConstants.LESS_JOIN, XConstants.LESS_EQUAL_JOIN
   };

   private static final Map<String, Function<String, Object>> TYPES = new LinkedHashMap<>();

   static {
      TYPES.put("Integer", Integer::valueOf);
      TYPES.put("Long", Long::valueOf);
      TYPES.put("Double", Double::valueOf);
      TYPES.put("BigDecimal", BigDecimal::new);
   }

   /** Values a whole-number type can hold; the left column of every pair. */
   private static final String[] WHOLE = { "75", "40", "35", "29", "-2" };
   /** Values with a fraction, equal to a left value or between two of them. */
   private static final String[] FRACTION = { "75.5", "40", "79", "-2.5", "29.00" };

   @Test
   void wholeNumbersOfDifferentTypesCompareByValue() {
      for(String lt : TYPES.keySet()) {
         for(String rt : TYPES.keySet()) {
            assertAllOperators(lt, WHOLE, rt, new String[] { "75", "40", "79", "-3", "29" });
         }
      }
   }

   @Test
   void fractionsCompareByValueWhenNoSideIsLong() {
      for(String lt : new String[] { "Integer", "Double", "BigDecimal" }) {
         for(String rt : new String[] { "Double", "BigDecimal" }) {
            assertAllOperators(lt, WHOLE, rt, FRACTION);
         }
      }
   }

   /**
    * Behaviors that are bugs: the tests state the expected result and are disabled until the
    * bug is fixed.
    */
   @Nested
   @Tag("known-bug")
   @DisplayName("Known bugs")
   class KnownBugs {
      /**
       * Bug #82263: {@code DataComparer.NumberComparer} compares both values with
       * {@code longValue()} as soon as one of them is a Long, so 75 >= 75.5 and -2 <= -2.5
       * are true.
       */
      @Test
      @Disabled("Bug #82263: in-memory non-equal join compares Long with a decimal as long")
      void longComparedWithAFractionByValue() {
         for(String rt : new String[] { "Double", "BigDecimal" }) {
            assertAllOperators("Long", WHOLE, rt, FRACTION);
         }
      }
   }

   // ----------------------------------------------------------------------------------------
   // helpers

   /** Every operator, the two columns in both orders, against the decimal reference. */
   private static void assertAllOperators(String lt, String[] left, String rt, String[] right) {
      List<Object> l = values(lt, left);
      List<Object> r = values(rt, right);

      for(int op : OPS) {
         assertEquals(reference(left, op, right), count(l, op, r),
                      lt + " " + Arrays.toString(left) + " op " + op + " " + rt + " " +
                      Arrays.toString(right));
         assertEquals(reference(right, op, left), count(r, op, l),
                      rt + " " + Arrays.toString(right) + " op " + op + " " + lt + " " +
                      Arrays.toString(left));
      }
   }

   private static List<Object> values(String type, String[] texts) {
      List<Object> values = new ArrayList<>();

      for(String text : texts) {
         values.add(TYPES.get(type).apply(text));
      }

      return values;
   }

   /** The pairs of the cross join of left and right that the operator keeps. */
   private static int count(List<Object> left, int op, List<Object> right) {
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "L", "R" });

      for(Object l : left) {
         for(Object r : right) {
            rows.add(new Object[] { l, r });
         }
      }

      DefaultTableLens table = new DefaultTableLens(rows.toArray(new Object[0][]));
      SelfJoinOperator operator = new SelfJoinOperator(table, 0, op, 1);
      int count = 0;

      for(int row = 1; table.moreRows(row); row++) {
         if(operator.evaluate(row)) {
            count++;
         }
      }

      return count;
   }

   /** Independent expectation: the pairs compared as exact decimals. */
   private static int reference(String[] left, int op, String[] right) {
      int count = 0;

      for(String l : left) {
         for(String r : right) {
            int c = new BigDecimal(l).compareTo(new BigDecimal(r));
            boolean ok;

            switch(op) {
            case XConstants.INNER_JOIN: ok = c == 0; break;
            case XConstants.NOT_EQUAL_JOIN: ok = c != 0; break;
            case XConstants.GREATER_JOIN: ok = c > 0; break;
            case XConstants.GREATER_EQUAL_JOIN: ok = c >= 0; break;
            case XConstants.LESS_JOIN: ok = c < 0; break;
            default: ok = c <= 0; break;
            }

            if(ok) {
               count++;
            }
         }
      }

      return count;
   }
}
