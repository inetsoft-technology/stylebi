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
package inetsoft.web.viewsheet.model;

import java.io.Serializable;

/**
 * The answer of the Delete Bookmarks count (Bug #84351): how many bookmarks the filter would delete
 * and how many it keeps because a scheduled task uses them.
 */
public final class BookmarkDeleteCount implements Serializable {
   public BookmarkDeleteCount(int count, int skippedInSchedule) {
      this.count = count;
      this.skippedInSchedule = skippedInSchedule;
   }

   public int getCount() {
      return count;
   }

   public int getSkippedInSchedule() {
      return skippedInSchedule;
   }

   private final int count;
   private final int skippedInSchedule;
}
