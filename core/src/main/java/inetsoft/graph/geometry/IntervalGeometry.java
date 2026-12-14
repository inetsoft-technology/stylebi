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
import inetsoft.graph.coord.Rect25Coord;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.visual.*;

import java.awt.Color;

/**
 * An interval geomtry captures the information about a range in a coordinate
 * space.
 *
 * @version 10.0
 * @author InetSoft Technology Corp
 */
public class IntervalGeometry extends ElementGeometry {
   /**
    * Create an interval in a 1D coordinate.
    * @param elem the source graph element.
    * @param var the name of the variable column.
    * @param tidx the index of the tuple or the base index of tuples.
    * @param vmodel the visual aesthetic attributes.
    * @param tuple the tuple in logic space for this geometry.
    * @param interval the interval size in logic space.
    */
   public IntervalGeometry(GraphElement elem, GGraph graph, String var, int tidx,
                           VisualModel vmodel, double[] tuple, double interval)
   {
      super(elem, graph, var, tidx, vmodel);
      this.tuple = tuple;
      this.interval = interval;
   }

   /**
    * Create a visual object to visualize this element.
    * @param coord the coordinate the visual object is plotted on.
    * @return the new visual object.
    */
   @Override
   public VisualObject createVisual(Coordinate coord) {
      ElementVO vo;

      if(coord instanceof Rect25Coord) {
         vo = new Bar3DVO(this, coord);
      }
      else {
         vo = new BarVO(this, coord);
      }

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
    * Get the interval size.
    * @return the interval size.
    */
   public double getInterval() {
      return interval;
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

   @Override
   public void clearTuple() {
      tuple = null;
   }

   /**
    * Check if this is the outermost (farthest from baseline) segment in its stack.
    */
   public boolean isStackOutermost() {
      return stackOutermost;
   }

   /**
    * Set whether this is the outermost segment in its stack.
    */
   public void setStackOutermost(boolean stackOutermost) {
      this.stackOutermost = stackOutermost;
   }

   /**
    * Check if this is the innermost (closest to baseline) segment in its stack.
    */
   public boolean isStackInnermost() {
      return stackInnermost;
   }

   /**
    * Set whether this is the innermost segment in its stack.
    */
   public void setStackInnermost(boolean stackInnermost) {
      this.stackInnermost = stackInnermost;
   }

   /**
    * Get the total interval sum for all segments in this stack.
    */
   public double getTotalStackInterval() {
      return totalStackInterval;
   }

   /**
    * Set the total interval sum for all segments in this stack.
    */
   public void setTotalStackInterval(double totalStackInterval) {
      this.totalStackInterval = totalStackInterval;
   }

   /**
    * Get the cumulative interval from the innermost segment through this one (inclusive).
    */
   public double getCumulativeStackInterval() {
      return cumulativeStackInterval;
   }

   /**
    * Set the cumulative interval from the innermost segment through this one (inclusive).
    */
   public void setCumulativeStackInterval(double cumulativeStackInterval) {
      this.cumulativeStackInterval = cumulativeStackInterval;
   }

   /**
    * Get the share of the bar that is done, 0 to 1, from the Start end. NaN when the bar has
    * no progress (no Progress field, or a blank or non-numeric value): a plain bar.
    */
   public double getProgress() {
      return progress;
   }

   /**
    * Set the share of the bar that is done, 0 to 1, or NaN for none.
    */
   public void setProgress(double progress) {
      this.progress = progress;
   }

   /**
    * Get the earlier baseline date (a Gantt Baseline Start/End), mapped through the bar's own
    * interval scale. NaN when the bar has no baseline (either value missing).
    */
   public double getBaselineFrom() {
      return baselineFrom;
   }

   /**
    * Get the later baseline date, mapped through the bar's own interval scale, NaN for none.
    */
   public double getBaselineTo() {
      return baselineTo;
   }

   /**
    * Set the baseline extent, the two mapped dates in either order (stored as from <= to).
    * NaN in either clears the baseline.
    */
   public void setBaseline(double start, double end) {
      if(Double.isNaN(start) || Double.isNaN(end)) {
         baselineFrom = baselineTo = Double.NaN;
      }
      else {
         baselineFrom = Math.min(start, end);
         baselineTo = Math.max(start, end);
      }
   }

   /**
    * Check if the geometry carries only a baseline strip, with no actual bar to draw.
    */
   public boolean isStripOnly() {
      return stripOnly;
   }

   /**
    * Set if the geometry carries only a baseline strip, with no actual bar to draw.
    */
   public void setStripOnly(boolean stripOnly) {
      this.stripOnly = stripOnly;
   }

   /**
    * Check if the bar is a summary bar (a collapsed Gantt group's roll-up).
    */
   public boolean isSummary() {
      return summary;
   }

   /**
    * Get the color a summary bar is drawn in, null for none.
    */
   public Color getSummaryColor() {
      return summaryColor;
   }

   /**
    * Set whether the bar is a summary bar, and the color it is drawn in.
    */
   public void setSummary(boolean summary, Color color) {
      this.summary = summary;
      this.summaryColor = color;
   }

   /**
    * Get the id of the Gantt task the bar draws (its Task ID, as matched by the links), null
    * when the chart has no links or the row has no id.
    */
   public String getTaskId() {
      return taskId;
   }

   /**
    * Set the id of the Gantt task the bar draws.
    */
   public void setTaskId(String taskId) {
      this.taskId = taskId;
   }

   /**
    * Get how the Gantt critical path draws the bar: {@link #NONE} (the view is off, or not
    * applied to the bar's cell), {@link #CRITICAL} or {@link #MUTED}.
    */
   public int getCriticalState() {
      return criticalState;
   }

   /**
    * Set how the Gantt critical path draws the bar, and the span of its slack hatch.
    * @param state {@link #NONE}, {@link #CRITICAL} or {@link #MUTED}.
    * @param slackFrom the bar's End, mapped through the bar's own interval scale, NaN for no
    *                  hatch.
    * @param slackTo the date the task could slip to, mapped the same way, NaN for no hatch.
    */
   public void setCriticalState(int state, double slackFrom, double slackTo) {
      this.criticalState = state;

      if(Double.isNaN(slackFrom) || Double.isNaN(slackTo)) {
         this.slackFrom = this.slackTo = Double.NaN;
      }
      else {
         this.slackFrom = Math.min(slackFrom, slackTo);
         this.slackTo = Math.max(slackFrom, slackTo);
      }
   }

   /**
    * Get the earlier end of the slack hatch, in the bar's interval scale, NaN for none.
    */
   public double getSlackFrom() {
      return slackFrom;
   }

   /**
    * Get the later end of the slack hatch, in the bar's interval scale, NaN for none.
    */
   public double getSlackTo() {
      return slackTo;
   }

   /**
    * Get the slack of the bar's task in working days (0 on the critical path), -1 when the
    * task is not in the link network or the view is off.
    */
   public int getSlackDays() {
      return slackDays;
   }

   /**
    * Set the slack of the bar's task in working days, -1 for none.
    */
   public void setSlackDays(int slackDays) {
      this.slackDays = slackDays;
   }

   /**
    * The bar is drawn as it is (the critical path view is off).
    */
   public static final int NONE = 0;
   /**
    * The bar's task is on the critical path.
    */
   public static final int CRITICAL = 1;
   /**
    * The bar's task is not on the critical path: the bar is muted.
    */
   public static final int MUTED = 2;

   private double[] tuple;
   private double interval = 0;
   private int ridx; // row index
   private int subridx; // sub row index
   private short cidx; // root col
   private boolean stackOutermost = false;
   private boolean stackInnermost = false;
   private double totalStackInterval = 0;
   private double cumulativeStackInterval = 0;
   private double progress = Double.NaN;
   private double baselineFrom = Double.NaN;
   private double baselineTo = Double.NaN;
   private boolean stripOnly = false;
   private boolean summary = false;
   private Color summaryColor;
   private String taskId;
   private int criticalState = NONE;
   private double slackFrom = Double.NaN;
   private double slackTo = Double.NaN;
   private int slackDays = -1;
}
