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
package inetsoft.uql.util.filereader;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * How an uploaded file and the values in it are classified: the kind of file is read from its
 * first bytes ({@link TextUtil#detectType}), and the type of a column from a value
 * ({@link TextUtil#getType}). The expected types are written from the rules the code states,
 * not from running it on the values.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class TextUtilTypeDetectionTest {
   private static InputStream bytes(int... values) {
      byte[] data = new byte[values.length];

      for(int i = 0; i < values.length; i++) {
         data[i] = (byte) values[i];
      }

      return new ByteArrayInputStream(data);
   }

   // ---- the kind of file ----

   @Test
   void zipHeaderIsAnXlsxFile() throws Exception {
      assertEquals(TextFileType.XLSX, TextUtil.detectType(bytes(0x50, 0x4b, 0x03, 0x04, 0, 0, 0, 0)));
   }

   @Test
   void compoundFileHeaderIsAnXlsFile() throws Exception {
      assertEquals(TextFileType.XLS, TextUtil.detectType(
         bytes(0xd0, 0xcf, 0x11, 0xe0, 0xa1, 0xb1, 0x1a, 0xe1)));
   }

   // the first 8 bytes of the xls header are all needed
   @Test
   void partialCompoundFileHeaderIsText() throws Exception {
      assertEquals(TextFileType.DELIMITED, TextUtil.detectType(
         bytes(0xd0, 0xcf, 0x11, 0xe0, 0xa1, 0xb1, 0x1a, 0x00)));
   }

   @Test
   void anythingElseIsDelimitedText() throws Exception {
      assertEquals(TextFileType.DELIMITED, TextUtil.detectType(
         new ByteArrayInputStream("a,b\n1,2\n".getBytes())));
      assertEquals(TextFileType.DELIMITED, TextUtil.detectType(bytes()));
      assertEquals(TextFileType.DELIMITED, TextUtil.detectType(bytes(0x50, 0x4b)));
      assertEquals(TextFileType.DELIMITED, TextUtil.detectType(null));
   }

   // ---- the type of a value ----

   @ParameterizedTest(name = "{0} is {1}")
   @CsvSource(delimiter = '|', value = {
      "12|integer", "-5|integer", "007|integer", "0|integer",
      // "1,234" (a thousands separator) and 2147483648 (beyond int) are doubles, not integers: pins
      // the current behavior, which may be unintended (not filed)
      "1.5|double", "-0.25|double", "1,234.5|double", "1,234|double",
      "50%|double", "$12.5|double", "-$3|double", "($3)|double",
      // beyond the range of an int
      "2147483648|double",
      "abc|string", "12abc|string", "' 12'|string", "true|string", "N/A|string", "1e5|string",
      // dates and times
      "2024-02-29|date", "02/29/2024|date", "2/9/2024|date", "2/9/24|date",
      "2024-02-29 13:45:30|timeInstant",
      "13:45|time", "9:05:07|time", "9:05 PM|time"
   })
   void typeOfAValue(String value, String type) {
      assertEquals(type, TextUtil.getType(value).getType(), value);
   }

   @ParameterizedTest(name = "{0} is read with {1}")
   @CsvSource(delimiter = '|', value = {
      "2024-02-29|yyyy-MM-dd", "2024-2-9|yyyy-M-d", "02/29/2024|MM/dd/yyyy",
      "2/9/2024|M/d/yyyy", "2/9/24|M/d/yy", "2024-02-29 13:45:30|yyyy-MM-dd HH:mm:ss",
      "13:45|HH:mm", "9:05:07|H:mm:ss"
   })
   void formatOfADateOrTime(String value, String format) {
      assertEquals(format, TextUtil.getType(value).getFormat(), value);
   }

   // Bug #83226: what follows the date. An ISO T, a zone offset or Z, or a zone name after the
   // time is part of the format, so the time is not lost. A tail that still can't be read keeps
   // the date-only format (never a string). Quoted with " because the formats contain '.
   @ParameterizedTest(name = "{0} is {1} read with {2}")
   @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
      // ISO T separator, with and without a zone
      "2026-02-05T14:30:00+01:00|timeInstant|yyyy-MM-dd'T'HH:mm:ssXXX",
      "2026-02-05T14:30:00-05:00|timeInstant|yyyy-MM-dd'T'HH:mm:ssXXX",
      "2026-02-05T14:30:00.123+01:00|timeInstant|yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
      "2026-02-05T14:30:00.5Z|timeInstant|yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
      "2026-02-05T14:30:00Z|timeInstant|yyyy-MM-dd'T'HH:mm:ssXXX",
      "2026-02-05T14:30:00+0100|timeInstant|yyyy-MM-dd'T'HH:mm:ssXX",
      "2026-02-05T14:30:00+01|timeInstant|yyyy-MM-dd'T'HH:mm:ssX",
      "2026-02-05T14:30:00|timeInstant|yyyy-MM-dd'T'HH:mm:ss",
      "2026-02-05T14:30|timeInstant|yyyy-MM-dd'T'HH:mm",
      "2026-2-5T9:05:07|timeInstant|yyyy-M-d'T'H:mm:ss",
      // a space separator with a zone (Z used to give the pattern letter Z, which can't read it)
      "2026-02-05 14:30:00+01:00|timeInstant|yyyy-MM-dd HH:mm:ssXXX",
      "2026-02-05 14:30:00Z|timeInstant|yyyy-MM-dd HH:mm:ssXXX",
      "2026-02-05 2:30 PM|timeInstant|yyyy-MM-dd h:mm a",
      // a zone name after the time
      "2026-02-05 14:30 PST|timeInstant|yyyy-MM-dd HH:mm z",
      "2026-02-05 14:30 UTC|timeInstant|yyyy-MM-dd HH:mm z",
      "2026-02-05 14:30 CET|timeInstant|yyyy-MM-dd HH:mm z",
      "2026-02-05 14:30 CEST|timeInstant|yyyy-MM-dd HH:mm z",
      "2026-02-05 14:30 GMT+01:00|timeInstant|yyyy-MM-dd HH:mm z",
      "2026-02-05 14:30:00 PST|timeInstant|yyyy-MM-dd HH:mm:ss z",
      "2026-02-05 2:30 PM EST|timeInstant|yyyy-MM-dd h:mm a z",
      "2026-02-05T14:30:00 UTC|timeInstant|yyyy-MM-dd'T'HH:mm:ss z",
      "02/05/2026 14:30 PST|timeInstant|MM/dd/yyyy HH:mm z",
      // tails that can't be read keep the date
      "2026-02-05 14:30 XYZT|date|yyyy-MM-dd",
      "2026-02-05 14:30 ABC|date|yyyy-MM-dd",
      // z reads UTC but not the +01:00 after it
      "2026-02-05 14:30 UTC+01:00|date|yyyy-MM-dd",
      // a fraction of 4-9 digits is read to milliseconds (the extra digits are truncated)
      "2026-02-05 14:30:00.123456|timeInstant|yyyy-MM-dd HH:mm:ss.SSS",
      "2026-02-05T14:30:00.123456+01:00|timeInstant|yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
      "2026-02-05 hello|date|yyyy-MM-dd",
      "2026-02-05Thello|date|yyyy-MM-dd",
      // a time on its own with a zone
      "14:30:00Z|time|HH:mm:ssXXX",
      "14:30:00+01:00|time|HH:mm:ssXXX",
      "14:30Z|time|HH:mmXXX",
      // a +/- offset needs seconds or the ISO T, so hour ranges stay what they were: a range is
      // text, and a date followed by a range is the date
      "2026-02-05T14:30+01:00|timeInstant|yyyy-MM-dd'T'HH:mmXXX",
      "2026-02-05 14:30Z|timeInstant|yyyy-MM-dd HH:mmXXX",
      "2026-02-05 09:00-17:00|date|yyyy-MM-dd",
      "2026-02-05 9:30-11|date|yyyy-MM-dd",
      "2026-02-05 14:00-1600|date|yyyy-MM-dd"
   })
   void typeAndFormatOfWhatFollowsADate(String value, String type, String format) {
      TextUtil.TypeFormat typeFormat = TextUtil.getType(value);
      assertEquals(type, typeFormat.getType(), value);
      assertEquals(format, typeFormat.getFormat(), value);
   }

   // hour ranges are not a time with an offset (string before Bug #83226, still string)
   @ParameterizedTest(name = "{0} is a string")
   @CsvSource({ "09:00-17:00", "10:00-12:00", "9:30-11", "14:00-1600", "14:30+01:00" })
   void hourRangeIsAString(String value) {
      TextUtil.TypeFormat typeFormat = TextUtil.getType(value);
      assertEquals(XSchema.STRING, typeFormat.getType(), value);
      assertNull(typeFormat.getFormat(), value);
   }

   @Test
   void nullValueIsAString() {
      assertEquals(XSchema.STRING, TextUtil.getType(null).getType());
   }

   // the types are written the way the rest of the code compares them
   @Test
   void typeNamesAreTheSchemaNames() {
      assertEquals(XSchema.INTEGER, TextUtil.getType("1").getType());
      assertEquals(XSchema.DOUBLE, TextUtil.getType("1.5").getType());
      assertEquals(XSchema.DATE, TextUtil.getType("2024-02-29").getType());
      assertEquals(XSchema.TIME_INSTANT, TextUtil.getType("2024-02-29 13:45:30").getType());
      assertEquals(XSchema.TIME, TextUtil.getType("13:45").getType());
   }

   // two dots or dashes between digits is a date, even a version number: 1.2.3 is read as
   // month.day.year with a two digit year. Pins the current behavior.
   @Test
   void threeNumbersWithDotsAreADate() {
      assertEquals(XSchema.DATE, TextUtil.getType("1.2.3").getType());
      assertEquals("M.d.yy", TextUtil.getType("1.2.3").getFormat());
   }

   // an empty value is parsed as a number completely (nothing is left over), so it is a double.
   // The file loader skips empty values before it asks for the type. Pins the current behavior.
   @Test
   void emptyValueIsADouble() {
      assertEquals(XSchema.DOUBLE, TextUtil.getType("").getType());
   }

   /**
    * 12 PM is noon and 12 AM is midnight: the detected pattern has to read them that way.
    */
   @ParameterizedTest
   @CsvSource(delimiter = '|', value = {
      "2026-02-05 12:00 PM|2026-02-05 12:00",
      "2026-02-05 12:30 AM|2026-02-05 00:30",
      "2026-02-05 01:15 PM|2026-02-05 13:15"
   })
   void twelveHourTimeReadsNoonAndMidnight(String value, String expected) throws Exception {
      String pattern = TextUtil.getType(value).getFormat();
      java.text.SimpleDateFormat in = new java.text.SimpleDateFormat(pattern, java.util.Locale.US);
      java.text.SimpleDateFormat out = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm");
      assertEquals(expected, out.format(in.parse(value)), value);
   }

   // ---- Bug #83572: day-first dates ----

   @ParameterizedTest
   @CsvSource({
      "25/06/2026, dd/MM/yyyy",
      "25.06.2026, dd.MM.yyyy",
      "13-1-2026, dd-M-yyyy",
      "06/25/2026, MM/dd/yyyy",
      "03/07/2026, MM/dd/yyyy",
      "12/31/2026, MM/dd/yyyy",
      "25/13/2026, MM/dd/yyyy"
   })
   void dayFirstOnlyWhenTheFirstFieldCannotBeAMonth(String value, String expected) {
      assertEquals(expected, TextUtil.getDateType(value).getFormat());
   }
}
