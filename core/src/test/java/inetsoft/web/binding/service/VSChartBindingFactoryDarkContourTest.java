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
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.TealColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.VizModernizeUtil;
import inetsoft.web.binding.model.ChartBindingModel;
import inetsoft.web.binding.model.graph.aesthetic.ColorFrameModel;
import inetsoft.web.binding.model.graph.aesthetic.TealColorModel;
import inetsoft.web.binding.model.graph.aesthetic.VisualFrameModel;
import inetsoft.web.binding.service.graph.ChartAestheticService;
import inetsoft.web.binding.service.graph.ChartRefModelFactoryService;
import inetsoft.web.binding.service.graph.aesthetic.VisualFrameModelFactoryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Issue #83363, Requirement 4 and AC25: the chart binding model's darkContour is true only for a
 * contour on a dark mark with no light surface of its own, read from the design descriptor.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSChartBindingFactoryDarkContourTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
      SreeEnv.setProperty("webmap.service", null);
      SreeEnv.setProperty("mapbox.user", null);
      SreeEnv.setProperty("mapbox.token", null);
      SreeEnv.setProperty("mapbox.style", null);
   }

   // the default card tint follows the mark
   @Test
   void aDarkContourOnTheDefaultTintIsADarkContour() {
      ChartVSAssembly chart = chart(scatter(), VizMark.MODERN_DARK);
      assertTrue(info(chart).getFormat().isDefaultCardTint(), "premise: the default tint");
      assertTrue(factory().createModel(chart).isDarkContour());
   }

   @Test
   void aLightOrClassicContourIsNot() {
      assertFalse(factory().createModel(chart(scatter(), VizMark.MODERN_LIGHT)).isDarkContour());
      assertFalse(factory().createModel(chart(scatter(), null)).isDarkContour());
   }

   @Test
   void aDarkNonContourIsNot() {
      VSChartInfo point = new VSChartInfo();
      point.setChartType(GraphTypes.CHART_POINT);
      assertFalse(factory().createModel(chart(point, VizMark.MODERN_DARK)).isDarkContour());
   }

   // AC10c: a USER light card background is a light guard surface
   @Test
   void aUserLightCardIsNot() {
      ChartVSAssembly chart = chart(scatter(), VizMark.MODERN_DARK);
      info(chart).getFormat().getUserDefinedFormat().setBackground(Color.WHITE);
      assertFalse(factory().createModel(chart).isDarkContour());
   }

   // AC7j: the editor reads the design descriptor, not a runtime script's
   @Test
   void theEditorReadsTheDesignDescriptor() {
      ChartVSAssembly chart = chart(scatter(), VizMark.MODERN_DARK);
      ChartDescriptor rt = (ChartDescriptor) info(chart).getChartDescriptor().clone();
      rt.getPlotDescriptor().setBackground(Color.WHITE);
      info(chart).setRTChartDescriptor(rt);
      assertTrue(factory().createModel(chart).isDarkContour());

      info(chart).getChartDescriptor().getPlotDescriptor().setBackground(Color.WHITE);
      assertFalse(factory().createModel(chart).isDarkContour());
   }

   // a web map with a null size follows the mark; without a service the land decides
   @Test
   void aWebMapWithANullSizeFollowsTheMark() {
      VSMapInfo map = new VSMapInfo();
      map.setChartType(GraphTypes.CHART_MAP_CONTOUR);
      map.setFacet(false);
      ChartVSAssembly chart = chart(map, VizMark.MODERN_DARK);
      PlotDescriptor plot = info(chart).getChartDescriptor().getPlotDescriptor();
      plot.setWebMap(true);
      plot.setEmptyColor(new Color(0xD6D2C8), CompositeValue.Type.USER);
      assertFalse(factory().createModel(chart).isDarkContour(), "no service: the light land");

      SreeEnv.setProperty("webmap.service", "mapbox");
      SreeEnv.setProperty("mapbox.user", "user");
      SreeEnv.setProperty("mapbox.token", "token");
      SreeEnv.setProperty("mapbox.style", "style");
      assertTrue(factory().createModel(chart).isDarkContour(), "configured web map");
   }

   // a Jackson round trip of the new fields
   @Test
   void theNewFieldsRoundTripThroughJackson() throws Exception {
      ObjectMapper mapper = new ObjectMapper();
      ChartBindingModel model = new ChartBindingModel();
      model.setDarkContour(true);
      String json = mapper.writeValueAsString(model);
      assertTrue(json.contains("\"darkContour\":true"), json);
      assertTrue(mapper.readValue(json, ChartBindingModel.class).isDarkContour());

      TealColorModel teal = new TealColorModel(new TealColorFrameWrapper());
      teal.setDarkDirection(true);
      String frame = mapper.writeValueAsString(teal);
      assertTrue(frame.contains("\"darkDirection\":true"), frame);
      VisualFrameModel parsed = mapper.readValue(frame, VisualFrameModel.class);
      assertInstanceOf(TealColorModel.class, parsed);
      assertTrue(((ColorFrameModel) parsed).isDarkDirection());
   }

   private static ChartVSAssemblyInfo info(ChartVSAssembly chart) {
      return (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
   }

   private static VSChartInfo scatter() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_SCATTER_CONTOUR);
      info.setColorFrameWrapper(new TealColorFrameWrapper());
      return info;
   }

   private static ChartVSAssembly chart(VSChartInfo cinfo, VizMark mark) {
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
