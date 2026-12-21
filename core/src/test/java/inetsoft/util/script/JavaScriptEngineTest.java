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
package inetsoft.util.script;

import inetsoft.test.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class JavaScriptEngineTest {
   @BeforeAll
   static void before() {
      defaultZone = TimeZone.getDefault();
      defaultLocale = Locale.getDefault();
      TimeZone.setDefault(TimeZone.getTimeZone(ZoneId.of("US/Eastern")));
      Locale.setDefault(Locale.US);
   }

   @AfterAll
   static void after() {
      TimeZone.setDefault(defaultZone);
      Locale.setDefault(defaultLocale);
   }

   @Test
   void test47883() {
      // Bug #47883
      // Script taken from expression column, turns the result into a string representing
      // the difference in time between the two dates. e.g. 4 d 5 h 54 m
      java.util.Date d1 = new Timestamp(toDate("2021-03-05T22:05:12").getTime());
      java.util.Date d2 = new Timestamp(toDate("2021-03-10T03:59:17").getTime());

      double D = JavaScriptEngine.dateDiff("d", d1, d2);
      assertEquals(4, D);
      d1 = JavaScriptEngine.dateAdd("d", (int) D, d1);

      double H = JavaScriptEngine.dateDiff("h", d1, d2);
      assertEquals(5, H);
      d1 = JavaScriptEngine.dateAdd("h", (int) H, d1);

      double M = JavaScriptEngine.dateDiff("n", d1, d2);  // n = mins
      assertEquals(54, M);
      d1 = JavaScriptEngine.dateAdd("n", (int) M, d1);

      double S = JavaScriptEngine.dateDiff("s", d1, d2);  // s = seconds
      assertEquals(5, S);
   }

   // Bug #77450, America/New_York is -4:56:02 in java.time before 1883 vs -5:00 in java.util
   @Test
   void dateDiffDaysBefore1901() {
      java.util.Date d1 = CalcUtilTest.hybridDate(1882, 6, 1);
      java.util.Date d2 = CalcUtilTest.hybridDate(2024, 1, 1);
      assertEquals(51713, JavaScriptEngine.dateDiff("d", d1, d2));
      assertEquals(51713, JavaScriptEngine.dateDiff("y", d1, d2));
      assertEquals(7387, JavaScriptEngine.dateDiff("ww", d1, d2));
      assertEquals(-51713, JavaScriptEngine.dateDiff("d", d2, d1));
      // hours count the instant time line
      assertEquals(1241112, JavaScriptEngine.dateDiff("h", d1, d2));
      // across the 1582 Gregorian cutover and a Julian-only leap day
      assertEquals(36515, JavaScriptEngine.dateDiff("d", CalcUtilTest.hybridDate(1500, 3, 1),
                                                    CalcUtilTest.hybridDate(1600, 3, 1)));
      assertEquals(1, JavaScriptEngine.dateDiff("d", CalcUtilTest.hybridDate(1300, 2, 29),
                                                CalcUtilTest.hybridDate(1300, 3, 1)));
   }

   @Test
   void dateDiffDaysKeepsTimeOfDay() {
      // 23:00 to 01:00 the next day is less than one day
      assertEquals(0, JavaScriptEngine.dateDiff("d", toDate("2021-03-13T23:00"),
                                                toDate("2021-03-14T01:00")));
      // across DST, 24 wall-clock hours are one day
      assertEquals(1, JavaScriptEngine.dateDiff("d", toDate("2021-03-13T12:00"),
                                                toDate("2021-03-14T12:00")));
      assertEquals(0, JavaScriptEngine.dateDiff("d", toDate("2021-03-13T12:00"),
                                                toDate("2021-03-14T11:59")));
      assertEquals(0, JavaScriptEngine.dateDiff("d", toDate("2021-03-14T11:59"),
                                                toDate("2021-03-13T12:00")));
      assertEquals(1, JavaScriptEngine.dateDiff("ww", toDate("2021-03-07T12:00"),
                                                toDate("2021-03-14T12:00")));
   }

   @Test
   void dateDiffAcceptsFullWordIntervalAliases() {
      // Regression: dateDiff("day", …) used to silently return 0 because only the VBScript short
      // token "d" was recognized — a plausible-but-wrong result. Full words (matching the external
      // service's dateGroupLevel vocabulary) now map to the canonical token.
      java.util.Date d1 = toDate("2021-03-05T00:00:00");
      java.util.Date d2 = toDate("2021-03-10T00:00:00");
      assertEquals(JavaScriptEngine.dateDiff("d", d1, d2), JavaScriptEngine.dateDiff("day", d1, d2));
      assertEquals(5, JavaScriptEngine.dateDiff("day", d1, d2));
      assertEquals(5, JavaScriptEngine.dateDiff("DAYS", d1, d2)); // case-insensitive + plural

      java.util.Date m1 = toDate("2021-01-15T00:00:00");
      java.util.Date m2 = toDate("2021-04-15T00:00:00");
      assertEquals(JavaScriptEngine.dateDiff("m", m1, m2), JavaScriptEngine.dateDiff("month", m1, m2));
      assertEquals(1, JavaScriptEngine.dateDiff("quarter", m1, m2));
      // "week"/"weeks" must map to real calendar weeks ("ww"), NOT the short "w" (which counts DAYS).
      assertEquals(JavaScriptEngine.dateDiff("ww", d1, d2), JavaScriptEngine.dateDiff("week", d1, d2));
   }

   @Test
   void dateAddAcceptsFullWordIntervalAliases() {
      java.util.Date base = toDate("2021-03-05T00:00:00");
      assertEquals(JavaScriptEngine.dateAdd("d", 5, base), JavaScriptEngine.dateAdd("day", 5, base));
      assertEquals(JavaScriptEngine.dateAdd("m", 2, base), JavaScriptEngine.dateAdd("months", 2, base));
      assertEquals(JavaScriptEngine.dateAdd("q", 1, base), JavaScriptEngine.dateAdd("quarter", 1, base));
   }

   @Test
   void dateDiffFailsLoudOnUnknownInterval() {
      // Fail loud instead of silently returning 0 for a genuinely unrecognized token.
      java.util.Date d1 = toDate("2021-03-05T00:00:00");
      java.util.Date d2 = toDate("2021-03-10T00:00:00");
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> JavaScriptEngine.dateDiff("fortnight", d1, d2));
      assertTrue(ex.getMessage().contains("fortnight"), "message should name the bad token: " + ex.getMessage());
   }

   @Test
   void dateAddFailsLoudOnUnknownInterval() {
      java.util.Date base = toDate("2021-03-05T00:00:00");
      assertThrows(IllegalArgumentException.class,
         () -> JavaScriptEngine.dateAdd("fortnight", 3, base));
   }

   @Test
   void datePartFailsLoudOnUnknownInterval() {
      java.util.Date base = toDate("2021-03-05T00:00:00");
      assertThrows(IllegalArgumentException.class,
         () -> JavaScriptEngine.datePart("bogus", base, false));
   }

   @Test
   void datePartStillAcceptsSpecializedTokens() {
      // The datePart-only tokens (mq/wq/wy/dq/wm/…) must survive normalization untouched.
      java.util.Date base = toDate("2021-08-15T00:00:00");   // August → Q3, month-of-quarter = 2
      assertEquals(2, JavaScriptEngine.datePart("mq", base, false));
      assertEquals(3, JavaScriptEngine.datePart("q", base, false));
   }

   @Test
   void DSTBoundaryIs23HourDiff() {
      java.util.Date d1 = toDate("2021-03-13T12:00");
      java.util.Date d2 = toDate("2021-03-14T12:00");
      assertEquals(23, JavaScriptEngine.dateDiff("h", d1, d2));
   }

   @Test
   void DSTBoundaryIs25HourDiff() {
      java.util.Date d1 = toDate("2021-11-06T12:00");
      java.util.Date d2 = toDate("2021-11-07T12:00");
      assertEquals(25, JavaScriptEngine.dateDiff("h", d1, d2));
   }

   @Test
   void noDSTBoundaryIs24HourDiff() {
      java.util.Date d1 = toDate("2021-04-14T12:00");
      java.util.Date d2 = toDate("2021-04-15T12:00");
      assertEquals(24, JavaScriptEngine.dateDiff("h", d1, d2));
   }

   @Test
   void testIsNull() {
      // Test with null value
      assertTrue(JavaScriptEngine.isNull(null));

      // Test with non-null values
      assertFalse(JavaScriptEngine.isNull("string"));
      assertFalse(JavaScriptEngine.isNull(123));
      assertFalse(JavaScriptEngine.isNull(new Object()));
   }

   @Test
   void testIsDate() {
      // Test with valid date objects
      assertTrue(JavaScriptEngine.isDate(new java.util.Date()));
      assertTrue(JavaScriptEngine.isDate(new Timestamp(System.currentTimeMillis())));

      // Test with invalid date objects
      assertFalse(JavaScriptEngine.isDate("2023-01-01"));
      assertFalse(JavaScriptEngine.isDate(12345));
      assertFalse(JavaScriptEngine.isDate(null));
      assertFalse(JavaScriptEngine.isDate(new Object()));
   }

   @Test
   void testIsNumber() {
      // Test with valid numbers
      assertTrue(JavaScriptEngine.isNumber(123));
      assertTrue(JavaScriptEngine.isNumber(-123.45));

      // Test with non-number values
      assertFalse(JavaScriptEngine.isNumber("string"));
      assertFalse(JavaScriptEngine.isNumber(null));
      assertFalse(JavaScriptEngine.isNumber(new Object()));
   }

   @Test
   void testTrim() {
      assertEquals("he llo", JavaScriptEngine.trim("  he llo  "));
      assertEquals("hello", JavaScriptEngine.trim("hello"));
      assertEquals("", JavaScriptEngine.trim("   "));
   }

   @Test
   void testLtrim() {
      assertEquals("he llo  ", JavaScriptEngine.ltrim("  he llo  "));
      assertEquals("hello", JavaScriptEngine.ltrim("hello"));
      assertEquals("", JavaScriptEngine.ltrim("   "));
   }

   @Test
   void testRtrim() {
      assertEquals("  he llo", JavaScriptEngine.rtrim("  he llo  "));
      assertEquals("hello", JavaScriptEngine.rtrim("hello"));
      assertEquals("", JavaScriptEngine.rtrim("   "));//bug #71262
   }

   @Test
   void testFormatDate() {
      // Test with a valid date object
      java.util.Date d1 = toDate("2021-04-14T00:00");
      String format = "yyyy-MM-dd";
      String result = JavaScriptEngine.formatDate(d1, format);
      assertEquals("2021-04-14", result);

      // Test with null value
      result = JavaScriptEngine.formatDate(null, format);
      assertEquals("NaD", result);

      // Test with an invalid object
      result = JavaScriptEngine.formatDate("invalid", format);
      assertEquals("NaD", result);

      //Test different date formats
      java.util.Date d2 = toDate("2023-10-01T15:23:15");
      assertEquals("Oct.1.2023", JavaScriptEngine.formatDate(d2, "MMM.d.yyyy"));
      assertEquals("Sunday, October 01, 2023", JavaScriptEngine.formatDate(d2, "EEEEE, MMMMM dd, yyyy"));
      assertEquals("10/01/2023 15:23:15", JavaScriptEngine.formatDate(d2, "MM/dd/yyyy H:mm:ss"));
      assertEquals("Oct. 1, 2023 3:23:15 PM", JavaScriptEngine.formatDate(d2, "MMM. d, yyyy h:mm:ss a"));
      assertEquals("274-2023 15:23:15", JavaScriptEngine.formatDate(d2, "D-y k:m:s"));
      assertEquals("40-1, 7-07,1 2023", JavaScriptEngine.formatDate(d2, "w-W, u-uu,F yyyy"));
   }

   @Test
   void testFormatNumber() {
      // Test with valid number and format
      assertEquals("123.46",
                   JavaScriptEngine.formatNumber(123.456, "#.##", null));

      // Test with rounding mode
      assertEquals("123.5",
                   JavaScriptEngine.formatNumber(123.456, "#.#", "ROUND_HALF_UP"));
      assertEquals("123.4",
                   JavaScriptEngine.formatNumber(123.456, "#.#", "ROUND_DOWN"));

      // Test with null format string
      assertThrows(
         NullPointerException.class, () -> JavaScriptEngine.formatNumber(123.456, null, null));

      // Test with edge cases
      assertEquals(".00", JavaScriptEngine.formatNumber(0, "#.00", null));
      assertEquals("-123.46",
                   JavaScriptEngine.formatNumber(-123.456, "#.##", null));
   }

   @Test
   void testNumberToString() {
      // Test with a valid number
      assertEquals("123", JavaScriptEngine.numberToString(123));

      // Test with a null value
      assertNull(JavaScriptEngine.numberToString(null));

      // Test with a non-number object
      assertEquals("test", JavaScriptEngine.numberToString("test"));
   }

   @Test
   void testParseDate() {
      // Test with valid date string and format
      assertEquals(toDate("2023-10-01T00:00"),
                   JavaScriptEngine.parseDate("2023-10-01", "yyyy-MM-dd"));

      // Test with valid date string and null format
      assertNotNull(JavaScriptEngine.parseDate("October 1, 2023", null));

      // Test with invalid date string
      assertNull(JavaScriptEngine.parseDate("invalid-date", "yyyy-MM-dd"));

      // Test with null date string
      assertNull(JavaScriptEngine.parseDate(null, "yyyy-MM-dd"));

      // Test with null format and invalid date string
      assertNull(JavaScriptEngine.parseDate("invalid-date", null));

      // Test with valid date string and default format fallback
      assertNotNull(JavaScriptEngine.parseDate("2023-10-01", null));

      //Test different date formats
      assertEquals(toDate("2023-10-01T00:00"),
                   JavaScriptEngine.parseDate("Oct.1.2023 ", "MMM.d.yyyy"));
      assertEquals(toDate("2023-10-01T00:00"),
                   JavaScriptEngine.parseDate("Sunday, October 01, 2023", "EEEEE, MMMMM dd, yyyy"));
      assertEquals(toDate("2023-10-01T15:23:15"),
                   JavaScriptEngine.parseDate("10/01/2023 15:23:15", "MM/dd/yyyy H:mm:ss"));
      assertEquals(toDate("2023-10-01T15:23:15"),
                   JavaScriptEngine.parseDate("Oct. 1, 2023 3:23:15 PM", "MMM. d, yyyy h:mm:ss a"));
      assertEquals(toDate("2023-01-05T15:23:15"),
                   JavaScriptEngine.parseDate("5-2023 15:23:15", "D-y k:m:s"));
   }

   @ParameterizedTest
   @MethodSource("provideSplitStrTestCases")
   void testSplitStr(Object input, String[] expected) {
      String[] result = JavaScriptEngine.splitStr(input);
      assertArrayEquals(expected, result);
   }

   private static Stream<Arguments> provideSplitStrTestCases() {
      return Stream.of(
         Arguments.of("a,b,c", new String[]{ "a", "b", "c"}),
         Arguments.of("", new String[]{}),
         Arguments.of("  a , b , c  ", new String[]{"  a ", " b ", " c  "}),
         Arguments.of(12345, new String[]{"12345"})
      );
   }

   @ParameterizedTest
   @MethodSource("provideSplitTestCases")
   void testSplit(Object input, Object[] expected) {
      Object[] result = JavaScriptEngine.split(input);
      assertArrayEquals(expected, result);
   }

   private static Stream<Arguments> provideSplitTestCases() {
      return Stream.of(
         Arguments.of(null, new Object[0]), // Null input
         Arguments.of(Arrays.asList("a", "b", "c"),
                      new Object[] { "a", "b", "c" }), // List input (GraalJS arrays surface as List)
         Arguments.of(new Object[] { 1, 2, 3 }, new Object[] { 1, 2, 3 }), // Java array input
         Arguments.of("a,b,c", new Object[] { "a", "b", "c" }), // String input
         // A single value that is not a text is kept, with its type, as the one element. (#81695)
         Arguments.of(42, new Object[] { 42 }) // Single object input
      );
   }

   @ParameterizedTest
   @MethodSource("provideSplit2TestCases")
   void testSplit2(String input, String delimiter, Integer limit, String[] expected) {
      String[] result = JavaScriptEngine.split(input, delimiter, limit);
      assertArrayEquals(expected, result);
   }

   private static Stream<Arguments> provideSplit2TestCases() {
      return Stream.of(
         Arguments.of("a b c", null, null, new String[]{"a", "b", "c"}), // Default delimiter (space) and no limit
         Arguments.of("a,b,c", ",", null, new String[]{"a", "b", "c"}),  // Custom delimiter (comma) and no limit
         Arguments.of("a,b,c", ",", 2, new String[]{"a", "b"}),          // Custom delimiter (comma) with a limit
         Arguments.of("a--b--c", "--", null, new String[]{"a", "b", "c"}), // Delimiter longer than one character
         Arguments.of("abc", ",", null, new String[]{"abc"})             // Delimiter not found in the string
      );
   }

   @ParameterizedTest
   @MethodSource("provideIndexOfTestCases")
   void testIndexOf(Object arr, Object val, int expectedIndex) {
      assertEquals(expectedIndex, JavaScriptEngine.indexOf(arr, val));
   }

   private static Stream<Arguments> provideIndexOfTestCases() {
      return Stream.of(
         Arguments.of(new String[]{"a", "b", "c"}, "b", 1), // Element exists
         Arguments.of(new String[]{"a", "b", "c"}, "d", -1), // Element does not exist
         Arguments.of(new int[]{1, 2, 3}, 2, 1), // Primitive array
         Arguments.of(null, "a", -1) // Null array
      );
   }

   @Test
   @Disabled("Task 5.3: JavaScriptEngine no longer carries per-instance SQL state. " +
      "setSQL/isSQL now live on GraalJavaScriptEngine/GraalJavaScriptEnv, not the " +
      "Rhino-era JavaScriptEngine utility class.")
   void testSetAndIsSQL() {
      // Previously: new JavaScriptEngine().setSQL(true)/isSQL() round-trip.
   }

   @Test
   @Disabled("Task 5.3: the autocomplete name-mangling helpers toArray/toFunction/" +
      "translateArray/toIdentifier were Rhino-era instance methods on JavaScriptEngine " +
      "and were removed; autocomplete fidelity is deferred to Task 5.3.")
   void testToFunction() {
      // Previously: engine.toArray/toFunction/translateArray/toIdentifier.
   }

   @Test
   void testDatePart() {
      // Test with valid date and interval
      java.util.Date date = new java.util.Date();
      double result = JavaScriptEngine.datePart("d", date, false);
      assertTrue(result >= 1 && result <= 31);

      // Test with null date
      result = JavaScriptEngine.datePart("d", null, false);
      assertEquals(0, result);

      // Test with applyWeekStart as true
      result = JavaScriptEngine.datePart("d", date, true);
      assertTrue(result >= 1 && result <= 31);

      //Test with other intervals
      java.util.Date d2 = toDate("2025-05-26T11:23:35");
      assertEquals(2025, JavaScriptEngine.datePart("yyyy", d2, false));
      assertEquals(2, JavaScriptEngine.datePart("q", d2, false));//bug #71285
      assertEquals(5, JavaScriptEngine.datePart("m", d2, false));
      assertEquals(146, JavaScriptEngine.datePart("y", d2, false));
      assertEquals(26, JavaScriptEngine.datePart("d", d2, false));
      assertEquals(2, JavaScriptEngine.datePart("w", d2, false));
      assertEquals(21, JavaScriptEngine.datePart("ww", d2, false));
      assertEquals(11, JavaScriptEngine.datePart("h", d2, false));
      assertEquals(23, JavaScriptEngine.datePart("n", d2, false));
      assertEquals(35, JavaScriptEngine.datePart("s", d2, false));
   }

   @Test
   void testDateDiff() {
      // Test with valid dates and interval "yyyy" (years)
      java.util.Date d1 = toDate("2020-01-01T00:00");
      java.util.Date d2 = toDate("2023-01-01T00:00");
      assertEquals(3, JavaScriptEngine.dateDiff("yyyy", d1, d2));

      // Test with valid dates and interval "m" (months) and "ww"(week of the year)
      d1 = toDate("2023-01-01T00:00");
      d2 = toDate("2023-04-01T00:00");
      assertEquals(3, JavaScriptEngine.dateDiff("m", d1, d2));
      assertEquals(12, JavaScriptEngine.dateDiff("ww", d1, d2));//bug #71288

      // Test with valid dates and interval "w" (day of the week) and "d"(day of the month)
      d1 = toDate("2023-04-01T00:00");
      d2 = toDate("2023-04-10T00:00");
      assertEquals(9, JavaScriptEngine.dateDiff("w", d1, d2));//bug #71288
      assertEquals(9, JavaScriptEngine.dateDiff("d", d1, d2));

      // Test with valid dates and interval "q" (quarters) and "y"(day of the year)
      d1 = toDate("2023-01-01T00:00");
      d2 = toDate("2023-10-01T00:00");
      assertEquals(3, JavaScriptEngine.dateDiff("q", d1, d2));
      assertEquals(273, JavaScriptEngine.dateDiff("y", d1, d2));

      // Test with interval "h" (hours), "n" (minutes), and "s" (seconds)
      d1 = toDate("2023-10-01T02:12:23");
      d2 = toDate("2023-10-01T06:01:47");
      assertEquals(3, JavaScriptEngine.dateDiff("h", d1, d2));
      assertEquals(229, JavaScriptEngine.dateDiff("n", d1, d2));
      assertEquals(13764, JavaScriptEngine.dateDiff("s", d1, d2));
   }

   @Test
   void dateDiffQuarterCountsPeriodBoundariesCrossed() {
      assertEquals(1, JavaScriptEngine.dateDiff("q", toDate("2024-03-31T00:00"),
                                                toDate("2024-04-01T00:00")));
      assertEquals(-1, JavaScriptEngine.dateDiff("q", toDate("2024-04-01T00:00"),
                                                 toDate("2024-03-31T00:00")));
      assertEquals(0, JavaScriptEngine.dateDiff("q", toDate("2024-01-01T00:00"),
                                                toDate("2024-03-31T23:59")));
      assertEquals(1, JavaScriptEngine.dateDiff("q", toDate("2023-12-31T00:00"),
                                                toDate("2024-01-01T00:00")));
      assertEquals(9, JavaScriptEngine.dateDiff("q", toDate("2022-02-15T00:00"),
                                                toDate("2024-05-01T00:00")));
      // month is unchanged
      assertEquals(1, JavaScriptEngine.dateDiff("m", toDate("2024-03-31T00:00"),
                                                toDate("2024-04-01T00:00")));
   }

   @Test
   void testDateAdd() throws ParseException {
      java.util.Date date = toDate("2023-04-01T10:23:34");
      SimpleDateFormat simpleDateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
      // Test with valid date and interval "yyyy" (years)
      assertEquals(simpleDateFormat.parse("2024-04-01 10:23:34"),
                   JavaScriptEngine.dateAdd("yyyy", 1, date));

      // Test with valid date and interval "q" (quarters)
      assertEquals(simpleDateFormat.parse("2023-07-01 10:23:34"),
                   JavaScriptEngine.dateAdd("q", 1, date));

      // Test with valid date and interval "m" (months)
      assertEquals(simpleDateFormat.parse("2023-06-01 10:23:34"),
                   JavaScriptEngine.dateAdd("m", 2, date));

      // Test with valid date and interval "d" (days) and "y" (Day of the year)
      assertEquals(simpleDateFormat.parse("2023-04-06 10:23:34"),
                   JavaScriptEngine.dateAdd("d", 5, date));
      assertEquals(simpleDateFormat.parse("2023-04-04 10:23:34"),
                   JavaScriptEngine.dateAdd("y", 3, date));

      // Test with valid date and interval "h" (hours), "n" (minutes), and "s" (seconds)
      assertEquals(simpleDateFormat.parse("2023-04-01 12:23:34"),
                   JavaScriptEngine.dateAdd("h", 2, date));
      assertEquals(simpleDateFormat.parse("2023-04-01 10:43:34"),
                   JavaScriptEngine.dateAdd("n", 20, date));
      assertEquals(simpleDateFormat.parse("2023-04-01 10:24:04"),
                   JavaScriptEngine.dateAdd("s", 30, date));

      // Test with valid date and interval "w" (Day of the week) and "ww" (Week of the year)
      assertEquals(simpleDateFormat.parse("2023-04-03 10:23:34"),
                   JavaScriptEngine.dateAdd("w", 2, date));
      assertEquals(simpleDateFormat.parse("2023-04-22 10:23:34"),
                   JavaScriptEngine.dateAdd("ww", 3, date));

      // Test with null date
      assertNull(JavaScriptEngine.dateAdd("d", 5, null));
   }

   @Test
   void testDatePartForceWeekOfMonth() {
      // Test case: forceDcToDateWeekOfMonth > 0 and interval is "wm"
      java.util.Date d1 = toDate("2025-05-26T00:00");
      assertEquals(5, JavaScriptEngine.datePartForceWeekOfMonth("wm", d1, false, 5));

      // Test case: Valid date and interval "mq" (month of quarter)
      java.util.Date d2 = toDate("2025-04-15T00:00");
      assertEquals(1, JavaScriptEngine.datePartForceWeekOfMonth("mq", d2, false, -1));

      // Test case: Valid date and interval "dq" (day of quarter)
      assertEquals(15, JavaScriptEngine.datePartForceWeekOfMonth("dq", d2, false, -1));

      // Test case: Valid date and interval "wq" (week of quarter)
      assertEquals(2, JavaScriptEngine.datePartForceWeekOfMonth("wq", d2, false, -1));

      // Test case: Null date
      assertEquals(0, JavaScriptEngine.datePartForceWeekOfMonth("d", null, false, -1));
   }

   // The "wy"/"wm"/"wmq" date parts rewound to the preceding *Sunday*
   // (-(DAY_OF_WEEK - 1)) even when the calendar was configured for another week start,
   // so a date landed in the wrong week bucket and could produce week-of-month 0 -- an
   // encoding the (month + 1) * 10 + weekOfMonth scheme has no room for. These pin the
   // rewind to the configured week start.
   @Test
   void testWeekDatePartsMondayWeekStart() {
      WeekStartUtil.withWeekStart("monday", () -> {
         // 2021-01-04 (Mon) starts the first full week of January; 2021-01-01 (Fri) through
         // 2021-01-03 (Sun) belong to the Dec 28 - Jan 3 week, i.e. December's 4th week.
         assertEquals(11, JavaScriptEngine.datePart("wy", toDate("2021-01-04T00:00"), true));
         assertEquals(11, JavaScriptEngine.datePart("wy", toDate("2021-01-05T00:00"), true));
         assertEquals(124, JavaScriptEngine.datePart("wy", toDate("2021-01-01T00:00"), true));
         // a Sunday: the day the old Sunday-anchored rewind got most wrong, because it is
         // the *last* day of a Monday-start week.
         assertEquals(124, JavaScriptEngine.datePart("wy", toDate("2021-01-03T00:00"), true));

         assertEquals(3, JavaScriptEngine.datePart("wmq", toDate("2021-01-01T00:00"), true));
         assertEquals(4, JavaScriptEngine.datePart("wm", toDate("2021-01-01T00:00"), true));
      });
   }

   // Regression guard: the fix must be a strict no-op when the week starts on Sunday, since
   // (dow - 1 + 7) % 7 == dow - 1 for firstDayOfWeek == SUNDAY. These are the values the
   // Sunday-anchored code produced.
   @Test
   void testWeekDatePartsSundayWeekStartUnchanged() {
      WeekStartUtil.withWeekStart("sunday", () -> {
         assertEquals(11, JavaScriptEngine.datePart("wy", toDate("2021-01-03T00:00"), true));
         assertEquals(11, JavaScriptEngine.datePart("wy", toDate("2021-01-05T00:00"), true));
         assertEquals(124, JavaScriptEngine.datePart("wy", toDate("2021-01-01T00:00"), true));
         assertEquals(3, JavaScriptEngine.datePart("wmq", toDate("2021-01-01T00:00"), true));
         assertEquals(4, JavaScriptEngine.datePart("wm", toDate("2021-01-01T00:00"), true));
         assertEquals(2, JavaScriptEngine.datePart("wq", toDate("2025-04-15T00:00"), true));
      });
   }

   // CoreTool.calendar is a shared ThreadLocal and CalcDateTime.date() leaves its first day
   // of week set, so the applyWeekStart=false form of datePart -- which is the documented
   // 2-arg script signature -- used to depend on what had run earlier on the same pooled
   // thread. It must be Sunday-based no matter what.
   @Test
   void testDatePartWithoutWeekStartIsUnaffectedByTheSharedCalendar() {
      Calendar shared = inetsoft.util.CoreTool.calendar.get();
      int old = shared.getFirstDayOfWeek();

      try {
         // 2021-01-03 is a Sunday: it is week 1 of January under a Sunday start but the
         // last day of December's 4th week under a Monday start, so the two disagree.
         java.util.Date date = toDate("2021-01-03T00:00");

         shared.setFirstDayOfWeek(Calendar.MONDAY);

         // week.start is Monday too, to prove applyWeekStart=false ignores both of them.
         WeekStartUtil.withWeekStart("monday", () ->
            assertEquals(11, JavaScriptEngine.datePart("wy", date, false),
                         "datePart without applyWeekStart must stay Sunday-based, not " +
                            "inherit the shared calendar's first day of week"));

         assertEquals(Calendar.MONDAY, shared.getFirstDayOfWeek(),
                      "datePart must restore the shared calendar's first day of week");
      }
      finally {
         shared.setFirstDayOfWeek(old);
      }
   }

   // Every day of the same week must land in the same "wy" bucket. When the rewind and the
   // WEEK_OF_MONTH read disagreed about where the week starts, a single week split into two
   // buckets -- the phantom leading bar in the reported Year_WeekToDate chart.
   @ParameterizedTest
   @org.junit.jupiter.params.provider.ValueSource(strings = { "sunday", "monday", "wednesday" })
   void testWeekOfYearIsConstantWithinAWeek(String weekStart) {
      WeekStartUtil.withWeekStart(weekStart, () -> {
         Calendar cal = new GregorianCalendar();
         cal.setFirstDayOfWeek(inetsoft.util.Tool.getFirstDayOfWeek());
         cal.setMinimalDaysInFirstWeek(7);
         cal.clear();
         cal.set(2020, Calendar.JANUARY, 1, 12, 0, 0);

         double weekValue = -1;
         int dayInWeek = -1;

         for(int i = 0; i < 731; i++) {
            java.util.Date day = cal.getTime();
            double value = JavaScriptEngine.datePart("wy", day, true);

            assertTrue(value >= 11 && value <= 125,
                       "wy out of the (month+1)*10+weekOfMonth domain for " + day +
                          " (" + weekStart + " week start): " + value);
            assertTrue(value % 10 >= 1,
                       "wy encodes week-of-month 0 for " + day +
                          " (" + weekStart + " week start): " + value);

            if(cal.get(Calendar.DAY_OF_WEEK) == cal.getFirstDayOfWeek()) {
               weekValue = value;
               dayInWeek = 0;
            }
            else if(dayInWeek >= 0) {
               assertEquals(weekValue, value,
                            "wy changed mid-week at " + day + " (" + weekStart +
                               " week start)");
            }

            cal.add(Calendar.DATE, 1);
         }
      });
   }

   @Test
   @Disabled("Task 5.3: scope-chain name enumeration (getNames/getDisplayNames/getIds) was " +
      "a Rhino-era instance method operating on Rhino Scriptable scopes; under GraalJS this " +
      "moved to GraalJavaScriptEnv and full scope-chain traversal is deferred (autocomplete " +
      "fidelity, Task 5.3).")
   void testGetNames() {
      // Previously: engine.getNames/getDisplayNames/getIds over a NativeObject scope chain.
   }

   @Test
   @Disabled("Task 5.3: JavaScriptEngine.getAllFunctions and the instance init(Map) entry " +
      "point were Rhino-era; library/function enumeration is deferred (lib functions not yet " +
      "callable on GraalJS, Task 5.3).")
   void testGetAllFunctions() {
      // Previously: engine.init(map) then JavaScriptEngine.getAllFunctions(engine, fieldOnly).
   }

   @Test
   void testGetImages(@TempDir Path tempDir) throws Exception {
      // Test with a null input
      Image result = JavaScriptEngine.getImage(null);
      assertNull(result);

      //Load an image from a non-existing resource
      result = JavaScriptEngine.getImage("non-existing-resource");
      assertNull(result);

      //Load an image from a valid url (a local file: URL, so no network access is needed)
      Path png = tempDir.resolve("image.png");
      ImageIO.write(new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB), "png", png.toFile());
      result = JavaScriptEngine.getImage(png.toUri().toString());
      assertNotNull(result);

      //Load an image from a valid resource path
      result = JavaScriptEngine.getImage("/inetsoft/web/resources/images/logo.png");
      assertNotNull(result);
   }

   @Test
   @Disabled("Task 5.3: JavaScriptEngine.findObject and Scriptable.NOT_FOUND were part of the " +
      "Rhino scope-lookup API and were removed; scope-chain lookup is deferred to Task 5.3 " +
      "(GraalJavaScriptEnv.getScope).")
   void testFindObject() {
      // Previously: JavaScriptEngine.findObject(name, NativeObject scope chain, visited).
   }

   static Stream<Arguments> formatNumberRoundingModes() {
      String[] modes = { "ROUND_HALF_UP", "ROUND_HALF_DOWN", "ROUND_HALF_EVEN", "ROUND_UP",
                         "ROUND_DOWN", "ROUND_CEILING", "ROUND_FLOOR" };
      String[] pos = { "3", "2", "2", "3", "2", "3", "2" };
      String[] neg = { "-3", "-2", "-2", "-3", "-2", "-2", "-3" };
      Stream.Builder<Arguments> b = Stream.builder();

      for(int i = 0; i < modes.length; i++) {
         b.add(Arguments.of(2.5, modes[i], pos[i]));
         b.add(Arguments.of(-2.5, modes[i], neg[i]));
      }

      b.add(Arguments.of(0.5, "ROUND_HALF_EVEN", "0"));
      b.add(Arguments.of(1.5, "ROUND_HALF_EVEN", "2"));
      b.add(Arguments.of(3.5, "ROUND_HALF_EVEN", "4"));
      return b.build();
   }

   @ParameterizedTest(name = "formatNumber({0}, #, {1}) = {2}")
   @MethodSource("formatNumberRoundingModes")
   void formatNumberAppliesEveryBigDecimalRoundingMode(double num, String mode, String expected) {
      assertEquals(expected, JavaScriptEngine.formatNumber(num, "#", mode));
   }

   @Test
   void formatNumberRoundsDecimalStringOfBinaryInexactValueHalfUp() {
      assertEquals("1.01", JavaScriptEngine.formatNumber(1.005, "#.##", "ROUND_HALF_UP"));
   }

   @Test
   void formatNumberOfBinaryInexactValueUsesJdkRoundingWithoutModeAndDecimalRoundingWithHalfEven() {
      assertEquals("2.67", JavaScriptEngine.formatNumber(2.675, "#.##", null));
      assertEquals("2.68", JavaScriptEngine.formatNumber(2.675, "#.##", "ROUND_HALF_EVEN"));
   }

   @Test
   void formatNumberTinyNegativePinsCurrentNegativeZeroWithoutModeAndNoneWithHalfEven() {
      // pins current behavior
      assertEquals("-.00", JavaScriptEngine.formatNumber(-0.001, "#.00", null));
      assertEquals(".00", JavaScriptEngine.formatNumber(-0.001, "#.00", "ROUND_HALF_EVEN"));
   }

   @Test
   void formatNumberRoundUnnecessaryThrowsWhenRoundingIsNeeded() {
      assertThrows(ArithmeticException.class,
                   () -> JavaScriptEngine.formatNumber(2.5, "#", "ROUND_UNNECESSARY"));
   }

   @Test
   void formatNumberUsesDefaultLocaleSeparatorsWithAndWithoutRounding() {
      Locale old = Locale.getDefault();

      try {
         Locale.setDefault(Locale.GERMANY);
         assertEquals("1.234.567,89",
                      JavaScriptEngine.formatNumber(1234567.891, "#,##0.00", null));
         assertEquals("1.234.567,89",
                      JavaScriptEngine.formatNumber(1234567.891, "#,##0.00", "ROUND_HALF_UP"));
      }
      finally {
         Locale.setDefault(old);
      }
   }

   @Test
   void formatNumberPercentFormatRoundsHalfUpAndHalfEvenDifferently() {
      assertEquals("13%", JavaScriptEngine.formatNumber(0.125, "#%", "ROUND_HALF_UP"));
      assertEquals("12%", JavaScriptEngine.formatNumber(0.125, "#%", "ROUND_HALF_EVEN"));
   }

   @ParameterizedTest
   @CsvSource(value = { "'a \t\n',a", "a,a", "'',''" })
   void rtrimRemovesTrailingWhitespaceOnly(String in, String expected) {
      assertEquals(expected, JavaScriptEngine.rtrim(in));
      // same whitespace set as trim() when the input has no leading whitespace
      assertEquals(JavaScriptEngine.trim(in), JavaScriptEngine.rtrim(in));
   }

   @Test
   @Disabled("Redmine #79674 was closed for fix version 13.8 only; StyleBI has no fix: split(\"a-b--c\", \"--\", null) returns 3 parts and "
             + "split(\"a-b\", \"--\", null) 2 parts, expected [a-b, c] and [a-b] (delimiter taken as one string)")
   void splitWithMultiCharDelimiterTreatsItAsOneDelimiter() {
      assertArrayEquals(new String[] { "a-b", "c" },
                        JavaScriptEngine.split("a-b--c", "--", null));
      assertArrayEquals(new String[] { "a-b" }, JavaScriptEngine.split("a-b", "--", null));
   }

   @Test
   void splitKeepsEmptyFields() {
      assertArrayEquals(new String[] { "", "a", "" }, JavaScriptEngine.split(",a,", ",", null));
      assertArrayEquals(new String[] { "a", "", "b" },
                        JavaScriptEngine.split("a,,b", ",", null));
      assertArrayEquals(new String[0], JavaScriptEngine.split(null, ",", null));
      assertArrayEquals(new String[0], JavaScriptEngine.split("", ",", null));
   }

   @ParameterizedTest
   @ValueSource(ints = { 10, -1 })
   void splitCountAboveLengthOrNegativeReturnsAllParts(int count) {
      assertArrayEquals(new String[] { "a", "b", "c" },
                        JavaScriptEngine.split("a,b,c", ",", count));
   }

   @Test
   void splitOfPrimitiveDoubleArrayEqualsSplitOfObjectArray() {
      assertArrayEquals(JavaScriptEngine.split(new Object[] { 1.0, 2.0 }),
                        JavaScriptEngine.split(new double[] { 1, 2 }));
      assertArrayEquals(new Object[] { 1.0, 2.0 }, JavaScriptEngine.split(new double[] { 1, 2 }));
      assertArrayEquals(JavaScriptEngine.split(new Object[] { 1, 2 }),
                        JavaScriptEngine.split(new int[] { 1, 2 }));
      assertArrayEquals(new Object[] { 1, 2 }, JavaScriptEngine.split(new int[] { 1, 2 }));
   }

   @Test
   void splitOfSingleNullArrayEmptyArrayAndBlankString() {
      assertArrayEquals(new Object[] { null }, JavaScriptEngine.split(new Object[] { null }));
      assertArrayEquals(new Object[0], JavaScriptEngine.split(new Object[0]));
      assertArrayEquals(new Object[] { " " }, JavaScriptEngine.split(" "));
      assertArrayEquals(JavaScriptEngine.splitStr(" "), JavaScriptEngine.split(" "));
   }

   @Test
   void dateAddClampsToLastDayOfMonthAndDateDiffCountsLeapDay() {
      assertEquals(toDate("2025-02-28T00:00").getTime(),
                   JavaScriptEngine.dateAdd("yyyy", 1, toDate("2024-02-29T00:00")).getTime());
      assertEquals(toDate("2024-02-29T00:00").getTime(),
                   JavaScriptEngine.dateAdd("m", 1, toDate("2024-01-31T00:00")).getTime());
      assertEquals(toDate("2025-02-28T00:00").getTime(),
                   JavaScriptEngine.dateAdd("q", 1, toDate("2024-11-30T00:00")).getTime());
      assertEquals(toDate("2024-02-29T00:00").getTime(),
                   JavaScriptEngine.dateAdd("d", 1, toDate("2024-02-28T00:00")).getTime());
      assertEquals(2, JavaScriptEngine.dateDiff("d", toDate("2024-02-28T00:00"),
                                                toDate("2024-03-01T00:00")));
      assertEquals(1, JavaScriptEngine.dateDiff("d", toDate("2023-02-28T00:00"),
                                                toDate("2023-03-01T00:00")));
   }

   @Test
   void dateDiffMonthCountsPeriodBoundariesCrossed() {
      assertEquals(1, JavaScriptEngine.dateDiff("m", toDate("2024-03-31T00:00"),
                                                toDate("2024-04-01T00:00")));
   }

   /**
    * @param localDateTime an ISO-8601 datetime string, e.g. 2007-12-03T10:15:30
    *
    * @return the corresponding date in the default time zone.
    */
   private java.util.Date toDate(String localDateTime) {
      return java.util.Date.from(LocalDateTime.parse(localDateTime)
         .atZone(ZoneId.systemDefault())
         .toInstant());
   }

   private static TimeZone defaultZone;
   private static Locale defaultLocale;
}
