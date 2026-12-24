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
package inetsoft.web.binding.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.web.binding.model.ChartBindingModel;
import inetsoft.web.binding.service.graph.ChartAestheticService;
import inetsoft.web.binding.service.graph.ChartRefModelFactoryService;
import inetsoft.web.binding.service.graph.aesthetic.VisualFrameModelFactoryService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.io.PrintWriter;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Feature #85036: the chart binding model's darkRamp is true when the chart draws Teal and Amber
 * with their dark stops, so the colour pane and shelf show what the chart draws.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSChartBindingFactoryDarkRampTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
      SreeEnv.setProperty("webmap.service", null);
      SreeEnv.setProperty("mapbox.user", null);
      SreeEnv.setProperty("mapbox.token", null);
      SreeEnv.setProperty("mapbox.style", null);
      SreeEnv.setProperty("google.maps.key", null);
   }

   @Test
   void aDarkChartDrawsDarkRamps() {
      assertTrue(darkRamp(chart(GraphTypes.CHART_BAR, VizMark.MODERN_DARK)));
      assertTrue(darkRamp(chart(GraphTypes.CHART_TREEMAP, VizMark.MODERN_DARK)));
      assertTrue(darkRamp(chart(GraphTypes.CHART_MAP, VizMark.MODERN_DARK)));
   }

   @Test
   void aLightOrClassicChartDoesNot() {
      assertFalse(darkRamp(chart(GraphTypes.CHART_BAR, VizMark.MODERN_LIGHT)));
      assertFalse(darkRamp(chart(GraphTypes.CHART_BAR, null)));
   }

   // a contour has darkContour, and the two are never set together
   @Test
   void aContourDoesNot() {
      for(int type : new int[] { GraphTypes.CHART_SCATTER_CONTOUR, GraphTypes.CHART_MAP_CONTOUR }) {
         ChartBindingModel model = factory().createModel(chart(type, VizMark.MODERN_DARK));
         assertTrue(model.isDarkContour());
         assertFalse(model.isDarkRamp());
      }
   }

   @Test
   void aChartWithALightSurfaceOfItsOwnDoesNot() {
      ChartVSAssembly plot = chart(GraphTypes.CHART_BAR, VizMark.MODERN_DARK);
      info(plot).getChartDescriptor().getPlotDescriptor().setBackground(Color.WHITE);
      assertFalse(darkRamp(plot));

      ChartVSAssembly card = chart(GraphTypes.CHART_BAR, VizMark.MODERN_DARK);
      info(card).getFormat().getUserDefinedFormat().setBackground(Color.WHITE);
      assertFalse(darkRamp(card));

      ChartVSAssembly map = chart(GraphTypes.CHART_MAP, VizMark.MODERN_DARK);
      info(map).getChartDescriptor().getPlotDescriptor().setEmptyColor(
         new Color(0xD6D2C8), CompositeValue.Type.USER);
      assertFalse(darkRamp(map));
   }

   @Test
   void aMapOnWebMapTilesDoesNot() {
      ChartVSAssembly map = chart(GraphTypes.CHART_MAP, VizMark.MODERN_DARK);
      info(map).getChartDescriptor().getPlotDescriptor().setWebMap(true);
      assertTrue(darkRamp(map), "no service: the dark land");

      SreeEnv.setProperty("mapbox.user", "user");
      SreeEnv.setProperty("mapbox.token", "token");
      SreeEnv.setProperty("mapbox.style", "style");
      SreeEnv.setProperty("google.maps.key", "key");

      for(String service : new String[] { "googlemaps", "mapbox" }) {
         SreeEnv.setProperty("webmap.service", service);
         assertFalse(darkRamp(map), service);
      }
   }

   @Test
   void theFieldIsOptional() throws Exception {
      ObjectMapper mapper = new ObjectMapper();
      ChartBindingModel model = new ChartBindingModel();
      model.setDarkRamp(true);
      String json = mapper.writeValueAsString(model);
      assertTrue(json.contains("\"darkRamp\":true,"), json);
      assertTrue(mapper.readValue(json, ChartBindingModel.class).isDarkRamp());

      String old = json.replace("\"darkRamp\":true,", "");
      assertFalse(mapper.readValue(old, ChartBindingModel.class).isDarkRamp());
   }

   // the client sends the whole model back
   @Test
   void aPostedFlagIsNotStored() {
      ChartVSAssembly chart = chart(GraphTypes.CHART_BAR, VizMark.MODERN_DARK);
      ChartBindingModel off = factory().createModel(chart);
      off.setDarkRamp(false);
      ChartBindingModel on = factory().createModel(chart);
      assertTrue(on.isDarkRamp());

      String without = xml(factory().updateAssembly(off, chart(GraphTypes.CHART_BAR,
                                                               VizMark.MODERN_DARK)));
      String with = xml(factory().updateAssembly(on, chart(GraphTypes.CHART_BAR,
                                                           VizMark.MODERN_DARK)));
      assertEquals(without, with);
      assertFalse(with.toLowerCase().contains("darkramp"), with);
   }

   private static String xml(ChartVSAssembly chart) {
      StringWriter buf = new StringWriter();
      chart.writeXML(new PrintWriter(buf, true));
      return buf.toString();
   }

   private static boolean darkRamp(ChartVSAssembly chart) {
      return factory().createModel(chart).isDarkRamp();
   }

   private static ChartVSAssemblyInfo info(ChartVSAssembly chart) {
      return (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
   }

   private static ChartVSAssembly chart(int type, VizMark mark) {
      VSChartInfo cinfo = GraphTypes.isGeo(type) ? new VSMapInfo() : new DefaultVSChartInfo();
      cinfo.setChartType(type);
      ChartVSAssembly chart = new ChartVSAssembly(new Viewsheet(), "Chart1");
      chart.setVSChartInfo(cinfo);
      // a chart in a new sheet inherits the sheet's mark, so set it either way
      info(chart).setVizMark(mark);
      VizModernizeUtil.reseedAfterRestore(info(chart));
      return chart;
   }

   private static VSChartBindingFactory factory() {
      return new VSChartBindingFactory(
         mock(ChartRefModelFactoryService.class), mock(ChartAestheticService.class),
         mock(DataRefModelFactoryService.class), mock(VisualFrameModelFactoryService.class));
   }
}
