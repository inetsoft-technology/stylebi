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
import { FontInfo } from "../../../common/data/format-info-model";
import { capMessage, PROGRESS_DEFAULT_FILL, RICH_TITLE_CAPS } from "./rich-title-draft-ops";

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
   // the rest speak of a title when left out
   columnCap?: string;
   columnWidth?: string;
   valueRun?: string;
   narrow?: string;
   inheritedColour?: string;
   missingFont?: string;
   tooTall?: string;
   // the size of the preview; width and height when left out
   previewSize?: string;
}

/** What an added run starts with. */
export interface RichTitleRunStyle {
   font: FontInfo;
   // of a text only
   foreground: string;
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
   // false for a host that has no plain title to go back to
   plainTitle?: boolean;
   // the host's own preview, for a title drawn from unsaved settings
   previewUri?: string;
   // the dialog's heading, by kind when left out
   heading?: string;
   // the style of an added run, the object's when left out
   runStyle?: RichTitleRunStyle;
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

export const KPI_CARD: RichTitleCapabilities = {
   legends: false,
   seriesColours: false,
   comparison: false,
   infoFootnote: false,
   failureStopsHost: false,
   footer: false,
   icons: true,
   trend: true,
   maxRows: RICH_TITLE_CAPS.rows,
   plainTitle: false,
   previewUri: "../api/composer/vs/kpi-card/advanced-preview/",
   heading: "_#(js:composer.vs.kpiCard.advanced.heading)",
   // that of the lines the layouts make
   runStyle: {
      font: {
         fontFamily: "Default", fontSize: "12", fontStyle: "normal", fontWeight: "normal",
         fontUnderline: "normal", fontStrikethrough: "normal"
      },
      foreground: "tone:muted"
   },
   texts: {
      sample: "_#(js:composer.vs.kpiCard.hint.composerData)",
      scriptNote: "_#(js:composer.vs.kpiCard.advanced.scriptNote)",
      scriptRunNames: "_#(js:composer.vs.kpiCard.advanced.scriptRunNames)",
      failure: "_#(js:composer.vs.kpiCard.advanced.failure)",
      thresholds: "_#(js:composer.vs.kpiCard.advanced.thresholds)",
      wrap: TABLE_TITLE.texts.wrap,
      missing: TABLE_TITLE.texts.missing,
      font: "_#(js:composer.vs.kpiCard.advanced.font)",
      size: "_#(js:composer.vs.kpiCard.advanced.size)",
      place: "_#(js:composer.vs.kpiCard.advanced.place)",
      whole: "_#(js:composer.vs.kpiCard.advanced.whole)",
      spokenHint: "_#(js:composer.vs.kpiCard.advanced.spokenHint)",
      rowCap: "_#(js:composer.vs.kpiCard.advanced.rowCap)",
      columnCap: "_#(js:composer.vs.kpiCard.advanced.columnCap)",
      columnWidth: "_#(js:composer.vs.kpiCard.advanced.columnWidth)",
      valueRun: "_#(js:composer.vs.kpiCard.advanced.valueRun)",
      narrow: "_#(js:composer.vs.kpiCard.advanced.narrow)",
      inheritedColour: "_#(js:composer.vs.kpiCard.advanced.inheritedColour)",
      missingFont: "_#(js:composer.vs.kpiCard.advanced.missingFont)",
      tooTall: "_#(js:composer.vs.kpiCard.advanced.tooTall)",
      previewSize: "_#(js:composer.vs.kpiCard.advanced.inside)"
   }
};

/** Holds one dialog's capabilities for the panes inside it. */
@Injectable()
export class RichTitleHost {
   caps: RichTitleCapabilities = CHART_TITLE;
   // the colour the host gives a bar, an icon and a trend without their own
   accent: string | null = null;
}

/**
 * The capabilities of the dialog around a pane, a chart's without one. Read it when needed: the
 * launcher sets them after the first panes exist.
 */
export function injectTitleCaps(): () => RichTitleCapabilities {
   const host = inject(RichTitleHost, { optional: true });
   return () => host?.caps ?? CHART_TITLE;
}

/** What draws a bar, an icon or a trend that has no colour of its own. */
export function injectDefaultFill(): (dark: boolean) => string {
   const host = inject(RichTitleHost, { optional: true });
   return dark => host?.accent ?? PROGRESS_DEFAULT_FILL[dark ? "dark" : "light"];
}
