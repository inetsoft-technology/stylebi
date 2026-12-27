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
package inetsoft.uql.viewsheet.internal;

import inetsoft.mv.trans.RangeInfo;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.CalendarVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.Tool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;

import java.awt.Dimension;
import java.io.ByteArrayInputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85437: the data layer of the Date field calendar, stored attributes (criteria A2, A5, I2),
 * the writers of the dates and the token (G1, G4, G5, G13, G17), the clamping setter (C13, C14).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class CalendarVSAssemblyInfoDateFieldTest {
   // the server's day for every test: 17 Sep 2024
   private static final Clock CLOCK = Clock.fixed(Instant.parse("2024-09-17T12:00:00Z"),
                                                  ZoneOffset.UTC);
   private static final int RANGE = CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE;
   private static final int SINGLE = CalendarVSAssemblyInfo.SINGLE_CALENDAR_MODE;
   private TimeZone savedZone;

   @BeforeEach
   void setUp() {
      savedZone = TimeZone.getDefault();
      TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
      CalendarQuickRange.setClockForTesting(CLOCK);
   }

   @AfterEach
   void tearDown() {
      CalendarQuickRange.setClockForTesting(null);
      TimeZone.setDefault(savedZone);
   }

   private static CalendarVSAssembly dateField(Viewsheet vs, String name, int mode) {
      CalendarVSAssembly cal = new CalendarVSAssembly(vs, name);
      CalendarVSAssemblyInfo info = info(cal);
      info.setDateControlValue("field");
      info.setViewModeValue(mode);
      vs.addAssembly(cal);
      return cal;
   }

   private static CalendarVSAssemblyInfo info(CalendarVSAssembly cal) {
      return (CalendarVSAssemblyInfo) cal.getVSAssemblyInfo();
   }

   private static String xml(Viewsheet vs) {
      StringWriter buffer = new StringWriter();
      PrintWriter writer = new PrintWriter(buffer);
      writer.println("<viewsheet>");
      vs.writeXML(writer);
      writer.println("</viewsheet>");
      writer.flush();
      return buffer.toString();
   }

   private static Viewsheet parse(String xml) throws Exception {
      Document doc = Tool.parseXML(
         new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
      Viewsheet vs = new Viewsheet();
      vs.parseXML(doc.getDocumentElement(), false);
      return vs;
   }

   private static CalendarVSAssembly reload(Viewsheet vs, String name) throws Exception {
      return (CalendarVSAssembly) parse(xml(vs)).getAssembly(name);
   }

   // A2: a calendar that was not edited writes no new attribute, and a file written before this
   // change loads as the classic calendar

   @Test
   void a2UneditedCalendarWritesNothingNew() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new CalendarVSAssembly(vs, "Calendar1"));
      String xml = xml(vs);

      assertFalse(xml.contains("dateControl"), "dateControl written");
      assertFalse(xml.contains("quickRange"), "a quick range attribute or element was written");
      assertFalse(xml.contains("state_quickrange"), "the quick range state was written");

      // the same file is what a build before this change wrote: it loads as classic
      CalendarVSAssemblyInfo loaded = info(reload(vs, "Calendar1"));
      assertEquals("classic", loaded.getDateControl());
      assertFalse(loaded.isDateField());
      assertNull(loaded.getQuickRangeToken());
      assertNull(loaded.getQuickRangeBuiltInsValue());
      assertEquals(CalendarQuickRange.LEGACY_BUILT_INS, loaded.getQuickRangeBuiltIns());
      assertEquals(xml, xml(parse(xml)), "saving what was loaded changes the XML");
   }

   @Test
   void a2ExplicitClassicEqualsAbsent() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = new CalendarVSAssembly(vs, "Calendar1");
      info(cal).setDateControlValue("classic");
      vs.addAssembly(cal);
      assertFalse(xml(vs).contains("dateControl"));
   }

   // Bug #85489 L1a, L1c, L1e: the fiscal start and the designer entries

   private static final CalendarQuickRangeEntry ENTRY = new CalendarQuickRangeEntry(
      "Last 90 days", CalendarQuickRangeEntry.Bound.relative("today", -90, "day"),
      CalendarQuickRangeEntry.Bound.relative("today", -1, "day"));

   @Test
   void l1FiscalStartAndEntriesRoundTripAndAreAbsentByDefault() throws Exception {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = dateField(vs, "Calendar1", RANGE);
      String plain = xml(vs);
      assertFalse(plain.contains("fiscalYearStart"), "default fiscal start written");
      assertFalse(plain.contains("quickRangeEntries"), "no entries written");

      info(cal).setFiscalYearStartValue(4, 15);
      info(cal).setQuickRangeEntriesValue(List.of(ENTRY));
      assertTrue(info(cal).setQuickRange("Last 90 days", null));

      CalendarVSAssemblyInfo loaded = info(reload(vs, "Calendar1"));
      assertEquals(4, loaded.getFiscalYearStartMonth());
      assertEquals(15, loaded.getFiscalYearStartDay());
      assertEquals(List.of(ENTRY), loaded.getQuickRangeEntries());
      assertEquals("Last 90 days", loaded.getQuickRangeToken());

      CalendarVSAssemblyInfo copy = info(cal).clone(false);
      assertEquals(4, copy.getFiscalYearStartMonth());
      assertEquals(15, copy.getFiscalYearStartDay());
      assertEquals(List.of(ENTRY), copy.getQuickRangeEntries());
   }

   @Test
   void l1OutOfRangeFiscalStartInXmlLoadsAsTheDefaultOrTheLastDay() throws Exception {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = dateField(vs, "Calendar1", RANGE);
      info(cal).setFiscalYearStartValue(5, 20);
      String xml = xml(vs);

      for(String[] bad : new String[][] { { "13", "20", "1", "20" }, { "4", "31", "4", "30" },
                                          { "2", "29", "2", "28" } })
      {
         String changed = xml
            .replace("fiscalYearStartMonth=\"5\"", "fiscalYearStartMonth=\"" + bad[0] + "\"")
            .replace("fiscalYearStartDay=\"20\"", "fiscalYearStartDay=\"" + bad[1] + "\"");
         CalendarVSAssemblyInfo loaded =
            info((CalendarVSAssembly) parse(changed).getAssembly("Calendar1"));
         assertEquals(Integer.parseInt(bad[2]), loaded.getFiscalYearStartMonth(), bad[0]);
         assertEquals(Integer.parseInt(bad[3]), loaded.getFiscalYearStartDay(), bad[1]);
      }
   }

   @Test
   void j2dAllTimeIsTheControlsMinAndMax() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = dateField(vs, "Calendar1", RANGE);
      info(cal).setQuickRangeBuiltInsValue(CalendarQuickRange.BUILT_INS);
      info(cal).setRange(new String[] { "2020-0-1", "2025-11-31" });
      assertTrue(info(cal).setQuickRange("allTime", null));
      assertArrayEquals(new String[] { "d2020-0-1", "d2025-11-31" }, info(cal).getDates());

      // J7d: a changed data range is picked up
      info(cal).setRange(new String[] { "2019-0-1", "2026-11-31" });
      assertArrayEquals(new String[] { "d2019-0-1", "d2026-11-31" }, info(cal).getDates());
   }

   @Test
   void k3cEntryReversedTodayIsIgnoredThatDayOnly() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = dateField(vs, "Calendar1", RANGE);
      // from a fixed day to today: reversed before that day
      info(cal).setQuickRangeEntriesValue(List.of(new CalendarQuickRangeEntry(
         "Since", CalendarQuickRangeEntry.Bound.fixed(LocalDate.of(2024, 9, 20)),
         CalendarQuickRangeEntry.Bound.relative("today", 0, "day"))));
      assertFalse(info(cal).isQuickRangeEnabled("Since"));

      CalendarQuickRange.setClockForTesting(
         Clock.fixed(Instant.parse("2024-09-21T12:00:00Z"), ZoneOffset.UTC));
      assertTrue(info(cal).isQuickRangeEnabled("Since"));
   }

   // I2: XML round trip with and without the new fields

   @Test
   void i2RoundTripKeepsKindModeTokenAndDates() throws Exception {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = dateField(vs, "Calendar1", RANGE);
      assertTrue(info(cal).setQuickRange("last7days", null));
      assertArrayEquals(new String[] { "d2024-8-10", "d2024-8-16" }, info(cal).getDates());

      String text = xml(vs);
      assertTrue(text.contains("dateControl=\"field\""));
      assertTrue(text.contains("quickRangeToken=\"last7days\""));
      assertFalse(text.contains("quickRangeBuiltIns"), "no built-in list was set: absent");

      CalendarVSAssemblyInfo loaded = info(reload(vs, "Calendar1"));
      assertTrue(loaded.isDateField());
      assertEquals(RANGE, loaded.getViewMode());
      assertEquals("last7days", loaded.getQuickRangeToken());
      assertEquals("last7days", loaded.getActiveQuickRange());
      assertArrayEquals(new String[] { "d2024-8-10", "d2024-8-16" }, loaded.getDates());
      assertEquals(CalendarQuickRange.LEGACY_BUILT_INS, loaded.getQuickRangeBuiltIns());
   }

   @Test
   void i2BuiltInListRoundTripsAndEmptyListMeansOff() throws Exception {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly some = dateField(vs, "Some", RANGE);
      info(some).setQuickRangeBuiltInsValue(List.of("today", "thisYear"));
      CalendarVSAssembly none = dateField(vs, "None", RANGE);
      info(none).setQuickRangeBuiltInsValue(new ArrayList<>());
      dateField(vs, "All", RANGE);

      Viewsheet loaded = parse(xml(vs));
      CalendarVSAssemblyInfo isome = info((CalendarVSAssembly) loaded.getAssembly("Some"));
      CalendarVSAssemblyInfo inone = info((CalendarVSAssembly) loaded.getAssembly("None"));
      CalendarVSAssemblyInfo iall = info((CalendarVSAssembly) loaded.getAssembly("All"));

      assertEquals(List.of("today", "thisYear"), isome.getQuickRangeBuiltIns());
      assertTrue(isome.isQuickRangesOn());
      // the empty list survives the round trip and means Quick ranges off
      assertNotNull(inone.getQuickRangeBuiltInsValue());
      assertTrue(inone.getQuickRangeBuiltIns().isEmpty());
      assertFalse(inone.isQuickRangesOn());
      // an absent list means the eight of a calendar saved before Bug #85489
      assertNull(iall.getQuickRangeBuiltInsValue());
      assertEquals(8, iall.getQuickRangeBuiltIns().size());
      assertTrue(iall.isQuickRangesOn());
      assertFalse(inone.isQuickRangeEnabled("today"));
      assertTrue(isome.isQuickRangeEnabled("thisYear"));
      assertFalse(isome.isQuickRangeEnabled("yesterday"));
   }

   @Test
   void i2CloneAndCopyInfoCarryTheNewFields() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = dateField(vs, "Calendar1", RANGE);
      CalendarVSAssemblyInfo source = info(cal);
      source.setQuickRangeBuiltInsValue(new ArrayList<>(List.of("today", "lastMonth")));
      source.setQuickRange("today", null);

      for(boolean shallow : new boolean[] { true, false }) {
         CalendarVSAssemblyInfo copy = source.clone(shallow);
         assertTrue(copy.isDateField(), "shallow=" + shallow);
         assertEquals("today", copy.getQuickRangeToken(), "shallow=" + shallow);
         assertEquals(List.of("today", "lastMonth"), copy.getQuickRangeBuiltIns());
         assertArrayEquals(source.getDates(), copy.getDates());
      }

      // a deep clone does not share the list
      CalendarVSAssemblyInfo deep = source.clone(false);
      deep.setQuickRangeBuiltInsValue(new ArrayList<>(List.of("thisYear")));
      assertEquals(List.of("today", "lastMonth"), source.getQuickRangeBuiltIns());

      // copyInfo: kind and built-ins (view) and token with the dates (output data)
      CalendarVSAssembly target = new CalendarVSAssembly(vs, "Calendar2");
      info(target).setViewModeValue(RANGE);
      info(target).copyInfo(source);
      assertTrue(info(target).isDateField());
      assertEquals(List.of("today", "lastMonth"), info(target).getQuickRangeBuiltIns());
      assertEquals("today", info(target).getQuickRangeToken());
      assertArrayEquals(source.getDates(), info(target).getDates());

      // and back to classic and no list
      CalendarVSAssembly plain = new CalendarVSAssembly(vs, "Calendar3");
      info(plain).setViewModeValue(RANGE);
      info(target).copyInfo(info(plain));
      assertFalse(info(target).isDateField());
      assertNull(info(target).getQuickRangeBuiltInsValue());
   }

   // A5: the render decision

   @Test
   void a5PeriodOrWeekTokensRenderAsClassic() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssemblyInfo field = info(dateField(vs, "A", RANGE));
      assertTrue(field.rendersAsDateField(), "empty");
      field.setDates(new String[] { "d2024-8-1", "d2024-8-14" });
      assertTrue(field.rendersAsDateField(), "day tokens");

      field.setDates(new String[] { "w2024-8-2" }, true);
      assertTrue(field.isDateField(), "the kind is not rewritten");
      assertFalse(field.rendersAsDateField(), "a week token");
      field.setDates(new String[] { "m2024-8" }, true);
      assertFalse(field.rendersAsDateField(), "a month token");
      field.setDates(new String[] { "y2024" }, true);
      assertFalse(field.rendersAsDateField(), "a year token");

      field.setDates(new String[] { "d2024-8-1" }, true);
      assertTrue(field.rendersAsDateField());
      field.setPeriod(true);
      assertFalse(field.rendersAsDateField(), "period true");
      assertTrue(field.isDateField());
      field.setPeriod(false);
      assertTrue(field.rendersAsDateField(), "becomes a Date field again");

      CalendarVSAssemblyInfo classic = info(new CalendarVSAssembly(vs, "B"));
      assertFalse(classic.rendersAsDateField());
      assertEquals("classic", classic.getDateControl());
   }

   @Test
   void a5RenderDecisionSurvivesTheXmlRoundTripWithoutRewriting() throws Exception {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = dateField(vs, "Calendar1", RANGE);
      info(cal).setPeriod(true);
      info(cal).setDates(new String[] { "d2024-8-1", "d2024-8-2", "d2024-8-8", "d2024-8-9" }, true);
      CalendarVSAssemblyInfo loaded = info(reload(vs, "Calendar1"));
      assertTrue(loaded.isDateField());
      assertTrue(loaded.isPeriod());
      assertFalse(loaded.rendersAsDateField());
   }

   // G1 / G13 / writer table: who clears the token

   @Test
   void literalDateWritersClearTheToken() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = dateField(vs, "Calendar1", RANGE);
      CalendarVSAssemblyInfo info = info(cal);

      // a viewer pick through the assembly, also when the dates equal the quick range's
      info.setQuickRange("last7days", null);
      assertNotEquals(0, cal.setDates(info.getDates().clone()));
      assertNull(info.getQuickRangeToken(), "a pick of the same dates is literal");

      // current-selection un-select and Clear: resetSelection
      info.setQuickRange("last7days", null);
      assertTrue(cal.resetSelection());
      assertNull(info.getQuickRangeToken());
      assertEquals(0, info.getDates().length);

      // a script write of selectedObjects reaches the info with force
      info.setQuickRange("yesterday", null);
      info.setDates(new String[] { "d2024-8-1" }, true);
      assertNull(info.getQuickRangeToken());

      // source change: copyInfo with another column discards the dates and the token
      info.setQuickRange("today", null);
      CalendarVSAssemblyInfo other = new CalendarVSAssemblyInfo();
      other.setTableName("Other");
      other.setDateControlValue("field");
      other.setViewModeValue(RANGE);
      info.copyInfo(other);
      assertNull(info.getQuickRangeToken());
      assertEquals(0, info.getDates().length);
   }

   @Test
   void modeChangeClearsDatesAndTokenOnly() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = dateField(vs, "Calendar1", RANGE);
      CalendarVSAssemblyInfo info = info(cal);
      info.setQuickRangeBuiltInsValue(new ArrayList<>(List.of("today", "yesterday")));
      info.setQuickRange("today", null);
      Dimension size = new Dimension(300, 26);
      info.setPixelSize(size);

      CalendarVSAssemblyInfo single = info.clone(false);
      single.setViewModeValue(SINGLE);
      info.copyInfo(single);

      assertEquals(SINGLE, info.getViewModeValue());
      assertNull(info.getQuickRangeToken());
      assertEquals(0, info.getDates().length);
      // everything else is kept
      assertTrue(info.isDateField());
      assertEquals(List.of("today", "yesterday"), info.getQuickRangeBuiltIns());
      assertEquals(size, info.getPixelSize());

      // G4: the assembly's setter never changes the width of a Date field
      cal.setViewModeValue(RANGE);
      assertEquals(size, vs.getPixelSize(info));
      cal.setViewModeValue(SINGLE);
      assertEquals(size, vs.getPixelSize(info));
   }

   @Test
   void switchingTheStoredBuiltInOffClearsTheTokenAndTheDates() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = dateField(vs, "Calendar1", RANGE);
      CalendarVSAssemblyInfo info = info(cal);
      info.setQuickRange("last7days", null);

      CalendarVSAssemblyInfo off = info.clone(false);
      off.setQuickRangeBuiltInsValue(new ArrayList<>(List.of("today")));
      info.copyInfo(off);

      assertNull(info.getQuickRangeToken());
      assertEquals(0, info.getDates().length);
   }

   // the quick range

   @Test
   void setQuickRangeNeedsADateFieldInRangeModeAndAnEnabledBuiltIn() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssemblyInfo single = info(dateField(vs, "S", SINGLE));
      assertFalse(single.setQuickRange("today", null), "Single date has no quick ranges");

      CalendarVSAssemblyInfo classic = info(new CalendarVSAssembly(vs, "C"));
      classic.setViewModeValue(RANGE);
      assertFalse(classic.setQuickRange("today", null), "a Classic calendar ignores it");

      CalendarVSAssemblyInfo range = info(dateField(vs, "R", RANGE));
      range.setQuickRangeBuiltInsValue(new ArrayList<>(List.of("today")));
      assertTrue(range.setQuickRange("Today", null), "the English label");
      assertEquals("today", range.getQuickRangeToken());
      assertFalse(range.setQuickRange("yesterday", null), "switched off");
      assertFalse(range.setQuickRange("nonsense", null));
      assertFalse(range.setQuickRange(null, null));
      assertEquals("today", range.getQuickRangeToken(), "a rejected value changes nothing");
      assertArrayEquals(new String[] { "d2024-8-17", "d2024-8-17" }, range.getDates());
   }

   /**
    * Resolution on every reset: the token wins over the stale dates, an unknown token keeps the
    * dates it has and resolves to no selection.
    */
   @Test
   void resolutionWritesTheDatesOfTodayAndKeepsAnUnknownTokensDates() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = dateField(vs, "Calendar1", RANGE);
      CalendarVSAssemblyInfo info = info(cal);
      info.setDates(new String[] { "d2020-0-1", "d2020-0-2" }, true);
      info.setQuickRangeToken("last28days");

      assertNotEquals(0, cal.resolveQuickRange());
      assertArrayEquals(new String[] { "d2024-7-20", "d2024-8-16" }, info.getDates());
      assertEquals("last28days", info.getQuickRangeToken());

      // the same day: nothing changes. The next day (D4): it resolves again
      assertEquals(0, cal.resolveQuickRange(new CalendarQuickRange(CLOCK, ZoneOffset.UTC)));
      assertNotEquals(0, cal.resolveQuickRange(new CalendarQuickRange(
         Clock.fixed(Instant.parse("2024-09-18T12:00:00Z"), ZoneOffset.UTC))));
      assertArrayEquals(new String[] { "d2024-7-21", "d2024-8-17" }, info.getDates());

      // the built-in is switched off since: no selection from it, the dates stay
      info.setQuickRangeBuiltInsValue(new ArrayList<>(List.of("today")));
      assertEquals(0, cal.resolveQuickRange());
      assertArrayEquals(new String[] { "d2024-7-21", "d2024-8-17" }, info.getDates());
      assertNull(info.getActiveQuickRange(), "not live any more");

      // a token that is not a built-in at all
      info.setQuickRangeBuiltInsValue(null);
      info.setQuickRangeToken("last8days");
      assertEquals(0, cal.resolveQuickRange());
      assertEquals(2, info.getDates().length);

      // a literal selection is left alone
      info.setDates(new String[] { "d2024-0-1" }, true);
      assertEquals(0, cal.resolveQuickRange());
      assertArrayEquals(new String[] { "d2024-0-1" }, info.getDates());
   }

   @Test
   void aLiveQuickRangeStaysInTheDataOnEveryResetWithTheSameData() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = dateField(vs, "Calendar1", RANGE);
      CalendarVSAssemblyInfo info = info(cal);
      info.setQuickRangeToken("today");
      String[] data = { "2023-0-1", "2023-11-31" };

      for(int reset = 0; reset < 2; reset++) {
         cal.resolveQuickRange();
         cal.setRange(data.clone());

         assertArrayEquals(new String[] { "d2023-11-31", "d2023-11-31" }, info.getDates(),
                           "reset " + reset);
         assertEquals("today", info.getQuickRangeToken());
      }
   }

   // G1: bookmark save and restore

   private static String state(CalendarVSAssembly cal) {
      StringWriter buffer = new StringWriter();
      PrintWriter writer = new PrintWriter(buffer);
      cal.writeState(writer, false);
      writer.flush();
      return buffer.toString();
   }

   private static void restore(CalendarVSAssembly cal, String state) throws Exception {
      Document doc = Tool.parseXML(
         new ByteArrayInputStream(state.getBytes(StandardCharsets.UTF_8)));
      cal.parseState(doc.getDocumentElement());
   }

   @Test
   void g1BookmarkWithALiveQuickRangeShowsTheNewDaysDates() throws Exception {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = dateField(vs, "Calendar1", RANGE);
      info(cal).setQuickRange("last7days", null);
      String saved = state(cal);
      assertTrue(saved.contains("<state_quickrange token=\"last7days\"/>"), saved);
      assertTrue(saved.contains("d2024-8-10"), "the dates are saved next to the token");

      // a later server date
      CalendarQuickRange.setClockForTesting(
         Clock.fixed(Instant.parse("2024-10-03T12:00:00Z"), ZoneOffset.UTC));
      Viewsheet vs2 = new Viewsheet();
      CalendarVSAssembly target = dateField(vs2, "Calendar1", RANGE);
      restore(target, saved);

      assertEquals("last7days", info(target).getQuickRangeToken());
      assertEquals("last7days", info(target).getActiveQuickRange());
      assertArrayEquals(new String[] { "d2024-8-26", "d2024-9-2" }, info(target).getDates());
   }

   @Test
   void g1BookmarkWithHandPickedDatesRestoresLiterally() throws Exception {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = dateField(vs, "Calendar1", RANGE);
      info(cal).setDates(new String[] { "d2024-8-3", "d2024-8-9" }, true);
      String saved = state(cal);
      assertFalse(saved.contains("state_quickrange"), saved);

      Viewsheet vs2 = new Viewsheet();
      CalendarVSAssembly target = dateField(vs2, "Calendar1", RANGE);
      // the design default of the target is a quick range: the bookmark's literal dates win
      info(target).setQuickRange("today", null);
      restore(target, saved);
      assertNull(info(target).getQuickRangeToken());
      assertArrayEquals(new String[] { "d2024-8-3", "d2024-8-9" }, info(target).getDates());
   }

   @Test
   void g1BookmarkSavedBeforeThisChangeRestoresLiterally() throws Exception {
      // what the previous build wrote: state_dates, no quick range node
      String old = "<assembly class=\"inetsoft.uql.viewsheet.CalendarVSAssembly\">" +
         "<name><![CDATA[Calendar1]]></name><state_dates><date value=\"d2024-8-1\"/>" +
         "<date value=\"d2024-8-14\"/></state_dates><state_period period=\"false\" />" +
         "<state_month month=\"false\" /><state_view mode=\"2\" /></assembly>";
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = new CalendarVSAssembly(vs, "Calendar1");
      vs.addAssembly(cal);
      restore(cal, old);
      assertNull(info(cal).getQuickRangeToken());
      assertArrayEquals(new String[] { "d2024-8-1", "d2024-8-14" }, info(cal).getDates());
      assertEquals(RANGE, info(cal).getViewModeValue());
   }

   @Test
   void g1DesignXmlKeepsTheDefaultQuickRangeAndItsDates() throws Exception {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = dateField(vs, "Calendar1", RANGE);
      info(cal).setQuickRange("thisMonth", null);
      CalendarVSAssemblyInfo loaded = info(reload(vs, "Calendar1"));
      assertEquals("thisMonth", loaded.getQuickRangeToken());
      assertArrayEquals(new String[] { "d2024-8-1", "d2024-8-17" }, loaded.getDates());
   }

   // Bug #85489 L3d, K4g: a designer entry in a bookmark

   private static CalendarQuickRangeEntry lastDays(String label, int days) {
      return CalendarQuickRangeEntry.fromMap(Map.of(
         "label", label,
         "from", Map.of("anchor", "today", "offset", -days, "unit", "day"),
         "to", Map.of("anchor", "today", "offset", 0, "unit", "day")));
   }

   @Test
   void k4gBookmarkWithADesignerTokenReResolvesOnAnotherDay() throws Exception {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = dateField(vs, "Calendar1", RANGE);
      info(cal).setQuickRangeEntriesValue(List.of(lastDays("Recent", 7)));
      info(cal).setFiscalYearStartValue(4, 15);
      assertTrue(info(cal).setQuickRange("Recent", null));
      String saved = state(cal);
      assertTrue(saved.contains("<state_quickrange token=\"Recent\"/>"), saved);
      // the token and the dates only: the entries and the fiscal start are author properties
      assertFalse(saved.contains("fiscalYearStart"), saved);
      assertFalse(saved.contains("quickRangeEntr"), saved);

      CalendarQuickRange.setClockForTesting(
         Clock.fixed(Instant.parse("2024-10-03T12:00:00Z"), ZoneOffset.UTC));
      Viewsheet vs2 = new Viewsheet();
      CalendarVSAssembly target = dateField(vs2, "Calendar1", RANGE);
      info(target).setQuickRangeEntriesValue(List.of(lastDays("Recent", 2)));
      restore(target, saved);

      assertEquals("Recent", info(target).getQuickRangeToken());
      assertArrayEquals(new String[] { "d2024-9-1", "d2024-9-3" }, info(target).getDates());
      assertEquals(1, info(target).getFiscalYearStartMonth());
   }

   @Test
   void k4iBookmarkWithAnUnknownLabelSelectsNothingAndKeepsTheDates() throws Exception {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly cal = dateField(vs, "Calendar1", RANGE);
      info(cal).setQuickRangeEntriesValue(List.of(lastDays("Recent", 7)));
      info(cal).setQuickRange("Recent", null);
      String saved = state(cal);

      Viewsheet vs2 = new Viewsheet();
      CalendarVSAssembly target = dateField(vs2, "Calendar1", RANGE);
      restore(target, saved);

      assertNull(info(target).getActiveQuickRange());
      assertArrayEquals(new String[] { "d2024-8-10", "d2024-8-17" }, info(target).getDates());
   }

   // G5: shared filters

   @Test
   void k4iSharedFilterTargetsResolveADesignerTokenForThemselves() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly source = dateField(vs, "Source", RANGE);
      info(source).setQuickRangeEntriesValue(List.of(lastDays("Recent", 7)));
      info(source).setQuickRange("Recent", null);

      CalendarVSAssembly same = dateField(vs, "Same", RANGE);
      info(same).setQuickRangeEntriesValue(List.of(lastDays("Recent", 2)));
      CalendarVSAssembly without = dateField(vs, "Without", RANGE);
      same.copyStateSelection(source);
      without.copyStateSelection(source);

      assertEquals("Recent", info(same).getQuickRangeToken());
      assertArrayEquals(new String[] { "d2024-8-15", "d2024-8-17" }, info(same).getDates());
      // no such label there: no quick range, the copied dates
      assertNull(info(without).getQuickRangeToken());
      assertArrayEquals(new String[] { "d2024-8-10", "d2024-8-17" }, info(without).getDates());
   }

   @Test
   void g5CopyStateSelectionResolvesEachTargetForItselfWithItsOwnMinMax() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly source = dateField(vs, "Source", RANGE);
      info(source).setQuickRange("last28days", null);

      CalendarVSAssembly open = dateField(vs, "Open", RANGE);
      CalendarVSAssembly limited = dateField(vs, "Limited", RANGE);
      info(limited).setMaxValue("2024-09-01");

      assertNotEquals(0, open.copyStateSelection(source));
      assertNotEquals(0, limited.copyStateSelection(source));

      assertEquals("last28days", info(open).getQuickRangeToken());
      assertEquals("last28days", info(limited).getQuickRangeToken());
      assertArrayEquals(new String[] { "d2024-7-20", "d2024-8-16" }, info(open).getDates());
      // the target's own Max (1 Sep 2024 is 2024-8-1) limits its copy
      assertArrayEquals(new String[] { "d2024-7-20", "d2024-8-1" }, info(limited).getDates());
   }

   @Test
   void g5LiteralSelectionIsCopiedLiterally() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly source = dateField(vs, "Source", RANGE);
      info(source).setDates(new String[] { "d2024-8-3", "d2024-8-9" }, true);
      CalendarVSAssembly target = dateField(vs, "Target", RANGE);
      info(target).setQuickRange("today", null);
      target.copyStateSelection(source);
      assertNull(info(target).getQuickRangeToken());
      assertArrayEquals(new String[] { "d2024-8-3", "d2024-8-9" }, info(target).getDates());
   }

   // H4/C14: the author's Min and Max are the limits of a Date field, not cut by the data range

   @Test
   void h4AuthorMinMaxAreTheLimitsOfADateFieldWhateverTheDataRangeIs() {
      CalendarVSAssemblyInfo info = limited(RANGE);
      info.setMinValue("2026-01-01");
      info.setMaxValue("2027-12-31");
      // the data only reaches from 2026-03-04 to 2026-12-24 (range strings: zero-based month)
      info.setRange(new String[] { "2026-2-4", "2026-11-24" });
      assertArrayEquals(new String[] { "2026-0-1", "2027-11-31" }, info.getRange());

      // a side the author left empty comes from the data
      info.setMinValue(null);
      assertArrayEquals(new String[] { "2026-2-4", "2027-11-31" }, info.getRange());
      info.setMinValue("2026-01-01");
      info.setMaxValue(null);
      assertArrayEquals(new String[] { "2026-0-1", "2026-11-24" }, info.getRange());
   }

   @Test
   void h4ClassicCalendarStillIntersectsMinMaxWithTheDataRange() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssemblyInfo info = info(new CalendarVSAssembly(vs, "Classic1"));
      info.setMinValue("2026-01-01");
      info.setMaxValue("2027-12-31");
      info.setRange(new String[] { "2026-2-4", "2026-11-24" });
      assertArrayEquals(new String[] { "2026-2-4", "2026-11-24" }, info.getRange());
   }

   // the clamping setter

   private static CalendarVSAssemblyInfo limited(int mode) {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssemblyInfo info = info(dateField(vs, "Calendar1", mode));
      // 5 Sep 2024 to 25 Sep 2024 (design values are yyyy-MM-dd)
      info.setMinValue("2024-09-05");
      info.setMaxValue("2024-09-25");
      return info;
   }

   @Test
   void c14RangePartlyOutsideMinMaxIsClamped() {
      CalendarVSAssemblyInfo info = limited(RANGE);

      CalendarSelectionResult r = info.setDateFieldSelection(
         new String[] { "d2024-8-1", "d2024-8-30" }, null, null);
      assertArrayEquals(new String[] { "d2024-8-5", "d2024-8-25" }, r.dates());
      assertArrayEquals(new String[] { "d2024-8-5", "d2024-8-25" }, info.getDates());
      assertEquals(LocalDate.of(2024, 9, 5), r.beginLimitedTo());
      assertEquals(LocalDate.of(2024, 9, 25), r.endLimitedTo());
      assertEquals(LocalDate.of(2024, 9, 5), r.firstAllowed());
      assertEquals(LocalDate.of(2024, 9, 25), r.lastAllowed());
      assertFalse(r.swapped());
      assertTrue(r.isChanged());
      assertNull(r.token());

      // only the end is outside
      r = info.setDateFieldSelection(new String[] { "d2024-8-10", "d2024-9-3" }, null, null);
      assertArrayEquals(new String[] { "d2024-8-10", "d2024-8-25" }, r.dates());
      assertNull(r.beginLimitedTo());
      assertEquals(LocalDate.of(2024, 9, 25), r.endLimitedTo());

      // only the begin is outside
      r = info.setDateFieldSelection(new String[] { "d2024-7-30", "d2024-8-10" }, null, null);
      assertArrayEquals(new String[] { "d2024-8-5", "d2024-8-10" }, r.dates());
      assertEquals(LocalDate.of(2024, 9, 5), r.beginLimitedTo());
      assertNull(r.endLimitedTo());

      // inside: nothing changes
      r = info.setDateFieldSelection(new String[] { "d2024-8-10", "d2024-8-12" }, null, null);
      assertFalse(r.isChanged());
      assertArrayEquals(new String[] { "d2024-8-10", "d2024-8-12" }, info.getDates());
   }

   @Test
   void c13EndBeforeBeginSwapsAndSaysSo() {
      CalendarVSAssemblyInfo info = limited(RANGE);
      CalendarSelectionResult r = info.setDateFieldSelection(
         new String[] { "d2024-8-12", "d2024-8-9" }, null, null);
      assertTrue(r.swapped());
      assertArrayEquals(new String[] { "d2024-8-9", "d2024-8-12" }, info.getDates());
      assertNull(r.beginLimitedTo());
      assertNull(r.endLimitedTo());

      // swapped and then clamped: 1 Oct then 1 Sep become 1 Sep and 1 Oct, limited to 5 and 25 Sep
      r = info.setDateFieldSelection(new String[] { "d2024-9-1", "d2024-8-1" }, null, null);
      assertTrue(r.swapped());
      assertArrayEquals(new String[] { "d2024-8-5", "d2024-8-25" }, info.getDates());
      assertEquals(LocalDate.of(2024, 9, 5), r.beginLimitedTo());
      assertEquals(LocalDate.of(2024, 9, 25), r.endLimitedTo());
   }

   @Test
   void singleDateIsClampedAndKeepsOneDate() {
      CalendarVSAssemblyInfo info = limited(SINGLE);
      CalendarSelectionResult r = info.setDateFieldSelection(
         new String[] { "d2024-8-30", "d2024-8-31" }, null, null);
      assertArrayEquals(new String[] { "d2024-8-25" }, r.dates());
      assertEquals(LocalDate.of(2024, 9, 25), r.beginLimitedTo());

      r = info.setDateFieldSelection(new String[] { "d2024-8-10" }, "today", null);
      assertNull(r.token(), "Single date has no quick ranges");
      assertArrayEquals(new String[] { "d2024-8-10" }, info.getDates());
   }

   @Test
   void onlyDayTokensAreAccepted() {
      CalendarVSAssemblyInfo info = limited(RANGE);
      info.setDateFieldSelection(new String[] { "w2024-8-2", "m2024-8", "d2024-8-10" }, null, null);
      assertArrayEquals(new String[] { "d2024-8-10" }, info.getDates(),
                        "A5: the Date field never writes a week, month or year token");
      info.setDateFieldSelection(null, null, null);
      assertEquals(0, info.getDates().length);
   }

   @Test
   void aQuickRangeIsResolvedByTheServerNotTheClient() {
      CalendarVSAssemblyInfo info = info(dateField(new Viewsheet(), "C", RANGE));
      // D2: the client's dates are those of a browser in another zone, the server's day decides
      CalendarSelectionResult r = info.setDateFieldSelection(
         new String[] { "d2024-8-9", "d2024-8-15" }, "last7days", null);
      assertEquals("last7days", r.token());
      assertArrayEquals(new String[] { "d2024-8-10", "d2024-8-16" }, info.getDates());
      assertEquals("last7days", info.getQuickRangeToken());

      // a token that is not on is a literal pick of the dates sent
      info.setQuickRangeBuiltInsValue(new ArrayList<>(List.of("today")));
      r = info.setDateFieldSelection(new String[] { "d2024-8-9", "d2024-8-15" }, "last7days", null);
      assertNull(r.token());
      assertNull(info.getQuickRangeToken());
      assertArrayEquals(new String[] { "d2024-8-9", "d2024-8-15" }, info.getDates());
   }

   // G17: MV range granularity

   @Test
   void g17DateFieldWithoutSelectionUsesDayGranularity() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly field = dateField(vs, "Field", RANGE);
      assertEquals(RangeInfo.DAY, RangeInfo.getRangeInfo(field).getRangeType());

      // also when the year view setting would give months
      info(field).setYearViewValue(true);
      assertEquals(RangeInfo.DAY, RangeInfo.getRangeInfo(field).getRangeType());

      // the Classic calendar keeps its rule: weeks with no day selection, months in year view
      CalendarVSAssembly classic = new CalendarVSAssembly(vs, "Classic");
      vs.addAssembly(classic);
      assertEquals(RangeInfo.WEEK, RangeInfo.getRangeInfo(classic).getRangeType());
      info(classic).setYearViewValue(true);
      assertEquals(RangeInfo.MONTH, RangeInfo.getRangeInfo(classic).getRangeType());
   }
}
