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

package inetsoft.report.internal.table;

import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;

import java.util.*;

public class DelayedMergeMap<K, V> extends AbstractMap<K, V> {
   public DelayedMergeMap(Map<K, V> map1, Map<K, V> map2) {
      this.map1 = map1;
      this.map2 = map2;
      this.mergedMap = null;
   }

   private synchronized Object2ObjectOpenHashMap<K, V> createMergedMap() {
      if(mergedMap == null) {
         // size to the two source maps' combined entry count instead of fastutil's
         // default of 16 -- this is typically 1-2 groups, and one of these gets
         // materialized per merged (both-directions-expanded) cell context.
         Object2ObjectOpenHashMap<K, V> merged =
            new Object2ObjectOpenHashMap<>(Math.max(map1.size() + map2.size(), 1));
         merged.putAll(map1);
         merged.putAll(map2);
         // fill the map before it is published, the readers read it without the lock (82417)
         mergedMap = merged;
      }

      return mergedMap;
   }

   @Override
   public V get(Object key) {
      Object2ObjectOpenHashMap<K, V> merged = mergedMap;

      if(merged == null) {
         V value = map2.get(key);
         return value != null ? value : map1.get(key);
      }

      return merged.get(key);
   }

   @Override
   public Set<Entry<K, V>> entrySet() {
      return getMergedMap().entrySet();
   }

   @Override
   public V put(K key, V value) {
      return getMergedMap().put(key, value);
   }

   @Override
   public void putAll(Map<? extends K, ? extends V> m) {
      Object2ObjectOpenHashMap<K, V> merged = getMergedMap();

      if(m instanceof DelayedMergeMap) {
         DelayedMergeMap<K, V> delayedMergeMap = (DelayedMergeMap<K, V>) m;
         Object2ObjectOpenHashMap<K, V> other = delayedMergeMap.mergedMap;

         if(other != null) {
            merged.putAll(other);
         }
         else {
            merged.putAll(delayedMergeMap.map1);
            merged.putAll(delayedMergeMap.map2);
         }
      }
      else {
         merged.putAll(m);
      }
   }

   @Override
   public DelayedMergeMap<K, V> clone() {
      DelayedMergeMap<K, V> c = new DelayedMergeMap<>(this.map1, this.map2);
      Object2ObjectOpenHashMap<K, V> merged = this.mergedMap;

      if(merged != null) {
         c.mergedMap = merged.clone();
      }

      return c;
   }

   @Override
   public boolean equals(Object other) {
      if(other instanceof DelayedMergeMap) {
         return getMergedMap().equals(((DelayedMergeMap<?, ?>) other).getMergedMap());
      }

      return false;
   }

   @Override
   public Set<K> keySet() {
      Set<K> keys = new HashSet<>();
      Object2ObjectOpenHashMap<K, V> merged = mergedMap;

      if(merged != null) {
         return merged.keySet();
      }

      if(map1 instanceof DelayedMergeMap) {
         DelayedMergeMap<K, V> dm1 = (DelayedMergeMap<K, V>) map1;
         keys.addAll(dm1.keySet());
      }
      else {
         keys.addAll(map1.keySet());
      }

      if(map2 instanceof DelayedMergeMap) {
         DelayedMergeMap<K, V> dm2 = (DelayedMergeMap<K, V>) map2;
         keys.addAll(dm2.keySet());
      }
      else {
         keys.addAll(map2.keySet());
      }

      return keys;
   }

   @Override
   public Collection<V> values() {
      return getMergedMap().values();
   }

   @Override
   public int size() {
      return getMergedMap().size();
   }

   @Override
   public boolean isEmpty() {
      Object2ObjectOpenHashMap<K, V> merged = mergedMap;
      return merged == null ? map1.isEmpty() && map2.isEmpty() : merged.isEmpty();
   }

   @Override
   public boolean containsKey(Object key) {
      Object2ObjectOpenHashMap<K, V> merged = mergedMap;
      return merged == null ? map1.containsKey(key) || map2.containsKey(key) :
         merged.containsKey(key);
   }

   @Override
   public boolean containsValue(Object value) {
      Object2ObjectOpenHashMap<K, V> merged = mergedMap;
      return merged == null ? map1.containsValue(value) || map2.containsValue(value) :
         merged.containsValue(value);
   }

   @Override
   public V remove(Object key) {
      return getMergedMap().remove(key);
   }

   @Override
   public void clear() {
      Object2ObjectOpenHashMap<K, V> merged = mergedMap;

      if(merged != null) {
         merged.clear();
      }

      map1.clear();
      map2.clear();
   }

   @Override
   public int hashCode() {
      return getMergedMap().hashCode();
   }

   public Map<K, V> getMap1() {
      return map1;
   }

   public Map<K, V> getMap2() {
      return map2;
   }

   private Object2ObjectOpenHashMap<K, V> getMergedMap() {
      Object2ObjectOpenHashMap<K, V> merged = mergedMap;
      return merged != null ? merged : createMergedMap();
   }

   private Map<K, V> map1;
   private Map<K, V> map2;
   private volatile Object2ObjectOpenHashMap<K, V> mergedMap;
}
