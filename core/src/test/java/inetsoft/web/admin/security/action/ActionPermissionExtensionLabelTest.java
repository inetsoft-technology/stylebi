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
package inetsoft.web.admin.security.action;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.security.*;
import inetsoft.sree.security.support.SecurityTestDataBuilder;
import inetsoft.test.*;
import inetsoft.util.DataSpace;
import inetsoft.web.admin.authz.ComponentAuthorizationService;
import inetsoft.web.admin.authz.ViewComponent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.InputStream;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #84587: the extension permission leaves of the action tree were labelled with the raw
 * permission key. They read as the catalog's display name followed by the key, and as the key
 * alone when the catalog gives no display name.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ActionPermissionExtensionLabelTest {
   private static final String ORG_ID = "ext_label_org_id";

   private static SecurityTestDataBuilder builder;
   private static ActionPermissionService service;
   private static SRPrincipal user;

   @BeforeAll
   static void setupAll() throws Exception {
      builder = SecurityTestDataBuilder.create()
         .addOrg("extLabelOrg", ORG_ID)
         .addUser("extLabelUser", ORG_ID, "password");
      builder.setup();
      user = builder.principalOf("extLabelUser", ORG_ID);

      ViewComponent components;

      try(InputStream in = ActionPermissionControllerRealTreeTest.class
         .getResourceAsStream("view-components-snapshot.json"))
      {
         components = new ObjectMapper().readValue(in, ViewComponent.class);
      }

      ComponentAuthorizationService componentService =
         Mockito.mock(ComponentAuthorizationService.class);
      Mockito.when(componentService.getComponentTree()).thenReturn(components);
      PortalThemesManager themes =
         new PortalThemesManager(Cluster.getInstance(), DataSpace.getDataSpace());
      themes.loadThemes();
      service = new ActionPermissionService(componentService, SecurityEngine.getSecurity(), themes);
   }

   @AfterAll
   static void teardownAll() {
      if(builder != null) {
         builder.teardown();
      }
   }

   @Test
   void leafShowsDisplayNameThenKey() {
      List<String> labels = extensionLeafLabels(new LabelledCatalog());
      assertEquals(List.of("Save to a board (chart.saveToBoard)", "plain.key"), labels);
   }

   private List<String> extensionLeafLabels(ExtensionPermissionCatalog catalog) {
      try(MockedStatic<ExtensionPermissionCatalog> mocked =
             Mockito.mockStatic(ExtensionPermissionCatalog.class))
      {
         mocked.when(ExtensionPermissionCatalog::get).thenReturn(catalog);
         ActionTreeNode tree = service.getActionTree(user);
         ActionTreeNode folder = tree.children().stream()
            .filter(n -> "Test Permissions".equals(n.label())).findFirst().orElseThrow();
         return folder.children().stream().map(ActionTreeNode::label).toList();
      }
   }

   private static class LabelledCatalog implements ExtensionPermissionCatalog {
      @Override
      public List<String> getPermissionNames() {
         return List.of("chart.saveToBoard", "plain.key");
      }

      @Override
      public boolean isDefaultAllow(String permission) {
         return false;
      }

      @Override
      public String getTreeLabel() {
         return "Test Permissions";
      }

      @Override
      public String getStorageTypeName() {
         return null;
      }

      @Override
      public Set<String> getGlobalOnlyPermissions() {
         return Set.of();
      }

      @Override
      public String getPermissionLabel(String permission) {
         return "chart.saveToBoard".equals(permission) ? "Save to a board" : permission;
      }
   }
}
