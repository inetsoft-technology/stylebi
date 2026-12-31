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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.util.ExtendedDecimalFormat;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.Format;
import java.util.Locale;

/**
 * The compact form of a number: three significant digits and a K, M or B unit.
 */
public final class CompactNumber {
   private static final char[] UNITS = { 'K', 'M', 'B' };
   private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);

   private CompactNumber() {
   }

   /**
    * @return the compact text of a value under a format, or null when it has none.
    */
   public static String format(Object value, Format format) {
      if(!supports(format)) {
         return null;
      }

      BigDecimal number = toDecimal(value, format != null);

      if(number == null || number.abs().compareTo(THOUSAND) < 0) {
         return null;
      }

      DecimalFormat decimal = format == null ? null : (DecimalFormat) format;
      RoundingMode mode = RoundingMode.HALF_UP;

      if(decimal instanceof ExtendedDecimalFormat &&
         ((ExtendedDecimalFormat) decimal).getRounding() != null)
      {
         mode = ((ExtendedDecimalFormat) decimal).getRounding();
      }

      BigDecimal abs = number.abs();
      int unit = abs.compareTo(BigDecimal.valueOf(1_000_000_000L)) >= 0 ? 2 :
         abs.compareTo(BigDecimal.valueOf(1_000_000L)) >= 0 ? 1 : 0;
      BigDecimal scaled;

      try {
         scaled = scale(number, unit, mode);

         while(scaled.abs().compareTo(THOUSAND) >= 0 && unit < UNITS.length - 1) {
            unit++;
            scaled = scale(number, unit, mode);
         }
      }
      catch(ArithmeticException ex) {
         // rounding is forbidden and the value is not exact at three digits
         return null;
      }

      DecimalFormatSymbols symbols = decimal == null ?
         DecimalFormatSymbols.getInstance(Locale.US) : decimal.getDecimalFormatSymbols();
      boolean grouping = decimal == null || decimal.isGroupingUsed();
      DecimalFormat digits = new DecimalFormat(grouping ? "#,##0.##" : "0.##", symbols);
      String text = digits.format(scaled.abs()) + UNITS[unit];
      boolean negative = number.signum() < 0;

      if(decimal == null) {
         return negative ? "-" + text : text;
      }

      return negative ? decimal.getNegativePrefix() + text + decimal.getNegativeSuffix() :
         decimal.getPositivePrefix() + text + decimal.getPositiveSuffix();
   }

   private static BigDecimal scale(BigDecimal number, int unit, RoundingMode mode) {
      return number.movePointLeft(3 * (unit + 1))
         .round(new MathContext(3, mode)).stripTrailingZeros();
   }

   private static boolean supports(Format format) {
      if(format == null) {
         return true;
      }

      if(!(format instanceof DecimalFormat) || ((DecimalFormat) format).getMultiplier() != 1) {
         return false;
      }

      if(format instanceof ExtendedDecimalFormat) {
         ExtendedDecimalFormat extended = (ExtendedDecimalFormat) format;
         return extended.getExtendedDataSymbol() == ' ' &&
            extended.getExtendedSymbols()[1].isEmpty();
      }

      return true;
   }

   private static BigDecimal toDecimal(Object value, boolean hasFormat) {
      if(value instanceof BigDecimal) {
         return (BigDecimal) value;
      }

      if(value instanceof BigInteger) {
         return new BigDecimal((BigInteger) value);
      }

      if(value instanceof Long || value instanceof Integer || value instanceof Short ||
         value instanceof Byte)
      {
         return BigDecimal.valueOf(((Number) value).longValue());
      }

      if(value instanceof Number) {
         return finite(((Number) value).doubleValue(),
                       value instanceof Float ? value.toString() : null);
      }

      if(value instanceof String && hasFormat) {
         try {
            return finite(Double.valueOf(((String) value).trim()), null);
         }
         catch(NumberFormatException ex) {
            return null;
         }
      }

      return null;
   }

   private static BigDecimal finite(double value, String exact) {
      if(Double.isNaN(value) || Double.isInfinite(value)) {
         return null;
      }

      return exact != null ? new BigDecimal(exact) : BigDecimal.valueOf(value);
   }
}
