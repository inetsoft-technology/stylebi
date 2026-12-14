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
import inetsoft.uql.viewsheet.graph.VSFieldValue;
import inetsoft.uql.viewsheet.graph.VSPoint;
import inetsoft.uql.viewsheet.graph.VSSelection;
import inetsoft.uql.viewsheet.internal.DateComparisonUtil;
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
