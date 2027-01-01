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
 * Bug #84831 step 2: the Data Worksheets page (the shared page with the worksheet strategy):
 * requests, chrome, the Private row, columns, menus and their reasons, panels, the New buttons
 * (no data source capability is reached), search, delete, the refused rename, and the Data
 * Sources page staying apart.
 */
import { HttpClient, provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { inject } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { NEVER, of, Subject, throwError } from "rxjs";
import { vi } from "vitest";
import { StompClientService } from "../../../../../../shared/stomp/stomp-client.service";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { AssetConstants } from "../../../common/data/asset-constants";
import { ComponentTool } from "../../../common/util/component-tool";
import { MoveAssetDialogDataConfig } from "../../../portal/data/data-folder-browser/move-asset-dialog-data-config";
import { MoveAssetDialogComponent } from "../../../portal/data/move-asset-dialog/move-asset-dialog.component";
import { InputNameDialog } from "../../../widget/dialog/input-name-dialog/input-name-dialog.component";
import { PortalDataBrowserModel } from "../../../portal/data/data-folder-browser/portal-data-browser-model";
import { WorksheetBrowserInfo } from "../../../portal/data/model/worksheet-browser-info";
import { DatasourceEditorService } from "../../services/datasource-editor.service";
import { DatasourcesManagerService } from "../../services/datasources-manager.service";
import { ComposerTabModel } from "../composer-tab-model";
import { formatRawTime } from "./datasources-manager.logic";
import { WorksheetRootPageComponent } from "./worksheet-root-page.component";

const RAW = 1705446452789;

function item(name: string, overrides: Partial<WorksheetBrowserInfo> = {}): WorksheetBrowserInfo {
   return {
      name, path: name, type: AssetType.WORKSHEET, scope: 1, description: "",
      id: "1^2^__NULL__^" + name + "^host-org", createdBy: "Admin User", createdDate: RAW,
      createdDateLabel: "", modifiedDate: RAW, dateFormat: "", modifiedDateLabel: "",
      editable: true, deletable: true, materialized: false, canMaterialize: false,
      canWorksheet: true, workSheetType: 0, hasSubFolder: 0, ...overrides
   };
}

const PRIVATE = item("Private Data Worksheet", { path: "/", scope: 4, type: AssetType.FOLDER, id: "",
   createdDate: -1, modifiedDate: -1, editable: false, deletable: false });
const EXAMPLES = item("Examples", { type: AssetType.FOLDER, id: "1^1^__NULL__^Examples^host-org" });

/** The chain the server answers for a folder: the root, then one entry per folder level. */
function chain(...paths: string[]): WorksheetBrowserInfo[] {
   return [item("", { path: "/", type: AssetType.FOLDER }),
      ...paths.map(p => item(p.substring(p.lastIndexOf("/") + 1), { path: p, type: AssetType.FOLDER }))];
}

function listing(overrides: Partial<PortalDataBrowserModel> = {}): PortalDataBrowserModel {
   return {
      root: true, worksheetAccess: true,
      currentFolder: [item("", { path: "/", type: AssetType.FOLDER })],
      folders: [PRIVATE, EXAMPLES],
      files: [item("ws-plain", { description: "The plain one" }), item("ws-var", { workSheetType: AssetConstants.VARIABLE_ASSET }),
         item("ws-mat", { materialized: true }), item("ws-locked", { editable: false, deletable: false })],
      ...overrides
   };
}

describe("WorksheetRootPageComponent", () => {
   let fixture: ComponentFixture<WorksheetRootPageComponent>;
   let component: WorksheetRootPageComponent;
   let http: HttpTestingController;
   let manager: DatasourcesManagerService;
   let el: HTMLElement;
   let stompConnect: any;

   function create(width = 1189, model: PortalDataBrowserModel = listing()) {
      fixture = TestBed.createComponent(WorksheetRootPageComponent);
      component = fixture.componentInstance;
      component.width = width;
      el = fixture.nativeElement;
      fixture.detectChanges();
      http.expectOne(r => r.url.endsWith("api/portal/data/browser") && r.params.get("scope") === "1")
         .flush(model);
      fixture.detectChanges();
      // focus needs the page in the document
      document.body.appendChild(el);
   }

   const rows = () => Array.from(el.querySelectorAll<HTMLElement>(".dsm-body [role=row]"));
   const rowOf = (name: string) =>
      rows().find(r => r.querySelector(".dsm-name-text")?.textContent.trim() === name);
   const names = () => rows().map(r => r.querySelector(".dsm-name-text").textContent.trim());

   function click(target: Element, init: MouseEventInit = {}): void {
      target.dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true, ...init }));
      fixture.detectChanges();
   }

   function menuItems(name: string): HTMLElement[] {
      click(rowOf(name).querySelector(".dsm-row-menu"));
      return Array.from(el.querySelectorAll<HTMLElement>(".dsm-menu [role=menuitem]"));
   }

   beforeEach(() => {
      TestBed.configureTestingModule({
         providers: [provideHttpClient(), provideHttpClientTesting(),
            // the change feed of the page connects to the server; no server here
            { provide: StompClientService, useValue: { connect: (...args: any[]) => stompConnect(...args) } }]
      });
      stompConnect = vi.fn().mockReturnValue(NEVER);
      http = TestBed.inject(HttpTestingController);
      manager = TestBed.inject(DatasourcesManagerService);
   });

   afterEach(() => {
      vi.useRealTimers();
      vi.restoreAllMocks();
      el?.remove();
   });

   it("should request the worksheet browser of the global scope and nothing of the data sources", () => {
      create();
      http.expectNone(r => r.url.includes("datasources"));
   });

   it("should show the title, subtitle, buttons and search of the page", () => {
      create();
      expect(el.querySelector(".dsm-title").textContent).toBe("_#(js:Data Worksheets)");
      expect(el.querySelector(".dsm-title").getAttribute("tabindex")).toBe("-1");
      expect(el.querySelector(".dsm-subtitle").textContent)
         .toBe("_#(js:Browse, open and organize the data worksheets your dashboards use.)");
      const buttons = Array.from(el.querySelectorAll(".dsm-toolbar .dsm-btn")).map(b => b.textContent.trim());
      expect(buttons).toEqual(["_#(js:New data worksheet)", "_#(New Folder)", "_#(Refresh)"]);
      expect(el.querySelector(".dsm-new-source").classList).toContain("btn-primary");
      expect(el.querySelector(".dsm-test")).toBeNull();
      expect(el.querySelector(".dsm-search").getAttribute("placeholder"))
         .toBe("_#(js:Search data worksheets)");
   });

   it("should show the columns Name, Created by and Modified, all sortable, with no Type or Status", () => {
      create(1189);
      const heads = Array.from(el.querySelectorAll(".dsm-row--head [role=columnheader]"))
         .map(h => h.textContent.trim()).filter(t => !!t);
      expect(heads).toEqual(["_#(Name)", "_#(Created by)", "_#(js:Modified)"]);
      expect(el.querySelectorAll(".dsm-row--head .dsm-sort").length).toBe(3);
      expect(el.querySelector(".dsm-cell--type")).toBeNull();
      expect(el.querySelector(".dsm-cell--status")).toBeNull();
   });

   it("should show every row, the Private folder first with the note and nothing else", () => {
      create();
      expect(names()).toEqual(["Private Data Worksheet", "Examples", "ws-locked", "ws-mat", "ws-plain",
         "ws-var"]);
      const priv = rowOf("Private Data Worksheet");
      const note = priv.querySelector(".dsm-private-note");
      expect(note.textContent).toBe("_#(Only you)");
      expect(note.closest("[aria-hidden]")).toBeNull();
      expect(priv.querySelector(".dsm-cell--created-by").textContent.trim()).toBe("");
      expect(priv.querySelector(".dsm-cell--created").textContent.trim()).toBe("");
      expect(priv.querySelector(".dsm-checkbox")).toBeNull();
   });

   it("should keep the Private folder first in every sort and direction", () => {
      create();

      for(const key of ["name", "createdBy", "created"]) {
         component.sortBy(<any> key);
         expect(component.rows[0].info.name).toBe("Private Data Worksheet");
         component.sortBy(<any> key);
         expect(component.rows[0].info.name).toBe("Private Data Worksheet");
      }
   });

   it("should show the modified date as the local time string of the raw time and blank for none", () => {
      create();
      expect(rowOf("ws-plain").querySelector(".dsm-cell--created").textContent.trim())
         .toBe(formatRawTime(RAW));
      expect(rowOf("ws-plain").querySelector(".dsm-cell--created-by").textContent.trim()).toBe("Admin User");
   });

   it("should show the icon of the kind of each row", () => {
      create();
      const icon = (name: string) => rowOf(name).querySelector(".dsm-name-icon").className;
      expect(icon("ws-plain")).toContain("worksheet-icon");
      expect(icon("ws-var")).toContain("variable-icon");
      expect(icon("ws-mat")).toContain("materialized-worksheet-icon");
      expect(icon("Examples")).toContain("folder-icon");
   });

   it("should give the kind icon before the materialized icon, as the tree does", () => {
      create(1189, listing({ files: [
         item("var-mat", { workSheetType: AssetConstants.VARIABLE_ASSET, materialized: true }),
         item("plain-mat", { materialized: true })] }));
      const icon = (name: string) => rowOf(name).querySelector(".dsm-name-icon").className;
      expect(icon("var-mat")).toContain("variable-icon");
      expect(icon("var-mat")).not.toContain("materialized");
      expect(icon("plain-mat")).toContain("materialized-worksheet-icon");
   });

   it("should truncate with the full name as the tooltip", () => {
      create();
      expect(rowOf("ws-plain").querySelector(".dsm-cell--name").getAttribute("title")).toBe("ws-plain");
   });

   describe("row menus", () => {
      it("should offer Details, Open, Rename, Move, Delete for a worksheet, with no icons", () => {
         create();
         const items = menuItems("ws-plain");
         expect(items.map(i => i.getAttribute("data-item"))).toEqual(["details", "open", "rename", "move", "delete"]);
         expect(items.every(i => !i.querySelector("i"))).toBe(true);
      });

      it("should offer Details, Rename, Move, Delete for a folder and only Open for the Private folder", () => {
         create();
         expect(menuItems("Examples").map(i => i.getAttribute("data-item")))
            .toEqual(["details", "rename", "move", "delete"]);
         expect(menuItems("Private Data Worksheet").map(i => i.getAttribute("data-item"))).toEqual(["open"]);
      });

      it("should disable Rename, Move and Delete of a locked worksheet with the reasons", () => {
         create();
         const byId = (id: string) => menuItems("ws-locked").find(i => i.getAttribute("data-item") === id);
         expect(byId("rename").getAttribute("aria-disabled")).toBe("true");
         expect(byId("rename").getAttribute("title")).toBe("_#(js:You don't have permission to change this item)");
         expect(byId("delete").getAttribute("aria-disabled")).toBe("true");
         expect(byId("delete").getAttribute("title")).toBe("_#(js:You don't have permission to delete this item)");
         expect(byId("move").getAttribute("aria-disabled")).toBe("true");
      });

      it("should disable only Delete and Move when it is not deletable", () => {
         create(1189, listing({ files: [item("ws-keep", { deletable: false })] }));
         const byId = (id: string) => menuItems("ws-keep").find(i => i.getAttribute("data-item") === id);
         expect(byId("rename").getAttribute("aria-disabled")).toBe("false");
         expect(byId("move").getAttribute("aria-disabled")).toBe("true");
         expect(byId("delete").getAttribute("title")).toBe("_#(js:You don't have permission to delete this item)");
      });

      it("should select the row and show its panel for Details", () => {
         create();
         menuItems("ws-plain").find(i => i.getAttribute("data-item") === "details").click();
         fixture.detectChanges();
         expect(rowOf("ws-plain").classList).toContain("dsm-row--selected");
         expect(el.querySelector(".dsm-panel-name").textContent).toBe("ws-plain");
      });
   });

   describe("panel", () => {
      it("should ask to select a data worksheet before one is selected", () => {
         create();
         expect(el.querySelector(".dsm-panel .dsm-state-title").textContent).toBe("_#(js:Select a data worksheet)");
         expect(el.querySelector(".dsm-panel .dsm-state-line").textContent).toBe("_#(js:See its details here.)");
      });

      it("should list the fields of a worksheet in order, with the Open and Show Info buttons", () => {
         create();
         click(rowOf("ws-plain"));
         const labels = Array.from(el.querySelectorAll(".dsm-details dt")).map(d => d.textContent);
         expect(labels).toEqual(["_#(Created by)", "_#(Created)", "_#(Modified)", "_#(Description)"]);
         const buttons = Array.from(el.querySelectorAll(".dsm-panel-buttons .btn"));
         expect(buttons.map(b => b.textContent.trim())).toEqual(["_#(Open)", "_#(Show Info)"]);
         expect(buttons.every(b => b.classList.contains("btn-default") && !b.classList.contains("btn-primary"))).toBe(true);
      });

      const summaryRequest = () => http.expectOne(r => r.url.endsWith("worksheet/root-table-assemblies"));

      it("should load once and show who uses the worksheet and its first fields", () => {
         create();
         click(rowOf("ws-plain"));
         const request = summaryRequest();
         expect(request.request.params.get("path")).toBe("ws-plain");
         expect(request.request.params.get("scope")).toBe("1");
         expect(el.querySelector(".dsm-summary-loading")).not.toBeNull();

         request.flush({
            usedBy: [{ name: "Sales", path: "Sales", type: "viewsheet" }],
            primaryTableAssembly: { fields: ["a", "b", "c", "d", "e", "f", "g"]
               .map(name => ({ name, type: "integer" })) }
         });
         fixture.detectChanges();
         const labels = Array.from(el.querySelectorAll(".dsm-panel .dsm-section-label"))
            .map(l => l.textContent.trim());
         expect(labels).toEqual(["_#(Used by) (1)", "_#(Fields) (7)", "_#(DETAILS)"]);
         expect(el.querySelector(".dsm-used-by").textContent.trim()).toBe("Sales");
         expect(el.querySelectorAll(".dsm-fields li").length).toBe(6);
         expect(el.querySelector(".dsm-fields .dsm-summary-type").textContent).toBe("_#(js:Number)");

         click(rowOf("ws-var"));
         summaryRequest();
         click(rowOf("ws-plain"));
         http.expectNone(r => r.url.endsWith("worksheet/root-table-assemblies"));
      });

      it("should list two dashboards of one name without a duplicate key warning", () => {
         const warn = vi.spyOn(console, "warn");
         create();
         click(rowOf("ws-plain"));
         const user = { name: "Sales", path: "Sales", type: "viewsheet" };
         summaryRequest().flush({ usedBy: [user, user] });
         fixture.detectChanges();
         expect(el.querySelectorAll(".dsm-used-by li").length).toBe(2);
         expect(warn.mock.calls.filter(c => String(c[0]).includes("NG0955"))).toEqual([]);
      });

      it("should say when no dashboard uses the worksheet and leave out empty fields", () => {
         create();
         click(rowOf("ws-plain"));
         summaryRequest().flush({ usedBy: [], primaryTableAssembly: null });
         fixture.detectChanges();
         expect(el.querySelector(".dsm-used-by").textContent.trim())
            .toBe("_#(Not used by any dashboard you can open)");
         expect(el.querySelector(".dsm-fields")).toBeNull();
      });

      it("should show the details and buttons only when the summary cannot be read", () => {
         create();
         click(rowOf("ws-plain"));
         summaryRequest().flush("", { status: 500, statusText: "Server Error" });
         fixture.detectChanges();
         expect(el.querySelector(".dsm-used-by")).toBeNull();
         expect(el.querySelector(".dsm-summary-loading")).toBeNull();
         expect(el.querySelector(".dsm-panel-open")).not.toBeNull();
      });

      it("should leave out the description when there is none", () => {
         create();
         click(rowOf("ws-var"));
         expect(Array.from(el.querySelectorAll(".dsm-details dt")).map(d => d.textContent))
            .not.toContain("_#(Description)");
      });

      it("should show Name, Kind and Note for the Private folder with an Open button", () => {
         create();
         click(rowOf("Private Data Worksheet"));
         expect(Array.from(el.querySelectorAll(".dsm-details dt")).map(d => d.textContent))
            .toEqual(["_#(Name)", "_#(Kind)", "_#(Note)"]);
         expect(Array.from(el.querySelectorAll(".dsm-details dd")).map(d => d.textContent))
            .toEqual(["Private Data Worksheet", "_#(js:Folder)", "_#(Only you)"]);
         expect(Array.from(el.querySelectorAll(".dsm-panel-buttons .btn")).map(b => b.textContent.trim()))
            .toEqual(["_#(Open)"]);
      });

      it("should open the Info tab of the worksheet for Show Info", () => {
         create();
         const open = vi.spyOn(TestBed.inject(DatasourceEditorService), "open").mockImplementation(() => {});
         click(rowOf("ws-plain"));
         click(el.querySelector(".dsm-panel-info"));
         expect(open).toHaveBeenCalledWith({ kind: "assetInfo", assetType: "worksheet", path: "ws-plain",
            scope: 1, name: "ws-plain" });
      });

      it("should open the worksheet for Open", () => {
         create();
         const request = vi.spyOn(manager, "requestOpenSheet");
         click(rowOf("ws-plain"));
         click(el.querySelector(".dsm-panel-open"));
         expect(request).toHaveBeenCalledWith({ type: "worksheet", assetId: "1^2^__NULL__^ws-plain^host-org" });
      });
   });

   describe("bulk bar", () => {
      it("should show Move, Delete and Clear for two rows, with a checkbox only on the rows that have one", () => {
         create();
         click(rowOf("ws-plain"));
         click(rowOf("ws-var"), { ctrlKey: true });
         expect(Array.from(el.querySelectorAll(".dsm-bulkbar .dsm-bulk-move, .dsm-bulkbar .dsm-bulk-delete, .dsm-bulkbar .dsm-bulk-clear"))
            .map(b => b.textContent.trim())).toEqual(["_#(Move)", "_#(Delete)", "_#(Clear)"]);
         expect(rowOf("ws-plain").querySelector(".dsm-checkbox--on")).not.toBeNull();
         expect(rowOf("Private Data Worksheet").querySelector(".dsm-checkbox")).toBeNull();
      });
   });

   describe("New data worksheet and New Folder", () => {
      it("should ask Composer for a new worksheet through the strategy, never touching a data source", () => {
         create();
         const request = vi.spyOn(manager, "requestNewWorksheet");
         expect(component.hasSources).toBe(false);
         click(el.querySelector(".dsm-new-source"));
         expect(request).toHaveBeenCalledTimes(1);
      });

      it("should carry the shown folder to Composer, as the folder the first Save As proposes (step 3 F1)", () => {
         create();
         const request = vi.spyOn(manager, "requestNewWorksheet");
         click(el.querySelector(".dsm-new-source"));
         const folder = request.mock.calls[0][0];
         expect(folder.scope).toBe(1);
         expect(folder.type).toBe(AssetType.FOLDER);
         expect(folder.path).toBe("/");
         expect(folder.identifier).toBe("1^1^__NULL__^/");
      });

      it("should open the new worksheet with no folder when the Private folder's user cannot be read", () => {
         create();
         const request = vi.spyOn(manager, "requestNewWorksheet");
         (<any> component).strategy.newItem("User Worksheet");
         http.expectOne(r => r.url.endsWith("get-current-user"))
            .flush("x", { status: 500, statusText: "Server Error" });
         expect(request).toHaveBeenCalledWith(null);
      });

      it("should disable the buttons with the reason when the folder cannot be written to", () => {
         create(1189, listing({ worksheetAccess: false }));
         expect(el.querySelector(".dsm-new-source").getAttribute("aria-disabled")).toBe("true");
         expect(el.querySelector("#dsm-tip-new-source").textContent)
            .toBe("_#(js:You don't have permission to create data worksheets here)");
         const request = vi.spyOn(manager, "requestNewWorksheet");
         click(el.querySelector(".dsm-new-source"));
         expect(request).not.toHaveBeenCalled();
      });
   });

   describe("states", () => {
      it("should keep the Private row and show the empty text below it when it is the only row (I4)", () => {
         create(1189, listing({ files: [], folders: [PRIVATE] }));
         expect(names()).toEqual(["Private Data Worksheet"]);
         expect(el.querySelector(".dsm-grid")).not.toBeNull();
         const state = el.querySelector(".dsm-state--below");
         expect(state.textContent).toContain("_#(js:No data worksheets yet)");
         expect(state.querySelector(".dsm-state-line").textContent)
            .toBe("_#(js:Create a data worksheet to prepare data for your dashboards.)");
         expect(state.querySelector(".dsm-empty-new").textContent).toBe("_#(js:New data worksheet)");
         // the text is below the grid
         expect(el.querySelector(".dsm-grid").compareDocumentPosition(state) &
            Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
         // and the Private folder can still be opened
         click(rowOf("Private Data Worksheet"));
         expect(rowOf("Private Data Worksheet").classList).toContain("dsm-row--selected");
      });

      it("should show no text below the grid when there are other rows", () => {
         create();
         expect(el.querySelector(".dsm-state--below")).toBeNull();
      });

      it("should keep the folder-empty state for a normal folder with no rows at all", () => {
         create();
         component.go({ path: "Examples" });
         http.expectOne(r => r.url.endsWith("api/portal/data/browser/Examples"))
            .flush(listing({ root: false, folders: [], files: [],
               currentFolder: [item("", { path: "/", type: AssetType.FOLDER }),
                  item("Examples", { type: AssetType.FOLDER })] }));
         fixture.detectChanges();
         expect(el.querySelector(".dsm-state--empty .dsm-state-title").textContent)
            .toBe("_#(This folder is empty)");
         expect(el.querySelector(".dsm-grid")).toBeNull();
      });

      it("should show the no-access state with no button for a user without access", () => {
         create(1189, listing({ files: [], folders: [], worksheetAccess: false }));
         expect(el.querySelector(".dsm-state-title").textContent).toBe("_#(js:No data worksheets you can access)");
         expect(el.querySelector(".dsm-empty-new")).toBeNull();
      });

      it("should show the load error", () => {
         fixture = TestBed.createComponent(WorksheetRootPageComponent);
         el = fixture.nativeElement;
         fixture.detectChanges();
         http.expectOne(r => r.url.endsWith("api/portal/data/browser"))
            .flush("x", { status: 500, statusText: "Server Error" });
         fixture.detectChanges();
         expect(el.querySelector(".dsm-state--error .dsm-chip-text").textContent)
            .toBe("_#(js:Could not load data worksheets)");
      });

      it("should draw every row of a folder of 300 worksheets", () => {
         const files = Array.from({ length: 300 }, (_, i) => item("w" + i));
         create(1189, listing({ files, folders: [] }));
         expect(rows().length).toBe(300);
      });
   });

   describe("search", () => {
      it("should post the query to the dataset search and show the Location column and the banner", () => {
         vi.useFakeTimers();
         create(1500);
         component.onSearchInput("deep");
         vi.advanceTimersByTime(400);
         const request = http.expectOne(r => r.method === "POST" && r.url.endsWith("api/data/search/datasets"));
         expect(request.request.body).toEqual({ query: "deep", path: "/", scope: 1 });
         request.flush({ assets: [item("Examples/sub/deep-ws", { name: "deep-ws" })], assetNames: [] });
         fixture.detectChanges();
         expect(el.querySelector(".dsm-cell--location")).not.toBeNull();
         expect(el.querySelector(".dsm-location-link").textContent.trim()).toBe("Examples/sub");
         expect(el.querySelector(".dsm-banner-text").textContent).toContain("Search results");
      });

      it("should show No search results found when nothing matches", () => {
         vi.useFakeTimers();
         create(1500);
         component.onSearchInput("zzz");
         vi.advanceTimersByTime(400);
         http.expectOne(r => r.url.endsWith("api/data/search/datasets")).flush({ assets: [], assetNames: [] });
         fixture.detectChanges();
         expect(el.querySelector(".dsm-state-title").textContent).toBe("_#(No search results found.)");
      });

      it("should keep the selected rows that remain when a search runs", () => {
         vi.useFakeTimers();
         create(1500);
         click(rowOf("ws-plain"));
         click(rowOf("ws-var"), { ctrlKey: true });
         component.onSearchInput("ws");
         vi.advanceTimersByTime(400);
         http.expectOne(r => r.url.endsWith("api/data/search/datasets"))
            .flush({ assets: [item("ws-plain"), item("ws-var")], assetNames: [] });
         fixture.detectChanges();
         expect(rowOf("ws-plain").classList).toContain("dsm-row--selected");
         expect(rowOf("ws-var").classList).toContain("dsm-row--selected");
      });
   });

   describe("delete and rename", () => {
      it("should ask before deleting, close nothing on Cancel and send nothing", async () => {
         create();
         const confirm = vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("cancel");
         menuItems("ws-plain").find(i => i.getAttribute("data-item") === "delete").click();
         await vi.waitFor(() => expect(confirm).toHaveBeenCalled());
         expect(confirm.mock.calls[0][2]).toBe("_#(js:common.tree.deleteSelected)");
         http.expectNone(r => r.url.includes("remove-asset"));
      });

      it("should close the tab of a deleted worksheet, then send the delete, and focus the next row", async () => {
         create();
         const closed: ComposerTabModel[] = [];
         component.openTabs = [new ComposerTabModel(<any> "worksheet",
            <any> { id: "1^2^__NULL__^ws-plain^host-org" })];
         component.tabClose.subscribe(t => closed.push(t));
         vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("ok");

         menuItems("ws-plain").find(i => i.getAttribute("data-item") === "delete").click();
         const request = await vi.waitFor(() => {
            const open = http.match(r => r.url.endsWith("composer/asset-tree/remove-asset"));
            expect(open.length).toBe(1);
            return open[0];
         });
         expect(closed).toEqual(component.openTabs);
         expect((<any> request.request.body).entry.path).toBe("ws-plain");
      });

      it("should refuse the rename of an open worksheet in the message line and send nothing", () => {
         create();
         component.openTabs = [new ComposerTabModel(<any> "worksheet",
            <any> { id: "1^2^__NULL__^ws-plain^host-org" })];
         vi.spyOn(ComponentTool, "showDialog").mockImplementation((_modal: any, _cls: any, onOk: any) => {
            onOk("renamed");
            return <any> {};
         });

         component.renameRow(component.rows.find(r => r.info.name === "ws-plain"));
         fixture.detectChanges();

         expect(el.querySelector(".dsm-message").textContent).toBe("_#(js:common.tree.renameForbidden)");
         http.expectNone(r => r.url.includes("rename-asset"));
      });
   });

   it("should not follow the folder in the tree or take the Data Sources page's navigation", () => {
      const reported = vi.spyOn(manager, "reportFolder");
      create();
      manager.navigate({ path: "Examples" });
      fixture.detectChanges();
      http.expectNone(r => r.url.includes("Examples"));
      expect(reported).not.toHaveBeenCalled();
   });

   it("should open a folder inside the page and name its breadcrumbs", () => {
      create();
      component.go({ path: "Examples" });
      const request = http.expectOne(r => r.url.endsWith("api/portal/data/browser/Examples"));
      expect(request.request.params.get("scope")).toBe("1");
      request.flush(listing({ root: false, folders: [], files: [item("Examples/a", { name: "a" })],
         currentFolder: [item("", { path: "/", type: AssetType.FOLDER }),
            item("Examples", { type: AssetType.FOLDER })] }));
      fixture.detectChanges();
      expect(component.crumbs.map(c => c.label)).toEqual(["_#(js:Data Worksheets)", "Examples"]);
   });

   it("should show the Private folder as a breadcrumb inside the Private scope", () => {
      create();
      component.go({ path: "User Worksheet" });
      const request = http.expectOne(r => r.url.endsWith("api/portal/data/browser/User%20Worksheet") ||
         r.url.endsWith("api/portal/data/browser/User Worksheet"));
      expect(request.request.params.get("scope")).toBe("4");
      request.flush(listing({ root: true, folders: [], files: [], currentFolder: [item("", { path: "/", scope: 4, type: AssetType.FOLDER })] }));
      fixture.detectChanges();
      expect(component.crumbs.map(c => c.label)).toEqual(["_#(js:Data Worksheets)", "_#(js:User Worksheet)"]);
      expect(component.isRoot).toBe(false);
   });

   // ---- review round 1 -----------------------------------------------------------------

   const REMOVE = (r: any) => r.url.endsWith("composer/asset-tree/remove-asset");
   const BROWSER_ROOT = (r: any) => r.url.endsWith("api/portal/data/browser") &&
      r.params.get("scope") === "1";

   /** Pick Delete in the row menu; the client confirmation is answered with `answer`. */
   function startDelete(name: string, ...answers: string[]) {
      const dialog = vi.spyOn(ComponentTool, "showMessageDialog");

      answers.forEach(a => dialog.mockResolvedValueOnce(<any> a));
      menuItems(name).find(i => i.getAttribute("data-item") === "delete").click();
      return dialog;
   }

   async function removeRequest() {
      return vi.waitFor(() => {
         const open = http.match(REMOVE);
         expect(open.length).toBe(1);
         return open[0];
      });
   }

   const selectedNames = () => Array.from(el.querySelectorAll<HTMLElement>(".dsm-row--selected"))
      .map(r => r.querySelector(".dsm-name-text").textContent.trim());

   describe("websocket of the page (I1)", () => {
      function connection() {
         return { subscribe: vi.fn(), disconnect: vi.fn() };
      }

      it("should connect once and release the connection when the page is destroyed", () => {
         const conn = connection();
         stompConnect.mockReturnValue(of(conn));
         create();

         expect(stompConnect).toHaveBeenCalledTimes(1);
         expect(stompConnect).toHaveBeenCalledWith("../vs-events");
         expect(conn.subscribe.mock.calls.map(c => c[0])).toContain("/user/asset-changed");
         expect(conn.disconnect).not.toHaveBeenCalled();

         fixture.destroy();
         expect(conn.disconnect).toHaveBeenCalledTimes(1);
      });

      it("should release one connection for each time the page is opened and closed", () => {
         const conns: any[] = [];
         stompConnect.mockImplementation(() => {
            const conn = connection();
            conns.push(conn);
            return of(conn);
         });

         for(let i = 0; i < 5; i++) {
            create();
            fixture.destroy();
            el.remove();
         }

         expect(conns.length).toBe(5);
         expect(conns.every(c => c.disconnect.mock.calls.length === 1)).toBe(true);
      });

      it("should not keep a connection that completes after the page was closed", () => {
         const pending = new Subject<any>();
         const conn = connection();
         stompConnect.mockReturnValue(pending);
         create();
         fixture.destroy();

         pending.next(conn);

         expect(conn.subscribe).not.toHaveBeenCalled();
      });

      it("should survive a failed connect with the list still shown", () => {
         const log = vi.spyOn(console, "error").mockImplementation(() => {});
         stompConnect.mockReturnValue(throwError(() => new Error("no server")));
         create();
         expect(names()).toContain("ws-plain");
         expect(log).toHaveBeenCalled();
      });
   });

   describe("reload on change (G13)", () => {
      it("should reload when an asset changes anywhere, and after the page's own actions", () => {
         vi.useFakeTimers();
         const conn = { subscribe: vi.fn(), disconnect: vi.fn() };
         stompConnect.mockReturnValue(of(conn));
         create();
         const handler = conn.subscribe.mock.calls.find(c => c[0] === "/user/asset-changed")[1];

         handler({ frame: { body: JSON.stringify({}) } });
         vi.advanceTimersByTime(600);
         http.expectOne(BROWSER_ROOT).flush(listing({ files: [item("ws-new")] }));
         fixture.detectChanges();
         expect(names()).toContain("ws-new");

         component.refresh();
         http.expectOne(BROWSER_ROOT).flush(listing());
         fixture.detectChanges();
         expect(names()).toContain("ws-plain");
      });
   });

   describe("delete answers (I3)", () => {
      it("should focus the next row after the server deleted, without selecting it", async () => {
         create();
         click(rowOf("ws-plain"));
         startDelete("ws-plain", "ok");

         (await removeRequest()).flush(null);
         http.expectOne(BROWSER_ROOT).flush(listing({ files: [item("ws-locked"), item("ws-mat"), item("ws-var")] }));
         fixture.detectChanges();

         expect(document.activeElement).toBe(rowOf("ws-var"));
         expect(selectedNames()).toEqual([]);
         expect(component.rowSelectedKeysTopLevel()).toEqual([]);
         expect(el.querySelector(".dsm-panel-name")).toBeNull();
      });

      it("should focus the previous row after the last row was deleted", async () => {
         create();
         click(rowOf("ws-var"));
         startDelete("ws-var", "ok");

         (await removeRequest()).flush(null);
         http.expectOne(BROWSER_ROOT).flush(listing({ files: [item("ws-plain"), item("ws-locked"), item("ws-mat")] }));
         fixture.detectChanges();

         expect(document.activeElement).toBe(rowOf("ws-plain"));
         expect(selectedNames()).toEqual([]);
      });

      it("should focus the page heading after the only row was deleted", async () => {
         create();
         component.go({ path: "Examples" });
         const folderModel = (files: WorksheetBrowserInfo[]) => listing({ root: false, folders: [], files,
            currentFolder: [item("", { path: "/", type: AssetType.FOLDER }),
               item("Examples", { type: AssetType.FOLDER })] });
         http.expectOne(r => r.url.endsWith("api/portal/data/browser/Examples"))
            .flush(folderModel([item("Examples/only", { name: "only" })]));
         fixture.detectChanges();
         click(rowOf("only"));
         startDelete("only", "ok");

         (await removeRequest()).flush(null);
         http.expectOne(r => r.url.endsWith("api/portal/data/browser/Examples"))
            .flush(folderModel([]));
         fixture.detectChanges();

         await vi.waitFor(() => expect(document.activeElement).toBe(el.querySelector(".dsm-title")));
         expect(selectedNames()).toEqual([]);
      });

      it("should keep selection and focus when the user cancels the first confirmation", async () => {
         create();
         click(rowOf("ws-plain"));
         component.focusRow("ws-plain");
         const dialog = startDelete("ws-plain", "cancel");

         await vi.waitFor(() => expect(dialog).toHaveBeenCalled());
         await Promise.resolve();
         http.expectNone(REMOVE);
         http.expectNone(BROWSER_ROOT);
         expect(selectedNames()).toEqual(["ws-plain"]);
         expect(document.activeElement).toBe(rowOf("ws-plain"));
      });

      it("should keep selection and focus when the server asks and the user cancels", async () => {
         create();
         click(rowOf("ws-plain"));
         component.focusRow("ws-plain");
         const dialog = startDelete("ws-plain", "ok", "cancel");

         (await removeRequest()).flush({ type: "CONFIRM", message: "used by a dashboard" });
         await vi.waitFor(() => expect(dialog).toHaveBeenCalledTimes(2));
         await Promise.resolve();
         await Promise.resolve();

         http.expectNone(REMOVE);
         http.expectNone(BROWSER_ROOT);
         expect(selectedNames()).toEqual(["ws-plain"]);
         expect(document.activeElement).toBe(rowOf("ws-plain"));
      });

      it("should keep selection and focus when the server refuses, and show its text", async () => {
         create();
         click(rowOf("ws-plain"));
         component.focusRow("ws-plain");
         startDelete("ws-plain", "ok");

         (await removeRequest()).flush({ type: "ERROR", message: "No way" });
         fixture.detectChanges();

         http.expectNone(BROWSER_ROOT);
         expect(selectedNames()).toEqual(["ws-plain"]);
         expect(document.activeElement).toBe(rowOf("ws-plain"));
      });

      it("should not open the drawer for a delete at a narrow pane", async () => {
         create(900);
         startDelete("ws-plain", "ok");

         (await removeRequest()).flush(null);
         http.expectOne(BROWSER_ROOT).flush(listing({ files: [item("ws-locked"), item("ws-mat"), item("ws-var")] }));
         fixture.detectChanges();

         expect(el.querySelector(".dsm-panel--overlay")).toBeNull();
      });
   });

   describe("the shown folder is gone (I2)", () => {
      it("should go up to the nearest folder that exists and say so", () => {
         create();
         component.go({ path: "Examples/sub" });
         http.expectOne(r => r.url.endsWith("api/portal/data/browser/Examples/sub"))
            .flush(listing({ root: false, folders: [], files: [item("Examples/sub/a", { name: "a" })],
               currentFolder: chain("Examples", "Examples/sub") }));
         fixture.detectChanges();

         component.reload();
         http.expectOne(r => r.url.endsWith("api/portal/data/browser/Examples/sub"))
            .flush("gone", { status: 404, statusText: "Not Found" });
         // Examples is gone too
         http.expectOne(r => r.url.endsWith("api/portal/data/browser/Examples"))
            .flush("gone", { status: 404, statusText: "Not Found" });
         http.expectOne(BROWSER_ROOT).flush(listing());
         fixture.detectChanges();

         expect(component.path).toBe("");
         expect(component.crumbs.map(c => c.label)).toEqual(["_#(js:Data Worksheets)"]);
         expect(el.querySelector(".dsm-message").textContent)
            .toBe("_#(js:The folder is no longer available)");
         expect(el.querySelector(".dsm-state--error")).toBeNull();
         expect(names()).toContain("ws-plain");
      });

      it("should keep the selection of rows that remain, by row key", () => {
         create();
         component.go({ path: "Examples" });
         http.expectOne(r => r.url.endsWith("api/portal/data/browser/Examples"))
            .flush(listing({ root: false, folders: [], files: [item("Examples/a", { name: "a" })],
               currentFolder: chain("Examples") }));
         fixture.detectChanges();
         // a row that exists in the parent too
         (<any> component).selected.add("ws-plain");

         component.reload();
         http.expectOne(r => r.url.endsWith("api/portal/data/browser/Examples"))
            .flush("gone", { status: 404, statusText: "Not Found" });
         http.expectOne(BROWSER_ROOT).flush(listing());
         fixture.detectChanges();

         expect(selectedNames()).toEqual(["ws-plain"]);
      });

      it("should show the load error at the root, where there is nothing to go up to", () => {
         create();
         component.reload();
         http.expectOne(BROWSER_ROOT).flush("x", { status: 500, statusText: "Server Error" });
         fixture.detectChanges();

         expect(el.querySelector(".dsm-state--error")).not.toBeNull();
         expect(el.querySelector(".dsm-message")).toBeNull();
      });
   });

   describe("Private row keys", () => {
      it("should not take part in a Ctrl+Space selection", () => {
         create();
         component.focusRow("User Worksheet");
         rowOf("Private Data Worksheet").dispatchEvent(new KeyboardEvent("keydown",
            { key: " ", ctrlKey: true, bubbles: true, cancelable: true }));
         fixture.detectChanges();

         expect(selectedNames()).toEqual([]);
      });
   });

   describe("no data source capability is reached (G7)", () => {
      it("should have no data source capabilities and never fail on a page action", () => {
         create();
         expect(component.hasSources).toBe(false);
         expect((<any> component).ds).toBeNull();
         const error = vi.spyOn(console, "error").mockImplementation(() => {});
         const request = vi.spyOn(manager, "requestNewWorksheet");

         click(el.querySelector(".dsm-new-source"));
         component.sortBy(<any> "name");
         component.sortBy(<any> "created");
         click(rowOf("ws-plain"));
         click(rowOf("Examples"));
         fixture.detectChanges();

         expect(request).toHaveBeenCalledTimes(1);
         expect(error).not.toHaveBeenCalled();
         http.expectNone(r => r.url.includes("api/data/datasources"));
      });
   });

   describe("New Folder (J12)", () => {
      function pickName(name: string) {
         return vi.spyOn(ComponentTool, "showDialog").mockImplementation(
            (_modal: any, cls: any, onOk: any) => {
               expect(cls).toBe(InputNameDialog);
               onOk(name);
               return <any> {};
            });
      }

      it("should send the tree's add-folder call with the shown folder and reload", () => {
         create();
         component.go({ path: "Examples" });
         http.expectOne(r => r.url.endsWith("api/portal/data/browser/Examples"))
            .flush(listing({ root: false, folders: [], files: [], currentFolder: chain("Examples") }));
         pickName("Reports");

         component.newFolder();
         const request = http.expectOne(r => r.url.endsWith("composer/asset-tree/add-folder"));
         expect((<any> request.request.body).name).toBe("Reports");
         expect((<any> request.request.body).parent.path).toBe("Examples");
         expect((<any> request.request.body).parent.scope).toBe(1);
         request.flush(null);
         http.expectOne(r => r.url.endsWith("api/portal/data/browser/Examples")).flush(listing({ root: false, folders: [], files: [], currentFolder: chain("Examples") }));
      });

      it("should create the folder in the user scope inside the Private folder", () => {
         create();
         component.go({ path: "User Worksheet" });
         http.expectOne(r => r.url.includes("api/portal/data/browser/User"))
            .flush(listing({ root: true, folders: [], files: [] }));
         fixture.detectChanges();
         pickName("Mine");

         component.newFolder();
         http.expectOne(r => r.url.endsWith("api/portal/get-current-user"))
            .flush({ name: { name: "admin", orgID: "host-org" } });
         const request = http.expectOne(r => r.url.endsWith("composer/asset-tree/add-folder"));
         expect((<any> request.request.body).parent.scope).toBe(4);
         expect((<any> request.request.body).parent.path).toBe("/");
         expect((<any> request.request.body).parent.user).toContain("admin");
         request.flush(null);
         http.expectOne(r => r.url.includes("api/portal/data/browser/User"))
            .flush(listing({ root: true, folders: [], files: [] }));
      });
   });

   describe("Move (J12)", () => {
      function pickTarget(target: [string, number]) {
         const dialog: any = {};
         const open = vi.spyOn(ComponentTool, "showDialog").mockImplementation(
            (_modal: any, cls: any, onOk: any) => {
               expect(cls).toBe(MoveAssetDialogComponent);
               setTimeout(() => onOk(target));
               return dialog;
            });
         return { dialog, open };
      }

      it("should open the Portal move dialog, then send the change-asset call and reload", async () => {
         create();
         const { dialog } = pickTarget(["Examples", 1]);
         click(rowOf("ws-plain"));

         component.moveInfos([component.rows.find(r => r.info.name === "ws-plain").info]);
         expect(dialog.originalPaths).toEqual(["ws-plain"]);
         expect(dialog.parentScope).toBe(1);

         const request = await vi.waitFor(() => {
            const open = http.match(r => r.url.endsWith("composer/asset-tree/change-asset"));
            expect(open.length).toBe(1);
            return open[0];
         });
         const body: any = request.request.body;
         expect(body.parent.path).toBe("Examples");
         expect(body.parent.scope).toBe(1);
         expect(body.entries.map((e: any) => e.path)).toEqual(["ws-plain"]);
         request.flush(null);
         http.expectOne(BROWSER_ROOT).flush(listing());
      });

      it("should move into the Private folder with the user's entry", async () => {
         create();
         pickTarget(["/", 4]);

         component.moveInfos([component.rows.find(r => r.info.name === "ws-plain").info]);
         const user = await vi.waitFor(() => {
            const open = http.match(r => r.url.endsWith("api/portal/get-current-user"));
            expect(open.length).toBe(1);
            return open[0];
         });
         user.flush({ name: { name: "admin", orgID: "host-org" } });

         const request = http.expectOne(r => r.url.endsWith("composer/asset-tree/change-asset"));
         const body: any = request.request.body;
         expect(body.parent.scope).toBe(4);
         expect(body.parent.path).toBe("/");
         expect(body.parent.user).toContain("admin");
         request.flush(null);
         http.expectOne(BROWSER_ROOT).flush(listing());
      });
   });

   describe("the shown folder is answered with a shortened chain (E23)", () => {
      it("should switch to the nearest folder, say so, and load its rows (folder deleted)", () => {
         create();
         component.go({ path: "Examples/sub" });
         http.expectOne(r => r.url.endsWith("api/portal/data/browser/Examples/sub"))
            .flush(listing({ root: false, folders: [], files: [item("Examples/sub/a", { name: "a" })],
               currentFolder: chain("Examples", "Examples/sub") }));
         fixture.detectChanges();
         (<any> component).selected.add("Examples/z");

         component.refresh();
         // 200 with the chain of the parent and the dead folder's empty rows
         http.expectOne(r => r.url.endsWith("api/portal/data/browser/Examples/sub"))
            .flush(listing({ root: false, folders: [], files: [], currentFolder: chain("Examples") }));
         // the parent's own rows are requested
         http.expectOne(r => r.url.endsWith("api/portal/data/browser/Examples"))
            .flush(listing({ root: false, folders: [], files: [item("Examples/z", { name: "z" })],
               currentFolder: chain("Examples") }));
         fixture.detectChanges();

         expect(component.path).toBe("Examples");
         expect(names()).toEqual(["z"]);
         expect(selectedNames()).toEqual(["z"]);
         expect(component.crumbs.map(c => c.label)).toEqual(["_#(js:Data Worksheets)", "Examples"]);
         expect(el.querySelector(".dsm-message").textContent)
            .toBe("_#(js:The folder is no longer available)");
         expect(el.querySelector(".dsm-state--empty")).toBeNull();

         // a later Refresh asks for the folder that exists, not the dead path
         component.refresh();
         http.expectNone(r => r.url.endsWith("Examples/sub"));
         http.expectOne(r => r.url.endsWith("api/portal/data/browser/Examples"))
            .flush(listing({ root: false, folders: [], files: [item("Examples/z", { name: "z" })],
               currentFolder: chain("Examples") }));
      });

      it("should list the renamed folder in the parent after the shown folder was renamed", () => {
         create();
         component.go({ path: "Examples" });
         http.expectOne(r => r.url.endsWith("api/portal/data/browser/Examples"))
            .flush(listing({ root: false, folders: [], files: [], currentFolder: chain("Examples") }));
         fixture.detectChanges();

         component.refresh();
         http.expectOne(r => r.url.endsWith("api/portal/data/browser/Examples"))
            .flush(listing({ root: true, folders: [], files: [], currentFolder: chain() }));
         http.expectOne(BROWSER_ROOT).flush(listing({ folders: [PRIVATE,
            item("Renamed", { type: AssetType.FOLDER, id: "1^1^__NULL__^Renamed^host-org" })], files: [] }));
         fixture.detectChanges();

         expect(component.path).toBe("");
         expect(names()).toEqual(["Private Data Worksheet", "Renamed"]);
         expect(el.querySelector(".dsm-message").textContent)
            .toBe("_#(js:The folder is no longer available)");
      });

      it("should not mistake the Private folder's own chain for a shortened one", () => {
         create();
         component.go({ path: "User Worksheet" });
         http.expectOne(r => r.url.includes("api/portal/data/browser/User"))
            .flush(listing({ root: true, folders: [], files: [],
               currentFolder: [item("", { path: "/", scope: 4, type: AssetType.FOLDER })] }));
         fixture.detectChanges();

         expect(component.path).toBe("User Worksheet");
         expect(el.querySelector(".dsm-message")).toBeNull();
      });
   });

   describe("row icons follow the tree (E6)", () => {
      it("should draw the Private folder with the private worksheet icon and the rest as the tree", () => {
         create(1189, listing({
            folders: [PRIVATE, EXAMPLES],
            files: [item("w-var", { workSheetType: AssetConstants.VARIABLE_ASSET }),
               item("w-cond", { workSheetType: AssetConstants.CONDITION_ASSET }),
               item("w-group", { workSheetType: AssetConstants.NAMED_GROUP_ASSET }),
               item("w-date", { workSheetType: AssetConstants.DATE_RANGE_ASSET }),
               item("w-mat", { materialized: true }), item("w-plain")] }));
         const icon = (name: string) => rowOf(name).querySelector(".dsm-name-icon").className;

         expect(icon("Private Data Worksheet")).toContain("private-worksheet-icon");
         expect(icon("Private Data Worksheet")).not.toContain("folder-icon");
         expect(icon("Examples")).toContain("folder-icon");
         expect(icon("w-var")).toContain("variable-icon");
         expect(icon("w-cond")).toContain("condition-icon");
         expect(icon("w-group")).toContain("grouping-icon");
         expect(icon("w-date")).toContain("date-range-icon");
         expect(icon("w-mat")).toContain("materialized-worksheet-icon");
         expect(icon("w-plain")).toContain("worksheet-icon");
      });
   });

   describe("Move with the real dialog (G6)", () => {
      /** The real Portal dialog, built as Angular builds it; the strategy fills its inputs. */
      function realDialog() {
         const dialog = TestBed.runInInjectionContext(() => new MoveAssetDialogComponent(
            inject(HttpClient), inject(NgbModal), inject(MoveAssetDialogDataConfig)));
         vi.spyOn(ComponentTool, "showDialog").mockImplementation(
            (_modal: any, cls: any, onOk: any) => {
               expect(cls).toBe(MoveAssetDialogComponent);
               dialog.onCommit.subscribe((result: any) => onOk(result));
               return <any> dialog;
            });
         return dialog;
      }

      const rowInfo = (name: string) => component.rows.find(r => r.info.name === name).info;

      function checkDuplicate() {
         const request = http.expectOne(r => r.url.endsWith("api/data/move/checkDuplicate"));
         return { request, body: <any> request.request.body, params: request.request.params };
      }

      it("should post the worksheet's whole listing item to the duplicate check", () => {
         create();
         const dialog = realDialog();

         component.moveInfos([rowInfo("ws-var")]);
         dialog.ngOnInit();
         dialog.folderPath = "Examples";
         dialog.folderScope = 1;
         dialog.ok();

         const { body, params } = checkDuplicate();
         expect(params.get("assetScope")).toBe("1");
         expect(params.get("targetScope")).toBe("1");
         expect(body.path).toBe("Examples");
         expect(body.items.length).toBe(1);
         expect(body.items[0]).toMatchObject({
            name: "ws-var", path: "ws-var", type: AssetType.WORKSHEET, scope: 1,
            id: "1^2^__NULL__^ws-var^host-org", canMaterialize: false, hasSubFolder: 0,
            workSheetType: AssetConstants.VARIABLE_ASSET });
      });

      it("should post a folder's listing item and move it after the check says no duplicate", () => {
         create();
         const dialog = realDialog();

         component.moveInfos([rowInfo("Examples")]);
         dialog.ngOnInit();
         expect(dialog.isFolder).toBe(true);
         dialog.folderPath = "Other";
         dialog.folderScope = 1;
         dialog.ok();

         const { request, body } = checkDuplicate();
         expect(body.items[0]).toMatchObject({ name: "Examples", type: AssetType.FOLDER,
            id: "1^1^__NULL__^Examples^host-org", canMaterialize: false, workSheetType: 0 });
         request.flush(false);

         const move = http.expectOne(r => r.url.endsWith("composer/asset-tree/change-asset"));
         expect((<any> move.request.body).parent.path).toBe("Other");
         expect((<any> move.request.body).entries.map((e: any) => e.path)).toEqual(["Examples"]);
         move.flush(null);
         http.expectOne(BROWSER_ROOT).flush(listing());
      });

      it("should post every selected item of a bulk move", () => {
         create();
         const dialog = realDialog();

         component.moveInfos([rowInfo("ws-plain"), rowInfo("Examples"), rowInfo("ws-var")]);
         dialog.ngOnInit();
         expect(dialog.multi).toBe(true);
         expect(dialog.originalPaths).toEqual(["ws-plain", "Examples", "ws-var"]);
         dialog.folderPath = "Other";
         dialog.folderScope = 1;
         dialog.ok();

         const { body } = checkDuplicate();
         expect(body.items.map((i: any) => i.name)).toEqual(["ws-plain", "Examples", "ws-var"]);
         expect(body.items.every((i: any) => !!i.id && i.canMaterialize === false &&
            i.workSheetType !== undefined)).toBe(true);
      });

      it("should post the user scope and the root path for a move into the Private folder", () => {
         create();
         const dialog = realDialog();

         component.moveInfos([rowInfo("ws-plain")]);
         dialog.ngOnInit();
         dialog.folderPath = "/";
         dialog.folderScope = 4;
         dialog.ok();

         const { request, body, params } = checkDuplicate();
         expect(params.get("assetScope")).toBe("1");
         expect(params.get("targetScope")).toBe("4");
         expect(body.path).toBe("/");
         expect(body.items[0].id).toBe("1^2^__NULL__^ws-plain^host-org");
         request.flush(false);
         http.expectOne(r => r.url.endsWith("api/portal/get-current-user"))
            .flush({ name: { name: "admin", orgID: "host-org" } });
         const move = http.expectOne(r => r.url.endsWith("composer/asset-tree/change-asset"));
         expect((<any> move.request.body).parent.scope).toBe(4);
         move.flush(null);
         http.expectOne(BROWSER_ROOT).flush(listing());
      });
   });

   describe("search request (J12)", () => {
      it("should search the Private folder with the user scope and the path inside it", () => {
         vi.useFakeTimers();
         create(1500);
         component.go({ path: "User Worksheet/sub" });
         http.expectOne(r => r.url.includes("api/portal/data/browser/User"))
            .flush(listing({ root: false, folders: [], files: [], currentFolder: [
               item("", { path: "/", scope: 4, type: AssetType.FOLDER }),
               item("sub", { path: "sub", scope: 4, type: AssetType.FOLDER })] }));
         component.onSearchInput("q");
         vi.advanceTimersByTime(400);

         const request = http.expectOne(r => r.method === "POST" && r.url.endsWith("api/data/search/datasets"));
         expect(request.request.body).toEqual({ query: "q", path: "sub", scope: 4 });
         request.flush({ assets: [], assetNames: [] });
      });
   });
});
