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
package inetsoft.web.composer.vs.dialog;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.security.IdentityID;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.AutoSaveUtils;
import inetsoft.web.composer.model.vs.SaveViewsheetDialogModel;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import inetsoft.web.wiz.service.WizViewsheetServiceProxy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The Modification History create row written by the Save dialog names the new dashboard from the
 * viewsheet entry being created, not from the parent the client sent. Bug #83700.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome()
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@Tag("core")
public class SaveViewsheetDialogServiceAuditTest {
   @BeforeEach
   public void setup() throws Exception {
      service = new SaveViewsheetDialogService(
         coreLifecycleService, assetRepository, viewsheetService, viewsheetSettingsService,
         wizViewsheetServiceProxy, queryManagerService);

      when(principal.getName()).thenReturn(user.convertToKey());
      when(principal.getOrgId()).thenReturn(user.getOrgID());
      when(viewsheetService.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(viewsheetService.getAssetRepository()).thenReturn(assetRepository);
      when(viewsheetService.localizeAssetEntry(
         anyString(), nullable(Principal.class), anyBoolean(), any(AssetEntry.class), anyBoolean()))
         .thenAnswer(inv -> inv.getArgument(0));
      // report the new entry as a duplicate: saveViewsheet then throws after it has built and
      // audited the create record, which is all these tests look at
      when(viewsheetService.invokeOnAll(any())).thenReturn(Collections.singletonList(true));
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(viewsheet.getViewsheetInfo()).thenReturn(new ViewsheetInfo());
      when(rvs.getEntry()).thenReturn(openedEntry(AssetRepository.GLOBAL_SCOPE));
   }

   @Test
   public void folderRootDefaultParentIsNamedDashboard() throws Exception {
      // the default parentId getSaveViewsheetInfo sends for a new sheet, type FOLDER
      ActionRecord record = save(AssetEntry.createGlobalRoot().toIdentifier(), "Aud83700");

      assertEquals("Dashboard/Aud83700", record.getObjectName());
      assertEquals(ActionRecord.OBJECT_TYPE_DASHBOARD, record.getObjectType());
   }

   @Test
   public void repositoryFolderRootParentIsNamedDashboard() throws Exception {
      // what the asset tree sends once it has selected the "Global Viewsheet" root
      AssetEntry root = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                       AssetEntry.Type.REPOSITORY_FOLDER, "/", null);
      ActionRecord record = save(root.toIdentifier(), "Aud83700");

      assertEquals("Dashboard/Aud83700", record.getObjectName());
   }

   @Test
   public void subFolderParentKeepsFolderPath() throws Exception {
      AssetEntry sub = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                      AssetEntry.Type.REPOSITORY_FOLDER, "sub", null);
      ActionRecord record = save(sub.toIdentifier(), "Aud83700");

      assertEquals("Dashboard/sub/Aud83700", record.getObjectName());
   }

   @Test
   public void subFolderParentOfFolderTypeKeepsFolderPath() throws Exception {
      AssetEntry sub = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                      AssetEntry.Type.FOLDER, "sub", null);
      ActionRecord record = save(sub.toIdentifier(), "Aud83700");

      assertEquals("Dashboard/sub/Aud83700", record.getObjectName());
   }

   @Test
   public void userScopeParentIsNamedUserDashboard() throws Exception {
      AssetEntry root = new AssetEntry(AssetRepository.USER_SCOPE,
                                       AssetEntry.Type.REPOSITORY_FOLDER, "/", user);
      ActionRecord record = save(root.toIdentifier(), "Aud83700");

      assertEquals("User Dashboard/Aud83700", record.getObjectName());
   }

   @Test
   public void wizCopyKeepsNameOfTheSheetTheUserSaved() throws Exception {
      // the wiz branch replaces the entry with a copy whose name carries a generated prefix; the
      // audit row must still name what the user typed, not the copy
      AssetEntry opened = openedEntry(AssetRepository.TEMPORARY_SCOPE);
      opened.setProperty("isWizVisualization", "true");
      when(rvs.getEntry()).thenReturn(opened);
      when(rvs.getWizSheetRuntimeId()).thenReturn("wiz-runtime");
      when(assetRepository.containsEntry(any(AssetEntry.class))).thenReturn(true);

      SaveViewsheetDialogModel model = model(AssetEntry.createGlobalRoot().toIdentifier(), "Aud83700");
      model.setVisualizationScope("private");
      ActionRecord record = saveModel(model);

      assertEquals("Dashboard/Aud83700", record.getObjectName());
   }

   private AssetEntry openedEntry(int scope) {
      return new AssetEntry(scope, AssetEntry.Type.VIEWSHEET, "Opened", user);
   }

   private SaveViewsheetDialogModel model(String parentId, String name) {
      SaveViewsheetDialogModel model = new SaveViewsheetDialogModel();
      model.setName(name);
      model.setParentId(parentId);
      return model;
   }

   private ActionRecord save(String parentId, String name) throws Exception {
      return saveModel(model(parentId, name));
   }

   private ActionRecord saveModel(SaveViewsheetDialogModel model) throws Exception {
      Audit audit = mock(Audit.class);

      try(MockedStatic<Audit> auditStatic = mockStatic(Audit.class);
          MockedStatic<AutoSaveUtils> autoSave = mockStatic(AutoSaveUtils.class))
      {
         auditStatic.when(Audit::getInstance).thenReturn(audit);
         assertThrows(Exception.class, () ->
            service.saveViewsheet("rvs-id", model, "link", principal, mock(CommandDispatcher.class)));
         ArgumentCaptor<ActionRecord> captor = ArgumentCaptor.forClass(ActionRecord.class);
         verify(audit).auditAction(captor.capture(), any());
         return captor.getValue();
      }
   }

   private SaveViewsheetDialogService service;
   private final IdentityID user = new IdentityID("tester", "host-org");
   @Mock private XPrincipal principal;
   @Mock private CoreLifecycleService coreLifecycleService;
   @Mock private ViewsheetService viewsheetService;
   @Mock private AssetRepository assetRepository;
   @Mock private ViewsheetSettingsService viewsheetSettingsService;
   @Mock private WizViewsheetServiceProxy wizViewsheetServiceProxy;
   @Mock private QueryManagerService queryManagerService;
   @Mock private RuntimeViewsheet rvs;
   @Mock private Viewsheet viewsheet;
}
