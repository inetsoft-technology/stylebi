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
package inetsoft.uql.viewsheet;

import inetsoft.graph.internal.GTool;
import inetsoft.uql.*;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.CoreTool;
import inetsoft.util.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;

import java.io.PrintWriter;
import java.math.*;
import java.text.DateFormat;
import java.text.Format;
import java.util.*;
import java.util.stream.Collectors;

/**
 * TimeSliderVSAssembly represents one time slider assembly contained in a
 * <tt>Viewsheet</tt>.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
public class TimeSliderVSAssembly extends AbstractSelectionVSAssembly
   implements TitledVSAssembly, StateSelectionListVSAssembly, MaxModeSupportAssembly
{
   /**
    * Label year format.
    */
   public static final String LABEL_YEAR_PATTERN = "yyyy";
   /**
    * Label month format.
    */
   public static final String LABEL_MONTH_PATTERN = "yyyy MMM";
   /**
    * Label day format.
    */
   public static final String LABEL_DAY_PATTERN = "yyyy-MM-dd";
   /**
    * Label hour format.
    */
   public static final String LABEL_HOUR_PATTERN = "yyyy-MM-dd HH";
   /**
    * Label minute format.
    */
   public static final String LABEL_MINUTE_PATTERN = "yyyy-MM-dd HH:mm";
   /**
    * Label hour time format.
    */
   public static final String LABEL_HOUR_OF_DAY_PATTERN = "HH";
   /**
    * Label minute time format.
    */
   public static final String LABEL_MINUTE_OF_DAY_PATTERN = "HH:mm";
   /**
    * Value year format.
    */
   public static final ThreadLocal<DateFormat> VALUE_YEAR_FORMAT = Tool.yearFmt;
   /**
    * Value month format.
    */
   public static final ThreadLocal<DateFormat> VALUE_MONTH_FORMAT = Tool.monthFmt;
   /**
    * Value day format.
    */
   public static final ThreadLocal<DateFormat> VALUE_DAY_FORMAT = Tool.dayFmt;
   /**
    * Value hour format.
    */
   public static final ThreadLocal<DateFormat> VALUE_HOUR_FORMAT = Tool.timeInstantFmt;
   /**
    * Value minute format.
    */
   public static final ThreadLocal<DateFormat> VALUE_MINUTE_FORMAT = Tool.timeInstantFmt;
   /**
    * Value hour time format.
    */
   public static final ThreadLocal<DateFormat> VALUE_HOUR_OF_DAY_FORMAT = Tool.timeFmt;
   /**
    * Value minute time format.
    */
   public static final ThreadLocal<DateFormat> VALUE_MINUTE_OF_DAY_FORMAT = Tool.timeFmt;

   /**
    * Get the preferred ticks number.
    * @return double array contains ticks value.
    */
   public static double[] getPreferredTicks(double mind, double maxd,
                                            int tickNo, boolean excludeRight,
                                            boolean islog, double inc) {
      ArrayList<Double> ticks = new ArrayList<>();

      if(islog) {
         double omind = mind;
         double omaxd = maxd;
         int base = TimeSliderVSAssembly.getLogIncrment(mind, maxd);
         int more = (int) (10 - TimeSliderVSAssembly.log(maxd - mind, base));
         double start = (more > 1) ? 1 / Math.pow(2, more) : 1;
         mind = roundToPow(mind, base, false);
         double nmaxd = roundToPow(maxd, base, true);

         // enlarge the max to fit exclude the right value usage
         if(excludeRight && nmaxd <= maxd) {
            nmaxd = nmaxd < 0 ? nmaxd / base : nmaxd * base;
         }

         maxd = nmaxd;

         // favor zero as min
         if(mind > 0 && mind < start) {
            mind = 0;
         }

         if(mind == Double.NEGATIVE_INFINITY ||
            maxd == Double.POSITIVE_INFINITY)
         {
            throw new RuntimeException("The range exceed the maximum for min: "
               + omind + ", max:" + omaxd);
         }

         for(double n = mind; n <= maxd; ) {
            ticks.add(n);

            if(n < 0 && maxd > 0 && n > -0.1) {
               n = 0;
            }

            if(n == 0) {
               n = start;
            }
            else {
               n = (n < 0) ? n / base : n * base;
            }
         }
      }
      else {
         double len0 = inc == 0 ? 0 : (maxd - mind) / inc;

         // ignore 6.0000000000001
         if(!GTool.isInteger(len0)) {
            len0 = Math.ceil(len0);
         }
         else {
            len0 = excludeRight ? Math.round(len0) + 1 : Math.round(len0);
         }

         len0 = len0 + 1;
         int len = (int) len0;
         String str = Tool.toString(inc);
         int dot = str.indexOf('.');
         int dp = str.length() - dot - 1;
         // bug #82645: an integral increment ("1", "1000") has no '.', and scaling an
         // integral grid by 10^length only loses precision (123456789012999.98)
         double factor = isWhole(inc) && isWhole(mind) ? 1 : Math.pow(10, dp);
         BigInteger binc0 = roundToBigInteger(inc * factor);
         double mind0 = mind * factor;
         double inc0 = binc0.doubleValue();

         for(int i = 0; i < len; i++) {
            BigDecimal val = createBigDecimal(mind0 + inc0 * i);
            ticks.add(val.doubleValue() / factor);
         }
      }

      double[] result = new double[ticks.size()];

      for(int i = 0; i < result.length; i++) {
         result[i] = ticks.get(i);
      }

      if(result.length <= 2) {
         result = new double[] {mind, maxd};
      }

      return result;
   }

   /**
    * Get the linear ticks of an integral range with an integral increment, computed exactly
    * (bug #82645: a double can't hold every long above 2^53). The same grid as
    * {@link #getPreferredTicks(double, double, int, boolean, boolean, double)}.
    * @throws ArithmeticException if the range overflows a long.
    */
   public static long[] getPreferredTicks(long min, long max, boolean excludeRight, long inc) {
      if(inc <= 0) {
         throw new IllegalArgumentException("Increment must be positive: " + inc);
      }

      long span = Math.subtractExact(max, min);
      long len = span / inc;

      if(span % inc != 0) {
         len++;
      }
      else if(excludeRight) {
         len++;
      }

      len++;

      if(len <= 2) {
         return new long[] { min, max };
      }

      if(len > Integer.MAX_VALUE - 8) {
         throw new ArithmeticException("Too many ticks: " + len);
      }

      long[] ticks = new long[(int) len];

      for(int i = 0; i < ticks.length; i++) {
         ticks[i] = Math.addExact(min, Math.multiplyExact(inc, (long) i));
      }

      return ticks;
   }

   /**
    * Check if a number is a finite whole number.
    */
   private static boolean isWhole(double val) {
      return !Double.isInfinite(val) && val == Math.rint(val);
   }

   /**
    * Find an increment to produce nice numbers on a number scale.
    */
   public static double[] getNiceNumbers(double mind, double maxd, int tickNo) {
      double[] nums = GTool.getNiceNumbers(mind, maxd, Double.NaN,
                                           Double.NaN, tickNo, false);

      // bug #82645: for a narrow range at a high magnitude (1e14+1 .. 1e14+5) GTool's
      // candidates overflow (long) (min / inc) and one collapses to min == max outside the
      // data. GTool is shared with chart axes, so only the slider falls back here.
      if(mind < maxd && !isNiceRange(nums, mind, maxd)) {
         nums = getFallbackNiceNumbers(mind, maxd, tickNo);
      }

      if(nums[0] == nums[1] && mind == maxd) {
         nums[0] = mind;
         nums[1] = maxd;
      }

      // modified the inc to make the tick number close to expectation
      double multiple = (((nums[1] - nums[0]) / nums[2]) / tickNo);

      if(multiple <= 0 || Double.isNaN(multiple)) {
         return nums;
      }

      int pow = (int) TimeSliderVSAssembly.log(multiple, 10);

      if(multiple > 8) {
         nums[2] = nums[2] * 10 * Math.pow(10, pow);
      }
      else if(multiple > 2) {
         nums[2] = nums[2] * 2 * Math.pow(10, pow);
      }
      else if(multiple < 0.125) {
         nums[2] = nums[2] / 10 * Math.pow(10, pow);
      }
      else {
         String str = Tool.toString(nums[2]);
         int dot = str.indexOf('.');
         int dp = str.length() - dot - 1;
         double factor = Math.pow(10, dp);
         BigInteger size = roundToBigInteger(nums[2] * factor);
         int mod5 = size.mod(BigInteger.valueOf(5)).intValue();
         int mod3 = size.mod(BigInteger.valueOf(3)).intValue();
         BigDecimal power = createBigDecimal(Math.pow(10, pow));
         BigDecimal dsize = createBigDecimal(size);

         if(mod5 == 0 && multiple <= 0.2) {
            nums[2] = dsize.divide(createBigDecimal(5 * factor)).
               multiply(power).doubleValue();
         }
         else if(mod3 == 0 && multiple * 3 < 1) {
            nums[2] = dsize.divide(createBigDecimal(3 * factor)).
               multiply(power).doubleValue();
         }
         else {
            // make sure the ticks contains max value
            int couple = (int) Math.pow(2,
               Math.ceil(TimeSliderVSAssembly.log(1 / multiple, 2)));
            nums[2] = dsize.divide(createBigDecimal(couple * factor)).
               multiply(power).doubleValue();
         }
      }

      return nums;
   }

   /**
    * Check if nice numbers (min, max, increment) are a usable grid for [mind, maxd].
    */
   private static boolean isNiceRange(double[] nums, double mind, double maxd) {
      if(nums == null || nums.length < 3 || !Double.isFinite(nums[0]) ||
         !Double.isFinite(nums[1]) || !(nums[2] > 0) || Double.isInfinite(nums[2]))
      {
         return false;
      }

      double tolerance = (maxd - mind) * 1e-6;
      return nums[0] < nums[1] && nums[0] <= mind + tolerance && nums[1] >= maxd - tolerance;
   }

   /**
    * Nice numbers with a 1, 2 or 5 * 10^n increment, aligned to the increment.
    */
   private static double[] getFallbackNiceNumbers(double mind, double maxd, int tickNo) {
      int count = tickNo > 0 ? tickNo : 10;
      double raw = (maxd - mind) / count;
      int exp = (int) Math.floor(Math.log10(raw));
      double ratio = raw / Math.pow(10, exp);
      int digit = ratio <= 1 ? 1 : ratio <= 2 ? 2 : ratio <= 5 ? 5 : 10;
      double inc = BigDecimal.valueOf(digit).scaleByPowerOfTen(exp).doubleValue();
      double min = Math.floor(mind / inc) * inc;
      double max = Math.ceil(maxd / inc) * inc;

      return new double[] { Math.min(min, mind), Math.max(max, maxd), inc };
   }

   /**
    * Round a scaled decimal (e.g. 0.57 * 100 = 56.99999999999999) to the nearest integer.
    * Truncating it would shorten the step (56 instead of 57), so the ticks would stop below
    * the max (Bug #78073).
    */
   private static BigInteger roundToBigInteger(double val) {
      return BigDecimal.valueOf(val).setScale(0, RoundingMode.HALF_UP).toBigInteger();
   }

   /**
    * Create one big decimal from the given double value.
    */
   private static BigDecimal createBigDecimal(double val) {
      return BigDecimal.valueOf(val);
   }

   /**
    * Create one big integer from the given big integer.
    * Precision will be set to 10.
    */
   private static BigDecimal createBigDecimal(BigInteger bi) {
      MathContext context = new MathContext(10);
      return new BigDecimal(bi, context);
   }

   /**
    * Round value to the power of the base.
    */
   public static double roundToPow(double v, double base, boolean ceil) {
      if(v == 0) {
         return 0;
      }

      int sign = 1;

      if(v < 0) {
         v = -v;
         sign = -1;
         ceil = !ceil;
      }

      v = TimeSliderVSAssembly.log(v, base);
      v = ceil ? Math.ceil(v) : Math.floor(v);
      return sign * Math.pow(base, v);
   }

   /**
    * Get the best log increment base value.
    */
   public static int getLogIncrment(double mind, double maxd) {
      int[] incs = {10, 5, 2};
      int inc = 10;

      // find a multiple to get at least 10 ticks
      for(int value : incs) {
         inc = value;

         if(log(maxd - mind, inc) >= 10) {
            break;
         }
      }

      return inc;
   }

   /**
    * Log value of specified base.
    */
   public static double log(double v, double base) {
      return Math.log(v) / Math.log(base);
   }

   /**
    * Constructor.
    */
   public TimeSliderVSAssembly() {
      super();
   }

   /**
    * Constructor.
    */
   public TimeSliderVSAssembly(Viewsheet vs, String name) {
      super(vs, name);
   }

   /**
    * Create assembly info.
    * @return the associated assembly info.
    */
   @Override
   protected VSAssemblyInfo createInfo() {
      return new TimeSliderVSAssemblyInfo();
   }

   /**
    * Get the type.
    * @return the type of the assembly.
    */
   @Override
   public int getAssemblyType() {
      return Viewsheet.TIME_SLIDER_ASSET;
   }

   /**
    * Get the name of the target table.
    * @return the name of the target table.
    */
   @Override
   public String getTableName() {
      return getTimeSliderInfo().getTableName();
   }

   /**
    * Set the name of the target table.
    * @param table the specified name of the target table.
    */
   @Override
   public void setTableName(String table) {
      getTimeSliderInfo().setTableName(table);
   }

   /**
    * Get the time information. This is either a SingleTimeInfo or a
    * CompositeTimeInfo, depending on whether slider is bound to one or
    * multiple columns respectively.
    * @return the time information.
    */
   public TimeInfo getTimeInfo() {
      return getTimeSliderInfo().getTimeInfo();
   }

   /**
    * Set the time information.
    * @param info time information.
    */
   public void setTimeInfo(TimeInfo info) {
      getTimeSliderInfo().setTimeInfo(info);
   }

   /**
    * Get the current position.
    * @return the current position.
    */
   public int getCurrentPos() {
      return getTimeSliderInfo().getCurrentPos();
   }

   /**
    * Get the total length.
    * @return the total length.
    */
   public int getTotalLength() {
      return getTimeSliderInfo().getTotalLength();
   }

   /**
    * Check if the runtime numbers are in log scale.
    */
   public boolean isLogScale() {
      return getTimeSliderInfo().isLogScale();
   }

   /**
    * Check if the design time numbers are in log scale.
    */
   public boolean getLogScaleValue() {
      return getTimeSliderInfo().getLogScaleValue();
   }

   /**
    * Set if the design time numbers are in log scale. Log scale is only applied
    * to numeric values.
    */
   public void setLogScaleValue(boolean log) {
      getTimeSliderInfo().setLogScaleValue(log);
   }

   /**
    * If it shows current value label at runtime.
    * @return it shows current.
    */
   public boolean isCurrentVisible() {
      return getTimeSliderInfo().isCurrentVisible();
   }

   /**
    * If it shows current value label at desing time.
    * @return it shows current.
    */
   public boolean getCurrentVisibleValue() {
      return getTimeSliderInfo().getCurrentVisibleValue();
   }

   /**
    * Set if it shows current value label at design time.
    * @param current if it shows current.
    */
   public void setCurrentVisibleValue(boolean current) {
      getTimeSliderInfo().setCurrentVisibleValue(current);
   }

   /**
    * If it shows maximum value label at runtime.
    * @return it shows max.
    */
   public boolean isMaxVisible() {
      return getTimeSliderInfo().isMaxVisible();
   }

   /**
    * If it shows maximum value label at design time.
    * @return it shows max.
    */
   public boolean getMaxVisibleValue() {
      return getTimeSliderInfo().getMaxVisibleValue();
   }

   /**
    * Set if it shows maximum value label at design time.
    * @param max if it shows max.
    */
   public void setMaxVisibleValue(boolean max) {
      getTimeSliderInfo().setMaxVisibleValue(max);
   }

   /**
    * If it shows minimum value label at runtime.
    * @return it shows min.
    */
   public boolean isMinVisible() {
      return getTimeSliderInfo().isMinVisible();
   }

   /**
    * If it shows minimum value label at design time.
    * @return it shows min.
    */
   public boolean getMinVisibleValue() {
      return getTimeSliderInfo().getMinVisibleValue();
   }

   /**
    * Set if it shows minimum value label at design time.
    * @param min if it shows min.
    */
   public void setMinVisibleValue(boolean min) {
      getTimeSliderInfo().setMinVisibleValue(min);
   }

   /**
    * If the tick is visible at runtime.
    * @return visibility of ticks.
    */
   public boolean isTickVisible() {
      return getTimeSliderInfo().isTickVisible();
   }

   /**
    * If the tick is visible at design time.
    * @return visibility of ticks.
    */
   public boolean getTickVisibleValue() {
      return getTimeSliderInfo().getTickVisibleValue();
   }

   /**
    * Set the visibility of ticks at design time.
    * @param visible the visibility of ticks.
    */
   public void setTickVisibleValue(boolean visible) {
      getTimeSliderInfo().setTickVisibleValue(visible);
   }

   /**
    * If the tick label is visible at runtime.
    * @return visibility of min value.
    */
   public boolean isLabelVisible() {
      return getTimeSliderInfo().isLabelVisible();
   }

   /**
    * If the tick label is visible at design time.
    * @return visibility of min value.
    */
   public boolean getLabelVisibleValue() {
      return getTimeSliderInfo().getLabelVisibleValue();
   }

   /**
    * Set the visibility of tick labels at .
    * @param visible the visibility of tick labels.
    */
   public void setLabelVisibleValue(boolean visible) {
      getTimeSliderInfo().setLabelVisibleValue(visible);
   }

   /**
    * Get the group title.
    * @return the title of the checkbox assembly.
    */
   @Override
   public String getTitle() {
      return getTimeSliderInfo().getTitle();
   }

   /**
    * Get the group title value.
    * @return the title value of the checkbox assembly.
    */
   @Override
   public String getTitleValue() {
      return getTimeSliderInfo().getTitleValue();
   }

   /**
    * Set the group title value.
    * @param value the specified group title.
    */
   @Override
   public void setTitleValue(String value) {
      getTimeSliderInfo().setTitleValue(value);
   }

   /**
    * Get time slider assembly info.
    * @return the time slider assembly info.
    */
   public TimeSliderVSAssemblyInfo getTimeSliderInfo() {
      return (TimeSliderVSAssemblyInfo) getInfo();
   }

   @Override
   public MaxModeSupportAssemblyInfo getMaxModeInfo() {
      return getTimeSliderInfo();
   }

   /**
    * Get the selection.
    * @param map the container contains the selection of this selection
    * viewsheet assembly.
    * @return <tt>true</tt> if duplicated, <tt>false</tt> otherwise.
    */
   @Override
   public boolean getSelection(Map<String, Map<String, Collection<Object>>> map, boolean applied) {
      if(!isEnabled() || !hasActiveSelection()) {
         return false;
      }

      final Vector<Object> rangeConditions = new Vector<>();
      rangeConditions.add(RangeCondition.from(this));
      final String rangeSelectionKey = RANGE + VSUtil.getSelectionKey(getDataRefs());

      for(String tableName : getTableNames()) {
         final Map<String, Collection<Object>> tableSelections =
            map.computeIfAbsent(tableName, k -> new HashMap<>());

         tableSelections.computeIfAbsent(rangeSelectionKey, k -> new Vector<>())
            .addAll(rangeConditions);
      }

      return false;
   }

   public boolean hasActiveSelection() {
      final SelectionList slist = getStateSelectionList();
      final SelectionList vlist = getSelectionList();
      final int sCount = slist == null ? -1 : slist.getSelectionValueCount();
      final int vCount = vlist == null ? -1 : vlist.getSelectionValueCount();
      boolean active = sCount > 0 && vCount > 0 && sCount != vCount;

      if(active && !isUpperInclusive()) {
         final SelectionValue vLastValue = vlist.getSelectionValue(vCount - 1);
         final SelectionValue sLastValue = slist.getSelectionValue(sCount - 1);

         if(vLastValue instanceof SelectionValue.UpperExclusiveEndValue &&
            !(sLastValue instanceof SelectionValue.UpperExclusiveEndValue))
         {
            active = sCount != vCount - 1;
         }
      }

      return active;
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public ConditionList getConditionList() {
      TimeInfo info = getTimeInfo();

      if(info instanceof SingleTimeInfo) {
         return getConditionList(
            new DataRef[] { ((SingleTimeInfo) info).getDataRef() });
      }
      else {
         return getConditionList(((CompositeTimeInfo) info).getDataRefs());
      }
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public ConditionList getConditionList(DataRef[] dataRefs) {
      return getConditionList(dataRefs, false);
   }

   public ConditionList getConditionList(DataRef[] dataRefs, boolean shareFilter) {
      if(!isEnabled() || !hasActiveSelection() && !shareFilter) {
         return null;
      }

      // If refs has a null, defer to older condition list strategy.
      if(Arrays.stream(dataRefs).anyMatch(Objects::isNull)) {
         return getCompositeConditionList(dataRefs);
      }
      else {
         return RangeCondition.from(this, dataRefs).createConditionList();
      }
   }

   /**
    * Parse the date string.
    * @param unit the specified unit.
    * @return the parsed date value.
    */
   private static Date parseDate(String val, int unit) {
      try {
         if(unit == TimeInfo.YEAR) {
            return VALUE_YEAR_FORMAT.get().parse(val);
         }
         else if(unit == TimeInfo.MONTH) {
            return VALUE_MONTH_FORMAT.get().parse(val);
         }
         else if(unit == TimeInfo.DAY) {
            return VALUE_DAY_FORMAT.get().parse(val);
         }
         else if(unit == TimeInfo.HOUR) {
            return VALUE_HOUR_FORMAT.get().parse(val);
         }
         else if(unit == TimeInfo.MINUTE) {
            return VALUE_MINUTE_FORMAT.get().parse(val);
         }
         else if(unit == TimeInfo.HOUR_OF_DAY) {
            return VALUE_HOUR_OF_DAY_FORMAT.get().parse(val);
         }
         else if(unit == TimeInfo.MINUTE_OF_DAY) {
            return VALUE_MINUTE_OF_DAY_FORMAT.get().parse(val);
         }
      }
      catch(Exception ex) {
         LOG.debug("Failed to parse date: " + val, ex);
      }

      return null;
   }

   /**
    * Get the selection value string of a double tick of a number slider (bug #82941). A tick
    * of 2^53 or more within the long range is written as the double's exact decimal (e.g.
    * "8386540684481380352", not the shortest "8386540684481380000"), so the exact bound
    * parsed from it (see parseNumber) equals the tick and the rows on it. Other ticks keep
    * their shortest string. The label is not affected.
    * @param tick the tick.
    * @return the value string.
    */
   public static String getTickValue(double tick) {
      if(Math.abs(tick) >= 9007199254740992.0 && tick >= -9223372036854775808.0 &&
         tick < 9223372036854775808.0)
      {
         return new BigDecimal(tick).toPlainString();
      }

      return Tool.toString(tick);
   }

   /**
    * Map the state values of a number slider that were written before bug #82941 to the
    * view's tick strings. A double tick of 2^53 or more in the long range used to be written
    * as its shortest string (e.g. "8386540684481380000") and is now its exact decimal
    * ("8386540684481380352", see getTickValue). A state saved before that (e.g. a bookmark
    * applied to a running viewsheet) would match no tick by string, so the slider would lose
    * its position. Such a value is replaced by the tick string it stands for, only when it
    * matches no view value as is and that tick string is in the view list; so an exact long
    * tick (Long.toString) and every value that already matches are kept.
    * @return the list itself, or a copy with the old values replaced.
    */
   private SelectionList normalizeOldTickValues(SelectionList list, SelectionList vlist) {
      TimeInfo info = getTimeInfo();

      if(!(info instanceof SingleTimeInfo) ||
         ((SingleTimeInfo) info).getRangeType() != TimeInfo.NUMBER)
      {
         return list;
      }

      Set<String> values = null;
      SelectionList result = list;

      for(int j = 0; j < list.getSelectionValueCount(); j++) {
         SelectionValue sval = list.getSelectionValue(j);
         String tick = getOldTickValue(sval.getValue());

         if(tick == null) {
            continue;
         }

         if(values == null) {
            values = new HashSet<>();

            for(int i = 0; i < vlist.getSelectionValueCount(); i++) {
               values.add(vlist.getSelectionValue(i).getValue());
            }
         }

         if(values.contains(sval.getValue()) || !values.contains(tick)) {
            continue;
         }

         if(result == list) {
            result = (SelectionList) list.clone();
         }

         SelectionValue nval = (SelectionValue) sval.clone();
         nval.setValue(tick);
         result.setSelectionValue(j, nval);
      }

      return result;
   }

   /**
    * Get the current tick string of a value written as the shortest string of a double tick
    * before bug #82941, or null if the value is not such a string or is written the same way
    * now.
    */
   static String getOldTickValue(String val) {
      if(val == null) {
         return null;
      }

      try {
         double d = Double.parseDouble(val);

         if(Double.isNaN(d) || Double.isInfinite(d) || !Tool.toString(d).equals(val)) {
            return null;
         }

         String tick = getTickValue(d);
         return tick.equals(val) ? null : tick;
      }
      catch(NumberFormatException ex) {
         return null;
      }
   }

   /**
    * Parse a string into number.
    */
   private Number parseNumber(String val) {
      try {
         // bug #82645: a long column's bound compares exactly (in memory and as a sql
         // parameter) only as a Long; a double can't hold every long above 2^53
         if(isLongColumn()) {
            Long lval = toExactLong(val);

            if(lval != null) {
               return lval;
            }
         }

         // bug #82941: a whole number of 2^53 or more (e.g. a tick of a DECIMAL(19,0) column)
         // is kept as an exact BigDecimal, even when a double holds it: a DOUBLE sql parameter
         // makes MySQL/SQL Server compare a DECIMAL column in double precision, where 2^53 and
         // 2^53 + 1 are equal. This is exact on either tick grid: an exact long tick is written
         // as Long.toString, and a double tick in the long range as the double's exact decimal
         // (getTickValue), so the BigDecimal equals the tick. Fractional and smaller values
         // stay a Double. So does a value beyond the long range: only double ticks are there,
         // written as their shortest string (e.g. "50000000000000000000000" for 5e22, not its
         // exact value), and the Double is the tick itself. It also keeps a bound of 1e38 or
         // more from becoming a decimal parameter wider than SQL Server's decimal(38).
         Double dval = Double.valueOf(val);

         if(!dval.isInfinite() && !dval.isNaN() && Math.abs(dval) >= 9007199254740992.0) {
            try {
               BigDecimal bd = new BigDecimal(val.trim());

               if(bd.stripTrailingZeros().scale() <= 0 &&
                  bd.compareTo(LONG_MIN_DECIMAL) >= 0 && bd.compareTo(LONG_MAX_DECIMAL) <= 0)
               {
                  return bd;
               }
            }
            catch(NumberFormatException ignore) {
               // not a plain decimal literal, keep the double
            }
         }

         return dval;
      }
      catch(Exception ex) {
         LOG.debug("Failed to parse number: " + val, ex);
      }

      return null;
   }

   /**
    * Check if the slider is bound to a long column.
    */
   private boolean isLongColumn() {
      TimeInfo info = getTimeInfo();
      DataRef ref = info instanceof SingleTimeInfo ? ((SingleTimeInfo) info).getDataRef() : null;
      return ref != null && ref.isDataTypeSet() && XSchema.LONG.equals(ref.getDataType());
   }

   /**
    * Get the exact long value of a whole number (a Byte/Short/Integer/Long, a whole
    * BigInteger/BigDecimal, or a string of one, e.g. "9007199254740993" or "1.0E3") in the
    * long range, or null.
    */
   public static Long toExactLong(Object val) {
      try {
         if(val instanceof Long || val instanceof Integer || val instanceof Short ||
            val instanceof Byte)
         {
            return ((Number) val).longValue();
         }

         BigDecimal dec = null;

         if(val instanceof BigInteger) {
            dec = new BigDecimal((BigInteger) val);
         }
         else if(val instanceof BigDecimal) {
            dec = (BigDecimal) val;
         }
         else if(val instanceof String) {
            dec = new BigDecimal(((String) val).trim());
         }

         return dec == null ? null : dec.longValueExact();
      }
      catch(ArithmeticException | NumberFormatException ex) {
         return null;
      }
   }

   /**
    * Get the condition list for composite time info.
    * @return the condition list.
    */
   private ConditionList getCompositeConditionList(DataRef[] refs) {
      final SelectionList slist = getStateSelectionList();
      final List<ConditionList> list = new ArrayList<>();

      for(int i = 0; i < slist.getSelectionValueCount(); i++) {
         SelectionValue sval = slist.getSelectionValue(i);

         if(!sval.isSelected()) {
            continue;
         }

         String[] arr = Tool.split(sval.getValue(), "::", false);

         if(arr.length != refs.length) {
            if(refs.length > 1) {
               continue;
            }

            // in case that yyyy-mm-dd string is used directly
            arr = new String[] {sval.getValue()};
         }

         final ConditionList conds = new ConditionList();

         for(int j = 0; j < arr.length; j++) {
            if(j < arr.length - 1) {
               // @by billh, a hack, if ':' is the first char, it's most likely
               // to be last char of the previous value, not the current value
               if(arr[j + 1] != null && arr[j + 1].startsWith(":")) {
                  arr[j] += ":";
                  arr[j + 1] = arr[j + 1].substring(1);
               }
            }

            if(refs[j] != null) {
               if(conds.getSize() > 0) {
                  conds.append(new JunctionOperator(JunctionOperator.AND, 0));
               }

               Condition cond = new Condition(refs[j].getDataType());

               if(arr[j] == null || Tool.NULL.equals(arr[j])) {
                  cond.setOperation(Condition.NULL);
               }
               else {
                  cond.setOperation(Condition.EQUAL_TO);
                  cond.addValue(arr[j]);
               }

               conds.append(new ConditionItem(refs[j], cond, 0));
            }
         }

         list.add(conds);
      }

      return VSUtil.mergeConditionList(list, JunctionOperator.OR);
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public DataRef[] getDataRefs() {
      return getTimeSliderInfo().getDataRefs();
   }

   /**
    * Reset (clear) the selection.
    * @return true if changed.
    */
   @Override
   public boolean resetSelection() {
      SelectionList vlist = getSelectionList();

      if(vlist == null) {
         return false;
      }

      if(getTableName() == null) {
         setSelectionList(null);
         setStateSelectionList(null);
         return true;
      }

      boolean changed = slist != null &&
         slist.getSelectionValueCount() < vlist.getSelectionValueCount();

      for(int i = 0; i < vlist.getSelectionValueCount(); i++) {
         vlist.getSelectionValue(i).setState(SelectionValue.STATE_SELECTED);
      }

      slist = (SelectionList) vlist.clone();
      setStateSelectionList(slist);
      setLengthValue(slist.getSelectionValueCount() - 1);
      updateSharedBounds();

      // the view list is a Use Metadata placeholder, the real range is selected in full
      if(placeholderFull != null) {
         placeholderFull = true;
      }

      return changed;
   }

   /**
    * Get the selection list.
    * @return the selection list.
    */
   @Override
   public SelectionList getSelectionList() {
      return getTimeSliderInfo().getSelectionList();
   }

   /**
    * Set the selection list.
    * @param list the selection list.
    */
   @Override
   public void setSelectionList(SelectionList list) {
      getTimeSliderInfo().setSelectionList(list);
      runtimeMin = runtimeMax = null;
      realSelectionList = true;
      placeholderFull = null;
   }

   /**
    * Set the view list built from the placeholder data of a Use Metadata design-time refresh,
    * which leaves the state selection and length alone. Whether the state selects the full
    * range can only be told against the real list it was made on, so it is taken from the
    * list being replaced and carried until a refresh on real data, which then keeps the full
    * range (also over new data) or the saved partial range (Bug #80814).
    */
   public void setPlaceholderSelectionList(SelectionList list) {
      if(realSelectionList) {
         SelectionList vlist = getSelectionList();
         placeholderFull = vlist == null ||
            getLengthValue() >= vlist.getSelectionValueCount() - 1;
      }

      getTimeSliderInfo().setSelectionList(list);
      runtimeMin = runtimeMax = null;
      realSelectionList = false;
   }

   /**
    * Check if the state selects the full range, when the view list is a Use Metadata
    * placeholder and that is known.
    * @return true or false while the view list is a placeholder, null otherwise.
    */
   public Boolean getPlaceholderFull() {
      return placeholderFull;
   }

   /**
    * Get the state selection list.
    * @return the selection list.
    */
   @Override
   public SelectionList getStateSelectionList() {
      return slist;
   }

   /**
    * Set the state selection list.
    * @param list the selection list.
    * @return the change hint.
    */
   @Override
   public int setStateSelectionList(SelectionList list) {
      if(Tool.equals(slist, list)) {
         return NONE_CHANGED;
      }

      SelectionList vlist = getSelectionList();

      if(vlist != null && list != null) {
         list = normalizeOldTickValues(list, vlist);
      }

      this.slist = list;

      // keep the state of selection list in sync
      if(vlist != null) {
         Set<String> exact = new HashSet<>();

         for(int i = 0; i < vlist.getSelectionValueCount(); i++) {
            SelectionValue val = vlist.getSelectionValue(i);
            val.setState(0);

            for(int j = 0; j < slist.getSelectionValueCount(); j++) {
               if(val.equalsValue(slist.getSelectionValue(j))) {
                  if(!(val instanceof SelectionValue.UpperExclusiveEndValue)) {
                     val.setState(SelectionValue.STATE_SELECTED);
                     exact.add(val.getValue());
                  }

                  break;
               }
            }
         }

         if(slist != null && isStringValued() && !Tool.isCaseSensitive()) {
            markCaseFoldedValues(vlist, slist, exact);
         }
      }

      return OUTPUT_DATA_CHANGED;
   }

   /**
    * Check if the ticks are string members, whose spelling may change with the data.
    */
   private boolean isStringValued() {
      TimeInfo tinfo = getTimeInfo();
      return tinfo instanceof CompositeTimeInfo || tinfo instanceof SingleTimeInfo &&
         ((SingleTimeInfo) tinfo).getRangeType() == TimeInfo.MEMBER;
   }

   /**
    * Mark the ticks of the state values which no tick spells exactly, ignoring case. The
    * ticks may be spelled in another case than the saved state, e.g. an MV keeps one spelling
    * of abc/ABC, and the marks decide where the selected range starts (Bug #85684).
    * @param exact the values of the ticks marked by their exact spelling.
    */
   private void markCaseFoldedValues(SelectionList vlist, SelectionList state,
                                     Set<String> exact)
   {
      Map<String, SelectionValue> ticks = null;

      for(int i = 0; i < state.getSelectionValueCount(); i++) {
         String value = state.getSelectionValue(i).getValue();

         if(value == null || exact.contains(value)) {
            continue;
         }

         if(ticks == null) {
            ticks = new HashMap<>();

            for(int j = 0; j < vlist.getSelectionValueCount(); j++) {
               SelectionValue tick = vlist.getSelectionValue(j);

               if(tick.getValue() != null &&
                  !(tick instanceof SelectionValue.UpperExclusiveEndValue))
               {
                  ticks.putIfAbsent(tick.getValue().toLowerCase(), tick);
               }
            }
         }

         SelectionValue tick = ticks.get(value.toLowerCase());

         if(tick != null) {
            tick.setState(SelectionValue.STATE_SELECTED);
         }
      }
   }

   /**
    * Get the runtime length of current button.
    */
   public int getLength() {
      return getTimeInfo().getLength();
   }

   /**
    * Get the design time length of current button.
    */
   public int getLengthValue() {
      return getTimeInfo().getLengthValue();
   }

   /**
    * Set the design time length of current button.
    */
   public void setLengthValue(int length) {
      getTimeInfo().setLengthValue(length);
   }

   /**
    * Check whether the upper bound is inclusive (less than or equal to)
    * at runtime.
    */
   public boolean isUpperInclusive() {
      return getTimeSliderInfo().isUpperInclusive();
   }

   /**
    * Check whether the upper bound is inclusive (less than or equal to)
    * at design time.
    */
   public boolean getUpperInclusiveValue() {
      return getTimeSliderInfo().getUpperInclusiveValue();
   }

   /**
    * Set whether the upper bound is inclusive (less than or equal to)
    * at design time.
    */
   public void setUpperInclusiveValue(boolean upperInclusive) {
      getTimeSliderInfo().setUpperInclusiveValue(upperInclusive);
   }

   /**
    * Write the state.
    * @param writer the specified print writer.
    */
   @Override
   protected void writeStateContent(PrintWriter writer, boolean runtime) {
      super.writeStateContent(writer, runtime);
      SelectionList slist = getStateSelectionList();

      if(slist != null) {
         writer.println("<state_selectionList>");
         slist.writeXML(writer);
         writer.println("</state_selectionList>");
      }

      int length = getLengthValue();

      // the view list is a Use Metadata placeholder, which can't tell if the state is full,
      // so write the fullness carried from the real list and mark it (Bug #80814)
      if(placeholderFull != null) {
         writer.println("<state_length length=\"" + length + "\" full=\"" + placeholderFull +
                        "\" placeholder=\"true\"/>");
         return;
      }

      SelectionList vlist = getSelectionList();
      boolean all = vlist == null || length >= vlist.getSelectionValueCount() - 1;

      writer.println("<state_length length=\"" + length +
                     "\" full=\"" + all + "\"/>");
   }

   /**
    * Parse the state.
    * @param elem the specified xml element.
    */
   @Override
   protected void parseStateContent(Element elem, boolean runtime)
      throws Exception
   {
      super.parseStateContent(elem, runtime);

      // the view list is a Use Metadata placeholder that carries the fullness of the state.
      // A state parsed with the sheet comes with the view list written next to it, and only
      // its own marker tells if that list is a placeholder (Bug #80814)
      boolean placeholderList = placeholderFull != null;

      if(!runtime) {
         realSelectionList = false;
         placeholderFull = null;
         placeholderList = false;
      }

      Element snode = Tool.getChildNodeByTagName(elem, "state_selectionList");

      if(snode != null) {
         snode = Tool.getFirstChildNode(snode);
         SelectionList slist = new SelectionList();
         slist.parseXML(snode);

         // a date saved before #77605 may have a Buddhist or Japanese year
         if(getTimeSliderInfo().isPersistentDateValue()) {
            slist.toGregorianPersistentDates();
         }

         setStateSelectionList(slist);
      }
      else {
         setStateSelectionList(null);
      }

      Element lnode = Tool.getChildNodeByTagName(elem, "state_length");

      if(lnode != null) {
          String lstr = Tool.getAttribute(lnode, "length");
          String astr = Tool.getAttribute(lnode, "full");
          int length = Integer.parseInt(lstr);
          boolean all = "true".equals(astr);

          if(!runtime && "true".equals(Tool.getAttribute(lnode, "placeholder"))) {
             placeholderList = true;
          }

          // a placeholder list is not the range the state was made on, so the saved state
          // is kept and its fullness is carried to the next refresh on real data
          if(placeholderList) {
             placeholderFull = all;
          }
          // if the state is saved with the slider selecting the full range,
          // it's equivalent to no selection, so we restore to the same full
          // range state
          else if(all && getSelectionList() != null) {
             length = getSelectionList().getSelectionValueCount() - 1;
             setStateSelectionList(getSelectionList());
          }

          setLengthValue(length);
      }
      else if(placeholderList) {
         placeholderFull = null;
      }
   }

   /**
    * Get the selected minimum date.
    * @return the selected minimum date.
    */
   public Object getSelectedMin() {
      SelectionValue sval = getMinSelectionValue();

      if(sval == null) {
         return null;
      }

      TimeInfo info = getTimeInfo();

      if(info instanceof SingleTimeInfo) {
         return getSingleSelectedValue(sval);
      }
      else {
         return getCompositeSelectedValue(sval);
      }
   }

   /**
    * Get minimum selection value.
    */
   public SelectionValue getMinSelectionValue() {
      if(slist == null) {
         return null;
      }

      for(int i = 0; i < slist.getSelectionValueCount(); i++) {
         SelectionValue value = slist.getSelectionValue(i);

         if(value.isSelected()) {
            return value;
         }
      }

      return null;
   }

   /**
    * Get the single selected minimum value.
    * @param val the minimum selection value.
    * @return the single selected minimum value.
    */
   private Object getSingleSelectedValue(SelectionValue val) {
      int unit = ((SingleTimeInfo) getTimeInfo()).getRangeType();

      if(unit == TimeInfo.MEMBER) {
         return getCompositeSelectedValue(val);
      }

      // For OLAP cube tables, values in the state selection list are member captions (strings).
      // Parsing them as Date/Number would cause a type mismatch when matching against the
      // caption strings in refreshDimensionsValue, so return the raw string value instead.
      String tableName = getTableName();

      if(tableName != null && tableName.startsWith(Assembly.CUBE_VS)) {
         return getCompositeSelectedValue(val);
      }

      return unit == TimeInfo.NUMBER ? parseNumber(val.getValue()) :
         parseDate(val.getValue(), unit);
   }

   /**
    * Get the composite selected minimum value.
    * @param val the minimum selection value.
    * @return the composite selected minimum value.
    */
   private Object getCompositeSelectedValue(SelectionValue val) {
      return val.getValue();
   }

   /**
    * Get the selected maximum date.
    * @return the selected maximum date.
    */
   public Object getSelectedMax() {
      SelectionValue sval = getMaxSelectionValue();

      if(sval == null) {
         return null;
      }

      TimeInfo info = getTimeInfo();

      if(info instanceof SingleTimeInfo) {
         return getSingleSelectedMax(sval, false);
      }
      else {
         return getCompositeSelectedValue(sval);
      }
   }

   /**
    * Get maximum selection value.
    */
   public SelectionValue getMaxSelectionValue() {
      if(slist == null) {
         return null;
      }

      for(int i = slist.getSelectionValueCount() - 1; i >= 0; i--) {
         SelectionValue value = slist.getSelectionValue(i);

         if(value.isSelected() && !(value instanceof SelectionValue.UpperExclusiveEndValue)) {
            return value;
         }
      }

      return null;
   }

   /**
    * Get the single selected maximum value.
    * @param val the maximum selection value.
    * @return the single selected maximum value.
    */
   private Object getSingleSelectedMax(SelectionValue val, boolean lessThan) {
      SingleTimeInfo tinfo = (SingleTimeInfo) getTimeInfo();
      int unit = tinfo.getRangeType();

      if(unit == TimeInfo.MEMBER) {
         return getCompositeSelectedValue(val);
      }

      boolean isdate = unit == TimeInfo.YEAR || unit == TimeInfo.MONTH ||
         unit == TimeInfo.DAY || unit == TimeInfo.HOUR ||
         unit == TimeInfo.MINUTE || unit == TimeInfo.HOUR_OF_DAY ||
         unit == TimeInfo.MINUTE_OF_DAY;
      Object maxd = val.getValue();

      if(isdate) {
         maxd = parseDate(val.getValue(), unit);
      }
      else if(unit == TimeInfo.NUMBER) {
         maxd = parseNumber(val.getValue());
      }

      if(maxd == null) {
         return null;
      }

      if(isdate && isUpperInclusive()) {
         Calendar calendar = CoreTool.calendar.get();
         calendar.setTime((Date) maxd);

         if(tinfo.getRangeType() == TimeInfo.MONTH) {
            calendar.add(Calendar.MONTH, 1);
         }
         else if(tinfo.getRangeType() == TimeInfo.YEAR) {
            calendar.add(Calendar.YEAR, 1);
         }
         else if(tinfo.getRangeType() == TimeInfo.DAY) {
            calendar.add(Calendar.DATE, 1);
         }
         else if(tinfo.getRangeType() == TimeInfo.HOUR) {
            calendar.add(Calendar.HOUR_OF_DAY, 1);
         }
         else if(tinfo.getRangeType() == TimeInfo.MINUTE) {
            calendar.add(Calendar.MINUTE, 1);
         }
         else if(tinfo.getRangeType() == TimeInfo.HOUR_OF_DAY) {
            calendar.add(Calendar.HOUR_OF_DAY, 1);
         }
         else if(tinfo.getRangeType() == TimeInfo.MINUTE_OF_DAY) {
            calendar.add(Calendar.MINUTE, 1);
         }

         if(!lessThan) {
            calendar.add(Calendar.MILLISECOND, -1);
         }

         maxd = calendar.getTime();
      }

      return maxd;
   }

   /**
    * Clone the object.
    * @return the cloned object.
    */
   @Override
   public TimeSliderVSAssembly clone() {
      try {
         TimeSliderVSAssembly assembly2 = (TimeSliderVSAssembly) super.clone();

         if(slist != null) {
            // keep a state selection that can't be read back unreadable in the clone, an
            // empty state would silently select nothing, e.g. after an undo (bug #77864)
            assembly2.slist = slist.cloneKeepingLost();
         }

         return assembly2;
      }
      catch(Exception ex) {
         LOG.error("Failed to clone timeSliderVSAssembly", ex);
      }

      return null;
   }

   /**
    * Copy the state selection from a selection viewsheet assembly.
    * @param assembly the specified selection viewsheet assembly.
    * @return the changed hint.
    */
   @Override
   public int copyStateSelection(SelectionVSAssembly assembly) {
      // both length and selection might be changed at runtime
      TimeSliderVSAssembly sassembly = (TimeSliderVSAssembly) assembly;
      TimeInfo info2 = sassembly.getTimeInfo();
      setLengthValue(info2.getLengthValue());
      return setStateSelectionList(sassembly.getStateSelectionList());
   }

   /**
    * Get display value.
    * @param onlyList only get the selected values, not include title,
    * and not restrict by visible properties.
    * @return the string to represent the selected value.
    */
   @Override
   public String getDisplayValue(boolean onlyList) {
      if(!isEnabled() && onlyList) {
         return null;
      }

      StringBuilder sb = new StringBuilder();

      if((isCurrentVisible() || onlyList) && getSelectionList() != null) {
         int start = getCurrentPos() < 0 ? 0 : getCurrentPos();
         int max = getTotalLength();

         if(max < 1 || (onlyList && start == 0 && getTimeInfo().getLength() >= max - 1)) {
            return null;
         }

         SelectionValue[] values = getSelectionList().getSelectionValues();

         if(max == 1) {
            return values[0].getLabel();
         }

         sb.append(values[start].getLabel());

         int end = start + getTimeInfo().getLength() + 1;
         end = end > max || end < 1 ? max : end;
         String conn = isUpperInclusive() ? ".." : "->";

         sb.append(conn).append(values[end - 1].getLabel());
         return sb.toString();
      }

      return null;
   }

   /**
    * Check if contains selection in this selection viewsheet assembly.
    * @return <tt>true</tt> if contains selection, <tt>false</tt>
    * otherwise.
    */
   @Override
   public boolean containsSelection() {
      if(!isEnabled()) {
         return false;
      }

      SelectionList slist = getStateSelectionList();
      SelectionList vlist = getSelectionList();

      return slist != null && vlist != null &&
         slist.getSelectionValueCount() != vlist.getSelectionValueCount();
   }

   /**
    * Set default format.
    */
   public void setDefaultFormat(Format dfmt) {
      this.dfmt = dfmt;
   }

   /**
    * Get default format.
    */
   public Format getDefaultFormat() {
      return dfmt;
   }

   @Override
   public void removeBindingCol(String ref) {
      TimeInfo tinfo = getTimeInfo();

      if(tinfo instanceof CompositeTimeInfo) {
         CompositeTimeInfo cinfo = (CompositeTimeInfo) tinfo;
         DataRef[] refs = cinfo.getDataRefs();

         for(int i = refs.length - 1; i >= 0; i--) {
            if(Tool.equals(refs[i].getName(), ref)) {
               refs = VSUtil.removeRow(refs, i);
               cinfo.setDataRefs(refs);
            }
         }
      }
      else if(tinfo instanceof SingleTimeInfo) {
         SingleTimeInfo sinInfo = (SingleTimeInfo) tinfo;
         sinInfo.getDataRef().getName();

         if(ref.equals(sinInfo.getDataRef().getName())) {
            setTableName(null);
         }
      }
      else {
         // it only binding to to one col data, clear the col means clear table?
         setTableName(null);
      }
   }

   @Override
   public void renameBindingCol(String oname, String nname) {
      TimeInfo tinfo = getTimeInfo();

      if(tinfo instanceof CompositeTimeInfo) {
         CompositeTimeInfo cinfo = (CompositeTimeInfo) tinfo;
         DataRef[] refs = cinfo.getDataRefs();

         if(refs != null) {
            for(int i = refs.length - 1; i >= 0; i--) {
               if(Tool.equals(refs[i].getName(), oname)) {
                  VSUtil.renameDataRef(refs[i], nname);
               }
            }
         }
      }
      else if(tinfo instanceof SingleTimeInfo) {
         DataRef ref = ((SingleTimeInfo) tinfo).getDataRef();

         if(ref != null && Tool.equals(ref.getName(), oname)) {
            VSUtil.renameDataRef(ref, nname);
         }
      }
   }

   /**
    * @return the split selected min values.
    */
   public Object[] getSplitSelectedMinValues() {
      final Object[] splitSelectedMinValues;

      if(getTimeInfo() instanceof CompositeTimeInfo) {
         splitSelectedMinValues = getSplitCompositeValues(getMinSelectionValue());
      }
      else {
         splitSelectedMinValues = new Object[] {getSelectedMin()};
      }

      return splitSelectedMinValues;
   }

   public Object[] getSplitSelectedValues(SelectionValue value) {
      final Object[] splitSelectedValues;

      if(getTimeInfo() instanceof CompositeTimeInfo) {
         splitSelectedValues = getSplitCompositeValues(value);
      }
      else {
         splitSelectedValues = new Object[] {getSingleSelectedValue(value)};
      }

      return splitSelectedValues;
   }

   /**
    * @return the split selected max values.
    */
   public Object[] getSplitSelectedMaxValues() {
      final Object[] splitSelectedMaxValues;

      if(getTimeInfo() instanceof CompositeTimeInfo) {
         splitSelectedMaxValues = getSplitCompositeValues(getMaxSelectionValue());
      }
      else {
         splitSelectedMaxValues = new Object[] {getSelectedMax()};
      }

      return splitSelectedMaxValues;
   }

   /**
    * @param value the value to split.
    *
    * @return the split values array.
    */
   private String[] getSplitValues(SelectionValue value) {
      return value == null ? new String[0] : Tool.split(value.getValue(), "::", false);
   }

   /**
    * @param value the selection value to get the split the composite values of
    *
    * @return the split parsed composite values.
    */
   private Object[] getSplitCompositeValues(SelectionValue value) {
      final String[] splitValues = getSplitValues(value);
      final Object[] parsedValues = new Object[splitValues.length];
      final DataRef[] refs = getDataRefs();

      for(int i = 0; i < splitValues.length && i < refs.length; i++) {
         final String val = splitValues[i];
         final DataRef ref = refs[i];
         final String dtype = ref.getDataType();

         if((ref.getRefType() & DataRef.CUBE_DIMENSION) == DataRef.CUBE_DIMENSION) {
            parsedValues[i] = val;
         }
         else if(val == null || Tool.FAKE_NULL.equals(val)) {
            parsedValues[i] = null;
         }
         else {
            parsedValues[i] = AbstractCondition.getObject(dtype, val);
         }
      }

      return parsedValues;
   }

   /**
    * @param other the time slider to get the selection intersection of.
    *
    * @return a selection list that contains the intersection with the selection of the other time
    * slider, or null if none exists.
    */
   public SelectionList getSelectionIntersection(TimeSliderVSAssembly other) {
      updateSharedBounds(other);

      if(sharedBounds == null) {
         return null;
      }

      final SelectionList selectionList = getSelectionList();

      if(!sharedBounds.isActive()) {
         return selectionList;
      }

      final int leftIdx = getLeftIntersectionIndex();
      final int rightIdx = getRightIntersectionIndex();
      final int start = Math.max(0, leftIdx);
      final int end = Math.min(selectionList.getSelectionValueCount() - 1, rightIdx);

      if(start == end && isUpperInclusive() ||
         leftIdx < 0 && rightIdx >= selectionList.getSelectionValueCount())
      {
         return selectionList;
      }

      final SelectionList intersectionList = new SelectionList();

      for(int i = start; i <= end; i++) {
         final SelectionValue selectionValue = selectionList.getSelectionValue(i);

         if(!(selectionValue instanceof SelectionValue.UpperExclusiveEndValue)) {
            intersectionList.addSelectionValue(selectionValue);
         }
      }

      return intersectionList;
   }

   private int getLeftIntersectionIndex() {
      final SelectionList selectionList = getSelectionList();
      final int length = selectionList.getSelectionValueCount();
      int leftIntersection = -1;

      int left = 0;
      int right = length - 1;
      int mid;

      while(left <= right) {
         mid = left + (right - left) / 2;

         final SelectionValue selectionValue = selectionList.getSelectionValue(mid);
         Object[] values = getSplitSelectedValues(selectionValue);
         final int comparison = compare(values, sharedBounds.getRawMin());

         if(comparison == 0) {
            leftIntersection = mid;
            right = mid - 1;
         }
         else if(comparison < 0) {
            left = mid + 1;

            if(left < length) {
               final SelectionValue selectionValue2 = selectionList.getSelectionValue(mid + 1);
               Object[] values2 = getSplitSelectedValues(selectionValue2);

               if(compare(values2, sharedBounds.getRawMin()) > 0) {
                  leftIntersection = mid + 1;
               }
            }
         }
         else {
            right = mid - 1;
         }
      }

      return leftIntersection;
   }

   private int getRightIntersectionIndex() {
      final SelectionList selectionList = getSelectionList();
      final int length = selectionList.getSelectionValueCount();
      int rightIntersection = length;

      int left = 0;
      int right = length - 1;
      int mid;

      while(left <= right) {
         mid = left + (right - left) / 2;

         final SelectionValue selectionValue = selectionList.getSelectionValue(mid);
         Object[] values = getSplitSelectedValues(selectionValue);
         final int comparison = compare(values, sharedBounds.getRawMax());

         if(comparison == 0) {
            rightIntersection = mid;
            right = mid - 1;
         }
         else if(comparison < 0) {
            left = mid + 1;

            if(left < length) {
               final SelectionValue selectionValue2 = selectionList.getSelectionValue(mid + 1);
               Object[] values2 = getSplitSelectedValues(selectionValue2);

               if(compare(values2, sharedBounds.getRawMax()) > 0) {
                  rightIntersection = mid;
               }
            }
         }
         else {
            right = mid - 1;
         }
      }

      return rightIntersection;
   }

   private int compare(Object[] values, List<Object> rawValues) {
      for(int i = 0; i < values.length && i < rawValues.size(); i++) {
         final Object value = values[i];
         final Object rawValue = rawValues.get(i);

         final int comparison = Objects.compare(value, rawValue, Tool::compare);

         if(comparison != 0) {
            return comparison;
         }
      }

      return 0;
   }

   public void updateSharedBounds() {
      sharedBounds = SharedFilterBounds.from(this);
   }

   private void updateSharedBounds(TimeSliderVSAssembly source) {
      if(source.sharedBounds != null) {
         sharedBounds = source.sharedBounds.createSharedBounds(this);
      }
      else {
         sharedBounds = null;
      }
   }

   public Object getRuntimeMin() {
      return runtimeMin;
   }

   public void setRuntimeMin(Object runtimeMin) {
      this.runtimeMin = runtimeMin;
   }

   public Object getRuntimeMax() {
      return runtimeMax;
   }

   public void setRuntimeMax(Object runtimeMax) {
      this.runtimeMax = runtimeMax;
   }

   /**
    * Represents the underlying "raw value" of a shared filter. It is a result of a user interaction
    * with a time slider.
    */
   private static class SharedFilterBounds implements Cloneable {
      public SharedFilterBounds(List<Object> rawMin,
                                List<Object> rawMax,
                                List<String> dataTypes,
                                boolean upperInclusive,
                                boolean active)
      {
         this.rawMin = rawMin;
         this.rawMax = rawMax;
         this.dataTypes = dataTypes;
         this.matchingRefCount = dataTypes.size();
         this.upperInclusive = upperInclusive;
         this.active = active;
      }

      public static SharedFilterBounds from(TimeSliderVSAssembly assembly) {
         final boolean upperInclusive = assembly.isUpperInclusive();
         final boolean active = assembly.hasActiveSelection();
         final List<String> dataTypes = Arrays.stream(assembly.getDataRefs())
            .map(DataRef::getDataType)
            .collect(Collectors.toList());

         return new SharedFilterBounds(Arrays.asList(assembly.getSplitSelectedMinValues()),
                                       Arrays.asList(assembly.getSplitSelectedMaxValues()),
                                       dataTypes, upperInclusive, active);
      }

      public SharedFilterBounds createSharedBounds(TimeSliderVSAssembly assembly) {
         final SharedFilterBounds bounds =
            new SharedFilterBounds(rawMin, rawMax, dataTypes, upperInclusive, active);
         final DataRef[] refs = assembly.getDataRefs();
         bounds.matchingRefCount = 0;

         for(int i = 0; i < dataTypes.size() && i < refs.length; i++) {
            if(!AssetUtil.isMergeable(dataTypes.get(i), refs[i].getDataType())) {
               break;
            }

            bounds.matchingRefCount++;
         }

         return bounds;
      }

      public List<Object> getRawMin() {
         return rawMin.subList(0, matchingRefCount);
      }

      public List<Object> getRawMax() {
         return rawMax.subList(0, matchingRefCount);
      }

      public boolean isUpperInclusive() {
         return upperInclusive;
      }

      public boolean isActive() {
         return active;
      }

      private int matchingRefCount;
      private final List<Object> rawMin;
      private final List<Object> rawMax;
      private final List<String> dataTypes;
      private final boolean upperInclusive;
      private final boolean active;
   }

   // output data
   private SelectionList slist;
   private SharedFilterBounds sharedBounds;
   private transient Format dfmt = null;

   // script set values
   private transient Object runtimeMin, runtimeMax;
   // the view list was set from real data (or by other code than a Use Metadata refresh)
   private boolean realSelectionList;
   // while the view list is a Use Metadata placeholder, whether the state is the full range
   private Boolean placeholderFull;

   private static final Logger LOG = LoggerFactory.getLogger(TimeSliderVSAssembly.class);
   private static final BigDecimal LONG_MIN_DECIMAL = BigDecimal.valueOf(Long.MIN_VALUE);
   private static final BigDecimal LONG_MAX_DECIMAL = BigDecimal.valueOf(Long.MAX_VALUE);
}
