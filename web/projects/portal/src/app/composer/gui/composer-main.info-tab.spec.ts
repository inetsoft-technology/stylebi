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
 * The shared Info tab (#84708): one tab for every clicked worksheet or model, which a later click
 * changes instead of adding a tab, and which the editor of the same item replaces.
 */
import { of } from "rxjs";
import { vi } from "vitest";
import { DatasourceEditorAsset } from "../data/datasource-editor-asset";
import { buildDatasourceEditorRequest, describeDatasourceEditor } from "../data/datasource-editor-request";
import { ComposerTabModel } from "./composer-tab-model";
import { ComposerMainComponent } from "./composer-main.component";

const sheet = (path: string) => buildDatasourceEditorRequest(
   { kind: "assetInfo", assetType: "worksheet", path, scope: 1, name: path });

function composer(): any {
   const proto: any = ComposerMainComponent.prototype;
   const self: any = {
      openedTabs: [] as ComposerTabModel[], focusedTab: null, newEditorCounter: 0,
      datasourceEditorService: { checkAccess: vi.fn(() => of(true)) },
      closeLibTab: vi.fn((asset: any) => {
         self.openedTabs.splice(self.openedTabs.findIndex((t: any) => t.asset === asset), 1);
      }),
      onFocusedLibraryAssetChanged: vi.fn()
   };

   for(const name of ["openDatasourceEditor", "addDatasourceEditorTab", "findDatasourceEditorTab",
                      "refreshDatasourceEditorLabels", "closeInfoTab"])
   {
      self[name] = proto[name];
   }

   return self;
}

describe("ComposerMainComponent - shared Info tab", () => {
   it("should open one Info tab and focus it", () => {
      const self = composer();
      self.openDatasourceEditor(sheet("A"));

      expect(self.openedTabs.length).toBe(1);
      expect(self.openedTabs[0].asset.label).toBe("_#(js:Info)");
      expect(self.onFocusedLibraryAssetChanged).toHaveBeenCalledWith(self.openedTabs[0].asset, true);
   });

   it("should change what the tab shows on a later click instead of adding a tab", () => {
      const self = composer();
      self.openDatasourceEditor(sheet("A"));
      const asset = <DatasourceEditorAsset> self.openedTabs[0].asset;
      asset.host = <any> { canLeave: vi.fn(), update: vi.fn() };

      self.openDatasourceEditor(sheet("B"));
      self.openDatasourceEditor(
         buildDatasourceEditorRequest({ kind: "assetInfo", assetType: "logicalModel", path: "DB/M",
            database: "DB", name: "M" }));

      expect(self.openedTabs.length).toBe(1);
      expect(asset.host.update).toHaveBeenCalledTimes(2);
      expect(asset.request.params.assetType).toBe("logicalModel");
      expect(describeDatasourceEditor(asset.request).key).toBe(asset.key);
      expect(self.onFocusedLibraryAssetChanged).toHaveBeenCalledTimes(3);
   });

   it("should close the Info tab only when it shows the item that is opened for editing", () => {
      const self = composer();
      self.openDatasourceEditor(sheet("A"));

      self.closeInfoTab("B");
      expect(self.openedTabs.length).toBe(1);

      self.closeInfoTab("A");
      expect(self.openedTabs.length).toBe(0);
   });

   it("should ignore a close request when no Info tab is open", () => {
      const self = composer();

      expect(() => self.closeInfoTab("A")).not.toThrow();
      expect(self.closeLibTab).not.toHaveBeenCalled();
   });
});
