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
package inetsoft.web.portal.service.datasource;

import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.XDataSource;
import inetsoft.uql.XRepository;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.web.portal.data.DataSourceConnectionStatusRequest;
import inetsoft.web.portal.data.ImmutableDataSourceConnectionStatusRequest;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Feature #83800: a live connection test saves its result as the status of the data source, so
 * it needs WRITE on the source. READ alone gets the saved status and neither a test nor a save.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DataSourceStatusPermissionTest {
   private final Principal principal = new SRPrincipal(new IdentityID("tester", "host-org"));
   private XRepository repository;
   private SecurityEngine security;
   private DataSourceStatusService service;
   private XDataSource source;

   @BeforeEach
   void setUp() throws Exception {
      repository = mock(XRepository.class);
      security = mock(SecurityEngine.class);
      source = mock(XDataSource.class);
      when(source.getStatus()).thenReturn(new XDataSource.Status("", true, 1L));
      when(repository.getDataSource("Orders")).thenReturn(source);
      service = new DataSourceStatusService(repository, security, mock(DataSourceRegistry.class));
   }

   private void grant(ResourceAction action, boolean allowed) throws Exception {
      when(security.checkPermission(any(), eq(ResourceType.DATA_SOURCE), eq("Orders"), eq(action)))
         .thenReturn(allowed);
   }

   private DataSourceConnectionStatusRequest request(boolean update) {
      return ImmutableDataSourceConnectionStatusRequest.builder()
         .addPaths("Orders").updateStatus(update).timeZone("UTC").build();
   }

   @Test
   void readOnlyUserGetsSavedStatusWithoutTestOrSave() throws Exception {
      grant(ResourceAction.READ, true);
      grant(ResourceAction.WRITE, false);

      var result = service.getDataSourceConnectionStatuses(request(true), principal);

      assertNotNull(result.get(0));
      verify(repository, never()).testDataSource(any(), any(), any());
      verify(repository, never()).updateDataSourceStatus(any());
   }

   @Test
   void additionalConnectionNeedsWriteOnItsPermissionName() throws Exception {
      DataSourceRegistry registry = mock(DataSourceRegistry.class);
      when(registry.getDataSourceFullNames()).thenReturn(new String[] { "Orders" });
      when(repository.getDataSource("Orders/add")).thenReturn(source);
      service = new DataSourceStatusService(repository, security, registry);
      when(security.checkPermission(any(), eq(ResourceType.DATA_SOURCE), eq("Orders::add"),
                                    eq(ResourceAction.READ))).thenReturn(true);
      // rights on the raw path must not count
      when(security.checkPermission(any(), eq(ResourceType.DATA_SOURCE), eq("Orders/add"),
                                    any())).thenReturn(true);

      var request = ImmutableDataSourceConnectionStatusRequest.builder()
         .addPaths("Orders/add").updateStatus(true).timeZone("UTC").build();
      var result = service.getDataSourceConnectionStatuses(request, principal);

      assertNotNull(result.get(0));
      verify(repository, never()).testDataSource(any(), any(), any());
      verify(repository, never()).updateDataSourceStatus(any());

      // WRITE on the permission name is enough, the parent needs none
      when(security.checkPermission(any(), eq(ResourceType.DATA_SOURCE), eq("Orders::add"),
                                    eq(ResourceAction.WRITE))).thenReturn(true);
      service.getDataSourceConnectionStatuses(request, principal);

      verify(repository).testDataSource(any(), same(source), any());
      verify(repository).updateDataSourceStatus(same(source));
   }

   @Test
   void writeIsCheckedForEachSourceOfARequest() throws Exception {
      XDataSource readOnly = mock(XDataSource.class);
      when(readOnly.getStatus()).thenReturn(new XDataSource.Status("", true, 1L));
      when(repository.getDataSource("Returns")).thenReturn(readOnly);
      when(security.checkPermission(any(), eq(ResourceType.DATA_SOURCE), eq("Returns"),
                                    eq(ResourceAction.READ))).thenReturn(true);
      grant(ResourceAction.READ, true);
      grant(ResourceAction.WRITE, true);

      var result = service.getDataSourceConnectionStatuses(
         ImmutableDataSourceConnectionStatusRequest.builder()
            .addPaths("Orders", "Returns").updateStatus(true).timeZone("UTC").build(), principal);

      assertNotNull(result.get(0));
      assertNotNull(result.get(1));
      verify(repository).testDataSource(any(), same(source), any());
      verify(repository).updateDataSourceStatus(same(source));
      verify(repository, never()).testDataSource(any(), same(readOnly), any());
      verify(repository, never()).updateDataSourceStatus(same(readOnly));
   }

   @Test
   void writerTestsAndSaves() throws Exception {
      grant(ResourceAction.READ, true);
      grant(ResourceAction.WRITE, true);

      service.getDataSourceConnectionStatuses(request(true), principal);

      verify(repository).testDataSource(any(), eq(source), any());
      verify(repository).updateDataSourceStatus(source);
   }

   @Test
   void unreadableSourceIsNeitherReadNorTested() throws Exception {
      grant(ResourceAction.READ, false);
      grant(ResourceAction.WRITE, true);

      var result = service.getDataSourceConnectionStatuses(request(true), principal);

      assertNull(result.get(0));
      verify(repository, never()).testDataSource(any(), any(), any());
   }

   @Test
   void readingSavedStatusNeedsOnlyRead() throws Exception {
      grant(ResourceAction.READ, true);
      grant(ResourceAction.WRITE, false);

      assertNotNull(service.getDataSourceConnectionStatuses(request(false), principal).get(0));
      verify(repository, never()).updateDataSourceStatus(any());
   }
}
