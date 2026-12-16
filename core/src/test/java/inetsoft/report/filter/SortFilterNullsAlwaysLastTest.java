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

import inetsoft.report.Comparer;
import inetsoft.report.TableLens;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #83671: a NULL-always-last comparer (ClickHouse) keeps NULL last for a descending column,
 * a NULL-high comparer puts it first, and a tie falls through to the next sort column.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SortFilterNullsAlwaysLastTest {
   private static final Comparer BASE = new DefaultComparer();

   @Test
   void alwaysLastKeepsNullLastAscending() {
      assertEquals(List.of("1", "2", "3", "null"),
                   sort(new NullsHighComparer(BASE, true), true, 1));
   }

   @Test
   void alwaysLastKeepsNullLastDescending() {
      assertEquals(List.of("3", "2", "1", "null"),
                   sort(new NullsHighComparer(BASE, true), false, 1));
   }

   @Test
   void nullsHighPutsNullFirstDescending() {
      assertEquals(List.of("null", "3", "2", "1"),
                   sort(new NullsHighComparer(BASE), false, 1));
   }

   @Test
   void defaultComparerKeepsNullLowest() {
      assertEquals(List.of("null", "1", "2", "3"), sort(BASE, true, 1));
      assertEquals(List.of("3", "2", "1", "null"), sort(BASE, false, 1));
   }

   @Test
   void tieOnAlwaysLastColumnFallsThroughToNextColumn() {
      // rows: (null,b) (1,c) (null,a) (1,a); first column always-last desc, second asc
      Object[][] rows = { { null, "b" }, { 1, "c" }, { null, "a" }, { 1, "a" } };
      SortFilter sorted = new SortFilter(table(rows), new int[] { 0, 1 },
                                         new boolean[] { false, true });
      sorted.setComparer(0, new NullsHighComparer(BASE, true));
      sorted.moreRows(Integer.MAX_VALUE);
      List<String> out = new ArrayList<>();

      for(int r = 1; r < sorted.getRowCount(); r++) {
         out.add(sorted.getObject(r, 0) + "/" + sorted.getObject(r, 1));
      }

      assertEquals(List.of("1/a", "1/c", "null/a", "null/b"), out);
   }

   private static TableLens table(Object[][] rows) {
      DefaultTableLens lens = new DefaultTableLens(rows.length + 1, 2);
      lens.setObject(0, 0, "A");
      lens.setObject(0, 1, "B");

      for(int i = 0; i < rows.length; i++) {
         lens.setObject(i + 1, 0, rows[i][0]);
         lens.setObject(i + 1, 1, rows[i][1]);
      }

      return lens;
   }

   private static List<String> sort(Comparer comp, boolean asc, int unused) {
      Object[][] rows = { { 2, "x" }, { null, "x" }, { 3, "x" }, { 1, "x" } };
      SortFilter sorted = new SortFilter(table(rows), new int[] { 0 }, new boolean[] { asc });
      sorted.setComparer(0, comp);
      sorted.moreRows(Integer.MAX_VALUE);
      List<String> out = new ArrayList<>();

      for(int r = 1; r < sorted.getRowCount(); r++) {
         out.add(String.valueOf(sorted.getObject(r, 0)));
      }

      return out;
   }
}
