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

import java.io.Serializable;
import java.util.Objects;

/**
 * A column of a rich title.
 */
public class TitleColumn implements Cloneable, Serializable {
   public enum Width { AUTO, FILL }

   public enum Align { START, CENTER, END }

   public TitleColumn(Width width, Align align) {
      this.width = width;
      this.align = align;
   }

   public Width getWidth() {
      return width;
   }

   public void setWidth(Width width) {
      this.width = width;
   }

   public Align getAlign() {
      return align;
   }

   public void setAlign(Align align) {
      this.align = align;
   }

   @Override
   public TitleColumn clone() {
      try {
         return (TitleColumn) super.clone();
      }
      catch(CloneNotSupportedException ex) {
         throw new IllegalStateException(ex);
      }
   }

   @Override
   public boolean equals(Object obj) {
      return obj instanceof TitleColumn &&
         width == ((TitleColumn) obj).width && align == ((TitleColumn) obj).align;
   }

   @Override
   public int hashCode() {
      return Objects.hash(width, align);
   }

   private Width width;
   private Align align;
}
