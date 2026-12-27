/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
package inetsoft.web.viewsheet.model.calendar;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.CalendarVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.CalendarQuickRange;
import inetsoft.uql.viewsheet.internal.CalendarVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #85437: what the model hands the client for a Date field: the control kind, the effective
 * render decision (A5, N-18), the mode, the live quick range (G9), the server's today (D2), the
 * resolved quick ranges (D1) and the closed field height (B1).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSCalendarModelDateFieldTest {
   private Viewsheet vs;
   private CalendarVSAssembly assembly;
   private CalendarVSAssemblyInfo info;
   private RuntimeViewsheet rvs;

   @BeforeEach
   void setUp() {
      // noon of 17 Sep 2024 in the zone the JVM runs in, so the server's day is the same in
      // every zone
      CalendarQuickRange.setClockForTesting(Clock.fixed(
         LocalDate.of(2024, 9, 17).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant(),
         ZoneId.systemDefault()));
      vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("Viewsheet1");
      assembly = new CalendarVSAssembly(vs, "Calendar1");
      info = (CalendarVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setSelectedDateFormat("MMM d, yyyy");
      vs.addAssembly(assembly);
      rvs = mock(RuntimeViewsheet.class);
      when(rvs.getID()).thenReturn("Viewsheet1");
      when(rvs.getViewsheet()).thenReturn(vs);
   }

   @AfterEach
   void tearDown() {
      CalendarQuickRange.setClockForTesting(null);
   }

   private VSCalendarModel model() {
      return new VSCalendarModel(assembly, rvs);
   }

   private void dateField(int mode) {
      info.setDateControlValue("field");
      info.setViewModeValue(mode);
   }

   @Test
   void classicCalendarCarriesNoDateFieldData() {
      info.setDates(new String[] { "d2024-8-1" }, true);
      VSCalendarModel model = model();

      assertEquals("classic", model.getDateControl());
      assertFalse(model.isDateField());
      assertFalse(model.isDateRange());
      assertNull(model.getQuickRangeToken());
      assertTrue(model.getQuickRanges().isEmpty());
      assertNull(model.getSelectedText());
      assertEquals(0, model.getDateFieldHeight());
      assertEquals(1, model.getDates1().length);
   }

   @Test
   void d2TodayIsTheServersDay() {
      assertEquals("2024-09-17", model().getToday());
   }

   @Test
   void a5aDateRangeModelWithQuickRange() {
      dateField(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      assertTrue(info.setQuickRange("last7days", null));
      VSCalendarModel model = model();

      assertEquals("field", model.getDateControl());
      assertTrue(model.isDateField());
      assertTrue(model.isDateRange());
      assertTrue(model.isDoubleCalendar());
      assertEquals("last7days", model.getQuickRangeToken());
      assertEquals("2024-09-10", model.getSelectedStart());
      assertEquals("2024-09-16", model.getSelectedEnd());
      assertEquals("Sep 10, 2024 \u2013 Sep 16, 2024", model.getSelectedText());
   }

   @Test
   void d1QuickRangesResolveOnTheServersToday() {
      dateField(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      List<CalendarQuickRangeModel> ranges = model().getQuickRanges();

      assertEquals(List.of("today", "yesterday", "last7days", "last28days", "last30days",
                           "thisMonth", "lastMonth", "thisYear"),
                   ranges.stream().map(CalendarQuickRangeModel::getId).toList());
      assertRange(ranges.get(0), "Today", "2024-09-17", "2024-09-17");
      assertRange(ranges.get(1), "Yesterday", "2024-09-16", "2024-09-16");
      assertRange(ranges.get(2), "Last 7 days", "2024-09-10", "2024-09-16");
      assertRange(ranges.get(3), "Last 28 days", "2024-08-20", "2024-09-16");
      assertRange(ranges.get(4), "Last 30 days", "2024-08-18", "2024-09-16");
      assertRange(ranges.get(5), "This month", "2024-09-01", "2024-09-17");
      assertRange(ranges.get(6), "Last month", "2024-08-01", "2024-08-31");
      assertRange(ranges.get(7), "This year", "2024-01-01", "2024-09-17");
   }

   private static void assertRange(CalendarQuickRangeModel range, String label, String from,
                                   String to)
   {
      assertEquals(label, range.getLabel());
      assertEquals(from, range.getFrom());
      assertEquals(to, range.getTo());
   }

   @Test
   void d3BuiltInsSwitchedOffAreNotOffered() {
      dateField(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.setQuickRangeBuiltInsValue(List.of("today", "thisYear"));
      VSCalendarModel model = model();

      assertEquals(List.of("today", "thisYear"), model.getQuickRangeBuiltIns());
      assertEquals(2, model.getQuickRanges().size());
      assertTrue(model.isQuickRangesOn());

      info.setQuickRangeBuiltInsValue(List.of());
      model = model();
      assertFalse(model.isQuickRangesOn());
      assertTrue(model.getQuickRanges().isEmpty());
   }

   @Test
   void g9TokenWhoseBuiltInIsOffIsNotLive() {
      dateField(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.setQuickRange("today", null);
      info.setQuickRangeBuiltInsValue(List.of("yesterday"));

      assertNull(model().getQuickRangeToken());
   }

   @Test
   void c17SingleDateHasNoQuickRangesAndOneDate() {
      dateField(CalendarVSAssemblyInfo.SINGLE_CALENDAR_MODE);
      info.setDates(new String[] { "d2024-8-1" }, true);
      VSCalendarModel model = model();

      assertTrue(model.isDateField());
      assertFalse(model.isDateRange());
      assertTrue(model.getQuickRanges().isEmpty());
      assertNull(model.getQuickRangeToken());
      assertEquals("2024-09-01", model.getSelectedStart());
      assertEquals("2024-09-01", model.getSelectedEnd());
      assertEquals("Sep 1, 2024", model.getSelectedText());
   }

   @Test
   void beginOnlyRangeHasNoEnd() {
      dateField(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.setDates(new String[] { "d2024-8-1" }, true);
      VSCalendarModel model = model();

      assertEquals("2024-09-01", model.getSelectedStart());
      assertNull(model.getSelectedEnd());
      assertEquals("Sep 1, 2024", model.getSelectedText());
   }

   @Test
   void a5PeriodTrueRendersClassicButKeepsTheStoredKind() {
      dateField(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.setPeriod(true);
      VSCalendarModel model = model();

      assertEquals("field", model.getDateControl());
      assertFalse(model.isDateField());
      assertNull(model.getSelectedText());
      assertTrue(model.getQuickRanges().isEmpty());
   }

   @Test
   void a5WeekTokenRendersClassic() {
      dateField(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.setDates(new String[] { "w2024-8-2" }, true);
      VSCalendarModel model = model();

      assertEquals("field", model.getDateControl());
      assertFalse(model.isDateField());
   }

   /** Bug #85594: a dark mark keeps only a text colour somebody set. */
   @Test
   void darkMarkSendsOnlyAnAuthoredTextColor() {
      dateField(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.getFormat().getDefaultFormat().setForegroundValue("0x000000");

      info.setVizMark(VizMark.MODERN_LIGHT);
      assertNotNull(model().getObjectFormat().getForeground());

      info.setVizMark(VizMark.MODERN_DARK);
      assertNull(model().getObjectFormat().getForeground());

      info.getFormat().getUserDefinedFormat().setForegroundValue("0x000000");
      assertNotNull(model().getObjectFormat().getForeground());
   }

   /** Bug #85594: black stays readable on a light background the author set. */
   @Test
   void darkMarkKeepsTheTextColorOnAnAuthoredBackground() {
      dateField(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.getFormat().getDefaultFormat().setForegroundValue("0x000000");
      info.getFormat().getUserDefinedFormat().setBackgroundValue("0xffffff");
      info.setVizMark(VizMark.MODERN_DARK);

      assertNotNull(model().getObjectFormat().getForeground());
   }

   @Test
   void b1ClosedFieldHeightFollowsTheDashboardDensity() {
      dateField(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);

      vs.getViewsheetInfo().setVizDensity("compact");
      assertEquals(26, model().getDateFieldHeight());
      vs.getViewsheetInfo().setVizDensity("comfortable");
      assertEquals(30, model().getDateFieldHeight());
      vs.getViewsheetInfo().setVizDensity("dense");
      assertEquals(20, model().getDateFieldHeight());
   }
}
