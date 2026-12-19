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
 * With the Data Sources manager or a data source editor focused, the sheet actions of the
 * Composer toolbar are disabled; Create and Full Screen stay enabled.
 */
import "@angular/compiler";
import { DatasourceEditorAsset } from "../../data/datasource-editor-asset";
import { DatasourcesAsset } from "../../data/datasources-asset";
import { Viewsheet } from "../../data/vs/viewsheet";
import { ComposerTabModel } from "../composer-tab-model";
import { renderComponent } from "./composer-toolbar.spec-helpers";

beforeAll(() => {
   (window as any).BroadcastChannel = (window as any).BroadcastChannel ?? class {
      onmessage: any = null;
      postMessage() {} close() {}
      addEventListener() {} removeEventListener() {}
   };
});

function enabled(comp: any): { [label: string]: boolean } {
   const result: { [label: string]: boolean } = {};
   const groups = [comp.saveOperations, comp.newAssetOperations, comp.fileOperations,
      comp.previewOperations, comp.editOperations];

   for(const group of groups) {
      result[group.label] = !!group.enabled();

      for(const action of group.actions || []) {
         result[action.label] = !!action.enabled();
      }
   }

   return result;
}

describe("ComposerToolbarComponent - hosted tabs", () => {
   it("should disable Save, Save As, Undo and Redo for the Data Sources tab and keep Create and Full Screen", async () => {
      const asset = new DatasourcesAsset();
      const { comp } = await renderComponent({
         focusedTab: new ComposerTabModel(asset.type, asset), sheet: null, worksheetPermission: true,
         viewsheetPermission: true });
      const state = enabled(comp);

      expect(state["_#(js:Save)"]).toBe(false);
      expect(state["_#(js:Save As)"]).toBe(false);
      expect(state["_#(js:Undo)"]).toBe(false);
      expect(state["_#(js:Redo)"]).toBe(false);
      expect(state["_#(js:Cut)"]).toBe(false);
      expect(state["_#(js:Copy)"]).toBe(false);
      expect(state["_#(js:Paste)"]).toBe(false);
      expect(state["_#(js:Preview)"]).toBe(false);
      expect(state["_#(js:Refresh)"]).toBe(false);
      expect(state["_#(js:Create)"]).toBe(true);
      expect(state["_#(js:Full Screen)"]).toBe(true);
   });

   it("should disable the sheet actions, including Cut, Copy and Paste, for an editor tab", async () => {
      const asset = new DatasourceEditorAsset("e", "Sales", "Sales", { kind: "database", params: {} });
      const { comp } = await renderComponent({
         focusedTab: new ComposerTabModel(asset.type, asset), sheet: null });
      const state = enabled(comp);

      for(const label of ["Save", "Save As", "Undo", "Redo", "Cut", "Copy", "Paste"]) {
         expect(state[`_#(js:${label})`]).toBe(false);
      }
   });

   it("should keep Save enabled for a sheet tab", async () => {
      const { comp } = await renderComponent({
         focusedTab: new ComposerTabModel("viewsheet", Object.assign(new Viewsheet(), { localId: 1 })) });

      expect(comp.hostedTabFocused).toBe(false);
      expect(enabled(comp)["_#(js:Save)"]).toBe(true);
   });
});
