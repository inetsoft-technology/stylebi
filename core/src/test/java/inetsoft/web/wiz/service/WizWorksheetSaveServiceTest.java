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
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.SecurityException;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AssetContent;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetPermissionException;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.Worksheet;
import inetsoft.uql.viewsheet.internal.WizUtil;
import inetsoft.util.Catalog;
import inetsoft.web.wiz.model.WizWorksheetSaveResult;
import inetsoft.web.wiz.request.WizWorksheetSaveRequest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83843: {@link WizWorksheetSaveService} copies a whole worksheet to a caller-chosen name and
 * folder in the global tree, outside the folders Wiz manages, checking the real user's READ on the
 * source and WRITE on the target.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WizWorksheetSaveServiceTest {
   @Test
   void rejectsMissingIdentifierOrName() {
      AssetRepository repo = mock(AssetRepository.class);
      WizWorksheetSaveService service = service(repo, mock(ViewsheetService.class), true);

      assertThrows(IllegalArgumentException.class, () -> service.saveWorksheet(
         new WizWorksheetSaveRequest(null, "My WS", null), principal()));
      assertThrows(IllegalArgumentException.class, () -> service.saveWorksheet(
         new WizWorksheetSaveRequest(SOURCE.toIdentifier(), "  ", null), principal()));
      verifyNoInteractions(repo);
   }

   @Test
   void rejectsNamesWithBannedCharacters() {
      AssetRepository repo = mock(AssetRepository.class);
      WizWorksheetSaveService service = service(repo, mock(ViewsheetService.class), true);

      for(String name : List.of("a/b", "a^b", "a~b", "..")) {
         assertThrows(IllegalArgumentException.class, () -> service.saveWorksheet(
            new WizWorksheetSaveRequest(SOURCE.toIdentifier(), name, null), principal()), name);
      }

      verifyNoInteractions(repo);
   }

   @Test
   void refusesFoldersWizManages() {
      AssetRepository repo = mock(AssetRepository.class);
      WizWorksheetSaveService service = service(repo, mock(ViewsheetService.class), true);

      for(String folder : List.of(
         GenerateWsService.WORKSHEET_COMPONENTS_FOLDER_PATH,
         GenerateWsService.WORKSHEET_COMPONENTS_FOLDER_PATH + "/Q3",
         WizUtil.SESSION_WORKSHEET_FOLDER + "/x",
         "/" + WizUtil.SESSION_VISUALIZATION_FOLDER,
         WizVisualizationService.VISUALIZATION_COMPONENTS_FOLDER_PATH,
         WizUtil.SESSION_SAVED_SUBFOLDER))
      {
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> service.saveWorksheet(
               new WizWorksheetSaveRequest(SOURCE.toIdentifier(), "My WS", folder), principal()),
            folder);
         assertTrue(e.getMessage().contains("manages"), e.getMessage());
      }

      verifyNoInteractions(repo);
   }

   @Test
   void rejectsANonWorksheetIdentifier() {
      AssetRepository repo = mock(AssetRepository.class);
      AssetEntry vs = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "src/vs1", null);

      assertThrows(IllegalArgumentException.class,
                   () -> service(repo, mock(ViewsheetService.class), true).saveWorksheet(
                      new WizWorksheetSaveRequest(vs.toIdentifier(), "My WS", null), principal()));
      verifyNoInteractions(repo);
   }

   @Test
   void refusesWithoutTheDataWorksheetAction() {
      AssetRepository repo = mock(AssetRepository.class);

      SecurityException e = assertThrows(SecurityException.class,
         () -> service(repo, mock(ViewsheetService.class), false).saveWorksheet(
            new WizWorksheetSaveRequest(SOURCE.toIdentifier(), "My WS", null), principal()));

      assertEquals(Catalog.getCatalog().getString("composer.authorization.permissionDenied"),
                   e.getMessage());
      verifyNoInteractions(repo);
   }

   @Test
   void refusesASourceTheUserCannotRead() throws Exception {
      AssetRepository repo = repo(Set.of(SOURCE.getPath()));
      ViewsheetService vss = mock(ViewsheetService.class);
      doThrow(new AssetPermissionException("denied", ResourceAction.READ, SOURCE))
         .when(repo).checkAssetPermission(any(Principal.class), argThat(e -> e != null &&
            SOURCE.getPath().equals(e.getPath())), eq(ResourceAction.READ));

      SecurityException e = assertThrows(SecurityException.class,
         () -> service(repo, vss, true).saveWorksheet(
            new WizWorksheetSaveRequest(SOURCE.toIdentifier(), "My WS", "Reports"), principal()));

      assertInstanceOf(AssetPermissionException.class, e.getCause());
      verify(repo, never()).getSheet(any(), any(), anyBoolean(), any());
      verifyNoInteractions(vss);
   }

   @Test
   void refusesASourceFromAnotherOrganizationAsNotFound() {
      AssetRepository repo = repo(Set.of(SOURCE.getPath()));
      ViewsheetService vss = mock(ViewsheetService.class);
      AssetEntry foreign = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, SOURCE.getPath(), null,
         "other-org");

      assertThrows(WizWorksheetSaveService.SourceNotFoundException.class,
                   () -> service(repo, vss, true).saveWorksheet(
                      new WizWorksheetSaveRequest(foreign.toIdentifier(), "My WS", null),
                      principal()));

      // refused before the source is even looked up, so its existence is not disclosed
      verifyNoInteractions(repo);
      verifyNoInteractions(vss);
   }

   @Test
   void writesTheCopyAndItsFoldersInTheCallersOrganization() throws Exception {
      AssetEntry source = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, "src/ws", null, "org-a");
      AssetRepository repo = repo(Set.of(source.getPath()));
      when(repo.getSheet(any(), any(), eq(false), eq(AssetContent.ALL))).thenReturn(new Worksheet());
      ViewsheetService vss = mock(ViewsheetService.class);
      Principal principal = mock(Principal.class);
      when(principal.getName()).thenReturn("bob~;~org-a");

      WizWorksheetSaveResult result = service(repo, vss, true).saveWorksheet(
         new WizWorksheetSaveRequest(source.toIdentifier(), "My WS", "New"), principal);

      ArgumentCaptor<AssetEntry> entry = ArgumentCaptor.forClass(AssetEntry.class);
      verify(vss).setWorksheet(any(), entry.capture(), eq(principal), eq(true), eq(true));
      assertEquals("org-a", entry.getValue().getOrgID());
      assertTrue(result.identifier().endsWith("^org-a"), result.identifier());
      verify(repo).addFolder(argThat(e -> "New".equals(e.getPath()) &&
         "org-a".equals(e.getOrgID())), eq(principal));
   }

   @Test
   void reportsAnUnknownSourceAsNotFound() {
      AssetRepository repo = repo(Set.of());

      assertThrows(WizWorksheetSaveService.SourceNotFoundException.class,
                   () -> service(repo, mock(ViewsheetService.class), true).saveWorksheet(
                      new WizWorksheetSaveRequest(SOURCE.toIdentifier(), "My WS", null), principal()));
   }

   @Test
   void savesAWholeCopyAndCreatesMissingFolders() throws Exception {
      AssetRepository repo = repo(Set.of(SOURCE.getPath(), "Sales"));
      Worksheet source = new Worksheet();
      when(repo.getSheet(argThat(e -> e != null && SOURCE.getPath().equals(e.getPath())),
                         any(), eq(false), eq(AssetContent.ALL))).thenReturn(source);
      ViewsheetService vss = mock(ViewsheetService.class);
      Principal principal = principal();

      WizWorksheetSaveResult result = service(repo, vss, true).saveWorksheet(
         new WizWorksheetSaveRequest(SOURCE.toIdentifier(), " My WS ", "/Sales/Q3/"), principal);

      assertEquals("Sales/Q3/My WS", result.path());
      assertEquals("My WS", result.label());
      assertEquals("Sales/Q3", result.folderPath());
      assertTrue(result.folderCreated());
      assertNull(result.renamedFrom());

      ArgumentCaptor<Worksheet> ws = ArgumentCaptor.forClass(Worksheet.class);
      ArgumentCaptor<AssetEntry> entry = ArgumentCaptor.forClass(AssetEntry.class);
      verify(vss).setWorksheet(ws.capture(), entry.capture(), eq(principal), eq(true), eq(true));
      assertNotSame(source, ws.getValue());
      assertEquals(AssetRepository.GLOBAL_SCOPE, entry.getValue().getScope());
      assertTrue(entry.getValue().isWorksheet());
      assertEquals("Sales/Q3/My WS", entry.getValue().getPath());
      assertEquals("My WS", entry.getValue().getAlias());
      assertEquals(entry.getValue().toIdentifier(), result.identifier());

      // WRITE on the nearest stored ancestor ("Q3" is missing), and only the missing folder made
      verify(repo).checkAssetPermission(eq(principal), argThat(e -> e != null &&
         "Sales".equals(e.getPath())), eq(ResourceAction.WRITE));
      verify(repo).addFolder(argThat(e -> "Sales/Q3".equals(e.getPath())), eq(principal));
      verify(repo, never()).addFolder(argThat(e -> "Sales".equals(e.getPath())), any());
   }

   @Test
   void suffixesATakenName() throws Exception {
      AssetRepository repo = repo(Set.of(SOURCE.getPath(), "Reports", "Reports/My WS",
                                         "Reports/My WS1"));
      when(repo.getSheet(any(), any(), eq(false), eq(AssetContent.ALL))).thenReturn(new Worksheet());

      WizWorksheetSaveResult result = service(repo, mock(ViewsheetService.class), true)
         .saveWorksheet(new WizWorksheetSaveRequest(SOURCE.toIdentifier(), "My WS", "Reports"),
                        principal());

      assertEquals("Reports/My WS2", result.path());
      assertEquals("My WS2", result.label());
      assertEquals("My WS", result.renamedFrom());
      assertFalse(result.folderCreated());
   }

   @Test
   void savesAtTheRootWhenNoFolderIsGiven() throws Exception {
      AssetRepository repo = repo(Set.of(SOURCE.getPath()));
      when(repo.getSheet(any(), any(), eq(false), eq(AssetContent.ALL))).thenReturn(new Worksheet());

      WizWorksheetSaveResult result = service(repo, mock(ViewsheetService.class), true)
         .saveWorksheet(new WizWorksheetSaveRequest(SOURCE.toIdentifier(), "My WS", "/"),
                        principal());

      assertEquals("My WS", result.path());
      assertEquals("", result.folderPath());
      assertFalse(result.folderCreated());
      verify(repo, never()).addFolder(any(), any());
      verify(repo).checkAssetPermission(any(Principal.class), argThat(e -> e != null && e.isRoot()),
                                        eq(ResourceAction.WRITE));
   }

   @Test
   void refusesATargetFolderTheUserCannotWrite() throws Exception {
      AssetRepository repo = repo(Set.of(SOURCE.getPath(), "Reports"));
      when(repo.getSheet(any(), any(), eq(false), eq(AssetContent.ALL))).thenReturn(new Worksheet());
      AssetEntry reports = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER, "Reports", null);
      doThrow(new AssetPermissionException("denied", ResourceAction.WRITE, reports))
         .when(repo).checkAssetPermission(any(Principal.class), any(AssetEntry.class),
                                          eq(ResourceAction.WRITE));
      ViewsheetService vss = mock(ViewsheetService.class);

      assertThrows(SecurityException.class,
                   () -> service(repo, vss, true).saveWorksheet(
                      new WizWorksheetSaveRequest(SOURCE.toIdentifier(), "My WS", "Reports/New"),
                      principal()));

      verify(repo, never()).addFolder(any(), any());
      verifyNoInteractions(vss);
   }

   private static AssetRepository repo(Set<String> stored) {
      Set<String> paths = new HashSet<>(stored);
      AssetRepository repo = mock(AssetRepository.class);

      try {
         when(repo.containsEntry(any(AssetEntry.class))).thenAnswer(
            inv -> paths.contains(((AssetEntry) inv.getArgument(0)).getPath()));
      }
      catch(Exception e) {
         throw new IllegalStateException(e);
      }

      return repo;
   }

   private static WizWorksheetSaveService service(AssetRepository repo, ViewsheetService vss,
                                                  boolean worksheetAction)
   {
      SecurityEngine engine = mock(SecurityEngine.class);

      try {
         when(engine.checkPermission(any(), eq(ResourceType.WORKSHEET), eq("*"),
                                     eq(ResourceAction.ACCESS))).thenReturn(worksheetAction);
      }
      catch(Exception e) {
         throw new IllegalStateException(e);
      }

      return new WizWorksheetSaveService(vss, repo, engine);
   }

   private static Principal principal() {
      Principal principal = mock(Principal.class);
      when(principal.getName()).thenReturn("alice~;~host-org");
      return principal;
   }

   private static final AssetEntry SOURCE = new AssetEntry(
      AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
      WizUtil.SESSION_WORKSHEET_FOLDER + "/source-ws", null, "host-org");
}
