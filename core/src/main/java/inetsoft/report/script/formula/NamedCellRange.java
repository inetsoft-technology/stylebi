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
package inetsoft.report.script.formula;

import inetsoft.report.*;
import inetsoft.report.filter.*;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.table.CalcCellContext;
import inetsoft.report.internal.table.RuntimeCalcTableLens;
import inetsoft.uql.XTable;
import inetsoft.util.Tool;
import inetsoft.util.script.FormulaContext;
import inetsoft.util.script.ScriptException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.util.*;

/**
 * A cell range handling the colname[@(group:value)*[?condition]] syntax.
 *
 * @version 8.0, 7/27/2005
 * @author InetSoft Technology Corp
 */
public class NamedCellRange extends CellRange {
   /**
    * Parse a cell range. The supported syntax is:
    * colname[@(group:value)*[?condition]]
    */
   public NamedCellRange(String range) throws Exception {
      this.range = range;
      range = encodeEscaped(range);

      int at = range.indexOf('@');
      int q = range.indexOf('?', Math.max(0, at));

      if(at >= 0) {
         colexpr = range.substring(0, at).trim();
      }
      else if(q >= 0) {
         colexpr = range.substring(0, q).trim();
      }
      else {
         colexpr = range.trim();
      }

      range = range.substring(colexpr.length()).trim();

      if(range.startsWith("@")) {
         range = range.substring(1);
      }
      // colname removed from the range at this point

      if(colexpr.startsWith("{") && colexpr.endsWith("}")) {
         summary = true;
         colexpr = colexpr.substring(1, colexpr.length() - 1);
      }
      else if(colexpr.startsWith("=")) {
         expression = true;
         colexpr = colexpr.substring(1);
      }

      colexpr = Tool.replaceAll(colexpr, LayoutTool.SCRIPT_ESCAPED_COLON, ":");

      String gstr = ""; // group spec

      q = range.indexOf('?');

      if(q < 0) {
         condition = null;
         gstr = range;
      }
      else {
         condition = range.substring(q + 1).trim();
         gstr = range.substring(0, q).trim();
      }

      if(gstr.length() > 0) {
         // handle escape in string. This is a cruel and simple solution which
         // may need to be rewritten to be more robust
         String esc_semicolon = "#&^_ESCAPED_SEMI_COLON_^&#";

         gstr = Tool.replaceAll(gstr, "\\;", esc_semicolon);
         String[] arr = Tool.split(gstr, ';');

         for(int i = 0; i < arr.length; i++) {
            arr[i] = Tool.replaceAll(arr[i], esc_semicolon, ";");
            int idx = arr[i].indexOf(':');

            if(idx < 0) {
               throw new Exception("Group value missing from range: " + this.range);
            }

            // convert the colon marker before the escapes are decoded, so that an escaped ^_^
            // (a real ^_^ in the column name) is not taken for the marker
            String group = Tool.replaceAll(arr[i].substring(0, idx).trim(),
                                           LayoutTool.SCRIPT_ESCAPED_COLON, ":");
            group = decodeEscaped(group);
            String value = decodeEscaped(arr[i].substring(idx + 1).trim());
            groupspecs.put(group, new GroupSpec(value));
         }
      }

      colexpr = decodeEscaped(colexpr);
      condition = decodeEscaped(condition);
   }

   private static final String ESCAPE_PREFIX = "__ESCAPED_CHAR_";

   /**
    * convert escaped character to a special string
    * @hidden
    */
   public static String encodeEscaped(String str) {
      StringBuffer buf = new StringBuffer();

      for(int i = 0; i < str.length(); i++) {
         char ch = str.charAt(i);

         if(ch == '\\' && i < str.length() - 1) {
            buf.append(ESCAPE_PREFIX + (int) str.charAt(i + 1) + "___");
            i++;
         }
         else {
            buf.append(ch);
         }
      }

      return buf.toString();
   }

   /**
    * decode encoded string to escaped character
    * @hidden
    */
   public static String decodeEscaped(String str) {
      if(str == null) {
         return str;
      }

      int idx;

      while((idx = str.indexOf(ESCAPE_PREFIX)) >= 0) {
         int idx2 = str.indexOf("___", idx + ESCAPE_PREFIX.length());

         if(idx2 < 0) {
            break;
         }

         String sub = str.substring(idx + ESCAPE_PREFIX.length(), idx2);
         str = str.substring(0, idx) + (char) Integer.parseInt(sub) + str.substring(idx2 + 3);
      }

      return str;
   }

   /**
    * Get all cells in the range.
    * @param table table to extract cells. The table should be the
    * FilterTable from a groupable.
    * @param position true to return cell position (Point), false to return value.
    */
   @Override
   public Collection getCells(XTable table, boolean position) {
      TableDataDescriptor desc = (table instanceof TableLens) ? table.getDescriptor() : null;

      // A worksheet table referenced by name from a script (e.g. table['col'])
      // should return the column's values as a flat table. Skip the grouped/
      // crosstab summary routing for such references: a shared source table may
      // carry a runtime crosstab/aggregate structure (e.g. pushed down by a
      // crosstab-optimized freehand table) that would otherwise collapse the
      // reference to summary cells instead of the underlying column values.
      // Note baseTableRef only suppresses the findSummaryTable walk below; the
      // instanceof dispatch that follows is unchanged, so a top-level grouped or
      // crosstab lens (a genuinely aggregated worksheet table) is still routed to
      // the summary path. Only a lens that merely *reports* a grouped/crosstab
      // descriptor while nesting the grouped/crosstab table under a non-summary
      // filter -- the pushdown-pollution case -- is affected. (#75663)
      if(summary ||
         desc != null && !processCalc && !baseTableRef &&
         (desc.getType() == TableDataDescriptor.GROUPED_TABLE ||
          desc.getType() == TableDataDescriptor.CROSSTAB_TABLE))
      {
         table = findSummaryTable(table);
      }

      if(table instanceof GroupedTable) {
         return getGroupedTableCells((GroupedTable) table, position);
      }
      else if(table instanceof CrossFilter) {
         return getCrosstabCells((CrossFilter) table, position);
      }
      else if(table instanceof RuntimeCalcTableLens) {
         return getCalcCells((RuntimeCalcTableLens) table, position);
      }
      else if(table instanceof DataTableLens) {
         // add the logic for the CubeFilter, when a crosstab binding a cube
         // data the tablelens should process as normal tablelens.
      }

      return getTableCells(table, position);
   }

   /**
    * Find the nested group or crosstab table.
    */
   private XTable findSummaryTable(XTable table) {
      XTable tbl = table;

      while(true) {
         if(tbl instanceof GroupedTable || tbl instanceof CrossTabFilter) {
            return tbl;
         }

         if(tbl instanceof TableFilter) {
            tbl = ((TableFilter) tbl).getTable();
         }
         else {
            break;
         }
      }

      return table;
   }

   /**
    * Adjust the row and column index when row/col is moved.
    * @param row row position before the insert/remove.
    * @param col column position before the insert/remove.
    * @param rdiff amount row is moved. Negative is moving up.
    * @param cdiff amount column is moved. Negative is moving left.
    */
   @Override
   public void adjustIndex(int row, int col, int rdiff, int cdiff) {
      // no adjustment for named range
   }

   /**
    * Get the column name or expression.
    */
   public String getColumn() {
      return colexpr;
   }

   /**
    * Check if the column is specified as an expression.
    */
   public boolean isExpression() {
      return expression;
   }

   /**
    * Get the condition string.
    */
   public String getCondition() {
      return condition;
   }

   /**
    * Resolve the variables and index in group specification.
    */
   public Map<String, GroupSpec> getRuntimeGroups() {
      Map<String, GroupSpec> groups = new HashMap<>(groupspecs);
      RuntimeCalcTableLens calc = null;
      XTable table = (XTable) FormulaContext.getTable();

      if(table instanceof RuntimeCalcTableLens) {
         calc = (RuntimeCalcTableLens) table;
      }

      for(String gname : groupspecs.keySet()) {
         GroupSpec spec = groupspecs.get(gname);

         if(spec.isByPosition()) {
            // positional reference only supported in calc table
            if(calc != null) {
               Point loc = FormulaContext.getCellLocation();
               CalcCellContext context = calc.getCellContext(loc.y, loc.x);

               if(context == null) {
                  LOG.warn(
                     "Hint: if you are trying to specify " +
                     "a range based on value, quote the number " +
                     "with single quotes so it's not treated " +
                     "as a group position.");
                  throw new RuntimeException("Reference in wrong context: " + range);
               }

               CalcCellContext.Group group = context.getGroup(gname);

               if(group == null) {
                  LOG.warn(
                     "Hint: if you are trying to specify " +
                     "a range based on value, quote the number " +
                     "with single quotes so it's not treated " +
                     "as a group position.");
                  throw new RuntimeException("Group is not in cell context: " +
                                             gname + " in " + range);
               }

               int idx = spec.getIndex();

               if(spec.isRelative()) {
                  idx += group.getPosition();
               }

               GroupSpec pspec = new GroupSpec(context, group, idx);
               pspec.blankMerged = FormulaFunctions.isBlankMergedCell(
                  calc.getCalcTableLens(), gname);
               groups.put(gname, pspec);
            }
         }
         else {
            Object value = spec.getValue();

            // process $name used as group value
            if(value instanceof String) {
               String str = (String) value;

               // named cell is only supported in calc table
               if(calc != null && str.startsWith("$")) {
                  String cname = str.substring(1);
                  CalcRef ref = new CalcRef(calc, cname);
                  GroupSpec rspec = new GroupSpec(ref.unwrap());
                  // the cell lists a null and an empty string as one group, so its group
                  // selects the rows of both (Bug #82990)
                  rspec.blankMerged = FormulaFunctions.isBlankMergedCell(
                     calc.getCalcTableLens(), cname);
                  groups.put(gname, rspec);
               }
               else if(str.startsWith("=")) {
                  Object rc = FormulaEvaluator.exec(str.substring(1), null);
                  GroupSpec rspec = new GroupSpec(rc);
                  // an expression that returns * keeps selecting all groups, as before
                  rspec.wildcard = "*".equals(rc);
                  groups.put(gname, rspec);
               }
            }
         }
      }

      return groups;
   }

   /**
    * Get all cells matching the range specification from the table.
    */
   private Collection getGroupedTableCells(GroupedTable table, boolean position) {
      Vector cells = new Vector();
      RangeSelector selector = null;
      int startRow = table.getHeaderRowCount();
      int endRow = table.getRowCount();

      if(endRow < 0) {
         endRow = Integer.MAX_VALUE;
      }

      if(summary) {
         selector = new SummaryRowSelector(-1);
      }
      else {
         selector = new DetailRowSelector(false, -1);
      }

      if(groupspecs.size() > 0) {
         Map<String, GroupSpec> specs = getRuntimeGroups();
         GroupRowSelector groupsel = new GroupRowSelector(table, specs);

         if(summary) {
            groupsel.setSummary(true);

            // set the summary level to include
            ((SummaryRowSelector) selector).setLevel(groupsel.getInnerLevel());
         }

         if(!groupsel.isWildCard()) {
            selector = new CompositeRangeSelector(selector, groupsel);
         }
      }

      TableRangeProcessor proc = new TableRangeProcessor(table, FormulaContext.getScope());
      proc.setStrictCondition(strictCondition());

      proc.selectCells(cells, colexpr, expression, startRow, endRow, 1,
                       selector, condition, position);

      return cells;
   }

   /**
    * Get all cells matching the range specification from the table.
    * @param position true to return cell position (Point), false to return value.
    */
   private Collection getCrosstabCells(CrossFilter table, boolean position) {
      if(expression) {
         throw new RuntimeException("Expression reference not supported in crosstab: " + range);
      }

      // A bare (unqualified) reference to one of the crosstab's own row/col dimension
      // names, e.g. data['city'] where city is the crosstab's column dimension, has no
      // matching data cell -- the crosstab flattens dimension values into column/row
      // headers, so no cell's path ever literally equals the dimension name itself.
      // Resolve it directly to the dimension's distinct values instead. (#75423 follow-up)
      if(!position && groupspecs.isEmpty() && condition == null) {
         java.util.List<Object> dimValues = getCrosstabDimensionValues(table, colexpr);

         if(dimValues != null) {
            return dimValues;
         }
      }

      Vector cells = new Vector();
      Map<String, GroupSpec> specs = getRuntimeGroups();
      // the colon marker was converted in the constructor, before the escapes were decoded
      RangeSelector selector = CrosstabGroupSelector.getSelector(colexpr, table, specs);
      CrosstabRangeProcessor proc = new CrosstabRangeProcessor(table, FormulaContext.getScope());
      proc.setStrictCondition(strictCondition());
      proc.setProcessCalc(processCalc);
      proc.selectCells(cells, selector, condition, position);

      return cells;
   }

   /**
    * Get the distinct values of a crosstab's own row or column dimension.
    * @return the ordered, deduplicated values, or null if {@code name} does not
    * match a row or column dimension of the crosstab (e.g. it is a measure name).
    */
   private java.util.List<Object> getCrosstabDimensionValues(CrossFilter table, String name) {
      int rowDimIdx = -1;
      int colDimIdx = -1;

      for(int i = 0; i < table.getRowHeaderCount(); i++) {
         if(Tool.equals(table.getRowHeader(i), name)) {
            rowDimIdx = i;
            break;
         }
      }

      if(rowDimIdx < 0) {
         for(int i = 0; i < table.getColHeaderCount(); i++) {
            if(Tool.equals(table.getColHeader(i), name)) {
               colDimIdx = i;
               break;
            }
         }
      }

      if(rowDimIdx < 0 && colDimIdx < 0) {
         return null;
      }

      LinkedHashSet<Object> values = new LinkedHashSet<>();
      table.moreRows(Integer.MAX_VALUE);

      if(rowDimIdx >= 0) {
         for(int r = table.getHeaderRowCount(); r < table.getRowCount(); r++) {
            CrossFilter.Tuple tuple = table.getRowTuple(r);
            Object[] row = tuple == null ? null : tuple.getRow();

            // subtotal/grand-total tuples leave the outer grouping position(s)
            // unset (null) -- only collect positions populated by real data.
            if(row != null && rowDimIdx < row.length && row[rowDimIdx] != null) {
               values.add(row[rowDimIdx]);
            }
         }
      }
      else {
         for(int c = table.getHeaderColCount(); c < table.getColCount(); c++) {
            CrossFilter.Tuple tuple = table.getColTuple(c);
            Object[] row = tuple == null ? null : tuple.getRow();

            // subtotal/grand-total tuples leave the outer grouping position(s)
            // unset (null) -- only collect positions populated by real data.
            if(row != null && colDimIdx < row.length && row[colDimIdx] != null) {
               values.add(row[colDimIdx]);
            }
         }
      }

      return new ArrayList<>(values);
   }

   /**
    * Get all cells matching the range specification from the table.
    * @param position true to return cell position (Point), false to return value.
    */
   private Collection getCalcCells(RuntimeCalcTableLens table, boolean position) {
      Vector cells = new Vector();
      Map<String, GroupSpec> specs = getRuntimeGroups();
      RangeSelector selector = new CalcGroupSelector(table, specs);
      CalcRangeProcessor proc = new CalcRangeProcessor(table, FormulaContext.getScope());
      proc.setStrictCondition(strictCondition());

      // if it's a calc cell reference, the colexpr is always an named cell
      // since $name notation does not allow expression to be used
      proc.selectCells(cells, colexpr, selector, condition, position);

      return cells;
   }

   /**
    * Get all cells matching the range specification from the table.
    * @param position true to return cell position (Point), false to return value.
    */
   private Collection getTableCells(XTable table, boolean position) {
      if(summary) {
         throw new RuntimeException("Summary reference is not supported in " +
                                    "non-grouped table: " + table.getClass());
      }

      // checked before the range processor, which treats a missing column as an empty
      // range and stops silently once script.max.errors is exceeded
      if(strictMissing && table != null && !expression && !"*".equals(colexpr) &&
         table.getHeaderRowCount() > 0 && table.moreRows(0) &&
         Util.findColumn(table, colexpr) < 0)
      {
         throw new MissingColumnException("Column \"" + colexpr + "\" not found in the " +
            "data table (" + table.getClass().getName() + "). Check the column name " +
            "in data['" + colexpr + "'].");
      }

      Vector cells = new Vector();

      if(table != null) {
         CachedRowSelector selector = null;
         int startrow = table.getHeaderRowCount();
         int endrow = Integer.MAX_VALUE;
         int[] grows = null;

         try {
            if(groupspecs.size() > 0) {
               Map<String, GroupSpec> specs = getRuntimeGroups();
               //selector = new ValueRowSelector(table, specs);
               // optimization
               selector = CachedRowSelector.getSelector(table, specs);
               selector.prepare(specs);

               // the selector treats an unresolved group column as an empty range
               String missingGroup = selector.getMissingColumn();

               if(strictMissing && missingGroup != null && table.getHeaderRowCount() > 0 &&
                  table.moreRows(0))
               {
                  throw new MissingColumnException("Column \"" + missingGroup +
                     "\" not found in the data table (" + table.getClass().getName() +
                     "). Check the group column name in data['" + range + "'].");
               }

               // visit the rows of the group, not the interval between its first and last
               // row, which is the whole table if the group's rows are interleaved (#82482)
               grows = selector.getGroupRows();

               if(grows == null) {
                  startrow = Math.max(startrow, selector.getStartRow());
                  endrow = Math.min(endrow, selector.getEndRow() + 1);
               }
            }

            TableRangeProcessor proc = new TableRangeProcessor(
               table, FormulaContext.getScope());
            proc.setStrictCondition(strictCondition());

            if(grows != null) {
               proc.selectCells(cells, colexpr, expression, grows, startrow, selector,
                                condition, position);
            }
            else {
               proc.selectCells(cells, colexpr, expression, startrow, endrow, 1,
                                selector, condition, position);
            }
         }
         finally {
            if(selector != null) {
               selector.endProcess();
            }
         }
      }

      return cells;
   }

   /**
    * Whether a condition that names something undefined should fail loud: only for a strict
    * reference or strict condition, and only when there is a condition (Bug #78685).
    */
   private boolean strictCondition() {
      return (strictMissing || strictCondition) && condition != null && condition.length() > 0;
   }

   /**
    * Set whether a condition that fails to evaluate should throw, without also requiring the
    * referenced columns to exist. Default is off.
    */
   public void setStrictCondition(boolean strictCondition) {
      this.strictCondition = strictCondition;
   }

   /**
    * Set whether a reference to a column that is not in a plain (non-grouped) table
    * should throw instead of returning an empty range. Default is off.
    */
   public void setStrictMissing(boolean strictMissing) {
      this.strictMissing = strictMissing;
   }

   /**
    * A common marker for a strict-lookup failure, so a caller that otherwise swallows
    * script errors (e.g. {@link inetsoft.report.script.TableArray#getMember}) can rethrow
    * any one of them instead of silently eating it (#79226).
    */
   public static abstract class StrictLookupException extends ScriptException {
      protected StrictLookupException(String msg) {
         super(msg);
      }

      protected StrictLookupException(String msg, Throwable cause) {
         super(msg, cause);
      }
   }

   /**
    * Thrown for a strict reference to a column that is not in the table. A distinct
    * type so callers that swallow script errors can rethrow just this one.
    */
   public static class MissingColumnException extends StrictLookupException {
      public MissingColumnException(String msg) {
         super(msg);
      }
   }

   /**
    * Thrown for a strict lookup condition that fails to evaluate for a reason other than a
    * missing name -- a TypeError, NPE, or any other script error. A distinct type (sibling
    * of {@link MissingColumnException}) so the message does not misleadingly claim a missing
    * name, while still being a {@link StrictLookupException} a swallow-everything caller
    * recognizes (#79226).
    */
   public static class ConditionEvaluationException extends StrictLookupException {
      public ConditionEvaluationException(String msg, Throwable cause) {
         super(msg, cause);
      }
   }

   /**
    * Group value specification, an index or a group value.
    */
   public static class GroupSpec {
      public GroupSpec(String str) {
         if(str.startsWith("\"") && str.endsWith("\"") ||
            str.startsWith("'") && str.endsWith("'"))
         {
            value = str.substring(1, str.length() - 1);
            byValue = true;
         }
         else {
            try {
               if(!str.isEmpty() && str.charAt(0) == '$') {
                  value = str;
                  byValue = true;
               }
               else {
                  boolean neg = str.startsWith("-");
                  boolean pos = str.startsWith("+");

                  index = Integer.parseInt(pos ? str.substring(1) : str);
                  value = str;
                  relative = neg || pos;
                  byPosition = true;
               }
            }
            catch(Exception ex) {
               value = str;
               byValue = true;
            }
         }

         // only a * typed in the range text selects all groups. A group value that is
         // resolved at run time ($cell, cell context) and happens to be * is a real value
         wildcard = byValue && "*".equals(value);
      }

      public GroupSpec(CalcCellContext context, CalcCellContext.Group group) {
         value = group.getValue(context);
         this.index = group.getPosition();
         // in CalcTable, using position is preferred. It's up to the selectors
         // to decide whether to use positional or value selection if both
         // are enabled
         byValue = true;
         byPosition = true;
      }

      public GroupSpec(CalcCellContext context, CalcCellContext.Group group,
                       int idx) {
         value = group.getValue(context, idx);
         this.index = idx;
         byValue = true;
         byPosition = true;
      }

      public GroupSpec(Object value) {
         this.value = value;
         byValue = true;
      }

      /**
       * Get the group value.
       */
      public Object getValue() {
         return value;
      }

      /**
       * Get the group index or relative position.
       */
      public int getIndex() {
         return index;
      }

      /**
       * Check if the index is a relative position.
       */
      public boolean isRelative() {
         return relative;
      }

      /**
       * Check if the group specification is by value.
       */
      public boolean isByValue() {
         return byValue;
      }

      /**
       * Check if the group specification is by index.
       */
      public boolean isByPosition() {
         return byPosition;
      }

      /**
       * Check if this is a wildcard specification, a * written in the range text
       * (e.g. data['col@group:*']) that selects all groups. A group value resolved at
       * run time is never a wildcard, even if the value is *.
       */
      public boolean isWildCard() {
         return wildcard;
      }

      /**
       * Check if the group value is of a calc cell that lists a null and an empty string as
       * one (blank) group, so the group selects the rows of both (Bug #82990).
       */
      public boolean isBlankMerged() {
         return blankMerged;
      }

      void setBlankMerged(boolean blankMerged) {
         this.blankMerged = blankMerged;
      }

      public String toString() {
         return "GroupSpec[" + value + "," + index + "," + relative + "," +
            byValue + "," + byPosition + "," + wildcard + "," + blankMerged + "]";
      }

      public boolean equals(Object obj) {
         if(!(obj instanceof GroupSpec)) {
            return false;
         }

         GroupSpec spec = (GroupSpec) obj;

         return Tool.equals(value, spec.value) &&
            index == spec.index &&
            relative == spec.relative &&
            byValue == spec.byValue &&
            byPosition == spec.byPosition &&
            wildcard == spec.wildcard &&
            blankMerged == spec.blankMerged;
      }

      private Object value = null; // group value
      private int index = 0; // index or offset
      private boolean relative = false;
      private boolean byValue = false;
      private boolean byPosition = false;
      private boolean wildcard = false; // true for a * in the range text, see isWildCard()
      private boolean blankMerged = false; // see isBlankMerged()
   }

   private String range;
   private String colexpr, condition;
   private boolean summary; // true if selecting summary cell only
   private boolean expression; // true if colexpr is an express
   private boolean strictMissing = false;
   private boolean strictCondition = false;
   private Map<String, GroupSpec> groupspecs = new HashMap<>(); // group -> GroupSpec

   private static final Logger LOG =
      LoggerFactory.getLogger(NamedCellRange.class);
}
