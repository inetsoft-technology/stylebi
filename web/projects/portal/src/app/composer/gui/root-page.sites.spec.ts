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
 * Bug #84831 step 2: the rootPage tab type is handled at every site that handles "datasources":
 * composer-main (onLibClosed, findRootPageTab, openRootPage, the close fallback, the key handler,
 * the highlight input, the tab host), sheet-tab-selector (class, label, icon), LibraryType and
 * the toolbar's hostedTabFocused. Also the open highlight selectors and the e2e step.
 */
import { existsSync, readFileSync } from "fs";
import { resolve } from "path";
import { fileURLToPath } from "url";
import { vi } from "vitest";
import { LibraryType } from "../data/library-asset";
import { DatasourcesAsset } from "../data/datasources-asset";
import { ROOT_PAGES, RootPageAsset, rootPageId, rootPageKindOf } from "../data/root-page-asset";
import { ComposerMainComponent } from "./composer-main.component";
import { ComposerTabModel } from "./composer-tab-model";
import { SheetTabSelectorComponent } from "./tab-selector/sheet-tab-selector.component";
import { ComposerToolbarComponent } from "./toolbar/composer-toolbar.component";

const here = fileURLToPath(import.meta.url);
const source = (relative: string) => readFileSync(resolve(here, "..", relative), "utf8");
const proto = (type: any) => type.prototype;

function tab(): ComposerTabModel {
   const asset = new RootPageAsset("worksheet");
   return new ComposerTabModel(asset.type, asset);
}

describe("the rootPage tab type", () => {
   it("should have the type rootPage, the id root-page:worksheet and keep datasources as it is", () => {
      const asset = new RootPageAsset("worksheet");
      const type: LibraryType = asset.type;
      expect(type).toBe("rootPage");
      expect(asset.id).toBe("root-page:worksheet");
      expect(rootPageId("worksheet")).toBe("root-page:worksheet");
      expect(rootPageKindOf(asset.id)).toBe("worksheet");
      expect(asset.isModified).toBe(false);
      expect(asset.newAsset).toBe(false);
      expect(asset.label).toBe("_#(js:Data Worksheets)");
      expect(new DatasourcesAsset().type).toBe("datasources");
   });

   it("should take the tab icon from the CSS class of the root row, not from the label", () => {
      expect(ROOT_PAGES.worksheet.iconClass).toBe("worksheet-icon");
   });
});

describe("rootPage sites (one assertion per site)", () => {
   it("sheet-tab-selector getTabClass, getLabel and the icon binding", () => {
      const selector = proto(SheetTabSelectorComponent);
      const model = tab();
      expect(selector.getTabClass.call({}, model)).toBe("rootPage");
      expect(selector.getLabel.call({}, model)).toBe("_#(js:Data Worksheets)");
      expect(selector.rootPageIcon.call({}, model)).toBe("worksheet-icon");

      // the icon does not follow the label
      model.asset.label = "Translated label";
      expect(selector.rootPageIcon.call({}, model)).toBe("worksheet-icon");
      expect(selector.rootPageIcon.call({}, new ComposerTabModel("datasources", new DatasourcesAsset())))
         .toBeNull();
      expect(source("tab-selector/sheet-tab-selector.component.html"))
         .toContain("rootPageIcon(_tab) === 'worksheet-icon'");
   });

   it("composer-toolbar hostedTabFocused (also Undo, Redo, Save and Save As)", () => {
      const get = Object.getOwnPropertyDescriptor(proto(ComposerToolbarComponent), "hostedTabFocused").get;
      expect(get.call({ focusedTab: tab() })).toBe(true);
      expect(get.call({ focusedTab: { type: "viewsheet" } })).toBe(false);
   });

   it("composer-main onLibClosed closes a page without asking", () => {
      const asset = new RootPageAsset("worksheet");
      const self: any = { closeLibTab: vi.fn(), modalService: {} };
      proto(ComposerMainComponent).onLibClosed.call(self, asset);
      expect(self.closeLibTab).toHaveBeenCalledWith(asset);
   });

   it("composer-main findRootPageTab and focusedPageId", () => {
      const model = tab();
      const self: any = { openedTabs: [new ComposerTabModel("datasources", new DatasourcesAsset()), model] };
      expect(proto(ComposerMainComponent).findRootPageTab.call(self, "worksheet")).toBe(model);

      const focusedPageId = Object.getOwnPropertyDescriptor(proto(ComposerMainComponent), "focusedPageId").get;
      expect(focusedPageId.call({ focusedTab: model })).toBe("root-page:worksheet");
      expect(focusedPageId.call({ focusedTab: self.openedTabs[0] })).toBe("datasources");
      expect(focusedPageId.call({ focusedTab: { type: "worksheet", asset: { id: "x" } } })).toBeNull();
      expect(focusedPageId.call({ focusedTab: null })).toBeNull();
   });

   it("composer-main key handler skips a focused page", () => {
      const event: any = { get keyCode(): number { throw new Error("handled"); } };
      expect(() => proto(ComposerMainComponent).onKeydown.call({ focusedTab: tab() }, event)).not.toThrow();
   });

   it("composer-main close fallback treats a focused page like the Data Sources tab", () => {
      expect(source("composer-main.component.ts")).toMatch(
         /this\.focusedTab\.type == "datasources" \|\|\s*this\.focusedTab\.type == "rootPage"/);
   });

   it("composer-main template: the highlight input and the tab host", () => {
      const html = source("composer-main.component.html");
      expect(html).toContain("[focusedPage]=\"focusedPageId\"");
      expect(html).toContain("(onOpenRootPage)=\"openRootPage($event)\"");
      expect(html).toMatch(/<worksheet-root-page\s+\*ngIf="_tab\.type === 'rootPage' && _tab\.asset\.id === 'root-page:worksheet'"/);
      expect(html).toContain("[openTabs]=\"openedTabs\" (tabClose)=\"onTabClosed($event, true)\"");
      // the pane's own tab-close output goes to the same handler
      expect(html).toContain("(onTabClose)=\"onTabClosed($event, true)\"");
   });
});

describe("the open highlight of the tree roots", () => {
   const worksheetRule = "[data-tree-node-data^=\"1^1^__NULL__^/^\"]";
   const ids = {
      worksheetRoot: "1^1^__NULL__^/^host-org",
      subfolder: "1^1^__NULL__^Examples^host-org",
      privateWorksheet: "4^1^anonymous~;~host-org^/^host-org",
      privateDashboard: "4^4097^anonymous~;~host-org^/^host-org",
      dashboardRoot: "1^4097^__NULL__^/^host-org",
      dataSource: "16^65605^__NULL__^/^host-org"
   };

   function matching(selector: string): string[] {
      document.body.innerHTML = "";

      for(const [name, id] of Object.entries(ids)) {
         const div = document.createElement("div");
         div.className = "tree-node";
         div.setAttribute("data-tree-node-data", id);
         div.id = name;
         document.body.appendChild(div);
      }

      return Array.from(document.querySelectorAll(selector)).map(e => e.id);
   }

   afterEach(() => document.body.innerHTML = "");

   it("should match the Data Worksheet root and no subfolder, Private root or other root", () => {
      expect(matching(".tree-node" + worksheetRule)).toEqual(["worksheetRoot"]);
   });

   it("should keep the Data Source rule on its own root", () => {
      expect(matching(".tree-node[data-tree-node-data*=\"^65605^\"][data-tree-node-data*=\"^/\"]"))
         .toEqual(["dataSource"]);
   });

   it("should be the rules the stylesheet has, under the open-state classes of the tree", () => {
      const scss = source("asset-pane/asset-tree-pane.component.scss");
      expect(scss).toContain(".root-page-worksheet-open:not(:has(.tree-node.bg-node-selected)) .tree-node" + worksheetRule);
      expect(scss).toContain(".data-sources-open:not(:has(.tree-node.bg-node-selected)) .tree-node[data-tree-node-data*=\"^65605^\"]");
      expect(source("asset-pane/asset-tree-pane.component.html"))
         .toContain("[class.root-page-worksheet-open]=\"focusedPage === 'root-page:worksheet'\"");
   });
});

describe("the e2e step that opens the Data Worksheet root", () => {
   // the e2e tests live in the enterprise repository around the community checkout
   const file = resolve(here, "../../../../../../../../../e2e/tests/browser/composer/pages/worksheet-composer.page.ts");

   it.skipIf(!existsSync(file))("should still only toggle the folder", () => {
      const page = readFileSync(file, "utf8");
      expect(page).toContain("getByRole('treeitem', { name: 'Data Worksheet' }).getByLabel('Toggle Folder').click()");
   });
});
