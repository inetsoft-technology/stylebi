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

import inetsoft.mv.fs.BlockFile;
import inetsoft.mv.util.SeekableInputStream;
import inetsoft.util.Tool;
import inetsoft.util.swap.XSwapUtil;
import inetsoft.util.swap.XSwapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.WritableByteChannel;
import java.util.Arrays;

/**
 *
 * @author InetSoft Technology
 * @version 11.1
 */
public class MVIntColumn extends DictDimIndex implements MVMeasureColumn {
   /**
    * Measure column for creating the column (in-memory).
    */
   public MVIntColumn(int size, Number min0, Number max0) {
      super(getBits(min0, max0));

      if(min0 != null) {
         // leave min as null value
         min = min0.intValue() - 1;
         hasMin = true;
      }

      if(max0 != null) {
         max = max0.intValue();
      }

      getSwapper().waitForMemory();
      dimbuf.setSize(size, true);
   }

   /**
    * Measure column for loading the data on demand.
    */
   public MVIntColumn(SeekableInputStream channel, long fpos, BlockFile file,
      int size, int bits)
   {
      super(bits);

      try {
         init(channel, fpos, file, false);
      }
      catch(IOException ex) {
         throw new RuntimeException(ex);
      }

      dimbuf.setSize(size, false);
   }

   /**
    * Set the number of items in the column.
    */
   @Override
   public void setRowCount(int rcnt) {
      int nkeys = dimbuf.getSize();

      if(nkeys == rcnt) {
         return;
      }
      else if(nkeys < rcnt) {
         throw new RuntimeException("Rows can only be reduced in MVIntColumn");
      }

      dimbuf.setSize(rcnt, true);
   }

   /**
    * Get the number of bits necessary for the range.
    */
   private static int getBits(Number min, Number max) {
      if(min == null) {
         return 32;
      }

      int maxV = max.intValue();
      int minV = min.intValue() - 1;

      return (int) Math.ceil(Math.log(maxV - minV + 1) / Math.log(2)) + 1;
   }

   /**
    * Get the column value as a dimention.
    */
   @Override
   public final long getDimValue(int idx) {
      double value = getValue(idx);

      if(value == Tool.NULL_DOUBLE) {
         return Tool.NULL_LONG;
      }

      return (long) value;
   }

   /**
    * Get the column value as a measure.
    */
   @Override
   public final double getMeasureValue(int idx) {
      return getValue(idx);
   }

   /**
    * Get the value at the specified index.
    */
   @Override
   public final double getValue(int idx) {
      int result = dimbuf.getValue(idx);
      accessed = getSwapper().cur;

      if(hasMin) {
         if(result == 0) {
            return Tool.NULL_DOUBLE;
         }
      }
      else if(result == Tool.NULL_INTEGER) {
         return Tool.NULL_DOUBLE;
      }

      return result + min;
   }

   /**
    * Set the value at the specified index.
    */
   @Override
   public void setValue(int idx, double value) {
      int val;

      if(value == Tool.NULL_DOUBLE) {
         val = hasMin ? 0 : Tool.NULL_INTEGER;
      }
      else {
         val = (int) (value - min);
      }

      dimbuf.setValue(idx, val);
   }

   /**
    * Get rows matching one of the value ('in' condition).
    * @param vals values to match.
    * @param not negate the condition.
    */
   @Override
   protected BitSet getRows(long[] vals, boolean not, boolean cnull) {
      long[] vals2 = new long[vals.length];
      int cnt = 0;

      for(int i = 0; i < vals.length; i++) {
         // a fractional member can never equal a whole number stored in this column
         if(isFractional(Double.longBitsToDouble(vals[i]))) {
            continue;
         }

         long val = getInternalValue(vals[i]);

         // a member outside the stored keys matches no row. It must be dropped, never narrowed
         // to an int (which wraps onto another key) or clamped (which matches an edge row)
         if(Double.longBitsToDouble(vals[i]) != Tool.NULL_DOUBLE && !isStoredKey(val)) {
            continue;
         }

         vals2[cnt++] = val;
      }

      if(cnt == 0) {
         // nothing can match, so 'not in' matches every non-null row (SQL drops null)
         return not ? super.getRows(Integer.MIN_VALUE, true, Integer.MIN_VALUE, true, cnull) :
            new BitSet();
      }

      if(cnt < vals2.length) {
         vals2 = Arrays.copyOf(vals2, cnt);
      }

      // if hasMin, the 0 corresponds to null as in dictionary
      return super.getRows(vals2, not, hasMin);
   }

   /**
    * Get the bit set for the specified range. A bound outside the stored keys is resolved here
    * by its side of the data, before any narrowing to an int: a lower bound above the data
    * leaves no rows and one below it is unbounded, and the other way around for an upper bound.
    * Null rows are never matched by such a bound.
    */
   @Override
   public BitSet getRows(long from, boolean fincluded, long to,
                         boolean tincluded, boolean cnull)
   {
      long lowest = getLowestKey();
      long highest = getHighestKey();
      boolean fractional = false;

      if(from == Integer.MIN_VALUE) {
         from = hasMin ? 1 : 0;
      }
      else if(Double.longBitsToDouble(from) == Tool.NULL_DOUBLE) {
         from = (int) getInternalValue(from);
      }
      else {
         double d = Double.longBitsToDouble(from);

         // a fractional lower bound: the first whole number it admits is its ceiling, inclusive
         if(isFractional(d)) {
            from = Double.doubleToLongBits(Math.ceil(d));
            fincluded = true;
            fractional = true;
         }

         long b = getInternalValue(from);

         if(b > highest) {
            return new BitSet();
         }
         else if(b < lowest) {
            from = lowest;
            fincluded = true;
         }
         else {
            from = b;
         }
      }

      if(to == Integer.MIN_VALUE) {
         to = Integer.MAX_VALUE;
      }
      else if(Double.longBitsToDouble(to) == Tool.NULL_DOUBLE) {
         to = (int) getInternalValue(to);
      }
      else {
         double d = Double.longBitsToDouble(to);

         // a fractional upper bound: the last whole number it admits is its floor, inclusive
         if(isFractional(d)) {
            to = Double.doubleToLongBits(Math.floor(d));
            tincluded = true;
            fractional = true;
         }

         long b = getInternalValue(to);

         if(b < lowest) {
            return new BitSet();
         }
         else if(b > highest) {
            to = Integer.MAX_VALUE;
            tincluded = true;
         }
         else {
            to = b;
         }
      }

      // e.g. between 2.2 and 2.8 holds no whole number
      if(fractional && from > to) {
         return new BitSet();
      }

      return super.getRows(from, fincluded, to, tincluded, cnull);
   }

   /**
    * Check if a value has a fractional part. NaN and infinities are not fractional.
    */
   private static boolean isFractional(double d) {
      return !Double.isNaN(d) && !Double.isInfinite(d) && d != Math.floor(d);
   }

   /**
    * Get the smallest key that holds a value (not null).
    */
   private long getLowestKey() {
      return hasMin ? 1 : Integer.MIN_VALUE + 1L;
   }

   /**
    * Get the largest key that holds a value.
    */
   private long getHighestKey() {
      return hasMin ? Math.max(1L, (long) max - min) : Integer.MAX_VALUE;
   }

   /**
    * Check if a key can hold a (non-null) value of this column.
    */
   private boolean isStoredKey(long key) {
      return key >= getLowestKey() && key <= getHighestKey();
   }

   /**
    * Get bit set for the like op.
    */
   @Override
   public BitSet getLikeOpRows(String op, long val, boolean not) {
      BitSet set = new BitSet();
      double dval = Double.longBitsToDouble(val);
      long lval = (long) dval;

      if(val == Tool.NULL_LONG) {
         return set;
      }

      String slval = lval + "";
      int nkeys = dimbuf.getSize();

      for(int i = 0; i < nkeys; i++) {
         double rval = getValue(i);

         if(rval == Tool.NULL_DOUBLE) {
            continue;
         }

         String srval = ((int) rval) + "";
         boolean found = not;

         switch(op) {
         case "STARTSWITH":
            if(srval.startsWith(slval)) {
               found = !found;
            }
            break;
         case "CONTAINS":
            if(srval.contains(slval)) {
               found = !found;
            }
            break;
         case "LIKE":
            // Bug #82376: a LIKE without a wildcard matches the whole value (as without MV),
            // not every value containing it. The value reaches the column as a number
            // (MVConditionListHandler converts it with the column type). A wildcard value such
            // as '2%' is not a number and matches no row (SubMV, bug #82491).
            if(rval == dval) {
               found = !found;
            }
            break;
         }

         if(found) {
            set.add(i);
         }
      }

      set.complete();

      return set;
   }

   /**
    * Get the value stored in the dimbuf.
    */
   private long getInternalValue(long value) {
      double val = Double.longBitsToDouble(value);

      if(val == Tool.NULL_DOUBLE) {
         return hasMin ? 0 : Tool.NULL_LONG;
      }
      else {
         return (long) val - min;
      }
   }

   /**
    * Read from channel.
    */
   @Override
   protected void read0(SeekableInputStream channel) throws Exception {
      super.read0(channel);

      ByteBuffer buf = ByteBuffer.allocate(9);
      channel.readFully(buf);
      XSwapUtil.flip(buf);

      min = buf.getInt();
      max = buf.getInt();
      hasMin = buf.get() == 1;
   }

   /**
    * Write to channel.
    */
   @Override
   public ByteBuffer write(WritableByteChannel channel, ByteBuffer sbuf)
         throws IOException
   {
      sbuf = super.write(channel, sbuf);
      ByteBuffer buf = ByteBuffer.allocate(9);

      buf.putInt(min);
      buf.putInt(max);
      buf.put((byte) (hasMin ? 1 : 0));
      XSwapUtil.flip(buf);

      while(buf.hasRemaining()) {
         channel.write(buf);
      }

      return sbuf;
   }

   /**
    * Get the data length of this dimension index.
    */
   @Override
   public int getLength() {
      return super.getLength() + 8 + 1;
   }

   /**
    * Get header length.
    */
   @Override
   public int getHeaderLength() {
      return super.getHeaderLength() + 9;
   }

   /**
    * Get the min value.
    */
   public Number min() {
      int minVal = min;

      if(hasMin) {
         minVal += 1;
      }

      return !hasMin && minVal == 0 ? null : Integer.valueOf(minVal);
   }

   /**
    * Get the max value.
    */
   public Number max() {
      return Integer.valueOf(max);
   }

   private int min;
   private int max;
   private boolean hasMin;

   private static final Logger LOG = LoggerFactory.getLogger(MVIntColumn.class);
}
