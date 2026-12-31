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
 * DatasourcesManagerComponent - the Data Sources manager page of Composer (modern look).
 *
 * User goals:
 *   1. See every source of a folder with its connection status as a chip.
 *   2. Move around the table by keyboard (treegrid, roving tab stop), one selected row at a time.
 *   3. Test the selected sources and see each chip settle on its own.
 *   4. Understand why an action is unavailable (aria-disabled with a described reason).
 *   5. See the details of the selection in the panel, inline or as an overlay.
 *
 * Data Sources selects one row at a time. The multi-selection of the shared page (worksheet and
 * dashboard pages) is still tested here, with the profile switched by allowMultiSelection().
 */
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting, TestRequest } from "@angular/common/http/testing";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { vi } from "vitest";
import { DataSourceBrowserModel } from "../../../portal/data/data-datasource-browser/data-source-browser-model";
import { DataSourceInfo } from "../../../portal/data/model/data-source-info";
import { DatasourceEditorService } from "../../services/datasource-editor.service";
import { DataModelEntry } from "../../services/datasource-models.service";
import { DatasourcesManagerService } from "../../services/datasources-manager.service";
import { DatasourcesManagerComponent } from "./datasources-manager.component";
import { DATA_SOURCE_PROFILE } from "./root-page-strategy";

/** Messages are left as `_#(key)` in the unit tests. */
const t = (key: string) => `_#(${key})`;
/** The same for messages written in the TypeScript. */
const tj = (key: string) => `_#(js:${key})`;

function source(name: string, overrides: Partial<DataSourceInfo> = {}): DataSourceInfo {
   return {
      name, path: name, type: { name: "DATABASE", label: "Database" }, createdBy: "admin",
      createdDate: 100, createdDateLabel: "2026-12-09 16:02:37", dateFormat: "", editable: true,
      deletable: true, queryCreatable: true, viewCount: 0, modelCount: 0, vpmCount: 0, ...overrides
   };
}

function folder(name: string, path: string = name): DataSourceInfo {
   return source(name, { path, type: { name: "DATA_SOURCE_FOLDER", label: "Folder" }, createdBy: "" });
}

function model(list: DataSourceInfo[], overrides: Partial<DataSourceBrowserModel> = {}): DataSourceBrowserModel {
   return { dataSourceList: list, currentFolder: [], root: true, newDatasourceEnabled: true,
      newVpmEnabled: true, ...overrides };
}

const LIST = [folder("Examples"), source("Sales"), source("Orders"), source("Legacy")];

describe("DatasourcesManagerComponent", () => {
   let fixture: ComponentFixture<DatasourcesManagerComponent>;
   let component: DatasourcesManagerComponent;
   let http: HttpTestingController;
   let el: HTMLElement;

   const STATUS = {
      Sales: { connected: true, message: "Last connected 2026-12-09 16:02:37" },
      Orders: { connected: false, message: "connection error: ora-12541: tns:no listener" },
      Legacy: null as any
   };

   function browserRequest(): TestRequest {
      return http.expectOne(r => r.url.endsWith("api/data/datasources/browser"));
   }

   function statusRequests(): TestRequest[] {
      return http.match(r => r.url.endsWith("api/data/datasources/statuses"));
   }

   async function create(list: DataSourceInfo[] = LIST, width = 1189,
                         overrides: Partial<DataSourceBrowserModel> = {})
   {
      fixture = TestBed.createComponent(DatasourcesManagerComponent);
      component = fixture.componentInstance;
      component.width = width;
      el = fixture.nativeElement;
      fixture.detectChanges();
      browserRequest().flush(model(list, overrides));
      flushStatuses();
      fixture.detectChanges();
   }

   function flushStatuses(): void {
      for(const request of statusRequests()) {
         const paths: string[] = request.request.body.paths;
         request.flush(paths.map(p => (STATUS as any)[p] ?? null));
      }
   }

   function allowMultiSelection(): void {
      vi.spyOn(component, "profile", "get")
         .mockReturnValue({ ...DATA_SOURCE_PROFILE, selection: true });
      fixture.detectChanges();
   }

   function rows(): HTMLElement[] {
      return Array.from(el.querySelectorAll<HTMLElement>(".dsm-body [role=row]"));
   }

   function rowOf(name: string): HTMLElement {
      return rows().find(r => r.querySelector(".dsm-name-text")?.textContent.trim() === name);
   }

   function key(target: HTMLElement, name: string, init: KeyboardEventInit = {}): void {
      target.dispatchEvent(new KeyboardEvent("keydown", { key: name, bubbles: true, cancelable: true, ...init }));
      fixture.detectChanges();
   }

   function click(target: Element, init: MouseEventInit = {}): void {
      target.dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true, ...init }));
      fixture.detectChanges();
   }

   function button(selector: string): HTMLElement {
      return el.querySelector<HTMLElement>(selector);
   }

   beforeEach(() => {
      TestBed.configureTestingModule({
         imports: [DatasourcesManagerComponent],
         providers: [provideHttpClient(), provideHttpClientTesting()]
      });
      http = TestBed.inject(HttpTestingController);
   });

   afterEach(() => {
      vi.useRealTimers();
      vi.restoreAllMocks();
   });

   describe("list and status chips", () => {
      it("should list folders first, then sources, with the treegrid roles", async () => {
         await create();

         expect(el.querySelector("[role=treegrid]").getAttribute("aria-multiselectable")).toBe("false");
         expect(rows().map(r => r.querySelector(".dsm-name-text").textContent.trim()))
            .toEqual(["Examples", "Legacy", "Orders", "Sales"]);
         expect(rows().every(r => r.getAttribute("aria-level") === "1")).toBe(true);
         expect(rows()[0].getAttribute("aria-posinset")).toBe("1");
         expect(rows()[0].getAttribute("aria-setsize")).toBe("4");
      });

      it("should show Connected, Failed and Not tested chips with their own glyph and the server text", async () => {
         await create();

         const connected = rowOf("Sales").querySelector(".dsm-chip");
         expect(connected.classList).toContain("dsm-chip--connected");
         expect(connected.querySelector(".submit-icon")).not.toBeNull();
         expect(connected.textContent).toContain("Last connected 2026-12-09 16:02:37");

         const failed = rowOf("Orders").querySelector(".dsm-chip");
         expect(failed.classList).toContain("dsm-chip--failed");
         expect(failed.querySelector(".alert-circle-icon")).not.toBeNull();
         // the lowercase server text is shown as returned
         expect(failed.textContent).toContain("connection error: ora-12541");
         expect(failed.getAttribute("aria-label")).toContain("connection error: ora-12541");

         const untested = rowOf("Legacy").querySelector(".dsm-chip");
         expect(untested.classList).toContain("dsm-chip--untested");
         expect(untested.querySelector(".help-question-mark-icon")).not.toBeNull();
         expect(untested.textContent).toContain(tj("Not tested"));
      });

      it("should keep a folder row free of a status chip and a created by value", async () => {
         await create();

         expect(rowOf("Examples").querySelector(".dsm-chip")).toBeNull();
         expect(rowOf("Examples").querySelector(".dsm-cell--created-by").textContent.trim()).toBe("");
      });

      it("should reserve the expander slot on every row, empty without children", async () => {
         await create();

         for(const row of rows()) {
            expect(row.querySelector(".dsm-expander")).not.toBeNull();
            expect(row.querySelector(".dsm-expander-icon")).toBeNull();
            expect(row.hasAttribute("aria-expanded")).toBe(false);
         }
      });

      it("should request the saved statuses only (updateStatus false) on load", async () => {
         fixture = TestBed.createComponent(DatasourcesManagerComponent);
         fixture.detectChanges();
         browserRequest().flush(model(LIST));
         const requests = statusRequests();

         expect(requests.length).toBe(1);
         expect(requests[0].request.body.updateStatus).toBe(false);
         expect(requests[0].request.body.paths.sort()).toEqual(["Legacy", "Orders", "Sales"]);
         requests[0].flush([]);
      });
   });

   describe("columns", () => {
      it("should drop the Created column at E 1189 and keep Type, Status and Created by", async () => {
         await create(LIST, 1189);

         expect(el.querySelector(".dsm-row--head .dsm-cell--created")).toBeNull();
         expect(el.querySelector(".dsm-row--head .dsm-cell--created-by")).not.toBeNull();
         expect(el.querySelector(".dsm-row--head .dsm-cell--type")).not.toBeNull();
      });

      it("should show all five columns at E 900 and keep the same columns when the checkbox column appears", async () => {
         await create(LIST, 900);
         allowMultiSelection();
         const before = Array.from(el.querySelectorAll(".dsm-row--head [role=columnheader]"))
            .filter(h => !h.classList.contains("dsm-cell--check")).length;
         expect(el.querySelector(".dsm-row--head .dsm-cell--created")).not.toBeNull();

         click(rowOf("Sales"));
         click(rowOf("Orders"), { ctrlKey: true });

         const after = Array.from(el.querySelectorAll(".dsm-row--head [role=columnheader]"))
            .filter(h => !h.classList.contains("dsm-cell--check")).length;
         expect(el.querySelector(".dsm-row--head .dsm-cell--check")).not.toBeNull();
         expect(after).toBe(before);
      });
   });

   describe("sorting", () => {
      it("should mark the sorted header with aria-sort and reverse on a repeated press", async () => {
         await create();
         const nameHeader = el.querySelector<HTMLElement>(".dsm-row--head .dsm-cell--name");
         expect(nameHeader.getAttribute("aria-sort")).toBe("ascending");

         click(nameHeader.querySelector("button"));
         expect(nameHeader.getAttribute("aria-sort")).toBe("descending");
         // folders stay first
         expect(rows()[0].querySelector(".dsm-name-text").textContent.trim()).toBe("Examples");
         expect(rows()[1].querySelector(".dsm-name-text").textContent.trim()).toBe("Sales");
      });

      it("should order Status ascending as Failed, Not tested, Connected", async () => {
         await create();
         click(el.querySelector(".dsm-row--head .dsm-cell--status button"));

         expect(rows().slice(1).map(r => r.querySelector(".dsm-name-text").textContent.trim()))
            .toEqual(["Orders", "Legacy", "Sales"]);
      });

      it("should reset the sort when the folder changes and keep it on refresh", async () => {
         await create();
         click(el.querySelector(".dsm-row--head .dsm-cell--status button"));
         component.refresh();
         browserRequest().flush(model(LIST));
         flushStatuses();
         fixture.detectChanges();
         expect(component.sortKey).toBe("status");

         component.go({ path: "Examples" });
         browserRequest().flush(model([source("Inner")], { root: false, currentFolder: [folder("Examples")] }));
         flushStatuses();
         expect(component.sortKey).toBe("name");
      });
   });

   describe("keyboard", () => {
      it("should keep one tab stop in the body and move focus and selection with Up and Down", async () => {
         await create();
         expect(rows().filter(r => r.getAttribute("tabindex") === "0").length).toBe(1);

         key(rows()[0], "ArrowDown");
         expect(rows()[0].getAttribute("aria-selected")).toBe("true");
         key(rows()[0], "ArrowDown");
         expect(rows()[1].getAttribute("aria-selected")).toBe("true");
         expect(rows()[0].getAttribute("aria-selected")).toBe("false");
         expect(rows().filter(r => r.getAttribute("tabindex") === "0").length).toBe(1);
         expect(rows()[1].getAttribute("tabindex")).toBe("0");

         key(rows()[1], "ArrowUp");
         expect(rows()[0].getAttribute("aria-selected")).toBe("true");
      });

      it("should extend the selection with Shift+Down and select all with Ctrl+A", async () => {
         await create();
         allowMultiSelection();
         key(rows()[0], "ArrowDown");
         key(rows()[0], "ArrowDown", { shiftKey: true });
         key(rows()[1], "ArrowDown", { shiftKey: true });
         expect(rows().filter(r => r.getAttribute("aria-selected") === "true").length).toBe(3);

         key(rows()[2], "a", { ctrlKey: true });
         expect(rows().every(r => r.getAttribute("aria-selected") === "true")).toBe(true);
      });

      it("should toggle a row with Ctrl+Space", async () => {
         await create();
         allowMultiSelection();
         key(rows()[0], "ArrowDown");
         key(rows()[0], "ArrowDown", { shiftKey: true });
         key(rows()[1], " ", { ctrlKey: true });

         expect(rows()[1].getAttribute("aria-selected")).toBe("false");
         expect(rows()[0].getAttribute("aria-selected")).toBe("true");
      });

      it("should open the editor tab of a source with Enter and a folder with Enter", async () => {
         await create();
         const editors = TestBed.inject(DatasourceEditorService);
         const open = vi.spyOn(editors, "open").mockImplementation(() => {});

         key(rows()[1], "ArrowDown");
         key(rows()[1], "ArrowDown");
         key(rows()[1], "Enter");
         expect(open).toHaveBeenCalledWith(expect.objectContaining({ kind: "database", path: "Legacy" }));

         key(rows()[0], "ArrowUp");
         key(rows()[0], "Enter");
         const request = browserRequest();
         expect(request.request.params.get("path")).toBe("Examples");
         request.flush(model([source("Inner", { path: "Examples/Inner" })],
            { root: false, currentFolder: [folder("Examples")] }));
         flushStatuses();
         fixture.detectChanges();
         expect(document.activeElement).toBe(rows()[0]);
      });

      it("should show the breadcrumb once even when the server chain starts with the root folder", async () => {
         await create();
         component.go({ path: "Examples" });
         browserRequest().flush(model([], { root: false,
            currentFolder: [folder("", ""), folder("Examples")] }));
         fixture.detectChanges();
         expect(el.querySelector(".dsm-crumbs").textContent.replace(/\s+/g, " ").trim())
            .toBe("_#(js:Data Sources) / Examples");

         component.go({ path: "" });
         browserRequest().flush(model(LIST, { currentFolder: [folder("", "")] }));
         flushStatuses();
         fixture.detectChanges();
         expect(el.querySelector(".dsm-crumbs").textContent.replace(/\s+/g, " ").trim())
            .toBe("_#(js:Data Sources)");
      });

      it("should go to the parent folder with Backspace on any row but not in search results", async () => {
         await create();
         component.go({ path: "Examples/Sub" });
         browserRequest().flush(model([source("Inner", { path: "Examples/Sub/Inner" })],
            { root: false, currentFolder: [folder("Examples"), folder("Sub", "Examples/Sub")] }));
         flushStatuses();
         fixture.detectChanges();

         key(rows()[0], "ArrowDown");
         key(rows()[0], "Backspace");
         const parent = browserRequest();
         expect(parent.request.params.get("path")).toBe("Examples");
         parent.flush(model([folder("Sub", "Examples/Sub")],
            { root: false, currentFolder: [folder("Examples")] }));
         flushStatuses();
         fixture.detectChanges();
         expect(document.activeElement).toBe(rowOf("Sub"));

         component.searching = true;
         fixture.detectChanges();
         component.rows = [component["createRow"](source("Found"))];
         fixture.detectChanges();
         key(rows()[0], "Backspace");
         http.expectNone(r => r.url.endsWith("api/data/datasources/browser"));
      });

      it("should start Delete for the focused row and open the row menu with Shift+F10", async () => {
         await create();
         const del = vi.spyOn(component, "deleteRows").mockImplementation(() => {});
         key(rows()[1], "ArrowDown");
         key(rows()[1], "ArrowDown");
         key(rows()[1], "Delete");
         expect(del).toHaveBeenCalled();

         key(rows()[1], "F10", { shiftKey: true });
         expect(el.querySelector(".dsm-menu")).not.toBeNull();
         expect(Array.from(el.querySelectorAll(".dsm-menu [role=menuitem]")).map(i => i.getAttribute("data-item")))
            .toEqual(["details", "edit", "move", "refreshMetadata", "delete", "newQuery", "newDataModel",
                      "modelBrowser", "vpmBrowser"]);
      });

      it("should close an open menu with Esc before anything else", async () => {
         await create();
         key(rows()[1], "ArrowDown");
         key(rows()[1], "ArrowDown");
         key(rows()[1], "F10", { shiftKey: true });
         expect(el.querySelector(".dsm-menu")).not.toBeNull();

         key(el.querySelector<HTMLElement>(".dsm-menu-item"), "Escape");
         expect(el.querySelector(".dsm-menu")).toBeNull();
      });

      it("should rename a folder with F2", async () => {
         await create();
         const rename = vi.spyOn(component, "renameFolder").mockImplementation(() => {});
         key(rows()[0], "ArrowDown");
         key(rows()[0], "F2");

         expect(rename).toHaveBeenCalled();
      });
   });

   describe("single selection", () => {
      it("should keep one row selected through Ctrl, Shift and Ctrl+A, with no bulk bar", async () => {
         await create();
         const selected = () => rows().filter(r => r.getAttribute("aria-selected") === "true")
            .map(r => r.querySelector(".dsm-name-text").textContent.trim());

         click(rowOf("Sales"));
         click(rowOf("Orders"), { ctrlKey: true });
         expect(selected()).toEqual(["Orders"]);
         click(rowOf("Legacy"), { shiftKey: true });
         expect(selected()).toEqual(["Legacy"]);
         key(rowOf("Legacy"), "a", { ctrlKey: true });
         expect(selected()).toEqual(["Legacy"]);
         expect(el.querySelector(".dsm-bulkbar")).toBeNull();
         expect(el.querySelector(".dsm-checkbox")).toBeNull();
      });
   });

   describe("header checkbox", () => {
      it("should be mixed for some rows and activating from mixed selects all top-level rows", async () => {
         await create();
         allowMultiSelection();
         click(rowOf("Sales"));
         click(rowOf("Orders"), { ctrlKey: true });

         const all = el.querySelector<HTMLElement>(".dsm-select-all");
         expect(all.getAttribute("role")).toBe("checkbox");
         expect(all.getAttribute("aria-checked")).toBe("mixed");

         click(all);
         expect(all.getAttribute("aria-checked")).toBe("true");
         expect(rows().every(r => r.getAttribute("aria-selected") === "true")).toBe(true);

         click(all);
         expect(all.getAttribute("aria-checked")).toBe("false");
      });
   });

   describe("test connection", () => {
      it("should be aria-disabled with the reason described when only a folder is selected", async () => {
         await create();
         click(rowOf("Examples"));
         const test = button(".dsm-test");

         expect(test.getAttribute("aria-disabled")).toBe("true");
         const tip = el.querySelector("#" + test.getAttribute("aria-describedby"));
         expect(tip.textContent).toContain(tj("Select a data source to test"));

         test.click();
         expect(statusRequests().length).toBe(0);
      });

      it("should describe the button with the exact help text when a source is selected", async () => {
         await create();
         click(rowOf("Sales"));
         const test = button(".dsm-test");

         expect(test.getAttribute("aria-disabled")).toBe("false");
         expect(el.querySelector("#" + test.getAttribute("aria-describedby")).textContent.trim())
            .toBe(t("Tests the selected data sources now and saves the result as their status."));
      });

      // Feature #83800: the live test saves the status, so it needs the right to edit the source
      it("should disable Test connection with the permission reason for a source the user cannot edit", async () => {
         await create([source("Sales"), source("Locked", { editable: false })]);
         allowMultiSelection();
         click(rowOf("Locked"));
         const test = button(".dsm-test");

         expect(test.getAttribute("aria-disabled")).toBe("true");
         expect(el.querySelector("#" + test.getAttribute("aria-describedby")).textContent)
            .toContain(tj("You don't have permission to test this data source"));
         test.click();
         expect(statusRequests().length).toBe(0);

         // one source that cannot be tested blocks the whole selection, the reason wins
         click(rowOf("Sales"), { ctrlKey: true });
         expect(button(".dsm-test").getAttribute("aria-disabled")).toBe("true");
         button(".dsm-test").click();
         expect(statusRequests().length).toBe(0);
      });

      it("should send one parallel request per selected source with updateStatus true", async () => {
         await create();
         allowMultiSelection();
         click(rowOf("Sales"));
         click(rowOf("Orders"), { ctrlKey: true });
         click(rowOf("Legacy"), { ctrlKey: true });
         click(rowOf("Examples"), { ctrlKey: true });

         click(button(".dsm-test"));
         const requests = statusRequests();

         expect(requests.length).toBe(3);
         expect(requests.every(r => r.request.body.updateStatus === true)).toBe(true);
         expect(requests.map(r => r.request.body.paths).sort()).toEqual([["Legacy"], ["Orders"], ["Sales"]]);
         expect(requests.every(r => r.request.body.paths.length === 1)).toBe(true);
         expect(el.querySelectorAll(".dsm-body .dsm-chip--testing").length).toBe(3);
         expect(button(".dsm-test").getAttribute("aria-disabled")).toBe("true");
         expect(button(".dsm-test").textContent).toContain(t("Testing..."));
      });

      it("should settle each chip on its own and stay running until all have returned", async () => {
         await create();
         allowMultiSelection();
         click(rowOf("Sales"));
         click(rowOf("Orders"), { ctrlKey: true });
         click(button(".dsm-test"));
         const requests = statusRequests();
         const sales = requests.find(r => r.request.body.paths[0] === "Sales");
         const orders = requests.find(r => r.request.body.paths[0] === "Orders");

         sales.flush([{ connected: true, message: "Last connected now" }]);
         fixture.detectChanges();
         expect(rowOf("Sales").querySelector(".dsm-chip").classList).toContain("dsm-chip--connected");
         expect(rowOf("Orders").querySelector(".dsm-chip").classList).toContain("dsm-chip--testing");
         expect(component.testRunning).toBe(true);

         orders.flush([{ connected: false, message: "connection error: refused" }]);
         fixture.detectChanges();
         expect(rowOf("Orders").querySelector(".dsm-chip").classList).toContain("dsm-chip--failed");
         expect(component.testRunning).toBe(false);
      });

      it("should turn an unanswered request into a Failed chip after 60 seconds, leaving the others alone", async () => {
         await create();
         allowMultiSelection();
         click(rowOf("Sales"));
         click(rowOf("Orders"), { ctrlKey: true });
         vi.useFakeTimers();
         click(button(".dsm-test"));
         const requests = statusRequests();
         requests.find(r => r.request.body.paths[0] === "Orders")
            .flush([{ connected: true, message: "Last connected now" }]);

         vi.advanceTimersByTime(60001);
         fixture.detectChanges();

         const salesChip = rowOf("Sales").querySelector(".dsm-chip");
         expect(salesChip.classList).toContain("dsm-chip--failed");
         expect(salesChip.textContent).toContain("data.datasources.problemRetrievingDataSourceStatus");
         expect(rowOf("Orders").querySelector(".dsm-chip").classList).toContain("dsm-chip--connected");
         expect(component.testRunning).toBe(false);
      });

      it("should turn an HTTP error into a Failed chip", async () => {
         await create();
         click(rowOf("Sales"));
         click(button(".dsm-test"));
         statusRequests()[0].flush("boom", { status: 500, statusText: "Server Error" });
         fixture.detectChanges();

         expect(rowOf("Sales").querySelector(".dsm-chip").classList).toContain("dsm-chip--failed");
      });

      it("should refresh with updateStatus false and reload the list", async () => {
         await create();
         component.refresh();
         browserRequest().flush(model(LIST));
         const requests = statusRequests();

         expect(requests.length).toBe(1);
         expect(requests[0].request.body.updateStatus).toBe(false);
         requests[0].flush([]);
      });
   });

   describe("permissions", () => {
      it("should disable New data source and New folder with a described reason and an explanation line", async () => {
         await create(LIST, 1189, { newDatasourceEnabled: false });

         for(const selector of [".dsm-new-source", ".dsm-new-folder"]) {
            const btn = button(selector);
            expect(btn.getAttribute("aria-disabled")).toBe("true");
            expect(el.querySelector("#" + btn.getAttribute("aria-describedby")).textContent)
               .toContain(t("You don't have permission to create data sources here"));
         }

         expect(el.querySelector(".dsm-note").textContent).toContain(
            t("You can view data sources here but not create them. Ask an administrator for access."));
         // never hidden, and a click does nothing
         const editors = TestBed.inject(DatasourceEditorService);
         const open = vi.spyOn(editors, "open").mockImplementation(() => {});
         button(".dsm-new-source").click();
         expect(open).not.toHaveBeenCalled();
      });

      it("should open the listing editor tab from New data source in the current folder", async () => {
         await create();
         const editors = TestBed.inject(DatasourceEditorService);
         const open = vi.spyOn(editors, "open").mockImplementation(() => {});
         expect(button(".dsm-new-source").getAttribute("aria-disabled")).toBe("false");

         click(button(".dsm-new-source"));
         expect(open).toHaveBeenCalledWith({ kind: "listing", parentPath: "" });
      });

      it("should keep unusable row menu items visible and aria-disabled", async () => {
         await create([folder("Examples"), source("Sales", { editable: false, deletable: false })]);
         key(rows()[1], "ArrowDown");
         key(rows()[1], "ArrowDown");
         key(rows()[1], "F10", { shiftKey: true });

         const items = Array.from(el.querySelectorAll(".dsm-menu [role=menuitem]"));
         const disabled = items.filter(i => i.getAttribute("aria-disabled") === "true")
            .map(i => i.getAttribute("data-item"));
         expect(disabled).toEqual(expect.arrayContaining(["edit", "move", "delete"]));
         expect(items.length).toBe(9);
      });

      it("should disable the bulk Move and Delete with a reason when an item is not deletable", async () => {
         await create([source("Sales"), source("Locked", { deletable: false })]);
         allowMultiSelection();
         click(rowOf("Sales"));
         click(rowOf("Locked"), { ctrlKey: true });

         const del = button(".dsm-bulk-delete");
         expect(del.getAttribute("aria-disabled")).toBe("true");
         expect(el.querySelector("#" + del.getAttribute("aria-describedby")).textContent)
            .toContain(tj("You don't have permission to delete all the selected items"));
         expect(button(".dsm-bulk-move").getAttribute("aria-disabled")).toBe("true");
      });
   });

   describe("empty and error states", () => {
      it("should show the empty folder state with no second primary button", async () => {
         await create([], 1189, { root: false, currentFolder: [folder("Examples")] });

         expect(el.textContent).toContain(t("This folder is empty"));
         expect(el.textContent).toContain(t("Create a data source or move one here."));
         expect(el.querySelector(".dsm-state .btn-primary")).toBeNull();
      });

      it("should show No data sources yet with a default button when the user may create", async () => {
         await create([]);

         expect(el.textContent).toContain(t("No data sources yet"));
         expect(el.querySelector(".dsm-empty-new").classList).toContain("btn-default");
      });

      it("should show the no-access state when the user cannot create and sees nothing", async () => {
         await create([], 1189, { newDatasourceEnabled: false });

         expect(el.textContent).toContain(t("No data sources you can access"));
         expect(el.textContent).toContain(t("Ask an administrator for access."));
      });

      it("should show the load error with a Refresh button", async () => {
         fixture = TestBed.createComponent(DatasourcesManagerComponent);
         el = fixture.nativeElement;
         fixture.detectChanges();
         browserRequest().flush("x", { status: 500, statusText: "err" });
         fixture.detectChanges();

         expect(el.querySelector(".dsm-state--error .dsm-chip--failed").textContent)
            .toContain(t("Could not load data sources"));
         expect(el.querySelector(".dsm-error-refresh").classList).toContain("btn-default");
      });

      it("should show the loading state before the list arrives", () => {
         fixture = TestBed.createComponent(DatasourcesManagerComponent);
         el = fixture.nativeElement;
         fixture.detectChanges();

         expect(el.querySelector(".dsm-state--loading .loading-icon--spin")).not.toBeNull();
         browserRequest().flush(model([]));
      });

      it("should name the scope of a search: Data Sources at the root, the folder name inside a folder", async () => {
         await create([folder("Examples"), source("Sales")], 1189,
            { root: true, currentFolder: [folder("", "")] });
         component.onSearchInput("a");
         component.onSearchKey(new KeyboardEvent("keydown", { key: "Enter" }));
         http.expectOne(r => r.url.endsWith("api/data/search/dataSources")).flush({ dataSourceInfos: [] });
         fixture.detectChanges();
         expect(component.searchFolder).toBe(tj("Data Sources"));

         component.leaveSearch();
         browserRequest().flush(model([], { root: false, currentFolder: [folder("", ""), folder("Examples")] }));
         fixture.detectChanges();
         component.onSearchInput("b");
         component.onSearchKey(new KeyboardEvent("keydown", { key: "Enter" }));
         http.expectOne(r => r.url.endsWith("api/data/search/dataSources")).flush({ dataSourceInfos: [] });
         fixture.detectChanges();
         expect(component.searchFolder).toBe("Examples");
      });

      it("should show the empty search result text", async () => {
         await create();
         component.onSearchInput("zzz");
         vi.useFakeTimers();
         component.onSearchKey(new KeyboardEvent("keydown", { key: "Enter" }));
         const request = http.expectOne(r => r.url.endsWith("api/data/search/dataSources"));
         request.flush({ dataSourceInfos: [] });
         fixture.detectChanges();

         expect(el.textContent).toContain(t("No search results found."));
         expect(el.querySelector(".dsm-banner").textContent).toContain("Search results:");
      });
   });

   describe("detail panel", () => {
      it("should show the empty prompt inline at E 1189 and never move the table when selecting", async () => {
         await create(LIST, 1189);
         expect(el.querySelector(".dsm-panel")).not.toBeNull();
         expect(el.querySelector(".dsm-panel").textContent).toContain(t("Select a data source"));
         const width = component.layout.name;

         click(rowOf("Sales"));
         expect(component.layout.name).toBe(width);
         expect(el.querySelector(".dsm-panel-name").textContent).toContain("Sales");
         expect(el.querySelector(".dsm-panel .dsm-chip--wrap")).not.toBeNull();
      });

      it("should show the type, creator and time in a source's details", async () => {
         await create();
         click(rowOf("Sales"));
         const details = el.querySelector(".dsm-details").textContent;

         expect(details).toContain("Database");
         expect(details).toContain("admin");
         expect(details).toContain("2026-12-09 16:02:37");
      });

      it("should show Rename, Move and Delete for a folder", async () => {
         await create();
         click(rowOf("Examples"));

         expect(el.querySelector(".dsm-panel-rename")).not.toBeNull();
         expect(el.querySelector(".dsm-panel-move")).not.toBeNull();
         expect(el.querySelector(".dsm-panel-delete")).not.toBeNull();
         expect(el.querySelector(".dsm-panel-test")).toBeNull();
      });

      it("should list a multi-selection with the type split and each full chip, without buttons", async () => {
         await create();
         allowMultiSelection();
         click(rowOf("Examples"));
         click(rowOf("Sales"), { ctrlKey: true });
         click(rowOf("Orders"), { ctrlKey: true });

         const panel = el.querySelector(".dsm-panel");
         expect(panel.querySelector(".dsm-panel-name").textContent).toContain("items selected");
         expect(panel.querySelector(".dsm-panel-type").textContent).toMatch(/2.*sources.*1.*folder/);
         expect(panel.querySelectorAll(".dsm-selected-item").length).toBe(3);
         expect(panel.querySelectorAll(".dsm-chip--wrap").length).toBe(2);
         expect(panel.querySelector("button.dsm-btn")).toBeNull();
         expect(panel.textContent).toContain(t("SELECTED"));
      });

      it("should use the overlay below E 1100: hidden until a click, Details button, Alt+Enter, and Esc", async () => {
         await create(LIST, 900);
         expect(el.querySelector(".dsm-panel")).toBeNull();
         expect(button(".dsm-details")).not.toBeNull();

         // arrow keys never open it
         key(rows()[1], "ArrowDown");
         key(rows()[1], "ArrowDown");
         expect(el.querySelector(".dsm-panel")).toBeNull();

         // Alt+Enter opens it with focus on the heading
         key(rows()[1], "Enter", { altKey: true });
         const panel = el.querySelector<HTMLElement>(".dsm-panel");
         expect(panel.classList).toContain("dsm-panel--overlay");
         expect(panel.getAttribute("role")).toBe("dialog");
         expect(panel.getAttribute("aria-label")).toContain("Legacy");
         expect(document.activeElement).toBe(el.querySelector(".dsm-panel-name"));

         // arrow selection with the overlay open updates it, focus stays on the row
         key(rows()[1], "ArrowDown");
         expect(el.querySelector(".dsm-panel-name").textContent).toContain("Orders");

         key(rows()[2], "Escape");
         expect(el.querySelector(".dsm-panel")).toBeNull();
      });

      it("should open the overlay from the Details button and return focus to it on Esc", async () => {
         await create(LIST, 900);
         const details = button(".dsm-details");
         details.focus();
         click(details);
         expect(details.getAttribute("aria-expanded")).toBe("true");

         key(el.querySelector<HTMLElement>(".dsm-panel [tabindex=\"-1\"]"), "Escape");
         expect(el.querySelector(".dsm-panel")).toBeNull();
         expect(document.activeElement).toBe(details);
      });

      it("should open the overlay on a plain click but not on a Ctrl click", async () => {
         await create(LIST, 900);
         allowMultiSelection();
         click(rowOf("Sales"), { ctrlKey: true });
         expect(el.querySelector(".dsm-panel")).toBeNull();

         click(rowOf("Orders"));
         expect(el.querySelector(".dsm-panel")).not.toBeNull();
      });
   });

   describe("path bar and navigation", () => {
      it("should render the path as links with the current folder marked and a Folder actions button", async () => {
         await create([], 1189, { root: false, currentFolder: [folder("Examples"), folder("Sub", "Examples/Sub")] });

         const crumbs = el.querySelector(".dsm-crumbs");
         expect(crumbs.querySelectorAll("a.dsm-crumb").length).toBe(2);
         expect(crumbs.querySelector("[aria-current=page]").textContent).toBe("Sub");
         const actions = button(".dsm-folder-actions");
         expect(actions.getAttribute("aria-label")).toBe(t("Folder actions"));
         expect(actions.getAttribute("aria-haspopup")).toBe("menu");
      });

      it("should hide Folder actions at the root", async () => {
         await create();

         expect(button(".dsm-folder-actions")).toBeNull();
      });

      it("should report the shown folder so the tree can follow, and move on navigate", async () => {
         const service = TestBed.inject(DatasourcesManagerService);
         const folders: string[] = [];
         service.currentFolder.subscribe(path => folders.push(path));
         await create();
         expect(folders[folders.length - 1]).toBe("");

         service.navigate({ path: "Examples", select: "Examples/Inner" });
         const request = browserRequest();
         request.flush(model([source("Inner", { path: "Examples/Inner" })],
            { root: false, currentFolder: [folder("Examples")] }));
         flushStatuses();
         fixture.detectChanges();

         expect(folders[folders.length - 1]).toBe("Examples");
         expect(component.selected.has("Examples/Inner")).toBe(true);
      });

      it("should read a pending target on creation", () => {
         const service = TestBed.inject(DatasourcesManagerService);
         service.setPending({ path: "Examples" });
         fixture = TestBed.createComponent(DatasourcesManagerComponent);
         fixture.detectChanges();

         expect(browserRequest().request.params.get("path")).toBe("Examples");
      });
   });

   describe("drag and drop", () => {
      it("should accept a drop only on a folder that is not the dragged item or its parent", async () => {
         await create();
         component.dragKeys = ["Sales"];

         expect(component.canDropOn(component.rows.find(r => r.key === "Examples"))).toBe(true);
         expect(component.canDropOn(component.rows.find(r => r.key === "Sales"))).toBe(false);

         component.dragKeys = ["Examples"];
         expect(component.canDropOn(component.rows.find(r => r.key === "Examples"))).toBe(false);
      });

      it("should outline only the drop target folder row", async () => {
         await create();
         component.dragKeys = ["Sales"];
         const target = rowOf("Examples");
         target.dispatchEvent(new Event("dragover", { bubbles: true, cancelable: true }));
         fixture.detectChanges();

         expect(target.classList).toContain("dsm-row--drop");
         expect(rowOf("Legacy").classList).not.toContain("dsm-row--drop");
      });
   });

   describe("tooltips", () => {
      it("should dismiss a tooltip with Esc while the control keeps focus", async () => {
         await create(LIST, 1189, { newDatasourceEnabled: false });
         const wrap = button(".dsm-new-source").closest<HTMLElement>(".dsm-tipwrap");

         key(button(".dsm-new-source"), "Escape");
         expect(wrap.classList).toContain("dsm-tip-dismissed");
      });
   });

   describe("data models and VPMs", () => {
      const asset = (type: string, name: string, extra: any = {}) => ({
         type, name, databaseName: "Orders", editable: true, deletable: true, createdBy: "admin",
         createdDateLabel: "2026-12-10 09:00:00", description: "", ...extra
      });
      const ITEMS = [
         asset("logical_model", "Order Model", { physicalModel: "Order View", description: "Orders by customer" }),
         asset("physical_model", "Order View", { folderName: "Sales" }),
         asset("folder", "Sales"),
         asset("logical_model", "Archive Model", { physicalModel: "Order View" }),
         asset("physical_model", "Extended View", { parentView: "Order View" })
      ];
      const VPMS = [asset("vpm", "Region Filter")];
      const ORDERS = source("Orders", { viewCount: 1, modelCount: 2, vpmCount: 1 });

      function browseRequest(): TestRequest {
         return http.expectOne(r => r.url.endsWith("api/data/database/dataModel/browse"));
      }

      function flushModels(items: any[] = ITEMS, vpms: any[] = VPMS): void {
         browseRequest().flush({ dbEditable: true, dbDeletable: true,
            listModel: { editable: true, deletable: true, items } });
         // a request that an earlier failure cancelled stays in the open list
         http.match(r => r.url.includes("api/data/vpm/browse/")).filter(r => !r.cancelled)
            .forEach(r => r.flush({ editable: true, deletable: true, items: vpms }));
         fixture.detectChanges();
      }

      function chevron(name: string): HTMLElement {
         return rowOf(name).querySelector<HTMLElement>(".dsm-expander");
      }

      function childRows(): HTMLElement[] {
         return rows().filter(r => r.getAttribute("aria-level") === "2");
      }

      async function expandOrders(): Promise<void> {
         await create([ORDERS, source("Plain")]);
         click(chevron("Orders"));
         flushModels();
      }

      it("should show the count text and the long form in the label", async () => {
         await create([ORDERS]);
         const fill = (form: string, n: number) => form.replace("{0}", String(n));

         expect(rowOf("Orders").querySelector(".dsm-count").textContent.trim()).toBe([
            fill(tj("{0} view"), 1), fill(tj("{0} models"), 2), fill(tj("{0} VPM"), 1)].join(", "));
         const long = "Orders: " + [fill(tj("{0} physical view"), 1), fill(tj("{0} logical models"), 2),
            fill(tj("{0} VPM"), 1)].join(", ");
         expect(rowOf("Orders").getAttribute("aria-label")).toBe(long);
         expect(rowOf("Orders").querySelector(".dsm-cell--name").getAttribute("title")).toBe(long);
      });

      it("should send the modelCounts flag with the list and the search request", async () => {
         fixture = TestBed.createComponent(DatasourcesManagerComponent);
         component = fixture.componentInstance;
         el = fixture.nativeElement;
         fixture.detectChanges();
         const request = browserRequest();
         expect(request.request.params.get("modelCounts")).toBe("true");
         request.flush(model([ORDERS]));
         flushStatuses();
         fixture.detectChanges();

         component.onSearchInput("ord");
         vi.useFakeTimers();
         component.onSearchKey(new KeyboardEvent("keydown", { key: "Enter" }));
         const search = http.expectOne(r => r.url.endsWith("api/data/search/dataSources"));
         expect(search.request.params.get("modelCounts")).toBe("true");
         search.flush({ dataSourceInfos: [ORDERS] });
         flushStatuses();
         fixture.detectChanges();

         // search results show the chevron and the count too
         expect(chevron("Orders").querySelector(".dsm-expander-icon")).not.toBeNull();
         expect(rowOf("Orders").querySelector(".dsm-count")).not.toBeNull();
      });

      it("should use the singular for 1 and the plural for every other count", async () => {
         await create([source("A", { viewCount: 1, modelCount: 0, vpmCount: 0 }),
                       source("B", { viewCount: 0, modelCount: 2, vpmCount: 0 }),
                       source("C", { viewCount: 0, modelCount: 0, vpmCount: 1 }),
                       source("D", { viewCount: 12, modelCount: 120, vpmCount: 15 })]);
         const text = (name: string) => rowOf(name).querySelector(".dsm-count").textContent.trim();

         expect(text("A")).toBe("_#(js:{0} view)".replace("{0}", "1"));
         expect(text("B")).toBe("_#(js:{0} models)".replace("{0}", "2"));
         expect(text("C")).toBe("_#(js:{0} VPM)".replace("{0}", "1"));
         expect(text("D")).toBe(["_#(js:{0} views)".replace("{0}", "12"),
            "_#(js:{0} models)".replace("{0}", "120"), "_#(js:{0} VPMs)".replace("{0}", "15")].join(", "));
      });

      it("should show no chevron and no count for 0 models, folders and other source types", async () => {
         await create([source("Empty"), folder("Examples"),
            source("Cube", { type: { name: "XMLA_SOURCE", label: "XMLA" } })]);

         for(const name of ["Empty", "Examples", "Cube"]) {
            expect(rowOf(name).querySelector(".dsm-expander-icon")).toBeNull();
            expect(rowOf(name).querySelector(".dsm-count")).toBeNull();
            expect(rowOf(name).hasAttribute("aria-expanded")).toBe(false);
         }

         // a 0-count database makes no models request when its panel shows it
         click(rowOf("Empty"));
         fixture.detectChanges();
         http.expectNone(r => r.url.endsWith("api/data/database/dataModel/browse"));
         expect(el.querySelector(".dsm-models-empty")).not.toBeNull();
      });

      it("should show the chevron without a count text when the count is unknown", async () => {
         await create([source("Orders", { viewCount: null, modelCount: null, vpmCount: null })]);

         expect(chevron("Orders").querySelector(".dsm-expander-icon")).not.toBeNull();
         expect(rowOf("Orders").querySelector(".dsm-count")).toBeNull();
      });

      it("should list the models in order, flat, without folders and extended views", async () => {
         await expandOrders();

         expect(rowOf("Orders").getAttribute("aria-expanded")).toBe("true");
         expect(childRows().map(r => r.querySelector(".dsm-name-text").textContent.trim()))
            .toEqual(["Order View", "Archive Model", "Order Model", "Region Filter"]);
         expect(childRows().map(r => r.getAttribute("aria-label"))).toEqual([
            "Order View, _#(js:Physical View), Orders", "Archive Model, _#(js:Logical Model), Orders",
            "Order Model, _#(js:Logical Model), Orders", "Region Filter, _#(js:VPM), Orders"]);
         expect(childRows()[0].getAttribute("aria-posinset")).toBe("1");
         expect(childRows()[0].getAttribute("aria-setsize")).toBe("4");
         expect(childRows()[0].querySelector(".partition-icon")).not.toBeNull();
         expect(childRows()[3].querySelector(".vpm-icon")).not.toBeNull();
         // a model in a data model folder names it in its tooltip
         expect(childRows()[0].querySelector(".dsm-cell--name").getAttribute("title"))
            .toBe("Order View, _#(js:Physical View), _#(js:folder) Sales");
         expect(childRows()[1].querySelector(".dsm-cell--name").getAttribute("title"))
            .toBe("Archive Model, _#(js:Logical Model)");
      });

      it("should request the flat list and the VPMs only when VPMs are offered", async () => {
         await create([ORDERS], 1189, { newVpmEnabled: false });
         click(chevron("Orders"));

         const browse = browseRequest();
         expect(browse.request.params.get("flat")).toBe("true");
         expect(browse.request.params.get("database")).toBe("Orders");
         browse.flush({ listModel: { items: ITEMS } });
         http.expectNone(r => r.url.includes("api/data/vpm/browse/"));
         fixture.detectChanges();

         expect(childRows().length).toBe(3);
      });

      it("should show a Loading row on the first load and skip it with the arrow keys", async () => {
         await create([ORDERS, source("Plain")]);
         click(chevron("Orders"));
         click(rowOf("Orders"));

         const loading = childRows()[0];
         expect(loading.querySelector(".loading-icon--spin")).not.toBeNull();
         expect(loading.querySelector("[role=status]").textContent).toContain(t("Loading..."));

         key(rowOf("Orders"), "ArrowDown");
         expect(component.focusKey).toBe("Plain");

         flushModels();
      });

      it("should keep a failed load expanded, focus it without selecting it and retry with Enter", async () => {
         await create([ORDERS]);
         click(chevron("Orders"));
         browseRequest().error(new ProgressEvent("error"));
         fixture.detectChanges();

         const failed = childRows()[0];
         expect(failed.textContent).toContain(t("Could not load data models"));
         expect(failed.querySelector(".dsm-retry").getAttribute("tabindex")).toBe("-1");

         click(rowOf("Orders"));
         key(rowOf("Orders"), "ArrowDown");
         expect(component.focusKey).toBe(failed.getAttribute("data-row-key"));
         expect(component.selected.has(component.focusKey)).toBe(false);
         expect(component.selected.has("Orders")).toBe(true);

         key(failed, "Enter");
         flushModels();
         expect(childRows().length).toBe(4);
      });

      it("should toggle with the chevron only, keeping selection and focus", async () => {
         await create([ORDERS, source("Plain")]);
         click(rowOf("Plain"));
         const focus = component.focusKey;

         click(chevron("Orders"));
         flushModels();

         expect(component.selected.has("Plain")).toBe(true);
         expect(component.focusKey).toBe(focus);
         expect(chevron("Orders").closest("[role=row]").querySelector("button[tabindex='0']")).toBeNull();

         click(chevron("Orders"));
         expect(childRows().length).toBe(0);
         expect(rowOf("Orders").getAttribute("aria-expanded")).toBe("false");
      });

      it("should expand with Right, go to the first child, and back with Left", async () => {
         await create([ORDERS]);
         click(rowOf("Orders"));

         key(rowOf("Orders"), "ArrowRight");
         flushModels();
         key(rowOf("Orders"), "ArrowRight");
         expect(component.focusKey).toBe(childRows()[0].getAttribute("data-row-key"));
         expect(component.selected.has(component.focusKey)).toBe(true);

         key(childRows()[0], "ArrowLeft");
         expect(component.focusKey).toBe("Orders");
         key(rowOf("Orders"), "ArrowLeft");
         expect(childRows().length).toBe(0);
      });

      it("should move over child rows with Up and Down and select them", async () => {
         await expandOrders();
         click(rowOf("Orders"));

         key(rowOf("Orders"), "ArrowDown");
         expect(component.selectedRows.map(r => r.info.name)).toEqual(["Order View"]);
         key(childRows()[0], "ArrowDown");
         expect(component.selectedRows.map(r => r.info.name)).toEqual(["Archive Model"]);
         // arrows never open the overlay
         expect(component.overlayOpen).toBe(false);
      });

      it("should open the editor tab of a model with Enter and a double click", async () => {
         await expandOrders();
         const open = vi.spyOn(TestBed.inject(DatasourceEditorService), "openModel")
            .mockImplementation(() => {});

         click(childRows()[2]);
         key(childRows()[2], "Enter");
         expect((<DataModelEntry> open.mock.calls[0][0]).name).toBe("Order Model");

         childRows()[0].dispatchEvent(new MouseEvent("dblclick", { bubbles: true }));
         expect((<DataModelEntry> open.mock.calls[1][0]).name).toBe("Order View");
      });

      it("should start rename with F2, delete with Delete and ignore Ctrl+Space on a model row", async () => {
         allowMultiSelection();
         await expandOrders();
         const editors = TestBed.inject(DatasourceEditorService);
         const rename = vi.spyOn(editors, "renameModel").mockImplementation(() => {});
         const del = vi.spyOn(editors, "deleteModel").mockImplementation(() => {});
         click(childRows()[2]);

         key(childRows()[2], "F2");
         expect(rename).toHaveBeenCalled();
         key(childRows()[2], "Delete");
         expect(del).toHaveBeenCalled();

         const before = Array.from(component.selected);
         key(childRows()[2], " ", { ctrlKey: true });
         expect(Array.from(component.selected)).toEqual(before);
         expect(el.querySelector(".dsm-cell--check")).toBeNull();
      });

      it("should select a model row alone and keep it out of bulk actions", async () => {
         await expandOrders();
         allowMultiSelection();
         click(rowOf("Plain"));
         click(childRows()[1], { ctrlKey: true });

         expect(component.selectedRows.map(r => r.info.name)).toEqual(["Archive Model"]);
         expect(el.querySelector(".dsm-bulkbar")).toBeNull();
         expect(button(".dsm-test").getAttribute("aria-disabled")).toBe("true");

         // Ctrl+A and the header state ignore the children
         key(el.querySelector(".dsm-body"), "a", { ctrlKey: true });
         expect(component.rowSelectedKeysTopLevel().sort()).toEqual(["Orders", "Plain"]);
         expect(component.allSelectedState).toBe("all");
         expect(component.topSelectedRows.length).toBe(2);
      });

      it("should select the top-level rows only with Ctrl+A and the header checkbox, dropping a model row", async () => {
         await expandOrders();
         allowMultiSelection();
         click(childRows()[1]);
         expect(component.selectedRows.map(r => r.info.name)).toEqual(["Archive Model"]);

         key(el.querySelector(".dsm-body"), "a", { ctrlKey: true });
         expect(Array.from(component.selected).sort()).toEqual(["Orders", "Plain"]);
         expect(component.selectedRows.every(r => r.level === 1)).toBe(true);

         click(childRows()[1]);
         component.toggleSelectAll();
         expect(Array.from(component.selected).sort()).toEqual(["Orders", "Plain"]);
      });

      it("should return focus to the row that opened the menu when Esc closes it", async () => {
         await expandOrders();
         click(childRows()[1]);
         const row = childRows()[1];
         key(row, "F10", { shiftKey: true });
         expect(el.querySelector(".dsm-menu")).not.toBeNull();
         expect(document.activeElement).not.toBe(row);

         key(el.querySelector<HTMLElement>(".dsm-menu-item"), "Escape");
         expect(el.querySelector(".dsm-menu")).toBeNull();
         expect(document.activeElement).toBe(childRows()[1]);
      });

      it("should select and focus the renamed model row after a rename", async () => {
         vi.useFakeTimers();
         await expandOrders();
         document.body.appendChild(el);
         const editors = TestBed.inject(DatasourceEditorService);
         vi.spyOn(editors, "renameModel").mockImplementation(
            (entry: DataModelEntry, done: (newName?: string) => void) => done("Archive Renamed"));
         click(childRows()[1]);
         expect(childRows()[1].textContent).toContain("Archive Model");

         key(childRows()[1], "F2");
         vi.advanceTimersByTime(501);
         browserRequest().flush(model([ORDERS, source("Plain")]));
         flushStatuses();
         flushModels(ITEMS.map(i => i.name === "Archive Model" ? { ...i, name: "Archive Renamed" } : i));
         vi.advanceTimersByTime(10);
         fixture.detectChanges();

         const renamed = childRows().find(r => r.textContent.includes("Archive Renamed"));
         expect(renamed).toBeTruthy();
         expect(component.focusKey).toBe("Orders::model::logicalModel::model::Archive Renamed");
         expect(Array.from(component.selected))
            .toEqual(["Orders::model::logicalModel::model::Archive Renamed"]);
         expect(document.activeElement).toBe(renamed);
         el.remove();
      });

      it("should not make a model row draggable", async () => {
         await expandOrders();

         expect(childRows()[0].getAttribute("draggable")).toBe("false");
         expect(rowOf("Plain").getAttribute("draggable")).toBe("true");
      });

      it("should open the VPM browser tab from the database menu when VPMs are offered", async () => {
         await create([ORDERS]);
         const editors = TestBed.inject(DatasourceEditorService);
         const open = vi.spyOn(editors, "open").mockImplementation(() => {});

         click(rowOf("Orders").querySelector(".dsm-row-menu"));
         click(el.querySelector("[data-item=vpmBrowser]"));
         expect(open).toHaveBeenCalledWith({ kind: "vpmBrowser", database: "Orders" });
      });

      it("should not offer the VPM browser when VPMs are not available", async () => {
         await create([ORDERS], 1189, { newVpmEnabled: false });

         click(rowOf("Orders").querySelector(".dsm-row-menu"));
         expect(el.querySelector("[data-item=modelBrowser]")).not.toBeNull();
         expect(el.querySelector("[data-item=vpmBrowser]")).toBeNull();
      });

      it("should offer the database menu items and disable New data model without edit rights", async () => {
         await create([ORDERS, source("Locked", { editable: false })]);
         const editors = TestBed.inject(DatasourceEditorService);
         const create1 = vi.spyOn(editors, "newDataModel").mockImplementation(() => {});
         const open = vi.spyOn(editors, "open").mockImplementation(() => {});

         click(rowOf("Orders").querySelector(".dsm-row-menu"));
         click(el.querySelector("[data-item=newDataModel]"));
         expect(create1).toHaveBeenCalledWith("Orders");

         click(rowOf("Orders").querySelector(".dsm-row-menu"));
         click(el.querySelector("[data-item=modelBrowser]"));
         expect(open).toHaveBeenCalledWith({ kind: "modelBrowser", database: "Orders" });

         click(rowOf("Locked").querySelector(".dsm-row-menu"));
         const item = el.querySelector("[data-item=newDataModel]");
         expect(item.getAttribute("aria-disabled")).toBe("true");
         expect(item.getAttribute("title")).toBe(tj("You don't have permission to create data models here"));
         click(item);
         expect(create1).toHaveBeenCalledTimes(1);
      });

      it("should give each kind of child its own menu without Move", async () => {
         await expandOrders();
         const ids = async (index: number) => {
            click(childRows()[index].querySelector(".dsm-row-menu"));
            const result = Array.from(el.querySelectorAll(".dsm-menu [role=menuitem]"))
               .map(i => i.getAttribute("data-item"));
            key(el.querySelector(".dsm-menu"), "Escape");
            return result;
         };

         expect(await ids(0)).toEqual(["edit", "rename", "delete", "newLogicalModel", "details"]);
         expect(await ids(1)).toEqual(["edit", "rename", "delete", "details"]);
         expect(await ids(3)).toEqual(["edit", "rename", "delete", "details"]);

         component.enterprise = true;
         fixture.detectChanges();
         expect(await ids(0)).toEqual(["edit", "rename", "delete", "newLogicalModel", "extend", "details"]);
         expect(await ids(1)).toEqual(["edit", "rename", "delete", "extend", "details"]);
         // no VPM extension
         expect(await ids(3)).toEqual(["edit", "rename", "delete", "details"]);
      });

      it("should disable Delete of a model that is not deletable but keep it visible", async () => {
         await create([ORDERS]);
         click(chevron("Orders"));
         flushModels([asset("logical_model", "Locked", { deletable: false })], []);

         click(childRows()[0].querySelector(".dsm-row-menu"));
         expect(el.querySelector("[data-item=delete]").getAttribute("aria-disabled")).toBe("true");
         expect(el.querySelector("[data-item=edit]").getAttribute("aria-disabled")).toBe("false");
      });

      it("should show the DATA MODELS section of a database in the panel between Connection and Details", async () => {
         await create([ORDERS]);
         click(rowOf("Orders"));
         flushModels();

         const labels = Array.from(el.querySelectorAll(".dsm-panel .dsm-section-label"))
            .map(l => l.textContent.trim());
         expect(labels).toEqual([t("CONNECTION"), t("DATA MODELS"), t("DETAILS")]);
         const items = Array.from(el.querySelectorAll(".dsm-models-item"));
         expect(items.map(i => i.querySelector(".dsm-models-link").textContent))
            .toEqual(["Order View", "Archive Model", "Order Model", "Region Filter"]);
         expect(items[0].querySelector(".dsm-models-kind").textContent).toBe(tj("Physical View"));
         expect(el.querySelector(".dsm-panel-new-model").getAttribute("aria-disabled")).toBe("false");
         // the panel does not expand the row
         expect(rowOf("Orders").getAttribute("aria-expanded")).toBe("false");
      });

      it("should open the editor tab from a panel link", async () => {
         await create([ORDERS]);
         click(rowOf("Orders"));
         flushModels();
         const open = vi.spyOn(TestBed.inject(DatasourceEditorService), "openModel")
            .mockImplementation(() => {});

         click(el.querySelectorAll(".dsm-models-link")[2]);
         expect((<DataModelEntry> open.mock.calls[0][0]).name).toBe("Order Model");
      });

      it("should show the empty states of the panel for a user who can and cannot edit", async () => {
         await create([ORDERS, source("Locked", { editable: false, viewCount: null,
            modelCount: null, vpmCount: null })]);
         click(rowOf("Orders"));
         flushModels([], []);
         expect(el.querySelector(".dsm-models-empty").textContent).toContain(t("No data models yet"));
         expect(el.querySelector(".dsm-models-empty").textContent)
            .toContain(t("Create a physical view first, then logical models."));
         // the count text and the chevron go: the loaded list wins
         expect(rowOf("Orders").querySelector(".dsm-count")).toBeNull();
         expect(rowOf("Orders").querySelector(".dsm-expander-icon")).toBeNull();

         click(rowOf("Locked"));
         http.expectOne(r => r.url.endsWith("api/data/database/dataModel/browse")).flush(
            { listModel: { items: [] } });
         http.match(r => r.url.includes("api/data/vpm/browse/")).filter(r => !r.cancelled)
            .forEach(r => r.flush({ items: null }));
         fixture.detectChanges();
         expect(el.querySelector(".dsm-models-empty").textContent)
            .toContain(t("No data models available."));
         expect(el.querySelector(".dsm-models-note").textContent)
            .toContain(t("You can view data models here but not create or change them."));
         const create1 = el.querySelector(".dsm-panel-new-model");
         expect(create1.getAttribute("aria-disabled")).toBe("true");
         expect(create1.getAttribute("aria-describedby")).toBe("dsm-tip-new-model");
      });

      it("should show the loading and failed states in the panel, with a Retry that can be tabbed to", async () => {
         await create([ORDERS]);
         click(rowOf("Orders"));
         expect(el.querySelector(".dsm-models-state[role=status]")).not.toBeNull();

         browseRequest().error(new ProgressEvent("error"));
         fixture.detectChanges();
         expect(el.querySelector(".dsm-panel .dsm-models-line").textContent)
            .toContain(t("Could not load data models"));
         const retry = el.querySelector<HTMLElement>(".dsm-panel-retry");
         expect(retry.hasAttribute("tabindex")).toBe(false);

         click(retry);
         flushModels();
         expect(el.querySelectorAll(".dsm-models-item").length).toBe(4);
      });

      it("should have no DATA MODELS section for a folder, other source types or a multiple selection", async () => {
         await create([ORDERS, folder("Examples"), source("Cube", { type: { name: "XMLA_SOURCE", label: "XMLA" } })]);
         allowMultiSelection();

         click(rowOf("Examples"));
         expect(el.querySelector(".dsm-models-label")).toBeNull();
         click(rowOf("Cube"));
         expect(el.querySelector(".dsm-models-label")).toBeNull();
         click(rowOf("Orders"), { ctrlKey: true });
         expect(el.querySelector(".dsm-models-label")).toBeNull();
      });

      it("should show the model variant of the panel with Based on, Folder and Description", async () => {
         await expandOrders();
         click(childRows()[2]);

         expect(el.querySelector(".dsm-panel-name").textContent).toBe("Order Model");
         const labels = Array.from(el.querySelectorAll(".dsm-panel .dsm-details dt")).map(d => d.textContent);
         expect(labels).toEqual([t("Type"), t("Based on"), t("Database"), t("Created by"), t("Created"),
            t("Description")]);
         expect(el.querySelector(".dsm-description").textContent).toBe("Orders by customer");
         expect(el.querySelector(".dsm-panel .dsm-panel-model-edit")).not.toBeNull();
         expect(el.querySelector(".dsm-connection, .dsm-panel-chip")).toBeNull();

         click(childRows()[0]);
         expect(Array.from(el.querySelectorAll(".dsm-panel .dsm-details dt")).map(d => d.textContent))
            .toContain(t("Folder"));
      });

      it("should run the rename and delete of a model from its panel buttons", async () => {
         await expandOrders();
         const editors = TestBed.inject(DatasourceEditorService);
         const rename = vi.spyOn(editors, "renameModel").mockImplementation(() => {});
         const del = vi.spyOn(editors, "deleteModel").mockImplementation(() => {});
         click(childRows()[1]);

         click(el.querySelector(".dsm-panel-model-rename"));
         click(el.querySelector(".dsm-panel-model-delete"));
         expect(rename).toHaveBeenCalled();
         expect(del).toHaveBeenCalled();
      });

      it("should keep the expanded state across folder navigation", async () => {
         await create([ORDERS, folder("Examples")]);
         click(chevron("Orders"));
         flushModels();

         component.go({ path: "Examples" });
         browserRequest().flush(model([], { root: false, currentFolder: [folder("Examples")] }));
         fixture.detectChanges();
         component.go({ path: "" });
         browserRequest().flush(model([ORDERS, folder("Examples")]));
         flushStatuses();
         // the open list is reloaded, without a Loading row
         flushModels();

         expect(rowOf("Orders").getAttribute("aria-expanded")).toBe("true");
         expect(childRows().length).toBe(4);
      });

      it("should reload silently after a change: no Loading row, selection and expansion kept, one reload for a burst", async () => {
         vi.useFakeTimers();
         await expandOrders();
         click(childRows()[2]);
         const editors = TestBed.inject(DatasourceEditorService);

         (<any> editors).savedSubject.next({ kind: "logicalModel", key: "x" });
         (<any> editors).savedSubject.next({ kind: "vpm", key: "y" });
         vi.advanceTimersByTime(499);
         http.expectNone(r => r.url.endsWith("api/data/datasources/browser"));
         vi.advanceTimersByTime(2);

         browserRequest().flush(model([source("Orders", { viewCount: 1, modelCount: 3, vpmCount: 1 }),
            source("Plain")]));
         flushStatuses();
         // the open list is reloaded while the old rows stay
         expect(childRows().length).toBe(4);
         expect(el.querySelector(".dsm-child-icon")).toBeNull();
         flushModels([...ITEMS, asset("logical_model", "New Model", { physicalModel: "Order View" })]);

         expect(childRows().length).toBe(5);
         expect(component.selected.has(childRows()[3].getAttribute("data-row-key"))).toBe(true);
         expect(rowOf("Orders").getAttribute("aria-expanded")).toBe("true");
      });

      it("should move selection and focus to the database row when the model row disappears", async () => {
         vi.useFakeTimers();
         await expandOrders();
         click(childRows()[2]);

         component.scheduleSilentReload();
         vi.advanceTimersByTime(600);
         browserRequest().flush(model([ORDERS, source("Plain")]));
         flushStatuses();
         flushModels(ITEMS.filter(i => i.name !== "Order Model"), VPMS);

         expect(component.selectedRows.map(r => r.key)).toEqual(["Orders"]);
         expect(component.focusKey).toBe("Orders");
      });

      it("should drop the chevron, count and children when the list is empty although the count says 2", async () => {
         await create([source("Orders", { viewCount: 0, modelCount: 2, vpmCount: 0 })]);
         click(chevron("Orders"));
         flushModels([], []);

         expect(rowOf("Orders").querySelector(".dsm-expander-icon")).toBeNull();
         expect(rowOf("Orders").querySelector(".dsm-count")).toBeNull();
         expect(rowOf("Orders").hasAttribute("aria-expanded")).toBe(false);
         expect(childRows().length).toBe(0);
      });

      it("should add the chevron and count when the list has models but the count said none", async () => {
         await create([source("Orders")]);
         click(rowOf("Orders"));
         // a count of 0 makes no request: the panel shows its empty state
         http.expectNone(r => r.url.endsWith("api/data/database/dataModel/browse"));

         component.loadChildren("Orders");
         flushModels();

         expect(chevron("Orders").querySelector(".dsm-expander-icon")).not.toBeNull();
         expect(rowOf("Orders").querySelector(".dsm-count")).not.toBeNull();
      });

      it("should leave the status chips alone while a test runs and the lists reload", async () => {
         await create([ORDERS, source("Sales")]);
         click(rowOf("Sales"));
         click(button(".dsm-test"));
         const pending = statusRequests();
         expect(rowOf("Sales").querySelector(".dsm-chip--testing")).not.toBeNull();

         component.reload();
         browserRequest().flush(model([ORDERS, source("Sales")]));
         fixture.detectChanges();
         expect(rowOf("Sales").querySelector(".dsm-chip--testing")).not.toBeNull();

         for(const request of pending) {
            request.flush([{ connected: true, message: "ok" }]);
         }

         flushStatuses();
         fixture.detectChanges();
         expect(rowOf("Sales").querySelector(".dsm-chip--connected")).not.toBeNull();
      });
   });
});
