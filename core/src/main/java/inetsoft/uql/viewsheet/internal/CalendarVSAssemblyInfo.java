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
package inetsoft.uql.viewsheet.internal;

import inetsoft.report.StyleConstants;
import inetsoft.report.TableDataPath;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.erm.AbstractDataRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.CoreTool;
import inetsoft.util.Tool;
import inetsoft.util.css.CSSConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.StringUtils;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.awt.*;
import java.awt.geom.Point2D;
import java.io.PrintWriter;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.*;

/**
 * CalendarVSAssemblyInfo, the assembly info of a calendar assembly.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
public class CalendarVSAssemblyInfo extends SelectionVSAssemblyInfo
   implements TitledVSAssemblyInfo
{
   /**
    * Show a single calendar.
    */
   public static final int SINGLE_CALENDAR_MODE = 1;
   /**
    * Show two calendars side-by-side.
    */
   public static final int DOUBLE_CALENDAR_MODE = 2;

   /**
    * Show the calendar in full view.
    */
   public static final int CALENDAR_SHOW_TYPE = 1;
   /**
    * Show the calendar as a dropdown view.
    */
   public static final int DROPDOWN_SHOW_TYPE = 2;
   /**
    * The control kind that draws the closed Date field and its panel (Bug #85437).
    */
   public static final String DATE_CONTROL_FIELD = "field";
   /**
    * The control kind of the classic calendar grid. An absent kind is classic.
    */
   public static final String DATE_CONTROL_CLASSIC = "classic";

   /**
    * The minimum width of a Date field in pixels.
    */
   public static final int DATE_FIELD_MIN_WIDTH = 120;
   public static final int DEFAULT_CALENDAR_ROW_HEIGHT = 18;
   public static final int DEFAULT_CALENDAR_ROWS = 9;
   public static final int DEFAULT_CALENDAR_HEIGHT =
      DEFAULT_CALENDAR_ROWS * DEFAULT_CALENDAR_ROW_HEIGHT;
   /**
    * Height of the calendar body below the title, same as the frontend
    * VSUtil.CALENDAR_BODY_HEIGHT (web/projects/portal/src/app/vsobjects/util/vs-util.ts).
    * Keep the two in sync, CalendarVSAssemblyInfoFixSizeTest checks that they match.
    */
   public static final int CALENDAR_BODY_HEIGHT =
      DEFAULT_CALENDAR_HEIGHT - DEFAULT_CALENDAR_ROW_HEIGHT;

   /**
    * Constructor.
    */
   public CalendarVSAssemblyInfo() {
      super();

      dates = new String[0];
      setPixelSize(new Dimension(300, 300));
   }

   /**
    * Initialize the default format.
    */
   @Override
   public void initDefaultFormat() {
      setFormatInfo(normalDefault.clone());
      setCSSDefaults();
      titleInfo.setTitleHeightValue(36);
      // this type never calls setDefaultFormat, so the base's hook call is unreachable
      VizContext ctx = VizContext.of(this);
      seedChromeDefaults(ctx);
      seedDensitySize(ctx);
   }

   @Override
   public int getLegacyTitleHeight() {
      return 36;
   }

   @Override
   protected void seedChromeDefaults(VizContext ctx) {
      // returns at the bypass guard - this type installs its own object format and radius
      super.seedChromeDefaults(ctx);
      applyCalendarSeed(getFormatInfo(), ctx, prototype(getShowType()));
   }

   /**
    * Not reached by a restore, Modernize or Revert, so a calendar already on a dashboard keeps its
    * box until the dashboard's density changes.
    */
   @Override
   protected void seedDensitySize(VizContext ctx) {
      if(ctx.modern && followsDensitySize()) {
         if(isDateField()) {
            // the Date field keeps its width and follows the closed field height (Bug #85437)
            Dimension size = getPixelSize();
            setPixelSize(new Dimension(size.width, VSDensityDefaults.dateFieldHeight(ctx.density)));
         }
         else {
            setPixelSize(VSDensityDefaults.calendarSize(ctx));
         }
      }
   }

   /**
    * Make this a new calendar of a modern-marked dashboard: a Date field in Date range mode
    * with day selection, no token, and the closed field height as its object height. A
    * calendar of a legacy (unmarked) dashboard is not touched, it stays the Classic calendar
    * (Bug #85437).
    */
   public void applyDateFieldCreationDefaults() {
      // every new calendar stores its list, so that all the built-ins are on if it is or
      // becomes a Date field; only a calendar saved before has no list (Bug #85489)
      setQuickRangeBuiltInsValue(CalendarQuickRange.BUILT_INS);

      if(getVizMark() == null) {
         return;
      }

      setDateControlValue(DATE_CONTROL_FIELD);
      setViewModeValue(DOUBLE_CALENDAR_MODE);
      setDaySelectionValue(true);
      setPeriod(false);
      setPixelSize(new Dimension(VSDensityDefaults.calendarSize(VizContext.of(this)).width,
                                 VSDensityDefaults.dateFieldHeight(this)));
   }

   @Override
   public boolean takesDensitySize() {
      return true;
   }

   @Override
   public boolean followsDensitySize() {
      if(isDateField()) {
         Dimension size = getPixelSize();
         return !isUserSize() && size != null &&
            VSDensityDefaults.isDateFieldHeight(size.height);
      }

      return !isUserSize() && VSDensityDefaults.isSeededCalendarSize(getPixelSize());
   }

   @Override
   protected Dimension defaultSize(VizContext ctx) {
      return VSDensityDefaults.calendarSize(ctx);
   }

   /**
    * Write the mark-dependent chrome into a calendar's stored DEFAULT tiers. Static and taking the
    * FormatInfo rather than reading this, because copyViewInfo applies it to cloned prototypes as
    * well as to the installed format - one decision about what the values are, in one place.
    *
    * legacySource is the prototype the legacy branch restores the title chrome from: the two show
    * types carry different titles, and a gate-off seed has to put back the one that applies.
    *
    * The body cells call the table's suppliers rather than carrying their own copy of the palette:
    * the two were already byte-identical, kept in sync by nothing.
    */
   static void applyCalendarSeed(FormatInfo fi, VizContext ctx, FormatInfo legacySource) {
      if(fi == null) {
         return;
      }

      // the dropdown is a popup surface and keeps its white object fill
      if(legacySource == normalDefault) {
         applyCardSurface(fi.getFormat(OBJECTPATH), ctx);
      }

      VSCompositeFormat titleFormat = fi.getFormat(TITLEPATH);

      if(titleFormat != null) {
         LegacyTitle legacy = LegacyTitle.of(legacySource);
         VSFormat def = titleFormat.getDefaultFormat();
         def.setBordersValue(ctx.modern
            ? VSTitleChromeDefaults.titleRuleBorders() : legacy.borders());
         def.setBorderColorsValue(ctx.modern
            ? VSTitleChromeDefaults.titleRuleColors(ctx) : legacy.colors());
         def.setForegroundValue(
            ctx.modern ? VSTitleChromeDefaults.titleForegroundValue(ctx) : null);
         // getForeground() falls back to the fg field when fgval yields nothing
         def.setForeground(null);
         def.setBackgroundValue(ctx.modern ? null : legacy.background());
      }

      // the month/year header is a header band above date cells, the relationship a table header
      // has to its body. Nothing has ever written this path, so a dark calendar drew black ink on
      // the dark card in every server-painted export. Gated on ctx.modern, not just left to the
      // suppliers, because the header pair (unlike the body pair) returns a colour in legacy too -
      // an ungated write would put the modern neutral on a gate-off calendar
      applyTo(fi, CALENDAR_TITLE_PATH, legacySource,
              ctx.modern ? VSTableStructureDefaults.headerForeground(ctx) : null,
              ctx.modern ? VSTableStructureDefaults.headerBackground(ctx) : null);

      // only the normal prototype stores the header's bottom rule; the dropdown keeps the popup's
      if(legacySource == normalDefault) {
         applyHeaderRule(fi.getFormat(CALENDAR_TITLE_PATH), ctx);
      }

      // the weekday header and the date cells share one format, so both take body semantics
      applyTo(fi, CALENDAR_MONTH_PATH, legacySource,
              ctx.modern ? VSTableStructureDefaults.bodyForeground(ctx) : null,
              ctx.modern ? VSTableStructureDefaults.bodyBackground(ctx) : null);
      applyTo(fi, CALENDAR_YEAR_PATH, legacySource,
              ctx.modern ? VSTableStructureDefaults.bodyForeground(ctx) : null,
              ctx.modern ? VSTableStructureDefaults.bodyBackground(ctx) : null);
   }

   /** The object surface: the modern card (white in light, tint in dark), the legacy frame on a Revert. */
   private static void applyCardSurface(VSCompositeFormat objFormat, VizContext ctx) {
      if(objFormat == null) {
         return;
      }

      VSFormat def = objFormat.getDefaultFormat();

      if(ctx.modern) {
         VSObjectChromeDefaults.seedModernCard(def, ctx);
         def.setRoundCornerValue(VSObjectChromeDefaults.cardCornerRadius());
      }
      else if(ctx.transition) {
         // undefined, as the legacy prototype holds them
         def.setBackgroundValue(null, false);
         def.setAlphaValue(100, false);
         def.setBordersValue(new Insets(StyleConstants.THIN_LINE, StyleConstants.THIN_LINE,
                                        StyleConstants.THIN_LINE, StyleConstants.THIN_LINE));
         def.setBorderColorsValue(new BorderColors(DEFAULT_BORDER_COLOR, DEFAULT_BORDER_COLOR,
                                                   DEFAULT_BORDER_COLOR, DEFAULT_BORDER_COLOR));
         def.setRoundCornerValue(10);
      }
   }

   /**
    * The month/year header's bottom rule: the table header separator in modern, and the prototype's
    * colours back only on a Revert, so a restored legacy asset keeps its stored ones.
    */
   private static void applyHeaderRule(VSCompositeFormat header, VizContext ctx) {
      if(header == null) {
         return;
      }

      VSFormat def = header.getDefaultFormat();

      if(ctx.modern) {
         Color rule = VSTableStructureDefaults.headerSeparator(ctx);
         def.setBorderColorsValue(new BorderColors(rule, rule, rule, rule));
      }
      else if(ctx.transition) {
         BorderColors legacy = normalDefault.getFormat(CALENDAR_TITLE_PATH)
            .getDefaultFormat().getBorderColorsValue();
         def.setBorderColorsValue(legacy == null ? null : (BorderColors) legacy.clone());
      }
   }

   /**
    * Seed one cell path's colours. The dropdown prototype stores no format for these three paths -
    * the render path synthesises one from the object format when none is stored - so the seed has to
    * install a composite to have anywhere to write, and to drop one it installed once there is
    * nothing left to write. Either way a show type keeps exactly the paths a gate-off creation gives
    * it, which is what copyViewInfo's equality guard compares.
    */
   private static void applyTo(FormatInfo fi, TableDataPath path, FormatInfo legacySource,
                               Color fg, Color bg)
   {
      VSCompositeFormat fmt = fi.getFormat(path);

      if(fmt == null) {
         if(fg == null && bg == null) {
            return;
         }

         fmt = new VSCompositeFormat();
         fi.setFormat(path, fmt);
      }
      else if(fg == null && bg == null && !fmt.isDefined() &&
              (legacySource == null || legacySource.getFormat(path) == null))
      {
         // the seed installed this one and has nothing left to hold: this show type's prototype
         // stores no format here, so a gate-off creation leaves the path unstored. An author's or a
         // stylesheet's own formatting keeps it - isDefined() covers the USER and CSS tiers
         fi.setFormat(path, null);
         return;
      }

      VSFormat def = fmt.getDefaultFormat();
      // defined only when a colour is written: a defined null blocks the object format's own black
      // from copying down through getFormat(path, false), and the year view's grey fallback fires
      def.setForegroundValue(toValue(fg), fg != null);
      def.setForeground(null, fg != null);
      def.setBackgroundValue(toValue(bg), bg != null);
   }

   private static String toValue(Color c) {
      return c == null ? null : String.format("0x%06x", c.getRGB() & 0xFFFFFF);
   }

   /** The prototype a show type starts from. A JVM-wide static - clone before installing. */
   private static FormatInfo prototype(int showType) {
      return showType == DROPDOWN_SHOW_TYPE ? dropdownDefault : normalDefault;
   }

   /**
    * The title chrome one show type's prototype carries - the three values a gate-off seed puts
    * back. Read off the prototype rather than duplicated here, so the two cannot drift, and copied
    * so a later write to a seeded format never reaches the static.
    */
   private record LegacyTitle(Insets borders, BorderColors colors, String background) {
      static LegacyTitle of(FormatInfo source) {
         VSCompositeFormat fmt = source == null ? null : source.getFormat(TITLEPATH);

         if(fmt == null) {
            return new LegacyTitle(null, null, null);
         }

         VSFormat def = fmt.getDefaultFormat();
         Insets borders = def.getBordersValue();
         BorderColors colors = def.getBorderColorsValue();

         return new LegacyTitle(borders == null ? null : (Insets) borders.clone(),
                                colors == null ? null : (BorderColors) colors.clone(),
                                def.getBackgroundValue());
      }
   }

   /** A clone of a static prototype, seeded for the given context. Never returns the static. */
   private static FormatInfo seededPrototype(FormatInfo proto, VizContext ctx) {
      FormatInfo copy = proto.clone();
      applyCalendarSeed(copy, ctx, proto);
      return copy;
   }

   /**
    * Install the formats a new calendar of the show type has. A dropdown gets its prototype from
    * the show-type swap in copyViewInfo, not from initDefaultFormat.
    */
   void installCreationFormats(int showType) {
      setFormatInfo(seededPrototype(prototype(showType), VizContext.of(this)));
   }

   /**
    * Get the data ref.
    * @return the data ref.
    */
   public DataRef getDataRef() {
      return column;
   }

   /**
    * Set the column ref.
    * @param column column ref.
    */
   public void setDataRef(DataRef column) {
      this.column = column;
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public DataRef[] getDataRefs() {
      final DataRef ref = getDataRef();

      if(ref == null) {
         return new DataRef[0];
      }

      return new DataRef[] {ref};
   }

   /**
    * Get the dates.
    * @return the dates.
    */
   public String[] getDates() {
      return dates;
   }

   /**
    * Set the dates.
    * @param dates the dates.
    */
   public void setDates(String[] dates) {
      setDates(dates, false);
   }

   /**
    * @damianwysocki created this so we can mimic flash behavior, because flash
    * does not check range before setting dates it leads to different behavior
    * Set the dates.
    * @param dates the dates.
    * @param force if it should force it to set dates
    */
   public void setDates(String[] dates, boolean force) {
      if(!force) {
         // @by stephenwebster, For Bug #1939 must be consistent on validating the
         // dates as it is possible that a setDate can come after a setRange
         // operation in the context when shared filters are applied.
         dates = checkDates(dates);
      }

      this.dates = dates == null ? new String[0] : dates;
      // every writer of the dates other than the quick range resolver writes literal dates,
      // so the quick range is no longer in effect (Bug #85437)
      quickRangeToken = null;
      scriptValue = false;
   }

   /**
    * Get the dates.
    * @return the dates.
    */
   public String[] getRange() {
      String[] originalRange = getOriginalRange();
      String userDefinedMin = formatDefinedRangeDate(getMin());
      String userDefinedMax = formatDefinedRangeDate(getMax());
      Date minDate = CalendarUtil.parseStringToDate(userDefinedMin);
      Date maxDate = CalendarUtil.parseStringToDate(userDefinedMax);

      if(minDate != null && maxDate != null && minDate.getTime() > maxDate.getTime()) {
         String temp = userDefinedMin;
         userDefinedMin = userDefinedMax;
         userDefinedMax = temp;
      }

      if(originalRange == null || originalRange.length != 2) {
         return new String[] {userDefinedMin, userDefinedMax};
      }

      String omin = originalRange[0];
      String omax = originalRange[1];
      String min;
      String max;

      // a Date field takes the author's Min and Max as its limits, whatever the dates of the
      // data are: the data range only fills a side the author left empty (Bug #85437). The
      // Classic calendar keeps intersecting the two.
      if(rendersAsDateField()) {
         min = userDefinedMin != null ? userDefinedMin : omin;
         max = userDefinedMax != null ? userDefinedMax : omax;
         return min == null && max == null ? null : new String[] {min, max};
      }

      if(userDefinedMin == null) {
         min = omin;
      }
      else if(omin == null) {
         min = userDefinedMin;
      }
      else {
         min = compareDate(omin, userDefinedMin) > 0 ? omin : userDefinedMin;
      }

      if(userDefinedMax == null) {
         max = omax;
      }
      else if(omax == null) {
         max = userDefinedMax;
      }
      else {
         max = compareDate(omax, userDefinedMax) < 0 ? omax : userDefinedMax;
      }

      if(min == null && max == null) {
         return null;
      }

      return new String[] {min, max};
   }

   /**
    * Get the date range that do not apply the user defined min and max.
    *
    * @return the dates.
    */
   public String[] getOriginalRange() {
      return range;
   }

   /**
    * Set the range.
    * @param range the date ranges.
    */
   public void setRange(String[] range) {
      this.range = range == null ? new String[0] : range;
      // @by stephenwebster, For Bug #1939 must be consistent on validating the
      // dates as it is possible that a setRange can come after a setDate
      // operation in the context when shared filters are applied.
      this.dates = checkDates(this.dates);
      applyAllTime();
      scriptValue = false;
   }

   /**
    * Verifies that the selected dates are in the current data range
    * @param dates the dates to validate
    * @return A modified list of dates that fall within the data range.
    */
   public String[] checkDates(String[] dates) {
      String[] range = getRange();

      if(dates != null && range != null && range.length == 2) {
         String min = range[0];
         String max = range[1];

         // @by stephenwebster, For Bug #1939, it is possible that dates
         // applied through shared filters are not in the range of the data
         // on the calendar.  Instead of throwing out the entire selection, use
         // whatever dates are in the range. The reasoning is that it would not
         // be possible to make selections from a user perspective, so in that
         // regard the behavior is correct to remove the values that are not in
         // the range, but we should keep the intersection of the shared filters.
         // @TODO find a way to notify the user that shared filters are partially
         // applied.
         ArrayList<String> newDates = new ArrayList<>();

         for(int i = 0; i < dates.length; i++) {
            newDates.add(forceInRange(dates[i], min, max));
         }

         dates = newDates.toArray(new String[newDates.size()]);
      }

      return dates;
   }

   /**
    * Get the date format for the selected date string.
    */
   public String getWeekFormat() {
      Object val = weekFormatValue.getRuntimeValue(true);
      return val == null ? null : val + "";
   }

   /**
    * Set the date format for the selected date string.
    */
   public void setWeekFormat(String format) {
      if(StringUtils.isEmpty(format)) {
         format = null;
      }

      weekFormatValue.setRValue(format);
   }

   /**
    * Set the week format of the calendar.
    */
   public void setWeekFormatValue(String format) {
      if(StringUtils.isEmpty(format)) {
         format = null;
      }

      weekFormatValue.setDValue(format);
   }

   /**
    * Get the date format for the selected date string.
    */
   public String getWeekFormatValue() {
      return weekFormatValue.getDValue();
   }

   /**
    * Check if is in range.
    */
   private String forceInRange(String date, String min, String max) {
      if(min != null && compareDate(date, min) < 0) {
         return changeRangeToSelectDate(date, min);
      }
      else if(max != null && compareDate(date, max) > 0) {
         return changeRangeToSelectDate(date, max);
      }

      return date;
   }

   private String changeRangeToSelectDate(String oldDate, String rangeDate) {
      if(oldDate != null && rangeDate != null) {
         Date minDate = CalendarUtil.parseStringToDate(rangeDate);

         if(minDate != null) {
            Calendar cal = new GregorianCalendar();
            cal.setTime(minDate);

            if(oldDate.startsWith("y")) {
               return "y" + cal.get(Calendar.YEAR);
            }
            else if(oldDate.startsWith("m")) {
               return "m" + cal.get(Calendar.YEAR) + "-" + cal.get(Calendar.MONTH);
            }
            else if(oldDate.startsWith("w")) {
               return "w" + cal.get(Calendar.YEAR) + "-" + cal.get(Calendar.MONTH) + "-" +
                  cal.get(Calendar.WEEK_OF_MONTH);
            }
         }
      }

      return "d" + rangeDate;
   }

   /**
    * Compare two dates.
    */
   private int compareDate(String date1, String date2) {
      Date date1Value = CalendarUtil.parseStringToDate(date1);
      Date date2Value = CalendarUtil.parseStringToDate(date2);

      if(date1Value == null && date2Value == null) {
         return 0;
      }
      else if(date1Value == null && date2Value != null) {
         return -1;
      }
      else if(date2Value == null && date1Value != null) {
         return 1;
      }

      long result = date1Value.getTime() - date2Value.getTime();

      if(result == 0) {
         return 0;
      }

      return result > 0 ? 1 : -1;
   }

   /**
    * Get the year and month parts.
    */
   private int[] getYM(String date) {
      int idx = date.indexOf("-");
      int idx2 = date.lastIndexOf("-");
      int delta = date.charAt(0) == 'w' || date.charAt(0) == 'm' ||
         date.charAt(0) == 'd' || date.charAt(0) == 'y' ? 1 : 0;
      int year = Integer.parseInt(
         idx == -1 ? date.substring(delta) : date.substring(delta, idx));
      int month = idx == -1 ? -1 : idx2 == idx ?
         Integer.parseInt(date.substring(idx + 1)) :
         Integer.parseInt(date.substring(idx + 1, idx2));
      return new int[] {year, month};
   }

   /**
    * Get the current calendar date.
    */
   public String getCurrentDate1() {
      return currdate1;
   }

   /**
    * Set the current calendar date.
    */
   public void setCurrentDate1(String date) {
      this.currdate1 = date;
   }

   /**
    * Get the current calendar date of the second calendar.
    */
   public String getCurrentDate2() {
      return currdate2;
   }

   /**
    * Set the current calendar date of the second calendar.
    */
   public void setCurrentDate2(String date) {
      this.currdate2 = date;
   }

   /**
    * Get the runtime show type.
    * @return the show type.
    */
   public int getShowType() {
      return typeValue.getIntValue(false, CALENDAR_SHOW_TYPE);
   }

   /**
    * Get the design time show type.
    * @return the show type.
    */
   public int getShowTypeValue() {
      return typeValue.getIntValue(true, CALENDAR_SHOW_TYPE);
   }

   /**
    * Set the runtime show type.
    * @param type the show type.
    */
   public void setShowType(int type) {
      typeValue.setRValue(type);
      typeSValid = true;
   }

   /**
    * Set the design time show type value.
    * @param type the show type value.
    */
   public void setShowTypeValue(int type) {
     this.typeValue.setDValue(type + "");
   }

   /**
    * Get the runtime view mode.
    * @return the view mode.
    */
   public int getViewMode() {
      return modeValue.getIntValue(false, SINGLE_CALENDAR_MODE);
   }

   /**
    * Get the design time view mode.
    * @return the view mode.
    */
   public int getViewModeValue() {
      return modeValue.getIntValue(true, SINGLE_CALENDAR_MODE);
   }

   /**
    * Set the runtime view mode.
    * @param mode the view mode.
    */
   public void setViewMode(int mode) {
      modeValue.setRValue(mode);
      modeSValid = true;
   }

   /**
    * Set the design time view mode value.
    * @param mode the view mode value.
    */
   public void setViewModeValue(int mode) {
      modeValue.setDValue(mode + "");
   }

   /**
    * Check if this runtime calendar is in year view (or monthly view).
    */
   public boolean isYearView() {
      return Boolean.valueOf(yearViewValue.getRuntimeValue(true) + "");
   }

   /**
    * Check if this design time calendar is in year view (or monthly view).
    */
   public boolean getYearViewValue() {
      return Boolean.valueOf(yearViewValue.getDValue());
   }

   /**
    * Set whether to show months (year view) or weeks.
    */
   public void setYearView(boolean year) {
      yearViewValue.setRValue(year);
   }

   /**
    * Set whether to show months (year view) or weeks.
    */
   public void setYearViewValue(boolean year) {
      yearViewValue.setDValue(year + "");
   }

   /**
    * Check if runtime day selection is allowed.
    */
   public boolean isDaySelection() {
      return Boolean.valueOf(daySelectionValue.getRuntimeValue(true) + "");
   }

   /**
    * Check if design time day selection is allowed.
    */
   public boolean getDaySelectionValue() {
      return Boolean.valueOf(daySelectionValue.getDValue());
   }

   /**
    * Set whether runtime day selection is allowed. This is only meaningful in
    * monthly view.
    */
   public void setDaySelection(boolean day) {
      daySelectionValue.setRValue(day);
   }

   /**
    * Set whether design time day selection is allowed. This is only meaningful
    * in monthly view.
    */
   public void setDaySelectionValue(boolean day) {
       daySelectionValue.setDValue(day + "");
   }

   /**
    * If it is period.
    * @return it is period.
    */
   public boolean isPeriod() {
      return period;
   }

   /**
    * Set if it is period.
    * @param period it is period.
    */
   public void setPeriod(boolean period) {
      this.period = period;
   }

   /**
    * Get the group title.
    * @return the title of the checkbox assembly.
    */
   @Override
   public String getTitle() {
      return titleInfo.getTitle(getFormatInfo().getFormat(TITLEPATH), getViewsheet(), getName());
   }

   /**
    * Get the group title value.
    * @return the title value of the calendar assembly.
    */
   @Override
   public String getTitleValue() {
      return titleInfo.getTitleValue();
   }

   /**
    * Set the group title value.
    * @param value the specified group title.
    */
   @Override
   public void setTitleValue(String value) {
      titleInfo.setTitleValue(value);
   }

   /**
    * Set the group title value.
    * @param value the specified group title.
    */
   @Override
   public void setTitle(String value) {
      titleInfo.setTitle(value);
   }

   /**
    * Check whether the calendar title is visible.
    * @return the title visible of the calendar assembly.
    */
   @Override
   public boolean isTitleVisible() {
      return titleInfo.isTitleVisible();
   }

   /**
    * Get the calendar title visible value.
    * @return the title visible value of the calendar assembly.
    */
   @Override
   public boolean getTitleVisibleValue() {
       return titleInfo.getTitleVisibleValue();
   }

   /**
    * Set the calendar title visible value.
    * @param visible the specified calendar title visible.
    */
   @Override
   public void setTitleVisible(boolean visible) {
      titleInfo.setTitleVisible(visible);
   }

   /**
    * Set the group titleVisible value.
    * @param visible the specified visibility.
    */
   @Override
   public void setTitleVisibleValue(boolean visible) {
      titleInfo.setTitleVisibleValue(visible + "");
   }

   /**
    * Get the calendar title height.
    * @return the title height of the calendar assembly.
    */
   @Override
   public int getTitleHeight() {
      return VSDensityDefaults.titleHeight(this, titleInfo.getTitleHeight());
   }

   /**
    * Get the calendar title height value.
    * @return the title height value of the calendar assembly.
    */
   @Override
   public int getTitleHeightValue() {
      return titleInfo.getTitleHeightValue();
   }

   /**
    * Set the calendar title height value.
    * @param value the specified calendar title height.
    */
   @Override
   public void setTitleHeightValue(int value) {
      titleInfo.setTitleHeightValue(value);
   }

   @Override
   public boolean isUserTitleHeight() {
      return titleInfo.isUserTitleHeight();
   }

   @Override
   public void setUserTitleHeight(boolean user) {
      titleInfo.setUserTitleHeight(user);
   }

   /**
    * Set the calendar title height.
    * @param value the specified calendar title height.
    */
   @Override
   public void setTitleHeight(int value) {
      titleInfo.setTitleHeight(value);
   }

   @Override
   public Insets getTitlePadding() {
      return titleInfo.getPadding();
   }

   @Override
   public void setTitlePadding(Insets padding, CompositeValue.Type type) {
      titleInfo.setPadding(padding, type);
   }

   /**
    * Check whether the mode script is valid
    * @return true if valid, otherwise false
    */
   public boolean isModeSValid() {
      return modeSValid;
   }

   /**
    * Rename the depended. This method should be called when an assembly or
    * other named variables are renamed. It updates of the dynamic references
    * to use the new name.
    * @param oname the specified old name.
    * @param nname the specified new name.
    */
   @Override
   public void renameDepended(String oname, String nname, Viewsheet vs) {
      super.renameDepended(oname, nname, vs);

      titleInfo.renameDepended(oname, nname, vs);
   }

   /**
    * Get size scale ratio of this assembly.
    */
   @Override
   public Point2D.Double getSizeScale(Point2D.Double scaleRatio) {
      if(getShowType() == DROPDOWN_SHOW_TYPE) {
         return new Point2D.Double(scaleRatio.x, 1);
      }

      return scaleRatio;
   }

   /**
    * Get the date format for the selected date string.
    */
   public String getSelectedDateFormat() {
      Object val = selectedDateFormatValue.getRuntimeValue(true);
      return val == null || !CalendarUtil.isSepecificalFormats(val + "") &&
              CalendarUtil.invalidCalendarFormat(val + "") ? null : val + "";
   }

   /**
    * Set the date format for the selected date string.
    */
   public void setSelectedDateFormat(String format) {
      if(!CalendarUtil.isSepecificalFormats(format) &&  CalendarUtil.invalidCalendarFormat(format)) {
         format = null;
      }

      selectedDateFormatValue.setRValue(format);
   }

   /**
    * Set the date format for the selected date string.
    */
   public void setSelectedDateFormatValue(String format) {
      if(!CalendarUtil.isSepecificalFormats(format) &&  CalendarUtil.invalidCalendarFormat(format)) {
         format = null;
      }

      selectedDateFormatValue.setDValue(format);
   }

   /**
    * Get the date format for the selected date string.
    */
   public String getSelectedDateFormatValue() {
      Object val = selectedDateFormatValue.getDValue();
      return val == null || !CalendarUtil.isSepecificalFormats(val + "") &&
              CalendarUtil.invalidCalendarFormat(val + "") ? null : val + "";
   }

   /**
    * Write attributes.
    * @param writer the specified writer.
    */
   @Override
   protected void writeAttributes(PrintWriter writer) {
      super.writeAttributes(writer);

      writer.print(" type=\"" + getShowType() + "\"");
      writer.print(" typeValue=\"" + typeValue.getDValue() + "\"");
      writer.print(" mode=\"" + getViewMode() + "\"");
      writer.print(" modeValue=\"" + modeValue.getDValue() + "\"");
      writer.print(" modeSValid=\"" + modeSValid + "\"");
      writer.print(" month=\"" + isYearView() + "\"");
      writer.print(" monthValue=\"" + yearViewValue.getDValue() + "\"");
      writer.print(" daySelection=\"" + isDaySelection() + "\"");
      writer.print(" daySelectionValue=\"" +
         daySelectionValue.getDValue() + "\"");
      writer.print(" period=\"" + period + "\"");
      writer.print(" weekFormat=\"" +
         Tool.encodeHTMLAttribute(String.valueOf(getWeekFormat())) + "\"");
      writer.print(" weekFormatValue=\"" +
         Tool.encodeHTMLAttribute(String.valueOf(weekFormatValue.getDValue())) + "\"");

      // new attributes are only written when they hold a value, so a calendar that was not
      // edited writes the same XML as before the Date field existed
      if(isDateField()) {
         writer.print(" dateControl=\"" + DATE_CONTROL_FIELD + "\"");
      }

      if(quickRangeToken != null) {
         writer.print(" quickRangeToken=\"" + Tool.encodeHTMLAttribute(quickRangeToken) + "\"");
      }

      if(fiscalMonthValue != null && fiscalMonthValue != 1) {
         writer.print(" fiscalYearStartMonth=\"" + fiscalMonthValue + "\"");
      }

      if(fiscalDayValue != null && fiscalDayValue != 1) {
         writer.print(" fiscalYearStartDay=\"" + fiscalDayValue + "\"");
      }

      if(getSelectedDateFormat() != null) {
         writer.print(" selectedDateFormat=\"" + getSelectedDateFormat() + "\"");
      }

      if(selectedDateFormatValue.getDValue() != null) {
         writer.print(" selectedDateFormatValue=\"" + selectedDateFormatValue.getDValue() + "\"");
      }

      if(currdate1 != null) {
         writer.print(" currdate1=\"" + currdate1 + "\"");
      }

      if(currdate2 != null) {
         writer.print(" currdate2=\"" + currdate2 + "\"");
      }

      fixCalendarSize();

      if(runtimePixelSize != null) {
         writer.print(" rtpixelWidth=\"" + runtimePixelSize.width + "\"");
         writer.print(" rtpixelHeight=\"" + runtimePixelSize.height + "\"");
      }
   }

   /**
    * Parse attributes.
    * @param elem the specified xml element.
    */
   @Override
   protected void parseAttributes(Element elem) {
      super.parseAttributes(elem);

      typeValue.setDValue(
         getAttributeStr(elem, "type", CALENDAR_SHOW_TYPE + ""));
      modeValue.setDValue(
         getAttributeStr(elem, "mode", SINGLE_CALENDAR_MODE + ""));
      yearViewValue.setDValue(getAttributeStr(elem, "month", "false"));
      daySelectionValue.setDValue(
         getAttributeStr(elem, "daySelection", "false"));
      period = "true".equals(Tool.getAttribute(elem, "period"));
      currdate1 = Tool.getAttribute(elem, "currdate1");
      currdate2 = Tool.getAttribute(elem, "currdate2");
      weekFormatValue.setDValue(getAttributeStr(elem, "weekFormat", null));
      selectedDateFormatValue.setDValue(getAttributeStr(elem, "selectedDateFormat", null));
      setDateControlValue(Tool.getAttribute(elem, "dateControl"));
      String token = Tool.getAttribute(elem, "quickRangeToken");
      quickRangeToken = token == null || token.isEmpty() ? null : token;
      parseFiscalStart(Tool.getAttribute(elem, "fiscalYearStartMonth"),
                       Tool.getAttribute(elem, "fiscalYearStartDay"));
   }

   // a value outside the range loads as the default month, or the month's last day: the quick
   // ranges never roll a day into the next month (Bug #85489)
   private void parseFiscalStart(String month, String day) {
      fiscalMonthValue = null;
      fiscalDayValue = null;

      if(month != null && !month.isEmpty()) {
         Integer value = parseInt(month);

         if(value == null || value < 1 || value > 12) {
            LOG.warn("Fiscal year start month {} ignored.", month);
         }
         else {
            fiscalMonthValue = value;
         }
      }

      if(day != null && !day.isEmpty()) {
         Integer value = parseInt(day);
         int max = CalendarQuickRange.maxFiscalStartDay(
            fiscalMonthValue == null ? 1 : fiscalMonthValue);

         if(value == null || value < 1) {
            LOG.warn("Fiscal year start day {} ignored.", day);
         }
         else if(value > max) {
            LOG.warn("Fiscal year start day {} ignored.", day);
            fiscalDayValue = max;
         }
         else {
            fiscalDayValue = value;
         }
      }
   }

   private static Integer parseInt(String value) {
      try {
         return Integer.valueOf(value.trim());
      }
      catch(NumberFormatException ex) {
         return null;
      }
   }

   /**
    * Write contents.
    * @param writer the specified writer.
    */
   @Override
   protected void writeContents(PrintWriter writer) {
      super.writeContents(writer);

      if(column != null) {
         column.writeXML(writer);
      }

      if(dates != null && dates.length > 0) {
         writer.print("<dates>");

         for(int i = 0; i < dates.length; i++) {
            writer.print("<date>");
            writer.print("<![CDATA[" + dates[i] + "]]>");
            writer.print("</date>");
         }

         writer.println("</dates>");
      }

      // Bug #56350, don't save the range unless using period. if not period, the range needs to
      // come from the data, otherwise the calendar needs to be cleared everytime to get the
      // correct range. basically, don't save the range unless it comes from the user.
      if(period && range != null && range.length == 2) {
         writer.print("<range>");
         writer.print("<min>");
         writer.print("<![CDATA[" + range[0] + "]]>");
         writer.print("</min>");
         writer.print("<max>");
         writer.print("<![CDATA[" + range[1] + "]]>");
         writer.print("</max>");
         writer.println("</range>");
      }

      writer.print("<userDefinedRange>");

      if(userDefinedMin.getDValue() != null) {
         writer.print("<min>");
         writer.print("<![CDATA[" + Tool.cdataText(userDefinedMin.getDValue()) + "]]>");
         writer.print("</min>");
      }


      if(userDefinedMax.getDValue() != null) {
         writer.print("<max>");
         writer.print("<![CDATA[" + Tool.cdataText(userDefinedMax.getDValue()) + "]]>");
         writer.print("</max>");
      }

      writer.println("</userDefinedRange>");

      if(quickRangeEntriesValue != null && !quickRangeEntriesValue.isEmpty()) {
         writer.print("<quickRangeEntries>");

         for(CalendarQuickRangeEntry entry : quickRangeEntriesValue) {
            writer.print("<entry label=\"" + Tool.encodeHTMLAttribute(entry.label()) + "\">");
            writeBound(writer, "from", entry.from());
            writeBound(writer, "to", entry.to());
            writer.print("</entry>");
         }

         writer.println("</quickRangeEntries>");
      }

      // absent means the eight original built-ins are on, an empty element means Quick ranges
      // is off
      List<String> builtIns = quickRangeBuiltInsOverride != null ?
         quickRangeBuiltInsOverride : quickRangeBuiltInsValue;

      if(builtIns != null) {
         writer.print("<quickRangeBuiltIns>");

         for(String id : builtIns) {
            writer.print("<id><![CDATA[" + id + "]]></id>");
         }

         writer.println("</quickRangeBuiltIns>");
      }

      titleInfo.writeXML(writer, getFormatInfo().getFormat(TITLEPATH),
         getViewsheet(), getName());
   }

   private static void writeBound(PrintWriter writer, String tag,
                                  CalendarQuickRangeEntry.Bound bound)
   {
      if(bound.isFixed()) {
         writer.print("<" + tag + " date=\"" + bound.date() + "\"/>");
      }
      else {
         writer.print("<" + tag + " anchor=\"" + Tool.encodeHTMLAttribute(bound.anchor()) +
                      "\" offset=\"" + bound.offset() + "\" unit=\"" +
                      Tool.encodeHTMLAttribute(bound.unit()) + "\"/>");
      }
   }

   private static CalendarQuickRangeEntry.Bound parseBound(Element elem) {
      if(elem == null) {
         return null;
      }

      String anchor = Tool.getAttribute(elem, "anchor");

      if(anchor != null) {
         String offset = Tool.getAttribute(elem, "offset");
         Integer value = offset == null ? Integer.valueOf(0) : parseInt(offset);
         return value == null ? null : CalendarQuickRangeEntry.Bound.relative(
            anchor, value, Tool.getAttribute(elem, "unit"));
      }

      try {
         return CalendarQuickRangeEntry.Bound.fixed(
            LocalDate.parse(Tool.getAttribute(elem, "date")));
      }
      catch(Exception ex) {
         return null;
      }
   }

   /**
    * Parse contents.
    * @param elem the specified xml element.
    * @param isSiteAdminImport flag to force into current organization if site admin.
    */
   @Override
   protected void parseContents(Element elem, boolean isSiteAdminImport) throws Exception {
      super.parseContents(elem, isSiteAdminImport);

      Element cnode = Tool.getChildNodeByTagName(elem, "dataRef");

      if(cnode != null) {
         column = AbstractDataRef.createDataRef(cnode);
      }

      Element dnode = Tool.getChildNodeByTagName(elem, "dates");

      if(dnode != null) {
         NodeList dlist = Tool.getChildNodesByTagName(dnode, "date");

         if(dlist != null && dlist.getLength() > 0) {
            dates = new String[dlist.getLength()];

            for(int i = 0; i < dlist.getLength(); i++) {
               dates[i] = Tool.getValue(dlist.item(i));
            }
         }
      }

      Element rnode = Tool.getChildNodeByTagName(elem, "range");

      if(rnode != null) {
         range = new String[2];
         Element mnode = Tool.getChildNodeByTagName(rnode, "min");
         range[0] = Tool.getValue(mnode);
         mnode = Tool.getChildNodeByTagName(rnode, "max");
         range[1] = Tool.getValue(mnode);
      }

      Element userDefinedRangeNode = Tool.getChildNodeByTagName(elem, "userDefinedRange");

      if(userDefinedRangeNode != null) {
         userDefinedMin.setDValue(Tool.getChildValueByTagName(userDefinedRangeNode, "min"));
         userDefinedMax.setDValue(Tool.getChildValueByTagName(userDefinedRangeNode, "max"));
      }

      Element builtInsNode = Tool.getChildNodeByTagName(elem, "quickRangeBuiltIns");

      if(builtInsNode != null) {
         List<String> builtIns = new ArrayList<>();
         NodeList ids = Tool.getChildNodesByTagName(builtInsNode, "id");

         for(int i = 0; i < ids.getLength(); i++) {
            builtIns.add(Tool.getValue(ids.item(i)));
         }

         quickRangeBuiltInsValue = builtIns;
      }

      Element entriesNode = Tool.getChildNodeByTagName(elem, "quickRangeEntries");

      if(entriesNode != null) {
         List<CalendarQuickRangeEntry> entries = new ArrayList<>();
         NodeList nodes = Tool.getChildNodesByTagName(entriesNode, "entry");

         for(int i = 0; i < nodes.getLength(); i++) {
            Element node = (Element) nodes.item(i);
            entries.add(new CalendarQuickRangeEntry(
               Tool.getAttribute(node, "label"),
               parseBound(Tool.getChildNodeByTagName(node, "from")),
               parseBound(Tool.getChildNodeByTagName(node, "to"))));
         }

         // English names only: a stored entry is not lost because of who opens the file
         quickRangeEntriesValue = CalendarQuickRangeEntry.usable(entries, null);
      }

      titleInfo = new TitleInfo();
      titleInfo.parseXML(elem, getLegacyTitleHeight());
   }

   /**
    * Clone this object.
    * @param shallow <tt>true</tt> to perform shallow clone,
    * <tt>false</tt> to perform deep clone.
    * @return the cloned object.
    */
   @Override
   public CalendarVSAssemblyInfo clone(boolean shallow) {
      try {
         CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) super.clone(shallow);

         if(!shallow) {
            if(column != null) {
               info.column = (DataRef) column.clone();
            }

            if(titleInfo != null) {
               info.titleInfo = (TitleInfo) titleInfo.clone();
            }

            if(yearViewValue != null) {
               info.yearViewValue = (DynamicValue) yearViewValue.clone();
            }

            if(modeValue != null) {
               info.modeValue = (DynamicValue2) modeValue.clone();
            }

            if(typeValue != null) {
               info.typeValue = (DynamicValue2) typeValue.clone();
            }

            if(daySelectionValue != null) {
               info.daySelectionValue = (DynamicValue) daySelectionValue.clone();
            }

            if(weekFormatValue != null) {
               info.weekFormatValue = (DynamicValue) weekFormatValue.clone();
            }

            if(selectedDateFormatValue != null) {
               info.selectedDateFormatValue = (DynamicValue) selectedDateFormatValue.clone();
            }

            if(userDefinedMin != null) {
               info.userDefinedMin = (DynamicValue) userDefinedMin.clone();
            }

            if(userDefinedMax != null) {
               info.userDefinedMax = (DynamicValue) userDefinedMax.clone();
            }

            info.dates = (String[]) dates.clone();

            if(quickRangeBuiltInsValue != null) {
               info.quickRangeBuiltInsValue = new ArrayList<>(quickRangeBuiltInsValue);
            }

            if(quickRangeBuiltInsOverride != null) {
               info.quickRangeBuiltInsOverride = new ArrayList<>(quickRangeBuiltInsOverride);
            }

            info.quickRangeEntriesValue = copyList(quickRangeEntriesValue);
            info.quickRangeEntriesOverride = copyList(quickRangeEntriesOverride);

            if(range != null) {
               info.range = (String[]) range.clone();
            }
         }

         return info;
      }
      catch(Exception ex) {
         LOG.error("Failed to clone CalendarVSAssemblyInfo", ex);
      }

      return null;
   }

   /**
    * Copy the assembly info.
    * @param info the specified viewsheet assembly info.
    * @return the hint to reset view, data or worksheet data.
    */
   @Override
   public int copyInfo(VSAssemblyInfo info) {
      CalendarVSAssemblyInfo sinfo = (CalendarVSAssemblyInfo) info;
      boolean schanged = !Tool.equals(column, sinfo.column) ||
         !Tool.equals(getTableName(), sinfo.getTableName());
      boolean ychanged = !Tool.equals(getYearViewValue(), sinfo.getYearViewValue());
      boolean mchanged = getViewModeValue() != sinfo.getViewModeValue();
      boolean bchanged = !Tool.equals(getQuickRangeBuiltIns(), sinfo.getQuickRangeBuiltIns());
      int hint = super.copyInfo(info);

      // if source changed, let's discard selected date
      if(schanged) {
         setDates(null);
         setPeriod(false);
      }
      else if(ychanged) {
         setDates(null);
      }
      // a mode change clears the dates and the quick range, nothing else (Bug #85437)
      // unless the info that is copied in says its selection is meant for the new mode (the
      // property dialog stores a Mode change and a Default quick range in one save)
      else if(mchanged && isDateField() && !sinfo.selectionForNewMode) {
         setDates(null);
      }
      // switching the built-in of the stored quick range off clears it and the dates
      else if(bchanged && quickRangeToken != null && isDateField() &&
         !isQuickRangeConfigured(quickRangeToken))
      {
         setDates(null);
      }

      return hint;
   }

   /**
    * Copy the input data part assembly info.
    * @param info the specified viewsheet assembly info.
    * @return new hint.
    */
   @Override
   protected int copyInputDataInfo(VSAssemblyInfo info, int hint) {
      hint = super.copyInputDataInfo(info, hint);
      CalendarVSAssemblyInfo sinfo = (CalendarVSAssemblyInfo) info;

      if(!Tool.equals(column, sinfo.column)) {
         column = sinfo.column;
         hint |= VSAssembly.INPUT_DATA_CHANGED;
         hint |= VSAssembly.BINDING_CHANGED;
      }

      return hint;
   }

   /**
    * Copy the view part assembly info.
    * @param info the specified viewsheet assembly info.
    * @return <tt>true</tt> if changed, <tt>false</tt> otherwise.
    */
   @Override
   protected boolean copyViewInfo(VSAssemblyInfo info, boolean deep) {
      boolean result = super.copyViewInfo(info, deep);
      CalendarVSAssemblyInfo sinfo = (CalendarVSAssemblyInfo) info;

      if(!typeValue.equals(sinfo.typeValue) ||
         getShowType() != sinfo.getShowType()) {
         // set the default formatting based on type. Both prototypes are JVM-wide statics: clone
         // before installing, or a later format edit on this assembly mutates the prototype and
         // every calendar created afterwards inherits it. The guard compares against the prototype
         // as seeded for this assembly's mark, because a seeded format is not equal to a raw one
         VizContext ctx = VizContext.of(this);

         if(getShowType() == CALENDAR_SHOW_TYPE) {
            if(getFormatInfo().equals(seededPrototype(normalDefault, ctx))) {
               setFormatInfo(seededPrototype(dropdownDefault, ctx));
            }
         }
         else if(getFormatInfo().equals(seededPrototype(dropdownDefault, ctx))) {
            setFormatInfo(seededPrototype(normalDefault, ctx));
         }

         typeSValid = sinfo.typeSValid;
         typeValue = (DynamicValue2)sinfo.typeValue.clone();
         result = true;
      }

      if(!modeValue.equals(sinfo.modeValue) ||
         getViewMode() != sinfo.getViewMode())
      {
         modeValue = (DynamicValue2)sinfo.modeValue.clone();
         modeSValid = sinfo.modeSValid;
         result = true;
      }

      if(!yearViewValue.equals(sinfo.yearViewValue) ||
         isYearView() != sinfo.isYearView())
      {
         yearViewValue = (DynamicValue) sinfo.yearViewValue.clone();
         result = true;
      }

      if(!Tool.equals(titleInfo, sinfo.titleInfo)) {
         titleInfo = (TitleInfo) sinfo.titleInfo.clone();
         result = true;
      }

      if(!Tool.equals(currdate1, sinfo.currdate1)) {
         currdate1 = sinfo.currdate1;
         result = true;
      }

      if(!Tool.equals(currdate2, sinfo.currdate2)) {
         currdate2 = sinfo.currdate2;
         result = true;
      }

      // dates changes should both view and output changes
      if(!Tool.equals(dates, sinfo.dates)) {
         result = true;
      }

      if(!Tool.equals(runtimePixelSize, sinfo.runtimePixelSize)) {
         runtimePixelSize = sinfo.runtimePixelSize;
         result = true;
      }

      if(!Tool.equals(weekFormatValue, sinfo.weekFormatValue) ||
         !Tool.equals(getWeekFormat(), sinfo.getWeekFormat()))
      {
         weekFormatValue = sinfo.weekFormatValue;
         result = true;
      }

      if(!Tool.equals(selectedDateFormatValue, sinfo.selectedDateFormatValue) ||
         !Tool.equals(getSelectedDateFormat(), sinfo.getSelectedDateFormat()))
      {
         selectedDateFormatValue = sinfo.selectedDateFormatValue;
         result = true;
      }

      if(!Tool.equals(userDefinedMin, sinfo.userDefinedMin) ) {
         userDefinedMin = sinfo.userDefinedMin;
         result = true;
      }

      if(!Tool.equals(userDefinedMax, sinfo.userDefinedMax) ) {
         userDefinedMax = sinfo.userDefinedMax;
         result = true;
      }

      if(!Tool.equals(dateControlValue, sinfo.dateControlValue) ||
         !Tool.equals(dateControlOverride, sinfo.dateControlOverride))
      {
         dateControlValue = sinfo.dateControlValue;
         dateControlOverride = sinfo.dateControlOverride;
         result = true;
      }

      if(!Tool.equals(quickRangeBuiltInsValue, sinfo.quickRangeBuiltInsValue) ||
         !Tool.equals(quickRangeBuiltInsOverride, sinfo.quickRangeBuiltInsOverride))
      {
         quickRangeBuiltInsValue = copyList(sinfo.quickRangeBuiltInsValue);
         quickRangeBuiltInsOverride = copyList(sinfo.quickRangeBuiltInsOverride);
         result = true;
      }

      if(!Tool.equals(fiscalMonthValue, sinfo.fiscalMonthValue) ||
         !Tool.equals(fiscalMonthOverride, sinfo.fiscalMonthOverride) ||
         !Tool.equals(fiscalDayValue, sinfo.fiscalDayValue) ||
         !Tool.equals(fiscalDayOverride, sinfo.fiscalDayOverride))
      {
         fiscalMonthValue = sinfo.fiscalMonthValue;
         fiscalMonthOverride = sinfo.fiscalMonthOverride;
         fiscalDayValue = sinfo.fiscalDayValue;
         fiscalDayOverride = sinfo.fiscalDayOverride;
         result = true;
      }

      if(!Objects.equals(quickRangeEntriesValue, sinfo.quickRangeEntriesValue) ||
         !Objects.equals(quickRangeEntriesOverride, sinfo.quickRangeEntriesOverride))
      {
         quickRangeEntriesValue = copyList(sinfo.quickRangeEntriesValue);
         quickRangeEntriesOverride = copyList(sinfo.quickRangeEntriesOverride);
         result = true;
      }

      return result;
   }

   /**
    * Copy the output data part assembly info.
    * @param info the specified viewsheet assembly info.
    * @return <tt>true</tt> if changed, <tt>false</tt> otherwise.
    */
   @Override
   protected boolean copyOutputDataInfo(VSAssemblyInfo info) {
      boolean result = super.copyOutputDataInfo(info);
      CalendarVSAssemblyInfo sinfo = (CalendarVSAssemblyInfo) info;

      if(!Tool.equals(dates, sinfo.dates)) {
         dates = sinfo.dates;
         result = true;
      }

      if(period != sinfo.period) {
         period = sinfo.period;
         result = true;
      }

      // the quick range goes with the dates it resolved to
      if(!Tool.equals(quickRangeToken, sinfo.quickRangeToken)) {
         quickRangeToken = sinfo.quickRangeToken;
         result = true;
      }

      // this changes condition
      if(!daySelectionValue.equals(sinfo.daySelectionValue))
      {
         daySelectionValue = (DynamicValue) sinfo.daySelectionValue.clone();
         dates = new String[0]; // clear when selection mode is changed
         quickRangeToken = null;
         result = true;
      }
      else if(isDaySelection() != sinfo.isDaySelection()) {
         setDaySelectionValue(sinfo.isDaySelection());
         result = true;
      }

      return result;
   }

   @Override
   public List<DynamicValue> getDynamicValues() {
      List<DynamicValue> list = super.getDynamicValues();
      list.add(userDefinedMin);
      list.add(userDefinedMax);

      return list;
   }

   /**
    * Get the view dynamic values.
    * @return the view dynamic values.
    */
   @Override
   public List<DynamicValue> getViewDynamicValues(boolean all) {
      List<DynamicValue> list = super.getViewDynamicValues(all);
      list.addAll(titleInfo.getViewDynamicValues());

      return list;
   }

   /**
    * Get display value.
    */
   public String getDisplayValue() {
      return getDisplayValue(false);
   }

   /**
    * Get display value.
    * @param onlyList only get the selected values, not include title,
    * and not restrict by visible properties.
    * @return the string to represent the selected value.
    */
   public String getDisplayValue(boolean onlyList) {
      if(!isEnabled() && onlyList) {
         return null;
      }

      StringBuilder sb = new StringBuilder();
      String[] dates = getDates();
      boolean dual = getViewMode() == DOUBLE_CALENDAR_MODE;
      boolean period = isPeriod() && dual;
      boolean range = dual && !period;

      if(dates.length == 0) {
         return !onlyList ? getTitle() : null;
      }

      String[] limitRange = getRange();
      Date min = null;
      Date max = null;

      if(limitRange != null && limitRange.length > 0 && limitRange[0] != null) {
         try {
            min = CalendarUtil.parseStringToDate(limitRange[0]);
         }
         catch(Exception ignore){
         }
      }

      if(limitRange != null && limitRange.length > 1 && limitRange[1] != null) {
         try {
            max = CalendarUtil.parseStringToDate(limitRange[1]);
         }
         catch(Exception ignore){
         }
      }

      for(int i = 0; i < dates.length; i++) {
         Date start = CalendarVSAssembly.parseDate(dates[i], true);
         Calendar cal1 = CoreTool.calendar.get();
         cal1.setTime(start);
         int month1 = cal1.get(Calendar.MONTH) + 1;

         if(i > 0) {
            sb.append(period ? " & " : (range ? CalendarUtil.rangeSpliter : ","));
         }

         if(dates[i].startsWith("y")) {
            sb.append(cal1.get(Calendar.YEAR));
         }
         else if(dates[i].startsWith("m")) {
            sb.append(cal1.get(Calendar.YEAR) + "-" + month1);
         }
         else if(dates[i].startsWith("w")) {
            Date end = CalendarVSAssembly.parseDate(dates[i], false);
            Calendar cal2 = new GregorianCalendar();

            cal2.setTime(new Date(end.getTime() - 24 * 60 * 60 * 1000));

            // use the end of the week for the range
            if(range && i > 0) {
               cal1 = cal2;
            }

            Date currentDate = cal1.getTime();
            Date endDate = cal2.getTime();

            if(i == 0 && min != null && currentDate.getTime() < min.getTime() &&
               endDate.getTime() > min.getTime())
            {
               cal1.setTime(min);
            }
            else if(i > 0 && max != null && currentDate.getTime() > max.getTime() &&
               max.getTime() > start.getTime())
            {
               cal1.setTime(max);
            }

            sb.append(cal1.get(Calendar.YEAR) + "-");

            int month2 = cal2.get(Calendar.MONTH) + 1;
            if(cal1.get(Calendar.YEAR) == cal2.get(Calendar.YEAR)) {
               sb.append((cal1.get(Calendar.MONTH) + 1) + "-");

               if(cal1.get(Calendar.MONTH) == cal2.get(Calendar.MONTH)) {
                  sb.append(cal1.get(Calendar.DAY_OF_MONTH));

                  if(!range) {
                     sb.append("." + cal2.get(Calendar.DAY_OF_MONTH));
                  }
                  else if(dates.length == 1){
                     sb.append(CalendarUtil.rangeSpliter + cal1.get(Calendar.YEAR) + "-" +
                     (cal1.get(Calendar.MONTH) + 1) + "-" +
                      cal2.get(Calendar.DAY_OF_MONTH)
                     );
                  }
               }
               else {
                  sb.append(cal1.get(Calendar.DAY_OF_MONTH));

                  if(!range) {
                     sb.append("." + month2 + "-" +
                               cal2.get(Calendar.DAY_OF_MONTH));
                  }
                  else if(dates.length == 1){
                     sb.append(CalendarUtil.rangeSpliter + cal1.get(Calendar.YEAR) + "-" +
                     (cal1.get(Calendar.MONTH) + 2) + "-" +
                      cal2.get(Calendar.DAY_OF_MONTH)
                     );
                  }
               }
            }
            else if(cal1.get(Calendar.MONTH) == cal2.get(Calendar.MONTH)) {
               sb.append(month1 + "-");
               sb.append(cal1.get(Calendar.DAY_OF_MONTH));

               if(!range) {
                  sb.append("." + month2 + "-" +
                            cal2.get(Calendar.DAY_OF_MONTH));
               }
            }
            else {
               sb.append(month1 + "-");
               sb.append(cal1.get(Calendar.DAY_OF_MONTH));

               if(!range) {
                  sb.append("." + cal2.get(Calendar.YEAR) + "-" +
                            month2 + "-" + cal2.get(Calendar.DAY_OF_MONTH));
               }
               else if(dates.length == 1){
                     sb.append(CalendarUtil.rangeSpliter + (cal1.get(Calendar.YEAR) + 1 ) + "-" +
                     (cal1.get(Calendar.MONTH) + 1) + "-" +
                      cal2.get(Calendar.DAY_OF_MONTH)
                     );
               }
            }
         }
         else if(dates[i].startsWith("d")) {
            sb.append(cal1.get(Calendar.YEAR) + "-" + month1 + "-" +
            cal1.get(Calendar.DAY_OF_MONTH));
         }
      }

      String dateFormat = CalendarUtil.getCalendarSelectedDateFormat(this);
      String dateString = CalendarUtil.formatSelectedDates(sb.toString(), dateFormat,
         getViewMode() == CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE,
         isPeriod(), !isYearView());

      if(!onlyList && getTitle() != null) {
         return getTitle() + ": " + dateString;
      }

      return dateString;
   }

   /**
    * Fix calendar display size.
    */
   public void fixCalendarSize() {
      // a Date field never doubles its box and has the closed field height (Bug #85437)
      if(!typeSValid && !modeSValid || isDateField()) {
         return;
      }

      Dimension pixel = runtimePixelSize == null ? getPixelSize() : runtimePixelSize;
      runtimePixelSize = pixel = pixel == null ?
         new Dimension(3 * 70, DEFAULT_CALENDAR_HEIGHT) : pixel;

      if(modeSValid && !(getViewMode() + "").equals(modeValue.getDValue())) {
         if(getViewMode() == DOUBLE_CALENDAR_MODE  &&
            getShowType() == DROPDOWN_SHOW_TYPE)
         {
            runtimePixelSize = new Dimension(pixel.width, DEFAULT_CALENDAR_ROW_HEIGHT);
         }
         else if(getViewMode() == DOUBLE_CALENDAR_MODE  &&
            getShowType() == CALENDAR_SHOW_TYPE)
         {
            runtimePixelSize = new Dimension(pixel.width * 2, pixel.height);
         }
         else if(getViewMode() == SINGLE_CALENDAR_MODE &&
            getShowType() == DROPDOWN_SHOW_TYPE)
         {
            runtimePixelSize = new Dimension(pixel.width / 2, DEFAULT_CALENDAR_ROW_HEIGHT);
         }
         else if(getViewMode() == SINGLE_CALENDAR_MODE &&
            getShowType() == CALENDAR_SHOW_TYPE)
         {
            runtimePixelSize = new Dimension(pixel.width / 2, pixel.height);
         }
      }

      if(getShowType() == DROPDOWN_SHOW_TYPE) {
         runtimePixelSize = new Dimension(runtimePixelSize.width, DEFAULT_CALENDAR_ROW_HEIGHT);
      }
      else if(getShowType() == CALENDAR_SHOW_TYPE) {
         runtimePixelSize = new Dimension(runtimePixelSize.width,
                                          fitCalendarHeightToTitle(DEFAULT_CALENDAR_HEIGHT));
      }

      setPixelSize(runtimePixelSize);
   }

   /**
    * Get the pixel height a calendar show type calendar needs so that its title
    * does not take up the whole height. The title is drawn inside the pixel
    * height, so a title as tall as the height (or taller) leaves no room for the
    * calendar body, and the rendered calendar grows past its pixel height.
    *
    * @param height the current pixel height.
    *
    * @return the height, or the title height plus the calendar body height if the
    *         title would not leave any room for the body.
    */
   public int fitCalendarHeightToTitle(int height) {
      int titleHeight = getTitleHeight();
      return titleHeight >= height ? titleHeight + CALENDAR_BODY_HEIGHT : height;
   }

   private static FormatInfo normalDefault = new FormatInfo();
   private static FormatInfo dropdownDefault = new FormatInfo();
   public static final TableDataPath CALENDAR_TITLE_PATH =
      new TableDataPath(-1, TableDataPath.CALENDAR_TITLE);
   public static final TableDataPath CALENDAR_YEAR_PATH =
      new TableDataPath(-1, TableDataPath.YEAR_CALENDAR);
   public static final TableDataPath CALENDAR_MONTH_PATH =
      new TableDataPath(-1, TableDataPath.MONTH_CALENDAR);

   // setup the default formats
   static {
      VSCompositeFormat format = new VSCompositeFormat();
      VSCompositeFormat tformat = new VSCompositeFormat();
      Insets borders = new Insets(StyleConstants.THIN_LINE,
                                  StyleConstants.THIN_LINE,
                                  StyleConstants.THIN_LINE,
                                  StyleConstants.THIN_LINE);
      BorderColors bcolors = new BorderColors(DEFAULT_BORDER_COLOR,
                                              DEFAULT_BORDER_COLOR,
                                              DEFAULT_BORDER_COLOR,
                                              DEFAULT_BORDER_COLOR);

      format.getDefaultFormat().setBordersValue(borders);
      format.getDefaultFormat().setBorderColorsValue(bcolors);
      format.getDefaultFormat().setFontValue(getDefaultFont(Font.BOLD, 10));
      format.getDefaultFormat().setRoundCornerValue(10);
      format.getCSSFormat().setCSSType(CSSConstants.CALENDAR);
      tformat.getDefaultFormat().setFontValue(getDefaultFont(Font.BOLD, 11));
      tformat.getDefaultFormat().setBordersValue(new Insets(0, 0, StyleConstants.THIN_LINE, 0));
      tformat.getDefaultFormat().setBorderColorsValue(
         new BorderColors(DEFAULT_BORDER_COLOR, new Color(0xC0C0C0),
                          DEFAULT_BORDER_COLOR, DEFAULT_BORDER_COLOR));
      tformat.getDefaultFormat().setBackgroundValue(DEFAULT_TITLE_BG);
      tformat.getDefaultFormat().setAlignmentValue(StyleConstants.H_LEFT | StyleConstants.V_CENTER);
      tformat.getCSSFormat().setCSSType(CSSConstants.CALENDAR + CSSConstants.TITLE);
      normalDefault.setFormat(OBJECTPATH, format);
      normalDefault.setFormat(TITLEPATH, tformat);

      VSCompositeFormat titleFormat = new VSCompositeFormat();
      titleFormat.getCSSFormat().setCSSType(CSSConstants.CALENDAR_HEADER);
      titleFormat.getDefaultFormat().setAlignmentValue((StyleConstants.V_CENTER |
                                                        StyleConstants.CENTER));
      titleFormat.getDefaultFormat().setBordersValue(new Insets(0, 0,
                                                                StyleConstants.THIN_LINE, 0));
      titleFormat.getDefaultFormat().setBorderColorsValue(bcolors);
      normalDefault.setFormat(CALENDAR_TITLE_PATH, titleFormat);

      VSCompositeFormat yearFormat = new VSCompositeFormat();
      yearFormat.getDefaultFormat().setFontValue(getDefaultFont(Font.BOLD, 18));
      yearFormat.getCSSFormat().setCSSType(CSSConstants.CALENDAR_MONTHS);
      yearFormat.getDefaultFormat().setAlignmentValue(StyleConstants.CENTER |
                                                      StyleConstants.V_CENTER);
      normalDefault.setFormat(CALENDAR_YEAR_PATH, yearFormat);

      VSCompositeFormat monthFormat = new VSCompositeFormat();
      monthFormat.getCSSFormat().setCSSType(CSSConstants.CALENDAR_DAYS);
      monthFormat.getDefaultFormat().setAlignmentValue(StyleConstants.H_CENTER | StyleConstants.V_CENTER);
      normalDefault.setFormat(CALENDAR_MONTH_PATH, monthFormat);

      format = new VSCompositeFormat();
      tformat = new VSCompositeFormat();

      format.getDefaultFormat().setFontValue(getDefaultFont(Font.BOLD, 10));
      format.getDefaultFormat().setBordersValue(borders);
      format.getDefaultFormat().setBorderColorsValue(bcolors);
      format.getDefaultFormat().setBackgroundValue("0xffffff");
      format.getCSSFormat().setCSSType(CSSConstants.CALENDAR);

      tformat.getDefaultFormat().setFontValue(getDefaultFont(Font.BOLD, 11));
      tformat.getDefaultFormat().setBordersValue(borders);
      tformat.getDefaultFormat().setBorderColorsValue(bcolors);
      tformat.getDefaultFormat().setBackgroundValue("0xffffff");
      tformat.getCSSFormat().setCSSType(CSSConstants.CALENDAR +
         CSSConstants.TITLE);
      dropdownDefault.setFormat(OBJECTPATH, format);
      dropdownDefault.setFormat(TITLEPATH, tformat);
   }

   /**
    * Get the object css default type.
    */
   @Override
   public String getObjCSSType() {
      return CSSConstants.CALENDAR;
   }

   /**
    * Reset runtime values.
    */
   @Override
   public void resetRuntimeValues() {
      super.resetRuntimeValues();

      typeValue.setRValue(null);
      modeValue.setRValue(null);
      yearViewValue.setRValue(null);
      daySelectionValue.setRValue(null);
      titleInfo.resetRuntimeValues();
      weekFormatValue.setRValue(null);
      selectedDateFormatValue.setRValue(null);
      userDefinedMin.setRValue(null);
      userDefinedMax.setRValue(null);
      dateControlOverride = null;
      quickRangeBuiltInsOverride = null;
      fiscalMonthOverride = null;
      fiscalDayOverride = null;
      quickRangeEntriesOverride = null;
   }

   public boolean isScriptValue() {
      return scriptValue;
   }

   public void setScriptValue(boolean scriptValue) {
      this.scriptValue = scriptValue;
   }

   /**
    * Get the user defined runtime min value.
    *
    * @return min date value.
    */
   public Object getMin() {
      return userDefinedMin.getRValue();
   }

   private String formatDefinedRangeDate(Object date) {
      Calendar cal = new GregorianCalendar();
      Date dateValue = null;

      if(date instanceof Date) {
         dateValue = (Date) date;
      }
      else if(date instanceof String) {
         dateValue = CalendarUtil.parseStringToDate(date.toString(), true);
      }

      if(dateValue != null) {
         cal.setTime(dateValue);

         return cal.get(Calendar.YEAR) + "-" +
            cal.get(Calendar.MONTH) + "-" + cal.get(Calendar.DAY_OF_MONTH);
      }

      return null;
   }

   /**
    * Get the user defined min value.
    *
    * @return min date value string width yyyy-MM-dd format.
    */
   public String getMinValue() {
      return userDefinedMin.getDValue();
   }

   /**
    * Get the user defined max runtime value.
    *
    * @return max date value
    */
   public Object getMax() {
      return userDefinedMax.getRValue();
   }

   /**
    * Get the user defined max value.
    *
    * @return max date value string width yyyy-MM-dd format.
    */
   public String getMaxValue() {
      return userDefinedMax.getDValue();
   }

   /**
    * Set the user defined runtime min value.
    *
    * @param min date value string width yyyy-MM-dd format
    */
   public void setMin(String min) {
      userDefinedMin.setRValue(min);
   }

   /**
    * Set the user defined max runtime value.
    *
    * @param max date value string width yyyy-MM-dd format
    */
   public void setMax(String max) {
      userDefinedMax.setRValue(max);
   }

   /**
    * Set the user defined min value.
    *
    * @param min date value string width yyyy-MM-dd format
    */
   public void setMinValue(String min) {
      userDefinedMin.setDValue(min);
   }

   /**
    * Set the user defined max value.
    *
    * @param max date value string width yyyy-MM-dd format
    */
   public void setMaxValue(String max) {
      userDefinedMax.setDValue(max);
   }

   // ---------------------------------------------------------------------------------------
   // Date field (Bug #85437)
   // ---------------------------------------------------------------------------------------

   /**
    * Get the runtime control kind.
    *
    * @return {@link #DATE_CONTROL_FIELD} or {@link #DATE_CONTROL_CLASSIC}, never null.
    */
   public String getDateControl() {
      String kind = dateControlOverride != null ? dateControlOverride : dateControlValue;
      return DATE_CONTROL_FIELD.equals(kind) ? DATE_CONTROL_FIELD : DATE_CONTROL_CLASSIC;
   }

   /**
    * Get the design time control kind.
    *
    * @return {@link #DATE_CONTROL_FIELD} or {@link #DATE_CONTROL_CLASSIC}, never null.
    */
   public String getDateControlValue() {
      return DATE_CONTROL_FIELD.equals(dateControlValue) ? DATE_CONTROL_FIELD :
         DATE_CONTROL_CLASSIC;
   }

   /**
    * Set the runtime control kind, any value other than "field" (case is ignored) is classic.
    */
   public void setDateControl(String kind) {
      dateControlOverride = isFieldName(kind) ? DATE_CONTROL_FIELD : DATE_CONTROL_CLASSIC;
   }

   /**
    * Set the design time control kind. Classic is stored as absent so that a calendar that is
    * not a Date field writes nothing new.
    */
   public void setDateControlValue(String kind) {
      dateControlValue = isFieldName(kind) ? DATE_CONTROL_FIELD : null;
   }

   private static boolean isFieldName(String kind) {
      return kind != null && DATE_CONTROL_FIELD.equalsIgnoreCase(kind.trim());
   }

   /**
    * Check if the control kind is Date field. This is the stored kind: use
    * {@link #rendersAsDateField()} to decide what is drawn.
    */
   public boolean isDateField() {
      return DATE_CONTROL_FIELD.equals(getDateControl());
   }

   /**
    * Check if the calendar is drawn (and exported) as the Date field. A calendar saved with
    * period true, or holding a week, month or year token, always renders as the Classic
    * calendar even if its kind says Date field, so charts and crosstabs that read the period
    * keep working. Nothing is rewritten: the calendar becomes a Date field again when the
    * period is switched off and the non-day tokens are cleared.
    */
   public boolean rendersAsDateField() {
      if(!isDateField() || isPeriod()) {
         return false;
      }

      if(dates != null) {
         for(String date : dates) {
            if(date != null && !date.startsWith("d")) {
               return false;
            }
         }
      }

      return true;
   }

   /**
    * Check if the Date field is in Date range mode (view mode 2), the only mode that has quick
    * ranges.
    */
   public boolean isDateRange() {
      return isDateField() && getViewMode() == DOUBLE_CALENDAR_MODE;
   }

   /**
    * Get the stored quick range token, the built-in id of the quick range that is in effect
    * (at design time: the default quick range). It is not checked against the built-ins that
    * are on, see {@link #getActiveQuickRange()}.
    *
    * @return the token, or null when the dates are literal.
    */
   public String getQuickRangeToken() {
      return quickRangeToken;
   }

   /**
    * Store the quick range token without touching the dates (used by XML and state parsing).
    * Use {@link #setQuickRange(String, CalendarQuickRange)} to select a quick range.
    */
   public void setQuickRangeToken(String token) {
      quickRangeToken = token == null || token.isEmpty() ? null : token;
   }

   /**
    * Get the built-ins that are switched on at runtime. Absent means the eight original ones.
    * An empty list means Quick ranges is off.
    *
    * @return a new list, never null, in display order.
    */
   public List<String> getQuickRangeBuiltIns() {
      List<String> list = quickRangeBuiltInsOverride != null ?
         quickRangeBuiltInsOverride : quickRangeBuiltInsValue;

      if(list == null) {
         return new ArrayList<>(CalendarQuickRange.LEGACY_BUILT_INS);
      }

      // keep the display order and drop anything that is not a built-in
      List<String> result = new ArrayList<>();

      for(String id : CalendarQuickRange.BUILT_INS) {
         if(list.contains(id)) {
            result.add(id);
         }
      }

      return result;
   }

   /**
    * Get the design time built-ins that are switched on.
    *
    * @return the list, or null when it is absent (the eight original ones are on).
    */
   public List<String> getQuickRangeBuiltInsValue() {
      return quickRangeBuiltInsValue == null ? null : new ArrayList<>(quickRangeBuiltInsValue);
   }

   /**
    * Set the runtime built-ins that are switched on, null to fall back to the design time
    * list. An empty list is Quick ranges off.
    */
   public void setQuickRangeBuiltIns(List<String> builtIns) {
      quickRangeBuiltInsOverride = copyList(builtIns);
   }

   /**
    * Set the design time built-ins that are switched on. Null stores nothing (the eight
    * original ones are on), an empty list is stored as an empty list and means Quick ranges off.
    */
   public void setQuickRangeBuiltInsValue(List<String> builtIns) {
      quickRangeBuiltInsValue = copyList(builtIns);
   }

   private static <T> List<T> copyList(List<T> list) {
      return list == null ? null : new ArrayList<>(list);
   }

   /**
    * Check if Quick ranges is on, that is at least one built-in is switched on.
    */
   public boolean isQuickRangesOn() {
      return !getQuickRangeBuiltIns().isEmpty();
   }

   /**
    * Check if a token can be selected today: a built-in that is switched on, or a designer
    * entry (while Quick ranges is on) whose From is not after its To today.
    */
   public boolean isQuickRangeEnabled(String token) {
      return isQuickRangeEnabled(token, null);
   }

   private boolean isQuickRangeEnabled(String token, CalendarQuickRange resolver) {
      if(!isQuickRangeConfigured(token)) {
         return false;
      }

      CalendarQuickRangeEntry entry = getQuickRangeEntry(token);
      return entry == null || resolveEntry(entry, resolver) != null;
   }

   // a switched on built-in or an existing entry, whether or not the entry is valid today
   private boolean isQuickRangeConfigured(String token) {
      if(CalendarQuickRange.isBuiltIn(token)) {
         return getQuickRangeBuiltIns().contains(token);
      }

      return isQuickRangesOn() && getQuickRangeEntry(token) != null;
   }

   /**
    * Get the designer entry with the label, null when there is none.
    */
   public CalendarQuickRangeEntry getQuickRangeEntry(String label) {
      for(CalendarQuickRangeEntry entry : getQuickRangeEntries()) {
         if(entry.label().equals(label)) {
            return entry;
         }
      }

      return null;
   }

   // the dates of an entry today, null when its From is after its To
   private CalendarQuickRange.DateRange resolveEntry(CalendarQuickRangeEntry entry,
                                                     CalendarQuickRange resolver)
   {
      resolver = resolver == null ? CalendarQuickRange.current() : resolver;
      CalendarQuickRange.DateRange range = entry.resolve(
         resolver.today(), getFiscalYearStartMonth(), getFiscalYearStartDay(),
         () -> DayOfWeek.SUNDAY.plus(Tool.getFirstDayOfWeek() - Calendar.SUNDAY));
      return range.from().isAfter(range.to()) ? null : range;
   }

   /**
    * Resolve a token on the resolver's today: a built-in with this calendar's fiscal start,
    * All time as the effective Min and Max, or a designer entry.
    *
    * @param token    a built-in id or an entry label.
    * @param resolver the resolver, null for {@link CalendarQuickRange#current()}.
    *
    * @return the range, empty when the token is unknown, switched off, reversed today, or All
    *         time without a known data range.
    */
   public Optional<CalendarQuickRange.DateRange> resolveToken(String token,
                                                              CalendarQuickRange resolver)
   {
      if(!isQuickRangeConfigured(token)) {
         return Optional.empty();
      }

      resolver = resolver == null ? CalendarQuickRange.current() : resolver;

      if(CalendarQuickRange.ALL_TIME.equals(token)) {
         return Optional.ofNullable(allTimeRange());
      }

      if(CalendarQuickRange.isBuiltIn(token)) {
         return resolver.resolve(token, getFiscalYearStartMonth(), getFiscalYearStartDay());
      }

      CalendarQuickRangeEntry entry = getQuickRangeEntry(token);
      CalendarQuickRange.DateRange range = resolveEntry(entry, resolver);

      if(range == null) {
         LOG.warn("Quick range {} ignored: From is after To.", entry.label());
      }

      return Optional.ofNullable(range);
   }

   private CalendarQuickRange.DateRange allTimeRange() {
      String[] limits = getRange();

      if(limits == null || limits.length != 2) {
         return null;
      }

      LocalDate first = CalendarQuickRange.parseDay(limits[0]);
      LocalDate last = CalendarQuickRange.parseDay(limits[1]);
      return first == null || last == null ? null :
         new CalendarQuickRange.DateRange(first, last);
   }

   // All time follows the data range, which is only known once the range has been queried
   private boolean applyAllTime() {
      if(!CalendarQuickRange.ALL_TIME.equals(quickRangeToken) || !isDateRange() ||
         !rendersAsDateField() || !isQuickRangeConfigured(quickRangeToken))
      {
         return false;
      }

      CalendarQuickRange.DateRange range = allTimeRange();

      if(range == null || Tool.equals(dates, range.toTokens())) {
         return false;
      }

      dates = range.toTokens();
      return true;
   }

   /**
    * Check if a token moves with today: every built-in but All time, and every relative entry.
    */
   public boolean isLiveQuickRange(String token) {
      if(CalendarQuickRange.ALL_TIME.equals(token)) {
         return false;
      }

      CalendarQuickRangeEntry entry = getQuickRangeEntry(token);
      return entry == null || entry.isLive();
   }

   /**
    * Get the fiscal year start month, 1 to 12.
    */
   public int getFiscalYearStartMonth() {
      Integer month = fiscalMonthOverride != null ? fiscalMonthOverride : fiscalMonthValue;
      return month == null ? 1 : month;
   }

   /**
    * Get the fiscal year start day, limited to the last day of the start month.
    */
   public int getFiscalYearStartDay() {
      Integer day = fiscalDayOverride != null ? fiscalDayOverride : fiscalDayValue;
      return day == null ? 1 :
         Math.min(day, CalendarQuickRange.maxFiscalStartDay(getFiscalYearStartMonth()));
   }

   /**
    * Get the design time fiscal year start month.
    */
   public int getFiscalYearStartMonthValue() {
      return fiscalMonthValue == null ? 1 : fiscalMonthValue;
   }

   /**
    * Get the design time fiscal year start day.
    */
   public int getFiscalYearStartDayValue() {
      return fiscalDayValue == null ? 1 : Math.min(
         fiscalDayValue, CalendarQuickRange.maxFiscalStartDay(getFiscalYearStartMonthValue()));
   }

   /**
    * Set the runtime fiscal year start month. A value that is not 1 to 12 is ignored with a
    * warning.
    */
   public void setFiscalYearStartMonth(int month) {
      if(month < 1 || month > 12) {
         LOG.warn("Fiscal year start month {} ignored.", month);
         return;
      }

      fiscalMonthOverride = month;
   }

   /**
    * Set the runtime fiscal year start day. A value that is not a day of the start month
    * (February at most 28) is ignored with a warning.
    */
   public void setFiscalYearStartDay(int day) {
      if(day < 1 || day > CalendarQuickRange.maxFiscalStartDay(getFiscalYearStartMonth())) {
         LOG.warn("Fiscal year start day {} ignored.", day);
         return;
      }

      fiscalDayOverride = day;
   }

   /**
    * Set the design time fiscal year start; a value out of range is ignored with a warning.
    */
   public void setFiscalYearStartValue(int month, int day) {
      if(month < 1 || month > 12) {
         LOG.warn("Fiscal year start month {} ignored.", month);
         month = getFiscalYearStartMonthValue();
      }

      fiscalMonthValue = month;

      if(day < 1 || day > CalendarQuickRange.maxFiscalStartDay(month)) {
         LOG.warn("Fiscal year start day {} ignored.", day);
      }
      else {
         fiscalDayValue = day;
      }
   }

   /**
    * Get the designer entries at runtime.
    *
    * @return a new list, never null, in display order.
    */
   public List<CalendarQuickRangeEntry> getQuickRangeEntries() {
      List<CalendarQuickRangeEntry> list = quickRangeEntriesOverride != null ?
         quickRangeEntriesOverride : quickRangeEntriesValue;
      return list == null ? new ArrayList<>() : new ArrayList<>(list);
   }

   /**
    * Get the design time designer entries, never null.
    */
   public List<CalendarQuickRangeEntry> getQuickRangeEntriesValue() {
      return quickRangeEntriesValue == null ?
         new ArrayList<>() : new ArrayList<>(quickRangeEntriesValue);
   }

   /**
    * Set the runtime designer entries, null to fall back to the design time ones.
    */
   public void setQuickRangeEntries(List<CalendarQuickRangeEntry> entries) {
      quickRangeEntriesOverride = copyList(entries);
   }

   /**
    * Set the design time designer entries. None is stored as absent.
    */
   public void setQuickRangeEntriesValue(List<CalendarQuickRangeEntry> entries) {
      quickRangeEntriesValue = entries == null || entries.isEmpty() ? null : copyList(entries);
   }

   /**
    * Get the quick range that is live: the token when this is a Date field in Date range mode
    * and the built-in is known and switched on. This is what the closed field's "live" pill
    * and the panel's selected row show.
    *
    * @return the built-in id or entry label, or null when the dates are literal.
    */
   public String getActiveQuickRange() {
      return quickRangeToken != null && isDateRange() && isQuickRangeEnabled(quickRangeToken) ?
         quickRangeToken : null;
   }

   /**
    * Select a quick range: store the token and the dates it resolves to on the server's today.
    * The dates are not clamped here, the Min/Max clamp is applied by the range refresh of every
    * reset (and by {@link #setDateFieldSelection}).
    *
    * @param idOrLabel a built-in id, its English label, or the exact label of a designer entry.
    * @param resolver  the resolver, null for {@link CalendarQuickRange#current()}.
    *
    * @return true if the value is a quick range that can be selected and was.
    */
   public boolean setQuickRange(String idOrLabel, CalendarQuickRange resolver) {
      String id = CalendarQuickRange.toId(idOrLabel);
      id = id == null ? idOrLabel : id;

      if(id == null || !isDateRange() || !isQuickRangeEnabled(id, resolver)) {
         return false;
      }

      Optional<CalendarQuickRange.DateRange> range = resolveToken(id, resolver);
      // All time before the data range is known: the range refresh writes the dates
      setDates(range.map(CalendarQuickRange.DateRange::toTokens).orElse(new String[0]), true);
      quickRangeToken = id;
      return true;
   }

   /**
    * Resolve the stored token on the server's today and write the dates (the first step of
    * every viewsheet reset). A token that is not a built-in, or whose built-in has been
    * switched off since, resolves to nothing and keeps the dates it has. A literal selection
    * (no token) is left alone. A designer entry that is reversed today, and All time before
    * the data range is known, keep the dates too.
    *
    * @return true if the dates were written.
    */
   public boolean resolveQuickRange(CalendarQuickRange resolver) {
      if(quickRangeToken == null || !isDateRange()) {
         return false;
      }

      Optional<CalendarQuickRange.DateRange> range = resolveToken(quickRangeToken, resolver);

      if(range.isEmpty()) {
         return false;
      }

      String token = quickRangeToken;
      // not through the clamp: the Min/Max clamp is applied by setRange() of the refresh
      setDates(range.get().toTokens(), true);
      quickRangeToken = token;
      return true;
   }

   /**
    * Limit the dates of a live quick range to the current data range, keeping the token.
    *
    * @return true if the dates were changed.
    */
   public boolean clampLiveQuickRange() {
      if(quickRangeToken == null || !isDateField()) {
         return false;
      }

      if(applyAllTime()) {
         return true;
      }

      String[] clamped = checkDates(dates);

      if(Tool.equals(dates, clamped)) {
         return false;
      }

      dates = clamped;
      return true;
   }

   /**
    * Copy a selection (dates and quick range token) from another calendar of a shared filter.
    * The token is resolved here, so each target resolves for itself and the dates are limited
    * by the Min/Max of this calendar.
    *
    * @return true if something changed.
    */
   public boolean copyDateSelection(CalendarVSAssemblyInfo source) {
      String[] odates = getDates();
      String otoken = quickRangeToken;
      String token = source.quickRangeToken;
      String[] ndates = source.getDates();

      if(token != null && isDateRange() && isQuickRangeEnabled(token)) {
         Optional<CalendarQuickRange.DateRange> range = resolveToken(token, null);

         if(range.isPresent()) {
            ndates = range.get().toTokens();
         }
         // All time keeps its token until the range is known
         else if(!CalendarQuickRange.ALL_TIME.equals(token)) {
            token = null;
         }
      }
      else {
         token = null;
      }

      // not forced: the dates are limited by the Min/Max of this calendar
      boolean script = scriptValue;
      setDates(ndates);
      quickRangeToken = token;

      // a Classic target did not touch the script flag when the dates were the same
      if(!isDateField() && Tool.equals(odates, getDates())) {
         scriptValue = script;
      }

      return !Tool.equals(odates, getDates()) || !Tool.equals(otoken, quickRangeToken);
   }

   /**
    * The clamping setter of the Date field: store a selection picked or typed in the panel.
    * <ul>
    *    <li>A valid quick range token (built-in, switched on, Date range mode) is resolved on
    *    the server's today, the dates sent by the client are ignored, and the token is
    *    stored with the dates.</li>
    *    <li>Otherwise the day tokens are stored as literal dates (the token is cleared). Only
    *    day tokens are accepted (the Date field never writes a week, month or year token);
    *    Single date keeps the first, Date range the first two.</li>
    *    <li>An end before the begin swaps the two. A range partly outside the effective
    *    Min/Max (see {@link #getRange()}) is clamped to the limits.</li>
    * </ul>
    *
    * @param newDates the day tokens, may be null or empty (a clear).
    * @param token    the quick range token the client picked, null for literal dates.
    * @param resolver the resolver, null for {@link CalendarQuickRange#current()}.
    *
    * @return what was stored and what was changed, for the message line.
    */
   public CalendarSelectionResult setDateFieldSelection(String[] newDates, String token,
                                                        CalendarQuickRange resolver)
   {
      boolean range = getViewMode() == DOUBLE_CALENDAR_MODE;
      List<LocalDate> days = new ArrayList<>();
      String ntoken = null;

      if(token != null && isDateRange() && isQuickRangeEnabled(token, resolver)) {
         Optional<CalendarQuickRange.DateRange> resolved = resolveToken(token, resolver);

         if(resolved.isPresent()) {
            days.add(resolved.get().from());
            days.add(resolved.get().to());
            ntoken = token;
         }
      }

      if(ntoken == null && newDates != null) {
         for(String date : newDates) {
            LocalDate day = CalendarQuickRange.parseToken(date);

            if(day != null && days.size() < (range ? 2 : 1)) {
               days.add(day);
            }
         }
      }

      LocalDate first = null;
      LocalDate last = null;
      String[] limits = getRange();

      if(limits != null && limits.length == 2) {
         first = CalendarQuickRange.parseDay(limits[0]);
         last = CalendarQuickRange.parseDay(limits[1]);

         // a limit given as year-month has no day, it is not a day limit
         if(first != null && last != null && first.isAfter(last)) {
            LocalDate temp = first;
            first = last;
            last = temp;
         }
      }

      boolean swapped = false;

      if(days.size() == 2 && days.get(1).isBefore(days.get(0))) {
         Collections.swap(days, 0, 1);
         swapped = true;
      }

      LocalDate beginLimitedTo = null;
      LocalDate endLimitedTo = null;

      for(int i = 0; i < days.size(); i++) {
         LocalDate day = days.get(i);
         LocalDate limited = first != null && day.isBefore(first) ? first :
            last != null && day.isAfter(last) ? last : null;

         if(limited != null) {
            days.set(i, limited);

            if(i == 0) {
               beginLimitedTo = limited;
            }
            else {
               endLimitedTo = limited;
            }
         }
      }

      // a single date has no end: the one date is reported as the begin
      String[] stored = new String[days.size()];

      for(int i = 0; i < stored.length; i++) {
         stored[i] = CalendarQuickRange.toToken(days.get(i));
      }

      setDates(stored, true);
      quickRangeToken = ntoken;

      return new CalendarSelectionResult(stored, ntoken, swapped, beginLimitedTo, endLimitedTo,
                                         first, last);
   }

   /**
    * Get the begin of the selected dates of a Date field.
    *
    * @return the first day, null when nothing is selected.
    */
   public LocalDate getSelectedStart() {
      return selectedDay(0);
   }

   /**
    * Get the end of the selected dates of a Date field. Single date returns the same day as
    * {@link #getSelectedStart()}; a Date range with only the begin picked returns null.
    *
    * @return the last day, null when nothing is selected or the end is not picked.
    */
   public LocalDate getSelectedEnd() {
      LocalDate start = selectedDay(0);

      if(start != null && getViewMode() == SINGLE_CALENDAR_MODE) {
         return start;
      }

      return selectedDay(1);
   }

   private LocalDate selectedDay(int index) {
      String[] arr = getDates();

      if(arr == null || arr.length <= index) {
         return null;
      }

      return CalendarQuickRange.parseToken(arr[index]);
   }

   /**
    * Mark the selection of this info as the one meant for its own mode, so that copying it
    * into a calendar whose mode differs keeps the dates and the quick range token instead of
    * clearing them. Only the property dialog sets this, for a Mode change saved together with a
    * Default quick range; it is not copied, cloned or stored.
    */
   public void setSelectionForNewMode(boolean selectionForNewMode) {
      this.selectionForNewMode = selectionForNewMode;
   }

   /**
    * Get the date format a Date field shows its dates in: the control's own selected date
    * format, or the MEDIUM style when none is set or the format is not usable.
    */
   public String getDateFieldFormat() {
      String format = CalendarUtil.getCalendarSelectedDateFormat(this);

      if(format == null || !CalendarUtil.isSepecificalFormats(format) &&
         CalendarUtil.invalidCalendarFormat(format))
      {
         format = "MEDIUM";
      }

      return format;
   }

   /**
    * Get the selection as the Date field's summary text: the dates in the control's own date
    * format, joined with " \u2013 " (space, en dash, space) for a range, the one date alone
    * when only one is set, and an empty string when nothing is selected. The quick range name
    * and the compact form are not part of it.
    */
   public String getSelectedText() {
      LocalDate start = getSelectedStart();
      LocalDate end = getSelectedEnd();

      if(start == null) {
         return "";
      }

      String format = getDateFieldFormat();
      String text = CalendarUtil.formatDay(start, format);

      // Single date has its one date alone; a range joins the two ends, a begin-only range
      // shows the begin alone
      if(end != null && getViewMode() == DOUBLE_CALENDAR_MODE) {
         text += " \u2013 " + CalendarUtil.formatDay(end, format);
      }

      return text;
   }

   // transient intent of the property dialog, see setSelectionForNewMode
   private transient boolean selectionForNewMode;
   // view
   private DynamicValue2 typeValue = new DynamicValue2(CALENDAR_SHOW_TYPE + "", XSchema.INTEGER);
   private DynamicValue2 modeValue = new DynamicValue2(SINGLE_CALENDAR_MODE + "", XSchema.INTEGER);
   // year or monthly view
   private DynamicValue yearViewValue = new DynamicValue("false", XSchema.BOOLEAN);
   private DynamicValue daySelectionValue = new DynamicValue("false", XSchema.BOOLEAN);
   private DynamicValue weekFormatValue = new DynamicValue(null, XSchema.STRING);
   private DynamicValue selectedDateFormatValue = new DynamicValue(null, XSchema.STRING);

   // allow day selection in monthly view
   private TitleInfo titleInfo = new TitleInfo("Calendar");
   private String currdate1; // yyyy-mm or yyyy
   private String currdate2; // yyyy-mm or yyyy
   // input data
   private DataRef column;
   // output data
   private boolean period = false;
   private String[] dates;
   private String[] range;
   private DynamicValue userDefinedMin = new DynamicValue();
   private DynamicValue userDefinedMax = new DynamicValue();
   private boolean modeSValid = false; // to check whether mode script is valid
   private boolean typeSValid = false;
   private Dimension runtimePixelSize; // runtime size
   private boolean scriptValue;
   // Date field (Bug #85437): all optional, absent means classic, no token, the eight original
   // built-ins on, no designer entry, a fiscal year that starts on 1 January (Bug #85489)
   private String dateControlValue;
   private String dateControlOverride; // runtime (script) value of the kind
   private String quickRangeToken;
   private List<String> quickRangeBuiltInsValue;
   private List<String> quickRangeBuiltInsOverride; // runtime (script) value
   private Integer fiscalMonthValue;
   private Integer fiscalMonthOverride;
   private Integer fiscalDayValue;
   private Integer fiscalDayOverride;
   private List<CalendarQuickRangeEntry> quickRangeEntriesValue;
   private List<CalendarQuickRangeEntry> quickRangeEntriesOverride;

   private static final Logger LOG =
      LoggerFactory.getLogger(CalendarVSAssemblyInfo.class);
}
