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
package inetsoft.report.composition.region;

import inetsoft.graph.VGraph;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.guide.axis.DefaultAxis;
import inetsoft.graph.guide.axis.VDimensionLabel;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Empty and null categorical axis labels must produce a selectable region (83158).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome
@Tag("core")
class DimensionLabelAreaBlankTest {
   @Test
   @DisplayName("empty and null ticks get a region with distinct values, like text ticks")
   void blankTicksHaveRegions() {
      CategoricalScale scale = new CategoricalScale("Cat");
      scale.init(new Object[] { "abc", "", null, "xyz" });
      DefaultAxis axis = new DefaultAxis(scale, new VGraph(new RectCoord()));
      axis.setLength(1000);
      axis.setScreenTransform(new AffineTransform());
      axis.setAxisSize(40);
      axis.layout(new Rectangle2D.Double(-300, -300, 1600, 1600));

      VLabel[] labels = axis.getLabels();
      String[] expected = { "abc", "", "__null__", "xyz" };

      for(int i = 0; i < labels.length; i++) {
         DimensionLabelArea area = new DimensionLabelArea(
            axis, (VDimensionLabel) labels[i], false, new AffineTransform(),
            new IndexedSet<String>(), null, null);
         assertEquals(expected[i], area.getValue(), "value " + i);
         assertEquals(1, area.getRegions().length, "regions " + i);
         assertFalse(area.getRegions()[0].getBounds().isEmpty(), "region bounds " + i);
      }
   }
}
