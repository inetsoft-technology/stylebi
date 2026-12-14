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
 * Translates the localizable texts of a rich title, by text-ID child.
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
}
