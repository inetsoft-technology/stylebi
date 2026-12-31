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

import com.fasterxml.jackson.annotation.*;

import java.awt.Color;
import java.awt.Shape;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.io.Serializable;
import java.util.Objects;

/**
 * A filled path of an icon or a trend, in px from its run's top left, filled by the non-zero
 * rule. The coordinates are rounded to 0.01 px, so the painted path and its text are the same.
 * @param shape the path, of moves, lines and cubic curves only.
 * @param color the fill, its opacity included.
 */
@JsonPropertyOrder({ "path", "color", "opacity" })
public record ResolvedShape(@JsonIgnore Path2D shape, @JsonIgnore Color color)
   implements Serializable
{
   /**
    * @throws IllegalArgumentException for a quadratic curve, which not every writer can draw,
    *         an even-odd path or a coordinate that is not finite.
    * @throws NullPointerException for a missing colour, which writers treat differently.
    */
   public ResolvedShape {
      Objects.requireNonNull(color, "A shape needs a colour");
      shape = rounded(shape);
   }

   public static ResolvedShape of(Shape shape, Color color) {
      return new ResolvedShape(shape instanceof Path2D path ? path : new Path2D.Double(shape),
                               color);
   }

   /**
    * @return the SVG path data.
    */
   @JsonProperty("path")
   public String getPath() {
      return SymbolShape.svgPath(shape);
   }

   /**
    * @return the colour as #rrggbb.
    */
   @JsonProperty("color")
   public String getCssColor() {
      return String.format("#%06x", color.getRGB() & 0xFFFFFF);
   }

   /**
    * @return the opacity, 0 to 1, or null when opaque.
    */
   @JsonProperty("opacity")
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public Double getOpacity() {
      int alpha = color.getAlpha();
      return alpha == 255 ? null : Math.round(alpha * 1000 / 255.0) / 1000.0;
   }

   private static Path2D rounded(Path2D path) {
      if(path.getWindingRule() != Path2D.WIND_NON_ZERO) {
         throw new IllegalArgumentException("An even-odd path");
      }

      Path2D.Double result = new Path2D.Double(Path2D.WIND_NON_ZERO);
      double[] c = new double[6];

      for(PathIterator iter = path.getPathIterator(null); !iter.isDone(); iter.next()) {
         int type = iter.currentSegment(c);
         int count = type == PathIterator.SEG_CLOSE ? 0 :
            type == PathIterator.SEG_CUBICTO ? 6 : 2;

         for(int i = 0; i < count; i++) {
            if(!Double.isFinite(c[i])) {
               throw new IllegalArgumentException("A coordinate that is not finite");
            }

            c[i] = Math.round(c[i] * 100) / 100.0;
         }

         switch(type) {
         case PathIterator.SEG_MOVETO:
            result.moveTo(c[0], c[1]);
            break;
         case PathIterator.SEG_LINETO:
            result.lineTo(c[0], c[1]);
            break;
         case PathIterator.SEG_CUBICTO:
            result.curveTo(c[0], c[1], c[2], c[3], c[4], c[5]);
            break;
         case PathIterator.SEG_CLOSE:
            result.closePath();
            break;
         default:
            throw new IllegalArgumentException("A quadratic curve");
         }
      }

      return result;
   }
}
