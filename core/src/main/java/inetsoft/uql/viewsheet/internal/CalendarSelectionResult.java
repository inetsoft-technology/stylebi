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
package inetsoft.uql.viewsheet.internal;

import java.time.LocalDate;

/**
 * The outcome of {@link CalendarVSAssemblyInfo#setDateFieldSelection}: what was stored and
 * what the clamping setter had to change, so that the caller can build the message of the
 * panel's message line (Bug #85437).
 * <ul>
 *    <li>"End date limited to {0}, the last allowed date." is shown when
 *        {@code endLimitedTo} equals {@code lastAllowed}; the start variant when
 *        {@code beginLimitedTo} equals {@code firstAllowed}.</li>
 *    <li>"The end was before the start, so the dates were swapped." is shown when
 *        {@code swapped} is true.</li>
 * </ul>
 *
 * @param dates          the day tokens that were stored (0, 1 or 2).
 * @param token          the quick-range token that was stored, null for literal dates.
 * @param swapped        true when the end was before the begin and the two were swapped.
 * @param beginLimitedTo the day the begin was moved to, null when it was not moved.
 * @param endLimitedTo   the day the end was moved to, null when it was not moved.
 * @param firstAllowed   the first allowed date (Min), null when there is no lower limit.
 * @param lastAllowed    the last allowed date (Max), null when there is no upper limit.
 */
public record CalendarSelectionResult(String[] dates, String token, boolean swapped,
                                      LocalDate beginLimitedTo, LocalDate endLimitedTo,
                                      LocalDate firstAllowed, LocalDate lastAllowed)
{
   /**
    * Check if the stored value differs from what was asked for.
    */
   public boolean isChanged() {
      return swapped || beginLimitedTo != null || endLimitedTo != null;
   }
}
