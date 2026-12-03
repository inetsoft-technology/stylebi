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
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.LineElement;
import inetsoft.graph.element.PointElement;
import inetsoft.graph.element.PolygonElement;
import inetsoft.graph.guide.legend.*;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.filter.TextHighlight;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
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
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.VizModernizeUtil;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Dimension2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Bug #83169: a plain point of a modern map draws opaque like a plain point chart's. The rule is
 * judged after MapGenerator.fixColorFrame on the final frame. A point with a Color or Size field,
 * an author alpha, a classic map, a contour map and a line-path map keep what they draw today.
 * The word "criterion" in a test's comment is the issue's acceptance criterion. Expected values
 * come from the issue, not from the code.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ModernMapPointOpaqueTest {
   private static final Color DARK_1 = new Color(0x4FA5FF);
   private SVGSupport savedSvgSupport;

   @BeforeEach
   void stubSvgSupport() {
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = mock(SVGSupport.class);
   }

   @AfterEach
   void reset() {
      SVGSupport._CACHE[0] = savedSvgSupport;
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
      SreeEnv.setProperty("webmap.service", null);
      SreeEnv.setProperty("mapbox.user", null);
      SreeEnv.setProperty("mapbox.token", null);
      SreeEnv.setProperty("mapbox.style", null);
   }

   // criterion 2: polygon + point, State column present
   @Test
   void aPolygonAndPointMapFollowsTheSameRule() {
      Built plain = new Spec().state().build();
      assertTrue(plain.polygons() > 0, "premise: a state polygon element");
      assertNull(alpha(plain.point()));
      assertEquals(0.8, alpha(new Spec().state().colored().build().point()), 1e-9);
      assertEquals(0.8, alpha(new Spec().state().sized().build().point()), 1e-9);
   }

   // criterion 2 / row 7: a point-only map is not a "no polygon" case
   @Test
   void aPointOnlyMapIsOpaque() {
      assertNull(alpha(new Spec().build().point()));
   }

   // criterion 3: author plot alpha wins on a non-web map
   @Test
   void anAuthorAlphaWins() {
      for(double a : new double[] { 0.5, 1.0, 0.0 }) {
         Spec spec = new Spec().state();
         spec.alpha = a;
         Built modern = spec.build();
         assertEquals(a, alpha(modern.point()), 1e-9, "alpha " + a);
         Spec classic = new Spec().state();
         classic.alpha = a;
         classic.mark = null;
         assertEquals(brightness(classic.build().point()), brightness(modern.point()), 1e-9);
      }
   }

   // criterion 4: an author-picked static colour counts as plain
   @Test
   void anAuthorPickedStaticColourIsOpaqueAndKept() {
      Color pick = new Color(0xE5197E);
      Spec spec = new Spec().state();
      spec.pick = pick;
      Built b = spec.build();
      assertNull(alpha(b.point()));
      assertEquals(pick, b.color(b.point()));
   }

   // criterion 5: an unbrushed, unhighlighted plain point; fails without the hook (0.8 before)
   @Test
   void anUnbrushedUnhighlightedPlainPointIsOpaque() {
      assertNull(alpha(new Spec().state().build().point()));
   }

   // criterion 5: highlight (the map info's highlight group)
   @Test
   void aHighlightedMapPointIsOpaqueUnlessItHasAColorField() {
      Spec plain = new Spec().state();
      plain.highlighted = true;
      Built b = plain.build();
      assertInstanceOf(CompositeColorFrame.class, b.point().getColorFrame(),
                       "premise: highlight composite");
      assertNull(alpha(b.point()));

      Spec colored = new Spec().state().colored();
      colored.highlighted = true;
      assertEquals(0.8, alpha(colored.build().point()), 1e-9);
   }

   // criterion 5: brushing, on the point and on the brushing "all" point
   @Test
   void aBrushedMapPointIsOpaqueUnlessItHasAColorField() {
      Spec plain = new Spec().state();
      plain.brushed = true;
      Built b = plain.build();
      assertTrue(b.points().size() >= 2, "premise: the point and the brushing all point");

      for(PointElement elem : b.points()) {
         assertNull(alpha(elem));
      }

      Spec colored = new Spec().state().colored();
      colored.brushed = true;

      for(PointElement elem : colored.build().points()) {
         assertEquals(0.8, alpha(elem), 1e-9);
      }
   }

   // criterion 6: a plain point on a web map is opaque, polygons stay 0.7
   @Test
   void aWebMapPointIsOpaqueAndItsPolygonsKeepTheirAlpha() {
      Spec spec = new Spec().state().web();
      ChartVSAssemblyInfo info = spec.info();
      assertTrue(MapGenerator.isWebMap(info.getVSChartInfo(), info.getChartDescriptor(), null),
                 "premise: a web map");
      Built b = spec.build(info);
      assertNull(alpha(b.point()));
      assertEquals(0.7, alpha(b.polygon()), 1e-9);
      assertEquals(0.8, alpha(new Spec().state().web().colored().build().point()), 1e-9);
   }

   // criterion 7: the anchor point of a polygon-only map
   @Test
   void anAnchorPointFollowsTheRule() {
      Spec plain = new Spec().state();
      plain.city = false;
      assertNull(alpha(plain.build().point()));
      Spec colored = new Spec().state().colored();
      colored.city = false;
      assertEquals(0.8, alpha(colored.build().point()), 1e-9);
   }

   // criterion 8: a contour map and a line-path map are unchanged
   @Test
   void aContourMapAndALinePathMapAreUnchanged() {
      Spec contour = new Spec();
      contour.contour = true;
      Spec classicContour = new Spec();
      classicContour.contour = true;
      classicContour.mark = null;
      Built c = contour.build();
      Built cc = classicContour.build();
      assertEquals(alpha(cc.point()), alpha(c.point()));
      assertEquals(brightness(cc.point()), brightness(c.point()), 1e-9);

      Spec path = new Spec();
      path.path = true;
      Built p = path.build();
      boolean line = false;

      for(int i = 0; i < p.graph.getElementCount(); i++) {
         GraphElement elem = p.graph.getElement(i);
         line |= elem instanceof LineElement;
         assertFalse(elem instanceof PointElement && alpha(elem) == null, "element " + i);
      }

      assertTrue(line, "premise: a line element");
   }

   // criterion 9: a classic map, with the organization switch on and off
   @Test
   void aClassicMapKeepsItsAlphaAndColour() {
      for(String gate : new String[] { "true", "false" }) {
         SreeEnv.setProperty("viewsheet.modernVisualization", gate);

         for(boolean colored : new boolean[] { false, true }) {
            Spec classic = new Spec().state();
            classic.mark = null;
            classic.colored = colored;
            assertEquals(0.8, alpha(classic.build().point()), 1e-9, gate + " " + colored);
         }
      }
   }

   // criterion 9, row 4: since #83075 the organization switch beats a dashboard's mark at render,
   // so a marked map with the switch off draws classic (0.8, same colour as an unmarked one)
   @Test
   void aMarkedMapWithTheSwitchOffRendersClassic() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      Built b = new Spec().state().build();
      assertEquals(0.8, alpha(b.point()), 1e-9);
      Spec classic = new Spec().state();
      classic.mark = null;
      assertEquals(brightness(classic.build().point()), brightness(b.point()), 1e-9);
   }

   // criterion 10: Modernize and Revert on a viewsheet chart
   @Test
   void modernizeAndRevertMoveThePoint() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      Spec spec = new Spec().state();
      spec.mark = null;
      ChartVSAssemblyInfo built = spec.info();
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setVSChartInfo(built.getVSChartInfo());
      info.setChartDescriptor(built.getChartDescriptor());
      // a new assembly takes the gate's mark; this one starts classic
      info.setVizMark(null);
      vs.addAssembly(chart);

      assertEquals(0.8, alpha(spec.build(info).point()), 1e-9, "unmarked");
      assertTrue(VizModernizeUtil.modernize(vs) > 0, "premise: modernize touched the chart");
      assertNull(alpha(spec.build(info).point()), "after Modernize");
      VizModernizeUtil.revert(vs);
      assertEquals(0.8, alpha(spec.build(info).point()), 1e-9, "after Revert");
   }

   // criterion 11: dark
   @Test
   void aDarkMapPointIsOpaqueInTheDarkSlot() {
      Spec spec = new Spec().state();
      spec.mark = VizMark.MODERN_DARK;
      Built b = spec.build();
      assertNull(alpha(b.point()));
      assertEquals(DARK_1, b.color(b.point()));
   }

   // criterion 12: the legend flag
   @Test
   void theLegendFlagIsSetOnlyForANonWebNonContourModernPointMap() {
      assertTrue(new Spec().state().colored().build().graph.isLegendOpaque());
      assertTrue(new Spec().state().sized().build().graph.isLegendOpaque());
      assertFalse(new Spec().state().web().colored().build().graph.isLegendOpaque());
      Spec contour = new Spec().colored();
      contour.contour = true;
      assertFalse(contour.build().graph.isLegendOpaque());
      Spec classic = new Spec().state().colored();
      classic.mark = null;
      assertFalse(classic.build().graph.isLegendOpaque());
   }

   // criterion 13: the legend swatch and band
   @Test
   void aColourFieldMapPointsLegendIsSolidExceptOnAWebMap() {
      Spec dim = new Spec().state().colored();
      dim.byDimension = true;
      List<Integer> swatches = swatchAlphas(dim);
      assertFalse(swatches.isEmpty(), "premise: swatches");
      swatches.forEach(a -> assertEquals(255, a));
      assertEquals(255, bandAlpha(new Spec().state().colored()));

      Spec web = new Spec().state().web().colored();
      web.byDimension = true;
      List<Integer> webSwatches = swatchAlphas(web);
      assertFalse(webSwatches.isEmpty(), "premise: swatches");
      webSwatches.forEach(a -> assertEquals(204, a));
   }

   private static Double alpha(GraphElement elem) {
      Object a = elem.getHint(GraphElement.HINT_ALPHA);
      return a == null ? null : ((Number) a).doubleValue();
   }

   private static double brightness(GraphElement elem) {
      return ((ColorFrame) elem.getColorFrame()).getBrightness();
   }

   private static List<Integer> swatchAlphas(Spec spec) {
      LegendGroup group = legends(spec);
      List<Integer> alphas = new ArrayList<>();

      for(int i = 0; i < group.getLegendCount(); i++) {
         Legend legend = group.getLegend(i);

         for(int j = 0; j < legend.getVisualCount(); j++) {
            if(legend.getVisual(j) instanceof LegendItem item && item.getSymbolColor() != null) {
               alphas.add(item.getSymbolColor().getAlpha());
            }
         }
      }

      return alphas;
   }

   private static int bandAlpha(Spec spec) {
      LegendGroup group = legends(spec);
      ColorLegendBand band = null;

      for(int i = 0; i < group.getLegendCount(); i++) {
         Legend legend = group.getLegend(i);

         for(int j = 0; j < legend.getVisualCount(); j++) {
            if(legend.getVisual(j) instanceof ColorLegendBand b) {
               band = b;
            }
         }
      }

      assertNotNull(band, "premise: a colour band");
      Point2D pos = band.getPosition();
      Dimension2D size = band.getSize();
      int x = (int) Math.round(pos.getX() + size.getWidth() / 2);
      int y = (int) Math.round(pos.getY() + size.getHeight() / 2);
      BufferedImage image = new BufferedImage(x + 50, y + 50, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();

      try {
         band.paint(g);
      }
      finally {
         g.dispose();
      }

      return new Color(image.getRGB(x, y), true).getAlpha();
   }

   private static LegendGroup legends(Spec spec) {
      Built b = spec.build();
      VGraph vgraph = Plotter.getPlotter(b.graph).plotAndLayout(b.data, 0, 0, 600, 400);
      assertNotNull(vgraph.getLegendGroup(), "premise: a legend");
      return vgraph.getLegendGroup();
   }

   private record Built(EGraph graph, DataSet data) {
      List<PointElement> points() {
         List<PointElement> list = new ArrayList<>();

         for(int i = 0; i < graph.getElementCount(); i++) {
            if(graph.getElement(i) instanceof PointElement elem) {
               list.add(elem);
            }
         }

         assertFalse(list.isEmpty(), "premise: the map draws a point element");
         return list;
      }

      PointElement point() {
         return points().get(0);
      }

      PolygonElement polygon() {
         for(int i = 0; i < graph.getElementCount(); i++) {
            if(graph.getElement(i) instanceof PolygonElement elem) {
               return elem;
            }
         }

         return fail("premise: a polygon element");
      }

      int polygons() {
         int n = 0;

         for(int i = 0; i < graph.getElementCount(); i++) {
            n += graph.getElement(i) instanceof PolygonElement ? 1 : 0;
         }

         return n;
      }

      Color color(GraphElement elem) {
         return ((ColorFrame) elem.getColorFrame()).getColor(data, elem.getVar(0), 0);
      }
   }

   // a city (and optionally state) map; every field is a switch
   private static final class Spec {
      VizMark mark = VizMark.MODERN_LIGHT;
      boolean city = true;
      boolean state;
      boolean colored;
      boolean byDimension;
      boolean sized;
      boolean contour;
      boolean path;
      boolean web;
      boolean brushed;
      boolean highlighted;
      Double alpha;
      Color pick;

      Spec state() {
         state = true;
         return this;
      }

      Spec colored() {
         colored = true;
         return this;
      }

      Spec sized() {
         sized = true;
         return this;
      }

      Spec web() {
         web = true;
         return this;
      }

      ChartVSAssemblyInfo info() {
         if(web) {
            SreeEnv.setProperty("webmap.service", "mapbox");
            SreeEnv.setProperty("mapbox.user", "user");
            SreeEnv.setProperty("mapbox.token", "token");
            SreeEnv.setProperty("mapbox.style", "style");
         }

         VSMapInfo map = new VSMapInfo();
         map.setMeasureMapType("U.S.");

         if(state) {
            VSChartGeoRef geo = geo("State", "2");
            map.addGeoField(geo);
            map.addRTGeoField(geo);
         }

         if(city) {
            VSChartGeoRef geo = geo("City", "1001");
            map.addGeoField(geo);
            map.addRTGeoField(geo);
         }

         map.setChartType(contour ? GraphTypes.CHART_MAP_CONTOUR : GraphTypes.CHART_MAP);
         VSChartAggregateRef var = new VSChartAggregateRef();
         var.setDataRef(new BaseField("Var"));
         var.setFormulaValue("Sum");

         if(colored) {
            VSAestheticRef color = new VSAestheticRef();

            if(byDimension) {
               VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField("City"));
               dim.setGroupColumnValue("City");
               color.setDataRef(dim);
               color.setRTDataRef(dim);
               color.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
            }
            else {
               color.setDataRef(var);
               color.setRTDataRef(var);
               color.setVisualFrameWrapper(new TealColorFrameWrapper());
            }

            map.setColorField(color);
         }

         if(sized) {
            VSAestheticRef size = new VSAestheticRef();
            size.setDataRef(var);
            size.setRTDataRef(var);
            size.setVisualFrameWrapper(new LinearSizeFrameWrapper());
            map.setSizeField(size);
         }

         if(path) {
            VSChartDimensionRef route = new VSChartDimensionRef(new BaseField("Route"));
            route.setGroupColumnValue("Route");
            map.setPathField(route);
         }

         if(pick != null) {
            StaticColorFrameWrapper wrapper = (StaticColorFrameWrapper) map.getColorFrameWrapper();
            wrapper.setUserColor(pick);
            wrapper.setChanged(true);
         }

         if(highlighted) {
            TextHighlight h = new TextHighlight();
            h.setName("small");
            h.setForeground(new Color(0xFF00FF));
            AssetCondition c = new AssetCondition(XSchema.DOUBLE);
            c.setOperation(XCondition.LESS_THAN);
            c.addValue(600.0);
            ConditionList list = new ConditionList();
            list.append(new ConditionItem(
               new ColumnRef(new AttributeRef(null, "Sum(Var)")), c, 0));
            h.setConditionGroup(list);
            HighlightGroup group = new HighlightGroup();
            group.addHighlight("small", h);
            map.setHighlightGroup(group);
         }

         ChartDescriptor desc = new ChartDescriptor();

         if(alpha != null) {
            desc.getPlotDescriptor().setAlpha(alpha);
         }

         if(web) {
            desc.getPlotDescriptor().setWebMap(true);
            // a drawn map has cleared the facet flag, which starts true
            map.setFacet(false);
         }

         ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
         info.setVSChartInfo(map);
         info.setChartDescriptor(desc);
         info.setViewsheet(new Viewsheet());
         info.setVizMark(mark);

         if(mark != null) {
            VizModernizeUtil.reseedAfterRestore(info);
         }

         return info;
      }

      Built build() {
         return build(info());
      }

      Built build(ChartVSAssemblyInfo info) {
         Object[][] rows = {
            { "State", "City", "Route", "Sum(Var)" },
            { "California", "Los Angeles", "r1", 10.0 }, { "New York", "New York", "r1", 50.0 },
            { "Texas", "Dallas", "r1", 90.0 },
         };
         GraphGenerator gen = GraphGenerator.getGenerator(
            info, brushed ? new DefaultDataSet(rows) : null, new DefaultDataSet(rows),
            new VariableTable(), null, XSourceInfo.NONE, null);
         return new Built(gen.createEGraph(), gen.getData());
      }

      private static VSChartGeoRef geo(String name, String layer) {
         VSChartGeoRef geo = new VSChartGeoRef(new AttributeRef(null, name));
         geo.setGroupColumnValue(name);
         geo.setDataType(XSchema.STRING);
         geo.getGeographicOption().setLayerValue(layer);
         return geo;
      }
   }
}
