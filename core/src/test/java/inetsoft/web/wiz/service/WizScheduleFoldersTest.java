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

import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.schedule.ScheduleTask;
import inetsoft.sree.schedule.TimeCondition;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.SecurityProvider;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.test.SwapperTestConfiguration;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.internal.AssetFolder;
import inetsoft.uql.asset.sync.RenameTransformHandler;
import inetsoft.util.BlobIndexedStorage;
import inetsoft.util.ThreadContext;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.admin.schedule.ScheduleService;
import inetsoft.web.admin.schedule.ScheduleTaskFolderService;
import inetsoft.web.admin.schedule.model.ScheduleTaskModel;
import inetsoft.web.admin.schedule.model.TaskListModel;
import inetsoft.web.wiz.service.WizScheduleFolders.FolderRequest;
import inetsoft.web.wiz.service.WizScheduleFolders.FolderResult;
import inetsoft.web.wiz.service.WizScheduleFolders.TaskRef;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.Vector;
import java.util.function.BiPredicate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Redmine #82563 (S5): the task folder operations of the wiz schedule tools run the portal's own
 * folder service on a real task folder storage ({@link BlobIndexedStorage}): what a create,
 * rename or move leaves in the storage is what the Schedule page would leave, and what the portal
 * would skip or leave half done (a folder moved into itself, a task that cannot be moved, a
 * delete that stops at the first task another task waits on) is refused with the entry named,
 * before anything is written. The task side (the Schedule manager and the portal schedule
 * service) is a stand-in; the folder tree is real.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WizScheduleFoldersTest {
   private static final String ORG = "org82563";
   private static final IdentityID ALICE = new IdentityID("alice", ORG);
   private static final IdentityID BOB = new IdentityID("bob", ORG);

   @Autowired
   private BlobStorageManager blobStorageManager;

   private BlobIndexedStorage storage;
   private SecurityEngine engine;
   private WizDashboardAccess access;
   private SRPrincipal user;
   private Set<ResourceAction> granted;
   private BiPredicate<String, ResourceAction> permission;
   private ScheduleManager manager;
   private ScheduleService scheduleService;
   private WizScheduleService schedules;
   private ScheduleTaskFolderService folderService;
   private WizScheduleFolders folders;
   private MockedStatic<Audit> auditStatic;
   private MockedStatic<ScheduleManager> managerStatic;
   private MockedStatic<ScheduleService> serviceStatic;
   private MockedConstruction<ActionRecord> actionRecords;

   @BeforeEach
   void setUp() throws Exception {
      storage = new BlobIndexedStorage(blobStorageManager);
      user = new SRPrincipal(ALICE, new IdentityID[0], new String[0], ORG, 0L);
      ThreadContext.setContextPrincipal(user);
      granted = EnumSet.allOf(ResourceAction.class);
      permission = (path, action) -> granted.contains(action);

      engine = mock(SecurityEngine.class);
      when(engine.getSecurityProvider()).thenReturn(mock(SecurityProvider.class));
      when(engine.checkPermission(any(), eq(ResourceType.PORTAL_TAB), anyString(),
                                  any(ResourceAction.class))).thenReturn(true);
      when(engine.checkPermission(any(), eq(ResourceType.SCHEDULER), anyString(),
                                  any(ResourceAction.class))).thenReturn(true);
      when(engine.checkPermission(any(), eq(ResourceType.SCHEDULE_TASK_FOLDER), anyString(),
                                  any(ResourceAction.class)))
         .thenAnswer(inv -> permission.test(inv.getArgument(2, String.class),
                                            inv.getArgument(3, ResourceAction.class)));

      manager = mock(ScheduleManager.class);
      when(manager.findDependant(any(), anyString())).thenCallRealMethod();
      scheduleService = mock(ScheduleService.class);
      when(scheduleService.canDeleteTask(any(ScheduleTask.class), any())).thenReturn(true);
      when(scheduleService.isPortalVisible(any(), any())).thenReturn(true);
      schedules = mock(WizScheduleService.class);
      folderService = new ScheduleTaskFolderService(
         manager, engine, mock(SecurityProvider.class), storage,
         mock(RenameTransformHandler.class));
      access = new WizDashboardAccess(mock(AssetRepository.class), engine);
      folders = new WizScheduleFolders(access, manager, scheduleService, folderService, schedules);

      // / -> Finance -> Finance/Reports, / -> Archive, / -> Other
      AssetFolder root = new AssetFolder();
      root.addEntry(folder("Finance"));
      root.addEntry(folder("Archive"));
      root.addEntry(folder("Other"));
      storage.putXMLSerializable(folder("/").toIdentifier(), root);
      AssetFolder finance = new AssetFolder();
      finance.addEntry(folder("Finance/Reports"));
      storage.putXMLSerializable(folder("Finance").toIdentifier(), finance);
      storage.putXMLSerializable(folder("Finance/Reports").toIdentifier(), new AssetFolder());
      storage.putXMLSerializable(folder("Archive").toIdentifier(), new AssetFolder());
      storage.putXMLSerializable(folder("Other").toIdentifier(), new AssetFolder());

      auditStatic = mockStatic(Audit.class);
      auditStatic.when(Audit::getInstance).thenReturn(mock(Audit.class));
      // the audit record reads the server environment
      actionRecords = mockConstruction(ActionRecord.class);
      managerStatic = mockStatic(ScheduleManager.class, CALLS_REAL_METHODS);
      managerStatic.when(() -> ScheduleManager.hasTaskPermission(any(), any(), any()))
         .thenReturn(true);
      // the dependency record of a moved task is read from a Spring bean the test has no use for
      serviceStatic = mockStatic(ScheduleService.class, CALLS_REAL_METHODS);
      serviceStatic.when(() -> ScheduleService.getDependencyInfo(
         anyString(), anyString(), anyString(), anyString(), any())).thenReturn(null);
   }

   @AfterEach
   void tearDown() throws Exception {
      // the storage outlives the test, so the next one starts from its own tree
      wipe("/");
      auditStatic.close();
      actionRecords.close();
      managerStatic.close();
      serviceStatic.close();
      ThreadContext.setContextPrincipal(null);
   }

   // ---------------------------------------------------------------- create

   @Test
   void createAddsTheFolderToItsParentInTheStorage() throws Exception {
      FolderResult result = folders.apply(create("Finance/Q1"), user);

      assertTrue(result.done());
      assertEquals(List.of("Finance/Q1"), result.folders());
      assertNotNull(storage.getXMLSerializable(folder("Finance/Q1").toIdentifier(), null));
      assertTrue(children("Finance").contains("Finance/Q1"));
   }

   @Test
   void createInTheRootFolderAcceptsASlashAroundThePath() throws Exception {
      folders.apply(create("/Reports/"), user);

      assertTrue(children("/").contains("Reports"));
   }

   @Test
   void aDryRunOfCreateChangesNothingAndRefusesWhatTheRealCallRefuses() throws Exception {
      FolderResult result = folders.validate(create("Finance/Q1"), user);

      assertFalse(result.done());
      assertNull(storage.getXMLSerializable(folder("Finance/Q1").toIdentifier(), null));
      assertFalse(children("Finance").contains("Finance/Q1"));
      assertRefused(() -> folders.validate(create("Finance"), user), "'path'", "already exists");
      assertRefused(() -> folders.apply(create("Finance"), user), "'path'", "already exists");
   }

   @Test
   void createRefusesAMissingParentAnExistingFolderAndTheRootNamingPath() {
      assertRefused(() -> folders.apply(create("Nope/Q1"), user), "'path'", "parent folder");
      assertRefused(() -> folders.apply(create("Finance/Reports"), user), "'path'",
                    "already exists");
      assertRefused(() -> folders.apply(create("/"), user), "'path'", "root");
      assertRefused(() -> folders.apply(create("  "), user), "'path'", "required");
      assertRefused(() -> folders.apply(create("a/../b"), user), "'path'", "'..'");
      assertRefused(() -> folders.apply(create("Finance//Q1"), user), "'path'", "empty part");
   }

   @Test
   void createRefusesAUserWithoutWriteOnTheParentAndWritesNothing() throws Exception {
      granted.remove(ResourceAction.WRITE);

      inetsoft.sree.security.SecurityException e = assertThrows(
         inetsoft.sree.security.SecurityException.class,
         () -> folders.apply(create("Finance/Q1"), user));

      assertTrue(e.getMessage().contains("'path'") && e.getMessage().contains("Write"),
                 e.getMessage());
      assertNull(storage.getXMLSerializable(folder("Finance/Q1").toIdentifier(), null));
   }

   @Test
   void createRefusesAFolderNameTheSchedulePageDoesNotAllowNamingThePathAndStoresNothing()
      throws Exception
   {
      // the page's folder dialog rule (FormValidators.invalidTaskName) is client side only; a
      // ^ would also break the asset identifier scope^type^user^path^org the folder is stored
      // under, so the folder could be created but not read back, renamed or deleted
      for(String name : List.of("Q1^2", "a\"b", "a<b", "100%", "a" + (char) 0x0600 + "b",
                                "Q1" + (char) 0x2603))
      {
         String path = "Finance/" + name;
         assertRefused(() -> folders.validate(create(path), user), "'path'", "folder name",
                       "does not allow");
         assertRefused(() -> folders.apply(create(path), user), "'path'", "folder name",
                       "does not allow");
         assertNull(storage.getXMLSerializable(folder(path).toIdentifier(), null), name);
      }

      assertRefused(() -> folders.apply(create("Q1^2"), user), "'path'", "does not allow");
      assertEquals(List.of("Finance/Reports"), children("Finance"));
   }

   @Test
   void createAcceptsTheNamesTheSchedulePageTakesSpacesPunctuationAndUnicode() throws Exception {
      // the characters of the page's rule: letters, digits, space and $ & ? # ! * ` ; > | ~ = { }
      // ( ) @ + _ : . , ' - [ ] plus the CJK and Latin accented ranges it lists
      for(String name : List.of("Q1 2026", "Q1-Q2_Final", "R&D (EU) [draft]", "a.b,c;d", "100 $",
                                "Finance 2026 " + (char) 0x00e9 + (char) 0x4e2d, "x@y+z=1",
                                "50#!*`'~{}|>?:", "a" + (char) 0x00d7 + "b"))
      {
         String path = "Archive/" + name;
         assertEquals(List.of(path), folders.apply(create(path), user).folders(), name);
         assertNotNull(storage.getXMLSerializable(folder(path).toIdentifier(), null), name);
      }
   }

   @Test
   void renameRefusesANewNameTheSchedulePageDoesNotAllowNamingNewName() throws Exception {
      for(String name : List.of("Q1^2", "a\"b", "a<b", "100%", "Q1" + (char) 0x2603)) {
         assertRefused(() -> folders.validate(rename("Finance", name), user), "'newName'",
                       "folder name", "does not allow");
         assertRefused(() -> folders.apply(rename("Finance", name), user), "'newName'",
                       "folder name", "does not allow");
      }

      assertNotNull(storage.getXMLSerializable(folder("Finance").toIdentifier(), null));
      assertTrue(children("/").contains("Finance"));
      assertEquals("Money (EU)", folders.apply(rename("Finance", "Money (EU)"), user).newPath());
   }

   @Test
   void createRefusesFieldsItDoesNotUse() {
      FolderRequest request = new FolderRequest("create", "Finance/Q1", "x", null, null, null);

      assertRefused(() -> folders.apply(request, user), "'newName'", "not used by create");
   }

   // ---------------------------------------------------------------- rename

   @Test
   void renameMovesTheFolderToItsNewNameInTheStorage() throws Exception {
      FolderResult result = folders.apply(rename("Finance", "Money"), user);

      assertEquals("Money", result.newPath());
      assertNotNull(storage.getXMLSerializable(folder("Money").toIdentifier(), null));
      assertNotNull(storage.getXMLSerializable(folder("Money/Reports").toIdentifier(), null));
      assertNull(storage.getXMLSerializable(folder("Finance").toIdentifier(), null));
      assertTrue(children("/").contains("Money"));
      assertFalse(children("/").contains("Finance"));
   }

   @Test
   void renameOfANestedFolderKeepsItInItsParent() throws Exception {
      FolderResult result = folders.apply(rename("Finance/Reports", "Statements"), user);

      assertEquals("Finance/Statements", result.newPath());
      assertTrue(children("Finance").contains("Finance/Statements"));
   }

   @Test
   void aDryRunOfRenameChangesNothing() throws Exception {
      FolderResult result = folders.validate(rename("Finance", "Money"), user);

      assertFalse(result.done());
      assertEquals("Money", result.newPath());
      assertNotNull(storage.getXMLSerializable(folder("Finance").toIdentifier(), null));
      assertNull(storage.getXMLSerializable(folder("Money").toIdentifier(), null));
   }

   @Test
   void renameRefusesADuplicateTheSameNameAPathAndAMissingFolder() {
      assertRefused(() -> folders.apply(rename("Finance", "Archive"), user), "'newName'",
                    "already exists");
      assertRefused(() -> folders.apply(rename("Finance", "Finance"), user), "'newName'",
                    "already the name");
      assertRefused(() -> folders.apply(rename("Finance", "A/B"), user), "'newName'", "slash");
      assertRefused(() -> folders.apply(rename("Finance", " "), user), "'newName'", "required");
      assertRefused(() -> folders.apply(rename("Nope", "X"), user), "'path'", "does not exist");
      assertRefused(() -> folders.apply(rename("/", "X"), user), "'path'", "root");
   }

   @Test
   void renameNeedsDeleteAndWriteOnTheFolder() throws Exception {
      granted.remove(ResourceAction.DELETE);

      assertThrows(inetsoft.sree.security.SecurityException.class,
                   () -> folders.apply(rename("Finance", "Money"), user));
      assertNotNull(storage.getXMLSerializable(folder("Finance").toIdentifier(), null));
   }

   // ------------------------------------------------------------------ move

   @Test
   void moveOfAFolderPutsItUnderTheTargetInTheStorage() throws Exception {
      FolderResult result = folders.apply(move("Archive", List.of("Other"), null), user);

      assertEquals(List.of("Archive/Other"), result.folders());
      assertNotNull(storage.getXMLSerializable(folder("Archive/Other").toIdentifier(), null));
      assertNull(storage.getXMLSerializable(folder("Other").toIdentifier(), null));
      assertTrue(children("Archive").contains("Archive/Other"));
      assertFalse(children("/").contains("Other"));
   }

   @Test
   void moveToTheRootTakesAFolderOutOfItsParent() throws Exception {
      folders.apply(move("/", List.of("Finance/Reports"), null), user);

      assertTrue(children("/").contains("Reports"));
      assertFalse(children("Finance").contains("Finance/Reports"));
   }

   @Test
   void moveOfSeveralFoldersIsAllOrNothing() throws Exception {
      // Other would be fine alone; Finance/Reports into Finance is where it already is
      assertRefused(() -> folders.apply(move("Finance", List.of("Other", "Finance/Reports"), null),
                                        user),
                    "'folders[1]'", "already in");

      assertNotNull(storage.getXMLSerializable(folder("Other").toIdentifier(), null));
      assertNull(storage.getXMLSerializable(folder("Finance/Other").toIdentifier(), null));
   }

   @Test
   void aDryRunOfMoveChangesNothing() throws Exception {
      FolderResult result = folders.validate(move("Archive", List.of("Other"), null), user);

      assertFalse(result.done());
      assertEquals(List.of("Archive/Other"), result.folders());
      assertNotNull(storage.getXMLSerializable(folder("Other").toIdentifier(), null));
      assertNull(storage.getXMLSerializable(folder("Archive/Other").toIdentifier(), null));
   }

   @Test
   void moveRefusesAFolderIntoItselfItsChildAndNamesTheFields() {
      assertRefused(() -> folders.apply(move("Finance", List.of("Finance"), null), user),
                    "'target'", "itself");
      assertRefused(() -> folders.apply(move("Finance/Reports", List.of("Finance"), null), user),
                    "'target'", "inside");
      // a sibling that only starts with the same text is not a child
      assertDoesNotThrow(() -> folders.validate(move("Finance", List.of("Archive"), null), user));
   }

   @Test
   void moveRefusesADuplicateNameMissingFoldersAndNothingToMove() throws Exception {
      folders.apply(create("Archive/Other"), user);

      assertRefused(() -> folders.apply(move("Archive", List.of("Other"), null), user),
                    "'folders'", "same name");
      assertRefused(() -> folders.apply(move("Nope", List.of("Other"), null), user), "'target'",
                    "does not exist");
      assertRefused(() -> folders.apply(move("Archive", List.of("Nope"), null), user),
                    "'folders[0]'", "does not exist");
      assertRefused(() -> folders.apply(move("Archive", List.of("Other", "Other"), null), user),
                    "'folders[1]'", "twice");
      assertRefused(() -> folders.apply(move("Archive", null, null), user), "move needs", "least");
      assertRefused(() -> folders.apply(move(" ", List.of("Other"), null), user), "'target'",
                    "required");
   }

   @Test
   void moveNeedsWriteOnTheTargetAndDeleteOnTheFolder() throws Exception {
      permission = (path, action) -> action != ResourceAction.DELETE;
      assertThrows(inetsoft.sree.security.SecurityException.class,
                   () -> folders.apply(move("Archive", List.of("Other"), null), user));

      permission = (path, action) -> !(action == ResourceAction.WRITE && path.equals("Archive"));
      assertThrows(inetsoft.sree.security.SecurityException.class,
                   () -> folders.apply(move("Archive", List.of("Other"), null), user));
      assertNotNull(storage.getXMLSerializable(folder("Other").toIdentifier(), null));
   }

   @Test
   void moveOfATaskUsesThePortalMoveAndChecksItFirst() throws Exception {
      ScheduleTask task = task("nightly", ALICE, "/");
      visible(task);

      FolderResult result = folders.apply(move("Archive", null, List.of(ref("nightly"))), user);

      assertEquals(List.of("nightly"), result.tasks());
      verify(manager).setScheduleTask(eq(task.getTaskId()), same(task),
                                      argThat(e -> "Archive".equals(e.getPath())), any());
      assertEquals("Archive", task.getPath());
   }

   @Test
   void moveRefusesATaskThePortalWouldSkipAndTheWholeBatchStays() throws Exception {
      ScheduleTask fine = task("nightly", ALICE, "/");
      ScheduleTask cycle = task("cycle", ALICE, "/");
      when(cycle.getType()).thenReturn(ScheduleTask.Type.CYCLE_TASK);
      visible(fine, cycle);

      assertRefused(() -> folders.apply(move("Archive", List.of("Other"),
                                             List.of(ref("nightly"), ref("cycle"))), user),
                    "'tasks[1]'", "cannot be moved");

      verify(manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class), any());
      assertNotNull(storage.getXMLSerializable(folder("Other").toIdentifier(), null));
      assertEquals("/", fine.getPath());
   }

   @Test
   void moveRefusesATaskAlreadyThereATaskTwiceAndAnUnseenTask() throws Exception {
      ScheduleTask there = task("here", ALICE, "Archive");
      visible(there);
      when(schedules.requireVisibleTask(eq("ghost"), any(), any(), any()))
         .thenThrow(new IllegalArgumentException("No schedule task named \"ghost\" that you can see."));

      assertRefused(() -> folders.apply(move("Archive", null, List.of(ref("here"))), user),
                    "'tasks[0]'", "already in");
      assertRefused(() -> folders.apply(move("Other", null, List.of(ref("here"), ref("here"))),
                                        user),
                    "'tasks[1]'", "twice");
      assertRefused(() -> folders.apply(move("Other", null, List.of(ref("ghost"))), user),
                    "'tasks[0]'", "ghost");
      assertRefused(() -> folders.apply(move("Other", null, List.of(new TaskRef(" ", null))),
                                        user),
                    "'tasks[0]'", "'name'");
   }

   @Test
   void moveOfATaskTheUserMayNotMoveIsRefusedNamingTheTask() throws Exception {
      ScheduleTask theirs = task("theirs", BOB, "/");
      visible(theirs);
      ScheduleTaskFolderService portal = spy(folderService);
      doThrow(new inetsoft.util.MessageException("no write authority"))
         .when(portal).checkMoveTaskPermission(any(), any(), any());
      WizScheduleFolders strict = new WizScheduleFolders(
         access, manager, scheduleService, portal, schedules);

      inetsoft.util.MessageException e = assertThrows(inetsoft.util.MessageException.class,
         () -> strict.apply(move("Archive", null, List.of(ref("theirs"))), user));

      assertEquals("'tasks[0]': no write authority", e.getMessage());
      verify(manager, never()).setScheduleTask(anyString(), any(), any(AssetEntry.class), any());
   }

   // ---------------------------------------------------------------- delete

   @Test
   void deleteListsTheFoldersAndTheTasksThatGoWithThemAndRemovesNothingInADryRun()
      throws Exception
   {
      ScheduleTask a = task("a", ALICE, "Finance");
      ScheduleTask b = task("b", ALICE, "Finance/Reports");
      holds("Finance", a);
      holds("Finance/Reports", b);

      FolderResult result = folders.validate(delete("Finance"), user);

      assertFalse(result.done());
      assertEquals(List.of("Finance", "Finance/Reports"), result.folders());
      assertEquals(List.of("a", "b"), result.tasks().stream().sorted().toList());
      verify(scheduleService, never()).removeScheduleFolders(any(), any());
   }

   @Test
   void deleteRemovesTheFoldersThroughThePortalDelete() throws Exception {
      holds("Finance", task("a", ALICE, "Finance"));

      FolderResult result = folders.apply(delete("Finance", "Archive"), user);

      assertTrue(result.done());
      ArgumentCaptor<TaskListModel> model = ArgumentCaptor.forClass(TaskListModel.class);
      verify(scheduleService).removeScheduleFolders(model.capture(), any());
      assertEquals(List.of("Finance", "Archive"), model.getValue().taskNames());
   }

   @Test
   void deleteRefusesTheWholeBatchWhenATaskInItIsWaitedOnByATaskOutsideIt() throws Exception {
      ScheduleTask a = task("a", ALICE, "Finance");
      ScheduleTask waiting = task("waiter", ALICE, "Other");
      when(waiting.getDependency()).thenAnswer(
         inv -> java.util.Collections.enumeration(List.of(a.getTaskId())));
      holds("Finance", a);
      when(manager.getScheduleTasks(ORG)).thenAnswer(
         inv -> new Vector<>(List.of(a, waiting)));
      when(manager.getScheduleTask(waiting.getTaskId())).thenReturn(waiting);

      assertRefused(() -> folders.apply(delete("Archive", "Finance"), user), "'folders'",
                    "\"waiter\" waits on the task \"a\"");

      verify(scheduleService, never()).removeScheduleFolders(any(), any());
   }

   @Test
   void aTaskWaitingInsideTheSameDeleteIsRefusedAtTheDryRunAndTheConfirmBeforeAnythingGoes()
      throws Exception
   {
      // the portal's delete removes the tasks one by one and refuses the first one another task
      // still waits on, so a chain inside the folders would stop half way (see
      // WizScheduleFolderDeleteRealTest, which runs that real delete)
      ScheduleTask a = task("a", ALICE, "Finance");
      ScheduleTask waiting = task("waiter", ALICE, "Finance/Reports");
      when(waiting.getDependency()).thenAnswer(
         inv -> java.util.Collections.enumeration(List.of(a.getTaskId())));
      holds("Finance", a);
      holds("Finance/Reports", waiting);
      when(manager.getScheduleTasks(ORG)).thenAnswer(
         inv -> new Vector<>(List.of(a, waiting)));

      assertRefused(() -> folders.validate(delete("Finance"), user), "'folders'",
                    "\"waiter\" waits on the task \"a\"", "both are in the folders to delete");
      assertRefused(() -> folders.apply(delete("Finance"), user), "'folders'",
                    "\"waiter\" waits on the task \"a\"", "both are in the folders to delete");

      verify(scheduleService, never()).removeScheduleFolders(any(), any());
      assertNotNull(storage.getXMLSerializable(folder("Finance").toIdentifier(), null));
   }

   @Test
   void deleteRefusesAFolderHoldingATaskTheUserCannotSeeOrDelete() throws Exception {
      ScheduleTask hidden = task("hidden", BOB, "Finance");
      holds("Finance", hidden);
      when(scheduleService.isPortalVisible(any(), any())).thenReturn(false);

      assertRefused(() -> folders.apply(delete("Finance"), user), "'folders[0]'",
                    "cannot see");

      when(scheduleService.isPortalVisible(any(), any())).thenReturn(true);
      when(scheduleService.canDeleteTask(any(ScheduleTask.class), any())).thenReturn(false);

      assertThrows(inetsoft.sree.security.SecurityException.class,
                   () -> folders.apply(delete("Finance"), user));
      verify(scheduleService, never()).removeScheduleFolders(any(), any());
   }

   @Test
   void deleteRefusesWithoutDeleteOnTheFolderOrOnASubfolderAndForMissingOrRootPaths() {
      permission = (path, action) -> action != ResourceAction.DELETE || !path.equals("Finance");
      assertThrows(inetsoft.sree.security.SecurityException.class,
                   () -> folders.apply(delete("Finance"), user));

      permission = (path, action) ->
         action != ResourceAction.DELETE || !path.equals("Finance/Reports");
      inetsoft.sree.security.SecurityException sub = assertThrows(
         inetsoft.sree.security.SecurityException.class,
         () -> folders.apply(delete("Finance"), user));
      assertTrue(sub.getMessage().contains("Finance/Reports"), sub.getMessage());

      permission = (path, action) -> true;
      assertRefused(() -> folders.apply(delete("Nope"), user), "'folders[0]'", "does not exist");
      assertRefused(() -> folders.apply(delete("/"), user), "'folders[0]'", "root");
      assertRefused(() -> folders.apply(delete("Archive", "Archive"), user), "'folders[1]'",
                    "twice");
      assertRefused(() -> folders.apply(new FolderRequest("delete", null, null, null, List.of(),
                                                          null), user), "delete needs", "folders");
   }

   // ------------------------------------------------------------- operation

   @Test
   void theOperationNamesTheNaturalSpellingsAndRefusesAnythingElse() throws Exception {
      assertEquals("create", folders.validate(
         new FolderRequest(" Add ", "Q9", null, null, null, null), user).operation());
      assertEquals("delete", folders.validate(
         new FolderRequest("remove", null, null, null, List.of("Archive"), null), user)
         .operation());
      assertRefused(() -> folders.validate(
         new FolderRequest("copy", "Q9", null, null, null, null), user), "'operation'", "copy");
      assertRefused(() -> folders.validate(
         new FolderRequest(null, "Q9", null, null, null, null), user), "'operation'", "one of");
      assertRefused(() -> folders.validate(null, user), "request body", "required");
   }

   // --------------------------------------------------------------- helpers

   private void assertRefused(org.junit.jupiter.api.function.Executable call, String... texts) {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, call);

      for(String text : texts) {
         assertTrue(e.getMessage().contains(text), "\"" + text + "\" not in: " + e.getMessage());
      }
   }

   private void wipe(String path) throws Exception {
      AssetFolder folder = (AssetFolder) storage.getXMLSerializable(
         folder(path).toIdentifier(), null);

      if(folder == null) {
         return;
      }

      for(AssetEntry entry : folder.getEntries()) {
         if(entry.isScheduleTaskFolder()) {
            wipe(entry.getPath());
         }
      }

      storage.remove(folder(path).toIdentifier());
   }

   private List<String> children(String path) throws Exception {
      AssetFolder folder = (AssetFolder) storage.getXMLSerializable(
         folder(path).toIdentifier(), null);
      List<String> names = new ArrayList<>();

      for(AssetEntry entry : folder.getEntries()) {
         names.add(entry.getPath());
      }

      return names;
   }

   private static AssetEntry folder(String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK_FOLDER,
                            path, null);
   }

   private static FolderRequest create(String path) {
      return new FolderRequest("create", path, null, null, null, null);
   }

   private static FolderRequest rename(String path, String newName) {
      return new FolderRequest("rename", path, newName, null, null, null);
   }

   private static FolderRequest move(String target, List<String> folders, List<TaskRef> tasks) {
      return new FolderRequest("move", null, null, target, folders, tasks);
   }

   private static FolderRequest delete(String... folders) {
      return new FolderRequest("delete", null, null, null, List.of(folders), null);
   }

   private static TaskRef ref(String name) {
      return new TaskRef(name, null);
   }

   /** A stored task of {@code owner} in the folder at {@code path}. */
   private ScheduleTask task(String name, IdentityID owner, String path) {
      ScheduleTask task = mock(ScheduleTask.class);
      when(task.getTaskId()).thenReturn(owner.convertToKey() + ":" + name);
      when(task.getName()).thenReturn(name);
      when(task.getOwner()).thenReturn(owner);
      when(task.isRemovable()).thenReturn(true);
      when(task.getType()).thenReturn(ScheduleTask.Type.NORMAL_TASK);
      when(task.getDependency()).thenAnswer(inv -> java.util.Collections.emptyEnumeration());
      java.util.concurrent.atomic.AtomicReference<String> stored =
         new java.util.concurrent.atomic.AtomicReference<>(path);
      when(task.getPath()).thenAnswer(inv -> stored.get());
      doAnswer(inv -> {
         stored.set(inv.getArgument(0, String.class));
         return null;
      }).when(task).setPath(anyString());
      when(manager.getScheduleTask(task.getTaskId())).thenReturn(task);
      when(manager.getScheduleTask(eq(task.getTaskId()), anyString())).thenReturn(task);
      return task;
   }

   /** Tasks the caller can see and move: the lookups the move takes. */
   private void visible(ScheduleTask... tasks) throws Exception {
      for(ScheduleTask task : tasks) {
         String name = task.getName();
         IdentityID owner = task.getOwner();
         ScheduleTaskModel model = mock(ScheduleTaskModel.class);
         when(model.name()).thenReturn(name);
         when(model.owner()).thenReturn(owner);
         when(schedules.requireVisibleTask(eq(name), any(), any(), any())).thenReturn(task);
         when(scheduleService.createTaskModel(same(task), any(), any(), any())).thenReturn(model);
      }
   }

   /** A task held by the folder at {@code path}, one the caller can see. */
   private void holds(String path, ScheduleTask task) throws Exception {
      AssetFolder folder = (AssetFolder) storage.getXMLSerializable(
         folder(path).toIdentifier(), null);
      folder.addEntry(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK,
                                     "/" + task.getTaskId(), null));
      storage.putXMLSerializable(folder(path).toIdentifier(), folder);
      ScheduleTaskModel model = mock(ScheduleTaskModel.class);
      when(scheduleService.createTaskModel(same(task), any(), any(), any())).thenReturn(model);
   }
}
