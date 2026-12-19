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
   buildDatasourceEditorRequest, describeDatasourceEditor, parseDatasourceEditorNavigation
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
