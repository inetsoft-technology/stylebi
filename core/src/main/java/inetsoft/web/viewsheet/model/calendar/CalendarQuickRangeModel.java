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
package inetsoft.web.viewsheet.model.calendar;

/**
 * One quick range of a Date field as the server resolves it today (Bug #85437, Bug #85489).
 */
public class CalendarQuickRangeModel {
   public CalendarQuickRangeModel() {
   }

   public CalendarQuickRangeModel(String id, String label, String from, String to) {
      this.id = id;
      this.label = label;
      this.from = from;
      this.to = to;
   }

   public CalendarQuickRangeModel(String id, String label, String from, String to, boolean live) {
      this(id, label, from, to);
      this.live = live;
   }

   /**
    * False for All time and a fixed-day designer entry, which do not move with today.
    */
   public boolean isLive() {
      return live;
   }

   /**
    * The built-in id, for example "last7days", or the label of a designer entry.
    */
   public String getId() {
      return id;
   }

   /**
    * The English label, which is also the catalog key the client translates; for a designer
    * entry its own label.
    */
   public String getLabel() {
      return label;
   }

   /**
    * The first day the range resolves to on the server's today, ISO "yyyy-MM-dd".
    */
   public String getFrom() {
      return from;
   }

   /**
    * The last day the range resolves to on the server's today, ISO "yyyy-MM-dd".
    */
   public String getTo() {
      return to;
   }

   private String id;
   private String label;
   private String from;
   private String to;
   private boolean live = true;
}
