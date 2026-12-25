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

import inetsoft.sree.security.*;
import inetsoft.web.admin.ai.AdminAiCallerGuard;
import inetsoft.web.admin.ai.AdminChangesetApplyService;
import inetsoft.web.admin.ai.ApplyResult;
import inetsoft.web.admin.ai.ResolvedPlan;
import inetsoft.web.admin.schedule.model.TaskListModel;
import inetsoft.web.security.RequiredPermission;
import inetsoft.web.security.Secured;
import inetsoft.web.viewsheet.service.LinkUri;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * REST controller for the schedule-task admin-plugin area (spec §10). Same {@code
 * requireSiteAdmin}/{@code AdminAiCallerGuard} shape as {@code AdminAiController}/{@code
 * AdminChangesetController} -- copied, not shared, matching the existing precedent for that
 * duplication (neither of those two share it with each other).
 */
@RestController
public class AdminScheduleController {
   @Autowired
   public AdminScheduleController(AdminScheduleGateway scheduleGateway,
                                  ScheduleChangePlanService planService,
                                  ScheduleChangesetApplyService applyService,
                                  AdminScheduleFolderGateway folderGateway,
                                  ScheduleFolderChangePlanService folderPlanService,
                                  ScheduleFolderChangesetApplyService folderApplyService,
                                  AdminScheduleCycleGateway cycleGateway,
                                  ScheduleCycleChangePlanService cyclePlanService,
                                  ScheduleCycleChangesetApplyService cycleApplyService,
                                  ScheduleRedistributionService redistributionService)
   {
      this.scheduleGateway = scheduleGateway;
      this.planService = planService;
      this.applyService = applyService;
      this.folderGateway = folderGateway;
      this.folderPlanService = folderPlanService;
      this.folderApplyService = folderApplyService;
      this.cycleGateway = cycleGateway;
      this.cyclePlanService = cyclePlanService;
      this.cycleApplyService = cycleApplyService;
      this.redistributionService = redistributionService;
   }

   @Secured(@RequiredPermission(
      resourceType = ResourceType.EM_COMPONENT, resource = "settings/schedule/tasks",
      actions = ResourceAction.ACCESS))
   @GetMapping("/api/wiz/v1/admin/schedule/tasks")
   public AdminScheduleTaskList listTasks(Principal user) throws Exception {
      requireSiteAdmin(user);
      // No organizationid filter exposed in this cut (spec §11: list_schedule_tasks takes no
      // arguments) -- getScheduleTasks is already permission-scoped by repository.getScheduleTasks
      // regardless of this parameter.
      return scheduleGateway.getScheduleTasks(null, user);
   }

   @Secured(@RequiredPermission(
      resourceType = ResourceType.EM_COMPONENT, resource = "settings/schedule/tasks",
      actions = ResourceAction.ACCESS))
   @GetMapping("/api/wiz/v1/admin/schedule/tasks/{taskId}")
   public ScheduleTaskView getTask(@PathVariable("taskId") String taskId, Principal user)
      throws Exception
   {
      requireSiteAdmin(user);
      List<ActionIssueView> actionIssues = new ArrayList<>();
      return new ScheduleTaskView(taskId,
         scheduleGateway.getScheduleTaskPath(taskId, user),
         scheduleGateway.getScheduleTaskTimeZone(taskId, user),
         scheduleGateway.getScheduleTask(taskId, null, user),
         scheduleGateway.getTaskConditionsLenient(taskId, null, user),
         scheduleGateway.getTaskActionsLenient(taskId, null, user, actionIssues),
         scheduleGateway.getScheduleTaskEmailZipPasswords(taskId, user),
         actionIssues);
   }

   /**
    * Resolves a schedule-task change plan without mutating anything. See {@code
    * AdminAiController#preview} for the shape this mirrors.
    */
   @Secured(@RequiredPermission(
      resourceType = ResourceType.EM_COMPONENT, resource = "settings/schedule/tasks",
      actions = ResourceAction.ACCESS))
   @PostMapping("/api/wiz/v1/admin/schedule/preview")
   public ResolvedPlan preview(@RequestBody ScheduleChangePlanRequest req, Principal user)
      throws Exception
   {
      requireSiteAdmin(user);
      return planService.resolve(req, user);
   }

   /**
    * Applies a reviewed schedule-task change plan, all-or-nothing. Same status contract as {@code
    * AdminAiController#apply}: {@code applied}/{@code rolled-back}/{@code rollback-failed}, never a
    * non-200 meaning "partially applied".
    */
   @Secured(@RequiredPermission(
      resourceType = ResourceType.EM_COMPONENT, resource = "settings/schedule/tasks",
      actions = ResourceAction.ACCESS))
   @PostMapping("/api/wiz/v1/admin/schedule/apply")
   public ApplyResult apply(@RequestBody ScheduleApplyRequest req, @LinkUri String linkURI,
                            Principal user) throws Exception
   {
      requireSiteAdmin(user);
      return applyService.apply(req, user, linkURI);
   }

   /**
    * Triggers each named task's next run immediately (bug 76687). Unlike {@link #preview}/{@link
    * #apply}, this is not a changeset -- there is nothing to preview and no rollback: each task's
    * run is independent and self-inverse (a run cannot be un-run once its actions fire), matching
    * how Cluster's own pause/resume actions are also applied immediately with no rollback
    * machinery. See {@link AdminScheduleGateway#runTask} for how the scheduler-down/task-disabled
    * conditions are surfaced as a field-named {@link ScheduleActionOutcome#status} rather than a
    * bare localized message.
    */
   @Secured(@RequiredPermission(
      resourceType = ResourceType.EM_COMPONENT, resource = "settings/schedule/tasks",
      actions = ResourceAction.ACCESS))
   @PostMapping("/api/wiz/v1/admin/schedule/run-tasks")
   public ScheduleActionResult runTasks(@RequestBody TaskListModel req, Principal user)
      throws Exception
   {
      requireSiteAdmin(user);
      List<ScheduleActionOutcome> outcomes = new ArrayList<>();

      for(String taskName : req.taskNames()) {
         outcomes.add(scheduleGateway.runTask(taskName, user));
      }

      return new ScheduleActionResult(outcomes);
   }

   /**
    * Stops each named task's currently-executing run, if any (bug 76687). See {@link #runTasks}
    * for why this is not a changeset, and {@link AdminScheduleGateway#stopTask} for why a stop is
    * not preconditioned on the task's current run status client-side.
    */
   @Secured(@RequiredPermission(
      resourceType = ResourceType.EM_COMPONENT, resource = "settings/schedule/tasks",
      actions = ResourceAction.ACCESS))
   @PostMapping("/api/wiz/v1/admin/schedule/stop-tasks")
   public ScheduleActionResult stopTasks(@RequestBody TaskListModel req, Principal user)
      throws Exception
   {
      requireSiteAdmin(user);
      List<ScheduleActionOutcome> outcomes = new ArrayList<>();

      for(String taskName : req.taskNames()) {
         outcomes.add(scheduleGateway.stopTask(taskName, user));
      }

      return new ScheduleActionResult(outcomes);
   }

   /**
    * Works out what Enterprise Manager's Balance Tasks would do to the named tasks, without
    * saving anything: the new conditions of every task that changes, and the tasks left out with
    * the reason. The caller turns each task into an update of the {@link #preview}/{@link #apply}
    * plan, which supplies the preview, sign-off, drift check and rollback. See {@link
    * ScheduleRedistributionService}.
    */
   @Secured(@RequiredPermission(
      resourceType = ResourceType.EM_COMPONENT, resource = "settings/schedule/tasks",
      actions = ResourceAction.ACCESS))
   @PostMapping("/api/wiz/v1/admin/schedule/redistribute-plan")
   public RedistributePlan redistributePlan(@RequestBody RedistributePlanRequest req,
                                            Principal user) throws Exception
   {
      requireSiteAdmin(user);
      return redistributionService.plan(req);
   }

   /**
    * Resolves a schedule-task FOLDER change plan without mutating anything (design
    * track-folder/01-design.md §2). Same shape as {@link #preview}.
    */
   @Secured(@RequiredPermission(
      resourceType = ResourceType.EM_COMPONENT, resource = "settings/schedule/tasks",
      actions = ResourceAction.ACCESS))
   @PostMapping("/api/wiz/v1/admin/schedule/folders/preview")
   public ResolvedPlan previewFolders(@RequestBody ScheduleFolderChangePlanRequest req, Principal user)
      throws Exception
   {
      requireSiteAdmin(user);
      return folderPlanService.resolve(req, user);
   }

   /**
    * Applies a reviewed schedule-task FOLDER change plan, all-or-nothing. Same status contract as
    * {@link #apply}.
    */
   @Secured(@RequiredPermission(
      resourceType = ResourceType.EM_COMPONENT, resource = "settings/schedule/tasks",
      actions = ResourceAction.ACCESS))
   @PostMapping("/api/wiz/v1/admin/schedule/folders/apply")
   public ApplyResult applyFolders(@RequestBody ScheduleFolderApplyRequest req, Principal user)
      throws Exception
   {
      requireSiteAdmin(user);
      return folderApplyService.apply(req, user);
   }

   /**
    * Reads one schedule-task folder. {@code found: false} for a non-existent path is a normal 200
    * answer, not an error (mirrors {@code get_viewsheet_folder}'s own convention, design §2) --
    * deliberately NOT a reuse of EM's own whole-tree {@code GET /api/em/schedule/folder/get}
    * response shape.
    */
   @Secured(@RequiredPermission(
      resourceType = ResourceType.EM_COMPONENT, resource = "settings/schedule/tasks",
      actions = ResourceAction.ACCESS))
   @GetMapping("/api/wiz/v1/admin/schedule/folders")
   public ScheduleFolderView getFolder(@RequestParam("path") String path, Principal user)
      throws Exception
   {
      requireSiteAdmin(user);
      return folderGateway.getFolder(path, user);
   }

   /**
    * Resolves a Scheduled Cycle change plan without mutating anything (bug #76848, design §3.2).
    * Same shape as {@link #preview}/{@link #previewFolders}.
    */
   @Secured(@RequiredPermission(
      resourceType = ResourceType.EM_COMPONENT, resource = "settings/schedule/cycles",
      actions = ResourceAction.ACCESS))
   @PostMapping("/api/wiz/v1/admin/schedule/cycles/preview")
   public ResolvedPlan previewCycles(@RequestBody ScheduleCycleChangePlanRequest req, Principal user)
      throws Exception
   {
      requireSiteAdmin(user);
      return cyclePlanService.resolve(req, user);
   }

   /**
    * Applies a reviewed Scheduled Cycle change plan, all-or-nothing. Same status contract as
    * {@link #apply}/{@link #applyFolders}.
    */
   @Secured(@RequiredPermission(
      resourceType = ResourceType.EM_COMPONENT, resource = "settings/schedule/cycles",
      actions = ResourceAction.ACCESS))
   @PostMapping("/api/wiz/v1/admin/schedule/cycles/apply")
   public ApplyResult applyCycles(@RequestBody ScheduleCycleApplyRequest req, Principal user)
      throws Exception
   {
      requireSiteAdmin(user);
      return cycleApplyService.apply(req, user);
   }

   /** Every Scheduled Cycle the caller may see (bug #76848, design §3.2). */
   @Secured(@RequiredPermission(
      resourceType = ResourceType.EM_COMPONENT, resource = "settings/schedule/cycles",
      actions = ResourceAction.ACCESS))
   @GetMapping("/api/wiz/v1/admin/schedule/cycles")
   public List<ScheduleCycleView> listCycles(Principal user) throws Exception {
      requireSiteAdmin(user);
      return cycleGateway.listCycles(user);
   }

   /**
    * Reads one Scheduled Cycle. Unlike {@link #getFolder}, a nonexistent name is a 404 ({@code
    * MissingResourceException}), not a {@code found:false} 200 -- the wiz tool layer translates
    * that into {@code found:false} instead (design §3.2, since {@link ScheduleCycleView} carries
    * no {@code found} sentinel field of its own).
    */
   @Secured(@RequiredPermission(
      resourceType = ResourceType.EM_COMPONENT, resource = "settings/schedule/cycles",
      actions = ResourceAction.ACCESS))
   @GetMapping("/api/wiz/v1/admin/schedule/cycles/{name}")
   public ScheduleCycleView getCycle(@PathVariable("name") String name, Principal user)
      throws Exception
   {
      requireSiteAdmin(user);
      ScheduleCycleView view = cycleGateway.getCycle(name, user);

      if(view == null) {
         throw new inetsoft.web.security.auth.MissingResourceException(name);
      }

      return view;
   }

   /** Same rationale and shape as {@code AdminAiController#requireSiteAdmin} -- see there. */
   private void requireSiteAdmin(Principal user) {
      AdminAiCallerGuard.requireBearerAuthenticatedRequest();

      if(!OrganizationManager.getInstance().isSiteAdmin(user)) {
         throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Site Administrator role required");
      }
   }

   @ExceptionHandler(IllegalArgumentException.class)
   @ResponseStatus(HttpStatus.BAD_REQUEST)
   @ResponseBody
   public Map<String, String> handleIllegalArgument(IllegalArgumentException ex) {
      return Map.of("status", "failed", "error", String.valueOf(ex.getMessage()));
   }

   @ExceptionHandler(inetsoft.web.security.auth.MissingResourceException.class)
   @ResponseStatus(HttpStatus.NOT_FOUND)
   @ResponseBody
   public Map<String, String> handleMissingResource(inetsoft.web.security.auth.MissingResourceException ex) {
      return Map.of("status", "not-found", "error", String.valueOf(ex.getMessage()));
   }

   @ExceptionHandler(AdminChangesetApplyService.PlanHashMismatchException.class)
   @ResponseStatus(HttpStatus.CONFLICT)
   @ResponseBody
   public Map<String, Object> handlePlanHashMismatch(
      AdminChangesetApplyService.PlanHashMismatchException ex)
   {
      return Map.of("status", "conflict", "error", String.valueOf(ex.getMessage()),
                    "plan", ex.current());
   }

   @ExceptionHandler(AdminChangesetApplyService.TaskTokenMismatchException.class)
   @ResponseStatus(HttpStatus.CONFLICT)
   @ResponseBody
   public Map<String, Object> handleTaskTokenMismatch(
      AdminChangesetApplyService.TaskTokenMismatchException ex)
   {
      return Map.of("status", "conflict", "error", String.valueOf(ex.getMessage()),
                    "plan", ex.current());
   }

   private final AdminScheduleGateway scheduleGateway;
   private final ScheduleChangePlanService planService;
   private final ScheduleChangesetApplyService applyService;
   private final AdminScheduleFolderGateway folderGateway;
   private final ScheduleFolderChangePlanService folderPlanService;
   private final ScheduleFolderChangesetApplyService folderApplyService;
   private final AdminScheduleCycleGateway cycleGateway;
   private final ScheduleCycleChangePlanService cyclePlanService;
   private final ScheduleCycleChangesetApplyService cycleApplyService;
   private final ScheduleRedistributionService redistributionService;
}
