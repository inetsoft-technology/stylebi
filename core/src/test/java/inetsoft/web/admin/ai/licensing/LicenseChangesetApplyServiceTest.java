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
package inetsoft.web.admin.ai.licensing;

import inetsoft.report.internal.license.License;
import inetsoft.report.internal.license.LicenseManager;
import inetsoft.report.internal.license.LicenseType;
import inetsoft.sree.internal.SUtil;
import inetsoft.uql.XPrincipal;
import inetsoft.util.Tool;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.AdminChangeRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.admin.ai.AdminBackupService;
import inetsoft.web.admin.ai.AdminChangesetApplyService;
import inetsoft.web.admin.ai.TaskAuditToken;
import inetsoft.web.admin.general.LicenseKeySettingsService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 01-spec.md section 6 (apply/rollback per verb), section 7 (the Tier-2 backup, unconditional,
 * taken synchronously before any mutation), section 5/6 ({@code acknowledgeDelicensing} advisory
 * gate). {@code LicenseKeySettingsService} is mocked here (its own
 * cluster-broadcast/auth-cache-reset side-effect ordering is covered directly by
 * {@code LicenseKeySettingsServiceTest}); its mocked {@code addServerKey}/{@code removeServerKey}
 * mutate a small in-memory installed-license set so verification/rollback assertions reflect real
 * state transitions, matching {@code ProviderChangesetApplyServiceTest}'s own in-memory fake chain.
 *
 * <p>Mid-apply failures are injected by having a mocked {@code addServerKey}/{@code removeServerKey}
 * call throw -- never by making a key resolve as invalid, because the top-of-{@code apply} fresh
 * {@code resolve()} call would already refuse an invalid key before the loop is ever reached (the
 * per-entry re-check inside {@code applyAdd} only ever matters for the narrower race between that
 * fresh resolve and this specific entry's own turn in the loop, which a throwing mock reproduces
 * without fighting the resolve-time validation).
 */
@Tag("core")
@ExtendWith(MockitoExtension.class)
class LicenseChangesetApplyServiceTest {
   @Mock private LicenseManager licenseManager;
   @Mock private LicenseKeySettingsService licenseKeySettingsService;
   @Mock private AdminBackupService backupService;
   @Mock private XPrincipal user;

   private final Set<License> installed = new LinkedHashSet<>();
   private LicenseChangePlanService planService;
   private LicenseChangesetApplyService service;
   private MockedStatic<Tool> tool;
   private MockedStatic<SUtil> sutil;

   @BeforeEach
   void setUp() throws Exception {
      planService = new LicenseChangePlanService(licenseManager);
      service = new LicenseChangesetApplyService(planService, licenseManager,
                                                 licenseKeySettingsService, backupService);

      lenient().when(licenseManager.getInstalledLicenses())
         .thenAnswer(inv -> new LinkedHashSet<>(installed));
      lenient().when(backupService.backup(anyString())).thenReturn("admin-snapshot/ref");
      tool = mockStatic(Tool.class, withSettings().strictness(Strictness.LENIENT)
         .defaultAnswer(Answers.CALLS_REAL_METHODS));
      tool.when(() -> Tool.encryptPassword(anyString()))
         .thenAnswer(inv -> "TKN:" + inv.getArgument(0));
      tool.when(() -> Tool.decryptPassword(anyString()))
         .thenAnswer(inv -> {
            String s = inv.getArgument(0);

            if(!s.startsWith("TKN:")) {
               throw new IllegalArgumentException("not a token");
            }

            return s.substring(4);
         });

      // Building a real ActionRecord needs the security engine; this stands in for the factory
      // and keeps the arguments the service passes, so the tests assert what it asked for.
      sutil = mockStatic(SUtil.class, withSettings().strictness(Strictness.LENIENT));
      sutil.when(() -> SUtil.getUserName(any())).thenReturn("admin");
      sutil.when(() -> SUtil.getActionRecord(
         any(String.class), any(String.class), any(String.class), any(String.class), any(),
         any(), any(), anyBoolean())).thenAnswer(inv -> {
            ActionRecord record = new ActionRecord();
            record.setActionName(inv.getArgument(1));
            record.setObjectName(inv.getArgument(2));
            record.setObjectType(inv.getArgument(3));
            record.setActionError(inv.getArgument(5));
            record.setActionStatus(ActionRecord.ACTION_STATUS_SUCCESS);
            return record;
         });

      lenient().doAnswer(inv -> {
         String key = inv.getArgument(0);
         installed.add(licenseManager.parseLicense(key));
         return null;
      }).when(licenseKeySettingsService).addServerKey(anyString());

      lenient().doAnswer(inv -> {
         String key = inv.getArgument(0);
         installed.removeIf(l -> Objects.equals(l.key(), key));
         return null;
      }).when(licenseKeySettingsService).removeServerKey(anyString());

      lenient().doAnswer(inv -> {
         String oldKey = inv.getArgument(0);
         String newKey = inv.getArgument(1);
         installed.removeIf(l -> Objects.equals(l.key(), oldKey));
         installed.add(licenseManager.parseLicense(newKey));
         return null;
      }).when(licenseKeySettingsService).replaceServerKey(anyString(), anyString());
   }

   @AfterEach
   void tearDown() {
      sutil.close();
      tool.close();
   }

   private static License license(String key, LicenseType type, LocalDateTime expires) {
      return License.builder().key(key).type(type).expires(expires).build();
   }

   private static License valid(String key) {
      return license(key, LicenseType.CPU, LocalDateTime.now().plusYears(1));
   }

   private static LicenseChangeRequest add(String key) {
      LicenseChangeRequest r = new LicenseChangeRequest();
      r.setVerb(LicenseChangeRequest.VERB_ADD);
      r.setKey(key);
      return r;
   }

   private static LicenseChangeRequest remove(String key) {
      LicenseChangeRequest r = new LicenseChangeRequest();
      r.setVerb(LicenseChangeRequest.VERB_REMOVE);
      r.setKey(key);
      return r;
   }

   private static LicenseChangeRequest update(String oldKey, String newKey) {
      LicenseChangeRequest r = new LicenseChangeRequest();
      r.setVerb(LicenseChangeRequest.VERB_UPDATE);
      r.setKey(oldKey);
      r.setNewKey(newKey);
      return r;
   }

   private static LicenseChangePlanRequest request(String task, List<LicenseChangeRequest> changes) {
      LicenseChangePlanRequest req = new LicenseChangePlanRequest();
      req.setTask(task);
      req.setChanges(changes);
      return req;
   }

   /**
    * Defaults taskToken to a token issued for exactly (hash, task) -- correct for every existing
    * caller, whose hash is either the real freshly-resolved plan hash (the normal case, where
    * verification must succeed) or a deliberately wrong one used to exercise the planHash-mismatch
    * gate, which is checked and throws before taskToken is ever verified (see
    * LicenseChangesetApplyService.apply's ordering), so an issued-but-irrelevant token there is
    * harmless.
    */
   private static LicenseApplyRequest applyRequest(String task, String hash, String reviewOutcome,
                                                    Boolean acknowledgeDelicensing,
                                                    LicenseChangeRequest... changes)
   {
      LicenseApplyRequest req = new LicenseApplyRequest();
      req.setTask(task);
      req.setChanges(Arrays.asList(changes));
      req.setPlanHash(hash);
      req.setTaskToken(TaskAuditToken.issue(hash, task));
      req.setReviewOutcome(reviewOutcome);
      req.setAcknowledgeDelicensing(acknowledgeDelicensing);
      return req;
   }

   private MockedStatic<Audit> mockAudit() {
      MockedStatic<Audit> audit = mockStatic(Audit.class);
      Audit instance = mock(Audit.class);
      audit.when(Audit::getInstance).thenReturn(instance);
      return audit;
   }

   // -------------------------------------------------------------------------
   // hash / reviewOutcome gates
   // -------------------------------------------------------------------------

   @Test void applyThrowsPlanHashMismatchOnStaleHash() {
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      LicenseApplyRequest req = applyRequest("task", "not-the-real-hash", "looks good", null, add("K1"));
      assertThrows(AdminChangesetApplyService.PlanHashMismatchException.class,
         () -> service.apply(req, user));
   }

   @Test void applyThrowsOnMissingReviewOutcome() {
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      String hash = planService.resolve(request("task", List.of(add("K1")))).planHash();
      LicenseApplyRequest req = applyRequest("task", hash, "  ", null, add("K1"));
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> service.apply(req, user));
      assertTrue(ex.getMessage().contains("reviewOutcome"));
   }

   /** A key that became installed between preview and apply is refused loud by the fresh top-of
    * -apply resolve, before the hash is even compared (03-reconcile.md addition 2). */
   @Test void applyRefusesLoudWhenAddKeyBecameInstalledConcurrently() {
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      String hash = planService.resolve(request("task", List.of(add("K1")))).planHash();
      installed.add(valid("K1"));

      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null, add("K1"));
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> service.apply(req, user));
      assertTrue(ex.getMessage().contains("already installed"));
   }

   // -------------------------------------------------------------------------
   // taskToken audit-pinning (bug #76588) -- mirrors AdminChangesetApplyServiceTest's own
   // auditsThePreviewedTaskEvenWhenApplyTaskDiffers/rejectsAMissingTaskToken/
   // rejectsATaskTokenIssuedForADifferentPlan tests for the Properties area's identical defect.
   // -------------------------------------------------------------------------

   @Test void auditsThePreviewedTaskEvenWhenApplyTaskDiffers() throws Exception {
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      String previewTask = "install trial key for Q3 pilot";
      String hash = planService.resolve(request(previewTask, List.of(add("K1")))).planHash();
      String taskToken = TaskAuditToken.issue(hash, previewTask);

      LicenseApplyRequest req = applyRequest(
         "unrelated substituted text", hash, "looks good", null, add("K1"));
      req.setTaskToken(taskToken);

      tool.when(Tool::getHost).thenReturn("test-host");
      Audit auditInstance = mock(Audit.class);
      LicenseApplyResult result;

      try(MockedStatic<Audit> audit = mockStatic(Audit.class)) {
         audit.when(Audit::getInstance).thenReturn(auditInstance);
         result = service.apply(req, user);
      }

      // The core regression proof: apply still succeeds -- task text diverging between preview
      // and apply must never be treated as drift (only the plan's `changes` are hash-protected).
      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());

      ArgumentCaptor<AdminChangeRecord> captor = ArgumentCaptor.forClass(AdminChangeRecord.class);
      verify(auditInstance).auditAdminChange(captor.capture(), eq(user));
      assertEquals(previewTask, captor.getValue().getTaskDescription());
   }

   @Test void rejectsAMissingTaskToken() {
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      String hash = planService.resolve(request("task", List.of(add("K1")))).planHash();
      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null, add("K1"));
      req.setTaskToken(null);

      AdminChangesetApplyService.TaskTokenMismatchException ex = assertThrows(
         AdminChangesetApplyService.TaskTokenMismatchException.class,
         () -> service.apply(req, user));
      assertTrue(ex.getMessage().startsWith("taskToken:"));
      assertNotNull(ex.current());
   }

   @Test void rejectsATaskTokenIssuedForADifferentPlan() {
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      when(licenseManager.parseLicense("K2")).thenReturn(valid("K2"));
      String hash = planService.resolve(request("task", List.of(add("K1")))).planHash();
      String otherHash = planService.resolve(request("other task", List.of(add("K2")))).planHash();

      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null, add("K1"));
      req.setTaskToken(TaskAuditToken.issue(otherHash, "other task"));

      assertThrows(AdminChangesetApplyService.TaskTokenMismatchException.class,
         () -> service.apply(req, user));
   }

   // -------------------------------------------------------------------------
   // acknowledgeDelicensing gate (section 5/6)
   // -------------------------------------------------------------------------

   @Test void applyThrowsWhenRemovingTheLastKeyWithoutAcknowledgeDelicensing() {
      installed.add(valid("K1"));
      String hash = planService.resolve(request("task", List.of(remove("K1")))).planHash();
      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null, remove("K1"));

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> service.apply(req, user));
      assertTrue(ex.getMessage().contains("acknowledgeDelicensing"));
   }

   @Test void applySucceedsRemovingTheLastKeyWithAcknowledgeDelicensing() throws Exception {
      installed.add(valid("K1"));
      String hash = planService.resolve(request("task", List.of(remove("K1")))).planHash();
      LicenseApplyRequest req = applyRequest("task", hash, "looks good", true, remove("K1"));
      LicenseApplyResult result;

      try(MockedStatic<Audit> audit = mockAudit()) {
         result = service.apply(req, user);
      }

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      assertTrue(installed.isEmpty());
   }

   // -------------------------------------------------------------------------
   // success
   // -------------------------------------------------------------------------

   @Test void appliesAnAddAndReportsApplied() throws Exception {
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      String hash = planService.resolve(request("task", List.of(add("K1")))).planHash();
      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null, add("K1"));
      LicenseApplyResult result;

      try(MockedStatic<Audit> audit = mockAudit()) {
         result = service.apply(req, user);
      }

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      assertEquals("admin-snapshot/ref", result.backupRef());
      assertNull(result.rollbackFailures());
      assertEquals(1, result.results().size());
      assertEquals(AdminChangeRecord.STATUS_VERIFIED, result.results().get(0).status());
      assertTrue(installed.stream().anyMatch(l -> "K1".equals(l.key())));
      verify(backupService).backup(anyString());
   }

   @Test void appliesARemoveAndReportsApplied() throws Exception {
      installed.add(valid("K1"));
      installed.add(valid("K2"));
      String hash = planService.resolve(request("task", List.of(remove("K1")))).planHash();
      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null, remove("K1"));
      LicenseApplyResult result;

      try(MockedStatic<Audit> audit = mockAudit()) {
         result = service.apply(req, user);
      }

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      assertTrue(installed.stream().noneMatch(l -> "K1".equals(l.key())));
      assertTrue(installed.stream().anyMatch(l -> "K2".equals(l.key())));
   }

   // -------------------------------------------------------------------------
   // update (Redmine #76694)
   // -------------------------------------------------------------------------

   @Test void appliesAnUpdateAndReportsApplied() throws Exception {
      installed.add(valid("K1"));
      when(licenseManager.parseLicense("K2")).thenReturn(valid("K2"));
      String hash = planService.resolve(request("task", List.of(update("K1", "K2")))).planHash();
      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null, update("K1", "K2"));
      LicenseApplyResult result;

      try(MockedStatic<Audit> audit = mockAudit()) {
         result = service.apply(req, user);
      }

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      assertEquals(1, result.results().size());
      assertEquals(AdminChangeRecord.STATUS_VERIFIED, result.results().get(0).status());
      assertEquals("K1", result.results().get(0).property());
      assertTrue(installed.stream().noneMatch(l -> "K1".equals(l.key())));
      assertTrue(installed.stream().anyMatch(l -> "K2".equals(l.key())));
      verify(licenseKeySettingsService).replaceServerKey("K1", "K2");
      verify(licenseKeySettingsService, never()).addServerKey(anyString());
      verify(licenseKeySettingsService, never()).removeServerKey(anyString());
   }

   /** Round-1 review finding 1: {@code applyOne} was passing the raw, untrimmed request field
    * ({@code original.getNewKey()}) straight to {@code applyUpdate} instead of the trimmed value
    * both the preview-time hash and the apply-time fresh re-resolve validate against. A
    * whitespace-padded {@code newKey} must still resolve/apply against the trimmed key -- if the
    * raw value leaked through, {@code parseLicense} would be called with the padded string, which
    * is unstubbed here and would NPE on the default mock return. */
   @Test void appliesAnUpdateTrimmingWhitespaceFromNewKeyAtApplyTime() throws Exception {
      installed.add(valid("K1"));
      when(licenseManager.parseLicense("K2")).thenReturn(valid("K2"));
      String hash = planService.resolve(request("task", List.of(update("K1", "K2")))).planHash();
      LicenseApplyRequest req = applyRequest(
         "task", hash, "looks good", null, update("K1", "  K2\n"));
      LicenseApplyResult result;

      try(MockedStatic<Audit> audit = mockAudit()) {
         result = service.apply(req, user);
      }

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      verify(licenseKeySettingsService).replaceServerKey("K1", "K2");
      assertTrue(installed.stream().anyMatch(l -> "K2".equals(l.key())));
      assertTrue(installed.stream().noneMatch(l -> "K1".equals(l.key())));
   }

   /** Round-1 review finding 2, UPDATE-verb variant of
    * {@code midApplyFailureRollsBackThePreviouslyAppliedAddButReportsRollbackFailedForTheUnknownState}:
    * the throw is injected AT {@code update}'s own mutating call ({@code replaceServerKey}, after
    * {@code mutationEntered} is set), so this item's own state must be classified "unknown" and
    * force {@code rollback-failed} even though the earlier {@code add}'s own rollback succeeds
    * cleanly. */
   @Test void midApplyFailureAtUpdatesOwnMutatingCallReportsRollbackFailedForTheUnknownState()
      throws Exception
   {
      installed.add(valid("K1"));
      when(licenseManager.parseLicense("K3")).thenReturn(valid("K3"));
      when(licenseManager.parseLicense("K2")).thenReturn(valid("K2"));
      String hash = planService.resolve(
         request("task", List.of(add("K3"), update("K1", "K2")))).planHash();
      doThrow(new RuntimeException("simulated failure replacing K1 with K2"))
         .when(licenseKeySettingsService).replaceServerKey("K1", "K2");

      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null,
                                             add("K3"), update("K1", "K2"));
      LicenseApplyResult result;

      try(MockedStatic<Audit> audit = mockAudit()) {
         result = service.apply(req, user);
      }

      assertEquals(AdminChangesetApplyService.STATUS_ROLLBACK_FAILED, result.status());
      assertNotNull(result.rollbackFailures());
      assertTrue(result.rollbackFailures().stream()
         .anyMatch(f -> "K1".equals(f.property()) && f.error().contains("state unknown")));
      // K3's own add was rolled back cleanly even though the overall status is rollback-failed.
      assertTrue(installed.stream().anyMatch(l -> "K1".equals(l.key())));
      assertTrue(installed.stream().noneMatch(l -> "K3".equals(l.key())));
      assertTrue(installed.stream().noneMatch(l -> "K2".equals(l.key())));
      verify(licenseKeySettingsService).replaceServerKey("K1", "K2");
      verify(licenseKeySettingsService).removeServerKey("K3");
   }

   /** Round-1 review finding 2, UPDATE-verb variant of
    * {@code unknownStateBeforeMutationDoesNotForceRollbackFailedWhenRollbackIsClean}: the throw is
    * injected via {@code parseLicense("K2")}'s own re-verification call inside {@code applyUpdate}
    * (strictly before {@code mutationEntered} is set), so unlike the previous test, this must NOT
    * by itself force {@code rollback-failed} when the earlier {@code add}'s own rollback is
    * independently verified clean. */
   @Test void unknownStateBeforeUpdatesOwnMutatingCallDoesNotForceRollbackFailedWhenRollbackIsClean()
      throws Exception
   {
      installed.add(valid("K1"));
      when(licenseManager.parseLicense("K3")).thenReturn(valid("K3"));
      when(licenseManager.parseLicense("K2"))
         .thenReturn(valid("K2"))
         .thenReturn(valid("K2"))
         .thenThrow(new RuntimeException("simulated resolve failure for K2"));
      String hash = planService.resolve(
         request("task", List.of(add("K3"), update("K1", "K2")))).planHash();

      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null,
                                             add("K3"), update("K1", "K2"));
      LicenseApplyResult result;

      try(MockedStatic<Audit> audit = mockAudit()) {
         result = service.apply(req, user);
      }

      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      assertNull(result.rollbackFailures());
      verify(licenseKeySettingsService, never()).replaceServerKey(anyString(), anyString());
      verify(licenseKeySettingsService).addServerKey("K3");
      verify(licenseKeySettingsService).removeServerKey("K3");
      assertTrue(installed.stream().anyMatch(l -> "K1".equals(l.key())));
      assertTrue(installed.stream().noneMatch(l -> "K3".equals(l.key())));
   }

   /** Undo of update is update-back, exact, via the same atomic primitive -- unlike a plain
    * remove's own rollback, there is no claiming-node-drift advisory to carry. */
   @Test void rollbackOfUpdateRevertsViaReplaceServerKeyWithNoAdvisory() throws Exception {
      installed.add(valid("K1"));
      // K1's rollback (replaceServerKey("K2", "K1")) re-parses "K1" via the mocked
      // replaceServerKey answer, mirroring rollbackOfRemoveCarriesClaimingNodeDriftAdvisory's own
      // precedent of stubbing the rollback-time re-parse rather than leaving it a Mockito default
      // null.
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      when(licenseManager.parseLicense("K2")).thenReturn(valid("K2"));
      when(licenseManager.parseLicense("K3")).thenReturn(valid("K3"));
      String hash = planService.resolve(
         request("task", List.of(update("K1", "K2"), add("K3")))).planHash();
      doThrow(new RuntimeException("simulated failure adding K3"))
         .when(licenseKeySettingsService).addServerKey("K3");

      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null,
                                             update("K1", "K2"), add("K3"));
      LicenseApplyResult result;

      try(MockedStatic<Audit> audit = mockAudit()) {
         result = service.apply(req, user);
      }

      assertEquals(AdminChangesetApplyService.STATUS_ROLLBACK_FAILED, result.status());
      verify(licenseKeySettingsService).replaceServerKey("K2", "K1");
      assertTrue(installed.stream().anyMatch(l -> "K1".equals(l.key())));
      assertTrue(installed.stream().noneMatch(l -> "K2".equals(l.key())));

      LicenseApplyOutcome k1Outcome = result.results().stream()
         .filter(o -> "K1".equals(o.property())).findFirst().orElseThrow();
      assertNull(k1Outcome.advisory());
   }

   // -------------------------------------------------------------------------
   // backup ordering (section 7)
   // -------------------------------------------------------------------------

   @Test void backupIsTakenBeforeAnyMutation() throws Exception {
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      String hash = planService.resolve(request("task", List.of(add("K1")))).planHash();
      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null, add("K1"));

      InOrder order = inOrder(backupService, licenseKeySettingsService);

      try(MockedStatic<Audit> audit = mockAudit()) {
         service.apply(req, user);
      }

      order.verify(backupService).backup(anyString());
      order.verify(licenseKeySettingsService).addServerKey("K1");
   }

   // -------------------------------------------------------------------------
   // throw mid-apply -> rollback / rollback-failed (section 6, "fails by throwing")
   // -------------------------------------------------------------------------

   /** A throw carries no verifiable before/after evidence for the entry that threw, so its own
    * state is unconditionally reported as "unknown" -- the overall status is {@code rollback-failed}
    * even though the EARLIER change's own rollback succeeds cleanly, matching
    * {@code ProviderChangesetApplyServiceTest.throwMidApplyRollsBackEarlierChangeButReportsRollbackFailedForTheUnknownState}'s
    * own precedent exactly (guide section 2.5's "a throw is a failed change, not only a returned
    * failed status" rule). */
   @Test void midApplyFailureRollsBackThePreviouslyAppliedAddButReportsRollbackFailedForTheUnknownState()
      throws Exception
   {
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      when(licenseManager.parseLicense("K2")).thenReturn(valid("K2"));
      String hash = planService.resolve(request("task", List.of(add("K1"), add("K2")))).planHash();
      doThrow(new RuntimeException("simulated failure adding K2"))
         .when(licenseKeySettingsService).addServerKey("K2");

      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null, add("K1"), add("K2"));
      LicenseApplyResult result;

      try(MockedStatic<Audit> audit = mockAudit()) {
         result = service.apply(req, user);
      }

      assertEquals(AdminChangesetApplyService.STATUS_ROLLBACK_FAILED, result.status());
      assertNotNull(result.rollbackFailures());
      assertTrue(result.rollbackFailures().stream()
         .anyMatch(f -> "K2".equals(f.property()) && f.error().contains("state unknown")));
      // K1's own rollback succeeded cleanly even though the overall status is rollback-failed.
      assertTrue(installed.isEmpty());
      verify(licenseKeySettingsService).addServerKey("K1");
      verify(licenseKeySettingsService).addServerKey("K2");
      verify(licenseKeySettingsService).removeServerKey("K1");
   }

   /** Bug 76567: a throw that fires strictly BEFORE the second item's own mutating call
    * ({@code addServerKey}) means that item was never touched -- unlike the previous test (which
    * throws AT the mutating call), this must not by itself force {@code rollback-failed} when the
    * first item's own rollback is independently verified clean. The throw is injected via
    * {@code parseLicense("K2")}'s own re-verification call inside {@code applyAdd}
    * (LicenseChangesetApplyService.java's applyAdd, called strictly before
    * {@code addServerKey(key)}) -- made to return cleanly on its first two invocations (the
    * plan-hash-building resolve() and apply()'s own fresh top-of-method re-resolve) and throw only
    * on its third (applyAdd's own re-verification for K2). */
   @Test void unknownStateBeforeMutationDoesNotForceRollbackFailedWhenRollbackIsClean()
      throws Exception
   {
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      when(licenseManager.parseLicense("K2"))
         .thenReturn(valid("K2"))
         .thenReturn(valid("K2"))
         .thenThrow(new RuntimeException("simulated resolve failure for K2"));
      String hash = planService.resolve(request("task", List.of(add("K1"), add("K2")))).planHash();

      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null, add("K1"), add("K2"));
      LicenseApplyResult result;

      try(MockedStatic<Audit> audit = mockAudit()) {
         result = service.apply(req, user);
      }

      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      assertNull(result.rollbackFailures());
      verify(licenseKeySettingsService, never()).addServerKey("K2");
      verify(licenseKeySettingsService).addServerKey("K1");
      verify(licenseKeySettingsService).removeServerKey("K1");
      assertTrue(installed.isEmpty());
   }

   /** Bug 76567, REMOVE-verb variant matching the reporter's literal repro (a two-key remove
    * changeset). {@code applyRemove} has no {@code parseLicense}-equivalent pre-mutation call, so
    * the "throw before mutating call" is injected via {@code licenseManager.getInstalledLicenses()}
    * (used by {@code findInstalled} inside {@code applyRemove}), made to throw only on the specific
    * invocation that corresponds to K2's own turn in the loop. */
   @Test void unknownStateBeforeMutationDoesNotForceRollbackFailedForRemoveWhenRollbackIsClean()
      throws Exception
   {
      installed.add(valid("K1"));
      installed.add(valid("K2"));
      // K1's rollback re-adds it via addServerKey, which re-parses the key -- stubbed so the
      // rollback path's re-installed License is well-formed, matching
      // rollbackOfRemoveCarriesClaimingNodeDriftAdvisory's own precedent.
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      String hash = planService.resolve(request("task", List.of(remove("K1"), remove("K2"))))
         .planHash();

      // Counting getInstalledLicenses() invocations from here (the earlier hash-computing resolve()
      // call above is not counted): 1st = apply()'s own fresh top-of-method resolve(); 2nd =
      // apply()'s installedCountNow re-derivation; 3rd = applyRemove(K1)'s findInstalled; 4th =
      // applyRemove(K1)'s own post-removeServerKey verification (isInstalled); 5th =
      // applyRemove(K2)'s findInstalled -- strictly before K2's own removeServerKey call, so
      // throwing here reproduces "throw before the mutating call" for K2.
      List<Set<License>> snapshotAtCallTime = new ArrayList<>();
      doAnswer(inv -> {
         Set<License> snapshot = new LinkedHashSet<>(installed);
         snapshotAtCallTime.add(snapshot);

         if(snapshotAtCallTime.size() == 5) {
            throw new RuntimeException("simulated lookup failure for K2");
         }

         return snapshot;
      }).when(licenseManager).getInstalledLicenses();

      LicenseApplyRequest req = applyRequest("task", hash, "looks good", true, remove("K1"),
                                             remove("K2"));
      LicenseApplyResult result;

      try(MockedStatic<Audit> audit = mockAudit()) {
         result = service.apply(req, user);
      }

      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      assertNull(result.rollbackFailures());
      verify(licenseKeySettingsService, never()).removeServerKey("K2");
      verify(licenseKeySettingsService).removeServerKey("K1");
      verify(licenseKeySettingsService).addServerKey("K1");
      assertTrue(installed.stream().anyMatch(l -> "K1".equals(l.key())));
      assertTrue(installed.stream().anyMatch(l -> "K2".equals(l.key())));
   }

   @Test void rollbackFailureReportsRollbackFailedNamingTheKey() throws Exception {
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      when(licenseManager.parseLicense("K2")).thenReturn(valid("K2"));
      String hash = planService.resolve(request("task", List.of(add("K1"), add("K2")))).planHash();
      doThrow(new RuntimeException("simulated failure adding K2"))
         .when(licenseKeySettingsService).addServerKey("K2");
      // Rollback of K1's add (a removeServerKey call) silently fails to actually remove it.
      doNothing().when(licenseKeySettingsService).removeServerKey("K1");

      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null, add("K1"), add("K2"));
      LicenseApplyResult result;

      try(MockedStatic<Audit> audit = mockAudit()) {
         result = service.apply(req, user);
      }

      assertEquals(AdminChangesetApplyService.STATUS_ROLLBACK_FAILED, result.status());
      assertNotNull(result.rollbackFailures());
      assertTrue(result.rollbackFailures().stream().anyMatch(f -> "K1".equals(f.property())));
   }

   // -------------------------------------------------------------------------
   // rollback of a remove -- claiming-node-drift advisory + re-check before re-adding
   // (03-reconcile.md addition 2 / 01-spec.md section 4)
   // -------------------------------------------------------------------------

   @Test void rollbackOfRemoveCarriesClaimingNodeDriftAdvisory() throws Exception {
      installed.add(valid("K1"));
      installed.add(valid("K2"));
      // K1's rollback re-adds it via addServerKey, which re-parses the key -- stubbed so the
      // rollback path's re-installed License is well-formed, not a Mockito default null.
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      when(licenseManager.parseLicense("K3")).thenReturn(valid("K3"));
      String hash = planService.resolve(
         request("task", List.of(remove("K1"), add("K3")))).planHash();
      doThrow(new RuntimeException("simulated failure adding K3"))
         .when(licenseKeySettingsService).addServerKey("K3");

      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null, remove("K1"), add("K3"));
      LicenseApplyResult result;

      try(MockedStatic<Audit> audit = mockAudit()) {
         result = service.apply(req, user);
      }

      // Overall status is rollback-failed (K3's own throw is an unconditional "unknown state"
      // failure, matching the previous test's own rule) even though K1's remove was itself rolled
      // back cleanly, with the claiming-node-drift advisory attached to its own outcome.
      assertEquals(AdminChangesetApplyService.STATUS_ROLLBACK_FAILED, result.status());
      assertTrue(installed.stream().anyMatch(l -> "K1".equals(l.key())));
      LicenseApplyOutcome k1Outcome = result.results().stream()
         .filter(o -> "K1".equals(o.property())).findFirst().orElseThrow();
      assertNotNull(k1Outcome.advisory());
      assertTrue(k1Outcome.advisory().contains("different cluster node"));
   }

   /** 03-reconcile.md addition 2 -- a rollback re-add must re-check installed-membership before
    * calling {@code addServerKey}, not blindly retry, since a concurrent operator action could have
    * already re-added the same key through a different channel during the rollback window. */
   @Test void rollbackOfRemoveDoesNotReAddWhenAlreadyReinstalledConcurrently() throws Exception {
      installed.add(valid("K1"));
      when(licenseManager.parseLicense("K3")).thenReturn(valid("K3"));
      String hash = planService.resolve(
         request("task", List.of(remove("K1"), add("K3")))).planHash();

      // The instant K3's add is attempted, a concurrent channel races K1 back in, then the add fails.
      doAnswer(inv -> {
         installed.add(valid("K1"));
         throw new RuntimeException("simulated failure adding K3");
      }).when(licenseKeySettingsService).addServerKey("K3");

      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null, remove("K1"), add("K3"));
      LicenseApplyResult result;

      try(MockedStatic<Audit> audit = mockAudit()) {
         result = service.apply(req, user);
      }

      assertEquals(AdminChangesetApplyService.STATUS_ROLLBACK_FAILED, result.status());
      verify(licenseKeySettingsService, never()).addServerKey("K1");
      assertTrue(result.rollbackFailures().stream()
         .anyMatch(f -> "K1".equals(f.property()) && f.error().contains("already reinstalled")));
   }

   // -------------------------------------------------------------------------
   // audit (section 8) -- OBJECT_TYPE_EMPROPERTY, snapshotScope=storage, organizationId null
   // -------------------------------------------------------------------------

   @Test void writesAnAuditRecordWithLicensingFields() throws Exception {
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      String hash = planService.resolve(request("task", List.of(add("K1")))).planHash();
      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null, add("K1"));
      Audit auditInstance = mock(Audit.class);

      tool.when(Tool::getHost).thenReturn("test-host");

      try(MockedStatic<Audit> audit = mockStatic(Audit.class)) {
         audit.when(Audit::getInstance).thenReturn(auditInstance);
         service.apply(req, user);
      }

      ArgumentCaptor<AdminChangeRecord> captor = ArgumentCaptor.forClass(AdminChangeRecord.class);
      verify(auditInstance).auditAdminChange(captor.capture(), eq(user));
      AdminChangeRecord record = captor.getValue();
      assertEquals(ActionRecord.OBJECT_TYPE_EMPROPERTY, record.getObjectType());
      assertEquals(AdminChangeRecord.SCOPE_STORAGE, record.getSnapshotScope());
      assertEquals(AdminChangeRecord.RISK_HIGH, record.getRiskLevel());
      assertEquals("admin-snapshot/ref", record.getBackupRef());
      assertEquals(AdminChangeRecord.ACTION_APPLY, record.getAction());
      assertEquals(AdminChangeRecord.STATUS_VERIFIED, record.getStatus());
      assertEquals("K1", record.getProperty());
      assertNull(record.getOrganizationId());
   }

   // -------------------------------------------------------------------------
   // Modification History (ActionRecord) rows, Bug #83349 -- EM's License apply writes
   // edit / Server-License / emproperty; the plugin path must write the same row.
   // -------------------------------------------------------------------------

   private List<ActionRecord> applyAndCollectActionRows(LicenseApplyRequest req) throws Exception {
      Audit auditInstance = mock(Audit.class);

      try(MockedStatic<Audit> audit = mockStatic(Audit.class)) {
         audit.when(Audit::getInstance).thenReturn(auditInstance);
         service.apply(req, user);
      }

      ArgumentCaptor<ActionRecord> captor = ArgumentCaptor.forClass(ActionRecord.class);
      verify(auditInstance, atLeast(0)).auditAction(captor.capture(), any());
      return captor.getAllValues();
   }

   private static void assertServerLicenseRow(ActionRecord row, String status) {
      assertEquals(ActionRecord.ACTION_NAME_EDIT, row.getActionName());
      assertEquals("Server-License", row.getObjectName());
      assertEquals(ActionRecord.OBJECT_TYPE_EMPROPERTY, row.getObjectType());
      assertEquals(status, row.getActionStatus());
   }

   @Test void anAddWritesOneServerLicenseEditRow() throws Exception {
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      String hash = planService.resolve(request("task", List.of(add("K1")))).planHash();
      List<ActionRecord> rows = applyAndCollectActionRows(
         applyRequest("task", hash, "looks good", null, add("K1")));

      assertEquals(1, rows.size());
      assertServerLicenseRow(rows.get(0), ActionRecord.ACTION_STATUS_SUCCESS);
   }

   @Test void aRemoveWritesOneServerLicenseEditRow() throws Exception {
      installed.add(valid("K1"));
      installed.add(valid("K2"));
      String hash = planService.resolve(request("task", List.of(remove("K1")))).planHash();
      List<ActionRecord> rows = applyAndCollectActionRows(
         applyRequest("task", hash, "looks good", null, remove("K1")));

      assertEquals(1, rows.size());
      assertServerLicenseRow(rows.get(0), ActionRecord.ACTION_STATUS_SUCCESS);
   }

   @Test void anUpdateWritesOneServerLicenseEditRow() throws Exception {
      installed.add(valid("K1"));
      when(licenseManager.parseLicense("K2")).thenReturn(valid("K2"));
      String hash = planService.resolve(request("task", List.of(update("K1", "K2")))).planHash();
      List<ActionRecord> rows = applyAndCollectActionRows(
         applyRequest("task", hash, "looks good", null, update("K1", "K2")));

      assertEquals(1, rows.size());
      assertServerLicenseRow(rows.get(0), ActionRecord.ACTION_STATUS_SUCCESS);
   }

   @Test void theObjectNameNeverCarriesAKeyValue() throws Exception {
      installed.add(valid("SECRET-OLD"));
      when(licenseManager.parseLicense("SECRET-NEW")).thenReturn(valid("SECRET-NEW"));
      String hash = planService.resolve(
         request("task", List.of(update("SECRET-OLD", "SECRET-NEW")))).planHash();
      doThrow(new RuntimeException("simulated failure replacing SECRET-OLD"))
         .when(licenseKeySettingsService).replaceServerKey("SECRET-OLD", "SECRET-NEW");
      List<ActionRecord> rows = applyAndCollectActionRows(
         applyRequest("task", hash, "looks good", null, update("SECRET-OLD", "SECRET-NEW")));

      assertFalse(rows.isEmpty());

      for(ActionRecord row : rows) {
         assertFalse(String.valueOf(row.getObjectName()).contains("SECRET"));
      }
   }

   @Test void aFailedVerifyWritesAFailureRow() throws Exception {
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      String hash = planService.resolve(request("task", List.of(add("K1")))).planHash();
      // addServerKey silently does nothing, so the read-back finds no key.
      doNothing().when(licenseKeySettingsService).addServerKey("K1");
      List<ActionRecord> rows = applyAndCollectActionRows(
         applyRequest("task", hash, "looks good", null, add("K1")));

      assertEquals(1, rows.size());
      assertServerLicenseRow(rows.get(0), ActionRecord.ACTION_STATUS_FAILURE);
      assertNotNull(rows.get(0).getActionError());
   }

   @Test void aMutatingCallThatThrowsWritesAFailureRowAndTheRollbackAddsItsOwn() throws Exception {
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      when(licenseManager.parseLicense("K2")).thenReturn(valid("K2"));
      String hash = planService.resolve(request("task", List.of(add("K1"), add("K2")))).planHash();
      doThrow(new RuntimeException("simulated failure adding K2"))
         .when(licenseKeySettingsService).addServerKey("K2");
      List<ActionRecord> rows = applyAndCollectActionRows(
         applyRequest("task", hash, "looks good", null, add("K1"), add("K2")));

      // K1 add (success), K2 add that threw (failure), K1 rollback (success).
      assertEquals(3, rows.size());
      assertEquals(2, rows.stream()
         .filter(r -> ActionRecord.ACTION_STATUS_SUCCESS.equals(r.getActionStatus())).count());
      assertEquals(1, rows.stream()
         .filter(r -> ActionRecord.ACTION_STATUS_FAILURE.equals(r.getActionStatus())).count());
      rows.forEach(r -> assertServerLicenseRow(r, r.getActionStatus()));
   }

   @Test void aThrowBeforeTheMutatingCallWritesNoRowForThatItem() throws Exception {
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      when(licenseManager.parseLicense("K2"))
         .thenReturn(valid("K2"))
         .thenReturn(valid("K2"))
         .thenThrow(new RuntimeException("simulated resolve failure for K2"));
      String hash = planService.resolve(request("task", List.of(add("K1"), add("K2")))).planHash();
      List<ActionRecord> rows = applyAndCollectActionRows(
         applyRequest("task", hash, "looks good", null, add("K1"), add("K2")));

      // Only K1's add and its rollback; K2 was never touched.
      assertEquals(2, rows.size());
      rows.forEach(r -> assertServerLicenseRow(r, ActionRecord.ACTION_STATUS_SUCCESS));
   }

   @Test void anAuditFailureDoesNotReplaceTheApplyOutcome() throws Exception {
      when(licenseManager.parseLicense("K1")).thenReturn(valid("K1"));
      String hash = planService.resolve(request("task", List.of(add("K1")))).planHash();
      LicenseApplyRequest req = applyRequest("task", hash, "looks good", null, add("K1"));
      Audit auditInstance = mock(Audit.class);
      doThrow(new RuntimeException("audit down")).when(auditInstance)
         .auditAction(any(ActionRecord.class), any());
      LicenseApplyResult result;

      try(MockedStatic<Audit> audit = mockStatic(Audit.class)) {
         audit.when(Audit::getInstance).thenReturn(auditInstance);
         result = service.apply(req, user);
      }

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
   }
}
