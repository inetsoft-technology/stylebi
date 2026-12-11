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

import inetsoft.report.TableLens;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Sorting and grouping in memory over a column that holds the same values in different Java
 * types (after a union all of columns from different data sources, or a script column). A
 * worksheet aggregate done in memory sorts the rows ({@link SortFilter}) and lets
 * {@link SummaryFilter} close a group when the next row compares different. The rows must be
 * ordered and grouped by value, as SQL does, whatever the Java types.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class SummaryFilterMixedTypesTest {
   private static final Object[] NUMBERS = {
      2L, 1, 2.5d, new BigDecimal("1.00"), 1.0d, new BigDecimal("2.50"), -1L, -1.0d,
      new BigDecimal("10"), 9
   };

   @Test
   void sortOrdersNumbersOfDifferentTypesByValue() {
      SortFilter sorted = new SortFilter(table(NUMBERS), new int[] { 0 }, new boolean[] { true });
      List<Double> keys = new ArrayList<>();

      for(int r = 1; sorted.moreRows(r); r++) {
         keys.add(((Number) sorted.getObject(r, 0)).doubleValue());
      }

      assertEquals(Arrays.asList(-1.0, -1.0, 1.0, 1.0, 1.0, 2.0, 2.5, 2.5, 9.0, 10.0), keys);
   }

   @Test
   void groupsMergeEqualNumbersOfDifferentTypes() {
      // value -> rows: -1 (2), 1 (3), 2 (1), 2.5 (2), 9 (1), 10 (1)
      assertEquals(Arrays.asList("-1.0=2", "1.0=3", "2.0=1", "2.5=2", "9.0=1", "10.0=1"),
                   groups(NUMBERS, key -> String.valueOf(((Number) key).doubleValue())));
   }

   @Test
   void groupsMergeTheSameInstantOfDifferentDateTypes() {
      Object[] dates = {
         Timestamp.valueOf("2020-01-01 12:00:00"), java.sql.Date.valueOf("2020-01-01"),
         new Date(Timestamp.valueOf("2020-01-02 00:00:00").getTime()),
         Timestamp.valueOf("2020-01-01 00:00:00"), java.sql.Date.valueOf("2020-01-02")
      };

      // a date equals a timestamp at midnight only
      assertEquals(Arrays.asList("2020-01-01 00:00:00.0=2", "2020-01-01 12:00:00.0=1",
                                 "2020-01-02 00:00:00.0=2"),
                   groups(dates, key -> new Timestamp(((Date) key).getTime()).toString()));
   }

   // ----------------------------------------------------------------------------------------
   // helpers

   /** A table (K, V) with V = 1 in every row. */
   private static TableLens table(Object... keys) {
      Object[][] rows = new Object[keys.length + 1][];
      rows[0] = new Object[] { "K", "V" };

      for(int i = 0; i < keys.length; i++) {
         rows[i + 1] = new Object[] { keys[i], 1 };
      }

      return new DefaultTableLens(rows);
   }

   /** Sorted by K, grouped by K with the sum of V: "key=rows" per group, in group order. */
   private static List<String> groups(Object[] keys,
                                      java.util.function.Function<Object, String> text)
   {
      SortFilter sorted = new SortFilter(table(keys), new int[] { 0 }, new boolean[] { true });
      SummaryFilter summary =
         new SummaryFilter(sorted, new int[] { 0 }, new int[] { 1 }, new SumFormula(), null);
      summary.moreRows(Integer.MAX_VALUE);
      List<String> groups = new ArrayList<>();

      for(int r = summary.getHeaderRowCount(); summary.moreRows(r); r++) {
         Object key = summary.getObject(r, 0);

         if(key == null) {
            continue; // grand total row, if any
         }

         groups.add(text.apply(key) + "=" + ((Number) summary.getObject(r, 1)).intValue());
      }

      return groups;
   }
}
