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
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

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

      private RichTitle title;
      private int height;
      private final ResolvedTitleCache cache = new ResolvedTitleCache();
   }
}
