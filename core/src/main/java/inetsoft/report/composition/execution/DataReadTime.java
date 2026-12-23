/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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

import inetsoft.uql.asset.*;

/**
 * Collects when the data of a query was read from its sources: the oldest read of the query and
 * of everything it is made of. A query's time starts when it is run, so it is never later than
 * its data. Reads are collected per thread, a query that runs its parts on other threads hands
 * its collector to them.
 */
public final class DataReadTime {
   private DataReadTime(DataReadTime outer) {
      this.outer = outer;
   }

   /**
    * Starts to collect the reads of this thread. Always pair with {@link #end} or
    * {@link #endApart}.
    */
   public static DataReadTime begin() {
      DataReadTime reads = new DataReadTime(CURRENT.get());
      CURRENT.set(reads);
      return reads;
   }

   /**
    * Ends collecting and adds what was read to what this thread collected before.
    */
   public void end() {
      endApart();

      if(outer != null) {
         outer.addAll(this);
      }
   }

   /**
    * Ends collecting. What this thread collected before stays without it.
    */
   public void endApart() {
      restore(outer);
   }

   /**
    * @return what this thread collects into, to hand to another thread, or null.
    */
   static DataReadTime current() {
      return CURRENT.get();
   }

   /**
    * Collects the reads of this thread into another one's.
    * @return what this thread collected into before, for {@link #restore}.
    */
   static DataReadTime use(DataReadTime reads) {
      DataReadTime old = CURRENT.get();
      restore(reads);
      return old;
   }

   static void restore(DataReadTime reads) {
      if(reads == null) {
         CURRENT.remove();
      }
      else {
         CURRENT.set(reads);
      }
   }

   /**
    * Adds a read of this thread.
    * @param time when the data was read, in epoch ms, {@link #NONE} for data without a time, or
    *             {@link #UNKNOWN}.
    */
   public static void add(long time) {
      DataReadTime reads = CURRENT.get();

      if(reads != null) {
         reads.addTime(time);
      }
   }

   /**
    * Notes that a query of this thread failed and sample data stands in for its result.
    */
   static void addFailure() {
      DataReadTime reads = CURRENT.get();

      if(reads != null) {
         reads.failed = true;
      }
   }

   /**
    * @param reads what another query read, or null when it was stopped before it began.
    */
   void addAll(DataReadTime reads) {
      if(reads != null) {
         addTime(reads.get());

         // not |=, which could undo what another thread sets meanwhile
         if(reads.failed) {
            failed = true;
         }
      }
   }

   private synchronized void addTime(long time) {
      // an unknown time is below any other and stays
      if(time != NONE && (oldest == NONE || time < oldest)) {
         oldest = time;
      }
   }

   /**
    * @return the oldest read, {@link #NONE} when nothing with a time was read, or
    *         {@link #UNKNOWN} when a part has a time that isn't known.
    */
   synchronized long get() {
      return oldest;
   }

   boolean isFailed() {
      return failed;
   }

   /**
    * @return true if running a table's query reads a source: not for typed data, nor for the
    *         data of another component, which has its own time.
    */
   static boolean isSource(TableAssembly table) {
      if(table instanceof ComposedTableAssembly composed) {
         TableAssembly[] children = composed.getTableAssemblies(false);

         for(int i = 0; children != null && i < children.length; i++) {
            if(isSource(children[i])) {
               return true;
            }
         }

         return children == null || children.length == 0;
      }

      return !(table instanceof EmbeddedTableAssembly) && !(table instanceof DataTableAssembly);
   }

   /**
    * The data has no time, like a typed table.
    */
   public static final long NONE = 0;

   /**
    * The data is from some time before, like a view without its build time.
    */
   public static final long UNKNOWN = -1;

   private static final ThreadLocal<DataReadTime> CURRENT = new ThreadLocal<>();

   private final DataReadTime outer;
   private long oldest = NONE;
   private volatile boolean failed;
}
