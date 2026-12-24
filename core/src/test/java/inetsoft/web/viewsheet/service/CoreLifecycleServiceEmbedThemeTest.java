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
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.vs.controller.VSLayoutService;
import inetsoft.web.embed.EmbedAssemblyInfo;
import inetsoft.web.viewsheet.command.SetRuntimeIdCommand;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Feature #85352: the open stamps the host's theme on the runtime copy (D21, D11, D12, 7a, 7b,
 * 8a, D20 and C20 for the EmbedAssemblyInfo and event JSON).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class CoreLifecycleServiceEmbedThemeTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
   }

   private CoreLifecycleService createService() {
      return new CoreLifecycleService(
         mock(VSObjectModelFactoryService.class), mock(ViewsheetService.class),
         mock(VSLayoutService.class), mock(ParameterService.class),
         mock(VSCompositionService.class), mock(DataRefModelFactoryService.class),
         null, null, mock(LicenseManager.class), mock(SecurityEngine.class),
         mock(Cluster.class), mock(DataSourceRegistry.class));
   }

   /** Gauge, text and image marked light, plus a classic text: the kinds that EmbedAssemblyInfo skips. */
   private Viewsheet sheet(boolean marked) {
      // with the gate off a new assembly is classic: marks are set below, by hand
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new GaugeVSAssembly(vs, "Gauge1"));
      vs.addAssembly(new TextVSAssembly(vs, "Text1"));
      vs.addAssembly(new ImageVSAssembly(vs, "Image1"));
      vs.addAssembly(new TextVSAssembly(vs, "Classic1"));

      if(marked) {
         for(String name : new String[] { "Gauge1", "Text1", "Image1" }) {
            ((VSAssembly) vs.getAssembly(name)).getVSAssemblyInfo()
               .setVizMark(VizMark.MODERN_LIGHT);
         }
      }

      return vs;
   }

   private RuntimeViewsheet runtime(Viewsheet vs) {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      return rvs;
   }

   private OpenViewsheetEvent event(boolean embed, String theme) {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEmbed(embed);
      event.setEmbedTheme(theme);
      return event;
   }

   private static VizMark markOf(Viewsheet vs, String name) {
      return ((VSAssembly) vs.getAssembly(name)).getVSAssemblyInfo().getVizMark();
   }

   @Test
   void darkStampCoversGaugeTextAndImageButNotTheClassicOne() {
      Viewsheet vs = sheet(true);

      assertFalse(createService().applyEmbedTheme(runtime(vs), event(true, "dark")));

      assertEquals(VizMark.MODERN_DARK, markOf(vs, "Gauge1"));
      assertEquals(VizMark.MODERN_DARK, markOf(vs, "Text1"));
      assertEquals(VizMark.MODERN_DARK, markOf(vs, "Image1"));
      assertNull(markOf(vs, "Classic1"));
   }

   @Test
   void theValueIsComparedIgnoringCase() {
      Viewsheet vs = sheet(true);
      createService().applyEmbedTheme(runtime(vs), event(true, "Dark"));
      assertEquals(VizMark.MODERN_DARK, markOf(vs, "Gauge1"));
      createService().applyEmbedTheme(runtime(vs), event(true, "LIGHT"));
      assertEquals(VizMark.MODERN_LIGHT, markOf(vs, "Gauge1"));
   }

   @Test
   void noAttributeStampsNothing() {
      Viewsheet vs = sheet(true);
      assertFalse(createService().applyEmbedTheme(runtime(vs), event(true, null)));
      assertEquals(VizMark.MODERN_LIGHT, markOf(vs, "Gauge1"));
   }

   @Test
   void anUnsupportedValueIsIgnoredAndDoesNotReportClassic() {
      Viewsheet vs = sheet(true);
      assertFalse(createService().applyEmbedTheme(runtime(vs), event(true, "auto")));
      assertFalse(createService().applyEmbedTheme(runtime(vs), event(true, "blue")));
      assertEquals(VizMark.MODERN_LIGHT, markOf(vs, "Gauge1"));
   }

   @Test
   void aClassicDashboardIsUnchangedAndReportedBack() {
      Viewsheet vs = sheet(false);
      assertTrue(createService().applyEmbedTheme(runtime(vs), event(true, "dark")));
      assertNull(markOf(vs, "Gauge1"));
      assertNull(markOf(vs, "Classic1"));
   }

   @Test
   void aPartlyMarkedDashboardIsNotReportedAsClassic() {
      Viewsheet vs = sheet(true);
      assertFalse(createService().applyEmbedTheme(runtime(vs), event(true, "dark")));
   }

   @Test
   void aNonEmbedOpenIsNeverStamped() {
      Viewsheet vs = sheet(true);
      assertFalse(createService().applyEmbedTheme(runtime(vs), event(false, "dark")));
      assertEquals(VizMark.MODERN_LIGHT, markOf(vs, "Gauge1"));
   }

   @Test
   void aRuntimeWithoutASheetIsSkipped() {
      assertFalse(createService().applyEmbedTheme(runtime(null), event(true, "dark")));
   }

   @Test
   void theValidThemeIsRememberedOnTheRuntimeForARebuild() {
      RuntimeViewsheet rvs = runtime(sheet(true));
      createService().applyEmbedTheme(rvs, event(true, "Dark"));
      org.mockito.Mockito.verify(rvs).setEmbedTheme(VizMark.MODERN_DARK);
   }

   @Test
   void noThemeOrAnInvalidOneRemembersNothing() {
      RuntimeViewsheet rvs = runtime(sheet(true));
      createService().applyEmbedTheme(rvs, event(true, null));
      createService().applyEmbedTheme(rvs, event(true, "auto"));
      createService().applyEmbedTheme(rvs, event(false, "dark"));
      org.mockito.Mockito.verify(rvs, org.mockito.Mockito.never()).setEmbedTheme(org.mockito.ArgumentMatchers.any());
   }

   @Test
   void embedAssemblyInfoJsonRoundTripsAndAnOldJsonWithAThemeFieldStillReads() throws Exception {
      ObjectMapper mapper = new ObjectMapper();
      EmbedAssemblyInfo info = new EmbedAssemblyInfo();
      info.setAssemblyName("chart1");
      info.setHideChartTitle(true);

      String json = mapper.writeValueAsString(info);
      assertFalse(json.contains("theme"));
      EmbedAssemblyInfo copy = mapper.readValue(json, EmbedAssemblyInfo.class);
      assertEquals("chart1", copy.getAssemblyName());
      assertTrue(copy.isHideChartTitle());

      // state written by the previous build of this feature carried a theme field
      EmbedAssemblyInfo old = mapper.readValue(
         "{\"assemblyName\":\"chart1\",\"assemblySize\":null,\"hideChartTitle\":false,"
            + "\"theme\":\"modern-dark\"}", EmbedAssemblyInfo.class);
      assertEquals("chart1", old.getAssemblyName());
   }

   @Test
   void theOpenEventFieldIsDeclaredNotAnExtensionAttribute() throws Exception {
      OpenViewsheetEvent event = new ObjectMapper().readValue(
         "{\"entryId\":\"1^128^__NULL__^a\",\"embed\":true,\"embedTheme\":\"Dark\"}",
         OpenViewsheetEvent.class);

      assertEquals("Dark", event.getEmbedTheme());
      assertTrue(event.getExtensionAttributes().isEmpty());
      assertFalse(event.isViewer());
   }

   @Test
   void theOpenReplyCarriesTheClassicFlag() throws Exception {
      SetRuntimeIdCommand command = new SetRuntimeIdCommand("id");
      assertFalse(command.isThemeIgnoredClassic());
      command.setThemeIgnoredClassic(true);
      assertTrue(new ObjectMapper().writeValueAsString(command).contains("\"themeIgnoredClassic\":true"));
   }
}
