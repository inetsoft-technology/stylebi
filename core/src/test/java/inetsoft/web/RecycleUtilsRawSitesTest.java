/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.web;

/*
 * Bug #84476: the Recycle Bin check used to be a substring/prefix test, so a name that merely
 * contained the text was treated as recycled. These tests pin the call sites that were switched
 * to the anchored RecycleUtils.isInRecycleBin():
 *   - ScheduleTaskActionService.isViewsheetTreeEntry and AutoSaveController.isViewsheetFolder /
 *     isWorksheetFolder, which test a whole asset identifier (the user/org segments may contain
 *     the text) and now test only the parsed entry path;
 *   - SUtil.getXAssetDependencies, which dropped a dependency whose path merely started with the text.
 * The key predicates are captured from the IndexedStorage.getKeys(Predicate) call the services make.
 */

import inetsoft.sree.internal.SUtil;
import inetsoft.test.*;
import inetsoft.util.IndexedStorage;
import inetsoft.util.dep.XAsset;
import inetsoft.util.dep.XAssetDependency;
import inetsoft.web.admin.content.repository.AutoSaveController;
import inetsoft.web.admin.schedule.ScheduleTaskActionService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RecycleUtilsRawSitesTest {
   private static final String VS_OK = "1^128^__NULL__^Finance/Sales^orga";
   private static final String VS_ORG_HAS_TEXT = "1^128^__NULL__^Finance/Sales^Q4 Recycle Bin org";
   private static final String VS_PATH_HAS_TEXT = "1^128^__NULL__^Recycle Binders/Sales^orga";
   private static final String VS_RECYCLED = "1^128^__NULL__^Recycle Bin/abc^orga";

   private static final String RF_OK = "1^4097^__NULL__^Finance^orga";
   private static final String RF_ORG_HAS_TEXT = "1^4097^__NULL__^Finance^Q4 Recycle Bin org";
   private static final String RF_PATH_HAS_TEXT = "1^4097^__NULL__^Recycle Binders^orga";
   private static final String RF_RECYCLED = "1^4097^__NULL__^Recycle Bin/abc^orga";

   private static final String WF_OK = "1^1^__NULL__^Data/Sales^orga";
   private static final String WF_ORG_HAS_TEXT = "1^1^__NULL__^Data/Sales^Q4 Recycle Bin org";
   private static final String WF_PATH_HAS_TEXT = "1^1^__NULL__^Recycle Binders/Sales^orga";
   private static final String WF_RECYCLED = "1^1^__NULL__^Recycle Bin/abc^orga";

   private static IndexedStorage.Filter captured(IndexedStorage storage) {
      ArgumentCaptor<IndexedStorage.Filter> captor =
         ArgumentCaptor.forClass(IndexedStorage.Filter.class);
      verify(storage).getKeys(captor.capture());
      return captor.getValue();
   }

   @Test
   void scheduleTreeKeepsEntriesWhoseNamesOnlyContainTheText() throws Exception {
      IndexedStorage storage = mock(IndexedStorage.class);
      ScheduleTaskActionService service =
         new ScheduleTaskActionService(null, null, null, null, storage, null, null);
      service.getViewsheetTree(null);
      IndexedStorage.Filter filter = captured(storage);

      assertTrue(filter.accept(VS_OK));
      assertTrue(filter.accept(VS_ORG_HAS_TEXT));
      assertTrue(filter.accept(VS_PATH_HAS_TEXT));
      assertFalse(filter.accept(VS_RECYCLED));
      assertFalse(filter.accept(null));
   }

   @Test
   void autoSaveViewsheetFoldersKeepEntriesWhoseNamesOnlyContainTheText() throws Exception {
      IndexedStorage storage = mock(IndexedStorage.class);
      new AutoSaveController(null, storage).getRepositoryTree(null, true);
      IndexedStorage.Filter filter = captured(storage);

      assertTrue(filter.accept(RF_OK));
      assertTrue(filter.accept(RF_ORG_HAS_TEXT));
      assertTrue(filter.accept(RF_PATH_HAS_TEXT));
      assertFalse(filter.accept(RF_RECYCLED));
      assertFalse(filter.accept(null));
   }

   @Test
   void autoSaveWorksheetFoldersKeepEntriesWhoseNamesOnlyContainTheText() throws Exception {
      IndexedStorage storage = mock(IndexedStorage.class);
      new AutoSaveController(null, storage).getRepositoryTree(null, false);
      IndexedStorage.Filter filter = captured(storage);

      assertTrue(filter.accept(WF_OK));
      assertTrue(filter.accept(WF_ORG_HAS_TEXT));
      assertTrue(filter.accept(WF_PATH_HAS_TEXT));
      assertFalse(filter.accept(WF_RECYCLED));
      assertFalse(filter.accept(null));
   }

   @Test
   void dependencyWalkSkipsOnlyRealRecycleBinAssets() {
      XAsset root = asset("Finance/root");
      XAsset kept = asset("Recycle Binders/report");
      XAsset recycled = asset("Recycle Bin/abc");
      XAssetDependency dKept = new XAssetDependency(kept, root, 1);
      XAssetDependency dRecycled = new XAssetDependency(recycled, root, 1);
      when(root.getDependencies(any())).thenReturn(new XAssetDependency[] { dKept, dRecycled });

      List<XAssetDependency> list = new ArrayList<>();
      SUtil.getXAssetDependencies(root, list);

      assertEquals(List.of(dKept), list);
   }

   private static XAsset asset(String path) {
      XAsset asset = mock(XAsset.class);
      when(asset.getPath()).thenReturn(path);
      when(asset.getDependencies(any())).thenReturn(new XAssetDependency[0]);
      return asset;
   }
}
