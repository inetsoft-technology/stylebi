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

import inetsoft.web.api.schedule.ScheduleTask;
import inetsoft.web.api.schedule.UnsupportedScheduleItem;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.web.admin.ai.AdminChangesetApplyService;
import inetsoft.web.admin.ai.ApplyResult;
import inetsoft.web.admin.ai.ResolvedPlan;
import inetsoft.web.admin.schedule.model.TaskListModel;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Same gate shape as {@code AdminChangesetControllerTest} -- the bearer-token backstop and
 * site-admin check are copied verbatim, so these tests mirror that file's coverage of them. */
@Tag("core")
@ExtendWith(MockitoExtension.class)
class AdminScheduleControllerTest {
   @Mock private AdminScheduleGateway scheduleGateway;
   @Mock private ScheduleChangePlanService planService;
   @Mock private ScheduleChangesetApplyService applyService;
   @Mock private AdminScheduleFolderGateway folderGateway;
   @Mock private ScheduleFolderChangePlanService folderPlanService;
   @Mock private ScheduleFolderChangesetApplyService folderApplyService;
   @Mock private AdminScheduleCycleGateway cycleGateway;
   @Mock private ScheduleCycleChangePlanService cyclePlanService;
   @Mock private ScheduleCycleChangesetApplyService cycleApplyService;
   @Mock private ScheduleRedistributionService redistributionService;
   @Mock private Principal principal;
   @Mock private OrganizationManager orgManager;
   private AdminScheduleController controller;
   private MockedStatic<OrganizationManager> orgManagerStatic;

   @BeforeEach void setup() {
      controller = new AdminScheduleController(scheduleGateway, planService, applyService,
         folderGateway, folderPlanService, folderApplyService, cycleGateway, cyclePlanService,
         cycleApplyService, redistributionService);

      orgManagerStatic = mockStatic(OrganizationManager.class, withSettings().lenient());
      orgManagerStatic.when(OrganizationManager::getInstance).thenReturn(orgManager);
      lenient().when(orgManager.isSiteAdmin(principal)).thenReturn(true);

      MockHttpServletRequest request = new MockHttpServletRequest();
      request.addHeader("Authorization", "Bearer test-jwt");
      RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
   }

   @AfterEach void tearDown() {
      orgManagerStatic.close();
      RequestContextHolder.resetRequestAttributes();
   }

   @Test void listTasksThrowsForbiddenWithoutBearerToken() {
      RequestContextHolder.setRequestAttributes(
         new ServletRequestAttributes(new MockHttpServletRequest()));

      ResponseStatusException ex =
         assertThrows(ResponseStatusException.class, () -> controller.listTasks(principal));
      assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
      verifyNoInteractions(scheduleGateway);
   }

   @Test void listTasksThrowsForbiddenForNonSiteAdmin() {
      when(orgManager.isSiteAdmin(principal)).thenReturn(false);

      ResponseStatusException ex =
         assertThrows(ResponseStatusException.class, () -> controller.listTasks(principal));
      assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
      verifyNoInteractions(scheduleGateway);
   }

   @Test void listTasksDelegatesToScheduleGateway() throws Exception {
      AdminScheduleTaskList list = new AdminScheduleTaskList();
      when(scheduleGateway.getScheduleTasks(isNull(), eq(principal))).thenReturn(list);

      AdminScheduleTaskList result = controller.listTasks(principal);

      assertSame(list, result);
   }

   // Bug #76351 (ST-001): a built-in system task (e.g. "__balance tasks__") has no API DTO for its
   // condition/action, which used to make getTaskConditions/getTaskActions throw and this endpoint
   // 500. getTask must use the lenient variants instead, so it always returns 200 -- this test does
   // not itself exercise the placeholder substitution (that's a gateway-level concern), only that
   // the controller wires to the lenient methods and returns their result untouched.
   @Test void getTaskDelegatesToLenientConditionsAndActions() throws Exception {
      String taskId = "__balance tasks__";
      ScheduleTask task = new ScheduleTask();
      List<Object> conditions = List.of(new UnsupportedScheduleItem("inetsoft.sree.schedule.TaskBalancerCondition"));
      List<Object> actions = Collections.emptyList();
      when(scheduleGateway.getScheduleTask(taskId, null, principal)).thenReturn(task);
      when(scheduleGateway.getScheduleTaskPath(taskId, principal)).thenReturn("A/B");
      when(scheduleGateway.getTaskConditionsLenient(taskId, null, principal)).thenReturn(conditions);
      when(scheduleGateway.getTaskActionsLenient(eq(taskId), isNull(), eq(principal), anyList()))
         .thenReturn(actions);

      ScheduleTaskView result = controller.getTask(taskId, principal);

      assertSame(task, result.getTask());
      assertEquals("A/B", result.getPath());
      assertEquals(conditions, result.getConditions());
      assertEquals(actions, result.getActions());
      verify(scheduleGateway, never()).getTaskConditions(anyString(), any(), any());
      verify(scheduleGateway, never()).getTaskActions(anyString(), any(), any());
   }

   @Test void previewThrowsForbiddenForNonSiteAdmin() {
      when(orgManager.isSiteAdmin(principal)).thenReturn(false);

      ResponseStatusException ex = assertThrows(ResponseStatusException.class,
         () -> controller.preview(new ScheduleChangePlanRequest(), principal));
      assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
      verifyNoInteractions(planService);
   }

   @Test void previewDelegatesToPlanService() throws Exception {
      ScheduleChangePlanRequest req = new ScheduleChangePlanRequest();
      ResolvedPlan plan = new ResolvedPlan("t", Collections.emptyList(), false, false, "hash", "token");
      when(planService.resolve(req, principal)).thenReturn(plan);

      ResolvedPlan result = controller.preview(req, principal);

      assertSame(plan, result);
   }

   @Test void applyThrowsForbiddenForNonSiteAdmin() {
      when(orgManager.isSiteAdmin(principal)).thenReturn(false);

      ResponseStatusException ex = assertThrows(ResponseStatusException.class,
         () -> controller.apply(new ScheduleApplyRequest(), "http://host/", principal));
      assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
      verifyNoInteractions(applyService);
   }

   @Test void applyDelegatesToApplyService() throws Exception {
      ScheduleApplyRequest req = new ScheduleApplyRequest();
      ApplyResult applied = new ApplyResult("tx-1", AdminChangesetApplyService.STATUS_APPLIED,
                                            null, Collections.emptyList(), null);
      when(applyService.apply(req, principal, "http://host/")).thenReturn(applied);

      ApplyResult result = controller.apply(req, "http://host/", principal);

      assertSame(applied, result);
   }

   // -------------------------------------------------------------------------
   // redistribute-plan (bug 82395) -- delegates to the planner behind the same forbidden gate.
   // -------------------------------------------------------------------------

   @Test void redistributePlanThrowsForbiddenForNonSiteAdmin() {
      when(orgManager.isSiteAdmin(principal)).thenReturn(false);

      ResponseStatusException ex = assertThrows(ResponseStatusException.class,
         () -> controller.redistributePlan(new RedistributePlanRequest(), principal));
      assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
      verifyNoInteractions(redistributionService);
   }

   @Test void redistributePlanDelegatesToThePlanner() throws Exception {
      RedistributePlanRequest req = new RedistributePlanRequest();
      RedistributePlan plan = new RedistributePlan(List.of(), List.of(), 0L);
      when(redistributionService.plan(req)).thenReturn(plan);

      assertSame(plan, controller.redistributePlan(req, principal));
   }

   @Test void redistributePlanRefusalIsABadRequestWithTheFieldNamedMessage() {
      var body = controller.handleIllegalArgument(
         new IllegalArgumentException("startTime: 05:00 must be before endTime (01:00)"));

      assertEquals("failed", body.get("status"));
      assertEquals("startTime: 05:00 must be before endTime (01:00)", body.get("error"));
   }

   // -------------------------------------------------------------------------
   // runTasks / stopTasks (bug 76687) -- delegates per-task-name to the gateway and collects
   // each ScheduleActionOutcome, same forbidden gate as every other route on this controller.
   // -------------------------------------------------------------------------

   @Test void runTasksThrowsForbiddenForNonSiteAdmin() {
      when(orgManager.isSiteAdmin(principal)).thenReturn(false);

      ResponseStatusException ex = assertThrows(ResponseStatusException.class,
         () -> controller.runTasks(TaskListModel.builder().taskNames(List.of("t1")).build(), principal));
      assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
      verifyNoInteractions(scheduleGateway);
   }

   @Test void runTasksDelegatesToGatewayPerTaskName() throws Exception {
      ScheduleActionOutcome outcome1 = new ScheduleActionOutcome("t1", ScheduleActionOutcome.STARTED, null);
      ScheduleActionOutcome outcome2 = new ScheduleActionOutcome("t2", ScheduleActionOutcome.TASK_DISABLED, null);
      when(scheduleGateway.runTask("t1", principal)).thenReturn(outcome1);
      when(scheduleGateway.runTask("t2", principal)).thenReturn(outcome2);

      ScheduleActionResult result = controller.runTasks(
         TaskListModel.builder().taskNames(List.of("t1", "t2")).build(), principal);

      assertEquals(List.of(outcome1, outcome2), result.results());
   }

   @Test void stopTasksThrowsForbiddenForNonSiteAdmin() {
      when(orgManager.isSiteAdmin(principal)).thenReturn(false);

      ResponseStatusException ex = assertThrows(ResponseStatusException.class,
         () -> controller.stopTasks(TaskListModel.builder().taskNames(List.of("t1")).build(), principal));
      assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
      verifyNoInteractions(scheduleGateway);
   }

   @Test void stopTasksDelegatesToGatewayPerTaskName() throws Exception {
      ScheduleActionOutcome outcome = new ScheduleActionOutcome("t1", ScheduleActionOutcome.STOPPED, null);
      when(scheduleGateway.stopTask("t1", principal)).thenReturn(outcome);

      ScheduleActionResult result = controller.stopTasks(
         TaskListModel.builder().taskNames(List.of("t1")).build(), principal);

      assertEquals(List.of(outcome), result.results());
   }

   @Test void previewFoldersThrowsForbiddenForNonSiteAdmin() {
      when(orgManager.isSiteAdmin(principal)).thenReturn(false);

      ResponseStatusException ex = assertThrows(ResponseStatusException.class,
         () -> controller.previewFolders(new ScheduleFolderChangePlanRequest(), principal));
      assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
      verifyNoInteractions(folderPlanService);
   }

   @Test void previewFoldersDelegatesToFolderPlanService() throws Exception {
      ScheduleFolderChangePlanRequest req = new ScheduleFolderChangePlanRequest();
      ResolvedPlan plan = new ResolvedPlan("t", Collections.emptyList(), true, true, "hash", "token");
      when(folderPlanService.resolve(req, principal)).thenReturn(plan);

      ResolvedPlan result = controller.previewFolders(req, principal);

      assertSame(plan, result);
   }

   @Test void applyFoldersThrowsForbiddenForNonSiteAdmin() {
      when(orgManager.isSiteAdmin(principal)).thenReturn(false);

      ResponseStatusException ex = assertThrows(ResponseStatusException.class,
         () -> controller.applyFolders(new ScheduleFolderApplyRequest(), principal));
      assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
      verifyNoInteractions(folderApplyService);
   }

   @Test void applyFoldersDelegatesToFolderApplyService() throws Exception {
      ScheduleFolderApplyRequest req = new ScheduleFolderApplyRequest();
      ApplyResult applied = new ApplyResult("tx-1", AdminChangesetApplyService.STATUS_APPLIED,
                                            null, Collections.emptyList(), null);
      when(folderApplyService.apply(req, principal)).thenReturn(applied);

      ApplyResult result = controller.applyFolders(req, principal);

      assertSame(applied, result);
   }

   @Test void getFolderThrowsForbiddenForNonSiteAdmin() {
      when(orgManager.isSiteAdmin(principal)).thenReturn(false);

      ResponseStatusException ex = assertThrows(ResponseStatusException.class,
         () -> controller.getFolder("/Examples", principal));
      assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
      verifyNoInteractions(folderGateway);
   }

   @Test void getFolderDelegatesToFolderGateway() throws Exception {
      ScheduleFolderView view = ScheduleFolderView.of("/Examples", "admin", Collections.emptyList());
      when(folderGateway.getFolder("/Examples", principal)).thenReturn(view);

      ScheduleFolderView result = controller.getFolder("/Examples", principal);

      assertSame(view, result);
   }

   @Test void getFolderReturnsNotFoundForMissingPath() throws Exception {
      when(folderGateway.getFolder("/Missing", principal)).thenReturn(ScheduleFolderView.notFound());

      ScheduleFolderView result = controller.getFolder("/Missing", principal);

      assertFalse(result.found());
   }

   @Test void handleIllegalArgumentReturnsFailedStatus() {
      var body = controller.handleIllegalArgument(new IllegalArgumentException("bad input"));

      assertEquals("failed", body.get("status"));
      assertEquals("bad input", body.get("error"));
   }

   // PlanHashMismatchException strips taskToken from the plan it carries (see its own javadoc: a
   // 409 conflict must never hand back a token, which would let a caller retry with an unreviewed
   // narrative) -- so the returned plan is a new instance with taskToken nulled, not the same
   // instance as fresh, matching AdminAiControllerTest's own coverage of this exception.
   @Test void handlePlanHashMismatchReturnsConflictWithFreshPlan() {
      ResolvedPlan fresh = new ResolvedPlan("t", Collections.emptyList(), false, false, "new-hash", "new-token");
      var body = controller.handlePlanHashMismatch(
         new AdminChangesetApplyService.PlanHashMismatchException(fresh));

      assertEquals("conflict", body.get("status"));
      ResolvedPlan returnedPlan = (ResolvedPlan) body.get("plan");
      assertEquals(fresh.task(), returnedPlan.task());
      assertEquals(fresh.planHash(), returnedPlan.planHash());
      assertNull(returnedPlan.taskToken());
   }

   // Same scrubbing rule as PlanHashMismatchException above, for the taskToken gate this fix adds:
   // a 409 conflict must never hand back a taskToken either, or a caller could replay an
   // unreviewed narrative against the freshly resolved plan.
   @Test void handleTaskTokenMismatchReturnsConflictWithFreshPlan() {
      ResolvedPlan fresh = new ResolvedPlan("t", Collections.emptyList(), false, false, "new-hash", "new-token");
      var body = controller.handleTaskTokenMismatch(
         new AdminChangesetApplyService.TaskTokenMismatchException(fresh, "taskToken: required"));

      assertEquals("conflict", body.get("status"));
      assertEquals("taskToken: required", body.get("error"));
      ResolvedPlan returnedPlan = (ResolvedPlan) body.get("plan");
      assertEquals(fresh.task(), returnedPlan.task());
      assertEquals(fresh.planHash(), returnedPlan.planHash());
      assertNull(returnedPlan.taskToken());
   }
}
