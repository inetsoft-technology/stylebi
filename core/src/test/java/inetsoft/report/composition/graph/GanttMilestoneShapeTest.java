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
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.element.PointElement;
import inetsoft.graph.geometry.PointGeometry;
import inetsoft.graph.guide.legend.LegendGroup;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.visual.*;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The shape of a Gantt milestone: a field bound to it gives each value its own shape and a
 * legend, and an image is sized and colored only when the author sets a size or color.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttMilestoneShapeTest {
   @Test
   void boundFieldGivesEachValueItsShapeAndALegend() {
      due.setShapeField(shapeField());
      assertShapePerStatus(plot(null, rows()));
   }

   @Test
   void boundFieldAppliesWithoutAStaticShape() {
      due.setShapeFrame(null);
      due.setShapeField(shapeField());
      assertShapePerStatus(plot(null, rows()));
   }

   @Test
   void unsizedImageIsDrawnAtItsNaturalSize() {
      due.setShapeFrame(new StaticShapeFrame(image()));
      List<Milestone> milestones = plot(null, rows()).milestones();

      assertEquals(3, milestones.size());

      for(Milestone milestone : milestones) {
         assertEquals(IMAGE_SIZE, milestone.width(), 0.5, "the image keeps its own size");
      }
   }

   @Test
   void brushedImagesWithASizeKeepOneSize() {
      due.setShapeFrame(new StaticShapeFrame(image()));
      StaticSizeFrameWrapper size = new StaticSizeFrameWrapper();
      size.setSize(20);
      size.setChanged(true);
      due.setSizeFrameWrapper(size);

      Object[][] all = rows();
      List<Milestone> milestones = plot(all, new Object[][] { all[0], all[1] }).milestones();
      double[] selected = widths(milestones, false);
      double[] unselected = widths(milestones, true);

      assertTrue(selected.length > 0, "the brushed milestone is drawn");
      assertTrue(unselected.length > 0, "the other milestones are drawn");
      assertNotEquals(IMAGE_SIZE, selected[0], 0.5, "the size of the author is applied");

      for(double width : unselected) {
         assertEquals(selected[0], width, 0.5, "brushing does not change the size");
      }
   }

   private static void assertShapePerStatus(Plot plot) {
      ShapeFrame frame = plot.milestoneElement().getShapeFrame();
      assertNotNull(frame);
      assertEquals("Status", frame.getField(), "the bound field drives the milestone shape");

      Map<Object, GShape> shapes = new HashMap<>();
      List<Milestone> milestones = plot.milestones();
      assertEquals(3, milestones.size());

      for(Milestone milestone : milestones) {
         GShape first = shapes.putIfAbsent(milestone.status(), milestone.shape());
         assertTrue(first == null || first.equals(milestone.shape()),
                    "one shape for " + milestone.status());
      }

      assertEquals(Set.of("Done", "Late"), shapes.keySet());
      assertNotEquals(shapes.get("Done"), shapes.get("Late"), "each value has its own shape");

      List<VisualFrame> legends = plot.shapeLegends();
      assertEquals(1, legends.size(), "one shape legend: " + legends);
      assertEquals("Status", legends.get(0).getField());
      assertEquals(Set.of("Done", "Late"), Set.of(legends.get(0).getValues()));
   }

   private static double[] widths(List<Milestone> milestones, boolean all) {
      return milestones.stream()
         .filter(m -> m.all() == all)
         .mapToDouble(Milestone::width)
         .toArray();
   }

   /**
    * Plot the chart.
    * @param all  all the rows if the chart is brushed, null if it is not.
    * @param rows the rows, only the selected ones if the chart is brushed.
    */
   private Plot plot(Object[][] all, Object[][] rows) {
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addYField(task);
      gantt.setRTYFields(new ChartRef[] { task });
      gantt.setStartField(start);
      gantt.setRTStartField(start);
      gantt.setEndField(end);
      gantt.setRTEndField(end);
      gantt.setMilestoneField(due);
      gantt.setRTMilestoneField(due);

      ChartVSAssemblyInfo assembly = new ChartVSAssemblyInfo();
      assembly.setVSChartInfo(gantt);
      assembly.setChartDescriptor(new ChartDescriptor());

      GraphGenerator gen = GraphGenerator.getGenerator(
         assembly, all == null ? null : dataSet(all), dataSet(rows), new VariableTable(), null,
         XSourceInfo.NONE, SIZE);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(gen.getData(), 0, 0, SIZE.width, SIZE.height);
      return new Plot(gen.getData(), graph, vgraph);
   }

   // the type a chart query returns; a brushed chart prefixes its measures
   private DataSet dataSet(Object[][] rows) {
      return new VSDataSet(new DefaultTableLens(rows),
                           new VSDataRef[] { task, start, end, due, dim("Status") });
   }

   private Object[][] rows() {
      return new Object[][] {
         { "Task", GraphUtil.getName(start), GraphUtil.getName(end), GraphUtil.getName(due),
           "Status" },
         { "Gamma", jan(5), jan(25), jan(8), "Done" },
         { "Gamma", jan(5), jan(25), jan(20), "Late" },
         { "Beta", jan(3), jan(15), jan(12), "Done" },
      };
   }

   // a milestone drawn by the plot; all is true for the unselected marks of a brushed chart
   private record Milestone(boolean all, Object status, GShape shape, double width) {
   }

   private record Plot(DataSet data, EGraph graph, VGraph vgraph) {
      PointElement milestoneElement() {
         for(int i = 0; i < graph.getElementCount(); i++) {
            if(graph.getElement(i) instanceof PointElement point) {
               return point;
            }
         }

         return fail("no milestone element");
      }

      List<Milestone> milestones() {
         List<Milestone> milestones = new ArrayList<>();

         for(VisualObject vo : GTool.getVOs(vgraph)) {
            if(vo instanceof PointVO point && point.getGeometry() instanceof PointGeometry geom) {
               boolean all = geom.getVar() != null &&
                  geom.getVar().startsWith(ElementVO.ALL_PREFIX);
               milestones.add(new Milestone(
                  all, data.getData("Status", geom.getSubRowIndex()), geom.getShape(0),
                  point.getShapes()[0].getBounds2D().getWidth()));
            }
         }

         return milestones;
      }

      List<VisualFrame> shapeLegends() {
         List<VisualFrame> frames = new ArrayList<>();
         LegendGroup legends = vgraph.getLegendGroup();

         for(int i = 0; legends != null && i < legends.getLegendCount(); i++) {
            VisualFrame frame = legends.getLegend(i).getVisualFrame();

            if(frame instanceof ShapeFrame) {
               frames.add(frame);
            }
         }

         return frames;
      }
   }

   private static GShape image() {
      return new GShape.ImageShape(
         new BufferedImage(IMAGE_SIZE, IMAGE_SIZE, BufferedImage.TYPE_INT_ARGB));
   }

   private static VSAestheticRef shapeField() {
      VSChartDimensionRef status = dim("Status");
      VSAestheticRef ref = new VSAestheticRef();
      ref.setDataRef(status);
      ref.setRTDataRef(status);
      ref.setVisualFrameWrapper(new CategoricalShapeFrameWrapper());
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

   private final VSChartDimensionRef task = dim("Task");
   private final VSChartAggregateRef start = agg("Start", "Min");
   private final VSChartAggregateRef end = agg("End", "Max");
   private final VSChartAggregateRef due = agg("Due", "Max");
   private static final int IMAGE_SIZE = 40;
   private static final Dimension SIZE = new Dimension(600, 400);
}
