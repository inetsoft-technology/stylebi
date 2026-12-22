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

/**
 * The open (non-dropdown) modern list or tree shows its selected values beside the title only
 * while a selected row is out of view (#84705).
 */

import { readFileSync } from "fs";
import { join } from "path";
import { createMockController, createSelectionComponent, makeCompositeRoot, makeMockListModel,
   makeSelectionValue }
   from "./vs-selection.component.test-helpers";

async function make(count: number, selected: number[], model: any = {}, context: any = undefined) {
   const m = Object.assign(makeMockListModel(),
      { vizModern: true, enabled: true, dropdown: false, titleVisible: true }, model);
   const values = [];

   for(let i = 0; i < count; i++) {
      values.push(makeSelectionValue({
         label: "v" + i, value: "v" + i, state: selected.includes(i) ? 9 : 8 }));
   }

   m.selectionList.selectionValues = values;
   const { comp } = await createSelectionComponent({ model: m, context });
   comp["_controller"] = createMockController(m);
   comp.selectionValues = values;
   comp.updateTable();
   comp.bodyScrollTop = 0;
   return comp;
}

describe("VSSelection open list summary (#84705)", () => {
   it("stays off when nothing is selected", async () => {
      expect((await make(4, [])).openSummaryVisible).toBe(false);
   });

   it("stays off when every selected row is in view", async () => {
      const comp = await make(30, [0, 1]);
      expect(comp.openSummaryVisible).toBe(false);
   });

   it("appears when a selected row is scrolled out and goes when it is scrolled back", async () => {
      const comp = await make(30, [0, 25]);
      expect(comp.openSummaryVisible).toBe(true);
      expect(comp.ddSummary).toBe("v0, v25");
      expect(comp.ddCount).toBe(2);
      comp.bodyScrollTop = 25 * comp.cellHeight - 20;
      expect(comp.openSummaryVisible).toBe(true);
      comp.bodyScrollTop = 25 * comp.cellHeight - comp.getBodyHeight() + comp.cellHeight;
      expect(comp.openSummaryVisible).toBe(true);
   });

   it("is on when fewer rows fit than are selected", async () => {
      const comp = await make(30, [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14]);
      expect(comp.openSummaryVisible).toBe(true);
   });

   it("reacts to the card height", async () => {
      const comp = await make(10, [8]);
      comp.model.objectFormat.height = 400;
      expect(comp.openSummaryVisible).toBe(false);
      comp.model.objectFormat.height = 60;
      expect(comp.openSummaryVisible).toBe(true);
   });

   it("counts a value past the More cut-off as out of view", async () => {
      const comp = await make(30, [28]);
      comp.visibleValues = 10;
      comp.updateTable();
      comp.model.objectFormat.height = 100000;
      expect(comp.openSummaryVisible).toBe(true);
   });

   it("scroll handler records the position", async () => {
      const comp = await make(30, [25]);
      comp["scrollBody"] = { nativeElement: { scrollTop: 40 } } as any;
      comp.onBodyScroll();
      expect(comp.bodyScrollTop).toBe(40);
      expect(comp["changeDetectorRef"].detectChanges).toHaveBeenCalled();
   });

   it.each([
      ["Classic", { vizModern: false }, undefined],
      ["a dropdown", { dropdown: true }, undefined],
      ["a child in a container", { containerType: "VSSelectionContainer" }, undefined],
      ["a hidden title", { titleVisible: false }, undefined],
      ["the composer", {}, { viewer: false, preview: false }],
   ])("is never shown for %s", async (_n, model, ctx) => {
      const comp = await make(30, [0, 25], model, ctx);
      expect(comp.openSummaryVisible).toBe(false);
   });

   it("is not shown on a touch device", async () => {
      const comp = await make(30, [0, 25]);
      comp.mobileDevice = true;
      expect(comp.openSummaryVisible).toBe(false);
   });

   it("is shown in preview", async () => {
      const comp = await make(30, [0, 25], {}, { viewer: false, preview: true });
      expect(comp.openSummaryVisible).toBe(true);
   });

   it("counts the selected leaves of a tree and sees one inside a collapsed node as out of view",
      async () => {
         const comp = await make(3, []);
         const leaf = (label: string, state: number) =>
            makeSelectionValue({ label, value: label, state, level: 1 });
         const node: any = { ...makeCompositeRoot("group"), label: "group", state: 8 };
         node.selectionList.selectionValues = [leaf("a", 9), leaf("b", 8), leaf("c", 9)];
         // only the collapsed node is a row; its selected leaves are not on screen
         comp.selectionValues = [node];
         (comp.model as any).selectionList.selectionValues = [node];
         comp.updateTable();
         expect(comp.ddCount).toBe(2);
         expect(comp.ddSummary).toBe("a, c");
         expect(comp.openSummaryVisible).toBe(true);
      });

   describe("a search that hides selected values (#84829)", () => {
      /** Sends the model the way the server does after a search: only the matching rows. */
      function send(comp: any, labels: string[], selected: string[], searchString: string) {
         const m: any = Object.assign(makeMockListModel(),
            { vizModern: true, enabled: true, dropdown: false, titleVisible: true, searchString });
         // as the server sends it: no label when it equals the value, filled in after the setter
         const values = labels.map(l => makeSelectionValue(
            { label: null, value: l, state: selected.includes(l) ? 9 : 8 }));
         m.selectionList.selectionValues = values;
         comp["_controller"] = createMockController(m);
         comp.model = m;
         values.forEach(v => v.label = v.value);
         comp.selectionValues = values;
      }

      it("keeps every selected value in the summary and the count", async () => {
         const comp = await make(3, []);
         send(comp, ["Asia", "Europe", "Africa"], ["Asia"], "");
         expect(comp.ddSummary).toBe("Asia");
         send(comp, ["Europe"], [], "Eu");
         expect(comp.ddSummary).toBe("Asia");
         send(comp, ["Europe"], ["Europe"], "Eu");
         expect(comp.ddSummary).toBe("Asia, Europe");
         expect(comp.ddCount).toBe(2);
      });

      it("drops a visible value that is deselected during the search", async () => {
         const comp = await make(3, []);
         send(comp, ["Asia", "Europe", "Africa"], ["Asia", "Europe"], "");
         send(comp, ["Europe"], ["Europe"], "Eu");
         expect(comp.ddSummary).toBe("Asia, Europe");
         send(comp, ["Europe"], [], "Eu");
         expect(comp.ddSummary).toBe("Asia");
      });

      it("follows the full list again once the search is cleared", async () => {
         const comp = await make(3, []);
         send(comp, ["Asia", "Europe"], ["Asia"], "");
         send(comp, ["Europe"], [], "Eu");
         send(comp, ["Asia", "Europe"], [], "");
         expect(comp.ddSummary).toBe("_#(js:All)");
      });

      it("keeps several hidden selected values, in order, with no blank entries", async () => {
         const comp = await make(3, []);
         const all = ["Africa", "Asia", "Europe", "Oceania"];
         send(comp, all, ["Asia", "Africa", "Europe"], "");
         expect(comp.ddSummary).toBe("Africa, Asia, Europe");
         send(comp, ["Europe"], ["Europe"], "Eu");
         expect(comp.ddSummary).toBe("Africa, Asia, Europe");
         expect(comp.ddCount).toBe(3);
         send(comp, ["Europe"], ["Africa"].filter(() => false), "Eu");
         expect(comp.ddSummary).toBe("Africa, Asia");
         expect(comp.ddCount).toBe(2);
         send(comp, ["Europe"], ["Europe"], "Eu");
         expect(comp.ddSummary).toBe("Africa, Asia, Europe");
      });

      it("keeps all selected values when the search matches none of them", async () => {
         const comp = await make(3, []);
         send(comp, ["Asia", "Europe", "Oceania"], ["Asia", "Oceania"], "");
         send(comp, [], [], "zzq");
         expect(comp.ddSummary).toBe("Asia, Oceania");
         expect(comp.ddCount).toBe(2);
         expect(comp.ddSelectedLabels.every(l => l !== "")).toBe(true);
      });

      it("shows a value selected during the search even after a new query hides it", async () => {
         const comp = await make(3, []);
         send(comp, ["Asia", "Europe", "Oceania"], ["Asia"], "");
         send(comp, ["Oceania"], ["Oceania"], "Oc");
         expect(comp.ddSummary).toBe("Asia, Oceania");
         send(comp, ["Europe"], [], "Eu");
         expect(comp.ddSummary).toBe("Asia, Oceania");
         expect(comp.ddCount).toBe(2);
      });

      it("follows the full list when the search is closed", async () => {
         const comp = await make(3, []);
         send(comp, ["Asia", "Europe"], ["Asia", "Europe"], "");
         send(comp, ["Europe"], ["Europe"], "Eu");
         send(comp, ["Asia", "Europe"], ["Asia", "Europe"], "");
         expect(comp.ddSummary).toBe("Asia, Europe");
      });

      it("names a selected value whose real value is empty, never a blank", async () => {
         const comp = await make(3, []);
         send(comp, ["", "Europe"], [""], "");
         expect(comp.ddSummary).toBe("_#(js:Empty)");
         send(comp, ["Europe"], ["Europe"], "Eu");
         expect(comp.ddSummary).toBe("_#(js:Empty), Europe");
         expect(comp.ddCount).toBe(2);
      });

      it("keeps a selected tree leaf under a collapsed node while a search hides it", async () => {
         const comp = await make(3, []);
         const leaf = (v: string, state: number) =>
            makeSelectionValue({ label: null, value: v, state, level: 1 });
         const tree = (leaves: any[], searchString: string) => {
            const node: any = { ...makeCompositeRoot("group"), label: "group", state: 8 };
            node.selectionList.selectionValues = leaves;
            const m: any = Object.assign(makeMockListModel(),
               { vizModern: true, enabled: true, dropdown: false, titleVisible: true,
                  searchString, root: node });
            m.selectionList.selectionValues = [node];
            comp["_controller"] = createMockController(m);
            comp.model = m;
         };
         tree([leaf("a", 9), leaf("b", 8), leaf("c", 9)], "");
         expect(comp.ddSummary).toBe("a, c");
         tree([leaf("b", 8)], "b");
         expect(comp.ddSummary).toBe("a, c");
         expect(comp.ddCount).toBe(2);
      });

      it("keeps the open title summary on while the selected value is hidden", async () => {
         const comp = await make(3, []);
         send(comp, ["Asia", "Europe"], ["Asia"], "");
         send(comp, ["Europe"], [], "Eu");
         expect(comp.openSummaryVisible).toBe(true);
      });
   });

   describe("stylesheet", () => {
      const css = readFileSync(join(__dirname, "vs-selection.component.scss"), "utf-8");
      const block = css.slice(css.indexOf(".selection-list-header.open-summary-on {"));

      it("keeps the title at its own width and lets the summary take only what is left", () => {
         expect(block).toMatch(/> \.float-start \{[^}]*flex: 0 1 auto;[^}]*max-width: 100% !important;/);
         expect(block).toMatch(/\.open-summary \{[^}]*flex: 1 1 0;[^}]*container-type: inline-size;/);
      });

      it("holds the kebab's room once, on the header row, not in the summary or the title", () => {
         expect(block).toContain("padding-right: var(--viz-lane-kebab-reserve, 26px);");
         expect(block).toContain("box-sizing: border-box;");
         expect(block).not.toMatch(/\.open-summary \{[^}]*padding:[^;]*var\(--viz-lane-kebab-reserve/);
         expect(block).toMatch(
            /::ng-deep \.selection-list-title-label \{[^}]*margin-right: 0 !important;[^}]*text-overflow: ellipsis;/);
      });

      it("drops the text, then the count, as the room runs out", () => {
         expect(css).toMatch(/@container \(max-width: 60px\) \{\s*\.open-summary-text \{\s*display: none;/);
         expect(css).toMatch(/@container \(max-width: 16px\) \{\s*\.open-summary-count \{\s*display: none;/);
      });

      it("uses the dark text colour of the dropdown summary on a dark dashboard", () => {
         expect(css).toMatch(
            /:host-context\(\.viz-dark\) \{[^]*?\.open-summary-on \.open-summary \{\s*color: var\(--inet-viz-text-muted-dark\);/);
      });
   });
});
