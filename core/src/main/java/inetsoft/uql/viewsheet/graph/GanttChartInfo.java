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
package inetsoft.uql.viewsheet.graph;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Interface for gantt chart.
 *
 * @version 13.4
 * @author InetSoft Technology Corp
 */
public interface GanttChartInfo extends MergedChartInfo {
   /**
    * Get the start field.
    */
   public ChartRef getStartField();

   /**
    * Get the end field.
    */
   public ChartRef getEndField();

   /**
    * Get the milestone field.
    */
   public ChartRef getMilestoneField();

   /**
    * Get the runtime start field.
    */
   public ChartRef getRTStartField();

   /**
    * Get the runtime end field.
    */
   public ChartRef getRTEndField();

   /**
    * Get the runtime milestone field.
    */
   public ChartRef getRTMilestoneField();

   /**
    * Set the start field.
    */
   public void setStartField(ChartRef ref);

   /**
    * Set the end field.
    */
   public void setEndField(ChartRef ref);

   /**
    * Set the milestone field.
    */
   public void setMilestoneField(ChartRef ref);

   /**
    * Get the progress field.
    */
   public ChartRef getProgressField();

   /**
    * Get the runtime progress field.
    */
   public ChartRef getRTProgressField();

   /**
    * Set the progress field.
    */
   public void setProgressField(ChartRef ref);

   /**
    * Get the baseline start field.
    */
   public ChartRef getBaselineStartField();

   /**
    * Get the runtime baseline start field.
    */
   public ChartRef getRTBaselineStartField();

   /**
    * Set the baseline start field.
    */
   public void setBaselineStartField(ChartRef ref);

   /**
    * Get the baseline end field.
    */
   public ChartRef getBaselineEndField();

   /**
    * Get the runtime baseline end field.
    */
   public ChartRef getRTBaselineEndField();

   /**
    * Set the baseline end field.
    */
   public void setBaselineEndField(ChartRef ref);

   /**
    * Get the task id field, the dimension that identifies a task for dependency links.
    */
   public ChartRef getTaskIdField();

   /**
    * Get the runtime task id field.
    */
   public ChartRef getRTTaskIdField();

   /**
    * Set the task id field.
    */
   public void setTaskIdField(ChartRef ref);

   /**
    * Get the predecessor field, the dimension that lists the tasks a task depends on.
    */
   public ChartRef getPredecessorField();

   /**
    * Get the runtime predecessor field.
    */
   public ChartRef getRTPredecessorField();

   /**
    * Set the predecessor field.
    */
   public void setPredecessorField(ChartRef ref);

   /**
    * Get the link type field, the dimension that holds the dependency link type.
    */
   public ChartRef getLinkTypeField();

   /**
    * Get the runtime link type field.
    */
   public ChartRef getRTLinkTypeField();

   /**
    * Set the link type field.
    */
   public void setLinkTypeField(ChartRef ref);

   /**
    * Get the lag field, the dimension that holds the dependency lag.
    */
   public ChartRef getLagField();

   /**
    * Get the runtime lag field.
    */
   public ChartRef getRTLagField();

   /**
    * Set the lag field.
    */
   public void setLagField(ChartRef ref);

   /**
    * Get the baseline strip color, null for the default gray.
    */
   public Color getBaselineColor();

   /**
    * Set the baseline strip color, null for the default gray.
    */
   public void setBaselineColor(Color color);

   /**
    * Check if the baseline strip follows the bar color.
    */
   public boolean isBaselineFollowsBar();

   /**
    * Set whether the baseline strip follows the bar color.
    */
   public void setBaselineFollowsBar(boolean follows);

   /**
    * Check if the critical path of the tasks is shown, needs the Task ID and Predecessor fields.
    */
   public boolean isShowCriticalPath();

   /**
    * Set whether the critical path of the tasks is shown.
    */
   public void setShowCriticalPath(boolean show);

   /**
    * The Gantt field whose descriptor the engine reads for the whole time axis: the first bound
    * of start, end and milestone ({@code GanttGraphGenerator.addGanttFields} keys the one
    * {@code TimeScale} by it, and {@code getAxisDescriptor} takes that field's own descriptor
    * whether or not the graph is separated).
    *
    * @return the time axis' driving field, or null when none of the three is bound.
    */
   default ChartRef getTimeAxisField() {
      return getStartField() != null ? getStartField()
         : getEndField() != null ? getEndField() : getMilestoneField();
   }

   default List<ChartAggregateRef> getGanttFields(boolean runtime) {
      return getGanttFields(runtime, true);
   }

   default List<ChartAggregateRef> getGanttFields(boolean runtime, boolean includeEndField) {
      List<ChartRef> list = new ArrayList<>();

      if(runtime) {
         list.add(getRTStartField());

         if(includeEndField) {
            list.add(getRTEndField());
         }

         list.add(getRTMilestoneField());
      }
      else {
         list.add(getStartField());

         if(includeEndField) {
            list.add(getEndField());
         }

         list.add(getMilestoneField());
      }

      return list.stream().filter(a -> a instanceof ChartAggregateRef)
         .map(a -> (ChartAggregateRef) a)
         .collect(Collectors.toList());
   }

   // set the real chart type of bar and milestone point.
   default void updateChartTypes() {
      if(getStartField() instanceof ChartAggregateRef) {
         ((ChartAggregateRef) getStartField()).setChartType(GraphTypes.CHART_BAR);
         ((ChartAggregateRef) getStartField()).setRTChartType(GraphTypes.CHART_BAR);
      }

      if(getMilestoneField() instanceof ChartAggregateRef) {
         ((ChartAggregateRef) getMilestoneField()).setChartType(GraphTypes.CHART_POINT);
         ((ChartAggregateRef) getMilestoneField()).setRTChartType(GraphTypes.CHART_POINT);
      }
   }
}
