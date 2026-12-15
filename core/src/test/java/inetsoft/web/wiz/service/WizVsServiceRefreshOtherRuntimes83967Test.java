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
import inetsoft.report.composition.RuntimeSheet;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.security.IdentityID;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.web.wiz.model.ApplyWarning;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83967: applying an aggregate condition pushes the aggregation into the chart's base
 * worksheet and rewrites it in place. The caller's other open runtimes on that worksheet keep
 * their old copy, so they must be refreshed; the runtime being edited is left to the caller.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WizVsServiceRefreshOtherRuntimes83967Test {
   private static final Principal USER =
      new XPrincipal(new IdentityID("admin", "host-org"));
   private static final Principal OTHER_USER =
      new XPrincipal(new IdentityID("someoneElse", "host-org"));

   private final AssetEntry wsEntry = mock(AssetEntry.class);
   private final ViewsheetService viewsheetService = mock(ViewsheetService.class);
   private final WizVsService service = new WizVsService(
      viewsheetService, mock(AssetRepository.class), mock(SecurityEngine.class), null, null, null);

   private RuntimeViewsheet runtime(String id, Principal owner, AssetEntry base) {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(base);
      when(vs.getAssemblies(true)).thenReturn(new inetsoft.uql.asset.Assembly[0]);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getID()).thenReturn(id);
      when(rvs.getUser()).thenReturn(owner);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.empty());
      return rvs;
   }

   @Test
   void refreshesOtherRuntimeOfSameUserButNotTheCurrentOrOthersOrOtherWorksheets() {
      RuntimeViewsheet current = runtime("cur", USER, wsEntry);
      RuntimeViewsheet sibling = runtime("sib", USER, wsEntry);
      RuntimeViewsheet otherUser = runtime("usr", OTHER_USER, wsEntry);
      RuntimeViewsheet otherWs = runtime("ws2", USER, mock(AssetEntry.class));
      when(viewsheetService.getRuntimeSheets(null)).thenReturn(
         new RuntimeSheet[] { current, sibling, otherUser, otherWs });

      List<ApplyWarning> warnings = new ArrayList<>();
      service.refreshOtherRuntimes(wsEntry, USER, current, warnings);

      verify(sibling).resetRuntime();
      verify(current, never()).resetRuntime();
      verify(otherUser, never()).resetRuntime();
      verify(otherWs, never()).resetRuntime();
      assertTrue(warnings.isEmpty());
   }

   @Test
   void reportsAWarningWhenARuntimeCannotBeRefreshed() {
      RuntimeViewsheet current = runtime("cur", USER, wsEntry);
      RuntimeViewsheet sibling = runtime("sib", USER, wsEntry);
      doThrow(new IllegalStateException("boom")).when(sibling).resetRuntime();
      when(viewsheetService.getRuntimeSheets(null)).thenReturn(
         new RuntimeSheet[] { current, sibling });

      List<ApplyWarning> warnings = new ArrayList<>();
      service.refreshOtherRuntimes(wsEntry, USER, current, warnings);

      assertEquals(1, warnings.size());
      assertEquals("worksheetRefresh", warnings.get(0).getOption());
      assertTrue(warnings.get(0).getReason().contains("sib"));
   }
}
