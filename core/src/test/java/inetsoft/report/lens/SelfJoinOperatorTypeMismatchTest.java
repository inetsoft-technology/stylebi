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
package inetsoft.report.lens;

import inetsoft.report.internal.table.SelfJoinOperator;
import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.util.pojava.datetime.DateTime;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A self join over two columns of different value types must never keep every row pair
 * (bug #82264): IGNORED of the comparer is not a match, a number and a numeric string are
 * compared as numbers.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SelfJoinOperatorTypeMismatchTest {
   private static final int[] OPS = {
      XConstants.INNER_JOIN, XConstants.NOT_EQUAL_JOIN, XConstants.GREATER_JOIN,
      XConstants.GREATER_EQUAL_JOIN, XConstants.LESS_JOIN, XConstants.LESS_EQUAL_JOIN
   };

   @Test
   void numberVsNumericStringIsComparedAsNumber() {
      List<Object> left = list(new BigDecimal("75"), new BigDecimal("40"), new BigDecimal("35"),
                               new BigDecimal("29"));
      List<Object> right = list("75.00", "40.00", "79.00");
      assertTypes(left, Number.class, right, String.class);

      // the reporter's numbers: 12 pairs kept before the fix, 3 expected
      assertEquals(3, count(left, XConstants.GREATER_EQUAL_JOIN, right));
      assertEquals(1, count(left, XConstants.GREATER_JOIN, right));
      assertEquals(11, count(left, XConstants.LESS_EQUAL_JOIN, right));
   }

   @Test
   void allOperatorsMatchTheNumericReference() {
      List<List<Object>> lefts = Arrays.asList(
         list(75, 40, 35, 29), list(75L, 40L), list(75.5d, 40d), list(new BigDecimal("75.00")));
      List<Object> right = list("75.00", "40", " 79 ", "1e1");
      assertTypes(lefts.get(0), Number.class, right, String.class);

      for(List<Object> left : lefts) {
         for(int op : OPS) {
            assertEquals(reference(left, op, right, false), count(left, op, right),
                         "number vs string, op " + op + ", " + left);
            // either order
            assertEquals(reference(left, op, right, true), count(right, op, left),
                         "string vs number, op " + op + ", " + left);
         }
      }
   }

   @Test
   void nonNumericStringNeverMatches() {
      List<Object> left = list(1, 2, 3);
      List<Object> right = list("abc", "", "1x");
      assertTypes(left, Number.class, right, String.class);

      for(int op : OPS) {
         assertEquals(0, count(left, op, right), "op " + op);
         assertEquals(0, count(right, op, left), "op " + op);
      }
   }

   @Test
   void leadingNullDoesNotFixTheRule() {
      List<Object> left = list(null, 75, 40);
      List<Object> right = list(null, "75.00", "40.00");
      assertEquals(3, count(left, XConstants.GREATER_EQUAL_JOIN, right));
      assertEquals(2, count(left, XConstants.INNER_JOIN, right));
      assertEquals(2, count(left, XConstants.NOT_EQUAL_JOIN, right));
   }

   @Test
   void dateVsString() {
      Date date = DateTime.parse("2024-01-02").toDate();
      List<Object> left = list(date);
      List<Object> right = list("2024-01-02", "2024-01-03", "not a date");
      assertTypes(left, Date.class, right, String.class);

      assertEquals(1, count(left, XConstants.INNER_JOIN, right));
      assertEquals(1, count(left, XConstants.NOT_EQUAL_JOIN, right));
      assertEquals(0, count(left, XConstants.GREATER_JOIN, right));
      assertEquals(1, count(left, XConstants.GREATER_EQUAL_JOIN, right));
      assertEquals(1, count(left, XConstants.LESS_JOIN, right));
      assertEquals(2, count(left, XConstants.LESS_EQUAL_JOIN, right));
   }

   @Test
   void characterVsString() {
      List<Object> left = list('a');
      List<Object> right = list("a", "b");
      assertTypes(left, Character.class, right, String.class);

      assertEquals(1, count(left, XConstants.INNER_JOIN, right));
      assertEquals(1, count(left, XConstants.NOT_EQUAL_JOIN, right));
      assertEquals(1, count(left, XConstants.LESS_JOIN, right));
      assertEquals(0, count(left, XConstants.GREATER_JOIN, right));
   }

   @Test
   void unrelatedTypesNeverMatch() {
      // number vs date, boolean vs number, and a non comparable type on both sides
      Object[][][] pairs = {
         { { 1 }, { new Date(0) } },
         { { true }, { 1 } },
         { { new Opaque() }, { new Opaque() } },
      };

      for(Object[][] pair : pairs) {
         for(int op : OPS) {
            assertEquals(0, count(list(pair[0]), op, list(pair[1])),
                         "op " + op + " " + pair[0][0].getClass());
         }
      }
   }

   @Test
   void sameUnknownComparableClassIsCompared() {
      LocalDate d1 = LocalDate.of(2024, 1, 1);
      LocalDate d2 = LocalDate.of(2024, 1, 2);
      List<Object> left = list(d1, d2);
      List<Object> right = list(d1, d2);

      assertEquals(2, count(left, XConstants.INNER_JOIN, right));
      assertEquals(2, count(left, XConstants.NOT_EQUAL_JOIN, right));
      assertEquals(1, count(left, XConstants.GREATER_JOIN, right));
   }

   @Test
   void sameTypeControl() {
      List<Object> left = list(1, 2, 3);
      List<Object> right = list(2, 3, 4);

      assertEquals(2, count(left, XConstants.INNER_JOIN, right));
      assertEquals(7, count(left, XConstants.NOT_EQUAL_JOIN, right));
      assertEquals(1, count(left, XConstants.GREATER_JOIN, right));
      assertEquals(3, count(left, XConstants.GREATER_EQUAL_JOIN, right));
      assertEquals(6, count(left, XConstants.LESS_JOIN, right));
      assertEquals(8, count(left, XConstants.LESS_EQUAL_JOIN, right));
   }

   @Test
   void selfJoinLensKeepsOnlyMatchingPairs() {
      List<Object> left = list(new BigDecimal("75"), new BigDecimal("40"), new BigDecimal("35"),
                               new BigDecimal("29"));
      List<Object> right = list("75.00", "40.00", "79.00");
      SelfJoinTableLens lens = new SelfJoinTableLens(cross(left, right));
      lens.addJoin(0, XConstants.GREATER_EQUAL_JOIN, 1);
      int rows = 0;

      while(lens.moreRows(rows + 1)) {
         rows++;
      }

      assertEquals(3, rows);
   }

   private static List<Object> list(Object... values) {
      return new ArrayList<>(Arrays.asList(values));
   }

   private static void assertTypes(List<Object> left, Class<?> lt, List<Object> right,
                                   Class<?> rt)
   {
      assertTrue(left.stream().filter(v -> v != null).allMatch(lt::isInstance), "left type");
      assertTrue(right.stream().filter(v -> v != null).allMatch(rt::isInstance), "right type");
   }

   private static DefaultTableLens cross(List<Object> left, List<Object> right) {
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "L", "R" });

      for(Object l : left) {
         for(Object r : right) {
            rows.add(new Object[] { l, r });
         }
      }

      return new DefaultTableLens(rows.toArray(new Object[0][]));
   }

   private static int count(List<Object> left, int op, List<Object> right) {
      DefaultTableLens table = cross(left, right);
      SelfJoinOperator operator = new SelfJoinOperator(table, 0, op, 1);
      int count = 0;

      for(int r = 1; table.moreRows(r); r++) {
         if(operator.evaluate(r)) {
            count++;
         }
      }

      return count;
   }

   /**
    * Independent expectation: the pairs compared as BigDecimal.
    */
   private static int reference(List<Object> left, int op, List<Object> right, boolean swap) {
      int count = 0;

      for(Object l : left) {
         for(Object r : right) {
            BigDecimal n = new BigDecimal(l.toString());
            BigDecimal s = new BigDecimal(r.toString().trim());
            int c = swap ? s.compareTo(n) : n.compareTo(s);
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

   private static final class Opaque {
   }
}
