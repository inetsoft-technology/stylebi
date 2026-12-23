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
package inetsoft.uql.table;

import inetsoft.sree.SreeEnv;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.Tool;
import inetsoft.util.swap.*;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.util.function.UnaryOperator;

/**
 * XBDDoubleColumn, maintains the meta information and data of one big decimal
 * table column. One big integer value will be converted to one double value.
 * Note that this conversion can lose information. The scale information will
 * be maintained using XFormatInfo in XTable.
 *
 * @version 9.1
 * @author InetSoft Technology Corp
 */
public final class XBDDoubleColumn extends AbstractTableColumn {
   /**
    * Convert a big decimal value to double value.
    * @param bd the specified big decimal value.
    * @return the associated double value.
    */
   private static double toDouble(BigDecimal bd) {
      int scale = bd.scale();
      BigInteger bi = bd.unscaledValue();

      // longValue() wraps when the unscaled value does not fit in 64 bits
      if(bi.bitLength() >= 64 || scale <= -10 || scale >= 10) {
         return bd.doubleValue();
      }

      // bug #84769: the unscaled long of a fraction with 16 or more integer digits is above 2^53
      // and rounds before the division, the value is converted once. A value with a shorter
      // integer part (99999999.99999999) keeps its previous conversion.
      if(scale > 0 && bd.precision() - scale >= 16) {
         return bd.doubleValue();
      }

      long val = bi.longValue();

      if(scale == 0) {
         return val;
      }

      return scale > 0 ? val / SCALE_ARRAY[scale] : val * SCALE_ARRAY[-scale];
   }

   /**
    * Check if this column should be used for big decimal.
    */
   public static boolean isRecommended() {
      return recommended;
   }

   /**
    * Get the table column creator.
    * @return the table column creator.
    */
   public static XTableColumnCreator getCreator() {
      return new XTableColumnCreator() {
         @Override
         public XTableColumn createColumn(char isize, char size) {
            return new XBDDoubleColumn(isize, size);
         }

         @Override
         public Class getColType() {
            return Double.class;
         }
      };
   }

   /**
    * Create an instance of <tt>XBDDoubleColumn</tt>.
    * @param isize the specified initial size.
    * @param size the specified max size.
    */
   public XBDDoubleColumn(char isize, char size) {
      super();

      this.size = size;
      this.pos = 0;
      this.arr = new double[isize];
   }

   /**
    * Get the table column creator.
    * @return the table column creator.
    */
   @Override
   public XTableColumnCreator getCreator0() {
      return getCreator();
   }

   /**
    * Get the data type.
    * @return the data type.
    */
   @Override
   public String getType() {
      return XSchema.DOUBLE;
   }

   /**
    * Check if data is stored as primitive value.
    * @return <tt>true</tt> if data is stored as primitive value,
    * <tt>false</tt> otherwise.
    */
   @Override
   public boolean isPrimitive() {
      return true;
   }

   /**
    * Get the capacity of this table column.
    * @return the capacity of this table column.
    */
   @Override
   public int capacity() {
      return size;
   }

   /**
    * Ensure capacity.
    */
   private void ensureCapacity() {
      if(pos == arr.length) {
         int nsize = Math.min((int) (arr.length * 1.5), size);
         double[] oarr = arr;
         double[] narr = new double[nsize];
         System.arraycopy(oarr, 0, narr, 0, oarr.length);
         arr = narr;
      }
   }

   /**
    * Add an object.
    * @param obj the specified object.
    * @return the preferred table column.
    */
   @Override
   public XTableColumn addObject(Object obj) {
      ensureCapacity();

      if(obj == null) {
         arr[pos++] = Tool.NULL_DOUBLE;
      }
      else {
         BigDecimal bd = Tool.convertToBigDecimal(obj);

         // an integral value above 2^53 that a double can not hold would be rounded, so
         // neighbouring ids merge (bug #82378). keep such a column as exact BigDecimal objects.
         if(!isDoubleExact(bd)) {
            return toObjectColumn(bd);
         }

         if(lflag) {
            lflag = bd.scale() == 0;
         }

         scale = Math.max(scale, bd.scale());
         arr[pos++] = toDouble(bd);
      }

      return null;
   }

   /**
    * Check if a value can be stored as a double without losing digits. Only an integral value
    * of 2^53 or more (in absolute value), and a fraction with 16 or more integer digits that a
    * double does not hold exactly (84769), are checked, other values keep the existing (possibly
    * rounded) conversion.
    * <p>
    * 2^53 itself is not stored as a double either: it is also the rounding of 2^53+1, so a
    * double 2^53 would compare equal to a Long 2^53+1 in an in-memory condition (bug #83522).
    * An integral value of 2^53 or more is never stored as a double, even when a double holds it
    * exactly (2^60): a double is shown by its shortest digits (1152921504606847000), and a
    * block of the same column that holds a neighbour as an exact object would return a different
    * class for it, so one value could be two group keys.
    */
   private static boolean isDoubleExact(BigDecimal bd) {
      // up to 15 integer digits are always below 2^53
      if(bd.precision() - bd.scale() <= 15) {
         return true;
      }

      // bug #84769: a fraction with 16 or more integer digits is stored as a double only if the
      // double holds it exactly, else 9007199254740991.5, ...992.5 and ...994.5 would merge into
      // the neighbouring doubles. A fraction with fewer integer digits keeps the conversion.
      if(bd.stripTrailingZeros().scale() > 0) {
         double dval = bd.doubleValue();

         // beyond the double range keeps the double form, as SelectionSet does
         return Double.isInfinite(dval) || new BigDecimal(dval).compareTo(bd) == 0;
      }

      return bd.abs().compareTo(MAX_EXACT) < 0;
   }

   /**
    * Create an object column that holds the values added so far, plus the specified value.
    * <p>
    * A value a double holds exactly keeps the class the other (double) blocks of the same
    * table column return for it (Double, or Long for a whole-number column), so a value that
    * occurs both before and after the switch is one group key, not two (a Double 2 and a
    * BigDecimal 2.00 are different keys). Only a whole number a double can not hold stays an
    * exact BigDecimal (bug #82378).
    */
   private XTableColumn toObjectColumn(BigDecimal bd) {
      XTableColumnCreator creator = XObjectColumn.getCreator();
      // do not let the object column switch back to a double column on the first BigDecimal
      creator.setDynamic(false);
      XTableColumn column = creator.createColumn((char) Math.min(size, pos + 16), size);
      XObjectColumn ocolumn = (XObjectColumn) column;
      ocolumn.setNormalizer(new ExactValueNormalizer(lflag));

      for(int i = 0; i < pos; i++) {
         // the value the double block returns for the row, it was verified exact when added
         column.addObject(isNull(i) ? null : getObject(i));
      }

      column.addObject(bd);
      return column;
   }

   /**
    * Convert a big decimal added to a rebuilt object column to the class a double block of the
    * same column returns for it, unless a double can not hold it.
    */
   private static final class ExactValueNormalizer implements UnaryOperator<Object> {
      ExactValueNormalizer(boolean lflag) {
         this.lflag = lflag;
      }

      @Override
      public Object apply(Object obj) {
         if(!(obj instanceof BigDecimal)) {
            return obj;
         }

         BigDecimal bd = (BigDecimal) obj;

         if(!isDoubleExact(bd)) {
            return bd;
         }

         double val = toDouble(bd);

         // The flag is fixed when the column is rebuilt, the rows already stored follow it. A
         // whole value then stays a long even after a fractional one arrives, so 7 never
         // becomes both 7L and 7.0. A long that does not fit would saturate, keep the double.
         boolean whole = bd.stripTrailingZeros().scale() <= 0;
         return lflag && whole && Math.abs(val) < 9.2e18 ? (Object) (long) val : (Object) val;
      }

      private final boolean lflag;
   }

   /**
    * Get the object value in one row.
    * @param r the specified row index.
    * @return the object value in the specified row.
    */
   @Override
   public Object getObject(int r) {
      if(isNull(r)) {
         return null;
      }
      else if(lflag) {
         double[] arr = access();
         return (long) arr[r];
      }

      double[] arr = access();
      return arr[r];
   }

   /**
    * Check if the value in one row is null.
    * @param r the specified row index.
    * @return <tt>true</tt> if null, <tt>false</tt> otherwise.
    */
   @Override
   public boolean isNull(int r) {
      double[] arr = access();
      return arr[r] == Tool.NULL_DOUBLE;
   }

   /**
    * Get the double value in one row.
    * @param r the specified row index.
    * @return the double value in the specified row.
    */
   @Override
   public double getDouble(int r) {
      double[] arr = access();
      return arr[r];
   }

   /**
    * Get the float value in one row.
    * @param r the specified row index.
    * @return the float value in the specified row.
    */
   @Override
   public float getFloat(int r) {
      double[] arr = access();
      return (float) arr[r];
   }

   /**
    * Get the long value in one row.
    * @param r the specified row index.
    * @return the long value in the specified row.
    */
   @Override
   public long getLong(int r) {
      double[] arr = access();
      return (lflag && isNull(r)) ? Tool.NULL_LONG : (long) arr[r];
   }

   /**
    * Get the int value in one row.
    * @param r the specified row index.
    * @return the int value in the specified row.
    */
   @Override
   public int getInt(int r) {
      double[] arr = access();
      return (int) arr[r];
   }

   /**
    * Get the short value in one row.
    * @param r the specified row index.
    * @return the short value in the specified row.
    */
   @Override
   public short getShort(int r) {
      double[] arr = access();
      return (short) arr[r];
   }

   /**
    * Get the byte value in one row.
    * @param r the specified row index.
    * @return the byte value in the specified row.
    */
   @Override
   public byte getByte(int r) {
      double[] arr = access();
      return (byte) arr[r];
   }

   /**
    * Get the boolean value in one row.
    * @param r the specified row index.
    * @return the boolean value in the specified row.
    */
   @Override
   public boolean getBoolean(int r) {
      double[] arr = access();
      return arr[r] != 0;
   }

   /**
    * Check if the table column is in valid state.
    * @return <tt>true</tt> if in valid state, <tt>false</tt> otherwise.
    */
   @Override
   public boolean isValid() {
      return arr != null;
   }

   /**
    * Check if is serializable.
    * @return <tt>true</tt> if serializable, <tt>false</tt> otherwise.
    */
   @Override
   public boolean isSerializable() {
      return true;
   }

   @Override
   public void copyFromBuffer(ByteBuffer buf) {
      double[] arr = new double[pos];
      buf.asDoubleBuffer().get(arr);
      this.arr = arr;
   }

   @Override
   public ByteBuffer copyToBuffer() {
      ByteBuffer buf = ByteBufferPool.getByteBuffer(pos * 8);
      buf.asDoubleBuffer().put(arr, 0, pos);
      XSwapUtil.limit(buf, pos * 8);
      return buf;
   }

   /**
    * Dispose the serializable.
    */
   @Override
   public void dispose() {
      arr = null;
   }

   /**
    * Complete this table column.
    */
   @Override
   public void complete() {
      return;
   }

   /**
    * Check if the column is long type.
    */
   public boolean isLong() {
      return lflag;
   }

   /**
    * Set long flag.
    */
   public void setLong(boolean flag) {
      this.lflag = flag;
   }

   /**
    * Load the array. It should never be null.
    */
   private final double[] access() {
      double[] arr = this.arr;

      if(arr == null) {
         // waitForMemory outside of synchornized block to avoid deadlock
         XSwapper.getSwapper().waitForMemory();

         synchronized(this) {
            arr = this.arr;

            if(arr == null) {
               load();
               arr = this.arr;
            }
         }
      }

      return arr;
   }

   @Override
   public synchronized void invalidate() {
      this.arr = null;
   }

   @Override
   public int getInMemoryLength() {
      return access().length;
   }

   private static final double[] SCALE_ARRAY = new double[] {1.0, 10.0, 100.0,
      1000.0, 10000.0, 100000.0, 1000000.0, 10000000.0, 100000000.0,
      1000000000.0};
   private static final BigDecimal MAX_EXACT = new BigDecimal(9007199254740992L);
   private static boolean recommended;

   static {
      recommended = "true".equals(
         SreeEnv.getProperty("bigDecimal.as.double"));
   }

   private double[] arr;
   private char size;
   private boolean lflag = false;
   private int scale = 0;
}
