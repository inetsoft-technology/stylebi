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
package inetsoft.uql.viewsheet.internal.richtitle;

import java.util.*;
import java.util.function.Predicate;

/**
 * The runtime values scripts gave a rich title, kept apart from its design. Each script has a
 * layer that is replaced as a whole each time it runs. The layers go, from the weakest, by the
 * kind of the script, then by its name, so the order never depends on what ran when; the host's
 * own script is the strongest, and writes from no known script are the weakest.
 */
final class TitleOverrides {
   /**
    * A property of a run (runId is set), of a cell (runId is null), or of the title.
    */
   record Key(String runId, int row, int col, TitleProperty prop) {
      static Key run(String runId, TitleProperty prop) {
         return new Key(Objects.requireNonNull(runId), -1, -1, prop);
      }

      static Key cell(int row, int col, TitleProperty prop) {
         return new Key(null, row, col, prop);
      }

      static Key title(TitleProperty prop) {
         return new Key(null, -1, -1, prop);
      }
   }

   /**
    * Replaces the layer of a script with what its last run wrote.
    * @param writer the script, or null when unknown.
    * @param host true if it is the script of the title's host.
    */
   synchronized void publish(TitleWriter writer, boolean host, Map<Key, Object> values) {
      if(host) {
         written |= !own.isEmpty() || !values.isEmpty();
         own = Collections.unmodifiableMap(values);

         // written while this title was not known to be the host's
         if(writer != null) {
            layers.remove(writer);
         }
      }
      else if(writer != null && (layers.containsKey(writer) || !values.isEmpty())) {
         Map<Key, Object> last = layers.put(writer, Collections.unmodifiableMap(values));
         written |= !values.isEmpty() || last != null && !last.isEmpty();
      }
   }

   /**
    * Drops the own layer.
    */
   synchronized void clearOwn() {
      own = Map.of();
   }

   /**
    * Drops every layer and what the scripts running on this thread wrote so far. A script
    * running on another thread keeps its writes, so it never publishes half of them.
    */
   synchronized void clear() {
      own = Map.of();
      layers.clear();
      outside = Map.of();
      written = false;

      for(TitleScript script = TitleScript.current(); script != null; script = script.outer) {
         script.clear(this);
      }
   }

   /**
    * Moves the layers of an assembly, or of the viewsheet it is in, to its new name.
    */
   synchronized void rename(String oname, String nname) {
      Map<TitleWriter, Map<Key, Object>> old = new TreeMap<>(layers);
      layers.clear();
      old.forEach((writer, values) -> layers.put(writer.renamed(oname, nname), values));
   }

   /**
    * Takes over the values every script but the host's own gave another version of the title.
    */
   synchronized void copyOthers(TitleOverrides from, Predicate<Key> kept) {
      synchronized(from) {
         outside = filter(from.outside, kept);
         from.layers.forEach((writer, values) -> layers.put(writer, filter(values, kept)));
      }
   }

   private static Map<Key, Object> filter(Map<Key, Object> values, Predicate<Key> kept) {
      Map<Key, Object> copy = new HashMap<>(values);
      copy.keySet().removeIf(kept.negate());
      return Collections.unmodifiableMap(copy);
   }

   void put(Key key, Object value) {
      TitleScript script = TitleScript.current();

      if(script != null && (script.writer != null || script.isOwn(this))) {
         script.put(this, key, value);
         return;
      }

      synchronized(this) {
         Map<Key, Object> copy = new HashMap<>(outside);
         copy.put(key, value);
         outside = Collections.unmodifiableMap(copy);
         written = true;
      }
   }

   /**
    * @return the values this thread sees, without those that go back to the design.
    */
   Map<Key, Object> visible() {
      return merge(null);
   }

   /**
    * @return the values the script running on this thread reads: those shown, but for what it
    *         wrote itself, now or in its last run, its own or a weaker script's. So a value it
    *         reads and changes never has its own change in it from a stronger script. The
    *         viewsheet's scripts read no stronger value at all, as when the viewsheet opens.
    */
   Map<Key, Object> readable() {
      return merge(TitleScript.current());
   }

   private Map<Key, Object> merge(TitleScript reader) {
      Map<TitleWriter, Map<Key, Object>> middle;
      Map<Key, Object> top;
      Map<Key, Object> values;

      synchronized(this) {
         middle = new TreeMap<>(layers);
         top = own;
         values = new HashMap<>(outside);
      }

      if(TitleScript.current() == null && values.isEmpty() && top.isEmpty() &&
         middle.values().stream().allMatch(Map::isEmpty))
      {
         return Map.of();
      }

      TitleWriter limit = reader == null || reader.isOwn(this) ? null : reader.writer;
      Set<Key> limited = new HashSet<>(
         limit == null ? Set.of() : middle.getOrDefault(limit, Map.of()).keySet());
      Deque<TitleScript> running = new ArrayDeque<>();

      for(TitleScript script = TitleScript.current(); script != null; script = script.outer) {
         running.push(script);
      }

      for(TitleScript script : running) {
         if(script.replaces(this)) {
            if(script.isOwn(this)) {
               top = script.values(this);

               if(script.writer != null) {
                  middle.remove(script.writer);
               }
            }
            else if(script.writer != null) {
               middle.put(script.writer, script.values(this));
            }
         }
      }

      Map<Key, Object> below = null;

      for(Map.Entry<TitleWriter, Map<Key, Object>> layer : middle.entrySet()) {
         values.putAll(layer.getValue());

         if(layer.getKey().equals(limit)) {
            below = new HashMap<>(values);
            limited.addAll(layer.getValue().keySet());
         }
      }

      values.putAll(top);

      if(below != null) {
         if(limit.kind() == TitleWriter.Kind.ASSEMBLY) {
            for(Key key : limited) {
               if(below.containsKey(key)) {
                  values.put(key, below.get(key));
               }
               else {
                  values.remove(key);
               }
            }
         }
         else {
            values = below;
         }
      }

      values.values().removeIf(value -> value == RichTitle.INHERIT);
      return values;
   }

   /**
    * @return true if a value was written or replaced since the last call.
    */
   synchronized boolean takeWritten() {
      boolean result = written;
      written = false;
      return result;
   }

   /**
    * @return a copy with the published layers, without any script in progress.
    */
   synchronized TitleOverrides copy() {
      TitleOverrides copy = new TitleOverrides();
      copy.own = own;
      copy.layers.putAll(layers);
      copy.outside = outside;
      copy.written = written;
      copy.copyMark = TitleScript.lastId();
      return copy;
   }

   /**
    * @return the last script started before this copy was made, 0 when it is no copy.
    */
   long getCopyMark() {
      return copyMark;
   }

   // no map is changed in place, so copies can share them
   private Map<Key, Object> own = Map.of();
   private final Map<TitleWriter, Map<Key, Object>> layers = new TreeMap<>();
   private Map<Key, Object> outside = Map.of();
   private boolean written;
   private long copyMark;
}
