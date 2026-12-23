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
package inetsoft.report.composition.execution;

import inetsoft.report.composition.execution.DataFreshnessTracker.Fetch;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Which of the recorded fetches is the time of a chart's data.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartDataTimeTest {
   private static final long MV = 3_000L;
   private static final long OLD = 1_000_000L;
   private static final long NEW = 2_000_000L;

   @BeforeEach
   void setUp() {
      ws = new Worksheet();
      query("ops");
      wbox = new AssetQuerySandbox(ws);
      vs = new Viewsheet();
      chart = spy(new ChartVSAssembly(vs, "Chart1"));
      vs.addAssembly(chart);
      doReturn("ops").when(chart).getTableName();
      info = chart.getChartInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setFooter(FooterFixtures.updated());
   }

   @Test
   void aQueryAndAnOlderCachedResultShowWhenTheyRan() {
      fetched("ops", NEW, false);
      assertEquals(DataTime.of(NEW), read());

      // a filter whose result was read earlier
      fetched("ops", OLD, false);
      assertEquals(DataTime.of(OLD), read());
   }

   @Test
   void theOldestOfTwoSourcesCounts() {
      MirrorTableAssembly mirror = new MirrorTableAssembly(
         ws, "joined", (TableAssembly) ws.getAssembly("ops"));
      ws.addAssembly(mirror);
      doReturn("joined").when(chart).getTableName();
      wbox.recordFetch("ops", OLD, false);
      fetched("joined", NEW, false);

      assertEquals(DataTime.of(OLD), read());
   }

   @Test
   void anotherChartsDataDoesNotCount() {
      query("ops2");
      fetched("ops", OLD, false);
      wbox.recordFetch("ops2", MV, false);
      wbox.recordAssemblyFetch("Chart2", NEW, false);

      assertEquals(DataTime.of(OLD), read());
   }

   @Test
   void aViewShowsItsBuildTimeOnly() {
      // another component read the source table before the view was built
      wbox.recordFetch("ops", MV - 1, false);
      wbox.recordAssemblyFetch("Chart1", MV, true);
      assertEquals(DataTime.of(MV), read());

      // and one read it after
      wbox.recordFetch("ops", NEW, false);
      assertEquals(DataTime.of(MV), read());

      // a view and a query in one chart
      wbox.recordAssemblyFetch("Chart1", NEW, false);
      wbox.recordFetch("ops", MV, true);
      assertEquals(DataTime.of(MV), read());

      // the chart doesn't use the view any more
      fetched("ops", NEW, false);
      assertEquals(DataTime.of(NEW), read());
   }

   @Test
   void embeddedDataAndNoBindingHaveNoTime() {
      assertEquals(DataTime.NONE, read(), "nothing was fetched");
      ws.addAssembly(new EmbeddedTableAssembly(ws, "typed"));
      // from before the chart was bound to the embedded table
      fetched("ops", OLD, false);
      doReturn("typed").when(chart).getTableName();
      assertEquals(DataTime.NONE, read());

      doReturn(null).when(chart).getTableName();
      assertEquals(DataTime.NONE, read());

      // a view on embedded data is a snapshot with a time
      doReturn("typed").when(chart).getTableName();
      fetched("typed", MV, true);
      assertEquals(DataTime.of(MV), read());
   }

   @Test
   void onlyAnActiveFooterWithATimeIsTold() {
      ViewsheetSandbox box = box(vs, DataTime.of(OLD));
      ChartDataTime.record(box, "Chart1");
      assertEquals(DataTime.of(OLD), info.getDataTime());

      info.setDataTime(null);
      info.setFooter(FooterFixtures.texts("Source"));
      ChartDataTime.record(box, info);
      info.setFooter(null);
      ChartDataTime.record(box, info);
      info.setFooter(FooterFixtures.updated());
      info.setVizMark(null);
      ChartDataTime.record(box, info);
      ChartDataTime.record(null, info);
      ChartDataTime.record(box, (ChartVSAssemblyInfo) null);
      ChartDataTime.record(box, "Gone");
      assertEquals(DataTime.PENDING, info.getDataTime());
   }

   @Test
   void aChartOfAnEmbeddedDashboardReadsItsOwnSandbox() {
      Viewsheet child = spy(vs);
      when(child.isEmbedded()).thenReturn(true);
      doReturn("Child").when(child).getAbsoluteName();
      info.setViewsheet(child);
      ViewsheetSandbox parent = box(new Viewsheet(), DataTime.of(NEW));
      ViewsheetSandbox own = box(child, DataTime.of(OLD));
      when(parent.getSandbox("Child")).thenReturn(own);

      ChartDataTime.record(parent, info);
      assertEquals(DataTime.of(OLD), info.getDataTime());

      when(parent.getSandbox("Child")).thenReturn(null);
      ChartDataTime.record(parent, info);
      assertEquals(DataTime.NONE, info.getDataTime());
   }

   private static ViewsheetSandbox box(Viewsheet vs, DataTime time) {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(box.getViewsheet()).thenReturn(vs);
      when(box.getChartDataTime("Chart1")).thenReturn(time);
      return box;
   }

   @Test
   void aFailedLookupHasNoTime() {
      doThrow(new IllegalStateException("closed")).when(chart).getTableName();
      assertEquals(DataTime.NONE, read());
   }

   @Test
   void aBrushedChartShowsTheOlderOfItsTwoReads() {
      wbox.recordAssemblyFetch("Chart1", NEW, false);
      wbox.recordFetch("ops", OLD, false);
      assertEquals(new Fetch(OLD, false), DataFreshnessTracker.of(chart, wbox));
      assertNull(DataFreshnessTracker.of(chart, null));
      assertNull(DataFreshnessTracker.of(null, wbox));
   }

   private DataTime read() {
      return ChartDataTime.read(chart, wbox);
   }

   private void fetched(String table, long time, boolean mv) {
      wbox.recordFetch(table, time, mv);
      wbox.recordAssemblyFetch("Chart1", time, mv);
   }

   private void query(String name) {
      ws.addAssembly(new BoundTableAssembly(ws, name));
   }

   private Worksheet ws;
   private AssetQuerySandbox wbox;
   private Viewsheet vs;
   private ChartVSAssembly chart;
   private ChartVSAssemblyInfo info;
}
