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
package inetsoft.report.script.viewsheet;

import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.CalendarVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.CalendarQuickRange;
import inetsoft.uql.viewsheet.internal.CalendarVSAssemblyInfo;
import inetsoft.util.script.graal.GraalJavaScriptEngine;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #85437: the script reads and writes of the Date field (criteria G3, G6, G7, G12, H5).
 * The expected dates are those of the issue: d2024-8-1 is 1 Sep 2024 (zero-based month).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class CalendarVSAScriptableDateFieldTest {
   private CalendarVSAScriptable script;
   private CalendarVSAssemblyInfo info;
   private CalendarVSAScriptable classicScript;
   private CalendarVSAssemblyInfo classicInfo;
   private TimeZone savedZone;

   @BeforeEach
   void setUp() {
      savedZone = TimeZone.getDefault();
      // noon of 17 Sep 2024 in the zone this JVM runs in, so the server's day is the same in
      // every zone the test is run in
      CalendarQuickRange.setClockForTesting(Clock.fixed(
         LocalDate.of(2024, 9, 17).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant(),
         ZoneId.systemDefault()));
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");

      CalendarVSAssembly field = new CalendarVSAssembly();
      info = (CalendarVSAssemblyInfo) field.getVSAssemblyInfo();
      info.setName("Field1");
      info.setDateControlValue("field");
      info.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.setSelectedDateFormat("MMM d, yyyy");
      vs.addAssembly(field);

      CalendarVSAssembly classic = new CalendarVSAssembly();
      classicInfo = (CalendarVSAssemblyInfo) classic.getVSAssemblyInfo();
      classicInfo.setName("Classic1");
      classicInfo.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      vs.addAssembly(classic);

      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(box.getID()).thenReturn("vs1");
      when(box.getViewsheet()).thenReturn(vs);

      script = new CalendarVSAScriptable(box);
      script.setAssembly("Field1");
      classicScript = new CalendarVSAScriptable(box);
      classicScript.setAssembly("Classic1");
   }

   @AfterEach
   void tearDown() {
      CalendarQuickRange.setClockForTesting(null);
      TimeZone.setDefault(savedZone);
   }

   private static Date local(int year, int month1, int day) {
      return new GregorianCalendar(year, month1 - 1, day).getTime();
   }

   // Bug #85489 J6d, J6i: the fiscal year start

   @Test
   void j6FiscalStartOutOfRangeKeepsTheStoredValue() {
      script.putMember("fiscalYearStartMonth", 4);
      script.putMember("fiscalYearStartDay", 15);
      assertEquals(4, info.getFiscalYearStartMonth());
      assertEquals(15, info.getFiscalYearStartDay());

      for(Object bad : new Object[] { 0, 13, "x", 4.5 }) {
         script.putMember("fiscalYearStartMonth", bad);
         assertEquals(4, info.getFiscalYearStartMonth(), String.valueOf(bad));
      }

      for(Object bad : new Object[] { 0, 31, "x" }) {
         script.putMember("fiscalYearStartDay", bad);
         assertEquals(15, info.getFiscalYearStartDay(), String.valueOf(bad));
      }

      classicScript.putMember("fiscalYearStartMonth", 4);
      assertEquals(1, classicInfo.getFiscalYearStartMonth());
   }

   // Bug #85489 K3b, K4d, K4j: designer entries from script

   private static Map<String, Object> entry(String label, int from, int to) {
      return Map.of("label", label,
                    "from", Map.of("anchor", "today", "offset", from, "unit", "day"),
                    "to", Map.of("anchor", "today", "offset", to, "unit", "day"));
   }

   @Test
   void k4jEntriesAreWrittenReadAndPickedByLabel() {
      script.putMember("quickRangeEntries", new Object[] {
         entry("Last 90 days", -90, -1), entry("Reversed", 0, -1), entry("Today", 0, 0) });

      assertEquals(List.of("Last 90 days"), info.getQuickRangeEntries().stream()
         .map(e -> e.label()).toList());
      assertEquals(1, ((Object[]) script.getMember("quickRangeEntries")).length);

      script.putMember("quickRange", "Last 90 days");
      assertEquals("Last 90 days", info.getQuickRangeToken());
      assertArrayEquals(new String[] { "d2024-5-19", "d2024-8-16" }, info.getDates());
   }

   @Test
   void k4jEntriesAndFiscalStartThroughTheScriptEngine() throws Exception {
      GraalJavaScriptEngine engine = new GraalJavaScriptEngine();
      engine.init(new HashMap<>());

      try {
         engine.put("s", script);
         engine.exec(engine.compile(
            "s.fiscalYearStartMonth = 4; s.quickRangeEntries = [{label: 'Last 90 days'," +
            " from: {anchor: 'today', offset: -90, unit: 'day'}, to: {date: '2024-09-16'}}];"),
                     null, null);
         assertEquals(4, info.getFiscalYearStartMonth());
         assertEquals("Last 90 days", info.getQuickRangeEntries().get(0).label());
         Object read = engine.exec(engine.compile(
            "var e = s.quickRangeEntries[0];" +
            " e.label + '|' + e.from.anchor + '|' + e.from.offset + '|' + e.to.date"), null, null);
         assertEquals("Last 90 days|today|-90|2024-09-16", String.valueOf(read));

         // what was read can be written back
         engine.exec(engine.compile("s.quickRangeEntries = s.quickRangeEntries;"), null, null);
         assertEquals(1, info.getQuickRangeEntries().size());
      }
      finally {
         engine.close();
      }
   }

   // G6

   @Test
   void g6DateRangeReads() {
      info.setDates(new String[] { "d2024-8-1", "d2024-8-14" }, true);

      assertEquals(local(2024, 9, 1), script.getMember("selectedStart"));
      assertEquals(local(2024, 9, 14), script.getMember("selectedEnd"));
      assertEquals("Sep 1, 2024 \u2013 Sep 14, 2024", script.getMember("selectedText"));
      assertArrayEquals(new String[] { "d2024-8-1", "d2024-8-14" },
                        (String[]) script.getMember("selectedObjects"));
   }

   @Test
   void g6SingleDateReads() {
      info.setViewModeValue(CalendarVSAssemblyInfo.SINGLE_CALENDAR_MODE);
      info.setDates(new String[] { "d2024-8-1" }, true);

      assertEquals(local(2024, 9, 1), script.getMember("selectedStart"));
      assertEquals(local(2024, 9, 1), script.getMember("selectedEnd"));
      assertEquals("Sep 1, 2024", script.getMember("selectedText"));
   }

   @Test
   void g6NothingSelected() {
      assertNull(script.getMember("selectedStart"));
      assertNull(script.getMember("selectedEnd"));
      assertEquals("", script.getMember("selectedText"));
      assertArrayEquals(new String[0], (String[]) script.getMember("selectedObjects"));
   }

   @Test
   void g6BeginOnly() {
      info.setDates(new String[] { "d2024-8-1" }, true);

      assertEquals(local(2024, 9, 1), script.getMember("selectedStart"));
      assertNull(script.getMember("selectedEnd"));
      assertEquals("Sep 1, 2024", script.getMember("selectedText"));
   }

   @Test
   void g6DefaultFormatIsTheMediumStyleAndAnyFormatIsHonoured() {
      info.setSelectedDateFormat(null);
      info.setDates(new String[] { "d2024-8-1", "d2024-8-14" }, true);
      assertEquals("Sep 1, 2024 \u2013 Sep 14, 2024", script.getMember("selectedText"));

      info.setSelectedDateFormat("yyyy-MM-dd");
      assertEquals("2024-09-01 \u2013 2024-09-14", script.getMember("selectedText"));
   }

   @Test
   void g6AliveQuickRangeReadsTheResolvedDates() {
      script.putMember("quickRange", "last7days");
      assertEquals(local(2024, 9, 10), script.getMember("selectedStart"));
      assertEquals(local(2024, 9, 16), script.getMember("selectedEnd"));
   }

   /**
    * G6: local midnight in the server JVM's default zone, whatever the zone is. The test sets
    * the zone itself, the surefire run with -Duser.timezone covers the zone of the process.
    */
   @Test
   void g6LocalMidnightInTheJvmDefaultZone() {
      info.setDates(new String[] { "d2024-8-1", "d2024-8-14" }, true);

      for(String zone : new String[] { "Pacific/Auckland", "America/Los_Angeles", "UTC" }) {
         TimeZone.setDefault(TimeZone.getTimeZone(zone));
         ZoneId id = ZoneId.of(zone);
         Date start = (Date) script.getMember("selectedStart");
         Date end = (Date) script.getMember("selectedEnd");
         assertEquals(LocalDate.of(2024, 9, 1).atStartOfDay(id).toInstant(), start.toInstant(), zone);
         assertEquals(LocalDate.of(2024, 9, 14).atStartOfDay(id).toInstant(), end.toInstant(), zone);
         assertEquals(LocalTime.MIDNIGHT, start.toInstant().atZone(id).toLocalTime(), zone);
      }
   }

   // G7

   @Test
   void g7AssignmentsHaveNoEffectAndNoError() {
      info.setDates(new String[] { "d2024-8-1", "d2024-8-14" }, true);

      assertDoesNotThrow(() -> script.putMember("selectedStart", new Date(0)));
      assertDoesNotThrow(() -> script.putMember("selectedEnd", "x"));
      assertDoesNotThrow(() -> script.putMember("selectedText", "changed"));
      assertDoesNotThrow(() -> script.putMember("selectedText", null));

      assertEquals(local(2024, 9, 1), script.getMember("selectedStart"));
      assertEquals(local(2024, 9, 14), script.getMember("selectedEnd"));
      assertEquals("Sep 1, 2024 \u2013 Sep 14, 2024", script.getMember("selectedText"));
      assertArrayEquals(new String[] { "d2024-8-1", "d2024-8-14" }, info.getDates());
   }

   @Test
   void g7TheClassicCalendarDoesNotExposeThem() {
      classicInfo.setDates(new String[] { "d2024-8-1", "d2024-8-14" }, true);

      for(String name : new String[] { "selectedStart", "selectedEnd", "selectedText" }) {
         assertFalse(classicScript.hasMember(name), name);
         assertNull(classicScript.getMember(name), name);
         assertFalse(Arrays.asList(classicScript.getMemberKeys()).contains(name), name);
         assertDoesNotThrow(() -> classicScript.putMember(name, "x"), name);
      }

      assertTrue(script.hasMember("selectedStart"));
      assertTrue(Arrays.asList(script.getMemberKeys()).contains("selectedText"));
      // the other new properties are not read-only reads: the Classic calendar has no effect
      assertEquals("classic", classicScript.getMember("dateControl"));
   }

   // G12 / H5

   @Test
   void g12SelectedObjectsKeepsItsFormatAndItsSetterItsInputs() {
      // Date objects and the day tokens, as before
      script.putMember("selectedObjects", new Object[] { new GregorianCalendar(2024, 8, 1).getTime(),
                                                         new GregorianCalendar(2024, 8, 14).getTime() });
      assertArrayEquals(new String[] { "d2024-8-1", "d2024-8-14" },
                        (String[]) script.getMember("selectedObjects"));

      script.putMember("selectedObjects", new Object[] { "d2024-8-3", "d2024-8-9" });
      assertArrayEquals(new String[] { "d2024-8-3", "d2024-8-9" },
                        (String[]) script.getMember("selectedObjects"));

      script.putMember("selectedObjects", new Object[0]);
      assertArrayEquals(new String[0], (String[]) script.getMember("selectedObjects"));
   }

   @Test
   void h5WritingSelectedObjectsClearsTheToken() {
      script.putMember("quickRange", "Last 7 days");
      assertEquals("last7days", script.getMember("quickRange"));

      script.putMember("selectedObjects", new Object[] { "d2024-8-3", "d2024-8-9" });
      assertEquals("", script.getMember("quickRange"));
      assertNull(info.getQuickRangeToken());
      assertNull(info.getActiveQuickRange());
      assertArrayEquals(new String[] { "d2024-8-3", "d2024-8-9" }, info.getDates());
   }

   // G3

   @Test
   void g3QuickRangeByIdOrLabelStoresTheTokenAndResolves() {
      script.putMember("quickRange", "last30days");
      assertEquals("last30days", script.getMember("quickRange"));
      assertArrayEquals(new String[] { "d2024-7-18", "d2024-8-16" }, info.getDates());

      script.putMember("quickRange", "This month");
      assertEquals("thisMonth", script.getMember("quickRange"));
      assertArrayEquals(new String[] { "d2024-8-1", "d2024-8-17" }, info.getDates());
      assertEquals("thisMonth", info.getQuickRangeToken());
   }

   @Test
   void g3UnknownQuickRangeIsIgnored() {
      script.putMember("quickRange", "yesterday");
      assertDoesNotThrow(() -> script.putMember("quickRange", "last 8 days"));
      assertDoesNotThrow(() -> script.putMember("quickRange", null));
      assertEquals("yesterday", script.getMember("quickRange"));
      assertArrayEquals(new String[] { "d2024-8-16", "d2024-8-16" }, info.getDates());

      // a built-in that is switched off is not selectable either
      script.putMember("quickRanges", new Object[] { "today" });
      script.putMember("quickRange", "thisYear");
      assertEquals("yesterday", script.getMember("quickRange"));
   }

   @Test
   void g3ModeKindAndQuickRangesWork() {
      assertEquals("field", script.getMember("dateControl"));
      assertEquals(Boolean.TRUE, script.getMember("doubleCalendar"));

      // D2: doubleCalendar stays the boolean property, true is Date range
      script.putMember("doubleCalendar", false);
      assertEquals(CalendarVSAssemblyInfo.SINGLE_CALENDAR_MODE, info.getViewMode());
      assertEquals(Boolean.FALSE, script.getMember("doubleCalendar"));
      script.putMember("doubleCalendar", true);
      assertEquals(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE, info.getViewMode());

      script.putMember("dateControl", "classic");
      assertEquals("classic", script.getMember("dateControl"));
      assertFalse(info.isDateField());
      script.putMember("dateControl", "field");
      assertTrue(info.isDateField());

      // a calendar that stores no list has the eight of before Bug #85489
      assertArrayEquals(CalendarQuickRange.LEGACY_BUILT_INS.toArray(),
                        (String[]) script.getMember("quickRanges"));
      script.putMember("quickRanges", new Object[] { "today", "Last month" });
      assertArrayEquals(new String[] { "today", "lastMonth" },
                        (String[]) script.getMember("quickRanges"));
      script.putMember("quickRanges", new Object[0]);
      assertArrayEquals(new String[0], (String[]) script.getMember("quickRanges"));
      assertFalse(info.isQuickRangesOn());

      // with Quick ranges off there is nothing to select
      script.putMember("defaultQuickRange", "last7days");
      assertEquals("", script.getMember("defaultQuickRange"));
      script.putMember("quickRanges", new Object[] { "last7days" });
      script.putMember("defaultQuickRange", "last7days");
      assertEquals("last7days", script.getMember("defaultQuickRange"));
      script.putMember("defaultQuickRange", "");
      assertEquals("", script.getMember("defaultQuickRange"));
      assertEquals(0, info.getDates().length);
   }

   // Bug #85489: a reset resolves the stored quick range before the scripts run

   @Test
   void j6FiscalStartFromScriptMovesTheDatesOfTheStoredQuickRange() {
      info.setQuickRangeBuiltInsValue(CalendarQuickRange.BUILT_INS);
      info.setQuickRange("thisFiscalYear", null);
      assertArrayEquals(new String[] { "d2024-0-1", "d2024-8-17" }, info.getDates());

      script.putMember("fiscalYearStartMonth", 4);
      assertArrayEquals(new String[] { "d2024-3-1", "d2024-8-17" }, info.getDates());
      script.putMember("fiscalYearStartDay", 15);
      assertArrayEquals(new String[] { "d2024-3-15", "d2024-8-17" }, info.getDates());
      assertEquals("thisFiscalYear", info.getQuickRangeToken());
   }

   @Test
   void k4jEntriesFromScriptMoveTheDatesOfTheStoredQuickRange() {
      script.putMember("quickRangeEntries", new Object[] { entry("Recent", -90, -1) });
      script.putMember("quickRange", "Recent");

      script.putMember("quickRangeEntries", new Object[] { entry("Recent", -2, 0) });
      assertArrayEquals(new String[] { "d2024-8-15", "d2024-8-17" }, info.getDates());
      assertEquals("Recent", info.getQuickRangeToken());
   }

   @Test
   void j6AScriptFiscalStartLeavesHandPickedDatesAlone() {
      info.setDates(new String[] { "d2024-8-3", "d2024-8-9" }, true);
      script.putMember("fiscalYearStartMonth", 4);
      assertArrayEquals(new String[] { "d2024-8-3", "d2024-8-9" }, info.getDates());
      assertNull(info.getQuickRangeToken());
   }

   @Test
   void g3TheNewPropertiesAreIgnoredByTheClassicCalendar() {
      classicScript.putMember("quickRange", "today");
      classicScript.putMember("quickRanges", new Object[] { "today" });
      classicScript.putMember("defaultQuickRange", "today");

      assertNull(classicInfo.getQuickRangeToken());
      assertEquals(0, classicInfo.getDates().length);
      assertEquals("", classicScript.getMember("quickRange"));
      assertEquals("", classicScript.getMember("defaultQuickRange"));
      assertNull(classicInfo.getQuickRangeBuiltInsValue());
   }

   @Test
   void g3MinAndMaxWithNullOrAnUnparsableValueDoNotThrow() {
      assertDoesNotThrow(() -> script.putMember("min", null));
      assertDoesNotThrow(() -> script.putMember("max", null));
      assertDoesNotThrow(() -> script.putMember("min", "not a date"));
      assertDoesNotThrow(() -> script.putMember("max", "not a date"));
      assertDoesNotThrow(() -> script.putMember("min", 42));
      assertDoesNotThrow(() -> script.putMember("max", new Object()));
      assertNull(script.getMember("min"));
      assertNull(script.getMember("max"));

      // a good value still works afterwards
      script.putMember("min", new Date(125, 1, 20));
      assertNotNull(script.getMember("min"));
      assertDoesNotThrow(() -> script.putMember("min", null));
   }

   @Test
   void theDateFieldForcesDaySelectionForDateValues() {
      info.setDaySelectionValue(false);
      info.setYearViewValue(true);
      script.putMember("selectedObjects", new Object[] { new GregorianCalendar(2024, 8, 5).getTime() });
      assertArrayEquals(new String[] { "d2024-8-5" }, (String[]) script.getMember("selectedObjects"));
   }
}
