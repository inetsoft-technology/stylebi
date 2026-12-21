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
package inetsoft.uql.viewsheet.internal;

import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ContainerDensitySizeTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.density", null);
   }

   private Dimension seeded(String density, VizMark mark, Dimension start) {
      SreeEnv.setProperty("viewsheet.density", density);
      CurrentSelectionVSAssemblyInfo info = new CurrentSelectionVSAssemblyInfo();
      info.setVizMark(mark);
      info.setPixelSize(start);
      info.seedChromeDefaults(VizContext.of(info));
      return info.getPixelSize();
   }

   @Test
   void aFreshContainerTakesTwelveLanesAtEachTier() {
      Dimension legacy = new Dimension(300, 240);
      // R8: twelve lanes of 36 / 32 / 28
      assertEquals(new Dimension(300, 432), seeded("comfortable", VizMark.MODERN_LIGHT, legacy));
      assertEquals(new Dimension(300, 384), seeded("compact", VizMark.MODERN_LIGHT, legacy));
      assertEquals(new Dimension(300, 336), seeded("dense", VizMark.MODERN_LIGHT, legacy));
   }

   @Test
   void anAuthorSizeIsLeftAlone() {
      assertEquals(new Dimension(300, 500),
                   seeded("comfortable", VizMark.MODERN_LIGHT, new Dimension(300, 500)));
   }

   @Test
   void aDensityChangeMovesASeededSizeToTheNewTier() {
      assertEquals(new Dimension(300, 384),
                   seeded("compact", VizMark.MODERN_LIGHT, new Dimension(300, 432)));
   }

   @Test
   void anOldTierSizeIsAnAuthorSizeAndKeptOnADensityChange() {
      // C6: the old comfortable (360) and compact (312) boxes are no longer seeded values
      assertEquals(new Dimension(300, 360),
                   seeded("compact", VizMark.MODERN_LIGHT, new Dimension(300, 360)));
      assertEquals(new Dimension(300, 312),
                   seeded("comfortable", VizMark.MODERN_LIGHT, new Dimension(300, 312)));
   }

   @Test
   void theLegacyEqualOldDenseSizeIsStillSeeded() {
      // the old dense 300x240 equals the legacy default, which stays recognised (N3)
      assertEquals(new Dimension(300, 336),
                   seeded("dense", VizMark.MODERN_LIGHT, new Dimension(300, 240)));
   }

   @Test
   void revertRestoresTheLegacySize() {
      SreeEnv.setProperty("viewsheet.density", "comfortable");
      CurrentSelectionVSAssemblyInfo info = new CurrentSelectionVSAssemblyInfo();
      info.setPixelSize(new Dimension(300, 432));
      info.setVizMark(null);

      info.seedChromeDefaults(VizContext.ofTransition(null, null));

      assertEquals(new Dimension(300, 240), info.getPixelSize());
   }

   // every open re-runs the seed; an unmarked container that happens to be tier-sized keeps its box
   @Test
   void openingAnUnmarkedContainerLeavesATierSizedBoxAlone() {
      SreeEnv.setProperty("viewsheet.density", "comfortable");
      CurrentSelectionVSAssemblyInfo info = new CurrentSelectionVSAssemblyInfo();
      info.setPixelSize(new Dimension(300, 432));
      info.setVizMark(null);

      VizModernizeUtil.reseedAfterRestore(info);

      assertEquals(new Dimension(300, 432), info.getPixelSize());
   }

   @Test
   void theRecognizerAcceptsOnlySeededSizes() {
      assertTrue(VSDensityDefaults.isSeededContainerSize(new Dimension(300, 240)));
      assertTrue(VSDensityDefaults.isSeededContainerSize(new Dimension(300, 336)));
      assertTrue(VSDensityDefaults.isSeededContainerSize(new Dimension(300, 384)));
      assertTrue(VSDensityDefaults.isSeededContainerSize(new Dimension(300, 432)));
      assertFalse(VSDensityDefaults.isSeededContainerSize(new Dimension(300, 312)), "old compact");
      assertFalse(VSDensityDefaults.isSeededContainerSize(new Dimension(300, 360)), "old comfortable");
      assertFalse(VSDensityDefaults.isSeededContainerSize(new Dimension(300, 433)));
      assertFalse(VSDensityDefaults.isSeededContainerSize(new Dimension(320, 432)));
      assertFalse(VSDensityDefaults.isSeededContainerSize(null));
   }
}
