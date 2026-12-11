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

package inetsoft.web.wiz.controller;

import inetsoft.sree.security.SecurityException;
import inetsoft.web.composer.model.TreeNodeModel;
import inetsoft.web.wiz.WizPermissionDeniedException;
import inetsoft.web.wiz.model.WizDashboardEvent;
import inetsoft.web.wiz.model.WizDashboardResult;
import inetsoft.web.wiz.model.WizFolderSaveResult;
import inetsoft.web.wiz.model.WizVisualizationRenameResult;
import inetsoft.web.wiz.model.WizVisualizationRenderEvent;
import inetsoft.web.wiz.model.WizVisualizationRenderResult;
import inetsoft.web.wiz.model.WizVisualizationSaveEvent;
import inetsoft.web.wiz.model.WizVisualizationSaveResult;
import inetsoft.web.wiz.request.WizFolderCreateRequest;
import inetsoft.web.wiz.request.WizVisualizationRenameRequest;
import inetsoft.web.wiz.service.RenderNotReadyException;
import inetsoft.web.wiz.service.WizDashboardService;
import inetsoft.web.wiz.service.WizVisualizationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/wiz/visualization")
public class WizVisualizationController {
   public WizVisualizationController(WizVisualizationService wizVisualizationService,
                                     WizDashboardService wizDashboardService)
   {
      this.wizVisualizationService = wizVisualizationService;
      this.wizDashboardService = wizDashboardService;
   }

   /**
    * Returns the folder tree under "Visualization Components" for the WIZ Save dialog.
    * Both folder nodes and viewsheet leaf nodes are included.
    */
   @GetMapping(value = "/tree", produces = MediaType.APPLICATION_JSON_VALUE)
   public TreeNodeModel getVisualizationFolderTree(Principal principal) throws Exception {
      return wizVisualizationService.getVisualizationFolderTree(principal);
   }

   /**
    * Saves a single assembly from the chat's shared ViewSheet into a dedicated ViewSheet
    * under the user-selected folder. Stores {@code conversationId} as an AssetEntry property.
    */
   @PostMapping(value = "/save", produces = MediaType.APPLICATION_JSON_VALUE)
   public ResponseEntity<?> saveVisualization(
      @RequestBody WizVisualizationSaveEvent event, Principal principal)
   {
      try {
         WizVisualizationSaveResult result = wizVisualizationService.saveVisualization(event, principal);
         return ResponseEntity.ok(result);
      }
      catch(IllegalArgumentException e) {
         return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
      }
      catch(Exception e) {
         org.springframework.http.ResponseEntity<Map<String, Object>> denied =
            WizPermissionDeniedException.responseFor(e);

         if(denied != null) {
            return denied;
         }

         LOG.error("Failed to save visualization", e);
         return ResponseEntity.internalServerError().body(Map.of("error", "An unexpected error occurred. Please try again."));
      }
   }

   /**
    * Creates a real folder under "Visualization Components" immediately, so the WIZ Save
    * dialog's "New Folder" action behaves like a normal file manager: the folder exists on the
    * server as soon as it is created, even if the dialog is closed before anything is ever saved
    * into it. Unlike {@link #saveVisualization}, whose {@code targetFolderPath} only creates the
    * folder as a side effect of writing a viewsheet there, this endpoint's only job is the
    * folder itself.
    */
   @PostMapping(value = "/folders/create", produces = MediaType.APPLICATION_JSON_VALUE)
   public ResponseEntity<?> createFolder(
      @RequestBody WizFolderCreateRequest request, Principal principal)
   {
      try {
         WizFolderSaveResult result = wizVisualizationService.createVisualizationFolder(request, principal);
         return ResponseEntity.ok(result);
      }
      catch(IllegalArgumentException e) {
         return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
      }
      catch(SecurityException e) {
         org.springframework.http.ResponseEntity<Map<String, Object>> denied =
            WizPermissionDeniedException.responseFor(e);

         if(denied != null) {
            return denied;
         }

         return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", e.getMessage()));
      }
      catch(Exception e) {
         org.springframework.http.ResponseEntity<Map<String, Object>> denied =
            WizPermissionDeniedException.responseFor(e);

         if(denied != null) {
            return denied;
         }

         LOG.error("Failed to create visualization folder", e);
         return ResponseEntity.internalServerError().body(Map.of("error", "An unexpected error occurred. Please try again."));
      }
   }

   /**
    * Renames a previously-saved wiz visualization in place — an alias-only update, so the
    * visualization's identifier is unchanged.
    */
   @PostMapping(value = "/rename", produces = MediaType.APPLICATION_JSON_VALUE)
   public ResponseEntity<?> renameVisualization(
      @RequestBody WizVisualizationRenameRequest request, Principal principal)
   {
      try {
         WizVisualizationRenameResult result = wizVisualizationService.renameVisualization(request, principal);
         return ResponseEntity.ok(result);
      }
      catch(IllegalArgumentException e) {
         return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
      }
      catch(SecurityException e) {
         org.springframework.http.ResponseEntity<Map<String, Object>> denied =
            WizPermissionDeniedException.responseFor(e);

         if(denied != null) {
            return denied;
         }

         return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", e.getMessage()));
      }
      catch(Exception e) {
         org.springframework.http.ResponseEntity<Map<String, Object>> denied =
            WizPermissionDeniedException.responseFor(e);

         if(denied != null) {
            return denied;
         }

         LOG.error("Failed to rename visualization", e);
         return ResponseEntity.internalServerError().body(Map.of("error", "An unexpected error occurred. Please try again."));
      }
   }

   /**
    * Renders a single saved visualization to an image (SVG or PNG) for the WIZ chat live-preview
    * / embed flows.
    */
   @PostMapping(value = "/render", produces = MediaType.APPLICATION_JSON_VALUE)
   public ResponseEntity<?> render(@RequestBody WizVisualizationRenderEvent event, Principal principal) {
      try {
         WizVisualizationRenderResult result = wizVisualizationService.renderVisualization(event, principal);
         return ResponseEntity.ok(result);
      }
      catch(RenderNotReadyException e) {
         return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .header("Retry-After", String.valueOf(Math.max(1, e.getRetryAfter())))
            .body(Map.of("error", "Chart image not ready, retry shortly"));
      }
      catch(SecurityException e) {
         org.springframework.http.ResponseEntity<Map<String, Object>> denied =
            WizPermissionDeniedException.responseFor(e);

         if(denied != null) {
            return denied;
         }

         return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", e.getMessage()));
      }
      catch(IllegalArgumentException e) {
         return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
      }
      catch(Exception e) {
         org.springframework.http.ResponseEntity<Map<String, Object>> denied =
            WizPermissionDeniedException.responseFor(e);

         if(denied != null) {
            return denied;
         }

         LOG.error("Failed to render visualization", e);
         return ResponseEntity.internalServerError().body(Map.of("error", "An unexpected error occurred. Please try again."));
      }
   }

   /**
    * Composes a wiz dashboard viewsheet from a list of previously-saved visualization
    * viewsheets.
    */
   @PostMapping(value = "/dashboard", produces = MediaType.APPLICATION_JSON_VALUE)
   public ResponseEntity<?> dashboard(@RequestBody WizDashboardEvent event, Principal principal) {
      try {
         WizDashboardResult result = wizDashboardService.composeDashboard(event, principal);
         return ResponseEntity.ok(result);
      }
      catch(SecurityException e) {
         org.springframework.http.ResponseEntity<Map<String, Object>> denied =
            WizPermissionDeniedException.responseFor(e);

         if(denied != null) {
            return denied;
         }

         return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", e.getMessage()));
      }
      catch(IllegalArgumentException e) {
         return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
      }
      catch(Exception e) {
         org.springframework.http.ResponseEntity<Map<String, Object>> denied =
            WizPermissionDeniedException.responseFor(e);

         if(denied != null) {
            return denied;
         }

         LOG.error("Failed to compose dashboard", e);
         return ResponseEntity.internalServerError().body(Map.of("error", "An unexpected error occurred. Please try again."));
      }
   }

   @DeleteMapping(
      value = "/delete",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE
   )
   public ResponseEntity<?> deleteVisualizations(@RequestBody List<String> identifiers,
                                                 Principal principal)
   {
      if(identifiers == null || identifiers.isEmpty()) {
         return ResponseEntity.badRequest().body(Map.of("error", "identifiers are required"));
      }

      try {
         wizVisualizationService.deleteVisualizations(identifiers, principal);
         return ResponseEntity.ok(Map.of("deleted", identifiers.size()));
      }
      catch(Exception e) {
         org.springframework.http.ResponseEntity<Map<String, Object>> denied =
            WizPermissionDeniedException.responseFor(e);

         if(denied != null) {
            return denied;
         }

         LOG.error("Failed to delete visualizations", e);
         return ResponseEntity.internalServerError().body(Map.of("error", "An unexpected error occurred. Please try again."));
      }
   }

   private final WizVisualizationService wizVisualizationService;
   private final WizDashboardService wizDashboardService;
   private static final Logger LOG = LoggerFactory.getLogger(WizVisualizationController.class);
}
