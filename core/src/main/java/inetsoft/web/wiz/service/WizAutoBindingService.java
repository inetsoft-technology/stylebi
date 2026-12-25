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
import inetsoft.report.composition.ExpiredSheetException;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.internal.graph.ChangeChartTypeProcessor;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TableDataVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.graph.aesthetic.*;
import inetsoft.uql.viewsheet.graph.aesthetic.ColorPalettes;
import java.awt.Color;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.SecurityException;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.web.adhoc.model.FormatInfoModel;
import inetsoft.web.vswizard.handler.SyncChartHandler;
import inetsoft.web.vswizard.handler.VSWizardBindingHandler;
import inetsoft.web.vswizard.model.VSWizardData;
import inetsoft.web.vswizard.model.recommender.*;
import inetsoft.web.vswizard.recommender.ChartRecommenderUtil;
import inetsoft.web.vswizard.recommender.VSDefaultRecommendationFactory;
import inetsoft.web.vswizard.recommender.WizardRecommenderUtil;
import inetsoft.web.vswizard.recommender.chart.ChartCombinationUtil;
import inetsoft.web.vswizard.recommender.chart.ChartPreference;
import inetsoft.web.vswizard.recommender.chart.ChartTypeFilter;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.vswizard.service.VSWizardTemporaryInfoService;
import inetsoft.uql.viewsheet.graph.Calculator;
import inetsoft.web.binding.model.graph.CalculateInfo;
import inetsoft.web.wiz.binding.ChartBindingService;
import inetsoft.web.wiz.BindingFieldSettings;
import inetsoft.web.wiz.WizUtil;
import inetsoft.web.wiz.model.*;
import inetsoft.web.wiz.model.BindingInfo;
import inetsoft.web.wiz.viewsheet.WizFormatChecks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.awt.*;
import java.security.Principal;
import java.util.*;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class WizAutoBindingService {
   public WizAutoBindingService(ViewsheetService viewsheetService,
                                AssetRepository engine,
                                VSWizardTemporaryInfoService temporaryInfoService,
                                VSWizardBindingHandler bindingHandler,
                                VSDefaultRecommendationFactory defaultRecommendationFactory,
                                WizVsService wizVsService,
                                SecurityEngine securityEngine,
                                SyncChartHandler syncChartHandler)
   {
      this.viewsheetService = viewsheetService;
      this.engine = engine;
      this.temporaryInfoService = temporaryInfoService;
      this.bindingHandler = bindingHandler;
      this.defaultRecommendationFactory = defaultRecommendationFactory;
      this.wizVsService = wizVsService;
      this.securityEngine = securityEngine;
      this.syncChartHandler = syncChartHandler;
   }

   public AutoBindingResponse autoBinding(AutoBindingRequest request, Principal user)
      throws Exception
   {
      return autoBindingInternal(request, user, false);
   }

   /**
    * Whether a cached recommendation (auto-binding) runtime can still be reused. The recommendation
    * runtime is a transient temp viewsheet with no durable asset, so a reaped one cannot be restored
    * and must be replaced; returns false for a gone/expired id so the caller mints a fresh one.
    */
   public boolean isRecommendationRuntimeReusable(String autoBindingRuntimeId, Principal user) throws Exception {
      try {
         return viewsheetService.getViewsheet(autoBindingRuntimeId, user) != null;
      }
      catch(ExpiredSheetException ex) {
         LOG.debug("Recommendation runtime [{}] expired; will mint a fresh one", autoBindingRuntimeId);
         return false;
      }
   }

   private AutoBindingResponse autoBindingInternal(AutoBindingRequest request, Principal user,
                                                   boolean skipExecution)
      throws Exception
   {
      // Action-level gate ("Visual Composer -> Data Viewsheet"): this method may open a brand-new
      // temporary viewsheet via viewsheetService.openTemporaryViewsheet below. It is reachable from
      // two public entry points — autoBinding() directly, and changeType()'s fallback when its
      // cached recommendation runtime is missing/expired — so the check is enforced here, at the
      // single choke point both paths share, rather than duplicated in each caller.
      if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(Catalog.getCatalog().getString(
            "composer.authorization.permissionDenied"));
      }

      List<SimpleFieldInfo> fieldConfigs = request.getFieldConfigs() != null
         ? request.getFieldConfigs() : Collections.emptyList();
      String worksheetId = request.getWorksheetId();

      // Which fields to bind, most specific statement first:
      //
      //   1. the caller's fieldConfigs — the authoritative list;
      //   2. else the binding of the chart named by assemblyName — "re-bind THAT chart";
      //   3. else the binding of the output viewsheet's PRIMARY chart — "re-bind the active chart",
      //      which is what a nameless call already means everywhere else in this API;
      //   4. else every visible column of the worksheet table, and let the recommender choose.
      //
      // findWizTargetAssembly resolves 2 and 3 together (named, else primary) and returns null when
      // there is no output viewsheet to look in at all — a first-time create, which lands on 4.
      //
      // The recommender-reslot path is what needs this: switching to a non-Cartesian type re-binds
      // through here purely to get the fields re-slotted, and carries no fieldConfigs of its own, so the
      // rebind was against the whole worksheet table — every column of it, not merely the wrong chart's.
      // The chart being re-bound is the only statement of which fields were meant.
      //
      // Same reverse map and the same limitation as changeType's rebuild — a binding whose aggregation
      // was pushed to the worksheet reads back in its pushed form (formula NONE, date level cleared).
      VSAssembly sourceAssembly = fieldConfigs.isEmpty()
         ? wizVsService.findWizTargetAssembly(request.getWizRuntimeId(),
                                              request.getViewsheetIdentifier(),
                                              request.getAssemblyName(), user)
         : null;
      // That chart's own worksheet table, unless the caller named one: a conversation's worksheet
      // accumulates a table per rebuild generation, and its columns must be read from the table that
      // chart is actually bound to.
      String requestedTableName = request.getWsTableName();
      String wsTableName = !Tool.isEmptyString(requestedTableName)
         ? requestedTableName : sourceTableName(sourceAssembly);
      boolean derivedTableName = Tool.isEmptyString(requestedTableName)
         && !Tool.isEmptyString(wsTableName);

      // Phase 1: resolve or create the recommendation RVS.
      String autoBindingRuntimeId = request.getAutoBindingRuntimeId();
      boolean createdAutoBindingRvs = false;

      // A cached recommendation runtime that has been reaped (TTL/restart) cannot be reused, and unlike
      // the chart's viewsheet it has no durable asset to restore from — so treat an expired id as
      // absent and mint a fresh one below (mirrors changeType's fallback). Without this, a later
      // update_binding on an expired recommendation runtime would fail outright.
      if(!Tool.isEmptyString(autoBindingRuntimeId)
         && !isRecommendationRuntimeReusable(autoBindingRuntimeId, user))
      {
         autoBindingRuntimeId = null;
      }

      if(Tool.isEmptyString(autoBindingRuntimeId)) {
         Viewsheet.WizInfo wizInfo = new Viewsheet.WizInfo(true, null, null);
         // worksheetId is the worksheet's full asset IDENTIFIER (e.g. "1^2^__NULL__^path^org"),
         // not a bare path — parse it with createAssetEntry, else getSheet finds nothing and the
         // recommender gets an empty worksheet (zero recommendations).
         AssetEntry wsEntry = !Tool.isEmptyString(worksheetId)
            ? AssetEntry.createAssetEntry(worksheetId)
            : null;
         autoBindingRuntimeId = viewsheetService.openTemporaryViewsheet(null, wsEntry, user, wizInfo);
         createdAutoBindingRvs = true;
      }

      boolean succeeded = false;

      try {
         // Always re-initialize so tempChart state is clean regardless of reuse.
         temporaryInfoService.initTemporary(autoBindingRuntimeId, user, new Point(0, 0));
         RuntimeViewsheet rvs = viewsheetService.getViewsheet(autoBindingRuntimeId, user);
         VSTemporaryInfo tempInfo = rvs.getVSTemporaryInfo();

         String tableName = null;
         List<ColumnRef> worksheetColumns = new ArrayList<>();

         if(!Tool.isEmptyString(worksheetId)) {
            AssetEntry wsEntry = AssetEntry.createAssetEntry(worksheetId);

            try {
               AbstractSheet sheet = engine.getSheet(wsEntry, user, true, AssetContent.ALL);

               if(sheet instanceof Worksheet ws) {
                  WSAssembly primary = null;

                  if(Tool.isEmptyString(wsTableName)) {
                     primary = ws.getPrimaryAssembly();
                  }
                  else {
                     primary = (WSAssembly) ws.getAssembly(wsTableName);

                     // A DERIVED name can point at a table a later rebuild generation replaced and the
                     // orphan cleanup then removed. The caller never asked for that table, so fall back
                     // to the primary rather than reading no columns at all — which would leave the
                     // recommender with nothing and turn a re-bind that used to succeed (on the whole
                     // table) into a hard failure. A name the CALLER supplied stays strict.
                     if(primary == null && derivedTableName) {
                        LOG.warn("Chart '{}' is bound to worksheet table '{}', which no longer exists; " +
                                 "reading columns from the primary table instead.",
                                 sourceAssembly.getName(), wsTableName);
                        primary = ws.getPrimaryAssembly();
                     }
                  }

                  if(primary instanceof TableAssembly ta) {
                     tableName = primary.getName();
                     // An aggregating table exposes its aggregate-output columns (the group/aggregate
                     // aliases) ONLY in the public selection; the private selection still holds the
                     // pre-aggregation base columns. Read public for those so the aggregated columns
                     // are bindable (e.g. an aggregate-only mirror). The aggregate FLAG is not reliable
                     // here — the wiz worksheet-construction flow sets aggregateInfo without calling
                     // setAggregate(true) — so key off a non-empty aggregateInfo, not isAggregate().
                     // Non-aggregating tables keep using the private selection so visibility flags set
                     // by applyFieldVisibility (which writes to the private selection) are honored; the
                     // public selection is regenerated only from visible private columns, so visibility
                     // is preserved for the aggregating case as well.
                     AggregateInfo aggInfo = ta.getAggregateInfo();
                     boolean aggregating = aggInfo != null && !aggInfo.isEmpty();
                     ColumnSelection cs = ta.getColumnSelection(aggregating);

                     for(int i = 0; i < cs.getAttributeCount(); i++) {
                        DataRef ref = cs.getAttribute(i);

                        if(ref instanceof ColumnRef colRef && colRef.isVisible()) {
                           worksheetColumns.add(colRef);
                        }
                     }
                  }
               }
            }
            catch(Exception e) {
               // a refusal is not a worksheet that failed to load: saying so is what the caller
               // needs, and an empty recommendation would hide it
               inetsoft.web.wiz.WizPermissionDeniedException denied =
                  inetsoft.web.wiz.WizPermissionDeniedException.translate(e);

               if(denied != null) {
                  throw denied;
               }

               LOG.warn("Failed to load worksheet '{}': {}", worksheetId, e.getMessage());
            }
         }

         if(sourceAssembly != null) {
            fieldConfigs = derivedFieldConfigsWithin(sourceAssembly, worksheetColumns);
         }

         Map<String, SimpleFieldInfo> configMap = new KindSplitConfigMap(fieldConfigs);

         final String tableNameFinal = tableName;
         List<ColumnRef> bindColumns =
            selectBindColumns(worksheetColumns, configMap);

         AssetEntry[] entries = bindColumns.stream()
            .map(col -> buildEntryFromColumn(col, worksheetId, tableNameFinal, configMap))
            .toArray(AssetEntry[]::new);

         bindTempFields(rvs, entries, tempInfo, tableName);

         VSChartInfo tempChartInfo = tempInfo.getTempChart().getVSChartInfo();
         applyFieldConfigs(tempChartInfo, configMap);

         String vizType = request.getVisualizationType();
         List<ExplicitBinding> explicitBindings = request.getExplicitBindings();
         // Fail fast on impossible pins (unknown slot/field, measure→dimension-only slot, etc.)
         // before running the recommender, so the caller gets a structured 400.
         validateExplicitBindings(explicitBindings, configMap, entries);
         ChartPreference pref = buildChartPreference(explicitBindings);
         VSWizardData wizardData = new VSWizardData(entries, tempInfo, pref);
         VSRecommendationModel model = defaultRecommendationFactory.recommend(wizardData, rvs, user);
         tempInfo.setRecommendationModel(model);

         // Phase 2: select the primary recommendation and create the configured assembly.
         List<VSObjectRecommendation> recommendations = Collections.emptyList();
         VSObjectRecommendation selectedRec = null;
         VSAssembly primaryAssembly = null;
         // #75460: set when an explicit chart type the recommender substituted away is force-applied,
         // so the response reports the honored type and skips the "not feasible" substitution note.
         String forcedTypeName = null;

         if(model != null) {
            recommendations = model.getRecommendationList().stream()
               .filter(r -> !(r instanceof VSFilterRecommendation))
               .collect(Collectors.toList());

            String intentCategory = request.getIntentCategory();
            selectedRec = selectPrimaryRecommendation(model, vizType, explicitBindings, intentCategory);

            // Strict pins: when explicit bindings are present and the selected chart has NO
            // pin-satisfying candidate (prefInfos empty/null — the constraints filter rejected every
            // combination for these fields), there is no honest placement. Fail with a 400 rather
            // than rendering an unconstrained chart that ignores the pins.
            if(explicitBindings != null && !explicitBindings.isEmpty()
               && selectedRec instanceof VSChartRecommendation vcr
               && (vcr.getPrefInfos() == null || vcr.getPrefInfos().isEmpty()))
            {
               // The conflict is between the pins AS A SET — any single pin may be valid on
               // its own — so report all of them rather than blaming the first.
               List<UnsatisfiableBindingException.Pin> pins = explicitBindings.stream()
                  .map(b -> new UnsatisfiableBindingException.Pin(b.getRole(), b.getField()))
                  .collect(Collectors.toList());
               throw new UnsatisfiableBindingException(pins,
                  "no chart combination supports this placement for the bound fields");
            }

            // Mirror the wizard path: call updatePrimaryAssembly on autoBindingRvs so it gets
            // the same full setup (calc field registration, format, legend, temp assembly cleanup).
            if(selectedRec != null) {
               primaryAssembly = refreshVisualizationBinding(selectedRec, rvs, user);

               // The recommender rebuilds dimensions without the temp chart's ranking/aggregate
               // config, so re-apply fieldConfigs to the RENDERED binding before it executes.
               if(primaryAssembly instanceof ChartVSAssembly chartAsm && chartAsm.getVSChartInfo() != null) {
                  // Honor an explicit chart type the recommender substituted away (no pins in play;
                  // the pinned case is governed by the strict-pins guard above). Convert before
                  // applying fieldConfigs so the aggregate/ranking/format land on the final binding.
                  if(vizType != null && isChartVizType(vizType)
                     && (explicitBindings == null || explicitBindings.isEmpty())
                     && !requestedTypeAvailable(vizType, model, false))
                  {
                     forcedTypeName = applyForcedChartType(chartAsm, vizType);
                  }

                  applyFieldConfigs(chartAsm.getVSChartInfo(), configMap);
                  ChartBindingService.requireCalculatorShiftsLand(chartAsm.getVSChartInfo());
                  applyAxisTitlesFromFieldConfigs(chartAsm, configMap);
                  // Strictly after both passes above: each looks its config up by the ref's current
                  // column value, which this rewrites back to the "$(ComponentName)" literal so the
                  // rebuilt chart keeps FOLLOWING the Form component rather than freezing to whatever
                  // the reference resolved to during the rebuild (#76641). Carried across a type
                  // change for the same reason syncHighlightOnTypeChange carries a highlight.
                  restoreChartDynamicColumnValues(chartAsm.getVSChartInfo(), configMap);
               }
               // The crosstab recommender decides row/col header placement itself and ignores
               // rows/cols pins (ChartPreference, the only pin channel into the recommender, models
               // chart slots — x/y/color/... — not rows/cols). Honor those pins here by moving the
               // pinned fields into the row- vs column-header groups on the rendered binding.
               else if(primaryAssembly instanceof CrosstabVSAssembly crosstabAsm &&
                       crosstabAsm.getVSCrosstabInfo() != null)
               {
                  applyCrosstabHeaderPins(crosstabAsm.getVSCrosstabInfo(), explicitBindings);
                  // Mirror the chart branch's applyFieldConfigs() call above: the crosstab
                  // recommender builds its own aggregate formula for each measure (its generic
                  // per-type default, e.g. Sum for any numeric column) independent of what the
                  // caller's fieldConfigs actually resolved — same root cause changeType() had to
                  // guard against (see ChangeTypeRequest.fieldConfigs), just reachable here too on
                  // a FRESH autoBinding call that resolves straight to a crosstab.
                  applyCrosstabAggregateFormulas(crosstabAsm.getVSCrosstabInfo(), configMap);
               }

               // Also record them on the TEMP CHART, not only on the rendered assembly above. The
               // rendered assembly is thrown away by the next rebuild-from-recommendation (changeType,
               // a reslot, a reopen); the temp chart is what every later recommendation clones its
               // x/y refs from, so this is what makes a ranking/sort/date-level outlive a type switch.
               // Applies to the crosstab branch too — the temp chart is always a chart, and it is the
               // same field settings either way.
               applyFieldConfigsToTempChart(rvs, configMap);
            }
         }

         // Phase 3: place primary into the output viewsheet.
         CreateViewsheetResult visualizationResult = null;

         if(selectedRec != null && !Tool.isEmptyString(worksheetId)) {
            VisualizationConfig sourceConfig = new VisualizationConfig();
            VisualizationConfig.DataSource ds = new VisualizationConfig.DataSource();
            ds.setSource(worksheetId);
            sourceConfig.setData(ds);

            CreateVisualizationModel vsModel = new CreateVisualizationModel();
            vsModel.setConfig(sourceConfig);
            vsModel.setPrimaryAssembly(primaryAssembly);
            vsModel.setRuntimeId(request.getWizRuntimeId());
            vsModel.setViewsheetIdentifier(request.getViewsheetIdentifier());
            // #75456: carry the data-mode (full vs sampled) into the render so the chart aggregates
            // the chosen amount of data; null/<=0 = full (the agent always omits this).
            vsModel.setSampleMaxRows(request.getSampleMaxRows());
            vsModel.setCopy(request.isCopy());
            vsModel.setAssemblyName(request.getAssemblyName());
            vsModel.setSyncConfigs(request.isSyncConfigs());
            // Only changeType's rebuild branch sets this — a chart it replaces may carry a filter the
            // user must not lose to a type switch. See AutoBindingRequest.isKeepCondition().
            vsModel.setKeepCondition(request.isKeepCondition());

            WizVsService.PostAssemblyHook hook = (wizRvs, asm) -> {
               if(asm instanceof ChartVSAssembly) {
                  WizardRecommenderUtil.syncCalcFields(rvs.getViewsheet(), wizRvs.getViewsheet());
               }
            };

            visualizationResult = skipExecution
               ? wizVsService.createViewsheetSkipExecution(vsModel, user, hook)
               : wizVsService.createViewsheet(vsModel, user, hook);

            // createViewsheet only sets runtimeId when it creates a new RVS.
            // Back-fill it so the client always receives the effective wizRuntimeId.
            if(Tool.isEmptyString(visualizationResult.getRuntimeId())) {
               visualizationResult.setRuntimeId(request.getWizRuntimeId());
            }

            // Readability warnings: a PINNED aesthetic dimension whose cardinality exceeds the slot
            // cap renders but may be unreadable. The recommender already respected caps on UNPINNED
            // slots, so warn only for pinned ones. Honored stays true — we kept the user's pin.
            if(explicitBindings != null && !explicitBindings.isEmpty()
               && primaryAssembly instanceof ChartVSAssembly chartAsm
               && chartAsm.getVSChartInfo() != null
               && visualizationResult.getBinding() != null)
            {
               addReadabilityWarnings(visualizationResult.getBinding(), chartAsm.getVSChartInfo(),
                                      explicitBindings, entries);
            }
         }

         // The temp chart, and the recommendation model generated from it, now describe THIS assembly.
         // Recording which one lets a later changeType aimed at a DIFFERENT chart (an earlier history
         // card) see that both are stale for its target and rebuild them from it, instead of silently
         // rendering this chart's binding under that card's name. Cleared when nothing was placed — a
         // leftover name must never be mistaken for a match, and initTemporary reuses this object.
         tempInfo.setWizSourceAssemblyName(
            visualizationResult == null ? null : visualizationResult.getAssemblyName());

         // Phase 4: build response.
         RecommendedVisualization primary = recommendationToVisualization(selectedRec, entries, worksheetId);

         // When we force-applied an explicit type (#75460), report the honored type, not the
         // recommender's substitute that `primary` was derived from.
         if(forcedTypeName != null && primary != null) {
            primary.setVisualizationType(forcedTypeName);
         }

         AutoBindingResponse resp = new AutoBindingResponse();
         resp.setRecommendations(recommendations);
         resp.setPrimary(primary);
         resp.setAutoBindingRuntimeId(autoBindingRuntimeId);
         resp.setVisualizationResult(visualizationResult);
         resp.setCandidates(buildChartTypeCandidates(recommendations));
         resp.setFieldCardinalities(buildFieldCardinalities(entries));

         // Tell the caller when a requested type could not be honored, so it can explain the
         // substitution to the user instead of the swap happening silently.
         boolean pinsPresent = explicitBindings != null && !explicitBindings.isEmpty();

         if(vizType != null && primary != null && forcedTypeName == null
            && !requestedTypeAvailable(vizType, model, pinsPresent)) {
            resp.setSelectionNote(pinsPresent
               ? "Requested chart type '" + vizType + "' has no candidate honoring the explicit " +
                 "bindings; used '" + primary.getVisualizationType() + "' instead."
               : "Requested chart type '" + vizType + "' is not feasible for this data; used '" +
                 primary.getVisualizationType() + "' instead.");
         }

         succeeded = true;
         return resp;
      }
      finally {
         // The recommendation RVS (autoBindingRuntimeId) is kept alive for client reuse.
         // Only clean up when we created it this call but failed before returning the ID.
         if(!succeeded && createdAutoBindingRvs) {
            try {
               temporaryInfoService.destroyTemporary(autoBindingRuntimeId, user);
            }
            catch(Exception e) {
               LOG.warn("Failed to destroy temp viewsheet info [{}]: {}", autoBindingRuntimeId, e.getMessage());
            }

            try {
               viewsheetService.closeViewsheet(autoBindingRuntimeId, user);
            }
            catch(Exception e) {
               LOG.warn("Failed to close temp viewsheet [{}]: {}", autoBindingRuntimeId, e.getMessage());
            }
         }
      }
   }

   // ── AssetEntry building ──────────────────────────────────────────────────────

   private AssetEntry buildEntryFromColumn(ColumnRef col, String wsPath, String tableName,
                                           Map<String, SimpleFieldInfo> configMap) {
      String alias = col.getAlias();
      String colName = (alias != null && !alias.isEmpty()) ? alias : col.getAttribute();
      String path = (wsPath != null && tableName != null)
         ? wsPath + "/" + tableName + "/" + colName : colName;

      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.COLUMN, path, null);
      entry.setProperty("assembly", tableName != null ? tableName : "");
      entry.setProperty("attribute", colName);

      String dtype = col.getDataType() != null ? col.getDataType() : XSchema.STRING;
      entry.setProperty("dtype", dtype);

      // The caller's fieldConfig is authoritative about dimension vs measure. Honor it: a declared
      // measure (e.g. DistinctCount/Count over a string id) is a measure regardless of operand
      // type — otherwise the recommender would classify it by dtype, treat the aggregated id as a
      // high-cardinality dimension, and degrade the chart to a raw table. A declared dimension
      // (e.g. a numeric year/code grouped as a category) is likewise kept a dimension. Fall back
      // to the dtype heuristic only when the field has no explicit config.
      SimpleFieldInfo fc = configMap != null ? configMap.get(colName) : null;
      boolean isMeasure;

      if(fc instanceof MeasureFieldInfo) {
         isMeasure = true;
      }
      else if(fc instanceof DimensionFieldInfo) {
         isMeasure = false;
      }
      else {
         isMeasure = XSchema.isNumericType(dtype) && !XSchema.isDateType(dtype);
      }

      setRefType(entry, isMeasure);

      // A top-/bottom-N ranking on a dimension means only N values are shown, so its EFFECTIVE
      // cardinality for chart-feasibility is N — not the full distinct count. The recommender runs
      // before fieldConfigs are applied, so record the rank count on the entry; getCardinality caps
      // by it (see ChartRecommenderUtil.getCardinality) so a ranked high-cardinality dimension stays
      // chartable instead of being vetoed down to a table.
      if(fc instanceof DimensionFieldInfo dimFc && dimFc.getRanking() != null) {
         int n = dimFc.getRanking().getRankingN();

         if(n > 0) {
            entry.setProperty("topN", String.valueOf(n));
         }
      }

      return entry;
   }

   private void setRefType(AssetEntry entry, boolean isMeasure) {
      if(isMeasure) {
         // refType=0 carries no DIMENSION bit; CUBE_COL_TYPE=MEASURES has bit 0 set.
         // WizardRecommenderUtil.isDimension checks both conditions, so both must be false
         // for the entry to be treated as a measure.
         entry.setProperty("refType", "0");
         entry.setProperty(AssetEntry.CUBE_COL_TYPE, String.valueOf(AssetEntry.MEASURES));
      }
      else {
         entry.setProperty("refType", String.valueOf(DataRef.DIMENSION));
         entry.setProperty(AssetEntry.CUBE_COL_TYPE, String.valueOf(AssetEntry.DIMENSIONS));
      }
   }

   // ── Apply fieldConfigs to generated ChartRefs ────────────────────────────────

   /**
    * Point the temp chart at the source table, then build its fields. The source has to be set
    * first: updateTemporaryFields stamps each date entry's auto date level ("interval") with a
    * query against the temp chart's source, which finds nothing while the source is still empty,
    * so the recommender would judge every date at the Year default instead of the level the
    * wizard uses (#83127).
    */
   void bindTempFields(RuntimeViewsheet rvs, AssetEntry[] entries, VSTemporaryInfo tempInfo,
                       String tableName)
      throws Exception
   {
      tempInfo.getTempChart().setSourceInfo(bindingHandler.getCurrentSource(entries, tableName));
      bindingHandler.updateTemporaryFields(rvs, entries, tempInfo);
   }

   private void applyFieldConfigs(VSChartInfo chartInfo, Map<String, SimpleFieldInfo> configMap) {
      int chartType = chartInfo.getChartType();

      for(ChartRef ref : chartInfo.getXFields()) {
         applyFieldConfig(ref, configMap, chartType);
      }

      for(ChartRef ref : chartInfo.getYFields()) {
         applyFieldConfig(ref, configMap, chartType);
      }

      // Aesthetics carry the same per-field config (title/format, ranking/aggregate) as x/y.
      applyAestheticFieldConfig(chartInfo.getColorField(), configMap, chartType);
      applyAestheticFieldConfig(chartInfo.getShapeField(), configMap, chartType);
      applyAestheticFieldConfig(chartInfo.getSizeField(), configMap, chartType);
      applyAestheticFieldConfig(chartInfo.getTextField(), configMap, chartType);

      // A multi-style chart carries its aesthetics per measure instead -- a donut puts its category
      // on the measure's own color field (DonutChartFilter.putInside) and has no chart-level one.
      // Empty unless the chart is multi-aesthetic (#78535).
      for(AestheticRef aref : chartInfo.getAggregateAestheticRefs(false)) {
         applyAestheticFieldConfig(aref, configMap, chartType);
      }
   }

   /**
    * Records the caller's field settings on the autoBinding RVS's TEMP CHART x/y refs, in addition to
    * the rendered assembly {@link #applyFieldConfigs(VSChartInfo, Map)} handles.
    *
    * <p>The temp chart is the wizard's durable binding state, and it is what every later
    * recommendation is generated from: {@code ChartCombinationUtil.getChartInfosWithScores} reads
    * {@code temp.getXFields()/getYFields()}, and {@code ChartTypeFilter.getAllRefs(true)} puts a
    * CLONE of each temp ref into every candidate chart info. So a ranking/sort/date-level recorded
    * here is inherited by every candidate of every chart type, for free.
    *
    * <p>Applying the settings only to the rendered assembly is why they used to vanish: the
    * recommender builds its dimensions from AssetEntries ({@code ChartRecommenderUtil.createChartRef}),
    * which carry no ranking, so the next rebuild from a recommendation produced a chart with the
    * user's top-N silently dropped.
    *
    * <p>Best-effort by design — a missing temp chart (an RVS that never went through autoBinding, or
    * an expired one) just means there is nothing to record; the rendered assembly still gets the
    * settings, so the current chart is correct either way.
    */
   void applyFieldConfigsToTempChart(RuntimeViewsheet autoBindingRvs,
                                     Map<String, SimpleFieldInfo> configMap)
   {
      if(autoBindingRvs == null || configMap == null || configMap.isEmpty()) {
         return;
      }

      VSTemporaryInfo tempInfo = temporaryInfoService.getVSTemporaryInfo(autoBindingRvs);
      ChartVSAssembly tempChart = tempInfo == null ? null : tempInfo.getTempChart();

      if(tempChart == null || tempChart.getVSChartInfo() == null) {
         return;
      }

      applyFieldConfigs(tempChart.getVSChartInfo(), configMap);
   }

   /**
    * {@link #applyFieldConfigsToTempChart} against a runtime named by id rather than one already in
    * hand — for the changeType fallback, whose autoBinding RVS is created inside the call it delegates
    * to. Best-effort like its delegate: a runtime that cannot be resolved just records nothing.
    */
   private void recordFieldConfigsOnTempChart(String autoBindingRuntimeId,
                                              Map<String, SimpleFieldInfo> configMap,
                                              Principal user)
   {
      if(Tool.isEmptyString(autoBindingRuntimeId)) {
         return;
      }

      try {
         applyFieldConfigsToTempChart(viewsheetService.getViewsheet(autoBindingRuntimeId, user), configMap);
      }
      catch(Exception e) {
         LOG.warn("Could not record field settings on the temp chart of {}: {}",
                  autoBindingRuntimeId, e.getMessage());
         LOG.debug("temp chart field-settings record stack trace", e);
      }
   }

   /**
    * Restores the temp chart's x/y binding-field settings onto {@code assembly}, matching refs by field
    * name. The read counterpart of {@link #applyFieldConfigsToTempChart}.
    *
    * <p>A FRESH recommendation needs nothing from here — its candidates' x/y refs are already clones of
    * the temp chart's ({@code ChartTypeFilter.getAllRefs(true)}). This exists for {@code changeType()}'s
    * fast path, which reuses the CACHED recommendation model: those candidates were cloned back when
    * autoBinding ran, so they are a snapshot from before every edit made since. If changeType is ever
    * changed to re-run the recommendation instead of reusing the cached model, this call becomes
    * redundant and can go away.
    *
    * <p>Copies ONLY what the temp ref actually carries. Pushing a default-valued temp ref onto a
    * candidate would overwrite the ordering/level the recommender picked for the target type — trading
    * one silent loss for another.
    */
   void applyTempChartFieldSettings(RuntimeViewsheet autoBindingRvs, VSAssembly assembly) {
      if(autoBindingRvs == null || assembly == null) {
         return;
      }

      VSTemporaryInfo tempInfo = temporaryInfoService.getVSTemporaryInfo(autoBindingRvs);
      ChartVSAssembly tempChart = tempInfo == null ? null : tempInfo.getTempChart();

      if(tempChart == null || tempChart.getVSChartInfo() == null) {
         return;
      }

      BindingFieldSettings.restore(
         BindingFieldSettings.refsOf(tempChart), BindingFieldSettings.refsOf(assembly));
   }

   /**
    * Whether the temp chart in {@code tempInfo} — and so the recommendation model generated from it —
    * still describes {@code target}.
    *
    * <p>Two independent checks, both needed:
    * <ul>
    *   <li>the recorded source name, because two charts can bind the same columns and differ only in
    *       their settings (one carries a top-3, the other does not);</li>
    *   <li>the bound columns, because an explicit re-bind ({@code /viewsheet/create} with a config) can
    *       add or drop a column without going through autoBinding at all — the temp chart is then stale
    *       for a chart whose name it legitimately carries.</li>
    * </ul>
    *
    * <p>Returns true when it cannot tell (no temp info, no temp chart, no target). "Cannot tell" must
    * degrade to the pre-existing fast path rather than force a rebuild off state we were unable to read.
    */
   boolean tempChartDescribes(VSTemporaryInfo tempInfo, VSAssembly target) {
      ChartVSAssembly tempChart = tempInfo == null ? null : tempInfo.getTempChart();

      if(tempChart == null || tempChart.getVSChartInfo() == null || target == null) {
         return true;
      }

      return Tool.equals(tempInfo.getWizSourceAssemblyName(), target.getName())
         && BindingFieldSettings.columnKeys(tempChart)
               .equals(BindingFieldSettings.columnKeys(target));
   }

   /**
    * The target assembly's own binding as an {@code AutoBindingRequest.fieldConfigs} list, so a rebuild
    * re-seeds the temp chart from THAT chart rather than from whatever autoBinding last built.
    *
    * <p>{@code WizVsService.collectFlatBinding} already reverse-maps a chart / crosstab / output
    * assembly's refs into {@code DimensionFieldInfo} / {@code MeasureFieldInfo} — both
    * {@code SimpleFieldInfo} subtypes, which is exactly the element type fieldConfigs takes — carrying
    * ranking, sort order, date group level and aggregate formula along with the column names.
    *
    * <p>Empty (never null) when there is no target or it binds nothing readable.
    */
   List<SimpleFieldInfo> deriveFieldConfigs(VSAssembly target) {
      if(target == null) {
         return Collections.emptyList();
      }

      CreateViewsheetResult.FlatBinding binding = wizVsService.collectFlatBinding(target);

      if(binding == null) {
         return Collections.emptyList();
      }

      List<SimpleFieldInfo> configs = new ArrayList<>();

      if(binding.getDimensions() != null) {
         configs.addAll(binding.getDimensions());
      }

      if(binding.getMeasures() != null) {
         configs.addAll(binding.getMeasures());
      }

      return resolveDynamicFieldConfigs(target, configs);
   }

   /**
    * {@link #deriveFieldConfigs} minus the wizard's generated refs, for a rebuild whose list is handed
    * to {@link #selectBindColumns} as authoritative.
    *
    * <p>The recommender pads some charts with refs that are not worksheet columns: a histogram's
    * {@code Range@<measure>} x dimension (a calc field on the rendered chart) and a donut's
    * {@code Total@<measure>} aggregate. Both are rebuilt by the recommender for the types that want
    * them, and {@code selectBindColumns} rejects them as unknown columns. A {@code Range@} dimension
    * is dropped; a {@code Total@} measure duplicates the real measure it totals (same formula), so
    * it is dropped when that measure is bound too and otherwise folded into it. Every other field,
    * including the real measure's own aggregate formula, is kept as derived.
    */
   List<SimpleFieldInfo> deriveRebuildFieldConfigs(VSAssembly target) {
      List<SimpleFieldInfo> derived = deriveFieldConfigs(target);
      Set<String> measureColumns = new HashSet<>();

      for(SimpleFieldInfo fc : derived) {
         if(fc instanceof MeasureFieldInfo && fc.getField() != null &&
            !fc.getField().startsWith(TOTAL_PREFIX))
         {
            measureColumns.add(fc.getField());
         }
      }

      List<SimpleFieldInfo> configs = new ArrayList<>();

      for(SimpleFieldInfo fc : derived) {
         String field = fc == null ? null : fc.getField();

         if(field == null) {
            configs.add(fc);
         }
         else if(fc instanceof DimensionFieldInfo && field.startsWith(RANGE_PREFIX)) {
            continue;
         }
         else if(fc instanceof MeasureFieldInfo mea && field.startsWith(TOTAL_PREFIX)) {
            String base = field.substring(TOTAL_PREFIX.length());

            if(measureColumns.add(base)) {
               mea.setField(base);
               configs.add(mea);
            }
         }
         else {
            configs.add(fc);
         }
      }

      return configs;
   }

   // Wizard-generated ref prefixes (see HistogramChartFilter / DonutChartFilter): not worksheet columns.
   private static final String RANGE_PREFIX = "Range@";
   private static final String TOTAL_PREFIX = "Total@";

   /**
    * Rewrites any "$(ComponentName)" field name in {@code configs} to the worksheet column that
    * reference currently resolves to, remembering the original literal on the config so
    * {@link #restoreChartDynamicColumnValues} / {@link #applyCrosstabAggregateFormulas} can put the
    * dynamic binding back onto the rebuilt ref.
    *
    * <p>Why this is needed at all: {@code collectFlatBinding} builds its dimensions/measures from
    * DESIGN refs ({@code getBindingRefs(false)}), and a dimension's/aggregate's design value is
    * literally {@code "$(RadioButton2)"} for a dynamically bound field (see
    * {@code VSDimensionRef#getGroupColumnValue}, {@code VSAggregateRef#getColumnValue} -- both return
    * {@code DynamicValue#getDValue}). Only the {@code slots} map prefers RT refs, so the literal
    * reaches the column-existence gates below. It matches no worksheet column, so without this the
    * field is either rejected outright or filtered out of the rebuild and silently lost (#76641).
    *
    * <p>Mutates the configs in place, which is safe here: {@code collectFlatBinding} builds a fresh
    * {@code FieldInfo} per call ({@code WizFieldInfoFactory} constructs new instances and caches
    * nothing), so these objects are this rebuild's alone and are not the ones the wiz API echoes as
    * {@code binding.dimensions[]} / {@code binding.measures[]}.
    *
    * <p>Best-effort. A ref whose runtime value was never populated (a cold RVS, which
    * {@code collectFlatBinding}'s own javadoc warns about) resolves back to the literal; it is left
    * as-is and the tolerant gates keep it from failing the call.
    */
   private List<SimpleFieldInfo> resolveDynamicFieldConfigs(VSAssembly target,
                                                            List<SimpleFieldInfo> configs)
   {
      Map<String, String> resolved = dynamicColumnResolutions(target);

      if(resolved.isEmpty()) {
         return configs;
      }

      for(SimpleFieldInfo config : configs) {
         String dynamicValue = config == null ? null : config.getField();
         String column = dynamicValue == null ? null : resolved.get(dynamicValue);

         if(column != null) {
            config.setField(column);
            config.setDynamicColumnValue(dynamicValue);
         }
      }

      // A column bound both statically and through a "$(...)" reference that currently resolves to
      // it: collectFlatBinding keeps whichever ref it visits first (it dedups on the RESOLVED full
      // name), and the rebuild binds each column once anyway, so only one binding can survive. Make
      // it the dynamic one regardless of visit order -- the static survivor follows the reference
      // too -- and changeType reports the collapse through dynamicColumnCollisions (#78535).
      for(DynamicColumnCollision collision : dynamicColumnCollisions(target)) {
         for(SimpleFieldInfo config : configs) {
            boolean sameKind = collision.dimension() ? config instanceof DimensionFieldInfo
               : config instanceof MeasureFieldInfo;

            if(sameKind && config.getDynamicColumnValue() == null &&
               collision.column().equals(config.getField()))
            {
               config.setDynamicColumnValue(collision.dynamicValue());
            }
         }
      }

      return configs;
   }

   /**
    * A column {@code target} binds both statically and through a "$(...)" reference of the same
    * kind (dimension or measure) that currently resolves to that column.
    */
   record DynamicColumnCollision(String column, String dynamicValue, boolean dimension) {
   }

   /**
    * One message per measure whose column the configs also bind as a dimension. The rebuild feeds the
    * recommender one field per column and the dimension wins, so that measure does not survive.
    */
   static List<String> crossKindDroppedFields(List<SimpleFieldInfo> configs) {
      Set<String> dimensionColumns = new HashSet<>();

      for(SimpleFieldInfo fc : configs) {
         if(fc instanceof DimensionFieldInfo && fc.getField() != null) {
            dimensionColumns.add(fc.getField());
         }
      }

      List<String> messages = new ArrayList<>();
      Set<String> seen = new HashSet<>();

      for(SimpleFieldInfo fc : configs) {
         if(fc instanceof MeasureFieldInfo mea && mea.getField() != null &&
            dimensionColumns.contains(mea.getField()))
         {
            String name = !Tool.isEmptyString(mea.getFullName()) ? mea.getFullName() :
               !Tool.isEmptyString(mea.getAggregateFormula())
                  ? mea.getAggregateFormula() + "(" + mea.getField() + ")" : mea.getField();

            if(seen.add(name)) {
               messages.add(name + " was dropped: " + mea.getField() + " is also bound as a " +
                  "dimension, and a rebuilt binding keeps one field per column.");
            }
         }
      }

      return messages;
   }

   /**
    * Every {@link DynamicColumnCollision} on {@code target}, in binding order. Matched by kind, so a
    * static dimension is never made dynamic by a "$(...)" MEASURE over the same column. Empty for the
    * common chart without a dynamic ref.
    */
   List<DynamicColumnCollision> dynamicColumnCollisions(VSAssembly target) {
      List<DataRef> refs = bindingRefsOf(target);
      Map<String, String> dynamicDims = new LinkedHashMap<>();
      Map<String, String> dynamicMeasures = new LinkedHashMap<>();
      Set<String> staticDims = new HashSet<>();
      Set<String> staticMeasures = new HashSet<>();

      for(DataRef ref : refs) {
         if(ref instanceof VSDimensionRef dim) {
            String designValue = dim.getGroupColumnValue();

            if(isDynamicVariableReference(designValue)) {
               addDynamicResolution(dynamicDims, designValue, dim.getName());
            }
            else if(!Tool.isEmptyString(designValue)) {
               staticDims.add(designValue);
            }
         }
         else if(ref instanceof VSAggregateRef agg) {
            String designValue = agg.getColumnValue();

            if(isDynamicVariableReference(designValue)) {
               addDynamicResolution(dynamicMeasures, designValue, agg.getName());
            }
            else if(!Tool.isEmptyString(designValue)) {
               staticMeasures.add(designValue);
            }
         }
      }

      List<DynamicColumnCollision> collisions = new ArrayList<>();
      addCollisions(collisions, dynamicDims, staticDims, true);
      addCollisions(collisions, dynamicMeasures, staticMeasures, false);
      return collisions;
   }

   private static void addCollisions(List<DynamicColumnCollision> collisions,
                                     Map<String, String> dynamicToColumn, Set<String> staticColumns,
                                     boolean dimension)
   {
      Set<String> columns = new HashSet<>();

      for(Map.Entry<String, String> e : dynamicToColumn.entrySet()) {
         // The first reference wins when two resolve to the same column, as resolution order does.
         if(staticColumns.contains(e.getValue()) && columns.add(e.getValue())) {
            collisions.add(new DynamicColumnCollision(e.getValue(), e.getKey(), dimension));
         }
      }
   }

   /**
    * Maps each of {@code target}'s dynamically bound refs from its design value
    * ("$(ComponentName)") to the column that reference currently resolves to. Empty when the
    * assembly carries no dynamic ref, which is the overwhelmingly common case -- callers skip the
    * rewrite entirely then.
    *
    * <p>Entries are added only for a ref whose DESIGN value is a "$(...)" literal, and only when
    * resolution actually produced a different, non-empty name -- so an unresolved ref never maps to
    * itself and an ordinary ref never pays for the runtime-name lookup.
    */
   private Map<String, String> dynamicColumnResolutions(VSAssembly target) {
      Map<String, String> resolved = new LinkedHashMap<>();

      for(DataRef ref : bindingRefsOf(target)) {
         if(ref instanceof VSDimensionRef dim) {
            String designValue = dim.getGroupColumnValue();

            // getName() returns groupValue's RUNTIME value when it is a String, falling back to the
            // design value -- exactly the resolution this needs, already implemented. Guarded so the
            // overwhelmingly common non-dynamic ref does not pay for it.
            if(isDynamicVariableReference(designValue)) {
               addDynamicResolution(resolved, designValue, dim.getName());
            }
         }
         else if(ref instanceof VSAggregateRef agg) {
            String designValue = agg.getColumnValue();

            // The same design-vs-runtime pair VSAggregateRef#getFullNameByDVariable works from.
            if(isDynamicVariableReference(designValue)) {
               addDynamicResolution(resolved, designValue, agg.getName());
            }
         }
      }

      return resolved;
   }

   private static void addDynamicResolution(Map<String, String> resolved, String designValue,
                                            String runtimeName)
   {
      // "null" guards VSAggregateRef#getName, which stringifies a null runtime value rather than
      // returning null; still-dynamic guards a resolution that produced another reference.
      if(!Tool.isEmptyString(runtimeName) && !"null".equals(runtimeName) &&
         !runtimeName.equals(designValue) && !isDynamicVariableReference(runtimeName))
      {
         resolved.putIfAbsent(designValue, runtimeName);
      }
   }

   /**
    * Every ref {@code collectFlatBinding} reads for its dimensions/measures, flattened -- the chart's
    * design binding refs plus its aesthetic refs, or a crosstab's design row/col headers and
    * aggregates. Kept in step with {@code WizVsService#collectChartFlatBinding} /
    * {@code #collectCrosstabFlatBinding}: a ref those collect but this misses would simply not be
    * resolved, and the tolerant gates would let it through unbound rather than fail.
    */
   private List<DataRef> bindingRefsOf(VSAssembly target) {
      List<DataRef> refs = new ArrayList<>();

      if(target instanceof ChartVSAssembly chart) {
         VSChartInfo info = chart.getVSChartInfo();

         if(info == null) {
            return refs;
         }

         Collections.addAll(refs, info.getBindingRefs(false));

         for(AestheticRef aref : new AestheticRef[]{
            info.getColorField(), info.getShapeField(), info.getSizeField(), info.getTextField()
         }) {
            if(aref != null && aref.getDataRef() != null) {
               refs.add(aref.getDataRef());
            }
         }

         for(AestheticRef aref : info.getAggregateAestheticRefs(false)) {
            if(aref != null && aref.getDataRef() != null) {
               refs.add(aref.getDataRef());
            }
         }
      }
      else if(target instanceof CrosstabVSAssembly crosstab) {
         VSCrosstabInfo info = crosstab.getVSCrosstabInfo();

         if(info == null) {
            return refs;
         }

         for(DataRef[] group : new DataRef[][]{
            info.getDesignRowHeaders(), info.getDesignColHeaders(), info.getDesignAggregates()
         }) {
            if(group != null) {
               Collections.addAll(refs, group);
            }
         }
      }

      return refs;
   }

   /**
    * Mirrors {@code inetsoft.uql.viewsheet.internal.VSUtil.isVariableValue(String)} exactly
    * ({@code "$(" ... ")"} test) rather than calling it, for the same reason
    * {@link inetsoft.web.wiz.binding.BindableColumns} duplicates it: {@code VSUtil}'s static
    * initializer reaches for a live Spring {@code ApplicationContext}.
    */
   private static boolean isDynamicVariableReference(String text) {
      return text != null && text.startsWith("$(") && text.endsWith(")");
   }

   private static boolean isDynamicColumn(String text) {
      return isDynamicVariableReference(text) || text != null && text.startsWith("=");
   }

   /**
    * {@link #deriveFieldConfigs} for the case where the list is INFERRED rather than supplied: empty
    * unless every derived column is present in {@code worksheetColumns}.
    *
    * <p>All-or-nothing because an authoritative field list is enforced strictly — {@code
    * selectBindColumns} throws on a column the worksheet does not have, which is right for a caller that
    * NAMED its fields and wrong for a list we inferred on its behalf. A chart bound to a worksheet table
    * that has since been replaced by a later rebuild generation would turn a type change into a 400.
    *
    * <p>And all-or-nothing rather than dropping the missing ones: half a binding is not the chart the
    * caller meant either (a chart of one dimension and no measure, say), so falling back to the previous
    * behavior — every visible column, re-slotted by the recommender — is the more predictable failure.
    */
   List<SimpleFieldInfo> derivedFieldConfigsWithin(VSAssembly target,
                                                   List<ColumnRef> worksheetColumns)
   {
      List<SimpleFieldInfo> derived = deriveFieldConfigs(target);

      if(derived.isEmpty()) {
         return derived;
      }

      Set<String> available = worksheetColumns.stream()
         .map(ColumnRef::getDisplayName)
         .collect(Collectors.toSet());
      // A "$(ComponentName)" reference is not a schema column of any table -- resolveDynamicFieldConfigs
      // above normally rewrites it to the column it currently resolves to, but a ref whose runtime value
      // was never populated (a cold RVS) still reads back as the literal. Treating that residue as a
      // missing column would discard the whole derived list over a field that was never a column name to
      // begin with, falling back to binding every visible column (#76641).
      List<String> missing = derived.stream()
         .map(SimpleFieldInfo::getField)
         .filter(f -> f != null && !isDynamicColumn(f) && !available.contains(f))
         .sorted()
         .collect(Collectors.toList());

      if(!missing.isEmpty()) {
         LOG.warn("Not deriving a field list from '{}': column(s) {} are not in the worksheet table. " +
                  "Binding every visible column instead.", target.getName(), missing);
         return Collections.emptyList();
      }

      return derived;
   }

   /**
    * The worksheet table {@code target} is bound to, so a rebuild reads its columns from that table.
    *
    * <p>Matters for a conversation whose worksheet holds several generations of tables: the chart being
    * rebuilt may be bound to an older generation than the worksheet's current primary assembly, and
    * resolving fieldConfigs against the wrong table fails them all as unknown columns.
    *
    * <p>Null when unavailable, which leaves autoBinding on the worksheet's primary assembly.
    */
   static String sourceTableName(VSAssembly target) {
      if(target instanceof DataVSAssembly dataAsm) {
         SourceInfo source = dataAsm.getSourceInfo();

         return source == null ? null : source.getSource();
      }

      // Bug #76592: Gauge/Text (OutputVSAssembly) keep their table in BindingInfo, not a SourceInfo
      if(target instanceof BindableVSAssembly bindable) {
         String table = bindable.getTableName();

         return Tool.isEmptyString(table) ? null : table;
      }

      return null;
   }

   /**
    * Re-applies the caller's already-resolved per-measure formulas (see ChangeTypeRequest.fieldConfigs
    * javadoc) onto whichever assembly type changeType() ends up with — dispatches to the chart or
    * crosstab-specific applicator; a no-op for any other assembly type (e.g. table, which has no
    * per-cell aggregate formula to override in the same sense).
    *
    * <p>Package-private (not {@code static} — {@link #applyFieldConfigs} it delegates to is an
    * instance method) so the dispatch itself can be unit-tested directly against a service instance
    * with mocked assemblies, rather than only indirectly through the full {@link #changeType}.
    */
   void applyResolvedFormulaOverrides(VSAssembly assembly, Map<String, SimpleFieldInfo> configMap) {
      if(assembly instanceof ChartVSAssembly chartAsm && chartAsm.getVSChartInfo() != null) {
         applyFieldConfigs(chartAsm.getVSChartInfo(), configMap);
      }
      else if(assembly instanceof CrosstabVSAssembly crosstabAsm && crosstabAsm.getVSCrosstabInfo() != null) {
         applyCrosstabAggregateFormulas(crosstabAsm.getVSCrosstabInfo(), configMap);
      }
   }

   /**
    * Carries highlight rules from the assembly being switched away from (source) onto the freshly-bound
    * CHART for the new type (target). Chart to chart goes through {@code SyncChartHandler#syncHighlight}
    * (bug #76025); a table or crosstab source is translated by {@link HighlightTypeCarry}, which re-keys
    * each rule from its cell path to the chart refs of the same fields. A table or crosstab TARGET needs
    * its executed lens to find the cells, so it is handled by {@link #carryHighlightToTable} instead;
    * any other target (gauge, text) is a no-op.
    *
    * <p>Needed because changeType()'s createViewsheetSkipExecution() call never runs
    * {@code SyncInfoHandler#syncConfigs} — that only fires on the /viewsheet/autoBinding
    * (skipExecution=false) path — so without this, a highlight applied via /viewsheet/highlight was
    * silently dropped on every type switch (the GUI's "change chart style" action).
    *
    * <p>Package-private so the dispatch itself can be unit-tested directly against a service instance
    * with mocked assemblies, mirroring {@link #applyResolvedFormulaOverrides(VSAssembly, Map)}.
    */
   void syncHighlightOnTypeChange(VSAssembly source, VSAssembly target) {
      if(source instanceof ChartVSAssembly fromChart && target instanceof ChartVSAssembly toChart) {
         syncChartHandler.syncHighlight(fromChart, toChart);
      }
      else if(target instanceof ChartVSAssembly toChart && isTableOrCrosstab(source)) {
         HighlightTypeCarry.applyToChart(
            HighlightTypeCarry.extract(source), toChart.getVSChartInfo(), wizVsService);
      }
   }

   /**
    * Carries the source's highlight rules onto a TABLE or CROSSTAB target, keyed to cell paths found in
    * the target's executed lens (see {@link HighlightTypeCarry#applyToTable}). The cached table data was
    * built before the highlight existed, so it is reset when anything was attached.
    *
    * @return whether any highlight was attached.
    */
   boolean carryHighlightToTable(VSAssembly source, VSAssembly target, ViewsheetSandbox box) throws Exception {
      if(!isTableOrCrosstab(target) || box == null ||
         !(target.getVSAssemblyInfo() instanceof TableDataVSAssemblyInfo info))
      {
         return false;
      }

      List<HighlightTypeCarry.CarriedHighlight> carried = HighlightTypeCarry.extract(source);

      if(carried.isEmpty()) {
         return false;
      }

      VSTableLens lens = box.getVSTableLens(target.getAbsoluteName(), false);
      boolean crosstab = target instanceof CrosstabVSAssembly;
      // A crosstab evaluates a condition against the headers available at the cell; a plain table
      // against its base columns (the same columns WizVsService.applyHighlight hands applyTableHighlight).
      ColumnSelection baseColumns = crosstab ? null : VSUtil.getBaseColumns(target, true);
      int applied = HighlightTypeCarry.applyToTable(
         carried, info, lens, crosstab,
         path -> crosstab ? WizVsService.buildCrosstabConditionColumns(lens, path) : baseColumns,
         wizVsService);

      if(applied > 0) {
         box.resetDataMap(target.getName());
      }

      return applied > 0;
   }

   private static boolean isTableOrCrosstab(VSAssembly assembly) {
      return assembly instanceof TableVSAssembly || assembly instanceof CrosstabVSAssembly;
   }

   /**
    * {@link #syncHighlightOnTypeChange(VSAssembly, VSAssembly)} for a call site that only has the
    * resulting runtimeId/assemblyName (createViewsheetSkipExecution / autoBindingInternal already ran
    * and returned a DTO, not the live assembly) — looks up the live target assembly and applies the
    * same sync, then invalidates the sandbox's cached graph for it.
    *
    * <p>The graph-clear matters regardless of when this runs relative to execution: by the time this
    * is called (after fetchAssemblyData, so headers/rows are ready for the response), that same call
    * already executed and cached a graph built from the PRE-highlight design refs. Mutating the design
    * refs afterward (see {@code SyncChartHandler#syncHighlight}'s javadoc on why it targets design, not
    * runtime, refs) doesn't retroactively change that cached graph — {@code applyHighlight} avoids this
    * by mutating before its own execution; this call site can't, because the target chart doesn't exist
    * yet before createViewsheetSkipExecution places it. Without clearing it, the sandbox keeps serving
    * the pre-highlight graph to every later request (the browser's post-refreshViewsheet re-render
    * included) until something else happens to invalidate it.
    *
    * <p>{@code source} is whatever {@code findWizTargetAssembly} resolved at the top of {@code
    * changeType}. That method is documented as deliberately best-effort — built for a staleness
    * check that tolerates "cannot tell" — not as a guaranteed-fresh handle; this call site leans on it
    * for the highlight's source of truth anyway, so a future change to its resolution/null-handling
    * that stays within its own contract could make highlight-carry silently no-op more often without
    * that being an obviously-related regression.
    *
    * <p>Best-effort: swallows lookup failures so a highlight-carry miss never fails the whole changeType
    * call when the rest of it already succeeded, mirroring
    * {@link #applyResolvedFormulaOverrides(String, String, Map, Principal)}.
    */
   private void syncHighlightOnTypeChange(VSAssembly source, String runtimeId, String viewsheetIdentifier,
                                           String assemblyName, Principal user)
   {
      // The common case: most type switches aren't touching a highlighted chart at all. Skip the RVS
      // lookup and the graph-clear below (which forces the NEXT render to fully rebuild) when there is
      // nothing on source to carry, rather than paying that cost on every single changeType call.
      if(!hasHighlightToCarry(source)) {
         return;
      }

      try {
         RuntimeViewsheet rvs = WizUtil.getViewsheetOrRestore(
            viewsheetService, runtimeId, viewsheetIdentifier, user);
         VSAssembly target = rvs == null ? null :
            (VSAssembly) rvs.getViewsheet().getAssembly(assemblyName);

         if(isTableOrCrosstab(target)) {
            carryHighlightToTable(source, target, rvs.getViewsheetSandbox().orElse(null));
            return;
         }

         syncHighlightOnTypeChange(source, target);

         if(rvs != null) {
            rvs.getViewsheetSandbox().ifPresent(box -> box.clearGraph(assemblyName));
         }
      }
      catch(Exception e) {
         LOG.warn("changeType: failed to sync highlight for '{}': {}", assemblyName, e.getMessage());
      }
   }

   /**
    * Whether {@code source} carries any highlight worth the lookup + graph-clear in {@link
    * #syncHighlightOnTypeChange(VSAssembly, String, String, String, Principal)} — checked upfront so
    * the common no-highlight changeType call doesn't pay for either. For a chart it mirrors exactly what
    * {@link SyncChartHandler#syncHighlight} would look for: a per-ref highlight/text-highlight group on
    * any design ref, or (for a merged chart) the chart-level group. For a table or crosstab it is any
    * non-empty group in its {@code TableHighlightAttr}, which {@link HighlightTypeCarry} carries.
    *
    * <p>Package-private (not {@code private}) so this short-circuit can be unit-tested directly,
    * mirroring {@link #syncHighlightOnTypeChange(VSAssembly, VSAssembly)} — a filter that silently
    * starts under-detecting after some future change to {@code syncHighlight}'s matching rules would
    * reintroduce the exact "highlight silently dropped" bug this class of fix exists for.
    */
   static boolean hasHighlightToCarry(VSAssembly source) {
      if(isTableOrCrosstab(source)) {
         return HighlightTypeCarry.hasHighlight(source);
      }

      if(!(source instanceof ChartVSAssembly chartAsm) || chartAsm.getVSChartInfo() == null) {
         return false;
      }

      VSChartInfo info = chartAsm.getVSChartInfo();

      if(info.getHighlightGroup() != null) {
         return true;
      }

      for(ChartRef ref : info.getBindingRefs(false)) {
         if(ref instanceof HighlightRef hlRef &&
            (hlRef.getHighlightGroup() != null || hlRef.getTextHighlightGroup() != null))
         {
            return true;
         }
      }

      return false;
   }

   /**
    * {@link #applyResolvedFormulaOverrides(VSAssembly, Map)} for the changeType() fallback path,
    * which only has the resulting runtimeId/assemblyName (autoBindingInternal() already executed
    * and returned a DTO, not the live assembly) — looks it up and applies the same override.
    * Best-effort: swallows lookup failures so a formula-override miss never fails the whole
    * changeType call when the rest of it already succeeded.
    */
   private void applyResolvedFormulaOverrides(String runtimeId, String assemblyName,
                                               Map<String, SimpleFieldInfo> configMap, Principal user)
   {
      try {
         RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, user);
         VSAssembly assembly = rvs == null ? null :
            (VSAssembly) rvs.getViewsheet().getAssembly(assemblyName);
         applyResolvedFormulaOverrides(assembly, configMap);
      }
      catch(Exception e) {
         LOG.warn("changeType: failed to apply resolved formula overrides for '{}': {}",
                  assemblyName, e.getMessage());
      }
   }

   /**
    * changeType()'s crosstab counterpart to {@link #applyFieldConfigs(VSChartInfo, Map)} — that one
    * only walks a {@link VSChartInfo}, so a crosstab recommendation's aggregate formulas were never
    * overridden by the caller's resolved fieldConfigs. {@code aggregateFormula},
    * {@code secondaryField}, and {@code nOrP} apply here; a crosstab aggregate has no
    * ranking/date-group/calculator of its own to carry over.
    *
    * <p>Package-private and static so it can be unit-tested directly with mocked refs, mirroring
    * {@link #repartitionHeaders}.
    */
   static void applyCrosstabAggregateFormulas(VSCrosstabInfo crosstabInfo,
                                               Map<String, SimpleFieldInfo> configMap)
   {
      applyAggregateFormulasTo(crosstabInfo.getDesignAggregates(), configMap);

      // Runtime aggregates are normally re-derived from design at execution (VSCrosstabInfo.update()
      // rebuilds aggrs2 from aggrs), but — same reasoning as applyCrosstabHeaderPins just below —
      // update them in lockstep when already populated, so the override survives regardless of
      // whether something reads getRuntimeAggregates() before the next execution re-derives it.
      DataRef[] runtimeAggregates = crosstabInfo.getRuntimeAggregates();

      if(runtimeAggregates != null && runtimeAggregates.length > 0) {
         applyAggregateFormulasTo(runtimeAggregates, configMap);
      }

      // The crosstab counterpart of the chart branch's dynamic-reference restore: a rebuild that
      // lands on a crosstab must keep FOLLOWING the Form component too, not freeze to the column the
      // reference resolved to during the type change (#76641). Strictly last: every pass above looks
      // its config up by the ref's current column value, which this rewrites back to "$(...)".
      restoreDynamicColumnValues(crosstabInfo.getDesignRowHeaders(), configMap);
      restoreDynamicColumnValues(crosstabInfo.getDesignColHeaders(), configMap);
      restoreDynamicColumnValues(crosstabInfo.getDesignAggregates(), configMap);
      restoreDynamicColumnValues(runtimeAggregates, configMap);
   }

   /**
    * {@link #restoreDynamicColumnValues(DataRef[], Map)} over every ref of a chart binding -- x/y/group
    * plus the chart-level and per-measure aesthetics, matching the set {@link #applyFieldConfigs} walks
    * and the set {@link #bindingRefsOf} resolves (#78535).
    */
   static void restoreChartDynamicColumnValues(VSChartInfo chartInfo,
                                               Map<String, SimpleFieldInfo> configMap)
   {
      if(chartInfo == null) {
         return;
      }

      restoreDynamicColumnValues(chartInfo.getXFields(), configMap);
      restoreDynamicColumnValues(chartInfo.getYFields(), configMap);
      restoreDynamicColumnValues(chartInfo.getGroupFields(), configMap);

      List<AestheticRef> arefs = new ArrayList<>(Arrays.asList(
         chartInfo.getColorField(), chartInfo.getShapeField(),
         chartInfo.getSizeField(), chartInfo.getTextField()));
      // A multi-style chart (a donut, say) carries its category on a measure's own aesthetic.
      arefs.addAll(chartInfo.getAggregateAestheticRefs(false));

      for(AestheticRef aref : arefs) {
         if(aref != null && aref.getDataRef() != null) {
            restoreDynamicColumnValues(new DataRef[]{ aref.getDataRef() }, configMap);
         }
      }
   }

   /**
    * The field-config lookup, first-wins by column name as before, that also keeps a separate
    * first-wins map per kind. A column bound as both a dimension and a measure (State and
    * Count(State)) has two configs under one name, and the plain name-keyed map only ever holds the
    * dimension's; {@link #configFor} resolves the one of the kind the ref being configured has.
    */
   static final class KindSplitConfigMap extends LinkedHashMap<String, SimpleFieldInfo> {
      private final Map<String, SimpleFieldInfo> dimensions = new HashMap<>();
      private final Map<String, SimpleFieldInfo> measures = new HashMap<>();

      KindSplitConfigMap(List<SimpleFieldInfo> configs) {
         for(SimpleFieldInfo fc : configs) {
            if(fc == null || fc.getField() == null) {
               continue;
            }

            putIfAbsent(fc.getField(), fc);

            if(fc instanceof DimensionFieldInfo) {
               dimensions.putIfAbsent(fc.getField(), fc);
            }
            else if(fc instanceof MeasureFieldInfo) {
               measures.putIfAbsent(fc.getField(), fc);
            }
         }
      }
   }

   /**
    * The config for {@code name} of the ref's own kind; a config of the other kind is never
    * returned, so a dimension ref cannot pick up its measure's settings or the reverse.
    */
   static SimpleFieldInfo configFor(Map<String, SimpleFieldInfo> configMap, String name,
                                    boolean dimension)
   {
      if(configMap == null || name == null) {
         return null;
      }

      if(configMap instanceof KindSplitConfigMap split) {
         return (dimension ? split.dimensions : split.measures).get(name);
      }

      SimpleFieldInfo fc = configMap.get(name);

      if(fc == null || fc instanceof DimensionFieldInfo == dimension
         || !(fc instanceof DimensionFieldInfo || fc instanceof MeasureFieldInfo))
      {
         return fc;
      }

      return null;
   }

   /**
    * Puts the original "$(ComponentName)" literal back on any ref that was bound through the column
    * that reference resolved to (see {@link #resolveDynamicFieldConfigs}), so the rebuilt binding
    * keeps following the Form component. No-op for the ordinary case where no config carries one.
    */
   static void restoreDynamicColumnValues(DataRef[] refs, Map<String, SimpleFieldInfo> configMap) {
      if(refs == null) {
         return;
      }

      for(DataRef ref : refs) {
         if(ref instanceof VSDimensionRef dim) {
            SimpleFieldInfo fc = configFor(configMap, dim.getGroupColumnValue(), true);

            if(fc != null && fc.getDynamicColumnValue() != null) {
               dim.setGroupColumnValue(fc.getDynamicColumnValue());
            }
         }
         else if(ref instanceof VSAggregateRef agg) {
            SimpleFieldInfo fc = configFor(configMap, agg.getColumnValue(), false);

            if(fc != null && fc.getDynamicColumnValue() != null) {
               agg.setColumnValue(fc.getDynamicColumnValue());
            }
         }
      }
   }

   /** Shared per-ref mutation for {@link #applyCrosstabAggregateFormulas} — applied to whichever
    *  {@code DataRef[]} (design or runtime) the caller passes in. */
   static void applyAggregateFormulasTo(DataRef[] aggregates, Map<String, SimpleFieldInfo> configMap) {
      if(aggregates == null) {
         return;
      }

      for(DataRef ref : aggregates) {
         if(!(ref instanceof VSAggregateRef agg)) {
            continue;
         }

         SimpleFieldInfo fc = configFor(configMap, agg.getColumnValue(), false);

         if(fc instanceof MeasureFieldInfo meaFc) {
            if(meaFc.getAggregateFormula() != null) {
               agg.setFormulaValue(meaFc.getAggregateFormula());
            }

            // Same reasoning as the chart branch of applyFieldConfig: a two-column
            // (WeightedAverage, ...) or N/P (PthPercentile, ...) formula needs its extra
            // parameter carried over too, or it keeps the VSAggregateRef constructor default.
            if(meaFc.getSecondaryField() != null) {
               agg.setSecondaryColumnValue(meaFc.getSecondaryField());
            }

            if(meaFc.getNOrP() != null) {
               agg.setN(meaFc.getNOrP());
            }
         }
      }
   }

   /**
    * Title the X/Y AXES from the {@code title} on whichever fieldConfig is bound to each axis.
    *
    * <p>THE DEFECT THIS FIXES. A caller-supplied {@code title} was accepted, forwarded, and applied
    * to the chart ref as its caption ({@link #applyTitleAndFormat}) — and the axis still read the raw
    * column name, because AN AXIS TITLE IS NOT A REF CAPTION. It comes from the chart descriptor's
    * {@link TitlesDescriptor}, and when that carries no value StyleBI falls back to the field's full
    * name. So {@code title: "Project"} rendered as {@code name} and {@code title: "Estimated Hours"}
    * as {@code Sum(total_estimated_hours)} (reproduced live on the openproject dataset — the setting
    * was taken without complaint and silently discarded, the failure mode CLAUDE.md calls out).
    *
    * <p>This writes the SAME descriptor that {@code setChartFormat}'s {@code xAxisTitle}/
    * {@code yAxisTitle} writes, so the two paths agree on what an axis title is. A later explicit
    * {@code set_chart_format} call still overrides this, which is the right precedence: it is the
    * more specific instruction, and it runs after.
    *
    * <p>FIRST TITLED FIELD WINS per axis. An axis has exactly one title but may carry several fields
    * (a multi-measure Y, a nested dimension); there is no defensible way to render two titles in one
    * slot, and concatenating them produces a label no caller asked for. Fields with no {@code title}
    * are skipped rather than contributing an empty string, so a partially-titled axis still gets the
    * title that was actually supplied.
    *
    * <p>The SECONDARY Y axis ({@code getY2TitleDescriptor}) is deliberately not written. A measure
    * with {@code secondaryY:true} and a title has it applied to the primary Y descriptor — the same
    * gap {@code setChartFormat}'s {@code yAxisTitle} path has, so this inherits an existing
    * inconsistency rather than introducing a new one. Worth a follow-up if secondary-Y titles are
    * ever asked for.
    */
   private void applyAxisTitlesFromFieldConfigs(ChartVSAssembly chartAsm,
                                                Map<String, SimpleFieldInfo> configMap)
   {
      VSChartInfo vsChartInfo = chartAsm.getVSChartInfo();
      ChartDescriptor desc = chartAsm.getChartDescriptor();

      if(vsChartInfo == null || desc == null || desc.getTitlesDescriptor() == null) {
         return;
      }

      TitlesDescriptor titles = desc.getTitlesDescriptor();
      applyAxisTitle(titles.getXTitleDescriptor(), vsChartInfo.getXFields(), configMap);
      applyAxisTitle(titles.getYTitleDescriptor(), vsChartInfo.getYFields(), configMap);
   }

   /**
    * Set one axis title from the first field on that axis whose fieldConfig carries a title.
    *
    * <p>Package-private and static so it can be unit-tested directly with mocked refs, mirroring
    * {@link #applyDateGroup}.
    */
   static void applyAxisTitle(TitleDescriptor titleDesc, ChartRef[] refs,
                              Map<String, SimpleFieldInfo> configMap)
   {
      if(titleDesc == null || refs == null) {
         return;
      }

      for(ChartRef ref : refs) {
         if(ref == null) {
            continue;
         }

         SimpleFieldInfo fc = configFor(configMap, WizardRecommenderUtil.getChartRefFieldName(ref),
                                        ref instanceof VSChartDimensionRef);
         String title = fc == null ? null : fc.getTitle();

         if(title != null && !title.isEmpty()) {
            titleDesc.setTitleValue(title);
            return;
         }
      }
   }

   /**
    * Honor rows/cols explicitBindings pins on a crosstab. The recommender assigns row/col header
    * placement on its own and the pin channel into it (ChartPreference) has no rows/cols slots, so
    * such pins are otherwise dropped. This repartitions the existing header dimensions: a field
    * pinned to "rows"/"cols" moves to that group (in pin order); any unpinned field keeps its
    * current group. Design and runtime headers are kept in sync. No-op when there are no pins.
    */
   private void applyCrosstabHeaderPins(VSCrosstabInfo cinfo, List<ExplicitBinding> bindings) {
      List<String> rowPins = pinnedHeaderFields(bindings, "rows");
      List<String> colPins = pinnedHeaderFields(bindings, "cols");

      if(rowPins.isEmpty() && colPins.isEmpty()) {
         return;
      }

      DataRef[][] design = repartitionHeaders(
         cinfo.getDesignRowHeaders(), cinfo.getDesignColHeaders(), rowPins, colPins);
      cinfo.setDesignRowHeaders(design[0]);
      cinfo.setDesignColHeaders(design[1]);

      DataRef[] rtRows = cinfo.getRuntimeRowHeaders();
      DataRef[] rtCols = cinfo.getRuntimeColHeaders();

      // Runtime headers are normally re-derived from design at execution, but update them in
      // lockstep when already populated so the placement is correct regardless of execution path.
      if(rtRows != null && rtRows.length > 0 || rtCols != null && rtCols.length > 0) {
         DataRef[][] runtime = repartitionHeaders(rtRows, rtCols, rowPins, colPins);
         cinfo.setRuntimeRowHeaders(runtime[0]);
         cinfo.setRuntimeColHeaders(runtime[1]);
      }
   }

   /** Field names pinned to the given crosstab role, in binding order (deduplicated). */
   static List<String> pinnedHeaderFields(List<ExplicitBinding> bindings, String role) {
      if(bindings == null) {
         return Collections.emptyList();
      }

      List<String> fields = new ArrayList<>();

      for(ExplicitBinding b : bindings) {
         if(b != null && role.equals(b.getRole()) && !Tool.isEmptyString(b.getField()) &&
            !fields.contains(b.getField()))
         {
            fields.add(b.getField());
         }
      }

      return fields;
   }

   /**
    * Repartition crosstab header dimensions across rows/cols per the pin lists. Pinned fields are
    * placed in their target group first (in pin order); unpinned fields keep their original group
    * and relative order. Matching is case-insensitive on the dimension's column value. Returns
    * {@code {newRowHeaders, newColHeaders}}.
    */
   static DataRef[][] repartitionHeaders(DataRef[] rows, DataRef[] cols,
                                         List<String> rowPins, List<String> colPins)
   {
      LinkedHashMap<String, DataRef> byName = new LinkedHashMap<>();
      List<String> origRows = new ArrayList<>();
      List<String> origCols = new ArrayList<>();

      if(rows != null) {
         for(DataRef r : rows) {
            String key = headerFieldKey(r);
            byName.put(key, r);
            origRows.add(key);
         }
      }

      if(cols != null) {
         for(DataRef c : cols) {
            String key = headerFieldKey(c);
            byName.put(key, c);
            origCols.add(key);
         }
      }

      List<DataRef> newRows = new ArrayList<>();
      List<DataRef> newCols = new ArrayList<>();
      Set<String> placed = new HashSet<>();

      for(String f : rowPins) {
         String key = f.toLowerCase();

         if(byName.containsKey(key) && placed.add(key)) {
            newRows.add(byName.get(key));
         }
      }

      for(String f : colPins) {
         String key = f.toLowerCase();

         if(byName.containsKey(key) && placed.add(key)) {
            newCols.add(byName.get(key));
         }
      }

      // Unpinned dimensions stay in their original group, preserving order.
      for(String key : origRows) {
         if(placed.add(key)) {
            newRows.add(byName.get(key));
         }
      }

      for(String key : origCols) {
         if(placed.add(key)) {
            newCols.add(byName.get(key));
         }
      }

      return new DataRef[][] { newRows.toArray(new DataRef[0]), newCols.toArray(new DataRef[0]) };
   }

   /** Lowercased field key for a crosstab header dimension, for case-insensitive pin matching. */
   static String headerFieldKey(DataRef ref) {
      String name = null;

      if(ref instanceof VSDimensionRef dim && !Tool.isEmptyString(dim.getGroupColumnValue())) {
         name = dim.getGroupColumnValue();
      }
      else if(ref != null) {
         name = ref.getName();
      }

      return name == null ? "" : name.toLowerCase();
   }

   private void applyAestheticFieldConfig(AestheticRef aestheticRef,
                                          Map<String, SimpleFieldInfo> configMap, int chartType)
   {
      if(aestheticRef != null && aestheticRef.getDataRef() instanceof ChartRef ref) {
         applyFieldConfig(ref, configMap, chartType);
      }
   }

   // ── Post-selection readability warnings ──────────────────────────────────────

   /**
    * Adds a warning {@link CreateViewsheetResult.BindingNote} for each PINNED aesthetic dimension
    * whose distinct-value count exceeds the chart's cap for that slot. Caps come from
    * {@link ChartTypeFilter#aestheticCaps(VSChartInfo)} (index 0=color, 1=shape, 2=size) and
    * cardinality from {@link ChartRecommenderUtil#getCardinality(ChartRef, AssetEntry[])} — the same
    * source the recommender's getAestheticScore uses. Notes are appended to any existing binding notes.
    */
   private void addReadabilityWarnings(CreateViewsheetResult.FlatBinding binding, VSChartInfo ci,
                                       List<ExplicitBinding> pins, AssetEntry[] entries)
   {
      int[] caps = ChartTypeFilter.aestheticCaps(ci);
      List<CreateViewsheetResult.BindingNote> notes = new ArrayList<>();

      addCapWarning(notes, "color", ci.getColorField(), caps[0], pins, entries);
      addCapWarning(notes, "shape", ci.getShapeField(), caps[1], pins, entries);
      addCapWarning(notes, "size", ci.getSizeField(), caps[2], pins, entries);

      if(!notes.isEmpty()) {
         List<CreateViewsheetResult.BindingNote> existing = binding.getNotes();

         if(existing != null && !existing.isEmpty()) {
            List<CreateViewsheetResult.BindingNote> merged = new ArrayList<>(existing);
            merged.addAll(notes);
            binding.setNotes(merged);
         }
         else {
            binding.setNotes(notes);
         }
      }
   }

   private void addCapWarning(List<CreateViewsheetResult.BindingNote> notes, String slot,
                              AestheticRef aref, int cap, List<ExplicitBinding> pins,
                              AssetEntry[] entries)
   {
      if(aref == null || !(aref.getDataRef() instanceof VSChartDimensionRef dim)) {
         return;
      }

      String field = WizardRecommenderUtil.getChartRefFieldName(dim);
      boolean pinned = pins.stream()
         .anyMatch(p -> slot.equals(p.getRole()) && Objects.equals(field, p.getField()));

      if(!pinned) {
         return;
      }

      int n = ChartRecommenderUtil.getCardinality(dim, entries);

      if(n > cap) {
         notes.add(new CreateViewsheetResult.BindingNote(field, slot, true, "warning",
            "cardinality " + n + " exceeds " + slot + " cap " + cap +
            "; legend may be unreadable — consider a roll-up"));
      }
   }

   static void applyFieldConfig(ChartRef ref, Map<String, SimpleFieldInfo> configMap,
                                  int chartType) {
      String fieldName = WizardRecommenderUtil.getChartRefFieldName(ref);
      SimpleFieldInfo fc = configFor(configMap, fieldName, ref instanceof VSChartDimensionRef);

      if(fc == null) {
         return;
      }

      if(ref instanceof VSChartDimensionRef dim) {
         if(fc instanceof DimensionFieldInfo dimFc) {
            if(dimFc.getRanking() != null) {
               Ranking r = dimFc.getRanking();
               dim.setRankingOptionValue(String.valueOf(r.getOptionValue()));
               dim.setRankingNValue(String.valueOf(r.getRankingN()));
               dim.setRankingColValue(r.getRankingCol());
               // Group non-ranked values as "Others" vs. discard them. Only meaningful when
               // ranking is active, so it lives inside the ranking block.
               dim.setGroupOthersValue(String.valueOf(r.isGroupOthers()));
            }

            applyDateGroup(dim, dimFc);

            if(dimFc.isNumericBin()) {
               WizardRecommenderUtil.applyNumericBin(dim);
            }

            // Aggregate column to sort bars by; only consulted when order is value-based
            // (17 value-asc / 18 value-desc). Harmless to set for other orders.
            if(dimFc.getSortByCol() != null && !dimFc.getSortByCol().isEmpty()) {
               dim.setSortByColValue(dimFc.getSortByCol());
            }
         }

         if(fc.getOrder() != null) {
            dim.setOrder(fc.getOrder());
         }

         if(fc instanceof DimensionFieldInfo dimFc2 && dimFc2.getManualOrder() != null &&
            !dimFc2.getManualOrder().isEmpty())
         {
            java.util.List<String> orderedList =
               new java.util.ArrayList<>(dimFc2.getManualOrder());
            // Funnel Y-axis is inverted (index 0 renders at bottom, last at top).
            // Reverse so the caller's intuitive top→bottom list displays correctly.
            if(GraphTypes.isFunnel(chartType)) {
               java.util.Collections.reverse(orderedList);
            }
            dim.setManualOrderList(orderedList);
         }
      }
      else if(ref instanceof VSChartAggregateRef agg) {
         if(fc instanceof MeasureFieldInfo meaFc) {
            if(meaFc.getAggregateFormula() != null) {
               agg.setFormulaValue(meaFc.getAggregateFormula());
            }

            if(meaFc.getCalculateInfo() != null) {
               Calculator calc = meaFc.getCalculateInfo().toCalculator();

               if(calc != null) {
                  agg.setCalculator(calc);
               }
            }

            // Two-column (WeightedAverage, Correlation, ...) and N/P (PthPercentile, NthLargest,
            // ...) formulas need their extra parameter carried over too, or the ref keeps its
            // VSAggregateRef constructor default (empty secondary column, N=1) no matter what the
            // request sent.
            if(meaFc.getSecondaryField() != null) {
               agg.setSecondaryColumnValue(meaFc.getSecondaryField());
            }

            if(meaFc.getNOrP() != null) {
               agg.setN(meaFc.getNOrP());
            }

            // Apply discrete (plot un-aggregated) and secondaryY (secondary Y axis) INDEPENDENTLY,
            // matching the interactive editor (ChartAggregateInfoFactory.updateAggregateRef). The
            // invalid both-true combination is rejected upstream (fail-loud in the plugin's
            // normalizeFieldConfigs), so this path must not silently normalize a value away — a client
            // doing get_current_chart_state -> edit -> re-apply would otherwise lose a value here that
            // the editor would have kept.
            agg.setDiscrete(meaFc.isDiscrete());
            agg.setSecondaryY(meaFc.isSecondaryY());
         }
      }

      // Common to dimensions and measures: a display title (axis/legend/series label) and a
      // number/date display format. Applies to whichever ref kind matched above.
      applyTitleAndFormat(ref, fc);
   }

   /**
    * Apply a dimension fieldConfig's requested date-group level to the dimension.
    *
    * <p>The caller's level is authoritative and ALWAYS overrides whatever level the recommender
    * picked (it defaults a date-typed dimension to YEAR). In particular an explicit {@code "none"}
    * must reset the dimension to {@link XConstants#NONE_DATE_GROUP}. Previously a {@code "none"} was
    * silently ignored — the guard only applied non-NONE levels — so a column that the worksheet had
    * already bucketed (e.g. {@code Month(date_entered)}) was re-grouped by year at the chart layer,
    * collapsing the intended monthly series. The caller's intent was dropped with no error.
    *
    * <p>No-ops when the fieldConfig requests no level ({@code getDateGroupLevel() == null}). An
    * unsupported level string is logged and ignored rather than thrown, preserving the previous
    * lenient behavior.
    *
    * <p>Package-private and static so it can be unit-tested directly with a mocked dimension ref.
    */
   static void applyDateGroup(VSDimensionRef dim, DimensionFieldInfo dimFc) {
      if(dimFc.getDateGroupLevel() == null) {
         return;
      }

      try {
         int level = WizDateLevelUtil.getDateGroupLevel(dimFc.getDateGroupLevel());
         // Always apply — an explicit "none" (NONE_DATE_GROUP) must override the recommender's
         // default level, not be silently skipped.
         dim.setDateLevelValue(String.valueOf(level));
         dim.setTimeSeries(dimFc.isTimeSeries());
      }
      catch(IllegalArgumentException e) {
         LOG.warn("Ignoring unsupported dateGroupLevel '{}' for field '{}'",
                  dimFc.getDateGroupLevel(), dimFc.getField());
      }
   }

   /**
    * Applies the field's display title (as the ref caption) and number/date format (as the ref's
    * text format) when set in the field config. The format type is inferred from the field's data
    * type: date types use a DateFormat pattern, numeric types a DecimalFormat pattern; other types
    * are left unformatted (a pattern there would be ambiguous).
    */
   static void applyTitleAndFormat(ChartRef ref, SimpleFieldInfo fc) {
      String title = fc.getTitle();

      if(title != null && !title.isEmpty()) {
         if(ref instanceof VSDimensionRef dim) {
            dim.setCaption(title);
         }
         else if(ref instanceof VSAggregateRef agg) {
            agg.setCaption(title);
         }
      }

      String format = fc.getFormat();

      if(format != null && !format.isEmpty()) {
         String dtype = fc.getType();
         String fmtType = XSchema.isDateType(dtype) ? XConstants.DATE_FORMAT
            : XSchema.isNumericType(dtype) ? XConstants.DECIMAL_FORMAT
            : null;

         if(fmtType != null) {
            CompositeTextFormat tf = ref.getTextFormat();

            if(tf != null) {
               tf.setFormat(new XFormatInfo(fmtType, format));
            }
            else {
               LOG.warn("Field '{}' has no text format; format '{}' not applied", fc.getField(), format);
            }
         }
         else {
            LOG.warn("Ignoring format '{}' for non-date/non-numeric field '{}'", format, fc.getField());
         }
      }
   }

   // ── Bind-column selection ────────────────────────────────────────────────────

   /**
    * Decide which worksheet columns autoBinding may bind.
    * When fieldConfigs is non-empty it is the authoritative column list: only columns
    * whose name appears as a key in configMap are bound. A fieldConfig naming a column
    * that does not exist in the worksheet is an error (silently binding everything
    * produced junk measures). When fieldConfigs is empty, all visible columns are eligible.
    *
    * <p>Columns are matched by their display name ({@link ColumnRef#getDisplayName()} =
    * alias when set, else attribute) — the same name {@code buildEntryFromColumn} uses to
    * name the bound entry and the name the caller sees. This matters for aggregate-output
    * columns: an aggregate ColumnRef's {@code getAttribute()} returns the underlying base
    * column (e.g. {@code growth_pct}) while its alias carries the output name (e.g.
    * {@code growth_rate}); matching on the attribute alone would reject the alias the caller
    * (correctly) supplies in fieldConfigs.
    */
   static List<ColumnRef> selectBindColumns(List<ColumnRef> worksheetColumns,
                                            Map<String, SimpleFieldInfo> configMap)
   {
      if(!configMap.isEmpty()) {
         Set<String> available = worksheetColumns.stream()
            .map(ColumnRef::getDisplayName)
            .collect(Collectors.toCollection(LinkedHashSet::new));
         // "$(ComponentName)" is a dynamic reference to a Form component's live value, not a column
         // name to check against the worksheet schema -- it is resolved at render time instead
         // (#76641). Reporting it as an unknown field would turn every type change of a chart carrying
         // one into a 400.
         List<String> missing = configMap.keySet().stream()
            .filter(k -> !isDynamicColumn(k) && !available.contains(k))
            .sorted()
            .collect(Collectors.toList());

         if(!missing.isEmpty()) {
            throw new IllegalArgumentException(
               "Unknown field(s) in fieldConfigs: " + missing +
               ". Available worksheet columns: " + available);
         }

         List<ColumnRef> selected = worksheetColumns.stream()
            .filter(c -> configMap.containsKey(c.getDisplayName()))
            .collect(Collectors.toList());

         // Every config key was a dynamic reference (or none matched): filtering on them selects no
         // column at all, which would bind the rebuilt chart to nothing -- worse than the pre-#76641
         // hard failure. Fall back to every visible column, the same recovery derivedFieldConfigsWithin
         // uses when it cannot trust the derived list.
         if(selected.isEmpty()) {
            return worksheetColumns;
         }

         return selected;
      }

      return worksheetColumns;
   }

   // ── Chart preference helpers ──────────────────────────────────────────────────

   // Slot vocabularies. A role appearing in NEITHER set is an unknown slot.
   // Chart slots (x/y/group/color/shape/size/text) are the ones the constraints filter enforces;
   // rows/cols/aggregates/details are crosstab/table roles that we ACCEPT as known (so a
   // crosstab-role pin does not 400 as "unknown") even though the chart filter does not enforce them.
   private static final Set<String> DIMENSION_SLOTS =
      Set.of("x", "y", "color", "shape", "size", "text", "group", "rows", "cols", "details");
   private static final Set<String> MEASURE_SLOTS =
      Set.of("x", "y", "color", "size", "text", "aggregates");

   /**
    * Validates explicit binding pins up front, before recommendation, so impossible pins fail fast
    * with a structured 400 instead of silently producing a different chart. No-op on empty pins.
    *
    * <p>Field existence is checked against {@code configMap} when field configs are provided
    * (plugin path), else against the worksheet {@code entries} (chat-app path). Measure/dimension
    * slot-compatibility is only enforced when the field's type is known from its config; a field
    * validated against entries alone has unknown measure/dimension role here, so the type check is
    * skipped (the recommender's constraints filter still rejects truly impossible placements).
    */
   static void validateExplicitBindings(List<ExplicitBinding> bindings,
                                        Map<String, SimpleFieldInfo> configMap,
                                        AssetEntry[] entries)
   {
      if(bindings == null || bindings.isEmpty()) {
         return;
      }

      Set<String> entryFieldNames = entries == null ? Collections.emptySet()
         : Arrays.stream(entries)
            .map(WizardRecommenderUtil::getFieldName)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());

      for(ExplicitBinding eb : bindings) {
         String role = eb.getRole();
         String field = eb.getField();

         if(role == null) {
            throw new UnsatisfiableBindingException(null, field, "missing slot/role");
         }

         if(field == null) {
            throw new UnsatisfiableBindingException(role, null, "missing field");
         }

         // unknown slot: role belongs to neither the dimension- nor the measure-capable set.
         if(!DIMENSION_SLOTS.contains(role) && !MEASURE_SLOTS.contains(role)) {
            throw new UnsatisfiableBindingException(role, field, "unknown slot");
         }

         SimpleFieldInfo fc = configMap != null ? configMap.get(field) : null;
         boolean hasConfigs = configMap != null && !configMap.isEmpty();

         // Field existence: prefer fieldConfigs (plugin path), else the worksheet entries.
         if(hasConfigs) {
            if(fc == null) {
               throw new UnsatisfiableBindingException(role, field, "field not in fieldConfigs");
            }
         }
         else if(!entryFieldNames.contains(field)) {
            throw new UnsatisfiableBindingException(role, field, "field not in worksheet columns");
         }

         // Measure/dimension slot-compatibility — only when the field's type is known from its config.
         if(fc instanceof MeasureFieldInfo && !MEASURE_SLOTS.contains(role)) {
            throw new UnsatisfiableBindingException(
               role, field, "measure cannot be placed in dimension-only slot");
         }

         if(fc instanceof DimensionFieldInfo && !DIMENSION_SLOTS.contains(role)) {
            throw new UnsatisfiableBindingException(
               role, field, "dimension cannot be placed in measure-only slot");
         }
      }
   }

   private static ChartPreference buildChartPreference(List<ExplicitBinding> bindings) {
      if(bindings == null || bindings.isEmpty()) {
         return null;
      }

      Map<String, Set<String>> slotFields = new HashMap<>();

      for(ExplicitBinding eb : bindings) {
         if(eb.getRole() != null && eb.getField() != null) {
            slotFields.computeIfAbsent(eb.getRole(), k -> new LinkedHashSet<>())
               .add(eb.getField());
         }
      }

      return slotFields.isEmpty() ? null : new ChartPreference(slotFields);
   }

   private RecommendedVisualization buildTableVisualization(ColumnSelection columns,
                                                            AssetEntry[] entries,
                                                            String worksheetPath)
   {
      TableBinding binding = new TableBinding();

      if(columns != null && entries != null) {
         Map<String, AssetEntry> entryByName = Arrays.stream(entries)
            .collect(Collectors.toMap(WizardRecommenderUtil::getFieldName, e -> e, (a, b) -> a));
         List<SimpleFieldInfo> details = new ArrayList<>();

         for(int i = 0; i < columns.getAttributeCount(); i++) {
            // entryByName is keyed on WizardRecommenderUtil.getFieldName(entry), which is the
            // alias-preferred name buildEntryFromColumn assigns. Look up by the same display name
            // (alias when set, else attribute) so aliased columns — e.g. aggregate outputs — are
            // not silently dropped from the table detail list.
            DataRef colRef = columns.getAttribute(i);
            String name = colRef instanceof ColumnRef cr ? cr.getDisplayName() : colRef.getAttribute();
            AssetEntry entry = entryByName.get(name);

            if(entry != null) {
               details.add(entryToSimpleFieldInfo(entry));
            }
         }

         binding.setDetails(details);
      }

      RecommendedVisualization rec = new RecommendedVisualization();
      rec.setVisualizationType("table");
      rec.setConfig(wrapInConfig(binding, worksheetPath));
      return rec;
   }

   // ── Factory output → BindingInfo conversion ──────────────────────────────────

   private CrosstabBinding crosstabInfoToBinding(VSCrosstabInfo info) {
      CrosstabBinding binding = new CrosstabBinding();

      List<DimensionFieldInfo> rows = dataRefsToFields(info.getDesignRowHeaders());
      if(!rows.isEmpty()) {
         binding.setRows(rows);
      }

      List<DimensionFieldInfo> cols = dataRefsToFields(info.getDesignColHeaders());
      if(!cols.isEmpty()) {
         binding.setCols(cols);
      }

      List<MeasureFieldInfo> aggs = Arrays.stream(info.getDesignAggregates())
         .filter(r -> r instanceof VSAggregateRef)
         .map(r -> WizFieldInfoFactory.createCrosstabMeasureFieldInfo((VSAggregateRef) r))
         .collect(Collectors.toList());
      if(!aggs.isEmpty()) {
         binding.setAggregates(aggs);
      }

      return binding;
   }

   private List<DimensionFieldInfo> dataRefsToFields(DataRef[] refs) {
      if(refs == null) {
         return Collections.emptyList();
      }
      return Arrays.stream(refs)
         .filter(r -> r instanceof VSDimensionRef)
         .map(r -> WizFieldInfoFactory.createCrosstabDimensionFieldInfo((VSDimensionRef) r))
         .collect(Collectors.toList());
   }

   private MeasureFieldInfo dataRefToMeasureFieldInfo(DataRef ref) {
      MeasureFieldInfo info = new MeasureFieldInfo();
      info.setField(ref.getAttribute());
      info.setType(ref.getDataType());

      if(ref instanceof VSAggregateRef agg) {
         info.setCalculateInfo(CalculateInfo.createCalcInfo(agg.getCalculator()));
      }

      return info;
   }

   // ── ChartInfo → VisualizationConfig (design doc §4.4) ───────────────────────

   private VisualizationConfig convertToChartConfig(ChartInfo info, String worksheetPath) {
      ChartBinding binding = new ChartBinding();

      List<SimpleFieldInfo> x = chartRefsToFieldInfos(info.getXFields());
      if(!x.isEmpty()) {
         binding.setX(x);
      }

      List<SimpleFieldInfo> y = chartRefsToFieldInfos(info.getYFields());
      if(!y.isEmpty()) {
         binding.setY(y);
      }

      List<SimpleFieldInfo> group = chartRefsToFieldInfos(info.getGroupFields());
      if(!group.isEmpty()) {
         binding.setGroup(group);
      }

      if(info.getColorField() != null) {
         binding.setColor(chartRefToFieldInfo(info.getColorField().getDataRef()));
      }

      if(info.getShapeField() != null) {
         binding.setShape(chartRefToFieldInfo(info.getShapeField().getDataRef()));
      }

      if(info.getSizeField() != null) {
         binding.setSize(chartRefToFieldInfo(info.getSizeField().getDataRef()));
      }

      if(info.getTextField() != null) {
         binding.setText(chartRefToFieldInfo(info.getTextField().getDataRef()));
      }

      return wrapInConfig(binding, worksheetPath);
   }

   private List<SimpleFieldInfo> chartRefsToFieldInfos(ChartRef[] refs) {
      if(refs == null || refs.length == 0) {
         return Collections.emptyList();
      }

      return Arrays.stream(refs)
         .map(this::chartRefToFieldInfo)
         .filter(Objects::nonNull)
         .collect(Collectors.toList());
   }

   private SimpleFieldInfo chartRefToFieldInfo(DataRef ref) {
      if(ref == null) {
         return null;
      }

      if(ref instanceof VSAggregateRef agg) {
         return WizFieldInfoFactory.createChartMeasureFieldInfo(agg);
      }

      if(ref instanceof VSDimensionRef dim) {
         return WizFieldInfoFactory.createChartDimensionFieldInfo(dim);
      }

      SimpleFieldInfo info = new SimpleFieldInfo();
      info.setField(ref.getAttribute());
      return info;
   }

   // ── Entry → FieldInfo conversion ─────────────────────────────────────────────

   private SimpleFieldInfo entryToSimpleFieldInfo(AssetEntry entry) {
      return !WizardRecommenderUtil.isDimension(entry)
         ? entryToMeasureFieldInfo(entry)
         : entryToDimensionFieldInfo(entry);
   }

   private MeasureFieldInfo entryToMeasureFieldInfo(AssetEntry entry) {
      MeasureFieldInfo info = new MeasureFieldInfo();
      info.setField(WizardRecommenderUtil.getFieldName(entry));
      info.setType(entry.getProperty("dtype"));
      return info;
   }

   private DimensionFieldInfo entryToDimensionFieldInfo(AssetEntry entry) {
      DimensionFieldInfo info = new DimensionFieldInfo();
      info.setField(WizardRecommenderUtil.getFieldName(entry));
      info.setType(entry.getProperty("dtype"));
      return info;
   }

   // ── Primary recommendation selection ──────────────────────────────────────────

   /**
    * Selects the primary recommendation and sets {@code selectedIndex} on any
    * {@link VSChartRecommendation} so that {@code refreshVisualizationBinding} can
    * call {@code updatePrimaryAssembly} with the correct sub-type.
    */
   private VSObjectRecommendation selectPrimaryRecommendation(VSRecommendationModel model,
                                                               String vizType,
                                                               List<ExplicitBinding> explicitBindings,
                                                               String intentCategory)
   {
      List<VSObjectRecommendation> recs = model.getRecommendationList();
      boolean pinsPresent = explicitBindings != null && !explicitBindings.isEmpty();

      if(vizType != null) {
         VSObjectRecommendation found = findRecByType(vizType, model, pinsPresent);

         if(found == null && !recs.isEmpty()) {
            LOG.debug("Requested vizType '{}' not found in recommendations; returning top recommendation", vizType);
         }

         // When pins are present and the requested type has no pin-satisfying candidate, fall back to
         // the best SATISFYING candidate (selectTopRecommendation walks prefInfos first) rather than
         // the unconstrained chartInfos — never silently bypass the pins. The selectionNote on the
         // response (driven by requestedTypeAvailable, also pin-aware) reports the substitution.
         return found != null ? found : selectTopRecommendation(recs, intentCategory);
      }

      if(explicitBindings != null && !explicitBindings.isEmpty()) {
         String inferredType = inferNonChartVizType(explicitBindings);

         if(inferredType != null) {
            VSObjectRecommendation found = findRecByType(inferredType, model, pinsPresent);

            if(found != null) {
               return found;
            }
         }
      }

      return selectTopRecommendation(recs, intentCategory);
   }

   /**
    * Finds the recommendation matching {@code vizType} and sets {@code selectedIndex}
    * on {@link VSChartRecommendation} when a specific chart sub-type is requested.
    */
   private VSObjectRecommendation findRecByType(String vizType, VSRecommendationModel model,
                                                boolean pinsPresent)
   {
      for(VSObjectRecommendation rec : model.getRecommendationList()) {
         if(isChartVizType(vizType) && rec instanceof VSChartRecommendation cr) {
            if(setChartIndexForType(cr, vizType, pinsPresent)) {
               return cr;
            }
         }
         else if("crosstab".equals(vizType) && rec instanceof VSCrosstabRecommendation cr) {
            if(cr.getCrosstabInfo() != null) {
               return cr;
            }
         }
         else if("table".equals(vizType) && rec instanceof VSTableRecommendation) {
            return rec;
         }
         else if("gauge".equals(vizType) && rec instanceof VSGaugeRecommendation gr) {
            if(gr.getDataRef() != null) {
               return gr;
            }
         }
         else if("text".equals(vizType) && rec instanceof VSTextRecommendation tr) {
            if(tr.getDataRef() != null) {
               return tr;
            }
         }
      }

      return null;
   }

   /**
    * Returns the first non-filter recommendation, applying {@code intentCategory} scoring
    * when the top recommendation is a chart.
    */
   static VSObjectRecommendation selectTopRecommendation(List<VSObjectRecommendation> recs,
                                                         String intentCategory)
   {
      for(VSObjectRecommendation rec : recs) {
         if(rec instanceof VSChartRecommendation vcr) {
            List<ChartCombinationUtil.ScoredInfo> prefInfos = vcr.getPrefInfos();
            ChartInfo bestInfo = selectBestChartInfo(prefInfos, intentCategory);

            if(bestInfo != null) {
               setChartSelectedIndex(vcr, bestInfo);
               return vcr;
            }

            List<ChartInfo> chartInfos = vcr.getChartInfos();

            if(chartInfos != null && !chartInfos.isEmpty()) {
               // No pins means no prefInfos, so the intent has to steer the (best-first) chartInfos.
               ChartInfo intentInfo = prefInfos == null || prefInfos.isEmpty()
                  ? selectFirstChartInfoForIntent(chartInfos, intentCategory) : null;

               if(intentInfo != null) {
                  setChartSelectedIndex(vcr, intentInfo);
               }
               else {
                  vcr.setSelectedIndex(0);
               }

               return vcr;
            }

            continue;
         }

         if(!(rec instanceof VSFilterRecommendation) && isValidNonChartRec(rec)) {
            return rec;
         }
      }

      return null;
   }

   /**
    * Sets {@code selectedIndex} on {@code vcr} for the best chart matching {@code explicitChartType}.
    * When {@code pinsPresent}, the unconstrained {@code chartInfos} fallback is skipped: prefInfos
    * already contains ONLY pin-satisfying candidates, so falling through to chartInfos would
    * silently bypass the pins. A false return then lets the caller pick the best satisfying candidate.
    */
   private boolean setChartIndexForType(VSChartRecommendation vcr, String explicitChartType,
                                        boolean pinsPresent)
   {
      List<ChartCombinationUtil.ScoredInfo> prefInfos = vcr.getPrefInfos();
      List<ChartInfo> chartInfos = vcr.getChartInfos();
      int chartInfosSize = chartInfos != null ? chartInfos.size() : 0;

      if(prefInfos != null) {
         for(int i = 0; i < prefInfos.size(); i++) {
            if(chartTypeMatches(explicitChartType, prefInfos.get(i).getInfo())) {
               vcr.setSelectedIndex(chartInfosSize + i);
               return true;
            }
         }
      }

      // Pins present: do NOT scan unconstrained chartInfos (silent-bypass guard).
      if(pinsPresent) {
         return false;
      }

      if(chartInfos != null) {
         for(int i = 0; i < chartInfosSize; i++) {
            if(chartTypeMatches(explicitChartType, chartInfos.get(i))) {
               vcr.setSelectedIndex(i);
               return true;
            }
         }
      }

      return false;
   }

   /**
    * The type name of the candidate {@code rec} currently has selected, or null when it cannot be
    * named.
    *
    * <p>Exists so a substituted chart type can be REPORTED by the name the user will see rather than
    * by the name they asked for. Reads {@code selectedIndex} through the same two-range scheme
    * {@link #setChartIndexForType} writes it with — indexes below {@code chartInfos.size()} address
    * chartInfos, the rest address prefInfos offset by that size — because reading it any other way
    * would name a different chart than the one that actually renders.
    *
    * <p>Null rather than a placeholder when the type cannot be determined: a warning that names the
    * wrong type is worse than one that only says the requested type was unavailable.
    *
    * <p>Package-private (not private) only so {@code WizAutoBindingServiceChartTypeCandidatesTest} can
    * drive it directly, the same reason {@link #buildChartTypeCandidates} is — the index arithmetic
    * below is exactly the part that would name the wrong chart without anyone noticing.
    */
   static String selectedRecommendationType(VSObjectRecommendation rec) {
      if(rec instanceof VSCrosstabRecommendation) {
         return "crosstab";
      }

      if(rec instanceof VSTableRecommendation) {
         return "table";
      }

      if(rec instanceof VSGaugeRecommendation) {
         return "gauge";
      }

      if(rec instanceof VSTextRecommendation) {
         return "text";
      }

      if(!(rec instanceof VSChartRecommendation vcr)) {
         return null;
      }

      List<ChartInfo> chartInfos = vcr.getChartInfos();
      int chartInfosSize = chartInfos != null ? chartInfos.size() : 0;
      int index = vcr.getSelectedIndex();

      if(index >= 0 && index < chartInfosSize) {
         return getChartTypeString(chartInfos.get(index).getChartType());
      }

      List<ChartCombinationUtil.ScoredInfo> prefInfos = vcr.getPrefInfos();
      int prefIndex = index - chartInfosSize;

      if(prefInfos != null && prefIndex >= 0 && prefIndex < prefInfos.size()) {
         return getChartTypeString(prefInfos.get(prefIndex).getInfo().getChartType());
      }

      return null;
   }

   /** Sets {@code selectedIndex} on {@code vcr} by identity-matching {@code info} in chartInfos then prefInfos. */
   private static void setChartSelectedIndex(VSChartRecommendation vcr, ChartInfo info) {
      List<ChartInfo> chartInfos = vcr.getChartInfos();
      int chartInfosSize = chartInfos != null ? chartInfos.size() : 0;

      if(chartInfos != null) {
         for(int i = 0; i < chartInfosSize; i++) {
            if(chartInfos.get(i) == info) {
               vcr.setSelectedIndex(i);
               return;
            }
         }
      }

      List<ChartCombinationUtil.ScoredInfo> prefInfos = vcr.getPrefInfos();

      if(prefInfos != null) {
         for(int i = 0; i < prefInfos.size(); i++) {
            if(prefInfos.get(i).getInfo() == info) {
               vcr.setSelectedIndex(chartInfosSize + i);
               return;
            }
         }
      }
   }

   /**
    * Returns the first entry of the best-first {@code chartInfos} whose chart type belongs to
    * {@code intentCategory}, or null when the intent is absent/unknown or no entry matches.
    */
   private static ChartInfo selectFirstChartInfoForIntent(List<ChartInfo> chartInfos,
                                                          String intentCategory)
   {
      Set<Integer> categoryTypes = intentCategory != null
         ? INTENT_CATEGORY_CHART_TYPES.get(intentCategory) : null;

      if(categoryTypes == null || categoryTypes.isEmpty()) {
         return null;
      }

      return chartInfos.stream()
         .filter(info -> categoryTypes.contains(info.getChartType()))
         .findFirst()
         .orElse(null);
   }

   /** Returns the best {@link ChartInfo} from {@code prefInfos}, filtered by {@code intentCategory}. */
   private static ChartInfo selectBestChartInfo(List<ChartCombinationUtil.ScoredInfo> prefInfos,
                                                String intentCategory)
   {
      if(prefInfos == null || prefInfos.isEmpty()) {
         return null;
      }

      ChartInfo highestScored = prefInfos.stream()
         .max(Comparator.comparingInt(ChartCombinationUtil.ScoredInfo::getScore))
         .map(ChartCombinationUtil.ScoredInfo::getInfo)
         .orElse(null);

      Set<Integer> categoryTypes = intentCategory != null
         ? INTENT_CATEGORY_CHART_TYPES.get(intentCategory) : null;

      if(categoryTypes != null && !categoryTypes.isEmpty()) {
         return prefInfos.stream()
            .filter(si -> categoryTypes.contains(si.getInfo().getChartType()))
            .max(Comparator.comparingInt(ChartCombinationUtil.ScoredInfo::getScore))
            .map(ChartCombinationUtil.ScoredInfo::getInfo)
            .orElse(highestScored);
      }

      return highestScored;
   }

   private static boolean isValidNonChartRec(VSObjectRecommendation rec) {
      if(rec instanceof VSCrosstabRecommendation cr) return cr.getCrosstabInfo() != null;
      if(rec instanceof VSTableRecommendation) return true;
      if(rec instanceof VSGaugeRecommendation gr) return gr.getDataRef() != null;
      if(rec instanceof VSTextRecommendation tr) return tr.getDataRef() != null;
      return false;
   }

   /** Converts a selected recommendation to a {@link RecommendedVisualization} for the client response. */
   private RecommendedVisualization recommendationToVisualization(VSObjectRecommendation rec,
                                                                   AssetEntry[] entries,
                                                                   String worksheetPath)
   {
      if(rec == null) {
         return null;
      }

      if(rec instanceof VSChartRecommendation vcr) {
         ChartInfo info = getSelectedChartInfo(vcr);
         return info != null ? toRecommendedVisualization(info, worksheetPath) : null;
      }

      if(rec instanceof VSCrosstabRecommendation cr && cr.getCrosstabInfo() != null) {
         RecommendedVisualization rv = new RecommendedVisualization();
         rv.setVisualizationType("crosstab");
         rv.setConfig(wrapInConfig(crosstabInfoToBinding(cr.getCrosstabInfo()), worksheetPath));
         return rv;
      }

      if(rec instanceof VSTableRecommendation tr) {
         return buildTableVisualization(tr.getColumns(), entries, worksheetPath);
      }

      if(rec instanceof VSOutputRecommendation out) {
         String vizType = rec instanceof VSGaugeRecommendation ? "gauge" : "text";
         OutputBinding ob = new OutputBinding();
         ob.setField(dataRefToMeasureFieldInfo(out.getDataRef()));
         RecommendedVisualization rv = new RecommendedVisualization();
         rv.setVisualizationType(vizType);
         rv.setConfig(wrapInConfig(ob, worksheetPath));
         return rv;
      }

      return null;
   }

   /** Returns the {@link ChartInfo} at {@code vcr.selectedIndex}, handling the combined chartInfos+prefInfos index space. */
   private static ChartInfo getSelectedChartInfo(VSChartRecommendation vcr) {
      int idx = vcr.getSelectedIndex();
      List<ChartInfo> chartInfos = vcr.getChartInfos();
      int chartInfosSize = chartInfos != null ? chartInfos.size() : 0;

      if(idx < chartInfosSize) {
         return chartInfos.get(idx);
      }

      List<ChartCombinationUtil.ScoredInfo> prefInfos = vcr.getPrefInfos();

      if(prefInfos != null) {
         int prefIdx = idx - chartInfosSize;

         if(prefIdx >= 0 && prefIdx < prefInfos.size()) {
            return prefInfos.get(prefIdx).getInfo();
         }
      }

      return chartInfos != null && !chartInfos.isEmpty() ? chartInfos.get(0) : null;
   }

   private String inferNonChartVizType(List<ExplicitBinding> bindings) {
      int chartScore = countRoleMatches(bindings, CHART_ROLES);

      if(countRoleMatches(bindings, CROSSTAB_ROLES) > chartScore) {
         return "crosstab";
      }
      if(countRoleMatches(bindings, TABLE_ROLES) > chartScore) {
         return "table";
      }

      return null;
   }

   private int countRoleMatches(List<ExplicitBinding> bindings, Set<String> roles) {
      int count = 0;

      for(ExplicitBinding eb : bindings) {
         if(roles.contains(eb.getRole())) {
            count++;
         }
      }

      return count;
   }

   private static final Set<String> CHART_ROLES = Set.of("x", "y", "group", "color", "shape", "size", "text");
   private static final Set<String> CROSSTAB_ROLES = Set.of("rows", "cols", "aggregates");
   private static final Set<String> TABLE_ROLES = Set.of("details");

   private RecommendedVisualization toRecommendedVisualization(ChartInfo info, String worksheetPath) {
      String vizType = getChartTypeString(info.getChartType());

      if(vizType == null) {
         return null;
      }

      RecommendedVisualization rec = new RecommendedVisualization();
      rec.setVisualizationType(vizType);
      rec.setConfig(convertToChartConfig(info, worksheetPath));
      return rec;
   }


   private static final Set<String> NON_CHART_VIZ_TYPES = Set.of("table", "crosstab", "gauge", "text");

   /**
    * Maps each intent category to the set of {@link GraphTypes} chart-type constants that best
    * express that intent.  Categories are not mutually exclusive — a chart type may appear in
    * multiple categories.  "other" is absent intentionally: it acts as the no-filter fallback.
    */
   private static final Map<String, Set<Integer>> INTENT_CATEGORY_CHART_TYPES;

   static {
      Map<String, Set<Integer>> m = new HashMap<>();

      // comparison — values side-by-side across categories
      m.put("comparison", Set.of(
         GraphTypes.CHART_BAR, GraphTypes.CHART_BAR_STACK,
         GraphTypes.CHART_3D_BAR, GraphTypes.CHART_3D_BAR_STACK,
         GraphTypes.CHART_RADAR, GraphTypes.CHART_FILL_RADAR,
         GraphTypes.CHART_MEKKO,
         GraphTypes.CHART_AREA, GraphTypes.CHART_AREA_STACK
      ));

      // trend — change over time
      m.put("trend", Set.of(
         GraphTypes.CHART_LINE, GraphTypes.CHART_LINE_STACK,
         GraphTypes.CHART_AREA, GraphTypes.CHART_AREA_STACK,
         GraphTypes.CHART_STEP, GraphTypes.CHART_STEP_STACK,
         GraphTypes.CHART_STEP_AREA, GraphTypes.CHART_STEP_AREA_STACK,
         GraphTypes.CHART_JUMP,
         GraphTypes.CHART_WATERFALL
      ));

      // distribution — spread / frequency of values
      m.put("distribution", Set.of(
         GraphTypes.CHART_BOXPLOT,
         GraphTypes.CHART_POINT, GraphTypes.CHART_POINT_STACK,
         GraphTypes.CHART_SCATTER_CONTOUR,
         GraphTypes.CHART_BAR
      ));

      // proportion — part-to-whole relationships
      m.put("proportion", Set.of(
         GraphTypes.CHART_PIE, GraphTypes.CHART_3D_PIE, GraphTypes.CHART_DONUT,
         GraphTypes.CHART_TREEMAP, GraphTypes.CHART_SUNBURST,
         GraphTypes.CHART_CIRCLE_PACKING, GraphTypes.CHART_ICICLE,
         GraphTypes.CHART_MEKKO,
         GraphTypes.CHART_BAR_STACK, GraphTypes.CHART_AREA_STACK
      ));

      // relationship — correlations, connections, dependencies
      m.put("relationship", Set.of(
         GraphTypes.CHART_POINT, GraphTypes.CHART_POINT_STACK,
         GraphTypes.CHART_SCATTER_CONTOUR,
         GraphTypes.CHART_NETWORK, GraphTypes.CHART_CIRCULAR,
         GraphTypes.CHART_TREE
      ));

      // ranking — ordered comparison, top-N
      m.put("ranking", Set.of(
         GraphTypes.CHART_BAR, GraphTypes.CHART_BAR_STACK,
         GraphTypes.CHART_PARETO,
         GraphTypes.CHART_WATERFALL
      ));

      // geospatial — location-based data
      m.put("geospatial", Set.of(
         GraphTypes.CHART_MAP,
         GraphTypes.CHART_MAP_CONTOUR
      ));

      INTENT_CATEGORY_CHART_TYPES = Collections.unmodifiableMap(m);
   }

   private boolean isChartVizType(String vizType) {
      return vizType != null && !NON_CHART_VIZ_TYPES.contains(vizType);
   }

   /**
    * Flattens the recommendation list into a feasibility-filtered, named chart-type menu (highest
    * fit first). table/crosstab/gauge/text appear once each when feasible. Scores are normalized to
    * [0,1] for ordering only. Every entry is a type the recommender found feasible for the fields.
    *
    * <p>MEMBERSHIP comes from {@code chartInfos}, ORDER from {@code prefInfos}. The two lists mean
    * different things (see {@link ChartCombinationUtil.ChartInfosResult}): {@code chartInfos} is the
    * full feasible set, always populated and already sorted by base data-score; {@code prefInfos} is
    * the preference-adjusted ranking, and is **null whenever no pin was supplied**.
    *
    * <p>Reading only prefInfos — as this did — got both cases wrong, and in the same direction: it
    * presented a NARROWER menu as though it were the feasible one.
    * <ul>
    *   <li><b>No pins</b> (the common case): prefInfos is null, so the menu contained NO chart types
    *       at all — a plain month/Count line chart offered only "crosstab, table" while rendering
    *       perfectly as a line.</li>
    *   <li><b>With pins</b>: only pin-satisfying types survived, so pinning x/y on a one-date +
    *       one-measure chart dropped bar, column and line out of the menu entirely and left
    *       waterfall as the top suggestion — a cumulative-build-up chart for independent per-quarter
    *       totals. Pinning an axis says where a field goes, NOT that the ordinary Cartesian types
    *       stopped being possible.</li>
    * </ul>
    *
    * <p>So every feasible type is listed, and a pin re-ranks rather than removes. Types known only
    * from chartInfos carry no preference score and take 0, which sorts them after the preferred ones
    * while a stable sort preserves the recommender's own base-score order among them.
    */
   static List<ChartTypeCandidate> buildChartTypeCandidates(List<VSObjectRecommendation> recommendations) {
      if(recommendations == null || recommendations.isEmpty()) {
         return Collections.emptyList();
      }

      // type name -> best raw score seen for that type (preserve first-seen order for ties)
      Map<String, Integer> best = new LinkedHashMap<>();

      for(VSObjectRecommendation rec : recommendations) {
         if(rec instanceof VSChartRecommendation vcr) {
            List<ChartCombinationUtil.ScoredInfo> prefInfos = vcr.getPrefInfos();

            if(prefInfos != null) {
               for(ChartCombinationUtil.ScoredInfo si : prefInfos) {
                  String type = getChartTypeString(si.getInfo().getChartType());

                  if(type != null) {
                     best.merge(type, si.getScore(), Math::max);
                  }
               }
            }

            // Then every remaining feasible type, in the recommender's own base-score order.
            List<ChartInfo> chartInfos = vcr.getChartInfos();

            if(chartInfos != null) {
               for(ChartInfo ci : chartInfos) {
                  String type = getChartTypeString(ci.getChartType());

                  if(type != null) {
                     best.putIfAbsent(type, 0);
                  }
               }
            }
         }
         else if(rec instanceof VSCrosstabRecommendation cr && cr.getCrosstabInfo() != null) {
            best.putIfAbsent("crosstab", 0);
         }
         else if(rec instanceof VSTableRecommendation) {
            best.putIfAbsent("table", 0);
         }
         else if(rec instanceof VSGaugeRecommendation gr && gr.getDataRef() != null) {
            best.putIfAbsent("gauge", 0);
         }
         else if(rec instanceof VSTextRecommendation tr && tr.getDataRef() != null) {
            best.putIfAbsent("text", 0);
         }
      }

      if(best.isEmpty()) {
         return Collections.emptyList();
      }

      int max = best.values().stream().mapToInt(Integer::intValue).max().orElse(0);
      double denom = max > 0 ? max : 1.0;

      return best.entrySet().stream()
         .map(e -> new ChartTypeCandidate(e.getKey(), Math.round((e.getValue() / denom) * 100.0) / 100.0))
         .sorted(Comparator.comparingDouble(ChartTypeCandidate::getScore).reversed())
         .collect(Collectors.toList());
   }

   /**
    * Collects the distinct-value counts the recommender sampled onto the selected dimension entries
    * (set by {@code WizardRecommenderUtil.refreshCardinalityAndHierarchy} during recommend()), keyed
    * by the same field name the client binds with. Skips entries without a cardinality property
    * (date dimensions, measures, or field sets too large for the recommender to sample).
    */
   private Map<String, Integer> buildFieldCardinalities(AssetEntry[] entries) {
      Map<String, Integer> out = new LinkedHashMap<>();

      if(entries == null) {
         return out;
      }

      for(AssetEntry entry : entries) {
         String card = entry.getProperty("cardinality");

         if(card != null) {
            try {
               out.put(WizardRecommenderUtil.getFieldName(entry), Integer.parseInt(card));
            }
            catch(NumberFormatException ignore) {
               // non-numeric cardinality property; skip
            }
         }
      }

      return out;
   }

   /**
    * Side-effect-free check of whether {@code vizType} is satisfiable by some recommendation.
    * Mirrors {@link #findRecByType} (including the donut/area aliasing in {@link #chartTypeMatches})
    * but, unlike findRecByType, does not mutate any {@code selectedIndex}. Used only to decide
    * whether a requested type was honored, so a substitution can be reported.
    */
   private boolean requestedTypeAvailable(String vizType, VSRecommendationModel model,
                                          boolean pinsPresent)
   {
      if(vizType == null || model == null) {
         return false;
      }

      for(VSObjectRecommendation rec : model.getRecommendationList()) {
         if(isChartVizType(vizType) && rec instanceof VSChartRecommendation cr) {
            List<ChartCombinationUtil.ScoredInfo> prefInfos = cr.getPrefInfos();

            if(prefInfos != null) {
               for(ChartCombinationUtil.ScoredInfo si : prefInfos) {
                  if(chartTypeMatches(vizType, si.getInfo())) {
                     return true;
                  }
               }
            }

            // Pins present: only pin-satisfying prefInfos count as "available" — the unconstrained
            // chartInfos were never eligible, so a match there is still a substitution (note it).
            if(pinsPresent) {
               continue;
            }

            List<ChartInfo> chartInfos = cr.getChartInfos();

            if(chartInfos != null) {
               for(ChartInfo ci : chartInfos) {
                  if(chartTypeMatches(vizType, ci)) {
                     return true;
                  }
               }
            }
         }
         else if("crosstab".equals(vizType) && rec instanceof VSCrosstabRecommendation cr) {
            if(cr.getCrosstabInfo() != null) {
               return true;
            }
         }
         else if("table".equals(vizType) && rec instanceof VSTableRecommendation) {
            return true;
         }
         else if("gauge".equals(vizType) && rec instanceof VSGaugeRecommendation gr) {
            if(gr.getDataRef() != null) {
               return true;
            }
         }
         else if("text".equals(vizType) && rec instanceof VSTextRecommendation tr) {
            if(tr.getDataRef() != null) {
               return true;
            }
         }
      }

      return false;
   }

   // ── Chart type string mapping (inverse of WizVsService.getChartType) ─────────

   private static String getChartTypeString(int chartType) {
      return switch(chartType) {
         case GraphTypes.CHART_BAR -> "bar";
         case GraphTypes.CHART_BAR_STACK -> "bar_stack";
         case GraphTypes.CHART_3D_BAR -> "3d_bar";
         case GraphTypes.CHART_3D_BAR_STACK -> "3d_bar_stack";
         case GraphTypes.CHART_AREA -> "area";
         case GraphTypes.CHART_AREA_STACK -> "area_stack";
         case GraphTypes.CHART_POINT -> "point";
         case GraphTypes.CHART_POINT_STACK -> "point_stack";
         case GraphTypes.CHART_STEP_AREA -> "step_area";
         case GraphTypes.CHART_STEP_AREA_STACK -> "step_area_stack";
         case GraphTypes.CHART_INTERVAL -> "interval";
         case GraphTypes.CHART_LINE -> "line";
         case GraphTypes.CHART_LINE_STACK -> "line_stack";
         case GraphTypes.CHART_STEP -> "step_line";
         case GraphTypes.CHART_STEP_STACK -> "step_line_stack";
         case GraphTypes.CHART_JUMP -> "jump_line";
         case GraphTypes.CHART_PIE -> "pie";
         case GraphTypes.CHART_3D_PIE -> "3d_pie";
         case GraphTypes.CHART_DONUT -> "donut";
         case GraphTypes.CHART_RADAR -> "radar";
         case GraphTypes.CHART_FILL_RADAR -> "filled_radar";
         case GraphTypes.CHART_SCATTER_CONTOUR -> "scatter_contour";
         case GraphTypes.CHART_STOCK -> "stock";
         case GraphTypes.CHART_CANDLE -> "candle";
         case GraphTypes.CHART_BOXPLOT -> "boxplot";
         case GraphTypes.CHART_WATERFALL -> "waterfall";
         case GraphTypes.CHART_PARETO -> "pareto";
         case GraphTypes.CHART_TREEMAP -> "treemap";
         case GraphTypes.CHART_SUNBURST -> "sunburst";
         case GraphTypes.CHART_CIRCLE_PACKING -> "circle_packing";
         case GraphTypes.CHART_ICICLE -> "icicle";
         case GraphTypes.CHART_MEKKO -> "marimekko";
         case GraphTypes.CHART_GANTT -> "gantt";
         case GraphTypes.CHART_FUNNEL -> "funnel";
         case GraphTypes.CHART_TREE -> "tree";
         case GraphTypes.CHART_NETWORK -> "network";
         case GraphTypes.CHART_CIRCULAR -> "circular_network";
         case GraphTypes.CHART_MAP_CONTOUR -> "contour_map";
         case GraphTypes.CHART_MAP -> "map";
         default -> null;
      };
   }

   /** Inverse of {@link #getChartTypeString}: a frontend chart-type name → GraphTypes constant, or
    *  -1 when the name is unknown or not a (non-geo) chart type. Map types are excluded because the
    *  geo conversion is handled separately (see {@link WizGeoService}). */
   private static int graphTypeForName(String vizType) {
      if(vizType == null) {
         return -1;
      }

      return switch(vizType) {
         case "bar" -> GraphTypes.CHART_BAR;
         case "bar_stack" -> GraphTypes.CHART_BAR_STACK;
         case "3d_bar" -> GraphTypes.CHART_3D_BAR;
         case "3d_bar_stack" -> GraphTypes.CHART_3D_BAR_STACK;
         case "area" -> GraphTypes.CHART_AREA;
         case "area_stack" -> GraphTypes.CHART_AREA_STACK;
         case "point" -> GraphTypes.CHART_POINT;
         case "point_stack" -> GraphTypes.CHART_POINT_STACK;
         case "step_area" -> GraphTypes.CHART_STEP_AREA;
         case "step_area_stack" -> GraphTypes.CHART_STEP_AREA_STACK;
         case "interval" -> GraphTypes.CHART_INTERVAL;
         case "line" -> GraphTypes.CHART_LINE;
         case "line_stack" -> GraphTypes.CHART_LINE_STACK;
         case "step_line" -> GraphTypes.CHART_STEP;
         case "step_line_stack" -> GraphTypes.CHART_STEP_STACK;
         case "jump_line" -> GraphTypes.CHART_JUMP;
         case "pie" -> GraphTypes.CHART_PIE;
         case "3d_pie" -> GraphTypes.CHART_3D_PIE;
         case "donut" -> GraphTypes.CHART_DONUT;
         case "radar" -> GraphTypes.CHART_RADAR;
         case "filled_radar" -> GraphTypes.CHART_FILL_RADAR;
         case "scatter_contour" -> GraphTypes.CHART_SCATTER_CONTOUR;
         case "stock" -> GraphTypes.CHART_STOCK;
         case "candle" -> GraphTypes.CHART_CANDLE;
         case "boxplot" -> GraphTypes.CHART_BOXPLOT;
         case "waterfall" -> GraphTypes.CHART_WATERFALL;
         case "pareto" -> GraphTypes.CHART_PARETO;
         case "treemap" -> GraphTypes.CHART_TREEMAP;
         case "sunburst" -> GraphTypes.CHART_SUNBURST;
         case "circle_packing" -> GraphTypes.CHART_CIRCLE_PACKING;
         case "icicle" -> GraphTypes.CHART_ICICLE;
         case "marimekko" -> GraphTypes.CHART_MEKKO;
         case "gantt" -> GraphTypes.CHART_GANTT;
         case "funnel" -> GraphTypes.CHART_FUNNEL;
         case "tree" -> GraphTypes.CHART_TREE;
         case "network" -> GraphTypes.CHART_NETWORK;
         case "circular_network" -> GraphTypes.CHART_CIRCULAR;
         default -> -1;
      };
   }

   /**
    * Honor an explicitly-requested chart type the recommender substituted away. The recommender
    * only surfaces types it scores as a good fit; when the user explicitly asks for a renderable
    * type it did not surface (e.g. a line over an ordered categorical axis, or a funnel), convert
    * the built binding to it via the product's {@link ChangeChartTypeProcessor} so the explicit
    * request wins instead of being silently swapped. Returns the applied chart-type name when a
    * conversion happened, otherwise {@code null} (left as the recommender's choice).
    */
   private String applyForcedChartType(ChartVSAssembly chartAsm, String vizType) {
      VSChartInfo cinfo = chartAsm.getVSChartInfo();

      if(cinfo == null) {
         return null;
      }

      int newType = graphTypeForName(vizType);

      if(newType < 0 || GraphTypes.isGeo(newType)) {
         return null;
      }

      int oldType = cinfo.getRTChartType() != 0 ? cinfo.getRTChartType() : cinfo.getChartType();

      if(oldType == newType) {
         return null;
      }

      try {
         cinfo.clearRuntime();
         VSChartInfo converted =
            (VSChartInfo) new ChangeChartTypeProcessor(oldType, newType, null, cinfo).process();

         // For line/area/point conversions, prefer the conventional vertical layout (dimension on
         // x, measure on y). The substituted type the recommender built may have been a HORIZONTAL
         // bar (measure on x, for a high-cardinality category), which after conversion reads as a
         // sideways line/area. Only swap when x is all-measure and y is all-dimension.
         if(GraphTypes.isLine(newType) || GraphTypes.isArea(newType) || GraphTypes.isPoint(newType)) {
            normalizeVerticalAxes(converted);
         }

         chartAsm.setVSChartInfo(converted);
         return getChartTypeString(newType);
      }
      catch(Exception e) {
         LOG.warn("Could not force chart type '{}' (kept recommender choice): {}", vizType, e.getMessage());
         LOG.debug("force chart type stack trace", e);
         return null;
      }
   }

   /** Swap x/y so a dimension-on-x, measure-on-y (vertical) layout is used — only when x holds
    *  exclusively measures and y exclusively dimensions (the horizontal layout a high-cardinality
    *  bar substitute produces). No-op otherwise. */
   private static void normalizeVerticalAxes(VSChartInfo info) {
      ChartRef[] x = info.getXFields();
      ChartRef[] y = info.getYFields();

      if(x.length == 0 || y.length == 0) {
         return;
      }

      boolean xAllMeasure = Arrays.stream(x).allMatch(r -> r instanceof VSChartAggregateRef);
      boolean yAllDim = Arrays.stream(y).allMatch(r -> r instanceof VSChartDimensionRef);

      if(xAllMeasure && yAllDim) {
         List<ChartRef> oldX = new ArrayList<>(Arrays.asList(x));
         List<ChartRef> oldY = new ArrayList<>(Arrays.asList(y));
         info.removeXFields();
         info.removeYFields();
         oldY.forEach(info::addXField);
         oldX.forEach(info::addYField);
      }
   }

   /**
    * Returns true when {@code vizType} (the frontend string such as "donut" or "area") matches
    * the given ChartInfo from the recommendation model.
    *
    * Two special cases require this method instead of a plain string compare:
    * <ul>
    *   <li><b>donut</b>: DonutChartFilter stores chartType=CHART_PIE with isDonut=true,
    *       so getChartTypeString(CHART_PIE) returns "pie", not "donut".</li>
    *   <li><b>area</b>: AreaChartFilter only ever generates CHART_AREA_STACK; the
    *       recommendation model therefore never contains a plain CHART_AREA entry.</li>
    * </ul>
    */
   private static boolean chartTypeMatches(String vizType, ChartInfo ci) {
      if("donut".equals(vizType)) {
         return GraphTypes.isDonut(ci);
      }

      // DonutChartFilter stores chartType=CHART_PIE with isDonut=true; exclude it from "pie"
      if("pie".equals(vizType) && GraphTypes.isDonut(ci)) {
         return false;
      }

      String ciType = getChartTypeString(ci.getChartType());

      if(vizType.equals(ciType)) {
         return true;
      }

      // "area" request can be satisfied by an area_stack recommendation
      return "area".equals(vizType) && "area_stack".equals(ciType);
   }

   // ── VisualizationConfig wrapper ───────────────────────────────────────────────

   private VisualizationConfig wrapInConfig(BindingInfo binding, String worksheetPath) {
      VisualizationConfig config = new VisualizationConfig();
      config.setBindingInfo(binding);

      if(!Tool.isEmptyString(worksheetPath)) {
         VisualizationConfig.DataSource ds = new VisualizationConfig.DataSource();
         ds.setSource(worksheetPath);
         config.setData(ds);
      }

      return config;
   }

   /**
    * Changes the visualization type of an existing wizard viewsheet without re-running queries.
    *
    * <p>The recommendation model previously computed by {@link #autoBinding} is read from the
    * {@code autoBindingRuntimeId} RVS. When it is present AND still describes the chart this call
    * targets, the matching recommendation is selected and placed in the {@code wizRuntimeId} RVS
    * without executing the sandbox, so the response is fast and does not carry row data.
    *
    * <p>Otherwise — absent, or describing a different chart because the user aimed the type change at
    * an earlier history card — it is rebuilt from the target's own binding through a full
    * {@link #autoBinding} call, which also handles placing the primary and returning the result. See
    * {@link #tempChartDescribes}.
    */
   public CreateViewsheetResult changeType(ChangeTypeRequest request, Principal user)
      throws Exception
   {
      String autoBindingRuntimeId = request.getAutoBindingRuntimeId();
      String visualizationType = request.getVisualizationType();
      String wizRuntimeId = request.getWizRuntimeId();
      String worksheetId = request.getWorksheetId();
      String viewsheetIdentifier = request.getViewsheetIdentifier();
      // See ChangeTypeRequest.fieldConfigs javadoc: lets the caller's already-resolved formula for
      // a measure (e.g. Count, chosen by a complex-chart LLM node that never touched this model)
      // win over whatever generic per-type default the recommendation model below would otherwise
      // assign that same field.
      List<SimpleFieldInfo> fieldConfigs = request.getFieldConfigs();
      Map<String, SimpleFieldInfo> configMap = fieldConfigs == null ? Collections.emptyMap() :
         new KindSplitConfigMap(fieldConfigs);

      // 1. Try to get the recommendation model stored by a prior autoBinding call.
      VSRecommendationModel model = null;
      VSTemporaryInfo autoBindingTempInfo = null;
      RuntimeViewsheet capturedAutoBindingRvs = null;

      if(!Tool.isEmptyString(autoBindingRuntimeId)) {
         try {
            RuntimeViewsheet autoBindingRvs = viewsheetService.getViewsheet(autoBindingRuntimeId, user);

            if(autoBindingRvs != null) {
               capturedAutoBindingRvs = autoBindingRvs;
               autoBindingTempInfo = autoBindingRvs.getVSTemporaryInfo();

               if(autoBindingTempInfo != null) {
                  model = autoBindingTempInfo.getRecommendationModel();
               }
            }
         }
         catch(Exception e) {
            LOG.warn("Could not read recommendation model from autoBindingRuntimeId {}: {}",
                     autoBindingRuntimeId, e.getMessage());
         }
      }

      // 1b. Which chart is this call about, and does the temp chart still describe it?
      //
      // A conversation reuses ONE recommendation runtime, and every autoBinding re-initializes its temp
      // chart from whichever chart it is building — so the temp chart, and the recommendation model
      // cloned from it, describe exactly one of the session's charts at a time. When the user aims a
      // type change at an EARLIER history card, both are the latest chart's: the fast path below would
      // rebuild that card with the latest chart's binding entirely (not merely lose its ranking), and
      // applyTempChartFieldSettings would then push the latest chart's settings onto it.
      //
      // The check has to run in both directions — latest -> historical AND historical -> latest, and
      // between two different historical cards — because whichever chart was rebuilt last is the one
      // the temp chart describes from then on. Hence: rebuild whenever it does not describe the target,
      // never "when the target is historical".
      VSAssembly targetAssembly = wizVsService.findWizTargetAssembly(
         wizRuntimeId, viewsheetIdentifier, request.getAssemblyName(), user);
      // The target's binding as an authoritative field list. Empty when the target could not be
      // resolved or binds nothing readable — in which case there is nothing to rebuild FROM, so a
      // staleness verdict would be unactionable and the fast path (the pre-existing behavior) stands.
      //
      // Also empty without a worksheet: an authoritative field list is resolved against that
      // worksheet's columns, so passing one with no worksheet to read turns what used to be an empty
      // result into "Unknown field(s) in fieldConfigs … Available worksheet columns: []".
      List<SimpleFieldInfo> targetFieldConfigs = Tool.isEmptyString(worksheetId)
         ? Collections.emptyList() : deriveRebuildFieldConfigs(targetAssembly);
      boolean staleForTarget = !targetFieldConfigs.isEmpty()
         && !tempChartDescribes(autoBindingTempInfo, targetAssembly);

      // 2. Temp chart missing, expired, or describing a different chart — rebuild it (and the
      // recommendation model with it) from the target's own binding through a full autoBinding, which
      // also handles placement.
      if(model == null || staleForTarget) {
         AutoBindingRequest fallback = new AutoBindingRequest();
         fallback.setWorksheetId(worksheetId);
         fallback.setVisualizationType(visualizationType);
         // Reuse the SAME recommendation runtime when it is readable, so the rebuilt temp chart and
         // model replace the stale ones this conversation will keep consulting. Only when the runtime
         // itself could not be read is the id withheld: it may be a dead RVS, and forwarding it would
         // make autoBindingInternal skip minting a fresh one and fail on the same dead id again.
         fallback.setAutoBindingRuntimeId(
            capturedAutoBindingRvs != null ? autoBindingRuntimeId : null);
         fallback.setWizRuntimeId(wizRuntimeId);
         fallback.setViewsheetIdentifier(viewsheetIdentifier);
         fallback.setCopy(request.isCopy());
         fallback.setAssemblyName(request.getAssemblyName());
         // A type switch must not drop the chart's filter, exactly as the fast path's
         // vsModel.setKeepCondition(true) below.
         fallback.setKeepCondition(true);
         // The target's own binding, as the AUTHORITATIVE full field list — this is what makes the
         // rebuilt temp chart describe the target rather than whatever autoBinding last built, and it
         // carries the target's ranking / sort / date level / formula along with the columns. Note this
         // is NOT `fieldConfigs`: that one is the caller's measures-only formula overrides (see
         // ChangeTypeRequest.fieldConfigs), and forwarding it here would filter the worksheet down to
         // those measures alone, silently dropping every dimension from the rebuild. It is still
         // applied post-hoc onto the resulting assembly below, so an explicit caller formula wins.
         //
         // Empty (target unresolvable, or no worksheet) leaves selectBindColumns binding every visible
         // worksheet column, which is what this branch did before it could read the target at all —
         // and with it the residue of the gap this replaced: nothing to seed FROM means a rebuild
         // still cannot recover settings accumulated before an expired recommendation runtime.
         fallback.setFieldConfigs(targetFieldConfigs);
         fallback.setWsTableName(sourceTableName(targetAssembly));
         AutoBindingResponse resp = autoBindingInternal(fallback, user, true);
         CreateViewsheetResult result = resp.getVisualizationResult();

         if(result == null) {
            result = new CreateViewsheetResult();
         }

         // Forward the newly created autoBindingRuntimeId so the client can use the fast
         // path on subsequent changeType calls instead of triggering another full autoBinding.
         result.setAutoBindingRuntimeId(resp.getAutoBindingRuntimeId());

         // The field list carried one binding per column, so a column the target bound both
         // statically and through a "$(...)" reference now has one field, following the reference
         // (see resolveDynamicFieldConfigs). Say so rather than drop the static binding silently.
         if(!targetFieldConfigs.isEmpty()) {
            for(DynamicColumnCollision collision : dynamicColumnCollisions(targetAssembly)) {
               result.addWarning("binding", collision.column() + " was bound both directly and " +
                  "through " + collision.dynamicValue() + "; the rebuilt binding has one " +
                  collision.column() + " field, which follows " + collision.dynamicValue() + ".");
            }
         }

         // One field per column survives the rebuild, and a dimension always wins over a measure of
         // the same column, so say which measure was dropped rather than lose it silently.
         for(String dropped : crossKindDroppedFields(targetFieldConfigs)) {
            result.addWarning("binding", dropped);
         }

         // Populate headers/rows for data insight (same as the fast path below).
         if(result.getAssemblyName() != null) {
            try {
               String fallbackRuntimeId = !Tool.isEmptyString(result.getRuntimeId())
                  ? result.getRuntimeId() : wizRuntimeId;

               // Override the freshly-recommended assembly's formulas with the caller's already-
               // resolved ones BEFORE fetching data, so the fetched headers/rows already reflect it
               // instead of the generic per-type default autoBindingInternal() picked blind.
               if(!configMap.isEmpty()) {
                  applyResolvedFormulaOverrides(fallbackRuntimeId, result.getAssemblyName(), configMap, user);
                  // Record them on the temp chart of the RVS autoBindingInternal just created, too.
                  // Applying them only to the rendered assembly would let the NEXT changeType drop them
                  // again — reintroducing this PR's bug one turn later rather than merely failing to
                  // recover the older history the gap above describes.
                  recordFieldConfigsOnTempChart(resp.getAutoBindingRuntimeId(), configMap, user);
               }

               CreateViewsheetResult dataResult = wizVsService.fetchAssemblyData(
                  fallbackRuntimeId, result.getAssemblyName(), user);
               result.setHeaders(dataResult.getHeaders());
               result.setRows(dataResult.getRows());
               result.setHasData(dataResult.getHasData());
               result.setTruncated(dataResult.getTruncated());

               // Carry the highlight from the chart being switched away from onto the rebuilt chart,
               // then invalidate the graph fetchAssemblyData (above) already cached from before the
               // highlight was attached — see syncHighlightOnTypeChange's javadoc.
               syncHighlightOnTypeChange(
                  targetAssembly, fallbackRuntimeId, viewsheetIdentifier, result.getAssemblyName(), user);
            }
            catch(Exception e) {
               LOG.warn("changeType fallback: failed to fetch assembly data for insight (non-critical): {}", e.getMessage());
               LOG.debug("changeType fallback: fetch assembly data stack trace", e);
            }
         }

         // In its own try, AFTER the catch above and AFTER syncHighlightOnTypeChange, so the state
         // describes the rebuilt chart with its carried highlight and can never fail the switch.
         fillChangeTypeAssemblyState(
            result, !Tool.isEmptyString(result.getRuntimeId()) ? result.getRuntimeId() : wizRuntimeId, user);

         return result;
      }

      // 3. Select the recommendation for the requested type. changeType is an explicit user type
      // switch (no explicit-binding pins in play), so the unconstrained chartInfos fallback is fine.
      VSObjectRecommendation selectedRec = findRecByType(visualizationType, model, false);
      // The requested type has no candidate for this data, so the first recommendation is used instead.
      // The chart still changes and the call still returns 200 with ordinary coordinates, so the caller
      // has no way to notice — and it narrates the type IT asked for, which is how "changed to a pie"
      // ends up printed above a bar chart. Recorded here, where both names are still in hand.
      String substitutedType = null;

      if(selectedRec == null) {
         selectedRec = model.getRecommendationList().stream()
            .filter(r -> !(r instanceof VSFilterRecommendation))
            .findFirst()
            .orElse(null);

         if(selectedRec instanceof VSChartRecommendation vcr) {
            vcr.setSelectedIndex(0);
         }

         if(selectedRec != null) {
            substitutedType = selectedRecommendationType(selectedRec);
         }
      }

      if(selectedRec == null || Tool.isEmptyString(worksheetId) || Tool.isEmptyString(wizRuntimeId)) {
         LOG.warn("changeType skipped: selectedRec={}, worksheetId='{}', wizRuntimeId='{}'",
                  selectedRec, worksheetId, wizRuntimeId);

         CreateViewsheetResult skipped = new CreateViewsheetResult();

         // Only the recommendation-list case is reported: an empty list means this data supports no
         // chart at all, which is about what the user asked for. Empty worksheetId/wizRuntimeId are
         // defensive — the caller failed to send its own coordinates, which is a bug in the caller and
         // belongs in the log, not in front of the user.
         if(selectedRec == null) {
            skipped.addWarning("chartType",
               "No chart type could be applied to this data, so the chart was left unchanged.");
         }

         return skipped;
      }

      // Mirror the wizard path: update autoBindingRvs so its state stays consistent
      // (calc fields, format, legend, cleanup of previous temp assembly).
      VSAssembly primaryAssembly = null;

      if(capturedAutoBindingRvs != null) {
         primaryAssembly = refreshVisualizationBinding(selectedRec, capturedAutoBindingRvs, user);

         // Restore the field settings the user has accumulated (top-N, sort, date level, formula) from
         // the temp chart. The recommendation model read above is the CACHED one, so its candidates were
         // cloned from the temp chart back when autoBinding ran — a snapshot from before every edit
         // since. Without this a type switch renders from that snapshot and silently drops them.
         // Runs BEFORE applyResolvedFormulaOverrides so an explicit caller fieldConfigs still wins.
         applyTempChartFieldSettings(capturedAutoBindingRvs, primaryAssembly);

         // Re-apply the caller's resolved formulas to the freshly-selected recommendation — this
         // model's own candidate for `visualizationType` was built independent of them (see
         // ChangeTypeRequest.fieldConfigs javadoc).
         if(!configMap.isEmpty()) {
            applyResolvedFormulaOverrides(primaryAssembly, configMap);
         }
      }

      // 4. Place the new primary in wizRuntimeId without executing the sandbox.
      VisualizationConfig sourceConfig = new VisualizationConfig();
      VisualizationConfig.DataSource ds = new VisualizationConfig.DataSource();
      ds.setSource(worksheetId);
      sourceConfig.setData(ds);

      CreateVisualizationModel vsModel = new CreateVisualizationModel();
      vsModel.setConfig(sourceConfig);
      vsModel.setPrimaryAssembly(primaryAssembly);
      vsModel.setRuntimeId(wizRuntimeId);
      vsModel.setViewsheetIdentifier(viewsheetIdentifier);
      vsModel.setKeepCondition(true);
      vsModel.setCopy(request.isCopy());
      vsModel.setAssemblyName(request.getAssemblyName());
      // Record the outcome back onto the temp chart: applyTempChartFieldSettings above restored what the
      // temp chart already held, but the caller's own fieldConfigs (applied after it) are new information
      // this conversation should keep for the next rebuild.
      vsModel.setAutoBindingRuntimeId(autoBindingRuntimeId);

      final RuntimeViewsheet autoRvsForHook = capturedAutoBindingRvs;
      CreateViewsheetResult result = wizVsService.createViewsheetSkipExecution(vsModel, user,
         (wizRvs, asm) -> {
            if(asm instanceof ChartVSAssembly && autoRvsForHook != null) {
               WizardRecommenderUtil.syncCalcFields(autoRvsForHook.getViewsheet(), wizRvs.getViewsheet());
            }
         });

      if(Tool.isEmptyString(result.getRuntimeId())) {
         result.setRuntimeId(wizRuntimeId);
      }

      // Echo the autoBindingRuntimeId back so the client can reuse it on the next call.
      result.setAutoBindingRuntimeId(autoBindingRuntimeId);

      if(substitutedType != null) {
         result.addWarning("chartType",
            "A " + visualizationType + " chart is not available for this data, so a " +
            substitutedType + " chart was used instead.");
      }

      attachChangeTypeData(result, targetAssembly, viewsheetIdentifier, user);
      return result;
   }

   /**
    * The tail of changeType's fast path: rows for data insight, the highlight carried from the chart
    * being switched away from, then {@code assemblyState}. The state is filled in its own try AFTER
    * the fetch's catch and AFTER the highlight carry, so it describes the chart the caller receives
    * (carried highlight included) and is filled even when the fetch failed. Package-private so that
    * order is unit-testable without a full changeType.
    */
   void attachChangeTypeData(CreateViewsheetResult result, VSAssembly source,
                             String viewsheetIdentifier, Principal user)
   {
      if(result.getAssemblyName() == null) {
         return;
      }

      // Populate headers/rows so the caller can generate data insight.
      // createViewsheetSkipExecution omits row data for speed; fetch it here separately.
      try {
         CreateViewsheetResult dataResult = wizVsService.fetchAssemblyData(
            result.getRuntimeId(), result.getAssemblyName(), user);
         result.setHeaders(dataResult.getHeaders());
         result.setRows(dataResult.getRows());
         result.setHasData(dataResult.getHasData());
         result.setTruncated(dataResult.getTruncated());

         // Carry the highlight from the chart being switched away from onto the rebuilt chart,
         // then invalidate the graph fetchAssemblyData (above) already cached from before the
         // highlight was attached — see syncHighlightOnTypeChange's javadoc.
         syncHighlightOnTypeChange(
            source, result.getRuntimeId(), viewsheetIdentifier, result.getAssemblyName(), user);
      }
      catch(Exception e) {
         LOG.warn("changeType: failed to fetch assembly data for insight (non-critical): {}", e.getMessage());
         LOG.debug("changeType: fetch assembly data stack trace", e);
      }

      fillChangeTypeAssemblyState(result, result.getRuntimeId(), user);
   }

   /**
    * Fills {@code result.assemblyState} for a changeType result from the live assembly. Best-effort:
    * a failure is logged at debug and never fails the type switch that already succeeded.
    */
   void fillChangeTypeAssemblyState(CreateViewsheetResult result, String runtimeId, Principal user) {
      if(result == null || result.getAssemblyName() == null) {
         return;
      }

      try {
         wizVsService.fillAssemblyState(runtimeId, result.getAssemblyName(), user, result);
      }
      catch(Exception e) {
         LOG.debug("changeType: could not fill the assembly state of '{}'", result.getAssemblyName(), e);
      }
   }

   /**
    * Applies chart-level FORMAT properties (axis titles, y-axis scale, legend placement) to an
    * existing runtime chart and re-renders it. Only the non-null request fields are applied; the
    * rest of the chart is left untouched. Returns the re-executed chart's sampled data (the format
    * change affects the rendered chart, not the underlying rows).
    */
   public CreateViewsheetResult setChartFormat(ChartFormatRequest request, Principal user)
      throws Exception
   {
      // Action-level gate ("Visual Composer -> Data Viewsheet"): mutates and (below) persists a
      // viewsheet, so require the composer action right before touching the runtime. Mirrors autoBinding.
      if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(Catalog.getCatalog().getString(
            "composer.authorization.permissionDenied"));
      }

      RuntimeViewsheet rvs = WizUtil.getViewsheetOrRestore(
         viewsheetService, request.getWizRuntimeId(), request.getViewsheetIdentifier(), user);

      if(rvs == null || rvs.getViewsheet() == null) {
         // IllegalArgumentException, not Exception: a missing runtime/assembly is a CALLER error. The
         // controller maps IllegalArgumentException to 400 WITH this message, whereas the generic
         // Exception path returns 500 and a canned "An unexpected error occurred. Please try again."
         // that discards the only useful detail — leaving the caller unable to tell a stale chart
         // reference (never retryable) from a real server fault (worth replaying).
         throw new IllegalArgumentException("Chart runtime not found: " + request.getWizRuntimeId());
      }

      String effRuntimeId = rvs.getID();

      VSAssembly assembly = rvs.getViewsheet().getAssembly(request.getAssemblyName());

      if(!(assembly instanceof ChartVSAssembly chart)) {
         throw new IllegalArgumentException("Chart assembly not found: " + request.getAssemblyName());
      }

      // Refuse an impossible axis scale BEFORE anything is mutated (the copy below, the titles, the
      // axis block): a rejected request must leave the chart exactly as it was.
      requireValidAxisScale(request, chart.getChartInfo().getVSChartInfo());

      String copyNote = null;
      // Options this request asked for that end up not taking effect. Collected as the options are
      // walked rather than derived afterwards: by the time the method returns, the reason a particular
      // setting was skipped is no longer recoverable from the chart.
      List<ApplyWarning> warnings = new ArrayList<>();
      String targetAssemblyName = request.getAssemblyName();
      VSAssembly demotedOriginal = null;
      VSAssembly rollbackCopy = null;

      // Copy-then-apply: duplicate the chart BEFORE applying the format change, so the original
      // (request.getAssemblyName()) is left untouched and the requested change lands on a new,
      // parallel copy instead. source (assembly) must already be the primary assembly — see
      // WizVsService.duplicatePrimaryAssembly.
      if(request.isCopy()) {
         VSAssembly duplicated = wizVsService.duplicatePrimaryAssembly(rvs, assembly);

         if(duplicated instanceof ChartVSAssembly dupChart) {
            demotedOriginal = assembly;
            rollbackCopy = dupChart;
            assembly = dupChart;
            chart = dupChart;
            targetAssemblyName = dupChart.getName();
         }
         else {
            copyNote = "Copy requested but could not be created; format applied in place.";
            LOG.warn("setChartFormat: duplicatePrimaryAssembly failed for {}; falling back to in-place apply.",
               request.getAssemblyName());
         }
      }

      var info = chart.getChartInfo();
      ChartDescriptor desc = info.getChartDescriptor();
      VSChartInfo vsChartInfo = info.getVSChartInfo();
      CreateViewsheetResult result;

      // The copy (when one was made) has already been added to rvs.getViewsheet() and marked primary —
      // demotedOriginal/rollbackCopy stay non-null only in that case. Nothing through persistViewsheet
      // below is durably committed until persistViewsheet itself returns, so a thrown exception
      // anywhere in this block must undo that live-runtime mutation (remove the copy, restore the
      // original's primary flag) rather than leave the runtime viewsheet with an added/promoted copy
      // that the caller never learns about.
      try {
         // Chart (assembly-level) title — the heading shown above the plot. Setting a value also makes
         // the title visible, so a chart that defaulted to the generic "Chart" heading shows the
         // caller's text instead.
         if(request.getChartTitle() != null &&
            chart.getVSAssemblyInfo() instanceof ChartVSAssemblyInfo cinfo)
         {
            cinfo.setTitleValue(request.getChartTitle());
            cinfo.setTitleVisible(true);
         }

         // Axis titles
         if(desc != null && desc.getTitlesDescriptor() != null) {
            TitlesDescriptor titles = desc.getTitlesDescriptor();

            if(request.getXAxisTitle() != null && titles.getXTitleDescriptor() != null) {
               titles.getXTitleDescriptor().setTitleValue(request.getXAxisTitle());
            }

            if(request.getYAxisTitle() != null && titles.getYTitleDescriptor() != null) {
               titles.getYTitleDescriptor().setTitleValue(request.getYAxisTitle());
            }
         }

         // Y-axis scale — applied to the descriptor the RENDERER reads for each measure axis (see
         // scaleAxisDescriptors), not to whichever descriptor the ref happens to carry.
         boolean scaleChange = request.getYAxisMin() != null || request.getYAxisMax() != null ||
            request.getYAxisIncrement() != null || request.getYAxisLogarithmic() != null;
         // Set when a write below targets a descriptor the renderer also holds a runtime copy of, so
         // the copy must be rebuilt before the re-render (bug #83836).
         boolean axisRuntimeStale = false;

         // Counted rather than inferred from an else branch, because the ways this silently does
         // nothing are inside the success path: a pie has no measure on an axis shelf at all, and a
         // horizontal chart's Y shelf holds only the dimension (its descriptor is non-null, so a count
         // of "descriptors written" would call that an applied axis). Only a measure axis counts.
         int appliedAxes = 0;

         if(scaleChange) {
            List<AxisDescriptor> targets = scaleAxisDescriptors(vsChartInfo);

            for(AxisDescriptor ax : targets) {
               if(request.getYAxisMin() != null) {
                  ax.setMinimum(request.getYAxisMin());
               }

               if(request.getYAxisMax() != null) {
                  ax.setMaximum(request.getYAxisMax());
               }

               if(request.getYAxisIncrement() != null) {
                  ax.setIncrement(request.getYAxisIncrement());
               }

               if(request.getYAxisLogarithmic() != null) {
                  ax.setLogarithmicScale(request.getYAxisLogarithmic());
               }

               appliedAxes++;
            }

            axisRuntimeStale = appliedAxes > 0;
         }

         if(scaleChange && appliedAxes == 0) {
            warnings.add(new ApplyWarning("yAxisScale",
               "This chart has no Y axis measure (a pie, donut, radar or map has no linear value " +
               "axis), so the axis scale settings were not applied."));
         }

         // Axis color — the axis's OWN line and label color, distinct from the chart's DATA/series
         // color (set_chart_colors). X and Y are independent binding lists, so each is resolved and
         // reported separately, mirroring the Y-axis-scale block above.
         if(request.getXAxisColor() != null) {
            Color color = parseColor(request.getXAxisColor());
            int appliedXAxes = vsChartInfo != null
               ? applyAxisColor(vsChartInfo, vsChartInfo.getXFields(), color) : 0;
            axisRuntimeStale |= appliedXAxes > 0;

            if(appliedXAxes == 0) {
               warnings.add(new ApplyWarning("xAxisColor",
                  "This chart has no X axis, so the axis color was not applied."));
            }
         }

         if(request.getYAxisColor() != null) {
            Color color = parseColor(request.getYAxisColor());
            int appliedYAxes = vsChartInfo != null
               ? applyAxisColor(vsChartInfo, vsChartInfo.getYFields(), color) : 0;
            axisRuntimeStale |= appliedYAxes > 0;

            if(appliedYAxes == 0) {
               warnings.add(new ApplyWarning("yAxisColor",
                  "This chart has no Y axis, so the axis color was not applied."));
            }
         }

         // Legend placement
         if(request.getLegendPosition() != null && desc != null && desc.getLegendsDescriptor() != null) {
            int layout = legendLayout(request.getLegendPosition());

            if(layout < 0) {
               // Wording unchanged — it was already right. Moved off `note` because that field means
               // "your original chart was modified in place", which this is not: the rest of the format
               // request applied normally and only the legend was left alone.
               warnings.add(new ApplyWarning("legendPosition",
                  "Unknown legendPosition '" + request.getLegendPosition() +
                  "'; valid: none, top, right, bottom, left, in_place. Legend left unchanged."));
            }
            else {
               desc.getLegendsDescriptor().setLayout(layout);
            }
         }

         // Marker visibility, shape, and size
         if((request.getMarkerVisible() != null || request.getMarkerShape() != null
            || request.getMarkerSize() != null) && desc != null)
         {
            PlotDescriptor plot = desc.getPlotDescriptor();

            if(plot != null) {
               if(request.getMarkerVisible() != null) {
                  plot.setPointLine(request.getMarkerVisible());
               }

               if(request.getMarkerShape() != null) {
                  plot.setMarkerShape(request.getMarkerShape());

                  // The value is passed through unchanged — the renderer's own fallback is what decides
                  // what appears, and changing that here would alter charts that render today. But that
                  // fallback is silent: GraphGenerator.mapMarkerShape switches on the name and its
                  // default arm returns FILLED_CIRCLE, so "hexagon" draws circles and reports success.
                  // Validate only to SAY so.
                  if(!MARKER_SHAPES.contains(request.getMarkerShape().toLowerCase())) {
                     warnings.add(new ApplyWarning("markerShape",
                        "'" + request.getMarkerShape() + "' is not a marker shape I recognize (" +
                        String.join(", ", MARKER_SHAPES) + "), so the points are drawn as circles."));
                  }
               }

               if(request.getMarkerSize() != null) {
                  plot.setMarkerSize(request.getMarkerSize());
               }
            }
         }

         // Time-gap fill for line/area charts. fillTimeGap completes missing date periods (paired with
         // the date dimension's timeSeries); fillZero=false fills with null (vs 0); fillGapWithDash
         // chooses a dashed connector (true) vs a hard line break (false) across the null gap.
         if((request.getFillTimeGap() != null || request.getFillZero() != null
            || request.getFillGapWithDash() != null) && desc != null)
         {
            PlotDescriptor plot = desc.getPlotDescriptor();

            if(plot != null) {
               if(request.getFillTimeGap() != null) {
                  plot.setFillTimeGap(request.getFillTimeGap());
               }

               if(request.getFillZero() != null) {
                  plot.setFillZero(request.getFillZero());
               }

               if(request.getFillGapWithDash() != null) {
                  plot.setFillGapWithDash(request.getFillGapWithDash());
               }
            }
         }

         // Per-field display formats (percent / currency / decimal / date / duration). Applied last so
         // it runs against the chart the descriptor edits above have already settled, and inside this
         // try block so a bad field name rolls the copy back like any other failure here.
         applyFieldFormats(rvs, chart, request.getFieldFormats());

         // Invalidate the cached runtime descriptor so the change regenerates on re-execute.
         info.setRTChartDescriptor(null);

         // An axis scale / axis color edit is only picked up by the renderer after the runtime copies
         // of the axis descriptors are rebuilt: once a chart has rendered, each runtime ref holds its
         // own clone of the design descriptor and the renderer prefers it. This is the same sequence
         // the Composer's axis dialog (RegionPropertyDialogService.setAxisPropertyDialogModel) and
         // ChartRegionPropertyService run after an axis write. Nulling the RT descriptors is NOT
         // enough for a separated chart; VSChartInfo.clearRuntime() is what rebuilds the runtime refs.
         final boolean rebuildAxisRuntime = axisRuntimeStale;

         if(rebuildAxisRuntime) {
            if(chart.getVSAssemblyInfo() instanceof ChartVSAssemblyInfo chartAssemblyInfo) {
               chartAssemblyInfo.resetRuntimeValues();
            }

            if(vsChartInfo != null) {
               vsChartInfo.clearRuntime();
            }
         }

         // The cached VGraphPair holds a reference to this same VSChartInfo, so the sandbox's
         // staleness check (equalsContent against itself) can never detect the in-place mutation
         // above. Clear the cached graph explicitly — mirroring VSChartDataHandler — or every
         // subsequent render (including brand-new embed connections) serves the stale graph.
         final String assemblyNameForGraphClear = targetAssemblyName;
         ViewsheetSandbox sandbox = rvs.getViewsheetSandbox().orElse(null);

         if(sandbox != null) {
            if(rebuildAxisRuntime) {
               sandbox.updateAssembly(assemblyNameForGraphClear);
            }

            sandbox.clearGraph(assemblyNameForGraphClear);
         }

         // Fetch BEFORE persisting: fetchAssemblyData only reads the live runtime sandbox (already
         // mutated above), so its result doesn't depend on persist order, and keeping persistViewsheet
         // as the LAST possibly-throwing step means the rollback below never fires once the copy has
         // already been durably committed — after persistViewsheet succeeds, the copy is real, and
         // rolling back the live runtime at that point would desync it from the persisted asset instead
         // of undoing an in-progress change.
         result = wizVsService.fetchAssemblyData(effRuntimeId, targetAssemblyName, user);

         // Commit the mutation to the backing asset (the copy, when one was made — it was just added to
         // rvs.getViewsheet() by duplicatePrimaryAssembly, so persisting here is what makes it show up in
         // the persisted asset a later save_viewsheet call looks the assembly up from).
         // save_viewsheet clones the assembly from the PERSISTED viewsheet (not this live runtime), so a
         // format/color change left only on the runtime — the chart title above the plot in particular —
         // is silently dropped on save. Mirrors how create/changeType call persistViewsheet so their
         // changes survive a save.
         if(request.getViewsheetIdentifier() != null) {
            wizVsService.persistViewsheet(rvs.getViewsheet(), request.getViewsheetIdentifier(), user);
         }
      }
      catch(Exception e) {
         // Mirrors WizVsService.createViewsheet's own rollback (which wraps its persistViewsheet call
         // inside the same try/catch that undoes the assembly swap): covers the mutation-application
         // block above AND fetchAssemblyData/persistViewsheet, since all can leave the duplicated,
         // promoted-to-primary copy dangling and unreported if they fail before it is durably committed.
         if(rollbackCopy != null) {
            rvs.getViewsheet().removeAssembly(rollbackCopy.getName());
            demotedOriginal.setPrimary(true);
         }

         throw e;
      }

      if(result == null) {
         result = new CreateViewsheetResult();
      }

      // After the last change, the fetch and the persist, outside the rollback try and not inside
      // fetchAssemblyData (which also serves /viewsheet/assembly-data). Best-effort, never throws.
      wizVsService.fillAssemblyState(rvs, chart, user, result);

      result.setRuntimeId(effRuntimeId);
      result.setAssemblyName(targetAssemblyName);
      result.setTitle(chart.getTitle());

      if(request.getViewsheetIdentifier() != null) {
         result.setViewsheetIdentifier(request.getViewsheetIdentifier());
      }

      // note carries the copy fallback alone; every other "asked for but not applied" goes to warnings.
      // They used to be concatenated into this one field, which left the caller unable to tell the two
      // apart: a legend typo made a SUCCESSFUL copy read as a declined one, so the next edit in the same
      // turn duplicated the chart a second time.
      if(copyNote != null) {
         result.setNote(copyNote);
      }

      if(!warnings.isEmpty()) {
         result.setWarnings(warnings);
      }

      return result;
   }

   /**
    * Patterns used when the caller names a numeric type but no pattern. These are the composer's own
    * spec strings for each type (formatting-pane.component.ts, its decimal-adjust branch), but note
    * this is a DELIBERATE divergence from the wizard: picking "Percent" fresh in the Format pane
    * leaves formatSpec null. A pattern is supplied here because this API's callers describe intent
    * ("show it as a percentage") rather than authoring a DecimalFormat string, and a null spec would
    * make the type a no-op for them.
    */
   private static final Map<String, String> DEFAULT_FORMAT_SPECS = Map.of(
      XConstants.PERCENT_FORMAT, "#,##0.0%",
      XConstants.CURRENCY_FORMAT, "¤#.000",
      XConstants.DECIMAL_FORMAT, "###0.0");

   /** The format types the Format pane offers, plus CommaFormat, which is normalized away below. */
   private static final Set<String> SUPPORTED_FORMATS = Set.of(
      XConstants.DATE_FORMAT, XConstants.CURRENCY_FORMAT, XConstants.PERCENT_FORMAT,
      XConstants.DECIMAL_FORMAT, XConstants.COMMA_FORMAT, XConstants.MESSAGE_FORMAT,
      XConstants.DURATION_FORMAT);

   /**
    * Converts the wire model into the VSFormat the wizard's format machinery consumes, applying the
    * same normalizations VSWizardFormatService.updateFormat does so both entry points behave alike:
    * duration pad-zeros folded into the type, CommaFormat rewritten to DecimalFormat + "#,##0", and a
    * non-Custom dateSpec used as the pattern. It then goes further than that method in two places:
    * a DateFormat with a formatSpec but no dateSpec is read as Custom (the Format pane always sends a
    * dateSpec, an API caller often names only the pattern), and a numeric type given without a
    * pattern gets a default one — see DEFAULT_FORMAT_SPECS for why this API diverges there.
    *
    * <p>A null/blank type clears the field's user-defined format. An unrecognized one throws rather
    * than being dropped — silently ignoring it would render the chart unchanged with no indication
    * anything was wrong.
    */
   static VSFormat toVSFormat(String field, FieldFormatModel model) {
      VSFormat fmt = new VSFormat();
      String type = model == null || model.getFormat() == null ? null : model.getFormat().trim();

      if(type == null || type.isEmpty()) {
         return fmt;
      }

      String canonical = SUPPORTED_FORMATS.stream()
         .filter(supported -> supported.equalsIgnoreCase(type))
         .findFirst()
         .orElseThrow(() -> new IllegalArgumentException(
            "Unsupported format '" + type + "' for field '" + field + "'; valid: " +
            SUPPORTED_FORMATS.stream().sorted().collect(Collectors.joining(", "))));

      boolean padZeros = model.getDurationPadZeros() == null || model.getDurationPadZeros();
      String formatValue = FormatInfoModel.getDurationFormat(canonical, padZeros);
      String formatSpec = model.getFormatSpec();
      String dateSpec = model.getDateSpec();

      if(XConstants.COMMA_FORMAT.equals(formatValue)) {
         formatValue = XConstants.DECIMAL_FORMAT;
         formatSpec = "#,##0";
      }
      else if(XConstants.DATE_FORMAT.equals(formatValue)) {
         String namedSpec = dateSpec == null ? "" : dateSpec.trim();

         // A named dateSpec (FULL, LONG, ...) is itself the pattern. "Custom" keeps formatSpec, and so
         // does no dateSpec at all: that is what a caller sends when it only knows the SimpleDateFormat
         // pattern, and letting the missing dateSpec replace it would drop the pattern the caller
         // asked for and render the default instead (bug #76130).
         if(!namedSpec.isEmpty() && !"Custom".equalsIgnoreCase(namedSpec)) {
            formatSpec = namedSpec;
         }
         else if(formatSpec != null && formatSpec.isBlank()) {
            formatSpec = null;
         }
      }
      else if(formatSpec == null || formatSpec.isEmpty()) {
         formatSpec = DEFAULT_FORMAT_SPECS.get(formatValue);
      }

      fmt.setFormatValue(formatValue);
      fmt.setFormatExtentValue(formatSpec);

      return fmt;
   }

   /**
    * Applies the request's per-field display formats to the chart, reusing the wizard's own apply step
    * (see VSWizardBindingHandler.applyFieldFormats). A key that names no ref in the current binding is
    * an error, not a no-op: StyleBI would render the chart unchanged and the caller would have no way
    * to tell its format request was dropped.
    */
   private void applyFieldFormats(RuntimeViewsheet rvs, ChartVSAssembly chart,
                                  Map<String, FieldFormatModel> fieldFormats)
   {
      if(fieldFormats == null || fieldFormats.isEmpty()) {
         return;
      }

      List<ChartRef> refs = VSWizardBindingHandler.collectFormattableRefs(chart.getVSChartInfo());
      Map<String, VSFormat> formats = new LinkedHashMap<>();

      // Validate EVERY entry before applying any of them. applyFieldFormats mutates the live chart for
      // the fields it matches and only then reports the ones it could not, so validating afterwards
      // would leave a mixed valid/invalid request partially applied — and the non-copy path (the
      // default) has no rollback for property writes, only for the assembly duplication. The caller
      // would get a 400 for the whole request while some of it had already taken effect.
      Set<String> unknown = new LinkedHashSet<>();

      for(Map.Entry<String, FieldFormatModel> entry : fieldFormats.entrySet()) {
         String field = entry.getKey();

         if(refs.stream().noneMatch(ref -> field.equals(ref.getFullName()))) {
            unknown.add(field);
            continue;
         }

         VSFormat format = toVSFormat(field, entry.getValue());
         WizFormatChecks.checkFormatFitsFieldType(field, format, refs);
         formats.put(field, format);
      }

      if(!unknown.isEmpty()) {
         String bindable = refs.stream()
            .map(ChartRef::getFullName)
            .distinct()
            .sorted()
            .collect(Collectors.joining(", "));

         throw new IllegalArgumentException(
            "No such field(s) in this chart's binding: " + String.join(", ", unknown) +
            ". Bindable fields: " + (bindable.isEmpty() ? "(none)" : bindable));
      }

      // Everything resolved above, so nothing should come back unmatched; treated as a defect rather
      // than ignored if the handler's own traversal ever diverges from collectFormattableRefs.
      Set<String> unmatched = bindingHandler.applyFieldFormats(rvs, chart, formats);

      if(!unmatched.isEmpty()) {
         throw new IllegalStateException(
            "Field format(s) resolved against the binding but matched no ref on apply: " +
            String.join(", ", unmatched));
      }
   }

   /**
    * The marker shapes the renderer actually distinguishes, lower-cased.
    *
    * <p>Must stay in step with {@code GraphGenerator.mapMarkerShape}, which is the only place a shape
    * name is interpreted. Kept here rather than read from there because that method has no value set to
    * expose — it is a switch whose default arm swallows everything else, which is exactly why this list
    * is needed to notice a name it will swallow.
    */
   private static final Set<String> MARKER_SHAPES =
      Set.of("circle", "square", "diamond", "triangle", "cross", "x", "star");

   /** Maps a legend-position string to a {@link LegendsDescriptor} layout constant; -1 if unknown. */
   private static int legendLayout(String position) {
      return switch(position.toLowerCase()) {
         case "none" -> LegendsDescriptor.NO_LEGEND;
         case "top" -> LegendsDescriptor.TOP;
         case "right" -> LegendsDescriptor.RIGHT;
         case "bottom" -> LegendsDescriptor.BOTTOM;
         case "left" -> LegendsDescriptor.LEFT;
         case "in_place" -> LegendsDescriptor.IN_PLACE;
         default -> -1;
      };
   }

   /**
    * Sets chart COLORS in place on an existing runtime chart and re-renders. The mode is chosen from
    * the chart's color binding:
    *   - no field on color  -> static: staticColor applies to each measure ref.
    *   - dimension on color -> categorical: paletteName / colorList / categoryColors apply.
    *   - measure on color   -> gradient: paletteName resolves to a named gradient frame.
    * Returns a {@code note} on the result when a requested color could not be applied to the current
    * binding (in-place only — the caller should recreate with the right field on color).
    */
   public CreateViewsheetResult setChartColors(ChartColorsRequest request, Principal user)
      throws Exception
   {
      // Action-level gate ("Visual Composer -> Data Viewsheet"): mutates and (below) persists a
      // viewsheet, so require the composer action right before touching the runtime. Mirrors autoBinding.
      if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(Catalog.getCatalog().getString(
            "composer.authorization.permissionDenied"));
      }

      RuntimeViewsheet rvs = WizUtil.getViewsheetOrRestore(
         viewsheetService, request.getWizRuntimeId(), request.getViewsheetIdentifier(), user);

      if(rvs == null || rvs.getViewsheet() == null) {
         throw new IllegalArgumentException("Chart runtime not found: " + request.getWizRuntimeId());
      }

      String effRuntimeId = rvs.getID();

      VSAssembly assembly = rvs.getViewsheet().getAssembly(request.getAssemblyName());

      if(!(assembly instanceof ChartVSAssembly chart)) {
         throw new IllegalArgumentException("Chart assembly not found: " + request.getAssemblyName());
      }

      // Validate against the ORIGINAL chart, before the copy below. A duplicate carries the same colour
      // binding, so checking it here is equivalent — and rejecting BEFORE any assembly is added means a
      // bad request needs no rollback at all.
      VSChartInfo originalChartInfo = chart.getChartInfo().getVSChartInfo();
      validateColorRequest(
         originalChartInfo,
         originalChartInfo == null ? null : originalChartInfo.getColorField(),
         request);
      validateColorFormats(request);

      String copyNote = null;
      String targetAssemblyName = request.getAssemblyName();
      VSAssembly demotedOriginal = null;
      VSAssembly rollbackCopy = null;

      // Copy-then-apply: duplicate the chart BEFORE applying the color change, so the original
      // (request.getAssemblyName()) is left untouched and the requested change lands on a new,
      // parallel copy instead. source (assembly) must already be the primary assembly — see
      // WizVsService.duplicatePrimaryAssembly.
      if(request.isCopy()) {
         VSAssembly duplicated = wizVsService.duplicatePrimaryAssembly(rvs, assembly);

         if(duplicated instanceof ChartVSAssembly dupChart) {
            demotedOriginal = assembly;
            rollbackCopy = dupChart;
            assembly = dupChart;
            chart = dupChart;
            targetAssemblyName = dupChart.getName();
         }
         else {
            copyNote = "Copy requested but could not be created; colors applied in place.";
            LOG.warn("setChartColors: duplicatePrimaryAssembly failed for {}; falling back to in-place apply.",
               request.getAssemblyName());
         }
      }

      var info = chart.getChartInfo();
      VSChartInfo vsChartInfo = info.getVSChartInfo();
      AestheticRef colorField = vsChartInfo == null ? null : vsChartInfo.getColorField();
      CreateViewsheetResult result;
      // What the caller must be told about a dimension-colour request that still applied (pinned values
      // that kept their colour, keys that matched nothing, charts that follow the change).
      List<ApplyWarning> colorWarnings = new ArrayList<>();

      // The copy (when one was made) has already been added to rvs.getViewsheet() and marked primary —
      // demotedOriginal/rollbackCopy stay non-null only in that case. Nothing through persistViewsheet
      // below is durably committed until persistViewsheet itself returns, so a thrown exception (e.g.
      // ColorPalettes.getPalette / parseColor rejecting bad input) anywhere in this block must undo that
      // live-runtime mutation (remove the copy, restore the original's primary flag) rather than leave
      // the runtime viewsheet with an added/promoted copy the caller never learns about.
      try {
         if(colorField == null || colorField.getDataRef() == null) {
            if(request.getStaticColor() != null) {
               applyStaticColor(vsChartInfo, parseColor(request.getStaticColor()));
            }

            if(request.getMeasureColors() != null && !request.getMeasureColors().isEmpty()) {
               Map<String, Color> colors = new LinkedHashMap<>();

               for(Map.Entry<String, String> e : request.getMeasureColors().entrySet()) {
                  colors.put(e.getKey(), parseColor(e.getValue()));
               }

               applyMeasureColors(vsChartInfo, colors);
            }
         }
         else if(colorField.getDataRef() instanceof VSChartAggregateRef) {
            applyGradient(colorField, request);
         }
         else {
            // A dimension on color. Viewsheet.sharedFrames caches the frame the FIRST render of this
            // column produced and VSFrameVisitor.createVisualFrame swaps it back in (and writes it over the
            // design frame), so without this clear the new frame is discarded on the next render. Pure
            // cache invalidation, as every other colour-channel writer does, so the copy rollback below
            // does not undo it. Bug #83880.
            rvs.getViewsheet().clearSharedFrames();
            applyCategoricalColors(
               rvs.getViewsheet(), chart, colorField, request, rollbackCopy != null, colorWarnings);
         }

         info.setRTChartDescriptor(null);

         // The cached VGraphPair holds a reference to this same VSChartInfo, so the sandbox's
         // staleness check (equalsContent against itself) can never detect the in-place mutation
         // above. Clear the cached graph explicitly — mirroring VSChartDataHandler — or every
         // subsequent render (including brand-new embed connections) serves the stale graph.
         final String assemblyNameForGraphClear = targetAssemblyName;
         rvs.getViewsheetSandbox().ifPresent(box -> box.clearGraph(assemblyNameForGraphClear));

         // Fetch BEFORE persisting: fetchAssemblyData only reads the live runtime sandbox (already
         // mutated above), so its result doesn't depend on persist order, and keeping persistViewsheet
         // as the LAST possibly-throwing step means the rollback below never fires once the copy has
         // already been durably committed — after persistViewsheet succeeds, the copy is real, and
         // rolling back the live runtime at that point would desync it from the persisted asset instead
         // of undoing an in-progress change.
         result = wizVsService.fetchAssemblyData(effRuntimeId, targetAssemblyName, user);

         // Commit the mutation to the backing asset (the copy, when one was made — it was just added to
         // rvs.getViewsheet() by duplicatePrimaryAssembly, so persisting here is what makes it show up in
         // the persisted asset a later save_viewsheet call looks the assembly up from).
         // save_viewsheet clones the assembly from the PERSISTED viewsheet (not this live runtime), so a
         // format/color change left only on the runtime — the chart title above the plot in particular —
         // is silently dropped on save. Mirrors how create/changeType call persistViewsheet so their
         // changes survive a save.
         if(request.getViewsheetIdentifier() != null) {
            wizVsService.persistViewsheet(rvs.getViewsheet(), request.getViewsheetIdentifier(), user);
         }
      }
      catch(Exception e) {
         // Mirrors WizVsService.createViewsheet's own rollback (which wraps its persistViewsheet call
         // inside the same try/catch that undoes the assembly swap): covers the mutation-application
         // block above AND fetchAssemblyData/persistViewsheet, since all can leave the duplicated,
         // promoted-to-primary copy dangling and unreported if they fail before it is durably committed.
         if(rollbackCopy != null) {
            rvs.getViewsheet().removeAssembly(rollbackCopy.getName());
            demotedOriginal.setPrimary(true);
         }

         throw e;
      }

      if(result == null) {
         result = new CreateViewsheetResult();
      }

      colorWarnings.forEach(result::addWarning);

      if(request.getCategoryColors() != null && !request.getCategoryColors().isEmpty() &&
         colorField != null && colorField.getDataRef() != null &&
         !(colorField.getDataRef() instanceof VSChartAggregateRef))
      {
         warnUnknownCategoryKeys(rvs, targetAssemblyName, colorField, request, result);
      }

      // After the last change, the fetch and the persist, outside the rollback try and not inside
      // fetchAssemblyData (which also serves /viewsheet/assembly-data). Best-effort, never throws.
      wizVsService.fillAssemblyState(rvs, chart, user, result);

      result.setRuntimeId(effRuntimeId);
      result.setAssemblyName(targetAssemblyName);
      result.setTitle(chart.getTitle());

      if(request.getViewsheetIdentifier() != null) {
         result.setViewsheetIdentifier(request.getViewsheetIdentifier());
      }

      // Only the copy-decline notice can reach `note` now: a colour that does not fit the binding is
      // rejected up front with a 400 instead of being reported here. That is what makes `note` on this
      // endpoint mean exactly one thing, so a caller can act on it without parsing prose.
      if(copyNote != null) {
         result.setNote(copyNote);
      }

      return result;
   }

   /**
    * Reads what this chart's COLOR aesthetic can accept. Pure read: no mutation, no persist, no copy.
    *
    * Everything here is StyleBI's own determination, deliberately: which field colors the chart
    * (getColorField() — the group slot plays no part), whether it is categorical or continuous
    * (VSChartAggregateRef), and which measures can carry an aesthetic (getAestheticAggregateRefs, whose
    * derivation differs per chart type). A caller that re-derived any of these from a binding echo would
    * have to track those per-type rules itself and would drift the first time one changed.
    */
   public ChartAestheticModel getChartAestheticModel(ChartAestheticModelRequest request, Principal user)
      throws Exception
   {
      if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(Catalog.getCatalog().getString(
            "composer.authorization.permissionDenied"));
      }

      RuntimeViewsheet rvs = WizUtil.getViewsheetOrRestore(
         viewsheetService, request.getWizRuntimeId(), request.getViewsheetIdentifier(), user);

      if(rvs == null || rvs.getViewsheet() == null) {
         throw new IllegalArgumentException("Chart runtime not found: " + request.getWizRuntimeId());
      }

      VSAssembly assembly = rvs.getViewsheet().getAssembly(request.getAssemblyName());

      if(!(assembly instanceof ChartVSAssembly chart)) {
         throw new IllegalArgumentException("Chart assembly not found: " + request.getAssemblyName());
      }

      VSChartInfo vsChartInfo = chart.getChartInfo().getVSChartInfo();
      AestheticRef colorField = vsChartInfo == null ? null : vsChartInfo.getColorField();

      ChartAestheticModel model = new ChartAestheticModel();
      // Unconditional: the restore above may have revived the runtime under a new id, and an apply sent
      // to the old one lands on a dead instance.
      model.setRuntimeId(rvs.getID());
      model.setAestheticAggregates(collectAestheticAggregates(vsChartInfo));

      if(colorField != null && colorField.getDataRef() != null) {
         DataRef ref = colorField.getDataRef();
         boolean measure = ref instanceof VSChartAggregateRef;
         String fullName = WizVsService.slotName(ref);
         model.setColorField(new ChartAestheticModel.ColorField(
            fullName, measure ? "measure" : "dimension"));

         // Values only for a dimension: a measure on color is a continuous scale, where per-value colors
         // have no meaning and the list would be a large, useless read.
         if(!measure) {
            model.setColorValues(
               wizVsService.collectColorValues(rvs, request.getAssemblyName(), fullName));
         }
      }

      return model;
   }

   /**
    * Reads back the STORED format of a chart: the title, axis titles, legend, y scale, time-gap flags
    * and per-field caption / display format that {@link #setChartFormat} writes. Pure read.
    *
    * Every value comes from the object setChartFormat writes it to (the assembly info's title, the
    * TitlesDescriptor, the LegendsDescriptor, the renderer's measure AxisDescriptor, the PlotDescriptor,
    * and each ref's caption and user-defined text format), so a caller sees what was applied rather
    * than what it asked for. A value never set is null; defaults are not reported as set.
    */
   public ChartFormatModel getChartFormatModel(ChartAestheticModelRequest request, Principal user)
      throws Exception
   {
      if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(Catalog.getCatalog().getString(
            "composer.authorization.permissionDenied"));
      }

      RuntimeViewsheet rvs = WizUtil.getViewsheetOrRestore(
         viewsheetService, request.getWizRuntimeId(), request.getViewsheetIdentifier(), user);

      if(rvs == null || rvs.getViewsheet() == null) {
         throw new IllegalArgumentException("Chart runtime not found: " + request.getWizRuntimeId());
      }

      VSAssembly assembly = rvs.getViewsheet().getAssembly(request.getAssemblyName());

      if(!(assembly instanceof ChartVSAssembly chart)) {
         throw new IllegalArgumentException("Chart assembly not found: " + request.getAssemblyName());
      }

      ChartFormatModel model = new ChartFormatModel();
      model.setRuntimeId(rvs.getID());
      model.setAssemblyName(request.getAssemblyName());

      if(chart.getVSAssemblyInfo() instanceof ChartVSAssemblyInfo cinfo) {
         String title = cinfo.getTitleValue();
         model.setChartTitle(Tool.isEmptyString(title) ? null : title);
         model.setChartTitleVisible(cinfo.isTitleVisible());
      }

      var info = chart.getChartInfo();
      ChartDescriptor desc = info == null ? null : info.getChartDescriptor();
      VSChartInfo vsChartInfo = info == null ? null : info.getVSChartInfo();

      if(desc != null) {
         TitlesDescriptor titles = desc.getTitlesDescriptor();

         if(titles != null) {
            model.setXAxisTitle(storedTitle(titles.getXTitleDescriptor()));
            model.setYAxisTitle(storedTitle(titles.getYTitleDescriptor()));
         }

         LegendsDescriptor legends = desc.getLegendsDescriptor();

         if(legends != null) {
            model.setLegendPosition(legendPosition(legends.getLayout()));
         }

         PlotDescriptor plot = desc.getPlotDescriptor();

         if(plot != null) {
            model.setFillTimeGap(plot.isFillTimeGap());
            model.setFillZero(plot.isFillZero());
            model.setFillGapWithDash(plot.isFillGapWithDash());
         }
      }

      List<AxisDescriptor> axes = scaleAxisDescriptors(vsChartInfo);

      if(!axes.isEmpty()) {
         AxisDescriptor axis = axes.get(0);
         model.setYAxisMin(axis.getMinimum() == null ? null : axis.getMinimum().doubleValue());
         model.setYAxisMax(axis.getMaximum() == null ? null : axis.getMaximum().doubleValue());
         model.setYAxisIncrement(
            axis.getIncrement() == null ? null : axis.getIncrement().doubleValue());
         model.setYAxisLogarithmic(axis.isLogarithmicScale() ? Boolean.TRUE : null);
      }

      model.setFields(collectFieldFormats(vsChartInfo));
      return model;
   }

   private static String storedTitle(TitleDescriptor descriptor) {
      String title = descriptor == null ? null : descriptor.getTitleValue();
      return Tool.isEmptyString(title) ? null : title;
   }

   /** Inverse of {@link #legendLayout}; null for a layout constant that has no position name. */
   static String legendPosition(int layout) {
      return switch(layout) {
         case LegendsDescriptor.NO_LEGEND -> "none";
         case LegendsDescriptor.TOP -> "top";
         case LegendsDescriptor.RIGHT -> "right";
         case LegendsDescriptor.BOTTOM -> "bottom";
         case LegendsDescriptor.LEFT -> "left";
         case LegendsDescriptor.IN_PLACE -> "in_place";
         default -> null;
      };
   }

   /**
    * Each formattable ref once, by full name, with the caption and user-defined format that
    * applyTitleAndFormat / VSWizardBindingHandler.applyFieldFormats write to the ref.
    */
   private static List<ChartFormatModel.FieldFormat> collectFieldFormats(VSChartInfo vsChartInfo) {
      List<ChartFormatModel.FieldFormat> fields = new ArrayList<>();
      Set<String> seen = new HashSet<>();

      for(ChartRef ref : VSWizardBindingHandler.collectFormattableRefs(vsChartInfo)) {
         String fullName = ref.getFullName();

         if(Tool.isEmptyString(fullName) || !seen.add(fullName)) {
            continue;
         }

         String caption = null;

         if(ref instanceof VSDimensionRef dim) {
            caption = dim.getCaption();
         }
         else if(ref instanceof VSAggregateRef agg) {
            caption = agg.getCaption();
         }

         fields.add(new ChartFormatModel.FieldFormat(
            fullName, ref instanceof ChartAggregateRef ? "measure" : "dimension",
            Tool.isEmptyString(caption) ? null : caption, storedFieldFormat(ref)));
      }

      return fields;
   }

   private static ChartFormatModel.Format storedFieldFormat(ChartRef ref) {
      CompositeTextFormat textFormat = ref.getTextFormat();
      var userFormat = textFormat == null || textFormat.getUserDefinedFormat() == null
         ? null : textFormat.getUserDefinedFormat().getFormat();

      if(userFormat == null || Tool.isEmptyString(userFormat.getFormat())) {
         return null;
      }

      String type = userFormat.getFormat();
      String spec = userFormat.getFormatSpec();
      Boolean padZeros = null;

      if(XConstants.DURATION_FORMAT.equals(type)) {
         padZeros = Boolean.TRUE;
      }
      else if(XConstants.DURATION_FORMAT_PAD_NON.equals(type)) {
         type = XConstants.DURATION_FORMAT;
         padZeros = Boolean.FALSE;
      }

      String dateSpec = XConstants.DATE_FORMAT.equals(type) && spec != null &&
         NAMED_DATE_STYLES.contains(spec.toUpperCase()) ? spec.toUpperCase() : null;

      return new ChartFormatModel.Format(type, Tool.isEmptyString(spec) ? null : spec, dateSpec,
                                         padZeros);
   }

   private static final Set<String> NAMED_DATE_STYLES = Set.of("FULL", "LONG", "MEDIUM", "SHORT");

   /**
    * The measures that can carry a color / marker aesthetic, runtime refs preferred.
    *
    * Runtime first because that is what the renderer reads and the two can diverge (a chart-type change
    * or a date comparison rewrites the runtime aggregates); design refs are the pre-execution fallback.
    * Names are getFullName(), the same spelling measureColors keys and the binding echo use.
    */
   private List<ChartAestheticModel.AestheticAggregate> collectAestheticAggregates(VSChartInfo vsChartInfo) {
      List<ChartAestheticModel.AestheticAggregate> aggregates = new ArrayList<>();

      if(vsChartInfo == null) {
         return aggregates;
      }

      List<ChartAggregateRef> refs = vsChartInfo.getAestheticAggregateRefs(true);

      if(refs == null || refs.isEmpty()) {
         refs = vsChartInfo.getAestheticAggregateRefs(false);
      }

      if(refs == null) {
         return aggregates;
      }

      Set<String> seen = new HashSet<>();

      for(ChartAggregateRef ref : refs) {
         if(ref instanceof VSAggregateRef agg) {
            String fullName = agg.getFullName();

            if(fullName != null && !fullName.isEmpty() && seen.add(fullName)) {
               aggregates.add(new ChartAestheticModel.AestheticAggregate(fullName));
            }
         }
      }

      return aggregates;
   }

   /**
    * Applies a single static color to every bound measure (aggregate) ref — both the design
    * refs (so the change persists across runtime regeneration and save) and the runtime refs
    * (the renderer reads getRTYFields()/getRTXFields(), clones made at execution time, so
    * painting only the design refs would leave the next render on the old color).
    */
   private void applyStaticColor(VSChartInfo vsChartInfo, Color color) {
      for(VSChartAggregateRef agg : collectAggregateRefs(vsChartInfo)) {
         agg.setColorFrame(new StaticColorFrame(color));
      }
   }

   /**
    * Applies a color to individual measures, keyed by full name — the per-series counterpart of
    * applyStaticColor, which cannot express "only this measure" because it paints all of them.
    *
    * Keys were validated against the aesthetic aggregates before anything was mutated, so an unmatched
    * name cannot reach here; matching against every bound aggregate ref (rather than the aesthetic list)
    * is what makes the design and runtime clones both get painted.
    */
   private void applyMeasureColors(VSChartInfo vsChartInfo, Map<String, Color> colors) {
      for(VSChartAggregateRef agg : collectAggregateRefs(vsChartInfo)) {
         Color color = colors.get(agg.getFullName());

         if(color != null) {
            agg.setColorFrame(new StaticColorFrame(color));
         }
      }
   }

   /**
    * Every measure ref a colour can be painted on, DESIGN and RUNTIME both.
    *
    * Design refs so the change survives runtime regeneration and a save; runtime refs because the
    * renderer reads getRTYFields()/getRTXFields(), which are clones made at execution time — painting
    * only the design refs leaves the next render on the old color.
    *
    * The X/Y arrays alone are NOT enough, and the union with getAestheticAggregateRefs is what keeps this
    * set a superset of the one validateMeasureKeys validates against. Those two are not the same list:
    * GanttVSChartInfo adds its start/end/milestone fields to getAestheticAggregateRefs, and none of them
    * live in X or Y. Validating against one list and painting from the other let a measureColors key pass
    * every check and then paint nothing — silently, which is the exact failure this endpoint exists to
    * remove. Deriving the paint set from both sources makes them agree for every chart type rather than
    * for the ones someone remembered to special-case.
    */
   private List<VSChartAggregateRef> collectAggregateRefs(VSChartInfo vsChartInfo) {
      List<VSChartAggregateRef> aggregates = new ArrayList<>();

      if(vsChartInfo == null) {
         return aggregates;
      }

      List<DataRef> refs = new ArrayList<>();

      for(ChartRef[] slot : new ChartRef[][]{
         vsChartInfo.getYFields(), vsChartInfo.getXFields(),
         vsChartInfo.getRTYFields(), vsChartInfo.getRTXFields()
      }) {
         if(slot != null) {
            refs.addAll(Arrays.asList(slot));
         }
      }

      for(boolean runtime : new boolean[]{ false, true }) {
         List<ChartAggregateRef> aesthetic = vsChartInfo.getAestheticAggregateRefs(runtime);

         if(aesthetic != null) {
            refs.addAll(aesthetic);
         }
      }

      // Identity, not equals: the same measure appears as distinct design and runtime clones that must
      // BOTH be painted, and equals/hashCode on a ref would collapse them into one.
      Set<DataRef> seen = Collections.newSetFromMap(new IdentityHashMap<>());

      for(DataRef ref : refs) {
         if(ref instanceof VSChartAggregateRef agg && seen.add(ref)) {
            aggregates.add(agg);
         }
      }

      return aggregates;
   }

   /**
    * Rejects a color request that does not fit this chart's color binding, BEFORE anything is mutated.
    *
    * Validate-then-apply, and all-or-nothing. The alternative this replaces — applying whatever fit and
    * returning a prose `note` about the rest — was unusable by an automated caller in two ways. The note
    * shares one field with the copy-then-apply decline notice, so "your colors did not fit" and "the
    * duplicate could not be made" arrived indistinguishable; and a partial apply makes "did this land?"
    * unanswerable, so a retry re-applies the half that already succeeded.
    *
    * A 400 with the reason is what the caller can act on: it names the offending parameter, states what
    * the binding actually is, and names the parameter that WOULD work, which is enough for a retry to
    * correct itself. It also needs no rollback, since it is thrown before the copy is made.
    */
   private void validateColorRequest(VSChartInfo vsChartInfo, AestheticRef colorField,
                                     ChartColorsRequest request)
   {
      boolean hasStatic = request.getStaticColor() != null;
      boolean hasPalette = request.getPaletteName() != null;
      boolean hasList = request.getColorList() != null && !request.getColorList().isEmpty();
      boolean hasCategories = request.getCategoryColors() != null && !request.getCategoryColors().isEmpty();
      boolean hasMeasures = request.getMeasureColors() != null && !request.getMeasureColors().isEmpty();

      if(!hasStatic && !hasPalette && !hasList && !hasCategories && !hasMeasures) {
         throw badColorRequest("No color provided. Pass one of staticColor, measureColors, paletteName, " +
            "colorList, or categoryColors.");
      }

      // paletteName and colorList both replace the SAME CategoricalColorFrame, so accepting both would
      // silently discard one of them (colorList's setDefaultColors overwrites the palette just installed).
      if(hasPalette && hasList) {
         throw badColorRequest("paletteName and colorList are mutually exclusive (both replace the " +
            "categorical color frame). Pass exactly one; categoryColors may be combined with either.");
      }

      boolean hasColorField = colorField != null && colorField.getDataRef() != null;
      boolean measureOnColor = hasColorField && colorField.getDataRef() instanceof VSChartAggregateRef;

      if(!hasColorField) {
         if(hasPalette || hasList || hasCategories) {
            throw badColorRequest("This chart has no color dimension, so a palette / color list / " +
               "per-category colors cannot apply. Use staticColor for one color across the measures, " +
               "measureColors to color individual measures, or recreate the chart with a dimension on " +
               "the color aesthetic.");
         }

         if(hasMeasures) {
            validateMeasureKeys(vsChartInfo, request.getMeasureColors().keySet());
         }

         return;
      }

      if(measureOnColor) {
         if(hasList || hasCategories) {
            throw badColorRequest("This chart has a measure on color (a continuous scale), so colorList " +
               "/ categoryColors do not apply. Use paletteName with a gradient name (" +
               VALID_GRADIENTS + ").");
         }

         if(hasStatic || hasMeasures) {
            throw badColorRequest("This chart uses a measure-driven color scale, so staticColor / " +
               "measureColors do not apply. Use paletteName with a gradient name (" +
               VALID_GRADIENTS + ").");
         }

         if(gradientFrameForName(request.getPaletteName()) == null) {
            throw badColorRequest("Unknown gradient '" + request.getPaletteName() +
               "'. Valid gradients: " + VALID_GRADIENTS + ".");
         }

         return;
      }

      if(hasStatic || hasMeasures) {
         throw badColorRequest("This chart has a dimension on color, so staticColor / measureColors do " +
            "not apply. Use paletteName, colorList, or categoryColors to color the categories.");
      }

      if(hasPalette && ColorPalettes.getPalette(request.getPaletteName()) == null) {
         throw badColorRequest("Unknown palette '" + request.getPaletteName() + "'. Valid palettes: " +
            String.join(", ", ColorPalettes.getPaletteNames()));
      }
   }

   /**
    * Parses every hex in the request so a malformed one is rejected before anything is mutated.
    *
    * parseColor already throws on a bad value, but it used to do so from INSIDE the apply, part-way
    * through a map — the earlier entries were already painted, and an in-place apply (no copy to roll
    * back) kept them. That is the partial apply this endpoint's all-or-nothing contract rules out, so the
    * parse happens here instead and the apply's own parseColor calls re-parse known-good strings.
    */
   private void validateColorFormats(ChartColorsRequest request) {
      if(request.getStaticColor() != null) {
         parseColor(request.getStaticColor());
      }

      if(request.getColorList() != null) {
         request.getColorList().forEach(WizAutoBindingService::parseColor);
      }

      for(Map<String, String> colors : Arrays.asList(request.getCategoryColors(), request.getMeasureColors())) {
         if(colors != null) {
            colors.values().forEach(WizAutoBindingService::parseColor);
         }
      }
   }

   /**
    * Rejects measureColors keys that name no colorable measure.
    *
    * Naming a measure the chart does not have is otherwise silent: applyMeasureColors matches by full
    * name, finds nothing, and the chart renders unchanged while the call reports success. Listing the
    * real names in the message is what lets a retry fix the spelling instead of guessing again.
    */
   private void validateMeasureKeys(VSChartInfo vsChartInfo, Set<String> keys) {
      List<String> valid = collectAestheticAggregates(vsChartInfo).stream()
         .map(ChartAestheticModel.AestheticAggregate::getFullName)
         .collect(Collectors.toList());
      List<String> unknown = keys.stream().filter(k -> !valid.contains(k)).collect(Collectors.toList());

      if(!unknown.isEmpty()) {
         throw badColorRequest("measureColors names no colorable measure: " +
            String.join(", ", unknown) + ". Valid measures: " +
            (valid.isEmpty() ? "(none)" : String.join(", ", valid)) + ".");
      }
   }

   private static ResponseStatusException badColorRequest(String message) {
      return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
   }

   /**
    * Applies categorical colors to a dimension that is bound to the color aesthetic. Every fit check ran
    * in validateColorRequest before any mutation, so this only has to apply.
    *
    * Semantics (Bug #83880), for a chart that may already have rendered:
    *  - paletteName / colorList REPLACE the earlier per-value colours of the frame (the palette clone
    *    starts empty; for a list the frame's static assignments are dropped first, because the render
    *    writes every assigned colour back into the design frame and getColor prefers them to the list);
    *  - categoryColors alone MERGES into the existing colours; combined with a palette or list it is
    *    applied on top of them;
    *  - the previous frame's shareColors / useGlobal flags survive (a colour call must not silently change
    *    sharing; a palette clone would otherwise reset both to true);
    *  - viewsheet-level pins (Viewsheet.dimensionColors, the Composer's "fixed mapping") are re-imposed by
    *    the renderer over the frame while useGlobal, so a named pinned value is updated in the pin set
    *    (in place only) and a palette / list reports the pinned values that kept their colour;
    *  - a copy is never allowed to share colours with the original (shareColors=false) and never writes
    *    the viewsheet-level pins, or the original chart would adopt the copy's colours.
    */
   private void applyCategoricalColors(Viewsheet vs, ChartVSAssembly target, AestheticRef colorField,
                                       ChartColorsRequest request, boolean copy,
                                       List<ApplyWarning> warnings)
   {
      boolean hasPalette = request.getPaletteName() != null;
      boolean hasList = request.getColorList() != null && !request.getColorList().isEmpty();
      boolean hasCategories = request.getCategoryColors() != null &&
         !request.getCategoryColors().isEmpty();
      CategoricalColorFrame prev = colorField.getVisualFrame() instanceof CategoricalColorFrame cat ?
         cat : null;
      CategoricalColorFrame frame;

      if(hasPalette) {
         CategoricalColorFrame palette = ColorPalettes.getPalette(request.getPaletteName());

         if(palette == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown palette '" +
               request.getPaletteName() + "'. Valid palettes: " +
               String.join(", ", ColorPalettes.getPaletteNames()));
         }

         // Clone: getPalette() returns the shared singleton frame; never set/mutate it directly.
         frame = (CategoricalColorFrame) palette.clone();

         if(prev != null) {
            frame.setShareColors(prev.isShareColors());
            frame.setUseGlobal(prev.isUseGlobal());
         }
      }
      else {
         frame = prev != null ? prev : new CategoricalColorFrame();
      }

      if(hasList) {
         Color[] colors = request.getColorList().stream()
            .map(WizAutoBindingService::parseColor)
            .toArray(Color[]::new);
         frame.clearStatic();
         frame.setDefaultColors(colors);
      }

      if(hasCategories) {
         for(Map.Entry<String, String> e : request.getCategoryColors().entrySet()) {
            frame.setColor(Tool.getData(colorField.getDataType(), e.getKey()), parseColor(e.getValue()));
         }
      }

      if(copy) {
         // With shareColors the copy's frame becomes the column's shared frame and the ORIGINAL chart
         // adopts its colours on its next render (and writes them into its own design frame).
         frame.setShareColors(false);
      }

      String column = colorField.getFullName();
      Map<String, Color> pins = frame.isUseGlobal() ? vs.getDimensionColors(column) : Map.of();

      if(!pins.isEmpty()) {
         Set<String> keptPinned = new TreeSet<>(pins.keySet());
         Set<String> conflict = new TreeSet<>();

         if(hasCategories) {
            conflict.addAll(request.getCategoryColors().keySet());
            conflict.retainAll(pins.keySet());
         }

         if(!conflict.isEmpty() && copy) {
            // A pin write is viewsheet-wide, so it would recolour the original. Detach the copy from the
            // pins instead; its pinned values then follow the palette / list / named colours.
            frame.setUseGlobal(false);
            keptPinned.clear();
            warnings.add(new ApplyWarning("categoryColors", "Value(s) " + quote(conflict) +
               " are pinned for '" + column + "' at viewsheet level. The copy no longer follows the " +
               "pinned colours (useGlobal=false) so the requested colours show; the original chart and " +
               "the pins are unchanged."));
         }
         else if(!conflict.isEmpty()) {
            Map<String, Color> merged = new HashMap<>(pins);

            for(String key : conflict) {
               merged.put(key, parseColor(request.getCategoryColors().get(key)));
            }

            vs.setDimensionColors(column, merged);
            keptPinned.removeAll(conflict);
            warnings.add(new ApplyWarning("categoryColors", "Value(s) " + quote(conflict) +
               " are pinned for '" + column + "' at viewsheet level, so the pin was updated to the " +
               "requested colour. Other charts coloured by '" + column + "' now show it too."));
         }

         if(!keptPinned.isEmpty() && (hasPalette || hasList)) {
            warnings.add(new ApplyWarning(hasPalette ? "paletteName" : "colorList",
               "Value(s) " + quote(keptPinned) + " are pinned for '" + column + "' at viewsheet level " +
               "and kept their pinned colour; the " + (hasPalette ? "palette" : "list") +
               " applies to the other values. Name a pinned value in categoryColors to change it."));
         }
      }

      colorField.setVisualFrame(frame);

      if(!copy && frame.isShareColors()) {
         List<String> followers = new ArrayList<>();

         for(Assembly other : vs.getAssemblies()) {
            if(other != target && other instanceof ChartVSAssembly oc &&
               oc.getVSChartInfo() != null && oc.getVSChartInfo().getColorField() != null)
            {
               AestheticRef of = oc.getVSChartInfo().getColorField();

               if(of.getVisualFrame() instanceof CategoricalColorFrame ocf && ocf.isShareColors() &&
                  column.equals(of.getFullName()))
               {
                  followers.add(oc.getName());
               }
            }
         }

         if(!followers.isEmpty()) {
            warnings.add(new ApplyWarning("sharedColors", "Chart(s) " + quote(followers) +
               " colour '" + column + "' with shared colours and follow this change on their next render."));
         }
      }

      if(target.getVSChartInfo() != null && target.getVSChartInfo().isMultiAesthetic()) {
         warnings.add(new ApplyWarning("multiStyle", "This chart colours each measure separately " +
            "(multi-style); the colour was set on its chart-level colour field and may not change " +
            "the rendered marks."));
      }
   }

   private static String quote(Collection<String> values) {
      return values.stream().map(v -> "'" + v + "'").collect(Collectors.joining(", "));
   }

   /**
    * A categoryColors key that equals no value of the colour field is otherwise a silent no-op (the
    * frame just keeps an assignment for a value that never occurs). Reads the values the chart actually
    * rendered with, so it runs after fetchAssemblyData. Best effort: never throws, adds nothing when the
    * rendered frame cannot be read.
    */
   private void warnUnknownCategoryKeys(RuntimeViewsheet rvs, String assemblyName,
                                        AestheticRef colorField, ChartColorsRequest request,
                                        CreateViewsheetResult result)
   {
      try {
         ViewsheetSandbox box = rvs.getViewsheetSandbox().orElse(null);

         if(box == null) {
            return;
         }

         VGraphPair pair = box.getVGraphPair(assemblyName, true, null);

         if(pair == null || pair.getEGraph() == null || pair.getEGraph().getElementCount() == 0) {
            return;
         }

         ColorFrame rendered = pair.getEGraph().getElement(0).getColorFrame();

         if(!(rendered instanceof CategoricalColorFrame cat) || cat.getScale() == null) {
            return;
         }

         Set<String> values = new LinkedHashSet<>();

         for(Object v : cat.getScale().getValues()) {
            values.add(Tool.getDataString(v));
         }

         if(values.isEmpty()) {
            return;
         }

         List<String> unknown = request.getCategoryColors().keySet().stream()
            .filter(k -> !values.contains(k)).sorted().collect(Collectors.toList());

         if(!unknown.isEmpty()) {
            result.addWarning("categoryColors", "Key(s) " + quote(unknown) + " match no value of '" +
               colorField.getFullName() + "' on this chart (matching is exact, case-sensitive), so " +
               "nothing was coloured for them. Values: " +
               values.stream().limit(20).map(v -> "'" + v + "'").collect(Collectors.joining(", ")) +
               (values.size() > 20 ? ", ..." : ""));
         }
      }
      catch(Exception ex) {
         LOG.debug("setChartColors: could not check categoryColors keys against the rendered values", ex);
      }
   }

   /**
    * Applies a named gradient when a measure is on the color aesthetic. Only paletteName is meaningful
    * for a continuous color scale; validateColorRequest already rejected everything else, and rejected
    * an unknown gradient name, so this only has to apply.
    */
   private void applyGradient(AestheticRef colorField, ChartColorsRequest request) {
      colorField.setVisualFrame(gradientFrameForName(request.getPaletteName()));
   }

   /** The named gradients accepted by {@link #gradientFrameForName} (kept in sync with that switch). */
   private static final String VALID_GRADIENTS = "Blues, Reds, Greens, RdYlBu, RdYlGn, Heat";

   /** Maps a gradient name to its concrete frame (case-insensitive); null when unknown. */
   private static ColorFrame gradientFrameForName(String name) {
      return switch(name.trim().toLowerCase()) {
         case "blues" -> new BluesColorFrame();
         case "reds" -> new RedsColorFrame();
         case "greens" -> new GreensColorFrame();
         case "rdylbu" -> new RdYlBuColorFrame();
         case "rdylgn" -> new RdYlGnColorFrame();
         case "heat" -> new HeatColorFrame();
         default -> null;
      };
   }

   /**
    * Sets {@code color} as both the line color and the label text color on every ref's
    * {@link AxisDescriptor}, skipping a ref with none. Returns how many axes it actually touched, so
    * the caller can warn when a chart has no axis on that side (mirrors the Y-axis-scale block's own
    * appliedAxes counting, for the same reason: a chart with no matching axis still returns 200 and
    * nothing else marks that as a no-op).
    */
   private static int applyAxisColor(VSChartInfo info, ChartRef[] refs, Color color) {
      int applied = 0;

      if(refs != null) {
         for(ChartRef ref : refs) {
            AxisDescriptor axis = rendererAxisDescriptor(info, ref);

            if(axis == null) {
               continue;
            }

            axis.setLineColor(color);
            axis.getAxisLabelTextFormat().setColor(color);
            applied++;
         }
      }

      return applied;
   }

   /**
    * The descriptor the renderer reads for {@code ref}'s axis: the ref's own when the graph is
    * separated (or the ref is a dimension), the chart's shared primary descriptor for a measure of a
    * shared graph, and the shared secondary descriptor for a secondary-Y measure. This is the choice
    * the Composer's axis dialog makes ({@code ChartRegionHandler.getAxisDescriptor}); writing the
    * ref's own descriptor of a shared graph is invisible (bug #83836). Falls back to the ref's own
    * descriptor when the chart has no shared one.
    */
   private static AxisDescriptor rendererAxisDescriptor(VSChartInfo info, ChartRef ref) {
      if(ref == null) {
         return null;
      }

      AxisDescriptor axis = info == null ? null : GraphUtil.getAxisDescriptor(info, ref);
      return axis != null ? axis : ref.getAxisDescriptor();
   }

   /**
    * The distinct renderer-side descriptors of the chart's value (measure) axes. The value axis is
    * the Y shelf's measures, or the X shelf's when the Y shelf holds none (a horizontal bar). A
    * dimension ref never counts: its descriptor is a category axis with no scale, and counting it
    * would report an applied axis for a chart that did not change. Empty for a pie, donut, radar or
    * map, which have no measure on an axis shelf.
    */
   private static List<AxisDescriptor> scaleAxisDescriptors(VSChartInfo info) {
      List<AxisDescriptor> result = new ArrayList<>();

      if(info == null) {
         return result;
      }

      List<ChartRef> measures = measureRefs(info.getYFields());

      if(measures.isEmpty()) {
         measures = measureRefs(info.getXFields());
      }

      for(ChartRef ref : measures) {
         AxisDescriptor axis = rendererAxisDescriptor(info, ref);

         // A shared descriptor serves every measure of its side: write (and count) it once.
         if(axis != null && result.stream().noneMatch(a -> a == axis)) {
            result.add(axis);
         }
      }

      return result;
   }

   private static List<ChartRef> measureRefs(ChartRef[] refs) {
      List<ChartRef> measures = new ArrayList<>();

      if(refs != null) {
         for(ChartRef ref : refs) {
            if(ref instanceof ChartAggregateRef) {
               measures.add(ref);
            }
         }
      }

      return measures;
   }

   /**
    * Rejects an axis scale the renderer cannot draw, naming the request field. Mirrors the rules the
    * Composer's axis dialog enforces (and ChartRegionPropertyService.requireConsistentAxisScale):
    * the increment must be positive and the minimum below the maximum, where a lone minimum or
    * maximum is judged against the value already stored on the axis. Also refuses NaN / infinity.
    * Throws IllegalArgumentException (the controller maps it to 400 with the message). A log scale
    * has no extra rule here: the native path has none either.
    */
   static void requireValidAxisScale(ChartFormatRequest request, VSChartInfo info) {
      Double reqMin = request.getYAxisMin();
      Double reqMax = request.getYAxisMax();
      Double reqInc = request.getYAxisIncrement();

      for(Object[] field : new Object[][] { { "yAxisMin", reqMin }, { "yAxisMax", reqMax },
                                            { "yAxisIncrement", reqInc } })
      {
         Double value = (Double) field[1];

         if(value != null && (value.isNaN() || value.isInfinite())) {
            throw new IllegalArgumentException(
               field[0] + " must be a finite number; '" + value + "' is not. Nothing was changed.");
         }
      }

      if(reqInc != null && reqInc <= 0) {
         throw new IllegalArgumentException(
            "yAxisIncrement must be greater than 0; '" + reqInc + "' is not. Nothing was changed.");
      }

      if(reqMin == null && reqMax == null) {
         return;
      }

      // The side the caller did not send is judged against what the axis holds now.
      List<AxisDescriptor> current = scaleAxisDescriptors(info);
      Number storedMin = current.isEmpty() ? null : current.get(0).getMinimum();
      Number storedMax = current.isEmpty() ? null : current.get(0).getMaximum();
      Double min = reqMin != null ? reqMin : storedMin == null ? null : storedMin.doubleValue();
      Double max = reqMax != null ? reqMax : storedMax == null ? null : storedMax.doubleValue();

      if(min != null && max != null && min >= max) {
         throw new IllegalArgumentException(
            "yAxisMin must be less than yAxisMax (resulting range " + min + " to " + max +
            "; a value you did not send is the one already set on the axis). Nothing was changed.");
      }
   }

   /** Parses a #RRGGBB hex string into a Color; throws on a malformed value. */
   private static Color parseColor(String hex) {
      try {
         return Color.decode(hex.trim());
      }
      catch(NumberFormatException e) {
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
            "Invalid hex color '" + hex + "' (expected #RRGGBB)");
      }
   }

   /**
    * Calls updatePrimaryAssembly on {@code rvs} to mirror the full wizard setup path
    * (calc field registration, format, legend, temp assembly cleanup), then returns the
    * resulting temp assembly. The caller must have already set {@code selectedIndex} on
    * any {@link VSChartRecommendation} before calling this method.
    */
   private VSAssembly refreshVisualizationBinding(VSObjectRecommendation rec,
                                                   RuntimeViewsheet rvs,
                                                   Principal user) throws Exception
   {
      CommandDispatcher.withDummyDispatcher(user, dispatcher -> {
         bindingHandler.updatePrimaryAssembly(rec, rvs, false, "", dispatcher, false);
         return null;
      });

      return WizardRecommenderUtil.getTempAssembly(rvs.getViewsheet());
   }

   private static final Logger LOG = LoggerFactory.getLogger(WizAutoBindingService.class);

   private final ViewsheetService viewsheetService;
   private final AssetRepository engine;
   private final VSWizardTemporaryInfoService temporaryInfoService;
   private final VSWizardBindingHandler bindingHandler;
   private final VSDefaultRecommendationFactory defaultRecommendationFactory;
   private final WizVsService wizVsService;
   private final SecurityEngine securityEngine;
   private final SyncChartHandler syncChartHandler;
}
