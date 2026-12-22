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
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.geometry.ElementGeometry;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.visual.BarVO;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.StaticColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.*;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * A Gantt summary bar (a collapsed group's roll-up) paints as a plain bar in the summary color,
 * with no end caps, and still paints its progress split.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttSummaryRenderTest {
   private static final Color BAR = new Color(0x2E6FD8);
   private static final Color SUMMARY = new Color(0x3D4A5E);
   private static final int W = 600;
   private static final int H = 300;

   // the batik SVG support is not on the test classpath; seed a stub and restore the cache after
   private SVGSupport savedSvgSupport;

   @BeforeEach
   void stubSvgSupport() {
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = mock(SVGSupport.class);
   }

   @AfterEach
   void reset() {
      SVGSupport._CACHE[0] = savedSvgSupport;
   }

   @Test
   void aSummaryBarPaintsInTheSummaryColor() {
      Render r = render(true, row("Group", jan(2), jan(28), null));
      Drawn bar = r.bar("Group");
      IntervalGeometry geom = (IntervalGeometry) bar.vo().getGeometry();

      assertEquals(hex(BAR), hex(bar.frame()), "premise: the aesthetic color is not the summary");
      assertTrue(geom.isSummary());
      assertEquals(SUMMARY, geom.getSummaryColor());

      for(double t : new double[] { 0.2, 0.5, 0.8 }) {
         assertRgb(SUMMARY, r.pixel(bar.at(t)));
      }
   }

   @Test
   void aSummaryBarHasNoEndCaps() {
      Render summary = render(true, row("Group", jan(2), jan(28), null));
      Render normal = render(false, row("Group", jan(2), jan(28), null));
      Rectangle2D box = summary.bar("Group").box();

      assertEquals(normal.bar("Group").box(), box, "premise: the same bar");

      // background just over and under a normal bar, near each end and in the middle
      int top = (int) Math.floor(H - 1 - box.getMaxY());
      int bottom = (int) Math.ceil(H - 1 - box.getMinY());
      int left = (int) Math.floor(box.getMinX()) + 2;
      int right = (int) Math.ceil(box.getMaxX()) - 3;
      int mid = (int) Math.round(box.getCenterX());

      for(int x : new int[] { left, right, mid }) {
         for(int y : new int[] { top - 1, top - 2, bottom, bottom + 1 }) {
            assertEquals(0, normal.image().getRGB(x, y) >>> 24,
                         "premise: a normal bar has background at x=" + x + ", y=" + y);
         }
      }

      int barPixels = 0;

      // the same image but for the bar's color
      for(int y = 0; y < H; y++) {
         for(int x = 0; x < W; x++) {
            int rgb = normal.image().getRGB(x, y);

            if(rgb == BAR.getRGB()) {
               rgb = SUMMARY.getRGB();
               barPixels++;
            }

            assertEquals(rgb, summary.image().getRGB(x, y), "no cap at x=" + x + ", y=" + y);
         }
      }

      assertTrue(barPixels > 0, "premise: the bar is painted");
   }

   @Test
   void aSummaryBarKeepsItsProgressSplit() {
      Render r = render(true, row("Group", jan(2), jan(28), 0.5));
      Drawn bar = r.bar("Group");
      Color tint = BarVO.progressTint(SUMMARY);

      assertRgb(SUMMARY, r.pixel(bar.at(0.25)));
      assertRgb(SUMMARY, r.pixel(bar.at(0.45)));
      assertRgb(tint, r.pixel(bar.at(0.55)));
      assertRgb(tint, r.pixel(bar.at(0.75)));
   }

   @Test
   void aNormalBarIsUnchanged() {
      Render r = render(false, row("Group", jan(2), jan(28), 0.5));
      Drawn bar = r.bar("Group");
      IntervalGeometry geom = (IntervalGeometry) bar.vo().getGeometry();
      Rectangle2D box = bar.box();
      int top = (int) Math.floor(H - 1 - box.getMaxY());
      int left = (int) Math.floor(box.getMinX()) + 2;

      assertFalse(geom.isSummary());
      assertNull(geom.getSummaryColor());
      assertRgb(BAR, r.pixel(bar.at(0.25)));
      assertRgb(BarVO.progressTint(BAR), r.pixel(bar.at(0.75)));
      assertEquals(0, r.image().getRGB(left, top - 1) >>> 24, "nothing above a normal bar");

      // a one pixel strip against the bar's edge, whichever way the edge rounds; the count holds
      // because the bar is 32 px thick at this size
      long rows = IntStream.range(top - 4, top + (int) box.getHeight() + 4)
         .filter(y -> r.image().getRGB(left, y) >>> 24 != 0).count();
      assertEquals(Math.round(box.getHeight()), rows, "only the bar's own rows are painted");
   }

   // ---- harness -----------------------------------------------------------------------------

   private record Point2D(double x, double y) {
   }

   // a painted bar: its visual, its frame colour and its box in chart coordinates (y up)
   private record Drawn(BarVO vo, Color frame, Rectangle2D box) {
      // the point at a share of the bar's length from its left, on its centre line
      Point2D at(double t) {
         return new Point2D(box.getMinX() + box.getWidth() * t, box.getCenterY());
      }
   }

   private record Render(VGraph vgraph, DataSet data, BufferedImage image) {
      Drawn bar(String task) {
         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            if(vgraph.getVisual(i) instanceof BarVO bar &&
               bar.getGeometry() instanceof IntervalGeometry g &&
               g.getElement() instanceof IntervalElement &&
               task.equals(data.getData("Task", g.getSubRowIndex())))
            {
               return new Drawn(bar, ((ElementGeometry) g).getColor(0),
                                bar.getShapes()[0].getBounds2D());
            }
         }

         return fail("no bar for " + task);
      }

      Color pixel(Point2D p) {
         int x = (int) Math.floor(p.x());
         int y = (int) Math.round(H - 1 - p.y());
         return new Color(image.getRGB(x, y), true);
      }
   }

   private static Object[] row(String task, Date start, Date end, Object progress) {
      return new Object[] { task, start, end, progress };
   }

   /**
    * Paint a modern Gantt with Task, Start, End and Progress columns, its bar elements marked as
    * summary bars in the summary color when summary.
    */
   private static Render render(boolean summary, Object[]... body) {
      VSChartDimensionRef task = dim("Task");
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      VSChartAggregateRef prog = agg("Progress", "Sum");
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addYField(task);
      gantt.setStartField(start);
      gantt.setEndField(end);
      gantt.setProgressField(prog);
      gantt.setRTYFields(new ChartRef[] { task });
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);
      gantt.setRTProgressField(prog);

      ChartDescriptor desc = new ChartDescriptor();
      List<Object> header = new ArrayList<>(List.of("Task", GraphUtil.getName(start),
                                                    GraphUtil.getName(end),
                                                    GraphUtil.getName(prog)));
      Object[][] rows = new Object[body.length + 1][];
      rows[0] = header.toArray();
      System.arraycopy(body, 0, rows, 1, body.length);

      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(gantt);
      info.setChartDescriptor(desc);
      info.setVizMark(VizMark.MODERN_LIGHT);

      Dimension size = new Dimension(W, H);
      GraphGenerator gen = GraphGenerator.getGenerator(info, null, new DefaultDataSet(rows),
                                                       new VariableTable(), null,
                                                       XSourceInfo.NONE, size);
      EGraph graph = gen.createEGraph();

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(summary && graph.getElement(i) instanceof IntervalElement elem) {
            elem.setSummary(true);
            elem.setSummaryColor(SUMMARY);
         }
      }

      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, W, H);
      BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      vgraph.paintGraph(g, false);
      g.dispose();
      return new Render(vgraph, gen.getData(), image);
   }

   private static void assertRgb(Color expected, Color actual) {
      assertEquals(hex(expected), hex(actual));
   }

   private static String hex(Color c) {
      return c == null ? "null" : String.format("#%08X", c.getRGB());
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
      ((StaticColorFrameWrapper) agg.getColorFrameWrapper()).setUserColor(BAR);
      return agg;
   }
}
