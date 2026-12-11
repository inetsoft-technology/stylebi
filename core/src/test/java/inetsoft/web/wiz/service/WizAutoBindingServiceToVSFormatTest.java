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
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package inetsoft.web.wiz.service;

import inetsoft.uql.XConstants;
import inetsoft.uql.viewsheet.VSFormat;
import inetsoft.web.wiz.model.FieldFormatModel;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * How a /viewsheet/format field-format entry becomes the VSFormat the wizard applies, for the
 * DateFormat type: which of dateSpec and formatSpec ends up as the pattern.
 */
@Tag("core")
class WizAutoBindingServiceToVSFormatTest {
   private static FieldFormatModel date(String formatSpec, String dateSpec) {
      FieldFormatModel model = new FieldFormatModel();
      model.setFormat(XConstants.DATE_FORMAT);
      model.setFormatSpec(formatSpec);
      model.setDateSpec(dateSpec);
      return model;
   }

   // Bug #76130: "Format the order date as MM/DD/YYYY" sent DateFormat + formatSpec "MM/dd/yyyy" with
   // no dateSpec, and the null dateSpec replaced the pattern, so the axis fell back to yyyy-MM-dd.
   @Test
   void aDatePatternWithNoDateSpecIsKeptAsACustomPattern() {
      VSFormat fmt = WizAutoBindingService.toVSFormat("Year(ORDER_DATE)", date("MM/dd/yyyy", null));

      assertEquals(XConstants.DATE_FORMAT, fmt.getFormatValue());
      assertEquals("MM/dd/yyyy", fmt.getFormatExtentValue());
   }

   @Test
   void aDatePatternWithABlankDateSpecIsKeptAsACustomPattern() {
      VSFormat fmt = WizAutoBindingService.toVSFormat("Order Date", date("MM/dd/yyyy", "  "));

      assertEquals("MM/dd/yyyy", fmt.getFormatExtentValue());
   }

   @Test
   void customDateSpecIsMatchedCaseInsensitively() {
      VSFormat fmt = WizAutoBindingService.toVSFormat("Order Date", date("dd.MM.yyyy", "custom"));

      assertEquals("dd.MM.yyyy", fmt.getFormatExtentValue());
   }

   @Test
   void customDateSpecKeepsThePattern() {
      VSFormat fmt = WizAutoBindingService.toVSFormat("Order Date", date("yyyy/MM", "Custom"));

      assertEquals("yyyy/MM", fmt.getFormatExtentValue());
   }

   @Test
   void aNamedDateSpecBecomesThePattern() {
      VSFormat fmt = WizAutoBindingService.toVSFormat("Order Date", date(null, "SHORT"));

      assertEquals(XConstants.DATE_FORMAT, fmt.getFormatValue());
      assertEquals("SHORT", fmt.getFormatExtentValue());
   }

   @Test
   void aDateFormatWithNeitherSpecTakesTheDefaultPattern() {
      VSFormat fmt = WizAutoBindingService.toVSFormat("Order Date", date(null, null));

      assertEquals(XConstants.DATE_FORMAT, fmt.getFormatValue());
      assertNull(fmt.getFormatExtentValue());
   }
}
