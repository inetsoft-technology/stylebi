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
package inetsoft.graph.geometry;

import inetsoft.graph.GGraph;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.element.GanttLink;
import inetsoft.graph.element.LinkElement;
import inetsoft.graph.visual.LinkVO;
import inetsoft.graph.visual.VisualObject;

/**
 * The geometry of one Gantt link: the link and the names of its two tasks. It has no position
 * of its own: its visual object is drawn between the bars of the two tasks after layout.
 *
 * @author InetSoft Technology Corp
 */
public final class LinkGeometry extends ElementGeometry {
   /**
    * Create the geometry of a link.
    * @param elem the link element.
    * @param link the link.
    * @param predecessorName the name of the predecessor task.
    * @param taskName the name of the successor task.
    */
   public LinkGeometry(LinkElement elem, GGraph graph, GanttLink link, String predecessorName,
                       String taskName)
   {
      // no tuple and no aesthetics: the arrow's color is the element's
      super(elem, graph, elem.getTaskVar(), -1, null);
      this.link = link;
      this.predecessorName = predecessorName;
      this.taskName = taskName;
   }

   /**
    * Create the visual object of the link.
    */
   @Override
   public VisualObject createVisual(Coordinate coord) {
      LinkVO vo = new LinkVO(this);
      vo.setSubRowIndex(subridx);
      vo.setRowIndex(ridx);
      return vo;
   }

   /**
    * Get the link.
    */
   public GanttLink getLink() {
      return link;
   }

   /**
    * Get the name of the predecessor task: its lane's label, else its id.
    */
   public String getPredecessorName() {
      return predecessorName;
   }

   /**
    * Get the name of the successor task (the task of the link's row): its lane's label, else
    * its id.
    */
   public String getTaskName() {
      return taskName;
   }

   /**
    * Set the index of the row the link is read from, in the root data set.
    */
   public void setRowIndex(int ridx) {
      this.ridx = ridx;
   }

   /**
    * Set the index of the row the link is read from, in the data set of the graph.
    */
   public void setSubRowIndex(int subridx) {
      this.subridx = subridx;
   }

   /**
    * Get the position of the link among the links drawn from its row (a row may list several
    * predecessors), from 0.
    */
   public int getLinkIndex() {
      return linkIndex;
   }

   /**
    * Set the position of the link among the links drawn from its row.
    */
   public void setLinkIndex(int linkIndex) {
      this.linkIndex = linkIndex;
   }

   /**
    * Check if the link is on the Gantt critical path (drawn bold in the critical color).
    */
   public boolean isCritical() {
      return critical;
   }

   /**
    * Set if the link is on the Gantt critical path.
    */
   public void setCritical(boolean critical) {
      this.critical = critical;
   }

   /**
    * Get the total slack of the link in working days (its own slack plus its successor's: the
    * days the predecessor could slip along it), -1 when the link is not in the critical path
    * network or the view is off.
    */
   public int getSlackDays() {
      return slackDays;
   }

   /**
    * Set the slack of the link in working days, -1 for none.
    */
   public void setSlackDays(int slackDays) {
      this.slackDays = slackDays;
   }

   private final GanttLink link;
   private final String predecessorName;
   private final String taskName;
   private int ridx;
   private int subridx;
   private int linkIndex;
   private boolean critical;
   private int slackDays = -1;
}
