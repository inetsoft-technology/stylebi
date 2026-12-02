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
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.Organization;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Vector;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Redmine #82563 (S5), the folder delete of the wiz schedule tools against the portal's real
 * delete. {@link ScheduleService#removeScheduleFolders} removes the tasks of a folder one by one
 * (a {@code removeScheduledTask} each, which refuses the first task another task still waits on)
 * and removes the folder last, so with a task that waits on another task of the same folder it
 * deletes what it reached first, stops at the awaited task and leaves the rest. The wiz delete
 * must therefore refuse such a folder before it calls the portal, at the dry run and at the
 * confirm alike. This test runs the real portal service ({@link ScheduleService} over a real
 * folder storage, with the real {@code findDependant} of the schedule manager and an in-memory
 * task store behind it) so both halves are shown, not mocked: what the portal would do, and that
 * the wiz delete never lets it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WizScheduleFolderDeleteRealTest {
   private static final String ORG = Organization.getDefaultOrganizationID();
   private static final IdentityID ALICE = new IdentityID("alice", ORG);

   @Autowired
   private BlobStorageManager blobStorageManager;

   private BlobIndexedStorage storage;
   private SRPrincipal user;
   private ScheduleManager manager;
   private ScheduleService scheduleService;
   private ScheduleTaskFolderService folderService;
   private WizScheduleFolders folders;
   /** The stored tasks by id: what the portal's delete removes from. */
   private final Map<String, ScheduleTask> store = new LinkedHashMap<>();
   /** The ids the portal's delete removed, in order. */
   private final List<String> removed = new ArrayList<>();
   private MockedStatic<Audit> auditStatic;
   private MockedStatic<ScheduleManager> managerStatic;
   private MockedConstruction<ActionRecord> actionRecords;

   @BeforeEach
   void setUp() throws Exception {
      storage = new BlobIndexedStorage(blobStorageManager);
      user = new SRPrincipal(ALICE, new IdentityID[0], new String[0], ORG, 0L);
      ThreadContext.setContextPrincipal(user);

      SecurityEngine engine = mock(SecurityEngine.class);
      when(engine.getSecurityProvider()).thenReturn(mock(SecurityProvider.class));
      when(engine.checkPermission(any(), any(ResourceType.class), anyString(),
                                  any(ResourceAction.class))).thenReturn(true);

      manager = mock(ScheduleManager.class);
      // the real dependency scan over the stored tasks
      when(manager.findDependant(any(), anyString())).thenCallRealMethod();
      when(manager.getScheduleTask(anyString())).thenAnswer(
         inv -> store.get(inv.getArgument(0, String.class)));
      when(manager.getScheduleTask(anyString(), anyString())).thenAnswer(
         inv -> store.get(inv.getArgument(0, String.class)));
      when(manager.getScheduleTasks(anyString())).thenAnswer(
         inv -> new Vector<>(store.values()));
      when(manager.getScheduleTasks(any(java.security.Principal.class), any(), anyString()))
         .thenAnswer(inv -> new Vector<ScheduleTask>(inv.getArgument(1)));
      doAnswer(inv -> {
         String id = inv.getArgument(0, String.class);
         removed.add(id);
         store.remove(id);
         return null;
      }).when(manager).removeScheduleTask(anyString(), any(java.security.Principal.class));

      folderService = new ScheduleTaskFolderService(
         manager, engine, mock(SecurityProvider.class), storage,
         mock(RenameTransformHandler.class));
      // the portal's own service, real, except the three lookups that read a whole task model
      scheduleService = spy(new ScheduleService(
         null, manager, null, null, null, null, null, null, engine, folderService, storage, null,
         mock(RenameTransformHandler.class)));
      doReturn(true).when(scheduleService).canDeleteTask(any(ScheduleTask.class), any());
      doReturn(true).when(scheduleService).isPortalVisible(any(), any());
      doReturn(mock(ScheduleTaskModel.class)).when(scheduleService)
         .createTaskModel(any(ScheduleTask.class), any(), any(), any());

      folders = new WizScheduleFolders(new WizDashboardAccess(mock(AssetRepository.class), engine),
                                       manager, scheduleService, folderService,
                                       mock(WizScheduleService.class));

      // / -> Finance -> Finance/Reports
      AssetFolder root = new AssetFolder();
      root.addEntry(folderService.getFolderEntry("Finance"));
      storage.putXMLSerializable(folderService.getFolderEntry("/").toIdentifier(), root);
      AssetFolder finance = new AssetFolder();
      finance.addEntry(folderService.getFolderEntry("Finance/Reports"));
      storage.putXMLSerializable(folderService.getFolderEntry("Finance").toIdentifier(), finance);
      storage.putXMLSerializable(folderService.getFolderEntry("Finance/Reports").toIdentifier(),
                                 new AssetFolder());

      auditStatic = mockStatic(Audit.class);
      auditStatic.when(Audit::getInstance).thenReturn(mock(Audit.class));
      actionRecords = mockConstruction(ActionRecord.class);
      managerStatic = mockStatic(ScheduleManager.class, CALLS_REAL_METHODS);
      managerStatic.when(() -> ScheduleManager.hasTaskPermission(any(), any(), any()))
         .thenReturn(true);
   }

   @AfterEach
   void tearDown() throws Exception {
      wipe("/");
      auditStatic.close();
      actionRecords.close();
      managerStatic.close();
      ThreadContext.setContextPrincipal(null);
   }

   @Test
   void thePortalDeleteStopsHalfWayAtATaskAnotherTaskOfTheFolderWaitsOn() throws Exception {
      // the portal walks the entries of the folder in the order the storage hands them out (a hash
      // order), and it only stops when the awaited task comes before the task that waits on it.
      // So the roles are given by that order: the first entry is an unrelated task, the second is
      // the awaited one, the third waits on it
      ScheduleTask t1 = task("t1", "Finance");
      ScheduleTask t2 = task("t2", "Finance");
      ScheduleTask t3 = task("t3", "Finance");
      List<String> order = entryOrder("Finance");
      ScheduleTask unrelated = store.get(order.get(0));
      ScheduleTask awaited = store.get(order.get(1));
      ScheduleTask waiting = store.get(order.get(2));
      waitsOn(waiting, awaited);
      assertEquals(3, store.size());
      assertNotNull(t1);
      assertNotNull(t2);
      assertNotNull(t3);

      Exception e = null;

      try {
         scheduleService.removeScheduleFolders(
            TaskListModel.builder().addTaskNames("Finance").build(), user);
      }
      catch(Exception ex) {
         e = ex;
      }

      assertNotNull(e, "removed " + removed + ", still stored " + store.keySet());

      // the portal removed the task it reached first, then refused the awaited one: a delete
      // that is neither done nor undone
      assertEquals(List.of(unrelated.getTaskId()), removed);
      assertTrue(store.containsKey(awaited.getTaskId()));
      assertTrue(store.containsKey(waiting.getTaskId()));
      assertNotNull(storage.getXMLSerializable(
         folderService.getFolderEntry("Finance").toIdentifier(), null));
      assertInstanceOf(inetsoft.util.MessageException.class, e);
   }

   @Test
   void theWizDeleteRefusesAChainInOneFolderAtTheDryRunAndTheConfirmAndRemovesNothing()
      throws Exception
   {
      ScheduleTask other = task("other", "Finance");
      ScheduleTask awaited = task("awaited", "Finance");
      ScheduleTask waiting = task("waiting", "Finance");
      waitsOn(waiting, awaited);

      for(boolean confirm : new boolean[] { false, true }) {
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> run(confirm, "Finance"));

         assertTrue(e.getMessage().contains("'folders'") &&
                    e.getMessage().contains("\"waiting\" waits on the task \"awaited\"") &&
                    e.getMessage().contains("both are in the folders to delete"), e.getMessage());
      }

      // nothing was handed to the portal, so nothing went, not even the task it would reach first
      verify(scheduleService, never()).removeScheduleFolders(any(), any());
      assertEquals(List.of(), removed);
      assertEquals(3, store.size());
      assertNotNull(storage.getXMLSerializable(
         folderService.getFolderEntry("Finance").toIdentifier(), null));
      assertNotNull(other);
   }

   @Test
   void theWizDeleteRefusesAChainAcrossASubfolderToo() throws Exception {
      ScheduleTask awaited = task("awaited", "Finance");
      ScheduleTask waiting = task("waiting", "Finance/Reports");
      waitsOn(waiting, awaited);

      for(boolean confirm : new boolean[] { false, true }) {
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> run(confirm, "Finance"));

         assertTrue(e.getMessage().contains("\"waiting\" waits on the task \"awaited\""),
                    e.getMessage());
      }

      assertEquals(List.of(), removed);
      assertEquals(2, store.size());
      assertNotNull(storage.getXMLSerializable(
         folderService.getFolderEntry("Finance/Reports").toIdentifier(), null));
   }

   @Test
   void aFolderWithoutAChainIsRemovedByTheRealPortalDeleteAndTheDryRunListsWhatGoes()
      throws Exception {
      ScheduleTask first = task("first", "Finance");
      ScheduleTask second = task("second", "Finance/Reports");

      WizScheduleFolders.FolderResult dry = folders.validate(request("Finance"), user);

      assertFalse(dry.done());
      assertEquals(List.of("Finance", "Finance/Reports"), dry.folders());
      assertEquals(List.of("first", "second"), dry.tasks().stream().sorted().toList());
      assertEquals(List.of(), removed);
      assertEquals(2, store.size());

      WizScheduleFolders.FolderResult done = folders.apply(request("Finance"), user);

      assertTrue(done.done());
      assertEquals(dry.folders(), done.folders());
      assertEquals(dry.tasks(), done.tasks());
      assertEquals(2, removed.size());
      assertTrue(removed.containsAll(List.of(first.getTaskId(), second.getTaskId())));
      assertEquals(0, store.size());
      assertNull(storage.getXMLSerializable(
         folderService.getFolderEntry("Finance").toIdentifier(), null));
   }

   private FolderRequest request(String... folders) {
      return new FolderRequest("delete", null, null, null, List.of(folders), null);
   }

   private WizScheduleFolders.FolderResult run(boolean confirm, String... folders)
      throws Exception
   {
      return confirm ? this.folders.apply(request(folders), user) :
         this.folders.validate(request(folders), user);
   }

   /** A stored task of alice held by the folder at {@code path}. */
   private ScheduleTask task(String name, String path) throws Exception {
      String id = ALICE.convertToKey() + ":" + name;
      ScheduleTask task = mock(ScheduleTask.class);
      when(task.getTaskId()).thenReturn(id);
      when(task.getName()).thenReturn(name);
      when(task.getOwner()).thenReturn(ALICE);
      when(task.isRemovable()).thenReturn(true);
      when(task.getType()).thenReturn(ScheduleTask.Type.NORMAL_TASK);
      when(task.getPath()).thenReturn(path);
      when(task.getDependency()).thenAnswer(inv -> Collections.emptyEnumeration());
      store.put(id, task);

      AssetEntry folderEntry = folderService.getFolderEntry(path);
      AssetFolder folder = (AssetFolder) storage.getXMLSerializable(folderEntry.toIdentifier(),
                                                                    null);
      folder.addEntry(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.SCHEDULE_TASK,
                                     "/" + id, null));
      storage.putXMLSerializable(folderEntry.toIdentifier(), folder);
      return task;
   }

   /** The ids of the tasks a folder holds, in the order the portal's delete walks them. */
   private List<String> entryOrder(String path) throws Exception {
      AssetFolder folder = (AssetFolder) storage.getXMLSerializable(
         folderService.getFolderEntry(path).toIdentifier(), null);
      List<String> ids = new ArrayList<>();

      for(AssetEntry entry : folder.getEntries()) {
         if(!entry.isScheduleTaskFolder()) {
            ids.add(entry.getName());
         }
      }

      return ids;
   }

   private static void waitsOn(ScheduleTask waiting, ScheduleTask awaited) {
      when(waiting.getDependency()).thenAnswer(
         inv -> Collections.enumeration(List.of(awaited.getTaskId())));
   }

   private void wipe(String path) throws Exception {
      AssetFolder folder = (AssetFolder) storage.getXMLSerializable(
         folderService.getFolderEntry(path).toIdentifier(), null);

      if(folder == null) {
         return;
      }

      for(AssetEntry entry : folder.getEntries()) {
         if(entry.isScheduleTaskFolder()) {
            wipe(entry.getPath());
         }
      }

      storage.remove(folderService.getFolderEntry(path).toIdentifier());
   }
}
