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
package inetsoft.graph.element;

import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GanttCriticalPath.Result;
import inetsoft.graph.element.GanttCriticalPathRows.Columns;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Reading the tasks and links of a cell's rows and computing the critical path.
 */
@Tag("core")
class GanttCriticalPathRowsTest {
   private static final Columns COLS =
      new Columns("Task", "Pred", "Type", "Lag", "Start", "End");

   private static DataSet data(Object[]... rows) {
      List<Object[]> list = new ArrayList<>();
      list.add(new Object[] { "Task", "Pred", "Type", "Lag", "Start", "End" });
      list.addAll(List.of(rows));
      return new DefaultDataSet(list.toArray(new Object[0][]));
   }

   private static Object[] row(String id, String pred, String type, Object lag, Object start,
                               Object end)
   {
      return new Object[] { id, pred, type, lag, start, end };
   }

   private static LocalDate d(String s) {
      return LocalDate.parse(s);
   }

   @Test
   void fixtureRowsGiveTheCriticalSets() {
      DataSet ds = data(
         row("T01", null, null, null, d("2026-12-14"), d("2026-12-16")),
         row("T02", "T01", "FS", 0, d("2026-12-17"), d("2026-12-23")),
         row("T03", "T01", "FS", 0, d("2026-12-17"), d("2026-12-22")),
         row("T04", "T02", "FS", 0, d("2026-12-24"), d("2026-12-31")),
         row("T04", "T03", "FS", 0, d("2026-12-24"), d("2026-12-31")),
         row("T05", "T02", "FS", 0, d("2026-12-24"), d("2026-12-30")),
         row("T06", "T04", "FS", 0, d("2027-01-01"), d("2027-01-05")),
         row("T06", "T05", "FS", 0, d("2027-01-01"), d("2027-01-05")),
         row("T07", "T06", "FS", 0, d("2027-01-06"), d("2027-01-11")),
         row("T08", "T04", "SS", 2, d("2026-12-28"), d("2027-01-11")),
         row("T08", "T07", "FF", 0, d("2026-12-28"), d("2027-01-11")),
         row("T09", "T06", "FS", -1, d("2027-01-05"), d("2027-01-06")),
         row("T10", "T11", "SF", 0, d("2027-01-04"), d("2027-01-11")),
         row("T11", "T07", "FS", 0, d("2027-01-12"), d("2027-01-12")),
         row("T11", "T08", "FS", 0, d("2027-01-12"), d("2027-01-12")),
         row("T11", "T09", "FS", 0, d("2027-01-12"), d("2027-01-12")));
      Result r = GanttCriticalPathRows.compute(ds, COLS);
      assertEquals(Set.of("T01", "T02", "T04", "T06", "T07", "T08", "T11"), r.criticalTasks());
      assertEquals(8, r.criticalLinks().size());
      assertEquals(1, (int) r.taskSlack().get("T03"));
      assertEquals(3, (int) r.taskSlack().get("T09"));
   }

   @Test
   void severalRowsUseEarliestStartAndLatestEnd() {
      // A ends Wed, B starts Thu. B's two rows: the Thu-Thu one and Thu-Fri, so B spans
      // Thu-Fri; with C after it on Mon, everything is tight only if B's end is Fri
      DataSet ds = data(
         row("A", null, null, null, d("2027-01-04"), d("2027-01-06")),
         row("B", "A", "FS", 0, d("2027-01-07"), d("2027-01-07")),
         row("B", "A", "FS", 0, d("2027-01-07"), d("2027-01-08")),
         row("C", "B", "FS", 0, d("2027-01-11"), d("2027-01-11")));
      Result r = GanttCriticalPathRows.compute(ds, COLS);
      assertEquals(Set.of("A", "B", "C"), r.criticalTasks());
      assertEquals(0, (int) r.taskSlack().get("B"));

      // B's earlier row starts Mon 04 (before A ends): earliest start 04 is used
      DataSet early = data(
         row("A", null, null, null, d("2027-01-04"), d("2027-01-06")),
         row("B", "A", "FS", 0, d("2027-01-07"), d("2027-01-08")),
         row("B", "A", "FS", 0, d("2027-01-05"), d("2027-01-08")));
      Result e = GanttCriticalPathRows.compute(early, COLS);
      // the link A->B is violated (B starts 05), still counted as tight
      assertEquals(0, (int) e.linkSlack().values().iterator().next());
   }

   @Test
   void nullEndUsesTheStart() {
      DataSet ds = data(
         row("A", null, null, null, d("2027-01-04"), null),
         row("B", "A", "FS", 0, d("2027-01-05"), null));
      Result r = GanttCriticalPathRows.compute(ds, COLS);
      assertEquals(Set.of("A", "B"), r.criticalTasks());
   }

   @Test
   void dateTypesReadAsTheSameDate() {
      java.util.Date util = java.sql.Date.valueOf("2027-01-04");
      java.util.Date utilDate = new java.util.Date(java.sql.Timestamp.valueOf("2027-01-04 10:30:00").getTime());
      java.sql.Timestamp ts = java.sql.Timestamp.valueOf("2027-01-04 23:59:00");
      Object[] starts = { util, utilDate, ts, d("2027-01-04"),
                          d("2027-01-04").atTime(8, 0) };

      for(Object start : starts) {
         // A ends on a Saturday: counts as the next Monday, so B (Tue) is tight to it
         DataSet ds = data(
            row("A", null, null, null, start, d("2027-01-09")),
            row("B", "A", "FS", 0, d("2027-01-12"), d("2027-01-12")));
         Result r = GanttCriticalPathRows.compute(ds, COLS);
         assertEquals(Set.of("A", "B"), r.criticalTasks(), String.valueOf(start.getClass()));
      }

      // the start date matters: SS link, B starts on the same day as A
      DataSet ss = data(
         row("A", null, null, null, ts, d("2027-01-05")),
         row("B", "A", "SS", 0, d("2027-01-04"), d("2027-01-05")));
      assertEquals(0, (int) GanttCriticalPathRows.compute(ss, COLS).taskSlack().get("A"));
   }

   @Test
   void unreadableDatesExcludeTheTask() {
      DataSet num = data(
         row("A", null, null, null, 5.0, d("2027-01-05")),
         row("B", "A", "FS", 0, d("2027-01-06"), d("2027-01-07")));
      assertSame(Result.EMPTY, GanttCriticalPathRows.compute(num, COLS));

      DataSet str = data(
         row("A", null, null, null, "not a date", d("2027-01-05")),
         row("B", "A", "FS", 0, d("2027-01-06"), d("2027-01-07")));
      assertSame(Result.EMPTY, GanttCriticalPathRows.compute(str, COLS));

      // a third task keeps its own result
      DataSet three = data(
         row("A", null, null, null, 5.0, d("2027-01-05")),
         row("B", "A", "FS", 0, d("2027-01-06"), d("2027-01-07")),
         row("C", "B", "FS", 0, d("2027-01-08"), d("2027-01-08")));
      Result r = GanttCriticalPathRows.compute(three, COLS);
      assertEquals(Set.of("B", "C"), r.taskSlack().keySet());
   }

   @Test
   void noLinkColumnOrNoRowsIsEmpty() {
      assertSame(Result.EMPTY, GanttCriticalPathRows.compute(
         data(row("A", null, null, null, d("2027-01-04"), d("2027-01-05"))),
         new Columns("Task", null, null, null, "Start", "End")));
      assertSame(Result.EMPTY, GanttCriticalPathRows.compute(
         data(row("A", null, null, null, d("2027-01-04"), d("2027-01-05"))),
         new Columns("Task", "Missing", null, null, "Start", "End")));
      assertSame(Result.EMPTY, GanttCriticalPathRows.compute(data(), COLS));
   }

   @Test
   void readLinksParsesEachRowOnceAndDropsRepeats() {
      DataSet ds = data(
         row("B", "A", "FS", 0, d("2027-01-06"), d("2027-01-07")),
         row("B", "A", "FS", 0, d("2027-01-06"), d("2027-01-07")),
         row("A", "A", "FS", 0, d("2027-01-04"), d("2027-01-05")));
      assertEquals(List.of(new GanttLink("A", "B", GanttLinkType.FS, 0)),
                   GanttCriticalPathRows.readLinks(ds, COLS));
   }
}
