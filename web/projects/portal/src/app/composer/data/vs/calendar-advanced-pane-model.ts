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
import { DynamicValueModel } from "../../../vsobjects/model/dynamic-value-model";
import { QuickRangeEntryModel } from "../../dialog/vs/quick-range-entry";

export interface CalendarAdvancedPaneModel {
   showType: number;
   viewMode: number;
   yearView: boolean;
   daySelection: boolean;
   singleSelection: boolean;
   submitOnChange: boolean;
   /** "field" (Date field) or "classic" (Classic calendar); absent from an older server */
   dateControl?: string;
   /** the built-in quick range ids that are on, in display order; empty means Quick ranges off */
   quickRangeBuiltIns?: string[];
   /** the Default quick range, a built-in id or a designer entry's label, or null for None */
   defaultQuickRange?: string;
   /** 1 to 12 */
   fiscalYearStartMonth?: number;
   fiscalYearStartDay?: number;
   /** the designer quick ranges, in their stored order */
   quickRangeEntries?: QuickRangeEntryModel[];
   /** the server's today, ISO yyyy-MM-dd (read only) */
   today?: string;
   /** 0 (Sunday) to 6 (read only) */
   firstDayOfWeek?: number;
   min?: DynamicValueModel;
   max?: DynamicValueModel;
}
