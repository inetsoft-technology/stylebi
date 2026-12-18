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
package inetsoft.web.portal.data;

import inetsoft.sree.security.*;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.sync.RenameTransformHandler;
import inetsoft.web.RecycleBin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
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
 * Bug #84452: the folder rows of the Portal Data list (and its breadcrumbs, home browser, search
 * results and single folder lookup) show the label that
 * {@link ManagedFolderPolicy#getFolderLabel(String)} gives a managed worksheet folder, like the
 * Data tab's left tree does, while the path and the identifier of the folder are unchanged. Only
 * the exact path of a global-scope managed folder is relabelled.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  DataSetServiceManagedFolderLabelTest.PolicyConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DataSetServiceManagedFolderLabelTest {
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
   private SecurityProvider securityProvider;
   private AssetRepository assetRepository;
   private DataSetSearchService searchService;
   private DataSetService service;
   private Principal principal;

   @BeforeEach
   void setUp() throws Exception {
      policy.labelling = true;
      securityProvider = mock(SecurityProvider.class);
      assetRepository = mock(AssetRepository.class);
      searchService = mock(DataSetSearchService.class);
      service = new DataSetService(securityProvider, mock(SecurityEngine.class),
                                   assetRepository, searchService, mock(RecycleBin.class),
                                   mock(DependencyHandler.class),
                                   mock(RenameTransformHandler.class));
      principal = new SRPrincipal(new IdentityID("admin", "host-org"), new IdentityID[0],
                                  new String[0], "host-org", 1L);
      lenient().when(securityProvider.checkPermission(
         any(), any(ResourceType.class), anyString(), any(ResourceAction.class)))
         .thenReturn(true);
   }

   @AfterEach
   void tearDown() {
      policy.labelling = false;
   }

   private static AssetEntry folder(int scope, String path) {
      return new AssetEntry(scope, AssetEntry.Type.FOLDER, path, null);
   }

   private static AssetEntry[] globalFolders() {
      return new AssetEntry[] {
         folder(AssetRepository.GLOBAL_SCOPE, MANAGED),
         folder(AssetRepository.GLOBAL_SCOPE, MANAGED + "/chat"),
         folder(AssetRepository.GLOBAL_SCOPE, MANAGED + "x"),
         folder(AssetRepository.GLOBAL_SCOPE, "Sales")
      };
   }

   private static Map<String, WorksheetBrowserInfo> byPath(Collection<WorksheetBrowserInfo> infos) {
      Map<String, WorksheetBrowserInfo> map = new HashMap<>();
      infos.forEach(i -> map.put(i.path(), i));
      return map;
   }

   private void assertLabelled(Map<String, WorksheetBrowserInfo> infos) {
      WorksheetBrowserInfo managed = infos.get(MANAGED);
      assertEquals(LABEL, managed.name());
      assertEquals(MANAGED, managed.path());
      assertEquals(folder(AssetRepository.GLOBAL_SCOPE, MANAGED).toIdentifier(), managed.id());
      assertEquals("chat", infos.get(MANAGED + "/chat").name());
      assertEquals(MANAGED + "x", infos.get(MANAGED + "x").name());
      assertEquals("Sales", infos.get("Sales").name());
   }

   @Test
   void browseListLabelsTheManagedFolderAndKeepsPathAndId() throws Exception {
      when(assetRepository.getEntries(any(), any(), any(), any())).thenReturn(globalFolders());

      PortalDataBrowserModel model = service.getDataBrowser(
         "/", AssetRepository.GLOBAL_SCOPE, null, principal);

      assertLabelled(byPath(model.folders()));
   }

   @Test
   void breadcrumbsLabelTheManagedFolderAndKeepItsPath() throws Exception {
      when(assetRepository.getEntries(any(), any(), any(), any())).thenReturn(globalFolders());

      PortalDataBrowserModel model = service.getDataBrowser(
         MANAGED, AssetRepository.GLOBAL_SCOPE, null, principal);

      WorksheetBrowserInfo last = model.currentFolder().get(model.currentFolder().size() - 1);
      assertEquals(LABEL, last.name());
      assertEquals(MANAGED, last.path());
   }

   @Test
   void searchResultsLabelTheManagedFolder() throws Exception {
      when(searchService.findAssets(any(), anyString(), any()))
         .thenReturn(Arrays.asList(globalFolders()));

      WorksheetBrowserInfo[] result = service.getSearchAssets(
         "/", "comp", AssetRepository.GLOBAL_SCOPE, principal);

      assertLabelled(byPath(Arrays.asList(result)));
   }

   @Test
   void singleFolderLookupLabelsTheManagedFolder() throws Exception {
      WorksheetBrowserInfo info = service.getFolder(
         MANAGED, AssetRepository.GLOBAL_SCOPE, principal);

      assertEquals(LABEL, info.name());
      assertEquals(MANAGED, info.path());
   }

   @Test
   void userScopeFolderWithTheSamePathIsNotRelabelled() throws Exception {
      when(assetRepository.getEntries(any(), any(), any(), any()))
         .thenReturn(new AssetEntry[] { folder(AssetRepository.USER_SCOPE, MANAGED) });

      PortalDataBrowserModel model = service.getDataBrowser(
         "/", AssetRepository.USER_SCOPE, null, principal);

      assertEquals(MANAGED, byPath(model.folders()).get(MANAGED).name());
   }

   @Test
   void withoutALabelTheFolderNameIsShown() throws Exception {
      policy.labelling = false;
      when(assetRepository.getEntries(any(), any(), any(), any())).thenReturn(globalFolders());

      PortalDataBrowserModel model = service.getDataBrowser(
         "/", AssetRepository.GLOBAL_SCOPE, null, principal);

      assertEquals(MANAGED, byPath(model.folders()).get(MANAGED).name());
   }
}
