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
import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.graph.aesthetic.LinearSizeFrame;
import inetsoft.graph.data.*;
import inetsoft.graph.internal.GTool;
import inetsoft.report.composition.graph.GraphTypeUtil;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.TableDataPath;
import inetsoft.report.TableLens;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.binding.Field;
import inetsoft.report.internal.table.TableHighlightAttr;
import inetsoft.report.internal.XNodeMetaTable;
import inetsoft.report.lens.AbstractTableLens;
import inetsoft.uql.XTable;
import inetsoft.report.composition.ExpiredSheetException;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.VSAQuery;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.composition.graph.VSDataSet;
import inetsoft.report.filter.Highlight;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.filter.TextHighlight;
import inetsoft.report.internal.graph.ChangeChartTypeProcessor;
import inetsoft.report.internal.graph.MapData;
import inetsoft.report.internal.graph.MapHelper;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.SecurityException;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameContext;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.DateCompareAbleAssemblyInfo;
import inetsoft.uql.viewsheet.internal.DateComparisonInfo;
import inetsoft.uql.viewsheet.internal.DateComparisonUtil;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TableDataVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.web.vswizard.handler.SyncInfoHandler;
import inetsoft.web.vswizard.model.recommender.VSTemporaryInfo;
import inetsoft.web.vswizard.recommender.WizardRecommenderUtil;
import inetsoft.web.vswizard.service.VSWizardTemporaryInfoService;
import inetsoft.web.wiz.binding.ChartBindingService;
import inetsoft.web.wiz.BindingFieldSettings;
import inetsoft.web.wiz.WizUtil;
import inetsoft.web.wiz.model.*;
import inetsoft.web.wiz.pairing.SheetAgentBroadcastService;
import inetsoft.web.wiz.script.ScriptImageService;
import inetsoft.web.wiz.viewsheet.AssemblyConditionService;
import inetsoft.web.wiz.viewsheet.ConditionVocabulary;
import inetsoft.web.wiz.viewsheet.DateComparisonService;
import inetsoft.web.wiz.worksheet.DateInConditionResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Point;
import java.awt.Rectangle;
import java.security.Principal;
import java.util.*;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

@Service
public class WizVsService {
   public WizVsService(ViewsheetService viewsheetService, AssetRepository engine,
                       SecurityEngine securityEngine, SyncInfoHandler syncInfoHandler,
                       VSWizardTemporaryInfoService temporaryInfoService,
                       ScriptImageService scriptImageService)
   {
      this.viewsheetService = viewsheetService;
      this.engine = engine;
      this.securityEngine = securityEngine;
      this.syncInfoHandler = syncInfoHandler;
      this.temporaryInfoService = temporaryInfoService;
      this.scriptImageService = scriptImageService;
   }

   /**
    * The date-comparison reader for {@link #fillAssemblyState}. Setter-injected and optional, so the
    * constructor (used directly by many tests) is unchanged; without it the comparison is omitted.
    */
   @Autowired(required = false)
   public void setDateComparisonService(DateComparisonService dateComparisonService) {
      this.dateComparisonService = dateComparisonService;
   }

   /**
    * Records the request's binding-field settings on the autoBinding RVS's temp chart, so they outlive
    * the rendered assembly — the temp chart being the only binding state a later
    * rebuild-from-recommendation inherits (see {@link BindingFieldSettings}).
    *
    * <p>Uses the RECORD direction: {@code fieldSettings} comes from the chart the user is looking at, so
    * it is authoritative about what is no longer set as well as what is. A merge would leave a removed
    * ranking on the temp chart, and the next rebuild would push it back onto the chart.
    *
    * <p>Only when the temp chart still binds the SAME columns as {@code fieldSettings}. Recording
    * settings across two different bindings is what made the temp chart lie: a conversation reuses one
    * recommendation runtime, so a call that edits an earlier history card would otherwise write that
    * card's ranking onto a temp chart describing the latest chart — and, RECORD being authoritative,
    * clear whatever the latest chart had. The next chart-type change then pushes the wrong settings
    * back. When the columns differ the temp chart is stale for this assembly, so the marker is CLEARED
    * instead, which makes {@code changeType} rebuild it from the target rather than trust it.
    *
    * <p>On a match the marker moves to {@code assemblyName}: the temp chart now describes this
    * assembly. That is the ordinary case even for an in-place edit, because an explicit re-bind
    * ({@code /viewsheet/create} with a config) lands in a NEWLY named assembly.
    *
    * <p>Best-effort: no autoBindingRuntimeId (every caller that predates it, and the MCP path), an
    * expired runtime, or an RVS that never went through autoBinding all mean there is no temp chart to
    * record on — the assembly itself already has the settings either way, so this must never fail the
    * request that triggered it.
    */
   void recordFieldSettingsOnTempChart(String autoBindingRuntimeId, DataRef[] fieldSettings,
                                       String assemblyName, Principal user)
   {
      if(Tool.isEmptyString(autoBindingRuntimeId) || fieldSettings == null || fieldSettings.length == 0) {
         return;
      }

      try {
         RuntimeViewsheet autoBindingRvs = viewsheetService.getViewsheet(autoBindingRuntimeId, user);
         // Through the service, not rvs.getVSTemporaryInfo() directly: it takes the init read-lock for
         // the window where the field is still null, and it is how the sibling call sites in
         // WizAutoBindingService reach the same state.
         VSTemporaryInfo tempInfo = autoBindingRvs == null
            ? null : temporaryInfoService.getVSTemporaryInfo(autoBindingRvs);
         ChartVSAssembly tempChart = tempInfo == null ? null : tempInfo.getTempChart();

         if(tempChart == null || tempChart.getVSChartInfo() == null) {
            return;
         }

         // Keys off the SNAPSHOT, not the live assembly: the pre-aggregation push rewrites the
         // assembly's refs to the pushed columns, which would compare unequal against the temp chart
         // for reasons that have nothing to do with which chart this is.
         if(!BindingFieldSettings.columnKeys(fieldSettings).equals(
               BindingFieldSettings.columnKeys(tempChart)))
         {
            tempInfo.setWizSourceAssemblyName(null);
            return;
         }

         BindingFieldSettings.record(fieldSettings, BindingFieldSettings.refsOf(tempChart));
         tempInfo.setWizSourceAssemblyName(assemblyName);
      }
      catch(Exception e) {
         LOG.warn("Could not record field settings on the temp chart of {}: {}",
                  autoBindingRuntimeId, e.getMessage());
         LOG.debug("temp chart field-settings record stack trace", e);
      }
   }

   /**
    * The assembly a wiz call is about, in the output viewsheet named by {@code runtimeId}: the one
    * {@code assemblyName} names, else whichever is currently primary (= the session's latest chart,
    * which is what a caller carrying no name targets).
    *
    * <p>Deliberately best-effort — null on an expired runtime, a name that no longer resolves, or no
    * primary at all. The caller ({@code changeType}) uses this only to decide whether the wizard temp
    * chart is stale, and "cannot tell" must degrade to the pre-existing behavior rather than fail a
    * type change.
    *
    * <p>Not {@link #resolveTargetAssembly}, which throws on ambiguity: a wiz session viewsheet
    * legitimately holds many charts (every history card), so "multiple charts" is the normal state
    * here, not an error.
    */
   VSAssembly findWizTargetAssembly(String runtimeId, String viewsheetIdentifier, String assemblyName,
                                    Principal user)
   {
      if(Tool.isEmptyString(runtimeId)) {
         return null;
      }

      try {
         RuntimeViewsheet rvs = WizUtil.getViewsheetOrRestore(
            viewsheetService, runtimeId, viewsheetIdentifier, user);
         Viewsheet vs = rvs == null ? null : rvs.getViewsheet();

         if(vs == null) {
            return null;
         }

         if(!Tool.isEmptyString(assemblyName)) {
            return vs.getAssembly(assemblyName) instanceof VSAssembly found ? found : null;
         }

         return findPrimaryAssembly(vs);
      }
      catch(Exception e) {
         LOG.debug("Could not resolve wiz target assembly '{}' in {}: {}",
                   assemblyName, runtimeId, e.getMessage());
         return null;
      }
   }

   /**
    * The assembly to sync configs FROM on a rebuild. In sync mode the AI layer names the chart being
    * refined via model.getAssemblyName() (resolved here as existingTarget); otherwise fall back to the
    * displaced assembly (replaced, or the demoted previous primary — same precedence as
    * displacedForCondition). Null when not in sync mode.
    */
   static VSAssembly resolveSyncSource(boolean syncMode, VSAssembly existingTarget,
                                       VSAssembly replacedAssembly, VSAssembly previousPrimaryAssembly)
   {
      if(!syncMode) {
         return null;
      }

      if(existingTarget != null) {
         return existingTarget;
      }

      return replacedAssembly != null ? replacedAssembly : previousPrimaryAssembly;
   }

   /**
    * Whether the named assembly is REPLACED, or only named as the chart to build from.
    *
    * <p>{@code copy} decides, which is what lets one field name the target for both intents: a click on
    * a card's own chart-type menu replaces that card ({@code copy} false), while a chat turn about it
    * keeps it as history and adds a new card ({@code copy} true) — and either way the call needs to know
    * WHICH chart it is about, so the binding it rebuilds from is that card's and not whichever chart
    * happens to be primary.
    *
    * <p>Every pre-existing caller already maintained this as a caller-side invariant (a name is only
    * ever sent with {@code copy} false — see validateBinding's mutually-exclusive assemblyName / copy),
    * so honoring {@code copy} here changes no existing path; it only stops the {@code copy} true case
    * from being silently reinterpreted as a replace.
    *
    * <p>Never in sync mode: there the named chart is the config SOURCE and the result is by definition a
    * new assembly.
    */
   static boolean replaceInPlace(VSAssembly existingTarget, boolean syncMode, boolean copy) {
      return existingTarget != null && !syncMode && !copy;
   }

   /**
    * The assembly whose pre-condition a type change carries onto the new one (see
    * {@code CreateVisualizationModel.isKeepCondition()}).
    *
    * <p>The NAMED chart wins when there is one: on a copy it is not the displaced assembly (the
    * displaced one is whichever was primary, i.e. the latest chart), and carrying the latest chart's
    * filter onto a type change made about an earlier card would apply a filter the user never asked for
    * there. Identical to the displaced assembly whenever the two coincide — a replace.
    *
    * <p>Falls through in sync mode, where {@code syncConfigs} carries the condition instead.
    */
   static VSAssembly resolveConditionSource(boolean syncMode, VSAssembly existingTarget,
                                            VSAssembly replacedAssembly,
                                            VSAssembly previousPrimaryAssembly)
   {
      if(!syncMode && existingTarget != null) {
         return existingTarget;
      }

      return replacedAssembly != null ? replacedAssembly : previousPrimaryAssembly;
   }

   /**
    * Should the condition source's pre-condition be carried onto the freshly-bound assembly?
    *
    * <p>{@code keepConditionRequested} is the explicit server-side ask — {@code changeType}'s rebuild
    * branch, replacing a chart the user already filtered. It stays {@code @JsonIgnore} on
    * {@link inetsoft.web.wiz.model.AutoBindingRequest} so a raw request body can never force a filter
    * onto a rebind that asked for none.
    *
    * <p>{@code replaceInPlace} is the second, implicit case, and the one this method exists for: a
    * re-bind that REPLACES the named chart produces the SAME chart — same assembly name, same saved
    * identifier — just bound differently. A filter is a property of that chart, so dropping it silently
    * widens the data (observed: a chart filtered to one project came back with the whole portfolio, ~100x
    * the rows, with no error and no note, and the widening was then persisted to the saved viewsheet).
    * Note {@code replaceInPlace} already implies {@code !syncMode && existingTarget != null}, so
    * {@link #resolveConditionSource} returns exactly the chart being replaced — never an unrelated
    * assembly whose filter the caller never asked for.
    *
    * <p>A COPY is deliberately excluded (it is not the same chart — it keeps the original as history), as
    * is sync mode, where {@code syncConfigs} carries the condition instead.
    */
   static boolean carryCondition(boolean keepConditionRequested, boolean replaceInPlace) {
      return keepConditionRequested || replaceInPlace;
   }

   @FunctionalInterface
   public interface PostAssemblyHook {
      void apply(RuntimeViewsheet rvs, VSAssembly assembly) throws Exception;
   }

   public CreateViewsheetResult createViewsheet(CreateVisualizationModel model, Principal user) throws Exception {
      return createViewsheetInternal(model, user, false, null);
   }

   public CreateViewsheetResult createViewsheet(CreateVisualizationModel model, Principal user,
                                                PostAssemblyHook hook) throws Exception
   {
      return createViewsheetInternal(model, user, false, hook);
   }

   /**
    * Applies a date comparison (period-over-period) to an existing runtime chart and returns the
    * recomputed result in the same shape as {@code /viewsheet/create}.
    *
    * <p>Mirrors {@code DateComparisonDialogService.setDateComparison} for the mutate step:
    * it casts the assembly info to {@link DateCompareAbleAssemblyInfo} and calls
    * {@code setDateComparisonInfo(info)}, where {@code info} is produced by StyleBI's own
    * {@code DateComparisonPaneModel.toDateComparisonInfo()} (no re-derivation here). The comparison
    * series (prior-period + change columns) are expanded by {@code DateComparisonUtil} during query
    * building, so reusing the wiz {@code executeAndExtract} -> {@code box.executeView} path picks
    * them up without a STOMP {@code CommandDispatcher}.
    *
    * <p><b>Re-execution path (Step-4 sub-spike):</b> PRIMARY path used here is plain
    * {@code executeAndExtract} (-> {@code box.executeView(name, true)}); this resets the data map and
    * graph for the assembly first, so the next view build runs the date-comparison query expansion.
    * FALLBACK (if the smoke test shows only the base columns and no comparison series): the native
    * service expands inside {@code vsAssemblyInfoHandler.apply(rvs, assemblyInfo, viewsheetService,
    * false, false, true, false, dispatcher, null, null, linkUri, null)}; that path requires a
    * (possibly headless / no-op) {@code CommandDispatcher}. Switch to it only if {@code executeView}
    * does not surface the comparison columns.
    */
   public CreateViewsheetResult applyDateComparison(ApplyDateComparisonModel model, Principal user)
      throws Exception
   {
      if(model.getDateComparisonModel() == null ||
         model.getDateComparisonModel().getDateComparisonPaneModel() == null)
      {
         throw new IllegalArgumentException("dateComparisonModel.dateComparisonPaneModel is required");
      }

      // Prefer the restore-aware resolver so a reaped runtime is transparently reopened, and echo the
      // (possibly new) runtimeId back so the caller's next edit targets the live runtime. Without this a
      // comparison requested in a REOPENED conversation threw instead of applying: reopening starts a new
      // runtime for the same viewsheet, so the id the client still carries names a dead instance. Same
      // treatment applyHighlight already has, and the caller already adopts an echoed runtimeId.
      String requestedRuntimeId = model.getRuntimeId();
      RuntimeViewsheet rvs = WizUtil.getViewsheetOrRestore(
         viewsheetService, requestedRuntimeId, model.getViewsheetIdentifier(), user);
      boolean restored = !Objects.equals(requestedRuntimeId, rvs.getID());
      Viewsheet vs = getValidatedViewsheet(rvs);
      VSAssembly assembly = resolveChartAssembly(vs, model.getAssemblyName());
      // The name the CALLER knows. `assembly` is REASSIGNED to the duplicate by the copy step below, so a
      // failure message built from it afterwards would name a generated copy (e.g. "chart1_copy1") that the
      // caller never saw and that the rollback has already removed by the time the message propagates.
      // Failure messages reach the caller's error classifier and its retry feedback, so a name that refers
      // to nothing is worse than merely untidy.
      final String requestedAssemblyName = assembly.getName();

      String copyNote = null;
      VSAssembly demotedOriginal = null;
      VSAssembly rollbackCopy = null;

      // Copy-then-apply: mirrors applyHighlight / setChartFormat / setChartColors — duplicate the target
      // BEFORE applying the comparison, so the original is left untouched and the comparison lands on a
      // new, parallel copy instead. Requested by the caller exactly when its turn has not yet established
      // a chart of its own (see ApplyDateComparisonModel.copy); after a create or a binding rebind the
      // caller sends false and this is skipped, so no intermediate copy is orphaned.
      if(model.isCopy()) {
         VSAssembly duplicated = duplicatePrimaryAssembly(rvs, assembly);

         if(duplicated != null) {
            demotedOriginal = assembly;
            rollbackCopy = duplicated;
            assembly = duplicated;
         }
         else {
            copyNote = "Copy requested but could not be created; date comparison applied in place.";
            LOG.warn("applyDateComparison: duplicatePrimaryAssembly failed for {}; " +
               "falling back to in-place apply.", requestedAssemblyName);
         }
      }

      VSAssemblyInfo assemblyInfo = assembly.getVSAssemblyInfo();

      if(!(assemblyInfo instanceof DateCompareAbleAssemblyInfo)) {
         // Thrown BEFORE the try below, so undo the duplication here: nothing else will.
         if(rollbackCopy != null) {
            rvs.getViewsheet().removeAssembly(rollbackCopy.getName());
            demotedOriginal.setPrimary(true);
         }

         throw new IllegalArgumentException(
            "Assembly '" + requestedAssemblyName + "' does not support date comparison");
      }

      CreateViewsheetResult result;
      DateComparisonInfo previousInfo = ((DateCompareAbleAssemblyInfo) assemblyInfo).getDateComparisonInfo();

      // The copy (when one was made) has already been added to rvs.getViewsheet() and marked primary.
      // Nothing below is durably committed until persistViewsheet returns, so a throw anywhere in this
      // block must undo that live-runtime mutation (remove the copy, restore the original's primary flag;
      // for an in-place apply, restore the previous comparison) rather than leave the runtime holding an
      // added/promoted copy or an inert comparison the caller never learns about.
      // Mirrors applyHighlight's identical rollback.
      try {
         // REUSE StyleBI's own JSON->DateComparisonInfo conversion (do not re-derive).
         DateComparisonInfo info = model.getDateComparisonModel().getDateComparisonPaneModel()
            .toDateComparisonInfo();

         // color aesthetic may change (mirrors DateComparisonDialogService.setDateComparison). This is a
         // viewsheet-level CACHE invalidation, not state to restore: clearing it only forces the shared
         // frames to be recomputed, so the rollback above deliberately does not undo it.
         vs.clearSharedFrames();
         ((DateCompareAbleAssemblyInfo) assemblyInfo).setDateComparisonInfo(info);

         int sampleMaxRows = model.getSampleMaxRows() != null ? model.getSampleMaxRows() : 0;
         result = executeAndExtract(rvs, assembly, sampleMaxRows);

         // StyleBI leaves a comparison inert when the chart has no date field on a time axis (none at
         // all, or only on color/group), and the execution above still succeeds with the unchanged data.
         // Report that as a rejection instead of a success; the catch below undoes the mutation.
         if(!DateComparisonUtil.appliedDateComparison(assemblyInfo)) {
            throw new IllegalArgumentException("Date comparison was not applied to assembly '" +
               requestedAssemblyName + "': the chart has no date field to compare over");
         }

         // Order matters: executeAndExtract runs executeView, which populates the chart's RT refs;
         // collectFlatBinding prefers RT refs, so it must come after. The binding itself is unchanged
         // by the comparison, but recomputing it keeps the response shape identical to /viewsheet/create.
         result.setBinding(collectFlatBinding(assembly));
         // After the last change to the assembly; best-effort, it never throws, so it cannot trigger
         // the rollback below.
         fillAssemblyState(rvs, assembly, user, result);
         result.setAssemblyName(assembly.getName());
         result.setHasData(computeHasData(rvs.getViewsheet().getViewsheetInfo().isMetadata(), result));

         // Persist the mutated DateComparisonInfo to the DURABLE viewsheet asset named by the request
         // identifier (the asset the viewer reopens), NOT the live runtime's own entry. A wiz chart runs on
         // a TEMPORARY runtime whose entry is outside the managed folders, so the previous rvs.getEntry()
         // guard skipped the write-back whenever the create-time runtime was still alive — leaving the
         // change only on the ephemeral runtime and absent on reopen. persistViewsheet is the shared save
         // choke point (managed-folder + ACL checks) and writes to the same asset save_viewsheet rebuilds from.
         if(restored) {
            result.setRuntimeId(rvs.getID());
         }

         if(!Tool.isEmptyString(model.getViewsheetIdentifier())) {
            result.setViewsheetIdentifier(persistViewsheet(vs, model.getViewsheetIdentifier(), user));
         }
      }
      catch(Exception e) {
         if(rollbackCopy != null) {
            rvs.getViewsheet().removeAssembly(rollbackCopy.getName());
            demotedOriginal.setPrimary(true);
         }
         else {
            ((DateCompareAbleAssemblyInfo) assemblyInfo).setDateComparisonInfo(previousInfo);
         }

         throw e;
      }

      if(copyNote != null) {
         result.setNote(copyNote);
      }

      return result;
   }

   /**
    * Removes the date comparison from an existing runtime chart, in place, and returns the
    * recomputed result in the same shape as {@code /viewsheet/create}.
    *
    * <p>Mirrors {@code DateComparisonDialogService.clearDateComparison} /
    * {@code setDateComparison(..., null, null, ...)}: drop the comparison info and any share-from,
    * re-resolve the auto chart type and its shape field, re-run, clean the share dependencies of
    * other assemblies, then fix the visual frames. An assembly with no comparison is not an error:
    * the current result is returned with a note.
    */
   public CreateViewsheetResult clearDateComparison(ClearDateComparisonModel model, Principal user)
      throws Exception
   {
      String requestedRuntimeId = model.getRuntimeId();
      RuntimeViewsheet rvs = WizUtil.getViewsheetOrRestore(
         viewsheetService, requestedRuntimeId, model.getViewsheetIdentifier(), user);
      boolean restored = !Objects.equals(requestedRuntimeId, rvs.getID());
      Viewsheet vs = getValidatedViewsheet(rvs);
      VSAssembly assembly = resolveChartAssembly(vs, model.getAssemblyName());
      final String assemblyName = assembly.getName();
      VSAssemblyInfo assemblyInfo = assembly.getVSAssemblyInfo();

      if(!(assemblyInfo instanceof DateCompareAbleAssemblyInfo)) {
         throw new IllegalArgumentException(
            "Assembly '" + assemblyName + "' does not support date comparison");
      }

      DateCompareAbleAssemblyInfo dinfo = (DateCompareAbleAssemblyInfo) assemblyInfo;
      int sampleMaxRows = model.getSampleMaxRows() != null ? model.getSampleMaxRows() : 0;
      boolean hadComparison = dinfo.getDateComparisonInfo() != null ||
         !Tool.isEmptyString(dinfo.getComparisonShareFrom());
      CreateViewsheetResult result;

      if(!hadComparison) {
         result = executeAndExtract(rvs, assembly, sampleMaxRows);
         result.setBinding(collectFlatBinding(assembly));
         fillAssemblyState(rvs, assembly, user, result);
         result.setAssemblyName(assembly.getName());
         result.setHasData(computeHasData(vs.getViewsheetInfo().isMetadata(), result));

         if(restored) {
            result.setRuntimeId(rvs.getID());
         }

         result.setNote("Assembly '" + assemblyName + "' has no date comparison; nothing was cleared.");
         return result;
      }

      // Everything below mutates the live runtime, and nothing is durable until persistViewsheet
      // returns. Snapshot what the clear can touch: this assembly's whole info (comparison, share-from,
      // chart type, shape/color frames - the native service works on a clone for the same reason) and
      // the share-from of every other assembly (cleanShareDependencies / updateNestedShareFrom).
      VSAssemblyInfo infoSnapshot = assemblyInfo.clone();
      Map<String, String> shareFromSnapshot = new HashMap<>();

      for(Assembly other : vs.getAssemblies()) {
         if(other instanceof VSAssembly &&
            ((VSAssembly) other).getVSAssemblyInfo() instanceof DateCompareAbleAssemblyInfo)
         {
            shareFromSnapshot.put(
               other.getName(),
               ((DateCompareAbleAssemblyInfo) ((VSAssembly) other).getVSAssemblyInfo())
                  .getComparisonShareFrom());
         }
      }

      VSChartInfo chartInfo = assemblyInfo instanceof ChartVSAssemblyInfo ?
         ((ChartVSAssemblyInfo) assemblyInfo).getVSChartInfo() : null;

      try {
         // color aesthetic may change (viewsheet-level cache invalidation, not restored on rollback)
         vs.clearSharedFrames();
         dinfo.setDateComparisonInfo(null);
         dinfo.setComparisonShareFrom(null);

         if(chartInfo != null && GraphTypes.CHART_AUTO == chartInfo.getChartType() &&
            !chartInfo.isMultiStyles())
         {
            chartInfo.updateChartType(!chartInfo.isMultiStyles(), chartInfo.getXFields(),
                                      chartInfo.getYFields());
            new ChangeChartTypeProcessor(chartInfo.getRTChartType(), chartInfo.getRTChartType(),
                                         null, chartInfo)
               .fixShapeField(chartInfo, chartInfo, chartInfo.getRTChartType());
         }

         result = executeAndExtract(rvs, assembly, sampleMaxRows);
         DateComparisonUtil.updateNestedShareFrom(vs, assemblyInfo);
         DateCompareAbleAssemblyInfo.cleanShareDependencies(assemblyName, vs);

         if(assembly instanceof ChartVSAssembly) {
            try(CategoricalColorFrameContext.Scope scope = CategoricalColorFrameContext.bind(vs)) {
               GraphUtil.fixVisualFrames(((ChartVSAssembly) assembly).getVSChartInfo());
            }
         }

         result.setBinding(collectFlatBinding(assembly));
         fillAssemblyState(rvs, assembly, user, result);
         result.setAssemblyName(assembly.getName());
         result.setHasData(computeHasData(vs.getViewsheetInfo().isMetadata(), result));

         if(restored) {
            result.setRuntimeId(rvs.getID());
         }

         if(!Tool.isEmptyString(model.getViewsheetIdentifier())) {
            result.setViewsheetIdentifier(persistViewsheet(vs, model.getViewsheetIdentifier(), user));
         }
      }
      catch(Exception e) {
         assembly.setVSAssemblyInfo(infoSnapshot);

         // copyInfo keeps the live chart info when it only differs in runtime state (runtime chart
         // type, shape field), so put the snapshot's chart info back explicitly.
         if(infoSnapshot instanceof ChartVSAssemblyInfo) {
            ((ChartVSAssemblyInfo) assembly.getVSAssemblyInfo())
               .setVSChartInfo(((ChartVSAssemblyInfo) infoSnapshot).getVSChartInfo());
         }

         for(Assembly other : vs.getAssemblies()) {
            if(other instanceof VSAssembly && shareFromSnapshot.containsKey(other.getName())) {
               ((DateCompareAbleAssemblyInfo) ((VSAssembly) other).getVSAssemblyInfo())
                  .setComparisonShareFrom(shareFromSnapshot.get(other.getName()));
            }
         }

         // executeAndExtract may already have cached the cleared data/graph; drop it so the runtime
         // does not serve a result that no longer matches the restored comparison.
         rvs.getViewsheetSandbox().ifPresent(box -> {
            try {
               box.resetDataMap(assemblyName);
               box.clearGraph(assemblyName);
            }
            catch(Exception ignore) {
            }
         });

         throw e;
      }

      return result;
   }

   /**
    * Attaches 1-3 interactive filter controls (SelectionList/TimeSlider/Calendar) to the chart
    * identified by {@code (runtimeId, assemblyName)}, packed into a grid below it on the same
    * viewsheet ({@link WizFilterLayout}). Every control binds {@code setTableNames} to exactly the
    * chart's own bound table (never a multi-table search — see the design doc section 2.5) AND
    * the resolved column itself ({@link #bindColumn}) — a requested field not found on that table
    * is reported in the response's {@code skipped} list rather than failing the whole call.
    *
    * <p>Never touches {@code conditionModel}/{@code highlightModel} — this only adds sibling
    * assemblies to the viewsheet, independent of both.
    *
    * <p>Upsert-by-field (assertion A3/C2) does NOT depend on the caller's (wiz-services') own
    * tracked field-&gt;assemblyName state being accurate — that state is only ever a mirror, and
    * 06-review-r1.md's CRITICAL finding showed it can silently go stale (a sibling tool call, or a
    * reopened saved visualization whose response shape carries no filter information at all). So:
    * when {@code existingAssemblyName} IS supplied, it's used as a hint (fast path, and honors
    * relabeling the exact control the caller means even before a repositioning pass); when it is
    * ABSENT, this method searches the LIVE viewsheet itself for a filter-control assembly already
    * bound to the same (table, field) and reuses that one instead of creating a duplicate. Session
    * state is an optimization, never the correctness mechanism.
    */
   public AddFiltersResponse addFilters(AddFiltersRequest request, Principal user) throws Exception {
      if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(Catalog.getCatalog().getString(
            "composer.authorization.permissionDenied"));
      }

      RuntimeViewsheet rvs = WizUtil.getViewsheetOrRestore(
         viewsheetService, request.getRuntimeId(), request.getViewsheetIdentifier(), user);
      Viewsheet vs = getValidatedViewsheet(rvs);

      VSAssembly chartAssembly = vs.getAssembly(request.getAssemblyName());

      if(!(chartAssembly instanceof ChartVSAssembly chart)) {
         throw new IllegalArgumentException("No chart assembly named '" + request.getAssemblyName() + "'");
      }

      String tableName = chart.getTableName();
      AbstractTableAssembly table = resolveBoundTable(vs, tableName, user);
      ColumnSelection cols = table.getColumnSelection(false);

      List<FilterFieldSpec> resolvable = new ArrayList<>();
      List<DataRef> resolvedColumns = new ArrayList<>();
      List<Integer> resolvedTypes = new ArrayList<>();
      List<SkippedFilter> skipped = new ArrayList<>();

      for(FilterFieldSpec spec : request.getFields()) {
         DataRef col = cols.getAttribute(spec.getField());

         if(col == null) {
            skipped.add(new SkippedFilter(spec.getField(), "not found on bound table"));
            continue;
         }

         int type = resolveAddType(spec.getControlType());
         String dtype = col.getDataType();

         // TimeSlider's range type (bindColumn) only has a sensible value for numeric/date
         // columns (mirrors AddFilterService.createFilterAssembly's own gate) -- an explicit
         // time_slider override (assertion A2) on e.g. a boolean/string column has no sensible
         // range and must be reported, not silently bound with a MONTH range (07-fix-r5.md).
         if(type == AbstractSheet.TIME_SLIDER_ASSET &&
            !(XSchema.isNumericType(dtype) || XSchema.isDateType(dtype)))
         {
            skipped.add(new SkippedFilter(spec.getField(),
               "time_slider is not supported for " + dtype + " columns"));
            continue;
         }

         // Calendar has no numeric-range use case the way TimeSlider does (VZF-017) -- a
         // "calendar" widget only makes sense over a date/time/timeInstant column, so an explicit
         // calendar override on a string/numeric column has no sensible date to display and must
         // be reported, not silently bound (case-vzf-017-calendar-gate/01-diagnosis.md).
         if(type == AbstractSheet.CALENDAR_ASSET && !XSchema.isDateType(dtype)) {
            skipped.add(new SkippedFilter(spec.getField(),
               "calendar is not supported for " + dtype + " columns"));
            continue;
         }

         resolvable.add(spec);
         resolvedColumns.add(col);
         resolvedTypes.add(type);
      }

      // Every live filter-control assembly already sitting below the chart (06-review-r1.md
      // Important finding's chosen fix shape: derive occupancy from the viewsheet itself, not from
      // a second session-tracked list). Used both to resolve a same-field reuse below (when the
      // caller gave no existingAssemblyName hint) and to pack new controls around whatever isn't
      // being reused/replaced this call.
      List<VSAssembly> existingControls = findExistingFilterControls(vs, chart);

      // Upsert-by-field resolution happens BEFORE packing, since packing needs to know which
      // already-placed controls are staying put (and therefore must be packed around) versus being
      // reused/replaced by THIS call (and therefore get a fresh position from pack() itself, same as
      // a newly-created control would).
      AbstractSelectionVSAssembly[] resolvedControls = new AbstractSelectionVSAssembly[resolvable.size()];
      Set<String> claimed = new HashSet<>();

      for(int i = 0; i < resolvable.size(); i++) {
         FilterFieldSpec spec = resolvable.get(i);
         DataRef col = resolvedColumns.get(i);
         int type = resolvedTypes.get(i);
         String existingName = spec.getExistingAssemblyName();
         VSAssembly existing = null;

         // Upsert-by-field (decision 1 / assertion A3/C2): reuse an existing control in place
         // (same assemblyName) instead of creating a duplicate. A stale name (no longer on the
         // viewsheet) or a type change (e.g. a repeat call with a different explicit controlType
         // override) falls back to removing the old one and creating fresh.
         if(!Tool.isEmptyString(existingName)) {
            existing = vs.getAssembly(existingName);
         }
         else {
            // No session hint -- fall back to the live viewsheet itself as the source of truth
            // (see the method doc comment above). Only ever matches a control not already claimed
            // by an earlier field in THIS SAME call, so two requested fields can never both resolve
            // to the same pre-existing control.
            existing = findControlForField(existingControls, tableName, col, claimed);
         }

         if(existing != null && matchesControlType(existing, type)) {
            resolvedControls[i] = (AbstractSelectionVSAssembly) existing;
            claimed.add(existing.getName());
         }
         else if(existing != null) {
            vs.removeAssembly(existing.getName());
            claimed.add(existing.getName());
         }
      }

      // Packed grid (design doc section 2.4), computed from the chart's own LIVE geometry -- free
      // here, since `chart` is already in hand. Skipped fields do not consume a shelf slot. Pack
      // AROUND already-placed controls that are staying where they are (not claimed above, not
      // this call's own chart) -- never repositions them (06-review-r1.md Important finding).
      List<Rectangle> occupied = existingControls.stream()
         .filter(a -> !claimed.contains(a.getName()))
         .map(a -> new Rectangle(a.getPixelOffset(), a.getPixelSize()))
         .collect(Collectors.toList());
      List<Rectangle> rects = WizFilterLayout.pack(
         chart.getPixelOffset(), chart.getPixelSize(), resolvedTypes, occupied);

      List<AppliedFilter> applied = new ArrayList<>();

      for(int i = 0; i < resolvable.size(); i++) {
         FilterFieldSpec spec = resolvable.get(i);
         DataRef col = resolvedColumns.get(i);
         int type = resolvedTypes.get(i);
         AbstractSelectionVSAssembly control = resolvedControls[i];

         if(control == null) {
            VSAssembly created = VSEventUtil.createVSAssembly(rvs, type);

            if(!(created instanceof AbstractSelectionVSAssembly newControl)) {
               // Cannot happen: resolveAddType only returns the three SELECTION_LIST/TIME_SLIDER/
               // CALENDAR codes, and createVSAssembly's switch creates an AbstractSelectionVSAssembly
               // subclass for every one of them.
               throw new IllegalStateException(
                  "Failed to create filter control for field '" + spec.getField() + "'");
            }

            control = newControl;
         }

         control.setTableNames(List.of(tableName));

         // The actual filter binding -- without this the control has a table but no column, so it
         // renders as an unbound widget with nothing to select (07-fix-r2.md; the design sketch,
         // spec section 5, only carried `col` through to the title below, never to the binding
         // itself). Always rebinds, even when `control` is a reused/existing assembly, since a
         // reused-via-existingAssemblyName control can legitimately be repointed at a different
         // field than it currently holds.
         bindColumn(control, col);

         String title = !Tool.isEmptyString(spec.getLabel()) ? spec.getLabel() : col.getAttribute();

         // SelectionListVSAssembly has its own setTitleValue but does not implement the
         // TitledVSAssembly interface (unlike Calendar/TimeSlider) -- both branches are needed to
         // cover all three control types.
         if(control instanceof TitledVSAssembly titled) {
            titled.setTitleValue(title);
         }
         else if(control instanceof SelectionListVSAssembly selectionList) {
            selectionList.setTitleValue(title);
         }

         Rectangle r = rects.get(i);
         control.setPixelOffset(new Point(r.x, r.y));
         control.setPixelSize(new Dimension(r.width, r.height));
         // Re-add for correct z-index AT THE FINAL, PACKED POSITION -- createVSAssembly already
         // added the control once at its default (0,0) position; Viewsheet.addAssembly is
         // idempotent (matches by name, replaces in place) but re-runs the z-index adjustment
         // against whatever geometry the assembly holds at the moment of the call.
         vs.addAssembly(control);

         // Populates the control's own selectable values/range (box.executeView) -- never on the
         // chart itself, since the chart's own binding/data is unchanged by adding a sibling filter.
         executeAndExtract(rvs, control, 0);

         applied.add(new AppliedFilter(spec.getField(), control.getName(), spec.getControlType(), title));
      }

      String viewsheetIdentifier = request.getViewsheetIdentifier();

      if(!Tool.isEmptyString(viewsheetIdentifier)) {
         persistViewsheet(vs, viewsheetIdentifier, user);
      }

      return new AddFiltersResponse(rvs.getID(), applied, skipped);
   }

   /**
    * Every live selection/slider/calendar-type assembly positioned below the chart's bottom edge
    * (06-review-r1.md Important finding's occupancy rule) -- this feature's own previously-placed
    * controls AND any selection assembly a human placed in Composer alike, since there is no tag
    * distinguishing the two (see the P6 fix-round builder log for why that's the deliberately
    * conservative choice: pack around and refuse to blindly reuse anything not positively known to
    * be this feature's own would need a tagging convention nothing here invents unilaterally).
    *
    * <p>Package-private (not private) so {@link WizVisualizationService#saveVisualization} can
    * reuse this same occupancy detection to carry a chart's filter controls into a saved
    * visualization (07-fix-r3.md), instead of a second, independently-maintained heuristic.
    */
   static List<VSAssembly> findExistingFilterControls(Viewsheet vs, ChartVSAssembly chart) {
      Assembly[] all = vs.getAssemblies();

      if(all == null) {
         return List.of();
      }

      Point chartOffset = chart.getPixelOffset();
      Dimension chartSize = chart.getPixelSize();
      int chartBottom = chartOffset.y + chartSize.height;
      List<VSAssembly> result = new ArrayList<>();

      for(Assembly a : all) {
         if(a instanceof AbstractSelectionVSAssembly sel) {
            Point offset = sel.getPixelOffset();

            if(offset != null && offset.y >= chartBottom) {
               result.add(sel);
            }
         }
      }

      return result;
   }

   /**
    * The first not-yet-{@code claimed} control among {@code candidates} already bound to
    * {@code tableName} and {@code col} -- the live-viewsheet fallback for upsert-by-field when the
    * caller supplied no {@code existingAssemblyName} hint (06-review-r1.md CRITICAL finding).
    */
   private static VSAssembly findControlForField(
      List<VSAssembly> candidates, String tableName, DataRef col, Set<String> claimed)
   {
      for(VSAssembly a : candidates) {
         if(claimed.contains(a.getName()) || !(a instanceof AbstractSelectionVSAssembly sel)) {
            continue;
         }

         if(!sel.getTableNames().contains(tableName)) {
            continue;
         }

         for(DataRef ref : sel.getDataRefs()) {
            if(ref != null && Tool.equals(ref.getAttribute(), col.getAttribute())) {
               return a;
            }
         }
      }

      return null;
   }

   /**
    * Removes a single filter control assembly (by name) from a live runtime viewsheet and persists
    * the change back to the managed visualization asset. Idempotent — a missing/expired runtime or
    * an already-absent assembly is treated as success ({@code removed:false}, not an error), mirroring
    * {@link #removeVisualization}.
    */
   public RemoveFilterResponse removeFilter(RemoveFilterRequest request, Principal user) throws Exception {
      if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(Catalog.getCatalog().getString(
            "composer.authorization.permissionDenied"));
      }

      RuntimeViewsheet rvs;

      try {
         rvs = WizUtil.getViewsheetOrRestore(
            viewsheetService, request.getRuntimeId(), request.getViewsheetIdentifier(), user);
      }
      catch(Exception e) {
         LOG.warn("Runtime viewsheet [{}] unavailable; treating filter removal as a no-op: {}",
            request.getRuntimeId(), e.getMessage());
         return new RemoveFilterResponse(false);
      }

      Viewsheet vs = rvs.getViewsheet();

      if(vs == null || vs.getAssembly(request.getAssemblyName()) == null) {
         return new RemoveFilterResponse(false); // idempotent: nothing to remove
      }

      vs.removeAssembly(request.getAssemblyName());
      rvs.getViewsheetSandbox().ifPresent(box -> {
         box.resetDataMap(request.getAssemblyName());

         try {
            box.clearGraph(request.getAssemblyName());
         }
         catch(Exception ignore) {
         }
      });

      if(!Tool.isEmptyString(request.getViewsheetIdentifier())) {
         persistViewsheet(vs, request.getViewsheetIdentifier(), user);
      }

      return new RemoveFilterResponse(true);
   }

   /**
    * Renders the whole viewsheet (chart + any filter controls, {@code target} omitted) or a single
    * assembly, for a headless {@code runtimeId}-keyed runtime — the sibling of the paired-session
    * {@code /api/wiz/v1/agent/viewsheet/{sessionToken}/image} endpoint
    * ({@link inetsoft.web.wiz.viewsheet.ViewsheetAssemblyAgentController#image}), reusing the exact
    * same underlying render mechanism ({@link ScriptImageService}) rather than a bespoke one.
    */
   public VisualizationImageResponse getVisualizationImage(VisualizationImageRequest request, Principal user)
      throws Exception
   {
      if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(Catalog.getCatalog().getString(
            "composer.authorization.permissionDenied"));
      }

      RuntimeViewsheet rvs = WizUtil.getViewsheetOrRestore(
         viewsheetService, request.getRuntimeId(), request.getViewsheetIdentifier(), user);

      String target = request.getTarget();
      ScriptImageService.ChartImage image = Tool.isEmptyString(target)
         ? scriptImageService.getViewsheetImage(rvs, request.getWidth(), request.getHeight(), user)
         : scriptImageService.getAssemblyImage(rvs, target, request.getWidth(), request.getHeight(), user);

      return new VisualizationImageResponse(
         Base64.getEncoder().encodeToString(image.pngBytes()),
         image.isPng() ? "png" : "svg",
         image.width(), image.height(), image.note());
   }

   /** {@code controlType} -&gt; {@link AbstractSheet} asset-type code. Fails loud on an unrecognized
    *  value rather than silently defaulting -- wiz-services' zod enum should already guarantee one
    *  of the three, so reaching the default branch means the two sides have drifted. */
   private static int resolveAddType(String controlType) {
      return switch(controlType) {
         case "selection_list" -> AbstractSheet.SELECTION_LIST_ASSET;
         case "time_slider" -> AbstractSheet.TIME_SLIDER_ASSET;
         case "calendar" -> AbstractSheet.CALENDAR_ASSET;
         default -> throw new IllegalArgumentException("Unsupported controlType: " + controlType);
      };
   }

   /**
    * Binds {@code col} as the control's actual filter column -- not just its display title (that
    * is set separately, right after this call, in {@link #addFilters}). Mirrors
    * {@code AddFilterService#createFilterAssembly}, the known-good binding path for these same
    * three control types (also reused by {@link WizDashboardFilterBuilder}): SelectionList and
    * Calendar bind directly via their own {@code setDataRef}; TimeSlider has no such direct
    * setter and binds through a {@link SingleTimeInfo} instead, whose range type must match the
    * column's own data type (numeric/time/date) the same way {@code createFilterAssembly}
    * derives it -- getting this branch wrong (e.g. always defaulting to MONTH) would produce a
    * control that LOOKS bound but silently mis-ranges a numeric or time-of-day column. Only
    * SelectionList is unconditionally safe for any type ("list all distinct values" is meaningful
    * regardless of dtype); Calendar's {@code setDataRef} is also gated below, to a date type only
    * (VZF-017) -- unlike TimeSlider, Calendar has no legitimate numeric-range use case.
    */
   private static void bindColumn(AbstractSelectionVSAssembly control, DataRef col) {
      if(control instanceof SelectionListVSAssembly list) {
         list.setDataRef(col);
      }
      else if(control instanceof CalendarVSAssembly calendar) {
         // Mirrors the TimeSlider branch's own defense-in-depth gate below -- addFilters already
         // skips a calendar override on a non-date column before reaching this call
         // (case-vzf-017-calendar-gate/01-diagnosis.md), but this gate is kept here too so this
         // method can never mis-bind a column its own doc comment above says it must not.
         if(XSchema.isDateType(col.getDataType())) {
            calendar.setDataRef(col);
         }
      }
      else if(control instanceof TimeSliderVSAssembly slider) {
         String dtype = col.getDataType();

         // Mirrors AddFilterService#createFilterAssembly's own outer gate -- addFilters already
         // skips a time_slider override on a non-numeric/date column before reaching this call
         // (07-fix-r5.md), but this gate is kept here too so this method can never mis-range a
         // column its own doc comment above says it must not.
         if(XSchema.isNumericType(dtype) || XSchema.isDateType(dtype)) {
            SingleTimeInfo tinfo = new SingleTimeInfo();
            tinfo.setDataRef(col);

            if(XSchema.isNumericType(dtype)) {
               tinfo.setRangeTypeValue(TimeInfo.NUMBER);
            }
            else if(XSchema.TIME.equals(dtype)) {
               tinfo.setRangeTypeValue(TimeInfo.MINUTE_OF_DAY);
            }
            else {
               tinfo.setRangeTypeValue(TimeInfo.MONTH);
            }

            slider.getTimeSliderInfo().setTimeInfo(tinfo);
         }
      }
   }

   /** Whether an existing assembly is still the right Java type to reuse for the given
    *  {@link AbstractSheet} asset-type code -- an assembly's concrete class can't change in
    *  place, so a type change (e.g. a repeat call with a different controlType override) must
    *  remove the old assembly and create a fresh one rather than "reuse" a mismatched type. */
   private static boolean matchesControlType(VSAssembly assembly, int type) {
      return switch(type) {
         case AbstractSheet.SELECTION_LIST_ASSET -> assembly instanceof SelectionListVSAssembly;
         case AbstractSheet.TIME_SLIDER_ASSET -> assembly instanceof TimeSliderVSAssembly;
         case AbstractSheet.CALENDAR_ASSET -> assembly instanceof CalendarVSAssembly;
         default -> false;
      };
   }

   /**
    * Resolves the worksheet table a chart's {@code tableName} refers to, the same pattern already
    * live at {@code pushAggregationToWorksheet}'s call site: {@code engine.getSheet(vs.getBaseEntry(),
    * ...)}, not {@code vs.getBaseWorksheet()}.
    */
   private AbstractTableAssembly resolveBoundTable(Viewsheet vs, String tableName, Principal user)
      throws Exception
   {
      AssetEntry wsEntry = vs.getBaseEntry();
      Worksheet ws = wsEntry != null
         ? (Worksheet) engine.getSheet(wsEntry, user, false, AssetContent.ALL) : null;
      Assembly wsAssembly = ws != null ? ws.getAssembly(VSUtil.stripOuter(tableName)) : null;

      if(!(wsAssembly instanceof AbstractTableAssembly table)) {
         throw new IllegalStateException("Cannot resolve worksheet table '" + tableName + "'");
      }

      return table;
   }

   /**
    * Applies conditional highlight styling to an existing runtime assembly and returns the recomputed
    * result in the same shape as {@code /viewsheet/create}.
    *
    * <p>REPLACE semantics (mirrors {@code apply_filter}): the supplied rules become the assembly's whole
    * highlight; any previous highlight on the assembly is overwritten. Each rule's {@code conditions}
    * reuse the shared {@link VisualizationConditionModel} tree and are converted via {@link
    * #buildConditionList} — the same converter the filter path uses — so a rule actually applies rather
    * than silently no-opping.
    *
    * <p>Chart, table, crosstab and text-output assemblies are supported. Among output types ONLY text is
    * highlightable — a gauge (a valid wiz output) is deliberately not, and fails loud.
    * Table/crosstab highlighting keys a
    * {@code HighlightGroup} to a per-cell {@code TableDataPath} (via {@link TableHighlightAttr}); the
    * target cell is located from the executed {@link VSTableLens} by each rule's {@code field} (a table
    * column header or a crosstab measure/aggregate header). See {@link #applyTableHighlight}.
    */
   public CreateViewsheetResult applyHighlight(ApplyHighlightModel model, Principal user)
      throws Exception
   {
      ApplyHighlightModel.HighlightModel hm = model.getHighlightModel();

      if(hm == null || hm.getHighlights() == null || hm.getHighlights().isEmpty()) {
         throw new IllegalArgumentException("highlightModel.highlights is required and must be non-empty");
      }

      // Prefer the restore-aware resolver so a reaped runtime is transparently reopened; echo the
      // (possibly new) runtimeId back so the next edit targets the live runtime. runtimeId may be
      // null when the client only carries a durable viewsheetIdentifier, so compare null-safely.
      String runtimeId = model.getRuntimeId();
      RuntimeViewsheet rvs = WizUtil.getViewsheetOrRestore(
         viewsheetService, runtimeId, model.getViewsheetIdentifier(), user);
      boolean restored = !Objects.equals(runtimeId, rvs.getID());
      Viewsheet vs = getValidatedViewsheet(rvs);
      VSAssembly assembly = resolveTargetAssembly(vs, model.getAssemblyName());
      // The name the CALLER knows — see applyDateComparison for why a message built from `assembly` after
      // the copy step names a generated duplicate the caller never saw and the rollback has already removed.
      final String requestedAssemblyName = assembly.getName();

      String copyNote = null;
      VSAssembly demotedOriginal = null;
      VSAssembly rollbackCopy = null;

      // Copy-then-apply: mirrors WizAutoBindingService.setChartFormat/setChartColors — duplicate the
      // target BEFORE applying the highlight, so the original is left untouched and the highlight lands
      // on a new, parallel copy instead. Reuses the same duplicatePrimaryAssembly this class already
      // exposes for the chart color/format paths; no assembly-type-specific logic is needed here since
      // ASSEMBLY_FACTORIES already covers chart/crosstab/table/output.
      if(model.isCopy()) {
         VSAssembly duplicated = duplicatePrimaryAssembly(rvs, assembly);

         if(duplicated != null) {
            demotedOriginal = assembly;
            rollbackCopy = duplicated;
            assembly = duplicated;
         }
         else {
            copyNote = "Copy requested but could not be created; highlight applied in place.";
            LOG.warn("applyHighlight: duplicatePrimaryAssembly failed for {}; falling back to in-place apply.",
               requestedAssemblyName);
         }
      }

      VSAssemblyInfo assemblyInfo = assembly.getVSAssemblyInfo();

      // Resolve the assembly's candidate condition fields so condition values are coerced to each
      // field's data type (see buildConditionItem); null is acceptable (e.g. output assemblies).
      ColumnSelection columns = assembly instanceof DataVSAssembly dataAssembly
         ? VSUtil.getBaseColumns(dataAssembly, true) : null;

      CreateViewsheetResult result;
      // Rules whose named target resolved to nothing, so they were widened to every ref. The highlight
      // itself still applies, which is why this is collected rather than thrown — see
      // resolveRuleHighlightRefs.
      List<ApplyWarning> highlightWarnings = new ArrayList<>();

      // The copy (when one was made) has already been added to rvs.getViewsheet() and marked primary —
      // demotedOriginal/rollbackCopy stay non-null only in that case. Nothing through persistViewsheet
      // below is durably committed until persistViewsheet itself returns, so a thrown exception anywhere
      // in this block must undo that live-runtime mutation (remove the copy, restore the original's
      // primary flag) rather than leave the runtime viewsheet with an added/promoted copy the caller
      // never learns about. Mirrors setChartFormat/setChartColors' identical rollback.
      try {
         if(assemblyInfo instanceof ChartVSAssemblyInfo chartAssemblyInfo) {
            VSChartInfo chartInfo = chartAssemblyInfo.getVSChartInfo();

            // A chart colors its marks/labels from the highlight group on each binding ref that is a
            // HighlightRef — every dimension (VSChartDimensionRef) AND measure (VSChartAggregateRef)
            // implements HighlightRef, so ALL binding columns are highlightable, not just measures.
            // GraphGenerator.getHighlightRefs() collects any HighlightRef whose group is non-null, and
            // HLColorFrame is keyed by each ref's FULL name so a dimension's group colors that dimension's
            // marks (e.g. word cloud, treemap) while it is a harmless no-op on a chart whose visual field
            // is the measure. Attach on the DESIGN refs (getBindingRefs(false)); clearRuntime()/executeView
            // regenerate the runtime refs as clones that carry the group, so it survives the re-render.
            List<HighlightRef> highlightRefs = new ArrayList<>();
            boolean wordCloud = GraphTypeUtil.isWordCloud(chartInfo);

            for(ChartRef ref : chartInfo.getBindingRefs(false)) {
               if(ref instanceof HighlightRef hlRef) {
                  highlightRefs.add(hlRef);
               }
            }

            // A word cloud has no X/Y measure — its highlightable field is the TEXT aesthetic, which is
            // NOT part of getBindingRefs(). GraphGenerator.getHighlightRefs() reads info.getTextField()
            // for word clouds, so include it here to keep them highlightable like every other chart type.
            if(wordCloud) {
               AestheticRef textField = chartInfo.getTextField();

               if(textField != null && textField.getDataRef() instanceof HighlightRef hlRef &&
                  !highlightRefs.contains(hlRef))
               {
                  highlightRefs.add(hlRef);
               }
            }

            // REPLACE semantics: clear any existing highlight on every ref first.
            for(HighlightRef hlRef : highlightRefs) {
               hlRef.setHighlightGroup(null);
               hlRef.setTextHighlightGroup(null);
            }

         // A rule with applyArea=dataLabel styles the labels (text highlight); otherwise the marks (point
         // highlight). The color frame is keyed per ref, so apply each rule to every ref — each field's
         // marks are colored by the condition (dimension-keyed charts color by the dimension; a
         // multi-measure chart colors each series). A fresh clone per ref avoids sharing one Highlight
         // instance across groups. A word cloud has no separate text highlight — its marks ARE text, so
         // GraphUtil routes label highlights through the regular highlight group; mirror that by forcing
         // every rule into the point group so the condition is not lost on setTextHighlightGroup.
         // A highlight condition is evaluated POST-aggregation against the chart DataSet, whose column
         // headers are the fields' FULL names (e.g. "Sum(Sales)", "State"). Resolve condition fields
         // against the chart's view columns — NOT the base worksheet columns used by the filter path —
         // so the condition ref's name/type match the header. Otherwise GraphConditionGroup.findColumn
         // can't resolve the field, the condition is dropped, and no mark is ever colored.
         ColumnSelection chartCols = buildChartHighlightColumns(chartInfo);
         Map<HighlightRef, HighlightGroup> pointGroups = new LinkedHashMap<>();
         Map<HighlightRef, HighlightGroup> textGroups = new LinkedHashMap<>();
         Set<String> usedNames = new HashSet<>();

         for(ApplyHighlightModel.Highlight rule : hm.getHighlights()) {
            String name = uniqueName(rule.getName(), usedNames);
            Highlight hl = buildHighlight(rule, name, chartCols, true);
            boolean isText = !wordCloud && "dataLabel".equals(rule.getApplyArea());
            // The refs THIS rule attaches to: only the one it names when that is unambiguous, otherwise
            // every ref (the long-standing behaviour). See resolveRuleHighlightRefs.
            // applyArea "axis" (Bug #83782) is the explicit route to a dimension's AXIS-label highlight; it
            // attaches to the named axis dimension only and fails loud otherwise. It lands in the point group
            // (AxisHLColorFrame reads the ref's regular highlight group).
            boolean isAxis = "axis".equals(rule.getApplyArea());
            List<HighlightRef> ruleRefs = isAxis
               ? resolveAxisRuleRefs(rule, highlightRefs, chartInfo, wordCloud)
               : resolveRuleHighlightRefs(rule, highlightRefs, chartInfo, wordCloud, highlightWarnings);

            // A rule that sets ONLY a font (no foreground) has no visible effect when the font cannot render:
            // not a data-label highlight AND no font-capable ref to carry it (all marks are continuous
            // measures, which honor color only). Fail loud instead of silently no-opping — the font analogue
            // of the background-only guard in buildHighlight. Judged against the refs THIS rule lands on:
            // now that a rule can be narrowed to a single ref, a font-capable ref elsewhere on the chart no
            // longer means this rule's font has anywhere to render.
            if(hl.getForeground() == null && hl.getFont() != null && !isText && !hasFontCapableRef(ruleRefs)) {
               throw new IllegalArgumentException(
                  "highlight '" + name + "' sets only a font, but this chart highlights a continuous measure " +
                  "mark, which honors color only — the font has nowhere to render. Set a foreground color, or " +
                  "use applyArea=\"dataLabel\" to style the data label (a data label DOES honor the font).");
            }

            Map<HighlightRef, HighlightGroup> sink = isText ? textGroups : pointGroups;

            for(HighlightRef hlRef : ruleRefs) {
               HighlightGroup group = sink.computeIfAbsent(hlRef, k -> new HighlightGroup());
               group.addHighlight(name, hl.clone());
            }
         }

         for(HighlightRef hlRef : highlightRefs) {
            HighlightGroup pg = pointGroups.get(hlRef);
            HighlightGroup tg = textGroups.get(hlRef);

            if(pg != null) {
               hlRef.setHighlightGroup(pg);
            }

            if(tg != null) {
               hlRef.setTextHighlightGroup(tg);
            }
         }

         // Drop cached runtime refs so the next executeView regenerates them (as clones carrying the group).
         chartInfo.clearRuntime();
         }
         else if(assemblyInfo instanceof TextVSAssemblyInfo textInfo) {
            // A text output evaluates a highlight against its single scalar value
            // (OutputVSAssemblyInfo.updateHighlight -> HighlightGroup.findGroup(value)), which ignores the
            // condition field NAME entirely. The standard highlight dialog therefore exposes exactly ONE field —
            // the canonical "value" ref (see HighlightDialogService) — so the dropdown only ever shows "Value".
            // A condition keyed to any other name (e.g. a bound column like "Sum(Sales)") still evaluates
            // correctly at runtime, which MASKS the problem, but it does NOT round-trip through that dialog: on
            // reopen its field matches no option and the condition renders blank/broken. Force every condition
            // field to "value" (typed from the scalar binding, mirroring HighlightDialogService) so a wiz-applied
            // text highlight is the same shape a dialog-authored one would be.
            ScalarBindingInfo sbi = textInfo.getScalarBindingInfo();
            ColumnRef valueRef = new ColumnRef(new AttributeRef(null, "value"));
            valueRef.setDataType(sbi != null ? sbi.getColumnType() : XSchema.STRING);
            ColumnSelection valueCols = new ColumnSelection();
            valueCols.addAttribute(valueRef);

            HighlightGroup group = new HighlightGroup();
            Set<String> usedNames = new HashSet<>();

            for(ApplyHighlightModel.Highlight rule : hm.getHighlights()) {
               String name = uniqueName(rule.getName(), usedNames);
               Highlight hl = buildHighlight(rule, name, valueCols, false);
               rebindOutputConditionFields(hl.getConditionGroup(), valueRef);
               group.addHighlight(name, hl);
            }

            textInfo.setHighlightGroup(group);
         }
         // NOTE: text is the ONLY output type wiz highlights. A gauge is a valid wiz output but is
         // deliberately NOT highlightable, so it (and any other OutputVSAssemblyInfo) falls through to the
         // else below and fails loud rather than getting a highlight group it has no UI to manage.
         else if(assemblyInfo instanceof TableDataVSAssemblyInfo tableInfo &&
                 (assembly instanceof TableVSAssembly || assembly instanceof CrosstabVSAssembly))
         {
            applyTableHighlight(rvs, assembly, tableInfo, hm, columns);
         }
         else {
            throw new IllegalArgumentException(
               "Assembly '" + requestedAssemblyName + "' (" + assemblyInfo.getClass().getSimpleName() +
               ") does not support highlighting. Wiz highlights charts, tables, crosstabs, and text output " +
               "(gauge and other output types are not highlightable).");
         }

         int sampleMaxRows = model.getSampleMaxRows() != null ? model.getSampleMaxRows() : 0;
         result = executeAndExtract(rvs, assembly, sampleMaxRows);
         // Order matters: executeAndExtract runs executeView (populates RT refs); collectFlatBinding prefers
         // RT refs, so it must come after. The binding is unchanged by highlighting, but recomputing it keeps
         // the response shape identical to /viewsheet/create.
         result.setBinding(collectFlatBinding(assembly));
         // After the last change to the assembly; best-effort, it never throws, so it cannot trigger
         // the rollback below.
         fillAssemblyState(rvs, assembly, user, result);
         result.setAssemblyName(assembly.getName());
         result.setHasData(computeHasData(rvs.getViewsheet().getViewsheetInfo().isMetadata(), result));

         if(restored) {
            result.setRuntimeId(rvs.getID());
         }

         if(assembly instanceof TitledVSAssembly titledVSAssembly) {
            result.setTitle(titledVSAssembly.getTitle());
         }

         // Persist the mutated highlight to the DURABLE viewsheet asset named by the request identifier
         // (the ROOT/COMPONENTS entry the viewer reopens), NOT the live runtime's own entry. A wiz chart
         // runs on a TEMPORARY runtime (openTemporaryViewsheet) whose entry is outside the managed folders,
         // so the previous rvs.getEntry() guard skipped the write-back whenever the create-time runtime was
         // still alive — leaving the highlight only on the ephemeral runtime and absent on reopen (the
         // reopened ROOT asset never received it). persistViewsheet is the shared save choke point (managed-
         // folder + ACL checks) and writes to the same asset a later save_viewsheet rebuilds from.
         if(!Tool.isEmptyString(model.getViewsheetIdentifier())) {
            result.setViewsheetIdentifier(persistViewsheet(vs, model.getViewsheetIdentifier(), user));
         }
      }
      catch(Exception e) {
         // Mirrors setChartFormat/setChartColors' identical rollback: covers the highlight-application
         // block above AND executeAndExtract/persistViewsheet, since all can leave the duplicated,
         // promoted-to-primary copy dangling and unreported if they fail before it is durably committed.
         if(rollbackCopy != null) {
            rvs.getViewsheet().removeAssembly(rollbackCopy.getName());
            demotedOriginal.setPrimary(true);
         }

         throw e;
      }

      if(copyNote != null) {
         result.setNote(copyNote);
      }

      if(!highlightWarnings.isEmpty()) {
         result.setWarnings(highlightWarnings);
      }

      return result;
   }

   /**
    * Applies REPLACE-semantics highlight to a table or crosstab assembly. Unlike chart/output, a table
    * keys a {@link HighlightGroup} to a per-cell {@link TableDataPath} in a {@link TableHighlightAttr}:
    * the target cell is located from the executed {@link VSTableLens} by the rule's {@code field} — a
    * table column header, or a crosstab measure/aggregate header — and that cell's data path is used as
    * the key, exactly the path the standard highlight dialog derives from a cell click. Because the path
    * captures the column (table) or the full nesting sequence + measure (crosstab), the highlight colors
    * every data cell that shares it: the whole column for a table, every summary cell for that measure in
    * a crosstab. A regular table also honors {@code applyRow} (a row-level path); a crosstab has no row
    * data path, so {@code applyRow} is ignored there and the rule always styles the measure's cells.
    *
    * @param baseColumns the table's base columns (for a plain table) used to coerce condition-value
    *                    types; crosstab conditions are coerced against the cell's aggregated fields.
    */
   private void applyTableHighlight(RuntimeViewsheet rvs, VSAssembly assembly,
                                    TableDataVSAssemblyInfo tableInfo,
                                    ApplyHighlightModel.HighlightModel hm,
                                    ColumnSelection baseColumns)
      throws Exception
   {
      // applyArea is a chart-only option; "axis" in particular would otherwise be silently ignored here.
      for(ApplyHighlightModel.Highlight rule : hm.getHighlights()) {
         if("axis".equals(rule.getApplyArea())) {
            throw new IllegalArgumentException(
               "highlight '" + rule.getName() + "': applyArea \"axis\" is for chart axis labels and does " +
               "not apply to table '" + assembly.getName() + "'. Remove applyArea (use applyRow to style the " +
               "whole row).");
         }
      }

      ViewsheetSandbox box = rvs.getViewsheetSandbox()
         .orElseThrow(() -> new IllegalStateException("ViewsheetSandbox is empty"));
      VSTableLens lens = box.getVSTableLens(assembly.getAbsoluteName(), false);

      if(lens == null) {
         throw new IllegalStateException(
            "Assembly '" + assembly.getName() + "' produced no table data to highlight.");
      }

      // A highlight must key to a real DETAIL cell (table) or SUMMARY cell (crosstab). With no data
      // rows there is no such cell; deriving a path from a header row instead would key the
      // HighlightGroup to a HEADER-typed TableDataPath, which TableDataPath.equals never matches
      // against a real data cell once the table has rows — the highlight would persist but silently
      // never render. Fail loud instead of mis-applying (mirrors the crosstab empty-data behavior).
      if(!lens.moreRows(lens.getHeaderRowCount())) {
         throw new IllegalArgumentException(
            "Assembly '" + assembly.getName() + "' has no data rows to highlight.");
      }

      boolean crosstab = assembly instanceof CrosstabVSAssembly;
      // REPLACE semantics: start from a fresh highlight attr so any previous highlight is dropped.
      TableHighlightAttr hlAttr = new TableHighlightAttr();
      Set<String> usedNames = new HashSet<>();

      for(ApplyHighlightModel.Highlight rule : hm.getHighlights()) {
         String field = rule.getField();

         if(field == null || field.isEmpty()) {
            throw new IllegalArgumentException(
               "Each table/crosstab highlight rule requires a 'field' naming the target " +
               (crosstab ? "measure/column" : "column") + " (assembly '" + assembly.getName() + "').");
         }

         int[] cell = findHighlightCell(lens, field, crosstab);

         if(cell == null) {
            throw new IllegalArgumentException(
               "No " + (crosstab ? "measure/column" : "column") + " named '" + field +
               "' in assembly '" + assembly.getName() + "' to highlight.");
         }

         TableDataPath cellPath = lens.getTableDataPath(cell[0], cell[1]);

         if(cellPath == null) {
            throw new IllegalArgumentException(
               "Could not resolve a highlight target for field '" + field + "' in assembly '" +
               assembly.getName() + "'.");
         }

         // Coerce condition-value types against the fields the condition is evaluated against: a
         // crosstab evaluates against its aggregated cell headers (e.g. "Sum(Sales)"); a plain table
         // evaluates against its base columns.
         ColumnSelection condCols = crosstab
            ? buildCrosstabConditionColumns(lens, cellPath) : baseColumns;
         String name = uniqueName(rule.getName(), usedNames);
         Highlight hl = buildHighlight(rule, name, condCols, false);

         // A crosstab evaluates its highlight condition against the cell's own headers — aggregates named
         // by their FULL name ("DistinctCount(ORDER_ID)"), never the base column. So a caller naming the
         // base column plus an aggregateFormula, the shape a HAVING filter takes, produces an AggregateRef
         // whose name is "ORDER_ID"; no such header exists here, the condition resolves to nothing at
         // render time, and the rule is stored on the right cell and colors nothing. The apply returns 200
         // with no error, so neither the caller nor the user can tell it from a rule that worked.
         //
         // The chart path has always rebound-then-verified for exactly this reason; the crosstab path
         // passed the columns to buildHighlight for value COERCION only and never checked the field
         // resolved. Same treatment here: rebind what is unambiguous, fail loud on the rest.
         //
         // Crosstab only. A plain table's condition is evaluated against its base columns — the very
         // selection already passed in — so there is nothing to rebind and no aggregated form to fall
         // back to.
         if(crosstab) {
            Set<String> unresolved =
               rebindConditionFieldsToViewColumns(hl.getConditionGroup(), condCols);

            if(!unresolved.isEmpty()) {
               throw new IllegalArgumentException(
                  "highlight '" + name + "' references field(s) not available at the target cell: " +
                  String.join(", ", unresolved) + ". Name a crosstab dimension by its header (e.g. " +
                  "\"COMPANY_NAME\") or a measure by its aggregated form (e.g. " +
                  "\"DistinctCount(ORDER_ID)\"). Available fields: " + columnNames(condCols) + ".");
            }
         }

         // A regular table can style the whole row (a row-level path keyed by level+type); a crosstab
         // has no row data path, so it always styles the measure's cells.
         TableDataPath key = !crosstab && rule.isApplyRow()
            ? new TableDataPath(cellPath.getLevel(), cellPath.getType()) : cellPath;
         HighlightGroup group = hlAttr.getHighlight(key);

         if(group == null) {
            group = new HighlightGroup();
         }

         group.addHighlight(name, hl);
         hlAttr.setHighlight(key, group);
      }

      tableInfo.setHighlightAttr(hlAttr);
   }

   /**
    * Locates a representative data cell {@code [row, col]} for {@code field} in an executed table lens.
    * For a plain table the field is a column header and the cell is the first detail row of that column;
    * for a crosstab it is a measure/aggregate header and the cell is a summary cell of that measure
    * (a normal summary cell is preferred over a grand-total cell). Returns {@code null} when no match.
    */
   // Package-private: HighlightTypeCarry locates the same target cell when it carries a highlight across a
   // changeType switch.
   static int[] findHighlightCell(VSTableLens lens, String field, boolean crosstab) {
      // The first data row. Callers (applyTableHighlight) guarantee at least one data row exists, so a
      // header-row fallback is deliberately NOT used: a header row yields a HEADER-typed TableDataPath
      // that never matches a real data cell, silently breaking the highlight.
      int dataRow = lens.getHeaderRowCount();

      if(!lens.moreRows(dataRow)) {
         return null;
      }

      int colCount = lens.getColCount();

      if(crosstab) {
         int headerColCount = lens.getHeaderColCount();
         int grandTotalCol = -1;

         for(int c = headerColCount; c < colCount; c++) {
            TableDataPath path = lens.getTableDataPath(dataRow, c);

            if(path == null) {
               continue;
            }

            int type = path.getType();

            if(type != TableDataPath.SUMMARY && type != TableDataPath.GRAND_TOTAL) {
               continue;
            }

            String[] parts = path.getPath();

            if(parts == null || parts.length == 0) {
               continue;
            }

            // The last path element of a crosstab data cell is the aggregate (measure) header.
            if(measureMatches(parts[parts.length - 1], field)) {
               if(type == TableDataPath.SUMMARY) {
                  return new int[]{ dataRow, c };
               }
               else if(grandTotalCol < 0) {
                  grandTotalCol = c;
               }
            }
         }

         return grandTotalCol >= 0 ? new int[]{ dataRow, grandTotalCol } : null;
      }
      else {
         // Match by the detail path's column header (the same header used to key the highlight), then
         // fall back to the displayed column header.
         for(int c = 0; c < colCount; c++) {
            TableDataPath path = lens.getTableDataPath(dataRow, c);

            if(path != null && path.getPath() != null && path.getPath().length > 0 &&
               field.equals(path.getPath()[0]))
            {
               return new int[]{ dataRow, c };
            }
         }

         for(int c = 0; c < colCount; c++) {
            Object header = Util.getHeader(lens, c);

            if(header != null && field.equals(header.toString())) {
               return new int[]{ dataRow, c };
            }
         }

         return null;
      }
   }

   /**
    * Whether a crosstab data cell's aggregate header matches the requested field. Accepts an exact
    * match ("Sum(Sales)" == "Sum(Sales)") or a base-column match where the header aggregates the field
    * ("Sales" -> "Sum(Sales)").
    *
    * <p>The base-column form is ambiguous when a crosstab has two aggregates over the same column with
    * different functions (e.g. both {@code Sum(Sales)} and {@code Avg(Sales)}): a rule using
    * {@code field = "Sales"} binds to whichever aggregate {@link #findHighlightCell} encounters first in
    * column order. To target a specific aggregate in that case, pass the full aggregate name
    * (e.g. {@code "Avg(Sales)"}), which takes the exact-match path above.
    */
   static boolean measureMatches(String measureHeader, String field) {
      if(measureHeader == null) {
         return false;
      }

      if(measureHeader.equals(field)) {
         return true;
      }

      int open = measureHeader.indexOf('(');
      int close = measureHeader.lastIndexOf(')');
      return open > 0 && close > open && measureHeader.substring(open + 1, close).equals(field);
   }

   /**
    * Builds the candidate condition-field selection for a CROSSTAB highlight from the fields available
    * at the target cell's data path (dimensions by their column name, aggregates by their full name,
    * e.g. "Sum(Sales)"). These are the headers the crosstab evaluates a highlight condition against, so
    * the field's data type is resolved correctly for value coercion.
    */
   // Package-private: also used by HighlightTypeCarry.
   static ColumnSelection buildCrosstabConditionColumns(VSTableLens lens, TableDataPath cellPath) {
      ColumnSelection cols = new ColumnSelection();
      Field[] fields = TableHighlightAttr.getAvailableFields(lens, cellPath);

      if(fields != null) {
         for(Field f : fields) {
            if(f == null || f.getName() == null || f.getName().isEmpty() ||
               cols.getAttribute(f.getName()) != null)
            {
               continue;
            }

            ColumnRef col = new ColumnRef(new AttributeRef(null, f.getName()));
            col.setDataType(f.getDataType());
            cols.addAttribute(col);
         }
      }

      return cols;
   }

   /**
    * Builds a StyleBI {@link Highlight} from a wiz highlight rule: converts its condition tree to a
    * {@link ConditionList} with the shared filter converter and applies name/colors/font. Throws
    * (naming the rule) on a missing condition tree or an unparseable color.
    *
    * @param columns      candidate condition fields used to coerce condition values to the right type
    *                     (see buildConditionItem); for charts these are the aggregated VIEW columns.
    * @param chartRebind  when {@code true}, rebind each condition field to the matching chart column so
    *                     it resolves against the aggregated chart DataSet at render time (chart only).
    */
   private Highlight buildHighlight(ApplyHighlightModel.Highlight rule, String name,
                                    ColumnSelection columns, boolean chartRebind)
   {
      String label = name != null && !name.isEmpty()
         ? "highlight '" + name + "'"
         : rule.getField() != null ? "highlight on '" + rule.getField() + "'" : "highlight";

      if(rule.getConditions() == null || rule.getConditions().isEmpty()) {
         throw new IllegalArgumentException(label + " is missing a non-empty conditions array");
      }

      VisualizationConditionModel cm = new VisualizationConditionModel();
      cm.setBaseConditions(rule.getConditions());
      // No collector: this path reports every condition problem by THROWING (naming the rule and the
      // valid columns — see the checks right below), so warnings gathered here would either duplicate
      // an exception the caller already gets or describe a call that never returns.
      ConditionList conditionGroup = buildConditionList(cm, columns, null);

      if(chartRebind) {
         Set<String> unresolved = rebindConditionFieldsToViewColumns(conditionGroup, columns);

         // A chart highlight condition is matched against the aggregated chart DataSet, whose headers are
         // the fields' full names (a dimension like "State", a measure like "Sum(Sales)"). A condition
         // field that resolves to NONE of the chart's bound columns can never match at render time, so the
         // highlight would persist but silently color nothing. Fail loud (naming the field and the valid
         // columns) instead — mirrors the table/crosstab "no such column" behavior.
         if(!unresolved.isEmpty()) {
            throw new IllegalArgumentException(
               label + " references field(s) not bound to this chart: " + String.join(", ", unresolved) +
               ". Name a bound dimension by its header (e.g. \"State\") or a measure by its aggregated " +
               "form (e.g. \"Sum(Sales)\"). Available chart columns: " + columnNames(columns) + ".");
         }
      }

      if(conditionGroup.isEmpty()) {
         throw new IllegalArgumentException(
            label + " produced no usable condition — check each leaf names a field and a valid operation");
      }

      Color fg = parseColor(rule.getForeground(), label + " foreground");
      Color bg = parseColor(rule.getBackground(), label + " background");
      Font font = toFont(rule.getFontInfo());

      // A chart consumes only foreground (mark/label color) and font (axis/data labels); it never uses the
      // highlight background. So a chart rule that sets only a background — or no style at all — renders
      // nothing. Fail loud instead of silently no-opping. Tables/output honor all three attributes.
      if(chartRebind && fg == null && font == null) {
         throw new IllegalArgumentException(
            label + " has no visible effect on a chart: set a foreground color (mark/label color) or a " +
            "font. Chart highlights do not use background color.");
      }

      Highlight highlight = new TextHighlight();
      highlight.setName(name);
      highlight.setForeground(fg);
      highlight.setBackground(bg);
      highlight.setFont(font);
      highlight.setConditionGroup(conditionGroup);
      return highlight;
   }

   /**
    * The binding refs a single chart highlight rule should attach to.
    *
    * A chart renders a highlight group through TWO independent paths, both keyed off the SAME
    * {@link HighlightRef#getHighlightGroup()}: GraphGenerator.applyHighlight() colors the PLOT marks,
    * and GraphGenerator.addHighlightToAxis() colors the AXIS labels. The engine keeps them apart by ref
    * KIND — findHighlightRef adopts a ref for the axis only when it is NOT a measure — so a group on a
    * measure colors the plot, a group on a dimension colors the axis, and an ordinary chart gets one or
    * the other, never both. Attaching every rule to EVERY binding ref therefore put a group on both
    * kinds at once: a bar chart came back with its bars AND its category axis colored (Bug #75889).
    *
    * So a rule that names a field is attached to just that ref — the same use of the same `field` the
    * table/crosstab branch already makes (where it is required). Either spelling is matched, since
    * callers legitimately send either: the full name ("DistinctCount(PRODUCT_ID)") or the plain one
    * ("PRODUCT_ID").
    *
    * Both comparisons IGNORE CASE, unlike the crosstab-path {@link #measureMatches} and the detail-table
    * header match, which are exact. That asymmetry is deliberate: those two fail loud on no match
    * ({@link #applyTableHighlight} throws, naming the column), so a mis-cased name is reported back to the
    * caller, whereas a miss here silently falls back to EVERY ref — reproducing the very bug this method
    * exists to fix. Leniency is the safer default when the penalty for a miss is a wrong render rather
    * than an error. A genuinely mis-cased request is still caught: the condition fields are resolved
    * case-sensitively against the chart columns by rebindConditionFieldsToViewColumns, which throws first.
    *
    * The plain form is ambiguous when a chart binds two aggregates over the same column (e.g. both
    * {@code Sum(Sales)} and {@code Avg(Sales)}, each of whose {@code getName()} is "Sales"): a rule using
    * {@code field = "Sales"} binds to whichever of them comes first in {@code allRefs} — the same
    * ambiguity {@link #measureMatches} documents for the crosstab path. To target one specifically, pass
    * the full name (e.g. {@code "Avg(Sales)"}); a full name only ever equals {@code getFullName()}, never
    * another ref's plain name, so it resolves the same way whatever the ref order.
    *
    * A rule that names a DIMENSION (a VSChartDimensionRef) on a plain X/Y chart is moved to the chart's
    * measure ref(s), with a warning (Bug #83782): a group on a dimension colors only the axis labels, which
    * a mark / data-label rule never means. The rule's condition is untouched, so "color the bars whose
    * rating is PG or R" still tests the dimension. A chart with no measure keeps the dimension.
    *
    * Falls back to ALL refs — the previous behaviour, so nothing that renders today regresses — when
    * the rule names no field, when the name matches no ref, or for the chart types whose highlightable
    * ref is not a plain X/Y binding: word cloud (text aesthetic), treemap (group fields), relation
    * (source/target), gantt (start/end/milestone), scatter matrix. Those are enumerated by
    * GraphGenerator.getHighlightRefs(); narrowing them by an X/Y-shaped name would silently drop the
    * highlight rather than merely widen it.
    *
    * Package-private (not private) only so {@code WizVsServiceResolveRuleHighlightRefsTest} can drive it
    * directly — the same reason executeAndExtract is.
    *
    * <p>{@code warnings} collects only the NO-MATCH fallback: the rule named a field, the chart has
    * several highlightable refs, and none of them is that field. The name the caller supplied did
    * nothing, and instead of the one series they asked about the chart highlights all of them — a
    * visibly different result behind a clean 200, and the one case they can act on by correcting the
    * name. The other two paths to the same {@code allRefs} return are deliberately silent: a rule that
    * names no field never asked to be narrowed, and the special chart types below cannot be narrowed at
    * all, so reporting them would fire on every rule those charts ever carry and bury the case above.
    * May be null for a caller that reports by throwing instead.
    */
   List<HighlightRef> resolveRuleHighlightRefs(
      ApplyHighlightModel.Highlight rule, List<HighlightRef> allRefs, VSChartInfo chartInfo,
      boolean wordCloud, List<ApplyWarning> warnings)
   {
      String field = rule.getField();

      if(field == null || field.trim().isEmpty() || allRefs.size() <= 1) {
         return allRefs;
      }

      // Mirrors GraphGenerator.getHighlightRefs()'s own special-casing, including its use of the
      // DESIGN chart type for gantt where the others read the runtime type.
      if(wordCloud || GraphTypeUtil.isScatterMatrix(chartInfo) ||
         GraphTypes.isTreemap(chartInfo.getRTChartType()) ||
         GraphTypes.isRelation(chartInfo.getRTChartType()) ||
         GraphTypes.isGantt(chartInfo.getChartType()))
      {
         return allRefs;
      }

      String target = field.trim();

      for(HighlightRef hlRef : allRefs) {
         if(hlRef instanceof VSDataRef dataRef &&
            (target.equalsIgnoreCase(dataRef.getFullName()) ||
             target.equalsIgnoreCase(dataRef.getName())))
         {
            if(hlRef instanceof VSChartDimensionRef) {
               // Bug #83782: a group on a dimension colors only its AXIS labels; the marks are keyed by
               // the measure's full name and never match it. A mark / data-label rule that names a
               // dimension means "color the marks whose <dimension> condition holds" - the condition is
               // evaluated per row, so it stays on the dimension while the group moves to the measure(s).
               List<HighlightRef> measures = new ArrayList<>();

               for(HighlightRef candidate : allRefs) {
                  if(candidate instanceof VSChartAggregateRef) {
                     measures.add(candidate);
                  }
               }

               if(measures.isEmpty()) {
                  // getBindingRefs() holds only the x/y/group fields, so a measure bound only to an aesthetic
                  // shelf is not here: there is nothing to move the rule to. Keep it on the dimension (the
                  // previous behaviour) but say what that does.
                  addWarning(warnings, "highlight:" + target,
                     "'" + target + "' is a dimension and this chart has no measure on its x/y axes to move " +
                     "the rule to, so it stays on the dimension and only colors its axis labels, not the " +
                     "marks. To style the axis labels on purpose use applyArea \"axis\".");
               }
               else {
                  addWarning(warnings, "highlight:" + target,
                     "'" + target + "' is a dimension: a highlight on a dimension only colors the axis " +
                     "labels, not the marks, so the rule was applied to the measure " +
                     measures.stream().map(m -> ((VSDataRef) m).getFullName())
                        .collect(java.util.stream.Collectors.joining(", ")) +
                     " instead (its condition still tests '" + target + "'). To style a mark, name the " +
                     "measure in `field`; to style the axis labels use applyArea \"axis\".");
                  return measures;
               }
            }

            return List.of(hlRef);
         }
      }

      addWarning(warnings, "highlight:" + target,
         "'" + target + "' does not match anything this chart highlights, so the highlight was " +
         "applied to every series instead of just that one.");

      return allRefs;
   }

   /**
    * The ref an {@code applyArea = "axis"} chart rule attaches to (Bug #83782): the x/y dimension (or string
    * measure / radar-one group field) the rule names, whose highlight group the engine draws on the AXIS
    * labels. Mirrors {@code AssemblyHighlightService.requireAxisField} (composer set_highlight axis:true):
    * fails loud, naming applyArea and the axis fields, when the rule names no field, the chart type has no
    * such axis (word cloud, treemap, relation, gantt, scatter matrix), the field is not drawn on an axis
    * (e.g. a color-shelf dimension), or it is a numeric measure (its axis shows a value scale).
    * Package-private for {@code WizVsServiceResolveRuleHighlightRefsTest}.
    */
   List<HighlightRef> resolveAxisRuleRefs(
      ApplyHighlightModel.Highlight rule, List<HighlightRef> allRefs, VSChartInfo chartInfo,
      boolean wordCloud)
   {
      String field = rule.getField() == null ? "" : rule.getField().trim();
      Map<String, ChartRef> axisFields = new LinkedHashMap<>();
      List<ChartRef[]> sources = new ArrayList<>(List.of(
         chartInfo.getXFields(), chartInfo.getYFields(), chartInfo.getRTXFields(), chartInfo.getRTYFields()));
      boolean radarOne = GraphTypes.isRadarOne(chartInfo);

      if(radarOne) {
         sources.add(chartInfo.getGroupFields());
         sources.add(chartInfo.getRTGroupFields());
      }

      for(ChartRef[] refs : sources) {
         if(refs != null) {
            for(ChartRef r : refs) {
               if(r != null && (!r.isMeasure() || radarOne || XSchema.STRING.equals(r.getDataType()))) {
                  axisFields.putIfAbsent(r.getFullName(), r);
               }
            }
         }
      }

      String choices = axisFields.isEmpty() ? "" : " (axis fields: " + String.join(", ", axisFields.keySet()) + ")";

      if(field.isEmpty()) {
         throw new IllegalArgumentException(
            "highlight '" + rule.getName() + "': applyArea \"axis\" needs a `field` naming the axis " +
            "dimension whose labels to style" + choices + ".");
      }

      if(wordCloud || GraphTypeUtil.isScatterMatrix(chartInfo) ||
         GraphTypes.isTreemap(chartInfo.getRTChartType()) ||
         GraphTypes.isRelation(chartInfo.getRTChartType()) ||
         GraphTypes.isGantt(chartInfo.getChartType()))
      {
         throw new IllegalArgumentException(
            "highlight '" + rule.getName() + "': applyArea \"axis\" is not supported on this chart type " +
            "(word cloud, treemap, relation, gantt and scatter matrix highlight their own fields). Use " +
            "applyArea \"dataPoint\" or \"dataLabel\".");
      }

      for(HighlightRef hlRef : allRefs) {
         if(hlRef instanceof VSDataRef dataRef &&
            (field.equalsIgnoreCase(dataRef.getFullName()) || field.equalsIgnoreCase(dataRef.getName())))
         {
            ChartRef chartRef = (ChartRef) hlRef;

            if(axisFields.containsKey(chartRef.getFullName())) {
               if(inetsoft.web.wiz.viewsheet.AssemblyHighlightService.isPeriodAxis(chartInfo, chartRef)) {
                  throw new IllegalArgumentException(
                     "highlight '" + rule.getName() + "': applyArea \"axis\" field '" + field + "' is a date " +
                     "comparison period axis, which is never highlighted (the rule would be stored and not " +
                     "drawn). Use applyArea \"dataPoint\" with the measure as `field` instead.");
               }

               return List.of(hlRef);
            }

            if(chartRef.isMeasure()) {
               throw new IllegalArgumentException(
                  "highlight '" + rule.getName() + "': applyArea \"axis\" field '" + field + "' is a numeric " +
                  "measure; its axis shows a value scale, not labels. Use applyArea \"dataPoint\" with " +
                  "`field` '" + field + "' to color its marks, or name an axis dimension" + choices + ".");
            }
         }
      }

      throw new IllegalArgumentException(
         "highlight '" + rule.getName() + "': applyArea \"axis\" field '" + field + "' is not a field this " +
         "chart draws an axis for" + choices + ". An axis highlight styles the labels of an x/y dimension; " +
         "for a field on a color/shape/size shelf use applyArea \"dataPoint\".");
   }

   /**
    * Whether any of these refs can render a highlight FONT — a dimension or a DISCRETE measure, exactly
    * the cases HighlightDialogService.setShowFont enables. A continuous-measure mark honors the
    * foreground color only, so a font attached there has nowhere to land.
    */
   private static boolean hasFontCapableRef(List<HighlightRef> refs) {
      return refs.stream().anyMatch(
         r -> r instanceof VSChartDimensionRef ||
              r instanceof VSChartAggregateRef agg && agg.isDiscrete());
   }

   /**
    * Builds the candidate condition-field selection for a CHART highlight: one entry per chart field
    * keyed by its FULL NAME (e.g. "Sum(Sales)", "State") with the field's data type. That full name is
    * exactly the header the aggregated chart DataSet exposes at render time, which is what a highlight
    * condition is matched against (GraphConditionGroup.findColumn). Both runtime and design fields are
    * included so the lookup works whether or not the chart has been (re)executed yet.
    */
   // Package-private: also used by HighlightTypeCarry.
   static ColumnSelection buildChartHighlightColumns(VSChartInfo chartInfo) {
      ColumnSelection cols = new ColumnSelection();
      List<VSDataRef> refs = new ArrayList<>();

      if(chartInfo.getRTFields() != null) {
         refs.addAll(Arrays.asList(chartInfo.getRTFields()));
      }

      if(chartInfo.getFields() != null) {
         refs.addAll(Arrays.asList(chartInfo.getFields()));
      }

      for(VSDataRef ref : refs) {
         if(ref == null) {
            continue;
         }

         String full = ref.getFullName();

         if(full == null || full.isEmpty() || cols.getAttribute(full) != null) {
            continue;
         }

         ColumnRef col = new ColumnRef(new AttributeRef(null, full));
         col.setDataType(ref.getDataType());
         cols.addAttribute(col);
      }

      return cols;
   }

   /**
    * Rebinds each condition item's field to the matching VIEW column (by name) so the highlight resolves
    * against the aggregated data the assembly actually renders. Match order: exact full-name
    * ("Sum(Sales)"), then a view column that aggregates the requested base column ("Sales" ->
    * "Sum(Sales)"). Returns the names of any condition fields that matched NEITHER form, so the caller
    * can fail loud rather than apply a highlight whose condition can never resolve (a silent no-op).
    *
    * Used by the chart AND crosstab paths, which share the problem: both evaluate a highlight condition
    * POST-aggregation, against headers named by the fields' full names. A caller naming the base column
    * plus an aggregate — the shape a HAVING filter takes — yields an AggregateRef whose getName() is the
    * BASE column, and no such header exists at render time. The second match arm is what turns that into
    * the header the data actually carries.
    */
   // Package-private for unit testing (WizVsServiceHighlightRebindTest).
   Set<String> rebindConditionFieldsToViewColumns(ConditionList conds, ColumnSelection viewCols) {
      // LinkedHashSet: dedup while preserving first-seen order, so the same bad field name appearing in
      // several condition leaves (e.g. "Profit > 5 AND Profit < 100") is listed once in the error message.
      Set<String> unresolved = new LinkedHashSet<>();

      if(conds == null || viewCols == null) {
         return unresolved;
      }

      for(int i = 0; i < conds.getSize(); i++) {
         if(!conds.isConditionItem(i)) {
            continue;
         }

         ConditionItem item = conds.getConditionItem(i);
         DataRef attr = item.getAttribute();

         if(attr == null) {
            continue;
         }

         DataRef match = viewCols.getAttribute(attr.getName());

         if(match == null) {
            match = findAggregatedColumn(viewCols, attr.getName(), aggregateHeaderOf(attr));
         }

         if(match != null) {
            item.setAttribute((DataRef) match.clone());
         }
         else {
            unresolved.add(attr.getName());
         }
      }

      return unresolved;
   }

   /**
    * Rebinds every condition item's field to the canonical "value" ref of an output (text) highlight.
    * An output assembly holds a single scalar value, so its highlight can only be about that value:
    * OutputVSAssemblyInfo.updateHighlight evaluates HighlightGroup.findGroup(value) ignoring the field name.
    * Forcing "value" (the exact ref HighlightDialogService builds) keeps a wiz-applied highlight identical
    * to a dialog-authored one, so it round-trips through the standard highlight dialog instead of showing a
    * field that matches no dropdown option. Unlike the chart rebind there is nothing to fail loud on — the
    * value is the only possible field — so it never leaves anything unresolved.
    */
   private void rebindOutputConditionFields(ConditionList conds, DataRef valueRef) {
      if(conds == null || valueRef == null) {
         return;
      }

      for(int i = 0; i < conds.getSize(); i++) {
         if(conds.isConditionItem(i)) {
            conds.getConditionItem(i).setAttribute((DataRef) valueRef.clone());
         }
      }
   }

   /** Comma-joined list of a ColumnSelection's attribute names, for a fail-loud error message. */
   private static String columnNames(ColumnSelection cols) {
      StringBuilder sb = new StringBuilder();

      for(int i = 0; cols != null && i < cols.getAttributeCount(); i++) {
         if(sb.length() > 0) {
            sb.append(", ");
         }

         sb.append(cols.getAttribute(i).getName());
      }

      // No bound columns yet: reads better than a bare "Available chart columns: ." for a user debugging.
      return sb.length() > 0 ? sb.toString() : "none";
   }

   /**
    * The header an aggregate condition names, composed from the formula the caller gave: an
    * AggregateRef(SALES, Average) -> "Average(SALES)". Null when the ref carries no formula.
    *
    * Composed by {@link #buildVSAggregateRefFullName}, i.e. by VSAggregateRef.getFullName — the very
    * method that produced the header this string is compared against (buildChartHighlightColumns reads
    * VSDataRef.getFullName, and a crosstab cell's available fields carry the same name). Going through it
    * rather than concatenating here means every arity a wiz condition can carry — a second column for
    * isTwoColumns, an N for hasN, both set by buildConditionItem — is spelled with the argument order,
    * separator and defaults the view already used, instead of a copy that has to be kept in step with it.
    *
    * Exists because a column can be bound MORE THAN ONCE under different aggregates — "Sum(SALES)" and
    * "Average(SALES)" side by side in the same crosstab or chart. The base name alone cannot say which of
    * them was meant, so the loose scan in findAggregatedColumn answers with whichever the view lists
    * first: an Average condition silently lands on the Sum column, and the highlight colors cells chosen
    * by a number nobody asked about.
    *
    * Answers null — no preferred name — whenever the condition does not carry enough to name a header the
    * view could have produced: no formula at all, a two-column formula with no secondary column, or an
    * N-parameter formula whose N is 0. For the latter two that means the field ends up REPORTED as
    * unresolved and the caller fails loud, because findAggregatedColumn's fallback scan compares the
    * whole parenthesised text to the base name and so cannot match "Correlation(SALES, PROFIT)" or
    * "NthLargest(SALES, 3)" either. That is the honest answer: the condition never said which of those
    * columns it meant, and an error naming the available headers is worth more than a highlight quietly
    * keyed to the wrong one.
    */
   // Package-private for unit testing (WizVsServiceHighlightRebindTest).
   static String aggregateHeaderOf(DataRef ref) {
      if(!(ref instanceof AggregateRef aggregateRef) || aggregateRef.getFormula() == null) {
         return null;
      }

      String base = ref.getName();

      if(base == null || base.isEmpty()) {
         return null;
      }

      AggregateFormula formula = aggregateRef.getFormula();
      DataRef secondary = aggregateRef.getSecondaryColumn();
      String secondaryName = secondary != null ? secondary.getName() : null;

      // A two-column formula with no secondary column names no header any view produced: getFullName
      // composes the missing half as "Correlation(SALES, null)", and nothing binds a Correlation without
      // its second column in the first place. Composing the one-argument "Correlation(SALES)" instead
      // only invents a third spelling that matches neither, so answer none.
      if(formula.isTwoColumns() && (secondaryName == null || secondaryName.isEmpty())) {
         return null;
      }

      // Same for an N-parameter formula whose N is 0. An AggregateRef stores N as a bare primitive, so 0
      // is both "the caller named none" and "the caller named zero" — and for PthPercentile the latter is
      // a real P the view can carry. Composing either reading picks a header the condition may not have
      // meant: "NthLargest(SALES, 0)" is one no view produces (VSAggregateRef's nValue defaults to "1"),
      // and substituting that 1 would spell a P=0 condition as P=1. Neither guess is safe, so answer none
      // the same way the missing secondary column above does.
      int n = aggregateRef.getN();

      if(formula.hasN() && n <= 0) {
         return null;
      }

      return buildVSAggregateRefFullName(base, formula.getFormulaName(), secondaryName, n);
   }

   /**
    * Find a view column that carries the given base column under an aggregate, e.g. "Sales" ->
    * "Sum(Sales)".
    *
    * {@code preferredFullName} — the formula-qualified header the condition itself named — is tried
    * first and is the only answer that can be trusted when the base column is bound more than once; the
    * scan below is the fallback for a condition that named no formula at all.
    */
   private DataRef findAggregatedColumn(ColumnSelection viewCols, String baseName,
                                        String preferredFullName)
   {
      if(baseName == null) {
         return null;
      }

      if(preferredFullName != null) {
         DataRef exact = viewCols.getAttribute(preferredFullName);

         if(exact != null) {
            return exact;
         }
      }

      for(int i = 0; i < viewCols.getAttributeCount(); i++) {
         DataRef ref = viewCols.getAttribute(i);
         String full = ref.getName();
         int open = full.indexOf('(');
         int close = full.lastIndexOf(')');

         if(open > 0 && close > open && full.substring(open + 1, close).equals(baseName)) {
            return ref;
         }
      }

      return null;
   }

   /** Parse a hex color string (e.g. {@code "#FF0000"}) to a {@link Color}; null/empty → null (no color).
    *  Fails loud (naming the rule field) on an unparseable value rather than silently dropping it. */
   private static Color parseColor(String hex, String where) {
      if(hex == null || hex.isEmpty()) {
         return null;
      }

      try {
         // Normalize to #RRGGBB the same way HighlightService does, so 0x / decimal forms also parse.
         return Tool.getColorFromHexString(String.format("#%06x", Integer.decode(hex)));
      }
      catch(NumberFormatException e) {
         throw new IllegalArgumentException(
            where + " is not a valid color: \"" + hex + "\". Use a hex string like \"#FF0000\".");
      }
   }

   /** Build a {@link Font} from a rule's font spec; null when no spec is given. */
   private static Font toFont(ApplyHighlightModel.FontInfo fontInfo) {
      if(fontInfo == null) {
         return null;
      }

      int style = (fontInfo.isBold() ? Font.BOLD : 0) | (fontInfo.isItalic() ? Font.ITALIC : 0);
      int size = 11;

      if(fontInfo.getFontSize() != null && !fontInfo.getFontSize().isEmpty()) {
         try {
            size = (int) Math.round(Double.parseDouble(fontInfo.getFontSize()));
         }
         catch(NumberFormatException ignore) {
         }
      }

      String family = fontInfo.getFontFamily() != null && !fontInfo.getFontFamily().isEmpty()
         ? fontInfo.getFontFamily() : "Roboto";
      return new Font(family, style, size);
   }

   /** Ensure a highlight name is present and unique within one apply (HighlightGroup keys by name). */
   private static String uniqueName(String name, Set<String> used) {
      String base = name != null && !name.isEmpty() ? name : "highlight";
      String candidate = base;
      int n = 2;

      while(!used.add(candidate)) {
         candidate = base + "_" + n++;
      }

      return candidate;
   }

   /**
    * Resolves the target assembly: the named assembly if {@code name} is provided, otherwise the sole
    * {@link ChartVSAssembly}, falling back to the sole assembly when the viewsheet holds exactly one.
    */
   VSAssembly resolveTargetAssembly(Viewsheet vs, String name) {
      if(name != null && !name.isEmpty()) {
         VSAssembly a = vs.getAssembly(name);

         if(a == null) {
            throw new IllegalArgumentException("No assembly named '" + name + "'");
         }

         return a;
      }

      VSAssembly chart = null;
      VSAssembly sole = null;
      int count = 0;
      int chartCount = 0;

      for(Assembly a : vs.getAssemblies()) {
         if(a instanceof VSAssembly va) {
            if(a instanceof ChartVSAssembly) {
               chart = va;
               chartCount++;
            }

            sole = va;
            count++;
         }
      }

      // Fail loud on ambiguity rather than silently picking an arbitrary chart.
      if(chartCount > 1) {
         throw new IllegalArgumentException(
            "Viewsheet has multiple charts; pass assemblyName to choose the target");
      }

      if(chart != null) {
         return chart;
      }

      if(count == 1) {
         return sole;
      }

      throw new IllegalArgumentException(
         "Could not resolve a single target assembly; pass assemblyName explicitly");
   }

   /**
    * Resolves the assembly to apply the comparison to: the named assembly if {@code name} is
    * provided, otherwise the primary assembly (the chart created or copied most recently, which is
    * what the caller is looking at). A primary that is not a chart is returned as is so the caller's
    * type check rejects it, rather than silently retargeting an older chart. With no primary, the sole
    * {@link ChartVSAssembly}; several charts and no primary is ambiguous and must be named.
    */
   VSAssembly resolveChartAssembly(Viewsheet vs, String name) {
      if(name != null && !name.isEmpty()) {
         VSAssembly a = vs.getAssembly(name);

         if(a == null) {
            throw new IllegalArgumentException("No assembly named '" + name + "'");
         }

         return a;
      }

      VSAssembly primary = findPrimaryAssembly(vs);

      if(primary != null) {
         return primary;
      }

      VSAssembly chart = null;
      int chartCount = 0;

      for(Assembly a : vs.getAssemblies()) {
         if(a instanceof ChartVSAssembly) {
            chart = (VSAssembly) a;
            chartCount++;
         }
      }

      if(chartCount > 1) {
         throw new IllegalArgumentException(
            "Viewsheet has multiple charts and no primary; pass assemblyName to choose the target");
      }

      if(chart == null) {
         throw new IllegalArgumentException("No chart assembly found in viewsheet");
      }

      return chart;
   }

   /**
    * Places the primary assembly without executing the sandbox.
    * Returns a {@link CreateViewsheetResult} with binding and assembly metadata but no row data.
    */
   CreateViewsheetResult createViewsheetSkipExecution(CreateVisualizationModel model, Principal user)
      throws Exception
   {
      return createViewsheetInternal(model, user, true, null);
   }

   CreateViewsheetResult createViewsheetSkipExecution(CreateVisualizationModel model, Principal user,
                                                      PostAssemblyHook hook) throws Exception
   {
      return createViewsheetInternal(model, user, true, hook);
   }

   private CreateViewsheetResult createViewsheetInternal(CreateVisualizationModel model,
                                                         Principal user,
                                                         boolean skipExecution,
                                                         PostAssemblyHook hook) throws Exception
   {
      // Action-level gate ("Visual Composer -> Data Viewsheet"): this path may create a brand-new
      // temporary viewsheet via viewsheetService.openTemporaryViewsheet below, mirroring the
      // ComposerViewsheetController.newViewsheet VIEWSHEET/ACCESS check for the UI-driven flow.
      // Checked unconditionally at the top since this method is reachable from multiple wiz
      // entry points regardless of whether a new runtime is actually created.
      if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(Catalog.getCatalog().getString(
            "composer.authorization.permissionDenied"));
      }

      String runtimeId = model.getRuntimeId();
      boolean createdRuntimeId = false;

      if(Tool.isEmptyString(runtimeId)) {
         Viewsheet.WizInfo wizInfo = new Viewsheet.WizInfo(true, null, null);
         runtimeId = viewsheetService.openTemporaryViewsheet(null, null, user, wizInfo);
         createdRuntimeId = true;
      }

      try {
         RuntimeViewsheet rvs = WizUtil.getViewsheetOrRestore(
            viewsheetService, runtimeId, model.getViewsheetIdentifier(), user);
         boolean restored = !runtimeId.equals(rvs.getID());
         runtimeId = rvs.getID();
         Viewsheet vs = getValidatedViewsheet(rvs);

         final Viewsheet targetVs;
         final VSAssembly assembly;
         // Tracks the assembly displaced from primary in the standard path; restored on rollback.
         VSAssembly previousPrimaryAssembly = null;
         // In modificationOnly (in-place filter, no copy), the assembly's prior condition, restored
         // on rollback. Not used when a copy was made (rollbackCopy below) — undoing that means
         // removing the whole copy, not restoring a condition on it.
         ConditionList previousCondition = null;
         // Only relevant for the incremental standard path (non-null when base entry may be mutated).
         AssetEntry previousBaseEntry = null;
         boolean modificationOnly = model.getConfig() == null && model.getPrimaryAssembly() == null
            && model.getConditionModel() != null;
         // Track the worksheet table name for aggregate condition handling
         String wsTableName = null;
         // Copy-then-apply (modificationOnly only): mirrors setChartFormat/setChartColors/
         // applyHighlight's rollback-on-failure bookkeeping.
         String copyNote = null;
         VSAssembly demotedOriginal = null;
         VSAssembly rollbackCopy = null;
         // Targeted replace (model.getAssemblyName(), standard path only — the modificationOnly
         // branch below reads the same field as the chart to MODIFY instead): the specific assembly
         // being swapped out, and its primary state to carry over — set only when this mode is
         // used, in which case previousPrimaryAssembly stays null (they are mutually exclusive ways
         // of tracking "what was displaced").
         VSAssembly replacedAssembly = null;
         boolean replacedWasPrimary = false;
         // Highlight rules a replace-in-place re-bind could not carry over; merged into applyWarnings
         // below, which is declared after this branch.
         List<ApplyWarning> highlightWarnings = new ArrayList<>();
         boolean carriedChartSettings = false;

         if(modificationOnly) {
            targetVs = vs;
            // An explicit assemblyName names the chart to modify; without one, fall back to the
            // primary assembly (the chart created or copied most recently), which is what every
            // caller predating this parameter relies on. A caller editing a chart OTHER than the
            // newest MUST name it — its condition was built against that chart's fields.
            VSAssembly sourceAssembly = model.getAssemblyName() != null
               ? targetVs.getAssembly(model.getAssemblyName())
               : findPrimaryAssembly(targetVs);

            if(sourceAssembly == null) {
               // The caller's reference is stale (the chart was removed or never existed): a
               // correctable request error, not a server fault.
               throw new IllegalArgumentException(model.getAssemblyName() != null
                  ? "Assembly \"" + model.getAssemblyName() + "\" not found in viewsheet for modification"
                  : "No primary assembly found in viewsheet for modification");
            }

            VSAssembly modAssembly = sourceAssembly;

            // Copy-then-apply: duplicate the source BEFORE applying the condition, so the original is
            // left untouched and the filter lands on a new, parallel copy instead. The assembly that
            // loses primary status is whichever currently holds it — not necessarily the source,
            // which may be an earlier chart the caller named explicitly — so take it from the
            // duplication result rather than assuming; rollback restores THAT assembly's flag.
            if(model.isCopy()) {
               AssemblyDuplication duplicated = duplicateAssembly(rvs, sourceAssembly);

               if(duplicated != null) {
                  demotedOriginal = duplicated.demoted();
                  rollbackCopy = duplicated.copy();
                  modAssembly = duplicated.copy();
               }
               else {
                  copyNote = "Copy requested but could not be created; filter applied in place.";
                  LOG.warn("createViewsheetInternal (modificationOnly): duplicateAssembly " +
                     "failed for {}; falling back to in-place apply.", sourceAssembly.getName());
               }
            }

            assembly = modAssembly;

            // Get the worksheet table name from the target assembly. `getTableName()` is the common
            // BindableVSAssembly accessor -- for a DataVSAssembly it is equivalent to
            // getSourceInfo().getSource() (DataVSAssembly.getTableName() derives it the same way), and
            // it ALSO resolves correctly for an OutputVSAssembly (Gauge/Text), which has no
            // getSourceInfo() at all. Broadened from DataVSAssembly alongside applyConditionModel's own
            // widening -- see that method for why an Output assembly must not be excluded here either:
            // without this, an Output assembly's previousCondition snapshot below stays null, so a
            // failed modify-only call silently could not roll its filter back.
            if(assembly instanceof DynamicBindableVSAssembly dataAsm) {
               wsTableName = dataAsm.getTableName();

               // Only relevant when mutating in place (no copy): a copy's rollback removes the whole
               // duplicate instead, so there is no prior condition on IT to snapshot.
               if(rollbackCopy == null) {
                  // Apply the filter to the EXISTING primary assembly in place — keep its name and
                  // identity. Copying to a unique "<name>_1" assembly (the old, unconditional
                  // behavior) broke save_viewsheet: save loads the persisted viewsheet and looks the
                  // assembly up by name, so it never found the renamed copy, and every filter call
                  // churned a new assembly. Snapshot the existing condition so a failure can roll
                  // back the in-place change.
                  previousCondition = dataAsm.getPreConditionList() != null
                     ? dataAsm.getPreConditionList().clone() : null;
               }
            }
         }
         else {
            SourceContext ctx = resolveSourceContext(model, user);
            wsTableName = ctx.primaryAssemblyName();

            // Incremental mode: reuse the existing viewsheet when runtimeId was supplied.
            if(createdRuntimeId) {
               targetVs = new Viewsheet(ctx.sourceWs());
               targetVs.syncWizData(vs);
            }
            else {
               targetVs = vs;
            }

            // Snapshot before any mutation so we can restore on failure.
            previousBaseEntry = targetVs.getBaseEntry();

            if(!createdRuntimeId && !ctx.sourceWs().equals(previousBaseEntry)) {
               targetVs.setBaseEntry(ctx.sourceWs());
            }

            // In this (standard) path the named assembly is the chart this call is ABOUT — the one it
            // builds from and, unless copy says otherwise, replaces. The modificationOnly branch above
            // reads the same field as the chart to modify.
            String targetAssemblyName = model.getAssemblyName();
            boolean syncMode = model.isSyncConfigs();
            VSAssembly existingTarget = null;

            if(!Tool.isEmptyString(targetAssemblyName)) {
               Assembly found = targetVs.getAssembly(targetAssemblyName);

               if(found == null) {
                  throw new IllegalArgumentException("Assembly not found: " + targetAssemblyName);
               }

               if(!(found instanceof VSAssembly foundVs)) {
                  throw new IllegalArgumentException(
                     "Assembly \"" + targetAssemblyName + "\" is not a supported type: " + found.getClass().getName());
               }

               existingTarget = foundVs;
            }

            boolean replaceInPlace = replaceInPlace(existingTarget, syncMode, model.isCopy());
            // A copy MUST take a fresh name: reusing the target's would have addAssembly overwrite it by
            // name below, destroying the very card copy exists to preserve.
            String assemblyName = replaceInPlace
               ? targetAssemblyName : uniqueAssemblyName(targetVs, ctx.title());

            if(model.getPrimaryAssembly() != null) {
               assembly = rebindAssembly(targetVs, assemblyName, model.getPrimaryAssembly());

               if(assembly == null) {
                  throw new IllegalArgumentException("Unsupported primary assembly type: "
                                                        + model.getPrimaryAssembly().getClass().getName());
               }
            }
            else {
               assembly = createAssembly(targetVs, model.getVisualizationType(), assemblyName,
                                         ctx.config(), ctx.primaryAssemblyName());

               if(assembly == null) {
                  throw new IllegalArgumentException("Unsupported visualization type: " + model.getVisualizationType());
               }
            }

            if(replaceInPlace) {
               // Targeted replace: swap in the new assembly under the SAME name, carrying over the
               // old one's exact primary state — no other assembly is touched either way.
               replacedAssembly = existingTarget;
               replacedWasPrimary = existingTarget.isPrimary();
               targetVs.removeAssembly(targetAssemblyName);
               targetVs.addAssembly(assembly);
               assembly.setPrimary(replacedWasPrimary);
            }
            else {
               // Clear old primary before adding the new assembly; capture it for rollback.
               Assembly[] existingAssemblies = targetVs.getAssemblies();

               if(existingAssemblies != null) {
                  for(Assembly a : existingAssemblies) {
                     if(a instanceof VSAssembly va && va.isPrimary()) {
                        previousPrimaryAssembly = va;
                        va.setPrimary(false);
                     }
                  }
               }

               targetVs.addAssembly(assembly);
               assembly.setPrimary(true);
            }

            // Re-binding a chart on an ALREADY-EXECUTED runtime (createdRuntimeId == false) carries a
            // real staleness trap: rebindAssembly clones the replaced assembly's VSAssemblyInfo,
            // including its cached RUNTIME chart refs (getRTYFields()/getRTXFields() prefer that
            // non-empty runtime cache over the fresh design-time fields we just applied). A measure's
            // secondaryY (or any other attribute-only rebind) landing on the new DESIGN ref is then
            // silently ignored by the graph generator, which reads the stale RUNTIME ref instead — the
            // chart renders as if nothing changed. Clear the runtime ref caches (forcing the next
            // execution to resolve fresh ones from the new design binding) and drop the sandbox's
            // cached graph so that re-resolution actually happens. Second, previously-undiscovered
            // instance of the "wiz in-place chart mutation staleness" class of bug (community #3907).
            if(!createdRuntimeId && assembly instanceof ChartVSAssembly chartAssembly) {
               VSChartInfo cinfo = chartAssembly.getVSChartInfo();

               if(cinfo != null) {
                  cinfo.setRTXFields(new ChartRef[0]);
                  cinfo.setRTYFields(new ChartRef[0]);
               }

               rvs.getViewsheetSandbox().ifPresent(sandbox -> sandbox.clearGraph(assembly.getName()));
            }

            // Sync pre-condition from the chart being switched away from to the new one when the caller
            // is performing a visualization type change (e.g. table → chart), or whenever the re-bind
            // REPLACES the named chart in place (see carryCondition).
            VSAssembly displacedForCondition = resolveConditionSource(
               syncMode, existingTarget, replacedAssembly, previousPrimaryAssembly);

            if(carryCondition(model.isKeepCondition(), replaceInPlace) &&
               displacedForCondition instanceof DynamicBindableVSAssembly oldDataAsm &&
               assembly instanceof DynamicBindableVSAssembly newDataAsm)
            {
               ConditionList cond = oldDataAsm.getPreConditionList();

               if(cond != null) {
                  newDataAsm.setPreConditionList(cond.clone());
               }
            }

            // A replace-in-place re-bind is the same chart bound differently, so its highlight rules go
            // with it where they still mean the same thing (see HighlightTypeCarry.carryOnReplace); the
            // new assembly is built from the recommender's temp chart and holds none. The carry is
            // best-effort: a failure here must not fail the re-bind, but it is reported, not swallowed.
            // Not on the skipExecution path: changeType carries the highlight itself after it executes
            // (syncHighlightOnTypeChange), and this strict carry would warn about rules that carry keeps.
            if(replaceInPlace && replacedAssembly != null && !skipExecution) {
               try {
                  highlightWarnings.addAll(
                     HighlightTypeCarry.carryOnReplace(replacedAssembly, assembly, this));
               }
               catch(RuntimeException e) {
                  LOG.warn("Highlight carry failed on replace-in-place of {}", targetAssemblyName, e);
                  highlightWarnings.add(new ApplyWarning(
                     "highlight", "The chart's highlight rules could not be kept by the re-bind."));
               }
            }

            // The chart title, axis titles, date comparison and static colours (Bugs #83842, #83841,
            // #83831, #83899) are not on the recommender's temp chart either, and unlike the highlight
            // nothing else restores them: changeType (skipExecution) never does, so this carry runs on
            // that path too. It reads design-time state only, so it needs no execution.
            if(replaceInPlace && replacedAssembly != null) {
               try {
                  highlightWarnings.addAll(
                     ChartSettingsCarry.carryOnReplace(replacedAssembly, assembly, targetVs));
                  carriedChartSettings = true;
               }
               catch(RuntimeException e) {
                  LOG.warn("Chart settings carry failed on replace-in-place of {}", targetAssemblyName, e);
                  highlightWarnings.add(new ApplyWarning(
                     "chartSettings",
                     "The chart's title, axis titles, date comparison or colours could not be kept by " +
                        "the re-bind."));
               }
            }

            // On a rebuild (syncConfigs), carry the source chart's configs (highlight/format/condition/
            // etc.) onto the freshly-bound assembly. syncSource is the chart being refined (named via
            // model.getAssemblyName()), falling back to the displaced assembly. Reuses the wizard's
            // per-type sync, bypassing its table-name gate (the rebuild renamed the source table).
            //
            // NOTE: syncMode reaches here only on the createViewsheet (skipExecution=false) path — it is
            // set from the /viewsheet/autoBinding request (autoBinding() -> autoBindingInternal(.., false)),
            // never from the changeType skipExecution=true path. So the skipExecution-only displaced-primary
            // removal below (see "remove the displaced primary before persisting") never runs together with a
            // sync, and cannot orphan existingTarget or delete the wrong primary. If a future caller ever sets
            // syncConfigs on a skipExecution path, revisit that interaction.
            VSAssembly syncSource = resolveSyncSource(syncMode, existingTarget, replacedAssembly, previousPrimaryAssembly);

            if(syncSource != null && syncInfoHandler != null) {
               // syncChart copies primary from the (demoted) source, so re-assert the new assembly as
               // primary afterward to keep this branch's addAssembly+setPrimary(true) invariant.
               syncInfoHandler.syncConfigs(null, syncSource, assembly);
               assembly.setPrimary(true);
            }
         }

         // Always call setViewsheet so the sandbox picks up the updated viewsheet object.
         Viewsheet previousVs = rvs.getViewsheet();
         rvs.setViewsheet(targetVs);

         // Check if aggregate conditions exist - if so, push everything to worksheet
         VisualizationConditionModel conditionModel = model.getConditionModel();
         boolean hasAggregateConditions = conditionModel != null && conditionModel.hasAggregateConditions();

         // Collect binding for result
         CreateViewsheetResult.FlatBinding binding = collectFlatBinding(assembly);

         // This request's field settings (top-N, sort, date level, formula), captured before the
         // mutations below can rewrite them. Recorded onto the wizard temp chart at the end of the try,
         // once everything has succeeded — the temp chart is the only place those settings survive a
         // later rebuild-from-recommendation (see BindingFieldSettings).
         DataRef[] fieldSettings = BindingFieldSettings.snapshot(assembly);

         AssetEntry wsEntry = null;
         Worksheet originWs = null;
         boolean wsModified = false;
         boolean removedPreviousPrimary = false;
         // Options this request asked for that end up not taking effect (a filter condition that would
         // not build, a field that is not in the data, an unrecognized aggregation). Declared out here
         // because the three places that fill it — the pre-aggregation push, the worksheet condition
         // write and the VS-assembly condition write — are mutually exclusive branches below, and only
         // one shared collector keeps the response's shape independent of which branch ran.
         List<ApplyWarning> applyWarnings = new ArrayList<>(highlightWarnings);

         try {
            // All mutations happen inside this try so the catch can roll back everything
            if(hasAggregateConditions && wsTableName != null && binding != null) {
               wsEntry = targetVs.getBaseEntry();
               Worksheet ws = (Worksheet) engine.getSheet(wsEntry, user, false, AssetContent.ALL);
               wsTableName = VSUtil.stripOuter(wsTableName);
               Assembly wsAssembly = ws != null ? ws.getAssembly(wsTableName) : null;

               if(wsAssembly instanceof AbstractTableAssembly tableAsm) {
                  // Clone original worksheet for rollback before any modifications
                  originWs = (Worksheet) ws.clone();

                  // Push aggregation and conditions to worksheet
                  PreAggregationMapping preAggMapping = pushAggregationToWorksheet(
                     binding, conditionModel, tableAsm, applyWarnings,
                     rvs.getViewsheetSandbox().orElse(null), VSAQuery::evaluateConditionExpression);

                  if(wsEntry != null) {
                     engine.setSheet(wsEntry, ws, user, true);
                     wsModified = true;
                     refreshOtherRuntimes(wsEntry, user, rvs, applyWarnings);
                  }

                  // Update VS assembly to use pre-aggregated columns
                  updateVsBindingForPreAggregation(assembly, preAggMapping);

                  // Re-collect binding after updating for pre-aggregation
                  binding = collectFlatBinding(assembly);
               }
               else {
                  // Fallback to original path if worksheet table not found
                  LOG.warn("Aggregate conditions specified but worksheet table '{}' not found; " +
                              "aggregate conditions will be ignored", wsTableName);
                  applyConditionModel(assembly, conditionModel, applyWarnings,
                     rvs.getViewsheetSandbox().orElse(null));
               }
            }
            else {
               // Original path: apply base conditions to VS assembly
               applyConditionModel(assembly, conditionModel, applyWarnings,
                     rvs.getViewsheetSandbox().orElse(null));
            }

            // In incremental mode, GenerateWsService may have added new WS assemblies. Reload
            // inside try so any failure triggers the same rollback as an execution failure.
            if(wsModified || !createdRuntimeId && !modificationOnly) {
               targetVs.reloadBaseWorksheet(engine, user);
               // The runtime sandbox keeps state keyed by worksheet table name (default column
               // selection, ...) from the previous execution; a table replaced in place under the
               // same name would otherwise keep serving its old columns to this re-bind.
               rvs.getViewsheetSandbox().ifPresent(ViewsheetSandbox::resetRuntime);
            }

            if(hook != null) {
               hook.apply(rvs, assembly);
            }

            // Materialize any auto-binned "Range@<measure>" histogram dimension into a real range calc
            // field on the output viewsheet, so a SAVED chart reopens. Range@ is a wizard-only shorthand
            // (the wizard executor strips it and bins the base column at preview time); a saved viewsheet
            // executes the normal path and would fail with ColumnNotFoundException: Range@<col>. This is
            // done here — not in the wizard recommender — because the create/save path rebuilds the chart
            // on a fresh output viewsheet that has no VSTemporaryInfo, so bins are computed from the
            // chart's SourceInfo. rvs.getViewsheet() == targetVs here (set above), so the calc field lands
            // on the viewsheet that save_viewsheet persists. Runs before execution so the chart executes
            // (and saves) against the materialized binding.
            if(assembly instanceof ChartVSAssembly rangeChart && rangeChart.getVSChartInfo() != null
               && rangeChart.getSourceInfo() != null)
            {
               SourceInfo rangeSrc = rangeChart.getSourceInfo();
               ChartRef[] rangeRefs = rangeChart.getVSChartInfo().getBindingRefs(false);

               if(rangeRefs != null) {
                  for(ChartRef cr : rangeRefs) {
                     if(cr instanceof VSDimensionRef vdim && vdim.getGroupColumnValue() != null
                        && vdim.getGroupColumnValue().startsWith("Range@"))
                     {
                        WizardRecommenderUtil.createRangeDimension(
                           vdim, rvs, rangeChart.getVSChartInfo().getAggregateInfo(), rangeSrc, rangeSrc.getSource());

                        // A Range@ binding is a histogram: the binned bars represent a continuous
                        // distribution, so they must read as one contiguous band, not discrete
                        // category bars. The full-band width is set on the size frame in
                        // HistogramChartFilter; here we also drop the rounded corners (default 0.3)
                        // and the bar border so adjacent bins butt cleanly together.
                        ChartDescriptor cdesc = rangeChart.getChartDescriptor();

                        if(cdesc != null && cdesc.getPlotDescriptor() != null) {
                           PlotDescriptor plot = cdesc.getPlotDescriptor();
                           plot.setBarCornerRadius(0);
                           plot.setBorderColor(null);
                        }
                     }
                  }
               }
            }

            // Title crosstab assemblies with a binding-derived heading instead of StyleBI's
            // bland default "Table". The plugin recommender path (create_viewsheet) doesn't run the
            // interactive wizard's title logic (VSWizardBindingHandler), so derive it here on the
            // finalized assembly — design headers if present, else the runtime headers. Plain detail
            // tables are left untitled: their columns already ARE the content shown in the header
            // row, so joining every column name into one line is redundant, not helpful.
            if(assembly instanceof CrosstabVSAssembly ctAssembly
               && ctAssembly.getVSCrosstabInfo() != null)
            {
               VSCrosstabInfo ci = ctAssembly.getVSCrosstabInfo();
               String gridTitle = buildGridTitle(
                  ci.getDesignAggregates(), ci.getDesignColHeaders(), ci.getDesignRowHeaders());

               if(gridTitle == null) {
                  gridTitle = buildGridTitle(
                     ci.getRuntimeAggregates(), ci.getRuntimeColHeaders(), ci.getRuntimeRowHeaders());
               }

               applyGridTitle(ctAssembly, gridTitle);
            }
            else if(assembly instanceof ChartVSAssembly titleChart
               && titleChart.getVSChartInfo() != null)
            {
               // Charts default to the generic "Chart" title (ChartVSAssemblyInfo's
               // new TitleInfo("Chart")); replace it with a binding-derived one, e.g.
               // "Sum(amount) by sales_stage". applyGridTitle only sets the value (not visibility),
               // so a chart whose title isn't shown is unaffected. Gather refs the same way
               // collectChartFlatBinding does — x/y/group PLUS aesthetics — because for some types
               // (e.g. treemap) the measure lives on the size aesthetic, not in getBindingRefs.
               applyGridTitle(titleChart, deriveChartTitle(titleChart));
            }

            CreateViewsheetResult result;

            if(skipExecution) {
               result = new CreateViewsheetResult();
            }
            else {
               int sampleMaxRows = model.getSampleMaxRows() != null ? model.getSampleMaxRows() : 0;
               result = executeAndExtract(rvs, assembly, sampleMaxRows);

               if(carriedChartSettings) {
                  applyWarnings.addAll(ChartSettingsCarry.verifyDateComparison(assembly));
               }

               boolean metadataMode = rvs.getViewsheet().getViewsheetInfo().isMetadata();
               result.setHasData(computeHasData(metadataMode, result));
            }

            result.setBinding(binding);
            // After the last change to the assembly (conditions, pre-aggregation rebind, hook, title)
            // and outside executeAndExtract. Best-effort: it never throws, so it cannot trigger the
            // rollback below. Also serves autoBinding and changeType's fast path, which come through here.
            fillAssemblyState(rvs, assembly, user, result);
            result.setAssemblyName(assembly.getName());

            if(createdRuntimeId || restored) {
               result.setRuntimeId(runtimeId);
            }

            if(assembly instanceof TitledVSAssembly titledVSAssembly) {
               result.setTitle(titledVSAssembly.getTitle());
            }

            // For skipExecution (changeType): remove the displaced primary before persisting
            // so the stored viewsheet contains only the new assembly — unless the caller asked to
            // keep it (model.isCopy(): agent/MCP-driven type change appends a second chart instead
            // of replacing the original). The demotion above (setPrimary(false)) always happens
            // regardless of copy; this only controls whether it is also deleted.
            if(skipExecution && previousPrimaryAssembly != null && !createdRuntimeId && !model.isCopy()) {
               targetVs.removeAssembly(previousPrimaryAssembly.getName());
               removedPreviousPrimary = true;
            }

            String identifierToUse = model.getViewsheetIdentifier();
            result.setViewsheetIdentifier(persistViewsheet(targetVs, identifierToUse, user));

            // Every mutation has succeeded and been persisted by this point, so the temp chart is only
            // ever written for a request that actually landed — a rolled-back create leaves it alone.
            // Recorded from the snapshot taken before the pre-aggregation push above, which rewrites
            // exactly these values (a pushed measure's formula becomes NONE and a bucketed dimension's
            // level is cleared): the temp chart must hold what the user asked for, not the pushed form.
            recordFieldSettingsOnTempChart(model.getAutoBindingRuntimeId(), fieldSettings,
                                           assembly == null ? null : assembly.getName(), user);

            if(copyNote != null) {
               result.setNote(copyNote);
            }

            // Attached only on the success return: a request that rolls back applied nothing, so its
            // partial-application warnings would describe a chart that does not exist. Kept off `note`,
            // which means "your original chart was modified in place" and nothing else.
            if(!applyWarnings.isEmpty()) {
               result.setWarnings(applyWarnings);
            }

            return result;
         }
         catch(Exception e) {
            // Rollback: restore the previous viewsheet state.
            rvs.setViewsheet(previousVs);

            // Rollback worksheet if it was modified
            if(wsModified && originWs != null && wsEntry != null) {
               try {
                  engine.setSheet(wsEntry, originWs, user, true);
                  refreshOtherRuntimes(wsEntry, user, rvs, new ArrayList<>());
               }
               catch(Exception rollbackEx) {
                  LOG.warn("Failed to rollback worksheet during error recovery: {}",
                           rollbackEx.getMessage());
               }
            }

            if(!createdRuntimeId) {
               if(modificationOnly) {
                  if(rollbackCopy != null) {
                     // A copy was made for this call; undo it — remove the duplicate and restore the
                     // demoted assembly as primary. Neither the source nor the demoted assembly had
                     // its condition touched, so there is nothing to restore on them (mirrors
                     // setChartFormat/setChartColors/applyHighlight's identical copy rollback).
                     // demotedOriginal is null only if the viewsheet had no primary to begin with, in
                     // which case there is nothing to restore.
                     previousVs.removeAssembly(rollbackCopy.getName());

                     if(demotedOriginal != null) {
                        demotedOriginal.setPrimary(true);
                     }
                  }
                  else if(assembly instanceof DynamicBindableVSAssembly dataAsm) {
                     // No copy — assembly IS the original, mutated in place; restore its prior
                     // condition rather than removing it (it was mutated, not added, this call).
                     // Broadened alongside the snapshot above and applyConditionModel's own widening —
                     // an Output assembly (Gauge/Text) can now reach this rollback too.
                     dataAsm.setPreConditionList(previousCondition);
                  }
               }
               else {
                  // In incremental mode targetVs == previousVs; remove the new assembly and
                  // restore any displaced primary to leave the viewsheet in its pre-call state.
                  previousVs.removeAssembly(assembly.getName());

                  if(previousPrimaryAssembly != null) {
                     previousPrimaryAssembly.setPrimary(true);

                     // Re-add the old primary if it was removed by the skipExecution path.
                     if(removedPreviousPrimary) {
                        previousVs.addAssembly(previousPrimaryAssembly);
                     }
                  }
                  else if(replacedAssembly != null) {
                     // Targeted replace: the original was removed unconditionally (before this try
                     // block even started, unlike previousPrimaryAssembly's conditional removal
                     // below) — re-add it under its own name with its original primary state.
                     previousVs.addAssembly(replacedAssembly);
                     replacedAssembly.setPrimary(replacedWasPrimary);
                  }

                  previousVs.setBaseEntry(previousBaseEntry);
               }
            }

            throw e;
         }
      }
      catch(Exception e) {
         if(createdRuntimeId) {
            try {
               viewsheetService.closeViewsheet(runtimeId, user);
            }
            catch(Exception ex) {
               LOG.warn("Failed to close temporary viewsheet [{}] during error cleanup: {}", runtimeId, ex.getMessage());
            }
         }

         throw e;
      }
   }

   /**
    * Validates the binding configuration by opening a temporary viewsheet, creating the assembly,
    * and executing the sandbox — without persisting anything.  Throws on any configuration or
    * execution error; returns normally when the binding is valid.  The temporary runtime
    * viewsheet is closed immediately after validation completes.
    *
    * @param model the visualization model ({@code runtimeId} is ignored; a fresh viewsheet is
    *              always used)
    * @param user  the current user
    */
   public void validateBinding(CreateVisualizationModel model, Principal user) throws Exception {
      // Action-level gate ("Visual Composer -> Data Viewsheet"): opens and executes a temporary
      // viewsheet, so require the composer action right before doing any work. Mirrors createViewsheet.
      if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(Catalog.getCatalog().getString(
            "composer.authorization.permissionDenied"));
      }

      String runtimeId = buildAndExecuteFresh(model, user);

      try {
         viewsheetService.closeViewsheet(runtimeId, user);
      }
      catch(Exception ex) {
         LOG.warn("Failed to close temporary viewsheet [{}] after binding validation: {}", runtimeId, ex.getMessage());
      }
   }

   /**
    * Opens a fresh temporary runtime viewsheet, creates the assembly described by {@code model},
    * and executes the sandbox view.  On failure the temporary viewsheet is closed automatically;
    * on success the caller is responsible for closing it.
    *
    * @return the {@code runtimeId} of the temporary viewsheet
    */
   private String buildAndExecuteFresh(CreateVisualizationModel model, Principal user)
      throws Exception
   {
      Viewsheet.WizInfo wizInfo = new Viewsheet.WizInfo(true, null, null);
      String runtimeId = viewsheetService.openTemporaryViewsheet(null, null, user, wizInfo);

      try {
         RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, user);
         // WizInfo is set explicitly above via openTemporaryViewsheet; getValidatedViewsheet will always pass.
         Viewsheet vs = getValidatedViewsheet(rvs);
         SourceContext ctx = resolveSourceContext(model, user);

         Viewsheet targetVs = new Viewsheet(ctx.sourceWs());
         targetVs.syncWizData(vs);

         VSAssembly assembly = createAssembly(targetVs, model.getVisualizationType(), ctx.title(),
                                              ctx.config(), ctx.primaryAssemblyName());

         if(assembly == null) {
            throw new IllegalArgumentException("Unsupported visualization type: " + model.getVisualizationType());
         }

         // Clear old primary before adding the new assembly.
         Assembly[] existingAssemblies = targetVs.getAssemblies();

         if(existingAssemblies != null) {
            for(Assembly a : existingAssemblies) {
               if(a instanceof VSAssembly va && va.isPrimary()) {
                  va.setPrimary(false);
               }
            }
         }

         targetVs.addAssembly(assembly);
         assembly.setPrimary(true);
         rvs.setViewsheet(targetVs);

         // Execute to validate; result is not needed.
         executeAndExtract(rvs, assembly, model.getSampleMaxRows() != null ? model.getSampleMaxRows() : 0);

         return runtimeId;
      }
      catch(Exception e) {
         try {
            viewsheetService.closeViewsheet(runtimeId, user);
         }
         catch(Exception ex) {
            LOG.warn("Failed to close temporary viewsheet [{}] during error cleanup: {}", runtimeId, ex.getMessage());
         }

         throw e;
      }
   }

   /**
    * Validates the given {@link RuntimeViewsheet} and returns its {@link Viewsheet}.
    * Throws if the RVS is null, its viewsheet is missing, or WizInfo is not configured.
    */
   Viewsheet getValidatedViewsheet(RuntimeViewsheet rvs) {
      if(rvs == null) {
         throw new IllegalStateException("Runtime Viewsheet not found");
      }

      Viewsheet vs = rvs.getViewsheet();

      if(vs == null) {
         throw new IllegalArgumentException("Runtime Viewsheet does not contain a Viewsheet object");
      }

      if(vs.getWizInfo() == null) {
         throw new IllegalArgumentException("Runtime Viewsheet does not have WizInfo configured");
      }

      if(!vs.getWizInfo().isWizVisualization()) {
         throw new IllegalArgumentException("Runtime Viewsheet is not configured as a Wiz visualization");
      }

      return vs;
   }

   /**
    * Parses the visualization config, resolves the source worksheet, and returns a
    * {@link SourceContext} containing the config, source {@link AssetEntry}, title, and primary
    * assembly name.  Throws on missing or invalid configuration.
    */
   private SourceContext resolveSourceContext(CreateVisualizationModel model, Principal user)
      throws Exception
   {
      VisualizationConfig config = model.getConfig();

      if(config == null || config.getData() == null || config.getData().getSource() == null) {
         throw new IllegalArgumentException("Invalid configuration, missing source");
      }

      String title = config.getTitle() != null && !config.getTitle().isEmpty()
         ? config.getTitle()
         : "vs_" + System.currentTimeMillis();
      // config.getData().getSource() is the worksheet's full asset IDENTIFIER, not a bare path —
      // parse it with createAssetEntry, else getSheet returns null ("Cannot find worksheet").
      AssetEntry sourceWs = AssetEntry.createAssetEntry(config.getData().getSource());
      AbstractSheet sheet = engine.getSheet(sourceWs, user, true, AssetContent.ALL);

      if(!(sheet instanceof Worksheet worksheet)) {
         throw new IllegalStateException("Cannot find worksheet");
      }

      String tableName = resolveSourceTableName(worksheet, config.getData().getTable());
      return new SourceContext(config, sourceWs, tableName, title);
   }

   /**
    * Returns the worksheet table the chart binds to: {@code requestedTable} when the caller named
    * one, else the worksheet's primary assembly. A named table that is not in the worksheet is an
    * error rather than a silent fall back to the primary table, which would move the chart onto
    * other data.
    */
   static String resolveSourceTableName(Worksheet worksheet, String requestedTable) {
      if(requestedTable != null && !requestedTable.isEmpty()) {
         if(!(worksheet.getAssembly(requestedTable) instanceof TableAssembly)) {
            throw new IllegalArgumentException(
               "Worksheet table not found: config.data.table '" + requestedTable + "'");
         }

         return requestedTable;
      }

      WSAssembly primaryAssembly = worksheet.getPrimaryAssembly();

      if(primaryAssembly == null) {
         throw new IllegalStateException("Worksheet has no primary assembly");
      }

      return primaryAssembly.getName();
   }

   /**
    * Executes the sandbox view for {@code assembly} and extracts the result data.
    * Dispatches to the appropriate extract method based on assembly type.
    *
    * <p>Package-private (not private) so tests can stub it out via a Mockito spy — it drives the real
    * ViewsheetSandbox, which is expensive to set up faithfully in a unit test.
    *
    * <p><b>This is not a read.</b> It cancels every in-flight query on the runtime's sandbox
    * ({@code cancelAllQueries} is per-box, not per-assembly), writes the row cap onto the shared base
    * worksheet, drops this assembly's cached data and graph, and then executes the view. Callers that
    * run inside the turn which owns the runtime pay nothing for that; a caller that can fire while the
    * browser is rendering the same viewsheet can cancel an unrelated chart's render.
    */
   CreateViewsheetResult executeAndExtract(RuntimeViewsheet rvs, VSAssembly assembly,
                                           int sampleMaxRows)
      throws Exception
   {
      Optional<ViewsheetSandbox> viewsheetSandbox = rvs.getViewsheetSandbox();

      if(viewsheetSandbox.isEmpty()) {
         throw new IllegalStateException("ViewsheetSandbox is empty");
      }

      ViewsheetSandbox box = viewsheetSandbox.get();

      // #75456: cancel + data-mode. Truly abort any in-flight query left over from a prior render
      // (e.g. a slow full-data query the user is superseding by toggling to sampled) at the source
      // — cancelAllQueries() -> QueryManager.cancel() -> Statement.cancel() — rather than leaving it
      // running. Then apply the requested row cap to the source worksheet so the (re)render
      // aggregates the chosen amount of data, dropping cached results so the new cap is honored.
      // sampleMaxRows <= 0 = full data (the default and the agent path).
      box.cancelAllQueries();
      var bws = rvs.getViewsheet() != null ? rvs.getViewsheet().getBaseWorksheet() : null;

      if(bws != null) {
         // #75989: per-assembly rather than worksheet-wide. A worksheet-wide cap also truncated the
         // few-row lookup wiz injects to label an FK, destroying the INNER join's matches — a cap of 8
         // returned 0 rows from a 984-row table. applySampledPreviewCap also clears a previous render's
         // cap when sampleMaxRows <= 0, which is what the full-data path relies on.
         WizUtil.applySampledPreviewCap(bws, sampleMaxRows);

         try {
            box.resetDataMap(assembly.getName());
            box.clearGraph(assembly.getName());
         }
         catch(Exception ignore) {
         }
      }

      box.executeView(assembly.getName(), true);

      if(assembly instanceof ChartVSAssembly) {
         return extractChartData(rvs, assembly.getName());
      }
      else if(assembly instanceof TableVSAssembly || assembly instanceof CrosstabVSAssembly) {
         return extractTableLensData(rvs, assembly.getName());
      }
      else if(assembly instanceof OutputVSAssembly) {
         return extractOutputAssemblyData(rvs, assembly.getName());
      }
      else {
         return new CreateViewsheetResult();
      }
   }

   /**
    * Executes the sandbox for an existing assembly and returns headers/rows/hasData.
    * Called after {@code createViewsheetSkipExecution} to lazily populate row data
    * (e.g. for data insight generation on a type switch).
    *
    * <p>Public because it is also the whole of {@code POST /api/wiz/viewsheet/assembly-data}: a
    * caller answering a question about a chart built earlier in a conversation needs that chart's
    * own rows, and this reads exactly them — addressed by the same (runtimeId, assemblyName) pair
    * the browser embed renders with, at whatever row cap that chart is already showing. There is
    * deliberately no parameter to widen that cap; see AssemblyDataRequest.
    *
    * <p>Returns a whole {@link CreateViewsheetResult}, of which the endpoint's documented contract is
    * {@code headers} + {@code rows} + {@code binding}; {@code hasData} and the {@code truncated} /
    * {@code sampled} / {@code sampleMaxRows} trio describe the same read and are meaningful to a
    * caller deciding whether the rows are the whole population.
    *
    * <p><b>Not a pure read</b> — see {@link #executeAndExtract}: it re-executes the view and
    * invalidates this assembly's cached render.
    *
    * <p>An expired runtime or a missing assembly both come back as an EMPTY result rather than an
    * error, because both mean "nothing to answer from" rather than "this chart is empty", and the
    * caller degrades on an empty result instead of retrying.
    */
   public CreateViewsheetResult fetchAssemblyData(String runtimeId, String assemblyName,
                                                  Principal user) throws Exception
   {
      // Action-level gate ("Visual Composer -> Data Viewsheet"), the same one every other
      // endpoint-backed method in the wiz services applies — including the read-only
      // getChartAestheticModel. Without it, the one endpoint that returns raw ROW DATA would be the
      // only ungated one. A no-op for the internal callers in WizAutoBindingService, which have all
      // passed this identical check before reaching here.
      if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(Catalog.getCatalog().getString(
            "composer.authorization.permissionDenied"));
      }

      if(runtimeId == null || runtimeId.isEmpty() || assemblyName == null || assemblyName.isEmpty()) {
         throw new IllegalArgumentException("runtimeId and assemblyName are required");
      }

      RuntimeViewsheet rvs;

      try {
         rvs = viewsheetService.getViewsheet(runtimeId, user);
      }
      catch(ExpiredSheetException e) {
         // A reaped runtime is the ORDINARY case here, not a failure: the chart is equally
         // unavailable to the user at that point, so "no data to answer from" is the accurate
         // outcome. getSheet THROWS for an id it no longer holds rather than returning null, so
         // catching this — not a null check — is what makes that the actual behaviour. Left uncaught
         // it reached the controller's generic handler as a 500 with an ERROR-level stack trace, for
         // the single most routine condition on this path, burying the failures that do matter.
         //
         // Deliberately NOT catch(Exception): a genuine fault must still surface. Only expiry is
         // expected, and only expiry is answered with silence.
         LOG.debug("Runtime viewsheet [{}] has expired; no data for assembly [{}]",
                   runtimeId, assemblyName);
         return new CreateViewsheetResult();
      }

      Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(assemblyName);

      if(assembly == null) {
         return new CreateViewsheetResult();
      }

      // #75456: preserve the current data-mode on this lazy re-fetch path — pass the design-max
      // already set on the source worksheet (no-op for full; keeps sampled mode sampled).
      var fetchWs = vs.getBaseWorksheet();
      // #75989: read the cap back from the assemblies, not designMaxRows — the cap is applied per
      // assembly now, so reading designMaxRows here would silently promote a sampled render to full data.
      int curMax = WizUtil.sampledPreviewCap(fetchWs);
      CreateViewsheetResult result = executeAndExtract(rvs, assembly, curMax);

      // One decision about nullability, not two: this used to guard setBinding and then dereference
      // the same variable unguarded on the very next line, so the guard protected nothing.
      if(result == null) {
         return new CreateViewsheetResult();
      }

      // Order matters: executeAndExtract runs executeView above, which populates the
      // chart's RT refs. collectFlatBinding prefers RT refs, so it must come after.
      result.setBinding(collectFlatBinding(assembly));
      result.setHasData(computeHasData(vs.getViewsheetInfo().isMetadata(), result));
      return result;
   }

   private static boolean computeHasData(boolean metadataMode, CreateViewsheetResult result) {
      return !metadataMode && result.getRows() != null && !result.getRows().isEmpty();
   }

   private record SourceContext(VisualizationConfig config, AssetEntry sourceWs,
                                String primaryAssemblyName, String title)
   {
   }

   /**
    * Returns {@code name} if no assembly with that name exists in {@code vs}; otherwise
    * appends {@code _1}, {@code _2}, … until a free slot is found.
    */
   private String uniqueAssemblyName(Viewsheet vs, String name) {
      if(vs.getAssembly(name) == null) {
         return name;
      }

      int i = 1;

      while(vs.getAssembly(name + "_" + i) != null) {
         i++;
      }

      return name + "_" + i;
   }

   /**
    * Duplicates {@code source} within {@code rvs}'s viewsheet under a unique name and promotes the
    * copy to primary, demoting (never deleting) the previous primary assembly — mirrors the same
    * rebind sequence the standard create() path uses (uniqueAssemblyName + rebindAssembly + demote/
    * promote). {@code source} MUST already be the primary assembly of {@code rvs}'s viewsheet; this
    * is the copy-then-apply entry point for setChartFormat/setChartColors (request.isCopy()) so the
    * original chart is left untouched while the requested format/color change lands on a new,
    * parallel copy. Returns null if {@code source}'s type has no registered rebind factory
    * (ASSEMBLY_FACTORIES) — the caller should fall back to applying in place.
    */
   public VSAssembly duplicatePrimaryAssembly(RuntimeViewsheet rvs, VSAssembly source) {
      // Enforce the documented precondition rather than trust the caller: setChartFormat/setChartColors
      // resolve `source` purely by the client-supplied assemblyName, with no guarantee it is still the
      // current primary (e.g. a stale name from a prior turn, after an earlier copy=true call already
      // promoted a different assembly). Demoting "whichever assembly happens to be primary" in that case
      // would silently demote an unrelated chart and promote a duplicate of the wrong source.
      if(!source.isPrimary()) {
         LOG.warn("duplicatePrimaryAssembly: source \"{}\" is not the primary assembly; refusing to duplicate.",
            source.getName());
         return null;
      }

      AssemblyDuplication duplication = duplicateAssembly(rvs, source);
      return duplication == null ? null : duplication.copy();
   }

   /**
    * Duplicates {@code source} within {@code rvs}'s viewsheet under a unique name, promotes the copy
    * to primary, and demotes (never deletes) whichever assembly was primary before.
    *
    * <p>Unlike {@link #duplicatePrimaryAssembly}, {@code source} need NOT be the current primary.
    * That matters when the caller has explicitly named an EARLIER chart to modify: the copy must be
    * taken from the chart the caller named, while the assembly losing primary status is whatever
    * held it. Callers needing rollback must therefore record the previous primary themselves (see
    * {@code createViewsheetInternal}'s modificationOnly branch) — the demoted assembly is not
    * necessarily {@code source}.
    *
    * <p>Use {@link #duplicatePrimaryAssembly} instead when the source is supposed to already BE the
    * primary and a mismatch means the caller's assembly name is stale: it refuses rather than
    * silently duplicating the wrong chart.
    *
    * <p>Returns null if {@code source}'s type has no registered rebind factory (ASSEMBLY_FACTORIES)
    * — the caller should fall back to applying in place.
    */
   public AssemblyDuplication duplicateAssembly(RuntimeViewsheet rvs, VSAssembly source) {
      Viewsheet vs = rvs.getViewsheet();
      String newName = uniqueAssemblyName(vs, source.getName());
      VSAssembly copy = rebindAssembly(vs, newName, source);

      if(copy == null) {
         return null;
      }

      // Demote whichever assembly currently holds primary — resolved rather than assumed to be
      // `source`, which may be an earlier chart the caller named explicitly. Demoting `source`
      // unconditionally would leave the real primary promoted alongside the new copy, i.e. two
      // primaries in one viewsheet.
      VSAssembly demoted = findPrimaryAssembly(vs);

      if(demoted != null) {
         demoted.setPrimary(false);
      }

      vs.addAssembly(copy);
      copy.setPrimary(true);
      return new AssemblyDuplication(copy, demoted);
   }

   /**
    * The outcome of {@link #duplicateAssembly}: the new copy, and the assembly that lost primary
    * status to it ({@code null} when the viewsheet had no primary).
    *
    * <p>{@code demoted} is returned rather than left for the caller to re-derive: it is NOT
    * necessarily the duplicated source, so a caller that needs to undo the promotion (rollback)
    * would otherwise have to call {@code findPrimaryAssembly} itself just before duplicating and
    * trust that nothing in between changes primary state — an invariant no compiler enforces.
    */
   public record AssemblyDuplication(VSAssembly copy, VSAssembly demoted) {}

   /**
    * Throws if the lens chain contains failed-query fallback data. When a live query fails
    * (e.g. a computed-column expression that is invalid SQL for the data source), AssetQuery
    * substitutes design-time sample data instead of erroring, and the chart path replaces
    * that meta table with generated sample rows (name1/999.99). The wiz path must surface
    * the failure instead of returning fabricated rows as if they were real query results.
    */
   // package-private for testing
   static void checkFailedQuery(XTable lens) {
      checkFailedQuery(lens, true);
   }

   /**
    * Throws if the lens chain contains failed-query fallback data. When a live query fails
    * (e.g. a computed-column expression that is invalid SQL for the data source), AssetQuery
    * substitutes design-time sample data instead of erroring, and the chart path replaces
    * that meta table with generated sample rows (name1/999.99). The wiz path must surface
    * the failure instead of returning fabricated rows as if they were real query results.
    *
    * @param wrapExpressionError when true, throw the expression-specific {@link #failedQueryError}
    *        message (the default for chart/binding callers); when false, throw the raw underlying
    *        cause instead, for callers surfacing failures on non-expression tables (e.g. a raw SQL
    *        query table) where the "check the expression columns" advice would mislead.
    */
   public static void checkFailedQuery(XTable lens, boolean wrapExpressionError) {
      if(lens == null) {
         return;
      }

      String cause = findFailedQueryCause(lens);

      if(cause != null) {
         throw new IllegalArgumentException(
            wrapExpressionError ? failedQueryError(cause)
               : (cause.isBlank() ? "Worksheet query failed." : cause));
      }
   }

   /**
    * The cause of the first failed-query fallback table anywhere in the lens chain: null when
    * none is found, an empty string when one is found but no cause was captured. Looks through
    * table and crosstab filter wrappers.
    */
   public static String findFailedQueryCause(XTable lens) {
      if(lens == null) {
         return null;
      }

      List<XTable> allTables = new ArrayList<>();
      Util.listNestedTable(lens, XTable.class, allTables);

      for(XTable t : allTables) {
         String cause = failedQueryCause(t);

         if(cause != null) {
            return cause;
         }
      }

      return null;
   }

   /**
    * Detect a failed-query table and return its underlying cause. Two signals, depending on the
    * path: the worksheet/table path surfaces the raw design meta table (isFailedQueryDefault);
    * the chart path replaces it with generated sample data carrying FAILED_QUERY_PROPERTY (see
    * ChartVSAQuery). Returns null when the table is not a failed query, an empty string when it
    * failed but no specific cause was captured, or the cause message (e.g. the JDBC/SQL error).
    */
   static String failedQueryCause(XTable t) {
      if(t instanceof XNodeMetaTable meta && meta.isFailedQueryDefault()) {
         String cause = meta.getFailedQueryMessage();
         return cause == null ? "" : cause;
      }

      if(t instanceof AbstractTableLens atl) {
         Object prop = atl.getProperty(XNodeMetaTable.FAILED_QUERY_PROPERTY);

         if(prop != null) {
            // The property value carries the real cause; "true" is the legacy bare flag.
            return prop instanceof String s && !"true".equals(s) && !s.isBlank() ? s : "";
         }
      }

      return null;
   }

   /**
    * Compose the user-facing failed-query error, appending the underlying data-source cause
    * (e.g. "column X does not exist") when known so the caller can fix the real problem instead
    * of guessing at expression columns.
    */
   static String failedQueryError(String cause) {
      String message =
         "Worksheet query failed — a computed-column expression or filter is invalid " +
         "for the data source. Check the worksheet's expression columns.";

      if(cause != null && !cause.isBlank()) {
         message += " (cause: " + cause + ")";
      }

      return message;
   }

   /**
    * Extracts aggregated chart data from the viewsheet sandbox after the assembly is created.
    * Returns a result with null headers/rows if data is unavailable (best-effort).
    */
   private CreateViewsheetResult extractChartData(RuntimeViewsheet rvs, String assemblyName) {
      ViewsheetSandbox box = null;

      try {
         Optional<ViewsheetSandbox> boxOpt = rvs.getViewsheetSandbox();

         if(boxOpt.isEmpty()) {
            return new CreateViewsheetResult();
         }

         box = boxOpt.get();
         DataSet dset = fetchUnwrappedDataSet(box, assemblyName);

         if(dset == null) {
            return new CreateViewsheetResult();
         }

         // A wiz-guessed geo map type/layer (e.g. "province" in the prompt naively matched to
         // Canada's "Province" layer) is never validated against the real data at creation time.
         // Now that real data is available, re-check it and force a genuine re-detection if every
         // real value failed to match. Correcting only the design geo column (what autoDetect
         // touches) leaves other runtime-synced structures the graph generator also reads (e.g.
         // VSMapInfo's runtime geo fields) stale, so a full re-execution -- the same binding-sync
         // pipeline a normal chart load runs -- is needed to render with the corrected mapping
         // instead of the wrong guess (a partial refresh here previously left rendering broken).
         if(correctWizGeoMapping(rvs, assemblyName, dset)) {
            box.clearGraph(assemblyName);
            box.executeView(assemblyName, true);
            dset = fetchUnwrappedDataSet(box, assemblyName);

            if(dset == null) {
               return new CreateViewsheetResult();
            }
         }

         if(dset instanceof VSDataSet vds) {
            checkFailedQuery(vds.getTable());
         }

         int colCount = dset.getColCount();
         int rowCount = dset.getRowCount();
         int limit = Math.min(rowCount, MAX_ROWS);

         List<String> headers = new ArrayList<>(colCount);

         for(int c = 0; c < colCount; c++) {
            headers.add(dset.getHeader(c));
         }

         List<Map<String, Object>> rows = new ArrayList<>(limit);

         for(int r = 0; r < limit; r++) {
            Map<String, Object> row = new LinkedHashMap<>(colCount);

            for(int c = 0; c < colCount; c++) {
               // Not the raw cell: a date-comparison DataSet yields DCMergeDatesCell, whose getFormat()
               // drags the entire locale timezone table into the response (see WizUtil.toResponseCell).
               row.put(headers.get(c), WizUtil.toResponseCell(dset.getData(c, r)));
            }

            rows.add(row);
         }

         CreateViewsheetResult result = new CreateViewsheetResult();
         result.setHeaders(headers);
         result.setRows(rows);

         if(rowCount > MAX_ROWS) {
            result.setTruncated(true);
         }

         // #75456: if the source worksheet had a finite design-mode sample cap in effect
         // (sampled-preview mode), the chart aggregated at most that many detail rows, so Sum/Count
         // may be approximate. Flag it so the caller can warn. Full-data mode (the default) sets the
         // worksheet design-max to 0 (unlimited) -> no flag. Best-effort; absence just means no warning.
         try {
            var bws = rvs.getViewsheet() != null ? rvs.getViewsheet().getBaseWorksheet() : null;
            // #75989: same reason — designMaxRows is no longer where the cap lives, and reading it
            // here reported a sampled 8-of-984-row chart as full data with no approximate-totals warning.
            int dmax = WizUtil.sampledPreviewCap(bws);

            if(dmax > 0) {
               result.setSampled(true);
               result.setSampleMaxRows(dmax);
            }
         }
         catch(Exception ignore) {
         }

         return result;
      }
      catch(IllegalArgumentException e) {
         // Failed-query fallback detected: propagate instead of returning fabricated data.
         if(box != null) {
            box.clearGraph(assemblyName);
         }

         throw e;
      }
      catch(Exception e) {
         LOG.warn("Failed to extract chart data after viewsheet creation for assembly '{}': {}",
                  assemblyName, e.getMessage());

         // If initGraph threw an exception, it still sets completed=true but leaves vgraph=null.
         // That broken pair would cause getAssemblyImage to loop on retryAfter=1 indefinitely.
         // Clearing it here allows getAssemblyImage to reinitialize on the next request.
         if(box != null) {
            box.clearGraph(assemblyName);
         }

         return new CreateViewsheetResult();
      }
   }

   /**
    * Fetches the assembly's current graph data and unwraps it to the underlying aggregated
    * dataset, or {@code null} if no graph/data is available yet.
    */
   private static DataSet fetchUnwrappedDataSet(ViewsheetSandbox box, String assemblyName)
      throws Exception
   {
      VGraphPair pair = box.getVGraphPair(assemblyName, true);
      DataSet dset = pair == null ? null : pair.getData();
      return dset == null ? null : unwrapDataSet(dset);
   }

   /** Unwraps dataset wrappers (pair/filter chains) to reach the underlying aggregated data. */
   public static DataSet unwrapDataSet(DataSet dset) {
      while(true) {
         if(dset instanceof VSDataSet) {
            return dset;
         }
         else if(dset instanceof PairsDataSet) {
            dset = ((PairsDataSet) dset).getDataSet();
         }
         else if(dset instanceof DataSetFilter) {
            dset = ((DataSetFilter) dset).getDataSet();
         }
         else {
            return dset;
         }
      }
   }

   /**
    * Re-validates a wiz-guessed geo map type/layer against the real executed data, and forces a
    * genuine data-driven re-detection if every real value fails to match -- mirrors what StyleBI's
    * own {@code MapHelper.autoDetect} would do, except that it otherwise short-circuits whenever a
    * recognized (but not necessarily correct) map type is already set on the chart. This is how a
    * chart of real U.S. states (e.g. "NJ"/"CA"/"NY") ends up rendered as a map of Canada: wiz-services
    * naively matches the word "province" in the user's prompt to Canada's "Province" layer -- the
    * only StyleBI layer literally named that -- and {@code createGeoFields} writes that guess into
    * the chart unconditionally, without ever checking it against the actual column values.
    *
    * <p>Resolves the geo field being corrected by name (not by the runtime-index alignment
    * {@code VSChartHandler}'s own private {@code getGeoCol} uses) -- sufficient because wiz only
    * ever creates a single geo dimension per map chart, with the same field name in both
    * {@code createGeoFields}'s design geo column and {@code applyChartBinding}'s bound geo field.
    * For the same reason, re-detection calls {@link MapHelper#autoDetect} directly with the
    * already-resolved {@link GeographicOption} rather than going through
    * {@code VSChartHandler.autoDetect}: that convenience wrapper re-resolves the geo ref itself via
    * RT-index alignment between {@code getRTGeoColumns()} and {@code getGeoColumns()}, which on a
    * real (post-execution) chart does not line up with this by-name resolution and silently no-ops
    * -- leaving the mapping this method just cleared never re-populated (verified live: bug-75983's
    * real data resolved correctly through {@code MapHelper.autoDetect} called directly, but through
    * {@code VSChartHandler.autoDetect} it stayed cleared and this method's null-type rollback below
    * kept firing).
    *
    * <p>Package-private (not private) so tests can call it directly without standing up a real
    * {@link ViewsheetSandbox}, the same reason {@link #executeAndExtract} is.
    *
    * @return true if a correction was applied -- the caller must invalidate the cached graph.
    */
   boolean correctWizGeoMapping(RuntimeViewsheet rvs, String assemblyName, DataSet source) {
      if(source == null) {
         return false;
      }

      Viewsheet vs = rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(assemblyName);

      if(!(assembly instanceof ChartVSAssembly chart)) {
         return false;
      }

      VSChartInfo chartInfo = chart.getVSChartInfo();

      if(!(chartInfo instanceof MapInfo mapInfo)) {
         return false;
      }

      SourceInfo sourceInfo = chart.getSourceInfo();
      boolean corrected = false;

      for(ChartRef ref : mapInfo.getGeoFields()) {
         if(!(ref instanceof VSChartGeoRef boundRef)) {
            continue;
         }

         String refName = boundRef.getName();
         DataRef designRef = chartInfo.getGeoColumns().getAttribute(refName);

         if(!(designRef instanceof VSChartGeoRef geoRef)) {
            continue;
         }

         GeographicOption geoOption = geoRef.getGeographicOption();
         FeatureMapping mapping = geoOption.getMapping();

         if(mapping == null) {
            continue;
         }

         // A non-empty explicit mapping means a real person built it value-by-value via geo_apply
         // (WizGeoService.apply -> FeatureMapping.addMapping) -- e.g. picking a layer whose real
         // values are numeric/relabeled codes that will never textually match any auto-detected
         // type. Respect that deliberate choice rather than re-litigating it on every render; only
         // wiz's own unvalidated createGeoFields guess (always an empty mapping) is a candidate.
         if(!mapping.getMappings().isEmpty()) {
            continue;
         }

         // createGeoFields only ever sets the option's own DynamicValue layer (geoOption.getLayer())
         // and the mapping's type -- never the mapping's own `layer` field, which then defaults to 0.
         // getUnMatchedValues below reads mapping.getLayer(), so an out-of-sync 0 would look up an
         // undefined layer and silently report every value as matched. Keep it in sync with the
         // option's real layer before checking.
         if(mapping.getLayer() != geoOption.getLayer()) {
            mapping.setLayer(geoOption.getLayer());
         }

         int colIndex = GraphUtil.indexOfHeader(source, refName);

         if(colIndex < 0) {
            continue;
         }

         int distinct = MapHelper.distinctValueCount(source, colIndex);

         if(distinct == 0) {
            continue;
         }

         Map<String, Integer> unmatched =
            MapHelper.getUnMatchedValues(source, colIndex, mapping, chartInfo);

         // Unlike distinctValueCount above, getUnMatchedValues does not skip blank/null cells --
         // a blank geo cell that matches nothing surfaces here as an unmatched "" entry. Left in,
         // it would make an otherwise fully-matched (already-correct) mapping look unmatched
         // whenever the data has even one blank row, needlessly clearing and re-detecting it.
         List<String> realUnmatched = unmatched.keySet().stream()
            .filter(v -> !Tool.isEmptyString(v)).collect(Collectors.toList());

         if(realUnmatched.size() < distinct) {
            // At least one real value matched the guessed type/layer -- trust it.
            continue;
         }

         List<String> unmatchedSample = realUnmatched.stream()
            .limit(LOGGED_UNMATCHED_VALUES).collect(Collectors.toList());
         LOG.info("Wiz-guessed geo map type '{}' (layer {}) matched none of the {} real value(s) " +
                  "for '{}' -- sample: {}; clearing and re-detecting the map type from data.",
                  mapping.getType(), mapping.getLayer(), distinct, refName, unmatchedSample);
         geoOption.setMapping(new FeatureMapping());
         MapHelper.autoDetect(vs, sourceInfo, chartInfo, geoOption, refName, source);

         // Real production data is messier than any one country's feature list -- autoDetect can
         // fail to confidently settle on a type (e.g. mixed/unrecognized values) and leave the
         // mapping's type null. Rendering a map with a null type throws ("X layer is not supported
         // by null"), which is strictly worse than the original wrong-but-renderable guess. Only
         // keep the correction if it actually produced a usable type; otherwise put the original
         // guess back rather than leave the chart unable to render at all.
         FeatureMapping redetected = geoOption.getMapping();
         String redetectedType = redetected == null ? null : redetected.getType();

         if(Tool.isEmptyString(redetectedType)) {
            LOG.warn("Re-detection of the geo map type for '{}' from real data was inconclusive " +
                     "({} distinct real value(s), sample: {}); keeping the original '{}' guess " +
                     "instead of leaving it unrenderable.",
                     refName, distinct, unmatchedSample, mapping.getType());
            geoOption.setMapping(mapping);
            continue;
         }

         corrected = true;
      }

      return corrected;
   }

   /** Caps how many unmatched geo values a single log line spells out (columns like ZIP/city can
    * have thousands of distinct bad values). The unmatched-count check itself uses the full set. */
   private static final int LOGGED_UNMATCHED_VALUES = 20;

   /** Outcome of executing a chart assembly for verification: did it render data, and how many rows. */
   public record VerifyResult(boolean hasData, int rowCount) {}

   /**
    * Execute a chart assembly's data to verify the saved visualization actually renders, without
    * materializing the rows. Surfaces the real data-source error by throwing (via checkFailedQuery)
    * when the underlying query failed and design sample data was substituted. Returns hasData=false
    * with rowCount=0 when the sandbox/graph/dataset is simply unavailable.
    */
   public VerifyResult verifyChartData(RuntimeViewsheet rvs, String assemblyName) throws Exception {
      Optional<ViewsheetSandbox> boxOpt = rvs.getViewsheetSandbox();

      if(boxOpt.isEmpty()) {
         return new VerifyResult(false, 0);
      }

      ViewsheetSandbox box = boxOpt.get();
      VGraphPair pair = box.getVGraphPair(assemblyName, true);

      if(pair == null) {
         return new VerifyResult(false, 0);
      }

      DataSet dset = pair.getData();

      if(dset == null) {
         return new VerifyResult(false, 0);
      }

      // Unwrap dataset wrappers to reach the aggregated data (mirrors extractChartData).
      DataSet unwrapped = unwrapDataSet(dset);

      if(unwrapped instanceof VSDataSet vds) {
         // Throws IllegalArgumentException carrying the real cause when the query failed.
         checkFailedQuery(vds.getTable());
      }

      int rowCount = dset.getRowCount();
      return new VerifyResult(rowCount > 0, rowCount);
   }

   /**
    * Execute a Table or Crosstab assembly's data to verify the saved visualization actually
    * renders, without materializing the rows. Mirrors {@link #verifyChartData} for the
    * non-chart wiz visualization types: {@link ViewsheetSandbox#getVGraphPair} only supports
    * {@link ChartVSAssembly} (it casts unconditionally), so a table/crosstab assembly must be
    * verified via its {@link TableLens} instead.
    */
   public VerifyResult verifyTableData(RuntimeViewsheet rvs, String assemblyName) throws Exception {
      Optional<ViewsheetSandbox> boxOpt = rvs.getViewsheetSandbox();

      if(boxOpt.isEmpty()) {
         return new VerifyResult(false, 0);
      }

      TableLens table = boxOpt.get().getTableData(assemblyName);

      if(table == null) {
         return new VerifyResult(false, 0);
      }

      // Throws IllegalArgumentException carrying the real cause when the query failed.
      checkFailedQuery(table);

      int headerRows = table.getHeaderRowCount();
      int rowCount = 0;
      int r = headerRows;

      while(table.moreRows(r)) {
         rowCount++;
         r++;
      }

      return new VerifyResult(rowCount > 0, rowCount);
   }

   /**
    * Execute a Gauge/Text (OutputVSAssembly) assembly's scalar value to verify the saved
    * visualization actually renders, without materializing a table.
    *
    * <p>THE BUG THIS FIXES. The controller's dispatch used to be a two-way branch --
    * {@code ChartVSAssembly ? verifyChartData : verifyTableData} -- on the unstated assumption
    * that "not a chart" means "table or crosstab". An OutputVSAssembly (Gauge, Text -- the same
    * shape {@link #verifyChartData}'s own sibling {@link #verifyTableData} was added to handle
    * for table/crosstab) is NEITHER: it falls into the {@code verifyTableData} branch, which
    * calls {@link ViewsheetSandbox#getTableData}, and a Gauge/Text assembly has no TableLens at
    * all -- {@code getTableData} returns {@code null}, so verifyTableData reports
    * {@code hasData=false, rowCount=0} unconditionally. Every saved Gauge/Text visualization was
    * therefore reported as a "silently-broken save" even when it rendered a real value, live,
    * moments earlier -- reproduced on orangehrm: a headcount gauge (value 251, or 39 filtered)
    * verified as 0 rows / no data every time.
    *
    * <p>Mirrors {@link #extractOutputAssemblyData}'s own execute-then-read pattern (the ONE place
    * in this class that already correctly reads a Gauge/Text's computed value for
    * create_viewsheet's response), rather than inventing a second implementation of it.
    */
   public VerifyResult verifyOutputData(RuntimeViewsheet rvs, String assemblyName) throws Exception {
      Optional<ViewsheetSandbox> boxOpt = rvs.getViewsheetSandbox();

      if(boxOpt.isEmpty()) {
         return new VerifyResult(false, 0);
      }

      ViewsheetSandbox box = boxOpt.get();
      VSAssembly vsAssembly = rvs.getViewsheet().getAssembly(assemblyName);

      if(!(vsAssembly instanceof OutputVSAssembly outputAssembly)) {
         return new VerifyResult(false, 0);
      }

      // executeOutput runs the scalar query via getData() and then calls assembly.setValue(),
      // which is required before getValue() returns the computed result -- see
      // extractOutputAssemblyData's identical call for why.
      box.executeOutput(outputAssembly.getAssemblyEntry());

      Object value = outputAssembly.getValue();

      return value == null ? new VerifyResult(false, 0) : new VerifyResult(true, 1);
   }

   /**
    * Extracts tabular data from a Table or Crosstab assembly via its TableLens.
    * Row 0 through headerRowCount-1 are header rows; data begins at headerRowCount.
    * <p>
    * For Crosstab: all column-dimension headers are temporarily moved to row headers so the
    * result is a flat table (no pivoted columns).  The original binding is restored in a
    * finally block regardless of success or failure.
    * <p>
    * Returns a result with null headers/rows if data is unavailable (best-effort).
    */
   private CreateViewsheetResult extractTableLensData(RuntimeViewsheet rvs, String assemblyName) {
      Optional<ViewsheetSandbox> boxOpt = rvs.getViewsheetSandbox();

      if(boxOpt.isEmpty()) {
         return new CreateViewsheetResult();
      }

      ViewsheetSandbox box = boxOpt.get();

      // Snapshot the original crosstab binding so it can be restored after data extraction.
      VSCrosstabInfo crosstabInfo = null;
      DataRef[] originalRowHeaders = null;
      DataRef[] originalColHeaders = null;

      try {
         VSAssembly vsAssembly = rvs.getViewsheet().getAssembly(assemblyName);

         if(vsAssembly instanceof CrosstabVSAssembly crosstab) {
            crosstabInfo = crosstab.getVSCrosstabInfo();
            originalRowHeaders = crosstabInfo.getDesignRowHeaders();
            originalColHeaders = crosstabInfo.getDesignColHeaders();

            if(originalColHeaders != null && originalColHeaders.length > 0) {
               // Merge col-dimensions into row-dimensions so the tablelens is fully flat.
               DataRef[] safeRowHeaders = originalRowHeaders != null ? originalRowHeaders : new DataRef[0];
               DataRef[] flatRows = new DataRef[safeRowHeaders.length + originalColHeaders.length];
               System.arraycopy(safeRowHeaders, 0, flatRows, 0, safeRowHeaders.length);
               System.arraycopy(originalColHeaders, 0, flatRows, safeRowHeaders.length, originalColHeaders.length);
               crosstabInfo.setDesignRowHeaders(flatRows);
               crosstabInfo.setDesignColHeaders(new DataRef[0]);
               // Invalidate cached data so the next getTableData() uses the flattened layout.
               box.resetDataMap(assemblyName);
            }
            else {
               // No col headers to flatten; no need to restore later.
               crosstabInfo = null;
            }
         }

         TableLens table = box.getTableData(assemblyName);

         if(table == null) {
            return new CreateViewsheetResult();
         }

         checkFailedQuery(table);

         int colCount = table.getColCount();
         int headerRows = table.getHeaderRowCount();

         List<String> headers = new ArrayList<>(colCount);

         for(int c = 0; c < colCount; c++) {
            Object h = table.getObject(0, c);
            headers.add(h != null ? h.toString() : "col" + c);
         }

         List<Map<String, Object>> rows = new ArrayList<>();
         int r = headerRows;

         while(table.moreRows(r) && rows.size() < MAX_ROWS) {
            Map<String, Object> row = new LinkedHashMap<>(colCount);

            for(int c = 0; c < colCount; c++) {
               row.put(headers.get(c), table.getObject(r, c));
            }

            rows.add(row);
            r++;
         }

         CreateViewsheetResult result = new CreateViewsheetResult();
         result.setHeaders(headers);
         result.setRows(rows);

         if(table.moreRows(r)) {
            result.setTruncated(true);
         }

         return result;
      }
      catch(IllegalArgumentException e) {
         // Failed-query fallback detected: propagate instead of returning fabricated data.
         throw e;
      }
      catch(Exception e) {
         LOG.warn("Failed to extract table data after viewsheet creation for assembly '{}': {}",
                  assemblyName, e.getMessage());
         return new CreateViewsheetResult();
      }
      finally {
         // Restore the original crosstab binding so the assembly remains consistent with the
         // VisualizationConfig that was used to create it.
         if(crosstabInfo != null) {
            crosstabInfo.setDesignRowHeaders(originalRowHeaders);
            crosstabInfo.setDesignColHeaders(originalColHeaders);
            box.resetDataMap(assemblyName);
         }
      }
   }

   /**
    * Extracts the computed scalar value from a Gauge or Text output assembly.
    * Triggers sandbox execution via getData(), then reads the value set on the assembly.
    * Returns a single-row, single-column result, or a result with null data if unavailable.
    */
   private CreateViewsheetResult extractOutputAssemblyData(RuntimeViewsheet rvs, String assemblyName) {
      try {
         Optional<ViewsheetSandbox> boxOpt = rvs.getViewsheetSandbox();

         if(boxOpt.isEmpty()) {
            return new CreateViewsheetResult();
         }

         ViewsheetSandbox box = boxOpt.get();

         VSAssembly vsAssembly = rvs.getViewsheet().getAssembly(assemblyName);

         if(!(vsAssembly instanceof OutputVSAssembly outputAssembly)) {
            return new CreateViewsheetResult();
         }

         // executeOutput runs the scalar query via getData() and then calls assembly.setValue(),
         // which is required before getValue() returns the computed result.
         box.executeOutput(outputAssembly.getAssemblyEntry());

         Object value = outputAssembly.getValue();

         if(value == null) {
            return new CreateViewsheetResult();
         }

         CreateViewsheetResult result = new CreateViewsheetResult();
         result.setHeaders(List.of("value"));
         result.setRows(List.of(Map.of("value", value)));
         return result;
      }
      catch(Exception e) {
         LOG.warn("Failed to extract output assembly data after viewsheet creation for assembly '{}': {}",
                  assemblyName, e.getMessage());
         return new CreateViewsheetResult();
      }
   }

   /**
    * Fills {@code result.assemblyState}: what the assembly itself holds after the endpoint's last
    * change — its source, its own pre-condition list (phase "chart", with junction levels), its date
    * comparison when one is in effect, every highlight, and a plain table's visible columns.
    *
    * <p>Called after the endpoint's LAST change and outside {@link #executeAndExtract}, which also
    * serves filter controls and validation whose results are discarded. Best-effort: when no state
    * is produced for any reason (an exception, a missing runtime, a missing or null assembly) the
    * field is left null and {@code assemblyStateUnavailable} is set to TRUE, so the caller can tell
    * this from an endpoint that never fills the state; failures are logged at debug and never fail
    * or roll back a mutation that already succeeded. Only a produced state leaves that flag absent.
    */
   public void fillAssemblyState(RuntimeViewsheet rvs, VSAssembly assembly, Principal user,
                                 CreateViewsheetResult result)
   {
      if(result == null) {
         return;
      }

      try {
         CreateViewsheetResult.AssemblyState state = buildAssemblyState(rvs, assembly, user);
         result.setAssemblyState(state);
         result.setAssemblyStateUnavailable(state == null ? Boolean.TRUE : null);
      }
      catch(Exception e) {
         result.setAssemblyState(null);
         result.setAssemblyStateUnavailable(Boolean.TRUE);
         LOG.debug("Could not read the assembly state of {}",
                   assembly == null ? null : assembly.getName(), e);
      }
   }

   /**
    * {@link #fillAssemblyState(RuntimeViewsheet, VSAssembly, Principal, CreateViewsheetResult)} for a
    * caller that holds only the runtime id and assembly name. Reads the live runtime without
    * restoring a reaped one: a state read must not open a new runtime.
    */
   public void fillAssemblyState(String runtimeId, String assemblyName, Principal user,
                                 CreateViewsheetResult result)
   {
      if(result == null) {
         return;
      }

      try {
         RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, user);
         Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
         VSAssembly assembly = vs == null ? null : vs.getAssembly(assemblyName);
         fillAssemblyState(rvs, assembly, user, result);
      }
      catch(Exception e) {
         result.setAssemblyState(null);
         result.setAssemblyStateUnavailable(Boolean.TRUE);
         LOG.debug("Could not read the assembly state of {} in {}", assemblyName, runtimeId, e);
      }
   }

   private CreateViewsheetResult.AssemblyState buildAssemblyState(RuntimeViewsheet rvs,
                                                                  VSAssembly assembly,
                                                                  Principal user)
      throws Exception
   {
      if(rvs == null || assembly == null) {
         return null;
      }

      CreateViewsheetResult.AssemblyState state = new CreateViewsheetResult.AssemblyState();
      state.setSource(AssemblyStateReader.readSource(rvs.getViewsheet(), assembly));
      state.setConditions(AssemblyStateReader.readConditions(assembly));
      state.setDateComparison(readDateComparison(rvs, assembly, user));
      state.setHighlights(AssemblyStateReader.readHighlights(assembly));
      state.setTableColumns(AssemblyStateReader.readTableColumns(assembly));
      return state;
   }

   /**
    * The normalized comparison, only when one is actually in effect on the assembly. An assembly with
    * no comparison defined (own or shared) is skipped before the read, so the common non-comparison
    * chart does not pay the read's runtime lookups.
    */
   private Map<String, Object> readDateComparison(RuntimeViewsheet rvs, VSAssembly assembly,
                                                  Principal user)
      throws Exception
   {
      if(dateComparisonService == null ||
         !(assembly.getVSAssemblyInfo() instanceof DateCompareAbleAssemblyInfo) ||
         !DateComparisonUtil.isDateComparisonDefined(assembly.getVSAssemblyInfo(), true))
      {
         return null;
      }

      Map<String, Object> read = dateComparisonService.read(rvs, assembly.getName(), user);
      return read != null && Boolean.TRUE.equals(read.get("enabled")) ? read : null;
   }

   /**
    * Builds a {@link CreateViewsheetResult.FlatBinding} from the assembly's current binding.
    * Returns null for assembly types that carry no aggregate binding (e.g. Table, Image).
    *
    * <p>For charts, slot collection prefers RT refs, which are only populated after the
    * viewsheet has executed (executeView). Callers using a cold RVS get design refs via
    * fallback — accurate enough for the echo, but the slots are not RT-resolved. Call
    * after execution when RT-accurate slots are required.
    */
   public CreateViewsheetResult.FlatBinding collectFlatBinding(VSAssembly assembly) {
      if(assembly instanceof ChartVSAssembly chart) {
         return collectChartFlatBinding(chart.getVSChartInfo());
      }
      else if(assembly instanceof CrosstabVSAssembly crosstab) {
         return collectCrosstabFlatBinding(crosstab.getVSCrosstabInfo());
      }
      else if(assembly instanceof OutputVSAssembly output) {
         return collectOutputFlatBinding(output);
      }

      return null;
   }

   /**
    * Collects dimensions and measures from all binding slots of a chart:
    * x/y/group fields, aesthetic refs (color, shape, size, text, path), and
    * chart-type-specific fields (high/low/close/open, start/end/milestone,
    * source/target, node aesthetics).
    */
   private CreateViewsheetResult.FlatBinding collectChartFlatBinding(VSChartInfo info) {
      List<DimensionFieldInfo> dimensions = new ArrayList<>();
      List<MeasureFieldInfo> measures = new ArrayList<>();
      Set<String> seen = new HashSet<>();

      // Main binding: x, y, group
      for(ChartRef ref : info.getBindingRefs(false)) {
         classifyChartRef(ref, dimensions, measures, seen);
      }

      // Aesthetic refs: color, shape, size, text
      for(AestheticRef aref : new AestheticRef[]{
         info.getColorField(), info.getShapeField(),
         info.getSizeField(), info.getTextField()
      }) {
         if(aref != null) {
            classifyChartRef(aref.getDataRef(), dimensions, measures, seen);
         }
      }

      // Per-measure aesthetic refs. A "multi-style" binding (pie/donut: see DonutChartFilter,
      // which sets info.setMultiStyles(true) and calls the Y measure's OWN setColorField rather
      // than the chart-info-level one) carries its category dimension on the individual
      // ChartAggregateRef, not on VSChartInfo above — that dimension was invisible here, so
      // deriving fields from a pie/donut source (a chart-type change that re-binds via this
      // method, e.g. re-slotting into a crosstab) silently dropped it and produced a
      // dimension-less rebuild. Delegate to getAggregateAestheticRefs(), which already gates on
      // isMultiAesthetic() -- reading every aggregate's color/shape/size/text unconditionally
      // would resurface a stale colorField that ChangeSeparateStatusProcessor leaves behind on
      // non-first aggregates when a chart is switched OUT of multi-styles, reintroducing a
      // phantom dimension.
      for(AestheticRef aref : info.getAggregateAestheticRefs(false)) {
         classifyChartRef(aref.getDataRef(), dimensions, measures, seen);
      }

      // Path field
      ChartRef pathField = info.getPathField();
      if(pathField != null) {
         classifyChartRef(pathField, dimensions, measures, seen);
      }

      // Candle / Stock: high, low, close, open (all measures)
      if(info instanceof CandleVSChartInfo cinfo) {
         for(ChartRef ref : new ChartRef[]{
            cinfo.getHighField(), cinfo.getLowField(),
            cinfo.getCloseField(), cinfo.getOpenField()
         }) {
            classifyChartRef(ref, dimensions, measures, seen);
         }
      }

      // Gantt: start, end, milestone (dimensions acting as date ranges)
      if(info instanceof GanttVSChartInfo ginfo) {
         for(ChartRef ref : new ChartRef[]{
            ginfo.getStartField(), ginfo.getEndField(), ginfo.getMilestoneField()
         }) {
            classifyChartRef(ref, dimensions, measures, seen);
         }
      }

      // Relation (Tree / Network / Circular): source, target + node aesthetics
      if(info instanceof RelationVSChartInfo rinfo) {
         classifyChartRef(rinfo.getSourceField(), dimensions, measures, seen);
         classifyChartRef(rinfo.getTargetField(), dimensions, measures, seen);

         for(AestheticRef aref : new AestheticRef[]{
            rinfo.getNodeColorField(), rinfo.getNodeSizeField()
         }) {
            if(aref != null) {
               classifyChartRef(aref.getDataRef(), dimensions, measures, seen);
            }
         }
      }

      if(dimensions.isEmpty() && measures.isEmpty()) {
         return null;
      }

      return new CreateViewsheetResult.FlatBinding(dimensions, measures, collectChartSlots(info));
   }

   /**
    * Resolved slot placement for a chart: which slot each bound field landed in.
    * Reads the RUNTIME refs when present (the renderer reads getRT*Fields(); design and
    * runtime can diverge — mekko trims X at runtime, drill visibility, period-calendar
    * injects a runtime dim), falling back to design refs before execution.
    * Measure refs are reported as their full aggregate name ("Sum(amount)") to match
    * the rankingCol convention; dimensions by field name.
    */
   static Map<String, Object> collectChartSlots(VSChartInfo info) {
      Map<String, Object> slots = new LinkedHashMap<>();
      slots.put("x", slotNames(rtOrDesign(info.getRTXFields(), info.getXFields())));
      slots.put("y", slotNames(rtOrDesign(info.getRTYFields(), info.getYFields())));
      slots.put("group", slotNames(rtOrDesign(info.getRTGroupFields(), info.getGroupFields())));
      slots.put("color", aestheticSlotName(info.getColorField()));
      slots.put("shape", aestheticSlotName(info.getShapeField()));
      slots.put("size", aestheticSlotName(info.getSizeField()));
      slots.put("text", aestheticSlotName(info.getTextField()));
      return slots;
   }

   private static ChartRef[] rtOrDesign(ChartRef[] rt, ChartRef[] design) {
      return rt != null && rt.length > 0 ? rt : design;
   }

   private static List<String> slotNames(ChartRef[] refs) {
      List<String> names = new ArrayList<>();

      if(refs != null) {
         for(ChartRef ref : refs) {
            if(ref != null) {
               names.add(slotName(ref));
            }
         }
      }

      return names;
   }

   // Package-private, not private: WizAutoBindingService's aesthetic-model read must name the color
   // field with the SAME convention the slots echo uses, and a second copy of this would drift from it.
   static String slotName(DataRef ref) {
      if(ref instanceof VSAggregateRef agg) {
         return agg.getFullName();
      }

      String name = WizardRecommenderUtil.getChartRefFieldName(ref);

      // A crosstab design ref built from an explicit binding is a plain VSDimensionRef
      // (not VSChartDimensionRef), so getChartRefFieldName() falls through to
      // getAttribute() == "". Fall back to the level-qualified name so date-level
      // crosstab dims (e.g. "DayOfWeek(date_start)") still echo a usable slot name.
      // Chart dims are VSChartDimensionRef, whose groupColumnValue is non-empty, so
      // this branch is crosstab-only and leaves chart slot names unaffected.
      if((name == null || name.isEmpty()) && ref instanceof VSDimensionRef dim) {
         return WizFieldInfoFactory.dimFullName(dim);
      }

      return name;
   }

   private static String aestheticSlotName(AestheticRef aref) {
      return aref == null || aref.getDataRef() == null ? null : slotName(aref.getDataRef());
   }

   /** Cap on the color values reported by the aesthetic model; see collectColorValues. */
   private static final int MAX_COLOR_VALUES = 200;

   /**
    * The distinct values of {@code columnHeader} in the chart's OWN rendered dataset, as the strings a
    * {@code categoryColors} key must equal. Returns null when there is no dataset yet or the header is
    * not in it.
    *
    * The chart's dataset — not a worksheet browse — for two reasons. It already holds the values the
    * chart actually renders (date-grouped, filtered, ranked), so a key taken from here names a real
    * category rather than a raw column value the chart never shows. And stringifying with
    * {@code GTool.toString} matches {@code CategoricalColorFrame}'s own key function exactly, so the
    * value round-trips with no format agreement between the two sides.
    *
    * Insertion-ordered (LinkedHashSet) purely so the list is stable across calls; assignment order is
    * StyleBI's business and no caller may read meaning into the sequence.
    */
   ChartAestheticModel.ColorValues collectColorValues(RuntimeViewsheet rvs, String assemblyName,
                                                     String columnHeader)
   {
      if(columnHeader == null) {
         return null;
      }

      Optional<ViewsheetSandbox> boxOpt = rvs.getViewsheetSandbox();

      if(boxOpt.isEmpty()) {
         return null;
      }

      try {
         // Same unwrapping as fetchAssemblyData: the outer wrappers do not carry the aggregated columns.
         DataSet dset = fetchUnwrappedDataSet(boxOpt.get(), assemblyName);

         if(dset == null) {
            return null;
         }

         int col = -1;

         for(int c = 0; c < dset.getColCount(); c++) {
            if(columnHeader.equals(dset.getHeader(c))) {
               col = c;
               break;
            }
         }

         if(col < 0) {
            return null;
         }

         Set<String> values = new LinkedHashSet<>();
         int rowCount = dset.getRowCount();
         boolean truncated = false;

         for(int r = 0; r < rowCount; r++) {
            Object val = dset.getData(col, r);

            if(val == null) {
               continue;
            }

            String value = GTool.toString(val);

            // Membership BEFORE the cap check: a chart with exactly MAX distinct values over thousands of
            // rows is complete, and flagging it truncated because rows remain would tell the caller its
            // list might be missing something when it is not. `truncated` is only true once a value that
            // genuinely is not in the list has been found and could not be added, because the caller uses
            // it to decide whether an unlisted key is unverifiable or provably fake.
            if(values.contains(value)) {
               continue;
            }

            if(values.size() >= MAX_COLOR_VALUES) {
               truncated = true;
               break;
            }

            values.add(value);
         }

         return new ChartAestheticModel.ColorValues(new ArrayList<>(values), truncated);
      }
      catch(Exception ex) {
         // A read that cannot be made is not an error the caller can act on: the aesthetic model still
         // reports the color FIELD, and its consumer withholds the value-keyed parameters when the list
         // is absent. Failing the whole read here would take the mode information down with it.
         LOG.warn("Could not collect color values for {} on {}", columnHeader, assemblyName, ex);
         return null;
      }
   }

   /**
    * Classifies a single chart DataRef into either the dimensions or measures list.
    * VSDimensionRef (and subclasses) → DimensionFieldInfo with title from getFullName().
    * VSAggregateRef (and subclasses) → MeasureFieldInfo with title from getFullName().
    * Fields already present in {@code seen} (keyed by fullName) are skipped to avoid
    * duplicates when a field appears in multiple binding slots (e.g. axis and color aesthetic).
    */
   private void classifyChartRef(DataRef ref,
                                 List<DimensionFieldInfo> dimensions,
                                 List<MeasureFieldInfo> measures,
                                 Set<String> seen)
   {
      if(ref == null) {
         return;
      }

      if(ref instanceof VSDimensionRef dim) {
         if(seen.add(dim.getFullName())) {
            dimensions.add(WizFieldInfoFactory.createDimensionFieldInfo(dim));
         }
      }
      else if(ref instanceof VSAggregateRef agg) {
         if(seen.add(agg.getFullName())) {
            // Chart-specific: must use the chart variant (not createMeasureFieldInfo) so
            // discrete/secondaryY are copied from the real VSChartAggregateRef — this echo
            // feeds the wiz API response's `binding.measures[]`, which callers (e.g. the
            // wiz-services plugin) use to confirm secondaryY was actually applied.
            measures.add(WizFieldInfoFactory.createChartMeasureFieldInfo(agg));
         }
      }
   }

   private static void collectDimensionFieldInfos(DataRef[] refs,
                                                  List<DimensionFieldInfo> dimensions)
   {
      if(refs == null) {
         return;
      }

      for(DataRef ref : refs) {
         if(ref instanceof VSDimensionRef dim) {
            dimensions.add(WizFieldInfoFactory.createCrosstabDimensionFieldInfo(dim));
         }
      }
   }

   private static void collectMeasureFieldInfos(DataRef[] refs,
                                                List<MeasureFieldInfo> measures)
   {
      if(refs == null) {
         return;
      }

      for(DataRef ref : refs) {
         if(ref instanceof VSAggregateRef agg) {
            measures.add(WizFieldInfoFactory.createMeasureFieldInfo(agg));
         }
      }
   }

   /**
    * Collects dimensions from row/col headers and measures from aggregates of a crosstab.
    */
   private CreateViewsheetResult.FlatBinding collectCrosstabFlatBinding(VSCrosstabInfo cinfo) {
      List<DimensionFieldInfo> dimensions = new ArrayList<>();
      List<MeasureFieldInfo> measures = new ArrayList<>();

      collectDimensionFieldInfos(cinfo.getDesignRowHeaders(), dimensions);
      collectDimensionFieldInfos(cinfo.getDesignColHeaders(), dimensions);
      collectMeasureFieldInfos(cinfo.getDesignAggregates(), measures);

      if(dimensions.isEmpty() && measures.isEmpty()) {
         return null;
      }

      return new CreateViewsheetResult.FlatBinding(dimensions, measures, collectCrosstabSlots(cinfo));
   }

   /**
    * Resolved slot placement for a crosstab: row/col header dimensions and aggregate
    * measures. Measure refs are reported as their full aggregate name ("Sum(amount)")
    * to match the chart {@code measures} list and the rankingCol convention; dimensions
    * by field name.
    */
   static Map<String, Object> collectCrosstabSlots(VSCrosstabInfo cinfo) {
      Map<String, Object> slots = new LinkedHashMap<>();
      slots.put("rows", refSlotNames(cinfo.getDesignRowHeaders()));
      slots.put("cols", refSlotNames(cinfo.getDesignColHeaders()));
      slots.put("aggregates", refSlotNames(cinfo.getDesignAggregates()));
      return slots;
   }

   /**
    * Collects slot names from an arbitrary {@link DataRef} array, applying the same
    * field-name convention as {@link #slotName(DataRef)} (measures by full aggregate
    * name, dimensions by field name). Used for crosstab row/col/aggregate slots.
    */
   private static List<String> refSlotNames(DataRef[] refs) {
      List<String> names = new ArrayList<>();

      if(refs != null) {
         for(DataRef ref : refs) {
            if(ref != null) {
               names.add(slotName(ref));
            }
         }
      }

      return names;
   }

   /**
    * Extracts the scalar measure from a Gauge or Text output assembly's binding.
    * Returns a FlatBinding with an empty dimensions list and a single measure.
    */
   private CreateViewsheetResult.FlatBinding collectOutputFlatBinding(OutputVSAssembly assembly) {
      ScalarBindingInfo sbinfo = assembly.getScalarBindingInfo();

      if(sbinfo == null || sbinfo.getColumnValue() == null || sbinfo.getColumnValue().isEmpty()) {
         return null;
      }

      VSAggregateRef ref = new VSAggregateRef();
      ref.setColumnValue(sbinfo.getColumnValue());

      if(sbinfo.getAggregateValue() != null) {
         ref.setFormulaValue(sbinfo.getAggregateValue());
      }

      String secondaryColumn = sbinfo.getColumn2Value();

      if(secondaryColumn != null && !secondaryColumn.isEmpty()) {
         ref.setSecondaryColumnValue(secondaryColumn);
      }

      String nValueStr = sbinfo.getNValue();

      if(nValueStr != null && !nValueStr.isEmpty()) {
         try {
            int nValue = Integer.parseInt(nValueStr);

            if(nValue != 0) {
               ref.setN(nValue);
            }
         }
         catch(NumberFormatException ignored) {
            // Ignore non-numeric N values
         }
      }

      MeasureFieldInfo info = new MeasureFieldInfo();
      info.setField(sbinfo.getColumnValue());
      info.setFullName(ref.getFullName());
      info.setAggregateFormula(sbinfo.getAggregateValue());

      if(ref.getSecondaryColumnValue() != null) {
         info.setSecondaryField(ref.getSecondaryColumnValue());
      }

      if(ref.getN() != 0) {
         info.setNOrP(ref.getN());
      }

      Map<String, Object> slots = new LinkedHashMap<>();
      slots.put("value", ref.getFullName());

      return new CreateViewsheetResult.FlatBinding(List.of(), List.of(info), slots);
   }

   /**
    * Saves the viewsheet to the visualizations root folder.
    *
    * <p>If {@code existingIdentifier} is non-empty the viewsheet is written to that exact
    * entry (overwrite / update).  Otherwise a new UUID-named entry is created under
    * {@link WizVisualizationService#VISUALIZATION_ROOT_FOLDER_PATH}.
    *
    * @param vs                 the viewsheet to persist
    * @param existingIdentifier optional identifier returned from a previous call; may be null
    * @param user               the current user
    *
    * @return the {@link AssetEntry#toIdentifier() identifier} of the saved entry
    *
    * @throws Exception if the entry identifier is invalid or the repository save fails
    *
    * <p>Public so the in-place chart edits in {@link WizAutoBindingService} (set chart format /
    * colors) can commit their runtime mutation to the backing asset — {@code save_viewsheet}
    * reads the PERSISTED viewsheet, so an unpersisted runtime change (e.g. the chart title) is
    * otherwise silently dropped on save.
    */
   public String persistViewsheet(Viewsheet vs, String existingIdentifier, Principal user)
      throws Exception
   {
      // Action-level gate ("Visual Composer -> Data Viewsheet"): this is the shared save choke
      // point for every wiz viewsheet write (createViewsheet, setChartFormat/Colors, and any other
      // caller). setViewsheet below enforces the per-asset WRITE ACL, but NOT the composer action
      // right — without this a user denied viewsheet-composer access could still mutate and save a
      // viewsheet. Mirrors the createViewsheet gate.
      if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(Catalog.getCatalog().getString(
            "composer.authorization.permissionDenied"));
      }

      final AssetEntry entry;
      boolean created = false;

      if(!Tool.isEmptyString(existingIdentifier)) {
         entry = AssetEntry.createAssetEntry(existingIdentifier);

         if(entry == null) {
            throw new IllegalArgumentException("Cannot parse viewsheetIdentifier: " + existingIdentifier);
         }

         String existingPath = entry.getPath();

         // Accept both managed folders: ROOT holds session viewsheets, COMPONENTS holds standalone
         // saved visualizations (the Wiz Portal Visualizations tab). A reloaded saved viz being
         // re-bound in place (#75486) lives in COMPONENTS, so restricting to ROOT alone rejected
         // every saved-chart re-bind (mirrors the open endpoint's #3901 fix).
         if(existingPath == null ||
            !(existingPath.startsWith(WizVisualizationService.VISUALIZATION_ROOT_FOLDER_PATH + "/") ||
              existingPath.startsWith(WizVisualizationService.VISUALIZATION_COMPONENTS_FOLDER_PATH + "/")))
         {
            throw new IllegalArgumentException(
               "viewsheetIdentifier points outside the managed visualizations folder: " + existingPath);
         }
      }
      else {
         IdentityID pId = IdentityID.getIdentityIDFromKey(user.getName());
         AssetEntry folder = new AssetEntry(
            AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER,
            WizVisualizationService.VISUALIZATION_ROOT_FOLDER_PATH, null);

         inetsoft.uql.viewsheet.internal.WizUtil.ensureSessionRootFolder(engine, folder, user);

         String uuid = UUID.randomUUID().toString();
         String path = WizVisualizationService.VISUALIZATION_ROOT_FOLDER_PATH + "/" + uuid;
         entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, path, pId);
         created = true;
      }

      // A SAVED VISUALIZATION holds exactly one chart. Enforce that here, at the single write choke
      // point, rather than in each caller — see pruneSupersededCharts.
      if(entry.getPath() != null &&
         entry.getPath().startsWith(WizVisualizationService.VISUALIZATION_COMPONENTS_FOLDER_PATH + "/"))
      {
         pruneSupersededCharts(vs);
      }

      if(created) {
         // a conversation's chart is reachable by the user who creates it and nobody else; the
         // permission goes in first, so the chart never exists without it
         inetsoft.uql.viewsheet.internal.WizUtil.grantCreatorOnly(entry, user);
      }

      try {
         viewsheetService.setViewsheet(vs, entry, user, true, true);
      }
      catch(Exception | Error e) {
         if(created) {
            inetsoft.uql.viewsheet.internal.WizUtil.revokeCreatorOnly(entry);
         }

         throw e;
      }

      return entry.toIdentifier();
   }

   /**
    * Drop every NON-PRIMARY chart from a viewsheet that is about to be stored as a saved
    * visualization.
    *
    * <p>THE DEFECT THIS FIXES. A saved visualization IS one chart — that is the model the rest of
    * the product enforces: {@code ViewsheetRuntimeController#findChartAssembly} resolves an asset
    * to its FIRST ChartVSAssembly, and open/verify/reload all report that single assembly.
    *
    * <p>But re-binding a REOPENED saved visualization does not replace its chart. The general
    * create/rebind path DEMOTES the displaced primary ({@code setPrimary(false)}) and adds the new
    * assembly beside it; only the {@code skipExecution} (change-type) path also deletes it. That
    * retention is deliberate and correct for a SESSION viewsheet, which holds one historical card
    * per turn — but this same viewsheet is then handed to persistViewsheet, which writes back
    * whatever it contains. Re-bind a saved viz and the asset silently gains a second chart.
    *
    * <p>Observed live: a board's A1 chart, re-bound after a dataset regeneration, left its
    * superseded chart in the asset. Composing that board produced 6 chart assemblies for 5 tiles
    * and the PDF export failed its tile/caption count check. The orphan is invisible everywhere
    * else, because every other reader takes the first chart and stops.
    *
    * <p>Scoped deliberately:
    * <ul>
    *   <li>ONLY for the components folder. A session viewsheet in the root folder legitimately
    *       holds many charts, and pruning there would delete the user's history.</li>
    *   <li>ONLY charts. Anything else an asset carries (annotations, shapes) is left alone.</li>
    *   <li>ONLY when a primary chart is actually present. With no primary there is no basis for
    *       choosing a survivor, and guessing would risk deleting the real one — leave it whole and
    *       let the first-chart readers cope, exactly as before.</li>
    * </ul>
    */
   static void pruneSupersededCharts(Viewsheet vs) {
      Assembly[] assemblies = vs == null ? null : vs.getAssemblies();

      if(assemblies == null) {
         return;
      }

      boolean hasPrimaryChart = false;

      for(Assembly a : assemblies) {
         if(a instanceof ChartVSAssembly chart && chart.isPrimary()) {
            hasPrimaryChart = true;
            break;
         }
      }

      if(!hasPrimaryChart) {
         return;
      }

      for(Assembly a : assemblies) {
         if(a instanceof ChartVSAssembly chart && !chart.isPrimary()) {
            LOG.warn("Dropping superseded chart '{}' from a saved visualization: an asset in the " +
                     "components folder holds exactly one chart.", chart.getAbsoluteName());
            vs.removeAssembly(chart.getName());
         }
      }
   }

   /**
    * Creates a new assembly of the same type as {@code src}, bound to {@code vs} and renamed to
    * {@code name}, then copies the binding info directly from {@code src}. Used when the caller
    * already has a fully-configured temp assembly (from the wizard setup path) and only needs it
    * rehosted in a different viewsheet.
    */
   private VSAssembly rebindAssembly(Viewsheet vs, String name, VSAssembly src) {
      BiFunction<Viewsheet, String, VSAssembly> factory = ASSEMBLY_FACTORIES.get(src.getClass());

      if(factory == null) {
         LOG.warn("rebindAssembly: unsupported assembly type {}; falling back to null", src.getClass().getName());
         return null;
      }

      VSAssembly dest = factory.apply(vs, name);
      dest.setVSAssemblyInfo(src.getVSAssemblyInfo().clone());
      return dest;
   }

   private VSAssembly createAssembly(Viewsheet vs, String type, String name,
                                     VisualizationConfig config, String tname)
   {
      if(type == null) {
         return null;
      }

      VSAssembly vsAssembly;

      int chartType = getChartType(type);

      if(chartType >= 0) {
         vsAssembly = createChartAssembly(vs, name, chartType, config);
      }
      else {
         vsAssembly = switch(type) {
            case "table" -> createTableAssembly(vs, name, config);
            case "crosstab" -> createCrosstabAssembly(vs, name, config);
            case "gauge" -> createGaugeAssembly(vs, name);
            case "text" -> createTextAssembly(vs, name);
            case "image" -> createImageAssembly(vs, name, config);
            default -> null;
         };
      }

      if(vsAssembly != null && config != null && config.getDescription() != null &&
         !config.getDescription().isEmpty())
      {
         vsAssembly.getVSAssemblyInfo().setDescription(config.getDescription());
      }

      if(vsAssembly instanceof DataVSAssembly dataVSAssembly) {
         dataVSAssembly.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, tname));
      }
      else if(vsAssembly instanceof OutputVSAssembly outputVSAssembly && config.getBindingInfo() instanceof OutputBinding outputBinding) {
         ScalarBindingInfo sbinfo = outputVSAssembly.getScalarBindingInfo();

         if(sbinfo == null) {
            sbinfo = new ScalarBindingInfo();
            outputVSAssembly.setScalarBindingInfo(sbinfo);
         }

         sbinfo.setTableName(tname);

         if(outputBinding.getField() != null) {
            sbinfo.setColumnValue(outputBinding.getField().getField());

            if(outputBinding.getField().getAggregateFormula() != null) {
               sbinfo.setAggregateValue(outputBinding.getField().getAggregateFormula());
            }
         }
      }

      return vsAssembly;
   }

   /**
    * Returns the GraphTypes constant for chart types, or -1 for non-chart types.
    */
   private int getChartType(String type) {
      return switch(type) {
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
         case "contour_map" -> GraphTypes.CHART_MAP_CONTOUR;
         case "map" -> GraphTypes.CHART_MAP;
         default -> -1;
      };
   }

   private ChartVSAssembly createChartAssembly(Viewsheet vs, String name, int chartType,
                                               VisualizationConfig config)
   {
      ChartVSAssembly chart = new ChartVSAssembly(vs, name);
      chart.initDefaultFormat();
      VSChartInfo chartInfo = createVSChartInfo(chartType);
      chartInfo.setChartType(chartType);
      chart.setVSChartInfo(chartInfo);

      createGeoFields(config, chartInfo);

      if(config != null && config.getBindingInfo() instanceof ChartBinding binding) {
         applyChartBinding(chartInfo, binding, chartType);
         ChartBindingService.requireCalculatorShiftsLand(chartInfo);

         try(CategoricalColorFrameContext.Scope scope = CategoricalColorFrameContext.bind(vs)) {
            GraphUtil.fixVisualFrames(chartInfo);
         }

      }

      ChartDescriptor chartDescriptor = chart.getChartDescriptor();
      PlotDescriptor plotDescriptor = chartDescriptor.getPlotDescriptor();
      plotDescriptor.setValuesVisible(true);

      return chart;
   }

   private void createGeoFields(VisualizationConfig config, VSChartInfo chartInfo) {
      if(config != null && config.getLayers() != null) {
         for(Layer layerConfig : config.getLayers()) {
            if(layerConfig.getField() == null) {
               continue;
            }

            VSChartGeoRef geoRef = new VSChartGeoRef();
            geoRef.setGroupColumnValue(layerConfig.getField());
            GeographicOption geoOption = geoRef.getGeographicOption();

            if(layerConfig.getLayer() != null) {
               try {
                  int layerId = MapData.getLayer(layerConfig.getLayer());
                  geoOption.setLayerValue(String.valueOf(layerId));
               }
               catch(Exception e) {
                  throw new RuntimeException("Invalid layer '" + layerConfig.getLayer() +
                                                "': " + e.getMessage(), e);
               }
            }

            if(layerConfig.getMap() != null) {
               geoOption.getMapping().setType(layerConfig.getMap());
            }

            chartInfo.getGeoColumns().addAttribute(geoRef);
         }
      }
   }

   /**
    * Creates the appropriate VSChartInfo subclass for the given chart type.
    */
   private VSChartInfo createVSChartInfo(int chartType) {
      return switch(chartType) {
         case GraphTypes.CHART_STOCK -> new StockVSChartInfo();
         case GraphTypes.CHART_CANDLE -> new CandleVSChartInfo();
         case GraphTypes.CHART_RADAR, GraphTypes.CHART_FILL_RADAR -> new RadarVSChartInfo();
         case GraphTypes.CHART_TREE, GraphTypes.CHART_NETWORK, GraphTypes.CHART_CIRCULAR ->
            new RelationVSChartInfo();
         case GraphTypes.CHART_GANTT -> new GanttVSChartInfo();
         case GraphTypes.CHART_MAP, GraphTypes.CHART_MAP_CONTOUR -> new VSMapInfo();
         default -> new DefaultVSChartInfo();
      };
   }

   private void applyChartBinding(VSChartInfo chartInfo, ChartBinding binding, int chartType) {
      // Relation charts: Tree, Network, Circular Network
      if(chartInfo instanceof RelationVSChartInfo relationInfo) {
         if(binding.getX() != null) {
            for(SimpleFieldInfo f : binding.getX()) {
               chartInfo.addXField(createChartRef(f));
            }
         }

         if(binding.getY() != null) {
            for(SimpleFieldInfo f : binding.getY()) {
               chartInfo.addYField(createChartRef(f));
            }
         }

         // Edge aesthetics: color, shape, size
         if(binding.getColor() != null) {
            chartInfo.setColorField(createAestheticRef(binding.getColor()));
         }

         if(binding.getShape() != null) {
            chartInfo.setShapeField(createAestheticRef(binding.getShape()));
         }

         if(binding.getSize() != null) {
            chartInfo.setSizeField(createAestheticRef(binding.getSize()));
         }

         // Source / target node fields
         if(binding.getSource() != null) {
            relationInfo.setSourceField(createVSChartDimensionRef(binding.getSource()));
         }

         if(binding.getTarget() != null) {
            relationInfo.setTargetField(createVSChartDimensionRef(binding.getTarget()));
         }

         // Node aesthetics: color, size
         if(binding.getNode() != null) {
            ChartBinding.NodeBinding node = binding.getNode();

            if(node.getColor() != null) {
               relationInfo.setNodeColorField(createAestheticRef(node.getColor()));
            }

            if(node.getSize() != null) {
               relationInfo.setNodeSizeField(createAestheticRef(node.getSize()));
            }

            if(node.getText() != null) {
               relationInfo.setTextField(createAestheticRef(node.getText()));
            }
         }
      }
      // Map charts: Map, Contour Map (x=longitude, y=latitude)
      else if(chartInfo instanceof VSMapInfo mapInfo) {
         if(binding.getLongitude() != null) {
            for(SimpleFieldInfo f : binding.getLongitude()) {
               chartInfo.addXField(createChartRef(f));
            }
         }

         if(binding.getLatitude() != null) {
            for(SimpleFieldInfo f : binding.getLatitude()) {
               chartInfo.addYField(createChartRef(f));
            }
         }

         if(binding.getGeo() != null) {
            for(SimpleFieldInfo f : binding.getGeo()) {
               VSChartGeoRef geoRef = new VSChartGeoRef();
               geoRef.setGroupColumnValue(f.getField());
               mapInfo.addGeoField(geoRef);
            }
         }

         if(binding.getGroup() != null) {
            for(SimpleFieldInfo f : binding.getGroup()) {
               chartInfo.addGroupField(createChartRef(f));
            }
         }

         if(binding.getShape() != null && chartType == GraphTypes.CHART_MAP) {
            chartInfo.setShapeField(createAestheticRef(binding.getShape()));
         }

         if(binding.getSize() != null) {
            chartInfo.setSizeField(createAestheticRef(binding.getSize()));
         }

         if(binding.getText() != null) {
            chartInfo.setTextField(createAestheticRef(binding.getText()));
         }

         if(binding.getPath() != null && chartType == GraphTypes.CHART_MAP) {
            chartInfo.setPathField(createChartRef(binding.getPath()));
         }

         if(binding.getColor() != null) {
            chartInfo.setColorField(createAestheticRef(binding.getColor()));
         }
      }

      // Gantt chart: x/y are dimensions; start/end/milestone are date aesthetics
      else if(chartInfo instanceof GanttVSChartInfo ganttInfo) {
         if(binding.getX() != null) {
            for(SimpleFieldInfo f : binding.getX()) {
               chartInfo.addXField(createChartRef(f));
            }
         }

         if(binding.getY() != null) {
            for(SimpleFieldInfo f : binding.getY()) {
               chartInfo.addYField(createChartRef(f));
            }
         }

         if(binding.getStart() != null) {
            ganttInfo.setStartField(createVSChartDimensionRef(binding.getStart()));
         }

         if(binding.getEnd() != null) {
            ganttInfo.setEndField(createVSChartDimensionRef(binding.getEnd()));
         }

         if(binding.getMilestone() != null) {
            ganttInfo.setMilestoneField(createVSChartDimensionRef(binding.getMilestone()));
            AggregateInfo ainfo = chartInfo.getAggregateInfo();
            AttributeRef attr = new AttributeRef(null, binding.getMilestone().getField());
            ainfo.addGroup(new GroupRef(attr));
            VSEventUtil.fixAggInfoByConvertRef(ainfo, VSEventUtil.CONVERT_TO_MEASURE,
                                               binding.getMilestone().getField());
         }
      }
      // Stock chart: x/y + high/low/close/open + color/text only (no shape/size)
      // Candle chart: x/y + high/low/close/open + color/shape/size/text
      else if(chartInfo instanceof CandleVSChartInfo candleInfo) {
         if(binding.getX() != null) {
            for(SimpleFieldInfo f : binding.getX()) {
               chartInfo.addXField(createChartRef(f));
            }
         }

         if(binding.getY() != null) {
            for(SimpleFieldInfo f : binding.getY()) {
               chartInfo.addYField(createChartRef(f));
            }
         }

         if(binding.getColor() != null) {
            chartInfo.setColorField(createAestheticRef(binding.getColor()));
         }

         if(binding.getText() != null) {
            chartInfo.setTextField(createAestheticRef(binding.getText()));
         }

         if(binding.getHigh() != null) {
            candleInfo.setHighField(createVSChartAggregateRef(binding.getHigh()));
         }

         if(binding.getLow() != null) {
            candleInfo.setLowField(createVSChartAggregateRef(binding.getLow()));
         }

         if(binding.getClose() != null) {
            candleInfo.setCloseField(createVSChartAggregateRef(binding.getClose()));
         }

         if(binding.getOpen() != null) {
            candleInfo.setOpenField(createVSChartAggregateRef(binding.getOpen()));
         }

         if(chartType == GraphTypes.CHART_CANDLE) {
            if(binding.getShape() != null) {
               chartInfo.setShapeField(createAestheticRef(binding.getShape()));
            }

            if(binding.getSize() != null) {
               chartInfo.setSizeField(createAestheticRef(binding.getSize()));
            }
         }
      }
      // TreeMap group: Tree Map, Sun Burst, Circle Packing, Icicle
      // x (dimension), y (measure), t (dimension hierarchy → added to X)
      else if(isTreeMapChartType(chartType)) {
         if(binding.getX() != null) {
            for(SimpleFieldInfo f : binding.getX()) {
               chartInfo.addXField(createChartRef(f));
            }
         }

         if(binding.getY() != null) {
            for(SimpleFieldInfo f : binding.getY()) {
               chartInfo.addYField(createChartRef(f));
            }
         }

         if(binding.getT() != null) {
            for(DimensionFieldInfo f : binding.getT()) {
               chartInfo.addXField(createVSChartDimensionRef(f));
            }
         }

         if(binding.getColor() != null) {
            chartInfo.setColorField(createAestheticRef(binding.getColor()));
         }

         if(binding.getShape() != null) {
            chartInfo.setShapeField(createAestheticRef(binding.getShape()));
         }

         if(binding.getSize() != null) {
            chartInfo.setSizeField(createAestheticRef(binding.getSize()));
         }

         if(binding.getText() != null) {
            chartInfo.setTextField(createAestheticRef(binding.getText()));
         }

         if(binding.getPath() != null) {
            chartInfo.setPathField(createChartRef(binding.getPath()));
         }

         // #treemap-heal: the x/y-based construction above is not what SeparateGraphGenerator's
         // treemap-family branch reads at render time — it reads the hierarchy dims only from the
         // GROUP slot (SeparateGraphGenerator:452-457), so a chart left with dims on x/y and an
         // empty group renders as an empty cartesian layout. Re-slot now so the asset that gets
         // persisted is durable across save/reopen, not just correct for this first render.
         normalizeTreemapBindingToGroup(chartInfo);
      }
      else {
         // Default: Bar, 3D Bar, Area, Point, Step Area, Interval, Line, Step Line, Jump Line,
         //          Pie, 3D Pie, Donut, Radar, Filled Radar, Boxplot, Waterfall, Pareto,
         //          Marimekko, Funnel, Scatter Contour
         if(binding.getX() != null) {
            for(SimpleFieldInfo f : binding.getX()) {
               chartInfo.addXField(createChartRef(f));
            }
         }

         if(binding.getY() != null) {
            for(SimpleFieldInfo f : binding.getY()) {
               chartInfo.addYField(createChartRef(f));
            }
         }

         if(binding.getGroup() != null && chartType != GraphTypes.CHART_FUNNEL &&
            chartType != GraphTypes.CHART_BOXPLOT && chartType != GraphTypes.CHART_WATERFALL &&
            chartType != GraphTypes.CHART_PARETO)
         {
            for(SimpleFieldInfo f : binding.getGroup()) {
               chartInfo.addGroupField(createChartRef(f));
            }
         }

         if(binding.getColor() != null) {
            chartInfo.setColorField(createAestheticRef(binding.getColor()));
         }

         if(binding.getShape() != null && chartType != GraphTypes.CHART_SCATTER_CONTOUR) {
            chartInfo.setShapeField(createAestheticRef(binding.getShape()));
         }

         if(binding.getSize() != null && chartType != GraphTypes.CHART_MEKKO) {
            chartInfo.setSizeField(createAestheticRef(binding.getSize()));
         }

         if(binding.getText() != null) {
            chartInfo.setTextField(createAestheticRef(binding.getText()));
         }

         if(binding.getPath() != null && (chartType == GraphTypes.CHART_LINE ||
            chartType == GraphTypes.CHART_STEP || chartType == GraphTypes.CHART_JUMP))
         {
            chartInfo.setPathField(createChartRef(binding.getPath()));
         }
      }

      // A measure's secondaryY (set above via createVSChartAggregateRef) creates a second,
      // independently-scaled Scale (DefaultGraphGenerator.fixCoordProperties splits y-fields into
      // yfields/y2fields and calls coord.setYScale2(...) on ONE shared coordinate) whenever the two
      // measures are on ONE shared coordinate to begin with. AbstractChartInfo.separated defaults to
      // true, which routes rendering through SeparateGraphGenerator instead — a small-multiples
      // renderer giving each measure its OWN independent panel/coordinate, so there is no shared
      // plot for a second scale to attach to at all (confirmed live: the secondaryY measure got its
      // own single-axis panel, the primary measure another, untouched — two panels, not one
      // dual-axis plot). Forcing separated=false switches to DefaultGraphGenerator, which supports a
      // real two-scale coordinate.
      //
      // Once on that shared coordinate, RectCoord.createAxis() already keeps BOTH y-axes visible by
      // default: it gates the second axis on `yscale.getAxisSpec().getAxisStyle() & AXIS_SINGLE2`,
      // and AxisSpec's own default style (AXIS_DOUBLE = 0x3) already satisfies that check (0x3 & 0x12
      // != 0) with no further configuration. Do NOT also set labelOnSecondaryAxis anywhere (chart- or
      // ref-level) to "help" — that flag ORs in AXIS_LABEL_OPPOSITE_SIDE (0x10), and RectCoord hides
      // the PRIMARY axis's own labels whenever that bit is set (`(style & 0x10) == 0` gates
      // yaxis1.setLabelVisible), regardless of which descriptor it came from. That flag exists for a
      // DIFFERENT, mutually exclusive case — relocating a single measure's labels to the right and
      // hiding the original position entirely (e.g. Pareto's percentage axis, per its own Bug #74171
      // comment) — not for a genuine two-axis combo chart, which needs BOTH axes' own labels intact.
      boolean hasSecondaryY = false;
      ChartRef[] yfields = chartInfo.getYFields();

      if(yfields != null) {
         for(ChartRef f : yfields) {
            if(f instanceof VSChartAggregateRef agg && agg.isSecondaryY()) {
               hasSecondaryY = true;
               break;
            }
         }
      }

      if(hasSecondaryY) {
         chartInfo.setSeparatedGraph(false);
      }
   }

   private boolean isTreeMapChartType(int chartType) {
      return chartType == GraphTypes.CHART_TREEMAP ||
         chartType == GraphTypes.CHART_SUNBURST ||
         chartType == GraphTypes.CHART_CIRCLE_PACKING ||
         chartType == GraphTypes.CHART_ICICLE;
   }

   /**
    * Re-slot a mis-structured treemap-family chart so it renders durably. Treemaps
    * (and sunburst/circle-packing/icicle) render from the GROUP slot; a chart built with the
    * hierarchy dims on the X slot and an empty group renders as an empty cartesian chart on
    * reopen. This moves any X/Y dimension fields into the group slot and ensures the size
    * aesthetic is set, mirroring ChangeChartTypeProcessor.copyToTreemap. Idempotent: a no-op
    * when the group slot already carries dims (a correctly-built treemap) or when the chart is
    * not a treemap-family type.
    */
   public void normalizeTreemapBindingToGroup(VSChartInfo info) {
      if(info == null || !isTreeMapChartType(info.getChartType())) {
         return;
      }

      ChartRef[] groupFields = info.getGroupFields();

      if(groupFields != null && groupFields.length > 0) {
         // Already correctly structured — either a correctly-built treemap, or one already
         // healed by a prior call. Never disturb a populated group slot.
         return;
      }

      List<ChartRef> dims = new ArrayList<>();
      List<ChartRef> measures = new ArrayList<>();
      collectTreemapDimsAndMeasures(info.getXFields(), dims, measures);
      collectTreemapDimsAndMeasures(info.getYFields(), dims, measures);

      if(dims.isEmpty()) {
         // Nothing to re-slot (e.g. an empty binding, or x/y hold only measures).
         return;
      }

      info.removeXFields();
      info.removeYFields();
      dims.forEach(info::addGroupField);

      if(info.getSizeField() == null && !measures.isEmpty()) {
         AestheticRef aref = new VSAestheticRef();
         aref.setDataRef(measures.get(0));
         aref.setVisualFrame(new LinearSizeFrame());
         info.setSizeField(aref);
      }
   }

   /** Split {@code fields} into dimension vs. measure refs, per ChangeChartTypeProcessor.copyToTreemap. */
   private void collectTreemapDimsAndMeasures(ChartRef[] fields, List<ChartRef> dims,
                                              List<ChartRef> measures)
   {
      if(fields == null) {
         return;
      }

      for(ChartRef field : fields) {
         if(field == null) {
            continue;
         }

         if(field instanceof XAggregateRef) {
            measures.add(field);
         }
         else {
            dims.add(field);
         }
      }
   }

   private AestheticRef createAestheticRef(SimpleFieldInfo field) {
      VSAestheticRef ref = new VSAestheticRef();
      ref.setDataRef(createChartRef(field));
      return ref;
   }

   private TableVSAssembly createTableAssembly(Viewsheet vs, String name,
                                               VisualizationConfig config)
   {
      TableVSAssembly table = new TableVSAssembly(vs, name);
      table.initDefaultFormat();

      if(config != null && config.getBindingInfo() instanceof TableBinding binding
         && binding.getDetails() != null)
      {
         ColumnSelection columns = new ColumnSelection();

         for(SimpleFieldInfo field : binding.getDetails()) {
            AttributeRef attr = new AttributeRef(null, field.getField());

            if(field.getType() != null) {
               attr.setDataType(field.getType());
            }

            ColumnRef col = new ColumnRef(attr);

            // Column visibility: null = default (visible); false hides the column.
            if(field.getVisible() != null) {
               col.setVisible(field.getVisible());
            }

            columns.addAttribute(col);
         }

         table.setColumnSelection(columns);
      }

      return table;
   }

   /**
    * Build a human-readable title like "Sum(amount) by sales_stage, name" from a grid binding's
    * measures + dimensions, so a crosstab/chart reads like a real visualization instead of showing
    * StyleBI's bland default "Table"/"Chart". The plugin create path (unlike the interactive
    * wizard's VSWizardBindingHandler) does not otherwise title these assemblies. Returns null when
    * there's nothing to build from (caller then leaves the default).
    */
   private static String buildGridTitle(DataRef[] measures, DataRef[] cols, DataRef[] rows) {
      return buildGridTitle(measures, cols, rows, true);
   }

   /**
    * @param useCaptions true to name a field by its caption (the title the user gave it) when it
    *                    has a non-blank one, false to always use the raw {@code toView()} name.
    */
   private static String buildGridTitle(DataRef[] measures, DataRef[] cols, DataRef[] rows,
                                        boolean useCaptions)
   {
      StringBuilder meas = new StringBuilder();

      if(measures != null) {
         for(DataRef m : measures) {
            String v = m == null ? null : titleName(m, useCaptions);

            if(v != null && !v.isEmpty()) {
               if(meas.length() > 0) { meas.append(", "); }
               meas.append(v);
            }
         }
      }

      StringBuilder dims = new StringBuilder();

      for(DataRef[] group : new DataRef[][]{ cols, rows }) {
         if(group == null) { continue; }

         for(DataRef d : group) {
            String v = d == null ? null : titleName(d, useCaptions);

            if(v != null && !v.isEmpty()) {
               if(dims.length() > 0) { dims.append(", "); }
               dims.append(v);
            }
         }
      }

      if(meas.length() > 0 && dims.length() > 0) { return meas + " by " + dims; }
      if(meas.length() > 0) { return meas.toString(); }
      if(dims.length() > 0) { return dims.toString(); }
      return null;
   }

   private static String titleName(DataRef ref, boolean useCaptions) {
      if(useCaptions) {
         String caption = null;

         if(ref instanceof VSAggregateRef aggr) {
            caption = aggr.getCaption();
         }
         else if(ref instanceof VSDimensionRef dim) {
            caption = dim.getCaption();
         }

         if(caption != null && !caption.isBlank()) {
            return caption;
         }
      }

      return ref.toView();
   }

   /**
    * The binding-derived title ("Sum(amount) by sales_stage") a chart gets when it has no title of its
    * own, or null when its binding offers nothing to derive one from. Gathers refs the same way
    * collectChartFlatBinding does, x/y/group PLUS aesthetics, because for some types (e.g. treemap)
    * the measure lives on the size aesthetic, not in getBindingRefs.
    */
   static String deriveChartTitle(ChartVSAssembly chart) {
      return deriveChartTitle(chart, true);
   }

   /**
    * @param useCaptions false to derive from the raw field names, the way a title stored before
    *                    captions were used (or before a caption edit) was derived.
    */
   static String deriveChartTitle(ChartVSAssembly chart, boolean useCaptions) {
      VSChartInfo titleInfo = chart.getVSChartInfo();

      if(titleInfo == null) {
         return null;
      }

      List<DataRef> titleCandidates = new ArrayList<>();
      ChartRef[] titleRefs = titleInfo.getBindingRefs(false);

      if(titleRefs != null) {
         Collections.addAll(titleCandidates, titleRefs);
      }

      for(AestheticRef aref : new AestheticRef[]{
         titleInfo.getColorField(), titleInfo.getShapeField(),
         titleInfo.getSizeField(), titleInfo.getTextField()
      }) {
         if(aref != null && aref.getDataRef() != null) {
            titleCandidates.add(aref.getDataRef());
         }
      }

      List<DataRef> chartMeasures = new ArrayList<>();
      List<DataRef> chartDims = new ArrayList<>();
      Set<String> titleSeen = new HashSet<>();

      for(DataRef cr : titleCandidates) {
         if(cr == null) {
            continue;
         }

         if(cr instanceof VSAggregateRef && titleSeen.add("m:" + cr.getName())) {
            chartMeasures.add(cr);
         }
         else if(cr instanceof VSDimensionRef && titleSeen.add("d:" + cr.getName())) {
            chartDims.add(cr);
         }
      }

      return buildGridTitle(
         chartMeasures.toArray(new DataRef[0]), null, chartDims.toArray(new DataRef[0]),
         useCaptions);
   }

   /** Set a derived display title on a titled assembly (crosstab/table); no-op on blank input. */
   private void applyGridTitle(VSAssembly assembly, String title) {
      if(title == null || title.isEmpty()
         || !(assembly.getVSAssemblyInfo() instanceof inetsoft.uql.viewsheet.internal.TitledVSAssemblyInfo ti))
      {
         return;
      }

      // Only fill in StyleBI's bland placeholder titles ("Chart"/"Table") or a blank — never
      // override a title that was already set to something meaningful (e.g. a chart the recommender
      // titled). This keeps the fix to genuinely-untitled assemblies (treemap, crosstab, table).
      String current = ti.getTitleValue();

      if(current == null || current.isEmpty()
         || "Chart".equals(current) || "Table".equals(current))
      {
         ti.setTitleValue(title);
      }
   }

   private CrosstabVSAssembly createCrosstabAssembly(Viewsheet vs, String name,
                                                     VisualizationConfig config)
   {
      CrosstabVSAssembly crosstab = new CrosstabVSAssembly(vs, name);
      // Chat-generated crosstabs default to Shrink to Fit = true (bug #76316, UD-003); the
      // server default (TableDataVSAssemblyInfo) is false, which looks cramped/misaligned
      // for AI-authored crosstabs shown in the chat panel.
      crosstab.getCrosstabInfo().setShrinkValue(true);

      if(config != null && config.getBindingInfo() instanceof CrosstabBinding binding) {
         VSCrosstabInfo cinfo = crosstab.getVSCrosstabInfo();
         DataRef[] rows = null, cols = null, aggrs = null;

         if(binding.getRows() != null) {
            rows = binding.getRows().stream()
               .map(this::createVSDimensionRef)
               .toArray(DataRef[]::new);
            cinfo.setDesignRowHeaders(rows);
         }

         if(binding.getCols() != null) {
            cols = binding.getCols().stream()
               .map(this::createVSDimensionRef)
               .toArray(DataRef[]::new);
            cinfo.setDesignColHeaders(cols);
         }

         if(binding.getAggregates() != null) {
            aggrs = binding.getAggregates().stream()
               .map(this::createVSAggregateRef)
               .toArray(DataRef[]::new);
            cinfo.setDesignAggregates(aggrs);
         }

         // Crosstab-level percentage direction (paired with a PERCENT calculateInfo). Optional.
         if(binding.getPercentageByValue() != null && !binding.getPercentageByValue().isEmpty()) {
            cinfo.setPercentageByValue(binding.getPercentageByValue());
         }

         crosstab.setVSCrosstabInfo(cinfo);

         // Replace the bland default "Table" title with a binding-derived one (e.g.
         // "Sum(amount) by sales_stage, name") so the crosstab reads like a real visualization.
         applyGridTitle(crosstab, buildGridTitle(aggrs, cols, rows));
      }

      return crosstab;
   }

   private GaugeVSAssembly createGaugeAssembly(Viewsheet vs, String name)
   {
      GaugeVSAssembly assembly = new GaugeVSAssembly(vs, name);
      assembly.initDefaultFormat();
      return assembly;
   }

   private TextVSAssembly createTextAssembly(Viewsheet vs, String name)
   {
      TextVSAssembly assembly = new TextVSAssembly(vs, name);
      assembly.initDefaultFormat();
      return assembly;
   }

   private ImageVSAssembly createImageAssembly(Viewsheet vs, String name,
                                               VisualizationConfig config)
   {
      ImageVSAssembly image = new ImageVSAssembly(vs, name);
      image.initDefaultFormat();

      if(config != null && config.getBindingInfo() instanceof ImageBinding binding
         && binding.getImage() != null)
      {
         image.setValue(binding.getImage());
      }

      return image;
   }

   private ChartRef createChartRef(SimpleFieldInfo field) {
      if(field instanceof MeasureFieldInfo measure) {
         return createVSChartAggregateRef(measure);
      }

      return createVSChartDimensionRef(field instanceof DimensionFieldInfo dim ? dim : null, field);
   }

   VSChartAggregateRef createVSChartAggregateRef(MeasureFieldInfo field) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setColumnValue(field.getField());

      if(field.getAggregateFormula() != null) {
         ref.setFormulaValue(field.getAggregateFormula());
      }

      if(field.getSecondaryField() != null) {
         ref.setSecondaryColumnValue(field.getSecondaryField());
      }

      // Nth/Pth parameter (NthLargest/NthSmallest/NthMostFrequent/PthPercentile). Without it the
      // explicit chart binding silently fell back to the formula's default N (1).
      if(field.getNOrP() != null) {
         ref.setN(field.getNOrP());
      }

      if(field.getCalculateInfo() != null) {
         Calculator calc = field.getCalculateInfo().toCalculator();

         if(calc != null) {
            ref.setCalculator(calc);
         }
      }

      // discrete / secondaryY applied independently (matching the editor); dropped here before this fix.
      ref.setDiscrete(field.isDiscrete());
      ref.setSecondaryY(field.isSecondaryY());

      return ref;
   }

   private VSChartDimensionRef createVSChartDimensionRef(DimensionFieldInfo field) {
      return createVSChartDimensionRef(field, field);
   }

   private VSChartDimensionRef createVSChartDimensionRef(DimensionFieldInfo dim, SimpleFieldInfo base) {
      VSChartDimensionRef ref = new VSChartDimensionRef();
      ref.setGroupColumnValue(base.getField());

      if(base.getOrder() != null) {
         ref.setOrder(base.getOrder());
      }

      // Explicit-binding manual sort order. The auto-binding path applies this via
      // WizAutoBindingService.applyFieldConfig, but the explicit apply path (used for funnel/pareto/
      // hierarchy and every other recommender-bypassed chart) never did — so a caller-supplied
      // manualOrder was silently ignored and the dimension reverted to its default sort. Mirror the
      // auto path: set the manual order list when present (pair with order == 8 = manual).
      if(dim != null && dim.getManualOrder() != null && !dim.getManualOrder().isEmpty()) {
         ref.setManualOrderList(new java.util.ArrayList<>(dim.getManualOrder()));
      }

      // The declared type, for EVERY explicit dimension — not only the numeric-bin one that used to be
      // its sole setter (further down, where it was needed to make applyNumericBin work).
      //
      // Leaving it unset does not break the DATA: setDateLevelValue below drives the grouping, so a
      // Year-grouped chart renders correctly. It breaks everything that later asks what this dimension
      // IS. VSDimensionRef.isDateTime() reads getDataType(), so an unset type made a genuine date
      // dimension look non-date, and the binding ECHO built from it lost both halves of its identity:
      // `dateGroupLevel` came back null (applyDateGroup's date guard failed) and `fullName` came back
      // "due_date" instead of "Year(due_date)" (getFullName() never reached its date-qualifying branch).
      //
      // Downstream that reads as a different chart: a sunburst over TWO years reported
      // `single_value: "due_date has a single value ()"`, because the facts builder could not match the
      // echoed "due_date" to the actual "Year(due_date)" column. The plugin now tolerates the bad echo
      // (stylebi-wiz #1497), but the echo was the thing that was wrong.
      if(base.getType() != null && !base.getType().isEmpty()) {
         ref.setDataType(base.getType());
      }

      if(dim != null && dim.getDateGroupLevel() != null) {
         ref.setDateLevelValue(String.valueOf(getDateGroupLevel(dim.getDateGroupLevel())));
         ref.setTimeSeries(dim.isTimeSeries());
      }

      if(dim != null && dim.getRanking() != null) {
         Ranking ranking = dim.getRanking();
         ref.setRankingNValue(String.valueOf(ranking.getRankingN()));
         ref.setRankingColValue(ranking.getRankingCol());
         ref.setRankingOptionValue(String.valueOf(ranking.getOptionValue()));
         // group-non-ranked-as-Others (core to Pareto); dropped here before this fix.
         ref.setGroupOthersValue(String.valueOf(ranking.isGroupOthers()));
      }

      if(dim != null && dim.getSortByCol() != null && !dim.getSortByCol().isEmpty()) {
         ref.setSortByColValue(dim.getSortByCol());
      }

      if(dim != null && dim.isNumericBin()) {
         // dataType is set unconditionally above; applyNumericBin still depends on it being present.
         WizardRecommenderUtil.applyNumericBin(ref);
      }

      return ref;
   }

   private VSDimensionRef createVSDimensionRef(DimensionFieldInfo field) {
      VSDimensionRef ref = new VSDimensionRef();
      ref.setGroupColumnValue(field.getField());

      if(field.getType() != null && !field.getType().isEmpty()) {
         ref.setDataType(field.getType());
      }

      if(field.getOrder() != null) {
         ref.setOrder(field.getOrder());
      }

      if(field.getDateGroupLevel() != null) {
         ref.setDateLevelValue(String.valueOf(getDateGroupLevel(field.getDateGroupLevel())));
         ref.setTimeSeries(field.isTimeSeries());
      }

      if(field.getRanking() != null) {
         Ranking ranking = field.getRanking();
         ref.setRankingNValue(String.valueOf(ranking.getRankingN()));
         ref.setRankingColValue(ranking.getRankingCol());
         ref.setRankingOptionValue(String.valueOf(ranking.getOptionValue()));
         ref.setGroupOthersValue(String.valueOf(ranking.isGroupOthers()));
      }

      if(field.getSortByCol() != null && !field.getSortByCol().isEmpty()) {
         ref.setSortByColValue(field.getSortByCol());
      }

      if(field.getManualOrder() != null && !field.getManualOrder().isEmpty()) {
         ref.setManualOrderList(new java.util.ArrayList<>(field.getManualOrder()));
      }

      // Crosstab subtotal visibility for this row/col dimension.
      if(field.getSummarize() != null) {
         ref.setSubTotalVisibleValue(String.valueOf(field.getSummarize()));
      }

      return ref;
   }

   private VSAggregateRef createVSAggregateRef(MeasureFieldInfo field) {
      VSAggregateRef ref = new VSAggregateRef();
      ref.setColumnValue(field.getField());

      if(field.getAggregateFormula() != null) {
         ref.setFormulaValue(field.getAggregateFormula());
      }

      if(field.getSecondaryField() != null) {
         ref.setSecondaryColumnValue(field.getSecondaryField());
      }

      // Nth/Pth parameter (NthLargest/NthSmallest/NthMostFrequent/PthPercentile). Previously not
      // applied on the crosstab path, so an N/P edit was silently dropped.
      if(field.getNOrP() != null) {
         ref.setN(field.getNOrP());
      }

      if(field.getCalculateInfo() != null) {
         Calculator calc = field.getCalculateInfo().toCalculator();

         if(calc != null) {
            ref.setCalculator(calc);
         }
      }

      // Crosstab percentage display for this aggregate.
      if(field.getPercentage() != null) {
         ref.setPercentageOption(percentageOption(field.getPercentage()));
      }

      return ref;
   }

   /**
    * Map a wiz percentage name to the XConstants percentage option; unknown/"none" → NONE.
    */
   private static int percentageOption(String percentage) {
      if(percentage == null) {
         return XConstants.PERCENTAGE_NONE;
      }

      return switch(percentage.trim().toLowerCase()) {
         case "grandtotal" -> XConstants.PERCENTAGE_OF_GRANDTOTAL;
         case "group" -> XConstants.PERCENTAGE_OF_GROUP;
         default -> XConstants.PERCENTAGE_NONE;
      };
   }

   /**
    * Builds a VSAggregateRef from MeasureFieldInfo and returns its fullName.
    * This ensures consistent fullName generation across the codebase.
    */
   private String buildVSAggregateRefFullName(MeasureFieldInfo measure) {
      return buildVSAggregateRefFullName(
         measure.getField(),
         measure.getAggregateFormula(),
         measure.getSecondaryField(),
         measure.getNOrP());
   }

   /**
    * Builds a VSAggregateRef from individual parameters and returns its fullName.
    * This ensures consistent fullName generation across the codebase.
    *
    * @param columnValue    the primary column/field name
    * @param formulaValue   the aggregate formula (e.g., "Sum", "Average")
    * @param secondaryField the secondary field name for two-column formulas (may be null)
    * @param nOrP           the N or P parameter for Nth/Percentile formulas (may be null)
    *
    * @return the computed fullName from VSAggregateRef
    */
   private static String buildVSAggregateRefFullName(String columnValue, String formulaValue,
                                                    String secondaryField, Integer nOrP)
   {
      VSAggregateRef ref = new VSAggregateRef();
      ref.setColumnValue(columnValue);

      if(formulaValue != null) {
         ref.setFormulaValue(formulaValue);
      }

      if(secondaryField != null) {
         ref.setSecondaryColumnValue(secondaryField);
      }

      if(nOrP != null) {
         ref.setN(nOrP);
      }

      return ref.getFullName();
   }

   public static int getDateGroupLevel(String level) {
      return WizDateLevelUtil.getDateGroupLevel(level);
   }

   /**
    * Converts an integer date level constant (from XConstants/DateRangeRef) back to
    * the human-readable name used by the Wiz AI service (e.g., "year", "month").
    * This is the reverse of {@link #getDateGroupLevel(String)}.
    *
    * @param level the integer date level constant
    *
    * @return the human-readable name, or null if level is NONE_DATE_GROUP or unrecognized
    */
   public static String getDateGroupLevelName(int level) {
      return WizDateLevelUtil.getDateGroupLevelName(level);
   }

   /**
    * Returns the first assembly marked as primary in the viewsheet, or null if none exists.
    */
   private VSAssembly findPrimaryAssembly(Viewsheet vs) {
      Assembly[] assemblies = vs.getAssemblies();

      if(assemblies == null) {
         return null;
      }

      for(Assembly a : assemblies) {
         if(a instanceof VSAssembly vsAssembly && vsAssembly.isPrimary()) {
            return vsAssembly;
         }
      }

      return null;
   }

   /**
    * Applies base conditions from the condition model to the VS assembly.
    * Only base conditions are applied here; aggregate conditions require pushing to worksheet.
    *
    * @param warnings collects the conditions the request asked for that did not make it into the
    *                 applied filter. A dropped condition WIDENS the result rather than emptying it, so
    *                 the chart looks perfectly normal while answering a question nobody asked — the
    *                 caller has no way to detect it and no way to reconstruct it afterwards.
    */
   private void applyConditionModel(VSAssembly assembly, VisualizationConditionModel conditionModel,
                                    List<ApplyWarning> warnings, ViewsheetSandbox box)
   {
      // The model itself is the boundary: absent means the request said nothing about conditions and
      // whatever the assembly carries must be left alone, present means it IS the complete new
      // condition state. Within a present model an empty list and a null list say the same thing —
      // "no conditions" — matching hasAggregateConditions(), and both must therefore CLEAR. Treating
      // an empty list as "nothing to do" is what made "delete this filter" a silent no-op that still
      // reported success.
      if(conditionModel == null) {
         return;
      }

      // THE BUG THIS FIXES. `DataVSAssembly` and `OutputVSAssembly` (Gauge, Text -- the shape wiz's
      // own recommender builds for a zero-dimension "bare aggregate" chart, see
      // WizAutoBindingService.recommendationToVisualization / VSGaugeRecommendation) are SIBLING
      // hierarchies that each independently implement DynamicBindableVSAssembly, the interface that
      // actually owns getPreConditionList()/setPreConditionList() (see
      // OutputVSAssemblyInfo.setPreConditionList0, identical to DataVSAssemblyInfo's). Gating on the
      // narrower DataVSAssembly type excluded every Output assembly from ever receiving a filter --
      // confirmed live: a chart with no dimension bound (rendered as a "gauge") silently kept its
      // pre-filter row count while the identical conditionModel correctly reduced an otherwise-identical
      // chart with one dimension bound. applyHighlight, right below this method, already treats Output
      // assemblies as legitimate condition targets (see its "null is acceptable (e.g. output
      // assemblies)" comment) -- this method alone was never updated to match.
      if(!(assembly instanceof DynamicBindableVSAssembly dataAssembly)) {
         LOG.warn("Cannot apply condition to assembly type: {}", assembly.getClass().getSimpleName());
         addWarning(warnings, "filter",
            "This visualization type does not support filters, so the requested filter was not applied.");
         return;
      }

      // Resolve the assembly's candidate condition fields so condition values can be coerced
      // to each field's data type (see buildConditionItem).
      ColumnSelection columns = VSUtil.getBaseColumns(dataAssembly, true);

      // A leaf naming a column the assembly does not have becomes an inert condition: the engine
      // ignores it, every row stays, and the call reports the filter as applied. Refuse it here.
      List<VisualizationConditionModel.ConditionNode> baseNodes =
         checkBaseConditionFields(conditionModel.getBaseConditions(), columns, warnings);

      // A value that cannot be a value of the column's type, or an expression that cannot be
      // evaluated, is just as inert as an unknown column: refuse or disclose it here.
      baseNodes = checkBaseConditionValues(baseNodes, columns, warnings);
      checkConditionExpressions(baseNodes, box, VSAQuery::evaluateConditionExpression, warnings);

      if(baseNodes != conditionModel.getBaseConditions()) {
         VisualizationConditionModel checked = new VisualizationConditionModel();
         checked.setBaseConditions(baseNodes);
         checked.setAggregateConditions(conditionModel.getAggregateConditions());
         conditionModel = checked;
      }

      ConditionList conditions = buildConditionList(conditionModel, columns, warnings);

      if(!canApplyConditions(conditions, conditionModel.getBaseConditions(), "base", warnings)) {
         return;
      }

      // An empty ConditionList is normalized to null by setPreConditionList0, which is what clears the
      // filter and flags INPUT_DATA_CHANGED so the chart re-executes.
      dataAssembly.setPreConditionList(conditions);
   }

   /**
    * Checks each base (non-aggregate) leaf's field against the assembly's candidate condition
    * columns. A name {@code columns.getAttribute(name, false)} finds (including the entity-qualified
    * form) is kept. Otherwise a unique case-insensitive match is rewritten to the real column name
    * and reported as a warning; anything else is refused naming the field and listing the columns.
    * Skipped when no column list is available. Aggregate leaves are not checked here; see
    * {@link #checkAggregateConditionFields}.
    *
    * @return {@code nodes} itself when nothing was rewritten, else a rewritten copy
    */
   static List<VisualizationConditionModel.ConditionNode> checkBaseConditionFields(
      List<VisualizationConditionModel.ConditionNode> nodes, ColumnSelection columns,
      List<ApplyWarning> warnings)
   {
      return checkConditionFields(nodes, columns, warnings, false);
   }

   /**
    * The same check as {@link #checkBaseConditionFields} for the aggregate (HAVING) leaves of a
    * request, whose field is the column the aggregate is computed over. Base leaves in the list are
    * left alone. Used on the pre-aggregation path, which never reaches the base check.
    */
   static List<VisualizationConditionModel.ConditionNode> checkAggregateConditionFields(
      List<VisualizationConditionModel.ConditionNode> nodes, ColumnSelection columns,
      List<ApplyWarning> warnings)
   {
      return checkConditionFields(nodes, columns, warnings, true);
   }

   private static List<VisualizationConditionModel.ConditionNode> checkConditionFields(
      List<VisualizationConditionModel.ConditionNode> nodes, ColumnSelection columns,
      List<ApplyWarning> warnings, boolean aggregate)
   {
      if(nodes == null || columns == null || columns.isEmpty()) {
         return nodes;
      }

      boolean changed = false;
      List<VisualizationConditionModel.ConditionNode> result = new ArrayList<>();

      for(VisualizationConditionModel.ConditionNode node : nodes) {
         VisualizationConditionModel.ConditionNode out = node;

         if(node instanceof VisualizationConditionModel.ConditionLeaf leaf) {
            VisualizationConditionModel.ConditionSpec spec = leaf.getCondition();

            if(spec != null && !Tool.isEmptyString(spec.getField()) &&
               Tool.isEmptyString(spec.getAggregateFormula()) != aggregate)
            {
               String real = resolveBaseConditionField(spec.getField(), columns);

               if(!real.equals(spec.getField())) {
                  addWarning(warnings, "filter:" + spec.getField(),
                     "Filter field '" + spec.getField() + "' matched column '" + real +
                     "' and was applied to it.");
                  out = new VisualizationConditionModel.ConditionLeaf(
                     leaf.getJunction(), spec.withField(real));
               }
            }
         }
         else if(node instanceof VisualizationConditionModel.ConditionGroup group) {
            List<VisualizationConditionModel.ConditionNode> items =
               checkConditionFields(group.getItems(), columns, warnings, aggregate);

            if(items != group.getItems()) {
               out = new VisualizationConditionModel.ConditionGroup(group.getJunction(), items);
            }
         }

         changed |= out != node;
         result.add(out);
      }

      return changed ? result : nodes;
   }

   /** Evaluates a condition expression the way the viewsheet refresh will. */
   @FunctionalInterface
   interface ConditionExpressionEvaluator {
      VSAQuery.ExpressionResult evaluate(String expression, ViewsheetSandbox box) throws Exception;
   }

   /**
    * Checks the VALUE operands of each base leaf against the type of the column it filters. The
    * engine does not: an unparseable date literal is stored as text and read back as "now", an
    * impossible date such as 2026-02-30 likewise, and date_in on a text column resolves a range
    * nothing can fall in, so each of these empties (or fills) the chart while the call reports the
    * filter as applied. A date-family column refuses a non-date literal and a number/boolean;
    * date_in refuses a column that is not date/timeInstant; a boolean on a numeric column and a
    * number on a boolean column are refused; a number/boolean on a text column is sent as its
    * string form and reported. Variables ({@code $(x)}), blank values, non-VALUE operands and
    * leaves that aggregate or bucket the column are not judged. Skipped when no column list or no
    * type for the field is available.
    *
    * @return {@code nodes} itself when nothing was rewritten, else a rewritten copy
    */
   static List<VisualizationConditionModel.ConditionNode> checkBaseConditionValues(
      List<VisualizationConditionModel.ConditionNode> nodes, ColumnSelection columns,
      List<ApplyWarning> warnings)
   {
      if(nodes == null || columns == null || columns.isEmpty()) {
         return nodes;
      }

      boolean changed = false;
      List<VisualizationConditionModel.ConditionNode> result = new ArrayList<>();

      for(VisualizationConditionModel.ConditionNode node : nodes) {
         VisualizationConditionModel.ConditionNode out = node;

         if(node instanceof VisualizationConditionModel.ConditionLeaf leaf) {
            VisualizationConditionModel.ConditionSpec spec = leaf.getCondition();
            VisualizationConditionModel.ConditionSpec checked =
               spec == null ? null : checkLeafValues(spec, columns, warnings);

            if(checked != spec) {
               out = new VisualizationConditionModel.ConditionLeaf(leaf.getJunction(), checked);
            }
         }
         else if(node instanceof VisualizationConditionModel.ConditionGroup group) {
            List<VisualizationConditionModel.ConditionNode> items =
               checkBaseConditionValues(group.getItems(), columns, warnings);

            if(items != group.getItems()) {
               out = new VisualizationConditionModel.ConditionGroup(group.getJunction(), items);
            }
         }

         changed |= out != node;
         result.add(out);
      }

      return changed ? result : nodes;
   }

   private static VisualizationConditionModel.ConditionSpec checkLeafValues(
      VisualizationConditionModel.ConditionSpec spec, ColumnSelection columns,
      List<ApplyWarning> warnings)
   {
      if(Tool.isEmptyString(spec.getField()) || !Tool.isEmptyString(spec.getAggregateFormula()) ||
         !Tool.isEmptyString(spec.getDateGroupLevel()))
      {
         return spec;
      }

      DataRef ref = columns.getAttribute(spec.getField());
      String type = ref == null ? null : ref.getDataType();

      if(type == null) {
         return spec;
      }

      String field = spec.getField();
      boolean dateType = XSchema.DATE.equals(type) || XSchema.TIME_INSTANT.equals(type);

      if("DATE_IN".equals(spec.getOperation())) {
         if(!dateType) {
            throw new IllegalArgumentException(
               "Filter on column " + field + " uses DATE_IN, but " + field + " is a " + type +
               " column. DATE_IN applies only to date and timeInstant columns; for a " + type +
               " column use EQUAL_TO, ONE_OF, STARTING_WITH or CONTAINS. Nothing was changed.");
         }

         return spec;
      }

      if(spec.getValues() == null) {
         return spec;
      }

      boolean numeric = XSchema.isNumericType(type) || XSchema.DECIMAL.equals(type);
      boolean text = XSchema.STRING.equals(type) || XSchema.CHAR.equals(type);
      List<VisualizationConditionModel.ValueSpec> values = new ArrayList<>();
      boolean changed = false;

      for(VisualizationConditionModel.ValueSpec val : spec.getValues()) {
         Object raw = val == null ? null : val.getValue();
         boolean literal = val != null && raw != null &&
            (val.getType() == null || "VALUE".equalsIgnoreCase(val.getType()));

         if(literal && DateConditionLiteral.isDateType(type)) {
            if(raw instanceof Number || raw instanceof Boolean) {
               throw new IllegalArgumentException(
                  "Filter on column " + field + ": the value " + raw + " is a " +
                  (raw instanceof Number ? "number" : "boolean") + " but " + field + " is a " +
                  type + " column. Pass a date string such as '2024-01-01' or " +
                  "'2024-01-01 00:00:00'. Nothing was changed.");
            }

            if(raw instanceof String str && !str.isBlank() && !str.trim().startsWith("$(") &&
               DateConditionLiteral.canonicalize(type, str) == null)
            {
               throw new IllegalArgumentException(
                  "Filter on column " + field + ": the value '" + str + "' is not a valid " + type +
                  ", so the engine would read it as the current date/time. Pass a date string " +
                  "such as '2024-01-01' or '2024-01-01 00:00:00'. Nothing was changed.");
            }
         }
         else if(literal && numeric && raw instanceof Boolean ||
                 literal && XSchema.BOOLEAN.equals(type) && raw instanceof Number)
         {
            throw new IllegalArgumentException(
               "Filter on column " + field + ": the value " + raw + " is a " +
               (raw instanceof Boolean ? "boolean" : "number") + " but " + field + " is a " +
               type + " column. " + (numeric ? "Pass a number." : "Pass true or false.") +
               " Nothing was changed.");
         }
         else if(literal && text && (raw instanceof Number || raw instanceof Boolean)) {
            String str = raw instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue()) &&
               Math.abs(n.doubleValue()) < 1e15 ? Long.toString(n.longValue()) : raw.toString();
            addWarning(warnings, "filter:" + field,
               "The value " + raw + " on column " + field + " is not text, so it was sent as the " +
               "text '" + str + "'. Pass a string to be explicit.");
            val = new VisualizationConditionModel.ValueSpec(val.getType(), str, val.getSubQuery());
            changed = true;
         }

         values.add(val);
      }

      return changed ? spec.withValues(values) : spec;
   }

   /**
    * Evaluates each EXPRESSION operand of the base leaves at write time, the way the viewsheet
    * refresh and the composer's condition dialog do. Without it a script that does not compile or
    * throws empties the chart, and one that evaluates to NaN/null leaves the filter comparing
    * against nothing, while the call reports "Filter applied". A script that does not compile is
    * refused naming the field and the expression; one that throws, or yields no value, is reported
    * as a warning. Skipped when there is no sandbox.
    */
   static void checkConditionExpressions(
      List<VisualizationConditionModel.ConditionNode> nodes, ViewsheetSandbox box,
      ConditionExpressionEvaluator evaluator, List<ApplyWarning> warnings)
   {
      if(nodes == null || box == null) {
         return;
      }

      for(VisualizationConditionModel.ConditionNode node : nodes) {
         if(node instanceof VisualizationConditionModel.ConditionGroup group) {
            checkConditionExpressions(group.getItems(), box, evaluator, warnings);
         }
         else if(node instanceof VisualizationConditionModel.ConditionLeaf leaf &&
            leaf.getCondition() != null && leaf.getCondition().getValues() != null)
         {
            String field = leaf.getCondition().getField();

            for(VisualizationConditionModel.ValueSpec val : leaf.getCondition().getValues()) {
               if(val != null && "EXPRESSION".equalsIgnoreCase(val.getType()) &&
                  val.getValue() != null)
               {
                  checkConditionExpression(field, String.valueOf(val.getValue()), box, evaluator,
                                           warnings);
               }
            }
         }
      }
   }

   private static void checkConditionExpression(String field, String text, ViewsheetSandbox box,
                                                ConditionExpressionEvaluator evaluator,
                                                List<ApplyWarning> warnings)
   {
      VSAQuery.ExpressionResult result;

      try {
         result = evaluator.evaluate(text, box);
      }
      catch(Exception e) {
         throw new IllegalArgumentException(
            "Filter on " + field + ": the expression '" + text + "' on " + field +
            " does not compile: " + e.getMessage() + ". Nothing was changed.");
      }

      if(result.error() != null) {
         addWarning(warnings, "filter:" + field,
            "The expression '" + text + "' on " + field + " threw: " + result.error() +
            "; the chart shows no rows until it evaluates.");
      }
      else if(ConditionVocabulary.isNullExpressionResult(result.value()) &&
         !AssemblyConditionService.readsUnsetParameter(text, false, box))
      {
         addWarning(warnings, "filter:" + field,
            "The expression '" + text + "' on " + field + " evaluated to null/NaN (no value), so " +
            "the condition compares against no value and the filter may keep every row or none. " +
            "Check the names it reads.");
      }
   }

   private static String resolveBaseConditionField(String field, ColumnSelection columns) {
      if(columns.getAttribute(field, false) != null) {
         return field;
      }

      List<String> names = new ArrayList<>();
      List<String> matches = new ArrayList<>();

      for(int i = 0; i < columns.getAttributeCount(); i++) {
         String name = columns.getAttribute(i).getName();
         names.add(name);

         if(name != null && name.equalsIgnoreCase(field)) {
            matches.add(name);
         }
      }

      if(matches.size() == 1) {
         return matches.get(0);
      }

      String reason = matches.size() > 1 ?
         "matches several columns ignoring case (" + String.join(", ", matches) + ")" :
         "is not a column of this visualization's data";

      throw new IllegalArgumentException(
         "Filter field '" + field + "' " + reason + ". Available columns: " +
         String.join(", ", names));
   }

   /**
    * Builds a ConditionList from the base conditions in the model.
    */
   private ConditionList buildConditionList(VisualizationConditionModel wizModel,
                                            ColumnSelection columns,
                                            List<ApplyWarning> warnings)
   {
      ConditionList conditionList = new ConditionList();

      if(wizModel != null && wizModel.getBaseConditions() != null) {
         appendConditionNodes(wizModel.getBaseConditions(), 0, conditionList, new boolean[]{ true },
                              null, columns, warnings);
      }

      return conditionList;
   }

   /**
    * Recursively appends condition nodes to {@code result}.
    *
    * @param nodes            the sibling nodes at the current level
    * @param depth            current nesting depth (0 = top-level); controls junction/item level values
    * @param result           the ConditionList being built
    * @param isFirst          single-element boolean array used to track whether any item has been
    *                         appended yet at the current level (avoids a leading junction)
    * @param dimColumnMapping optional set of DateRangeRef column names that were pushed to worksheet;
    *                         used for validating dateGroupLevel to DateRangeRef column names
    * @param columns          optional candidate condition fields used to resolve each field's data
    *                         type so condition values are coerced correctly; may be null
    * @param warnings         collects each node this drops or silently alters, so a partially applied
    *                         filter can be reported instead of passing for a complete one
    */
   private void appendConditionNodes(List<VisualizationConditionModel.ConditionNode> nodes,
                                     int depth,
                                     ConditionList result,
                                     boolean[] isFirst,
                                     Set<String> dimColumnMapping,
                                     ColumnSelection columns,
                                     List<ApplyWarning> warnings)
   {
      for(VisualizationConditionModel.ConditionNode node : nodes) {
         if(node == null) {
            continue;
         }

         if(node instanceof VisualizationConditionModel.ConditionLeaf leaf) {
            VisualizationConditionModel.ConditionSpec spec = leaf.getCondition();

            if(spec == null || Tool.isEmptyString(spec.getField())) {
               // canApplyConditions only refuses a list where EVERY node was unusable, so a PARTIAL
               // drop is written as though it were complete — and a missing leaf widens the result
               // instead of emptying it, which reads as a correct answer. Say so here or the reason
               // is unrecoverable.
               LOG.warn("Dropping a condition node with no field; the applied filter will be wider " +
                           "than requested");
               addWarning(warnings, "filter",
                  "One of the requested filters named no column, so it was left out and the chart " +
                  "shows more data than asked for.");
               continue;
            }

            if(!isFirst[0]) {
               result.append(new JunctionOperator(parseJunction(leaf.getJunction()), depth));
            }

            result.append(buildConditionItem(spec, depth, dimColumnMapping, columns, warnings));
            isFirst[0] = false;
         }
         else if(node instanceof VisualizationConditionModel.ConditionGroup group) {
            List<VisualizationConditionModel.ConditionNode> items = group.getItems();

            if(items == null || items.isEmpty()) {
               continue;
            }

            // Build the group's contents into a temporary list first so we can check
            // whether it produced any valid items before committing a junction.
            ConditionList groupContents = new ConditionList();
            appendConditionNodes(items, depth + 1, groupContents, new boolean[]{ true },
                                 dimColumnMapping, columns, warnings);

            if(groupContents.isEmpty()) {
               continue;
            }

            if(!isFirst[0]) {
               result.append(new JunctionOperator(parseJunction(group.getJunction()), depth));
            }

            for(int i = 0; i < groupContents.getSize(); i++) {
               if(i % 2 == 0) {
                  result.append(groupContents.getConditionItem(i));
               }
               else {
                  result.append(groupContents.getJunctionOperator(i));
               }
            }

            isFirst[0] = false;
         }
      }
   }

   /**
    * Builds a ConditionItem from a condition spec.
    * When {@code aggregateFormula} is present, produces an {@link AggregateRef}-based item
    * suitable for a post-condition (HAVING); otherwise produces an {@link AttributeRef}-based
    * item for a pre-condition (WHERE).
    *
    * @param spec             the condition specification
    * @param level            the nesting level for the condition item
    * @param dimColumnMapping optional set of DateRangeRef column names that were pushed to worksheet;
    *                         used for mapping dateGroupLevel to DateRangeRef column names
    * @param columns          optional candidate condition fields used to resolve the field's data
    *                         type; may be null
    * @param warnings         collects a silently substituted aggregate formula (see below)
    */
   private ConditionItem buildConditionItem(VisualizationConditionModel.ConditionSpec spec,
                                            int level,
                                            Set<String> dimColumnMapping,
                                            ColumnSelection columns,
                                            List<ApplyWarning> warnings)
   {
      Condition condition = new Condition();
      condition.setOperation(mapConditionOperation(spec.getOperation()));
      condition.setNegated(spec.isNegated());

      if(spec.getEqual() != null) {
         condition.setEqual(spec.getEqual());
      }

      // Resolve the column this condition actually targets BEFORE resolving its type: the field name
      // and the operand's type must come from the same answer. When the worksheet has bucketed the
      // column, both follow the bucketed column; when it has not, both stay on the raw one. An
      // aggregate (HAVING) condition is built from the raw column below, so it never buckets.
      DateGroupedField grouped = spec.getAggregateFormula() != null
         ? null : resolveDateRangeField(spec, dimColumnMapping);

      if(spec.getAggregateFormula() == null && condition.getOperation() == XCondition.DATE_IN) {
         // DATE_IN names a date range ("Last year"). Stored as a plain string it reads back as the
         // moment the viewsheet is loaded, so resolve it to the date condition now.
         String field = grouped != null ? grouped.name() : spec.getField();
         return new ConditionItem(
            new AttributeRef(null, field), resolveDateInRange(spec, condition.isNegated()), level);
      }

      // Set the condition's data type before adding values so each value is coerced to the type
      // the field expects (e.g. "100" -> 100.0, date strings -> Date). Without this the values
      // stay as raw strings and numeric/date comparisons fail.
      String dataType = resolveConditionType(spec, columns, grouped);

      if(dataType != null) {
         condition.setType(dataType);
      }

      if(spec.getValues() != null) {
         for(VisualizationConditionModel.ValueSpec val : spec.getValues()) {
            condition.addValue(convertConditionValue(val));
         }
      }

      // Aggregate (HAVING) condition: build AggregateRef so the engine evaluates it correctly
      // against the post-aggregation result set.
      if(spec.getAggregateFormula() != null) {
         DataRef baseRef = new ColumnRef(new AttributeRef(null, spec.getField()));
         DataRef secondaryRef = spec.getSecondaryField() != null
            ? new ColumnRef(new AttributeRef(null, spec.getSecondaryField())) : null;
         AggregateFormula formula = AggregateFormula.getFormula(spec.getAggregateFormula());

         if(formula == null) {
            LOG.warn("Aggregate formula '{}' for measure '{}' is null or unrecognized; " +
                        "defaulting to SUM", spec.getAggregateFormula(), spec.getField());
            // The condition still applies, but against a different number than the one requested:
            // "regions where the AVERAGE sale is over 100" silently becomes "where the TOTAL is over
            // 100", which keeps a different set of rows. The chart looks filtered and is, just not by
            // what was asked — so the fallback stays and the substitution is reported.
            addWarning(warnings, "filter:" + spec.getField(),
               "'" + spec.getAggregateFormula() + "' is not an aggregation I recognize, so the filter " +
               "on " + spec.getField() + " compared the total instead.");
            formula = AggregateFormula.SUM;
         }

         AggregateRef aggregateRef = new AggregateRef(baseRef, secondaryRef, formula);

         if(spec.getNOrP() != null && formula.hasN()) {
            aggregateRef.setN(spec.getNOrP());
         }

         return new ConditionItem(aggregateRef, condition, level);
      }

      // Base (WHERE) condition: use AttributeRef, on the bucketed column when the worksheet has one.
      String fieldName = grouped != null ? grouped.name() : spec.getField();

      return new ConditionItem(new AttributeRef(null, fieldName), condition, level);
   }

   static XCondition resolveDateInRange(VisualizationConditionModel.ConditionSpec spec,
                                        boolean negated)
   {
      List<VisualizationConditionModel.ValueSpec> values = spec.getValues();
      VisualizationConditionModel.ValueSpec only = values != null && values.size() == 1
         ? values.get(0) : null;

      if(only == null || only.getType() != null && !"VALUE".equals(only.getType())) {
         throw new IllegalArgumentException(
            "Condition on \"" + spec.getField() + "\": DATE_IN takes exactly one date range name " +
            "(e.g. \"Last year\"), got " + (values == null ? 0 : values.size()) +
            (only == null ? "" : " operand of type " + only.getType()) +
            ". Use BETWEEN for an explicit from/to pair.");
      }

      try {
         // No worksheet is in scope for a viewsheet binding condition, so only the built-in ranges
         // resolve here; a worksheet date-range assembly name is refused as an unknown range.
         XCondition resolved = DateInConditionResolver.resolve(
            null, only.getValue() == null ? null : only.getValue().toString());
         resolved.setNegated(negated);
         return resolved;
      }
      catch(IllegalArgumentException e) {
         throw new IllegalArgumentException(
            "Condition on \"" + spec.getField() + "\": " + e.getMessage());
      }
   }

   /**
    * The bucketed column a {@code dateGroupLevel} condition resolves to: the DateRangeRef column
    * name the condition targets, and the level that produced it.
    *
    * @param name      the DateRangeRef column name, e.g. {@code MonthOfYear(ORDER_DATE)}
    * @param dateLevel the level that produced it, never {@link XConstants#NONE_DATE_GROUP}
    */
   private record DateGroupedField(String name, int dateLevel) {}

   /**
    * Resolve the bucketed column a {@code dateGroupLevel} condition targets, or null when the
    * condition stays on the raw column.
    *
    * <p>A level only takes effect when the pre-aggregation pass actually pushed the matching
    * DateRangeRef column onto the worksheet; {@code dimColumnMapping} is that set, and it is null on
    * the paths that never pre-aggregate (highlights and {@link #applyConditionModel}, both via
    * {@link #buildConditionList}). Callers must key BOTH the field name and the operand's data type
    * off this one answer — retyping without remapping puts the INTEGER ordinal of a PART level onto
    * a raw date column, which a pushed-down pre-condition renders as {@code ORDER_DATE = 3}.
    *
    * <p>An unsupported level string is logged and ignored rather than thrown, matching
    * {@link WizAutoBindingService#applyDateGroup}. This is the only place the level is parsed, so
    * that leniency holds for the whole condition rather than for the type alone.
    */
   private DateGroupedField resolveDateRangeField(VisualizationConditionModel.ConditionSpec spec,
                                                  Set<String> dimColumnMapping)
   {
      if(spec.getDateGroupLevel() == null || dimColumnMapping == null) {
         return null;
      }

      int dateLevel;

      try {
         dateLevel = getDateGroupLevel(spec.getDateGroupLevel());
      }
      catch(IllegalArgumentException e) {
         LOG.warn("Ignoring unsupported dateGroupLevel '{}' on a condition for field '{}'; " +
                     "the condition stays on the raw column",
                  spec.getDateGroupLevel(), spec.getField());
         return null;
      }

      if(dateLevel == XConstants.NONE_DATE_GROUP) {
         return null;
      }

      String dateRangeName = DateRangeRef.getName(spec.getField(), dateLevel);

      return dimColumnMapping.contains(dateRangeName)
         ? new DateGroupedField(dateRangeName, dateLevel) : null;
   }

   /**
    * Resolves the data type that condition values should be coerced to for the given spec.
    * For aggregate (HAVING) conditions the formula's result type takes precedence (e.g. Count
    * always yields an integer regardless of the base field); a null formula result type means the
    * result keeps the base field's type (e.g. Sum, Max), so it falls through to the column lookup.
    *
    * <p>A resolved {@code grouped} column retypes the comparison the same way a formula does: the
    * condition is evaluated against the bucketed column, not the raw one. A PART level (Month of
    * Year, Day of Week, …) yields an INTEGER ordinal, so coercing its operand to the base column's
    * timeInstant turned a perfectly good {@code Month of Year = 3} into an unparseable value that
    * {@code Condition.convertType} leaves as-is and the engine renders as the current timestamp —
    * matching no rows, with no error anywhere.
    *
    * <p>The retype is driven off {@code grouped} rather than off {@code spec.getDateGroupLevel()} so
    * it can never disagree with the field {@link #buildConditionItem} picked: a level whose column
    * was not pushed to the worksheet leaves the condition on the raw column, and its operand must
    * keep the raw column's type to match.
    *
    * @param grouped the bucketed column this condition targets, or null when it stays on the raw
    *                column; see {@link #resolveDateRangeField}.
    *
    * @return the resolved {@link XSchema} data type, or null if it cannot be determined.
    */
   private String resolveConditionType(VisualizationConditionModel.ConditionSpec spec,
                                       ColumnSelection columns,
                                       DateGroupedField grouped)
   {
      if(spec.getAggregateFormula() != null) {
         AggregateFormula formula = AggregateFormula.getFormula(spec.getAggregateFormula());

         if(formula != null && formula.getDataType() != null) {
            return formula.getDataType();
         }
      }

      String baseType = null;

      if(columns != null && spec.getField() != null) {
         DataRef ref = columns.getAttribute(spec.getField());

         if(ref != null) {
            baseType = ref.getDataType();
         }
      }

      if(grouped != null) {
         // Interval levels keep a (truncated) date type; part levels become integer.
         return DateRangeRef.getDataType(grouped.dateLevel(), baseType);
      }

      return baseType;
   }

   private int parseJunction(String junction) {
      return "or".equalsIgnoreCase(junction) ? JunctionOperator.OR : JunctionOperator.AND;
   }

   private Object convertConditionValue(VisualizationConditionModel.ValueSpec val) {
      if(val == null) {
         return null;
      }

      String type = val.getType();
      Object value = val.getValue();

      if(type == null || value == null) {
         return value;
      }

      switch(type.toUpperCase()) {
      case "FIELD":
         return new AttributeRef(null, String.valueOf(value));
      case "VARIABLE":
      case "SESSION_DATA": {
         if(value instanceof String) {
            String str = (String) value;

            if(str.startsWith("$(") && str.endsWith(")")) {
               String name = str.substring(2, str.length() - 1);
               UserVariable variable = new UserVariable();
               variable.setName(name);
               variable.setAlias(name);
               variable.setValueNode(new StringValue(name));
               return variable;
            }
         }

         return value;
      }
      case "EXPRESSION": {
         ExpressionValue expr = new ExpressionValue();
         expr.setExpression(String.valueOf(value));
         expr.setType(ExpressionValue.JAVASCRIPT);
         return expr;
      }
      default:
         return value;
      }
   }

   /**
    * Maps a TypeScript {@code ConditionOperation} string to the corresponding {@link XCondition} int constant.
    */
   private int mapConditionOperation(String operation) {
      if(operation == null) {
         return XCondition.EQUAL_TO;
      }

      return switch(operation) {
         case "EQUAL_TO" -> XCondition.EQUAL_TO;
         case "ONE_OF" -> XCondition.ONE_OF;
         case "LESS_THAN" -> XCondition.LESS_THAN;
         case "GREATER_THAN" -> XCondition.GREATER_THAN;
         case "BETWEEN" -> XCondition.BETWEEN;
         case "STARTING_WITH" -> XCondition.STARTING_WITH;
         case "CONTAINS" -> XCondition.CONTAINS;
         case "LIKE" -> XCondition.LIKE;
         case "NULL" -> XCondition.NULL;
         case "DATE_IN" -> XCondition.DATE_IN;
         default -> XCondition.EQUAL_TO;
      };
   }

   /**
    * Pushes aggregation and conditions to the worksheet table.
    * When aggregate conditions exist, all groups, aggregates, base conditions (pre),
    * and aggregate conditions (post) are pushed to the worksheet level.
    * Returns a PreAggregationMapping containing dimension column mappings and pushed measure fullNames.
    */
   PreAggregationMapping pushAggregationToWorksheet(
      CreateViewsheetResult.FlatBinding binding,
      VisualizationConditionModel conditionModel,
      AbstractTableAssembly table,
      List<ApplyWarning> warnings,
      ViewsheetSandbox box,
      ConditionExpressionEvaluator evaluator)
   {
      ColumnSelection cols = table.getColumnSelection(false);

      // The base-field check in applyConditionModel is not reached on this path, so an unknown or
      // case-mismatched field would become an inert condition and the call would report the filter as
      // applied. Check both halves before anything on the table is changed.
      List<VisualizationConditionModel.ConditionNode> checkedBase = checkBaseConditionValues(
         checkBaseConditionFields(conditionModel.getBaseConditions(), cols, warnings), cols,
         warnings);
      List<VisualizationConditionModel.ConditionNode> checkedAggregate =
         checkAggregateConditionFields(conditionModel.getAggregateConditions(), cols, warnings);
      // Same EXPRESSION check as applyConditionModel. The evaluator runs the script in the
      // sandbox's AssetQuerySandbox scope, which is the scope that executes these worksheet
      // pre-conditions, so a refusal or warning here matches what the query would do.
      checkConditionExpressions(checkedBase, box, evaluator, warnings);

      if(checkedBase != conditionModel.getBaseConditions() ||
         checkedAggregate != conditionModel.getAggregateConditions())
      {
         VisualizationConditionModel checked = new VisualizationConditionModel();
         checked.setBaseConditions(checkedBase);
         checked.setAggregateConditions(checkedAggregate);
         conditionModel = checked;
      }

      AggregateInfo aggInfo = new AggregateInfo();
      Set<String> dimColumnMapping = new HashSet<>();
      Set<String> pushedMeasureFullNames = new HashSet<>();
      boolean columnsChanged = false;

      // Add GroupRefs for dimensions
      if(binding.getDimensions() != null) {
         for(DimensionFieldInfo dim : binding.getDimensions()) {
            DataRef colRef = cols.getAttribute(dim.getField());

            if(colRef == null) {
               LOG.warn("Dimension field '{}' not found in worksheet column selection; " +
                           "skipping from aggregation", dim.getField());
               // Dropping a grouping level does not empty the chart, it COARSENS it — the same
               // measures come back aggregated over fewer groups, which looks like a perfectly
               // reasonable chart of a question the user did not ask.
               addWarning(warnings, "dimension:" + dim.getField(),
                  "'" + dim.getField() + "' is not a column in this chart's data, so it was left out " +
                  "of the grouping.");
               continue;
            }

            GroupRef groupRef;

            if(dim.getDateGroupLevel() != null) {
               int dateLevel = getDateGroupLevel(dim.getDateGroupLevel());
               String fullName = DateRangeRef.getName(dim.getField(), dateLevel);
               DataRef innerRef = colRef;

               if(colRef instanceof ColumnRef) {
                  innerRef = ((ColumnRef) colRef).getDataRef();
               }

               DateRangeRef rangeRef = new DateRangeRef(fullName, innerRef, dateLevel);

               if(colRef instanceof ColumnRef origCol) {
                  rangeRef.setOriginalType(origCol.getDataType());
               }

               ColumnRef dateCol = new ColumnRef(rangeRef);
               dateCol.setDataType(rangeRef.getDataType());

               // Add the DateRangeRef column to the column selection if not present
               if(cols.getAttribute(fullName) == null) {
                  int baseIdx = cols.indexOfAttribute(colRef);

                  if(baseIdx >= 0) {
                     cols.addAttribute(baseIdx, dateCol);
                  }
                  else {
                     cols.addAttribute(dateCol);
                  }

                  columnsChanged = true;
               }

               groupRef = new GroupRef(dateCol);
               groupRef.setTimeSeries(dim.isTimeSeries());
               groupRef.setDateGroup(dateLevel);
               dimColumnMapping.add(fullName);
            }
            else {
               groupRef = new GroupRef(colRef);
            }

            aggInfo.addGroup(groupRef);
         }
      }

      // Add AggregateRefs for measures
      if(binding.getMeasures() != null) {
         for(MeasureFieldInfo measure : binding.getMeasures()) {
            DataRef colRef = cols.getAttribute(measure.getField());

            if(colRef == null) {
               LOG.warn("Measure field '{}' not found in worksheet column selection; " +
                           "skipping from aggregation", measure.getField());
               addWarning(warnings, "measure:" + measure.getField(),
                  "'" + measure.getField() + "' is not a column in this chart's data, so it was " +
                  "left out.");
               continue;
            }

            AggregateFormula formula = AggregateFormula.getFormula(measure.getAggregateFormula());

            if(formula == null) {
               LOG.warn("Aggregate formula '{}' for measure '{}' is null or unrecognized; " +
                           "defaulting to SUM", measure.getAggregateFormula(), measure.getField());
               // The one fallback here that changes what the NUMBERS MEAN rather than which of them
               // appear: every value plotted is a total where an average was asked for, and nothing
               // about the rendered chart gives that away. The default stays — an unrecognized formula
               // name should not cost the user the whole chart — so the substitution must be named,
               // including which default was taken.
               addWarning(warnings, "aggregateFormula:" + measure.getField(),
                  "'" + measure.getAggregateFormula() + "' is not an aggregation I recognize, so " +
                  measure.getField() + " was summed instead.");
               formula = AggregateFormula.SUM;
            }

            // Look up secondary field for formulas that require it (Correlation, Covariance, WeightedAverage, SumWT)
            DataRef secondaryColRef = null;

            if(measure.getSecondaryField() != null) {
               secondaryColRef = cols.getAttribute(measure.getSecondaryField());
            }

            AggregateRef aggRef = new AggregateRef(colRef, secondaryColRef, formula);

            if(measure.getNOrP() != null && formula.hasN()) {
               aggRef.setN(measure.getNOrP());
            }

            aggInfo.addAggregate(aggRef);
            pushedMeasureFullNames.add(buildVSAggregateRefFullName(measure));
         }
      }

      // Update the column selection if we added new DateRangeRef columns
      if(columnsChanged) {
         table.setColumnSelection(cols, false);
      }

      table.setAggregateInfo(aggInfo);
      table.setAggregate(!aggInfo.isEmpty());

      // Apply base conditions as pre-conditions and aggregate conditions as post-conditions
      applyConditionsToWorksheet(table, conditionModel, dimColumnMapping, warnings);

      return new PreAggregationMapping(dimColumnMapping, pushedMeasureFullNames);
   }

   /**
    * Applies base conditions as pre-conditions and aggregate conditions as post-conditions.
    *
    * @param table            the worksheet table assembly
    * @param conditionModel   the condition model containing base and aggregate conditions
    * @param dimColumnMapping set of DateRangeRef column names that were pushed to worksheet (for date grouping)
    */
   private void applyConditionsToWorksheet(
      AbstractTableAssembly table,
      VisualizationConditionModel conditionModel,
      Set<String> dimColumnMapping,
      List<ApplyWarning> warnings)
   {
      if(conditionModel == null) {
         return;
      }

      // Candidate condition fields, used to coerce condition values to each field's data type.
      ColumnSelection columns = table.getColumnSelection(false);

      // The model reaching here is the complete new condition state, so each half is replaced — an
      // empty (or absent) half clears that half. Same rule as applyConditionModel, and it has to hold
      // here too or a filter would be removable from the chart but not from the worksheet.
      List<VisualizationConditionModel.ConditionNode> base = conditionModel.getBaseConditions();
      ConditionList preCondList = new ConditionList();

      // Apply base conditions as pre-conditions (WHERE equivalent)
      if(base != null) {
         appendConditionNodes(base, 0, preCondList, new boolean[]{ true }, null, columns, warnings);
      }

      if(canApplyConditions(preCondList, base, "base", warnings)) {
         table.setPreConditionList(preCondList);
      }

      // Apply aggregate conditions as post-conditions (HAVING equivalent)
      // Aggregate conditions are built as AggregateRef items (field+formula+secondaryField+nOrP)
      // so the engine matches them against post-aggregation (HAVING) result columns.
      // Use dimColumnMapping to translate dimension field+dateGroupLevel to DateRangeRef column names
      List<VisualizationConditionModel.ConditionNode> aggregate = conditionModel.getAggregateConditions();
      ConditionList postCondList = new ConditionList();

      if(aggregate != null) {
         appendConditionNodes(aggregate, 0, postCondList, new boolean[]{ true }, dimColumnMapping,
                              columns, warnings);
      }

      if(canApplyConditions(postCondList, aggregate, "aggregate", warnings)) {
         table.setPostConditionList(postCondList);
      }
   }

   /**
    * Whether a compiled condition list may be written.
    *
    * An empty result is a legitimate write when the request itself carried no conditions — absent and
    * empty say the same thing, and both are how a caller asks for every condition to be removed. An
    * empty result from a NON-empty request is a different thing entirely: every node was unusable
    * (unknown field, malformed spec), and writing it would clear conditions the request never asked
    * to touch.
    *
    * @param compiled  the condition list built from {@code requested}
    * @param requested the condition nodes the request carried; null when it carried none
    * @param label     which half of the model this is, for the log line
    * @param warnings  collects the summary of a total failure. The per-node reasons are already
    *                  recorded by {@link #appendConditionNodes}; this adds the consequence, which no
    *                  individual node can state — the filter as a whole did not take effect, so the
    *                  chart still shows everything.
    */
   private boolean canApplyConditions(ConditionList compiled,
                                      List<VisualizationConditionModel.ConditionNode> requested,
                                      String label,
                                      List<ApplyWarning> warnings)
   {
      if(!compiled.isEmpty() || requested == null || requested.isEmpty()) {
         return true;
      }

      LOG.warn("None of the {} {} condition(s) could be built; leaving the existing conditions " +
                  "untouched", requested.size(), label);
      addWarning(warnings, "filter",
         "None of the requested filters could be applied, so the chart still shows all the data.");
      return false;
   }

   /**
    * Appends a warning to a collector that may be null.
    *
    * <p>Null-tolerant on purpose: several of the paths that build conditions are shared with callers
    * that report failures by THROWING (the highlight builder), and forcing each of them to invent a
    * list they discard is how a real collector eventually gets replaced by a throwaway one by
    * accident.
    */
   private static void addWarning(List<ApplyWarning> warnings, String option, String reason) {
      if(warnings != null) {
         warnings.add(new ApplyWarning(option, reason));
      }
   }

   /**
    * Updates VS assembly binding to use pre-aggregated columns from worksheet.
    * Sets formula to NONE and date level to NONE since aggregation is done in worksheet.
    */
   private void updateVsBindingForPreAggregation(
      VSAssembly assembly,
      PreAggregationMapping preAggMapping)
   {
      if(assembly instanceof ChartVSAssembly chart) {
         updateChartBindingForPreAggregation(chart.getVSChartInfo(), preAggMapping);
      }
      else if(assembly instanceof CrosstabVSAssembly crosstab) {
         updateCrosstabBindingForPreAggregation(crosstab.getVSCrosstabInfo(), preAggMapping);
      }
      else if(assembly instanceof OutputVSAssembly output) {
         updateOutputBindingForPreAggregation(output, preAggMapping);
      }
   }

   private void updateChartBindingForPreAggregation(
      VSChartInfo chartInfo,
      PreAggregationMapping preAggMapping)
   {
      Set<String> dimColumnMapping = preAggMapping.dimColumnMapping();
      Set<String> measureFullNames = preAggMapping.pushedMeasureFullNames();

      // Update X fields
      for(int i = 0; i < chartInfo.getXFieldCount(); i++) {
         ChartRef ref = chartInfo.getXField(i);
         updateChartRefForPreAggregation(ref, dimColumnMapping, measureFullNames);
      }

      // Update Y fields
      for(int i = 0; i < chartInfo.getYFieldCount(); i++) {
         ChartRef ref = chartInfo.getYField(i);
         updateChartRefForPreAggregation(ref, dimColumnMapping, measureFullNames);
      }

      // Update group fields
      for(int i = 0; i < chartInfo.getGroupFieldCount(); i++) {
         ChartRef ref = chartInfo.getGroupField(i);
         updateChartRefForPreAggregation(ref, dimColumnMapping, measureFullNames);
      }

      // Update aesthetic refs
      updateAestheticRefForPreAggregation(chartInfo.getColorField(), dimColumnMapping, measureFullNames);
      updateAestheticRefForPreAggregation(chartInfo.getShapeField(), dimColumnMapping, measureFullNames);
      updateAestheticRefForPreAggregation(chartInfo.getSizeField(), dimColumnMapping, measureFullNames);
      updateAestheticRefForPreAggregation(chartInfo.getTextField(), dimColumnMapping, measureFullNames);
   }

   private void updateChartRefForPreAggregation(
      ChartRef ref,
      Set<String> dimColumnMapping,
      Set<String> pushedMeasureFullNames)
   {
      if(ref == null) {
         return;
      }

      if(ref instanceof VSChartAggregateRef aggRef) {
         // If this measure was pushed to worksheet, just set formula to NONE
         // The column name stays the same since aggRef.getFullName() already matches worksheet output
         if(pushedMeasureFullNames.contains(aggRef.getFullName())) {
            aggRef.setColumnValue(aggRef.getName());
            aggRef.setFormulaValue(AggregateFormula.NONE.getFormulaName());
         }
      }
      else if(ref instanceof VSChartDimensionRef dimRef) {
         if(dimColumnMapping.contains(dimRef.getFullName())) {
            dimRef.setGroupColumnValue(dimRef.getFullName());
            clearDateLevelAfterPreAggregation(dimRef);
         }
      }
   }

   /**
    * Reset a dimension the worksheet has already bucketed to NONE date level.
    *
    * <p>The level must be written as the DESIGN-time value, not only through {@code setDateLevel}.
    * {@code setDateLevel} assigns the transient {@code dlevel} override, which
    * {@code VSDimensionRef.writeContents} never serializes, so it is gone the moment the viewsheet is
    * persisted or its refs are rebuilt — and a date-typed dimension with no level value falls back to
    * the YEAR default ({@code WizardRecommenderUtil.setDefaultDateLevel}). The chart then re-grouped a
    * column the worksheet had already reduced to months, rendering {@code Year(Month(ORDER_DATE))} and
    * collapsing a 12-point monthly series into one bar. Same reason
    * {@link WizAutoBindingService#applyDateGroup} writes the level value rather than the override.
    */
   private void clearDateLevelAfterPreAggregation(VSDimensionRef dimRef) {
      dimRef.setDateLevelValue(String.valueOf(XConstants.NONE_DATE_GROUP));
      dimRef.setDateLevel(DateRangeRef.NONE);
   }

   private void updateAestheticRefForPreAggregation(
      AestheticRef aref,
      Set<String> dimColumnMapping,
      Set<String> pushedMeasureFullNames)
   {
      if(aref == null) {
         return;
      }

      DataRef dataRef = aref.getDataRef();

      if(dataRef instanceof ChartRef chartRef) {
         updateChartRefForPreAggregation(chartRef, dimColumnMapping, pushedMeasureFullNames);
      }
   }

   private void updateCrosstabBindingForPreAggregation(
      VSCrosstabInfo crosstabInfo,
      PreAggregationMapping preAggMapping)
   {
      Set<String> dimColumnMapping = preAggMapping.dimColumnMapping();
      Set<String> pushedMeasureFullNames = preAggMapping.pushedMeasureFullNames();

      // Update row and col headers
      updateDimensionRefsForPreAggregation(crosstabInfo.getDesignRowHeaders(), dimColumnMapping);
      updateDimensionRefsForPreAggregation(crosstabInfo.getDesignColHeaders(), dimColumnMapping);

      // Update aggregates
      updateAggregateRefsForPreAggregation(crosstabInfo.getDesignAggregates(), pushedMeasureFullNames);
   }

   /**
    * Updates VSDimensionRef elements in the array for pre-aggregation.
    * For dimensions with date grouping that were pushed to worksheet, clears the date level.
    */
   private void updateDimensionRefsForPreAggregation(DataRef[] refs, Set<String> dimColumnMapping) {
      if(refs == null) {
         return;
      }

      for(DataRef ref : refs) {
         if(ref instanceof VSDimensionRef dimRef) {
            int dateLevel = dimRef.getDateLevel();

            if(XSchema.isDateType(dimRef.getDataType()) && dateLevel != XConstants.NONE_DATE_GROUP
               && dimColumnMapping.contains(dimRef.getFullName()))
            {
               dimRef.setGroupColumnValue(dimRef.getFullName());
               clearDateLevelAfterPreAggregation(dimRef);
            }
         }
      }
   }

   /**
    * Updates VSAggregateRef elements in the array for pre-aggregation.
    * For measures that were pushed to worksheet, sets formula to NONE.
    */
   private void updateAggregateRefsForPreAggregation(DataRef[] refs, Set<String> pushedMeasureFullNames) {
      if(refs == null) {
         return;
      }

      for(DataRef ref : refs) {
         if(ref instanceof VSAggregateRef aggRef) {
            String fullName = aggRef.getFullName();

            if(pushedMeasureFullNames.contains(fullName)) {
               aggRef.setColumnValue(aggRef.getName());
               aggRef.setFormulaValue(AggregateFormula.NONE.getFormulaName());
            }
         }
      }
   }

   private void updateOutputBindingForPreAggregation(
      OutputVSAssembly output,
      PreAggregationMapping preAggMapping)
   {
      ScalarBindingInfo sbinfo = output.getScalarBindingInfo();

      if(sbinfo == null) {
         return;
      }

      Set<String> pushedMeasureFullNames = preAggMapping.pushedMeasureFullNames();
      DataRef column = sbinfo.getColumn();

      if(column != null && sbinfo.getAggregateValue() != null) {
         // Use design-time getColumn2Value() to match collectOutputFlatBinding, not resolved
         // getSecondaryColumn().getName() which can return a different string
         String col2 = sbinfo.getColumn2Value();
         String fullName = buildVSAggregateRefFullName(
            sbinfo.getColumnValue(),
            sbinfo.getAggregateValue(),
            col2 != null && !col2.isEmpty() ? col2 : null,
            sbinfo.getN() != 0 ? sbinfo.getN() : null);

         if(pushedMeasureFullNames.contains(fullName)) {
            sbinfo.setAggregateValue(AggregateFormula.NONE.getFormulaName()); // Data already aggregated
         }
      }
   }

   /**
    * Deletes the persisted viewsheet identified by the given asset entry identifier.
    *
    * @param identifier the identifier returned by a previous {@link #createViewsheet} call
    * @param user       the current user
    *
    * @throws IllegalArgumentException if the identifier cannot be parsed
    * @throws Exception if the repository removal fails
    */
   public void deleteViewsheet(String identifier, Principal user) throws Exception {
      // Action-level gate ("Visual Composer -> Data Viewsheet"): removeSheet enforces the per-asset
      // DELETE ACL, but require the composer action right too, consistent with the other wiz
      // viewsheet operations.
      if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(Catalog.getCatalog().getString(
            "composer.authorization.permissionDenied"));
      }

      AssetEntry entry = AssetEntry.createAssetEntry(identifier);

      if(entry == null) {
         throw new IllegalArgumentException("Cannot parse viewsheet identifier: " + identifier);
      }

      String path = entry.getPath();

      if(path == null || !path.startsWith(WizVisualizationService.VISUALIZATION_ROOT_FOLDER_PATH + "/")) {
         throw new IllegalArgumentException(
            "Viewsheet is not in the managed visualizations folder and cannot be deleted: " + path);
      }

      AssetEntry wsEntry = null;

      try {
         // AssetContent.NO_DATA strips assembly/embeddedData nodes but preserves
         // <worksheetEntry>, so getBaseEntry() is always populated at this level.
         AbstractSheet sheet = engine.getSheet(entry, user, true, AssetContent.NO_DATA);

         if(sheet instanceof Viewsheet vs) {
            AssetEntry baseEntry = vs.getBaseEntry();

            if(baseEntry != null && baseEntry.getPath() != null &&
               baseEntry.getPath().startsWith(GenerateWsService.WORKSHEET_ROOT_FOLDER_PATH + "/"))
            {
               wsEntry = baseEntry;
            }
         }
      }
      catch(Exception e) {
         LOG.warn("Failed to retrieve source worksheet entry for viewsheet [{}]",
                  identifier, e);
      }

      engine.removeSheet(entry, user, true);

      // Wiz enforces a strict 1-viewsheet-to-1-worksheet contract: each wiz viewsheet
      // owns its worksheet exclusively, so no dependency check is needed before deletion.
      if(wsEntry != null) {
         try {
            engine.removeSheet(wsEntry, user, true);
         }
         catch(Exception e) {
            LOG.warn("Failed to delete source worksheet [{}] for viewsheet [{}]",
                     wsEntry.toIdentifier(), identifier, e);
         }
      }
   }

   /**
    * Removes a single assembly from a live runtime viewsheet and persists the change
    * back to the managed visualization asset so it survives runtime expiry. Idempotent —
    * a missing/expired runtime or an already-absent assembly is treated as success.
    *
    * @param runtimeId    the runtime viewsheet id (visualizationId on the wiz side)
    * @param assemblyName the assembly to remove
    * @param user         the current user
    */
   public void removeVisualization(String runtimeId, String assemblyName, Principal user)
      throws Exception
   {
      // Action-level gate ("Visual Composer -> Data Viewsheet"): mutates and persists a viewsheet,
      // so require the composer action right. The setSheet write below still enforces the WRITE ACL.
      if(!securityEngine.checkPermission(user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(Catalog.getCatalog().getString(
            "composer.authorization.permissionDenied"));
      }

      if(runtimeId == null || runtimeId.isEmpty() || assemblyName == null || assemblyName.isEmpty()) {
         throw new IllegalArgumentException("runtimeId and assemblyName are required");
      }

      RuntimeViewsheet rvs;

      try {
         rvs = viewsheetService.getViewsheet(runtimeId, user);
      }
      catch(Exception e) {
         LOG.warn("Runtime viewsheet [{}] unavailable; skipping assembly removal: {}",
                  runtimeId, e.getMessage());
         return;
      }

      if(rvs == null) {
         LOG.warn("Runtime viewsheet [{}] not found; skipping assembly removal", runtimeId);
         return;
      }

      Viewsheet vs = rvs.getViewsheet();

      if(vs == null || vs.getAssembly(assemblyName) == null) {
         return; // idempotent: nothing to remove
      }

      vs.removeAssembly(assemblyName);
      rvs.getViewsheetSandbox().ifPresent(box -> {
         box.resetDataMap(assemblyName);

         try {
            box.clearGraph(assemblyName);
         }
         catch(Exception ignore) {}
      });

      // Persist the removal so it survives runtime expiry. Only write back when the runtime
      // is backed by a managed visualization entry (mirrors deleteViewsheet's folder guard);
      // a transient/unsaved runtime has no persistent entry and is left runtime-only.
      AssetEntry entry = rvs.getEntry();
      String path = entry != null ? entry.getPath() : null;

      if(path != null &&
         (path.startsWith(WizVisualizationService.VISUALIZATION_ROOT_FOLDER_PATH + "/") ||
          path.startsWith(WizVisualizationService.VISUALIZATION_COMPONENTS_FOLDER_PATH + "/")))
      {
         engine.setSheet(entry, vs, user, true);
      }
   }

   /**
    * Holds the mapping information from pushAggregationToWorksheet.
    *
    * @param dimColumnMapping       set of DateRangeRef column names (for date grouping) that were pushed to worksheet
    * @param pushedMeasureFullNames set of measure fullNames (e.g., "Sum(Amount)") that were pushed to worksheet
    */
   record PreAggregationMapping(
      Set<String> dimColumnMapping,
      Set<String> pushedMeasureFullNames
   )
   {
   }

   private final ViewsheetService viewsheetService;
   /**
    * After the base worksheet was rewritten in place, refresh the caller's other open runtimes on
    * it (Bug #83967): each holds its own copy of the worksheet and cached per-assembly data, so
    * without this a chart opened before the write keeps computing over the old worksheet. The
    * runtime being edited is excluded; the caller reloads it itself. Runtimes that could not be
    * refreshed are reported as warnings.
    */
   void refreshOtherRuntimes(AssetEntry wsEntry, Principal user, RuntimeViewsheet current,
                             List<ApplyWarning> warnings)
   {
      ConnectedViewsheetRefresher.Result refresh = ConnectedViewsheetRefresher.refresh(
         viewsheetService, broadcast, wsEntry, user, Set.of(current.getID()));

      if(!refresh.stale().isEmpty()) {
         warnings.add(new ApplyWarning("worksheetRefresh",
            "The worksheet changed but these open viewsheets could not be refreshed and may still " +
               "show the old data: " + String.join(", ", refresh.stale())));
      }
   }

   @Autowired(required = false)
   public void setBroadcast(SheetAgentBroadcastService broadcast) {
      this.broadcast = broadcast;
   }

   private SheetAgentBroadcastService broadcast;
   private final AssetRepository engine;
   private final SecurityEngine securityEngine;
   private final SyncInfoHandler syncInfoHandler;
   private final VSWizardTemporaryInfoService temporaryInfoService;
   private final ScriptImageService scriptImageService;
   private DateComparisonService dateComparisonService;

   private static final Logger LOG = LoggerFactory.getLogger(WizVsService.class);
   private static final Map<Class<?>, BiFunction<Viewsheet, String, VSAssembly>> ASSEMBLY_FACTORIES = Map.of(
      ChartVSAssembly.class, ChartVSAssembly::new,
      CrosstabVSAssembly.class, CrosstabVSAssembly::new,
      TableVSAssembly.class, TableVSAssembly::new,
      GaugeVSAssembly.class, GaugeVSAssembly::new,
      TextVSAssembly.class, TextVSAssembly::new
   );
   static final int MAX_ROWS = 10_000;
}
