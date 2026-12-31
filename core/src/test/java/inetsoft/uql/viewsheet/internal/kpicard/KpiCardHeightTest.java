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
package inetsoft.uql.viewsheet.internal.kpicard;

import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Point2D;

import static inetsoft.uql.viewsheet.internal.kpicard.KpiCardFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The height a card gets from its content in the composer, and keeps in the viewer.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class KpiCardHeightTest {
   @ParameterizedTest
   @EnumSource(Layout.class)
   void theHeightHoldsEveryPieceAndDependsOnNoData(Layout layout) {
      theHeightHolds(compared(layout));
      theHeightHolds(pictured(layout));
   }

   private static void theHeightHolds(KpiCard card) {
      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }) {
         TextVSAssemblyInfo info = info(card, mark);
         info.seedCardChrome();
         int height = info.getCardContentHeight(220);
         run(info, data().build());
         assertEquals(height, info.getCardContentHeight(220));
         info.setPixelSize(new Dimension(220, height));
         ResolvedRichTitle shown = info.resolveCardTitle(mark == VizMark.MODERN_DARK, false);
         Insets insets = info.getRichTitleInsets();
         assertEquals(height, Math.max(
            100, shown.getContentHeight() + insets.top + insets.bottom), "fits exactly");

         // a line disappears in the viewer
         run(info, data().change(null).percentChange(null).targetPercent(null).target(null).build());
         assertEquals(height, info.getCardContentHeight(220));
         ResolvedRichTitle less = info.resolveCardTitle(mark == VizMark.MODERN_DARK, false);
         assertTrue(less.getContentHeight() < shown.getContentHeight(), "premise");
         assertEquals(height, less.getLaneHeight());
         assertEquals(shown.getCells().get(0).getY(), less.getCells().get(0).getY());
         assertEquals(new Dimension(220, height), info.getPixelSize());
      }
   }

   @Test
   void theHeightHoldsAnIconAndATrend() {
      KpiCard card = compared(Layout.TREND_BELOW);
      int height = info(card, VizMark.MODERN_LIGHT).getCardContentHeight(220);
      card.setTrend(Trend.LINE);
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      int trend = info.getCardContentHeight(220);
      // its row and the gap above it
      assertTrue(trend >= height + TrendRun.DEFAULT_HEIGHT, height + " " + trend);
      info.setCardData(KpiCardData.EMPTY);
      assertEquals(trend, info.getCardContentHeight(220), "without points too");
      card.setIcon("star");
      card.setIconCircle(true);
      assertTrue(info(card, VizMark.MODERN_LIGHT).getCardContentHeight(220) > trend);
      card.setIcon("no-such-icon");
      assertEquals(trend, info(card, VizMark.MODERN_LIGHT).getCardContentHeight(220));
   }

   @Test
   void theHeightFollowsTheContentAboveItsLeast() {
      KpiCard card = new KpiCard();
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      assertEquals(100, info.getCardContentHeight(220));
      card = compared(Layout.TREND_BELOW);
      info.setKpiCard(card);
      info.setRichTitle(KpiCardLayouts.build(card));
      int height = info.getCardContentHeight(220);
      assertTrue(height > 100, "premise");
      info.getRichTitle().getRun("label").setFont(new Font("Arial", Font.PLAIN, 40));
      assertTrue(info.getCardContentHeight(220) > height);

      // a long label that may wrap needs a second line only where it is narrow
      info.setRichTitle(KpiCardLayouts.build(card));
      ((TextRun) info.getRichTitle().getRun("label")).setValue("a few words of a long label");
      info.getRichTitle().getCells().get(0).setMaxLines(2);
      assertEquals(height, info.getCardContentHeight(600));
      assertTrue(info.getCardContentHeight(120) > height);
      assertEquals(new Dimension(220, 100), info.getPixelSize(), "measuring writes nothing");
      assertNull(info.getCardData());
   }

   @Test
   void densityAndAnUnmarkedCardChangeNothing() {
      Viewsheet vs = new Viewsheet();
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
      info.setPixelSize(new Dimension(220, 100));
      vs.addAssembly(text);
      info.setKpiCard(compared(Layout.TREND_BELOW));
      info.setRichTitle(KpiCardLayouts.build(info.getKpiCard()));
      info.seedCardChrome();
      int height = info.getCardContentHeight(220);

      for(String density : new String[] { "dense", "compact", "comfortable" }) {
         vs.getViewsheetInfo().setVizDensity(density);
         assertEquals(height, info.getCardContentHeight(220), density);
         VizModernizeUtil.reseed(vs);
         assertEquals(new Dimension(220, 100), info.getPixelSize());
      }

      info.setVizMark(null);
      assertEquals(height, info.getCardContentHeight(220));
   }

   @Test
   void anAuthorsHeightStaysUntilItIsReset() {
      TextVSAssemblyInfo info = info(compared(Layout.TREND_BELOW), VizMark.MODERN_LIGHT);
      assertTrue(info.takesDensitySize());
      assertTrue(info.followsDensitySize());
      info.resetSize(VizContext.of(info));
      assertEquals(100, info.getPixelSize().height, "nobody set one");
      info.setPixelSize(new Dimension(220, 60));
      info.setUserSize(true);
      assertFalse(info.followsDensitySize());
      ResolvedRichTitle cut = info.resolveCardTitle(false, false);
      assertEquals(60, cut.getLaneHeight());
      assertEquals(0, cut.getCells().get(0).getY(), "cut from the bottom");
      info.resetSize(VizContext.of(info));
      assertEquals(new Dimension(220, info.getCardContentHeight(220)), info.getPixelSize());
      assertFalse(info.isUserSize());
   }

   @Test
   void aScaledCardIsLaidOutInItsBox() {
      TextVSAssemblyInfo info = info(compared(Layout.TREND_BELOW), VizMark.MODERN_LIGHT);
      TextVSAssemblyInfo twin = new TextVSAssemblyInfo();
      Point2D.Double ratio = new Point2D.Double(1.7, 0.5);
      run(info, data().build());

      for(boolean vertical : new boolean[] { true, false }) {
         info.setScaleVerticalValue(vertical);
         twin.setScaleVerticalValue(vertical);
         assertEquals(twin.getSizeScale(ratio), info.getSizeScale(ratio));
         Point2D.Double scale = info.getSizeScale(ratio);
         Dimension size = new Dimension((int) (220 * scale.x), (int) (100 * scale.y));
         info.setLayoutSize(size);
         ResolvedRichTitle shown = info.resolveCardTitle(false, false);
         assertEquals(size.height, shown.getLaneHeight());
         assertEquals(size.width - 24, shown.getCells().get(0).getWidth());
         assertTrue(shown.getCells().get(1).getLines().get(0).getRuns().get(0).getCssFont()
                       .contains("24px"));
      }
   }

   @Test
   void autoSizeIsIgnoredWhileItIsACard() {
      TextVSAssemblyInfo info = info(new KpiCard(), VizMark.MODERN_LIGHT);
      info.setAutoSizeValue(true);
      assertFalse(info.isAutoSize());
      assertTrue(info.getAutoSizeValue());
      info.setKpiCard(null);
      assertTrue(info.isAutoSize());
   }
}
