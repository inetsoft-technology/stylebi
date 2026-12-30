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
import { DataSourceInfo } from "../../../portal/data/model/data-source-info";

/** The states of a status chip. */
export type StatusState = "connected" | "failed" | "untested" | "testing";

export interface StatusView {
   state: StatusState;
   message: string;
}

export type ColumnId = "type" | "status" | "createdBy" | "created" | "location";
export type SortKey = "name" | "type" | "status" | "createdBy" | "created";
export type SortDirection = "asc" | "desc";

export const PAGE_PADDING = 24;
export const PANEL_WIDTH = 320;
export const INLINE_PANEL_MIN_E = 1100;
export const COLUMN_WIDTH = {
   type: 100, status: 248, createdBy: 100, created: 140, menu: 32, checkbox: 28, location: 160
};
export const NAME_MIN = 200;
export const STATUS_MIN = 160;
export const TEST_TIMEOUT_MS = 60000;

/** The inline panel is shown from E 1100; below it the panel is an overlay. */
export function isInlinePanel(paneWidth: number): boolean {
   return paneWidth >= INLINE_PANEL_MIN_E;
}

/** T: the table width. */
export function tableWidth(paneWidth: number): number {
   return paneWidth - 2 * PAGE_PADDING - (isInlinePanel(paneWidth) ? PANEL_WIDTH : 0);
}

export interface ColumnLayout {
   /** The columns shown after Name, in order. */
   columns: ColumnId[];
   /** Width of Name, which absorbs the rest. */
   name: number;
   status: number;
   /** The cell widths, for the columns shown. */
   widths: { [id: string]: number };
}

/** One column after Name of a column set. */
export interface ColumnDef {
   id: ColumnId;
   /** The width the column holds before any shrinking; it is also what the threshold counts. */
   width: number;
   /** A column that never drops and shrinks to this width when the table is too narrow. */
   shrinkTo?: number;
   /** The column only exists in this mode of the page. */
   onlyWhen?: "searching";
}

/**
 * The columns of a page. `keep` lists them in the order they stay: the first is dropped last. A
 * column shows when T >= NAME_MIN + the widths of the columns up to and including it in `keep` +
 * the kebab + the checkbox column. `display` is the order left to right.
 */
export interface ColumnSet {
   keep: ColumnDef[];
   display: ColumnId[];
}

/**
 * The Data Sources set: Created drops first (T 848), then Created by (708), then Type (608);
 * Status stays and shrinks toward 160; Location is added while searching (T 1008).
 */
export const DATA_SOURCE_COLUMNS: ColumnSet = {
   keep: [
      { id: "status", width: COLUMN_WIDTH.status, shrinkTo: STATUS_MIN },
      { id: "type", width: COLUMN_WIDTH.type },
      { id: "createdBy", width: COLUMN_WIDTH.createdBy },
      { id: "created", width: COLUMN_WIDTH.created },
      { id: "location", width: COLUMN_WIDTH.location, onlyWhen: "searching" }
   ],
   display: ["type", "status", "createdBy", "created", "location"]
};

/**
 * The worksheet and dashboard set: Created by shows at T 360, Modified (the id "created") at T 500
 * and Location while searching at T 660. There is no Type or Status.
 */
export const WORKSHEET_COLUMNS: ColumnSet = {
   keep: [
      { id: "createdBy", width: COLUMN_WIDTH.createdBy },
      { id: "created", width: COLUMN_WIDTH.created },
      { id: "location", width: COLUMN_WIDTH.location, onlyWhen: "searching" }
   ],
   display: ["createdBy", "created", "location"]
};

/**
 * The dashboard set: the worksheet set without Location (a search is a name filter of the shown
 * folder), so Created by shows at T 360 and Modified at T 500.
 */
export const DASHBOARD_COLUMNS: ColumnSet = {
   keep: WORKSHEET_COLUMNS.keep.filter(def => def.id !== "location"),
   display: ["createdBy", "created"]
};

/** The Library set: Name only (Name never drops), and Location while searching. */
export const LIBRARY_COLUMNS: ColumnSet = {
   keep: WORKSHEET_COLUMNS.keep.filter(def => def.id === "location"),
   display: ["location"]
};

/**
 * The column-drop table. Visibility is always computed as if the checkbox column were present
 * (T is the full table width), so no column appears when the checkbox column is shown or
 * hidden; with the checkbox column hidden, Name absorbs its width.
 */
export function computeColumns(t: number, searching: boolean, checkboxShown: boolean,
                               set: ColumnSet = DATA_SOURCE_COLUMNS): ColumnLayout
{
   const shown = new Set<ColumnId>();
   let threshold = NAME_MIN + COLUMN_WIDTH.menu + COLUMN_WIDTH.checkbox;
   let shrinking: ColumnDef = null;

   for(const def of set.keep) {
      if(def.onlyWhen === "searching" && !searching) {
         continue;
      }

      threshold += def.width;

      if(def.shrinkTo != null) {
         shrinking = def;
         shown.add(def.id);
      }
      else if(t >= threshold) {
         shown.add(def.id);
      }
   }

   const columns = set.display.filter(id => shown.has(id));
   const widths: { [id: string]: number } = {};
   const defs = set.keep.filter(def => shown.has(def.id));

   // below the Status threshold (T 508) Status shrinks toward 160 and the chip ellipsizes
   const fixedWithoutStatus = defs.filter(def => def !== shrinking)
      .reduce((sum, def) => sum + def.width, 0) + COLUMN_WIDTH.menu + COLUMN_WIDTH.checkbox;
   let status = shrinking ? shrinking.width : 0;

   if(shrinking && t - fixedWithoutStatus - status < NAME_MIN) {
      status = Math.max(shrinking.shrinkTo, t - fixedWithoutStatus - NAME_MIN);
   }

   for(const def of defs) {
      widths[def.id] = def === shrinking ? status : def.width;
   }

   const used = fixedWithoutStatus + status - (checkboxShown ? 0 : COLUMN_WIDTH.checkbox);
   const name = Math.max(NAME_MIN, t - used);

   return { columns, name, status, widths };
}

export function statusRank(state: StatusState): number {
   // a source being tested sorts as Not tested
   switch(state) {
   case "failed": return 0;
   case "connected": return 2;
   default: return 1;
   }
}

export interface SortableRow {
   info: DataSourceInfo;
   folder: boolean;
   status?: StatusView;
   /** A pinned row (the Private folder) stays first in every sort and direction. */
   pinned?: boolean;
}

/** How a page reads the date that its "created" column sorts by; Data Sources: created. */
export type DateOf = (info: DataSourceInfo) => number;

function compareText(a: string, b: string): number {
   return (a ?? "").toLowerCase().localeCompare((b ?? "").toLowerCase());
}

/** Folders first in every sort and direction; Name case-insensitive; Created by timestamp. */
export function sortRows<T extends SortableRow>(rows: T[], key: SortKey, direction: SortDirection,
                                                dateOf: DateOf = info => info.createdDate): T[]
{
   const sign = direction === "asc" ? 1 : -1;
   const compare = (a: T, b: T): number => {
      let result = 0;

      switch(key) {
      case "type":
         result = compareText(a.info.type?.label, b.info.type?.label);
         break;
      case "status":
         result = statusRank(a.status?.state ?? "untested") - statusRank(b.status?.state ?? "untested");
         break;
      case "createdBy":
         result = compareText(a.info.createdBy, b.info.createdBy);
         break;
      case "created":
         result = (dateOf(a.info) ?? 0) - (dateOf(b.info) ?? 0);
         break;
      default:
         result = compareText(a.info.name, b.info.name);
      }

      if(result === 0 && key !== "name") {
         return compareText(a.info.name, b.info.name);
      }

      return result * sign;
   };

   const pinned = rows.filter(row => row.pinned);
   const folders = rows.filter(row => row.folder && !row.pinned).sort((a, b) =>
      key === "name" ? compare(a, b) : compareText(a.info.name, b.info.name) * sign);
   const others = rows.filter(row => !row.folder).sort(compare);
   return pinned.concat(folders, others);
}

/** The status the server reports, or Not tested when it reports none. */
export function statusFromServer(status: { connected: boolean, message: string } | null | undefined): StatusView {
   if(!status) {
      return { state: "untested", message: "_#(js:Not tested)" };
   }

   return { state: status.connected ? "connected" : "failed", message: status.message ?? "" };
}

/** The chip text: the server's "\n\n" block is collapsed to one space. */
export function chipText(message: string): string {
   return (message ?? "").replace(/\s*\n\s*\n\s*/g, " ").replace(/\s*\n\s*/g, " ").trim();
}

export function statusIcon(state: StatusState): string {
   switch(state) {
   case "connected": return "submit-icon";
   case "failed": return "alert-circle-icon";
   case "testing": return "loading-icon--spin";
   default: return "help-question-mark-icon";
   }
}

export function parentPath(path: string): string {
   const index = (path ?? "").lastIndexOf("/");
   return index < 0 ? "" : path.substring(0, index);
}

/** The data source editor kind the type opens. */
export function editorKindOf(info: DataSourceInfo): "database" | "xmla" | "datasource" {
   switch(info.type?.name) {
   case "DATABASE": return "database";
   case "XMLA_SOURCE": return "xmla";
   default: return "datasource";
   }
}

export function isFolderInfo(info: DataSourceInfo): boolean {
   // "FOLDER" is a worksheet or dashboard folder
   return info?.type?.name === "DATA_SOURCE_FOLDER" || info?.type?.name === "FOLDER";
}

/**
 * A raw time from the server as YYYY-MM-DD HH:mm:ss in the browser's time zone; a time that is
 * missing or not after 0 is blank.
 */
export function formatRawTime(time: number | null | undefined): string {
   if(time == null || !(time > 0)) {
      return "";
   }

   const date = new Date(time);
   const two = (n: number) => (n < 10 ? "0" : "") + n;
   return date.getFullYear() + "-" + two(date.getMonth() + 1) + "-" + two(date.getDate()) + " "
      + two(date.getHours()) + ":" + two(date.getMinutes()) + ":" + two(date.getSeconds());
}

/**
 * Put a count into a message. The catalog hands a "{0}" placeholder to the client as "%s$0", so
 * both forms are replaced.
 */
export function fillCount(template: string, n: number): string {
   return template.replace(/\{0\}|%s(\$0)?/g, String(n));
}

/** "1 source, 1 folder", "2 sources", "1 folder"; a zero count is omitted. */
export function typeSplit(sources: number, folders: number,
                          format: { source: string, sources: string, folder: string, folders: string }): string
{
   const parts: string[] = [];

   if(sources > 0) {
      parts.push(fillCount(sources === 1 ? format.source : format.sources, sources));
   }

   if(folders > 0) {
      parts.push(fillCount(folders === 1 ? format.folder : format.folders, folders));
   }

   return parts.join(", ");
}

/** The number of physical views, logical models and VPMs of a database; null is unknown. */
export interface ModelCountsView {
   views: number | null;
   models: number | null;
   vpms: number | null;
}

export interface CountForms {
   view: string;
   views: string;
   model: string;
   models: string;
   vpm: string;
   vpms: string;
}

/** The total of the known counts, or null when no count is known. */
export function totalModelCount(counts: ModelCountsView | null): number | null {
   if(!counts || (counts.views == null && counts.models == null && counts.vpms == null)) {
      return null;
   }

   return (counts.views ?? 0) + (counts.models ?? 0) + (counts.vpms ?? 0);
}

/**
 * "1 view, 2 models, 1 VPM": the nonzero kinds in the order views, models, VPMs; a count of 1 is
 * singular and every other count plural.
 */
export function modelCountText(counts: ModelCountsView | null, forms: CountForms): string {
   if(!counts) {
      return "";
   }

   const parts: string[] = [];
   const add = (n: number | null, one: string, many: string) => {
      if(n != null && n > 0) {
         parts.push(fillCount(n === 1 ? one : many, n));
      }
   };

   add(counts.views, forms.view, forms.views);
   add(counts.models, forms.model, forms.models);
   add(counts.vpms, forms.vpm, forms.vpms);
   return parts.join(", ");
}
