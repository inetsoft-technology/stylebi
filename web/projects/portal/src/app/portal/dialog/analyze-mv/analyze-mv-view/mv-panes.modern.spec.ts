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
 * Analyze and create panes of the Materialize popup - modern look (Bug #84403).
 * Expected values come from the criteria of the issue (the id is in each test name). In a unit
 * test the localization markers stay in the text.
 */
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { AnalyzeMVPane } from "./analyze-mv-pane.component";
import { CreateMVPane } from "../create-mv-view/create-mv-pane.component";
import { RepositoryEntryType } from "../../../../../../../shared/data/repository-entry-type.enum";

const T = (text: string) => `_#(js:${text})`;
const K = (text: string) => `_#(${text})`;

function mv(name: string, sheets: string, table: string, extra: any = {}): any {
   return { name, sheets, table, users: "u", existString: "true", dataString: "No", exists: true,
            hasData: false, lastModifiedTime: "t", cycle: "", ...extra };
}

describe("MV panes - modern look (#84403)", () => {
   afterEach(() => {
      document.body.classList.remove("viz-shell", "viz-classic");
   });

   function gate(modern: boolean) {
      document.body.classList.toggle("viz-shell", modern);
      document.body.classList.toggle("viz-classic", !modern);
   }

   describe("analyze pane", () => {
      let fixture: ComponentFixture<AnalyzeMVPane>;
      let pane: AnalyzeMVPane;
      let el: HTMLElement;

      async function create(modern: boolean, models: any[], inputs: any = {}) {
         gate(modern);
         TestBed.configureTestingModule({ imports: [AnalyzeMVPane] });
         fixture = TestBed.createComponent(AnalyzeMVPane);
         pane = fixture.componentInstance;
         fixture.componentRef.setInput("models", models);
         fixture.componentRef.setInput("analyzeMVModel", { fullData: true, applyParentVsParameters: false });
         fixture.componentRef.setInput("selectedNodes",
            [{ type: RepositoryEntryType.VIEWSHEET, path: "a", identifier: "a" }]);
         Object.keys(inputs).forEach(key => fixture.componentRef.setInput(key, inputs[key]));
         el = fixture.nativeElement;
         document.body.appendChild(el);
         fixture.detectChanges();
         await fixture.whenStable();
         fixture.detectChanges();
      }

      afterEach(() => {
         fixture.destroy();
         el.remove();
      });

      it("[20] Classic markup: legend with colon, centred headers, no modern classes", async () => {
         await create(false, [mv("a", "A", "T")]);
         expect(el.querySelector("legend").textContent.trim()).toBe(K("Existing MVs") + ":");
         expect(el.querySelector("th.text-center")).not.toBeNull();
         expect(el.querySelector(".mv-pane")).toBeNull();
         // Bug #85255, the keyboard and ARIA behaviour of the sort directive applies in every look
         expect(el.querySelector("th[aria-sort=none]")).not.toBeNull();
      });

      it("[7a/7b] headers are left-aligned (no text-center), select-all column marked 36px", async () => {
         await create(true, [mv("a", "A", "T")]);
         expect(el.querySelector("th.text-center")).toBeNull();
         expect(el.querySelector("th.mv-check-col")).not.toBeNull();
         expect(el.querySelectorAll("th").length).toBe(8);
      });

      it("[8a/8b] select-all and row boxes have accessible names", async () => {
         await create(true, [mv("a", "Examples/Census", "Census Data/Data"), mv("b", "X", "Y")]);
         expect(el.querySelector("th input").getAttribute("aria-label")).toBe(K("Select All"));
         const rows = Array.from(el.querySelectorAll("tbody input")).map(i => i.getAttribute("aria-label"));
         expect(rows).toEqual(["Examples/Census / Census Data/Data", "X / Y"]);
      });

      it("[8c] the Full Data select is named MV Analysis Options", async () => {
         await create(true, []);
         expect(el.querySelector("custom-select button").getAttribute("aria-label"))
            .toBe(K("MV Analysis Options"));
      });

      it("[D5] the options caption appears only for a dashboard or with security", async () => {
         await create(true, [], { selectedNodes: [{ type: RepositoryEntryType.WORKSHEET, path: "w", identifier: "w" }] });
         expect(el.querySelector(".mv-options")).toBeNull();
         fixture.componentRef.setInput("securityEnabled", true);
         fixture.detectChanges();
         expect(el.querySelector(".mv-options")).not.toBeNull();
         expect(el.querySelector("custom-select")).toBeNull();
         expect(el.querySelector(".mv-options input[type=checkbox]")).not.toBeNull();
         expect(el.querySelector(".mv-hint").textContent.trim()).toBe(K("em.mv.applyParentVsParametersTooltip"));
      });

      it("[7c/7d] sortable headers: tabindex 0, Enter and Space sort, aria-sort follows", async () => {
         const models = [mv("b", "B", "1"), mv("a", "A", "2"), mv("c", "C", "3")];
         await create(true, models);
         const headers = Array.from(el.querySelectorAll<HTMLElement>("th[sortColumn]"));
         expect(headers.length).toBe(7);
         expect(headers.every(h => h.getAttribute("tabindex") === "0")).toBe(true);
         expect(headers.every(h => h.getAttribute("aria-sort") === "none")).toBe(true);

         headers[0].dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true, cancelable: true }));
         fixture.detectChanges();
         expect(headers[0].getAttribute("aria-sort")).toBe("ascending");
         expect(models.map(m => m.sheets)).toEqual(["A", "B", "C"]);

         headers[0].dispatchEvent(new KeyboardEvent("keydown", { key: " ", bubbles: true, cancelable: true }));
         fixture.detectChanges();
         expect(headers[0].getAttribute("aria-sort")).toBe("descending");
         expect(models.map(m => m.sheets)).toEqual(["C", "B", "A"]);

         headers[1].click();
         fixture.detectChanges();
         expect(headers[1].getAttribute("aria-sort")).toBe("ascending");
         expect(headers[0].getAttribute("aria-sort")).toBe("none");
      });

      it("[5a/17] empty state: muted text cell, no .invalid-feedback, select-all disabled and unchecked", async () => {
         await create(true, []);
         expect(el.querySelector(".invalid-feedback")).toBeNull();
         expect(el.querySelector("td.mv-empty").textContent.trim())
            .toBe(K("viewer.viewsheet.materialization.noMVs"));
         const all = el.querySelector<HTMLInputElement>("th input");
         expect(all.disabled).toBe(true);
         expect(all.checked).toBe(false);
         expect(el.querySelector(".mv-delete-btn")).toBeNull();
      });

      it("[3d/3f/3e] Delete: description per state, inert while unavailable, emits when available", async () => {
         await create(true, [mv("a", "A", "T")]);
         const del = el.querySelector<HTMLElement>(".mv-delete-btn");
         const requested = vi.fn();
         pane.deleteRequested.subscribe(requested);
         expect(pane.deleteReason).toBe(T("Select at least one MV to delete."));
         del.click();
         expect(requested).not.toHaveBeenCalled();

         pane.selectionAll(true);
         fixture.detectChanges();
         expect(pane.deleteReason).toBeNull();
         del.click();
         expect(requested).toHaveBeenCalledTimes(1);

         fixture.componentRef.setInput("loadingKind", "analyze");
         expect(pane.deleteReason).toBe(T("Analyzing..."));
         fixture.componentRef.setInput("loadingKind", "delete");
         expect(pane.deleteReason).toBe(T("Deleting..."));
         del.click();
         expect(requested).toHaveBeenCalledTimes(1);
      });
   });

   describe("create pane", () => {
      let fixture: ComponentFixture<CreateMVPane>;
      let pane: CreateMVPane;
      let el: HTMLElement;

      async function create(modern: boolean, models: any[], inputs: any = {}) {
         gate(modern);
         TestBed.configureTestingModule({
            imports: [CreateMVPane],
            providers: [{ provide: NgbModal, useValue: { open: vi.fn() } }]
         });
         fixture = TestBed.createComponent(CreateMVPane);
         pane = fixture.componentInstance;
         fixture.componentRef.setInput("models", models);
         fixture.componentRef.setInput("cycles", [{ name: "c1", label: "Cycle 1" }]);
         Object.keys(inputs).forEach(key => fixture.componentRef.setInput(key, inputs[key]));
         el = fixture.nativeElement;
         document.body.appendChild(el);
         fixture.detectChanges();
         await fixture.whenStable();
         fixture.detectChanges();
      }

      afterEach(() => {
         fixture.destroy();
         el.remove();
      });

      it("[20] Classic markup: row/form-floating wrappers, red empty text, no captions", async () => {
         await create(false, []);
         expect(el.querySelector(".mv-pane")).toBeNull();
         expect(el.querySelector(".form-floating")).not.toBeNull();
         expect(el.querySelector(".invalid-feedback")).not.toBeNull();
         expect(el.querySelectorAll(".row").length).toBe(3);
      });

      it("[9a/D15] captions, no wrappers, no floating label", async () => {
         await create(true, [mv("a", "A", "T")]);
         expect(Array.from(el.querySelectorAll(".mv-caption")).map(c => c.textContent.trim()))
            .toEqual([K("MV Analysis Result"), K("Filter"), K("Create Options"), K("Set Cycle")]);
         expect(el.querySelector(".row")).toBeNull();
         expect(el.querySelector(".container")).toBeNull();
         expect(el.querySelector(".form-floating")).toBeNull();
         expect(el.querySelector("#mv-background-hint").textContent.trim()).toBe(K("Also generates data."));
      });

      it("[8a/8b/8d] accessible names: select-all, rows, Set Cycle by its caption", async () => {
         await create(true, [mv("a", "Examples/Census", "Census Data/Data")]);
         expect(el.querySelector(".mv-select-all").getAttribute("aria-label")).toBe(K("Select All"));
         expect(el.querySelector("tbody input").getAttribute("aria-label"))
            .toBe("Examples/Census / Census Data/Data");
         const trigger = el.querySelector("custom-select button");
         expect(trigger.getAttribute("aria-labelledby")).toBe("mv-cycle-caption");
         expect(el.querySelector("#mv-cycle-caption").textContent.trim()).toBe(K("Set Cycle"));
      });

      it("[17/5b] empty list: select-all disabled and unchecked, muted empty text", async () => {
         await create(true, []);
         const all = el.querySelector<HTMLInputElement>(".mv-select-all");
         expect(all.disabled).toBe(true);
         expect(all.checked).toBe(false);
         expect(el.querySelector(".invalid-feedback")).toBeNull();
         expect(el.querySelector("td.mv-empty").textContent.trim())
            .toBe(K("viewer.viewsheet.materialization.noAssets"));
      });

      it("[7d/D12] sort header keyboard and aria-sort in step 2", async () => {
         const models = [mv("b", "B", "1"), mv("a", "A", "2")];
         await create(true, models);
         const header = el.querySelector<HTMLElement>("th[sortColumn]");
         expect(header.getAttribute("tabindex")).toBe("0");
         expect(header.getAttribute("aria-sort")).toBe("none");
         header.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true, cancelable: true }));
         fixture.detectChanges();
         expect(header.getAttribute("aria-sort")).toBe("ascending");
         header.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true, cancelable: true }));
         fixture.detectChanges();
         expect(header.getAttribute("aria-sort")).toBe("descending");
      });

      it("[13a] creating: select-all, rows, options and Set Cycle are disabled", async () => {
         await create(true, [mv("a", "A", "T")], { loadingKind: "create" });
         const boxes = Array.from(el.querySelectorAll<HTMLInputElement>("input[type=checkbox]"));
         expect(boxes.length).toBe(6);
         expect(boxes.every(b => b.disabled)).toBe(true);
         expect(el.querySelector<HTMLButtonElement>("custom-select button").disabled).toBe(true);
      });

      it("[13a] idle: the controls are enabled", async () => {
         await create(true, [mv("a", "A", "T")]);
         const boxes = Array.from(el.querySelectorAll<HTMLInputElement>("input[type=checkbox]"));
         expect(boxes.some(b => b.disabled)).toBe(false);
      });
   });
});
