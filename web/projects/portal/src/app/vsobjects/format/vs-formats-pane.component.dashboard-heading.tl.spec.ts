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
 * VSFormatsPane: the Dashboard heading and the two-field block with nothing selected (Bug #84644).
 * P1 = pane criteria, D21 = heading gate, D22/D23 = fields and semantics. Expected values come from
 * the issue: heading only for vizShell && vsSelected && !layout, then Background, CSS and Reset.
 */

import { TestUtils } from "../../common/test/test-utils";
import { VSFormatsPane } from "./vs-formats-pane.component";
import { resetMocks, renderComponent } from "./vs-formats-pane.test-fixtures";

beforeEach(() => resetMocks());
afterEach(() => document.body.classList.remove("viz-shell", "viz-classic"));

const FIELD_LABELS = ["Font", "Color", "Background", "Alpha", "Alignment", "Border",
   "Round Corner", "Wrap Text", "Format", "CSS"];

function labels(root: HTMLElement): string[] {
   return Array.from(root.querySelectorAll("label")).map(l => l.textContent.trim());
}

function hasLabel(root: HTMLElement, key: string): boolean {
   return labels(root).some(text => text === `_#(${key})`);
}

describe("VSFormatsPane dashboard heading [D21, P1a]", () => {
   const CASES = [true, false].flatMap(vizShell => [true, false].flatMap(selected =>
      [true, false].map(layout => ({ vizShell, selected, layout }))));

   it.each(CASES)("D21: heading for %o", async ({ vizShell, selected, layout }) => {
      document.body.classList.toggle("viz-shell", vizShell);
      const { comp, fixture } = await renderComponent();
      comp.layout = layout;
      comp.focusedAssemblies = selected ? []
         : [TestUtils.createMockVSObjectModel("VSText", "text1")];
      fixture.detectChanges();

      const shown = !!fixture.nativeElement.querySelector(".format-pane__dashboard-title");
      expect(shown).toBe(vizShell && selected && !layout);
   });

   it("D21: the viewer never gets the heading (vsSelected is false there)", async () => {
      document.body.classList.add("viz-shell");
      const { comp, fixture } = await renderComponent({ viewer: true });
      comp.focusedAssemblies = [];
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector(".format-pane__dashboard-title")).toBeNull();
   });
});

describe("VSFormatsPane with nothing selected, modern look [P1a, P1e, D22, D23]", () => {
   async function renderNothingSelected() {
      document.body.classList.add("viz-shell");
      const result = await renderComponent();
      result.comp.focusedAssemblies = [];
      result.fixture.detectChanges();
      return { ...result, root: result.fixture.nativeElement as HTMLElement };
   }

   it("P1a/D23: a real heading named Dashboard, no live region", async () => {
      const { root } = await renderNothingSelected();
      const heading = root.querySelector(".format-pane__dashboard-title");

      expect(heading.tagName).toBe("H2");
      expect(heading.textContent.trim()).toBe("_#(Dashboard)");
      expect(root.querySelector("[aria-live], [role=status]")).toBeNull();
   });

   it("D23: the field block is a group labelled by the heading", async () => {
      const { root } = await renderNothingSelected();
      const heading = root.querySelector(".format-pane__dashboard-title");
      const group = root.querySelector("[role=group]");

      expect(heading.id).not.toBe("");
      expect(group.getAttribute("aria-labelledby")).toBe(heading.id);
   });

   it("P1e: exactly Background and CSS, then Reset; the other eight rows are not drawn", async () => {
      const { root } = await renderNothingSelected();

      expect(labels(root).filter(l => FIELD_LABELS.some(k => l === `_#(${k})`)))
         .toEqual(["_#(Background)", "_#(CSS)"]);
      for(const key of ["Font", "Color", "Alpha", "Alignment", "Border", "Round Corner",
                        "Wrap Text", "Format", "Presenter"]) {
         expect(hasLabel(root, key), key).toBe(false);
      }
      // absent from the DOM, not hidden
      expect(root.querySelectorAll("[role=group] label").length).toBe(2);
      expect(root.textContent).toContain("_#(Reset)");
      expect(root.querySelector(".help-icon")).not.toBeNull();
   });

   it("D22: no group titles", async () => {
      const { root } = await renderNothingSelected();

      expect(root.querySelector(".format-pane__group-title")).toBeNull();
   });

   it("P3/D24: Background stays enabled and the data-test hook is present", async () => {
      const { comp, root } = await renderNothingSelected();

      expect(comp.vsSelected).toBe(true);
      expect(root.querySelector("[data-test=background-color-dropdown]")).not.toBeNull();
   });
});

describe("VSFormatsPane unchanged states [P2a, D26, D25]", () => {
   async function renderWith(opts: { vizShell: boolean, selected: boolean, layout?: boolean }) {
      document.body.classList.toggle("viz-shell", opts.vizShell);
      document.body.classList.toggle("viz-classic", !opts.vizShell);
      const result = await renderComponent();
      result.comp.layout = !!opts.layout;
      result.comp.focusedAssemblies = opts.selected ? []
         : [TestUtils.createMockVSObjectModel("VSText", "text1")];
      result.fixture.detectChanges();
      return result.fixture.nativeElement as HTMLElement;
   }

   it("P2a: Classic with nothing selected: no heading, all ten fields", async () => {
      const root = await renderWith({ vizShell: false, selected: true });

      expect(root.querySelector(".format-pane__dashboard-title")).toBeNull();
      expect(root.querySelector("[role=group]")).toBeNull();
      FIELD_LABELS.forEach(key => expect(hasLabel(root, key), key).toBe(true));
   });

   it("P2a: a component selected: no heading, all fields", async () => {
      const root = await renderWith({ vizShell: true, selected: false });

      expect(root.querySelector(".format-pane__dashboard-title")).toBeNull();
      FIELD_LABELS.forEach(key => expect(hasLabel(root, key), key).toBe(true));
   });

   it("P2a: a layout showing with nothing selected: no heading, all fields", async () => {
      const root = await renderWith({ vizShell: true, selected: true, layout: true });

      expect(root.querySelector(".format-pane__dashboard-title")).toBeNull();
      FIELD_LABELS.forEach(key => expect(hasLabel(root, key), key).toBe(true));
   });

   it("D25: the pane still exposes grouped as viewer-only", () => {
      document.body.classList.add("viz-shell");
      const pane = Object.create(VSFormatsPane.prototype) as VSFormatsPane;
      pane.viewer = false;

      expect(pane.grouped).toBe(false);
   });
});
