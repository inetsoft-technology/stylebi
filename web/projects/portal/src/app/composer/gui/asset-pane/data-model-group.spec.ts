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
import { firstValueFrom, of, throwError } from "rxjs";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { decorateDataModels, isClientModel } from "./data-model-group";

const node = (type: AssetType, path: string, extra: any = {}): TreeNodeModel => ({
   label: path.substring(path.lastIndexOf("/") + 1),
   data: <any> { type, path, scope: 0, identifier: type + path, properties: extra }
});
const database = () => node(AssetType.DATA_SOURCE, "Examples/Orders", { "datasource.type": "jdbc" });
const children = () => [node(AssetType.PHYSICAL_FOLDER, "Examples/Orders/TABLE"),
   { ...node(AssetType.LOGIC_MODEL, "Examples/Orders/Order Model", { source: "Order Model" }),
     dragName: "logic_model" }];
const entry = (kind: string, name: string) => <any> { kind, name, database: "Examples/Orders" };
const MODELS = [entry("physicalView", "Order View"), entry("logicalModel", "Order Model"),
   entry("vpm", "Vpm1")];

describe("decorateDataModels (#85941)", () => {
   it("should group views, logical models and VPMs first, and only models stay draggable", async () => {
      const result = await firstValueFrom(
         decorateDataModels(database(), children(), () => of(MODELS), new Map()));

      expect(result.map(c => c.label)).toEqual(["_#(js:Data Model)", "TABLE"]);
      expect(result[0].children.map(c => c.label)).toEqual(["Order View", "Order Model", "Vpm1"]);
      expect(result[0].children.map(c => c.dragName)).toEqual([undefined, "logic_model", undefined]);
      expect(result[0].children.map(c => isClientModel(c.data))).toEqual([true, false, true]);
   });

   it("should group the data model folders with their logical models", async () => {
      const folder = { ...node(AssetType.DATA_MODEL_FOLDER, "Sales"),
         children: [node(AssetType.LOGIC_MODEL, "Examples/Orders/Sales Model")] };

      const result = await firstValueFrom(decorateDataModels(
         database(), [children()[0], folder], () => of([]), new Map()));

      expect(result.map(c => c.label)).toEqual(["_#(js:Data Model)", "TABLE"]);
      expect(result[0].children.map(c => c.label)).toEqual(["Sales"]);
      expect(result[0].children[0].children[0].icon).toBe("logical-model-icon");
   });

   it("should add no group to a database without models", async () => {
      const tables = [children()[0]];

      expect(await firstValueFrom(
         decorateDataModels(database(), tables, () => of([]), new Map()))).toBe(tables);
   });

   it("should group the views and VPMs of a database that has no other children", async () => {
      const result = await firstValueFrom(
         decorateDataModels(database(), [], () => of(MODELS), new Map()));

      expect(result[0].children.map(c => c.label)).toEqual(["Order View", "Vpm1"]);
   });

   it("should list an empty nested database only once it was loaded", async () => {
      const run = async (extra: Partial<TreeNodeModel>, loadAll: boolean) => {
         const db = { ...database(), children: [], ...extra };
         await firstValueFrom(decorateDataModels(node(AssetType.DATA_SOURCE_FOLDER, "Examples"),
            [db], () => of(MODELS), new Map(), loadAll));
         return db.children.length;
      };

      expect(await run({}, false)).toBe(0);
      expect(await run({ expanded: true }, false)).toBe(1);
      expect(await run({}, true)).toBe(1);
   });

   it("should keep the server's logical models grouped when the list fails", async () => {
      const result = await firstValueFrom(decorateDataModels(
         database(), children(), () => throwError(() => new Error("403")), new Map()));

      expect(result[0].children.map(c => c.label)).toEqual(["Order Model"]);
   });

   it("should group a database that came nested, and keep an opened group open", async () => {
      const previous = new Map<string, TreeNodeModel>();
      const run = async () => {
         const db = { ...database(), children: children() };
         await firstValueFrom(decorateDataModels(
            node(AssetType.DATA_SOURCE_FOLDER, "Examples"), [db], () => of(MODELS), previous));
         return db.children[0];
      };

      (await run()).expanded = true;
      expect((await run()).expanded).toBe(true);
   });
});
