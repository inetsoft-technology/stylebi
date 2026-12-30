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

import inetsoft.uql.ColumnSelection;
import inetsoft.uql.ConditionList;
import inetsoft.uql.asset.*;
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
      this.cube = assembly instanceof CubeTableAssembly;

      // the members of a cube are no dates
      if(!(assembly instanceof TableAssembly base) || cube) {
         columns = new ColumnSelection();
         dateColumn = null;
         dates = KpiFilterDates.of(List.of(), null, columns);
         return;
      }

      columns = base.getColumnSelection(false);
      DataRef ref = date == null ? null : KpiFilterDates.findColumn(columns, date);
      dateColumn = ref instanceof ColumnRef column && (XSchema.DATE.equals(ref.getDataType()) ||
         XSchema.TIME_INSTANT.equals(ref.getDataType())) ? column : null;
      List<SelectionVSAssembly> selections = Arrays.asList(box.getSelectionVSAssemblies(table));
      List<SelectionVSAssembly> own = new ArrayList<>();
      strict = box.getMergedConditionList(selections, true, selection -> {
         if(isOwnDate(selection)) {
            own.add(selection);
         }

         return selection;
      });
      dates = KpiFilterDates.of(own, dateColumn, columns);
      wide = own.isEmpty() ? strict : box.getMergedConditionList(
         selections, true, selection -> isOwnDate(selection) ? null : restorePicks(selection));
   }

   /**
    * Get the conditions of all the selections, null if there are none.
    */
   ConditionList getStrict() {
      return strict;
   }

   /**
    * Get the conditions without the selections on the date field, null if there are none.
    */
   ConditionList getWide() {
      return wide;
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
    * Get a column of the table, null if there is none.
    */
   ColumnRef getColumn(String name) {
      return KpiFilterDates.findColumn(columns, name) instanceof ColumnRef column ? column : null;
   }

   boolean isCube() {
      return cube;
   }

   /**
    * Check if all the fields of a selection are the date field or levels of it, and the viewer can
    * change it.
    */
   private boolean isOwnDate(SelectionVSAssembly selection) {
      ConditionList conditions = selection.getConditionList();
      DataRef[] refs = selection.getDataRefs();

      if(dateColumn == null || conditions == null || conditions.isEmpty() ||
         !selection.isVisible() || refs == null || refs.length == 0 ||
         selection instanceof SelectionTreeVSAssembly tree && tree.isIDMode())
      {
         return false;
      }

      return Arrays.stream(refs)
         .allMatch(ref -> KpiFilterDates.getLevel(ref, dateColumn, columns) >= 0);
   }

   /**
    * Get a selection with the picks that another filter excludes, e.g. a region without rows in
    * the filtered month. The conditions of the other filters apply anyway.
    */
   private static SelectionVSAssembly restorePicks(SelectionVSAssembly selection) {
      ConditionList conditions = selection.getConditionList();

      // a selection whose picks are all excluded filters nothing, for the value too
      if(conditions == null || conditions.isEmpty()) {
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
   private final ColumnSelection columns;
   private final ColumnRef dateColumn;
   private final KpiFilterDates dates;
   private ConditionList strict;
   private ConditionList wide;
}
