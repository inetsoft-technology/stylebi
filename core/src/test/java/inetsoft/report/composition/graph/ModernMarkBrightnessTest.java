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
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.*;
import inetsoft.graph.guide.legend.LegendGroup;
import inetsoft.graph.guide.legend.LegendItem;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.StaticColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Line and point marks draw their colour at 0.75 brightness, except on a modern dark chart and
 * for a modern Gantt milestone, which draw the palette colour as is.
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

   @AfterEach
   void reset() {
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
   void aModernLightLineIsStillDarkened() {
      assertEquals(darkened(MODERN_1), drawn(GraphTypes.CHART_LINE, VizMark.MODERN_LIGHT, MODERN_1));
   }

   @Test
   void aModernLightPointIsStillDarkened() {
      assertEquals(darkened(MODERN_1), drawn(GraphTypes.CHART_POINT, VizMark.MODERN_LIGHT, MODERN_1));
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

      assertEquals(2, swatches.size(), "premise: the bars' and the milestone's entries");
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
}
