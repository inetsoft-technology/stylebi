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
 * Bug #84831 step 3 review I1: the dashboard strategy's actions against the asset_tree listing as
 * the server sends it (AssetEntry serializer: scope, type, user, path, alias, properties,
 * organization, identifier, folder, created/modified fields): rename and delete of a dashboard
 * and of a folder, the open-tab refusal, the server's refusal text in the message line, delete
 * reported only after the answer (single and bulk), the change feed, the release of the
 * connection, and the Move the page does not offer.
 */
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { NEVER, of } from "rxjs";
import { vi } from "vitest";
import { StompClientService } from "../../../../../../shared/stomp/stomp-client.service";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { ComponentTool } from "../../../common/util/component-tool";
import { ComposerTabModel } from "../composer-tab-model";
import { DashboardRootPageComponent } from "./dashboard-root-page.component";
import { DashboardStrategy } from "./dashboard-strategy";

const RAW = 1705446452789;

function entry(path: string, overrides: any = {}): any {
   const type = overrides.type ?? AssetType.REPOSITORY_FOLDER;
   const folder = type === AssetType.REPOSITORY_FOLDER;
   const scope = overrides.scope ?? 1;
   const user = scope === 4 ? "anonymous~;~host-org" : null;
   return {
      scope, type, user, path, alias: null, properties: {}, organization: "host-org", folder,
      identifier: scope + "^" + (folder ? 4097 : 128) + "^" + (user ?? "__NULL__") + "^" + path + "^host-org",
      createdUsername: "Admin User", createdDate: RAW, modifiedUsername: "Admin User",
      modifiedDate: RAW, ...overrides
   };
}

const node = (label: string, data: any) => ({ label, data, leaf: !data.folder, expanded: false, children: [] });
const FOLDER = node("Examples", entry("Examples"));
const DB1 = node("db1", entry("db1", { type: AssetType.VIEWSHEET }));
const DB2 = node("db2", entry("db2", { type: AssetType.VIEWSHEET }));
const answer = (...children: any[]) => ({ treeNodeModel: { label: "root", children } });

describe("DashboardStrategy actions", () => {
   let fixture: ComponentFixture<DashboardRootPageComponent>;
   let component: DashboardRootPageComponent;
   let http: HttpTestingController;
   let el: HTMLElement;
   let stompConnect: any;

   const isTree = (r: any) => r.method === "POST" && r.url.endsWith("api/composer/asset_tree");
   const REMOVE = (r: any) => r.url.endsWith("composer/asset-tree/remove-asset");
   const RENAME = (r: any) => r.url.endsWith("composer/asset-tree/rename-asset");

   function create(children: any[] = [FOLDER, DB1, DB2]) {
      fixture = TestBed.createComponent(DashboardRootPageComponent);
      component = fixture.componentInstance;
      component.width = 1189;
      el = fixture.nativeElement;
      fixture.detectChanges();
      http.expectOne(isTree).flush(answer(...children));
      fixture.detectChanges();
      document.body.appendChild(el);
   }

   const rows = () => Array.from(el.querySelectorAll<HTMLElement>(".dsm-body [role=row]"));
   const rowOf = (name: string) =>
      rows().find(r => r.querySelector(".dsm-name-text")?.textContent.trim() === name);
   const selectedNames = () => Array.from(el.querySelectorAll<HTMLElement>(".dsm-row--selected"))
      .map(r => r.querySelector(".dsm-name-text").textContent.trim());

   function click(target: Element, init: MouseEventInit = {}): void {
      target.dispatchEvent(new MouseEvent("click", { bubbles: true, cancelable: true, ...init }));
      fixture.detectChanges();
   }

   function menuItem(name: string, id: string): HTMLElement {
      click(rowOf(name).querySelector(".dsm-row-menu"));
      return Array.from(el.querySelectorAll<HTMLElement>(".dsm-menu [role=menuitem]"))
         .find(i => i.getAttribute("data-item") === id);
   }

   const tabOf = (id: string, type = "viewsheet") =>
      new ComposerTabModel(<any> type, <any> { id });

   function pickName(name: string) {
      vi.spyOn(ComponentTool, "showDialog").mockImplementation((_m: any, _c: any, onOk: any) => {
         onOk(name);
         return <any> {};
      });
   }

   async function sent(match: (r: any) => boolean) {
      return vi.waitFor(() => {
         const open = http.match(match);
         expect(open.length).toBe(1);
         return open[0];
      });
   }

   beforeEach(() => {
      stompConnect = vi.fn().mockReturnValue(NEVER);
      TestBed.configureTestingModule({
         providers: [provideHttpClient(), provideHttpClientTesting(),
            { provide: StompClientService, useValue: { connect: (...a: any[]) => stompConnect(...a) } }]
      });
      http = TestBed.inject(HttpTestingController);
   });

   afterEach(() => {
      vi.useRealTimers();
      vi.restoreAllMocks();
      el?.remove();
   });

   describe("rename", () => {
      it("should send the listing's own entry of a dashboard, then reload and select the new name", () => {
         create();
         pickName("renamed");
         menuItem("db1", "rename").click();
         const request = http.expectOne(RENAME);
         const body: any = request.request.body;
         expect(body.newName).toBe("renamed");
         expect(body.entry.type).toBe(AssetType.VIEWSHEET);
         expect(body.entry.folder).toBe(false);
         expect(body.entry.identifier).toBe("1^128^__NULL__^db1^host-org");
         request.flush(null);
         http.expectOne(isTree).flush(answer(FOLDER, node("renamed",
            entry("renamed", { type: AssetType.VIEWSHEET })), DB2));
         fixture.detectChanges();
         expect(selectedNames()).toEqual(["renamed"]);
      });

      it("should send a folder as REPOSITORY_FOLDER with the folder flag", () => {
         create();
         pickName("Samples");
         menuItem("Examples", "rename").click();
         const request = http.expectOne(RENAME);
         const body: any = request.request.body;
         expect(body.entry.type).toBe(AssetType.REPOSITORY_FOLDER);
         expect(body.entry.folder).toBe(true);
         expect(body.entry.identifier).toBe("1^4097^__NULL__^Examples^host-org");
         request.flush(null);
         http.expectOne(isTree).flush(answer(node("Samples", entry("Samples")), DB1, DB2));
      });

      it("should refuse an open dashboard in the message line and send nothing", () => {
         create();
         component.openTabs = [tabOf("1^128^__NULL__^db1^host-org")];
         pickName("renamed");
         menuItem("db1", "rename").click();
         fixture.detectChanges();
         expect(el.querySelector(".dsm-message").textContent).toBe("_#(js:common.tree.renameForbidden)");
         http.expectNone(RENAME);
      });

      it("should refuse a folder that has an open dashboard inside, but not one with an open worksheet of that name", () => {
         create();
         component.openTabs = [tabOf("1^128^__NULL__^Examples/db9^host-org")];
         pickName("Samples");
         menuItem("Examples", "rename").click();
         fixture.detectChanges();
         expect(el.querySelector(".dsm-message").textContent).toBe("_#(js:common.tree.renameForbidden)");
         http.expectNone(RENAME);

         component.openTabs = [tabOf("1^2^__NULL__^Examples/ws1^host-org", "worksheet")];
         menuItem("Examples", "rename").click();
         http.expectOne(RENAME).flush(null);
         http.expectOne(isTree).flush(answer(FOLDER, DB1, DB2));
      });

      it("should show the server's refusal in the message line and not reload", () => {
         create();
         pickName("renamed");
         menuItem("db1", "rename").click();
         http.expectOne(RENAME).flush({ type: "ERROR", message: "Name already used" });
         fixture.detectChanges();
         expect(el.querySelector(".dsm-message").textContent).toBe("Name already used");
         http.expectNone(isTree);
      });
   });

   describe("delete", () => {
      const confirm = (...answers: string[]) => {
         const dialog = vi.spyOn(ComponentTool, "showMessageDialog");
         answers.forEach(a => dialog.mockResolvedValueOnce(<any> a));
         return dialog;
      };

      it("should close the dashboard's tab, send its entry, and reload only after the answer", async () => {
         create();
         const closed: ComposerTabModel[] = [];
         component.openTabs = [tabOf("1^128^__NULL__^db1^host-org"), tabOf("1^128^__NULL__^db2^host-org")];
         component.tabClose.subscribe(t => closed.push(t));
         const dialog = confirm("ok");
         menuItem("db1", "delete").click();
         const request = await sent(REMOVE);
         expect(dialog.mock.calls[0][2]).toBe("_#(js:common.tree.deleteSelected)");
         expect(closed).toEqual([component.openTabs[0]]);
         expect((<any> request.request.body).entry.type).toBe(AssetType.VIEWSHEET);
         expect((<any> request.request.body).entry.identifier).toBe("1^128^__NULL__^db1^host-org");
         // nothing is reported before the server answers
         http.expectNone(isTree);
         request.flush(null);
         http.expectOne(isTree).flush(answer(FOLDER, DB2));
         fixture.detectChanges();
         expect(rowOf("db1")).toBeUndefined();
      });

      it("should ask the folder text for a folder and send it as a folder", async () => {
         create();
         const dialog = confirm("ok");
         menuItem("Examples", "delete").click();
         const request = await sent(REMOVE);
         expect(dialog.mock.calls[0][2]).toBe("_#(js:common.tree.removeFolder)");
         expect((<any> request.request.body).entry.type).toBe(AssetType.REPOSITORY_FOLDER);
         expect((<any> request.request.body).entry.folder).toBe(true);
         request.flush(null);
         http.expectOne(isTree).flush(answer(DB1, DB2));
      });

      it("should not touch an open worksheet when a dashboard folder is deleted", async () => {
         create();
         const closed: ComposerTabModel[] = [];
         component.openTabs = [tabOf("1^2^__NULL__^Examples/ws1^host-org", "worksheet"),
            tabOf("1^128^__NULL__^Examples/db9^host-org")];
         component.tabClose.subscribe(t => closed.push(t));
         confirm("ok");
         menuItem("Examples", "delete").click();
         (await sent(REMOVE)).flush(null);
         http.expectOne(isTree).flush(answer(DB1, DB2));
         expect(closed).toEqual([component.openTabs[1]]);
      });

      it("should delete a bulk selection with one request each and reload once after the last answer", async () => {
         create();
         click(rowOf("db1"));
         click(rowOf("db2"), { ctrlKey: true });
         confirm("ok");
         click(el.querySelector(".dsm-bulk-delete"));
         const requests = await vi.waitFor(() => {
            const open = http.match(REMOVE);
            expect(open.length).toBe(2);
            return open;
         });
         requests[0].flush(null);
         http.expectNone(isTree);
         requests[1].flush(null);
         http.expectOne(isTree).flush(answer(FOLDER));
         fixture.detectChanges();
         expect(rowOf("db1")).toBeUndefined();
         expect(rowOf("db2")).toBeUndefined();
      });

      it("should keep the selection, show the server's text and not reload when the server refuses", async () => {
         create();
         click(rowOf("db1"));
         confirm("ok");
         menuItem("db1", "delete").click();
         (await sent(REMOVE)).flush({ type: "ERROR", message: "Used by a schedule" });
         fixture.detectChanges();
         expect(el.querySelector(".dsm-message").textContent).toBe("Used by a schedule");
         expect(selectedNames()).toEqual(["db1"]);
         http.expectNone(isTree);
      });

      it("should send nothing on Cancel", async () => {
         create();
         const dialog = confirm("cancel");
         menuItem("db1", "delete").click();
         await vi.waitFor(() => expect(dialog).toHaveBeenCalled());
         http.expectNone(REMOVE);
      });
   });

   describe("the change feed and the connection", () => {
      it("should reload when an asset changes anywhere", () => {
         vi.useFakeTimers();
         const conn = { subscribe: vi.fn(), disconnect: vi.fn() };
         stompConnect.mockReturnValue(of(conn));
         create();
         const handler = conn.subscribe.mock.calls.find(c => c[0] === "/user/asset-changed")[1];
         handler({ frame: { body: JSON.stringify({}) } });
         vi.advanceTimersByTime(600);
         http.expectOne(isTree).flush(answer(FOLDER, node("db-new", entry("db-new",
            { type: AssetType.VIEWSHEET }))));
         fixture.detectChanges();
         expect(rowOf("db-new")).toBeDefined();
      });

      it("should release the connection and the subscription when the page is destroyed", () => {
         const conn = { subscribe: vi.fn(), disconnect: vi.fn() };
         stompConnect.mockReturnValue(of(conn));
         create();
         expect(stompConnect).toHaveBeenCalledTimes(1);
         const strategy = fixture.debugElement.injector.get(DashboardStrategy);
         let reloads = 0;
         strategy.editorSaved.subscribe({ next: () => reloads++ });
         fixture.destroy();
         expect(conn.disconnect).toHaveBeenCalledTimes(1);
         expect(reloads).toBe(0);
      });
   });

   describe("move", () => {
      it("should not offer Move anywhere on the page, and do nothing if asked", () => {
         create();
         expect(component.canMove).toBe(false);
         click(rowOf("db1"));
         click(rowOf("db2"), { ctrlKey: true });
         expect(el.querySelector(".dsm-bulk-move")).toBeNull();
         click(rowOf("Examples").querySelector(".dsm-row-menu"));
         expect(Array.from(el.querySelectorAll(".dsm-menu [role=menuitem]"))
            .some(i => i.getAttribute("data-item") === "move")).toBe(false);
         const strategy = fixture.debugElement.injector.get(DashboardStrategy);
         const done = vi.fn();
         strategy.move([], "", done, done);
         strategy.moveInto([], "", done);
         expect(done).not.toHaveBeenCalled();
         http.expectNone(r => r.url.includes("change-asset"));
      });
   });
});
