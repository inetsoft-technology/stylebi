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
import { DataOutputPaneModel } from "../../data/vs/data-output-pane-model";
import {
   KPI_CARD_LIMITS, KpiCardComparison, KpiCardMode, KpiCardModel, KpiCardPaneModel, KpiCardPeriod
} from "../../data/vs/kpi-card-model";
import {
   asksFor, isRow, isShown, isValid, KpiCardErrorField, KpiCardNumber, rollingUnits, usesSecondColumn
} from "./kpi-card-checks";
import {
   findColumn, isDateColumn, isNumberColumn, KpiCardColumn, KpiCardColumns, presetAggregate, presetColumn
} from "./kpi-card-columns";

type Binding = Pick<DataOutputPaneModel, "table" | "column" | "columnType" | "aggregate" | "with" | "num">;
type Mapped = Pick<KpiCardModel, "dateField" | "previousColumn" | "targetColumn">;

type LeftTable = Binding & Mapped;
type LeftTrend = Pick<KpiCardModel, "trendDateField" | "trendMeasure" | "trendAggregate">;

/** A change of table that can't be finished before the new table's columns are known. */
interface Unfinished<T> {
   old: T;
   from: KpiCardColumns | null;
   // the fields as they were left when the columns could not be read
   failed?: string;
}

/** What the open dialog remembers of values that were switched away; it is never sent. */
export interface KpiCardMemory {
   bindings: Partial<Record<KpiCardMode, Binding>>;
   tables: Map<string, Binding & Mapped>;
   trendTables: Map<string, LeftTrend>;
   units: Partial<Record<"calendar" | "rolling", KpiCardPeriod>>;
   valid: Partial<Record<KpiCardErrorField, number | string | null>>;
   // by source; the one that isn't on is finished when it returns
   left: Partial<Record<KpiCardMode, Unfinished<LeftTable>>>;
   leftTrend: Unfinished<LeftTrend> | null;
   // the scale's field stays once it was needed
   scale: boolean;
}

export function newMemory(): KpiCardMemory {
   return {
      bindings: {}, tables: new Map(), trendTables: new Map(), units: {}, valid: {}, left: {},
      leftTrend: null, scale: false
   };
}

function bindingOf(data: DataOutputPaneModel): Binding {
   const { table, column, columnType, aggregate, with: second, num } = data;
   return { table, column, columnType, aggregate, with: second, num };
}

function mappedOf(card: KpiCardModel): Mapped {
   const { dateField, previousColumn, targetColumn } = card;
   return { dateField, previousColumn, targetColumn };
}

// what the present source reads from its table
function ownMapped(card: KpiCardModel, from: Mapped): Partial<Mapped> {
   return isRow(card) ? { previousColumn: from.previousColumn, targetColumn: from.targetColumn } :
      { dateField: from.dateField };
}

function fieldsKey(card: KpiCardModel, data: DataOutputPaneModel): string {
   return JSON.stringify([bindingOf(data), ownMapped(card, card)]);
}

function trendKey(card: KpiCardModel): string {
   return JSON.stringify([card.trendTable, card.trendDateField, card.trendMeasure, card.trendAggregate]);
}

/** The change of table under way; after a failed read only until the author fills the fields. */
function unfinished(card: KpiCardModel, data: DataOutputPaneModel, memory: KpiCardMemory): Unfinished<LeftTable> | null {
   const left = memory.left[card.mode];
   return left && (left.failed == null || left.failed === fieldsKey(card, data)) ? left : null;
}

function unfinishedTrend(card: KpiCardModel, memory: KpiCardMemory): Unfinished<LeftTrend> | null {
   const left = memory.leftTrend;
   return left && (left.failed == null || left.failed === trendKey(card)) ? left : null;
}

/** Whether fields are empty only because the columns of a table just chosen are still read. */
export function awaitsColumns(memory: KpiCardMemory, card: KpiCardModel): boolean {
   return [memory.left[card.mode], memory.leftTrend].some(left => !!left && left.failed == null);
}

/** Changes the source; each one keeps its own table, value and aggregate. */
export function changeMode(card: KpiCardModel, data: DataOutputPaneModel, memory: KpiCardMemory,
                           mode: KpiCardMode, cube: boolean, calcField: boolean): void
{
   if(card.mode === mode) {
      return;
   }

   const left = unfinished(card, data, memory);

   if(left) {
      Object.assign(card, ownMapped(card, left.old));
   }
   else {
      delete memory.left[card.mode];
   }

   memory.bindings[card.mode] = bindingOf(data);
   card.mode = mode;
   const known = memory.bindings[mode];

   if(known) {
      Object.assign(data, known);
   }
   else {
      if(mode === "ROW") {
         data.aggregate = "none";
         data.with = null;

         // a row is read from a table, and has no calculated aggregate
         data.table = cube ? null : data.table;
         data.column = cube || calcField ? null : data.column;
      }

      if(left && data.table) {
         const { aggregate, with: second } = mode === "ROW" ? data : left.old;
         memory.left[mode] = { old: { ...left.old, aggregate, with: second, ...mappedOf(card) }, from: left.from };
      }
   }

   if(memory.left[mode]) {
      clearMapped(card);
   }
}

/** Changes the comparison; the calendar units and those of the last periods don't mix. */
export function changeComparison(card: KpiCardModel, memory: KpiCardMemory,
                                 comparison: KpiCardComparison): void
{
   const kindOf = (value: KpiCardComparison) => value === "LAST_N" ? "rolling" : "calendar";

   if(card.comparison !== "NONE") {
      memory.units[kindOf(card.comparison)] = card.comparisonUnit;
   }

   card.comparison = comparison;

   if(comparison !== "NONE") {
      const unit = memory.units[kindOf(comparison)] ?? card.comparisonUnit;
      card.comparisonUnit = comparison !== "LAST_N" || rollingUnits().includes(unit) ? unit : "MONTH";
   }
}

function tableKey(mode: KpiCardMode, table: string | null): string {
   return mode + "|" + (table ?? "");
}

/**
 * Leaves the table for another one. The fields are empty until its columns are known, so that no
 * column of the old table is ever saved with the new one.
 */
export function leaveTable(card: KpiCardModel, data: DataOutputPaneModel, memory: KpiCardMemory,
                           table: string | null, columns: KpiCardColumns | null): void
{
   let left = unfinished(card, data, memory);

   // a table that was never filled has nothing to come back to
   if(!left) {
      left = { old: { ...bindingOf(data), ...mappedOf(card) }, from: columns };
      memory.tables.set(tableKey(card.mode, data.table), left.old);
   }

   memory.left[card.mode] = { old: left.old, from: left.from };
   data.table = table || null;

   if(!Tool.isDynamic(data.column)) {
      data.column = null;
   }

   if(!Tool.isDynamic(data.aggregate)) {
      data.aggregate = isRow(card) ? "none" : null;
   }

   data.with = null;
   clearMapped(card);
}

/** Fills the fields of a table just chosen; does nothing when none is waiting for its columns. */
export function finishTable(card: KpiCardModel, data: DataOutputPaneModel, memory: KpiCardMemory, cube: boolean,
                            to: KpiCardColumns): void
{
   const left = unfinished(card, data, memory);
   delete memory.left[card.mode];

   if(left) {
      enterTable(card, data, memory, left.old, left.from, to);
      completeAggregate(card, data, cube, to);

      if(to.failed) {
         memory.left[card.mode] = { ...left, failed: fieldsKey(card, data) };
      }
   }
}

function clearMapped(card: KpiCardModel): void {
   if(isRow(card)) {
      card.previousColumn = null;
      card.targetColumn = null;
   }
   else {
      card.dateField = null;
   }
}

/** Fills the fields from the new table: what fits stays, and a table left before is as it was. */
function enterTable(card: KpiCardModel, data: DataOutputPaneModel, memory: KpiCardMemory,
                    old: LeftTable, from: KpiCardColumns | null, to: KpiCardColumns): void
{
   const before = memory.tables.get(tableKey(card.mode, data.table));
   const wanted = before ?? old;
   const row = isRow(card);

   // the same name and type; the columns of a table left before need only be there
   const fitting = (name: string | null): KpiCardColumn | null => {
      const column = findColumn(to, name);
      const was = before ? null : findColumn(from, name);
      return column && !(row && column.aggregateCalcField) && (!was || was.type === column.type) ? column : null;
   };

   if(Tool.isDynamic(wanted.column)) {
      data.column = wanted.column;
      data.columnType = wanted.columnType;
   }
   else {
      const usable = to.columns.filter(column => !row || !column.aggregateCalcField);
      const column = wanted.column ? fitting(wanted.column) : presetColumn(usable);
      data.column = column?.value ?? null;
      data.columnType = column?.type ?? data.columnType;

      if(!row && !Tool.isDynamic(wanted.aggregate)) {
         data.aggregate = !column || !to.sqlProvider ? null :
            wanted.column && wanted.aggregate ? wanted.aggregate : presetAggregate(column);
      }
   }

   if(Tool.isDynamic(wanted.aggregate) || Tool.isDynamic(wanted.column) && !row) {
      data.aggregate = wanted.aggregate;
   }

   data.num = wanted.num;
   data.with = Tool.isDynamic(wanted.with) ? wanted.with : fitting(wanted.with)?.value ?? null;

   if(row) {
      const number = (name: string | null) => {
         const column = fitting(name);
         return column && isNumberColumn(column) ? column.value : null;
      };

      card.previousColumn = number(wanted.previousColumn);
      card.targetColumn = number(wanted.targetColumn);
   }
   else {
      const date = fitting(wanted.dateField);
      card.dateField = date && isDateColumn(date) ? date.value : null;
   }
}

/** Puts a column in place, with the aggregate it is usually shown with. */
export function chooseColumn(card: KpiCardModel, data: DataOutputPaneModel, name: string | null,
                             columns: KpiCardColumns | null): void
{
   data.column = name;
   const column = findColumn(columns, name);

   if(column) {
      data.columnType = column.type;

      if(!isRow(card) && columns.sqlProvider && !Tool.isDynamic(data.aggregate)) {
         data.aggregate = presetAggregate(column);
      }
   }
}

/** Gives the aggregate the second column and the number it needs. */
export function completeAggregate(card: KpiCardModel, data: DataOutputPaneModel, cube: boolean,
                                  columns: KpiCardColumns | null): void
{
   if(isRow(card) || !usesSecondColumn(data, cube)) {
      data.with = null;
   }
   else if(!data.with) {
      data.with = columns?.columns.find(column => !column.aggregateCalcField)?.value ?? null;
   }
}

export function leaveTrendTable(card: KpiCardModel, memory: KpiCardMemory, table: string | null): void {
   let old = unfinishedTrend(card, memory)?.old;

   if(!old) {
      const { trendDateField, trendMeasure, trendAggregate } = card;
      old = { trendDateField, trendMeasure, trendAggregate };
      memory.trendTables.set(card.trendTable ?? "", old);
   }

   memory.leftTrend = { old, from: null };
   card.trendTable = table || null;
   card.trendDateField = null;
   card.trendMeasure = null;
}

export function finishTrendTable(card: KpiCardModel, memory: KpiCardMemory, to: KpiCardColumns): void {
   const left = unfinishedTrend(card, memory);
   memory.leftTrend = null;

   if(left) {
      enterTrendTable(card, memory, left.old, to);

      if(to.failed) {
         memory.leftTrend = { ...left, failed: trendKey(card) };
      }
   }
}

function enterTrendTable(card: KpiCardModel, memory: KpiCardMemory, old: LeftTrend,
                         to: KpiCardColumns): void
{
   const wanted = memory.trendTables.get(card.trendTable ?? "") ?? old;
   const pick = (name: string | null, fits: (column: KpiCardColumn) => boolean) => name ?
      to.columns.find(column => column.value === name && fits(column)) : to.columns.find(fits);

   card.trendDateField = pick(wanted.trendDateField, isDateColumn)?.value ?? null;
   card.trendMeasure = pick(wanted.trendMeasure, isNumberColumn)?.value ?? null;
   card.trendAggregate = wanted.trendAggregate;
}

/**
 * Tidies up after any edit: a field that went out of sight with something invalid gets its last
 * valid value back, and a deleted piece that was switched off and on again is wanted again.
 */
export function settle(pane: KpiCardPaneModel, memory: KpiCardMemory, before: KpiCardModel): void {
   const card = pane.card;
   const fields: KpiCardErrorField[] = ["count", "trendPoints", "stripeWidth", "target", "date"];

   for(const field of fields) {
      if(isValid(card, field)) {
         memory.valid[field] = card[field];
      }
      else if(!isShown(card, field)) {
         const preset = KPI_CARD_LIMITS[field as KpiCardNumber]?.preset ?? null;
         (card as any)[field] = memory.valid[field] ?? preset;
      }
   }

   pane.restored = [
      ...pane.restored.filter(piece => asksFor(card, piece)),
      ...pane.missing.filter(piece => !pane.restored.includes(piece) && asksFor(card, piece) &&
         !asksFor(before, piece))
   ];
}
