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
package inetsoft.report.composition;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.IdentityID;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.sync.DependencyStorageService;
import inetsoft.uql.asset.sync.ViewsheetBookmarkChangedEvent;
import inetsoft.uql.viewsheet.VSBookmark;
import inetsoft.uql.viewsheet.VSBookmarkInfo;
import inetsoft.web.composer.RuntimeSheetTransformController;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Bug #85814: saving a bookmark in one session overwrote what the same user had just saved in
 * another, without the "bookmark changed" confirmation. Every save is broadcast and reloads the
 * bookmarks of all runtimes of the dashboard, which also moved the time the other sessions
 * compared with. The broadcast listener is registered here, as it is in the server.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  RuntimeViewsheetBookmarkSessionTest.DependencyConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome(importResources = "EmbeddedVS1.zip")
@Tag("slow")
@Tag("integration")
class RuntimeViewsheetBookmarkSessionTest {
   private static final String HOME = VSBookmark.HOME_BOOKMARK;
   private static final String CACHE_NAME = "bug85814.sheets";

   @Configuration
   static class DependencyConfiguration {
      // renaming a bookmark looks up the assets that use it
      @Bean
      DependencyStorageService dependencyStorageService() {
         return mock(DependencyStorageService.class);
      }
   }

   @Autowired
   private ViewsheetService viewsheetService;

   private RuntimeViewsheet first;
   private RuntimeViewsheet second;
   private IdentityID self;
   private RuntimeSheetTransformController listener;

   @BeforeEach
   void setUp() {
      first = firstResource.getRuntimeViewsheet();
      second = secondResource.getRuntimeViewsheet();
      assertNotSame(first, second, "premise: two runtimes of one dashboard");
      self = IdentityID.getIdentityIDFromKey(first.getUser().getName());
      listener = new RuntimeSheetTransformController(
         viewsheetService, mock(SimpMessagingTemplate.class), null,
         Cluster.getInstance());
      listener.addListener();
   }

   @AfterEach
   void tearDown() throws Exception {
      listener.removeListener();
      // the storage is shared by the tests of this class
      VSBookmark bookmark = load();
      bookmark.clearBookmarks();
      store(bookmark);
   }

   @Test
   void saveOfHomeInAnotherSessionIsDetected() throws Exception {
      save(first, HOME);
      assertFalse(first.bookmarkUpdated(HOME, self), "a session doesn't conflict with itself");

      save(second, HOME);
      assertEquals(load().getBookmarkInfo(HOME).getLastModified(),
                   first.getBookmarkInfo(HOME, self).getLastModified(),
                   "premise: the broadcast reloaded the first session's bookmarks");

      assertTrue(first.bookmarkUpdated(HOME, self));
      assertFalse(second.bookmarkUpdated(HOME, self));
   }

   @Test
   void firstSaveOfHomeInAnotherSessionIsDetected() throws Exception {
      assertNull(load().getBookmarkInfo(HOME), "premise: (Home) was never saved");

      save(second, HOME);

      assertTrue(first.bookmarkUpdated(HOME, self));
   }

   @Test
   void saveOfNamedBookmarkInAnotherSessionIsDetected() throws Exception {
      save(first, "named");
      second.resetUserBookmark(self.convertToKey());
      assertTrue(second.gotoBookmark("named", self, first.getUser()));

      save(second, "named");

      assertTrue(first.bookmarkUpdated("named", self));
   }

   @Test
   void neverSavedHomeIsNotReportedAsChanged() throws Exception {
      // what a later open does: it puts its own unsaved (Home) in the shared cache
      Thread.sleep(5);
      load();
      second.updateVSBookmark(true);

      assertFalse(first.bookmarkUpdated(HOME, self));
   }

   @Test
   void homeWithoutStoredTimeIsNotReportedAsChanged() throws Exception {
      LegacyBookmark legacy = new LegacyBookmark();
      legacy.setIdentifier(load().getIdentifier());
      legacy.setUser(self);
      legacy.addBookmark(HOME, first.getViewsheet(), VSBookmarkInfo.ALLSHARE, false, true);
      legacy.stripTime = true;
      store(legacy);
      assertTrue(load().getBookmarkInfo(HOME).isModifyTimeUnknown(), "premise: no stored time");
      first.resetUserBookmark(self.convertToKey());
      assertTrue(first.gotoBookmark(HOME, self, first.getUser()));

      Thread.sleep(5);

      assertFalse(first.bookmarkUpdated(HOME, self));
   }

   @Test
   void saveIsDetectedAfterGoingToNeverSavedHome() throws Exception {
      // drop the unsaved (Home) that opening put in the caches
      store(load());
      first.resetUserBookmark(self.convertToKey());
      assertTrue(first.gotoBookmark(HOME, self, first.getUser()));
      assertNotNull(first.getOpenedBookmark());

      save(second, HOME);

      assertTrue(first.bookmarkUpdated(HOME, self));
   }

   @Test
   void renameDoesNotHideAnotherSessionsSave() throws Exception {
      save(first, "named");
      second.resetUserBookmark(self.convertToKey());
      assertTrue(second.gotoBookmark("named", self, first.getUser()));
      save(second, "named");

      Thread.sleep(5);
      first.editBookmark("renamed", "named", VSBookmarkInfo.PRIVATE, false);

      assertTrue(first.bookmarkUpdated("renamed", self));
   }

   @Test
   void renameAloneIsNotReportedAsChanged() throws Exception {
      save(first, "named");

      Thread.sleep(5);
      first.editBookmark("renamed", "named", VSBookmarkInfo.PRIVATE, false);

      assertFalse(first.bookmarkUpdated("renamed", self));
   }

   @Test
   void restoredRuntimeStillDetectsSaveOfHome() throws Exception {
      save(first, HOME);
      String id = first.getID();
      new RuntimeSheetCache(Cluster.getInstance(), CACHE_NAME)
         .putSheet(id, first).get(10, TimeUnit.SECONDS);
      save(second, HOME);

      RuntimeViewsheet restored = (RuntimeViewsheet)
         new RuntimeSheetCache(Cluster.getInstance(), CACHE_NAME).get(id);

      try {
         assertNotSame(first, restored, "premise: the sheet is a reloaded copy");
         assertTrue(restored.bookmarkUpdated(HOME, self));
      }
      finally {
         restored.dispose();
      }
   }

   /** Saves a bookmark the way VSBookmarkService does, including the broadcast. */
   private void save(RuntimeViewsheet rvs, String name) throws Exception {
      // the modified times have millisecond precision
      Thread.sleep(5);
      rvs.addBookmark(name, VSBookmarkInfo.ALLSHARE, self, false);
      Cluster.getInstance().sendMessage(new ViewsheetBookmarkChangedEvent(rvs.getEntry()));
   }

   private VSBookmark load() throws Exception {
      AssetRepository rep = first.getAssetRepository();
      return rep.getVSBookmark(first.getEntry(), new XPrincipal(self), true);
   }

   private void store(VSBookmark bookmark) throws Exception {
      first.getAssetRepository().setVSBookmark(first.getEntry(), bookmark, new XPrincipal(self));
   }

   /** A bookmark file written by a version that didn't store the modified time. */
   public static class LegacyBookmark extends VSBookmark {
      // only for the write that sets up the test, the class is read back for every later load
      private boolean stripTime;

      @Override
      public void writeXML(PrintWriter writer) {
         if(!stripTime) {
            super.writeXML(writer);
            return;
         }

         StringWriter buffer = new StringWriter();

         try(PrintWriter out = new PrintWriter(buffer)) {
            super.writeXML(out);
         }

         writer.print(buffer.toString()
                         .replaceAll("<lastModifyTime>.*?</lastModifyTime>\\s*", ""));
      }
   }

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^EmbeddedVS1^host-org");
      event.setViewer(true);
      return event;
   }

   @RegisterExtension
   @Order(1)
   RuntimeViewsheetExtension firstResource =
      new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   @RegisterExtension
   @Order(2)
   RuntimeViewsheetExtension secondResource =
      new RuntimeViewsheetExtension(createOpenViewsheetEvent());
}
