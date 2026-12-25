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
package inetsoft.web.composer;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.mv.MVManager;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.*;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.internal.WizUtil;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.composer.model.LoadAssetTreeNodesEvent;
import inetsoft.web.composer.model.TreeNodeModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #83628: {@code getNodes0} must pass the children of an expanded folder through the Wiz
 * session filter, so removing the call from the tree builder fails here (the helper itself is
 * covered by WizSessionCopyTreeVisibilityTest).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AssetTreeServiceSessionCopyTest {
   private static final String COMPONENTS =
      "worksheet-components-e5c7a1b2-9f3d-4e8a-b6c0-2d4f8e1a5b9c";

   private AssetTreeService service;
   private XPrincipal principal;

   @BeforeEach
   void setUp() throws Exception {
      SreeEnv.remove(WizUtil.SESSION_COPIES_VISIBLE_PROPERTY);
      AssetRepository repository = mock(AssetRepository.class);
      when(repository.getEntries(any(), any(), any(), any())).thenAnswer(inv -> {
         AssetEntry parent = inv.getArgument(0);
         return COMPONENTS.equals(parent.getPath()) ? new AssetEntry[] {
            folder(COMPONENTS + "/Wiz Sessions"), folder(COMPONENTS + "/UserFolder"),
            folder(COMPONENTS + "/Wiz Sessionsx") } : new AssetEntry[0];
      });
      service = new AssetTreeService(
         mock(ViewsheetService.class), repository, mock(XRepository.class),
         mock(SecurityEngine.class), mock(QueryManagerService.class));
      principal = new XPrincipal(new IdentityID("bob", Organization.getDefaultOrganizationID()));
   }

   @AfterEach
   void tearDown() {
      SreeEnv.remove(WizUtil.SESSION_COPIES_VISIBLE_PROPERTY);
   }

   private static AssetEntry folder(String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER, path, null);
   }

   private Set<String> expandComponents() throws Exception {
      LoadAssetTreeNodesEvent event = LoadAssetTreeNodesEvent.builder()
         .targetEntry(folder(COMPONENTS)).publish(true).build();

      // converting the nodes asks the MV manager singleton whether a folder is materialized
      try(MockedStatic<MVManager> manager = mockStatic(MVManager.class)) {
         manager.when(MVManager::getManager).thenReturn(mock(MVManager.class));
         return service.getNodes0(false, false, true, false, false, false, false, false, false,
                                  false, false, event, principal, true, false, true)
            .treeNodeModel().children().stream()
            .map(TreeNodeModel::data).map(d -> ((AssetEntry) d).getPath())
            .collect(Collectors.toSet());
      }
   }

   @Test
   void expandedFolderChildrenDropTheSessionFolderByDefault() throws Exception {
      Set<String> paths = expandComponents();
      assertFalse(paths.contains(COMPONENTS + "/Wiz Sessions"), paths.toString());
      assertTrue(paths.contains(COMPONENTS + "/UserFolder"), paths.toString());
      assertTrue(paths.contains(COMPONENTS + "/Wiz Sessionsx"), paths.toString());
   }

   @Test
   void expandedFolderChildrenKeepTheSessionFolderWhenThePropertyIsOn() throws Exception {
      SreeEnv.setProperty(WizUtil.SESSION_COPIES_VISIBLE_PROPERTY, "true");
      assertTrue(expandComponents().contains(COMPONENTS + "/Wiz Sessions"));
   }
}
