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

import java.time.*;
import java.util.*;

/**
 * Reads the tasks and links of a Gantt from the rows of a graph (or of a facet cell), and
 * computes the critical path of that cell.
 */
public final class GanttCriticalPathRows {
   private GanttCriticalPathRows() {
   }

   /**
    * The columns of the rows. The link type, lag, start and end columns may be null.
    */
   public record Columns(String task, String predecessor, String linkType, String lag,
                         String start, String end) implements java.io.Serializable
   {
   }

   /**
    * A link and the row it was read from.
    *
    * @param link      the link.
    * @param row       the row of the data the link is in.
    * @param linkIndex the position of the link among the drawn links of its row.
    */
   public record RowLink(GanttLink link, int row, int linkIndex) {
   }

   /**
    * The links of some rows.
    *
    * @param taskRows the first row of each task, by task id (the ids of all tasks).
    * @param links    the links in row order, without self links and repeats.
    */
   public record Links(Map<String, Integer> taskRows, List<RowLink> links) {
      static final Links NONE = new Links(Map.of(), List.of());
   }

   /**
    * Reads the links of the rows.
    *
    * @return the links in row order, without self links and repeats.
    */
   public static List<GanttLink> readLinks(DataSet rows, Columns cols) {
      return readRowLinks(rows, cols).links().stream().map(RowLink::link).toList();
   }

   /**
    * Reads the links of the rows, with the row each is read from.
    */
   public static Links readRowLinks(DataSet data, Columns cols) {
      String taskVar = cols.task();
      String predecessorVar = cols.predecessor();
      String linkTypeVar = cols.linkType();
      String lagVar = cols.lag();

      if(taskVar == null || predecessorVar == null || data.indexOfHeader(taskVar) < 0 ||
         data.indexOfHeader(predecessorVar) < 0)
      {
         return Links.NONE;
      }

      boolean typeCol = linkTypeVar != null && data.indexOfHeader(linkTypeVar) >= 0;
      boolean lagCol = lagVar != null && data.indexOfHeader(lagVar) >= 0;
      int rows = data.getRowCount();
      // the first row of each task, for its name. every id is known, so a token that is an id
      // is read as the id (see GanttLinkParser)
      Map<String, Integer> taskRows = new HashMap<>();

      for(int r = 0; r < rows; r++) {
         String id = GanttLinkParser.idKey(data.getData(taskVar, r));

         if(id != null) {
            taskRows.putIfAbsent(id, r);
         }
      }

      Set<String> ids = taskRows.keySet();
      GanttLinkSet set = new GanttLinkSet();
      List<RowLink> links = new ArrayList<>();

      for(int r = 0; r < rows; r++) {
         Object predecessors = data.getData(predecessorVar, r);

         if(predecessors == null) {
            continue;
         }

         List<GanttLink> list = GanttLinkParser.parse(
            data.getData(taskVar, r), predecessors,
            typeCol ? data.getData(linkTypeVar, r) : null,
            lagCol ? data.getData(lagVar, r) : null, ids);
         // the position of each drawn link of the row, for its id (see LinkVO.getLinkId)
         int linkIndex = 0;

         for(GanttLink link : list) {
            link = LinkElement.matchNumericId(link, ids);

            // a self link or a repeat of a link is not drawn
            if(set.add(link)) {
               links.add(new RowLink(link, r, linkIndex++));
            }
         }
      }

      return new Links(taskRows, links);
   }

   /**
    * Computes the critical path of the rows. A task of several rows spans its earliest start
    * to its latest end, a null end is the start. A task whose start or end is not a date is
    * left out.
    *
    * @return the result, or {@link GanttCriticalPath.Result#EMPTY} if there are no links or
    * no rows, or the start or end column is missing.
    */
   public static GanttCriticalPath.Result compute(DataSet data, Columns cols) {
      if(cols.start() == null || data.indexOfHeader(cols.start()) < 0 ||
         cols.end() != null && data.indexOfHeader(cols.end()) < 0)
      {
         return GanttCriticalPath.Result.EMPTY;
      }

      List<GanttLink> links = readLinks(data, cols);

      if(links.isEmpty()) {
         return GanttCriticalPath.Result.EMPTY;
      }

      Map<String, LocalDate[]> spans = new LinkedHashMap<>();
      Set<String> excluded = new HashSet<>();

      for(int r = 0; r < data.getRowCount(); r++) {
         String id = GanttLinkParser.idKey(data.getData(cols.task(), r));

         if(id == null || excluded.contains(id)) {
            continue;
         }

         Object startValue = data.getData(cols.start(), r);
         Object endValue = cols.end() == null ? null : data.getData(cols.end(), r);
         if(startValue == null) {
            // a row without a start has no bar
            continue;
         }

         LocalDate start = toDate(startValue);
         LocalDate end = endValue == null ? start : toDate(endValue);

         if(start == null || end == null) {
            excluded.add(id);
            spans.remove(id);
            continue;
         }

         LocalDate[] span = spans.get(id);

         if(span == null) {
            spans.put(id, new LocalDate[] { start, end });
         }
         else {
            span[0] = start.isBefore(span[0]) ? start : span[0];
            span[1] = end.isAfter(span[1]) ? end : span[1];
         }
      }

      List<GanttCriticalPath.Task> tasks = new ArrayList<>();
      spans.forEach((id, span) -> tasks.add(new GanttCriticalPath.Task(id, span[0], span[1])));
      return GanttCriticalPath.compute(tasks, links);
   }

   /**
    * Gets the latest end of each task of the rows, read as {@link #compute} reads it (a null
    * end is the start, a row without a start has no bar). A task with an end that is not a
    * date keeps the ends that are.
    */
   static Map<String, LocalDate> taskEnds(DataSet data, Columns cols) {
      Map<String, LocalDate> ends = new HashMap<>();

      for(int r = 0; r < data.getRowCount(); r++) {
         String id = GanttLinkParser.idKey(data.getData(cols.task(), r));
         Object startValue = data.getData(cols.start(), r);

         if(id == null || startValue == null) {
            continue;
         }

         Object endValue = cols.end() == null ? null : data.getData(cols.end(), r);
         LocalDate end = toDate(endValue == null ? startValue : endValue);

         if(end != null) {
            ends.merge(id, end, (a, b) -> a.isAfter(b) ? a : b);
         }
      }

      return ends;
   }

   /**
    * Gets the date of a value: a java.util.Date (the server's default zone) or a java.time
    * date, else null. The time of day is ignored.
    */
   static LocalDate toDate(Object value) {
      if(value instanceof java.sql.Date date) {
         return date.toLocalDate();
      }

      if(value instanceof java.sql.Time) {
         return null;
      }

      if(value instanceof Date date) {
         return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
      }

      if(value instanceof LocalDate date) {
         return date;
      }

      if(value instanceof LocalDateTime date) {
         return date.toLocalDate();
      }

      if(value instanceof ZonedDateTime date) {
         return date.toLocalDate();
      }

      if(value instanceof OffsetDateTime date) {
         return date.toLocalDate();
      }

      if(value instanceof Instant instant) {
         return instant.atZone(ZoneId.systemDefault()).toLocalDate();
      }

      return null;
   }
}
