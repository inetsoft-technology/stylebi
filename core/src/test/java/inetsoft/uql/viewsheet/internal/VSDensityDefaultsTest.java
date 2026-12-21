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

import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.internal.AssetUtil;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.awt.Insets;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VSDensityDefaultsTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void unsetResolvesCompact() {
      // the shipped default, not the legacy dense mode
      SreeEnv.setProperty("viewsheet.density", null);
      assertEquals("compact", VSDensityDefaults.mode());
   }

   @Test
   void explicitDenseStillWins() {
      // an org that pinned dense stays on dense no matter what the shipped default is
      SreeEnv.setProperty("viewsheet.density", "dense");
      assertEquals("dense", VSDensityDefaults.mode());
   }

   @Test
   void denseModeMatchesLegacyDataRowHeight() {
      // dense == the legacy default, so enabling modern at the default mode reflows nothing
      assertEquals(AssetUtil.defh, VSDensityDefaults.rowHeightForMode("dense"));
      assertEquals(20, VSDensityDefaults.rowHeightForMode("dense"));
      assertEquals(22, VSDensityDefaults.headerRowHeightForMode("dense"));
   }

   @Test
   void compactMode() {
      assertEquals(24, VSDensityDefaults.rowHeightForMode("compact"));
      assertEquals(26, VSDensityDefaults.headerRowHeightForMode("compact"));
   }

   @Test
   void comfortableMode() {
      assertEquals(28, VSDensityDefaults.rowHeightForMode("comfortable"));
      assertEquals(30, VSDensityDefaults.headerRowHeightForMode("comfortable"));
   }

   @Test
   void unrecognizedModeFallsBackToDense() {
      // values are case-sensitive lowercase; anything else falls back to dense
      assertEquals(20, VSDensityDefaults.rowHeightForMode("Comfortable"));
      assertEquals(22, VSDensityDefaults.headerRowHeightForMode("bogus"));
   }

   @Test
   void denseControlHeightIsNotLegacyDefh() {
      // control height is the one tier that steps up even at dense - a standalone form input
      // reads as cramped at the tightest data-row height, unlike row/header/title height
      assertEquals(24, VSDensityDefaults.controlHeightForMode("dense"));
      assertNotEquals(AssetUtil.defh, VSDensityDefaults.controlHeightForMode("dense"));
   }

   @Test
   void compactAndComfortableControlHeight() {
      assertEquals(28, VSDensityDefaults.controlHeightForMode("compact"));
      assertEquals(30, VSDensityDefaults.controlHeightForMode("comfortable"));
   }

   @Test
   void unrecognizedControlModeFallsBackToDense() {
      assertEquals(24, VSDensityDefaults.controlHeightForMode("bogus"));
   }

   @Test
   void controlHeightIsDefhWhenGateIsOff() {
      // modern is now the shipped default for a new install, so the gate must be turned off
      // explicitly - VizContext.ofGate() no longer resolves to legacy just because the property
      // is unset.
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      assertEquals(AssetUtil.defh, VSDensityDefaults.controlHeight(VizContext.ofGate()));
   }

   @Test
   void aLegacyContextYieldsLegacyControlHeight() {
      assertEquals(AssetUtil.defh, VSDensityDefaults.controlHeight(VizContext.LEGACY));
   }

   @Test
   void aModernContextYieldsItsDensityControlHeight() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.density", "comfortable");
      assertEquals(30, VSDensityDefaults.controlHeight(VizContext.of(VizMark.MODERN_LIGHT)));
   }

   @Test
   void isControlHeightMatchesAllThreeTiers() {
      assertTrue(VSDensityDefaults.isControlHeight(24), "dense");
      assertTrue(VSDensityDefaults.isControlHeight(28), "compact");
      assertTrue(VSDensityDefaults.isControlHeight(30), "comfortable");
   }

   @Test
   void isControlHeightRejectsEverythingElse() {
      assertFalse(VSDensityDefaults.isControlHeight(AssetUtil.defh));
      assertFalse(VSDensityDefaults.isControlHeight(20));
      assertFalse(VSDensityDefaults.isControlHeight(40));
      assertFalse(VSDensityDefaults.isControlHeight(0));
   }

   @Test
   void normalizeModeKeepsRecognizedValues() {
      assertEquals("comfortable", VSDensityDefaults.normalizeMode("comfortable"));
      assertEquals("compact", VSDensityDefaults.normalizeMode("compact"));
      assertEquals("dense", VSDensityDefaults.normalizeMode("dense"));
   }

   @Test
   void normalizeModeClampsUnrecognizedToDense() {
      // guards the EM setModel write against hand-crafted API values
      assertEquals("dense", VSDensityDefaults.normalizeMode("Comfortable"));
      assertEquals("dense", VSDensityDefaults.normalizeMode("bogus"));
      assertEquals("dense", VSDensityDefaults.normalizeMode(""));
      assertEquals("dense", VSDensityDefaults.normalizeMode(null));
   }

   @Test
   void isDarkFalseByDefault() {
      assertFalse(VSDensityDefaults.isDark());
   }

   @Test
   void isDarkRequiresModern() {
      // dark alone, without modern, is inert
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      assertFalse(VSDensityDefaults.isDark());
   }

   @Test
   void isDarkOnWhenModernAndDarkBothOn() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      assertTrue(VSDensityDefaults.isDark());
   }

   @Test
   void isDarkOffWhenModernOnButDarkOff() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      assertFalse(VSDensityDefaults.isDark());
   }

   @Test
   void titleHeightIsDefhWhenGateIsOff() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      assertEquals(AssetUtil.defh, VSDensityDefaults.titleHeight(VizContext.ofGate()));
   }

   @Test
   void titleHeightIsTwentyEightUnderDense() {
      // C1, R2: dense no longer equals the legacy defh lane, on purpose
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.density", "dense");
      assertEquals(28, VSDensityDefaults.titleHeight(VizContext.ofGate()));
      assertNotEquals(AssetUtil.defh, VSDensityDefaults.titleHeight(VizContext.ofGate()));
   }

   @Test
   void titleHeightIsThirtyTwoUnderCompact() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.density", "compact");
      assertEquals(32, VSDensityDefaults.titleHeight(VizContext.ofGate()));
   }

   @Test
   void titleHeightIsThirtySixUnderComfortable() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.density", "comfortable");
      assertEquals(36, VSDensityDefaults.titleHeight(VizContext.ofGate()));
   }

   @Test
   void theLaneIsTheDataRowPlusEightAtEveryDensity() {
      // C1, C2, R1, R19: lane 28 / 32 / 36 over rows 20 / 24 / 28 and headers 22 / 26 / 30
      int[] lane = { 28, 32, 36 };
      int[] row = { 20, 24, 28 };
      int[] header = { 22, 26, 30 };
      String[] modes = { "dense", "compact", "comfortable" };

      for(int i = 0; i < modes.length; i++) {
         assertEquals(lane[i], VSDensityDefaults.titleHeightForMode(modes[i]), modes[i]);
         assertEquals(row[i], VSDensityDefaults.rowHeightForMode(modes[i]), modes[i]);
         assertEquals(header[i], VSDensityDefaults.headerRowHeightForMode(modes[i]), modes[i]);
         assertEquals(8, lane[i] - VSDensityDefaults.rowHeightForMode(modes[i]), modes[i]);
         assertEquals(6, lane[i] - VSDensityDefaults.headerRowHeightForMode(modes[i]), modes[i]);
      }

      // an unrecognised mode takes the dense lane, as it takes the dense row
      assertEquals(28, VSDensityDefaults.titleHeightForMode("bogus"));
   }

   @Test
   void theLaneHoldsTheStripBandWithClearanceAtEveryDensity() {
      // C3: the 26px band has 1 / 3 / 5px each side, so the strip anchors at dense too
      int[] clearance = { 1, 3, 5 };
      String[] modes = { "dense", "compact", "comfortable" };

      for(int i = 0; i < modes.length; i++) {
         assertEquals(clearance[i], (VSDensityDefaults.titleHeightForMode(modes[i]) - 26) / 2,
                      modes[i]);
      }
   }

   @Test
   void aLegacyContextYieldsLegacyHeights() {
      assertEquals(AssetUtil.defh, VSDensityDefaults.rowHeight(VizContext.LEGACY));
      assertEquals(AssetUtil.defh, VSDensityDefaults.headerRowHeight(VizContext.LEGACY));
      assertEquals(AssetUtil.defh, VSDensityDefaults.cellHeight(VizContext.LEGACY));
      assertEquals(AssetUtil.defh, VSDensityDefaults.titleHeight(VizContext.LEGACY));
   }

   @Test
   void aModernContextYieldsItsDensityHeights() {
      // of(VizMark) does not consult the gate: modern = mark != null
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.density", "comfortable");
      VizContext ctx = VizContext.of(VizMark.MODERN_LIGHT);
      assertEquals(28, VSDensityDefaults.rowHeight(ctx));
      assertEquals(30, VSDensityDefaults.headerRowHeight(ctx));
      assertEquals(36, VSDensityDefaults.titleHeight(ctx));
      assertEquals(28, VSDensityDefaults.cellHeight(ctx));
   }

   @Test
   void titleHeightFollowsDensityForAMarkedDefaultAssembly() {
      SreeEnv.setProperty("viewsheet.density", "compact");
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      assertEquals(32, VSDensityDefaults.titleHeight(info, AssetUtil.defh));
   }

   @Test
   void titleHeightResolvesEachDensityTier() {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);

      SreeEnv.setProperty("viewsheet.density", "dense");
      assertEquals(28, VSDensityDefaults.titleHeight(info, AssetUtil.defh), "dense");
      SreeEnv.setProperty("viewsheet.density", "compact");
      assertEquals(32, VSDensityDefaults.titleHeight(info, AssetUtil.defh), "compact");
      SreeEnv.setProperty("viewsheet.density", "comfortable");
      assertEquals(36, VSDensityDefaults.titleHeight(info, AssetUtil.defh), "comfortable");
   }

   @Test
   void titleHeightKeepsStoredWhenUnmarked() {
      SreeEnv.setProperty("viewsheet.density", "comfortable");
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      assertEquals(AssetUtil.defh, VSDensityDefaults.titleHeight(info, AssetUtil.defh));
   }

   @Test
   void titleHeightKeepsStoredWhenTheAuthorSetIt() {
      SreeEnv.setProperty("viewsheet.density", "comfortable");
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setUserTitleHeight(true);
      assertEquals(AssetUtil.defh, VSDensityDefaults.titleHeight(info, AssetUtil.defh));
   }

   @Test
   void titleHeightKeepsStoredWhenNotAtTheLegacyDefault() {
      SreeEnv.setProperty("viewsheet.density", "comfortable");
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      assertEquals(25, VSDensityDefaults.titleHeight(info, 25));
   }

   @Test
   void titleHeightAdmitsTheCalendarAtItsOwnLegacyDefault() {
      SreeEnv.setProperty("viewsheet.density", "compact");
      CalendarVSAssemblyInfo info = new CalendarVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      assertEquals(36, info.getLegacyTitleHeight(), "the calendar's legacy lane");
      assertEquals(32, VSDensityDefaults.titleHeight(info, 36));
   }

   @Test
   void titleHeightLeavesAnUnmarkedCalendarAlone() {
      SreeEnv.setProperty("viewsheet.density", "compact");
      CalendarVSAssemblyInfo info = new CalendarVSAssemblyInfo();
      assertEquals(36, VSDensityDefaults.titleHeight(info, 36));
   }

   @Test
   void titleHeightShrinksAMarkedCalendarAtDense() {
      // the calendar's legacy lane (36) was never the data-row lane; dense takes 28
      SreeEnv.setProperty("viewsheet.density", "dense");
      CalendarVSAssemblyInfo info = new CalendarVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      assertEquals(28, VSDensityDefaults.titleHeight(info, 36));
   }

   @Test
   void chartPaddingMatrix() {
      assertEquals(new Insets(16, 16, 16, 16), VSDensityDefaults.chartPaddingForMode("comfortable"));
      assertEquals(new Insets(12, 12, 12, 12), VSDensityDefaults.chartPaddingForMode("compact"));
      assertEquals(new Insets(8, 8, 8, 8), VSDensityDefaults.chartPaddingForMode("dense"));
   }

   @Test
   void compactChartPaddingHoldsTheShippedFlatInset() {
      // compact is the org default (defaults.properties: viewsheet.density=compact), so holding
      // 12 here is what makes a default-density dashboard reflow nothing
      assertEquals(new Insets(12, 12, 12, 12), VSDensityDefaults.chartPaddingForMode("compact"));
   }

   @Test
   void tablePaddingSharesTheChartMatrix() {
      // one card inset concept, one set of numbers - asserted literally rather than against
      // chartPaddingForMode, since tablePaddingForMode is just a delegation to it and comparing
      // the two can never fail
      assertEquals(new Insets(16, 16, 16, 16), VSDensityDefaults.tablePaddingForMode("comfortable"));
      assertEquals(new Insets(12, 12, 12, 12), VSDensityDefaults.tablePaddingForMode("compact"));
      assertEquals(new Insets(8, 8, 8, 8), VSDensityDefaults.tablePaddingForMode("dense"));
   }

   @Test
   void cellPaddingMatrix() {
      assertEquals(new Insets(6, 8, 6, 8), VSDensityDefaults.cellPaddingForMode("comfortable"));
      assertEquals(new Insets(4, 6, 4, 6), VSDensityDefaults.cellPaddingForMode("compact"));
      assertEquals(new Insets(3, 4, 3, 4), VSDensityDefaults.cellPaddingForMode("dense"));
   }

   @Test
   void unrecognizedPaddingModeFallsBackToDense() {
      assertEquals(new Insets(8, 8, 8, 8), VSDensityDefaults.chartPaddingForMode("Comfortable"));
      assertEquals(new Insets(3, 4, 3, 4), VSDensityDefaults.cellPaddingForMode("bogus"));
   }

   @Test
   void paddingAccessorsReturnFreshInstances() {
      // Insets is mutable; a shared constant would let one caller's edit reach every other
      Insets first = VSDensityDefaults.chartPaddingForMode("compact");
      Insets second = VSDensityDefaults.chartPaddingForMode("compact");
      assertNotSame(first, second);

      first.left = 99;
      assertEquals(12, VSDensityDefaults.chartPaddingForMode("compact").left);
   }

   @Test
   void unmarkedContextTakesLegacyPadding() {
      SreeEnv.setProperty("viewsheet.density", "comfortable");
      VizContext legacy = VizContext.of((VizMark) null);

      assertEquals(new Insets(10, 10, 10, 10), VSDensityDefaults.chartPadding(legacy));
      assertEquals(new Insets(0, 0, 0, 0), VSDensityDefaults.tablePadding(legacy));
      assertNull(VSDensityDefaults.cellPadding(legacy));
   }

   @Test
   void markedContextTakesTheDensityPadding() {
      SreeEnv.setProperty("viewsheet.density", "comfortable");
      VizContext modern = VizContext.of(VizMark.MODERN_LIGHT);

      assertEquals(new Insets(16, 16, 16, 16), VSDensityDefaults.chartPadding(modern));
      assertEquals(new Insets(16, 16, 16, 16), VSDensityDefaults.tablePadding(modern));
      assertEquals(new Insets(6, 8, 6, 8), VSDensityDefaults.cellPadding(modern));
   }

   @Test
   void theOptionBoxIsTheLaneOverOneRow() {
      // C6, R10: lane 28 / 32 / 36 over one row 20 / 24 / 28
      assertEquals(48, VSDensityDefaults.optionBoxHeightForMode("dense"));
      assertEquals(56, VSDensityDefaults.optionBoxHeightForMode("compact"));
      assertEquals(64, VSDensityDefaults.optionBoxHeightForMode("comfortable"));

      for(String mode : new String[] { "dense", "compact", "comfortable" }) {
         assertEquals(VSDensityDefaults.titleHeightForMode(mode) +
                         VSDensityDefaults.rowHeightForMode(mode),
                      VSDensityDefaults.optionBoxHeightForMode(mode), mode);
      }
   }

   @Test
   void aLegacyContextYieldsTheLegacyOptionBox() {
      assertEquals(2 * AssetUtil.defh,
                   VSDensityDefaults.optionBoxHeight(VizContext.of((VizMark) null)));
   }

   @Test
   void theSeededHeightSets() {
      for(int h : new int[] { 20, 24, 28, 30 }) {
         assertTrue(VSDensityDefaults.isSeededControlHeight(h), "control " + h);
      }

      for(int h : new int[] { 19, 22, 26, 32, 40 }) {
         assertFalse(VSDensityDefaults.isSeededControlHeight(h), "control " + h);
      }

      // the legacy box 40, the new tier boxes 48 / 56 / 64, and the earlier doubled-control box 60
      for(int h : new int[] { 40, 48, 56, 64, 60 }) {
         assertTrue(VSDensityDefaults.isSeededOptionBoxHeight(h), "box " + h);
      }

      // C6: the old tier boxes 50 and 58 are now an author size
      for(int h : new int[] { 44, 50, 54, 58, 100 }) {
         assertFalse(VSDensityDefaults.isSeededOptionBoxHeight(h), "box " + h);
      }

      for(int h : new int[] { 48, 56, 60 }) {
         assertTrue(VSDensityDefaults.isFormerOptionBoxHeight(h), "former box " + h);
      }

      for(int h : new int[] { 40, 50, 58 }) {
         assertFalse(VSDensityDefaults.isFormerOptionBoxHeight(h), "former box " + h);
      }

      for(int h : new int[] { 28, 36, 40 }) {
         assertTrue(VSDensityDefaults.isFormerOptionRow(h), "former row " + h);
      }

      for(int h : new int[] { 20, 24, 30, 35 }) {
         assertFalse(VSDensityDefaults.isFormerOptionRow(h), "former row " + h);
      }
   }

   @Test
   void rangeSliderSizeIsContentPlusPaddingAtEachTier() {
      SreeEnv.setProperty("viewsheet.density", "comfortable");
      assertEquals(new Dimension(232, 82),
                   VSDensityDefaults.rangeSliderSize(VizContext.of(VizMark.MODERN_LIGHT)));
      SreeEnv.setProperty("viewsheet.density", "compact");
      assertEquals(new Dimension(224, 74),
                   VSDensityDefaults.rangeSliderSize(VizContext.of(VizMark.MODERN_LIGHT)));
      SreeEnv.setProperty("viewsheet.density", "dense");
      assertEquals(new Dimension(216, 66),
                   VSDensityDefaults.rangeSliderSize(VizContext.of(VizMark.MODERN_LIGHT)));
      assertEquals(new Dimension(200, 40), VSDensityDefaults.rangeSliderSize(VizContext.LEGACY));
   }

   @Test
   void rangeSliderRecognisersMatchExactlyTheDefaults() {
      for(int h : new int[] { 40, 66, 74, 82 }) {
         assertTrue(VSDensityDefaults.isSeededRangeSliderHeight(h), "height " + h);
      }

      for(int w : new int[] { 200, 216, 224, 232 }) {
         assertTrue(VSDensityDefaults.isSeededRangeSliderWidth(w), "width " + w);
      }

      assertFalse(VSDensityDefaults.isSeededRangeSliderHeight(60));
      assertFalse(VSDensityDefaults.isSeededRangeSliderWidth(300));
   }

   private static VizContext modernAt(String density) {
      SreeEnv.setProperty("viewsheet.density", density);
      return VizContext.of(VizMark.MODERN_LIGHT);
   }

   @Test
   void defaultSizesFollowTheLane() {
      // C6, R7 - R10: list / tree, container, calendar and option box at each tier; range slider
      // unchanged (R11)
      assertEquals(new Dimension(116, 144), VSDensityDefaults.selectionSize(modernAt("dense")));
      assertEquals(new Dimension(124, 176), VSDensityDefaults.selectionSize(modernAt("compact")));
      assertEquals(new Dimension(132, 208),
                   VSDensityDefaults.selectionSize(modernAt("comfortable")));

      assertEquals(new Dimension(300, 336), VSDensityDefaults.containerSize(modernAt("dense")));
      assertEquals(new Dimension(300, 384), VSDensityDefaults.containerSize(modernAt("compact")));
      assertEquals(new Dimension(300, 432),
                   VSDensityDefaults.containerSize(modernAt("comfortable")));

      assertEquals(new Dimension(300, 274), VSDensityDefaults.calendarSize(modernAt("dense")));
      assertEquals(new Dimension(300, 306), VSDensityDefaults.calendarSize(modernAt("compact")));
      assertEquals(new Dimension(300, 338),
                   VSDensityDefaults.calendarSize(modernAt("comfortable")));

      assertEquals(66, VSDensityDefaults.rangeSliderSize(modernAt("dense")).height);
      assertEquals(74, VSDensityDefaults.rangeSliderSize(modernAt("compact")).height);
      assertEquals(82, VSDensityDefaults.rangeSliderSize(modernAt("comfortable")).height);
   }

   @Test
   void legacyDefaultSizesStayForAnUnmarkedContext() {
      // C8: list 100x120, container 300x240, calendar 300x300, option box 40, slider 200x40
      SreeEnv.setProperty("viewsheet.density", "comfortable");
      VizContext legacy = VizContext.of((VizMark) null);
      assertEquals(new Dimension(100, 120), VSDensityDefaults.selectionSize(legacy));
      assertEquals(new Dimension(300, 240), VSDensityDefaults.containerSize(legacy));
      assertEquals(new Dimension(300, 300), VSDensityDefaults.calendarSize(legacy));
      assertEquals(40, VSDensityDefaults.optionBoxHeight(legacy));
      assertEquals(new Dimension(200, 40), VSDensityDefaults.rangeSliderSize(legacy));
   }

   @Test
   void sizeRecognisersAcceptLegacyAndTheNewTiersOnly() {
      // C6, R17: the old tier sizes are an author size; a legacy-equal old tier value stays seeded
      for(Dimension d : new Dimension[] { new Dimension(100, 120), new Dimension(116, 144),
                                          new Dimension(124, 176), new Dimension(132, 208) })
      {
         assertTrue(VSDensityDefaults.isSeededSelectionSize(d), "list " + d);
      }

      for(Dimension d : new Dimension[] { new Dimension(116, 136), new Dimension(124, 170),
                                          new Dimension(132, 202) })
      {
         assertFalse(VSDensityDefaults.isSeededSelectionSize(d), "old list " + d);
      }

      for(int h : new int[] { 240, 336, 384, 432 }) {
         assertTrue(VSDensityDefaults.isSeededContainerSize(new Dimension(300, h)), "container " + h);
      }

      for(int h : new int[] { 312, 360 }) {
         assertFalse(VSDensityDefaults.isSeededContainerSize(new Dimension(300, h)),
                     "old container " + h);
      }

      for(int h : new int[] { 300, 274, 306, 338 }) {
         assertTrue(VSDensityDefaults.isSeededCalendarSize(new Dimension(300, h)), "calendar " + h);
      }

      for(int h : new int[] { 266, 332 }) {
         assertFalse(VSDensityDefaults.isSeededCalendarSize(new Dimension(300, h)),
                     "old calendar " + h);
      }
   }
}
