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
import inetsoft.graph.aesthetic.DefaultTextFrame;
import inetsoft.graph.aesthetic.StaticSizeFrame;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.geometry.ElementGeometry;
import inetsoft.graph.geometry.IntervalGeometry;
import inetsoft.graph.visual.BarVO;
import inetsoft.graph.visual.ElementVO;
import inetsoft.graph.visual.GanttBaselineStrip;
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
 * A modern Gantt bar with a baseline paints a thin strip spanning the baseline dates in the
 * free space under the bar, inside the bar's own SVG group, and never moves the bar.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttBaselineRenderTest {
   private static final Color BAR = new Color(0x2E6FD8);
   private static final Color FIXED = new Color(0xC0306A);
   private static final Color GRAY = GanttBaselineStrip.DEFAULT_COLOR;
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
   void testStripBelowBarSpansBaselineDates() {
      Object[][] rows = { row("Build", jan(4), jan(24), null, jan(2), jan(20)),
                          row("Ref", jan(2), jan(28), null, null, null) };
      Render r = render(Opts.baseline(), rows);
      Render plain = render(Opts.plain(), rows);
      Rectangle2D bar = r.bar("Build").box();
      Rectangle2D strip = r.strip("Build");
      Axis axis = r.axis("Ref", 2, 28);

      assertNotNull(strip, "a strip for a row with both baseline dates");
      assertNull(r.strip("Ref"), "no strip for a row without a baseline");
      // the strip hangs below the bar (chart y is up), after the gap
      assertEquals(bar.getMinY() - GanttBaselineStrip.GAP_PX, strip.getMaxY(), 1.0);
      assertEquals(GanttBaselineStrip.stripHeight(bar.getHeight()), strip.getHeight(), 1.0);
      assertEquals(axis.x(2), strip.getMinX(), 1.0, "from the baseline start");
      assertEquals(axis.x(20), strip.getMaxX(), 1.0, "to the baseline end");

      // painted: below the bar where the bar is not, and nothing past the baseline end
      assertRgb(GRAY, r.pixel(axis.x(3), strip.getCenterY()));
      assertRgb(GRAY, r.pixel(axis.x(12), strip.getCenterY()));
      assertNotEquals(hex(GRAY), hex(r.pixel(axis.x(22), strip.getCenterY())));

      // the gap between the bar's painted edge and the strip, in pixel rows
      int col = (int) Math.floor(axis.x(12));
      int barRow = r.lastRow(col, Render.row(bar.getMaxY()), BAR);
      int stripRow = r.firstRow(col, barRow, GRAY);
      assertEquals(GanttBaselineStrip.GAP_PX, stripRow - barRow - 1, 1, "the gap rows");

      // the bar and the rest of the chart are as without the baseline bound
      assertSameOutside(plain, r, grow(strip, 1));
   }

   @Test
   void testBarDoesNotMoveWhenBaselineBound() {
      Object[][] rows = { row("Build", jan(4), jan(24), null, jan(2), jan(20)),
                          row("Blank", jan(6), jan(18), null, null, null),
                          row("Ref", jan(2), jan(28), null, null, null) };
      Render r = render(Opts.baseline(), rows);
      Render plain = render(Opts.plain(), rows);

      for(String task : new String[] { "Build", "Blank", "Ref" }) {
         assertEquals(plain.bar(task).box(), r.bar(task).box(), task);
         assertEquals(plain.bar(task).vo().getBounds(), r.bar(task).vo().getBounds(), task);
      }

      assertNull(r.strip("Blank"));
   }

   @Test
   void testStripHiddenInTinyLaneAndWhenSizeFrameFillsLane() {
      List<Object[]> many = new ArrayList<>();

      for(int i = 0; i < 70; i++) {
         many.add(row(String.format("T%02d", i), jan(2), jan(28), null, jan(3), jan(20)));
      }

      Object[][] tiny = many.toArray(new Object[0][]);
      Render r = render(Opts.baseline(), tiny);
      Render plain = render(Opts.plain(), tiny);

      assertTrue(r.bar("T10").box().getHeight() < 4, "premise: a tiny lane");
      assertNull(r.strip("T10"));
      assertArrayEquals(plain.pixels(), r.pixels(), "no strip drawn in a tiny lane");

      List<Object[]> eight = new ArrayList<>();

      for(int i = 0; i < 8; i++) {
         eight.add(row("T" + i, jan(2), jan(28), null, jan(3), jan(20)));
      }

      Object[][] rows = eight.toArray(new Object[0][]);
      Render half = render(Opts.baseline(), rows);
      Consumer<EGraph> fillLane = g -> {
         StaticSizeFrame frame = new StaticSizeFrame(30);
         frame.setSmallest(1);
         frame.setLargest(30);
         frame.setMax(30);

         for(int i = 0; i < g.getElementCount(); i++) {
            if(g.getElement(i) instanceof IntervalElement elem) {
               elem.setSizeFrame(frame);
            }
         }
      };
      Opts fill = Opts.baseline();
      fill.graph = fillLane;
      Opts fillPlain = Opts.plain();
      fillPlain.graph = fillLane;
      Render full = render(fill, rows);

      assertNotNull(half.strip("T3"), "premise: the default half-lane bar has room");
      assertTrue(full.bar("T3").box().getHeight() > half.bar("T3").box().getHeight() * 1.5,
                 "premise: the size frame fills the lane");
      assertNull(full.strip("T3"), "no room under a bar that fills its lane");
      assertArrayEquals(render(fillPlain, rows).pixels(), full.pixels(),
                        "no strip drawn under a bar that fills its lane");
   }

   @Test
   void testStripEndsAtTrueDateWhenAxisClips() {
      long min = jan(12).getTime();
      Opts opts = Opts.baseline();
      opts.config = c -> c.start().getAxisDescriptor().setMinimum(min);
      Render r = render(opts, row("Build", jan(2), jan(28), null, jan(2), jan(16)),
                        row("Ref", jan(14), jan(24), null, null, null));
      Axis axis = r.axis("Ref", 14, 24);
      Rectangle2D strip = r.strip("Build");

      assertTrue(strip.getMinX() < r.vgraph().getPlotBounds().getMinX() - axis.perDay(),
                 "premise: the axis minimum cuts the strip's start off");
      assertEquals(axis.x(16), strip.getMaxX(), 1.0, "the strip ends at the true date");
      assertRgb(GRAY, r.pixel(axis.x(16) - 3, strip.getCenterY()));
      assertNotEquals(hex(GRAY), hex(r.pixel(axis.x(16) + 3, strip.getCenterY())));
   }

   @Test
   void testReversedAxisRunsFromRightEnd() {
      Opts opts = Opts.baseline();
      opts.graph = g -> g.getCoordinate().reflect(true);
      Render r = render(opts, row("Early", jan(2), jan(10), null, jan(4), jan(12)),
                        row("Late", jan(20), jan(28), null, null, null));
      Rectangle2D early = r.bar("Early").box();
      Rectangle2D strip = r.strip("Early");
      double perDay = early.getWidth() / 8;

      assertTrue(early.getCenterX() > r.bar("Late").box().getCenterX(),
                 "premise: the time axis runs right to left");
      // jan 2 is the bar's right end
      assertEquals(early.getMaxX() - 2 * perDay, strip.getMaxX(), 1.0, "jan 4 on the right");
      assertEquals(early.getMinX() - 2 * perDay, strip.getMinX(), 1.0, "jan 12 on the left");
      assertTrue(strip.getMaxY() < early.getMinY(), "still below the bar");
      assertRgb(GRAY, r.pixel(strip.getCenterX(), strip.getCenterY()));

      int col = (int) Math.floor(early.getCenterX());
      int barRow = r.lastRow(col, Render.row(early.getMaxY()), BAR);
      assertTrue(r.firstRow(col, barRow, GRAY) > barRow, "painted below the bar");
   }

   @Test
   void testZeroLengthBaselineIsTwoPxTick() {
      Render r = render(Opts.baseline(), row("Build", jan(2), jan(28), null, jan(10), jan(10)));
      Rectangle2D bar = r.bar("Build").box();
      Rectangle2D strip = r.strip("Build");
      double x10 = bar.getMinX() + bar.getWidth() * 8 / 26;

      assertEquals(2, strip.getWidth(), 0.01);
      assertEquals(x10, strip.getCenterX(), 1.0);
      assertTrue(r.count(strip, GRAY) > 0, "the tick is painted");
   }

   @Test
   void testReversedBaselineDrawnBetweenDates() {
      Render r = render(Opts.baseline(), row("Back", jan(2), jan(28), null, jan(20), jan(5)));
      Rectangle2D bar = r.bar("Back").box();
      Rectangle2D strip = r.strip("Back");
      double perDay = bar.getWidth() / 26;

      assertEquals(bar.getMinX() + 3 * perDay, strip.getMinX(), 1.0);
      assertEquals(bar.getMinX() + 18 * perDay, strip.getMaxX(), 1.0);
      assertRgb(GRAY, r.pixel(strip.getCenterX(), strip.getCenterY()));
   }

   @Test
   void testStripCornersRoundedWithRadiusCapped() {
      // the strip starts clear of the axis line
      Object[] row = row("Build", jan(4), jan(24), null, jan(6), jan(20));
      Opts rounded = Opts.baseline();
      rounded.config = c -> c.desc().getPlotDescriptor().setBarCornerRadius(0.5);
      Render round = render(rounded, row);
      Render square = render(Opts.baseline(), row);
      Rectangle2D strip = round.strip("Build");
      Rectangle2D strip0 = square.strip("Build");

      assertEquals(strip0, strip, "rounding does not move the strip");
      // the bar's half-thickness radius is capped to the strip's: its ends are half circles
      assertRgb(GRAY, square.pixel(strip.getMinX() + 1.5, strip.getMaxY() - 1.5));
      assertNotEquals(hex(GRAY), hex(round.pixel(strip.getMinX() + 0.5, strip.getMaxY() - 0.5)));
      assertNotEquals(hex(GRAY), hex(round.pixel(strip.getMinX() + 0.5, strip.getMinY() + 0.5)));
      assertRgb(GRAY, round.pixel(strip.getMinX() + strip.getHeight() + 1, strip.getCenterY()));
   }

   @Test
   void testOneSlotAloneDrawsNoStrip() {
      Object[][] rows = { row("Build", jan(4), jan(24), null, jan(2), jan(20)),
                          row("Ref", jan(2), jan(28), null, null, null) };
      Render plain = render(Opts.plain(), rows);

      for(boolean startOnly : new boolean[] { true, false }) {
         Opts opts = Opts.baseline();
         opts.baselineStart = startOnly;
         opts.baselineEnd = !startOnly;
         Render r = render(opts, rows);

         assertNull(r.strip("Build"));
         assertArrayEquals(plain.pixels(), r.pixels(), "a lone slot draws as before");
      }
   }

   @Test
   void testStripOnlyRowDrawsStripAtSameHeightAsOthers() {
      Render r = render(Opts.baseline(), row("Build", jan(4), jan(24), null, jan(2), jan(20)),
                        row("Launch", null, null, null, jan(6), jan(26)));
      BarVO launch = r.vo("Launch");
      Rectangle2D lane = launch.getBounds();
      Rectangle2D build = r.bar("Build").vo().getBounds();
      Rectangle2D strip = r.strip("Launch");
      Rectangle2D buildStrip = r.strip("Build");

      assertTrue(((IntervalGeometry) launch.getGeometry()).isStripOnly(), "premise");
      assertEquals(buildStrip.getHeight(), strip.getHeight(), 0.01);
      assertEquals(build.getMinY() - buildStrip.getMaxY(), lane.getMinY() - strip.getMaxY(), 0.01,
                   "the strips line up under their lanes");
      assertRgb(GRAY, r.pixel(strip.getCenterX(), strip.getCenterY()));
      // no bar is drawn where the strip-only row's bar would be
      assertEquals(0, r.count(lane, BAR));
      assertEquals(0, r.count(shrink(lane, 1), GRAY));
   }

   @Test
   void testFollowBarColorAndBaselineOnlyUsesFixed() {
      Object[][] rows = { row("Build", jan(4), jan(24), null, jan(2), jan(20)),
                          row("Launch", null, null, null, jan(6), jan(26)) };
      Opts follow = Opts.baseline();
      follow.config = c -> c.info().setBaselineFollowsBar(true);
      Render r = render(follow, rows);

      assertRgb(BarVO.progressTint(BAR), r.stripPixel("Build"));
      assertRgb(GRAY, r.stripPixel("Launch"));

      Opts followFixed = Opts.baseline();
      followFixed.config = c -> {
         c.info().setBaselineFollowsBar(true);
         c.info().setBaselineColor(FIXED);
      };
      r = render(followFixed, rows);
      assertRgb(BarVO.progressTint(BAR), r.stripPixel("Build"));
      assertRgb(FIXED, r.stripPixel("Launch"), "a strip-only row uses the fixed color");

      Opts fixed = Opts.baseline();
      fixed.config = c -> c.info().setBaselineColor(FIXED);
      r = render(fixed, rows);
      assertRgb(FIXED, r.stripPixel("Build"));
      assertRgb(FIXED, r.stripPixel("Launch"));
   }

   @Test
   void testProgressFillStaysOnBarOnly() {
      Opts opts = Opts.baseline();
      opts.progress = true;
      Render r = render(opts, row("Build", jan(2), jan(28), 0.5, jan(2), jan(28)),
                        row("Launch", null, null, 0.5, jan(2), jan(28)));
      Drawn bar = r.bar("Build");
      Rectangle2D strip = r.strip("Build");
      Color tint = BarVO.progressTint(BAR);

      assertRgb(BAR, r.pixel(bar.box().getMinX() + bar.box().getWidth() * 0.25,
                             bar.box().getCenterY()));
      assertRgb(tint, r.pixel(bar.box().getMinX() + bar.box().getWidth() * 0.75,
                              bar.box().getCenterY()));

      for(double t : new double[] { 0.1, 0.25, 0.5, 0.75, 0.9 }) {
         assertRgb(GRAY, r.pixel(strip.getMinX() + strip.getWidth() * t, strip.getCenterY()));
      }

      Rectangle2D lane = r.vo("Launch").getBounds();
      assertEquals(0, r.count(lane, BAR), "no progress fill on a strip-only row");
      assertEquals(0, r.count(lane, tint));
      assertRgb(GRAY, r.stripPixel("Launch"));
   }

   @Test
   void testSvgGroupHoldsStrip() {
      Render r = render(Opts.baseline(), row("Build", jan(4), jan(24), null, jan(2), jan(20)),
                        row("Launch", null, null, null, jan(6), jan(26)));
      SVGSupport support = mock(SVGSupport.class);
      List<String> events = new ArrayList<>();
      doAnswer(inv -> events.add("begin")).when(support)
         .beginAnnotationGroup(any(), any(), any());
      doAnswer(inv -> events.add("end")).when(support).endAnnotationGroup(any());

      try(MockedStatic<SVGSupport> svgStatic = mockStatic(SVGSupport.class)) {
         svgStatic.when(SVGSupport::getInstance).thenReturn(support);

         Map<String, List<String>> expected = Map.of(
            "Build", List.of("begin", "fill " + hex(BAR), "fill " + hex(GRAY), "end"),
            "Launch", List.of("begin", "fill " + hex(GRAY), "end"));

         for(String task : expected.keySet()) {
            Graphics2D g = spy(new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB)
                                  .createGraphics());
            doAnswer(inv -> {
               events.add("fill " + hex(((Graphics2D) inv.getMock()).getColor()));
               return inv.callRealMethod();
            }).when(g).fill(any());
            svgStatic.when(() -> SVGSupport.isSVGContext(g)).thenReturn(true);

            events.clear();
            r.vo(task).paint(g);

            assertEquals(expected.get(task), events, "one group holds the strip of " + task);
         }
      }
   }

   @Test
   void testHitAreaForStripOnlyIsTheStripRect() {
      Render r = render(Opts.baseline(), row("Build", jan(4), jan(24), null, jan(2), jan(20)),
                        row("Launch", null, null, null, jan(6), jan(26)),
                        row("Ref", jan(2), jan(28), null, null, null));
      Render plain = render(Opts.plain(), row("Build", jan(4), jan(24), null, null, null),
                            row("Launch", jan(6), jan(26), null, null, null),
                            row("Ref", jan(2), jan(28), null, null, null));
      Shape[] launch = r.vo("Launch").getShapes();
      Shape[] build = r.vo("Build").getShapes();
      Rectangle2D hit = launch[0].getBounds2D();

      assertEquals(1, launch.length);
      assertEquals(r.strip("Launch"), hit, "the strip's own rectangle");
      // the hit rect is where the strip is painted, and nothing is painted just outside it
      assertRgb(GRAY, r.pixel(hit.getCenterX(), hit.getCenterY()));
      assertNotEquals(hex(GRAY), hex(r.pixel(hit.getCenterX(), hit.getMaxY() + 2)), "above");
      assertNotEquals(hex(GRAY), hex(r.pixel(hit.getCenterX(), hit.getMinY() - 2)), "below");
      assertNotEquals(hex(GRAY), hex(r.pixel(hit.getMinX() - 2, hit.getCenterY())), "left");
      assertNotEquals(hex(GRAY), hex(r.pixel(hit.getMaxX() + 2, hit.getCenterY())), "right");

      // a bar's hit area is the bar, as without the baseline, then its strip
      assertEquals(2, build.length);
      assertEquals(plain.vo("Build").getShapes()[0].getBounds2D(), build[0].getBounds2D());
      assertEquals(r.strip("Build"), build[1].getBounds2D());
      assertEquals(1, r.vo("Ref").getShapes().length, "a bar without a strip is the bar alone");
   }

   @Test
   void testBarWithoutVisibleStripIsTheBarAlone() {
      // a lone slot draws no strip, so the bar's hit area is the bar alone
      Opts opts = Opts.baseline();
      opts.baselineEnd = false;
      Render r = render(opts, row("Build", jan(4), jan(24), null, jan(2), jan(20)));
      Render plain = render(Opts.plain(), row("Build", jan(4), jan(24), null, null, null));

      assertEquals(1, r.vo("Build").getShapes().length);
      assertEquals(plain.vo("Build").getShapes()[0].getBounds2D(),
                   r.vo("Build").getShapes()[0].getBounds2D());
   }

   @Test
   void testBrushedChartDrawsOneStripPerTask() {
      Object[][] rows = { row("Build", jan(4), jan(24), null, jan(2), jan(20)),
                          row("Launch", null, null, null, jan(6), jan(26)),
                          row("Ref", jan(2), jan(28), null, null, null) };
      Opts unbrushed = Opts.baseline();
      unbrushed.measures = true;
      Render plain = render(unbrushed, rows);
      Opts brush = Opts.baseline();
      brush.brushed = Set.of("Build", "Launch");
      Render r = render(brush, rows);

      for(String task : new String[] { "Build", "Launch" }) {
         List<BarVO> vos = r.vos(task);
         assertEquals(2, vos.size(), "premise: a brushed bar overlays the bar of " + task);

         // the all-data bar is the base, the brushed bar overlays it (thinner, centred)
         BarVO base = vos.stream().filter(v -> isAll(v)).findFirst().orElseThrow();
         BarVO over = vos.stream().filter(v -> !isAll(v)).findFirst().orElseThrow();
         Rectangle2D baseBox = base.getBounds();
         Rectangle2D strip = base.getBaselineStripBounds();

         assertTrue(over.getBounds().getHeight() < baseBox.getHeight(),
                    "premise: the brushed bar overlays the base bar of " + task);
         assertNull(over.getBaselineStripBounds(), "the base's strip stands for the overlay");
         assertNotNull(strip, task);
         // the base's strip, as without the brush: the baseline dates under the base bar
         assertEquals(plain.strip(task).getMinX(), strip.getMinX(), 0.01, task);
         assertEquals(plain.strip(task).getMaxX(), strip.getMaxX(), 0.01, task);
         assertEquals(baseBox.getMinY() - GanttBaselineStrip.GAP_PX, strip.getMaxY(), 0.01, task);

         // painted once: one strip-colored fill over both bars
         List<Color> fills = fills(vos);
         assertEquals(1, fills.stream().filter(c -> sameRgb(GRAY, c)).count(),
                      task + " " + fills.stream().map(GanttBaselineRenderTest::hex).toList());
      }

      // a strip-only row under an overlay paints its strip and no bar
      assertEquals(1, fills(r.vos("Launch")).size(), "the strip-only row's one fill");
   }

   @Test
   void testStripOnlyRowHasNoLabel() {
      Object[][] rows = { row("Build", jan(4), jan(24), null, jan(2), jan(20)),
                          row("Launch", null, null, null, jan(6), jan(26)) };
      Opts text = Opts.baseline();
      text.graph = g -> {
         for(int i = 0; i < g.getElementCount(); i++) {
            if(g.getElement(i) instanceof IntervalElement elem) {
               elem.setTextFrame(new DefaultTextFrame("Task"));
            }
         }
      };
      Render r = render(text, rows);
      Render none = render(Opts.baseline(), rows);

      assertNotNull(r.vo("Build").getVOText(), "premise: a bar is labeled");
      assertNull(r.vo("Launch").getVOText(), "a strip-only row has no label");

      // no text painted in the strip-only row's lane, across the whole chart
      Rectangle2D lane = r.vo("Launch").getBounds();
      Rectangle2D band = new Rectangle2D.Double(0, lane.getMinY() - 2, W, lane.getHeight() + 4);
      int y0 = Render.row(band.getMaxY());
      int y1 = Render.row(band.getMinY());

      for(int y = Math.max(0, y0); y <= Math.min(H - 1, y1); y++) {
         for(int x = 0; x < W; x++) {
            assertEquals(none.image().getRGB(x, y), r.image().getRGB(x, y),
                         "the pixel at " + x + "," + y);
         }
      }
   }

   // the colors each bar fills with when painted, in order
   private static List<Color> fills(List<BarVO> vos) {
      List<Color> fills = new ArrayList<>();

      for(BarVO vo : vos) {
         Graphics2D g = spy(new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB).createGraphics());
         doAnswer(inv -> {
            fills.add(((Graphics2D) inv.getMock()).getColor());
            return inv.callRealMethod();
         }).when(g).fill(any());
         vo.paint(g);
      }

      return fills;
   }

   // the bar plots the unbrushed (all) data
   private static boolean isAll(BarVO vo) {
      return ((ElementGeometry) vo.getGeometry()).getElement().getVar(0)
         .startsWith(ElementVO.ALL_PREFIX);
   }

   private static boolean sameRgb(Color a, Color b) {
      return b != null && (a.getRGB() & 0xFFFFFF) == (b.getRGB() & 0xFFFFFF);
   }

   // ---- harness -----------------------------------------------------------------------------

   private static final class Opts {
      boolean progress;
      boolean baselineStart = true;
      boolean baselineEnd = true;
      // the tasks a brush selects, null when the chart is not brushed
      Set<String> brushed;
      // the aggregates are measures in the data, as in a viewsheet's (always when brushed)
      boolean measures;
      Consumer<Gantt> config = c -> { };
      Consumer<EGraph> graph = g -> { };

      static Opts baseline() {
         return new Opts();
      }

      static Opts plain() {
         Opts opts = new Opts();
         opts.baselineStart = opts.baselineEnd = false;
         return opts;
      }
   }

   private record Gantt(GanttVSChartInfo info, VSChartAggregateRef start, ChartDescriptor desc) {
   }

   // a painted bar: its visual, its frame colour and its box in chart coordinates (y up)
   private record Drawn(BarVO vo, Color frame, Rectangle2D box) {
   }

   // the time axis read from a bar with known dates
   private record Axis(double x0, int day0, double perDay) {
      double x(double day) {
         return x0 + (day - day0) * perDay;
      }
   }

   private record Render(VGraph vgraph, DataSet data, BufferedImage image) {
      BarVO vo(String task) {
         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            if(vgraph.getVisual(i) instanceof BarVO bar &&
               bar.getGeometry() instanceof IntervalGeometry g &&
               g.getElement() instanceof IntervalElement &&
               task.equals(data.getData("Task", g.getSubRowIndex())))
            {
               return bar;
            }
         }

         return fail("no bar for " + task);
      }

      // every bar of the task: on a brushed chart, the all-data bar and the brushed overlay
      List<BarVO> vos(String task) {
         List<BarVO> list = new ArrayList<>();

         for(int i = 0; i < vgraph.getVisualCount(); i++) {
            if(vgraph.getVisual(i) instanceof BarVO bar &&
               bar.getGeometry() instanceof IntervalGeometry g &&
               g.getElement() instanceof IntervalElement &&
               task.equals(data.getData("Task", g.getSubRowIndex())))
            {
               list.add(bar);
            }
         }

         return list;
      }

      Drawn bar(String task) {
         BarVO bar = vo(task);
         return new Drawn(bar, ((ElementGeometry) bar.getGeometry()).getColor(0),
                          bar.getShapes()[0].getBounds2D());
      }

      Rectangle2D strip(String task) {
         return vo(task).getBaselineStripBounds();
      }

      Color stripPixel(String task) {
         Rectangle2D strip = strip(task);
         assertNotNull(strip, "a strip for " + task);
         return pixel(strip.getCenterX(), strip.getCenterY());
      }

      Axis axis(String task, int from, int to) {
         Rectangle2D box = bar(task).box();
         return new Axis(box.getMinX(), from, box.getWidth() / (to - from));
      }

      Color pixel(double x, double y) {
         return new Color(image.getRGB((int) Math.floor(x), row(y)), true);
      }

      // the image row of a chart y
      static int row(double y) {
         return (int) Math.round(H - 1 - y);
      }

      // the first image row from the row down the column painted the colour
      int firstRow(int x, int from, Color color) {
         for(int y = from; y < H; y++) {
            if(image.getRGB(x, y) == color.getRGB()) {
               return y;
            }
         }

         return fail("no " + hex(color) + " in column " + x);
      }

      // the last image row of the run of the colour that starts down the column from the row
      int lastRow(int x, int from, Color color) {
         int y = firstRow(x, from, color);

         while(y + 1 < H && image.getRGB(x, y + 1) == color.getRGB()) {
            y++;
         }

         return y;
      }

      // the pixels painted the colour inside a box in chart coordinates
      int count(Rectangle2D box, Color color) {
         int count = 0;

         for(int x = (int) Math.floor(box.getMinX()); x <= (int) Math.ceil(box.getMaxX()); x++) {
            for(int y = row(box.getMaxY()); y <= row(box.getMinY()); y++) {
               if(x >= 0 && x < W && y >= 0 && y < H && image.getRGB(x, y) == color.getRGB()) {
                  count++;
               }
            }
         }

         return count;
      }

      int[] pixels() {
         return image.getRGB(0, 0, W, H, null, 0, W);
      }
   }

   // a dataset whose columns but the Task are measures
   private static final class MeasureDataSet extends DefaultDataSet {
      MeasureDataSet(Object[][] rows) {
         super(rows);
      }

      @Override
      protected boolean isMeasure0(String col) {
         return !"Task".equals(col);
      }
   }

   // every pixel outside the box (chart coordinates) is the same in both images
   private static void assertSameOutside(Render expected, Render actual, Rectangle2D box) {
      int x0 = (int) Math.floor(box.getMinX());
      int x1 = (int) Math.ceil(box.getMaxX());
      int y0 = Render.row(box.getMaxY());
      int y1 = Render.row(box.getMinY());

      for(int y = 0; y < H; y++) {
         for(int x = 0; x < W; x++) {
            if(x >= x0 && x <= x1 && y >= y0 && y <= y1) {
               continue;
            }

            assertEquals(String.format("#%08X", expected.image().getRGB(x, y)),
                         String.format("#%08X", actual.image().getRGB(x, y)),
                         "the pixel at " + x + "," + y);
         }
      }
   }

   private static Rectangle2D grow(Rectangle2D box, double by) {
      return new Rectangle2D.Double(box.getX() - by, box.getY() - by,
                                    box.getWidth() + 2 * by, box.getHeight() + 2 * by);
   }

   private static Rectangle2D shrink(Rectangle2D box, double by) {
      return grow(box, -by);
   }

   private static Object[] row(String task, Date start, Date end, Object progress,
                               Date baselineStart, Date baselineEnd)
   {
      return new Object[] { task, start, end, progress, baselineStart, baselineEnd };
   }

   /**
    * Paint a modern Gantt. Each body row is Task, Start, End, Progress, Baseline Start,
    * Baseline End; the columns of the unbound fields are dropped.
    */
   private static Render render(Opts opts, Object[]... body) {
      VSChartDimensionRef task = dim("Task");
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      VSChartAggregateRef prog = opts.progress ? agg("Progress", "Sum") : null;
      VSChartAggregateRef bls = opts.baselineStart ? agg("BaselineStart", "Min") : null;
      VSChartAggregateRef ble = opts.baselineEnd ? agg("BaselineEnd", "Max") : null;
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

      if(bls != null) {
         gantt.setBaselineStartField(bls);
         gantt.setRTBaselineStartField(bls);
      }

      if(ble != null) {
         gantt.setBaselineEndField(ble);
         gantt.setRTBaselineEndField(ble);
      }

      ChartDescriptor desc = new ChartDescriptor();
      opts.config.accept(new Gantt(gantt, start, desc));

      List<Object> header = new ArrayList<>(List.of("Task", GraphUtil.getName(start),
                                                    GraphUtil.getName(end)));
      List<Integer> cols = new ArrayList<>(List.of(0, 1, 2));

      if(prog != null) {
         header.add(GraphUtil.getName(prog));
         cols.add(3);
      }

      if(bls != null) {
         header.add(GraphUtil.getName(bls));
         cols.add(4);
      }

      if(ble != null) {
         header.add(GraphUtil.getName(ble));
         cols.add(5);
      }

      Object[][] rows = new Object[body.length + 1][];
      rows[0] = header.toArray();

      for(int i = 0; i < body.length; i++) {
         Object[] full = body[i];
         rows[i + 1] = cols.stream().map(c -> full[c]).toArray();
      }

      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(gantt);
      info.setChartDescriptor(desc);
      info.setVizMark(VizMark.MODERN_LIGHT);

      Dimension size = new Dimension(W, H);
      DataSet all = null;
      DataSet data = opts.measures ? new MeasureDataSet(rows) : new DefaultDataSet(rows);

      // a brushed chart plots all rows and, over them, the rows of the brushed tasks. the
      // aggregates are measures, as in a viewsheet's data, so a brushed bar finds the bar it
      // overlays by its task
      if(opts.brushed != null) {
         all = new MeasureDataSet(rows);
         data = new MeasureDataSet(Arrays.stream(rows)
            .filter(r -> r == rows[0] || opts.brushed.contains(r[0]))
            .toArray(Object[][]::new));
      }

      GraphGenerator gen = GraphGenerator.getGenerator(info, all, data, new VariableTable(),
                                                       null, XSourceInfo.NONE, size);
      EGraph graph = gen.createEGraph();
      opts.graph.accept(graph);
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

   private static void assertRgb(Color expected, Color actual, String msg) {
      assertEquals(hex(expected), hex(actual), msg);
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
