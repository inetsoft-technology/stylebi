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

import inetsoft.report.LibManager;
import inetsoft.report.LibManagerProvider;
import inetsoft.report.composition.event.AssetEventUtil;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.report.style.XTableStyle;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.internal.SUtil;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.composer.tablestyle.service.TableStyleService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Tag("core")
class WizTableStyleFolderControllerTest {
   @Test
   void list_includesEmptyAndNestedFoldersWithDirectCounts() {
      Fixture f = new Fixture();
      f.folders(null, "Sales", "Empty");
      f.folders("Sales", "Sales~Q1");
      f.styles("Sales", style("1", "Sales~Bands"));

      List<WizTableStyleFolderController.TableStyleFolderSummary> result =
         f.controller.list(f.principal);

      assertEquals(List.of("Empty", "Sales", "Sales/Q1"),
                   result.stream().map(WizTableStyleFolderController.TableStyleFolderSummary::path).toList());
      assertEquals(1, result.get(1).styleCount());
      assertEquals(1, result.get(1).subfolderCount());
      assertEquals("Sales", result.get(2).parent());
      assertEquals(0, result.get(0).styleCount());
   }

   @Test
   void create_addsFolderAndSaves() throws Exception {
      Fixture f = new Fixture();
      f.folders(null, "Sales");

      f.controller.create(new WizTableStyleFolderController.CreateFolderRequest("Q1", "Sales"),
                          f.principal);

      verify(f.lib).addTableStyleFolder("Sales~Q1");
      verify(f.lib).save();
   }

   @Test
   void create_refusalsMutateNothing() throws Exception {
      Fixture f = new Fixture();
      f.folders(null, "Sales");
      when(f.tableStyleService.containsTableStyle("Taken")).thenReturn(true);

      assertThrows(IllegalArgumentException.class, () -> f.controller.create(
         new WizTableStyleFolderController.CreateFolderRequest("Q1", "NoSuch"), f.principal));
      assertThrows(IllegalArgumentException.class, () -> f.controller.create(
         new WizTableStyleFolderController.CreateFolderRequest("Sales", null), f.principal));
      assertThrows(IllegalArgumentException.class, () -> f.controller.create(
         new WizTableStyleFolderController.CreateFolderRequest("Taken", null), f.principal));
      assertThrows(IllegalArgumentException.class, () -> f.controller.create(
         new WizTableStyleFolderController.CreateFolderRequest("A~B", null), f.principal));
      assertThrows(IllegalArgumentException.class, () -> f.controller.create(
         new WizTableStyleFolderController.CreateFolderRequest("A/B", null), f.principal));
      assertThrows(IllegalArgumentException.class, () -> f.controller.create(
         new WizTableStyleFolderController.CreateFolderRequest("  ", null), f.principal));
      verify(f.lib, never()).addTableStyleFolder(anyString());
      verify(f.lib, never()).save();
   }

   @Test
   void create_withoutWritePermissionIsDenied() throws Exception {
      Fixture f = new Fixture();
      when(f.securityEngine.checkPermission(any(), eq(ResourceType.TABLE_STYLE_LIBRARY), eq("*"),
                                            eq(ResourceAction.WRITE))).thenReturn(false);

      assertThrows(SecurityException.class, () -> f.controller.create(
         new WizTableStyleFolderController.CreateFolderRequest("New", null), f.principal));
      verify(f.lib, never()).addTableStyleFolder(anyString());
   }

   @Test
   void rename_renamesStylesAndSubfoldersKeepingIdsAndSaves() throws Exception {
      Fixture f = new Fixture();
      f.folders(null, "Sales");
      f.folders("Sales", "Sales~Q1");
      f.styles("Sales", style("1", "Sales~Bands"));
      f.styles("Sales~Q1", style("2", "Sales~Q1~Deep"));

      f.controller.update(
         new WizTableStyleFolderController.UpdateFolderRequest("Sales", "Revenue", null), f.principal);

      verify(f.lib).renameTableStyle("Sales~Bands", "Revenue~Bands", "1");
      verify(f.lib).renameTableStyleFolder("Sales", "Revenue");
      verify(f.lib).renameTableStyle("Sales~Q1~Deep", "Revenue~Q1~Deep", "2");
      verify(f.lib).renameTableStyleFolder("Sales~Q1", "Revenue~Q1");
      verify(f.lib).save();
   }

   @Test
   void move_toAnotherParentAndToRoot() throws Exception {
      Fixture f = new Fixture();
      f.folders(null, "Sales", "Archive");
      f.folders("Sales", "Sales~Q1");

      f.controller.update(
         new WizTableStyleFolderController.UpdateFolderRequest("Sales/Q1", null, "Archive"), f.principal);
      verify(f.lib).renameTableStyleFolder("Sales~Q1", "Archive~Q1");

      f.controller.update(
         new WizTableStyleFolderController.UpdateFolderRequest("Sales/Q1", null, ""), f.principal);
      verify(f.lib).renameTableStyleFolder("Sales~Q1", "Q1");
      verify(f.securityEngine, atLeastOnce()).checkPermission(
         any(), eq(ResourceType.TABLE_STYLE_LIBRARY), eq("*"), eq(ResourceAction.WRITE));
   }

   @Test
   void update_refusalsMutateNothing() throws Exception {
      Fixture f = new Fixture();
      f.folders(null, "Sales", "Taken");
      f.folders("Sales", "Sales~Q1");
      when(f.lib.isAuditStyleFolder("Audit")).thenReturn(true);
      when(f.lib.containsFolder("Audit")).thenReturn(true);

      assertThrows(IllegalArgumentException.class, () -> f.controller.update(
         new WizTableStyleFolderController.UpdateFolderRequest("Sales", null, "Sales/Q1"), f.principal));
      assertThrows(IllegalArgumentException.class, () -> f.controller.update(
         new WizTableStyleFolderController.UpdateFolderRequest("Sales", "Taken", null), f.principal));
      assertThrows(IllegalArgumentException.class, () -> f.controller.update(
         new WizTableStyleFolderController.UpdateFolderRequest("Audit", "X", null), f.principal));
      assertThrows(IllegalArgumentException.class, () -> f.controller.update(
         new WizTableStyleFolderController.UpdateFolderRequest("Sales", null, null), f.principal));
      assertThrows(IllegalArgumentException.class, () -> f.controller.update(
         new WizTableStyleFolderController.UpdateFolderRequest("NoSuch", "X", null), f.principal));
      assertThrows(IllegalArgumentException.class, () -> f.controller.update(
         new WizTableStyleFolderController.UpdateFolderRequest("Sales", "A~B", null), f.principal));
      verify(f.lib, never()).renameTableStyleFolder(anyString(), anyString());
      verify(f.lib, never()).save();
   }

   @Test
   void rename_deniedDeepInTheSubtreeAbortsBeforeAnyMutation() throws Exception {
      Fixture f = new Fixture();
      f.folders(null, "Sales");
      f.styles("Sales", style("1", "Sales~Locked"));
      when(f.securityEngine.checkPermission(any(), eq(ResourceType.TABLE_STYLE), eq("Sales~Locked"),
                                            eq(ResourceAction.DELETE))).thenReturn(false);

      assertThrows(SecurityException.class, () -> f.controller.update(
         new WizTableStyleFolderController.UpdateFolderRequest("Sales", "Revenue", null), f.principal));
      verify(f.lib, never()).renameTableStyle(anyString(), anyString(), anyString());
      verify(f.lib, never()).renameTableStyleFolder(anyString(), anyString());
      verify(f.lib, never()).save();
   }

   @Test
   void delete_emptyFolderNeedsNoRecursive() throws Exception {
      Fixture f = new Fixture();
      f.folders(null, "Empty");

      f.controller.delete("Empty", null, f.principal);

      verify(f.lib).removeTableStyleFolder("Empty");
      verify(f.lib).save();
      verify(f.securityEngine).removePermission(ResourceType.TABLE_STYLE, "Empty");
   }

   @Test
   void delete_nonEmptyWithoutRecursiveRefusesAndRemovesNothing() {
      Fixture f = new Fixture();
      f.folders(null, "Sales");
      f.styles("Sales", style("1", "Sales~Bands"));

      Exception e = assertThrows(IllegalArgumentException.class,
                                 () -> f.controller.delete("Sales", false, f.principal));

      assertTrue(e.getMessage().contains("1 table style"), e.getMessage());
      verify(f.lib, never()).removeTableStyleFolder(anyString());
      verify(f.lib, never()).removeTableStyle(anyString());
   }

   @Test
   void delete_recursiveRemovesSubtreeAndEveryPermission() throws Exception {
      Fixture f = new Fixture();
      f.folders(null, "Sales");
      f.folders("Sales", "Sales~Q1");
      f.styles("Sales", style("1", "Sales~Bands"));
      f.styles("Sales~Q1", style("2", "Sales~Q1~Deep"));

      f.controller.delete("Sales", true, f.principal);

      verify(f.lib).removeTableStyleFolder("Sales");
      verify(f.lib).removeTableStyleFolder("Sales~Q1");
      verify(f.lib).removeTableStyle("1");
      verify(f.lib).removeTableStyle("2");
      verify(f.lib).save();

      for(String name : List.of("Sales", "Sales~Q1", "Sales~Bands", "Sales~Q1~Deep")) {
         verify(f.securityEngine).removePermission(ResourceType.TABLE_STYLE, name);
      }
   }

   @Test
   void delete_deniedDeepInTheSubtreeAbortsBeforeAnyRemoval() throws Exception {
      Fixture f = new Fixture();
      f.folders(null, "Sales");
      f.styles("Sales", style("1", "Sales~Locked"));
      when(f.securityEngine.checkPermission(any(), eq(ResourceType.TABLE_STYLE), eq("Sales~Locked"),
                                            eq(ResourceAction.DELETE))).thenReturn(false);

      assertThrows(SecurityException.class,
                   () -> f.controller.delete("Sales", true, f.principal));
      verify(f.lib, never()).removeTableStyleFolder(anyString());
      verify(f.lib, never()).removeTableStyle(anyString());
      verify(f.lib, never()).save();
   }

   @Test
   void delete_auditFolderIsRefused() {
      Fixture f = new Fixture();
      when(f.lib.containsFolder("Audit")).thenReturn(true);
      when(f.lib.isAuditStyleFolder("Audit")).thenReturn(true);

      assertThrows(IllegalArgumentException.class,
                   () -> f.controller.delete("Audit", true, f.principal));
      verify(f.lib, never()).removeTableStyleFolder(anyString());
   }

   @Test
   void renameHelper_rewritesStylesFolderAndSubfoldersToTheTargetPath() {
      LibManager lib = mock(LibManager.class);
      when(lib.getTableStyles("A")).thenReturn(new XTableStyle[] { style("1", "A~S") });
      when(lib.getTableStyleFolders("A")).thenReturn(new String[] { "A~B" });
      when(lib.getTableStyles("A~B")).thenReturn(new XTableStyle[] { style("2", "A~B~T") });
      when(lib.getTableStyleFolders("A~B")).thenReturn(new String[0]);

      // the rename also moves each style's permission (Bug #80959), through this engine
      SecurityEngine security = mock(SecurityEngine.class);
      AssetEventUtil.renameTableStyleFolder("A", "X~A", lib, security);

      verify(security).getPermission(ResourceType.TABLE_STYLE, "A~S");
      verify(security).getPermission(ResourceType.TABLE_STYLE, "A~B~T");
      verify(lib).renameTableStyle("A~S", "X~A~S", "1");
      verify(lib).renameTableStyleFolder("A", "X~A");
      verify(lib).renameTableStyle("A~B~T", "X~A~B~T", "2");
      verify(lib).renameTableStyleFolder("A~B", "X~A~B");
   }


   @Test
   void blankParentVariantsAreRefusedNamingTheField() {
      Fixture f = new Fixture();
      f.folders(null, "Sales");

      for(String parent : new String[] { "  ", " / ", "\t", "\u3000", "\u3000/" }) {
         Exception thrown = assertThrows(IllegalArgumentException.class, () -> f.controller.create(
            new WizTableStyleFolderController.CreateFolderRequest("Q1", parent), f.principal));
         assertTrue(thrown.getMessage().contains("'parent'"), thrown.getMessage());
      }

      verify(f.lib, never()).addTableStyleFolder(anyString());
   }

   @Test
   void blankNewParentVariantsAreRefusedNamingTheFieldAndEmptyStillMeansRoot() throws Exception {
      Fixture f = new Fixture();
      f.folders(null, "Sales");
      f.folders("Sales", "Sales~Q1");

      for(String newParent : new String[] { "  ", " / ", "\u3000", "\u3000/" }) {
         Exception thrown = assertThrows(IllegalArgumentException.class, () -> f.controller.update(
            new WizTableStyleFolderController.UpdateFolderRequest("Sales/Q1", null, newParent),
            f.principal));
         assertTrue(thrown.getMessage().contains("'newParent'"), thrown.getMessage());
      }

      verify(f.lib, never()).renameTableStyleFolder(anyString(), anyString());

      f.controller.update(
         new WizTableStyleFolderController.UpdateFolderRequest("Sales/Q1", null, ""), f.principal);
      verify(f.lib).renameTableStyleFolder("Sales~Q1", "Q1");
   }

   @Test
   void emptySegmentAndBlankPathErrorsNameThePathField() {
      Fixture f = new Fixture();
      f.folders(null, "Sales");

      for(String path : new String[] { "/ ", "Sales//Q1" }) {
         Exception thrown = assertThrows(IllegalArgumentException.class, () -> f.controller.update(
            new WizTableStyleFolderController.UpdateFolderRequest(path, "X", null), f.principal));
         assertTrue(thrown.getMessage().contains("'path'"), thrown.getMessage());
      }
   }


   @Test
   void create_writesACreateRecordForTheFolder() throws Exception {
      Fixture f = new Fixture();
      f.folders(null, "Sales");

      List<ActionRecord> records = audited(() -> f.controller.create(
         new WizTableStyleFolderController.CreateFolderRequest("Q1", "Sales"), f.principal));

      assertEquals(1, records.size());
      assertRecord(records.get(0), "create", "Table Styles/Sales/Q1", "folder", ActionRecord.ACTION_STATUS_SUCCESS);
   }

   @Test
   void create_deniedAndDuplicateWriteAFailureRecordButShapeRefusalsWriteNone() throws Exception {
      Fixture f = new Fixture();
      f.folders(null, "Sales");
      when(f.securityEngine.checkPermission(any(), eq(ResourceType.TABLE_STYLE_LIBRARY), eq("*"),
                                            eq(ResourceAction.WRITE))).thenReturn(false);

      List<ActionRecord> denied = audited(() -> f.controller.create(
         new WizTableStyleFolderController.CreateFolderRequest("New", null), f.principal));
      assertEquals(1, denied.size());
      assertRecord(denied.get(0), "create", "Table Styles/New", "folder", ActionRecord.ACTION_STATUS_FAILURE);
      assertTrue(denied.get(0).getActionError().contains("No WRITE permission"));

      Fixture g = new Fixture();
      g.folders(null, "Sales");
      List<ActionRecord> duplicate = audited(() -> g.controller.create(
         new WizTableStyleFolderController.CreateFolderRequest("Sales", null), g.principal));
      assertEquals(1, duplicate.size());
      assertEquals(ActionRecord.ACTION_STATUS_FAILURE, duplicate.get(0).getActionStatus());
      assertTrue(duplicate.get(0).getActionError().contains("already exists"));

      assertEquals(0, audited(() -> g.controller.create(
         new WizTableStyleFolderController.CreateFolderRequest("  ", null), g.principal)).size());
      assertEquals(0, audited(() -> g.controller.create(
         new WizTableStyleFolderController.CreateFolderRequest("Q1", "NoSuch"), g.principal)).size());
      assertEquals(0, audited(() -> g.controller.create(
         new WizTableStyleFolderController.CreateFolderRequest("A/B", null), g.principal)).size());
   }

   @Test
   void create_aWriteThatThrowsWritesAFailureRecordAndRethrows() throws Exception {
      Fixture f = new Fixture();
      doThrow(new IllegalStateException("disk full")).when(f.lib).save();

      Exception[] thrown = new Exception[1];
      List<ActionRecord> records = audited(() -> {
         try {
            f.controller.create(
               new WizTableStyleFolderController.CreateFolderRequest("New", null), f.principal);
         }
         catch(Exception e) {
            thrown[0] = e;
            throw e;
         }
      });

      assertEquals("disk full", thrown[0].getMessage());
      assertEquals(1, records.size());
      assertEquals(ActionRecord.ACTION_STATUS_FAILURE, records.get(0).getActionStatus());
      assertEquals("disk full", records.get(0).getActionError());
   }

   @Test
   void create_anAuditFailureNeverReplacesTheOutcomeOfTheWrite() throws Exception {
      Fixture f = new Fixture();
      Audit audit = mock(Audit.class);
      doThrow(new IllegalStateException("audit down")).when(audit)
         .auditAction(any(ActionRecord.class), any());

      try(MockedStatic<Audit> mocked = Mockito.mockStatic(Audit.class);
          MockedStatic<SUtil> records = actionRecords())
      {
         mocked.when(Audit::getInstance).thenReturn(audit);
         WizTableStyleFolderController.TableStyleFolderSummary created = f.controller.create(
            new WizTableStyleFolderController.CreateFolderRequest("New", null), f.principal);

         assertEquals("New", created.path());
      }

      verify(f.lib).save();
   }

   @Test
   void rename_writesARenameRecordNamingTheTargetOnce() throws Exception {
      Fixture f = new Fixture();
      f.folders(null, "Sales");

      List<ActionRecord> records = audited(() -> f.controller.update(
         new WizTableStyleFolderController.UpdateFolderRequest("Sales", "Revenue", null),
         f.principal));

      assertEquals(1, records.size());
      assertRecord(records.get(0), "rename", "Table Styles/Sales", "folder", ActionRecord.ACTION_STATUS_SUCCESS);
      assertEquals("Target Entry: Table Styles/Revenue", records.get(0).getActionError());
   }

   @Test
   void move_writesAMoveRecordAndRenameWithMoveWritesBoth() throws Exception {
      Fixture f = new Fixture();
      f.folders(null, "Sales", "Archive");
      f.folders("Sales", "Sales~Q1");

      List<ActionRecord> moved = audited(() -> f.controller.update(
         new WizTableStyleFolderController.UpdateFolderRequest("Sales/Q1", null, "Archive"),
         f.principal));
      assertEquals(1, moved.size());
      assertRecord(moved.get(0), "move", "Table Styles/Sales/Q1", "folder", ActionRecord.ACTION_STATUS_SUCCESS);
      assertEquals("Target Entry: Table Styles/Archive/Q1", moved.get(0).getActionError());

      List<ActionRecord> both = audited(() -> f.controller.update(
         new WizTableStyleFolderController.UpdateFolderRequest("Sales/Q1", "Q2", "Archive"),
         f.principal));
      assertEquals(List.of("rename", "move"),
                   both.stream().map(ActionRecord::getActionName).toList());
      assertEquals("Target Entry: Table Styles/Archive/Q2", both.get(1).getActionError());
   }

   @Test
   void rename_deniedAndDuplicateWriteAFailureRecordWithTheTarget() throws Exception {
      Fixture f = new Fixture();
      f.folders(null, "Sales", "Taken");
      f.styles("Sales", style("1", "Sales~Locked"));
      when(f.securityEngine.checkPermission(any(), eq(ResourceType.TABLE_STYLE), eq("Sales~Locked"),
                                            eq(ResourceAction.DELETE))).thenReturn(false);

      List<ActionRecord> denied = audited(() -> f.controller.update(
         new WizTableStyleFolderController.UpdateFolderRequest("Sales", "Revenue", null),
         f.principal));
      assertEquals(1, denied.size());
      assertRecord(denied.get(0), "rename", "Table Styles/Sales", "folder", ActionRecord.ACTION_STATUS_FAILURE);
      assertTrue(denied.get(0).getActionError().contains("No DELETE permission"));
      assertTrue(denied.get(0).getActionError().endsWith("Target Entry: Table Styles/Revenue"));

      List<ActionRecord> duplicate = audited(() -> f.controller.update(
         new WizTableStyleFolderController.UpdateFolderRequest("Sales", "Taken", null),
         f.principal));
      assertEquals(1, duplicate.size());
      assertEquals(ActionRecord.ACTION_STATUS_FAILURE, duplicate.get(0).getActionStatus());
   }

   @Test
   void delete_writesOneRecordForTheFolderNotOnePerContainedItem() throws Exception {
      Fixture f = new Fixture();
      f.folders(null, "Sales");
      f.folders("Sales", "Sales~Q1");
      f.styles("Sales", style("1", "Sales~Bands"));
      f.styles("Sales~Q1", style("2", "Sales~Q1~Deep"));

      List<ActionRecord> records = audited(() -> f.controller.delete("Sales", true, f.principal));

      assertEquals(1, records.size());
      assertRecord(records.get(0), "delete", "Table Styles/Sales", "folder", ActionRecord.ACTION_STATUS_SUCCESS);
   }

   @Test
   void delete_nonEmptyWithoutRecursiveAndDeniedWriteAFailureRecord() throws Exception {
      Fixture f = new Fixture();
      f.folders(null, "Sales");
      f.styles("Sales", style("1", "Sales~Bands"));

      List<ActionRecord> notEmpty = audited(() -> f.controller.delete("Sales", false, f.principal));
      assertEquals(1, notEmpty.size());
      assertRecord(notEmpty.get(0), "delete", "Table Styles/Sales", "folder", ActionRecord.ACTION_STATUS_FAILURE);
      assertTrue(notEmpty.get(0).getActionError().contains("is not empty"));

      when(f.securityEngine.checkPermission(any(), eq(ResourceType.TABLE_STYLE), eq("Sales"),
                                            eq(ResourceAction.DELETE))).thenReturn(false);
      List<ActionRecord> denied = audited(() -> f.controller.delete("Sales", true, f.principal));
      assertEquals(1, denied.size());
      assertEquals(ActionRecord.ACTION_STATUS_FAILURE, denied.get(0).getActionStatus());

      assertEquals(0, audited(() -> f.controller.delete("NoSuch", true, f.principal)).size());
   }

   // ---- Bug #83316: every change is written to the Modification History ----

   private static List<ActionRecord> audited(Executable call) {
      Audit audit = mock(Audit.class);

      try(MockedStatic<Audit> mocked = Mockito.mockStatic(Audit.class);
          MockedStatic<SUtil> records = actionRecords())
      {
         mocked.when(Audit::getInstance).thenReturn(audit);

         try {
            call.execute();
         }
         catch(Throwable ignored) {
            // the refusal itself is asserted by the caller, here only the records matter
         }
      }

      ArgumentCaptor<ActionRecord> captor = ArgumentCaptor.forClass(ActionRecord.class);
      verify(audit, atLeast(0)).auditAction(captor.capture(), any());
      return captor.getAllValues();
   }

   /**
    * {@code SUtil.getActionRecord} needs the server's Spring context (host name, current
    * organization), which these controller tests do not start, so it builds a plain record here.
    */
   private static MockedStatic<SUtil> actionRecords() {
      MockedStatic<SUtil> records = Mockito.mockStatic(SUtil.class, CALLS_REAL_METHODS);
      records.when(() -> SUtil.getActionRecord(
         any(Principal.class), any(), any(), any())).thenAnswer(inv -> {
            ActionRecord record = new ActionRecord();
            record.setActionName(inv.getArgument(1));
            record.setObjectName(inv.getArgument(2));
            record.setObjectType(inv.getArgument(3));
            record.setActionStatus(ActionRecord.ACTION_STATUS_SUCCESS);
            return record;
         });
      return records;
   }

   private static void assertRecord(ActionRecord record, String action, String objectName,
                                    String objectType, String status)
   {
      assertEquals(action, record.getActionName());
      assertEquals(objectName, record.getObjectName());
      assertEquals(objectType, record.getObjectType());
      assertEquals(status, record.getActionStatus());
   }

   private static XTableStyle style(String id, String name) {
      XTableStyle style = new XTableStyle(new DefaultTableLens());
      style.setID(id);
      style.setName(name);
      return style;
   }

   private static final class Fixture {
      Fixture() {
         try {
            when(securityEngine.checkPermission(any(), any(ResourceType.class),
                                                nullable(String.class),
                                                any(ResourceAction.class))).thenReturn(true);
         }
         catch(Exception e) {
            throw new RuntimeException(e);
         }

         when(libManagerProvider.getManager(any(Principal.class))).thenReturn(lib);
         when(lib.getTableStyleFolders(nullable(String.class))).thenReturn(new String[0]);
         when(lib.getTableStyleFolders(nullable(String.class), anyBoolean())).thenReturn(new String[0]);
         when(lib.getTableStyles(nullable(String.class))).thenReturn(new XTableStyle[0]);
         when(lib.getTableStyles(nullable(String.class), anyBoolean())).thenReturn(new XTableStyle[0]);
         controller = new WizTableStyleFolderController(
            libManagerProvider, tableStyleService, securityEngine);
      }

      /** Registers {@code children} as the direct subfolders of {@code parent} (null = root). */
      void folders(String parent, String... children) {
         when(lib.getTableStyleFolders(parent)).thenReturn(children);
         when(lib.getTableStyleFolders(parent, true)).thenReturn(children);

         for(String child : children) {
            when(lib.containsFolder(child)).thenReturn(true);
         }
      }

      void styles(String folder, XTableStyle... styles) {
         when(lib.getTableStyles(folder)).thenReturn(styles);
         when(lib.getTableStyles(folder, true)).thenReturn(styles);
      }

      final LibManagerProvider libManagerProvider = mock(LibManagerProvider.class);
      final TableStyleService tableStyleService = mock(TableStyleService.class);
      final SecurityEngine securityEngine = mock(SecurityEngine.class);
      final LibManager lib = mock(LibManager.class);
      final Principal principal = mock(Principal.class);
      final WizTableStyleFolderController controller;
   }
}
