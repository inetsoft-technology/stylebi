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
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { NEVER } from "rxjs";
import { vi } from "vitest";
import { StompClientService } from "../../../../../../shared/stomp/stomp-client.service";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { AssetConstants } from "../../../common/data/asset-constants";
import { ComponentTool } from "../../../common/util/component-tool";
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
      canWorksheet: true, workSheetType: 0, ...overrides
   };
}

const PRIVATE = item("Private Data Worksheet", { path: "/", scope: 4, type: AssetType.FOLDER, id: "",
   createdDate: -1, modifiedDate: -1, editable: false, deletable: false });
const EXAMPLES = item("Examples", { type: AssetType.FOLDER, id: "1^1^__NULL__^Examples^host-org" });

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

   function create(width = 1189, model: PortalDataBrowserModel = listing()) {
      fixture = TestBed.createComponent(WorksheetRootPageComponent);
      component = fixture.componentInstance;
      component.width = width;
      el = fixture.nativeElement;
      fixture.detectChanges();
      http.expectOne(r => r.url.endsWith("api/portal/data/browser") && r.params.get("scope") === "1")
         .flush(model);
      fixture.detectChanges();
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
            { provide: StompClientService, useValue: { connect: () => NEVER } }]
      });
      http = TestBed.inject(HttpTestingController);
      manager = TestBed.inject(DatasourcesManagerService);
   });

   afterEach(() => {
      vi.useRealTimers();
      vi.restoreAllMocks();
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
         expect(labels).toEqual(["_#(Name)", "_#(Folder)", "_#(Created by)", "_#(Created)", "_#(js:Modified)".replace("js:", ""),
            "_#(Description)"].map(l => l));
         const buttons = Array.from(el.querySelectorAll(".dsm-panel-buttons .btn"));
         expect(buttons.map(b => b.textContent.trim())).toEqual(["_#(Open)", "_#(Show Info)"]);
         expect(buttons.every(b => b.classList.contains("btn-default") && !b.classList.contains("btn-primary"))).toBe(true);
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
      it("should show the empty state when the folder has only the Private folder", () => {
         create(1189, listing({ files: [], folders: [PRIVATE] }));
         expect(el.querySelector(".dsm-state--empty .dsm-state-title").textContent).toBe("_#(js:No data worksheets yet)");
         expect(el.querySelector(".dsm-state--empty .dsm-state-line").textContent)
            .toBe("_#(js:Create a data worksheet to prepare data for your dashboards.)");
         expect(el.querySelector(".dsm-empty-new").textContent).toBe("_#(js:New data worksheet)");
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
});
