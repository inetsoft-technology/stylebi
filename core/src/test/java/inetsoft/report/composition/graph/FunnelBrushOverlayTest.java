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
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.geometry.ElementGeometry;
import inetsoft.graph.visual.BarVO;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A marked funnel brushed by another chart draws each brushed stage as the middle of the stage it
 * overlays, centred on the funnel and scaled toward its centre line by the brushed share. A
 * classic funnel draws the brushed stage as before.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class FunnelBrushOverlayTest {
   // stage names sort ascending by value, as the funnel's forced value sort leaves them
   private static final Object[][] FN5 = {
      { "A", 520.0 }, { "B", 900.0 }, { "C", 2100.0 }, { "D", 4800.0 }, { "E", 12000.0 } };
   private static final int W = 600;
   private static final int H = 480;

   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void aFullyBrushedStageKeepsItsShapeAndCentreOnModernLight() {
      assertWholeStage(brush(VizMark.MODERN_LIGHT, 2100.0));
   }

   @Test
   void aFullyBrushedStageKeepsItsShapeAndCentreOnModernDark() {
      assertWholeStage(brush(VizMark.MODERN_DARK, 2100.0));
   }

   @Test
   void aHalfBrushedStageIsHalfTheStageAboutTheCentre() {
      Brushed r = brush(VizMark.MODERN_LIGHT, 1050.0);
      Rectangle2D b0 = r.base.getBounds2D();
      Rectangle2D b1 = r.brush.getBounds2D();

      assertEquals(b0.getCenterX(), b1.getCenterX(), 0.5, "centred on the funnel");
      assertEquals(b0.getHeight() * 0.7, b1.getHeight(), 0.5, "70% of the stage");
      assertEquals(b0.getCenterY(), b1.getCenterY(), 0.5, "on the stage");

      for(double y : inside(b1)) {
         assertEquals(widthAt(r.base, y) / 2, widthAt(r.brush, y), 0.5, "half the stage at " + y);
      }
   }

   @Test
   void aClassicBrushedStageIsUnchanged() {
      Brushed r = brush(null, 2100.0);
      Rectangle2D b0 = r.base.getBounds2D();
      Rectangle2D b1 = r.brush.getBounds2D();
      double own = 2100 * r.unit;

      assertFalse(r.elements.stream().anyMatch(IntervalElement::isStageOverlay), "no classic rule");
      // a rectangle of the stage's own value, from the low edge of the stage's box
      assertEquals(own, b1.getWidth(), 0.5, "own value");
      assertEquals(b0.getMinX(), b1.getMinX(), 0.5, "from the stage box's low edge");
      assertEquals(b0.getHeight() * 0.7, b1.getHeight(), 0.5, "70% of the stage");
      assertEquals(b0.getCenterY(), b1.getCenterY(), 0.5, "on the stage");

      for(double y : inside(b1)) {
         assertEquals(own, widthAt(r.brush, y), 0.5, "a rectangle at " + y);
      }
   }

   @Test
   void onlyAMarkedFunnelTakesTheRule() {
      assertTrue(brush(VizMark.MODERN_LIGHT, 2100.0).elements.stream()
                    .allMatch(IntervalElement::isStageOverlay), "marked funnel");

      ChartVSAssemblyInfo bar = assembly(chart(GraphTypes.CHART_BAR), VizMark.MODERN_LIGHT);
      EGraph graph = generator(bar, 2100.0).createEGraph();

      for(int i = 0; i < graph.getElementCount(); i++) {
         assertFalse(((IntervalElement) graph.getElement(i)).isStageOverlay(), "marked bar");
      }
   }

   // the brushed stage follows the stage's own outline, in its middle 70%, centred on the funnel
   private static void assertWholeStage(Brushed r) {
      Rectangle2D b0 = r.base.getBounds2D();
      Rectangle2D b1 = r.brush.getBounds2D();

      assertEquals(b0.getCenterX(), b1.getCenterX(), 0.5, "centred on the funnel");
      assertEquals(b0.getHeight() * 0.7, b1.getHeight(), 0.5, "70% of the stage");
      assertEquals(b0.getCenterY(), b1.getCenterY(), 0.5, "on the stage");

      double[] ys = inside(b1);

      for(double y : ys) {
         assertEquals(widthAt(r.base, y), widthAt(r.brush, y), 0.5, "the stage's width at " + y);
      }

      assertTrue(Math.abs(widthAt(r.brush, ys[0]) - widthAt(r.brush, ys[2])) > 10,
                 "it tapers like the stage");
   }

   // ---- harness -----------------------------------------------------------------------------

   // the brushed stage C and the stage it overlays, in screen space, and the length of one unit
   private record Brushed(Shape base, Shape brush, double unit, List<IntervalElement> elements) {
   }

   private static Brushed brush(VizMark mark, double brushed) {
      GraphGenerator gen = generator(assembly(chart(GraphTypes.CHART_FUNNEL), mark), brushed);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, W, H);
      List<BarVO> base = new ArrayList<>();
      List<BarVO> over = new ArrayList<>();
      List<IntervalElement> elements = new ArrayList<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         elements.add((IntervalElement) graph.getElement(i));
      }

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof BarVO bar) {
            GraphElement elem = ((ElementGeometry) bar.getGeometry()).getElement();
            (elem.getHint("overlay") != null ? over : base).add(bar);
         }
      }

      assertEquals(2, elements.size(), "premise: the all-data and the brushed funnels");
      assertEquals(5, base.size(), "premise: a stage per value");
      assertEquals(1, over.size(), "premise: one brushed stage");

      Shape brush = over.get(0).getShapes()[0];
      double cy = brush.getBounds2D().getCenterY();
      // the stage under the brushed one
      Shape under = base.stream().map(b -> b.getShapes()[0])
         .min(Comparator.comparingDouble(s -> Math.abs(s.getBounds2D().getCenterY() - cy)))
         .orElseThrow();
      // the widest stage is a rectangle of its own value
      double widest = base.stream().mapToDouble(b -> b.getShapes()[0].getBounds2D().getWidth())
         .max().orElseThrow();

      return new Brushed(under, brush, widest / 12000, elements);
   }

   // just inside each end of the band and its middle
   private static double[] inside(Rectangle2D box) {
      return new double[] { box.getMinY() + 0.5, box.getCenterY(), box.getMaxY() - 0.5 };
   }

   // the horizontal extent of a shape at a screen y
   private static double widthAt(Shape shape, double y) {
      Area area = new Area(shape);
      area.intersect(new Area(new Rectangle2D.Double(-1e6, y - 1e-3, 2e6, 2e-3)));
      return area.isEmpty() ? 0 : area.getBounds2D().getWidth();
   }

   // stages on Y and the measure on X, as a change to a funnel leaves them
   private static VSChartInfo chart(int chartType) {
      DefaultVSChartInfo info = new DefaultVSChartInfo();
      info.addYField(dim("State"));
      info.addXField(agg("V"));
      info.setChartType(chartType);
      info.setRTChartType(chartType);
      info.updateChartType(false);
      return info;
   }

   private static ChartVSAssemblyInfo assembly(VSChartInfo cinfo, VizMark mark) {
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(mark);
      return assemblyInfo;
   }

   // all five stages, and stage C brushed at the given value
   private static GraphGenerator generator(ChartVSAssemblyInfo assemblyInfo, double brushed) {
      String value = GraphUtil.getName(assemblyInfo.getVSChartInfo().getAggregateRefs()[0]);
      Object[][] rows = new Object[FN5.length + 1][];
      rows[0] = new Object[] { "State", value };
      System.arraycopy(FN5, 0, rows, 1, FN5.length);
      Object[][] brush = { rows[0], { "C", brushed } };

      return GraphGenerator.getGenerator(
         assemblyInfo, new DefaultDataSet(rows), new DefaultDataSet(brush), new VariableTable(),
         null, XSourceInfo.NONE, null);
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef agg(String name) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue("Sum");
      return agg;
   }
}
