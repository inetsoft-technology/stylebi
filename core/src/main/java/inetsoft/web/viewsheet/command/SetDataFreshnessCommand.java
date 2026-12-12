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
package inetsoft.web.viewsheet.command;

/**
 * Command that tells the viewer when the data on screen was fetched (bug #83868).
 */
public class SetDataFreshnessCommand implements ViewsheetCommand {
   public SetDataFreshnessCommand() {
   }

   public SetDataFreshnessCommand(Long oldestFetchTime, boolean mvBacked, Long mvTime) {
      this.oldestFetchTime = oldestFetchTime;
      this.mvBacked = mvBacked;
      this.mvTime = mvTime;
   }

   /**
    * Gets the oldest fetch time (epoch ms) of the tables on screen, an MV table counting
    * its MV creation time.
    */
   public Long getOldestFetchTime() {
      return oldestFetchTime;
   }

   public void setOldestFetchTime(Long oldestFetchTime) {
      this.oldestFetchTime = oldestFetchTime;
   }

   /**
    * Gets whether every table on screen is read from a materialized view.
    */
   public boolean isMvBacked() {
      return mvBacked;
   }

   public void setMvBacked(boolean mvBacked) {
      this.mvBacked = mvBacked;
   }

   /**
    * Gets the oldest MV creation time (epoch ms), null when not MV-backed.
    */
   public Long getMvTime() {
      return mvTime;
   }

   public void setMvTime(Long mvTime) {
      this.mvTime = mvTime;
   }

   private Long oldestFetchTime;
   private boolean mvBacked;
   private Long mvTime;
}
