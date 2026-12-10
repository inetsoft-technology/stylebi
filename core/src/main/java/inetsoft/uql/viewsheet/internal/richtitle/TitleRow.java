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
 * A row of a rich title. A height of 0 means automatic.
 */
public class TitleRow implements Cloneable, Serializable {
   public enum VAlign { BASELINE, START, CENTER, END }

   public TitleRow(int height, VAlign vAlign) {
      this.height = height;
      this.vAlign = vAlign;
   }

   public int getHeight() {
      return height;
   }

   public void setHeight(int height) {
      this.height = height;
   }

   public VAlign getVAlign() {
      return vAlign;
   }

   public void setVAlign(VAlign vAlign) {
      this.vAlign = vAlign;
   }

   @Override
   public TitleRow clone() {
      try {
         return (TitleRow) super.clone();
      }
      catch(CloneNotSupportedException ex) {
         throw new IllegalStateException(ex);
      }
   }

   @Override
   public boolean equals(Object obj) {
      return obj instanceof TitleRow &&
         height == ((TitleRow) obj).height && vAlign == ((TitleRow) obj).vAlign;
   }

   @Override
   public int hashCode() {
      return Objects.hash(height, vAlign);
   }

   private int height;
   private VAlign vAlign;
}
