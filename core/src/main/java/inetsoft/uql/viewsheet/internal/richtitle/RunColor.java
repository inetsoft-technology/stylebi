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

import java.awt.Color;
import java.io.Serializable;
import java.util.Objects;

/**
 * An immutable colour of a title run or cell box.
 */
public final class RunColor implements Serializable {
   private RunColor(Color color) {
      this.color = color;
   }

   public static RunColor fixed(Color color) {
      return color == null ? null : new RunColor(color);
   }

   public Color getColor() {
      return color;
   }

   /**
    * The colour as {@code #rrggbb}, lower case.
    */
   public String toAttribute() {
      return String.format("#%06x", color.getRGB() & 0xffffff);
   }

   /**
    * Parses a {@code #rrggbb} value.
    * @return the colour, or null for null, empty or unrecognised text.
    */
   public static RunColor parse(String text) {
      if(text == null || text.length() != 7 || text.charAt(0) != '#') {
         return null;
      }

      try {
         return new RunColor(new Color(Integer.parseInt(text.substring(1), 16)));
      }
      catch(NumberFormatException ex) {
         return null;
      }
   }

   @Override
   public boolean equals(Object obj) {
      return obj instanceof RunColor && Objects.equals(color, ((RunColor) obj).color);
   }

   @Override
   public int hashCode() {
      return Objects.hashCode(color);
   }

   @Override
   public String toString() {
      return toAttribute();
   }

   private final Color color;
}
