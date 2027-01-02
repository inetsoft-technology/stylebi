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
package inetsoft.web.admin.schedule;

import inetsoft.sree.AnalyticRepository;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.schedule.*;
import inetsoft.sree.security.*;
import inetsoft.sree.security.SecurityException;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.util.Identity;
import inetsoft.util.MessageException;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.admin.schedule.model.*;
import inetsoft.web.security.auth.ResourceExistsException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Redmine #82615: the Schedule tab's save serves the AI plugin's non-admin schedule endpoints.
 * Pins the {@link ScheduleTaskScope#OWN} scope (another owner's task, a task shared with the
 * caller's group, an owner change and an internal task are refused, where the
 * {@link ScheduleTaskScope#PERMITTED} scope of the portal and the Enterprise Manager allows what
 * the permissions allow), the validate-only path (the task a save would store, the refusal a save
 * would make, nothing written) and the creation of a task from an editor model.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@Tag("core")
class ScheduleTaskServiceScopeTest {
   @Mock
   private AnalyticRepository analyticRepository;
   @Mock
   private ScheduleManager scheduleManager;
   @Mock
   private ScheduleService scheduleService;
   @Mock
   private ScheduleConditionService scheduleConditionService;
   @Mock
   private SecurityProvider securityProvider;
   @Mock
   private OrganizationManager organizationManager;
   @Mock
   private XPrincipal principal;

   private MockedStatic<OrganizationManager> orgManagerStatic;
   private MockedStatic<SUtil> sutilStatic;
   private MockedStatic<Audit> auditStatic;
   private Audit audit;
   private ScheduleTaskService service;
   private final Map<String, ScheduleTask> stored = new HashMap<>();

   private static final String ORG = "orga";
   private static final IdentityID CALLER = new IdentityID("alice", ORG);
   private static final IdentityID OTHER = new IdentityID("carol", ORG);
   private static final String TASK_ID = CALLER.convertToKey() + ":Task1";
   private static final String OTHER_TASK_ID = OTHER.convertToKey() + ":Task1";

   @BeforeEach
   void setUp() throws Exception {
      OrganizationContextHolder.clear();
      orgManagerStatic = mockStatic(OrganizationManager.class);
      orgManagerStatic.when(OrganizationManager::getInstance).thenReturn(organizationManager);
      when(organizationManager.getCurrentOrgID(any())).thenReturn(ORG);

      audit = mock(Audit.class);
      auditStatic = mockStatic(Audit.class);
      auditStatic.when(Audit::getInstance).thenReturn(audit);

      sutilStatic = mockStatic(SUtil.class);
      sutilStatic.when(SUtil::isMultiTenant).thenReturn(true);
      sutilStatic.when(() -> SUtil.getUserName(any())).thenAnswer(inv -> CALLER.getName());
      // building a real ActionRecord needs the security engine, this keeps what was asked for
      sutilStatic.when(() -> SUtil.getActionRecord(
         any(String.class), any(String.class), any(String.class), any(String.class), any(),
         any(), any(), anyBoolean())).thenAnswer(inv -> {
            ActionRecord record = new ActionRecord();
            record.setActionName(inv.getArgument(1));
            record.setObjectName(inv.getArgument(2));
            record.setObjectType(inv.getArgument(3));
            record.setActionError(inv.getArgument(5));
            return record;
         });
      sutilStatic.when(SUtil::loadLocaleProperties).thenReturn(new Properties());
      sutilStatic.when(() -> SUtil.getOwnerForNewTask(any())).thenAnswer(inv -> inv.getArgument(0));
      sutilStatic.when(() -> SUtil.getIdentity(any(), anyInt())).thenAnswer(inv -> {
         IdentityID id = inv.getArgument(0);
         return id == null ? null : securityProvider.getUser(id);
      });

      when(principal.getName()).thenReturn(CALLER.convertToKey());
      when(principal.getOrgId()).thenReturn(ORG);
      when(securityProvider.getUser(any())).thenAnswer(inv -> new User(inv.getArgument(0)));

      when(scheduleManager.getScheduleTask(anyString())).thenAnswer(
         inv -> stored.get((String) inv.getArgument(0)));
      when(scheduleManager.isDeleteOnlyByOwner(any(), any())).thenReturn(true);
      when(scheduleService.updateTaskName(any(), any(), any(), any())).thenAnswer(
         inv -> inv.getArgument(0));
      when(scheduleService.resolveTaskId(any(), any(), any())).thenAnswer(inv -> {
         IdentityID owner = inv.getArgument(1);
         String name = inv.getArgument(0);

         // as ScheduleService.getTaskName: a name that carries an owner key is kept
         if(owner == null && name.contains(IdentityID.KEY_DELIMITER)) {
            return name;
         }

         String key = owner != null ? owner.convertToKey() : CALLER.convertToKey();
         return name.startsWith(key + ":") ? name : key + ":" + name;
      });

      service = new ScheduleTaskService(analyticRepository, scheduleManager, scheduleService,
                                        scheduleConditionService, securityProvider, null, null);
   }

   @AfterEach
   void tearDown() {
      sutilStatic.close();
      auditStatic.close();
      orgManagerStatic.close();
      OrganizationContextHolder.clear();
   }

   @Test
   void ownScopeRefusesAnotherOwnersTaskThatTheirAdministratorMayChange() throws Exception {
      store(OTHER_TASK_ID, OTHER);
      // an org admin may change every task of the org from the Schedule tab
      when(organizationManager.isOrgAdmin(principal)).thenReturn(true);
      ScheduleTaskEditorModel model = model(OTHER_TASK_ID, options(null));

      assertNotNull(service.validateTask(model, "", principal, false,
                                         ScheduleTaskScope.PERMITTED));
      assertThrows(SecurityException.class, () -> service.validateTask(
         model, "", principal, false, ScheduleTaskScope.OWN));
      assertThrows(SecurityException.class, () -> service.saveTask(
         model, "", principal, false, ScheduleTaskScope.OWN));
      assertNothingWritten();
   }

   @Test
   void ownScopeRefusesATaskSharedWithTheCallersGroup() throws Exception {
      store(OTHER_TASK_ID, OTHER);
      // what a task shared in the owner's group is to the Schedule tab
      when(scheduleManager.isDeleteOnlyByOwner(any(), any())).thenReturn(false);
      ScheduleTaskEditorModel model = model(OTHER_TASK_ID, options(null));

      assertNotNull(service.validateTask(model, "", principal, false,
                                         ScheduleTaskScope.PERMITTED));
      assertThrows(SecurityException.class, () -> service.saveTask(
         model, "", principal, false, ScheduleTaskScope.OWN));
      assertNothingWritten();
   }

   @Test
   void ownScopeRefusesHandingTheOwnTaskToAnotherOwner() throws Exception {
      store(TASK_ID, CALLER);
      ScheduleTaskEditorModel model = model(TASK_ID, options(OTHER.getName()));

      assertThrows(SecurityException.class, () -> service.saveTask(
         model, "", principal, false, ScheduleTaskScope.OWN));
      assertNothingWritten();
   }

   @Test
   void ownScopeRefusesAnotherOrganization() throws Exception {
      store(TASK_ID, CALLER);
      ScheduleTaskEditorModel model = ScheduleTaskEditorModel.builder()
         .from(model(TASK_ID, options(null))).orgId("orgb").build();
      when(organizationManager.isSiteAdmin(principal)).thenReturn(true);

      assertThrows(SecurityException.class, () -> service.validateTask(
         model, "", principal, false, ScheduleTaskScope.OWN));
      assertNothingWritten();
   }

   @Test
   void ownScopeRefusesAnInternalTask() throws Exception {
      ScheduleTaskEditorModel model = model(InternalScheduledTaskService.ASSET_FILE_BACKUP, options(null));

      assertThrows(SecurityException.class, () -> service.saveTask(
         model, "", principal, false, ScheduleTaskScope.OWN));
      assertNothingWritten();
   }

   @Test
   void ownScopeSavesTheCallersOwnTask() throws Exception {
      store(TASK_ID, CALLER);
      ScheduleTaskEditorModel model = model(TASK_ID, options(CALLER.getName()));

      saveIgnoringTheDialogModel(model, ScheduleTaskScope.OWN);

      verify(scheduleService).saveTask(eq(TASK_ID), any(ScheduleTask.class), eq(principal));
   }

   @Test
   void validateReturnsTheTaskTheSaveStoresAndWritesNothing() throws Exception {
      store(TASK_ID, CALLER);
      ScheduleTaskEditorModel model = model(TASK_ID, TaskOptionsPaneModel.builder()
         .from(options(null)).enabled(false).description("new description").build());

      ScheduleTask validated = service.validateTask(model, "", principal, false,
                                                    ScheduleTaskScope.OWN);

      assertNothingWritten();
      assertFalse(validated.isEnabled());
      assertEquals("new description", validated.getDescription());
      assertTrue(stored.get(TASK_ID).isEnabled(), "the stored task is not changed");

      saveIgnoringTheDialogModel(model, ScheduleTaskScope.OWN);
      ArgumentCaptor<ScheduleTask> saved = ArgumentCaptor.forClass(ScheduleTask.class);
      verify(scheduleService).saveTask(eq(TASK_ID), saved.capture(), eq(principal));
      assertEquals(validated.isEnabled(), saved.getValue().isEnabled());
      assertEquals(validated.getDescription(), saved.getValue().getDescription());
      assertEquals(validated.getOwner(), saved.getValue().getOwner());
      assertEquals(validated.getConditionCount(), saved.getValue().getConditionCount());
      assertEquals(validated.getActionCount(), saved.getValue().getActionCount());
   }

   /** The same input gets the same refusal from every entry point of the save. */
   @Test
   void validateRefusesWhatTheSaveRefusesWithTheSameError() throws Exception {
      store(TASK_ID, CALLER);
      ScheduleConditionModel condition = mock(ScheduleConditionModel.class);
      MessageException outOfRange = new MessageException("the interval is out of range");
      doThrow(outOfRange).when(scheduleConditionService).validateModel(condition);
      ScheduleTaskEditorModel model = ScheduleTaskEditorModel.builder()
         .from(model(TASK_ID, options(null))).addConditions(condition).build();

      Exception validate = assertThrows(Exception.class, () -> service.validateTask(
         model, "", principal, false, ScheduleTaskScope.OWN));
      Exception portal = assertThrows(Exception.class,
                                      () -> service.saveTask(model, "", principal));
      Exception em = assertThrows(Exception.class,
                                  () -> service.saveTask(model, "", principal, true));
      Exception own = assertThrows(Exception.class, () -> service.saveTask(
         model, "", principal, false, ScheduleTaskScope.OWN));

      assertSame(outOfRange, validate);
      assertSame(outOfRange, portal);
      assertSame(outOfRange, em);
      assertSame(outOfRange, own);
      assertNothingWritten();
   }

   @Test
   void validateRefusesARenameToTheNameOfAnotherTask() throws Exception {
      store(TASK_ID, CALLER);
      store(CALLER.convertToKey() + ":Taken", CALLER);
      ScheduleTaskEditorModel model = ScheduleTaskEditorModel.builder()
         .from(model(TASK_ID, options(null))).taskName("Taken").build();

      assertThrows(ResourceExistsException.class, () -> service.validateTask(
         model, "", principal, false, ScheduleTaskScope.OWN));
      assertNothingWritten();
   }

   @Test
   void createWithoutStoringBuildsTheTaskOfTheCallerAndWritesNothing() throws Exception {
      ScheduleTaskEditorModel model = model("ignored", TaskOptionsPaneModel.builder()
         .from(options(null)).description("d").build());

      ScheduleTask task = service.createTask(model, null, "", principal, ScheduleTaskScope.OWN,
                                             false);

      assertEquals(CALLER, task.getOwner());
      assertEquals(TASK_ID, task.getTaskId());
      assertEquals("d", task.getDescription());
      verify(scheduleManager, never()).setScheduleTask(anyString(), any(), any(), any());
      assertNothingWritten();
   }

   @Test
   void createRefusesTheNameOfAnExistingTask() throws Exception {
      store(TASK_ID, CALLER);

      assertThrows(ResourceExistsException.class, () -> service.createTask(
         model("ignored", options(null)), null, "", principal, ScheduleTaskScope.OWN, true));
      verify(scheduleManager, never()).setScheduleTask(anyString(), any(), any(), any());
   }

   @Test
   void createStoresTheNewTaskThenSavesTheModelOverIt() throws Exception {
      doAnswer(inv -> {
         stored.put(inv.getArgument(0), inv.getArgument(1));
         return null;
      }).when(scheduleManager).setScheduleTask(anyString(), any(), any(), any());
      ScheduleTaskEditorModel model = model("ignored", options(null));

      try {
         service.createTask(model, null, "", principal, ScheduleTaskScope.OWN, true);
      }
      catch(Exception ignore) {
         // the dialog model the save returns is not wired
      }

      verify(scheduleManager).setScheduleTask(eq(TASK_ID), any(), isNull(), eq(principal));
      verify(scheduleService).saveTask(eq(TASK_ID), any(ScheduleTask.class), eq(principal),
                                       eq(false));
   }

   /**
    * Bug #83581, a create is audited as one create. The save that stores the content is a step
    * of it, so it writes no edit row: EM's New Task writes only the create row, and an edit row
    * appears when the task is edited afterwards.
    */
   @Test
   void createWritesOneCreateRowAndNoEditRow() throws Exception {
      doAnswer(inv -> {
         stored.put(inv.getArgument(0), inv.getArgument(1));
         return null;
      }).when(scheduleManager).setScheduleTask(anyString(), any(), any(), any());

      // the dialog model the save returns is not wired
      ScheduleTaskService spied = spy(service);
      doReturn(null).when(spied).getDialogModel(anyString(), any(), anyBoolean());

      spied.createTask(model("ignored", options(null)), null, "", principal,
                       ScheduleTaskScope.OWN, true);

      verify(scheduleService, never()).saveTask(any(), any(), any());
      verify(scheduleService).saveTask(eq(TASK_ID), any(ScheduleTask.class), eq(principal),
                                       eq(false));
      List<ActionRecord> rows = auditedRows();
      assertEquals(1, rows.size());
      assertEquals(ActionRecord.ACTION_NAME_CREATE, rows.get(0).getActionName());
      assertEquals(ActionRecord.OBJECT_TYPE_TASK, rows.get(0).getObjectType());
      assertEquals(TASK_ID, rows.get(0).getObjectName());
      assertEquals(ActionRecord.ACTION_STATUS_SUCCESS, rows.get(0).getActionStatus());
   }

   @Test
   void createWritesAFailureRowWithTheMessageWhenTheSaveFails() throws Exception {
      doAnswer(inv -> {
         stored.put(inv.getArgument(0), inv.getArgument(1));
         return null;
      }).when(scheduleManager).setScheduleTask(anyString(), any(), any(), any());
      when(scheduleService.updateTaskName(any(), any(), any(), any()))
         .thenThrow(new Exception("the rename failed"));

      assertThrows(Exception.class, () -> service.createTask(
         model("ignored", options(null)), null, "", principal, ScheduleTaskScope.OWN, true));

      List<ActionRecord> rows = auditedRows();
      assertEquals(1, rows.size());
      assertEquals(ActionRecord.ACTION_NAME_CREATE, rows.get(0).getActionName());
      assertEquals(ActionRecord.ACTION_STATUS_FAILURE, rows.get(0).getActionStatus());
      assertEquals("the rename failed", rows.get(0).getActionError());
   }

   @Test
   void aCreateRefusedBeforeAnyWriteWritesNoRow() throws Exception {
      store(TASK_ID, CALLER);

      assertThrows(ResourceExistsException.class, () -> service.createTask(
         model("ignored", options(null)), null, "", principal, ScheduleTaskScope.OWN, true));

      assertTrue(auditedRows().isEmpty());
   }

   @Test
   void createWithoutStoringWritesNoRow() throws Exception {
      service.createTask(model("ignored", options(null)), null, "", principal,
                         ScheduleTaskScope.OWN, false);

      assertTrue(auditedRows().isEmpty());
   }

   /** The save of an existing task still writes the edit row. */
   @Test
   void editStillWritesTheEditRowThroughTheSave() throws Exception {
      store(TASK_ID, CALLER);

      saveIgnoringTheDialogModel(model(TASK_ID, options(CALLER.getName())),
                                 ScheduleTaskScope.OWN);

      verify(scheduleService).saveTask(eq(TASK_ID), any(ScheduleTask.class), eq(principal));
      verify(scheduleService, never()).saveTask(any(), any(), any(), eq(false));
   }

   private List<ActionRecord> auditedRows() {
      ArgumentCaptor<ActionRecord> rows = ArgumentCaptor.forClass(ActionRecord.class);
      verify(audit, atLeast(0)).auditAction(rows.capture(), any());
      return rows.getAllValues();
   }

   @Test
   void createRemovesTheNewTaskWhenTheSaveFails() throws Exception {
      doAnswer(inv -> {
         stored.put(inv.getArgument(0), inv.getArgument(1));
         return null;
      }).when(scheduleManager).setScheduleTask(anyString(), any(), any(), any());
      Exception failure = new Exception("the rename failed");
      when(scheduleService.updateTaskName(any(), any(), any(), any())).thenThrow(failure);

      Exception e = assertThrows(Exception.class, () -> service.createTask(
         model("ignored", options(null)), null, "", principal, ScheduleTaskScope.OWN, true));

      assertSame(failure, e);
      verify(scheduleManager).removeScheduleTask(TASK_ID, principal, false);
   }

   /** Bug #82615, a condition the save refuses is refused before the new task is stored. */
   @Test
   void createRefusesARefusedConditionBeforeStoringAnything() throws Exception {
      ScheduleConditionModel condition = mock(ScheduleConditionModel.class);
      MessageException unsupported = new MessageException("The time condition type 2 is not supported.");
      doThrow(unsupported).when(scheduleConditionService).validateModel(condition);
      ScheduleTaskEditorModel model = ScheduleTaskEditorModel.builder()
         .from(model("ignored", options(null))).addConditions(condition).build();

      Exception e = assertThrows(Exception.class, () -> service.createTask(
         model, null, "", principal, ScheduleTaskScope.OWN, true));

      assertSame(unsupported, e);
      verify(scheduleManager, never()).setScheduleTask(anyString(), any(), any(), any());
      assertNothingWritten();
   }

   // A task the Enterprise Manager's scope creates for another owner is that owner's task from
   // the start, so the caller's own task of the same name doesn't stand in its way.
   @Test
   void createForAnotherOwnerCreatesTheOwnersTask() throws Exception {
      store(TASK_ID, CALLER);
      allowAssigning(OTHER);
      doAnswer(inv -> {
         stored.put(inv.getArgument(0), inv.getArgument(1));
         return null;
      }).when(scheduleManager).setScheduleTask(anyString(), any(), any(), any());
      ScheduleTaskEditorModel model = model("ignored", options(OTHER.getName()));

      ScheduleTask built = service.createTask(model, null, "", principal, true,
                                              ScheduleTaskScope.PERMITTED, false);

      assertEquals(OTHER, built.getOwner());
      assertEquals(OTHER_TASK_ID, built.getTaskId());
      verify(scheduleManager, never()).setScheduleTask(anyString(), any(), any(), any());

      try {
         service.createTask(model, null, "", principal, true, ScheduleTaskScope.PERMITTED, true);
      }
      catch(Exception ignore) {
         // the dialog model the save returns is not wired
      }

      verify(scheduleManager).setScheduleTask(eq(OTHER_TASK_ID), any(), isNull(), eq(principal));
      verify(scheduleService).saveTask(eq(OTHER_TASK_ID), any(ScheduleTask.class), eq(principal),
                                       eq(false));
   }

   @Test
   void createForAnotherOwnerIsRefusedWithoutTheRightToAssignThem() throws Exception {
      ScheduleTaskEditorModel model = model("ignored", options(OTHER.getName()));

      assertThrows(SecurityException.class, () -> service.createTask(
         model, null, "", principal, true, ScheduleTaskScope.PERMITTED, true));
      verify(scheduleManager, never()).setScheduleTask(anyString(), any(), any(), any());
      assertNothingWritten();
   }

   @Test
   void ownScopeRefusesCreatingATaskForAnotherOwner() throws Exception {
      allowAssigning(OTHER);
      ScheduleTaskEditorModel model = model("ignored", options(OTHER.getName()));

      assertThrows(SecurityException.class, () -> service.createTask(
         model, null, "", principal, ScheduleTaskScope.OWN, true));
      verify(scheduleManager, never()).setScheduleTask(anyString(), any(), any(), any());
      assertNothingWritten();
   }

   // A site admin's task for an owner of another organization: the owner is looked up in the
   // organization of the model, and the caller's organization is current again afterwards.
   @Test
   void createLooksTheOwnerUpInTheOrganizationOfTheModel() throws Exception {
      allowAssigning(new IdentityID(OTHER.getName(), "orgb"));
      when(organizationManager.getCurrentOrgID(any())).thenAnswer(inv -> {
         String current = OrganizationContextHolder.getCurrentOrgId();
         return current == null ? ORG : current;
      });
      ScheduleTaskEditorModel model = ScheduleTaskEditorModel.builder()
         .from(model("ignored", options(OTHER.getName()))).orgId("orgb").build();

      ScheduleTask built = service.createTask(model, null, "", principal, true,
                                              ScheduleTaskScope.PERMITTED, false);

      assertEquals(new IdentityID(OTHER.getName(), "orgb"), built.getOwner());
      assertNull(OrganizationContextHolder.getCurrentOrgId());
   }

   // A name carrying another owner's key resolves to that owner's task id; renaming the own task
   // to it would move the task into the other owner's namespace.
   @Test
   void ownScopeRefusesARenameIntoAnotherOwnersNamespace() throws Exception {
      store(TASK_ID, CALLER);
      ScheduleTaskEditorModel model = named(model(TASK_ID, options(null)),
                                            OTHER.convertToKey() + ":Task9");

      assertThrows(SecurityException.class, () -> service.validateTask(
         model, "", principal, false, ScheduleTaskScope.OWN));
      assertThrows(SecurityException.class, () -> service.saveTask(
         model, "", principal, false, ScheduleTaskScope.OWN));
      assertNothingWritten();
   }

   @Test
   void ownScopeRenamesTheOwnTaskWithinTheCallersNamespace() throws Exception {
      store(TASK_ID, CALLER);

      ScheduleTask plain = service.validateTask(named(model(TASK_ID, options(null)), "Task2"),
                                                "", principal, false, ScheduleTaskScope.OWN);
      ScheduleTask keyed = service.validateTask(
         named(model(TASK_ID, options(null)), CALLER.convertToKey() + ":Task2"), "", principal,
         false, ScheduleTaskScope.OWN);

      assertEquals(CALLER, plain.getOwner());
      assertEquals(CALLER, keyed.getOwner());
   }

   @Test
   void permittedScopeKeepsItsRenameChecks() throws Exception {
      store(TASK_ID, CALLER);
      ScheduleTaskEditorModel model = named(model(TASK_ID, options(null)),
                                            OTHER.convertToKey() + ":Task9");

      // the portal and the Enterprise Manager are not changed by the OWN scope's name check
      assertNotNull(service.validateTask(model, "", principal, false,
                                         ScheduleTaskScope.PERMITTED));
   }

   // The new task is stored under the caller's id, then the model is saved over it with its
   // name; a name carrying another owner's key would rename it into that owner's namespace.
   @Test
   void ownScopeRefusesCreatingATaskNamedWithAnotherOwnersKey() throws Exception {
      ScheduleTaskEditorModel model = named(model("ignored", options(null)),
                                            OTHER.convertToKey() + ":Task9");

      assertThrows(SecurityException.class, () -> service.createTask(
         model, null, "", principal, ScheduleTaskScope.OWN, true));
      verify(scheduleManager, never()).setScheduleTask(anyString(), any(), any(), any());
      assertNothingWritten();
   }

   // Bug #83021, a dry run applies the manager's save checks (an action sheet the caller may not
   // read), so it refuses what the confirmed save refuses
   @Test
   void validateAndDryRunCreateApplyTheManagersSaveChecks() throws Exception {
      store(TASK_ID, CALLER);
      doThrow(new SecurityException("Unauthorized access to viewsheet \"x\""))
         .when(scheduleManager).checkReplaceScheduleTask(any(), any(), any(), any());

      SecurityException edit = assertThrows(SecurityException.class, () -> service.validateTask(
         model(TASK_ID, options(null)), "", principal, false, ScheduleTaskScope.OWN));
      assertTrue(edit.getMessage().contains("Unauthorized access to viewsheet"));
      assertThrows(SecurityException.class, () -> service.createTask(
         named(model("ignored", options(null)), "Fresh"), null, "", principal,
         ScheduleTaskScope.OWN, false));
      verify(scheduleManager, never()).setScheduleTask(anyString(), any(), any(), any());
      assertNothingWritten();
   }

   private static ScheduleTaskEditorModel named(ScheduleTaskEditorModel model, String taskName) {
      return ScheduleTaskEditorModel.builder().from(model).taskName(taskName).build();
   }

   private void allowAssigning(IdentityID owner) {
      when(organizationManager.isSiteAdmin(principal)).thenReturn(true);
      when(securityProvider.checkPermission(principal, ResourceType.SECURITY_USER,
                                            owner.convertToKey(), ResourceAction.ADMIN))
         .thenReturn(true);
   }

   /** Bug #85245, opening New Task on the Schedule tab stores nothing. */
   @Test
   void aNewPortalTaskIsNotStored() throws Exception {
      when(scheduleConditionService.getConditionModel(any(), eq(principal)))
         .thenReturn(mock(ScheduleConditionModel.class));
      when(scheduleService.getViewsheets(principal)).thenReturn(new AssetEntry[0]);
      sutilStatic.when(() -> SUtil.getEmails(any(IdentityID.class))).thenReturn(new String[0]);

      try(MockedStatic<SreeEnv> sreeEnv = mockStatic(SreeEnv.class)) {
         sreeEnv.when(() -> SreeEnv.getProperty(anyString())).thenReturn("");

         // the action pane asks the security engine which actions the user may add
         ScheduleTaskService drafting = new ScheduleTaskService(
            analyticRepository, scheduleManager, scheduleService, scheduleConditionService,
            securityProvider, null, mock(SecurityEngine.class));
         ScheduleTaskDialogModel draft =
            drafting.getNewTaskDialogModel(new PortalNewTaskRequest(), principal);

         assertEquals(TASK_ID, draft.name());
         assertEquals("Task1", draft.label());
         assertTrue(draft.taskOptionsPaneModel().enabled());
         assertEquals(1, draft.taskConditionPaneModel().conditions().size());
         assertTrue(draft.taskActionPaneModel().actions().isEmpty());
      }

      verify(scheduleManager, never()).setScheduleTask(anyString(), any(), any(), any());
      assertTrue(auditedRows().isEmpty());
      assertNothingWritten();
   }

   @Test
   void theFirstSaveOfAPortalTaskStoresItWithTheRequestedCondition() throws Exception {
      ScheduleConditionModel requested = mock(ScheduleConditionModel.class);
      TimeCondition condition = TimeCondition.at(6, 15, 0);
      when(scheduleConditionService.getConditionFromModel(requested)).thenReturn(condition);
      List<ScheduleCondition> storedFirst = new ArrayList<>();
      doAnswer(inv -> {
         ScheduleTask task = inv.getArgument(1);
         storedFirst.add(task.getCondition(0));
         stored.put(inv.getArgument(0), task);
         return null;
      }).when(scheduleManager).setScheduleTask(anyString(), any(), any(), any());
      ScheduleTaskService spied = spy(service);
      doReturn(null).when(spied).getDialogModel(anyString(), any());
      doReturn(null).when(spied).getDialogModel(anyString(), any(), anyBoolean());

      spied.createPortalTask(model("ignored", options(null)), null, requested, "", principal);

      assertEquals(List.of(condition), storedFirst);
      verify(scheduleService).saveTask(eq(TASK_ID), any(ScheduleTask.class), eq(principal),
                                       eq(false));
      verify(spied).getDialogModel(TASK_ID, principal);
      assertEquals(ActionRecord.ACTION_NAME_CREATE, auditedRows().get(0).getActionName());
      assertEquals(1, auditedRows().size());
   }

   @Test
   void aRefusedFirstSaveOfAPortalTaskLeavesNothing() throws Exception {
      doAnswer(inv -> {
         stored.put(inv.getArgument(0), inv.getArgument(1));
         return null;
      }).when(scheduleManager).setScheduleTask(anyString(), any(), any(), any());
      when(scheduleService.updateTaskName(any(), any(), any(), any()))
         .thenThrow(new Exception("the save failed"));

      assertThrows(Exception.class, () -> service.createPortalTask(
         model("ignored", options(null)), null, null, "", principal));

      verify(scheduleManager).removeScheduleTask(TASK_ID, principal, false);
   }

   private void store(String taskId, IdentityID owner) {
      ScheduleTask task = new ScheduleTask(taskId.substring(taskId.indexOf(':') + 1));
      task.setOwner(owner);
      task.setEnabled(true);
      task.addCondition(TimeCondition.at(8, 30, 0));
      stored.put(taskId, task);
   }

   private void saveIgnoringTheDialogModel(ScheduleTaskEditorModel model,
                                           ScheduleTaskScope scope)
   {
      try {
         service.saveTask(model, "", principal, false, scope);
      }
      catch(SecurityException e) {
         fail("unexpected security rejection: " + e.getMessage());
      }
      catch(Exception ignore) {
         // the dialog model the save returns is not wired
      }
   }

   private void assertNothingWritten() {
      try {
         verify(scheduleService, never()).saveTask(any(), any(), any());
         verify(scheduleService, never()).updateTaskName(any(), any(), any(), any());
      }
      catch(Exception e) {
         throw new IllegalStateException(e);
      }
   }

   private static TaskOptionsPaneModel options(String owner) {
      return TaskOptionsPaneModel.builder()
         .enabled(true)
         .deleteIfNotScheduledToRun(false)
         .securityEnabled(true)
         .owner(owner)
         .idType(Identity.USER)
         .build();
   }

   private static ScheduleTaskEditorModel model(String taskId, TaskOptionsPaneModel options) {
      return ScheduleTaskEditorModel.builder()
         .taskName("Task1")
         .oldTaskName(taskId)
         .options(options)
         .build();
   }
}
