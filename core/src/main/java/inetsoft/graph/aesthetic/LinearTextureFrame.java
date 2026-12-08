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
package inetsoft.graph.aesthetic;

import com.inetsoft.build.tern.TernMethod;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.scale.Scale;

import java.lang.reflect.Method;

/**
 * This class defines a texture frame for numeric values.
 *
 * @version 10.0
 * @author InetSoft Technology
 */
public abstract class LinearTextureFrame extends TextureFrame {
   /**
    * Get a texture for the specified value.
    */
   @Override
   @TernMethod
   public GTexture getTexture(Object val) {
      Scale scale = getScale();

      if(scale == null) {
         return getTexture(1);
      }
      
      double v = scale.map(val);

      if(Double.isNaN(v)) {
         return null;
      }

      double min = scale.getMin();
      double max = scale.getMax();

      // no range, nothing to rank the value against: the top of the ramp (Bug #83518). Tested
      // before the division, and again after it for a NaN from an infinite or NaN bound.
      double ratio = max == min ? 1 : Math.max(0, Math.min(1, (v - min) / (max - min)));
      return getTexture(Double.isNaN(ratio) ? 1 : ratio);
   }

   /**
    * Get the texture for the specified cell.
    * @param data the specified dataset.
    * @param col the name of the specified column.
    * @param row the specified row index.
    */
   @Override
   @TernMethod
   public GTexture getTexture(DataSet data, String col, int row) {
      Object obj = data.getData(getField(), row);
      return getTexture(obj);
   }

   /**
    * Get a texture at the relative scale.
    * @param ratio a value from 0 to 1.
    */
   protected abstract GTexture getTexture(double ratio);

   /**
    * Check if this frame hands out the upright patterns of a modern chart: the modern patterns
    * are on and the frame does not paint a three dimensional element.
    */
   final boolean isModernLinear() {
      return isModernPatterns() && !isThreeD();
   }

   /**
    * Normalize a ratio for the ramp: NaN maps to 1 (a direct call, such as a treemap group
    * total or a script, must never reach a tile choice with NaN), and the value is clamped to
    * 0..1.
    */
   static double ramp(double ratio) {
      return Double.isNaN(ratio) ? 1 : Math.max(0, Math.min(1, ratio));
   }

   /**
    * Get the period (px) of the lines of a left tilt or right tilt bar: round(1 / (1/12 + r x
    * (1/3 - 1/12))), half up, which is 12 / (1 + 3r).
    */
   static int linePeriod(double ratio) {
      return (int) Math.floor(12 / (1 + 3 * ramp(ratio)) + 0.5);
   }

   /**
    * Get the period (px) of the lines of a grid bar: round(1 / (1/14 + r x (1/4 - 1/14))), half
    * up, which is 28 / (2 + 5r).
    */
   static int gridPeriod(double ratio) {
      return (int) Math.floor(28 / (2 + 5 * ramp(ratio)) + 0.5);
   }

   /**
    * Get the number of lines per direction of a legend swatch (1 to 4): floor(3r + 1/2) + 1.
    */
   static int swatchLines(double ratio) {
      return (int) Math.floor(3 * ramp(ratio) + 0.5) + 1;
   }

   /**
    * Get the index (0 to 4) of the orientation tile: round(4r), half up.
    */
   static int orientationIndex(double ratio) {
      return (int) Math.floor(4 * ramp(ratio) + 0.5);
   }

   /**
    * Legend is always visible.
    */
   @Override
   boolean isMultiItem(Method getter) throws Exception {
      return true;
   }
}
