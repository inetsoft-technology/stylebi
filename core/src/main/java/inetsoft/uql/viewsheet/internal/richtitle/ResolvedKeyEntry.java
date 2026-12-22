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

/**
 * A positioned key entry: a swatch and its label; x is relative to the key run's x and tops
 * to the run's top.
 */
public final class ResolvedKeyEntry implements Serializable {
   public ResolvedKeyEntry(String label, int textX, int swatchX, int swatchTop,
                           int swatchWidth, int swatchHeight, KeySwatch swatch)
   {
      this(label, textX, swatchX, swatchTop, swatchWidth, swatchHeight, 0, swatch);
   }

   /**
    * An entry on a line whose top is the given offset in the run; the swatch top includes it.
    */
   public ResolvedKeyEntry(String label, int textX, int swatchX, int swatchTop,
                           int swatchWidth, int swatchHeight, int top, KeySwatch swatch)
   {
      this.top = top;
      this.label = label;
      this.textX = textX;
      this.swatchX = swatchX;
      this.swatchTop = swatchTop;
      this.swatchWidth = swatchWidth;
      this.swatchHeight = swatchHeight;
      this.swatch = swatch;
      this.svg = swatch == null ? null : swatch.svg(swatchHeight);
   }

   public String getLabel() {
      return label;
   }

   public int getTextX() {
      return textX;
   }

   public int getSwatchX() {
      return swatchX;
   }

   public int getSwatchTop() {
      return swatchTop;
   }

   /**
    * @return the top of the entry's line in the run: 0 on line one, unless a two-line key that
    *         needs one line is centred or at the bottom of its cell.
    */
   @JsonInclude(JsonInclude.Include.NON_DEFAULT)
   public int getTop() {
      return top;
   }

   public int getSwatchWidth() {
      return swatchWidth;
   }

   public int getSwatchHeight() {
      return swatchHeight;
   }

   /**
    * @return the swatch as SVG, or null when none could be made.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public String getSwatch() {
      return svg;
   }

   @JsonIgnore
   public KeySwatch getKeySwatch() {
      return swatch;
   }

   private final String label;
   private final int textX;
   private final int swatchX;
   private final int swatchTop;
   private final int top;
   private final int swatchWidth;
   private final int swatchHeight;
   private final transient KeySwatch swatch;
   // kept as text so it survives serialization
   private final String svg;
}
