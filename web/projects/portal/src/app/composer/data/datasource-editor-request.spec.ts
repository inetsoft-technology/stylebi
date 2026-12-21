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
import { Tool } from "../../../../../shared/util/tool";
import {
   buildDatasourceEditorRequest, DatasourceEditorOptions, describeDatasourceEditor,
   infoTargetPath, INFO_TAB_KEY, isDatasourceEditorDeleted, parseDatasourceEditorNavigation,
   retargetDatasourceEditorRequest
} from "./datasource-editor-request";

describe("datasource editor requests", () => {
   it("should build the route parameters of the Portal routes", () => {
      const request = buildDatasourceEditorRequest(
         { kind: "logicalModel", database: "Sales DB", physicalView: "View", name: "Model",
           create: true, description: "d", folder: "F", parent: "P" });

      expect(request.params).toEqual({
         databasePath: Tool.byteEncode("Sales DB"),
         physicalModelName: "View",
         logicalModelName: "Model",
         create: "true", desc: "d", folder: "F", parent: "P"
      });
   });

   it("should identify one tab per data source path and generate none for a new one", () => {
      const edit = describeDatasourceEditor(
         buildDatasourceEditorRequest({ kind: "datasource", path: "Sales/Orders" }));
      const again = describeDatasourceEditor(
         buildDatasourceEditorRequest({ kind: "xmla", path: "Sales/Orders" }));
      const created = describeDatasourceEditor(
         buildDatasourceEditorRequest({ kind: "datasource", datasourceType: "REST", parentPath: "/" }));

      expect(edit.key).toBe(again.key);
      expect(edit.label).toBe("Orders");
      expect(created.key).toBeNull();
   });

   it("should key models by database, view and name", () => {
      const key = (options: any) =>
         describeDatasourceEditor(buildDatasourceEditorRequest(options)).key;

      expect(key({ kind: "physicalView", database: "A", name: "V" }))
         .not.toBe(key({ kind: "physicalView", database: "B", name: "V" }));
      expect(key({ kind: "logicalModel", database: "A", physicalView: "V1", name: "M" }))
         .not.toBe(key({ kind: "logicalModel", database: "A", physicalView: "V2", name: "M" }));
      expect(key({ kind: "modelBrowser", database: "A" })).toBe("mb:A");
      expect(key({ kind: "vpmBrowser", database: "A" })).toBe("vb:A");
      expect(describeDatasourceEditor(buildDatasourceEditorRequest(
         { kind: "vpm", database: "A", name: "R" })).label).toBe("R");
   });

   it("should read a leave to the listing", () => {
      expect(parseDatasourceEditorNavigation(["/portal/tab/data/datasources"],
         { path: "/", scope: 0 })).toEqual({ type: "exit" });
   });

   it("should read the route navigation of every editor page", () => {
      const kind = (commands: any[], query?: any) => {
         const result = parseDatasourceEditorNavigation(commands, query);
         return result?.type === "open" ? result.request.kind : result?.type;
      };
      const base = "/portal/tab/data/datasources";

      expect(kind([base + "/datasource/new", "REST", "Sales"])).toBe("datasource");
      expect(kind([base + "/datasource/listing", "L", "Sales"])).toBe("datasource");
      expect(kind([base + "/datasource/xmla/new", "Sales"])).toBe("xmla");
      expect(kind([base + "/datasource/xmla/edit", "p"])).toBe("xmla");
      expect(kind([base + "/datasource", "p"])).toBe("datasource");
      expect(kind([base + "/database/new", "Sales"])).toBe("database");
      expect(kind([base + "/database/listing", "L", "Sales"])).toBe("database");
      expect(kind([base + "/database", "db"])).toBe("database");
      expect(kind([base + "/listing", "Sales"])).toBe("listing");
      expect(kind([base + "/database", "db", "physicalModel", "v"])).toBe("physicalView");
      expect(kind([base + "/database", "db", "physicalModel", "v", "logicalModel", "m"])).toBe("logicalModel");
      expect(kind([base + "/database/vpm", "db/vpm"])).toBe("vpm");
      expect(kind([base + "/database/vpms", "db"])).toBe("vpmBrowser");
      expect(kind([base + "/databaseModels"], { databaseName: "db" })).toBe("modelBrowser");
      expect(kind(["/somewhere/else"])).toBeUndefined();
   });

   it("should keep matrix parameters and skip empty ones", () => {
      const result = parseDatasourceEditorNavigation(
         ["/portal/tab/data/datasources/database", "db", "physicalModel", "v",
          { create: true, desc: "d", parent: null }]);

      expect(result.type === "open" && result.request.params).toEqual({
         databasePath: "db", physicalName: "v", create: "true", desc: "d"
      });
   });

   it("should read the chooser's navigation relative to the data tab", () => {
      const result = parseDatasourceEditorNavigation(["datasources/datasource/xmla/new", "Sales"]);

      expect(result.type === "open" && result.request.kind).toBe("xmla");
   });
});

describe("model rename and delete of open editors", () => {
   const build = (o: DatasourceEditorOptions) => buildDatasourceEditorRequest(o);
   const change = (kind: any, name: string, newName: string | null = null, database = "Sales/Orders") =>
      ({ kind, database, name, newName });

   it("should retarget a renamed logical model, and its key follows the new name", () => {
      const request = build({ kind: "logicalModel", database: "Sales/Orders", physicalView: "View",
                              name: "Old" });
      const next = retargetDatasourceEditorRequest(request, change("logicalModel", "Old", "New"));

      expect(describeDatasourceEditor(next).label).toBe("New");
      expect(describeDatasourceEditor(next).key)
         .toBe(describeDatasourceEditor(build({ kind: "logicalModel", database: "Sales/Orders",
                                                physicalView: "View", name: "New" })).key);
      // the old request is not changed
      expect(describeDatasourceEditor(request).label).toBe("Old");
   });

   it("should retarget a renamed physical view and the logical models built on it", () => {
      const view = build({ kind: "physicalView", database: "Sales/Orders", name: "View" });
      const model = build({ kind: "logicalModel", database: "Sales/Orders", physicalView: "View",
                            name: "M" });
      const rename = change("physicalView", "View", "Renamed");

      expect(describeDatasourceEditor(retargetDatasourceEditorRequest(view, rename)).label).toBe("Renamed");
      const next = retargetDatasourceEditorRequest(model, rename);
      expect(describeDatasourceEditor(next).key).toContain("|Renamed|M|");
      expect(describeDatasourceEditor(next).label).toBe("M");
   });

   it("should retarget a renamed VPM", () => {
      const request = build({ kind: "vpm", database: "Sales/Orders", name: "Filter" });
      const next = retargetDatasourceEditorRequest(request, change("vpm", "Filter", "Region"));
      expect(describeDatasourceEditor(next).key).toBe("vpm:Sales/Orders|Region");
   });

   it("should leave other models, other databases and other kinds alone", () => {
      const request = build({ kind: "logicalModel", database: "Sales/Orders", physicalView: "View",
                              name: "Old" });

      expect(retargetDatasourceEditorRequest(request, change("logicalModel", "Other", "X"))).toBeNull();
      expect(retargetDatasourceEditorRequest(request,
         change("logicalModel", "Old", "X", "Sales/Other"))).toBeNull();
      expect(retargetDatasourceEditorRequest(request, change("vpm", "Old", "X"))).toBeNull();
      expect(retargetDatasourceEditorRequest(
         build({ kind: "database", path: "Sales/Orders" }), change("logicalModel", "Old", "X"))).toBeNull();
   });

   it("should find the editors of a deleted model, with its extended models, and no others", () => {
      const model = build({ kind: "logicalModel", database: "Sales/Orders", physicalView: "View",
                            name: "Old" });
      const extended = build({ kind: "logicalModel", database: "Sales/Orders", physicalView: "View",
                              name: "Ext", parent: "Old" });
      const sameNameExtended = build({ kind: "logicalModel", database: "Sales/Orders",
                                       physicalView: "View", name: "Old", parent: "Base" });
      const del = change("logicalModel", "Old");

      expect(isDatasourceEditorDeleted(model, del)).toBe(true);
      expect(isDatasourceEditorDeleted(extended, del)).toBe(true);
      expect(isDatasourceEditorDeleted(sameNameExtended, del)).toBe(false);
      expect(isDatasourceEditorDeleted(model, change("logicalModel", "Old", null, "Sales/Other"))).toBe(false);
      // deleting a physical view leaves the logical models built on it (the server keeps them)
      expect(isDatasourceEditorDeleted(model, change("physicalView", "View"))).toBe(false);
      expect(isDatasourceEditorDeleted(
         build({ kind: "vpm", database: "Sales/Orders", name: "F" }), change("vpm", "F"))).toBe(true);
      expect(isDatasourceEditorDeleted(
         build({ kind: "physicalView", database: "Sales/Orders", name: "View" }),
         change("physicalView", "View"))).toBe(true);
   });
});

describe("extended views and models of a renamed or deleted base", () => {
   // opened the way the model browsers navigate: "Create Extended Model" and the editor's own
   // links; the manager list never shows an extended entry, so it never opens one itself
   const open = (commands: any[]) => {
      const target = parseDatasourceEditorNavigation(commands);
      return (<any> target).request;
   };
   const route = "/portal/tab/data/datasources/database";
   const enc = (v: string) => Tool.byteEncode(v);

   it("should follow the base of an extended logical model, however the parent was written", () => {
      for(const parent of ["Base", enc("Base")]) {
         const request = open([route, enc("Sales/Orders"), "physicalModel", "View", "logicalModel",
                               "Con", { create: true, desc: "", parent, folder: "" }]);
         const del = { kind: <any> "logicalModel", database: "Sales/Orders", name: "Base", newName: null };
         const rename = { ...del, newName: "Renamed" };

         expect(isDatasourceEditorDeleted(request, del)).toBe(true);
         const next = retargetDatasourceEditorRequest(request, rename);
         expect(describeDatasourceEditor(next).key).toContain("|Con|Renamed");
      }
   });

   it("should follow the base of an extended physical view", () => {
      const request = open([route, enc("Sales/Orders"), "physicalModel", "Con",
                            { create: true, desc: "", parent: "BaseView", folder: "" }]);

      expect(isDatasourceEditorDeleted(request,
         { kind: "physicalView", database: "Sales/Orders", name: "BaseView", newName: null })).toBe(true);
   });
});

describe("the shared Info tab request (#84708)", () => {
   it("should give every info request the one shared tab key", () => {
      const sheet = buildDatasourceEditorRequest(
         { kind: "assetInfo", assetType: "worksheet", path: "Examples/Sales", scope: 1, name: "Sales" });
      const model = buildDatasourceEditorRequest(
         { kind: "assetInfo", assetType: "logicalModel", path: "DB/M", database: "DB", name: "M" });

      expect(describeDatasourceEditor(sheet).key).toBe(INFO_TAB_KEY);
      expect(describeDatasourceEditor(model).key).toBe(INFO_TAB_KEY);
      expect(describeDatasourceEditor(sheet).label).toBe("_#(js:Info)");
   });

   it("should carry the item in the request, encoded as the other routes are", () => {
      const request = buildDatasourceEditorRequest(
         { kind: "assetInfo", assetType: "worksheet", path: "My Folder/Sales", scope: 2, name: "Sales" });

      expect(request.params.assetType).toBe("worksheet");
      expect(request.params.scope).toBe("2");
      expect(Tool.byteDecode(request.params.path)).toBe("My Folder/Sales");
      expect(infoTargetPath(request)).toBe("My Folder/Sales");
   });

   it("should have no target path for any other kind", () => {
      expect(infoTargetPath(buildDatasourceEditorRequest({ kind: "datasource", path: "A" }))).toBeNull();
      expect(infoTargetPath(null)).toBeNull();
   });

   it("should neither retarget nor delete an info request when a model is renamed or deleted", () => {
      const request = buildDatasourceEditorRequest(
         { kind: "assetInfo", assetType: "logicalModel", path: "DB/M", database: "DB", name: "M" });
      const change = <any> { kind: "logicalModel", database: "DB", name: "M", newName: "N" };

      expect(isDatasourceEditorDeleted(request, change)).toBe(false);
      expect(retargetDatasourceEditorRequest(request, change)).toBeNull();
   });
});
