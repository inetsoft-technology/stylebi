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
   addColumn, addKey, addRow, addRun, addText, canMoveRun, capMessage, convertRun, coveringCell,
   deleteColumn, deleteRow,
   deleteRun, draftFromPlain, ensureRunNames, hasKey, insertSeriesDot, maxColSpan, maxRowSpan,
   moveRun, moveRunToColumn, newRunId, PROGRESS_BAR, PROGRESS_DEFAULT_FILL, RICH_TITLE_CAPS,
   rowEntries, rowTargetColumn, runLabel, runNameError, showsSeriesDot, spansFillColumn,
   trimRunNames, unknownRunNames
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
   it("a symbol drops the plus sign flag, a badge or text keeps it", () => {
      const run: any = { type: "badge", id: "r1", value: "1", signed: true };
      convertRun(run, "text");
      expect(run.signed).toBe(true);
      convertRun(run, "badge");
      expect(run.signed).toBe(true);
      convertRun(run, "symbol");
      expect("signed" in run).toBe(false);
   });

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

   it("tags the title run's label when the script sets the title", () => {
      const draft = fixture();
      draft.cells[1].runs[0].id = "title";
      draft.cells[2].runs[0].type = "badge";
      draft.cells[2].runs[0].id = "titlex";
      const plain = rowEntries(draft).flatMap(e => e.runs.map(r => r.label));
      expect(plain.some(l => l.includes("set by script"))).toBe(false);
      expect(rowEntries(draft, false).flatMap(e => e.runs.map(r => r.label))).toEqual(plain);
      const tagged = rowEntries(draft, true).flatMap(e => e.runs);
      const labelOf = (id: string) => tagged.find(r => r.run.id === id).label;
      expect(labelOf("title")).toBe(
         "_#(js:Col) 2 · _#(js:Text) \"2026\" · _#(js:set by script)");
      expect(labelOf("r1")).not.toContain("set by script");
      expect(labelOf("titlex")).not.toContain("set by script");
   });

   it("tags a badge title run too", () => {
      const draft = fixture();
      draft.cells[0].runs[0].id = "title";
      draft.cells[0].runs[0].type = "badge";
      const label = rowEntries(draft, true)[0].runs[0].label;
      expect(label.endsWith(" · _#(js:set by script)")).toBe(true);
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
      expect(at(draft, 1, 0).runs.length).toBe(3);
      expect(at(draft, 1, 1).runs).toEqual([added]);
   });

   it("rowTargetColumn prefers an empty column over a filled one", () => {
      const draft = fixture();
      deleteRun(draft, at(draft, 1, 1), at(draft, 1, 1).runs[0]);
      expect(rowTargetColumn(draft, 1)).toBe(1);
      expect(rowTargetColumn(draft, 0)).toBe(0);
   });

   it("rowTargetColumn falls back to the first uncovered column when all are filled", () => {
      const draft = fixture();
      expect(rowTargetColumn(draft, 1)).toBe(0);
      at(draft, 0, 0).rowSpan = 2;
      expect(rowTargetColumn(draft, 1)).toBe(1);
      at(draft, 0, 0).colSpan = 2;
      expect(rowTargetColumn(draft, 1)).toBe(-1);
   });

   it("addRun with a row puts the run in the empty column", () => {
      const draft = fixture();
      deleteRun(draft, at(draft, 1, 1), at(draft, 1, 1).runs[0]);
      const added = addRun(draft, { row: 1 }, "text");
      expect(at(draft, 1, 1).runs).toEqual([added]);
      expect(at(draft, 1, 0).runs.length).toBe(3);
      expect(added.spaceBefore).toBeFalsy();
   });

   it("a new text run after a text run gets space before", () => {
      const draft = fixture();
      const c = at(draft, 0, 0);
      const added = addRun(draft, { cell: c, run: c.runs[0] }, "text");
      expect(added.spaceBefore).toBe(true);
      const viaRow = addRun(draft, { row: 0 }, "text");
      expect(viaRow.spaceBefore).toBe(true);
      expect(at(draft, 0, 0).runs.length).toBe(3);
   });

   it("a new text run after a symbol or badge, or alone, gets no space before", () => {
      const draft = fixture();
      const c = at(draft, 0, 0);
      c.runs[0].type = "symbol";
      expect(addRun(draft, { cell: c, run: c.runs[0] }, "text").spaceBefore).toBeFalsy();
      c.runs[0].type = "badge";
      expect(addRun(draft, { cell: c, run: c.runs[0] }, "text").spaceBefore).toBeFalsy();
      deleteRun(draft, at(draft, 1, 1), at(draft, 1, 1).runs[0]);
      expect(addRun(draft, { row: 1 }, "text").spaceBefore).toBeFalsy();
   });

   it("a new symbol or badge never gets space before", () => {
      const draft = fixture();
      const c = at(draft, 0, 0);
      expect(addRun(draft, { cell: c, run: c.runs[0] }, "symbol").spaceBefore).toBeFalsy();
      expect(addRun(draft, { cell: c, run: c.runs[0] }, "badge").spaceBefore).toBeFalsy();
      expect(addRun(draft, { row: 0 }, "badge").spaceBefore).toBeFalsy();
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
      expect(capMessage("runs")).toBe("_#(js:A cell can have at most 12 runs.)");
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

   it("a cell keeps its alignment through row and column deletes", () => {
      const draft = fixture();
      const own = at(draft, 1, 1);
      own.align = "END";
      own.vAlign = "CENTER";
      deleteRow(draft, 0);
      deleteColumn(draft, 0);
      expect(at(draft, 0, 0)).toBe(own);
      expect(own.align).toBe("END");
      expect(own.vAlign).toBe("CENTER");
   });

   it("deleteColumn shifting a cell with its own End keeps End", () => {
      const draft = fixture();
      draft.columns.push({ width: "AUTO", align: "START" });
      const own = cell(0, 2, [run("r7", "z")]);
      own.align = "END";
      draft.cells.push(own);
      deleteColumn(draft, 0);
      expect(own.col).toBe(1);
      expect(own.align).toBe("END");
   });

   it("moving a centred cell's only run to an empty column leaves the new cell Auto", () => {
      const draft = fixture();
      draft.columns.push({ width: "AUTO", align: "START" });
      const only = at(draft, 0, 1);
      only.align = "CENTER";
      only.vAlign = "END";
      expect(moveRunToColumn(draft, only, only.runs[0], 2)).toBe(true);
      expect(draft.cells.includes(only)).toBe(false);
      const created = at(draft, 0, 2);
      expect(created.align == null).toBe(true);
      expect(created.vAlign == null).toBe(true);
      expect("align" in created).toBe(false);
   });

   it("moving a run into an existing cell keeps that cell's values", () => {
      const draft = fixture();
      const target = at(draft, 0, 0);
      target.align = "CENTER";
      target.vAlign = "END";
      const source = at(draft, 0, 1);
      source.align = "START";
      expect(moveRunToColumn(draft, source, source.runs[0], 0)).toBe(true);
      expect(target.align).toBe("CENTER");
      expect(target.vAlign).toBe("END");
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

   it("addRunAddsAnAutoSymbol", () => {
      const draft = fixture();
      const added = addRun(draft, { cell: at(draft, 0, 0), run: at(draft, 0, 0).runs[0] },
                           "symbol");
      expect(added.type).toBe("symbol");
      expect(added.shape).toBe("AUTO");
      expect(added.value).toBe("");
      expect(added.driver).toBeNull();
      expect(added.id).toBe("r7");
      expect(at(draft, 0, 0).runs[1]).toBe(added);
   });

   it("addRunAddsANeutralBadge", () => {
      const draft = fixture();
      const added = addRun(draft, { row: 0 }, "badge");
      expect(added.type).toBe("badge");
      expect(added.value).toBe("Badge");
      expect(added.shape).toBeNull();
      expect(added.foreground).toBeNull();
      expect(added.background).toBeNull();
      expect(added.id).toBe("r7");
   });

   it("theCapCountsEveryKind", () => {
      const draft = fixture();
      const c = at(draft, 0, 0);
      c.runs = [];

      for(let i = 0; i < 6; i++) {
         c.runs.push(run("t" + i, "v"));
      }

      for(let i = 0; i < 3; i++) {
         const symbol = run("s" + i, "");
         symbol.type = "symbol";
         symbol.shape = "AUTO";
         const badge = run("b" + i, "v");
         badge.type = "badge";
         c.runs.push(symbol, badge);
      }

      expect(c.runs.length).toBe(12);
      expect(addRun(draft, { cell: c, run: c.runs[0] }, "text")).toBeNull();
      expect(addRun(draft, { cell: c, run: c.runs[0] }, "symbol")).toBeNull();
      expect(addRun(draft, { cell: c, run: c.runs[0] }, "badge")).toBeNull();
      expect(addRun(draft, { row: 0 }, "badge")).toBeNull();
      expect(c.runs.length).toBe(12);
   });

   describe("progress run", () => {
      it("addRunAddsAProgressBarWithItsDefaults", () => {
         const draft = fixture();
         const added = addRun(draft, { row: 0 }, "progress");
         expect(added).toEqual({
            type: "progress", id: "r7", name: "progress1", value: "", target: "", nullText: null, format: null,
            font: null, foreground: null, breakBefore: false, barWidth: 0, barHeight: 8,
            track: null, driver: null, highlights: null, hideWhenEmpty: false
         });
         expect(at(draft, 0, 0).runs).toContain(added);
      });

      it("aProgressBarGetsNoSpaceBeforeButTheTextAfterItDoes", () => {
         const draft = fixture();
         const c = at(draft, 0, 0);
         const added = addRun(draft, { cell: c, run: c.runs[0] }, "progress");
         expect(c.runs[1]).toBe(added);
         expect(added.spaceBefore).toBeUndefined();
         const text = addRun(draft, { cell: c, run: added }, "text");
         expect(text.spaceBefore).toBe(true);
      });

      it("aTextRunAddedAfterABarGetsSpaceBefore", () => {
         const draft = fixture();
         const c = at(draft, 0, 0);
         const bar = addRun(draft, { cell: c, run: c.runs[0] }, "progress");
         const viaRun = addRun(draft, { cell: c, run: bar }, "text");
         expect(c.runs[2]).toBe(viaRun);
         expect(viaRun.spaceBefore).toBe(true);

         const last = addRun(draft, { cell: c, run: viaRun }, "progress");
         expect(c.runs[c.runs.length - 1]).toBe(last);
         const viaRow = addRun(draft, { row: 0 }, "text");
         expect(c.runs[c.runs.length - 1]).toBe(viaRow);
         expect(viaRow.spaceBefore).toBe(true);
      });

      it("aRunAfterASymbolOrBadgeOrANonTextRunAfterABarGetsNoSpaceBefore", () => {
         const draft = fixture();
         const c = at(draft, 0, 0);
         c.runs[0].type = "symbol";
         expect(addRun(draft, { cell: c, run: c.runs[0] }, "text").spaceBefore).toBeFalsy();
         c.runs[0].type = "badge";
         expect(addRun(draft, { cell: c, run: c.runs[0] }, "text").spaceBefore).toBeFalsy();

         c.runs[0].type = "progress";

         for(const type of ["symbol", "badge", "progress", "key"] as const) {
            const added = addRun(draft, { cell: c, run: c.runs[0] }, type);
            expect(c.runs[1]).toBe(added);
            expect(added.spaceBefore).toBeFalsy();
         }
      });

      it("theBoardSequenceSpacesOnlyTheTextAfterTheBar", () => {
         const draft: RichTitleDraft = {
            columns: [{ width: "FILL", align: "START" }],
            rows: [{ height: 0, vAlign: "BASELINE" }],
            cells: [],
            runIdMark: 0
         };
         const percent = addRun(draft, { row: 0 }, "text");
         percent.value = "72%";
         const c = at(draft, 0, 0);
         const bar = addRun(draft, { cell: c, run: percent }, "progress");
         const target = addRun(draft, { cell: c, run: bar }, "text");
         target.value = "Target $3.2M";

         expect(c.runs.map(r => r.type)).toEqual(["text", "progress", "text"]);
         expect(c.runs.filter(r => r.spaceBefore).map(r => r.value)).toEqual(["Target $3.2M"]);
         expect(target.spaceBefore).toBe(true);
      });

      it("aProgressBarCountsTowardTheCellCap", () => {
         const draft = fixture();
         const c = at(draft, 0, 0);
         c.runs = Array.from({ length: 11 }, (_, i) => run("c" + i, "v"));
         const bar = addRun(draft, { cell: c, run: c.runs[10] }, "progress");
         expect(bar).not.toBeNull();
         expect(c.runs.length).toBe(12);
         expect(addRun(draft, { cell: c, run: c.runs[0] }, "progress")).toBeNull();
         expect(addRun(draft, { cell: c, run: c.runs[0] }, "text")).toBeNull();
         expect(c.runs.length).toBe(12);
      });

      it("runLabelNamesAProgressBarAndItsValue", () => {
         const bar = run("p", "=Text1.value");
         bar.type = "progress";
         expect(runLabel(bar, 0)).toBe("_#(js:Col) 1 · _#(js:richTitle.run.progress) \"=Text1.value\"");
         bar.value = "y".repeat(40);
         expect(runLabel(bar, 2)).toBe(`_#(js:Col) 3 · _#(js:richTitle.run.progress) "${"y".repeat(30)}…"`);
         bar.value = null;
         expect(runLabel(bar, 0)).toBe("_#(js:Col) 1 · _#(js:richTitle.run.progress) \"\"");
      });

      it("theDefaultFillIsTheModernBluePair", () => {
         expect(PROGRESS_DEFAULT_FILL).toEqual({ light: "#0490ff", dark: "#4fa5ff" });
      });

      it("theBarSizesMatchTheServer", () => {
         expect(PROGRESS_BAR).toEqual({
            fixedWidth: 96, minWidth: 16, maxWidth: 1000, height: 8, minHeight: 2, maxHeight: 16
         });
      });
   });

   it("convertingIntoABadgeClearsItsColours", () => {
      const r = run("a", "v");
      r.foreground = "tone:good";
      convertRun(r, "badge");
      expect(r.type).toBe("badge");
      expect(r.foreground).toBeNull();
      expect(r.background).toBeNull();
   });

   it("convertingOutOfABadgeKeepsItsTextColour", () => {
      const r = run("a", "v");
      r.type = "badge";
      r.foreground = "#123456";
      r.background = "tone:bad";
      convertRun(r, "text");
      expect(r.type).toBe("text");
      expect(r.foreground).toBe("#123456");
      expect(r.background).toBeNull();
   });

   it("textAndSymbolKeepTheirColour", () => {
      const r = run("a", "v");
      r.foreground = "tone:good";
      convertRun(r, "symbol");
      expect(r.type).toBe("symbol");
      expect(r.foreground).toBe("tone:good");
      expect(r.shape).toBe("AUTO");
      convertRun(r, "text");
      expect(r.foreground).toBe("tone:good");
   });

   it("switchingBackRestoresTheTextFields", () => {
      const r = run("keep", "Revenue");
      r.nullText = "n/a";
      r.format = { format: "DECIMAL_FORMAT", formatSpec: "0.0" } as any;
      const format = r.format;
      convertRun(r, "symbol");
      convertRun(r, "text");
      expect(r.id).toBe("keep");
      expect(r.value).toBe("Revenue");
      expect(r.nullText).toBe("n/a");
      expect(r.format).toBe(format);
   });

   it("aSymbolsShapeBecomesTheBadgesLeadingSymbol", () => {
      const r = run("a", "v");
      r.type = "symbol";
      r.shape = "UP";
      convertRun(r, "badge");
      expect(r.shape).toBe("UP");
      convertRun(r, "symbol");
      expect(r.shape).toBe("UP");
      r.type = "badge";
      r.shape = null;
      convertRun(r, "symbol");
      expect(r.shape).toBe("AUTO");
      convertRun(r, "symbol");
      expect(r.type).toBe("symbol");
   });

   it("runLabelNamesTheKind", () => {
      const s = run("s", "");
      s.type = "symbol";
      s.shape = "AUTO";
      const b = run("b", "12.4%");
      b.type = "badge";
      expect(runLabel(s, 0)).toBe("_#(js:Col) 1 · _#(js:Symbol) _#(js:Auto)");
      expect(runLabel(b, 1)).toBe("_#(js:Col) 2 · _#(js:Badge) \"12.4%\"");
      s.shape = "DOWN";
      expect(runLabel(s, 0)).toBe("_#(js:Col) 1 · _#(js:Symbol) _#(js:richTitle.shape.down)");
      s.shape = "INFO";
      expect(runLabel(s, 0)).toBe("_#(js:Col) 1 · _#(js:Symbol) _#(js:Info)");
   });

   it("insertSeriesDot respects the cap and never doubles", () => {
      const draft = fixture();
      const c = at(draft, 1, 0);
      const r = c.runs[1];
      r.foreground = "series:f=Region;v=East";
      r.hideWhenEmpty = true;
      r.breakBefore = true;
      expect(showsSeriesDot(c, r)).toBe(true);
      expect(insertSeriesDot(draft, c, r)).toBe(true);
      const dot = c.runs[1];
      expect(c.runs.map(x => x.id)).toEqual(["r3", "r7", "r4", "r5"]);
      expect(dot.type).toBe("symbol");
      expect(dot.shape).toBe("DOT");
      expect(dot.foreground).toBe("series:f=Region;v=East");
      expect(dot.hideWhenEmpty).toBe(true);
      expect(dot.driver).toBeNull();
      expect(dot.background).toBeNull();
      expect(dot.value).toBe("");
      expect(dot.breakBefore).toBe(true);
      expect(r.breakBefore).toBe(false);
      expect(draft.runIdMark).toBe(7);
      expect(showsSeriesDot(c, r)).toBe(false);
      expect(insertSeriesDot(draft, c, r)).toBe(false);
      expect(c.runs.length).toBe(4);
      expect(draft.runIdMark).toBe(7);

      // a dot of another series does not count
      dot.foreground = "series:f=Region;v=West";
      expect(showsSeriesDot(c, r)).toBe(true);

      const full = at(draft, 0, 0);
      full.runs = Array.from({ length: 12 }, (_, i) => run("f" + i, "v"));
      full.runs[3].foreground = "series:m=Sum%28Sales%29";
      expect(insertSeriesDot(draft, full, full.runs[3])).toBe(false);
      expect(full.runs.length).toBe(12);
   });

   it("insertSeriesDot gives the dot the run's font", () => {
      const draft = fixture();
      const c = at(draft, 1, 0);
      const r = c.runs[1];
      r.foreground = "series:f=Region;v=East";
      r.font = { fontFamily: "Roboto", fontSize: "14", fontStyle: "normal", fontUnderline: "",
                 fontStrikethrough: "", fontWeight: "bold" };
      expect(insertSeriesDot(draft, c, r)).toBe(true);
      const dot = c.runs[1];
      expect(dot.font).toEqual(r.font);
      expect(dot.font).not.toBe(r.font);

      const plain = at(draft, 0, 0).runs[0];
      plain.foreground = "series:f=Region;v=West";
      plain.font = null;
      expect(insertSeriesDot(draft, at(draft, 0, 0), plain)).toBe(true);
      expect(at(draft, 0, 0).runs[0].font).toBeNull();
   });

   it("showsSeriesDot only under a text run with a series colour", () => {
      const r = run("a", "v");
      const c = cell(0, 0, [r]);
      expect(showsSeriesDot(c, r)).toBe(false);
      r.foreground = "tone:good";
      expect(showsSeriesDot(c, r)).toBe(false);
      r.foreground = "#123456";
      expect(showsSeriesDot(c, r)).toBe(false);
      r.foreground = "series:m=Sum%28Sales%29";
      expect(showsSeriesDot(c, r)).toBe(true);
      r.type = "symbol";
      r.shape = "DOT";
      expect(showsSeriesDot(c, r)).toBe(false);
      r.type = "badge";
      expect(showsSeriesDot(c, r)).toBe(false);
   });

   it("convertRun drops tooltip and a badge's series", () => {
      const r = run("a", "v");
      r.type = "symbol";
      r.shape = "INFO";
      r.tooltip = "About it";
      convertRun(r, "text");
      expect(r.tooltip).toBeNull();

      const b = run("b", "v");
      b.type = "symbol";
      b.shape = "INFO";
      b.tooltip = "About it";
      convertRun(b, "badge");
      expect(b.tooltip).toBeNull();
      // an info symbol never leads a badge
      expect(b.shape).toBeNull();

      const s = run("s", "v");
      s.foreground = "series:f=Region;v=East";
      convertRun(s, "symbol");
      expect(s.foreground).toBe("series:f=Region;v=East");
      convertRun(s, "text");
      expect(s.foreground).toBe("series:f=Region;v=East");
      convertRun(s, "badge");
      expect(s.foreground).toBeNull();
   });

   it("convertingKeepsTheRules", () => {
      const r = run("r", "x");
      r.highlights = [{ name: "a", conditions: [], foreground: "tone:bad", background: null,
                        font: null }];
      r.hideWhenEmpty = true;
      r.polarity = "HIGHER_BETTER";
      r.showStateWord = true;
      r.leadingDriver = "=d";
      convertRun(r, "badge");
      convertRun(r, "text");
      expect(r.highlights.length).toBe(1);
      expect(r.hideWhenEmpty).toBe(true);
      expect(r.polarity).toBe("HIGHER_BETTER");
      expect(r.showStateWord).toBe(true);
      expect(r.leadingDriver).toBe("=d");
   });

   it("convertRun clears valueRun when a text run becomes a badge or a symbol", () => {
      const r = run("r1", "x");
      r.valueRun = true;
      convertRun(r, "text");
      expect(r.valueRun).toBe(true);
      convertRun(r, "badge");
      expect(r.valueRun).toBe(false);

      const s = run("r2", "y");
      s.valueRun = true;
      convertRun(s, "symbol");
      expect(s.valueRun).toBe(false);
   });

   it("spansFillColumn tells whether a cell reaches a FILL column", () => {
      const d = fixture();
      d.columns = [{ width: "AUTO", align: "START" }, { width: "FILL", align: "START" }];
      const auto = cell(0, 0, []);
      const fill = cell(0, 1, []);
      const both = cell(0, 0, []);
      both.colSpan = 2;
      expect(spansFillColumn(d, auto)).toBe(false);
      expect(spansFillColumn(d, fill)).toBe(true);
      expect(spansFillColumn(d, both)).toBe(true);
   });

   function threeColumns(): RichTitleDraft {
      const draft = fixture();
      draft.columns.push({ width: "AUTO", align: "END" });
      return draft;
   }

   it("addKeyWithNothingSelectedAddsASpanningBottomRow", () => {
      const draft = threeColumns();
      const key = addKey(draft, null);
      expect(draft.rows.length).toBe(3);
      expect(draft.rows[2]).toEqual({ height: 0, vAlign: "BASELINE" });
      const target = at(draft, 2, 0);
      expect(target.colSpan).toBe(3);
      expect(target.rowSpan).toBe(1);
      expect(target.runs).toEqual([key]);
      expect(key).toEqual({
         type: "key", id: "r7", name: "legend1", value: "", nullText: null, format: null, font: null,
         foreground: null, breakBefore: false
      });
      expect(draft.cells.filter(c => c.row === 2).length).toBe(1);
   });

   it("addKeyWithNothingSelectedNeedsRoomForARow", () => {
      const draft = threeColumns();

      while(draft.rows.length < RICH_TITLE_CAPS.rows) {
         draft.rows.push({ height: 0, vAlign: "BASELINE" });
      }

      expect(addKey(draft, null)).toBeNull();
      expect(draft.rows.length).toBe(RICH_TITLE_CAPS.rows);
      expect(draft.runIdMark).toBe(6);
   });

   it("addKeyInARowTakesTheFirstEmptyColumn", () => {
      const draft = threeColumns();
      const key = addKey(draft, { row: 0 });
      expect(key.type).toBe("key");
      expect(at(draft, 0, 2).runs).toEqual([key]);
      expect(at(draft, 0, 0).runs.length).toBe(1);
      expect(at(draft, 0, 1).runs.length).toBe(1);
   });

   it("addKeyAfterARun", () => {
      const draft = fixture();
      const target = at(draft, 1, 0);
      const key = addKey(draft, { cell: target, run: target.runs[0] });
      expect(target.runs.map(r => r.id)).toEqual(["r3", "r7", "r4", "r5"]);
      expect(target.runs[1]).toBe(key);
      expect(key.spaceBefore).toBeUndefined();
      expect(draft.rows.length).toBe(2);
   });

   it("oneKeyPerTitle", () => {
      const draft = fixture();
      expect(hasKey(draft)).toBe(false);
      expect(addKey(draft, { row: 1 })).not.toBeNull();
      expect(hasKey(draft)).toBe(true);
      expect(addKey(draft, null)).toBeNull();
      expect(addKey(draft, { row: 0 })).toBeNull();
      expect(addKey(draft, { cell: at(draft, 0, 0), run: at(draft, 0, 0).runs[0] })).toBeNull();
      expect(draft.rows.length).toBe(2);
      expect(draft.runIdMark).toBe(7);

      const loaded = fixture();
      at(loaded, 0, 1).runs[0].type = "key";
      expect(hasKey(loaded)).toBe(true);
      expect(addKey(loaded, null)).toBeNull();
   });

   it("keyCountsTowardTheCellCap", () => {
      const draft = fixture();
      const c = at(draft, 0, 0);
      c.runs = Array.from({ length: 11 }, (_, i) => run("c" + i, "v"));
      const key = addKey(draft, { cell: c, run: c.runs[10] });
      expect(key).not.toBeNull();
      expect(c.runs.length).toBe(12);
      expect(c.runs[11]).toBe(key);
      expect(addRun(draft, { cell: c, run: c.runs[0] }, "text")).toBeNull();

      const full = fixture();
      const f = at(full, 0, 0);
      f.runs = Array.from({ length: 12 }, (_, i) => run("c" + i, "v"));
      expect(addKey(full, { cell: f, run: f.runs[0] })).toBeNull();
      expect(f.runs.length).toBe(12);
   });

   it("runLabelNamesTheKey", () => {
      const k = run("k", "");
      k.type = "key";
      expect(runLabel(k, 0)).toBe("_#(js:Col) 1 · _#(js:Legend)");
   });

   describe("run names", () => {
      const names = (draft: RichTitleDraft) =>
         draft.cells.flatMap(c => c.runs.map(r => r.name));

      function named(...list: (string | null | undefined)[]): RichTitleDraft {
         const draft = fixture();
         const runs = draft.cells.flatMap(c => c.runs);
         list.forEach((name, i) => runs[i].name = name);
         return draft;
      }

      it("names the run of a plain title 'title'", () => {
         expect(draftFromPlain("Sales").cells[0].runs[0].name).toBe("title");
      });

      it("fills missing names in reading order", () => {
         const draft = fixture();
         draft.cells.reverse();
         draft.cells[0].runs[0].type = "badge";
         ensureRunNames(draft);
         const byId = new Map(draft.cells.flatMap(c => c.runs).map(r => [r.id, r.name]));
         expect(["r1", "r2", "r3", "r4", "r5", "r6"].map(id => byId.get(id)))
            .toEqual(["text1", "text2", "text3", "text4", "text5", "badge1"]);
      });

      it("uses each kind's prefix", () => {
         const draft = fixture();
         const runs = draft.cells.flatMap(c => c.runs);
         runs[1].type = "symbol";
         runs[2].type = "badge";
         runs[3].type = "key";
         runs[4].type = "progress";
         runs[5].type = "progress";
         ensureRunNames(draft);
         expect(names(draft)).toEqual(
            ["text1", "symbol1", "badge1", "legend1", "progress1", "progress2"]);
      });

      it("keeps given names and takes the first free number", () => {
         const draft = named(null, "text1", "text3", undefined, "Text2", null);
         ensureRunNames(draft);
         expect(names(draft)).toEqual(["text2", "text1", "text3", "text4", "Text2", "text5"]);
      });

      it("treats a name another kind holds as used", () => {
         const draft = named(null, "text1", "a", "b", "c", "d");
         draft.cells[1].runs[0].type = "badge";
         ensureRunNames(draft);
         expect(draft.cells[0].runs[0].name).toBe("text2");
      });

      it("leaves a name the author blanked", () => {
         const draft = named("", "  ");
         ensureRunNames(draft);
         expect(names(draft).slice(0, 2)).toEqual(["", "  "]);
      });

      it("names the run with id title, unless the name is taken", () => {
         const draft = fixture();
         draft.cells[2].runs[1].id = "title";
         ensureRunNames(draft);
         expect(draft.cells[2].runs[1].name).toBe("title");

         const taken = named("title");
         taken.cells[2].runs[1].id = "title";
         ensureRunNames(taken);
         expect(taken.cells[2].runs[1].name).toBe("text3");
      });

      it("an added run gets the first free name of its kind", () => {
         const draft = named("a", "text1", "b", "c", "d", "e");
         const after = { cell: draft.cells[0], run: draft.cells[0].runs[0] };
         expect(addRun(draft, after, "text").name).toBe("text2");
         expect(addRun(draft, { row: 1 }, "badge").name).toBe("badge1");
         expect(addRun(draft, { row: 1 }, "symbol").name).toBe("symbol1");
         expect(addRun(draft, { row: 1 }, "symbol").name).toBe("symbol2");
         expect(addRun(draft, after, "progress").name).toBe("progress1");
         expect(addRun(draft, { row: 0 }, "progress").name).toBe("progress2");
      });

      it("an added legend is named, on a new row or beside a run", () => {
         expect(addKey(fixture(), null).name).toBe("legend1");
         expect(addKey(fixture(), { row: 0 }).name).toBe("legend1");
      });

      it("a series dot gets its own name", () => {
         const draft = named("delta", "b", "c", "d", "e", "f");
         const target = draft.cells[0].runs[0];
         target.foreground = "series:m=Sales";
         expect(insertSeriesDot(draft, draft.cells[0], target)).toBe(true);
         expect(draft.cells[0].runs.map(r => r.name)).toEqual(["symbol1", "delta"]);
      });

      it("changing the type or the place keeps the name", () => {
         const draft = named("delta", "b", "c", "d", "e", "f");
         const target = draft.cells[0].runs[0];
         convertRun(target, "badge");
         expect(target.name).toBe("delta");
         expect(moveRun(draft, draft.cells[0], target, 1)).toBe(true);
         expect(target.name).toBe("delta");
         expect(moveRunToColumn(draft, at(draft, 0, 1), target, 0)).toBe(true);
         expect(target.name).toBe("delta");
      });

      it("reports a blank name and both holders of a duplicate", () => {
         const draft = named("delta", " delta", "", "  ", "Delta", "ok");
         const errors = draft.cells.flatMap(c => c.runs).map(r => runNameError(draft, r));
         const blank = "_#(js:richTitle.name.blank)";
         const duplicate = "_#(js:richTitle.name.duplicate)";
         expect(errors).toEqual([duplicate, duplicate, blank, blank, null, null]);
      });

      it("a name the server left out is no error", () => {
         const draft = named(null, undefined);
         expect(runNameError(draft, draft.cells[0].runs[0])).toBeNull();
         expect(runNameError(draft, draft.cells[1].runs[0])).toBeNull();
      });

      it("trims every name and leaves a missing one", () => {
         const draft = named(" a ", null, "b c ");
         trimRunNames(draft);
         expect(names(draft).slice(0, 3)).toEqual(["a", null, "b c"]);
      });

      it("lists the script's names that no run has, compared exactly", () => {
         const draft = named("delta", "goal ", "c", "d", "e", "f");
         expect(unknownRunNames(draft, ["delta", "Delta", "goal", " delta", "x"]))
            .toEqual(["Delta", " delta", "x"]);
         expect(unknownRunNames(draft, null)).toEqual([]);
         expect(unknownRunNames(draft, undefined)).toEqual([]);
      });
   });
});
