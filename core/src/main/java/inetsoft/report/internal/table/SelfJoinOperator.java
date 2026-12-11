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
package inetsoft.report.internal.table;

import inetsoft.report.Comparer;
import inetsoft.uql.XConstants;
import inetsoft.uql.XTable;
import inetsoft.util.DataComparer;
import inetsoft.util.script.graal.ScriptTimeoutGuard;
import inetsoft.util.pojava.datetime.DateTime;
import inetsoft.util.stall.LockStallException;
import inetsoft.util.swap.SwapFileReadException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Serializable;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Date;

/**
 * Selft Join operator performs the evaluation task of one self-join operation.
 * Any self join operation MUST be one of the following join operations:<p>
 * <ul>
 * <li><code>INNER_JOIN</code></li>
 * <li><code>NOT_EQUAL_JOIN</code></li>
 * <li><code>GREATER_JOIN</code></li>
 * <li><code>GREATER_EQUAL_JOIN</code></li>
 * <li><code>LESS_JOIN</code></li>
 * <li><code>LESS_EQUAL_JOIN</code></li>
 * </ul>
 * <p>
 * In other words, of all the join operations, outer join operations like
 * <code>LEFT_JOIN<code> are disallowed.
 *
 * @version 8.0
 * @author InetSoft Technology Corp
 */
public final class SelfJoinOperator implements Serializable {
   /**
    * Constructor.
    * @param table the specified table.
    * @param col1 the specified left column.
    * @param op the specified operator.
    * @param col2 the specified column2.
    */
   public SelfJoinOperator(XTable table, int col1, int op, int col2) {
      super();

      if(op != XConstants.INNER_JOIN && op != XConstants.NOT_EQUAL_JOIN &&
         op != XConstants.GREATER_JOIN && op != XConstants.GREATER_EQUAL_JOIN &&
         op != XConstants.LESS_JOIN && op != XConstants.LESS_EQUAL_JOIN)
      {
         throw new RuntimeException("Unsupported join operation found: " + op);
      }

      if(col1 < 0 || col1 > table.getColCount()) {
         throw new RuntimeException("Invalid column found: " + col1);
      }

      if(col2 < 0 || col2 > table.getColCount()) {
         throw new RuntimeException("Invalid column found: " + col2);
      }

      if(col1 == col2) {
         throw new RuntimeException("Left and right columns are the same!");
      }

      this.table = table;
      this.col1 = col1;
      this.op = op;
      this.col2 = col2;

      initDataComparer();
   }

   /**
    * Initialize data comparer.
    */
   private void initDataComparer() {
      Comparer lcomp = null;
      Comparer rcomp = null;

      for(int i = table.getHeaderRowCount(); table.moreRows(i); i++) {
         Object obj = table.getObject(i, col1);

         if(obj != null) {
            lcomp = DataComparer.getDataComparer(obj.getClass());
            break;
         }
      }

      for(int i = table.getHeaderRowCount(); table.moreRows(i); i++) {
         Object obj = table.getObject(i, col2);

         if(obj != null) {
            rcomp = DataComparer.getDataComparer(obj.getClass());
            break;
         }
      }

      if(lcomp instanceof DataComparer.StringComparer && rcomp instanceof DataComparer.BooleanComparer ||
         lcomp instanceof DataComparer.BooleanComparer && rcomp instanceof DataComparer.StringComparer)
      {
         this.comp = DataComparer.STRING_COMPARER;
      }
      else if(lcomp != rcomp || lcomp == null || rcomp == null) {
         // the pair is decided per row by compareMixed(), a comparer that cannot compare the
         // values (IGNORED) never means a match (bug #82264)
         this.comp = DataComparer.DEFAULT_COMPARER;
      }
      else {
         this.comp = lcomp;
      }
   }

   /**
    * Get the table.
    * @return the table to perform operation on.
    */
   public XTable getTable() {
      return table;
   }

   /**
    * Get the left column.
    * @return the left column of the operation.
    */
   public int getLeftColumn() {
      return col1;
   }

   /**
    * Get the join operation.
    * @return the join operation.
    */
   public int getOp() {
      return op;
   }

   /**
    * Get the right column.
    * @return the right column of the operation.
    */
   public int getRightColumn() {
      return col2;
   }

   /**
    * Evalulate one row of the table.
    * @param row the specified row index.
    * @return <tt>true</tt> if ok, <tt>false</tt> otherwise.
    */
   public boolean evaluate(int row) {
      try {
         Object obj1 = table.getObject(row, col1);
         Object obj2 = table.getObject(row, col2);

         // keep in sync with sql
         if(obj1 == null || obj2 == null) {
            return false;
         }

         int result = comp.compare(obj1, obj2);

         if(result == DataComparer.IGNORED) {
            // the comparer cannot compare the two values, IGNORED is not a match for any
            // operator (bug #82264)
            Integer mixed = compareMixed(obj1, obj2);

            if(mixed == null) {
               return false;
            }

            result = mixed;
         }

         switch(op) {
            case XConstants.INNER_JOIN:
               return result == 0;
            case XConstants.NOT_EQUAL_JOIN:
               return result != 0;
            case XConstants.GREATER_JOIN:
               return result > 0;
            case XConstants.GREATER_EQUAL_JOIN:
               return result >= 0;
            case XConstants.LESS_JOIN:
               return result < 0;
            case XConstants.LESS_EQUAL_JOIN:
               return result <= 0;
         }

         return true;
      }
      catch(Exception ex) {
         // a lock stall or a lost swap file of the base is not an invalid value, dropping the
         // row would leave a partial join. join() fails the readers with it (bug #76967,
         // bug #77651)
         if(LockStallException.find(ex) != null || SwapFileReadException.find(ex) != null) {
            throw ex;
         }

         // nor is a stopped script of the base, a stopped cell has no value (bug #78134)
         ScriptTimeoutGuard.rethrowStop(ex);

         LOG.warn("Failed to evaluate row: " + row, ex);
         // ignore the invalid values
         return false;
      }
   }

   /**
    * Compare two non-null values of different (or unknown) types. A number and a string that
    * holds a number are compared as numbers (BigDecimal, as Condition and the sql pushdown
    * do), a date and a string that holds a date as dates.
    * @return the comparison result, or null if the values cannot be compared (no match).
    */
   private Integer compareMixed(Object obj1, Object obj2) {
      try {
         boolean num1 = obj1 instanceof Number;
         boolean num2 = obj2 instanceof Number;

         if(num1 && (num2 || obj2 instanceof String) ||
            obj1 instanceof String && num2)
         {
            BigDecimal n1 = toDecimal(obj1);
            BigDecimal n2 = toDecimal(obj2);
            return n1 == null || n2 == null ? null : n1.compareTo(n2);
         }

         if(obj1 instanceof Character && obj2 instanceof String ||
            obj1 instanceof String && obj2 instanceof Character)
         {
            return DataComparer.STRING_COMPARER.compare(obj1.toString(), obj2.toString());
         }

         if(obj1 instanceof Date && obj2 instanceof String) {
            Date d2 = toDate((String) obj2);
            return d2 == null ? null : Long.compare(((Date) obj1).getTime(), d2.getTime());
         }

         if(obj1 instanceof String && obj2 instanceof Date) {
            Date d1 = toDate((String) obj1);
            return d1 == null ? null : Long.compare(d1.getTime(), ((Date) obj2).getTime());
         }

         if(obj1.getClass() == obj2.getClass() && obj1 instanceof Comparable) {
            @SuppressWarnings("unchecked")
            int result = ((Comparable<Object>) obj1).compareTo(obj2);
            return result;
         }
      }
      catch(RuntimeException ex) {
         // not comparable, no match
      }

      if(!warned) {
         warned = true;
         LOG.warn("Data type does not match, the rows with values of type {} and {} are not " +
                  "joined", obj1.getClass().getName(), obj2.getClass().getName());
      }

      return null;
   }

   /**
    * Convert a number or a string to BigDecimal, null if it is not a finite number.
    */
   private static BigDecimal toDecimal(Object obj) {
      try {
         if(obj instanceof BigDecimal) {
            return (BigDecimal) obj;
         }

         if(obj instanceof BigInteger) {
            return new BigDecimal((BigInteger) obj);
         }

         if(obj instanceof Double || obj instanceof Float) {
            double d = ((Number) obj).doubleValue();
            return Double.isNaN(d) || Double.isInfinite(d) ? null : BigDecimal.valueOf(d);
         }

         if(obj instanceof Number) {
            return BigDecimal.valueOf(((Number) obj).longValue());
         }

         return new BigDecimal(obj.toString().trim());
      }
      catch(NumberFormatException ex) {
         return null;
      }
   }

   private static Date toDate(String str) {
      try {
         return DateTime.parse(str.trim()).toDate();
      }
      catch(RuntimeException ex) {
         return null;
      }
   }

   private XTable table;
   private int col1;
   private int op;
   private int col2;
   private Comparer comp;
   private boolean warned;

   private static final Logger LOG =
      LoggerFactory.getLogger(SelfJoinOperator.class);
}
