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
package inetsoft.report.script.viewsheet;

import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.internal.CalendarQuickRange;
import inetsoft.uql.viewsheet.internal.CalendarQuickRangeEntry;
import inetsoft.uql.viewsheet.internal.CalendarUtil;
import inetsoft.uql.viewsheet.internal.CalendarVSAssemblyInfo;
import inetsoft.util.Catalog;
import inetsoft.util.CoreTool;
import inetsoft.util.Tool;
import inetsoft.util.script.JSObject;
import org.graalvm.polyglot.proxy.ProxyObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/**
 * The calendar viewsheet assembly scriptable in viewsheet scope.
 *
 * @version 10.3
 * @author InetSoft Technology Corp
 */
public class CalendarVSAScriptable extends SelectionVSAScriptable {
   /**
    * Create calendar viewsheet assembly scriptable.
    * @param box the specified viewsheet sandbox.
    */
   public CalendarVSAScriptable(ViewsheetSandbox box) {
      super(box);
   }

   /**
    * Get the name of the set of objects implemented by this Java class.
    */
   @Override
   public String getClassName() {
      return "CalendarVSA";
   }

   /**
    * Get a named property from the object.
    */
   @Override
   public Object getMember(String name) {
      if(!(getVSAssemblyInfo() instanceof CalendarVSAssemblyInfo)) {
         return null;
      }

      if(isDateFieldRead(name)) {
         if(!getInfo().isDateField()) {
            // the Classic calendar does not have these properties
            return getVarMap().get(name);
         }

         switch(name) {
         case "selectedStart":
            return toDate(getInfo().getSelectedStart());
         case "selectedEnd":
            return toDate(getInfo().getSelectedEnd());
         default:
            return getInfo().getSelectedText();
         }
      }

      return super.getMember(name);
   }

   @Override
   public boolean hasMember(String name) {
      if(isDateFieldRead(name)) {
         return getVSAssemblyInfo() instanceof CalendarVSAssemblyInfo && getInfo().isDateField() ||
            getVarMap().containsKey(name);
      }

      return super.hasMember(name);
   }

   /**
    * selectedStart, selectedEnd and selectedText are read-only: an assignment has no effect and
    * no error, and nothing is stored for them.
    */
   @Override
   public void putMember(String name, Object value) {
      if(isDateFieldRead(name) && getVSAssemblyInfo() instanceof CalendarVSAssemblyInfo) {
         if(getInfo().isDateField()) {
            return;
         }

         // the Classic calendar has no such property: it is an ordinary script variable
         getVarMap().put(name, value);
         return;
      }

      super.putMember(name, value);
   }

   @Override
   public Object[] getMemberKeys() {
      Object[] keys = super.getMemberKeys();

      if(!(getVSAssemblyInfo() instanceof CalendarVSAssemblyInfo) || !getInfo().isDateField()) {
         return keys;
      }

      Set<Object> set = new LinkedHashSet<>(Arrays.asList(keys));
      set.addAll(DATE_FIELD_READS);
      return set.toArray();
   }

   private static boolean isDateFieldRead(String name) {
      return DATE_FIELD_READS.contains(name);
   }

   /**
    * The script Date of a zone-less day: local midnight in the server JVM's default zone.
    */
   private static Date toDate(LocalDate day) {
      return day == null ? null : Date.from(day.atStartOfDay(ZoneId.systemDefault()).toInstant());
   }

   /**
    * Add the assembly properties.
    */
   @Override
   protected void addProperties() {
      super.addProperties();

      CalendarVSAssemblyInfo info = getInfo();

      addProperty("daySelection", "isDaySelection", "setDaySelection",
                  boolean.class, info.getClass(), info);
      addProperty("period", "isPeriod", "setPeriod",
                  boolean.class, info.getClass(), info);
      addProperty("singleSelection", "isSingleSelection", "setSingleSelection",
                  boolean.class, info.getClass(), info);
      addProperty("submitOnChange", "isSubmitOnChange", "setSubmitOnChange",
                  boolean.class, info.getClass(), info);
      addProperty("yearView", "isYearView", "setYearView",
                  boolean.class, info.getClass(), info);
      addProperty("title", "getTitle", "setTitle",
                  String.class, info.getClass(), info);
      addProperty("titleVisible", "isTitleVisible", "setTitleVisible",
                  boolean.class, info.getClass(), info);

      addProperty("dropdown", "getShowType", "setShowType",
         boolean.class, CalendarVSAScriptable.class, this);
      addProperty("doubleCalendar", "getViewMode", "setViewMode",
         boolean.class, CalendarVSAScriptable.class, this);
      addProperty("selectedObjects", "getSelectedObjectsArray", "setSelectedObjects",
         Object[].class, getClass(), this);
      // the Date field (Bug #85437): all but dateControl are ignored by a Classic calendar
      addProperty("dateControl", "getDateControl", "setDateControl",
         String.class, getClass(), this);
      addProperty("quickRanges", "getQuickRanges", "setQuickRanges",
         Object[].class, getClass(), this);
      addProperty("defaultQuickRange", "getDefaultQuickRange", "setDefaultQuickRange",
         String.class, getClass(), this);
      addProperty("quickRange", "getQuickRange", "setQuickRange",
         String.class, getClass(), this);
      addProperty("fiscalYearStartMonth", "getFiscalYearStartMonth",
         "setFiscalYearStartMonth", Object.class, getClass(), this);
      addProperty("fiscalYearStartDay", "getFiscalYearStartDay", "setFiscalYearStartDay",
         Object.class, getClass(), this);
      addProperty("quickRangeEntries", "getQuickRangeEntries", "setQuickRangeEntries",
         Object[].class, getClass(), this);
      addProperty("min", "getMin", "setMin", Object.class, getClass(), this);
      addProperty("max", "getMax", "setMax", Object.class, getClass(), this);
      addProperty("weekFormat", "getWeekFormat", "setWeekFormat", String.class,
              info.getClass(), info);
      addProperty("value", null);
   }

   public String getDateControl() {
      return getInfo().getDateControl();
   }

   public void setDateControl(String kind) {
      getInfo().setDateControl(kind);
   }

   public void setDateControlValue(String kind) {
      getInfo().setDateControlValue(kind);
   }

   /**
    * The ids of the built-ins that are on, an empty array when Quick ranges is off.
    */
   public String[] getQuickRanges() {
      return getInfo().getQuickRangeBuiltIns().toArray(new String[0]);
   }

   /**
    * Switch the built-ins on: an array of ids (the English labels are accepted), an empty array
    * switches Quick ranges off. Ignored unless the kind is Date field. A token whose built-in is
    * switched off resolves to nothing at the next reset and the dates are kept.
    */
   public void setQuickRanges(Object[] ids) {
      CalendarVSAssemblyInfo info = getInfo();

      if(!info.isDateField()) {
         return;
      }

      List<String> list = new ArrayList<>();

      if(ids != null) {
         for(Object id : ids) {
            String builtIn = id == null ? null : CalendarQuickRange.toId(id.toString());

            if(builtIn != null && !list.contains(builtIn)) {
               list.add(builtIn);
            }
         }
      }

      info.setQuickRangeBuiltIns(list);
   }

   public Object getFiscalYearStartMonth() {
      return getInfo().getFiscalYearStartMonth();
   }

   /**
    * The month the fiscal year starts in, 1 to 12. Anything else is ignored with a warning;
    * ignored unless the kind is Date field.
    */
   public void setFiscalYearStartMonth(Object value) {
      if(!getInfo().isDateField()) {
         return;
      }

      Integer month = wholeNumber(value);

      if(month == null) {
         LOG.warn("Fiscal year start month {} ignored.", value);
         return;
      }

      getInfo().setFiscalYearStartMonth(month);
      resolveStoredQuickRange();
   }

   public Object getFiscalYearStartDay() {
      return getInfo().getFiscalYearStartDay();
   }

   /**
    * The day of the start month the fiscal year starts on. Anything else is ignored with a
    * warning; ignored unless the kind is Date field.
    */
   public void setFiscalYearStartDay(Object value) {
      if(!getInfo().isDateField()) {
         return;
      }

      Integer day = wholeNumber(value);

      if(day == null) {
         LOG.warn("Fiscal year start day {} ignored.", value);
         return;
      }

      getInfo().setFiscalYearStartDay(day);
      resolveStoredQuickRange();
   }

   // a reset resolves the stored quick range before the scripts run, so what a script changes
   // here is applied to the dates of the same reset
   private void resolveStoredQuickRange() {
      if(getInfo().resolveQuickRange(null)) {
         getInfo().clampLiveQuickRange();
      }
   }

   private static Integer wholeNumber(Object value) {
      if(!(value instanceof Number number) || number.doubleValue() != Math.rint(number.doubleValue())
         || Math.abs(number.doubleValue()) > Integer.MAX_VALUE)
      {
         return null;
      }

      return number.intValue();
   }

   /**
    * The designer quick ranges as an array of {label, from, to}.
    */
   public Object[] getQuickRangeEntries() {
      return getInfo().getQuickRangeEntries().stream()
         .map(entry -> new ScriptMap(entry.toMap())).toArray();
   }

   // a map that a script reads as a plain object (and Java as a map)
   private static final class ScriptMap extends LinkedHashMap<String, Object>
      implements ProxyObject
   {
      ScriptMap(Map<?, ?> map) {
         map.forEach((key, value) -> put(
            key.toString(), value instanceof Map<?, ?> child ? new ScriptMap(child) : value));
      }

      @Override
      public Object getMember(String key) {
         return get(key);
      }

      @Override
      public Object getMemberKeys() {
         return org.graalvm.polyglot.proxy.ProxyArray.fromArray(keySet().toArray());
      }

      @Override
      public boolean hasMember(String key) {
         return containsKey(key);
      }

      @Override
      public void putMember(String key, org.graalvm.polyglot.Value value) {
         put(key, JSObject.get(Map.of("value", value), "value"));
      }
   }

   // the value of a script object, array items included, as maps and plain values
   private static Object toPlain(Object value) {
      if(JSObject.isObject(value)) {
         Map<String, Object> map = new LinkedHashMap<>();

         for(Object key : JSObject.getIds(value)) {
            map.put(key.toString(), toPlain(JSObject.get(value, key.toString())));
         }

         return map;
      }

      return value;
   }

   /**
    * Set the designer quick ranges: an array of {label, from, to}. An entry with a bad label,
    * an unknown anchor or unit, or a From after its To today is ignored with a warning.
    * Ignored unless the kind is Date field.
    */
   public void setQuickRangeEntries(Object[] values) {
      CalendarVSAssemblyInfo info = getInfo();

      if(!info.isDateField()) {
         return;
      }

      List<CalendarQuickRangeEntry> entries = new ArrayList<>();

      if(values != null) {
         for(Object value : values) {
            entries.add(CalendarQuickRangeEntry.fromMap(toPlain(value)));
         }
      }

      List<CalendarQuickRangeEntry> usable = CalendarQuickRangeEntry.usable(
         entries, label -> Catalog.getCatalog().getString(label));
      info.setQuickRangeEntries(usable);
      // an entry that is reversed today is ignored; the script sets it again at every run
      List<CalendarQuickRangeEntry> valid = new ArrayList<>();

      for(CalendarQuickRangeEntry entry : usable) {
         CalendarQuickRange resolver = CalendarQuickRange.current();
         CalendarQuickRange.DateRange range = entry.resolve(
            resolver.today(), info.getFiscalYearStartMonth(), info.getFiscalYearStartDay(),
            () -> DayOfWeek.SUNDAY.plus(Tool.getFirstDayOfWeek() - Calendar.SUNDAY));

         if(range.from().isAfter(range.to())) {
            LOG.warn("Quick range {} ignored: From is after To.", entry.label());
         }
         else {
            valid.add(entry);
         }
      }

      info.setQuickRangeEntries(valid);
      resolveStoredQuickRange();
   }

   /**
    * The stored quick range token, the default quick range of a calendar at design time.
    */
   public String getDefaultQuickRange() {
      String token = getInfo().getQuickRangeToken();
      return token == null || !getInfo().isDateField() ? "" : token;
   }

   /**
    * Select the default quick range, an empty value for none (the dates are cleared).
    */
   public void setDefaultQuickRange(String value) {
      if(!getInfo().isDateField()) {
         return;
      }

      if(value == null || value.isEmpty()) {
         getInfo().setDates(null);
         return;
      }

      setQuickRange(value);
   }

   /**
    * The quick range that is selected: its token id, "" when the dates are literal.
    */
   public String getQuickRange() {
      return getDefaultQuickRange();
   }

   /**
    * Select a quick range by id, English label or the exact label of a designer entry: stores
    * the token and resolves the dates on
    * the server's today. Anything else is ignored with a warning in the log. Ignored unless
    * the kind is Date field.
    */
   public void setQuickRange(String value) {
      if(!getInfo().isDateField()) {
         return;
      }

      if(!getInfo().setQuickRange(value, null)) {
         LOG.warn("Unknown quick range {} ignored", value);
      }
   }

   public boolean getShowType() {
      return
         getInfo().getShowType() == CalendarVSAssemblyInfo.DROPDOWN_SHOW_TYPE;
   }

   public void setShowType(boolean type) {
      getInfo().setShowType(
            type ? CalendarVSAssemblyInfo.DROPDOWN_SHOW_TYPE :
               CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE);
   }

   public void setShowTypeValue(boolean type) {
      getInfo().setShowTypeValue(
            type ? CalendarVSAssemblyInfo.DROPDOWN_SHOW_TYPE :
               CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE);
   }

   public boolean getViewMode() {
      return
         getInfo().getViewMode() == CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE;
   }

   public void setViewMode(boolean mode) {
      getInfo().setViewMode(
            mode ? CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE :
               CalendarVSAssemblyInfo.SINGLE_CALENDAR_MODE);
   }

   public void setViewModeValue(boolean mode) {
      getInfo().setViewModeValue(
            mode ? CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE :
               CalendarVSAssemblyInfo.SINGLE_CALENDAR_MODE);
   }

   /**
    * Get the suffix of a property, may be "" or [].
    * @param prop the property.
    */
   @Override
   public String getSuffix(Object prop) {
      if("selectedObjects".equals(prop) || "quickRanges".equals(prop) ||
         "quickRangeEntries".equals(prop))
      {
         return "[]";
      }

      return super.getSuffix(prop);
   }

   /**
    * Get Fields.
    */
   @Override
   public Object[] getFields() {
      if(getInfo() instanceof CalendarVSAssemblyInfo) {
         ColumnRef dataref = (ColumnRef) getInfo().getDataRef();

         if(dataref instanceof ColumnRef) {
            List<String> refName = new ArrayList<>();
            refName.add(dataref.getAttribute());

            return refName.toArray(new String[0]);
         }

         return null;
      }

      return null;
   }

   /**
    * Set Fields.
    */
   @Override
   public void setFields(Object[] fields) {
      DataRef dataref = getInfo().getDataRef();

      if(fields.length > 0) {
         ColumnRef colref = (dataref == null) ? new ColumnRef() : (ColumnRef) dataref;
         colref.setDataRef(new AttributeRef(fields[0].toString()));
         getInfo().setDataRef((DataRef)colref);
      }
   }

   /**
    * Get the assembly info of current calendar.
    */
   private CalendarVSAssemblyInfo getInfo() {
      if(getVSAssemblyInfo() instanceof CalendarVSAssemblyInfo) {
         return (CalendarVSAssemblyInfo) getVSAssemblyInfo();
      }

      return new CalendarVSAssemblyInfo();
   }

   /**
    * Set selectied objects.
    * @param values the values will be set to the selection objects.
    */
   @Override
   public void setSelectedObjects(Object[] values) {
      CalendarVSAssemblyInfo info =
         (CalendarVSAssemblyInfo) getVSAssemblyInfo();

      if(info.isPeriod()) {
         info.setRange(convert(values));
      }
      else {
         info.setDates(convert(values), true);
      }

      info.setScriptValue(true);
   }

   /**
    * Convert values.
    */
   private String[] convert(Object[] values) {
      if(values == null || values.length == 0) {
         return null;
      }

      List<String> list = new ArrayList<>();

      for(int i = 0; i < values.length; i++) {
         if(values[i] instanceof Date) {
            Date date = (Date) values[i];
            CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) getVSAssemblyInfo();
            String value;
            int year = date.getYear() + 1900;
            int month = date.getMonth();

            // a Date field picks days only
            boolean dateField = info.rendersAsDateField();

            if(info.isYearView() && !dateField) {
               value = fixValue(year, month, 1, false, Calendar.MONTH, "m");
            }
            else if(info.isDaySelection() || dateField) {
               value = fixValue(year, month, date.getDate(), false, Calendar.DATE, "d");
            }
            else {
               value = fixValue(year, month, getWeekOfMonth(date), true, Calendar.DATE, "w");
            }

            list.add(value);
            continue;
         }

         String value = (String) values[i];

         if(!value.startsWith("y") && !value.startsWith("m") &&
            !value.startsWith("w") && !value.startsWith("d"))
         {
            throw new RuntimeException("Unsupported date found: " + value);
         }

         String prefix = value.substring(0, 1);
         int idx = value.indexOf("-");
         int idx2 = value.lastIndexOf("-");
         int year = Integer.parseInt((idx < 0) ? value.substring(1)
            : value.substring(1, idx));
         int month = (idx < 0) ? 0 :
            (idx2 == idx ? Integer.parseInt(value.substring(idx + 1))
            : Integer.parseInt(value.substring(idx + 1, idx2)));
         int week = idx2 == idx ? -1 :
            Integer.parseInt(value.substring(idx2 + 1));

         if(value.startsWith("y")) {
            value = fixValue(year, month, 1, false, Calendar.YEAR, prefix);
         }
         else if(value.startsWith("m")) {
            value = fixValue(year, month, 1, false, Calendar.MONTH, prefix);
         }
         else if(value.startsWith("w")) {
            value = fixValue(year, month, week, true, Calendar.DATE, prefix);
         }
         else if(value.startsWith("d")) {
            value = fixValue(year, month, week, false, Calendar.DATE, prefix);
         }

         list.add(value);
      }

      return list.toArray(new String[0]);
   }

   private int getWeekOfMonth(Date date) {
      Calendar calendar = CoreTool.calendar.get();
      calendar.setTime(date);
      return calendar.get(Calendar.WEEK_OF_MONTH);
   }

   /**
    * Get the calendar.
    */
   private String fixValue(int year, int month, int dayweek,
                           boolean isweek, int type, String prefix)
   {
      Calendar calendar = CoreTool.calendar.get();

      calendar.clear();
      calendar.set(Calendar.YEAR, year);
      calendar.set(Calendar.MONTH, month);

      if(isweek) {
         calendar.set(Calendar.WEEK_OF_MONTH, dayweek);
      }
      else {
         calendar.set(Calendar.DAY_OF_MONTH, dayweek);
      }

      year = calendar.get(Calendar.YEAR);
      month = calendar.get(Calendar.MONTH);
      int day = calendar.get(Calendar.DAY_OF_MONTH);

      StringBuilder buffer = new StringBuilder();
      buffer.append(prefix);
      buffer.append(year + "");

      if(type != Calendar.YEAR) {
         buffer.append("-");
         buffer.append(month + "");
      }

      if(type != Calendar.YEAR && type != Calendar.MONTH) {
         buffer.append("-");
         buffer.append(isweek ?
            calendar.get(Calendar.WEEK_OF_MONTH) + "" : day + "");
      }

      return buffer.toString();
   }

   /**
    * Get selectied objects.
    * @return the selected objects in the selection list.
    */
   @Override
   public Object[] getSelectedObjects() {
      CalendarVSAssemblyInfo info =
         (CalendarVSAssemblyInfo) getVSAssemblyInfo();

      // @by: ChrisSpagnoli bug1417470715947 2014-12-5
      // Apparently using "Comparison" and "Date Comparison" setting in UI
      // results in info.isPeriod() = true & info.getRange() = null ...
      // and info.getDates() has the data.
      // So, not correct to use info.isPeriod() as the flag here.
      // String[] arr = info.isPeriod() ? info.getRange() : info.getDates();
      // @by stephenwebster, reverse the getDates and getRange check.
      // The primary target of the selectedObjects is the result of getDates
      // not getRange.  The meaning of the result in getDates is dependent
      // on the type of calendar you are using. ie. single, range, compare modes.
      String[] arr = (info.getDates() != null) ?
         info.getDates() : info.getRange();

      return arr == null ? new String[0] : arr;
   }

   // get min of calendar valid range
   public Date getMin() {
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) getVSAssemblyInfo();
      String[] arr = info.getRange();
      return arr == null || arr.length != 2 || arr[0] == null ? null : parseDate(arr[0], false);
   }

   public void setMin(Object min) {
      Date minDate = null;

      if(min instanceof String) {
         try {
            minDate = CalendarUtil.parseStringToDate(min.toString(), true);
         }
         catch(Exception ignore) {
         }
      }
      else if(min instanceof Date) {
         minDate = (Date) min;
      }

      // null or a value that is not a date means no limit, it must not throw
      getInfo().setMin(minDate == null ? null : convertDateToString(minDate));
   }

   // get max of calendar valid range
   public Date getMax() {
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) getVSAssemblyInfo();
      String[] arr = info.getRange();
      return arr == null || arr.length != 2 || arr[1] == null ? null : parseDate(arr[1], false);
   }

   public void setMax(Object max) {
      Date maxDate = null;

      if(max instanceof String) {
         try {
            maxDate = CalendarUtil.parseStringToDate(max.toString(), true);
         }
         catch(Exception ignore) {
         }
      }
      else if(max instanceof Date) {
         maxDate = (Date) max;
      }

      getInfo().setMax(maxDate == null ? null : convertDateToString(maxDate));
   }

   private String convertDateToString(Date date) {
      Calendar cal = new GregorianCalendar();
      cal.setTime(date);

      return cal.get(Calendar.YEAR) + "-" +
         (cal.get(Calendar.MONTH) + 1) + "-" + cal.get(Calendar.DAY_OF_MONTH);
   }

   private static final Set<String> DATE_FIELD_READS =
      Set.of("selectedStart", "selectedEnd", "selectedText");
   private static final Logger LOG = LoggerFactory.getLogger(CalendarVSAScriptable.class);

   private static Date parseDate(String str, boolean set) {
      String[] arr = str.split("-");

      if(arr.length != 3) {
         return null;
      }

      return new Date(Integer.parseInt(arr[0]) - 1900,
         Integer.parseInt(arr[1]) - (set ? 1 : 0), Integer.parseInt(arr[2]));
   }
}
