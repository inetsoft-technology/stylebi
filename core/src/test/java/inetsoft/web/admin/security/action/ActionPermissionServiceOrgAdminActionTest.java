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

import inetsoft.sree.security.ResourceType;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link ActionPermissionService#isOrgAdminAction} with the community default extension
 * permission catalog: the actions an organization administrator is excluded from are exactly the
 * EM components, schedule tasks and driver upload of the list below, and every extension
 * permission is available.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ActionPermissionServiceOrgAdminActionTest {
   private static final List<String> EXCLUSIONS = List.of(
      "EM_COMPONENT:monitoring/summary",
      "EM_COMPONENT:monitoring/cluster",
      "EM_COMPONENT:monitoring/cache",
      "EM_COMPONENT:monitoring/log",
      "EM_COMPONENT:settings/general",
      "EM_COMPONENT:settings/presentation/org-settings",
      "EM_COMPONENT:settings/properties",
      "EM_COMPONENT:settings/security/provider",
      "EM_COMPONENT:settings/security/sso",
      "EM_COMPONENT:settings/security/googleSignIn",
      "EM_COMPONENT:settings/content/data-space",
      "EM_COMPONENT:settings/content/drivers-and-plugins",
      "EM_COMPONENT:settings/logging",
      "EM_COMPONENT:settings/schedule/settings",
      "EM_COMPONENT:settings/schedule/status",
      "EM_COMPONENT:notification",
      "SCHEDULE_TASK:__asset file backup__",
      "SCHEDULE_TASK:__balance tasks__",
      "SCHEDULE_TASK:__update assets dependencies__",
      "UPLOAD_DRIVERS:*");

   @Test
   void exclusionListIsUnchanged() {
      List<String> actual = Arrays.stream(ActionPermissionService.orgAdminActionExclusions)
         .map(r -> r.getType().name() + ":" + r.getPath())
         .toList();

      assertEquals(EXCLUSIONS, actual);
   }

   @Test
   void everyExcludedActionIsNotAnOrgAdminAction() {
      for(String exclusion : EXCLUSIONS) {
         int colon = exclusion.indexOf(':');
         ResourceType type = ResourceType.valueOf(exclusion.substring(0, colon));
         String path = exclusion.substring(colon + 1);

         assertFalse(ActionPermissionService.isOrgAdminAction(type, path), exclusion);
      }
   }

   @Test
   void otherActionsAreOrgAdminActions() {
      assertTrue(ActionPermissionService.isOrgAdminAction(
         ResourceType.EM_COMPONENT, "settings/security/users"));
      assertTrue(ActionPermissionService.isOrgAdminAction(ResourceType.SCHEDULE_TASK, "task1"));
      assertTrue(ActionPermissionService.isOrgAdminAction(ResourceType.VIEWSHEET_ACTION, "*"));
   }

   @Test
   void everyExtensionPermissionIsAnOrgAdminAction() {
      for(String permission : new String[] { "config.read", "config.write",
                                             "config.write.critical", "plugin.use", null })
      {
         assertTrue(ActionPermissionService.isOrgAdminAction(
            ResourceType.EXTENSION_PERMISSION, permission), String.valueOf(permission));
      }
   }
}
