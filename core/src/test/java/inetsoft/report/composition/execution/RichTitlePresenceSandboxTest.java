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

import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.CancelledException;
import inetsoft.util.ChangeCancelledException;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.Mockito;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

/**
 * How the sandbox reads a chart's data for the series presence of its rich title.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class RichTitlePresenceSandboxTest {
   @Test
   @Timeout(60)
   void aDataFetchDoesNotReenter() throws Exception {
      TextRun run = seriesChart(PRESENT);
      box().resetDataMap(CHART);
      assertNull(run.getSeriesPresent(), "premise: presence is not yet known");
      ViewsheetSandbox spy = Mockito.spy(box());

      Object data = spy.getData(CHART);

      assertTrue(data instanceof DataSet, "the chart's data");
      assertNull(run.getSeriesPresent(), "the fetch does not update the title's presence");
      Mockito.verify(spy, Mockito.never()).getData(CHART, false, DataMap.NORMAL);

      spy.updateAssembly(CHART);

      assertEquals(Boolean.TRUE, run.getSeriesPresent(),
                   "premise: an update outside the fetch updates it");
      Mockito.verify(spy).getData(CHART, false, DataMap.NORMAL);
   }

   @Test
   void onlyAChartThatReadsPresenceMarksItsFetch() throws Exception {
      seriesChart(PRESENT);
      List<Boolean> series = fetchMarks();
      assertTrue(series.contains(true), "premise: the fetch of a series title is marked: " +
         series);

      info().setRichTitle(null);
      List<Boolean> plain = fetchMarks();
      assertFalse(plain.isEmpty(), "premise: the fetch updates the chart");
      assertFalse(plain.contains(true), "a plain chart's fetch is not marked: " + plain);
   }

   // whether the chart's fetch was marked when it updated the chart
   private List<Boolean> fetchMarks() throws Exception {
      box().resetDataMap(CHART);
      ViewsheetSandbox spy = Mockito.spy(box());
      Field field = ViewsheetSandbox.class.getDeclaredField("fetchingData");
      field.setAccessible(true);
      ThreadLocal<?> fetching = (ThreadLocal<?>) field.get(null);
      List<Boolean> marks = new ArrayList<>();
      doAnswer(inv -> {
         VSAssembly assembly = inv.getArgument(0);

         if(CHART.equals(assembly.getName())) {
            Object names = fetching.get();
            marks.add(names instanceof Set<?> set && set.contains(assembly.getAbsoluteName()));
         }

         return inv.callRealMethod();
      }).when(spy).updateAssembly(any(VSAssembly.class));

      assertTrue(spy.getData(CHART) instanceof DataSet, "premise: the chart's data");
      return marks;
   }

   @Test
   void anUpdateReadsOnlyCachedData() throws Exception {
      TextRun run = seriesChart(ABSENT);
      box().resetDataMap(CHART);
      run.setSeriesPresent(true);

      box().updateAssembly(CHART);

      assertNull(box().getData(CHART, false, DataMap.NORMAL), "the update ran no query");
      assertEquals(Boolean.TRUE, run.getSeriesPresent(), "a miss keeps the previous presence");

      assertNotNull(box().getData(CHART), "premise: the chart's data");
      box().updateAssembly(CHART);

      assertEquals(Boolean.FALSE, run.getSeriesPresent(), "cached data is read");
   }

   @Test
   void aCancelledReadIsRethrown() throws Exception {
      TextRun run = seriesChart(PRESENT);
      RichTitle rt = info().getRichTitle();
      ViewsheetSandbox spy = Mockito.spy(box());

      doThrow(new ChangeCancelledException(new CancelledException("newer")))
         .when(spy).getData(anyString());
      assertThrows(ChangeCancelledException.class,
                   () -> spy.updateRichTitlePresence(chart(), rt));

      doThrow(new CancelledException("user")).when(spy).getData(anyString());
      assertThrows(CancelledException.class, () -> spy.updateRichTitlePresence(chart(), rt));

      box().updateRichTitlePresence(chart(), rt);
      assertEquals(Boolean.TRUE, run.getSeriesPresent(), "the next update is not blocked");
   }

   @Test
   void aFailedOrNullReadShowsAndAnEmptyDataSetHides() throws Exception {
      TextRun run = seriesChart(PRESENT);
      RichTitle rt = info().getRichTitle();
      ViewsheetSandbox spy = Mockito.spy(box());

      run.setSeriesPresent(false);
      doThrow(new IllegalStateException("boom")).when(spy).getData(anyString());
      spy.updateRichTitlePresence(chart(), rt);
      assertNull(run.getSeriesPresent(), "a failed read");
      assertFalse(run.isHidden());

      run.setSeriesPresent(false);
      doReturn(null).when(spy).getData(anyString());
      spy.updateRichTitlePresence(chart(), rt);
      assertNull(run.getSeriesPresent(), "no data");
      assertFalse(run.isHidden());

      doReturn(new DefaultDataSet(new Object[][] { { "Region", "Total" } }))
         .when(spy).getData(anyString());
      spy.updateRichTitlePresence(chart(), rt);
      assertEquals(Boolean.FALSE, run.getSeriesPresent(), "an empty data set");
      assertTrue(run.isHidden());
   }

   // marks the chart's rich title active with one run bound to a Region value that hides
   private TextRun seriesChart(String value) {
      ChartVSAssemblyInfo info = info();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisibleValue(true);
      info.setTitleVisible(true);
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      TextRun run = new TextRun("r1", "East");
      run.setForeground(RunColor.series(SeriesKey.value("Region", value)));
      run.setHideWhenEmpty(true);
      cell.getRuns().add(run);
      title.getCells().add(cell);
      info.setRichTitle(title);
      assertTrue(info.isRichTitleActive(), "premise: the rich title is active");
      return run;
   }

   private ViewsheetSandbox box() {
      return composer.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
   }

   private ChartVSAssembly chart() {
      return (ChartVSAssembly) composer.getRuntimeViewsheet().getViewsheet().getAssembly(CHART);
   }

   private ChartVSAssemblyInfo info() {
      return (ChartVSAssemblyInfo) chart().getVSAssemblyInfo();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(ASSET_ID);
      event.setViewer(false);
      return event;
   }

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
   private static final String PRESENT = "USA East";
   private static final String ABSENT = "NoSuchValue";
}
