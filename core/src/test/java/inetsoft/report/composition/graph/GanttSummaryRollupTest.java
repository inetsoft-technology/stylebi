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

package inetsoft.report.composition.graph;

import inetsoft.graph.data.DefaultDataSet;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure computation over a DefaultDataSet, no Spring context needed. Dates are held as Date
 * objects, the type the Gantt data holds; the Number path is covered by toMillis directly.
 */
@Tag("core")
class GanttSummaryRollupTest {
   private static Date d(long v) {
      return new Date(v);
   }

   private static GanttSummaryRollup full(DefaultDataSet data) {
      return new GanttSummaryRollup(data, "Start", "End", "Milestone", "Progress", "BStart",
                                    "BEnd");
   }

   private static DefaultDataSet data(Object[]... rows) {
      Object[][] all = new Object[rows.length + 1][];
      all[0] = new Object[] { "Group", "Start", "End", "Milestone", "Progress", "BStart", "BEnd" };
      System.arraycopy(rows, 0, all, 1, rows.length);
      return new DefaultDataSet(all);
   }

   private static Object[] row(String g, Object s, Object e, Object m, Object p, Object bs,
                               Object be)
   {
      return new Object[] { g, s, e, m, p, bs, be };
   }

   private static Object[] row(String g, Object s, Object e) {
      return row(g, s, e, null, null, null, null);
   }

   private static GanttSummaryRollup.Summary only(GanttSummaryRollup r) {
      List<GanttSummaryRollup.Summary> list = r.rollup(List.of("Group"));
      assertEquals(1, list.size());
      return list.get(0);
   }

   @Test
   void spanIsEarliestStartToLatestEnd() {
      GanttSummaryRollup.Summary s = only(full(data(
         row("A", d(3), d(9)), row("A", d(1), d(4)), row("A", d(6), d(12)))));
      assertEquals(d(1), s.start());
      assertEquals(d(12), s.end());
      assertEquals(3, s.taskCount());
      assertEquals(0, s.firstRow());
      assertEquals(List.of("A"), s.keys());
   }

   @Test
   void aBlankEndRowDoesNotCount() {
      GanttSummaryRollup.Summary s = only(full(data(
         row("A", d(5), d(9)), row("A", d(1), null))));
      assertEquals(1, s.taskCount());
      assertEquals(d(5), s.start());
      assertEquals(d(9), s.end());
   }

   @Test
   void aMilestoneOnlyRowDoesNotCount() {
      GanttSummaryRollup.Summary s = only(full(data(
         row("A", d(2), d(8)),
         row("A", d(1), d(1), "Go live", null, null, null),
         row("A", d(10), d(10)))));
      // the milestone-only row (Start = End, milestone) is out, the plain Start = End row is in
      assertEquals(2, s.taskCount());
      assertEquals(d(2), s.start());
      assertEquals(d(10), s.end());
   }

   @Test
   void aGroupWithNoCountedRowIsOmitted() {
      List<GanttSummaryRollup.Summary> list = full(data(
         row("A", d(1), null),
         row("A", d(2), d(2), "M", null, null, null),
         row("B", d(3), d(7)))).rollup(List.of("Group"));
      assertEquals(1, list.size());
      assertEquals(List.of("B"), list.get(0).keys());
   }

   @Test
   void baselineSpansTheRowsThatHaveBoth() {
      GanttSummaryRollup.Summary s = only(full(data(
         row("A", d(1), d(5), null, null, d(0), d(4)),
         row("A", d(2), d(6), null, null, d(1), null),
         row("A", d(3), d(9), null, null, d(2), d(11)))));
      assertEquals(d(0), s.baselineStart());
      assertEquals(d(11), s.baselineEnd());
   }

   @Test
   void noBaselineGivesNull() {
      GanttSummaryRollup.Summary s = only(full(data(row("A", d(1), d(5)))));
      assertNull(s.baselineStart());
      assertNull(s.baselineEnd());
   }

   @Test
   void progressIsDurationWeighted() {
      GanttSummaryRollup.Summary s = only(full(data(
         row("A", d(0), d(10), null, 1.0, null, null),
         row("A", d(10), d(20), null, 0.5, null, null),
         row("A", d(20), d(40), null, 0.0, null, null))));
      assertEquals(0.375, s.progress(), 1e-9);
   }

   @Test
   void progressClampsBeforeWeighting() {
      GanttSummaryRollup.Summary s = only(full(data(
         row("A", d(0), d(10), null, 1.5, null, null),
         row("A", d(10), d(20), null, -3.0, null, null))));
      assertEquals(0.5, s.progress(), 1e-9);
   }

   @Test
   void rowsWithoutProgressAreLeftOut() {
      GanttSummaryRollup.Summary s = only(full(data(
         row("A", d(0), d(10), null, 1.0, null, null),
         row("A", d(10), d(110)))));
      assertEquals(1.0, s.progress(), 1e-9);

      s = only(full(data(row("A", d(0), d(10)), row("A", d(10), d(30)))));
      assertNull(s.progress());
   }

   @Test
   void zeroTotalDurationGivesNullProgress() {
      GanttSummaryRollup.Summary s = only(full(data(
         row("A", d(4), d(4), null, 0.5, null, null),
         row("A", d(7), d(7), null, 1.0, null, null))));
      assertEquals(2, s.taskCount());
      assertNull(s.progress());
   }

   @Test
   void groupsKeepFirstAppearanceOrderAndKeys() {
      DefaultDataSet ds = new DefaultDataSet(new Object[][] {
         { "Site", "Area", "Start", "End" },
         { "Site 02", "Area 1", d(1), d(2) },
         { "Site 01", "Area 1", d(1), d(2) },
         { "Site 02", "Area 1", d(3), d(4) },
         { "Site 01", "Area 2", d(5), d(6) } });
      List<GanttSummaryRollup.Summary> list =
         new GanttSummaryRollup(ds, "Start", "End", null, null, null, null)
            .rollup(Arrays.asList("Site", "Area"));
      assertEquals(3, list.size());
      assertEquals(List.of("Site 02", "Area 1"), list.get(0).keys());
      assertEquals(2, list.get(0).taskCount());
      assertEquals(List.of("Site 01", "Area 1"), list.get(1).keys());
      assertEquals(1, list.get(1).firstRow());
      assertEquals(List.of("Site 01", "Area 2"), list.get(2).keys());
      assertEquals(3, list.get(2).firstRow());
   }

   @Test
   void unboundOptionalFieldsAreAllowed() {
      DefaultDataSet ds = new DefaultDataSet(new Object[][] {
         { "Group", "Start", "End" },
         { "A", d(1), d(5) },
         { "A", d(2), d(2) } });
      GanttSummaryRollup.Summary s = only(
         new GanttSummaryRollup(ds, "Start", "End", null, null, null, null));
      assertEquals(2, s.taskCount());
      assertNull(s.progress());
      assertNull(s.baselineStart());
      assertNull(s.baselineEnd());
   }

   // Group, Task, Start, End, Milestone, Progress: a task has a row per milestone, each
   // repeating its Start, End and Progress
   private static DefaultDataSet tasks(Object[]... rows) {
      Object[][] all = new Object[rows.length + 1][];
      all[0] = new Object[] { "Group", "Task", "Start", "End", "Milestone", "Progress" };
      System.arraycopy(rows, 0, all, 1, rows.length);
      return new DefaultDataSet(all);
   }

   private static final List<String> SEGMENT = List.of("Group", "Task", "Start", "End");

   private static GanttSummaryRollup.Summary onlyTask(DefaultDataSet data) {
      List<GanttSummaryRollup.Summary> list =
         new GanttSummaryRollup(data, "Start", "End", "Milestone", "Progress", null, null)
            .rollup(List.of("Group"), SEGMENT);
      assertEquals(1, list.size());
      return list.get(0);
   }

   @Test
   void theMilestoneRowsOfOneTaskCountOnce() {
      // T1: 10 days, 100%, three milestones; T2: 10 days, 0%, one milestone
      GanttSummaryRollup.Summary s = onlyTask(tasks(
         new Object[] { "A", "T1", d(0), d(10), d(2), 1.0 },
         new Object[] { "A", "T1", d(0), d(10), d(5), 1.0 },
         new Object[] { "A", "T1", d(0), d(10), d(8), 1.0 },
         new Object[] { "A", "T2", d(10), d(20), d(15), 0.0 }));

      assertEquals(2, s.taskCount());
      assertEquals(0.5, s.progress(), 1e-9);
      assertEquals(d(0), s.start());
      assertEquals(d(20), s.end());
   }

   @Test
   void rowsDifferingOnlyInTheMilestoneCollapseToOne() {
      GanttSummaryRollup.Summary s = onlyTask(tasks(
         new Object[] { "A", "T1", d(0), d(10), d(2), 0.5 },
         new Object[] { "A", "T1", d(0), d(10), null, 0.5 },
         new Object[] { "A", "T1", d(0), d(10), d(9), 0.5 }));

      assertEquals(1, s.taskCount());
      assertEquals(0.5, s.progress(), 1e-9);
   }

   @Test
   void rowsDifferingInADimOrTheSpanAreSeparateTasks() {
      GanttSummaryRollup.Summary s = onlyTask(tasks(
         new Object[] { "A", "T1", d(0), d(10), d(2), 1.0 },
         // another task with the same span
         new Object[] { "A", "T2", d(0), d(10), d(2), 1.0 },
         // a second segment of T1 (another Start and End)
         new Object[] { "A", "T1", d(20), d(30), null, 0.0 },
         new Object[] { "A", "T1", d(20), d(40), null, 0.0 }));

      assertEquals(4, s.taskCount());
   }

   @Test
   void withNoSegmentKeysEveryRowCounts() {
      DefaultDataSet data = tasks(
         new Object[] { "A", "T1", d(0), d(10), d(2), 1.0 },
         new Object[] { "A", "T1", d(0), d(10), d(5), 1.0 });

      assertEquals(2, new GanttSummaryRollup(data, "Start", "End", "Milestone", "Progress",
                                             null, null).rollup(List.of("Group")).get(0)
                      .taskCount());
   }

   @Test
   void toMillisReadsDatesAndNumbers() {
      assertEquals(42L, GanttSummaryRollup.toMillis(new Date(42)));
      assertEquals(42L, GanttSummaryRollup.toMillis(42));
      assertEquals(42L, GanttSummaryRollup.toMillis(42.0));
   }
}
