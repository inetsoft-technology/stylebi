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
import inetsoft.graph.aesthetic.ColorFrame;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.PointElement;
import inetsoft.graph.EGraph;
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

   // ---- the swatch cases Bug #83033 left open (Bug #83163); stylebi#9231 pinned the solid swatch
   // of a Series-coloured point chart, its band and its size legend ----

   // a point chart with a Shape field and no Color field is a plain point: the dots are opaque and
   // so are the shape legend's symbols, in the dots' colour
   @Test
   void aPlainPointsLegendSwatchIsOpaqueAndEqualsTheDot() {
      Built b = built(GraphTypes.CHART_POINT, VizMark.MODERN_LIGHT, Aesthetic.SHAPE);
      PointElement elem = b.firstPoint();
      assertNull(elem.getHint(GraphElement.HINT_ALPHA), "premise: an opaque dot");
      Color dot = ((ColorFrame) elem.getColorFrame()).getColor(b.data, elem.getVar(0), 0);
      List<Color> swatches = swatches(b);

      assertFalse(swatches.isEmpty(), "premise: shape swatches");

      for(Color swatch : swatches) {
         assertEquals(255, swatch.getAlpha(), "alpha " + swatches);
         assertEquals(dot.getRGB() & 0xFFFFFF, swatch.getRGB() & 0xFFFFFF, "colour " + swatches);
      }
   }

   // a field-coloured point's dots stay at 0.8; its swatch has the dot's colour, and (stylebi#9231)
   // is solid
   @Test
   void aFieldColouredPointsLegendSwatchEqualsItsDotsInColour() {
      Built b = built(GraphTypes.CHART_POINT, VizMark.MODERN_LIGHT, null);
      PointElement elem = b.firstPoint();
      assertEquals(0.8, ((Number) elem.getHint(GraphElement.HINT_ALPHA)).doubleValue(), 1e-9);
      ColorFrame frame = (ColorFrame) elem.getColorFrame();
      List<Color> swatches = swatches(b);

      assertEquals(2, swatches.size(), "premise: a swatch per series");

      for(Color swatch : swatches) {
         assertEquals(255, swatch.getAlpha(), "alpha " + swatches);
      }

      List<Integer> dots = new ArrayList<>();

      for(int row = 0; row < b.data.getRowCount(); row++) {
         dots.add(frame.getColor(b.data, elem.getVar(0), row).getRGB() & 0xFFFFFF);
      }

      for(Color swatch : swatches) {
         assertTrue(dots.contains(swatch.getRGB() & 0xFFFFFF), "swatch " + swatch + " dots " + dots);
      }
   }

   // a bar and a point of one Series colour key one swatch per series; Legend.findElement takes the
   // last element that shares the frame, and that swatch is solid in the marked chart. Recorded
   // for Bug #83163: classic draws it solid too (the element it follows is the bar, whose alpha is
   // 1), so a marked bar plus point chart keeps the swatch it had
   @Test
   void aSwatchSharedByABarAndAPointIsSolid() {
      GraphGenerator gen = sharedBarPoint(VizMark.MODERN_LIGHT);
      EGraph graph = gen.createEGraph();
      assertTrue(graph.isLegendOpaque(), "premise: a point element sets the opaque legend");
      List<Color> swatches = swatches(new Built(graph, gen.getData()));

      assertEquals(2, swatches.size(), "premise: one swatch per series");
      swatches.forEach(swatch -> assertEquals(255, swatch.getAlpha(), swatches.toString()));

      GraphGenerator classic = sharedBarPoint(null);
      List<Color> old = swatches(new Built(classic.createEGraph(), classic.getData()));
      assertEquals(2, old.size(), "premise: one classic swatch per series");
      old.forEach(swatch -> assertEquals(255, swatch.getAlpha(), old.toString()));
   }

   private enum Aesthetic { SIZE, COLOR, SHAPE }

   private record Built(EGraph graph, DataSet data) {
      PointElement firstPoint() {
         for(int i = 0; i < graph.getElementCount(); i++) {
            if(graph.getElement(i) instanceof PointElement point) {
               return point;
            }
         }

         return fail("premise: a point element");
      }
   }

   private static Built built(int chartType, VizMark mark, Aesthetic extra) {
      GraphGenerator gen = generator(chartType, mark, new ChartDescriptor(), extra);
      return new Built(gen.createEGraph(), gen.getData());
   }

   // the colour every legend item paints: a colour item takes its frame's colour for its value at
   // the item's alpha, a shape item its symbol colour
   private static List<Color> swatches(Built b) {
      LegendGroup group = Plotter.getPlotter(b.graph).plotAndLayout(b.data, 0, 0, 600, 400)
         .getLegendGroup();
      assertNotNull(group, "premise: a legend");
      List<Color> colors = new ArrayList<>();

      for(int i = 0; i < group.getLegendCount(); i++) {
         Legend legend = group.getLegend(i);

         for(int j = 0; j < legend.getVisualCount(); j++) {
            if(legend.getVisual(j) instanceof ColorLegendItem item) {
               Color color = ((ColorFrame) item.getVisualFrame()).getColor(item.getValue());
               colors.add(new Color(color.getRed(), color.getGreen(), color.getBlue(),
                                    item.getSymbolColor().getAlpha()));
            }
            else if(legend.getVisual(j) instanceof LegendItem item) {
               colors.add(item.getSymbolColor());
            }
         }
      }

      return colors;
   }

   // Sum(Score) as bars and Sum(Yr) as points, both coloured by Series
   private static GraphGenerator sharedBarPoint(VizMark mark) {
      VSChartAggregateRef score = agg("Score");
      VSChartAggregateRef yr = agg("Yr");
      score.setChartType(GraphTypes.CHART_BAR);
      score.setRTChartType(GraphTypes.CHART_BAR);
      yr.setChartType(GraphTypes.CHART_POINT);
      yr.setRTChartType(GraphTypes.CHART_POINT);
      score.setColorField(aesthetic(dim("Series"), new CategoricalColorFrameWrapper()));
      yr.setColorField(aesthetic(dim("Series"), new CategoricalColorFrameWrapper()));
      VSChartDimensionRef region = dim("Region");
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setMultiStyles(true);
      cinfo.addXField(region);
      cinfo.addYField(score);
      cinfo.addYField(yr);
      cinfo.setRTXFields(new ChartRef[] { region });
      cinfo.setRTYFields(new ChartRef[] { score, yr });
      return generator(cinfo, mark, new ChartDescriptor(), score, yr);
   }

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

         // a Shape field with no Color field is a plain point
         if(extra == Aesthetic.SHAPE) {
            cinfo.setShapeField(aesthetic(series, new CategoricalShapeFrameWrapper()));
         }
         else {
            cinfo.setColorField(aesthetic(series, new CategoricalColorFrameWrapper()));
         }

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
