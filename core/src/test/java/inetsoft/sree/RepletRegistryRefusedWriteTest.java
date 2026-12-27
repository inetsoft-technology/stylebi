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
package inetsoft.sree;

import inetsoft.sree.security.OrgIdChangeGuard;
import inetsoft.sree.security.OrgIdChangeGuard.OrganizationChangingException;
import inetsoft.test.*;
import inetsoft.util.DataSpace;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.beans.PropertyChangeListener;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85203: a folder change refused during an organization id change stayed in the registry's
 * memory, and was written later by another save or by the copy of the registry to the new id.
 * The test thread runs the id change, {@link #request} is a thread that is not part of it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RepletRegistryRefusedWriteTest {
   @BeforeEach
   void setUp(TestInfo info) throws Exception {
      orgId = "bug85203_" + info.getTestMethod().orElseThrow().getName().toLowerCase();
      request = Executors.newSingleThreadExecutor();
      otherRequest = Executors.newSingleThreadExecutor();
      registry = new RepletRegistry(orgId) {
         @Override
         public void save() throws Exception {
            if(changeBeforeSave) {
               changeBeforeSave = false;
               beginOnOtherThread();
            }

            super.save();
         }
      };
   }

   @AfterEach
   void tearDown() {
      request.shutdownNow();
      otherRequest.shutdownNow();
      endChange(false);
      OrgIdChangeGuard.clear(orgId);
      registry.shutdown();
   }

   @Test
   void refusedChangesAreNotWrittenByALaterSave() throws Exception {
      addAndSave("kept");
      begin();

      assertRefused(() -> registry.addFolder("added"));
      assertRefused(() -> registry.changeFolder("kept", "renamed"));
      assertRefused(() -> registry.setFolderAlias("kept", "alias"));
      assertRefused(() -> registry.setFolderDescription("kept", "description"));
      assertRefused(() -> registry.addFolderFavoritesUser("kept", "user"));

      endChange(false);
      addAndSave("later");

      for(RepletRegistry copy : List.of(registry, new RepletRegistry(orgId))) {
         assertTrue(copy.isFolder("kept"));
         assertTrue(copy.isFolder("later"));
         assertFalse(copy.isFolder("added"));
         assertFalse(copy.isFolder("renamed"));
         assertNull(copy.getFolderAlias("kept"));
         assertFalse("description".equals(copy.getFolderDescription("kept")));
         assertFalse(copy.getFolderFavoritesUser("kept").contains("user"));
      }
   }

   @Test
   void refusedRemoveIsReportedAndNotAnnounced() throws Exception {
      addAndSave("victim");
      List<String> events = listenForRemovals();
      begin();

      assertRefused(() -> registry.removeFolder("victim", true, true));

      assertTrue(registry.isFolder("victim"));
      assertEquals(List.of(), events);
   }

   /** The change begins between the removal and the save inside removeFolder. */
   @Test
   void removeRefusedAtItsSaveIsUndone() throws Exception {
      addAndSave("victim");
      List<String> events = listenForRemovals();
      changeBeforeSave = true;

      assertRefused(() -> registry.removeFolder("victim", true, true));

      assertTrue(registry.isFolder("victim"));
      assertEquals(List.of(), events);
   }

   @Test
   void changesRefusedAtSaveAreUndoneAndOthersUnsavedChangeIsKept() throws Exception {
      addAndSave("renamed");
      addAndSave("removed");
      onRequestThread(() -> {
         registry.setFolderAlias("removed", "alias");
         registry.save();
      });
      // an unsaved change of another thread
      registry.addFolder("other");
      onRequestThread(() -> {
         registry.addFolder("parent/added");
         registry.changeFolder("renamed", "newName");
         registry.removeFolder("removed");
      });
      begin();

      assertRefused(registry::save);

      assertFalse(registry.isFolder("parent"));
      assertFalse(registry.isFolder("parent/added"));
      assertTrue(registry.isFolder("renamed"));
      assertFalse(registry.isFolder("newName"));
      assertTrue(registry.isFolder("removed"));
      assertEquals("alias", registry.getFolderAlias("removed"));
      assertTrue(registry.isFolder("other"));
   }

   /** The change begins between two mutators of one request, so the save is never reached. */
   @Test
   void earlierChangeIsUndoneWhenALaterOneIsRefused() throws Exception {
      onRequestThread(() -> registry.addFolder("added"));
      begin();

      assertRefused(() -> registry.setFolderAlias("added", "alias"));

      assertFalse(registry.isFolder("added"));
      assertNull(registry.getFolderAlias("added"));
   }

   @Test
   void changeAlreadyWrittenByAnotherSaveIsNotReportedAsRefused() throws Exception {
      onRequestThread(() -> registry.addFolder("added"));
      registry.save();
      begin();

      onRequestThread(registry::save);

      assertTrue(registry.isFolder("added"));
   }

   /** The id change has moved the file away, so nothing is stored under the old id. */
   @Test
   void removeIsNotReportedAsMadeAfterTheFileWasMoved() throws Exception {
      addAndSave("victim");
      onRequestThread(() -> registry.removeFolder("victim"));
      begin();
      DataSpace.getDataSpace().delete(null, orgId + "/repository.xml");

      assertRefused(registry::save);
   }

   /** The cleanup of a removed organization is in memory only and runs on the retired id. */
   @Test
   void purgeOfRemovedOrganizationIsNotRefused() throws Exception {
      addAndSave("purged");
      begin();
      endChange(true);

      onRequestThread(() -> registry.removeFolder("purged", true, false, false));

      assertFalse(registry.isFolder("purged"));
      assertRefused(() -> registry.addFolder("added"));
      assertFalse(registry.isFolder("purged"), "the refusal brought the purged folder back");
   }

   @Test
   void favoriteUndoneByAnotherThreadsRefusalIsNotReportedAsAdded() throws Exception {
      addAndSave("shared");
      onThread(request, () -> registry.addFolderFavoritesUser("shared", "userA"));
      onThread(otherRequest, () -> registry.addFolderFavoritesUser("shared", "userB"));
      begin();

      assertRefused(request, registry::save);
      assertRefused(otherRequest, registry::save);

      assertEquals("", registry.getFolderFavoritesUser("shared"));
   }

   @Test
   void descriptionOfFolderUndoneByAnotherThreadsRefusalIsNotReportedAsSet() throws Exception {
      addAndSave("kept");
      onThread(request, () -> registry.addFolder("added"));
      onThread(otherRequest, () -> registry.setFolderDescription("added", "description"));
      begin();

      assertRefused(request, () -> registry.setFolderAlias("kept", "alias"));
      assertRefused(otherRequest, registry::save);
   }

   @Test
   void changesOfTwoThreadsToOneFolderAlreadyWrittenAreNotReportedAsRefused() throws Exception {
      addAndSave("shared");
      onThread(request, () -> registry.addFolderFavoritesUser("shared", "userA"));
      onThread(otherRequest, () -> registry.addFolderFavoritesUser("shared", "userB"));
      registry.save();
      begin();

      onThread(request, registry::save);
      onThread(otherRequest, registry::save);
   }

   private void addAndSave(String folder) throws Exception {
      registry.addFolder(folder);
      registry.save();
   }

   /** Records the removals only, the file watcher fires reload and change events on its own. */
   private List<String> listenForRemovals() {
      List<String> events = new CopyOnWriteArrayList<>();
      listener = event -> {
         if(RepletRegistry.REMOVE_FOLDER_EVENT.equals(event.getPropertyName())) {
            events.add(event.getPropertyName());
         }
      };
      registry.addPropertyChangeListener(listener);
      return events;
   }

   private void begin() {
      opId = OrgIdChangeGuard.begin(orgId);
   }

   private void beginOnOtherThread() {
      Thread thread = new Thread(this::begin);
      thread.start();

      try {
         thread.join();
      }
      catch(InterruptedException e) {
         throw new IllegalStateException(e);
      }
   }

   private void endChange(boolean completed) {
      OrgIdChangeGuard.end(opId, orgId, completed);
      opId = null;
   }

   private void onRequestThread(Action action) throws Exception {
      onThread(request, action);
   }

   private void onThread(ExecutorService thread, Action action) throws Exception {
      thread.submit(() -> {
         action.run();
         return null;
      }).get(1, TimeUnit.MINUTES);
   }

   private void assertRefused(Action action) {
      assertRefused(request, action);
   }

   private void assertRefused(ExecutorService thread, Action action) {
      ExecutionException ex =
         assertThrows(ExecutionException.class, () -> onThread(thread, action));
      Throwable cause = ex.getCause();

      // save() wraps a refusal of the file write
      while(cause.getCause() != null && !(cause instanceof OrganizationChangingException)) {
         cause = cause.getCause();
      }

      assertInstanceOf(OrganizationChangingException.class, cause);
   }

   private interface Action {
      void run() throws Exception;
   }

   private String orgId;
   private String opId;
   private volatile boolean changeBeforeSave;
   private RepletRegistry registry;
   private ExecutorService request;
   private ExecutorService otherRequest;
   // held here, the registry only keeps a weak reference
   private PropertyChangeListener listener;
}
