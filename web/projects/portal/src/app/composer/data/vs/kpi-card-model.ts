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
import { RichTitleDraft } from "../../../vsobjects/dialog/rich-title/rich-title-draft";

export type KpiCardMode = "CALCULATE" | "ROW";
export type KpiCardLayout = "TREND_BESIDE" | "TREND_BELOW" | "CHANGE_BESIDE" | "CENTRED";
export type KpiCardComparison = "NONE" | "PREVIOUS_PERIOD" | "LAST_N" | "LAST_YEAR";
export type KpiCardPeriod = "DAY" | "WEEK" | "MONTH" | "QUARTER" | "YEAR";
export type KpiCardThisPeriod = "FOLLOW" | "TODAY" | "DATE";
export type KpiCardChangeDisplay = "PERCENT" | "DIFFERENCE" | "BOTH";
export type KpiCardTargetDisplay = "PROGRESS" | "DIFFERENCE";
export type KpiCardTrend = "NONE" | "LINE" | "AREA" | "BARS";
export type KpiCardPolarity = "HIGHER_BETTER" | "HIGHER_WORSE";
export type KpiCardStripe = "TOP" | "LEFT" | "BOTTOM" | "RIGHT";

/** The IDs of the pieces the form makes. */
export const KPI_CARD_PIECES = ["label", "icon", "value", "unit", "direction", "change", "percent",
   "compareLabel", "trend", "target", "targetLabel"] as const;
export type KpiCardPiece = typeof KPI_CARD_PIECES[number];

/** A card's settings; every enum goes by its server name. */
export interface KpiCardModel {
   mode: KpiCardMode;
   layout: KpiCardLayout;
   label: string | null;
   unit: string | null;
   dateField: string | null;
   previousColumn: string | null;
   targetColumn: string | null;
   comparison: KpiCardComparison;
   comparisonUnit: KpiCardPeriod;
   // null while its field is empty, which blocks OK
   count: number | null;
   thisPeriod: KpiCardThisPeriod;
   // yyyy-mm-dd, $(parameter) or =expression
   date: string | null;
   likeWithLike: boolean;
   changeDisplay: KpiCardChangeDisplay;
   polarity: KpiCardPolarity;
   compareLabel: string | null;
   // a plain number, $(parameter) or =expression; text that is none of them blocks OK
   target: string | null;
   targetDisplay: KpiCardTargetDisplay;
   // null follows polarity
   targetPolarity: KpiCardPolarity | null;
   trend: KpiCardTrend;
   // null follows the comparison's
   trendUnit: KpiCardPeriod | null;
   trendPoints: number | null;
   trendEndDot: boolean;
   trendTable: string | null;
   trendDateField: string | null;
   trendMeasure: string | null;
   trendAggregate: string;
   // #rrggbb, null for the default
   accent: string | null;
   stripes: KpiCardStripe[];
   stripeWidth: number | null;
   tinted: boolean;
   icon: string | null;
   iconCircle: boolean;
}

export interface KpiCardPaneModel {
   card: KpiCardModel;
   // the settings the title belongs to
   baseCard: KpiCardModel;
   // the base title, never changed by the form
   title: RichTitleDraft;
   edited: boolean;
   // pieces baseCard asks for and the title lacks
   missing: string[];
   // those switched on again
   restored: string[];
   // the rest is read only
   marked: boolean;
   // the first palette colour in the card's look
   defaultAccent: string;
   // pieces whose text, or whose rules, Advanced changed
   ownText?: string[];
   ownRules?: string[];
   // the author's, for grouped numbers; absent: the browser's
   locale?: string;
   scriptSetsTitle?: boolean;
   scriptRunNames?: string[];
}

export const KPI_CARD_LIMITS = {
   count: { min: 1, max: 999, preset: 13 },
   trendPoints: { min: 2, max: 366, preset: 12 },
   stripeWidth: { min: 1, max: 12, preset: 4 }
};
