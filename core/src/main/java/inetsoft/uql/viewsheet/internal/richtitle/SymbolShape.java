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

import inetsoft.util.Catalog;

import java.awt.Shape;
import java.awt.geom.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/**
 * The shape of a title symbol, defined on a 10 by 10 grid.
 */
public enum SymbolShape {
   UP, DOWN, AUTO, DOT, FLAT, INFO;

   /**
    * The lower-case name written to XML.
    */
   public String getName() {
      return name().toLowerCase(Locale.ROOT);
   }

   /**
    * @return the shape on the 10 by 10 grid, or null for AUTO.
    */
   public Shape outline() {
      switch(this) {
      case UP:
         return triangle(5, 1, 9.5f, TRIANGLE_BOTTOM, 0.5f, TRIANGLE_BOTTOM);
      case DOWN:
         return triangle(5, TRIANGLE_BOTTOM, 9.5f, 1, 0.5f, 1);
      case FLAT:
         return new RoundRectangle2D.Float(1, 4, 8, 2, 2, 2);
      case DOT:
         return new Ellipse2D.Float(1, 1, 8, 8);
      case INFO:
         return info();
      default:
         return null;
      }
   }

   /**
    * @return the outline as SVG path data on the 10 by 10 grid, or null for AUTO.
    */
   public String svgPath() {
      Shape shape = outline();
      return shape == null ? null : svgPath(shape);
   }

   /**
    * @return the shape as SVG path data, its numbers to 3 decimals.
    */
   static String svgPath(Shape shape) {
      StringBuilder path = new StringBuilder();
      double[] coords = new double[6];

      for(PathIterator iter = shape.getPathIterator(null); !iter.isDone(); iter.next()) {
         switch(iter.currentSegment(coords)) {
         case PathIterator.SEG_MOVETO:
            appendSegment(path, 'M', coords, 1);
            break;
         case PathIterator.SEG_LINETO:
            appendSegment(path, 'L', coords, 1);
            break;
         case PathIterator.SEG_QUADTO:
            appendSegment(path, 'Q', coords, 2);
            break;
         case PathIterator.SEG_CUBICTO:
            appendSegment(path, 'C', coords, 3);
            break;
         default:
            path.append('Z');
         }
      }

      return path.toString();
   }

   /**
    * @return true for the triangles, which stand on the baseline; the other shapes are
    * centred halfway up the capitals.
    */
   public boolean standsOnBaseline() {
      return this == UP || this == DOWN;
   }

   /**
    * The way a driver points: UP above zero, DOWN below, FLAT for zero and for anything
    * that is not a finite number. A string counts when it parses as a number.
    */
   public static SymbolShape direction(Object driver) {
      double value;

      if(driver instanceof Number) {
         value = ((Number) driver).doubleValue();
      }
      else if(driver instanceof String) {
         try {
            value = Double.parseDouble(((String) driver).trim());
         }
         catch(NumberFormatException ex) {
            return FLAT;
         }
      }
      else {
         return FLAT;
      }

      if(Double.isNaN(value) || Double.isInfinite(value)) {
         return FLAT;
      }

      return value > 0 ? UP : value < 0 ? DOWN : FLAT;
   }

   /**
    * @return the driver's direction for AUTO, this shape otherwise.
    */
   public SymbolShape resolve(Object driver) {
      return this == AUTO ? direction(driver) : this;
   }

   /**
    * @return the word read for the shape, empty for DOT, or null for AUTO.
    */
   public String word() {
      switch(this) {
      case UP:
         return Catalog.getCatalog().getString("up");
      case DOWN:
         return Catalog.getCatalog().getString("down");
      case FLAT:
         return Catalog.getCatalog().getString("no change");
      case DOT:
      case INFO:
         return "";
      default:
         return null;
      }
   }

   /**
    * @return the shape of the name in any case, or the default for an unknown name.
    */
   public static SymbolShape of(String name, SymbolShape def) {
      if(name != null) {
         String lower = name.toLowerCase(Locale.ROOT);

         for(SymbolShape shape : values()) {
            if(shape.getName().equals(lower)) {
               return shape;
            }
         }
      }

      return def;
   }

   // the grid row both triangles end on
   static final int TRIANGLE_BOTTOM = 9;

   // a ring with an i; the area winds the hole the other way, so non-zero draws it hollow
   private static Shape info() {
      Area area = new Area(new Ellipse2D.Float(0.4f, 0.4f, 9.2f, 9.2f));
      area.subtract(new Area(new Ellipse2D.Float(1.2f, 1.2f, 7.6f, 7.6f)));
      area.add(new Area(new RoundRectangle2D.Float(4.55f, 4.25f, 0.9f, 3f, 0.9f, 0.9f)));
      area.add(new Area(new Ellipse2D.Float(4.45f, 2.35f, 1.1f, 1.1f)));
      return area;
   }

   private static Shape triangle(float x1, float y1, float x2, float y2, float x3, float y3) {
      Path2D.Float path = new Path2D.Float();
      path.moveTo(x1, y1);
      path.lineTo(x2, y2);
      path.lineTo(x3, y3);
      path.closePath();
      return path;
   }

   private static void appendSegment(StringBuilder path, char command, double[] coords,
                                     int points)
   {
      path.append(command);

      for(int i = 0; i < points * 2; i++) {
         if(i > 0) {
            path.append(' ');
         }

         path.append(number(coords[i]));
      }
   }

   // at most 3 decimals, no trailing zeros, never an exponent
   private static String number(double value) {
      return BigDecimal.valueOf(value).setScale(3, RoundingMode.HALF_UP).stripTrailingZeros()
         .toPlainString();
   }
}
