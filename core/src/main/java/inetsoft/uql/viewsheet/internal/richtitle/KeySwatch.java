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

import java.awt.Graphics2D;

/**
 * The colour sample of one key entry, drawn by the host that owns the legend.
 */
public interface KeySwatch {
   /**
    * @return the width of the swatch when drawn height pixels tall.
    */
   int width(int height);

   /**
    * @param base the key's own swatch size.
    * @return the height of the swatch when the key's base swatch size is base.
    */
   default int height(int base) {
      return base;
   }

   /**
    * @param base the key's own gap after a swatch.
    * @return the gap between the swatch and its label.
    */
   default int labelGap(int base) {
      return base;
   }

   /**
    * Draws the swatch in a box whose top left is (x, y).
    */
   void paint(Graphics2D g, int x, int y, int height);

   /**
    * @return the swatch drawn height pixels tall, as an SVG document width(height) by height
    *         pixels with a matching viewBox, or null when none could be made.
    */
   String svg(int height);
}
