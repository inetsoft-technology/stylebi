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

package inetsoft.web.wiz.service;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.SecurityException;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.WizUtil;
import inetsoft.util.Catalog;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import inetsoft.web.composer.model.TreeNodeModel;
import inetsoft.web.service.BinaryTransferService;
import inetsoft.web.viewsheet.controller.AssemblyImageService;
import inetsoft.web.viewsheet.service.ExportResponse;
import inetsoft.web.viewsheet.service.VSExportService;
import inetsoft.web.wiz.model.WizFolderSaveResult;
import inetsoft.web.wiz.model.WizVisualizationRenameResult;
import inetsoft.web.wiz.model.WizVisualizationRenderEvent;
import inetsoft.web.wiz.model.WizVisualizationRenderResult;
import inetsoft.web.wiz.model.WizVisualizationSaveEvent;
import inetsoft.web.wiz.model.WizVisualizationSaveResult;
import inetsoft.web.wiz.request.WizFolderCreateRequest;
import inetsoft.web.wiz.request.WizVisualizationRenameRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.*;

@Service
public class WizVisualizationService {
   public WizVisualizationService(ViewsheetService viewsheetService,
                                   AssetRepository assetRepository,
                                   AssemblyImageService assemblyImageService,
                                   BinaryTransferService binaryTransferService,
                                   VSExportService vsExportService,
                                   SecurityEngine securityEngine)
   {
      this.viewsheetService = viewsheetService;
      this.assetRepository = assetRepository;
      this.assemblyImageService = assemblyImageService;
      this.binaryTransferService = binaryTransferService;
      this.vsExportService = vsExportService;
      this.securityEngine = securityEngine;
   }

   /**
    * Returns the folder tree rooted at {@link WizVisualizationService#VISUALIZATION_COMPONENTS_FOLDER_PATH}.
    * Folder nodes and viewsheet leaf nodes are both included. Used by the WIZ Save dialog.
    */
   public TreeNodeModel getVisualizationFolderTree(Principal principal) throws Exception {
      AssetEntry rootEntry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER,
         VISUALIZATION_COMPONENTS_FOLDER_PATH, null);

      ensureFolder(rootEntry, principal);

      AssetEntry.Selector treeSelector = new AssetEntry.Selector(
         AssetEntry.Type.FOLDER, AssetEntry.Type.REPOSITORY_FOLDER, AssetEntry.Type.VIEWSHEET);

      return buildFolderTree(rootEntry, "Visualization Components", principal, treeSelector);
   }

   /**
    * Saves a single assembly from the chat's shared ViewSheet into a new dedicated ViewSheet
    * under the user-selected folder in {@link WizVisualizationService#VISUALIZATION_COMPONENTS_FOLDER_PATH}.
    *
    * <p>Steps:
    * <ol>
    *   <li>Load the source (chat shared) ViewSheet and locate the target assembly.</li>
    *   <li>Load the source Worksheet and clone it.</li>
    *   <li>Remove all worksheet tables NOT required by the target assembly.</li>
    *   <li>Persist the trimmed Worksheet under
    *       {@link GenerateWsService#WORKSHEET_COMPONENTS_FOLDER_PATH}.</li>
    *   <li>Create a new ViewSheet pointing to the new Worksheet, containing the cloned target
    *       assembly AND (when it is a chart) any sibling filter-control assemblies
    *       {@code add_visualization_filters} placed below it on the source runtime
    *       (07-fix-r3.md) -- a saved visualization is no longer necessarily single-assembly.</li>
    *   <li>Set {@code visualizationScope=SHARED}, {@code conversationId}, and
    *       {@code sourceAssemblyName} on the new AssetEntry.</li>
    *   <li>Persist the new ViewSheet under the user-selected folder.</li>
    * </ol>
    */
   public WizVisualizationSaveResult saveVisualization(WizVisualizationSaveEvent event,
                                                        Principal principal)
      throws Exception
   {
      if(Tool.isEmptyString(event.getSourceViewsheetIdentifier())) {
         throw new IllegalArgumentException("sourceViewsheetIdentifier is required");
      }

      if(Tool.isEmptyString(event.getAssemblyName())) {
         throw new IllegalArgumentException("assemblyName is required");
      }

      // ── Step 1: Load source ViewSheet ────────────────────────────────────────
      AssetEntry sourceVsEntry = AssetEntry.createAssetEntry(event.getSourceViewsheetIdentifier());

      if(sourceVsEntry == null) {
         throw new IllegalArgumentException(
            "Cannot parse sourceViewsheetIdentifier: " + event.getSourceViewsheetIdentifier());
      }

      String sourceVsPath = sourceVsEntry.getPath();

      // Restrict to the managed wiz folders, mirroring ViewsheetRuntimeController#openViewsheet /
      // #verifyViewsheet: VISUALIZATION_ROOT_FOLDER_PATH holds wiz session viewsheets (the
      // "chat's shared ViewSheet" this method is documented to read from), and
      // VISUALIZATION_COMPONENTS_FOLDER_PATH holds previously-saved visualizations.
      if(sourceVsPath == null ||
         !(sourceVsPath.startsWith(VISUALIZATION_ROOT_FOLDER_PATH + "/") ||
           sourceVsPath.startsWith(VISUALIZATION_COMPONENTS_FOLDER_PATH + "/")))
      {
         throw new IllegalArgumentException(
            "Source viewsheet is not in the managed visualizations folder: " + sourceVsPath);
      }

      // permission=true is required here: sourceVsEntry is built directly from an
      // attacker-controlled request field, so the READ permission check must actually run
      // (see checkAssetPermission) instead of being silently skipped.
      Viewsheet sourceVs = (Viewsheet) assetRepository.getSheet(
         sourceVsEntry, principal, true, AssetContent.ALL);

      if(sourceVs == null) {
         throw new IllegalStateException(
            "Source ViewSheet not found: " + event.getSourceViewsheetIdentifier());
      }

      // ── Step 2: Find target assembly ─────────────────────────────────────────
      Assembly rawAssembly = sourceVs.getAssembly(event.getAssemblyName());

      if(rawAssembly == null) {
         throw new IllegalArgumentException(
            "Assembly not found in source ViewSheet: " + event.getAssemblyName());
      }

      if(!(rawAssembly instanceof VSAssembly)) {
         throw new IllegalArgumentException(
            "Assembly is not a viewsheet assembly: " + event.getAssemblyName());
      }

      VSAssembly assembly = (VSAssembly) rawAssembly;

      // ── Step 3a: Resolve the update target, if this save is an in-place update ───
      // A non-empty existingIdentifier turns this save into an UPDATE of an already-saved
      // visualization: the asset keeps its identifier, so boards, links and thumbnails that
      // reference it keep resolving. Without it every save mints a fresh UUID entry, which is why
      // continuing a saved chart in chat could only ever produce a SECOND visualization.
      AssetEntry updateTargetEntry = null;
      AssetEntry updateTargetWsEntry = null;
      String existingAlias = null;

      if(!Tool.isEmptyString(event.getExistingIdentifier())) {
         updateTargetEntry = AssetEntry.createAssetEntry(event.getExistingIdentifier());

         // Only standalone saved visualizations may be overwritten — never a chat session viewsheet
         // under VISUALIZATION_ROOT_FOLDER_PATH, which the live conversation is still rendering.
         if(updateTargetEntry == null || updateTargetEntry.getPath() == null ||
            !updateTargetEntry.getPath().startsWith(VISUALIZATION_COMPONENTS_FOLDER_PATH + "/"))
         {
            throw new IllegalArgumentException(
               "existingIdentifier is not a saved visualization in the managed components folder: " +
               event.getExistingIdentifier());
         }

         // permission=true: the identifier arrives straight from the request body, so the READ
         // check must actually run. The load doubles as an existence check — an update must fail
         // loudly rather than silently resurrect a deleted asset as a new one.
         Viewsheet updateTargetVs = (Viewsheet) assetRepository.getSheet(
            updateTargetEntry, principal, true, AssetContent.ALL);

         if(updateTargetVs == null) {
            throw new IllegalArgumentException(
               "Visualization to update no longer exists: " + event.getExistingIdentifier());
         }

         AssetEntry existingWsEntry = updateTargetVs.getBaseEntry();

         // Rewrite the worksheet the asset already points at instead of minting a new one, so
         // repeated updates don't leave a trail of orphaned worksheets behind. Only a worksheet
         // that lives in the managed worksheet-components folder may be overwritten: if the
         // visualization was ever rebound to an outside worksheet (e.g. manually in Composer),
         // that asset belongs to someone else — leave it alone and mint a fresh managed one.
         if(existingWsEntry != null && existingWsEntry.isWorksheet()) {
            if(isManagedVisualizationWorksheet(existingWsEntry)) {
               updateTargetWsEntry = existingWsEntry;
            }
            else {
               LOG.warn("Visualization '{}' is bound to a worksheet outside the managed folder " +
                        "('{}'); creating a new managed worksheet instead of overwriting it",
                        updateTargetEntry.getPath(), existingWsEntry.getPath());
            }
         }

         // toIdentifier() carries only scope/type/user/path/orgID, so the entry rebuilt above
         // starts with no properties, alias or creation metadata — and AbstractAssetEngine#setSheet
         // replaces the stored entry wholesale (only favoritesUser is carried over). Copy the
         // persisted entry's state forward so an update that omits e.g. conversationId or
         // displayName cannot silently erase what was already saved.
         AssetEntry storedEntry = assetRepository.getAssetEntry(updateTargetEntry);

         if(storedEntry != null) {
            updateTargetEntry.copyProperties(storedEntry);
            updateTargetEntry.setCreatedDate(storedEntry.getCreatedDate());
            updateTargetEntry.setCreatedUsername(storedEntry.getCreatedUsername());
            existingAlias = storedEntry.getAlias();
         }
      }

      // ── Step 3b: Resolve target folder path ───────────────────────────────────
      // An update stays exactly where it is: taking the folder from the existing entry means a
      // stale/absent targetFolderPath in the request can never silently relocate the asset.
      String targetFolderPath = updateTargetEntry != null
         ? updateTargetEntry.getParentPath()
         : event.getTargetFolderPath();

      if(Tool.isEmptyString(targetFolderPath)) {
         targetFolderPath = VISUALIZATION_COMPONENTS_FOLDER_PATH;
      }

      if(!targetFolderPath.startsWith(VISUALIZATION_COMPONENTS_FOLDER_PATH)) {
         throw new IllegalArgumentException(
            "targetFolderPath must be under the visualization components folder");
      }

      // ── Step 4: Save the trimmed Worksheet ───────────────────────────────────
      // On an update a request that omits displayName must not rename the asset back to the raw
      // assembly name, so the already-stored alias takes precedence over that fallback.
      String alias = !Tool.isEmptyString(event.getDisplayName())
         ? event.getDisplayName()
         : !Tool.isEmptyString(existingAlias) ? existingAlias : event.getAssemblyName();

      // An update overwrites the worksheet in place, BEFORE the viewsheet is persisted below.
      // Snapshot its current content first so a failed setViewsheet can put it back — otherwise
      // the still-persisted, previously-working visualization would be left pointing at a
      // worksheet that has already been stripped down for the new chart.
      Worksheet wsBackup = null;
      String wsBackupAlias = null;

      if(updateTargetWsEntry != null) {
         wsBackupAlias = updateTargetWsEntry.getAlias();

         try {
            wsBackup = (Worksheet) assetRepository.getSheet(
               updateTargetWsEntry, principal, false, AssetContent.ALL);
         }
         catch(Exception e) {
            LOG.warn("Could not snapshot worksheet '{}' before update; rollback will not be possible",
                     updateTargetWsEntry.getPath(), e);
         }
      }

      AssetEntry newWsEntry = saveWorksheet(
         sourceVs, assembly, targetFolderPath, alias, event.getDescription(),
         updateTargetWsEntry, principal);

      // ── Step 5: Build new ViewSheet (target assembly + its filter controls) ──
      Viewsheet newVs = new Viewsheet();

      if(newWsEntry != null) {
         newVs.setBaseEntry(newWsEntry);
      }
      else if(sourceVs.getBaseEntry() != null) {
         // Fallback: keep original worksheet reference if save was skipped
         newVs.setBaseEntry(sourceVs.getBaseEntry());
      }

      VSAssembly cloned = (VSAssembly) assembly.clone();
      cloned.setPrimary(true);
      // Reset position so the assembly appears at the top-left of the new viewsheet.
      cloned.setPixelOffset(new Point(24, 24));
      newVs.addAssembly(cloned);

      // Carry over sibling filter-control assemblies (add_visualization_filters places these below
      // the chart on the SOURCE runtime -- 07-fix-r3.md) so a saved visualization keeps its
      // interactive controls across save/reopen. Reuses fix round 1's occupancy-detection
      // (WizVsService.findExistingFilterControls) rather than a second heuristic. Read from
      // sourceVs (the ORIGINAL runtime), not newVs, which only has the chart clone so far. Unlike
      // the chart clone above, a control's pixelOffset/pixelSize is preserved as-is: it must stay
      // positioned relative to the chart it was packed under, not reset to the viewsheet's origin.
      //
      // Only the controls that filter this chart are carried: those bound to the chart's own table
      // (getTableName(), the key add_visualization_filters binds its controls to and the root
      // saveWorksheet keeps). findExistingFilterControls matches by geometry alone, and every wiz
      // chart in a session viewsheet shares the default geometry, so it also returns controls that
      // belong to sibling charts on other tables -- those tables are trimmed out of the saved
      // worksheet and the control would reopen empty. A sibling chart's control on the SAME table is
      // kept on purpose: it already filters this chart in the session. A chart with no table, or a
      // control with no table, carries nothing.
      if(assembly instanceof ChartVSAssembly sourceChart) {
         String chartTable = sourceChart.getTableName();

         if(!Tool.isEmptyString(chartTable)) {
            for(VSAssembly control : WizVsService.findExistingFilterControls(sourceVs, sourceChart)) {
               if(control instanceof SelectionVSAssembly sel &&
                  sel.getTableNames().contains(chartTable))
               {
                  newVs.addAssembly((VSAssembly) control.clone());
               }
            }
         }
      }

      // Carry over the source viewsheet's calc fields for this chart's source (e.g. a histogram's
      // materialized "Range@<measure>" range field) so the cloned chart's calc-field-backed bindings
      // still resolve when the saved viz is reopened. Without this the new single-assembly viewsheet
      // has no such calc field and reopen fails with ColumnNotFoundException: Range@<col>.
      // Output (Gauge/Text/Image), input and selection assemblies bind through BindingInfo rather
      // than SourceInfo; getTableName() returns the same key their calc fields are stored under.
      // DataVSAssembly is also bindable, so it must be checked first to keep its SourceInfo path.
      String calcSrc = null;

      if(assembly instanceof DataVSAssembly dataAsm) {
         calcSrc = dataAsm.getSourceInfo() != null ? dataAsm.getSourceInfo().getSource() : null;
      }
      else {
         calcSrc = assembly.getTableName();
      }

      if(calcSrc != null && !calcSrc.isBlank()) {
         CalculateRef[] srcCalcs = sourceVs.getCalcFields(calcSrc);

         if(srcCalcs != null) {
            for(CalculateRef calc : srcCalcs) {
               newVs.addCalcField(calcSrc, calc);
            }
         }
      }

      // ── Step 6: Ensure target ViewSheet folder exists ─────────────────────────
      AssetEntry targetFolder = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER,
         targetFolderPath, null);
      ensureFolder(targetFolder, principal);

      // ── Step 7: Resolve the AssetEntry to write and set WIZ properties ───────
      // On an update this is the existing entry (same path ⇒ same identifier); otherwise a fresh
      // UUID entry under the target folder.
      IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());
      AssetEntry newVsEntry;

      if(updateTargetEntry != null) {
         newVsEntry = updateTargetEntry;
      }
      else {
         String newPath = targetFolderPath + "/" + UUID.randomUUID();
         newVsEntry = new AssetEntry(
            AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, newPath, pId);
      }

      // Set a human-readable alias so the viewsheet is identifiable in the repository.
      if(!Tool.isEmptyString(alias)) {
         newVsEntry.setAlias(alias);
      }

      newVsEntry.setProperty("visualizationScope", WizUtil.VisualizationScope.PUBLIC.getValue());
      newVsEntry.setProperty("sourceAssemblyName", event.getAssemblyName());

      if(!Tool.isEmptyString(event.getConversationId())) {
         newVsEntry.setProperty("conversationId", event.getConversationId());
      }

      if(!Tool.isEmptyString(event.getDisplayName())) {
         newVsEntry.setProperty("displayName", event.getDisplayName());
      }

      applyDescription(newVsEntry, event.getDescription());

      // ── Step 8: Persist ViewSheet ─────────────────────────────────────────────
      // If viewsheet save fails, clean up the already-persisted worksheet to avoid orphans.
      try {
         viewsheetService.setViewsheet(newVs, newVsEntry, principal, true, true);
      }
      catch(Exception e) {
         // Only a worksheet this call CREATED may be cleaned up. On an update the worksheet is the
         // live asset's own, already-referenced worksheet — removing it would destroy the very
         // visualization the user was updating.
         if(newWsEntry != null && updateTargetWsEntry == null) {
            try {
               assetRepository.removeSheet(newWsEntry, principal, true);
            }
            catch(Exception ce) {
               LOG.warn("Failed to clean up orphaned worksheet after viewsheet save failure: {}",
                        newWsEntry.getPath(), ce);
            }
         }
         // On an update the worksheet was already overwritten in place; restore the snapshot so
         // the unchanged, still-persisted visualization keeps resolving its bindings.
         else if(updateTargetWsEntry != null && wsBackup != null) {
            try {
               updateTargetWsEntry.setAlias(wsBackupAlias);
               viewsheetService.setWorksheet(wsBackup, updateTargetWsEntry, principal, true, true);
            }
            catch(Exception re) {
               LOG.error("Failed to restore worksheet '{}' after viewsheet update failure; the " +
                         "saved visualization may be left in an inconsistent state",
                         updateTargetWsEntry.getPath(), re);
            }
         }

         throw e;
      }

      WizVisualizationSaveResult result = new WizVisualizationSaveResult();
      result.setSavedViewsheetIdentifier(newVsEntry.toIdentifier());

      // Try to generate thumbnail from the source runtime viewsheet (non-fatal)
      String runtimeId = event.getSourceViewsheetRuntimeId();

      if(!Tool.isEmptyString(runtimeId)) {
         // Run thumbnail generation on a dedicated executor (not ForkJoinPool.commonPool())
         // so that blocking I/O does not starve CPU-bound tasks across the JVM.
         // The callable returns [thumbnailData, format]; result is set only in this thread
         // after get() succeeds, eliminating any cross-thread mutation race.
         Future<String[]> thumbnailFuture = THUMBNAIL_EXECUTOR.submit(() -> {
            try {
               // enforceSizeCaps=true: preserve today's thumbnail behavior exactly — an
               // over-cap image is skipped (returns null) rather than persisted.
               return renderAssemblyToImage(runtimeId, event.getAssemblyName(),
                                             THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT, true, true, principal);
            }
            catch(Exception e) {
               LOG.warn("Failed to generate thumbnail for '{}' (non-fatal): {}",
                        event.getAssemblyName(), e.getMessage());
               return null;
            }
         });

         try {
            String[] thumbResult = thumbnailFuture.get(THUMBNAIL_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            if(thumbResult != null) {
               result.setThumbnail(thumbResult[0]);
               result.setThumbnailFormat(thumbResult[1]);
            }
         }
         catch(TimeoutException te) {
            thumbnailFuture.cancel(true);
            LOG.debug("Thumbnail generation timed out after {}s for assembly '{}'",
                      THUMBNAIL_TIMEOUT_SECONDS, event.getAssemblyName());
         }
         catch(Exception e) {
            LOG.warn("Thumbnail future failed for assembly '{}' (non-fatal): {}",
                     event.getAssemblyName(), e.getMessage());
         }
      }

      return result;
   }

   /**
    * Creates a real folder under {@link #VISUALIZATION_COMPONENTS_FOLDER_PATH} immediately —
    * unlike {@link #saveVisualization}'s {@code targetFolderPath}, which only creates the target
    * folder as a side effect of writing a viewsheet into it, this is the folder's entire job.
    * Mirrors {@code WizDatabaseController#createFolder}'s shape (advisory duplicate check, then
    * create), reusing the same {@link WizFolderCreateRequest}/{@link WizFolderSaveResult} pair.
    */
   public WizFolderSaveResult createVisualizationFolder(WizFolderCreateRequest request, Principal principal)
      throws Exception
   {
      if(request == null || Tool.isEmptyString(request.name())) {
         throw new IllegalArgumentException("name is required");
      }

      String name = SUtil.removeControlChars(request.name().trim());

      if(name.isEmpty() || name.contains("/") || ".".equals(name) || "..".equals(name)) {
         throw new IllegalArgumentException("name must be a single path segment");
      }

      // "/" means root too, matching the shared WizFolderCreateRequest.parentPath javadoc and
      // WizDatabaseController#normalizePath's handling of the same convention.
      String rawParentPath = request.parentPath();
      String parentPath = (Tool.isEmptyString(rawParentPath) || "/".equals(rawParentPath))
         ? VISUALIZATION_COMPONENTS_FOLDER_PATH : rawParentPath;

      if(!parentPath.equals(VISUALIZATION_COMPONENTS_FOLDER_PATH) &&
         !parentPath.startsWith(VISUALIZATION_COMPONENTS_FOLDER_PATH + "/"))
      {
         throw new IllegalArgumentException(
            "parentPath must be under the visualization components folder");
      }

      AssetEntry parentEntry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER, parentPath, null);

      // checkAssetPermission signals a WRITE denial via MessageException (see
      // AbstractAssetEngine#checkAssetPermission0), not SecurityException — convert it so this
      // reaches the controller's existing catch(SecurityException) branch (matching render/
      // dashboard in the same controller) instead of falling into catch(Exception) as a
      // misleading "unexpected error" 500.
      try {
         assetRepository.checkAssetPermission(principal, parentEntry, ResourceAction.WRITE);
      }
      catch(MessageException e) {
         // keep the repository's refusal as the cause: it says what was refused
         SecurityException denied = new SecurityException(e.getMessage());
         denied.initCause(e);
         throw denied;
      }

      String path = parentPath + "/" + name;
      AssetEntry newEntry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER, path, null);

      // Advisory, not atomic with the addFolder call below — the same race every other wiz
      // create-folder endpoint (e.g. WizDatabaseController#createFolder) already accepts.
      if(assetRepository.containsEntry(newEntry)) {
         return WizFolderSaveResult.failed(WizFolderSaveResult.DUPLICATE_NAME);
      }

      assetRepository.addFolder(newEntry, principal);
      return WizFolderSaveResult.ok(path);
   }

   /**
    * Renames a previously-saved wiz visualization in place (POST
    * /api/wiz/visualization/rename) — an alias-only update. {@link AssetEntry#equals} ignores
    * alias, so the old/new entries handed to {@code changeSheet} below compare equal regardless
    * of whether they are the same object or a copy: no content clone, no new identifier, and (per
    * {@code AbstractAssetEngine#changeSheet0}'s {@code Tool.equals(oentry, nentry)} guards around
    * {@code dependencyHandler.renameDependencies}/{@code changeSheetDependents}) no
    * dependency-rename cascade fires. Reuses the exact primitive
    * {@link inetsoft.web.composer.RenameAssetController}'s alias-only branch already does.
    */
   public WizVisualizationRenameResult renameVisualization(WizVisualizationRenameRequest request,
                                                             Principal principal)
      throws Exception
   {
      if(request == null || Tool.isEmptyString(request.identifier())) {
         throw new IllegalArgumentException("identifier is required");
      }

      String displayName = Tool.isEmptyString(request.displayName())
         ? null : request.displayName().trim();

      if(Tool.isEmptyString(displayName)) {
         throw new IllegalArgumentException("displayName is required");
      }

      AssetEntry entry = AssetEntry.createAssetEntry(request.identifier());

      if(entry == null || !entry.isViewsheet()) {
         throw new IllegalArgumentException("Invalid viewsheet identifier: " + request.identifier());
      }

      String path = entry.getPath();

      if(path == null || !path.startsWith(VISUALIZATION_COMPONENTS_FOLDER_PATH + "/")) {
         throw new IllegalArgumentException(
            "Visualization is not in the managed visualizations folder: " + path);
      }

      // checkAssetPermission signals a WRITE denial via MessageException (see
      // AbstractAssetEngine#checkAssetPermission0), not SecurityException — convert it so this
      // reaches the controller's catch(SecurityException) branch instead of falling into
      // catch(Exception) as a misleading "unexpected error" 500. Same conversion
      // createVisualizationFolder already does above.
      try {
         assetRepository.checkAssetPermission(principal, entry, ResourceAction.WRITE);
      }
      catch(MessageException e) {
         // keep the repository's refusal as the cause: it says what was refused
         SecurityException denied = new SecurityException(e.getMessage());
         denied.initCause(e);
         throw denied;
      }

      // changeSheet fails an absent entry with a MessageException the controller reports as a
      // generic 500; name the identifier instead. Checked after the permission check so existence
      // is not disclosed to callers without WRITE access.
      if(!assetRepository.containsEntry(entry)) {
         throw new IllegalArgumentException(
            "No saved visualization with identifier: " + request.identifier());
      }

      entry.setAlias(displayName);
      entry.setProperty("displayName", displayName);
      assetRepository.changeSheet(entry, entry, principal, true);

      return new WizVisualizationRenameResult(request.identifier(), displayName);
   }

   /**
    * Renders a previously-saved wiz visualization to a standalone image (POST
    * /api/wiz/visualization/render). Mirrors
    * {@code inetsoft.web.wiz.controller.ViewsheetRuntimeController#verifyViewsheet}'s
    * managed-folder guard and permission check, then opens the viewsheet, resolves its primary
    * assembly, and renders it via the shared {@link #renderAssemblyToImage} path used by
    * save-time thumbnails — retrying a bounded number of times if the chart graph is not yet
    * ready ({@link RenderNotReadyException}).
    *
    * @throws RenderNotReadyException if the chart graph is still not ready after all retries;
    *         callers should map this to a 503 + Retry-After.
    */
   public WizVisualizationRenderResult renderVisualization(WizVisualizationRenderEvent event,
                                                            Principal principal)
      throws Exception
   {
      if(event == null || Tool.isEmptyString(event.getIdentifier())) {
         throw new IllegalArgumentException("identifier is required");
      }

      AssetEntry entry = AssetEntry.createAssetEntry(event.getIdentifier());

      if(entry == null) {
         throw new IllegalArgumentException("Invalid viewsheet identifier: " + event.getIdentifier());
      }

      String path = entry.getPath();

      // Accept the same managed folders as ViewsheetRuntimeController#verifyViewsheet/openViewsheet.
      if(path == null ||
         !(path.startsWith(VISUALIZATION_ROOT_FOLDER_PATH + "/") ||
           path.startsWith(VISUALIZATION_COMPONENTS_FOLDER_PATH + "/")))
      {
         throw new IllegalArgumentException(
            "Viewsheet is not in the managed visualizations folder: " + path);
      }

      // Action-level gate ("Visual Composer -> Data Viewsheet"), mirroring verifyViewsheet.
      if(!securityEngine.checkPermission(principal, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(
            Catalog.getCatalog().getString("composer.authorization.permissionDenied"));
      }

      int width = event.getWidth() != null && event.getWidth() > 0
         ? event.getWidth() : DEFAULT_RENDER_WIDTH;
      int height = event.getHeight() != null && event.getHeight() > 0
         ? event.getHeight() : DEFAULT_RENDER_HEIGHT;
      // Clamp caller-supplied dimensions so an oversized request can't drive a
      // resource-exhaustion render.
      width = Math.min(width, MAX_RENDER_DIMENSION);
      height = Math.min(height, MAX_RENDER_DIMENSION);
      // "auto"/"svg"/null → svg-first; only an explicit "png" forces the raster path.
      boolean preferSvg = !"png".equalsIgnoreCase(event.getFormat());

      String runtimeId = viewsheetService.openViewsheet(entry, principal, true);

      try {
         String assemblyName = resolvePrimaryAssemblyName(runtimeId, principal);

         if(assemblyName == null) {
            throw new IllegalStateException("No renderable assembly found in the saved visualization");
         }

         String[] rendered = null;
         RenderNotReadyException lastNotReady = null;
         boolean unrenderable = false;

         // enforceSizeCaps=false: the render endpoint wants the real chart image regardless
         // of size, not a save-time-style thumbnail cap.
         for(int attempt = 0; attempt < RENDER_MAX_ATTEMPTS && rendered == null && !unrenderable; attempt++) {
            try {
               rendered = renderAssemblyToImage(runtimeId, assemblyName, width, height, preferSvg, false, principal);

               if(rendered == null) {
                  // A null return (as opposed to a thrown RenderNotReadyException) means "no
                  // image bytes / unrenderable" — this will not change on retry, so fail fast
                  // instead of spinning the remaining attempts.
                  unrenderable = true;
               }
            }
            catch(RenderNotReadyException notReady) {
               lastNotReady = notReady;
               Thread.sleep(RENDER_RETRY_SLEEP_MS);
            }
         }

         if(rendered == null && lastNotReady != null) {
            // Let the controller map this to a 503 + Retry-After.
            throw lastNotReady;
         }

         if(rendered == null) {
            throw new IllegalStateException("Failed to render visualization image");
         }

         WizVisualizationRenderResult result = new WizVisualizationRenderResult();
         result.setImage(rendered[0]);
         result.setFormat(rendered[1]);
         return result;
      }
      finally {
         try {
            viewsheetService.closeViewsheet(runtimeId, principal);
         }
         catch(Exception e) {
            LOG.warn("Failed to close runtime [{}] after render", runtimeId, e);
         }
      }
   }

   /**
    * Resolves the assembly to render for a saved wiz visualization: the first
    * {@link ChartVSAssembly}, else the first {@link VSAssembly} — the chart is always the
    * intended render target even when the visualization also carries sibling filter-control
    * assemblies (07-fix-r3.md), so this stays unambiguous in practice.
    */
   private String resolvePrimaryAssemblyName(String runtimeId, Principal principal) {
      try {
         RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
         Viewsheet vs = rvs != null ? rvs.getViewsheet() : null;
         Assembly[] assemblies = vs != null ? vs.getAssemblies() : null;

         if(assemblies == null || assemblies.length == 0) {
            return null;
         }

         for(Assembly assembly : assemblies) {
            if(assembly instanceof ChartVSAssembly chart) {
               return chart.getName();
            }
         }

         return assemblies[0] instanceof VSAssembly vsAssembly ? vsAssembly.getName() : null;
      }
      catch(Exception e) {
         LOG.warn("Could not resolve assembly for runtime {}: {}", runtimeId, e.getMessage());
         return null;
      }
   }

   // ── Private helpers ───────────────────────────────────────────────────────────

   /**
    * Renders the given assembly to an image, shared by the save-time thumbnail path and the
    * (future) render endpoint. Fetches the runtime viewsheet once — validating ownership
    * (prevents cross-session access) and reusing it for the fallback path, avoiding redundant
    * lookups — then attempts the lightweight primary path (downloadAssemblyImage) regardless of
    * viewsheet size, falling back to a full-viewsheet PNG export + crop for assembly types
    * (Crosstab, Table) that downloadAssemblyImage does not support.
    *
    * @param enforceSizeCaps when {@code true}, images exceeding {@link #MAX_SVG_THUMBNAIL_BYTES}/
    *        {@link #MAX_PNG_THUMBNAIL_BYTES} are dropped (returns {@code null}) — the save-time
    *        thumbnail behavior. When {@code false}, the image is returned regardless of size —
    *        used by the on-demand render endpoint, which wants the real chart, not a failure.
    * @return {@code {imageDataOrSvg, "svg"|"png"}}, or {@code null} if no image could be produced
    * @throws RenderNotReadyException if the chart graph has not finished rendering yet
    */
   private String[] renderAssemblyToImage(String runtimeId, String assemblyName,
                                           int width, int height, boolean preferSvg,
                                           boolean enforceSizeCaps, Principal principal)
      throws Exception
   {
      // Fetch once: validates ownership (prevents cross-session access) and
      // is reused for the fallback path, avoiding redundant lookups.
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);

      if(rvs == null) {
         LOG.warn("runtimeId '{}' not accessible for principal '{}', skipping thumbnail",
                  runtimeId, IdentityID.getIdentityIDFromKey(principal.getName()).getLabel());
         return null;
      }

      Viewsheet preCheckVs = rvs.getViewsheet();

      // Always attempt the lightweight primary path regardless of viewsheet size.
      AssemblyImageService.ImageRenderResult imgResult =
         assemblyImageService.downloadAssemblyImage(
            runtimeId, Tool.byteEncode(assemblyName),
            width, height, width, height,
            preferSvg, principal);

      if(imgResult != null && imgResult.getRetryAfter() > 0) {
         LOG.debug("downloadAssemblyImage not yet ready for '{}' (retryAfter={}), skipping thumbnail",
                   assemblyName, imgResult.getRetryAfter());
         throw new RenderNotReadyException(imgResult.getRetryAfter());
      }

      if(imgResult != null && imgResult.getImageData() != null) {
         byte[] imageBytes = binaryTransferService.getData(imgResult.getImageData());

         if(imageBytes != null && imageBytes.length > 0) {
            if(imgResult.isPng()) {
               // 1×1 is a StyleBI placeholder returned for assembly types that
               // downloadAssemblyImage does not support (e.g. Crosstab, Table).
               // In that case fall back to a full-viewsheet PNG export + crop.
               String thumbnailValue = null;
               try {
                  BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(imageBytes));

                  if(decoded != null && decoded.getWidth() > 1 && decoded.getHeight() > 1) {
                     thumbnailValue = "data:image/png;base64," +
                        Base64.getEncoder().encodeToString(imageBytes);
                  }
               }
               catch(Exception e) {
                  LOG.debug("Failed to decode PNG for '{}': {}. Attempting full-viewsheet fallback.",
                            assemblyName, e.getMessage());
               }

               // Only use the expensive fallback if within the assembly-count limit.
               if(thumbnailValue == null) {
                  if(preCheckVs != null &&
                     preCheckVs.getAssemblies().length > MAX_ASSEMBLIES_FOR_FALLBACK_THUMBNAIL)
                  {
                     LOG.debug("Skipping fallback thumbnail for '{}': viewsheet has {} assemblies (limit {})",
                               assemblyName, preCheckVs.getAssemblies().length,
                               MAX_ASSEMBLIES_FOR_FALLBACK_THUMBNAIL);
                  }
                  else {
                     LOG.debug("PNG was 1×1 or undecodable for '{}', using full-viewsheet fallback",
                               assemblyName);
                     thumbnailValue = renderFallbackThumbnail(
                        rvs, assemblyName, enforceSizeCaps, principal);
                  }
               }

               return thumbnailValue != null ? new String[]{thumbnailValue, "png"} : null;
            }
            else {
               if(enforceSizeCaps && imageBytes.length > MAX_SVG_THUMBNAIL_BYTES) {
                  LOG.debug("SVG thumbnail for '{}' is {} bytes (limit {}), skipping",
                            assemblyName, imageBytes.length,
                            MAX_SVG_THUMBNAIL_BYTES);
               }
               else {
                  return new String[]{
                     normalizeSvgNamespace(new String(imageBytes, StandardCharsets.UTF_8)),
                     "svg"
                  };
               }
            }
         }
      }

      return null;
   }

   /**
    * Sets the asset description from the caller-supplied text (the conversation title). A
    * description the entry already carries is kept, so an update or a hand-edited description is
    * never overwritten; blank text is ignored and line breaks are collapsed to single spaces.
    */
   static void applyDescription(AssetEntry entry, String description) {
      if(entry == null || Tool.isEmptyString(description) ||
         !Tool.isEmptyString(entry.getProperty("description")))
      {
         return;
      }

      String normalized = description.replaceAll("\\s+", " ").trim();

      if(!normalized.isEmpty()) {
         entry.setProperty("description", normalized);
      }
   }

   /**
    * Loads the source Worksheet, clones it, removes all tables not required by the
    * given assembly, and persists the trimmed clone under
    * {@link GenerateWsService#WORKSHEET_COMPONENTS_FOLDER_PATH}/{targetSubFolder}/{uuid}.
    *
    * @param existingWsEntry when non-null, the trimmed clone overwrites THIS entry instead of a new
    *                        UUID one — the worksheet an updated visualization already points at, so
    *                        repeated updates don't accumulate orphaned worksheets
    *
    * @return the saved Worksheet's AssetEntry, or {@code null} if no worksheet was found
    */
   private AssetEntry saveWorksheet(Viewsheet sourceVs, VSAssembly assembly,
                                     String targetFolderPath, String alias, String description,
                                     AssetEntry existingWsEntry, Principal principal)
      throws Exception
   {
      AssetEntry sourceWsEntry = sourceVs.getBaseEntry();

      if(sourceWsEntry == null || !sourceWsEntry.isWorksheet()) {
         return null;
      }

      String rootTable = assembly.getTableName();

      if(Tool.isEmptyString(rootTable)) {
         LOG.debug("saveWorksheet: no source table for assembly '{}' ({}), skipping worksheet save",
                   assembly.getName(), assembly.getClass().getSimpleName());
         return null;
      }

      Worksheet sourceWs = (Worksheet) assetRepository.getSheet(
         sourceWsEntry, principal, false, AssetContent.ALL);

      if(sourceWs == null) {
         LOG.warn("Source Worksheet not found: {}", sourceWsEntry.getPath());
         return null;
      }

      Set<String> requiredTables = collectRequiredTables(sourceWs, rootTable);

      // Clone and strip all tables not in the dependency chain of the target assembly.
      // Collect removal candidates first to avoid ConcurrentModificationException.
      Worksheet newWs = (Worksheet) sourceWs.clone();
      List<String> toRemove = new ArrayList<>();

      for(Assembly wsAssembly : newWs.getAssemblies()) {
         if(!requiredTables.contains(wsAssembly.getName())) {
            toRemove.add(wsAssembly.getName());
         }
      }

      for(String name : toRemove) {
         newWs.removeAssembly(name);
      }

      newWs.setPrimaryAssembly(rootTable);

      // An update rewrites the worksheet already referenced by the visualization's baseEntry, so
      // neither a new entry nor its folder needs to be resolved.
      AssetEntry newWsEntry = existingWsEntry;

      if(newWsEntry == null) {
         // Resolve worksheet target folder — mirrors the viewsheet folder under a parallel root
         String wsFolderPath = resolveWorksheetFolderPath(targetFolderPath);
         AssetEntry wsFolder = new AssetEntry(
            AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER, wsFolderPath, null);
         ensureFolder(wsFolder, principal);

         IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());
         String wsPath = wsFolderPath + "/" + UUID.randomUUID();
         newWsEntry = new AssetEntry(
            AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, wsPath, pId);
      }

      if(!Tool.isEmptyString(alias)) {
         newWsEntry.setAlias(alias);
      }

      applyDescription(newWsEntry, description);
      viewsheetService.setWorksheet(newWs, newWsEntry, principal, true, true);
      return newWsEntry;
   }

   /**
    * Collects the DFS dependency chain of worksheet table names starting from
    * {@code rootTableName}. Follows join-table sub-tables and mirror-table targets.
    * Returns an empty set when {@code rootTableName} is blank.
    */
   private Set<String> collectRequiredTables(Worksheet ws, String rootTableName) {
      Set<String> required = new LinkedHashSet<>();

      if(Tool.isEmptyString(rootTableName) || ws == null) {
         return required;
      }

      Deque<String> stack = new ArrayDeque<>();
      stack.push(rootTableName);

      while(!stack.isEmpty()) {
         String name = stack.pop();

         if(required.contains(name)) {
            continue;
         }

         required.add(name);
         Assembly a = ws.getAssembly(name);

         if(a instanceof ComposedTableAssembly composed) {
            for(String tname : composed.getTableNames()) {
               if(!Tool.isEmptyString(tname)) {
                  stack.push(tname);
               }
            }
         }

         // Push any tables referenced by subquery conditions (e.g. CustomerCatAgg's
         // pre-condition uses AllCatCount in a subquery, which is not captured by getTableNames()).
         if(a instanceof TableAssembly tableAssembly) {
            pushSubqueryTables(tableAssembly, stack);
         }
      }

      return required;
   }

   /**
    * Scans all condition lists on the given table assembly and pushes any worksheet table
    * names referenced by {@link SubQueryValue} conditions onto the traversal stack.
    */
   private static void pushSubqueryTables(TableAssembly tableAssembly, Deque<String> stack) {
      ConditionListWrapper[] wrappers = {
         tableAssembly.getPreConditionList(),
         tableAssembly.getPostConditionList(),
         tableAssembly.getRankingConditionList()
      };

      for(ConditionListWrapper wrapper : wrappers) {
         if(wrapper == null || wrapper.isEmpty()) {
            continue;
         }

         for(int i = 0; i < wrapper.getConditionSize(); i++) {
            if(!wrapper.isConditionItem(i)) {
               continue;
            }

            ConditionItem item = wrapper.getConditionItem(i);
            XCondition xCond = item.getXCondition();

            if(!(xCond instanceof AssetCondition assetCond)) {
               continue;
            }

            for(int j = 0; j < assetCond.getValueCount(); j++) {
               Object value = assetCond.getValue(j);

               if(value instanceof SubQueryValue subQuery) {
                  String subTable = subQuery.getQuery();

                  if(!Tool.isEmptyString(subTable)) {
                     stack.push(subTable);
                  }
               }
            }
         }
      }
   }

   /**
    * Maps a viewsheet folder path to a parallel worksheet folder path.
    * Replaces the viewsheet components prefix with the worksheet components prefix, or
    * falls back to {@link GenerateWsService#WORKSHEET_COMPONENTS_FOLDER_PATH}.
    */
   private String resolveWorksheetFolderPath(String vsFolderPath) {
      if(vsFolderPath.startsWith(VISUALIZATION_COMPONENTS_FOLDER_PATH)) {
         String suffix = vsFolderPath.substring(
            VISUALIZATION_COMPONENTS_FOLDER_PATH.length());

         return GenerateWsService.WORKSHEET_COMPONENTS_FOLDER_PATH + suffix;
      }

      return GenerateWsService.WORKSHEET_COMPONENTS_FOLDER_PATH;
   }

   private TreeNodeModel buildFolderTree(AssetEntry entry, String label, Principal principal,
                                          AssetEntry.Selector treeSelector)
   {
      List<TreeNodeModel> children = new ArrayList<>();

      try {
         AssetEntry[] entries = assetRepository.getEntries(
            entry, principal, ResourceAction.READ, treeSelector);

         if(entries != null) {
            for(AssetEntry child : entries) {
               if(child.isFolder() || child.isRepositoryFolder()) {
                  children.add(buildFolderTree(child, child.getName(), principal, treeSelector));
               }
               else if(child.isViewsheet()) {
                  // Include saved viewsheets as leaf nodes so the dialog shows existing content
                  String vsLabel = !Tool.isEmptyString(child.getAlias())
                     ? child.getAlias() : child.getName();
                  children.add(TreeNodeModel.builder()
                     .label(vsLabel)
                     .icon("viewsheet-icon")
                     .dragName("dragVisualization")
                     .data(child)
                     .leaf(true)
                     .build());
               }
            }
         }
      }
      catch(Exception e) {
         LOG.warn("Failed to load tree for: {}", entry.getPath(), e);
      }

      return TreeNodeModel.builder()
         .label(label)
         .icon("folder-icon")
         .data(entry)
         .leaf(false)
         .children(children)
         .build();
   }

   public void deleteVisualizations(List<String> identifiers, Principal principal) throws Exception {
      for(String identifier : identifiers) {
         AssetEntry entry = AssetEntry.createAssetEntry(identifier);
         assetRepository.checkAssetPermission(principal, entry, ResourceAction.DELETE);

         if(entry.isRepositoryFolder()) {
            // Visualization folders are created via assetRepository.addFolder(), so they live in
            // the AssetRepository, not the RepletRegistry. removeFolder cascades to child viewsheets.
            assetRepository.removeFolder(entry, principal, true);

            String suffix = entry.getPath().substring(VISUALIZATION_COMPONENTS_FOLDER_PATH.length());
            String wsFolderPath = GenerateWsService.WORKSHEET_COMPONENTS_FOLDER_PATH + suffix;
            AssetEntry wsFolderEntry = new AssetEntry(
               AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER, wsFolderPath, null);

            if(assetRepository.containsEntry(wsFolderEntry)) {
               try {
                  assetRepository.removeFolder(wsFolderEntry, principal, true);
               }
               catch(Exception e) {
                  LOG.warn("Failed to delete worksheet folder (visualization folder deleted): {}",
                           wsFolderPath, e);
               }
            }
         }
         else {
            AssetEntry wsEntry = null;

            try {
               Viewsheet vs = (Viewsheet) assetRepository.getSheet(
                  entry, principal, false, AssetContent.NO_DATA);

               if(vs != null) {
                  wsEntry = vs.getBaseEntry();
               }
            }
            catch(Exception e) {
               LOG.warn("Failed to load viewsheet for worksheet lookup before delete: {}",
                        entry.getPath(), e);
            }

            assetRepository.removeSheet(entry, principal, true);

            if(isManagedVisualizationWorksheet(wsEntry)) {
               try {
                  assetRepository.removeSheet(wsEntry, principal, true);
               }
               catch(Exception e) {
                  LOG.warn("Failed to delete worksheet (viewsheet was deleted): {}",
                           wsEntry.getPath(), e);
               }
            }
            else if(wsEntry != null) {
               LOG.debug("Keeping base entry '{}' of deleted visualization '{}': not a managed " +
                         "worksheet copy", wsEntry.getPath(), entry.getPath());
            }
         }
      }
   }

   private static boolean isManagedVisualizationWorksheet(AssetEntry wsEntry) {
      return wsEntry != null && wsEntry.isWorksheet() && wsEntry.getPath() != null &&
         wsEntry.getPath().startsWith(GenerateWsService.WORKSHEET_COMPONENTS_FOLDER_PATH + "/");
   }

   private void ensureFolder(AssetEntry folder, Principal principal) throws Exception {
      try {
         if(!assetRepository.containsEntry(folder)) {
            assetRepository.addFolder(folder, principal);
         }
      }
      catch(Exception e) {
         if(!assetRepository.containsEntry(folder)) {
            throw e;
         }

         LOG.debug("Folder creation race (folder now exists, proceeding): {}", e.getMessage());
      }
   }

   /**
    * Exports the source runtime viewsheet as a full PNG and crops to the target assembly bounds.
    * Used as a fallback for assembly types (Crosstab, Table) that downloadAssemblyImage
    * does not support — those return a 1×1 placeholder PNG instead of real content.
    *
    * @param enforceSizeCaps when {@code true}, a result exceeding {@link #MAX_PNG_THUMBNAIL_BYTES}
    *        is dropped (returns {@code null}); when {@code false}, it is returned as-is.
    */
   private String renderFallbackThumbnail(RuntimeViewsheet rvs, String assemblyName,
                                           boolean enforceSizeCaps, Principal principal)
   {
      try {
         Viewsheet vs = rvs.getViewsheet();

         if(vs == null) {
            LOG.warn("renderFallbackThumbnail: Viewsheet is null for assembly '{}'", assemblyName);
            return null;
         }

         Assembly assembly = vs.getAssembly(assemblyName);

         if(!(assembly instanceof VSAssembly)) {
            LOG.warn("renderFallbackThumbnail: assembly '{}' not found or not VSAssembly (type={})",
                     assemblyName, assembly == null ? "null" : assembly.getClass().getSimpleName());
            return null;
         }

         Point offset = assembly.getPixelOffset();
         Dimension size = assembly.getPixelSize();
         LOG.debug("renderFallbackThumbnail: assembly='{}' offset={} size={}", assemblyName, offset, size);

         if(size == null || size.width <= 0 || size.height <= 0) {
            LOG.warn("renderFallbackThumbnail: invalid size {} for assembly '{}'", size, assemblyName);
            return null;
         }

         // Export full viewsheet to an in-memory PNG.
         // current=true is required: with current=false and no bookmarks, the exporter's
         // export() method is never called and write() produces 0 bytes.
         ByteArrayOutputStream baos = new ByteArrayOutputStream();
         // an in-memory thumbnail source, not a requested export
         ExportResponse exportResponse = new ExportResponse(baos);
         exportResponse.setAuditExport(false);
         vsExportService.exportViewsheet(rvs, FileFormatInfo.EXPORT_TYPE_PNG,
            true, false, true, false, false, null, false,
            exportResponse, principal);

         byte[] pngBytes = baos.toByteArray();
         LOG.debug("renderFallbackThumbnail: export produced {} bytes for assembly '{}'",
                   pngBytes.length, assemblyName);

         if(pngBytes.length == 0) {
            LOG.warn("renderFallbackThumbnail: exportViewsheet produced 0 bytes for assembly '{}'", assemblyName);
            return null;
         }

         BufferedImage full = ImageIO.read(new ByteArrayInputStream(pngBytes));

         if(full == null) {
            LOG.warn("renderFallbackThumbnail: ImageIO.read returned null for assembly '{}'", assemblyName);
            return null;
         }

         LOG.debug("renderFallbackThumbnail: full image {}x{}, crop at ({},{}) size {}x{}",
                   full.getWidth(), full.getHeight(),
                   offset != null ? offset.x : 0, offset != null ? offset.y : 0,
                   size.width, size.height);

         // Crop to assembly bounds (PNGCoordinateHelper renders at 1:1 pixel scale)
         int cropX = Math.max(0, offset != null ? offset.x : 0);
         int cropY = Math.max(0, offset != null ? offset.y : 0);
         int cropW = Math.min(size.width, full.getWidth() - cropX);
         int cropH = Math.min(size.height, full.getHeight() - cropY);

         if(cropW <= 0 || cropH <= 0) {
            LOG.warn("renderFallbackThumbnail: crop dimensions invalid ({}x{}) for assembly '{}'",
                     cropW, cropH, assemblyName);
            return null;
         }

         BufferedImage cropped = full.getSubimage(cropX, cropY, cropW, cropH);

         if(cropW > THUMBNAIL_WIDTH || cropH > THUMBNAIL_HEIGHT) {
            double scale = Math.min((double) THUMBNAIL_WIDTH / cropW, (double) THUMBNAIL_HEIGHT / cropH);
            int scaledW = Math.max(1, (int)(cropW * scale));
            int scaledH = Math.max(1, (int)(cropH * scale));
            BufferedImage scaled = new BufferedImage(scaledW, scaledH, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = scaled.createGraphics();
            try {
               g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                                  RenderingHints.VALUE_INTERPOLATION_BILINEAR);
               g.drawImage(cropped, 0, 0, scaledW, scaledH, null);
            }
            finally {
               g.dispose();
            }
            cropped = scaled;

            LOG.debug("renderFallbackThumbnail: scaled crop from {}x{} to {}x{}", cropW, cropH, scaledW, scaledH);
         }

         ByteArrayOutputStream out = new ByteArrayOutputStream();
         ImageIO.write(cropped, "PNG", out);
         byte[] croppedBytes = out.toByteArray();

         if(croppedBytes.length == 0) {
            LOG.warn("renderFallbackThumbnail: re-encoded PNG is empty for assembly '{}'", assemblyName);
            return null;
         }

         if(enforceSizeCaps && croppedBytes.length > MAX_PNG_THUMBNAIL_BYTES) {
            LOG.debug("renderFallbackThumbnail: PNG thumbnail for '{}' is {} bytes (limit {}), skipping",
                      assemblyName, croppedBytes.length, MAX_PNG_THUMBNAIL_BYTES);
            return null;
         }

         LOG.debug("renderFallbackThumbnail: success, cropped PNG {} bytes for assembly '{}'",
                   croppedBytes.length, assemblyName);
         return "data:image/png;base64," + Base64.getEncoder().encodeToString(croppedBytes);
      }
      catch(OutOfMemoryError oom) {
         // Log at ERROR so repeated OOM occurrences are visible as systemic memory pressure,
         // not buried as routine warnings.
         LOG.error("renderFallbackThumbnail: out of memory exporting viewsheet PNG for assembly '{}' " +
                   "— if this recurs, investigate heap usage during concurrent thumbnail generation",
                   assemblyName);
         return null;
      }
      catch(Exception e) {
         LOG.warn("renderFallbackThumbnail: exception for assembly '{}': {}",
                  assemblyName, e.getMessage(), e);
         return null;
      }
   }

   /**
    * Removes the custom XML namespace prefix (e.g. "a0:") that Batik adds to the SVG namespace
    * so the resulting markup can be rendered directly by browsers.
    *
    * Batik generates: {@code <a0:svg xmlns:xlink="..." xmlns:a0="http://www.w3.org/2000/svg">}
    * Browser requires: {@code <svg xmlns="http://www.w3.org/2000/svg">}
    *
    * <p>The method scans all {@code xmlns:PREFIX} declarations until it finds one whose value is
    * exactly {@value #SVG_NS}. This avoids incorrectly treating an earlier {@code xmlns:xlink}
    * declaration as the SVG-namespace prefix (a real Batik output ordering).
    *
    * <p>Note: String.replace is a literal full-text replacement, not XML-aware. An attribute value
    * or text node containing the literal prefix string (e.g. "&lt;a0:") would be incorrectly
    * mutated. This is not expected in normal Batik chart output.
    *
    * <p>Note: only element start/end tags are de-prefixed. Attributes carrying the same namespace
    * prefix (e.g. {@code a0:fill="..."}) are not stripped. Batik does not apply the SVG namespace
    * prefix to attribute names, so this is not an issue in practice.
    *
    * <p><b>Security:</b> the returned string is raw SVG markup. Callers that embed it in the DOM
    * via {@code innerHTML} or Angular {@code [innerHTML]} must sanitize it first (strip
    * {@code on*} event-handler attributes and {@code <script>} elements) to prevent XSS. Batik
    * output is generally safe, but this method provides no sanitization guarantee.
    *
    * <p>Coupling: this method assumes Batik generates a non-colliding prefix such as {@code a0:}.
    * If a renderer emits a short common prefix (e.g. {@code x:} or {@code s:}), the
    * {@code "<" + prefixColon} replacement could corrupt unrelated tags such as
    * {@code &lt;xlink:href&gt;}. The SVG-namespace URI guard in the loop reduces this risk but
    * does not eliminate it. A proper fix requires an XML-aware namespace stripper.
    */
   private static String normalizeSvgNamespace(String svg) {
      if(svg == null) {
         return null;
      }

      int searchFrom = 0;

      while(true) {
         int nsIdx = svg.indexOf("xmlns:", searchFrom);

         if(nsIdx < 0) {
            return svg; // no xmlns: declaration maps to the SVG namespace
         }

         int eqIdx = svg.indexOf('=', nsIdx + 6);

         if(eqIdx < 0) {
            return svg;
         }

         String prefix = svg.substring(nsIdx + 6, eqIdx).trim();

         if(prefix.isEmpty()) {
            searchFrom = nsIdx + 1;
            continue;
         }

         // Only normalize when this declaration's value is the SVG namespace URI.
         // Avoid substring allocation by scanning the position directly.
         int valStart = eqIdx + 1;

         while(valStart < svg.length() && Character.isWhitespace(svg.charAt(valStart))) {
            valStart++;
         }

         char quote = valStart < svg.length() ? svg.charAt(valStart) : 0;
         boolean matchesSvgNs = (quote == '"' || quote == '\'') &&
            svg.startsWith(SVG_NS, valStart + 1) &&
            valStart + 1 + SVG_NS.length() < svg.length() &&
            svg.charAt(valStart + 1 + SVG_NS.length()) == quote;

         if(!matchesSvgNs) {
            searchFrom = nsIdx + 1;
            continue;
         }

         // Use the detected quote character so only one replacement can ever match.
         String prefixColon = prefix + ":";
         String nsDeclaration = "xmlns:" + prefix + "=" + quote + SVG_NS + quote;
         String nsDefault     = "xmlns="                 + quote + SVG_NS + quote;
         return svg
            .replace(nsDeclaration, nsDefault)
            .replace("<" + prefixColon, "<")
            .replace("</" + prefixColon, "</");
      }
   }

   public static final String VISUALIZATION_ROOT_FOLDER_PATH =
      inetsoft.uql.viewsheet.internal.WizUtil.SESSION_VISUALIZATION_FOLDER;
   public static final String VISUALIZATION_COMPONENTS_FOLDER_PATH = "visualization-components-b4f2e8c1-3a7d-4e9b-8c5f-1d6e0a3b7f2c";
   private final ViewsheetService viewsheetService;
   private final AssetRepository assetRepository;
   private final AssemblyImageService assemblyImageService;
   private final BinaryTransferService binaryTransferService;
   private final VSExportService vsExportService;
   private final SecurityEngine securityEngine;
   private static final Logger LOG = LoggerFactory.getLogger(WizVisualizationService.class);
   private static final int THUMBNAIL_WIDTH  = 400;
   private static final int THUMBNAIL_HEIGHT = 300;
   /** Default render dimensions for /visualization/render when the request omits width/height. */
   private static final int DEFAULT_RENDER_WIDTH = 800;
   private static final int DEFAULT_RENDER_HEIGHT = 600;
   /** Clamp caller-supplied render width/height so an oversized request can't drive a
    *  resource-exhaustion render. */
   private static final int MAX_RENDER_DIMENSION = 4000;
   /** Bounded retry for the render endpoint when the chart graph is not yet ready. */
   private static final int RENDER_MAX_ATTEMPTS = 4;
   private static final long RENDER_RETRY_SLEEP_MS = 500;
   private static final String SVG_NS = "http://www.w3.org/2000/svg";
   /** Drop SVG thumbnails larger than 512 KB to prevent oversized response payloads. */
   private static final int MAX_SVG_THUMBNAIL_BYTES = 512 * 1024;
   /** Drop PNG thumbnails larger than 256 KB to prevent oversized response payloads. */
   private static final int MAX_PNG_THUMBNAIL_BYTES = 256 * 1024;
   /** Skip the full-viewsheet fallback export for viewsheets with many assemblies. */
   private static final int MAX_ASSEMBLIES_FOR_FALLBACK_THUMBNAIL = 50;
   /** Maximum wall-clock seconds to spend on thumbnail generation before returning the save result. */
   private static final long THUMBNAIL_TIMEOUT_SECONDS = 5;
   /** Dedicated executor for thumbnail I/O — keeps blocking work off ForkJoinPool.commonPool(). */
   private static final ExecutorService THUMBNAIL_EXECUTOR =
      Executors.newVirtualThreadPerTaskExecutor();
}
