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
import inetsoft.sree.security.SRPrincipal;
import inetsoft.uql.XRepository;
import inetsoft.uql.util.XSessionService;
import inetsoft.web.composer.model.LoadAssetTreeNodesEvent;
import inetsoft.web.composer.model.LoadAssetTreeNodesValidator;
import inetsoft.web.composer.model.TreeNodeModel;
import inetsoft.sree.security.ResourceAction;
import inetsoft.web.portal.controller.database.DataSourceService;
import inetsoft.web.wiz.model.FkIntegrityResponse;
import inetsoft.web.wiz.model.osi.OsiDataset;
import inetsoft.web.wiz.request.FkIntegrityRequest;
import inetsoft.web.wiz.request.GetDatabaseTableMetaRequest;
import inetsoft.web.wiz.service.FkIntegrityService;
import inetsoft.web.wiz.service.MetadataApiService;
import inetsoft.web.wiz.service.UnsupportedDatasourceException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.security.Principal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies that {@link DatasourceMetaApiController#getDatabaseTableMeta} passes the resolved
 * {@link Principal} through to {@link MetadataApiService#getMetaData} unchanged, so the
 * READ-permission check added there actually receives the requesting user.
 */
@Tag("core")
class DatasourceMetaApiControllerTest {

   /**
    * {@code /v1/datasources} answers "which datasources may this user read" -- wiz-services' whole
    * datasource ACL is built on it. A wiz-authenticated principal passes every permission check
    * (WizDelegatingCheckPermissionStrategy), so asking with it listed EVERY datasource for every
    * user. The check must be made as the real user: SRPrincipal.withoutWizBypass(principal).
    */
   @Test
   void listDatasources_checksReadAsTheRealUserNotTheWizBypass() throws Exception {
      try(MockedStatic<XSessionService> session = mockSessionService()) {
         XRepository xrepository = mock(XRepository.class);
         DataSourceService dataSourceService = mock(DataSourceService.class);
         DatasourceMetaApiController controller = new DatasourceMetaApiController(
            mock(MetadataApiService.class), xrepository, dataSourceService, mock(FkIntegrityService.class));
         SRPrincipal wiz = wizPrincipal();

         when(xrepository.getDataSourceFullNames()).thenReturn(new String[] { "Open", "Locked" });
         // Behaves like the real strategy: a wiz-tagged principal passes everything.
         when(dataSourceService.checkPermission(any(String.class), eq(ResourceAction.READ), any(Principal.class)))
            .thenAnswer(inv -> SRPrincipal.isWizPrincipal(inv.getArgument(2))
               || "Open".equals(inv.getArgument(0)));

         List<Map<String, String>> result = controller.listDatasources(wiz);

         assertEquals(List.of("Open"), result.stream().map(e -> e.get("name")).toList());
         ArgumentCaptor<Principal> asked = ArgumentCaptor.forClass(Principal.class);
         verify(dataSourceService).checkPermission(eq("Locked"), eq(ResourceAction.READ), asked.capture());
         assertFalse(SRPrincipal.isWizPrincipal(asked.getValue()));
         assertEquals(wiz.getName(), asked.getValue().getName());
      }
   }

   /** The annotation picker's tree, {@code /datasets/asset_tree}, is built as the real user too. */
   @Test
   void getNodes_buildsTheTreeAsTheRealUserNotTheWizBypass() throws Exception {
      try(MockedStatic<XSessionService> session = mockSessionService()) {
         MetadataApiService metadataService = mock(MetadataApiService.class);
         DatasourceMetaApiController controller = new DatasourceMetaApiController(
            metadataService, mock(XRepository.class), mock(DataSourceService.class), mock(FkIntegrityService.class));
         SRPrincipal wiz = wizPrincipal();
         TreeNodeModel tree = TreeNodeModel.builder().build();
         LoadAssetTreeNodesValidator validator = mock(LoadAssetTreeNodesValidator.class);
         when(validator.treeNodeModel()).thenReturn(tree);
         when(metadataService.getNodes(any(), any())).thenReturn(validator);

         assertSame(tree, controller.getNodes(LoadAssetTreeNodesEvent.builder().build(), wiz));

         ArgumentCaptor<Principal> asked = ArgumentCaptor.forClass(Principal.class);
         verify(metadataService).getNodes(any(), asked.capture());
         assertFalse(SRPrincipal.isWizPrincipal(asked.getValue()));
         assertEquals(wiz.getName(), asked.getValue().getName());
      }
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

   @Test
   void getDatabaseTableMeta_passesRequestAndPrincipalThroughUnchanged() throws Exception {
      MetadataApiService metadataService = mock(MetadataApiService.class);
      XRepository xrepository = mock(XRepository.class);
      DataSourceService dataSourceService = mock(DataSourceService.class);
      FkIntegrityService fkIntegrityService = mock(FkIntegrityService.class);

      DatasourceMetaApiController controller = new DatasourceMetaApiController(
         metadataService, xrepository, dataSourceService, fkIntegrityService);

      GetDatabaseTableMetaRequest request = new GetDatabaseTableMetaRequest();
      request.setDsName("Examples/Orders");
      request.setTableName("CUSTOMERS");
      Principal principal = mock(Principal.class);

      OsiDataset expected = new OsiDataset();
      when(metadataService.getMetaData(request, principal)).thenReturn(expected);

      OsiDataset result = controller.getDatabaseTableMeta(request, principal);

      assertSame(expected, result);
      verify(metadataService).getMetaData(request, principal);
   }

   /**
    * The datasource-exists-but-not-relational case (e.g. MongoDB) must produce a friendly,
    * structured body naming the actual datasource type — not the raw 500 HTML page that used
    * to leak out before {@link UnsupportedDatasourceException} existed.
    */
   @Test
   void handleUnsupportedDatasource_returnsFriendlyErrorNamingTheDatasourceType() {
      MetadataApiService metadataService = mock(MetadataApiService.class);
      XRepository xrepository = mock(XRepository.class);
      DataSourceService dataSourceService = mock(DataSourceService.class);
      FkIntegrityService fkIntegrityService = mock(FkIntegrityService.class);

      DatasourceMetaApiController controller = new DatasourceMetaApiController(
         metadataService, xrepository, dataSourceService, fkIntegrityService);

      UnsupportedDatasourceException ex =
         new UnsupportedDatasourceException("MongoDB REST", "Mongo");

      Map<String, String> body = controller.handleUnsupportedDatasource(ex);

      assertEquals("Mongo", body.get("datasourceType"));
      assertEquals(ex.getMessage(), body.get("error"));
   }

   /**
    * The FK-integrity endpoint answers both halves of "would an INNER join change the aggregates?"
    * — rows dropped and rows duplicated. wiz-services injects the join only when both are 0, so
    * the controller must hand back exactly what the service measured, under both keys.
    */
   @Test
   void getFkIntegrity_returnsBothServiceCountsAndPassesThePrincipalThrough() throws Exception {
      MetadataApiService metadataService = mock(MetadataApiService.class);
      XRepository xrepository = mock(XRepository.class);
      DataSourceService dataSourceService = mock(DataSourceService.class);
      FkIntegrityService fkIntegrityService = mock(FkIntegrityService.class);

      DatasourceMetaApiController controller = new DatasourceMetaApiController(
         metadataService, xrepository, dataSourceService, fkIntegrityService);

      FkIntegrityRequest request = new FkIntegrityRequest();
      Principal principal = mock(Principal.class);
      when(fkIntegrityService.checkIntegrity(request, principal))
         .thenReturn(new FkIntegrityResponse(42L, 7L));

      FkIntegrityResponse response = controller.getFkIntegrity(request, principal);

      assertEquals(42L, response.droppedRowCount());
      assertEquals(7L, response.duplicateTargetKeyCount());
      verify(fkIntegrityService).checkIntegrity(request, principal);
   }

   /**
    * A failure must reach the class's {@code @ExceptionHandler} (400/403), which wiz-services
    * treats as a rejection. The controller must never convert a failure into a response body —
    * a body carrying 0 would read as "safe to join".
    */
   @Test
   void getFkIntegrity_letsServiceFailuresPropagateInsteadOfReturningACount() throws Exception {
      MetadataApiService metadataService = mock(MetadataApiService.class);
      XRepository xrepository = mock(XRepository.class);
      DataSourceService dataSourceService = mock(DataSourceService.class);
      FkIntegrityService fkIntegrityService = mock(FkIntegrityService.class);

      DatasourceMetaApiController controller = new DatasourceMetaApiController(
         metadataService, xrepository, dataSourceService, fkIntegrityService);

      FkIntegrityRequest request = new FkIntegrityRequest();
      Principal principal = mock(Principal.class);
      when(fkIntegrityService.checkIntegrity(request, principal))
         .thenThrow(new IllegalArgumentException("fkColumn is not a valid identifier"));

      assertThrows(IllegalArgumentException.class,
         () -> controller.getFkIntegrity(request, principal));
   }
}
