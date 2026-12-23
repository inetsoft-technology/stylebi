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

import java.io.Serializable;

/**
 * When the data a component draws was read, for a run that shows it.
 * @param millis the time in epoch ms, or null when there is none.
 * @param pending true while the data hasn't been read yet, so the time isn't known.
 */
public record DataTime(Long millis, boolean pending) implements Serializable {
   public static DataTime of(long millis) {
      return new DataTime(millis, false);
   }

   /**
    * The data hasn't been read yet.
    */
   public static final DataTime PENDING = new DataTime(null, true);

   /**
    * The data has no time.
    */
   public static final DataTime NONE = new DataTime(null, false);
}
