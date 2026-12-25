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
package inetsoft.web.wiz.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.web.wiz.model.ChartAestheticModelRequest;
import inetsoft.web.wiz.model.ChartFormatModel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83904: /chart/formatModel reads back what /viewsheet/format wrote. These tests write through
 * the same objects setChartFormat writes and assert the read sees the stored values, and nulls for
 * what was never set.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WizAutoBindingServiceFormatModelTest {
   private WizAutoBindingService service;
   private ViewsheetService viewsheetService;
   private RuntimeViewsheet rvs;
   private ChartVSAssembly chart;
   private DefaultVSChartInfo vsChartInfo;

   @BeforeEach
   void setUp() throws Exception {
      viewsheetService = mock(ViewsheetService.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), anyString(), any())).thenReturn(true);
      service = new WizAutoBindingService(
         viewsheetService, null, null, null, null, mock(WizVsService.class), securityEngine, null);

      Viewsheet vs = new Viewsheet();
      chart = new ChartVSAssembly(vs, "vs_1");
      vsChartInfo = new DefaultVSChartInfo();
      vsChartInfo.setChartType(GraphTypes.CHART_BAR);
      vsChartInfo.addXField(dimension("region"));
      vsChartInfo.addYField(measure("sales"));
      chart.setVSChartInfo(vsChartInfo);
      vs.addAssembly(chart);

      rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getID()).thenReturn("rt-1");
      when(viewsheetService.getViewsheet(anyString(), any())).thenReturn(rvs);
   }

   private static VSChartDimensionRef dimension(String column) {
      VSChartDimensionRef dim = new VSChartDimensionRef();
      dim.setGroupColumnValue(column);
      dim.setDataRef(new AttributeRef(column));
      return dim;
   }

   private static VSChartAggregateRef measure(String column) {
      VSChartAggregateRef aggregate = new VSChartAggregateRef();
      aggregate.setColumnValue(column);
      aggregate.setDataRef(new AttributeRef(column));
      aggregate.setFormula(AggregateFormula.SUM);
      return aggregate;
   }

   private static ChartAestheticModelRequest request() {
      ChartAestheticModelRequest request = new ChartAestheticModelRequest();
      request.setWizRuntimeId("rt-1");
      request.setAssemblyName("vs_1");
      return request;
   }

   private ChartFormatModel read() throws Exception {
      return service.getChartFormatModel(request(), null);
   }

   private ChartDescriptor descriptor() {
      return chart.getChartInfo().getChartDescriptor();
   }

   @Test
   void readsBackTheTitlesLegendAndScaleThatSetChartFormatWrites() throws Exception {
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setTitleValue("Sales by region");
      info.setTitleVisible(true);
      TitlesDescriptor titles = descriptor().getTitlesDescriptor();
      titles.getXTitleDescriptor().setTitleValue("Region");
      titles.getYTitleDescriptor().setTitleValue("Revenue");
      descriptor().getLegendsDescriptor().setLayout(LegendsDescriptor.BOTTOM);
      AxisDescriptor axis = vsChartInfo.getYFields()[0].getAxisDescriptor();
      axis.setMinimum(10);
      axis.setMaximum(500);
      axis.setIncrement(50);
      axis.setLogarithmicScale(true);

      ChartFormatModel model = read();

      assertEquals("rt-1", model.getRuntimeId());
      assertEquals("vs_1", model.getAssemblyName());
      assertEquals("Sales by region", model.getChartTitle());
      assertTrue(model.isChartTitleVisible());
      assertEquals("Region", model.getXAxisTitle());
      assertEquals("Revenue", model.getYAxisTitle());
      assertEquals("bottom", model.getLegendPosition());
      assertEquals(10.0, model.getYAxisMin());
      assertEquals(500.0, model.getYAxisMax());
      assertEquals(50.0, model.getYAxisIncrement());
      assertEquals(Boolean.TRUE, model.getYAxisLogarithmic());
   }

   @Test
   void reportsNothingStoredAsNullsRatherThanDefaults() throws Exception {
      ChartFormatModel model = read();

      assertNull(model.getXAxisTitle());
      assertNull(model.getYAxisTitle());
      assertNull(model.getYAxisMin());
      assertNull(model.getYAxisMax());
      assertNull(model.getYAxisIncrement());
      assertNull(model.getYAxisLogarithmic());

      for(ChartFormatModel.FieldFormat field : model.getFields()) {
         assertNull(field.getTitle(), field.getFullName());
         assertNull(field.getFormat(), field.getFullName());
      }

      JsonNode json = new ObjectMapper().valueToTree(model);
      assertFalse(json.has("xAxisTitle"), "unset values are omitted from the JSON");
      assertFalse(json.has("yAxisMin"));
   }

   @Test
   void mapsEveryLegendLayoutBackToItsPositionName() throws Exception {
      int[] layouts = { LegendsDescriptor.NO_LEGEND, LegendsDescriptor.TOP, LegendsDescriptor.RIGHT,
                        LegendsDescriptor.BOTTOM, LegendsDescriptor.LEFT, LegendsDescriptor.IN_PLACE };
      String[] names = { "none", "top", "right", "bottom", "left", "in_place" };

      for(int i = 0; i < layouts.length; i++) {
         descriptor().getLegendsDescriptor().setLayout(layouts[i]);
         assertEquals(names[i], read().getLegendPosition(), names[i]);
      }

      assertNull(WizAutoBindingService.legendPosition(99), "an unknown layout has no position name");
   }

   @Test
   void listsAMeasureWithItsCaptionAndFormatInFields() throws Exception {
      VSChartAggregateRef sales = (VSChartAggregateRef) vsChartInfo.getYFields()[0];
      sales.setCaption("Total sales");
      sales.getTextFormat().getUserDefinedFormat().getFormat()
         .setFormat(XConstants.DECIMAL_FORMAT);
      sales.getTextFormat().getUserDefinedFormat().getFormat().setFormatSpec("#,##0.00");

      ChartFormatModel model = read();

      ChartFormatModel.FieldFormat measure = model.getFields().stream()
         .filter(f -> "measure".equals(f.getRole())).findFirst().orElseThrow();
      assertEquals(sales.getFullName(), measure.getFullName());
      assertEquals("Total sales", measure.getTitle());
      assertEquals(XConstants.DECIMAL_FORMAT, measure.getFormat().getFormat());
      assertEquals("#,##0.00", measure.getFormat().getFormatSpec());

      ChartFormatModel.FieldFormat dimension = model.getFields().stream()
         .filter(f -> "dimension".equals(f.getRole())).findFirst().orElseThrow();
      assertEquals("region", dimension.getFullName());
      assertNull(dimension.getFormat());
   }

   @Test
   void readsBackDurationPaddingAndNamedDateStyles() throws Exception {
      VSChartAggregateRef sales = (VSChartAggregateRef) vsChartInfo.getYFields()[0];
      var fmt = sales.getTextFormat().getUserDefinedFormat().getFormat();
      fmt.setFormat(XConstants.DURATION_FORMAT_PAD_NON);

      ChartFormatModel.Format duration = read().getFields().stream()
         .filter(f -> "measure".equals(f.getRole())).findFirst().orElseThrow().getFormat();
      assertEquals(XConstants.DURATION_FORMAT, duration.getFormat());
      assertEquals(Boolean.FALSE, duration.getDurationPadZeros());

      fmt.setFormat(XConstants.DATE_FORMAT);
      fmt.setFormatSpec("SHORT");

      ChartFormatModel.Format date = read().getFields().stream()
         .filter(f -> "measure".equals(f.getRole())).findFirst().orElseThrow().getFormat();
      assertEquals("SHORT", date.getDateSpec());
   }

   @Test
   void echoesTheLiveRuntimeIdSoARestoredRuntimeIsNotLost() throws Exception {
      when(rvs.getID()).thenReturn("rt-restored");

      assertEquals("rt-restored", read().getRuntimeId());
   }

   @Test
   void failsLoudlyWhenTheRuntimeOrAssemblyIsMissing() {
      ChartAestheticModelRequest noAssembly = request();
      noAssembly.setAssemblyName("nope");
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> service.getChartFormatModel(noAssembly, null));
      assertTrue(e.getMessage().contains("Chart assembly not found"), e.getMessage());

      when(rvs.getViewsheet()).thenReturn(null);
      e = assertThrows(IllegalArgumentException.class, () -> service.getChartFormatModel(request(), null));
      assertTrue(e.getMessage().contains("Chart runtime not found"), e.getMessage());
   }
}
