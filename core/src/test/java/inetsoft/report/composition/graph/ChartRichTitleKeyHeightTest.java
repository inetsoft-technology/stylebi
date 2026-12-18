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
package inetsoft.report.composition.graph;

import inetsoft.graph.EGraph;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.LinearScale;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSChartChromeDefaults;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * The chart records its key's entries once per plot build, and the title's height never
 * depends on them.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartRichTitleKeyHeightTest {
   @Test
   void titleHeightIsEqualBeforeAndAfterTheRecord() {
      ChartVSAssemblyInfo info = chart(keyTitle());
      int[] widths = { 120, 300, 600, 2000 };
      int height = info.getTitleHeight();
      int[] heights = new int[widths.length];

      for(int i = 0; i < widths.length; i++) {
         heights[i] = info.getTitleHeight(widths[i]);
      }

      assertSame(KeyEntries.NONE, info.getKeyEntries(), "premise: before the first record");

      for(int count : new int[] { 2, 30 }) {
         info.setKeyEntries(ChartKeyTable.of(graph(count), 12));

         assertEquals(height, info.getTitleHeight(), count + " entries");

         for(int i = 0; i < widths.length; i++) {
            assertEquals(heights[i], info.getTitleHeight(widths[i]),
                         count + " entries at " + widths[i]);
         }

         // the resolved title draws the recorded entries
         ResolvedRun key = keyRun(info.resolveRichTitle(2000));
         assertEquals(count, key.getEntries().size() +
                      (key.getMore() == null ? 0 : more(key.getMore())), count + " entries");
         assertEquals("V1", key.getEntries().get(0).getLabel());
      }
   }

   @Test
   void titleHeightIsEqualBeforeAndAfterTheRecordWithACentredKey() {
      assertTitleHeightIgnoresTheRecord(centredKeyTitle());
   }

   @Test
   void titleHeightIsEqualBeforeAndAfterTheRecordWithAKeyCentredOverTwoRows() {
      assertTitleHeightIgnoresTheRecord(keyBesideTwoRowsTitle());
   }

   private static void assertTitleHeightIgnoresTheRecord(RichTitle title) {
      ChartVSAssemblyInfo info = chart(title);
      int[] widths = { 120, 300, 600, 2000 };
      int height = info.getTitleHeight();
      int[] heights = new int[widths.length];

      for(int i = 0; i < widths.length; i++) {
         heights[i] = info.getTitleHeight(widths[i]);
      }

      assertSame(KeyEntries.NONE, info.getKeyEntries(), "premise: before the first record");

      for(int count : new int[] { 2, 30 }) {
         info.setKeyEntries(ChartKeyTable.of(graph(count), 12));

         assertEquals(height, info.getTitleHeight(), count + " entries");

         for(int i = 0; i < widths.length; i++) {
            assertEquals(heights[i], info.getTitleHeight(widths[i]),
                         count + " entries at " + widths[i]);
         }

         ResolvedRun key = keyRun(info.resolveRichTitle(2000));
         assertEquals(count, key.getEntries().size() +
                      (key.getMore() == null ? 0 : more(key.getMore())), count + " entries");
         assertEquals("V1", key.getEntries().get(0).getLabel());
      }
   }

   // a title over the key, centred in a row of its own
   private static RichTitle centredKeyTitle() {
      RichTitle title = oneCell(new TextRun("t", "Sales by region"));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell key = new TitleCell(1, 0);
      key.getRuns().add(new KeyRun("k"));
      key.setAlign(TitleColumn.Align.CENTER);
      title.getCells().add(key);
      assertTrue(title.hasKey(), "premise: a key");
      return title;
   }

   // a title over a subtitle, the key in an end column centred over both
   private static RichTitle keyBesideTwoRowsTitle() {
      RichTitle title = oneCell(new TextRun("t", "Sales by region"));
      title.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.END));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell subtitle = new TitleCell(1, 0);
      subtitle.getRuns().add(new TextRun("s", "Last 12 months"));
      title.getCells().add(subtitle);
      TitleCell key = new TitleCell(0, 1);
      key.setRowSpan(2);
      key.setVAlign(TitleCell.VAlign.CENTER);
      key.getRuns().add(new KeyRun("k"));
      title.getCells().add(key);
      assertTrue(title.hasKey(), "premise: a key");
      return title;
   }

   @Test
   void twoLineTitleHeightIsEqualBeforeAndAfterTheRecord() {
      ChartVSAssemblyInfo two = chart(legendRowTitle(2));
      ChartVSAssemblyInfo one = chart(legendRowTitle(1));
      two.setMaxSize(new Dimension(900, 500));
      one.setMaxSize(new Dimension(900, 500));
      int[] widths = { 120, 300, 600, 2000 };
      int height = two.getTitleHeight();
      int maxHeight = two.getMaxModeTitleHeight();
      int[] heights = new int[widths.length];

      for(int i = 0; i < widths.length; i++) {
         heights[i] = two.getTitleHeight(widths[i]);
      }

      assertSame(KeyEntries.NONE, two.getKeyEntries(), "premise: before the first record");
      two.setKeyEntries(ChartKeyTable.of(graph(2), 12));
      int line = keyRun(two.resolveRichTitle(2000)).getHeight() / 2;
      assertTrue(line > 0, "premise: a key line");

      // before the record, then after each
      for(int count : new int[] { 0, 2, 30 }) {
         if(count > 0) {
            two.setKeyEntries(ChartKeyTable.of(graph(count), 12));
         }
         else {
            two.setKeyEntries(KeyEntries.NONE);
         }

         assertEquals(height, two.getTitleHeight(), count + " entries");
         assertEquals(maxHeight, two.getMaxModeTitleHeight(), count + " entries, max mode");
         assertEquals(one.getTitleHeight() + line, two.getTitleHeight(), count + " entries");
         assertEquals(one.getMaxModeTitleHeight() + line, two.getMaxModeTitleHeight(),
                      count + " entries, max mode");

         for(int i = 0; i < widths.length; i++) {
            assertEquals(heights[i], two.getTitleHeight(widths[i]),
                         count + " entries at " + widths[i]);
            assertEquals(one.getTitleHeight(widths[i]) + line, two.getTitleHeight(widths[i]),
                         count + " entries at " + widths[i]);
         }
      }
   }

   @Test
   void anExportLaysOutTheSameTwoLines() {
      ChartVSAssemblyInfo info = chart(legendRowTitle(2));
      info.setKeyEntries(ChartKeyTable.of(graph(4), 12));

      ResolvedRun screen = keyRun(info.resolveRichTitle(300, false, false));
      ResolvedRun export = keyRun(info.resolveRichTitle(300, false, true));

      assertEquals(2, screen.getKeyLines());
      assertEquals(screen.getKeyLines(), export.getKeyLines());
      assertEquals(screen.getX(), export.getX());
      assertEquals(screen.getTop(), export.getTop());
      assertEquals(screen.getMore(), export.getMore());
      assertEquals(screen.getMoreX(), export.getMoreX());
      assertEquals(screen.getMoreTop(), export.getMoreTop());
      assertEquals(screen.getEntries().size(), export.getEntries().size());

      for(int i = 0; i < screen.getEntries().size(); i++) {
         ResolvedKeyEntry a = screen.getEntries().get(i);
         ResolvedKeyEntry b = export.getEntries().get(i);
         assertEquals(a.getLabel(), b.getLabel());
         assertEquals(a.getSwatchX(), b.getSwatchX());
         assertEquals(a.getTextX(), b.getTextX());
         assertEquals(a.getTop(), b.getTop());
      }
   }

   @Test
   void recordSkipsTitlesWithoutKeyOrSeries() {
      for(RichTitle title : List.of(plainTitle(), seriesTitle())) {
         ChartVSAssemblyInfo info = chart(title);
         EGraph graph = spy(graph(3));
         VGraphPair pair = mock(VGraphPair.class);
         when(pair.getEGraph()).thenReturn(graph);

         ChartSeriesTable.record(pair, info);

         assertSame(KeyEntries.NONE, info.getKeyEntries());
         verify(graph, never()).getKeyFrames();
      }
   }

   @Test
   void recordOncePerGraph() {
      ChartVSAssemblyInfo info = chart(keyTitle());
      EGraph graph = spy(graph(3));
      VGraphPair pair = mock(VGraphPair.class);
      when(pair.getEGraph()).thenReturn(graph);

      ChartSeriesTable.record(pair, info);
      KeyEntries first = info.getKeyEntries();
      ChartSeriesTable.record(pair, info);

      ChartKeyTable table = assertInstanceOf(ChartKeyTable.class, first);
      assertSame(first, info.getKeyEntries());
      assertTrue(table.isFrom(graph));
      assertEquals(List.of("V1", "V2", "V3"),
                   table.entries().stream().map(KeyEntry::label).toList());
      assertEquals(VSChartChromeDefaults.legendItemGap(VizContext.of(info)), table.entryGap());
      verify(graph, times(1)).getKeyFrames();

      // a new plot build records again
      VGraphPair next = mock(VGraphPair.class);
      EGraph rebuilt = graph(3);
      when(next.getEGraph()).thenReturn(rebuilt);

      ChartSeriesTable.record(next, info);

      assertNotSame(first, info.getKeyEntries());
      assertTrue(((ChartKeyTable) info.getKeyEntries()).isFrom(rebuilt));
   }

   @Test
   void noDataClearsTheKeyEntries() {
      ChartVSAssemblyInfo info = chart(keyTitle());
      VGraphPair pair = mock(VGraphPair.class);
      when(pair.getEGraph()).thenReturn(graph(3));
      ChartSeriesTable.record(pair, info);
      KeyEntries table = info.getKeyEntries();
      assertInstanceOf(ChartKeyTable.class, table, "premise: a recorded table");

      // a cancelled pair changes nothing
      VGraphPair cancelled = mock(VGraphPair.class);
      when(cancelled.isCancelled()).thenReturn(true);
      ChartSeriesTable.record(cancelled, info);
      assertSame(table, info.getKeyEntries());

      ChartSeriesTable.record(mock(VGraphPair.class), info);

      assertSame(KeyEntries.NONE, info.getKeyEntries());
   }

   @Test
   void anEmptyChartRecordsAnEmptyTable() {
      ChartVSAssemblyInfo info = chart(keyTitle());
      VGraphPair pair = mock(VGraphPair.class);
      when(pair.getEGraph()).thenReturn(new EGraph());

      ChartSeriesTable.record(pair, info);

      ChartKeyTable table = assertInstanceOf(ChartKeyTable.class, info.getKeyEntries());
      assertEquals(List.of(), table.entries());
      assertEquals(0, table.total());
   }

   @Test
   void aFailureClearsTheKeyEntries() {
      ChartVSAssemblyInfo info = chart(keyTitle());
      VGraphPair pair = mock(VGraphPair.class);
      when(pair.getEGraph()).thenReturn(graph(3));
      ChartSeriesTable.record(pair, info);
      assertInstanceOf(ChartKeyTable.class, info.getKeyEntries(), "premise: a recorded table");
      EGraph broken = spy(graph(3));
      doThrow(new IllegalStateException("a broken legend")).when(broken).getKeyFrames();
      VGraphPair next = mock(VGraphPair.class);
      when(next.getEGraph()).thenReturn(broken);

      assertDoesNotThrow(() -> ChartSeriesTable.record(next, info));

      assertSame(KeyEntries.NONE, info.getKeyEntries());
   }

   // the count a "+N more" text stands for
   private static int more(String text) {
      return Integer.parseInt(text.replaceAll("\\D", ""));
   }

   private static ResolvedRun keyRun(ResolvedRichTitle rt) {
      for(ResolvedCell cell : rt.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               if("key".equals(run.getKind())) {
                  return run;
               }
            }
         }
      }

      return fail("no key run");
   }

   private static ChartVSAssemblyInfo chart(RichTitle title) {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
      info.setPixelSize(new Dimension(600, 300));
      info.setRichTitle(title);
      assertTrue(info.isRichTitleActive(), "premise: an active rich title");
      return info;
   }

   // a text and a key on one line
   private static RichTitle keyTitle() {
      RichTitle title = oneCell(new TextRun("t", "Sales by region"));
      title.getCells().get(0).getRuns().add(new KeyRun("k"));
      assertTrue(title.hasKey(), "premise: a key");
      return title;
   }

   // a text row over a legend-only row of up to maxLines lines
   private static RichTitle legendRowTitle(int maxLines) {
      RichTitle title = oneCell(new TextRun("t", "Sales by region"));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(1, 0);
      cell.setMaxLines(maxLines);
      cell.getRuns().add(new KeyRun("k"));
      title.getCells().add(cell);
      assertTrue(title.hasKey(), "premise: a key");
      return title;
   }

   private static RichTitle plainTitle() {
      return oneCell(new TextRun("t", "Sales by region"));
   }

   private static RichTitle seriesTitle() {
      TextRun run = new TextRun("t", "Sales");
      run.setForeground(RunColor.series(SeriesKey.value("Region", "V1")));
      RichTitle title = oneCell(run);
      assertTrue(title.hasSeries() && !title.hasKey(), "premise: a series run, no key");
      return title;
   }

   private static RichTitle oneCell(TitleRun run) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(run);
      title.getCells().add(cell);
      return title;
   }

   // a bar of Sales by Region coloured by Region, with count regions V1..Vn
   private static EGraph graph(int count) {
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "Region", "Sales" });

      for(int i = 1; i <= count; i++) {
         rows.add(new Object[] { "V" + i, 10.0 * i });
      }

      DefaultDataSet data = new DefaultDataSet(rows.toArray(new Object[0][]));
      CategoricalColorFrame color = new CategoricalColorFrame("Region");
      color.init(data);
      IntervalElement bar = new IntervalElement("Region", "Sales");
      bar.setColorFrame(color);
      EGraph graph = new EGraph();
      graph.addElement(bar);
      CategoricalScale x = new CategoricalScale("Region");
      x.init(data);
      LinearScale y = new LinearScale("Sales");
      y.init(data);
      graph.setCoordinate(new RectCoord(x, y));
      return graph;
   }
}
