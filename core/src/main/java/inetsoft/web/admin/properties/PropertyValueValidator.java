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
package inetsoft.web.admin.properties;

import inetsoft.util.Catalog;

import java.security.Principal;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.Set;

/**
 * The values accepted for the server properties that have a restricted form, for the places that
 * write a property by name. Other properties are not checked. The name may be qualified by an
 * organization ({@code inetsoft.org.<id>.<name>}). A null or empty value removes or clears the
 * property and is always accepted.
 */
public final class PropertyValueValidator {
   private PropertyValueValidator() {
   }

   /**
    * Get why a value can't be stored in a property.
    *
    * @return the message for the user, or null if the value is accepted.
    */
   public static String findProblem(String name, String value, Principal user) {
      if(name == null || value == null || value.trim().isEmpty()) {
         return null;
      }

      String text = value.trim();

      if(DATE_FORMATS.stream().anyMatch(property -> isProperty(name, property))) {
         if(!isDatePattern(text)) {
            return Catalog.getCatalog(user)
               .getString("em.properties.invalidDatePattern", name, text);
         }
      }
      else if(isProperty(name, LOGIN_AS) && !LOGIN_AS_VALUES.contains(text.toLowerCase(Locale.ROOT))) {
         return Catalog.getCatalog(user).getString("em.properties.invalidLoginAs", name, text);
      }

      return null;
   }

   /**
    * Get the value to store for an accepted value. A date format is stored without surrounding
    * spaces, which a named style doesn't survive. Login As is only enabled by exactly "on".
    */
   public static String canonicalize(String name, String value) {
      if(name == null || value == null || value.trim().isEmpty()) {
         return value;
      }

      if(DATE_FORMATS.stream().anyMatch(property -> isProperty(name, property))) {
         return value.trim();
      }

      if(isProperty(name, LOGIN_AS) &&
         LOGIN_AS_VALUES.contains(value.trim().toLowerCase(Locale.ROOT)))
      {
         return value.trim().toLowerCase(Locale.ROOT);
      }

      return value;
   }

   private static boolean isProperty(String name, String property) {
      String lower = name.trim().toLowerCase(Locale.ROOT);
      return lower.equals(property) ||
         lower.startsWith("inetsoft.org.") && lower.endsWith("." + property);
   }

   private static boolean isDatePattern(String pattern) {
      if(NAMED_STYLES.contains(pattern.toLowerCase(Locale.ROOT))) {
         return true;
      }

      try {
         new SimpleDateFormat().applyPattern(pattern);
         return true;
      }
      catch(IllegalArgumentException e) {
         return false;
      }
   }

   private static final Set<String> DATE_FORMATS =
      Set.of("format.date", "format.time", "format.date.time");
   private static final Set<String> NAMED_STYLES = Set.of("full", "long", "medium", "short");
   private static final String LOGIN_AS = "login.loginas";
   private static final Set<String> LOGIN_AS_VALUES = Set.of("on", "off", "false");
}
