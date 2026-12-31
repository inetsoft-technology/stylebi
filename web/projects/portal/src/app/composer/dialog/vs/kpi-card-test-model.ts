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
import { DataOutputPaneModel } from "../../data/vs/data-output-pane-model";
import { KpiCardModel, KpiCardPaneModel } from "../../data/vs/kpi-card-model";
import { KpiCardPreviewModel } from "../../data/vs/kpi-card-preview-model";
import { TextGeneralPaneModel } from "../../data/vs/text-general-pane-model";

/** Fixtures of the card form's specs: a card as the server sends it. */
export function newCard(extra: Partial<KpiCardModel> = {}): KpiCardModel {
   return {
      mode: "CALCULATE", layout: "TREND_BESIDE", label: "Label", unit: null, dateField: null,
      previousColumn: null, targetColumn: null, comparison: "NONE", comparisonUnit: "MONTH", count: 13,
      thisPeriod: "FOLLOW", date: null, likeWithLike: true, changeDisplay: "PERCENT",
      polarity: "HIGHER_BETTER", compareLabel: null, target: null, targetDisplay: "PROGRESS",
      targetPolarity: null, trend: "NONE", trendUnit: null, trendPoints: 12, trendEndDot: true,
      trendTable: null, trendDateField: null, trendMeasure: null, trendAggregate: "Sum", accent: null,
      stripes: [], stripeWidth: 4, tinted: false, icon: null, iconCircle: false, ...extra
   };
}

export function newPane(card: Partial<KpiCardModel> = {}, extra: Partial<KpiCardPaneModel> = {}): KpiCardPaneModel {
   return {
      card: newCard(card), baseCard: newCard(card), title: { columns: [], rows: [], cells: [], runIdMark: 0 },
      edited: false, missing: [], restored: [], marked: true, defaultAccent: "#0490FF", locale: "en_US", ...extra
   };
}

export const TABLES: any = {
   children: [
      { label: "None", data: "", leaf: true },
      ...["Subscriptions", "Copy", "Others", "KPI Summary", "MRR by Month"].map(
         name => ({ label: name, data: name, leaf: true, type: "table" })),
      { label: "Cubes", data: "Cubes", leaf: false, children: [
         { label: "Sales", data: "cube:Sales", leaf: true, type: "cube" }] }
   ]
};

const column = (name: string, type: string, extra: any = {}) => ({ name, type, label: name, tooltip: "", ...extra });

export const COLUMNS: Record<string, any[]> = {
   Subscriptions: [
      column("Region", "string"), column("Amount", "double"), column("Signup Date", "date"),
      column("Loaded", "timeInstant"), column("Clock", "time"), column("Seats", "integer"),
      column("Rate", "double", { aggregateCalcField: true })
   ],
   Copy: [column("Amount", "double"), column("Signup Date", "date")],
   Others: [column("Name", "string"), column("Amount", "string")],
   "KPI Summary": [column("Name", "string"), column("MRR Now", "double"), column("MRR Before", "double"),
      column("MRR Goal", "double")],
   "MRR by Month": [column("Month", "date"), column("MRR", "double")],
   "cube:Sales": [{ ...column("Revenue", "cubeNode"), data: "[Measures].[Revenue]", sqlProvider: false }]
};

export function newData(extra: Partial<DataOutputPaneModel> = {}): DataOutputPaneModel {
   return {
      table: null, column: null, aggregate: null, with: null, num: null, magnitude: 1, tableType: "table",
      columnType: "string", targetTree: TABLES, logicalModel: false, grayedOutFields: [], ...extra
   };
}

export const BOUND = { table: "Subscriptions", column: "Amount", aggregate: "Sum", columnType: "double" };

export function newGeneral(size: any = {}): TextGeneralPaneModel {
   return {
      sizePositionPaneModel: { width: 220, height: 100, sizeFollowsDensity: true, card: true, ...size },
      paddingPaneModel: { top: 12, left: 12, bottom: 12, right: 12 }
   } as TextGeneralPaneModel;
}

/** A preview as the server sends it, with one line of text. */
export function newPreview(text: string = "$41,200", extra: Partial<KpiCardPreviewModel> = {}): KpiCardPreviewModel {
   return {
      width: 220, height: 126, spoken: "New MRR, " + text, backdrop: "#ffffff",
      format: {
         background: "rgb(255, 255, 255)", foreground: "#111111", font: "12px Roboto", roundCorner: 6, hAlign: "left",
         border: { top: "1px solid #dddddd", left: "1px solid #dddddd", bottom: "1px solid #dddddd", right: "1px solid #dddddd" }
      } as any,
      look: { stripes: ["left"], stripeWidth: 4, stripeColor: "rgb(4, 144, 255)", innerCorner: 5,
         padding: { top: 12, left: 16, bottom: 12, right: 12 } },
      title: {
         width: 190, columnWidths: [190], rowHeights: [28], columnGap: 0, rowGap: 0, contentHeight: 28, laneHeight: 100, offsetY: 0,
         cells: [{
            row: 0, col: 0, rowSpan: 1, colSpan: 1, x: 0, y: 0, width: 190, height: 28, radius: 0,
            boxX: 0, boxY: 0, boxWidth: 0, boxHeight: 0,
            lines: [{ x: 0, top: 0, width: 190, height: 28, ascent: 22, runs: [{
               text, x: 0, top: 0, width: 90, height: 28, ascent: 22, cssFont: "bold 24px Roboto", color: "#35342f" }] }]
         }]
      },
      ...extra
   };
}
