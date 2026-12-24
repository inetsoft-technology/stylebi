/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
package inetsoft.graph.aesthetic;

import inetsoft.graph.rgb.AbstractSplineColorFrame;

import java.awt.*;
import java.util.stream.IntStream;

/**
 * A sequential house ramp with a second stop table, dim to bright, for a chart on a dark card. The
 * stored frame never uses the second table; a render clone is switched to it.
 *
 * @version 15.0
 * @author InetSoft Technology
 */
public abstract class HouseSequentialColorFrame extends AbstractSplineColorFrame {
   /**
    * Get the stops for a dark chart, from the lowest value (dim) to the highest (bright).
    */
   protected abstract String getDarkRamp();

   /**
    * Check if the frame draws the stops for a dark chart.
    */
   public boolean isDark() {
      return dark;
   }

   /**
    * Set whether the frame draws the stops for a dark chart. For a render clone, before it is
    * initialized; the setting is never stored.
    */
   public void setDark(boolean dark) {
      this.dark = dark;
      setColors(parse(getStops()));
   }

   /**
    * Get the stops the frame draws.
    */
   String getStops() {
      return dark ? getDarkRamp() : getColorRamps()[0];
   }

   static Color[] parse(String s) {
      return IntStream.range(0, s.length() / 6)
         .mapToObj(i -> new Color(Integer.parseInt(s.substring(i * 6, (i + 1) * 6), 16)))
         .toArray(Color[]::new);
   }

   @Override
   public boolean equals(Object obj) {
      return super.equals(obj) && ((HouseSequentialColorFrame) obj).dark == dark;
   }

   @Override
   public int hashCode() {
      return super.hashCode();
   }

   private boolean dark = false;
   private static final long serialVersionUID = 1L;
}
