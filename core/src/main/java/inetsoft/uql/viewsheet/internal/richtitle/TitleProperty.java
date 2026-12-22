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

import inetsoft.uql.XFormatInfo;

import java.awt.Font;

/**
 * A property of a rich title, one of its cells or one of its runs that a script can set.
 */
public enum TitleProperty {
   VALUE("value", Object.class, true),
   DRIVER("driver", Object.class, true),
   VISIBLE("visible", Boolean.class, false),
   COLOR("color", RunColor.class, false),
   FONT("font", Font.class, false),
   FORMAT("format", XFormatInfo.class, false),
   NULL_TEXT("nullText", String.class, false),
   SHAPE("shape", SymbolShape.class, false),
   TOOLTIP("tooltip", Object.class, true),
   POLARITY("polarity", Polarity.class, false),
   SHOW_STATE_WORD("showStateWord", Boolean.class, false),
   TARGET("target", Object.class, true),
   TRACK("track", RunColor.class, false),
   // before the foreground: a box the background makes has padding, the foreground's has none
   BACKGROUND("background", RunColor.class, false),
   FOREGROUND("foreground", RunColor.class, false),
   MAX_LINES("maxLines", Integer.class, false),
   ALT_TEXT("altText", Object.class, false);

   TitleProperty(String name, Class<?> type, boolean nullMissing) {
      this.name = name;
      this.type = type;
      this.nullMissing = nullMissing;
   }

   /**
    * @return the name used in scripts.
    */
   public String getName() {
      return name;
   }

   /**
    * @return true if a null means "no value"; otherwise a null goes back to the design.
    */
   public boolean isNullMissing() {
      return nullMissing;
   }

   /**
    * @return the property of the script name, or null for an unknown name.
    */
   public static TitleProperty of(String name) {
      for(TitleProperty prop : values()) {
         if(prop.name.equals(name)) {
            return prop;
         }
      }

      return null;
   }

   /**
    * @return true if the value is null, a marker or of the property's model type.
    */
   boolean accepts(Object value) {
      return value == null || value == RichTitle.INHERIT || type.isInstance(value) ||
         this == POLARITY && value == RichTitle.NO_POLARITY;
   }

   private final String name;
   private final Class<?> type;
   private final boolean nullMissing;
}
