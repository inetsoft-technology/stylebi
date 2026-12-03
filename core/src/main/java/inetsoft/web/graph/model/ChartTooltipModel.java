/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

package inetsoft.web.graph.model;

import java.io.Serializable;

/**
 * The answer to the request for the tooltip of one point of a large chart, whose chart areas
 * were created without the tooltips of the points (see SetChartAreasCommand.lazyTips).
 */
public class ChartTooltipModel implements Serializable {
   public ChartTooltipModel() {
   }

   public ChartTooltipModel(String tip, boolean stale) {
      this.tip = tip;
      this.stale = stale;
   }

   /**
    * The tooltip text, in the same form as an entry of the string dictionary of the chart
    * areas. Null if there is no tooltip (the graph is not available any more or has no such
    * point).
    */
   public String getTip() {
      return tip;
   }

   public void setTip(String tip) {
      this.tip = tip;
   }

   /**
    * True if the graph the chart areas were created from has been replaced, so the key of the
    * region does not refer to the current graph. The chart areas must be requested again.
    */
   public boolean isStale() {
      return stale;
   }

   public void setStale(boolean stale) {
      this.stale = stale;
   }

   private String tip;
   private boolean stale;
}
