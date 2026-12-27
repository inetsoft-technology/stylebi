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

export type DateFieldDensity = "compact" | "comfortable" | "dense";
export type PanelLayout = "two" | "one" | "narrow";

export interface DensityMetrics {
   /** closed box height */
   boxHeight: number;
   cellWidth: number;
   cellHeight: number;
   /** quick-range row, chip excluded */
   rowHeight: number;
}

const FINE: {[d: string]: DensityMetrics} = {
   compact: {boxHeight: 26, cellWidth: 30, cellHeight: 32, rowHeight: 24},
   comfortable: {boxHeight: 30, cellWidth: 34, cellHeight: 40, rowHeight: 30},
   dense: {boxHeight: 20, cellWidth: 28, cellHeight: 28, rowHeight: 24}
};

/** Coarse pointer: 40x40 cells and 44px rows (--inet-control-height-touch). */
export const TOUCH_CELL = 40;
export const TOUCH_ROW = 44;

export function normalizeDensity(density: string | null | undefined): DateFieldDensity {
   return density === "comfortable" || density === "dense" ? density : "compact";
}

export function densityMetrics(density: string | null | undefined, coarse = false): DensityMetrics {
   const m = {...FINE[normalizeDensity(density)]};

   if(coarse) {
      m.cellWidth = TOUCH_CELL;
      m.cellHeight = TOUCH_CELL;
      m.rowHeight = TOUCH_ROW;
   }

   return m;
}

/** 2 borders + 16 body padding */
const FRAME = 18;
const COLUMN = 140;
/** the column shows at most eight rows: seven that scroll and the pinned Custom range */
export const COLUMN_VISIBLE_ROWS = 8;
const GAP = 12;
const SECOND_MONTH_EXTRA = 29;

export function monthWidth(cellWidth: number): number {
   return 7 * cellWidth;
}

/**
 * The panel width: W = 2 + 16 + 140 + 12 + M with a quick-ranges column, 2 + 16 + M without,
 * where M is one month (7 cells) or two months (2 x month + 29).
 */
export function panelWidth(cellWidth: number, months: 1 | 2, column: boolean): number {
   const m = months === 2 ? 2 * monthWidth(cellWidth) + SECOND_MONTH_EXTRA : monthWidth(cellWidth);
   return FRAME + (column ? COLUMN + GAP : 0) + m;
}

export interface LayoutInput {
   viewportWidth: number;
   density?: string | null;
   coarse?: boolean;
   /** Date range mode (two months possible) */
   range: boolean;
   /** the quick-ranges column is drawn (at least one built-in on) */
   column: boolean;
}

export interface LayoutResult {
   layout: PanelLayout;
   months: 1 | 2;
   /** the quick-ranges column beside the months */
   column: boolean;
   /** the quick ranges as chips above one month (narrow layout) */
   chips: boolean;
   width: number;
   cellWidth: number;
}

/**
 * Layout by room: (1) two months plus the column when its width is at most the viewport width
 * minus 16px; (2) one month plus the column when only that fits; (3) narrow: one month with the
 * chips above it, the viewport width minus 16px wide (a phone). A Single date panel and a panel
 * without a column have no chips: one month, or two when the range panel fits.
 */
export function layoutByRoom(input: LayoutInput): LayoutResult {
   const metrics = densityMetrics(input.density, input.coarse);
   const room = input.viewportWidth - 16;
   const cell = metrics.cellWidth;
   const column = input.range && input.column;

   if(input.range) {
      const two = panelWidth(cell, 2, column);

      if(two <= room) {
         return {layout: "two", months: 2, column, chips: false, width: two, cellWidth: cell};
      }
   }

   const one = panelWidth(cell, 1, column);

   if(one <= room) {
      return {layout: "one", months: 1, column, chips: false, width: one, cellWidth: cell};
   }

   if(column) {
      return {layout: "narrow", months: 1, column: false, chips: true, width: Math.max(room, 0),
              cellWidth: cell};
   }

   // no column and no room: the panel is limited to the viewport
   return {layout: "one", months: 1, column: false, chips: false, width: Math.max(room, 0),
           cellWidth: cell};
}

/** Height of one month body: heading 32 + weekday row 24 + six week rows. */
export function monthBodyHeight(cellHeight: number): number {
   return 56 + 6 * cellHeight;
}

/** Height of the column: 56 + its rows (Custom range included), at most eight of them. */
export function columnBodyHeight(rowHeight: number, rows: number = COLUMN_VISIBLE_ROWS): number {
   return 56 + Math.min(rows, COLUMN_VISIBLE_ROWS) * rowHeight;
}

/** The footer: 1 hairline + 16 padding + 26 row one + 4 + 16 message line, plus a wrapped row. */
export function footerHeight(coarse: boolean, buttonsWrapped: boolean): number {
   const row = coarse ? TOUCH_ROW : 26;
   return 1 + 16 + row + 4 + 16 + (buttonsWrapped ? row + 8 : 0);
}
