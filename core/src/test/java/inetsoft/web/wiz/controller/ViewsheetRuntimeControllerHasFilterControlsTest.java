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
package inetsoft.web.wiz.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.*;
import inetsoft.web.wiz.model.OpenViewsheetResult;
import inetsoft.web.wiz.service.WizVisualizationService;
import inetsoft.web.wiz.service.WizVsService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83937: a saved visualization carries the filter controls add_visualization_filters attached,
 * but the Wiz portal embeds only the chart assembly so they never show. Opening the viewsheet must
 * report whether it holds any such control so the portal can switch to the whole-viewsheet viewer.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ViewsheetRuntimeControllerHasFilterControlsTest {

   private static OpenViewsheetResult open(Viewsheet vs) throws Exception {
      Principal principal = mock(Principal.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);

      ViewsheetService vsService = mock(ViewsheetService.class);
      when(vsService.openViewsheet(any(AssetEntry.class), eq(principal), eq(true)))
         .thenReturn("rt1");
      when(vsService.getViewsheet("rt1", principal)).thenReturn(rvs);

      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(
         eq(principal), eq(ResourceType.VIEWSHEET), eq("*"), eq(ResourceAction.ACCESS)))
         .thenReturn(true);

      ViewsheetRuntimeController controller = new ViewsheetRuntimeController(
         vsService, mock(WizVsService.class), securityEngine);
      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
         WizVisualizationService.VISUALIZATION_ROOT_FOLDER_PATH + "/abc", null);
      return controller.openViewsheet(entry.toIdentifier(), null, principal);
   }

   @Test
   void chartWithSelectionListReportsFilterControls() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new ChartVSAssembly(vs, "Chart1"));
      vs.addAssembly(new SelectionListVSAssembly(vs, "Filter1"));

      assertEquals(Boolean.TRUE, open(vs).getHasFilterControls());
   }

   @Test
   void chartOnlyReportsNoFilterControls() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new ChartVSAssembly(vs, "Chart1"));

      assertEquals(Boolean.FALSE, open(vs).getHasFilterControls());
   }

   @Test
   void helperRecognizesEveryControlTypeAddFiltersCreates() {
      Viewsheet list = new Viewsheet();
      list.addAssembly(new SelectionListVSAssembly(list, "A"));
      Viewsheet slider = new Viewsheet();
      slider.addAssembly(new TimeSliderVSAssembly(slider, "B"));
      Viewsheet calendar = new Viewsheet();
      calendar.addAssembly(new CalendarVSAssembly(calendar, "C"));
      Viewsheet tree = new Viewsheet();
      tree.addAssembly(new SelectionTreeVSAssembly(tree, "D"));

      assertTrue(WizVsService.hasFilterControls(list));
      assertTrue(WizVsService.hasFilterControls(slider));
      assertTrue(WizVsService.hasFilterControls(calendar));
      assertTrue(WizVsService.hasFilterControls(tree));
      assertFalse(WizVsService.hasFilterControls(new Viewsheet()));
      assertFalse(WizVsService.hasFilterControls(null));
   }
}
