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
package inetsoft.web.wiz;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.mv.MVManager;
import inetsoft.report.LibManagerProvider;
import inetsoft.sree.*;
import inetsoft.sree.RepletRegistryManager;
import inetsoft.sree.SreeEnv;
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
import inetsoft.uql.viewsheet.internal.WizUtil;
import inetsoft.util.IndexedStorage;
import inetsoft.util.Tool;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.web.portal.model.RepositoryEntryModelFactoryService;
import inetsoft.web.portal.controller.*;
import inetsoft.web.RecycleBin;
import inetsoft.web.admin.content.repository.*;
import inetsoft.web.admin.schedule.*;
import inetsoft.web.admin.schedule.model.LabeledAssetEntryModel;
import inetsoft.web.composer.AssetTreeService;
import inetsoft.web.composer.model.TreeNodeModel;
import inetsoft.web.portal.data.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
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
 * Bug #83628: every tree builder that lists the repository leaves the Wiz session working copies
 * out unless {@code wiz.session.copies.visible} is true. Each builder is driven with the four
 * session families next to entries that must stay visible: the components roots, a user folder
 * under them, a user folder whose name only resembles a session folder, and a "Wiz Sessions"
 * folder nested deeper. The builders keep their other collaborators mocked; their private methods
 * are reached by reflection, as ContentRepositoryTreeServiceTest does.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WizSessionCopyTreeVisibilityTest {
   private static final String PROPERTY = WizUtil.SESSION_COPIES_VISIBLE_PROPERTY;
   private static final String CHAT_VS = WizUtil.SESSION_VISUALIZATION_FOLDER;
   private static final String CHAT_WS = WizUtil.SESSION_WORKSHEET_FOLDER;
   private static final String VIZ_COMPONENTS =
      "visualization-components-b4f2e8c1-3a7d-4e9b-8c5f-1d6e0a3b7f2c";
   private static final String WS_COMPONENTS =
      "worksheet-components-e5c7a1b2-9f3d-4e8a-b6c0-2d4f8e1a5b9c";

   private Principal principal;

   @BeforeEach
   void setUp() {
      SreeEnv.remove(PROPERTY);
      principal = new SRPrincipal(new IdentityID("admin", "host-org"), new IdentityID[0],
                                  new String[0], "host-org", 1L);
   }

   @AfterEach
   void tearDown() {
      SreeEnv.remove(PROPERTY);
   }

   private static void setVisible(boolean visible) {
      SreeEnv.setProperty(PROPERTY, String.valueOf(visible));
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
      when(security.checkPermission(any(), any(ResourceType.class), anyString(), any(ResourceAction.class)))
         .thenReturn(true);
      return security;
   }

   /** Global worksheet tree: root -> chat worksheets, components (-> sessions, user), Sales. */
   private static Map<AssetEntry, List<AssetEntry>> worksheetMap() {
      Map<AssetEntry, List<AssetEntry>> map = new HashMap<>();
      map.put(wsFolder("/"), list(wsFolder(CHAT_WS), wsFolder(WS_COMPONENTS), wsFolder("Sales")));
      map.put(wsFolder(WS_COMPONENTS), list(
         wsFolder(WS_COMPONENTS + "/Wiz Sessions"), wsFolder(WS_COMPONENTS + "/UserFolder"),
         wsFolder(WS_COMPONENTS + "/Wiz Sessionsx")));
      return map;
   }

   // ------------------------------------------------------------------ Composer asset tree

   private AssetEntry[] removeHidden(AssetEntry[] entries, boolean shared) {
      AssetTreeService service = new AssetTreeService(
         mock(ViewsheetService.class), mock(AssetRepository.class), mock(XRepository.class),
         mock(SecurityEngine.class), null);
      return ReflectionTestUtils.invokeMethod(service, "removeHiddenSessionCopies", entries,
                                              shared);
   }

   private static AssetEntry[] composerChildren() {
      return new AssetEntry[] {
         repoFolder(CHAT_VS), wsFolder(CHAT_WS), repoFolder(VIZ_COMPONENTS),
         wsFolder(WS_COMPONENTS), repoFolder("Examples"),
         repoFolder(VIZ_COMPONENTS + "/Wiz Sessions"), wsFolder(WS_COMPONENTS + "/Wiz Sessions"),
         repoFolder(VIZ_COMPONENTS + "/UserFolder"), repoFolder(VIZ_COMPONENTS + "/Wiz Sessionsx"),
         repoFolder(VIZ_COMPONENTS + "/UserFolder/Wiz Sessions"),
         viewsheet(CHAT_VS + "/chat-1"), viewsheet(VIZ_COMPONENTS + "/UserFolder/saved-1")
      };
   }

   private static Set<String> paths(AssetEntry[] entries) {
      return Arrays.stream(entries).map(AssetEntry::getPath).collect(Collectors.toSet());
   }

   @Test
   void composerTreeHidesTheFourFamiliesByDefault() {
      Set<String> kept = paths(removeHidden(composerChildren(), false));
      assertFalse(kept.contains(CHAT_VS));
      assertFalse(kept.contains(CHAT_VS + "/chat-1"));
      assertFalse(kept.contains(CHAT_WS));
      assertFalse(kept.contains(VIZ_COMPONENTS + "/Wiz Sessions"));
      assertFalse(kept.contains(WS_COMPONENTS + "/Wiz Sessions"));
      assertTrue(kept.containsAll(Arrays.asList(
         "Examples", VIZ_COMPONENTS, WS_COMPONENTS, VIZ_COMPONENTS + "/UserFolder",
         VIZ_COMPONENTS + "/Wiz Sessionsx", VIZ_COMPONENTS + "/UserFolder/Wiz Sessions",
         VIZ_COMPONENTS + "/UserFolder/saved-1")));
   }

   @Test
   void composerSharedTreeKeepsTheVisualizationsSaveRoot() {
      Set<String> kept = paths(removeHidden(composerChildren(), true));
      assertTrue(kept.contains(CHAT_VS));
      assertFalse(kept.contains(CHAT_WS));
      assertFalse(kept.contains(VIZ_COMPONENTS + "/Wiz Sessions"));
   }

   @Test
   void composerTreeShowsEverythingWhenThePropertyIsOn() {
      setVisible(true);
      AssetEntry[] all = composerChildren();
      assertSame(all, removeHidden(all, false));
      assertEquals(all.length, removeHidden(all, true).length);
      assertNull(removeHidden(null, false));
   }

   // ------------------------------------------------------------------ EM repository tree

   private ContentRepositoryTreeService contentService(
      Map<AssetEntry, List<AssetEntry>> parents) throws Exception
   {
      ContentRepositoryTreeService service = spy(new ContentRepositoryTreeService(
         mock(SecurityProvider.class), mock(XRepository.class),
         mock(ResourcePermissionService.class), mock(RepletRegistryService.class),
         mock(ScheduleTaskFolderService.class), mock(MVManager.class),
         mock(SecurityEngine.class), mock(ScheduleManager.class),
         mock(DataSourceRegistry.class), mock(DashboardManager.class),
         mock(IndexedStorage.class), mock(DashboardRegistryManager.class),
         mock(LibManagerProvider.class), mock(RecycleBin.class),
         mock(RepletRegistryManager.class)));
      doReturn(parents).when(service).getParentAssetEntryMap();
      return service;
   }

   private static Map<AssetEntry, List<AssetEntry>> repositoryMap() {
      Map<AssetEntry, List<AssetEntry>> map = new HashMap<>(worksheetMap());
      AssetEntry chat = repoFolder(CHAT_VS);
      AssetEntry components = repoFolder(VIZ_COMPONENTS);
      AssetEntry session = repoFolder(VIZ_COMPONENTS + "/Wiz Sessions");
      AssetEntry user = repoFolder(VIZ_COMPONENTS + "/UserFolder");
      map.put(repoFolder("/"), list(chat, components, repoFolder("Examples")));
      map.put(chat, list(viewsheet(CHAT_VS + "/chat-1")));
      map.put(components, list(session, user, repoFolder(VIZ_COMPONENTS + "/Wiz Sessionsx")));
      map.put(session, list(viewsheet(VIZ_COMPONENTS + "/Wiz Sessions/s1")));
      map.put(user, list(repoFolder(VIZ_COMPONENTS + "/UserFolder/Wiz Sessions")));
      return map;
   }

   private static void collect(ContentRepositoryTreeNode node, Set<String> out) {
      out.add(node.path());

      for(ContentRepositoryTreeNode child : node.children()) {
         collect(child, out);
      }
   }

   private Set<String> contentTreePaths(Map<AssetEntry, List<AssetEntry>> map) throws Exception {
      ContentRepositoryTreeService service = contentService(map);
      @SuppressWarnings("unchecked")
      List<ContentRepositoryTreeNode> roots = (List<ContentRepositoryTreeNode>)
         ReflectionTestUtils.invokeMethod(service, "getAssetNodes", principal, null);
      Set<String> paths = new HashSet<>();
      roots.forEach(n -> collect(n, paths));
      return paths;
   }

   @Test
   void emRepositoryTreeHidesTheFourFamiliesAndTheWizChatsNode() throws Exception {
      Set<String> paths = contentTreePaths(repositoryMap());
      assertFalse(paths.contains(CHAT_VS), "Wiz Chats node and folder");
      assertFalse(paths.contains(CHAT_VS + "/chat-1"));
      assertFalse(paths.contains(CHAT_WS));
      assertFalse(paths.contains(VIZ_COMPONENTS + "/Wiz Sessions"));
      assertFalse(paths.contains(VIZ_COMPONENTS + "/Wiz Sessions/s1"));
      assertFalse(paths.contains(WS_COMPONENTS + "/Wiz Sessions"));
      assertTrue(paths.containsAll(Arrays.asList(
         "/", "Examples", VIZ_COMPONENTS, VIZ_COMPONENTS + "/UserFolder",
         VIZ_COMPONENTS + "/UserFolder/Wiz Sessions", VIZ_COMPONENTS + "/Wiz Sessionsx",
         WS_COMPONENTS, WS_COMPONENTS + "/UserFolder", "Sales")));
   }

   @Test
   void emRepositoryTreeShowsEverythingWhenThePropertyIsOn() throws Exception {
      setVisible(true);
      Set<String> paths = contentTreePaths(repositoryMap());
      assertTrue(paths.containsAll(Arrays.asList(
         CHAT_VS, CHAT_VS + "/chat-1", CHAT_WS, VIZ_COMPONENTS + "/Wiz Sessions",
         VIZ_COMPONENTS + "/Wiz Sessions/s1", WS_COMPONENTS + "/Wiz Sessions")));
   }

   @Test
   void emRepositoryTreeFilterLeavesTheSharedParentMapUntouched() throws Exception {
      // FileService.repairFolders rewrites stored folders from getParentAssetEntryMap(), so only
      // the tree builder may drop entries, never the map itself.
      Map<AssetEntry, List<AssetEntry>> map = repositoryMap();
      int rootChildren = map.get(repoFolder("/")).size();
      contentTreePaths(map);
      assertEquals(rootChildren, map.get(repoFolder("/")).size());
      assertTrue(map.containsKey(repoFolder(CHAT_VS)));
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
         mock(DataSourceRegistry.class));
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
   void portalDataTreeHidesTheWorksheetSessionFolders() throws Exception {
      Set<String> paths = portalTreePaths();
      assertFalse(paths.contains(CHAT_WS));
      assertFalse(paths.contains(WS_COMPONENTS + "/Wiz Sessions"));
      assertTrue(paths.containsAll(Arrays.asList(
         WS_COMPONENTS, WS_COMPONENTS + "/UserFolder", WS_COMPONENTS + "/Wiz Sessionsx", "Sales")));
   }

   @Test
   void portalDataTreeShowsThemWhenThePropertyIsOn() throws Exception {
      setVisible(true);
      Set<String> paths = portalTreePaths();
      assertTrue(paths.contains(CHAT_WS));
      assertTrue(paths.contains(WS_COMPONENTS + "/Wiz Sessions"));
   }

   // ------------------------------------------------------------------ Portal Data folder browser

   private Set<String> browserFolders(AssetEntry[] children) throws Exception {
      AssetRepository repository = mock(AssetRepository.class);
      when(repository.getEntries(any(AssetEntry.class), any(), any(ResourceAction.class), any()))
         .thenAnswer(inv -> {
            AssetEntry parent = inv.getArgument(0);
            return "/".equals(parent.getPath()) ? children : new AssetEntry[0];
         });
      DataSetService service = new DataSetService(
         mock(SecurityProvider.class), mock(SecurityEngine.class), repository,
         mock(DataSetSearchService.class), mock(RecycleBin.class), mock(DependencyHandler.class),
         mock(RenameTransformHandler.class));
      PortalDataBrowserModel model =
         service.getDataBrowser("/", AssetRepository.GLOBAL_SCOPE, null, principal);
      return model.folders().stream().map(f -> f.path()).collect(Collectors.toSet());
   }

   @Test
   void portalDataBrowserHidesTheWorksheetSessionFolders() throws Exception {
      AssetEntry[] children = { wsFolder(CHAT_WS), wsFolder(WS_COMPONENTS), wsFolder("Sales"),
                                wsFolder("Wiz Sessions") };
      Set<String> folders = browserFolders(children);
      assertFalse(folders.contains(CHAT_WS));
      assertTrue(folders.containsAll(Arrays.asList(WS_COMPONENTS, "Sales", "Wiz Sessions")));

      setVisible(true);
      assertTrue(browserFolders(children).contains(CHAT_WS));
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

   private static RepositoryEntry[] repositoryEntries() {
      return new RepositoryEntry[] {
         new RepletFolderEntry(CHAT_VS, null),
         new ViewsheetEntry(CHAT_VS + "/chat-1", null),
         new RepletFolderEntry(VIZ_COMPONENTS + "/Wiz Sessions", null),
         new ViewsheetEntry(VIZ_COMPONENTS + "/Wiz Sessions/s1", null)
      };
   }

   private static RepositoryEntry[] keptRepositoryEntries() {
      return new RepositoryEntry[] {
         new RepletFolderEntry("Examples", null),
         new RepletFolderEntry(VIZ_COMPONENTS, null),
         new RepletFolderEntry(VIZ_COMPONENTS + "/UserFolder", null),
         new RepletFolderEntry(VIZ_COMPONENTS + "/Wiz Sessionsx", null),
         new RepletFolderEntry(VIZ_COMPONENTS + "/UserFolder/Wiz Sessions", null),
         new ViewsheetEntry(VIZ_COMPONENTS + "/UserFolder/saved-1", null),
         // a user's own My Dashboards entry is never a session copy
         new RepletFolderEntry(Tool.MY_DASHBOARD + "/" + CHAT_VS, null)
      };
   }

   @Test
   void portalDashboardsTreeAndSearchHideTheViewsheetSessionFamilies() {
      for(RepositoryEntry entry : repositoryEntries()) {
         assertFalse(portalRepositoryVisible(entry), entry.getPath());
         assertTrue(portalSearchHidden(entry), entry.getPath());
      }

      for(RepositoryEntry entry : keptRepositoryEntries()) {
         assertTrue(portalRepositoryVisible(entry), entry.getPath());
         assertFalse(portalSearchHidden(entry), entry.getPath());
      }
   }

   @Test
   void portalDashboardsTreeAndSearchShowThemWhenThePropertyIsOn() {
      setVisible(true);

      for(RepositoryEntry entry : repositoryEntries()) {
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
   void scheduleBatchWorksheetPickerHidesTheWorksheetSessionFolders() throws Exception {
      Set<String> off = pickerPaths();
      assertFalse(off.contains(CHAT_WS));
      assertFalse(off.contains(WS_COMPONENTS + "/Wiz Sessions"));
      assertTrue(off.containsAll(Arrays.asList(
         WS_COMPONENTS, WS_COMPONENTS + "/UserFolder", "Sales")));

      setVisible(true);
      Set<String> on = pickerPaths();
      assertTrue(on.contains(CHAT_WS));
      assertTrue(on.contains(WS_COMPONENTS + "/Wiz Sessions"));
   }

   @Test
   void scheduleViewsheetTreeKeysSkipTheViewsheetSessionFamilies() {
      ScheduleTaskActionService service = new ScheduleTaskActionService(
         mock(ScheduleManager.class), mock(ScheduleService.class), mock(ViewsheetService.class),
         mock(SecurityEngine.class), mock(IndexedStorage.class), mock(RepletRegistryManager.class),
         mock(AssetRepository.class));
      String[] hidden = {
         repoFolder(CHAT_VS).toIdentifier(),
         viewsheet(CHAT_VS + "/chat-1").toIdentifier(),
         viewsheet(VIZ_COMPONENTS + "/Wiz Sessions/s1").toIdentifier()
      };
      String[] shown = {
         viewsheet("Examples/dash").toIdentifier(),
         viewsheet(VIZ_COMPONENTS + "/UserFolder/saved-1").toIdentifier(),
         repoFolder(VIZ_COMPONENTS).toIdentifier()
      };

      for(String key : hidden) {
         assertFalse(isViewsheetTreeEntry(service, key), key);
      }

      for(String key : shown) {
         assertTrue(isViewsheetTreeEntry(service, key), key);
      }

      setVisible(true);

      for(String key : hidden) {
         assertTrue(isViewsheetTreeEntry(service, key), key);
      }
   }

   private static boolean isViewsheetTreeEntry(ScheduleTaskActionService service, String key) {
      return Boolean.TRUE.equals(
         ReflectionTestUtils.invokeMethod(service, "isViewsheetTreeEntry", key));
   }
}
