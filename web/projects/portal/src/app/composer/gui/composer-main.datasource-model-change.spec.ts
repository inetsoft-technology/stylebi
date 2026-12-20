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
 * The open data model editor tabs when the Data Sources manager renames or deletes a model
 * (Bug #84657): a rename retargets the tab so a save goes to the new name and a second open
 * focuses the same tab; a delete closes the tab without the discard question.
 */
import { vi } from "vitest";
import { DatasourceEditorAsset } from "../data/datasource-editor-asset";
import {
   buildDatasourceEditorRequest, describeDatasourceEditor
} from "../data/datasource-editor-request";
import { ComposerTabModel } from "./composer-tab-model";
import { ComposerMainComponent } from "./composer-main.component";

function tab(options: any, modified = false): ComposerTabModel {
   const request = buildDatasourceEditorRequest(options);
   const info = describeDatasourceEditor(request);
   const asset = new DatasourceEditorAsset("datasource-editor:" + info.key, info.label, info.key,
      request, info.database);
   asset.isModified = modified;
   asset.host = { canLeave: vi.fn().mockResolvedValue(false), nameChanged: vi.fn() };
   return new ComposerTabModel(asset.type, asset);
}

/** The handlers run on a bare object: they use only the tab list and a few of their siblings. */
function composer(tabs: ComposerTabModel[]): any {
   const proto: any = ComposerMainComponent.prototype;
   const self: any = {
      openedTabs: tabs, focusedTab: null,
      closeLibTab: vi.fn((asset: any) => {
         self.openedTabs.splice(self.openedTabs.findIndex((t: any) => t.asset === asset), 1);
      }),
      findDatasourcesTab: () => null,
      onFocusedLibraryAssetChanged: vi.fn()
   };

   for(const name of ["onDatasourceModelChanged", "closeDatasourceEditor", "findDatasourceEditorTab",
                      "refreshDatasourceEditorLabels"])
   {
      self[name] = proto[name];
   }

   return self;
}

describe("ComposerMainComponent - model renamed or deleted in the manager", () => {
   const db = "Sales/Orders";

   it("should retarget the open tab of a renamed model, keeping the tab and its edits", () => {
      const model = tab({ kind: "logicalModel", database: db, physicalView: "View", name: "Old" }, true);
      const self = composer([model]);
      const asset = <DatasourceEditorAsset> model.asset;
      const id = asset.id;

      self.onDatasourceModelChanged({ kind: "logicalModel", database: db, name: "Old", newName: "New" });

      expect(self.openedTabs).toEqual([model]);
      expect(asset.id).toBe(id);
      expect(asset.isModified).toBe(true);
      expect(asset.label).toBe("New");
      expect(asset.key).toContain("|View|New|");
      expect(describeDatasourceEditor(asset.request).label).toBe("New");
      expect(asset.host.nameChanged).toHaveBeenCalledWith("Old", "New", "logicalModel");

      // a second open of the renamed model finds the same tab
      expect(self.findDatasourceEditorTab(
         describeDatasourceEditor(buildDatasourceEditorRequest(
            { kind: "logicalModel", database: db, physicalView: "View", name: "New" })).key)).toBe(model);
   });

   it("should leave the tabs of other models alone", () => {
      const other = tab({ kind: "logicalModel", database: db, physicalView: "View", name: "Other" });
      const self = composer([other]);

      self.onDatasourceModelChanged({ kind: "logicalModel", database: db, name: "Old", newName: "New" });
      expect((<DatasourceEditorAsset> other.asset).label).toBe("Other");
      expect((<any> other.asset).host.nameChanged).not.toHaveBeenCalled();
   });

   it("should close the tab of a deleted model without asking about unsaved changes", async () => {
      const model = tab({ kind: "vpm", database: db, name: "Filter" }, true);
      const keep = tab({ kind: "vpm", database: db, name: "Keep" });
      const self = composer([model, keep]);

      self.onDatasourceModelChanged({ kind: "vpm", database: db, name: "Filter", newName: null });
      await Promise.resolve();

      expect(self.openedTabs).toEqual([keep]);
      expect((<DatasourceEditorAsset> model.asset).host.canLeave).not.toHaveBeenCalled();
   });

   it("should keep the logical models of a deleted physical view, which the server keeps", async () => {
      const view = tab({ kind: "physicalView", database: db, name: "View" });
      const model = tab({ kind: "logicalModel", database: db, physicalView: "View", name: "M" });
      const self = composer([view, model]);

      self.onDatasourceModelChanged({ kind: "physicalView", database: db, name: "View", newName: null });
      await Promise.resolve();

      expect(self.openedTabs).toEqual([model]);
   });
});
