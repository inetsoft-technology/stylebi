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

/**
 * Whether a higher driver value is the good direction, used to seed a badge's rules.
 */
public enum Polarity {
   HIGHER_BETTER("higherBetter"),
   HIGHER_WORSE("higherWorse");

   Polarity(String name) {
      this.name = name;
   }

   /**
    * @return the name written to XML.
    */
   public String getName() {
      return name;
   }

   /**
    * @return the polarity of the name, ignoring case, or null for an unknown name.
    */
   public static Polarity of(String name) {
      for(Polarity polarity : values()) {
         if(polarity.name.equalsIgnoreCase(name)) {
            return polarity;
         }
      }

      return null;
   }

   private final String name;
}
