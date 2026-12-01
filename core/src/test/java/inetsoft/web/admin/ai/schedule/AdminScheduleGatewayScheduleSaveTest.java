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

import inetsoft.report.internal.Util;
import inetsoft.sree.AnalyticRepository;
import inetsoft.sree.schedule.*;
import inetsoft.sree.security.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.util.MessageException;
import inetsoft.web.admin.schedule.*;
import inetsoft.web.admin.schedule.model.*;
import inetsoft.web.viewsheet.model.VSBookmarkInfoModel;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #82615, the admin plugin's schedule tasks are created, checked and stored by the save of
 * the Schedule tab and the Enterprise Manager ({@link ScheduleTaskService}) in the scope of the
 * Enterprise Manager, so the same input gets the same task and the same refusal there as through
 * the portal, the Enterprise Manager and the non-admin plugin endpoints. The gateway translates
 * its request into that save's editor model and carries over what the model the tab reads would
 * lose (passwords, bookmark owners, the owner's organization), refusing what it can't carry.
 */
@Tag("core")
class AdminScheduleGatewayScheduleSaveTest {
   @BeforeEach
   void setUp() throws Exception {
      repository = mock(AnalyticRepository.class, withSettings().lenient());
      scheduleManager = mock(ScheduleManager.class, withSettings().lenient());
      scheduleTaskService = mock(ScheduleTaskService.class, withSettings().lenient());
      securityEngine = mock(SecurityEngine.class, withSettings().lenient());
      when(repository.checkPermission(any(), eq(ResourceType.SCHEDULER), eq("*"),
                                      eq(ResourceAction.ACCESS))).thenReturn(true);
      gateway = new AdminScheduleGateway(
         repository, scheduleManager, mock(ScheduleService.class, withSettings().lenient()),
         mock(ScheduleConditionService.class, withSettings().lenient()), scheduleTaskService,
         securityEngine);
      user = mock(Principal.class, withSettings().lenient());
      when(user.getName()).thenReturn(OWNER.convertToKey());
   }

   @Test
   void theModelCarriesThePasswordsAndBookmarkOwnersOfTheTask() throws Exception {
      inetsoft.sree.schedule.ScheduleTask task = task();
      ViewsheetAction action = new ViewsheetAction();
      action.setPassword("zipSecret");
      action.setFilePath(PDF, new ServerPathInfo("ftp://host/out.pdf", "ftpUser", "ftpSecret"));
      action.setBookmarks(new String[] { "(Home)" });
      action.setBookmarkTypes(new int[] { 0 });
      action.setBookmarkUsers(new IdentityID[] { OWNER });
      task.addAction(action);
      IndividualAssetBackupAction backup = new IndividualAssetBackupAction();
      backup.setServerPaths(new ServerPathInfo("ftp://host/backup", "bkUser", "bkSecret"));
      task.addAction(backup);
      IdentityID reader = new IdentityID("admin", "host-org");
      // what the tab reads: placeholders for the passwords, the home bookmark of the reader
      readModel(task, List.of(
         GeneralActionModel.builder().label("a").actionType("ViewsheetAction").originalIndex(0)
            .password(Util.PLACEHOLDER_PASSWORD)
            .serverFilePaths(List.of(ServerPathInfoModel.builder().path("ftp://host/out.pdf")
                                        .username("ftpUser").password(Util.PLACEHOLDER_PASSWORD)
                                        .ftp(true).oldFormat(PDF).build()))
            .bookmarks(List.of(VSBookmarkInfoModel.builder().name("(Home)").owner(reader)
                                  .type(0).label("(Home)(admin)").build()))
            .build(),
         BackupActionModel.builder().label("b").actionType("BackupAction").originalIndex(1)
            .assets(List.of()).backupPath("ftp://host/backup")
            .backupServerPath(ServerPathInfoModel.builder().path("ftp://host/backup")
                                 .username("bkUser").password(Util.PLACEHOLDER_PASSWORD)
                                 .ftp(true).build())
            .build()));

      ScheduleTaskEditorModel model = gateway.toEditorModel(task, TASK_ID, user);

      GeneralActionModel vs = (GeneralActionModel) model.actions().get(0);
      BackupActionModel bk = (BackupActionModel) model.actions().get(1);
      assertAll(
         () -> assertEquals("zipSecret", vs.password()),
         () -> assertEquals("ftpSecret", vs.serverFilePaths().get(0).password()),
         () -> assertEquals(OWNER, vs.bookmarks().get(0).owner()),
         () -> assertEquals("bkSecret", bk.backupServerPath().password()),
         () -> assertEquals(TASK_ID, model.oldTaskName()),
         () -> assertEquals(0, vs.originalIndex()),
         () -> assertEquals(1, bk.originalIndex()),
         () -> assertEquals("host-org", model.orgId()),
         () -> assertEquals(Boolean.TRUE, model.itemsIdentified()));
   }

   @Test
   void theItemsOfANewTaskAreNew() throws Exception {
      inetsoft.sree.schedule.ScheduleTask task = task();
      task.addAction(new ViewsheetAction());
      readModel(task, List.of(
         GeneralActionModel.builder().label("a").actionType("ViewsheetAction").originalIndex(0)
            .build()));

      ScheduleTaskEditorModel model = gateway.toEditorModel(task, null, user);

      assertEquals("", model.oldTaskName());
      assertEquals(-1, model.actions().get(0).originalIndex());
   }

   @Test
   void anActionTheEditorCantSaveIsRefusedNotDropped() throws Exception {
      inetsoft.sree.schedule.ScheduleTask task = task();
      task.addAction(new ViewsheetAction());
      readModel(task, List.of());

      MessageException e = assertThrows(MessageException.class,
                                        () -> gateway.toEditorModel(task, TASK_ID, user));
      assertTrue(e.getMessage().startsWith("actions[0]:"), e.getMessage());
   }

   @Test
   void aLocaleTheServerDoesNotOfferIsRefusedNotDropped() throws Exception {
      inetsoft.sree.schedule.ScheduleTask task = task();
      task.setLocale("xx_YY");
      readModel(task, List.of());

      MessageException e = assertThrows(MessageException.class,
                                        () -> gateway.toEditorModel(task, TASK_ID, user));
      assertTrue(e.getMessage().startsWith("locale:"), e.getMessage());
   }

   @Test
   void addScheduleTaskCreatesTheTaskThroughTheSaveInTheEnterpriseManagersScope()
      throws Exception
   {
      readAnyModel();
      AssetEntry folder = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                         AssetEntry.Type.SCHEDULE_TASK_FOLDER, "Finance", null);
      ScheduleTaskMetaData meta = new ScheduleTaskMetaData("nightly", OWNER.convertToKey());

      gateway.addScheduleTask(meta, true, false, -1, -1, null, null, null,
                              Collections.emptyList(), Collections.emptyList(), null,
                              "http://stylebi/", folder, user);

      ArgumentCaptor<ScheduleTaskEditorModel> model =
         ArgumentCaptor.forClass(ScheduleTaskEditorModel.class);
      verify(scheduleTaskService).createTask(model.capture(), eq(folder), eq("http://stylebi/"),
                                             eq(user), eq(true),
                                             eq(ScheduleTaskScope.PERMITTED), eq(true));
      assertEquals("nightly", model.getValue().taskName());
      verify(scheduleManager, never()).setScheduleTask(anyString(), any(), any());
      verify(scheduleManager, never()).setScheduleTask(anyString(), any(), any(), any());
   }

   @Test
   void theCreatePreflightChecksTheTaskTheSaveWouldCreate() throws Exception {
      readAnyModel();
      inetsoft.sree.schedule.ScheduleTask wouldStore = task();
      when(scheduleTaskService.createTask(any(), isNull(), any(), eq(user), eq(true),
                                          eq(ScheduleTaskScope.PERMITTED), eq(false)))
         .thenReturn(wouldStore);
      ScheduleTaskMetaData meta = new ScheduleTaskMetaData("nightly", OWNER.convertToKey());

      gateway.checkAddScheduleTaskSavable(meta, true, false, -1, -1, null, null, null,
                                          Collections.emptyList(), Collections.emptyList(), null,
                                          user);

      verify(scheduleManager).checkScheduleTaskSave(wouldStore.getTaskId(), wouldStore, user);
   }

   @Test
   void anUpdateIsTheTaskTheSaveWouldStore() throws Exception {
      stored();
      readAnyModel();
      inetsoft.sree.schedule.ScheduleTask wouldStore = task();
      when(scheduleTaskService.validateTask(any(), any(), eq(user), eq(true),
                                            eq(ScheduleTaskScope.PERMITTED)))
         .thenReturn(wouldStore);
      ScheduleTaskPatch patch = new ScheduleTaskPatch();
      patch.setDescription("changed");

      try(MockedStatic<OrganizationManager> ignored = siteAdmin()) {
         assertSame(wouldStore, gateway.buildUpdatedTask(TASK_ID, patch, "http://stylebi/", user));
      }

      ArgumentCaptor<ScheduleTaskEditorModel> model =
         ArgumentCaptor.forClass(ScheduleTaskEditorModel.class);
      verify(scheduleTaskService).validateTask(model.capture(), eq("http://stylebi/"), eq(user),
                                               eq(true), eq(ScheduleTaskScope.PERMITTED));
      assertEquals(TASK_ID, model.getValue().oldTaskName());
   }

   /** The refusal of the save is the refusal of the update, the same one the portal gets. */
   @Test
   void anUpdateIsRefusedWithTheRefusalOfTheSave() throws Exception {
      stored();
      readAnyModel();
      MessageException outOfRange = new MessageException("the interval is out of range");
      when(scheduleTaskService.validateTask(any(), any(), any(), anyBoolean(), any()))
         .thenThrow(outOfRange);
      ScheduleTaskPatch patch = new ScheduleTaskPatch();
      patch.setDescription("changed");

      try(MockedStatic<OrganizationManager> ignored = siteAdmin()) {
         assertSame(outOfRange, assertThrows(MessageException.class,
            () -> gateway.buildUpdatedTask(TASK_ID, patch, null, user)));
      }
   }

   private void stored() throws Exception {
      inetsoft.sree.schedule.ScheduleTask stored = task();
      when(repository.getScheduleTask(TASK_ID)).thenReturn(stored);
      when(securityEngine.checkPermission(user, ResourceType.SCHEDULE_TASK, TASK_ID,
                                          ResourceAction.WRITE)).thenReturn(true);
   }

   private static inetsoft.sree.schedule.ScheduleTask task() {
      inetsoft.sree.schedule.ScheduleTask task = new inetsoft.sree.schedule.ScheduleTask("nightly");
      task.setOwner(OWNER);
      task.setEnabled(true);
      task.addCondition(TimeCondition.at(4, 0, 0));
      return task;
   }

   private void readModel(inetsoft.sree.schedule.ScheduleTask task,
                          List<ScheduleActionModel> actions)
      throws Exception
   {
      when(scheduleTaskService.getEditorModel(task, user)).thenReturn(
         ScheduleTaskEditorModel.builder()
            .taskName(task.getName())
            .oldTaskName(task.getTaskId())
            .actions(actions)
            .options(options())
            .itemsIdentified(true)
            .build());
   }

   private void readAnyModel() throws Exception {
      when(scheduleTaskService.getEditorModel(any(), any())).thenAnswer(inv -> {
         inetsoft.sree.schedule.ScheduleTask task = inv.getArgument(0);
         return ScheduleTaskEditorModel.builder()
            .taskName(task.getName())
            .oldTaskName(task.getTaskId())
            .options(options())
            .build();
      });
   }

   private static TaskOptionsPaneModel options() {
      return TaskOptionsPaneModel.builder()
         .enabled(true)
         .deleteIfNotScheduledToRun(false)
         .securityEnabled(false)
         .build();
   }

   private MockedStatic<OrganizationManager> siteAdmin() {
      OrganizationManager manager = mock(OrganizationManager.class, withSettings().lenient());
      when(manager.isSiteAdmin(user)).thenReturn(true);
      when(manager.getCurrentOrgID(user)).thenReturn("host-org");
      MockedStatic<OrganizationManager> statics =
         mockStatic(OrganizationManager.class, withSettings().lenient());
      statics.when(OrganizationManager::getInstance).thenReturn(manager);
      return statics;
   }

   private static final IdentityID OWNER = new IdentityID("caller", "host-org");
   private static final String TASK_ID = OWNER.convertToKey() + ":nightly";
   private static final int PDF = 2;

   private AnalyticRepository repository;
   private ScheduleManager scheduleManager;
   private ScheduleTaskService scheduleTaskService;
   private SecurityEngine securityEngine;
   private AdminScheduleGateway gateway;
   private Principal user;
}
