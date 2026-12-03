/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

package inetsoft.report.script.formula;

import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.XTable;
import inetsoft.uql.asset.DateRangeRef;
import inetsoft.uql.util.DefaultTable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.Locale;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
public class FormulaFunctionsTest {
   /**
    * test fixData with array
    */
   @ParameterizedTest
   @MethodSource("provideFixDataTestCases")
   void testFixDataWithArrays(Object input, Object expected) {
      if(input instanceof Object[] && expected instanceof Object[]) {
         assertArrayEquals((Object[])expected, (Object[])FormulaFunctions.fixData(input));
      }
      else {
         assertEquals(expected, FormulaFunctions.fixData(input));
      }
   }

   private static Stream<Arguments> provideFixDataTestCases() {
      return Stream.of(
         //Test case 1: with an array of objects and an array of objects
         Arguments.of(new Object[] {"banana", "apple", "cherry"}, new Object[]{"banana", "apple", "cherry"}),
         //Test case 2: with an array of objects and a string
         Arguments.of(new Object[] {"apple"}, "apple"),
         //Test case 3: with an array of objects and an array of objects
         Arguments.of(new Object[] {null}, new Object[] {null}),
         //Test case 4: with a string and a string
         Arguments.of("test1", "test1"),
         //Test case 5: with a null and an empty string
         Arguments.of(null,"")
      );
   }

   /**
    * test mapList with array
    */
   @ParameterizedTest
   @MethodSource("provideMapListArrayTestCases")
   void testMapListWithArray(Object arrObj, Object mappingObj, String options, Object[] expected) {
      Object result = FormulaFunctions.mapList(arrObj, mappingObj, options);
      assertArrayEquals(expected, (Object[]) result);
   }

   private static Stream<Arguments> provideMapListArrayTestCases() {
      return Stream.of(
         Arguments.of(
            new Object[]{"a", "b", "c", "c"},
            new Object[]{new String[]{"a", "b"}, "aAndb"},
            "others=leaveothers,sort=asc,distinct=true",
            new Object[]{"aAndb", "c"}
         ),
         Arguments.of(
            new Object[]{"a", "b", "c", "d"},
            new Object[]{new String[]{"a"}, "isA"},
            "manualvalues=isA;Others,sortotherslast=true",
            new Object[]{"isA", "Others"}
         )
      );
   }

   /**
    * test mapList with date array
    */
   @ParameterizedTest
   @MethodSource("provideMapListDateArrayTestCases")
   void testMapListWithDateArray(Object[] dateArray, Object mappingObj, String options, Object[] expected) {
      Object result = FormulaFunctions.mapList(dateArray, mappingObj, options);
      assertArrayEquals(expected, (Object[]) result);
   }

   private static Stream<Arguments> provideMapListDateArrayTestCases() {
      // Create an array of dates
      Object[] dateArray1 = {
         new Date(2021 - 1900, 0, 1),
         new Date(2023 - 1900, 5, 15),
         new Date(2025 - 1900, 11, 31),
         new Date(2026 - 1900, 9, 20)
      };
      // Clone the date array
      Object[] dateArray2 = dateArray1.clone();
      Object[] dateArray3 = dateArray1.clone();

      // Create an object that contains a date array and a string
      Object mappingDateObj = new Object[] {
         new Object[] {
            new Date(2021 - 1900, 0, 1),
            new Date(2025 - 1900, 11, 31)},
            "2001 and 2025"
      };

      return Stream.of(
         // Test case 1: Sort by descending order, group others, and leave others
         Arguments.of(dateArray1, mappingDateObj,
                      "others=groupothers,sort=desc",
                      new Object[]{"Others", "2001 and 2025"}),
         // Test case 2: Round to year, interval of 2.0, leave others, and not a timeseries
         Arguments.of(dateArray2, mappingDateObj,
                      "rounddate=year,interval=2.0,others=leaveothers,timeseries=false",
                      new Object[]{ new Date(2022 - 1900, 0, 1),
                                    new Date(2026 - 1900, 0, 1),
                                    "2001 and 2025"}),
         // Test case 3: Sort by month, leave others, and return the number of months and days
         Arguments.of(dateArray3, mappingDateObj,
                      "sort=false,date=month,others=leaveothers",
                      new Object[]{ "2001 and 2025",6, 10 })
      );
   }

   @Test
   void testMapListWithXTable() {
      DefaultTableLens table1 = table.clone();
      DefaultTableLens table2 = table.clone();

      Object mappingDateObj = new Object[] { new Object[] {
                        new Date(2021 - 1900, 0, 1),
                        new Date(2025 - 1900, 11, 31)},
                        "2001 and 2025" };

      //test top2 and group others together is false, sot=none, others=leaveOthers, year level
      Object res2 = FormulaFunctions.mapList(table1, mappingDateObj,
                                             "field=date,sort=desc,sort2=desc,sorton=id," +
                                                "maxrows=2,rounddate=year,interval=1.0,others=leaveothers");
      assertArrayEquals(new Object[]{new Date(2026 - 1900, 0, 1),
                                     new Date(2023 - 1900, 0, 1)}, (Object[])res2);


      //test top3 and groupothers is true, sot=asc, others=groupothers, month level and interval is 2
      String options3 = "field=date,remainder=Others ,sortotherslast=true,sort=desc," +
         "sort2=asc,sorton=id,maxrows=3,rounddate=month, interval=2.0,others=leaveothers";
      Object res3 = FormulaFunctions.mapList(table2, mappingDateObj, options3  );

      assertArrayEquals(new Object[]{new Date(2023 - 1900, 4, 1),
                                     new Date(2026 - 1900, 8, 1),"2001 and 2025"}, (Object[])res3);
   }

   @Test
   void testMapListThrowExceptionWhenNoField() {
      DefaultTableLens table1 = table.clone();
      Object mappingDateObj = new Object[] { new Object[] {
         new Date(2021 - 1900, 0, 1),
         new Date(2025 - 1900, 11, 31)},
                                             "2001 and 2025" };

      RuntimeException exception = assertThrows(RuntimeException.class, () ->
         FormulaFunctions.mapList(table1, mappingDateObj, "sort=desc,sort2=desc,sorton=id,sorton2=id"));

      assertEquals("mapList: field is required for table", exception.getMessage());
   }

   /**
    * test mapList with manual values
    */
   @Test
   void testMapListWithManualValues() {
      DefaultTableLens table1 = table.clone();

      Object mappingDateObj = new Object[] { new Object[] {
         new Date(2021 - 1900, 0, 1),
         new Date(2025 - 1900, 11, 31)},
                                             "isEqualTo20210101" };

      String options = "field=date,manualvalues=2023-01-01 00^_^00^_^00;isEqualTo20210101;2026-01-01 00^_^00," +
         "remainder=Others,sortotherslast=true,sorton=id,maxrows=3,rounddate=year,interval=1.0,others=leaveothers";

      Object res1 = FormulaFunctions.mapList(table1, mappingDateObj, options);

      assertArrayEquals(new Object[]{new Date(2023 - 1900, 0, 1),"isEqualTo20210101",
                                     new Date(2026 - 1900, 0, 1)}, (Object[])res1);
   }

   /**
    * test toList with manual values
    */
   @Test
   void testToListWithManualValues() {
      DefaultTableLens table1 = table.clone();
      Object res1 = FormulaFunctions.toList(table1,
                                            "field=name,manualvalues=c;a;b,sorton=id,maxrows=3");

      assertArrayEquals(new Object[]{"c","a","b"}, (Object[])res1);
   }

   /**
    * test toList with omitted (null) options argument (#75609). A calc-table
    * cell script may call toList(arr) with no options; under GraalJS the missing
    * String argument reaches toList as null, which must be treated as no options
    * rather than throwing a NullPointerException.
    */
   @Test
   void testToListWithNullOptions() {
      Object res = FormulaFunctions.toList(new Object[]{"c", "a", "b", "a"}, null);
      assertArrayEquals(new Object[]{"a", "b", "c"}, (Object[]) res);
   }

   private static Date dt(int y, int m, int d, int h, int mi, int s) {
      return Date.from(LocalDateTime.of(y, m, d, h, mi, s).atZone(ZoneId.systemDefault())
                          .toInstant());
   }

   private static Date dt(int y, int m, int d) {
      return dt(y, m, d, 0, 0, 0);
   }

   // sort, distinct, nonull and maxrows options of toList on a plain array
   private static Stream<Arguments> provideToListOptionTestCases() {
      Object[] nums = { 3, 1, 2, 3 };
      Object[] four = { 4, 1, 3, 2 };
      Object[] strs = { "b", null, "a" };

      return Stream.of(
         // default is sort=asc, distinct=true
         Arguments.of(nums, "", new Object[] { 1, 2, 3 }),
         Arguments.of(nums, "sort=desc", new Object[] { 3, 2, 1 }),
         Arguments.of(nums, "sort=false", new Object[] { 3, 1, 2 }),
         Arguments.of(nums, "distinct=false", new Object[] { 1, 2, 3, 3 }),
         Arguments.of(nums, "distinct=false,sort=false", new Object[] { 3, 1, 2, 3 }),
         Arguments.of(nums, "distinct=false,sort=desc", new Object[] { 3, 3, 2, 1 }),
         // an unknown sort value sorts ascending
         Arguments.of(nums, "sort=bad", new Object[] { 1, 2, 3 }),
         // null sorts first, nonull removes it
         Arguments.of(strs, "sort=asc", new Object[] { null, "a", "b" }),
         Arguments.of(strs, "sort=desc", new Object[] { "b", "a", null }),
         Arguments.of(strs, "nonull=true", new Object[] { "a", "b" }),
         // maxrows keeps the first n after sorting, a negative n keeps the last n
         Arguments.of(four, "maxrows=2", new Object[] { 1, 2 }),
         Arguments.of(four, "maxrows=-2", new Object[] { 3, 4 }),
         Arguments.of(four, "maxrows=10", new Object[] { 1, 2, 3, 4 }),
         Arguments.of(four, "maxrows=0", new Object[] { 1, 2, 3, 4 }),
         // the kept rows are re-sorted in the sort direction when sort2 is not given
         // (#81071), so sort=desc,maxrows=2 returns 4,3
         Arguments.of(four, "sort=desc,maxrows=2", new Object[] { 4, 3 }),
         Arguments.of(four, "sort=desc,sort2=desc,maxrows=2", new Object[] { 4, 3 }),
         // Bug #82990: a null and an empty string are two values by default (#82397); with
         // mergeblank they are one value, the empty string. One of them alone is kept as is
         Arguments.of(new Object[] { "b", null, "", "a" }, "sort=asc",
                      new Object[] { null, "", "a", "b" }),
         Arguments.of(new Object[] { "b", null, "", "a", null }, "sort=asc,mergeblank=true",
                      new Object[] { "", "a", "b" }),
         Arguments.of(new Object[] { "", "b", null }, "sort=false,mergeblank=true",
                      new Object[] { "", "b" }),
         Arguments.of(new Object[] { "b", null, "a" }, "sort=asc,mergeblank=true",
                      new Object[] { null, "a", "b" }),
         Arguments.of(new Object[] { "b", "", "a" }, "sort=asc,mergeblank=true",
                      new Object[] { "", "a", "b" }),
         Arguments.of(new Object[] { "b", null, "", "a" }, "sort=asc,mergeblank=false",
                      new Object[] { null, "", "a", "b" })
      );
   }

   /** Region/Total = null 1.5, "" 1.0, a 2.0, b 2.2. */
   private static DefaultTableLens blankRegions() {
      return new DefaultTableLens(new Object[][] {
         { "Region", "Total" }, { null, 1.5 }, { "", 1.0 }, { "a", 2.0 }, { "b", 2.2 } });
   }

   // Bug #82990: the top 2 of a list that merges a null and an empty string rank the merged
   // group by the rows of both (2.5), not by the empty string rows alone (1.0)
   @Test
   void toListTopNRanksAMergedBlankGroupByTheRowsOfBoth() {
      String opts = "sort=desc,field=Region,sorton=sum(Total),maxrows=2";

      assertArrayEquals(new Object[] { "", "b" },
                        (Object[]) FormulaFunctions.toList(blankRegions(), opts +
                                                           ",mergeblank=true"));
      // without the option the two groups are ranked apart, as before
      assertArrayEquals(new Object[] { "b", "a" },
                        (Object[]) FormulaFunctions.toList(blankRegions(), opts));
   }

   // Bug #82990: only a null and an empty string are added as equal; an empty string is not
   // false or 0 (JavaScript's "" == false would be)
   @Test
   void isBlankPairOnlyMatchesANullAndAnEmptyString() {
      assertTrue(FormulaFunctions.isBlankPair(null, ""));
      assertTrue(FormulaFunctions.isBlankPair("", null));
      assertTrue(FormulaFunctions.isBlankPair(null, null));
      assertFalse(FormulaFunctions.isBlankPair("", false));
      assertFalse(FormulaFunctions.isBlankPair(null, 0));
      assertFalse(FormulaFunctions.isBlankPair("a", "a"));
   }

   @Test
   void inArrayBlankMergedTakesANullAndAnEmptyStringAsOneValue() {
      assertTrue(FormulaFunctions.inArrayBlankMerged(new Object[] { "", "a" }, null));
      assertTrue(FormulaFunctions.inArrayBlankMerged(new Object[] { null, "a" }, ""));
      assertTrue(FormulaFunctions.inArrayBlankMerged(new Object[] { "", "a" }, "a"));
      assertFalse(FormulaFunctions.inArrayBlankMerged(new Object[] { true, false }, null));
      assertFalse(FormulaFunctions.inArrayBlankMerged(new Object[] { 0, 1 }, ""));
      assertFalse(FormulaFunctions.inArrayBlankMerged(new Object[] { "a" }, null));
   }

   @ParameterizedTest
   @MethodSource("provideToListOptionTestCases")
   void testToListOptions(Object[] input, String options, Object[] expected) {
      // toList sorts and converts the array it is given in place, so every case uses a copy
      assertArrayEquals(expected, (Object[]) FormulaFunctions.toList(input.clone(), options));
   }

   // #81461: a fractional Double is not a duplicate of the Integer with the same integer part
   @Test
   void toListDistinctKeepsIntegerAndFractionalValues() {
      assertArrayEquals(new Object[] { 1, 1.5 },
                        (Object[]) FormulaFunctions.toList(new Object[] { 1, 1.5 }, ""));
      assertEquals(4, ((Object[]) FormulaFunctions.toList(
         new Object[] { 1, 1.5, 2, 2.5 }, "")).length);
      assertEquals(4, ((Object[]) FormulaFunctions.toList(
         new Object[] { 2.5, 2, 1.5, 1 }, "")).length);
      // the same value as a Double and as an Integer is still one value
      assertEquals(1, ((Object[]) FormulaFunctions.toList(
         new Object[] { 1, 1.0 }, "")).length);
   }

   // toList returns a new list; the array passed in is a script value and must stay as it was.
   // Control: with the default distinct=true the input is left alone.
   @Test
   void toListLeavesTheInputArrayAloneForTheDefaultDistinct() {
      Object[] distinct = { 3, 1, 2 };
      FormulaFunctions.toList(distinct, "");
      assertArrayEquals(new Object[] { 3, 1, 2 }, distinct);
   }

   @Test
   void toListDateOptionLeavesTheInputArrayAlone() {
      Date original = dt(2021, 3, 15);
      Object[] dates = { original };
      FormulaFunctions.toList(dates, "date=year");
      assertSame(original, dates[0]);
   }

   @Test
   void toListDistinctFalseLeavesTheInputArrayAlone() {
      Object[] unsorted = { 3, 1, 2 };
      FormulaFunctions.toList(unsorted, "distinct=false");
      assertArrayEquals(new Object[] { 3, 1, 2 }, unsorted);
   }

   @Test
   void toListRoundDateOptionLeavesTheInputArrayAlone() {
      Object[] dates = { dt(2021, 3, 15), dt(2021, 7, 4) };
      Object[] copy = dates.clone();
      FormulaFunctions.toList(dates, "rounddate=month");
      assertArrayEquals(copy, dates);
   }

   @Test
   void mapListLeavesTheInputArrayAlone() {
      Object[] input = { 4, 1, 3, 2 };
      FormulaFunctions.mapList(input, new Object[] { 9, 9 }, "others=leaveothers");
      assertArrayEquals(new Object[] { 4, 1, 3, 2 }, input);
   }

   @Test
   void toListHourOptionReadsTheSameHourFromEveryDateSubtype() {
      long ms = dt(2021, 3, 15, 13, 45, 10).getTime();
      Object[] values = { new Date(ms), new java.sql.Date(ms), new java.sql.Timestamp(ms),
                          new java.sql.Time(ms) };

      for(Object value : values) {
         assertArrayEquals(new Object[] { 13 },
                           (Object[]) FormulaFunctions.toList(new Object[] { value }, "date=hour"),
                           value.getClass().getName());
      }
   }

   @Test
   void toListDayAndRoundYearHandleALeapDay() {
      Date leapDay = dt(2020, 2, 29);
      assertArrayEquals(new Object[] { 29 },
                        (Object[]) FormulaFunctions.toList(new Object[] { leapDay }, "date=day"));
      Object[] rounded = (Object[]) FormulaFunctions.toList(new Object[] { leapDay },
                                                            "rounddate=year");
      assertEquals(1, rounded.length);
      assertEquals(dt(2020, 1, 1).getTime(), ((Date) rounded[0]).getTime());
   }

   @Test
   void toListRoundDateWithAnUnsupportedLevelChangesNoDate() {
      Object[] dates = { dt(2021, 3, 15, 10, 30, 0), dt(2021, 7, 4, 8, 15, 0),
                         dt(2022, 1, 9, 23, 59, 59) };
      Object[] copy = dates.clone();
      Object[] result = (Object[]) FormulaFunctions.toList(dates, "rounddate=weekday");
      assertArrayEquals(copy, result);
      assertArrayEquals(copy, dates);
   }

   // Run in a fresh thread so the thread-local DateTimeProcessor of DateRangeRef reads the
   // current week.start and time zone.
   private static void runInNewThread(Runnable action) {
      Throwable[] error = { null };
      Thread thread = new Thread(() -> {
         try {
            action.run();
         }
         catch(Throwable ex) {
            error[0] = ex;
         }
      });

      thread.start();

      try {
         thread.join();
      }
      catch(InterruptedException ex) {
         Thread.currentThread().interrupt();
         throw new AssertionError(ex);
      }

      if(error[0] != null) {
         throw new AssertionError(error[0]);
      }
   }

   private static void assertWeekMatchesCrosstab(LocalDate from, LocalDate to, ZoneId zone,
                                                 String label)
   {
      for(LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
         Date date = Date.from(day.atStartOfDay(zone).toInstant());
         Object[] res = (Object[]) FormulaFunctions.toList(new Object[] { date }, "date=week");
         assertEquals(DateRangeRef.getData(DateRangeRef.WEEK_OF_YEAR_PART, date), res[0],
                      label + " " + day);
      }
   }

   // the crosstab Week of Year group follows week.start, so date=week must as well
   @Test
   void dateWeekOptionFollowsTheWeekStartLikeTheCrosstab() {
      WeekStartUtil.withWeekStart("monday", () -> runInNewThread(() ->
         assertWeekMatchesCrosstab(LocalDate.of(2023, 1, 1), LocalDate.of(2023, 12, 31),
                                   ZoneId.systemDefault(), "week.start=monday")));
   }

   @ParameterizedTest
   @ValueSource(strings = { "sunday", "tuesday", "wednesday", "thursday", "friday", "saturday" })
   void dateWeekOptionFollowsEveryWeekStartLikeTheCrosstab(String weekStart) {
      WeekStartUtil.withWeekStart(weekStart, () -> runInNewThread(() ->
         assertWeekMatchesCrosstab(LocalDate.of(2023, 1, 1), LocalDate.of(2023, 12, 31),
                                   ZoneId.systemDefault(), "week.start=" + weekStart)));
   }

   @Test
   void dateWeekOptionUnderMondayWeekStartStartsWeekTwoOnTheFirstMonday() {
      WeekStartUtil.withWeekStart("monday", () -> runInNewThread(() -> {
         Object[] res = (Object[]) FormulaFunctions.toList(
            new Object[] { dt(2023, 1, 1), dt(2023, 1, 2) }, "date=week");
         assertArrayEquals(new Object[] { 1, 2 }, res);
      }));
   }

   @ParameterizedTest
   @ValueSource(strings = { "Asia/Tokyo", "America/Los_Angeles" })
   void dateWeekOptionMatchesCrosstabWeekOfYearAroundTheYearEndInAnyTimeZone(String zoneId) {
      java.util.TimeZone old = java.util.TimeZone.getDefault();

      try {
         java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(zoneId));
         ZoneId zone = ZoneId.of(zoneId);
         runInNewThread(() -> {
            assertWeekMatchesCrosstab(LocalDate.of(2020, 12, 20), LocalDate.of(2021, 1, 10), zone,
                                      zoneId);
            assertWeekMatchesCrosstab(LocalDate.of(2024, 12, 24), LocalDate.of(2025, 1, 7), zone,
                                      zoneId);
         });
      }
      finally {
         java.util.TimeZone.setDefault(old);
      }
   }

   // a scalar is returned as a scalar
   @Test
   void testToListWithScalar() {
      assertEquals("x", FormulaFunctions.toList("x", "sort=asc"));
   }

   // A manual value that contains a special character must not change how the options after it
   // are read. The result for such a value has to be the result for a plain value with the
   // character put back, so the plain run is the expected value.
   private static void assertManualValueKeepsLaterOptions(String special) {
      String plain = "x";
      Object[] expected = (Object[]) FormulaFunctions.toList(
         new Object[] { "b", "a", "c" + plain },
         "manualvalues=c" + plain + ";a,maxrows=2");
      Object[] actual = (Object[]) FormulaFunctions.toList(
         new Object[] { "b", "a", "c" + special },
         "manualvalues=c" + special + ";a,maxrows=2");

      assertEquals(expected.length, actual.length, java.util.Arrays.toString(actual));

      for(int i = 0; i < expected.length; i++) {
         assertEquals(expected[i].toString().replace(plain, special), actual[i].toString());
      }
   }

   @Test
   void testToListManualValueWithClosingParenthesisKeepsLaterOptions() {
      assertManualValueKeepsLaterOptions(")");
   }

   // an unpaired quote or parenthesis in a manual value must not swallow the options after it
   // (Redmine #81083)
   @ParameterizedTest
   @ValueSource(strings = { "'", "\"", "(", ")", "O'", "'Q", "Lee (US", "Say \"hi\"", "A (x)" })
   void testToListManualValueWithQuoteKeepsLaterOptions(String special) {
      assertManualValueKeepsLaterOptions(special);
   }

   private static DefaultTableLens customerTable(String special) {
      return new DefaultTableLens(new Object[][] {
         { "customer", "amount" },
         { "Smith", 40 }, { special, 50 }, { "Jones", 30 }, { "Lee", 20 }
      });
   }

   // field, sorton and maxrows after a manual value with a special character are still read
   @ParameterizedTest
   @ValueSource(strings = { "O'Brien", "\"Lee (US", "Lee (US", "a)", "Say \"hi\"" })
   void testToListTableManualValueKeepsFieldSortonAndMaxrows(String special) {
      String[] tails = {
         ",field=customer,sorton=sum(amount),maxrows=2",
         ",field=customer,sorton=correl(amount,amount),maxrows=2",
         ",field=customer,sorton2=sum(amount),maxrows=2",
         ",field=customer,maxrows=2,date=year",
         ", remainder=Others, sortOthersLast=true,field=customer,maxrows=3"
      };

      for(String tail : tails) {
         Object[] actual = (Object[]) FormulaFunctions.toList(
            customerTable(special), "manualvalues=Lee;" + special + ";Jones;Smith" + tail);
         Object[] expected = (Object[]) FormulaFunctions.toList(
            customerTable("Z"), "manualvalues=Lee;Z;Jones;Smith" + tail);
         assertEquals(expected.length, actual.length, tail + " " + java.util.Arrays.toString(actual));

         for(int i = 0; i < expected.length; i++) {
            assertEquals(expected[i].toString().replace("Z", special), actual[i].toString(), tail);
         }
      }
   }

   // mapList shares the same option parser
   @Test
   void testMapListManualValueWithQuoteKeepsLaterOptions() {
      Object[] actual = (Object[]) FormulaFunctions.mapList(
         new Object[] { "b", "a", "c'" }, new Object[] { new String[] { "a" }, "isA" },
         "manualvalues=c';isA;b,maxrows=2");
      Object[] expected = (Object[]) FormulaFunctions.mapList(
         new Object[] { "b", "a", "cx" }, new Object[] { new String[] { "a" }, "isA" },
         "manualvalues=cx;isA;b,maxrows=2");
      assertEquals(expected.length, actual.length, java.util.Arrays.toString(actual));
      assertEquals(2, actual.length);
   }

   // an escaped comma still stays inside the manual value
   @Test
   void testToListManualValueEscapedCommaStaysOneValue() {
      Object[] result = (Object[]) FormulaFunctions.toList(
         new Object[] { "x", "a,b", "c" }, "manualvalues=a\\,b;c,maxrows=2");
      assertArrayEquals(new Object[] { "a,b", "c" }, result);
   }

   // Bug #82489: an escaped semicolon stays inside the manual value, a plain one separates
   @Test
   void testToListManualValueEscapedSemicolonStaysOneValue() {
      Object[] data = { "x", "a;b", "c", "d:e" };
      assertArrayEquals(new Object[] { "c", "a;b", "d:e" }, (Object[]) FormulaFunctions.toList(
         data, "manualvalues=c;a^__^b;d^_^e,maxrows=3"));
      // a value without the escape reads as before: two values
      assertArrayEquals(new Object[] { "c", "x", "d:e" }, (Object[]) FormulaFunctions.toList(
         data, "manualvalues=c;x;d^_^e,maxrows=3"));
   }

   // a quote or parenthesis in a non free-text option still protects its commas
   @Test
   void testToListSortonParenthesisStillProtectsComma() {
      Object[] result = (Object[]) FormulaFunctions.toList(
         customerTable("O'Brien"),
         "field=customer,sorton=correl(amount,amount),maxrows=2");
      assertEquals(2, result.length);
   }

   // ---- Bug #82487: column names with , ( ) ' " in field, sorton and sorton2. LayoutTool writes
   // them as '\x' (the text below is what the option parser receives, after the script literal)

   private static String escapeName(String name) {
      StringBuilder sb = new StringBuilder();

      for(char c : name.toCharArray()) {
         if(",()'\"".indexOf(c) >= 0) {
            sb.append('\\');
         }

         sb.append(c);
      }

      return sb.toString();
   }

   private static DefaultTableLens rankTable(String name) {
      return new DefaultTableLens(new Object[][] {
         { "g " + name, "v " + name, "w " + name },
         { "East", 10.0, 1.0 }, { "West", 20.0, 5.0 }, { "East", 30.0, 2.0 },
         { "North", 5.0, 9.0 }, { "West", 15.0, 3.0 }
      });
   }

   @ParameterizedTest
   @ValueSource(strings = { "O'Brien", "a,b", "(x", "\"q", "x)y(z", ")a(", "a',b", "a b'",
                            "plain", "x)y", "a(b)c", "a=b", "Year(Date)" })
   void testToListTopNOnAColumnWithSpecialCharacters(String name) {
      String e = escapeName(name);
      Object[] top = (Object[]) FormulaFunctions.toList(
         rankTable(name), "sort=desc,sort2=asc,field=g " + e + ",sorton=sum(v " + e + "),maxrows=2");
      assertArrayEquals(new Object[] { "East", "West" }, top, name);

      Object[] others = (Object[]) FormulaFunctions.toList(
         rankTable(name),
         "remainder=Others ,sortotherslast=true,sort=desc,sort2=asc,field=g " + e +
         ",sorton=sum(v " + e + "),maxrows=2");
      assertArrayEquals(new Object[] { "East", "West", "Others " }, others, name);
   }

   @ParameterizedTest
   @ValueSource(strings = { "O'Brien", "a,b", "(x", "\"q", "x)y(z", ")a(", "plain" })
   void testToListSortOnAColumnWithSpecialCharacters(String name) {
      String e = escapeName(name);
      // sorton2 only, sort by value
      Object[] sorted = (Object[]) FormulaFunctions.toList(
         rankTable(name), "sort=desc,field=g " + e + ",sorton2=sum(v " + e + ")");
      assertArrayEquals(new Object[] { "East", "West", "North" }, sorted, name);

      // sorton and sorton2 together, the second sort by another column
      Object[] both = (Object[]) FormulaFunctions.toList(
         rankTable(name), "sort=desc,sort2=asc,field=g " + e + ",sorton=sum(v " + e +
         "),maxrows=2,sorton2=sum(w " + e + ")");
      assertArrayEquals(new Object[] { "West", "East" }, both, name);
   }

   // a function of two columns: each column name is escaped on its own
   @ParameterizedTest
   @ValueSource(strings = { "O'Brien", "a,b", "(x", "x)y(z" })
   void testToListSortonWithTwoColumnsOfSpecialNames(String name) {
      String e = escapeName(name);
      Object[] result = (Object[]) FormulaFunctions.toList(
         rankTable(name), "sort=desc,field=g " + e + ",sorton=correl(v " + e + ",w " + e +
         "),maxrows=2");
      assertEquals(2, result.length, name);
   }

   // the new decode applies to column names only: a manual value that has a backslash before a
   // parenthesis or a quote is data and stays as it is
   @ParameterizedTest
   @ValueSource(strings = { "a\\(b", "a\\)b", "a\\'b", "a\\\"b", "C:\\(temp)" })
   void testToListManualValueWithBackslashBeforeSpecialCharacterIsUnchanged(String value) {
      Object[] result = (Object[]) FormulaFunctions.toList(
         new Object[] { "x", value, "c" }, "manualvalues=" + value + ";c,maxrows=2");
      assertArrayEquals(new Object[] { value, "c" }, result, value);
   }

   // date option: the date part, as number or name
   private static Stream<Arguments> provideToListDatePartTestCases() {
      Object[] dates = { dt(2021, 3, 15, 10, 20, 30), dt(2021, 11, 2, 23, 59, 59),
                         dt(2022, 1, 31, 0, 0, 0) };

      return Stream.of(
         Arguments.of(dates, "date=year", new Object[] { 2021, 2022 }),
         Arguments.of(dates, "date=quarter", new Object[] { 1, 4 }),
         Arguments.of(dates, "date=month", new Object[] { 1, 3, 11 }),
         Arguments.of(dates, "date=day", new Object[] { 2, 15, 31 }),
         Arguments.of(dates, "date=hour", new Object[] { 0, 10, 23 }),
         Arguments.of(dates, "date=minute", new Object[] { 0, 20, 59 }),
         Arguments.of(dates, "date=second", new Object[] { 0, 30, 59 }),
         // an unknown date part falls back to year
         Arguments.of(dates, "date=foo", new Object[] { 2021, 2022 }),
         // year with an interval: 2021 and 2022 fall into the 2020 interval of 10
         Arguments.of(dates, "date=year,interval=10", new Object[] { 2020 }),
         Arguments.of(dates, "date=year,interval=2", new Object[] { 2020, 2022 }),
         // an interval that is not a number counts as 1
         Arguments.of(dates, "date=year,interval=abc", new Object[] { 2021, 2022 }),
         // sort=desc applies to the date part
         Arguments.of(dates, "date=year,sort=desc", new Object[] { 2022, 2021 })
      );
   }

   @ParameterizedTest
   @MethodSource("provideToListDatePartTestCases")
   void testToListDatePart(Object[] input, String options, Object[] expected) {
      // toList sorts and converts the array it is given in place, so every case uses a copy
      assertArrayEquals(expected, (Object[]) FormulaFunctions.toList(input.clone(), options));
   }

   // month and weekday names sort in calendar order, not alphabetically
   @Test
   void testToListMonthAndWeekdayNameOrder() {
      Locale oldLocale = Locale.getDefault();

      try {
         Locale.setDefault(Locale.US);
         Object[] months = { dt(2021, 12, 5), dt(2021, 2, 10), dt(2021, 1, 20) };
         assertArrayEquals(new Object[] { "January", "February", "December" },
                           (Object[]) FormulaFunctions.toList(months, "date=monthname"));
         // 2021-03-14 is a Sunday, 2021-03-15 a Monday and 2021-03-20 a Saturday
         Object[] days = { dt(2021, 3, 20), dt(2021, 3, 15), dt(2021, 3, 14) };
         assertArrayEquals(new Object[] { "Sunday", "Monday", "Saturday" },
                           (Object[]) FormulaFunctions.toList(days, "date=weekdayname"));
      }
      finally {
         Locale.setDefault(oldLocale);
      }
   }

   // rounddate option: dates are rounded down to the level, then made distinct and sorted
   private static Stream<Arguments> provideToListRoundDateTestCases() {
      Object[] dates = { dt(2021, 3, 15, 10, 20, 30), dt(2021, 11, 2, 23, 59, 59),
                         dt(2022, 1, 31, 0, 0, 0) };
      Object[] sameDay = { dt(2021, 3, 15, 10, 20, 30), dt(2021, 3, 15, 10, 45, 10),
                           dt(2021, 3, 20, 8, 0, 0) };
      Object[] months = { dt(2021, 1, 20), dt(2021, 2, 10), dt(2021, 3, 5), dt(2021, 4, 5) };
      Object[] years = { dt(2021, 6, 1), dt(2022, 6, 1), dt(2023, 6, 1) };

      return Stream.of(
         Arguments.of(dates, "rounddate=year",
                      new Object[] { dt(2021, 1, 1), dt(2022, 1, 1) }),
         Arguments.of(dates, "rounddate=quarter",
                      new Object[] { dt(2021, 1, 1), dt(2021, 10, 1), dt(2022, 1, 1) }),
         Arguments.of(dates, "rounddate=month",
                      new Object[] { dt(2021, 3, 1), dt(2021, 11, 1), dt(2022, 1, 1) }),
         Arguments.of(dates, "rounddate=day",
                      new Object[] { dt(2021, 3, 15), dt(2021, 11, 2), dt(2022, 1, 31) }),
         Arguments.of(sameDay, "rounddate=hour",
                      new Object[] { dt(2021, 3, 15, 10, 0, 0), dt(2021, 3, 20, 8, 0, 0) }),
         Arguments.of(sameDay, "rounddate=minute",
                      new Object[] { dt(2021, 3, 15, 10, 20, 0), dt(2021, 3, 15, 10, 45, 0),
                                     dt(2021, 3, 20, 8, 0, 0) }),
         Arguments.of(sameDay, "rounddate=second",
                      new Object[] { dt(2021, 3, 15, 10, 20, 30), dt(2021, 3, 15, 10, 45, 10),
                                     dt(2021, 3, 20, 8, 0, 0) }),
         // intervals larger than 1: months in steps of 2 start at January
         Arguments.of(months, "rounddate=month,interval=2",
                      new Object[] { dt(2021, 1, 1), dt(2021, 3, 1) }),
         Arguments.of(years, "rounddate=year,interval=2",
                      new Object[] { dt(2020, 1, 1), dt(2022, 1, 1) }),
         // an unknown level rounds to the day, none leaves the dates as they are
         Arguments.of(dates, "rounddate=foo",
                      new Object[] { dt(2021, 3, 15), dt(2021, 11, 2), dt(2022, 1, 31) }),
         Arguments.of(dates, "rounddate=none", dates),
         // a null date stays null and sorts first
         Arguments.of(new Object[] { dt(2021, 6, 1), null }, "rounddate=year",
                      new Object[] { null, dt(2021, 1, 1) }),
         Arguments.of(dates, "rounddate=year,sort=desc",
                      new Object[] { dt(2022, 1, 1), dt(2021, 1, 1) })
      );
   }

   @ParameterizedTest
   @MethodSource("provideToListRoundDateTestCases")
   void testToListRoundDate(Object[] input, String options, Object[] expected) {
      // toList sorts and converts the array it is given in place, so every case uses a copy
      assertArrayEquals(expected, (Object[]) FormulaFunctions.toList(input.clone(), options));
   }

   // timeseries fills the missing months between the first and the last date
   @Test
   void testToListTimeSeriesFillsMissingMonths() {
      Object[] input = { dt(2021, 1, 15), dt(2021, 4, 20) };
      Object[] res = (Object[]) FormulaFunctions.toList(input, "rounddate=month,timeseries=true");
      assertArrayEquals(new Object[] { dt(2021, 1, 1), dt(2021, 2, 1), dt(2021, 3, 1),
                                       dt(2021, 4, 1) }, res);
   }

   /**
    * test union with array
    */
   @ParameterizedTest
   @MethodSource("provideUnionArrayTestCases")
   void testUnionArray(Object[] arr1, Object[] arr2, Object[] expected) {
      Object result = FormulaFunctions.union(arr1, arr2, null);
      assertArrayEquals(expected, (Object[]) result);
   }

   /**
    * Bug #81164: numbers of different types with the same value are one element,
    * consistent with intersect and inArray.
    */
   @Test
   void testUnionMixedNumberTypes() {
      Object[] result = (Object[]) FormulaFunctions.union(
         new Object[]{1.0, 2.0, 3.0}, new Object[]{3, 4L, 2.0f, null, null}, null);
      assertArrayEquals(new Object[]{1.0, 2.0, 3.0, 4L, null}, result);

      result = (Object[]) FormulaFunctions.union(
         new Object[]{3, 3.0}, new Object[]{new java.math.BigDecimal("3")}, null);
      assertArrayEquals(new Object[]{3}, result);

      // intersect and inArray already treat them as equal
      assertEquals(1, ((Object[]) FormulaFunctions.intersect(
         new Object[]{3.0}, new Object[]{3}, null)).length);
      assertTrue(FormulaFunctions.inArray(new Object[]{3.0}, 3));
   }

   /**
    * Bug #82781: a whole number and a whole double are compared exactly, so two integers above
    * 2^53 that round to the same double are not equal; equal values still match.
    */
   @Test
   void inArrayComparesLongAndWholeDoubleExactly() {
      assertFalse(FormulaFunctions.inArray(new Object[]{9007199254740993L}, 9.007199254740992E15));
      assertFalse(FormulaFunctions.inArray(new Object[]{9.007199254740992E15}, 9007199254740993L));
      assertTrue(FormulaFunctions.inArray(new Object[]{9007199254740994L}, 9.007199254740994E15));
      assertTrue(FormulaFunctions.inArray(new Object[]{9.007199254740994E15}, 9007199254740994L));
      assertFalse(FormulaFunctions.inArray(
         new Object[]{new java.math.BigInteger("9007199254740993")}, 9.007199254740992E15));
      assertTrue(FormulaFunctions.inArray(new Object[]{16777216}, 16777216f));
      assertTrue(FormulaFunctions.inArray(new Object[]{Long.MIN_VALUE}, (double) Long.MIN_VALUE));
      // small values and fractions are unchanged
      assertTrue(FormulaFunctions.inArray(new Object[]{3L}, 3.0));
      assertFalse(FormulaFunctions.inArray(new Object[]{3L}, 3.5));
   }

   /** Bug #82781: NaN and Infinity against a whole number do not throw and match nothing. */
   @Test
   void inArrayWithNaNOrInfinityAgainstALongDoesNotThrow() {
      assertFalse(FormulaFunctions.inArray(new Object[]{9007199254740993L}, Double.NaN));
      assertFalse(FormulaFunctions.inArray(new Object[]{Long.MAX_VALUE}, Double.POSITIVE_INFINITY));
      assertFalse(FormulaFunctions.inArray(new Object[]{Double.NEGATIVE_INFINITY}, Long.MIN_VALUE));
      assertFalse(FormulaFunctions.inArray(new Object[]{1L}, Float.NaN));
      assertTrue(FormulaFunctions.inArray(new Object[]{Double.NaN, 1L}, 1.0));
   }

   private static double[] numbers(Object result) {
      Object[] arr = (Object[]) result;
      double[] res = new double[arr.length];

      for(int i = 0; i < arr.length; i++) {
         res[i] = ((Number) arr[i]).doubleValue();
      }

      return res;
   }

   @Test
   void unionMergesSameNumericValueOfDifferentNumberTypes() {
      assertArrayEquals(new double[] { 1, 2, 3 },
                        numbers(FormulaFunctions.union(new Object[] { 1, 2, 2 },
                                                       new Object[] { 2.0, 3L, 3 }, null)));
   }

   @Test
   void unionWithNullFirstArgumentEqualsUnionWithEmptyArray() {
      Object[] dup = { 1, 1 };
      assertArrayEquals((Object[]) FormulaFunctions.union(new Object[0], dup, null),
                        (Object[]) FormulaFunctions.union(null, dup, null));
      assertArrayEquals(new Object[] { 1 }, (Object[]) FormulaFunctions.union(null, dup, null));
   }

   @Test
   void unionWithNullSecondArgumentEqualsUnionWithEmptyArray() {
      Object[] dup = { 1, 1 };
      assertArrayEquals((Object[]) FormulaFunctions.union(dup, new Object[0], null),
                        (Object[]) FormulaFunctions.union(dup, null, null));
      assertArrayEquals(new Object[] { 1 }, (Object[]) FormulaFunctions.union(dup, null, null));
   }

   @Test
   void unionOfDegenerateInputsIsTheSet() {
      assertArrayEquals(new Object[0], (Object[]) FormulaFunctions.union(null, null, null));
      assertArrayEquals(new Object[0],
                        (Object[]) FormulaFunctions.union(new Object[0], new Object[0], null));
      assertArrayEquals(new Object[] { 5 },
                        (Object[]) FormulaFunctions.union(new Object[] { 5 },
                                                          new Object[] { 5 }, null));
      assertArrayEquals(new Object[] { "a" }, (Object[]) FormulaFunctions.union("a", "a", null));
   }

   @Test
   void unionDoesNotMatchAcrossTypesOrFoldCase() {
      assertArrayEquals(new Object[] { 1, "1" },
                        (Object[]) FormulaFunctions.union(new Object[] { 1, "1" },
                                                          new Object[] { 1.0 }, null));
      assertArrayEquals(new Object[] { "a", "A" },
                        (Object[]) FormulaFunctions.union(new Object[] { "a", "A" },
                                                          new Object[] { "a" }, null));
   }

   @Test
   void timestampAndDateWithEqualMillisAreOneElementInBothOrders() {
      long ms = 1700000000123L;
      java.sql.Timestamp t = new java.sql.Timestamp(ms);
      Date d = new Date(ms);

      assertEquals(1, ((Object[]) FormulaFunctions.union(new Object[] { t },
                                                         new Object[] { d }, null)).length);
      assertEquals(1, ((Object[]) FormulaFunctions.union(new Object[] { d },
                                                         new Object[] { t }, null)).length);
      assertTrue(FormulaFunctions.inArray(new Object[] { t }, d));
      assertTrue(FormulaFunctions.inArray(new Object[] { d }, t));
   }

   private static void permute(Object[] items, int k, java.util.List<Object[]> out) {
      if(k == items.length) {
         out.add(items.clone());
         return;
      }

      for(int i = k; i < items.length; i++) {
         Object tmp = items[k];
         items[k] = items[i];
         items[i] = tmp;
         permute(items, k + 1, out);
         tmp = items[k];
         items[k] = items[i];
         items[i] = tmp;
      }
   }

   @Test
   void toListCountIsIndependentOfInputOrder() {
      java.util.List<Object[]> perms = new java.util.ArrayList<>();
      permute(new Object[] { 1, 1.5, 2, 2.5 }, 0, perms);
      assertEquals(24, perms.size());

      for(Object[] perm : perms) {
         assertEquals(4, ((Object[]) FormulaFunctions.toList(perm, null)).length,
                      java.util.Arrays.toString(perm));
      }
   }

   @Test
   void toListTreatsSameValueOfDifferentNumberTypesAsOneElement() {
      assertEquals(1, ((Object[]) FormulaFunctions.toList(
         new Object[] { 1, 1.0, 1L, 1.0f }, null)).length);
   }

   private static Stream<Arguments> provideUnionArrayTestCases() {
      // Return a stream of arguments for the unionArray method
      return Stream.of(
         // Test case 1: Two integer arrays
         Arguments.of(new Object[]{1, 2, 2}, new Object[]{3, 4}, new Object[]{1, 2, 3, 4}),
         // Test case 2: Two string arrays
         Arguments.of(new Object[]{1, 2, 2}, new Object[]{"a", "a", "c"}, new Object[]{1, 2, "a", "c"}),
         // Test case 3: Two arrays of objects
         Arguments.of(
            new Object[][]{{"a", 1}, {"a", 1}, {"c", 3}},
            new Object[][]{{"d", 4}, {"e", 5}},
            new Object[][]{{"a", 1}, {"a", 1}, {"c", 3}, {"d", 4}, {"e", 5}}
         ),
         // Test case 4: One string array and one array of objects
         Arguments.of(
            new Object[]{"a", "c"},
            new Object[][]{{"a", 1}, {"a", 1}, {"c", 3}},
            new Object[]{"a", "c", new Object[]{"a", 1}, new Object[]{"a", 1}, new Object[]{"c", 3}}
         )
      );
   }

   /**
    * test union with XTable
    */
   @Test
   void testUnionWithXTable() {
      DefaultTable table1 = new DefaultTable(new Object[][] {
         { "state", "id", "city" },
         { "NJ", 20D, null },
         { null, 30D, "NYC" }
      });

      DefaultTable table2 = new DefaultTable(new Object[][] {
         { "state", "id", "city" },
         { "NY", 100, null },
         { "CA", 200, null }
      });

      Object res2 = FormulaFunctions.union(table1, table2, "fields=state:city");
      assertInstanceOf(XTable.class, res2, "Result should be of type XTable");

      // Cast to XTable and verify its contents
      XTable unionTable = (XTable) res2;
      assertEquals(5, unionTable.getRowCount(), "Union table should have 5 rows");
      assertEquals(3, unionTable.getColCount(), "Union table should have 3 columns");
      assertEquals("NJ", unionTable.getObject(1, 0), "First row, first column should match");
      assertEquals(null, unionTable.getObject(4, 2), "Last row, first column should match");
   }

   /**
    * test intersect with array
    */
   @ParameterizedTest
   @MethodSource("provideIntersectArrayTestCases")
   void testIntersectWithArray(Object[] arr1, Object[] arr2, Object[] expected) {
      Object result = FormulaFunctions.intersect(arr1, arr2, null);
      assertArrayEquals(expected, (Object[]) result);
   }

   private static Stream<Arguments> provideIntersectArrayTestCases() {
      //Create a stream of arguments for testing the intersectArray method
      return Stream.of(
         //Test case 1: Two arrays with common elements
         Arguments.of(new Object[]{1, 2, 3}, new Object[]{2, 3, 4}, new Object[]{2, 3}),
         //Test case 2: Two arrays with no common elements
         Arguments.of(new Object[]{1, 2, 3}, new Object[]{4, 5, 6}, new Object[]{}),
         //Test case 3: One array is empty
         Arguments.of(new Object[]{1, 2, 3}, new Object[]{}, new Object[]{}),
         //Test case 4: Both arrays are empty
         Arguments.of(new Object[]{}, new Object[]{}, new Object[]{}),
         //Test case 5: Arrays with different data types
         Arguments.of(new Object[]{1, "a", 3.14}, new Object[]{"a", 2, 3.14}, new Object[]{"a", 3.14})
      );
   }

   /**
    * test intersect with XTable
    */
   @Test
   void testIntersectWithXTable() {
      DefaultTable table1 = new DefaultTable(new Object[][]{
         { "state", "id", "city" },
         { "NJ", 20D, null },
         { "NY", 30D, "NYC" }
      });
      DefaultTable table2 = new DefaultTable(new Object[][]{
         { "state", "id", "city" },
         { "NY", 30D, "NYC" },
         { "CA", 40D, "LA" }
      });

      Object result = FormulaFunctions.intersect(table1, table2, "fields=state:state");
      assertInstanceOf(XTable.class, result, "Result should be of type XTable");

      XTable intersectTable = (XTable) result;
      assertEquals(2, intersectTable.getRowCount(), "Intersect table should have 2 rows (including header)");
      assertEquals(3, intersectTable.getColCount(), "Intersect table should have 3 columns");
      assertEquals("NY", intersectTable.getObject(1, 0), "First row, first column should match");
      assertEquals(30D, intersectTable.getObject(1, 1), "First row, second column should match");
      assertEquals("NYC", intersectTable.getObject(1, 2), "First row, third column should match");

      //check if options fields not right, compare value by state and city
      Object result2 = FormulaFunctions.intersect(table1, table2, "fields=state:city");
      XTable intersectTable2 = (XTable) result2;
      assertEquals(1, intersectTable2.getRowCount(), "row count should be 1");
   }

   DefaultTableLens table = new DefaultTableLens(new Object[][]{
      {"name", "id", "date"},
      {"a", 1, new Date(2021 - 1900, 0, 1)},
      {"c", 2, new Date(2023 - 1900, 5, 15)},
      {"a", 3, new Date(2025 - 1900, 11, 31)},
      {"b", 2, new Date(2026 - 1900, 9, 20)}
   });

   @Test
   public void testSerializeUnion() throws Exception {
      String options = "fields=col1:col1";
      Object originalTable = FormulaFunctions.union(XTableUtil.getDefaultTableLens(),
                                                    XTableUtil.getDefaultTableLens(),
                                                    options);
      Assertions.assertInstanceOf(XTable.class, originalTable);
      XTable deserializedTable = TestSerializeUtils.serializeAndDeserialize((XTable) originalTable);
      Assertions.assertInstanceOf(XTable.class, deserializedTable);
   }

   @Test
   public void testSerializeIntersect() throws Exception {
      String options = "fields=col1:col1";
      Object originalTable = FormulaFunctions.intersect(XTableUtil.getDefaultTableLens(),
                                                        XTableUtil.getDefaultTableLens(),
                                                        options);
      Assertions.assertInstanceOf(XTable.class, originalTable);
      XTable deserializedTable = TestSerializeUtils.serializeAndDeserialize((XTable) originalTable);
      Assertions.assertInstanceOf(XTable.class, deserializedTable);
   }

   // Bug #77526, the date=week option keeps the Sunday-based week of year (the week containing
   // January 1 is week 1), which the crosstab Week of Year group uses, rather than the Excel
   // numbering of CALC.weeknum().
   // Bug #78112: this must hold under any JVM default locale, not just locales whose
   // GregorianCalendar default minimalDaysInFirstWeek happens to be 1 (e.g. en-US/zh-CN).
   // de-DE defaults to minimalDaysInFirstWeek=4, which used to make 2020-12-27/2021-01-01
   // read as week 53 and 2021-01-03 as week 1 -- now forced to 1 like every other locale, so
   // de-DE matches en-US exactly for every row below.
   @ParameterizedTest
   @CsvSource({
      "en-US, 2020-12-26, 52", "en-US, 2020-12-27, 1", "en-US, 2021-01-01, 1",
      "en-US, 2021-01-03, 2", "en-US, 2024-12-28, 52", "en-US, 2024-12-30, 1",
      "en-US, 2024-12-31, 1", "en-US, 2025-01-05, 2",
      "de-DE, 2020-12-26, 52", "de-DE, 2020-12-27, 1", "de-DE, 2021-01-01, 1",
      "de-DE, 2021-01-03, 2", "de-DE, 2024-12-28, 52", "de-DE, 2024-12-30, 1",
      "de-DE, 2024-12-31, 1", "de-DE, 2025-01-05, 2"
   })
   void dateWeekOptionKeepsLocaleWeekOfYear(String tag, String day, int week) {
      Locale oldLocale = Locale.getDefault();

      try {
         Locale.setDefault(Locale.forLanguageTag(tag));
         Date date = java.sql.Date.valueOf(day);
         Object[] res = (Object[]) FormulaFunctions.toList(new Object[] { date }, "date=week");
         assertArrayEquals(new Object[] { week }, res, tag + " " + day);
      }
      finally {
         Locale.setDefault(oldLocale);
      }
   }

   // Bug #77526, the date=week option of a freehand table must agree with the Week of Year group
   // of a crosstab, which the crosstab optimization of the same freehand table may use instead
   @ParameterizedTest
   @CsvSource({ "en-US", "de-DE" })
   void dateWeekOptionMatchesCrosstabWeekOfYear(String tag) throws Exception {
      Locale oldLocale = Locale.getDefault();
      Throwable[] error = { null };
      // a new thread, so the thread-local DateTimeProcessor of DateRangeRef uses this locale
      Thread thread = new Thread(() -> {
         try {
            Locale.setDefault(Locale.forLanguageTag(tag));

            for(LocalDate day = LocalDate.of(2015, 1, 1); day.getYear() <= 2030;
                day = day.plusDays(1))
            {
               Date date = Date.from(day.atStartOfDay(ZoneId.systemDefault()).toInstant());
               Object[] res = (Object[]) FormulaFunctions.toList(new Object[] { date }, "date=week");
               assertEquals(DateRangeRef.getData(DateRangeRef.WEEK_OF_YEAR_PART, date), res[0],
                            tag + " " + day);
            }
         }
         catch(Throwable ex) {
            error[0] = ex;
         }
      });

      try {
         thread.start();
         thread.join();
      }
      finally {
         Locale.setDefault(oldLocale);
      }

      if(error[0] != null) {
         throw new AssertionError(error[0]);
      }
   }

   // Bug #81695: a single number or boolean given as the list is one element, not its text
   @org.junit.jupiter.api.Test
   void inArrayWithASingleValueAsTheList() {
      assertTrue(FormulaFunctions.inArray(1.0, 1.0));
      assertTrue(FormulaFunctions.inArray(2.5, 2.5));
      assertTrue(FormulaFunctions.inArray(true, true));
   }

   // Bug #82585: the script engine hands a Character back as a one-character String
   @org.junit.jupiter.api.Test
   void inArrayMatchesACharacterAndAOneCharacterString() {
      assertTrue(FormulaFunctions.inArray(new Object[] { 'a', 'b' }, "b"));
      assertTrue(FormulaFunctions.inArray(new Object[] { "a", "b" }, 'b'));
      assertTrue(FormulaFunctions.inArray(new Object[] { 'a', 'b' }, 'b'));
      assertFalse(FormulaFunctions.inArray(new Object[] { 'a', 'b' }, "c"));
      assertFalse(FormulaFunctions.inArray(new Object[] { 'a', 'b' }, "bb"));
      assertFalse(FormulaFunctions.inArray(new Object[] { 'a', 'b' }, 'c'));
      assertTrue(FormulaFunctions.inArray(new DefaultTableLens(new Object[][] {
         { 'a' }, { 'b' } }), "b"));
      assertFalse(FormulaFunctions.inArray(new DefaultTableLens(new Object[][] {
         { 'a' }, { 'b' } }), "c"));
   }
}
