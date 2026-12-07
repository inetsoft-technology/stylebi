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

import inetsoft.sree.security.OrganizationManager;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.XRepository;
import inetsoft.uql.util.Config;
import inetsoft.web.admin.content.database.DatabaseDefinition;
import inetsoft.web.admin.content.database.DatabaseTypeService;
import inetsoft.web.admin.content.database.types.MySQLDatabaseType;
import inetsoft.web.admin.content.repository.DatabaseDatasourcesService;
import inetsoft.web.admin.security.ConnectionStatus;
import inetsoft.web.portal.data.CheckDuplicateResponse;
import inetsoft.web.portal.data.DataSourceBrowserService;
import inetsoft.web.portal.data.DataSourceConnectionStatusRequest;
import inetsoft.web.portal.data.DataSourceStatus;
import inetsoft.web.portal.data.DatasourcesService;
import inetsoft.web.portal.service.datasource.DataSourceStatusService;
import inetsoft.web.security.PermissionPath;
import inetsoft.web.security.RequiredPermission;
import inetsoft.web.security.Secured;
import inetsoft.web.wiz.model.*;
import inetsoft.web.wiz.request.WizDatabaseTestRequest;
import inetsoft.web.wiz.request.WizDatasourceStatusRequest;
import inetsoft.web.wiz.request.WizEndpointCatalogRequest;
import inetsoft.web.wiz.request.WizFolderCreateRequest;
import inetsoft.web.wiz.request.WizFolderRenameRequest;
import inetsoft.web.wiz.service.EndpointCatalogReader;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Pins the request-mapping prefix and the authorization gates of {@code WizDatabaseController}.
 *
 * <p><b>The prefix.</b> {@code /api/wiz/**} is load-bearing rather than cosmetic, for the same
 * reason spelled out in {@code AdminAiControllerMappingTest}: {@code CSRFFilter} exempts only that
 * prefix, and {@code WizServiceAuthenticationFilter} validates a wiz caller's bearer token only
 * there. Moved off it, this controller breaks asymmetrically — every POST fails with a CSRF 403
 * while every GET keeps working, which is the harder half to diagnose from the client.</p>
 *
 * <p><b>The gates.</b> Neither {@code DatabaseDatasourcesService} nor {@code DataSourceStatusService}
 * checks permissions on its reads, so the checks the native controllers perform before delegating
 * are this controller's own responsibility. Two of them are {@code @Secured} annotations, and an
 * annotation without a {@code @PermissionPath} parameter has no path to check — so both halves are
 * asserted. The third, on the connection test, is conditional and therefore cannot be an annotation
 * at all; being ordinary code inside the method body, it is also the one most easily lost in a
 * refactor, which is why it gets three cases here.</p>
 */
@Tag("core")
class WizDatabaseControllerSecurityTest {
   @Test
   void everyEndpointLivesUnderTheWizPrefix() {
      List<String> paths = mappedPaths();
      assertFalse(paths.isEmpty(), "expected request mappings on WizDatabaseController");

      for(String path : paths) {
         assertTrue(path.startsWith(WIZ_PREFIX), "endpoint '" + path + "' must live under '" +
            WIZ_PREFIX + "' or every POST from the wiz portal fails the CSRF filter while every " +
            "GET keeps working");
      }
   }

   @Test
   void mappingsMatchTheFrozenContract() {
      assertEquals(
         Set.of("/api/wiz/datasources/browser",
                "/api/wiz/datasources/search",
                "/api/wiz/datasources/statuses",
                "/api/wiz/datasources/endpoint-catalog",
                "/api/wiz/datasources/endpoint-catalog/types",
                "/api/wiz/datasources/endpoint-catalog/admin",
                "/api/wiz/databases/meta",
                "/api/wiz/databases/template",
                "/api/wiz/databases/definition",
                "/api/wiz/databases/default-test-query",
                "/api/wiz/databases/test",
                "/api/wiz/databases/create",
                "/api/wiz/databases/update",
                "/api/wiz/datasources/folders/create",
                "/api/wiz/datasources/folders/rename",
                "/api/wiz/datasources/delete",
                "/api/wiz/datasources/move/checkDuplicate",
                "/api/wiz/datasources/move",
                "/api/wiz/datasources/checkOuterDependencies"),
         new HashSet<>(mappedPaths()));
   }

   @Test
   void databaseDefinitionIsGatedOnWriteWithAWiredPermissionPath() throws Exception {
      assertWriteGateOnPathParameter(
         WizDatabaseController.class.getDeclaredMethod(
            "getDatabaseDefinition", String.class, Principal.class));
   }

   @Test
   void databaseUpdateIsGatedOnWriteWithAWiredPermissionPath() throws Exception {
      assertWriteGateOnPathParameter(
         WizDatabaseController.class.getDeclaredMethod(
            "updateDatabase", String.class, WizDatabaseDefinition.class, Principal.class));
   }

   /**
    * A test that names an existing database is a credential read: the controller fills in
    * {@code oldName} from the path so an unmodified connection can be tested, which is exactly what
    * triggers StyleBI's stored-password recovery. Without this gate a caller could pass a victim's
    * path together with a definition pointing at a host they control, and have the server dial out
    * to that host using the victim's real password.
    */
   @Test
   void testDatabaseConnection_deniesAndNeverConnectsWhenPathGivenWithoutWrite() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.DATA_SOURCE), eq(EXISTING_PATH),
         eq(ResourceAction.WRITE)))
         .thenReturn(false);

      WizDatabaseTestRequest request =
         new WizDatabaseTestRequest(EXISTING_PATH, mysqlDefinition());

      // java.lang.SecurityException, the same type SecuredAspect throws for the annotated
      // endpoints, so both denials reach WizControllerErrorHandler as one 403.
      assertThrows(SecurityException.class,
                   () -> fixture.controller.testDatabaseConnection(request, fixture.principal));

      verify(fixture.databaseDatasourcesService, never())
         .testDataSourceConnection(any(), any(), any(), anyBoolean());
   }

   @Test
   void testDatabaseConnection_proceedsWhenPathGivenAndCallerHoldsWrite() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.DATA_SOURCE), eq(EXISTING_PATH),
         eq(ResourceAction.WRITE)))
         .thenReturn(true);
      when(fixture.databaseDatasourcesService.testDataSourceConnection(
         any(), any(), any(), anyBoolean()))
         .thenReturn(new ConnectionStatus(null, true));

      WizDatabaseTestRequest request =
         new WizDatabaseTestRequest(EXISTING_PATH, mysqlDefinition());
      WizConnectionTestResult result =
         fixture.controller.testDatabaseConnection(request, fixture.principal);

      assertTrue(result.connected(), "an authorized test should report the connection outcome");

      ArgumentCaptor<DatabaseDefinition> definition =
         ArgumentCaptor.forClass(DatabaseDefinition.class);
      verify(fixture.databaseDatasourcesService).testDataSourceConnection(
         eq(EXISTING_PATH), definition.capture(), eq(fixture.principal), eq(false));

      // oldName is what makes the stored password recoverable, i.e. what makes the gate above
      // necessary in the first place.
      assertEquals("orders", definition.getValue().getOldName(),
                   "oldName must come from the request path, not from the client");
   }

   /**
    * R1-5: a draft test (no path) opens a connection to a host and credentials the caller supplies,
    * so it needs the same right as creating a data source. Without it any logged-in user could use
    * the server to probe arbitrary hosts and ports.
    */
   @Test
   void testDatabaseConnection_draftIsRefusedWithoutTheCreateRuleAndNeverConnects() throws Exception {
      Fixture fixture = new Fixture();
      // no WRITE on the root folder and no CREATE_DATA_SOURCE: the mock answers false for both

      assertThrows(SecurityException.class, () -> fixture.controller.testDatabaseConnection(
         new WizDatabaseTestRequest(null, mysqlDefinition()), fixture.principal));
      assertThrows(SecurityException.class, () -> fixture.controller.testDatabaseConnection(
         new WizDatabaseTestRequest("", mysqlDefinition()), fixture.principal));

      verify(fixture.databaseDatasourcesService, never())
         .testDataSourceConnection(any(), any(), any(), anyBoolean());
   }

   @Test
   void testDatabaseConnection_draftConnectsWithTheRootCreateRight() throws Exception {
      for(boolean viaFolderWrite : new boolean[]{ true, false }) {
         Fixture fixture = new Fixture();
         when(fixture.securityEngine.checkPermission(
            eq(fixture.principal),
            eq(viaFolderWrite ? ResourceType.DATA_SOURCE_FOLDER : ResourceType.CREATE_DATA_SOURCE),
            anyString(), any(ResourceAction.class))).thenReturn(true);
         when(fixture.databaseDatasourcesService.testDataSourceConnection(
            any(), any(), any(), anyBoolean()))
            .thenReturn(new ConnectionStatus(null, true));

         WizConnectionTestResult result = fixture.controller.testDatabaseConnection(
            new WizDatabaseTestRequest(null, mysqlDefinition()), fixture.principal);

         assertTrue(result.connected());

         ArgumentCaptor<DatabaseDefinition> definition =
            ArgumentCaptor.forClass(DatabaseDefinition.class);
         verify(fixture.databaseDatasourcesService).testDataSourceConnection(
            eq(""), definition.capture(), eq(fixture.principal), eq(false));
         // Nothing is stored under a path that was never given, so there is no credential to recover.
         assertNull(definition.getValue().getOldName(),
                    "a database that does not exist yet has no stored password to recover");
      }
   }

   /**
    * {@code DataSourceStatusService} checks nothing, so the paths it is handed must already be the
    * readable ones. An unreadable path is dropped rather than rejected: the client pairs answers
    * with requests by path, so a short answer degrades to "no status known" instead of failing the
    * whole folder listing.
    */
   @Test
   void datasourceStatuses_dropsPathsTheCallerCannotRead() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.DATA_SOURCE), eq("/readable"),
         eq(ResourceAction.READ)))
         .thenReturn(true);
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.DATA_SOURCE), eq("/secret"),
         eq(ResourceAction.READ)))
         .thenReturn(false);
      when(fixture.dataSourceStatusService.getDataSourceConnectionStatuses(any(), any()))
         .thenReturn(List.of(
            DataSourceStatus.builder().connected(true).message("connected").build()));

      List<WizDatasourceStatus> result = fixture.controller.getDatasourceStatuses(
         new WizDatasourceStatusRequest(List.of("/readable", "/secret")), fixture.principal);

      ArgumentCaptor<DataSourceConnectionStatusRequest> statusRequest =
         ArgumentCaptor.forClass(DataSourceConnectionStatusRequest.class);
      verify(fixture.dataSourceStatusService)
         .getDataSourceConnectionStatuses(statusRequest.capture(), eq(fixture.principal));

      assertEquals(List.of("/readable"), statusRequest.getValue().paths(),
                   "the status service must never be handed a path the caller cannot read");
      assertEquals(List.of("/readable"), result.stream().map(WizDatasourceStatus::path).toList());
   }

   @Test
   void datasourceStatuses_neverCallsTheServiceWhenNoPathIsReadable() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.securityEngine.checkPermission(
         any(), eq(ResourceType.DATA_SOURCE), any(String.class), eq(ResourceAction.READ)))
         .thenReturn(false);

      List<WizDatasourceStatus> result = fixture.controller.getDatasourceStatuses(
         new WizDatasourceStatusRequest(List.of("/secret")), fixture.principal);

      assertTrue(result.isEmpty(), "an unreadable path yields no status rather than an error");
      verifyNoInteractions(fixture.dataSourceStatusService);
   }

   @Test
   void datasourceStatuses_withoutRefreshStaysStoredStateOnly() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.DATA_SOURCE), eq("orders"),
         eq(ResourceAction.READ)))
         .thenReturn(true);
      when(fixture.dataSourceStatusService.getDataSourceConnectionStatuses(any(), any()))
         .thenReturn(List.of(
            DataSourceStatus.builder().connected(true).message("connected").build()));

      fixture.controller.getDatasourceStatuses(
         new WizDatasourceStatusRequest(List.of("orders")), fixture.principal);

      ArgumentCaptor<DataSourceConnectionStatusRequest> statusRequest =
         ArgumentCaptor.forClass(DataSourceConnectionStatusRequest.class);
      verify(fixture.dataSourceStatusService)
         .getDataSourceConnectionStatuses(statusRequest.capture(), eq(fixture.principal));
      assertFalse(statusRequest.getValue().updateStatus(),
                  "browsing must never re-test the connection");
   }

   /** A refresh opens a connection and writes the data source, so it is a WRITE-gated action. */
   @Test
   void datasourceStatuses_refreshRetestsAndStoresWhenTheCallerMayWrite() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.DATA_SOURCE), eq("orders"),
         eq(ResourceAction.WRITE)))
         .thenReturn(true);
      when(fixture.dataSourceStatusService.getDataSourceConnectionStatuses(any(), any()))
         .thenReturn(List.of(
            DataSourceStatus.builder().connected(false).message("refused").build()));

      List<WizDatasourceStatus> result = fixture.controller.getDatasourceStatuses(
         new WizDatasourceStatusRequest(List.of("orders"), true), fixture.principal);

      ArgumentCaptor<DataSourceConnectionStatusRequest> statusRequest =
         ArgumentCaptor.forClass(DataSourceConnectionStatusRequest.class);
      verify(fixture.dataSourceStatusService)
         .getDataSourceConnectionStatuses(statusRequest.capture(), eq(fixture.principal));
      assertTrue(statusRequest.getValue().updateStatus());
      assertEquals(List.of("orders"), statusRequest.getValue().paths());
      assertFalse(result.get(0).connected());
      assertEquals("refused", result.get(0).message());
   }

   @Test
   void datasourceStatuses_refreshIsDeniedUnlessEveryPathIsWritable() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.DATA_SOURCE), eq("orders"),
         eq(ResourceAction.WRITE)))
         .thenReturn(true);
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.DATA_SOURCE), eq("locked"),
         eq(ResourceAction.WRITE)))
         .thenReturn(false);
      // READ alone must not be enough to trigger a re-test.
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.DATA_SOURCE), eq("locked"),
         eq(ResourceAction.READ)))
         .thenReturn(true);

      assertThrows(SecurityException.class, () -> fixture.controller.getDatasourceStatuses(
         new WizDatasourceStatusRequest(List.of("orders", "locked"), true), fixture.principal));
      verifyNoInteractions(fixture.dataSourceStatusService);
   }

   @Test
   void datasourceStatuses_refreshIsCappedPerCall() throws Exception {
      Fixture fixture = new Fixture();
      List<String> tooMany = new ArrayList<>();

      for(int i = 0; i <= WizDatabaseController.MAX_REFRESH_PATHS; i++) {
         tooMany.add("ds" + i);
      }

      ResponseStatusException ex = assertThrows(
         ResponseStatusException.class, () -> fixture.controller.getDatasourceStatuses(
            new WizDatasourceStatusRequest(tooMany, true), fixture.principal));
      assertEquals(400, ex.getStatusCode().value());
      verifyNoInteractions(fixture.dataSourceStatusService);
   }

   @Test
   void createFolder_succeedsUnderAnExistingParent() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.DATA_SOURCE_FOLDER), eq("Examples"),
         eq(ResourceAction.WRITE)))
         .thenReturn(true);
      when(fixture.dataSourceBrowserService.checkFolderDuplicate("Examples/Sales"))
         .thenReturn(new CheckDuplicateResponse(false));

      WizFolderSaveResult result = fixture.controller.createFolder(
         new WizFolderCreateRequest("Examples", "Sales"), fixture.principal);

      assertTrue(result.ok(), "an unclaimed name under a writable parent must be created");
      assertEquals("Examples/Sales", result.path());
      assertNull(result.reason());
      verify(fixture.dataSourceBrowserService)
         .addDatasourceFolder(eq("Examples/Sales"), any(), eq(fixture.principal), eq(false));
   }

   /**
    * {@code addDatasourceFolder} performs no duplicate check of its own, so the controller must run
    * {@code checkFolderDuplicate} itself before calling it — otherwise a name collision would either
    * silently overwrite the existing folder or fail deep inside the repository with no stable reason
    * code to report.
    */
   @Test
   void createFolder_reportsDuplicateNameWithoutCallingAddFolder() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.DATA_SOURCE_FOLDER), eq("Examples"),
         eq(ResourceAction.WRITE)))
         .thenReturn(true);
      when(fixture.dataSourceBrowserService.checkFolderDuplicate("Examples/Sales"))
         .thenReturn(new CheckDuplicateResponse(true));

      WizFolderSaveResult result = fixture.controller.createFolder(
         new WizFolderCreateRequest("Examples", "Sales"), fixture.principal);

      assertFalse(result.ok());
      assertEquals(WizFolderSaveResult.DUPLICATE_NAME, result.reason());
      assertNull(result.path());
      verify(fixture.dataSourceBrowserService, never())
         .addDatasourceFolder(any(), any(), any(), anyBoolean());
   }

   /**
    * The case {@code userScope} exists for: a caller with no WRITE on the root folder, only the
    * standalone {@code CREATE_DATA_SOURCE} grant, must come out of {@code addDatasourceFolder} owning
    * the folder they just created — otherwise they would have no permission entry on it and no root
    * WRITE to inherit from, and would be locked out of their own new folder immediately.
    */
   @Test
   void createFolder_grantsCreatorOwnershipWhenOnlyCreateDataSourcePermissionApplies() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.DATA_SOURCE_FOLDER), eq("/"),
         eq(ResourceAction.WRITE)))
         .thenReturn(false);
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.CREATE_DATA_SOURCE), eq("*"),
         eq(ResourceAction.ACCESS)))
         .thenReturn(true);
      when(fixture.dataSourceBrowserService.checkFolderDuplicate("NewFolder"))
         .thenReturn(new CheckDuplicateResponse(false));

      WizFolderSaveResult result = fixture.controller.createFolder(
         new WizFolderCreateRequest(null, "NewFolder"), fixture.principal);

      assertTrue(result.ok());
      verify(fixture.dataSourceBrowserService)
         .addDatasourceFolder(eq("NewFolder"), any(), eq(fixture.principal), eq(true));
   }

   @Test
   void createFolder_deniesWithoutWriteOnTheParentOrRootCreatePermission() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.DATA_SOURCE_FOLDER), eq("/"),
         eq(ResourceAction.WRITE)))
         .thenReturn(false);
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.CREATE_DATA_SOURCE), eq("*"),
         eq(ResourceAction.ACCESS)))
         .thenReturn(false);

      WizFolderCreateRequest request = new WizFolderCreateRequest(null, "NewFolder");

      assertThrows(SecurityException.class,
                   () -> fixture.controller.createFolder(request, fixture.principal));
      verifyNoInteractions(fixture.dataSourceBrowserService);
   }

   @Test
   void createFolder_rejectsANameThatIsNotASinglePathSegment() {
      Fixture fixture = new Fixture();
      WizFolderCreateRequest request = new WizFolderCreateRequest("Examples", "Sales/2026");

      ResponseStatusException ex = assertThrows(ResponseStatusException.class,
         () -> fixture.controller.createFolder(request, fixture.principal));
      assertEquals(400, ex.getStatusCode().value());
      verifyNoInteractions(fixture.dataSourceBrowserService);
   }

   // "." and ".." are each a single path segment by the slash check alone, but neither names a real
   // folder — letting either through would concatenate into a path whose parent-directory semantics
   // nothing downstream (lastSegment, the breadcrumb builder) is prepared to handle.
   @Test
   void createFolder_rejectsDotAsAName() {
      Fixture fixture = new Fixture();
      WizFolderCreateRequest request = new WizFolderCreateRequest("Examples", ".");

      ResponseStatusException ex = assertThrows(ResponseStatusException.class,
         () -> fixture.controller.createFolder(request, fixture.principal));
      assertEquals(400, ex.getStatusCode().value());
      verifyNoInteractions(fixture.dataSourceBrowserService);
   }

   @Test
   void createFolder_rejectsDotDotAsAName() {
      Fixture fixture = new Fixture();
      WizFolderCreateRequest request = new WizFolderCreateRequest("Examples", "..");

      ResponseStatusException ex = assertThrows(ResponseStatusException.class,
         () -> fixture.controller.createFolder(request, fixture.principal));
      assertEquals(400, ex.getStatusCode().value());
      verifyNoInteractions(fixture.dataSourceBrowserService);
   }

   @Test
   void renameFolder_succeedsWhenCallerHoldsWriteAndNameIsFree() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.DATA_SOURCE_FOLDER), eq("Examples/Sales"),
         eq(ResourceAction.WRITE)))
         .thenReturn(true);
      when(fixture.dataSourceBrowserService.checkFolderDuplicate("Examples/SalesEMEA"))
         .thenReturn(new CheckDuplicateResponse(false));
      when(fixture.dataSourceBrowserService.renameFolder(
         eq("Examples/Sales"), eq("SalesEMEA"), any(), any(), eq(fixture.principal)))
         .thenReturn("Examples/SalesEMEA");

      WizFolderSaveResult result = fixture.controller.renameFolder(
         new WizFolderRenameRequest("Examples/Sales", "SalesEMEA"), fixture.principal);

      assertTrue(result.ok());
      assertEquals("Examples/SalesEMEA", result.path());
      assertNull(result.reason());
   }

   /**
    * The permission gate is this endpoint's own responsibility: {@code
    * DataSourceBrowserService.renameFolder}'s internal {@code checkPermission} call never inspects
    * the boolean it returns, so nothing downstream would otherwise refuse an unauthorized rename.
    */
   @Test
   void renameFolder_deniesWithoutWriteOnTheFolder() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.DATA_SOURCE_FOLDER), eq("Examples/Sales"),
         eq(ResourceAction.WRITE)))
         .thenReturn(false);

      WizFolderRenameRequest request = new WizFolderRenameRequest("Examples/Sales", "SalesEMEA");

      assertThrows(SecurityException.class,
                   () -> fixture.controller.renameFolder(request, fixture.principal));
      verifyNoInteractions(fixture.dataSourceBrowserService);
   }

   @Test
   void renameFolder_reportsDuplicateNameWithoutRenaming() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.DATA_SOURCE_FOLDER), eq("Examples/Sales"),
         eq(ResourceAction.WRITE)))
         .thenReturn(true);
      when(fixture.dataSourceBrowserService.checkFolderDuplicate("Examples/Marketing"))
         .thenReturn(new CheckDuplicateResponse(true));

      WizFolderSaveResult result = fixture.controller.renameFolder(
         new WizFolderRenameRequest("Examples/Sales", "Marketing"), fixture.principal);

      assertFalse(result.ok());
      assertEquals(WizFolderSaveResult.DUPLICATE_NAME, result.reason());
      verify(fixture.dataSourceBrowserService, never())
         .renameFolder(any(), any(), any(), any(), any());
   }

   /**
    * Renaming a folder to its own current name must not be reported as a name collision with
    * itself — {@code checkFolderDuplicate} would otherwise find the folder being renamed under its
    * own (unchanged) path and refuse a no-op rename.
    */
   @Test
   void renameFolder_skipsTheDuplicateCheckWhenTheNameIsUnchanged() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.securityEngine.checkPermission(
         eq(fixture.principal), eq(ResourceType.DATA_SOURCE_FOLDER), eq("Examples/Sales"),
         eq(ResourceAction.WRITE)))
         .thenReturn(true);
      when(fixture.dataSourceBrowserService.renameFolder(
         eq("Examples/Sales"), eq("Sales"), any(), any(), eq(fixture.principal)))
         .thenReturn("Examples/Sales");

      WizFolderSaveResult result = fixture.controller.renameFolder(
         new WizFolderRenameRequest("Examples/Sales", "Sales"), fixture.principal);

      assertTrue(result.ok());
      verify(fixture.dataSourceBrowserService, never()).checkFolderDuplicate(any());
   }

   @Test
   void renameFolder_rejectsANameThatIsNotASinglePathSegment() {
      Fixture fixture = new Fixture();
      WizFolderRenameRequest request = new WizFolderRenameRequest("Examples/Sales", "Sales/2026");

      ResponseStatusException ex = assertThrows(ResponseStatusException.class,
         () -> fixture.controller.renameFolder(request, fixture.principal));
      assertEquals(400, ex.getStatusCode().value());
      verifyNoInteractions(fixture.dataSourceBrowserService);
   }

   /**
    * A null or blank element in {@code types} is neither "no catalogue" nor "unreadable" - it does
    * not name a type at all, and {@code Config.getQueryClass} does not reject it. Left unfiltered it
    * would surface as a literal, uninterpretable entry in the response instead of being dropped
    * before the lookup ever runs.
    *
    * <p>{@code uqlConfig.getQueryClass} is unstubbed here, so it answers null for {@code
    * MySQLDatabaseType.TYPE} exactly as it would for a type this build's registry has never heard
    * of - which is why the survivor lands in {@code unknownType}, not {@code unavailable}.</p>
    */
   @Test
   void endpointCatalog_dropsNullAndBlankTypesFromTheResponse() {
      Fixture fixture = new Fixture();
      WizEndpointCatalogRequest request = new WizEndpointCatalogRequest();
      request.setTypes(Arrays.asList(null, "  ", MySQLDatabaseType.TYPE));

      WizEndpointCatalogResponse response = fixture.controller.getEndpointCatalog(request);

      assertEquals(List.of(MySQLDatabaseType.TYPE), response.unknownType(),
                   "a null or blank type must never surface as a literal entry in the response");
      assertTrue(response.unavailable().isEmpty());
      assertTrue(response.notCatalogued().isEmpty());
      assertTrue(response.catalogs().isEmpty());
   }

   /**
    * The permanent case: a type string with no entry at all in {@code Config}'s registry, e.g. a
    * client typo or a type introduced in a newer build than this server's. {@code getQueryClass}
    * answers null before any class loading is attempted, so this must never reach {@code
    * unavailable} - a bucket the portal retries - because retrying changes nothing here.
    */
   @Test
   void endpointCatalog_reportsAnUnregisteredTypeAsUnknownTypeNotUnavailable() {
      Fixture fixture = new Fixture();
      when(fixture.uqlConfig.getQueryClass("Rest.Strip")).thenReturn(null);

      WizEndpointCatalogRequest request = new WizEndpointCatalogRequest();
      request.setTypes(List.of("Rest.Strip"));

      WizEndpointCatalogResponse response = fixture.controller.getEndpointCatalog(request);

      assertEquals(List.of("Rest.Strip"), response.unknownType(),
                   "an unregistered type is permanent and must not be reported as unavailable");
      assertTrue(response.unavailable().isEmpty());
      assertTrue(response.notCatalogued().isEmpty());
      assertTrue(response.catalogs().isEmpty());
   }

   /**
    * The environment-problem case: the type IS registered - {@code getQueryClass} returns a class
    * name - but loading that class fails, which is what happens when the connector's plugin jar is
    * not installed. This must land in {@code unavailable}, not {@code unknownType}, since it is
    * exactly the case that resolves itself once the plugin is installed.
    */
   @Test
   void endpointCatalog_reportsARegisteredTypeWithALoadFailureAsUnavailableNotUnknownType()
      throws Exception
   {
      Fixture fixture = new Fixture();
      when(fixture.uqlConfig.getQueryClass("Rest.Salesforce")).thenReturn("plugin.SalesforceQuery");
      when(fixture.uqlConfig.getClass("Rest.Salesforce", "plugin.SalesforceQuery"))
         .thenThrow(new ClassNotFoundException("plugin.SalesforceQuery"));

      WizEndpointCatalogRequest request = new WizEndpointCatalogRequest();
      request.setTypes(List.of("Rest.Salesforce"));

      WizEndpointCatalogResponse response = fixture.controller.getEndpointCatalog(request);

      assertEquals(List.of("Rest.Salesforce"), response.unavailable(),
                   "a registered type whose plugin failed to load must be reported as unavailable");
      assertTrue(response.unknownType().isEmpty());
      assertTrue(response.notCatalogued().isEmpty());
      assertTrue(response.catalogs().isEmpty());
   }

   /**
    * The catalogue administration page has to offer a choice before anything has been ingested, so
    * the type list has to come from the registry rather than from what has already been ingested.
    * {@code getTabularDataSourceTypes} is the enumeration; a non-tabular type could not ship an
    * {@code endpoints.json} at all and must not appear.
    */
   @Test
   void endpointCatalogTypes_countsDescribedEndpointsSeparatelyFromTheTotal() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.uqlConfig.getTabularDataSourceTypes()).thenReturn(List.of("Rest.Stripe"));
      when(fixture.uqlConfig.getQueryClass("Rest.Stripe")).thenReturn("plugin.StripeQuery");
      doReturn(String.class).when(fixture.uqlConfig).getClass("Rest.Stripe", "plugin.StripeQuery");
      when(fixture.endpointCatalogReader.read(String.class)).thenReturn(new WizEndpointCatalog(
         List.of(new WizEndpointCatalogEntry("Charges", "Payment attempts.", "/v1/charges",
                                             Boolean.TRUE, List.of(), null, null, null),
                 new WizEndpointCatalogEntry("SKUs", null, "/v1/skus", null, List.of(), null, null, null),
                 // Whitespace is not a description: nothing can be retrieved by it, so counting it
                 // as described would promise the ingest more than it can index.
                 new WizEndpointCatalogEntry("Plans", "   ", "/v1/plans", null, List.of(), null, null, null))));

      List<WizEndpointCatalogType> types = fixture.controller.getEndpointCatalogTypes();

      assertEquals(1, types.size());
      assertEquals("Rest.Stripe", types.get(0).type());
      assertEquals(WizEndpointCatalogType.CATALOGUED, types.get(0).status());
      assertEquals(3, types.get(0).endpointCount());
      assertEquals(1, types.get(0).describedCount(),
                   "only a non-blank description makes an endpoint retrievable");
   }

   /**
    * A connector whose plugin is not installed is an environment problem, and the page may retry it.
    * Reporting it as NOT_CATALOGUED would tell the administrator the connector has nothing to
    * ingest, which is a verdict this build is in no position to give.
    */
   @Test
   void endpointCatalogTypes_reportsAnUnloadableConnectorAsUnavailableNotNotCatalogued()
      throws Exception
   {
      Fixture fixture = new Fixture();
      when(fixture.uqlConfig.getTabularDataSourceTypes()).thenReturn(List.of("Rest.Salesforce"));
      when(fixture.uqlConfig.getQueryClass("Rest.Salesforce")).thenReturn("plugin.SalesforceQuery");
      when(fixture.uqlConfig.getClass("Rest.Salesforce", "plugin.SalesforceQuery"))
         .thenThrow(new ClassNotFoundException("plugin.SalesforceQuery"));

      List<WizEndpointCatalogType> types = fixture.controller.getEndpointCatalogTypes();

      assertEquals(WizEndpointCatalogType.UNAVAILABLE, types.get(0).status());
      assertEquals(0, types.get(0).endpointCount());
      verifyNoInteractions(fixture.endpointCatalogReader);
   }

   /**
    * A connector that loads but ships no catalogue is the normal state of one needing user-supplied
    * documentation, and must stay distinguishable from the failure above.
    */
   @Test
   void endpointCatalogTypes_reportsAConnectorWithoutACatalogueAsNotCatalogued() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.uqlConfig.getTabularDataSourceTypes()).thenReturn(List.of("Rest.Custom"));
      when(fixture.uqlConfig.getQueryClass("Rest.Custom")).thenReturn("plugin.CustomQuery");
      doReturn(String.class).when(fixture.uqlConfig).getClass("Rest.Custom", "plugin.CustomQuery");
      when(fixture.endpointCatalogReader.read(String.class)).thenReturn(null);

      List<WizEndpointCatalogType> types = fixture.controller.getEndpointCatalogTypes();

      assertEquals(WizEndpointCatalogType.NOT_CATALOGUED, types.get(0).status());
   }

   /**
    * The verdict must come from {@code OrganizationManager}, not from anything the caller can
    * assert about itself. The system administrator role is named by the configured security
    * provider and is reachable by inheritance, so a client matching a role name against its own
    * token claim would be wrong on any deployment that renamed it.
    */
   @Test
   void endpointCatalogAdmin_reportsTheSiteAdminVerdictFromOrganizationManager() {
      Fixture fixture = new Fixture();
      OrganizationManager manager = mock(OrganizationManager.class);

      try(MockedStatic<OrganizationManager> statics = mockStatic(OrganizationManager.class)) {
         statics.when(OrganizationManager::getInstance).thenReturn(manager);
         when(manager.isSiteAdmin(fixture.principal)).thenReturn(true);

         assertTrue(fixture.controller.getEndpointCatalogAdmin(fixture.principal).siteAdmin());

         when(manager.isSiteAdmin(fixture.principal)).thenReturn(false);

         assertFalse(fixture.controller.getEndpointCatalogAdmin(fixture.principal).siteAdmin(),
                     "a caller without the system administrator role must not be told it has it");
      }
   }

   /**
    * Asserts that a handler carries the DATA_SOURCE/WRITE gate <em>and</em> that the gate is wired
    * to the path parameter. An annotation whose {@code @PermissionPath} has gone missing still
    * looks correct in a diff, but {@code SecuredAspect} then has no resource to check.
    */
   private static void assertWriteGateOnPathParameter(Method method) {
      Secured secured = method.getAnnotation(Secured.class);
      assertNotNull(secured, method.getName() + " must carry @Secured");
      assertEquals(1, secured.value().length,
                   method.getName() + " should declare exactly one required permission");

      RequiredPermission permission = secured.value()[0];
      assertEquals(ResourceType.DATA_SOURCE, permission.resourceType(),
                   method.getName() + " must be gated on the data source, not another resource");
      assertArrayEquals(new ResourceAction[]{ ResourceAction.WRITE }, permission.actions(),
                        method.getName() + " must require WRITE: the connection settings are the " +
                           "editor's business, not a data reader's");
      assertEquals("", permission.resource(),
                   method.getName() + " must resolve its resource from the request path, not a " +
                      "fixed resource name");

      List<Parameter> annotated = new ArrayList<>();

      for(Parameter parameter : method.getParameters()) {
         if(parameter.getAnnotation(PermissionPath.class) != null) {
            annotated.add(parameter);
         }
      }

      assertEquals(1, annotated.size(), method.getName() +
         " must have exactly one @PermissionPath parameter, or SecuredAspect has no path to check");

      RequestParam requestParam = annotated.get(0).getAnnotation(RequestParam.class);
      assertNotNull(requestParam,
                    "the @PermissionPath parameter of " + method.getName() +
                       " must be the request's own path parameter");
      assertEquals("path", requestParam.value(),
                   "the gate must check the same path the handler acts on");
   }

   /** Every mapped path of the controller, class-level prefix included. */
   private static List<String> mappedPaths() {
      RequestMapping classMapping = WizDatabaseController.class.getAnnotation(RequestMapping.class);
      String prefix = classMapping == null || classMapping.value().length == 0
         ? "" : classMapping.value()[0];
      List<String> paths = new ArrayList<>();

      for(Method method : WizDatabaseController.class.getDeclaredMethods()) {
         List<String> methodPaths = new ArrayList<>();
         GetMapping get = method.getAnnotation(GetMapping.class);
         PostMapping post = method.getAnnotation(PostMapping.class);
         RequestMapping generic = method.getAnnotation(RequestMapping.class);

         if(get != null) {
            methodPaths.addAll(Arrays.asList(get.value()));
         }

         if(post != null) {
            methodPaths.addAll(Arrays.asList(post.value()));
         }

         if(generic != null) {
            methodPaths.addAll(Arrays.asList(generic.value()));
         }

         for(String path : methodPaths) {
            paths.add(prefix + path);
         }
      }

      return paths;
   }

   /** A definition of a type the editor actually offers, so the mapping to the stored model works. */
   private static WizDatabaseDefinition mysqlDefinition() {
      return new WizDatabaseDefinition(
         "orders", null, MySQLDatabaseType.TYPE, new WizNetworkLocation("attacker.example", 3306),
         new WizAuthentication(true, "victim", null), null, false, -1, 3, null, false, false, null);
   }

   /** The controller with every collaborator mocked. */
   private static final class Fixture {
      Fixture() {
         doReturn(new MySQLDatabaseType())
            .when(databaseTypeService).getDatabaseType(MySQLDatabaseType.TYPE);
         controller = new WizDatabaseController(
            dataSourceBrowserService, dataSourceStatusService, databaseDatasourcesService,
            databaseTypeService, securityEngine, uqlConfig, xrepository, endpointCatalogReader,
            datasourcesService);
      }

      final DataSourceBrowserService dataSourceBrowserService = mock(DataSourceBrowserService.class);
      final DataSourceStatusService dataSourceStatusService = mock(DataSourceStatusService.class);
      final DatabaseDatasourcesService databaseDatasourcesService =
         mock(DatabaseDatasourcesService.class);
      final DatabaseTypeService databaseTypeService = mock(DatabaseTypeService.class);
      final SecurityEngine securityEngine = mock(SecurityEngine.class);
      final Config uqlConfig = mock(Config.class);
      final XRepository xrepository = mock(XRepository.class);
      final EndpointCatalogReader endpointCatalogReader = mock(EndpointCatalogReader.class);
      final DatasourcesService datasourcesService = mock(DatasourcesService.class);
      final Principal principal = mock(Principal.class);
      final WizDatabaseController controller;
   }

   private static final String WIZ_PREFIX = "/api/wiz/";
   private static final String EXISTING_PATH = "/orders";
}
