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
package inetsoft.web.wiz.service;

import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The conversation title is stored as the saved asset's description without clobbering one. */
@Tag("core")
class WizVisualizationDescriptionTest {
   private static AssetEntry entry() {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "a/b", null);
   }

   @Test
   void setsDescriptionOnEntryWithNone() {
      AssetEntry e = entry();
      WizVisualizationService.applyDescription(e, "Sales by region");
      assertEquals("Sales by region", e.getProperty("description"));
   }

   @Test
   void keepsExistingDescription() {
      AssetEntry e = entry();
      e.setProperty("description", "hand written");
      WizVisualizationService.applyDescription(e, "Sales by region");
      assertEquals("hand written", e.getProperty("description"));
   }

   @Test
   void ignoresNullAndBlank() {
      AssetEntry e = entry();
      WizVisualizationService.applyDescription(e, null);
      WizVisualizationService.applyDescription(e, "   \n ");
      assertNull(e.getProperty("description"));
      WizVisualizationService.applyDescription(null, "x");
   }

   @Test
   void collapsesLineBreaksAndTrims() {
      AssetEntry e = entry();
      WizVisualizationService.applyDescription(e, "  Sales\n by\r\n region  ");
      assertEquals("Sales by region", e.getProperty("description"));
   }
}
