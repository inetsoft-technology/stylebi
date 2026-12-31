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
import { HttpClientTestingModule, HttpTestingController, TestRequest } from "@angular/common/http/testing";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Tool } from "../../../../../../shared/util/tool";
import { ComponentTool } from "../../../common/util/component-tool";
import { RichTitleModel } from "../../model/rich-title-model";
import { VSRichTitle } from "../../objects/title/vs-rich-title.component";
import { ScriptPaneTreeModel } from "../../../widget/dialog/script-pane/script-pane-tree-model";
import {
   RichTitleBoxPreview, RichTitleCellDraft, RichTitleDraft, RichTitlePreviewModel, RichTitleRunDraft
} from "./rich-title-draft";
import { RichTitleBadgeColorField } from "./rich-title-badge-color-field.component";
import { RichTitleCellPane } from "./rich-title-cell-pane.component";
import { RichTitleColorField } from "./rich-title-color-field.component";
import { RichTitleDialog, RichTitleDialogResult } from "./rich-title-dialog.component";
import { RichTitleHighlightPane } from "./rich-title-highlight-pane.component";
import { RichTitleRunPane } from "./rich-title-run-pane.component";
import { TONES } from "./rich-title-test-tones";
import { RichTitleTitlePane } from "./rich-title-title-pane.component";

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

function titleModel(width: number): RichTitleModel {
   return {
      width, columnWidths: [], rowHeights: [], columnGap: 0, rowGap: 0, contentHeight: 0,
      laneHeight: 20, offsetY: 0, cells: []
   };
}

function previewModel(width: number, extra: Partial<RichTitlePreviewModel> = {})
   : RichTitlePreviewModel
{
   return {
      title: titleModel(width), runs: [], laneWidth: 300, laneHeight: 40, background: "#ffffff",
      tooTall: false, setHeight: 60, sample: false, plainValue: "Sales", flatText: "Sales 2026",
      dark: false, ...extra
   };
}

describe("RichTitleDialog", () => {
   const PREVIEW = "../api/composer/vs/rich-title/preview/";
   const TONES_URL = "../api/composer/vs/rich-title/tones";
   const TEXT_VALUES = "../api/composer/vs/rich-title/text-values/";
   const URL = PREVIEW + "Chart1/" + Tool.byteEncode("rt/1.a");
   let comp: ComponentFixture<RichTitleDialog>;
   let dialog: RichTitleDialog;
   let http: HttpTestingController;
   let modal: { open: ReturnType<typeof vi.fn> };
   let input: RichTitleDraft;

   function pending(): TestRequest[] {
      return http.match(r => r.url.startsWith(PREVIEW)).filter(r => !r.cancelled);
   }

   function settle(model: RichTitlePreviewModel = previewModel(1)): void {
      vi.advanceTimersByTime(400);
      pending().forEach(r => r.flush(model));
      comp.detectChanges();
   }

   function drawn(): RichTitleModel {
      return comp.debugElement.query(By.css("vs-rich-title")).componentInstance.model;
   }

   function text(): string {
      return comp.nativeElement.textContent;
   }

   function button(label: string): HTMLButtonElement {
      return Array.from<HTMLButtonElement>(comp.nativeElement.querySelectorAll("button"))
         .find(b => b.textContent.trim() === label);
   }

   function create(rich: boolean = true, draft: RichTitleDraft = fixture()): void {
      input = draft;
      comp = TestBed.createComponent(RichTitleDialog);
      dialog = comp.componentInstance;
      dialog.draft = input;
      dialog.rich = rich;
      dialog.runtimeId = "rt/1.a";
      dialog.objectId = "Chart1";
      dialog.overrides = { width: 300 };
      dialog.variableValues = [];
      dialog.scriptTreeModel = null;
      comp.detectChanges();
   }

   beforeEach(() => {
      vi.useFakeTimers();
      modal = { open: vi.fn() };
      TestBed.configureTestingModule({
         imports: [RichTitleDialog, HttpClientTestingModule],
         providers: [{ provide: NgbModal, useValue: modal }]
      });
      http = TestBed.inject(HttpTestingController);
   });

   afterEach(() => {
      comp?.nativeElement.remove();
      vi.restoreAllMocks();
      vi.useRealTimers();
   });

   it("posts the draft 400 ms after the last edit", () => {
      create();
      settle();
      dialog.edited();
      vi.advanceTimersByTime(200);
      dialog.edited();
      vi.advanceTimersByTime(399);
      expect(pending().length).toBe(0);
      vi.advanceTimersByTime(1);
      const reqs = pending();
      expect(reqs.length).toBe(1);
      expect(reqs[0].request.url).toBe(URL);
      expect(reqs[0].request.method).toBe("POST");
      expect(reqs[0].request.body.draft.cells.length).toBe(4);
      expect(reqs[0].request.body.width).toBe(300);
      reqs[0].flush(previewModel(1));
   });

   it("queues a preview on init", () => {
      create();
      vi.advanceTimersByTime(400);
      const reqs = pending();
      expect(reqs.length).toBe(1);
      reqs[0].flush(previewModel(1));
   });

   it("tells the server whether it opened on a plain title", () => {
      create(false);
      vi.advanceTimersByTime(400);
      const plain = pending();
      expect(plain[0].request.body.openedPlain).toBe(true);
      plain[0].flush(previewModel(1));
      comp.destroy();

      create(true);
      vi.advanceTimersByTime(400);
      const rich = pending();
      expect(rich.length).toBe(1);
      expect(rich[0].request.body.openedPlain).toBe(false);
      rich[0].flush(previewModel(1));
   });

   it("counts a preview the server answers with nothing as failed", async () => {
      vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
      create();
      vi.advanceTimersByTime(400);
      pending()[0].flush(null);
      comp.detectChanges();
      const error = comp.nativeElement.querySelector(".rich-title-preview-error");
      expect(error).not.toBeNull();
      expect(error.textContent.trim()).toBe("_#(js:The preview is not available.)");
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:Convert to plain title...)").click();
      await vi.advanceTimersByTimeAsync(0);
      const reqs = pending();
      expect(reqs.length).toBe(1);
      reqs[0].flush(null);
      expect(result).toBeNull();
   });

   it("draws only the newest preview", () => {
      create();
      settle();
      dialog.edited();
      vi.advanceTimersByTime(400);
      const a = pending()[0];
      dialog.edited();
      vi.advanceTimersByTime(400);
      const live = pending();
      expect(live.length).toBe(1);
      expect(a.cancelled).toBe(true);
      live[0].flush(previewModel(2));
      comp.detectChanges();
      expect(drawn().width).toBe(2);
   });

   it("keeps the last preview when a request fails", () => {
      create();
      settle(previewModel(7));
      expect(drawn().width).toBe(7);
      expect(comp.nativeElement.querySelector(".rich-title-preview-error")).toBeNull();
      dialog.edited();
      vi.advanceTimersByTime(400);
      pending()[0].flush("boom", { status: 500, statusText: "Server Error" });
      comp.detectChanges();
      expect(drawn().width).toBe(7);
      const error = comp.nativeElement.querySelector(".rich-title-preview-error");
      expect(error).not.toBeNull();
      expect(error.textContent.trim().length).toBeGreaterThan(0);
      expect(modal.open).not.toHaveBeenCalled();
   });

   it("asks before deleting a row that holds runs", async () => {
      const confirm = vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
      create();
      settle();
      await dialog.deleteRowAt(0);
      expect(confirm).toHaveBeenCalledTimes(1);
      expect(dialog.draft.rows.length).toBe(1);
      expect(dialog.draft.cells.every(c => c.row === 0)).toBe(true);
      settle();
   });

   it("keeps a row that holds runs when the confirmation is declined", async () => {
      vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("cancel");
      create();
      settle();
      await dialog.deleteRowAt(0);
      expect(dialog.draft.rows.length).toBe(2);
   });

   it("deletes an empty row without asking", async () => {
      const confirm = vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
      const draft = fixture();
      draft.rows.push({ height: 0, vAlign: "BASELINE" });
      create(true, draft);
      settle();
      await dialog.deleteRowAt(2);
      expect(confirm).not.toHaveBeenCalled();
      expect(dialog.draft.rows.length).toBe(2);
      settle();
   });

   it("shows the preview header and the lane size", () => {
      create();
      settle();
      expect(text()).toContain("_#(js:Preview) · _#(js:current data)");
      expect(text()).toContain("_#(js:Width) 300 px · _#(js:height) 40 px");
   });

   it("shows the sample note only when the server says so", () => {
      const note = "_#(js:This chart's data is a sample in the composer; totals here, and in expressions reading other tables, can differ in the viewer.)";
      create();
      settle();
      expect(text()).not.toContain(note);
      dialog.edited();
      settle(previewModel(1, { sample: true }));
      expect(text()).toContain(note);
   });

   it("shows the too-tall note only when the server says so", () => {
      // one catalog string, with the set height as its {0}
      const format = vi.spyOn(Tool, "formatCatalogString")
         .mockImplementation((key: string, args: any[]) => key + "[" + args.join("|") + "]");
      const note = "_#(js:richTitle.tooTall)[60]";
      create();
      settle();
      expect(text()).not.toContain(note);
      dialog.edited();
      settle(previewModel(1, { tooTall: true }));
      expect(text()).toContain(note);
      expect(format).toHaveBeenCalledWith("_#(js:richTitle.tooTall)", [60]);
   });

   it("aTwoLineLegendNoteNamesTheNeededHeight", () => {
      const format = vi.spyOn(Tool, "formatCatalogString")
         .mockImplementation((key: string, args: any[]) => key + "[" + args.join("|") + "]");
      create();
      settle();
      dialog.edited();
      settle(previewModel(1, { tooTall: true, needHeight: 73 }));
      expect(format).toHaveBeenCalledWith("_#(js:richTitle.tooTallLegend)", [60, 73]);
      expect(text()).toContain("_#(js:richTitle.tooTallLegend)[60|73]");
   });

   it("withoutNeedHeightTheNoteIsUnchanged", () => {
      const format = vi.spyOn(Tool, "formatCatalogString")
         .mockImplementation((key: string, args: any[]) => key + "[" + args.join("|") + "]");
      create();
      settle();
      dialog.edited();
      settle(previewModel(1, { tooTall: true, needHeight: 0 }));
      expect(format).toHaveBeenCalledWith("_#(js:richTitle.tooTall)", [60]);
      expect(format).not.toHaveBeenCalledWith("_#(js:richTitle.tooTallLegend)", expect.anything());
   });

   it("puts the set height into the catalog's too-tall sentence", () => {
      create();
      settle();
      dialog.edited();
      settle(previewModel(1, { tooTall: true }));
      // the real formatter, given the key as the server sends it, with {0} turned into %s$0
      const real = Tool.formatCatalogString;
      vi.spyOn(Tool, "formatCatalogString").mockImplementation((key: string, args: any[]) =>
         real(key === "_#(js:richTitle.tooTall)" ?
            "The title is taller than its set height (%s$0 px). Rows below it are cut off." : key,
            args));

      expect(dialog.tooTallNote)
         .toBe("The title is taller than its set height (60 px). Rows below it are cut off.");
   });

   it("does not mutate the input draft", () => {
      create();
      settle();
      const before = JSON.stringify(input);
      dialog.selected = {
         cell: dialog.draft.cells[0], run: dialog.draft.cells[0].runs[0]
      };
      comp.detectChanges();
      button("_#(js:+ Text)").click();
      comp.detectChanges();
      expect(JSON.stringify(input)).toBe(before);
      expect(dialog.draft.cells[0].runs.length).toBe(2);
      expect(dialog.draft).not.toBe(input);
      settle();
   });

   it("selects the run that + Text adds", () => {
      create();
      settle();
      dialog.selected = { row: 0 };
      comp.detectChanges();
      button("_#(js:+ Text)").click();
      comp.detectChanges();
      const sel: any = dialog.selected;
      expect(sel.run.id).toBe("r7");
      expect(sel.cell.runs).toContain(sel.run);
      settle();
   });

   it("ok emits the edited draft", () => {
      create();
      settle(previewModel(1, { flatText: "flat" }));
      dialog.draft.rows.push({ height: 0, vAlign: "BASELINE" });
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:OK)").click();
      expect(result.draft).toBe(dialog.draft);
      expect(result.draft.rows.length).toBe(3);
      expect(result.toPlain).toBe(false);
      expect(result.plainValue).toBeNull();
      expect(result.flatText).toBe("flat");
   });

   it("cancel emits without asking", () => {
      create();
      settle();
      let cancelled = 0;
      dialog.onCancel.subscribe(() => cancelled++);
      button("_#(js:Cancel)").click();
      comp.nativeElement.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape" }));
      expect(cancelled).toBe(2);
      expect(modal.open).not.toHaveBeenCalled();
   });

   it("convert to plain asks first and emits the plain value", async () => {
      const confirm = vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
      create();
      settle(previewModel(1, { plainValue: "Sales plain" }));
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:Convert to plain title...)").click();
      expect(confirm).toHaveBeenCalledTimes(1);
      expect(confirm.mock.calls[0][1]).toBe("_#(js:Convert to Plain Title)");
      expect(confirm.mock.calls[0][2])
         .toBe("_#(js:The rich title's layout, fonts and colours will be lost.)");
      await vi.advanceTimersByTimeAsync(0);
      expect(result.toPlain).toBe(true);
      expect(result.draft).toBe(dialog.draft);
      expect(result.plainValue).toBe("Sales plain");
      expect(result.flatText).toBeNull();
   });

   it("converts only once the first preview answers, with its plain value", async () => {
      vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
      create();
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:Convert to plain title...)").click();
      await vi.advanceTimersByTimeAsync(0);
      expect(result).toBeNull();
      const reqs = pending();
      expect(reqs.length).toBe(1);
      reqs[0].flush(previewModel(1, { plainValue: "Fresh plain" }));
      expect(result.toPlain).toBe(true);
      expect(result.draft).toBe(dialog.draft);
      expect(result.plainValue).toBe("Fresh plain");
      expect(result.flatText).toBeNull();
   });

   it("does not convert when the preview fails", async () => {
      vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
      create();
      vi.advanceTimersByTime(400);
      pending()[0].flush("boom", { status: 500, statusText: "Server Error" });
      comp.detectChanges();
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:Convert to plain title...)").click();
      await vi.advanceTimersByTimeAsync(0);
      const reqs = pending();
      expect(reqs.length).toBe(1);
      reqs[0].flush("boom", { status: 500, statusText: "Server Error" });
      comp.detectChanges();
      expect(result).toBeNull();
      expect(comp.nativeElement.querySelector(".rich-title-preview-error")).not.toBeNull();
   });

   it("ok right after an edit waits for its preview and emits the fresh flat text", () => {
      create();
      settle(previewModel(1, { flatText: "old" }));
      dialog.draft.rows.push({ height: 0, vAlign: "BASELINE" });
      dialog.edited();
      vi.advanceTimersByTime(100);
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:OK)").click();
      expect(result).toBeNull();
      const reqs = pending();
      expect(reqs.length).toBe(1);
      expect(reqs[0].request.body.draft.rows.length).toBe(3);
      reqs[0].flush(previewModel(1, { flatText: "new" }));
      expect(result.draft).toBe(dialog.draft);
      expect(result.flatText).toBe("new");
   });

   it("ok is never blocked: a failed preview gives the last flat text", () => {
      create();
      settle(previewModel(1, { flatText: "old" }));
      dialog.edited();
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:OK)").click();
      pending()[0].flush("boom", { status: 500, statusText: "Server Error" });
      expect(result.flatText).toBe("old");
   });

   it("does not convert when the confirmation is declined", async () => {
      vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("cancel");
      create();
      settle();
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:Convert to plain title...)").click();
      await vi.advanceTimersByTimeAsync(0);
      expect(result).toBeNull();
   });

   it("hides convert to plain on a plain title", () => {
      create(false);
      settle();
      expect(button("_#(js:Convert to plain title...)")).toBeUndefined();
   });

   it("disables + Row at the cap with its reason", () => {
      const draft = fixture();

      while(draft.rows.length < 6) {
         draft.rows.push({ height: 0, vAlign: "BASELINE" });
      }

      create(true, draft);
      settle();
      const add = button("_#(js:+ Row)");
      expect(add.disabled).toBe(true);
      // a disabled button gets no pointer events, so its wrapper carries the reason
      expect(add.parentElement.tagName).toBe("SPAN");
      expect(add.parentElement.title).toBe("_#(js:A title can have at most 6 rows.)");
   });

   it("puts the column and run cap reasons on the wrappers of their buttons", () => {
      const draft = fixture();
      draft.columns.push({ width: "AUTO", align: "START" }, { width: "AUTO", align: "START" });
      draft.cells[0].runs = Array.from({ length: 12 }, (_, i) => run("c" + i, "v"));
      create(true, draft);
      settle();
      dialog.selectRun(draft.cells[0], dialog.draft.cells[0].runs[0]);
      comp.detectChanges();
      const column = button("_#(js:+ Column)");
      expect(column.disabled).toBe(true);
      expect(column.parentElement.title).toBe("_#(js:A title can have at most 4 columns.)");
      const text = button("_#(js:+ Text)");
      expect(text.disabled).toBe(true);
      expect(text.parentElement.title).toBe("_#(js:A cell can have at most 12 runs.)");
      expect(button("_#(js:+ Row)").parentElement.hasAttribute("title")).toBe(false);
   });

   it("lists chips, row headers and run entries", () => {
      const draft = fixture();
      draft.rows.push({ height: 0, vAlign: "BASELINE" });
      create(true, draft);
      settle();
      const chips = Array.from<HTMLElement>(comp.nativeElement.querySelectorAll(".rich-title-chip"))
         .map(c => c.textContent.trim());
      expect(chips).toEqual([
         "1 · _#(js:richTitle.width.fill) · _#(js:richTitle.align.start)",
         "2 · _#(js:Auto) · _#(js:richTitle.align.end)"
      ]);
      expect(text()).toContain("_#(js:Row) 1");
      expect(text()).toContain("_#(js:Row) 3 (_#(js:empty))");
      expect(comp.nativeElement.querySelectorAll(".rich-title-run-entry").length).toBe(6);
   });

   it("edits a column through its chip and blocks deleting the last column", () => {
      create();
      settle();
      dialog.selectColumn(1);
      comp.detectChanges();
      const width: HTMLSelectElement = comp.nativeElement.querySelector("#rich-title-column-width");
      expect([width.title, width.labels[0].title]).toEqual(["_#(js:Auto: as wide as its widest cell, but cut at the end of the title. Fill: takes the room left over, where long text can be cut, shrunk or wrapped.)", "_#(js:Auto: as wide as its widest cell, but cut at the end of the title. Fill: takes the room left over, where long text can be cut, shrunk or wrapped.)"]);
      dialog.setColumnWidth(1, "FILL");
      dialog.setColumnAlign(1, "CENTER");
      expect(dialog.draft.columns[1]).toEqual({ width: "FILL", align: "CENTER" });
      settle();
      const del = button("_#(js:Delete column)");
      expect(del.disabled).toBe(false);

      dialog.draft.columns.length = 1;
      dialog.selectedColumn = 0;
      comp.detectChanges();
      expect(button("_#(js:Delete column)").disabled).toBe(true);
   });

   it("lists chips, row headers and run entries as focusable buttons", () => {
      create();
      settle();
      document.body.appendChild(comp.nativeElement);
      const items = Array.from<HTMLElement>(comp.nativeElement.querySelectorAll(
         ".rich-title-chip, .rich-title-row-header, .rich-title-run-entry"));
      expect(items.length).toBe(2 + 2 + 6);

      for(const item of items) {
         expect(item.tagName).toBe("BUTTON");
         item.focus();
         expect(document.activeElement).toBe(item);
      }

      comp.nativeElement.remove();
   });

   it("selecting a row header shows the row pane", () => {
      create();
      settle();
      expect(comp.nativeElement.querySelector("rich-title-row-pane")).toBeNull();
      expect(comp.nativeElement.querySelector("rich-title-run-pane")).toBeNull();
      const headers = comp.nativeElement.querySelectorAll(".rich-title-row-header");
      headers[1].click();
      comp.detectChanges();
      expect(comp.nativeElement.querySelector("rich-title-row-pane")).not.toBeNull();
      expect(comp.nativeElement.querySelector("rich-title-run-pane")).toBeNull();
      expect(comp.nativeElement.querySelector("rich-title-cell-pane")).toBeNull();
   });

   it("selecting a run shows the run and cell panes and an edit queues a preview", () => {
      create();
      settle();
      comp.nativeElement.querySelectorAll(".rich-title-run-entry")[0].click();
      comp.detectChanges();
      expect(comp.nativeElement.querySelector("rich-title-row-pane")).toBeNull();
      expect(comp.nativeElement.querySelector("rich-title-run-pane")).not.toBeNull();
      expect(comp.nativeElement.querySelector("rich-title-cell-pane")).not.toBeNull();
      expect(pending().length).toBe(0);
      const box: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-break");
      box.checked = true;
      box.dispatchEvent(new Event("change"));
      vi.advanceTimersByTime(400);
      expect(pending().length).toBe(1);
      expect(dialog.draft.cells[0].runs[0].breakBefore).toBe(true);
      settle();
   });

   it("theHighlightRegionSitsBetweenRunAndCellPanes", () => {
      create();
      settle();
      comp.nativeElement.querySelectorAll(".rich-title-run-entry")[0].click();
      comp.detectChanges();
      const tags = Array.from<Element>(
         comp.nativeElement.querySelector(".rich-title-detail").children)
         .map(e => e.tagName.toLowerCase());
      expect(tags).toEqual([
         "rich-title-run-pane", "rich-title-highlight-pane", "rich-title-cell-pane",
         "rich-title-title-pane"
      ]);
   });

   it("an info symbol has no highlight region", () => {
      const draft = fixture();
      const info = draft.cells[0].runs[0];
      info.type = "symbol";
      info.shape = "INFO";
      create(true, draft);
      settle();
      comp.nativeElement.querySelectorAll(".rich-title-run-entry")[0].click();
      comp.detectChanges();
      expect(comp.nativeElement.querySelector("rich-title-run-pane")).not.toBeNull();
      expect(comp.nativeElement.querySelector("rich-title-highlight-pane")).toBeNull();
      expect(comp.nativeElement.querySelector("rich-title-cell-pane")).not.toBeNull();
      const shape: HTMLSelectElement = comp.nativeElement.querySelector("#rich-title-shape");
      shape.value = "AUTO";
      shape.dispatchEvent(new Event("change"));
      comp.detectChanges();
      expect(comp.nativeElement.querySelector("rich-title-highlight-pane")).not.toBeNull();
      settle();
   });

   it("the title pane shows without a selection and gets the generated sentence", () => {
      create();
      settle(previewModel(1, { spoken: "Sales, 2026" }));
      const title = () => comp.debugElement.query(By.directive(RichTitleTitlePane));
      expect(title()).not.toBeNull();
      expect(title().componentInstance.draft).toBe(dialog.draft);
      expect(title().componentInstance.spoken).toBe("Sales, 2026");
      expect(comp.nativeElement.querySelector("#rich-title-alt-text").placeholder)
         .toBe("Sales, 2026");
      title().componentInstance.changed.emit();
      expect(pending().length).toBe(0);
      vi.advanceTimersByTime(400);
      expect(pending().length).toBe(1);
      settle();
   });

   it("the preview draws its rich title interactive", () => {
      create();
      settle();
      expect(comp.debugElement.query(By.directive(VSRichTitle)).componentInstance.interactive)
         .toBe(true);
   });

   it("the preview's rich title gets the generated sentence", () => {
      create();
      settle(previewModel(1, { spoken: "Sales, 2026" }));
      expect(comp.debugElement.query(By.directive(VSRichTitle)).componentInstance.spoken)
         .toBe("Sales, 2026");
   });

   it("the run pane gets the preview's series", () => {
      const series = [{
         key: "f=Region;v=East", label: "East", color: "#aa0000", fixed: true, measure: false,
         field: "Region", aggregate: null
      }];
      create();
      settle(previewModel(1, { series }));
      dialog.selectRun(dialog.draft.cells[0], dialog.draft.cells[0].runs[0]);
      comp.detectChanges();
      expect(comp.debugElement.query(By.directive(RichTitleRunPane)).componentInstance.series)
         .toBe(series);
      const colour = comp.debugElement.query(By.directive(RichTitleRunPane))
         .query(By.directive(RichTitleColorField));
      expect(colour.componentInstance.series).toBe(series);
   });

   const OFFER = "_#(js:Every colour in the chart is named in the title.)";
   const PENDING = "_#(js:The colour legend will be hidden when you press OK.)";

   function hideLink(): HTMLButtonElement {
      return comp.nativeElement.querySelector("#rich-title-hide-legend");
   }

   function undoLink(): HTMLButtonElement {
      return comp.nativeElement.querySelector("#rich-title-legend-undo");
   }

   function notes(): string[] {
      return Array.from<HTMLElement>(comp.nativeElement.querySelectorAll(".rich-title-preview-note"))
         .map(n => n.textContent.replace(/\s+/g, " ").trim());
   }

   it("the Hide legend offer, its pending note and Undo", () => {
      create();
      settle();
      expect(hideLink()).toBeNull();
      expect(text()).not.toContain(OFFER);
      dialog.edited();
      settle(previewModel(1, { legendOffer: true, colorLegendShown: true }));
      expect(notes()).toEqual([OFFER + " _#(js:Hide legend)"]);
      expect(hideLink().getAttribute("type")).toBe("button");
      expect(hideLink().textContent.trim()).toBe("_#(js:Hide legend)");
      expect(hideLink().closest(".rich-title-preview-note")).not.toBeNull();
      hideLink().click();
      comp.detectChanges();
      expect(dialog.hideColorLegend).toBe(true);
      expect(hideLink()).toBeNull();
      expect(notes()).toEqual([PENDING + " _#(js:Undo)"]);
      expect(undoLink().textContent.trim()).toBe("_#(js:Undo)");
      expect(undoLink().closest(".rich-title-preview-note")).not.toBeNull();
      expect(pending().length).toBe(0);
      vi.advanceTimersByTime(400);
      expect(pending().length).toBe(0);
      undoLink().click();
      comp.detectChanges();
      expect(dialog.hideColorLegend).toBe(false);
      expect(undoLink()).toBeNull();
      expect(notes()).toEqual([OFFER + " _#(js:Hide legend)"]);
   });

   it("the pending note and Undo stay when the offer goes away", () => {
      create();
      settle(previewModel(1, { legendOffer: true, colorLegendShown: true }));
      hideLink().click();
      comp.detectChanges();
      dialog.edited();
      settle(previewModel(1, { legendOffer: false, colorLegendShown: true }));
      expect(dialog.hideColorLegend).toBe(true);
      expect(notes()).toEqual([PENDING + " _#(js:Undo)"]);
      expect(undoLink()).not.toBeNull();
      expect(hideLink()).toBeNull();
      undoLink().click();
      comp.detectChanges();
      expect(dialog.hideColorLegend).toBe(false);
      expect(undoLink()).toBeNull();
      expect(hideLink()).toBeNull();
      expect(notes()).toEqual([]);
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:OK)").click();
      expect("hideColorLegend" in result).toBe(false);
   });

   it("opens with a pending Hide legend from its host, which OK keeps and Undo clears", () => {
      input = fixture();
      comp = TestBed.createComponent(RichTitleDialog);
      dialog = comp.componentInstance;
      dialog.draft = input;
      dialog.rich = true;
      dialog.runtimeId = "rt/1.a";
      dialog.objectId = "Chart1";
      dialog.overrides = { width: 300 };
      dialog.variableValues = [];
      dialog.scriptTreeModel = null;
      comp.componentRef.setInput("hideColorLegend", true);
      comp.detectChanges();
      settle(previewModel(1, { legendOffer: false, colorLegendShown: true }));

      expect(notes()).toEqual([PENDING + " _#(js:Undo)"]);
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:OK)").click();
      expect(result.hideColorLegend).toBe(true);

      undoLink().click();
      comp.detectChanges();
      result = null;
      button("_#(js:OK)").click();
      expect("hideColorLegend" in result).toBe(false);
   });

   it("OK sends hideColorLegend and Cancel drops it", () => {
      create();
      settle(previewModel(1, { legendOffer: true }));
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:OK)").click();
      expect(result.hideColorLegend).toBeUndefined();
      expect("hideColorLegend" in result).toBe(false);

      hideLink().click();
      comp.detectChanges();
      result = null;
      button("_#(js:OK)").click();
      expect(result.hideColorLegend).toBe(true);
      expect(result.draft).toBe(dialog.draft);

      undoLink().click();
      comp.detectChanges();
      result = null;
      button("_#(js:OK)").click();
      expect("hideColorLegend" in result).toBe(false);

      hideLink().click();
      comp.detectChanges();
      result = null;
      let cancelled = 0;
      dialog.onCancel.subscribe(() => cancelled++);
      button("_#(js:Cancel)").click();
      expect(cancelled).toBe(1);
      expect(result).toBeNull();
   });

   it("convert to plain never hides the legend", async () => {
      vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
      create();
      settle(previewModel(1, { legendOffer: true }));
      hideLink().click();
      comp.detectChanges();
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:Convert to plain title...)").click();
      await vi.advanceTimersByTimeAsync(0);
      expect(result.toPlain).toBe(true);
      expect("hideColorLegend" in result).toBe(false);
   });

   const REF = {
      type: "color", field: "Region", targets: ["Chart1"], node: false, dimension: true
   };
   const RANGE = "_#(js:viewer.viewsheet.chart.legend.symbolSize.rangeWarning)";

   function keyed(): RichTitleDraft {
      const d = fixture();
      d.cells[0].runs.push({ ...run("k1", ""), type: "key" });
      return d;
   }

   function legendPreview(size: number): RichTitlePreviewModel {
      return previewModel(1, { legendSymbols: { legends: [REF], symbolSize: size } });
   }

   function okButtons(): HTMLButtonElement[] {
      return Array.from<HTMLButtonElement>(comp.nativeElement.querySelectorAll("button"))
         .filter(b => b.textContent.trim() === "_#(js:OK)");
   }

   it("previewRequestCarriesLegendEdits", () => {
      create(true, keyed());
      settle();
      const edits = { legends: [REF], symbolSize: 20 };
      dialog.setLegendSymbols(edits);
      vi.advanceTimersByTime(400);
      const reqs = http.match(r => r.url.startsWith(PREVIEW)).filter(r => !r.cancelled);
      expect(reqs.length).toBe(1);
      expect(reqs[0].request.body.legendSymbols).toEqual(edits);
      reqs[0].flush(previewModel(1));
   });

   it("okCarriesLegendEdits", () => {
      create(true, keyed());
      settle();
      const edits = { legends: [REF], symbolSize: 20 };
      dialog.setLegendSymbols(edits);
      settle();
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:OK)").click();
      expect(result.legendSymbols).toEqual(edits);
   });

   it("okWithoutEditsHasNoLegendSymbols", () => {
      create(true, keyed());
      settle();
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:OK)").click();
      expect("legendSymbols" in result).toBe(false);
      dialog.setLegendSymbols({ legends: [REF], symbolSize: 20 });
      dialog.setLegendSymbols(null);
      settle();
      result = null;
      button("_#(js:OK)").click();
      expect("legendSymbols" in result).toBe(false);
   });

   it("hostSeededEditsArePreviewed", () => {
      input = keyed();
      comp = TestBed.createComponent(RichTitleDialog);
      dialog = comp.componentInstance;
      dialog.draft = input;
      dialog.rich = true;
      dialog.runtimeId = "rt/1.a";
      dialog.objectId = "Chart1";
      dialog.overrides = { width: 300 };
      dialog.variableValues = [];
      dialog.scriptTreeModel = null;
      const edits = { legends: [REF], symbolSize: 18 };
      comp.componentRef.setInput("legendSymbols", edits);
      comp.detectChanges();
      vi.advanceTimersByTime(400);
      const reqs = pending();
      expect(reqs[0].request.body.legendSymbols).toEqual(edits);
      reqs.forEach(r => r.flush(previewModel(1)));
   });

   it("okWithoutAKeyRunHasNoLegendSymbols", () => {
      create(true, keyed());
      settle();
      dialog.setLegendSymbols({ legends: [REF], symbolSize: 20 });
      dialog.selectRun(dialog.draft.cells[0], dialog.draft.cells[0].runs[1]);
      dialog.deleteSelectedRun();
      settle();
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:OK)").click();
      expect("legendSymbols" in result).toBe(false);
   });

   it("cancelSendsNoLegendEdits", () => {
      create(true, keyed());
      settle();
      dialog.setLegendSymbols({ legends: [REF], symbolSize: 20 });
      let commits = 0;
      let cancels = 0;
      dialog.onCommit.subscribe(() => commits++);
      dialog.onCancel.subscribe(() => cancels++);
      dialog.cancel();
      expect(commits).toBe(0);
      expect(cancels).toBe(1);
   });

   it("theHideLegendUndoKeepsTheLegendEdit and aLegendEditKeepsTheHideLegend", () => {
      create(true, keyed());
      settle(previewModel(1, { legendOffer: true }));
      const edits = { legends: [REF], symbolSize: 20 };
      dialog.setLegendSymbols(edits);
      hideLink().click();
      comp.detectChanges();
      expect(dialog.hideColorLegend).toBe(true);
      expect(dialog.legendSymbols).toBe(edits);
      undoLink().click();
      comp.detectChanges();
      expect(dialog.hideColorLegend).toBe(false);
      expect(dialog.legendSymbols).toBe(edits);
      dialog.setHideColorLegend(true);
      dialog.setLegendSymbols({ legends: [REF], symbolSize: 22 });
      expect(dialog.hideColorLegend).toBe(true);
      settle();
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:OK)").click();
      expect(result.hideColorLegend).toBe(true);
      expect(result.legendSymbols.symbolSize).toBe(22);
   });

   it("aStoredSizeOutOfRangeBlocksOk", () => {
      create(true, keyed());
      settle(legendPreview(60));
      expect(dialog.okBlocked).toBe(true);
      expect(okButtons().length).toBe(1);
      expect(okButtons().every(b => b.disabled)).toBe(true);
      expect(notes()).toContain(RANGE);
      let commits = 0;
      dialog.onCommit.subscribe(() => commits++);
      dialog.ok();
      expect(commits).toBe(0);
   });

   it("aStoredSizeOutOfRangeWithAnEmptyKeyDoesNotBlockOk", () => {
      create(true, keyed());
      settle(previewModel(1, {
         keyEmpty: true, legendSymbols: { legends: [REF], symbolSize: 60 }
      }));
      expect(dialog.okBlocked).toBe(false);
      expect(okButtons().every(b => !b.disabled)).toBe(true);
      expect(notes()).not.toContain(RANGE);
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      dialog.ok();
      vi.advanceTimersByTime(0);
      pending().forEach(r => r.flush(previewModel(1)));
      expect(result).not.toBeNull();
   });

   it("aValidEditUnblocksOk", () => {
      create(true, keyed());
      settle(legendPreview(60));
      dialog.setLegendSymbols({ legends: [REF], symbolSize: 50 });
      settle(legendPreview(60));
      expect(dialog.okBlocked).toBe(false);
      expect(okButtons().every(b => !b.disabled)).toBe(true);
      expect(notes()).not.toContain(RANGE);
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:OK)").click();
      expect(result.legendSymbols.symbolSize).toBe(50);
   });

   it("okPressedBeforeThePreviewStaysBlocked", () => {
      create(true, keyed());
      let commits = 0;
      dialog.onCommit.subscribe(() => commits++);
      dialog.ok();
      vi.advanceTimersByTime(0);
      pending().forEach(r => r.flush(legendPreview(60)));
      comp.detectChanges();
      expect(commits).toBe(0);
      expect(dialog.okBlocked).toBe(true);
   });

   it("withoutAKeyRunNothingBlocks", () => {
      create(true);
      settle(legendPreview(60));
      expect(dialog.okBlocked).toBe(false);
      expect(okButtons().every(b => !b.disabled)).toBe(true);
      expect(notes()).not.toContain(RANGE);
   });

   it("convertToPlainIsNotBlocked", async () => {
      vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
      create(true, keyed());
      settle(legendPreview(60));
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:Convert to plain title...)").click();
      await vi.advanceTimersByTimeAsync(0);
      expect(result.toPlain).toBe(true);
      expect("legendSymbols" in result).toBe(false);
   });

   it("the footnote note shows from the preview", () => {
      const note = "_#(js:Exports add the info text as a footnote.)";
      create();
      settle();
      expect(text()).not.toContain(note);
      dialog.edited();
      settle(previewModel(1, { footnoteNote: true }));
      expect(notes()).toEqual([note]);
      dialog.edited();
      settle(previewModel(1, { footnoteNote: false }));
      expect(text()).not.toContain(note);
   });

   describe("a script that sets the title", () => {
      const NOTE = "_#(js:This chart's script sets the title, but the title run is gone or is a symbol, so the script's text isn't shown.)";

      function withTitleRun(type: "text" | "symbol" | "badge"): RichTitleDraft {
         const draft = fixture();
         draft.cells[0].runs[0] = { ...run("title", "Sales"), type };
         return draft;
      }

      it("notes a title that has no run", () => {
         create(true);
         dialog.scriptSetsTitle = true;
         settle();
         expect(notes()).toContain(NOTE);
      });

      it("notes a title run that is a symbol", () => {
         create(true, withTitleRun("symbol"));
         dialog.scriptSetsTitle = true;
         settle();
         expect(notes()).toContain(NOTE);
      });

      it("is quiet without the flag", () => {
         create(true);
         settle();
         expect(text()).not.toContain(NOTE);
      });

      it("is quiet with a text or badge title run, whose label says so", () => {
         for(const type of ["text", "badge"] as const) {
            comp?.nativeElement.remove();
            create(true, withTitleRun(type));
            dialog.scriptSetsTitle = true;
            settle();
            expect(text()).not.toContain(NOTE);
            expect(text()).toContain("_#(js:set by script)");
         }
      });

      it("does not tag labels without the flag", () => {
         create(true, withTitleRun("text"));
         settle();
         expect(text()).not.toContain("_#(js:set by script)");
      });
   });

   it("theRegionGetsTheSelectedRunsPreview", () => {
      create();
      const runs = [
         { id: "r1", match: "Better", driverType: "double", driverText: "4" },
         { id: "r2", match: null, driverType: "string", driverText: null }
      ];
      settle(previewModel(1, { runs }));
      comp.nativeElement.querySelectorAll(".rich-title-run-entry")[0].click();
      comp.detectChanges();
      const region = () => comp.debugElement.query(By.directive(RichTitleHighlightPane))
         .componentInstance;
      expect(region().preview).toBe(runs[0]);
      expect(region().run.id).toBe("r1");
      comp.nativeElement.querySelectorAll(".rich-title-run-entry")[1].click();
      comp.detectChanges();
      expect(region().preview).toBe(runs[1]);
      comp.nativeElement.querySelectorAll(".rich-title-run-entry")[2].click();
      comp.detectChanges();
      expect(region().preview).toBeNull();
      region().changed.emit();
      expect(pending().length).toBe(0);
      vi.advanceTimersByTime(400);
      expect(pending().length).toBe(1);
      settle();
   });
   it("keeps the run selected in its new cell after a column change", () => {
      create();
      settle();
      dialog.selectRun(dialog.draft.cells[0], dialog.draft.cells[0].runs[0]);
      comp.detectChanges();
      const col: HTMLSelectElement = comp.nativeElement.querySelector("#rich-title-column");
      col.value = "1";
      col.dispatchEvent(new Event("change"));
      comp.detectChanges();
      const sel: any = dialog.selected;
      expect(sel.cell.col).toBe(1);
      expect(sel.cell.runs).toContain(sel.run);
      expect(comp.nativeElement.querySelector("#rich-title-column").value).toBe("1");
      settle();
   });

   it("the row pane deletes its row through the confirmed path", async () => {
      const confirm = vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
      create();
      settle();
      dialog.selectRow(1);
      comp.detectChanges();
      button("_#(js:Delete row)").click();
      expect(confirm).toHaveBeenCalledTimes(1);
      await vi.advanceTimersByTimeAsync(0);
      expect(dialog.draft.rows.length).toBe(1);
      settle();
   });

   it("a row's new text goes to its empty column while the first is full", () => {
      const draft = fixture();
      const full = draft.cells.find(c => c.row === 1 && c.col === 0);

      while(full.runs.length < 12) {
         full.runs.push(run("f" + full.runs.length, "f"));
      }

      draft.cells = draft.cells.filter(c => !(c.row === 1 && c.col === 1));
      create(true, draft);
      settle();
      dialog.selectRow(1);
      comp.detectChanges();
      expect(dialog.canAddText).toBe(true);
      dialog.addText();
      expect(dialog.draft.cells.find(c => c.row === 1 && c.col === 0).runs.length).toBe(12);
      expect(dialog.draft.cells.find(c => c.row === 1 && c.col === 1).runs.length).toBe(1);
      settle();
   });

   it("the row pane cannot delete the last row", () => {
      const draft = fixture();
      draft.rows.length = 1;
      draft.cells = draft.cells.filter(c => c.row === 0);
      create(true, draft);
      settle();
      dialog.selectRow(0);
      comp.detectChanges();
      expect(button("_#(js:Delete row)").disabled).toBe(true);
   });

   it("the row pane edits height and vertical alignment", () => {
      create();
      settle();
      dialog.selectRow(0);
      comp.detectChanges();
      const auto: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-row-auto");
      expect(auto.checked).toBe(true);
      expect([auto.title, auto.labels[0].title]).toEqual(["_#(js:On: the row is as tall as its tallest cell. Off: it keeps the height you set, which can cut off text.)", "_#(js:On: the row is as tall as its tallest cell. Off: it keeps the height you set, which can cut off text.)"]);
      auto.checked = false;
      auto.dispatchEvent(new Event("change"));
      comp.detectChanges();
      expect(dialog.draft.rows[0].height).toBeGreaterThanOrEqual(1);
      const align: HTMLSelectElement = comp.nativeElement.querySelector("#rich-title-row-valign");
      expect([align.title, align.labels[0].title]).toEqual(["_#(js:Baseline lines up the first line of text across the row's cells, even when their font sizes differ.)", "_#(js:Baseline lines up the first line of text across the row's cells, even when their font sizes differ.)"]);
      expect(Array.from(align.options).map(o => o.value))
         .toEqual(["BASELINE", "START", "CENTER", "END"]);
      expect(Array.from(align.options).map(o => o.textContent.trim())).toEqual([
         "_#(js:Baseline)", "_#(js:Top)", "_#(js:Center)", "_#(js:Bottom)"
      ]);
      align.value = "CENTER";
      align.dispatchEvent(new Event("change"));
      expect(dialog.draft.rows[0].vAlign).toBe("CENTER");
      auto.checked = true;
      auto.dispatchEvent(new Event("change"));
      expect(dialog.draft.rows[0].height).toBe(0);
      settle();
   });

   it("pane ids are unique and each label names the field it sits by", () => {
      create();
      settle();
      document.body.appendChild(comp.nativeElement);
      const root: HTMLElement = comp.nativeElement;

      const checkIds = () => {
         const ids = Array.from(root.querySelectorAll("[id]")).map(e => e.id);
         expect(ids.filter((id, i) => ids.indexOf(id) !== i)).toEqual([]);

         for(const label of Array.from<HTMLLabelElement>(root.querySelectorAll("label[for]"))) {
            const target = root.querySelector(`[id="${label.htmlFor}"]`);
            expect(target, label.htmlFor).not.toBeNull();
            expect(label.control, label.htmlFor).toBe(target);
         }
      };

      const stepperInput = (id: string) => {
         const input = root.querySelector<HTMLInputElement>(`number-stepper input[id="${id}"]`);
         expect(input, id).not.toBeNull();
         expect(root.querySelector<HTMLLabelElement>(`label[for="${id}"]`).control).toBe(input);
      };

      dialog.selectRow(0);
      comp.detectChanges();
      const auto: HTMLInputElement = root.querySelector("#rich-title-row-auto");
      auto.checked = false;
      auto.dispatchEvent(new Event("change"));
      comp.detectChanges();
      stepperInput("rich-title-row-height");
      checkIds();

      dialog.selectRun(dialog.draft.cells[0], dialog.draft.cells[0].runs[0]);
      comp.detectChanges();
      const box: HTMLInputElement = root.querySelector("#rich-title-box");
      box.checked = true;
      box.dispatchEvent(new Event("change"));
      comp.detectChanges();
      ["rich-title-radius", "rich-title-row-span", "rich-title-col-span"].forEach(stepperInput);
      checkIds();
      settle();
   });

   it("the column editor and the cell pane together have unique select ids", () => {
      create();
      settle();
      document.body.appendChild(comp.nativeElement);
      const root: HTMLElement = comp.nativeElement;
      dialog.selectRun(dialog.draft.cells[0], dialog.draft.cells[0].runs[0]);
      dialog.selectColumn(0);
      comp.detectChanges();
      expect(root.querySelector("#rich-title-column-align")).not.toBeNull();
      expect(root.querySelector("#rich-title-cell-align")).not.toBeNull();
      const ids = Array.from(root.querySelectorAll("select")).map(e => e.id);
      expect(ids.every(id => id !== "")).toBe(true);
      expect(ids.filter((id, i) => ids.indexOf(id) !== i)).toEqual([]);
      expect(ids).toContain("rich-title-cell-valign");
      expect(ids).not.toContain("rich-title-row-valign");
      settle();
   });

   it("+ Text focuses the new run's value field", () => {
      create();
      settle();
      document.body.appendChild(comp.nativeElement);
      dialog.selected = { row: 0 };
      comp.detectChanges();
      button("_#(js:+ Text)").click();
      comp.detectChanges();
      const field = comp.nativeElement.querySelector("rich-title-run-pane dynamic-combo-box input");
      expect(field).not.toBeNull();
      expect(document.activeElement).toBe(field);
      comp.nativeElement.remove();
      settle();
   });

   it("adds a symbol and focuses its driver", () => {
      create();
      settle();
      document.body.appendChild(comp.nativeElement);
      dialog.selected = { row: 0 };
      comp.detectChanges();
      button("_#(js:+ Symbol)").click();
      comp.detectChanges();
      const sel: any = dialog.selected;
      expect(sel.run.type).toBe("symbol");
      expect(sel.run.shape).toBe("AUTO");
      expect(sel.cell.runs).toContain(sel.run);
      const field = comp.nativeElement.querySelector("rich-title-run-pane #rich-title-driver input");
      expect(field).not.toBeNull();
      expect(document.activeElement).toBe(field);
      comp.nativeElement.remove();
      settle();
   });

   it("adds a badge and focuses its value", () => {
      create();
      settle();
      document.body.appendChild(comp.nativeElement);
      dialog.selected = { row: 0 };
      comp.detectChanges();
      button("_#(js:+ Badge)").click();
      comp.detectChanges();
      const sel: any = dialog.selected;
      expect(sel.run.type).toBe("badge");
      expect(sel.run.value).toBe("Badge");
      const field = comp.nativeElement.querySelector("rich-title-run-pane #rich-title-value input");
      expect(document.activeElement).toBe(field);
      comp.nativeElement.remove();
      settle();
   });

   it("the symbol and badge buttons follow the caps", () => {
      const draft = fixture();
      draft.cells[0].runs = Array.from({ length: 12 }, (_, i) => run("c" + i, "v"));
      create(true, draft);
      settle();
      expect(button("_#(js:+ Symbol)").disabled).toBe(true);
      expect(button("_#(js:+ Badge)").disabled).toBe(true);
      dialog.selectRun(dialog.draft.cells[0], dialog.draft.cells[0].runs[0]);
      comp.detectChanges();

      for(const label of ["_#(js:+ Symbol)", "_#(js:+ Badge)"]) {
         const add = button(label);
         expect(add.disabled).toBe(true);
         expect(add.parentElement.tagName).toBe("SPAN");
         expect(add.parentElement.title).toBe("_#(js:A cell can have at most 12 runs.)");
      }

      dialog.selectRun(dialog.draft.cells[1], dialog.draft.cells[1].runs[0]);
      comp.detectChanges();
      expect(button("_#(js:+ Symbol)").disabled).toBe(false);
      expect(button("_#(js:+ Badge)").parentElement.hasAttribute("title")).toBe(false);
   });

   function keyRun(id: string): RichTitleRunDraft {
      return { ...run(id, ""), type: "key" };
   }

   it("keyButtonDisabledWithTooltipWhenTitleHasKey", () => {
      const draft = fixture();
      draft.cells[3].runs.push(keyRun("r7"));
      draft.runIdMark = 7;
      create(true, draft);
      settle();
      const add = button("_#(js:+ Legend)");
      expect(add.disabled).toBe(true);
      // a disabled button gets no pointer events, so its wrapper carries the reason
      expect(add.parentElement.tagName).toBe("SPAN");
      expect(add.parentElement.title).toBe("_#(js:This title already has a legend.)");
      dialog.selectRun(dialog.draft.cells[0], dialog.draft.cells[0].runs[0]);
      comp.detectChanges();
      expect(button("_#(js:+ Text)").disabled).toBe(false);
      expect(button("_#(js:+ Legend)").disabled).toBe(true);
      expect(button("_#(js:+ Legend)").parentElement.title)
         .toBe("_#(js:This title already has a legend.)");
   });

   it("keyButtonEnabledWithNothingSelected", () => {
      create();
      settle();
      expect(dialog.selected).toBeNull();
      expect(button("_#(js:+ Text)").disabled).toBe(true);
      const add = button("_#(js:+ Legend)");
      expect(add.disabled).toBe(false);
      expect(add.parentElement.hasAttribute("title")).toBe(false);
      add.click();
      comp.detectChanges();
      const sel: any = dialog.selected;
      expect(sel.run.type).toBe("key");
      expect(dialog.draft.rows.length).toBe(3);
      expect(sel.cell.row).toBe(2);
      expect(sel.cell.col).toBe(0);
      expect(sel.cell.colSpan).toBe(2);
      expect(input.rows.length).toBe(2);
      expect(button("_#(js:+ Legend)").disabled).toBe(true);
      vi.advanceTimersByTime(400);
      const reqs = pending();
      expect(reqs.length).toBe(1);
      expect(reqs[0].request.body.draft.cells.some(
         (c: RichTitleCellDraft) => c.runs.some(r => r.type === "key"))).toBe(true);
      reqs[0].flush(previewModel(1));
   });

   it("theKeyButtonFollowsTheCaps", () => {
      const draft = fixture();
      draft.cells[0].runs = Array.from({ length: 12 }, (_, i) => run("c" + i, "v"));

      while(draft.rows.length < 6) {
         draft.rows.push({ height: 0, vAlign: "BASELINE" });
      }

      create(true, draft);
      settle();
      expect(button("_#(js:+ Legend)").disabled).toBe(true);
      expect(button("_#(js:+ Legend)").parentElement.title)
         .toBe("_#(js:A title can have at most 6 rows.)");
      dialog.selectRun(dialog.draft.cells[0], dialog.draft.cells[0].runs[0]);
      comp.detectChanges();
      expect(button("_#(js:+ Legend)").disabled).toBe(true);
      expect(button("_#(js:+ Legend)").parentElement.title)
         .toBe("_#(js:A cell can have at most 12 runs.)");
      dialog.selectRow(2);
      comp.detectChanges();
      expect(button("_#(js:+ Legend)").disabled).toBe(false);
      expect(button("_#(js:+ Legend)").parentElement.hasAttribute("title")).toBe(false);
   });

   it("aKeyHasNoHighlightRegionAndGetsTheEmptyNote", () => {
      create();
      settle();
      document.body.appendChild(comp.nativeElement);
      button("_#(js:+ Legend)").click();
      comp.detectChanges();
      expect(comp.nativeElement.querySelector("rich-title-run-pane")).not.toBeNull();
      expect(comp.nativeElement.querySelector("rich-title-highlight-pane")).toBeNull();
      expect(comp.nativeElement.querySelector("rich-title-cell-pane")).not.toBeNull();
      expect(document.activeElement)
         .toBe(comp.nativeElement.querySelector("rich-title-run-pane #rich-title-font-mode"));
      const note = "_#(js:This chart has no colour legend, so the title's legend is empty.)";
      expect(text()).not.toContain(note);
      settle(previewModel(1, { keyEmpty: true }));
      expect(text()).toContain(note);
      comp.nativeElement.remove();
   });

   describe("+ Progress", () => {
      const ADD = "_#(js:+ Progress)";

      function progressOf(draft: RichTitleDraft): RichTitleRunDraft[] {
         return draft.cells.reduce((list, c) => list.concat(c.runs), [] as RichTitleRunDraft[])
            .filter(r => r.type === "progress");
      }

      function addProgress(): any {
         dialog.selected = { row: 0 };
         comp.detectChanges();
         button(ADD).click();
         comp.detectChanges();
         return dialog.selected;
      }

      it("sitsAfterBadgeAndBeforeLegend", () => {
         create();
         settle();
         const labels = Array.from<HTMLButtonElement>(
            comp.nativeElement.querySelectorAll(".rich-title-run-buttons button"))
            .map(b => b.textContent.trim());
         expect(labels.slice(0, 5)).toEqual([
            "_#(js:+ Text)", "_#(js:+ Symbol)", "_#(js:+ Badge)", ADD, "_#(js:+ Legend)"
         ]);
      });

      it("addsABarWithItsDefaultsSelectsItAndFocusesItsValue", () => {
         create();
         settle();
         document.body.appendChild(comp.nativeElement);
         const sel = addProgress();
         expect(sel.run).toEqual({
            type: "progress", id: "r7", name: "progress1", value: "", target: "", nullText: null, format: null,
            font: null, foreground: null, breakBefore: false, barWidth: 0, barHeight: 8,
            track: null, driver: null, highlights: null, hideWhenEmpty: false
         });
         expect(sel.cell.row).toBe(0);
         expect(sel.cell.runs[sel.cell.runs.length - 1]).toBe(sel.run);
         const field = comp.nativeElement.querySelector("rich-title-run-pane #rich-title-value input");
         expect(document.activeElement).toBe(field);
         expect(comp.nativeElement.querySelector("rich-title-run-pane #rich-title-target"))
            .not.toBeNull();
         expect(comp.nativeElement.querySelector("rich-title-highlight-pane")).not.toBeNull();
         expect(comp.nativeElement.querySelector("rich-title-cell-pane")).not.toBeNull();
         expect(text()).toContain("_#(js:Col) 1 · _#(js:richTitle.run.progress) \"\"");
         vi.advanceTimersByTime(400);
         const reqs = pending();
         expect(reqs.length).toBe(1);
         expect(progressOf(reqs[0].request.body.draft).map(r => r.id)).toEqual(["r7"]);
         reqs[0].flush(previewModel(1));
         comp.nativeElement.remove();
      });

      it("followsTheCapsLikeText", () => {
         const draft = fixture();
         draft.cells[0].runs = Array.from({ length: 11 }, (_, i) => run("c" + i, "v"));
         create(true, draft);
         settle();
         expect(button(ADD).disabled).toBe(true);
         dialog.selectRun(dialog.draft.cells[0], dialog.draft.cells[0].runs[0]);
         comp.detectChanges();
         expect(button(ADD).disabled).toBe(false);
         expect(button(ADD).parentElement.hasAttribute("title")).toBe(false);
         button(ADD).click();
         comp.detectChanges();
         expect(dialog.draft.cells[0].runs.length).toBe(12);
         dialog.selectRun(dialog.draft.cells[0], dialog.draft.cells[0].runs[0]);
         comp.detectChanges();

         for(const label of ["_#(js:+ Text)", "_#(js:+ Symbol)", "_#(js:+ Badge)", ADD]) {
            expect(button(label).disabled, label).toBe(true);
            expect(button(label).parentElement.tagName).toBe("SPAN");
            expect(button(label).parentElement.title).toBe("_#(js:A cell can have at most 12 runs.)");
         }

         settle();
      });

      it("cancelLeavesTheTitleWithoutTheBar", () => {
         create();
         settle();
         const sel = addProgress();
         sel.run.target = "100";
         sel.run.barWidth = 120;
         dialog.edited();
         let cancelled = 0;
         let committed = 0;
         dialog.onCancel.subscribe(() => cancelled++);
         dialog.onCommit.subscribe(() => committed++);
         button("_#(js:Cancel)").click();
         expect(cancelled).toBe(1);
         expect(committed).toBe(0);
         expect(progressOf(input)).toEqual([]);
         settle();
      });

      it("okSendsTheBarWithEveryField", () => {
         create();
         settle();
         const sel = addProgress();
         Object.assign(sel.run, {
            value: "=Text1.value", target: "$(quota)", barWidth: 120, barHeight: 16,
            foreground: "#aa3300", track: "tone:neutral", nullText: "No quota set",
            hideWhenEmpty: true, driver: "=$(pace)", breakBefore: true
         });
         dialog.edited();
         settle();
         let result: RichTitleDialogResult = null;
         dialog.onCommit.subscribe(r => result = r);
         button("_#(js:OK)").click();
         const bars = progressOf(result.draft);
         expect(bars.length).toBe(1);
         expect(bars[0]).toEqual(expect.objectContaining({
            type: "progress", value: "=Text1.value", target: "$(quota)", barWidth: 120,
            barHeight: 16, foreground: "#aa3300", track: "tone:neutral", nullText: "No quota set",
            hideWhenEmpty: true, driver: "=$(pace)", breakBefore: true
         }));
         expect(progressOf(input)).toEqual([]);
      });

      it("thePreviewDrawsTheServersBar", () => {
         create();
         settle();
         addProgress();
         const title: RichTitleModel = {
            ...titleModel(300), contentHeight: 20,
            cells: [{
               row: 0, col: 0, rowSpan: 1, colSpan: 1, x: 0, y: 0, width: 300, height: 20,
               radius: 0, boxX: 0, boxY: 0, boxWidth: 300, boxHeight: 20,
               lines: [{
                  x: 0, top: 0, width: 300, height: 20, ascent: 14, runs: [{
                     kind: "progress", text: "", x: 12, top: 6, width: 200, height: 8,
                     ascent: 0, cssFont: "", color: "#0490ff", trackColor: "#e4e3e0",
                     fillWidth: 144
                  }]
               }]
            }]
         };
         settle(previewModel(1, { title }));
         expect(drawn()).toEqual(title);
         const track: HTMLElement = comp.nativeElement.querySelector("vs-rich-title .rich-title-progress");
         expect(track.style.width).toBe("200px");
         expect((track.querySelector(".rich-title-progress-fill") as HTMLElement).style.width)
            .toBe("144px");
      });
   });

   it("loads the tone table and hands it to the run pane", () => {
      create();
      http.expectOne(r => r.method === "GET" && r.url === TONES_URL).flush(TONES);
      settle();
      expect(dialog.tones).toEqual(TONES);
      dialog.selectRun(dialog.draft.cells[0], dialog.draft.cells[0].runs[0]);
      comp.detectChanges();
      expect(comp.debugElement.query(By.directive(RichTitleRunPane)).componentInstance.tones)
         .toEqual(TONES);
      const colour = comp.debugElement.query(By.directive(RichTitleColorField));
      expect(colour.componentInstance.tones).toEqual(TONES);
      const box: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-box");
      box.checked = true;
      box.dispatchEvent(new Event("change"));
      comp.detectChanges();
      const fields = comp.debugElement.query(By.directive(RichTitleCellPane))
         .queryAll(By.directive(RichTitleColorField));
      expect(fields.length).toBe(2);
      fields.forEach(f => expect(f.componentInstance.tones).toEqual(TONES));
   });

   it("loads the tones once", () => {
      create();
      expect(http.match(r => r.url.endsWith("/rich-title/tones")).length).toBe(1);
      settle();
      dialog.edited();
      settle();
      dialog.edited();
      settle();
      expect(http.match(r => r.url.endsWith("/rich-title/tones")).length).toBe(0);
   });

   it("a failed tone request still edits", () => {
      create();
      http.expectOne(r => r.url === TONES_URL)
         .flush("boom", { status: 500, statusText: "Server Error" });
      settle();
      expect(dialog.tones).toEqual([]);
      dialog.selected = { row: 0 };
      comp.detectChanges();
      button("_#(js:+ Text)").click();
      comp.detectChanges();
      const field = comp.nativeElement.querySelector("rich-title-run-pane rich-title-color-field");
      const good = Array.from<HTMLButtonElement>(field.querySelectorAll("button"))
         .find(b => b.textContent.trim() === "_#(js:Good)");
      good.click();
      expect((dialog.selected as any).run.foreground).toBe("tone:good");
      expect(comp.nativeElement.querySelector(".rich-title-preview-error")).toBeNull();
      settle();
   });

   it("fetchesTextValuesOnOpen", () => {
      create();
      const reqs = http.match(r => r.url.includes("/rich-title/text-values/"));
      expect(reqs.length).toBe(1);
      expect(reqs[0].request.method).toBe("GET");
      expect(reqs[0].request.url).toBe(TEXT_VALUES + "Chart1/" + Tool.byteEncode("rt/1.a"));
      expect(reqs[0].request.headers.get("X-Requested-With")).toBe("XMLHttpRequest");
      const values = [{ name: "Text3", label: "Sum(Amount)", hidden: false }];
      reqs[0].flush(values);
      settle();
      expect(dialog.textValues).toEqual(values);
      dialog.selectRun(dialog.draft.cells[0], dialog.draft.cells[0].runs[0]);
      comp.detectChanges();
      const pane = comp.debugElement.query(By.directive(RichTitleRunPane)).componentInstance;
      expect(pane.textValues).toEqual(values);
      expect(pane.objectId).toBe("Chart1");
   });

   it("a failed text value request leaves the list empty", () => {
      create();
      http.expectOne(r => r.url.includes("/rich-title/text-values/"))
         .flush("boom", { status: 500, statusText: "Server Error" });
      settle();
      expect(dialog.textValues).toEqual([]);
      expect(comp.nativeElement.querySelector(".rich-title-preview-error")).toBeNull();
   });

   describe("comparison runs", () => {
      const COMPARISON = "../api/composer/vs/rich-title/comparison/";
      const measure = (name: string): any => ({
         name, label: name, changeValue: "=change " + name, percentValue: "=percent " + name,
         changeFormat: null, percentFormat: null
      });
      const add = (): HTMLButtonElement =>
         comp.nativeElement.querySelector("#rich-title-comparison-add");
      const entry = (id: string): HTMLButtonElement =>
         comp.nativeElement.querySelector("#rich-title-comparison-" + id);

      function answer(...names: string[]): void {
         http.expectOne(r => r.url.startsWith(COMPARISON)).flush({
            available: true, reason: null, labelValue: "=label", measures: names.map(measure)
         });
         comp.detectChanges();
      }

      function selectFirst(): void {
         dialog.selectRun(dialog.draft.cells[0], dialog.draft.cells[0].runs[0]);
         comp.detectChanges();
      }

      it("loads the chart's comparison once and offers nothing until then", () => {
         create();
         settle();
         selectFirst();
         expect(add().getAttribute("aria-disabled")).toBe("true");
         dialog.edited();
         settle();
         const reqs = http.match(r => r.url.startsWith(COMPARISON));
         expect(reqs.length).toBe(1);
         expect(reqs[0].request.method).toBe("GET");
         expect(reqs[0].request.url).toBe(COMPARISON + "Chart1/" + Tool.byteEncode("rt/1.a"));
         reqs[0].flush({ available: true, reason: null, labelValue: "=label", measures: [] });
         comp.detectChanges();
         expect(add().hasAttribute("aria-disabled")).toBe(false);
         expect(add().disabled).toBe(false);
      });

      it("a failed request leaves the dialog working with the menu disabled", () => {
         create();
         http.expectOne(r => r.url.startsWith(COMPARISON))
            .flush("boom", { status: 500, statusText: "Server Error" });
         settle();
         selectFirst();
         expect(add().getAttribute("aria-disabled")).toBe("true");
         expect(comp.nativeElement.querySelector(".rich-title-preview-error")).toBeNull();
         expect(modal.open).not.toHaveBeenCalled();
         button("_#(js:+ Text)").click();
         expect(dialog.draft.cells[0].runs.length).toBe(2);
         settle();
      });

      it("adds the badge after the selected run, selects it and focuses its value", () => {
         create();
         document.body.appendChild(comp.nativeElement);
         settle();
         answer("Sum(Sales)");
         selectFirst();
         add().click();
         comp.detectChanges();
         entry("percentChange").click();
         comp.detectChanges();
         const added = dialog.draft.cells[0].runs[1];
         expect(added.value).toBe("=percent Sum(Sales)");
         expect(added.type).toBe("badge");
         expect(dialog.selectedRun.run).toBe(added);
         expect(document.activeElement)
            .toBe(comp.nativeElement.querySelector("#rich-title-value input"));
         vi.advanceTimersByTime(400);
         const reqs = pending();
         expect(reqs[0].request.body.draft.cells[0].runs[1].signed).toBe(true);
         expect("signed" in reqs[0].request.body.draft.cells[0].runs[0]).toBe(false);
         reqs.forEach(r => r.flush(previewModel(1)));
      });

      it("Escape in the open menu doesn't cancel the dialog", () => {
         create();
         settle();
         answer("Sum(Sales)");
         selectFirst();
         let cancelled = 0;
         dialog.onCancel.subscribe(() => cancelled++);
         const escape = (el: HTMLElement) => {
            el.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
            comp.detectChanges();
         };
         add().click();
         comp.detectChanges();
         escape(entry("label"));
         expect(cancelled).toBe(0);
         escape(add());
         expect(cancelled).toBe(1);
      });

      it("a full cell gives the cap as the reason", () => {
         const draft = fixture();
         draft.cells[0].runs = Array.from({ length: 12 }, (_, i) => run("c" + i, "v"));
         create(true, draft);
         settle();
         answer("Sum(Sales)");
         selectFirst();
         expect(add().getAttribute("aria-disabled")).toBe("true");
         expect(entry("reason").textContent).toBe("_#(js:A cell can have at most 12 runs.)");
      });

      it("a finding with nothing to say marks no run", () => {
         create();
         settle(previewModel(1, { runs: [{
            id: "r1", match: null, driverType: null, driverText: null,
            findings: [<any> { kind: "LATER", field: "VALUE" }]
         }] }));
         expect(comp.nativeElement.querySelector(".rich-title-run-mark")).toBeNull();
      });
   });

   it("marksRunsWithWarnings", () => {
      const draft = fixture();
      draft.cells[0].runs = [run("a", "Sales"), run("b", "▲"), run("c", "plain")];
      create(true, draft);
      settle(previewModel(1, {
         runs: [
            {
               id: "a", match: null, driverType: null, driverText: null,
               findings: [{ kind: "FONT", field: "FONT", family: "Roboto" }]
            },
            { id: "c", match: null, driverType: null, driverText: null, findings: [] }
         ]
      }));
      const entries: HTMLElement[] =
         Array.from(comp.nativeElement.querySelectorAll(".rich-title-run-entry"));
      const marked = (label: string) => entries.find(e => e.textContent.includes(label));
      const first = marked("Sales");
      const second = marked("▲");
      const third = marked("plain");
      expect(first.querySelector(".rich-title-run-mark").textContent).toBe("!");
      expect(first.querySelector(".rich-title-run-mark").getAttribute("aria-hidden"))
         .toBe("true");
      expect(first.querySelector(".visually-hidden").textContent.trim())
         .toBe("_#(js:has warnings)");
      expect(first.querySelector(".visually-hidden").textContent.startsWith(" ")).toBe(true);
      expect(first.title)
         .toBe("_#(js:Font, character or expression warnings: select the run.)");
      expect(second.querySelector(".rich-title-run-mark")).not.toBeNull();
      expect(second.title).not.toBe("");
      expect(third.querySelector(".rich-title-run-mark")).toBeNull();
      expect(third.hasAttribute("title")).toBe(false);
   });

   it("notesAMissingTitleFont", () => {
      create();
      settle();
      const note = () => Array.from<HTMLElement>(
         comp.nativeElement.querySelectorAll(".rich-title-preview-note"))
         .find(n => n.textContent.includes("_#(js:This server doesn't have the title font)"));
      expect(note()).toBeUndefined();
      dialog.edited();
      settle(previewModel(1, { missingTitleFont: "Roboto" }));
      expect(note().textContent.trim()).toBe("_#(js:This server doesn't have the title font) " +
         "Roboto. _#(js:Exports use a fallback font, so widths, ellipsis and height may differ from the screen.)");
   });

   it("selectRunFocuses", () => {
      create();
      settle();
      const cell1 = dialog.draft.cells[2];
      dialog.selectRun(cell1, cell1.runs[0]);
      comp.detectChanges();
      const runPane = comp.debugElement.query(By.directive(RichTitleRunPane)).componentInstance;
      const focus = vi.spyOn(dialog.runPane, "focusValue");
      runPane.selectRun.emit({ run: cell1.runs[1], focus: false });
      comp.detectChanges();
      expect((dialog.selected as any).run).toBe(cell1.runs[1]);
      expect(focus).not.toHaveBeenCalled();
      const other = dialog.draft.cells[3];
      runPane.selectRun.emit({ run: other.runs[0], focus: true });
      expect(focus).not.toHaveBeenCalled();
      comp.detectChanges();
      expect((dialog.selected as any).run).toBe(other.runs[0]);
      expect((dialog.selected as any).cell).toBe(other);
      expect(focus).toHaveBeenCalledTimes(1);
   });

   it("dark comes from the preview", () => {
      create();
      expect(dialog.dark).toBe(false);
      settle(previewModel(1, { dark: true }));
      expect(dialog.dark).toBe(true);
      dialog.draft.cells[0].runs[0].type = "badge";
      dialog.selectRun(dialog.draft.cells[0], dialog.draft.cells[0].runs[0]);
      comp.detectChanges();
      const pane = comp.debugElement.query(By.directive(RichTitleRunPane)).componentInstance;
      expect(pane.dark).toBe(true);
      const badge = comp.debugElement.query(By.directive(RichTitleBadgeColorField));
      expect(badge.componentInstance.dark).toBe(true);
   });

   it("the panes get the colours custom starts from out of the preview", () => {
      create();
      const series = [{
         key: "f=Region;v=East", label: "East", color: "#aa0000", fixed: true, measure: false,
         field: "Region", aggregate: null
      }];
      settle(previewModel(1, { dark: true, titleInk: "#e6e1e5", background: "#313034", series }));
      dialog.selectRun(dialog.draft.cells[0], dialog.draft.cells[0].runs[0]);
      comp.detectChanges();
      const run = comp.debugElement.query(By.directive(RichTitleRunPane)).componentInstance;
      expect(run.titleInk).toBe("#e6e1e5");
      const highlight = comp.debugElement.query(By.directive(RichTitleHighlightPane))
         .componentInstance;
      expect(highlight.titleInk).toBe("#e6e1e5");
      expect(highlight.series).toBe(series);
      const cell = comp.debugElement.query(By.directive(RichTitleCellPane)).componentInstance;
      expect(cell.dark).toBe(true);
      expect(cell.titleInk).toBe("#e6e1e5");
      expect(cell.laneBackground).toBe("#313034");
   });

   it("the cell pane gets its box's preview and the chart's script context", () => {
      const trees = <ScriptPaneTreeModel> <any> { columnTree: { label: "columns" } };
      create();
      dialog.variableValues = ["region"];
      dialog.scriptTreeModel = trees;
      const boxes: RichTitleBoxPreview[] = [
         { row: 0, col: 0, match: null, driverType: "double", driverText: "1" },
         { row: 1, col: 0, match: "Late", driverType: "double", driverText: "412" }
      ];
      settle(previewModel(1, { boxes }));
      dialog.selectRun(dialog.draft.cells[2], dialog.draft.cells[2].runs[0]);
      comp.detectChanges();
      const pane = comp.debugElement.query(By.directive(RichTitleCellPane))
         .componentInstance as RichTitleCellPane;
      expect(pane.boxPreview).toBe(boxes[1]);
      expect(pane.vsId).toBe("rt/1.a");
      expect(pane.objectId).toBe("Chart1");
      expect(pane.variableValues).toEqual(["region"]);
      expect(pane.scriptTreeModel).toBe(trees);
      dialog.selectRun(dialog.draft.cells[1], dialog.draft.cells[1].runs[0]);
      comp.detectChanges();
      expect(comp.debugElement.query(By.directive(RichTitleCellPane)).componentInstance.boxPreview)
         .toBeNull();
      expect(dialog.boxPreviewOf(dialog.draft.cells[0])).toBe(boxes[0]);
   });

   it("asks before deleting a column that holds runs", async () => {
      const confirm = vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
      create();
      settle();
      dialog.selectColumn(1);
      comp.detectChanges();
      button("_#(js:Delete column)").click();
      expect(confirm).toHaveBeenCalledTimes(1);
      await vi.advanceTimersByTimeAsync(0);
      expect(dialog.draft.columns.length).toBe(1);
      expect(dialog.draft.cells.every(c => c.col === 0)).toBe(true);
      settle();
   });

   describe("run names", () => {
      const BLOCKED = "_#(js:richTitle.name.blocked)";
      const BLANK = "_#(js:richTitle.name.blank)";
      const DUPLICATE = "_#(js:richTitle.name.duplicate)";
      const notesText = (): string[] =>
         Array.from<HTMLElement>(comp.nativeElement.querySelectorAll(".rich-title-preview-note"))
            .map(n => n.textContent.trim());
      const entries = (): HTMLButtonElement[] =>
         Array.from(comp.nativeElement.querySelectorAll(".rich-title-run-entry"));
      const marked = (): number[] => entries().map((e, i) =>
         e.querySelector(".rich-title-run-mark") ? i : -1).filter(i => i >= 0);
      const okButton = (): HTMLButtonElement => button("_#(js:OK)");

      function named(...list: string[]): RichTitleDraft {
         const draft = fixture();
         draft.cells.flatMap(c => c.runs).forEach((r, i) => r.name = list[i]);
         return draft;
      }

      function rename(index: number, name: string): void {
         entries()[index].click();
         comp.detectChanges();
         const field: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-name");
         field.value = name;
         field.dispatchEvent(new Event("input"));
         comp.detectChanges();
      }

      function showArgs(): void {
         vi.spyOn(Tool, "formatCatalogString")
            .mockImplementation((key: string, args: any[]) => key + "[" + args.join("|") + "]");
      }

      it("opens a draft without names, gives defaults and leaves the host's draft alone", () => {
         const draft = named(null, undefined);
         create(true, draft);
         settle();
         expect(dialog.draft.cells.flatMap(c => c.runs).map(r => r.name))
            .toEqual(["text1", "text2", "text3", "text4", "text5", "text6"]);
         expect(draft.cells[0].runs[0].name).toBeNull();
         expect(marked()).toEqual([]);
         expect(okButton().disabled).toBe(false);
      });

      it("an added bar is named, so a script that names it finds it", () => {
         showArgs();
         create(true, named("a", "b", "c", "d", "e", "f"));
         dialog.scriptRunNames = ["progress1"];
         settle();
         const note = (): boolean => notesText().some(n => n.includes("progress1"));
         expect(note()).toBe(true);
         dialog.selected = { row: 0 };
         dialog.addProgress();
         settle();
         expect(note()).toBe(false);
         const field: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-name");
         expect(field.value).toBe("progress1");
         expect(okButton().disabled).toBe(false);
         let result: RichTitleDialogResult = null;
         dialog.onCommit.subscribe(r => result = r);
         okButton().click();
         expect(result.draft.cells.flatMap(c => c.runs).filter(r => r.type === "progress")
            .map(r => r.name)).toEqual(["progress1"]);
      });

      it("a blank name marks its run, says why and blocks OK", () => {
         create(true, named("a", "b", "c", "d", "e", "f"));
         settle();
         expect(notesText()).not.toContain(BLOCKED);
         rename(1, "  ");
         expect(marked()).toEqual([1]);
         expect(entries()[1].title).toBe(BLANK);
         expect(notesText().filter(n => n === BLOCKED).length).toBe(1);
         expect(okButton().disabled).toBe(true);
         let commits = 0;
         dialog.onCommit.subscribe(() => commits++);
         dialog.ok();
         settle();
         expect(commits).toBe(0);

         rename(1, "b2");
         settle();
         expect(marked()).toEqual([]);
         expect(notesText()).not.toContain(BLOCKED);
         okButton().click();
         expect(commits).toBe(1);
      });

      it("a duplicate name marks both runs, also after another run is selected", () => {
         create(true, named("a", "b", "c", "d", "e", "f"));
         settle();
         rename(1, "a");
         entries()[4].click();
         comp.detectChanges();
         expect(marked()).toEqual([0, 1]);
         expect(entries()[0].title).toBe(DUPLICATE);
         expect(okButton().disabled).toBe(true);
         rename(1, "A");
         expect(marked()).toEqual([]);
         expect(okButton().disabled).toBe(false);
      });

      it("a run with a blocked name is announced with the name error", () => {
         create(true, named("a", "b", "c", "d", "e", "f"));
         settle();
         const said = (i: number) => entries()[i].querySelector(".visually-hidden")?.textContent;
         expect(said(0)).toBeUndefined();
         rename(1, "a");
         expect(said(0)).toBe(" " + DUPLICATE);
         expect(said(1)).toBe(" " + DUPLICATE);
         rename(1, " ");
         expect(said(0)).toBeUndefined();
         expect(said(1)).toBe(" _#(js:richTitle.name.blank)");
      });

      it("bad names don't show the legend size note", () => {
         create(true, named("a", "a", "c", "d", "e", "f"));
         settle();
         expect(dialog.okBlocked).toBe(true);
         expect(notesText()).toEqual([BLOCKED]);
      });

      it("OK sends trimmed names", () => {
         create(true, named("a", "b", "c", "d", "e", "f"));
         settle();
         rename(0, " delta ");
         settle();
         let result: RichTitleDialogResult = null;
         dialog.onCommit.subscribe(r => result = r);
         dialog.ok();
         expect(result.draft.cells[0].runs[0].name).toBe("delta");
      });

      it("an invalid name keeps the preview and Convert to plain working", async () => {
         vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
         create(true, named("a", "b", "c", "d", "e", "f"));
         settle();
         rename(0, "");
         vi.advanceTimersByTime(400);
         const reqs = pending();
         expect(reqs.length).toBe(1);
         reqs[0].flush(previewModel(3));
         comp.detectChanges();
         expect(drawn().width).toBe(3);
         let result: RichTitleDialogResult = null;
         dialog.onCommit.subscribe(r => result = r);
         button("_#(js:Convert to plain title...)").click();
         await vi.advanceTimersByTimeAsync(0);
         expect(result.toPlain).toBe(true);
      });

      it("lists the script's names that no run has and follows a rename", () => {
         showArgs();
         const note = (list: string) => "_#(js:richTitle.scriptRunNames)[" + list + "]";
         create(true, named("delta", "goal", "c", "d", "e", "f"));
         dialog.scriptRunNames = ["delta", "goal"];
         settle();
         expect(text()).not.toContain("richTitle.scriptRunNames");
         rename(0, "change");
         expect(notesText()).toContain(note("\"delta\""));
         expect(okButton().disabled).toBe(false);
         rename(1, "Goal");
         expect(notesText()).toContain(note("\"delta\", \"goal\""));
         rename(0, "delta");
         expect(notesText()).toContain(note("\"goal\""));
         rename(1, "goal");
         expect(text()).not.toContain("richTitle.scriptRunNames");
      });

      it("deleting a run the script names brings the note", () => {
         create(true, named("delta", "b", "c", "d", "e", "f"));
         dialog.scriptRunNames = ["delta"];
         settle();
         entries()[0].click();
         comp.detectChanges();
         button("_#(js:Delete)").click();
         comp.detectChanges();
         expect(text()).toContain("_#(js:richTitle.scriptRunNames)");
      });

      it("shows script names as plain text", () => {
         showArgs();
         const markup = "<img src=x>{{1+1}}";
         create(true, named("a", "b", "c", "d", "e", "f"));
         dialog.scriptRunNames = [markup];
         settle();
         expect(notesText()).toContain("_#(js:richTitle.scriptRunNames)[\"" + markup + "\"]");
         expect(comp.nativeElement.querySelector("img")).toBeNull();
      });

      it("works when the server sends no script names", () => {
         create();
         dialog.scriptRunNames = null;
         settle();
         expect(text()).not.toContain("richTitle.scriptRunNames");
      });
   });
});
