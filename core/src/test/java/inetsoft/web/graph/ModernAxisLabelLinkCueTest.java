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
package inetsoft.web.graph;

import inetsoft.graph.EGraph;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.guide.axis.DefaultAxis;
import inetsoft.graph.guide.axis.VDimensionLabel;
import inetsoft.graph.internal.GTool;
import inetsoft.report.Hyperlink;
import inetsoft.report.composition.graph.GraphGenerator;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.graph.VSDataSet;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.report.composition.region.*;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XDrillInfo;
import inetsoft.uql.XMetaInfo;
import inetsoft.uql.DrillPath;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.Tool;
import inetsoft.util.graphics.SVGSupport;
import inetsoft.web.graph.model.Axis;
import inetsoft.web.graph.model.ChartModel;
import inetsoft.web.graph.model.ChartObject;
import inetsoft.web.graph.model.ChartRegion;
import inetsoft.web.graph.model.RegionMeta;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.*;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83490: what the server tells the client so it can draw the hover cue of a linked axis
 * label: the drawn flag and the text baseline on every linked label's region, the colour the
 * labels were drawn in on the axis, and the hyperlink indicator on the chart model.
 *
 * Criteria D1-D3, 14, 15a, 17a-17c, 12a (T5). Expected values come from the criteria: the text
 * ends within 2 px of the rendered text (measured on the label's own ink, where 25 percent
 * coverage counts as ink, N1), the label colour #6A685F light and #CAC4D0 dark.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ModernAxisLabelLinkCueTest {
   // a pixel counts as text where it is at least a quarter opaque (N1)
   private static final int INK_ALPHA = 64;
   // criterion 14: within this many pixels of the rendered text
   private static final double TOLERANCE = 2;
   // batik is not on the core test classpath, and text painting asks it about the graphics
   private SVGSupport savedSvgSupport;

   @BeforeEach
   void stubSvgSupport() {
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = Mockito.mock(SVGSupport.class);
   }

   @AfterEach
   void reset() {
      SVGSupport._CACHE[0] = savedSvgSupport;
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   // [D2, 14] flat labels: the baseline runs from the start to the end of the rendered text
   @Test
   void aLinkedFlatLabelCarriesTheBaselineOfItsText() {
      Axes axes = axes(bar(stores(3), true), VizMark.MODERN_LIGHT, 400, 240,
                       Coordinate.BOTTOM_AXIS);
      assertEquals(3, axes.areas.size(), "premise: a region per label");

      for(int i = 0; i < axes.areas.size(); i++) {
         ChartRegion region = axes.regions.get(i);
         DimensionLabelArea area = axes.areas.get(i);
         String name = String.valueOf(((VDimensionLabel) area.getVisualizable()).getValue());

         assertNotNull(region.hyperlinks(), name + " is linked");
         assertEquals(Boolean.TRUE, region.drawn(), name + " is drawn");
         double[] box = region.textBox();
         assertNotNull(box, name + " has a text box");
         assertEquals(10, box.length, "start, end, angle, height, then descent, lines, widest, offset");
         assertEquals(0, box[4], 1e-6, name + " is flat");
         assertTrue(box[5] > 8 && box[5] < 40, name + " text height " + box[5]);
         assertEquals(box[1], box[3], 1e-6, name + " baseline is level");

         Ink ink = ink(axes.vgraph, area);
         assertTrue(Math.abs(box[0] - ink.minX) <= TOLERANCE,
                    name + " start " + box[0] + " vs text " + ink.minX);
         assertTrue(Math.abs(box[2] - ink.maxX) <= TOLERANCE,
                    name + " end " + box[2] + " vs text " + ink.maxX);
         // no descender in "Store nn": the text rests on the baseline
         assertTrue(Math.abs(box[1] - ink.maxY) <= TOLERANCE,
                    name + " baseline " + box[1] + " vs text bottom " + ink.maxY);
         // the line is the text's, not the wider hit region's
         assertTrue(box[2] - box[0] < region.pts()[0][0][1][0],
                    name + " text is shorter than its hit region");
      }
   }

   // [6, 14] rotated labels: the baseline runs along the text at the label angle
   @Test
   void aLinkedRotatedLabelCarriesTheRotatedBaseline() {
      Axes axes = axes(bar(stores(30), true), VizMark.MODERN_LIGHT, 400, 240,
                       Coordinate.BOTTOM_AXIS);
      int checked = 0;

      assertEquals(45, (int) axes.axis.getScale().getAxisSpec().getTextSpec().getRotation(),
                   "premise: rotated labels");

      for(int i = 0; i < axes.areas.size(); i++) {
         ChartRegion region = axes.regions.get(i);

         if(!Boolean.TRUE.equals(region.drawn())) {
            continue;
         }

         double[] box = region.textBox();
         DimensionLabelArea area = axes.areas.get(i);
         String name = String.valueOf(((VDimensionLabel) area.getVisualizable()).getValue());
         assertNotNull(box, name);
         double dx = box[2] - box[0];
         double dy = box[3] - box[1];
         double length = Math.hypot(dx, dy);
         assertEquals(Math.toDegrees(Math.atan2(dy, dx)), box[4], 1e-6, name + " angle");
         assertTrue(Math.abs(box[4]) > 20 && Math.abs(box[4]) < 70, name + " angle " + box[4]);

         // the rendered text spans the baseline's length along its direction, and rests on it
         Ink ink = ink(axes.vgraph, area);
         double ux = dx / length;
         double uy = dy / length;
         double nx = -uy;
         double ny = ux;
         double lo = Double.MAX_VALUE;
         double hi = -Double.MAX_VALUE;
         double below = -Double.MAX_VALUE;

         for(double[] p : ink.pixels) {
            double along = (p[0] - box[0]) * ux + (p[1] - box[1]) * uy;
            double across = (p[0] - box[0]) * nx + (p[1] - box[1]) * ny;
            lo = Math.min(lo, along);
            hi = Math.max(hi, along);
            below = Math.max(below, across);
         }

         assertTrue(Math.abs(hi - lo - length) <= TOLERANCE + 1,
                    name + " text spans " + (hi - lo) + " vs baseline " + length);
         assertTrue(Math.abs(lo) <= TOLERANCE + 1, name + " text starts at the baseline start");
         assertTrue(below <= TOLERANCE, name + " text lies on the upper side, " + below);
         checked++;
      }

      assertTrue(checked > 0, "premise: some rotated labels are drawn");
   }

   // [11, 3a, 15a] the classic look is built as before: a linked axis is not laid out early and
   // its regions carry no cue fields, and the axis carries no label colour
   @Test
   void aLinkedClassicAxisCarriesNoCueFields() {
      Axes axes = axes(bar(stores(30), true), null, 220, 240, Coordinate.BOTTOM_AXIS);

      assertEquals(axes.axis.getLabels().length, axes.areas.size(),
                   "a region per label, so no index shifts");

      for(int i = 0; i < axes.areas.size(); i++) {
         ChartRegion region = axes.regions.get(i);
         String name = String.valueOf(((VDimensionLabel) axes.areas.get(i).getVisualizable())
                                         .getValue());

         assertNotNull(region.hyperlinks(), name + " keeps its link");
         assertNull(region.drawn(), name + " has no drawn flag");
         assertNull(region.textBox(), name + " has no text box");
      }

      assertEquals(Optional.empty(), axisModel(axes, "bottom_x_axis").labelColor());
   }

   // [D2] a label whose only link is a drill gets the flag and the text box
   @Test
   void aDrillOnlyLabelCarriesTheCueFields() {
      Axes axes = axes(drillBar(stores(3)), VizMark.MODERN_LIGHT, 400, 240,
                       Coordinate.BOTTOM_AXIS);

      assertEquals(3, axes.areas.size(), "premise: a region per label");

      for(int i = 0; i < axes.areas.size(); i++) {
         ChartRegion region = axes.regions.get(i);
         assertNotNull(region.hyperlinks(), "premise: the drill is the link of label " + i);
         assertEquals(Boolean.TRUE, region.drawn(), "label " + i + " is drawn");
         assertNotNull(region.textBox(), "label " + i + " has a text box");
         assertEquals(10, region.textBox().length);
      }
   }

   // [D3] the chart model carries the hyperlink.indicator property
   @Test
   void theHyperlinkIndicatorFollowsTheProperty() {
      String saved = SreeEnv.getProperty("hyperlink.indicator");

      try {
         SreeEnv.setProperty("hyperlink.indicator", "true");
         assertTrue(GraphBuilder.isHyperlinkIndicator());
         SreeEnv.setProperty("hyperlink.indicator", "false");
         assertFalse(GraphBuilder.isHyperlinkIndicator());
      }
      finally {
         SreeEnv.setProperty("hyperlink.indicator", saved);
      }
   }

   // [15a] an axis thinned by the text boxes gives a hidden label no hit region, and flag false
   @Test
   void aHiddenLabelOfAThinnedAxisIsNotDrawn() {
      Axes axes = axes(bar(stores(30), true), VizMark.MODERN_LIGHT, 400, 240,
                       Coordinate.BOTTOM_AXIS);
      int hidden = 0;

      for(int i = 0; i < axes.areas.size(); i++) {
         VDimensionLabel label = (VDimensionLabel) axes.areas.get(i).getVisualizable();
         ChartRegion region = axes.regions.get(i);

         if(label.getZIndex() < 0) {
            hidden++;
            assertEquals(Boolean.FALSE, region.drawn(), label.getValue() + " is not drawn");
            assertEquals(0, region.pts().length, label.getValue() + " takes no hit");
         }
         else {
            assertEquals(Boolean.TRUE, region.drawn(), label.getValue() + " is drawn");
         }
      }

      assertTrue(hidden > 0, "premise: some labels are hidden");
   }

   // [D2] a label that is not linked gets neither the flag nor the text box
   @Test
   void aChartWithoutLinksCarriesNoCueFields() {
      Axes axes = axes(bar(stores(3), false), VizMark.MODERN_LIGHT, 400, 240,
                       Coordinate.BOTTOM_AXIS);

      for(ChartRegion region : axes.regions) {
         assertNull(region.drawn());
         assertNull(region.textBox());
      }
   }

   // [12a] the top axis of a mekko gets no cue fields
   @Test
   void theTopAxisOfAMekkoCarriesNoCueFields() {
      Chart chart = chart(GraphTypes.CHART_MEKKO, stores(4), false, true);
      GraphGenerator gen = generator(chart, VizMark.MODERN_LIGHT, new Dimension(400, 240));
      EGraph egraph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(egraph).plotAndLayout(gen.getData(), 0, 0, 400, 240);
      ChartArea chartArea = new ChartArea(vgraph, egraph, gen.getData(), null, chart.info(), true);
      int labels = 0;

      for(AxisArea area : new AxisArea[] { chartArea.getTopXAxisArea() }) {
         for(DefaultArea child : area.getAllAreas()) {
            if(child instanceof DimensionLabelArea) {
               labels++;
               assertNull(((DimensionLabelArea) child).getDrawn());
               assertNull(((DimensionLabelArea) child).getTextBox());
            }
         }
      }

      assertTrue(labels > 0, "premise: the mekko has a top axis with labels");
   }

   // [D1, 7a, 17a, 17b, 17c] the colour of the axis labels as rendered, light and dark
   @Test
   void theAxisCarriesTheColourItsLabelsAreDrawnIn() {
      assertEquals("#6a685f", labelColor(VizMark.MODERN_LIGHT), "light");
      assertEquals("#cac4d0", labelColor(VizMark.MODERN_DARK), "dark");
   }

   // [17a] the model colour is the first label's own colour, exactly
   @Test
   void theAxisColourIsTheRenderedLabelColour() {
      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }) {
         Axes axes = axes(bar(stores(3), true), mark, 400, 240, Coordinate.BOTTOM_AXIS);
         Axis model = axisModel(axes, "bottom_x_axis");
         String expected = "#" + Tool.colorToHTMLString(
            ((VDimensionLabel) axes.areas.get(0).getVisualizable()).getColor());

         assertEquals(Optional.of(expected), model.labelColor(), "mark " + mark);
      }
   }

   // [12.2] Bug #83491: the text box gets the descent, the line count, the widest line and the
   // offset of the last line appended as indexes 6 to 9; the readers of 0 to 5 are unaffected
   @Test
   void theTextBoxCarriesTheDescentAndTheLinesAppended() {
      Axes axes = axes(bar(stores(3), true), VizMark.MODERN_LIGHT, 400, 240,
                       Coordinate.BOTTOM_AXIS);

      for(int i = 0; i < axes.areas.size(); i++) {
         VDimensionLabel vl = (VDimensionLabel) axes.areas.get(i).getVisualizable();
         double[] box = axes.regions.get(i).textBox();
         double descent = GTool.getFontMetrics(vl.getFont()).getDescent();

         assertEquals(descent, box[6], 1e-6, "[12.2] index 6 is the font descent");
         assertEquals(1, box[7], 1e-6, "[12.2] index 7 is the line count");
         // a single flat line: the widest line is the baseline, and the line starts at its start
         assertEquals(box[2] - box[0], box[8], 1e-6, "[12.2] index 8 is the widest line width");
         assertEquals(0, box[9], 1e-6, "[12.2] index 9 is where the last line starts");
      }
   }

   // [12.2, 4.7] a label of two lines: two lines, the widest line at least as wide as the last
   // one, and the last line inside it
   @Test
   void aTwoLineLabelCarriesBothLines() {
      String[] names = { "Alpha one\nBeta", "Gamma two\nDelta", "Epsilon three\nZeta" };
      Axes axes = axes(bar(names, true), VizMark.MODERN_LIGHT, 600, 240, Coordinate.BOTTOM_AXIS);
      int checked = 0;

      for(int i = 0; i < axes.areas.size(); i++) {
         double[] box = axes.regions.get(i).textBox();

         if(box == null) {
            continue;
         }

         checked++;
         double last = box[2] - box[0];
         assertEquals(2, box[7], 1e-6, "[12.2] two lines");
         assertTrue(box[8] >= last - 1e-6, "[12.2] the widest line is at least the last line");
         assertTrue(box[9] >= 0 && box[9] + last <= box[8] + 1e-6,
                    "[12.2] the last line lies inside the widest one");
      }

      assertTrue(checked > 0, "premise: a two-line label has a text box");
   }

   // [5.7, 12.1] the colour the axis lies on: the object background over the default page
   @Test
   void theAxisCarriesTheFlatColourItLiesOn() {
      assertEquals(Optional.of("#ffffff"), background(VizMark.MODERN_LIGHT, null),
                   "[5.1] the light card, white");
      assertEquals(Optional.of("#313034"), background(VizMark.MODERN_DARK, (vs, chart) ->
         vs.getFormatInfo().getFormat(VSAssemblyInfo.OBJECTPATH).getUserDefinedFormat()
            .setBackgroundValue("#1c1b1f")),
                   "[5.1] the dark card, rgb(49,48,52)");
   }

   // [5.7] a translucent object background is flattened over the default page
   @Test
   void aTranslucentBackgroundIsFlattenedOverThePage() {
      // 50 percent red over #F8F7F4: 252, 123, 122
      assertEquals(Optional.of("#fc7b7a"), background(VizMark.MODERN_LIGHT, (vs, chart) -> {
         VSCompositeFormat format = chart.getVSAssemblyInfo().getFormat();
         format.getUserDefinedFormat().setBackgroundValue("#ff0000");
         format.getUserDefinedFormat().setAlphaValue(50);
      }));
      assertEquals(Optional.of("#00ff00"), background(VizMark.MODERN_LIGHT, (vs, chart) -> {
         chart.getVSAssemblyInfo().getFormat().getUserDefinedFormat()
            .setBackgroundValue("#00ff00");
         chart.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setAlphaValue(100);
      }), "an opaque background is sent as it is");
   }

   // [5.7] review finding 2: the default card tint with an alpha the author set is the real
   // fill, not the 15 percent composite; only the dark card is a tint, the light one is opaque
   @Test
   void aUserAlphaOnTheDefaultCardTintIsFlattened() {
      assertEquals(Optional.of("#aaaaaa"), background(VizMark.MODERN_DARK, (vs, chart) -> {
         vs.getFormatInfo().getFormat(VSAssemblyInfo.OBJECTPATH).getUserDefinedFormat()
            .setBackgroundValue("#1c1b1f");
         chart.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setAlphaValue(100);
      }), "review finding 2: an opaque #AAAAAA card is sent as it is");
   }

   // [12.1, 5.6] a dashboard with its own page colour sends none: the client uses the fallback
   @Test
   void aDashboardWithItsOwnPageColourSendsNoBackground() {
      assertEquals(Optional.empty(), background(VizMark.MODERN_LIGHT, (vs, chart) ->
         vs.getFormatInfo().getFormat(VSAssemblyInfo.OBJECTPATH).getUserDefinedFormat()
            .setBackgroundValue("#123456")));
   }

   // [12.1, 5.6] a gradient background is not flat: none is sent
   @Test
   void aGradientBackgroundSendsNoBackground() {
      assertEquals(Optional.empty(), background(VizMark.MODERN_LIGHT, (vs, chart) ->
         chart.getVSAssemblyInfo().getFormat().getUserDefinedFormat()
            .setGradientColorValue(new inetsoft.uql.viewsheet.GradientColor())));
   }

   // [12.1] the classic look is built as before: the payload has no background
   @Test
   void aClassicAxisCarriesNoBackground() {
      assertEquals(Optional.empty(), background(null, null));
   }

   // ---------------------------------------------------------------------------------------

   private interface Setup {
      void apply(Viewsheet vs, ChartVSAssembly chart);
   }

   // the backgroundColor of the bottom axis of a chart in a viewsheet of the given mark
   private Optional<String> background(VizMark mark, Setup setup) {
      Chart chart = bar(stores(3), true);
      Axes axes = axes(chart, mark, 400, 240, Coordinate.BOTTOM_AXIS);
      Viewsheet vs = new Viewsheet();

      if(mark != null) {
         vs.getVSAssemblyInfo().setVizMark(mark);
      }

      ChartVSAssembly assembly = new ChartVSAssembly(vs, "Chart1");

      if(mark != null) {
         assembly.getVSAssemblyInfo().setVizMark(mark);
      }

      assembly.initDefaultFormat();
      vs.addAssembly(assembly);

      if(setup != null) {
         setup.apply(vs, assembly);
      }

      ChartModel model = Mockito.mock(ChartModel.class);
      Mockito.when(model.getStringDictionary()).thenReturn(new ArrayList<>());
      Mockito.when(model.getRegionMetaDictionary()).thenReturn(new ArrayList<>());
      GraphBuilder builder = new GraphBuilder(assembly, chart.info(), axes.chartArea,
                                              new ChartDescriptor(), model);
      Optional<ChartObject> object = ReflectionTestUtils.invokeMethod(
         builder, "createChartObject", axes.area, "bottom_x_axis", null);
      return ((Axis) object.orElseThrow()).backgroundColor();
   }

   private String labelColor(VizMark mark) {
      Axes axes = axes(bar(stores(3), true), mark, 400, 240, Coordinate.BOTTOM_AXIS);
      return axisModel(axes, "bottom_x_axis").labelColor().orElse(null);
   }

   private static Axis axisModel(Axes axes, String name) {
      Optional<ChartObject> object = ReflectionTestUtils.invokeMethod(
         axes.builder, "createChartObject", axes.area, name, null);
      return (Axis) object.orElseThrow();
   }

   private record Axes(VGraph vgraph, DefaultAxis axis, AxisArea area, GraphBuilder builder,
                       List<DimensionLabelArea> areas, List<ChartRegion> regions,
                       ChartArea chartArea)
   {
   }

   // the label regions the client gets for an axis, as built before the axis tiles paint
   private static Axes axes(Chart chart, VizMark mark, int width, int height, int pos) {
      GraphGenerator gen = generator(chart, mark, new Dimension(width, height));
      EGraph egraph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(egraph)
         .plotAndLayout(gen.getData(), 0, 0, width, height);
      ChartArea chartArea = new ChartArea(vgraph, egraph, gen.getData(), null, chart.info(),
                                          mark != null);
      AxisArea axisArea = pos == Coordinate.BOTTOM_AXIS ? chartArea.getBottomXAxisArea()
         : chartArea.getLeftYAxisArea();
      ChartModel model = Mockito.mock(ChartModel.class);
      ArrayList<String> strings = new ArrayList<>();
      ArrayList<RegionMeta> metas = new ArrayList<>();
      Mockito.when(model.getStringDictionary()).thenReturn(strings);
      Mockito.when(model.getRegionMetaDictionary()).thenReturn(metas);
      GraphBuilder builder = new GraphBuilder(null, chart.info(), chartArea,
                                              new ChartDescriptor(), model);
      List<ChartRegion> all = ReflectionTestUtils.invokeMethod(builder, "getChartRegions",
                                                               axisArea);
      DefaultArea[] children = axisArea.getAllAreas();
      List<DimensionLabelArea> areas = new ArrayList<>();
      List<ChartRegion> regions = new ArrayList<>();

      for(int i = 0; i < children.length; i++) {
         if(children[i] instanceof DimensionLabelArea) {
            areas.add((DimensionLabelArea) children[i]);
            regions.add(all.get(i));
         }
      }

      DefaultAxis[] found = vgraph.getAxesAt(pos);
      assertEquals(1, found.length, "premise: one axis");
      return new Axes(vgraph, found[0], axisArea, builder, areas, regions, chartArea);
   }

   // the ink of a label's text in region coordinates, and its extent
   private static final class Ink {
      double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
      double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
      final List<double[]> pixels = new ArrayList<>();
   }

   private static Ink ink(VGraph vgraph, DimensionLabelArea area) {
      VDimensionLabel label = (VDimensionLabel) area.getVisualizable();
      Point2D rel = area.getRelPos();
      java.awt.geom.Rectangle2D bounds = vgraph.getBounds();
      int w = (int) Math.ceil(bounds.getMaxX());
      int h = (int) Math.ceil(bounds.getMaxY());
      BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      g.transform(GTool.getFlipYTransform(vgraph));
      label.paint(g);
      g.dispose();
      Ink ink = new Ink();

      for(int y = 0; y < h; y++) {
         for(int x = 0; x < w; x++) {
            if((img.getRGB(x, y) >>> 24) >= INK_ALPHA) {
               double px = x + 0.5 - rel.getX();
               double py = y + 0.5 - rel.getY();
               ink.pixels.add(new double[] { px, py });
               ink.minX = Math.min(ink.minX, px - 0.5);
               ink.maxX = Math.max(ink.maxX, px + 0.5);
               ink.minY = Math.min(ink.minY, py - 0.5);
               ink.maxY = Math.max(ink.maxY, py + 0.5);
            }
         }
      }

      assertFalse(ink.pixels.isEmpty(), "premise: " + label.getValue() + " draws");
      return ink;
   }

   private static String[] stores(int count) {
      String[] names = new String[count];

      for(int i = 0; i < count; i++) {
         names[i] = String.format("Store %02d", i + 1);
      }

      return names;
   }

   private record Chart(VSChartInfo info, Object[][] rows, DataSet dataset) {
   }

   private static Chart bar(String[] categories, boolean linked) {
      return chart(GraphTypes.CHART_BAR, categories, false, linked);
   }

   // a bar chart whose dimension has a drill and no hyperlink
   private static Chart drillBar(String[] categories) {
      Chart chart = bar(categories, false);
      VSChartDimensionRef dim = (VSChartDimensionRef) chart.info().getXFields()[0];
      VSChartAggregateRef total = (VSChartAggregateRef) chart.info().getYFields()[0];
      DefaultTableLens lens = new DefaultTableLens(chart.rows().length, 2);

      for(int r = 0; r < chart.rows().length; r++) {
         for(int c = 0; c < 2; c++) {
            lens.setObject(r, c, chart.rows()[r][c]);
         }
      }

      lens.setHeaderRowCount(1);
      XDrillInfo drill = new XDrillInfo();
      DrillPath path = new DrillPath("drill");
      path.setLink("http://example.org/");
      path.setLinkType(Hyperlink.WEB_LINK);
      drill.addDrillPath(path);
      XMetaInfo meta = new XMetaInfo();
      meta.setXDrillInfo(drill);

      for(int r = 1; r < chart.rows().length; r++) {
         lens.setXMetaInfo(r, 0, meta);
      }

      return new Chart(chart.info(), chart.rows(),
                       new VSDataSet(lens, new VSDataRef[] { dim, total }));
   }

   private static Chart chart(int type, String[] categories, boolean down, boolean linked) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField("Name"));
      dim.setGroupColumnValue("Name");

      if(linked) {
         dim.setHyperlink(new Hyperlink("http://example.org/", Hyperlink.WEB_LINK));
      }

      VSChartAggregateRef total = new VSChartAggregateRef();
      total.setDataRef(new BaseField("Total"));
      total.setFormulaValue("Sum");
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(type);
      cinfo.setRTChartType(type);

      if(down) {
         cinfo.addXField(total);
         cinfo.addYField(dim);
      }
      else {
         cinfo.addXField(dim);
         cinfo.addYField(total);
      }

      cinfo.updateChartType(false);
      Object[][] rows = new Object[categories.length + 1][];
      rows[0] = new Object[] { GraphUtil.getName(dim), GraphUtil.getName(total) };

      for(int i = 0; i < categories.length; i++) {
         rows[i + 1] = new Object[] { categories[i], (i + 1) * 10.0 };
      }

      return new Chart(cinfo, rows, null);
   }

   private static GraphGenerator generator(Chart chart, VizMark mark, Dimension size) {
      // the viewsheet gives a modern chart's axes the modern label colour (AxisDescriptor)
      if(mark != null) {
         for(inetsoft.uql.viewsheet.graph.ChartRef ref : chart.info().getXFields()) {
            if(ref instanceof VSChartDimensionRef) {
               ((VSChartDimensionRef) ref).getAxisDescriptor()
                  .initDefaultFormat(inetsoft.uql.viewsheet.internal.VizContext.of(mark));
            }
         }
      }

      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(chart.info());
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(mark);

      return GraphGenerator.getGenerator(assemblyInfo, null, chart.dataset() != null ? chart.dataset() : new DefaultDataSet(chart.rows()),
                                         new VariableTable(), null, XSourceInfo.NONE, size);
   }
}
