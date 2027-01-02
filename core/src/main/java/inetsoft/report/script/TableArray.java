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
package inetsoft.report.script;

import inetsoft.report.*;
import inetsoft.report.filter.CalcFilter;
import inetsoft.report.filter.CrossFilter;
import inetsoft.report.internal.*;
import inetsoft.report.lens.AttributeTableLens;
import inetsoft.report.lens.SubTableLens;
import inetsoft.report.internal.Util;
import inetsoft.report.script.formula.CellRange;
import inetsoft.report.script.formula.NamedCellRange;
import inetsoft.uql.XTable;
import inetsoft.uql.util.TableLoadException;
import inetsoft.util.Tool;
import inetsoft.util.script.ArrayObject;
import inetsoft.util.script.graal.ScriptArrayScope;
import inetsoft.util.script.graal.pool.WsExecContext;
import inetsoft.util.script.graal.ScriptTimeoutGuard;
import inetsoft.util.swap.DataUnavailable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * This represents an array of table rows.
 */
public class TableArray implements ArrayObject, ScriptArrayScope {
   /**
    * Create a table array directly from a table.
    */
   public TableArray(XTable table) {
      this.table = table;
   }

   /**
    * Create a table array.
    * @param property property name, e.g. Object, Background.
    * @param property type, e.g. Object.class, Color.class.
    */
   public TableArray(String property, Class pType, boolean data) {
      this.data = data;
      this.property = property;
      this.pType = pType;
      min = (property.indexOf("Border") >= 0) ? -1 : 0;
   }

   /**
    * Get array element type.
    */
   @Override
   public Class getType() {
      return null;
   }

   public String getClassName() {
      return "Table";
   }

   @Override
   public boolean hasMember(String id) {
      if(id == null) {
         return false;
      }

      if(id.equals("length") || id.equals("size") || members.containsKey(id)) {
         return true;
      }

      XTable lens = getTable();

      if(lens == null) {
         return false;
      }

      // Unlike Rhino (whose get() was always invoked on read), GraalJS only
      // calls getMember when hasMember reports the member present. A calc cell
      // formula reads columns dynamically as data['Col'] (and data['Col@grp?cond'],
      // data['*@...']) which are resolved lazily in getMember. Report those as
      // present so the read is dispatched — otherwise data['Col'] reads as
      // undefined and group expansion collapses to zero rows. Mirrors the
      // column-existence check in TableRow.hasMember. (#75423)
      //
      // The leading '=' (expression, e.g. table['=state + ", " + id']) and '{}'
      // (summary, e.g. table['{Sum(id)}']) forms are also resolved lazily in
      // getMember via NamedCellRange -- Util.findColumn can never match them as
      // literal columns, so they must be reported present here too, otherwise the
      // reference resolves to undefined and indexing it (e.g. [row]) throws. (#75662)
      //
      // In strict mode a bare column that does not exist is reported present too, so
      // getMember is reached and names the missing column instead of reading undefined.
      if(strictMissing && !TableRow.isIntrinsic(id)) {
         return true;
      }

      if(id.indexOf('@') >= 0 || id.indexOf('?') >= 0 || id.indexOf(':') >= 0 ||
         id.indexOf("^_^") >= 0 || id.startsWith("*") ||
         id.startsWith("=") || id.startsWith("{"))
      {
         return true;
      }

      // A crosstab flattens its own row/col dimension values into headers, so a bare
      // reference to the dimension's name (e.g. data['city']) never appears as literal
      // column/header text and Util.findColumn below can't find it -- only the
      // dimension's values (e.g. "Aachen") do. Defer to getMember, which resolves
      // dimension names directly against the crosstab (see NamedCellRange), but only
      // for ids that actually name a row/col dimension -- a genuinely nonexistent
      // property should still report absent, not be over-claimed as present.
      // the id is the text of a data['...'] literal, a backslash escapes the next char of a column
      // name (written by LayoutTool, read by NamedCellRange)
      String plain = NamedCellRange.decodeEscaped(NamedCellRange.encodeEscaped(id));

      if(lens instanceof CrossFilter && (isCrosstabDimension((CrossFilter) lens, id) ||
         isCrosstabDimension((CrossFilter) lens, plain)))
      {
         return true;
      }

      // A bare (unqualified) reference to one of the crosstab's own measure/aggregate
      // names, e.g. data['Sum(category_id)'] with no "@group:value" qualifier -- as
      // generated for a calc table's grand-total cell, which has no row/col group to
      // qualify with. The measure name never appears as a literal column header either
      // (it varies per data cell path, not per fixed column), so without this check
      // Util.findColumn below fails to find it, hasMember() reports it absent, and
      // GraalJS never calls getMember() at all -- the reference silently resolves to
      // undefined instead of dispatching to NamedCellRange/CrosstabGroupSelector, which
      // do know how to resolve it.
      if(lens instanceof CalcFilter && (((CalcFilter) lens).getMeasureHeaders().contains(id) ||
         ((CalcFilter) lens).getMeasureHeaders().contains(plain)))
      {
         return true;
      }

      return Util.findColumn(lens, id) >= 0 || Util.findColumn(lens, plain) >= 0;
   }

   /**
    * Check if id names one of the crosstab's own row or column dimensions.
    */
   private static boolean isCrosstabDimension(CrossFilter table, String id) {
      for(int i = 0; i < table.getRowHeaderCount(); i++) {
         if(Tool.equals(table.getRowHeader(i), id)) {
            return true;
         }
      }

      for(int i = 0; i < table.getColHeaderCount(); i++) {
         if(Tool.equals(table.getColHeader(i), id)) {
            return true;
         }
      }

      return false;
   }

   /**
    * The following names are supported.
    * - length (row count)
    * - size (column count)
    * - column@groups?condition (cell values)
    * - *@groups?condition (sub table)
    */
   @Override
   public Object getMember(String id) {
      if(id.equals("length")) {
         XTable lens = getTable();

         if(lens == null) {
            return Integer.valueOf(0);
         }

         lens.moreRows(Integer.MAX_VALUE);
         return Integer.valueOf(lens.getRowCount());
      }
      else if(id.equals("size")) {
         XTable lens = getTable();

         if(lens == null) {
            return Integer.valueOf(0);
         }

         return Integer.valueOf(lens.getColCount());
      }

      try {
         CellRange range = CellRange.parse(id);
         id = Tool.replaceAll(id, "^_^", ":");
         range.setProcessCalc(calcArray);
         range.setBaseTableReference(isBaseTableReference());

         if(strictMissing && range instanceof NamedCellRange) {
            ((NamedCellRange) range).setStrictMissing(true);
         }

         // A lookup condition on a table referenced by name from a script (e.g.
         // CAT["col? cond"], a worksheet or cube table reference) always evaluates
         // strictly, independent of whether this table array itself is in
         // strict-missing mode, so a condition that fails to evaluate fails the column
         // loud instead of silently selecting every row of the looked-up table
         // (#79226). Only the condition is strict: a missing value or group column still
         // reads as no match, since a '?' may come from a data value concatenated into
         // the reference (#84841). A bare, condition-less reference is unaffected, and so is a
         // condition on a self (non-by-name) array -- e.g. a calc-table data['col?cond']
         // range, or FormulaFunctions.toArray() -- which keeps today's behavior (strict
         // only when the owning table array is already a calc table, per the existing
         // strictMissing check above); tests for that narrower scope already pin down
         // its own, deliberately non-strict default (Bug #78685).
         if(isBaseTableReference() && range instanceof NamedCellRange) {
            ((NamedCellRange) range).setStrictCondition(true);
         }

         boolean subtable = id.startsWith("*");
         Collection cells = range.getCells(getTable(), subtable);

         if(subtable) {
            XTable sub = new SubTableLens((TableLens) getTable(), getRows(cells),
                                          (int[]) null)
            {
               /**
                * Make sure the row/column headers are included.
                * Always show the table headers.
                */
               @Override
               protected void adjustHeader(boolean keepHR, boolean keepHC) {
                  TableLens table = getTable();

                  int hrow = table.getHeaderRowCount();

                  if(rows != null && keepHR && hrow > 0) {
                     int[] nrows = new int[rows.length + hrow];

                     System.arraycopy(rows, 0, nrows, hrow, rows.length);
                     for(int i = 0; i < hrow; i++) {
                        nrows[i] = i;
                     }

                     rows = nrows;
                  }

                  int hcol = table.getHeaderColCount();

                  if(cols != null && keepHC && hcol > 0) {
                     int[] ncols = new int[cols.length + hcol];

                     System.arraycopy(cols, 0, ncols, hcol, cols.length);
                     for(int i = 0; i < hcol; i++) {
                        ncols[i] = i;
                     }

                     cols = ncols;
                  }
               }
            };

            // Propagate the base-table-reference flag so a chained column access
            // on the returned subtable (e.g. table['*']['col']) keeps reading flat
            // rather than re-routing through crosstab/grouped summary cells. (#75663)
            return new TableArray(sub) {
               @Override
               protected boolean isBaseTableReference() {
                  return TableArray.this.isBaseTableReference();
               }
            };
         }
         else {
            return range.getCollectionValue(cells, calcArray);
         }
      }
      catch(Exception ex) {
         // a strict lookup failure -- a missing column, or a condition that failed to
         // evaluate -- is the error to report, not a value (#79226)
         if(ex instanceof NamedCellRange.StrictLookupException) {
            throw (NamedCellRange.StrictLookupException) ex;
         }

         // a stalled table or one whose swap file is lost has no value to return, the failure
         // is not a script value (#77123, #77910)
         DataUnavailable.rethrow(ex);
         // nor has a read or condition stopped by a script timeout or cancel (#78076)
         ScriptTimeoutGuard.rethrowStop(ex);

         // nor has a table that failed to load, for a reader that has to fail, e.g. a
         // scheduled run (bug #78071)
         TableLoadException loadFailure = TableLoadException.find(ex);

         if(loadFailure != null) {
            throw loadFailure;
         }

         LOG.warn("Failed to get table property: " + id, ex);
      }

      return members.get(id);
   }

   /**
    * Get the rows from cell position.
    */
   private static int[] getRows(Collection cells) {
      int[] rows = new int[cells.size()];

      for(int i = 0; i < rows.length; i++) {
         rows[i] = ((Point) ((List) cells).get(i)).y;
      }

      return rows;
   }

   @Override
   public Object getArrayElement(long lindex) {
      int index = (int) lindex;
      XTable lens = getTable();

      if(lens != null && min <= index && lens.moreRows(index)) {
         RowWindow window = window();
         int cacheIdx = index - min;
         int rowsIdx = cacheIdx - window.rowsStartIdx;
         TableRow row = null;

         if(rowsIdx >= 0 && rowsIdx < MAX_ROWS) {
            row = window.rows[rowsIdx];
         }

         if(row == null) {
            row = new TableRow(getTable(), index, property, pType);

            if(rowsIdx < 0 || rowsIdx >= MAX_ROWS) {
               window.rowsStartIdx = cacheIdx;
               rowsIdx = 0;
               Arrays.fill(window.rows, null);
            }

            window.rows[rowsIdx] = row;
         }

         return row;
      }
      else if(lens != null) {
         if(LOG.isDebugEnabled()) {
            LOG.warn(
               "Row[{}] not found in: {} {} rows", index, lens.getClass(), lens.getRowCount(),
               new ArrayIndexOutOfBoundsException(index));
         }
         else {
            LOG.warn(
               "Row[{}] not found in: {} {} rows", index, lens.getClass(), lens.getRowCount());
         }
      }

      return null;
   }

   @Override
   public boolean isIndexValid(long index) {
      return index >= min && index < getArraySize();
   }

   @Override
   public long getArraySize() {
      XTable lens = getTable();

      if(lens == null) {
         return 0;
      }

      lens.moreRows(Integer.MAX_VALUE);
      return lens.getRowCount();
   }

   /**
    * Set an indexed property in this object. Ported from the Rhino
    * {@code put(int, Scriptable, Object)}, which was a no-op. (#75423)
    */
   @Override
   public void setArrayElement(long index, Object value) {
      // do nothing
   }

   @Override
   public void putMember(String id, Object value) {
      // Ignore assignments to "length"--it's readonly.
      if(!id.equals("length") && !id.equals("size")) {
         members.put(id, value);
      }
      else {
         XTable lens = getTable();
         Integer len = Integer.valueOf("" + value);

         try {
            String prop = id.equals("length") ? "Row" : "Col";
            Method mtd = lens.getClass().getMethod("set" + prop + "Count",
               new Class[] {int.class });

            mtd.invoke(lens, new Object[] {len});
         }
         catch(Exception e) {
         }
      }
   }

   @Override
   public Object[] getMemberKeys() {
      XTable lens = getTable();
      int length = 0;

      if(lens != null) {
         lens.moreRows(Integer.MAX_VALUE);
         length = lens.getRowCount();
      }

      Object[] result = new Object[length + 1 + 1];

      for(int i = 0; i < length; i++) {
         result[i] = Integer.valueOf(i);
      }

      result[length] = "length";
      result[length + 1] = "size";

      return result;
   }

   /**
    * Check whether this array is a worksheet table referenced by name from a
    * script (e.g. {@code table['col']}). Subclasses that represent a by-name
    * worksheet table override this so a bare column reference reads the table's
    * column values as a flat table instead of grouped/crosstab summary cells.
    * (#75663)
    */
   protected boolean isBaseTableReference() {
      return false;
   }

   /**
    * Get the table associated with this element.
    */
   public XTable getElementTable() {
      return table;
   }

   /**
    * Unwrap the object by returning the wrapped value.
    * @return a wrapped value
    */
   public Object unwrap() {
      return getTable();
   }

   /**
    * Get the table lens for this table.
    */
   public XTable getTable() {
      XTable ntable = getElementTable();
      RowWindow window = window();

      // if a new table, clear cache
      if(ntable != window.cached) {
         Arrays.fill(window.rows, null);
         window.rowsStartIdx = 0;
         window.cached = ntable;

         // a per-context window leaves the shared field alone (bug #76960)
         if(window == sharedWindow) {
            table = ntable;
         }
      }

      return window == sharedWindow ? table : ntable;
   }

   /**
    * Get display suffix.
    */
   @Override
   public String getDisplaySuffix() {
      return "[row][col]";
   }

   /**
    * Get suffix.
    */
   @Override
   public String getSuffix() {
      return "[][]";
   }

   /**
    * Set this array used for calc.
    */
   public void setCalcArray(boolean calc) {
      this.calcArray = calc;
   }

   /**
    * Set whether a reference to a column that is not in a plain table should throw a
    * named error instead of reading as empty. Default is off.
    */
   public void setStrictMissing(boolean strictMissing) {
      this.strictMissing = strictMissing;
   }

   /**
    * Clear the cached data.
    */
   protected void clearCache() {
      Arrays.fill(window().rows, null);
   }

   /**
    * Whether to keep the row window per pooled worksheet context (bug #76960, spec §6.4).
    * Pooled contexts of one sandbox read a table array at the same time; one shared window
    * would hand one context another's rows.
    */
   protected boolean usePerSlotWindows() {
      return false;
   }

   RowWindow windowForTest() {
      return window();
   }

   private RowWindow window() {
      if(usePerSlotWindows()) {
         RowWindow window = WsExecContext.currentSlotAttachment(this, RowWindow::new);

         if(window != null) {
            return window;
         }
      }

      return sharedWindow;
   }

   /**
    * The cached TableRow objects of a range of rows.
    */
   static final class RowWindow implements java.io.Serializable {
      final TableRow[] rows = new TableRow[MAX_ROWS];
      int rowsStartIdx = 0; // starting row index corresponds to rows[0]
      // table corresponding to the rows (cached)
      transient XTable cached = null;
   }

   private static final int MAX_ROWS = 100;
   protected boolean data = false; // true if use data (non-filter) table

   // pooled worksheet contexts of one sandbox reach one table array from several threads
   protected final Map<String, Object> members =
      Collections.synchronizedMap(new LinkedHashMap<>());
   private XTable table = null; // table lens
   private final RowWindow sharedWindow = new RowWindow();
   private String property = "Object"; // property type
   private Class pType = Object.class; // property type
   private int min = 0;
   private boolean calcArray = false;
   private boolean strictMissing = false;

   private static final Logger LOG =
      LoggerFactory.getLogger(TableArray.class);
}
