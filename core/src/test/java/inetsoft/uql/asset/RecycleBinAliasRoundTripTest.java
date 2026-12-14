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
import inetsoft.uql.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.asset.sync.DependencyStorageService;
import inetsoft.uql.asset.sync.RenameTransformHandler;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.BlobIndexedStorage;
import inetsoft.util.IndexedStorage;
import inetsoft.util.ThreadContext;
import inetsoft.web.RecycleBin;
import inetsoft.web.RecycleUtils;
import inetsoft.sree.RepletRegistry;
import inetsoft.sree.RepletRegistryManager;
import inetsoft.sree.RepositoryEntry;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #84033: the alias (the display name) and the properties of a sheet's folder entry were
 * dropped when the sheet was moved to the Recycle Bin and again when it was restored, so a
 * restored sheet showed its path leaf (a UUID for a sheet saved by an external service) instead
 * of its name. The Enterprise Manager delete passes a bare entry that carries nothing but the
 * path, so the metadata has to be read from the stored entry.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  RecycleBinAliasRoundTripTest.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RecycleBinAliasRoundTripTest {
   @BeforeEach
   void setUp(TestInfo info) throws Exception {
      principal = ThreadContext.getContextPrincipal();
      orgId = Organization.getDefaultOrganizationID();
      prefix = "b84033" + info.getTestMethod().orElseThrow().getName();
      engine = new TestEngine(new BlobIndexedStorage(blobStorageManager));
      AssetUtil.setAssetRepository(false, engine);

      for(AssetEntry.Type type : List.of(AssetEntry.Type.VIEWSHEET, AssetEntry.Type.WORKSHEET)) {
         AssetEntry recycleBin = entry(type, RecycleUtils.getRecycleBinPath("x")).getParent();

         if(!engine.containsEntry(recycleBin)) {
            engine.addFolder(recycleBin, null);
         }
      }
   }

   @AfterEach
   void tearDown() {
      ThreadContext.setContextPrincipal(principal);
      AssetUtil.setAssetRepository(false, null);
   }

   /**
    * The delete of the Enterprise Manager hands over a bare entry, then the sheet is restored.
    */
   @Test
   void aliasAndPropertiesSurviveDeleteAndRestoreOfASheet() throws Exception {
      AssetEntry stored = entry(AssetEntry.Type.VIEWSHEET, prefix + "F/" + UUID_NAME);
      engine.addFolder(stored.getParent(), null);
      stored.setAlias(ALIAS);
      stored.setProperty(PROP, "PUBLIC");
      engine.setSheet(stored, new Viewsheet(), null, true, false, true);
      assertEquals(ALIAS, engine.getAssetEntry(bare(stored)).getAlias());

      RecycleBin recycleBin = mock(RecycleBin.class);
      RecycleUtils.moveSheetToRecycleBin(bare(stored), null, recycleBin, true);
      ArgumentCaptor<String> binPath = ArgumentCaptor.forClass(String.class);
      verify(recycleBin).addEntry(binPath.capture(), anyString(), anyString(), any(), anyInt(),
                                  anyInt(), any());

      AssetEntry recycled = engine.getAssetEntry(entry(stored.getType(), binPath.getValue()));
      assertNotNull(recycled);
      assertEquals(ALIAS, recycled.getAlias(), "alias in the recycle bin");
      assertEquals("PUBLIC", recycled.getProperty(PROP), "property in the recycle bin");

      RecycleBin.Entry rentry = new RecycleBin.Entry();
      rentry.setPath(binPath.getValue());
      rentry.setOriginalPath(stored.getPath());
      rentry.setOriginalScope(AssetRepository.GLOBAL_SCOPE);
      rentry.setType(RepositoryEntry.VIEWSHEET);
      RecycleUtils.restoreSheet(rentry, false, null, mock(RecycleBin.class));

      AssetEntry restored = engine.getAssetEntry(bare(stored));
      assertNotNull(restored, "the sheet was not restored");
      assertEquals(ALIAS, restored.getAlias(), "alias after the restore");
      assertEquals("PUBLIC", restored.getProperty(PROP), "property after the restore");
   }

   /**
    * A folder moved to the Recycle Bin and back keeps the alias of each sheet in it. This already
    * held (AssetUtil.copyWSInfo carries the alias in AbstractAssetEngine.changeFolder0), the test
    * keeps it that way.
    */
   @Test
   void aliasOfSheetsSurviveDeleteAndRestoreOfAFolder() throws Exception {
      AssetEntry folder = entry(AssetEntry.Type.VIEWSHEET, prefix + "F/x").getParent();
      engine.addFolder(folder, null);
      AssetEntry stored = entry(AssetEntry.Type.VIEWSHEET, folder.getPath() + "/" + UUID_NAME);
      stored.setAlias(ALIAS);
      engine.setSheet(stored, new Viewsheet(), null, true, false, true);

      AssetEntry binFolder = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER,
         RecycleUtils.getRecycleBinPath(prefix + "BF"), null, orgId);
      binFolder = new AssetEntry(AssetRepository.GLOBAL_SCOPE, folder.getType(),
                                 binFolder.getPath(), null, orgId);
      engine.changeFolder(folder, binFolder, null, true);

      AssetEntry inBin = engine.getAssetEntry(
         entry(AssetEntry.Type.VIEWSHEET, binFolder.getPath() + "/" + UUID_NAME));
      assertNotNull(inBin);
      assertEquals(ALIAS, inBin.getAlias(), "alias in the recycle bin");

      engine.changeFolder(binFolder, folder, null, true);
      AssetEntry restored = engine.getAssetEntry(bare(stored));
      assertNotNull(restored);
      assertEquals(ALIAS, restored.getAlias(), "alias after the restore");
   }

   private AssetEntry bare(AssetEntry e) {
      return new AssetEntry(e.getScope(), e.getType(), e.getPath(), null, orgId);
   }

   private AssetEntry entry(AssetEntry.Type type, String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, type, path, null, orgId);
   }

   private static final class TestEngine extends AbstractAssetEngine {
      TestEngine(IndexedStorage storage) {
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
      XRepository xRepository() {
         return mock(XRepository.class);
      }

      @Bean
      DependencyStorageService dependencyStorageService() {
         return mock(DependencyStorageService.class);
      }

      @Bean
      RenameTransformHandler renameTransformHandler() {
         return mock(RenameTransformHandler.class);
      }

      @Bean
      RepletRegistryManager repletRegistryManager() throws Exception {
         RepletRegistryManager manager = mock(RepletRegistryManager.class);
         when(manager.getRegistry()).thenReturn(mock(RepletRegistry.class));
         when(manager.getRegistry(any(IdentityID.class))).thenReturn(mock(RepletRegistry.class));
         return manager;
      }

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
   }

   private static final String UUID_NAME = "0123456789abcdef0123456789abcdef";
   private static final String ALIAS = "Restore Probe";
   private static final String PROP = "visualizationScope";

   @Autowired
   private BlobStorageManager blobStorageManager;

   private Principal principal;
   private String orgId;
   private String prefix;
   private TestEngine engine;
}
