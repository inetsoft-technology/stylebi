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
import { Tool } from "../../../../../../shared/util/tool";
import { AggregateFormula } from "../../../binding/util/aggregate-formula";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { DataOutputPaneModel } from "../../data/vs/data-output-pane-model";
import {
   KPI_CARD_LIMITS, KpiCardModel, KpiCardPaneModel, KpiCardPeriod, KpiCardPiece
} from "../../data/vs/kpi-card-model";

export type KpiCardNumber = "count" | "trendPoints" | "stripeWidth";
export type KpiCardErrorField = KpiCardNumber | "target" | "date";
export type KpiCardErrors = Partial<Record<KpiCardErrorField, string>>;

/** The fields of the form that carry a mark or the pieces deleted in Advanced. */
export type KpiCardField = "value" | "label" | "unit" | "change" | "compareLabel" | "polarity" |
   "targetDisplay" | "targetPolarity" | "trend" | "icon";

const PLAIN_NUMBER = /^-?\d+(\.\d+)?([eE][+-]?\d+)?$/;
const UNSIGNED = /^\d+(\.\d+)?([eE][+-]?\d+)?$/;
// a point before three digits, which can group thousands
const POINT_GROUP = /^[1-9]\d{0,2}\.\d{3}$/;
const ROLLING_UNITS: KpiCardPeriod[] = ["DAY", "WEEK", "MONTH"];

const RANGE_ERRORS: Record<KpiCardNumber, string> = {
   count: "_#(js:composer.vs.kpiCard.invalid.count)",
   trendPoints: "_#(js:composer.vs.kpiCard.invalid.points)",
   stripeWidth: "_#(js:composer.vs.kpiCard.invalid.stripeWidth)"
};

export function isRow(card: KpiCardModel): boolean {
   return card.mode === "ROW";
}

/** A value the server works out: $(parameter) or =expression. */
export function isDynamicText(text: string | null): boolean {
   return !!text && (/^\$\(.+\)$/.test(text.trim()) || /^=\s*\S/.test(text));
}

/** Whether a table of the target tree is a cube. */
export function isCubeTable(tree: TreeNodeModel | null, table: string | null): boolean {
   return !!table && (tree?.children ?? []).some(node => node.type === "cube" && node.data === table ||
      isCubeTable(node, table));
}

/** Whether the value is an aggregate, so that it exists for a period of its own. */
export function hasAggregate(data: DataOutputPaneModel, calcField: boolean): boolean {
   return calcField || Tool.isDynamic(data.aggregate) ||
      !!data.aggregate && data.aggregate.toLowerCase() !== "none" && data.aggregate !== "null";
}

export function formulaOf(aggregate: string | null): AggregateFormula | null {
   return aggregate == null ? null : AggregateFormula.getFormula(aggregate);
}

export function usesSecondColumn(data: DataOutputPaneModel, cube: boolean): boolean {
   return !cube && (Tool.isDynamic(data.aggregate) || !!formulaOf(data.aggregate)?.twoColumns);
}

export function usesN(data: DataOutputPaneModel, cube: boolean): boolean {
   return !cube && (Tool.isDynamic(data.aggregate) || !!formulaOf(data.aggregate)?.hasN);
}

/** Whether the card is set to show a change. */
export function comparisonOn(card: KpiCardModel): boolean {
   return isRow(card) ? !!card.previousColumn : card.comparison !== "NONE";
}

/** Whether a target is set; a mapped column wins over a typed one. */
export function targetOn(card: KpiCardModel): boolean {
   return isRow(card) && !!card.targetColumn || !!card.target?.trim();
}

/** Why the card can't look at another period, or null. */
export type KpiCardBlock = "cube" | "dateField" | "aggregate";

export function periodBlock(card: KpiCardModel, data: DataOutputPaneModel, cube: boolean,
                            calcField: boolean): KpiCardBlock | null
{
   return cube ? "cube" : !data.table || !card.dateField ? "dateField" :
      hasAggregate(data, calcField) ? null : "aggregate";
}

export function rollingUnits(): KpiCardPeriod[] {
   return ROLLING_UNITS;
}

export function trendUnitOf(card: KpiCardModel): KpiCardPeriod {
   return card.trendUnit ?? card.comparisonUnit;
}

export function isShown(card: KpiCardModel, field: KpiCardErrorField): boolean {
   switch(field) {
   case "count":
      return !isRow(card) && card.comparison === "LAST_N";
   case "trendPoints":
      return card.trend !== "NONE";
   case "stripeWidth":
      return card.stripes.length > 0;
   case "date":
      return !isRow(card) && card.comparison !== "NONE" && card.thisPeriod === "DATE";
   case "target":
      return !isRow(card) || !card.targetColumn;
   }
}

export function isValid(card: KpiCardModel, field: KpiCardErrorField): boolean {
   switch(field) {
   case "target":
      return !card.target?.trim() || PLAIN_NUMBER.test(card.target) || isDynamicText(card.target);
   case "date":
      return isDynamicText(card.date) || isDate(card.date);
   default:
      const limits = KPI_CARD_LIMITS[field];
      const value = card[field];
      return Number.isInteger(value) && value >= limits.min && value <= limits.max;
   }
}

/** What keeps the card from being saved, by field; missing columns never do. */
export function cardErrors(card: KpiCardModel): KpiCardErrors {
   const errors: KpiCardErrors = {};

   for(const field of ["count", "trendPoints", "stripeWidth", "target", "date"] as KpiCardErrorField[]) {
      if(isShown(card, field) && !isValid(card, field)) {
         errors[field] = field === "target" ? "_#(js:composer.vs.kpiCard.invalid.target)" :
            field === "date" ? "_#(js:composer.vs.kpiCard.invalid.date)" : RANGE_ERRORS[field];
      }
   }

   return errors;
}

function isDate(text: string | null): boolean {
   if(!/^\d{4}-\d{2}-\d{2}$/.test(text ?? "")) {
      return false;
   }

   const date = new Date(text + "T00:00:00Z");
   return !isNaN(date.getTime()) && date.toISOString().startsWith(text);
}

// ---- numbers as the author writes them

interface NumberMarks {
   group: string;
   decimal: string;
}

function localeOf(locale: string | null | undefined): string | undefined {
   try {
      const tag = locale?.replace(/_/g, "-");
      return tag ? Intl.getCanonicalLocales(tag)[0] : undefined;
   }
   catch(e) {
      return undefined;
   }
}

function marksOf(locale: string | undefined): NumberMarks {
   const parts = new Intl.NumberFormat(locale, { useGrouping: true, numberingSystem: "latn" } as any).formatToParts(1234567.5);
   const part = (type: string) => parts.find(p => p.type === type)?.value;
   return { group: part("group") ?? ",", decimal: part("decimal") ?? "." };
}

// every kind of blank and apostrophe is the same one
function evenOut(text: string): string {
   return text.replace(/[\s\u00a0\u202f]/g, " ").replace(/\u2019/g, "'").replace(/\u2212/g, "-");
}

function grouped(digits: string, locale: string | undefined): string {
   return new Intl.NumberFormat(locale, { useGrouping: "always" as any, numberingSystem: "latn" })
      .format(BigInt(digits));
}

/**
 * Reads a number written plainly or with the author's own grouping.
 * @return the plain number, or null for anything else and anything that has two readings.
 */
export function parseNumber(text: string, localeName?: string | null): string | null {
   const locale = localeOf(localeName);
   const { group, decimal } = marksOf(locale);
   const even = evenOut(text.trim());
   const sign = even.startsWith("-") ? "-" : "";
   const body = even.replace(/^[+-]/, "");

   if(/[eE]/.test(body)) {
      return UNSIGNED.test(body) ? plain(sign, String(Number(body))) : null;
   }

   const ungroup = (part: string): string | null => {
      if(/^\d+$/.test(part)) {
         return part;
      }

      const digits = part.split(evenOut(group)).join("");
      return /^\d+$/.test(digits) && !/^0/.test(digits) &&
         evenOut(grouped(digits, locale)) === part ? digits : null;
   };

   const whole = ungroup(body);

   if(whole != null) {
      return plain(sign, whole);
   }

   const mark = body.lastIndexOf(decimal);

   if(mark > 0) {
      const int = ungroup(body.substring(0, mark));
      const fraction = body.substring(mark + 1);

      if(int != null && /^\d+$/.test(fraction)) {
         // 50,000 is fifty thousand to half of the world
         return decimal === "," && fraction.length === 3 && /^[1-9]\d{0,2}$/.test(body.substring(0, mark)) ?
            null : plain(sign, int + "." + fraction);
      }
   }

   return UNSIGNED.test(body) && !(decimal === "," && POINT_GROUP.test(body)) ? plain(sign, body) : null;
}

function plain(sign: string, digits: string): string {
   const trimmed = digits.replace(/^0+(?=\d)/, "");
   return sign + (/^\d+\.\d+$/.test(trimmed) ? trimmed.replace(/\.?0+$/, "") : trimmed);
}

/** A stored number with the author's grouping, so that it reads back as the same number. */
export function showNumber(value: string | null, localeName?: string | null): string | null {
   const match = /^(-?)(\d+)(?:\.(\d+))?$/.exec(value ?? "");

   if(!match) {
      return value;
   }

   const locale = localeOf(localeName);
   const { decimal } = marksOf(locale);
   const [, sign, int, fraction] = match;
   const zero = decimal === "," && fraction?.length === 3 ? "0" : "";
   return sign + grouped(int, locale) + (fraction ? decimal + fraction + zero : "");
}

/** A target as it is stored; text that can't be read stays as typed and is an error. */
export function readTarget(text: string | null, locale?: string | null): string | null {
   const trimmed = text?.trim();

   if(!trimmed || isDynamicText(trimmed)) {
      return trimmed || null;
   }

   // the blank keeps refused text from passing for a plain number
   return parseNumber(trimmed, locale) ?? (PLAIN_NUMBER.test(trimmed) ? trimmed + " " : trimmed);
}

// ---- pieces and marks

/** Whether the present settings ask for a piece. */
export function asksFor(card: KpiCardModel, piece: string): boolean {
   switch(piece as KpiCardPiece) {
   case "value":
      return true;
   case "label":
      return !!card.label?.trim();
   case "unit":
      return !!card.unit?.trim();
   case "icon":
      return !!card.icon;
   case "trend":
      return card.trend !== "NONE";
   case "direction":
   case "change":
   case "compareLabel":
      return comparisonOn(card);
   case "percent":
      return comparisonOn(card) && card.changeDisplay === "BOTH";
   case "target":
   case "targetLabel":
      return targetOn(card);
   default:
      return false;
   }
}

const FIELD_PIECES: Partial<Record<KpiCardField, KpiCardPiece[]>> = {
   value: ["value"], label: ["label"], unit: ["unit"], icon: ["icon"], trend: ["trend"],
   change: ["direction", "change", "percent", "compareLabel"],
   targetDisplay: ["target", "targetLabel"]
};

// another layout builds the title anew, so nothing of Advanced is left
function sameTitle(pane: KpiCardPaneModel): boolean {
   return pane.card.layout === pane.baseCard.layout;
}

/** Pieces deleted in Advanced that a field can put back. */
export function missingAt(pane: KpiCardPaneModel, field: KpiCardField): KpiCardPiece[] {
   return !sameTitle(pane) ? [] : (FIELD_PIECES[field] ?? []).filter(piece =>
      pane.missing.includes(piece) && asksFor(pane.card, piece));
}

/** The pieces a field writes, for the text and for the rules. */
const TEXT_FIELDS: [KpiCardField, KpiCardPiece[], (card: KpiCardModel) => any][] = [
   ["label", ["label"], card => card.label],
   ["unit", ["unit"], card => card.unit],
   ["change", ["change", "direction"], card => card.changeDisplay],
   ["compareLabel", ["compareLabel"], card => card.compareLabel],
   ["targetDisplay", ["target", "targetLabel"], card => card.targetDisplay]
];

const RULE_FIELDS: [KpiCardField, KpiCardPiece[]][] = [
   ["polarity", ["direction", "change"]],
   ["targetPolarity", ["target", "targetLabel"]]
];

/** Whether Advanced wrote the text a field would replace; gone once the field has replaced it. */
export function hasOwnText(pane: KpiCardPaneModel, field: KpiCardField): boolean {
   const entry = TEXT_FIELDS.find(([name]) => name === field);
   return !!entry && sameTitle(pane) && entry[2](pane.card) === entry[2](pane.baseCard) &&
      entry[1].some(piece => isKept(pane, piece) && !!pane.ownText?.includes(piece));
}

/** Whether Advanced changed the rules a field would set; the form leaves those alone. */
export function hasOwnRules(pane: KpiCardPaneModel, field: KpiCardField): boolean {
   const entry = RULE_FIELDS.find(([name]) => name === field);
   return !!entry && sameTitle(pane) &&
      entry[1].some(piece => isKept(pane, piece) && !!pane.ownRules?.includes(piece));
}

function isKept(pane: KpiCardPaneModel, piece: string): boolean {
   return !pane.missing.includes(piece) && asksFor(pane.baseCard, piece) && asksFor(pane.card, piece);
}

