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
package inetsoft.uql.gdata;

import inetsoft.uql.schema.XTypeNode;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the header naming of {@code GDataRuntime} (bug #83459): headers that become identical
 * must stay separate columns, and a numeric header is plain text.
 */
class GDataHeaderNamesTest {
   private static Object[] names(Object[] cells, XTypeNode[] old) {
      Object[] copy = cells.clone();
      GDataRuntime.buildHeaderNames(copy, old);
      return copy;
   }

   private static XTypeNode[] saved(String... names) {
      XTypeNode[] cols = new XTypeNode[names.length];

      for(int i = 0; i < names.length; i++) {
         cols[i] = names[i] == null ? null : new XTypeNode(names[i]);
      }

      return cols;
   }

   @Test
   void trimmedDuplicateGetsSuffix() {
      assertArrayEquals(new Object[] { "Qty", "Qty_1" },
                        names(new Object[] { "Qty", "Qty " }, null));
   }

   @Test
   void caseOnlyDifferenceIsUnchanged() {
      assertArrayEquals(new Object[] { "Qty", "qty" },
                        names(new Object[] { "Qty", "qty" }, null));
   }

   @Test
   void generatedNameSkipsRealHeader() {
      assertArrayEquals(new Object[] { "Qty", "Qty_2", "Qty_1" },
                        names(new Object[] { "Qty", " Qty ", "Qty_1" }, null));
   }

   @Test
   void numericHeadersArePlainText() {
      assertArrayEquals(new Object[] { "2026", "2026.5", "12345678" },
                        names(new Object[] { 2026.0, 2026.5, 12345678.0 }, null));
      assertArrayEquals(new Object[] { "2026", "2026.5", "12345678" },
                        names(new Object[] { 2026.0, 2026.5, 12345678.0 },
                              saved("A", "B", "C")));
   }

   @Test
   void legacyNumericNameIsKept() {
      assertArrayEquals(new Object[] { "2026.0", "1.2345678E7", "x" },
                        names(new Object[] { 2026.0, 12345678.0, "x" },
                              saved("2026.0", "1.2345678E7", "x")));
   }

   @Test
   void legacyNumericGuardIsPerColumn() {
      // the saved 2026.0 is at index 1, so the number at index 0 is renamed
      assertArrayEquals(new Object[] { "2026", "x" },
                        names(new Object[] { 2026.0, "x" }, saved("x", "2026.0")));
   }

   @Test
   void numericDuplicateOfTextIsUniqued() {
      assertArrayEquals(new Object[] { "2026", "2026_1" },
                        names(new Object[] { "2026", 2026.0 }, null));
   }

   @Test
   void nonFiniteNumberDoesNotThrow() {
      assertArrayEquals(new Object[] { "NaN", "Infinity" },
                        names(new Object[] { Double.NaN, Double.POSITIVE_INFINITY }, null));
   }

   @Test
   void legacyUntrimmedNameIsKept() {
      assertArrayEquals(new Object[] { "Qty", "Qty " },
                        names(new Object[] { "Qty", "Qty " }, saved("Qty", "Qty ")));
      assertArrayEquals(new Object[] { "Qty ", "Qty" },
                        names(new Object[] { "Qty ", "Qty" }, saved("Qty ", "Qty")));
   }

   @Test
   void legacyDuplicateStateIsRepaired() {
      // saved columns were produced by the old trimming: Qty, Qty
      assertArrayEquals(new Object[] { "Qty", "Qty_1" },
                        names(new Object[] { "Qty", "Qty " }, saved("Qty", "Qty")));
   }

   @Test
   void emptyAndNullHeaders() {
      assertArrayEquals(new Object[] { null, "", "A" },
                        names(new Object[] { null, "", "A" }, null));
      // several null cells stay null (named Column [N] later), repeated empty strings are uniqued
      assertArrayEquals(new Object[] { null, null, "", "_1" },
                        names(new Object[] { null, null, "", "" }, null));
   }

   @Test
   void reportedHeaderRow() {
      Object[] cells = { "ID", " Name ", "Qty", "Qty ", null, 2026.0, "Lot", "Calc.Total",
                         "Qty/Qty", "Late", "Mixed", "Memo", "Big" };
      Object[] result = names(cells, null);

      assertArrayEquals(new Object[] { "ID", "Name", "Qty", "Qty_1", null, "2026", "Lot",
                                       "Calc.Total", "Qty/Qty", "Late", "Mixed", "Memo", "Big" },
                        result);

      Set<Object> distinct = new HashSet<>(Arrays.asList(result));
      assertEquals(result.length, distinct.size());
   }
}
