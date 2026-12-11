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
package inetsoft.graph.geometry;

import inetsoft.graph.GGraph;
import inetsoft.graph.aesthetic.VisualModel;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.visual.PointVO;
import inetsoft.graph.visual.VisualObject;

/**
 * A point geomtry captures the information about a point in a coordinate
 * space.
 *
 * @version 10.0
 * @author InetSoft Technology Corp
 */
public class PointGeometry extends ElementGeometry {
   /**
    * Create a point in a 2D coordinate.
    * @param elem the source graph element.
    * @param var the name of the variable column.
    * @param tidx the index of the tuple or the base index of tuples.
    * @param vmodel the visual aesthetic attributes.
    * @param tuple the tuple in logic space for this geometry.
    */
   public PointGeometry(GraphElement elem, GGraph graph, String var, int tidx,
                        VisualModel vmodel, double[] tuple)
   {
      super(elem, graph, var, tidx, vmodel);
      this.tuple = tuple;
   }

   /**
    * Create a visual object to visualize this element.
    * @param coord the coordinate the visual object is plotted on.
    * @return the new visual object.
    */
   @Override
   public VisualObject createVisual(Coordinate coord) {
      PointVO vo = new PointVO(this, coord);
      vo.setColIndex(cidx);
      vo.setSubRowIndex(subridx);
      vo.setRowIndex(ridx);

      return vo;
   }

   /**
    * Get the logical (scaled) values of the tuple of this geometry.
    * @return the logical values.
    */
   public double[] getTuple() {
      return tuple;
   }

   /**
    * Set row index.
    */
   public void setRowIndex(int ridx) {
      this.ridx = ridx;
   }

   /**
    * Get row index.
    */
   public int getRowIndex() {
      return ridx;
   }

   /**
    * Get the col index.
    */
   public int getColIndex() {
      return cidx;
   }

   /**
    * Set the col index.
    */
   public void setColIndex(int cidx) {
      this.cidx = (short) cidx;
   }

   /**
    * Set sub row index.
    */
   public void setSubRowIndex(int subridx) {
      this.subridx = subridx;
   }

   /**
    * Get sub row index.
    */
   public int getSubRowIndex() {
      return subridx;
   }

   /**
    * Get the id of the Gantt task the point is a milestone of (its Task ID, as matched by the
    * links), null when the chart has no links or the row has no id.
    */
   public String getTaskId() {
      return taskId;
   }

   /**
    * Set the id of the Gantt task the point is a milestone of.
    */
   public void setTaskId(String taskId) {
      this.taskId = taskId;
   }

   @Override
   public void clearTuple() {
      tuple = null;
   }

   private double[] tuple;
   private int ridx; // row index
   private int subridx; // sub row index
   private short cidx; // column index
   private String taskId;
}
