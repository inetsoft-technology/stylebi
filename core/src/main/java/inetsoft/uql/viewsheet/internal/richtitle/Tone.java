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
import java.util.Locale;

/**
 * A named title colour with an ink and a fill for each of the light and dark looks.
 */
public enum Tone {
   GOOD(0x19766D, 0xE0F5F3, 0x3FBFB2, 0x2A4344),
   BAD(0x9D5817, 0xFBEEE2, 0xE8954A, 0x463A31),
   WARNING(0x7D6200, 0xFBF1CC, 0xE8C547, 0x46412F),
   NEUTRAL(0x555555, 0xDEDCD8, 0xCAC4D0, 0x47454C),
   MUTED(0x646464, 0xE4E3E0, 0xA8A5AD, 0x3D3B41);

   Tone(int lightInk, int lightFill, int darkInk, int darkFill) {
      this.lightInk = new Color(lightInk);
      this.lightFill = new Color(lightFill);
      this.darkInk = new Color(darkInk);
      this.darkFill = new Color(darkFill);
   }

   /**
    * The lower-case name written to XML.
    */
   public String getName() {
      return name().toLowerCase(Locale.ROOT);
   }

   /**
    * @return the tone of the name, or null for an unknown name.
    */
   public static Tone of(String name) {
      for(Tone tone : values()) {
         if(tone.getName().equals(name)) {
            return tone;
         }
      }

      return null;
   }

   public Color ink(boolean dark) {
      return dark ? darkInk : lightInk;
   }

   public Color fill(boolean dark) {
      return dark ? darkFill : lightFill;
   }

   private final Color lightInk;
   private final Color lightFill;
   private final Color darkInk;
   private final Color darkFill;
}
