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
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.util.IndexedStorage;
import inetsoft.web.admin.content.repository.*;
import inetsoft.web.admin.schedule.*;
import inetsoft.web.admin.schedule.model.LabeledAssetEntryModel;
import inetsoft.analytic.composition.ViewsheetService;
import org.mockito.MockedStatic;
import inetsoft.web.portal.controller.RepositoryTreeSearchController;
import inetsoft.web.composer.model.TreeNodeModel;
import inetsoft.web.portal.controller.RepositoryTreeService;
import inetsoft.web.portal.data.DataSetSearchService;
import inetsoft.web.portal.data.DatasourcesTreeService;
import inetsoft.web.portal.model.RepositoryEntryModel;
import inetsoft.web.portal.model.RepositoryEntryModelFactoryService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * The repository trees (EM content repository tree, portal repository tree and portal repository
 * search) show the label that {@link ManagedFolderPolicy#getFolderLabel(String)} gives a folder,
 * for the repository folder and for the worksheet folder, while the path of the node is
 * unchanged. Only the exact path of a managed folder is relabelled.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  ManagedFolderLabelTest.PolicyConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ManagedFolderLabelTest {
   private static final String MANAGED = "managed-components-1234";
   private static final String LABEL = "Managed Components";

   @Configuration
   static class PolicyConfiguration {
      @Bean
      LabelPolicy managedFolderPolicy() {
         return new LabelPolicy();
      }
   }

   static class LabelPolicy extends DefaultManagedFolderPolicy {
      @Override
      public String getFolderLabel(String path) {
         return labelling && MANAGED.equals(path) ? LABEL : null;
      }

      private volatile boolean labelling;
   }

   @Autowired
   private LabelPolicy policy;
   private Principal principal;

   @BeforeEach
   void setUp() {
      policy.labelling = true;
      principal = new SRPrincipal(new IdentityID("admin", "host-org"), new IdentityID[0],
                                  new String[0], "host-org", 1L);
   }

   @AfterEach
   void tearDown() {
      policy.labelling = false;
   }

   private static AssetEntry repoFolder(String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER,
                            path, null);
   }

   private static AssetEntry wsFolder(String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER, path, null);
   }

   private Map<String, String> emLabels(AssetEntry root, AssetEntry... children) throws Exception {
      ContentRepositoryTreeService service = spy(new ContentRepositoryTreeService(
         mock(SecurityProvider.class), mock(XRepository.class),
         mock(ResourcePermissionService.class), mock(RepletRegistryService.class),
         mock(ScheduleTaskFolderService.class), mock(MVManager.class),
         mock(SecurityEngine.class), mock(ScheduleManager.class),
         mock(DataSourceRegistry.class), mock(DashboardManager.class),
         mock(IndexedStorage.class), mock(DashboardRegistryManager.class),
         mock(LibManagerProvider.class), mock(RecycleBin.class),
         mock(RepletRegistryManager.class)));
      Map<AssetEntry, List<AssetEntry>> map = new HashMap<>();
      map.put(root, new ArrayList<>(Arrays.asList(children)));
      doReturn(map).when(service).getParentAssetEntryMap();
      @SuppressWarnings("unchecked")
      List<ContentRepositoryTreeNode> roots = (List<ContentRepositoryTreeNode>)
         ReflectionTestUtils.invokeMethod(service, "getAssetNodes", principal, null);
      Map<String, String> labels = new HashMap<>();
      roots.forEach(n -> collect(n, labels));
      return labels;
   }

   private static void collect(ContentRepositoryTreeNode node, Map<String, String> out) {
      out.put(node.path(), node.label());
      node.children().forEach(c -> collect(c, out));
   }

   @Test
   void emTreeLabelsTheManagedRepositoryFolderAndKeepsItsPath() throws Exception {
      Map<String, String> labels = emLabels(
         repoFolder("/"), repoFolder(MANAGED), repoFolder(MANAGED + "/chat"),
         repoFolder(MANAGED + "x"));
      assertEquals(LABEL, labels.get(MANAGED));
      assertEquals("chat", labels.get(MANAGED + "/chat"));
      assertEquals(MANAGED + "x", labels.get(MANAGED + "x"));
   }

   @Test
   void emTreeLabelsTheManagedWorksheetFolderAndKeepsItsPath() throws Exception {
      Map<String, String> labels = emLabels(
         wsFolder("/"), wsFolder(MANAGED), wsFolder(MANAGED + "/chat"), wsFolder("Sales"));
      assertEquals(LABEL, labels.get(MANAGED));
      assertEquals("chat", labels.get(MANAGED + "/chat"));
      assertEquals("Sales", labels.get("Sales"));
   }

   @Test
   void emTreeShowsTheNameWithoutALabel() throws Exception {
      policy.labelling = false;
      assertEquals(MANAGED, emLabels(repoFolder("/"), repoFolder(MANAGED)).get(MANAGED));
      assertEquals(MANAGED, emLabels(wsFolder("/"), wsFolder(MANAGED)).get(MANAGED));
   }

   private RepositoryTreeService portalService() {
      return new RepositoryTreeService(null, mock(SecurityProvider.class), null,
                                       mock(RepletRegistryManager.class));
   }

   private String searchLabel(RepositoryEntry entry) {
      RepositoryTreeSearchController controller = new RepositoryTreeSearchController(
         null, null, null, mock(PortalThemesManager.class), mock(RepletRegistryManager.class));
      return ReflectionTestUtils.invokeMethod(controller, "getEntryLabel", entry);
   }

   @Test
   void portalTreeAndSearchLabelTheManagedFolderOnly() {
      RepositoryEntry managed = new RepletFolderEntry(MANAGED);
      RepositoryEntry nested = new RepletFolderEntry(MANAGED + "/chat");
      RepositoryEntry other = new RepletFolderEntry(MANAGED + "x");

      assertEquals(LABEL, portalService().getEntryLabel(managed, principal));
      assertEquals(LABEL, searchLabel(managed));
      assertEquals("chat", portalService().getEntryLabel(nested, principal));
      assertEquals("chat", searchLabel(nested));
      assertEquals(MANAGED + "x", portalService().getEntryLabel(other, principal));
      assertEquals(MANAGED + "x", searchLabel(other));
      assertEquals(MANAGED, managed.getPath());
   }

   /** Builds the folder node of the search result through the real node builder. */
   private String searchFolderNodeLabel(String folderPath) throws Exception {
      RepositoryEntryModelFactoryService factory = mock(RepositoryEntryModelFactoryService.class);
      when(factory.createModel(any())).thenReturn(mock(RepositoryEntryModel.class));
      RepletRegistryManager registryManager = mock(RepletRegistryManager.class);
      when(registryManager.getRegistry()).thenReturn(mock(RepletRegistry.class));
      RepositoryTreeSearchController controller = new RepositoryTreeSearchController(
         null, mock(RepositoryTreeService.class), factory, mock(PortalThemesManager.class),
         registryManager);
      Class<?> folderClass = Class.forName(
         RepositoryTreeSearchController.class.getName() + "$SearchResultFolder");
      java.lang.reflect.Constructor<?> constructor = folderClass.getDeclaredConstructor(String.class);
      constructor.setAccessible(true);
      Object folder = constructor.newInstance(folderPath);
      SRPrincipal user = new SRPrincipal(new IdentityID("admin", "host-org"), new IdentityID[0],
                                         new String[0], "host-org", 1L);
      TreeNodeModel node = ReflectionTestUtils.invokeMethod(
         controller, "convertToTreeNode", folder, user, "components", null);
      return node.label();
   }

   @Test
   void portalSearchFolderNodeIsLabelledThroughTheNodeBuilder() throws Exception {
      assertEquals(LABEL, searchFolderNodeLabel(MANAGED));
      assertEquals("chat", searchFolderNodeLabel(MANAGED + "/chat"));
      assertEquals(MANAGED + "x", searchFolderNodeLabel(MANAGED + "x"));

      policy.labelling = false;
      assertEquals(MANAGED, searchFolderNodeLabel(MANAGED));
   }

   private Map<String, String> portalDataTreeLabels() throws Exception {
      SecurityEngine security = mock(SecurityEngine.class);
      when(security.checkPermission(any(), any(ResourceType.class), anyString(),
                                    any(ResourceAction.class)))
         .thenReturn(true);
      DatasourcesTreeService service = new DatasourcesTreeService(
         security, mock(ContentRepositoryTreeService.class), mock(AssetRepository.class),
         mock(DataSourceRegistry.class), mock(DataSetSearchService.class));
      Map<AssetEntry, List<AssetEntry>> map = new HashMap<>();
      map.put(wsFolder("/"), new ArrayList<>(Arrays.asList(
         wsFolder(MANAGED), wsFolder(MANAGED + "x"))));
      map.put(wsFolder(MANAGED), new ArrayList<>(List.of(wsFolder(MANAGED + "/chat"))));
      Map<String, String> labels = new HashMap<>();

      try(MockedStatic<MVManager> manager = mockStatic(MVManager.class)) {
         manager.when(MVManager::getManager).thenReturn(mock(MVManager.class));
         @SuppressWarnings("unchecked")
         List<TreeNodeModel> nodes = (List<TreeNodeModel>) ReflectionTestUtils.invokeMethod(
            service, "getGlobalDataSetChildren", wsFolder("/"), map, principal);
         collectNodeLabels(nodes, labels);
      }

      return labels;
   }

   private static void collectNodeLabels(List<TreeNodeModel> nodes, Map<String, String> out) {
      for(TreeNodeModel node : nodes) {
         out.put(((AssetEntry) node.data()).getPath(), node.label());
         collectNodeLabels(node.children(), out);
      }
   }

   @Test
   void portalDataWorksheetTreeLabelsTheManagedFolderOnly() throws Exception {
      Map<String, String> labels = portalDataTreeLabels();
      assertEquals(LABEL, labels.get(MANAGED));
      assertEquals("chat", labels.get(MANAGED + "/chat"));
      assertEquals(MANAGED + "x", labels.get(MANAGED + "x"));

      policy.labelling = false;
      assertEquals(MANAGED, portalDataTreeLabels().get(MANAGED));
   }

   private Map<String, String> schedulePickerLabels() throws Exception {
      SecurityEngine security = mock(SecurityEngine.class);
      when(security.checkPermission(any(), any(ResourceType.class), anyString(),
                                    any(ResourceAction.class)))
         .thenReturn(true);
      EMScheduleBatchActionController controller = new EMScheduleBatchActionController(
         mock(AssetRepository.class), mock(ScheduleService.class), mock(ScheduleManager.class),
         mock(ContentRepositoryTreeService.class), security, mock(ViewsheetService.class),
         mock(ScheduleTaskActionServiceProxy.class), mock(EMScheduleTaskActionServiceProxy.class));
      Map<AssetEntry, List<AssetEntry>> map = new HashMap<>();
      map.put(wsFolder("/"), new ArrayList<>(Arrays.asList(
         wsFolder(MANAGED), wsFolder(MANAGED + "x"))));
      map.put(wsFolder(MANAGED), new ArrayList<>(List.of(wsFolder(MANAGED + "/chat"))));
      @SuppressWarnings("unchecked")
      List<LabeledAssetEntryModel> models = (List<LabeledAssetEntryModel>)
         ReflectionTestUtils.invokeMethod(controller, "getWorksheetChildren", wsFolder("/"), map,
                                          principal, null);
      Map<String, String> labels = new HashMap<>();
      collectPicker(models, labels);
      return labels;
   }

   private static void collectPicker(List<LabeledAssetEntryModel> models, Map<String, String> out) {
      for(LabeledAssetEntryModel model : models) {
         out.put(model.entry().getPath(), model.label());
         collectPicker(model.children(), out);
      }
   }

   @Test
   void scheduleWorksheetPickerLabelsTheManagedFolderOnly() throws Exception {
      Map<String, String> labels = schedulePickerLabels();
      assertEquals(LABEL, labels.get(MANAGED));
      assertEquals("chat", labels.get(MANAGED + "/chat"));
      assertEquals(MANAGED + "x", labels.get(MANAGED + "x"));

      policy.labelling = false;
      assertEquals(MANAGED, schedulePickerLabels().get(MANAGED));
   }

   private String emFolderNodeLabel(String path, AssetEntry stored) throws Exception {
      ContentRepositoryTreeService service = new ContentRepositoryTreeService(
         mock(SecurityProvider.class), mock(XRepository.class),
         mock(ResourcePermissionService.class), mock(RepletRegistryService.class),
         mock(ScheduleTaskFolderService.class), mock(MVManager.class),
         mock(SecurityEngine.class), mock(ScheduleManager.class),
         mock(DataSourceRegistry.class), mock(DashboardManager.class),
         mock(IndexedStorage.class), mock(DashboardRegistryManager.class),
         mock(LibManagerProvider.class), mock(RecycleBin.class),
         mock(RepletRegistryManager.class));
      IndexedStorage storage = mock(IndexedStorage.class);
      when(storage.getKeys(any())).thenReturn(Set.of(stored.toIdentifier()));

      try(MockedStatic<IndexedStorage> statics = mockStatic(IndexedStorage.class)) {
         statics.when(IndexedStorage::getIndexedStorage).thenReturn(storage);
         ContentRepositoryTreeNode node = ReflectionTestUtils.invokeMethod(
            service, "getFolderNode", path, RepositoryEntry.WORKSHEET_FOLDER, (IdentityID) null);
         assertEquals(path, node.path());
         return node.label();
      }
   }

   @Test
   void emSingleFolderLookupLabelsTheManagedFolderOnly() throws Exception {
      assertEquals(LABEL, emFolderNodeLabel(MANAGED, wsFolder(MANAGED)));
      assertEquals(LABEL, emFolderNodeLabel(MANAGED, repoFolder(MANAGED)));
      assertEquals("chat", emFolderNodeLabel(MANAGED + "/chat", wsFolder(MANAGED + "/chat")));
      assertEquals(MANAGED + "x", emFolderNodeLabel(MANAGED + "x", wsFolder(MANAGED + "x")));

      policy.labelling = false;
      assertEquals(MANAGED, emFolderNodeLabel(MANAGED, wsFolder(MANAGED)));
   }

   @Test
   void portalTreeAndSearchShowTheNameWithoutALabel() {
      policy.labelling = false;
      RepositoryEntry managed = new RepletFolderEntry(MANAGED);
      assertEquals(MANAGED, portalService().getEntryLabel(managed, principal));
      assertEquals(MANAGED, searchLabel(managed));
   }
}
