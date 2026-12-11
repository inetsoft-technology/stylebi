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
package inetsoft.report.script.formula;

import inetsoft.report.internal.FastDouble2String;
import inetsoft.uql.XTable;
import inetsoft.util.Tool;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;

/**
 * An interface for selecting rows.
 */
public abstract class RangeSelector {
   /**
    * Check if a row matches selection criterias.
    * @return one of the flag defined in RowSelector.
    */
   public abstract int match(XTable table, int row, int col);

   /**
    * This method should be used to compare group values.
    */
   protected boolean equalsGroup(Object obj1, Object obj2) {
      if(Tool.equals(obj1, obj2)) {
         return true;
      }

      if(obj1 instanceof Number && obj2 instanceof Number) {
         // Tool.equals already compared two whole-number types exactly; their double values
         // can be equal above 2^53 although the numbers differ
         if(isExactType(obj1) && isExactType(obj2)) {
            return false;
         }

         return ((Number) obj1).doubleValue() == ((Number) obj2).doubleValue();
      }

      if(obj1 instanceof Number && obj2 instanceof String) {
         return equalsNumber((String) obj2, (Number) obj1);
      }
      else if(obj2 instanceof Number && obj1 instanceof String) {
         return equalsNumber((String) obj1, (Number) obj2);
      }

      if(obj1 != null && obj2 != null) {
         return toGroupString(obj1).equals(toGroupString(obj2));
      }

      return false;
   }

   /**
    * This method should be used to compare a number string with a number.
    * @param obj1 the number string.
    * @param obj2 the number.
    */
   private boolean equalsNumber(String obj1, Number obj2) {
      // a whole number is compared exactly with an integer string, doubles lose the
      // difference above 2^53. A Double/Float keeps the double comparison, and any other
      // string (such as "1.0") is compared as doubles.
      if(isExactType(obj2)) {
         String str = obj1.trim();

         if(isAsciiInteger(str)) {
            if(isPrimitiveWhole(obj2)) {
               try {
                  return Long.parseLong(str) == obj2.longValue();
               }
               catch(NumberFormatException ex) {
                  // out of long range, never equal to a long
                  return false;
               }
            }

            BigInteger exact = exactInteger(obj2);

            if(exact != null) {
               return new BigInteger(str).equals(exact);
            }
         }
      }

      try {
         return Double.parseDouble(obj1) == obj2.doubleValue();
      }
      catch(Exception e) {
         return false;
      }
   }

   /**
    * Check if a number is of a whole-number type that Tool.equals compares exactly.
    */
   private static boolean isExactType(Object obj) {
      return obj instanceof Long || obj instanceof Integer || obj instanceof Short ||
         obj instanceof Byte || obj instanceof BigInteger || obj instanceof BigDecimal;
   }

   /**
    * Check if a number is a Long, Integer, Short or Byte.
    */
   private static boolean isPrimitiveWhole(Object obj) {
      return obj instanceof Long || obj instanceof Integer || obj instanceof Short ||
         obj instanceof Byte;
   }

   /**
    * Check if a string is an optional sign followed by one or more ASCII digits. Non-ASCII
    * digits (such as full-width ones) are rejected, as Double.parseDouble rejects them.
    */
   private static boolean isAsciiInteger(String str) {
      int len = str.length();
      int i = len > 0 && (str.charAt(0) == '+' || str.charAt(0) == '-') ? 1 : 0;

      if(i >= len) {
         return false;
      }

      for(; i < len; i++) {
         char c = str.charAt(i);

         if(c < '0' || c > '9') {
            return false;
         }
      }

      return true;
   }

   /**
    * Get the exact value of a whole number that is not a Double/Float and fits a long.
    * @return the value, or null if the number is floating, has a fraction or is out of range.
    */
   private static BigInteger exactInteger(Object obj) {
      BigInteger value;

      if(isPrimitiveWhole(obj)) {
         return BigInteger.valueOf(((Number) obj).longValue());
      }
      else if(obj instanceof BigInteger) {
         value = (BigInteger) obj;
      }
      else if(obj instanceof BigDecimal) {
         BigDecimal decimal = (BigDecimal) obj;

         if(decimal.signum() == 0) {
            return BigInteger.ZERO;
         }

         decimal = decimal.stripTrailingZeros();

         // a fraction, or more digits than a long holds
         if(decimal.scale() > 0 || decimal.precision() - decimal.scale() > 19) {
            return null;
         }

         value = decimal.toBigInteger();
      }
      else {
         return null;
      }

      return value.bitLength() <= 63 ? value : null;
   }

   public void setProcessCalc(boolean calc) {
      this.processCalc = calc;
   }

   /**
    * Convert an object to string for group qualifier comparison.
    */
   private static String toGroupString(Object obj) {
      if(obj == null) {
         return "";
      }
      else if(obj instanceof Double || obj instanceof Float) {
         return doubleFmt.double2String(((Number) obj).doubleValue());
      }

      return obj.toString();
   }

   // force string comparison
   static class TupleValues extends ArrayList {
      TupleValues() {
         this(false);
      }

      /**
       * @param keepNull true to add null as null, so that a null group stays apart from an
       *                 empty-string group. When false, null is added as "" (the crosstab
       *                 lookup relies on this, its null group label is an empty string).
       */
      TupleValues(boolean keepNull) {
         this.keepNull = keepNull;
      }

      @Override
      public boolean add(Object obj) {
         if(obj == null && keepNull) {
            return super.add(null);
         }

         if(obj instanceof Number) {
            // a whole number above 2^53 keys as its exact digits, as a double it would share
            // the key of a neighbor. A Double that large holds a whole number and
            // double2String prints its digits, so equal values still share the key.
            if(isPrimitiveWhole(obj)) {
               // per row/cell hot path, no allocation for ordinary values
               long value = ((Number) obj).longValue();

               if(value > MAX_EXACT_LONG || value < -MAX_EXACT_LONG) {
                  return super.add(Long.toString(value));
               }
            }
            else if(obj instanceof BigInteger || obj instanceof BigDecimal) {
               BigInteger exact = exactInteger(obj);

               if(exact != null && exact.abs().compareTo(MAX_EXACT_DOUBLE) > 0) {
                  return super.add(exact.toString());
               }
            }

            // a fractional number keys as its exact shortest decimal, double2String keeps only a
            // few decimals and distinct values would share the key (Bug #82972). A Float keys as
            // its own digits, its widened double would not match the same Double or typed text.
            double dvalue = ((Number) obj).doubleValue();

            if(isFraction(dvalue)) {
               return super.add(exactDecimal(obj instanceof Float ?
                  Float.toString((Float) obj) : Double.toString(dvalue)));
            }

            obj = dvalue;
         }

         obj = toGroupString(obj);
         return super.add(obj);
      }

      /**
       * Check if a value is finite and not a whole number. Whole numbers, NaN and infinity keep
       * the double2String key.
       */
      private static boolean isFraction(double value) {
         return Double.isFinite(value) && value != Math.rint(value);
      }

      /**
       * The plain text of a number without trailing zeros, e.g. "1.1" for "1.10" or "1.0E-10".
       */
      private static String exactDecimal(String number) {
         return new BigDecimal(number).stripTrailingZeros().toPlainString();
      }

      private final boolean keepNull;
   }

   static class SelectorKey {
      SelectorKey(XTable table, Set<String> groupKeys) {
         this(table, groupKeys, Collections.emptySet());
      }

      /**
       * @param blankMerged the groups that key a null as an empty string (Bug #82990).
       */
      SelectorKey(XTable table, Set<String> groupKeys, Set<String> blankMerged) {
         this.tableId = System.identityHashCode(table);
         this.groupKeys = new HashSet<>(groupKeys);
         this.blankMerged = blankMerged.isEmpty() ? Collections.emptySet()
            : new HashSet<>(blankMerged);
      }

      @Override
      public boolean equals(Object obj) {
         if(!(obj instanceof SelectorKey)) {
            return false;
         }

         SelectorKey other = (SelectorKey) obj;
         return tableId == other.tableId && groupKeys.equals(other.groupKeys) &&
            blankMerged.equals(other.blankMerged);
      }

      @Override
      public int hashCode() {
         return Objects.hash(tableId, groupKeys, blankMerged);
      }

      private final int tableId;
      private final Set<String> groupKeys;
      private final Set<String> blankMerged;
   }

   // 2^53, the largest whole number up to which every whole number is a distinct double
   private static final long MAX_EXACT_LONG = 1L << 53;
   private static final BigInteger MAX_EXACT_DOUBLE = BigInteger.valueOf(MAX_EXACT_LONG);
   protected boolean processCalc = false;
   private static FastDouble2String doubleFmt = new FastDouble2String(50);
}
