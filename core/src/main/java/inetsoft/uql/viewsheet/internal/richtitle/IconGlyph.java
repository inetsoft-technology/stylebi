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
import java.awt.geom.*;
import java.util.List;

/**
 * The resolved icon of an icon run, its sizes in px.
 * @param size the glyph's size.
 * @param box the side of the run's square box, which the glyph is centred in.
 * @param tint the colour of the circle that fills the box, or null for no circle.
 */
public record IconGlyph(IconShape shape, int size, int box, Color tint) {
   /**
    * @param size the glyph's size, already scaled.
    * @param ink the glyph's colour, which tints the circle.
    */
   public static IconGlyph of(IconShape shape, int size, boolean circle, Color ink,
                              boolean dark)
   {
      return circle ? new IconGlyph(shape, size, (int) Math.round(size * CIRCLE_RATIO),
                                    tint(ink, dark)) :
         new IconGlyph(shape, size, size, null);
   }

   /**
    * @param ink the glyph's colour.
    * @return the circle, when there is one, then the glyph, in the run's box.
    */
   public List<ResolvedShape> shapes(Color ink) {
      double offset = (box - size) / 2.0;
      AffineTransform place = AffineTransform.getTranslateInstance(offset, offset);
      place.scale(size / IconShape.GRID, size / IconShape.GRID);
      ResolvedShape glyph =
         ResolvedShape.of(place.createTransformedShape(shape.outline()), ink);

      return tint == null ? List.of(glyph) :
         List.of(ResolvedShape.of(new Ellipse2D.Double(0, 0, box, box), tint), glyph);
   }

   private static Color tint(Color ink, boolean dark) {
      return new Color(ink.getRed(), ink.getGreen(), ink.getBlue(),
                       Math.round(255 * (dark ? DARK_TINT : LIGHT_TINT)));
   }

   private static final double CIRCLE_RATIO = 1.6;
   private static final float LIGHT_TINT = 0.12f;
   private static final float DARK_TINT = 0.18f;
}
