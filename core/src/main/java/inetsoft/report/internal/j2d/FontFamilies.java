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
package inetsoft.report.internal.j2d;

import java.awt.*;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The font family names the server can resolve, and the rule that tells a name
 * the server cannot resolve.
 */
public final class FontFamilies {
   public FontFamilies(Supplier<String[]> raw, Predicate<String> standIn) {
      this.raw = raw;
      this.standIn = standIn;
   }

   /**
    * Check if the name is one the server draws with the Dialog font instead.
    * A null or blank name is a stand-in; the logical families never are.
    */
   public static boolean isStandIn(String name) {
      if(name == null || name.isBlank()) {
         return true;
      }

      if(LOGICAL.contains(name.toLowerCase(Locale.ROOT))) {
         return false;
      }

      return Font.DIALOG.equalsIgnoreCase(new Font(name, Font.PLAIN, 12).getFamily());
   }

   /**
    * Get the names for which the predicate is false, in order.
    */
   public static String[] resolvable(String[] families, Predicate<String> standIn) {
      return Arrays.stream(families).filter(standIn.negate()).toArray(String[]::new);
   }

   /**
    * Get the resolvable families, recomputed only when the raw list changes.
    */
   public synchronized String[] get() {
      String[] current = raw.get();

      if(last == null || !Arrays.equals(last, current)) {
         last = current;
         result = resolvable(current, standIn);
      }

      return result;
   }

   private static final Set<String> LOGICAL =
      Set.of("dialog", "dialoginput", "serif", "sansserif", "monospaced");
   private final Supplier<String[]> raw;
   private final Predicate<String> standIn;
   private String[] last;
   private String[] result;
}
