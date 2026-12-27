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
import { VSObjectModel } from "../vs-object-model";
import { VSFormatModel } from "../vs-format-model";
import { CurrentDateModel, SelectedDateModel } from "./current-date-model";
import { CalendarRangeModel } from "./calendar-range-model";

export interface VSCalendarModel extends VSObjectModel {
   selectedDateFormat: string;
   titleFormat: VSFormatModel;
   calendarTitleFormat: VSFormatModel;
   monthFormat: VSFormatModel;
   yearFormat: VSFormatModel;
   title: string;
   titleVisible: boolean;
   dropdownCalendar: boolean;
   doubleCalendar: boolean;
   yearView: boolean;
   showName: boolean;
   daySelection: boolean;
   singleSelection: boolean;
   submitOnChange: boolean;
   period: boolean;
   dates1: SelectedDateModel[];
   dates2: SelectedDateModel[];
   monthNames: string[];
   weekNames: string[];
   dayNames: string[];
   calendarTitleView1: string;
   calendarTitleView2: string;
   range: CalendarRangeModel;
   rangeRefreshRequired: boolean;
   currentDate1: CurrentDateModel;
   currentDate2: CurrentDateModel;
   calendarsShown?: boolean;
   multiSelect?: boolean;
   comparisonVisible: boolean;
   objectHeight?: number;
   // Date field (Bug #85437); absent on a model of an older server
   /** "field" or "classic", the stored control kind */
   dateControl?: string;
   /** the effective render decision: true draws the Date field, false (or absent) the Classic calendar */
   dateField?: boolean;
   /** Date range mode (false: Single date) */
   dateRange?: boolean;
   /** the quick range in effect (a built-in id or a designer entry's label), or null */
   quickRangeToken?: string;
   /** false when that quick range does not move with today (All time, a fixed-day entry) */
   quickRangeLive?: boolean;
   quickRangeBuiltIns?: string[];
   quickRangesOn?: boolean;
   /** the built-in and designer quick ranges resolved on the server's today (Date range only) */
   quickRanges?: CalendarQuickRangeModel[];
   /** the server's today, ISO yyyy-MM-dd */
   today?: string;
   selectedStart?: string;
   selectedEnd?: string;
   selectedText?: string;
   /** the closed field height 26 / 30 / 20 (0 for the Classic calendar) */
   dateFieldHeight?: number;
}

export interface CalendarQuickRangeModel {
   id: string;
   label: string;
   from: string;
   to: string;
   /** false for All time and a fixed-day designer entry */
   live?: boolean;
}
