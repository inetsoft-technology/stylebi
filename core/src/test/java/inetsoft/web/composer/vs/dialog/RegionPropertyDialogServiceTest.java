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
package inetsoft.web.composer.vs.dialog;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.region.*;
import inetsoft.test.*;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.web.adhoc.model.chart.ChartFormatConstants;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.graph.handler.ChartRegionHandler;
import inetsoft.web.graph.model.dialog.TitleFormatDialogModel;
import inetsoft.web.viewsheet.controller.chart.VSChartAreasService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RegionPropertyDialogServiceTest {
   private static final String RID = "CD1 Bar-1";
   private static final String CHART = "Chart1";

   private RegionPropertyDialogService service;
   private ChartVSAssemblyInfo info;
   private TitleDescriptor xTitle;
   private ChartArea chartArea;

   @BeforeEach
   void setUp() throws Exception {
      ViewsheetService engine = mock(ViewsheetService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      ChartVSAssembly chart = mock(ChartVSAssembly.class);
      info = new ChartVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      xTitle = info.getChartDescriptor().getTitlesDescriptor().getXTitleDescriptor();

      when(engine.getViewsheet(eq(RID), any())).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly(CHART)).thenReturn(chart);
      when(chart.getVSAssemblyInfo()).thenReturn(info);

      service = spy(new RegionPropertyDialogService(
         null, engine, null, null, new ChartRegionHandler()));
      chartArea = mock(ChartArea.class);
      doAnswer(inv -> chartArea).when(service).getChartArea(rvs, chart, null);
   }

   @Test
   void aDrawnTitleShowsItsDrawnLabel() throws Exception {
      TitleArea area = mock(TitleArea.class);
      ChartAreaInfo areaInfo = new ChartAreaInfo();
      areaInfo.setProperty("titlename", "Region");
      when(area.getChartAreaInfo()).thenReturn(areaInfo);
      when(chartArea.getXTitleArea()).thenReturn(area);

      TitleFormatDialogModel model = open();

      assertEquals("Region", model.getTitleFormatPaneModel().getCurrentTitle());
      assertEquals("Region", model.getTitleFormatPaneModel().getTitle());
   }

   @Test
   void aTitleItsSeedHidOpensWithNoText() throws Exception {
      seedHidden();

      TitleFormatDialogModel model = open();

      assertEquals("", model.getTitleFormatPaneModel().getCurrentTitle());
      assertEquals("", model.getTitleFormatPaneModel().getTitle());
   }

   @Test
   void aHiddenTypedTitleShowsItsText() throws Exception {
      xTitle.setAuthorTitleValue("Revenue");
      xTitle.setVisible(false);

      TitleFormatDialogModel model = open();

      assertEquals("Revenue", model.getTitleFormatPaneModel().getCurrentTitle());
      assertEquals("Revenue", model.getTitleFormatPaneModel().getTitle());
   }

   @Test
   void aChartWithNoAreasOpensWithNoText() throws Exception {
      chartArea = null;

      TitleFormatDialogModel model = open();

      assertEquals("", model.getTitleFormatPaneModel().getCurrentTitle());
   }

   @Test
   void submittingAnUntouchedHiddenTitleKeepsItHidden() throws Exception {
      seedHidden();
      TitleFormatDialogModel model = open();

      model.updateTitleProperties(xTitle, VizContext.of(info));

      assertFalse(xTitle.isVisible());
      assertFalse(xTitle.isUserTitle());
      assertTrue(xTitle.getTitleValue() == null || xTitle.getTitleValue().isEmpty());
   }

   @Test
   void typingOnATitleItsSeedHidShowsIt() throws Exception {
      seedHidden();
      TitleFormatDialogModel model = open();

      model.getTitleFormatPaneModel().setTitle("Revenue");
      model.updateTitleProperties(xTitle, VizContext.of(info));

      assertTrue(xTitle.isVisible());
      assertTrue(xTitle.isUserTitle());
      assertEquals("Revenue", xTitle.getTitleValue());
   }

   // Bug #83488: the service passes whether the chart type is a lane chart, so the dialog of a
   // y or y2 title of a modern rectangular chart hides the rotation group and the others keep it
   @Test
   void aYTitleOfARectangularChartHidesTheRotation() throws Exception {
      setChartType(GraphTypes.CHART_BAR);

      assertTrue(open(ChartFormatConstants.Y_TITLE).getTitleFormatPaneModel().isRotationHidden());
      assertTrue(open(ChartFormatConstants.Y2_TITLE).getTitleFormatPaneModel().isRotationHidden());
      assertFalse(open(ChartFormatConstants.X_TITLE).getTitleFormatPaneModel().isRotationHidden());
      assertFalse(open(ChartFormatConstants.X2_TITLE).getTitleFormatPaneModel().isRotationHidden());
   }

   // Bug #83738: the marimekko is drawn as a lane chart too
   @Test
   void aYTitleOfAMarimekkoHidesTheRotation() throws Exception {
      setChartType(GraphTypes.CHART_MEKKO);

      assertTrue(open(ChartFormatConstants.Y_TITLE).getTitleFormatPaneModel().isRotationHidden());
   }

   @Test
   void aYTitleOfAChartNotDrawnAsALaneKeepsTheRotation() throws Exception {
      for(int type : new int[] { GraphTypes.CHART_3D_BAR, GraphTypes.CHART_PIE,
                                 GraphTypes.CHART_RADAR, GraphTypes.CHART_MAP })
      {
         setChartType(type);
         assertFalse(open(ChartFormatConstants.Y_TITLE).getTitleFormatPaneModel().isRotationHidden(),
                     "type " + type);
      }
   }

   private void setChartType(int type) {
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(type);
      cinfo.setRTChartType(type);
      info.setVSChartInfo(cinfo);
   }

   private TitleFormatDialogModel open(String axis) throws Exception {
      return service.getTitleFormatDialogModel(RID, CHART, axis, null, null);
   }

   // per-type modern seed: hidden at the DEFAULT tier, nothing drawn
   private void seedHidden() {
      xTitle.setVisible(false, CompositeValue.Type.DEFAULT);
      when(chartArea.getXTitleArea()).thenReturn(null);
   }

   private TitleFormatDialogModel open() throws Exception {
      return service.getTitleFormatDialogModel(RID, CHART, ChartFormatConstants.X_TITLE, null, null);
   }

   // Redmine #76732 VCC-001: ChartArea builds no TitleArea for a hidden title, and this method
   // used to dereference that null. The epic opens the dialog for a hidden title (a typed or
   // seed-hidden title can still be edited), so the guard here is that no NPE escapes and the
   // dialog opens with no drawn text, rather than main's refusal.
   @Test
   void opensAHiddenTitleInsteadOfNpeing() throws Exception {
      Harness h = harness();
      doReturn(mock(ChartArea.class)).when(h.service)
         .getChartArea(h.rvs, h.chartAssembly, "");
      when(h.regionHandler.getTitleArea(any(), eq("y"))).thenReturn(null);
      when(h.titleDescriptor.getTextFormat()).thenReturn(mock(CompositeTextFormat.class));

      TitleFormatDialogModel model =
         h.service.getTitleFormatDialogModel("rt1", "Chart1", "y", "", principal());

      assertEquals("", model.getOldTitle());
   }

   /** The working path must be unaffected: a visible title still returns its format model. */
   @Test
   void stillGetsATitleFormatModelWhenVisible() throws Exception {
      Harness h = harness();
      ChartArea chartArea = mock(ChartArea.class);
      TitleArea titleArea = mock(TitleArea.class);
      ChartAreaInfo areaInfo = mock(ChartAreaInfo.class);
      when(areaInfo.getProperty("titlename")).thenReturn("Revenue");
      when(titleArea.getChartAreaInfo()).thenReturn(areaInfo);
      when(h.titleDescriptor.getTextFormat()).thenReturn(mock(CompositeTextFormat.class));

      doReturn(chartArea).when(h.service).getChartArea(h.rvs, h.chartAssembly, "");
      when(h.regionHandler.getTitleArea(chartArea, "y")).thenReturn(titleArea);

      TitleFormatDialogModel model =
         h.service.getTitleFormatDialogModel("rt1", "Chart1", "y", "", principal());

      assertEquals("Revenue", model.getOldTitle());
   }

   private record Harness(RegionPropertyDialogService service, RuntimeViewsheet rvs,
                          ChartVSAssembly chartAssembly, ChartRegionHandler regionHandler,
                          TitleDescriptor titleDescriptor) {}

   private static Harness harness() throws Exception {
      ViewsheetService viewsheetService = mock(ViewsheetService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      ChartVSAssembly chartAssembly = mock(ChartVSAssembly.class);
      ChartVSAssemblyInfo assemblyInfo = mock(ChartVSAssemblyInfo.class);
      ChartDescriptor descriptor = mock(ChartDescriptor.class);
      TitleDescriptor titleDescriptor = mock(TitleDescriptor.class);
      ChartRegionHandler regionHandler = mock(ChartRegionHandler.class);

      when(viewsheetService.getViewsheet(anyString(), any())).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly("Chart1")).thenReturn(chartAssembly);
      when(chartAssembly.getVSAssemblyInfo()).thenReturn(assemblyInfo);
      when(assemblyInfo.getChartDescriptor()).thenReturn(descriptor);
      when(regionHandler.getTitleDescriptor(descriptor, "y")).thenReturn(titleDescriptor);

      RegionPropertyDialogService service = spy(new RegionPropertyDialogService(
         mock(VSObjectPropertyService.class), viewsheetService, mock(VSBindingService.class),
         mock(VSChartAreasService.class), regionHandler));

      return new Harness(service, rvs, chartAssembly, regionHandler, titleDescriptor);
   }

   private static Principal principal() {
      return () -> "admin";
   }
}
