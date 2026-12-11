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
import inetsoft.sree.security.Permission;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetObject;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.DependencyHandler;
import inetsoft.uql.asset.sync.DependencyTransformer;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import org.mockito.MockedConstruction;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Regression coverage for the two dependency-tracking correctness issues code review found in
 * {@code ScriptLibraryController}: {@code delete()}'s safety check was built against the wrong
 * {@code AssetEntry} scope (so it could never find a real dependent), and {@code update()} never
 * refreshed the dependency graph at all.
 *
 * <p>Also covers the Redmine #76765 SSL-001 mitigation: a Script Library function is installed as
 * a global JS binding once when a viewsheet session's script runtime is built, and nothing
 * currently rebuilds that for an already-open session when LibManager changes -- see
 * docs/teams/2026-09-18-bugs-76765-script-library/bug-ssl-001/03-fix.md. Until that staleness is
 * fixed at the runtime level, create/update/delete surface a {@code resyncWarning} so a caller
 * isn't left to discover the staleness by getting a stale/ReferenceError result elsewhere.
 */
@Tag("core")
class ScriptLibraryControllerTest {
   private static final String FN_1 = "function helper() { return 1; }";
   private static final String FN_2 = "function helper() { return 2; }";
   private static final String FN_OTHER = "function helper() { return other(); }";

   @Test
   void create_returnsAResyncWarning() throws Exception {
      Fixture fixture = new Fixture();

      try(MockedStatic<DependencyHandler> handler = mockStatic(DependencyHandler.class)) {
         handler.when(DependencyHandler::getInstance).thenReturn(mock(DependencyHandler.class));

         ScriptLibraryController.ScriptLibraryFunctionDetail result = fixture.controller.create(
            new ScriptLibraryController.CreateScriptLibraryFunctionRequest(
               "helper", FN_1, null),
            fixture.principal);

         assertNotNull(result.resyncWarning());
      }
   }

   /** Bug #78735: create must record the new body's outgoing edges, as update does. */
   @Test
   void create_recordsTheOutgoingDependencyGraph() throws Exception {
      Fixture fixture = new Fixture();
      DependencyHandler dependencyHandler = mock(DependencyHandler.class);

      try(MockedStatic<DependencyHandler> handler = mockStatic(DependencyHandler.class)) {
         handler.when(DependencyHandler::getInstance).thenReturn(dependencyHandler);

         fixture.controller.create(
            new ScriptLibraryController.CreateScriptLibraryFunctionRequest(
               "helper", FN_OTHER, null),
            fixture.principal);

         AssetEntry expectedEntry = new AssetEntry(
            AssetRepository.COMPONENT_SCOPE, AssetEntry.Type.SCRIPT, "helper", null);
         verify(dependencyHandler).updateScriptDependencies(
            isNull(), eq(FN_OTHER), eq(expectedEntry));
      }
   }

   @Test
   void update_returnsAResyncWarning() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.lib.getScript("helper")).thenReturn(FN_1);

      DependencyHandler dependencyHandler = mock(DependencyHandler.class);

      try(MockedStatic<DependencyHandler> handler = mockStatic(DependencyHandler.class)) {
         handler.when(DependencyHandler::getInstance).thenReturn(dependencyHandler);

         ScriptLibraryController.ScriptLibraryFunctionDetail result = fixture.controller.update(
            "helper",
            new ScriptLibraryController.UpdateScriptLibraryFunctionRequest(FN_2, null),
            fixture.principal);

         assertNotNull(result.resyncWarning());
      }
   }

   @Test
   void delete_returnsAResyncWarning() throws Exception {
      Fixture fixture = new Fixture();
      fixture.stubRemovableScript("helper", "return 1;");

      try(MockedStatic<DependencyTransformer> transformer = mockStatic(DependencyTransformer.class);
          MockedStatic<DependencyHandler> handler = mockStatic(DependencyHandler.class))
      {
         handler.when(DependencyHandler::getInstance).thenReturn(mock(DependencyHandler.class));
         transformer.when(() -> DependencyTransformer.getDependencies(anyString()))
            .thenReturn(List.of());

         ScriptLibraryController.DeleteScriptLibraryFunctionResult result =
            fixture.controller.delete("helper", false, fixture.principal);

         assertNotNull(result.resyncWarning());
      }
   }

   @Test
   void read_doesNotReturnAResyncWarning() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.lib.getScript("helper")).thenReturn("return 1;");

      ScriptLibraryController.ScriptLibraryFunctionDetail result =
         fixture.controller.read("helper", fixture.principal);

      assertNull(result.resyncWarning());
   }

   @Test
   void delete_refusesWhenAComponentScopedDependentExists() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.lib.getScript("helper")).thenReturn("return 1;");
      AssetEntry dependent = new AssetEntry(
         AssetRepository.COMPONENT_SCOPE, AssetEntry.Type.VIEWSHEET, "report", null);

      try(MockedStatic<DependencyTransformer> transformer = mockStatic(DependencyTransformer.class);
          MockedStatic<DependencyHandler> handler = mockStatic(DependencyHandler.class))
      {
         handler.when(DependencyHandler::getInstance).thenReturn(mock(DependencyHandler.class));
         transformer.when(() -> DependencyTransformer.getDependencies(componentScopedId("helper")))
            .thenReturn(List.<AssetObject>of(dependent));

         assertThrows(IllegalArgumentException.class,
                      () -> fixture.controller.delete("helper", false, fixture.principal));
      }

      verify(fixture.lib, never()).removeScript(anyString());
   }

   @Test
   void delete_looksUpDependentsUnderComponentScopeNotGlobalScope() throws Exception {
      Fixture fixture = new Fixture();
      fixture.stubRemovableScript("helper", "return 1;");

      // GLOBAL_SCOPE is the scope RemoveAssetController.checkScriptRemoveable's own (buggy) lookup
      // used, and the bug this test guards against: a lookup keyed there never matches a real
      // dependency record, so force=false would silently allow an unsafe delete.
      try(MockedStatic<DependencyTransformer> transformer = mockStatic(DependencyTransformer.class);
          MockedStatic<DependencyHandler> handler = mockStatic(DependencyHandler.class))
      {
         handler.when(DependencyHandler::getInstance).thenReturn(mock(DependencyHandler.class));
         transformer.when(() -> DependencyTransformer.getDependencies(anyString()))
            .thenReturn(List.of());

         assertDoesNotThrow(() -> fixture.controller.delete("helper", false, fixture.principal));

         transformer.verify(() -> DependencyTransformer.getDependencies(componentScopedId("helper")));
         transformer.verify(() -> DependencyTransformer.getDependencies(globalScopedId("helper")),
                            never());
      }

      verify(fixture.lib).removeScript("helper");
   }

   /** Bug #78735: deleting a caller must drop its edges to its callees, or deleting the callee is refused. */
   @Test
   void delete_removesTheDeletedFunctionsOutgoingDependencyEdges() throws Exception {
      Fixture fixture = new Fixture();
      fixture.stubRemovableScript("helper", "return other();");
      DependencyHandler dependencyHandler = mock(DependencyHandler.class);

      try(MockedStatic<DependencyHandler> handler = mockStatic(DependencyHandler.class);
          MockedStatic<DependencyTransformer> transformer = mockStatic(DependencyTransformer.class))
      {
         handler.when(DependencyHandler::getInstance).thenReturn(dependencyHandler);
         transformer.when(() -> DependencyTransformer.getDependencies(anyString()))
            .thenReturn(List.of());

         fixture.controller.delete("helper", false, fixture.principal);

         AssetEntry expectedEntry = new AssetEntry(
            AssetRepository.COMPONENT_SCOPE, AssetEntry.Type.SCRIPT, "helper", null);
         verify(dependencyHandler).updateScriptDependencies(
            eq("return other();"), isNull(), eq(expectedEntry));
      }
   }

   @Test
   void delete_allowsRemovalWhenNoDependentsExist() throws Exception {
      Fixture fixture = new Fixture();
      fixture.stubRemovableScript("helper", "return 1;");

      try(MockedStatic<DependencyTransformer> transformer = mockStatic(DependencyTransformer.class);
          MockedStatic<DependencyHandler> handler = mockStatic(DependencyHandler.class))
      {
         handler.when(DependencyHandler::getInstance).thenReturn(mock(DependencyHandler.class));
         transformer.when(() -> DependencyTransformer.getDependencies(anyString()))
            .thenReturn(List.of());

         assertDoesNotThrow(() -> fixture.controller.delete("helper", false, fixture.principal));
      }

      verify(fixture.lib).removeScript("helper");
      verify(fixture.lib).save();
   }

   /** Bug #80189: delete drops the SCRIPT grant so a same-name function cannot inherit it. */
   @Test
   void delete_removesTheScriptsPermissionGrant() throws Exception {
      Fixture fixture = new Fixture();
      fixture.stubRemovableScript("helper", "return 1;");

      try(MockedStatic<DependencyTransformer> transformer = mockStatic(DependencyTransformer.class);
          MockedStatic<DependencyHandler> handler = mockStatic(DependencyHandler.class))
      {
         handler.when(DependencyHandler::getInstance).thenReturn(mock(DependencyHandler.class));
         transformer.when(() -> DependencyTransformer.getDependencies(anyString()))
            .thenReturn(List.of());

         fixture.controller.delete("helper", false, fixture.principal);
      }

      verify(fixture.securityEngine).removePermission(ResourceType.SCRIPT, "helper");
   }

   @Test
   void delete_keepsTheGrantWhenTheDeleteIsRefused() throws Exception {
      Fixture fixture = new Fixture();
      fixture.stubRemovableScript("helper", "return 1;");

      try(MockedStatic<DependencyTransformer> transformer = mockStatic(DependencyTransformer.class)) {
         transformer.when(() -> DependencyTransformer.getDependencies(anyString()))
            .thenReturn(List.of(new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                               AssetEntry.Type.VIEWSHEET, "dash", null)));

         assertThrows(IllegalArgumentException.class,
                      () -> fixture.controller.delete("helper", false, fixture.principal));
      }

      verify(fixture.securityEngine, never()).removePermission(any(), anyString());
   }

   /** Bug #80189: rename moves an existing grant to the new name. */
   @Test
   void rename_movesTheScriptsPermissionGrant() throws Exception {
      Fixture fixture = new Fixture();
      fixture.stubRenamableScript("helper", FN_1);
      Permission grant = new Permission();
      when(fixture.securityEngine.getPermission(ResourceType.SCRIPT, "helper")).thenReturn(grant);

      fixture.controller.rename(
         "helper", new ScriptLibraryController.RenameScriptLibraryFunctionRequest("renamed"),
         fixture.principal);

      verify(fixture.securityEngine).setPermission(ResourceType.SCRIPT, "renamed", grant);
      verify(fixture.securityEngine).removePermission(ResourceType.SCRIPT, "helper");
   }

   /** Bug #80189: a grant-less source must not inherit a stale grant stored at the target. */
   @Test
   void rename_ofAGrantlessSourceClearsAStaleGrantAtTheTarget() throws Exception {
      Fixture fixture = new Fixture();
      fixture.stubRenamableScript("helper", FN_1);

      fixture.controller.rename(
         "helper", new ScriptLibraryController.RenameScriptLibraryFunctionRequest("renamed"),
         fixture.principal);

      verify(fixture.securityEngine).removePermission(ResourceType.SCRIPT, "renamed");
      verify(fixture.securityEngine, never()).setPermission(any(), anyString(), any());
   }

   @Test
   void update_refreshesTheOutgoingDependencyGraph() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.lib.getScript("helper")).thenReturn(FN_OTHER);

      DependencyHandler dependencyHandler = mock(DependencyHandler.class);

      try(MockedStatic<DependencyHandler> handler = mockStatic(DependencyHandler.class)) {
         handler.when(DependencyHandler::getInstance).thenReturn(dependencyHandler);

         fixture.controller.update(
            "helper",
            new ScriptLibraryController.UpdateScriptLibraryFunctionRequest(FN_1, null),
            fixture.principal);

         AssetEntry expectedEntry = new AssetEntry(
            AssetRepository.COMPONENT_SCOPE, AssetEntry.Type.SCRIPT, "helper", null);
         verify(dependencyHandler).updateScriptDependencies(
            eq(FN_OTHER), eq(FN_1), eq(expectedEntry));
      }

      verify(fixture.lib).setScript("helper", FN_1);
   }

   @Test
   void create_rejectsBlankText() throws Exception {
      Fixture fixture = new Fixture();

      assertThrows(IllegalArgumentException.class, () -> fixture.controller.create(
         new ScriptLibraryController.CreateScriptLibraryFunctionRequest("newFn", "   ", null),
         fixture.principal));

      verify(fixture.lib, never()).setScript(anyString(), anyString());
   }

   @Test
   void create_rejectsNullText() throws Exception {
      Fixture fixture = new Fixture();

      assertThrows(IllegalArgumentException.class, () -> fixture.controller.create(
         new ScriptLibraryController.CreateScriptLibraryFunctionRequest("newFn", null, null),
         fixture.principal));

      verify(fixture.lib, never()).setScript(anyString(), anyString());
   }

   @Test
   void update_rejectsBlankText() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.lib.getScript("helper")).thenReturn("return 1;");

      assertThrows(IllegalArgumentException.class, () -> fixture.controller.update(
         "helper",
         new ScriptLibraryController.UpdateScriptLibraryFunctionRequest("", null),
         fixture.principal));

      verify(fixture.lib, never()).setScript(anyString(), anyString());
   }

   @Test
   void rename_rejectsWhenNewNameAlreadyExists() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.lib.getScript("oldFn")).thenReturn("function oldFn(x) { return x; }");
      when(fixture.lib.getScript("existingFn")).thenReturn("function existingFn(x) { return x; }");

      assertThrows(IllegalArgumentException.class, () -> fixture.controller.rename(
         "oldFn",
         new ScriptLibraryController.RenameScriptLibraryFunctionRequest("existingFn"),
         fixture.principal));

      verify(fixture.lib, never()).renameScript(anyString(), anyString());
      // the pre-existing function under newName must not be clobbered
      assertEquals("function existingFn(x) { return x; }", fixture.lib.getScript("existingFn"));
   }

   @Test
   void rename_rejectsWhenOldNameDoesNotExist() throws Exception {
      Fixture fixture = new Fixture();

      assertThrows(IllegalArgumentException.class, () -> fixture.controller.rename(
         "missingFn",
         new ScriptLibraryController.RenameScriptLibraryFunctionRequest("newFn"),
         fixture.principal));

      verify(fixture.lib, never()).renameScript(anyString(), anyString());
   }

   @Test
   void rename_rejectsBlankNewName() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.lib.getScript("oldFn")).thenReturn("function oldFn(x) { return x; }");

      assertThrows(IllegalArgumentException.class, () -> fixture.controller.rename(
         "oldFn",
         new ScriptLibraryController.RenameScriptLibraryFunctionRequest("   "),
         fixture.principal));

      verify(fixture.lib, never()).renameScript(anyString(), anyString());
   }

   /**
    * LibManager.renameScript renames the function's own declaration (covered against a real
    * LibManager in LibManagerRenameDeclarationTest); the controller must not rewrite it again.
    */
   @Test
   void rename_rewritesTheFunctionsOwnDeclarationText() throws Exception {
      Fixture fixture = new Fixture();
      fixture.stubRenamableScript("oldFn", "function oldFn(x) { return x * 2; }");

      fixture.controller.rename(
         "oldFn",
         new ScriptLibraryController.RenameScriptLibraryFunctionRequest("newFn"),
         fixture.principal);

      verify(fixture.lib).renameScript("oldFn", "newFn");
      verify(fixture.lib, never()).setScript(anyString(), anyString());
      assertEquals("function newFn(x) { return x * 2; }", fixture.lib.getScript("newFn"));
      verify(fixture.lib).save();
   }

   /*
    * Bug #83315: the Script Library plugin writes made no ActionRecord, so Modification History
    * showed nothing for them while the Composer UI writes one.
    */

   /** What the product audit saw: the constructor arguments plus later status/error setters. */
   static final class Rec {
      Rec(List<?> a) {
         user = (String) a.get(0);
         action = (String) a.get(1);
         object = (String) a.get(2);
         type = (String) a.get(3);
         status = (String) a.get(5);
         error = (String) a.get(6);
      }

      Rec copy(Rec o) {
         user = o.user;
         action = o.action;
         object = o.object;
         type = o.type;
         status = o.status;
         error = o.error;
         return this;
      }

      String user, action, object, type, status, error;
   }

   /** Constructs ActionRecords as mocks that track the arguments and setters, writes go to records. */
   static MockedConstruction<ActionRecord> trackRecords(
      Audit audit, List<Rec> records)
   {
      Map<ActionRecord, Rec> state = new IdentityHashMap<>();
      doAnswer(i -> records.add(new Rec(List.of("", "", "", "", "", "", "")).copy(
         state.get(i.<ActionRecord>getArgument(0))))).when(audit).auditAction(any(), any());
      return mockConstruction(ActionRecord.class, (m, ctx) -> {
         Rec r = new Rec(ctx.arguments());
         state.put(m, r);
         doAnswer(i -> { r.status = i.getArgument(0); return null; }).when(m).setActionStatus(anyString());
         doAnswer(i -> { r.error = i.getArgument(0); return null; }).when(m).setActionError(anyString());
      });
   }

   private interface Call {
      void run() throws Exception;
   }

   /** Runs the call with Audit mocked; returns the records written (the call's exception is swallowed). */
   private static List<Rec> audited(Call call) {
      List<Rec> records = new ArrayList<>();
      Audit audit = mock(Audit.class);

      try(var ctor = trackRecords(audit, records);
          MockedStatic<Audit> auditStatic = mockStatic(Audit.class);
          MockedStatic<DependencyHandler> handler = mockStatic(DependencyHandler.class);
          MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class))
      {
         auditStatic.when(Audit::getInstance).thenReturn(audit);
         handler.when(DependencyHandler::getInstance).thenReturn(mock(DependencyHandler.class));
         dep.when(() -> DependencyTransformer.getDependencies(anyString()))
            .thenReturn(List.of());

         try {
            call.run();
         }
         catch(Exception ignored) {
         }
      }

      return records;
   }

   private static void assertRecord(Rec r, String action, String object, String status) {
      assertEquals(action, r.action);
      assertEquals(object, r.object);
      assertEquals("script", r.type);
      assertEquals(status, r.status);
      assertEquals("alice", r.user);
   }

   @Test
   void create_writesACreateRecordNamedScriptFunction() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.principal.getName()).thenReturn("alice");

      List<Rec> records = audited(() -> fixture.controller.create(
         createRequest("helper", FN_1), fixture.principal));

      assertEquals(1, records.size());
      assertRecord(records.get(0), "create", "Script Function/helper", ActionRecord.ACTION_STATUS_SUCCESS);
   }

   @Test
   void create_ofADuplicateNameWritesNoRecord() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.principal.getName()).thenReturn("alice");
      when(fixture.lib.getScript("helper")).thenReturn(FN_1);

      List<Rec> records = audited(() -> fixture.controller.create(
         createRequest("helper", FN_1), fixture.principal));

      assertTrue(records.isEmpty());
   }

   @Test
   void create_withPermissionDeniedWritesAFailureRecord() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.principal.getName()).thenReturn("alice");
      fixture.deny("helper", ResourceAction.WRITE);

      List<Rec> records = audited(() -> fixture.controller.create(
         createRequest("helper", FN_1), fixture.principal));

      assertEquals(1, records.size());
      assertRecord(records.get(0), "create", "Script Function/helper", ActionRecord.ACTION_STATUS_FAILURE);
   }

   @Test
   void create_withBlankNameOrTextWritesNoRecord() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.principal.getName()).thenReturn("alice");

      assertTrue(audited(() -> fixture.controller.create(
         createRequest("  ", FN_1), fixture.principal)).isEmpty());
      assertTrue(audited(() -> fixture.controller.create(
         createRequest("helper", " "), fixture.principal)).isEmpty());
   }

   @Test
   void update_writesAnEditRecordNamedScriptFunction() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.principal.getName()).thenReturn("alice");
      when(fixture.lib.getScript("helper")).thenReturn(FN_1);

      List<Rec> records = audited(() -> fixture.controller.update(
         "helper", new ScriptLibraryController.UpdateScriptLibraryFunctionRequest(FN_2, null),
         fixture.principal));

      assertEquals(1, records.size());
      assertRecord(records.get(0), "edit", "Script Function/helper", ActionRecord.ACTION_STATUS_SUCCESS);
   }

   @Test
   void update_ofAMissingFunctionWritesAFailureRecord() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.principal.getName()).thenReturn("alice");

      List<Rec> records = audited(() -> fixture.controller.update(
         "helper", new ScriptLibraryController.UpdateScriptLibraryFunctionRequest(FN_2, null),
         fixture.principal));

      assertEquals(1, records.size());
      assertRecord(records.get(0), "edit", "Script Function/helper", ActionRecord.ACTION_STATUS_FAILURE);
   }

   @Test
   void update_withBlankTextWritesNoRecord() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.principal.getName()).thenReturn("alice");
      when(fixture.lib.getScript("helper")).thenReturn(FN_1);

      assertTrue(audited(() -> fixture.controller.update(
         "helper", new ScriptLibraryController.UpdateScriptLibraryFunctionRequest(" ", null),
         fixture.principal)).isEmpty());
   }

   @Test
   void rename_writesARenameRecordNamedFromTheOldName() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.principal.getName()).thenReturn("alice");
      fixture.stubRenamableScript("oldFn", "function oldFn(x) { return x; }");

      List<Rec> records = audited(() -> fixture.controller.rename(
         "oldFn", new ScriptLibraryController.RenameScriptLibraryFunctionRequest("newFn"),
         fixture.principal));

      assertEquals(1, records.size());
      assertRecord(records.get(0), "rename", "Scripts/oldFn", ActionRecord.ACTION_STATUS_SUCCESS);
      assertTrue(records.get(0).error.contains("Scripts/newFn"));
   }

   @Test
   void rename_ontoAnExistingNameWritesNoRecord() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.principal.getName()).thenReturn("alice");
      when(fixture.lib.getScript("oldFn")).thenReturn("function oldFn(x) { return x; }");
      when(fixture.lib.getScript("existingFn")).thenReturn("function existingFn(x) { return x; }");

      List<Rec> records = audited(() -> fixture.controller.rename(
         "oldFn", new ScriptLibraryController.RenameScriptLibraryFunctionRequest("existingFn"),
         fixture.principal));

      assertTrue(records.isEmpty());
   }

   @Test
   void rename_whoseSaveThrowsWritesAFailureRecord() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.principal.getName()).thenReturn("alice");
      fixture.stubRenamableScript("oldFn", "function oldFn(x) { return x; }");
      doThrow(new IllegalStateException("disk full")).when(fixture.lib).save();

      List<Rec> records = audited(() -> fixture.controller.rename(
         "oldFn", new ScriptLibraryController.RenameScriptLibraryFunctionRequest("newFn"),
         fixture.principal));

      assertEquals(1, records.size());
      assertRecord(records.get(0), "rename", "Scripts/oldFn", ActionRecord.ACTION_STATUS_FAILURE);
      assertTrue(records.get(0).error.contains("disk full"));
   }

   @Test
   void rename_withBlankNewNameWritesNoRecord() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.principal.getName()).thenReturn("alice");

      assertTrue(audited(() -> fixture.controller.rename(
         "oldFn", new ScriptLibraryController.RenameScriptLibraryFunctionRequest(" "),
         fixture.principal)).isEmpty());
   }

   @Test
   void delete_writesADeleteRecordNamedScripts() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.principal.getName()).thenReturn("alice");
      fixture.stubRemovableScript("helper", FN_1);

      List<Rec> records = audited(() -> fixture.controller.delete(
         "helper", false, fixture.principal));

      assertEquals(1, records.size());
      assertRecord(records.get(0), "delete", "Scripts/helper", ActionRecord.ACTION_STATUS_SUCCESS);
   }

   @Test
   void delete_withPermissionDeniedWritesAFailureRecord() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.principal.getName()).thenReturn("alice");
      fixture.deny("helper", ResourceAction.DELETE);

      List<Rec> records = audited(() -> fixture.controller.delete(
         "helper", false, fixture.principal));

      assertEquals(1, records.size());
      assertRecord(records.get(0), "delete", "Scripts/helper", ActionRecord.ACTION_STATUS_FAILURE);
   }

   @Test
   void delete_refusedForDependentsWritesNoRecord() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.principal.getName()).thenReturn("alice");
      fixture.stubRemovableScript("helper", FN_1);
      List<Rec> records = new ArrayList<>();
      Audit audit = mock(Audit.class);

      try(var ctor = trackRecords(audit, records);
          MockedStatic<Audit> auditStatic = mockStatic(Audit.class);
          MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class))
      {
         auditStatic.when(Audit::getInstance).thenReturn(audit);
         dep.when(() -> DependencyTransformer.getDependencies(anyString()))
            .thenReturn(List.of(mock(AssetObject.class)));

         assertThrows(IllegalArgumentException.class,
                      () -> fixture.controller.delete("helper", false, fixture.principal));
      }

      assertTrue(records.isEmpty());
      verify(fixture.lib, never()).removeScript(anyString());
   }

   @Test
   void anAuditFailureDoesNotBreakTheWrite() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.principal.getName()).thenReturn("alice");
      Audit audit = mock(Audit.class);
      doThrow(new RuntimeException("audit down")).when(audit).auditAction(any(), any());

      try(var ctor = mockConstruction(ActionRecord.class);
          MockedStatic<Audit> auditStatic = mockStatic(Audit.class);
          MockedStatic<DependencyHandler> handler = mockStatic(DependencyHandler.class))
      {
         auditStatic.when(Audit::getInstance).thenReturn(audit);
         handler.when(DependencyHandler::getInstance).thenReturn(mock(DependencyHandler.class));

         assertNotNull(fixture.controller.create(createRequest("helper", FN_1), fixture.principal));
      }
   }

   private static ScriptLibraryController.CreateScriptLibraryFunctionRequest createRequest(
      String name, String text)
   {
      return new ScriptLibraryController.CreateScriptLibraryFunctionRequest(name, text, null);
   }

   private static void assertNothingWritten(Fixture fixture) throws Exception {
      verify(fixture.lib, never()).setScript(anyString(), anyString());
      verify(fixture.lib, never()).renameScript(anyString(), anyString());
      verify(fixture.lib, never()).save();
   }

   /*
    * Bug #79709: create/update/rename persisted names that are not identifiers and text that does
    * not compile.
    */

   @Test
   void create_rejectsNamesThatAreNotIdentifiers() throws Exception {
      for(String bad : new String[] { "fn-bad", "1x", "a b", "class", "function", "var", "a.b" }) {
         Fixture fixture = new Fixture();

         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> fixture.controller.create(createRequest(bad, FN_1), fixture.principal), bad);

         assertTrue(e.getMessage().startsWith(
            "name \"" + bad + "\" is not a valid JavaScript identifier"), e.getMessage());
         assertTrue(e.getMessage().endsWith("Nothing was saved."), e.getMessage());
         assertFalse(e.getMessage().contains("\n"));
         assertNothingWritten(fixture);
      }
   }

   @Test
   void create_acceptsIdentifierNames() throws Exception {
      for(String good : new String[] { "_a", "$a", "héllo", "你好", "a1", "let", "yield", "async" }) {
         Fixture fixture = new Fixture();

         try(MockedStatic<DependencyHandler> handler = mockStatic(DependencyHandler.class)) {
            handler.when(DependencyHandler::getInstance).thenReturn(mock(DependencyHandler.class));

            fixture.controller.create(createRequest(good, FN_1), fixture.principal);
         }

         verify(fixture.lib).setScript(good, FN_1);
      }
   }

   @Test
   void create_rejectsTextThatDoesNotCompile() throws Exception {
      Fixture fixture = new Fixture();
      doThrow(new Exception("Syntax error in script: unexpected token\nsecond line"))
         .when(fixture.checker).check("function (");

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> fixture.controller.create(createRequest("helper", "function ("), fixture.principal));

      assertEquals("text does not compile: Syntax error in script: unexpected token. " +
                   "Nothing was saved.", e.getMessage());
      assertNothingWritten(fixture);
   }

   @Test
   void update_rejectsTextThatDoesNotCompile_andLeavesTheFunctionUntouched() throws Exception {
      Fixture fixture = new Fixture();
      when(fixture.lib.getScript("helper")).thenReturn(FN_1);
      doThrow(new Exception("Syntax error in script: bad")).when(fixture.checker).check("function (");
      DependencyHandler dependencyHandler = mock(DependencyHandler.class);

      try(MockedStatic<DependencyHandler> handler = mockStatic(DependencyHandler.class)) {
         handler.when(DependencyHandler::getInstance).thenReturn(dependencyHandler);

         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> fixture.controller.update(
               "helper",
               new ScriptLibraryController.UpdateScriptLibraryFunctionRequest("function (", "c"),
               fixture.principal));

         assertTrue(e.getMessage().startsWith("text does not compile: "), e.getMessage());
      }

      verifyNoInteractions(dependencyHandler);
      verify(fixture.lib, never()).setScriptComment(anyString(), anyString());
      assertNothingWritten(fixture);
      assertEquals(FN_1, fixture.lib.getScript("helper"));
   }

   @Test
   void rename_rejectsNewNamesThatAreNotIdentifiers_andKeepsTheOldFunction() throws Exception {
      for(String bad : new String[] { "fn-bad", "1x", "a b", "class" }) {
         Fixture fixture = new Fixture();
         fixture.stubRenamableScript("oldFn", "function oldFn(x) { return x; }");

         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> fixture.controller.rename(
               "oldFn", new ScriptLibraryController.RenameScriptLibraryFunctionRequest(bad),
               fixture.principal), bad);

         assertTrue(e.getMessage().startsWith("newName \"" + bad + "\" is not a valid"),
                    e.getMessage());
         assertNothingWritten(fixture);
         assertEquals("function oldFn(x) { return x; }", fixture.lib.getScript("oldFn"));
      }
   }

   @Test
   void rename_rejectsWhenTheRewrittenTextDoesNotCompile() throws Exception {
      Fixture fixture = new Fixture();
      fixture.stubRenamableScript("oldFn", "function oldFn(x) { return x; }");
      doThrow(new Exception("Syntax error in script: bad")).when(fixture.checker)
         .check("function newFn(x) { return x; }");

      assertThrows(IllegalArgumentException.class, () -> fixture.controller.rename(
         "oldFn", new ScriptLibraryController.RenameScriptLibraryFunctionRequest("newFn"),
         fixture.principal));

      assertNothingWritten(fixture);
      assertEquals("function oldFn(x) { return x; }", fixture.lib.getScript("oldFn"));
   }

   @Test
   void legacyNamedFunction_staysReadableAndDeletable() throws Exception {
      Fixture fixture = new Fixture();
      fixture.stubRemovableScript("fn-legacy", "return 1;");

      assertEquals("return 1;", fixture.controller.read("fn-legacy", fixture.principal).text());

      try(MockedStatic<DependencyTransformer> transformer = mockStatic(DependencyTransformer.class);
          MockedStatic<DependencyHandler> handler = mockStatic(DependencyHandler.class))
      {
         handler.when(DependencyHandler::getInstance).thenReturn(mock(DependencyHandler.class));
         transformer.when(() -> DependencyTransformer.getDependencies(anyString()))
            .thenReturn(List.of());

         assertDoesNotThrow(() -> fixture.controller.delete("fn-legacy", false, fixture.principal));
      }

      verify(fixture.lib).removeScript("fn-legacy");
   }

   @Test
   void engineUnavailable_isNotReportedAsACompileError() throws Exception {
      Fixture fixture = new Fixture();
      doThrow(new IllegalStateException("Engine not initialized"))
         .when(fixture.checker).check(anyString());

      ResponseStatusException e = assertThrows(ResponseStatusException.class,
         () -> fixture.controller.create(createRequest("helper", FN_1), fixture.principal));

      assertEquals(HttpStatus.SERVICE_UNAVAILABLE, e.getStatusCode());
      assertTrue(e.getReason().contains("script engine is not available"), e.getReason());
      assertFalse(e.getReason().contains("does not compile"));
      assertNothingWritten(fixture);
   }

   @Test
   void diagnose_returnsNullForCompilingTextAndTheFailureOtherwise() throws Exception {
      Fixture fixture = new Fixture();
      assertNull(fixture.controller.diagnose(FN_1));

      Exception failure = new Exception("Syntax error in script: bad");
      doThrow(failure).when(fixture.checker).check("function (");

      ScriptLibraryController.SyntaxError error = fixture.controller.diagnose("function (");
      assertEquals("Syntax error in script: bad", error.message());
      assertEquals(0, error.line());
      assertEquals(0, error.column());
      assertSame(failure, error.cause());

      // check_script_library_syntax reports through the same helper
      ScriptLibraryController.CheckScriptSyntaxResult result = fixture.controller.checkSyntax(
         new ScriptLibraryController.CheckScriptSyntaxRequest("function ("));
      assertFalse(result.ok());
      assertEquals(error.message(), result.message());
   }

   /*
    * Bug #76932: every endpoint must check permission before existence. Otherwise a caller with no
    * permission on a name can tell whether it exists from the error ("no function named X" /
    * "already exists" vs "no permission"). Each case below denies permission and asserts the same
    * SecurityException comes back whether or not the name exists.
    */

   @Test
   void read_withoutPermission_failsTheSameWhetherOrNotTheNameExists() throws Exception {
      assertDeniedRegardlessOfExistence("helper", ResourceAction.READ,
                                        f -> f.controller.read("helper", f.principal));
   }

   @Test
   void create_withoutPermission_doesNotRevealThatTheNameIsTaken() throws Exception {
      assertDeniedRegardlessOfExistence("helper", ResourceAction.WRITE,
         f -> f.controller.create(
            new ScriptLibraryController.CreateScriptLibraryFunctionRequest(
               "helper", FN_1, null), f.principal));
   }

   @Test
   void update_withoutPermission_failsTheSameWhetherOrNotTheNameExists() throws Exception {
      assertDeniedRegardlessOfExistence("helper", ResourceAction.WRITE,
         f -> f.controller.update(
            "helper",
            new ScriptLibraryController.UpdateScriptLibraryFunctionRequest(FN_2, null),
            f.principal));
   }

   @Test
   void delete_withoutPermission_failsTheSameWhetherOrNotTheNameExists() throws Exception {
      assertDeniedRegardlessOfExistence("helper", ResourceAction.DELETE,
                                        f -> f.controller.delete("helper", false, f.principal));
   }

   @Test
   void rename_withoutPermissionOnOldName_failsTheSameWhetherOrNotItExists() throws Exception {
      assertDeniedRegardlessOfExistence("oldFn", ResourceAction.WRITE,
         f -> f.controller.rename(
            "oldFn", new ScriptLibraryController.RenameScriptLibraryFunctionRequest("newFn"),
            f.principal));
   }

   @Test
   void rename_withoutPermissionOnNewName_doesNotRevealThatItIsTaken() throws Exception {
      for(boolean newNameExists : new boolean[] { true, false }) {
         Fixture fixture = new Fixture();
         when(fixture.lib.getScript("oldFn")).thenReturn("function oldFn(x) { return x; }");
         when(fixture.lib.getScript("existingFn"))
            .thenReturn(newNameExists ? "function existingFn(x) { return x; }" : null);
         fixture.deny("existingFn", ResourceAction.WRITE);

         SecurityException e = assertThrows(SecurityException.class, () -> fixture.controller.rename(
            "oldFn", new ScriptLibraryController.RenameScriptLibraryFunctionRequest("existingFn"),
            fixture.principal));

         assertEquals("No WRITE permission on script library function 'existingFn'.",
                      e.getMessage());
         verify(fixture.lib, never()).renameScript(anyString(), anyString());
      }
   }

   private interface ControllerCall {
      void call(Fixture fixture) throws Exception;
   }

   private static void assertDeniedRegardlessOfExistence(String name, ResourceAction action,
                                                         ControllerCall call)
      throws Exception
   {
      for(boolean exists : new boolean[] { true, false }) {
         Fixture fixture = new Fixture();
         when(fixture.lib.getScript(name)).thenReturn(exists ? "return 1;" : null);
         fixture.deny(name, action);

         SecurityException e = assertThrows(SecurityException.class, () -> call.call(fixture),
                                            "exists=" + exists);
         assertEquals("No " + action + " permission on script library function '" + name + "'.",
                      e.getMessage(), "exists=" + exists);
         verify(fixture.lib, never()).setScript(anyString(), anyString());
         verify(fixture.lib, never()).removeScript(anyString());
         verify(fixture.lib, never()).save();
      }
   }

   private static String componentScopedId(String name) {
      return new AssetEntry(AssetRepository.COMPONENT_SCOPE, AssetEntry.Type.SCRIPT, name, null)
         .toIdentifier();
   }

   private static String globalScopedId(String name) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCRIPT, name, null)
         .toIdentifier();
   }

   /** The controller with every collaborator mocked, and every permission granted by default. */
   private static final class Fixture {
      Fixture() throws Exception {
         when(securityEngine.checkPermission(any(), eq(ResourceType.SCRIPT), anyString(),
                                             any(ResourceAction.class))).thenReturn(true);
         when(libManagerProvider.getManager(any(Principal.class))).thenReturn(lib);
         controller = new ScriptLibraryController(libManagerProvider, securityEngine, checker);
      }

      // lib is a mock: make removeScript take effect, as the controller now verifies it did
      void stubRemovableScript(String name, String text) {
         AtomicReference<String> current = new AtomicReference<>(text);
         when(lib.getScript(name)).thenAnswer(i -> current.get());
         doAnswer(i -> {
            current.set(null);
            return null;
         }).when(lib).removeScript(name);
      }

      // lib is a mock: make renameScript/setScript take effect, as the controller verifies it
      void stubRenamableScript(String name, String text) {
         Map<String, String> scripts = new HashMap<>();
         scripts.put(name, text);
         when(lib.getScript(anyString())).thenAnswer(i -> scripts.get(i.<String>getArgument(0)));
         doAnswer(i -> {
            String oldName = i.getArgument(0);
            String newName = i.getArgument(1);
            // LibManager.renameScript renames the declaration itself
            scripts.put(newName, LibManager.renameFunctionDeclaration(
               oldName, newName, scripts.remove(oldName)));
            return null;
         }).when(lib).renameScript(anyString(), anyString());
         doAnswer(i -> {
            scripts.put(i.getArgument(0), i.getArgument(1));
            return null;
         }).when(lib).setScript(anyString(), anyString());
      }

      void deny(String name, ResourceAction action) throws Exception {
         when(securityEngine.checkPermission(any(), eq(ResourceType.SCRIPT), eq(name),
                                             eq(action))).thenReturn(false);
      }

      final LibManagerProvider libManagerProvider = mock(LibManagerProvider.class);
      final SecurityEngine securityEngine = mock(SecurityEngine.class);
      final LibManager lib = mock(LibManager.class);
      final Principal principal = mock(Principal.class);
      final ScriptLibraryController.ScriptSyntaxChecker checker =
         mock(ScriptLibraryController.ScriptSyntaxChecker.class);
      final ScriptLibraryController controller;
   }
}
