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
package inetsoft.report.filter;

import inetsoft.graph.internal.LabelValue;
import inetsoft.test.*;
import inetsoft.uql.asset.DateRangeRef;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static inetsoft.test.XTableUtil.date;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The merged axis label of a custom-period Date Comparison when "Only Show Most Recent Date On
 * Axis" is off. The short format of the label is resolved lazily, so the first read of a cell has
 * to give the same text as the later ones: every row of a comparison reads its own cell, and the
 * periods are paired by that text.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DCMergeDatesCellLabelTest {
   @Test
   void firstReadShowsOneMonthForTheSameMonthOfTwoYears() {
      DCMergeDatesCell cell = monthCell("2025-04-01", "2026-04-01");
      DCMergeDatesCell copy = cell.clone();
      String first = text(cell);

      assertEquals("Apr", first);
      assertEquals(first, text(cell));
      assertEquals(first, text(copy));
   }

   @Test
   void differentMonthsKeepBothDates() {
      DCMergeDatesCell cell = monthCell("2024-04-01", "2025-05-01");
      String first = text(cell);

      assertEquals("2024 Apr\n2025 May", first);
      assertEquals(first, text(cell));
   }

   private static String text(DCMergeDatesCell cell) {
      return ((LabelValue) cell.getMergeLabelCell()).getText();
   }

   private static DCMergeDatesCell monthCell(String prior, String latest) {
      DCMergeDatesCell cell =
         new DCMergeDatesCell(false, DateRangeRef.MONTH_DATE_GROUP, null, false);
      cell.addDate(date(prior));
      cell.addDate(date(latest));
      cell.setOriginalDate(date(prior));

      return cell;
   }
}
