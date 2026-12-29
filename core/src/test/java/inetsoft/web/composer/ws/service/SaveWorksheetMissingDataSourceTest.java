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
package inetsoft.web.composer.ws.service;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.mv.MVManager;
import inetsoft.report.composition.RuntimeWorksheet;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.test.*;
import inetsoft.uql.XDataSource;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.sync.RenameTransformHandler;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.util.Catalog;
import inetsoft.util.DataSpace;
import inetsoft.web.composer.model.ws.*;
import inetsoft.web.composer.ws.dialog.SaveWorksheetDialogService;
import inetsoft.web.composer.ws.event.SaveSheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85724: the Composer asks before it saves a worksheet with a table whose data source no
 * longer exists, e.g. one moved after the table was added and before it was ever saved.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class SaveWorksheetMissingDataSourceTest {
   private final ViewsheetService engine = mock(ViewsheetService.class);
   private final AssetRepository repository = mock(AssetRepository.class);
   private final DataSourceRegistry registry = mock(DataSourceRegistry.class);
   private final MVManager mvManager = mock(MVManager.class);
   private final Principal principal = mock(Principal.class);
   private final RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
   private final Worksheet ws = new Worksheet();
   private SaveWorksheetService saveService;
   private SaveWorksheetDialogService dialogService;

   @BeforeEach
   void setUp() throws Exception {
      when(principal.getName()).thenReturn("admin");
      when(engine.getWorksheet("rid", principal)).thenReturn(rws);
      when(engine.getAssetRepository()).thenReturn(repository);
      when(rws.getID()).thenReturn("rid");
      when(rws.getEntry()).thenReturn(new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, "Sales", null));
      when(rws.getWorksheet()).thenReturn(ws);
      when(rws.getAssetQuerySandbox()).thenReturn(mock(AssetQuerySandbox.class));
      when(mvManager.findSheets(any(), anyBoolean())).thenReturn(new String[0]);
      when(engine.getPendingDataSourceName(any(), any(), any()))
         .thenAnswer(inv -> inv.getArgument(1));
      when(registry.getDataSource("SRC2")).thenReturn(mock(XDataSource.class));
      when(registry.getDataSource("F/SRC")).thenReturn(mock(XDataSource.class));
      saveService = new SaveWorksheetService(repository, engine, mvManager, registry,
                                             mock(RenameTransformHandler.class));
      dialogService =
         new SaveWorksheetDialogService(engine, registry, mock(DataSpace.class, RETURNS_MOCKS));
      addTable("T2", "SRC2");
   }

   @Test
   void theUserIsAskedBeforeAnythingIsWritten() throws Exception {
      addTable("T1", "SRC");

      SaveWSConfirmationModel model = check();

      assertTrue(model.required());
      assertTrue(model.confirmationMsg().endsWith("T1 (SRC)"), model.confirmationMsg());
      verifyNothingWritten();
   }

   @Test
   void nothingIsAskedWhenEveryDataSourceExists() throws Exception {
      assertNull(check());
      verifyWritten();
   }

   /** The save renames the stored copy, so these names are not lost. */
   @Test
   void aPendingRenameIsNotReported() throws Exception {
      addTable("T1", "SRC");
      pendRename("T1", "SRC", "F/SRC");

      assertNull(check());
      verifyWritten();
   }

   /** The data source was moved and then deleted. */
   @Test
   void aPendingRenameToAMissingDataSourceIsReported() throws Exception {
      addTable("T1", "SRC");
      pendRename("T1", "SRC", "Deleted/SRC");

      assertTrue(check().confirmationMsg().endsWith("T1 (SRC)"));
      verifyNothingWritten();
   }

   /** One pending rename doesn't hide a table that it isn't applied to. */
   @Test
   void onlyTheTablesWithoutAPendingRenameAreReported() throws Exception {
      addTable("T1", "SRC");
      addTable("T3", "SRC");
      addTable("T4", "SRC3");
      when(engine.needRenameDep("rid")).thenReturn(true);
      pendRename("T1", "SRC", "F/SRC");

      String message = check().confirmationMsg();

      assertTrue(message.endsWith(": T3 (SRC), T4 (SRC3)"), message);
      verifyNothingWritten();
   }

   /** Its connector may not be installed, but its name is still right. */
   @Test
   void aStoredDataSourceThatCannotBeLoadedIsNotReported() throws Exception {
      addTable("T1", "SRC");
      when(registry.containObject(argThat(e -> e.isDataSource() && "SRC".equals(e.getPath()))))
         .thenReturn(true);

      assertNull(check());
   }

   @Test
   void theSaveAsDialogAsksToo() throws Exception {
      addTable("T1", "SRC");

      String question = validate().alreadyExists();

      assertTrue(question.contains("T1 (SRC).\n"), question);
      assertTrue(question.endsWith(Catalog.getCatalog().getString(
         "designer.composition.worksheetEngine.goOnAnyway")), question);
      verifyNothingWritten();
   }

   @Test
   void theSaveAsDialogKeepsItsOverwriteQuestion() throws Exception {
      when(engine.isDuplicatedEntry(any(), any())).thenReturn(true);
      when(repository.containsEntry(any())).thenReturn(true);
      String overwrite = validate().alreadyExists();
      addTable("T1", "SRC");

      String question = validate().alreadyExists();

      assertTrue(question.contains("T1 (SRC).\n"), question);
      assertTrue(question.endsWith(overwrite), question);
   }

   /** The client recognizes this refusal by its exact text. */
   @Test
   void theSaveAsDialogStillRefusesAnOpenedTarget() throws Exception {
      addTable("T1", "SRC");
      when(repository.containsEntry(any())).thenReturn(true);
      RuntimeWorksheet other = mock(RuntimeWorksheet.class);
      when(other.getEntry()).thenReturn(new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, "Target", null));
      when(engine.getRuntimeSheets(principal)).thenReturn(new RuntimeWorksheet[] { other });

      assertEquals(Catalog.getCatalog().getString("common.overwriteForbidden"),
                   validate().alreadyExists());
   }

   @Test
   void theSaveAsDialogAsksNothingWhenEveryDataSourceExists() throws Exception {
      assertNull(validate());
   }

   private SaveWSConfirmationModel check() throws Exception {
      return saveService.checkPrimaryAssembly("rid", new SaveSheetEvent(), principal);
   }

   private SaveWorksheetDialogModelValidator validate() throws Exception {
      return dialogService.validateSaveWorksheet("rid", createModel(), principal);
   }

   private void pendRename(String table, String oldName, String newName) {
      when(engine.getPendingDataSourceName("rid", oldName, ws.getAssembly(table)))
         .thenReturn(newName);
   }

   private void verifyNothingWritten() throws Exception {
      verify(engine, never()).setWorksheet(any(), any(), any(), anyBoolean(), anyBoolean());
   }

   private void verifyWritten() throws Exception {
      verify(engine).setWorksheet(eq(ws), any(), any(), anyBoolean(), anyBoolean());
   }

   private void addTable(String name, String dataSource) {
      PhysicalBoundTableAssembly table = new PhysicalBoundTableAssembly(ws, name);
      table.setSourceInfo(new SourceInfo(XSourceInfo.PHYSICAL_TABLE, dataSource, name));
      ws.addAssembly(table);
   }

   private static SaveWorksheetDialogModel createModel() {
      AssetRepositoryPaneModel pane = new AssetRepositoryPaneModel();
      pane.setName("Target");
      pane.setParentEntry(
         new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER, "/", null));
      return SaveWorksheetDialogModel.builder()
         .worksheetOptionPaneModel(new WorksheetOptionPaneModel())
         .assetRepositoryPaneModel(pane)
         .build();
   }
}
