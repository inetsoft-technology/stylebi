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
package inetsoft.report.composition.execution;

import inetsoft.report.composition.WorksheetWrapper;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.ConditionList;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;

import java.util.*;

/**
 * The selections on a table as a KPI card reads them: all of them, and without those on the
 * card's date field, which only choose the card's period. The selections and the shared worksheet
 * table don't change.
 */
class KpiCardFilters {
   /**
    * Collect the conditions. It updates the selections, which runs their scripts, so the caller
    * holds the write lock of the sandbox.
    *
    * @param table the name of the worksheet table.
    * @param date  the name of its date column, may be null.
    */
   KpiCardFilters(ViewsheetSandbox box, String table, String date) throws Exception {
      Worksheet ws = box.getWorksheet();
      Assembly assembly = ws == null || table == null ? null : ws.getAssembly(table);
      // a dashboard reads the worksheet's cube through a mirror
      this.cube = assembly instanceof TableAssembly base && AssetUtil.isCubeTable(base);
      this.read = assembly instanceof TableAssembly && !cube;

      // the members of a cube are no dates
      if(!read) {
         columns = new ColumnSelection();
         offered = columns;
         concealed = Set.of();
         dateColumn = null;
         levels = columns;
         dateLevel = null;
         dates = KpiFilterDates.of(List.of(), null, columns);
         return;
      }

      // the shared table has the calculated fields only if another query has added them
      TableAssembly copy = (TableAssembly) new WorksheetWrapper(ws).getAssembly(table);
      VSAQuery.appendCalcField(copy, table, true, box.getViewsheet());
      columns = copy.getColumnSelection(false);
      offered = copy.getColumnSelection(true);
      concealed = new KpiHiddenColumns(box.getAssetQuerySandbox()).find(copy);
      DataRef ref = date == null ? null : KpiFilterDates.findColumn(columns, date);
      dateColumn = ref instanceof ColumnRef column && (XSchema.DATE.equals(ref.getDataType()) ||
         XSchema.TIME_INSTANT.equals(ref.getDataType())) ? column : null;
      levels = resolveLevels(copy, columns);
      dateLevel = dateColumn == null ? null : KpiFilterDates.findColumn(levels, date);
      List<SelectionVSAssembly> selections = Arrays.asList(box.getSelectionVSAssemblies(table));
      // the update can change a selection again, so what each is gets decided once
      Set<SelectionVSAssembly> own = Collections.newSetFromMap(new IdentityHashMap<>());
      Set<SelectionVSAssembly> author = Collections.newSetFromMap(new IdentityHashMap<>());
      List<SelectionVSAssembly> ownDates = new ArrayList<>();
      strict = box.getMergedConditionList(selections, true, selection -> {
         if(isOwnDate(selection)) {
            own.add(selection);
            ownDates.add(restorePicks(selection));
         }

         if(!isShown(selection)) {
            author.add(selection);
         }
         else if(hasConditions(selection)) {
            viewer = true;
         }

         return selection;
      });
      dates = KpiFilterDates.of(ownDates, dateLevel, levels);
      wide = own.isEmpty() ? strict : box.getMergedConditionList(
         selections, true, selection -> own.contains(selection) ? null : restorePicks(selection));
      hidden = author.isEmpty() ? null : !viewer ? strict : box.getMergedConditionList(
         selections, true, selection -> author.contains(selection) ? restorePicks(selection) : null);
   }

   /**
    * Get the conditions of all the selections, null if there are none.
    *
    * @throws IllegalStateException for a cube or a table that isn't there, whose conditions aren't
    * read.
    */
   ConditionList getStrict() {
      checkRead();
      return strict;
   }

   /**
    * Get the conditions without the selections on the date field, null if there are none.
    */
   ConditionList getWide() {
      checkRead();
      return wide;
   }

   /**
    * Get the conditions of the selections that the viewer can't see, null if there are none. They
    * limit the data as the author's conditions do, also where the viewer's filters don't count.
    */
   ConditionList getHidden() {
      checkRead();
      return hidden;
   }

   /**
    * Check if a selection that the viewer can see filters the table.
    */
   boolean isFilteredByViewer() {
      return viewer;
   }

   private void checkRead() {
      if(!read) {
         throw new IllegalStateException("The conditions of the table are not read");
      }
   }

   /**
    * Check if the author lets the viewer see an assembly. A layout that leaves it out and the
    * print mode don't count, the viewer has it on the desktop.
    */
   private static boolean isShown(VSAssembly assembly) {
      Viewsheet vs = assembly.getViewsheet();

      // an object of an embedded dashboard that isn't offered to the outer one
      if(vs != null && vs.isEmbedded() && !assembly.isPrimary() ||
         !assembly.getVSAssemblyInfo().isVisibleWithoutLayout(false))
      {
         return false;
      }

      VSAssembly container = assembly.getContainer();
      return (container == null || isShown(container)) && (vs == null || isShown(vs));
   }

   private static boolean hasConditions(SelectionVSAssembly selection) {
      ConditionList conditions = selection.getConditionList();
      return conditions != null && !conditions.isEmpty();
   }

   /**
    * Get the dates that the selections on the date field leave.
    */
   KpiFilterDates getDates() {
      return dates;
   }

   /**
    * Get the date column, null if there is none of this name or it holds no dates.
    */
   ColumnRef getDateColumn() {
      return dateColumn;
   }

   /**
    * Get a column that the table offers, null if there is none, or the worksheet or a security
    * rule hides it.
    */
   ColumnRef getColumn(String name) {
      return KpiFilterDates.findColumn(offered, name) instanceof ColumnRef column &&
         !isConcealed(column) ? column : null;
   }

   /**
    * Check if a security rule hides a column of the table from the user.
    */
   boolean isConcealed(ColumnRef column) {
      String alias = column.getAlias();
      return !concealed.isEmpty() && concealed.contains(KpiHiddenColumns.lower(
         alias == null || alias.isEmpty() ? column.getAttribute() : alias));
   }

   boolean isCube() {
      return cube;
   }

   /**
    * Check if the conditions were read. They aren't for a cube or a table that isn't there.
    */
   boolean isRead() {
      return read;
   }

   /**
    * Check if all the fields of a selection are the date field or levels of it, and the viewer can
    * change it.
    */
   private boolean isOwnDate(SelectionVSAssembly selection) {
      DataRef[] refs = selection.getDataRefs();

      if(dateColumn == null || !hasConditions(selection) ||
         !isShown(selection) || refs == null || refs.length == 0 ||
         selection instanceof SelectionTreeVSAssembly tree && tree.isIDMode())
      {
         return false;
      }

      return Arrays.stream(refs)
         .allMatch(ref -> KpiFilterDates.getLevel(ref, dateLevel, levels) >= 0);
   }

   /**
    * Get the columns of a table with its date levels as such. A dashboard reads each worksheet
    * table through a mirror, where a level is a column like any other.
    */
   private static ColumnSelection resolveLevels(TableAssembly table, ColumnSelection columns) {
      ColumnSelection resolved = new ColumnSelection();
      List<Source> sources = columns.stream().map(ref -> Source.of(ref, table)).toList();

      for(int i = 0; i < sources.size(); i++) {
         DataRef column = columns.getAttribute(i);

         if(sources.get(i).ref() instanceof DateRangeRef level && sources.get(i).table() != table) {
            Source base = Source.of(level.getDataRef(), sources.get(i).table());

            // the column of this table that the level is made of
            for(int j = 0; j < sources.size(); j++) {
               if(j != i && sources.get(j).isSame(base)) {
                  DateRangeRef range = new DateRangeRef(
                     column.getAttribute(), KpiFilterDates.unwrap(columns.getAttribute(j)),
                     level.getDateOption());
                  range.setOriginalType(columns.getAttribute(j).getDataType());
                  ColumnRef found = new ColumnRef(range);
                  found.setDataType(column.getDataType());
                  found.setAlias(((ColumnRef) column).getAlias());
                  column = found;
                  break;
               }
            }
         }

         resolved.addAttribute(column);
      }

      return resolved;
   }

   /**
    * Where a column comes from, through mirrors and joins.
    */
   private record Source(DataRef ref, TableAssembly table) {
      static Source of(DataRef column, TableAssembly table) {
         DataRef ref = KpiFilterDates.unwrap(column);

         while(ref instanceof AttributeRef && (table instanceof MirrorTableAssembly ||
            table instanceof AbstractJoinTableAssembly))
         {
            TableAssembly below = null;

            for(TableAssembly each : ((ComposedTableAssembly) table).getTableAssemblies(false)) {
               if(table instanceof MirrorTableAssembly || each.getName().equals(ref.getEntity())) {
                  below = each;
               }
            }

            DataRef found = below == null ? null :
               KpiFilterDates.findColumn(below.getColumnSelection(true), ref.getAttribute());

            if(found == null) {
               break;
            }

            ref = KpiFilterDates.unwrap(found);
            table = below;
         }

         return new Source(ref, table);
      }

      boolean isSame(Source source) {
         return table == source.table && ref != null && source.ref != null &&
            !(ref instanceof DateRangeRef) && ref.isExpression() == source.ref.isExpression() &&
            Objects.equals(ref.getEntity(), source.ref.getEntity()) &&
            Objects.equals(ref.getAttribute(), source.ref.getAttribute());
      }
   }

   /**
    * Get a selection with the picks that another filter excludes, e.g. a region without rows in
    * the filtered month. The conditions of the other filters apply anyway.
    */
   private static SelectionVSAssembly restorePicks(SelectionVSAssembly selection) {
      // a selection whose picks are all excluded filters nothing, for the value too
      if(!hasConditions(selection)) {
         return selection;
      }

      if(selection instanceof SelectionListVSAssembly list && list.getStateSelectionList() != null) {
         SelectionList state = (SelectionList) list.getStateSelectionList().clone();
         restore(state, true);
         SelectionListVSAssembly copy = (SelectionListVSAssembly) list.clone();
         copy.setStateSelectionList(state);
         return copy;
      }
      else if(selection instanceof SelectionTreeVSAssembly tree &&
         tree.getStateCompositeSelectionValue() != null)
      {
         CompositeSelectionValue state =
            (CompositeSelectionValue) tree.getStateCompositeSelectionValue().clone();
         restore(state.getSelectionList(), tree.isIDMode());
         SelectionTreeVSAssembly copy = (SelectionTreeVSAssembly) tree.clone();
         copy.setStateCompositeSelectionValue(state);
         return copy;
      }

      return selection;
   }

   /**
    * @param all true to bring back every pick. Otherwise a node that isn't excluded counts as a
    *            whole when all the picks below it are, as it does in the value.
    */
   private static void restore(SelectionList list, boolean all) {
      List<SelectionValue> picks = list == null ? List.of() :
         Arrays.stream(list.getSelectionValues()).filter(SelectionValue::isSelected).toList();

      if(!all && picks.stream().allMatch(SelectionValue::isExcluded)) {
         return;
      }

      for(SelectionValue pick : picks) {
         if(pick instanceof CompositeSelectionValue node) {
            restore(node.getSelectionList(), all || node.isExcluded());
         }

         pick.setExcluded(false);
      }
   }

   private final boolean cube;
   private final boolean read;
   private final ColumnSelection columns;
   private final ColumnSelection offered;
   private final Set<String> concealed;
   private final ColumnRef dateColumn;
   // the columns with the date levels that the tables below define
   private final ColumnSelection levels;
   private final DataRef dateLevel;
   private final KpiFilterDates dates;
   private ConditionList strict;
   private ConditionList wide;
   private ConditionList hidden;
   private boolean viewer;
}
