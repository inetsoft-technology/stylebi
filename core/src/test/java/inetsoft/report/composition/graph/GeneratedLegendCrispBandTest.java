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
package inetsoft.report.composition.graph;

import inetsoft.graph.EGraph;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.aesthetic.LinearColorFrame;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.guide.legend.ColorLegendBand;
import inetsoft.graph.guide.legend.Legend;
import inetsoft.graph.guide.legend.LegendGroup;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.GradientColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A modern chart paints its colour legend band without antialiasing, so the band reads its own
 * alpha even when its x falls on a half pixel; a classic chart keeps today's band.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GeneratedLegendCrispBandTest {
   @Test
   void aModernLightChartSetsTheFlag() {
      assertTrue(generate(GraphTypes.CHART_BAR, VizMark.MODERN_LIGHT).createEGraph()
                    .isLegendCrispBand());
   }

   @Test
   void aModernDarkChartSetsTheFlag() {
      assertTrue(generate(GraphTypes.CHART_BAR, VizMark.MODERN_DARK).createEGraph()
                    .isLegendCrispBand());
   }

   @Test
   void aModernFilledRadarSetsTheFlag() {
      assertTrue(generate(GraphTypes.CHART_FILL_RADAR, VizMark.MODERN_LIGHT).createEGraph()
                    .isLegendCrispBand());
   }

   @Test
   void aClassicChartLeavesTheFlagOff() {
      assertFalse(generate(GraphTypes.CHART_BAR, null).createEGraph().isLegendCrispBand());
      assertFalse(generate(GraphTypes.CHART_FILL_RADAR, null).createEGraph().isLegendCrispBand());
   }

   @Test
   void aModernBandOnAHalfPixelIsOpaque() {
      assertEquals(0, showThrough(generate(GraphTypes.CHART_BAR, VizMark.MODERN_LIGHT)));
   }

   @Test
   void aClassicBandOnAHalfPixelKeepsTodaysBlend() {
      // a quarter of the background shows through: about 64 of 255
      assertEquals(64, showThrough(generate(GraphTypes.CHART_BAR, null)), 3);
   }

   /**
    * The most any band pixel changes between a white and a black background, with the generated
    * band painted from a half pixel with antialiasing on. An opaque pixel doesn't change.
    */
   private static int showThrough(GraphGenerator gen) {
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, 600, 400);
      ColorLegendBand band = band(vgraph.getLegendGroup());
      Rectangle2D bounds = band.getBounds();
      BufferedImage onWhite = paint(band, Color.WHITE);
      BufferedImage onBlack = paint(band, Color.BLACK);
      // the band fills from 5px below its y, painted from (10.5, 20) in the image
      int row = 20 + (int) (bounds.getHeight() / 2);
      int max = 0;

      for(int x = 12; x < 10 + (int) bounds.getWidth() - 1; x++) {
         Color white = new Color(onWhite.getRGB(x, row));
         Color black = new Color(onBlack.getRGB(x, row));
         max = Math.max(max, Math.abs(white.getRed() - black.getRed()));
         max = Math.max(max, Math.abs(white.getGreen() - black.getGreen()));
         max = Math.max(max, Math.abs(white.getBlue() - black.getBlue()));
      }

      return max;
   }

   private static BufferedImage paint(ColorLegendBand band, Color bg) {
      Rectangle2D bounds = band.getBounds();
      BufferedImage image = new BufferedImage(300, 80, BufferedImage.TYPE_INT_RGB);
      Graphics2D g = image.createGraphics();
      g.setColor(bg);
      g.fillRect(0, 0, 300, 80);
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.translate(10.5 - bounds.getX(), 25 - bounds.getY());
      band.paint(g);
      g.dispose();
      return image;
   }

   private static ColorLegendBand band(LegendGroup group) {
      assertNotNull(group, "premise: the chart has a legend");

      for(int i = 0; i < group.getLegendCount(); i++) {
         Legend legend = group.getLegend(i);

         if(legend.getVisualFrame() instanceof LinearColorFrame) {
            for(int j = 0; j < legend.getVisualCount(); j++) {
               if(legend.getVisual(j) instanceof ColorLegendBand band) {
                  return band;
               }
            }
         }
      }

      return fail("premise: a colour band legend");
   }

   // a chart of the type with Sum(Score) on Y and Sum(Amount) on Color
   private static GraphGenerator generate(int type, VizMark mark) {
      VSChartDimensionRef region = new VSChartDimensionRef(new BaseField("Region"));
      region.setGroupColumnValue("Region");
      VSChartAggregateRef score = aggregate("Score");
      VSChartAggregateRef amount = aggregate("Amount");
      VSAestheticRef aref = new VSAestheticRef();
      aref.setDataRef(amount);
      aref.setRTDataRef(amount);
      aref.setVisualFrameWrapper(new GradientColorFrameWrapper());
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(type);
      cinfo.setRTChartType(type);
      cinfo.addXField(region);
      cinfo.addYField(score);
      cinfo.setColorField(aref);
      cinfo.updateChartType(false);
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(mark);
      assemblyInfo.setViewsheet(new Viewsheet());

      DefaultDataSet data = new DefaultDataSet(new Object[][] {
         { "Region", GraphUtil.getName(score), GraphUtil.getName(amount) },
         { "A", 10.0, 5.0 }, { "B", 20.0, 9.0 }, { "C", 30.0, 2.0 } });
      return GraphGenerator.getGenerator(
         assemblyInfo, null, data, new VariableTable(), null, XSourceInfo.NONE, null);
   }

   private static VSChartAggregateRef aggregate(String column) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setDataRef(new BaseField(column));
      ref.setFormulaValue("Sum");
      return ref;
   }
}
