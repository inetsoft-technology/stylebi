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
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.element.PointElement;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.visual.BarVO;
import inetsoft.graph.visual.PointVO;
import inetsoft.graph.visual.VisualObject;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.List;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * With a milestone bound, Shape and Text drive only the milestone diamonds, the bars keep a
 * color only when its field has one value per bar, and the color legend is one block without
 * entries from rows that have no milestone.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttMilestoneAestheticScopeTest {
   @Test
   void testMilestoneSizeDoesNotChangeTheBars() {
      for(VizMark mark : new VizMark[] { null, VizMark.MODERN_LIGHT }) {
         double[] minHeights = new double[3];
         double[] barHeights = new double[3];
         double[] diamonds = new double[3];
         double[] sizes = { 9, 14, 25 };

         for(int i = 0; i < sizes.length; i++) {
            Gantt g = gantt(true, mark);
            StaticSizeFrameWrapper bars = new StaticSizeFrameWrapper();
            bars.setSize(20);
            g.start.setSizeFrameWrapper(bars);
            StaticSizeFrameWrapper milestones = new StaticSizeFrameWrapper();
            milestones.setSize(sizes[i]);
            g.due.setSizeFrameWrapper(milestones);
            GraphGenerator gen = g.generator();
            EGraph graph = gen.createEGraph();
            VGraph vgraph = Plotter.getPlotter(graph)
               .plotAndLayout(gen.getData(), 0, 0, SIZE.width, SIZE.height);
            minHeights[i] = vgraph.getMinPlotHeight();

            for(VisualObject vo : GTool.getVOs(vgraph)) {
               if(vo instanceof BarVO bar) {
                  barHeights[i] = bar.getShapes()[0].getBounds2D().getHeight();
               }
               else if(vo instanceof PointVO point) {
                  diamonds[i] = point.getShapes()[0].getBounds2D().getHeight();
               }
            }
         }

         assertTrue(diamonds[1] > diamonds[0] && diamonds[2] > diamonds[1],
                    "the milestone size sizes the diamond, mark " + mark + ": " +
                    Arrays.toString(diamonds));
         assertEquals(minHeights[0], minHeights[1], 0, "min plot height, mark " + mark);
         assertEquals(minHeights[0], minHeights[2], 0, "min plot height, mark " + mark);
         assertEquals(barHeights[0], barHeights[1], 0, "bar thickness, mark " + mark);
         assertEquals(barHeights[0], barHeights[2], 0, "bar thickness, mark " + mark);
      }
   }

   @Test
   void testBarsHaveNoShapeOrTextFrame() {
      Gantt g = gantt(true);
      // Shape and Text bound to Name for both the bars and the milestone, as "all" binds them
      g.start.setShapeField(aesthetic("Name", new CategoricalTextureFrameWrapper()));
      g.start.setTextField(aesthetic("Name", new DefaultTextFrameWrapper()));
      g.due.setShapeField(aesthetic("Name", new CategoricalShapeFrameWrapper()));
      g.due.setTextField(aesthetic("Name", new DefaultTextFrameWrapper()));
      EGraph graph = g.generator().createEGraph();
      IntervalElement bar = bar(graph);
      PointElement point = milestone(graph);

      assertNull(bar.getTextFrame(), "the Text slot labels only the milestones");
      assertTrue(bar.getTextureFrame() == null || bar.getTextureFrame().getField() == null,
                 "the Shape slot does not texture the bars");
      // a static outline shape is how every bar is drawn; only a bound shape is the author's
      assertTrue(bar.getShapeFrame() == null || bar.getShapeFrame().getField() == null,
                 "the bars carry no bound shape");
      assertNotNull(point.getShapeFrame());
      assertEquals("Name", point.getShapeFrame().getField(), "the milestone keeps its shape");
      assertNotNull(point.getTextFrame(), "the milestone keeps its text");
      assertEquals("Name", point.getTextFrame().getField());
   }

   @Test
   void testBarLevelTextLabelsTheBars() {
      Gantt g = gantt(true);
      // the task has one value for each bar, as the TC number of a progress dashboard does
      g.start.setTextField(aesthetic("Task", new DefaultTextFrameWrapper()));
      g.due.setTextField(aesthetic("Task", new DefaultTextFrameWrapper()));
      EGraph graph = g.generator().createEGraph();

      assertNotNull(bar(graph).getTextFrame(), "a bar-level Text field labels the bars");
      assertEquals("Task", bar(graph).getTextFrame().getField());
      assertEquals("Task", milestone(graph).getTextFrame().getField(),
                   "and still labels the milestones");
   }

   @Test
   void testBarLevelTextOnTheBarsAloneLabelsThem() {
      Gantt g = gantt(true);
      g.start.setTextField(aesthetic("Task", new DefaultTextFrameWrapper()));
      g.due.setTextField(null);
      EGraph graph = g.generator().createEGraph();

      assertNotNull(bar(graph).getTextFrame());
      assertEquals("Task", bar(graph).getTextFrame().getField());
   }

   @Test
   void testEmptyMilestoneRowsAddNoLegendEntries() {
      Gantt g = gantt(true);
      // Status changes from milestone to milestone, so it means nothing for a whole bar
      g.start.setColorField(aesthetic("Status", new CategoricalColorFrameWrapper()));
      g.due.setColorField(aesthetic("Status", new CategoricalColorFrameWrapper()));
      Plot plot = g.plot();

      assertNull(bar(plot.graph).getColorFrame().getField(),
                 "a per-milestone color does not color the bars");
      List<VisualFrame> legends = colorLegends(plot.graph);
      assertEquals(1, legends.size(), "one color legend block: " + legends);
      List<Object> values = Arrays.asList(legends.get(0).getValues());
      assertTrue(values.contains("Done"), values.toString());
      assertTrue(values.contains("Late"), values.toString());
      assertFalse(values.contains("Unscheduled"), "a row without a milestone adds no entry");
   }

   @Test
   void testBarLevelColorKeepsColoringTheBars() {
      Gantt g = gantt(true);
      g.start.setColorField(aesthetic("Task", new CategoricalColorFrameWrapper()));
      g.due.setColorField(aesthetic("Task", new CategoricalColorFrameWrapper()));
      Plot plot = g.plot();
      IntervalElement bar = bar(plot.graph);
      PointElement point = milestone(plot.graph);

      assertEquals("Task", bar.getColorFrame().getField(), "the task colors its bar as today");
      assertEquals("Task", point.getColorFrame().getField());
      List<VisualFrame> legends = colorLegends(plot.graph);
      assertEquals(1, legends.size(), "bars and milestones share one block: " + legends);
      // the bars use every task, so the task without a milestone keeps its entry
      assertTrue(Arrays.asList(legends.get(0).getValues()).contains("Alpha"));
   }

   @Test
   void testNoColorFieldShowsOneMilestoneEntry() {
      Gantt g = gantt(true);
      Plot plot = g.plot();
      String due = GraphUtil.getName(g.due);

      assertInstanceOf(StaticColorFrame.class, bar(plot.graph).getColorFrame(),
                       "the bars add no entry");
      List<VisualFrame> legends = colorLegends(plot.graph);
      assertEquals(1, legends.size(), "no generic Measures block, one milestone block: " + legends);
      VisualFrame legend = legends.get(0);
      assertArrayEquals(new Object[] { due }, legend.getValues(), "one entry, the milestone");
      assertSame(legend, milestone(plot.graph).getColorFrame(), "the milestone owns the entry");
      assertEquals(GraphUtil.getCaption(g.due),
                   legend.getLegendSpec().getTextFrame().getText(due),
                   "labelled with the milestone's name");
   }

   @Test
   void testEmptyMilestoneRowsAddNoShapeEntries() {
      Gantt g = gantt(true);
      // Color unbound, Shape bound to Status on the milestone
      g.due.setShapeField(aesthetic("Status", new CategoricalShapeFrameWrapper()));
      Plot plot = g.plot();
      VisualFrame shapes = milestone(plot.graph).getShapeFrame();

      assertEquals("Status", shapes.getField());
      List<Object> values = Arrays.asList(shapes.getValues());
      assertTrue(values.contains("Done"), values.toString());
      assertFalse(values.contains("Unscheduled"), "a row without a milestone adds no entry");
      assertTrue(Arrays.stream(plot.graph.getVisualFrames())
                    .filter(f -> f instanceof ShapeFrame)
                    .noneMatch(f -> Arrays.asList(f.getValues()).contains("Unscheduled")),
                 "no shape legend lists Unscheduled");
   }

   @Test
   void testClassicGanttKeepsItsFrames() {
      Gantt g = gantt(true, null);
      g.start.setShapeField(aesthetic("Name", new CategoricalTextureFrameWrapper()));
      g.start.setTextField(aesthetic("Name", new DefaultTextFrameWrapper()));
      EGraph graph = g.generator().createEGraph();
      IntervalElement bar = bar(graph);

      assertNotNull(bar.getTextureFrame(), "classic: the bars keep the Shape texture");
      assertEquals("Name", bar.getTextureFrame().getField());
      assertNotNull(bar.getTextFrame(), "classic: the bars keep the Text labels");
      // classic keeps the per-measure colors behind the "Measures" legend
      assertInstanceOf(MultiMeasureColorFrame.class, bar.getColorFrame());
      assertInstanceOf(MultiMeasureColorFrame.class, milestone(graph).getColorFrame());
   }

   @Test
   void testWithoutMilestoneBarsKeepShapeAndText() {
      Gantt g = gantt(false);
      g.start.setShapeField(aesthetic("Name", new CategoricalTextureFrameWrapper()));
      g.start.setTextField(aesthetic("Name", new DefaultTextFrameWrapper()));
      EGraph graph = g.generator().createEGraph();
      IntervalElement bar = bar(graph);

      assertNotNull(bar.getTextureFrame(), "no milestone bound: unchanged");
      assertEquals("Name", bar.getTextureFrame().getField());
      assertNotNull(bar.getTextFrame(), "no milestone bound: unchanged");
   }

   private record Plot(EGraph graph) {
   }

   private record Gantt(GanttVSChartInfo info, VSChartAggregateRef start,
                        VSChartAggregateRef due, Object[][] rows, VizMark mark)
   {
      GraphGenerator generator() {
         ChartVSAssemblyInfo assembly = new ChartVSAssemblyInfo();
         assembly.setVSChartInfo(info);
         assembly.setChartDescriptor(new ChartDescriptor());
         assembly.setVizMark(mark);
         return GraphGenerator.getGenerator(assembly, null, new DefaultDataSet(rows),
                                            new VariableTable(), null, XSourceInfo.NONE, SIZE);
      }

      Plot plot() {
         GraphGenerator gen = generator();
         EGraph graph = gen.createEGraph();
         Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, SIZE.width, SIZE.height);
         return new Plot(graph);
      }
   }

   // the scoping is for the modern look
   private static Gantt gantt(boolean milestone) {
      return gantt(milestone, VizMark.MODERN_LIGHT);
   }

   private static Gantt gantt(boolean milestone, VizMark mark) {
      VSChartDimensionRef task = dim("Task");
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      VSChartAggregateRef due = milestone ? agg("Due", "Max") : null;
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addYField(task);
      gantt.setStartField(start);
      gantt.setEndField(end);
      gantt.setRTYFields(new ChartRef[] { task });
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);

      if(due != null) {
         gantt.setMilestoneField(due);
         gantt.setRTMilestoneField(due);
      }

      Object[][] rows = {
         { "Task", GraphUtil.getName(start), GraphUtil.getName(end),
           milestone ? GraphUtil.getName(due) : "Due", "Status", "Name" },
         // Gamma's one bar has two milestones with different statuses
         { "Gamma", jan(5), jan(25), jan(8), "Done", "Kickoff" },
         { "Gamma", jan(5), jan(25), jan(20), "Late", "Review" },
         // Alpha has no milestone
         { "Alpha", jan(2), jan(10), null, "Unscheduled", null },
      };

      return new Gantt(gantt, start, due, rows, mark);
   }

   private static IntervalElement bar(EGraph graph) {
      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof IntervalElement bar) {
            return bar;
         }
      }

      return fail("no bar element");
   }

   private static PointElement milestone(EGraph graph) {
      for(int i = 0; i < graph.getElementCount(); i++) {
         GraphElement elem = graph.getElement(i);

         if(elem instanceof PointElement point &&
            "true".equals(point.getHint(PointElement.HINT_GANTT_MILESTONE)))
         {
            return point;
         }
      }

      return fail("no milestone element");
   }

   // the color legend blocks the plotted chart shows
   private static List<VisualFrame> colorLegends(EGraph graph) {
      return Arrays.stream(graph.getVisualFrames())
         .filter(frame -> frame instanceof ColorFrame)
         .toList();
   }

   private static VSAestheticRef aesthetic(String column, VisualFrameWrapper wrapper) {
      VSChartDimensionRef dim = dim(column);
      VSAestheticRef ref = new VSAestheticRef();
      ref.setDataRef(dim);
      ref.setRTDataRef(dim);
      ref.setVisualFrameWrapper(wrapper);
      return ref;
   }

   private static Date jan(int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(2026, Calendar.JANUARY, day);
      return cal.getTime();
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef agg(String name, String formula) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue(formula);
      return agg;
   }

   private static final Dimension SIZE = new Dimension(400, 240);
}
