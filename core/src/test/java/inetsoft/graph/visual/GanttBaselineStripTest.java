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
package inetsoft.graph.visual;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The Gantt baseline strip's size, fit and color rules.
 */
@Tag("core")
class GanttBaselineStripTest {
   @Test
   void testHeightIsThirtyPercentClamped() {
      assertEquals(3, GanttBaselineStrip.stripHeight(10), 1e-9);
      assertEquals(6, GanttBaselineStrip.stripHeight(20), 1e-9);
      assertEquals(8, GanttBaselineStrip.stripHeight(40), 1e-9);
      assertEquals(8, GanttBaselineStrip.stripHeight(100), 1e-9);
      assertEquals(3, GanttBaselineStrip.stripHeight(2), 1e-9);
   }

   @Test
   void testFitHidesWhenNoRoom() {
      // a bar that fills its lane leaves no room
      assertEquals(0, GanttBaselineStrip.fit(20, 20), 1e-9);
      // 10 px free below a 20 px bar, the strip needs 2 + 6
      assertEquals(0, GanttBaselineStrip.fit(20, 34), 1e-9);
      assertEquals(6, GanttBaselineStrip.fit(20, 36), 1e-9);
      // the default bar is half the lane
      assertEquals(6, GanttBaselineStrip.fit(20, 40), 1e-9);
      assertEquals(3, GanttBaselineStrip.fit(10, 20), 1e-9);
      assertEquals(0, GanttBaselineStrip.fit(4, 8), 1e-9);
   }

   @Test
   void testShapeRadiusCappedByStripHeight() {
      Rectangle2D strip = new Rectangle2D.Double(10, 20, 100, 8);

      assertEquals(strip, GanttBaselineStrip.shape(strip, 0), "a square bar, a square strip");

      RoundRectangle2D small = (RoundRectangle2D) GanttBaselineStrip.shape(strip, 2);
      assertEquals(strip, small.getBounds2D());
      assertEquals(4, small.getArcWidth(), 1e-9, "the bar's 2 px radius");
      assertEquals(4, small.getArcHeight(), 1e-9);

      // a bar's 16 px radius is capped at half the strip height
      RoundRectangle2D capped = (RoundRectangle2D) GanttBaselineStrip.shape(strip, 16);
      assertEquals(8, capped.getArcWidth(), 1e-9);
      assertEquals(8, capped.getArcHeight(), 1e-9);
   }

   @Test
   void testColorModes() {
      Color bar = new Color(0x2E6FD8);
      Color fixed = new Color(0xC0306A);

      assertEquals(fixed, GanttBaselineStrip.color(fixed, false, bar));
      assertEquals(GanttBaselineStrip.DEFAULT_COLOR, GanttBaselineStrip.color(null, false, bar));
      assertEquals(BarVO.progressTint(bar), GanttBaselineStrip.color(fixed, true, bar));
      assertEquals(BarVO.progressTint(bar), GanttBaselineStrip.color(null, true, bar));
      // a strip-only row has no bar color: the fixed color in both modes
      assertEquals(fixed, GanttBaselineStrip.color(fixed, true, null));
      assertEquals(GanttBaselineStrip.DEFAULT_COLOR, GanttBaselineStrip.color(null, true, null));
   }

   @Test
   void testDefaultColorMatchesPortal() {
      // the binding pane's color picker (chart-high-low-pane.component.ts) shows "#999999"
      // for the default; keep the two in step
      assertEquals(0x999999, GanttBaselineStrip.DEFAULT_COLOR.getRGB() & 0xFFFFFF);
   }
}
