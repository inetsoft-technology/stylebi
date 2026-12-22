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
package inetsoft.uql.viewsheet.internal.richtitle;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * One run of a script on the current thread. What it writes to rich titles replaces, when it
 * ends, what the same script wrote when it last ran. Only the running thread sees the new
 * values before that. A script that runs inside another one keeps its own.
 */
public final class TitleScript {
   private TitleScript(TitleWriter writer, TitleOverrides own, TitleScript outer) {
      this.writer = writer;
      this.own = own;
      this.outer = outer;
      this.id = LAST_ID.incrementAndGet();
      this.values = new IdentityHashMap<>();
   }

   // the same script inside itself, or inside one it runs
   private TitleScript(TitleScript running, TitleScript outer) {
      this.writer = running.writer;
      this.own = running.own;
      this.outer = outer;
      this.id = running.id;
      this.values = running.values;
   }

   /**
    * Starts a run. Always pair with {@link #end}. A script started again inside itself goes on
    * with the same run.
    * @param writer the script, or null when only its own title tells it apart.
    * @param own the title of the component that has the script, or null for none.
    */
   public static TitleScript begin(TitleWriter writer, RichTitle own) {
      TitleOverrides title = own == null ? null : own.writableOverrides();
      TitleScript current = CURRENT.get();
      TitleScript running = current;

      while(running != null &&
         !(writer == null ? running.own == title : writer.equals(running.writer)))
      {
         running = running.outer;
      }

      TitleScript script = running == null ? new TitleScript(writer, title, current) :
         new TitleScript(running, current);
      CURRENT.set(script);
      return script;
   }

   /**
    * Ends the run.
    * @param titles lists the titles the script can reach, where its last writes go even if it
    *               wrote nothing now; called when the run is off the thread.
    */
   public void end(Supplier<? extends Collection<RichTitle>> titles) {
      if(outer == null) {
         CURRENT.remove();
      }
      else {
         CURRENT.set(outer);
      }

      for(TitleScript script = outer; script != null; script = script.outer) {
         // the run goes on
         if(script.values == values) {
            return;
         }
      }

      for(RichTitle title : titles.get()) {
         TitleOverrides overrides = title.getOverrides();

         if(overrides != null) {
            values.putIfAbsent(overrides, Map.of());
         }
      }

      if(own != null) {
         values.putIfAbsent(own, Map.of());
      }

      values.forEach((title, map) -> title.publish(writer, title == own, map));
   }

   /**
    * @return the innermost script running on this thread, or null.
    */
   static TitleScript current() {
      return CURRENT.get();
   }

   /**
    * @return the running script whose own title it is, or null.
    */
   static TitleScript currentOf(TitleOverrides title) {
      TitleScript script = CURRENT.get();

      while(script != null && script.own != title) {
         script = script.outer;
      }

      return script;
   }

   /**
    * @return a mark that is not lower than any script started so far.
    */
   static long lastId() {
      return LAST_ID.get();
   }

   boolean isOwn(TitleOverrides title) {
      return own == title;
   }

   /**
    * @return true if the run's values stand in for the last run's in the title.
    */
   boolean replaces(TitleOverrides title) {
      // a copy made during the run shows what was published
      return values.containsKey(title) || id > title.getCopyMark();
   }

   Map<TitleOverrides.Key, Object> values(TitleOverrides title) {
      return values.getOrDefault(title, Map.of());
   }

   void put(TitleOverrides title, TitleOverrides.Key key, Object value) {
      values.computeIfAbsent(title, t -> new HashMap<>()).put(key, value);
   }

   void clear(TitleOverrides title) {
      values.remove(title);
   }

   final TitleWriter writer;
   final TitleScript outer;
   private final TitleOverrides own;
   private final long id;
   private final Map<TitleOverrides, Map<TitleOverrides.Key, Object>> values;
   private static final ThreadLocal<TitleScript> CURRENT = new ThreadLocal<>();
   private static final AtomicLong LAST_ID = new AtomicLong();
}
