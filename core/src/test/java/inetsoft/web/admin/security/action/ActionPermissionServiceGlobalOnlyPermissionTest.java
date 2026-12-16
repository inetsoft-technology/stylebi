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

import inetsoft.sree.security.DefaultExtensionPermissionCatalog;
import inetsoft.sree.security.ExtensionPermissionCatalog;
import inetsoft.sree.security.ResourceType;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link ActionPermissionService#isOrgAdminAction} excludes an organization administrator from
 * the extension permissions that the extension permission catalog declares global.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  ActionPermissionServiceGlobalOnlyPermissionTest.CatalogConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ActionPermissionServiceGlobalOnlyPermissionTest {
   @Test
   void theCatalogBeanIsUsed() {
      assertEquals(Set.of("config.write"),
                   ExtensionPermissionCatalog.get().getGlobalOnlyPermissions());
   }

   @Test
   void aGlobalPermissionIsNotAnOrgAdminAction() {
      assertFalse(ActionPermissionService.isOrgAdminAction(
         ResourceType.EXTENSION_PERMISSION, "config.write"));
   }

   @Test
   void otherExtensionPermissionsAreOrgAdminActions() {
      assertTrue(ActionPermissionService.isOrgAdminAction(
         ResourceType.EXTENSION_PERMISSION, "plugin.use"));
      assertTrue(ActionPermissionService.isOrgAdminAction(
         ResourceType.EXTENSION_PERMISSION, null));
   }

   @Test
   void theGlobalNameOfAnotherTypeIsNotExcluded() {
      assertTrue(ActionPermissionService.isOrgAdminAction(
         ResourceType.VIEWSHEET_ACTION, "config.write"));
   }

   @Test
   void theExclusionListStillApplies() {
      assertFalse(ActionPermissionService.isOrgAdminAction(
         ResourceType.EM_COMPONENT, "settings/general"));
      assertTrue(ActionPermissionService.isOrgAdminAction(
         ResourceType.EM_COMPONENT, "settings/security/users"));
   }

   @Configuration
   static class CatalogConfig {
      @Bean
      ExtensionPermissionCatalog defaultExtensionPermissionCatalog() {
         return new DefaultExtensionPermissionCatalog();
      }

      @Bean
      @Primary
      ExtensionPermissionCatalog globalOnlyCatalog() {
         return new DefaultExtensionPermissionCatalog() {
            @Override
            public Set<String> getGlobalOnlyPermissions() {
               return Set.of("config.write");
            }
         };
      }
   }
}
