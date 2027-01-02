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
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.asset.DateRangeRef;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static inetsoft.test.XTableUtil.date;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The labels of a custom-period Date Comparison chart when "Only Show Most Recent Date On Axis" is
 * off. A position is shortened to its month ('Apr') only if no other position would read the same.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DCMergeDateFilterLabelTest {
   @Test
   void repeatedMonthKeepsFullDatesOnAllPositions() {
      Map<GroupTuple, DCMergeDatesCell> group = group(
         DateRangeRef.MONTH_DATE_GROUP,
         position("2025-04-01", "2026-04-01"),
         position("2025-07-01"),
         position("2026-07-01"));

      List<DCMergeDatesCell> cells =
         cells(group, true, "2025-04-01", "2026-04-01", "2025-07-01", "2026-07-01");

      assertEquals(List.of("2025 Apr\n2026 Apr", "2025 Apr\n2026 Apr", "2025 Jul", "2026 Jul"),
                   texts(cells));

      // the axis layout asks the label cell, not the cell of the row.
      for(DCMergeDatesCell cell : cells) {
         assertNull(cell.getShortLabelFormat());
         assertNull(cell.getMergeLabelCell().getShortLabelFormat());
      }
   }

   @Test
   void distinctMonthsStayShort() {
      Map<GroupTuple, DCMergeDatesCell> group = group(
         DateRangeRef.MONTH_DATE_GROUP,
         position("2025-04-01", "2026-04-01"),
         position("2025-05-01", "2026-05-01"));

      List<DCMergeDatesCell> cells =
         cells(group, true, "2025-04-01", "2026-04-01", "2025-05-01", "2026-05-01");

      // checked before the texts are read, which changes what a new label cell reports.
      assertNotNull(cells.get(0).getMergeLabelCell().getShortLabelFormat());
      assertEquals(List.of("Apr", "Apr", "May", "May"), texts(cells));
   }

   @Test
   void onlyDatesInTheDataCountAndTheMarkIsReassigned() {
      Map<GroupTuple, DCMergeDatesCell> group = group(
         DateRangeRef.MONTH_DATE_GROUP,
         position("2025-07-01"),
         position("2026-07-01"));

      assertEquals(List.of("2025 Jul", "2026 Jul"),
                   texts(cells(group, true, "2025-07-01", "2026-07-01")));
      // the same cells over data without the second year, as with a brushed subset.
      assertEquals(List.of("Jul"), texts(cells(group, true, "2025-07-01")));
   }

   @Test
   void repeatedQuarterKeepsFullDates() {
      Map<GroupTuple, DCMergeDatesCell> group = group(
         DateRangeRef.QUARTER_DATE_GROUP,
         position("2025-07-01"),
         position("2026-07-01"));

      for(DCMergeDatesCell cell : cells(group, true, "2025-07-01", "2026-07-01")) {
         assertNull(cell.getMergeLabelCell().getShortLabelFormat());
      }
   }

   @Test
   void crosstabLabelsAreNotChanged() {
      Map<GroupTuple, DCMergeDatesCell> group = group(
         DateRangeRef.MONTH_DATE_GROUP,
         position("2025-07-01"),
         position("2026-07-01"));

      assertEquals(List.of("Jul", "Jul"),
                   texts(cells(group, false, "2025-07-01", "2026-07-01")));
   }

   private static String[] position(String... dates) {
      return dates;
   }

   private static Map<GroupTuple, DCMergeDatesCell> group(int level, String[]... positions) {
      Map<GroupTuple, DCMergeDatesCell> group = new HashMap<>();

      for(String[] position : positions) {
         DCMergeDatesCell cell = new DCMergeDatesCell(false, level, null, false);

         for(String value : position) {
            cell.addDate(utilDate(value));
            GroupTuple tuple = new GroupTuple();
            tuple.addValue("range");
            tuple.addValue(utilDate(value));
            group.put(tuple, cell);
         }
      }

      return group;
   }

   /**
    * Get the merge cells read from a table holding a row for each of the dates.
    */
   private static List<DCMergeDatesCell> cells(Map<GroupTuple, DCMergeDatesCell> group,
                                               boolean chart, String... dates)
   {
      Object[][] data = new Object[dates.length + 1][];
      data[0] = new Object[] { "range", "date" };

      for(int i = 0; i < dates.length; i++) {
         data[i + 1] = new Object[] { "range", utilDate(dates[i]) };
      }

      DCMergeDateFilter filter =
         new DCMergeDateFilter(new DefaultTableLens(data), 1, 0, group, chart);
      List<DCMergeDatesCell> cells = new ArrayList<>();

      for(int r = 1; r <= dates.length; r++) {
         cells.add((DCMergeDatesCell) filter.getObject(r, 1));
      }

      return cells;
   }

   private static List<String> texts(List<DCMergeDatesCell> cells) {
      return cells.stream()
         .map(c -> ((LabelValue) c.getMergeLabelCell()).getText())
         .toList();
   }

   private static Date utilDate(String value) {
      return new Date(date(value).getTime());
   }
}
