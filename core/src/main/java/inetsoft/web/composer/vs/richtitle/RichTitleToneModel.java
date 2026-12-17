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
package inetsoft.web.composer.vs.richtitle;

import inetsoft.uql.viewsheet.internal.richtitle.RunColor;
import inetsoft.uql.viewsheet.internal.richtitle.Tone;

import java.awt.Color;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * A tone's colours in both looks, as {@code #rrggbb}.
 */
public class RichTitleToneModel implements Serializable {
   public RichTitleToneModel(Tone tone) {
      name = tone.getName();
      lightInk = hex(tone.ink(false));
      lightFill = hex(tone.fill(false));
      darkInk = hex(tone.ink(true));
      darkFill = hex(tone.fill(true));
   }

   /**
    * @return the tones in their declared order.
    */
   public static List<RichTitleToneModel> all() {
      List<RichTitleToneModel> list = new ArrayList<>();

      for(Tone tone : Tone.values()) {
         list.add(new RichTitleToneModel(tone));
      }

      return list;
   }

   public String getName() {
      return name;
   }

   public String getLightInk() {
      return lightInk;
   }

   public String getLightFill() {
      return lightFill;
   }

   public String getDarkInk() {
      return darkInk;
   }

   public String getDarkFill() {
      return darkFill;
   }

   private static String hex(Color color) {
      return RunColor.fixed(color).toAttribute();
   }

   private final String name;
   private final String lightInk;
   private final String lightFill;
   private final String darkInk;
   private final String darkFill;
}
