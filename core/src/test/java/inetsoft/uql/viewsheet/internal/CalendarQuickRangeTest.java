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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.*;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85437, criteria D1 and G11: the quick range resolver takes an injectable clock and zone,
 * the "today" of a quick range is the server's, not the browser's.
 */
@Tag("core")
class CalendarQuickRangeTest {
   private static final ZoneId UTC = ZoneOffset.UTC;

   @AfterEach
   void tearDown() {
      CalendarQuickRange.setClockForTesting(null);
   }

   private static CalendarQuickRange on(String day, ZoneId zone) {
      Instant noon = LocalDate.parse(day).atTime(12, 0).atZone(zone).toInstant();
      return new CalendarQuickRange(Clock.fixed(noon, zone), zone);
   }

   private static String range(CalendarQuickRange resolver, String id) {
      CalendarQuickRange.DateRange r = resolver.resolve(id).orElseThrow();
      return r.from() + "/" + r.to();
   }

   /**
    * D1: for a server date of 17 Sep 2024.
    */
   @ParameterizedTest(name = "D1 {0} = {1}")
   @CsvSource({
      "today,2024-09-17/2024-09-17",
      "yesterday,2024-09-16/2024-09-16",
      "last7days,2024-09-10/2024-09-16",
      "last28days,2024-08-20/2024-09-16",
      "last30days,2024-08-18/2024-09-16",
      "thisMonth,2024-09-01/2024-09-17",
      "lastMonth,2024-08-01/2024-08-31",
      "thisYear,2024-01-01/2024-09-17"
   })
   void d1EightEntriesOn17Sep2024(String id, String expected) {
      assertEquals(expected, range(on("2024-09-17", UTC), id));
   }

   /**
    * D1: the year boundary, today 2 Jan: Last 7 days begins on 26 Dec of the year before.
    */
   @Test
   void d1YearBoundary() {
      CalendarQuickRange r = on("2025-01-02", UTC);
      assertEquals("2024-12-26/2025-01-01", range(r, "last7days"));
      assertEquals("2024-12-05/2025-01-01", range(r, "last28days"));
      assertEquals("2024-12-03/2025-01-01", range(r, "last30days"));
      assertEquals("2024-12-01/2024-12-31", range(r, "lastMonth"));
      assertEquals("2025-01-01/2025-01-02", range(r, "thisMonth"));
      assertEquals("2025-01-01/2025-01-02", range(r, "thisYear"));
      assertEquals("2025-01-01/2025-01-01", range(r, "yesterday"));
   }

   @Test
   void d1LastMonthOfMarchInLeapYear() {
      assertEquals("2024-02-01/2024-02-29", range(on("2024-03-15", UTC), "lastMonth"));
   }

   @Test
   void idAndEnglishLabelBothResolveCaseInsensitive() {
      CalendarQuickRange r = on("2024-09-17", UTC);

      for(String id : CalendarQuickRange.BUILT_INS) {
         // All time is the control's data range: the clock does not resolve it
         if(CalendarQuickRange.ALL_TIME.equals(id)) {
            continue;
         }

         String label = CalendarQuickRange.labelOf(id);
         assertEquals(range(r, id), range(r, label), label);
         assertEquals(range(r, id), range(r, label.toUpperCase()), label);
         assertEquals(id, CalendarQuickRange.toId(label.toLowerCase()), label);
      }

      assertEquals("Last 7 days", CalendarQuickRange.labelOf("last7days"));
      assertEquals("Last 28 days", CalendarQuickRange.labelOf("last28days"));
      assertEquals("This year", CalendarQuickRange.labelOf("thisYear"));
   }

   @Test
   void unknownValuesResolveToNothing() {
      CalendarQuickRange r = on("2024-09-17", UTC);
      assertTrue(r.resolve(null).isEmpty());
      assertTrue(r.resolve("").isEmpty());
      assertTrue(r.resolve("last 8 days").isEmpty());
      assertTrue(r.resolve("allTime").isEmpty());
      assertFalse(CalendarQuickRange.isBuiltIn("Last 7 days"), "a label is not a stored token");
      assertTrue(CalendarQuickRange.isBuiltIn("last7days"));
      assertEquals(15, CalendarQuickRange.BUILT_INS.size());
      assertEquals(8, CalendarQuickRange.LEGACY_BUILT_INS.size());
   }

   @Test
   void tokensUseAZeroBasedMonth() {
      assertEquals("d2024-8-1", CalendarQuickRange.toToken(LocalDate.of(2024, 9, 1)));
      assertEquals(LocalDate.of(2024, 9, 14), CalendarQuickRange.parseToken("d2024-8-14"));
      assertNull(CalendarQuickRange.parseToken("w2024-8-2"));
      assertNull(CalendarQuickRange.parseToken("m2024-8"));
      assertNull(CalendarQuickRange.parseToken("d2024-8"));
      assertNull(CalendarQuickRange.parseToken(null));
      assertArrayEquals(new String[] { "d2024-8-10", "d2024-8-16" },
                        on("2024-09-17", UTC).resolve("last7days").orElseThrow().toTokens());
   }

   /**
    * G11: the same instant is a different day in different zones, and the result depends on the
    * zone of the server only: the zone of the clock does not matter, the zone passed does.
    */
   @Test
   void g11ResultDependsOnTheServerZoneOnly() {
      // 2024-09-16 20:00 UTC: 17 Sep 08:00 in Auckland, 16 Sep 13:00 in Los Angeles
      Instant instant = Instant.parse("2024-09-16T20:00:00Z");
      ZoneId auckland = ZoneId.of("Pacific/Auckland");
      ZoneId losAngeles = ZoneId.of("America/Los_Angeles");
      ZoneId tokyo = ZoneId.of("Asia/Tokyo");

      for(ZoneId clockZone : new ZoneId[] { UTC, auckland, losAngeles, tokyo }) {
         Clock clock = Clock.fixed(instant, clockZone);
         assertEquals(LocalDate.of(2024, 9, 17),
                      new CalendarQuickRange(clock, auckland).today(), "clock zone " + clockZone);
         assertEquals(LocalDate.of(2024, 9, 16),
                      new CalendarQuickRange(clock, losAngeles).today(), "clock zone " + clockZone);
         assertEquals("2024-09-10/2024-09-16",
                      range(new CalendarQuickRange(clock, auckland), "last7days"));
         assertEquals("2024-09-09/2024-09-15",
                      range(new CalendarQuickRange(clock, losAngeles), "last7days"));
      }

      // without a zone argument the clock's own zone is the server zone
      assertEquals(LocalDate.of(2024, 9, 17),
                   new CalendarQuickRange(Clock.fixed(instant, auckland)).today());
   }

   /**
    * G11: the server's resolver reads the JVM default zone. The expected day is computed from
    * the zone this JVM was started with (-Duser.timezone), here and in the CI run alike.
    */
   @Test
   void g11CurrentUsesTheJvmDefaultZone() {
      Instant instant = Instant.parse("2024-09-16T20:00:00Z");
      CalendarQuickRange.setClockForTesting(Clock.fixed(instant, UTC));
      TimeZone saved = TimeZone.getDefault();

      try {
         for(String zone : new String[] { "Pacific/Auckland", "America/Los_Angeles", "UTC" }) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone));
            LocalDate expected = instant.atZone(ZoneId.of(zone)).toLocalDate();
            assertEquals(expected, CalendarQuickRange.current().today(), zone);
         }

         // the zone this JVM runs in, as given by -Duser.timezone when the run sets it
         TimeZone.setDefault(saved);
         assertEquals(instant.atZone(saved.toZoneId()).toLocalDate(),
                      CalendarQuickRange.current().today(), "JVM zone " + saved.getID());
      }
      finally {
         TimeZone.setDefault(saved);
      }
   }
}
