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
package inetsoft.web.admin.ai.schedule;

import inetsoft.web.api.schedule.*;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.schedule.ScheduleTaskMetaData;
import inetsoft.sree.security.Permission;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.util.Tool;
import inetsoft.util.audit.*;
import inetsoft.web.admin.ai.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.security.Principal;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

/**
 * Applies a whole schedule-task changeset, all-or-nothing, and audits every attempt -- the
 * schedule-task analog of {@code inetsoft.web.admin.ai.AdminChangesetApplyService}, replicated
 * rather than shared (spec §6, carry-forward item 5).
 *
 * <p>Two structural differences from the properties path, both because this area's unit is not a
 * scalar (spec §6):
 * <ul>
 *   <li>The inverse of a {@code create} is a {@code delete}; the inverse of a {@code delete} is a
 *       re-create from a deep copy of the stored task captured <b>during this apply</b>, not from
 *       anything the caller supplied, and not from the public-API DTOs, which mask every stored
 *       password and leave out other stored fields (bug #78420). This mirrors {@code
 *       AdminChangesetApplyService}'s own rule that the before-value used for rollback is the one
 *       "the server recorded during the apply", not the preview-time one.</li>
 *   <li>Verification is existence-based ("does the task now exist / no longer exist"), not a
 *       value-equality check against a projection the caller approved -- there is no single
 *       expected post-create projection to compare against, unlike a property's expected written
 *       value.</li>
 * </ul>
 */
@Component
public class ScheduleChangesetApplyService {
   @Autowired
   public ScheduleChangesetApplyService(ScheduleChangePlanService planService,
                                        AdminScheduleGateway scheduleGateway,
                                        ScheduleManager scheduleManager,
                                        AdminBackupService backupService)
   {
      this.planService = planService;
      this.scheduleGateway = scheduleGateway;
      this.scheduleManager = scheduleManager;
      this.backupService = backupService;
   }

   /**
    * Resolves, gates on the plan hash and task token, then executes.
    *
    * @throws AdminChangesetApplyService.PlanHashMismatchException if the hash is missing or stale
    *         (maps to HTTP 409) -- the exception type is reused verbatim from the properties area
    *         (spec §6), not redeclared.
    * @throws AdminChangesetApplyService.TaskTokenMismatchException if the taskToken is missing,
    *         malformed, or was issued for a different planHash (also maps to HTTP 409, also reused
    *         verbatim) -- the audit record must be written from the token's verified narrative,
    *         never from this request's own (unverified) task field.
    * @throws Exception if the Tier-2 backup fails, in which case nothing was applied.
    */
   public ApplyResult apply(ScheduleApplyRequest req, Principal user, String linkURI)
      throws Exception
   {
      APPLY_LOCK.lock();

      try {
         ResolvedPlan plan = planService.resolve(req, user);

         if(req.getPlanHash() == null || !plan.planHash().equals(req.getPlanHash())) {
            throw new AdminChangesetApplyService.PlanHashMismatchException(plan);
         }

         String reviewedTask;

         try {
            reviewedTask = TaskAuditToken.verify(req.getTaskToken(), plan.planHash());
         }
         catch(TaskAuditToken.TaskTokenException e) {
            throw new AdminChangesetApplyService.TaskTokenMismatchException(plan, e.getMessage());
         }

         if(plan.requiresAgentSignoff() &&
            (req.getReviewOutcome() == null || req.getReviewOutcome().trim().isEmpty()))
         {
            throw new IllegalArgumentException(
               "reviewOutcome: required because this changeset contains a high-risk change");
         }

         String txId = "schedtask-" + newIdSuffix();
         String backupRef = plan.requiresStorageBackup() ? backupService.backup(txId) : null;
         List<ApplyOutcome> results = new ArrayList<>();
         List<Undo> undoable = new ArrayList<>();
         List<RollbackFailure> unknownStateFailures = new ArrayList<>();
         boolean failed = false;
         // Whether the item that threw (if any) had already entered its own mutating call
         // (addScheduleTask/removeScheduleTask) before the throw -- only that case is a genuine
         // partial-mutation risk that must force STATUS_ROLLBACK_FAILED on its own; a throw that
         // fires strictly before the mutating call means the item was never touched, so it must
         // not by itself override an otherwise fully-verified rollback (bug 76856, mirroring bug
         // 76808's former DataSourceChangesetApplyService fix).
         boolean unknownStateMutationEntered = false;

         List<ScheduleChangeRequest> originals = req.getChanges();

         for(int i = 0; i < plan.changes().size(); i++) {
            PlanChange change = plan.changes().get(i);
            ScheduleChangeRequest original = originals.get(i);
            String taskId = change.property();
            AtomicBoolean mutationEntered = new AtomicBoolean(false);
            String stillChanged = null;

            try {
               if(ScheduleChangeRequest.VERB_CREATE.equals(original.getVerb())) {
                  applyCreate(txId, reviewedTask, taskId, original.getSpec(), original.getPath(),
                             original.getTimeZone(), original.getEmailZipPasswords(), backupRef,
                             req.getReviewOutcome(), user, linkURI, results, undoable,
                             mutationEntered);
               }
               else if(ScheduleChangeRequest.VERB_UPDATE.equals(original.getVerb())) {
                  applyUpdate(txId, reviewedTask, taskId, original.getPatch(), change.proposedValue(),
                              backupRef, req.getReviewOutcome(), user, linkURI, results, undoable,
                              mutationEntered);
               }
               else {
                  stillChanged = applyDelete(txId, reviewedTask, taskId, backupRef, req.getReviewOutcome(), user,
                             results, undoable, mutationEntered);
               }
            }
            catch(Exception e) {
               // A throw carries no verifiable before/after evidence for THIS change -- unlike a
               // reported failure, it must never be treated as rolled back. See
               // AdminChangesetApplyService's own javadoc for the properties-area precedent this
               // mirrors.
               results.add(new ApplyOutcome(taskId, null, null, AdminChangeRecord.STATUS_FAILED,
                                            messageOf(e)));
               unknownStateFailures.add(new RollbackFailure(taskId,
                  "state unknown: apply did not return a verifiable outcome (" + messageOf(e) + ")"));
               unknownStateMutationEntered = mutationEntered.get();
               failed = true;
               break;
            }

            if(AdminChangeRecord.STATUS_FAILED.equals(lastStatus(results))) {
               // A failed post-write check is only a clean "nothing happened" when the observed
               // state still equals the pre-state; otherwise the write is still in place and no
               // undo was queued for it, so it must not be reported as rolled back (bug #80355).
               if(stillChanged != null) {
                  unknownStateFailures.add(new RollbackFailure(taskId, stillChanged));
                  unknownStateMutationEntered = true;
               }

               failed = true;
               break;
            }
         }

         if(!failed) {
            return new ApplyResult(txId, AdminChangesetApplyService.STATUS_APPLIED, backupRef,
                                   Collections.unmodifiableList(results), null);
         }

         List<RollbackFailure> rollbackOwnFailures =
            rollback(txId, reviewedTask, undoable, backupRef, req.getReviewOutcome(), user);

         // An unknownStateFailures entry only forces rollback-failed when that item's own mutating
         // call had actually been entered (a real partial-mutation risk); if it never touched the
         // task, it must not by itself override an otherwise fully-verified rollback.
         if(rollbackOwnFailures.isEmpty() && !unknownStateMutationEntered) {
            return new ApplyResult(txId, AdminChangesetApplyService.STATUS_ROLLED_BACK, backupRef,
                                   Collections.unmodifiableList(results), null);
         }

         List<RollbackFailure> failures = new ArrayList<>(unknownStateFailures);
         failures.addAll(rollbackOwnFailures);
         LOG.error("Schedule-task changeset {} rollback failed; tasks still changed: {}", txId,
                  failures.stream().map(RollbackFailure::property).collect(Collectors.joining(", ")));
         return new ApplyResult(txId, AdminChangesetApplyService.STATUS_ROLLBACK_FAILED, backupRef,
                                Collections.unmodifiableList(results),
                                Collections.unmodifiableList(failures));
      }
      finally {
         APPLY_LOCK.unlock();
      }
   }

   private void applyCreate(String txId, String task, String taskId,
                            CreateScheduleTaskRequest spec, String path, String timeZone,
                            List<EmailZipPasswordSpec> emailZipPasswords, String backupRef,
                            String reviewOutcome, Principal user, String linkURI,
                            List<ApplyOutcome> results, List<Undo> undoable,
                            AtomicBoolean mutationEntered)
      throws Exception
   {
      ScheduleTaskMetaData meta = new ScheduleTaskMetaData(spec.getName(),
                                                            spec.getOwner().convertToKey());
      // Bug #79426, addScheduleTask refuses an owner/execute-as it can't accept before it writes
      // anything, so run those checks first: a refusal here proves nothing was touched, and mustn't
      // be reported as a rollback that failed.
      scheduleGateway.checkAddScheduleTaskAllowed(spec.getOwner(), spec.getExecuteAsID(), user);
      // Bug #79974, same for the refusals of the save itself (the run principal can't read an
      // action viewsheet, org boundary, ...), which all precede its first write.
      String link = linkURI == null ? null : Tool.replaceLocalhost(linkURI);
      scheduleGateway.checkAddScheduleTaskSavable(meta, spec.isEnabled(),
         spec.isDeleteIfNotScheduledToRun(), spec.getStartDate(), spec.getEndDate(),
         spec.getDescription(), spec.getLocale(), spec.getExecuteAsID(), spec.getConditions(),
         spec.getActions(), link, emailZipPasswords, user);
      // the folder is resolved before the write, a refused folder proves nothing was touched
      AssetEntry folder = scheduleGateway.resolveCreateFolder(path, user);
      mutationEntered.set(true);

      try {
         scheduleGateway.addScheduleTask(meta, spec.isEnabled(), spec.isDeleteIfNotScheduledToRun(),
            spec.getStartDate(), spec.getEndDate(), spec.getDescription(), spec.getLocale(),
            spec.getExecuteAsID(), spec.getConditions(), spec.getActions(),
            spec.getOwner().getOrgID(), link, folder, timeZone, emailZipPasswords, user);
      }
      catch(Exception e) {
         // EM records a failed create the same way, from inside its own create
         ScheduleTaskAudit.write(user, ActionRecord.ACTION_NAME_CREATE, taskId, false, messageOf(e));
         throw e;
      }

      String after = ScheduleXmlProjection.project(scheduleManager.getScheduleTask(taskId));
      boolean verified = after != null;
      // The row EM writes for a new task. The gateway stores the task through the Schedule tab's
      // save, which writes only the edit row, so the create row is written here. A create then
      // leaves create + edit, the pair EM leaves for New Task followed by Save.
      ScheduleTaskAudit.write(user, ActionRecord.ACTION_NAME_CREATE, taskId, verified,
                              "task not found after create");
      String status = verified ? AdminChangeRecord.STATUS_VERIFIED : AdminChangeRecord.STATUS_FAILED;
      results.add(new ApplyOutcome(taskId, null, after, status,
                                   verified ? null : "task not found after create"));
      writeAudit(txId, task, taskId, ActionRecord.ACTION_NAME_CREATE, AdminChangeRecord.ACTION_APPLY,
                null, after, status, backupRef, reviewOutcome, user);

      if(verified) {
         undoable.add(new Undo(ScheduleChangeRequest.VERB_CREATE, taskId,
                               spec.getOwner().getOrgID(), null, null, null, null));
      }
   }

   /**
    * Stores the update and checks the stored task is the one the plan showed. The pre-image is a
    * deep copy of the stored task captured here, so the rollback restores every stored field,
    * secrets included. The undo is queued once the write was entered, whatever the check says, so
    * a task that came out different from the plan is restored too.
    */
   private void applyUpdate(String txId, String task, String taskId, ScheduleTaskPatch patch,
                            String expected, String backupRef, String reviewOutcome,
                            Principal user, String linkURI, List<ApplyOutcome> results,
                            List<Undo> undoable, AtomicBoolean mutationEntered)
      throws Exception
   {
      inetsoft.sree.schedule.ScheduleTask beforeTask = scheduleManager.getScheduleTask(taskId);
      String before = ScheduleXmlProjection.project(beforeTask);
      String orgId = beforeTask == null ? null : beforeTask.getOwner().getOrgID();
      inetsoft.sree.schedule.ScheduleTask preImage = deepCopy(beforeTask);
      String link = linkURI == null ? null : Tool.replaceLocalhost(linkURI);
      // every refusal of the save precedes its first write
      inetsoft.sree.schedule.ScheduleTask candidate =
         scheduleGateway.buildUpdatedTask(taskId, patch, link, user);
      scheduleManager.checkScheduleTaskSave(taskId, candidate, user);

      mutationEntered.set(true);
      scheduleGateway.storeUpdatedTask(taskId, candidate, link, user);
      undoable.add(new Undo(ScheduleChangeRequest.VERB_UPDATE, taskId, orgId, beforeTask,
                            preImage, null, before));

      String after = ScheduleXmlProjection.project(scheduleManager.getScheduleTask(taskId));
      // the plan is made without a request, so the link of the saving request is not compared
      boolean verified = after != null && ScheduleXmlProjection.withoutLinkUris(after).equals(
         ScheduleXmlProjection.withoutLinkUris(ScheduleChangePlanService.withoutZipPasswordToken(
            expected)));
      String status = verified ? AdminChangeRecord.STATUS_VERIFIED : AdminChangeRecord.STATUS_FAILED;
      results.add(new ApplyOutcome(taskId, before, after, status,
                                   verified ? null :
                                   "the stored task differs from the planned task after the update"));
      writeAudit(txId, task, taskId, ActionRecord.ACTION_NAME_EDIT, AdminChangeRecord.ACTION_APPLY,
                before, after, status, backupRef, reviewOutcome, user);
   }

   private String applyDelete(String txId, String task, String taskId, String backupRef,
                            String reviewOutcome, Principal user, List<ApplyOutcome> results,
                            List<Undo> undoable, AtomicBoolean mutationEntered)
      throws Exception
   {
      // Authoritative before-state, captured DURING apply -- not the preview-time snapshot -- per
      // the same rule AdminChangesetApplyService's javadoc states for properties.
      inetsoft.sree.schedule.ScheduleTask beforeTask = scheduleManager.getScheduleTask(taskId);
      String before = ScheduleXmlProjection.project(beforeTask);
      String orgId = beforeTask == null ? null : beforeTask.getOwner().getOrgID();
      // Read-only, runs strictly before removeScheduleTask below -- a throw here (or from the
      // before-state read above) proves nothing was mutated yet, distinct from a throw
      // during/after the mutating call, which mutationEntered below distinguishes.
      // Bug #78420, the rollback re-creates the task from a deep copy of the stored task, not
      // from the public-API DTOs, which mask the stored FTP/SFTP passwords and don't carry the
      // email zip password, its secret id, the linkURI or the folder. removeScheduleTask clears
      // the permission of the task, so it's kept too.
      inetsoft.sree.schedule.ScheduleTask recreateTask = deepCopy(beforeTask);
      Permission permission = scheduleGateway.getTaskPermission(taskId);

      mutationEntered.set(true);

      try {
         scheduleGateway.removeScheduleTask(taskId, orgId, user);
      }
      catch(Exception e) {
         // EM records a failed delete in the finally block of its own delete
         ScheduleTaskAudit.write(user, ActionRecord.ACTION_NAME_DELETE, taskId, false, messageOf(e));
         throw e;
      }

      inetsoft.sree.schedule.ScheduleTask afterTask = scheduleManager.getScheduleTask(taskId);
      boolean verified = afterTask == null;
      ScheduleTaskAudit.write(user, ActionRecord.ACTION_NAME_DELETE, taskId, verified,
                              "task still exists after delete");
      // A surviving task that no longer matches the pre-state was already partly modified.
      String stillChanged = !verified && !before.equals(ScheduleXmlProjection.project(afterTask))
         ? "write took effect but its post-write check failed: the task still exists but " +
            "was modified"
         : null;
      String status = verified ? AdminChangeRecord.STATUS_VERIFIED : AdminChangeRecord.STATUS_FAILED;
      results.add(new ApplyOutcome(taskId, before, null, status,
                                   verified ? null : "task still exists after delete"));
      writeAudit(txId, task, taskId, ActionRecord.ACTION_NAME_DELETE, AdminChangeRecord.ACTION_APPLY,
                before, null, status, backupRef, reviewOutcome, user);

      if(verified) {
         undoable.add(new Undo(ScheduleChangeRequest.VERB_DELETE, taskId, orgId, beforeTask,
                               recreateTask, permission, before));
      }

      return stillChanged;
   }

   /** Undoes verified changes newest-first, attempting all of them and collecting any failures. */
   private List<RollbackFailure> rollback(String txId, String task, List<Undo> undoable,
                                          String backupRef, String reviewOutcome, Principal user)
   {
      List<RollbackFailure> failures = new ArrayList<>();

      for(int i = undoable.size() - 1; i >= 0; i--) {
         Undo undo = undoable.get(i);

         try {
            if(ScheduleChangeRequest.VERB_CREATE.equals(undo.originalVerb)) {
               // Undo a create: delete the task it created.
               scheduleGateway.removeScheduleTask(undo.taskId, undo.orgId, user);
               boolean verified = scheduleManager.getScheduleTask(undo.taskId) == null;
               ScheduleTaskAudit.write(user, ActionRecord.ACTION_NAME_DELETE, undo.taskId, verified,
                                       "task still present after delete");
               writeAudit(txId, task, undo.taskId, ActionRecord.ACTION_NAME_DELETE,
                         AdminChangeRecord.ACTION_ROLLBACK, null, null,
                         verified ? AdminChangeRecord.STATUS_VERIFIED : AdminChangeRecord.STATUS_FAILED,
                         backupRef, reviewOutcome, user);

               if(!verified) {
                  failures.add(new RollbackFailure(undo.taskId,
                     "rollback of create reported the task as still present after delete"));
               }
            }
            else if(ScheduleChangeRequest.VERB_UPDATE.equals(undo.originalVerb)) {
               // Undo an update: save the pre-image captured during apply back, in its folder.
               scheduleManager.setScheduleTask(undo.taskId, undo.recreateTask,
                                               getFolderEntry(undo.storedTask, undo.orgId), user,
                                               undo.storedTask);
               boolean verified = undo.beforeProjection != null && undo.beforeProjection.equals(
                  ScheduleXmlProjection.project(scheduleManager.getScheduleTask(undo.taskId)));
               ScheduleTaskAudit.write(user, ActionRecord.ACTION_NAME_EDIT, undo.taskId, verified,
                                       "task not restored as it was stored before");
               writeAudit(txId, task, undo.taskId, ActionRecord.ACTION_NAME_EDIT,
                         AdminChangeRecord.ACTION_ROLLBACK, null, null,
                         verified ? AdminChangeRecord.STATUS_VERIFIED : AdminChangeRecord.STATUS_FAILED,
                         backupRef, reviewOutcome, user);

               if(!verified) {
                  failures.add(new RollbackFailure(undo.taskId,
                     "rollback of update did not restore the task as it was stored before"));
               }
            }
            else {
               // Undo a delete: re-create the task from the copy of the stored task captured
               // during apply, in its folder. The save is checked as any untrusted save of the
               // caller (scheduler permission, owner organization), and its batch action targets
               // against the stored task, which the caller just deleted. The ADMIN over the owner
               // the re-create needs was checked when the delete was planned.
               scheduleManager.setScheduleTask(undo.taskId, undo.recreateTask,
                                               getFolderEntry(undo.storedTask, undo.orgId), user,
                                               undo.storedTask);

               // the re-create grants only the owner, give the task back the permission it had
               if(undo.permission != null) {
                  scheduleGateway.restoreTaskPermission(undo.taskId, undo.permission);
               }

               boolean verified = scheduleManager.getScheduleTask(undo.taskId) != null;
               ScheduleTaskAudit.write(user, ActionRecord.ACTION_NAME_CREATE, undo.taskId, verified,
                                       "task still missing after re-create");
               writeAudit(txId, task, undo.taskId, ActionRecord.ACTION_NAME_CREATE,
                         AdminChangeRecord.ACTION_ROLLBACK, null, null,
                         verified ? AdminChangeRecord.STATUS_VERIFIED : AdminChangeRecord.STATUS_FAILED,
                         backupRef, reviewOutcome, user);

               if(!verified) {
                  failures.add(new RollbackFailure(undo.taskId,
                     "rollback of delete reported the task as still missing after re-create"));
               }
            }
         }
         catch(Exception e) {
            // the undo write itself threw: a failed row for the action it attempted
            String attempted = ScheduleChangeRequest.VERB_CREATE.equals(undo.originalVerb) ?
               ActionRecord.ACTION_NAME_DELETE :
               ScheduleChangeRequest.VERB_UPDATE.equals(undo.originalVerb) ?
               ActionRecord.ACTION_NAME_EDIT : ActionRecord.ACTION_NAME_CREATE;
            ScheduleTaskAudit.write(user, attempted, undo.taskId, false, messageOf(e));
            failures.add(new RollbackFailure(undo.taskId, messageOf(e)));
         }
      }

      return failures;
   }

   /**
    * Deep-copies a stored task, every condition and action included, through the same
    * {@code writeXML}/{@code parseXML} pair the task is stored and loaded with, so the copy keeps
    * every stored field (passwords are encrypted on write and decrypted on parse). A
    * {@code clone()} shares the conditions and actions with the stored task. Same as
    * {@code ScheduleTaskImportChangesetApplyService.deepCopy}.
    */
   static inetsoft.sree.schedule.ScheduleTask deepCopy(
      inetsoft.sree.schedule.ScheduleTask task) throws Exception
   {
      StringWriter buffer = new StringWriter();

      try(PrintWriter writer = new PrintWriter(buffer)) {
         task.writeXML(writer);
      }

      Document document = Tool.parseXML(new StringReader(buffer.toString()));
      inetsoft.sree.schedule.ScheduleTask copy = new inetsoft.sree.schedule.ScheduleTask();
      copy.parseXML(document.getDocumentElement());
      return copy;
   }

   /**
    * Gets the entry of the folder a stored task is in, or {@code null} for the root folder.
    * {@code ScheduleManager.setScheduleTask} puts a task saved without a folder entry in the root
    * folder, whatever its own path is.
    */
   static AssetEntry getFolderEntry(inetsoft.sree.schedule.ScheduleTask task, String orgId) {
      String path = task.getPath();

      if(path == null || path.isEmpty() || "/".equals(path)) {
         return null;
      }

      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK_FOLDER,
                            path, null, orgId);
   }

   private void writeAudit(String txId, String task, String taskId, String actionRecordName,
                           String adminAction, String before, String after, String status,
                           String backupRef, String reviewOutcome, Principal user)
   {
      try {
         AdminChangeRecord record = new AdminChangeRecord();
         record.setTransactionId(txId);
         record.setTaskDescription(task);
         record.setProperty(taskId);
         record.setObjectType(ActionRecord.OBJECT_TYPE_TASK);
         record.setBeforeValue(before);
         record.setAfterValue(after);
         record.setAction(adminAction);
         record.setStatus(status);
         record.setRiskLevel(AdminChangeRecord.RISK_HIGH);
         record.setSnapshotScope(AdminChangeRecord.SCOPE_STORAGE);
         record.setBackupRef(backupRef);
         record.setReviewOutcome(reviewOutcome);
         record.setUserName(user == null ? null : user.getName());
         record.setActionTimestamp(new Timestamp(System.currentTimeMillis()));
         record.setServerHostName(Tool.getHost());
         Audit.getInstance().auditAdminChange(record, user);
      }
      catch(Exception auditFailure) {
         // An audit write must never replace the real outcome -- same rule
         // AdminChangeService.applyChange follows for properties.
         LOG.error("Failed to write schedule-task admin change audit record for transaction {}",
                   txId, auditFailure);
      }
   }

   private static String lastStatus(List<ApplyOutcome> results) {
      return results.isEmpty() ? null : results.get(results.size() - 1).status();
   }

   private static String messageOf(Throwable e) {
      return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
   }

   private static String newIdSuffix() {
      return String.format("%016x", RANDOM.nextLong());
   }

   /** One undo descriptor built during apply, replayed in reverse by {@link #rollback}. */
   private static final class Undo {
      Undo(String originalVerb, String taskId, String orgId,
           inetsoft.sree.schedule.ScheduleTask storedTask,
           inetsoft.sree.schedule.ScheduleTask recreateTask, Permission permission,
           String beforeProjection)
      {
         this.beforeProjection = beforeProjection;
         this.originalVerb = originalVerb;
         this.taskId = taskId;
         this.orgId = orgId;
         this.storedTask = storedTask;
         this.recreateTask = recreateTask;
         this.permission = permission;
      }

      final String originalVerb;
      final String taskId;
      final String orgId;
      /** The projection of the task before the change, for the verbs that restore it. */
      final String beforeProjection;
      // The fields below are only set when originalVerb is delete or update.
      /** The task as it was stored before the delete. */
      final inetsoft.sree.schedule.ScheduleTask storedTask;
      /** A deep copy of {@link #storedTask}, the task to re-create. */
      final inetsoft.sree.schedule.ScheduleTask recreateTask;
      /** The permission of the task before the delete, or {@code null} if it had none. */
      final Permission permission;
   }

   private static final Logger LOG = LoggerFactory.getLogger(ScheduleChangesetApplyService.class);
   private static final SecureRandom RANDOM = new SecureRandom();
   /** Serializes the entire body of {@link #apply} -- same rationale as {@code
    * AdminChangesetApplyService#APPLY_LOCK}: JVM-local only, does not protect a clustered
    * deployment or a concurrent edit made through Enterprise Manager directly. */
   private static final ReentrantLock APPLY_LOCK = new ReentrantLock();
   private final ScheduleChangePlanService planService;
   private final AdminScheduleGateway scheduleGateway;
   private final ScheduleManager scheduleManager;
   private final AdminBackupService backupService;
}
