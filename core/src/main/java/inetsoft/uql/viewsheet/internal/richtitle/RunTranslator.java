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

import java.util.Locale;

/**
 * Translates the localizable texts of a rich title, by text-ID child, and names the locale its
 * numbers and dates are written in.
 */
@FunctionalInterface
public interface RunTranslator {
   /**
    * A translator that translates nothing.
    */
   RunTranslator NONE = child -> null;

   /**
    * @param child the text-ID child, such as {@code Run.r3}.
    *
    * @return the translation, or null when there is none.
    */
   String translate(String child);

   /**
    * @return the locale numbers and dates are written in, or null for the server's.
    */
   default Locale getLocale() {
      return null;
   }

   /**
    * @param locale the locale to write numbers and dates in, or null for this translator's.
    *
    * @return a translator of the same texts with the locale.
    */
   default RunTranslator in(Locale locale) {
      if(locale == null) {
         return this;
      }

      RunTranslator texts = this;

      return new RunTranslator() {
         @Override
         public String translate(String child) {
            return texts.translate(child);
         }

         @Override
         public Locale getLocale() {
            return locale;
         }
      };
   }
}
