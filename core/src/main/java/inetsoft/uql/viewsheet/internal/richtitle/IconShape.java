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

import java.awt.Shape;
import java.awt.geom.Path2D;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The closed list of title icons, outlined on a 24 by 24 grid. A name is stored in viewsheets
 * and never changes.
 */
public enum IconShape {
   MAIL, MESSAGE, PHONE, HEADSET, BELL,
   CLOCK, CALENDAR,
   COIN, CURRENCY_DOLLAR, CREDIT_CARD, RECEIPT, PERCENTAGE,
   USER, USERS, USER_PLUS,
   SHOPPING_CART, PACKAGE, TRUCK, BUILDING_STORE, TAG,
   STAR, HEART, THUMB_UP, TROPHY, FLAG, TARGET,
   CIRCLE_CHECK, CIRCLE_X, ALERT_TRIANGLE, INFO_CIRCLE, LOCK,
   EYE, CLICK, WORLD, BRIEFCASE, BOLT, GAUGE, CHART_BAR, FILE_TEXT, CLIPBOARD_CHECK;

   /**
    * The side of the grid the outlines are on.
    */
   public static final double GRID = 24;

   /**
    * The name written to XML, lower case with hyphens.
    */
   public String getName() {
      return name().toLowerCase(Locale.ROOT).replace('_', '-');
   }

   /**
    * @return the filled outline on the 24 by 24 grid, for the non-zero rule.
    */
   public Shape outline() {
      Path2D.Double path = new Path2D.Double(Path2D.WIND_NON_ZERO);
      Matcher matcher = SEGMENT.matcher(svgPath());

      while(matcher.find()) {
         double[] c = matcher.group(2).isBlank() ? new double[0] :
            Arrays.stream(matcher.group(2).trim().split(" "))
               .mapToDouble(Double::parseDouble).toArray();

         switch(matcher.group(1)) {
         case "M":
            path.moveTo(c[0], c[1]);
            break;
         case "L":
            path.lineTo(c[0], c[1]);
            break;
         case "C":
            path.curveTo(c[0], c[1], c[2], c[3], c[4], c[5]);
            break;
         default:
            path.closePath();
         }
      }

      return path;
   }

   /**
    * @return the outline as SVG path data on the 24 by 24 grid: absolute M, L, C and Z.
    * @throws IllegalStateException when the resource doesn't have it.
    */
   public String svgPath() {
      String path = paths().getProperty(getName());

      if(path == null) {
         throw new IllegalStateException("No icon " + getName() + " in " + RESOURCE);
      }

      return path;
   }

   /**
    * @return the icon of the exact name, or null for an unknown name.
    */
   public static IconShape of(String name) {
      for(IconShape shape : values()) {
         if(shape.getName().equals(name)) {
            return shape;
         }
      }

      return null;
   }

   // read on first use; not in a static initializer, whose failure is an Error
   private static synchronized Properties paths() {
      if(paths == null) {
         Properties read = new Properties();

         try(InputStream in = IconShape.class.getResourceAsStream(RESOURCE)) {
            if(in == null) {
               throw new IllegalStateException("Missing resource " + RESOURCE);
            }

            read.load(new InputStreamReader(in, StandardCharsets.UTF_8));
         }
         catch(IOException ex) {
            throw new IllegalStateException("Failed to read " + RESOURCE, ex);
         }

         paths = read;
      }

      return paths;
   }

   private static final String RESOURCE = "icons.properties";
   private static final Pattern SEGMENT = Pattern.compile("([MLCZ])([^MLCZ]*)");
   private static Properties paths;
}
