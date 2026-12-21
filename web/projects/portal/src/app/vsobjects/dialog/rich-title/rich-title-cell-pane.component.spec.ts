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
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { ScriptPaneTreeModel } from "../../../widget/dialog/script-pane/script-pane-tree-model";
import { NumberStepperComponent } from "../../../widget/number-stepper/number-stepper.component";
import {
   RichTitleBoxPreview, RichTitleCellDraft, RichTitleDraft, RichTitleRunDraft
} from "./rich-title-draft";
import { RichTitleBoxHighlightPane } from "./rich-title-box-highlight-pane.component";
import { RichTitleCellPane } from "./rich-title-cell-pane.component";
import { addKey, addText, deleteRow, draftFromPlain } from "./rich-title-draft-ops";
import { RichTitleColorField } from "./rich-title-color-field.component";
import { TONES } from "./rich-title-test-tones";

function run(id: string): RichTitleRunDraft {
   return {
      type: "text", id, value: id, nullText: null, format: null, font: null, foreground: null,
      breakBefore: false
   };
}

function cell(row: number, col: number): RichTitleCellDraft {
   return {
      row, col, rowSpan: 1, colSpan: 1, hideWhenNarrow: false, box: null, runs: [run("r" + col)]
   };
}

function fixture(): RichTitleDraft {
   return {
      columns: [
         { width: "FILL", align: "START" }, { width: "AUTO", align: "END" },
         { width: "AUTO", align: "END" }
      ],
      rows: [{ height: 0, vAlign: "BASELINE" }, { height: 0, vAlign: "BASELINE" }],
      cells: [cell(0, 0), cell(0, 2), cell(1, 1)],
      runIdMark: 3
   };
}

describe("RichTitleCellPane", () => {
   let comp: ComponentFixture<RichTitleCellPane>;
   let pane: RichTitleCellPane;
   let draft: RichTitleDraft;
   let changed: number;

   function create(): void {
      draft = fixture();
      comp = TestBed.createComponent(RichTitleCellPane);
      pane = comp.componentInstance;
      pane.draft = draft;
      pane.cell = draft.cells[0];
      changed = 0;
      pane.changed.subscribe(() => changed++);
      comp.detectChanges();
   }

   function check(id: string, on: boolean): void {
      const box: HTMLInputElement = comp.nativeElement.querySelector("#" + id);
      box.checked = on;
      box.dispatchEvent(new Event("change"));
      comp.detectChanges();
   }

   function steppers(): NumberStepperComponent[] {
      return comp.debugElement.queryAll(By.directive(NumberStepperComponent))
         .map(d => d.componentInstance);
   }

   it("shows the cell band", () => {
      create();
      const band = comp.nativeElement.querySelector(".rich-title-scope");
      expect(band.querySelector(".rich-title-scope-title").textContent.trim())
         .toBe("_#(js:Cell)");
      expect(band.querySelector(".rich-title-scope-note").textContent.trim())
         .toBe("_#(js:row) 1, _#(js:column) 1 · _#(js:every run in this cell)");
   });

   it("nests the box settings under the Box check", () => {
      create();
      expect(comp.nativeElement.querySelector(".rich-title-kids")).toBeNull();
      check("rich-title-box", true);
      const kids = comp.nativeElement.querySelector("#rich-title-box")
         .closest(".form-check").nextElementSibling;
      expect(kids.classList.contains("rich-title-kids")).toBe(true);
      expect(kids.querySelector("#rich-title-radius")).not.toBeNull();
      expect(kids.querySelector("#rich-title-fill")).not.toBeNull();
   });

   it("turning the box on uses the defaults", () => {
      create();
      expect(comp.debugElement.query(By.directive(RichTitleColorField))).toBeNull();
      check("rich-title-box", true);
      expect(pane.cell.box).toEqual({
         background: null, foreground: null, radius: 0,
         padding: { top: 3, left: 8, bottom: 3, right: 8 }, fill: false
      });
      expect(comp.debugElement.queryAll(By.directive(RichTitleColorField)).length).toBe(2);
      expect(changed).toBe(1);
      check("rich-title-box", false);
      expect(pane.cell.box).toBeNull();
      expect(comp.debugElement.query(By.directive(RichTitleColorField))).toBeNull();
      expect(changed).toBe(2);
   });

   it("edits the box colours, radius and padding", () => {
      create();
      check("rich-title-box", true);
      const [background, text] = comp.debugElement.queryAll(By.directive(RichTitleColorField))
         .map(d => d.componentInstance as RichTitleColorField);
      expect(background.nullLabel).toBe("_#(js:None)");
      expect(text.nullLabel).toBe("_#(js:Inherit)");
      background.colorChange.emit("#ffeecc");
      text.colorChange.emit("#112233");
      expect(pane.cell.box.background).toBe("#ffeecc");
      expect(pane.cell.box.foreground).toBe("#112233");
      const [radius, top, right, bottom, left] = steppers();
      expect(radius.min).toBe(0);
      expect([top.min, right.min, bottom.min, left.min]).toEqual([0, 0, 0, 0]);
      radius.valueChange.emit(6);
      top.valueChange.emit(1);
      right.valueChange.emit(2);
      bottom.valueChange.emit(3);
      left.valueChange.emit(4);
      expect(pane.cell.box.radius).toBe(6);
      expect(pane.cell.box.padding).toEqual({ top: 1, left: 4, bottom: 3, right: 2 });
   });

   it("names each padding side under its stepper", () => {
      create();
      check("rich-title-box", true);
      const sides: HTMLElement[] = Array.from(
         comp.nativeElement.querySelectorAll(".rich-title-padding-grid .rich-title-padding-side"));
      expect(sides.map(s => s.querySelector(".rich-title-padding-caption").textContent.trim()))
         .toEqual(["_#(js:Top)", "_#(js:Right)", "_#(js:Bottom)", "_#(js:Left)"]);
      expect(sides.map(s => s.querySelector("number-stepper input").getAttribute("aria-label")))
         .toEqual(["_#(js:Top)", "_#(js:Right)", "_#(js:Bottom)", "_#(js:Left)"]);
   });

   it("box colours offer tones by role", () => {
      create();
      pane.tones = TONES;
      check("rich-title-box", true);
      const [background, text] = comp.debugElement.queryAll(By.directive(RichTitleColorField))
         .map(d => d.componentInstance as RichTitleColorField);
      expect(background.role).toBe("background");
      expect(text.role).toBe("text");
      expect(background.tones).toBe(TONES);
      expect(text.tones).toBe(TONES);
   });

   it("box colours seed custom with what the cell shows", () => {
      const customOf = (index: number) => Array.from<HTMLButtonElement>(
         comp.nativeElement.querySelectorAll("rich-title-color-field")[index]
            .querySelectorAll("button"))
         .find(b => b.textContent.trim() === "_#(js:Custom colour)…");
      create();
      pane.tones = TONES;
      pane.dark = true;
      pane.titleInk = "#e6e1e5";
      pane.laneBackground = "#313034";
      check("rich-title-box", true);
      const [background, text] = comp.debugElement.queryAll(By.directive(RichTitleColorField))
         .map(d => d.componentInstance as RichTitleColorField);
      expect(background.darkLook).toBe(true);
      expect(background.inherited).toBe("#313034");
      expect(text.darkLook).toBe(true);
      expect(text.inherited).toBe("#e6e1e5");
      customOf(0).click();
      customOf(1).click();
      expect(pane.cell.box.background).toBe("#313034");
      expect(pane.cell.box.foreground).toBe("#e6e1e5");
   });

   it("hide when narrow and fill the cell explain themselves on hover", () => {
      create();
      check("rich-title-box", true);
      const hover = (id: string): string[] => {
         const el: HTMLInputElement = comp.nativeElement.querySelector("#" + id);
         return [el.title, el.labels[0].title];
      };
      const narrow = "_#(js:Drops this cell when the title is too narrow for all its columns. The last such cell goes first.)";
      const fill = "_#(js:On: the box fills the whole cell. Off: it fits around the text.)";
      expect(hover("rich-title-hide-narrow")).toEqual([narrow, narrow]);
      expect(hover("rich-title-fill")).toEqual([fill, fill]);
   });

   it("fill the cell sets the flag", () => {
      create();
      check("rich-title-box", true);
      check("rich-title-fill", true);
      expect(pane.cell.box.fill).toBe(true);
      check("rich-title-fill", false);
      expect(pane.cell.box.fill).toBe(false);
   });

   it("the column span stops before a cell with runs", () => {
      create();
      const [rowSpan, colSpan] = steppers();
      expect(colSpan.min).toBe(1);
      expect(colSpan.max).toBe(2);
      expect(rowSpan.min).toBe(1);
      expect(rowSpan.max).toBe(2);
      colSpan.valueChange.emit(2);
      expect(pane.cell.colSpan).toBe(2);
      expect(changed).toBe(1);
   });

   it("the row span stops before a cell with runs", () => {
      create();
      pane.cell = draft.cells[1];
      comp.detectChanges();
      const [rowSpan] = steppers();
      expect(rowSpan.max).toBe(2);
      rowSpan.valueChange.emit(2);
      expect(pane.cell.rowSpan).toBe(2);
   });

   it("hide when narrow sets the flag", () => {
      create();
      check("rich-title-hide-narrow", true);
      expect(pane.cell.hideWhenNarrow).toBe(true);
      expect(changed).toBe(1);
   });

   function wrapBox(): HTMLInputElement {
      return comp.nativeElement.querySelector("#rich-title-wrap");
   }

   it("Wrap is enabled in a fill column", () => {
      create();
      const box = wrapBox();
      expect(box.disabled).toBe(false);
      expect(box.checked).toBe(false);
      expect(box.labels[0].textContent.trim()).toBe("_#(js:Wrap, up to 2 lines)");
      expect(box.closest("span").getAttribute("title")).toBe("_#(js:A too-long line breaks onto a second line, and the row grows to fit it. A fixed-height row too short for two lines keeps one.)");
      expect(box.title).toBe("_#(js:A too-long line breaks onto a second line, and the row grows to fit it. A fixed-height row too short for two lines keeps one.)");
   });

   it("Wrap is disabled with the tooltip outside a fill column and keeps a stored true", () => {
      create();
      pane.cell = draft.cells[1];
      pane.cell.wrap = true;
      comp.detectChanges();
      const box = wrapBox();
      expect(box.disabled).toBe(true);
      expect(box.checked).toBe(true);
      expect(box.closest("span").getAttribute("title"))
         .toBe("_#(js:Only a cell in a Fill column, or one that holds only a legend, wraps.)");
      expect(box.title).toBe("_#(js:Only a cell in a Fill column, or one that holds only a legend, wraps.)");
      expect(pane.cell.wrap).toBe(true);
   });

   it("Wrap is enabled for a span reaching a fill column", () => {
      create();
      pane.cell = draft.cells[2];
      comp.detectChanges();
      expect(wrapBox().disabled).toBe(true);
      draft.cells[2].col = 0;
      draft.cells[2].colSpan = 2;
      comp.detectChanges();
      expect(wrapBox().disabled).toBe(false);
   });

   it("names why Wrap is disabled under its check", () => {
      create();
      expect(comp.nativeElement.querySelector("#rich-title-wrap-why")).toBeNull();
      expect(wrapBox().hasAttribute("aria-describedby")).toBe(false);
      pane.cell = draft.cells[1];
      comp.detectChanges();
      const why = comp.nativeElement.querySelector("#rich-title-wrap-why");
      expect(why.textContent.trim()).toBe("_#(js:Only a cell in a Fill column, or one that holds only a legend, wraps.)");
      expect(why.parentElement).toBe(wrapBox().closest(".form-check"));
      expect(wrapBox().disabled).toBe(true);
      // the disabled box names its reason
      expect(wrapBox().getAttribute("aria-describedby")).toBe("rich-title-wrap-why");
      pane.cell = draft.cells[0];
      comp.detectChanges();
      expect(wrapBox().hasAttribute("aria-describedby")).toBe(false);
   });

   function select(id: string): HTMLSelectElement {
      return comp.nativeElement.querySelector("#" + id);
   }

   function pick(id: string, value: string): void {
      const el = select(id);
      el.value = value;
      el.dispatchEvent(new Event("change"));
      comp.detectChanges();
   }

   function firstOption(id: string): string {
      return select(id).options[0].textContent.trim();
   }

   it("shows the Auto choices with what they resolve to", () => {
      create();
      expect(firstOption("rich-title-cell-align"))
         .toBe("_#(js:Auto) (_#(js:richTitle.align.start))");
      expect(firstOption("rich-title-cell-valign")).toBe("_#(js:Auto) (_#(js:Baseline))");
      expect(select("rich-title-cell-align").value).toBe("");
      expect(select("rich-title-cell-valign").value).toBe("");
   });

   it("the Auto labels follow the column, the row and the span", () => {
      create();
      draft.columns[0].align = "CENTER";
      draft.rows[0].vAlign = "END";
      comp.detectChanges();
      expect(firstOption("rich-title-cell-align")).toBe("_#(js:Auto) (_#(js:Center))");
      expect(firstOption("rich-title-cell-valign")).toBe("_#(js:Auto) (_#(js:Bottom))");
      pane.cell.rowSpan = 2;
      comp.detectChanges();
      expect(firstOption("rich-title-cell-valign")).toBe("_#(js:Auto) (_#(js:Top))");
   });

   it("choosing a value writes it and Auto clears it", () => {
      create();
      pick("rich-title-cell-align", "CENTER");
      pick("rich-title-cell-valign", "END");
      expect(pane.cell.align).toBe("CENTER");
      expect(pane.cell.vAlign).toBe("END");
      expect(changed).toBe(2);
      expect(select("rich-title-cell-align").value).toBe("CENTER");
      pick("rich-title-cell-align", "");
      pick("rich-title-cell-valign", "");
      expect(pane.cell.align).toBeNull();
      expect(pane.cell.vAlign).toBeNull();
   });

   it("falls back when the column or row is missing", () => {
      create();
      pane.cell = { ...cell(5, 7) };
      expect(() => comp.detectChanges()).not.toThrow();
      expect(firstOption("rich-title-cell-align"))
         .toBe("_#(js:Auto) (_#(js:richTitle.align.start))");
      expect(firstOption("rich-title-cell-valign")).toBe("_#(js:Auto) (_#(js:Baseline))");
   });

   it("labels each alignment select and offers four choices", () => {
      create();
      const expected: [string, string, string[]][] = [
         ["rich-title-cell-align", "_#(js:Horizontal alignment)",
          ["", "START", "CENTER", "END"]],
         ["rich-title-cell-valign", "_#(js:Vertical alignment)",
          ["", "START", "CENTER", "END"]]
      ];

      for(const [id, label, values] of expected) {
         const el = select(id);
         expect(el.labels.length).toBe(1);
         expect(el.labels[0].textContent.trim()).toBe(label);
         expect(Array.from(el.options).map(o => o.value)).toEqual(values);
         expect(el.title).not.toBe("");
         expect(el.labels[0].title).toBe(el.title);
      }

      const words = (id: string) => Array.from(select(id).options).slice(1)
         .map(o => o.textContent.trim());
      expect(words("rich-title-cell-align"))
         .toEqual(["_#(js:richTitle.align.start)", "_#(js:Center)", "_#(js:richTitle.align.end)"]);
      expect(words("rich-title-cell-valign"))
         .toEqual(["_#(js:Top)", "_#(js:Center)", "_#(js:Bottom)"]);
      expect(pane.alignHint).toBe("_#(js:Auto follows the column. A cell spanning columns follows its first column.)");
      expect(pane.vAlignHint).toBe("_#(js:Auto follows the row; a cell spanning rows sits at the top. Top, Center and Bottom place the cell in the rows it spans, apart from the row's baseline.)");
      expect(select("rich-title-cell-align").title).toBe(pane.alignHint);
      expect(select("rich-title-cell-valign").title).toBe(pane.vAlignHint);
   });

   it("the Auto labels name what Auto resolves to", () => {
      create();
      pane.cell = draft.cells[1];
      comp.detectChanges();
      expect(firstOption("rich-title-cell-align"))
         .toBe("_#(js:Auto) (_#(js:richTitle.align.end))");
      const words = ["START", "CENTER", "END"];
      const names = ["_#(js:Top)", "_#(js:Center)", "_#(js:Bottom)"];
      draft.rows.push({ height: 0, vAlign: "BASELINE" });

      for(let i = 0; i < 3; i++) {
         draft.rows[0].vAlign = words[i] as any;
         pane.cell = draft.cells[0];
         comp.detectChanges();
         expect(firstOption("rich-title-cell-valign")).toBe(`_#(js:Auto) (${names[i]})`);
      }

      pane.cell = draft.cells[0];
      pane.cell.colSpan = 2;
      draft.columns[1].align = "CENTER";
      comp.detectChanges();
      expect(firstOption("rich-title-cell-align"))
         .toBe("_#(js:Auto) (_#(js:richTitle.align.start))");
   });

   it("the Auto labels follow edits without reopening and own values survive", () => {
      create();
      const v = () => firstOption("rich-title-cell-valign");
      draft.rows[0].vAlign = "CENTER";
      comp.detectChanges();
      expect(v()).toBe("_#(js:Auto) (_#(js:Center))");
      pane.cell.rowSpan = 2;
      comp.detectChanges();
      expect(v()).toBe("_#(js:Auto) (_#(js:Top))");
      pane.cell.rowSpan = 1;
      comp.detectChanges();
      expect(v()).toBe("_#(js:Auto) (_#(js:Center))");
      pane.cell.rowSpan = 2;
      deleteRow(draft, 1);
      comp.detectChanges();
      expect(pane.cell.rowSpan).toBe(1);
      expect(v()).toBe("_#(js:Auto) (_#(js:Center))");
      pick("rich-title-cell-valign", "END");
      pane.cell.rowSpan = 2;
      draft.rows[0].vAlign = "START";
      comp.detectChanges();
      expect(select("rich-title-cell-valign").value).toBe("END");
      expect(pane.cell.vAlign).toBe("END");
   });

   it("a span clamped by the grid edge acts as its clamped span", () => {
      create();
      pane.cell = cell(1, 0);
      pane.cell.rowSpan = 3;
      comp.detectChanges();
      expect(firstOption("rich-title-cell-valign")).toBe("_#(js:Auto) (_#(js:Baseline))");
   });

   it("cells built without the fields show Auto", () => {
      create();
      const plain = draftFromPlain("t");
      pane.draft = plain;
      pane.cell = plain.cells[0];
      comp.detectChanges();
      expect(pane.cell.align).toBeUndefined();
      expect(pane.cell.vAlign).toBeUndefined();
      expect(select("rich-title-cell-align").value).toBe("");
      expect(select("rich-title-cell-valign").value).toBe("");
      const added = draftFromPlain("t");
      added.rows.push({ height: 0, vAlign: "BASELINE" });
      addText(added, { row: 1 });
      const keyed = draftFromPlain("t");
      addKey(keyed, null);

      for(const c of [added.cells[1], keyed.cells[1]]) {
         expect("align" in c).toBe(false);
         expect("vAlign" in c).toBe(false);
         pane.draft = c === added.cells[1] ? added : keyed;
         pane.cell = c;
         comp.detectChanges();
         expect(select("rich-title-cell-align").value).toBe("");
         expect(select("rich-title-cell-valign").value).toBe("");
      }
   });

   const S1 = "_#(js:The legend takes two lines: entries that don't fit line 1 go to line 2, and \"+N more\" ends line 2. The row is always two lines tall. A fixed-height row too short for two lines keeps one.)";
   const S2 = "_#(js:Only a cell in a Fill column, or one that holds only a legend, wraps.)";
   const S3 = "_#(js:Drops this cell when the title is too narrow for all its columns. The last such cell goes first. A legend counts as about eight characters wide in this check, so it shows \"+N more\" before any cell drops.)";
   const TODAY = "_#(js:Drops this cell when the title is too narrow for all its columns. The last such cell goes first.)";

   function keyRun(id: string): RichTitleRunDraft {
      return { ...run(id), type: "key" };
   }

   function hideTitles(): string[] {
      const input = comp.nativeElement.querySelector("#rich-title-hide-narrow");
      return [input.title, input.labels[0].title];
   }

   it("wrapIsOfferedOnALegendOnlyCellOutsideFill", () => {
      create();
      pane.cell = draft.cells[1];
      pane.cell.runs = [keyRun("k")];
      comp.detectChanges();
      const box = wrapBox();
      expect(box.disabled).toBe(false);
      expect(box.title).toBe(S1);
      expect(box.closest("span").getAttribute("title")).toBe(S1);
      expect(comp.nativeElement.querySelector("#rich-title-wrap-why")).toBeNull();
   });

   it("aMixedCellOutsideFillStillCannotWrap", () => {
      create();
      pane.cell = draft.cells[1];
      pane.cell.runs = [keyRun("k"), run("t")];
      comp.detectChanges();
      expect(wrapBox().disabled).toBe(true);
      expect(wrapBox().title).toBe(S2);
      expect(comp.nativeElement.querySelector("#rich-title-wrap-why").textContent.trim()).toBe(S2);
   });

   it("aTextCellInFillKeepsTodaysHint", () => {
      create();
      expect(wrapBox().disabled).toBe(false);
      expect(wrapBox().title).toBe(pane.wrapHint);
      expect(pane.wrapHintText).toBe(pane.wrapHint);
   });

   it("hideHintNamesTheLegendWhenTheTitleHasOne", () => {
      create();
      draft.cells[1].runs = [keyRun("k")];
      comp.detectChanges();
      expect(hideTitles()).toEqual([S3, S3]);
      expect(hideTitles()[0].endsWith("before any cell drops.)")).toBe(true);
   });

   it("hideHintIsUnchangedWithoutALegend", () => {
      create();
      expect(hideTitles()).toEqual([TODAY, TODAY]);
   });

   it("hideHintFollowsTheDraft", () => {
      create();
      draft.cells[1].runs.push(keyRun("k"));
      comp.detectChanges();
      expect(hideTitles()).toEqual([S3, S3]);
      draft.cells[1].runs.pop();
      comp.detectChanges();
      expect(hideTitles()).toEqual([TODAY, TODAY]);
   });

   it("aLegendOnlyCellTurnedMixedDisablesWrapAndKeepsIt", () => {
      create();
      pane.cell = draft.cells[1];
      pane.cell.runs = [keyRun("k")];
      pane.cell.wrap = true;
      comp.detectChanges();
      expect(wrapBox().disabled).toBe(false);
      pane.cell.runs.push(run("t"));
      comp.detectChanges();
      expect(wrapBox().disabled).toBe(true);
      expect(wrapBox().title).toBe(S2);
      expect(pane.cell.wrap).toBe(true);
      pane.cell.runs.pop();
      comp.detectChanges();
      expect(wrapBox().disabled).toBe(false);
   });

   it("checking Wrap sets it and emits changed", () => {
      create();
      check("rich-title-wrap", true);
      expect(pane.cell.wrap).toBe(true);
      expect(changed).toBe(1);
      check("rich-title-wrap", false);
      expect(pane.cell.wrap).toBe(false);
      expect(changed).toBe(2);
   });

   it("the box Highlight sits under Box after Fill the cell", () => {
      create();
      expect(comp.nativeElement.querySelector("rich-title-box-highlight")).toBeNull();
      check("rich-title-box", true);
      const kids: HTMLElement = comp.nativeElement.querySelector(".rich-title-kids");
      const section: HTMLElement = kids.querySelector("rich-title-box-highlight");
      expect(section).not.toBeNull();
      expect(section.previousElementSibling.querySelector("#rich-title-fill")).not.toBeNull();
      expect(section.nextElementSibling).toBeNull();
   });

   it("the box Highlight gets the cell, the preview and the chart's script context", () => {
      const trees = <ScriptPaneTreeModel> <any> { columnTree: { label: "columns" } };
      const boxPreview: RichTitleBoxPreview = {
         row: 0, col: 0, match: "Late", driverType: "double", driverText: "412"
      };
      create();
      pane.tones = TONES;
      pane.dark = true;
      pane.titleInk = "#e6e1e5";
      pane.vsId = "rt1";
      pane.objectId = "Chart1";
      pane.variableValues = ["region"];
      pane.scriptTreeModel = trees;
      pane.boxPreview = boxPreview;
      check("rich-title-box", true);
      const section = comp.debugElement.query(By.directive(RichTitleBoxHighlightPane))
         .componentInstance as RichTitleBoxHighlightPane;
      expect(section.draft).toBe(draft);
      expect(section.cell).toBe(pane.cell);
      expect(section.tones).toBe(TONES);
      expect(section.dark).toBe(true);
      expect(section.titleInk).toBe("#e6e1e5");
      expect(section.preview).toBe(boxPreview);
      expect(section.vsId).toBe("rt1");
      expect(section.objectId).toBe("Chart1");
      expect(section.variableValues).toEqual(["region"]);
      expect(section.scriptTreeModel).toBe(trees);
      expect(changed).toBe(1);
      section.changed.emit();
      expect(changed).toBe(2);
   });

   it("turning the box off drops it with its rules", () => {
      create();
      pane.cell.box = {
         background: null, foreground: null, radius: 0,
         padding: { top: 3, left: 8, bottom: 3, right: 8 }, fill: false, id: "r9",
         follow: null, driver: "=[x]",
         highlights: [{ name: "Late", conditions: [], foreground: null, background: null, font: null }]
      };
      comp.detectChanges();
      expect(comp.nativeElement.querySelector("rich-title-box-highlight")).not.toBeNull();
      check("rich-title-box", false);
      expect(pane.cell.box).toBeNull();
      expect(comp.nativeElement.querySelector("rich-title-box-highlight")).toBeNull();
      expect(changed).toBe(1);
   });
});
