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

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A double formula column keeps a whole Long/BigInteger/BigDecimal of 2^53 or more exact
 * (bug #82941); everything else converts to the declared type as before.
 */
@Tag("core")
class FormulaTableLensLargeWholeTest {
   private static final long P = 1L << 53;

   @Test
   void wholeNumbersFrom2p53AreLarge() {
      assertTrue(FormulaTableLens.isLargeWhole(P));
      assertTrue(FormulaTableLens.isLargeWhole(P + 1));
      assertTrue(FormulaTableLens.isLargeWhole(-P));
      assertTrue(FormulaTableLens.isLargeWhole(Long.MIN_VALUE));
      assertTrue(FormulaTableLens.isLargeWhole(BigInteger.valueOf(P + 3)));
      assertTrue(FormulaTableLens.isLargeWhole(BigInteger.valueOf(-P)));
      assertTrue(FormulaTableLens.isLargeWhole(new BigDecimal("9007199254740993")));
      assertTrue(FormulaTableLens.isLargeWhole(new BigDecimal("9007199254740993.000")));
      assertTrue(FormulaTableLens.isLargeWhole(new BigDecimal("-9007199254740992")));
      assertTrue(FormulaTableLens.isLargeWhole(new BigDecimal("1E+20")));
   }

   @Test
   void smallFractionalAndFloatingValuesAreNotLarge() {
      assertFalse(FormulaTableLens.isLargeWhole(P - 1));
      assertFalse(FormulaTableLens.isLargeWhole(-(P - 1)));
      assertFalse(FormulaTableLens.isLargeWhole(BigInteger.valueOf(P - 1)));
      assertFalse(FormulaTableLens.isLargeWhole(new BigDecimal("9007199254740991")));
      assertFalse(FormulaTableLens.isLargeWhole(new BigDecimal("9007199254740993.5")));
      assertFalse(FormulaTableLens.isLargeWhole(new BigDecimal("12.5")));
      assertFalse(FormulaTableLens.isLargeWhole((double) P));
      assertFalse(FormulaTableLens.isLargeWhole(1e20f));
      assertFalse(FormulaTableLens.isLargeWhole(42));
      assertFalse(FormulaTableLens.isLargeWhole("9007199254740993"));
      assertFalse(FormulaTableLens.isLargeWhole(null));
   }

   @Test
   void wholeDoublesFrom2p53BecomeLongs() {
      assertEquals(P, FormulaTableLens.toLargeWholeLong((double) P));
      assertEquals(-P, FormulaTableLens.toLargeWholeLong((double) -P));
      assertEquals(P + 2, FormulaTableLens.toLargeWholeLong((double) (P + 2)));
      assertEquals(Long.MIN_VALUE, FormulaTableLens.toLargeWholeLong(-0x1p63));
      assertEquals(1L << 62, FormulaTableLens.toLargeWholeLong(0x1p62));
   }

   @Test
   void otherDoublesStayDoubles() {
      for(double d : new double[] { P - 1, -(P - 1), 0.5, -0.0, 0x1p63, 1e20,
                                    Double.NaN, Double.POSITIVE_INFINITY,
                                    Double.NEGATIVE_INFINITY })
      {
         assertEquals(Double.valueOf(d), FormulaTableLens.toLargeWholeLong(d), "" + d);
      }
   }
}
