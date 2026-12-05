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

import inetsoft.graph.AxisSpec;
import inetsoft.graph.EGraph;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.coord.MekkoCoord;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.guide.axis.DefaultAxis;
import inetsoft.graph.guide.axis.VDimensionLabel;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.LinearScale;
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

import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The region names of a marked marimekko take the modern label limit and read flat; the labels
 * of the narrowest columns are hidden first and the shown ones keep 4px apart. A classic
 * marimekko keeps its names cut to their columns.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MekkoAxisLabelTest {
   // the plot width of a 400x240 card with its legend
   private static final double CARD_PLOT_WIDTH = 230;
   private static final double GAP = 4;
   // eight regions, alphabetical, with their total sales
   private static final String[] REGIONS_8 = {
      "Central", "Coastal", "East", "Islands", "Mountain", "North", "South", "West" };
   private static final double[] TOTALS_8 = { 628, 525, 366, 349, 839, 523, 425, 742 };
   private static final String[] REGIONS_4 = { "East", "North", "South", "West" };
   private static final double[] TOTALS_4 = { 411, 452, 456, 422 };
   private static final String LONG = "Mountain Region Distribution Center";

   @AfterEach
   void clearProperties() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void aMarkedMekkoCutsItsRegionNamesAtTheLimitAndKeepsThemFlat() {
      MekkoCoord coord = (MekkoCoord) generator(REGIONS_8, TOTALS_8, VizMark.MODERN_LIGHT, 400)
         .createEGraph().getCoordinate();
      AxisSpec regions = coord.getXAxisSpec();

      assertEquals(ModernLabelRule.limitPx(regions.getTextSpec().getFont()),
                   regions.getLabelLimit(), 1e-9);
      assertEquals(0, regions.getTextSpec().getRotation(), 1e-9);
      assertEquals(0, coord.getX2AxisSpec().getLabelLimit(), 1e-9, "the totals keep no limit");
   }

   @Test
   void aClassicMekkoGetsNoLabelLimit() {
      MekkoCoord coord = (MekkoCoord) generator(REGIONS_8, TOTALS_8, null, 400)
         .createEGraph().getCoordinate();

      assertEquals(0, coord.getXAxisSpec().getLabelLimit(), 1e-9);
      assertEquals(0, coord.getX2AxisSpec().getLabelLimit(), 1e-9);
   }

   @Test
   void eightUnevenColumnsHideTheNarrowestFirst() {
      Mekko mekko = mekko(REGIONS_8, TOTALS_8, VizMark.MODERN_LIGHT, CARD_PLOT_WIDTH);
      List<String> shown = shownTexts(mekko.bottom);
      String where = "at " + CARD_PLOT_WIDTH + " " + shown;

      assertTrue(shown.size() < REGIONS_8.length, "premise: labels overlap " + where);
      // the three widest columns
      assertTrue(shown.containsAll(List.of("Mountain", "West", "Central")), where);
      assertLimitedLabels(mekko, where);
   }

   @Test
   void eightUnevenColumnsHideTheNarrowestFirstAtEveryWidth() {
      for(int width = 150; width <= 520; width += 10) {
         Mekko mekko = mekko(REGIONS_8, TOTALS_8, VizMark.MODERN_LIGHT, width);
         assertLimitedLabels(mekko, "at " + width + " " + shownTexts(mekko.bottom));
      }
   }

   @Test
   void aNameLongerThanTheLimitEndsInAnEllipsis() {
      String[] regions = REGIONS_8.clone();
      regions[4] = LONG;
      Mekko mekko = mekko(regions, TOTALS_8, VizMark.MODERN_LIGHT, CARD_PLOT_WIDTH);
      VLabel label = labelOf(mekko.bottom, LONG);
      double limit = mekko.bottom.getScale().getAxisSpec().getLabelLimit();

      assertTrue(label.getZIndex() >= 0, "the widest column shows its name");
      assertTrue(text(label).endsWith("…"), text(label));
      assertTrue(drawnWidth(label) <= limit + 0.5, text(label) + " " + drawnWidth(label));
      assertLimitedLabels(mekko, "long name " + shownTexts(mekko.bottom));
   }

   @Test
   void fourRegionsShowWholeNamesAtTheCardWidth() {
      Mekko mekko = mekko(REGIONS_4, TOTALS_4, VizMark.MODERN_LIGHT, CARD_PLOT_WIDTH);

      assertEquals(List.of(REGIONS_4), shownTexts(mekko.bottom));
      assertLimitedLabels(mekko, "4 regions");
   }

   @Test
   void aClassicMekkoKeepsItsNamesCutToTheirColumns() {
      Mekko mekko = mekko(REGIONS_8, TOTALS_8, null, CARD_PLOT_WIDTH);
      List<String> shown = shownTexts(mekko.bottom);
      double[][] columns = columns(mekko);
      boolean cut = false;

      assertEquals(REGIONS_8.length, shown.size(), "every name shows " + shown);

      for(int i = 0; i < REGIONS_8.length; i++) {
         VLabel label = mekko.bottom.getLabels()[i];
         String text = text(label);
         String name = name(label);

         assertFalse(text.contains("…"), text);
         assertTrue(text.equals(name) || text.endsWith(".."), text);
         assertEquals(columns[i][1] - columns[i][0], label.getBounds().getWidth(), 0.5,
                      text + " takes its column " + shown);
         cut = cut || !text.equals(name);
      }

      assertTrue(cut, "premise: a name is cut to its column " + shown);
   }

   @Test
   void theTotalsKeepTodaysThinning() {
      Mekko marked = mekko(REGIONS_8, TOTALS_8, VizMark.MODERN_LIGHT, CARD_PLOT_WIDTH);
      Mekko classic = mekko(REGIONS_8, TOTALS_8, null, CARD_PLOT_WIDTH);

      assertEquals(0, marked.top.getScale().getAxisSpec().getLabelLimit(), 1e-9);
      assertEquals(shownTexts(classic.top), shownTexts(marked.top));
   }

   @Test
   void anUnweightedAxisWithALimitKeepsTheRegularStep() {
      CategoricalScale xscale = new CategoricalScale("Name");
      xscale.getAxisSpec().setLabelLimit(66);
      EGraph graph = new EGraph();
      graph.addElement(new IntervalElement("Name", "Sales"));
      graph.setCoordinate(new RectCoord(xscale, new LinearScale("Sales")));
      Object[][] rows = new Object[31][];
      rows[0] = new Object[] { "Name", "Sales" };

      for(int i = 1; i <= 30; i++) {
         rows[i] = new Object[] { String.format("Store %02d", i), i * 100 };
      }

      VGraph vgraph = Plotter.getPlotter(graph)
         .plotAndLayout(new DefaultDataSet(rows), 0, 0, 400, 240);
      DefaultAxis axis = ((RectCoord) vgraph.getCoordinate()).getXAxis1();
      axis.prepareLabels();
      List<Integer> idx = shownIndices(axis);

      assertTrue(idx.size() > 1 && idx.size() < 30, "premise: thinned " + idx);

      for(int i = 1; i < idx.size(); i++) {
         assertEquals(idx.get(1) - idx.get(0), idx.get(i) - idx.get(i - 1), "step " + idx);
      }
   }

   /**
    * The labels of a limited marimekko axis: shown names keep 4px apart and sit under their own
    * column, inside the graph, cut only at the limit; a hidden name comes within 4px of the
    * shown name of a column at least as wide.
    */
   private static void assertLimitedLabels(Mekko mekko, String where) {
      DefaultAxis axis = mekko.bottom;
      CategoricalScale scale = (CategoricalScale) axis.getScale();
      VLabel[] labels = axis.getLabels();
      double limit = scale.getAxisSpec().getLabelLimit();
      double[][] columns = columns(mekko);
      Rectangle2D graph = mekko.vgraph.getBounds();
      List<Integer> shown = shownIndices(axis);

      assertTrue(limit > 0, "premise: a limited axis " + where);
      assertFalse(shown.isEmpty(), where);

      for(int k = 0; k < shown.size(); k++) {
         int i = shown.get(k);
         double[] box = textBox(labels[i]);
         String text = text(labels[i]);
         double center = (box[0] + box[1]) / 2;

         assertEquals(0, labels[i].getTextSpec().getRotation(), 1e-9, "flat " + where);
         assertTrue(text.equals(name(labels[i])) ||
                    text.endsWith("…") && drawnWidth(labels[i]) <= limit + 0.5,
                    "cut only at the limit: " + text + " " + where);
         assertFalse(text.endsWith(".."), "no column cut: " + text + " " + where);
         assertTrue(box[0] >= graph.getX() - 0.01 && box[1] <= graph.getMaxX() + 0.01,
                    text + " runs out of the graph " + where);
         assertTrue(center >= columns[i][0] - 0.5 && center <= columns[i][1] + 0.5,
                    text + " at " + center + " is not under its column " + columns[i][0] + ".." +
                    columns[i][1] + " " + where);

         if(k > 0) {
            double[] prev = textBox(labels[shown.get(k - 1)]);
            assertTrue(box[0] - prev[1] >= GAP - 1e-3, text(labels[shown.get(k - 1)]) + " and " +
                       text + " are " + (box[0] - prev[1]) + "px apart " + where);
         }
      }

      for(int i = 0; i < labels.length; i++) {
         if(labels[i].getZIndex() >= 0) {
            continue;
         }

         double[] box = textBox(labels[i]);
         double weight = scale.getWeight(((VDimensionLabel) labels[i]).getValue());
         boolean byWider = false;

         for(int j : shown) {
            double[] other = textBox(labels[j]);
            boolean near = box[0] < other[1] + GAP - 1e-3 && other[0] < box[1] + GAP - 1e-3;
            byWider = byWider ||
               near && scale.getWeight(((VDimensionLabel) labels[j]).getValue()) >= weight;
         }

         assertTrue(byWider, name(labels[i]) + " is hidden but no wider shown name is near it " +
                    where);
      }
   }

   private static String name(VLabel label) {
      return String.valueOf(((VDimensionLabel) label).getValue());
   }

   // the left and right of each column, in label order
   private static double[][] columns(Mekko mekko) {
      CategoricalScale scale = (CategoricalScale) mekko.bottom.getScale();
      VLabel[] labels = mekko.bottom.getLabels();
      Rectangle2D plot = mekko.vgraph.getPlotBounds();
      double total = 0;

      for(VLabel label : labels) {
         total += scale.getWeight(((VDimensionLabel) label).getValue());
      }

      double[][] columns = new double[labels.length][];
      double x = plot.getX();

      for(int i = 0; i < labels.length; i++) {
         double w = plot.getWidth() * scale.getWeight(((VDimensionLabel) labels[i]).getValue()) /
            total;
         columns[i] = new double[] { x, x + w };
         x += w;
      }

      return columns;
   }

   // the left and right of the drawn text
   private static double[] textBox(VLabel label) {
      double x = label.getTextPosition().getX();
      return new double[] { x, x + drawnWidth(label) };
   }

   private static VLabel labelOf(DefaultAxis axis, String name) {
      for(VLabel label : axis.getLabels()) {
         if(name.equals(String.valueOf(((VDimensionLabel) label).getValue()))) {
            return label;
         }
      }

      throw new AssertionError("no label " + name);
   }

   private record Mekko(VGraph vgraph, DefaultAxis bottom, DefaultAxis top) {
   }

   // a marimekko whose plot is the given width
   private static Mekko mekko(String[] regions, double[] totals, VizMark mark, double plotWidth) {
      int width = 400;
      Mekko mekko = null;

      for(int pass = 0; pass < 3; pass++) {
         mekko = layout(regions, totals, mark, width);
         double plot = mekko.vgraph.getPlotBounds().getWidth();

         if(Math.abs(plot - plotWidth) < 0.5) {
            break;
         }

         width += (int) Math.round(plotWidth - plot);
      }

      assertEquals(plotWidth, mekko.vgraph.getPlotBounds().getWidth(), 1, "premise: plot width");
      return mekko;
   }

   private static Mekko layout(String[] regions, double[] totals, VizMark mark, int width) {
      GraphGenerator gen = generator(regions, totals, mark, width);
      VGraph vgraph = Plotter.getPlotter(gen.createEGraph())
         .plotAndLayout(gen.getData(), 0, 0, width, 240);
      MekkoCoord coord = (MekkoCoord) vgraph.getCoordinate();
      DefaultAxis bottom = coord.getAxisAt(Coordinate.BOTTOM_AXIS);
      DefaultAxis top = coord.getAxisAt(Coordinate.TOP_AXIS);
      bottom.prepareLabels();
      top.prepareLabels();
      return new Mekko(vgraph, bottom, top);
   }

   private static GraphGenerator generator(String[] regions, double[] totals, VizMark mark,
                                           int width)
   {
      VSChartDimensionRef region = new VSChartDimensionRef(new BaseField("Region"));
      region.setGroupColumnValue("Region");
      VSChartAggregateRef sales = new VSChartAggregateRef();
      sales.setDataRef(new BaseField("Sales"));
      sales.setFormulaValue("Sum");
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(GraphTypes.CHART_MEKKO);
      cinfo.setRTChartType(GraphTypes.CHART_MEKKO);
      cinfo.addXField(region);
      cinfo.addYField(sales);
      cinfo.updateChartType(false);
      Object[][] rows = new Object[regions.length + 1][];
      rows[0] = new Object[] { GraphUtil.getName(region), GraphUtil.getName(sales) };

      for(int i = 0; i < regions.length; i++) {
         rows[i + 1] = new Object[] { regions[i], totals[i] };
      }

      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(mark);

      return GraphGenerator.getGenerator(assemblyInfo, null, new DefaultDataSet(rows),
                                         new VariableTable(), null, XSourceInfo.NONE,
                                         new Dimension(width, 240));
   }

   private static List<Integer> shownIndices(DefaultAxis axis) {
      List<Integer> idx = new ArrayList<>();
      VLabel[] labels = axis.getLabels();

      for(int i = 0; i < labels.length; i++) {
         if(labels[i].getZIndex() >= 0) {
            idx.add(i);
         }
      }

      return idx;
   }

   private static List<String> shownTexts(DefaultAxis axis) {
      List<String> texts = new ArrayList<>();

      for(int i : shownIndices(axis)) {
         texts.add(text(axis.getLabels()[i]));
      }

      return texts;
   }

   private static String text(VLabel label) {
      return String.join("", label.getDisplayLabel());
   }

   // the width the text draws at: its fractional advance, wider than the whole-pixel width
   private static double drawnWidth(VLabel label) {
      FontRenderContext frc = new FontRenderContext(null, true, true);
      double w = GTool.stringWidth(label.getDisplayLabel(), label.getFont());

      for(String line : label.getDisplayLabel()) {
         w = Math.max(w, label.getFont().getStringBounds(line, frc).getWidth());
      }

      return w;
   }
}
