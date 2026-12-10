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
import {
   RichTitleCellDraft, RichTitleDraft, RichTitleRunDraft
} from "./rich-title-draft";
import {
   addColumn, addRow, addText, canMoveRun, capMessage, coveringCell, deleteColumn, deleteRow,
   deleteRun, draftFromPlain, maxColSpan, maxRowSpan, moveRun, moveRunToColumn, newRunId,
   RICH_TITLE_CAPS, rowEntries, runLabel
} from "./rich-title-draft-ops";

function run(id: string, value: string): RichTitleRunDraft {
   return {
      type: "text", id, value, nullText: null, format: null, font: null, foreground: null,
      breakBefore: false
   };
}

function cell(row: number, col: number, runs: RichTitleRunDraft[]): RichTitleCellDraft {
   return { row, col, rowSpan: 1, colSpan: 1, hideWhenNarrow: false, box: null, runs };
}

function fixture(): RichTitleDraft {
   return {
      columns: [{ width: "FILL", align: "START" }, { width: "AUTO", align: "END" }],
      rows: [{ height: 0, vAlign: "BASELINE" }, { height: 0, vAlign: "BASELINE" }],
      cells: [
         cell(0, 0, [run("r1", "Sales")]),
         cell(0, 1, [run("r2", "2026")]),
         cell(1, 0, [run("r3", "a"), run("r4", "b"), run("r5", "x".repeat(40))]),
         cell(1, 1, [run("r6", "end")])
      ],
      runIdMark: 6
   };
}

function at(draft: RichTitleDraft, row: number, col: number): RichTitleCellDraft {
   return draft.cells.find(c => c.row === row && c.col === col);
}

describe("rich title draft ops", () => {
   it("lists runs by row in reading order with column labels", () => {
      const entries = rowEntries(fixture());
      expect(entries.length).toBe(2);
      expect(entries[1].runs.length).toBe(4);
      expect(entries[1].runs.map(r => r.run.id)).toEqual(["r3", "r4", "r5", "r6"]);
      expect(entries[1].runs[0].label.startsWith("_#(js:Col) 1 · _#(js:Text) \"")).toBe(true);
      const long = entries[1].runs[2].label;
      expect(long.endsWith("x".repeat(30) + "…\"")).toBe(true);
      expect(long.includes("x".repeat(31))).toBe(false);
      expect(runLabel(run("a", "hi"), 1)).toBe("_#(js:Col) 2 · _#(js:Text) \"hi\"");
   });

   it("gives new runs ids from the mark and never reuses one", () => {
      const draft = fixture();
      const first = addText(draft, { cell: at(draft, 0, 0), run: at(draft, 0, 0).runs[0] });
      expect(first.id).toBe("r7");
      expect(first.value).toBe("Text");
      deleteRun(draft, at(draft, 0, 0), first);
      const second = addText(draft, { cell: at(draft, 0, 0), run: at(draft, 0, 0).runs[0] });
      expect(second.id).toBe("r8");
      expect(newRunId(draft)).toBe("r9");
   });

   it("adds text at the end of a row, creating the cell", () => {
      const draft = fixture();
      deleteRun(draft, at(draft, 1, 1), at(draft, 1, 1).runs[0]);
      const added = addText(draft, { row: 1 });
      expect(added).not.toBeNull();
      expect(at(draft, 1, 0).runs.length).toBe(4);
      expect(at(draft, 1, 0).runs[3]).toBe(added);
   });

   it("moves a run across a cell edge and keeps its id", () => {
      const draft = fixture();
      expect(moveRun(draft, at(draft, 0, 0), at(draft, 0, 0).runs[0], 1)).toBe(true);
      expect(at(draft, 0, 1).runs[0].id).toBe("r1");
      expect(at(draft, 0, 1).runs.map(r => r.id)).toEqual(["r1", "r2"]);

      const d2 = fixture();
      expect(moveRun(d2, at(d2, 1, 0), at(d2, 1, 0).runs[0], -1)).toBe(true);
      expect(at(d2, 0, 1).runs.map(r => r.id)).toEqual(["r2", "r3"]);
   });

   it("removes a cell left empty", () => {
      const draft = fixture();
      moveRun(draft, at(draft, 0, 0), at(draft, 0, 0).runs[0], 1);
      expect(at(draft, 0, 0)).toBeUndefined();
      deleteRun(draft, at(draft, 1, 1), at(draft, 1, 1).runs[0]);
      expect(at(draft, 1, 1)).toBeUndefined();
   });

   it("moves within a cell", () => {
      const draft = fixture();
      const c = at(draft, 1, 0);
      expect(moveRun(draft, c, c.runs[1], -1)).toBe(true);
      expect(c.runs.map(r => r.id)).toEqual(["r4", "r3", "r5"]);
   });

   it("disables moves past the last cell", () => {
      const draft = fixture();
      const last = at(draft, 1, 1);
      expect(canMoveRun(draft, last, last.runs[0], 1)).toBe(false);
      expect(moveRun(draft, last, last.runs[0], 1)).toBe(false);
      const first = at(draft, 0, 0);
      expect(canMoveRun(draft, first, first.runs[0], -1)).toBe(false);
      expect(canMoveRun(draft, first, first.runs[0], 1)).toBe(true);
   });

   it("stops spans before a cell with runs and at the edge", () => {
      const draft = fixture();
      expect(maxColSpan(draft, at(draft, 0, 0))).toBe(1);
      deleteRun(draft, at(draft, 0, 1), at(draft, 0, 1).runs[0]);
      expect(maxColSpan(draft, at(draft, 0, 0))).toBe(2);
      expect(maxRowSpan(draft, at(draft, 1, 0))).toBe(1);
      expect(maxRowSpan(draft, at(draft, 0, 0))).toBe(1);
   });

   it("refuses a column covered by a span", () => {
      const draft = fixture();
      deleteRun(draft, at(draft, 1, 1), at(draft, 1, 1).runs[0]);
      const c = at(draft, 1, 0);
      c.colSpan = 2;
      expect(coveringCell(draft, 1, 1)).toBe(c);
      expect(moveRunToColumn(draft, c, c.runs[0], 1)).toBe(false);
   });

   it("moves a run to another column of its row", () => {
      const draft = fixture();
      const c = at(draft, 1, 0);
      deleteRun(draft, at(draft, 1, 1), at(draft, 1, 1).runs[0]);
      expect(moveRunToColumn(draft, c, c.runs[0], 1)).toBe(true);
      expect(at(draft, 1, 1).runs.map(r => r.id)).toEqual(["r3"]);
      expect(c.runs.length).toBe(2);
   });

   it("enforces the caps but edits a title loaded over them", () => {
      const draft = fixture();

      while(draft.rows.length < RICH_TITLE_CAPS.rows) {
         expect(addRow(draft)).toBe(true);
      }

      expect(addRow(draft)).toBe(false);

      while(draft.columns.length < RICH_TITLE_CAPS.columns) {
         expect(addColumn(draft)).toBe(true);
      }

      expect(addColumn(draft)).toBe(false);

      const c = at(draft, 0, 0);

      for(let i = 0; i < 12; i++) {
         c.runs.push(run("x" + i, "v"));
      }

      expect(c.runs.length).toBe(13);
      expect(addText(draft, { cell: c, run: c.runs[0] })).toBeNull();
      expect(moveRun(draft, c, c.runs[1], 1)).toBe(true);
      deleteRun(draft, c, c.runs[0]);
      expect(c.runs.length).toBe(12);
      expect(capMessage("rows")).toBe("_#(js:A title can have at most 6 rows.)");
      expect(capMessage("columns")).toBe("_#(js:A title can have at most 4 columns.)");
      expect(capMessage("runs")).toBe("_#(js:A cell can have at most 12 text runs.)");
   });

   it("refuses a move into a cell at the cap", () => {
      const draft = fixture();
      const target = at(draft, 0, 1);

      for(let i = 0; i < 10; i++) {
         target.runs.push(run("x" + i, "v"));
      }

      expect(target.runs.length).toBe(11);
      expect(moveRun(draft, at(draft, 0, 0), at(draft, 0, 0).runs[0], 1)).toBe(true);
      expect(target.runs.length).toBe(12);
      expect(canMoveRun(draft, at(draft, 1, 0), at(draft, 1, 0).runs[0], -1)).toBe(false);
   });

   it("deleting a row shortens crossing spans and shifts later rows", () => {
      const draft = fixture();
      draft.rows.push({ height: 0, vAlign: "BASELINE" });
      draft.cells.push(cell(2, 0, [run("r7", "z")]));
      at(draft, 0, 0).rowSpan = 2;
      deleteRow(draft, 1);
      expect(draft.rows.length).toBe(2);
      expect(at(draft, 0, 0).rowSpan).toBe(1);
      expect(at(draft, 1, 0).runs[0].id).toBe("r7");
      expect(draft.cells.some(c => c.runs.some(r => r.id === "r3"))).toBe(false);
   });

   it("deleting a column removes the cells that start in it", () => {
      const draft = fixture();
      draft.columns.push({ width: "AUTO", align: "START" });
      draft.cells.push(cell(0, 2, [run("r7", "z")]));
      at(draft, 0, 0).colSpan = 2;
      deleteColumn(draft, 1);
      expect(draft.columns.length).toBe(2);
      expect(at(draft, 0, 0).colSpan).toBe(1);
      expect(at(draft, 0, 1).runs[0].id).toBe("r7");
      expect(draft.cells.some(c => c.runs.some(r => r.id === "r2"))).toBe(false);
   });

   it("seeds a plain title as one run called title", () => {
      const draft = draftFromPlain("=a");
      expect(draft.columns).toEqual([{ width: "FILL", align: "START" }]);
      expect(draft.rows).toEqual([{ height: 0, vAlign: "BASELINE" }]);
      expect(draft.cells.length).toBe(1);
      expect(draft.cells[0].runs[0].id).toBe("title");
      expect(draft.cells[0].runs[0].value).toBe("=a");
      expect(draft.runIdMark).toBe(0);
   });
});
