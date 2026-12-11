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

package inetsoft.report.composition.graph;

import inetsoft.graph.EGraph;
import inetsoft.graph.data.AbstractDataSet;
import inetsoft.graph.data.AbstractDataSetFilter;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.element.GanttLink;
import inetsoft.graph.element.GanttLinkParser;
import inetsoft.graph.element.GanttLinkSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.element.LinkElement;
import inetsoft.uql.viewsheet.graph.ChartRef;
import inetsoft.uql.viewsheet.graph.GanttChartInfo;

import java.util.*;

/**
 * A Gantt data set joined to its links (a row per link) shown as the chart draws it: one row per
 * task. The Predecessor cell holds the task's links as a packed list (<code>T04SS+2,T07FF</code>,
 * see {@link GanttLinkParser#pack}), and the Link Type and Lag cells, which the list folds in, are
 * empty. A task is told apart as the segment selector tells it: by every column but the link
 * columns and the milestone's own, and the first row of it supplies the other cells.
 */
public final class GanttTaskRowsDataSet extends AbstractDataSetFilter {
   /**
    * The data set to show for a Gantt: one row per task when the Task ID and the Predecessor
    * are both bound, the data set itself otherwise.
    * @param data the Gantt's data set, with the wrappers of the chart taken off.
    * @param info the chart's Gantt info, may be null.
    * @param graph the chart's graph, whose bar element's segment selector knows the columns the
    *              rows of one bar may differ in. May be null.
    */
   public static DataSet create(DataSet data, GanttChartInfo info, EGraph graph) {
      if(info == null || info.getRTTaskIdField() == null ||
         info.getRTPredecessorField() == null)
      {
         return data;
      }

      String task = GraphUtil.getName(info.getRTTaskIdField());
      String predecessor = GraphUtil.getName(info.getRTPredecessorField());

      if(data.indexOfHeader(task) < 0 || data.indexOfHeader(predecessor) < 0) {
         return data;
      }

      // the columns the bars' own selector lets the rows of one bar differ in: the milestone's
      // and its Shape, Size, Text and Color, the baseline when not bound, and the link columns
      Set<String> ignored = new HashSet<>();

      for(int i = 0; graph != null && i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof IntervalElement &&
            graph.getElement(i).getGraphDataSelector() instanceof GanttSegmentSelector selector)
         {
            ignored.addAll(selector.getIgnoredColumns());
         }
      }

      ChartRef milestone = info.getRTMilestoneField();

      if(milestone != null) {
         ignored.add(GraphUtil.getName(milestone));
      }

      return new GanttTaskRowsDataSet(data, task, predecessor, name(info.getRTLinkTypeField()),
                                      name(info.getRTLagField()), ignored);
   }

   /**
    * @param base        the joined data set.
    * @param taskVar     the Task ID column.
    * @param predecessorVar the Predecessor column.
    * @param linkTypeVar the Link Type column, null if unbound.
    * @param lagVar      the Lag column, null if unbound.
    * @param ignored     the columns, besides the link columns, that rows of one task may differ
    *                    in.
    */
   GanttTaskRowsDataSet(DataSet base, String taskVar, String predecessorVar, String linkTypeVar,
                        String lagVar, Set<String> ignored)
   {
      super(base);

      this.predecessor = base.indexOfHeader(predecessorVar);
      this.linkType = linkTypeVar == null ? -1 : base.indexOfHeader(linkTypeVar);
      this.lag = lagVar == null ? -1 : base.indexOfHeader(lagVar);

      int taskCol = base.indexOfHeader(taskVar);
      List<Integer> keyCols = new ArrayList<>();

      for(int c = 0; c < base.getColCount(); c++) {
         String header = base.getHeader(c);

         if(c != predecessor && c != linkType && c != lag &&
            (ignored == null || !ignored.contains(header)))
         {
            keyCols.add(c);
         }
      }

      // every task id, so a token that is an id is read as the id, as the chart reads it
      Set<String> ids = new HashSet<>();

      for(int r = 0; r < base.getRowCount(); r++) {
         String id = GanttLinkParser.idKey(base.getData(taskCol, r));

         if(id != null) {
            ids.add(id);
         }
      }

      Map<List<Object>, Integer> tasks = new HashMap<>();
      List<GanttLinkSet> linkLists = new ArrayList<>();

      for(int r = 0; r < base.getRowCount(); r++) {
         List<Object> key = new ArrayList<>();

         for(int c : keyCols) {
            key.add(base.getData(c, r));
         }

         Integer index = tasks.get(key);

         if(index == null) {
            index = rows.size();
            tasks.put(key, index);
            rows.add(r);
            linkLists.add(new GanttLinkSet());
         }

         // a self link or a repeat of a link is dropped, as the chart drops it
         for(GanttLink link : GanttLinkParser.parse(
            base.getData(taskCol, r), base.getData(predecessor, r),
            linkType < 0 ? null : base.getData(linkType, r),
            lag < 0 ? null : base.getData(lag, r), ids))
         {
            linkLists.get(index).add(LinkElement.matchNumericId(link, ids));
         }
      }

      for(GanttLinkSet links : linkLists) {
         packed.add(GanttLinkParser.pack(links.links()));
      }
   }

   private static String name(ChartRef ref) {
      return ref == null ? null : GraphUtil.getName(ref);
   }

   @Override
   public int getBaseRow(int r) {
      return rows.get(r);
   }

   @Override
   protected Object getData0(int col, int row) {
      if(col == predecessor) {
         return packed.get(row);
      }

      if(col == linkType || col == lag) {
         return null;
      }

      return getDataSet().getData(col, rows.get(row));
   }

   @Override
   protected int getRowCount0() {
      return rows.size();
   }

   @Override
   protected int getRowCountUnprojected0() {
      return rows.size();
   }

   @Override
   protected int getColCount0() {
      return getDataSet().getColCount();
   }

   @Override
   protected int indexOfHeader0(String col, boolean all) {
      DataSet base = getDataSet();
      return base instanceof AbstractDataSet ? base.indexOfHeader(col, all)
         : base.indexOfHeader(col);
   }

   @Override
   protected String getHeader0(int col) {
      return getDataSet().getHeader(col);
   }

   @Override
   protected Class getType0(String col) {
      return getDataSet().indexOfHeader(col) == predecessor ? String.class
         : getDataSet().getType(col);
   }

   @Override
   protected boolean isMeasure0(String col) {
      return getDataSet().isMeasure(col);
   }

   private final int predecessor;
   private final int linkType;
   private final int lag;
   // the base row of the first row of each task, and the task's packed Predecessor cell
   private final List<Integer> rows = new ArrayList<>();
   private final List<String> packed = new ArrayList<>();
}
