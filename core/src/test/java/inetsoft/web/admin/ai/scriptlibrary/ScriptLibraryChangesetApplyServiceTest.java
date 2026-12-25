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
package inetsoft.web.admin.ai.scriptlibrary;

import inetsoft.report.LibManager;
import inetsoft.report.LibManagerProvider;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetObject;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.DependencyHandler;
import inetsoft.uql.asset.sync.DependencyTransformer;
import inetsoft.util.Tool;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.admin.ai.AdminBackupService;
import inetsoft.web.admin.ai.AdminChangesetApplyService;
import inetsoft.web.admin.ai.RollbackFailure;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.quality.Strictness;

import java.security.Principal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Covers {@link ScriptLibraryChangesetApplyService#apply}: the plan-hash/reviewOutcome/
 * acknowledgeIrreversibleDelete gates, a successful apply for each verb, the dependency-check
 * refuse/force-allow gate carried through from preview to apply, and rollback of a verified
 * {@code create} when a later change in the same changeset fails verification -- exercising the
 * class javadoc's "delete IS fully compensable" claim indirectly (an undone create is the same
 * "capture, mutate, replay" shape a rolled-back delete uses).
 *
 * <p>{@link LibManager} is backed by a small in-memory fake (two {@code Map}s keyed by script
 * name), the same approach {@code ShapeChangesetApplyServiceTest} uses for its own {@code
 * DataSpace} fake -- {@code LibManager} is stateful across {@code setScript}/{@code
 * renameScript}/{@code removeScript}/{@code save}, and asserting real before/after state is more
 * robust here than chaining argument captors. Audit writes are not mocked: {@code writeAudit}
 * swallows every exception internally (logs and continues), so an unmocked {@code Audit.getInstance()}
 * failing in this unit test environment does not affect any assertion below.
 */
@Tag("core")
@ExtendWith(MockitoExtension.class)
class ScriptLibraryChangesetApplyServiceTest {
   @Mock private LibManagerProvider libManagerProvider;
   @Mock private LibManager lib;
   @Mock private SecurityEngine securityEngine;
   @Mock private AdminBackupService backupService;
   @Mock private Principal user;

   private final Map<String, String> scripts = new HashMap<>();
   private final Map<String, String> comments = new HashMap<>();
   private ScriptLibraryService scriptLibraryService;
   private ScriptLibraryChangePlanService planService;
   private ScriptLibraryChangesetApplyService service;
   private MockedStatic<Tool> tool;
   private MockedStatic<DependencyHandler> dependencyStatic;
   private final DependencyHandler dependencyHandler = mock(DependencyHandler.class);

   @BeforeEach
   void setUp() throws Exception {
      lenient().when(libManagerProvider.getManager(any(Principal.class))).thenReturn(lib);
      scriptLibraryService = new ScriptLibraryService(libManagerProvider, securityEngine);
      // the save gate's syntax check needs the live script engine, absent here; these tests are about
      // plan/apply behavior, not text validity (ScriptLibraryValidatorTest and the bad-input cases cover that)
      planService = new ScriptLibraryChangePlanService(scriptLibraryService);
      planService.setSyntaxChecker(text -> {});
      service = new ScriptLibraryChangesetApplyService(planService, scriptLibraryService,
                                                       libManagerProvider, backupService);

      lenient().when(securityEngine.checkPermission(
         eq(user), eq(ResourceType.SCRIPT), anyString(), eq(ResourceAction.ADMIN)))
         .thenReturn(true);
      lenient().when(backupService.backup(anyString())).thenReturn("admin-snapshot/ref");

      tool = mockStatic(Tool.class, withSettings().strictness(Strictness.LENIENT)
         .defaultAnswer(Answers.CALLS_REAL_METHODS));
      tool.when(() -> Tool.encryptPassword(anyString()))
         .thenAnswer(inv -> "TKN:" + inv.getArgument(0));
      tool.when(Tool::getHost).thenReturn("test-host");

      dependencyStatic = mockStatic(DependencyHandler.class);
      dependencyStatic.when(DependencyHandler::getInstance).thenReturn(dependencyHandler);

      wireLibManagerFake();
   }

   @AfterEach
   void tearDown() {
      dependencyStatic.close();
      tool.close();
   }

   /** Bug #78735: a created function's body edges are recorded, as an update does. */
   @Test void applyOfACreateRecordsTheNewBodysDependencies() throws Exception {
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_CREATE, "caller");
      c.setText("return callee();");
      ScriptLibraryApplyRequest req = applyRequest(hashOf(c), null, null, c);

      ScriptLibraryApplyResult result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      AssetEntry expectedEntry = new AssetEntry(
         AssetRepository.COMPONENT_SCOPE, AssetEntry.Type.SCRIPT, "caller", null);
      verify(dependencyHandler).updateScriptDependencies(
         isNull(), eq("return callee();"), eq(expectedEntry));
   }

   /** Bug #78735: applying a delete drops the function's outgoing edges, so its callees can be deleted. */
   @Test void applyOfADeleteRemovesTheDeletedFunctionsOutgoingEdges() throws Exception {
      scripts.put("caller", "return callee();");
      comments.put("caller", "desc");
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_DELETE, "caller");

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         dep.when(() -> DependencyTransformer.getDependencies(anyString())).thenReturn(List.of());
         ScriptLibraryApplyRequest req = applyRequest(hashOf(c), "looks good", true, c);

         ScriptLibraryApplyResult result = service.apply(req, user);

         assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      }

      AssetEntry expectedEntry = new AssetEntry(
         AssetRepository.COMPONENT_SCOPE, AssetEntry.Type.SCRIPT, "caller", null);
      verify(dependencyHandler).updateScriptDependencies(
         eq("return callee();"), isNull(), eq(expectedEntry));
   }

   /*
    * Bug #83315: an apply wrote only an AdminChangeRecord, never the ActionRecord Modification
    * History lists. A rollback writes no ActionRecord (the UI has no undo to mirror).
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
   static org.mockito.MockedConstruction<ActionRecord> trackRecords(
      Audit audit, List<Rec> records)
   {
      Map<ActionRecord, Rec> state = new java.util.IdentityHashMap<>();
      doAnswer(i -> records.add(new Rec(List.of("", "", "", "", "", "", "")).copy(
         state.get(i.<ActionRecord>getArgument(0))))).when(audit).auditAction(any(), any());
      return mockConstruction(ActionRecord.class, (m, ctx) -> {
         Rec r = new Rec(ctx.arguments());
         state.put(m, r);
         doAnswer(i -> { r.status = i.getArgument(0); return null; }).when(m).setActionStatus(anyString());
         doAnswer(i -> { r.error = i.getArgument(0); return null; }).when(m).setActionError(anyString());
      });
   }

   private List<Rec> audited(ScriptLibraryApplyRequest req)
      throws Exception
   {
      List<Rec> records = new ArrayList<>();
      Audit audit = mock(Audit.class);

      try(var ctor = trackRecords(audit, records);
          MockedStatic<Audit> auditStatic = mockStatic(Audit.class))
      {
         auditStatic.when(Audit::getInstance).thenReturn(audit);
         service.apply(req, user);
      }

      return records;
   }

   private void assertRecord(Rec r, String action, String object, String status) {
      assertEquals(action, r.action);
      assertEquals(object, r.object);
      assertEquals("script", r.type);
      assertEquals(status, r.status);
      assertEquals("alice", r.user);
   }

   @Test void applyOfACreateWritesACreateActionRecord() throws Exception {
      when(user.getName()).thenReturn("alice");
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_CREATE, "fn");
      c.setText("return 1;");
      List<Rec> records = audited(applyRequest(hashOf(c), null, null, c));

      assertEquals(1, records.size());
      assertRecord(records.get(0), "create", "Script Function/fn", ActionRecord.ACTION_STATUS_SUCCESS);
   }

   @Test void applyOfAnUpdateWritesAnEditActionRecord() throws Exception {
      when(user.getName()).thenReturn("alice");
      scripts.put("fn", "return 1;");
      comments.put("fn", "old");
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_UPDATE, "fn");
      c.setDescription("new");
      List<Rec> records = audited(applyRequest(hashOf(c), null, null, c));

      assertEquals(1, records.size());
      assertRecord(records.get(0), "edit", "Script Function/fn", ActionRecord.ACTION_STATUS_SUCCESS);
   }

   @Test void applyOfARenameWritesARenameActionRecordNamedFromTheOldName() throws Exception {
      when(user.getName()).thenReturn("alice");
      scripts.put("old", "function old() { return 1; }");
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_RENAME, "old");
      c.setNewName("newName");
      List<Rec> records = audited(applyRequest(hashOf(c), null, null, c));

      assertEquals(1, records.size());
      assertRecord(records.get(0), "rename", "Scripts/old", ActionRecord.ACTION_STATUS_SUCCESS);
      assertTrue(records.get(0).error.contains("Scripts/newName"));
   }

   @Test void applyOfADeleteWritesADeleteActionRecord() throws Exception {
      when(user.getName()).thenReturn("alice");
      scripts.put("fn", "return 1;");
      comments.put("fn", "d");
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_DELETE, "fn");
      List<Rec> records;

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         dep.when(() -> DependencyTransformer.getDependencies(anyString())).thenReturn(List.of());
         String hash = hashOf(c);
         records = audited(applyRequest(hash, "ok", true, c));
      }

      assertEquals(1, records.size());
      assertRecord(records.get(0), "delete", "Scripts/fn", ActionRecord.ACTION_STATUS_SUCCESS);
   }

   @Test void applyWhoseVerificationFailsWritesAFailureActionRecord() throws Exception {
      when(user.getName()).thenReturn("alice");
      scripts.put("fn", "return 1;");
      comments.put("fn", "d");
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_DELETE, "fn");
      doAnswer(inv -> null).when(lib).removeScript("fn");
      List<Rec> records;

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         dep.when(() -> DependencyTransformer.getDependencies(anyString())).thenReturn(List.of());
         records = audited(applyRequest(hashOf(c), "ok", true, c));
      }


      assertEquals(1, records.size());
      assertRecord(records.get(0), "delete", "Scripts/fn", ActionRecord.ACTION_STATUS_FAILURE);
   }

   @Test void applyRefusedBeforeAnyMutationWritesNoActionRecord() throws Exception {
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_CREATE, "fn");
      c.setText("return 1;");
      ScriptLibraryApplyRequest stale = applyRequest("not-the-real-hash", null, null, c);
      Audit audit = mock(Audit.class);

      try(MockedStatic<Audit> auditStatic = mockStatic(Audit.class)) {
         auditStatic.when(Audit::getInstance).thenReturn(audit);
         assertThrows(AdminChangesetApplyService.PlanHashMismatchException.class,
                      () -> service.apply(stale, user));
      }

      verifyNoInteractions(audit);
   }

   @Test void aRollbackWritesNoActionRecordBeyondTheApplyRows() throws Exception {
      when(user.getName()).thenReturn("alice");
      scripts.put("keep", "return 1;");
      comments.put("keep", "desc");
      ScriptLibraryChangeRequest create = change(ScriptLibraryChangeRequest.VERB_CREATE, "newScript");
      create.setText("return 2;");
      ScriptLibraryChangeRequest delete = change(ScriptLibraryChangeRequest.VERB_DELETE, "keep");
      doAnswer(inv -> null).when(lib).removeScript("keep");
      List<Rec> records;

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         dep.when(() -> DependencyTransformer.getDependencies(anyString())).thenReturn(List.of());
         String hash = hashOf(create, delete);
         records = audited(applyRequest(hash, "ok", true, create, delete));
      }

      // the create (verified, then undone) and the failed delete; the undo adds nothing
      assertEquals(2, records.size());
      assertRecord(records.get(0), "create", "Script Function/newScript", ActionRecord.ACTION_STATUS_SUCCESS);
      assertRecord(records.get(1), "delete", "Scripts/keep", ActionRecord.ACTION_STATUS_FAILURE);
   }

   private void wireLibManagerFake() {
      try {
         lenient().when(lib.runAtomically(any())).thenAnswer(
            inv -> ((java.util.concurrent.Callable<?>) inv.getArgument(0)).call());
      }
      catch(Exception e) {
         throw new IllegalStateException(e);
      }

      lenient().when(lib.getScript(anyString())).thenAnswer(inv -> scripts.get(inv.getArgument(0)));
      lenient().when(lib.getScriptComment(anyString()))
         .thenAnswer(inv -> comments.get(inv.getArgument(0)));
      lenient().doAnswer(inv -> {
         scripts.put(inv.getArgument(0), inv.getArgument(1));
         return null;
      }).when(lib).setScript(anyString(), anyString());
      lenient().doAnswer(inv -> {
         comments.put(inv.getArgument(0), inv.getArgument(1));
         return null;
      }).when(lib).setScriptComment(anyString(), anyString());
      lenient().doAnswer(inv -> {
         String oldName = inv.getArgument(0);
         String newName = inv.getArgument(1);
         scripts.put(newName, LibManager.renameFunctionDeclaration(
            oldName, newName, scripts.remove(oldName)));

         if(comments.containsKey(oldName)) {
            comments.put(newName, comments.remove(oldName));
         }

         return null;
      }).when(lib).renameScript(anyString(), anyString());
      lenient().doAnswer(inv -> {
         String name = inv.getArgument(0);
         scripts.remove(name);
         comments.remove(name);
         return null;
      }).when(lib).removeScript(anyString());
   }

   private static ScriptLibraryChangeRequest change(String verb, String name) {
      ScriptLibraryChangeRequest c = new ScriptLibraryChangeRequest();
      c.setVerb(verb);
      c.setName(name);
      return c;
   }

   private static ScriptLibraryChangePlanRequest request(ScriptLibraryChangeRequest... changes) {
      ScriptLibraryChangePlanRequest req = new ScriptLibraryChangePlanRequest();
      req.setTask("test task");
      req.setChanges(List.of(changes));
      return req;
   }

   private static ScriptLibraryApplyRequest applyRequest(String hash, String reviewOutcome,
                                                         Boolean acknowledgeIrreversibleDelete,
                                                         ScriptLibraryChangeRequest... changes)
   {
      ScriptLibraryApplyRequest req = new ScriptLibraryApplyRequest();
      req.setTask("test task");
      req.setChanges(List.of(changes));
      req.setPlanHash(hash);
      req.setReviewOutcome(reviewOutcome);
      req.setAcknowledgeIrreversibleDelete(acknowledgeIrreversibleDelete);
      return req;
   }

   private String hashOf(ScriptLibraryChangeRequest... changes) throws Exception {
      return planService.resolve(request(changes), user).planHash();
   }

   // -------------------------------------------------------------------------
   // hash / reviewOutcome / acknowledgeIrreversibleDelete gates
   // -------------------------------------------------------------------------

   @Test void applyThrowsPlanHashMismatchOnStaleHash() {
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_CREATE, "a");
      ScriptLibraryApplyRequest req = applyRequest("not-the-real-hash", null, null, c);

      assertThrows(AdminChangesetApplyService.PlanHashMismatchException.class,
         () -> service.apply(req, user));
   }

   @Test void applyOfALowRiskChangeNeverRequiresReviewOutcome() throws Exception {
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_CREATE, "a");
      String hash = hashOf(c);
      ScriptLibraryApplyRequest req = applyRequest(hash, null, null, c);

      ScriptLibraryApplyResult result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
   }

   @Test void applyOfADeleteRequiresReviewOutcomeBecauseItIsHighRisk() throws Exception {
      scripts.put("a", "return 1;");
      comments.put("a", "desc");
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_DELETE, "a");

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         dep.when(() -> DependencyTransformer.getDependencies(anyString())).thenReturn(List.of());
         String hash = hashOf(c);
         ScriptLibraryApplyRequest req = applyRequest(hash, "  ", true, c);

         IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
            () -> service.apply(req, user));
         assertTrue(ex.getMessage().contains("reviewOutcome"), ex.getMessage());
      }
   }

   @Test void applyOfADeleteRequiresAcknowledgeIrreversibleDelete() throws Exception {
      scripts.put("a", "return 1;");
      comments.put("a", "desc");
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_DELETE, "a");

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         dep.when(() -> DependencyTransformer.getDependencies(anyString())).thenReturn(List.of());
         String hash = hashOf(c);
         ScriptLibraryApplyRequest req = applyRequest(hash, "looks good", null, c);

         IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
            () -> service.apply(req, user));
         assertTrue(ex.getMessage().contains("acknowledgeIrreversibleDelete"), ex.getMessage());
      }
   }

   // -------------------------------------------------------------------------
   // success, per verb
   // -------------------------------------------------------------------------

   @Test void appliesACreateAndStoresTheScriptAndComment() throws Exception {
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_CREATE, "newScript");
      c.setDescription("does a thing");
      c.setText("return 1;");
      String hash = hashOf(c);
      ScriptLibraryApplyRequest req = applyRequest(hash, null, null, c);

      ScriptLibraryApplyResult result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      assertEquals("return 1;", scripts.get("newScript"));
      assertEquals("does a thing", comments.get("newScript"));
   }

   @Test void appliesARenameAndMovesAnExistingPermissionGrant() throws Exception {
      scripts.put("old", "function old() { return 1; }");
      comments.put("old", "desc");
      inetsoft.sree.security.Permission grant = new inetsoft.sree.security.Permission();
      when(securityEngine.getPermission(ResourceType.SCRIPT, "old")).thenReturn(grant);
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_RENAME, "old");
      c.setNewName("newName");
      String hash = hashOf(c);
      ScriptLibraryApplyRequest req = applyRequest(hash, null, null, c);

      ScriptLibraryApplyResult result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      assertFalse(scripts.containsKey("old"));
      // Bug #78583: the function's own declaration is renamed too
      assertEquals("function newName() { return 1; }", scripts.get("newName"));
      verify(securityEngine).removePermission(ResourceType.SCRIPT, "old");
      verify(securityEngine).setPermission(ResourceType.SCRIPT, "newName", grant);
      // a rename queues an asynchronous caller rewrite: the snapshot is still taken
      assertEquals("admin-snapshot/ref", result.backupRef());
      verify(backupService).backup(anyString());
   }

   /** Bug #80189: a grant-less source renamed onto a stale grant must not inherit it. */
   @Test void appliesARenameOfAGrantlessSourceClearingAStaleGrantAtTheTarget() throws Exception {
      scripts.put("old", "function old() { return 1; }");
      inetsoft.sree.security.Permission stale = new inetsoft.sree.security.Permission();
      lenient().when(securityEngine.getPermission(ResourceType.SCRIPT, "old")).thenReturn(null);
      when(securityEngine.getPermission(ResourceType.SCRIPT, "newName")).thenReturn(stale);
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_RENAME, "old");
      c.setNewName("newName");

      ScriptLibraryApplyResult result = service.apply(applyRequest(hashOf(c), null, null, c), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      verify(securityEngine).removePermission(ResourceType.SCRIPT, "newName");
      verify(securityEngine, never()).setPermission(any(), anyString(), any());
   }

   @Test void appliesARenameWithNoGrantAnywhereDoesNotTouchPermissions() throws Exception {
      scripts.put("old", "function old() { return 1; }");
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_RENAME, "old");
      c.setNewName("newName");

      service.apply(applyRequest(hashOf(c), null, null, c), user);

      verify(securityEngine, never()).removePermission(any(), anyString());
      verify(securityEngine, never()).setPermission(any(), anyString(), any());
   }

   /** Bug #80189: rolling back restores the target grant the rename cleared. */
   @Test void rollbackOfARenameRestoresTheClearedTargetGrant() throws Exception {
      scripts.put("old", "function old() { return 1; }");
      scripts.put("keep", "return 1;");
      inetsoft.sree.security.Permission stale = new inetsoft.sree.security.Permission();
      lenient().when(securityEngine.getPermission(ResourceType.SCRIPT, "old")).thenReturn(null);
      when(securityEngine.getPermission(ResourceType.SCRIPT, "newName")).thenReturn(stale);
      ScriptLibraryChangeRequest rename = change(ScriptLibraryChangeRequest.VERB_RENAME, "old");
      rename.setNewName("newName");
      ScriptLibraryChangeRequest delete = change(ScriptLibraryChangeRequest.VERB_DELETE, "keep");

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         dep.when(() -> DependencyTransformer.getDependencies(anyString())).thenReturn(List.of());
         ScriptLibraryApplyRequest req =
            applyRequest(hashOf(rename, delete), "looks good", true, rename, delete);
         doAnswer(inv -> null).when(lib).removeScript("keep");

         ScriptLibraryApplyResult result = service.apply(req, user);

         assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
         verify(securityEngine).removePermission(ResourceType.SCRIPT, "newName");
         verify(securityEngine).setPermission(ResourceType.SCRIPT, "newName", stale);
      }
   }

   @Test void appliesAnUpdateChangingOnlyTheDescription() throws Exception {
      scripts.put("a", "return 1;");
      comments.put("a", "old desc");
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_UPDATE, "a");
      c.setDescription("new desc");
      String hash = hashOf(c);
      ScriptLibraryApplyRequest req = applyRequest(hash, null, null, c);

      ScriptLibraryApplyResult result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      assertEquals("return 1;", scripts.get("a"), "update must never touch the script body");
      assertEquals("new desc", comments.get("a"));
   }

   @Test void appliesADeleteRemovingTheScript() throws Exception {
      scripts.put("a", "return 1;");
      comments.put("a", "desc");
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_DELETE, "a");

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         dep.when(() -> DependencyTransformer.getDependencies(anyString())).thenReturn(List.of());
         String hash = hashOf(c);
         ScriptLibraryApplyRequest req = applyRequest(hash, "looks good", true, c);

         ScriptLibraryApplyResult result = service.apply(req, user);

         assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
         assertFalse(scripts.containsKey("a"));
         // Bug #81072: a delete has an exact in-process undo, so no snapshot is taken
         assertNull(result.backupRef());
         verify(backupService, never()).backup(anyString());
      }
   }

   /** Bug #79920: a delete removes the script's SCRIPT grants so a same-name script cannot inherit them. */
   @Test void appliesADeleteRemovingTheScriptsPermissionGrant() throws Exception {
      scripts.put("a", "return 1;");
      comments.put("a", "desc");
      inetsoft.sree.security.Permission grant = new inetsoft.sree.security.Permission();
      when(securityEngine.getPermission(ResourceType.SCRIPT, "a")).thenReturn(grant);
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_DELETE, "a");

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         dep.when(() -> DependencyTransformer.getDependencies(anyString())).thenReturn(List.of());
         ScriptLibraryApplyResult result =
            service.apply(applyRequest(hashOf(c), "looks good", true, c), user);

         assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
         verify(securityEngine).removePermission(ResourceType.SCRIPT, "a");
      }
   }

   @Test void applyOfADeleteWithNoGrantDoesNotTouchPermissions() throws Exception {
      scripts.put("a", "return 1;");
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_DELETE, "a");

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         dep.when(() -> DependencyTransformer.getDependencies(anyString())).thenReturn(List.of());
         service.apply(applyRequest(hashOf(c), "looks good", true, c), user);

         verify(securityEngine, never()).removePermission(any(), anyString());
      }
   }

   /** Bug #79920: rolling back a failed changeset restores a deleted script together with its grant. */
   @Test void rollbackOfADeleteRestoresTheScriptsPermissionGrant() throws Exception {
      scripts.put("gone", "return 1;");
      scripts.put("keep", "return 2;");
      inetsoft.sree.security.Permission grant = new inetsoft.sree.security.Permission();
      when(securityEngine.getPermission(ResourceType.SCRIPT, "gone")).thenReturn(grant);
      ScriptLibraryChangeRequest first = change(ScriptLibraryChangeRequest.VERB_DELETE, "gone");
      ScriptLibraryChangeRequest second = change(ScriptLibraryChangeRequest.VERB_DELETE, "keep");

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         dep.when(() -> DependencyTransformer.getDependencies(anyString())).thenReturn(List.of());
         ScriptLibraryApplyRequest req =
            applyRequest(hashOf(first, second), "looks good", true, first, second);
         // the second delete never removes "keep", so it fails verification and the first is undone
         doAnswer(inv -> null).when(lib).removeScript("keep");

         ScriptLibraryApplyResult result = service.apply(req, user);

         assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
         assertTrue(scripts.containsKey("gone"));
         verify(securityEngine).removePermission(ResourceType.SCRIPT, "gone");
         verify(securityEngine).setPermission(ResourceType.SCRIPT, "gone", grant);
         // the failed delete's own grant is never touched
         verify(securityEngine, never()).removePermission(ResourceType.SCRIPT, "keep");
      }
   }

   /** Bug #79920: a grant-removal failure does not fail the delete, and is reported as an advisory. */
   @Test void applyOfADeleteStaysAppliedWhenGrantRemovalFailsAndReportsAnAdvisory() throws Exception {
      scripts.put("a", "return 1;");
      inetsoft.sree.security.Permission grant = new inetsoft.sree.security.Permission();
      when(securityEngine.getPermission(ResourceType.SCRIPT, "a")).thenReturn(grant);
      doThrow(new IllegalStateException("perm boom"))
         .when(securityEngine).removePermission(ResourceType.SCRIPT, "a");
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_DELETE, "a");

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         dep.when(() -> DependencyTransformer.getDependencies(anyString())).thenReturn(List.of());
         ScriptLibraryApplyResult result =
            service.apply(applyRequest(hashOf(c), "looks good", true, c), user);

         assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
         assertFalse(scripts.containsKey("a"));
         String advisory = result.results().get(0).advisory();
         assertNotNull(advisory);
         assertTrue(advisory.contains("permission grants"), advisory);
      }
   }

   // -------------------------------------------------------------------------
   // dependency-check refuse/force-allow, carried from preview through to apply
   // -------------------------------------------------------------------------

   @Test void applyRefusesADeleteWithDependentsWhenForceIsNotSet() throws Exception {
      scripts.put("a", "return 1;");
      comments.put("a", "desc");
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_DELETE, "a");

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         AssetObject dependent = mock(AssetObject.class);
         dep.when(() -> DependencyTransformer.getDependencies(anyString()))
            .thenReturn(List.of(dependent));

         // Preview-time resolve() also refuses (no hash to obtain), matching production: a caller
         // can never even reach apply() with a valid hash for a forceless dependent delete.
         assertThrows(IllegalArgumentException.class, () -> hashOf(c));
      }
   }

   @Test void applyAllowsADeleteWithDependentsWhenForceIsSet() throws Exception {
      scripts.put("a", "return 1;");
      comments.put("a", "desc");
      ScriptLibraryChangeRequest c = change(ScriptLibraryChangeRequest.VERB_DELETE, "a");
      c.setForce(true);

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         AssetObject dependent = mock(AssetObject.class);
         dep.when(() -> DependencyTransformer.getDependencies(anyString()))
            .thenReturn(List.of(dependent));
         String hash = hashOf(c);
         ScriptLibraryApplyRequest req = applyRequest(hash, "looks good", true, c);

         ScriptLibraryApplyResult result = service.apply(req, user);

         assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
         assertFalse(scripts.containsKey("a"));
         String advisory = result.results().get(0).advisory();
         assertNotNull(advisory);
         assertTrue(advisory.contains("still used by"), advisory);
      }
   }

   // -------------------------------------------------------------------------
   // rollback
   // -------------------------------------------------------------------------

   @Test void rollsBackAnEarlierVerifiedCreateWhenALaterDeleteFailsVerification() throws Exception {
      scripts.put("keep", "return 1;");
      comments.put("keep", "desc");
      ScriptLibraryChangeRequest create = change(ScriptLibraryChangeRequest.VERB_CREATE, "newScript");
      create.setText("return 2;");
      ScriptLibraryChangeRequest delete = change(ScriptLibraryChangeRequest.VERB_DELETE, "keep");

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         dep.when(() -> DependencyTransformer.getDependencies(anyString())).thenReturn(List.of());
         String hash = hashOf(create, delete);
         ScriptLibraryApplyRequest req = applyRequest(hash, "looks good", true, create, delete);

         // The delete's own removeScript call reports success but never actually removes the
         // script (fake left in place) -- forces a STATUS_FAILED verification on the second entry
         // without throwing, the same "verification failure, not an exception" shape
         // ShapeChangesetApplyServiceTest exercises for its own compensable delete.
         doAnswer(inv -> null).when(lib).removeScript("keep");

         ScriptLibraryApplyResult result = service.apply(req, user);

         assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
         assertNull(result.rollbackFailures());
         // The first (create) change was verified, then undone: the new script must not remain.
         assertFalse(scripts.containsKey("newScript"));
         // The second (delete) change never actually removed "keep" (fake left it in place).
         assertTrue(scripts.containsKey("keep"));
      }
   }

   /** Bug #78735: undoing a create drops the new function's edges, as the delete paths do. */
   @Test void rollbackOfACreateRemovesTheNewFunctionsOutgoingEdges() throws Exception {
      scripts.put("keep", "return 1;");
      comments.put("keep", "desc");
      ScriptLibraryChangeRequest create = change(ScriptLibraryChangeRequest.VERB_CREATE, "newScript");
      create.setText("return callee();");
      ScriptLibraryChangeRequest delete = change(ScriptLibraryChangeRequest.VERB_DELETE, "keep");

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         dep.when(() -> DependencyTransformer.getDependencies(anyString())).thenReturn(List.of());
         ScriptLibraryApplyRequest req =
            applyRequest(hashOf(create, delete), "looks good", true, create, delete);
         doAnswer(inv -> null).when(lib).removeScript("keep");

         ScriptLibraryApplyResult result = service.apply(req, user);

         assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      }

      AssetEntry entry = new AssetEntry(
         AssetRepository.COMPONENT_SCOPE, AssetEntry.Type.SCRIPT, "newScript", null);
      verify(dependencyHandler).updateScriptDependencies(
         eq("return callee();"), isNull(), eq(entry));
   }

   /** Bug #78735: undoing a delete re-adds the restored function's edges. */
   @Test void rollbackOfADeleteReAddsTheRestoredFunctionsOutgoingEdges() throws Exception {
      scripts.put("caller", "return callee();");
      comments.put("caller", "desc");
      scripts.put("keep", "return 1;");
      comments.put("keep", "desc");
      ScriptLibraryChangeRequest first = change(ScriptLibraryChangeRequest.VERB_DELETE, "caller");
      ScriptLibraryChangeRequest second = change(ScriptLibraryChangeRequest.VERB_DELETE, "keep");

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         dep.when(() -> DependencyTransformer.getDependencies(anyString())).thenReturn(List.of());
         ScriptLibraryApplyRequest req =
            applyRequest(hashOf(first, second), "looks good", true, first, second);
         doAnswer(inv -> null).when(lib).removeScript("keep");

         ScriptLibraryApplyResult result = service.apply(req, user);

         assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      }

      AssetEntry entry = new AssetEntry(
         AssetRepository.COMPONENT_SCOPE, AssetEntry.Type.SCRIPT, "caller", null);
      assertEquals("return callee();", scripts.get("caller"));
      verify(dependencyHandler).updateScriptDependencies(
         isNull(), eq("return callee();"), eq(entry));
   }

   /** Bug #78583: undoing a rename restores the old name and the old declaration. */
   @Test void rollsBackARenameRestoringTheOriginalDeclaration() throws Exception {
      scripts.put("old", "function old() { return 1; }");
      scripts.put("keep", "return 1;");
      ScriptLibraryChangeRequest rename = change(ScriptLibraryChangeRequest.VERB_RENAME, "old");
      rename.setNewName("newName");
      ScriptLibraryChangeRequest delete = change(ScriptLibraryChangeRequest.VERB_DELETE, "keep");

      try(MockedStatic<DependencyTransformer> dep = mockStatic(DependencyTransformer.class)) {
         dep.when(() -> DependencyTransformer.getDependencies(anyString())).thenReturn(List.of());
         String hash = hashOf(rename, delete);
         ScriptLibraryApplyRequest req = applyRequest(hash, "looks good", true, rename, delete);
         // the delete never removes "keep", so it fails verification and the rename is undone
         doAnswer(inv -> null).when(lib).removeScript("keep");

         ScriptLibraryApplyResult result = service.apply(req, user);

         assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
         assertNull(result.rollbackFailures());
         assertFalse(scripts.containsKey("newName"));
         assertEquals("function old() { return 1; }", scripts.get("old"));
      }
   }

   @Test void reportsRollbackFailedWhenAnUndoItselfFails() throws Exception {
      ScriptLibraryChangeRequest create = change(ScriptLibraryChangeRequest.VERB_CREATE, "newScript");
      create.setText("return 1;");
      ScriptLibraryChangeRequest badCreate = change(ScriptLibraryChangeRequest.VERB_CREATE, "bad");
      badCreate.setText("x");
      String hash = hashOf(create, badCreate);
      ScriptLibraryApplyRequest req = applyRequest(hash, "looks good", null, create, badCreate);

      // The second create throws while writing (state unknown, never added to `undoable`).
      doThrow(new IllegalStateException("write boom")).when(lib).setScript(eq("bad"), anyString());
      // The undo of the first change (create, a plain removeScript) itself fails too.
      doThrow(new IllegalStateException("undo boom")).when(lib).removeScript("newScript");

      ScriptLibraryApplyResult result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_ROLLBACK_FAILED, result.status());
      assertNotNull(result.rollbackFailures());
      List<String> failedProperties = result.rollbackFailures().stream()
         .map(RollbackFailure::property).toList();
      assertEquals(List.of("scriptlibrary:bad", "scriptlibrary:newScript"), failedProperties);
   }
}
