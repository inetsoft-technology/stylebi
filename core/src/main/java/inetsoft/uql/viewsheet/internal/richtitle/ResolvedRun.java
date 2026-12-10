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
import inetsoft.analytic.composition.VSCSSUtil;

import java.awt.Color;
import java.awt.Font;
import java.io.Serializable;

/**
 * A positioned run of text; x and top are relative to its line.
 */
public final class ResolvedRun implements Serializable {
   public ResolvedRun(String text, Font font, Color color, int x, int top, int width,
                      int height, int ascent)
   {
      this.text = text;
      this.font = font;
      this.color = color;
      this.x = x;
      this.top = top;
      this.width = width;
      this.height = height;
      this.ascent = ascent;
   }

   public String getText() {
      return text;
   }

   public int getX() {
      return x;
   }

   public int getTop() {
      return top;
   }

   public int getWidth() {
      return width;
   }

   public int getHeight() {
      return height;
   }

   public int getAscent() {
      return ascent;
   }

   @JsonIgnore
   public Font getAwtFont() {
      return font;
   }

   @JsonIgnore
   public Color getAwtColor() {
      return color;
   }

   public String getCssFont() {
      return VSCSSUtil.getFont(font);
   }

   public String getColor() {
      return String.format("#%06x", color.getRGB() & 0xFFFFFF);
   }

   private final String text;
   private final Font font;
   private final Color color;
   private final int x;
   private final int top;
   private final int width;
   private final int height;
   private final int ascent;
}
