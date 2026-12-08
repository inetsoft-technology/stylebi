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
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.geometry.ElementGeometry;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.visual.BarVO;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.filter.TextHighlight;
import inetsoft.report.internal.binding.BaseField;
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
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * A modern Gantt bar with a progress value paints the done share, from the Start end, in the
 * bar's colour and the remainder in a lighter tint of it, inside the bar's one SVG group.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttProgressRenderTest {
   private static final Color BAR = new Color(0x2E6FD8);
   private static final Color HIGHLIGHT = new Color(0xC0306A);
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
   void testHalfFilledBar() {
      Render r = render(c -> { }, row("Build", jan(2), jan(28), 0.5));
      Drawn bar = r.bar("Build");
      Color tint = BarVO.progressTint(BAR);

      assertEquals(hex(BAR), hex(bar.frame()), "premise: the bar takes the author colour");
      assertNotEquals(hex(BAR), hex(tint));
      // Start is on the left on a normal time axis
      assertRgb(BAR, r.pixel(bar.at(0.25)));
      assertRgb(BAR, r.pixel(bar.at(0.45)));
      assertRgb(tint, r.pixel(bar.at(0.55)));
      assertRgb(tint, r.pixel(bar.at(0.75)));
      assertEquals(bar.box().getCenterX(), r.boundary(bar), 1.5, "the split is at the half");
   }

   @Test
   void testZeroAndFull() {
      Render r = render(c -> { }, row("Zero", jan(2), jan(28), 0),
                        row("Full", jan(2), jan(28), 1));
      Drawn zero = r.bar("Zero");
      Drawn full = r.bar("Full");
      Color tint = BarVO.progressTint(BAR);

      for(double t : new double[] { 0.1, 0.5, 0.9 }) {
         assertRgb(tint, r.pixel(zero.at(t)));
         assertRgb(BAR, r.pixel(full.at(t)));
      }
   }

   @Test
   void testNoProgressBarIsSolid() {
      Render with = render(c -> { }, row("Build", jan(2), jan(28), null),
                           row("Test", jan(10), jan(20), null));
      Render without = render(false, c -> { },
                              new Object[] { "Build", jan(2), jan(28) },
                              new Object[] { "Test", jan(10), jan(20) });
      Drawn bar = with.bar("Build");

      assertTrue(Double.isNaN(((IntervalGeometry) bar.vo().getGeometry()).getProgress()),
                 "premise: a blank progress");

      for(double t : new double[] { 0.1, 0.3, 0.5, 0.7, 0.9 }) {
         assertRgb(BAR, with.pixel(bar.at(t)));
      }

      assertArrayEquals(without.pixels(), with.pixels(),
                        "a blank progress draws exactly as a chart without the slot");
   }

   @Test
   void testFillEndsAtTrueDateWhenClipped() {
      long min = jan(12).getTime();
      Render r = render(c -> c.start().getAxisDescriptor().setMinimum(min),
                        row("Build", jan(2), jan(28), 0.5),
                        row("Ref", jan(14), jan(24), null));
      Drawn build = r.bar("Build");
      Drawn ref = r.bar("Ref");
      // the time axis from the reference bar, which is wholly visible
      double x14 = ref.box().getMinX();
      double x24 = ref.box().getMaxX();
      double perDay = (x24 - x14) / 10;
      double trueX = x14 + perDay * (15 - 14); // jan 2 + 50% of 26 days = jan 15
      double visibleShareX = x14 + perDay * (20 - 14); // half of the visible jan 12 to 28

      assertTrue(perDay > 10, "premise: room to tell the dates apart, " + perDay);
      assertTrue(build.box().getMinX() < r.vgraph().getPlotBounds().getMinX() - perDay,
                 "premise: the axis minimum cuts the bar's Start end off");
      assertRgb(BAR, r.pixel(new Point2D(trueX - 3, build.box().getCenterY())));
      assertRgb(BarVO.progressTint(BAR), r.pixel(new Point2D(trueX + 3, build.box().getCenterY())));
      assertRgb(BarVO.progressTint(BAR),
                r.pixel(new Point2D(visibleShareX - 3, build.box().getCenterY())));
      assertEquals(trueX, r.boundary(build), 1.5, "the fill ends at the true date");
   }

   @Test
   void testReversedAxisFillsFromStart() {
      Render r = render(true, c -> { }, g -> g.getCoordinate().reflect(true),
                        row("Early", jan(2), jan(10), 0.5), row("Late", jan(20), jan(28), 0.25));
      Drawn early = r.bar("Early");
      Drawn late = r.bar("Late");
      Color tint = BarVO.progressTint(BAR);

      assertTrue(early.box().getCenterX() > late.box().getCenterX(),
                 "premise: the time axis runs right to left");
      // Start is on the right: the done share is the right part
      assertRgb(tint, r.pixel(early.at(0.25)));
      assertRgb(BAR, r.pixel(early.at(0.75)));
      assertRgb(tint, r.pixel(late.at(0.5)));
      assertRgb(BAR, r.pixel(late.at(0.9)));
      assertEquals(late.box().getMaxX() - late.box().getWidth() / 4, r.boundary(late), 1.5);
   }

   @Test
   void testTintAlwaysDistinct() {
      // about 70% toward white, alpha kept
      assertEquals(new Color(0xB3, 0xB3, 0xB3), BarVO.progressTint(Color.BLACK));
      Color tinted = BarVO.progressTint(new Color(46, 111, 216, 128));
      assertEquals(new Color(192, 212, 243, 128), tinted);

      for(Color c : new Color[] { Color.WHITE, new Color(0xF4F4F4), new Color(0xFFFDE0),
                                  new Color(0xE8F0FF), BAR, Color.BLACK, Color.YELLOW })
      {
         Color tint = BarVO.progressTint(c);
         int distance = Math.max(Math.abs(tint.getRed() - c.getRed()),
                                 Math.max(Math.abs(tint.getGreen() - c.getGreen()),
                                          Math.abs(tint.getBlue() - c.getBlue())));

         assertTrue(distance >= 24, hex(c) + " -> " + hex(tint));
         assertEquals(c.getAlpha(), tint.getAlpha());
      }

      // a near-white bar blends 25% toward black
      assertEquals(new Color(0xBF, 0xBF, 0xBF), BarVO.progressTint(Color.WHITE));
   }

   @Test
   void testHighlightColorDrivesBothParts() {
      Render r = render(c -> {
         TextHighlight h = new TextHighlight();
         h.setName("all");
         h.setForeground(HIGHLIGHT);
         AssetCondition cond = new AssetCondition(XSchema.TIME_INSTANT);
         cond.setOperation(XCondition.NULL);
         cond.setNegated(true);
         ConditionList list = new ConditionList();
         list.append(new ConditionItem(
            new ColumnRef(new AttributeRef(null, GraphUtil.getName(c.start()))), cond, 0));
         h.setConditionGroup(list);
         HighlightGroup group = new HighlightGroup();
         group.addHighlight("all", h);
         c.start().setHighlightGroup(group);
      }, row("Build", jan(2), jan(28), 0.5));
      Drawn bar = r.bar("Build");

      assertEquals(hex(HIGHLIGHT), hex(bar.frame()), "premise: the highlight colours the bar");
      assertRgb(HIGHLIGHT, r.pixel(bar.at(0.25)));
      assertRgb(BarVO.progressTint(HIGHLIGHT), r.pixel(bar.at(0.75)));
   }

   @Test
   void testTransparentBarPaintsEachPartOnce() {
      Consumer<EGraph> half = g -> {
         for(int i = 0; i < g.getElementCount(); i++) {
            if(g.getElement(i) instanceof IntervalElement elem) {
               elem.setHint(GraphElement.HINT_ALPHA, 0.5);
            }
         }
      };
      Render split = render(true, c -> { }, half, row("Build", jan(2), jan(28), 0.5));
      Render plain = render(true, c -> { }, half, row("Build", jan(2), jan(28), null));
      Drawn bar = split.bar("Build");
      Drawn solid = plain.bar("Build");
      Color plainDone = plain.pixel(solid.at(0.25));

      assertNotEquals(hex(BAR), hex(plainDone), "premise: the bar is see-through");
      assertRgb(plainDone, split.pixel(bar.at(0.25)));

      // the tint over the same background, composited once at the bar's alpha: as a plain
      // bar drawn in the tint colour
      Color tint = BarVO.progressTint(BAR);
      Render tinted = render(true, c -> ((StaticColorFrameWrapper) c.start()
         .getColorFrameWrapper()).setUserColor(tint), half,
                             row("Build", jan(2), jan(28), null));
      Drawn tintBar = tinted.bar("Build");

      assertEquals(hex(tint), hex(tintBar.frame()), "premise: a plain bar in the tint");
      assertRgb(tinted.pixel(tintBar.at(0.75)), split.pixel(bar.at(0.75)));
   }

   @Test
   void testRoundedStartEndHasNoTintHalo() {
      Consumer<Gantt> rounded = c -> c.desc().getPlotDescriptor().setBarCornerRadius(0.5);
      // Start inside the plot, clear of the axis line
      Render split = render(rounded, row("Build", jan(4), jan(28), 0.5), row("Ref", jan(2), jan(6), null));
      Render plain = render(rounded, row("Build", jan(4), jan(28), null), row("Ref", jan(2), jan(6), null));
      Rectangle2D box = split.bar("Build").box();
      int x0 = (int) Math.floor(box.getMinX()) - 1;
      int x1 = (int) Math.ceil(box.getMinX()) + 8;
      int y0 = (int) Math.floor(H - 1 - box.getMaxY()) - 1;
      int y1 = (int) Math.ceil(H - 1 - box.getMinY()) + 1;
      boolean edge = false;

      for(int y = y0; y <= y1; y++) {
         for(int x = x0; x <= x1; x++) {
            int expected = plain.image().getRGB(x, y);
            int alpha = expected >>> 24;

            edge |= alpha > 0 && alpha < 255;
            assertEquals(String.format("#%08X", expected),
                         String.format("#%08X", split.image().getRGB(x, y)),
                         "the Start end at " + x + "," + y);
         }
      }

      assertTrue(edge, "premise: the Start end has rounded, anti-aliased corners");
   }

   @Test
   void testStartAfterEndFillsFromStart() {
      // a row whose Start is after its End: the bar runs the other way from its base
      Render r = render(c -> { }, row("Back", jan(28), jan(2), 0.25));
      Drawn bar = r.bar("Back");
      Color tint = BarVO.progressTint(BAR);

      assertTrue(bar.box().getWidth() > 50, "premise: the bar is drawn");
      assertRgb(tint, r.pixel(bar.at(0.5)));
      assertRgb(BAR, r.pixel(bar.at(0.9)));
      assertEquals(bar.box().getMaxX() - bar.box().getWidth() / 4, r.boundary(bar), 1.5);
   }

   @Test
   void testSvgGroupHoldsBothRects() {
      Render r = render(c -> { }, row("Build", jan(2), jan(28), 0.5),
                        row("Test", jan(10), jan(20), 0.25));
      SVGSupport support = mock(SVGSupport.class);
      List<String> events = new ArrayList<>();
      doAnswer(inv -> events.add("begin")).when(support)
         .beginAnnotationGroup(any(), any(), any());
      doAnswer(inv -> events.add("end")).when(support).endAnnotationGroup(any());
      String tint = hex(BarVO.progressTint(BAR));

      try(MockedStatic<SVGSupport> svgStatic = mockStatic(SVGSupport.class)) {
         svgStatic.when(SVGSupport::getInstance).thenReturn(support);

         for(String task : new String[] { "Build", "Test" }) {
            Graphics2D g = spy(new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB)
                                  .createGraphics());
            doAnswer(inv -> {
               events.add("fill " + hex(((Graphics2D) inv.getMock()).getColor()));
               return inv.callRealMethod();
            }).when(g).fill(any());
            svgStatic.when(() -> SVGSupport.isSVGContext(g)).thenReturn(true);

            events.clear();
            r.bar(task).vo().paint(g);

            assertEquals(List.of("begin", "fill " + tint, "fill " + hex(BAR), "end"), events,
                         "one group holds both parts of " + task);
         }
      }
   }

   // ---- harness -----------------------------------------------------------------------------

   private record Gantt(GanttVSChartInfo info, VSChartAggregateRef start, ChartDescriptor desc) {
   }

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

      // the chart x where the bar's colour first changes along its centre line, in the plot
      double boundary(Drawn bar) {
         Rectangle2D box = bar.box();
         Rectangle2D plot = vgraph.getPlotBounds();
         int y = (int) Math.round(H - 1 - box.getCenterY());
         int from = (int) Math.ceil(Math.max(box.getMinX(), plot.getMinX())) + 3;
         int to = (int) Math.floor(Math.min(box.getMaxX(), plot.getMaxX())) - 3;
         int first = image.getRGB(from, y);

         for(int x = from + 1; x <= to; x++) {
            if(image.getRGB(x, y) != first) {
               return x;
            }
         }

         return fail("no split in the bar");
      }

      int[] pixels() {
         return image.getRGB(0, 0, W, H, null, 0, W);
      }
   }

   private static Object[] row(String task, Date start, Date end, Object progress) {
      return new Object[] { task, start, end, progress };
   }

   private static Render render(Consumer<Gantt> config, Object[]... body) {
      return render(true, config, g -> { }, body);
   }

   private static Render render(boolean progress, Consumer<Gantt> config, Object[]... body) {
      return render(progress, config, g -> { }, body);
   }

   /**
    * Paint a modern Gantt. The body's columns are Task, Start, End, then Progress when
    * progress.
    */
   private static Render render(boolean progress, Consumer<Gantt> config,
                                Consumer<EGraph> graphConfig, Object[]... body)
   {
      VSChartDimensionRef task = dim("Task");
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      VSChartAggregateRef prog = progress ? agg("Progress", "Sum") : null;
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addYField(task);
      gantt.setStartField(start);
      gantt.setEndField(end);
      gantt.setRTYFields(new ChartRef[] { task });
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);

      if(prog != null) {
         gantt.setProgressField(prog);
         gantt.setRTProgressField(prog);
      }

      ChartDescriptor desc = new ChartDescriptor();
      config.accept(new Gantt(gantt, start, desc));

      List<Object> header = new ArrayList<>(List.of("Task", GraphUtil.getName(start),
                                                    GraphUtil.getName(end)));

      if(prog != null) {
         header.add(GraphUtil.getName(prog));
      }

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
      graphConfig.accept(graph);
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
