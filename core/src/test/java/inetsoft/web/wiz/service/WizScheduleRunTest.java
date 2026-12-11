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
package inetsoft.web.wiz.service;

import inetsoft.sree.internal.SUtil;
import inetsoft.sree.schedule.ScheduleClient;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.TimeCondition;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.util.XSessionService;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.admin.schedule.ScheduleService;
import inetsoft.web.admin.schedule.ScheduleTaskFolderService;
import inetsoft.web.admin.schedule.ScheduleTaskService;
import inetsoft.web.admin.schedule.model.ScheduleTaskModel;
import inetsoft.web.wiz.WizControllerErrorHandler;
import inetsoft.web.wiz.controller.WizScheduleController;
import inetsoft.web.wiz.service.WizScheduleService.RunResult;
import inetsoft.web.wiz.service.WizScheduleService.TaskView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.security.Principal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Vector;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

/**
 * Redmine #82563 (S6): the Schedule page's "Run Now" and "Stop Now" for the plugin. The portal's
 * own {@link ScheduleService#runScheduledTask} and {@link ScheduleService#stopScheduledTask} run
 * for real here, with the real {@link ScheduleService#checkRunNow} of the dry run: only the task
 * manager, the scheduler client and the task model of the Schedule page are stand-ins. What is
 * pinned: the task id the portal service is given is the one the portal client sends, the portal's
 * own refusals (scheduler not started, disabled task, no read right on the owner, a task of
 * another organization) keep their text and become client errors, a dry run says what the run
 * says, and a task the caller cannot see is not found and reaches nothing.
 */
@Tag("core")
class WizScheduleRunTest {
   private static final String ORG = "orgA";
   private static final IdentityID BOB = new IdentityID("bob", ORG);
   private static final IdentityID ALICE = new IdentityID("alice", ORG);

   private MockedStatic<XSessionService> sessionStatic;
   private MockedStatic<OrganizationManager> orgStatic;
   private MockedStatic<ScheduleManager> managerStatic;
   private MockedStatic<Audit> auditStatic;
   private MockedStatic<SUtil> sutilStatic;

   private final SecurityEngine engine = mock(SecurityEngine.class);
   private final ScheduleManager manager = mock(ScheduleManager.class);
   private final ScheduleClient client = mock(ScheduleClient.class);
   private final Map<String, ScheduleTask> stored = new HashMap<>();
   private ScheduleService portal;
   private WizScheduleService service;
   private SRPrincipal wiz;
   private boolean ownerReadable = true;

   @BeforeEach
   void setUp() throws Exception {
      sessionStatic = mockStatic(XSessionService.class);
      sessionStatic.when(XSessionService::getService).thenReturn(mock(XSessionService.class));

      OrganizationManager organizations = mock(OrganizationManager.class);
      orgStatic = mockStatic(OrganizationManager.class);
      orgStatic.when(OrganizationManager::getInstance).thenReturn(organizations);
      lenient().when(organizations.getCurrentOrgID(any(Principal.class))).thenReturn(ORG);

      // everything real but the owner's read right, which the portal service asks the manager for
      managerStatic = mockStatic(ScheduleManager.class, CALLS_REAL_METHODS);
      managerStatic.when(() -> ScheduleManager.hasTaskPermission(
         any(IdentityID.class), any(Principal.class), eq(ResourceAction.READ)))
         .thenAnswer(inv -> ownerReadable);

      auditStatic = mockStatic(Audit.class);
      auditStatic.when(Audit::getInstance).thenReturn(mock(Audit.class));
      // the audit record reads server properties, which a unit test does not have
      sutilStatic = mockStatic(SUtil.class, CALLS_REAL_METHODS);
      // a principal's text (in a refusal message) asks the server whether it is multi-tenant
      sutilStatic.when(SUtil::isMultiTenant).thenReturn(false);
      sutilStatic.when(() -> SUtil.getActionRecord(
         any(Principal.class), anyString(), anyString(), anyString()))
         .thenReturn(mock(ActionRecord.class));

      // the portal service itself is real; the task model of the Schedule page is not
      portal = spy(new ScheduleService(null, manager, client, null, null, null, null, null, null,
                                       null, null, null, null));
      doReturn(mock(ScheduleTaskModel.class)).when(portal).createTaskModel(any(), any(), any(), any());
      doReturn(true).when(portal).isPortalVisible(any(), any());
      doReturn(null).when(portal).getActivity(anyString());

      ScheduleTaskService tasks = mock(ScheduleTaskService.class);
      when(engine.checkPermission(any(), any(ResourceType.class), anyString(),
                                  any(ResourceAction.class))).thenReturn(true);
      WizDashboardAccess access = new WizDashboardAccess(mock(AssetRepository.class), engine);
      WizScheduleViews views = new WizScheduleViews(
         portal, tasks, access, condition -> condition.getClass().getSimpleName());
      service = new WizScheduleService(
         access, manager, tasks, portal, mock(ScheduleTaskFolderService.class), views,
         new WizScheduleConditions(portal, tasks), new WizScheduleService.Environment() {
            @Override
            public inetsoft.uql.viewsheet.VSBookmarkInfo[] bookmarks(AssetEntry entry,
                                                                     IdentityID caller)
            {
               return new inetsoft.uql.viewsheet.VSBookmarkInfo[0];
            }

            @Override
            public String sender(IdentityID caller) {
               return "bob@x.com";
            }

            @Override
            public boolean fromEmailEnabled() {
               return false;
            }

            @Override
            public java.util.List<String> defaultSenders(IdentityID caller) {
               return java.util.List.of("bob@x.com");
            }
         });

      when(manager.getScheduleTasks(any(Principal.class))).thenReturn(new Vector<>());
      when(manager.getScheduleTask(anyString())).thenAnswer(
         inv -> stored.get((String) inv.getArgument(0)));
      when(manager.getScheduleTask(anyString(), anyString())).thenAnswer(
         inv -> stored.get((String) inv.getArgument(0)));

      wiz = new SRPrincipal(BOB, new IdentityID[0], new String[0], ORG, 42L);
      wiz.setProperty("wiz", "true");
   }

   @AfterEach
   void tearDown() {
      sutilStatic.close();
      auditStatic.close();
      managerStatic.close();
      orgStatic.close();
      sessionStatic.close();
   }

   @Test
   void runAsksTheSchedulerForTheTaskIdTheSchedulePageSends() throws Exception {
      ScheduleTask task = store("Daily", BOB);
      when(client.isReady()).thenReturn(true);

      RunResult result = service.run("Daily", null, wiz);

      assertEquals("run", result.action());
      assertTrue(result.requested());
      assertEquals("Daily", result.task().name());
      // the page sends Tool.byteEncode(task id); the portal service decodes it
      verify(client).runNow(task.getTaskId());
      verify(client, never()).stopNow(anyString());
   }

   @Test
   void aTaskIdWithNonLatinCharactersGoesThroughTheSameEncodingTheSchedulePageUses()
      throws Exception
   {
      ScheduleTask task = store("日报", BOB);
      when(client.isReady()).thenReturn(true);

      service.run("日报", null, wiz);

      // byteEncode turns the characters into [..] escapes and the portal service decodes them
      // again: the scheduler receives the task id as stored
      assertNotEquals(task.getTaskId(), Tool.byteEncode(task.getTaskId()));
      verify(client).runNow(task.getTaskId());
   }

   @Test
   void aSchedulerThatIsNotStartedRefusesTheRunWithThePortalTextAndRunsNothing() throws Exception {
      store("Daily", BOB);
      when(client.isReady()).thenReturn(false);

      MessageException dry = assertThrows(MessageException.class,
         () -> service.validateRun("Daily", null, wiz));
      MessageException real = assertThrows(MessageException.class,
         () -> service.run("Daily", null, wiz));

      assertNotNull(real.getMessage());
      assertEquals(real.getMessage(), dry.getMessage(), "the dry run says what the run says");
      verify(client, never()).runNow(anyString());
   }

   @Test
   void aDisabledTaskIsRefusedLikeThePortalDoes() throws Exception {
      ScheduleTask task = store("Daily", BOB);
      task.setEnabled(false);
      when(client.isReady()).thenReturn(true);

      MessageException dry = assertThrows(MessageException.class,
         () -> service.validateRun("Daily", null, wiz));
      MessageException real = assertThrows(MessageException.class,
         () -> service.run("Daily", null, wiz));

      assertEquals(real.getMessage(), dry.getMessage());
      verify(client, never()).runNow(anyString());
   }

   /**
    * The portal service has one copy of the refusals that the real run and the dry run make, so
    * all four are pinned here for both, with the same exception type and the same text: a task
    * that does not resolve, no read right on the owner, a scheduler that is not started and a
    * disabled task.
    */
   @Test
   void theRunAndTheDryRunMakeTheSameFourRefusals() throws Exception {
      ScheduleTask task = store("Daily", BOB);
      String encoded = Tool.byteEncode(task.getTaskId());
      String missing = Tool.byteEncode(ORG + "/Nope");

      // 1. the task does not resolve in the caller's organization
      when(client.isReady()).thenReturn(true);
      assertSameRefusal(MessageException.class, () -> portal.checkRunNow(missing, wiz),
                        () -> portal.runScheduledTask(missing, wiz));

      // 2. no read right on the task's owner
      ownerReadable = false;
      assertSameRefusal(inetsoft.sree.security.SecurityException.class,
                        () -> portal.checkRunNow(encoded, wiz),
                        () -> portal.runScheduledTask(encoded, wiz));
      ownerReadable = true;

      // 3. the scheduler is not started
      when(client.isReady()).thenReturn(false);
      assertSameRefusal(MessageException.class, () -> portal.checkRunNow(encoded, wiz),
                        () -> portal.runScheduledTask(encoded, wiz));

      // 4. the task is disabled
      when(client.isReady()).thenReturn(true);
      task.setEnabled(false);
      assertSameRefusal(MessageException.class, () -> portal.checkRunNow(encoded, wiz),
                        () -> portal.runScheduledTask(encoded, wiz));

      verify(client, never()).runNow(anyString());
   }

   private static void assertSameRefusal(Class<? extends Exception> type,
                                         org.junit.jupiter.api.function.Executable dry,
                                         org.junit.jupiter.api.function.Executable real)
   {
      Exception dryRefusal = assertThrows(type, dry);
      Exception realRefusal = assertThrows(type, real);
      assertNotNull(realRefusal.getMessage());
      assertEquals(realRefusal.getMessage(), dryRefusal.getMessage(),
                   "the dry run says what the run says");
   }

   /**
    * What the portal's run did before the refusals were shared stays: a run refused because the
    * scheduler is not started or the task is disabled writes a failure audit record, a task that
    * does not resolve or is not readable writes none. The plain {@code checkRunNow} writes none.
    */
   @Test
   void theAuditRecordOfARefusedRunIsAsThePortalWroteIt() throws Exception {
      ScheduleTask task = store("Daily", BOB);
      String encoded = Tool.byteEncode(task.getTaskId());
      String missing = Tool.byteEncode(ORG + "/Nope");

      // nothing is audited by the plain check, or by a run of a task that does not resolve or that
      // the caller may not read
      when(client.isReady()).thenReturn(false);
      assertThrows(MessageException.class, () -> portal.checkRunNow(encoded, wiz));
      assertThrows(MessageException.class, () -> portal.checkRunNow(encoded, wiz, false));
      assertThrows(MessageException.class, () -> portal.runScheduledTask(missing, wiz));
      ownerReadable = false;
      assertThrows(inetsoft.sree.security.SecurityException.class,
                   () -> portal.runScheduledTask(encoded, wiz));
      ownerReadable = true;
      sutilStatic.verify(() -> SUtil.getActionRecord(
         any(Principal.class), anyString(), anyString(), anyString()), never());

      // a run refused by the scheduler state is audited as a failure, once each
      assertThrows(MessageException.class, () -> portal.runScheduledTask(encoded, wiz));
      sutilStatic.verify(() -> SUtil.getActionRecord(
         any(Principal.class), eq(ActionRecord.ACTION_NAME_RUN), eq(task.getTaskId()),
         eq(ActionRecord.OBJECT_TYPE_TASK)), times(1));
      when(client.isReady()).thenReturn(true);
      task.setEnabled(false);
      assertThrows(MessageException.class, () -> portal.runScheduledTask(encoded, wiz));
      sutilStatic.verify(() -> SUtil.getActionRecord(
         any(Principal.class), eq(ActionRecord.ACTION_NAME_RUN), eq(task.getTaskId()),
         eq(ActionRecord.OBJECT_TYPE_TASK)), times(2));
   }

   @Test
   void aDryRunShowsTheTaskAndStartsNothing() throws Exception {
      store("Daily", BOB);
      when(client.isReady()).thenReturn(true);

      TaskView view = service.validateRun("Daily", null, wiz);

      assertEquals("Daily", view.name());
      verify(client, never()).runNow(anyString());
      // no audit record: "Run Now" would be accepted, nothing was refused
      sutilStatic.verify(() -> SUtil.getActionRecord(
         any(Principal.class), anyString(), anyString(), anyString()), never());
   }

   /**
    * Redmine #83606: the dry run is the only call the plugin can make when the run would be
    * refused, so the refusals the Schedule page audits (scheduler not started, task disabled) are
    * audited by the dry run, once, as the page's run writes them; a task that does not resolve and
    * no read right write none, as on the page.
    */
   @Test
   void aDryRunRefusedBySchedulerStateOrDisabledTaskWritesTheFailureRecordOnce() throws Exception {
      ScheduleTask task = store("Daily", BOB);
      ActionRecord record = mock(ActionRecord.class);
      sutilStatic.when(() -> SUtil.getActionRecord(
         any(Principal.class), eq(ActionRecord.ACTION_NAME_RUN), eq(task.getTaskId()),
         eq(ActionRecord.OBJECT_TYPE_TASK))).thenReturn(record);
      Audit audit = Audit.getInstance();

      // scheduler not started
      when(client.isReady()).thenReturn(false);
      MessageException notStarted = assertThrows(MessageException.class,
         () -> service.validateRun("Daily", null, wiz));
      sutilStatic.verify(() -> SUtil.getActionRecord(
         any(Principal.class), eq(ActionRecord.ACTION_NAME_RUN), eq(task.getTaskId()),
         eq(ActionRecord.OBJECT_TYPE_TASK)), times(1));
      verify(record).setObjectUser(BOB.name);
      verify(record).setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
      verify(record).setActionError(notStarted.getMessage());
      verify(audit, times(1)).auditAction(eq(record), any(Principal.class));

      // task disabled
      when(client.isReady()).thenReturn(true);
      task.setEnabled(false);
      MessageException disabled = assertThrows(MessageException.class,
         () -> service.validateRun("Daily", null, wiz));
      verify(record).setActionError(disabled.getMessage());
      verify(audit, times(2)).auditAction(eq(record), any(Principal.class));

      // the real run is refused with the same text and writes its own single row; nothing else did
      assertThrows(MessageException.class, () -> service.run("Daily", null, wiz));
      verify(audit, times(3)).auditAction(eq(record), any(Principal.class));
      verify(client, never()).runNow(anyString());
   }

   @Test
   void aDryRunRefusedBeforeTheRunRefusalsWritesNoRecord() throws Exception {
      store("Daily", BOB);
      when(client.isReady()).thenReturn(false);

      // no read right on the owner
      ownerReadable = false;
      assertThrows(inetsoft.sree.security.SecurityException.class,
                   () -> service.validateRun("Daily", null, wiz));
      ownerReadable = true;
      // a task that does not resolve in the caller's organization
      assertThrows(MessageException.class,
                   () -> portal.checkRunNow(Tool.byteEncode(ORG + "/Nope"), wiz, true));
      // a task the caller cannot see
      doReturn(false).when(portal).isPortalVisible(any(), any());
      assertThrows(IllegalArgumentException.class,
                   () -> service.validateRun("Daily", null, wiz));

      sutilStatic.verify(() -> SUtil.getActionRecord(
         any(Principal.class), anyString(), anyString(), anyString()), never());
      Audit audit = Audit.getInstance();
      verify(audit, never()).auditAction(any(ActionRecord.class), any(Principal.class));
   }

   @Test
   void aFailingAuditNeverReplacesTheRefusalOfTheDryRun() throws Exception {
      store("Daily", BOB);
      when(client.isReady()).thenReturn(false);
      Audit audit = Audit.getInstance();
      doThrow(new RuntimeException("audit down")).when(audit)
         .auditAction(any(ActionRecord.class), any(Principal.class));

      MessageException refused = assertThrows(MessageException.class,
         () -> service.validateRun("Daily", null, wiz));

      assertNotEquals("audit down", refused.getMessage());
   }

   @Test
   void noReadRightOnTheOwnerIsASecurityRefusalForTheRunAndTheDryRun() throws Exception {
      store("Daily", BOB);
      when(client.isReady()).thenReturn(true);
      ownerReadable = false;

      inetsoft.sree.security.SecurityException dry = assertThrows(
         inetsoft.sree.security.SecurityException.class,
         () -> service.validateRun("Daily", null, wiz));
      assertThrows(inetsoft.sree.security.SecurityException.class,
                   () -> service.run("Daily", null, wiz));
      assertThrows(inetsoft.sree.security.SecurityException.class,
                   () -> service.stop("Daily", null, wiz));
      verify(client, never()).runNow(anyString());
      verify(client, never()).stopNow(anyString());

      // the service hands the portal's text over as the portal wrote it; the controller advice
      // is what cuts the caller out (see the next test)
      assertTrue(dry.getMessage().startsWith("Unauthorized access to resource \""), dry.getMessage());
      assertTrue(dry.getMessage().contains("\" by "), dry.getMessage());
   }

   /**
    * The refusal of a read the service raises goes through the real controller advice to the
    * client: 403 with the reason the advice words for a task the caller may not touch, and without
    * the caller's principal. A service that cut the principal out itself would no longer match the
    * advice's pattern and the client would get the bare resource text.
    */
   @Test
   void aRefusedReadReachesTheClientAsThePortalReasonWithoutThePrincipal() throws Exception {
      store("Daily", BOB);
      when(client.isReady()).thenReturn(true);
      ownerReadable = false;
      MockMvc mvc = standaloneSetup(new WizScheduleController(
            service, mock(WizScheduleOptionsService.class), mock(WizScheduleFolders.class)))
         .setControllerAdvice(new WizControllerErrorHandler())
         .build();

      for(String path : List.of("/run", "/run/validate", "/stop")) {
         mvc.perform(post("/api/wiz/v1/schedule/tasks/Daily" + path).principal(wiz)
                        .accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error", containsString(
               "You can only read and change your own schedule tasks")))
            .andExpect(jsonPath("$.error", containsString("Daily")))
            .andExpect(jsonPath("$.error", not(containsString("Principal"))))
            .andExpect(jsonPath("$.error", not(containsString(" by "))));
      }

      verify(client, never()).runNow(anyString());
      verify(client, never()).stopNow(anyString());
   }

   /**
    * The stop finds its task through the same copy as the run: a task that does not resolve and no
    * read right on the owner are refused with the same type and text, and what is left of the
    * stop's own checks is as it was: the plain exception of the portal's stop, with its own texts.
    */
   @Test
   void theStopMakesTheRunsFirstTwoRefusalsAndKeepsItsOwnSchedulerRefusals() throws Exception {
      ScheduleTask task = store("Daily", BOB);
      String encoded = Tool.byteEncode(task.getTaskId());
      String missing = Tool.byteEncode(ORG + "/Nope");
      when(client.isReady()).thenReturn(true);

      // 1. the task does not resolve
      assertSameRefusal(MessageException.class, () -> portal.checkRunNow(missing, wiz),
                        () -> portal.stopScheduledTask(missing, wiz));

      // 2. no read right on the owner
      ownerReadable = false;
      assertSameRefusal(inetsoft.sree.security.SecurityException.class,
                        () -> portal.checkRunNow(encoded, wiz),
                        () -> portal.stopScheduledTask(encoded, wiz));
      ownerReadable = true;

      // 3. the stop's own refusals stay the plain exception of the portal's stop
      when(client.isReady()).thenReturn(false);
      Exception notStarted = assertThrows(Exception.class,
         () -> portal.stopScheduledTask(encoded, wiz));
      assertEquals(Exception.class, notStarted.getClass());
      MessageException runNotStarted = assertThrows(MessageException.class,
         () -> portal.checkRunNow(encoded, wiz));
      assertEquals(runNotStarted.getMessage(), notStarted.getMessage(),
                   "a scheduler that is not started reads the same for run and stop");

      when(client.isReady()).thenReturn(true);
      task.setEnabled(false);
      Exception disabled = assertThrows(Exception.class,
         () -> portal.stopScheduledTask(encoded, wiz));
      assertEquals(Exception.class, disabled.getClass());
      assertNotNull(disabled.getMessage());

      verify(client, never()).stopNow(anyString());
   }

   @Test
   void aTaskTheCallerCannotSeeIsNotFoundAndReachesNothing() throws Exception {
      store("Private", ALICE);
      when(client.isReady()).thenReturn(true);
      doReturn(false).when(portal).isPortalVisible(any(), any());

      for(IllegalArgumentException e : List.of(
         assertThrows(IllegalArgumentException.class,
                      () -> service.run("Private", "alice", wiz)),
         assertThrows(IllegalArgumentException.class,
                      () -> service.stop("Private", "alice", wiz)),
         assertThrows(IllegalArgumentException.class,
                      () -> service.validateRun("Private", "alice", wiz)),
         // a task that does not exist answers the same
         assertThrows(IllegalArgumentException.class,
                      () -> service.run("Nope", "alice", wiz))))
      {
         assertTrue(e.getMessage().contains("that you can see"), e.getMessage());
      }

      verify(client, never()).runNow(anyString());
      verify(client, never()).stopNow(anyString());
   }

   @Test
   void aTaskOfAnotherOwnerThePageListsRunsAsThatTask() throws Exception {
      ScheduleTask shared = store("Shared", ALICE);
      when(client.isReady()).thenReturn(true);

      RunResult result = service.run("Shared", "alice", wiz);

      assertEquals("Shared", result.task().name());
      verify(client).runNow(shared.getTaskId());
   }

   @Test
   void withoutTheScheduleTabOrSchedulerAccessNothingIsAskedOfTheScheduler() throws Exception {
      store("Daily", BOB);
      when(client.isReady()).thenReturn(true);
      when(engine.checkPermission(any(), eq(ResourceType.SCHEDULER), anyString(),
                                  any(ResourceAction.class))).thenReturn(false);

      assertThrows(SecurityException.class, () -> service.run("Daily", null, wiz));
      assertThrows(SecurityException.class, () -> service.stop("Daily", null, wiz));
      assertThrows(SecurityException.class, () -> service.validateRun("Daily", null, wiz));
      verifyNoInteractions(client);
   }

   @Test
   void stopAsksTheSchedulerToCancelTheTaskId() throws Exception {
      ScheduleTask task = store("Daily", BOB);
      when(client.isReady()).thenReturn(true);

      RunResult result = service.stop("Daily", null, wiz);

      assertEquals("stop", result.action());
      assertTrue(result.requested());
      verify(client).stopNow(task.getTaskId());
      verify(client, never()).runNow(anyString());
   }

   /**
    * The portal reports a stop it refuses as a plain exception, which a wiz route would answer as
    * a server fault; here it is a client error that carries the portal's text.
    */
   @Test
   void aRefusedStopIsAClientErrorWithThePortalText() throws Exception {
      store("Daily", BOB);
      when(client.isReady()).thenReturn(false);

      IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
         () -> service.stop("Daily", null, wiz));

      assertNotNull(refused.getMessage());
      assertFalse(refused.getMessage().isBlank());
      verify(client, never()).stopNow(anyString());
   }

   @Test
   void aDisabledTaskCannotBeStoppedEither() throws Exception {
      ScheduleTask task = store("Daily", BOB);
      task.setEnabled(false);
      when(client.isReady()).thenReturn(true);

      assertThrows(IllegalArgumentException.class, () -> service.stop("Daily", null, wiz));
      verify(client, never()).stopNow(anyString());
   }

   @Test
   void aSchedulerThatFailsToStartTheTaskIsTheStartFailedMessage() throws Exception {
      store("Daily", BOB);
      when(client.isReady()).thenReturn(true);
      doThrow(new java.rmi.RemoteException("gone")).when(client).runNow(anyString());

      MessageException refused = assertThrows(MessageException.class,
         () -> service.run("Daily", null, wiz));

      assertNotNull(refused.getMessage());
      assertFalse(refused.getMessage().contains("gone"),
                  "the portal's own message, not the exception's text");
   }

   @Test
   void theFeatureIsReported() {
      assertTrue(WizScheduleService.FEATURES.contains("run"));
   }

   private ScheduleTask store(String name, IdentityID owner) {
      ScheduleTask task = new ScheduleTask();
      task.setName(name);
      task.setOwner(owner);
      task.setEnabled(true);
      task.addCondition(TimeCondition.at(8, 30, 0));
      ViewsheetAction action = new ViewsheetAction();
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "Sales/Overview", null, ORG);
      action.setViewsheet(entry.toIdentifier());
      action.setEmails("a@x.com");
      action.setFileFormat("Excel");
      task.addAction(action);
      stored.put(task.getTaskId(), task);
      return task;
   }
}
