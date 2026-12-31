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
import { FormatInfoModel } from "../../../common/data/format-info-model";
import {
   RichTitleCellDraft, RichTitleDraft, RichTitleRunDraft, RichTitleRunType, RichTitleShape,
   RichTitleTrendType
} from "./rich-title-draft";
import type { RichTitleRunStyle } from "./rich-title-capabilities";
import { iconLabel, ICON_NAMES } from "./rich-title-icons";

export const RICH_TITLE_CAPS = { rows: 6, columns: 4, runsPerCell: 12 };
export const SERIES_PREFIX = "series:";
// what an unset progress fill draws, for the dialog's swatch
export const PROGRESS_DEFAULT_FILL = { light: "#0490ff", dark: "#4fa5ff" };
// progress bar sizes in px, as the server clamps them
export const PROGRESS_BAR = {
   fixedWidth: 96, minWidth: 16, maxWidth: 1000, height: 8, minHeight: 2, maxHeight: 16
};

// icon and trend sizes in px, as the server clamps them
export const SHAPE_SIZES = {
   iconSize: { min: 8, max: 64, preset: 16 },
   // a trend switched to a fixed width takes the preset
   trendWidth: { min: 24, max: 1000, preset: 96 },
   trendHeight: { min: 12, max: 200, preset: 32 }
};

export const TREND_TYPES: { value: RichTitleTrendType, label: string }[] = [
   { value: "LINE", label: "_#(js:richTitle.trend.line)" },
   { value: "AREA", label: "_#(js:richTitle.trend.area)" },
   { value: "BARS", label: "_#(js:richTitle.trend.bars)" }
];

export const LAST_UPDATED = "lastUpdated";
// a footer's columns
export const FOOTER_PLACES = ["_#(js:richTitle.align.start)", "_#(js:richTitle.align.end)"];

// the default run names, each followed by a number
const NAME_PREFIX: Record<RichTitleRunType, string> = {
   text: "text", symbol: "symbol", badge: "badge", key: "legend", progress: "progress",
   icon: "icon", trend: "trend"
};

export interface RowEntry {
   row: number;
   runs: { cell: RichTitleCellDraft, run: RichTitleRunDraft, label: string }[];
}

export function draftFromPlain(value: string): RichTitleDraft {
   return {
      columns: [{ width: "FILL", align: "START" }],
      rows: [{ height: 0, vAlign: "BASELINE" }],
      cells: [{
         row: 0, col: 0, rowSpan: 1, colSpan: 1, hideWhenNarrow: false, box: null,
         runs: [{
            type: "text", id: "title", name: "title", value: value == null ? "" : value,
            nullText: null, format: null, font: null, foreground: null, breakBefore: false
         }]
      }],
      runIdMark: 0
   };
}

/** The draft of a new footer: a row with an empty run at its start. */
export function newFooter(): RichTitleDraft {
   const draft = draftFromPlain("");
   draft.columns.push({ width: "AUTO", align: "END" });
   Object.assign(draft.cells[0].runs[0], { id: newRunId(draft), name: null });
   return draft;
}

export function newRunId(draft: RichTitleDraft): string {
   return "r" + (++draft.runIdMark);
}

function readingOrder(draft: RichTitleDraft): RichTitleCellDraft[] {
   return [...draft.cells].sort((a, b) => a.row - b.row || a.col - b.col);
}

/** Gives every run without a name the first free default of its kind; a blank name stays. */
export function ensureRunNames(draft: RichTitleDraft): void {
   const runs = readingOrder(draft).flatMap(c => c.runs);
   const used = usedNames(runs);

   for(const run of runs.filter(r => r.name == null)) {
      let name = "title";

      if(run.id !== "title" || used.has(name)) {
         let n = 1;

         while(used.has(NAME_PREFIX[run.type] + n)) {
            n++;
         }

         name = NAME_PREFIX[run.type] + n;
      }

      run.name = name;
      used.add(name);
   }
}

function usedNames(runs: RichTitleRunDraft[]): Set<string> {
   return new Set(runs.filter(r => r.name != null).map(r => r.name.trim()));
}

export function trimRunNames(draft: RichTitleDraft): void {
   for(const run of draft.cells.flatMap(c => c.runs)) {
      run.name = run.name?.trim() ?? run.name;
   }
}

/** Why the run's name can't be saved, or null. */
export function runNameError(draft: RichTitleDraft, run: RichTitleRunDraft): string | null {
   if(run.name == null) {
      return null;
   }

   const name = run.name.trim();

   if(name === "") {
      return "_#(js:richTitle.name.blank)";
   }

   return draft.cells.some(c => c.runs.some(r => r !== run && r.name?.trim() === name)) ?
      "_#(js:richTitle.name.duplicate)" : null;
}

/** The script's run names that match no run, compared exactly. */
export function unknownRunNames(draft: RichTitleDraft,
                                scriptNames: string[] | null | undefined): string[]
{
   const used = usedNames(draft.cells.flatMap(c => c.runs));
   return (scriptNames || []).filter(name => !used.has(name));
}

function shapeLabel(shape: RichTitleShape | null | undefined): string {
   switch(shape) {
   case "UP":
      return "_#(js:richTitle.shape.up)";
   case "DOWN":
      return "_#(js:richTitle.shape.down)";
   case "FLAT":
      return "_#(js:Flat)";
   case "DOT":
      return "_#(js:Dot)";
   case "INFO":
      return "_#(js:Info)";
   default:
      return "_#(js:Auto)";
   }
}

/** What a run with a source shows, for the dialog. */
export function sourceLabel(run: RichTitleRunDraft): string {
   return run.source === LAST_UPDATED ? "_#(js:chartFooter.lastUpdated)" : run.source;
}

export function runLabel(run: RichTitleRunDraft, col: number, places?: string[]): string {
   const place = places?.[col] ?? `_#(js:Col) ${col + 1}`;

   if(run.type === "symbol") {
      return `${place} · _#(js:Symbol) ${shapeLabel(run.shape)}`;
   }

   if(run.type === "key") {
      return `${place} · _#(js:Legend)`;
   }

   if(run.type === "icon") {
      return `${place} · _#(js:richTitle.run.icon) ${iconLabel(run.icon)}`;
   }

   if(run.type === "trend") {
      const type = TREND_TYPES.find(t => t.value === run.trendType)?.label ?? "";
      return `${place} · _#(js:richTitle.run.trend) ${type}`;
   }

   if(run.source) {
      return `${place} · ${sourceLabel(run)}`;
   }

   const value = run.value == null ? "" : run.value;
   const v = value.length > 30 ? value.substring(0, 30) + "…" : value;
   const kind = run.type === "badge" ? "_#(js:Badge)" :
      run.type === "progress" ? "_#(js:richTitle.run.progress)" : "_#(js:Text)";
   return `${place} · ${kind} "${v}"`;
}

export function rowEntries(draft: RichTitleDraft, scriptSetsTitle: boolean = false,
                           places?: string[]): RowEntry[]
{
   const ordered = readingOrder(draft);

   return draft.rows.map((_, row) => ({
      row,
      runs: ordered.filter(c => c.row === row)
         .reduce((list, cell) => list.concat(cell.runs.map(run => ({
            cell, run, label: runLabel(run, cell.col, places) +
               (scriptSetsTitle && run.id === "title" && run.type !== "symbol" ?
                  " · _#(js:set by script)" : "")
         }))), [] as RowEntry["runs"])
   }));
}

function findCell(draft: RichTitleDraft, row: number, col: number): RichTitleCellDraft | null {
   return draft.cells.find(c => c.row === row && c.col === col) || null;
}

function covers(cell: RichTitleCellDraft, row: number, col: number): boolean {
   return row >= cell.row && row < cell.row + cell.rowSpan &&
      col >= cell.col && col < cell.col + cell.colSpan;
}

/** The cell whose span covers (row, col) without starting there. */
export function coveringCell(draft: RichTitleDraft, row: number, col: number)
   : RichTitleCellDraft | null
{
   return draft.cells.find(c => covers(c, row, col) && !(c.row === row && c.col === col)) ||
      null;
}

export function addColumn(draft: RichTitleDraft): boolean {
   if(draft.columns.length >= RICH_TITLE_CAPS.columns) {
      return false;
   }

   draft.columns.push({ width: "AUTO", align: "END" });
   return true;
}

export function addRow(draft: RichTitleDraft, maxRows: number = RICH_TITLE_CAPS.rows): boolean {
   if(draft.rows.length >= maxRows) {
      return false;
   }

   draft.rows.push({ height: 0, vAlign: "BASELINE" });
   return true;
}

function createRun(draft: RichTitleDraft, type: RichTitleRunType,
                   style?: RichTitleRunStyle): RichTitleRunDraft
{
   const run: RichTitleRunDraft = {
      type: "text", id: newRunId(draft), value: "Text", nullText: null, format: null,
      font: null, foreground: null, breakBefore: false
   };

   // a key has only the fields every run has
   if(type === "key") {
      run.type = type;
      run.value = "";
   }
   // a bar takes the rest of its line until a width is set
   else if(type === "progress") {
      run.type = type;
      run.value = "";
      run.target = "";
      run.barWidth = 0;
      run.barHeight = PROGRESS_BAR.height;
      run.track = null;
      run.driver = null;
      run.highlights = null;
      run.hideWhenEmpty = false;
   }
   else if(type === "icon" || type === "trend") {
      run.type = type;
      run.value = "";
      run.driver = null;
      run.highlights = null;
      run.hideWhenEmpty = false;

      if(type === "icon") {
         run.icon = ICON_NAMES[0];
         run.iconSize = SHAPE_SIZES.iconSize.preset;
         run.iconCircle = false;
      }
      // takes the rest of its line until a width is set
      else {
         run.trendType = "AREA";
         run.endDot = true;
         run.trendWidth = 0;
         run.trendHeight = SHAPE_SIZES.trendHeight.preset;
      }
   }
   else if(type !== "text") {
      run.type = type;
      run.shape = type === "symbol" ? "AUTO" : null;
      run.driver = null;
      run.background = null;
      run.value = type === "symbol" ? "" : "Badge";
   }

   // a bar shows no text
   if(style && type !== "progress") {
      run.font = { ...style.font };
      run.foreground = type === "text" ? style.foreground : null;
   }

   return run;
}

export function convertRun(run: RichTitleRunDraft, type: RichTitleRunType): void {
   if(run.type === type) {
      return;
   }

   // a badge's colours are never a series
   if(type === "badge") {
      run.foreground = null;
      run.background = null;

      // an info symbol never leads a badge
      if(run.shape === "INFO") {
         run.shape = null;
      }
   }
   else if(run.type === "badge") {
      run.background = null;
   }

   if(type === "symbol" && !run.shape) {
      run.shape = "AUTO";
   }

   if(type !== "text") {
      run.valueRun = false;
      run.spaceBefore = false;
   }

   // a symbol shows no number
   if(type === "symbol") {
      delete run.signed;
   }

   run.type = type;

   // only an info symbol has a tooltip
   if(run.tooltip != null && !isInfoSymbol(run)) {
      run.tooltip = null;
   }
}

export function isInfoSymbol(run: RichTitleRunDraft | null | undefined): boolean {
   return !!run && run.type === "symbol" && run.shape === "INFO";
}

/** True for an icon or a trend, which the server sends as filled shapes. */
export function isShapesRun(run: RichTitleRunDraft | null | undefined): boolean {
   return run?.type === "icon" || run?.type === "trend";
}

/** True when an unset colour draws the default fill instead of the title's ink. */
export function hasDefaultFill(run: RichTitleRunDraft | null | undefined): boolean {
   return run?.type === "progress" || isShapesRun(run);
}

export function isSeriesColor(color: string | null | undefined): boolean {
   return !!color && color.startsWith(SERIES_PREFIX);
}

function hasDotBefore(cell: RichTitleCellDraft, run: RichTitleRunDraft): boolean {
   const before = cell.runs[cell.runs.indexOf(run) - 1];
   return !!before && before.type === "symbol" && before.shape === "DOT" &&
      before.foreground === run.foreground;
}

/** True when a series-bound text run has no dot of its series directly before it. */
export function showsSeriesDot(cell: RichTitleCellDraft, run: RichTitleRunDraft): boolean {
   return run.type === "text" && isSeriesColor(run.foreground) && !hasDotBefore(cell, run);
}

export function insertSeriesDot(draft: RichTitleDraft, cell: RichTitleCellDraft,
                                run: RichTitleRunDraft): boolean
{
   const index = cell.runs.indexOf(run);

   if(index < 0 || cell.runs.length >= RICH_TITLE_CAPS.runsPerCell || hasDotBefore(cell, run)) {
      return false;
   }

   // the run's font, so the dot sizes with the word
   const dot: RichTitleRunDraft = {
      type: "symbol", id: newRunId(draft), value: "", nullText: null, format: null,
      font: run.font ? { ...run.font } : null,
      foreground: run.foreground, breakBefore: run.breakBefore, shape: "DOT", driver: null,
      background: null, hideWhenEmpty: !!run.hideWhenEmpty
   };
   // the dot starts the run's line
   run.breakBefore = false;
   cell.runs.splice(index, 0, dot);
   ensureRunNames(draft);
   return true;
}

/** True when any column the cell spans is FILL. */
export function spansFillColumn(draft: RichTitleDraft, cell: RichTitleCellDraft): boolean {
   for(let c = cell.col; c < cell.col + cell.colSpan; c++) {
      if(draft.columns[c]?.width === "FILL") {
         return true;
      }
   }

   return false;
}

function createCell(draft: RichTitleDraft, row: number, col: number): RichTitleCellDraft {
   const cell: RichTitleCellDraft = {
      row, col, rowSpan: 1, colSpan: 1, hideWhenNarrow: false, box: null, runs: []
   };
   draft.cells.push(cell);
   return cell;
}

function removeIfEmpty(draft: RichTitleDraft, cell: RichTitleCellDraft): void {
   if(cell.runs.length === 0) {
      const index = draft.cells.indexOf(cell);

      if(index >= 0) {
         draft.cells.splice(index, 1);
      }
   }
}

export function addText(draft: RichTitleDraft,
                        after: { cell: RichTitleCellDraft, run: RichTitleRunDraft } |
                           { row: number }): RichTitleRunDraft | null
{
   return addRun(draft, after, "text");
}

export function addRun(draft: RichTitleDraft,
                       after: { cell: RichTitleCellDraft, run: RichTitleRunDraft } |
                          { row: number }, type: RichTitleRunType,
                       style?: RichTitleRunStyle): RichTitleRunDraft | null
{
   if("row" in after) {
      const col = rowTargetColumn(draft, after.row);

      if(col < 0) {
         return null;
      }

      let cell = findCell(draft, after.row, col);

      if(cell && cell.runs.length >= RICH_TITLE_CAPS.runsPerCell) {
         return null;
      }

      const run = createRun(draft, type, style);
      cell = cell || createCell(draft, after.row, col);
      cell.runs.push(run);
      ensureRunNames(draft);
      markSpaceBefore(cell, run);
      return run;
   }

   const cell = after.cell;

   if(cell.runs.length >= RICH_TITLE_CAPS.runsPerCell) {
      return null;
   }

   const run = createRun(draft, type, style);
   cell.runs.splice(cell.runs.indexOf(after.run) + 1, 0, run);
   ensureRunNames(draft);
   markSpaceBefore(cell, run);
   return run;
}

/** The end cell of a footer's row, or null while the row has none. */
function footerEnd(draft: RichTitleDraft, row: number): RichTitleCellDraft | null {
   return findCell(draft, row, draft.columns.length - 1);
}

export function canAddLastUpdated(draft: RichTitleDraft, row: number): boolean {
   return !coveringCell(draft, row, draft.columns.length - 1) &&
      (footerEnd(draft, row)?.runs.length ?? 0) + 2 <= RICH_TITLE_CAPS.runsPerCell;
}

/** Adds a word and the update time at the end of a footer's row; returns the time's run. */
export function addLastUpdated(draft: RichTitleDraft, row: number): RichTitleRunDraft | null {
   if(!canAddLastUpdated(draft, row)) {
      return null;
   }

   const cell = footerEnd(draft, row) ?? createCell(draft, row, draft.columns.length - 1);
   const word = createRun(draft, "text");
   // a catalog trims the space
   word.value = "_#(js:chartFooter.updatedText) ";
   const time = createRun(draft, "text");
   time.value = "";
   time.source = LAST_UPDATED;
   time.format = <FormatInfoModel> {
      type: "inetsoft.web.adhoc.model.FormatInfoModel", color: null, backgroundColor: null,
      font: null, align: null, format: "DateFormat", dateSpec: "Custom",
      formatSpec: "yyyy-MM-dd HH:mm z"
   };
   cell.runs.push(word, time);
   ensureRunNames(draft);
   markSpaceBefore(cell, word);
   return time;
}

/** True when a footer has a run that shows the update time. */
export function isTimed(draft: RichTitleDraft): boolean {
   return draft.cells.some(c => c.runs.some(r => r.source === LAST_UPDATED));
}

/** True when a footer would show nothing, so it isn't stored. */
export function isEmptyFooter(draft: RichTitleDraft): boolean {
   return draft.cells.every(c => c.runs.every(
      r => r.type === "text" && !r.source && (r.value ?? "").trim() === ""));
}

export function hasKey(draft: RichTitleDraft): boolean {
   return draft.cells.some(c => c.runs.some(r => r.type === "key"));
}

export function legendSymbolSizeOutOfRange(size: number): boolean {
   return size < 6 || size > 50;
}

/** Adds the title's only key, on a new full-width bottom row when nothing is selected. */
export function addKey(draft: RichTitleDraft,
                       after: { cell: RichTitleCellDraft, run: RichTitleRunDraft } |
                          { row: number } | null): RichTitleRunDraft | null
{
   if(hasKey(draft)) {
      return null;
   }

   if(after) {
      return addRun(draft, after, "key");
   }

   if(!addRow(draft)) {
      return null;
   }

   const cell = createCell(draft, draft.rows.length - 1, 0);
   cell.colSpan = Math.max(1, draft.columns.length);
   const run = createRun(draft, "key");
   cell.runs.push(run);
   ensureRunNames(draft);
   return run;
}

function markSpaceBefore(cell: RichTitleCellDraft, run: RichTitleRunDraft): void {
   const before = cell.runs[cell.runs.indexOf(run) - 1];

   // after a bar or a trend too, so the words keep a space when it is dropped or hidden
   if(run.type === "text" && before &&
      (before.type === "text" || before.type === "progress" || before.type === "trend"))
   {
      run.spaceBefore = true;
   }
}

/** The column a row's new run goes in: the first empty uncovered one, else the first uncovered. */
export function rowTargetColumn(draft: RichTitleDraft, row: number): number {
   let first = -1;

   for(let c = 0; c < draft.columns.length; c++) {
      if(coveringCell(draft, row, c)) {
         continue;
      }

      const cell = findCell(draft, row, c);

      if(!cell || cell.runs.length === 0) {
         return c;
      }

      if(first < 0) {
         first = c;
      }
   }

   return first;
}

function crossTarget(draft: RichTitleDraft, cell: RichTitleCellDraft, run: RichTitleRunDraft,
                     dir: -1 | 1): RichTitleCellDraft | null
{
   const index = cell.runs.indexOf(run);
   const target = index + dir;

   if(target >= 0 && target < cell.runs.length) {
      return cell;
   }

   const ordered = readingOrder(draft);
   const next = ordered[ordered.indexOf(cell) + dir];

   if(!next || next.runs.length >= RICH_TITLE_CAPS.runsPerCell) {
      return null;
   }

   return next;
}

export function canMoveRun(draft: RichTitleDraft, cell: RichTitleCellDraft,
                           run: RichTitleRunDraft, dir: -1 | 1): boolean
{
   return crossTarget(draft, cell, run, dir) != null;
}

export function moveRun(draft: RichTitleDraft, cell: RichTitleCellDraft,
                        run: RichTitleRunDraft, dir: -1 | 1): boolean
{
   const target = crossTarget(draft, cell, run, dir);

   if(!target) {
      return false;
   }

   const index = cell.runs.indexOf(run);

   if(target === cell) {
      cell.runs[index] = cell.runs[index + dir];
      cell.runs[index + dir] = run;
      return true;
   }

   cell.runs.splice(index, 1);

   if(dir < 0) {
      target.runs.push(run);
   }
   else {
      target.runs.unshift(run);
   }

   removeIfEmpty(draft, cell);
   return true;
}

export function moveRunToColumn(draft: RichTitleDraft, cell: RichTitleCellDraft,
                                run: RichTitleRunDraft, col: number): boolean
{
   if(col < 0 || col >= draft.columns.length || coveringCell(draft, cell.row, col)) {
      return false;
   }

   const existing = findCell(draft, cell.row, col);

   if(existing === cell) {
      cell.runs.splice(cell.runs.indexOf(run), 1);
      cell.runs.push(run);
      return true;
   }

   if(existing && existing.runs.length >= RICH_TITLE_CAPS.runsPerCell) {
      return false;
   }

   const target = existing || createCell(draft, cell.row, col);
   cell.runs.splice(cell.runs.indexOf(run), 1);
   target.runs.push(run);
   removeIfEmpty(draft, cell);
   return true;
}

export function deleteRun(draft: RichTitleDraft, cell: RichTitleCellDraft,
                          run: RichTitleRunDraft): void
{
   const index = cell.runs.indexOf(run);

   if(index >= 0) {
      cell.runs.splice(index, 1);
   }

   removeIfEmpty(draft, cell);
}

export function deleteRow(draft: RichTitleDraft, row: number): void {
   draft.rows.splice(row, 1);
   draft.cells = draft.cells.filter(c => c.row !== row);

   for(const cell of draft.cells) {
      if(cell.row > row) {
         cell.row--;
      }
      else if(cell.row + cell.rowSpan > row) {
         cell.rowSpan--;
      }
   }
}

export function deleteColumn(draft: RichTitleDraft, col: number): void {
   draft.columns.splice(col, 1);
   draft.cells = draft.cells.filter(c => c.col !== col);

   for(const cell of draft.cells) {
      if(cell.col > col) {
         cell.col--;
      }
      else if(cell.col + cell.colSpan > col) {
         cell.colSpan--;
      }
   }
}

function blocked(draft: RichTitleDraft, cell: RichTitleCellDraft, row: number, col: number)
   : boolean
{
   return draft.cells.some(c => c !== cell && c.runs.length > 0 && covers(c, row, col));
}

export function maxColSpan(draft: RichTitleDraft, cell: RichTitleCellDraft): number {
   let span = 1;

   for(let c = cell.col + 1; c < draft.columns.length; c++) {
      let free = true;

      for(let r = cell.row; r < cell.row + cell.rowSpan; r++) {
         free = free && !blocked(draft, cell, r, c);
      }

      if(!free) {
         break;
      }

      span++;
   }

   return span;
}

export function maxRowSpan(draft: RichTitleDraft, cell: RichTitleCellDraft): number {
   let span = 1;

   for(let r = cell.row + 1; r < draft.rows.length; r++) {
      let free = true;

      for(let c = cell.col; c < cell.col + cell.colSpan; c++) {
         free = free && !blocked(draft, cell, r, c);
      }

      if(!free) {
         break;
      }

      span++;
   }

   return span;
}

export function capMessage(kind: "rows" | "columns" | "runs"): string {
   switch(kind) {
   case "rows":
      return "_#(js:A title can have at most 6 rows.)";
   case "columns":
      return "_#(js:A title can have at most 4 columns.)";
   default:
      return "_#(js:A cell can have at most 12 runs.)";
   }
}
