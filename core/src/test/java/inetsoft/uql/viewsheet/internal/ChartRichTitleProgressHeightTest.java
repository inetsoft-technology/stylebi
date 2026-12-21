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
package inetsoft.uql.viewsheet.internal;

import inetsoft.report.StyleFont;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A progress bar counts in the chart's title height like a line of text: alone on its line it
 * is one text line tall, a bar taller than its font grows the line by the bar, and a bar beside
 * taller text adds nothing. The height comes from the title alone, never from a plot.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartRichTitleProgressHeightTest {
   @Test
   void aBarOnItsOwnLineIsOneTextLineTall() {
      int none = height();

      for(ProgressRun bar : new ProgressRun[] { bar(ProgressRun.FILL, 8), bar(96, 8) }) {
         int withBar = height(bar);
         int withText = height(new TextRun("r9", "x"));

         assertTrue(withText > none, "premise: a line of text grows the title");
         assertEquals(withText, withBar, "width " + bar.getBarWidth());
      }
   }

   @Test
   void aBarTallerThanItsFontGrowsTheLineByTheBar() {
      int none = height();
      ProgressRun bar = bar(ProgressRun.FILL, ProgressRun.MAX_HEIGHT);
      bar.setFont(TINY);
      TextRun tiny = new TextRun("r9", "x");
      tiny.setFont(TINY);

      int withBar = height(bar);
      int withText = height(tiny);

      // a new row adds the gap above it and its line
      int gap = RichTitleLayout.ROW_GAP;
      assertTrue(withText - none - gap < ProgressRun.MAX_HEIGHT,
                 "premise: a line of the tiny font is shorter than the bar: " +
                 (withText - none - gap));
      assertEquals(none + gap + ProgressRun.MAX_HEIGHT, withBar);
   }

   @Test
   void aBarBesideTallerTextAddsNothing() {
      int[][] sizes = { { ProgressRun.FILL, 8 }, { 96, 8 }, { ProgressRun.FILL, 16 } };

      for(int[] size : sizes) {
         ChartVSAssemblyInfo alone = chart(new TextRun("r9", "72%"));
         ChartVSAssemblyInfo beside = chart(new TextRun("r9", "72%"), bar(size[0], size[1]));
         ResolvedRun text = runs(alone.resolveRichTitle()).get(2);
         assertTrue(text.getHeight() > size[1], "premise: the text is taller than the bar");

         assertEquals(alone.getTitleHeight(), beside.getTitleHeight(),
                      size[0] + " x " + size[1]);
         assertEquals(alone.getTitleHeight(), beside.getExportTitleHeight(),
                      "the export layout, " + size[0] + " x " + size[1]);
         assertEquals("progress", runs(beside.resolveRichTitle()).get(3).getKind(),
                      "premise: the bar is drawn");
      }

      ChartVSAssemblyInfo plain = chart();
      ChartVSAssemblyInfo onFirstLine = chart();
      onFirstLine.getRichTitle().getCells().get(0).getRuns().add(bar(ProgressRun.FILL, 8));

      assertEquals(plain.getTitleHeight(), onFirstLine.getTitleHeight(), "beside the title");
   }

   // a chart in a bare sheet has no plot; a plot's records do not reach the height
   @Test
   void theHeightNeedsNoPlot() {
      ChartVSAssemblyInfo info = chart(bar(ProgressRun.FILL, 16));
      int height = info.getTitleHeight();
      ResolvedRun bar = runs(info.resolveRichTitle(400)).get(2);

      assertSame(KeyEntries.NONE, info.getKeyEntries(), "nothing recorded");
      assertSame(SeriesColors.NONE, info.getSeriesColors(), "nothing recorded");
      assertEquals(400, bar.getWidth());
      assertEquals(Math.round(400 * 0.72), (long) bar.getFillWidth());

      info.setSeriesColors(key -> Color.RED);
      info.setKeyEntries(new KeyEntries() {
         @Override
         public List<KeyEntry> entries() {
            return List.of(new KeyEntry("East", null), new KeyEntry("West", null));
         }

         @Override
         public int total() {
            return 2;
         }

         @Override
         public int entryGap() {
            return 0;
         }
      });

      assertEquals(height, info.getTitleHeight(), "a plot's records leave the height");
      ResolvedRun after = runs(info.resolveRichTitle(400)).get(2);
      assertEquals(bar.getWidth(), after.getWidth());
      assertEquals(bar.getFillWidth(), after.getFillWidth());
      assertEquals(bar.getColor(), after.getColor());
   }

   // the chart's title height with the runs on a third row, or two rows without them
   private static int height(TitleRun... third) {
      return chart(third).getTitleHeight();
   }

   // a marked chart whose title is two lines of text, then the runs on a line of their own
   private static ChartVSAssemblyInfo chart(TitleRun... third) {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      vs.addAssembly(chart);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
      info.setTitleVisibleValue(true);
      // two lines of this font are taller than the lane's least height on any system
      info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH).getUserDefinedFormat()
         .setFont(new StyleFont("Dialog", Font.PLAIN, 18));
      info.setPixelSize(new Dimension(600, 300));
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      row(title, 0, new TextRun("r1", "Quota attainment"));
      row(title, 1, new TextRun("r2", "Q4 sales"));

      if(third.length > 0) {
         row(title, 2, third);
      }

      info.setRichTitle(title);
      assertTrue(info.isRichTitleActive(), "premise: an active rich title");
      return info;
   }

   private static void row(RichTitle title, int row, TitleRun... runs) {
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(row, 0);
      cell.getRuns().addAll(List.of(runs));
      title.getCells().add(cell);
   }

   private static ProgressRun bar(int width, int height) {
      ProgressRun bar = new ProgressRun("r8", "72", "100");
      bar.setBarWidth(width);
      bar.setBarHeight(height);
      return bar;
   }

   private static List<ResolvedRun> runs(ResolvedRichTitle rt) {
      List<ResolvedRun> runs = new ArrayList<>();

      for(ResolvedCell cell : rt.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            runs.addAll(line.getRuns());
         }
      }

      return runs;
   }

   private static final Font TINY = new Font("Dialog", Font.PLAIN, 6);
}
