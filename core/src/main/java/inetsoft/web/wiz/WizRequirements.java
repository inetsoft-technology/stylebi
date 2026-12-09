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
import inetsoft.web.wiz.service.GenerateWsService;
import inetsoft.web.wiz.service.WizVisualizationService;

import java.util.*;

/**
 * The StyleBI permissions a Wiz permission depends on. Granting a Wiz permission grants nothing in
 * StyleBI: every StyleBI call a Wiz feature makes is checked again with the user's own roles and
 * groups, so an identity that holds the Wiz permission but not these can still not use the feature.
 *
 * <p>A {@link Requirement} is a StyleBI permission as the Enterprise Manager stores it, a
 * (resource type, resource, action) triple, so it can be checked for one identity and, when the
 * administrator agrees, granted to it. The two {@link #DATA_ONLY} ids name permissions that follow
 * the data the user asks about (a particular data source or worksheet); they are explained to the
 * administrator but cannot be checked or granted from here.</p>
 *
 * <p>The ids are the contract with the portal, which words them (in the {@code admin} i18n
 * namespace); a StyleBI id the portal does not know is shown as the id itself.</p>
 */
public final class WizRequirements {
   private WizRequirements() {
   }

   /**
    * One StyleBI permission an identity may need.
    *
    * @param id       the stable id the portal words.
    * @param type     the StyleBI resource type.
    * @param resource the resource; for a folder the folder's path.
    * @param action   the action the Wiz feature needs on it.
    * @param folder   whether the resource is a repository folder, whose permission may derive from
    *                 its parent folder (see {@code WizRequirementChecker}).
    */
   public record Requirement(String id, ResourceType type, String resource, ResourceAction action,
                             boolean folder)
   {
      Requirement(String id, ResourceType type, String resource, ResourceAction action) {
         this(id, type, resource, action, false);
      }
   }

   // Visual Composer actions. Neither is allowed by default: until an administrator grants it, only
   // administrators hold it.
   public static final Requirement COMPOSER_DASHBOARD =
      new Requirement("composer.dashboard", ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS);
   public static final Requirement COMPOSER_WORKSHEET =
      new Requirement("composer.worksheet", ResourceType.WORKSHEET, "*", ResourceAction.ACCESS);

   /** Without it a JDBC data source is not listed at all. */
   public static final Requirement PHYSICAL_TABLE =
      new Requirement("physical.table", ResourceType.PHYSICAL_TABLE, "*", ResourceAction.ACCESS);

   // Dashboard toolbar actions: allowed to everyone until an administrator restricts them.
   public static final Requirement TOOLBAR_EXPORT =
      new Requirement("toolbar.export", ResourceType.VIEWSHEET_TOOLBAR_ACTION, "Export",
                      ResourceAction.READ);
   public static final Requirement TOOLBAR_EMAIL =
      new Requirement("toolbar.email", ResourceType.VIEWSHEET_TOOLBAR_ACTION, "Email",
                      ResourceAction.READ);

   /**
    * Sharing a link to a dashboard. Each other share channel (email, Slack, ...) is its own
    * resource of the same type and is named in the explanation rather than listed here, because
    * which one is used depends on what the user picks. Allowed to everyone until restricted.
    */
   public static final Requirement SHARE_LINK =
      new Requirement("share.link", ResourceType.SHARE, "link", ResourceAction.ACCESS);

   // The folders that hold SAVED visualizations and the worksheets behind them. They follow the
   // normal repository folder permission, unlike the two folders that hold chat working copies.
   public static final Requirement FOLDER_VIZ_READ =
      new Requirement("folder.viz.read", ResourceType.REPORT,
                      WizVisualizationService.VISUALIZATION_COMPONENTS_FOLDER_PATH,
                      ResourceAction.READ, true);
   public static final Requirement FOLDER_VIZ_WRITE =
      new Requirement("folder.viz.write", ResourceType.REPORT,
                      WizVisualizationService.VISUALIZATION_COMPONENTS_FOLDER_PATH,
                      ResourceAction.WRITE, true);
   public static final Requirement FOLDER_VIZ_DELETE =
      new Requirement("folder.viz.delete", ResourceType.REPORT,
                      WizVisualizationService.VISUALIZATION_COMPONENTS_FOLDER_PATH,
                      ResourceAction.DELETE, true);
   public static final Requirement FOLDER_WS_WRITE =
      new Requirement("folder.ws.write", ResourceType.ASSET,
                      GenerateWsService.WORKSHEET_COMPONENTS_FOLDER_PATH,
                      ResourceAction.WRITE, true);
   public static final Requirement FOLDER_WS_DELETE =
      new Requirement("folder.ws.delete", ResourceType.ASSET,
                      GenerateWsService.WORKSHEET_COMPONENTS_FOLDER_PATH,
                      ResourceAction.DELETE, true);

   /** Every requirement that can be checked and granted, in the order the portal lists them. */
   public static final List<Requirement> ALL = List.of(
      COMPOSER_DASHBOARD, COMPOSER_WORKSHEET, PHYSICAL_TABLE,
      TOOLBAR_EXPORT, TOOLBAR_EMAIL, SHARE_LINK,
      FOLDER_VIZ_READ, FOLDER_VIZ_WRITE, FOLDER_VIZ_DELETE, FOLDER_WS_WRITE, FOLDER_WS_DELETE);

   /**
    * Requirements that follow the data the user asks about, so there is nothing global to check:
    * READ on the particular data source, and READ on the particular worksheet.
    */
   public static final List<String> DATA_ONLY = List.of("datasource.read", "worksheet.read");

   private static final Map<String, Requirement> BY_ID;
   private static final Map<String, List<String>> BY_PERMISSION;

   static {
      Map<String, Requirement> byId = new LinkedHashMap<>();
      ALL.forEach(r -> byId.put(r.id(), r));
      BY_ID = Collections.unmodifiableMap(byId);

      Map<String, List<String>> map = new LinkedHashMap<>();
      map.put("portal.tab.chat", List.of(
         COMPOSER_DASHBOARD.id(), COMPOSER_WORKSHEET.id(), PHYSICAL_TABLE.id(), "datasource.read"));
      map.put("portal.tab.visualizations", List.of(
         COMPOSER_DASHBOARD.id(), FOLDER_VIZ_READ.id()));
      // Saving itself checks only the two folders, but the chart being saved lives in a chat session
      // that the Composer actions open and restore, so without them the user never reaches Save. The
      // Save dialog lists the folders the user can READ, so WRITE alone leaves it empty.
      map.put("chart.save", List.of(COMPOSER_DASHBOARD.id(), COMPOSER_WORKSHEET.id(),
                                    FOLDER_VIZ_READ.id(), FOLDER_VIZ_WRITE.id(), FOLDER_WS_WRITE.id()));
      map.put("chart.saveToBoard", List.of(COMPOSER_DASHBOARD.id(), COMPOSER_WORKSHEET.id(),
                                           FOLDER_VIZ_READ.id(), FOLDER_VIZ_WRITE.id(),
                                           FOLDER_WS_WRITE.id()));
      map.put("chart.export", List.of(TOOLBAR_EXPORT.id(), TOOLBAR_EMAIL.id(), SHARE_LINK.id()));
      map.put("visualization.rename", List.of(FOLDER_VIZ_WRITE.id()));
      // deleting a saved visualization also deletes the worksheet behind it
      map.put("visualization.delete", List.of(FOLDER_VIZ_DELETE.id(), FOLDER_WS_DELETE.id()));
      // exporting or regenerating a board composes a temporary dashboard under the visualization
      // components folder (it reads the saved charts, writes the dashboard, then discards it)
      map.put("portal.tab.boards", List.of(
         COMPOSER_DASHBOARD.id(), TOOLBAR_EXPORT.id(), FOLDER_VIZ_READ.id(), FOLDER_VIZ_WRITE.id()));
      // the annotation status list and the dataset tree are filtered by what the user's Physical
      // Table action shows: without it the list comes back empty (checked live)
      map.put("portal.tab.annotation", List.of("worksheet.read", COMPOSER_WORKSHEET.id(),
                                               PHYSICAL_TABLE.id()));
      map.put("portal.tab.annotationBrowser", List.of("datasource.read", PHYSICAL_TABLE.id()));
      map.put("content.read", List.of(FOLDER_VIZ_READ.id()));
      map.put("content.delete", List.of(FOLDER_VIZ_DELETE.id()));
      BY_PERMISSION = Collections.unmodifiableMap(map);
   }

   /** The requirement with the id, or null for an unknown id or one in {@link #DATA_ONLY}. */
   public static Requirement find(String id) {
      return id == null ? null : BY_ID.get(id);
   }

   /**
    * The ids of everything a Wiz permission depends on in StyleBI, in display order; empty when it
    * depends on nothing there (it only uses Wiz's own storage) or on whatever the plugin calls.
    */
   public static List<String> forPermission(String permission) {
      return BY_PERMISSION.getOrDefault(permission, List.of());
   }

   /** The checkable requirements of a Wiz permission (the data-only ids left out). */
   public static List<Requirement> checkableFor(String permission) {
      List<Requirement> result = new ArrayList<>();

      for(String id : forPermission(permission)) {
         Requirement requirement = find(id);

         if(requirement != null) {
            result.add(requirement);
         }
      }

      return result;
   }

   /** The whole permission-to-requirement mapping, for the portal. */
   public static Map<String, List<String>> mapping() {
      return BY_PERMISSION;
   }
}
