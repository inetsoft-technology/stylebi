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

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.AestheticRef;
import inetsoft.uql.viewsheet.graph.ChartRef;
import inetsoft.uql.viewsheet.graph.VSChartAggregateRef;
import inetsoft.uql.viewsheet.graph.VSChartDimensionRef;
import inetsoft.uql.viewsheet.graph.VSChartGeoRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.web.binding.handler.VSChartHandler;
import inetsoft.web.wiz.binding.BindableFieldsService;
import inetsoft.web.wiz.binding.model.BindableField;
import inetsoft.web.wiz.binding.model.BindableTable;
import inetsoft.web.wiz.model.GeoApplyRequest;
import inetsoft.web.wiz.model.GeoDetectRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.security.Principal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Covers the column check {@link WizGeoService#detect} makes before it touches the chart: a column
 * the chart's source does not have is refused (the chart is left alone), a column that only differs
 * by case resolves to its real spelling.
 */
@Tag("core")
class WizGeoServiceDetectColumnTest {
   private VSChartHandler chartHandler;
   private Principal principal;
   private WizGeoService service;
   private VSChartInfo cinfo;
   private ViewsheetService vsService;
   private SecurityEngine securityEngine;

   @BeforeEach
   void setUp() throws Exception {
      vsService = mock(ViewsheetService.class);
      chartHandler = mock(VSChartHandler.class);
      BindableFieldsService fieldsService = mock(BindableFieldsService.class);
      securityEngine = mock(SecurityEngine.class);
      principal = mock(Principal.class);
      when(securityEngine.checkPermission(
         eq(principal), eq(ResourceType.VIEWSHEET), eq("*"), eq(ResourceAction.ACCESS)))
         .thenReturn(true);

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      ChartVSAssembly chart = mock(ChartVSAssembly.class);
      ChartVSAssemblyInfo info = mock(ChartVSAssemblyInfo.class);
      cinfo = mock(VSChartInfo.class);
      bind("STATE");

      // the listing must be keyed by the live runtime id, not the (possibly stale) request id
      when(vsService.getViewsheet("stale", principal)).thenReturn(rvs);
      when(rvs.getID()).thenReturn("live");
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(mock(ViewsheetSandbox.class)));
      when(vs.getAssembly("Chart1")).thenReturn(chart);
      when(chart.getVSAssemblyInfo()).thenReturn(info);
      when(info.getVSChartInfo()).thenReturn(cinfo);

      when(fieldsService.list("live", "Chart1", principal)).thenReturn(List.of(
         new BindableTable("Orders", true, List.of(
            new BindableField("STATE", null, null),
            new BindableField("REGION", null, null)))));

      service = new WizGeoService(vsService, chartHandler, securityEngine, fieldsService);
   }

   private GeoDetectRequest request(String column) {
      GeoDetectRequest request = new GeoDetectRequest();
      request.setRuntimeId("stale");
      request.setAssemblyName("Chart1");
      request.setColumn(column);
      return request;
   }

   @Test
   void unknownColumnIsRefusedBeforeTheChartIsChanged() throws Exception {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> service.detect(request("NO_SUCH_COLUMN"), principal));

      assertTrue(e.getMessage().contains("NO_SUCH_COLUMN"), e.getMessage());
      verify(chartHandler, never()).changeGeographic(any(), anyString(), anyString(), anyBoolean());
      verify(chartHandler, never()).updateAllGeoColumns(any(), any(), any());
   }

   @Test
   void wrongCaseResolvesToTheRealColumnName() throws Exception {
      // Stop right after the check: the first mutation receives the canonical spelling.
      doThrow(new IllegalStateException("stop")).when(chartHandler)
         .changeGeographic(any(), anyString(), anyString(), anyBoolean());

      assertThrows(IllegalStateException.class, () -> service.detect(request("state"), principal));

      verify(chartHandler).changeGeographic(
         any(), eq("STATE"), eq(VSChartHandler.SET_GEOGRAPHIC), eq(true));
   }

   @Test
   void knownColumnIsPassedThroughUnchanged() throws Exception {
      doThrow(new IllegalStateException("stop")).when(chartHandler)
         .changeGeographic(any(), anyString(), anyString(), anyBoolean());

      assertThrows(IllegalStateException.class, () -> service.detect(request("STATE"), principal));

      verify(chartHandler).changeGeographic(
         any(), eq("STATE"), eq(VSChartHandler.SET_GEOGRAPHIC), eq(true));
   }

   private void bind(String... dimensions) {
      VSChartDimensionRef[] refs = new VSChartDimensionRef[dimensions.length];

      for(int i = 0; i < dimensions.length; i++) {
         refs[i] = mock(VSChartDimensionRef.class);
         when(refs[i].getName()).thenReturn(dimensions[i]);
         when(refs[i].getFullName()).thenReturn(dimensions[i]);
      }

      when(cinfo.getBindingRefs(false)).thenReturn(refs);
   }

   private GeoApplyRequest applyRequest(String column) {
      GeoApplyRequest request = new GeoApplyRequest();
      request.setRuntimeId("stale");
      request.setAssemblyName("Chart1");
      request.setColumn(column);
      return request;
   }

   private void sourceHas(String... columns) throws Exception {
      BindableFieldsService fieldsService = mock(BindableFieldsService.class);
      List<BindableField> fields = new java.util.ArrayList<>();

      for(String column : columns) {
         fields.add(new BindableField(column, null, null));
      }

      when(fieldsService.list("live", "Chart1", principal))
         .thenReturn(List.of(new BindableTable("Orders", true, fields)));
      service = new WizGeoService(vsService, chartHandler, securityEngine, fieldsService);
   }

   @Test
   void sourceColumnNotBoundOnTheChartIsRefusedBeforeTheChartIsChanged() throws Exception {
      // the chart binds STATE2 and a measure; STATE is only in the source
      bind("STATE2");
      sourceHas("STATE", "STATE2", "CUSTOMER_ID");

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> service.detect(request("STATE"), principal));

      assertTrue(e.getMessage().contains("'STATE'"), e.getMessage());
      assertTrue(e.getMessage().contains("Chart1"), e.getMessage());
      assertTrue(e.getMessage().contains("update_binding") &&
                 e.getMessage().contains("set_chart_shelf") &&
                 e.getMessage().contains("set_chart_geo_shelf"), e.getMessage());
      verify(chartHandler, never()).changeGeographic(any(), anyString(), anyString(), anyBoolean());
      verify(chartHandler, never()).updateAllGeoColumns(any(), any(), any());
   }

   @Test
   void measureColumnIsNotAGeoDimension() throws Exception {
      // CUSTOMER_ID is bound only as the measure Count(CUSTOMER_ID)
      bind("STATE2");
      sourceHas("STATE2", "CUSTOMER_ID");
      VSChartAggregateRef agg = mock(VSChartAggregateRef.class);
      when(agg.getName()).thenReturn("CUSTOMER_ID");
      when(agg.getFullName()).thenReturn("Count(CUSTOMER_ID)");
      VSChartDimensionRef dim = mock(VSChartDimensionRef.class);
      when(dim.getName()).thenReturn("STATE2");
      when(cinfo.getBindingRefs(false)).thenReturn(new ChartRef[] { dim, agg });

      assertThrows(IllegalArgumentException.class,
                   () -> service.detect(request("CUSTOMER_ID"), principal));
      verify(chartHandler, never()).changeGeographic(any(), anyString(), anyString(), anyBoolean());
   }

   @Test
   void unboundColumnIsRefusedOnApplyBeforeAnyRefresh() throws Exception {
      bind("STATE2");
      sourceHas("STATE", "STATE2");

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> service.apply(applyRequest("STATE"), principal));

      assertTrue(e.getMessage().contains("'STATE'"), e.getMessage());
      verify(chartHandler, never()).updateAllGeoColumns(any(), any(), any());
   }

   @Test
   void boundDimensionPassesTheGuard() {
      bind("STATE2");

      assertDoesNotThrow(
         () -> WizGeoService.requireBoundDimension(cinfo, "STATE2", "Chart1"));
      assertDoesNotThrow(
         () -> WizGeoService.requireBoundDimension(cinfo, "state2", "Chart1"));
   }

   @Test
   void mapGeoFieldPassesTheGuard() {
      // after detect converts the chart to a map the column is a geo field
      VSChartGeoRef geo = mock(VSChartGeoRef.class);
      when(geo.getName()).thenReturn("STATE2");
      when(cinfo.getBindingRefs(false)).thenReturn(new ChartRef[] { geo });

      assertDoesNotThrow(
         () -> WizGeoService.requireBoundDimension(cinfo, "STATE2", "Chart1"));
   }

   @Test
   void aestheticDimensionPassesTheGuard() {
      AestheticRef aref = mock(AestheticRef.class);
      VSChartDimensionRef dim = mock(VSChartDimensionRef.class);
      when(dim.getName()).thenReturn("REGION");
      when(aref.getDataRef()).thenReturn(dim);
      when(cinfo.getAestheticRefs(false)).thenReturn(new AestheticRef[] { aref });

      assertDoesNotThrow(
         () -> WizGeoService.requireBoundDimension(cinfo, "REGION", "Chart1"));
   }
}
