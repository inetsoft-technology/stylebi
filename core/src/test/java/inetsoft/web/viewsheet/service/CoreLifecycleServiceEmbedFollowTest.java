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
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85409 (criterion 5): the host's theme attribute wins over every setting of the dashboard
 * (Follow portal, Always light, Always dark), and with no valid attribute nothing is stamped: a
 * Follow dashboard embeds in the canonical light state, a fixed one keeps its own. The open also
 * marks the runtime as an embed, so a restore or a given-back open never re-stamps it for its viewer.
 * Expected values: the issue's decisions (host attribute always wins; no valid attribute: canonical
 * light for Follow).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class CoreLifecycleServiceEmbedFollowTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
   }

   // setting, mark the stored sheet carries, host attribute, mark after the open
   @ParameterizedTest
   @CsvSource(value = {
      "follow,light,dark,dark", "follow,light,LIGHT,light", "follow,light,'  Dark ',dark",
      "light,light,dark,dark", "dark,dark,light,light",
      "follow,light,,light", "follow,light,blue,light", "follow,light,'',light",
      "light,light,,light", "dark,dark,,dark", "dark,dark,blue,dark"
   })
   void theHostAttributeWinsAndNoValidAttributeStampsNothing(String setting, String stored,
                                                              String host, String expected)
   {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextVSAssembly(vs, "Text1"));
      VizMark mark = "dark".equals(stored) ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT;
      ((VSAssembly) vs.getAssembly("Text1")).getVSAssemblyInfo().setVizMark(mark);
      vs.getViewsheetInfo().setVizTheme("follow".equals(setting) ? "follow" : null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEmbed(true);
      event.setEmbedTheme(host);

      assertFalse(service().applyEmbedTheme(rvs, event));

      VizMark want = "dark".equals(expected) ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT;
      assertEquals(want, ((VSAssembly) vs.getAssembly("Text1")).getVSAssemblyInfo().getVizMark());
      verify(rvs).setEmbed(true);
   }

   @ParameterizedTest
   @CsvSource({ "true", "false" })
   void anOpenThatIsNotAnEmbedIsNotMarkedAsOne(boolean embed) {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(new Viewsheet());
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEmbed(embed);

      service().applyEmbedTheme(rvs, event);

      verify(rvs, times(embed ? 1 : 0)).setEmbed(true);
   }

   private CoreLifecycleService service() {
      return new CoreLifecycleService(
         mock(VSObjectModelFactoryService.class), mock(ViewsheetService.class),
         mock(VSLayoutService.class), mock(ParameterService.class),
         mock(VSCompositionService.class), mock(DataRefModelFactoryService.class),
         null, null, mock(LicenseManager.class), mock(SecurityEngine.class),
         mock(Cluster.class), mock(DataSourceRegistry.class));
   }
}
