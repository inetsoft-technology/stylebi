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
import inetsoft.graph.aesthetic.ColorFrame;
import inetsoft.graph.aesthetic.CompositeColorFrame;
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.*;
import inetsoft.graph.guide.legend.LegendGroup;
import inetsoft.graph.guide.legend.LegendItem;
import inetsoft.graph.visual.PointVO;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.filter.TextHighlight;
import inetsoft.report.StyleConstants;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.BrightnessColorFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.LinearSizeFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalShapeFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.StaticColorFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.StaticShapeFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.VizModernizeUtil;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Line and point marks of a classic chart draw their colour at 0.75 brightness. A modern chart
 * draws the frame colour as is, so a mark equals the Color tile; a plain modern point also draws
 * opaque.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ModernMarkBrightnessTest {
   private static final Color LEGACY_1 = new Color(0x518DB9);
   private static final Color MODERN_1 = new Color(0x0490FF);
   private static final Color MODERN_2 = new Color(0xFF5A35);
   private static final Color DARK_1 = new Color(0x4FA5FF);
   private static final Color DARK_2 = new Color(0xFF8367);
   private static final String MILESTONE = "Max(Due)";

   private SVGSupport savedSvgSupport;

   // painting a graph asks for the SVG support; the shape test paints
   @BeforeEach
   void stubSvgSupport() {
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = mock(SVGSupport.class);
   }

   @AfterEach
   void reset() {
      SVGSupport._CACHE[0] = savedSvgSupport;
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void aModernMilestoneDrawsItsPaletteColour() {
      Drawn gantt = gantt(VizMark.MODERN_LIGHT, MODERN_1, MODERN_2);

      assertEquals(MODERN_2, gantt.milestone());
      assertEquals(MODERN_1, gantt.bar());
   }

   @Test
   void aModernMilestonesLegendSwatchMatchesTheDiamond() {
      Drawn gantt = gantt(VizMark.MODERN_LIGHT, MODERN_1, MODERN_2);

      assertEquals(MODERN_2, gantt.legendMilestone());
   }

   // the milestone keeps its own frame, so the legend still takes the bars' opacity
   @Test
   void aModernGanttsLegendSwatchesStayOpaque() {
      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK, null }) {
         Color start = mark == null ? LEGACY_1 : mark == VizMark.MODERN_DARK ? DARK_1 : MODERN_1;
         Color milestone = mark == null ? LEGACY_1 : mark == VizMark.MODERN_DARK ? DARK_2 : MODERN_2;

         for(Color swatch : ganttLegendSwatches(mark, start, milestone)) {
            assertEquals(255, swatch.getAlpha(), mark + " swatch " + swatch);
         }
      }
   }

   @Test
   void aDarkMilestoneDrawsItsPaletteColour() {
      Drawn gantt = gantt(VizMark.MODERN_DARK, DARK_1, DARK_2);

      assertEquals(DARK_2, gantt.milestone());
      assertEquals(DARK_2, gantt.legendMilestone());
   }

   @Test
   void aClassicMilestoneIsStillDarkened() {
      Drawn gantt = gantt(null, LEGACY_1, LEGACY_1);

      assertEquals(darkened(LEGACY_1), gantt.milestone());
      assertEquals(darkened(LEGACY_1), gantt.legendMilestone());
      assertEquals(LEGACY_1, gantt.bar());
   }

   @Test
   void aModernLightLineDrawsItsPaletteColour() {
      assertEquals(MODERN_1, drawn(GraphTypes.CHART_LINE, VizMark.MODERN_LIGHT, MODERN_1));
   }

   @Test
   void aModernLightPointDrawsItsPaletteColourOpaque() {
      assertEquals(MODERN_1, drawn(GraphTypes.CHART_POINT, VizMark.MODERN_LIGHT, MODERN_1));
      assertNull(pointAlpha(GraphTypes.CHART_POINT, VizMark.MODERN_LIGHT, MODERN_1));
   }

   @Test
   void aModernDarkLineDrawsItsPaletteColour() {
      assertEquals(DARK_1, drawn(GraphTypes.CHART_LINE, VizMark.MODERN_DARK, DARK_1));
   }

   @Test
   void aModernDarkPointDrawsItsPaletteColour() {
      assertEquals(DARK_1, drawn(GraphTypes.CHART_POINT, VizMark.MODERN_DARK, DARK_1));
   }

   @Test
   void aModernDarkStepLineDrawsItsPaletteColour() {
      assertEquals(DARK_1, drawn(GraphTypes.CHART_STEP, VizMark.MODERN_DARK, DARK_1));
   }

   @Test
   void classicLinesAndPointsAreStillDarkened() {
      assertEquals(darkened(LEGACY_1), drawn(GraphTypes.CHART_LINE, null, LEGACY_1));
      assertEquals(darkened(LEGACY_1), drawn(GraphTypes.CHART_POINT, null, LEGACY_1));
   }

   // ---- the tests Bug #83033 left open (Bug #83163) ----

   // #83033: Revert puts a modern point chart back to what the null-mark build draws (frame
   // value, brightness 0.75, alpha 0.8); Modernize moves it to slot 1 (0x0490FF) with no alpha
   @Test
   void revertAndModernizeMoveAPointChartBetweenTheClassicAndTheModernDot() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly assembly = new ChartVSAssembly(vs, "Chart1");
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      Chart chart = chart(GraphTypes.CHART_POINT, MODERN_1);
      info.setVSChartInfo(chart.info);
      info.setChartDescriptor(new ChartDescriptor());
      info.setVizMark(VizMark.MODERN_LIGHT);
      vs.addAssembly(assembly);

      Built modern = build(chart, info);
      PointElement before = modern.first(PointElement.class);
      assertEquals(MODERN_1, modern.color(before, 0), "premise: modern before Revert");
      assertNull(before.getHint(GraphElement.HINT_ALPHA), "premise: opaque before Revert");

      assertTrue(VizModernizeUtil.revert(vs) > 0, "premise: Revert touched the chart");
      assertNull(info.getVizMark(), "premise: the mark is cleared");

      // the null-mark build, built in this test
      Built plain = build(chart(GraphTypes.CHART_POINT, LEGACY_1), null, null, null);
      PointElement expected = plain.first(PointElement.class);
      assertEquals(0.75, brightness(expected, 0), 1e-9, "premise: the null-mark build is classic");
      Built reverted = build(chart, info);
      PointElement after = reverted.first(PointElement.class);
      assertEquals(plain.color(expected, 0), reverted.color(after, 0), "frame value");
      assertEquals(brightness(expected, 0), brightness(after, 0), 1e-9, "brightness");
      assertEquals(0.75, brightness(after, 0), 1e-9);
      assertEquals(alphaOf(expected), alphaOf(after), 1e-9, "alpha");
      assertEquals(0.8, alphaOf(after), 1e-9);

      assertTrue(VizModernizeUtil.modernize(vs) > 0, "premise: Modernize touched the chart");
      Built again = build(chart, info);
      PointElement last = again.first(PointElement.class);
      assertEquals(MODERN_1, again.color(last, 0));
      assertNull(last.getHint(GraphElement.HINT_ALPHA));
   }

   // #83033: a bubble with stacked measures keeps its alpha 0.8, and is not darkened
   @Test
   void aStackedMeasureBubbleKeepsItsAlpha() {
      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setStackMeasures(true);
      Chart chart = chart(GraphTypes.CHART_POINT_STACK, MODERN_1, MODERN_2).sized();
      // measures share one plot, as only a combined chart stacks them
      chart.info.setSeparatedGraph(false);
      Built b = build(chart, VizMark.MODERN_LIGHT, desc, null);
      List<PointElement> elems = b.all(PointElement.class);
      assertFalse(elems.isEmpty(), "premise: point elements");

      for(PointElement elem : elems) {
         assertTrue(elem.getVarCount() > 1, "premise: stacked measures");
         assertEquals(0.8, alphaOf(elem), 1e-9);
         assertEquals(1.0, brightness(elem, 0), 1e-9);
      }
   }

   // #83033: a filled shape follows the rule, opaque with no Color field and 0.8 with one
   @Test
   void aPointWithAFilledShapeFieldIsOpaqueWithoutAColorFieldAndKeepsAlphaWithOne() {
      PointElement plain = build(chart(GraphTypes.CHART_POINT, MODERN_1).shapedByRegion(true),
                                 VizMark.MODERN_LIGHT, null, null).first(PointElement.class);
      assertNotNull(plain.getShapeFrame().getField(), "premise: a shape field");
      assertNull(plain.getHint(GraphElement.HINT_ALPHA));

      PointElement colored =
         build(chart(GraphTypes.CHART_POINT, MODERN_1).shapedByRegion(true).colorByRegion(),
               VizMark.MODERN_LIGHT, null, null).first(PointElement.class);
      assertEquals(0.8, alphaOf(colored), 1e-9);

      PointElement classic = build(chart(GraphTypes.CHART_POINT, LEGACY_1).shapedByRegion(true),
                                   null, null, null).first(PointElement.class);
      assertEquals(0.8, alphaOf(classic), 1e-9);
   }

   // #83033: a hollow shape draws without alpha before and after, in the frame colour of its build
   @Test
   void aHollowShapeDrawsWithoutAlphaInTheModernAndTheNullMarkBuild() {
      for(VizMark mark : new VizMark[] { null, VizMark.MODERN_LIGHT }) {
         Color expected = mark == null ? darkened(LEGACY_1) : MODERN_1;
         Built b = build(chart(GraphTypes.CHART_POINT, mark == null ? LEGACY_1 : MODERN_1)
                            .shapedByRegion(false), mark, null, null);
         BufferedImage image = paint(b);
         boolean found = false;

         for(PointVO vo : points(b)) {
            Rectangle2D box = vo.getShapes()[0].getBounds2D();

            for(int y = (int) box.getMinY() - 1; y <= box.getMaxY() + 1; y++) {
               for(int x = (int) box.getMinX() - 1; x <= box.getMaxX() + 1; x++) {
                  // the shapes are in the graph's y-up space, the image is y-down
                  int py = image.getHeight() - 1 - y;

                  if(x >= 0 && py >= 0 && x < image.getWidth() && py < image.getHeight() &&
                     image.getRGB(x, py) == (0xFF000000 | expected.getRGB()))
                  {
                     found = true;
                  }
               }
            }
         }

         assertTrue(found, mark + ": a hollow outline pixel is the opaque " + expected);
      }
   }

   // #83033: a chart's look follows its own mark, not the parent dashboard's
   @Test
   void anUnmarkedEmbeddedChartInAMarkedParentEqualsTheNullMarkBuild() {
      Chart chart = chart(GraphTypes.CHART_POINT, LEGACY_1);
      ChartVSAssemblyInfo info = embeddedChart(chart, VizMark.MODERN_LIGHT, null);
      assertNull(info.getVizMark(), "premise: the embedded chart is unmarked");

      Built embedded = build(chart, info);
      Built plain = build(chart(GraphTypes.CHART_POINT, LEGACY_1), null, null, null);
      PointElement elem = embedded.first(PointElement.class);
      PointElement expected = plain.first(PointElement.class);
      assertEquals(plain.color(expected, 0), embedded.color(elem, 0));
      assertEquals(darkened(LEGACY_1), embedded.color(elem, 0));
      assertEquals(brightness(expected, 0), brightness(elem, 0), 1e-9);
      assertEquals(alphaOf(expected), alphaOf(elem), 1e-9);
   }

   @Test
   void aMarkedEmbeddedChartInAnUnmarkedParentTakesTheNewLook() {
      Chart chart = chart(GraphTypes.CHART_POINT, MODERN_1);
      ChartVSAssemblyInfo info = embeddedChart(chart, null, VizMark.MODERN_LIGHT);
      assertEquals(VizMark.MODERN_LIGHT, info.getVizMark(), "premise: the chart is marked");

      Built embedded = build(chart, info);
      PointElement elem = embedded.first(PointElement.class);
      assertEquals(MODERN_1, embedded.color(elem, 0));
      assertEquals(1.0, brightness(elem, 0), 1e-9);
      assertNull(elem.getHint(GraphElement.HINT_ALPHA));
   }

   // a chart in an embedded viewsheet in a parent viewsheet, each with its own mark
   private static ChartVSAssemblyInfo embeddedChart(Chart chart, VizMark parentMark,
                                                    VizMark chartMark)
   {
      Viewsheet parent = new Viewsheet();
      parent.getVSAssemblyInfo().setVizMark(parentMark);
      Viewsheet embedded = new Viewsheet();
      embedded.getVSAssemblyInfo().setName("EmbeddedVS");
      embedded.getVSAssemblyInfo().setVizMark(chartMark);
      ChartVSAssembly assembly = new ChartVSAssembly(embedded, "Chart1");
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setVSChartInfo(chart.info);
      info.setChartDescriptor(new ChartDescriptor());
      info.setVizMark(chartMark);
      embedded.addAssembly(assembly);
      parent.addAssembly(embedded);
      return info;
   }

   private static BufferedImage paint(Built b) {
      int w = 400;
      int h = 300;
      b.vgraph = Plotter.getPlotter(b.graph).plotAndLayout(b.data, 0, 0, w, h);
      BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();

      try {
         b.vgraph.paintGraph(g, false);
      }
      finally {
         g.dispose();
      }

      return image;
   }

   // the dots of the graph painted by paint(Built)
   private static List<PointVO> points(Built b) {
      List<PointVO> vos = new ArrayList<>();

      for(int i = 0; i < b.vgraph.getVisualCount(); i++) {
         if(b.vgraph.getVisual(i) instanceof PointVO vo) {
            vos.add(vo);
         }
      }

      assertFalse(vos.isEmpty(), "premise: drawn dots");
      return vos;
   }

   private static Color darkened(Color color) {
      return new Color((int) (color.getRed() * 0.75), (int) (color.getGreen() * 0.75),
                       (int) (color.getBlue() * 0.75));
   }

   private record Drawn(Color bar, Color milestone, Color legendMilestone) {
   }

   // the plotted colour legend's swatch colours, alpha included
   private static List<Color> ganttLegendSwatches(VizMark mark, Color start, Color milestone) {
      GraphGenerator gen = ganttGenerator(mark, start, milestone);
      VGraph vgraph = Plotter.getPlotter(gen.createEGraph())
         .plotAndLayout(gen.getData(), 0, 0, 400, 300);
      LegendGroup legends = vgraph.getLegendGroup();
      List<Color> swatches = new ArrayList<>();

      assertNotNull(legends, "premise: a legend");

      for(int i = 0; i < legends.getLegendCount(); i++) {
         for(LegendItem[] row : legends.getLegend(i).getItems()) {
            for(LegendItem item : row) {
               if(item != null) {
                  swatches.add(item.getSymbolColor());
               }
            }
         }
      }

      // a modern Gantt's legend names the milestone only (the bars are not a Color entry); classic
      // keeps the bars' entry and the milestone's
      assertEquals(mark == null ? 2 : 1, swatches.size(),
                   "premise: the legend's entries");
      return swatches;
   }

   private static Drawn gantt(VizMark mark, Color start, Color milestone) {
      GraphGenerator gen = ganttGenerator(mark, start, milestone);
      EGraph graph = gen.createEGraph();
      DataSet data = gen.getData();
      Color bar = null;
      Color point = null;

      for(int i = 0; i < graph.getElementCount(); i++) {
         GraphElement elem = graph.getElement(i);

         if(elem instanceof IntervalElement) {
            bar = colorOf(elem, data);
         }
         else if(elem instanceof PointElement) {
            point = colorOf(elem, data);
         }
      }

      assertNotNull(point, "premise: a milestone point element");
      return new Drawn(bar, point, legendColor(graph, MILESTONE));
   }

   private static GraphGenerator ganttGenerator(VizMark mark, Color start, Color milestone) {
      VSChartDimensionRef task = dim("Task");
      VSChartAggregateRef startRef = agg("Start", "Min", start);
      VSChartAggregateRef endRef = agg("End", "Max", start);
      VSChartAggregateRef milestoneRef = agg("Due", "Max", milestone);
      GanttVSChartInfo info = new GanttVSChartInfo();
      info.setChartType(GraphTypes.CHART_GANTT);
      info.setRTChartType(GraphTypes.CHART_GANTT);
      info.addYField(task);
      info.setStartField(startRef);
      info.setEndField(endRef);
      info.setMilestoneField(milestoneRef);
      info.setRTYFields(new ChartRef[] { task });
      info.setRTStartField(startRef);
      info.setRTEndField(endRef);
      info.setRTMilestoneField(milestoneRef);
      assertEquals(MILESTONE, GraphUtil.getName(milestoneRef), "premise: the milestone column");
      Object[][] rows = {
         { "Task", GraphUtil.getName(startRef), GraphUtil.getName(endRef), MILESTONE },
         { "Plan", new Date(1_700_000_000_000L), new Date(1_700_600_000_000L),
           new Date(1_700_300_000_000L) },
         { "Build", new Date(1_700_600_000_000L), new Date(1_701_800_000_000L),
           new Date(1_701_000_000_000L) },
      };
      return generator(info, rows, mark);
   }

   // the colour of the measure's entry in the chart's colour legend
   private static Color legendColor(EGraph graph, String measure) {
      for(VisualFrame frame : graph.getVisualFrames()) {
         if(frame instanceof ColorFrame) {
            return ((ColorFrame) frame).getColor(measure);
         }
      }

      fail("premise: a colour legend");
      return null;
   }

   private static Color drawn(int chartType, VizMark mark, Color color) {
      VSChartDimensionRef state = dim("State");
      VSChartAggregateRef total = agg("Total", "Sum", color);
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(chartType);
      info.setRTChartType(chartType);
      info.addXField(state);
      info.addYField(total);
      info.updateChartType(false);
      Object[][] rows = {
         { "State", GraphUtil.getName(total) },
         { "CA", 200.0 },
         { "NY", 50.0 },
         { "TX", 1200.0 },
      };
      GraphGenerator gen = generator(info, rows, mark);
      EGraph graph = gen.createEGraph();
      assertEquals(1, graph.getElementCount(), "premise: one element");
      return colorOf(graph.getElement(0), gen.getData());
   }

   private static Color colorOf(GraphElement elem, DataSet data) {
      return ((ColorFrame) elem.getColorFrame()).getColor(data, elem.getVar(0), 0);
   }

   private static GraphGenerator generator(VSChartInfo info, Object[][] rows, VizMark mark) {
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(info);
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(mark);
      return GraphGenerator.getGenerator(assemblyInfo, null, new DefaultDataSet(rows),
                                         new VariableTable(), null, XSourceInfo.NONE, null);
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef agg(String name, String formula, Color color) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue(formula);
      ((StaticColorFrameWrapper) agg.getColorFrameWrapper()).setDefaultColor(color);
      return agg;
   }

   // ---- a modern mark equals the Color tile (bug 83033) ----

   @Test
   void modernLinesAndStepsDrawTheExactSlotUndarkened() {
      int[] types = { GraphTypes.CHART_LINE, GraphTypes.CHART_STEP, GraphTypes.CHART_JUMP,
                      GraphTypes.CHART_LINE_STACK };

      for(int type : types) {
         Built b = build(chart(type, MODERN_1), VizMark.MODERN_LIGHT, null, null);
         GraphElement elem = b.first(GraphElement.class);
         assertEquals(MODERN_1, b.color(elem, 0), "type " + type);
         assertEquals(1.0, brightness(elem, 0), 1e-9, "type " + type);

         Built classic = build(chart(type, LEGACY_1), null, null, null);
         GraphElement old = classic.first(GraphElement.class);
         assertEquals(darkened(LEGACY_1), classic.color(old, 0), "classic " + type);
         assertEquals(0.75, brightness(old, 0), 1e-9, "classic " + type);
      }
   }

   @Test
   void aModernDarkLineAndPointAreUnchangedExceptThePointIsOpaque() {
      Built line = build(chart(GraphTypes.CHART_LINE, DARK_1), VizMark.MODERN_DARK, null, null);
      assertEquals(DARK_1, line.color(line.first(GraphElement.class), 0));
      Built point = build(chart(GraphTypes.CHART_POINT, DARK_1), VizMark.MODERN_DARK, null, null);
      PointElement elem = point.first(PointElement.class);
      assertEquals(DARK_1, point.color(elem, 0));
      assertNull(elem.getHint(GraphElement.HINT_ALPHA));
   }

   @Test
   void aModernPointStackIsOpaqueAndExact() {
      Built b = build(chart(GraphTypes.CHART_POINT_STACK, MODERN_1), VizMark.MODERN_LIGHT,
                      null, null);
      PointElement elem = b.first(PointElement.class);
      assertEquals(MODERN_1, b.color(elem, 0));
      assertNull(elem.getHint(GraphElement.HINT_ALPHA));
   }

   @Test
   void anAuthorAlphaWinsOverTheOpaqueRule() {
      for(double alpha : new double[] { 0.5, 1.0, 0.0 }) {
         ChartDescriptor desc = new ChartDescriptor();
         desc.getPlotDescriptor().setAlpha(alpha);
         Built b = build(chart(GraphTypes.CHART_POINT, MODERN_1), VizMark.MODERN_LIGHT, desc, null);
         PointElement elem = b.first(PointElement.class);
         assertEquals(alpha, alphaOf(elem), 1e-9);
         assertEquals(MODERN_1, b.color(elem, 0));
      }
   }

   @Test
   void aBubbleKeepsItsAlphaButNotTheDarkening() {
      Built b = build(chart(GraphTypes.CHART_POINT, MODERN_1).sized(), VizMark.MODERN_LIGHT,
                      null, null);
      PointElement elem = b.first(PointElement.class);
      assertEquals(MODERN_1, b.color(elem, 0));
      assertEquals(0.8, alphaOf(elem), 1e-9);

      Built dark = build(chart(GraphTypes.CHART_POINT, DARK_1).sized(), VizMark.MODERN_DARK,
                         null, null);
      assertEquals(DARK_1, dark.color(dark.first(PointElement.class), 0));
      assertEquals(0.8, alphaOf(dark.first(PointElement.class)), 1e-9);

      Built classic = build(chart(GraphTypes.CHART_POINT, LEGACY_1).sized(), null, null, null);
      PointElement old = classic.first(PointElement.class);
      assertEquals(0.75, brightness(old, 0), 1e-9);
      assertEquals(0.8, alphaOf(old), 1e-9);
   }

   @Test
   void anAuthorPickedPointColourIsOpaqueAndUnchanged() {
      Color pick = new Color(0xE5197E);
      Chart chart = chart(GraphTypes.CHART_POINT, MODERN_1);
      StaticColorFrameWrapper wrapper =
         (StaticColorFrameWrapper) chart.aggs[0].getColorFrameWrapper();
      wrapper.setUserColor(pick);
      wrapper.setChanged(true);
      Built b = build(chart, VizMark.MODERN_LIGHT, null, null);
      PointElement elem = b.first(PointElement.class);
      assertEquals(pick, b.color(elem, 0));
      assertNull(elem.getHint(GraphElement.HINT_ALPHA));
   }

   @Test
   void aColourDimensionKeepsPointAlphaAndDrawsExactSlots() {
      for(int type : new int[] { GraphTypes.CHART_LINE, GraphTypes.CHART_POINT }) {
         Built b = build(chart(type, MODERN_1).colorByRegion(), VizMark.MODERN_LIGHT, null, null,
                         false);
         GraphElement elem = b.first(GraphElement.class);
         ColorFrame frame = (ColorFrame) elem.getColorFrame();
         assertEquals(1.0, frame.getBrightness(), 1e-9, "type " + type);

         // the classic frame is the same palette at 0.75
         ColorFrame old = (ColorFrame) build(chart(type, LEGACY_1).colorByRegion(), null, null,
                                             null).first(GraphElement.class).getColorFrame();
         assertEquals(0.75, old.getBrightness(), 1e-9);
         old.setBrightness(1.0);
         assertNotEquals(frame.getColor("West"), frame.getColor("East"));
         assertEquals(old.getColor("West"), frame.getColor("West"), "type " + type);
         assertEquals(old.getColor("East"), frame.getColor("East"), "type " + type);

         if(type == GraphTypes.CHART_POINT) {
            assertEquals(0.8, alphaOf(elem), 1e-9);
         }
      }

      Built dark = build(chart(GraphTypes.CHART_POINT, DARK_1).colorByRegion(),
                         VizMark.MODERN_DARK, null, null);
      PointElement elem = dark.first(PointElement.class);
      assertEquals(1.0, ((ColorFrame) elem.getColorFrame()).getBrightness(), 1e-9);
      assertEquals(0.8, alphaOf(elem), 1e-9);
   }

   @Test
   void aColourRampKeepsPointAlphaAndHasNoDarkening() {
      for(int type : new int[] { GraphTypes.CHART_LINE, GraphTypes.CHART_POINT }) {
         Built b = build(chart(type, MODERN_1).colorByRamp(), VizMark.MODERN_LIGHT, null, null);
         GraphElement elem = b.first(GraphElement.class);
         ColorFrame frame = (ColorFrame) elem.getColorFrame();
         assertNotNull(frame.getField(), "premise: a ramp field");
         assertEquals(1.0, frame.getBrightness(), 1e-9, "type " + type);

         if(type == GraphTypes.CHART_POINT) {
            assertEquals(0.8, alphaOf(elem), 1e-9);
         }
      }
   }

   @Test
   void aMultiMeasureChartDrawsEachMeasureExactAndPointsOpaque() {
      Built line = build(chart(GraphTypes.CHART_LINE, MODERN_1, MODERN_2), VizMark.MODERN_LIGHT,
                         null, null);
      Built point = build(chart(GraphTypes.CHART_POINT, MODERN_1, MODERN_2),
                          VizMark.MODERN_LIGHT, null, null);
      List<Color> colors = new ArrayList<>();

      for(Built b : new Built[] { line, point }) {
         for(GraphElement elem : b.all(GraphElement.class)) {
            for(int i = 0; i < elem.getVarCount(); i++) {
               colors.add(b.color(elem, i));
               assertEquals(1.0, brightness(elem, i), 1e-9);
            }
         }
      }

      assertTrue(colors.contains(MODERN_1) && colors.contains(MODERN_2), "colors " + colors);
      assertFalse(colors.contains(darkened(MODERN_1)), "colors " + colors);

      for(PointElement elem : point.all(PointElement.class)) {
         assertNull(elem.getHint(GraphElement.HINT_ALPHA));
      }
   }

   @Test
   void aScatterMatrixDrawsExactMeasureColoursOpaque() {
      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK, null }) {
         Color c1 = mark == null ? LEGACY_1 : mark == VizMark.MODERN_DARK ? DARK_1 : MODERN_1;
         Color c2 = mark == null ? LEGACY_1 : mark == VizMark.MODERN_DARK ? DARK_2 : MODERN_2;
         Built b = build(scatterMatrix(c1, c2), mark, null, null);
         List<PointElement> elems = b.all(PointElement.class);
         assertFalse(elems.isEmpty(), "premise: point elements");

         for(PointElement elem : elems) {
            ColorFrame frame = (ColorFrame) elem.getColorFrame();

            if(mark == null) {
               assertEquals(0.75, frame.getBrightness(), 1e-9);
               assertEquals(0.8, alphaOf(elem), 1e-9);
            }
            else {
               assertEquals(1.0, frame.getBrightness(), 1e-9);
               assertNull(elem.getHint(GraphElement.HINT_ALPHA));

               for(int i = 0; i < elem.getVarCount(); i++) {
                  Color drawn = b.color(elem, i);
                  assertTrue(drawn.equals(c1) || drawn.equals(c2), mark + " " + drawn);
               }
            }
         }
      }
   }

   @Test
   void aMultiStyleChartTreatsEachElementOnItsOwn() {
      Built b = build(multiStyle(GraphTypes.CHART_POINT, GraphTypes.CHART_LINE, MODERN_1, MODERN_2),
                      VizMark.MODERN_LIGHT, null, null);
      Built classic = build(multiStyle(GraphTypes.CHART_POINT, GraphTypes.CHART_LINE, LEGACY_1,
                                       LEGACY_1), null, null, null);
      boolean sawPoint = false;
      boolean sawLine = false;

      for(GraphElement elem : b.all(GraphElement.class)) {
         if(elem instanceof PointElement) {
            sawPoint = true;
            assertNull(elem.getHint(GraphElement.HINT_ALPHA));
            assertEquals(MODERN_1, b.color(elem, 0));
         }
         else if(elem instanceof LineElement) {
            sawLine = true;
            assertEquals(MODERN_2, b.color(elem, 0));
            assertEquals(classic.first(LineElement.class).getHint(GraphElement.HINT_ALPHA),
                         elem.getHint(GraphElement.HINT_ALPHA));
         }
      }

      assertTrue(sawPoint && sawLine, "premise: a point and a line element");
   }

   private static Chart multiStyle(int type1, int type2, Color c1, Color c2) {
      Chart chart = chart(type1, c1, c2);
      chart.aggs[0].setChartType(type1);
      chart.aggs[0].setRTChartType(type1);
      chart.aggs[1].setChartType(type2);
      chart.aggs[1].setRTChartType(type2);
      chart.info.setMultiStyles(true);
      return chart;
   }

   @Test
   void aHighlightOverAStaticFrameIsOpaqueAndOverACategoricalFrameKeepsAlpha() {
      Chart plain = chart(GraphTypes.CHART_POINT, MODERN_1);
      highlight(plain.aggs[0]);
      PointElement stat = build(plain, VizMark.MODERN_LIGHT, null, null).first(PointElement.class);
      assertTrue(stat.getColorFrame() instanceof CompositeColorFrame, "premise: highlight composite");
      assertNull(stat.getHint(GraphElement.HINT_ALPHA));

      Chart byRegion = chart(GraphTypes.CHART_POINT, MODERN_1).colorByRegion();
      highlight(byRegion.aggs[0]);
      PointElement cat = build(byRegion, VizMark.MODERN_LIGHT, null, null).first(PointElement.class);
      assertTrue(cat.getColorFrame() instanceof CompositeColorFrame, "premise: highlight composite");
      assertEquals(0.8, alphaOf(cat), 1e-9);
   }

   @Test
   void brushingOverAStaticFrameIsOpaqueAndOverACategoricalFrameKeepsAlpha() {
      Chart plain = chart(GraphTypes.CHART_POINT, MODERN_1);
      Built b = build(plain, VizMark.MODERN_LIGHT, null, new Object[][] { plain.rows[0], plain.rows[1] });
      assertFalse(b.all(PointElement.class).isEmpty(), "premise: point elements");

      for(PointElement elem : b.all(PointElement.class)) {
         assertTrue(elem.getColorFrame() instanceof CompositeColorFrame, "premise: brush composite");
         assertNull(elem.getHint(GraphElement.HINT_ALPHA));
         assertNotEquals(darkened(MODERN_1), b.color(elem, 0));
      }

      Chart byRegion = chart(GraphTypes.CHART_POINT, MODERN_1).colorByRegion();
      Built c = build(byRegion, VizMark.MODERN_LIGHT, null,
                      new Object[][] { byRegion.rows[0], byRegion.rows[1] });
      assertFalse(c.all(PointElement.class).isEmpty(), "premise: point elements");

      for(PointElement elem : c.all(PointElement.class)) {
         assertEquals(0.8, alphaOf(elem), 1e-9);
      }
   }

   @Test
   void aSparklinePointIsOpaqueUnlessColouredByAField() {
      ChartDescriptor desc = new ChartDescriptor();
      desc.setSparkline(true);
      PointElement plain = build(chart(GraphTypes.CHART_POINT, MODERN_1), VizMark.MODERN_LIGHT,
                                 desc, null).first(PointElement.class);
      assertNull(plain.getHint(GraphElement.HINT_ALPHA));

      ChartDescriptor desc2 = new ChartDescriptor();
      desc2.setSparkline(true);
      PointElement colored = build(chart(GraphTypes.CHART_POINT, MODERN_1).colorByRegion(),
                                   VizMark.MODERN_LIGHT, desc2, null).first(PointElement.class);
      assertEquals(0.8, alphaOf(colored), 1e-9);
   }

   @Test
   void aClassicOrUnmarkedChartIsUnchanged() {
      for(int type : new int[] { GraphTypes.CHART_LINE, GraphTypes.CHART_POINT,
                                 GraphTypes.CHART_POINT_STACK, GraphTypes.CHART_STEP })
      {
         Built b = build(chart(type, LEGACY_1), null, null, null);
         GraphElement elem = b.first(GraphElement.class);
         assertEquals(darkened(LEGACY_1), b.color(elem, 0), "type " + type);

         if(elem instanceof PointElement) {
            assertEquals(0.8, alphaOf(elem), 1e-9);
         }
      }
   }

   @Test
   void aReportEngineChartKeepsTodaysDarkeningAndAlpha() {
      for(int type : new int[] { GraphTypes.CHART_LINE, GraphTypes.CHART_POINT }) {
         Chart chart = chart(type, LEGACY_1);
         DefaultDataSet data = new DefaultDataSet(chart.rows);
         GraphGenerator gen = GraphGenerator.getGenerator(
            chart.info, new ChartDescriptor(), null, null, data, new VariableTable(),
            XSourceInfo.NONE, null);
         EGraph graph = gen.createEGraph();
         GraphElement elem = graph.getElement(0);
         assertEquals(darkened(LEGACY_1),
                      ((ColorFrame) elem.getColorFrame()).getColor(gen.getData(), elem.getVar(0), 0),
                      "type " + type);

         if(elem instanceof PointElement) {
            assertEquals(0.8, alphaOf(elem), 1e-9);
         }
      }
   }

   @Test
   void aComboLineSharingTheBarColourEqualsTheBar() {
      Built b = build(multiStyle(GraphTypes.CHART_BAR, GraphTypes.CHART_LINE, MODERN_1, MODERN_1),
                      VizMark.MODERN_LIGHT, null, null);
      Color bar = null;
      Color line = null;

      for(GraphElement elem : b.all(GraphElement.class)) {
         if(elem instanceof IntervalElement) {
            bar = b.color(elem, 0);
         }
         else if(elem instanceof LineElement) {
            line = b.color(elem, 0);
         }
      }

      assertEquals(MODERN_1, bar);
      assertEquals(bar, line);
   }

   @Test
   void aPointLineChartStaysOpaqueAndExact() {
      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setPointLine(true);
      Built b = build(chart(GraphTypes.CHART_POINT, MODERN_1), VizMark.MODERN_LIGHT, desc, null);

      for(GraphElement elem : b.all(GraphElement.class)) {
         assertEquals(MODERN_1, b.color(elem, 0));

         if(elem instanceof PointElement) {
            Object alpha = elem.getHint(GraphElement.HINT_ALPHA);
            assertTrue(alpha == null || ((Number) alpha).doubleValue() == 1.0, "alpha " + alpha);
         }
      }
   }

   @Test
   void aBoxPlotOutlierKeepsItsAlphaAndEqualsTheBoxColour() {
      Built b = build(chart(GraphTypes.CHART_BOXPLOT, MODERN_1), VizMark.MODERN_LIGHT, null, null);
      Color box = null;

      for(GraphElement elem : b.all(SchemaElement.class)) {
         box = b.color(elem, 0);
         assertEquals(1.0, brightness(elem, 0), 1e-9);
      }

      assertEquals(MODERN_1, box);

      for(PointElement outlier : b.all(PointElement.class)) {
         assertEquals(box, b.color(outlier, 0));
         assertEquals(0.8, alphaOf(outlier), 1e-9);
      }
   }

   // the bubbles keep their alpha, but a modern point chart keys them with solid swatches
   @Test
   void aBubblesLegendSwatchIsOpaqueWhileTheBubblesKeepTheirAlpha() {
      Built bubble = build(chart(GraphTypes.CHART_POINT, MODERN_1).sized().colorByRegion(),
                           VizMark.MODERN_LIGHT, null, null);
      assertEquals(0.8, alphaOf(bubble.first(PointElement.class)), 1e-9);
      assertEquals(255, legendSwatch(bubble).getAlpha(), 1);
   }

   // the first colour legend swatch of the plotted graph
   private static Color legendSwatch(Built b) {
      VGraph vgraph = Plotter.getPlotter(b.graph).plotAndLayout(b.data, 0, 0, 400, 300);
      LegendGroup legends = vgraph.getLegendGroup();
      assertNotNull(legends, "premise: a legend");

      for(int i = 0; i < legends.getLegendCount(); i++) {
         for(LegendItem[] row : legends.getLegend(i).getItems()) {
            for(LegendItem item : row) {
               if(item != null) {
                  return item.getSymbolColor();
               }
            }
         }
      }

      return fail("premise: a legend item");
   }

   private static void highlight(VSChartAggregateRef agg) {
      TextHighlight h = new TextHighlight();
      h.setName("small");
      h.setForeground(new Color(0xFF00FF));
      AssetCondition c = new AssetCondition(XSchema.DOUBLE);
      c.setOperation(XCondition.LESS_THAN);
      c.addValue(600.0);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(
         new ColumnRef(new AttributeRef(null, GraphUtil.getName(agg))), c, 0));
      h.setConditionGroup(list);
      HighlightGroup group = new HighlightGroup();
      group.addHighlight("small", h);
      agg.setHighlightGroup(group);
   }

   private static Double pointAlpha(int type, VizMark mark, Color color) {
      Built b = build(chart(type, color), mark, null, null);
      Object alpha = b.first(PointElement.class).getHint(GraphElement.HINT_ALPHA);
      return alpha == null ? null : ((Number) alpha).doubleValue();
   }

   private static double alphaOf(GraphElement elem) {
      Object alpha = elem.getHint(GraphElement.HINT_ALPHA);
      assertNotNull(alpha, "premise: an alpha hint");
      return ((Number) alpha).doubleValue();
   }

   private static double brightness(GraphElement elem, int var) {
      ColorFrame frame = (ColorFrame) elem.getColorFrame();
      return frame instanceof MultiMeasureColorFrame multi ? multi.getBrightness(elem.getVar(var))
         : frame.getBrightness();
   }

   private static final class Built {
      final EGraph graph;
      final DataSet data;
      VGraph vgraph;

      Built(EGraph graph, DataSet data) {
         this.graph = graph;
         this.data = data;
      }

      <T> T first(Class<T> type) {
         List<T> all = all(type);
         assertFalse(all.isEmpty(), "premise: a " + type.getSimpleName());
         return all.get(0);
      }

      <T> List<T> all(Class<T> type) {
         List<T> list = new ArrayList<>();

         for(int i = 0; i < graph.getElementCount(); i++) {
            if(type.isInstance(graph.getElement(i))) {
               list.add(type.cast(graph.getElement(i)));
            }
         }

         return list;
      }

      Color color(GraphElement elem, int var) {
         return ((ColorFrame) elem.getColorFrame()).getColor(data, elem.getVar(var), 0);
      }
   }

   private static final class Chart {
      VSChartInfo info;
      VSChartAggregateRef[] aggs;
      VSChartAggregateRef qty;
      Object[][] rows;

      Chart sized() {
         VSAestheticRef size = new VSAestheticRef();
         size.setDataRef(qty);
         size.setRTDataRef(qty);
         size.setVisualFrameWrapper(new LinearSizeFrameWrapper());
         info.setSizeField(size);
         info.updateChartType(false);
         return this;
      }

      Chart colorByRegion() {
         VSAestheticRef color = new VSAestheticRef();
         VSChartDimensionRef region = dim("Region");
         color.setDataRef(region);
         color.setRTDataRef(region);
         color.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
         info.setColorField(color);
         info.updateChartType(false);
         return this;
      }

      // Region on Shape: hollow shapes by default, or the filled ones
      Chart shapedByRegion(boolean filled) {
         VSAestheticRef shape = new VSAestheticRef();
         VSChartDimensionRef region = dim("Region");
         shape.setDataRef(region);
         shape.setRTDataRef(region);
         CategoricalShapeFrameWrapper wrapper = new CategoricalShapeFrameWrapper();

         if(filled) {
            wrapper.setShape(0, StyleConstants.FILLED_CIRCLE + "");
            wrapper.setShape(1, StyleConstants.FILLED_TRIANGLE + "");
            wrapper.setShape(2, StyleConstants.FILLED_SQUARE + "");
         }

         shape.setVisualFrameWrapper(wrapper);
         info.setShapeField(shape);
         info.updateChartType(false);
         return this;
      }

      Chart colorByRamp() {
         VSAestheticRef color = new VSAestheticRef();
         color.setDataRef(qty);
         color.setRTDataRef(qty);
         color.setVisualFrameWrapper(new BrightnessColorFrameWrapper());
         info.setColorField(color);
         info.updateChartType(false);
         return this;
      }
   }

   // Total [, Cost] by State, with Region and Qty available for Color and Size
   private static Chart chart(int chartType, Color... colors) {
      Chart chart = new Chart();
      String[] names = { "Total", "Cost" };
      chart.aggs = new VSChartAggregateRef[colors.length];
      chart.qty = agg("Qty", "Sum", MODERN_1);
      chart.info = new DefaultVSChartInfo();
      chart.info.setChartType(chartType);
      chart.info.setRTChartType(chartType);
      chart.info.addXField(dim("State"));

      for(int i = 0; i < colors.length; i++) {
         chart.aggs[i] = agg(names[i], "Sum", colors[i]);
         chart.info.addYField(chart.aggs[i]);
      }

      chart.info.updateChartType(false);
      Object[][] rows = new Object[4][colors.length + 3];
      rows[0][0] = "State";
      rows[0][1] = "Region";

      for(int i = 0; i < colors.length; i++) {
         rows[0][2 + i] = GraphUtil.getName(chart.aggs[i]);
      }

      rows[0][colors.length + 2] = GraphUtil.getName(chart.qty);
      String[][] who = { { "CA", "West" }, { "NY", "East" }, { "TX", "South" } };
      double[] total = { 200.0, 50.0, 1200.0 };
      double[] qty = { 3.0, 7.0, 11.0 };

      for(int r = 0; r < 3; r++) {
         rows[r + 1][0] = who[r][0];
         rows[r + 1][1] = who[r][1];

         for(int i = 0; i < colors.length; i++) {
            rows[r + 1][2 + i] = total[r] * (i + 1);
         }

         rows[r + 1][colors.length + 2] = qty[r];
      }

      chart.rows = rows;
      return chart;
   }

   // two measures on both X and Y, no dimension
   private static Chart scatterMatrix(Color c1, Color c2) {
      Chart chart = new Chart();
      VSChartAggregateRef a = agg("Total", "Sum", c1);
      VSChartAggregateRef b = agg("Cost", "Sum", c2);
      chart.aggs = new VSChartAggregateRef[] { a, b };
      chart.qty = agg("Qty", "Sum", c1);
      chart.info = new DefaultVSChartInfo();
      chart.info.setChartType(GraphTypes.CHART_POINT);
      chart.info.setRTChartType(GraphTypes.CHART_POINT);
      chart.info.addXField(a);
      chart.info.addXField(b);
      chart.info.addYField(agg("Total", "Sum", c1));
      chart.info.addYField(agg("Cost", "Sum", c2));
      chart.info.updateChartType(false);
      chart.rows = new Object[][] {
         { GraphUtil.getName(a), GraphUtil.getName(b) },
         { 200.0, 20.0 }, { 50.0, 70.0 }, { 1200.0, 11.0 },
      };
      return chart;
   }

   private static Built build(Chart chart, VizMark mark, ChartDescriptor desc, Object[][] brushed) {
      return build(chart, mark, desc, brushed, false);
   }

   // the chart as an assembly the test built, which carries its own mark
   private static Built build(Chart chart, ChartVSAssemblyInfo assemblyInfo) {
      GraphGenerator gen = GraphGenerator.getGenerator(
         assemblyInfo, null, new DefaultDataSet(chart.rows), new VariableTable(), null,
         XSourceInfo.NONE, null);
      return new Built(gen.createEGraph(), gen.getData());
   }

   private static Built build(Chart chart, VizMark mark, ChartDescriptor desc, Object[][] brushed,
                              boolean reseed)
   {
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(chart.info);
      assemblyInfo.setChartDescriptor(desc == null ? new ChartDescriptor() : desc);
      assemblyInfo.setVizMark(mark);

      if(mark != null && reseed) {
         VizModernizeUtil.reseedAfterRestore(assemblyInfo);
      }

      DefaultDataSet all = new DefaultDataSet(chart.rows);
      GraphGenerator gen = brushed == null
         ? GraphGenerator.getGenerator(assemblyInfo, null, all, new VariableTable(), null,
                                       XSourceInfo.NONE, null)
         : GraphGenerator.getGenerator(assemblyInfo, all, new DefaultDataSet(brushed),
                                       new VariableTable(), null, XSourceInfo.NONE, null);
      EGraph graph = gen.createEGraph();
      return new Built(graph, gen.getData());
   }
}
