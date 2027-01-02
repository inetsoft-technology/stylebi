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
package inetsoft.uql.viewsheet.internal;

import inetsoft.graph.data.DataSet;
import inetsoft.report.filter.DCMergeDatesCell;
import inetsoft.test.*;
import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.DateRangeRef;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The merged date cells of a custom period comparison carry their position within the periods,
 * through the real chart pipeline: the rows of one position are the ones the chart draws at one
 * place on the date axis.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  DcInMemoryViewsheetFixture.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DateComparisonMergedCellPositionTest {
   private final DcInMemoryViewsheetFixture fixture = new DcInMemoryViewsheetFixture();

   @BeforeEach
   void setUp() {
      fixture.setUp();
   }

   @AfterEach
   void tearDown() {
      fixture.tearDown();
   }

   @Test
   void monthsOfTwoPeriodsShareAPosition() throws Exception {
      assertEquals(
         Map.of("2025-04-01", 1, "2025-05-01", 2, "2025-06-01", 3,
                "2026-04-01", 1, "2026-05-01", 2, "2026-06-01", 3),
         positions(DateComparisonInfo.MONTH, DateComparisonInfo.VALUE,
                   range("2025-04-01", "2025-06-30"), range("2026-04-01", "2026-06-30")));
   }

   @Test
   void differentMonthsOfOneYearSharePositions() throws Exception {
      assertEquals(
         Map.of("2026-01-01", 1, "2026-02-01", 2, "2026-04-01", 1, "2026-05-01", 2),
         positions(DateComparisonInfo.MONTH, DateComparisonInfo.VALUE,
                   range("2026-01-01", "2026-02-28"), range("2026-04-01", "2026-05-31")));
   }

   /** The weeks of one position start on different dates. */
   @Test
   void weeksOfThreePeriodsShareAPosition() throws Exception {
      Map<String, Integer> positions =
         positions(DateComparisonInfo.WEEK, DateComparisonInfo.VALUE,
                   range("2024-06-02", "2024-06-15"), range("2025-06-01", "2025-06-14"),
                   range("2026-06-07", "2026-06-20"));

      assertEquals(Map.of("2024-06-02", 1, "2024-06-09", 2, "2025-06-01", 1, "2025-06-08", 2,
                          "2026-06-07", 1, "2026-06-14", 2), positions);
   }

   /**
    * February and March are in both periods. A row belongs to the first of them, and its position
    * is the one within that period, not the one the same date has in the other.
    */
   @Test
   void overlappingPeriodsTakeThePositionFromTheCell() throws Exception {
      assertEquals(
         Map.of("2026-01-01", 1, "2026-02-01", 2, "2026-03-01", 3, "2026-04-01", 3),
         positions(DateComparisonInfo.MONTH, DateComparisonInfo.VALUE,
                   range("2026-01-01", "2026-03-31"), range("2026-02-01", "2026-04-30")));
   }

   /**
    * Whole years by week, with periods that don't overlap: the week starting 2025-12-28 holds days
    * of both years, so it is the last position of 2025 and the first of 2026. The first week of
    * 2025 starts before its period.
    */
   @Test
   void aWeekAcrossTwoYearsHasAPositionInEach() throws Exception {
      List<String> rows = rows(DateComparisonInfo.WEEK, DateComparisonInfo.VALUE,
                               range("2025-01-01", "2025-12-31"),
                               range("2026-01-01", "2026-12-31"));

      assertEquals(List.of("2025-12-28=1", "2025-12-28=53"),
                   rows.stream().filter(row -> row.startsWith("2025-12-28=")).toList(),
                   rows.toString());
      assertTrue(rows.contains("2024-12-29=1"), rows.toString());
   }

   /** With only the change shown, the first period has no rows of its own on the axis. */
   @Test
   void changeOnlyKeepsThePositions() throws Exception {
      Map<String, Integer> positions =
         positions(DateComparisonInfo.MONTH, DateComparisonInfo.CHANGE,
                   range("2025-04-01", "2025-06-30"), range("2026-04-01", "2026-06-30"));

      assertEquals(Integer.valueOf(1), positions.get("2026-04-01"), positions.toString());
      assertEquals(Integer.valueOf(3), positions.get("2026-06-01"), positions.toString());
   }

   /** An interval level below all, which builds the positions from the interval's ranges. */
   @Test
   void positionsFollowTheAxisForIntervalRanges() throws Exception {
      intervalLevel = DateComparisonInfo.MONTH;
      List<String> rows = rows(DateComparisonInfo.DAY, DateComparisonInfo.VALUE,
                               range("2025-06-01", "2025-06-03"),
                               range("2026-06-01", "2026-06-03"));

      assertEquals(List.of("2025-06-01=1", "2025-06-02=2", "2025-06-03=3",
                           "2026-06-01=1", "2026-06-02=2", "2026-06-03=3"), rows);
   }

   @Test
   void theLabelCellAndTheCloneReadTheOuterPosition() {
      DCMergeDatesCell cell =
         new DCMergeDatesCell(false, DateRangeRef.MONTH_DATE_GROUP, null, false);
      cell.addDate(toDate(LocalDate.of(2026, 6, 1)));
      DCMergeDatesCell label = cell.getMergeLabelCell();
      cell.setPosition(6);

      assertEquals(6, label.getPosition());
      assertEquals(6, cell.clone().getPosition());
      assertEquals(6, label.clone().getPosition());
      assertEquals(6, label.getMergeLabelCell().getPosition());

      // the position takes no part in equality, which decides how rows are grouped and drawn
      DCMergeDatesCell other = cell.clone();
      other.setPosition(7);
      assertEquals(cell, other);
      assertEquals(cell.hashCode(), other.hashCode());
      assertEquals(cell.toString(), other.toString());
   }

   /** Position of each row's own date; a date must not have two. */
   private Map<String, Integer> positions(int granularity, int option, LocalDate[]... periods)
      throws Exception
   {
      Map<String, Integer> result = new TreeMap<>();

      for(String row : rows(granularity, option, periods)) {
         String[] parts = row.split("=");
         assertNull(result.put(parts[0], Integer.valueOf(parts[1])), row);
      }

      return result;
   }

   /**
    * The {@code date=position} of each row of the chart, sorted, after checking that two rows have
    * the same position exactly when they are at the same place on the date axis.
    */
   private List<String> rows(int granularity, int option, LocalDate[]... periods)
      throws Exception
   {
      DataSet data = fixture.chart(custom(granularity, option, periods),
                                   XConstants.YEAR_DATE_GROUP, LocalDate.of(2024, 1, 1),
                                   LocalDate.of(2027, 1, 1), day -> 1).getData();
      List<DCMergeDatesCell> cells = new ArrayList<>();

      for(int r = 0; r < data.getRowCount(); r++) {
         for(int c = 0; c < data.getColCount(); c++) {
            if(data.getData(c, r) instanceof DCMergeDatesCell cell) {
               cells.add(cell);
            }
         }
      }

      assertEquals(data.getRowCount(), cells.size(), "one merged date cell per row");
      List<String> result = new ArrayList<>();

      for(DCMergeDatesCell cell : cells) {
         for(DCMergeDatesCell other : cells) {
            assertEquals(cell.getPosition() == other.getPosition(),
                         cell.getScaleValue().equals(other.getScaleValue()),
                         cell + " " + other);
         }

         Date date = (Date) cell.getOriginalData();
         result.add(date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate() + "=" +
                    cell.getPosition());
      }

      Collections.sort(result);
      return result;
   }

   private int intervalLevel = DateComparisonInfo.ALL;

   private DateComparisonInfo custom(int granularity, int option, LocalDate[]... periods) {
      DateComparisonInfo dc = new DateComparisonInfo();
      List<DatePeriod> list = new ArrayList<>();

      for(LocalDate[] period : periods) {
         list.add(new DatePeriod(toDate(period[0]), toDate(period[1])));
      }

      CustomPeriods custom = new CustomPeriods();
      custom.setDatePeriods(list);
      dc.setDateComparisonPeriods(custom);

      DateComparisonInterval interval = new DateComparisonInterval();
      interval.setLevel(intervalLevel);
      interval.setGranularity(granularity);
      dc.setDateComparisonInterval(interval);
      dc.setComparisonOption(option);

      return dc;
   }

   private static LocalDate[] range(String start, String end) {
      return new LocalDate[] { LocalDate.parse(start), LocalDate.parse(end) };
   }

   private static Date toDate(LocalDate day) {
      return Date.from(day.atStartOfDay(ZoneId.systemDefault()).toInstant());
   }
}
