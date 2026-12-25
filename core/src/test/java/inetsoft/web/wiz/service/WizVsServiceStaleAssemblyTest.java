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
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.TableVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import inetsoft.web.wiz.model.CreateVisualizationModel;
import inetsoft.web.wiz.model.VisualizationConditionModel;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A caller's stale or ambiguous reference to a chart must surface as an
 * {@link IllegalArgumentException} (a 400 naming the problem), not as an internal fault, and the
 * no-name default of a date comparison must be the primary assembly rather than the oldest chart.
 */
@Tag("core")
class WizVsServiceStaleAssemblyTest {
   private final WizVsService service =
      new WizVsService(mock(ViewsheetService.class), mock(AssetRepository.class),
                       mock(SecurityEngine.class), null, null, null);

   private static ChartVSAssembly chart(boolean primary) {
      ChartVSAssembly c = mock(ChartVSAssembly.class);
      when(c.isPrimary()).thenReturn(primary);
      return c;
   }

   private static Viewsheet vsWith(inetsoft.uql.asset.Assembly... assemblies) {
      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getAssemblies()).thenReturn(assemblies);
      return vs;
   }

   @Test
   void defaultsToThePrimaryChartNotTheOldestOne() {
      ChartVSAssembly older = chart(false);
      ChartVSAssembly newest = chart(true);

      assertSame(newest, service.resolveChartAssembly(vsWith(older, newest), null));
   }

   @Test
   void aNonChartPrimaryIsReturnedSoTheCallerRejectsItInsteadOfPickingAnOlderChart() {
      ChartVSAssembly older = chart(false);
      TableVSAssembly table = mock(TableVSAssembly.class);
      when(table.isPrimary()).thenReturn(true);

      assertSame(table, service.resolveChartAssembly(vsWith(older, table), null));
   }

   @Test
   void fallsBackToTheSoleChartWhenNothingIsPrimary() {
      ChartVSAssembly only = chart(false);

      assertSame(only, service.resolveChartAssembly(vsWith(only), null));
   }

   @Test
   void severalChartsAndNoPrimaryIsAmbiguous() {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> service.resolveChartAssembly(vsWith(chart(false), chart(false)), null));

      assertTrue(e.getMessage().contains("assemblyName"), e.getMessage());
      assertTrue(!e.getMessage().contains("not found"), e.getMessage());
   }

   @Test
   void noChartAtAllIsReportedAsSuch() {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> service.resolveChartAssembly(vsWith(), null));

      assertEquals("No chart assembly found in viewsheet", e.getMessage());
   }

   @Test
   void modificationOnlyNamingAMissingAssemblyIsABadRequestNotAnInternalFault() throws Exception {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> createModificationOnly("gone"));

      assertTrue(e.getMessage().contains("not found in viewsheet"), e.getMessage());
   }

   @Test
   void modificationOnlyWithoutAPrimaryIsABadRequestNotAnInternalFault() throws Exception {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> createModificationOnly(null));

      assertTrue(e.getMessage().contains("No primary assembly found"), e.getMessage());
   }

   private void createModificationOnly(String assemblyName) throws Exception {
      ViewsheetService viewsheetService = mock(ViewsheetService.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      Principal user = mock(Principal.class);
      when(securityEngine.checkPermission(
         eq(user), eq(ResourceType.VIEWSHEET), eq("*"), eq(ResourceAction.ACCESS)))
         .thenReturn(true);

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getWizInfo()).thenReturn(new Viewsheet.WizInfo(true, null, null));
      when(vs.getViewsheetInfo()).thenReturn(mock(ViewsheetInfo.class));
      when(vs.getAssemblies()).thenReturn(new inetsoft.uql.asset.Assembly[0]);

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getID()).thenReturn("rt-1");
      when(viewsheetService.getViewsheet(anyString(), any())).thenReturn(rvs);

      WizVsService svc = new WizVsService(
         viewsheetService, mock(AssetRepository.class), securityEngine, null, null, null);
      CreateVisualizationModel model = new CreateVisualizationModel();
      model.setRuntimeId("rt-1");
      model.setConditionModel(new VisualizationConditionModel());
      model.setAssemblyName(assemblyName);
      svc.createViewsheet(model, user);
   }
}
