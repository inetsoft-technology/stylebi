/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.web.viewsheet.model;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.internal.ConditionUtil;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.graph.VSFieldValue;
import inetsoft.uql.viewsheet.graph.VSPoint;
import inetsoft.uql.viewsheet.graph.VSSelection;
import inetsoft.uql.viewsheet.internal.DateComparisonUtil;
import inetsoft.uql.viewsheet.internal.DrillFilterInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * Collects the interaction states active on one component, for its state marker.
 *
 * Drill filters and brushes are shared: the filter reaches every component bound to the same
 * source (see VSAQuery) and the brush every component of the brushing chart's table, other than
 * a table in detail mode. Zoom and exclusion belong to the chart they were made on.
 */
public final class VSActiveStates {
   private VSActiveStates() {
   }

   public static List<ActiveStateModel> collect(VSAssembly assembly, Viewsheet vs,
                                                RuntimeViewsheet rvs)
   {
      List<ActiveStateModel> states = new ArrayList<>();

      try {
         if(!DateComparisonUtil.appliedDateComparison(assembly.getVSAssemblyInfo())) {
            // the component's own drill filter first; otherwise the filter of another component
            // on the same source, which the engine applies to this one too
            String drill = assembly instanceof DrillFilterVSAssembly ?
               ((DrillFilterVSAssembly) assembly).getDrillDescription() : null;
            boolean own = drill != null && !drill.isEmpty();

            if(!own) {
               drill = sharedDrillDescription(assembly, vs);
            }

            if(drill != null && !drill.isEmpty()) {
               drill = plainDrillText(drill);

               if(!drill.isEmpty()) {
                  states.add(new ActiveStateModel("drill", drill, "dashboard", null, own));
               }
            }
         }

         // a drill that moved the component to another level (Month to Quarter, state to city)
         // without leaving a filter is still a state the user has to be able to see and undo
         DrillFilterInfo drillInfo = DrillFilterInfo.of(assembly);

         if(drillInfo != null && drillInfo.getBaseBinding() != null) {
            String level = levelText(drillInfo.getBaseBinding(), assembly instanceof ChartVSAssembly ?
               ((ChartVSAssembly) assembly).getVSChartInfo() :
               ((CrosstabVSAssembly) assembly).getVSCrosstabInfo());

            if(level != null) {
               states.add(levelState(states, level, drillInfo.isDrillTarget()));
            }
         }

         ChartVSAssembly brushing = null;
         boolean ownBrush = false;

         if(assembly instanceof ChartVSAssembly &&
            ((ChartVSAssembly) assembly).containsBrushSelection())
         {
            brushing = (ChartVSAssembly) assembly;
            ownBrush = true;
         }
         else if(rvs != null) {
            Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

            if(box.isPresent()) {
               brushing = box.get().getBrushingChart(assembly.getAbsoluteName());
            }
         }

         if(brushing != null) {
            states.add(new ActiveStateModel(
               "brush", describe(brushing.getBrushSelection()), "dashboard",
               brushing.getAbsoluteName(), ownBrush));
         }

         if(assembly instanceof ChartVSAssembly) {
            ChartVSAssembly chart = (ChartVSAssembly) assembly;
            VSSelection zoom = chart.getZoomSelection();
            VSSelection exclude = chart.getExcludeSelection();

            if(zoom != null && zoom.getPointCount() > 0) {
               states.add(new ActiveStateModel(
                  "zoom", describe(zoom), "chart", assembly.getAbsoluteName()));
            }

            if(exclude != null && exclude.getPointCount() > 0) {
               states.add(new ActiveStateModel(
                  "exclude", describe(exclude), "chart", assembly.getAbsoluteName()));
            }
         }
      }
      catch(Exception e) {
         // the marker is informational; never fail building the model for it
         LOG.debug("Failed to collect the active states of {}", assembly.getAbsoluteName(), e);
      }

      return states;
   }

   /**
    * The state for a level change. A drill filter on the same component and the level it moved to
    * are one action to the user (drilled to a month, shown by day), so they are one state with one
    * row and one count; a level change alone is a state of its own.
    */
   static ActiveStateModel levelState(List<ActiveStateModel> states, String level, boolean own) {
      for(int i = 0; i < states.size(); i++) {
         ActiveStateModel drill = states.get(i);

         if("drill".equals(drill.getKind())) {
            states.remove(i);
            return new ActiveStateModel("drill", drill.getText() + " \u2192 " + level,
                                        drill.getScope(), drill.getSource(), drill.isOwn());
         }
      }

      return new ActiveStateModel("level", level, "dashboard", null, own);
   }

   /**
    * The dimensions the component shows now, when they differ from those it had before it was
    * drilled, e.g. <tt>Quarter(ORDER_DATE)</tt>; null when they are the same.
    *
    * @param base    the VSChartInfo or VSCrosstabInfo recorded before the first drill.
    * @param current the component's present binding, of the same type.
    */
   public static String levelText(Object base, Object current) {
      Map<String, String> before = dimensionNames(base);
      Map<String, String> after = dimensionNames(current);

      if(before == null || after == null || before.keySet().equals(after.keySet())) {
         return null;
      }

      List<String> added = new ArrayList<>();

      for(Map.Entry<String, String> entry : after.entrySet()) {
         if(!before.containsKey(entry.getKey())) {
            added.add(entry.getValue());
         }
      }

      return String.join("; ", added.isEmpty() ? after.values() : added);
   }

   /**
    * The dimensions of a binding: a key that tells two levels of one date field apart, and the
    * name to show for it.
    */
   private static Map<String, String> dimensionNames(Object info) {
      DataRef[] refs;

      if(info instanceof VSChartInfo) {
         refs = ((VSChartInfo) info).getBindingRefs(false);
      }
      else if(info instanceof VSCrosstabInfo) {
         VSCrosstabInfo crosstab = (VSCrosstabInfo) info;
         List<DataRef> all = new ArrayList<>();
         all.addAll(Arrays.asList(crosstab.getRowHeaders()));
         all.addAll(Arrays.asList(crosstab.getColHeaders()));
         refs = all.toArray(new DataRef[0]);
      }
      else {
         return null;
      }

      Map<String, String> names = new LinkedHashMap<>();

      for(DataRef ref : refs) {
         if(ref instanceof VSDimensionRef) {
            VSDimensionRef dim = (VSDimensionRef) ref;
            names.put(dim.getFullName() + "@" + dim.getDateLevel(), dim.getFullName());
         }
      }

      return names;
   }

   /**
    * The drill description is the HTML of the drill tooltip: a title, one line per drilled field
    * and a hint to drill up. The marker shows plain text, so keep only the "field: value" lines.
    */
   static String plainDrillText(String html) {
      String text = html
         .replaceAll("(?is)<u>.*?</u>", "")
         .replaceAll("(?is)<i>.*?</i>", "")
         .replaceAll("(?i)</p>|<br\\s*/?>", "\n")
         .replaceAll("(?s)<[^>]*>", "")
         .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
         .replace("&quot;", "\"").replace("&amp;", "&");
      List<String> lines = new ArrayList<>();

      for(String line : text.split("\n")) {
         if(!line.trim().isEmpty()) {
            lines.add(line.trim());
         }
      }

      return String.join("; ", lines);
   }

   /**
    * The drill filter that reaches a component without a drill filter of its own (a table, a
    * freehand table, a gauge, or a chart that was not drilled): that of any drill assembly bound to
    * the same source.
    */
   private static String sharedDrillDescription(VSAssembly assembly, Viewsheet vs) {
      String source = ConditionUtil.getAssemblySource(assembly);

      if(source == null || vs == null) {
         return null;
      }

      for(Assembly other : vs.getAssemblies()) {
         if(other instanceof DrillFilterVSAssembly &&
            ((DrillFilterVSAssembly) other).hasDrillFilter() &&
            Objects.equals(source, ConditionUtil.getAssemblySource(other)))
         {
            return ((DrillFilterVSAssembly) other).getDrillDescription();
         }
      }

      return null;
   }

   /**
    * A short text for the values of a selection: <tt>Category = Technology, Office</tt>, with
    * several fields separated by <tt>; </tt> and at most three values shown for each.
    */
   static String describe(VSSelection selection) {
      if(selection == null) {
         return "";
      }

      Map<String, Set<String>> values = new LinkedHashMap<>();

      for(int i = 0; i < selection.getPointCount(); i++) {
         VSPoint point = selection.getPoint(i);

         for(int j = 0; j < point.getValueCount(); j++) {
            VSFieldValue value = point.getValue(j);

            if(value.getFieldValue() != null) {
               String label = value.getFieldValue().getLabel();
               values.computeIfAbsent(value.getFieldName(), k -> new LinkedHashSet<>())
                  .add(label != null && !label.isEmpty() ? label : value.getFieldValue().getValue());
            }
         }
      }

      StringBuilder text = new StringBuilder();

      for(Map.Entry<String, Set<String>> entry : values.entrySet()) {
         if(text.length() > 0) {
            text.append("; ");
         }

         List<String> shown = new ArrayList<>(entry.getValue());
         boolean more = shown.size() > 3;

         if(more) {
            shown = shown.subList(0, 3);
         }

         text.append(entry.getKey()).append(" = ").append(String.join(", ", shown));

         if(more) {
            text.append(", …");
         }
      }

      return text.toString();
   }

   private static final Logger LOG = LoggerFactory.getLogger(VSActiveStates.class);
}
