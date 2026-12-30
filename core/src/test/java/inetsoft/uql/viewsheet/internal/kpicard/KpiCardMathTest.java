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
package inetsoft.uql.viewsheet.internal.kpicard;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class KpiCardMathTest {
   @Test
   void changeAndPercent() {
      check(126976, 4032, 122944.0, 30.492063);
      check(25395.2, 672, 24723.2, 36.790476);
      check(2, 3, -1.0, -0.333333);
      check(50, 0, 50.0, null);
      check(0, 0, 0.0, null);
      check(0, 100, -100.0, -1.0);
      check(50, -100, 150.0, -1.5);
      check(-150, -100, -50.0, 0.5);
      check(100, 100, 0.0, 0.0);
      check(50, null, null, null);
      check(null, 100, null, null);
   }

   private static void check(Number value, Number previous, Double change, Double percent) {
      assertEquals(change, KpiCardMath.difference(value, previous));
      Double got = KpiCardMath.percentChange(value, previous);

      if(percent == null) {
         assertNull(got);
      }
      else {
         assertEquals(percent, got, 1e-6);
      }
   }

   @Test
   void decimalsStayExact() {
      assertEquals(0.2, KpiCardMath.difference(0.3, 0.1));
      assertEquals(1.0, KpiCardMath.difference(1e15 + 1, 1e15));
      assertEquals(1.0, KpiCardMath.difference(9007199254740993L, 9007199254740992L));
      assertEquals(0.1, KpiCardMath.difference(new BigDecimal("1.3"), 1.2f));
   }

   @Test
   void noNegativeZero() {
      assertEquals(0.0, KpiCardMath.percentChange(-100, -100));
      assertEquals(0.0, KpiCardMath.ratio(0, -5));
   }

   @Test
   void onlyFiniteNumbersCount() {
      for(Object value : new Object[] { Double.NaN, Double.POSITIVE_INFINITY, "5", new Date(), null }) {
         assertNull(KpiCardMath.number(value));
         assertNull(KpiCardMath.difference(value, 1));
         assertNull(KpiCardMath.difference(1, value));
         assertNull(KpiCardMath.percentChange(value, 1));
         assertNull(KpiCardMath.ratio(value, 1));
         assertNull(KpiCardMath.ratio(1, value));
      }

      assertNull(KpiCardMath.difference(Double.MAX_VALUE, -Double.MAX_VALUE));
      assertNull(KpiCardMath.ratio(Double.MAX_VALUE, Double.MIN_VALUE));
   }

   @Test
   void target() {
      assertEquals(26976.0, KpiCardMath.difference(126976, 100000));
      assertEquals(1.26976, KpiCardMath.ratio(126976, 100000), 1e-9);
      assertEquals(126976.0, KpiCardMath.difference(126976, 0));
      assertNull(KpiCardMath.ratio(126976, 0));
      assertEquals(50.0, KpiCardMath.difference(-50, -100));
      assertEquals(0.5, KpiCardMath.ratio(-50, -100));
   }

   @Test
   void anEarlierCountOfNothingIsMissing() {
      assertNull(KpiCardMath.previous(0, true));
      assertEquals(0, KpiCardMath.previous(0, false));
      assertEquals(3, KpiCardMath.previous(3, true));
      assertNull(KpiCardMath.previous(null, true));
   }
}
