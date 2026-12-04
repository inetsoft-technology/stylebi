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
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.PointElement;
import inetsoft.graph.geometry.ElementGeometry;
import inetsoft.graph.geometry.PointGeometry;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.visual.PointVO;
import inetsoft.graph.visual.VOText;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.DefaultTextFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.util.List;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Milestone labels of a modern Gantt go above the diamond. Two labels that would overlap are
 * staggered on two levels; a label that still collides is hidden and the milestone keeps its
 * tooltip. An edge milestone's label is shifted inward so it does not overhang the plot.
 * <p>
 * The test lives in this package (not inetsoft.graph.visual) because the placement is switched
 * on by GraphGenerator for the modern Gantt only, so the Gantt is built the way the product
 * builds it. Graph space is y-up: "above" is a larger y.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttMilestoneLabelTest {
   @Test
   void testLabelAboveDiamond() {
      Plot plot = plot(VizMark.MODERN_LIGHT,
                       new Object[] { "Build", jan(2), jan(28), jan(15), "Ship" });
      Label ship = plot.label("Ship");

      assertTrue(ship.visible());
      // y-up: the label's bottom edge is at or above the diamond's top edge
      assertTrue(ship.box().getMinY() >= ship.diamond().getMaxY() - 0.5,
                 "the label is above the diamond: " + ship.box() + " " + ship.diamond());
      assertEquals(ship.diamond().getCenterX(), ship.box().getCenterX(), 1,
                   "the label is centred over the diamond");
      assertEquals(VLabel.MOVE_NONE, ship.text().getCollisionModifier(),
                   "the free text layout does not move the placed label");
   }

   @Test
   void testCloseLabelsStaggerInTwoLevels() {
      // Beta release and Ship: the collision seen on close dates
      Plot plot = plot(VizMark.MODERN_LIGHT,
                       new Object[] { "Build", jan(2), jan(28), jan(14), "Beta release" },
                       new Object[] { "Build", jan(2), jan(28), jan(15), "Ship" });
      Label beta = plot.label("Beta release");
      Label ship = plot.label("Ship");

      assertTrue(beta.visible());
      assertTrue(ship.visible());
      assertNotEquals(beta.box().getY(), ship.box().getY(), 1,
                      "the second label is on the other level");
      assertFalse(overlaps(beta.box(), ship.box()),
                  "the staggered labels do not overprint: " + beta.box() + " " + ship.box());

      // both are still above their diamonds and centred over them
      for(Label label : List.of(beta, ship)) {
         assertTrue(label.box().getMinY() >= label.diamond().getMaxY() - 0.5);
         assertEquals(label.diamond().getCenterX(), label.box().getCenterX(), 1);
      }
   }

   @Test
   void testStillCollidingLabelHidden() {
      Plot plot = plot(VizMark.MODERN_LIGHT,
                       new Object[] { "Build", jan(2), jan(28), jan(14), "Beta release" },
                       new Object[] { "Build", jan(2), jan(28), jan(15), "Ship" },
                       new Object[] { "Build", jan(2), jan(28), jan(16), "Launch" });

      assertTrue(plot.label("Beta release").visible());
      assertTrue(plot.label("Ship").visible());

      Label launch = plot.label("Launch");
      assertFalse(launch.visible(), "both levels are taken, so the third label is not drawn");

      // the milestone itself is still drawn, with its shape and data row, so it keeps its tooltip
      PointVO point = launch.point();
      assertTrue(point.getZIndex() >= 0, "the diamond is still drawn");
      assertTrue(point.getShapes().length > 0, "the diamond keeps its tooltip area");
      int row = ((PointGeometry) point.getGeometry()).getSubRowIndex();
      assertEquals("Launch", plot.data().getData("Name", row), "the tooltip has its data row");
   }

   @Test
   void testEdgeLabelShiftedInsidePlot() {
      // decision: an edge milestone's label is shifted inward, not clipped and not hidden
      Plot plot = plot(VizMark.MODERN_LIGHT,
                       new Object[] { "Build", jan(2), jan(28), jan(2), "Project kickoff meeting" },
                       new Object[] { "Build", jan(2), jan(28), jan(28),
                                      "Final acceptance sign-off" });
      Rectangle2D bounds = plot.vgraph().getPlotBounds();

      for(String name : List.of("Project kickoff meeting", "Final acceptance sign-off")) {
         Label label = plot.label(name);

         assertTrue(label.visible(), name + " is still drawn");
         assertTrue(label.box().getMinX() >= bounds.getMinX() - 0.5,
                    name + " does not overhang the left edge: " + label.box() + " " + bounds);
         assertTrue(label.box().getMaxX() <= bounds.getMaxX() + 0.5,
                    name + " does not overhang the right edge: " + label.box() + " " + bounds);
         assertTrue(label.box().getMinY() >= label.diamond().getMaxY() - 0.5,
                    name + " is still above its diamond");
      }
   }

   @Test
   void testClassicGanttUnchanged() {
      Plot plot = plot(null,
                       new Object[] { "Build", jan(2), jan(28), jan(14), "Beta release" },
                       new Object[] { "Build", jan(2), jan(28), jan(15), "Ship" });
      PointElement milestone = null;

      for(int i = 0; i < plot.graph().getElementCount(); i++) {
         GraphElement elem = plot.graph().getElement(i);

         if(elem instanceof PointElement point &&
            "true".equals(point.getHint(PointElement.HINT_GANTT_MILESTONE)))
         {
            milestone = point;
         }
      }

      assertNotNull(milestone);
      assertNull(milestone.getHint(PointElement.HINT_GANTT_MILESTONE_LABEL_LEVELS),
                 "classic: the milestone labels keep the free text layout");
   }

   private record Label(VOText text, PointVO point) {
      boolean visible() {
         return text.getZIndex() >= 0;
      }

      Rectangle2D box() {
         return text.getBounds();
      }

      Rectangle2D diamond() {
         return point.getBounds();
      }
   }

   private record Plot(EGraph graph, VGraph vgraph, DataSet data) {
      Label label(String name) {
         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            if(vgraph.getVisual(i) instanceof VOText text &&
               text.getElementVO() instanceof PointVO point &&
               isMilestone(point) &&
               name.equals(data.getData("Name",
                  ((PointGeometry) point.getGeometry()).getSubRowIndex())))
            {
               return new Label(text, point);
            }
         }

         return fail("no milestone label " + name);
      }

      private static boolean isMilestone(PointVO point) {
         GraphElement elem = ((ElementGeometry) point.getGeometry()).getElement();
         return "true".equals(elem.getHint(PointElement.HINT_GANTT_MILESTONE));
      }
   }

   // a little horizontal gap counts as touching, as the placement does
   private static boolean overlaps(Rectangle2D a, Rectangle2D b) {
      return a.getMinX() < b.getMaxX() && b.getMinX() < a.getMaxX() &&
         a.getMinY() + 1 < b.getMaxY() && b.getMinY() + 1 < a.getMaxY();
   }

   private static Plot plot(VizMark mark, Object[]... body) {
      VSChartDimensionRef task = dim("Task");
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      VSChartAggregateRef due = agg("Due", "Max");
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addYField(task);
      gantt.setStartField(start);
      gantt.setEndField(end);
      gantt.setRTYFields(new ChartRef[] { task });
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);
      gantt.setMilestoneField(due);
      gantt.setRTMilestoneField(due);
      // the Text slot labels the milestones with their name
      start.setTextField(aesthetic("Name"));
      due.setTextField(aesthetic("Name"));

      Object[][] rows = new Object[body.length + 1][];
      rows[0] = new Object[] { "Task", GraphUtil.getName(start), GraphUtil.getName(end),
                               GraphUtil.getName(due), "Name" };
      System.arraycopy(body, 0, rows, 1, body.length);

      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(gantt);
      info.setChartDescriptor(new ChartDescriptor());
      info.setVizMark(mark);
      GraphGenerator gen = GraphGenerator.getGenerator(info, null, new DefaultDataSet(rows),
                                                       new VariableTable(), null,
                                                       XSourceInfo.NONE, SIZE);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(gen.getData(), 0, 0, SIZE.width, SIZE.height);
      return new Plot(graph, vgraph, gen.getData());
   }

   private static VSAestheticRef aesthetic(String column) {
      VSChartDimensionRef dim = dim(column);
      VSAestheticRef ref = new VSAestheticRef();
      ref.setDataRef(dim);
      ref.setRTDataRef(dim);
      ref.setVisualFrameWrapper(new DefaultTextFrameWrapper());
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
