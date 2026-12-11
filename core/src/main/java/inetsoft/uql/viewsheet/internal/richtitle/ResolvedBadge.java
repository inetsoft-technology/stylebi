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

import java.awt.Color;
import java.io.Serializable;

/**
 * The parts of a badge's pill; positions are relative to the pill.
 */
public final class ResolvedBadge implements Serializable {
   /**
    * @param symbol the leading symbol, or null for none.
    */
   public ResolvedBadge(Color fill, int radius, int textX, int textTop, int textHeight,
                        ResolvedRun symbol)
   {
      this.fill = fill;
      this.radius = radius;
      this.textX = textX;
      this.textTop = textTop;
      this.textHeight = textHeight;
      this.symbol = symbol;
   }

   /**
    * @return the pill fill as {@code #rrggbb}, or null.
    */
   public String getBackground() {
      return fill == null ? null : String.format("#%06x", fill.getRGB() & 0xFFFFFF);
   }

   @JsonIgnore
   public Color getAwtFill() {
      return fill;
   }

   public int getRadius() {
      return radius;
   }

   public int getTextX() {
      return textX;
   }

   public int getTextTop() {
      return textTop;
   }

   public int getTextHeight() {
      return textHeight;
   }

   @JsonInclude(JsonInclude.Include.NON_NULL)
   public ResolvedRun getSymbol() {
      return symbol;
   }

   private final Color fill;
   private final int radius;
   private final int textX;
   private final int textTop;
   private final int textHeight;
   private final ResolvedRun symbol;
}
