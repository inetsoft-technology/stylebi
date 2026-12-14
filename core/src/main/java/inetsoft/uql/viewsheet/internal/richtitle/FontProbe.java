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

import inetsoft.report.internal.j2d.FontFamilies;

import java.awt.*;

/**
 * Asks the server's fonts what they can draw.
 */
public interface FontProbe {
   /**
    * @return true if the server draws the font's family with a stand-in.
    */
   boolean isMissing(Font font);

   /**
    * @return the distinct code points of the text the font can't draw, in first-seen order.
    */
   int[] undrawable(Font font, String text);

   /**
    * @return the probe backed by the server's Java2D fonts.
    */
   static FontProbe java2d() {
      return new FontProbe() {
         @Override
         public boolean isMissing(Font font) {
            return FontFamilies.isStandIn(font.getName());
         }

         @Override
         public int[] undrawable(Font font, String text) {
            if(text == null) {
               return new int[0];
            }

            return text.codePoints().filter(cp -> !font.canDisplay(cp)).distinct().toArray();
         }
      };
   }
}
