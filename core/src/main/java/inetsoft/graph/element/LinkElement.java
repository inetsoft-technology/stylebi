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
package inetsoft.graph.element;

import com.inetsoft.build.tern.TernClass;
import com.inetsoft.build.tern.TernMethod;
import inetsoft.graph.GGraph;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.geometry.LinkGeometry;

import java.awt.*;
import java.util.List;
import java.util.*;

/**
 * The dependency arrows of a modern Gantt: one arrow per link between two tasks, from the
 * predecessor's bar to the successor's bar. The links are read from every row of the data (a
 * task joined to its links has a row per link), and each arrow is drawn between the bars the
 * chart draws for its two tasks, found by their task id after layout (see
 * {@link inetsoft.graph.visual.LinkVO}). A link one of whose tasks has no bar draws nothing.
 * <p>
 * The element has no vars and takes no part in the scales; its dims are the bar element's, so
 * in a facet it makes its geometries in the cells the bars are made in, from each cell's rows.
 * A link between two cells is made in the successor's cell (its row is there), but its
 * predecessor's bar is in another cell's graph: it has empty bounds and draws nothing.
 *
 * @author InetSoft Technology Corp
 */
@TernClass
public final class LinkElement extends GraphElement {
   /**
    * Create the link element of a Gantt.
    * @param taskVar the column of each row's task id (Task ID).
    * @param predecessorVar the column of each row's predecessors (Predecessor): a task id or a
    *                       list of link tokens, see {@link GanttLinkParser}.
    * @param linkTypeVar the column of each row's link type (Link Type), null for none.
    * @param lagVar the column of each row's lag in days (Lag), null for none.
    */
   public LinkElement(String taskVar, String predecessorVar, String linkTypeVar, String lagVar) {
      this.taskVar = taskVar;
      this.predecessorVar = predecessorVar;
      this.linkTypeVar = linkTypeVar;
      this.lagVar = lagVar;
      // the arrows never resize the plot, and never move to make room
      setInPlot(false);
      setCollisionModifier(MOVE_NONE);
   }

   /**
    * Get the column of each row's task id.
    */
   public String getTaskVar() {
      return taskVar;
   }

   /**
    * Get the column of each row's predecessors.
    */
   public String getPredecessorVar() {
      return predecessorVar;
   }

   /**
    * Get the column of each row's link type, null for none.
    */
   public String getLinkTypeVar() {
      return linkTypeVar;
   }

   /**
    * Get the column of each row's lag, null for none.
    */
   public String getLagVar() {
      return lagVar;
   }

   /**
    * Set the color the arrows are drawn in.
    */
   public void setLinkColor(Color color) {
      this.linkColor = color == null ? DEFAULT_COLOR : color;
   }

   /**
    * Get the color the arrows are drawn in.
    */
   public Color getLinkColor() {
      return linkColor;
   }

   /**
    * Set the Gantt critical path view: each link on the critical path is drawn bold in the
    * critical color, above the other arrows, which are drawn as they are. The path is computed
    * from the rows of each facet cell, see {@link GanttCriticalPathRows#compute}.
    * @param cols the columns of the tasks and their links, with the Start and End columns the
    *             bars plot; null turns the view off.
    * @param critical the color of a critical link.
    */
   @TernMethod
   public void setCriticalPath(GanttCriticalPathRows.Columns cols, Color critical) {
      this.criticalColumns = cols;
      this.criticalColor = critical == null ? DEFAULT_CRITICAL : critical;
   }

   /**
    * Get the columns of the Gantt critical path view, null when the view is off.
    */
   @TernMethod
   public GanttCriticalPathRows.Columns getCriticalColumns() {
      return criticalColumns;
   }

   /**
    * Get the color a link on the Gantt critical path is drawn in.
    */
   @TernMethod
   public Color getCriticalColor() {
      return criticalColor;
   }

   /**
    * Create a geometry for each link of the rows. Every row is read (the element has no row
    * selector): the rows of a task that differ only in the link are each a link.
    * @hidden
    * @param data the rows of the graph, or of a facet cell.
    * @param graph the containing graph.
    */
   @Override
   public void createGeometry(DataSet data, GGraph graph) {
      // the task's name is its lane's label, the innermost dimension
      String nameVar = getDimCount() > 0 ? getDim(getDimCount() - 1) : null;
      boolean nameCol = nameVar != null && data.indexOfHeader(nameVar) >= 0;
      GanttCriticalPathRows.Links read = GanttCriticalPathRows.readRowLinks(
         data, new GanttCriticalPathRows.Columns(
            taskVar, predecessorVar, linkTypeVar, lagVar, null, null));
      // the first row of each task, for its name
      Map<String, Integer> taskRows = read.taskRows();
      // the critical path of the rows (of a facet cell, in a facet), once per call. empty when
      // the view is off, and when the links have a cycle: the arrows are then drawn as they are
      GanttCriticalPath.Result critical = criticalColumns == null ? GanttCriticalPath.Result.EMPTY
         : GanttCriticalPathRows.compute(data, criticalColumns);

      for(GanttCriticalPathRows.RowLink rowLink : read.links()) {
         GanttLink link = rowLink.link();
         int r = rowLink.row();
         LinkGeometry gobj = new LinkGeometry(
            this, graph, link,
            getTaskName(data, nameCol ? nameVar : null, taskRows, link.predecessor()),
            getTaskName(data, nameCol ? nameVar : null, taskRows, link.successor()));

         gobj.setSubRowIndex(r);
         gobj.setRowIndex(getRootRowIndex(data, r));
         gobj.setLinkIndex(rowLink.linkIndex());

         if(!critical.isEmpty()) {
            // the link's total slack: the working days the predecessor could slip along the
            // link, its own slack plus its successor's, 0 only on the critical path
            Integer slack = critical.linkSlack().get(link);
            Integer next = critical.taskSlack().get(link.successor());
            gobj.setCritical(critical.criticalLinks().contains(link));
            gobj.setSlackDays(slack == null || next == null ? -1 : slack + next);
         }

         graph.addGeometry(gobj);
      }
   }

   /**
    * Match a predecessor written as the text of a number to a task id: a Task ID 1 is the
    * number's integral text "1", and the predecessor "1.0" (a number column read as text, or
    * typed that way) is the same task. An id that is a task's own text is kept as is.
    */
   public static GanttLink matchNumericId(GanttLink link, Set<String> ids) {
      String id = link.predecessor();

      // only a plain decimal: not Java's number forms (2d, 1e3, Infinity)
      if(ids.contains(id) || !PLAIN_DECIMAL.matcher(id).matches()) {
         return link;
      }

      try {
         String key = GanttLinkParser.idKey(Double.parseDouble(id));

         if(key != null && ids.contains(key)) {
            return new GanttLink(key, link.successor(), link.type(), link.lag());
         }
      }
      catch(NumberFormatException ex) {
         // not a number
      }

      return link;
   }

   /**
    * Get the name of a task: its lane's label, else its id.
    */
   private static String getTaskName(DataSet data, String nameVar, Map<String, Integer> taskRows,
                                     String id)
   {
      Integer row = taskRows.get(id);
      Object name = nameVar != null && row != null ? data.getData(nameVar, row) : null;
      return name != null ? name.toString() : id;
   }

   @Override
   public boolean equalsContent(Object obj) {
      if(!super.equalsContent(obj) || !(obj instanceof LinkElement elem)) {
         return false;
      }

      return Objects.equals(taskVar, elem.taskVar) &&
         Objects.equals(predecessorVar, elem.predecessorVar) &&
         Objects.equals(linkTypeVar, elem.linkTypeVar) && Objects.equals(lagVar, elem.lagVar) &&
         Objects.equals(linkColor, elem.linkColor) &&
         Objects.equals(criticalColumns, elem.criticalColumns) &&
         Objects.equals(criticalColor, elem.criticalColor);
   }

   // the light theme's link color
   private static final Color DEFAULT_COLOR = new Color(0x5D6879);
   // the light theme's critical link color
   private static final Color DEFAULT_CRITICAL = new Color(0xE5383B);
   // a number written as plain decimal text, e.g. 1, 1.0, -2
   private static final java.util.regex.Pattern PLAIN_DECIMAL =
      java.util.regex.Pattern.compile("[-+]?\\d+(\\.\\d+)?");

   private final String taskVar;
   private final String predecessorVar;
   private final String linkTypeVar;
   private final String lagVar;
   private Color linkColor = DEFAULT_COLOR;
   // the columns of the critical path view, null when it is off, and its color
   private GanttCriticalPathRows.Columns criticalColumns;
   private Color criticalColor = DEFAULT_CRITICAL;
   private static final long serialVersionUID = 1L;
}
