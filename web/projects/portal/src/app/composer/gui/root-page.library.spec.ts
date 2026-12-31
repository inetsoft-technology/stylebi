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
 * Bug #84831 step 4: the Library root page tab and its sites (criteria A2, A4, A11, H1, H2, H4,
 * I3, K1-K4, T11): tab id, icon from the CSS class of the root row, label, the sites that handle
 * a page tab by type, the highlight selector set with the Library root, the message keys of the
 * step, and the column set.
 */
import { readFileSync } from "fs";
import { resolve } from "path";
import { fileURLToPath } from "url";
import { of } from "rxjs";
import { vi } from "vitest";
import { ROOT_PAGES, RootPageAsset, rootPageId, rootPageKindOf } from "../data/root-page-asset";
import { ComposerMainComponent } from "./composer-main.component";
import { ComposerTabModel } from "./composer-tab-model";
import { computeColumns, LIBRARY_COLUMNS, WORKSHEET_COLUMNS } from "./datasources-manager/datasources-manager.logic";
import { LIBRARY_PROFILE } from "./datasources-manager/library-strategy";
import { SheetTabSelectorComponent } from "./tab-selector/sheet-tab-selector.component";
import { ComposerToolbarComponent } from "./toolbar/composer-toolbar.component";

const here = fileURLToPath(import.meta.url);
const source = (relative: string) => readFileSync(resolve(here, "..", relative), "utf8");
const proto = ComposerMainComponent.prototype as any;

function libraryTab(): ComposerTabModel {
   const asset = new RootPageAsset("library");
   return new ComposerTabModel(asset.type, asset);
}

describe("the Library root page tab", () => {
   it("A1 should have the id root-page:library and the label Library", () => {
      const asset = new RootPageAsset("library");
      expect(asset.type).toBe("rootPage");
      expect(asset.id).toBe("root-page:library");
      expect(rootPageKindOf(asset.id)).toBe("library");
      expect(rootPageId("library")).toBe("root-page:library");
      expect(asset.label).toBe("_#(js:Library)");
      expect(asset.isModified).toBe(false);
      expect(asset.newAsset).toBe(false);
   });

   it("A2, A4 should take the tab icon from the class of the root row: the plain folder icon", () => {
      expect(ROOT_PAGES.library.iconClass).toBe("folder-icon");
      // not the icon of any of the other page tabs
      const others = ["data-source-folder-icon", ROOT_PAGES.worksheet.iconClass,
         ROOT_PAGES.dashboard.iconClass];
      expect(others).not.toContain(ROOT_PAGES.library.iconClass);
      const selector = SheetTabSelectorComponent.prototype as any;
      const model = libraryTab();
      expect(selector.getTabClass.call({}, model)).toBe("rootPage");
      expect(selector.getLabel.call({}, model)).toBe("_#(js:Library)");
      expect(selector.rootPageIcon.call({}, model)).toBe("folder-icon");
      // a tab built with another or translated label keeps the icon
      model.asset.label = "Bibliotheque";
      expect(selector.rootPageIcon.call({}, model)).toBe("folder-icon");
      expect(source("tab-selector/sheet-tab-selector.component.html"))
         .toContain("[class.folder-icon]=\"rootPageIcon(_tab) === 'folder-icon'\"");
   });

   it("A11 should disable the sheet actions of the toolbar while the page is focused", () => {
      const get = Object.getOwnPropertyDescriptor(ComposerToolbarComponent.prototype, "hostedTabFocused").get;
      expect(get.call({ focusedTab: libraryTab() })).toBe(true);
   });

   it("A11 should close the page without asking and find it by id, apart from the other pages", () => {
      const asset = new RootPageAsset("library");
      const self: any = { closeLibTab: vi.fn(), modalService: {} };
      proto.onLibClosed.call(self, asset);
      expect(self.closeLibTab).toHaveBeenCalledWith(asset);

      const library = libraryTab();
      const dashboard = new ComposerTabModel("rootPage", new RootPageAsset("dashboard"));
      const host: any = { openedTabs: [dashboard, library] };
      expect(proto.findRootPageTab.call(host, "library")).toBe(library);
      expect(proto.findRootPageTab.call(host, "dashboard")).toBe(dashboard);
      const get = Object.getOwnPropertyDescriptor(ComposerMainComponent.prototype, "focusedPageId").get;
      expect(get.call({ focusedTab: library })).toBe("root-page:library");
   });

   it("A11 should skip the key handler for a focused page", () => {
      const event: any = { get keyCode(): number { throw new Error("handled"); } };
      expect(() => proto.onKeydown.call({ focusedTab: libraryTab() }, event)).not.toThrow();
   });

   it("A11 should find the title of the page by the host tag of the Library page", () => {
      const title = document.createElement("h2");
      title.className = "dsm-title";
      const host = document.createElement("library-root-page");
      host.appendChild(title);
      document.body.appendChild(host);
      vi.useFakeTimers();
      const self: any = { hostElement: { nativeElement: document.body } };
      proto.focusPageHeading.call(self, "root-page:library");
      vi.runAllTimers();
      vi.useRealTimers();
      expect(title.getAttribute("tabindex")).toBe("-1");
      expect(document.activeElement).toBe(title);
      host.remove();
   });

   it("A1 should host the page in the composer template with the open tabs and the tab close", () => {
      const html = source("composer-main.component.html");
      expect(html).toMatch(/<library-root-page\s+\*ngIf="_tab\.type === 'rootPage' && _tab\.asset\.id === 'root-page:library'"/);
      expect(html).toContain("[openTabs]=\"openedTabs\" (tabClose)=\"onTabClosed($event, true)\"");
   });
});

describe("the open highlight with the Library root (H1, H2, H4)", () => {
   const rule = (id: string) => "[data-tree-node-data^=\"" + id + "\"]";
   const LIBRARY = rule("16^10^__NULL__^/^");
   const ids: Record<string, string> = {
      libraryRoot: "16^10^__NULL__^/^host-org",
      tableStyles: "16^524289^__NULL__^/Table Style^host-org",
      blue: "16^524289^__NULL__^Table Style/Blue^host-org",
      scripts: "16^1048577^__NULL__^/Script Function^host-org",
      style: "16^524288^__NULL__^Table Style/Blue/s1^host-org",
      script: "16^1048576^__NULL__^Script Function/f1^host-org",
      worksheetRoot: "1^1^__NULL__^/^host-org",
      dashboardRoot: "1^4097^__NULL__^/^host-org",
      privateDashboard: "4^4097^anonymous~;~host-org^/^host-org",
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

   it("H2 should match the Library root only, not its rows, a subfolder, another root or a Private root", () => {
      expect(matching(".tree-node" + LIBRARY)).toEqual(["libraryRoot"]);
   });

   it("H2 should leave the other rules on their own roots", () => {
      expect(matching(".tree-node" + rule("1^1^__NULL__^/^"))).toEqual(["worksheetRoot"]);
      expect(matching(".tree-node" + rule("1^4097^__NULL__^/^"))).toEqual(["dashboardRoot"]);
      expect(matching(".tree-node[data-tree-node-data*=\"^65605^\"][data-tree-node-data*=\"^/\"]"))
         .toEqual(["dataSource"]);
   });

   it("H1, H4 should be a rule under its own open class with the declarations of the other roots", () => {
      const scss = source("asset-pane/asset-tree-pane.component.scss").replace(/\r\n/g, "\n");
      const block = (selector: string) => {
         const start = scss.indexOf(selector + " {");
         expect(start, selector).toBeGreaterThan(-1);
         return scss.substring(scss.indexOf("{", start), scss.indexOf("}", start) + 1);
      };
      const library = block(".root-page-library-open:not(:has(.tree-node.bg-node-selected)) .tree-node" + LIBRARY);
      expect(library).toBe(block(".root-page-dashboard-open:not(:has(.tree-node.bg-node-selected)) .tree-node" + rule("1^4097^__NULL__^/^")));
      expect(library).toBe(block(".root-page-worksheet-open:not(:has(.tree-node.bg-node-selected)) .tree-node" + rule("1^1^__NULL__^/^")));
      expect(library).toContain("@include open-page-row;");
      const mixin = block("@mixin open-page-row");
      expect(mixin).toContain("background: var(--inet-list-selected-bg-color);");
      expect(scss).toContain("background: var(--inet-primary-color);");
      expect(source("asset-pane/asset-tree-pane.component.html"))
         .toContain("[class.root-page-library-open]=\"focusedPage === 'root-page:library'\"");
   });
});

describe("the message keys of step 4 (K1-K3)", () => {
   const file = resolve(here, "../../../../../../../../core/src/main/resources/inetsoft/util/srinter.properties");
   const raw = readFileSync(file, "utf8");
   const lines = raw.split(/\r?\n/).filter(line => line && !line.startsWith("#") && line.includes("="));
   const keyOf = (line: string) => line.substring(0, line.search(/(?<!\\)=/)).replace(/\\(.)/g, "$1");
   const keys = lines.map(keyOf);

   it("K1 should have the six new keys, each once, with the text of the issue", () => {
      const texts: { [key: string]: string } = {
         "Table styles and scripts shared by your dashboards.":
            "Table styles and scripts shared by your dashboards.",
         "Select an item": "Select an item",
         "Items": "Items",
         "{0} script": "{0} script",
         "{0} scripts": "{0} scripts",
         "Could not load the library": "Could not load the library"
      };

      for(const [key, text] of Object.entries(texts)) {
         expect(keys.filter(k => k === key).length, key).toBe(1);
         const line = lines.find(l => keyOf(l) === key);
         expect(line.substring(line.search(/(?<!\\)=/) + 1), key).toBe(text);
      }
   });

   it("B7 should keep singular and plural as separate keys for scripts and folders", () => {
      for(const key of ["{0} script", "{0} scripts", "{0} folder", "{0} folders"]) {
         expect(keys.filter(k => k === key).length, key).toBe(1);
      }
   });

   it("K2 should have the reused keys", () => {
      for(const key of ["Open", "Modified", "Note", "Info", "Open in Metadata mode", "Library",
         "{0} folder", "{0} folders", "common.tree.renameForbidden", "common.tree.deleteSelected",
         "common.tree.removeFolder", "repository.tree.renameForbidden", "Kind", "Table Styles",
         "Scripts", "Table Style", "Script", "Folder", "New Table Style", "New Script Function",
         "Search in this folder", "Searching this folder only", "This folder is empty",
         "See its details here.", "New Folder", "Rename", "Delete", "Refresh"])
      {
         expect(keys.filter(k => k === key).length, key).toBe(1);
      }
   });

   it("K1 should have an entry for every literal of the Library profile, each once", () => {
      const literals = [LIBRARY_PROFILE.dateHeader, ...Object.values(LIBRARY_PROFILE.texts)]
         .filter(text => !!text).map(text => text.replace(/^_#\(js:(.*)\)$/, "$1"));
      expect(literals.filter(key => !keys.includes(key))).toEqual([]);

      for(const key of literals) {
         expect(keys.filter(k => k === key).length, key).toBe(1);
      }
   });

   it("K3 should have the six added lines in the file's CRLF style, and no line without CR", () => {
      for(const key of ["Table\\ styles\\ and\\ scripts\\ shared\\ by\\ your\\ dashboards.", "Select\\ an\\ item",
                        "Items", "{0}\\ script", "{0}\\ scripts", "Could\\ not\\ load\\ the\\ library"]) {
         expect(raw.split("\r\n").filter(l => l.startsWith(key + "=")).length, key).toBe(1);
      }

      expect(raw.split("\n").filter(line => line.length > 0 && !line.endsWith("\r")).length).toBe(0);
   });
});

describe("the Name-only column set (T11, B4, J3)", () => {
   it("should show no column after Name outside a search, and Location while searching", () => {
      for(const t of [0, 100, 360, 500, 660, 747, 1200]) {
         for(const checkboxes of [false, true]) {
            const layout = computeColumns(t, false, checkboxes, LIBRARY_COLUMNS);
            expect(layout.columns, "T " + t).toEqual([]);
            expect(layout.name).toBeGreaterThanOrEqual(200);
         }
      }

      // a search covers subfolders, so it shows where each result is
      expect(computeColumns(2000, true, false, LIBRARY_COLUMNS).columns).toEqual(["location"]);
   });

   it("should leave the worksheet set thresholds as they are", () => {
      const at = (t: number) => computeColumns(t, true, false, WORKSHEET_COLUMNS).columns;
      expect(at(359)).toEqual([]);
      expect(at(360)).toEqual(["createdBy"]);
      expect(at(500)).toEqual(["createdBy", "created"]);
      expect(at(660)).toEqual(["createdBy", "created", "location"]);
   });
});

describe("Save As of a table style (the path header reads styleName)", () => {
   async function saveAs(folder: string, otherTabs: any[] = []): Promise<any> {
      const library: any = { type: "tableStyle", label: "Clean", styleName: "Blue~Clean",
         newAsset: false, id: "16^524288^__NULL__^Table Styles/Blue/Clean^host-org",
         currentIndex: 0, undoRedoList: [{}] };
      // the success handler reads the pane in a timer, so wait for it before the test ends
      const showNotifications = vi.fn();
      const page: any = {
         stylePaneComponent: { showNotifications },
         openedTabs: otherTabs, focusedTab: { asset: library },
         modalService: { open: () => ({ result: Promise.resolve({ name: "Copy", folder }) }) },
         http: { post: () => of({ styleId: "s", lastModified: 1 }) },
         closeLibTab: vi.fn()
      };
      proto.saveTableStyleAs.call(page, library);
      await vi.waitFor(() => expect(showNotifications).toHaveBeenCalled());
      expect(library.label).toBe("Copy");
      return library;
   }

   it("should carry the chosen folder in the style's name", async () => {
      expect((await saveAs("Grey~Sub")).styleName).toBe("Grey~Sub~Copy");
   });

   it("should drop the old folder for a style saved at the top", async () => {
      expect((await saveAs(null)).styleName).toBe("Copy");
   });

   it("should save while a page tab, whose id is no asset id, is open", async () => {
      const libraryPage = { type: "datasources", asset: { id: "root-page:library", label: "Library" } };
      expect((await saveAs(null, [libraryPage])).label).toBe("Copy");
   });
});

describe("A save from a tab that no longer has the focus (save on close)", () => {
   const libraryPage = () => ({ type: "rootPage",
      asset: { id: "root-page:library", label: "Library", isModified: false } });

   function page(focused: any, extra: any): any {
      // no editor pane: the focused tab is the Library page
      return { openedTabs: [focused], focusedTab: focused, closeLibTab: vi.fn(), ...extra };
   }

   it("should rename the table style, not the focused tab", async () => {
      const library: any = { type: "tableStyle", label: "Untitled-1", newAsset: true,
         isModified: true, id: "16^524288^__NULL__^Table Style/Untitled-1^host-org",
         currentIndex: 0, undoRedoList: [{}] };
      const focused = libraryPage();
      const target = page(focused, {
         modalService: { open: () => ({ result: Promise.resolve({ name: "Copy", folder: null }) }) },
         http: { post: () => of({ styleId: "s", lastModified: 1 }) }
      });
      proto.saveTableStyleAs.call(target, library, true);
      await vi.waitFor(() => expect(library.label).toBe("Copy"));

      expect(library.isModified).toBe(false);
      expect(library.id).toContain("Copy");
      expect(focused.asset).toEqual(libraryPage().asset);
      expect(target.closeLibTab).toHaveBeenCalledWith(library);
   });

   it("should rename the script, not the focused tab", async () => {
      const script: any = { type: "script", label: "Untitled-1", newAsset: true,
         isModified: true, id: "4^4194305^__NULL__^Untitled-1^host-org" };
      const focused = libraryPage();
      const target = page(focused, {
         modalService: { open: () => ({ result: Promise.resolve({ name: "Copy" }) }) },
         http: { post: () => of("4^4194305^__NULL__^Copy^host-org") }
      });
      proto.saveScriptAs.call(target, script, true);
      await vi.waitFor(() => expect(script.label).toBe("Copy"));

      expect(script.id).toBe("4^4194305^__NULL__^Copy^host-org");
      expect(script.isModified).toBe(false);
      expect(focused.asset).toEqual(libraryPage().asset);
   });

   it("should save and close a script that is not focused", () => {
      const script: any = { type: "script", label: "kept", isModified: true,
         id: "4^4194305^__NULL__^kept^host-org", text: "" };
      const focused = libraryPage();
      const answers = [of({}), of("")];
      const target = page(focused, { http: { post: () => answers.shift() } });
      proto.saveScript.call(target, script, true);

      expect(script.isModified).toBe(false);
      expect(target.closeLibTab).toHaveBeenCalledWith(script);
      expect(focused.asset).toEqual(libraryPage().asset);
   });
});
