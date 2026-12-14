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

import inetsoft.uql.asset.Assembly;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.StaticColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.DateCompareAbleAssemblyInfo;
import inetsoft.uql.viewsheet.internal.DateComparisonInfo;
import inetsoft.uql.viewsheet.internal.DateComparisonUtil;
import inetsoft.util.Tool;
import inetsoft.web.wiz.model.ApplyWarning;

import java.awt.Color;
import java.util.*;

/**
 * Carries the chart settings a user set with set_chart_format / apply_date_comparison /
 * set_chart_colors across a replace-in-place re-bind (update_binding).
 *
 * <p>The re-bind builds the replacement from the recommender's temporary chart, which never saw those
 * settings, so a chart title, the axis titles, a date comparison and a static colour were all lost
 * without a word. Each setting is carried only where it still means what it did, and one that cannot
 * be carried is dropped and reported, option named as the tool that set it names it
 * ({@code chartTitle}, {@code xAxisTitle}, {@code yAxisTitle}, {@code dateComparison},
 * {@code staticColor}). Sits beside {@link HighlightTypeCarry}, which does the same for highlights.
 *
 * <p>Only these settings are carried; other set_chart_format options (axis scale, legend position,
 * markers) are not touched here.
 */
final class ChartSettingsCarry {
   private ChartSettingsCarry() {
   }

   /**
    * Carries title, axis titles and static colours from {@code source} (the chart being replaced)
    * onto {@code target}, and the date comparison when {@code vs} is given. Run after the replacement
    * is bound and before it is executed.
    *
    * @return one warning per setting that could not be kept; empty when nothing was lost.
    */
   static List<ApplyWarning> carryOnReplace(VSAssembly source, VSAssembly target, Viewsheet vs) {
      List<ApplyWarning> warnings = new ArrayList<>();

      if(!(source instanceof ChartVSAssembly oldChart) || oldChart.getVSChartInfo() == null ||
         !(oldChart.getVSAssemblyInfo() instanceof ChartVSAssemblyInfo oldInfo))
      {
         return warnings;
      }

      ChartVSAssembly newChart = target instanceof ChartVSAssembly c && c.getVSChartInfo() != null &&
         c.getVSAssemblyInfo() instanceof ChartVSAssemblyInfo ? c : null;

      String title = userSetTitle(oldChart, oldInfo);
      Map<String, String> axisTitles = userSetAxisTitles(oldInfo);
      Map<String, Color> colors = staticColors(oldChart.getVSChartInfo());
      boolean dateComparison = oldInfo.getDateComparisonInfo() != null ||
         !Tool.isEmptyString(oldInfo.getComparisonShareFrom());

      if(newChart == null) {
         String why = "the re-bound assembly is not a chart";

         if(title != null) {
            warnings.add(titleWarning("chartTitle", "The chart title '" + title + "'", why));
         }

         axisTitles.forEach((option, value) ->
            warnings.add(titleWarning(option, "The " + option.substring(0, 1) + "-axis title '" + value + "'", why)));

         if(dateComparison) {
            warnings.add(new ApplyWarning(
               "dateComparison", "The chart's date comparison was not kept by the re-bind: " + why + "."));
         }

         if(!colors.isEmpty()) {
            warnings.add(new ApplyWarning(
               "staticColor", "The chart's measure colours were not kept by the re-bind: " + why + "."));
         }

         return warnings;
      }

      carryTitle(title, newChart);
      carryAxisTitles(axisTitles, oldChart, newChart, warnings);

      if(dateComparison) {
         carryDateComparison(oldInfo, newChart, vs, warnings);
      }

      if(!colors.isEmpty()) {
         carryStaticColors(colors, newChart, warnings);
      }

      return warnings;
   }

   /**
    * After the replacement has executed: a carried date comparison that StyleBI left inert (the new
    * binding has no date axis to compare over) is removed again and reported, so the chart does not
    * claim a comparison it does not draw.
    */
   static List<ApplyWarning> verifyDateComparison(VSAssembly target) {
      if(!(target instanceof ChartVSAssembly chart) ||
         !(chart.getVSAssemblyInfo() instanceof ChartVSAssemblyInfo info) ||
         info.getDateComparisonInfo() == null || DateComparisonUtil.appliedDateComparison(info))
      {
         return List.of();
      }

      info.resetRuntimeDateComparisonInfo();
      return List.of(new ApplyWarning(
         "dateComparison",
         "The chart's date comparison was not kept by the re-bind: the re-bound chart has no date " +
            "field to compare over."));
   }

   private static void carryTitle(String title, ChartVSAssembly target) {
      if(title == null) {
         return;
      }

      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) target.getVSAssemblyInfo();
      info.setTitleValue(title);
      info.setTitleVisible(true);
   }

   /**
    * The chart title when a user set it: not blank, not the generic "Chart", and not the title the
    * binding derives for the old chart (what applyGridTitle put there on creation), from either
    * its field captions or, for a title stored before captions were used, its raw names. A re-bind that
    * changes a measure would otherwise keep a stale "Sum(x) by y" over an "Average(x)" chart.
    */
   static String userSetTitle(ChartVSAssembly chart, ChartVSAssemblyInfo info) {
      String title = info.getTitleValue();

      if(Tool.isEmptyString(title) || "Chart".equals(title) ||
         title.equals(WizVsService.deriveChartTitle(chart, true)) ||
         title.equals(WizVsService.deriveChartTitle(chart, false)))
      {
         return null;
      }

      return title;
   }

   private static Map<String, String> userSetAxisTitles(ChartVSAssemblyInfo info) {
      Map<String, String> titles = new LinkedHashMap<>();
      ChartDescriptor desc = info.getChartDescriptor();
      TitlesDescriptor td = desc == null ? null : desc.getTitlesDescriptor();

      if(td == null) {
         return titles;
      }

      String x = td.getXTitleDescriptor() == null ? null : td.getXTitleDescriptor().getTitleValue();
      String y = td.getYTitleDescriptor() == null ? null : td.getYTitleDescriptor().getTitleValue();

      if(!Tool.isEmptyString(x)) {
         titles.put("xAxisTitle", x);
      }

      if(!Tool.isEmptyString(y)) {
         titles.put("yAxisTitle", y);
      }

      return titles;
   }

   /**
    * An axis title names what the axis shows, so it is kept only while the axis still shows the same
    * fields: x while the x fields are unchanged, y while the y measures are unchanged. A title the new
    * chart already has (from a field label in the same request) wins over the carried one.
    */
   private static void carryAxisTitles(Map<String, String> titles, ChartVSAssembly oldChart,
                                       ChartVSAssembly newChart, List<ApplyWarning> warnings)
   {
      if(titles.isEmpty()) {
         return;
      }

      ChartDescriptor desc = ((ChartVSAssemblyInfo) newChart.getVSAssemblyInfo()).getChartDescriptor();
      TitlesDescriptor td = desc == null ? null : desc.getTitlesDescriptor();
      VSChartInfo oldInfo = oldChart.getVSChartInfo();
      VSChartInfo newInfo = newChart.getVSChartInfo();

      for(Map.Entry<String, String> entry : titles.entrySet()) {
         boolean x = "xAxisTitle".equals(entry.getKey());
         boolean same = x
            ? names(oldInfo.getXFields()).equals(names(newInfo.getXFields()))
            : names(oldInfo.getYFields()).equals(names(newInfo.getYFields()));
         TitleDescriptor target = td == null ? null : x ? td.getXTitleDescriptor() : td.getYTitleDescriptor();

         if(target == null) {
            warnings.add(titleWarning(entry.getKey(),
               "The " + (x ? "x" : "y") + "-axis title '" + entry.getValue() + "'",
               "the re-bound chart has no such axis title"));
         }
         else if(!same) {
            warnings.add(titleWarning(entry.getKey(),
               "The " + (x ? "x" : "y") + "-axis title '" + entry.getValue() + "'",
               "the re-bind changed the " + (x ? "x fields" : "y measures") + " it described"));
         }
         else if(Tool.isEmptyString(target.getTitleValue())) {
            target.setTitleValue(entry.getValue());
         }
      }
   }

   private static void carryDateComparison(ChartVSAssemblyInfo oldInfo, ChartVSAssembly newChart,
                                           Viewsheet vs, List<ApplyWarning> warnings)
   {
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) newChart.getVSAssemblyInfo();
      DateComparisonInfo dc = oldInfo.getDateComparisonInfo();
      String shareFrom = oldInfo.getComparisonShareFrom();
      String problem = null;

      if(!Tool.isEmptyString(shareFrom)) {
         Assembly from = vs == null ? null : vs.getAssembly(shareFrom);

         if(from == null || from.getName().equals(newChart.getName()) ||
            !(from instanceof VSAssembly va) ||
            !(va.getVSAssemblyInfo() instanceof DateCompareAbleAssemblyInfo))
         {
            shareFrom = null;

            if(dc == null) {
               problem = "the chart it was shared from is gone";
            }
         }
      }

      if(problem == null && dc == null && Tool.isEmptyString(shareFrom)) {
         return;
      }

      if(problem == null && !DateComparisonUtil.supportDateComparison(newChart.getVSChartInfo(), false)) {
         problem = "the re-bound chart has no date field on an axis to compare over";
      }

      if(problem != null) {
         warnings.add(new ApplyWarning(
            "dateComparison", "The chart's date comparison was not kept by the re-bind: " + problem + "."));
         return;
      }

      if(vs != null) {
         vs.clearSharedFrames();
      }

      info.setDateComparisonInfo(dc == null ? null : dc.clone());
      info.setComparisonShareFrom(shareFrom);
      info.setDateComparisonEnabledValue(oldInfo.getDateComparisonEnabledValue());
   }

   /** Design-ref static colours, keyed by the measure's full name; only a colour somebody set. */
   private static Map<String, Color> staticColors(VSChartInfo info) {
      Map<String, Color> colors = new LinkedHashMap<>();

      for(VSChartAggregateRef ref : designAggregates(info)) {
         if(ref.getColorFrameWrapper() instanceof StaticColorFrameWrapper wrapper &&
            wrapper.getUserColor() != null && ref.getFullName() != null)
         {
            colors.putIfAbsent(ref.getFullName(), wrapper.getUserColor());
         }
      }

      return colors;
   }

   /**
    * Paints each carried colour onto the measure of the same full name (design and runtime refs), so a
    * measure whose aggregate changed ("Sum(x)" to "Average(x)") is a different measure and keeps the
    * default. Nothing is carried onto a chart with a colour field: its colour comes from that field.
    */
   private static void carryStaticColors(Map<String, Color> colors, ChartVSAssembly target,
                                         List<ApplyWarning> warnings)
   {
      VSChartInfo info = target.getVSChartInfo();
      List<String> lost = new ArrayList<>();

      if(info.getColorField() != null) {
         lost.addAll(colors.keySet());
      }
      else {
         Set<String> painted = new HashSet<>();

         for(VSChartAggregateRef ref : allAggregates(info)) {
            Color color = colors.get(ref.getFullName());

            if(color != null && ref.getColorFrameWrapper() instanceof StaticColorFrameWrapper wrapper) {
               wrapper.setUserColor(color);
               painted.add(ref.getFullName());
            }
         }

         colors.keySet().stream().filter(n -> !painted.contains(n)).forEach(lost::add);
      }

      if(!lost.isEmpty()) {
         warnings.add(new ApplyWarning(
            "staticColor",
            "The colour set on " + String.join(", ", lost) + " was not kept by the re-bind: " +
               (info.getColorField() != null ? "the re-bound chart colours by a field"
                  : "that measure is no longer bound as it was") + "."));
      }
   }

   private static List<VSChartAggregateRef> designAggregates(VSChartInfo info) {
      return aggregates(info, false);
   }

   private static List<VSChartAggregateRef> allAggregates(VSChartInfo info) {
      return aggregates(info, true);
   }

   private static List<VSChartAggregateRef> aggregates(VSChartInfo info, boolean runtime) {
      List<DataRef> refs = new ArrayList<>();
      List<ChartRef[]> slots = new ArrayList<>(List.of(info.getYFields(), info.getXFields()));

      if(runtime) {
         slots.add(info.getRTYFields());
         slots.add(info.getRTXFields());
      }

      for(ChartRef[] slot : slots) {
         if(slot != null) {
            refs.addAll(Arrays.asList(slot));
         }
      }

      for(boolean rt : runtime ? new boolean[]{ false, true } : new boolean[]{ false }) {
         List<ChartAggregateRef> aesthetic = info.getAestheticAggregateRefs(rt);

         if(aesthetic != null) {
            refs.addAll(aesthetic);
         }
      }

      List<VSChartAggregateRef> result = new ArrayList<>();
      Set<DataRef> seen = Collections.newSetFromMap(new IdentityHashMap<>());

      for(DataRef ref : refs) {
         if(ref instanceof VSChartAggregateRef agg && seen.add(ref)) {
            result.add(agg);
         }
      }

      return result;
   }

   private static List<String> names(ChartRef[] refs) {
      List<String> names = new ArrayList<>();

      for(ChartRef ref : refs == null ? new ChartRef[0] : refs) {
         names.add(ref.getFullName());
      }

      return names;
   }

   private static ApplyWarning titleWarning(String option, String what, String why) {
      return new ApplyWarning(option, what + " was not kept by the re-bind: " + why + ".");
   }
}
