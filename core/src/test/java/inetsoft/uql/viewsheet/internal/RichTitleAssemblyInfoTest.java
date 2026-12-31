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

import inetsoft.report.composition.execution.RichTitleTestHost;
import inetsoft.report.composition.execution.RichTitleTestHost.HostInfo;
import inetsoft.test.*;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Insets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Which assemblies can show a rich title, and what a host gets without overriding anything.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RichTitleAssemblyInfoTest {
   @Test
   void onlyChartsAndTablesAreHosts() {
      Viewsheet vs = new Viewsheet();

      for(VSAssembly assembly : List.of(
         new TableVSAssembly(vs, "a"), new EmbeddedTableVSAssembly(vs, "b"),
         new CrosstabVSAssembly(vs, "c"), new CalcTableVSAssembly(vs, "d")))
      {
         assertSame(assembly.getVSAssemblyInfo(), RichTitleAssemblyInfo.of(assembly));
         assertFalse(RichTitleAssemblyInfo.of(assembly).isTitleEvaluatedWithData());
         assertSame(TrendPoints.NONE, RichTitleAssemblyInfo.of(assembly).getTrendPoints());
         assertFalse(RichTitleAssemblyInfo.of(assembly).isRichTitleValueWhole());
         assertNull(RichTitleAssemblyInfo.of(assembly).getRichTitleLocale());
      }

      for(VSAssembly assembly : List.of(
         new TextVSAssembly(vs, "e"), new SelectionListVSAssembly(vs, "f"), vs))
      {
         assertNull(RichTitleAssemblyInfo.of(assembly), assembly.getClass().getName());
      }

      assertNull(RichTitleAssemblyInfo.of(null));
      ChartVSAssembly chart = new ChartVSAssembly(vs, "g");
      assertSame(chart.getVSAssemblyInfo(), RichTitleAssemblyInfo.of(chart));
      assertTrue(RichTitleAssemblyInfo.of(chart).isTitleEvaluatedWithData());
      assertSame(TrendPoints.NONE, RichTitleAssemblyInfo.of(chart).getTrendPoints());
      assertNull(RichTitleAssemblyInfo.of(chart).getRichTitleAccent(false));
      assertFalse(RichTitleAssemblyInfo.of(chart).isRichTitleValueWhole());
      assertNull(RichTitleAssemblyInfo.of(chart).getRichTitleLocale());
   }

   @Test
   void aTextIsAHostWhileItIsACard() {
      TextVSAssembly text = new TextVSAssembly(new Viewsheet(), "a");
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(RichTitleTestHost.title(new TextRun("value", "5")));
      assertNull(RichTitleAssemblyInfo.of(text), "a title is not enough");
      assertNull(info.getRichTitle());
      assertFalse(info.isRichTitleActive());

      info.setKpiCard(new KpiCard());
      assertSame(info, RichTitleAssemblyInfo.of(text));
      assertNotNull(info.getRichTitle());
      assertTrue(info.isRichTitleActive());
      assertFalse(info.isTitleEvaluatedWithData());
      assertSame(info.getFormat(), info.getRichTitleFormat());
      assertEquals(0, info.getRichTitleMinHeight());
      assertFalse(info.isRichTitleAutoHeight());
      assertEquals("5", info.getSpokenTitle());
      assertNotNull(info.resolveRichTitle());

      info.setVizMark(null);
      assertSame(info, RichTitleAssemblyInfo.of(text), "an unmarked card");
      assertFalse(info.isRichTitleActive());

      info.setKpiCard(null);
      assertNull(RichTitleAssemblyInfo.of(text));
   }

   @Test
   void aCloneHasItsOwnFittedTitles() {
      for(VSAssemblyInfo info : List.of(new ChartVSAssemblyInfo(), new HostInfo())) {
         RichTitleAssemblyInfo host = (RichTitleAssemblyInfo) info;
         ResolvedTitleCache cache = host.getRichTitleCache();
         assertSame(cache, host.getRichTitleCache());

         for(boolean shallow : new boolean[] { true, false }) {
            RichTitleAssemblyInfo copy = (RichTitleAssemblyInfo) info.clone(shallow);
            assertNotSame(cache, copy.getRichTitleCache(), info.getClass() + " " + shallow);
         }
      }
   }

   @Test
   void aTitledHostUsesItsTitleBar() {
      HostInfo host = new HostInfo();
      host.setPixelSize(new Dimension(300, 200));
      assertFalse(host.isRichTitleActive(), "no rich title");
      assertTrue(host.getTitleDynamicValues().stream().noneMatch(v -> v == null));
      host.setRichTitle(RichTitleTestHost.title(new TextRun("title", "Sales")));
      assertFalse(host.isRichTitleActive(), "a classic host");
      assertNull(host.resolveRichTitle());
      assertNull(host.getSpokenTitle());
      assertEquals("Sales", host.getScriptSpokenTitle());

      host.setVizMark(VizMark.MODERN_DARK);
      host.setTitlePadding(new Insets(1, 2, 3, 4), CompositeValue.Type.USER);

      assertTrue(host.isRichTitleActive());
      assertTrue(host.getRichTitleContext().dark);
      assertFalse(host.isTitleEvaluatedWithData());
      Insets border = inetsoft.analytic.composition.VSCSSUtil.getBorderWidths(
         host.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH, false));
      assertEquals(new Insets(1 + border.top, 2 + border.left, 3 + border.bottom,
                              4 + border.right), host.getRichTitleInsets());
      assertEquals(300 - 6 - border.left - border.right, host.getRichTitleLaneWidth(300));
      assertSame(SeriesColors.NONE, host.getSeriesColors());
      assertSame(KeyEntries.NONE, host.getKeyEntries());
      assertSame(TrendPoints.NONE, host.getTrendPoints());
      assertNull(host.getRichTitleAccent(false));
      assertNull(host.getRichTitleAccent(true));
      assertFalse(host.isRichTitleValueWhole());
      assertNull(host.getRichTitleLocale());
      assertSame(RunTranslator.NONE, host.getRunTranslator(), "no text IDs and no locale");
      assertSame(host.resolveRichTitle(), host.resolveRichTitle(), "the fitted title is kept");
      assertEquals("Sales", host.getSpokenTitle());
      assertEquals("Sales", host.getScriptTitle());

      assertTrue(host.isRichTitleAutoHeight());
      assertEquals(0, host.getRichTitleSetHeight());
      int[] plain = { 0 };
      assertEquals(host.resolveRichTitle().getLaneHeight(),
                   RichTitleLane.height(host, 300, false, 0, () -> ++plain[0]));
      assertEquals(host.resolveRichTitle().getLaneHeight(), RichTitleLane.heightAtLane(
         host, host.getRichTitleLaneWidth(300), false, () -> ++plain[0]));
      assertEquals(0, plain[0], "the plain height is not read");

      host.setUserTitleHeight(true);
      host.setTitleHeightValue(70);
      assertFalse(host.isRichTitleAutoHeight());
      assertEquals(70, host.getRichTitleSetHeight());
      assertEquals(70, host.resolveRichTitle().getLaneHeight());
      assertEquals(70, RichTitleLane.height(host, 300, false, 0, () -> 70));
   }

   @Test
   void aHostWithoutATitleBarGetsNoTitleSettings() {
      CardInfo card = new CardInfo();
      card.setPixelSize(new Dimension(200, 80));
      card.setVizMark(VizMark.MODERN_LIGHT);
      assertNull(card.getScriptTitle(), "no title at all");
      assertNull(card.getScriptSpokenTitle());
      assertTrue(card.getTitleDynamicValues().isEmpty());

      card.setRichTitle(RichTitleTestHost.title(new TextRun("title", "=1")));

      assertEquals(card.getRichTitle().getDynamicValues().size(),
                   card.getTitleDynamicValues().size());
      assertEquals(0, card.getRichTitleSetHeight());
      assertTrue(card.isRichTitleAutoHeight());
      assertEquals(inetsoft.analytic.composition.VSCSSUtil.getBorderWidths(
         card.getRichTitleFormat()), card.getRichTitleInsets());
      assertNotNull(card.resolveRichTitle());

      card.height = 60;
      assertFalse(card.isRichTitleAutoHeight());
      assertEquals(60, card.resolveRichTitle().getLaneHeight());
   }

   @Test
   void theHostsPointsAreSpoken() {
      CardInfo card = new CardInfo();
      card.setVizMark(VizMark.MODERN_LIGHT);
      card.setRichTitle(RichTitleTestHost.title(
         new TextRun("title", "Revenue"), new TrendRun("r2", TrendRun.Type.LINE)));
      assertEquals("Revenue", card.getSpokenTitle());

      card.points = new TrendPoints(List.of(10d, 20d, 30d),
                                    new XFormatInfo(XConstants.DECIMAL_FORMAT, "0"));

      assertEquals("Revenue trend from 10 to 30", card.getSpokenTitle());
      assertEquals("Revenue trend from 10 to 30", card.getScriptSpokenTitle());
      assertEquals(List.of("Revenue"), card.getRichTitleLines());
   }

   @Test
   void aTitleTakesTheHostsPointsAndTheAccentOfTheLookItIsMadeFor() {
      IconRun icon = new IconRun("i", "mail");
      RichTitleTestHost.CardInfo card = new RichTitleTestHost.CardInfo(
         RichTitleTestHost.title(icon, new TrendRun("t", TrendRun.Type.LINE)));
      card.lightAccent = Color.RED;
      card.darkAccent = Color.ORANGE;
      card.setPixelSize(new Dimension(300, 100));
      assertEquals(List.of(Color.RED), colors(card.resolveRichTitle()), "no points, no trend");

      card.points = new TrendPoints(List.of(1d, 2d), null);
      assertEquals(List.of(Color.RED, Color.RED), colors(card.resolveRichTitle()));
      // an export may ask for the other look
      assertFalse(card.getRichTitleContext().dark, "premise");
      assertEquals(List.of(Color.ORANGE, Color.ORANGE), colors(card.resolveRichTitle(true)));
      assertEquals(List.of(Color.RED, Color.RED), colors(card.resolveRichTitle(false)));

      card.lightAccent = null;
      assertEquals(List.of(ProgressRun.defaultFill(false), ProgressRun.defaultFill(false)),
                   colors(card.resolveRichTitle()));
   }

   @Test
   void aHostMayKeepItsValuesWhole() {
      TextRun value = new TextRun("v", "=v");
      value.getValue().setRValue(41200);
      value.setValueRun(true);
      RichTitleTestHost.CardInfo card =
         new RichTitleTestHost.CardInfo(RichTitleTestHost.title(value));
      assertEquals("41.2K", texts(card.resolveRichTitle(12)));

      card = new RichTitleTestHost.CardInfo(RichTitleTestHost.title(value));
      card.wholeValues = true;
      assertEquals(RichTitleLayout.ELLIPSIS, texts(card.resolveRichTitle(12)));
      assertEquals("41200", texts(card.resolveRichTitle(300)));
   }

   private static List<ResolvedRun> runs(ResolvedRichTitle title) {
      return title.getCells().stream().flatMap(cell -> cell.getLines().stream())
         .flatMap(line -> line.getRuns().stream()).toList();
   }

   private static List<Color> colors(ResolvedRichTitle title) {
      return runs(title).stream().map(ResolvedRun::getAwtColor).toList();
   }

   private static String texts(ResolvedRichTitle title) {
      return String.join("", runs(title).stream().map(ResolvedRun::getText).toList());
   }

   // a component without a title bar that overrides only what it must
   private static final class CardInfo extends ImageVSAssemblyInfo implements RichTitleAssemblyInfo {
      @Override
      public RichTitle getRichTitle() {
         return title;
      }

      @Override
      public void setRichTitle(RichTitle title) {
         this.title = title;
      }

      @Override
      public ResolvedTitleCache getRichTitleCache() {
         return cache;
      }

      @Override
      public VSCompositeFormat getRichTitleFormat() {
         return getFormat();
      }

      @Override
      public int getRichTitleSetHeight() {
         return height;
      }

      @Override
      public TrendPoints getTrendPoints() {
         return points;
      }

      private RichTitle title;
      private int height;
      private TrendPoints points = TrendPoints.NONE;
      private final ResolvedTitleCache cache = new ResolvedTitleCache();
   }
}
