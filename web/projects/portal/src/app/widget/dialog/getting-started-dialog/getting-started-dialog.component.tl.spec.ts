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
 * Getting Started ("Create Visualization") dialog, Bug #83367. Criterion ids (D*, AC*, T*) are
 * the rows of the criteria list of that issue; expected values come from there, not from the
 * component.
 *
 * Covers: the classic twin (T2, AC12.b), the shell branch (D8, D9, D11, D12, D40, AC1.a, AC2.a,
 * AC9.a, AC11, AC7.d), the flip (T4, AC13.a), focus attributes in both branches (T5, D3) and no
 * NG0100 (AC13.c). Not here, they need a real browser: the accessible name (AC9.b), tab order
 * (AC7.b), every computed style, contrast and width (AC1.b to AC10).
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";
import { render } from "@testing-library/angular";
import { fireEvent } from "@testing-library/dom";
import { TestBed } from "@angular/core/testing";
import { NgbConfig } from "@ng-bootstrap/ng-bootstrap";
import { GettingStartedDialog } from "./getting-started-dialog.component";
import { GettingStartedService } from "./service/getting-started.service";
import { LocalStorage } from "../../../common/util/local-storage.util";

// UI step 1, 2, 3 are the indexes 0, 1, 2 of StepIndex
type Mock = Record<string, any>;

function makeService(step: number): Mock {
   return {
      getCurrentStep: vi.fn(() => step),
      getDataSourcePath: vi.fn(() => ""),
      getWorksheetId: vi.fn(() => null),
      datasourceType: null,
      toConnectDataSource: vi.fn(),
      toUpLoadFile: vi.fn(),
      toCreateQuery: vi.fn(),
      toCreateWs: vi.fn(),
      toCreateDashboard: vi.fn(),
   };
}

async function renderDialog(step: number, shell: boolean) {
   document.body.classList.toggle("viz-shell", shell);
   document.body.classList.toggle("viz-classic", !shell);
   const service = makeService(step);
   const onCommit = vi.fn();
   const onCancel = vi.fn();
   const { fixture } = await render(GettingStartedDialog, {
      providers: [
         { provide: GettingStartedService, useValue: service },
         {
            provide: NgbConfig,
            useFactory: () => Object.assign(new NgbConfig(), { animation: false })
         },
      ],
      on: { onCommit, onCancel },
   });
   // the next tick of the application: ngAfterViewInit has expanded the current step by now
   fixture.detectChanges();
   const el: HTMLElement = fixture.nativeElement;
   return { fixture, el, service, onCommit, onCancel };
}

const heads = (el: HTMLElement) => Array.from(el.querySelectorAll<HTMLElement>("button.gs-head"));
const links = (el: HTMLElement) => Array.from(el.querySelectorAll<HTMLElement>("button.gs-link"));
const panels = (el: HTMLElement) => Array.from(el.querySelectorAll<HTMLElement>(".gs-panel"));
const isOpen = (panel: HTMLElement) => panel.classList.contains("show");

describe("GettingStartedDialog (#83367)", () => {
   let errors: any[][];

   beforeEach(() => {
      localStorage.removeItem(LocalStorage.prefix + "started.noshow");
      errors = [];
      vi.spyOn(console, "error").mockImplementation((...args: any[]) => { errors.push(args); });
   });

   // T6: NgbConfig.animation is switched off in renderDialog; the body classes and the flag are
   // restored here
   afterEach(() => {
      document.body.classList.remove("viz-shell", "viz-classic");
      localStorage.removeItem(LocalStorage.prefix + "started.noshow");
      vi.restoreAllMocks();
   });

   const noNg0100 = () => errors.filter(e => e.some((a: any) => String(a?.message ?? a).includes("NG0100")));

   describe("classic twin (T2, AC12.b, D1)", () => {
      it("should keep the old markup with no shell elements", async () => {
         const { el } = await renderDialog(0, false);

         expect(el.querySelectorAll(".step-item").length).toBe(3 + 4);
         expect(el.querySelectorAll(".sub-step-item").length).toBe(4);
         expect(el.querySelector(".no-show")).not.toBeNull();
         expect(el.querySelector("input#no-show")).not.toBeNull();
         expect(el.querySelector("ol.gs-list")).toBeNull();
         expect(el.querySelector("button.gs-row")).toBeNull();
      });

      it("should put aria-expanded on step 2 only", async () => {
         const { el } = await renderDialog(0, false);

         expect(el.querySelectorAll("[aria-expanded]").length).toBe(1);
         expect(el.querySelector("[aria-expanded]")!.textContent).toContain("2");
      });

      it("should show the classic markup with no body class at all", async () => {
         const { el } = await (async () => {
            const r = await renderDialog(0, false);
            document.body.classList.remove("viz-classic");
            r.fixture.detectChanges();
            return r;
         })();

         expect(el.querySelector("ol.gs-list")).toBeNull();
         expect(el.querySelectorAll(".step-item").length).toBe(7);
      });
   });

   describe("shell branch", () => {
      it("should render ol.gs-list with 3 li and 7 buttons (AC1.a, D8)", async () => {
         const { el } = await renderDialog(0, true);
         const list = el.querySelector("ol.gs-list")!;

         expect(list.getAttribute("role")).toBe("list");
         expect(list.querySelectorAll(":scope > li.gs-step").length).toBe(3);
         expect(el.querySelectorAll("button.gs-row").length).toBe(7);
         expect(Array.from(el.querySelectorAll("button.gs-row"))
            .every(b => b.getAttribute("type") === "button")).toBe(true);
         expect(el.querySelector(".step-item")).toBeNull();
         expect(el.querySelector(".gs-list + .gs-footer")).not.toBeNull();
      });

      it("should put the digit and the title in the step buttons and hide the chevrons (AC9.a, D12)",
         async () => {
            const { el } = await renderDialog(0, true);
            const [h1, h2, h3] = heads(el);

            expect(h1.querySelector(".gs-badge")!.textContent!.trim()).toBe("1");
            // the test build leaves the _#() key text in place
            expect(h1.querySelector(".gs-title")!.textContent).toContain("Prepare Your Data");
            expect(h2.querySelector(".gs-badge")!.textContent!.trim()).toBe("2");
            expect(h3.querySelector(".gs-badge")!.textContent!.trim()).toBe("3");
            expect(el.querySelectorAll(".gs-chevron").length).toBe(3);
            expect(Array.from(el.querySelectorAll(".gs-chevron"))
               .every(c => c.getAttribute("aria-hidden") === "true")).toBe(true);
            expect(h3.querySelector(".gs-chevron")!.classList).toContain("chevron-right-icon");
            expect(el.querySelector(".arrow-right-circle-outline-icon")).toBeNull();
         });

      it("should have no role or tabindex on the rows (D40)", async () => {
         const { el } = await renderDialog(0, true);

         for(const b of Array.from(el.querySelectorAll("button.gs-row"))) {
            expect(b.hasAttribute("role")).toBe(false);
            expect(b.hasAttribute("tabindex")).toBe(false);
         }
      });

      it("should use aria-expanded and aria-controls on steps 1 and 2 only (AC9.a)", async () => {
         const { el } = await renderDialog(0, true);
         const [h1, h2, h3] = heads(el);
         const [p1, p2] = panels(el);

         expect(h1.getAttribute("aria-controls")).toBe(p1.id);
         expect(h2.getAttribute("aria-controls")).toBe(p2.id);
         expect(p1.id).not.toBe(p2.id);
         expect(h3.hasAttribute("aria-expanded")).toBe(false);
         expect(h3.hasAttribute("aria-controls")).toBe(false);
         expect(el.querySelectorAll("[aria-expanded]").length).toBe(2);
         expect(el.querySelectorAll("[aria-controls]").length).toBe(2);
         expect(links(el).every(b => !b.hasAttribute("aria-expanded"))).toBe(true);
      });

      it("should keep panel ids unique between two dialog copies (D11, AC9.a)", async () => {
         const first = await renderDialog(0, true);
         // a second copy next to the first, in the same module
         const secondFixture = TestBed.createComponent(GettingStartedDialog);
         secondFixture.detectChanges();
         const second = { el: secondFixture.nativeElement as HTMLElement };
         const ids = [...panels(first.el), ...panels(second.el)].map(p => p.id);

         expect(new Set(ids).size).toBe(4);

         for(const copy of [first, second]) {
            for(const h of heads(copy.el).slice(0, 2)) {
               const matches = copy.el.querySelectorAll("#" + h.getAttribute("aria-controls"));
               expect(matches.length).toBe(1);
            }
         }

         const c1 = first.el.querySelector("input[type=checkbox]")!;
         const c2 = second.el.querySelector("input[type=checkbox]")!;
         expect(c1.id).not.toBe(c2.id);
         expect(first.el.querySelector("label.form-check-label")!.getAttribute("for")).toBe(c1.id);
         expect(second.el.querySelector("label.form-check-label")!.getAttribute("for")).toBe(c2.id);
      });

      it("should suffix the checkbox id and keep the classic id plain (D11)", async () => {
         const { el } = await renderDialog(0, true);
         const box = el.querySelector(".gs-footer input[type=checkbox]")!;

         expect(box.id).toMatch(/^no-show-\d+$/);
         expect(el.querySelector(".gs-footer label")!.textContent!.trim().length).toBeGreaterThan(0);
      });

      for(const step of [0, 1, 2]) {
         it("should mark exactly one step as current for step index " + step + " (AC2.a)", async () => {
            const { el } = await renderDialog(step, true);
            const items = Array.from(el.querySelectorAll("li.gs-step"));
            const marked = el.querySelectorAll("button[aria-current=step]");

            expect(el.querySelectorAll("li.current").length).toBe(1);
            expect(items[step].classList).toContain("current");
            expect(marked.length).toBe(1);
            expect(items[step].contains(marked[0])).toBe(true);
         });
      }

      // D9: ngAfterViewInit expands the panel of the current step, step index 2 expands nothing
      for(const [step, data, query] of [[0, true, false], [1, false, true], [2, false, false]] as
         [number, boolean, boolean][])
      {
         it("should pre-expand data=" + data + " query=" + query + " for step index " + step +
            " (D9, AC13.b)", async () => {
            const { el } = await renderDialog(step, true);
            const [p1, p2] = panels(el);

            expect(isOpen(p1)).toBe(data);
            expect(isOpen(p2)).toBe(query);
            expect(heads(el)[0].getAttribute("aria-expanded")).toBe(String(data));
            expect(heads(el)[1].getAttribute("aria-expanded")).toBe(String(query));
         });
      }

      it("should toggle a step on click and flip aria-expanded and the chevron (AC7.c)", async () => {
         const { el, fixture } = await renderDialog(2, true);
         const h1 = heads(el)[0];
         const chev = h1.querySelector(".gs-chevron")!;

         expect(h1.getAttribute("aria-expanded")).toBe("false");
         expect(chev.classList).toContain("chevron-down-icon");

         fireEvent.click(h1);
         fixture.detectChanges();
         expect(h1.getAttribute("aria-expanded")).toBe("true");
         expect(isOpen(panels(el)[0])).toBe(true);
         expect(chev.classList).toContain("chevron-up-icon");
         expect(chev.classList).not.toContain("chevron-down-icon");

         fireEvent.click(h1);
         fixture.detectChanges();
         expect(h1.getAttribute("aria-expanded")).toBe("false");
         expect(chev.classList).toContain("chevron-down-icon");
      });

      for(const [i, method] of [
         [0, "toConnectDataSource"], [1, "toUpLoadFile"], [2, "toCreateQuery"], [3, "toCreateWs"],
      ] as [number, string][])
      {
         it("should call " + method + " and close on sub-step " + i + " (AC7.d, T3)", async () => {
            const { el, service, onCommit } = await renderDialog(0, true);

            fireEvent.click(links(el)[i]);

            expect(service[method]).toHaveBeenCalledTimes(1);
            expect(onCommit).toHaveBeenCalledTimes(1);
         });
      }

      it("should call the service and close on step 3 (AC7.d, T3)", async () => {
         const { el, service, onCommit } = await renderDialog(0, true);

         fireEvent.click(heads(el)[2]);

         expect(service.toCreateDashboard).toHaveBeenCalledTimes(1);
         expect(onCommit).toHaveBeenCalledTimes(1);
      });

      it("should store started.noshow and cancel when the box is ticked (AC11)", async () => {
         const { el, onCancel } = await renderDialog(0, true);

         fireEvent.click(el.querySelector(".gs-footer input[type=checkbox]")!);

         expect(LocalStorage.getItem("started.noshow")).toBe("true");
         expect(onCancel).toHaveBeenCalledWith("cancel");
      });
   });

   describe("classic flag (AC12.b)", () => {
      it("should store started.noshow in the classic box too", async () => {
         const { el, onCancel } = await renderDialog(0, false);

         fireEvent.click(el.querySelector("#no-show")!);

         expect(LocalStorage.getItem("started.noshow")).toBe("true");
         expect(onCancel).toHaveBeenCalledWith("cancel");
      });
   });

   describe("flip (T4, AC13.a)", () => {
      for(const step of [0, 1]) {
         it("should swap to the shell markup and keep the open panel for step index " + step,
            async () => {
               const { fixture, el } = await renderDialog(step, false);

               expect(el.querySelectorAll(".collapse.show").length).toBe(1);
               expect(el.querySelector("ol.gs-list")).toBeNull();

               document.body.classList.add("viz-shell");
               document.body.classList.remove("viz-classic");
               fixture.detectChanges();

               expect(el.querySelector("ol.gs-list")).not.toBeNull();
               expect(el.querySelector(".step-item")).toBeNull();

               const [p1, p2] = panels(el);
               expect(isOpen(p1)).toBe(step == 0);
               expect(isOpen(p2)).toBe(step == 1);
               expect(heads(el)[step].getAttribute("aria-expanded")).toBe("true");
               expect(noNg0100().length).toBe(0);
            });
      }

      it("should keep a panel the user opened by hand in the classic markup", async () => {
         const { fixture, el } = await renderDialog(2, false);

         fireEvent.click(el.querySelectorAll(".step-item")[0]);
         fixture.detectChanges();
         document.body.classList.add("viz-shell");
         fixture.detectChanges();

         expect(isOpen(panels(el)[0])).toBe(true);
         expect(isOpen(panels(el)[1])).toBe(false);
      });

      it("should swap back to the classic markup when the shell class goes away", async () => {
         const { fixture, el } = await renderDialog(0, true);

         document.body.classList.remove("viz-shell");
         fixture.detectChanges();

         expect(el.querySelector("ol.gs-list")).toBeNull();
         expect(el.querySelectorAll(".step-item").length).toBe(7);
      });
   });

   describe("focus (T5, D3, AC7.a)", () => {
      for(const shell of [false, true]) {
         it("should keep tabindex=-1 and ngbAutofocus on the body, outside the branch, shell=" +
            shell, async () => {
            const { el } = await renderDialog(0, shell);
            const body = el.querySelector(".modal-body")!;

            expect(body.getAttribute("tabindex")).toBe("-1");
            expect(body.hasAttribute("ngbautofocus")).toBe(true);
            expect(el.querySelectorAll(".modal-body").length).toBe(1);
            expect(el.querySelector("modal-header")).not.toBeNull();
            expect(el.querySelector("modal-header")!.compareDocumentPosition(body) &
               Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
            expect(body.parentElement).toBe(el);
         });
      }
   });

   describe("console (AC13.c)", () => {
      for(const shell of [false, true]) {
         for(const step of [0, 1, 2]) {
            it("should log no NG0100 for step index " + step + " shell=" + shell, async () => {
               const { fixture, el } = await renderDialog(step, shell);

               fireEvent.click(shell ? heads(el)[0] : el.querySelector(".step-item")!);
               fixture.detectChanges();

               expect(noNg0100().length).toBe(0);
            });
         }
      }
   });

   // jsdom cannot evaluate forced-colors, so this reads the component stylesheet text
   describe("forced colours (D38, D34)", () => {
      it("should give the focused row an outline inside the forced-colors media block (D38, D34)",
         () => {
            const css = readFileSync(join(dirname(fileURLToPath(import.meta.url)),
               "getting-started-dialog.component.scss"), "utf-8");
            const start = css.indexOf("@media (forced-colors: active)");
            expect(start).toBeGreaterThan(-1);

            const block = css.substring(start);
            const rule = block.match(
               /:host-context\(\.viz-shell\) \.gs-row:focus-visible\s*\{([^}]*)\}/);
            expect(rule).not.toBeNull();
            // !important, or the global button reset of the ai-assistant bundle wins
            expect(rule![1]).toMatch(/outline:\s*2px solid Highlight\s*!important/);
            // the same selector outside the media block must not carry an outline colour
            const normal = css.substring(0, start);
            expect(normal).toMatch(/\.gs-row:focus-visible\s*\{[^}]*var\(--inet-focus-ring-outline\)/);
            expect(normal).not.toMatch(/\.gs-row:focus-visible\s*\{[^}]*Highlight/);
         });
   });
});
