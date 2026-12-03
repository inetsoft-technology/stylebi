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

import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #79522: sorting a list input must move label, value and format together, so rows
 * sharing a label keep their own value.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class InputVSAQuerySortTest {
   private static Object[] sorted(Object[] arr, int[] order) {
      Object[] copy = arr.clone();
      InputVSAQuery.permute(copy, order);
      return copy;
   }

   @Test
   void ascendingKeepsValuesOfDuplicateLabels() {
      Object[] labels = {"Smith", "Smith", "Adams", "Jones"};
      Object[] values = {"1", "2", "3", "4"};
      int[] order = InputVSAQuery.sortOrder(labels, XConstants.SORT_ASC, false);

      assertArrayEquals(new Object[] {"Adams", "Jones", "Smith", "Smith"},
                        sorted(labels, order));
      assertArrayEquals(new Object[] {"3", "4", "1", "2"}, sorted(values, order));
   }

   @Test
   void descendingKeepsValuesOfDuplicateLabels() {
      Object[] labels = {"Smith", "Smith", "Adams", "Jones"};
      Object[] values = {"1", "2", "3", "4"};
      int[] order = InputVSAQuery.sortOrder(labels, XConstants.SORT_DESC, false);

      assertArrayEquals(new Object[] {"Smith", "Smith", "Jones", "Adams"},
                        sorted(labels, order));
      assertArrayEquals(new Object[] {"1", "2", "4", "3"}, sorted(values, order));
   }

   @Test
   void sortByValueKeepsLabelsOfDuplicateValues() {
      Object[] labels = {"b", "a", "c"};
      Object[] values = {"2", "1", "1"};
      int[] order = InputVSAQuery.sortOrder(values, XConstants.SORT_ASC, true);

      assertArrayEquals(new Object[] {"1", "1", "2"}, sorted(values, order));
      assertArrayEquals(new Object[] {"a", "c", "b"}, sorted(labels, order));
   }

   @Test
   void emptyKeysAreLastAscendingAndFirstDescending() {
      Object[] labels = {"", "b", null, "a"};
      Object[] values = {"1", "2", "3", "4"};

      int[] asc = InputVSAQuery.sortOrder(labels, XConstants.SORT_ASC, false);
      assertArrayEquals(new Object[] {"4", "2", "1", "3"}, sorted(values, asc));

      int[] desc = InputVSAQuery.sortOrder(labels, XConstants.SORT_DESC, false);
      assertArrayEquals(new Object[] {"1", "3", "2", "4"}, sorted(values, desc));
   }

   @Test
   void numericLabelsSortNumericallyAndMismatchedArrayIsUntouched() {
      Object[] labels = {"10", "9", "9"};
      Object[] values = {"x", "y", "z"};
      Object[] formats = new Object[0];
      int[] order = InputVSAQuery.sortOrder(labels, XConstants.SORT_ASC, false);

      assertArrayEquals(new Object[] {"9", "9", "10"}, sorted(labels, order));
      assertArrayEquals(new Object[] {"y", "z", "x"}, sorted(values, order));
      InputVSAQuery.permute(formats, order);
      assertArrayEquals(new Object[0], formats);
   }

   // ---- Bug #82587: the faster sort must give exactly the order of the old one ----

   private static final String BIG = "9".repeat(400);

   /** Keys that are all numeric by the list input rule. */
   private static final Object[] NUMERIC = {
      "12", "-12", "007", "7", "-0", "0", "0.0", "-0.0", "1.50", "1.5",
      "99999999999999999999999", "9007199254740992", "9007199254740993", BIG, "-007.10", "3"
   };

   /** Keys of which a single one makes the whole list non-numeric. */
   private static final Object[] BREAKERS = {
      " 1", "1 ", "1\n", "1d", "1e5", "+1", ".5", "5.", "1,000", "--1", "-", "0x1",
      "١", "-.5", "abc", "Abc"
   };

   /** Keys that are empty. */
   private static final Object[] EMPTIES = { "", " ", " ", "\u0001", null };

   /** The algorithm before the change, kept as the reference. */
   private static int[] oldSortOrder(Object[] keys, int sortType, boolean sortByValue) {
      final int stype = sortType;
      List<Integer> nonSortIdx = new ArrayList<>();
      List<Integer> sortIdx = new ArrayList<>();

      for(int i = 0; i < keys.length; i++) {
         if(keys[i] == null || "".equals(("" + keys[i]).trim())) {
            nonSortIdx.add(i);
         }
         else {
            sortIdx.add(i);
         }
      }

      Object[] sortKeys = new Object[sortIdx.size()];

      for(int i = 0; i < sortKeys.length; i++) {
         sortKeys[i] = keys[sortIdx.get(i)];
      }

      final boolean isNumber = !sortByValue && oldIsNumber(sortKeys);

      sortIdx.sort((i1, i2) -> {
         Object o1 = keys[i1];
         Object o2 = keys[i2];
         int v = 0;

         if(isNumber) {
            o1 = Double.valueOf("" + o1);
            o2 = Double.valueOf("" + o2);
         }

         if(stype == XConstants.SORT_ASC || stype == XConstants.SORT_DESC) {
            v = Tool.compare(o1, o2);
            v = stype == XConstants.SORT_ASC ? v : -v;
         }

         return v;
      });

      List<Integer> result = new ArrayList<>(keys.length);

      if(stype == XConstants.SORT_ASC) {
         result.addAll(sortIdx);
         result.addAll(nonSortIdx);
      }
      else {
         result.addAll(nonSortIdx);
         result.addAll(sortIdx);
      }

      return result.stream().mapToInt(Integer::intValue).toArray();
   }

   private static boolean oldIsNumber(Object[] objs) {
      for(Object obj : objs) {
         if(obj == null) {
            return false;
         }

         String str = "" + obj;

         if(str.indexOf("-") == 0) {
            str = str.substring(1);
         }

         if(!(str.matches("^([0-9]\\d*)$") || str.matches("^([0-9]\\d*)\\.(\\d+)$"))) {
            return false;
         }
      }

      return true;
   }

   private static void assertSameOrder(Object[] keys, int sortType, boolean sortByValue) {
      assertArrayEquals(oldSortOrder(keys, sortType, sortByValue),
                        InputVSAQuery.sortOrder(keys, sortType, sortByValue),
                        "keys " + Arrays.toString(keys) + " type " + sortType +
                           " byValue " + sortByValue);
   }

   private static void assertSameOrderBothWays(Object... keys) {
      for(int type : new int[] { XConstants.SORT_ASC, XConstants.SORT_DESC }) {
         assertSameOrder(keys, type, false);
         assertSameOrder(keys, type, true);
      }
   }

   @Test
   void fixedNumericCasesMatchTheOldOrder() {
      assertSameOrderBothWays("-5", "3", "-10", "2.5", "2.25", "10", "-0.5");
      assertSameOrderBothWays("007", "7", "07", "7.0", "7.00");
      assertSameOrderBothWays("0", "-0", "0.0", "-0.0", "0");
      assertSameOrderBothWays("9007199254740993", "9007199254740992", "9007199254740993");
      assertSameOrderBothWays(BIG, "5", BIG, "-" + BIG);
      assertSameOrderBothWays("b", "10", "", null, "9", "-1", " ", "2");
      assertSameOrderBothWays("2", "1", "2", "1", "2", "1", "2", "1", "2", "1");
      assertSameOrderBothWays("1");
      assertSameOrderBothWays();
      assertSameOrderBothWays("", null, " ");
   }

   @Test
   void numericRuleSemantics() {
      // -0 sorts before 0 (Double.compare), equal numbers keep their original order
      assertArrayEquals(new int[] { 1, 0, 2 },
                        InputVSAQuery.sortOrder(new Object[] { "0", "-0", "0" },
                                                XConstants.SORT_ASC, false));
      assertArrayEquals(new int[] { 0, 2, 1 },
                        InputVSAQuery.sortOrder(new Object[] { "0", "-0", "0" },
                                                XConstants.SORT_DESC, false));
      // one key that is not a plain number makes the list a text list: "10" < "1e5" < "9"
      assertArrayEquals(new int[] { 1, 2, 0 },
                        InputVSAQuery.sortOrder(new Object[] { "9", "10", "1e5" },
                                                XConstants.SORT_ASC, false));
      // 007 and 7 tie and keep their order, also when descending
      assertArrayEquals(new int[] { 0, 1 },
                        InputVSAQuery.sortOrder(new Object[] { "007", "7" },
                                                XConstants.SORT_DESC, false));
      // the sort by value does not use the numeric rule: Tool.compare on the raw values
      assertArrayEquals(new int[] { 0, 2, 1 },
                        InputVSAQuery.sortOrder(new Object[] { 10L, 9007199254740993L,
                                                               9007199254740992L },
                                                XConstants.SORT_ASC, true));
   }

   @Test
   void randomListsMatchTheOldOrder() {
      Random rnd = new Random(82587L);
      int[] sizes = { 0, 1, 2, 3, 5, 8, 9, 20, 31, 32, 33, 63, 64, 65, 100, 257 };

      for(int round = 0; round < 40; round++) {
         for(int size : sizes) {
            // 0: numeric only, 1: numeric + one breaker, 2: numeric + empties,
            // 3: only breakers, 4: all kinds, 5: integers/longs/doubles (sort by value)
            int kind = round % 6;
            Object[] keys = new Object[size];

            for(int i = 0; i < size; i++) {
               int r = rnd.nextInt(10);

               if(kind == 3) {
                  keys[i] = BREAKERS[rnd.nextInt(BREAKERS.length)];
               }
               else if(kind == 5) {
                  keys[i] = r < 4 ? (Object) Integer.valueOf(rnd.nextInt(20) - 5) :
                     r < 8 ? (Object) Long.valueOf(9007199254740990L + rnd.nextInt(6)) :
                     r < 9 ? (Object) Double.valueOf(rnd.nextInt(5) / 2.0) : null;
               }
               else if((kind == 2 || kind == 4) && r < 3) {
                  keys[i] = EMPTIES[rnd.nextInt(EMPTIES.length)];
               }
               else if(kind == 4 && r < 5) {
                  keys[i] = BREAKERS[rnd.nextInt(BREAKERS.length)];
               }
               else {
                  keys[i] = NUMERIC[rnd.nextInt(NUMERIC.length)];
               }
            }

            if(kind == 1 && size > 0) {
               keys[rnd.nextInt(size)] = BREAKERS[rnd.nextInt(BREAKERS.length)];
            }

            for(int type : new int[] { XConstants.SORT_ASC, XConstants.SORT_DESC }) {
               for(boolean byValue : new boolean[] { false, true }) {
                  int[] expected = null;
                  RuntimeException expectedError = null;

                  try {
                     expected = oldSortOrder(keys, type, byValue);
                  }
                  catch(RuntimeException ex) {
                     // the old code could throw (TimSort contract) on mixed types
                     expectedError = ex;
                  }

                  if(expectedError != null) {
                     try {
                        InputVSAQuery.sortOrder(keys, type, byValue);
                     }
                     catch(RuntimeException ex) {
                        assertEquals(expectedError.getClass(), ex.getClass());
                     }
                  }
                  else {
                     assertArrayEquals(expected, InputVSAQuery.sortOrder(keys, type, byValue),
                                       "kind " + kind + " size " + size + " type " + type +
                                          " byValue " + byValue + " keys " +
                                          Arrays.toString(keys));
                  }
               }
            }
         }
      }
   }
}
