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
package inetsoft.mv.data;


import inetsoft.util.Tool;

import java.sql.Time;
import java.sql.Timestamp;
import java.util.Comparator;

/**
 * Row2, extends Row, use groups2 instead groups. It is used to store
 * row data in Object form instead of dimension (index) and measure (double).
 *
 * @author InetSoft Technology
 * @since  11.4
 */
public class MVRow2 extends MVRow {
    /**
    * Create an instance of row.
    */
   public MVRow2() {
      super();
   }

   /**
    * Create an instance of row.
    */
   public MVRow2(Object[] groups, double[] aggregates) {
      super(null, aggregates);
      this.groups2 = groups;
   }

   /**
    * Create an instance of row.
    */
   public MVRow2(Object[] groups, Object[] aggregates) {
      this.groups2 = groups;
      this.aggregates2 = aggregates;
   }

   /**
    * Check if equals another object.
    */
   public boolean equals(Object obj) {
      if(!(obj instanceof MVRow2)) {
         return false;
      }

      MVRow2 row = (MVRow2) obj;

      for(int i = groups2.length - 1; i >= 0; i--) {
         if(!Tool.equals(groups2[i], row.groups2[i])) {
            return false;
         }
      }

      return true;
   }

   /**
    * Get the hash code value.
    */
   public int hashCode() {
      if(hash == 0) {
         hash = 1;

         for(Object elem : groups2) {
            if(elem != null) {
               hash ^= elem.hashCode() + 0x9e3779b9 + (hash << 6) + (hash >> 2);
            }
         }
      }

      return hash;
   }

   /**
    * Add measure values.
    */
   public void add(Object[] objs) {
      if(infos != null) {
         for(FormulaInfo info : infos) {
            info.addValue(objs);
         }
      }
   }

   /**
    * Clone this row.
    */
   @Override
   public Object clone() {
      try {
         return super.clone();
      }
      catch(Exception ex) {
         // ignore it
      }

      return null;
   }

   /**
    * Get the string representation.
    */
   public String toString() {
      StringBuilder sb = new StringBuilder("Row2[");

      for(int i = 0; i < groups2.length; i++) {
         if(i > 0) {
            sb.append(',');
         }

         sb.append(groups2[i]);
      }

      if(aggregates2 != null) {
         sb.append(": ");

         for(int i = 0; i < aggregates2.length; i++) {
            if(i > 0) {
               sb.append(',');
            }

            sb.append(aggregates2[i]);
         }
      }

      if(infos != null) {
         sb.append(": ");

         for(int i = 0; i < infos.length; i++) {
            if(i > 0) {
               sb.append(',');
            }

            sb.append(infos[i] + "=" + getObject(i));
         }
      }

      sb.append(']');
      return sb.toString();
   }

   /**
    * Get the object values in the row.
    */
   Object[] getObjects(int ccnt, int dcnt, int mcnt, int[] dictIdxes,
                       Class[] types, boolean[] intcols, boolean[] tscols)

   {
      Object[] objs = new Object[ccnt];

      for(int j = 0; j < dcnt; j++) {
         if(dictIdxes[j] == -1) {
            objs[j] = getValueFromDim(types[j], intcols[j], tscols[j], (Long) groups2[j]);
         }
         else {
            objs[j] = groups2[j];
         }
      }

      // have measure? impossible detail
      if(mcnt > 0) {
         Object[] arr = new Object[mcnt];
         getObject(arr, mcnt);

         for(int j = 0; j < mcnt; j++) {
            if(arr[j] instanceof Number) {
               if(dictIdxes[j + dcnt] == -1) {
                  arr[j] = getValueFromMeasure(
                     types[j + dcnt], ((Number) arr[j]).doubleValue(), false);
               }
            }
         }

         System.arraycopy(arr, 0, objs, dcnt, mcnt);
      }

      return objs;
   }

   /**
    * Get the real value from the dim (indexed) value.
    */
   private Object getValueFromDim(Class type, boolean intcol, boolean tscol, long dim) {
      if(intcol) {
         return dim == Tool.NULL_LONG ? null : dim;
      }

      double val = Double.longBitsToDouble(dim);
      return getValueFromMeasure(type, val, tscol);
   }

   /**
    * Get the real value from the dim (indexed) value.
    */
   private Object getValueFromMeasure(Class type, double val, boolean tscol) {
      // @by davyc, see my comment in MVDoubleColumn.getDimValue
      if(val == Tool.NULL_DOUBLE) {
         return null;
      }

      if(type == Double.class) {
         return val;
      }
      else if(type == Timestamp.class || tscol) {
         return new Timestamp((long) val);
      }
      else if(type == Time.class) {
         return new Time((long) val);
      }
      else if(type == java.sql.Date.class) {
         return new java.sql.Date((long) val);
      }
      else if(type == java.util.Date.class) {
         return new java.util.Date((long) val);
      }
      else if(type != null && Number.class.isAssignableFrom(type)) {
         // should keep the correct type. (50301)
         if(type == Float.class) {
            // a float is stored as its shortest decimal double (Bug #83426); hand a Float back
            // so the item equals the value the selection list rebuilds from the declared type.
            // A value that is not the stored form of a float (e.g. an integer cell of a
            // Float-declared column) stays a Double.
            if(Double.isNaN(val)) {
               return Float.NaN;
            }

            float fval = Float.parseFloat(Double.toString(val));

            if(Double.parseDouble(Float.toString(fval)) == val || (double) fval == val) {
               return fval;
            }

            return val;
         }
         else if(type == Integer.class) {
            return (int) val;
         }
         else if(type == Long.class) {
            return (long) val;
         }
         else if(type == Short.class) {
            return (short) val;
         }
         else if(type == Byte.class) {
            return (byte) val;
         }
      }

      return val;
   }

   /**
    * Compare this row with another row.
    */
   public static class RowComparator implements Comparator<MVRow> {
      public RowComparator(boolean[] orders) {
         this(orders, null);
      }

      /**
       * @param orders  the ascending flag of each group.
       * @param bitKeys true for the groups whose (Long) value is a
       *                <code>Double.doubleToLongBits</code> key, may be null.
       */
      public RowComparator(boolean[] orders, boolean[] bitKeys) {
         this(orders, bitKeys, null);
      }

      /**
       * @param foldGroups true for the groups whose string values that differ only by case are
       *                   the same group (Bug #84772), may be null.
       */
      public RowComparator(boolean[] orders, boolean[] bitKeys, boolean[] foldGroups) {
         this.orders = orders;
         this.bitKeys = bitKeys;
         this.foldGroups = foldGroups;
      }

      /**
       * Keep the case sensitive smallest spelling of each folding group when two rows that
       * compare equal are merged, so the group value doesn't depend on the order the blocks
       * arrive in.
       *
       * @param row   the merged row, its group values may be replaced.
       * @param other the row merged into it.
       */
      public void keepRepresentative(MVRow2 row, MVRow2 other) {
         for(int i = 0; foldGroups != null && i < foldGroups.length; i++) {
            if(foldGroups[i] && Tool.compare(other.groups2[i], row.groups2[i], true, true) < 0) {
               row.groups2[i] = other.groups2[i];
            }
         }
      }

      private boolean isFold(int i) {
         return foldGroups != null && i < foldGroups.length && foldGroups[i];
      }

      @Override
      public int compare(MVRow brow1, MVRow brow2) {
         MVRow2 row1 = (MVRow2) brow1;
         MVRow2 row2 = (MVRow2) brow2;
         int gcnt = row1.groups2.length;

         for(int i = 0; i < gcnt; i++) {
            Object g1 = row1.groups2[i];
            Object g2 = row2.groups2[i];

            // the raw key of a double-based column must be ordered by its numeric value
            if(bitKeys != null && i < bitKeys.length && bitKeys[i] &&
               g1 instanceof Long && g2 instanceof Long)
            {
               g1 = MVRow.sortKey((Long) g1);
               g2 = MVRow.sortKey((Long) g2);
            }

            long rc;

            if(isFold(i)) {
               // values that differ only by case are the same group (Bug #84772)
               if(g1 instanceof Character) {
                  g1 = g1.toString();
               }

               if(g2 instanceof Character) {
                  g2 = g2.toString();
               }

               rc = Tool.compare(g1, g2, false, true);
            }
            else {
               // follow the same case sensitivity as the non-MV sort (string.compare.casesensitive)
               rc = Tool.compare(g1, g2, Tool.isCaseSensitive(), true);

               // the group keeps case (e.g. a column of a case sensitive database): values that
               // differ only by case are distinct groups, keep the order total
               if(rc == 0) {
                  rc = Tool.compare(g1, g2, true, true);
               }
            }

            if(rc != 0) {
               // make sure the result is not out of integer bounds
               rc = rc > 0 ? 1 : -1;
               return (int) (orders[i] ? rc : -rc);
            }
         }

         return 0;
      }

      private boolean[] orders;
      private boolean[] bitKeys;
      private boolean[] foldGroups;
   }

   Object[] groups2;
   Object[] aggregates2;
}
