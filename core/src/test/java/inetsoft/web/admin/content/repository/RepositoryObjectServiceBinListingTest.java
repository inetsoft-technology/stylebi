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
package inetsoft.web.admin.content.repository;

import inetsoft.sree.RepletRegistryManager;
import inetsoft.sree.RepositoryEntry;
import inetsoft.sree.security.*;
import inetsoft.sree.web.dashboard.DashboardRegistry;
import inetsoft.sree.web.dashboard.DashboardRegistryManager;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.web.RecycleBin;
import inetsoft.web.RecycleUtils;
import inetsoft.web.admin.content.repository.model.TreeNodeInfo;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85781, deleting N rows from the Recycle Bin listed (and permission-checked) the whole bin
 * once per row. It must be listed once per request, and the type each row is deleted as must stay
 * what a listing per row would give.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RepositoryObjectServiceBinListingTest {
   private MockedStatic<AssetUtil> assetUtil;
   private RepositoryObjectService service;
   private RepositoryDashboardService dashboards;
   private final Principal principal =
      new SRPrincipal(new IdentityID("admin", Organization.getDefaultOrganizationID()),
                      new IdentityID[0], new String[0],
                      Organization.getDefaultOrganizationID(), 1L);
   // the sheets stored in the bin, by identifier
   private final Map<String, AssetEntry> bin = new LinkedHashMap<>();
   private final List<AssetEntry.Type> removed = new ArrayList<>();
   private int listings;
   private boolean failNextListing;

   @BeforeEach
   void setUp() throws Exception {
      SecurityEngine engine = mock(SecurityEngine.class);
      when(engine.checkPermission(any(), any(ResourceType.class), anyString(), any()))
         .thenReturn(true);
      DashboardRegistryManager dashboardRegistries = mock(DashboardRegistryManager.class);
      when(dashboardRegistries.getRegistry(any(IdentityID.class)))
         .thenReturn(mock(DashboardRegistry.class));
      AssetRepository repository = mock(AssetRepository.class);
      when(repository.getEntries(any(AssetEntry.class), any(), any(), any())).thenAnswer(inv -> {
         listings++;

         if(failNextListing) {
            // the engine logs a failed listing and returns no entries
            failNextListing = false;
            return new AssetEntry[0];
         }

         return bin.values().toArray(new AssetEntry[0]);
      });
      when(repository.checkPermission(any(), any(ResourceType.class), anyString(), any()))
         .thenReturn(true);
      doAnswer(inv -> {
         AssetEntry entry = inv.getArgument(0);
         removed.add(entry.getType());
         bin.remove(entry.toIdentifier());
         return null;
      }).when(repository).removeSheet(any(), any(), anyBoolean());
      assetUtil = mockStatic(AssetUtil.class, CALLS_REAL_METHODS);
      assetUtil.when(() -> AssetUtil.getAssetRepository(false)).thenReturn(repository);

      ContentRepositoryTreeService tree = mock(ContentRepositoryTreeService.class);
      when(tree.getAssetScope(anyString())).thenReturn(AssetRepository.GLOBAL_SCOPE);
      when(tree.getUnscopedPath(anyString())).thenAnswer(inv -> inv.getArgument(0));
      ResourcePermissionService permissions = mock(ResourcePermissionService.class);
      when(permissions.getRepositoryResourceType(anyInt(), anyString()))
         .thenReturn(new Resource(ResourceType.REPORT, "x"));
      dashboards = mock(RepositoryDashboardService.class);
      SecurityProvider security = mock(SecurityProvider.class);
      when(security.checkPermission(any(), any(ResourceType.class), anyString(), any()))
         .thenReturn(true);
      service = new RepositoryObjectService(
         new RepletRegistryService(engine, null, null, null, null), tree,
         security, permissions, null, dashboards, null, null, null,
         mock(RecycleBin.class), null, null, mock(RepletRegistryManager.class), dashboardRegistries);
   }

   @AfterEach
   void tearDown() {
      assetUtil.close();
   }

   @Test
   void manyRowsListTheBinOnce() {
      TreeNodeInfo[] nodes = new TreeNodeInfo[20];

      for(int i = 0; i < nodes.length; i++) {
         nodes[i] = store("vs" + i, AssetEntry.Type.VIEWSHEET);
      }

      service.deleteNodes(nodes, principal, true, true);

      assertEquals(1, listings);
      assertEquals(Collections.nCopies(20, AssetEntry.Type.VIEWSHEET), removed);
      assertTrue(bin.isEmpty());
   }

   @Test
   void snapshotAndRepeatedRowsAreTypedAsWithAListingPerRow() {
      TreeNodeInfo sheet = store("vs", AssetEntry.Type.VIEWSHEET);
      TreeNodeInfo snapshot = store("snap", AssetEntry.Type.VIEWSHEET_SNAPSHOT);

      service.deleteNodes(new TreeNodeInfo[] { sheet, snapshot, sheet }, principal, true, true);

      // the repeated row no longer exists, so it is not found as a viewsheet again
      assertEquals(List.of(AssetEntry.Type.VIEWSHEET, AssetEntry.Type.VIEWSHEET_SNAPSHOT,
                           AssetEntry.Type.VIEWSHEET_SNAPSHOT), removed);
   }

   @Test
   void rowAfterADeleteOfSomethingElseIsListedAgain() throws Exception {
      TreeNodeInfo first = store("vs1", AssetEntry.Type.VIEWSHEET);
      TreeNodeInfo second = store("vs2", AssetEntry.Type.VIEWSHEET);
      // stands for a folder delete that takes the second sheet with it
      doAnswer(inv -> {
         bin.clear();
         return null;
      }).when(dashboards).delete(anyString(), any(), any());
      TreeNodeInfo other = TreeNodeInfo.builder().label("d").path("d")
         .type(RepositoryEntry.DASHBOARD).build();

      service.deleteNodes(new TreeNodeInfo[] { first, other, second }, principal, true, true);

      assertEquals(2, listings);
      assertEquals(List.of(AssetEntry.Type.VIEWSHEET, AssetEntry.Type.VIEWSHEET_SNAPSHOT), removed);
   }

   @Test
   void failedListingIsNotKeptForTheFollowingRows() {
      TreeNodeInfo first = store("vs1", AssetEntry.Type.VIEWSHEET);
      TreeNodeInfo second = store("vs2", AssetEntry.Type.VIEWSHEET);
      TreeNodeInfo third = store("vs3", AssetEntry.Type.VIEWSHEET);
      failNextListing = true;

      service.deleteNodes(new TreeNodeInfo[] { first, second, third }, principal, true, true);

      assertEquals(2, listings);
      assertEquals(List.of(AssetEntry.Type.VIEWSHEET_SNAPSHOT, AssetEntry.Type.VIEWSHEET,
                           AssetEntry.Type.VIEWSHEET), removed);
   }

   private TreeNodeInfo store(String name, AssetEntry.Type type) {
      String path = RecycleUtils.RECYCLE_BIN_FOLDER + "/" + name;
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, type, path, null);
      bin.put(entry.toIdentifier(), entry);
      return TreeNodeInfo.builder().label(name).path(path)
         .type(RepositoryEntry.VIEWSHEET).build();
   }
}
