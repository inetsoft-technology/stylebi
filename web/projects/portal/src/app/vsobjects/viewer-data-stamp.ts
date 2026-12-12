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
/**
 * Pure helpers of the "Data as of" stamp in the viewer toolbar (bug #83868).
 */

/** The stamp is not rendered when the toolbar's own clientWidth is below this (CSS px). */
export const DATA_STAMP_MIN_TOOLBAR_WIDTH = 560;

/** What the viewer knows about the age of its data. */
export interface DataFreshness {
   oldestFetchTime: number | null;
   mvBacked: boolean;
   mvTime: number | null;
}

/**
 * Applies a new value. The shown time never decreases while the dashboard stays open: an
 * older incoming time (for example a table that entered the screen with an older shared
 * result) leaves the current value as it is. A missing time never clears the stamp.
 *
 * While the dashboard is still loading its first data (`allowDecrease`), the tables arrive one
 * assembly at a time, so a table that arrives later is part of "what is on screen" from the
 * start: its older time replaces the value, so the first settled value is the true oldest.
 */
export function mergeDataFreshness(current: DataFreshness | null,
                                   incoming: DataFreshness | null,
                                   allowDecrease: boolean = false): DataFreshness | null
{
   if(!incoming || incoming.oldestFetchTime == null) {
      return current;
   }

   if(!current || current.oldestFetchTime == null ||
      allowDecrease || incoming.oldestFetchTime >= current.oldestFetchTime)
   {
      return {
         oldestFetchTime: incoming.oldestFetchTime,
         mvBacked: !!incoming.mvBacked,
         mvTime: incoming.mvTime ?? null
      };
   }

   return current;
}

/**
 * The stamp is shown when the toolbar is at least 560px wide and the stamp fits in the free
 * space between the left and the right group; otherwise it is hidden, never clipped.
 */
export function isDataStampVisible(toolbarClientWidth: number, stampWidth: number,
                                   freeSpace: number): boolean
{
   return toolbarClientWidth >= DATA_STAMP_MIN_TOOLBAR_WIDTH && stampWidth <= freeSpace;
}

function sameLocalDay(a: Date, b: Date): boolean {
   return a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() &&
      a.getDate() === b.getDate();
}

/**
 * The locale's short time (24h locales 03:00, 12h locales 3:00 AM), in the browser's time
 * zone. When the time is not on the local date of `now`, the short date (month, day, no
 * year) is put in front of it: `10 Dec, 03:00` (en-GB), `Dec 10, 3:00 AM` (en-US).
 *
 * @param locale the locale tag, undefined for the browser's locale.
 */
export function formatDataStampTime(time: number, now: number, locale?: string): string {
   const date = new Date(time);
   const timeText = new Intl.DateTimeFormat(locale, {timeStyle: "short"}).format(date);

   if(sameLocalDay(date, new Date(now))) {
      return timeText;
   }

   const dateText = new Intl.DateTimeFormat(locale, {month: "short", day: "numeric"})
      .format(date);

   return dateText + ", " + timeText;
}

/**
 * Builds the stamp text.
 *
 * @param asOfTemplate the catalog text "Data as of %s$0" (the server turns {0} into %s$0).
 * @param mvText the catalog text "MV data", appended after " \u00b7 " when mvBacked.
 */
export function buildDataStampText(asOfTemplate: string, mvText: string, time: number,
                                   mvBacked: boolean, now: number, locale?: string): string
{
   const text = asOfTemplate.replace(/%s(\$\d+)?/, () => formatDataStampTime(time, now, locale));
   return mvBacked ? text + " \u00b7 " + mvText : text;
}
