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
package inetsoft.web;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.mv.MVManager;
import inetsoft.report.LibManagerProvider;
import inetsoft.sree.*;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.security.*;
import inetsoft.sree.web.dashboard.DashboardManager;
import inetsoft.sree.web.dashboard.DashboardRegistryManager;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.sync.RenameTransformHandler;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.util.IndexedStorage;
import inetsoft.web.admin.content.repository.*;
import inetsoft.web.admin.schedule.*;
import inetsoft.web.admin.schedule.model.LabeledAssetEntryModel;
import inetsoft.web.composer.AssetTreeService;
import inetsoft.web.composer.model.LoadAssetTreeNodesEvent;
import inetsoft.web.composer.model.LoadAssetTreeNodesValidator;
import inetsoft.web.composer.model.TreeNodeModel;
import inetsoft.web.portal.controller.RepositoryTreeController;
import inetsoft.web.portal.controller.RepositoryTreeSearchController;
import inetsoft.web.portal.controller.RepositoryTreeService;
import inetsoft.web.portal.data.*;
import inetsoft.web.portal.model.RepositoryEntryModelFactoryService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.Principal;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Every tree builder that lists the repository asks {@link ManagedFolderPolicy} whether to leave
 * an entry out as a hidden working copy. The policy bean of this test hides the
 * {@value #COPIES} folder and, unless the request lists shared assets, the {@value #SAVE_ROOT}
 * folder, each with everything inside. While it is not hiding it answers with the community
 * default, and every builder then lists every entry, as it does without the check. The builders
 * keep their other collaborators mocked; their private methods are reached by reflection.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  ManagedFolderPolicyWorkingCopyFilterTest.PolicyConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ManagedFolderPolicyWorkingCopyFilterTest {
   private static final String COPIES = "Working Copies";
   private static final String SAVE_ROOT = "Shared Copies";

   @Configuration
   static class PolicyConfiguration {
      @Bean
      HidingPolicy managedFolderPolicy() {
         return new HidingPolicy();
      }
   }

   static class HidingPolicy extends DefaultManagedFolderPolicy {
      @Override
      public boolean isHiddenWorkingCopy(AssetEntry entry, boolean shared) {
         if(!hiding) {
            return super.isHiddenWorkingCopy(entry, shared);
         }

         return entry != null && entry.getScope() == AssetRepository.GLOBAL_SCOPE &&
            (isUnder(entry.getPath(), COPIES) || !shared && isUnder(entry.getPath(), SAVE_ROOT));
      }

      @Override
      public boolean isHiddenWorkingCopyPath(String path) {
         if(!hiding) {
            return super.isHiddenWorkingCopyPath(path);
         }

         return isUnder(path, COPIES) || isUnder(path, SAVE_ROOT);
      }

      private static boolean isUnder(String path, String folder) {
         return path != null && (path.equals(folder) || path.startsWith(folder + "/"));
      }

      private volatile boolean hiding;
   }

   @Autowired
   private HidingPolicy policy;
   private Principal principal;

   @BeforeEach
   void setUp() {
      policy.hiding = false;
      principal = new SRPrincipal(new IdentityID("admin", "host-org"), new IdentityID[0],
                                  new String[0], "host-org", 1L);
   }

   @AfterEach
   void tearDown() {
      policy.hiding = false;
   }

   private void hide() {
      policy.hiding = true;
   }

   @Test
   void theBuildersUseThePolicyBean() {
      assertSame(policy, ManagedFolderPolicy.get());
   }

   private static AssetEntry repoFolder(String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER,
                            path, null);
   }

   private static AssetEntry wsFolder(String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER, path, null);
   }

   private static AssetEntry viewsheet(String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, path, null);
   }

   private static List<AssetEntry> list(AssetEntry... entries) {
      return new ArrayList<>(Arrays.asList(entries));
   }

   private static SecurityEngine allowAll() throws Exception {
      SecurityEngine security = mock(SecurityEngine.class);
      when(security.checkPermission(any(), any(ResourceType.class), anyString(),
                                    any(ResourceAction.class)))
         .thenReturn(true);
      return security;
   }

   /** Global worksheet tree: root -> copies (-> one), Sales (-> copies, Region), save root. */
   private static Map<AssetEntry, List<AssetEntry>> worksheetMap() {
      Map<AssetEntry, List<AssetEntry>> map = new HashMap<>();
      map.put(wsFolder("/"), list(wsFolder(COPIES), wsFolder("Sales"), wsFolder(SAVE_ROOT)));
      map.put(wsFolder(COPIES), list(wsFolder(COPIES + "/one")));
      map.put(wsFolder("Sales"), list(wsFolder("Sales/" + COPIES), wsFolder("Sales/Region")));
      return map;
   }

   // ------------------------------------------------------------------ Composer asset tree

   private AssetTreeService assetTreeService(AssetRepository repository) {
      return new AssetTreeService(
         mock(ViewsheetService.class), repository, mock(XRepository.class),
         mock(SecurityEngine.class), mock(QueryManagerService.class));
   }

   private AssetEntry[] removeHidden(AssetEntry[] entries, boolean shared) {
      return ReflectionTestUtils.invokeMethod(assetTreeService(mock(AssetRepository.class)),
                                              "removeHiddenWorkingCopies", entries, shared);
   }

   private static AssetEntry[] composerChildren() {
      return new AssetEntry[] {
         repoFolder(COPIES), viewsheet(COPIES + "/one"), repoFolder(SAVE_ROOT),
         viewsheet(SAVE_ROOT + "/two"), repoFolder("Examples"), repoFolder("Examples/" + COPIES),
         repoFolder(COPIES + "x"), viewsheet("Examples/dash")
      };
   }

   private static Set<String> paths(AssetEntry[] entries) {
      return Arrays.stream(entries).map(AssetEntry::getPath).collect(Collectors.toSet());
   }

   @Test
   void composerTreeListsEverythingWithTheDefault() {
      AssetEntry[] all = composerChildren();
      assertSame(all, removeHidden(all, false));
      assertSame(all, removeHidden(all, true));
      assertNull(removeHidden(null, false));
   }

   @Test
   void composerTreeDropsWhatThePolicyHides() {
      hide();
      Set<String> kept = paths(removeHidden(composerChildren(), false));
      assertEquals(Set.of("Examples", "Examples/" + COPIES, COPIES + "x", "Examples/dash"), kept);

      Set<String> shared = paths(removeHidden(composerChildren(), true));
      assertEquals(Set.of(SAVE_ROOT, SAVE_ROOT + "/two", "Examples", "Examples/" + COPIES,
                          COPIES + "x", "Examples/dash"), shared);
      assertNull(removeHidden(null, false));
   }

   private Set<String> expandFolder() throws Exception {
      AssetRepository repository = mock(AssetRepository.class);
      when(repository.getEntries(any(), any(), any(), any())).thenAnswer(inv -> {
         AssetEntry parent = inv.getArgument(0);
         return "Sales".equals(parent.getPath()) ? new AssetEntry[] {
            wsFolder("Sales/Region"), wsFolder(COPIES), wsFolder(SAVE_ROOT) } : new AssetEntry[0];
      });
      LoadAssetTreeNodesEvent event = LoadAssetTreeNodesEvent.builder()
         .targetEntry(wsFolder("Sales")).publish(true).build();

      // converting the nodes asks the MV manager singleton whether a folder is materialized
      try(MockedStatic<MVManager> manager = mockStatic(MVManager.class)) {
         manager.when(MVManager::getManager).thenReturn(mock(MVManager.class));
         LoadAssetTreeNodesValidator result = ReflectionTestUtils.invokeMethod(
            assetTreeService(repository), "getNodes0", false, false, true, false, false, false,
            false, false, false, false, false, event, principal, true, false, true);
         return result.treeNodeModel().children().stream()
            .map(TreeNodeModel::data).map(d -> ((AssetEntry) d).getPath())
            .collect(Collectors.toSet());
      }
   }

   @Test
   void composerTreeExpansionPassesTheChildrenThroughThePolicy() throws Exception {
      assertEquals(Set.of("Sales/Region", COPIES, SAVE_ROOT), expandFolder());

      hide();
      assertEquals(Set.of("Sales/Region"), expandFolder());
   }

   // ------------------------------------------------------------------ EM repository tree

   private static Map<AssetEntry, List<AssetEntry>> repositoryMap() {
      Map<AssetEntry, List<AssetEntry>> map = new HashMap<>(worksheetMap());
      AssetEntry copies = repoFolder(COPIES);
      AssetEntry examples = repoFolder("Examples");
      map.put(repoFolder("/"), list(copies, examples));
      map.put(copies, list(viewsheet(COPIES + "/one")));
      map.put(examples, list(repoFolder("Examples/" + COPIES), viewsheet("Examples/dash")));
      return map;
   }

   private static void collect(ContentRepositoryTreeNode node, Set<String> out) {
      out.add(node.path());

      for(ContentRepositoryTreeNode child : node.children()) {
         collect(child, out);
      }
   }

   private Set<String> contentTreePaths(Map<AssetEntry, List<AssetEntry>> map) throws Exception {
      ContentRepositoryTreeService service = spy(new ContentRepositoryTreeService(
         mock(SecurityProvider.class), mock(XRepository.class),
         mock(ResourcePermissionService.class), mock(RepletRegistryService.class),
         mock(ScheduleTaskFolderService.class), mock(MVManager.class),
         mock(SecurityEngine.class), mock(ScheduleManager.class),
         mock(DataSourceRegistry.class), mock(DashboardManager.class),
         mock(IndexedStorage.class), mock(DashboardRegistryManager.class),
         mock(LibManagerProvider.class), mock(RecycleBin.class),
         mock(RepletRegistryManager.class)));
      doReturn(map).when(service).getParentAssetEntryMap();
      @SuppressWarnings("unchecked")
      List<ContentRepositoryTreeNode> roots = (List<ContentRepositoryTreeNode>)
         ReflectionTestUtils.invokeMethod(service, "getAssetNodes", principal, null);
      Set<String> paths = new HashSet<>();
      roots.forEach(n -> collect(n, paths));
      return paths;
   }

   @Test
   void emRepositoryTreeDropsWhatThePolicyHides() throws Exception {
      Set<String> all = contentTreePaths(repositoryMap());
      assertTrue(all.containsAll(Arrays.asList(
         COPIES, COPIES + "/one", "Examples/" + COPIES, "Sales/" + COPIES, SAVE_ROOT)), all.toString());

      hide();
      Map<AssetEntry, List<AssetEntry>> map = repositoryMap();
      int rootChildren = map.get(repoFolder("/")).size();
      Set<String> paths = contentTreePaths(map);
      assertFalse(paths.contains(COPIES));
      assertFalse(paths.contains(COPIES + "/one"));
      assertFalse(paths.contains(SAVE_ROOT));
      assertTrue(paths.containsAll(Arrays.asList(
         "/", "Examples", "Examples/" + COPIES, "Examples/dash", "Sales", "Sales/" + COPIES,
         "Sales/Region")), paths.toString());
      // only the tree builder drops entries, never the shared parent map
      assertEquals(rootChildren, map.get(repoFolder("/")).size());
   }

   // ------------------------------------------------------------------ Portal Data tree

   private static void collectData(List<TreeNodeModel> nodes, Set<String> out) {
      for(TreeNodeModel node : nodes) {
         out.add(((AssetEntry) node.data()).getPath());
         collectData(node.children(), out);
      }
   }

   private Set<String> portalTreePaths() throws Exception {
      DatasourcesTreeService service = new DatasourcesTreeService(
         allowAll(), mock(ContentRepositoryTreeService.class), mock(AssetRepository.class),
         mock(DataSourceRegistry.class), mock(DataSetSearchService.class));
      Set<String> out = new HashSet<>();

      // the builder asks the MV manager singleton whether a folder is materialized
      try(MockedStatic<MVManager> manager = mockStatic(MVManager.class)) {
         manager.when(MVManager::getManager).thenReturn(mock(MVManager.class));
         @SuppressWarnings("unchecked")
         List<TreeNodeModel> nodes = (List<TreeNodeModel>) ReflectionTestUtils.invokeMethod(
            service, "getGlobalDataSetChildren", wsFolder("/"), worksheetMap(), principal);
         collectData(nodes, out);
      }

      return out;
   }

   @Test
   void portalDataTreeDropsWhatThePolicyHides() throws Exception {
      assertEquals(Set.of(COPIES, COPIES + "/one", "Sales", "Sales/" + COPIES, "Sales/Region",
                          SAVE_ROOT), portalTreePaths());

      hide();
      assertEquals(Set.of("Sales", "Sales/" + COPIES, "Sales/Region"), portalTreePaths());
   }

   // ------------------------------------------------------------------ Portal Data folder browser

   private DataSetService dataSetService(AssetEntry[] children) throws Exception {
      AssetRepository repository = mock(AssetRepository.class);
      when(repository.getEntries(any(AssetEntry.class), any(), any(ResourceAction.class), any()))
         .thenAnswer(inv -> {
            AssetEntry parent = inv.getArgument(0);
            return "/".equals(parent.getPath()) || "Parent".equals(parent.getPath()) ?
               children : new AssetEntry[0];
         });
      return new DataSetService(
         mock(SecurityProvider.class), mock(SecurityEngine.class), repository,
         mock(DataSetSearchService.class), mock(RecycleBin.class), mock(DependencyHandler.class),
         mock(RenameTransformHandler.class));
   }

   private Set<String> browserFolders(AssetEntry[] children) throws Exception {
      PortalDataBrowserModel model = dataSetService(children)
         .getDataBrowser("/", AssetRepository.GLOBAL_SCOPE, null, principal);
      return model.folders().stream().map(f -> f.path()).collect(Collectors.toSet());
   }

   @Test
   void portalDataBrowserDropsWhatThePolicyHides() throws Exception {
      AssetEntry[] children = { wsFolder(COPIES), wsFolder("Sales"), wsFolder(COPIES + "x") };
      assertTrue(browserFolders(children).containsAll(
         Arrays.asList(COPIES, "Sales", COPIES + "x")));

      hide();
      Set<String> folders = browserFolders(children);
      assertFalse(folders.contains(COPIES));
      assertTrue(folders.containsAll(Arrays.asList("Sales", COPIES + "x")));
   }

   private boolean hasSubFolder(AssetEntry[] children, String... movingFolders) throws Exception {
      return Boolean.TRUE.equals(ReflectionTestUtils.invokeMethod(
         dataSetService(children), "hasSubDataSetFolder", wsFolder("Parent"), movingFolders,
         principal));
   }

   @Test
   void portalDataBrowserSubFolderCheckSkipsWhatThePolicyHides() throws Exception {
      AssetEntry[] children = { wsFolder(COPIES), wsFolder("Parent/Moving") };
      assertTrue(hasSubFolder(children, "Parent/Moving"));

      hide();
      assertFalse(hasSubFolder(children, "Parent/Moving"));
   }

   // ------------------------------------------------------------------ Portal Dashboards tree

   private boolean portalRepositoryVisible(RepositoryEntry entry) {
      RepositoryTreeController controller = new RepositoryTreeController(
         mock(AnalyticRepository.class), mock(RepositoryEntryModelFactoryService.class),
         mock(RepositoryTreeService.class), mock(ScheduleManager.class), mock(RecycleBin.class),
         mock(RepletRegistryManager.class));
      return Boolean.TRUE.equals(ReflectionTestUtils.invokeMethod(
         controller, "isVisible", entry, true, false, false, false, true, principal));
   }

   private boolean portalSearchHidden(RepositoryEntry entry) {
      RepositoryTreeSearchController controller = new RepositoryTreeSearchController(
         mock(AnalyticRepository.class), mock(RepositoryTreeService.class),
         mock(RepositoryEntryModelFactoryService.class), mock(PortalThemesManager.class),
         mock(RepletRegistryManager.class));
      return Boolean.TRUE.equals(ReflectionTestUtils.invokeMethod(
         controller, "isHiddenEntry", entry, false, principal));
   }

   private static RepositoryEntry[] hiddenRepositoryEntries() {
      return new RepositoryEntry[] {
         new RepletFolderEntry(COPIES, null),
         new ViewsheetEntry(COPIES + "/one", null),
         new RepletFolderEntry(SAVE_ROOT, null)
      };
   }

   private static RepositoryEntry[] keptRepositoryEntries() {
      return new RepositoryEntry[] {
         new RepletFolderEntry("Examples", null),
         new RepletFolderEntry("Examples/" + COPIES, null),
         new ViewsheetEntry("Examples/dash", null),
         // a user's own My Dashboards entry is never asked about
         new RepletFolderEntry(inetsoft.util.Tool.MY_DASHBOARD + "/" + COPIES, null)
      };
   }

   @Test
   void portalDashboardsTreeAndSearchDropWhatThePolicyHides() {
      for(RepositoryEntry entry : hiddenRepositoryEntries()) {
         assertTrue(portalRepositoryVisible(entry), entry.getPath());
         assertFalse(portalSearchHidden(entry), entry.getPath());
      }

      hide();

      for(RepositoryEntry entry : hiddenRepositoryEntries()) {
         assertFalse(portalRepositoryVisible(entry), entry.getPath());
         assertTrue(portalSearchHidden(entry), entry.getPath());
      }

      for(RepositoryEntry entry : keptRepositoryEntries()) {
         assertTrue(portalRepositoryVisible(entry), entry.getPath());
         assertFalse(portalSearchHidden(entry), entry.getPath());
      }
   }

   // ------------------------------------------------------------------ EM schedule pickers

   private Set<String> pickerPaths() throws Exception {
      EMScheduleBatchActionController controller = new EMScheduleBatchActionController(
         mock(AssetRepository.class), mock(ScheduleService.class), mock(ScheduleManager.class),
         mock(ContentRepositoryTreeService.class), allowAll(), mock(ViewsheetService.class),
         mock(ScheduleTaskActionServiceProxy.class), mock(EMScheduleTaskActionServiceProxy.class));
      @SuppressWarnings("unchecked")
      List<LabeledAssetEntryModel> models = (List<LabeledAssetEntryModel>)
         ReflectionTestUtils.invokeMethod(controller, "getWorksheetChildren", wsFolder("/"),
                                          worksheetMap(), principal, null);
      Set<String> out = new HashSet<>();
      collectLabeled(models, out);
      return out;
   }

   private static void collectLabeled(List<LabeledAssetEntryModel> models, Set<String> out) {
      for(LabeledAssetEntryModel model : models) {
         out.add(model.entry().getPath());
         collectLabeled(model.children(), out);
      }
   }

   @Test
   void scheduleBatchWorksheetPickerDropsWhatThePolicyHides() throws Exception {
      assertEquals(Set.of(COPIES, COPIES + "/one", "Sales", "Sales/" + COPIES, "Sales/Region",
                          SAVE_ROOT), pickerPaths());

      hide();
      assertEquals(Set.of("Sales", "Sales/" + COPIES, "Sales/Region"), pickerPaths());
   }

   private static boolean isViewsheetTreeEntry(String key) {
      ScheduleTaskActionService service = new ScheduleTaskActionService(
         mock(ScheduleManager.class), mock(ScheduleService.class), mock(ViewsheetService.class),
         mock(SecurityEngine.class), mock(IndexedStorage.class), mock(RepletRegistryManager.class),
         mock(AssetRepository.class));
      return Boolean.TRUE.equals(
         ReflectionTestUtils.invokeMethod(service, "isViewsheetTreeEntry", key));
   }

   @Test
   void scheduleViewsheetTreeKeysSkipWhatThePolicyHides() {
      String[] hidden = {
         repoFolder(COPIES).toIdentifier(), viewsheet(COPIES + "/one").toIdentifier(),
         repoFolder(SAVE_ROOT).toIdentifier()
      };
      String[] shown = {
         viewsheet("Examples/dash").toIdentifier(), repoFolder("Examples/" + COPIES).toIdentifier()
      };

      for(String key : hidden) {
         assertTrue(isViewsheetTreeEntry(key), key);
      }

      hide();

      for(String key : hidden) {
         assertFalse(isViewsheetTreeEntry(key), key);
      }

      for(String key : shown) {
         assertTrue(isViewsheetTreeEntry(key), key);
      }
   }
}
