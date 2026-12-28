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
package inetsoft.report.composition.execution;

import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

/**
 * Cluster-wide record of when the data of a viewsheet was last read again from its source. A new
 * sandbox of the viewsheet starts with this time as its touch timestamp, so it does not accept a
 * result cached before it, whoever cached it.
 * <p>
 * The records do not expire: cache entries live as long as they are used, so a record that
 * expired first would let an old result back in. Failures are logged and mean "no record".
 */
public final class ViewsheetRefreshTimes {
   private ViewsheetRefreshTimes() {
   }

   /**
    * Records that the data of a viewsheet was read from the source. An earlier time than the
    * recorded one is ignored. A time in the future is recorded as the current time, because a
    * record is never lowered and would reject all results cached until then.
    *
    * @param entry the viewsheet, ignored if it is not a saved viewsheet.
    * @param time  when the read completed.
    */
   public static void record(AssetEntry entry, long time) {
      if(time <= 0 || !isRecordable(entry)) {
         return;
      }

      time = Math.min(time, System.currentTimeMillis());

      try {
         Map<String, Long> times = getTimes();
         String key = getKey(entry);
         Long current = times.putIfAbsent(key, time);

         // retry while another writer changes the value
         while(current != null && current < time && !times.replace(key, current, time)) {
            current = times.putIfAbsent(key, time);
         }
      }
      catch(Exception ex) {
         LOG.warn("Failed to record the data refresh time of {}", entry, ex);
      }
   }

   /**
    * Gets the last time the data of a viewsheet was read from the source.
    *
    * @return the recorded time, or -1 if there is none.
    */
   public static long get(AssetEntry entry) {
      if(!isRecordable(entry)) {
         return -1;
      }

      try {
         // opening a viewsheet must not be what creates the cluster cache: that exchanges
         // partitions, which is refused inside a lock or transaction
         if(!Cluster.getInstance().mapExists(MAP_NAME)) {
            return -1;
         }

         Long time = getTimes().get(getKey(entry));
         return time == null ? -1 : time;
      }
      catch(Exception ex) {
         LOG.warn("Failed to get the data refresh time of {}", entry, ex);
         return -1;
      }
   }

   private static boolean isRecordable(AssetEntry entry) {
      return entry != null && entry.isViewsheet() &&
         entry.getScope() != AssetRepository.TEMPORARY_SCOPE;
   }

   private static String getKey(AssetEntry entry) {
      // the cached identifier may be out of date, and recreating it would change the caller's entry
      return ((AssetEntry) entry.clone()).toIdentifier(true);
   }

   private static Map<String, Long> getTimes() {
      return Cluster.getInstance().getReplicatedMap(MAP_NAME);
   }

   static final String MAP_NAME = "inetsoft.viewsheet.dataRefreshTimes";
   private static final Logger LOG = LoggerFactory.getLogger(ViewsheetRefreshTimes.class);
}
