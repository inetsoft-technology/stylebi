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
