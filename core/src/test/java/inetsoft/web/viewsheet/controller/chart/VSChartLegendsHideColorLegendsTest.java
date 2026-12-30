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
package inetsoft.web.viewsheet.controller.chart;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.uql.viewsheet.VSDimensionRef;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VSChartLegendsHideColorLegendsTest {
   @Test
   void shapeAndSizeLegendsStayVisibleAndUnstamped() {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      LegendsDescriptor legends = info.getChartDescriptor().getLegendsDescriptor();
      legends.getColorLegendDescriptor().setVisible(true);
      legends.getShapeLegendDescriptor().setVisible(true);
      legends.getSizeLegendDescriptor().setVisible(true);
      boolean shapeUser = legends.getShapeLegendDescriptor().isUserVisible();
      boolean sizeUser = legends.getSizeLegendDescriptor().isUserVisible();

      VSChartLegendsVisibilityService.hideColorLegends(info, List.of());

      assertFalse(legends.getColorLegendDescriptor().isVisible());
      assertTrue(legends.getShapeLegendDescriptor().isVisible());
      assertTrue(legends.getSizeLegendDescriptor().isVisible());
      assertEquals(shapeUser, legends.getShapeLegendDescriptor().isUserVisible());
      assertEquals(sizeUser, legends.getSizeLegendDescriptor().isUserVisible());
   }

   @Test
   void everyAggregatesColourLegendIsHiddenAndItsShapeLegendIsNot() {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      VSChartInfo chart = new VSChartInfo();
      chart.setMultiStyles(true);
      VSChartAggregateRef first = aggregate("Total");
      VSChartAggregateRef second = aggregate("Paid");
      chart.addYField(first);
      chart.addYField(second);
      info.setVSChartInfo(chart);
      assertTrue(chart.isMultiAesthetic(), "premise: each aggregate has its own legends");
      LegendDescriptor[] colors = { first.getColorField().getLegendDescriptor(),
                                    second.getColorField().getLegendDescriptor() };
      LegendDescriptor[] shapes = { first.getShapeField().getLegendDescriptor(),
                                    second.getShapeField().getLegendDescriptor() };

      for(LegendDescriptor d : colors) {
         d.setVisible(true);
      }

      for(LegendDescriptor d : shapes) {
         d.setVisible(true);
      }

      VSChartLegendsVisibilityService.hideColorLegends(info, List.of());

      for(LegendDescriptor d : colors) {
         assertFalse(d.isVisible());
         assertTrue(d.isUserVisible());
      }

      for(LegendDescriptor d : shapes) {
         assertTrue(d.isVisible());
         assertFalse(d.isUserVisible());
      }
   }

   @Test
   void aChartWithoutBindingInfoIsLeftAlone() {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(null);

      assertDoesNotThrow(() -> VSChartLegendsVisibilityService.hideColorLegends(info, List.of()));
   }

   private static VSDimensionRef dimension(String name) {
      VSDimensionRef ref = new VSDimensionRef();
      ref.setDataRef(new BaseField(name));
      return ref;
   }

   private static VSChartAggregateRef aggregate(String name) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setDataRef(new BaseField(name));
      VSAestheticRef color = new VSAestheticRef();
      color.setDataRef(dimension(name + "Color"));
      ref.setColorField(color);
      VSAestheticRef shape = new VSAestheticRef();
      shape.setDataRef(dimension(name + "Shape"));
      ref.setShapeField(shape);
      return ref;
   }
}
