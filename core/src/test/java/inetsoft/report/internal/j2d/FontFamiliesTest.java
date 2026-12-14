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

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.awt.*;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class FontFamiliesTest {
   @Test
   void resolvableKeepsOrderAndDropsStandIns() {
      String[] result = FontFamilies.resolvable(
         new String[] { "Arial", "Lato", "SansSerif", "Dialog", "Brand Sans" },
         name -> "Lato".equals(name));

      assertArrayEquals(new String[] { "Arial", "SansSerif", "Dialog", "Brand Sans" }, result);
   }

   @Test
   void java2dStandIns() {
      assertTrue(FontFamilies.isStandIn("NoSuchFontXyz"));
      assertTrue(FontFamilies.isStandIn(null));
      assertTrue(FontFamilies.isStandIn("  "));

      for(String logical : new String[] { "Dialog", "DialogInput", "Serif", "SansSerif",
                                          "Monospaced" })
      {
         assertFalse(FontFamilies.isStandIn(logical), logical);
      }
   }

   @Test
   void caseNeverMakesAStandIn() {
      assertFalse(FontFamilies.isStandIn("dialog"));
      assertFalse(FontFamilies.isStandIn("SANSSERIF"));

      String first = Arrays.stream(GraphicsEnvironment.getLocalGraphicsEnvironment()
                                      .getAvailableFontFamilyNames())
         .filter(n -> !FontFamilies.isStandIn(n))
         .findFirst().orElse(null);

      if(first != null) {
         assertFalse(FontFamilies.isStandIn(first.toUpperCase()));
         assertFalse(FontFamilies.isStandIn(first.toLowerCase()));
      }
   }

   @Test
   void aLaterRegistrationIsSeen() {
      AtomicInteger calls = new AtomicInteger();
      String[] a = { "Arial", "Lato" };
      String[] b = { "Arial", "Lato", "NewFamily" };
      FontFamilies families = new FontFamilies(
         () -> calls.getAndIncrement() < 2 ? a.clone() : b.clone(), name -> false);

      String[] first = families.get();
      String[] second = families.get();
      String[] third = families.get();

      assertSame(first, second);
      assertFalse(List.of(first).contains("NewFamily"));
      assertTrue(List.of(third).contains("NewFamily"));
   }
}
