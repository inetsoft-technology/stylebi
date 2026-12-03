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

import inetsoft.report.TableDataPath;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.graph.GraphTypeUtil;
import inetsoft.report.filter.Highlight;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.internal.table.TableHighlightAttr;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.TableDataVSAssemblyInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.function.Function;

/**
 * Carries highlight rules across a changeType switch between a chart, a table and a crosstab.
 *
 * <p>The three assembly kinds key a highlight differently. A chart hangs a {@link HighlightGroup} on
 * each binding ref ({@link HighlightRef}); a table or crosstab keys it to a cell's
 * {@link TableDataPath} in a {@link TableHighlightAttr}. So the carry goes through a neutral form:
 * {@link #extract} reads each highlight off the source together with the FIELDS it was attached to,
 * and {@link #applyToChart} / {@link #applyToTable} re-attach it on the target by those field names.
 *
 * <p>The highlight conditions themselves are reused. A chart and a crosstab both evaluate a condition
 * against the fields' full names ("Sum(Sales)", "State"); a plain table evaluates it against its base
 * columns ("Sales"). Every condition field is rebound to a column the target actually has, and a
 * highlight whose condition still names a field the target lacks is skipped, not attached: it could
 * never color anything there, and a rule that persists but silently does nothing is worse than none.
 *
 * <p>Chart to chart is not handled here; {@code SyncChartHandler#syncHighlight} already covers it.
 */
final class HighlightTypeCarry {
   /**
    * One highlight read off a source assembly.
    *
    * @param name      the highlight's name in its group.
    * @param highlight the rule (colors, font, condition). Cloned before every attach.
    * @param fields    full or base names of the fields it was attached to; empty means every field.
    * @param text      true for a chart data-label (text) highlight.
    */
   record CarriedHighlight(String name, Highlight highlight, Set<String> fields, boolean text) {
   }

   private HighlightTypeCarry() {
   }

   /** Whether {@code source} is a chart, table or crosstab that carries any highlight at all. */
   static boolean hasHighlight(VSAssembly source) {
      if(source instanceof ChartVSAssembly chart) {
         VSChartInfo info = chart.getVSChartInfo();

         if(info == null) {
            return false;
         }

         if(nonEmpty(info.getHighlightGroup())) {
            return true;
         }

         for(HighlightRef ref : chartHighlightRefs(info)) {
            if(nonEmpty(ref.getHighlightGroup()) || nonEmpty(ref.getTextHighlightGroup())) {
               return true;
            }
         }

         return false;
      }

      TableHighlightAttr attr = tableHighlightAttr(source);

      if(attr == null || attr.getHighlightMap() == null) {
         return false;
      }

      return attr.getHighlightMap().values().stream().anyMatch(HighlightTypeCarry::nonEmpty);
   }

   /**
    * Reads every highlight off a chart, table or crosstab, merging the same rule (by name and kind)
    * attached to several fields into one entry. Returns an empty list for any other assembly.
    */
   static List<CarriedHighlight> extract(VSAssembly source) {
      Map<String, CarriedHighlight> carried = new LinkedHashMap<>();

      if(source instanceof ChartVSAssembly chart) {
         VSChartInfo info = chart.getVSChartInfo();

         if(info == null) {
            return List.of();
         }

         for(HighlightRef ref : chartHighlightRefs(info)) {
            String field = fieldName(ref);
            collect(carried, ref.getHighlightGroup(), field, false);
            collect(carried, ref.getTextHighlightGroup(), field, true);
         }

         // A merged chart keeps one chart-level group that is about no single field.
         collect(carried, info.getHighlightGroup(), null, false);
      }
      else {
         TableHighlightAttr attr = tableHighlightAttr(source);

         if(attr == null || attr.getHighlightMap() == null) {
            return List.of();
         }

         boolean crosstab = source instanceof CrosstabVSAssembly;

         for(Map.Entry<TableDataPath, HighlightGroup> entry : attr.getHighlightMap().entrySet()) {
            collect(carried, entry.getValue(), tableFieldOf(entry.getKey(), crosstab), false);
         }
      }

      return new ArrayList<>(carried.values());
   }

   /**
    * Attaches each carried highlight to the target chart's binding refs named by its fields, or to every
    * ref when it names none the chart binds (the same widening WizVsService.applyHighlight uses for a
    * rule that names no single ref). Conditions are rebound to the chart's view columns.
    *
    * @return the number of highlights attached.
    */
   static int applyToChart(List<CarriedHighlight> carried, VSChartInfo info, WizVsService vsService) {
      if(carried.isEmpty() || info == null) {
         return 0;
      }

      List<HighlightRef> refs = chartHighlightRefs(info);

      if(refs.isEmpty()) {
         return 0;
      }

      ColumnSelection chartCols = WizVsService.buildChartHighlightColumns(info);
      boolean wordCloud = GraphTypeUtil.isWordCloud(info);
      int applied = 0;

      for(CarriedHighlight hl : carried) {
         Highlight rule = rebound(hl, chartCols, vsService);

         if(rule == null) {
            continue;
         }

         List<HighlightRef> targets = refs.stream()
            .filter(ref -> namesField(hl.fields(), fieldName(ref)))
            .toList();

         if(targets.isEmpty()) {
            targets = refs;
         }

         // A word cloud's marks ARE text, so it has no separate text group (see applyHighlight).
         boolean text = hl.text() && !wordCloud;

         for(HighlightRef ref : targets) {
            HighlightGroup group = text ? ref.getTextHighlightGroup() : ref.getHighlightGroup();

            if(group == null) {
               group = new HighlightGroup();
            }

            group.addHighlight(hl.name(), rule.clone());

            if(text) {
               ref.setTextHighlightGroup(group);
            }
            else {
               ref.setHighlightGroup(group);
            }
         }

         applied++;
      }

      if(applied > 0) {
         // Drop cached runtime refs so the next execution regenerates them carrying the groups.
         info.clearRuntime();
      }

      return applied;
   }

   /**
    * Attaches each carried highlight to the target table or crosstab, keyed by a cell path found in its
    * executed lens. A crosstab styles the summary cells of the measures the highlight was on (all
    * measures when it named none, e.g. a dimension's rule); a table styles the column it was on, or the
    * whole row when it named no column the table has.
    *
    * @param conditionColumns the columns a condition at a given cell path is evaluated against.
    *
    * @return the number of highlights attached.
    */
   static int applyToTable(List<CarriedHighlight> carried, TableDataVSAssemblyInfo info, VSTableLens lens,
                           boolean crosstab, Function<TableDataPath, ColumnSelection> conditionColumns,
                           WizVsService vsService)
   {
      if(carried.isEmpty() || info == null || lens == null || !lens.moreRows(lens.getHeaderRowCount())) {
         return 0;
      }

      TableHighlightAttr attr = info.getHighlightAttr();

      if(attr == null) {
         attr = new TableHighlightAttr();
      }

      int applied = 0;

      for(CarriedHighlight hl : carried) {
         boolean attached = false;

         for(TableDataPath path : targetPaths(hl, lens, crosstab)) {
            Highlight rule = crosstab
               ? rebound(hl, conditionColumns.apply(path), vsService)
               : reboundToBaseColumns(hl, conditionColumns.apply(path));

            if(rule == null) {
               continue;
            }

            HighlightGroup group = attr.getHighlight(path);

            if(group == null) {
               group = new HighlightGroup();
            }

            group.addHighlight(hl.name(), rule);
            attr.setHighlight(path, group);
            attached = true;
         }

         if(attached) {
            applied++;
         }
      }

      if(applied > 0) {
         info.setHighlightAttr(attr);
      }

      return applied;
   }

   /**
    * The cell paths a carried highlight lands on. Crosstab: the summary cell of each measure it names,
    * else every measure's summary cell. Table: the detail cell of each column it names (an aggregate
    * such as "Sum(Sales)" names its base column "Sales" there), else a row-level path.
    */
   static List<TableDataPath> targetPaths(CarriedHighlight hl, VSTableLens lens, boolean crosstab) {
      Set<TableDataPath> paths = new LinkedHashSet<>();

      for(String field : hl.fields()) {
         int[] cell = WizVsService.findHighlightCell(lens, field, crosstab);

         if(cell == null && !crosstab) {
            String base = baseName(field);

            if(base != null) {
               cell = WizVsService.findHighlightCell(lens, base, false);
            }
         }

         TableDataPath path = cell == null ? null : lens.getTableDataPath(cell[0], cell[1]);

         if(path != null) {
            paths.add(path);
         }
      }

      if(!paths.isEmpty()) {
         return new ArrayList<>(paths);
      }

      int dataRow = lens.getHeaderRowCount();

      if(crosstab) {
         for(int c = lens.getHeaderColCount(); c < lens.getColCount(); c++) {
            TableDataPath path = lens.getTableDataPath(dataRow, c);

            if(path != null && path.getType() == TableDataPath.SUMMARY) {
               paths.add(path);
            }
         }
      }
      else {
         TableDataPath cell = lens.getColCount() > 0 ? lens.getTableDataPath(dataRow, 0) : null;

         if(cell != null) {
            paths.add(new TableDataPath(cell.getLevel(), cell.getType()));
         }
      }

      return new ArrayList<>(paths);
   }

   /**
    * A clone of the highlight with every condition field rebound to a view column (full name first,
    * then the column that aggregates a base name), or null when some field has no match.
    */
   private static Highlight rebound(CarriedHighlight hl, ColumnSelection cols, WizVsService vsService) {
      Highlight rule = hl.highlight().clone();
      Set<String> unresolved = vsService.rebindConditionFieldsToViewColumns(rule.getConditionGroup(), cols);

      if(!unresolved.isEmpty()) {
         LOG.info("changeType: highlight '{}' not carried, condition field(s) {} not on the target ({})",
                  hl.name(), unresolved, columnNames(cols));
         return null;
      }

      return rule;
   }

   /**
    * A clone of the highlight with every condition field rebound to a plain table's base column: the
    * exact name, else the base column of an aggregate name ("Sum(Sales)" -> "Sales"). Null when some
    * field has no match.
    */
   static Highlight reboundToBaseColumns(CarriedHighlight hl, ColumnSelection cols) {
      Highlight rule = hl.highlight().clone();
      ConditionList conds = rule.getConditionGroup();
      Set<String> unresolved = new LinkedHashSet<>();

      for(int i = 0; conds != null && i < conds.getSize(); i++) {
         if(!conds.isConditionItem(i)) {
            continue;
         }

         ConditionItem item = conds.getConditionItem(i);
         DataRef attr = item.getAttribute();

         if(attr == null) {
            continue;
         }

         DataRef match = cols == null ? null : cols.getAttribute(attr.getName());

         if(match == null && cols != null) {
            String base = baseName(attr.getName());
            match = base == null ? null : cols.getAttribute(base);
         }

         if(match != null) {
            item.setAttribute((DataRef) match.clone());
         }
         else {
            unresolved.add(attr.getName());
         }
      }

      if(!unresolved.isEmpty()) {
         LOG.info("changeType: highlight '{}' not carried, condition field(s) {} not on the target ({})",
                  hl.name(), unresolved, columnNames(cols));
         return null;
      }

      return rule;
   }

   /** The highlightable refs of a chart: every binding ref, plus a word cloud's text field. */
   static List<HighlightRef> chartHighlightRefs(VSChartInfo info) {
      List<HighlightRef> refs = new ArrayList<>();
      ChartRef[] bindingRefs = info.getBindingRefs(false);

      for(ChartRef ref : bindingRefs == null ? new ChartRef[0] : bindingRefs) {
         if(ref instanceof HighlightRef hlRef) {
            refs.add(hlRef);
         }
      }

      if(GraphTypeUtil.isWordCloud(info)) {
         AestheticRef textField = info.getTextField();

         if(textField != null && textField.getDataRef() instanceof HighlightRef hlRef && !refs.contains(hlRef)) {
            refs.add(hlRef);
         }
      }

      return refs;
   }

   /**
    * The field a table or crosstab highlight path is about. A crosstab cell path ends with its header:
    * the measure for a summary cell, the dimension for a header cell. A table detail or header path is
    * keyed by its column. A row-level path names no column (null: every field).
    */
   static String tableFieldOf(TableDataPath path, boolean crosstab) {
      String[] parts = path == null ? null : path.getPath();

      if(parts == null || parts.length == 0) {
         return null;
      }

      return crosstab ? parts[parts.length - 1] : parts[0];
   }

   /**
    * Whether a set of carried field names names {@code field}: equal, or one is the other's aggregate
    * ("Sales" and "Sum(Sales)").
    */
   static boolean namesField(Set<String> fields, String field) {
      if(field == null) {
         return false;
      }

      for(String f : fields) {
         if(WizVsService.measureMatches(field, f) || WizVsService.measureMatches(f, field)) {
            return true;
         }
      }

      return false;
   }

   /** The column inside an aggregate name ("Sum(Sales)" -> "Sales"), or null if it is not one. */
   static String baseName(String name) {
      if(name == null) {
         return null;
      }

      int open = name.indexOf('(');
      int close = name.lastIndexOf(')');
      return open > 0 && close > open + 1 ? name.substring(open + 1, close) : null;
   }

   private static void collect(Map<String, CarriedHighlight> carried, HighlightGroup group, String field,
                               boolean text)
   {
      if(group == null) {
         return;
      }

      String[] names = group.getNames();

      for(String name : names == null ? new String[0] : names) {
         Highlight highlight = group.getHighlight(name);

         if(highlight == null) {
            continue;
         }

         CarriedHighlight entry = carried.computeIfAbsent(
            (text ? "text:" : "point:") + name,
            k -> new CarriedHighlight(name, highlight, new LinkedHashSet<>(), text));

         if(field != null) {
            entry.fields().add(field);
         }
      }
   }

   private static String fieldName(HighlightRef ref) {
      if(ref instanceof VSDataRef vsRef && vsRef.getFullName() != null) {
         return vsRef.getFullName();
      }

      return ref instanceof DataRef dataRef ? dataRef.getName() : null;
   }

   private static TableHighlightAttr tableHighlightAttr(VSAssembly assembly) {
      if(!(assembly instanceof TableVSAssembly) && !(assembly instanceof CrosstabVSAssembly)) {
         return null;
      }

      return assembly.getVSAssemblyInfo() instanceof TableDataVSAssemblyInfo info
         ? info.getHighlightAttr() : null;
   }

   private static boolean nonEmpty(HighlightGroup group) {
      return group != null && !group.isEmpty();
   }

   private static String columnNames(ColumnSelection cols) {
      List<String> names = new ArrayList<>();

      for(int i = 0; cols != null && i < cols.getAttributeCount(); i++) {
         names.add(cols.getAttribute(i).getName());
      }

      return String.join(", ", names);
   }

   private static final Logger LOG = LoggerFactory.getLogger(HighlightTypeCarry.class);
}
