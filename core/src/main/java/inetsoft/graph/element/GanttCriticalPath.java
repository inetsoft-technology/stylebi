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

import java.time.LocalDate;
import java.util.*;

/**
 * Computes the critical path of a Gantt network from its tasks and links, in working days
 * (Monday to Friday). Tasks are treated as moving as a whole with their duration fixed.
 */
public final class GanttCriticalPath {
   private GanttCriticalPath() {
   }

   /**
    * A task as the span of its bars. The end must not be null (the caller substitutes the start).
    */
   public record Task(String id, LocalDate start, LocalDate end) {
   }

   /**
    * The outcome of a computation. Only tasks in the network (named by a link whose other
    * end is also a task) appear in the maps.
    *
    * @param criticalTasks the ids of the tasks with zero slack.
    * @param criticalLinks the links whose slack plus the successor's slack is zero.
    * @param taskSlack     the slack of every network task, in working days.
    * @param linkSlack     the slack of every network link, in working days.
    */
   public record Result(Set<String> criticalTasks, Set<GanttLink> criticalLinks,
                        Map<String, Integer> taskSlack, Map<GanttLink, Integer> linkSlack)
   {
      public static final Result EMPTY =
         new Result(Set.of(), Set.of(), Map.of(), Map.of());

      public boolean isEmpty() {
         return taskSlack.isEmpty();
      }
   }

   /**
    * Computes the critical path.
    *
    * @param tasks the tasks, one per id.
    * @param links the links.
    * @return the result, or {@link Result#EMPTY} if there is no network or it has a cycle.
    */
   public static Result compute(Collection<Task> tasks, List<GanttLink> links) {
      Map<String, Task> byId = new HashMap<>();

      for(Task task : tasks) {
         byId.put(task.id(), task);
      }

      Set<GanttLink> linkSet = new LinkedHashSet<>();
      Set<String> ids = new LinkedHashSet<>();

      for(GanttLink link : links) {
         if(byId.containsKey(link.predecessor()) && byId.containsKey(link.successor()) &&
            linkSet.add(link))
         {
            ids.add(link.predecessor());
            ids.add(link.successor());
         }
      }

      List<GanttLink> network = new ArrayList<>(linkSet);

      if(ids.isEmpty()) {
         return Result.EMPTY;
      }

      LocalDate finish = null;
      Map<String, List<GanttLink>> outgoing = new HashMap<>();
      Map<String, Integer> indegree = new HashMap<>();
      Map<GanttLink, Integer> linkSlack = new LinkedHashMap<>();

      for(String id : ids) {
         LocalDate end = byId.get(id).end();

         if(finish == null || end.isAfter(finish)) {
            finish = end;
         }

         indegree.put(id, 0);
      }

      for(GanttLink link : network) {
         outgoing.computeIfAbsent(link.predecessor(), k -> new ArrayList<>()).add(link);
         indegree.merge(link.successor(), 1, Integer::sum);
         linkSlack.put(link, linkSlack(link, byId.get(link.predecessor()),
                                       byId.get(link.successor())));
      }

      // iterative Kahn pass
      List<String> order = new ArrayList<>();
      Deque<String> ready = new ArrayDeque<>();

      for(String id : ids) {
         if(indegree.get(id) == 0) {
            ready.add(id);
         }
      }

      while(!ready.isEmpty()) {
         String id = ready.poll();
         order.add(id);

         for(GanttLink link : outgoing.getOrDefault(id, List.of())) {
            if(indegree.merge(link.successor(), -1, Integer::sum) == 0) {
               ready.add(link.successor());
            }
         }
      }

      if(order.size() != ids.size()) {
         return Result.EMPTY;
      }

      Map<String, Integer> taskSlack = new LinkedHashMap<>();

      for(int i = order.size() - 1; i >= 0; i--) {
         String id = order.get(i);
         int slack = Math.max(0, GanttWorkCalendar.workingDaysBetween(byId.get(id).end(), finish));

         for(GanttLink link : outgoing.getOrDefault(id, List.of())) {
            slack = Math.min(slack, linkSlack.get(link) + taskSlack.get(link.successor()));
         }

         taskSlack.put(id, slack);
      }

      Set<String> criticalTasks = new LinkedHashSet<>();
      Set<GanttLink> criticalLinks = new LinkedHashSet<>();

      for(String id : ids) {
         if(taskSlack.get(id) == 0) {
            criticalTasks.add(id);
         }
      }

      for(GanttLink link : network) {
         if(linkSlack.get(link) + taskSlack.get(link.successor()) == 0) {
            criticalLinks.add(link);
         }
      }

      return new Result(Collections.unmodifiableSet(criticalTasks),
                        Collections.unmodifiableSet(criticalLinks),
                        Collections.unmodifiableMap(taskSlack),
                        Collections.unmodifiableMap(linkSlack));
   }

   private static int linkSlack(GanttLink link, Task p, Task s) {
      int lag = (int) Math.round(link.lag());
      LocalDate allowed;
      LocalDate edge;

      switch(link.type()) {
      case SS:
         allowed = GanttWorkCalendar.addWorkingDays(p.start(), lag);
         edge = s.start();
         break;
      case FF:
         allowed = GanttWorkCalendar.addWorkingDays(p.end(), lag);
         edge = s.end();
         break;
      case SF:
         allowed = GanttWorkCalendar.addWorkingDays(p.start(), -1 + lag);
         edge = s.end();
         break;
      default:
         allowed = GanttWorkCalendar.addWorkingDays(p.end(), 1 + lag);
         edge = s.start();
         break;
      }

      return Math.max(0, GanttWorkCalendar.workingDaysBetween(allowed, edge));
   }
}
