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
import { FontInfo, FormatInfoModel } from "../../../common/data/format-info-model";
import { RichTitleModel } from "../../model/rich-title-model";

export interface RichTitleColumnDraft {
   width: "AUTO" | "FILL";
   align: "START" | "CENTER" | "END";
}

export interface RichTitleRowDraft {
   height: number;
   vAlign: "BASELINE" | "START" | "CENTER" | "END";
}

export interface RichTitlePaddingDraft {
   top: number;
   left: number;
   bottom: number;
   right: number;
}

export interface RichTitleBoxDraft {
   background: string | null;
   foreground: string | null;
   radius: number;
   padding: RichTitlePaddingDraft;
   fill: boolean;
   id?: string | null;
   follow?: string | null;
   driver?: string | null;
   highlights?: RichTitleRuleDraft[] | null;
}

export type RichTitleRunType = "text" | "symbol" | "badge" | "key" | "progress" | "icon" | "trend";
export type RichTitleTrendType = "LINE" | "AREA" | "BARS";
export type RichTitleShape = "UP" | "DOWN" | "AUTO" | "DOT" | "FLAT" | "INFO";

export interface RichTitleTone {
   name: string;
   lightInk: string;
   lightFill: string;
   darkInk: string;
   darkFill: string;
}

/** An icon of the server's closed list, outlined on a 24 by 24 grid. */
export interface RichTitleIcon {
   name: string;
   path: string;
}

export type RichTitlePolarity = "HIGHER_BETTER" | "HIGHER_WORSE";

export interface RichTitleRuleDraft {
   name: string;
   conditions: any[];
   foreground: string | null;
   background: string | null;
   font: FontInfo | null;
}

export interface RichTitleRunDraft {
   type: RichTitleRunType;
   id: string;
   // null or absent gets a default, blank is the author's
   name?: string | null;
   value: string;
   nullText: string | null;
   format: FormatInfoModel | null;
   font: FontInfo | null;
   foreground: string | null;
   breakBefore: boolean;
   valueRun?: boolean;
   spaceBefore?: boolean;
   shape?: RichTitleShape | null;
   driver?: string | null;
   background?: string | null;
   highlights?: RichTitleRuleDraft[] | null;
   hideWhenEmpty?: boolean;
   polarity?: RichTitlePolarity | null;
   showStateWord?: boolean;
   leadingDriver?: string | null;
   tooltip?: string | null;
   // a progress bar's target; its width in px, 0 for the rest of the line
   target?: string | null;
   barWidth?: number;
   barHeight?: number;
   track?: string | null;
   // an icon's name, which may be unknown, and its size in px without the circle
   icon?: string;
   iconSize?: number;
   iconCircle?: boolean;
   // a trend's width in px, 0 for the rest of the line
   trendType?: RichTitleTrendType;
   endDot?: boolean;
   trendWidth?: number;
   trendHeight?: number;
   // where a footer's run takes its value from; left out for its own value
   source?: string;
   // a plus sign on a rise; left out when off
   signed?: boolean;
}

export interface RichTitleCellDraft {
   row: number;
   col: number;
   rowSpan: number;
   colSpan: number;
   hideWhenNarrow: boolean;
   wrap?: boolean;
   align?: "START" | "CENTER" | "END" | null;
   vAlign?: "START" | "CENTER" | "END" | null;
   box: RichTitleBoxDraft | null;
   runs: RichTitleRunDraft[];
}

export interface RichTitleDraft {
   columns: RichTitleColumnDraft[];
   rows: RichTitleRowDraft[];
   cells: RichTitleCellDraft[];
   runIdMark: number;
   altText?: string | null;
   infoFootnote?: boolean;
}

export interface RichTitleDialogModel {
   draft: RichTitleDraft;
   rich: boolean;
   scriptSetsTitle?: boolean;
   scriptRunNames?: string[] | null;
}

export interface RichTitleLegendRef {
   type: string;
   field: string | null;
   targets: string[];
   node: boolean;
   dimension: boolean;
}

export interface RichTitleLegendSymbols {
   legends: RichTitleLegendRef[];
   symbolSize: number;
   symbolRoundCorners?: boolean;
   symbolDot?: boolean;
   shapeVisible?: boolean;
   dotVisible?: boolean;
}

export interface RichTitleLegendSymbolEdits {
   legends: RichTitleLegendRef[];
   symbolSize?: number;
   symbolRoundCorners?: boolean;
   symbolDot?: boolean;
}

export interface RichTitlePreviewRequest {
   draft: RichTitleDraft;
   width?: number;
   padding?: RichTitlePaddingDraft;
   userTitleHeight?: boolean;
   titleHeight?: number;
   openedPlain?: boolean;
   // the draft is the chart's footer
   footer?: boolean;
   height?: number;
   titleVisible?: boolean;
   legendSymbols?: RichTitleLegendSymbolEdits;
}

export interface RichTitleFinding {
   kind: "FONT" | "GLYPH" | "SCRIPT" | "COMPARISON";
   field: "FONT" | "VALUE" | "NULL_TEXT" | "STATE_WORD" | "TOOLTIP" | "DRIVER" |
      "LEADING_DRIVER" | "RULE" | "TARGET";
   rule?: string;
   family?: string;
   chars?: string;
   message?: string;
}

export interface RichTitleTextValue {
   name: string;
   label: string;
   hidden: boolean;
}

export interface RichTitleComparisonMeasure {
   name: string;
   label: string;
   changeValue: string;
   percentValue: string;
   // the measure's own number format, or the server's default
   changeFormat: FormatInfoModel | null;
   percentFormat: FormatInfoModel | null;
}

export interface RichTitleComparison {
   available: boolean;
   reason: "none" | "invalid" | "notApplied" | null;
   labelValue: string;
   measures: RichTitleComparisonMeasure[];
}

export interface RichTitleRunPreview {
   id: string;
   findings?: RichTitleFinding[];
   match: string | null;
   driverType: string;
   driverText: string | null;
   // the one-line text a text run shows
   text?: string | null;
}

export interface RichTitleBoxPreview {
   row: number;
   col: number;
   match: string | null;
   driverType: string;
   driverText: string | null;
   findings?: RichTitleFinding[];
}

export interface RichTitleSeriesOption {
   key: string;
   label: string;
   color: string | null;
   fixed: boolean;
   measure: boolean;
   field: string | null;
   aggregate: string | null;
}

export interface RichTitlePreviewModel {
   title: RichTitleModel;
   runs: RichTitleRunPreview[];
   boxes?: RichTitleBoxPreview[];
   laneWidth: number;
   laneHeight: number;
   background: string | null;
   titleInk?: string | null;
   tooTall: boolean;
   needHeight?: number;
   setHeight: number;
   sample: boolean;
   plainValue: string;
   flatText: string;
   dark: boolean;
   series?: RichTitleSeriesOption[];
   colorLegendShown?: boolean;
   legendOffer?: boolean;
   keyEmpty?: boolean;
   spoken?: string | null;
   footnoteNote?: boolean;
   missingTitleFont?: string;
   altTextError?: string;
   // the chart is too small for its footer
   dropped?: boolean;
   // the footer shows the update time and the data has none
   noTime?: boolean;
   legendSymbols?: RichTitleLegendSymbols;
}

export type RichTitlePreviewOverrides =
   Omit<RichTitlePreviewRequest, "draft" | "openedPlain" | "footer" | "legendSymbols">;
