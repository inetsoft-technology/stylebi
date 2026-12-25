/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.web.admin.sheet.ws;

import inetsoft.sree.PropertiesEngine;
import inetsoft.sree.security.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.util.XSessionService;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.admin.content.repository.RepletRegistryService;
import inetsoft.web.admin.sheet.SheetList;
import inetsoft.web.security.auth.MissingResourceException;
import inetsoft.web.security.auth.ResourceExistsException;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.context.support.StaticApplicationContext;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Covers the worksheet management logic that was extracted out of the enterprise
 * {@code WorksheetApiService} so it can also be used, org-agnostically, by the community
 * admin-ai plugin.
 */
@Tag("core")
class WorksheetServiceTest {
   @BeforeEach
   void setUp() {
      assetRepository = mock(AssetRepository.class);
      repletRegistryService = mock(RepletRegistryService.class);
      orgManager = mock(OrganizationManager.class);
      orgManagerStatic = mockStatic(OrganizationManager.class);
      orgManagerStatic.when(OrganizationManager::getInstance).thenReturn(orgManager);

      // SRPrincipal's constructor calls XSessionService.getService().createSessionID(), which
      // otherwise requires a real Spring bean.
      xSessionServiceStatic = mockStatic(XSessionService.class);
      xSessionServiceStatic.when(XSessionService::getService).thenReturn(mock(XSessionService.class));

      // ActionRecord (renameWorksheet) resolves the host name and security state through
      // Spring, which otherwise requires a real application context.
      context = new StaticApplicationContext();
      context.getBeanFactory().registerSingleton("propertiesEngine", mock(PropertiesEngine.class));
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.getSecurityProvider()).thenReturn(mock(SecurityProvider.class));
      context.getBeanFactory().registerSingleton("securityEngine", securityEngine);
      context.refresh();
      ConfigurationContext.getContext().setApplicationContext(context);

      service = new WorksheetService(assetRepository, repletRegistryService);
   }

   @AfterEach
   void tearDown() {
      orgManagerStatic.close();
      xSessionServiceStatic.close();

      if(context != null) {
         context.close();
      }

      ConfigurationContext.getContext().setApplicationContext(null);
   }

   @Test
   void getWorksheetsReturnsEmptyListWhenNoEntries() throws Exception {
      SRPrincipal principal = createPrincipal("user1", "host-org");
      when(assetRepository.getAllEntries(
         any(AssetEntry.class), any(Principal.class), any(ResourceAction.class),
         any(AssetEntry.Selector.class)))
         .thenReturn(new AssetEntry[0]);

      SheetList list = service.getWorksheets(principal);

      assertNotNull(list.getSheets());
      assertTrue(list.getSheets().isEmpty());
   }

   @Test
   void getWorksheetSettingsMetadataThrowsWhenAssetMissing() throws Exception {
      SRPrincipal principal = createPrincipal("user1", "host-org");
      String identifier = "1^2^__NULL__^/some/worksheet^host-org";
      when(assetRepository.getAssetEntry(any(AssetEntry.class))).thenReturn(null);

      assertThrows(MissingResourceException.class, () ->
         service.getWorksheetSettingsMetadata(identifier, principal));
   }

   // Bug #79257: renaming through the service built a bare target entry, so the alias and the
   // "description" property of the sheet were silently reset.
   @Test
   void renameWorksheetKeepsAliasAndDescription() throws Exception {
      SRPrincipal principal = createPrincipal("user1", "host-org");
      AssetEntry oldEntry = stubStoredEntry("AliasX", "DescX", "original");

      service.renameWorksheet(oldEntry.toIdentifier(), "renamed", true, null, principal);

      AssetEntry newEntry = captureRenamedEntry();
      assertEquals("AliasX", newEntry.getAlias());
      assertEquals("DescX", newEntry.getProperty("description"));
   }

   @Test
   void renameWorksheetWithBlankAliasLeavesAliasEmpty() throws Exception {
      SRPrincipal principal = createPrincipal("user1", "host-org");
      AssetEntry oldEntry = stubStoredEntry("  ", "DescX", "original");

      service.renameWorksheet(oldEntry.toIdentifier(), "renamed", true, null, principal);

      AssetEntry newEntry = captureRenamedEntry();
      assertNull(newEntry.getAlias());
      assertEquals("DescX", newEntry.getProperty("description"));
   }

   // The rename rollback calls renameWorksheet again with the original path, so it restores
   // alias and description through the same carry-over.
   @Test
   void renameWorksheetBackKeepsAliasAndDescription() throws Exception {
      SRPrincipal principal = createPrincipal("user1", "host-org");
      AssetEntry renamed = stubStoredEntry("AliasX", "DescX", "renamed");

      service.renameWorksheet(renamed.toIdentifier(), "original", true, null, principal);

      AssetEntry back = captureRenamedEntry();
      assertEquals("original", back.getPath());
      assertEquals("AliasX", back.getAlias());
      assertEquals("DescX", back.getProperty("description"));
   }

   // Bug #79898: changeSheet() silently overwrites whatever sits at the destination, so the
   // service must refuse a rename onto an occupied path before calling it.
   @Test
   void renameWorksheetOntoExistingPathIsRefusedAndDoesNotOverwrite() throws Exception {
      SRPrincipal principal = createPrincipal("user1", "host-org");
      AssetEntry oldEntry = stubStoredEntry("AliasX", "DescX", "original");
      when(assetRepository.containsEntry(argThat(e -> e != null && e.getType() == AssetEntry.Type.WORKSHEET
         && "taken".equals(e.getPath()) && "host-org".equals(e.getOrgID())))).thenReturn(true);

      assertThrows(ResourceExistsException.class, () ->
         service.renameWorksheet(oldEntry.toIdentifier(), "taken", true, null, principal));
      verify(assetRepository, never()).changeSheet(
         any(AssetEntry.class), any(AssetEntry.class), any(Principal.class), anyBoolean(),
         anyBoolean(), anyBoolean());
   }

   @Test
   void renameWorksheetOntoAFolderPathIsRefused() throws Exception {
      SRPrincipal principal = createPrincipal("user1", "host-org");
      AssetEntry oldEntry = stubStoredEntry("AliasX", "DescX", "original");
      when(assetRepository.containsEntry(argThat(e -> e != null && e.getType() == AssetEntry.Type.FOLDER
         && "taken".equals(e.getPath())))).thenReturn(true);

      assertTrue(service.isRenameTargetTaken(oldEntry.toIdentifier(), "taken", true, null, principal));
   }

   @Test
   void renameWorksheetProbeUsesTheSourceOrganizationNotTheCallers() throws Exception {
      SRPrincipal principal = createPrincipal("user1", "host-org");
      AssetEntry oldEntry = AssetEntry.createAssetEntry(
         "1^2^__NULL__^original^other-org");
      when(assetRepository.getAssetEntry(any(AssetEntry.class))).thenReturn(oldEntry);
      when(assetRepository.containsEntry(argThat(e -> e != null && "taken".equals(e.getPath())
         && "other-org".equals(e.getOrgID())))).thenReturn(true);

      assertTrue(service.isRenameTargetTaken(oldEntry.toIdentifier(), "taken", true, null, principal));
   }

   @Test
   void renameWorksheetToItsOwnCurrentPathIsNotACollision() throws Exception {
      SRPrincipal principal = createPrincipal("user1", "host-org");
      AssetEntry oldEntry = stubStoredEntry("AliasX", "DescX", "original");
      when(assetRepository.containsEntry(any(AssetEntry.class))).thenReturn(true);

      assertFalse(service.isRenameTargetTaken(oldEntry.toIdentifier(), "original", true, null, principal));
      service.renameWorksheet(oldEntry.toIdentifier(), "original", true, null, principal);
      verify(assetRepository).changeSheet(
         any(AssetEntry.class), any(AssetEntry.class), any(Principal.class), eq(true), eq(true),
         eq(false));
   }

   // Bug #79898: the probe must look in the owner's user scope, not the global one.
   @Test
   void renameWorksheetOntoExistingPathInUserScopeIsRefused() throws Exception {
      SRPrincipal principal = createPrincipal("user1", "host-org");
      IdentityID owner = new IdentityID("bob", "host-org");
      AssetEntry oldEntry = new AssetEntry(
         AssetRepository.USER_SCOPE, AssetEntry.Type.WORKSHEET, "original", owner, "host-org");
      when(assetRepository.getAssetEntry(any(AssetEntry.class))).thenReturn(oldEntry);
      when(assetRepository.containsEntry(argThat(e -> e != null && e.getType() == AssetEntry.Type.WORKSHEET
         && e.getScope() == AssetRepository.USER_SCOPE && owner.equals(e.getUser())
         && "taken".equals(e.getPath())))).thenReturn(true);

      assertTrue(service.isRenameTargetTaken(
         oldEntry.toIdentifier(), "taken", false, owner, principal));
      assertThrows(ResourceExistsException.class, () ->
         service.renameWorksheet(oldEntry.toIdentifier(), "taken", false, owner, principal));
      verify(assetRepository, never()).changeSheet(
         any(AssetEntry.class), any(AssetEntry.class), any(Principal.class), anyBoolean(),
         anyBoolean(), anyBoolean());
      // a global-scope sheet at the same path is a different namespace
      assertFalse(service.isRenameTargetTaken(
         oldEntry.toIdentifier(), "free", false, owner, principal));
   }

   private AssetEntry stubStoredEntry(String alias, String description, String path)
      throws Exception
   {
      AssetEntry requested = AssetEntry.createAssetEntry(
         "1^2^__NULL__^" + path + "^host-org");
      AssetEntry stored = AssetEntry.createAssetEntry(requested.toIdentifier());
      stored.setAlias(alias);
      stored.setProperty("description", description);
      when(assetRepository.getAssetEntry(any(AssetEntry.class))).thenReturn(stored);
      return requested;
   }

   private AssetEntry captureRenamedEntry() throws Exception {
      ArgumentCaptor<AssetEntry> captor = ArgumentCaptor.forClass(AssetEntry.class);
      verify(assetRepository).changeSheet(
         any(AssetEntry.class), captor.capture(), any(Principal.class), eq(true), eq(true),
         eq(false));
      return captor.getValue();
   }

   // Bug #83295: the audit Object Name must be the Data Worksheet/<path> form Composer writes, not the
   // bare entry name, so Modification History filters and per-sheet history line up.
   @Test
   void renameWorksheetAuditsTheWorksheetQualifiedObjectName() throws Exception {
      SRPrincipal principal = createPrincipal("user1", "host-org");
      AssetEntry oldEntry = stubStoredEntry("AliasX", "DescX", "original");
      Audit auditInstance = mock(Audit.class);

      try(MockedStatic<Audit> audit = mockStatic(Audit.class)) {
         audit.when(Audit::getInstance).thenReturn(auditInstance);
         service.renameWorksheet(oldEntry.toIdentifier(), "renamed", true, null, principal);
      }

      ArgumentCaptor<ActionRecord> captor = ArgumentCaptor.forClass(ActionRecord.class);
      verify(auditInstance).auditAction(captor.capture(), eq(principal));
      assertEquals("Data Worksheet/original", captor.getValue().getObjectName());
      assertEquals("Target Entry: Data Worksheet/renamed", captor.getValue().getActionError());
   }

   private static SRPrincipal createPrincipal(String name, String orgId) {
      return new SRPrincipal(
         new IdentityID(name, orgId), new IdentityID[0], new String[0], orgId, 1L);
   }

   private AssetRepository assetRepository;
   private RepletRegistryService repletRegistryService;
   private OrganizationManager orgManager;
   private MockedStatic<OrganizationManager> orgManagerStatic;
   private MockedStatic<XSessionService> xSessionServiceStatic;
   private StaticApplicationContext context;
   private WorksheetService service;
}
