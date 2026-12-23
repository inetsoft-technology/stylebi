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
package inetsoft.uql.util.filereader;

import inetsoft.uql.schema.XSchema;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Merges the type of each value of a column of a delimited text file into one column type, so
 * that a column is typed from all the rows that were read and not from its first value only.
 * <ul>
 *    <li>An empty value is no evidence. A column with no evidence is a string.</li>
 *    <li>A string value makes the column a string.</li>
 *    <li>Integers and decimals make a double. Decimal scientific notation and
 *    [+-]Infinity count as doubles.</li>
 *    <li>Plain numbers mixed with numbers the runtime cannot read ($, grouping, parentheses)
 *    make a string (as CSVLoader, Bug #76203).</li>
 *    <li>Numbers mixed with dates or times, and times mixed with dates, make a string.</li>
 *    <li>Dates and date-times keep one format: formats are compared with the width of the
 *    numeric fields ignored, a format that is a prefix of another one seen is dropped, and of the
 *    rest the first one that extends the first value's format is kept (otherwise the first one).
 *    Values of another format fail that format and are parsed by the fallback at run time.</li>
 * </ul>
 */
final class ColumnTypeMerger {
   /**
    * Creates a merger for the specified number of columns.
    */
   ColumnTypeMerger(int columnCount) {
      columns = new Column[columnCount];

      for(int i = 0; i < columnCount; i++) {
         columns[i] = new Column();
      }
   }

   /**
    * Adds a value of a column. The value should already be trimmed (and unquoted). A
    * <tt>null</tt> or empty value gives no evidence.
    */
   void add(int column, String value) {
      if(column >= 0 && column < columns.length) {
         columns[column].add(value);
      }
   }

   /**
    * Checks if every column is already a string, so no more rows need to be read.
    */
   boolean isAllString() {
      for(Column column : columns) {
         if(!column.string) {
            return false;
         }
      }

      return true;
   }

   /**
    * Gets the merged type and format of a column.
    */
   TextUtil.TypeFormat getTypeFormat(int column) {
      return columns[column].getTypeFormat();
   }

   /**
    * Checks if a value that {@link TextUtil#getType} calls a string is a number the runtime
    * reads as a double (decimal scientific notation or Infinity).
    */
   static boolean isDoubleNotation(String value) {
      return SCIENTIFIC.matcher(value).matches() || INFINITY.matcher(value).matches();
   }

   /**
    * Checks if a value that {@link TextUtil#getType} calls a double is one the runtime cannot
    * convert to a number: a currency sign, a grouping separator or parentheses.
    */
   static boolean isDecoratedNumber(String value) {
      return value.indexOf('$') >= 0 || value.indexOf(',') >= 0 || value.indexOf('(') >= 0;
   }

   /**
    * Normalizes the width of the numeric fields of a date format, e.g. yyyy-MM-dd HH:mm and
    * yyyy-M-d H:mm are the same, since they parse the same values.
    */
   static String normalizeFormat(String format) {
      return format.replace("MM", "M").replace("dd", "d").replace("HH", "H").replace("KK", "K");
   }

   /**
    * Checks if the (normalized) format a is a strict prefix of b, ending at a field boundary
    * (e.g. M/d/yy is not a prefix of M/d/yyyy).
    */
   static boolean isStrictPrefix(String a, String b) {
      return b.length() > a.length() && b.startsWith(a) && !a.isEmpty() &&
         b.charAt(a.length()) != a.charAt(a.length() - 1);
   }

   /**
    * Checks if the format b is the format a with a milliseconds fraction after the seconds, e.g.
    * yyyy-MM-dd'T'HH:mm:ssXXX and yyyy-MM-dd'T'HH:mm:ss.SSSXXX. Producers such as Python's
    * isoformat() leave the fraction out of a value whose fraction is zero, so a column holds both,
    * and the fractional format reads the rows of both (XSelection pads a missing fraction).
    */
   static boolean isFractionVariant(String a, String b) {
      int idx = a.indexOf("ss");

      return idx >= 0 && !a.startsWith(".SSS", idx + 2) &&
         b.equals(a.substring(0, idx + 2) + ".SSS" + a.substring(idx + 2));
   }

   private static final class Column {
      void add(String value) {
         if(string || value == null || value.isEmpty()) {
            return;
         }

         TextUtil.TypeFormat typeFormat = TextUtil.getType(value);
         String type = typeFormat.getType();

         if(XSchema.STRING.equals(type) && isDoubleNotation(value)) {
            type = XSchema.DOUBLE;
         }

         if(XSchema.INTEGER.equals(type)) {
            numeric = true;
            plainNumber = true;
         }
         else if(XSchema.DOUBLE.equals(type)) {
            numeric = true;
            decimal = true;

            if(isDecoratedNumber(value)) {
               decoratedNumber = true;
            }
            else {
               plainNumber = true;
            }
         }
         else if(XSchema.DATE.equals(type) || XSchema.TIME_INSTANT.equals(type)) {
            date = true;
            timeInstant = timeInstant || XSchema.TIME_INSTANT.equals(type);
            addFormat(typeFormat.getFormat());
         }
         else if(XSchema.TIME.equals(type)) {
            time = true;
            addFormat(typeFormat.getFormat());
         }
         else {
            setString();
            return;
         }

         if(numeric && (date || time) || date && time || plainNumber && decoratedNumber) {
            setString();
         }
      }

      private void addFormat(String format) {
         if(format == null) {
            return;
         }

         String normalized = normalizeFormat(format);

         if(firstFormat == null) {
            firstFormat = normalized;
         }

         formats.putIfAbsent(normalized, format);
      }

      private void setString() {
         string = true;
         formats.clear();
      }

      TextUtil.TypeFormat getTypeFormat() {
         if(string) {
            return new TextUtil.TypeFormat(XSchema.STRING);
         }

         if(date || time) {
            String type = time ? XSchema.TIME : timeInstant ? XSchema.TIME_INSTANT : XSchema.DATE;
            return new TextUtil.TypeFormat(type, getFormat());
         }

         if(numeric) {
            return new TextUtil.TypeFormat(decimal ? XSchema.DOUBLE : XSchema.INTEGER);
         }

         // no evidence (all empty, short rows or no data row)
         return new TextUtil.TypeFormat(XSchema.STRING);
      }

      /**
       * Chooses the format of a date or time column.
       */
      private String getFormat() {
         String kept = null;

         for(String format : formats.keySet()) {
            boolean maximal = true;

            for(String other : formats.keySet()) {
               if(isStrictPrefix(format, other) || isFractionVariant(format, other)) {
                  maximal = false;
                  break;
               }
            }

            if(!maximal) {
               continue;
            }

            if(firstFormat != null &&
               (firstFormat.equals(format) || isStrictPrefix(firstFormat, format) ||
                isFractionVariant(firstFormat, format)))
            {
               kept = format;
               break;
            }

            if(kept == null) {
               kept = format;
            }
         }

         return kept == null ? null : formats.get(kept);
      }

      private boolean string;
      private boolean numeric;
      private boolean decimal;
      private boolean plainNumber;
      private boolean decoratedNumber;
      private boolean date;
      private boolean timeInstant;
      private boolean time;
      private String firstFormat;
      private final Map<String, String> formats = new LinkedHashMap<>();
   }

   private final Column[] columns;
   private static final Pattern SCIENTIFIC =
      Pattern.compile("^[+-]?(\\d+(\\.\\d*)?|\\.\\d+)[eE][+-]?\\d+$");
   private static final Pattern INFINITY = Pattern.compile("^[+-]?Infinity$");
}
