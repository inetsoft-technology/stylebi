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
package inetsoft.web.composer.vs.richtitle;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.cluster.*;
import inetsoft.graph.EGraph;
import inetsoft.graph.LegendSpec;
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.report.StyleFont;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.WorksheetEngine;
import inetsoft.report.composition.execution.ChartDataTime;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.ChartKeyLegends;
import inetsoft.report.composition.graph.ChartKeyTable;
import inetsoft.report.composition.graph.ChartSeriesTable;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.ConfirmException;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.ChartDescriptor;
import inetsoft.uql.viewsheet.graph.LegendDescriptor;
import inetsoft.uql.viewsheet.graph.LegendsDescriptor;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Catalog;
import inetsoft.util.MessageException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Insets;
import java.security.Principal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Opens an assembly's title in the rich title dialog and resolves the dialog's drafts.
 */
@Service
@ClusterProxy
public class RichTitleDialogService {
   public RichTitleDialogService(ViewsheetService viewsheetService) {
      this.viewsheetService = viewsheetService;
   }

   /**
    * @return the stored rich title, else the plain title converted, or null unless the assembly
    *         is marked and can show a rich title.
    */
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public RichTitleDialogModel getModel(@ClusterProxyKey String runtimeId, String objectId,
                                        Principal principal)
      throws Exception
   {
      return VSUtil.globalShareVsRunInHostScope(runtimeId, principal,
                                                () -> getModel0(runtimeId, objectId, principal));
   }

   private RichTitleDialogModel getModel0(String runtimeId, String objectId, Principal principal)
      throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      RichTitleAssemblyInfo info = getMarkedHost(rvs, objectId);

      if(info == null) {
         return null;
      }

      RichTitle rich = info.getRichTitle();
      boolean scriptSetsTitle = RichTitleScriptScan.setsTitle((VSAssemblyInfo) info);
      List<String> scriptRunNames = RichTitleScriptScan.runNames((VSAssemblyInfo) info);

      if(rich != null) {
         RichTitle copy = rich.clone();
         copy.repairRunIds();
         return new RichTitleDialogModel(RichTitleDrafts.fromRichTitle(copy), true,
                                         scriptSetsTitle, scriptRunNames);
      }

      String plain = info instanceof TitledVSAssemblyInfo titled ? titled.getTitleValue() : null;
      return new RichTitleDialogModel(RichTitleDrafts.fromPlain(plain), false,
                                      scriptSetsTitle, scriptRunNames);
   }

   /**
    * @return the stored footer, else a new one, or null unless the assembly is a marked chart.
    */
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public RichTitleDialogModel getFooterModel(@ClusterProxyKey String runtimeId, String objectId,
                                              Principal principal)
      throws Exception
   {
      return VSUtil.globalShareVsRunInHostScope(runtimeId, principal, () -> {
         RichTitleAssemblyInfo info =
            getMarkedHost(viewsheetService.getViewsheet(runtimeId, principal), objectId);
         return info instanceof ChartVSAssemblyInfo chart ?
            new RichTitleDialogModel(RichTitleDrafts.fromFooter(chart.getFooter()),
                                     chart.getFooter() != null) : null;
      });
   }

   /**
    * @return the outputs bound to one aggregate value, or an empty list unless the assembly is
    *         marked and can show a rich title.
    */
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public List<RichTitleTextValue> getTextValues(@ClusterProxyKey String runtimeId,
                                                 String objectId, Principal principal)
      throws Exception
   {
      return VSUtil.globalShareVsRunInHostScope(runtimeId, principal, () -> {
         RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
         RichTitleAssemblyInfo info = getMarkedHost(rvs, objectId);

         if(info == null) {
            return new ArrayList<>();
         }

         // the assembly's own sheet, which is an embedded one for an assembly inside it
         return textValues(info.getViewsheet(), rvs);
      });
   }

   /**
    * @return what the chart's date comparison offers, or null unless the assembly is a marked
    *         chart.
    */
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public RichTitleComparisonModel getComparison(@ClusterProxyKey String runtimeId,
                                                 String objectId, Principal principal)
      throws Exception
   {
      return VSUtil.globalShareVsRunInHostScope(runtimeId, principal, () -> {
         RichTitleAssemblyInfo info =
            getMarkedHost(viewsheetService.getViewsheet(runtimeId, principal), objectId);
         return info instanceof ChartVSAssemblyInfo chart ?
            RichTitleComparisons.model(chart) : null;
      });
   }

   /**
    * @return the outputs of the sheet (embedded sheets excluded) bound to one aggregate value,
    *         by name.
    */
   static List<RichTitleTextValue> textValues(Viewsheet vs, RuntimeViewsheet rvs) {
      List<RichTitleTextValue> values = new ArrayList<>();

      for(Assembly assembly : vs.getAssemblies()) {
         if(!(assembly instanceof OutputVSAssembly)) {
            continue;
         }

         OutputVSAssembly output = (OutputVSAssembly) assembly;
         ScalarBindingInfo binding = output.getScalarBindingInfo();

         if(binding == null || isEmpty(binding.getTableName()) ||
            isEmpty(binding.getColumnValue()))
         {
            continue;
         }

         String aggregate = binding.getAggregateValue();
         boolean aggregated = !isEmpty(aggregate) && !"none".equalsIgnoreCase(aggregate) ||
            VSUtil.isAggregateCalc(
               vs.getCalcField(binding.getTableName(), binding.getColumnValue()));

         if(!aggregated) {
            continue;
         }

         OutputVSAssemblyInfo info = (OutputVSAssemblyInfo) output.getVSAssemblyInfo();
         String visible = info.getVisibleValue();
         boolean hidden = "false".equals(visible) || "hide".equals(visible);
         values.add(new RichTitleTextValue(output.getName(),
                                           VSUtil.getBindingDescription(info, rvs), hidden));
      }

      values.sort(Comparator.comparing(RichTitleTextValue::getName,
                                       String.CASE_INSENSITIVE_ORDER));
      return values;
   }

   private static boolean isEmpty(String value) {
      return value == null || value.isEmpty();
   }

   /**
    * Resolves a draft on a copy of the assembly, as the assembly would draw it.
    * @return the preview, or null unless the assembly is marked and can show a rich title.
    */
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public RichTitlePreviewModel preview(@ClusterProxyKey String runtimeId, String objectId,
                                        RichTitlePreviewRequest request, Principal principal)
      throws Exception
   {
      return VSUtil.globalShareVsRunInHostScope(runtimeId, principal,
         () -> preview0(runtimeId, objectId, request, principal));
   }

   private RichTitlePreviewModel preview0(String runtimeId, String objectId,
                                          RichTitlePreviewRequest request, Principal principal)
      throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      RichTitleAssemblyInfo info = getMarkedHost(rvs, objectId);

      if(info == null) {
         return null;
      }

      if(request != null && request.isFooter()) {
         return info instanceof ChartVSAssemblyInfo c ?
            previewFooter(rvs, objectId, c, request, principal) : null;
      }

      // only a chart has a plot, series, legends and a date comparison
      ChartVSAssemblyInfo chart = info instanceof ChartVSAssemblyInfo c ? c : null;
      RichTitleAssemblyInfo copy =
         (RichTitleAssemblyInfo) ((VSAssemblyInfo) info).clone();
      RichTitle rich = RichTitleDrafts.toRichTitle(request == null ? null : request.getDraft());
      copy.setRichTitle(rich);
      applyOverrides(copy, request);

      // only a first rich title drops the set height on OK
      boolean openedPlain = request != null && request.getOpenedPlain() != null ?
         request.getOpenedPlain() : info.getRichTitle() == null;

      if(openedPlain && copy instanceof TitledVSAssemblyInfo titled) {
         titled.setUserTitleHeight(false);
         titled.setTitleHeightValue(titled.getLegacyTitleHeight());
      }

      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElse(null);
      VSAssembly assembly = rvs.getViewsheet().getAssembly(objectId);
      // a failed expression leaves its run's value null
      Map<DynamicValue, String> failures = new IdentityHashMap<>();
      RichTitleEvaluation.evaluate(box, assembly, rich.getDynamicValues(), rich, failures);

      EGraph graph = chart == null ? null : plotGraph(box, objectId, chart);
      ChartSeriesTable table = chart == null ? null :
         ChartSeriesTable.of(graph, chart.getVSChartInfo());
      KeyEntries keys = KeyEntries.NONE;
      // empty only as read from a plot
      boolean keyEmpty = false;

      RichTitleLegendSymbolsModel legendSymbols = null;

      if(copy instanceof ChartVSAssemblyInfo chartCopy) {
         chartCopy.setSeriesColors(table);
      }

      if(chart != null && rich.hasKey()) {
         List<ChartKeyLegends.Source> sources = List.of();

         try {
            sources = legendSources(graph);
            legendSymbols = RichTitleLegendSymbols.model(chart, sources);
         }
         // no legend settings, the preview still answers
         catch(RuntimeException ex) {
            LOG.warn("Rich title preview could not read the legends of {}",
                     chart.getAbsoluteName(), ex);
            sources = List.of();
            legendSymbols = null;
         }

         keys = keyTable(graph, chart, RichTitleLegendSymbols.previewSpecs(
            sources, request == null ? null : request.getLegendSymbols(),
            VizContext.of(chart)));
         ((ChartVSAssemblyInfo) copy).setKeyEntries(keys);
         keyEmpty = graph != null && keys != KeyEntries.NONE && keys.entries().isEmpty();
      }

      ResolvedRichTitle resolved = copy.resolveRichTitle();
      Insets insets = copy.getRichTitleInsets();
      boolean userHeight = !copy.isRichTitleAutoHeight();
      int setHeight = copy.getRichTitleSetHeight();
      RichTitlePreviewModel model = draw(copy, resolved, rich, rich, userHeight, keys, failures,
                                         comparisonOff(chart, rich, principal));
      model.setSample(RichTitleSample.isCut(box, objectId));

      List<ChartSeriesTable.Entry> entries = chart == null ? List.of() : legendEntries(table);
      List<RichTitleLegendRef> legendRefs = chart == null ? List.of() :
         colorLegendRefs(graph, chart);
      boolean legendShown = chart != null && isColorLegendShown(chart, legendRefs);
      model.setSeries(seriesModels(table, entries));
      model.setColorLegendShown(legendShown);
      boolean cut = userHeight &&
         keyCut(resolved, setHeight - insets.top - insets.bottom);
      model.setLegendOffer(legendShown && !cut &&
                           isLegendOffer(chart, rich, table, entries, keys, keyWhole(resolved),
                                         legendRefs));
      model.setKeyEmpty(keyEmpty);
      model.setLegendSymbols(legendSymbols);
      return model;
   }

   /**
    * Previews the title of a card being edited, which is not in the dashboard.
    * @param info     the card with the draft as its title, its values run.
    * @param failures the message of each value that failed, by identity.
    */
   public RichTitlePreviewModel previewCard(TextVSAssemblyInfo info,
                                            Map<DynamicValue, String> failures)
   {
      // an automatic height is fitted when the card is saved
      RichTitlePreviewModel model = draw(
         info, info.resolveRichTitle(), info.getRichTitle(), info.getRuntimeRichTitle(),
         info.isUserSize(), KeyEntries.NONE, failures, Map.of());
      Insets insets = info.getRichTitleInsets();
      // as wide and as high as the inside of the card
      model.setLaneHeight(Math.max(0, model.getLaneHeight() - insets.top - insets.bottom));
      return model;
   }

   /**
    * Fills in what the title of every host has.
    * @param rich  the title with the draft's own values.
    * @param shown the title whose texts are drawn; a card completes its pieces.
    */
   private RichTitlePreviewModel draw(RichTitleAssemblyInfo copy, ResolvedRichTitle resolved,
                                      RichTitle rich, RichTitle shown, boolean userHeight,
                                      KeyEntries keys, Map<DynamicValue, String> failures,
                                      Map<DynamicValue, String> comparisonOff)
   {
      Insets insets = copy.getRichTitleInsets();
      VSCompositeFormat titleFormat = copy.getRichTitleFormat();
      RunTranslator tr = copy.getRunTranslator();
      int setHeight = copy.getRichTitleSetHeight();
      RichTitlePreviewModel model = new RichTitlePreviewModel();
      model.setTitle(resolved);
      model.setDark(copy.getRichTitleContext().dark);
      model.setLaneWidth(copy.getRichTitleLaneWidth(copy.getPixelSize().width));
      model.setLaneHeight(resolved.getLaneHeight());
      model.setBackground(
         RunColor.fixed(getBackground((VSAssemblyInfo) copy, titleFormat)).toAttribute());
      model.setTitleInk(RunColor.fixed(RichTitleResolver.titleInk(titleFormat)).toAttribute());
      model.setSetHeight(setHeight);
      int need = resolved.getContentHeight() + insets.top + insets.bottom;
      boolean tooTall = userHeight && need > setHeight;
      model.setTooTall(tooTall);
      model.setNeedHeight(tooTall && keyTwoLines(resolved) ? need : 0);
      model.setPlainValue(RichTitleText.plainValue(shown, titleFormat));
      model.setFlatText(RichTitleText.flatten(shown, titleFormat, tr));
      model.setRuns(runPreviews(shown, titleFormat, tr));
      model.setBoxes(boxPreviews(shown));
      addFindings(model, rich, copy instanceof TextVSAssemblyInfo ? inObjectFont(rich) : rich,
                  titleFormat, tr, failures, comparisonOff);
      // the field's placeholder, so without the author's own sentence
      RichTitle generated = shown.clone();
      generated.setAltTextValue(null);
      model.setSpoken(RichTitleSpeech.sentence(generated, titleFormat, tr, keys,
                                               copy.getTrendPoints()));
      model.setFootnoteNote(rich.isInfoFootnote() && hasShownInfo(rich));
      return model;
   }

   /**
    * Resolves a footer's draft on a copy of the chart. A footer the chart is too small for is laid
    * out all the same.
    */
   private RichTitlePreviewModel previewFooter(RuntimeViewsheet rvs, String objectId,
                                               ChartVSAssemblyInfo chart,
                                               RichTitlePreviewRequest request,
                                               Principal principal)
   {
      ChartVSAssemblyInfo copy = (ChartVSAssemblyInfo) chart.clone();
      RichTitle stored = RichTitleDrafts.toFooter(request.getDraft());
      RichTitle footer = stored == null ? new RichTitle() : stored;
      copy.setFooter(footer);
      applyOverrides(copy, request);

      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElse(null);
      VSAssembly assembly = rvs.getViewsheet().getAssembly(objectId);
      Map<DynamicValue, String> failures = new IdentityHashMap<>();
      RichTitleEvaluation.evaluate(box, assembly, footer.getDynamicValues(), footer, failures);
      boolean timed = TitleFooter.isTimed(footer);

      if(timed) {
         // the time is known once the plot's data is read
         copy.setDataTime(DataTime.NONE);
         ChartDataTime.record(plot(box, objectId, chart), copy);
      }

      DataTime time = copy.getDataTime();
      boolean dark = copy.isFooterDark(copy.getRichTitleContext().dark);
      Dimension size = copy.getPixelSize();
      Insets insets = copy.getFootnoteInsets();
      int width = size.width - insets.left - insets.right;
      VSCompositeFormat titleFormat = copy.getRichTitleFormat();
      VSCompositeFormat format = TitleFooter.format(titleFormat, dark);
      RunTranslator tr =
         RichTitleLocalization.footerTranslator(copy.getViewsheet(), copy.getName());
      ResolvedRichTitle resolved = copy.resolveFooter(size.width, size.height, false, dark);
      boolean dropped = false;

      if(resolved == null) {
         resolved = TitleFooter.layout(footer, titleFormat, width, Integer.MAX_VALUE, dark, time,
                                       tr, TextMeasurer.common(), new ResolvedTitleCache());
         dropped = resolved != null;
      }

      RichTitle shown = TitleFooter.runtime(footer, time);
      RichTitlePreviewModel model = new RichTitlePreviewModel();
      model.setTitle(resolved);
      model.setDropped(dropped);
      model.setNoTime(timed && time.millis() == null);
      model.setDark(dark);
      model.setLaneWidth(Math.max(0, width));
      model.setLaneHeight(resolved == null ? 0 : resolved.getLaneHeight());
      model.setBackground(RunColor.fixed(getBackground(copy, null)).toAttribute());
      model.setTitleInk(RunColor.fixed(RichTitleResolver.titleInk(format)).toAttribute());
      model.setSample(RichTitleSample.isCut(box, objectId));
      model.setFlatText(RichTitleText.flatten(shown, format, tr));
      model.setRuns(runPreviews(shown, format, tr));
      addFindings(model, footer, footer, format, tr, failures, comparisonOff(chart, footer, principal));
      // the field's placeholder, so without the author's own sentence
      RichTitle generated = footer.clone();
      generated.setAltTextValue(null);
      model.setSpoken(TitleFooter.spoken(generated, titleFormat, time, tr));
      return model;
   }

   /**
    * @return the note for each expression that reads the chart's date comparison while there is
    *         none; empty when date comparison is applied, or without a chart.
    */
   private static Map<DynamicValue, String> comparisonOff(ChartVSAssemblyInfo info, RichTitle rich,
                                                          Principal principal)
   {
      if(info == null) {
         return Map.of();
      }

      Map<DynamicValue, String> notes = new IdentityHashMap<>();

      for(DynamicValue value : rich.getDynamicValues()) {
         if(DateComparisonExpressions.uses(value, info.getName())) {
            notes.put(value, "");
         }
      }

      if(!notes.isEmpty()) {
         if(RichTitleComparisons.unavailable(info) == null) {
            return Map.of();
         }

         String note = Catalog.getCatalog(principal).getString("richTitle.comparison.off");
         notes.replaceAll((value, old) -> note);
      }

      return notes;
   }

   /**
    * Adds the font, character, script and date comparison findings to the preview; a failing font
    * check leaves out only the font and character findings, and any other failure leaves out all
    * of them.
    * @param checked the title with the fonts to check.
    */
   private void addFindings(RichTitlePreviewModel model, RichTitle rich, RichTitle checked,
                            VSCompositeFormat titleFormat, RunTranslator tr,
                            Map<DynamicValue, String> failures,
                            Map<DynamicValue, String> comparisonOff)
   {
      RichTitleChecks.Result result = null;

      try {
         result = RichTitleChecks.check(checked, titleFormat, tr, fontProbe);
      }
      catch(Exception ex) {
         LOG.debug("Failed to check the fonts and expressions of a title", ex);
      }

      try {
         Map<String, List<RichTitleFinding>> found = new HashMap<>();

         if(result != null) {
            result.runs().forEach((runId, list) -> found.put(runId, new ArrayList<>(list)));
         }

         String altTextError = null;

         for(TitleRun run : rich.getRuns()) {
            addFailure(found, run, run instanceof TextRun ? ((TextRun) run).getValue() :
                          run instanceof ProgressRun ? ((ProgressRun) run).getValue() : null,
                       RichTitleFinding.Field.VALUE, failures, comparisonOff);

            if(run instanceof ProgressRun) {
               addFailure(found, run, ((ProgressRun) run).getTarget(),
                          RichTitleFinding.Field.TARGET, failures, comparisonOff);
            }

            addFailure(found, run, run.getDriver(), RichTitleFinding.Field.DRIVER,
                       failures, comparisonOff);

            if(run instanceof BadgeRun) {
               addFailure(found, run, ((BadgeRun) run).getLeadingDriver(),
                          RichTitleFinding.Field.LEADING_DRIVER, failures, comparisonOff);
            }

            if(run instanceof SymbolRun) {
               addFailure(found, run, ((SymbolRun) run).getTooltip(),
                          RichTitleFinding.Field.TOOLTIP, failures, comparisonOff);
            }
         }

         if(rich.getAltText() != null && failures.containsKey(rich.getAltText())) {
            altTextError = failures.get(rich.getAltText());
         }

         for(RichTitleRunPreview preview : model.getRuns()) {
            preview.setFindings(found.get(preview.getId()));
         }

         for(RichTitleBoxPreview preview : model.getBoxes()) {
            for(TitleCell cell : rich.getCells()) {
               CellBox cellBox = cell.getBox();
               DynamicValue own = cellBox == null ? null : cellBox.getDriver();

               if(cell.getRow() == preview.getRow() && cell.getCol() == preview.getCol()) {
                  List<RichTitleFinding> findings = expressionFindings(
                     own, RichTitleFinding.Field.DRIVER, failures, comparisonOff);

                  if(!findings.isEmpty()) {
                     preview.setFindings(findings);
                  }
               }
            }
         }

         model.setMissingTitleFont(result == null ? null : result.missingTitleFont());
         model.setAltTextError(altTextError);
      }
      catch(Exception ex) {
         LOG.debug("Failed to check the fonts and expressions of a title", ex);
      }
   }

   // on a card the default family stands for the object's font, which has its own finding
   private static RichTitle inObjectFont(RichTitle rich) {
      RichTitle copy = rich.clone();

      for(TitleRun run : copy.getRuns()) {
         if(StyleFont.isDefaultFont(run.getFont())) {
            run.setFont(null);
         }
      }

      return copy;
   }

   private static void addFailure(Map<String, List<RichTitleFinding>> found, TitleRun run,
                                  DynamicValue value, RichTitleFinding.Field field,
                                  Map<DynamicValue, String> failures,
                                  Map<DynamicValue, String> comparisonOff)
   {
      List<RichTitleFinding> findings = expressionFindings(value, field, failures, comparisonOff);

      if(!findings.isEmpty()) {
         found.computeIfAbsent(run.getId(), k -> new ArrayList<>()).addAll(findings);
      }
   }

   private static List<RichTitleFinding> expressionFindings(DynamicValue value,
                                                            RichTitleFinding.Field field,
                                                            Map<DynamicValue, String> failures,
                                                            Map<DynamicValue, String> comparisonOff)
   {
      List<RichTitleFinding> findings = new ArrayList<>();

      if(value != null && failures.containsKey(value)) {
         String message = failures.get(value);
         findings.add(RichTitleFinding.script(field, message.isEmpty() ? null : message));
      }

      if(value != null && comparisonOff.containsKey(value)) {
         findings.add(RichTitleFinding.comparison(field, comparisonOff.get(value)));
      }

      return findings;
   }

   void setFontProbe(FontProbe probe) {
      this.fontProbe = probe;
   }

   /**
    * @return true if some info symbol shows, which needs tooltip text.
    */
   private static boolean hasShownInfo(RichTitle rich) {
      for(TitleRun run : rich.getRuns()) {
         if(run instanceof SymbolRun && ((SymbolRun) run).getShape() == SymbolShape.INFO &&
            !run.isHidden())
         {
            return true;
         }
      }

      return false;
   }

   /**
    * @return the graph of the chart's plot, built if needed; null when it can't be built.
    */
   private static EGraph plotGraph(ViewsheetSandbox box, String objectId,
                                   ChartVSAssemblyInfo info)
   {
      VGraphPair pair = plot(box, objectId, info);
      return pair == null || pair.isCancelled() ? null : pair.getEGraph();
   }

   // the chart's plot, or null when it can't be built
   private static VGraphPair plot(ViewsheetSandbox box, String objectId, ChartVSAssemblyInfo info) {
      VGraphPair pair = null;

      if(box != null) {
         try {
            // the chart-areas size, so neither path rebuilds the other's plot
            pair = box.getVGraphPair(objectId, true, info.getMaxSize());
         }
         catch(MessageException | ConfirmException ex) {
            LOG.debug("Rich title has no plot of {}", objectId, ex);
         }
         catch(Exception ex) {
            LOG.warn("Rich title could not build the plot of {}", objectId, ex);
         }
      }

      return pair;
   }

   /**
    * Find the legends a chart's plot shows its colours in. Call before the title, a legend or a
    * copy of the info is made, as building the plot writes to the info.
    * @return the legends; none when the plot can't be built.
    */
   public static List<RichTitleLegendRef> colorLegendRefs(ViewsheetSandbox box, String objectId,
                                                          ChartVSAssemblyInfo info)
   {
      return colorLegendRefs(plotGraph(box, objectId, info), info);
   }

   private static List<RichTitleLegendRef> colorLegendRefs(EGraph graph, ChartVSAssemblyInfo info) {
      try {
         return ChartKeyLegends.colorLegends(graph).stream().map(RichTitleLegendRef::of).toList();
      }
      // only the chart's own colour legends count
      catch(RuntimeException ex) {
         LOG.warn("Rich title could not read the colour legends of {}",
                  info.getAbsoluteName(), ex);
         return List.of();
      }
   }

   List<ChartKeyLegends.Source> legendSources(EGraph graph) {
      return ChartKeyLegends.of(graph);
   }

   /**
    * @return the colour legend's entries of the graph; none when they can't be read.
    */
   private static KeyEntries keyTable(EGraph graph, ChartVSAssemblyInfo info,
                                      Map<VisualFrame, LegendSpec> symbolSpecs)
   {
      try {
         return ChartKeyTable.of(graph, VSChartChromeDefaults.legendItemGap(VizContext.of(info)),
                                 symbolSpecs);
      }
      // the key shows no entries, the preview still answers
      catch(RuntimeException ex) {
         LOG.warn("Rich title preview could not read the legend entries of {}",
                  info.getAbsoluteName(), ex);
         return KeyEntries.NONE;
      }
   }

   /**
    * @return the series in legend order, a hidden colour legend's too; only the items the
    *         legend hides one by one are left out.
    */
   private static List<ChartSeriesTable.Entry> legendEntries(ChartSeriesTable table) {
      List<ChartSeriesTable.Entry> entries = new ArrayList<>();

      for(ChartSeriesTable.Entry entry : table.getEntries()) {
         if(!table.isLegendItemHidden(entry.key())) {
            entries.add(entry);
         }
      }

      return entries;
   }

   static List<RichTitleSeriesModel> seriesModels(ChartSeriesTable table,
                                                  List<ChartSeriesTable.Entry> entries)
   {
      List<RichTitleSeriesModel> series = new ArrayList<>();

      for(ChartSeriesTable.Entry entry : entries) {
         SeriesKey key = stored(table, entry.key());
         RichTitleSeriesModel model = new RichTitleSeriesModel();
         model.setKey(key.toAttribute());
         model.setLabel(entry.label());
         model.setColor(entry.color() == null ? null : RunColor.fixed(entry.color()).toAttribute());
         model.setFixed(entry.fixed());
         model.setMeasure(key.isMeasure());
         model.setField(key.getField());
         model.setAggregate(key.isMeasure() ? null : key.getAggregate());
         series.add(model);
      }

      return series;
   }

   // the key a title stores for the entry; a design name, never a date-comparison name
   private static SeriesKey stored(ChartSeriesTable table, SeriesKey key) {
      return table == null ? key : table.storedKey(key);
   }

   // true if a key run resolved and none gave way to a "more" text
   static boolean keyWhole(ResolvedRichTitle resolved) {
      boolean found = false;

      for(ResolvedCell cell : resolved.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               if("key".equals(run.getKind())) {
                  if(run.getMore() != null) {
                     return false;
                  }

                  found = true;
               }
            }
         }
      }

      return found;
   }

   // true if some key run resolved on two lines
   static boolean keyTwoLines(ResolvedRichTitle resolved) {
      for(ResolvedCell cell : resolved.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               if("key".equals(run.getKind()) && run.getKeyLines() == 2) {
                  return true;
               }
            }
         }
      }

      return false;
   }

   /**
    * @param room the height the title's content has inside its set height.
    * @return true if the last line of some key run that shows an entry or a "more" text ends
    *         below the room.
    */
   static boolean keyCut(ResolvedRichTitle resolved, int room) {
      for(ResolvedCell cell : resolved.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               if(!"key".equals(run.getKind()) || run.getEntries() == null ||
                  run.getEntries().isEmpty() && run.getMore() == null)
               {
                  continue;
               }

               int one = run.getHeight() / run.getKeyLines();
               int last = run.getMoreTop() == null ? 0 : run.getMoreTop();

               for(ResolvedKeyEntry entry : run.getEntries()) {
                  last = Math.max(last, entry.getTop());
               }

               if(cell.getY() + line.getTop() + run.getTop() + last + one > room) {
                  return true;
               }
            }
         }
      }

      return false;
   }

   /**
    * @param keys the key's entries, read from the plot.
    * @param keyWhole false if the previewed key is dropped or gives way to a "more" text.
    * @param legendRefs the legends the plot shows its colours in.
    * @return true if a colour legend shows and the title has a key with whole entries, or if some
    *         series is in a shown colour legend and a shown text run names each such series; a
    *         symbol or a badge names none.
    */
   static boolean isLegendOffer(ChartVSAssemblyInfo info, RichTitle rich,
                                ChartSeriesTable table, List<ChartSeriesTable.Entry> entries,
                                KeyEntries keys, boolean keyWhole,
                                List<RichTitleLegendRef> legendRefs)
   {
      VSChartInfo cinfo = info.getVSChartInfo();
      LegendsDescriptor legends = getLegends(info);

      if(cinfo == null || legends == null || legends.getLayout() == LegendsDescriptor.NO_LEGEND) {
         return false;
      }

      // a key with no entries names no colour
      if(rich.hasKey() && keyWhole && !keys.entries().isEmpty() &&
         isColorLegendShown(info, legendRefs))
      {
         return true;
      }

      Set<SeriesKey> named = new HashSet<>();

      for(TitleRun run : rich.getRuns()) {
         if(run instanceof TextRun && !(run instanceof BadgeRun) && run.getSeries() != null &&
            !run.isHidden())
         {
            named.add(run.getSeries());
         }
      }

      boolean shown = false;

      for(ChartSeriesTable.Entry entry : entries) {
         // a hidden colour legend's series need no name
         if(!isSeriesShown(cinfo, legends, entry.key(), legendRefs)) {
            continue;
         }

         if(!named.contains(stored(table, entry.key()))) {
            return false;
         }

         shown = true;
      }

      return shown;
   }

   // true if the series' colour legend shows, or the legend its colours are merged into
   private static boolean isSeriesShown(VSChartInfo cinfo, LegendsDescriptor legends,
                                        SeriesKey key, List<RichTitleLegendRef> legendRefs)
   {
      LegendDescriptor color = getColorLegend(cinfo, legends, key);

      if(color != null && color.isVisible()) {
         return true;
      }

      for(RichTitleLegendRef ref : legendRefs) {
         if(!ChartArea.COLOR_LEGEND.equals(ref.getType()) &&
            Objects.equals(ref.getField(), key.getField()))
         {
            List<String> measures =
               key.getAggregate() == null ? ref.getTargets() : List.of(key.getAggregate());
            LegendDescriptor merged = GraphUtil.getLegendDescriptor(
               cinfo, legends, ref.getField(), measures, ref.getType());

            if(merged != null && merged.isVisible()) {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * @return the colour legend a series shows in: on a multi-style chart a value's own
    *         measure's when it has one for the field, else the chart's.
    */
   private static LegendDescriptor getColorLegend(VSChartInfo cinfo, LegendsDescriptor legends,
                                                  SeriesKey key)
   {
      if(!key.isMeasure() && key.getAggregate() != null && cinfo.isMultiAesthetic()) {
         LegendDescriptor legend = GraphUtil.getLegendDescriptor(
            cinfo, legends, key.getField(), key.getAggregate(), ChartArea.COLOR_LEGEND);

         if(legend != null) {
            return legend;
         }
      }

      return legends.getColorLegendDescriptor();
   }

   /**
    * @return the legends the plot draws with: the runtime descriptor's, else the design one's.
    */
   private static LegendsDescriptor getLegends(ChartVSAssemblyInfo info) {
      ChartDescriptor desc = info.getRTChartDescriptor() != null ?
         info.getRTChartDescriptor() : info.getChartDescriptor();
      return desc == null ? null : desc.getLegendsDescriptor();
   }

   /**
    * @return true if some legend that hiding the colour legend hides is shown.
    */
   private static boolean isColorLegendShown(ChartVSAssemblyInfo info,
                                             List<RichTitleLegendRef> legendRefs)
   {
      LegendsDescriptor legends = getLegends(info);

      if(info.getVSChartInfo() == null || legends == null ||
         legends.getLayout() == LegendsDescriptor.NO_LEGEND)
      {
         return false;
      }

      return RichTitleLegendSymbols.targets(info.getVSChartInfo(), legends, legendRefs).stream()
         .anyMatch(LegendDescriptor::isVisible);
   }

   /**
    * @return each run's match and driver, in reading order.
    */
   static List<RichTitleRunPreview> runPreviews(RichTitle rich,
                                                        VSCompositeFormat titleFormat,
                                                        RunTranslator tr) {
      List<RichTitleRunPreview> runs = new ArrayList<>();

      for(TitleRun run : rich.getRuns()) {
         Object driver = run.getDriverValue();
         RichTitleRunPreview preview =
            new RichTitleRunPreview(run.getId(), run.getMatchName(),
                                    RichTitleMatch.driverType(driver),
                                    RichTitleMatch.driverText(driver));

         if(run instanceof TextRun) {
            preview.setText(RichTitleText.runText((TextRun) run, titleFormat, tr));
         }

         runs.add(preview);
      }

      return runs;
   }

   /**
    * @return the match and driver of each cell box that follows a run or has a driver of its own,
    * in reading order.
    */
   static List<RichTitleBoxPreview> boxPreviews(RichTitle rich) {
      List<RichTitleBoxPreview> boxes = new ArrayList<>();

      for(TitleCell cell : rich.getCells()) {
         CellBox box = cell.getBox();

         if(box != null && (hasDriverSource(box))) {
            Object driver = box.getDriverValue(cell);
            boxes.add(new RichTitleBoxPreview(cell.getRow(), cell.getCol(), box.getMatchName(),
                                              RichTitleMatch.driverType(driver),
                                              RichTitleMatch.driverText(driver)));
         }
      }

      return boxes;
   }

   private static boolean hasDriverSource(CellBox box) {
      String own = box.getDriver() == null ? null : box.getDriver().getDValue();
      return box.getFollow() != null && !box.getFollow().isEmpty() ||
         own != null && !own.isEmpty();
   }

   /**
    * @return the opaque colour behind the title: its own fill over the assembly's fill over the
    *         card surface, each translucent fill flattened over the layer below it.
    */
   private static Color getBackground(VSAssemblyInfo info, VSCompositeFormat titleFormat) {
      Color background = VSObjectChromeDefaults.cardComposite(VizContext.of(info));
      VSCompositeFormat objectFormat = info.getFormat();

      // the format of its title is the object's
      if(info instanceof TextVSAssemblyInfo card && card.isCard()) {
         return objectFormat.isDefaultCardTint() && !card.getKpiCard().isTinted() ? background :
            flattenOver(card.getCardBox().fill(), background);
      }

      if(objectFormat != null && !objectFormat.isDefaultCardTint()) {
         background = flattenOver(objectFormat.getBackground(), background);
      }

      return flattenOver(titleFormat == null ? null : titleFormat.getBackground(), background);
   }

   private static Color flattenOver(Color fill, Color backdrop) {
      return fill == null ? backdrop : VSObjectChromeDefaults.flattenOver(fill, backdrop);
   }

   /**
    * Puts the unsaved settings of the property dialog in place of the stored ones.
    */
   private static void applyOverrides(RichTitleAssemblyInfo copy,
                                      RichTitlePreviewRequest request)
   {
      if(request == null) {
         return;
      }

      if(request.getWidth() != null) {
         ((VSAssemblyInfo) copy).setPixelSize(
            new Dimension(request.getWidth(), copy.getPixelSize().height));
      }

      if(request.getHeight() != null) {
         ((VSAssemblyInfo) copy).setPixelSize(
            new Dimension(copy.getPixelSize().width, request.getHeight()));
      }

      RichTitleDraft.Padding padding = request.getPadding();

      // the lane of a chart and of a table is inside the padding
      if(padding != null &&
         (copy instanceof ChartVSAssemblyInfo || copy instanceof TableDataVSAssemblyInfo))
      {
         ((VSAssemblyInfo) copy).setPadding(new Insets(
            padding.getTop(), padding.getLeft(), padding.getBottom(), padding.getRight()));
      }

      if(!(copy instanceof TitledVSAssemblyInfo titled)) {
         return;
      }

      if(request.getTitleVisible() != null) {
         titled.setTitleVisibleValue(request.getTitleVisible());
         titled.setTitleVisible(request.getTitleVisible());
      }

      if(request.getUserTitleHeight() != null) {
         titled.setUserTitleHeight(request.getUserTitleHeight());
      }

      if(request.getTitleHeight() != null) {
         titled.setTitleHeightValue(request.getTitleHeight());
      }
   }

   /**
    * @return the assembly's info, or null when the assembly is missing, can't show a rich title or
    *         is not marked.
    */
   private static RichTitleAssemblyInfo getMarkedHost(RuntimeViewsheet rvs, String objectId) {
      Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
      RichTitleAssemblyInfo info = RichTitleAssemblyInfo.of(
         vs == null || objectId == null ? null : vs.getAssembly(objectId));
      return info != null && info.getRichTitleContext().modern ? info : null;
   }

   private final ViewsheetService viewsheetService;
   private FontProbe fontProbe = FontProbe.java2d();
   private static final Logger LOG = LoggerFactory.getLogger(RichTitleDialogService.class);
}
