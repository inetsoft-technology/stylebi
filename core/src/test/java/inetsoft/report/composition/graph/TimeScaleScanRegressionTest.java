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
import inetsoft.graph.VContainer;
import inetsoft.graph.VGraph;
import inetsoft.graph.Visualizable;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.coord.FacetCoord;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.coord.TileCoord;
import inetsoft.graph.scale.Scale;
import inetsoft.graph.scale.TimeScale;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression fixtures for the time scale initialisation done when a faceted chart sets up its
 * tiles (VSDataSet.prepareGraph, called from RectCoord.initScales for every tile).
 *
 * Each fixture records what a chart with a time axis looks like once laid out (the scales and
 * the visuals) and how many cells were read from the data set to get there. The layout is
 * the behaviour to keep: a change to how the scales are initialised must leave it identical.
 * The read count is the cost to bring down: it grows with tiles x rows today.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class TimeScaleScanRegressionTest {
   @BeforeAll
   static void utc() {
      saved = TimeZone.getDefault();
      TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
   }

   @AfterAll
   static void restoreZone() {
      TimeZone.setDefault(saved);
   }

   private static TimeZone saved;

   @Test
   void classicGanttOneDim() {
      check("gantt-1dim-classic");
   }

   @Test
   void classicGanttTwoDims() {
      check("gantt-2dim-classic");
   }

   @Test
   void classicGanttTwoDimsWithMilestone() {
      check("gantt-2dim-milestone");
   }

   @Test
   void modernGanttTwoDims() {
      check("gantt-2dim-modern");
   }

   @Test
   void classicGanttThreeDims() {
      check("gantt-3dim-classic");
   }

   /**
    * The same chart plotted twice gives the same scales and visuals: nothing is carried from
    * one plot to the next through the shared scale objects.
    */
   @Test
   void plottingTwiceGivesTheSameLayout() {
      for(Fixture f : fixtures()) {
         assertEquals(f.run().snapshot, f.run().snapshot, f.name);
      }
   }

   private static void check(String name) {
      Fixture f = fixtures().stream().filter(x -> x.name.equals(name)).findFirst().orElseThrow();
      Expected expected = EXPECTED.get(name);
      Result r = f.run();
      // the bounds depend on the installed fonts, so they are printed for comparing runs on
      // one machine, not asserted
      System.err.println("[SNAP] " + name + " tiles=" + r.tiles + " reads=" + r.reads + " " +
                         r.boundsDigest + "\n" + r.snapshot);
      assertEquals(expected.tiles, r.tiles, name + " tiles");
      assertEquals(expected.snapshot, r.snapshot + "\n", name + " scales and visuals");
      assertTrue(r.reads <= expected.maxReads,
                 name + " reads " + r.reads + " > " + expected.maxReads);
   }

   /*
    * Layout bounds digests printed as [SNAP] ... boundsHash= by this test, recorded before the
    * time scale initialisation was changed. They depend on the installed fonts, so they are not
    * asserted. On the machine they were taken on (2026-12-09), the same values after a change
    * mean the layout did not move:
    *    gantt-1dim-classic     -3794703316757131083
    *    gantt-2dim-classic     -7679731260329943649
    *    gantt-2dim-milestone   -3250270386804334089
    *    gantt-2dim-modern      -1426771617327362309
    *    gantt-3dim-classic     6915242221654560107
    */

   /**
    * What each fixture lays out today, and the cells read from the data set to get there.
    * reads is the cost measured before the time scale is initialised once instead of once per
    * tile per sub data set; lower it as the cost comes down, never raise it.
    */
   private static final Map<String, Expected> EXPECTED = Map.of(
      "gantt-2dim-classic", new Expected(10, 850,
         "facet CategoricalScale[fields=[Area],n=10] x1\n" +
         "facet CategoricalScale[fields=[Task],n=0] x1\n" +
         "facet CategoricalScale[fields=[],n=0] x1\n" +
         "facet TimeScale[min=1672531170000,max=1773792030000,ticks=27] x1\n" +
         "rect x=CategoricalScale[fields=[Task],n=3] y=TimeScale[min=1672531170000,max=1773792030000,ticks=27] x10\n" +
         "visuals={GraphVO=10, GridLine=13, VGraph=1}\n"),
      "gantt-3dim-classic", new Expected(19, 1852,
         "facet CategoricalScale[fields=[Area],n=0] x1\n" +
         "facet CategoricalScale[fields=[Area],n=2] x1\n" +
         "facet CategoricalScale[fields=[Area],n=3] x4\n" +
         "facet CategoricalScale[fields=[Site],n=5] x1\n" +
         "facet CategoricalScale[fields=[Task],n=0] x6\n" +
         "facet CategoricalScale[fields=[],n=0] x7\n" +
         "facet TimeScale[min=1672531170000,max=1808265630000,ticks=27] x6\n" +
         "rect x=CategoricalScale[fields=[Task],n=1] y=TimeScale[min=1672531170000,max=1808265630000,ticks=27] x1\n" +
         "rect x=CategoricalScale[fields=[Task],n=3] y=TimeScale[min=1672531170000,max=1808265630000,ticks=27] x13\n" +
         "visuals={GraphVO=14, GridLine=17, VGraph=1}\n"),
      "gantt-2dim-milestone", new Expected(10, 1160,
         "facet CategoricalScale[fields=[Area],n=10] x1\n" +
         "facet CategoricalScale[fields=[Task],n=0] x1\n" +
         "facet CategoricalScale[fields=[],n=0] x1\n" +
         "facet TimeScale[min=1672531170000,max=1773792030000,ticks=27] x1\n" +
         "rect x=CategoricalScale[fields=[Task],n=3] y=TimeScale[min=1672531170000,max=1773792030000,ticks=27] x10\n" +
         "visuals={GraphVO=10, GridLine=13, VGraph=1}\n"),
      "gantt-2dim-modern", new Expected(10, 850,
         "facet CategoricalScale[fields=[Area],n=10] x1\n" +
         "facet CategoricalScale[fields=[Task],n=0] x1\n" +
         "facet CategoricalScale[fields=[],n=0] x1\n" +
         "facet TimeScale[min=1672531200000,max=1773792000000,ticks=13] x1\n" +
         "rect x=CategoricalScale[fields=[Task],n=3] y=TimeScale[min=1672531200000,max=1773792000000,ticks=13] x10\n" +
         "visuals={GraphVO=10, GridLine=13, VGraph=1}\n"),
      "gantt-1dim-classic", new Expected(0, 298,
         "rect x=CategoricalScale[fields=[Task],n=30] y=TimeScale[min=1672531170000,max=1773792030000,ticks=27] x1\n" +
         "visuals={BarVO=30, GridLine=27, VGraph=1}\n"));

   private record Expected(int tiles, long maxReads, String snapshot) {
   }

   private static List<Fixture> fixtures() {
      List<Fixture> list = new ArrayList<>();
      list.add(new Fixture("gantt-1dim-classic", 1, 30, false, false));
      list.add(new Fixture("gantt-2dim-classic", 2, 30, false, false));
      list.add(new Fixture("gantt-2dim-milestone", 2, 30, true, false));
      list.add(new Fixture("gantt-2dim-modern", 2, 30, false, true));
      list.add(new Fixture("gantt-3dim-classic", 3, 40, false, false));
      return list;
   }

   /**
    * One chart to build, plot and describe.
    */
   private static final class Fixture {
      Fixture(String name, int ydims, int rows, boolean milestone, boolean modern) {
         this.name = name;
         this.ydims = ydims;
         this.rows = rows;
         this.milestone = milestone;
         this.modern = modern;
      }

      Result run() {
         String[] dims = { "Site", "Area", "Task" };
         String[] ycols = Arrays.copyOfRange(dims, dims.length - ydims, dims.length);
         VSChartAggregateRef start = agg("Start", "Min");
         VSChartAggregateRef end = agg("End", "Max");
         VSChartAggregateRef due = milestone ? agg("Due", "Max") : null;
         GanttVSChartInfo gantt = new GanttVSChartInfo();
         gantt.setChartType(GraphTypes.CHART_GANTT);
         gantt.setRTChartType(GraphTypes.CHART_GANTT);
         ChartRef[] yrefs = new ChartRef[ycols.length];

         for(int i = 0; i < ycols.length; i++) {
            yrefs[i] = dim(ycols[i]);
            gantt.addYField(yrefs[i]);
         }

         gantt.setStartField(start);
         gantt.setEndField(end);
         gantt.setRTYFields(yrefs);
         gantt.setRTStartField(start);
         gantt.setRTEndField(end);

         if(due != null) {
            gantt.setMilestoneField(due);
            gantt.setRTMilestoneField(due);
         }

         int cols = ycols.length + 2 + (due != null ? 1 : 0);
         Object[][] body = new Object[rows + 1][cols];
         int c = 0;

         for(String col : ycols) {
            body[0][c++] = col;
         }

         body[0][c++] = GraphUtil.getName(start);
         body[0][c++] = GraphUtil.getName(end);

         if(due != null) {
            body[0][c] = GraphUtil.getName(due);
         }

         // every row is its own task, spread over sites and areas; start dates are seconds
         // apart on some rows (as in the field report) and years apart on others
         for(int r = 0; r < rows; r++) {
            c = 0;

            for(int d = 0; d < ycols.length; d++) {
               int group = (int) Math.pow(3, ycols.length - 1 - d);
               body[r + 1][c++] = ycols[d] + " " + String.format("%02d", r / Math.max(1, group));
            }

            long t0 = 1672531200000L + r * (r % 2 == 0 ? 1000L : 40L * 86400000L);
            body[r + 1][c++] = new Date(t0);
            body[r + 1][c++] = new Date(t0 + (5L + r % 11) * 86400000L);

            if(due != null) {
               body[r + 1][c] = new Date(t0 + 2L * 86400000L);
            }
         }

         ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
         info.setVSChartInfo(gantt);
         info.setChartDescriptor(new ChartDescriptor());

         if(modern) {
            info.setVizMark(VizMark.MODERN_LIGHT);
         }

         Dimension size = new Dimension(900, 700);
         CountingTable table = new CountingTable(body);
         List<VSDataRef> refs = new ArrayList<>(Arrays.asList(yrefs).stream()
            .map(VSDataRef.class::cast).toList());
         refs.add(start);
         refs.add(end);

         if(due != null) {
            refs.add(due);
         }

         // the data set a dashboard plots, over a table
         VSDataSet data = new VSDataSet(table, refs.toArray(new VSDataRef[0]));
         GraphGenerator gen = GraphGenerator.getGenerator(info, null, data, new VariableTable(),
                                                          null, XSourceInfo.NONE, size);
         EGraph graph = gen.createEGraph();
         table.reads.set(0);
         VGraph vgraph = Plotter.getPlotter(graph)
            .plotAndLayout(gen.getData(), 0, 0, size.width, size.height);
         return describe(vgraph, table.reads.get());
      }

      final String name;
      final int ydims;
      final int rows;
      final boolean milestone;
      final boolean modern;
   }

   private record Result(int tiles, long reads, String snapshot, String boundsDigest) {
   }

   /**
    * Describe the laid out graph: the scales of every tile and a digest of the visuals.
    */
   private static Result describe(VGraph vgraph, long reads) {
      Map<String, Integer> lines = new TreeMap<>();
      int[] tiles = { 0 };
      collect(vgraph.getCoordinate(), lines, tiles);
      Map<String, Integer> counts = new TreeMap<>();
      long[] hash = { 17 };
      digest(vgraph, counts, hash);
      StringBuilder sb = new StringBuilder();
      lines.forEach((line, n) -> sb.append(line).append(" x").append(n).append('\n'));
      sb.append("visuals=").append(counts);
      return new Result(tiles[0], reads, sb.toString(), "boundsHash=" + hash[0]);
   }

   private static void digest(Visualizable v, Map<String, Integer> counts, long[] hash) {
      counts.merge(v.getClass().getSimpleName(), 1, Integer::sum);
      Rectangle2D b = v.getBounds();

      if(b != null) {
         hash[0] = hash[0] * 31 + Math.round(b.getX() * 100);
         hash[0] = hash[0] * 31 + Math.round(b.getY() * 100);
         hash[0] = hash[0] * 31 + Math.round(b.getWidth() * 100);
         hash[0] = hash[0] * 31 + Math.round(b.getHeight() * 100);
      }

      if(v instanceof VContainer c) {
         for(int i = 0; i < c.getVisualCount(); i++) {
            digest(c.getVisual(i), counts, hash);
         }
      }
   }

   private static void collect(Coordinate coord, Map<String, Integer> sb, int[] tiles) {
      if(coord instanceof FacetCoord facet) {
         TileCoord[][] inners = facet.getTileCoords();

         if(inners != null) {
            for(TileCoord[] row : inners) {
               for(TileCoord tile : row) {
                  tiles[0]++;

                  if(tile != null) {
                     for(Coordinate inner : tile.getCoordinates()) {
                        collect(inner, sb, tiles);
                     }
                  }
               }
            }
         }

         for(Scale s : facet.getScales()) {
            sb.merge("facet " + scale(s), 1, Integer::sum);
         }
      }
      else if(coord instanceof RectCoord rect) {
         sb.merge("rect x=" + scale(rect.getXScale()) + " y=" + scale(rect.getYScale()), 1,
                  Integer::sum);
      }
   }

   private static String scale(Scale s) {
      if(s == null) {
         return "null";
      }

      StringBuilder sb = new StringBuilder(s.getClass().getSimpleName());

      if(s instanceof TimeScale ts) {
         double[] ticks = ts.getTicks();
         sb.append("[min=").append((long) ts.getMin()).append(",max=").append((long) ts.getMax())
            .append(",ticks=").append(ticks == null ? 0 : ticks.length).append(']');
      }
      else {
         sb.append("[fields=").append(Arrays.toString(s.getFields())).append(",n=")
            .append(s.getValues() == null ? 0 : s.getValues().length).append(']');
      }

      return sb.toString();
   }

   /**
    * A table that counts the cells that are read from it.
    */
   private static final class CountingTable extends DefaultTableLens {
      CountingTable(Object[][] rows) {
         super(rows);
      }

      @Override
      public Object getObject(int r, int c) {
         reads.incrementAndGet();
         return super.getObject(r, c);
      }

      final AtomicLong reads = new AtomicLong();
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
}
