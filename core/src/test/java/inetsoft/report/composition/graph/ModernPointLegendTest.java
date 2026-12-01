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

import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.guide.legend.*;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Dimension2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A marked point chart keys its translucent points with solid legend symbols. A classic point
 * chart, and other marked types, keep the legend at the element's alpha.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ModernPointLegendTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void aMarkedPointChartDrawsSolidSwatches() {
      for(VizMark mark : VizMark.values()) {
         for(int type : new int[] { GraphTypes.CHART_POINT, GraphTypes.CHART_POINT_STACK }) {
            assertEquals(List.of(255, 255), symbolAlphas(type, mark, new ChartDescriptor(), null),
                         mark + " type " + type);
         }
      }
   }

   @Test
   void anAuthorsAlphaOnAMarkedPointChartKeepsTheSwatchesSolid() {
      assertEquals(List.of(255, 255),
                   symbolAlphas(GraphTypes.CHART_POINT, VizMark.MODERN_LIGHT, authored(0.5), null));
   }

   @Test
   void aMarkedPointChartsSizeLegendIsSolid() {
      List<Integer> alphas = symbolAlphas(GraphTypes.CHART_POINT, VizMark.MODERN_DARK,
                                          new ChartDescriptor(), Aesthetic.SIZE);

      assertTrue(alphas.size() > 2, "premise: colour and size symbols " + alphas);
      alphas.forEach(alpha -> assertEquals(255, alpha, alphas.toString()));
   }

   @Test
   void aMarkedPointChartsColourBandIsSolid() {
      assertEquals(255, bandAlpha(VizMark.MODERN_LIGHT));
   }

   @Test
   void aClassicPointChartKeepsTheElementsAlpha() {
      // the point's own 0.8
      assertEquals(List.of(204, 204),
                   symbolAlphas(GraphTypes.CHART_POINT, null, new ChartDescriptor(), null));
      // an author's alpha
      assertEquals(List.of(128, 128),
                   symbolAlphas(GraphTypes.CHART_POINT, null, authored(0.5), null));
      symbolAlphas(GraphTypes.CHART_POINT, null, new ChartDescriptor(), Aesthetic.SIZE)
         .forEach(alpha -> assertEquals(204, alpha));
      assertEquals(204, bandAlpha(null));
   }

   @Test
   void otherMarkedTypesKeepTheElementsAlpha() {
      // a plain area's own 0.8
      assertEquals(List.of(204, 204),
                   symbolAlphas(GraphTypes.CHART_AREA, VizMark.MODERN_LIGHT, new ChartDescriptor(),
                                null));
      // an author's alpha on bars
      assertEquals(List.of(128, 128),
                   symbolAlphas(GraphTypes.CHART_BAR, VizMark.MODERN_LIGHT, authored(0.5), null));
   }

   @Test
   void aMarkedPointChartSetsTheOpaqueLegend() {
      for(VizMark mark : VizMark.values()) {
         for(int type : new int[] { GraphTypes.CHART_POINT, GraphTypes.CHART_POINT_STACK }) {
            assertTrue(generator(type, mark, new ChartDescriptor(), null).createEGraph()
                          .isLegendOpaque(), mark + " type " + type);
         }
      }
   }

   @Test
   void aClassicPointChartAndOtherMarkedTypesDoNot() {
      assertFalse(generator(GraphTypes.CHART_POINT, null, new ChartDescriptor(), null)
                     .createEGraph().isLegendOpaque());

      for(int type : new int[] { GraphTypes.CHART_BAR, GraphTypes.CHART_LINE,
                                 GraphTypes.CHART_AREA })
      {
         assertFalse(generator(type, VizMark.MODERN_LIGHT, new ChartDescriptor(), null)
                        .createEGraph().isLegendOpaque(), "type " + type);
      }
   }

   @Test
   void aMarkedMultiStyleChartWithAPointMeasureDrawsSolidSwatches() {
      List<Integer> alphas = alphas(multiStyle(VizMark.MODERN_LIGHT, GraphTypes.CHART_POINT));

      assertFalse(alphas.isEmpty(), "premise: swatches");
      alphas.forEach(alpha -> assertEquals(255, alpha, alphas.toString()));
      assertTrue(alphas(multiStyle(null, GraphTypes.CHART_POINT)).contains(204),
                 "premise: a classic point measure keys at the point's alpha");
   }

   @Test
   void aMarkedMultiStyleChartWithoutAPointMeasureDoesNotSetTheOpaqueLegend() {
      assertFalse(multiStyle(VizMark.MODERN_LIGHT, GraphTypes.CHART_LINE).createEGraph()
                     .isLegendOpaque());
   }

   private enum Aesthetic { SIZE, COLOR }

   private static ChartDescriptor authored(double alpha) {
      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setAlpha(alpha);
      return desc;
   }

   // the alpha of every legend symbol; Series on colour, plus Sum(Yr) on the extra aesthetic
   private static List<Integer> symbolAlphas(int chartType, VizMark mark, ChartDescriptor desc,
                                             Aesthetic extra)
   {
      return alphas(generator(chartType, mark, desc, extra));
   }

   private static List<Integer> alphas(GraphGenerator gen) {
      LegendGroup group = plot(gen);
      List<Integer> alphas = new ArrayList<>();

      for(int i = 0; i < group.getLegendCount(); i++) {
         Legend legend = group.getLegend(i);

         for(int j = 0; j < legend.getVisualCount(); j++) {
            if(legend.getVisual(j) instanceof LegendItem item) {
               assertNotNull(item.getSymbolColor(), "premise: a symbol colour");
               alphas.add(item.getSymbolColor().getAlpha());
            }
         }
      }

      return alphas;
   }

   // the alpha the band paints at its middle, Sum(Yr) on colour
   private static int bandAlpha(VizMark mark) {
      LegendGroup group = plot(generator(GraphTypes.CHART_POINT, mark, new ChartDescriptor(),
                                         Aesthetic.COLOR));
      ColorLegendBand band = null;

      for(int i = 0; i < group.getLegendCount(); i++) {
         Legend legend = group.getLegend(i);

         for(int j = 0; j < legend.getVisualCount(); j++) {
            if(legend.getVisual(j) instanceof ColorLegendBand band0) {
               band = band0;
            }
         }
      }

      assertNotNull(band, "premise: a colour band");
      Point2D pos = band.getPosition();
      Dimension2D size = band.getSize();
      int x = (int) Math.round(pos.getX() + size.getWidth() / 2);
      int y = (int) Math.round(pos.getY() + size.getHeight() / 2);
      BufferedImage image = new BufferedImage(x + 50, y + 50, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();

      try {
         band.paint(g);
      }
      finally {
         g.dispose();
      }

      return new Color(image.getRGB(x, y), true).getAlpha();
   }

   private static LegendGroup plot(GraphGenerator gen) {
      VGraph vgraph = Plotter.getPlotter(gen.createEGraph())
         .plotAndLayout(gen.getData(), 0, 0, 600, 400);
      LegendGroup group = vgraph.getLegendGroup();
      assertNotNull(group, "premise: a legend");
      return group;
   }

   // Region on X, Sum(Score) on Y
   private static GraphGenerator generator(int chartType, VizMark mark, ChartDescriptor desc,
                                           Aesthetic extra)
   {
      VSChartDimensionRef region = dim("Region");
      VSChartAggregateRef score = agg("Score");
      VSChartAggregateRef yr = agg("Yr");
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(chartType);
      cinfo.setRTChartType(chartType);
      cinfo.addXField(region);
      cinfo.addYField(score);

      if(extra == Aesthetic.COLOR) {
         VSAestheticRef color = aesthetic(yr, new GradientColorFrameWrapper());
         cinfo.setColorField(color);
      }
      else {
         VSChartDimensionRef series = dim("Series");
         cinfo.setColorField(aesthetic(series, new CategoricalColorFrameWrapper()));

         if(extra == Aesthetic.SIZE) {
            cinfo.setSizeField(aesthetic(yr, new LinearSizeFrameWrapper()));
         }
      }

      cinfo.updateChartType(false);
      return generator(cinfo, mark, desc, score, yr);
   }

   // Sum(Score) as bars and Sum(Yr) as the given type, with Series on Sum(Yr)'s colour
   private static GraphGenerator multiStyle(VizMark mark, int secondType) {
      VSChartAggregateRef score = agg("Score");
      VSChartAggregateRef yr = agg("Yr");
      score.setChartType(GraphTypes.CHART_BAR);
      score.setRTChartType(GraphTypes.CHART_BAR);
      yr.setChartType(secondType);
      yr.setRTChartType(secondType);
      yr.setColorField(aesthetic(dim("Series"), new CategoricalColorFrameWrapper()));
      VSChartDimensionRef region = dim("Region");
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setMultiStyles(true);
      cinfo.addXField(region);
      cinfo.addYField(score);
      cinfo.addYField(yr);
      cinfo.setRTXFields(new ChartRef[] { region });
      cinfo.setRTYFields(new ChartRef[] { score, yr });
      assertTrue(cinfo.isMultiStyles(), "premise: a multi-style chart");
      return generator(cinfo, mark, new ChartDescriptor(), score, yr);
   }

   private static GraphGenerator generator(VSChartInfo cinfo, VizMark mark, ChartDescriptor desc,
                                           VSChartAggregateRef score, VSChartAggregateRef yr)
   {
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(desc);
      assemblyInfo.setVizMark(mark);
      assemblyInfo.setViewsheet(new Viewsheet());
      Object[][] rows = {
         { "Region", "Series", GraphUtil.getName(score), GraphUtil.getName(yr) },
         { "A", "S1", 10.0, 1.0 },
         { "B", "S1", 20.0, 2.0 },
         { "A", "S2", 30.0, 3.0 },
         { "B", "S2", 40.0, 4.0 } };
      return GraphGenerator.getGenerator(assemblyInfo, null, new DefaultDataSet(rows),
                                         new VariableTable(), null, XSourceInfo.NONE, null);
   }

   private static VSAestheticRef aesthetic(VSDataRef ref, VisualFrameWrapper wrapper) {
      VSAestheticRef aref = new VSAestheticRef();
      aref.setDataRef(ref);
      aref.setRTDataRef(ref);
      aref.setVisualFrameWrapper(wrapper);
      return aref;
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef agg(String name) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      BaseField field = new BaseField(name);
      field.setDataType(XSchema.DOUBLE);
      agg.setDataRef(field);
      agg.setFormulaValue("Sum");
      return agg;
   }
}
