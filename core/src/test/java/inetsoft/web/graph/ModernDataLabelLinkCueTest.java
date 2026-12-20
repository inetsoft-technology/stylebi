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
import inetsoft.graph.internal.GTool;
import inetsoft.graph.visual.VOText;
import inetsoft.report.Hyperlink;
import inetsoft.report.composition.graph.GraphGenerator;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.graph.VSDataSet;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.report.composition.region.DefaultArea;
import inetsoft.report.composition.region.PlotArea;
import inetsoft.report.composition.region.TextArea;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.DefaultTextFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSChartChromeDefaults;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.ThreadContext;
import inetsoft.util.Tool;
import inetsoft.util.graphics.SVGSupport;
import inetsoft.web.graph.model.ChartModel;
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
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83492: what the server tells the client so it can draw the hover underline of a linked
 * data label in the modern look: on the region of the label's text, the baseline of the text
 * (textBox, 6 values), that the tile draws it (drawn) and the colour it is painted in
 * (labelColor).
 *
 * Criteria C1a-C1e (fields of a drawn linked label, flat and rotated, light and dark), C2a-C2e,
 * C2h, C2j (the cases that carry no fields), C2g (axis and mark regions), G-server. Expected
 * values: the box ends within 2 CSS px of the rendered text (measured on the label's own ink, a
 * quarter opaque pixel counts as ink), the angle within 1 degree of the text rotation, and the
 * colour is the colour the label is painted in (#6A685F light, #CAC4D0 dark by the chrome
 * defaults).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ModernDataLabelLinkCueTest {
   // a pixel counts as text where it is at least a quarter opaque
   private static final int INK_ALPHA = 64;
   // criterion C1d: within this many CSS px of the rendered text
   private static final double TOLERANCE = 2;
   private SVGSupport savedSvgSupport;
   private Principal savedPrincipal;
   private String savedIndicator;
   private String savedThreshold;

   @BeforeEach
   void setUp() {
      // batik is not on the core test classpath, and text painting asks it about the graphics
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = Mockito.mock(SVGSupport.class);
      savedPrincipal = ThreadContext.getPrincipal();
      savedIndicator = SreeEnv.getProperty("hyperlink.indicator");
      savedThreshold = SreeEnv.getProperty("graph.tooltip.lazy.threshold");
      SreeEnv.setProperty("hyperlink.indicator", "true");
   }

   @AfterEach
   void tearDown() {
      SVGSupport._CACHE[0] = savedSvgSupport;
      ThreadContext.setPrincipal(savedPrincipal);
      SreeEnv.setProperty("hyperlink.indicator", savedIndicator);
      SreeEnv.setProperty("graph.tooltip.lazy.threshold", savedThreshold);
   }

   // [C1a, C1b, C1c, C1d, C1e] flat labels: the baseline runs from the start to the end of the
   // rendered text, and the colour is the one the label is painted in
   @Test
   void aLinkedFlatLabelCarriesTheBaselineAndTheColourOfItsText() {
      Plot plot = plot(new Fx());
      assertEquals(3, plot.texts.size(), "premise: a text region per bar");

      for(int i = 0; i < plot.texts.size(); i++) {
         ChartRegion region = plot.region(i);
         VOText text = plot.texts.get(i).getVOText();
         String name = "label " + text.getText();

         assertNotNull(region.hyperlinks(), name + " is linked");
         assertEquals(Boolean.TRUE, region.drawn(), "[C1a] " + name);
         double[] box = region.textBox();
         assertNotNull(box, name + " has a text box");
         assertEquals(6, box.length, "[C1b] startX, startY, endX, endY, angle, height");

         for(double v : box) {
            assertTrue(Double.isFinite(v), "[C1b] " + name + " finite");
         }

         assertEquals(0, box[4], 1e-6, "[C1e] " + name + " is flat");
         assertEquals(box[1], box[3], 1e-6, name + " baseline is level");
         assertEquals("#" + Tool.colorToHTMLString(text.getColor()), region.labelColor(),
                      "[C1c] " + name);
         assertEquals("#6a685f", region.labelColor(), "[C1c] the modern light label colour");
         assertEquals(Tool.colorToHTMLString(VSChartChromeDefaults.labelColor(VizContext.of(
                         VizMark.MODERN_LIGHT))), "6a685f", "premise: the chrome default");

         Ink ink = ink(plot, plot.texts.get(i));
         assertTrue(Math.abs(box[0] - ink.minX) <= TOLERANCE,
                    "[C1d] " + name + " start " + box[0] + " vs text " + ink.minX);
         assertTrue(Math.abs(box[2] - ink.maxX) <= TOLERANCE,
                    "[C1d] " + name + " end " + box[2] + " vs text " + ink.maxX);
         // the digits rest on the baseline
         assertTrue(Math.abs(box[1] - ink.maxY) <= TOLERANCE,
                    "[C1d] " + name + " baseline " + box[1] + " vs text bottom " + ink.maxY);
         // the text lies in its hit region (the region is the label's bounds, the text is
         // measured at its fractional advance, which can be a fraction wider)
         double[][] hit = region.pts()[0][0];
         assertTrue(box[0] >= hit[0][0] - 1 && box[2] <= hit[0][0] + hit[1][0] + 1,
                    name + " text lies in its hit region");
      }
   }

   // [I1] the cue adds fields only: the hit region of a linked label is the label's own bounds,
   // as before the cue (cursor, tooltip, click and drill share it). The client builds the cue's
   // hit area from textBox.
   @Test
   void theHitRegionOfALinkedLabelIsTheUnchangedLabelBounds() {
      Plot plot = plot(new Fx());

      for(int i = 0; i < plot.texts.size(); i++) {
         TextArea area = plot.texts.get(i);
         double[][] hit = plot.region(i).pts()[0][0];
         java.awt.geom.Rectangle2D.Double bounds =
            ((inetsoft.report.internal.RectangleRegion) area.getRegions()[0])
               .getDoubleBounds();

         assertEquals(1, area.getRegions().length, "label " + i);
         assertEquals(bounds.x, hit[0][0], 0.01, "x of label " + i);
         assertEquals(bounds.width, hit[1][0], 0.01, "width of label " + i);
         // the label's line box: the text lies inside it, not centred by a margin the cue added
         double[] box = plot.region(i).textBox();
         assertTrue(box[0] >= hit[0][0] - 1 && box[2] <= hit[0][0] + hit[1][0] + 1,
                    "text lies in the region of label " + i);
         assertTrue(hit[1][0] - (box[2] - box[0]) < 12, "no widening beyond the label bounds");
      }
   }

   // [C1c] the dark look paints the labels in the dark label colour, and the region says so
   @Test
   void aLinkedLabelOfTheDarkLookCarriesTheDarkColour() {
      Fx fx = new Fx();
      fx.mark = VizMark.MODERN_DARK;
      Plot plot = plot(fx);

      assertFalse(plot.texts.isEmpty(), "premise: labels");

      for(int i = 0; i < plot.texts.size(); i++) {
         ChartRegion region = plot.region(i);
         assertEquals("#" + Tool.colorToHTMLString(plot.texts.get(i).getVOText().getColor()),
                      region.labelColor(), "[C1c] dark");
         assertEquals("#cac4d0", region.labelColor(), "[C1c] the modern dark label colour");
         assertNotNull(region.textBox());
      }
   }

   // [C1c] a label the author gave its own colour keeps it, and the cue takes that colour
   @Test
   void aLabelWithItsOwnColourCarriesThatColour() {
      Fx fx = new Fx();
      fx.labelColor = new Color(0x12, 0x34, 0x56);
      Plot plot = plot(fx);

      for(int i = 0; i < plot.texts.size(); i++) {
         assertEquals("#123456", plot.region(i).labelColor(), "[C1c] the painted colour");
      }
   }

   // [C1a, C1e, C7] rotated labels: the baseline runs along the text at the label angle
   @Test
   void aLinkedRotatedLabelCarriesTheRotatedBaseline() {
      Fx fx = new Fx();
      fx.rotation = 45;
      Plot plot = plot(fx);
      int checked = 0;

      for(int i = 0; i < plot.texts.size(); i++) {
         ChartRegion region = plot.region(i);
         TextArea area = plot.texts.get(i);
         String name = "label " + area.getVOText().getText();
         double[] box = region.textBox();
         assertNotNull(box, name);
         assertEquals(Boolean.TRUE, region.drawn(), name);
         double dx = box[2] - box[0];
         double dy = box[3] - box[1];
         double length = Math.hypot(dx, dy);
         // the text turns 45 degrees counter-clockwise, the region angle is y down
         assertEquals(-45, box[4], 1, "[C1e] " + name + " angle " + box[4]);
         assertEquals(Math.toDegrees(Math.atan2(dy, dx)), box[4], 1e-6, name + " angle");

         // the rendered text spans the baseline's length along its direction, and rests on it
         Ink ink = ink(plot, area);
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

      assertTrue(checked > 0, "premise: rotated labels");
   }

   // [C2a] a label without a link carries none of the three fields
   @Test
   void aLabelWithoutALinkCarriesNoCueFields() {
      Fx fx = new Fx();
      fx.linked = false;
      assertNoFields(plot(fx), "[C2a]");
   }

   // [C2b] the classic look is built as before: no cue fields
   @Test
   void aClassicChartCarriesNoCueFields() {
      Fx fx = new Fx();
      fx.mark = null;
      assertNoFields(plot(fx), "[C2b]");
   }

   // [C2c] the indicator is not "true": no cue fields
   @Test
   void aChartWithTheIndicatorNotTrueCarriesNoCueFields() {
      for(String value : new String[] { "false", "", "no" }) {
         SreeEnv.setProperty("hyperlink.indicator", value);
         assertNoFields(plot(new Fx()), "[C2c] indicator " + value);
      }
   }

   // [C2d] a chart whose tooltips are lazy (more marks than graph.tooltip.lazy.threshold)
   @Test
   void aChartInLazyTooltipModeCarriesNoCueFields() {
      SreeEnv.setProperty("graph.tooltip.lazy.threshold", "0");
      Plot plot = plot(new Fx());

      assertTrue(plot.area.isLazyTooltips(), "premise: lazy tooltips");
      assertNoFields(plot, "[C2d]");
   }

   // [N1] a chart area that is not sent to the viewer (export, image map) takes no cue
   @Test
   void aChartAreaNotForTheViewerCarriesNoCueFields() {
      Fx fx = new Fx();
      fx.viewer = false;
      assertNoFields(plot(fx), "[N1]");
   }

   // [C2e] a label smaller than 3 px in a direction keeps only the light-weight region
   @Test
   void aVerySmallLabelCarriesNoCueFields() {
      Fx fx = new Fx();
      fx.fontSize = 1;
      Plot plot = plot(fx);

      assertFalse(plot.texts.isEmpty(), "premise: the labels have regions");

      for(TextArea text : plot.texts) {
         assertTrue(text.getRegion().getBounds().getHeight() < 3 ||
                    text.getRegion().getBounds().getWidth() < 3, "premise: a small label");
      }

      assertNoFields(plot, "[C2e]");
   }

   // [C2h] a label of two parts (text binding plus value) gets no fields on either part
   @Test
   void aTwoPartLabelCarriesNoCueFields() {
      Fx fx = new Fx();
      fx.twoPart = true;
      Plot plot = plot(fx);

      assertEquals(6, plot.texts.size(), "premise: two regions per bar: "
         + plot.texts.get(0).getVOText().getGraphElement().getTextFrame() + " "
         + plot.texts.get(0).getVOText().getLabel());
      assertNoFields(plot, "[C2h]");
   }

   // [C2g] the regions that are not a label's text carry none of the three fields
   @Test
   void theOtherRegionsCarryNoCueFields() {
      Plot plot = plot(new Fx());
      int others = 0;

      for(int i = 0; i < plot.children.length; i++) {
         if(plot.children[i] instanceof TextArea) {
            continue;
         }

         ChartRegion region = plot.regions.get(i);
         others++;
         assertNull(region.drawn(), "[C2g] drawn of " + plot.children[i].getClass());
         assertNull(region.textBox(), "[C2g] textBox of " + plot.children[i].getClass());
         assertNull(region.labelColor(), "[C2g] labelColor of " + plot.children[i].getClass());
      }

      assertTrue(others > 0, "premise: the bars have regions");
   }

   // [C2g] an axis label region keeps its text box of 10 values and no label colour on the region
   @Test
   void anAxisLabelRegionKeepsItsTenValuesAndHasNoColour() {
      Plot plot = plot(new Fx());
      List<ChartRegion> regions = ReflectionTestUtils.invokeMethod(
         plot.builder, "getChartRegions", plot.chartArea.getBottomXAxisArea());
      int labels = 0;

      for(ChartRegion region : regions) {
         if(region.textBox() != null) {
            labels++;
            assertEquals(10, region.textBox().length, "[C2g] axis labels carry 10 values");
            assertNull(region.labelColor(), "[C2g] the axis colour is on the axis model");
         }
      }

      // the dimension of the fixture has no link of its own: no axis region carries a box
      assertEquals(0, labels);
   }

   // [C2g] a linked axis does carry 10 values, next to the data labels
   @Test
   void aLinkedAxisLabelStillCarriesTenValues() {
      Fx fx = new Fx();
      fx.linkedDimension = true;
      Plot plot = plot(fx);
      List<ChartRegion> regions = ReflectionTestUtils.invokeMethod(
         plot.builder, "getChartRegions", plot.chartArea.getBottomXAxisArea());
      int labels = 0;

      for(ChartRegion region : regions) {
         if(region.textBox() != null) {
            labels++;
            assertEquals(10, region.textBox().length, "[C2g] axis labels carry 10 values");
            assertEquals(Boolean.TRUE, region.drawn());
            assertNull(region.labelColor());
         }
      }

      assertEquals(3, labels, "premise: a box per axis label");
   }

   // ---------------------------------------------------------------------------------------

   private void assertNoFields(Plot plot, String id) {
      assertFalse(plot.texts.isEmpty(), "premise: the plot has text regions " + id);

      for(int i = 0; i < plot.texts.size(); i++) {
         ChartRegion region = plot.region(i);
         assertNull(region.drawn(), id + " drawn");
         assertNull(region.textBox(), id + " textBox");
         assertNull(region.labelColor(), id + " labelColor");
      }
   }

   private static final class Fx {
      VizMark mark = VizMark.MODERN_LIGHT;
      boolean linked = true;
      boolean linkedDimension = false;
      boolean viewer = true;
      boolean twoPart = false;
      Integer rotation;
      Integer fontSize;
      Color labelColor;
   }

   private record Plot(VGraph vgraph, ChartArea chartArea, PlotArea area, GraphBuilder builder,
                       DefaultArea[] children, List<ChartRegion> regions, List<TextArea> texts,
                       List<Integer> textIndexes)
   {
      ChartRegion region(int textIdx) {
         return regions.get(textIndexes.get(textIdx));
      }
   }

   // the regions the client gets for the plot, as built before the tiles are painted
   private static Plot plot(Fx fx) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField("Name"));
      dim.setGroupColumnValue("Name");

      if(fx.linkedDimension) {
         dim.setHyperlink(new Hyperlink("http://example.org/", Hyperlink.WEB_LINK));
      }

      VSChartAggregateRef total = new VSChartAggregateRef();
      total.setDataRef(new BaseField("Total"));
      total.setFormulaValue("Sum");

      if(fx.linked) {
         total.setHyperlink(new Hyperlink("http://example.org/", Hyperlink.WEB_LINK));
      }

      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(GraphTypes.CHART_BAR);
      cinfo.setRTChartType(GraphTypes.CHART_BAR);
      cinfo.addXField(dim);
      cinfo.addYField(total);

      cinfo.updateChartType(false);

      if(fx.twoPart) {
         VSChartDimensionRef tdim = new VSChartDimensionRef(new BaseField("Name"));
         tdim.setGroupColumnValue("Name");
         VSAestheticRef text = new VSAestheticRef();
         text.setDataRef(tdim);
         text.setRTDataRef(tdim);
         text.setVisualFrameWrapper(new DefaultTextFrameWrapper());
         cinfo.setTextField(text);
      }
      String[] names = { "Store 01", "Store 02", "Store 03" };
      DefaultTableLens lens = new DefaultTableLens(names.length + 1, 2);
      lens.setObject(0, 0, GraphUtil.getName(dim));
      lens.setObject(0, 1, GraphUtil.getName(total));

      for(int i = 0; i < names.length; i++) {
         lens.setObject(i + 1, 0, names[i]);
         lens.setObject(i + 1, 1, (i + 1) * 10.0);
      }

      lens.setHeaderRowCount(1);
      VSDataSet data = new VSDataSet(lens, new VSDataRef[] { dim, total });
      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setValuesVisible(true);

      if(fx.mark != null) {
         VizContext ctx = VizContext.of(fx.mark);
         dim.getAxisDescriptor().initDefaultFormat(ctx);
         desc.getPlotDescriptor().initDefaultFormat(ctx);
         total.initDefaultFormat(ctx);
      }

      // the format of the labels, as the author sets it
      if(fx.rotation != null) {
         total.getTextFormat().getUserDefinedFormat().setRotation(fx.rotation);
      }

      if(fx.fontSize != null) {
         total.getTextFormat().getUserDefinedFormat()
            .setFont(new Font("Dialog", Font.PLAIN, fx.fontSize));
      }

      if(fx.labelColor != null) {
         total.getTextFormat().getUserDefinedFormat().setColor(fx.labelColor);
      }

      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(desc);
      assemblyInfo.setVizMark(fx.mark);
      Dimension size = new Dimension(400, 240);
      GraphGenerator gen = GraphGenerator.getGenerator(assemblyInfo, null, data,
                                                       new VariableTable(), null,
                                                       XSourceInfo.NONE, size);
      EGraph egraph = gen.createEGraph();

      VGraph vgraph = Plotter.getPlotter(egraph).plotAndLayout(gen.getData(), 0, 0, 400, 240);
      ChartArea chartArea = new ChartArea(vgraph, egraph, gen.getData(), null, cinfo,
                                          fx.mark != null, fx.viewer);
      PlotArea area = chartArea.getPlotArea();
      ChartModel model = Mockito.mock(ChartModel.class);
      Mockito.when(model.getStringDictionary()).thenReturn(new ArrayList<>());
      Mockito.when(model.getRegionMetaDictionary()).thenReturn(new ArrayList<RegionMeta>());
      GraphBuilder builder = new GraphBuilder(null, cinfo, chartArea, new ChartDescriptor(),
                                              model);
      List<ChartRegion> regions = ReflectionTestUtils.invokeMethod(builder, "getChartRegions",
                                                                   area);
      DefaultArea[] children = area.getAllAreas();
      List<TextArea> texts = new ArrayList<>();
      List<Integer> indexes = new ArrayList<>();

      for(int i = 0; i < children.length; i++) {
         if(children[i] instanceof TextArea) {
            texts.add((TextArea) children[i]);
            indexes.add(i);
         }
      }

      assertEquals(children.length, regions.size(), "premise: a region per area");
      return new Plot(vgraph, chartArea, area, builder, children, regions, texts, indexes);
   }

   // the ink of a label's text in region coordinates, and its extent
   private static final class Ink {
      double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
      double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
      final List<double[]> pixels = new ArrayList<>();
   }

   private static Ink ink(Plot plot, TextArea area) {
      VOText label = area.getVOText();
      Point2D rel = area.getRelPos();
      java.awt.geom.Rectangle2D bounds = plot.vgraph.getBounds();
      int w = (int) Math.ceil(bounds.getMaxX());
      int h = (int) Math.ceil(bounds.getMaxY());
      BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      AffineTransform flip = GTool.getFlipYTransform(plot.vgraph);
      g.transform(flip);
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

      assertFalse(ink.pixels.isEmpty(), "premise: " + label.getText() + " draws");
      return ink;
   }
}
