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
package inetsoft.web.viewsheet.model;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("core")
class VSActiveStatesTest {
   @Test
   void drillTooltipHtmlBecomesFieldValueLines() {
      String html = "<p><b><u>Drill Filter</u></b></p><p><p><b>SUBCATEGORY_NAME</b>: Storage</p><p>" +
         "<i>Select a dimension and click 'Drill Up Filter' to drill up.</i></p>";
      assertEquals("SUBCATEGORY_NAME: Storage", VSActiveStates.plainDrillText(html));
   }

   @Test
   void severalFieldsAreJoined() {
      String html = "<p><b><u>Drill Filter</u></b></p><p><b>A</b>: x</p><p><b>B</b>: y &amp; z</p>";
      assertEquals("A: x; B: y & z", VSActiveStates.plainDrillText(html));
   }
}
