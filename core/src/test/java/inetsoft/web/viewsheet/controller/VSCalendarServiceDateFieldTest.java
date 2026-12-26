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
package inetsoft.web.viewsheet.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.CalendarVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.CalendarQuickRange;
import inetsoft.uql.viewsheet.internal.CalendarVSAssemblyInfo;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.viewsheet.command.CalendarSelectionResultCommand;
import inetsoft.web.viewsheet.event.calendar.CalendarSelectionEvent;
import inetsoft.web.viewsheet.event.calendar.ImmutableCalendarSelectionEvent;
import inetsoft.web.viewsheet.event.calendar.ToggleDoubleCalendarEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Bug #85437: the viewer's Date field writers in {@link VSCalendarService}: a pick, a typed value,
 * a quick range and Clear (G8, G9, G13), the clamp message data (C13, C14) and a mode change that
 * never changes the size (G4).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSCalendarServiceDateFieldTest {
   @BeforeEach
   void setUp() throws Exception {
      // 17 Sep 2024 in the JVM zone
      CalendarQuickRange.setClockForTesting(Clock.fixed(
         LocalDate.of(2024, 9, 17).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant(),
         ZoneId.systemDefault()));
      viewsheet = new Viewsheet();
      calendar = new CalendarVSAssembly(viewsheet, "Calendar1");
      viewsheet.addAssembly(calendar);
      info().setDateControlValue("field");
      info().setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info().setSelectedDateFormat("MMM d, yyyy");
      info().setPixelSize(new Dimension(300, 26));

      rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(rvs.getID()).thenReturn("rt");
      ViewsheetService viewsheetService = mock(ViewsheetService.class);
      when(viewsheetService.getViewsheet(eq("rt"), any())).thenReturn(rvs);
      lifecycle = mock(CoreLifecycleService.class);
      propertyService = mock(VSObjectPropertyService.class);
      // the real service stores the edited info on the assembly
      doAnswer(invocation -> {
         calendar.setVSAssemblyInfo(invocation.getArgument(1));
         return null;
      }).when(propertyService).editObjectProperty(
         any(), any(), any(), any(), any(), any(), any(CommandDispatcher.class));
      service = new VSCalendarService(lifecycle, propertyService, viewsheetService);
      dispatcher = mock(CommandDispatcher.class);
   }

   @AfterEach
   void tearDown() {
      CalendarQuickRange.setClockForTesting(null);
   }

   private CalendarVSAssemblyInfo info() {
      return (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
   }

   private void apply(String quickRange, String... dates) throws Exception {
      // the Date field has no month position and sends none
      ImmutableCalendarSelectionEvent.Builder builder = ImmutableCalendarSelectionEvent.builder()
         .dates(dates);

      if(quickRange != null) {
         builder.quickRange(quickRange);
      }

      CalendarSelectionEvent event = builder.build();
      service.applyCalendar("rt", "Calendar1", event, null, dispatcher, "");
   }

   private CalendarSelectionResultCommand resultCommand() {
      ArgumentCaptor<CalendarSelectionResultCommand> captor =
         ArgumentCaptor.forClass(CalendarSelectionResultCommand.class);
      verify(dispatcher).sendCommand(eq("Calendar1"), captor.capture());
      return captor.getValue();
   }

   @Test
   void g9QuickRangePickStoresTokenAndServerResolvedDates() throws Exception {
      // the client's own dates are ignored: the server's today decides (D2)
      apply("last7days", "d2000-0-1", "d2000-0-2");

      assertEquals("last7days", info().getQuickRangeToken());
      assertArrayEquals(new String[] { "d2024-8-10", "d2024-8-16" }, info().getDates());
      verify(dispatcher, never())
         .sendCommand(anyString(), any(CalendarSelectionResultCommand.class));
   }

   @Test
   void g9HandPickClearsTheToken() throws Exception {
      apply("last7days", "d2024-8-10", "d2024-8-16");
      apply(null, "d2024-8-3", "d2024-8-9");

      assertNull(info().getQuickRangeToken());
      assertArrayEquals(new String[] { "d2024-8-3", "d2024-8-9" }, info().getDates());
   }

   @Test
   void g8ClearGivesNoDatesAndNoToken() throws Exception {
      apply("last7days");
      service.clearCalendar("rt", "Calendar1", null, dispatcher, "");

      assertNull(info().getQuickRangeToken());
      assertEquals(0, info().getDates().length);
   }

   @Test
   void c13EndBeforeStartIsSwappedAndTheMessageSaysSo() throws Exception {
      apply(null, "d2024-8-9", "d2024-8-3");

      assertArrayEquals(new String[] { "d2024-8-3", "d2024-8-9" }, info().getDates());
      CalendarSelectionResultCommand command = resultCommand();
      assertTrue(command.isSwapped());
      assertEquals("Calendar1", command.getAssemblyName());
      assertEquals("The end was before the start, so the dates were swapped.",
                   command.getMessage());
   }

   @Test
   void c14EndBeyondMaxIsClampedAndTheMessageNamesTheLastAllowedDate() throws Exception {
      info().setMinValue("2024-09-05");
      info().setMaxValue("2024-09-25");
      apply(null, "d2024-8-10", "d2024-9-8");

      // 8 Oct 2024 is d2024-9-8, limited to 25 Sep 2024
      assertArrayEquals(new String[] { "d2024-8-10", "d2024-8-25" }, info().getDates());
      CalendarSelectionResultCommand command = resultCommand();
      assertEquals("2024-09-25", command.getEndLimitedTo());
      assertNull(command.getBeginLimitedTo());
      assertEquals("End date limited to Sep 25, 2024, the last allowed date.",
                   command.getMessage());
   }

   @Test
   void c14BeginBeforeMinIsClampedAndTheMessageNamesTheFirstAllowedDate() throws Exception {
      info().setMinValue("2024-09-05");
      info().setMaxValue("2024-09-25");
      apply(null, "d2024-8-1", "d2024-8-10");

      assertArrayEquals(new String[] { "d2024-8-5", "d2024-8-10" }, info().getDates());
      CalendarSelectionResultCommand command = resultCommand();
      assertEquals("2024-09-05", command.getBeginLimitedTo());
      assertEquals("Start date limited to Sep 5, 2024, the first allowed date.",
                   command.getMessage());
   }

   @Test
   void c14BothEndsMovedShowsTheEndMessage() throws Exception {
      info().setMinValue("2024-09-05");
      info().setMaxValue("2024-09-25");
      apply(null, "d2024-8-1", "d2024-9-1");

      assertEquals("End date limited to Sep 25, 2024, the last allowed date.",
                   resultCommand().getMessage());
   }

   @Test
   void c17SingleDateKeepsOneDay() throws Exception {
      info().setViewModeValue(CalendarVSAssemblyInfo.SINGLE_CALENDAR_MODE);
      apply(null, "d2024-8-3", "d2024-8-9");

      assertArrayEquals(new String[] { "d2024-8-3" }, info().getDates());
   }

   @Test
   void classicCalendarStillStoresTheDatesLiterally() throws Exception {
      info().setDateControlValue("classic");
      apply("last7days", "w2024-8-2");

      assertArrayEquals(new String[] { "w2024-8-2" }, info().getDates());
      assertNull(info().getQuickRangeToken());
      verify(dispatcher, never())
         .sendCommand(anyString(), any(CalendarSelectionResultCommand.class));
   }

   @Test
   void g4ModeChangeNeverChangesTheSizeOfADateField() throws Exception {
      Dimension before = new Dimension(info().getPixelSize());
      ToggleDoubleCalendarEvent event = mock(ToggleDoubleCalendarEvent.class);

      when(event.doubleCalendar()).thenReturn(false);
      service.toggleDoubleCalendar("rt", "Calendar1", event, null, null, dispatcher);
      assertEquals(CalendarVSAssemblyInfo.SINGLE_CALENDAR_MODE, info().getViewModeValue());
      assertEquals(before, info().getPixelSize());

      when(event.doubleCalendar()).thenReturn(true);
      service.toggleDoubleCalendar("rt", "Calendar1", event, null, null, dispatcher);
      assertEquals(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE, info().getViewModeValue());
      assertEquals(before, info().getPixelSize());
   }

   @Test
   void g4ModeChangeClearsDatesAndToken() throws Exception {
      apply("last7days");
      ToggleDoubleCalendarEvent event = mock(ToggleDoubleCalendarEvent.class);
      when(event.doubleCalendar()).thenReturn(false);
      service.toggleDoubleCalendar("rt", "Calendar1", event, null, null, dispatcher);

      assertNull(info().getQuickRangeToken());
      assertEquals(0, info().getDates().length);
   }

   private Viewsheet viewsheet;
   private CalendarVSAssembly calendar;
   private RuntimeViewsheet rvs;
   private CoreLifecycleService lifecycle;
   private VSObjectPropertyService propertyService;
   private VSCalendarService service;
   private CommandDispatcher dispatcher;
}
