/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
 * AnalyzeMVDialog - modern look (Bug #84403). TestBed, no network: HttpTestingController.
 * Expected values come from the criteria of the issue (the id is in each test name). In a unit
 * test the localization markers stay in the text, so a text is compared with its marker.
 */
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Subject } from "rxjs";
import { RepositoryEntryType } from "../../../../../../shared/data/repository-entry-type.enum";
import { RepositoryClientService } from "../../../common/repository-client/repository-client.service";
import { ComponentTool } from "../../../common/util/component-tool";
import { RepositoryTreeService } from "../../../widget/repository-tree/repository-tree.service";
import { AnalyzeMVDialog } from "./analyze-mv-dialog.component";

const T = (text: string) => `_#(js:${text})`;
const K = (text: string) => `_#(${text})`;

const NODE = { path: "Examples/Census", identifier: "1^128^__NULL__^Examples/Census", type: RepositoryEntryType.VIEWSHEET };
const MV_ONE = { name: "mv1", sheets: "Examples/Census", table: "Census Data/Data", users: "",
                 exists: true, hasData: true, lastModifiedTimestamp: 0, cycle: "" };
const MV_TWO = { name: "mv2", sheets: "Examples/Census", table: "Census Data/ASSOC", users: "",
                 exists: true, hasData: false, lastModifiedTimestamp: 0, cycle: "" };

describe("AnalyzeMVDialog - modern look (#84403)", () => {
   let fixture: ComponentFixture<AnalyzeMVDialog>;
   let comp: AnalyzeMVDialog;
   let http: HttpTestingController;
   let modalService: { open: ReturnType<typeof vi.fn> };
   let cancelled: ReturnType<typeof vi.fn>;
   let host: HTMLElement;

   async function settle() {
      fixture.detectChanges();
      await new Promise(resolve => setTimeout(resolve));
      fixture.detectChanges();
   }

   async function open(modern: boolean, mvs: any[] = [MV_ONE, MV_TWO]) {
      document.body.classList.toggle("viz-shell", modern);
      document.body.classList.toggle("viz-classic", !modern);
      modalService = { open: vi.fn() };
      TestBed.configureTestingModule({
         imports: [AnalyzeMVDialog],
         providers: [
            provideHttpClient(),
            provideHttpClientTesting(),
            { provide: RepositoryTreeService, useValue: {} },
            { provide: RepositoryClientService,
              useValue: { connect: vi.fn(), repositoryChanged: new Subject<unknown>() } },
            { provide: NgbModal, useValue: modalService }
         ]
      });
      http = TestBed.inject(HttpTestingController);
      fixture = TestBed.createComponent(AnalyzeMVDialog);
      comp = fixture.componentInstance;
      comp.selectedNodes = [NODE as any];
      cancelled = vi.fn();
      comp.onCancel.subscribe(cancelled);
      host = fixture.nativeElement;
      document.body.appendChild(host);
      fixture.detectChanges();
      http.expectOne("../api/em/security/get-enable-security").flush({ enable: false });
      http.expectOne("../api/portal/content/materialized-view/info")
         .flush({ dateFormat: "yyyy-MM-dd", mvs: mvs.map(mv => ({ ...mv })) });
      await settle();
   }

   // runs Analyze to step 2 with the given analysis rows
   async function toStep2(status: any[], exception = false) {
      (host.querySelector(".mv-analyze-btn, .modal-footer .btn-primary") as HTMLElement).click();
      http.expectOne("../api/portal/content/repository/mv/analyze").flush({ analysisId: "a1" });
      http.expectOne("../api/em/content/materialized-view/check-analysis/a1")
         .flush({ completed: true, exception, status: status.map(mv => ({ ...mv })), cycles: [],
                  dateFormat: "yyyy-MM-dd", onDemand: false });
      await settle();
   }

   const q = (selector: string) => host.querySelector<HTMLElement>(selector);
   const qa = (selector: string) => Array.from(host.querySelectorAll<HTMLElement>(selector));
   const text = (selector: string) => q(selector)?.textContent.trim();

   function escape(target: Element): KeyboardEvent {
      const event = new KeyboardEvent("keydown", { key: "Escape", keyCode: 27, bubbles: true, cancelable: true });
      target.dispatchEvent(event);
      return event;
   }

   function tick(index: number) {
      const box = qa(".mv-table tbody input[type=checkbox]")[index] as HTMLInputElement;
      box.click();
      fixture.detectChanges();
   }

   afterEach(() => {
      vi.restoreAllMocks();
      vi.useRealTimers();
      fixture?.destroy();
      host?.remove();
      document.body.classList.remove("viz-shell", "viz-classic");
   });

   describe("gate (row 20, D36)", () => {
      it("[20a/20b] Classic keeps the main markup: colon captions, primary Delete in the footer, no modern classes", async () => {
         await open(false);
         expect(text("legend")).toBe(K("Existing MVs") + ":");
         expect(q(".mv-pane")).toBeNull();
         expect(q(".mv-footer-btn")).toBeNull();
         const buttons = qa(".modal-footer button");
         expect(buttons.map(b => b.textContent.trim())).toEqual([K("Analyze"), K("Delete"), K("Close")]);
         expect(buttons[1].classList.contains("btn-primary")).toBe(true);
         expect(q(".loading-container")).toBeNull();
      });

      it("[20a] Classic shows the old red empty text and the colon-less keys are not used", async () => {
         await open(false, []);
         expect(q(".invalid-feedback")?.textContent.trim()).toBe(K("viewer.viewsheet.materialization.noMVs"));
         expect(q(".mv-empty")).toBeNull();
      });

      it("[20d] Classic leaves Escape in the body to the modal and the initial focus is not Analyze", async () => {
         await open(false);
         const reachedModal = vi.fn();
         host.addEventListener("keydown", reachedModal);
         const event = escape(q("th input[type=checkbox]"));
         expect(reachedModal).toHaveBeenCalledTimes(1);
         expect(event.defaultPrevented).toBe(false);
         expect(cancelled).not.toHaveBeenCalled();
         expect(document.activeElement).not.toBe(qa(".modal-footer button")[0]);
      });

      it("[1b/D6] modern: flat captions without colon, no legend, no title attributes on the checkbox", async () => {
         await open(true);
         expect(qa(".mv-caption").map(c => c.textContent.trim()))
            .toEqual([K("Existing MVs"), K("MV Analysis Options")]);
         expect(q("legend")).toBeNull();
         const box = q("#mv-apply-parent-hint").previousElementSibling.querySelector("input");
         expect(box.hasAttribute("title")).toBe(false);
         expect(box.closest("label").hasAttribute("title")).toBe(false);
         expect(text("#mv-apply-parent-hint")).toBe(K("em.mv.applyParentVsParametersTooltip"));
      });

      it("[10a/D8/D9] modern step 1 footer: Analyze (primary) then Close, Delete is not in the footer", async () => {
         await open(true);
         const buttons = qa(".modal-footer .mv-footer-btn");
         expect(buttons.map(b => b.textContent.trim())).toEqual([K("Analyze"), K("Close")]);
         expect(buttons[0].classList.contains("btn-primary")).toBe(true);
         expect(buttons[1].classList.contains("btn-default")).toBe(true);
         expect(q(".modal-footer .mv-delete-btn")).toBeNull();
         expect(q(".mv-caption-line .mv-delete-btn")).not.toBeNull();
      });

      it("[3a/17] modern: Delete is absent without MVs and select-all is unchecked and disabled", async () => {
         await open(true, []);
         expect(q(".mv-delete-btn")).toBeNull();
         const all = q(".mv-table th input[type=checkbox]") as HTMLInputElement;
         expect(all.disabled).toBe(true);
         expect(all.checked).toBe(false);
         expect(q(".mv-empty")).not.toBeNull();
         expect(q(".invalid-feedback")).toBeNull();
      });
   });

   describe("Delete (rows 3, 4, 14)", () => {
      it("[3d/3f] aria-disabled with nothing ticked, description per state", async () => {
         await open(true);
         const del = q(".mv-delete-btn");
         expect(del.getAttribute("aria-disabled")).toBe("true");
         expect(del.hasAttribute("disabled")).toBe(false);
         expect(del.tabIndex).not.toBe(-1);
         expect(del.getAttribute("aria-describedby")).toBe("mv-delete-reason");
         expect(text("#mv-delete-reason")).toBe(T("Select at least one MV to delete."));

         tick(0);
         expect(del.hasAttribute("aria-disabled")).toBe(false);
         expect(del.hasAttribute("aria-describedby")).toBe(false);
      });

      it("[3f/14] description and chip read Analyzing... and Deleting... while busy", async () => {
         await open(true);
         tick(0);
         (comp as any).startLoading("analyze");
         fixture.detectChanges();
         expect(q(".mv-delete-btn").getAttribute("aria-disabled")).toBe("true");
         expect(text("#mv-delete-reason")).toBe(T("Analyzing..."));
         expect(text(".mv-busy-chip")).toBe(T("Analyzing..."));
         (comp as any).startLoading("delete");
         fixture.detectChanges();
         expect(text("#mv-delete-reason")).toBe(T("Deleting..."));
         expect(text(".mv-busy-chip")).toBe(T("Deleting..."));
         expect(text(".mv-footer-reason")).toBe(T("Deleting..."));
         expect(q(".mv-busy-chip").getAttribute("aria-hidden")).toBe("true");
      });

      it("[3e] click on an unavailable Delete opens no confirm and posts nothing", async () => {
         await open(true);
         const confirm = vi.spyOn(ComponentTool, "showConfirmDialog");
         q(".mv-delete-btn").click();
         q(".mv-delete-btn").dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true }));
         expect(confirm).not.toHaveBeenCalled();
         http.expectNone("../api/em/content/materialized-view/remove");
      });

      it("[4a/4b] confirm: title Confirm, message with the assets, Delete danger and Cancel focused", async () => {
         await open(true);
         tick(0);
         tick(1);
         const confirm = vi.spyOn(ComponentTool, "showConfirmDialog")
            .mockReturnValue(new Promise(() => {}));
         q(".mv-delete-btn").click();
         const args = confirm.mock.calls[0];
         expect(args[1]).toBe(T("Confirm"));
         expect(args[2]).toBe(T("em.common.items.delete") + " Examples/Census?");
         expect(args[3]).toEqual({ delete: T("Delete"), cancel: T("Cancel") });
         expect(args[5]).toBe(true);
         expect(args[6]).toEqual({ destructiveSymbol: "delete", focusSymbol: "cancel" });
      });

      it("[4c/4d] Cancel posts nothing, keeps the ticks and returns the focus to Delete", async () => {
         await open(true);
         tick(0);
         vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("cancel");
         q(".mv-delete-btn").click();
         await settle();
         await settle();
         http.expectNone("../api/em/content/materialized-view/remove");
         expect(comp.analyzeMVPane.selectedMVs.length).toBe(1);
         expect(document.activeElement).toBe(q(".mv-delete-btn"));
      });

      it("[4c/4d] only Delete posts; ticks are cleared, the list refreshed, the focus goes to Analyze when no MV is left", async () => {
         await open(true);
         tick(0);
         vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("delete");
         q(".mv-delete-btn").click();
         await settle();
         await settle();
         const remove = http.expectOne("../api/em/content/materialized-view/remove");
         expect(remove.request.body.mvs.length).toBe(1);
         expect(remove.request.body.mvs[0].name).toBe("mv1");
         remove.flush({});
         expect(comp.analyzeMVPane.selectedMVs).toEqual([]);
         http.expectOne("../api/portal/content/materialized-view/info")
            .flush({ dateFormat: "yyyy-MM-dd", mvs: [] });
         await settle();
         await settle();
         expect(q(".mv-delete-btn")).toBeNull();
         expect(document.activeElement).toBe(q(".mv-analyze-btn"));
      });
   });

   describe("Escape and focus (rows 15, 18, D21-D27)", () => {
      it("[15a/D28] step 1 starts on Analyze, not on Delete", async () => {
         await open(true);
         expect(document.activeElement).toBe(q(".mv-analyze-btn"));
      });

      it("[D21] step 1 idle: Escape from the body and from the footer closes like Close", async () => {
         await open(true);
         const event = escape(q(".mv-table th input[type=checkbox]"));
         expect(event.defaultPrevented).toBe(true);
         expect(cancelled).toHaveBeenCalledTimes(1);
         escape(q(".mv-analyze-btn"));
         expect(cancelled).toHaveBeenCalledTimes(2);
      });

      it("[D22] Analyze busy: Escape closes", async () => {
         await open(true);
         (comp as any).startLoading("analyze");
         escape(q(".mv-table th input[type=checkbox]"));
         expect(cancelled).toHaveBeenCalledTimes(1);
      });

      it("[D22/18c] Analyze busy with the focus on the page body (button disabled): Escape closes", async () => {
         await open(true);
         (host.querySelector(".mv-analyze-btn") as HTMLElement).click();
         fixture.detectChanges();
         // the key arrives on the body, as when the focused button became disabled
         const event = escape(document.body);
         expect(event.defaultPrevented).toBe(true);
         expect(cancelled).toHaveBeenCalledTimes(1);
      });

      it("[D23] Delete or Create running with the focus on the body: Escape is swallowed", async () => {
         await open(true);
         for(const kind of ["delete", "create"]) {
            (comp as any).startLoading(kind);
            fixture.detectChanges();
            (document.activeElement as HTMLElement).blur();
            escape(document.body);
         }

         expect(cancelled).not.toHaveBeenCalled();
      });

      it("[D26] a window on top of the dialog wins: Escape does not close the dialog underneath", async () => {
         await open(true);
         const own = document.createElement("ngb-modal-window");
         host.parentElement.insertBefore(own, host);
         own.appendChild(host);
         const top = document.createElement("ngb-modal-window");
         document.body.appendChild(top);
         escape(top);
         expect(cancelled).not.toHaveBeenCalled();
         top.remove();
         escape(document.body);
         expect(cancelled).toHaveBeenCalledTimes(1);
         document.body.appendChild(host);
         own.remove();
      });

      it("[I1] the 30 s Delete timeout does not end a Create that started meanwhile", async () => {
         await open(true);
         tick(0);
         vi.useFakeTimers();
         comp.deleteMV();
         http.expectOne("../api/em/content/materialized-view/remove").flush({});
         (comp as any).startLoading("create");
         vi.advanceTimersByTime(30000);
         expect(comp.loading).toBe(true);
         expect(comp.loadingKind).toBe("create");
      });

      it("[I3] Escape during IME composition is left alone", async () => {
         await open(true);
         const event = new KeyboardEvent("keydown", { key: "Escape", isComposing: true, bubbles: true, cancelable: true });
         document.body.dispatchEvent(event);
         expect(cancelled).not.toHaveBeenCalled();
      });

      it("[D23/14/13b] Delete or Create running: Escape is swallowed, the X still works", async () => {
         await open(true);
         for(const kind of ["delete", "create"]) {
            (comp as any).startLoading(kind);
            fixture.detectChanges();
            const event = escape(q(".mv-table th input[type=checkbox]"));
            expect(event.defaultPrevented).toBe(true);
            expect(cancelled).not.toHaveBeenCalled();
         }

         q(".modal-header .btn-close").click();
         expect(cancelled).toHaveBeenCalledTimes(1);
      });

      it("[D25] an open Full Data list closes first: Escape does not close the dialog", async () => {
         await open(true);
         const select = q("custom-select");
         select.classList.add("is-open");
         escape(select.querySelector("button"));
         expect(cancelled).not.toHaveBeenCalled();
         select.classList.remove("is-open");
         escape(select.querySelector("button"));
         expect(cancelled).toHaveBeenCalledTimes(1);
      });

      it("[15b/15d] step 2 starts on select-all, never on Create/Update; Back returns to Analyze", async () => {
         await open(true);
         await toStep2([MV_ONE, MV_TWO]);
         expect(document.activeElement).toBe(q(".mv-select-all"));
         const create = qa(".modal-footer .btn-primary")[0];
         expect(document.activeElement).not.toBe(create);
         q(".mv-back-btn").click();
         await settle();
         expect(document.activeElement).toBe(q(".mv-analyze-btn"));
      });

      it("[15b/17] step 2 with an empty list starts on Back, select-all is disabled and unchecked", async () => {
         await open(true);
         await toStep2([]);
         expect(document.activeElement).toBe(q(".mv-back-btn"));
         const all = q(".mv-select-all") as HTMLInputElement;
         expect(all.disabled).toBe(true);
         expect(all.checked).toBe(false);
         expect(text(".mv-empty")).toBe(K("viewer.viewsheet.materialization.noAssets"));
      });

      it("[D24] step 2 idle: Escape is the same as X (cancel)", async () => {
         await open(true);
         await toStep2([MV_ONE]);
         escape(q(".mv-select-all"));
         expect(cancelled).toHaveBeenCalledTimes(1);
      });
   });

   describe("footers and reasons (rows 10, 11, 13)", () => {
      it("[10b/11a/11b] step 2 footer order and the disabled reasons", async () => {
         await open(true);
         await toStep2([MV_ONE, MV_TWO]);
         const labels = () => qa(".modal-footer button").map(b => b.textContent.trim());
         expect(labels()).toEqual([K("Back"), K("Create/Update"), K("Show Plan"), K("Close")]);
         expect(text(".mv-footer-reason")).toBe("");
         comp.createMVPane.selectionAll(false);
         fixture.detectChanges();
         expect(text(".mv-footer-reason")).toBe(T("Select at least one asset to create."));
         expect((qa(".modal-footer .btn-primary")[0] as HTMLButtonElement).disabled).toBe(true);
         expect(q(".mv-footer-reason").getAttribute("aria-live")).toBe("polite");
         q(".mv-back-btn").click();
         await settle();
         expect(text(".mv-footer-reason")).toBe("");
         await toStep2([]);
         expect(text(".mv-footer-reason")).toBe(T("No assets to create or update."));
      });

      it("[13a/12e/11e] Create running: only Close is live, chip Creating..., long reason", async () => {
         await open(true);
         await toStep2([MV_ONE, MV_TWO]);
         comp.create({ mvNames: ["mv1"] } as any);
         await settle();
         const state = qa(".modal-footer button").map(b => [b.textContent.trim(), (b as HTMLButtonElement).disabled]);
         expect(state).toEqual([[K("Back"), true], [K("Create/Update"), true], [K("Show Plan"), true],
                                [K("Close"), false]]);
         expect(text(".mv-busy-chip")).toBe(T("Creating..."));
         expect(text(".mv-footer-reason")).toBe(
            T("Creating materialized views. This can take several minutes. Closing this window does not stop it."));
         expect((q(".mv-select-all") as HTMLInputElement).disabled).toBe(true);
         expect(qa(".mv-pane input[type=checkbox]").every(b => (b as HTMLInputElement).disabled)).toBe(true);
         escape(q(".mv-pane"));
         expect(cancelled).not.toHaveBeenCalled();
      });

      it("[13b/T6] create polling is bound to the dialog: no request and no message after a close", async () => {
         await open(true);
         await toStep2([MV_ONE]);
         vi.useFakeTimers();
         const message = vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue(undefined);
         comp.create({ mvNames: ["mv1"] } as any);
         vi.advanceTimersByTime(0);
         const first = http.expectOne(r => r.url.endsWith("/mv/create"));
         fixture.destroy();
         expect(first.cancelled).toBe(true);
         vi.advanceTimersByTime(6000);
         http.expectNone(r => r.url.endsWith("/mv/create"));
         expect(message).not.toHaveBeenCalled();
      });

      it("[T6] a late analysis response after the dialog is gone is ignored", async () => {
         await open(true);
         (host.querySelector(".mv-analyze-btn") as HTMLElement).click();
         const analysis = http.expectOne("../api/portal/content/repository/mv/analyze");
         fixture.destroy();
         expect(analysis.cancelled).toBe(true);
         http.expectNone(r => r.url.includes("check-analysis"));
      });
   });

   describe("exceptions dialog (rows 15c, 16)", () => {
      function exceptionsArgs(modern: boolean) {
         const show = vi.spyOn(ComponentTool, "showDialog").mockReturnValue({} as any);
         return open(modern).then(async () => {
            (host.querySelector(".modal-footer .btn-primary") as HTMLElement).click();
            http.expectOne("../api/portal/content/repository/mv/analyze").flush({ analysisId: "a1" });
            http.expectOne("../api/em/content/materialized-view/check-analysis/a1")
               .flush({ completed: true, exception: true, status: [], cycles: [] });
            http.expectOne("../api/em/content/repository/mv/exceptions/a1").flush({ exceptions: [] });
            await settle();
            return show.mock.calls[0];
         });
      }

      it("[16a] modern: the dialog gets the window class for the 600px rule, Cancel returns to Analyze", async () => {
         const args = await exceptionsArgs(true);
         expect(args[3]).toEqual({ backdrop: "static", windowClass: "mv-exceptions-dialog" });
         (comp as any).startLoading("analyze");
         (comp as any).stopLoading();
         fixture.detectChanges();
         (document.activeElement as HTMLElement).blur();
         (args[4] as any)("cancel");
         expect(document.activeElement).toBe(q(".mv-analyze-btn"));
      });

      it("[20] classic: the options are the main ones", async () => {
         const args = await exceptionsArgs(false);
         expect(args[3]).toEqual({ backdrop: "static" });
      });
   });
});
