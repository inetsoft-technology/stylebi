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
 * AggregateEditor — the Apply footer
 *
 * The editor closes only through Apply. It used to be a small icon at the corner; it is a labelled
 * button in a footer, like the color dialogs. The child panes (formula option, calculate pane) are
 * not under test, so they are left out of the render.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { FormsModule } from "@angular/forms";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { render } from "@testing-library/angular";
import { GraphTypes } from "../../../../common/graph-types";
import { UIContextService } from "../../../../common/services/ui-context.service";
import { TestUtils } from "../../../../common/test/test-utils";
import { AggregateEditor } from "./aggregate-editor.component";

async function renderEditor() {
   const { fixture } = await render(AggregateEditor, {
      schemas: [NO_ERRORS_SCHEMA],
      componentImports: [FormsModule],
      providers: [
         { provide: NgbModal, useValue: {} },
         { provide: UIContextService, useValue: {} }
      ],
      componentProperties: {
         aggregate: TestUtils.createMockChartAggregateRef("sales"),
         fieldType: "yfields",
         chartType: GraphTypes.CHART_BAR,
         availableFields: [],
         variables: [],
         vsId: "chart-test"
      }
   });
   fixture.detectChanges();
   return { fixture, comp: fixture.componentInstance as AggregateEditor };
}

describe("AggregateEditor — Apply footer", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("should end with Cancel and a labelled Apply that applies, not a small icon at the corner", async () => {
      const { fixture, comp } = await renderEditor();
      const root: HTMLElement = fixture.nativeElement;
      const emitted: boolean[] = [];
      comp.apply.subscribe(v => emitted.push(v));

      const buttons = root.querySelectorAll(".popup-editor__footer button");
      expect(Array.from(buttons).map(b => b.textContent.trim())).toEqual(["_#(Cancel)", "_#(Apply)"]);
      expect(root.querySelector(".popup-editor__button-group, .popup-editor__button, .submit-icon"))
         .toBeNull();

      (buttons[1] as HTMLElement).click();

      expect(emitted).toEqual([false]);
   });

   it("should have a Cancel button before Apply that cancels and applies nothing", async () => {
      const { fixture, comp } = await renderEditor();
      const root: HTMLElement = fixture.nativeElement;
      const cancelled: unknown[] = [];
      const applied: boolean[] = [];
      comp.onCancel.subscribe(() => cancelled.push(true));
      comp.apply.subscribe(v => applied.push(v));

      const buttons = root.querySelectorAll(".popup-editor__footer button");
      expect(Array.from(buttons).map(b => b.textContent.trim())).toEqual(["_#(Cancel)", "_#(Apply)"]);

      (buttons[0] as HTMLElement).click();

      expect(cancelled).toHaveLength(1);
      expect(applied).toEqual([]);
   });
});

describe("AggregateEditor — the main look [shell switch off]", () => {
   it("should keep the small Apply icon at the corner, with no footer and no Cancel", async () => {
      const { fixture, comp } = await renderEditor();
      const root: HTMLElement = fixture.nativeElement;
      const applied: boolean[] = [];
      comp.apply.subscribe(v => applied.push(v));

      expect(root.querySelector(".popup-editor__footer")).toBeNull();
      const icon = root.querySelector(".popup-editor__button-group .popup-editor__button");
      expect(icon).not.toBeNull();
      expect(icon.querySelector(".submit-icon")).not.toBeNull();
      expect(root.textContent).not.toContain("_#(Cancel)");

      (icon as HTMLElement).click();

      expect(applied).toEqual([false]);
   });
});

// #83368 (criteria 15 to 19, B6): the pane body scrolls under the cap, the footer stays pinned and
// a shadow cue says the end is out of view. jsdom has no layout, so the scroll metrics are stubbed.
describe("AggregateEditor [modern shell, #83368]: body, pinned footer, scroll cue", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   function stubMetrics(body: HTMLElement, scrollHeight: number, clientHeight: number, scrollTop: number) {
      Object.defineProperty(body, "scrollHeight", { value: scrollHeight, configurable: true });
      Object.defineProperty(body, "clientHeight", { value: clientHeight, configurable: true });
      Object.defineProperty(body, "scrollTop", { value: scrollTop, configurable: true, writable: true });
   }

   it("should keep the footer outside the scrolling body and the fields inside it (B6)", async () => {
      const { fixture } = await renderEditor();
      const root: HTMLElement = fixture.nativeElement;
      const body = root.querySelector<HTMLElement>(".popup-editor__body");
      const footer = root.querySelector<HTMLElement>(".popup-editor__footer");

      expect(body).not.toBeNull();
      expect(footer).not.toBeNull();
      expect(body.contains(footer)).toBe(false);
      expect(body.parentElement).toBe(footer.parentElement);
      expect(body.querySelector("calculate-pane")).not.toBeNull();
      expect(body.querySelector("#discrete")).not.toBeNull();
   });

   it("should show the 8px shadow only while the body scrolls and its end is out of view (15d)", async () => {
      const { fixture, comp } = await renderEditor();
      const root: HTMLElement = fixture.nativeElement;
      const body = root.querySelector<HTMLElement>(".popup-editor__body");
      const shadow = () => root.querySelector(".popup-editor__shadow");

      stubMetrics(body, 400, 300, 0);
      comp.updateShadow();
      expect(shadow().classList.contains("popup-editor__shadow--visible")).toBe(true);

      // at the end of the scroll: scrollTop + clientHeight >= scrollHeight - 1
      stubMetrics(body, 400, 300, 99);
      comp.updateShadow();
      expect(shadow().classList.contains("popup-editor__shadow--visible")).toBe(false);
   });

   it("should show no shadow when the natural height fits, also exactly at the cap (17)", async () => {
      const { fixture, comp } = await renderEditor();
      const root: HTMLElement = fixture.nativeElement;
      const body = root.querySelector<HTMLElement>(".popup-editor__body");

      stubMetrics(body, 300, 300, 0);
      comp.updateShadow();
      expect(root.querySelector(".popup-editor__shadow--visible")).toBeNull();

      // scrollHeight - clientHeight <= 1 is sub-pixel rounding, not a scrollbar
      stubMetrics(body, 301, 300, 0);
      comp.updateShadow();
      expect(root.querySelector(".popup-editor__shadow--visible")).toBeNull();
   });

   it("should keep the scrollbar gutter class while the Calculation section is expanded (19a)", async () => {
      const { fixture, comp } = await renderEditor();
      const body = fixture.nativeElement.querySelector(".popup-editor__body");
      expect(body.classList.contains("popup-editor__body--gutter")).toBe(false);

      comp.calculateExpanded = true;
      fixture.detectChanges();

      expect(body.classList.contains("popup-editor__body--gutter")).toBe(true);
   });
});

describe("AggregateEditor [main look, #83368]: no scroll cue", () => {
   it("should not render the shadow and never report one", async () => {
      const { fixture, comp } = await renderEditor();

      comp.updateShadow();

      expect(fixture.nativeElement.querySelector(".popup-editor__shadow")).toBeNull();
      expect(comp.shadow).toBe(false);
   });
});

describe("AggregateEditor - the capped pane's flex chain [#83368 criteria 15a to 15d, B6]", () => {
   const dir = dirname(fileURLToPath(import.meta.url));
   const scss = readFileSync(join(dir, "aggregate-editor.component.scss"), "utf-8");

   // jsdom has no layout: the chain pane (flex column, max-height) > host > container > body
   // (overflow-y auto) > footer (flex 0 0 auto) is pinned by the rules that make it. The host was
   // display:block, which let the container grow past the cap and nothing scrolled.
   it("should make the host a shrinkable flex column between the capped pane and the container", () => {
      const rule = /:host-context\(\.viz-shell\)\s*\{([^}]*)\}/.exec(scss);

      expect(rule).not.toBeNull();
      expect(rule[1]).toMatch(/display:\s*flex\s*;/);
      expect(rule[1]).toMatch(/flex-direction:\s*column\s*;/);
      expect(rule[1]).toMatch(/flex:\s*1 1 auto\s*;/);
      expect(rule[1]).toMatch(/min-height:\s*0\s*;/);
   });

   it("should make the body the scroll container and the footer pinned", () => {
      const body = /\.popup-editor__body\s*\{([^}]*)\}/.exec(scss);
      const footer = /\.popup-editor__footer\s*\{([^}]*)\}/.exec(scss);

      expect(body[1]).toMatch(/flex:\s*1 1 auto\s*;/);
      expect(body[1]).toMatch(/min-height:\s*0\s*;/);
      expect(body[1]).toMatch(/overflow-y:\s*auto\s*;/);
      expect(body[1]).toMatch(/overflow-x:\s*hidden\s*;/);
      expect(body[1]).toMatch(/overscroll-behavior:\s*contain\s*;/);
      expect(footer[1]).toMatch(/flex:\s*0 0 auto\s*;/);
   });
});
