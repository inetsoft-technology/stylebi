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
 * CalcTableCellComponent.getDivStyle: two-tone drop grid (teal stroke, per-side white halo).
 * Asserts on the returned style object (jsdom may drop var() shorthands on real elements).
 */

import "@angular/compiler";
import { TableCell } from "../../common/data/tablelayout/table-cell";
import { TestUtils } from "../../common/test/test-utils";
import { CalcTableCellComponent } from "./calc-table-cell.component";

const STROKE = "2px solid var(--inet-composer-overlay-stroke, #66DD66)";
const IDLE = "2px solid transparent";
const SIDES = ["top", "left", "bottom", "right"];

function cell(overrides: Partial<TableCell> = {}): TableCell {
   return Object.assign({
      row: 0, col: 0, text: "x", span: null, baseInfo: null, isDragOver: false,
      vsFormat: TestUtils.createMockVSFormatModel(),
   }, overrides) as TableCell;
}

function create(c: TableCell, spanCell?: TableCell): CalcTableCellComponent {
   const comp = new CalcTableCellComponent(null, null, null);
   comp.cell = c;
   comp.spanCell = spanCell;
   comp.columnWidth = 100;
   comp.rowHeight = 20;
   return comp;
}

const INSETS: Record<string, string> = {
   left: "inset 3px 0 0 var(--inet-composer-overlay-halo)",
   right: "inset -3px 0 0 var(--inet-composer-overlay-halo)",
   top: "inset 0 3px 0 var(--inet-composer-overlay-halo)",
   bottom: "inset 0 -3px 0 var(--inet-composer-overlay-halo)",
};

function shadowFor(kept: string[]): string {
   return ["left", "right", "top", "bottom"].filter(s => kept.includes(s))
      .map(s => INSETS[s]).join(", ");
}

describe("CalcTableCellComponent.getDivStyle", () => {
   it("dragOverCellUsesTheStrokeWithTodaysFallback", () => {
      const style = create(cell({ isDragOver: true })).getDivStyle();
      SIDES.forEach(s => expect(style["border-" + s]).toBe(STROKE));

      const idle = create(cell()).getDivStyle();
      SIDES.forEach(s => expect(idle["border-" + s],
         "idle cell unchanged: transparent sides, no box-shadow").toBe(IDLE));
      expect(Object.keys(idle),
         "idle cell unchanged: transparent sides, no box-shadow").not.toContain("box-shadow");

      const anchor = create(cell({ span: { width: 2, height: 2 } as any })).getDivStyle();
      expect([anchor["border-top"], anchor["border-left"], anchor["border-right"],
              anchor["border-bottom"]],
         "idle span anchor unchanged: transparent kept sides, none inner, no box-shadow")
         .toEqual([IDLE, IDLE, "none", "none"]);
      expect(Object.keys(anchor),
         "idle span anchor unchanged: transparent kept sides, none inner, no box-shadow")
         .not.toContain("box-shadow");
   });

   it("dragOverCellHasAHaloWithNoFallback", () => {
      const style = create(cell({ isDragOver: true })).getDivStyle();
      expect(style["box-shadow"]).toBe(shadowFor(SIDES));
      expect(style["box-shadow"]).not.toMatch(/halo\s*,\s*#/);
   });

   it("spanCentrePartHasNoHalo", () => {
      const anchorCell = cell({ isDragOver: true, span: { width: 3, height: 3 } as any });
      const centre = create(cell({ row: 1, col: 1 }), anchorCell).getDivStyle();
      SIDES.forEach(s => expect(centre["border-" + s]).toBe("none"));
      expect(Object.keys(centre)).not.toContain("box-shadow");
   });

   it("spanCellInnerSidesStayNone", () => {
      const cases: [number, number][] = [[2, 1], [1, 2], [2, 2]];

      for(const [width, height] of cases) {
         const anchorCell = cell({ isDragOver: true, span: { width, height } as any });
         const anchor = create(anchorCell).getDivStyle();
         const keptAnchor = ["top", "left"];
         if(width == 1) keptAnchor.push("right");
         if(height == 1) keptAnchor.push("bottom");
         SIDES.forEach(s => expect(anchor["border-" + s] !== "none").toBe(keptAnchor.includes(s)));
         expect(anchor["box-shadow"]).toBe(shadowFor(keptAnchor));

         for(let r = 0; r < height; r++) {
            for(let c = 0; c < width; c++) {
               if(r == 0 && c == 0) continue;
               const part = create(cell({ row: r, col: c }), anchorCell).getDivStyle();
               const kept = [];
               if(c == 0) kept.push("left");
               if(c == width - 1) kept.push("right");
               if(r == 0) kept.push("top");
               if(r == height - 1) kept.push("bottom");
               SIDES.forEach(s => expect(part["border-" + s] !== "none").toBe(kept.includes(s)));
               expect(part["box-shadow"]).toBe(shadowFor(kept));
            }
         }
      }
   });
});
