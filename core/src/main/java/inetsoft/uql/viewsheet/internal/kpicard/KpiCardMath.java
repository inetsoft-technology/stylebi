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

import java.math.BigDecimal;
import java.math.BigInteger;

/**
 * The arithmetic of a KPI card. A missing value is null, and so is a result that can't be worked
 * out.
 */
public final class KpiCardMath {
   private KpiCardMath() {
   }

   /**
    * Get a queried value as a number, null if it is none or isn't finite.
    */
   public static Number number(Object value) {
      return value instanceof Number number && Double.isFinite(number.doubleValue()) ? number : null;
   }

   /**
    * Get the value of the earlier period. A count of nothing is missing, like any other aggregate
    * of a period without rows.
    */
   public static Number previous(Object value, boolean count) {
      Number number = number(value);
      return count && number != null && number.doubleValue() == 0 ? null : number;
   }

   /**
    * Get the first value minus the second one, e.g. the change or the distance from the target.
    */
   public static Double difference(Object value, Object base) {
      Number number1 = number(value);
      Number number2 = number(base);

      // decimal, so that 0.3 - 0.1 is 0.2
      return number1 == null || number2 == null ? null :
         finite(decimal(number1).subtract(decimal(number2)).doubleValue());
   }

   /**
    * Get the change as a fraction of the earlier value, signed by that value. Null for an earlier
    * value of 0.
    */
   public static Double percentChange(Object value, Object previous) {
      return ratio(difference(value, previous), previous);
   }

   /**
    * Get a value as a fraction of another, e.g. of the target. Null for a fraction of 0.
    */
   public static Double ratio(Object value, Object base) {
      Number number1 = number(value);
      Number number2 = number(base);

      return number1 == null || number2 == null || number2.doubleValue() == 0 ? null :
         finite(number1.doubleValue() / number2.doubleValue());
   }

   private static BigDecimal decimal(Number number) {
      if(number instanceof BigDecimal decimal) {
         return decimal;
      }
      else if(number instanceof BigInteger integer) {
         return new BigDecimal(integer);
      }
      else if(number instanceof Long || number instanceof Integer || number instanceof Short ||
         number instanceof Byte)
      {
         return BigDecimal.valueOf(number.longValue());
      }

      return new BigDecimal(number.toString());
   }

   private static Double finite(double value) {
      // no negative zero
      return Double.isFinite(value) ? value + 0.0 : null;
   }
}
