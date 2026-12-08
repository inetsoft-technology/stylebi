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
package inetsoft.report.io.viewsheet.excel.chart;

import inetsoft.graph.aesthetic.*;
import inetsoft.graph.scale.LinearScale;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.openxmlformats.schemas.drawingml.x2006.main.STPresetPatternVal;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83518 (A16): Excel maps a texture to a preset, it does not paint. In a modern chart Left
 * Tilt exports LT_HORZ (id 18) for every value, Right Tilt LT_VERT (id 0), Grid SM_GRID, the same
 * on every export; Orientation exports the presets of its five tiles through the id lookup; the
 * Categorical and Static textures and a classic Linear texture are unchanged. Expected presets
 * are from the issue, section 3.7.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class XSSFChartUtilLinearTexturePrstTest {
   private static LinearTextureFrame modern(LinearTextureFrame frame) {
      frame.setScale(new LinearScale(0, 100));
      frame.setModernPatterns(true);
      return frame;
   }

   @Test
   @DisplayName("A16 Left Tilt is LT_HORZ, Right Tilt LT_VERT and Grid SM_GRID, for every value")
   void presetPerStyle() {
      LinearTextureFrame left = modern(new LeftTiltTextureFrame());
      LinearTextureFrame right = modern(new RightTiltTextureFrame());
      LinearTextureFrame grid = modern(new GridTextureFrame());

      for(int v = 0; v <= 100; v += 5) {
         assertEquals(STPresetPatternVal.LT_HORZ, XSSFChartUtil.getPrst(left.getTexture((Object) v)),
                      "left tilt " + v);
         assertEquals(STPresetPatternVal.LT_VERT,
                      XSSFChartUtil.getPrst(right.getTexture((Object) v)), "right tilt " + v);
         assertEquals(STPresetPatternVal.SM_GRID, XSSFChartUtil.getPrst(grid.getTexture((Object) v)),
                      "grid " + v);
      }
   }

   @Test
   @DisplayName("A16 the presets are the ones of ids 18 and 0, and stable across exports")
   void stable() {
      LinearTextureFrame first = modern(new LeftTiltTextureFrame());
      LinearTextureFrame second = modern(new LeftTiltTextureFrame());

      assertEquals(XSSFChartUtil.getPrst(18), XSSFChartUtil.getPrst(first.getTexture((Object) 40)));
      assertEquals(XSSFChartUtil.getPrst(0),
                   XSSFChartUtil.getPrst(modern(new RightTiltTextureFrame()).getTexture((Object) 40)));

      for(int i = 0; i < 20; i++) {
         assertEquals(XSSFChartUtil.getPrst(first.getTexture((Object) 40)),
                      XSSFChartUtil.getPrst(second.getTexture((Object) 40)));
      }
   }

   @Test
   @DisplayName("A16 Orientation: PLUS_MARKS DN_DIAG, RINGS LT_UP_DIAG, DIAMONDS OPEN_DMND, SQUARES_OPEN NAR_HORZ, CHECKER_SMALL DK_DN_DIAG")
   void orientation() {
      LinearTextureFrame frame = modern(new OrientationTextureFrame());
      double[] ratios = { 0, 0.25, 0.5, 0.75, 1 };
      STPresetPatternVal.Enum[] expected = {
         STPresetPatternVal.DN_DIAG, STPresetPatternVal.LT_UP_DIAG,
         STPresetPatternVal.OPEN_DMND, STPresetPatternVal.NAR_HORZ,
         STPresetPatternVal.DK_DN_DIAG };

      for(int i = 0; i < ratios.length; i++) {
         assertEquals(expected[i], XSSFChartUtil.getPrst(frame.getTexture((Object) (100 * ratios[i]))),
                      "index " + i);
      }
   }

   @Test
   @DisplayName("A16 Categorical and Static textures are unchanged: the preset of their id")
   void categoricalAndStaticUnchanged() {
      assertEquals(XSSFChartUtil.getPrst(3), XSSFChartUtil.getPrst(GTexture.PATTERN_3));
      assertEquals(XSSFChartUtil.getPrst(3),
                   XSSFChartUtil.getPrst(GTexture.modernOf(GTexture.PATTERN_3)));
      assertEquals(XSSFChartUtil.getPrst(12), XSSFChartUtil.getPrst(GTexture.PATTERN_12));

      StaticTextureFrame frame = new StaticTextureFrame(GTexture.PATTERN_9);
      frame.setModernPatterns(true);
      assertEquals(XSSFChartUtil.getPrst(9), XSSFChartUtil.getPrst(frame.getTexture((Object) 1)));
   }

   @Test
   @DisplayName("A16 a classic Linear texture has no preset here: the exporter keeps its random pick")
   void classicLinearHasNoPreset() {
      LinearTextureFrame classic = new GridTextureFrame();
      classic.setScale(new LinearScale(0, 100));

      assertNull(XSSFChartUtil.getPrst(classic.getTexture((Object) 40)));
      assertNull(XSSFChartUtil.getPrst((GTexture) null));
   }
}
