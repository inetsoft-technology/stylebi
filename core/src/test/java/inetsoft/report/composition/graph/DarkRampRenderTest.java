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
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.RelationElement;
import inetsoft.graph.guide.legend.*;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.visual.ElementVO;
import inetsoft.report.filter.*;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.uql.viewsheet.internal.*;

import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.*;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Feature #85036: a dark chart draws Teal and Amber, seeded or picked, from a dim lowest value to a
 * bright highest one. The stored ramp stays as it is, and nothing else changes.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DarkRampRenderTest {
   @AfterEach
   void reset() {
      for(String name : new String[] { "viewsheet.modernVisualization", "viewsheet.darkMode",
                                       "viewsheet.density", "webmap.service", "mapbox.user",
                                       "mapbox.token", "mapbox.style", "google.maps.key",
                                       "map.empty.color" })
      {
         SreeEnv.setProperty(name, null);
      }
   }

   static Stream<Supplier<LinearColorFrameWrapper>> ramps() {
      return Stream.of(TealColorFrameWrapper::new, () -> author(new TealColorFrameWrapper()),
                       AmberColorFrameWrapper::new, () -> author(new AmberColorFrameWrapper()));
   }

   // the marks

   @ParameterizedTest
   @MethodSource("ramps")
   void marksRunFromDimToBright(Supplier<LinearColorFrameWrapper> ramp) {
      for(int type : new int[] { GraphTypes.CHART_BAR, GraphTypes.CHART_POINT,
                                 GraphTypes.CHART_TREEMAP })
      {
         LinearColorFrameWrapper wrapper = ramp.get();
         ChartVSAssemblyInfo info = info(chart(type, wrapper), VizMark.MODERN_DARK);
         GraphGenerator gen = generator(info, rows(0, 5, 10), null);
         EGraph graph = gen.createEGraph();
         LinearColorFrame frame = ramp(graph);
         assertDrawsDark(wrapper, frame);

         Map<Double, Color> drawn = drawnColors(graph, gen);
         double alpha = type == GraphTypes.CHART_POINT ? 0.8 : 1;
         assertEquals(Set.of(0.0, 5.0, 10.0), drawn.keySet(), "premise: every mark is drawn");

         for(Map.Entry<Double, Color> mark : drawn.entrySet()) {
            assertNear(over(frame.getColor((Object) mark.getKey()), alpha), mark.getValue(),
                       "type " + type + " value " + mark.getKey());
         }

         double low = contrast(drawn.get(0.0));
         double high = contrast(drawn.get(10.0));
         assertTrue(low >= (type == GraphTypes.CHART_POINT ? 1.48 : 1.6), "lowest " + low);
         assertTrue(contrast(drawn.get(5.0)) > low && high > contrast(drawn.get(5.0)), "rising");
         assertTrue(high >= 3, "highest " + high);
      }
   }

   @Test
   void aRampOnOneMeasureDrawsTheDarkStops() {
      for(LinearColorFrameWrapper wrapper : List.of(new TealColorFrameWrapper(),
                                                    author(new AmberColorFrameWrapper())))
      {
         VSChartInfo cinfo = chart(GraphTypes.CHART_BAR, wrapper);
         AestheticRef color = cinfo.getColorField();
         cinfo.setColorField(null);
         cinfo.setMultiStyles(true);
         VSChartAggregateRef total = (VSChartAggregateRef) cinfo.getYField(0);
         total.setColorField(color);
         total.setChartType(GraphTypes.CHART_BAR);
         total.setRTChartType(GraphTypes.CHART_BAR);
         assertTrue(cinfo.isMultiAesthetic(), "premise: a ramp per measure");
         assertDrawsDark(wrapper, ramp(graph(info(cinfo, VizMark.MODERN_DARK))));
      }
   }

   @Test
   void aRelationNodeColourDrawsTheDarkStops() {
      for(LinearColorFrameWrapper wrapper : List.of(new TealColorFrameWrapper(),
                                                    author(new AmberColorFrameWrapper())))
      {
         VisualFrame stored = wrapper.getVisualFrame();
         assertDrawsDark(wrapper, nodeFrame(wrapper, VizMark.MODERN_DARK));
         assertSame(stored, wrapper.getVisualFrame());
         assertStoredIsLight(wrapper);
         assertDrawsLight(wrapper, nodeFrame(wrapper, VizMark.MODERN_LIGHT));
      }
   }

   @Test
   void aBrushedChartDrawsTheDarkStops() {
      for(LinearColorFrameWrapper wrapper : List.of(new TealColorFrameWrapper(),
                                                    author(new AmberColorFrameWrapper())))
      {
         ChartVSAssemblyInfo source =
            spy(info(chart(GraphTypes.CHART_BAR, wrapper), VizMark.MODERN_DARK));
         doReturn(stateIs("NY")).when(source).getBrushConditionList(null, false);
         ColorFrame frame = graph(source).getElement(0).getColorFrame();
         DefaultDataSet data = new DefaultDataSet(rows(0, 5, 10));
         assertInstanceOf(CompositeColorFrame.class, frame, "premise: brushed");
         assertDrawsDark(wrapper, find(frame));
         assertEquals(find(frame).getColor((Object) 5.0), frame.getColor(data, TOTAL, 1),
                      "the selected mark keeps the ramp's colour");
         assertNotEquals(find(frame).getColor((Object) 10.0), frame.getColor(data, TOTAL, 2),
                         "the other marks recede");

         ChartVSAssemblyInfo target = info(chart(GraphTypes.CHART_BAR, wrapper),
                                           VizMark.MODERN_DARK);
         EGraph brushed = generator(target, rows(0, 5, 10), rows(5, 10)).createEGraph();

         for(int i = 0; i < brushed.getElementCount(); i++) {
            assertDrawsDark(wrapper, find(brushed.getElement(i).getColorFrame()));
         }
      }
   }

   @Test
   void aHighlightedChartDrawsTheDarkStopsAroundTheHighlight() {
      for(LinearColorFrameWrapper wrapper : List.of(new TealColorFrameWrapper(),
                                                    author(new AmberColorFrameWrapper())))
      {
         TextHighlight rule = new TextHighlight();
         rule.setName("rule");
         rule.setConditionGroup(stateIs("NY"));
         rule.setForeground(Color.RED);
         HighlightGroup group = new HighlightGroup();
         group.addHighlight("rule", rule);
         VSChartInfo cinfo = chart(GraphTypes.CHART_BAR, wrapper);
         ((VSChartAggregateRef) cinfo.getYField(0)).setHighlightGroup(group);

         ColorFrame frame = graph(info(cinfo, VizMark.MODERN_DARK)).getElement(0).getColorFrame();
         DefaultDataSet data = new DefaultDataSet(rows(0, 5, 10));
         assertDrawsDark(wrapper, find(frame));
         assertEquals(Color.RED, frame.getColor(data, TOTAL, 1));
         assertEquals(find(frame).getColor((Object) 10.0), frame.getColor(data, TOTAL, 2));
      }
   }

   // the legend

   @Test
   void theLegendBandRunsLikeTheMarks() {
      for(LinearColorFrameWrapper wrapper : List.of(new TealColorFrameWrapper(),
                                                    author(new AmberColorFrameWrapper())))
      {
         GraphGenerator gen = generator(info(chart(GraphTypes.CHART_BAR, wrapper),
                                             VizMark.MODERN_DARK), rows(0, 5, 10), null);
         EGraph graph = gen.createEGraph();
         VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, 600, 400);
         Legend legend = legend(vgraph);
         LinearColorFrame band = (LinearColorFrame) legend.getVisualFrame();

         for(double value : new double[] { 0, 5, 10 }) {
            assertEquals(ramp(graph).getColor((Object) value), band.getColor((Object) value));
         }

         Color[] ends = bandEnds(legend);
         assertTrue(contrast(ends[0]) < contrast(ends[1]), "dim at the low label");
         assertTrue(contrast(ends[1]) >= 3, "bright at the high label");
      }
   }

   // R2: an author's reversed scale wins, and the legend agrees with the marks
   @Test
   void anAuthorsReversedScaleIsKept() {
      LinearColorFrameWrapper wrapper = author(new TealColorFrameWrapper());
      ChartVSAssemblyInfo info = info(chart(GraphTypes.CHART_BAR, wrapper), VizMark.MODERN_DARK);
      info.getChartDescriptor().getLegendsDescriptor().getColorLegendDescriptor()
         .setReversed(true);
      GraphGenerator gen = generator(info, rows(0, 5, 10), null);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, 600, 400);
      LinearColorFrame band = (LinearColorFrame) legend(vgraph).getVisualFrame();

      assertTrue(contrast(ramp(graph).getColor((Object) 0.0)) >
                    contrast(ramp(graph).getColor((Object) 10.0)));
      assertEquals(ramp(graph).getColor((Object) 0.0), band.getColor((Object) 0.0));
      assertEquals(ramp(graph).getColor((Object) 10.0), band.getColor((Object) 10.0));
   }

   // values, order and labels don't depend on the mark's stops
   @Test
   void theLegendLabelsAndScaleAreThoseOfALightChart() {
      List<List<String>> labels = new ArrayList<>();
      List<Double> bounds = new ArrayList<>();

      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }) {
         GraphGenerator gen = generator(info(chart(GraphTypes.CHART_BAR,
                                                   new TealColorFrameWrapper()), mark),
                                        rows(3, 5, 9), null);
         EGraph graph = gen.createEGraph();
         VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, 600, 400);
         List<String> texts = new ArrayList<>();

         for(int i = 0; i < legend(vgraph).getVisualCount(); i++) {
            if(legend(vgraph).getVisual(i) instanceof VLabel label) {
               texts.add(String.valueOf(label.getLabel()));
            }
         }

         labels.add(texts);
         bounds.add(ramp(graph).getScale().getMin());
         bounds.add(ramp(graph).getScale().getMax());
      }

      assertFalse(labels.get(0).isEmpty(), "premise: legend labels");
      assertEquals(labels.get(0), labels.get(1));
      assertEquals(bounds.subList(0, 2), bounds.subList(2, 4));
   }

   // the stored ramp

   @ParameterizedTest
   @MethodSource("ramps")
   void drawingChangesNothingStored(Supplier<LinearColorFrameWrapper> ramp) {
      LinearColorFrameWrapper wrapper = ramp.get();
      VisualFrame stored = wrapper.getVisualFrame();
      ChartVSAssemblyInfo info = info(chart(GraphTypes.CHART_BAR, wrapper), VizMark.MODERN_DARK);
      String before = xml(wrapper);
      assertDrawsDark(wrapper, ramp(graph(info)));

      assertSame(wrapper, info.getVSChartInfo().getColorField().getVisualFrameWrapper());
      assertSame(stored, wrapper.getVisualFrame());
      assertStoredIsLight(wrapper);
      assertEquals(before, xml(wrapper));

      // the same stored chart follows its mark
      info.setVizMark(VizMark.MODERN_LIGHT);
      assertDrawsLight(wrapper, ramp(graph(info)));
      info.setVizMark(VizMark.MODERN_DARK);
      assertDrawsDark(wrapper, ramp(graph(info)));
   }

   // a frame a script puts on the drawn graph is drawn as written
   @Test
   void aRampAScriptPutsOnTheGraphIsDrawnAsWritten() {
      GraphGenerator gen = generator(info(chart(GraphTypes.CHART_BAR, new TealColorFrameWrapper()),
                                          VizMark.MODERN_DARK), rows(0, 5, 10), null);
      EGraph graph = gen.createEGraph();
      TealColorFrame written = new TealColorFrame();
      written.setField(VAR_FIELD);
      graph.getElement(0).setColorFrame(written);
      Map<Double, Color> drawn = drawnColors(graph, gen);
      assertNear(new TealColorFrame().getColor(0.0), drawn.get(0.0), "lowest");
      assertNear(new TealColorFrame().getColor(1.0), drawn.get(10.0), "highest");
   }

   // what must not change

   @Test
   void lightClassicAndReportChartsKeepTheLightStops() {
      for(Supplier<LinearColorFrameWrapper> ramp : ramps().toList()) {
         for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, null }) {
            LinearColorFrameWrapper wrapper = ramp.get();
            assertDrawsLight(wrapper,
                             ramp(graph(info(chart(GraphTypes.CHART_BAR, wrapper), mark))));
         }

         LinearColorFrameWrapper wrapper = ramp.get();
         EGraph report = GraphGenerator.getGenerator(
            chart(GraphTypes.CHART_BAR, wrapper), new ChartDescriptor(), null, null,
            new DefaultDataSet(rows(0, 5, 10)), new VariableTable(), XSourceInfo.NONE, null)
            .createEGraph();
         assertDrawsLight(wrapper, ramp(report));
      }
   }

   @Test
   void otherRampsAreTheSameOnADarkChart() {
      GradientColorFrameWrapper custom = new GradientColorFrameWrapper();

      for(LinearColorFrameWrapper wrapper : List.of(new VarianceColorFrameWrapper(),
                                                    author(new VarianceColorFrameWrapper()),
                                                    new BluesColorFrameWrapper(), custom))
      {
         LinearColorFrame stored = (LinearColorFrame) wrapper.getVisualFrame().clone();
         LinearColorFrame frame =
            ramp(graph(info(chart(GraphTypes.CHART_BAR, wrapper), VizMark.MODERN_DARK)));
         assertSame(stored.getClass(), frame.getClass());

         for(double t : POSITIONS) {
            assertEquals(stored.getColor(t), frame.getColor(t));
         }
      }
   }

   @Test
   void aSeededTealCrossingZeroStillDrawsVariance() {
      ChartVSAssemblyInfo info =
         info(chart(GraphTypes.CHART_BAR, new TealColorFrameWrapper()), VizMark.MODERN_DARK);
      LinearColorFrame frame = ramp(generator(info, rows(-2, 5, 8), null).createEGraph());
      assertTrue(((AutoDivergingColorFrame) frame).isDiverging());

      for(double t : POSITIONS) {
         assertEquals(new VarianceColorFrame().getColor(t), frame.getColor(t));
      }
   }

   // D2: a contour keeps its own rules, with and without the dark direction
   @Test
   void aContourNeverDrawsTheDarkStops() {
      for(int type : new int[] { GraphTypes.CHART_SCATTER_CONTOUR, GraphTypes.CHART_MAP_CONTOUR }) {
         assertFalse(draws(type, new ChartDescriptor(), null));
      }

      // a colour field left on a contour
      LinearColorFrameWrapper wrapper = author(new AmberColorFrameWrapper());
      VSChartInfo cinfo = chart(GraphTypes.CHART_POINT, wrapper);
      cinfo.setChartType(GraphTypes.CHART_SCATTER_CONTOUR);
      cinfo.setRTChartType(GraphTypes.CHART_SCATTER_CONTOUR);
      ChartVSAssemblyInfo info = info(cinfo, VizMark.MODERN_DARK);
      assertDrawsLight(wrapper, find(generator(info, rows(0, 5, 10), null).getColorFrame(null)));
   }

   // D3: a chart that paints its own light surface keeps the light stops

   @Test
   void aLightSurfaceOfTheChartsOwnKeepsTheLightStops() {
      LinearColorFrameWrapper wrapper = author(new AmberColorFrameWrapper());
      ChartVSAssemblyInfo plot = info(chart(GraphTypes.CHART_BAR, wrapper), VizMark.MODERN_DARK);
      plot.getChartDescriptor().getPlotDescriptor().setBackground(Color.WHITE);
      assertDrawsLight(wrapper, ramp(graph(plot)));
      plot.getChartDescriptor().getPlotDescriptor().setBackground(new Color(0x101010));
      assertDrawsDark(wrapper, ramp(graph(plot)));

      // a script changes the runtime descriptor
      ChartDescriptor runtime = (ChartDescriptor) plot.getChartDescriptor().clone();
      runtime.getPlotDescriptor().setBackground(Color.WHITE);
      plot.setRTChartDescriptor(runtime);
      assertDrawsLight(wrapper, ramp(graph(plot)));

      ChartVSAssemblyInfo card = info(chart(GraphTypes.CHART_BAR, wrapper), VizMark.MODERN_DARK);
      assertTrue(card.getFormat().isDefaultCardTint(), "premise: the seeded tint is no surface");
      assertDrawsDark(wrapper, ramp(graph(card)));
      card.getFormat().getUserDefinedFormat().setBackground(Color.WHITE);
      assertDrawsLight(wrapper, ramp(graph(card)));
   }

   @Test
   void aTranslucentSurfaceIsJudgedAsItLooks() {
      assertTrue(draws(GraphTypes.CHART_BAR, new ChartDescriptor(), card(39)));
      assertFalse(draws(GraphTypes.CHART_BAR, new ChartDescriptor(), card(40)));

      // a dark plot over a light card
      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setBackground(new Color(0x101010));
      assertTrue(draws(GraphTypes.CHART_BAR, desc, card(100)));

      // an export's substitute card is no author's surface
      VSCompositeFormat excel = new VSCompositeFormat();
      excel.getDefaultFormat().setBackground(Color.WHITE);
      assertTrue(draws(GraphTypes.CHART_BAR, new ChartDescriptor(), excel));
   }

   @Test
   void aMapIsJudgedByItsLand() {
      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setBackground(Color.WHITE);
      desc.getPlotDescriptor().setEmptyColor(new Color(0x4A484F), CompositeValue.Type.USER);
      assertTrue(draws(GraphTypes.CHART_MAP, desc, card(100)), "dark land on a white plot");

      desc.getPlotDescriptor().setBackground(null, CompositeValue.Type.USER);
      desc.getPlotDescriptor().setEmptyColor(new Color(0xD6D2C8), CompositeValue.Type.USER);
      assertFalse(draws(GraphTypes.CHART_MAP, desc, null), "light land");
      assertTrue(draws(GraphTypes.CHART_BAR, desc, null), "only a map has land");

      desc.getPlotDescriptor().setWebMap(true);
      assertFalse(draws(GraphTypes.CHART_MAP, desc, null), "no web map service: the land");
      desc.getPlotDescriptor().setEmptyColor(new Color(0x4A484F), CompositeValue.Type.USER);
      assertTrue(draws(GraphTypes.CHART_MAP, desc, null), "no web map service: the dark land");
   }

   // D6: the tiles are the surface, Google's are light and a Mapbox style is unknown
   @ParameterizedTest
   @ValueSource(strings = { "googlemaps", "mapbox" })
   void aMapOnWebMapTilesKeepsTheLightStops(String service) {
      for(boolean points : new boolean[] { false, true }) {
         for(LinearColorFrameWrapper wrapper : List.of(new TealColorFrameWrapper(),
                                                       author(new AmberColorFrameWrapper())))
         {
            webMapService(null);
            ChartVSAssemblyInfo info = info(map(points, wrapper), VizMark.MODERN_DARK);
            info.getChartDescriptor().getPlotDescriptor().setWebMap(true);
            assertMapDraws(wrapper, info, null, true);

            webMapService(service);
            assertMapDraws(wrapper, info, null, false);
            assertMapDraws(wrapper, info, new Dimension(600, 400), false);
            // over the service's size limit the chart draws its own dark land
            assertMapDraws(wrapper, info, new Dimension(1300, 400), true);
         }
      }

      // the first draw of a new map, whose facet flag is not known yet
      LinearColorFrameWrapper wrapper = new TealColorFrameWrapper();
      ChartVSAssemblyInfo fresh = info(map(false, wrapper), VizMark.MODERN_DARK);
      fresh.getChartDescriptor().getPlotDescriptor().setWebMap(true);
      assertTrue(fresh.getVSChartInfo().isFacet(), "premise: not drawn yet");
      assertMapDraws(wrapper, fresh, null, false);

      // a facet draws its land, not tiles
      ChartVSAssemblyInfo facet = info(map(false, wrapper), VizMark.MODERN_DARK);
      facet.getVSChartInfo().addXField(dim("City"));
      facet.getChartDescriptor().getPlotDescriptor().setWebMap(true);
      assertTrue(DivergingRamps.drawsDarkRamp(
         facet.getVSChartInfo(), facet.getChartDescriptor(), facet.getFormat(),
         VizContext.of(VizMark.MODERN_DARK), null));

      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setWebMap(true);
      assertFalse(draws(GraphTypes.CHART_MAP, desc, null));
      assertTrue(draws(GraphTypes.CHART_BAR, desc, null), "only a map has tiles");
   }

   // a contour map on tiles keeps following its mark (#83363)
   @ParameterizedTest
   @ValueSource(strings = { "googlemaps", "mapbox" })
   void aContourMapOnWebMapTilesKeepsItsOwnRule(String service) {
      webMapService(service);
      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setWebMap(true);
      VSMapInfo map = new VSMapInfo();
      map.setChartType(GraphTypes.CHART_MAP_CONTOUR);
      TealColorFrameWrapper flagged = new TealColorFrameWrapper();
      flagged.setDarkDirection(true);
      VizContext dark = VizContext.of(VizMark.MODERN_DARK);

      map.setFacet(false);
      Color surface = DivergingRamps.contourSurface(map, desc, null, dark, null);
      assertNull(surface);
      assertTrue(DivergingRamps.drawsDarkDirection(flagged, GraphTypes.CHART_MAP_CONTOUR, dark,
                                                   surface));
      assertFalse(draws(GraphTypes.CHART_MAP_CONTOUR, desc, null));
   }

   private static void webMapService(String service) {
      SreeEnv.setProperty("webmap.service", service);
      SreeEnv.setProperty("google.maps.key", "key");
      SreeEnv.setProperty("mapbox.user", "user");
      SreeEnv.setProperty("mapbox.token", "token");
      SreeEnv.setProperty("mapbox.style", "style");
   }

   // the ramp on the marks and in the legend; the floor of a default Teal on regions is kept
   private static void assertMapDraws(LinearColorFrameWrapper wrapper, ChartVSAssemblyInfo info,
                                      Dimension size, boolean dark)
   {
      Object[][] rows = {
         { "State", "City", VAR_FIELD }, { "California", "Los Angeles", 1.0 },
         { "New York", "New York", 5.0 }, { "Texas", "Dallas", 9.0 } };
      GraphGenerator gen = GraphGenerator.getGenerator(
         info, null, new DefaultDataSet(rows), new VariableTable(), null, XSourceInfo.NONE, size);
      EGraph graph = gen.createEGraph();
      HouseSequentialColorFrame expected = wrapper instanceof TealColorFrameWrapper ?
         new TealColorFrame() : new AmberColorFrame();
      expected.setDark(dark);
      List<LinearColorFrame> frames = new ArrayList<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         LinearColorFrame frame = linear(graph.getElement(i).getColorFrame());

         if(frame != null) {
            frames.add(frame);
         }
      }

      assertFalse(frames.isEmpty(), "premise: the map draws a ramp");
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, 600, 400);
      frames.add((LinearColorFrame) legend(vgraph).getVisualFrame());

      for(LinearColorFrame frame : frames) {
         double low = frame instanceof AutoDivergingColorFrame auto ? auto.getLowStop() : 0;

         for(double t : POSITIONS) {
            assertEquals(expected.getColor(low + (1 - low) * t), frame.getColor(t), "at " + t);
         }
      }
   }

   // a map of states, or of cities as points
   private static VSMapInfo map(boolean points, LinearColorFrameWrapper ramp) {
      VSMapInfo map = new VSMapInfo();
      map.setMeasureMapType("U.S.");
      VSChartGeoRef geo = new VSChartGeoRef(new AttributeRef(null, points ? "City" : "State"));
      geo.setGroupColumnValue(points ? "City" : "State");
      geo.setDataType(XSchema.STRING);
      geo.getGeographicOption().setLayerValue(points ? "1001" : "2");
      map.addGeoField(geo);
      map.addRTGeoField(geo);

      if(!points) {
         ((StaticShapeFrame) map.getShapeFrame()).setShape(GShape.NIL);
      }

      map.setChartType(GraphTypes.CHART_MAP);
      map.setColorField(colorRef(ramp));
      return map;
   }

   private static VSCompositeFormat card(int alpha) {
      VSCompositeFormat card = new VSCompositeFormat();
      card.getUserDefinedFormat().setBackground(Color.WHITE);
      card.getUserDefinedFormat().setAlphaValue(alpha);
      return card;
   }

   private static boolean draws(int type, ChartDescriptor desc, VSCompositeFormat card) {
      VSChartInfo cinfo = GraphTypes.isGeo(type) ? new VSMapInfo() : new DefaultVSChartInfo();
      cinfo.setChartType(type);
      cinfo.setFacet(false);
      return DivergingRamps.drawsDarkRamp(cinfo, desc, card, VizContext.of(VizMark.MODERN_DARK),
                                          null);
   }

   private static void assertDrawsDark(LinearColorFrameWrapper wrapper, LinearColorFrame drawn) {
      HouseSequentialColorFrame expected =
         (HouseSequentialColorFrame) wrapper.getVisualFrame().clone();
      expected.setDark(true);
      assertSameColors(expected, drawn);
   }

   private static void assertDrawsLight(LinearColorFrameWrapper wrapper, LinearColorFrame drawn) {
      assertSameColors(wrapper instanceof TealColorFrameWrapper ? new TealColorFrame() :
                          new AmberColorFrame(), drawn);
   }

   private static void assertStoredIsLight(LinearColorFrameWrapper wrapper) {
      assertFalse(((HouseSequentialColorFrame) wrapper.getVisualFrame()).isDark());
      assertDrawsLight(wrapper, (LinearColorFrame) wrapper.getVisualFrame());
   }

   private static void assertSameColors(LinearColorFrame expected, LinearColorFrame drawn) {
      for(double t : POSITIONS) {
         assertEquals(expected.getColor(t), drawn.getColor(t), "at " + t);
      }
   }

   private static String xml(LinearColorFrameWrapper wrapper) {
      StringWriter buf = new StringWriter();
      wrapper.writeXML(new PrintWriter(buf, true));
      return buf.toString();
   }

   // the pixel at the centre of each mark on the dark card, by the value on Color
   private static Map<Double, Color> drawnColors(EGraph graph, GraphGenerator gen) {
      // the Batik support is not on the core test classpath
      SVGSupport support = mock(SVGSupport.class);

      try(MockedStatic<SVGSupport> svg = mockStatic(SVGSupport.class)) {
         svg.when(SVGSupport::getInstance).thenReturn(support);
         return drawnColors0(graph, gen);
      }
   }

   private static Map<Double, Color> drawnColors0(EGraph graph, GraphGenerator gen) {
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, 600, 400);
      Map<Double, Color> drawn = new HashMap<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof ElementVO vo && vo.getShapes().length > 0 &&
            vo.getSubRowIndex() >= 0)
         {
            BufferedImage image = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            g.setColor(CARD);
            g.fillRect(0, 0, 600, 400);
            vo.paint(g);
            g.dispose();
            Rectangle2D box = vo.getShapes()[0].getBounds2D();
            assertTrue(new Rectangle(0, 0, 600, 400).contains(box.getCenterX(), box.getCenterY()),
                       "premise: the mark is on the image " + box);
            Object value = gen.getData().getData(VAR_FIELD, vo.getSubRowIndex());
            drawn.put(((Number) value).doubleValue(),
                      new Color(image.getRGB((int) box.getCenterX(), (int) box.getCenterY())));
         }
      }

      return drawn;
   }

   private static Legend legend(VGraph vgraph) {
      LegendGroup group = vgraph.getLegendGroup();
      assertNotNull(group, "premise: the chart has a legend");

      for(int i = 0; i < group.getLegendCount(); i++) {
         if(group.getLegend(i).getVisualFrame() instanceof LinearColorFrame) {
            return group.getLegend(i);
         }
      }

      return fail("premise: a colour band legend");
   }

   // the colours near the left (low) and right (high) end of the painted band
   private static Color[] bandEnds(Legend legend) {
      for(int i = 0; i < legend.getVisualCount(); i++) {
         if(legend.getVisual(i) instanceof ColorLegendBand band) {
            Rectangle2D bounds = band.getBounds();
            BufferedImage image = new BufferedImage(400, 80, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            g.setColor(CARD);
            g.fillRect(0, 0, 400, 80);
            // the band fills from 5px below its y
            g.translate(10 - bounds.getX(), 25 - bounds.getY());
            band.paint(g);
            g.dispose();
            int row = 20 + (int) (bounds.getHeight() / 2);
            return new Color[] { new Color(image.getRGB(13, row)),
                                 new Color(image.getRGB(7 + (int) bounds.getWidth(), row)) };
         }
      }

      return fail("premise: a colour band");
   }

   private static void assertNear(Color expected, Color actual, String message) {
      assertEquals(expected.getRed(), actual.getRed(), 2, message);
      assertEquals(expected.getGreen(), actual.getGreen(), 2, message);
      assertEquals(expected.getBlue(), actual.getBlue(), 2, message);
   }

   private static Color over(Color c, double alpha) {
      return new Color((int) Math.round(c.getRed() * alpha + CARD.getRed() * (1 - alpha)),
                       (int) Math.round(c.getGreen() * alpha + CARD.getGreen() * (1 - alpha)),
                       (int) Math.round(c.getBlue() * alpha + CARD.getBlue() * (1 - alpha)));
   }

   private static double contrast(Color c) {
      double a = GTool.getLuminance(c);
      double b = GTool.getLuminance(CARD);
      return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
   }

   private static <T extends LinearColorFrameWrapper> T author(T wrapper) {
      wrapper.setAuthorRamp(true);
      return wrapper;
   }

   private static ConditionList stateIs(String value) {
      AssetCondition cond = new AssetCondition(XSchema.STRING);
      cond.setOperation(XCondition.EQUAL_TO);
      cond.addValue(value);
      ConditionList conds = new ConditionList();
      conds.append(new ConditionItem(new ColumnRef(new AttributeRef(null, "State")), cond, 0));
      return conds;
   }

   private static Object[][] rows(double... values) {
      String[] states = { "CA", "NY", "TX" };
      Object[][] rows = new Object[values.length + 1][];
      rows[0] = new Object[] { "State", TOTAL, VAR_FIELD };

      for(int i = 0; i < values.length; i++) {
         rows[i + 1] = new Object[] { states[i + states.length - values.length], 100.0 * (i + 2),
                                      values[i] };
      }

      return rows;
   }

   // Sum(Total) by State, or a treemap of State sized by it, with Sum(Var) on Color
   private static VSChartInfo chart(int type, LinearColorFrameWrapper ramp) {
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(type);
      cinfo.setRTChartType(type);

      if(type == GraphTypes.CHART_TREEMAP) {
         VSAestheticRef size = new VSAestheticRef();
         size.setDataRef(agg("Total"));
         size.setVisualFrameWrapper(new LinearSizeFrameWrapper());
         cinfo.addGroupField(dim("State"));
         cinfo.setSizeField(size);
      }
      else {
         cinfo.addXField(dim("State"));
         cinfo.addYField(agg("Total"));
      }

      cinfo.setColorField(colorRef(ramp));
      cinfo.updateChartType(false);
      return cinfo;
   }

   // the node colour of a tree of Parent to Child
   private static LinearColorFrame nodeFrame(LinearColorFrameWrapper ramp, VizMark mark) {
      RelationVSChartInfo cinfo = new RelationVSChartInfo();
      cinfo.setChartType(GraphTypes.CHART_TREE);
      cinfo.setRTChartType(GraphTypes.CHART_TREE);
      cinfo.setSourceField(dim("Parent"));
      cinfo.setTargetField(dim("Child"));
      cinfo.setRTSourceField(dim("Parent"));
      cinfo.setRTTargetField(dim("Child"));
      cinfo.setNodeColorField(colorRef(ramp));
      cinfo.updateChartType(false);
      Object[][] rows = {
         { "Parent", "Child", VAR_FIELD }, { "A", "B", 1.0 }, { "A", "C", 5.0 }, { "B", "D", 9.0 }
      };
      GraphGenerator gen = generator(info(cinfo, mark), rows, null);
      EGraph graph = gen.createEGraph();
      Plotter.getPlotter(graph).plot(gen.getData());
      return find(((RelationElement) graph.getElement(0)).getNodeColorFrame());
   }

   private static VSAestheticRef colorRef(LinearColorFrameWrapper ramp) {
      VSChartAggregateRef var = agg("Var");
      VSAestheticRef color = new VSAestheticRef();
      color.setDataRef(var);
      color.setRTDataRef(var);
      color.setVisualFrameWrapper(ramp);
      return color;
   }

   private static ChartVSAssemblyInfo info(VSChartInfo cinfo, VizMark mark) {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(cinfo);
      info.setChartDescriptor(new ChartDescriptor());
      info.setVizMark(mark);
      VizModernizeUtil.reseedAfterRestore(info);
      return info;
   }

   private static EGraph graph(ChartVSAssemblyInfo info) {
      return generator(info, rows(0, 5, 10), null).createEGraph();
   }

   private static GraphGenerator generator(ChartVSAssemblyInfo info, Object[][] all,
                                           Object[][] brushed)
   {
      return brushed == null
         ? GraphGenerator.getGenerator(info, null, new DefaultDataSet(all), new VariableTable(),
                                       null, XSourceInfo.NONE, null)
         : GraphGenerator.getGenerator(info, new DefaultDataSet(all), new DefaultDataSet(brushed),
                                       new VariableTable(), null, XSourceInfo.NONE, null);
   }

   // the ramp the first element draws its colour with
   private static LinearColorFrame ramp(EGraph graph) {
      GraphElement elem = graph.getElement(0);
      return find(elem.getColorFrame());
   }

   private static LinearColorFrame find(ColorFrame frame) {
      LinearColorFrame found = linear(frame);
      assertNotNull(found, "premise: a linear colour frame draws, got " + frame);
      return found;
   }

   // the linear frame inside highlight and brushing composites
   private static LinearColorFrame linear(VisualFrame frame) {
      if(frame instanceof LinearColorFrame) {
         return (LinearColorFrame) frame;
      }

      if(frame instanceof CompositeColorFrame) {
         CompositeColorFrame composite = (CompositeColorFrame) frame;

         for(int i = 0; i < composite.getFrameCount(); i++) {
            LinearColorFrame found = linear(composite.getFrame(i));

            if(found != null) {
               return found;
            }
         }
      }

      return null;
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef agg(String name) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue("Sum");
      return agg;
   }

   private static final String TOTAL = "Sum(Total)";
   private static final String VAR_FIELD = "Sum(Var)";
   private static final double[] POSITIONS = { 0, 0.25, 0.5, 0.75, 1 };
   private static final Color CARD = new Color(0x313034);
}
