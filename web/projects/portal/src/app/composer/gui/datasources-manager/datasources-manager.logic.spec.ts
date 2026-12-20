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
import {
   chipText, computeColumns, isInlinePanel, modelCountText, parentPath, sortRows, statusFromServer,
   tableWidth, totalModelCount, typeSplit
} from "./datasources-manager.logic";

function info(name: string, folder: boolean, createdDate = 0): DataSourceInfo {
   return {
      name, path: name, type: { name: folder ? "DATA_SOURCE_FOLDER" : "DATABASE", label: "x" },
      createdBy: "", createdDate, createdDateLabel: "", dateFormat: "", editable: true, deletable: true
   };
}

describe("datasources manager layout", () => {
   it("should compute T and the panel mode from E", () => {
      expect(isInlinePanel(1100)).toBe(true);
      expect(isInlinePanel(1099)).toBe(false);
      expect(tableWidth(1189)).toBe(821);
      expect(tableWidth(1100)).toBe(732);
      expect(tableWidth(900)).toBe(852);
   });

   it("should match the worked examples at E 1189, 1100 and 900", () => {
      const e1189 = computeColumns(tableWidth(1189), false, false);
      expect(e1189.columns).toEqual(["type", "status", "createdBy"]);
      expect(e1189.name).toBe(341);
      expect(computeColumns(tableWidth(1189), false, true).name).toBe(313);

      expect(computeColumns(tableWidth(1100), false, false).name).toBe(252);
      expect(computeColumns(tableWidth(1100), false, true).name).toBe(224);

      const e900 = computeColumns(tableWidth(900), false, false);
      expect(e900.columns).toEqual(["type", "status", "createdBy", "created"]);
      expect(e900.name).toBe(232);
      expect(computeColumns(tableWidth(900), false, true).name).toBe(204);
   });

   it("should follow the column-drop table", () => {
      expect(computeColumns(848, false, true).columns).toContain("created");
      expect(computeColumns(847, false, true).columns).not.toContain("created");
      expect(computeColumns(708, false, true).columns).toContain("createdBy");
      expect(computeColumns(707, false, true).columns).not.toContain("createdBy");
      expect(computeColumns(608, false, true).columns).toContain("type");
      expect(computeColumns(607, false, true).columns).not.toContain("type");
      expect(computeColumns(507, false, true).columns).toEqual(["status"]);
   });

   it("should keep visibility independent of the checkbox column", () => {
      for(let t = 400; t < 1300; t += 7) {
         expect(computeColumns(t, false, true).columns).toEqual(computeColumns(t, false, false).columns);
      }
   });

   it("should never shrink Name below 200 and Status below 160", () => {
      for(let t = 420; t < 1300; t += 5) {
         const layout = computeColumns(t, false, true);
         expect(layout.name).toBeGreaterThanOrEqual(200);
         expect(layout.status).toBeGreaterThanOrEqual(160);
      }

      expect(computeColumns(420, false, true).status).toBe(160);
   });

   it("should show Location in search results only from T 1008", () => {
      expect(computeColumns(1007, true, true).columns).not.toContain("location");
      expect(computeColumns(1008, true, true).columns).toContain("location");
      expect(computeColumns(1200, false, true).columns).not.toContain("location");
   });
});

describe("datasources manager sort", () => {
   const rows = () => [
      { info: info("beta", false, 20), folder: false, status: statusFromServer({ connected: true, message: "ok" }) },
      { info: info("Zeta", true), folder: true },
      { info: info("alpha", false, 30), folder: false, status: statusFromServer({ connected: false, message: "no" }) },
      { info: info("Alpha folder", true), folder: true },
      { info: info("gamma", false, 10), folder: false, status: statusFromServer(null) }
   ];

   it("should sort Name case-insensitively with folders first in both directions", () => {
      const asc = sortRows(rows(), "name", "asc").map(r => r.info.name);
      expect(asc).toEqual(["Alpha folder", "Zeta", "alpha", "beta", "gamma"]);
      const desc = sortRows(rows(), "name", "desc").map(r => r.info.name);
      expect(desc).toEqual(["Zeta", "Alpha folder", "gamma", "beta", "alpha"]);
   });

   it("should sort Created by the timestamp", () => {
      const asc = sortRows(rows(), "created", "asc").filter(r => !r.folder).map(r => r.info.name);
      expect(asc).toEqual(["gamma", "beta", "alpha"]);
   });

   it("should order Status ascending as Failed, Not tested, Connected", () => {
      const asc = sortRows(rows(), "status", "asc").filter(r => !r.folder).map(r => r.info.name);
      expect(asc).toEqual(["alpha", "gamma", "beta"]);
   });

   it("should sort a source being tested as Not tested", () => {
      const list = rows();
      list[0].status = { state: "testing", message: "" };
      const asc = sortRows(list, "status", "asc").filter(r => !r.folder).map(r => r.info.name);
      expect(asc[0]).toBe("alpha");
      expect(asc[2]).not.toBe("beta");
   });
});

describe("datasources manager helpers", () => {
   it("should treat a missing status as Not tested and keep the server text verbatim", () => {
      expect(statusFromServer(null).state).toBe("untested");
      expect(statusFromServer(undefined).state).toBe("untested");
      expect(statusFromServer({ connected: true, message: "Last connected 2026-12-09" }))
         .toEqual({ state: "connected", message: "Last connected 2026-12-09" });
      expect(statusFromServer({ connected: false, message: "connection error: ora-12541" }).state)
         .toBe("failed");
   });

   it("should collapse the server's block breaks in the chip text only", () => {
      expect(chipText("connection error: x\n\nat 2026-12-09 16:02:37"))
         .toBe("connection error: x at 2026-12-09 16:02:37");
   });

   it("should build the type split with plural forms and omit zero counts", () => {
      const format = { source: "{0} source", sources: "{0} sources", folder: "{0} folder",
         folders: "{0} folders" };
      expect(typeSplit(1, 1, format)).toBe("1 source, 1 folder");
      expect(typeSplit(2, 0, format)).toBe("2 sources");
      expect(typeSplit(0, 1, format)).toBe("1 folder");
      expect(typeSplit(0, 3, format)).toBe("3 folders");
   });

   it("should fill the catalog's %s$0 placeholder as well as {0}", () => {
      const format = { source: "%s$0 source", sources: "%s$0 sources", folder: "%s$0 folder",
         folders: "%s$0 folders" };
      expect(typeSplit(1, 2, format)).toBe("1 source, 2 folders");
      expect(modelCountText({ views: 1, models: 2, vpms: 0 }, {
         view: "%s$0 view", views: "%s$0 views", model: "%s$0 model", models: "%s$0 models",
         vpm: "%s$0 VPM", vpms: "%s$0 VPMs" })).toBe("1 view, 2 models");
   });

   it("should find the parent folder path", () => {
      expect(parentPath("a/b/c")).toBe("a/b");
      expect(parentPath("a")).toBe("");
   });
});

describe("model counts", () => {
   const forms = {
      view: "{0} view", views: "{0} views", model: "{0} model", models: "{0} models",
      vpm: "{0} VPM", vpms: "{0} VPMs"
   };

   it("should list the nonzero kinds in order with the singular for 1 only", () => {
      expect(modelCountText({ views: 1, models: 2, vpms: 1 }, forms)).toBe("1 view, 2 models, 1 VPM");
      expect(modelCountText({ views: 0, models: 2, vpms: 0 }, forms)).toBe("2 models");
      expect(modelCountText({ views: 12, models: 120, vpms: 15 }, forms))
         .toBe("12 views, 120 models, 15 VPMs");
      expect(modelCountText({ views: 1, models: 0, vpms: 0 }, forms)).toBe("1 view");
   });

   it("should show nothing for no counts, zero counts or unknown counts", () => {
      expect(modelCountText(null, forms)).toBe("");
      expect(modelCountText({ views: 0, models: 0, vpms: 0 }, forms)).toBe("");
      expect(modelCountText({ views: null, models: null, vpms: null }, forms)).toBe("");
   });

   it("should total the known counts, and report unknown when none is known", () => {
      expect(totalModelCount({ views: 1, models: null, vpms: 2 })).toBe(3);
      expect(totalModelCount({ views: 0, models: 0, vpms: 0 })).toBe(0);
      expect(totalModelCount({ views: null, models: null, vpms: null })).toBeNull();
      expect(totalModelCount(null)).toBeNull();
   });
});
