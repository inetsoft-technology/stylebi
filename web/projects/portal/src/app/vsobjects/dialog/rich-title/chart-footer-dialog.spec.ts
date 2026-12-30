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
import { existsSync, readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";
import { CHART_FOOTER, CHART_TITLE, RichTitleCapabilities } from "./rich-title-capabilities";
import {
   RichTitleCellDraft, RichTitleDraft, RichTitlePreviewModel, RichTitleRunDraft
} from "./rich-title-draft";
import {
   addLastUpdated, addRow, canAddLastUpdated, isEmptyFooter, LAST_UPDATED, newFooter
} from "./rich-title-draft-ops";
import { RichTitleDialog, RichTitleDialogResult } from "./rich-title-dialog.component";
import { TONES } from "./rich-title-test-tones";

function run(id: string, extra: Partial<RichTitleRunDraft> = {}): RichTitleRunDraft {
   return {
      type: "text", id, value: "Text " + id, nullText: null, format: null, font: null,
      foreground: null, breakBefore: false, ...extra
   };
}

function cell(row: number, col: number, runs: RichTitleRunDraft[]): RichTitleCellDraft {
   return { row, col, rowSpan: 1, colSpan: 1, hideWhenNarrow: false, box: null, runs };
}

function footer(...rows: [RichTitleRunDraft[], RichTitleRunDraft[]][]): RichTitleDraft {
   return {
      columns: [{ width: "FILL", align: "START" }, { width: "AUTO", align: "END" }],
      rows: rows.map(() => ({ height: 0, vAlign: "BASELINE" as const })),
      cells: rows.flatMap(([start, end], i) => [cell(i, 0, start), cell(i, 1, end)])
         .filter(c => c.runs.length > 0),
      runIdMark: 9
   };
}

const time = (id: string, source: string = LAST_UPDATED) => run(id, { value: "", source });

function previewModel(extra: Partial<RichTitlePreviewModel> = {}): RichTitlePreviewModel {
   return {
      title: {
         width: 300, columnWidths: [], rowHeights: [], columnGap: 0, rowGap: 0, contentHeight: 0,
         laneHeight: 14, offsetY: 0, cells: []
      },
      runs: [], laneWidth: 300, laneHeight: 14, background: "#ffffff", tooTall: false,
      setHeight: 0, sample: false, plainValue: null, flatText: "Source", dark: false, ...extra
   };
}

describe("footer draft", () => {
   it("starts as one row with an empty run at the start, never called title", () => {
      const draft = newFooter();

      expect(draft.columns).toEqual(
         [{ width: "FILL", align: "START" }, { width: "AUTO", align: "END" }]);
      expect(draft.rows.length).toBe(1);
      expect(draft.cells.length).toBe(1);
      expect(draft.cells[0].col).toBe(0);
      expect(draft.cells[0].runs.map(r => [r.id, r.name, r.value])).toEqual([["r1", null, ""]]);
      expect(draft.runIdMark).toBe(1);
   });

   it("adds a word and the time at the end of the row", () => {
      const draft = footer([[run("r1")], [run("r2")]], [[run("r3")], []]);

      const second = addLastUpdated(draft, 1);
      const first = addLastUpdated(draft, 0);

      const end = draft.cells.find(c => c.row === 1 && c.col === 1);
      expect(end.runs.map(r => r.value)).toEqual(["_#(js:chartFooter.updatedText) ", ""]);
      expect(end.runs[1]).toBe(second);
      expect(second.source).toBe("lastUpdated");
      expect(second.format).toMatchObject(
         { format: "DateFormat", dateSpec: "Custom", formatSpec: "yyyy-MM-dd HH:mm z" });
      expect(end.runs[0].source).toBeUndefined();
      expect(end.runs[0].spaceBefore).toBeFalsy();
      // a word after other text keeps a space
      const own = draft.cells.find(c => c.row === 0 && c.col === 1);
      expect(own.runs.map(r => r.id)).toEqual(["r2", "r12", "r13"]);
      expect(own.runs[1].spaceBefore).toBe(true);
      expect(own.runs[2]).toBe(first);
   });

   it("adds no half of the pair to a full or a covered end", () => {
      const runs = Array.from({ length: 11 }, (_, i) => run("r" + (i + 1)));
      const full = footer([[], runs]);
      expect(canAddLastUpdated(full, 0)).toBe(false);
      expect(addLastUpdated(full, 0)).toBeNull();
      expect(full.cells[0].runs.length).toBe(11);
      runs.pop();
      expect(canAddLastUpdated(full, 0)).toBe(true);

      const covered = footer([[run("r1")], []]);
      covered.cells[0].colSpan = 2;
      expect(addLastUpdated(covered, 0)).toBeNull();
   });

   it("has a row limit of its own", () => {
      const draft = footer([[run("r1")], []]);
      expect(addRow(draft, 2)).toBe(true);
      expect(addRow(draft, 2)).toBe(false);
      expect(addRow(draft)).toBe(true);
   });

   it("is empty only when nothing would show", () => {
      expect(isEmptyFooter(newFooter())).toBe(true);
      expect(isEmptyFooter(footer([[run("r1", { value: "  " })], []]))).toBe(true);
      expect(isEmptyFooter(footer([[], []]))).toBe(true);
      expect(isEmptyFooter(footer([[run("r1", { value: "x" })], []]))).toBe(false);
      expect(isEmptyFooter(footer([[], [time("r1")]]))).toBe(false);
      expect(isEmptyFooter(footer([[run("r1", { type: "symbol", value: "" })], []]))).toBe(false);
   });
});

describe("RichTitleDialog of a footer", () => {
   let comp: ComponentFixture<RichTitleDialog>;
   let dialog: RichTitleDialog;
   let http: HttpTestingController;
   let results: RichTitleDialogResult[];
   let cancelled: number;

   function create(draft: RichTitleDraft, rich: boolean = true,
                   caps: RichTitleCapabilities = CHART_FOOTER): void
   {
      comp = TestBed.createComponent(RichTitleDialog);
      dialog = comp.componentInstance;
      dialog.caps = caps;
      dialog.draft = draft;
      dialog.rich = rich;
      dialog.runtimeId = "rt1";
      dialog.objectId = "Chart1";
      dialog.scriptTreeModel = null;
      results = [];
      cancelled = 0;
      dialog.onCommit.subscribe(r => results.push(r));
      dialog.onCancel.subscribe(() => cancelled++);
      comp.detectChanges();
   }

   function requests(): TestRequest[] {
      vi.advanceTimersByTime(400);
      return http.match(r => r.url.indexOf("/rich-title/preview/") >= 0)
         .filter(r => !r.cancelled);
   }

   function settle(model: RichTitlePreviewModel = previewModel()): void {
      http.match(r => r.url.indexOf("/tones") >= 0).forEach(r => r.flush(TONES));
      requests().forEach(r => r.flush(model));
      render();
   }

   function render(): void {
      comp.changeDetectorRef.markForCheck();
      comp.detectChanges();
   }

   function select(id: string): void {
      const owner = dialog.draft.cells.find(c => c.runs.some(r => r.id === id));
      dialog.selectRun(owner, owner.runs.find(r => r.id === id));
      render();
   }

   const el = (): HTMLElement => comp.nativeElement;
   const has = (id: string): boolean => !!el().querySelector("#" + id);
   const button = (label: string): HTMLButtonElement =>
      Array.from(el().querySelectorAll("button")).find(b => b.textContent.trim() === label);
   const notes = (): string[] => Array.from(el().querySelectorAll(".rich-title-preview-note"))
      .map(n => n.textContent.trim());

   beforeEach(() => {
      vi.useFakeTimers();
      TestBed.configureTestingModule({
         imports: [RichTitleDialog, HttpClientTestingModule],
         providers: [{ provide: NgbModal, useValue: { open: vi.fn() } }]
      });
      http = TestBed.inject(HttpTestingController);
   });

   afterEach(() => {
      comp?.nativeElement.remove();
      vi.restoreAllMocks();
      vi.useRealTimers();
   });

   it("previews the draft as a footer, a title's as before", () => {
      create(footer([[run("r1")], [time("r2")]]));
      const own = requests()[0].request.body;
      expect(own.footer).toBe(true);
      expect(own.draft.cells[1].runs[0].source).toBe("lastUpdated");
      expect(http.match(r => r.url.indexOf("/comparison/") >= 0).length).toBe(0);
      comp.destroy();

      create(footer([[run("r1")], []]), true, CHART_TITLE);
      expect("footer" in requests()[0].request.body).toBe(false);
   });

   it("offers text, symbols and the time, no columns and two rows", () => {
      create(footer([[run("r1")], []]));
      settle();

      expect(el().querySelector("modal-header").textContent).toContain("chartFooter.title");
      expect(el().querySelector(".rich-title-chips")).toBeNull();
      expect(button("_#(js:+ Text)")).toBeTruthy();
      expect(button("_#(js:+ Symbol)")).toBeTruthy();

      for(const label of ["_#(js:+ Badge)", "_#(js:+ Progress)", "_#(js:+ Legend)",
                          "_#(js:+ Column)", "_#(js:Convert to plain title...)"])
      {
         expect(button(label)).toBeUndefined();
      }

      const more = button("_#(js:+ Row)");
      more.click();
      render();
      expect(dialog.draft.rows.length).toBe(2);
      expect(more.disabled).toBe(true);
      expect(more.parentElement.getAttribute("title")).toBe("_#(js:chartFooter.rowCap)");
      dialog.addRow();
      expect(dialog.draft.rows.length).toBe(2);
      settle();
   });

   it("names the start and the end of a row", () => {
      create(footer([[run("r1", { value: "a" })], [time("r2"), time("r3", "nextRefresh")]]));
      settle();

      expect(Array.from(el().querySelectorAll(".rich-title-run-entry")).map(e => e.textContent.trim()))
         .toEqual(["_#(js:richTitle.align.start) · _#(js:Text) \"a\"",
                   "_#(js:richTitle.align.end) · _#(js:chartFooter.lastUpdated)",
                   "_#(js:richTitle.align.end) · nextRefresh"]);
      select("r1");
      expect(Array.from(el().querySelectorAll("#rich-title-column option"))
         .map(o => o.textContent.trim()))
         .toEqual(["_#(js:richTitle.align.start)", "_#(js:richTitle.align.end)"]);
      settle();
   });

   it("leaves out what a footer's run or cell can't have", () => {
      const draft = footer([[run("r1"), run("r2", { type: "symbol", value: "", shape: "DOT" })], []]);
      const gone = ["rich-title-name", "rich-title-break", "rich-title-value-run", "rich-title-box",
                    "rich-title-row-span", "rich-title-col-span", "rich-title-cell-align",
                    "rich-title-hide-narrow"];
      create(JSON.parse(JSON.stringify(draft)), true, CHART_TITLE);
      settle();
      select("r1");
      gone.forEach(id => expect(has(id), "premise: a title has " + id).toBe(true));
      comp.destroy();

      create(draft);
      settle();
      select("r1");
      gone.forEach(id => expect(has(id), id).toBe(false));
      ["rich-title-value", "rich-title-type", "rich-title-format-mode", "rich-title-font-mode",
       "rich-title-column", "rich-title-space-before", "rich-title-wrap", "rich-title-cell-valign",
       "rich-title-hide-empty"].forEach(id => expect(has(id), id).toBe(true));
      const values = (id: string) => Array.from(el().querySelectorAll<HTMLOptionElement>(
         "#" + id + " option")).map(o => o.value);
      expect(values("rich-title-type")).toEqual(["text", "symbol"]);
      select("r2");
      expect(values("rich-title-shape")).toEqual(["AUTO", "UP", "DOWN", "FLAT", "DOT"]);
   });

   it("offers no state badge for a rule that only colours", () => {
      const rule: any = {
         name: "Late", conditions: [{ operation: 4 }], foreground: "tone:bad", background: null, font: null
      };
      const draft = () => footer([[run("r1", { highlights: [rule], driver: "=1" })], []]);

      for(const [caps, shown] of [[CHART_TITLE, true], [CHART_FOOTER, false]] as const) {
         create(draft(), true, caps);
         settle();
         select("r1");
         expect(button("+ _#(js:Up/down symbol)")).toBeTruthy();
         expect(!!button("+ _#(js:State badge)")).toBe(shown);
         comp.destroy();
      }
   });

   it("adds the time to the selected row and shows only what it has", () => {
      create(footer([[run("r1")], []], [[run("r2")], []]));
      settle();
      select("r1");

      button("_#(js:chartFooter.addLastUpdated)").click();
      render();

      const added = dialog.selectedRun;
      expect(added.cell.row).toBe(0);
      expect(added.cell.col).toBe(1);
      expect(added.run.source).toBe("lastUpdated");
      expect(el().querySelector("#chart-footer-source").textContent)
         .toContain("_#(js:chartFooter.lastUpdatedHint)");
      ["rich-title-type", "rich-title-value", "rich-title-signed", "rich-title-driver-line",
       "rich-title-hide-empty"].forEach(id => expect(has(id), id).toBe(false));
      expect(el().querySelector("rich-title-highlight-pane")).toBeNull();
      expect(el().querySelector(".rich-title-links")).toBeNull();
      ["rich-title-null-text", "rich-title-format-mode", "rich-title-font-mode"]
         .forEach(id => expect(has(id), id).toBe(true));
      expect(el().querySelector("rich-title-color-field")).toBeTruthy();
      settle();

      // without a selection it goes to the last row
      dialog.selected = null;
      dialog.addLastUpdated();
      expect(dialog.selectedRun.cell.row).toBe(1);
      settle();
   });

   it("keeps the time out of a full end", () => {
      create(footer([[], Array.from({ length: 11 }, (_, i) => run("r" + (i + 1)))]));
      settle();
      const add = button("_#(js:chartFooter.addLastUpdated)");
      expect(add.disabled).toBe(true);
      expect(add.parentElement.getAttribute("title"))
         .toBe("_#(js:A cell can have at most 12 runs.)");
   });

   it("lets only a single row without a time wrap", () => {
      const canWrap = (draft: RichTitleDraft, id: string) => {
         create(draft);
         settle();
         select(id);
         const box = el().querySelector<HTMLInputElement>("#rich-title-wrap");
         const why = el().querySelector("#rich-title-wrap-why")?.textContent.trim() ?? null;
         comp.destroy();
         return box.disabled ? why : "yes";
      };

      expect(canWrap(footer([[run("r1")], [run("r2")]]), "r1")).toBe("yes");
      const why = "_#(js:chartFooter.wrap)";
      expect(canWrap(footer([[run("r1")], [run("r2")]]), "r2")).toBe(why);
      expect(canWrap(footer([[run("r1")], [time("r2")]]), "r1")).toBe(why);
      expect(canWrap(footer([[run("r1")], []], [[run("r2")], []]), "r1")).toBe(why);
   });

   it("says when the chart is too small or its data has no time", () => {
      create(footer([[run("r1")], []]));
      settle();
      expect(notes()).toEqual([]);
      dialog.edited();
      settle(previewModel({ dropped: true, noTime: true }));
      expect(notes()).toEqual(["_#(js:chartFooter.tooSmall)", "_#(js:chartFooter.noTime)"]);
      expect(el().querySelector("vs-rich-title"), "the footer still shows").toBeTruthy();
   });

   it("draws nothing for a new footer and fails nothing", () => {
      create(newFooter(), false);
      settle(previewModel({ title: null, laneHeight: 0 }));
      expect(el().querySelector("vs-rich-title")).toBeNull();
      expect(el().querySelector(".rich-title-preview-error")).toBeNull();
      expect(has("chart-footer-remove")).toBe(false);
   });

   it("OK returns the draft with its sources, moved and edited", () => {
      create(footer([[run("r1"), run("r2")], [time("r3", "nextRefresh"), time("r4")]]));
      settle();
      select("r2");
      button("_#(js:Move up)").click();
      dialog.selectedRun.run.value = "changed";
      dialog.edited();
      settle();
      button("_#(js:OK)").click();

      expect(results.length).toBe(1);
      const back = results[0].draft;
      expect(back.cells[0].runs.map(r => [r.id, r.value]))
         .toEqual([["r2", "changed"], ["r1", "Text r1"]]);
      expect(back.cells[1].runs.map(r => r.source)).toEqual(["nextRefresh", "lastUpdated"]);
      expect(back.cells.flatMap(c => c.runs).some(r => r.id === "title")).toBe(false);
      expect(results[0].toPlain).toBe(false);
   });

   it("Remove footer and an emptied footer return none", () => {
      create(footer([[run("r1")], []]));
      settle();
      button("_#(js:chartFooter.remove)").click();
      expect(results).toEqual(
         [{ draft: null, toPlain: false, plainValue: null, flatText: null }]);
      comp.destroy();

      create(footer([[run("r1")], []]));
      settle();
      select("r1");
      button("_#(js:Delete)").click();
      settle();
      button("_#(js:OK)").click();
      expect(results.length).toBe(1);
      expect(results[0].draft).toBeNull();
      expect(cancelled).toBe(0);
   });

   it("OK on a new footer that shows nothing only closes, and so does Cancel", () => {
      create(newFooter(), false);
      settle(previewModel({ title: null }));
      button("_#(js:OK)").click();
      expect(cancelled).toBe(1);
      button("_#(js:Cancel)").click();
      expect(cancelled).toBe(2);
      expect(results).toEqual([]);
   });

   it("an emptied title is still a title", () => {
      create(newFooter(), true, CHART_TITLE);
      settle();
      button("_#(js:OK)").click();
      expect(results[0].draft).not.toBeNull();
   });

   it("never speaks of a title", () => {
      const rule: any = {
         name: "Late", conditions: [], foreground: "tone:bad", background: null, font: null
      };
      create(footer(
         [[run("r1", { highlights: [rule], font: null }),
           run("r2", { type: "symbol", value: "", shape: "AUTO" })], [time("r3")]],
         [[run("r4", { value: "=x", foreground: "tone:good" })], []]));
      settle(previewModel({
         dropped: true, noTime: true, sample: true,
         runs: ["r1", "r2", "r3", "r4"].map(id => ({
            id, match: null, driverType: "double", driverText: null,
            findings: [{ kind: "SCRIPT", field: "VALUE", message: "x" }] as any
         }))
      }));
      const found = new Set<string>();
      const scan = () => el().querySelectorAll("*").forEach(e => {
         const texts = ["title", "aria-label", "placeholder"].map(a => e.getAttribute(a) ?? "");
         e.childNodes.forEach(n => texts.push(n.nodeType === Node.TEXT_NODE ? n.textContent : ""));
         texts.filter(t => /\btitles?\b/i.test(t.replace(/richTitle\.|chartFooter\.title/g, "")))
            .forEach(t => found.add(t.trim()));
      });

      for(const id of ["r1", "r2", "r3", "r4"]) {
         select(id);
         scan();
      }

      dialog.selectRow(0);
      render();
      scan();
      expect(Array.from(found)).toEqual([]);
   });
});

describe("the footer's strings", () => {
   const root = (() => {
      let dir = dirname(fileURLToPath(import.meta.url));

      while(!existsSync(join(dir, "community-examples"))) {
         if(dirname(dir) === dir) {
            throw new Error("no folder of the catalogs above the spec");
         }

         dir = dirname(dir);
      }

      return dir;
   })();
   const files = ["core/src/main/resources/inetsoft/util/srinter.properties"].concat(
      ["en_US", "fr_FR", "ja_JP", "zh_CN"]
         .map(l => "community-examples/localize/srinter_" + l + ".properties"));
   const entries = (file: string) => new Map<string, string>(readFileSync(join(root, file), "latin1").split(/\r?\n/)
      .filter(l => l.startsWith("chartFooter.")).map(l => l.split(/=(.*)/s).slice(0, 2) as any));

   it("are in every catalog and translated", () => {
      const app = join(root, "web/projects/portal/src/app");
      const used = new Set<string>();

      for(const file of ["vsobjects/dialog/rich-title/rich-title-capabilities.ts",
                         "vsobjects/dialog/rich-title/rich-title-draft-ops.ts",
                         "vsobjects/dialog/rich-title/rich-title-dialog.component.html",
                         "vsobjects/dialog/rich-title/rich-title-run-pane.component.html",
                         "vsobjects/dialog/graph/chart-general-pane.component.html",
                         "vsobjects/action/chart-actions.ts"])
      {
         for(const m of readFileSync(join(app, file), "utf-8")
            .matchAll(/_#\(js:(chartFooter\.[A-Za-z]+)\)/g))
         {
            used.add(m[1]);
         }
      }

      const base = entries(files[0]);
      expect(Array.from(base.keys()).sort()).toEqual(Array.from(used).sort());
      expect(used.size).toBe(15);

      for(const file of files) {
         const own = entries(file);
         expect(Array.from(own.keys())).toEqual(Array.from(base.keys()));

         for(const [key, value] of own) {
            expect(value.trim()).not.toBe("");
            expect(/^[\x20-\x7e]*$/.test(value), file + " " + key).toBe(true);
            expect(value === base.get(key), file + " " + key)
               .toBe(file === files[0] || file.includes("en_US"));
         }
      }
   });
});
