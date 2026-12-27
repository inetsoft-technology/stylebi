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
package inetsoft.web.viewsheet.event.chart;

import java.awt.*;
import java.io.Serializable;

/**
 * Class that encapsulates the parameters for chart user actions.
 *
 * @since 12.3
 */
public class VSChartEvent implements Serializable {
   /**
    * Sets the chart name.
    *
    * @param chartName the chart name field.
    */
   public void setChartName(String chartName) {
      this.chartName = chartName;
   }

   /**
    * Gets the chart name.
    *
    * @return the chart name.
    */
   public String getChartName() {
      return chartName;
   }

   public Dimension getMaxSize() {
      return maxSize;
   }

   public void setMaxSize(Dimension maxSize) {
      this.maxSize = maxSize;
   }

   public int getViewportWidth() {
      return viewportWidth;
   }

   public void setViewportWidth(int viewportWidth) {
      this.viewportWidth = viewportWidth;
   }

   public int getViewportHeight() {
      return viewportHeight;
   }

   public void setViewportHeight(int viewportHeight) {
      this.viewportHeight = viewportHeight;
   }

   /**
    * Gets the width an enlarged chart's rich title keeps clear at the right end of the rows
    * beside the way back to the dashboard, which the viewer draws at the lane's top right. Sent
    * only to enlarge.
    *
    * @return the width in pixels, 0 for none.
    */
   public int getMaxModeLead() {
      return maxModeLead;
   }

   public void setMaxModeLead(int maxModeLead) {
      this.maxModeLead = maxModeLead;
   }

   /**
    * Check if the chart areas may be loaded together with those of other charts. It is read by
    * {@code SheetEventOrderInterceptor}, and echoes the flag of the chart model.
    */
   public boolean isParallelLoad() {
      return parallelLoad;
   }

   public void setParallelLoad(boolean parallelLoad) {
      this.parallelLoad = parallelLoad;
   }

   private boolean parallelLoad;
   private String chartName;
   private Dimension maxSize;
   private int viewportWidth = 0;
   private int viewportHeight = 0;
   private int maxModeLead = 0;
}
