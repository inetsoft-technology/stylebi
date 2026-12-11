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
package inetsoft.graph.element;

/**
 * The kind of a Gantt task dependency: which end of the predecessor drives which end of
 * the successor (F = finish, S = start).
 */
public enum GanttLinkType {
   FS, SS, FF, SF;

   /**
    * Gets the type for a two letter code, case-insensitive.
    *
    * @param text     the code, may be null.
    * @param fallback the type to return when the text is not a type code.
    */
   public static GanttLinkType of(String text, GanttLinkType fallback) {
      if(text != null) {
         String code = text.trim();

         for(GanttLinkType type : values()) {
            if(type.name().equalsIgnoreCase(code)) {
               return type;
            }
         }
      }

      return fallback;
   }
}
