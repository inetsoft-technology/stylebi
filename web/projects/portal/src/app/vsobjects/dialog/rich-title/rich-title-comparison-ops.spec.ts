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
import {
   RichTitleCellDraft, RichTitleComparison, RichTitleDraft, RichTitleRunDraft
} from "./rich-title-draft";
import { addComparisonRun, comparisonReason } from "./rich-title-comparison-ops";
import { isUneditedPair } from "./rich-title-rule-ops";

function text(id: string): RichTitleRunDraft {
   return {
      type: "text", id, name: id, value: "Sales", nullText: null, format: null, font: null,
      foreground: null, breakBefore: false
   };
}

function draftOf(runs: RichTitleRunDraft[]): RichTitleDraft {
   const cell: RichTitleCellDraft = {
      row: 0, col: 0, rowSpan: 1, colSpan: 1, hideWhenNarrow: false, box: null, runs
   };
   return {
      columns: [{ width: "FILL", align: "START" }], rows: [{ height: 0, vAlign: "BASELINE" }],
      cells: [cell], runIdMark: 0
   };
}

function format(spec: string): any {
   return { type: "inetsoft.web.adhoc.model.FormatInfoModel", format: "DecimalFormat",
            formatSpec: spec };
}

const comparison: RichTitleComparison = {
   available: true, reason: null, labelValue: "=server.label",
   measures: [{
      name: "Sum(Sales)", label: "Sales", changeValue: "=server.change",
      percentValue: "=server.percent", changeFormat: format("$#,##0"),
      percentFormat: format("#,##0.0%")
   }]
};

describe("rich title comparison ops", () => {
   it("adds the label as a text run that hides when missing", () => {
      const draft = draftOf([text("a"), text("b")]);
      const cell = draft.cells[0];
      const run = addComparisonRun(draft, { cell, run: cell.runs[0] }, comparison,
                                   { kind: "label", measure: null });
      expect(cell.runs.map(r => r.id)).toEqual(["a", run.id, "b"]);
      expect(run).toEqual({
         type: "text", id: "r1", name: "text1", value: "=server.label", nullText: null,
         format: null, font: null, foreground: null, breakBefore: false, spaceBefore: true,
         hideWhenEmpty: true
      });
      expect("signed" in run).toBe(false);
   });

   it("adds the badges with the server's value and format, an automatic arrow and the pair", () => {
      const draft = draftOf([text("a")]);
      const measure = comparison.measures[0];
      const change = addComparisonRun(draft, { row: 0 }, comparison, { kind: "change", measure });
      const percent = addComparisonRun(draft, { row: 0 }, comparison,
                                       { kind: "percentChange", measure });
      expect([change.value, percent.value]).toEqual(["=server.change", "=server.percent"]);
      expect(change.format).toEqual(measure.changeFormat);
      expect(percent.format).toEqual(measure.percentFormat);
      expect([change.name, percent.name]).toEqual(["badge1", "badge2"]);

      for(const run of [change, percent]) {
         expect(run.type).toBe("badge");
         expect(run.shape).toBe("AUTO");
         expect(run.driver).toBeNull();
         expect(run.leadingDriver).toBeUndefined();
         expect(run.signed).toBe(true);
         expect(run.hideWhenEmpty).toBe(true);
         expect(run.nullText).toBeNull();
         expect(run.polarity).toBe("HIGHER_BETTER");
         expect(isUneditedPair(run)).toBe(true);
      }
   });

   it("gives each badge its own copy of the format, and none for the default", () => {
      const draft = draftOf([text("a")]);
      const measure = comparison.measures[0];
      const run = addComparisonRun(draft, { row: 0 }, comparison, { kind: "change", measure });
      run.format.formatSpec = "0";
      expect(measure.changeFormat.formatSpec).toBe("$#,##0");
      const plain = addComparisonRun(draft, { row: 0 }, comparison,
         { kind: "change", measure: { ...measure, changeFormat: null } });
      expect(plain.format).toBeNull();
   });

   it("adds nothing to a full cell or for a badge without a measure", () => {
      const full = draftOf(Array.from({ length: 12 }, (_, i) => text("t" + i)));
      expect(addComparisonRun(full, { cell: full.cells[0], run: full.cells[0].runs[0] },
                              comparison, { kind: "label", measure: null })).toBeNull();
      const draft = draftOf([text("a")]);
      expect(addComparisonRun(draft, { row: 0 }, comparison,
                              { kind: "change", measure: null })).toBeNull();
      expect(draft.cells[0].runs.length).toBe(1);
   });

   it("says why there is nothing to offer", () => {
      const off = (reason: any): RichTitleComparison =>
         ({ available: false, reason, labelValue: null, measures: [] });
      expect(comparisonReason(comparison, true)).toBeNull();
      expect(comparisonReason(off("none"), true)).toBe("_#(js:richTitle.comparison.none)");
      expect(comparisonReason(off("invalid"), true)).toBe("_#(js:richTitle.comparison.invalid)");
      expect(comparisonReason(off("notApplied"), true))
         .toBe("_#(js:date.comparison.notApplied.chart)");
      expect(comparisonReason(off(null), true)).toBe("_#(js:shelf.tile.unavailable)");
      expect(comparisonReason(null, true)).toBe("_#(js:shelf.tile.unavailable)");
      expect(comparisonReason(null, false)).toBe("_#(js:Loading)");
   });
});
