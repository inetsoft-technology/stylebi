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

import inetsoft.report.StyleConstants;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The height a footer takes off the plot, the same for the viewer, an export and a print.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartFooterHeightTest {
   private static final Dimension SIZE = new Dimension(600, 400);
   private static final Dimension MAX = new Dimension(1200, 700);
   private static final DataTime TIME = DataTime.of(1_766_414_400_000L);

   enum Title { PLAIN, RICH, FOOTNOTE, WRAPPED, HIDDEN, EMPTY, SET_HEIGHT }

   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @ParameterizedTest
   @EnumSource(Title.class)
   void theBandComesOffEveryPlotOnceAndOffNothingElse(Title title) {
      ChartVSAssembly chart = chart(title);
      ChartVSAssemblyInfo info = chart.getChartInfo();
      info.setMaxSize(MAX);
      Dimension screen = VSUtil.getContentSize(chart, null);
      Dimension export = VSUtil.getContentSize(chart, null, true);
      Dimension max = VSUtil.getContentSize(chart, MAX);
      int[] titles = titles(info);

      info.setFooter(FooterFixtures.twoRows());
      int band = info.getFooterBand(600, 400, false);

      assertTrue(band > 2 * 9, "premise: two rows: " + band);
      assertEquals(band, info.resolveFooter(600, 400, false, false).getLaneHeight() + 4);
      assertEquals(less(screen, band), VSUtil.getContentSize(chart, null));
      assertEquals(less(export, band), VSUtil.getContentSize(chart, null, true));
      assertEquals(less(max, band), VSUtil.getContentSize(chart, MAX));
      assertEquals(band, info.getFooterBand(1200, 700, true));
      assertArrayEquals(titles, titles(info), "the title keeps its height");
      assertEquals(SIZE, info.getPixelSize());
   }

   @Test
   void anExportThatPassesTheBoxAndADeviceLayoutTakeTheSameBand() {
      ChartVSAssembly chart = chart(Title.PLAIN);
      ChartVSAssemblyInfo info = chart.getChartInfo();
      Dimension box = new Dimension(480, 300);
      Dimension without = VSUtil.getContentSize(chart, box, true);
      info.setLayoutSize(box);
      Dimension layout = VSUtil.getContentSize(chart, null);

      info.setFooter(FooterFixtures.twoRows());
      int band = info.getFooterBand(480, 300, false);

      assertTrue(band > 0, "premise");
      assertEquals(less(without, band), VSUtil.getContentSize(chart, box, true));
      assertEquals(less(layout, band), VSUtil.getContentSize(chart, null));
   }

   @Test
   void anEnlargedChartInAnExportIsItsOwnSize() {
      ChartVSAssembly chart = chart(Title.RICH);
      ChartVSAssemblyInfo info = chart.getChartInfo();
      Dimension export = VSUtil.getContentSize(chart, null, true);
      info.setFooter(FooterFixtures.twoRows());
      int band = info.getFooterBand(600, 400, false);
      info.setMaxSize(MAX);

      assertEquals(less(export, band), VSUtil.getContentSize(chart, null, true));
   }

   @Test
   void aChartTooSmallDropsTheWholeFooterEverywhereAtTheSameHeight() {
      for(Title title : Title.values()) {
         for(RichTitle footer : new RichTitle[] { FooterFixtures.updated(),
                                                  FooterFixtures.twoRows() })
         {
            ChartVSAssembly chart = chart(title);
            ChartVSAssemblyInfo info = chart.getChartInfo();
            info.setPadding(new Insets(7, 5, 9, 5));

            if(title == Title.WRAPPED) {
               // at the lane this padding leaves
               wrapBesideInfo(info);
            }

            int full = 0;
            int first = -1;

            for(int height = 400; height >= 40; height--) {
               info.setFooter(null);
               info.setPixelSize(new Dimension(600, height));
               Dimension screen = VSUtil.getContentSize(chart, null);
               Dimension export = VSUtil.getContentSize(chart, null, true);
               info.setFooter(footer);
               int band = info.getFooterBand(600, height, false);
               full = Math.max(full, band);
               assertTrue(band == 0 || band == full, "whole or absent at " + height);
               assertEquals(band == 0, info.resolveFooter(600, height, false, true) == null);
               assertEquals(less(screen, band), VSUtil.getContentSize(chart, null));
               assertEquals(less(export, band), VSUtil.getContentSize(chart, null, true));

               if(band == 0 && first < 0) {
                  first = height;
               }

               assertTrue(first < 0 || band == 0, "absent at every smaller height: " + height);
            }

            int titleHeight = title == Title.HIDDEN ? 0 : info.getTitleHeight(600);
            // the smallest box a quarter of which holds the band, in its padding and borders
            assertEquals(4 * full + 16 + 2 + titleHeight - 1, first, title + ": " + full);
         }
      }
   }

   // the title of an enlarged chart wraps to keep clear of the way back
   @Test
   void theEnlargedChartDecidesByItsOwnTitle() {
      ChartVSAssembly chart = chart(Title.WRAPPED);
      ChartVSAssemblyInfo info = chart.getChartInfo();
      ((TextRun) info.getRichTitle().getRun("r1")).setValue("w w w w w w w w w w w w w w w w");
      info.setMaxModeLead(400);
      boolean differs = false;

      for(int height = 100; height <= 300; height++) {
         Dimension max = new Dimension(600, height);
         info.setMaxSize(max);
         info.setFooter(null);
         Dimension before = VSUtil.getContentSize(chart, max);
         info.setFooter(FooterFixtures.twoRows());
         int band = info.getFooterBand(600, height, true);
         differs |= band != info.getFooterBand(600, height, false);

         assertEquals(less(before, band), VSUtil.getContentSize(chart, max));
      }

      assertTrue(differs, "premise: the enlarged title is taller");
   }

   @Test
   void theFootnoteGivesWayToTheFooter() {
      ChartVSAssembly chart = chart(Title.FOOTNOTE);
      ChartVSAssemblyInfo info = chart.getChartInfo();
      // tall enough that the title, a footnote of a third and the footer don't fit together
      info.setTitlePadding(new Insets(90, 0, 90, 0), inetsoft.uql.CompositeValue.Type.CSS);
      SymbolRun symbol = (SymbolRun) info.getRichTitle().getRun("r2");
      symbol.setTooltipValue("What it means and how it is measured. ".repeat(40));
      boolean gaveWay = false;

      for(int height = 100; height <= 600; height++) {
         info.setFooter(null);
         int alone = info.getFootnoteBand(600, height);
         info.setFooter(FooterFixtures.twoRows());
         int footer = info.getFooterBand(600, height, false);
         int footnote = info.getFootnoteBand(600, height);

         info.getRichTitle().setInfoFootnote(false);
         assertEquals(footer, info.getFooterBand(600, height, false), "as without a footnote");
         info.getRichTitle().setInfoFootnote(true);
         assertTrue(footnote == 0 || footnote == alone, "" + height);
         gaveWay |= footer > 0 && alone > 0 && footnote == 0;
         int plot = VSUtil.getContentSize(chart, new Dimension(600, height), true).height;
         assertTrue(footnote == 0 || plot > 0, height + ": " + plot);
      }

      assertTrue(gaveWay, "premise: a height with room for one of them");
      assertTrue(info.getFootnoteBand(600, 600) > 0, "both where there is room");
   }

   @Test
   void theTimeNeverMovesThePlot() {
      ChartVSAssembly chart = chart(Title.PLAIN);
      ChartVSAssemblyInfo info = chart.getChartInfo();

      for(RichTitle footer : new RichTitle[] { FooterFixtures.updated(),
                                               FooterFixtures.twoRows(), longTime() })
      {
         info.setFooter(footer);

         for(int width = 60; width <= 800; width += 20) {
            info.setPixelSize(new Dimension(width, 400));
            info.setDataTime(null);
            Dimension before = VSUtil.getContentSize(chart, null);
            int lane = info.resolveFooter(width, 400, false, false).getLaneHeight();

            for(DataTime time : new DataTime[] { TIME, DataTime.NONE }) {
               info.setDataTime(time);
               assertEquals(before, VSUtil.getContentSize(chart, null));
               assertEquals(lane, info.resolveFooter(width, 400, false, false).getLaneHeight());
            }
         }
      }
   }

   @Test
   void theFooterShowsTheChartsTime() {
      ChartVSAssemblyInfo info = chart(Title.PLAIN).getChartInfo();
      info.setFooter(FooterFixtures.updated());
      assertEquals("Source: Billing|Updated \u00a0", drawn(info));
      assertEquals("Source: Billing, Updated", info.getSpokenFooter());

      info.setDataTime(TIME);
      String shown = drawn(info);
      assertTrue(shown.startsWith("Source: Billing|Updated 2025-12-2"), shown);
      assertEquals(shown.replace("|", ", "), info.getSpokenFooter());

      info.setDataTime(DataTime.NONE);
      assertEquals("Source: Billing|Updated \u2014", drawn(info));
   }

   @Test
   void theFooterSitsInsideTheBordersAndPadding() {
      ChartVSAssembly chart = chart(Title.PLAIN);
      ChartVSAssemblyInfo info = chart.getChartInfo();
      info.setPadding(new Insets(4, 10, 6, 12));
      info.getFormat().getUserDefinedFormat().setBorders(new Insets(
         StyleConstants.THIN_LINE, StyleConstants.THIN_LINE, StyleConstants.THIN_LINE,
         StyleConstants.THIN_LINE));
      Dimension before = VSUtil.getContentSize(chart, null);
      info.setFooter(FooterFixtures.twoRows());

      assertEquals(600 - 11 - 13, info.resolveFooter(600, 400, false, false).getWidth());
      assertEquals(less(before, info.getFooterBand(600, 400, false)),
                   VSUtil.getContentSize(chart, null));
   }

   @Test
   void theBandIsTheSameInEveryDensity() {
      int band = -1;

      for(String density : new String[] { "compact", "comfortable", "spacious" }) {
         SreeEnv.setProperty("viewsheet.density", density);
         ChartVSAssembly chart = chart(Title.PLAIN);
         Dimension before = VSUtil.getContentSize(chart, null);
         chart.getChartInfo().setFooter(FooterFixtures.twoRows());
         int own = chart.getChartInfo().getFooterBand(600, 400, false);
         band = band < 0 ? own : band;

         assertEquals(band, own, density);
         assertEquals(less(before, band), VSUtil.getContentSize(chart, null), density);
      }
   }

   @Test
   void anUnmarkedChartDrawsAndReservesNothing() {
      ChartVSAssembly chart = chart(Title.PLAIN);
      ChartVSAssemblyInfo info = chart.getChartInfo();
      info.setVizMark(null);
      Dimension before = VSUtil.getContentSize(chart, null);
      info.setFooter(FooterFixtures.twoRows());

      assertFalse(info.isFooterActive());
      assertNull(info.resolveFooter(600, 400, false, false));
      assertNull(info.getSpokenFooter());
      assertEquals(before, VSUtil.getContentSize(chart, null));

      info.setVizMark(VizMark.MODERN_DARK);
      assertTrue(info.getFooterBand(600, 400, false) > 0, "back with the mark");
   }

   @Test
   void theInkFollowsTheLook() {
      ChartVSAssemblyInfo info = chart(Title.PLAIN).getChartInfo();
      info.setFooter(FooterFixtures.texts("Source"));

      assertEquals(Tone.MUTED.ink(false), ink(info, false));
      assertEquals(Tone.MUTED.ink(true), ink(info, true));
   }

   // mark, the author's background, its alpha, the ink's look
   @ParameterizedTest
   @CsvSource({
      "MODERN_LIGHT, #222222, 100, true", "MODERN_LIGHT, #000000, 100, true",
      "MODERN_LIGHT, #ffffff, 100, false", "MODERN_LIGHT, #ffe9a8, 100, false",
      "MODERN_DARK, #ffffff, 100, false", "MODERN_DARK, #ffe9a8, 100, false",
      "MODERN_DARK, #222222, 100, true", "MODERN_LIGHT, #222222, 60, false",
      "MODERN_DARK, #ffffff, 60, true", "MODERN_LIGHT, , 100, false", "MODERN_DARK, , 100, true"
   })
   void theInkCanBeReadOnTheAuthorsBackground(VizMark mark, String background, int alpha,
                                              boolean dark)
   {
      for(boolean css : new boolean[] { false, true }) {
         ChartVSAssemblyInfo info = chart(Title.PLAIN).getChartInfo();
         info.setVizMark(mark);
         VizModernizeUtil.reseedAfterRestore(info);
         info.setDataTime(DataTime.NONE);
         RichTitle footer = FooterFixtures.texts("Source ");
         FooterFixtures.add(footer, 0, 0, FooterFixtures.time("r2"));
         FooterFixtures.add(footer, 0, 0, new SymbolRun("r3", SymbolShape.DOT));
         TextRun own = new TextRun("r4", "own");
         own.setForeground(RunColor.fixed(Color.ORANGE));
         FooterFixtures.add(footer, 0, 1, own);
         info.setFooter(footer);
         int band = info.getFooterBand(600, 400, false);
         VSCompositeFormat format = info.getFormat();

         if(background != null && css) {
            format.setCSSFormat(new VSCSSFormat() {
               @Override
               public boolean isBackgroundValueDefined() {
                  return true;
               }

               @Override
               public String getBackgroundValue() {
                  return (Color.decode(background).getRGB() & 0xFFFFFF) + "";
               }
            });
         }
         else if(background != null) {
            format.getUserDefinedFormat().setBackgroundValue(background);
         }

         if(alpha < 100) {
            format.getUserDefinedFormat().setAlphaValue(alpha);
         }

         boolean look = mark == VizMark.MODERN_DARK;

         for(boolean enlarged : new boolean[] { false, true }) {
            List<ResolvedCell> cells =
               info.resolveFooter(600, 400, enlarged, look).getCells();
            List<ResolvedRun> runs = cells.get(0).getLines().get(0).getRuns();
            assertEquals("Source \u2014|own", FooterFixtures.drawn(
               info.resolveFooter(600, 400, enlarged, look)), "premise: a missing time");
            assertTrue(runs.stream().anyMatch(run -> run.getPath() != null), "premise: a symbol");

            for(ResolvedRun run : runs) {
               assertEquals(Tone.MUTED.ink(dark), run.getAwtColor(), "css " + css);

               if(background != null && alpha == 100) {
                  double contrast = contrast(run.getAwtColor(), Color.decode(background));
                  assertTrue(contrast >= 4.5, run.getAwtColor() + " " + contrast);
               }
            }

            assertEquals(Color.ORANGE, cells.get(1).getLines().get(0).getRuns().get(0)
               .getAwtColor(), "the author's own colour");
         }

         assertEquals(band, info.getFooterBand(600, 400, false));
      }
   }

   // as an export writes it in place of the tint
   @Test
   void anOpaqueDefaultCardIsNotTheAuthors() {
      ChartVSAssemblyInfo info = chart(Title.PLAIN).getChartInfo();
      info.setFooter(FooterFixtures.texts("Source"));
      info.getFormat().getDefaultFormat().setBackgroundValue("#ffffff");
      info.getFormat().getDefaultFormat().setAlphaValue(100);
      assertEquals(255, info.getFormat().getBackground().getAlpha(), "premise");

      assertEquals(Tone.MUTED.ink(true), ink(info, true));
      assertEquals(Tone.MUTED.ink(false), ink(info, false));
   }

   private static double contrast(Color a, Color b) {
      double x = luminance(a) + 0.05;
      double y = luminance(b) + 0.05;
      return Math.max(x, y) / Math.min(x, y);
   }

   private static double luminance(Color color) {
      double[] weights = { 0.2126, 0.7152, 0.0722 };
      float[] parts = color.getRGBColorComponents(null);
      double sum = 0;

      for(int i = 0; i < 3; i++) {
         sum += weights[i] * (parts[i] <= 0.04045 ? parts[i] / 12.92 :
            Math.pow((parts[i] + 0.055) / 1.055, 2.4));
      }

      return sum;
   }

   private static Color ink(ChartVSAssemblyInfo info, boolean dark) {
      return info.resolveFooter(600, 400, false, dark).getCells().get(0).getLines().get(0)
         .getRuns().get(0).getAwtColor();
   }

   private static String drawn(ChartVSAssemblyInfo info) {
      return FooterFixtures.drawn(info.resolveFooter(600, 400, false, false));
   }

   private static RichTitle longTime() {
      RichTitle footer = FooterFixtures.updated();
      footer.getCells().forEach(cell -> cell.setMaxLines(2));
      ((TextRun) footer.getRun("r2")).setFormat(new XFormatInfo(
         XConstants.TIMEINSTANT_FORMAT, "EEEE, d MMMM yyyy 'at' HH:mm:ss.SSS zzzz"));
      return footer;
   }

   private static int[] titles(ChartVSAssemblyInfo info) {
      return new int[] { info.getTitleHeight(), info.getExportTitleHeight(),
                         info.getTitleHeight(600, true), info.getMaxModeTitleHeight() };
   }

   private static Dimension less(Dimension size, int band) {
      return new Dimension(size.width, size.height - band);
   }

   private static void wrapBesideInfo(ChartVSAssemblyInfo info) {
      info.setRichTitle(besideInfo(info, 600));
      assertTrue(info.getTitleHeight(600, true) < info.getTitleHeight(600),
                 "premise: an export draws a shorter title");
   }

   // a title that fits its line at the width alone, and wraps beside its info symbol
   private static RichTitle besideInfo(ChartVSAssemblyInfo info, int width) {
      RichTitle rich = RichTitleFixtures.oneToneRun(Tone.GOOD);
      TitleCell cell = rich.getCells().get(0);
      cell.setMaxLines(2);
      TextRun text = (TextRun) cell.getRuns().get(0);
      Font font = new Font("Dialog", Font.PLAIN, 24);
      text.setFont(font);
      StringBuilder words = new StringBuilder("w");

      while(TextMeasurer.common().width(words + " i", font) <
         info.getRichTitleLaneWidth(width) - 8)
      {
         words.append(" i");
      }

      text.setValue(words.toString());
      SymbolRun symbol = new SymbolRun("r2", SymbolShape.INFO);
      symbol.setFont(font);
      symbol.setTooltipValue("What it means");
      cell.getRuns().add(symbol);
      return rich;
   }

   private static ChartVSAssembly chart(Title title) {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      vs.addAssembly(chart);
      ChartVSAssemblyInfo info = chart.getChartInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
      info.setPixelSize(SIZE);
      info.setTitleVisibleValue(title != Title.HIDDEN);
      info.setTitleValue(title == Title.EMPTY ? null : "Revenue");

      if(title == Title.RICH || title == Title.FOOTNOTE) {
         RichTitle rich = RichTitleFixtures.oneToneRun(Tone.GOOD);
         SymbolRun symbol = new SymbolRun("r2", SymbolShape.INFO);
         symbol.setTooltipValue("What it means");
         rich.getCells().get(0).getRuns().add(symbol);
         rich.setInfoFootnote(title == Title.FOOTNOTE);
         info.setRichTitle(rich);
      }
      else if(title == Title.WRAPPED) {
         wrapBesideInfo(info);
      }
      else if(title == Title.SET_HEIGHT) {
         info.setUserTitleHeight(true);
         info.setTitleHeightValue(60);
      }

      return chart;
   }
}
