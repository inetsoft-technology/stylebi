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
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.graph.SeriesNames;
import inetsoft.report.composition.graph.calc.RunningTotalCalc;
import inetsoft.test.*;
import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.*;
import inetsoft.util.script.ScriptException;
import inetsoft.util.stall.LockStallException;
import inetsoft.util.swap.SwapFileReadException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.*;
import java.util.stream.Stream;

import static inetsoft.report.composition.execution.PeriodChartFixture.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Which rows count towards the compared periods, and what reading them leaves unchanged.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
               DcInMemoryViewsheetFixture.Config.class,
               ChartPeriodFilterTest.Config.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartPeriodFilterTest {
   @Configuration
   static class Config {
      @Bean
      DataSourceRegistry dataSourceRegistry() {
         return mock(DataSourceRegistry.class);
      }
   }

   @BeforeEach
   void setUp() {
      fixture.setUp();
   }

   @AfterEach
   void tearDown() {
      fixture.tearDown();
   }

   @Test
   void aConditionOfTheChartFilters() throws Exception {
      open();
      fixture.chart().setPreConditionList(regionIs("East"));
      check(EAST);
   }

   @Test
   void aSelectionFilters() throws Exception {
      open();
      SelectionListVSAssembly list = new SelectionListVSAssembly(fixture.sheet().vs(), "Regions");
      SelectionListVSAssemblyInfo info = (SelectionListVSAssemblyInfo) list.getInfo();
      info.setTableName(DcInMemoryViewsheetFixture.TABLE);
      info.setDataRef(column("Region"));
      fixture.sheet().vs().addAssembly(list);
      box.lockWrite();

      try {
         box.reset(null, fixture.sheet().vs().getAssemblies(), new ChangedAssemblyList(), true,
                   true, null);
         SelectionList state = (SelectionList) list.getSelectionList().clone();

         for(SelectionValue value : state.getSelectionValues()) {
            value.setSelected("West".equals(value.getValue()));
         }

         state.setSelectionValues(
            SelectionVSUtil.shrinkSelectionValues(
               list, state.getSelectionValues()));
         box.processChange(list.getAbsoluteName(), list.setStateSelectionList(state),
                           new ChangedAssemblyList(true));
      }
      finally {
         box.unlockWrite();
      }

      check(WEST);
   }

   @Test
   void anotherChartsBrushFilters() throws Exception {
      open();
      ChartVSAssembly other = fixture.addChart("Chart2", null, XConstants.MONTH_DATE_GROUP, SUM);
      other.getVSChartInfo().addXField(dimension("Region"));
      other.setBrushSelection(region("East"));
      box.resetDataMap(CHART);
      check(EAST);
   }

   @Test
   void aZoomFilters() throws Exception {
      open();
      fixture.chart().getVSChartInfo().addXField(dimension("Region"));
      fixture.chart().setZoomSelection(region("East"));
      box.resetDataMap(CHART);
      check(EAST);
   }

   @Test
   void anExtraFieldDoesNotSplitThePeriod() throws Exception {
      open();
      fixture.chart().getVSChartInfo().addXField(dimension("Region"));
      check(ALL);
      assertEquals(ALL[0], text(points(), SUM));
   }

   @Test
   void aRankingDoesNotFilter() throws Exception {
      open();
      VSChartDimensionRef region = dimension("Region");
      region.setRankingOptionValue(XCondition.TOP_N + "");
      region.setRankingNValue("1");
      region.setRankingColValue(SUM);
      fixture.chart().getVSChartInfo().addXField(region);
      check(ALL);
      assertNull(points(), "the points leave a region out");
   }

   @Test
   void aRangeSliderOnTheChartHidesPointsOnly() throws Exception {
      open();
      fixture.sheet().vs().addAssembly(new PointSlider(fixture.sheet().vs()));
      check(ALL);
      assertNull(points());
   }

   @Test
   void aRowLimitGivesNoValue() throws Exception {
      open();
      TableAssembly table = (TableAssembly) fixture.sheet().vs().getBaseWorksheet()
         .getAssembly(DcInMemoryViewsheetFixture.TABLE);
      table.setMaxRows(40);
      box.resetDataMap(CHART);
      check("missing / missing", "missing / missing", "missing / missing");
      assertNull(points());
   }

   @Test
   void aChartOnAnotherAssembly() throws Exception {
      open();
      TableVSAssembly table = new TableVSAssembly(fixture.sheet().vs(), "Table1");
      table.setSourceInfo((SourceInfo) fixture.sheet().source().clone());
      ColumnSelection columns = new ColumnSelection();

      for(String name : new String[] { "When", "Region", "Customer", "Amount" }) {
         ColumnRef ref = column(name);
         ref.setDataType("When".equals(name) ? XSchema.TIME_INSTANT :
                         "Amount".equals(name) ? XSchema.INTEGER : XSchema.STRING);
         columns.addAttribute(ref);
      }

      table.setColumnSelection(columns);
      fixture.sheet().vs().addAssembly(table);
      fixture.chart().setSourceInfo(new SourceInfo(SourceInfo.VS_ASSEMBLY, null, "Table1"));
      box.resetDataMap(CHART);
      check(ALL);
      assertEquals(ALL[0], text(points(), SUM));
   }

   @Test
   void theChartsDataAndTheWorksheetAreNotChanged() throws Exception {
      open();
      box.getVGraphPair(CHART);
      String before = dump(box.getData(CHART));
      Object data = box.getData(CHART);
      Map<String, Assembly> tables = tables();
      DateComparisonInfo dc = fixture.chart().getChartInfo().getDateComparisonInfo().clone();
      assertSame(data, box.getData(CHART), "premise: the data is kept");
      box.getVGraphPair(CHART);
      assertSame(data, box.getData(CHART), "premise: the data is kept by the plot");
      VSChartInfo info = (VSChartInfo) fixture.chart().getVSChartInfo().clone();
      assertTrue(Tool.equalsContent(info, fixture.chart().getVSChartInfo()), "premise: a copy");
      box.getDateComparisonPeriods(CHART);
      assertSame(data, box.getData(CHART), "after the periods");
      tables.forEach((name, table) -> assertSame(table, tables().get(name), name));
      assertTrue(Tool.equalsContent(info, fixture.chart().getVSChartInfo()));
      assertEquals(dc, fixture.chart().getChartInfo().getDateComparisonInfo());
      box.getVGraphPair(CHART);
      assertSame(data, box.getData(CHART), "after the plot");
      check(ALL);
      box.resetDataMap(CHART);
      check(ALL);
      assertEquals(before, dump(box.getData(CHART)), "queried after the periods");
   }

   @Test
   void valuesAreKeptUntilTheDataOrTheDatesChange() throws Exception {
      open();
      box.getVGraphPair(CHART);
      DateComparisonPeriodValues values = box.getDateComparisonPeriods(CHART);
      assertSame(values, box.getDateComparisonPeriods(CHART));

      fixture.chart().getChartInfo().setDateComparisonInfo(
         standard("Q-all-gM", "2021-08-17", true, true, DateComparisonInfo.CHANGE, 1));
      assertEquals("4 / 1", text(box.getDateComparisonPeriods(CHART), DISTINCT));

      values = box.getDateComparisonPeriods(CHART);
      box.resetDataMap(CHART);
      assertNotSame(values, box.getDateComparisonPeriods(CHART));
   }

   @Test
   void nothingIsComparedWithoutADateComparison() throws Exception {
      open();
      box.getVGraphPair(CHART);
      assertNotNull(box.getDateComparisonPeriods(CHART));
      fixture.chart().getChartInfo().setDateComparisonInfo(null);
      assertNull(box.getDateComparisonPeriods(CHART));
      assertNull(box.getDateComparisonPeriods("NoSuchChart"));
   }

   @Test
   void changeAndPercent() throws Exception {
      DateComparisonPeriodValues values = periods("2020-10-31");
      assertEquals(40, values.getChange(SUM));
      assertEquals(-1, values.getPercentChange(SUM), "signed by the earlier value");
      assertEquals(40, values.getChange(null), "the first measure");
      assertNull(values.getChange("Sum(NoSuch)"));

      values = periods("2020-11-30");
      assertEquals(95, values.getChange(SUM));
      assertNull(values.getPercentChange(SUM), "from zero");

      values = periods("2021-06-30");
      assertNull(values.getChange(SUM), "no rows in May");
      assertNull(values.getPercentChange(SUM));
   }

   // a materialized view is looked up as for the chart
   @Test
   void theSameMaterializedViewIsAskedFor() throws Exception {
      open();
      box.getVGraphPair(CHART);
      Set<String> chart = lookups();
      assertFalse(chart.isEmpty(), "premise");
      clearInvocations(mvManager);
      assertNotNull(box.getDateComparisonPeriods(CHART));
      assertFalse(lookups().isEmpty());
      assertTrue(chart.containsAll(lookups()), chart + " / " + lookups());
   }

   private Set<String> lookups() {
      Set<String> lookups = new TreeSet<>();
      mockingDetails(mvManager).getInvocations().stream()
         .filter(call -> call.getMethod().getName().equals("findRuntimeMV"))
         .forEach(call -> lookups.add(call.getArgument(2) + "/" + call.getArgument(3) + "/" +
                                         call.getArgument(4)));
      return lookups;
   }

   @Test
   void aLockThatCannotBeTakenLeavesNothingOnTheThread() throws Exception {
      open();
      box.getVGraphPair(CHART);
      ChartVSAssembly chart = fixture.chart();
      List<Exception> failures = List.of(new RuntimeException("earlier"));
      ViewsheetSandbox failing = spy(box);
      doThrow(new LockRestoreException("lost")).when(failing).lockRead();

      try {
         WorksheetService.ASSET_EXCEPTIONS.set(failures);
         assertThrows(LockRestoreException.class, () -> failing.queryPeriods(CHART, chart));
         assertSame(failures, WorksheetService.ASSET_EXCEPTIONS.get());
      }
      finally {
         WorksheetService.ASSET_EXCEPTIONS.remove();
      }

      assertNotNull(box.queryPeriods(CHART, chart));
   }

   @Test
   void aFailedQueryIsNotRunAgainUntilTheDataIsReset() throws Exception {
      open();
      box.getVGraphPair(CHART);
      VSAQuery failing = failing(new RuntimeException("boom"));

      try(MockedStatic<VSAQuery> ignore = periodQuery(failing)) {
         for(int i = 0; i < 3; i++) {
            assertEquals("none", change());
         }

         verify(failing, times(1)).getData();
         box.resetDataMap(CHART);
         assertEquals("none", change());
         verify(failing, times(2)).getData();
      }

      box.resetDataMap(CHART);
      check(ALL);
   }

   @Test
   void aQueryWithoutDataIsNotRunAgainUntilTheDataIsReset() throws Exception {
      open();
      box.getVGraphPair(CHART);
      VSAQuery empty = mock(VSAQuery.class);

      try(MockedStatic<VSAQuery> ignore = periodQuery(empty)) {
         // a read for metadata says nothing about the data
         box.getVariableTable().put("calc_metadata", "true");
         assertEquals("none", change());
         box.getVariableTable().remove("calc_metadata");

         for(int i = 0; i < 3; i++) {
            assertEquals("none", change());
         }

         verify(empty, times(2)).getData();
      }

      box.resetDataMap(CHART);
      check(ALL);
   }

   @Test
   @SuppressWarnings("unchecked")
   void aFailureOfDataResetMeanwhileIsNotKept() throws Exception {
      open();
      box.getVGraphPair(CHART);
      VSAQuery failing = mock(VSAQuery.class);
      when(failing.getData()).thenAnswer(call -> {
         // as reset() does
         Field resets = ViewsheetSandbox.class.getDeclaredField("tmap");
         resets.setAccessible(true);
         ((Map<String, Long>) resets.get(box)).put(CHART, System.currentTimeMillis() + 1000);
         throw new RuntimeException("boom");
      });

      try(MockedStatic<VSAQuery> ignore = periodQuery(failing)) {
         assertEquals("none", change());
      }

      check(ALL);
   }

   @Test
   void aFailureOfOtherDatesIsNotUsed() throws Exception {
      open();
      box.getVGraphPair(CHART);

      try(MockedStatic<VSAQuery> ignore = periodQuery(failing(new RuntimeException("boom")))) {
         assertEquals("none", change());
      }

      fixture.chart().getChartInfo().setDateComparisonInfo(
         standard("Q-all-gM", "2021-06-30", false, true, DateComparisonInfo.CHANGE, 1));
      assertNotEquals("none", change());
   }

   static Stream<RuntimeException> passedThrough() {
      ScriptException stop = new ScriptException("stopped");
      stop.setStopped(true);
      return Stream.of(
         new TableLoadException("fetch failed", new RuntimeException()),
         new LockStallException("site", "thread", 1000, null),
         new SwapFileReadException(new File("lost.swap"), new IOException()),
         new LockRestoreException("lost"), new CancelledException(), stop,
         new ConfirmException("confirm"));
   }

   @ParameterizedTest
   @MethodSource("passedThrough")
   void aStopAndUnavailableDataPassThroughAndAreNotKept(RuntimeException ex) throws Exception {
      open();
      box.getVGraphPair(CHART);

      try(MockedStatic<VSAQuery> ignore = periodQuery(failing(ex))) {
         for(int i = 0; i < 2; i++) {
            assertSame(ex, assertThrows(RuntimeException.class,
                                        () -> box.getDateComparisonPeriods(CHART)));
         }
      }

      check(ALL);
   }

   @Test
   void unavailableDataIsFoundInTheCause() throws Exception {
      open();
      box.getVGraphPair(CHART);
      TableLoadException load = new TableLoadException("fetch failed", new RuntimeException());

      try(MockedStatic<VSAQuery> ignore =
             periodQuery(failing(new RuntimeException(new RuntimeException(load)))))
      {
         assertSame(load, assertThrows(TableLoadException.class,
                                       () -> box.getDateComparisonPeriods(CHART)));
      }
   }

   // a cancelled statement can end in any error
   @Test
   void aFailureAfterACancelIsNotKept() throws Exception {
      open();
      box.getVGraphPair(CHART);
      VSAQuery cancelled = mock(VSAQuery.class);
      when(cancelled.getData()).thenAnswer(call -> {
         box.getQueryManager(CHART).cancel();
         throw new RuntimeException("statement closed");
      });

      try(MockedStatic<VSAQuery> ignore = periodQuery(cancelled)) {
         assertEquals("none", change());
      }

      check(ALL);
   }

   private static VSAQuery failing(RuntimeException ex) throws Exception {
      VSAQuery query = mock(VSAQuery.class);
      when(query.getData()).thenThrow(ex);
      return query;
   }

   // what a badge gets
   private String change() {
      DateComparisonPeriodValues values = box.getDateComparisonPeriods(CHART);
      Double change = values == null ? null : values.getChange(SUM);
      return change == null ? "none" : text(change);
   }

   @Test
   void aCancelledQueryIsNotRemembered() throws Exception {
      open();
      box.getVGraphPair(CHART);
      VSAQuery cancelled = mock(VSAQuery.class);
      when(cancelled.isDataCancelled(any())).thenReturn(true);

      try(MockedStatic<VSAQuery> ignore = periodQuery(cancelled)) {
         assertNull(box.getDateComparisonPeriods(CHART));
      }

      check(ALL);
   }

   // the dialog names a measure with its calculation when the chart has no plain one
   @Test
   void aCalculatedMeasureIsFoundByBothNames() throws Exception {
      open();
      VSChartAggregateRef sum = (VSChartAggregateRef) fixture.chart().getVSChartInfo().getYField(0);
      sum.setCalculator(new RunningTotalCalc());
      String name = SeriesNames.keyName(sum);
      assertNotEquals(SUM, name, "premise");
      check(ALL);
      assertEquals(ALL[0], text(box.getDateComparisonPeriods(CHART), name));
   }

   private static MockedStatic<VSAQuery> periodQuery(VSAQuery query) {
      MockedStatic<VSAQuery> queries = mockStatic(VSAQuery.class, CALLS_REAL_METHODS);
      queries.when(() -> VSAQuery.createVSAQuery(any(), any(), eq(DataMap.PERIOD)))
         .thenReturn(query);
      return queries;
   }

   private DateComparisonPeriodValues periods(String end) throws Exception {
      box = fixture.open(standard("M-all-gD", end, false, true, DateComparisonInfo.CHANGE, 1),
                         XConstants.MONTH_DATE_GROUP, SUM, AVERAGE);
      box.getVGraphPair(CHART);
      return box.getDateComparisonPeriods(CHART);
   }

   private void open() throws Exception {
      box = fixture.open(
         standard("Q-all-gM", "2021-08-17", false, true, DateComparisonInfo.CHANGE, 1),
         XConstants.MONTH_DATE_GROUP, SUM, AVERAGE, DISTINCT);
   }

   private void check(String... expected) throws Exception {
      box.getVGraphPair(CHART);
      DateComparisonPeriodValues values = box.getDateComparisonPeriods(CHART);
      assertEquals(List.of(expected),
                   List.of(text(values, SUM), text(values, AVERAGE), text(values, DISTINCT)));
   }

   // the points of the chart with the Sum only
   private DateComparisonPeriodValues points() throws Exception {
      VSChartInfo info = fixture.chart().getVSChartInfo();
      info.removeYField(2);
      info.removeYField(1);
      box.resetDataMap(CHART);
      box.clearGraph(CHART);
      box.getVGraphPair(CHART);
      return box.addPeriodPoints(CHART, fixture.chart(),
                                 DateComparisonPeriodValues.Request.create(
                                    fixture.chart(), fixture.sheet().vs(), new Date()));
   }

   private Map<String, Assembly> tables() {
      Map<String, Assembly> tables = new TreeMap<>();

      for(Assembly assembly : box.getAssetQuerySandbox().getWorksheet().getAssemblies()) {
         tables.put(assembly.getName(), assembly);
      }

      return tables;
   }

   private static String dump(Object data) {
      inetsoft.graph.data.DataSet set = (inetsoft.graph.data.DataSet) data;
      StringBuilder text = new StringBuilder();

      for(int c = 0; c < set.getColCount(); c++) {
         text.append(set.getHeader(c)).append(':');

         for(int r = 0; r < set.getRowCount(); r++) {
            text.append(set.getData(c, r)).append(',');
         }
      }

      return text.toString();
   }

   private static ColumnRef column(String name) {
      return new ColumnRef(new AttributeRef(null, name));
   }

   private static ConditionList regionIs(String region) {
      Condition cond = new Condition();
      cond.setOperation(XCondition.EQUAL_TO);
      cond.setType(XSchema.STRING);
      cond.addValue(region);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(column("Region"), cond, 0));
      return list;
   }

   private static VSSelection region(String region) {
      VSPoint point = new VSPoint();
      point.addValue(new VSFieldValue("Region", region));
      VSSelection selection = new VSSelection();
      selection.addPoint(point);
      return selection;
   }

   // a range slider on the measure of the chart
   public static class PointSlider extends TimeSliderVSAssembly {
      public PointSlider() {
      }

      PointSlider(Viewsheet vs) {
         super(vs, "Slider");
         setSourceType(SourceInfo.VS_ASSEMBLY);
         setTableName(CHART);
      }

      @Override
      public ConditionList getConditionList() {
         Condition cond = new Condition();
         cond.setOperation(XCondition.GREATER_THAN);
         cond.setType(XSchema.DOUBLE);
         cond.addValue(400D);
         ConditionList list = new ConditionList();
         list.append(new ConditionItem(column(SUM), cond, 0));
         return list;
      }
   }

   private static final String[] ALL = { "1010 / 500", "84.1667 / 166.6667", "4 / 4" };
   private static final String[] EAST = { "610 / 380", "87.1429 / 190", "3 / 3" };
   private static final String[] WEST = { "400 / 120", "80 / 120", "3 / 1" };

   @Autowired
   private MVManager mvManager;
   private final PeriodChartFixture fixture = new PeriodChartFixture();
   private ViewsheetSandbox box;
}
