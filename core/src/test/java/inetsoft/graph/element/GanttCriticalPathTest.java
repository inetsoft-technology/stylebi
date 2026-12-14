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

import inetsoft.graph.element.GanttCriticalPath.Result;
import inetsoft.graph.element.GanttCriticalPath.Task;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class GanttCriticalPathTest {
   private static Task t(String id, String start, String end) {
      return new Task(id, LocalDate.parse(start), LocalDate.parse(end));
   }

   private static GanttLink l(String p, String s, GanttLinkType type, double lag) {
      return new GanttLink(p, s, type, lag);
   }

   private static List<Task> tasks() {
      return List.of(
         t("T01", "2026-12-14", "2026-12-16"), t("T02", "2026-12-17", "2026-12-23"),
         t("T03", "2026-12-17", "2026-12-22"), t("T04", "2026-12-24", "2026-12-31"),
         t("T05", "2026-12-24", "2026-12-30"), t("T06", "2027-01-01", "2027-01-05"),
         t("T07", "2027-01-06", "2027-01-11"), t("T08", "2026-12-28", "2027-01-11"),
         t("T09", "2027-01-05", "2027-01-06"), t("T10", "2027-01-04", "2027-01-11"),
         t("T11", "2027-01-12", "2027-01-12"));
   }

   private static final GanttLink L01_02 = l("T01", "T02", GanttLinkType.FS, 0);
   private static final GanttLink L01_03 = l("T01", "T03", GanttLinkType.FS, 0);
   private static final GanttLink L02_04 = l("T02", "T04", GanttLinkType.FS, 0);
   private static final GanttLink L03_04 = l("T03", "T04", GanttLinkType.FS, 0);
   private static final GanttLink L02_05 = l("T02", "T05", GanttLinkType.FS, 0);
   private static final GanttLink L04_06 = l("T04", "T06", GanttLinkType.FS, 0);
   private static final GanttLink L05_06 = l("T05", "T06", GanttLinkType.FS, 0);
   private static final GanttLink L06_07 = l("T06", "T07", GanttLinkType.FS, 0);
   private static final GanttLink L04_08 = l("T04", "T08", GanttLinkType.SS, 2);
   private static final GanttLink L07_08 = l("T07", "T08", GanttLinkType.FF, 0);
   private static final GanttLink L06_09 = l("T06", "T09", GanttLinkType.FS, -1);
   private static final GanttLink L11_10 = l("T11", "T10", GanttLinkType.SF, 0);
   private static final GanttLink L07_11 = l("T07", "T11", GanttLinkType.FS, 0);
   private static final GanttLink L08_11 = l("T08", "T11", GanttLinkType.FS, 0);
   private static final GanttLink L09_11 = l("T09", "T11", GanttLinkType.FS, 0);

   private static List<GanttLink> links() {
      return List.of(L01_02, L01_03, L02_04, L03_04, L02_05, L04_06, L05_06, L06_07, L04_08,
                     L07_08, L06_09, L11_10, L07_11, L08_11, L09_11);
   }

   @Test
   void linkSlackOfTheFixture() {
      Result r = GanttCriticalPath.compute(tasks(), links());
      assertEquals(0, (int) r.linkSlack().get(L01_02));
      assertEquals(0, (int) r.linkSlack().get(L01_03));
      assertEquals(0, (int) r.linkSlack().get(L02_04));
      assertEquals(1, (int) r.linkSlack().get(L03_04));
      assertEquals(0, (int) r.linkSlack().get(L02_05));
      assertEquals(0, (int) r.linkSlack().get(L04_06));
      assertEquals(1, (int) r.linkSlack().get(L05_06));
      assertEquals(0, (int) r.linkSlack().get(L06_07));
      assertEquals(0, (int) r.linkSlack().get(L04_08));
      assertEquals(0, (int) r.linkSlack().get(L07_08));
      assertEquals(0, (int) r.linkSlack().get(L06_09));
      assertEquals(0, (int) r.linkSlack().get(L11_10));
      assertEquals(0, (int) r.linkSlack().get(L07_11));
      assertEquals(0, (int) r.linkSlack().get(L08_11));
      assertEquals(3, (int) r.linkSlack().get(L09_11));
   }

   @Test
   void criticalTasksAndLinksOfTheFixture() {
      Result r = GanttCriticalPath.compute(tasks(), links());
      assertEquals(Set.of("T01", "T02", "T04", "T06", "T07", "T08", "T11"), r.criticalTasks());
      assertEquals(Set.of(L01_02, L02_04, L04_06, L06_07, L04_08, L07_08, L07_11, L08_11),
                   r.criticalLinks());
      assertFalse(r.isEmpty());
   }

   @Test
   void taskSlackOfTheFixture() {
      Result r = GanttCriticalPath.compute(tasks(), links());
      assertEquals(1, (int) r.taskSlack().get("T03"));
      assertEquals(1, (int) r.taskSlack().get("T05"));
      assertEquals(3, (int) r.taskSlack().get("T09"));
      assertEquals(1, (int) r.taskSlack().get("T10"));
      // regression: the SF link to T10 must not give T11 slack (project finish bound)
      assertEquals(0, (int) r.taskSlack().get("T11"));
   }

   @Test
   void cycleGivesEmpty() {
      List<Task> tasks = List.of(t("A", "2027-01-04", "2027-01-05"),
                                 t("B", "2027-01-06", "2027-01-07"));
      Result r = GanttCriticalPath.compute(tasks, List.of(
         l("A", "B", GanttLinkType.FS, 0), l("B", "A", GanttLinkType.FS, 0)));
      assertSame(Result.EMPTY, r);
      assertTrue(r.isEmpty());
   }

   @Test
   void linkToUnknownTaskIsIgnored() {
      List<Task> tasks = List.of(t("A", "2027-01-04", "2027-01-05"),
                                 t("B", "2027-01-06", "2027-01-07"));
      GanttLink good = l("A", "B", GanttLinkType.FS, 0);
      GanttLink bad = l("A", "X", GanttLinkType.FS, 0);
      Result r = GanttCriticalPath.compute(tasks, List.of(good, bad));
      assertEquals(Set.of("A", "B"), r.criticalTasks());
      assertEquals(Set.of(good), r.criticalLinks());
      assertFalse(r.linkSlack().containsKey(bad));
      assertEquals(Set.of("A", "B"), r.taskSlack().keySet());
   }

   @Test
   void unlinkedTaskIsAbsentAndDoesNotMoveTheFinish() {
      List<Task> tasks = List.of(t("A", "2027-01-04", "2027-01-05"),
                                 t("B", "2027-01-06", "2027-01-07"),
                                 t("Z", "2027-02-01", "2027-02-26"));
      Result r = GanttCriticalPath.compute(tasks, List.of(l("A", "B", GanttLinkType.FS, 0)));
      assertEquals(Set.of("A", "B"), r.criticalTasks());
      assertEquals(Set.of("A", "B"), r.taskSlack().keySet());
      assertFalse(r.criticalTasks().contains("Z"));
   }

   @Test
   void oneDayTasksAreCritical() {
      List<Task> tasks = List.of(t("A", "2027-01-04", "2027-01-04"),
                                 t("B", "2027-01-05", "2027-01-05"));
      Result r = GanttCriticalPath.compute(tasks, List.of(l("A", "B", GanttLinkType.FS, 0)));
      assertEquals(Set.of("A", "B"), r.criticalTasks());
   }

   @Test
   void violatedLinkCountsAsTight() {
      List<Task> tasks = List.of(t("A", "2027-01-11", "2027-01-12"),
                                 t("B", "2027-01-05", "2027-01-06"));
      GanttLink link = l("A", "B", GanttLinkType.FS, 0);
      Result r = GanttCriticalPath.compute(tasks, List.of(link));
      assertEquals(0, (int) r.linkSlack().get(link));
   }

   // A runs Mon 2027-01-04 to Wed 01-06; the slack of a link from A to a B of the given span
   private static int slack(GanttLinkType type, double lag, String bStart, String bEnd) {
      GanttLink link = l("A", "B", type, lag);
      Result r = GanttCriticalPath.compute(
         List.of(t("A", "2027-01-04", "2027-01-06"), t("B", bStart, bEnd)), List.of(link));

      return r.linkSlack().get(link);
   }

   @Test
   void finishToStartLags() {
      GanttLinkType fs = GanttLinkType.FS;
      assertEquals(0, slack(fs, 0, "2027-01-07", "2027-01-08"));
      assertEquals(0, slack(fs, 2, "2027-01-11", "2027-01-12"));
      assertEquals(0, slack(fs, -1, "2027-01-06", "2027-01-07"));
      assertEquals(1, slack(fs, 0, "2027-01-08", "2027-01-11"));
   }

   @Test
   void startToStartLags() {
      GanttLinkType ss = GanttLinkType.SS;
      assertEquals(0, slack(ss, 0, "2027-01-04", "2027-01-05"));
      assertEquals(0, slack(ss, 2, "2027-01-06", "2027-01-07"));
      assertEquals(0, slack(ss, -1, "2027-01-01", "2027-01-04"));
      assertEquals(1, slack(ss, 0, "2027-01-05", "2027-01-06"));
   }

   @Test
   void finishToFinishLags() {
      GanttLinkType ff = GanttLinkType.FF;
      assertEquals(0, slack(ff, 0, "2027-01-04", "2027-01-06"));
      assertEquals(0, slack(ff, 2, "2027-01-04", "2027-01-08"));
      assertEquals(0, slack(ff, -1, "2027-01-04", "2027-01-05"));
      assertEquals(1, slack(ff, 0, "2027-01-04", "2027-01-07"));
   }

   @Test
   void startToFinishLags() {
      GanttLinkType sf = GanttLinkType.SF;
      assertEquals(0, slack(sf, 0, "2027-01-01", "2027-01-01"));
      assertEquals(0, slack(sf, 2, "2027-01-04", "2027-01-05"));
      assertEquals(0, slack(sf, -1, "2026-12-29", "2026-12-31"));
      assertEquals(1, slack(sf, 0, "2027-01-01", "2027-01-04"));
   }

   @Test
   void weekendsAreNotWorkingDaysOfASlack() {
      // Friday -> Monday is the next working day, Wednesday -> Monday leaves Thu and Fri
      GanttLinkType fs = GanttLinkType.FS;
      GanttLink fri = l("A", "B", fs, 0);
      Result r = GanttCriticalPath.compute(
         List.of(t("A", "2027-01-04", "2027-01-08"), t("B", "2027-01-11", "2027-01-12")),
         List.of(fri));
      assertEquals(0, (int) r.linkSlack().get(fri));
      assertEquals(2, slack(fs, 0, "2027-01-11", "2027-01-12"));
   }

   @Test
   void aFractionalLagRoundsToWholeWorkingDays() {
      GanttLinkType fs = GanttLinkType.FS;
      // 1.5 rounds up to 2 (as GanttLinkParser.pack does), -1.5 toward zero to -1, 1.4 to 1
      assertEquals(0, slack(fs, 1.5, "2027-01-11", "2027-01-12"));
      assertEquals(0, slack(fs, -1.5, "2027-01-06", "2027-01-07"));
      assertEquals(0, slack(fs, 1.4, "2027-01-08", "2027-01-11"));
   }

   @Test
   void longChainIsFastAndAllCritical() {
      int n = 10000;
      List<Task> tasks = new ArrayList<>();
      List<GanttLink> links = new ArrayList<>();
      LocalDate day = LocalDate.of(2027, 1, 4);

      for(int i = 0; i < n; i++) {
         tasks.add(new Task("T" + i, day, day));
         day = GanttWorkCalendar.addWorkingDays(day, 1);

         if(i > 0) {
            links.add(l("T" + (i - 1), "T" + i, GanttLinkType.FS, 0));
         }
      }

      long start = System.nanoTime();
      Result r = GanttCriticalPath.compute(tasks, links);
      long ms = (System.nanoTime() - start) / 1_000_000;
      assertEquals(n, r.criticalTasks().size());
      assertEquals(n - 1, r.criticalLinks().size());
      assertTrue(ms < 1000, "took " + ms + " ms");
   }
}
