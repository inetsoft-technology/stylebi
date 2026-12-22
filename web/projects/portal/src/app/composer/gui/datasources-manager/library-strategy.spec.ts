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
 * Bug #84831 step 4: the Library strategy on its own, against a mocked folder service and a
 * mocked operations service: the row mapping of the listed entries, the row facts (kind, items,
 * toolbar, search), and the actions that go through the shared service with the entry as listed.
 */
import { TestBed } from "@angular/core/testing";
import { of } from "rxjs";
import { vi } from "vitest";
import { AssetEntry } from "../../../../../../shared/data/asset-entry";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { AssetFolderService } from "../../services/asset-folder.service";
import { DatasourcesManagerService } from "../../services/datasources-manager.service";
import { AssetOperationsService } from "../asset-pane/asset-operations.service";
import {
   isLibrarySection, LIBRARY_PROFILE, LibraryStrategy, libraryLocation, toLibraryRow
} from "./library-strategy";

function entry(type: string, path: string, properties: any = {}, folder = false): AssetEntry {
   const id = { TABLE_STYLE: 524288, TABLE_STYLE_FOLDER: 524289, SCRIPT: 1048576 }[type];
   return <any> { scope: 16, type, path, user: null, alias: null, organization: "host-org",
      identifier: "16^" + id + "^__NULL__^" + path + "^host-org", properties, folder };
}

const node = (data: AssetEntry, label: string) => <any> { data, label, leaf: false };
const STYLE = entry("TABLE_STYLE", "Table Style/Blue/s1",
   { styleID: "sid-1", styleName: "s1", folder: "Blue" });
const SCRIPT = entry("SCRIPT", "Script Function/f1");
const BLUE = entry("TABLE_STYLE_FOLDER", "Table Style/Blue", { folder: "Blue" }, true);
const SECTION = entry("TABLE_STYLE_FOLDER", "/Table Style", {}, true);

describe("LibraryStrategy", () => {
   let strategy: LibraryStrategy;
   let operations: any;
   let service: DatasourcesManagerService;
   let folders: any;
   let tabs: any[];
   let message: any;

   beforeEach(() => {
      tabs = [];
      message = vi.fn();
      operations = {
         deleteAssets: vi.fn(), renameAsset: vi.fn(), showRenameAssetDialog: vi.fn(),
         showNewFolderDialog: vi.fn(), sendAddFolderEvent: vi.fn(), rewriteScriptTabIds: vi.fn()
      };
      folders = { children: vi.fn().mockReturnValue(of([node(STYLE, "s1"), node(null, "x")])) };
      TestBed.configureTestingModule({
         providers: [
            LibraryStrategy,
            DatasourcesManagerService,
            { provide: AssetOperationsService, useValue: operations },
            { provide: AssetFolderService, useValue: folders }
         ]
      });
      strategy = TestBed.inject(LibraryStrategy);
      service = TestBed.inject(DatasourcesManagerService);
      strategy.attach({ openTabs: () => tabs, closeTab: vi.fn(), message });
   });

   afterEach(() => vi.restoreAllMocks());

   it("B1 should use the Library profile with no selection controls, Move or drag", () => {
      expect(strategy.profile).toBe(LIBRARY_PROFILE);
      expect(LIBRARY_PROFILE.kind).toBe("library");
      expect(LIBRARY_PROFILE.selection).toBe(false);
      expect(LIBRARY_PROFILE.canMove).toBe(false);
      expect(LIBRARY_PROFILE.texts.title).toBe("_#(js:Library)");
   });

   it("B2 should strip the leading slash of a path and know the two sections", () => {
      expect(libraryLocation("/Table Style")).toBe("Table Style");
      expect(libraryLocation("Table Style/Blue")).toBe("Table Style/Blue");
      expect(libraryLocation(null)).toBe("");
      expect(isLibrarySection("Table Style")).toBe(true);
      expect(isLibrarySection("Script Function")).toBe(true);
      expect(isLibrarySection("Table Style/Blue")).toBe(false);
   });

   it("B2, B6 should name the section rows Table Styles and Scripts, not the tree's server path", () => {
      const styles = toLibraryRow(node(SECTION, "Table Style"));
      const scripts = toLibraryRow(node(entry("SCRIPT_FOLDER", "/Script Function", {}, true), "Script Function"));
      expect(styles.name).toBe("_#(js:Table Styles)");
      expect(scripts.name).toBe("_#(js:Scripts)");
      expect(styles.kind).toBe("section");
      expect(styles.iconClass).toBe("folder-icon");
      expect(styles.editable).toBe(false);
      expect(styles.deletable).toBe(false);
   });

   it("B6 should map a style folder, a style and a script to the existing tree words", () => {
      const folder = toLibraryRow(node(BLUE, "Blue"));
      const style = toLibraryRow(node(STYLE, "s1"));
      const script = toLibraryRow(node(SCRIPT, "f1"));

      expect(strategy.kindOf(folder)).toBe("_#(js:Folder)");
      expect(strategy.kindOf(style)).toBe("_#(js:Table Style)");
      expect(strategy.kindOf(script)).toBe("_#(js:Script)");
      expect(folder.iconClass).toBe("folder-icon");
      expect(folder.editable && folder.deletable).toBe(true);
      expect(style.entry).toBe(STYLE);
      expect(style.entry.properties["styleID"]).toBe("sid-1");
      expect(style.createdDateLabel).toBe("");
   });

   it("B7 should load the item count of a folder once, counting listed entries only", () => {
      const folder = toLibraryRow(node(BLUE, "Blue"));
      const changed = vi.fn();
      expect(strategy.itemsOf(folder)).toBeNull();

      strategy.loadDetails(folder, changed);
      strategy.loadDetails(folder, changed);

      expect(folders.children).toHaveBeenCalledTimes(1);
      expect(folders.children).toHaveBeenCalledWith(BLUE);
      expect(strategy.itemsOf(folder)).toBe(1);
      expect(changed).toHaveBeenCalledTimes(1);
   });

   it("C1, C2, C3 should offer the toolbar actions the tree offers on each level", () => {
      expect(strategy.toolbar("")).toEqual({ newFolder: false, newLabel: null });
      expect(strategy.toolbar("Table Style"))
         .toEqual({ newFolder: true, newLabel: "_#(js:New Table Style)" });
      expect(strategy.toolbar("Script Function"))
         .toEqual({ newFolder: false, newLabel: "_#(js:New Script Function)" });
      expect(strategy.toolbar("Table Style/Blue")).toEqual({ newFolder: true, newLabel: null });
   });

   it("D1 should not search at the root, and search inside a folder", () => {
      expect(strategy.searchAt("")).toBe(false);
      expect(strategy.searchAt("Table Style")).toBe(true);
      expect(strategy.searchAt("Script Function")).toBe(true);
   });

   it("E1, E2 should open a script and a table style in Composer's editors", () => {
      const open = vi.fn();
      service.openLibraryAssetRequests.subscribe(open);

      strategy.openEditor(toLibraryRow(node(SCRIPT, "f1")), "Script Function");
      strategy.openEditor(toLibraryRow(node(STYLE, "s1")), "Table Style/Blue");
      strategy.openEditor(toLibraryRow(node(BLUE, "Blue")), "Table Style");

      expect(open.mock.calls.map(c => c[0])).toEqual([
         { type: "script", assetId: SCRIPT.identifier },
         { type: "tableStyle", assetId: STYLE.identifier, styleId: "sid-1" }
      ]);
   });

   it("E3, E4 should ask Composer for a new table style or script only in their section", () => {
      const style = vi.fn();
      const script = vi.fn();
      service.newTableStyleRequests.subscribe(style);
      service.newScriptRequests.subscribe(script);

      strategy.newItem("Table Style/Blue");
      strategy.newItem("");
      expect(style).not.toHaveBeenCalled();
      expect(script).not.toHaveBeenCalled();

      strategy.newItem("Table Style");
      strategy.newItem("Script Function");
      expect(style).toHaveBeenCalledTimes(1);
      expect(script).toHaveBeenCalledTimes(1);
   });

   it("F3 should rename through the shared service with the listed entry, never a section", () => {
      const done = vi.fn();
      const row = toLibraryRow(node(STYLE, "s1"));
      strategy.rename(toLibraryRow(node(SECTION, "Table Style")), done);
      expect(operations.showRenameAssetDialog).not.toHaveBeenCalled();

      strategy.rename(row, done);
      expect(operations.showRenameAssetDialog).toHaveBeenCalledTimes(1);
      expect(operations.showRenameAssetDialog.mock.calls[0][2]).toBe(false);
      operations.showRenameAssetDialog.mock.calls[0][1]("new");

      expect(operations.rewriteScriptTabIds).not.toHaveBeenCalled();
      expect(operations.renameAsset.mock.calls[0][0]).toBe(STYLE);
      expect(operations.renameAsset.mock.calls[0][1]).toBe("new");
      operations.renameAsset.mock.calls[0][3].done();
      expect(done).toHaveBeenCalledWith("Table Style/Blue/new");
   });

   it("F4 should rewrite the script tab ids before a script is renamed", () => {
      const row = toLibraryRow(node(SCRIPT, "f1"));
      strategy.rename(row, vi.fn());
      expect(operations.showRenameAssetDialog.mock.calls[0][2]).toBe(true);
      operations.showRenameAssetDialog.mock.calls[0][1]("g1");

      expect(operations.rewriteScriptTabIds).toHaveBeenCalledTimes(1);
      expect(operations.renameAsset.mock.calls[0][0]).toBe(SCRIPT);
   });

   it("F5 should delete the listed entries through the service and report success only", () => {
      const after = vi.fn();
      strategy.delete([toLibraryRow(node(STYLE, "s1")), toLibraryRow(node(SCRIPT, "f1"))], after);
      expect(operations.deleteAssets.mock.calls[0][0]).toEqual([STYLE, SCRIPT]);

      operations.deleteAssets.mock.calls[0][2](false);
      expect(after).not.toHaveBeenCalled();
      operations.deleteAssets.mock.calls[0][2](true);
      expect(after).toHaveBeenCalledWith(true, null);
   });

   it("E5 should send a new folder with the help key of table style folders", () => {
      strategy.newFolder("Table Style", message, vi.fn());
      expect(operations.showNewFolderDialog.mock.calls[0][1]).toBe("CreateTableStyleFolder");
   });

   it("should not move or drag anything", () => {
      strategy.move([], "", vi.fn(), vi.fn());
      strategy.moveInto([], "", vi.fn());
      expect(operations.renameAsset).not.toHaveBeenCalled();
   });
});
