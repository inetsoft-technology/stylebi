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
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.sync.*;
import inetsoft.util.audit.Audit;
import inetsoft.web.composer.vs.command.ReopenSheetCommand;
import inetsoft.web.composer.ws.event.SaveSheetEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Bug #85129: a save that declined the dependency update still applies data source renames. */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class SaveWorksheetServiceDataSourceRenameTest {
   private final ViewsheetService engine = mock(ViewsheetService.class);
   private final MVManager mvManager = mock(MVManager.class);
   private final CommandDispatcher dispatcher = mock(CommandDispatcher.class);
   private final Principal principal = mock(Principal.class);
   private final RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
   private final AssetEntry entry = new AssetEntry(
      AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, "Sales", null);
   private SaveWorksheetService service;

   @BeforeEach
   void setUp() throws Exception {
      service = new SaveWorksheetService(mock(AssetRepository.class), engine, mvManager, null,
                                         mock(RenameTransformHandler.class));
      when(engine.getWorksheet("rid", principal)).thenReturn(rws);
      when(rws.getID()).thenReturn("rid");
      when(rws.getEntry()).thenReturn(entry);
      when(rws.getWorksheet()).thenReturn(new Worksheet());
      when(engine.needRenameDep("rid")).thenReturn(true);
      when(engine.applyDataSourceRenames("rid")).thenReturn(true);
      when(mvManager.findSheets(any(), anyBoolean())).thenReturn(new String[0]);
   }

   @Test
   void theRenameIsAppliedAfterTheWriteAndTheSheetReopened() throws Exception {
      assertTrue(save(false));

      var order = inOrder(engine);
      order.verify(engine).rollbackRenameDep("rid");
      order.verify(engine).setWorksheet(any(), eq(entry), eq(principal), eq(false), eq(true));
      order.verify(engine).applyDataSourceRenames("rid");
      order.verify(engine).clearRenameDep("rid");
      verify(dispatcher).sendCommand(isA(ReopenSheetCommand.class));
   }

   @Test
   void aClosingSheetIsNotReopened() throws Exception {
      assertTrue(save(true));

      verify(engine).applyDataSourceRenames("rid");
      verify(dispatcher, never()).sendCommand(isA(ReopenSheetCommand.class));
   }

   @Test
   void theRenameStaysPendingWhenNothingWasSaved() throws Exception {
      // the save asks to confirm that materialized views may need regenerating
      when(mvManager.findSheets(any(), anyBoolean())).thenReturn(new String[] { "Dash" });

      assertFalse(save(false));

      verify(engine, never()).setWorksheet(any(), any(), any(), anyBoolean(), anyBoolean());
      verify(engine, never()).applyDataSourceRenames(any());
      verify(engine, never()).clearRenameDep(any());
   }

   /** The pre-save check writes the sheet too, but leaves the rename to the save itself. */
   @Test
   void theWriteOfThePreSaveCheckIsRenamedAndTheRenameKept() throws Exception {
      when(engine.getWorksheet("rid", principal)).thenReturn(rws);

      try(MockedStatic<Audit> audit = mockStatic(Audit.class)) {
         service.checkPrimaryAssembly("rid", new SaveSheetEvent(), principal);
      }

      // not indexed, the old names would replace the records under the new ones (#74426)
      verify(engine).setWorksheet(any(), eq(entry), eq(principal), eq(false), eq(false));
      verify(engine).applyDataSourceRenames("rid");
      verify(engine, never()).clearRenameDep(any());
      verify(dispatcher, never()).sendCommand(isA(ReopenSheetCommand.class));
   }

   /** Bug #85744: with no rename pending, the write of the pre-save check is indexed. */
   @Test
   void theWriteOfThePreSaveCheckIsIndexedWithoutAPendingRename() throws Exception {
      when(engine.needRenameDep("rid")).thenReturn(false);

      try(MockedStatic<Audit> audit = mockStatic(Audit.class)) {
         service.checkPrimaryAssembly("rid", new SaveSheetEvent(), principal);
      }

      verify(engine).setWorksheet(any(), eq(entry), eq(principal), eq(false), eq(true));
   }

   /** Bug #85744: a plain save records the dependencies of the worksheet. */
   @Test
   void aSaveWithoutAPendingRenameIsIndexed() throws Exception {
      when(engine.needRenameDep("rid")).thenReturn(false);

      assertTrue(save(false));

      verify(engine).setWorksheet(any(), eq(entry), eq(principal), eq(false), eq(true));
   }

   /** The accepted rename records the dependencies of the rewritten worksheet itself. */
   @Test
   void aSaveApplyingThePendingRenameIsNotIndexed() throws Exception {
      assertTrue(save(false, true));

      var order = inOrder(engine);
      order.verify(engine).setWorksheet(any(), eq(entry), eq(principal), eq(false), eq(false));
      order.verify(engine).renameDep("rid");
   }

   private boolean save(boolean close) throws Exception {
      return save(close, false);
   }

   private boolean save(boolean close, boolean updateDepend) throws Exception {
      SaveSheetEvent event = new SaveSheetEvent();
      event.setClose(close);
      event.setUpdateDepend(updateDepend);

      try(MockedStatic<Audit> audit = mockStatic(Audit.class);
          MockedStatic<DependencyTransformer> transformer =
             mockStatic(DependencyTransformer.class))
      {
         audit.when(Audit::getInstance).thenReturn(mock(Audit.class));
         transformer.when(() -> DependencyTransformer.createRenameInfo(any(RuntimeWorksheet.class)))
            .thenReturn(new RenameDependencyInfo());
         return service.saveWorksheet("rid", event, principal, dispatcher);
      }
   }
}
