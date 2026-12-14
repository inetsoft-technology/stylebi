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
package inetsoft.report.composition.execution;

import inetsoft.report.*;
import inetsoft.report.filter.*;
import inetsoft.report.internal.Util;
import inetsoft.report.lens.AbstractTableLens;
import inetsoft.report.lens.DistinctTableLens;
import inetsoft.uql.XMetaInfo;
import inetsoft.uql.XTable;
import inetsoft.uql.asset.AggregateRef;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.internal.ColumnIndexMap;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.SelectionVSAssembly;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.xmla.MemberObject;
import inetsoft.uql.xmla.XMLAUtil;
import inetsoft.util.*;
import inetsoft.util.swap.XSwappableObjectList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.StringUtils;

import java.io.*;
import java.util.*;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * This class tracks table information such as column items and association.
 *
 * @version 8.5
 * @author InetSoft Technology Corp
 */
public class RealtimeTableMetaData extends TableMetaData {
   /**
    * Constructor.
    */
   public RealtimeTableMetaData(String name) {
      super(name);
   }

   private boolean hasColumn(String column) {
      return column != null && colmap.containsKey(column);
   }

   /**
    * Get a distinct list of column values.
    * @param column column name.
    * @return a list of values or null if the column is not in this table.
    */
   private List<Object> getColumnValues(String column) {
      ColumnMetaData col = colmap.get(column);
      return (col == null) ? null : col.getValues();
   }

   /**
    * Get a distinct column(s) table from the meta data.
    */
   @Override
   public XTable getColumnTable(String vname, DataRef[] refs) {
      lock.readLock().lock();

      try {
         String[] columns = getColumns(refs);
         String[][] names = getColNames(refs);

         // a column that was not found in the data when the meta data was built (see
         // process()) is not available. Return null so that the caller gets the values by
         // running its own query, without the user message ColumnsTable would add.
         if(columns.length == 1) {
            if(!hasColumn(columns[0]) && !hasColumn(names[0][0]) &&
               !hasColumn(names[0][1]))
            {
               return null;
            }
         }
         else {
            for(String column : columns) {
               if(!hasColumn(column)) {
                  return null;
               }
            }
         }

         if(columns.length == 1) {
            ColumnTable lens = (ColumnTable) getColumnTable0(columns, names);
            Comparator comp = Util.getColumnComparator(table, refs[0]);
            lens.setComparator(comp);
            int refType = refs[0].getRefType();

            if((refType & DataRef.CUBE_TIME_DIMENSION) != DataRef.CUBE_TIME_DIMENSION) {
               return lens;
            }

            SortFilter sfilter = new SortFilter(lens, new int[]{0});
            sfilter.setComparer(0, new DimensionComparer(refType, comp));

            return sfilter;
         }

         ColumnsTable table = new ColumnsTable(columns);
         int[] dimTypes = new int[refs.length];
         Comparator[] comps = new Comparator[refs.length];

         for(int i = 0; i < refs.length; i++) {
            if((refs[i].getRefType() & DataRef.CUBE) == 0) {
               dimTypes = null;
               comps = null;
               break;
            }

            dimTypes[i] = refs[i].getRefType();
            comps[i] = Util.getColumnComparator(this.table, refs[i]);
            table.setComparator(i, comps[i]);
         }

         return PostProcessor.distinct(table, null, dimTypes, comps);
      }
      finally {
         lock.readLock().unlock();
      }
   }

   /**
    * Get a distinct column(s) table from the meta data.
    */
   @Override
   public XTable getColumnTable(String vname, String[] columns) {
      lock.readLock().lock();

      try {
         return getColumnTable0(columns, null);
      }
      finally {
         lock.readLock().unlock();
      }
   }

   /**
    * Get a distinct column(s) table from the meta data.
    */
   private XTable getColumnTable0(String[] columns, String[][] cols) {
      if(columns.length == 1) {
         List<Object> values = getColumnValues(columns[0]);

         if(values == null && cols != null) {
            values = getColumnValues(cols[0][0]);
         }

         if(values == null && cols != null) {
            values = getColumnValues(cols[0][1]);
         }

         if(values != null) {
            ColumnTable columnTable = new ColumnTable(columns[0], values);
            int idx = columns[0].lastIndexOf(".");

            if(idx >= 0) {
               AttributeRef ref = new AttributeRef(
                  columns[0].substring(0, idx), columns[0].substring(idx + 1));
               columnTable.setComparator(Util.getColumnComparator(table, ref));
            }

            return columnTable;
         }
      }

      TableLens table = new ColumnsTable(columns);
      // the output must be sorted. We rely on DistinctTableLens sorting the
      // rows if there are more than one column. Explicit sorting must be added
      // if the DistinctTableLens implementation is changed.
      return new DistinctTableLens(table);
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public SelectionSet getAssociatedValues(String vname, Map<String, Collection<Object>> selections,
                                          DataRef[] refs, String measure,
                                          SelectionMeasureAggregation measureAggregation)
   {
      lock.readLock().lock();

      try {
         BitSet[] bitmaps = new BitSet[colmap.size()];
         ColumnMetaData[] colmetas = new ColumnMetaData[refs.length];
         int[] tcols = new int[refs.length];
         boolean cube = refs != null && refs.length > 0 &&
            (refs[0].getRefType() & DataRef.CUBE) == DataRef.CUBE;
         SelectionSet set = cube ? new CubeSelectionSet() : new SelectionSet();

         for(int i = 0; i < refs.length; i++) {
            colmetas[i] = colmap.get(refs[i].getName());

            if(colmetas[i] == null) {
               return set;
            }

            tcols[i] = colmetas[i].getIndex();
         }

         Map<ColumnMetaData[], Set<Object>> pathselection = new HashMap<>();
         // ColumnMetaData -> List of RangeCondition
         Map<ColumnMetaData[], List<Object>> ranges = new HashMap<>();
         // a selected string also selects the items that differ from it only by case, as the
         // condition that filters the table treats them as equal (83527). The tree path check in
         // find() is folded the same way, so the columns of a multi-level tree path are folded
         // like any other (83760, 83879).
         boolean foldCase = caseInsensitiveSelection && !cube && !Tool.isCaseSensitive();
         Map<ColumnMetaData[], FoldedPaths> foldedPaths = foldCase ? new HashMap<>() : null;

         // create a bitmap array, with one bitmap per column selection. The
         // selected value positions are marked as 1.
         for(String key : selections.keySet()) {
            String col = key;

            // selection path is used to make sure the association is properly
            // restricted by tree selections. See logic in find()
            if(col.startsWith(SelectionVSAssembly.SELECTION_PATH)) {
               Set<Object> paths = (Set<Object>) selections.get(key);

               if(paths.size() > 0) {
                  col = col.substring(SelectionVSAssembly.SELECTION_PATH.length());
                  String[] cols = VSUtil.parseSelectionKey(col);
                  ColumnMetaData[] idxs = new ColumnMetaData[cols.length];

                  for(int i = 0; i < cols.length; i++) {
                     idxs[i] = colmap.get(cols[i]);

                     if(idxs[i] == null) {
                        idxs = null;
                        break;
                     }
                  }

                  if(idxs != null) {
                     pathselection.put(idxs, paths);

                     if(foldCase) {
                        foldedPaths.put(idxs, new FoldedPaths(paths));
                     }
                  }
               }

               continue;
            }
            else if(col.startsWith(SelectionVSAssembly.RANGE)) {
               List<Object> conds = (List<Object>) selections.get(key);

               if(conds.size() > 0) {
                  col = col.substring(SelectionVSAssembly.RANGE.length());
                  String[] cols = VSUtil.parseSelectionKey(col);
                  ColumnMetaData[] idxs = new ColumnMetaData[cols.length];

                  for(int i = 0; i < cols.length; i++) {
                     final ColumnMetaData meta = colmap.get(cols[i]);

                     if(meta == null) {
                        idxs = null;
                        break;
                     }

                     idxs[i] = meta;
                  }

                  if(idxs != null && cube) {
                     // cube members are not comparable with the slider bounds (captions)
                     // as values, so compare by member position instead
                     List<Object> cubeConds = toCubeRanges(conds, idxs);

                     if(cubeConds != null) {
                        ranges.put(idxs, cubeConds);
                     }
                  }
                  else if(idxs != null) {
                     ranges.put(idxs, conds);
                  }
               }

               continue;
            }

            ColumnMetaData cmeta = colmap.get(col);

            if(cmeta != null) {
               int idx = cmeta.getIndex();

               if(bitmaps[idx] == null) {
                  bitmaps[idx] = new BitSet();
               }

               for(Object val : selections.get(key)) {
                  if(cube && val instanceof String) {
                     val = new MemberObject((String) val);
                  }

                  int vidx = cmeta.getValueIndex(val);

                  if(cube && vidx < 0) {
                     for(Object obj : cmeta.getValues()) {
                        if(obj instanceof MemberObject) {
                           MemberObject mobj = (MemberObject) obj;

                           if(XMLAUtil.isIdentity(val.toString(), mobj)) {
                              vidx = cmeta.getValueIndex(mobj);
                           }
                        }
                     }
                  }

                  if(vidx >= 0) {
                     bitmaps[idx].set(vidx);
                  }

                  if(foldCase) {
                     int[] equivalents = cmeta.getCaseInsensitiveIndexes(val);

                     if(equivalents != null) {
                        for(int eidx : equivalents) {
                           bitmaps[idx].set(eidx);
                        }
                     }
                  }
               }
            }
         }

         RangeFilter[] rangeFilters = createRangeFilters(ranges);
         Set<RowKey> added = new ObjectOpenHashSet<>();
         int tcnt = tuples.size();
         final Map<SelectionSet.Tuple, Formula> formulaMap = measureAggregation.getFormulas();
         Integer midx = measureIdxMap.get(measure);
         Formula mformula = getAggregateFormula(measure);

         // iterate through the tuples to find matches with the selection bitmap
         for(int r = 0, fidx = 0; r < tcnt; fidx++) {
            Object[] fragment = tuples.getFragment(fidx);

            for(int k = 0; k < fragment.length && r < tcnt; r++, k++) {
               RowTuple tuple = (RowTuple) fragment[k];
               int[] vidx = tuple.find(bitmaps, pathselection, foldedPaths, rangeFilters, tcols);

               if(vidx != null) {
                  RowKey key = new RowKey(vidx);
                  boolean dup = added.contains(key);

                  if(!dup || mformula != null) {
                     if(!dup) {
                        added.add(key);
                     }

                     Object[] values = new Object[vidx.length];

                     for(int i = 0; i < vidx.length; i++) {
                        values[i] = colmetas[i].getValue(vidx[i]);

                        if(StringUtils.isEmpty(values[i])) {
                           values[i] = null;
                        }

                        values[i] = SelectionSet.normalize(values[i]);
                     }

                     for(int i = 1; i <= vidx.length; i++) {
                        SelectionSet.Tuple setval = new SelectionSet.Tuple(values, i);

                        if(mformula != null) {
                           Formula form = formulaMap.get(setval);

                           if(form == null) {
                              formulaMap.put(setval, form = (Formula) mformula.clone());
                           }

                           form.addValue(tuple.getMeasure(midx));
                        }

                        if(!dup) {
                           set.add(setval);
                        }
                     }
                  }
               }
            }

            if(set.size() > 100000) {
               LOG.warn(
                  "Association data exceed 100000, truncated: " +
                     vname + " " + Tool.arrayToString(refs));
               break;
            }
         }

         return set;
      }
      finally {
         lock.readLock().unlock();
      }
   }

   /**
    * Set whether the selections on the table are applied by the in memory condition filter,
    * which compares strings by the case rule of <tt>string.compare.casesensitive</tt>. If so, a
    * selected string selects every item that the filter treats as equal, so the association
    * agrees with the rows the table shows. If the database applies the selection, its collation
    * decides which rows are equal and this metadata keeps the exact match (83527).
    */
   public void setCaseInsensitiveSelection(boolean caseInsensitiveSelection) {
      this.caseInsensitiveSelection = caseInsensitiveSelection;
   }

   /**
    * Check if the selections are matched by the case rule of the in memory filter.
    */
   public boolean isCaseInsensitiveSelection() {
      return caseInsensitiveSelection;
   }

   /**
    * Get the formula for aggregating measure values.
    */
   private Formula getAggregateFormula(String measure) {
      if(measure == null) {
         return null;
      }

      Integer midx = measureIdxMap.get(measure);

      if(midx == null) {
         return null;
      }

      Formula form = mformulas[midx];

      if(!(form instanceof MaxFormula) && !(form instanceof MinFormula)) {
         // aggregate on aggregate for count and sum
         form = new SumFormula();
      }

      return form;
   }

   /**
    * Get the column type.
    */
   @Override
   public synchronized String getType(String column) {
      lock.readLock().lock();

      try {
         ColumnMetaData col = colmap.get(column);
         return (col == null) ? null : col.getType();
      }
      finally {
         lock.readLock().unlock();
      }
   }

   /**
    * Get the column meta data.
    */
   ColumnMetaData getColumnMetaData(String column) {
      lock.readLock().lock();

      try {
         return colmap.get(column);
      }
      finally {
         lock.readLock().unlock();
      }
   }

   /**
    * Load data to extract column items and association information.
    */
   @Override
   public void process(XTable table, String[] columns, List<AggregateRef> aggrs) {
      if(table == null || !table.moreRows(0)) {
         return;
      }

      lock.writeLock().lock();

      try {
         colmap.clear();
         colIdxMap.clear();
         tuples.dispose();
         tuples = new XSwappableObjectList<>(RowTuple.class);
         this.table = table;

         // call table.moreRows to fix the data type of a column, which might
         // change during the data loading process (a BigDecimal column might
         // store both int and float values)
         table.moreRows(XTable.EOT);
         ColumnIndexMap columnIndexMap = new ColumnIndexMap(table, true);
         appliedMaxRow = Util.getAppliedMaxRows(table);

         // The meta data is shared by all the selections bound to the table, so a header
         // that the data does not produce (e.g. a stale binding of one selection) must not
         // fail the others. Skip it; indices of the remaining columns/measures stay
         // contiguous since they are used to index the tuples.
         List<String> foundColumns = new ArrayList<>();
         List<Integer> foundIdx = new ArrayList<>();

         for(String column : columns) {
            int idx = Util.findColumn(columnIndexMap, column);

            if(idx < 0) {
               LOG.warn("Column not found in table, ignored: {}", column);
               continue;
            }

            foundColumns.add(column);
            foundIdx.add(idx);
         }

         List<AggregateRef> foundAggrs = new ArrayList<>();
         List<Integer> foundMidx = new ArrayList<>();

         for(AggregateRef aggr : aggrs) {
            int idx = Util.findColumn(columnIndexMap, aggr.toString());

            if(idx < 0) {
               LOG.warn("Measure not found in table, ignored: {}", aggr);
               continue;
            }

            foundAggrs.add(aggr);
            foundMidx.add(idx);
         }

         // create header and column meta data for each column
         ColumnMetaData[] cols = new ColumnMetaData[foundColumns.size()];
         int mcnt = foundAggrs.size();
         int[] colidx = new int[cols.length];
         int[] midx = new int[mcnt];

         for(int i = 0; i < cols.length; i++) {
            int idx = foundIdx.get(i);
            String column = foundColumns.get(i);
            cols[i] = new ColumnMetaData();
            colidx[i] = idx;
            Class cls = table.getColType(idx);
            cols[i].setType(Tool.getDataType(cls));
            cols[i].setIndex(i);
            colmap.put(column, cols[i]);
            colIdxMap.put(column, idx);
         }

         measureIdxMap.clear();
         mformulas = new Formula[mcnt];

         for(int i = 0; i < mcnt; i++) {
            String mname = foundAggrs.get(i).toString();
            colIdxMap.put(mname, foundMidx.get(i));
            midx[i] = foundMidx.get(i);
            mformulas[i] = Util.createFormula(
               table, foundAggrs.get(i).getFormula().getFormulaName());
            measureIdxMap.put(mname, i);
         }

         boolean[] overflow = new boolean[cols.length];

         // load association
         for(int r = 1; table.moreRows(r); r++) {
            RowTuple tuple = new RowTuple(cols.length, mcnt);

            for(int i = 0; i < cols.length; i++) {
               Object val = table.getObject(r, colidx[i]);

               if(overflow[i]) {
                  tuple.set(i, -1);
               }
               else {
                  tuple.set(i, cols[i].addValue(val));

                  if(val instanceof CharSequence && ((CharSequence) val).length() == 0) {
                     tuple.setEmpty(i);
                  }
               }
            }

            for(int i = 0; i < mcnt; i++) {
               Object val = table.getObject(r, midx[i]);
               tuple.setMeasure(i, val);
            }

            tuples.add(tuple);

            if((r & 0x1fff) == 0) {
               for(int i = 0; i < cols.length; i++) {
                  if(!overflow[i] && cols[i].getValueCount() > 1000000) {
                     overflow[i] = true;
                  }
               }
            }
         }
      }
      finally {
         lock.writeLock().unlock();
      }
   }

   /**
    * Dispose the table meta data.
    */
   @Override
   public void dispose() {
      lock.writeLock().lock();

      try {
         for(ColumnMetaData cmetadata : colmap.values()) {
            cmetadata.dispose();
         }

         colmap.clear();
         super.dispose();
      }
      finally {
         lock.writeLock().unlock();
      }
   }

   /**
    * Get columns name.
    */
   private String[][] getColNames(DataRef[] refs) {
      String[][] columns = new String[refs.length][2];

      for(int i = 0; i < columns.length; i++) {
         if(!(refs[i] instanceof ColumnRef)) {
            continue;
         }

         ColumnRef colRef = (ColumnRef) refs[i];
         DataRef ref = colRef.getDataRef();
         columns[i][0] = ref.getName();
         columns[i][1] = colRef.getRealName();
      }

      return columns;
   }

   public int getAppliedMaxRow() {
      return appliedMaxRow;
   }

   /**
    * Prepare the range selections for one association scan. The filters are checked in AND, so
    * the order does not change the result: the memoized ones go first, fewest distinct values
    * first, so a selective low-cardinality range (e.g. a calendar) rejects most rows before a
    * range on a near-unique column (e.g. a slider on an id) is evaluated.
    */
   private static RangeFilter[] createRangeFilters(Map<ColumnMetaData[], List<Object>> ranges) {
      RangeFilter[] filters = ranges.entrySet().stream()
         .map(e -> new RangeFilter(e.getKey(), e.getValue()))
         .toArray(RangeFilter[]::new);
      Arrays.sort(filters, Comparator.comparingLong(RangeFilter::cost));
      return filters;
   }

   /**
    * The range conditions of one RANGE selection key. Consecutive ranges with the same id are
    * one group and are OR'ed (the dates of a calendar), groups are AND'ed. The result of a
    * range depends only on the column value, so for a single column key (not cube) it is
    * evaluated once per distinct value index and remembered for the rest of the scan. The memo
    * lives only as long as this object, which is created per getAssociatedValues call, as the
    * meta data and the conditions are shared by concurrent readers.
    */
   private static final class RangeFilter {
      RangeFilter(ColumnMetaData[] metas, List<Object> conds) {
         this.metas = metas;
         this.conds = conds.toArray();
         List<Integer> ends = new ArrayList<>();

         for(int i = 0; i < this.conds.length; ) {
            String condId = RowTuple.rangeId(this.conds[i]);
            int end = i + 1;

            // find index of next group
            for(; end < this.conds.length; end++) {
               if(!Objects.equals(condId, RowTuple.rangeId(this.conds[end]))) {
                  break;
               }
            }

            ends.add(end);
            i = end;
         }

         this.groupEnds = ends.stream().mapToInt(Integer::intValue).toArray();
         boolean memo = metas.length == 1;

         for(Object cond : this.conds) {
            memo = memo && !(cond instanceof CubeRange);
         }

         if(memo) {
            evaluated = new BitSet();
            matched = new BitSet();
         }
      }

      /**
       * The order key: memoized filters by distinct value count, then the others.
       */
      long cost() {
         return evaluated != null ? metas[0].getValueCount() : Long.MAX_VALUE;
      }

      /**
       * Check if the row meets the range conditions.
       */
      boolean accept(int[] tuple, long emptyMask) {
         if(evaluated != null) {
            int vidx = tuple[metas[0].getIndex()];

            // -1 is an overflow column value, evaluated as before (not cached). The null item
            // of a column with empty strings is not cached either, as its rows are a mix of
            // null and empty string values that a range tells apart (Bug #82974)
            if(vidx >= 0 && !(metas[0].hasEmptyString() && metas[0].getValue(vidx) == null)) {
               if(evaluated.get(vidx)) {
                  return matched.get(vidx);
               }

               Object val;

               try {
                  val = metas[0].getValue(vidx);
               }
               catch(Exception ex) {
                  // ignore it for cancelling query, evaluated as before (not cached)
                  return evaluate(tuple, new Object[0], emptyMask);
               }

               boolean ok = evaluate(tuple, new Object[] { val }, emptyMask);
               evaluated.set(vidx);

               if(ok) {
                  matched.set(vidx);
               }

               return ok;
            }
         }

         Object[] vals = new Object[0];

         try {
            Object[] arr = new Object[metas.length];

            for(int i = 0; i < metas.length; i++) {
               arr[i] = metas[i].getValue(tuple[metas[i].getIndex()]);
            }

            vals = arr;
         }
         catch(Exception ex) {
            // ignore it for cancelling query
         }

         return evaluate(tuple, vals, emptyMask);
      }

      private boolean evaluate(int[] tuple, Object[] vals, long emptyMask) {
         for(int g = 0, i = 0; g < groupEnds.length; g++) {
            int end = groupEnds[g];
            boolean ok = false;

            // ranges in same group are OR conditions (calendar)
            for(; i < end; i++) {
               Object cond = conds[i];

               if(cond instanceof CubeRange ? ((CubeRange) cond).evaluate(tuple) :
                  evaluateRange((RangeCondition) cond, vals, emptyMask))
               {
                  ok = true;
                  break;
               }
            }

            // relations between groups are AND
            if(!ok) {
               return false;
            }

            i = end;
         }

         return true;
      }

      /**
       * Evaluate a range on the values of a row. The meta data keeps an empty string and a
       * null as one null item, but a slider range distinguishes them (an empty string sorts
       * after null, Bug #82974). The row remembers which of its null items were an empty
       * string, and those are compared as an empty string, the others as null.
       */
      private boolean evaluateRange(RangeCondition cond, Object[] vals, long emptyMask) {
         if(emptyMask != 0 && vals.length > 0) {
            vals = vals.clone();

            for(int i = 0; i < vals.length && i < metas.length; i++) {
               int col = metas[i].getIndex();

               if(vals[i] == null && col < 64 && (emptyMask & (1L << col)) != 0) {
                  vals[i] = "";
               }
            }
         }

         return cond.evaluate(vals);
      }

      private final ColumnMetaData[] metas;
      private final Object[] conds;
      private final int[] groupEnds;
      // value indexes evaluated so far, and those that met the conditions
      private BitSet evaluated;
      private BitSet matched;
   }

   /**
    * Convert the range conditions of a cube slider to position based ranges.
    * @return the converted ranges, or null if any bound can not be resolved to a member (the
    * range is then not applied).
    */
   private List<Object> toCubeRanges(List<Object> conds, ColumnMetaData[] keyMetas) {
      List<Object> result = new ArrayList<>();

      for(Object obj : conds) {
         CubeRange range = CubeRange.create((RangeCondition) obj, keyMetas, colmap);

         if(range == null) {
            LOG.debug("Unable to resolve the cube range bounds to members: {}", obj);
            return null;
         }

         result.add(range);
      }

      return result;
   }

   /**
    * A range on cube members. The bounds and the row members are mapped to a rank derived from
    * the member keys in the unique name (the "&[2002]&[11]" part), compared numerically, and the ranks are compared. Neither the
    * order of the metadata rows (it is the cube table sort, which falls back to the display
    * text when the level cache is missing) nor the caption/unique name text sorts
    * hierarchically, so they are not used. This relies on the member keys of the level being
    * in hierarchy order (true for time levels such as calendar year/month). If any member has
    * no key or a non-numeric key, the range is not applied.
    */
   private static final class CubeRange {
      static CubeRange create(RangeCondition cond, ColumnMetaData[] keyMetas,
                              Map<String, ColumnMetaData> colmap)
      {
         DataRef[] refs = cond.getRefs();
         Object[] mins = cond.getMins();
         Object[] maxes = cond.getMaxes();
         CubeRange range = new CubeRange();
         range.id = cond.getId();
         range.lowerInclusive = cond.isLowerInclusive();
         range.upperInclusive = cond.isUpperInclusive();
         range.metas = new ColumnMetaData[refs.length];
         range.mins = new int[refs.length];
         range.maxes = new int[refs.length];
         range.ranks = new int[refs.length][];

         for(int i = 0; i < refs.length; i++) {
            ColumnMetaData meta = colmap.get(refs[i].getName());

            if(meta == null && refs[i] instanceof AttributeRef) {
               meta = colmap.get(((AttributeRef) refs[i]).getAttribute());
            }

            if(meta == null && keyMetas.length == refs.length) {
               meta = keyMetas[i];
            }

            if(meta == null) {
               return null;
            }

            range.metas[i] = meta;
            range.ranks[i] = rank(meta);

            if(range.ranks[i] == null) {
               return null;
            }

            int min = indexOf(meta, mins[i]);
            int max = indexOf(meta, maxes[i]);

            if(min < 0 || max < 0) {
               return null;
            }

            range.mins[i] = range.ranks[i][min];
            range.maxes[i] = range.ranks[i][max];
         }

         return range;
      }

      private static final java.util.regex.Pattern KEY =
         java.util.regex.Pattern.compile("&\\[([^\\]]*)\\]");

      /**
       * Get the rank of each member (by value index) from the member keys.
       * @return the ranks, or null if a member has no key.
       */
      private static int[] rank(ColumnMetaData meta) {
         List<Object> values = meta.getValues();
         List<java.math.BigDecimal[]> keys = new ArrayList<>();

         for(Object val : values) {
            if(!(val instanceof MemberObject) || ((MemberObject) val).getUName() == null) {
               return null;
            }

            String uname = ((MemberObject) val).getUName();
            int pos = uname.indexOf(".&[");

            if(pos < 0) {
               return null;
            }

            java.util.regex.Matcher m = KEY.matcher(uname.substring(pos));
            List<java.math.BigDecimal> parts = new ArrayList<>();

            while(m.find()) {
               try {
                  parts.add(new java.math.BigDecimal(m.group(1)));
               }
               catch(NumberFormatException ex) {
                  LOG.debug("Non-numeric member key, range not applied: {}", uname);
                  return null;
               }
            }

            if(parts.isEmpty()) {
               return null;
            }

            keys.add(parts.toArray(new java.math.BigDecimal[0]));
         }

         Integer[] order = new Integer[values.size()];

         for(int i = 0; i < order.length; i++) {
            order[i] = i;
         }

         Arrays.sort(order, (x, y) -> compareKeys(keys.get(x), keys.get(y)));
         int[] ranks = new int[order.length];

         for(int i = 0; i < order.length; i++) {
            ranks[order[i]] = i;
         }

         return ranks;
      }

      private static int compareKeys(java.math.BigDecimal[] a, java.math.BigDecimal[] b) {
         for(int i = 0; i < Math.min(a.length, b.length); i++) {
            int c = a[i].compareTo(b[i]);

            if(c != 0) {
               return c;
            }
         }

         return Integer.compare(a.length, b.length);
      }

      private static int indexOf(ColumnMetaData meta, Object bound) {
         if(bound == null) {
            return -1;
         }

         String str = bound.toString();
         List<Object> values = meta.getValues();

         for(int i = 0; i < values.size(); i++) {
            if(values.get(i) instanceof MemberObject) {
               MemberObject mobj = (MemberObject) values.get(i);

               if(str.equals(mobj.getUName()) || str.equals(mobj.getCaption()) ||
                  str.equals(mobj.toView()))
               {
                  return i;
               }
            }
         }

         for(int i = 0; i < values.size(); i++) {
            if(values.get(i) instanceof MemberObject &&
               XMLAUtil.isIdentity(str, (MemberObject) values.get(i)))
            {
               return i;
            }
         }

         return -1;
      }

      boolean evaluate(int[] tuple) {
         int[] vals = new int[metas.length];

         for(int i = 0; i < vals.length; i++) {
            vals[i] = ranks[i][tuple[metas[i].getIndex()]];
         }

         int cmin = compare(vals, mins);
         int cmax = compare(vals, maxes);
         return (cmin > 0 || cmin == 0 && lowerInclusive) &&
            (cmax < 0 || cmax == 0 && upperInclusive);
      }

      private static int compare(int[] a, int[] b) {
         for(int i = 0; i < a.length; i++) {
            if(a[i] != b[i]) {
               return a[i] < b[i] ? -1 : 1;
            }
         }

         return 0;
      }

      private String id;
      private ColumnMetaData[] metas;
      private int[] mins;
      private int[] maxes;
      private int[][] ranks;
      private boolean lowerInclusive;
      private boolean upperInclusive;
   }

   @Serial
   private void readObject(ObjectInputStream in) throws ClassNotFoundException, IOException {
      in.defaultReadObject();
      lock = new ReentrantReadWriteLock();
   }

   /**
    * The selected paths of a tree folded by case, to check a row as the condition that filters
    * the table does (83879). The strings are folded character by character, so the blanks of
    * ' abc' and 'abc ' are kept, and a custom sree.collator is not applied.
    */
   private static final class FoldedPaths {
      FoldedPaths(Set<Object> paths) {
         for(Object obj : paths) {
            String path = fold(String.valueOf(obj));
            this.paths.add(path);

            // the marker (folded like the path) of the selected children of a parent. The parents that differ only by
            // case are counted apart, as the child selection of one of them does not restrict
            // the children of the others.
            if(path.endsWith(MARKER)) {
               markers.merge(path.substring(0, path.length() - MARKER.length()), 1, Integer::sum);
            }
            else {
               nodes.merge(path, 1, Integer::sum);
            }
         }
      }

      /**
       * Check the path check of a level for a row.
       * @param cols the columns of the path up to the level.
       */
      boolean accept(RowTuple row, ColumnMetaData[] cols) {
         ColumnMetaData[] parentCols = Arrays.copyOf(cols, cols.length - 1);
         // the marker key is the raw parent path, as stored by the tree selection
         Integer mcnt = markers.get(row.getPath(parentCols, false, this));

         if(mcnt == null || paths.contains(row.getPath(cols, false, this))) {
            return true;
         }

         // a parent that has no child selected accepts all its children
         return mcnt < nodes.getOrDefault(row.getPath(parentCols, false, this), 0);
      }

      /**
       * Get the folded data string of a value of a column.
       */
      String getString(ColumnMetaData col, int vidx) {
         String[] strs = cache.get(col);

         if(strs == null || vidx >= strs.length) {
            strs = new String[Math.max(col.getValues().size(), vidx + 1)];
            cache.put(col, strs);
         }

         String str = strs[vidx];

         if(str == null) {
            str = fold(Tool.getDataString(col.getValue(vidx), true, true));
            strs[vidx] = str;
         }

         return str;
      }

      /**
       * Fold a string as CoreTool.compare does for the case insensitive rule.
       */
      private static String fold(String str) {
         StringBuilder buf = null;

         for(int i = 0; i < str.length(); i++) {
            char ch = str.charAt(i);
            char folded = Character.toLowerCase(Character.toUpperCase(ch));

            if(folded != ch && buf == null) {
               buf = new StringBuilder(str.length()).append(str, 0, i);
            }

            if(buf != null) {
               buf.append(folded);
            }
         }

         return buf == null ? str : buf.toString();
      }

      private static final String MARKER = fold("/CHILD_SELECTION_EXISTS");
      private final Set<String> paths = new HashSet<>();
      private final Map<String, Integer> markers = new HashMap<>();
      private final Map<String, Integer> nodes = new HashMap<>();
      private final Map<ColumnMetaData, String[]> cache = new HashMap<>();
   }

   /**
    * This class captures a distinct row.
    */
   private static final class RowTuple implements Serializable {
      // for serialization
      public RowTuple() {
      }

      /**
       * Create a tuple of specified length.
       */
      public RowTuple(int length, int mcnt) {
         tuple = new int[length];
         measures = (mcnt > 0) ? new Object[mcnt] : null;
      }

      /**
       * Set the value of a tuple element.
       */
      public final void set(int idx, int val) {
         tuple[idx] = val;
      }

      /**
       * Mark that the value of a tuple element was an empty string, not a null.
       */
      public final void setEmpty(int idx) {
         if(idx < 64) {
            emptyMask |= 1L << idx;
         }
      }

      /**
       * Set the measure value.
       */
      public final void setMeasure(int idx, Object val) {
         measures[idx] = val;
      }

      /**
       * Get the measure value.
       */
      public final Object getMeasure(int idx) {
         return measures[idx];
      }

      /**
       * Populate the row from the tuple values.
       */
      public void populateRow(int[] row, int[] idxmap) {
         for(int i = 0; i < idxmap.length; i++) {
            row[i] = tuple[idxmap[i]];
         }
      }

      /**
       * Check if the selection bitmap matches the row, and return the target
       * column value index.
       * @param bitmaps a bitmap marks the selected items for each column.
       * @param pathselection tree path selection.
       * @param foldedPaths the tree path selection folded by case, or null to compare the
       * exact strings.
       * @param ranges the range conditions, one filter per range selection key.
       * @param tcols the target columns.
       * @return value indexes of target column, or null if the row doesn't
       * match.
       */
      public int[] find(BitSet[] bitmaps,
                        Map<ColumnMetaData[], Set<Object>> pathselection,
                        Map<ColumnMetaData[], FoldedPaths> foldedPaths,
                        RangeFilter[] ranges,
                        int[] tcols)
      {
         for(int i = 0; i < tuple.length; i++) {
            if(bitmaps[i] != null && !bitmaps[i].get(tuple[i])) {
               return null;
            }
         }

         // if tree selections are applied, make sure the full path is selected.
         for(ColumnMetaData[] cols : pathselection.keySet()) {
            Set<Object> paths = pathselection.get(cols);

            // Can start at level 2. Level 1 selection is taken care of by regular selection set
            // elsewhere.
            FoldedPaths folded = foldedPaths == null ? null : foldedPaths.get(cols);

            for(int i = 2; i <= cols.length; i++) {
               final ColumnMetaData[] subPathCols = Arrays.copyOfRange(cols, 0, i);
               if(folded != null) {
                  if(!folded.accept(this, subPathCols)) {
                     return null;
                  }

                  continue;
               }

               // the marker key is the raw parent path, as stored by the tree selection
               String dstr = getPath(Arrays.copyOf(subPathCols, i - 1), false) + "/CHILD_SELECTION_EXISTS";

               if(paths.contains(dstr) && !paths.contains(getPath(subPathCols, false))) {
                  return null;
               }
            }
         }

         // if range conditions are defined, make sure this row meets condition
         for(RangeFilter range : ranges) {
            if(!range.accept(tuple, emptyMask)) {
               return null;
            }
         }

         int[] vidx = new int[tcols.length];

         for(int i = 0; i < vidx.length; i++) {
            vidx[i] = tuple[tcols[i]];
         }

         return vidx;
      }

      private static String rangeId(Object cond) {
         return cond instanceof CubeRange ? ((CubeRange) cond).id : ((RangeCondition) cond).getId();
      }

      /**
       * Get the path of the specified columns.
       */
      private String getPath(ColumnMetaData[] cols, boolean encode) {
         return getPath(cols, encode, null);
      }

      /**
       * Get the path of the specified columns.
       * @param folded the folded strings of the values, or null to use the exact strings.
       */
      private String getPath(ColumnMetaData[] cols, boolean encode, FoldedPaths folded) {
         // a null item is spelled __null__ (CoreTool.FAKE_NULL), as the selection tree writes
         // it in the selected paths, so it matches that node and never a text value "null"
         StringBuilder buf = new StringBuilder();

         for(int i = 0; i < cols.length; i++) {
            if(i > 0) {
               buf.append("/");
            }

            int vidx = tuple[cols[i].getIndex()];
            String dataString = folded == null ?
               Tool.getDataString(cols[i].getValue(vidx), true, true) :
               folded.getString(cols[i], vidx);
            buf.append(encode ? Tool.byteEncode(dataString) : dataString);
         }

         return buf.toString();
      }

      @Override
      public boolean equals(Object obj) {
         try {
            RowTuple row = (RowTuple) obj;

            if(row.tuple.length == tuple.length) {
               for(int i = 0; i < tuple.length; i++) {
                  if(tuple[i] != row.tuple[i]) {
                     return false;
                  }
               }

               return true;
            }
         }
         catch(ClassCastException ex) {
         }

         return false;
      }

      public int hashCode() {
         int hash = 0;

         for(int elem : tuple) {
            hash = 31 * hash + elem + (elem >> 32);
         }

         return hash;
      }

      public String toString() {
         StringBuilder sb = new StringBuilder("Tuple");
         sb.append('[');

         for(int i = 0; i < tuple.length; i++) {
            if(i > 0) {
               sb.append(',');
            }

            sb.append(tuple[i]);
         }

         sb.append(']');

         return sb.toString();
      }

      private int[] tuple;
      private Object[] measures;
      // bit i is set if the value of column i was an empty string (kept as the null item)
      private long emptyMask;
   }

   // table lens for a single column
   class ColumnTable extends AbstractTableLens implements RowLimitableTable {
      public ColumnTable(String name, List<Object> values) {
         this.name = name;
         this.values = new ArrayList<>(values);
      }

      @Override
      public int getRowCount() {
         return values.size() + 1;
      }

      @Override
      public int getColCount() {
         return 1;
      }

      @Override
      public Object getObject(int r, int c) {
         if(r == 0) {
            return name;
         }

         return values.get(r - 1);
      }

      @Override
      public int getHeaderRowCount() {
         return 1;
      }

      @Override
      public TableDataDescriptor getDescriptor() {
         // override the function to make sure the descriptor is correct
         // for the mapped column table
         if(descriptor == null) {
            descriptor = new ColumnDescriptor(table.getDescriptor(),
                                              new String[] {name});
         }

         return descriptor;
      }

      public Comparator getComparator() {
         return comp;
      }

      public void setComparator(Comparator comp) {
         this.comp = comp;
      }

      public int getAppliedMaxRows() {
         return getAppliedMaxRow();
      }

      /**
       *  get original processed table
       */
      public XTable getTable() {
         return table;
      }

      private List<Object> values;
      private String name;
      private transient TableDataDescriptor descriptor;
      private Comparator comp;
   }

   // table lens for multiple columns
   public class ColumnsTable extends AbstractTableLens implements RowLimitableTable {
      public ColumnsTable(String[] columns) {
         this.columns = columns;
         idxmap = new int[columns.length];
         cmetas = new ColumnMetaData[columns.length];
         comps = new Comparator[columns.length];

         for(int i = 0; i < columns.length; i++) {
            if(isDisposed()) {
               return;
            }

            ColumnMetaData cmeta = colmap.get(columns[i]);

            if(cmeta == null) {
               String msg = Catalog.getCatalog().getString(
                  "common.report.composition.execution.missColumn", columns[i],
                  colmap.keySet().toString());
               CoreTool.addUserMessage(msg);
               throw new RuntimeException(msg);
            }

            idxmap[i] = cmeta.getIndex();
            cmetas[i] = (ColumnMetaData) cmeta.clone();
         }

         initRows();
      }

      /**
       * Collect the distinct value-index combinations of the columns, in the order of their
       * first tuple. The table is always wrapped in a DistinctTableLens, which sorts its rows;
       * feeding it one row per combination instead of every tuple gives the same output (the
       * stable distinct sort keeps the first row of each equal group) without sorting all
       * the tuples (bug #82540).
       */
      private void initRows() {
         int ncol = columns.length;
         int tcnt = tuples.size();
         int[] row = new int[ncol];
         int[] data = new int[ncol * 64];
         int[] slots = new int[128]; // distinct row number + 1, 0 is empty
         int cnt = 0;

         for(int r = 0, fidx = 0; r < tcnt; fidx++) {
            Object[] fragment = tuples.getFragment(fidx);

            for(int k = 0; k < fragment.length && r < tcnt; r++, k++) {
               ((RowTuple) fragment[k]).populateRow(row, idxmap);
               int mask = slots.length - 1;
               int pos = hashRow(row, 0, ncol) & mask;
               boolean found = false;

               while(slots[pos] != 0) {
                  if(Arrays.equals(data, (slots[pos] - 1) * ncol, slots[pos] * ncol,
                                   row, 0, ncol))
                  {
                     found = true;
                     break;
                  }

                  pos = (pos + 1) & mask;
               }

               if(found) {
                  continue;
               }

               if((cnt + 1) * ncol > data.length) {
                  data = Arrays.copyOf(data, data.length * 2);
               }

               System.arraycopy(row, 0, data, cnt * ncol, ncol);
               slots[pos] = ++cnt;

               // keep the load factor at most 1/2
               if(cnt * 2 > slots.length) {
                  slots = new int[slots.length * 2];
                  mask = slots.length - 1;

                  for(int i = 0; i < cnt; i++) {
                     int p = hashRow(data, i * ncol, ncol) & mask;

                     while(slots[p] != 0) {
                        p = (p + 1) & mask;
                     }

                     slots[p] = i + 1;
                  }
               }
            }
         }

         rows = Arrays.copyOf(data, cnt * ncol);
         rowCount = cnt;
      }

      private int hashRow(int[] arr, int from, int len) {
         int h = 1;

         for(int i = from; i < from + len; i++) {
            h = 31 * h + arr[i];
         }

         return it.unimi.dsi.fastutil.HashCommon.mix(h);
      }

      @Override
      public int getRowCount() {
         return rowCount + 1;
      }

      @Override
      public int getColCount() {
         return columns.length;
      }

      @Override
      public boolean isNull(int r, int c) {
         return getObject(r, c) == null;
      }

      @Override
      public synchronized Object getObject(int r, int c) {
         if(r == 0) {
            return columns[c];
         }

         return cmetas[c].getValue(rows[(r - 1) * columns.length + c]);
      }

      @Override
      public int getHeaderRowCount() {
         return 1;
      }

      @Override
      public TableDataDescriptor getDescriptor() {
         // override the function to make sure the descriptor is correct
         // for the mapped columns table
         if(descriptor == null) {
            descriptor = new ColumnDescriptor(table.getDescriptor(), columns);
         }

         return descriptor;
      }

      public Comparator getComparator(String column) {
         if(comps == null) {
            return null;
         }

         for(int i = 0; i < comps.length; i++) {
            if(Tool.equals(columns[i], column)) {
               return comps[i];
            }
         }

         return null;
      }

      public void setComparator(int i, Comparator comp) {
         if(i < 0 || i >= comps.length) {
            return;
         }

         comps[i] = comp;
      }

      public int getAppliedMaxRows() {
         return getAppliedMaxRow();
      }

      /**
       *  get original processed table
       */
      public XTable getTable() {
         return table;
      }

      private String[] columns;
      private Comparator[] comps;
      private ColumnMetaData[] cmetas;
      private int[] idxmap;
      // value indexes of the distinct rows, columns.length per row
      private int[] rows;
      private int rowCount;
      private transient TableDataDescriptor descriptor;
   }

   /**
    * A hash key for an array of integers.
    */
   private static class RowKey implements Serializable {
      public RowKey(int[] arr) {
         this.arr = arr;
      }

      public boolean equals(Object obj) {
         try {
            int[] arr2 = ((RowKey) obj).arr;

            if(arr.length != arr2.length) {
               return false;
            }

            for(int i = 0; i < arr.length; i++) {
               if(arr[i] != arr2[i]) {
                  return false;
               }
            }

            return true;
         }
         catch(Exception ex) {
            return false;
         }
      }

      public int hashCode() {
         int code = 0;

         for(int i = 0; i < arr.length; i++) {
            code += arr[i];
         }

         return code;
      }

      private int[] arr;
   }

   /**
    * Table data descriptor for ColumnTable and ColumnsTable.
    */
   private class ColumnDescriptor implements TableDataDescriptor {
      /**
       * Constructor, to create a data descriptor.
       * @param desc the table data descriptor for wrapper.
       * @param columns the column(s) table contained column names.
       */
      public ColumnDescriptor(TableDataDescriptor desc, String[] columns) {
         this.descriptor = desc;
         this.columns = columns;
      }

      @Override
      public TableDataPath getColDataPath(int col) {
         return descriptor.getColDataPath(getCol(col));
      }

      @Override
      public TableDataPath getRowDataPath(int row) {
         return descriptor.getRowDataPath(row);
      }

      @Override
      public TableDataPath getCellDataPath(int row, int col) {
         return descriptor.getCellDataPath(row, getCol(col));
      }

      @Override
      public boolean isColDataPath(int col, TableDataPath path) {
         return descriptor.isColDataPath(getCol(col), path);
      }

      @Override
      public boolean isRowDataPath(int row, TableDataPath path) {
         return descriptor.isRowDataPath(row, path);
      }

      @Override
      public boolean isCellDataPathType(int row, int col, TableDataPath path) {
         return descriptor.isCellDataPathType(row, getCol(col), path);
      }

      @Override
      public boolean isCellDataPath(int row, int col, TableDataPath path) {
         return descriptor.isCellDataPath(row, getCol(col), path);
      }

      @Override
      public int getRowLevel(int row) {
         return descriptor.getRowLevel(row);
      }

      @Override
      public int getType() {
         return descriptor.getType();
      }

      @Override
      public XMetaInfo getXMetaInfo(TableDataPath path) {
         return descriptor.getXMetaInfo(path);
      }

      @Override
      public List<TableDataPath> getXMetaInfoPaths() {
         return descriptor.getXMetaInfoPaths();
      }

      @Override
      public boolean containsFormat() {
         return descriptor.containsFormat();
      }

      @Override
      public boolean containsDrill() {
         return descriptor.containsDrill();
      }

      private int getCol(int col) {
         // here should not be null value
         return colIdxMap.get(columns[col]);
      }

      private TableDataDescriptor descriptor;
      private String[] columns;
   }

   private transient ReadWriteLock lock = new ReentrantReadWriteLock();
   private boolean caseInsensitiveSelection = false;
   private Hashtable<String, ColumnMetaData> colmap = new Hashtable<>();
   private XSwappableObjectList<RowTuple> tuples = new XSwappableObjectList<>(RowTuple.class);
   private XTable table; // original processed table, to get descriptor
   // column name -> table column index
   private Map<String,Integer> colIdxMap = new HashMap<>();
   // measure name -> measure index
   private Map<String,Integer> measureIdxMap = new HashMap<>();
   private Formula[] mformulas;
   private int appliedMaxRow = 0;

   private static final Logger LOG = LoggerFactory.getLogger(RealtimeTableMetaData.class);
}
