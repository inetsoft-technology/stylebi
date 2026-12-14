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

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.SecurityException;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.ConditionList;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.OutputVSAssembly;
import inetsoft.uql.viewsheet.DynamicBindableVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.web.wiz.WizUtil;
import inetsoft.web.wiz.model.CloseViewsheetRequest;
import inetsoft.web.wiz.model.OpenViewsheetResult;
import inetsoft.web.wiz.model.VerifyViewsheetResult;
import inetsoft.web.wiz.service.WizVisualizationService;
import inetsoft.web.wiz.service.WizVsService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

@Validated
@RestController
@RequestMapping("/api/wiz")
public class ViewsheetRuntimeController {

   public ViewsheetRuntimeController(ViewsheetService viewsheetService,
                                     WizVsService wizVsService,
                                     SecurityEngine securityEngine)
   {
      this.viewsheetService = viewsheetService;
      this.wizVsService = wizVsService;
      this.securityEngine = securityEngine;
   }

   /**
    * Opens a temporary wiz runtime viewsheet for the given asset entry identifier.
    * The returned runtime ID can be passed to subsequent createViewsheet calls to
    * append assemblies to the existing viewsheet.
    *
    * @param identifier the asset entry identifier of the viewsheet
    * @param user       the current principal
    * @return the runtime id plus the primary chart assembly name of the opened viewsheet
    */
   @PostMapping(value = "/viewsheet/open", produces = MediaType.APPLICATION_JSON_VALUE)
   public OpenViewsheetResult openViewsheet(@RequestParam("identifier") String identifier,
                                            @RequestParam(value = "sampleMaxRows", required = false) Integer sampleMaxRows,
                                            Principal user) throws Exception
   {
      AssetEntry entry = AssetEntry.createAssetEntry(identifier);

      if(entry == null) {
         throw new IllegalArgumentException("Invalid viewsheet identifier: " + identifier);
      }

      String path = entry.getPath();

      // VISUALIZATION_ROOT_FOLDER_PATH holds the viewsheets used by wiz session messages.
      // VISUALIZATION_COMPONENTS_FOLDER_PATH holds standalone saved visualizations that are
      // visible in the Wiz Portal Visualizations tab and can be combined into a Dashboard.
      // Both are reopened through this endpoint: session viewsheets when loading a conversation,
      // and saved visualizations on reload_saved_visualization / the companion viewer (wiz-services
      // savedVisualizationService.openSaved posts the COMPONENTS-folder identifier here). Accept
      // either folder — restricting to ROOT alone rejects every saved chart (blank viewer); see #3901.
      if(path == null ||
         !(path.startsWith(WizVisualizationService.VISUALIZATION_ROOT_FOLDER_PATH + "/") ||
           path.startsWith(WizVisualizationService.VISUALIZATION_COMPONENTS_FOLDER_PATH + "/")))
      {
         throw new IllegalArgumentException(
            "Viewsheet is not in the managed visualizations folder: " + path);
      }

      // Action-level gate ("Visual Composer -> Data Viewsheet"): the managed-folder path check
      // above is an asset-path scoping restriction, not the action permission itself. Enforced
      // here for consistency/defense-in-depth with the other viewsheet-opening entry points
      // (ComposerViewsheetController, OpenViewsheetController, VSWizardDialogController), even
      // though in practice this endpoint only reopens entries wiz itself already created.
      if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(Catalog.getCatalog().getString(
            "composer.authorization.permissionDenied"));
      }

      String runtimeId = viewsheetService.openViewsheet(entry, user, true);

      OpenViewsheetResult result = new OpenViewsheetResult();
      result.setRuntimeId(runtimeId);

      VSAssembly assembly = findChartAssembly(runtimeId, user);

      if(assembly != null) {
         result.setAssemblyName(assembly.getName());
         result.setBinding(wizVsService.collectFlatBinding(assembly));
         result.setHasCondition(hasPreCondition(assembly));
      }

      // #75486: make a reopened saved viz re-bindable in place. Return its base worksheet
      // identifier (update_binding re-runs autoBinding against this worksheet), and ensure the
      // runtime carries WizInfo — a plain reopen does not configure it, so getValidatedViewsheet
      // would otherwise reject the re-bind with "Runtime Viewsheet does not have WizInfo
      // configured". These viewsheets live in the managed wiz folders (validated above), so marking
      // the reopened runtime as a wiz visualization is correct. Idempotent: only set when missing.
      try {
         RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, user);
         Viewsheet vs = rvs != null ? rvs.getViewsheet() : null;

         if(vs != null) {
            if(vs.getBaseEntry() != null) {
               result.setWorksheetIdentifier(vs.getBaseEntry().toIdentifier());
            }

            if(vs.getWizInfo() == null) {
               vs.setWizInfo(new Viewsheet.WizInfo(true, null, null));
            }

            result.setHasFilterControls(WizVsService.hasFilterControls(vs));
         }
      }
      catch(Exception ex) {
         log.warn("Could not configure reopened wiz runtime {} for re-binding: {}", runtimeId, ex.getMessage());
      }

      // #75456: sampled-preview mode for the live viewer. The reopened runtime renders on demand when
      // the browser embeds it; set the source worksheet's design-max cap now (before that render) and
      // drop any pre-rendered full-data result so the embed aggregates at most sampleMaxRows rows.
      // null/<=0 = full data (the default; the persisted worksheet is already uncapped).
      if(sampleMaxRows != null && sampleMaxRows > 0) {
         try {
            RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, user);
            var bws = rvs != null && rvs.getViewsheet() != null
               ? rvs.getViewsheet().getBaseWorksheet() : null;

            if(bws != null) {
               // #75989: per-assembly, so the cap never truncates an injected FK-label lookup and
               // destroys the join matches it exists to preserve.
               WizUtil.applySampledPreviewCap(bws, sampleMaxRows);
               rvs.getViewsheetSandbox().ifPresent(box -> {
                  box.cancelAllQueries();

                  if(assembly != null) {
                     try {
                        box.resetDataMap(assembly.getName());
                     }
                     catch(Exception ignore) {
                     }
                  }
               });
            }
         }
         catch(Exception ex) {
            log.warn("Failed to apply sampled-preview cap on open: {}", ex.getMessage());
         }
      }

      return result;
   }

   /**
    * Verify that a saved visualization actually renders: open it into a throwaway runtime,
    * execute its chart server-side, and report whether it produced data (hasData + rowCount).
    * When the underlying query failed, the real data-source cause is returned in {@code error}
    * (hasData=false) rather than thrown — a failed render is the answer, not an exception.
    * The runtime is always closed before returning, so this is non-destructive and does not
    * affect the caller's active chart.
    *
    * @param identifier the asset entry identifier of the saved visualization
    * @param user       the current principal
    * @return the verification result (hasData, rowCount, optional error)
    */
   @PostMapping(value = "/viewsheet/verify", produces = MediaType.APPLICATION_JSON_VALUE)
   public VerifyViewsheetResult verifyViewsheet(@RequestParam("identifier") String identifier,
                                                @RequestParam(value = "sampleMaxRows", required = false) Integer sampleMaxRows,
                                                Principal user) throws Exception
   {
      AssetEntry entry = AssetEntry.createAssetEntry(identifier);

      if(entry == null) {
         throw new IllegalArgumentException("Invalid viewsheet identifier: " + identifier);
      }

      String path = entry.getPath();

      // Accept the same managed folders as openViewsheet (session + saved-components).
      if(path == null ||
         !(path.startsWith(WizVisualizationService.VISUALIZATION_ROOT_FOLDER_PATH + "/") ||
           path.startsWith(WizVisualizationService.VISUALIZATION_COMPONENTS_FOLDER_PATH + "/")))
      {
         throw new IllegalArgumentException(
            "Viewsheet is not in the managed visualizations folder: " + path);
      }

      // Action-level gate ("Visual Composer -> Data Viewsheet"), mirroring openViewsheet.
      // verify is the more sensitive sibling — it opens the runtime AND executes the chart's
      // query, returning hasData/rowCount — so it must not be more permissive than open.
      if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(Catalog.getCatalog().getString(
            "composer.authorization.permissionDenied"));
      }

      VerifyViewsheetResult result = new VerifyViewsheetResult();
      result.setViewsheetIdentifier(identifier);

      String runtimeId = viewsheetService.openViewsheet(entry, user, true);

      try {
         VSAssembly assembly = findChartAssembly(runtimeId, user);

         if(assembly == null) {
            result.setError("No chart assembly found in the saved visualization");
            return result;
         }

         result.setAssemblyName(assembly.getName());

         RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, user);

         if(rvs == null) {
            result.setError("Runtime viewsheet not found after open");
            return result;
         }

         if(sampleMaxRows != null && sampleMaxRows > 0) {
            try {
               var bws = rvs.getViewsheet() != null ? rvs.getViewsheet().getBaseWorksheet() : null;

               if(bws != null) {
                  // #75989: see applySampledPreviewCap — a worksheet-wide cap here reported a perfectly
                  // good saved chart as rendering NO data, i.e. as a broken save.
                  WizUtil.applySampledPreviewCap(bws, sampleMaxRows);
               }
            }
            catch(Exception ex) {
               log.warn("Failed to apply sampled-preview cap on verify: {}", ex.getMessage());
            }
         }

         try {
            // getVGraphPair (used by verifyChartData) only supports ChartVSAssembly - it casts
            // unconditionally and throws ClassCastException on a Table/Crosstab assembly, which
            // findChartAssembly's first-assembly fallback can legitimately hand back for a saved
            // "table"/"crosstab" wiz visualization. Route those through the TableLens-based path.
            //
            // A THIRD case, previously missing: OutputVSAssembly (Gauge, Text) is neither a chart
            // nor a table -- it has no TableLens at all, so the old two-way branch silently routed
            // it into verifyTableData, which found no table and reported hasData=false, rowCount=0
            // unconditionally. Every saved Gauge/Text visualization verified as "broken" even when
            // it rendered a real value moments earlier. See verifyOutputData's own doc.
            WizVsService.VerifyResult vr = assembly instanceof ChartVSAssembly
               ? wizVsService.verifyChartData(rvs, assembly.getName())
               : assembly instanceof OutputVSAssembly
               ? wizVsService.verifyOutputData(rvs, assembly.getName())
               : wizVsService.verifyTableData(rvs, assembly.getName());
            result.setHasData(vr.hasData());
            result.setRowCount(vr.rowCount());
         }
         catch(IllegalArgumentException e) {
            // Failed query: surface the real data-source cause instead of throwing.
            result.setHasData(false);
            result.setError(e.getMessage());
         }

         return result;
      }
      finally {
         try {
            viewsheetService.closeViewsheet(runtimeId, user);
         }
         catch(Exception ignore) {
            log.warn("Failed to close runtime [{}] after verify", runtimeId);
         }
      }
   }

   /**
    * Does the reopened chart carry a row-restricting pre-condition (a filter)?
    *
    * <p>Reported so a caller reopening a saved chart can tell a FILTERED chart from an unfiltered one.
    * Without it the plugin's active-chart state defaulted to "no filter" for every reopened chart, and
    * then advised merging into that empty model and calling apply_filter — which REPLACES the whole
    * filter, so following the advice silently erased a filter the chart really had.
    *
    * <p>A boolean, not the condition itself: reporting the full model back would need a
    * ConditionList -> VisualizationConditionModel reverse conversion that does not exist. Knowing a
    * filter is THERE is enough to stop the caller from destroying it unknowingly.
    */
   private boolean hasPreCondition(VSAssembly assembly) {
      if(!(assembly instanceof DynamicBindableVSAssembly dataAsm)) {
         return false;
      }

      ConditionList cond = dataAsm.getPreConditionList();

      return cond != null && !cond.isEmpty();
   }

   /**
    * Resolve the primary chart assembly of an opened runtime so callers can drive
    * filter/browse-data/embed (and echo its binding) without a separate lookup. Prefers a
    * chart assembly; falls back to the first assembly. Returns null if it cannot be
    * determined (non-fatal).
    */
   private VSAssembly findChartAssembly(String runtimeId, Principal user) {
      try {
         RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, user);
         Viewsheet vs = rvs != null ? rvs.getViewsheet() : null;
         Assembly[] assemblies = vs != null ? vs.getAssemblies() : null;

         if(assemblies == null || assemblies.length == 0) {
            return null;
         }

         for(Assembly a : assemblies) {
            if(a instanceof ChartVSAssembly chart) {
               return chart;
            }
         }

         // No chart found: fall back to the first assembly if it's a VSAssembly. A non-VSAssembly
         // first assembly yields null (the response omits the binding) rather than a name we can't use.
         return assemblies[0] instanceof VSAssembly vsa ? vsa : null;
      }
      catch(Exception e) {
         log.warn("Could not resolve primary chart assembly for runtime {}: {}", runtimeId, e.getMessage());
         return null;
      }
   }

   /**
    * Closes the runtime viewsheet identified by the given runtime ID.
    *
    * @param request body containing the runtimeId returned by {@link #openViewsheet}
    * @param user    the current principal
    */
   @PostMapping("/viewsheet/close")
   public void closeViewsheet(@Valid @RequestBody CloseViewsheetRequest request,
                              Principal user) throws Exception
   {
      if(Tool.isEmptyString(request.getRuntimeId())) {
         throw new IllegalArgumentException("runtimeId must not be empty");
      }

      viewsheetService.closeViewsheet(request.getRuntimeId(), user);
   }

   private final ViewsheetService viewsheetService;
   private final WizVsService wizVsService;
   private final SecurityEngine securityEngine;
   private static final Logger log = LoggerFactory.getLogger(ViewsheetRuntimeController.class);
}
