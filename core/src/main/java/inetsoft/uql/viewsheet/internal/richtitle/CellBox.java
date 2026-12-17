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

import java.awt.Insets;
import java.io.Serializable;
import java.util.Objects;

/**
 * The background box drawn behind the runs of a cell.
 */
public class CellBox implements Cloneable, Serializable {
   public RunColor getBackground() {
      return background;
   }

   public void setBackground(RunColor background) {
      this.background = background;
   }

   public RunColor getForeground() {
      return foreground;
   }

   public void setForeground(RunColor foreground) {
      this.foreground = foreground;
   }

   public int getRadius() {
      return radius;
   }

   public void setRadius(int radius) {
      this.radius = radius;
   }

   public Insets getPadding() {
      return padding;
   }

   public void setPadding(Insets padding) {
      this.padding = padding;
   }

   public boolean isFill() {
      return fill;
   }

   public void setFill(boolean fill) {
      this.fill = fill;
   }

   @Override
   public CellBox clone() {
      try {
         CellBox copy = (CellBox) super.clone();
         copy.padding = (Insets) padding.clone();
         return copy;
      }
      catch(CloneNotSupportedException ex) {
         throw new IllegalStateException(ex);
      }
   }

   @Override
   public boolean equals(Object obj) {
      if(!(obj instanceof CellBox)) {
         return false;
      }

      CellBox box = (CellBox) obj;
      return radius == box.radius && fill == box.fill && Objects.equals(background, box.background) &&
         Objects.equals(foreground, box.foreground) && Objects.equals(padding, box.padding);
   }

   @Override
   public int hashCode() {
      return Objects.hash(background, foreground, radius, padding, fill);
   }

   private RunColor background;
   private RunColor foreground;
   private int radius = 0;
   private boolean fill = false;
   private Insets padding = new Insets(3, 8, 3, 8);
}
