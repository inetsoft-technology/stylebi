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
package inetsoft.web.viewsheet.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.internal.license.LicenseManager;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.internal.AssemblyInfo;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.internal.CalcTableVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.CrosstabVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.vs.controller.VSLayoutService;
import inetsoft.web.embed.EmbedAssemblyInfo;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #84288 / #84538: the chat chart, table and crosstab card shows the chart's auto-generated in-chart title next to its own
 * card header. The embed opens the saved sheet in the browser's own runtime, so the title is
 * hidden on that runtime copy only, through the design value (the runtime value is reset by
 * resetRuntimeValues()), and is requested by a dedicated open-event field, not by a parameter
 * (a parameter would turn the open into a viewer-mode open).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class CoreLifecycleServiceEmbedHideChartTitleTest {
   private CoreLifecycleService createService() {
      return new CoreLifecycleService(
         mock(VSObjectModelFactoryService.class), mock(ViewsheetService.class),
         mock(VSLayoutService.class), mock(ParameterService.class),
         mock(VSCompositionService.class), mock(DataRefModelFactoryService.class),
         null, null, mock(LicenseManager.class), mock(SecurityEngine.class),
         mock(Cluster.class), mock(DataSourceRegistry.class));
   }

   private void apply(RuntimeViewsheet rvs, VSAssembly assembly) throws Exception {
      Method method = CoreLifecycleService.class
         .getDeclaredMethod("applyEmbedChartSize", RuntimeViewsheet.class, VSAssembly.class);
      method.setAccessible(true);
      method.invoke(createService(), rvs, assembly);
   }

   private EmbedAssemblyInfo embedInfo(String name, Dimension size, boolean hide) {
      EmbedAssemblyInfo info = new EmbedAssemblyInfo();
      info.setAssemblyName(name);
      info.setAssemblySize(size);
      info.setHideChartTitle(hide);
      return info;
   }

   private VSAssembly assembly(String name, AssemblyInfo info) {
      VSAssembly assembly = mock(VSAssembly.class);
      when(assembly.getAbsoluteName()).thenReturn(name);
      when(assembly.getInfo()).thenReturn(info);
      return assembly;
   }

   @Test
   void hidesTheChartTitleAndKeepsItHiddenAcrossRuntimeReset() throws Exception {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEmbedAssemblyInfo("chart1"))
         .thenReturn(embedInfo("chart1", new Dimension(540, 300), true));
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      assertTrue(info.isTitleVisible(), "a fresh chart shows its title");

      apply(rvs, assembly("chart1", info));

      assertFalse(info.isTitleVisible());
      assertFalse(info.getTitleVisibleValue(), "the design value is set, not the runtime value");
      info.resetRuntimeValues();
      assertFalse(info.isTitleVisible(),
         "a runtime reset must not bring the title back, as it would for a runtime-value write");
      assertEquals(new Dimension(540, 300), info.getPixelSize(), "sizing still applies");
   }

   @Test
   void hidesTheTitleWhenTheContainerSizeIsNotKnownYet() throws Exception {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEmbedAssemblyInfo("chart1")).thenReturn(embedInfo("chart1", null, true));
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();

      apply(rvs, assembly("chart1", info));

      assertFalse(info.isTitleVisible());
   }

   @Test
   void keepsTheTitleWhenNoHideWasRequested() throws Exception {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEmbedAssemblyInfo("chart1"))
         .thenReturn(embedInfo("chart1", new Dimension(540, 300), false));
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();

      apply(rvs, assembly("chart1", info));

      assertTrue(info.isTitleVisible());
   }

   @Test
   void doesNotHideAnAssemblyOutsideTheEmbedTarget() throws Exception {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEmbedAssemblyInfo("chart1"))
         .thenReturn(embedInfo("chart1", new Dimension(540, 300), true));
      ChartVSAssemblyInfo other = new ChartVSAssemblyInfo();

      apply(rvs, assembly("chart2", other));

      assertTrue(other.isTitleVisible(), "the sibling chart on the same runtime keeps its title");
   }

   @Test
   void hidesTheCrosstabTitleAndKeepsItHiddenAcrossRuntimeReset() throws Exception {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEmbedAssemblyInfo("xtab1"))
         .thenReturn(embedInfo("xtab1", new Dimension(540, 300), true));
      CrosstabVSAssemblyInfo info = new CrosstabVSAssemblyInfo();
      assertTrue(info.isTitleVisible(), "a fresh crosstab shows its title");

      apply(rvs, assembly("xtab1", info));

      assertFalse(info.isTitleVisible());
      assertFalse(info.getTitleVisibleValue(), "the design value is set, not the runtime value");
      info.resetRuntimeValues();
      assertFalse(info.isTitleVisible());
      assertEquals(new Dimension(540, 300), info.getPixelSize(), "sizing still applies");
   }

   @Test
   void hidesTheTableAndCalcTableTitle() throws Exception {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEmbedAssemblyInfo("table1"))
         .thenReturn(embedInfo("table1", null, true));
      when(rvs.getEmbedAssemblyInfo("calc1"))
         .thenReturn(embedInfo("calc1", null, true));
      TableVSAssemblyInfo table = new TableVSAssemblyInfo();
      CalcTableVSAssemblyInfo calc = new CalcTableVSAssemblyInfo();

      apply(rvs, assembly("table1", table));
      apply(rvs, assembly("calc1", calc));

      assertFalse(table.isTitleVisible());
      assertFalse(calc.isTitleVisible());
   }

   @Test
   void keepsATableTitleWhenNoHideWasRequested() throws Exception {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEmbedAssemblyInfo("xtab1"))
         .thenReturn(embedInfo("xtab1", new Dimension(540, 300), false));
      CrosstabVSAssemblyInfo info = new CrosstabVSAssemblyInfo();

      apply(rvs, assembly("xtab1", info));

      assertTrue(info.isTitleVisible());
   }

   @Test
   void doesNotHideASiblingTableOutsideTheEmbedTarget() throws Exception {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEmbedAssemblyInfo("xtab1"))
         .thenReturn(embedInfo("xtab1", new Dimension(540, 300), true));
      CrosstabVSAssemblyInfo other = new CrosstabVSAssemblyInfo();

      apply(rvs, assembly("xtab2", other));

      assertTrue(other.isTitleVisible());
   }

   @Test
   void embedAssemblyInfoCarriesTheFlagThroughClusterStateJson() throws Exception {
      ObjectMapper mapper = new ObjectMapper();
      EmbedAssemblyInfo copy = mapper.readValue(
         mapper.writeValueAsString(embedInfo("chart1", new Dimension(10, 20), true)),
         EmbedAssemblyInfo.class);
      assertTrue(copy.isHideChartTitle());
      assertEquals(new Dimension(10, 20), copy.getAssemblySize());

      EmbedAssemblyInfo old = mapper.readValue(
         "{\"assemblyName\":\"chart1\",\"assemblySize\":null}", EmbedAssemblyInfo.class);
      assertFalse(old.isHideChartTitle(), "state saved before the flag existed means show");
   }

   @Test
   void theOpenEventFieldIsNotAParameterSoTheOpenStaysOutOfViewerMode() throws Exception {
      OpenViewsheetEvent event = new ObjectMapper().readValue(
         "{\"entryId\":\"1^128^__NULL__^a\",\"embed\":true,\"embedAssemblyName\":\"chart1\"," +
         "\"embedHideChartTitle\":true}", OpenViewsheetEvent.class);

      assertTrue(event.isEmbedHideChartTitle());
      assertTrue(event.getExtensionAttributes().isEmpty(),
         "a declared field, not an unknown attribute that falls to the extension map");
      // VSLifecycleService treats any non-empty parameter map as a viewer-mode open
      assertTrue(event.getParameters() == null || event.getParameters().isEmpty());
      assertFalse(event.isViewer());
   }
}
