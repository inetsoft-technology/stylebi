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

import com.inetsoft.build.tern.TernClass;
import com.inetsoft.build.tern.TernConstructor;

/**
 * This class create texture frame gradating orientation.
 *
 * @version 10.0
 * @author InetSoft Technology Corp
 */
@TernClass(url = "#cshid=OrientationTextureFrame")
public class OrientationTextureFrame extends LinearTextureFrame {
   /**
    * Create a texture frame.
    */
   public OrientationTextureFrame() {
   }

   /**
    * Create a texture frame.
    * @param field field to get value to map to textures.
    */
   @TernConstructor
   public OrientationTextureFrame(String field) {
      this();
      setField(field);
   }

   /**
    * Get the texture at the ratio.
    * @param ratio the value between 0 and 1,
    * and is the position of the value in a linear scale.
    */
   @Override
   protected GTexture getTexture(double ratio) {
      if(isModernLinear()) {
         ratio = ramp(ratio);
         // returned by identity (never a copy): the Excel exporter and the pattern lookup match
         // the built-in tiles by reference
         return modeTexture(TILES[orientationIndex(ratio)]);
      }

      // classic: today's output, no clamp of the ratio; only a NaN is mapped to 1
      ratio = Double.isNaN(ratio) ? 1 : ratio;
      return new GTexture(3, -0.5 * ratio * Math.PI, 1);
   }

   // plus marks, rings, diamonds, open squares, small checker (ink 13 % to 50 %)
   private static final GTexture[] TILES = {
      GTexture.PATTERN_8, GTexture.PATTERN_6, GTexture.PATTERN_16, GTexture.PATTERN_11,
      GTexture.PATTERN_3
   };
   private static final long serialVersionUID = 1L;
}
