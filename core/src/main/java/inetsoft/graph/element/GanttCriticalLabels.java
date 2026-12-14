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

import inetsoft.graph.aesthetic.ColorFrame;
import inetsoft.graph.data.DataSet;

import java.awt.Color;
import java.util.*;

/**
 * The label colors of a Gantt's task axis while its critical path is shown: the name of a
 * critical task is drawn in the critical color, every other name as the axis draws it (by the
 * axis's own label color frame, if it had one, else its text color). The bar element notes the
 * names of each facet cell's tasks as it computes the cell's path. A name is critical only if
 * every task drawn with it, in every cell that shares the axis, is critical, so a name that is
 * also drawn for a task with slack is never shown red.
 */
public final class GanttCriticalLabels extends ColorFrame {
   /**
    * @param base the axis's own label color frame, null for none.
    * @param critical the color of a critical task's name.
    */
   public GanttCriticalLabels(ColorFrame base, Color critical) {
      this.base = base;
      this.critical = critical;
   }

   /**
    * Note a task's name, and if the task is critical.
    */
   void add(Object name, boolean critical) {
      if(name == null) {
         return;
      }

      if(critical) {
         criticalNames.add(name);
      }
      else {
         otherNames.add(name);
      }
   }

   /**
    * Get the axis's own label color frame, null for none.
    */
   ColorFrame getBase() {
      return base;
   }

   /**
    * Set the color of a critical task's name.
    */
   void setCriticalColor(Color critical) {
      this.critical = critical;
   }

   @Override
   public Color getColor(DataSet data, String col, int row) {
      return getColor(data.getData(col, row));
   }

   @Override
   public Color getColor(Object val) {
      if(criticalNames.contains(val) && !otherNames.contains(val)) {
         return critical;
      }

      return base == null ? null : base.getColor(val);
   }

   @Override
   public boolean equals(Object obj) {
      return obj instanceof GanttCriticalLabels labels && Objects.equals(base, labels.base) &&
         Objects.equals(critical, labels.critical) &&
         criticalNames.equals(labels.criticalNames) && otherNames.equals(labels.otherNames);
   }

   @Override
   public int hashCode() {
      return Objects.hash(base, critical, criticalNames, otherNames);
   }

   @Override
   public Object clone() {
      GanttCriticalLabels labels = (GanttCriticalLabels) super.clone();

      if(labels != null) {
         labels.base = base == null ? null : (ColorFrame) base.clone();
         labels.criticalNames = new HashSet<>(criticalNames);
         labels.otherNames = new HashSet<>(otherNames);
      }

      return labels;
   }

   private ColorFrame base;
   private Color critical;
   // the names drawn for a critical task, and for any other task
   private Set<Object> criticalNames = new HashSet<>();
   private Set<Object> otherNames = new HashSet<>();
   private static final long serialVersionUID = 1L;
}
