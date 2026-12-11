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

import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.web.wiz.WizRequirements.Requirement;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** The catalog of StyleBI permissions that Wiz permissions depend on. */
@Tag("core")
class WizRequirementsTest {
   @Test
   void everyIdIsUnique() {
      Set<String> ids = new HashSet<>();

      for(Requirement requirement : WizRequirements.ALL) {
         assertTrue(ids.add(requirement.id()), requirement.id());
      }

      for(String id : WizRequirements.DATA_ONLY) {
         assertTrue(ids.add(id), id);
      }
   }

   @Test
   void everyMappedPermissionIsAWizPermission() {
      for(String permission : WizRequirements.mapping().keySet()) {
         assertTrue(WizPermissions.ALL.contains(permission), permission);
      }
   }

   @Test
   void everyMappedIdIsEitherACheckableRequirementOrDataOnly() {
      for(Map.Entry<String, List<String>> entry : WizRequirements.mapping().entrySet()) {
         assertEquals(entry.getValue().size(), new HashSet<>(entry.getValue()).size(),
                      "no duplicate in " + entry.getKey());

         for(String id : entry.getValue()) {
            assertTrue(WizRequirements.find(id) != null || WizRequirements.DATA_ONLY.contains(id),
                       entry.getKey() + " names an unknown requirement " + id);
         }
      }
   }

   @Test
   void everyCheckableRequirementIsUsedByAPermission() {
      Set<String> used = new HashSet<>();
      WizRequirements.mapping().values().forEach(used::addAll);

      for(Requirement requirement : WizRequirements.ALL) {
         assertTrue(used.contains(requirement.id()), requirement.id() + " is not needed by any permission");
      }
   }

   @Test
   void dataOnlyIdsAreNotCheckable() {
      for(String id : WizRequirements.DATA_ONLY) {
         assertNull(WizRequirements.find(id), id);
      }

      assertNull(WizRequirements.find("no.such.requirement"));
      assertNull(WizRequirements.find(null));
   }

   @Test
   void checkableForLeavesTheDataOnlyIdsOut() {
      List<Requirement> chat = WizRequirements.checkableFor("portal.tab.chat");

      assertEquals(List.of("composer.dashboard", "composer.worksheet", "physical.table"),
                   chat.stream().map(Requirement::id).toList());
      assertTrue(WizRequirements.forPermission("portal.tab.chat").contains("datasource.read"));
   }

   @Test
   void theMappingFollowsWhatTheCodeChecks() {
      // each of these was read off the StyleBI code path of the feature, not assumed
      assertEquals(List.of("toolbar.export", "toolbar.email", "share.link"),
                   WizRequirements.forPermission("chart.export"));
      // deleting a saved visualization also deletes the worksheet behind it
      assertEquals(List.of("folder.viz.delete", "folder.ws.delete"),
                   WizRequirements.forPermission("visualization.delete"));
      // a board export composes a temporary dashboard under the visualization components folder
      assertEquals(List.of("composer.dashboard", "toolbar.export", "folder.viz.read",
                           "folder.viz.write"),
                   WizRequirements.forPermission("portal.tab.boards"));
      // saving needs the two component folders; saving to a board saves the chart the same way
      assertEquals(List.of("composer.dashboard", "composer.worksheet", "folder.viz.read",
                       "folder.viz.write", "folder.ws.write"),
                   WizRequirements.forPermission("chart.save"));
      assertEquals(WizRequirements.forPermission("chart.save"),
                   WizRequirements.forPermission("chart.saveToBoard"));
      assertEquals(List.of("folder.viz.write"), WizRequirements.forPermission("visualization.rename"));
      // the annotation list is empty without the Physical Table action (checked live)
      assertEquals(List.of("worksheet.read", "composer.worksheet", "physical.table"),
                   WizRequirements.forPermission("portal.tab.annotation"));
      assertEquals(List.of("datasource.read", "physical.table"),
                   WizRequirements.forPermission("portal.tab.annotationBrowser"));
   }

   @Test
   void aPermissionThatOnlyUsesWizStorageNeedsNothingInStyleBI() {
      for(String permission : List.of("board.delete", "portal.tab.documents", "document.create",
                                      "document.delete", "config.read", "audit.read"))
      {
         assertEquals(List.of(), WizRequirements.forPermission(permission), permission);
      }
   }

   @Test
   void theTypesAreTheOnesTheEnterpriseManagerStores() {
      assertEquals(ResourceType.VIEWSHEET, WizRequirements.COMPOSER_DASHBOARD.type());
      assertEquals(ResourceType.WORKSHEET, WizRequirements.COMPOSER_WORKSHEET.type());
      assertEquals(ResourceType.PHYSICAL_TABLE, WizRequirements.PHYSICAL_TABLE.type());
      assertEquals(ResourceAction.ACCESS, WizRequirements.PHYSICAL_TABLE.action());
      assertEquals(ResourceType.VIEWSHEET_TOOLBAR_ACTION, WizRequirements.TOOLBAR_EXPORT.type());
      assertEquals(ResourceAction.READ, WizRequirements.TOOLBAR_EXPORT.action());
      // visualizations are repository (REPORT) entries, worksheets are ASSET entries
      assertEquals(ResourceType.REPORT, WizRequirements.FOLDER_VIZ_WRITE.type());
      assertEquals(ResourceType.ASSET, WizRequirements.FOLDER_WS_WRITE.type());
      assertTrue(WizRequirements.FOLDER_VIZ_WRITE.folder());
      assertFalse(WizRequirements.COMPOSER_DASHBOARD.folder());
   }

   @Test
   void unknownPermissionNeedsNothing() {
      assertEquals(List.of(), WizRequirements.forPermission("no.such.permission"));
      assertEquals(List.of(), WizRequirements.forPermission(null));
   }
}
