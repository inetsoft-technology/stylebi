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
package inetsoft.report.composition.execution;

import inetsoft.mv.MVManager;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.test.*;
import inetsoft.uql.ConditionList;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.util.Tool;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.CalendarQuickRange;
import inetsoft.uql.viewsheet.internal.CalendarVSAssemblyInfo;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Method;
import java.sql.Date;
import java.time.*;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Bug #85489: the component script of a Date field runs after the selections are applied, so a
 * fiscal year start set by it changed the dates the calendar shows but not the table condition.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PluginsTestConfiguration.class,
                                  CalendarDateFieldScriptFilterTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class CalendarDateFieldScriptFilterTest {
   @Configuration
   static class TestConfig extends CalendarVSAQueryDateFieldRangeTest.TestConfig {
      // read when the selections are turned into table conditions
      @Bean
      public DataSourceRegistry dataSourceRegistry() {
         return mock(DataSourceRegistry.class);
      }
   }

   private Viewsheet vs;
   private ViewsheetSandbox box;
   private CalendarVSAssembly calendar;
   private TimeZone savedZone;

   @BeforeEach
   void setUp() throws Exception {
      savedZone = TimeZone.getDefault();
      TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
      CalendarQuickRange.setClockForTesting(
         Clock.fixed(Instant.parse("2024-09-17T12:00:00Z"), ZoneOffset.UTC));

      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly table = new EmbeddedTableAssembly(ws, "D");
      table.setEmbeddedData(new XEmbeddedTable(
         new String[] { XSchema.DATE, XSchema.STRING },
         new Object[][] {
            { "d", "region" },
            { Date.valueOf(LocalDate.of(2023, 1, 1)), "East" },
            { Date.valueOf(LocalDate.of(2024, 2, 1)), "West" },
            { Date.valueOf(LocalDate.of(2024, 12, 31)), "East" }
         }));
      ws.addAssembly(table);

      vs = new Viewsheet();
      Method setBase = Viewsheet.class.getDeclaredMethod("setBaseWorksheet", Worksheet.class);
      setBase.setAccessible(true);
      setBase.invoke(vs, ws);

      calendar = new CalendarVSAssembly(vs, "Calendar1");
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setTableName("D");
      ColumnRef date = new ColumnRef(new AttributeRef(null, "d"));
      date.setDataType(XSchema.DATE);
      info.setDataRef(date);
      info.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.setDateControlValue("field");
      info.setQuickRangeBuiltInsValue(CalendarQuickRange.BUILT_INS);
      info.setQuickRangeToken(CalendarQuickRange.THIS_FISCAL_YEAR);
      vs.addAssembly(calendar);
      vs.getViewsheetInfo().setScriptEnabled(true);
   }

   @AfterEach
   void tearDown() {
      CalendarQuickRange.setClockForTesting(null);
      TimeZone.setDefault(savedZone);

      if(box != null) {
         box.dispose();
      }
   }

   @Test
   void fiscalStartSetByTheComponentScriptFiltersTheTable() throws Exception {
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setScript("fiscalYearStartMonth = 4;");
      info.setScriptEnabled(true);

      open();

      assertArrayEquals(new String[] { "d2024-3-1", "d2024-8-17" }, calendar.getDates(),
                        "the dates the calendar shows");
      TableAssembly table = (TableAssembly) box.getWorksheet().getAssembly("D");
      ConditionList conditions = table.getPreRuntimeConditionList().getConditionList();
      String text = conditions.toString();
      assertTrue(text.contains("2024-04-01"), "table condition: " + text);
      assertFalse(text.contains("2024-01-01"), "table condition: " + text);
   }

   /**
    * The script derives the dates from data that a selection list also filters. It must read
    * the filtered data when the table condition is built, as it does when the box is shown.
    */
   @Test
   void datesDerivedFromFilteredDataFilterTheTableAndShowInTheBox() throws Exception {
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setTableName("D");
      binding.setColumnValue("d");
      binding.setColumnType(XSchema.DATE);
      binding.setAggregateValue("Max");
      text.setScalarBindingInfo(binding);
      vs.addAssembly(text);

      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, "Region");
      list.setTableName("D");
      ColumnRef region = new ColumnRef(new AttributeRef(null, "region"));
      region.setDataType(XSchema.STRING);
      list.setDataRef(region);
      SelectionValue west = new SelectionValue("West", "West");
      west.setSelected(true);
      SelectionList state = new SelectionList();
      state.setSelectionValues(new SelectionValue[] { west });
      list.setStateSelectionList(state);
      vs.addAssembly(list);

      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setQuickRangeToken(null);
      info.setScript("selectedObjects = [Text1.value, Text1.value];");
      info.setScriptEnabled(true);

      open();
      assertDatesAndCondition("open");

      // Refresh
      box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);
      assertDatesAndCondition("refresh");
   }

   /**
    * Bug #85595: the script sets the range, so it wins over a viewer's pick, and the table
    * must be filtered by the range the box shows.
    */
   @Test
   void aPickOnAScriptedQuickRangeFiltersByTheScriptsRange() throws Exception {
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setScript("quickRange = 'lastMonth';");
      info.setScriptEnabled(true);
      open();

      pick(CalendarQuickRange.THIS_MONTH);

      assertArrayEquals(new String[] { "d2024-7-1", "d2024-7-31" }, calendar.getDates());
      assertCondition("2024-08-01", "2024-09-17");
   }

   @Test
   void aPickWithoutAScriptStays() throws Exception {
      open();

      pick(CalendarQuickRange.THIS_MONTH);

      assertArrayEquals(new String[] { "d2024-8-1", "d2024-8-17" }, calendar.getDates());
      assertCondition("2024-09-01", "2024-08-01");
   }

   // as VSCalendarService applies a quick range the viewer picks
   private void pick(String quickRange) throws Exception {
      CalendarVSAssemblyInfo picked =
         (CalendarVSAssemblyInfo) Tool.clone(calendar.getVSAssemblyInfo());
      picked.setDateFieldSelection(null, quickRange, CalendarQuickRange.current());
      int hint = calendar.setVSAssemblyInfo(picked);
      box.processChange(calendar.getAbsoluteName(), hint, new ChangedAssemblyList());
   }

   private void assertCondition(String expected, String absent) {
      TableAssembly table = (TableAssembly) box.getWorksheet().getAssembly("D");
      String text = table.getPreRuntimeConditionList().getConditionList().toString();
      assertTrue(text.contains(expected), "table condition: " + text);
      assertFalse(text.contains(absent), "table condition: " + text);
   }

   private void assertDatesAndCondition(String step) {
      // months are zero based: the latest West date, not the latest of the whole table
      assertArrayEquals(new String[] { "d2024-1-1", "d2024-1-1" }, calendar.getDates(), step);
      TableAssembly table = (TableAssembly) box.getWorksheet().getAssembly("D");
      String text = table.getPreRuntimeConditionList().getConditionList().toString();
      assertTrue(text.contains("2024-02-01"), step + " table condition: " + text);
      assertFalse(text.contains("2024-12-31"), step + " table condition: " + text);
   }

   private void open() throws Exception {
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.VIEWSHEET, "test/Bug85489", null);
      vs.setEntry(entry);
      box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
      box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);
   }
}
