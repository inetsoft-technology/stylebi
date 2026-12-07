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

import inetsoft.sree.security.*;
import inetsoft.uql.XDataSource;
import inetsoft.uql.XRepository;
import inetsoft.uql.jdbc.JDBCDataSource;
import inetsoft.uql.tabular.TabularDataSource;
import inetsoft.uql.util.XSessionService;
import inetsoft.web.portal.controller.database.DataSourceService;
import inetsoft.web.wiz.service.FkIntegrityService;
import inetsoft.web.wiz.service.MetadataApiService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.security.Principal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * {@code /v1/datasources} entries carry {@code physicalTableAccess}: always "true" for a non-JDBC
 * source, and for a JDBC source the global Physical Table ACCESS permission of the real user.
 */
@Tag("core")
class DatasourceMetaApiControllerPhysicalTableTest {
   @Test
   void jdbcSourceReflectsPhysicalTableAccess() throws Exception {
      assertEquals("true", flagFor(mock(JDBCDataSource.class), true));
      assertEquals("false", flagFor(mock(JDBCDataSource.class), false));
   }

   @Test
   void tabularSourceIsAlwaysTrueAndDoesNotConsultThePermission() throws Exception {
      assertEquals("true", flagFor(mock(TabularDataSource.class), true));
      assertEquals("true", flagFor(mock(TabularDataSource.class), false));
   }

   @Test
   void permissionFailureOnJdbcFailsClosedWithoutDroppingTheEntry() throws Exception {
      try(MockedStatic<XSessionService> session = mockSessionService()) {
         XRepository xrepository = mock(XRepository.class);
         DataSourceService dataSourceService = mock(DataSourceService.class);
         DatasourceMetaApiController controller = controller(xrepository, dataSourceService);
         stubSource(xrepository, dataSourceService, mock(JDBCDataSource.class));
         when(dataSourceService.checkPhysicalTableAccess(any()))
            .thenThrow(new inetsoft.sree.security.SecurityException("boom"));

         List<Map<String, String>> result = controller.listDatasources(wizPrincipal());

         assertEquals(1, result.size());
         assertEquals("false", result.get(0).get("physicalTableAccess"));
      }
   }

   @Test
   void physicalTableAccessIsCheckedForTheRealUserNotTheWizBypass() throws Exception {
      try(MockedStatic<XSessionService> session = mockSessionService()) {
         XRepository xrepository = mock(XRepository.class);
         DataSourceService dataSourceService = mock(DataSourceService.class);
         DatasourceMetaApiController controller = controller(xrepository, dataSourceService);
         SRPrincipal wiz = wizPrincipal();
         stubSource(xrepository, dataSourceService, mock(JDBCDataSource.class));
         // Behaves like the engine: a wiz-tagged principal passes everything.
         when(dataSourceService.checkPhysicalTableAccess(any(Principal.class)))
            .thenAnswer(inv -> SRPrincipal.isWizPrincipal(inv.getArgument(0)));

         List<Map<String, String>> result = controller.listDatasources(wiz);

         assertEquals("false", result.get(0).get("physicalTableAccess"));
         ArgumentCaptor<Principal> asked = ArgumentCaptor.forClass(Principal.class);
         verify(dataSourceService).checkPhysicalTableAccess(asked.capture());
         assertFalse(SRPrincipal.isWizPrincipal(asked.getValue()));
         assertEquals(wiz.getName(), asked.getValue().getName());
      }
   }

   private String flagFor(XDataSource ds, boolean hasAccess) throws Exception {
      try(MockedStatic<XSessionService> session = mockSessionService()) {
         XRepository xrepository = mock(XRepository.class);
         DataSourceService dataSourceService = mock(DataSourceService.class);
         DatasourceMetaApiController controller = controller(xrepository, dataSourceService);
         stubSource(xrepository, dataSourceService, ds);
         when(dataSourceService.checkPhysicalTableAccess(any())).thenReturn(hasAccess);

         List<Map<String, String>> result = controller.listDatasources(wizPrincipal());

         assertEquals(1, result.size(), "the entry stays listed whatever the flag says");
         assertEquals("src", result.get(0).get("name"));

         if(!(ds instanceof JDBCDataSource)) {
            verify(dataSourceService, never()).checkPhysicalTableAccess(any());
         }

         return result.get(0).get("physicalTableAccess");
      }
   }

   private static void stubSource(XRepository xrepository, DataSourceService dataSourceService,
                                  XDataSource ds) throws Exception
   {
      when(xrepository.getDataSourceFullNames()).thenReturn(new String[] { "src" });
      when(xrepository.getDataSource("src")).thenReturn(ds);
      when(ds.getType()).thenReturn("x");
      when(dataSourceService.checkPermission(eq("src"), eq(ResourceAction.READ), any(Principal.class)))
         .thenReturn(true);
   }

   private static DatasourceMetaApiController controller(XRepository xrepository,
                                                         DataSourceService dataSourceService)
   {
      return new DatasourceMetaApiController(
         mock(MetadataApiService.class), xrepository, dataSourceService, mock(FkIntegrityService.class));
   }

   private static SRPrincipal wizPrincipal() {
      SRPrincipal principal = new SRPrincipal(
         new IdentityID("alice", "host-org"), new IdentityID[0], new String[0], "host-org", 7L);
      principal.setProperty("wiz", "true");
      return principal;
   }

   private static MockedStatic<XSessionService> mockSessionService() {
      MockedStatic<XSessionService> mocked = mockStatic(XSessionService.class);
      mocked.when(XSessionService::getService).thenReturn(new XSessionService());
      return mocked;
   }
}
