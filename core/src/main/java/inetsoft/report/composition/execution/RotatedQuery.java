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

import inetsoft.report.TableLens;
import inetsoft.report.composition.QueryTreeModel.QueryNode;
import inetsoft.report.lens.RotatedTableLens;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.jdbc.JDBCQuery;
import inetsoft.uql.jdbc.UniformSQL;
import inetsoft.uql.util.XUtil;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Rotated query executes a rotated table assembly.
 *
 * @version 8.0
 * @author InetSoft Technology Corp
 */
public class RotatedQuery extends AssetQuery {
   /**
    * Create an asset query.
    */
   public RotatedQuery(int mode, AssetQuerySandbox box, RotatedTableAssembly table,
                       boolean stable, boolean metadata, long ts)
      throws Exception
   {
      super(mode, box, stable, metadata);

      this.table = table;
      this.table.update();
      TableAssembly[] tables = table.getTableAssemblies(true);
      TableAssembly mirror = tables[0];
      this.query = AssetQuery.createAssetQuery(mirror, fixSubQueryMode(mode),
                                               box, true, ts, false, metadata);
      this.query.setSubQuery(true);
      this.query.plan = this.plan;
   }

   /**
    * Get the table assembly to be executed.
    * @return the table assembly.
    */
   @Override
   protected TableAssembly getTable() {
      return table;
   }

   /**
    * Get the post process base table.
    * @param vars the specified variable table.
    * @return the post process base table of the query.
    */
   @Override
   protected TableLens getPostBaseTableLens(VariableTable vars)
      throws Exception
   {
      repeated = null;
      query.setSubQuery(false);
      TableLens table = query.getTableLens(vars);

      // the source query failed in RUNTIME_MODE; its cause is already recorded
      if(table == null) {
         return null;
      }

      // clear the alert message
      // Tool.getUserMessage();
      table = AssetQuery.shuckOffFormat(table);
      RotatedTableLens rotated = new RotatedTableLens(table, 1);
      BitSet repeated = new BitSet();
      table = makeHeadersUnique(rotated, repeated);
      // the columns of repeated names, read by fixColumnSelection to keep the first
      // occurrences when the columns are limited
      this.repeated = repeated;
      this.repeatedColCount = table.getColCount();
      return table;
   }

   /**
    * Make the header names of the rotated table unique. The header names are the values of
    * the first column of the source, which may repeat. The column selection and the column
    * lookup are both keyed by name (the lookup case-insensitively), so repeated names would
    * drop or mix up columns. Only the repeated names are renamed, with the same rule as
    * {@link AssetUtil#fixAlias(ColumnSelection)} (A, A_1, A_2); other headers are untouched.
    * @param repeated set to the columns whose names are renamed repeats.
    */
   private static TableLens makeHeadersUnique(TableLens rotated, BitSet repeated) {
      if(!rotated.moreRows(0)) {
         return rotated;
      }

      int count = rotated.getColCount();
      ColumnSelection names = new ColumnSelection();

      for(int i = 0; i < count; i++) {
         String header = AssetUtil.format(XUtil.getHeader(rotated, i));
         names.addAttribute(new ColumnRef(new AttributeRef(header)), false);
      }

      AssetTableLens result = null;

      AssetUtil.fixAlias(names);

      for(int i = 0; i < count; i++) {
         String alias = ((ColumnRef) names.getAttribute(i)).getAlias();

         if(alias != null) {
            repeated.set(i);

            if(result == null) {
               result = new AssetTableLens(rotated);
            }

            result.setObject(0, i, alias);
         }
      }

      return result == null ? rotated : result;
   }

   /**
    * Fixed the column selection if necessary.
    */
   @Override
   protected void fixColumnSelection(TableLens table, VariableTable vars) {
      // If it is a rotated table and it contains aggregate
      // We should use the rotated table but not the aggregate table to fix
      // the column selection, otherwise, columns will be lost.
      AggregateInfo ainfo = getTable().getAggregateInfo();

      if(ainfo != null && !ainfo.isEmpty()) {
         try {
            table = getPostBaseTableLens(vars);
         }
         catch(Exception e) {
            LOG.debug("Failed to get post base lens", e);
            return;
         }
      }

      // the full rotated table (a fresh execution or the aggregate re-run above) comes with the
      // repeated columns of its execution. on a cache hit the table is the cached result,
      // which holds at most the selected columns and so is never limited again. the columns
      // are cleared here so a later cache hit of this query does not take them as its own
      BitSet repeated = this.repeated;
      boolean full = repeated != null && table.getColCount() == repeatedColCount;
      this.repeated = null;

      ColumnSelection columns = getTable().getColumnSelection();
      ColumnSelection ncolumns = new ColumnSelection();
      boolean fnull = false;
      boolean limited = false;
      List<ColumnRef> staleColumns = new ArrayList<>();

      // fix column selection
      if(table.moreRows(0)) {
         List<Integer> indexes = new ArrayList<>();

         for(int i = 0; i < table.getColCount(); i++) {
            if(table.getObject(0, i) == null) {
               if(fnull) {
                  continue;
               }
               else  {
                  fnull = true;
               }
            }

            indexes.add(i);
         }

         // limit the number of columns so we don't get a table with thousands of columns.
         // the first occurrence of every name comes first, in the order of the source rows,
         // then the repeated names (A_1, A_2), so a name that first appears in a later row
         // keeps its column (81193)
         if(indexes.size() > MAX_COLUMNS) {
            limited = true;

            if(full) {
               List<Integer> ordered = new ArrayList<>(indexes.size());
               indexes.stream().filter(i -> !repeated.get(i)).forEach(ordered::add);
               indexes.stream().filter(repeated::get).forEach(ordered::add);
               indexes = ordered;
            }

            indexes = indexes.subList(0, MAX_COLUMNS);
         }

         for(int i : indexes) {
            String header = AssetUtil.format(XUtil.getHeader(table, i));
            DataRef ocolumn = columns.getAttribute(header);

            // keep alias column, avoid creating columnref use alias as attribute which may cause
            // alias column be removed when validate columnselection.
            boolean stale = ocolumn instanceof ColumnRef &&
               Tool.equals(header, ((ColumnRef) ocolumn).getAlias()) &&
               pointsToOtherColumn(table, ((ColumnRef) ocolumn).getAttribute(), i);

            if(stale) {
               // saved by code that did not make the header names unique, replace it with a
               // column of the unique header that keeps its visibility
               staleColumns.add((ColumnRef) ocolumn);
            }

            if(ocolumn instanceof ColumnRef && !stale &&
               Tool.equals(header, ((ColumnRef) ocolumn).getAlias()))
            {
               ncolumns.addAttribute(((ColumnRef) ocolumn).clone());
            }
            else {
               AttributeRef attr = new AttributeRef(header);
               ColumnRef column = new ColumnRef(attr);
               String dtype = Tool.getDataType(table.getColType(i));
               column.setDataType(dtype);

               if(stale) {
                  column.setVisible(((ColumnRef) ocolumn).isVisible());
               }

               ncolumns.addAttribute(column);
            }
         }

         AssetUtil.fixAlias(ncolumns);
      }

      for(ColumnRef stale : staleColumns) {
         int idx = columns.indexOfAttribute(stale);

         if(idx >= 0) {
            ColumnRef column = new ColumnRef(new AttributeRef(stale.getAlias()));
            column.setDataType(stale.getDataType());
            column.setVisible(stale.isVisible());
            columns.setAttribute(idx, column);
         }
      }

      for(int i = 0; i < columns.getAttributeCount(); i++) {
         ColumnRef col = (ColumnRef) columns.getAttribute(i);

         if(!col.isVisible() && !ncolumns.containsAttribute(col)) {
            ncolumns.addAttribute(col);
         }
      }

      validateColumnSelection(ncolumns, columns, true, true, false, true);
      ColumnSelection selection = getTable().getColumnSelection();

      // the cut is only known from the full table. it is kept with the column selection so
      // that a cache hit, which only sees the limited result, shows the message too
      if(full) {
         selection.setProperty(COLUMN_LIMITED, limited ? "true" : null);
      }
      else {
         limited = limited || "true".equals(selection.getProperty(COLUMN_LIMITED));
      }

      if(limited) {
         Tool.addUserMessage(Catalog.getCatalog().getString("common.limited.column", MAX_COLUMNS));
      }

      getTable().setColumnSelection(selection);
   }

   /**
    * Check if the name resolves, case-insensitively and first column wins as the column lookup
    * does, to a column of the table other than the specified one. A column selection saved
    * before duplicate header names were made unique holds such a reference (attribute "a",
    * alias "a_1" for the headers A, a), which would map the alias onto the wrong column.
    */
   private static boolean pointsToOtherColumn(TableLens table, String name, int col) {
      for(int i = 0; i < table.getColCount(); i++) {
         if(name.equalsIgnoreCase(AssetUtil.format(XUtil.getHeader(table, i)))) {
            return i != col;
         }
      }

      return false;
   }

   /**
    * Merge from clause.
    * @return <tt>true</tt> if fully merged, <tt>false</tt> otherwise.
    */
   @Override
   protected boolean mergeFrom(VariableTable vars) {
      // do nothing
      return true;
   }

   /**
    * If the merged columns are in a subquery, return the name
    * of the subquery (e.g. select col1 from (select ...) sub1).
    */
   @Override
   protected String getMergedTableName(ColumnRef column) {
      return null;
   }

   /**
    * Get the default column selection.
    * @return the default column selection.
    */
   @Override
   protected ColumnSelection getDefaultColumnSelection0() {
      return new NullColumnSelection();
   }

   /**
    * Check if the source is mergeable.
    * @return <tt>true</tt> if mergeable, <tt>false</tt> otherwise.
    */
   @Override
   protected boolean isSourceMergeable() {
      return false;
   }

   /**
    * Get the string representation of an attribute column.
    * @param column the specified attribute column.
    * @return the string representation of the attribute column.
    */
   @Override
   protected String getAttributeColumn(AttributeRef column) {
      return null;
   }

   /**
    * Get the alias of a column.
    * @param attr the specified column.
    * @return the alias of the column, <tt>null</tt> if not exists.
    */
   @Override
   protected String getAlias(ColumnRef attr) {
      return null;
   }

   /**
    * Get the target jdbc query to merge into.
    * @return the target jdbc query to merge into.
    */
   @Override
   public JDBCQuery getQuery0() {
      return null;
   }

   /**
    * Get the target sql to merge into.
    * @return the target sql to merge into.
    */
   @Override
   protected UniformSQL getUniformSQL() {
      return null;
   }

   /**
    * Set the query level.
    * @param level the specified query level.
    */
   @Override
   public void setLevel(int level) {
      super.setLevel(level);
      query.setLevel(level + 1);
   }

   /**
    * Get a text description of how the query will be executed.
    * @return the text description.
    */
   @Override
   public QueryNode getQueryPlan() throws Exception {
      QueryNode plan = super.getQueryPlan();
      StringBuilder buffer = new StringBuilder();
      String desc = catalog.getString("common.rotateMerge");
      String parameters = getVariablesString(null);
      buffer.append(parameters);
      buffer.append(desc);
      QueryNode qnode = (plan != null) ? plan : getQueryNode(buffer.toString());

      if(plan == null) {
         qnode.setParameters(parameters);
         qnode.setNotes(List.of(desc));
      }

      qnode.setRelation("Rotate");
      qnode.addNode(query.getQueryPlan());

      return qnode;
   }

   /**
    * Set the plan flag.
    * @param plan <tt>true</tt> if for plan only, <tt>false</tt> otherwise.
    */
   @Override
   public void setPlan(boolean plan) {
      super.setPlan(plan);
      query.setPlan(plan);
   }

   /**
    * Get the number of child queries.
    */
   @Override
   public int getChildCount() {
      return 1;
   }

   /**
    * Get the specified child query.
    */
   @Override
   public AssetQuery getChild(int idx) {
      return query;
   }

   /**
    * Get the catalog.
    * @return the catalog part in sql statement if any.
    */
   @Override
   public String getCatalog() {
      return query.getCatalog();
   }

   /**
    * Get query icon.
    */
   @Override
   protected String getIconPath() {
      return "/inetsoft/report/gui/composition/images/rotate.png";
   }

   /**
    * The maximum number of columns of the column selection of a rotated table.
    */
   private static final int MAX_COLUMNS = 250;
   /**
    * The column selection property that marks a column selection limited to MAX_COLUMNS.
    */
   private static final String COLUMN_LIMITED = "rotatedColumnLimited";

   private RotatedTableAssembly table;
   private AssetQuery query; // base query
   // the columns of repeated names of the last full rotated table and its column count
   private BitSet repeated;
   private int repeatedColCount;
   private static final Logger LOG =
      LoggerFactory.getLogger(RotatedQuery.class);
}
