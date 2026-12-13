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
package inetsoft.report.filter;

import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83878. The base rows kept for an "Others" row of the summary: rows added under the same
 * group values are merged, and null, the string "null" and '' are different keys.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SummaryFilterOthersRowsTest {
   @Test
   void rowsOfTheSameGroupValuesAreMerged() throws Exception {
      Object pass = newPass(2);
      addRow(pass, list("Others", "Others"), bits(3, 5));
      addRow(pass, list("Others", "Others"), bits(5, 9));

      assertEquals(List.of(3, 5, 9), getRows(pass, list("Others", "Others")));
      assertNull(getRows(pass, list("Others", "x")));
   }

   @Test
   void nullEmptyAndNullStringAreSeparateKeys() throws Exception {
      Object pass = newPass(2);
      addRow(pass, list("Others", null), bits(1));
      addRow(pass, list("Others", ""), bits(2));
      addRow(pass, list("Others", "null"), bits(3));

      assertEquals(List.of(1), getRows(pass, list("Others", null)));
      assertEquals(List.of(2), getRows(pass, list("Others", "")));
      assertEquals(List.of(3), getRows(pass, list("Others", "null")));
   }

   @Test
   void groupValueCountAndWrongLengthKey() {
      DefaultTableLens table = new DefaultTableLens(new Object[][] {
         { "G", "M" }, { "A", 1 } });
      SummaryFilter summary = new SummaryFilter(
         table, new int[] { 0 }, new int[] { 1 }, new SumFormula(), null);

      assertEquals(1, summary.getGroupValueCount());
      assertNull(summary.getOthersBaseRows(new Object[] { "Others", "x" }));
   }

   private static Object newPass(int ncol) throws Exception {
      Constructor<?> ctor = Class.forName("inetsoft.report.filter.SummaryFilter$Pass")
         .getDeclaredConstructor(int.class);
      ctor.setAccessible(true);
      return ctor.newInstance(ncol);
   }

   private static void addRow(Object pass, List<Object> key, BitSet rows) throws Exception {
      Method method = pass.getClass()
         .getDeclaredMethod("addRow", Object[].class, List.class, BitSet.class);
      method.setAccessible(true);
      method.invoke(pass, new Object[] { key.get(0), key.get(1) }, key, rows);
   }

   /** The rows as a list, null if none. A SparseBitSet is not equal to a BitSet. */
   private static List<Integer> getRows(Object pass, List<Object> key) throws Exception {
      Method method = pass.getClass().getDeclaredMethod("getOthersRows", List.class);
      method.setAccessible(true);
      BitSet set = (BitSet) method.invoke(pass, key);

      if(set == null) {
         return null;
      }

      List<Integer> rows = new ArrayList<>();

      for(int r = set.nextSetBit(0); r >= 0; r = set.nextSetBit(r + 1)) {
         rows.add(r);
      }

      return rows;
   }

   private static List<Object> list(Object... values) {
      return new ArrayList<>(Arrays.asList(values));
   }

   private static BitSet bits(int... rows) {
      BitSet set = new BitSet();

      for(int row : rows) {
         set.set(row);
      }

      return set;
   }
}
