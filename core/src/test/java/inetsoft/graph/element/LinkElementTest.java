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

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A Predecessor written as the plain decimal text of a number matches a numeric Task ID.
 */
@Tag("core")
class LinkElementTest {
   private static final Set<String> IDS = Set.of("1", "2", "3");

   @Test
   void aPlainDecimalMatchesItsIntegralId() {
      assertEquals("1", match("1.0"));
      assertEquals("2", match("2"));
      assertEquals("3", match("+3.00"));
   }

   @Test
   void otherNumberFormsDoNotMatch() {
      // Java's number syntax is not an id: 2d, 1e0, Infinity stay as written
      assertEquals("2d", match("2d"));
      assertEquals("1e0", match("1e0"));
      assertEquals("Infinity", match("Infinity"));
      assertEquals("1.5", match("1.5"));
   }

   private static String match(String predecessor) {
      return LinkElement.matchNumericId(
         new GanttLink(predecessor, "9", GanttLinkType.FS, 0), IDS).predecessor();
   }
}
