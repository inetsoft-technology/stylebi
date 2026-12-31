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
import { capMessage, RICH_TITLE_CAPS } from "./rich-title-draft-ops";

/** Sentences that name the object the title belongs to. */
export interface RichTitleHostTexts {
   sample: string;
   scriptNote: string;
   scriptRunNames: string;
   failure: string;
   thresholds: string;
   wrap: string;
   missing: string;
   // the font and size a run without its own takes
   font: string;
   size: string;
   place: string;
   whole: string;
   spokenHint: string;
   rowCap: string;
}

const TITLE_TEXTS = {
   font: "_#(js:Title font)",
   size: "_#(js:Title size)",
   place: "_#(js:Place in title)",
   whole: "_#(js:Whole title)",
   spokenHint: "_#(js:What screen readers say for this title. Exports also use it as alt text. Leave empty to generate it from the title.)",
   rowCap: capMessage("rows")
};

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
   // a chart's footer: at most two rows of text and symbols, at the start and at the end
   footer: boolean;
   // the icon run and its list
   icons: boolean;
   // the trend run, for a host with trend points
   trend: boolean;
   maxRows: number;
   texts: RichTitleHostTexts;
}

export const CHART_TITLE: RichTitleCapabilities = {
   legends: true,
   seriesColours: true,
   comparison: true,
   infoFootnote: true,
   failureStopsHost: true,
   footer: false,
   icons: false,
   trend: false,
   maxRows: RICH_TITLE_CAPS.rows,
   texts: {
      ...TITLE_TEXTS,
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
   footer: false,
   icons: false,
   trend: false,
   maxRows: RICH_TITLE_CAPS.rows,
   texts: {
      ...TITLE_TEXTS,
      sample: "_#(js:This table's data is a sample in the composer; totals here, and in expressions reading other tables, can differ in the viewer.)",
      scriptNote: "_#(js:This table's script sets the title, but the title run is gone or is a symbol, so the script's text isn't shown.)",
      scriptRunNames: "_#(js:richTitle.scriptRunNames.table)",
      failure: "_#(js:Until it's fixed, the title shows the missing text here.)",
      thresholds: "_#(js:Thresholds can read parameters and other objects. To compare with this table's data, put it in the Driver.)",
      wrap: "_#(js:Only a cell in a Fill column wraps.)",
      missing: "_#(js:Missing means empty, NaN or infinite. A line or cell left empty takes no space.)"
   }
};

export const CHART_FOOTER: RichTitleCapabilities = {
   legends: false,
   seriesColours: false,
   comparison: false,
   infoFootnote: false,
   failureStopsHost: false,
   footer: true,
   icons: false,
   trend: false,
   maxRows: 2,
   texts: {
      sample: CHART_TITLE.texts.sample,
      scriptNote: "",
      scriptRunNames: "",
      failure: "_#(js:chartFooter.failure)",
      thresholds: CHART_TITLE.texts.thresholds,
      wrap: "_#(js:chartFooter.wrap)",
      missing: TABLE_TITLE.texts.missing,
      font: "_#(js:Default)",
      size: "_#(js:Default)",
      place: "_#(js:chartFooter.place)",
      whole: "_#(js:chartFooter.whole)",
      spokenHint: "_#(js:chartFooter.spokenHint)",
      rowCap: "_#(js:chartFooter.rowCap)"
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
