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
import java.awt.Font;

/**
 * The resolved text, font and colour of one run.
 */
public final class RunContent {
   public RunContent(String text, Font font, Color color) {
      this.text = text;
      this.font = font;
      this.color = color;
   }

   public String getText() {
      return text;
   }

   public Font getFont() {
      return font;
   }

   public Color getColor() {
      return color;
   }

   private final String text;
   private final Font font;
   private final Color color;
}
