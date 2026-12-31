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
package inetsoft.uql.viewsheet.internal.richtitle;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.io.Serializable;
import java.util.List;

/**
 * The geometry of a laid out rich title.
 */
public final class ResolvedRichTitle implements Serializable {
   public ResolvedRichTitle(int width, int[] columnWidths, int[] rowHeights,
                            List<ResolvedCell> cells)
   {
      this.width = width;
      this.columnWidths = columnWidths;
      this.rowHeights = rowHeights;
      this.cells = cells;
      int y = 0;
      boolean any = false;

      for(int h : rowHeights) {
         if(h > 0) {
            y += h + RichTitleLayout.ROW_GAP;
            any = true;
         }
      }

      this.contentHeight = any ? y - RichTitleLayout.ROW_GAP : 0;
   }

   public int getWidth() {
      return width;
   }

   public int[] getColumnWidths() {
      return columnWidths;
   }

   public int[] getRowHeights() {
      return rowHeights;
   }

   public int getColumnGap() {
      return RichTitleLayout.COLUMN_GAP;
   }

   public int getRowGap() {
      return RichTitleLayout.ROW_GAP;
   }

   /**
    * @return the cells in reading order.
    */
   public List<ResolvedCell> getCells() {
      return cells;
   }

   public int getContentHeight() {
      return contentHeight;
   }

   public int getLaneHeight() {
      return laneHeight;
   }

   public void setLaneHeight(int laneHeight) {
      this.laneHeight = laneHeight;
   }

   public int getOffsetY() {
      return offsetY;
   }

   public void setOffsetY(int offsetY) {
      this.offsetY = offsetY;
   }

   /**
    * @return true when the title draws less than its whole text: a dropped cell or run, a cut
    *         label, a compact value, or a line its cell or lane clips.
    */
   public boolean isShortened() {
      return shortened;
   }

   public void setShortened(boolean shortened) {
      this.shortened = shortened;
   }

   /**
    * @return the width the rows beside the lane's top right keep clear at their right end,
    *         0 for none.
    */
   @JsonInclude(JsonInclude.Include.NON_DEFAULT)
   public int getLead() {
      return lead;
   }

   public void setLead(int lead) {
      this.lead = lead;
   }

   /**
    * @return true when a trend that has points isn't drawn, because its row has no room for it.
    */
   @JsonIgnore
   public boolean isTrendRefused() {
      return trendRefused;
   }

   void setTrendRefused(boolean trendRefused) {
      this.trendRefused = trendRefused;
   }

   private final int width;
   private final int[] columnWidths;
   private final int[] rowHeights;
   private final List<ResolvedCell> cells;
   private final int contentHeight;
   private int laneHeight;
   private int offsetY;
   private boolean shortened;
   private int lead;
   private boolean trendRefused;
}
