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
import { provideHttpClient } from "@angular/common/http";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { render, screen, within } from "@testing-library/angular";
import { RichTitleDraft, RichTitleRunDraft } from "./rich-title-draft";
import { RichTitleHighlightPane } from "./rich-title-highlight-pane.component";
import { RichTitleRunPane } from "./rich-title-run-pane.component";
import { TONES } from "./rich-title-test-tones";

const VALUE = "_#(js:Value)";

function textRun(value: string, extra: Partial<RichTitleRunDraft> = {}): RichTitleRunDraft {
   return {
      type: "text", id: "r1", value, nullText: null, format: null, font: null, foreground: null,
      breakBefore: false, ...extra
   };
}

function badgeRun(): RichTitleRunDraft {
   return textRun("+18%", { type: "badge", shape: "AUTO", driver: "=Text1.value", background: null });
}

async function renderPane(run: RichTitleRunDraft): Promise<HTMLElement> {
   const draft: RichTitleDraft = {
      columns: [{ width: "FILL", align: "START" }],
      rows: [{ height: 0, vAlign: "BASELINE" }],
      cells: [{
         row: 0, col: 0, rowSpan: 1, colSpan: 1, hideWhenNarrow: false, box: null, runs: [run]
      }],
      runIdMark: 1
   };
   const { container } = await render(RichTitleRunPane, {
      providers: [provideHttpClient(), { provide: NgbModal, useValue: { open: vi.fn() } }],
      componentInputs: {
         draft, cell: draft.cells[0], run, vsId: "vs1", variableValues: [], tones: TONES
      }
   });
   return container as HTMLElement;
}

// the control the dynamic-combo-box with this id renders for its value
function fieldOf(container: HTMLElement, id: string): HTMLElement {
   return container.querySelector(`#${id} input`);
}

describe("RichTitleRunPane — accessible names", () => {
   it("names a text run's value field Value, and not its checkbox", async () => {
      const container = await renderPane(textRun("Sales"));
      expect(screen.getByRole("textbox", { name: VALUE })).toBe(fieldOf(container, "rich-title-value"));
      expect(screen.getByLabelText(VALUE)).toBe(fieldOf(container, "rich-title-value"));
      expect(screen.getByRole("checkbox", { name: "_#(js:Shrink when narrow, never cut off)" }))
         .not.toBe(screen.getByLabelText(VALUE));
      expect(screen.queryByRole("checkbox", { name: /Value/ })).toBeNull();
   });

   it("names a value run's value field Value", async () => {
      const container = await renderPane(textRun("4.82M", { valueRun: true }));
      expect(screen.getByRole("checkbox", { name: "_#(js:Shrink when narrow, never cut off)" }))
         .toBeChecked();
      expect(screen.getByRole("textbox", { name: VALUE })).toBe(fieldOf(container, "rich-title-value"));
   });

   it("names an expression value field Value, its expression only describes it", async () => {
      const container = await renderPane(textRun("=Text1.value"));
      const field = screen.getByRole("textbox", { name: VALUE });
      expect(field).toBe(fieldOf(container, "rich-title-value"));
      expect(field.title).toBe("=Text1.value");
   });

   it("names a badge's value, driver and leading driver after their labels", async () => {
      const container = await renderPane(badgeRun());
      expect(screen.getByRole("textbox", { name: VALUE })).toBe(fieldOf(container, "rich-title-value"));
      expect(screen.getByRole("textbox", { name: "_#(js:richTitle.driver)" }))
         .toBe(fieldOf(container, "rich-title-driver"));
      expect(screen.getByRole("textbox", { name: "_#(js:Follows)" }))
         .toBe(fieldOf(container, "rich-title-leading-driver"));
   });

   it("names a text run's driver after its label", async () => {
      const container = await renderPane(textRun("Sales", { driver: "=x" }));
      expect(screen.getByRole("textbox", { name: "_#(js:richTitle.driver)" }))
         .toBe(fieldOf(container, "rich-title-driver"));
   });

   it("names the Use a different number button", async () => {
      const container = await renderPane(textRun("Sales"));
      expect(screen.getByRole("button", { name: "_#(js:Use a different number)" }))
         .toBe(container.querySelector("#rich-title-driver-open"));
   });

   it("names a badge's colour choices as one Colour group", async () => {
      await renderPane(badgeRun());
      const group = screen.getByRole("group", { name: "_#(js:Colour)" });
      expect(within(group).getByRole("button", { name: /_#\(js:Neutral\)/ })).toBeInTheDocument();
   });

   it("names a text run's settings groups after their headings", async () => {
      await renderPane(textRun("Sales"));
      const content = screen.getByRole("group", { name: "_#(js:Content)" });
      expect(within(content).getByRole("textbox", { name: VALUE })).toBeInTheDocument();
      const checks = screen.getByRole("group", { name: "_#(js:Data checks)" });
      expect(within(checks).getByRole("button", { name: "_#(js:Use a different number)" }))
         .toBeInTheDocument();
      const place = screen.getByRole("group", { name: "_#(js:Place in title)" });
      expect(within(place).getByRole("checkbox", { name: "_#(js:Start a new line)" }))
         .toBeInTheDocument();
      expect(screen.queryByRole("group", { name: "_#(js:Leading symbol)" })).toBeNull();
   });

   it("names a badge's Leading symbol group after its heading", async () => {
      await renderPane(badgeRun());
      const leading = screen.getByRole("group", { name: "_#(js:Leading symbol)" });
      expect(within(leading).getByRole("textbox", { name: "_#(js:Follows)" })).toBeInTheDocument();
   });
});

describe("RichTitleHighlightPane — accessible names", () => {
   async function renderRules(run: RichTitleRunDraft): Promise<void> {
      run.highlights = [{
         name: "Better", conditions: [], foreground: null, background: null, font: null
      }];
      const cell = { row: 0, col: 0, rowSpan: 1, colSpan: 1, hideWhenNarrow: false, box: null, runs: [run] };
      const draft: RichTitleDraft = {
         columns: [{ width: "FILL", align: "START" }],
         rows: [{ height: 0, vAlign: "BASELINE" }],
         cells: [cell],
         runIdMark: 1
      };
      await render(RichTitleHighlightPane, {
         providers: [provideHttpClient(), { provide: NgbModal, useValue: { open: vi.fn() } }],
         componentInputs: { draft, cell, run, tones: TONES, runtimeId: "rt1", objectId: "Chart1" }
      });
   }

   it("names a badge rule's colour choices as one Colour group", async () => {
      await renderRules(badgeRun());
      const group = screen.getByRole("group", { name: "_#(js:Colour)" });
      expect(within(group).getByRole("button", { name: "_#(js:Unchanged)" })).toBeInTheDocument();
   });

   it("keeps a text rule's Colour group", async () => {
      await renderRules(textRun("Sales"));
      const group = screen.getByRole("group", { name: "_#(js:Colour)" });
      expect(within(group).getByRole("button", { name: "_#(js:Unchanged)" })).toBeInTheDocument();
   });
});
