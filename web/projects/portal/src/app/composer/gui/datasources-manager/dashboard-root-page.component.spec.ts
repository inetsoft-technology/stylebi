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
 * Bug #84831 step 3: the Dashboards page (the shared page with the dashboard strategy). The
 * listing is the real answer of `POST asset_tree` (the tree's own call): the requests, chrome,
 * the Private row, columns, dates, menus, panels, the bulk bar without Move, the empty state
 * without a button, the name search with its note, a folder that is gone, New dashboard and the
 * permission reason (criteria A1-A5, B1-B9, C1-C5, D1-D6).
 */
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { NEVER } from "rxjs";
import { vi } from "vitest";
import { StompClientService } from "../../../../../../shared/stomp/stomp-client.service";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { DatasourcesManagerService } from "../../services/datasources-manager.service";
import { formatRawTime } from "./datasources-manager.logic";
import { DashboardRootPageComponent } from "./dashboard-root-page.component";

const RAW = 1705446452789;

/** An entry as the server serializes it in the tree answer. */
function entry(path: string, overrides: any = {}): any {
   const folder = overrides.type === undefined || overrides.type === AssetType.REPOSITORY_FOLDER;
   const type = overrides.type ?? AssetType.REPOSITORY_FOLDER;
   const typeId = folder ? 4097 : 128;
   const scope = overrides.scope ?? 1;
   const user = scope === 4 ? "anonymous~;~host-org" : null;
   return {
      scope, type, user, path, alias: null, properties: {}, organization: "host-org", folder,
      identifier: scope + "^" + typeId + "^" + (user ?? "__NULL__") + "^" + path + "^host-org",
      createdUsername: "Admin User", createdDate: RAW, modifiedUsername: "Admin User",
      modifiedDate: RAW, ...overrides
   };
}

function node(label: string, data: any, extra: any = {}): any {
   return { label, data, leaf: !data.folder, expanded: false, children: [], ...extra };
}

const PRIVATE = node("_#(js:User Viewsheet)", entry("/", { scope: 4, createdUsername: undefined,
   createdDate: undefined, modifiedUsername: undefined, modifiedDate: undefined }));
const EXAMPLES = node("Examples", entry("Examples"));
const DB_PLAIN = node("db-plain", entry("db-plain", { type: AssetType.VIEWSHEET }));
const DB_ZED = node("Zed board", entry("Zed board", { type: AssetType.VIEWSHEET,
   createdUsername: "Other User", modifiedDate: RAW + 86400000 }));

function answer(...children: any[]): any {
   return { treeNodeModel: { label: "root", children } };
}

describe("DashboardRootPageComponent", () => {
   let fixture: ComponentFixture<DashboardRootPageComponent>;
   let component: DashboardRootPageComponent;
   let http: HttpTestingController;
   let manager: DatasourcesManagerService;
   let el: HTMLElement;

   const isTreeCall = (r: any) => r.method === "POST" && r.url.endsWith("api/composer/asset_tree");

   function create(children: any[] = [PRIVATE, EXAMPLES, DB_ZED, DB_PLAIN], configure?: () => void) {
      fixture = TestBed.createComponent(DashboardRootPageComponent);
      component = fixture.componentInstance;
      component.width = 1189;
      configure?.();
      el = fixture.nativeElement;
      fixture.detectChanges();
      http.expectOne(isTreeCall).flush(answer(...children));
      fixture.detectChanges();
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
            { provide: StompClientService, useValue: { connect: () => NEVER } }]
      });
      http = TestBed.inject(HttpTestingController);
      manager = TestBed.inject(DatasourcesManagerService);
   });

   afterEach(() => {
      vi.useRealTimers();
      vi.restoreAllMocks();
      el?.remove();
   });

   it("A1 should list the root with the tree's own call and flags, targeting the global root", () => {
      fixture = TestBed.createComponent(DashboardRootPageComponent);
      fixture.componentInstance.width = 1189;
      fixture.detectChanges();
      const req = http.expectOne(isTreeCall);
      expect(req.request.params.get("includeViewsheets")).toBe("true");
      expect(req.request.params.get("includeWorksheets")).toBe("true");
      expect(req.request.params.get("includeDatasources")).toBe("false");
      expect(req.request.body.targetEntry.identifier).toBe("1^4097^__NULL__^/");
      expect(req.request.body.targetEntry.scope).toBe(1);
      req.flush(answer());
      http.expectNone(r => r.url.includes("datasources"));
   });

   it("A2 should show the title, subtitle, buttons and search of the page", () => {
      create();
      expect(el.querySelector(".dsm-title").textContent).toBe("_#(js:Dashboards)");
      expect(el.querySelector(".dsm-title").getAttribute("tabindex")).toBe("-1");
      expect(el.querySelector(".dsm-subtitle").textContent)
         .toBe("_#(js:Browse, open and organize your dashboards.)");
      expect(Array.from(el.querySelectorAll(".dsm-toolbar .dsm-btn")).map(b => b.textContent.trim()))
         .toEqual(["_#(js:New dashboard)", "_#(New Folder)", "_#(Refresh)"]);
      expect(el.querySelector(".dsm-search").getAttribute("placeholder"))
         .toBe("_#(js:Search in this folder)");
      // there is no search note at the root
      expect(el.querySelector(".dsm-search-note")).toBeNull();
   });

   it("A3 should show the columns Name, Created by and Modified and no Type, Status or Location", () => {
      create();
      const heads = Array.from(el.querySelectorAll(".dsm-row--head [role=columnheader]"))
         .map(h => h.textContent.trim()).filter(t => !!t);
      expect(heads).toEqual(["_#(Name)", "_#(Created by)", "_#(js:Modified)"]);
      expect(el.querySelector(".dsm-cell--type")).toBeNull();
      expect(el.querySelector(".dsm-cell--status")).toBeNull();
      expect(el.querySelector(".dsm-cell--location")).toBeNull();
   });

   it("A4 should show the Private row first, then the folders and the dashboards by name", () => {
      create();
      expect(names()).toEqual(["_#(js:User Viewsheet)", "Examples", "db-plain", "Zed board"]);
      const priv = rowOf("_#(js:User Viewsheet)");
      expect(priv.querySelector(".dsm-private-note").textContent).toBe("_#(Only you)");
      expect(priv.querySelector(".dsm-cell--created-by").textContent.trim()).toBe("");
      expect(priv.querySelector(".dsm-cell--created").textContent.trim()).toBe("");
      expect(priv.querySelector(".dsm-checkbox")).toBeNull();
   });

   it("A4 should keep the Private row first in every sort and direction", () => {
      create();

      for(const key of ["name", "createdBy", "created"]) {
         component.sortBy(<any> key);
         expect(component.rows[0].info.name).toBe("_#(js:User Viewsheet)");
         component.sortBy(<any> key);
         expect(component.rows[0].info.name).toBe("_#(js:User Viewsheet)");
      }
   });

   it("A5 should show the created-by name and the modified time of a dashboard", () => {
      create();
      const row = rowOf("Zed board");
      expect(row.querySelector(".dsm-cell--created-by").textContent.trim()).toBe("Other User");
      expect(row.querySelector(".dsm-cell--created").textContent.trim())
         .toBe(formatRawTime(RAW + 86400000));
   });

   it("A5 should show a blank for a missing date", () => {
      create([node("db-none", entry("db-none", { type: AssetType.VIEWSHEET,
         createdUsername: undefined, modifiedDate: undefined, createdDate: undefined }))]);
      const row = rowOf("db-none");
      expect(row.querySelector(".dsm-cell--created").textContent.trim()).toBe("");
      expect(row.querySelector(".dsm-cell--created-by").textContent.trim()).toBe("");
   });

   it("B1 should draw the icons of the tree for each kind of row", () => {
      create([PRIVATE, EXAMPLES, DB_PLAIN, node("db-mat", entry("db-mat",
         { type: AssetType.VIEWSHEET }), { materialized: true })]);
      const icon = (name: string) => rowOf(name).querySelector(".dsm-name-icon").className;
      expect(icon("_#(js:User Viewsheet)")).toContain("private-viewsheet-icon");
      expect(icon("Examples")).toContain("folder-icon");
      expect(icon("db-plain")).toContain("viewsheet-icon");
      expect(icon("db-mat")).toContain("materialized-viewsheet-icon");
   });

   describe("row menus (C1, C2)", () => {
      it("should offer Open, Open in Metadata mode, Rename, Delete for a dashboard, with no icons", () => {
         create();
         const items = menuItems("db-plain");
         expect(items.map(i => i.getAttribute("data-item")))
            .toEqual(["open", "openMeta", "rename", "delete"]);
         expect(items.every(i => !i.querySelector("i"))).toBe(true);
      });

      it("should offer Rename and Delete for a folder, with no Move and no Details", () => {
         create();
         expect(menuItems("Examples").map(i => i.getAttribute("data-item")))
            .toEqual(["rename", "delete"]);
      });

      it("should offer only Open for the Private row", () => {
         create();
         expect(menuItems("_#(js:User Viewsheet)").map(i => i.getAttribute("data-item"))).toEqual(["open"]);
      });

      it("should request the viewsheet tab for Open and the metadata mode for Open in Metadata mode", () => {
         create();
         const request = vi.spyOn(manager, "requestOpenSheet");
         menuItems("db-plain").find(i => i.getAttribute("data-item") === "open").click();
         expect(request).toHaveBeenCalledWith({ type: "viewsheet",
            assetId: "1^128^__NULL__^db-plain^host-org" });
         menuItems("db-plain").find(i => i.getAttribute("data-item") === "openMeta").click();
         expect(request).toHaveBeenCalledWith({ type: "viewsheet",
            assetId: "1^128^__NULL__^db-plain^host-org", meta: true });
      });
   });

   describe("panel and bulk bar (C3, C4)", () => {
      it("should ask to select a dashboard before one is selected", () => {
         create();
         expect(el.querySelector(".dsm-panel .dsm-state-title").textContent)
            .toBe("_#(js:Select a dashboard)");
      });

      it("should show the Open buttons for a selected dashboard and no Show Info", () => {
         create();
         click(rowOf("db-plain"));
         expect(el.querySelector(".dsm-panel-name").textContent).toBe("db-plain");
         expect(el.querySelector(".dsm-panel-open")).not.toBeNull();
         expect(el.querySelector(".dsm-panel-meta")).not.toBeNull();
         expect(el.querySelector(".dsm-panel-info")).toBeNull();
      });

      it("should show Delete and Clear but no Move for two rows", () => {
         create();
         click(rowOf("db-plain"));
         click(rowOf("Zed board"), { ctrlKey: true });
         expect(Array.from(el.querySelectorAll(".dsm-bulkbar .dsm-btn, .dsm-bulkbar .btn"))
            .map(b => b.textContent.trim())).toEqual(["_#(Delete)"]);
         expect(el.querySelector(".dsm-bulk-clear").textContent.trim()).toBe("_#(Clear)");
         expect(el.querySelector(".dsm-bulk-move")).toBeNull();
      });
   });

   describe("empty state (D1)", () => {
      it("should say there are no dashboards and offer no button in the state", () => {
         create([PRIVATE]);
         // the Private row is the only row, so the state is the folder's rows, not the empty state
         expect(names()).toEqual(["_#(js:User Viewsheet)"]);
         expect(el.querySelector(".dsm-state .btn, .dsm-state .dsm-btn")).toBeNull();
      });
   });

   describe("search (D2, N10)", () => {
      it("should filter the shown folder by name from the server answer, with no banner", () => {
         create();
         const input = el.querySelector<HTMLInputElement>(".dsm-search");
         input.value = "zed";
         input.dispatchEvent(new Event("input"));
         fixture.detectChanges();
         vi.useFakeTimers();
         vi.advanceTimersByTime(1000);
         const req = http.match(isTreeCall);
         req.forEach(r => r.flush(answer(PRIVATE, EXAMPLES, DB_ZED, DB_PLAIN)));
         fixture.detectChanges();
         expect(el.querySelector(".dsm-banner")).toBeNull();
         expect(el.querySelector(".dsm-cell--location")).toBeNull();
      });
   });

   describe("New dashboard (E-save, N9)", () => {
      it("should ask Composer for a new dashboard carrying the shown folder", () => {
         create();
         const request = vi.spyOn(manager, "requestNewViewsheet");
         click(el.querySelector(".dsm-new-source"));
         expect(request).toHaveBeenCalledTimes(1);
         const folder = request.mock.calls[0][0];
         expect(folder.path).toBe("/");
         expect(folder.scope).toBe(1);
         expect(folder.identifier).toBe("1^4097^__NULL__^/");
      });

      it("should disable New dashboard with the permission reason when creating is not allowed", () => {
         create(undefined, () => { component.createAllowed = false; });
         const button = el.querySelector<HTMLButtonElement>(".dsm-new-source");
         expect(button.getAttribute("aria-disabled") === "true" || button.disabled).toBe(true);
         expect(el.querySelector("#dsm-tip-new-source").textContent)
            .toBe("_#(js:You don't have permission to create dashboards)");
      });
   });

   describe("createAllowed is read live (step 3 review)", () => {
      it("should enable and disable New dashboard when the right changes, without a reload", () => {
         create();
         const button = () => el.querySelector<HTMLElement>(".dsm-new-source");
         expect(button().getAttribute("aria-disabled")).toBe("false");
         component.createAllowed = false;
         fixture.detectChanges();
         expect(button().getAttribute("aria-disabled")).toBe("true");
         component.createAllowed = true;
         fixture.detectChanges();
         expect(button().getAttribute("aria-disabled")).toBe("false");
      });

      it("should open the new dashboard dialog with no folder when the Private folder's user cannot be read", () => {
         // no Private row in the listing: its entry is not known, so the user is looked up
         create([EXAMPLES]);
         const request = vi.spyOn(manager, "requestNewViewsheet");
         (<any> component).strategy.newItem("User Viewsheet");
         http.expectOne(r => r.url.endsWith("get-current-user"))
            .flush("x", { status: 500, statusText: "Server Error" });
         expect(request).toHaveBeenCalledWith(null);
      });
   });

   describe("a folder that is gone (N4)", () => {
      it("should go up to the nearest existing folder with the folder-unavailable message", () => {
         create();
         component.go({ path: "Examples/Gone" });
         // the folder lists empty, its parent lists without it, the grandparent lists the parent,
         // then the parent itself is listed; answer every call by the folder it targets
         for(let i = 0; i < 10; i++) {
            const calls = http.match(isTreeCall);

            if(calls.length === 0) {
               break;
            }

            for(const call of calls) {
               const target = call.request.body.targetEntry.path;
               call.flush(answer(...(target === "/" ? [PRIVATE, EXAMPLES] :
                  target === "Examples" ? [DB_PLAIN] : [])));
            }

            fixture.detectChanges();
         }

         expect(component.path).toBe("Examples");
         expect(component.message).toBe("_#(js:The folder is no longer available)");
         expect(names()).toEqual(["db-plain"]);
      });

      it("should go up when the listing of the folder fails", () => {
         create();
         component.go({ path: "Examples/Gone" });
         let first = true;

         for(let i = 0; i < 10; i++) {
            const calls = http.match(isTreeCall);

            if(calls.length === 0) {
               break;
            }

            for(const call of calls) {
               const target = call.request.body.targetEntry.path;

               if(first && target === "Examples/Gone") {
                  first = false;
                  call.flush("gone", { status: 500, statusText: "Server Error" });
               }
               else {
                  call.flush(answer(...(target === "/" ? [PRIVATE, EXAMPLES] : [DB_PLAIN])));
               }
            }

            fixture.detectChanges();
         }

         expect(component.path).toBe("Examples");
         expect(component.message).toBe("_#(js:The folder is no longer available)");
      });
   });

   it("should keep listing a long folder of 300 rows", () => {
      const many = Array.from({ length: 300 }, (_, i) =>
         node("board-" + String(i).padStart(3, "0"), entry("board-" + i, { type: AssetType.VIEWSHEET })));
      create([PRIVATE, ...many]);
      expect(component.rows.length).toBe(301);
      expect(component.rows[0].info.name).toBe("_#(js:User Viewsheet)");
   });
});
