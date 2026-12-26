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
package inetsoft.web.composer.vs.dialog;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.CalendarVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.CalendarQuickRange;
import inetsoft.uql.viewsheet.internal.CalendarQuickRangeEntry;
import inetsoft.uql.viewsheet.internal.CalendarVSAssemblyInfo;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.model.vs.CalendarAdvancedPaneModel;
import inetsoft.web.composer.model.vs.CalendarPropertyDialogModel;
import inetsoft.web.composer.model.vs.DynamicValueModel;
import inetsoft.web.composer.model.vs.SizePositionPaneModel;
import inetsoft.web.composer.model.vs.VSAssemblyScriptPaneModel;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.controller.VSTrapService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.VSDialogService;
import inetsoft.web.viewsheet.service.VSOutputService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.awt.Point;
import java.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85437: the property dialog stores and loads the Date field settings: control kind, mode,
 * the quick ranges that are on and the Default quick range (A1, D3, G4), and a Mode change or a
 * Control switch never changes the size.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class CalendarPropertyDialogDateFieldTest {
   @BeforeEach
   void setUp() throws Exception {
      CalendarQuickRange.setClockForTesting(Clock.fixed(
         LocalDate.of(2024, 9, 17).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant(),
         ZoneId.systemDefault()));
      viewsheet = new Viewsheet();
      calendar = new CalendarVSAssembly(viewsheet, "Calendar1");
      viewsheet.addAssembly(calendar);
      info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setPixelOffset(new Point(10, 20));
      info.setPixelSize(new Dimension(300, 306));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      ViewsheetService engine = mock(ViewsheetService.class);
      when(engine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      VSDialogService dialogService = mock(VSDialogService.class);
      doCallRealMethod().when(dialogService)
         .setAssemblySize(any(), any(SizePositionPaneModel.class));
      doCallRealMethod().when(dialogService).setAssemblySize(any(), anyInt(), anyInt());
      doCallRealMethod().when(dialogService)
         .setAssemblyPosition(any(), any(SizePositionPaneModel.class));
      lenient().when(dialogService.getAssemblySize(any(), any()))
         .thenAnswer(inv -> ((CalendarVSAssemblyInfo) inv.getArgument(0)).getPixelSize());
      lenient().when(dialogService.getAssemblyPosition(any(), any()))
         .thenAnswer(inv -> ((CalendarVSAssemblyInfo) inv.getArgument(0)).getPixelOffset());
      propertyService = mock(VSObjectPropertyService.class);
      service = new CalendarPropertyDialogService(
         propertyService, mock(VSOutputService.class), dialogService, engine,
         mock(VSTrapService.class), mock(VSAssemblyInfoHandler.class),
         mock(QueryManagerService.class));
   }

   @AfterEach
   void tearDown() {
      CalendarQuickRange.setClockForTesting(null);
   }

   /**
    * The model the dialog sends back after the author changed what the callbacks set.
    */
   private CalendarPropertyDialogModel model() {
      CalendarPropertyDialogModel model = new CalendarPropertyDialogModel();
      model.setVsAssemblyScriptPaneModel(
         VSAssemblyScriptPaneModel.builder().scriptEnabled(false).expression("").build());
      model.getCalendarGeneralPaneModel().getGeneralPropPaneModel()
         .getBasicGeneralPaneModel().setName("Calendar1");
      SizePositionPaneModel size = model.getCalendarGeneralPaneModel().getSizePositionPaneModel();
      size.setPositions(info.getPixelOffset(), info.getPixelSize());
      size.setTitleHeight(info.getTitleHeightValue());
      CalendarAdvancedPaneModel advanced = model.getCalendarAdvancedPaneModel();
      advanced.setShowType(info.getShowTypeValue());
      advanced.setViewMode(info.getViewModeValue());
      advanced.setMin(new DynamicValueModel(""));
      advanced.setMax(new DynamicValueModel(""));
      return model;
   }

   private CalendarVSAssemblyInfo save(CalendarPropertyDialogModel model) throws Exception {
      service.setCalendarPropertyModel("rt", "Calendar1", model, "", null,
                                       mock(CommandDispatcher.class));
      ArgumentCaptor<CalendarVSAssemblyInfo> captor =
         ArgumentCaptor.forClass(CalendarVSAssemblyInfo.class);
      verify(propertyService).editObjectProperty(
         any(RuntimeViewsheet.class), captor.capture(), anyString(), anyString(), anyString(),
         nullable(Principal.class), any(CommandDispatcher.class), eq(true),
         nullable(Integer.class));
      clearInvocations(propertyService);
      CalendarVSAssemblyInfo saved = captor.getValue();
      // the property service stores the saved info on the assembly
      calendar.setVSAssemblyInfo(saved);
      info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      return saved;
   }

   private static List<String> all() {
      return new ArrayList<>(CalendarQuickRange.BUILT_INS);
   }

   @Test
   void a1ControlModeAndQuickRangesRoundTrip() throws Exception {
      CalendarPropertyDialogModel model = model();
      model.getCalendarAdvancedPaneModel().setDateControl("field");
      model.getCalendarAdvancedPaneModel().setViewMode(
         CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      model.getCalendarAdvancedPaneModel().setQuickRangeBuiltIns(
         List.of("today", "last7days", "thisYear"));
      model.getCalendarAdvancedPaneModel().setDefaultQuickRange("last7days");
      CalendarVSAssemblyInfo saved = save(model);

      assertTrue(saved.isDateField());
      assertEquals(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE, saved.getViewModeValue());
      assertEquals(List.of("today", "last7days", "thisYear"), saved.getQuickRangeBuiltIns());
      // the Default quick range is the token plus the dates it resolves to
      assertEquals("last7days", saved.getQuickRangeToken());
      assertArrayEquals(new String[] { "d2024-8-10", "d2024-8-16" }, saved.getDates());

      CalendarAdvancedPaneModel loaded =
         service.getCalendarPropertyModel("rt", "Calendar1", null)
            .getCalendarAdvancedPaneModel();
      assertEquals("field", loaded.getDateControl());
      assertEquals(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE, loaded.getViewMode());
      assertEquals(List.of("today", "last7days", "thisYear"), loaded.getQuickRangeBuiltIns());
      assertEquals("last7days", loaded.getDefaultQuickRange());
   }

   // Bug #85489 D16, J6, K: the dialog stores the fiscal start and the designer entries
   @Test
   void d16FiscalStartAndEntriesAreSavedAndLoaded() throws Exception {
      CalendarPropertyDialogModel model = model();
      CalendarAdvancedPaneModel pane = model.getCalendarAdvancedPaneModel();
      pane.setDateControl("field");
      pane.setViewMode(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      pane.setFiscalYearStartMonth(4);
      pane.setFiscalYearStartDay(15);
      pane.setQuickRangeEntries(List.of(Map.of(
         "label", "Last 90 days",
         "from", Map.of("anchor", "today", "offset", -90, "unit", "day"),
         "to", Map.of("anchor", "today", "offset", -1, "unit", "day"))));
      pane.setDefaultQuickRange("Last 90 days");
      CalendarVSAssemblyInfo saved = save(model);

      assertEquals(4, saved.getFiscalYearStartMonth());
      assertEquals(15, saved.getFiscalYearStartDay());
      assertEquals("Last 90 days", saved.getQuickRangeToken());
      assertEquals("Last 90 days", saved.getQuickRangeEntries().get(0).label());

      CalendarAdvancedPaneModel loaded =
         service.getCalendarPropertyModel("rt", "Calendar1", null)
            .getCalendarAdvancedPaneModel();
      assertEquals(4, loaded.getFiscalYearStartMonth());
      assertEquals(15, loaded.getFiscalYearStartDay());
      assertEquals("Last 90 days", loaded.getQuickRangeEntries().get(0).get("label"));
      assertEquals("Last 90 days", loaded.getDefaultQuickRange());
   }

   @Test
   void a2AllEightBuiltInsAreStoredAsAbsentSoNothingNewIsWritten() throws Exception {
      CalendarPropertyDialogModel model = model();
      model.getCalendarAdvancedPaneModel().setDateControl("classic");
      model.getCalendarAdvancedPaneModel()
         .setQuickRangeBuiltIns(new ArrayList<>(CalendarQuickRange.LEGACY_BUILT_INS));
      CalendarVSAssemblyInfo saved = save(model);

      assertNull(saved.getQuickRangeBuiltInsValue());
      assertFalse(saved.isDateField());
      assertNull(saved.getQuickRangeToken());
   }

   @Test
   void submitOnChangeSurvivesADateRangeFieldAndIsOffForAClassicDoubleCalendar()
      throws Exception
   {
      CalendarPropertyDialogModel model = model();
      model.getCalendarAdvancedPaneModel().setDateControl("field");
      model.getCalendarAdvancedPaneModel().setViewMode(
         CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      model.getCalendarAdvancedPaneModel().setSubmitOnChange(true);
      save(model);

      assertTrue(service.getCalendarPropertyModel("rt", "Calendar1", null)
                    .getCalendarAdvancedPaneModel().isSubmitOnChange());

      model = model();
      model.getCalendarAdvancedPaneModel().setDateControl("classic");
      model.getCalendarAdvancedPaneModel().setSubmitOnChange(true);
      assertFalse(save(model).getSubmitOnChangeValue());
   }

   @Test
   void d3EmptyListMeansQuickRangesOffAndIsStored() throws Exception {
      CalendarPropertyDialogModel model = model();
      model.getCalendarAdvancedPaneModel().setDateControl("field");
      model.getCalendarAdvancedPaneModel().setViewMode(
         CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      model.getCalendarAdvancedPaneModel().setQuickRangeBuiltIns(List.of());
      CalendarVSAssemblyInfo saved = save(model);

      assertEquals(List.of(), saved.getQuickRangeBuiltInsValue());
      assertFalse(saved.isQuickRangesOn());
   }

   @Test
   void defaultQuickRangeNoneOrSwitchedOffClearsTokenAndDates() throws Exception {
      info.setDateControlValue("field");
      info.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.setQuickRange("today", null);
      assertEquals("today", info.getQuickRangeToken());

      // none
      CalendarPropertyDialogModel model = model();
      model.getCalendarAdvancedPaneModel().setDateControl("field");
      model.getCalendarAdvancedPaneModel().setQuickRangeBuiltIns(all());
      model.getCalendarAdvancedPaneModel().setDefaultQuickRange(null);
      CalendarVSAssemblyInfo saved = save(model);
      assertNull(saved.getQuickRangeToken());
      assertEquals(0, saved.getDates().length);

      // a default whose built-in is switched off
      model = model();
      model.getCalendarAdvancedPaneModel().setDateControl("field");
      model.getCalendarAdvancedPaneModel().setQuickRangeBuiltIns(List.of("yesterday"));
      model.getCalendarAdvancedPaneModel().setDefaultQuickRange("today");
      saved = save(model);
      assertNull(saved.getQuickRangeToken());
      assertEquals(0, saved.getDates().length);
   }

   @Test
   void g4ModeChangeNeverChangesTheSizeAndClearsDatesAndToken() throws Exception {
      info.setDateControlValue("field");
      info.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.setPixelSize(new Dimension(300, 26));
      info.setQuickRange("today", null);

      // the client resends the width doubled or halved as the Classic dialog does: ignored
      CalendarPropertyDialogModel model = model();
      model.getCalendarAdvancedPaneModel().setDateControl("field");
      model.getCalendarAdvancedPaneModel().setViewMode(
         CalendarVSAssemblyInfo.SINGLE_CALENDAR_MODE);
      model.getCalendarGeneralPaneModel().getSizePositionPaneModel().setWidth(150);
      model.getCalendarGeneralPaneModel().getSizePositionPaneModel().setHeight(40);
      CalendarVSAssemblyInfo saved = save(model);

      assertEquals(CalendarVSAssemblyInfo.SINGLE_CALENDAR_MODE, saved.getViewModeValue());
      assertEquals(new Dimension(300, 26), saved.getPixelSize());
      assertNull(saved.getQuickRangeToken());
      assertEquals(0, saved.getDates().length);

      // and back to Date range: the width is the same as single mode
      model = model();
      model.getCalendarAdvancedPaneModel().setDateControl("field");
      model.getCalendarAdvancedPaneModel().setViewMode(
         CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      model.getCalendarGeneralPaneModel().getSizePositionPaneModel().setWidth(600);
      saved = save(model);
      assertEquals(new Dimension(300, 26), saved.getPixelSize());
   }

   @Test
   void a1ControlSwitchKeepsTheSizeAndTheStoredShowAs() throws Exception {
      info.setShowTypeValue(CalendarVSAssemblyInfo.DROPDOWN_SHOW_TYPE);
      info.setPixelSize(new Dimension(280, 40));

      CalendarPropertyDialogModel model = model();
      model.getCalendarAdvancedPaneModel().setDateControl("field");
      model.getCalendarGeneralPaneModel().getSizePositionPaneModel().setWidth(500);
      model.getCalendarGeneralPaneModel().getSizePositionPaneModel().setHeight(500);
      CalendarVSAssemblyInfo saved = save(model);

      assertTrue(saved.isDateField());
      assertEquals(new Dimension(280, 40), saved.getPixelSize());
      assertEquals(CalendarVSAssemblyInfo.DROPDOWN_SHOW_TYPE, saved.getShowTypeValue());

      // and back to the Classic calendar: still the same size and Show as
      model = model();
      model.getCalendarAdvancedPaneModel().setDateControl("classic");
      saved = save(model);
      assertFalse(saved.isDateField());
      assertEquals(new Dimension(280, 40), saved.getPixelSize());
      assertEquals(CalendarVSAssemblyInfo.DROPDOWN_SHOW_TYPE, saved.getShowTypeValue());
   }

   /**
    * A1d: a Date field of Date range mode and Show as Calendar (what the Composer creates) keeps its
    * 300 x 26 box when the author switches Control to Classic calendar, also on a second Apply of
    * the same dialog and with the 9-row height the Classic dialog would suggest.
    */
   @Test
   void a1dControlSwitchToClassicKeepsTheCreatedBox() throws Exception {
      info.setDateControlValue("field");
      info.setShowTypeValue(CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE);
      info.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.setPixelSize(new Dimension(300, 26));

      CalendarPropertyDialogModel model = model();
      model.getCalendarAdvancedPaneModel().setDateControl("classic");
      CalendarVSAssemblyInfo saved = save(model);

      assertFalse(saved.isDateField());
      assertEquals(new Dimension(300, 26), saved.getPixelSize());
      assertEquals(new Dimension(300, 26), calendar.getPixelSize());

      // Apply keeps the dialog open: the second save is a plain Classic save of the same size
      model = model();
      model.getCalendarAdvancedPaneModel().setDateControl("classic");
      saved = save(model);
      assertEquals(new Dimension(300, 26), saved.getPixelSize());
      assertEquals(new Dimension(300, 26), calendar.getPixelSize());
   }

   @Test
   void g4HeightTypedInTheDialogIsRaisedToTheClosedFieldHeight() throws Exception {
      info.setDateControlValue("field");
      info.setPixelSize(new Dimension(300, 30));

      CalendarPropertyDialogModel model = model();
      model.getCalendarAdvancedPaneModel().setDateControl("field");
      model.getCalendarGeneralPaneModel().getSizePositionPaneModel().setHeight(10);
      CalendarVSAssemblyInfo saved = save(model);

      // compact: 26
      assertEquals(new Dimension(300, 26), saved.getPixelSize());
   }

   // Bug #85489 K3c: 17 Sep 2024 is a Tuesday, so start of week + 3 days is after today
   private static final Map<String, Object> LATE_WEEK = Map.of(
      "label", "Late week",
      "from", Map.of("anchor", "startOfWeek", "offset", 3, "unit", "day"),
      "to", Map.of("anchor", "today", "offset", 0, "unit", "day"));

   private CalendarPropertyDialogModel lateWeekModel() {
      CalendarPropertyDialogModel model = model();
      CalendarAdvancedPaneModel pane = model.getCalendarAdvancedPaneModel();
      pane.setDateControl("field");
      pane.setViewMode(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      pane.setQuickRangeEntries(List.of(LATE_WEEK));
      pane.setDefaultQuickRange("Late week");
      return model;
   }

   @Test
   void k3cADefaultThatIsReversedTodaySurvivesAnUnrelatedSave() throws Exception {
      info.setDateControlValue("field");
      info.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.setQuickRangeEntriesValue(
         List.of(CalendarQuickRangeEntry.fromMap(LATE_WEEK)));
      // stored on a day it was valid: the dates of that day
      info.setDates(new String[] { "d2024-8-12", "d2024-8-13" }, true);
      info.setQuickRangeToken("Late week");

      CalendarVSAssemblyInfo saved = save(lateWeekModel());

      assertEquals("Late week", saved.getQuickRangeToken());
      assertArrayEquals(new String[] { "d2024-8-12", "d2024-8-13" }, saved.getDates());
   }

   @Test
   void k3cAReversedEntryPickedAsDefaultIsStoredWithoutDates() throws Exception {
      info.setDateControlValue("field");
      info.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.setQuickRange("today", null);

      CalendarVSAssemblyInfo saved = save(lateWeekModel());

      assertEquals("Late week", saved.getQuickRangeToken());
      assertEquals(0, saved.getDates().length);
      assertNull(saved.getActiveQuickRange());
   }

   @Test
   void g4SmallerStoredHeightIsNotChangedByAnUnrelatedSave() throws Exception {
      info.setDateControlValue("field");
      info.setPixelSize(new Dimension(300, 18));

      CalendarPropertyDialogModel model = model();
      model.getCalendarAdvancedPaneModel().setDateControl("field");
      CalendarVSAssemblyInfo saved = save(model);

      assertEquals(new Dimension(300, 18), saved.getPixelSize());
   }

   @Test
   void olderClientWithoutAKindLeavesTheDateFieldSettingsAlone() throws Exception {
      info.setDateControlValue("field");
      info.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.setQuickRangeBuiltInsValue(List.of("today"));
      info.setQuickRange("today", null);

      CalendarVSAssemblyInfo saved = save(model());

      assertTrue(saved.isDateField());
      assertEquals(List.of("today"), saved.getQuickRangeBuiltInsValue());
      assertEquals("today", saved.getQuickRangeToken());
   }

   private Viewsheet viewsheet;
   private CalendarVSAssembly calendar;
   private CalendarVSAssemblyInfo info;
   private VSObjectPropertyService propertyService;
   private CalendarPropertyDialogService service;
}
