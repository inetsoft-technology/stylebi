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
package inetsoft.report.composition.execution;

import inetsoft.report.composition.execution.DataFreshnessTracker.Fetch;
import inetsoft.web.viewsheet.command.SetDataFreshnessCommand;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83868 criteria 7, 8, 9 and 17: the oldest fetch time over the tables on screen, the MV
 * flag and the send-on-change rule. The expected values are the ones of the issue text, not
 * read back from the code. Pure logic, so no Spring bean is reached and no context is set up.
 */
@Tag("core")
class DataFreshnessTrackerTest {
   private static long at(int hour, int minute, int second) {
      return LocalDateTime.of(2026, 12, 10, hour, minute, second)
         .atZone(ZoneId.of("UTC")).toInstant().toEpochMilli();
   }

   // criterion 17 (a)
   @Test
   void twoPlainTablesGiveTheOlderTimeAndNotMv() {
      SetDataFreshnessCommand c = DataFreshnessTracker.compute(
         List.of(new Fetch(at(9, 0, 0), false), new Fetch(at(9, 10, 0), false)));

      assertEquals(at(9, 0, 0), c.getOldestFetchTime());
      assertFalse(c.isMvBacked());
      assertNull(c.getMvTime());
   }

   // criterion 17 (b), criterion 6
   @Test
   void mvTableAndPlainTableGiveTheMvTimeAndNotMvBacked() {
      SetDataFreshnessCommand c = DataFreshnessTracker.compute(
         List.of(new Fetch(at(3, 0, 0), true), new Fetch(at(9, 10, 0), false)));

      assertEquals(at(3, 0, 0), c.getOldestFetchTime());
      assertFalse(c.isMvBacked());
      assertNull(c.getMvTime());
   }

   // criterion 17 (c)
   @Test
   void mvOnlyGivesMvTimeAndMvBacked() {
      SetDataFreshnessCommand c = DataFreshnessTracker.compute(
         List.of(new Fetch(at(3, 0, 0), true)));

      assertEquals(at(3, 0, 0), c.getOldestFetchTime());
      assertEquals(at(3, 0, 0), c.getMvTime());
      assertTrue(c.isMvBacked());
   }

   // criterion 7: A fetched 09:00 and B 09:10 by another session, opened at 10:00 -> 09:00
   @Test
   void openedFromSharedResultsShowsTheFetchTimeNotTheOpenTime() {
      SetDataFreshnessCommand c = DataFreshnessTracker.compute(
         List.of(new Fetch(at(9, 0, 0), false), new Fetch(at(9, 10, 0), false)));

      assertEquals(at(9, 0, 0), c.getOldestFetchTime());
      assertNotEquals(at(10, 0, 0), c.getOldestFetchTime());
   }

   // criterion 8: the click at 10:05 does not matter, A 10:05:02 and B 10:05:03 -> 10:05:02
   @Test
   void refreshGivesTheOldestQueryTime() {
      SetDataFreshnessCommand c = DataFreshnessTracker.compute(
         List.of(new Fetch(at(10, 5, 2), false), new Fetch(at(10, 5, 3), false)));

      assertEquals(at(10, 5, 2), c.getOldestFetchTime());
   }

   // criterion 9: 10:20 re-queries A -> still 10:05; 10:30 re-queries B -> 10:20
   @Test
   void selectionSequenceRaisesTheMinimumAndSendsOnlyOnChange() {
      DataFreshnessTracker tracker = new DataFreshnessTracker();
      Fetch a = new Fetch(at(10, 5, 2), false);
      Fetch b = new Fetch(at(10, 5, 3), false);

      SetDataFreshnessCommand first = tracker.update(List.of(a, b));
      assertEquals(at(10, 5, 2), first.getOldestFetchTime());

      // A re-queried at 10:20, B (10:05:03) is the oldest: the time rises to 10:05:03 which is
      // shown as 10:05 (minute resolution) and is a different value, so it is sent
      SetDataFreshnessCommand second = tracker.update(List.of(new Fetch(at(10, 20, 0), false), b));
      assertEquals(at(10, 5, 3), second.getOldestFetchTime());

      // B re-queried at 10:30: the oldest is A at 10:20
      SetDataFreshnessCommand third =
         tracker.update(List.of(new Fetch(at(10, 20, 0), false), new Fetch(at(10, 30, 0), false)));
      assertEquals(at(10, 20, 0), third.getOldestFetchTime());
   }

   // criterion 17: a repeated reset with the same result sends nothing
   @Test
   void sameResultTwiceSendsOneCommand() {
      DataFreshnessTracker tracker = new DataFreshnessTracker();
      List<Fetch> fetches = List.of(new Fetch(at(9, 0, 0), false), new Fetch(at(9, 10, 0), false));

      assertNotNull(tracker.update(fetches));
      assertNull(tracker.update(fetches));
      assertNull(tracker.update(List.of(new Fetch(at(9, 10, 0), false), new Fetch(at(9, 0, 0), false))));
   }

   // criterion 17: a change of the MV flag alone is sent
   @Test
   void flagChangeIsSent() {
      DataFreshnessTracker tracker = new DataFreshnessTracker();

      assertNotNull(tracker.update(List.of(new Fetch(at(3, 0, 0), true))));
      assertNotNull(tracker.update(List.of(new Fetch(at(3, 0, 0), true), new Fetch(at(9, 0, 0), false))));
   }

   // criterion 10: no fetch (snapshot, embedded, no query) gives no command
   @Test
   void noFetchGivesNoCommand() {
      DataFreshnessTracker tracker = new DataFreshnessTracker();

      assertNull(DataFreshnessTracker.compute(List.of()));
      assertNull(DataFreshnessTracker.compute(null));
      assertNull(tracker.update(List.of()));
   }
}
