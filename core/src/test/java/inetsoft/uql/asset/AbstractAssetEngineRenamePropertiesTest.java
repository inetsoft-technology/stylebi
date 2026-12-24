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
package inetsoft.uql.asset;

import inetsoft.mv.MVDef;
import inetsoft.mv.MVManager;
import inetsoft.report.LibManagerProvider;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.security.*;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.internal.AssetFolder;
import inetsoft.uql.asset.sync.*;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.BlobIndexedStorage;
import inetsoft.util.IndexedStorage;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85341: renaming or moving a sheet, or a folder that holds it, writes a new asset entry,
 * which must keep the properties stored on the old one.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  AbstractAssetEngineRenamePropertiesTest.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AbstractAssetEngineRenamePropertiesTest {
   @BeforeEach
   void setUp(TestInfo info) {
      principal = ThreadContext.getContextPrincipal();
      orgId = Organization.getDefaultOrganizationID();
      prefix = "b85341" + info.getTestMethod().orElseThrow().getName();
      storage = new BlobIndexedStorage(blobStorageManager);
      engine = new Engine(storage);
   }

   @AfterEach
   void tearDown() {
      ThreadContext.setContextPrincipal(principal);
   }

   @Test
   void sheetRenameKeepsTheStoredProperties() throws Exception {
      folder(prefix);
      AssetEntry old = sheet(prefix + "/a");

      engine.changeSheet(old, entry(AssetEntry.Type.VIEWSHEET, prefix + "/b"), null, true, false);

      assertEquals("kept", stored(prefix + "/b").getProperty(PROPERTY));
   }

   @Test
   void theCallersPropertyWinsOverTheStoredOne() throws Exception {
      folder(prefix);
      AssetEntry old = sheet(prefix + "/a");
      AssetEntry renamed = entry(AssetEntry.Type.VIEWSHEET, prefix + "/b");
      renamed.setProperty(PROPERTY, "changed");

      engine.changeSheet(old, renamed, null, true, false);

      assertEquals("changed", stored(prefix + "/b").getProperty(PROPERTY));
   }

   // writing the same entry is how a property is removed, so nothing is carried over then
   @Test
   void writingTheSameEntryDoesNotRestoreARemovedProperty() throws Exception {
      folder(prefix);
      AssetEntry old = sheet(prefix + "/a");

      engine.changeSheet(old, entry(AssetEntry.Type.VIEWSHEET, prefix + "/a"), null, true, false);

      assertNull(stored(prefix + "/a").getProperty(PROPERTY));
   }

   @Test
   void folderRenameKeepsTheStoredPropertiesOfDirectAndNestedSheets() throws Exception {
      AssetEntry old = folder(prefix + "Old");
      folder(prefix + "Old/sub");
      sheet(prefix + "Old/a");
      sheet(prefix + "Old/sub/b");

      engine.changeFolder(old, entry(AssetEntry.Type.REPOSITORY_FOLDER, prefix + "New"), null, true, false);

      assertEquals("kept", stored(prefix + "New/a").getProperty(PROPERTY));
      assertEquals("kept", stored(prefix + "New/sub/b").getProperty(PROPERTY));
   }

   @Test
   void folderRenameDoesNotPushASubfoldersPropertiesOntoItsSheets() throws Exception {
      AssetEntry old = folder(prefix + "Old");
      AssetEntry sub = entry(AssetEntry.Type.REPOSITORY_FOLDER, prefix + "Old/sub");
      sub.setProperty("folderProperty", "folder only");
      engine.addFolder(sub, null);
      sheet(prefix + "Old/sub/b");

      engine.changeFolder(old, entry(AssetEntry.Type.REPOSITORY_FOLDER, prefix + "New"), null, true, false);

      assertNull(stored(prefix + "New/sub/b").getProperty("folderProperty"));
   }

   private AssetEntry entry(AssetEntry.Type type, String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, type, path, null, orgId);
   }

   private AssetEntry folder(String path) throws Exception {
      AssetEntry entry = entry(AssetEntry.Type.REPOSITORY_FOLDER, path);
      engine.addFolder(entry, null);
      return entry;
   }

   private AssetEntry sheet(String path) throws Exception {
      AssetEntry entry = entry(AssetEntry.Type.VIEWSHEET, path);
      entry.setProperty(PROPERTY, "kept");
      storage.putXMLSerializable(entry.toIdentifier(), new Viewsheet());
      AssetFolder folder = parentFolder(path);
      folder.addEntry(entry);
      storage.putXMLSerializable(parent(path).toIdentifier(), folder);
      return entry(AssetEntry.Type.VIEWSHEET, path);
   }

   private AssetEntry stored(String path) throws Exception {
      return parentFolder(path).getEntry(entry(AssetEntry.Type.VIEWSHEET, path));
   }

   private AssetEntry parent(String path) {
      return entry(AssetEntry.Type.REPOSITORY_FOLDER, path.substring(0, path.lastIndexOf('/')));
   }

   private AssetFolder parentFolder(String path) throws Exception {
      return (AssetFolder) storage.getXMLSerializable(parent(path).toIdentifier(), null);
   }

   private static final class Engine extends AbstractAssetEngine {
      Engine(IndexedStorage storage) {
         super((LibManagerProvider) null, Cluster.getInstance());
         istore = storage;
         scopes = new int[] { GLOBAL_SCOPE, REPORT_SCOPE, USER_SCOPE };
         Arrays.sort(scopes);
      }

      @Override
      public boolean checkPermission(Principal principal, ResourceType type, String resource,
                                     EnumSet<ResourceAction> action)
      {
         return true;
      }

      @Override
      public boolean checkPermission(Principal principal, ResourceType type,
                                     IdentityID resource, EnumSet<ResourceAction> action)
      {
         return true;
      }

      @Override
      protected boolean checkDataModelFolderPermission(String folder, String source,
                                                       Principal user)
      {
         return true;
      }

      @Override
      protected boolean checkQueryFolderPermission(String folder, String source, Principal user) {
         return true;
      }

      @Override
      protected boolean checkQueryPermission(String query, Principal user) {
         return true;
      }

      @Override
      protected boolean checkDataSourcePermission(String dname, Principal user) {
         return true;
      }

      @Override
      protected boolean checkDataSourceFolderPermission(String folder, Principal user) {
         return true;
      }
   }

   @Configuration
   static class Beans {
      @Bean
      ScheduleManager scheduleManager() {
         return mock(ScheduleManager.class);
      }

      @Bean
      MVManager mvManager() {
         MVManager manager = mock(MVManager.class);
         when(manager.list(anyBoolean(), any(MVManager.MVFilter.class))).thenReturn(new MVDef[0]);
         return manager;
      }

      @Bean
      XRepository xRepository() {
         return mock(XRepository.class);
      }

      @Bean
      RenameTransformHandler renameTransformHandler() {
         return mock(RenameTransformHandler.class);
      }

      @Bean
      DependencyStorageService dependencyStorageService() {
         return mock(DependencyStorageService.class);
      }
   }

   @Autowired private BlobStorageManager blobStorageManager;

   private Principal principal;
   private String orgId;
   private String prefix;
   private IndexedStorage storage;
   private Engine engine;

   private static final String PROPERTY = "customProperty";
}
