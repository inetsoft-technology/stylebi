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
package inetsoft.web.portal.data;

import inetsoft.sree.security.*;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.sync.RenameTransformHandler;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import inetsoft.web.RecycleBin;
import java.lang.SecurityException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Bug #85963: what the Composer's Info tab shows of a dashboard. */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DataSetServiceDashboardDescriptionTest {
   private AssetRepository assetRepository;
   private DataSetService service;
   private Principal principal;
   private AssetEntry dashboard;
   private AssetEntry base;

   @BeforeEach
   void setUp() throws Exception {
      assetRepository = mock(AssetRepository.class);
      service = new DataSetService(mock(SecurityProvider.class), mock(SecurityEngine.class),
                                   assetRepository, mock(DataSetSearchService.class),
                                   mock(RecycleBin.class), mock(DependencyHandler.class),
                                   mock(RenameTransformHandler.class));
      principal = new SRPrincipal(new IdentityID("admin", "host-org"), new IdentityID[0],
                                  new String[0], "host-org", 1L);
      dashboard = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                 "Examples/Census", null);
      // a worksheet's way of storing a description, which a dashboard does not use
      dashboard.setProperty("description", "stale");
      base = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
                            "Examples/Census Data", null);

      Viewsheet viewsheet = mock(Viewsheet.class);
      ViewsheetInfo info = mock(ViewsheetInfo.class);
      when(info.getDescription()).thenReturn("Population by state");
      when(viewsheet.getViewsheetInfo()).thenReturn(info);
      when(viewsheet.getBaseEntry()).thenReturn(base);
      when(assetRepository.getAssetEntry(any())).thenReturn(dashboard);
      when(assetRepository.getSheet(any(), any(), anyBoolean(), any(), anyBoolean()))
         .thenReturn(viewsheet);
   }

   private DashboardDescription describe() throws Exception {
      return service.getDashboardDescription(
         "Examples/Census", AssetRepository.GLOBAL_SCOPE, principal);
   }

   private void deny(AssetEntry entry) throws Exception {
      doThrow(new Exception("denied")).when(assetRepository)
         .checkAssetPermission(any(), same(entry), eq(ResourceAction.READ));
   }

   @Test
   void showsTheDashboardsOwnDescriptionAndItsBase() throws Exception {
      DashboardDescription result = describe();

      assertEquals("Population by state", result.description());
      assertEquals("WORKSHEET", result.baseType());
      assertEquals("Examples/Census Data", result.basePath());
   }

   @Test
   void refusesADashboardTheUserCannotRead() throws Exception {
      deny(dashboard);

      assertThrows(SecurityException.class, this::describe);
   }

   @Test
   void leavesOutABaseTheUserCannotRead() throws Exception {
      deny(base);

      DashboardDescription result = describe();

      assertNull(result.baseType());
      assertNull(result.basePath());
   }
}
