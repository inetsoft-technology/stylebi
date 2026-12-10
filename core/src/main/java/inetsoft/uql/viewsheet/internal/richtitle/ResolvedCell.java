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

import java.awt.Color;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * A positioned cell; coordinates are relative to the grid origin.
 */
public final class ResolvedCell implements Serializable {
   public ResolvedCell(int row, int col, int rowSpan, int colSpan, int x, int y, int width,
                       int height)
   {
      this.row = row;
      this.col = col;
      this.rowSpan = rowSpan;
      this.colSpan = colSpan;
      this.x = x;
      this.y = y;
      this.width = width;
      this.height = height;
   }

   public int getRow() {
      return row;
   }

   public int getCol() {
      return col;
   }

   public int getRowSpan() {
      return rowSpan;
   }

   public int getColSpan() {
      return colSpan;
   }

   public int getX() {
      return x;
   }

   public int getY() {
      return y;
   }

   public int getWidth() {
      return width;
   }

   public int getHeight() {
      return height;
   }

   public List<ResolvedLine> getLines() {
      return lines;
   }

   /**
    * @return the background as {@code #rrggbb}, or null.
    */
   public String getBackground() {
      return background == null ? null :
         String.format("#%06x", background.getRGB() & 0xFFFFFF);
   }

   @JsonIgnore
   public Color getBackgroundColor() {
      return background;
   }

   public void setBackgroundColor(Color background) {
      this.background = background;
   }

   public int getRadius() {
      return radius;
   }

   public void setRadius(int radius) {
      this.radius = radius;
   }

   public int getBoxX() {
      return boxX;
   }

   public int getBoxY() {
      return boxY;
   }

   public int getBoxWidth() {
      return boxWidth;
   }

   public int getBoxHeight() {
      return boxHeight;
   }

   public void setBox(int x, int y, int width, int height) {
      this.boxX = x;
      this.boxY = y;
      this.boxWidth = width;
      this.boxHeight = height;
   }

   private final int row;
   private final int col;
   private final int rowSpan;
   private final int colSpan;
   private final int x;
   private final int y;
   private final int width;
   private final int height;
   private final List<ResolvedLine> lines = new ArrayList<>();
   private Color background;
   private int radius;
   private int boxX;
   private int boxY;
   private int boxWidth;
   private int boxHeight;
}
