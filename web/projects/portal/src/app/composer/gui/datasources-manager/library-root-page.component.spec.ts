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
 * Bug #84831 step 4: the Library page (the shared page with the Library strategy). The listing is
 * the real answer of `POST asset_tree` for the Library root, the two sections and the style
 * folders: AssetEntry serializer shape with the `styleID`, `styleName`, `folder` and `source`
 * properties the server sets. Expected values come from criteria.md of step 4 (the id in each
 * test name): chrome, root rows and counts, toolbars per folder, no selection controls, menus,
 * panels, states, search, open, rename, delete, refusals, a folder that is gone, the change feed.
 */
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { NEVER, of } from "rxjs";
import { vi } from "vitest";
import { StompClientService } from "../../../../../../shared/stomp/stomp-client.service";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { ComponentTool } from "../../../common/util/component-tool";
import { DatasourcesManagerService } from "../../services/datasources-manager.service";
import { ComposerTabModel } from "../composer-tab-model";
import { LibraryRootPageComponent } from "./library-root-page.component";

const TYPE_ID: { [type: string]: number } = {
   TABLE_STYLE_FOLDER: 524289, SCRIPT_FOLDER: 1048577, TABLE_STYLE: 524288, SCRIPT: 1048576
};

/** An entry as the server serializes it in the tree answer (scope 16, no user). */
function entry(type: AssetType, path: string, properties: any = {}): any {
   return {
      scope: 16, type, user: null, path, alias: null, properties, organization: "host-org",
      folder: type === AssetType.TABLE_STYLE_FOLDER || type === AssetType.SCRIPT_FOLDER,
      identifier: "16^" + TYPE_ID[type] + "^__NULL__^" + path + "^host-org"
   };
}

function node(label: string, data: any): any {
   return { label, data, leaf: !data.folder, expanded: false, children: [] };
}

const TABLE_STYLES = node("Table Styles", entry(AssetType.TABLE_STYLE_FOLDER, "/Table Styles"));
const SCRIPTS = node("Scripts", entry(AssetType.SCRIPT_FOLDER, "/Scripts"));
const styleFolder = (name: string, parent = "Table Styles") => node(name,
   entry(AssetType.TABLE_STYLE_FOLDER, parent + "/" + name,
      { folder: parent === "Table Styles" ? name : parent.substring("Table Styles/".length) + "~" + name,
        source: name }));
const style = (name: string, parent = "Table Styles/Blue") => node(name,
   entry(AssetType.TABLE_STYLE, parent + "/" + name,
      { folder: parent.substring("Table Styles/".length), source: name,
        styleName: parent.substring("Table Styles/".length) + "~" + name, styleID: "id-" + name }));
const script = (name: string) => node(name,
   entry(AssetType.SCRIPT, "Scripts/" + name, { source: name }));

const FOLDERS = ["Bands", "Blue", "Columns", "Grey", "Light", "Modern", "Simple", "User Defined"];

/** The server's children by the path of the target entry. */
function listing(overrides: { [path: string]: any[] } = {}): { [path: string]: any[] } {
   return {
      "/": [TABLE_STYLES, SCRIPTS],
      "/Table Styles": FOLDERS.map(name => styleFolder(name)),
      "/Scripts": [script("alpha"), script("beta"), script("gamma"), script("delta"),
         script("epsilon")],
      "Table Styles/Blue": [styleFolder("Sub", "Table Styles/Blue"), style("blue-1"), style("blue-2")],
      "Table Styles/Blue/Sub": [style("sub-style", "Table Styles/Blue/Sub")],
      "Table Styles/Grey": [style("grey-only", "Table Styles/Grey")],
      ...overrides
   };
}

const answer = (...children: any[]): any => ({ treeNodeModel: { label: "root", children } });

describe("LibraryRootPageComponent", () => {
   let fixture: ComponentFixture<LibraryRootPageComponent>;
   let component: LibraryRootPageComponent;
   let http: HttpTestingController;
   let manager: DatasourcesManagerService;
   let el: HTMLElement;
   let stompConnect: any;
   let server: { [path: string]: any[] };

   const isTree = (r: any) => r.method === "POST" && r.url.endsWith("api/composer/asset_tree");
   const REMOVE = (r: any) => r.url.endsWith("composer/asset-tree/remove-asset");
   const RENAME = (r: any) => r.url.endsWith("composer/asset-tree/rename-asset");
   const ADD = (r: any) => r.url.endsWith("composer/asset-tree/add-folder");

   /** Answer every pending listing from the server map (a missing path answers with an empty list). */
   function serve(): string[] {
      const targets: string[] = [];

      for(let i = 0; i < 12; i++) {
         const calls = http.match(isTree);

         if(calls.length === 0) {
            break;
         }

         for(const call of calls) {
            const target = call.request.body.targetEntry.path;
            targets.push(target);
            call.flush(answer(...(server[target] ?? [])));
         }
      }

      fixture.detectChanges();
      return targets;
   }

   function create(width = 1189, map: { [path: string]: any[] } = {}) {
      server = listing(map);
      fixture = TestBed.createComponent(LibraryRootPageComponent);
      component = fixture.componentInstance;
      component.width = width;
      el = fixture.nativeElement;
      fixture.detectChanges();
      serve();
      document.body.appendChild(el);
   }

   const rows = () => Array.from(el.querySelectorAll<HTMLElement>(".dsm-body [role=row]"));
   const rowOf = (name: string) =>
      rows().find(r => r.querySelector(".dsm-name-text")?.textContent.trim() === name);
   const names = () => rows().map(r => r.querySelector(".dsm-name-text").textContent.trim());
   const buttons = () => Array.from(el.querySelectorAll(".dsm-toolbar .dsm-btn"))
      .map(b => b.textContent.trim());

   function click(target: Element, init: MouseEventInit = {}): void {
      target.dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true, ...init }));
      fixture.detectChanges();
   }

   function open(name: string): void {
      rowOf(name).dispatchEvent(new MouseEvent("dblclick", { bubbles: true }));
      serve();
   }

   function menu(name: string): HTMLElement[] {
      click(rowOf(name).querySelector(".dsm-row-menu"));
      return Array.from(el.querySelectorAll<HTMLElement>(".dsm-menu [role=menuitem]"));
   }

   const item = (name: string, id: string) => menu(name).find(i => i.getAttribute("data-item") === id);

   function key(target: Element, k: string, init: KeyboardEventInit = {}): void {
      target.dispatchEvent(new KeyboardEvent("keydown", { key: k, bubbles: true, cancelable: true,
         ...init }));
      fixture.detectChanges();
   }

   const tabOf = (id: string, type = "script", label = "x") =>
      new ComposerTabModel(<any> type, <any> { id, label });

   /** The name dialog answers `name`; the dialogs it showed are returned in order. */
   function pickName(name: string): any[] {
      const dialogs: any[] = [];
      vi.spyOn(ComponentTool, "showDialog").mockImplementation((_m: any, _c: any, onOk: any) => {
         const dialog: any = {};
         dialogs.push(dialog);
         onOk(name);
         return dialog;
      });
      return dialogs;
   }

   function confirm(...answers: string[]) {
      const dialog = vi.spyOn(ComponentTool, "showMessageDialog");
      answers.forEach(a => dialog.mockResolvedValueOnce(<any> a));
      return dialog;
   }

   async function sent(match: (r: any) => boolean) {
      return vi.waitFor(() => {
         const found = http.match(match);
         expect(found.length).toBe(1);
         return found[0];
      });
   }

   beforeEach(() => {
      stompConnect = vi.fn().mockReturnValue(NEVER);
      TestBed.configureTestingModule({
         providers: [provideHttpClient(), provideHttpClientTesting(),
            { provide: StompClientService, useValue: { connect: (...a: any[]) => stompConnect(...a) } }]
      });
      http = TestBed.inject(HttpTestingController);
      manager = TestBed.inject(DatasourcesManagerService);
   });

   afterEach(() => {
      vi.useRealTimers();
      vi.restoreAllMocks();
      el?.remove();
   });

   describe("the root (B1-B13)", () => {
      it("B1 should list the Library root with the tree's call and then count each section", () => {
         server = listing();
         fixture = TestBed.createComponent(LibraryRootPageComponent);
         fixture.componentInstance.width = 1189;
         fixture.detectChanges();
         const first = http.expectOne(isTree);
         expect(first.request.body.targetEntry.identifier).toBe("16^10^__NULL__^/");
         expect(first.request.body.targetEntry.scope).toBe(16);
         first.flush(answer(TABLE_STYLES, SCRIPTS));
         const calls = http.match(isTree);
         const targets = calls.map(call => call.request.body.targetEntry.path);
         calls.forEach(call => call.flush(answer()));
         expect(targets.sort()).toEqual(["/Scripts", "/Table Styles"]);
      });

      it("B1 should show the title, the subtitle, and the prompt", () => {
         create();
         expect(el.querySelector(".dsm-title").textContent).toBe("_#(js:Library)");
         expect(el.querySelector(".dsm-subtitle").textContent)
            .toBe("_#(js:Table styles and scripts shared by your dashboards.)");
         expect(el.querySelector(".dsm-panel .dsm-state-title").textContent)
            .toBe("_#(js:Select an item)");
         expect(el.querySelector(".dsm-panel .dsm-state-line").textContent)
            .toBe("_#(js:See its details here.)");
      });

      it("B2, C4 should offer Refresh only at the root", () => {
         create();
         expect(buttons()).toEqual(["_#(Refresh)"]);
         expect(el.querySelector(".dsm-new-source")).toBeNull();
         expect(el.querySelector(".dsm-new-folder")).toBeNull();
         expect(el.querySelector(".dsm-test")).toBeNull();
      });

      it("B2 should add the toolbar Details button below pane 1100 and keep Refresh the only action", () => {
         create(1000);
         expect(buttons()).toEqual(["_#(Refresh)", "_#(Details)"]);
      });

      it("B3 should have no search box, note or banner at the root", () => {
         create();
         expect(el.querySelector(".dsm-search")).toBeNull();
         expect(el.querySelector(".dsm-search-note")).toBeNull();
         expect(el.querySelector(".dsm-banner")).toBeNull();
      });

      it("B4 should have the Name column only, at every width", () => {
         for(const width of [1189, 1100, 1099, 815, 605]) {
            create(width);
            const heads = Array.from(el.querySelectorAll(".dsm-row--head [role=columnheader]"))
               .map(h => h.textContent.trim()).filter(t => !!t);
            expect(heads, "width " + width).toEqual(["_#(Name)"]);
            expect(el.querySelector(".dsm-cell--created-by"), "width " + width).toBeNull();
            expect(el.querySelector(".dsm-cell--created"), "width " + width).toBeNull();
            expect(el.querySelector(".dsm-cell--location"), "width " + width).toBeNull();
            expect(el.querySelector(".dsm-cell--type"), "width " + width).toBeNull();
            fixture.destroy();
            el.remove();
         }
      });

      it("B5, N1 should list the two section rows sorted by name, Scripts first", () => {
         create();
         expect(names()).toEqual(["_#(js:Scripts)", "_#(js:Table Styles)"]);
         expect(el.querySelector(".dsm-cell--name").getAttribute("aria-sort")).toBe("ascending");
      });

      it("B6 should count the folders of Table Styles and the scripts of Scripts", () => {
         create();
         const counts = (name: string) => rowOf(name).querySelector(".dsm-count").textContent;
         // the message text of a test build is the literal; the number is the count of the listing
         expect(counts("_#(js:Table Styles)")).toBe("_#(js:8 folders)");
         expect(counts("_#(js:Scripts)")).toBe("_#(js:5 scripts)");
      });

      it("B6 should use the singular for one, count only folders, and write 0 as plural", () => {
         create(1189, { "/Table Styles": [styleFolder("Blue"), style("loose", "Table Styles")],
            "/Scripts": [script("only")] });
         expect(rowOf("_#(js:Table Styles)").querySelector(".dsm-count").textContent).toBe("_#(js:1 folder)");
         expect(rowOf("_#(js:Scripts)").querySelector(".dsm-count").textContent).toBe("_#(js:1 script)");
         fixture.destroy();
         el.remove();
         create(1189, { "/Table Styles": [], "/Scripts": [] });
         expect(rowOf("_#(js:Table Styles)").querySelector(".dsm-count").textContent).toBe("_#(js:0 folders)");
         expect(rowOf("_#(js:Scripts)").querySelector(".dsm-count").textContent).toBe("_#(js:0 scripts)");
      });

      it("B8 should not hide the Library counts from screen readers", () => {
         create();
         for(const row of rows()) {
            const count = row.querySelector(".dsm-count");
            expect(count).not.toBeNull();
            expect(count.hasAttribute("aria-hidden")).toBe(false);
         }
      });

      it("C17 should list one row for a user who reads one section only", () => {
         create(1189, { "/": [SCRIPTS] });
         expect(names()).toEqual(["_#(js:Scripts)"]);
      });

      it("C18 should say the folder is empty for a user who reads neither section", () => {
         create(1189, { "/": [] });
         expect(el.querySelector(".dsm-state--empty .dsm-state-title").textContent)
            .toBe("_#(js:This folder is empty)");
         expect(el.querySelector(".dsm-empty-new")).toBeNull();
         expect(el.querySelector(".dsm-state--empty .dsm-state-line")).toBeNull();
      });

      it("B9, N11 should show no checkbox column and no bulk bar for one or two selected rows", () => {
         create();
         click(rowOf("_#(js:Scripts)"));
         expect(el.querySelector(".dsm-bulkbar")).toBeNull();
         expect(el.querySelector(".dsm-checkbox")).toBeNull();
         click(rowOf("_#(js:Table Styles)"), { ctrlKey: true });
         click(rowOf("_#(js:Scripts)"), { shiftKey: true });
         expect(el.querySelector(".dsm-bulkbar")).toBeNull();
         expect(el.querySelector(".dsm-cell--check")).toBeNull();
         expect(el.querySelector(".dsm-select-all")).toBeNull();
         // a click selects one row; the selected-row bar stays (N11)
         expect(el.querySelectorAll(".dsm-row--selected").length).toBe(1);
         expect(rowOf("_#(js:Scripts)").classList.contains("dsm-row--selected")).toBe(true);
      });

      it("B9 should not select all with Ctrl+A", () => {
         create();
         click(rowOf("_#(js:Scripts)"));
         key(rowOf("_#(js:Scripts)"), "a", { ctrlKey: true });
         expect(el.querySelectorAll(".dsm-row--selected").length).toBe(1);
         expect(el.querySelector(".dsm-bulkbar")).toBeNull();
      });

      it("B11, B19 should have the single current crumb Library at the root and no folder actions", () => {
         create();
         const crumbs = el.querySelectorAll(".dsm-crumb");
         expect(crumbs.length).toBe(1);
         expect(crumbs[0].textContent).toBe("_#(js:Library)");
         expect(crumbs[0].getAttribute("aria-current")).toBe("page");
         expect(el.querySelector(".dsm-folder-actions")).toBeNull();
      });

      it("B12 should toggle the Name sort", () => {
         create();
         click(el.querySelector(".dsm-cell--name .dsm-sort"));
         expect(el.querySelector(".dsm-cell--name").getAttribute("aria-sort")).toBe("descending");
         expect(names()).toEqual(["_#(js:Table Styles)", "_#(js:Scripts)"]);
         click(el.querySelector(".dsm-cell--name .dsm-sort"));
         expect(names()).toEqual(["_#(js:Scripts)", "_#(js:Table Styles)"]);
      });

      it("B13 should say Loading... while the listing is pending", () => {
         server = listing();
         fixture = TestBed.createComponent(LibraryRootPageComponent);
         el = fixture.nativeElement;
         fixture.detectChanges();
         expect(el.querySelector(".dsm-state--loading").textContent).toContain("_#(Loading...)");
         serve();
      });

      it("B13 should show Could not load the library when the listing fails", () => {
         fixture = TestBed.createComponent(LibraryRootPageComponent);
         el = fixture.nativeElement;
         fixture.detectChanges();
         http.expectOne(isTree).flush("boom", { status: 500, statusText: "Server Error" });
         fixture.detectChanges();
         expect(el.querySelector(".dsm-state--error .dsm-chip-text").textContent)
            .toBe("_#(js:Could not load the library)");
      });

      it("B15 should draw the folder icon for the sections", () => {
         create();
         for(const name of ["_#(js:Scripts)", "_#(js:Table Styles)"]) {
            expect(rowOf(name).querySelector(".dsm-name-icon").className).toContain("folder-icon");
         }
      });

      it("B15 should draw the tree's icons for a style folder, a table style and a script", () => {
         create();
         open("_#(js:Table Styles)");
         open("Blue");
         expect(rowOf("Sub").querySelector(".dsm-name-icon").className).toContain("folder-icon");
         expect(rowOf("blue-1").querySelector(".dsm-name-icon").className).toContain("style-icon");
         component.go({ path: "Scripts" });
         serve();
         expect(rowOf("alpha").querySelector(".dsm-name-icon").className).toContain("javascript-icon");
      });

      it("B16 should show no date and no creator on any row, even when the entry carries them", () => {
         create(1189, { "/": [node("Table Styles", { ...entry(AssetType.TABLE_STYLE_FOLDER,
            "/Table Styles"), createdUsername: "admin", createdDate: 1705446452789,
            modifiedDate: 1705446452789 }), SCRIPTS] });
         click(rowOf("_#(js:Table Styles)"));
         expect(el.textContent).not.toContain("admin");
         expect(el.textContent).not.toMatch(/\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}/);
      });
   });

   describe("the folder pages (C1-C9, C14)", () => {
      it("C1 should open the Table Styles row and offer Refresh, New Folder, New Table Styles", () => {
         create();
         open("_#(js:Table Styles)");
         expect(buttons()).toEqual(["_#(Refresh)", "_#(New Folder)", "_#(js:New Table Style)"]);
         expect(names()).toEqual(FOLDERS);
         expect(el.querySelector(".dsm-search").getAttribute("placeholder"))
            .toBe("_#(js:Search in this folder)");
         expect(Array.from(el.querySelectorAll(".dsm-crumb")).map(c => c.textContent))
            .toEqual(["_#(js:Library)", "_#(js:Table Styles)"]);
      });

      it("C2 should offer Refresh and New Folder only inside a style folder, and nested", () => {
         create();
         open("_#(js:Table Styles)");
         open("Blue");
         expect(buttons()).toEqual(["_#(Refresh)", "_#(New Folder)"]);
         expect(names()).toEqual(["Sub", "blue-1", "blue-2"]);
         open("Sub");
         expect(buttons()).toEqual(["_#(Refresh)", "_#(New Folder)"]);
         expect(names()).toEqual(["sub-style"]);
      });

      it("C14 should list a nested folder with the entry the server listed, folder property included", () => {
         create();
         open("_#(js:Table Styles)");
         component.go({ path: "Table Styles/Blue" });
         const calls = http.match(isTree);
         expect(calls.length).toBe(1);
         expect(calls[0].request.body.targetEntry.properties.folder).toBe("Blue");
         calls[0].flush(answer(...server["Table Styles/Blue"]));
         fixture.detectChanges();
         component.go({ path: "Table Styles/Blue/Sub" });
         const nested = http.expectOne(isTree);
         expect(nested.request.body.targetEntry.properties.folder).toBe("Blue~Sub");
         nested.flush(answer(...server["Table Styles/Blue/Sub"]));
         fixture.detectChanges();
         expect(names()).toEqual(["sub-style"]);
      });

      it("C3 should offer Refresh and New Script Function for Scripts", () => {
         create();
         open("_#(js:Scripts)");
         expect(buttons()).toEqual(["_#(Refresh)", "_#(js:New Script Function)"]);
         expect(names()).toEqual(["alpha", "beta", "delta", "epsilon", "gamma"]);
      });

      it("C6 should go up with the crumb and Backspace and do nothing at the root", () => {
         create();
         open("_#(js:Table Styles)");
         click(el.querySelector("a.dsm-crumb"));
         serve();
         expect(component.path).toBe("");
         open("_#(js:Table Styles)");
         open("Blue");
         click(rowOf("Sub"));
         key(rowOf("Sub"), "Backspace");
         serve();
         expect(component.path).toBe("Table Styles");
         click(el.querySelector("a.dsm-crumb"));
         serve();
         click(rowOf("_#(js:Scripts)"));
         key(rowOf("_#(js:Scripts)"), "Backspace");
         expect(component.path).toBe("");
      });

      it("C6 should open a folder with Enter", () => {
         create();
         click(rowOf("_#(js:Table Styles)"));
         key(rowOf("_#(js:Table Styles)"), "Enter");
         serve();
         expect(component.path).toBe("Table Styles");
      });

      it("C7 should show the note and filter by name in the shown folder, with no banner or Location", () => {
         create();
         open("_#(js:Table Styles)");
         expect(el.querySelector(".dsm-search-note").textContent).toBe("_#(js:Searching this folder only)");
         component.onSearchInput("gr");
         component["runSearch"]();
         serve();
         expect(names()).toEqual(["Grey"]);
         expect(el.querySelector(".dsm-banner")).toBeNull();
         expect(el.querySelector(".dsm-cell--location")).toBeNull();
      });

      it("C8 should say No search results found. for a name of another folder, and restore on clear", () => {
         create();
         open("_#(js:Table Styles)");
         open("Blue");
         component.onSearchInput("grey-only");
         component["runSearch"]();
         serve();
         expect(el.querySelector(".dsm-state-title").textContent).toBe("_#(No search results found.)");
         component.onSearchInput("");
         serve();
         expect(names()).toEqual(["Sub", "blue-1", "blue-2"]);
      });

      it("C9 should keep the selected row while a search still shows it", () => {
         create();
         open("_#(js:Table Styles)");
         open("Blue");
         click(rowOf("blue-1"));
         component.onSearchInput("blue");
         component["runSearch"]();
         serve();
         expect(rowOf("blue-1").classList.contains("dsm-row--selected")).toBe(true);
         expect(el.querySelector(".dsm-panel-name").textContent).toBe("blue-1");
      });

      it("C16 should draw every row of a style folder with 300 styles", () => {
         create(1189, { "/Table Styles": [...FOLDERS.map(name => styleFolder(name)), styleFolder("many")],
            "Table Styles/many": Array.from({ length: 300 }, (_, i) =>
               style("s" + String(i).padStart(3, "0"), "Table Styles/many")) });
         open("_#(js:Table Styles)");
         component.go({ path: "Table Styles/many" });
         serve();
         expect(rows().length).toBe(300);
      });

      it("B14 should truncate a 120 character name and keep the full name as the tooltip", () => {
         const long = "x".repeat(120);
         create(1189, { "/Scripts": [script(long)] });
         open("_#(js:Scripts)");
         expect(rowOf(long).querySelector(".dsm-cell--name").getAttribute("title")).toBe(long);
      });

      it("B13 should say This folder is empty for an empty style folder, with no second line", () => {
         create(1189, { "Table Styles/Light": [] });
         open("_#(js:Table Styles)");
         open("Light");
         expect(el.querySelector(".dsm-state--empty .dsm-state-title").textContent)
            .toBe("_#(This folder is empty)");
         expect(el.querySelector(".dsm-state--empty .dsm-state-line")).toBeNull();
      });
   });

   describe("menus and panel (D1-D10)", () => {
      it("D1, D4 should offer Open, Rename, Delete for a style folder, a style and a script, no icons", () => {
         create();
         open("_#(js:Table Styles)");
         open("Blue");
         for(const name of ["Sub", "blue-1"]) {
            const items = menu(name);
            expect(items.map(i => i.getAttribute("data-item"))).toEqual(["open", "rename", "delete"]);
            expect(items.map(i => i.textContent.trim()))
               .toEqual(["_#(js:Open)", "_#(js:Rename)", "_#(js:Delete)"]);
            expect(el.querySelector(".dsm-menu i")).toBeNull();
            expect(el.querySelector(".dsm-menu [aria-disabled=true]")).toBeNull();
         }

         component.go({ path: "Scripts" });
         serve();
         expect(menu("alpha").map(i => i.getAttribute("data-item")))
            .toEqual(["open", "rename", "delete"]);
      });

      it("D3, N5 should offer Open only for the two section rows", () => {
         create();
         expect(menu("_#(js:Table Styles)").map(i => i.getAttribute("data-item"))).toEqual(["open"]);
         expect(menu("_#(js:Scripts)").map(i => i.getAttribute("data-item"))).toEqual(["open"]);
      });

      it("D5 should keep every item and button enabled for any row", () => {
         create();
         open("_#(js:Table Styles)");
         expect(el.querySelectorAll("[aria-disabled=true], button:disabled").length).toBe(0);
      });

      it("D7, D8 should show Name, Kind, Items and an Open button for a folder", () => {
         create();
         open("_#(js:Table Styles)");
         click(rowOf("Blue"));
         const labels = Array.from(el.querySelectorAll(".dsm-details dt")).map(d => d.textContent);
         expect(labels).toEqual(["_#(Name)", "_#(Kind)", "_#(Items)"]);
         const values = Array.from(el.querySelectorAll(".dsm-details dd")).map(d => d.textContent);
         expect(values[0]).toBe("Blue");
         expect(values[1]).toBe("_#(js:Folder)");
         serve();
         expect(el.querySelectorAll(".dsm-details dd")[2].textContent).toBe("3");
         expect(Array.from(el.querySelectorAll(".dsm-panel-buttons button")).map(b => b.textContent.trim()))
            .toEqual(["_#(Open)"]);
         expect(el.querySelector(".dsm-panel-buttons .btn-primary")).toBeNull();
         expect(el.querySelector(".dsm-panel-buttons .btn-default")).not.toBeNull();
         expect(el.textContent).not.toContain("_#(Created)");
         expect(el.textContent).not.toContain("_#(Modified)");
      });

      it("D7 should show the number of children of a section row at once, from the root listing", () => {
         create();
         click(rowOf("_#(js:Scripts)"));
         expect(el.querySelectorAll(".dsm-details dd")[2].textContent).toBe("5");
         http.expectNone(isTree);
      });

      it("D7, D8 should show Name and Kind for a style and a script", () => {
         create();
         open("_#(js:Table Styles)");
         open("Blue");
         click(rowOf("blue-1"));
         expect(Array.from(el.querySelectorAll(".dsm-details dt")).map(d => d.textContent))
            .toEqual(["_#(Name)", "_#(Kind)"]);
         expect(el.querySelectorAll(".dsm-details dd")[1].textContent).toBe("_#(js:Table Style)");
         component.go({ path: "Scripts" });
         serve();
         click(rowOf("alpha"));
         expect(el.querySelectorAll(".dsm-details dd")[1].textContent).toBe("_#(js:Script)");
      });

      it("D11 should show the panel in a drawer below pane 1100, opened by Details", () => {
         create(1000);
         expect(el.querySelector(".dsm-panel")).toBeNull();
         click(el.querySelector(".dsm-toolbar .dsm-details"));
         expect(el.querySelector(".dsm-panel--overlay")).not.toBeNull();
      });

      it("D10 should open a folder from its panel with no tab", () => {
         create();
         const request = vi.spyOn(manager, "requestOpenLibraryAsset");
         click(rowOf("_#(js:Table Styles)"));
         click(el.querySelector(".dsm-panel-open"));
         serve();
         expect(component.path).toBe("Table Styles");
         expect(request).not.toHaveBeenCalled();
      });
   });

   describe("open and new (C12, D6)", () => {
      it("D6 should request the script editor with the entry's identifier", () => {
         create();
         open("_#(js:Scripts)");
         const request = vi.spyOn(manager, "requestOpenLibraryAsset");
         item("alpha", "open").click();
         expect(request).toHaveBeenCalledWith({ type: "script",
            assetId: "16^1048576^__NULL__^Scripts/alpha^host-org" });
      });

      it("D6 should request the table style editor with the style's id from the listing", () => {
         create();
         open("_#(js:Table Styles)");
         open("Blue");
         const request = vi.spyOn(manager, "requestOpenLibraryAsset");
         item("blue-1", "open").click();
         expect(request).toHaveBeenCalledWith({ type: "tableStyle",
            assetId: "16^524288^__NULL__^Table Styles/Blue/blue-1^host-org", styleId: "id-blue-1" });
      });

      it("D6 should open an item with Enter, from the panel and by double click", () => {
         create();
         open("_#(js:Scripts)");
         const request = vi.spyOn(manager, "requestOpenLibraryAsset");
         click(rowOf("alpha"));
         key(rowOf("alpha"), "Enter");
         click(el.querySelector(".dsm-panel-open"));
         rowOf("alpha").dispatchEvent(new MouseEvent("dblclick", { bubbles: true }));
         expect(request).toHaveBeenCalledTimes(3);
      });

      it("C12 should ask for a new table style and a new script from the toolbar buttons", () => {
         create();
         const newStyle = vi.spyOn(manager, "requestNewTableStyle");
         const newScript = vi.spyOn(manager, "requestNewScript");
         open("_#(js:Table Styles)");
         click(el.querySelector(".dsm-new-source"));
         expect(newStyle).toHaveBeenCalledTimes(1);
         expect(newScript).not.toHaveBeenCalled();
         component.go({ path: "Scripts" });
         serve();
         click(el.querySelector(".dsm-new-source"));
         expect(newScript).toHaveBeenCalledTimes(1);
         expect(newStyle).toHaveBeenCalledTimes(1);
      });
   });

   describe("New Folder (C10, C11)", () => {
      it("C10 should add a top-level folder under the Table Styles row, with the tree's help key", () => {
         create();
         open("_#(js:Table Styles)");
         const dialogs = pickName("Fresh");
         click(el.querySelector(".dsm-new-folder"));
         const request = http.expectOne(ADD);
         const body: any = request.request.body;
         expect(body.name).toBe("Fresh");
         expect(body.parent.type).toBe(AssetType.TABLE_STYLE_FOLDER);
         expect(body.parent.path).toBe("/Table Styles");
         expect(body.parent.properties.folder).toBeUndefined();
         expect(dialogs[0].helpLinkKey).toBe("CreateTableStyleFolder");
         request.flush(null);
         server["/Table Styles"] = [...server["/Table Styles"], styleFolder("Fresh")];
         serve();
         expect(rowOf("Fresh")).toBeDefined();
      });

      it("C10 should add a subfolder with the parent folder's own properties", () => {
         create();
         open("_#(js:Table Styles)");
         open("Blue");
         pickName("Inner");
         click(el.querySelector(".dsm-new-folder"));
         const request = http.expectOne(ADD);
         expect((<any> request.request.body).parent.properties.folder).toBe("Blue");
         expect((<any> request.request.body).parent.path).toBe("Table Styles/Blue");
         request.flush(null);
         serve();
      });

      it("C11 should show a refusal of the server in the message line for about 6 seconds", () => {
         vi.useFakeTimers();
         create();
         open("_#(js:Table Styles)");
         pickName("Blue");
         click(el.querySelector(".dsm-new-folder"));
         http.expectOne(ADD).flush({ type: "ERROR", message: "Duplicate Name" });
         fixture.detectChanges();
         expect(el.querySelector(".dsm-message").textContent).toBe("Duplicate Name");
         vi.advanceTimersByTime(6100);
         fixture.detectChanges();
         expect(el.querySelector(".dsm-message")).toBeNull();
         serve();
      });
   });

   describe("rename (E1, E2, E5, E7, E8, E9)", () => {
      it("E8, E9 should send the entry the server listed for a style, with its properties", () => {
         create();
         open("_#(js:Table Styles)");
         open("Blue");
         pickName("renamed");
         item("blue-1", "rename").click();
         const request = http.expectOne(RENAME);
         const body: any = request.request.body;
         expect(body.newName).toBe("renamed");
         expect(body.entry.type).toBe(AssetType.TABLE_STYLE);
         expect(body.entry.properties.styleID).toBe("id-blue-1");
         expect(body.entry.properties.styleName).toBe("Blue~blue-1");
         request.flush(null);
         server["Table Styles/Blue"] = [style("renamed")];
         serve();
         expect(rowOf("renamed").classList.contains("dsm-row--selected")).toBe(true);
      });

      it("E7 should use the script validators for a script and the asset validators for a style", () => {
         create();
         open("_#(js:Scripts)");
         const dialogs = pickName("renamed");
         item("alpha", "rename").click();
         http.expectOne(RENAME).flush(null);
         serve();
         expect(dialogs[0].validatorMessages.map((m: any) => m.validatorName))
            .toEqual(["required", "invalidJSFunctionName"]);
         component.go({ path: "Table Styles" });
         serve();
         item("Blue", "rename").click();
         http.expectOne(RENAME).flush(null);
         serve();
         expect(dialogs[1].validatorMessages.map((m: any) => m.validatorName))
            .toEqual(["required", "assetEntryBannedCharacters", "assetNameStartWithCharDigit"]);
      });

      it("E1 should refuse a script open in a tab with the script text and send nothing", () => {
         create();
         open("_#(js:Scripts)");
         component.openTabs = [tabOf("16^1048576^__NULL__^Scripts/alpha^host-org")];
         pickName("renamed");
         item("alpha", "rename").click();
         fixture.detectChanges();
         expect(el.querySelector(".dsm-message").textContent)
            .toBe("_#(js:repository.tree.renameForbidden)");
         http.expectNone(RENAME);
      });

      it("E1, E11 should refuse a script opened by Save As (an id without the script folder) after the id rewrite", () => {
         create();
         open("_#(js:Scripts)");
         const saved = tabOf("16^1048576^__NULL__^alpha^host-org", "script", "alpha");
         component.openTabs = [saved];
         pickName("renamed");
         item("alpha", "rename").click();
         fixture.detectChanges();
         expect(saved.asset.id).toBe("16^1048576^__NULL__^Script Function/alpha^host-org");
         expect(el.querySelector(".dsm-message").textContent)
            .toBe("_#(js:repository.tree.renameForbidden)");
         http.expectNone(RENAME);
      });

      it("E1 should refuse a script open under the tree's form (Script Function/x) or the listing's (Scripts/x)", () => {
         // the server lists the script as "Scripts/alpha"; the editor tab may carry either form
         for(const folder of ["Script Function", "Scripts"]) {
            create();
            open("_#(js:Scripts)");
            const tab = tabOf("16^1048576^__NULL__^" + folder + "/alpha^host-org", "script", "alpha");
            component.openTabs = [tab];
            pickName("renamed");
            item("alpha", "rename").click();
            fixture.detectChanges();
            expect(el.querySelector(".dsm-message").textContent)
               .toBe("_#(js:repository.tree.renameForbidden)");
            expect(tab.asset.id).toBe("16^1048576^__NULL__^" + folder + "/alpha^host-org");
            http.expectNone(RENAME);
         }
      });

      it("E1 should not refuse the rename of another script, and a script with the same name is the only match", () => {
         create();
         open("_#(js:Scripts)");
         component.openTabs = [tabOf("16^1048576^__NULL__^Script Function/zeta^host-org", "script", "zeta")];
         pickName("renamed");
         item("alpha", "rename").click();
         fixture.detectChanges();
         expect(el.querySelector(".dsm-message")?.textContent ?? "").not.toContain("renameForbidden");
         http.expectOne(RENAME);
      });

      it("E1 should refuse a style open in a tab, and a style folder with an open style, with the shared text", () => {
         create();
         open("_#(js:Table Styles)");
         component.openTabs = [tabOf("16^524288^__NULL__^Table Styles/Blue/blue-1^host-org", "tableStyle")];
         pickName("renamed");
         item("Blue", "rename").click();
         fixture.detectChanges();
         expect(el.querySelector(".dsm-message").textContent)
            .toBe("_#(js:common.tree.renameForbidden)");
         http.expectNone(RENAME);
         open("Blue");
         item("blue-1", "rename").click();
         http.expectNone(RENAME);
      });

      it("E2 should not refuse Blue for a style open in Blue2, but refuse Blue2", () => {
         create(1189, { "/Table Styles": [styleFolder("Blue"), styleFolder("Blue2")] });
         open("_#(js:Table Styles)");
         component.openTabs = [tabOf("16^524288^__NULL__^Table Styles/Blue2/s^host-org", "tableStyle")];
         pickName("renamed");
         item("Blue", "rename").click();
         http.expectOne(RENAME).flush(null);
         serve();
         item("Blue2", "rename").click();
         http.expectNone(RENAME);
      });

      it("E6 should show the server's refusal text and not reload", () => {
         create();
         open("_#(js:Scripts)");
         pickName("renamed");
         item("alpha", "rename").click();
         http.expectOne(RENAME).flush({ type: "ERROR", message: "composer.nopermission.rename" });
         fixture.detectChanges();
         expect(el.querySelector(".dsm-message").textContent).toBe("composer.nopermission.rename");
         http.expectNone(isTree);
      });

      it("E5 should keep the focus on the renamed row", () => {
         create();
         open("_#(js:Scripts)");
         pickName("zeta");
         item("alpha", "rename").click();
         http.expectOne(RENAME).flush(null);
         server["/Scripts"] = [script("zeta"), script("beta")];
         serve();
         expect(component.focusKey).toBe("Scripts/zeta");
      });

      it("E8 should not rename a section row (F2)", () => {
         create();
         click(rowOf("_#(js:Scripts)"));
         key(rowOf("_#(js:Scripts)"), "F2");
         http.expectNone(RENAME);
      });
   });

   describe("delete (E3-E6)", () => {
      it("E3 should ask the single text for a style, close its tab and send the listed entry", async () => {
         create();
         open("_#(js:Table Styles)");
         open("Blue");
         const closed: ComposerTabModel[] = [];
         component.openTabs = [tabOf("16^524288^__NULL__^Table Styles/Blue/blue-1^host-org", "tableStyle")];
         component.tabClose.subscribe(t => closed.push(t));
         const dialog = confirm("ok");
         item("blue-1", "delete").click();
         const request = await sent(REMOVE);
         expect(dialog.mock.calls[0][2]).toBe("_#(js:common.tree.deleteSelected)");
         expect(closed).toEqual([component.openTabs[0]]);
         expect((<any> request.request.body).entry.properties.styleID).toBe("id-blue-1");
         http.expectNone(isTree);
         request.flush(null);
         server["Table Styles/Blue"] = [styleFolder("Sub", "Table Styles/Blue"), style("blue-2")];
         serve();
         expect(rowOf("blue-1")).toBeUndefined();
      });

      it("E3 should ask the folder text for a style folder and close the open style inside it only", async () => {
         create();
         open("_#(js:Table Styles)");
         const closed: ComposerTabModel[] = [];
         component.openTabs = [tabOf("16^524288^__NULL__^Table Styles/Blue/blue-1^host-org", "tableStyle"),
            tabOf("16^524288^__NULL__^Table Styles/Blue2/s^host-org", "tableStyle")];
         component.tabClose.subscribe(t => closed.push(t));
         const dialog = confirm("ok");
         item("Blue", "delete").click();
         const request = await sent(REMOVE);
         expect(dialog.mock.calls[0][2]).toBe("_#(js:common.tree.removeFolder)");
         expect((<any> request.request.body).entry.folder).toBe(true);
         expect((<any> request.request.body).entry.properties.folder).toBe("Blue");
         expect(closed).toEqual([component.openTabs[0]]);
         request.flush(null);
         serve();
      });

      it("E4 should show the server's confirmation for a script and delete only after OK", async () => {
         create();
         open("_#(js:Scripts)");
         const dialog = confirm("ok", "ok");
         item("alpha", "delete").click();
         (await sent(REMOVE)).flush({ type: "CONFIRM", message: "Used by other assets" });
         await vi.waitFor(() => expect(dialog.mock.calls.length).toBe(2));
         expect(dialog.mock.calls[1][2]).toBe("Used by other assets");
         const confirmed = await sent(REMOVE);
         expect((<any> confirmed.request.body).confirmed).toBe(true);
         confirmed.flush(null);
         serve();
      });

      it("E4 should delete nothing when the server's confirmation is cancelled", async () => {
         create();
         open("_#(js:Scripts)");
         confirm("ok", "cancel");
         item("alpha", "delete").click();
         (await sent(REMOVE)).flush({ type: "CONFIRM", message: "Used by other assets" });
         await new Promise(resolve => setTimeout(resolve, 20));
         http.expectNone(REMOVE);
         http.expectNone(isTree);
      });

      it("E3 should send nothing on Cancel", async () => {
         create();
         open("_#(js:Scripts)");
         const dialog = confirm("cancel");
         item("alpha", "delete").click();
         await vi.waitFor(() => expect(dialog).toHaveBeenCalled());
         http.expectNone(REMOVE);
      });

      it("E6 should show the server's refusal and keep the row selected", async () => {
         create();
         open("_#(js:Scripts)");
         click(rowOf("alpha"));
         confirm("ok");
         item("alpha", "delete").click();
         (await sent(REMOVE)).flush({ type: "ERROR", message: "composer.nopermission.delete" });
         fixture.detectChanges();
         expect(el.querySelector(".dsm-message").textContent).toBe("composer.nopermission.delete");
         expect(rowOf("alpha").classList.contains("dsm-row--selected")).toBe(true);
         http.expectNone(isTree);
      });

      it("E5 should focus the next row after a delete, else the previous", async () => {
         create();
         open("_#(js:Scripts)");
         confirm("ok", "ok");
         item("beta", "delete").click();
         (await sent(REMOVE)).flush(null);
         server["/Scripts"] = [script("alpha"), script("gamma"), script("delta"), script("epsilon")];
         serve();
         // sorted by name: alpha, delta, epsilon, gamma; beta was between alpha and delta
         expect(component.focusKey).toBe("Scripts/delta");
         item("gamma", "delete").click();
         (await sent(REMOVE)).flush(null);
         server["/Scripts"] = [script("alpha"), script("delta"), script("epsilon")];
         serve();
         // gamma was the last row: the previous one takes the focus
         expect(component.focusKey).toBe("Scripts/epsilon");
      });

      it("E10 should not offer Move or a drag", () => {
         create();
         open("_#(js:Scripts)");
         expect(el.textContent).not.toContain("_#(Move)");
         expect(rowOf("alpha").getAttribute("draggable")).toBe("false");
      });

      it("D1 should not delete a section row (Delete key)", () => {
         create();
         click(rowOf("_#(js:Scripts)"));
         key(rowOf("_#(js:Scripts)"), "Delete");
         http.expectNone(REMOVE);
      });
   });

   describe("a folder that is gone and the change feed (C15, F1-F4)", () => {
      it("C15 should go up to the nearest existing folder with the unavailable message", () => {
         create();
         open("_#(js:Table Styles)");
         open("Blue");
         open("Sub");
         // Sub is deleted elsewhere: it lists empty and Blue no longer lists it
         server["Table Styles/Blue"] = [style("blue-1")];
         server["Table Styles/Blue/Sub"] = [];
         component.reload();
         serve();
         expect(component.path).toBe("Table Styles/Blue");
         expect(component.message).toBe("_#(js:The folder is no longer available)");
         expect(names()).toEqual(["blue-1"]);
      });

      it("C15 should go up past a parent that is gone as well", () => {
         create();
         open("_#(js:Table Styles)");
         open("Blue");
         open("Sub");
         server["/Table Styles"] = FOLDERS.filter(f => f !== "Blue").map(f => styleFolder(f));
         server["Table Styles/Blue"] = [];
         server["Table Styles/Blue/Sub"] = [];
         component.reload();
         serve();
         expect(component.path).toBe("Table Styles");
         expect(component.message).toBe("_#(js:The folder is no longer available)");
      });

      it("F1, F4 should reload when an asset changes anywhere and keep the selected row", () => {
         vi.useFakeTimers();
         const conn = { subscribe: vi.fn(), disconnect: vi.fn() };
         stompConnect.mockReturnValue(of(conn));
         create();
         open("_#(js:Scripts)");
         click(rowOf("beta"));
         server["/Scripts"] = [script("alpha"), script("beta"), script("omega")];
         const handler = conn.subscribe.mock.calls.find(c => c[0] === "/user/asset-changed")[1];
         handler({ frame: { body: JSON.stringify({}) } });
         vi.advanceTimersByTime(600);
         serve();
         expect(rowOf("omega")).toBeDefined();
         expect(rowOf("beta").classList.contains("dsm-row--selected")).toBe(true);
      });

      it("F1 should release the connection when the page is destroyed", () => {
         const conn = { subscribe: vi.fn(), disconnect: vi.fn() };
         stompConnect.mockReturnValue(of(conn));
         create();
         fixture.destroy();
         expect(conn.disconnect).toHaveBeenCalledTimes(1);
      });

      it("F3 should reload the root and its counts with Refresh", () => {
         create();
         server["/Scripts"] = [script("only")];
         click(el.querySelector(".dsm-refresh"));
         serve();
         expect(rowOf("_#(js:Scripts)").querySelector(".dsm-count").textContent).toBe("_#(js:1 script)");
      });
   });
});
