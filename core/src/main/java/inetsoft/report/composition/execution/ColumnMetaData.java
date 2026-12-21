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
package inetsoft.report.composition.execution;

import inetsoft.report.filter.ImmutableDefaultComparer;
import inetsoft.report.internal.Util;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.internal.SelectionMap;
import inetsoft.uql.viewsheet.internal.SelectionSet;
import inetsoft.util.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Serializable;
import java.util.*;

/**
 * This class holds a unique list of items of a column, and maintain the
 * association of each item to the items on other lists.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
class ColumnMetaData implements Cloneable, Serializable {
   /**
    * Get column distinct values.
    */
   public List<Object> getValues() {
      return items;
   }

   /**
    * Get the value at the specified position.
    */
   public Object getValue(int idx) {
      return items.get(idx);
   }

   /**
    * Get the number of values in this column.
    */
   public int getValueCount() {
      return items.size();
   }

   /**
    * Set the column type.
    * @param type a type defined in Tool.
    */
   public void setType(String type) {
      this.type = type;
   }

   /**
    * Get the column type.
    */
   public String getType() {
      return type;
   }

   /**
    * Set the index of this column in the meta data tuple.
    */
   public void setIndex(int index) {
      this.index = index;
   }

   /**
    * Get the index of this column in the meta data tuple.
    */
   public int getIndex() {
      return index;
   }

   /**
    * Add an item to the list. If the item already exists, the item is not added
    * and the item index is returned. Null values are discarded and not added
    * to the list.
    * @param val item value.
    * @return item index or -1 if the item is not added.
    */
   public int addValue(Object val) {
      if("".equals(val)) {
         val = null;
         emptyString = true;
      }

      if(val != null) {
         if(val.equals(pval)) { // optimization
            return pidx;
         }

         pval = val;

         if(mixedType) {
            // don't perform type conversion for mixed type
         }
         else if(fval != null && !val.getClass().equals(fval.getClass()) &&
            isExactMix(fval, val))
         {
            // a double column keeps a whole number above 2^53 as an exact BigDecimal next to
            // the Doubles, converting it to the type of the first value would merge 2^53+1
            // into 2^53 (83027)
         }
         else if(fval != null && !val.getClass().equals(fval.getClass()) && largeNumber &&
            fval instanceof Number && val instanceof Number)
         {
            // the column holds a whole number of 2^53 or more, which is a BigDecimal that a
            // double holds exactly (2^53) as well as one it does not (2^53+1). Enlarging the
            // stored values to Double for the next small Double would merge the two (83027).
            // The items are keyed by the normalized value, so the types can stay mixed.
         }
         else if(fval != null && !val.getClass().equals(fval.getClass())) {
            String ntype = Tool.getDataType(val);

            // allow integer and boolean to be treated as same. this was the
            // logic before the mixedType support. only 0/1 integers are merged with
            // booleans, any other value would be changed (e.g. 23 to true, false to 0)
            if(dataType.equals(XSchema.BOOLEAN) && isZeroOrOne(val)) {
               val = (Integer) val != 0;
            }
            else if(dataType.equals(XSchema.INTEGER) && val instanceof Boolean &&
               isZeroOrOneColumn())
            {
               val = val == Boolean.TRUE ? 1 : 0;
            }
            else if(dataType.equals(XSchema.BOOLEAN) || val instanceof Boolean ||
               XSchema.isNumericType(dataType) && !XSchema.isNumericType(ntype) ||
               XSchema.isDateType(dataType) && !XSchema.isDateType(ntype) ||
               XSchema.STRING.equals(dataType) && !XSchema.STRING.equals(ntype))
            {
               mixedType = true;
            }
            else if(Util.needEnlargeNumberType(fval.getClass(), val.getClass())) {
               enlargeNumberType(val);
            }
            else {
               val = Tool.getData(dataType, val);
            }
         }
      }

      if(isLargeWhole(val)) {
         largeNumber = true;
      }

      Integer idx = infomap.get(val);

      if(idx == null) {
         idx = items.size();
         infomap.put(val, idx);
         items.add(val);
         strmap = null;
         foldedOrder = null;
      }

      if(fval == null && val != null) {
         fval = val;
         dataType = Tool.getDataType(fval);
      }

      int result = idx;

      if(val != null) {
         pidx = result;
      }

      return result;
   }

   /**
    * Check if the value is an integer 0 or 1, which may be merged with a boolean.
    */
   private static boolean isZeroOrOne(Object val) {
      return val instanceof Integer && ((Integer) val == 0 || (Integer) val == 1);
   }

   /**
    * Check if all the values added so far are integer 0 or 1.
    */
   private boolean isZeroOrOneColumn() {
      for(Object item : items) {
         if(item != null && !isZeroOrOne(item)) {
            return false;
         }
      }

      return true;
   }

   private void enlargeNumberType(Object val) {
      dataType = Tool.getDataType(val);
      fval = val;
      SelectionMap ninfomap = new SelectionMap();

      for(Object key : infomap.keySet()) {
         int value = infomap.getInt(key);
         Object nkey = Tool.getData(dataType, key);
         ninfomap.put(nkey, value);
         items.remove(value);
         items.add(value, nkey);
      }

      infomap = ninfomap;
      strmap = null;
      foldedOrder = null;
   }

   /**
    * Check if the value is a Long, BigInteger or BigDecimal whole number of 2^53 or more, or
    * a fraction with 16 or more integer digits that a double does not hold exactly (84769).
    */
   private static boolean isLargeWhole(Object val) {
      java.math.BigDecimal big;

      if(val instanceof Long) {
         big = java.math.BigDecimal.valueOf((Long) val);
      }
      else if(val instanceof java.math.BigInteger) {
         big = new java.math.BigDecimal((java.math.BigInteger) val);
      }
      else if(val instanceof java.math.BigDecimal) {
         big = (java.math.BigDecimal) val;
      }
      else {
         return false;
      }

      if(big.precision() - big.scale() < 16) {
         return false;
      }

      // a fraction that a double does not hold exactly is an exact key too (84769)
      if(big.stripTrailingZeros().scale() > 0) {
         return SelectionSet.isExactLargeIntegral(big);
      }

      return big.abs().compareTo(java.math.BigDecimal.valueOf(1L << 53)) >= 0;
   }

   /**
    * Check if one of two numbers of different types is an exact whole number above 2^53 or an exact
    * fraction that a double cannot hold (84769).
    */
   private static boolean isExactMix(Object fval, Object val) {
      return fval instanceof Number && val instanceof Number &&
         (SelectionSet.isExactLargeIntegral(val) || SelectionSet.isExactLargeIntegral(fval));
   }

   /**
    * Check if an empty string was added, which is kept as the null item.
    */
   public boolean hasEmptyString() {
      return emptyString;
   }

   /**
    * Get the index of the value in the column value list.
    */
   public int getValueIndex(Object val) {
      // a mixed type column keeps the values unconverted
      if(mixedType && val != null) {
         Integer info = infomap.get(val);

         if(info != null) {
            return info;
         }

         // a selected value usually arrives as its string (the selection list value), which
         // converting to the first value's type would miss or turn into another value
         info = getStringIndexMap().get(Tool.getDataString(val));

         if(info != null) {
            return info;
         }
      }

      if(val != null && fval != null && !val.getClass().equals(fval.getClass()) &&
         !SelectionSet.isExactLargeIntegral(val))
      {
         val = Tool.getData(dataType, val);
      }

      Integer info = infomap.get(val);
      return (info == null) ? -1 : info;
   }

   /**
    * Get the indexes of all the string items that a string condition with the case insensitive
    * rule (<tt>string.compare.casesensitive=false</tt>) treats as equal to the value, e.g. 'abc'
    * and 'ABC'. The items are compared with the comparer the condition uses
    * ({@link ImmutableDefaultComparer}), so the result follows the configured collator and
    * locale. The items are ordered by that comparer once, on first use, and searched for the
    * range of equal items (83527).
    * @param val the selected value.
    * @return the indexes of the items equal to the value, or null if the value is not a
    * non-empty string or the column is not a plain string column (the exact index applies).
    */
   public int[] getCaseInsensitiveIndexes(Object val) {
      if(!(val instanceof String) || ((String) val).isEmpty() || mixedType ||
         !(fval instanceof String))
      {
         return null;
      }

      @SuppressWarnings("unchecked")
      Comparator<Object> comp = ImmutableDefaultComparer.getInstance(false);
      int[] order = foldedOrder;

      if(order == null) {
         List<Integer> list = new ArrayList<>();

         for(int i = 0; i < items.size(); i++) {
            if(items.get(i) instanceof String) {
               list.add(i);
            }
         }

         list.sort((a, b) -> comp.compare(items.get(a), items.get(b)));
         order = list.stream().mapToInt(Integer::intValue).toArray();
         foldedOrder = order;
      }

      // the first position that is not less than the value
      int lo = 0;
      int hi = order.length;

      while(lo < hi) {
         int mid = (lo + hi) >>> 1;

         if(comp.compare(items.get(order[mid]), val) < 0) {
            lo = mid + 1;
         }
         else {
            hi = mid;
         }
      }

      int end = lo;

      while(end < order.length && comp.compare(items.get(order[end]), val) == 0) {
         end++;
      }

      return Arrays.copyOfRange(order, lo, end);
   }

   /**
    * Get the map from the string of each value (as the selection list shows it) to its index.
    */
   private Map<String, Integer> getStringIndexMap() {
      Map<String, Integer> map = strmap;

      if(map == null) {
         map = new HashMap<>();

         for(int i = 0; i < items.size(); i++) {
            Object item = items.get(i);

            if(item != null) {
               map.putIfAbsent(Tool.getDataString(item), i);
            }
         }

         strmap = map;
      }

      return map;
   }

   /**
    * Dispose the column metadata.
    */
   public void dispose() {
      items.clear();
      infomap.clear();
      strmap = null;
      foldedOrder = null;
   }

   /**
    * Make a copy of this object.
    */
   @Override
   public Object clone() {
      try {
         ColumnMetaData obj = (ColumnMetaData) super.clone();

         obj.items = (ArrayList<Object>) items.clone();
         obj.infomap = (SelectionMap) infomap.clone();
         obj.strmap = null;
         obj.foldedOrder = null;

         return obj;
      }
      catch(Exception ex) {
         LOG.error("Failed to clone column meta data", ex);
      }

      return null;
   }

   private ArrayList<Object> items = new ArrayList<>(); // column distinct values
   private boolean emptyString = false; // true if an empty string was added as the null item
   private SelectionMap infomap = new SelectionMap(); // item value -> Integer (index)
   private String type = Tool.STRING;
   private int index = 0; // column index in the original table
   private boolean largeNumber = false; // true if a large exact number was added
   private transient Object fval = null; // current value on the list
   private transient String dataType = null; // current value type
   private transient Object pval = null; // previous value
   private transient int pidx = 0; // previous value index
   private transient boolean mixedType = false;
   // value string -> index, built on use for a mixed type column, reset when the items change
   private transient volatile Map<String, Integer> strmap = null;
   // indexes of the string items ordered by the case insensitive comparer, built on use and
   // reset when the items change (83527)
   private transient volatile int[] foldedOrder = null;

   private static final Logger LOG = LoggerFactory.getLogger(ColumnMetaData.class);
}
