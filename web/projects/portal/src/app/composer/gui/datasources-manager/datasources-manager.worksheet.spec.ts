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

/**
 * Bug #84831 step 2: the column set, the sort, the dates and the row mapping of the Data
 * Worksheets page, and the message keys its texts need.
 */
import { readFileSync } from "fs";
import { resolve } from "path";
import { fileURLToPath } from "url";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { AssetConstants } from "../../../common/data/asset-constants";
import { WorksheetBrowserInfo } from "../../../portal/data/model/worksheet-browser-info";
import {
   computeColumns, formatRawTime, isFolderInfo, sortRows, WORKSHEET_COLUMNS
} from "./datasources-manager.logic";
import {
   locationOf, PRIVATE_LOCATION, toWorksheetRow, WORKSHEET_PROFILE, worksheetCreatedText, worksheetDateText, worksheetIcon,
   WorksheetRowInfo
} from "./worksheet-strategy";

const RAW = 1705446452789;

function item(overrides: Partial<WorksheetBrowserInfo> = {}): WorksheetBrowserInfo {
   return {
      name: "ws", path: "ws", type: AssetType.WORKSHEET, scope: 1, description: "", id: "1^2^__NULL__^ws^host-org",
      createdBy: "Admin User", createdDate: RAW, createdDateLabel: "", modifiedDate: RAW,
      dateFormat: "", modifiedDateLabel: "", editable: true, deletable: true, materialized: false,
      canMaterialize: false, canWorksheet: true, workSheetType: 0, ...overrides
   };
}

function row(info: WorksheetBrowserInfo) {
   const mapped = toWorksheetRow(info);
   return { info: mapped, folder: isFolderInfo(mapped), pinned: mapped.privateFolder };
}

describe("worksheet column set (Name, Created by, Modified)", () => {
   const at = (t: number, searching = true) =>
      computeColumns(t, searching, true, WORKSHEET_COLUMNS).columns;

   it("should show Created by at T 360, Modified at 500 and Location at 660 while searching", () => {
      expect(at(359)).toEqual([]);
      expect(at(360)).toEqual(["createdBy"]);
      expect(at(499)).toEqual(["createdBy"]);
      expect(at(500)).toEqual(["createdBy", "created"]);
      expect(at(659)).toEqual(["createdBy", "created"]);
      expect(at(660)).toEqual(["createdBy", "created", "location"]);
      expect(at(900, false)).toEqual(["createdBy", "created"]);
   });

   it("should drop Location, then Modified, then Created by, and never shrink Name", () => {
      let previous = at(900).length;

      for(let t = 900; t >= 0; t--) {
         const layout = computeColumns(t, true, true, WORKSHEET_COLUMNS);
         expect(layout.columns.length).toBeLessThanOrEqual(previous);
         expect(layout.name).toBeGreaterThanOrEqual(200);
         previous = layout.columns.length;
      }
   });

   it("should follow the pane widths of the issue (drawer 408 / 548 / 708, inline 1100)", () => {
      // T = pane - 48 in the drawer, pane - 48 - 320 from 1100
      const t = (pane: number) => pane >= 1100 ? pane - 48 - 320 : pane - 48;
      expect(at(t(407))).toEqual([]);
      expect(at(t(408))).toEqual(["createdBy"]);
      expect(at(t(547))).toEqual(["createdBy"]);
      expect(at(t(548))).toEqual(["createdBy", "created"]);
      expect(at(t(707))).toEqual(["createdBy", "created"]);
      expect(at(t(708))).toEqual(["createdBy", "created", "location"]);
      expect(at(t(1100), false)).toEqual(["createdBy", "created"]);
   });
});

describe("worksheet dates", () => {
   const pad = (n: number) => (n < 10 ? "0" : "") + n;

   it("should format a raw time as YYYY-MM-DD HH:mm:ss in the browser's zone", () => {
      const d = new Date(RAW);
      const expected = d.getFullYear() + "-" + pad(d.getMonth() + 1) + "-" + pad(d.getDate()) + " " +
         pad(d.getHours()) + ":" + pad(d.getMinutes()) + ":" + pad(d.getSeconds());
      expect(formatRawTime(RAW)).toBe(expected);
      expect(formatRawTime(RAW)).toMatch(/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/);
   });

   it("should show the same moment as the UTC string in a UTC zone and shifted in another", () => {
      const offset = new Date(RAW).getTimezoneOffset();
      const utc = new Date(RAW - offset * 60000).toISOString().replace("T", " ").substring(0, 19);
      // the formatter is the local-time string of the moment: UTC time shifted by the zone offset
      expect(formatRawTime(RAW)).toBe(utc);

      if(offset === 0) {
         expect(formatRawTime(RAW)).toBe("2024-01-16 23:47:32");
      }
   });

   it("should show blank for -1, 0, null and undefined", () => {
      for(const time of [-1, 0, null, undefined]) {
         expect(formatRawTime(time)).toBe("");
      }
   });

   it("should show the same text for a worksheet and a dashboard row with the same raw time", () => {
      expect(formatRawTime(RAW)).toBe(formatRawTime(item({ modifiedDate: RAW }).modifiedDate));
   });

   it("should show blank Modified and Created for the Private folder whatever the data says", () => {
      const priv = item({ name: "Private Data Worksheet", path: "/", scope: AssetConstants.USER_SCOPE,
         type: AssetType.FOLDER, id: "", createdBy: "someone" });
      const mapped = toWorksheetRow(priv);
      expect(mapped.privateFolder).toBe(true);
      expect(worksheetDateText(mapped)).toBe("");
      expect(worksheetCreatedText(mapped)).toBe("");
      expect(worksheetDateText(toWorksheetRow(item()))).toBe(formatRawTime(RAW));
   });
});

describe("worksheet rows", () => {
   it("should keep the Private folder first in every sort and direction, then folders, then items", () => {
      const rows = [
         row(item({ name: "b", path: "b" })),
         row(item({ name: "Examples", path: "Examples", type: AssetType.FOLDER })),
         row(item({ name: "Private Data Worksheet", path: "/", scope: AssetConstants.USER_SCOPE,
            type: AssetType.FOLDER, id: "" })),
         row(item({ name: "a", path: "a", createdBy: "Zed", modifiedDate: 5 }))
      ];

      for(const key of <("name" | "createdBy" | "created")[]> ["name", "createdBy", "created"]) {
         for(const direction of <("asc" | "desc")[]> ["asc", "desc"]) {
            const sorted = sortRows(rows, key, direction, info => (<WorksheetRowInfo> info).modifiedDate);
            expect(sorted[0].info.name).toBe("Private Data Worksheet");
            expect(sorted[1].info.name).toBe("Examples");
            expect(sorted.slice(2).every(r => !r.folder)).toBe(true);
         }
      }
   });

   it("should sort Modified by the modified date and Name ascending by default", () => {
      const rows = [row(item({ name: "new", path: "new", modifiedDate: 20 })),
         row(item({ name: "old", path: "old", modifiedDate: 10 }))];
      const dateOf = (info: any) => info.modifiedDate;
      expect(sortRows(rows, "created", "asc", dateOf).map(r => r.info.name)).toEqual(["old", "new"]);
      expect(sortRows(rows, "created", "desc", dateOf).map(r => r.info.name)).toEqual(["new", "old"]);
      expect(sortRows(rows, "name", "asc", dateOf).map(r => r.info.name)).toEqual(["new", "old"]);
   });

   it("should name the icon by the kind, as the tree does", () => {
      const icon = (o: Partial<WorksheetBrowserInfo>) => worksheetIcon(toWorksheetRow(item(o)));
      expect(icon({})).toBe("worksheet-icon");
      expect(icon({ materialized: true })).toBe("materialized-worksheet-icon");
      expect(icon({ type: AssetType.FOLDER })).toBe("folder-icon");
      expect(icon({ workSheetType: AssetConstants.VARIABLE_ASSET })).toBe("variable-icon");
      expect(icon({ workSheetType: AssetConstants.CONDITION_ASSET })).toBe("condition-icon");
      expect(icon({ workSheetType: AssetConstants.NAMED_GROUP_ASSET })).toBe("grouping-icon");
      expect(icon({ workSheetType: AssetConstants.DATE_RANGE_ASSET })).toBe("date-range-icon");
   });

   it("should carry the display name of the creator and the flags of the listing", () => {
      const mapped = toWorksheetRow(item({ createdBy: "Jane Doe", editable: false, deletable: true }));
      expect(mapped.createdBy).toBe("Jane Doe");
      expect(mapped.editable).toBe(false);
      expect(mapped.deletable).toBe(true);
   });

   it("should key the rows of the Private scope by a location that carries its name", () => {
      expect(locationOf(AssetConstants.USER_SCOPE, "/")).toBe(PRIVATE_LOCATION);
      expect(locationOf(AssetConstants.USER_SCOPE, "sub/ws")).toBe(PRIVATE_LOCATION + "/sub/ws");
      expect(locationOf(AssetConstants.GLOBAL_SCOPE, "Examples/ws")).toBe("Examples/ws");
      expect(locationOf(AssetConstants.GLOBAL_SCOPE, "/")).toBe("");
   });
});

describe("message keys of the Data Worksheets page", () => {
   // the spec file is community/web/projects/portal/src/app/composer/gui/datasources-manager/...
   const here = fileURLToPath(import.meta.url);
   const file = resolve(here, "../../../../../../../../../core/src/main/resources/inetsoft/util/srinter.properties");
   const keys = new Set(readFileSync(file, "utf8").split(/\r?\n/)
      .filter(line => line && !line.startsWith("#") && line.includes("="))
      .map(line => line.substring(0, line.search(/(?<!\\)=/)).replace(/\\(.)/g, "$1")));

   const needed = [
      "Data Worksheets", "Browse, open and organize the data worksheets your dashboards use.",
      "New data worksheet", "Search data worksheets", "Only you", "Select a data worksheet",
      "See its details here.", "Show Info", "You don't have permission to change this item",
      "You don't have permission to delete this item",
      "You don't have permission to create data worksheets here", "No data worksheets yet",
      "Create a data worksheet to prepare data for your dashboards.",
      "No data worksheets you can access", "Could not load data worksheets",
      "The folder is no longer available", "Kind",
      // reused
      "Open", "Modified", "Note", "Info", "Library", "common.tree.renameForbidden",
      "common.tree.deleteSelected", "common.tree.removeFolder", "repository.tree.renameForbidden"
   ];

   it("should have an entry for every text of the page", () => {
      expect(needed.filter(key => !keys.has(key))).toEqual([]);
   });

   it("should have an entry for every literal of the worksheet profile", () => {
      const literals = [WORKSHEET_PROFILE.dateHeader, ...Object.values(WORKSHEET_PROFILE.texts)]
         .filter(text => !!text).map(text => text.replace(/^_#\(js:(.*)\)$/, "$1"));
      expect(literals.filter(key => !keys.has(key))).toEqual([]);
   });
});
