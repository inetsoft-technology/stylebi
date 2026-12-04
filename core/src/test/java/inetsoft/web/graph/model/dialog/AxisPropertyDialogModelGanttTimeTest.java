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
package inetsoft.web.graph.model.dialog;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
 import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The Gantt time axis dialog sends and shows its minimum and maximum as yyyy-MM-dd calendar
 * dates; the server converts them to epoch milliseconds in the server time zone.
 */
@Tag("core")
class AxisPropertyDialogModelGanttTimeTest {
   @BeforeEach
   void setZone() {
      saved = TimeZone.getDefault();
      TimeZone.setDefault(TimeZone.getTimeZone("Asia/Singapore")); // UTC+8, no DST
   }

   @AfterEach
   void restoreZone() {
      TimeZone.setDefault(saved);
   }

   @Test
   void minimumIsStartOfDayInServerZone() {
      long ms = AxisPropertyDialogModel.parseTime("2026-05-01", false);
      long expected = LocalDate.of(2026, 5, 1).atStartOfDay(ZoneId.of("Asia/Singapore"))
         .toInstant().toEpochMilli();

      assertEquals(expected, ms);
      // 2026-04-30T16:00Z, not shifted by the zone offset
      assertEquals(Instant.parse("2026-04-30T16:00:00Z").toEpochMilli(), ms);
   }

   @Test
   void maximumIsEndOfDayInServerZone() {
      long ms = AxisPropertyDialogModel.parseTime("2026-05-01", true);

      // the whole of May 1 (server zone) is inside the bound, and May 2 is not
      assertEquals(Instant.parse("2026-05-01T15:59:59.999Z").toEpochMilli(), ms);
      long mayFirstNoon = LocalDate.of(2026, 5, 1).atTime(12, 0)
         .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
      assertTrue(mayFirstNoon <= ms);
   }

   @Test
   void dateRoundTripsForBothBounds() {
      for(String date : new String[] { "2026-05-01", "2026-01-01", "2026-12-31", "2026-03-29" }) {
         assertEquals(date, AxisPropertyDialogModel.formatDate(
            AxisPropertyDialogModel.parseTime(date, false)));
         assertEquals(date, AxisPropertyDialogModel.formatDate(
            AxisPropertyDialogModel.parseTime(date, true)));
      }
   }

   @Test
   void storedMillisecondsShowTheServerZoneDate() {
      // 2026-04-30T16:00Z is May 1 in UTC+8; a UTC conversion would show April 30
      long ms = Instant.parse("2026-04-30T16:00:00Z").toEpochMilli();
      assertEquals("2026-05-01", AxisPropertyDialogModel.formatDate(ms));
      assertEquals("", AxisPropertyDialogModel.formatDate(null));
   }

   @Test
   void legacyNumericBoundKeepsItsValue() {
      assertEquals(1777564800000L, AxisPropertyDialogModel.parseTime("1777564800000", false));
      assertEquals(1777564800000L, AxisPropertyDialogModel.parseTime("1.7775648E12", true));
   }

   @Test
   void blankIsNull() {
      assertNull(AxisPropertyDialogModel.parseTime(null, false));
      assertNull(AxisPropertyDialogModel.parseTime("  ", true));
   }

   private TimeZone saved;
}
