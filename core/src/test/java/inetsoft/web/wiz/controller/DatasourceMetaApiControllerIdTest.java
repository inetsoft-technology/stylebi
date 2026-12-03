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

import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.uql.XDataSource;
import inetsoft.uql.XRepository;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.XSessionService;
import inetsoft.web.portal.controller.database.DataSourceService;
import inetsoft.web.wiz.service.FkIntegrityService;
import inetsoft.web.wiz.service.MetadataApiService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.security.Principal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * {@code /v1/datasources} gives each data source the user may read its stable id, and null for
 * one that can not be loaded. The permission filter is the one that was there before.
 */
@Tag("core")
class DatasourceMetaApiControllerIdTest {
   @Test
   void listEndpointReturnsIdForReadableOnly() throws Exception {
      XRepository xrepository = mock(XRepository.class);
      DataSourceService dataSourceService = mock(DataSourceService.class);
      DataSourceRegistry registry = mock(DataSourceRegistry.class);
      when(xrepository.getDataSourceFullNames()).thenReturn(new String[] { "Open", "Locked" });
      when(xrepository.getDataSource(any())).thenReturn(mock(XDataSource.class));
      when(dataSourceService.checkPermission(any(String.class), eq(ResourceAction.READ),
                                             any(Principal.class)))
         .thenAnswer(inv -> "Open".equals(inv.getArgument(0)));
      when(registry.ensureDataSourceId("Open")).thenReturn("id-open");
      when(registry.ensureDataSourceId("Locked")).thenReturn("id-locked");

      List<Map<String, String>> result = list(xrepository, dataSourceService, registry);

      assertEquals(1, result.size());
      assertEquals("Open", result.get(0).get("name"));
      assertEquals("id-open", result.get(0).get("id"));
      verify(registry, never()).ensureDataSourceId("Locked");
   }

   @Test
   void listEndpointNullIdForUnloadable() throws Exception {
      XRepository xrepository = mock(XRepository.class);
      DataSourceService dataSourceService = mock(DataSourceService.class);
      DataSourceRegistry registry = mock(DataSourceRegistry.class);
      when(xrepository.getDataSourceFullNames()).thenReturn(new String[] { "Ghost" });
      when(xrepository.getDataSource("Ghost")).thenReturn(null);
      when(dataSourceService.checkPermission(any(String.class), eq(ResourceAction.READ),
                                             any(Principal.class)))
         .thenReturn(true);

      List<Map<String, String>> result = list(xrepository, dataSourceService, registry);

      assertEquals(1, result.size());
      assertTrue(result.get(0).containsKey("id"));
      assertNull(result.get(0).get("id"));
      assertEquals("unknown", result.get(0).get("type"));
      verify(registry, never()).ensureDataSourceId(any());
   }

   private static List<Map<String, String>> list(XRepository xrepository,
                                                  DataSourceService dataSourceService,
                                                  DataSourceRegistry registry)
      throws Exception
   {
      try(MockedStatic<XSessionService> session = mockStatic(XSessionService.class);
          MockedStatic<DataSourceRegistry> reg = mockStatic(DataSourceRegistry.class))
      {
         session.when(XSessionService::getService).thenReturn(new XSessionService());
         reg.when(DataSourceRegistry::getRegistry).thenReturn(registry);
         DatasourceMetaApiController controller = new DatasourceMetaApiController(
            mock(MetadataApiService.class), xrepository, dataSourceService,
            mock(FkIntegrityService.class));
         return controller.listDatasources(new SRPrincipal(
            new IdentityID("alice", "host-org"), new IdentityID[0], new String[0], "host-org",
            7L));
      }
   }
}
