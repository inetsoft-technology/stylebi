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
import { inject, Injectable } from "@angular/core";

/** Sentences that name the object the title belongs to. */
export interface RichTitleHostTexts {
   sample: string;
   scriptNote: string;
   scriptRunNames: string;
   failure: string;
   thresholds: string;
   wrap: string;
   missing: string;
}

/** What the rich title dialog offers for one kind of object. */
export interface RichTitleCapabilities {
   // the legend run, its symbols and Hide legend
   legends: boolean;
   // colours that follow a series
   seriesColours: boolean;
   // the date comparison menu and its request
   comparison: boolean;
   // info text exported as a footnote
   infoFootnote: boolean;
   // a failing expression takes the whole object down, not only its run
   failureStopsHost: boolean;
   texts: RichTitleHostTexts;
}

export const CHART_TITLE: RichTitleCapabilities = {
   legends: true,
   seriesColours: true,
   comparison: true,
   infoFootnote: true,
   failureStopsHost: true,
   texts: {
      sample: "_#(js:This chart's data is a sample in the composer; totals here, and in expressions reading other tables, can differ in the viewer.)",
      scriptNote: "_#(js:This chart's script sets the title, but the title run is gone or is a symbol, so the script's text isn't shown.)",
      scriptRunNames: "_#(js:richTitle.scriptRunNames)",
      failure: "_#(js:Until it's fixed, the chart shows \"Failed to generate graph\" in the viewer and the composer. Exports skip it.)",
      thresholds: "_#(js:Thresholds can read parameters and other objects. To compare with this chart's data, put it in the Driver.)",
      wrap: "_#(js:Only a cell in a Fill column, or one that holds only a legend, wraps.)",
      missing: "_#(js:Missing means empty, NaN or infinite; a series is missing when it isn't in the chart. A line or cell left empty takes no space.)"
   }
};

export const TABLE_TITLE: RichTitleCapabilities = {
   legends: false,
   seriesColours: false,
   comparison: false,
   infoFootnote: false,
   failureStopsHost: false,
   texts: {
      sample: "_#(js:This table's data is a sample in the composer; totals here, and in expressions reading other tables, can differ in the viewer.)",
      scriptNote: "_#(js:This table's script sets the title, but the title run is gone or is a symbol, so the script's text isn't shown.)",
      scriptRunNames: "_#(js:richTitle.scriptRunNames.table)",
      failure: "_#(js:Until it's fixed, the title shows the missing text here.)",
      thresholds: "_#(js:Thresholds can read parameters and other objects. To compare with this table's data, put it in the Driver.)",
      wrap: "_#(js:Only a cell in a Fill column wraps.)",
      missing: "_#(js:Missing means empty, NaN or infinite. A line or cell left empty takes no space.)"
   }
};

/** Holds one dialog's capabilities for the panes inside it. */
@Injectable()
export class RichTitleHost {
   caps: RichTitleCapabilities = CHART_TITLE;
}

/**
 * The capabilities of the dialog around a pane, a chart's without one. Read it when needed: the
 * launcher sets them after the first panes exist.
 */
export function injectTitleCaps(): () => RichTitleCapabilities {
   const host = inject(RichTitleHost, { optional: true });
   return () => host?.caps ?? CHART_TITLE;
}
