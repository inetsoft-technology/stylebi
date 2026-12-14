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
package inetsoft.uql.path;


import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.text.Format;
import java.time.Instant;
import java.util.Date;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #83918: the seconds fraction of a value is read as a decimal when the format has ss.SSS.
 */
@Tag("core")
class XSelectionNormalizeFractionTest {
   @Test
   void fractionIsADecimal() {
      assertEquals("2026-02-05 14:30:00.500", normalize("yyyy-MM-dd HH:mm:ss.SSS",
                                                         "2026-02-05 14:30:00.5"));
      assertEquals("2026-02-05 14:30:00.123", normalize("yyyy-MM-dd HH:mm:ss.SSS",
                                                         "2026-02-05 14:30:00.123456"));
      assertEquals("2026-02-05 14:30:00.000", normalize("yyyy-MM-dd HH:mm:ss.SSS",
                                                         "2026-02-05 14:30:00"));
   }

   // the seconds are the last :dd:dd, not a colon separated date
   @Test
   void colonSeparatedDate() {
      String fmt = "yyyy:MM:dd HH:mm:ss.SSS";
      assertEquals("2026:02:05 14:30:00.123", normalize(fmt, "2026:02:05 14:30:00.123"));
      assertEquals("2026:02:05 14:30:00.123", normalize(fmt, "2026:02:05 14:30:00.123456"));
      assertEquals("2026:02:05 14:30:00.000", normalize(fmt, "2026:02:05 14:30:00"));
      assertParses("2026-02-05T14:30:00.123Z", fmt, "2026:02:05 14:30:00.123456", "UTC");
   }

   @Test
   void timeOnlyAndOffsetAfterTheFraction() {
      assertEquals("14:30:00.120", normalize("HH:mm:ss.SSS", "14:30:00.12"));
      assertEquals("2026-02-05T14:30:00.123+01:00",
                   normalize("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "2026-02-05T14:30:00.123456789+01:00"));
      assertEquals("2026-02-05T14:30:00.000+01:00",
                   normalize("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "2026-02-05T14:30:00+01:00"));
   }

   // ten digits is not a fraction this reads, and other formats are left alone
   @Test
   void unchanged() {
      assertEquals("2026-02-05 14:30:00.1234567890",
                   normalize("yyyy-MM-dd HH:mm:ss.SSS", "2026-02-05 14:30:00.1234567890"));
      assertEquals("2026-02-05 14:30:00.5", normalize("yyyy-MM-dd HH:mm:ss.S",
                                                       "2026-02-05 14:30:00.5"));
      assertEquals("2026-02-05 14:30:00", normalize("yyyy-MM-dd HH:mm:ss", "2026-02-05 14:30:00"));
   }

   private static String normalize(String pattern, String value) {
      return XSelection.normalizeFraction(value, Tool.createDateFormat(pattern));
   }

   private static void assertParses(String expected, String pattern, String value, String zone) {
      TimeZone old = TimeZone.getDefault();

      try {
         TimeZone.setDefault(TimeZone.getTimeZone(zone));
         Format fmt = Tool.createDateFormat(pattern);
         Date date = (Date) fmt.parseObject(XSelection.normalizeFraction(value, fmt));
         assertEquals(Instant.parse(expected), Instant.ofEpochMilli(date.getTime()));
      }
      catch(java.text.ParseException e) {
         throw new AssertionError(e);
      }
      finally {
         TimeZone.setDefault(old);
      }
   }
}
