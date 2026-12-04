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

import inetsoft.graph.*;
import inetsoft.graph.coord.PolarCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.guide.axis.Axis;
import inetsoft.graph.guide.axis.DefaultAxis;
import inetsoft.graph.guide.axis.GridLine;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.GradientColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * A modern chart moves its horizontal and vertical grid lines and its zero line onto device pixel
 * centres when its plot is drawn as vector graphics; a classic chart keeps them where they are.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GeneratedGridLineSnapTest {
   @Test
   void aModernLightChartSetsTheFlag() {
      assertTrue(generate(GraphTypes.CHART_BAR, VizMark.MODERN_LIGHT, false, false).createEGraph()
                    .isGridLineSnap());
   }

   @Test
   void aModernDarkChartWithALegendSetsTheFlag() {
      assertTrue(generate(GraphTypes.CHART_BAR, VizMark.MODERN_DARK, false, true).createEGraph()
                    .isGridLineSnap());
   }

   @Test
   void aModernRadarSetsTheFlag() {
      // the grid line itself leaves polar lines alone
      assertTrue(generate(GraphTypes.CHART_RADAR, VizMark.MODERN_LIGHT, false, false)
                    .createEGraph().isGridLineSnap());
   }

   @Test
   void aClassicChartLeavesTheFlagOff() {
      assertFalse(generate(GraphTypes.CHART_BAR, null, false, false).createEGraph()
                     .isGridLineSnap());
      assertFalse(generate(GraphTypes.CHART_BAR, null, false, true).createEGraph()
                     .isGridLineSnap());
   }

   @Test
   void aModernPlotDrawsItsHorizontalLinesOnPixelCentres() {
      List<Drawn> lines = paintOnSvg(GraphTypes.CHART_BAR, VizMark.MODERN_LIGHT, false);

      assertTrue(lines.stream().anyMatch(Drawn::zero), "premise: a zero line");
      assertTrue(lines.stream().anyMatch(d -> d.horizontal() && !onCentre(d.painted().getY())),
                 "premise: a horizontal line off a pixel centre");

      for(Drawn d : lines) {
         if(d.horizontal()) {
            assertTrue(onCentre(d.drawn().getY()), d.toString());
            assertEquals(d.painted().getY(), d.drawn().getY(), 0.5 + 1e-9, d.toString());
            assertEquals(0, d.drawn().getHeight(), 1e-9, d.toString());
            assertEquals(d.painted().getX(), d.drawn().getX(), 1e-6, d.toString());
            assertEquals(d.painted().getWidth(), d.drawn().getWidth(), 1e-6, d.toString());
         }
      }
   }

   @Test
   void aModernHorizontalBarDrawsItsVerticalLinesOnPixelCentres() {
      List<Drawn> lines = paintOnSvg(GraphTypes.CHART_BAR, VizMark.MODERN_LIGHT, true);

      assertTrue(lines.stream().anyMatch(d -> d.vertical() && !onCentre(d.painted().getX())),
                 "premise: a vertical line off a pixel centre");

      for(Drawn d : lines) {
         if(d.vertical()) {
            assertTrue(onCentre(d.drawn().getX()), d.toString());
            assertEquals(d.painted().getX(), d.drawn().getX(), 0.5 + 1e-9, d.toString());
            assertEquals(0, d.drawn().getWidth(), 1e-9, d.toString());
            assertEquals(d.painted().getY(), d.drawn().getY(), 1e-6, d.toString());
            assertEquals(d.painted().getHeight(), d.drawn().getHeight(), 1e-6, d.toString());
         }
      }
   }

   @Test
   void aClassicPlotKeepsItsLines() {
      for(boolean inverted : new boolean[] { false, true }) {
         List<Drawn> lines = paintOnSvg(GraphTypes.CHART_BAR, null, inverted);

         assertTrue(lines.stream().anyMatch(d -> d.horizontal() && !onCentre(d.painted().getY()) ||
                                                 d.vertical() && !onCentre(d.painted().getX())),
                    "premise: a line off a pixel centre");

         for(Drawn d : lines) {
            assertEquals(d.painted().getMinX(), d.drawn().getMinX(), 1e-6, d.toString());
            assertEquals(d.painted().getMinY(), d.drawn().getMinY(), 1e-6, d.toString());
            assertEquals(d.painted().getMaxX(), d.drawn().getMaxX(), 1e-6, d.toString());
            assertEquals(d.painted().getMaxY(), d.drawn().getMaxY(), 1e-6, d.toString());
         }
      }
   }

   @Test
   void aModernPlotMarksItsGridAndZeroLinesForTheBrowser() {
      for(boolean inverted : new boolean[] { false, true }) {
         List<Drawn> lines = paintOnSvg(GraphTypes.CHART_BAR, VizMark.MODERN_LIGHT, inverted);

         assertTrue(lines.stream().anyMatch(Drawn::zero), "premise: a zero line");
         assertTrue(lines.stream().anyMatch(d -> !d.zero()), "premise: a grid line");

         for(Drawn d : lines) {
            assertEquals(GROUPED, d.events(), d.toString());
         }
      }
   }

   @Test
   void aClassicPlotLeavesItsLinesUnmarked() {
      for(boolean inverted : new boolean[] { false, true }) {
         List<Drawn> lines = paintOnSvg(GraphTypes.CHART_BAR, null, inverted);

         assertTrue(lines.stream().anyMatch(d -> d.horizontal() || d.vertical()),
                    "premise: a straight line");

         for(Drawn d : lines) {
            assertEquals(List.of("draw"), d.events(), d.toString());
         }
      }
   }

   @Test
   void aModernRadarLeavesItsWebUnmarked() {
      EGraph graph = radar().createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(radar().getData(), 0, 0, 400, 400);

      assertTrue(graph.isGridLineSnap(), "premise: the flag");
      assertInstanceOf(PolarCoord.class, vgraph.getCoordinate(), "premise: a web");

      List<Drawn> lines = paintOnSvg(radar(), 400, 400);

      assertTrue(lines.stream().anyMatch(d -> d.horizontal() || d.vertical()),
                 "premise: a straight web line");

      for(Drawn d : lines) {
         assertEquals(List.of("draw"), d.events(), d.toString());
      }
   }

   @Test
   void aModernPlotOnARasterLeavesItsLinesUnmarked() {
      GraphGenerator gen = generate(GraphTypes.CHART_BAR, VizMark.MODERN_LIGHT, false, false);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, 400, 300);
      List<GridLine> lines = gridLines(vgraph, new ArrayList<>());

      assertTrue(graph.isGridLineSnap(), "premise: the flag");

      try(MockedStatic<SVGSupport> svgStatic = mockStatic(SVGSupport.class)) {
         SVGSupport support = mock(SVGSupport.class);
         when(support.isSVGGraphics(any())).thenReturn(false);
         svgStatic.when(SVGSupport::getInstance).thenReturn(support);
         svgStatic.when(() -> SVGSupport.isSVGContext(any())).thenCallRealMethod();
         BufferedImage image = new BufferedImage(400, 300, BufferedImage.TYPE_INT_ARGB);
         Graphics2D g = image.createGraphics();
         g.transform(new AffineTransform(1, 0, 0, -1, 0.5, 299.5));

         try {
            for(GridLine line : lines) {
               line.paint(g);
            }
         }
         finally {
            g.dispose();
         }

         verify(support, never()).beginAnnotationGroup(any(), any(), any());
         verify(support, never()).endAnnotationGroup(any());
      }
   }

   // one draw inside one grid group
   private static final List<String> GROUPED = List.of("begin inetsoft-grid {}", "draw", "end");

   /**
    * A grid or zero line's device bounds as laid out and as drawn on the vector graphics, and the
    * drawing and grouping calls its paint made.
    */
   private record Drawn(GridLine line, boolean zero, Rectangle2D painted, Rectangle2D drawn,
                        List<String> events)
   {
      boolean horizontal() {
         return painted.getHeight() == 0 && painted.getWidth() > 0;
      }

      boolean vertical() {
         return painted.getWidth() == 0 && painted.getHeight() > 0;
      }

      @Override
      public String toString() {
         return (zero ? "zero line " : "grid line ") + painted + " drawn " + drawn;
      }
   }

   private static boolean onCentre(double v) {
      return Math.abs(v - Math.floor(v) - 0.5) < 1e-6;
   }

   // the lines of the chart at a few sizes, so some ticks fall off a pixel centre
   private static List<Drawn> paintOnSvg(int type, VizMark mark, boolean inverted) {
      List<Drawn> lines = new ArrayList<>();

      for(int d = 0; d < 4; d++) {
         lines.addAll(paintOnSvg(generate(type, mark, inverted, false, 400 + d, 300 + d),
                                 400 + d, 300 + d));
      }

      return lines;
   }

   // every grid, web and zero line of the plotted chart, painted on an SVG graphics
   private static List<Drawn> paintOnSvg(GraphGenerator gen, int width, int height) {
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, width, height);
      // a plot tile at 0,0: the half-pixel translate, then paintGraph's flip
      AffineTransform tile = new AffineTransform(1, 0, 0, -1, 0.5, height - 0.5);
      List<GridLine> zeros = new ArrayList<>();
      List<GridLine> lines = gridLines(vgraph, zeros);
      assertFalse(lines.isEmpty(), "premise: grid lines");
      List<Drawn> result = new ArrayList<>();
      List<String> events = new ArrayList<>();

      // the Batik support is not on the core test classpath
      try(MockedStatic<SVGSupport> svgStatic = mockStatic(SVGSupport.class)) {
         SVGSupport support = mock(SVGSupport.class);
         when(support.isSVGGraphics(any())).thenReturn(true);
         svgStatic.when(SVGSupport::getInstance).thenReturn(support);
         svgStatic.when(() -> SVGSupport.isSVGContext(any())).thenReturn(true);
         doAnswer(inv -> events.add("begin " + inv.getArgument(1) + " " + inv.getArgument(2)))
            .when(support).beginAnnotationGroup(any(), any(), any());
         doAnswer(inv -> events.add("end")).when(support).endAnnotationGroup(any());

         for(GridLine line : lines) {
            Graphics2D g = mock(Graphics2D.class);
            when(g.getTransform()).thenAnswer(inv -> new AffineTransform(tile));
            doAnswer(inv -> events.add("draw")).when(g).draw(any());
            events.clear();

            line.paint(g);

            ArgumentCaptor<Shape> shape = ArgumentCaptor.forClass(Shape.class);
            verify(g).draw(shape.capture());
            Shape laidOut = line.getAxis().getGridLineTransform()
               .createTransformedShape(line.getShape());
            result.add(new Drawn(line, zeros.contains(line),
                                 tile.createTransformedShape(laidOut).getBounds2D(),
                                 tile.createTransformedShape(shape.getValue()).getBounds2D(),
                                 List.copyOf(events)));
         }
      }

      return result;
   }

   // the grid lines of every axis, a polar chart's web lines, then the zero lines (added to zeros)
   private static List<GridLine> gridLines(VGraph vgraph, List<GridLine> zeros) {
      List<GridLine> lines = new ArrayList<>();

      for(Axis axis : vgraph.getCoordinate().getAxes(true)) {
         for(int i = 0; i < axis.getGridLineCount(); i++) {
            lines.add(axis.getGridLine(i));
         }

         if(axis instanceof DefaultAxis daxis && daxis.getZeroLine() != null) {
            zeros.add(daxis.getZeroLine());
         }
      }

      if(vgraph.getCoordinate() instanceof PolarCoord polar) {
         lines.addAll(polar.getWebLines());
      }

      lines.addAll(zeros);
      return lines;
   }

   // Sum(Quantity), with a negative value, by State; Sum(Amount) on Color for a legend
   private static GraphGenerator generate(int type, VizMark mark, boolean inverted,
                                          boolean legend)
   {
      return generate(type, mark, inverted, legend, 400, 300);
   }

   private static GraphGenerator generate(int type, VizMark mark, boolean inverted,
                                          boolean legend, int width, int height)
   {
      VSChartDimensionRef state = new VSChartDimensionRef(new BaseField("State"));
      state.setGroupColumnValue("State");
      VSChartAggregateRef qty = aggregate("Quantity");
      VSChartAggregateRef amount = aggregate("Amount");
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(type);
      cinfo.setRTChartType(type);
      cinfo.setSeparatedGraph(false);

      if(inverted) {
         cinfo.addXField(qty);
         cinfo.addYField(state);
      }
      else {
         cinfo.addXField(state);
         cinfo.addYField(qty);
      }

      if(legend) {
         VSAestheticRef aref = new VSAestheticRef();
         aref.setDataRef(amount);
         aref.setRTDataRef(amount);
         aref.setVisualFrameWrapper(new GradientColorFrameWrapper());
         cinfo.setColorField(aref);
      }

      cinfo.updateChartType(false);
      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setXGridStyle(GraphConstants.THIN_LINE);
      desc.getPlotDescriptor().setYGridStyle(GraphConstants.THIN_LINE);
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(desc);
      assemblyInfo.setVizMark(mark);
      assemblyInfo.setViewsheet(new Viewsheet());
      Object[][] rows = {
         { "State", GraphUtil.getName(qty), GraphUtil.getName(amount) },
         { "A", -50.0, 5.0 }, { "B", 100.0, 9.0 }, { "C", 25.0, 2.0 }, { "D", 60.0, 7.0 } };

      return GraphGenerator.getGenerator(
         assemblyInfo, null, new DefaultDataSet(rows), new VariableTable(), null,
         XSourceInfo.NONE, new Dimension(width, height));
   }

   // a modern radar: Sum(Price), Sum(Quantity) and Sum(Discount) as its spokes
   private static GraphGenerator radar() {
      RadarVSChartInfo cinfo = new RadarVSChartInfo();
      VSChartAggregateRef price = aggregate("Price");
      VSChartAggregateRef qty = aggregate("Quantity");
      VSChartAggregateRef discount = aggregate("Discount");
      cinfo.addYField(price);
      cinfo.addYField(qty);
      cinfo.addYField(discount);
      cinfo.setChartType(GraphTypes.CHART_RADAR);
      cinfo.setRTChartType(GraphTypes.CHART_RADAR);
      cinfo.updateChartType(false);
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(VizMark.MODERN_LIGHT);
      assemblyInfo.setViewsheet(new Viewsheet());
      Object[][] rows = {
         { GraphUtil.getName(price), GraphUtil.getName(qty), GraphUtil.getName(discount) },
         { 10.0, 20.0, 30.0 }, { 30.0, 20.0, 10.0 } };

      return GraphGenerator.getGenerator(
         assemblyInfo, null, new DefaultDataSet(rows), new VariableTable(), null,
         XSourceInfo.NONE, new Dimension(400, 400));
   }

   private static VSChartAggregateRef aggregate(String column) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      BaseField field = new BaseField(column);
      field.setDataType(XSchema.DOUBLE);
      ref.setDataRef(field);
      ref.setFormulaValue("Sum");
      return ref;
   }
}
