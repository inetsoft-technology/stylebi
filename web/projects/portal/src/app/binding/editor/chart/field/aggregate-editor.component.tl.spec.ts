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
