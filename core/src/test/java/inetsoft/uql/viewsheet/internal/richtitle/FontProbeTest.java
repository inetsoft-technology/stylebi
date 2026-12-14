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

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.awt.*;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class FontProbeTest {
   @Test
   void aLogicalFontIsNotMissingButAnUnregisteredOneIs() throws Exception {
      FontProbe probe = FontProbe.java2d();

      assertFalse(probe.isMissing(new Font("SansSerif", Font.PLAIN, 12)));
      assertFalse(probe.isMissing(new Font("Serif", Font.PLAIN, 12)));
      assertTrue(probe.isMissing(lato()));
   }

   @Test
   void anUnknownFontIsMissing() {
      assertTrue(FontProbe.java2d().isMissing(new Font("NoSuchFontXyz", Font.PLAIN, 12)));
   }

   @Test
   void undrawableCharactersAreDistinctInOrder() throws Exception {
      FontProbe probe = FontProbe.java2d();

      assertArrayEquals(new int[] { 0x25B2, 0x2605 },
                        probe.undrawable(lato(), "Revenue ▲ 12% ★ • ▲"));
      assertEquals(0, probe.undrawable(lato(), null).length);
   }

   private static Font lato() throws Exception {
      try(InputStream in = FontProbeTest.class.getClassLoader().getResourceAsStream(
         "inetsoft/web/resources/css/font/lato-regular-webfont.ttf"))
      {
         return Font.createFont(Font.TRUETYPE_FONT, in).deriveFont(12f);
      }
   }
}
