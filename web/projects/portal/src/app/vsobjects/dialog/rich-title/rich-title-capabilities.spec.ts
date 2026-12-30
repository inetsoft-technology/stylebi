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
import { HttpClientTestingModule, HttpTestingController } from "@angular/common/http/testing";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { existsSync, readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";
import { CHART_TITLE, RichTitleCapabilities, TABLE_TITLE } from "./rich-title-capabilities";
import { findingText } from "./rich-title-checks";
import {
   RichTitleDraft, RichTitlePreviewModel, RichTitleRunDraft, RichTitleSeriesOption
} from "./rich-title-draft";
import { RichTitleCellPane } from "./rich-title-cell-pane.component";
import { RichTitleColorField } from "./rich-title-color-field.component";
import { RichTitleDialog, RichTitleDialogResult } from "./rich-title-dialog.component";
import { RichTitleRunPane } from "./rich-title-run-pane.component";
import { driverUsers, hideLabel } from "./rich-title-rule-ops";
import { TONES } from "./rich-title-test-tones";

const SERIES: RichTitleSeriesOption[] = [{
   key: "f=Region;v=East", label: "East", color: "#112233", fixed: true, measure: false,
   field: "Region", aggregate: null
}];
const SERIES_COLOUR = "series:f=Region;v=East";
const LEGEND = {
   legends: [{ type: "color", field: "R", targets: ["C"], node: false, dimension: true }],
   symbolSize: 99
};

function run(id: string, extra: Partial<RichTitleRunDraft> = {}): RichTitleRunDraft {
   return {
      type: "text", id, value: "Sales", nullText: null, format: null, font: null,
      foreground: null, breakBefore: false, ...extra
   };
}

function draftOf(...runs: RichTitleRunDraft[]): RichTitleDraft {
   return {
      columns: [{ width: "AUTO", align: "START" }],
      rows: [{ height: 0, vAlign: "BASELINE" }],
      cells: [{ row: 0, col: 0, rowSpan: 1, colSpan: 1, hideWhenNarrow: false, box: null, runs }],
      runIdMark: runs.length
   };
}

// one run of every kind, each with a rule where it can have one
function everyKind(): RichTitleDraft {
   const rule = () => [{
      name: "Better", conditions: [{ operation: 4 }], foreground: "tone:good", background: null,
      font: null
   }] as any;
   const draft = draftOf(
      run("title", { highlights: rule(), hideWhenEmpty: true }),
      run("r2", { type: "symbol", value: "", shape: "AUTO", highlights: rule() }),
      run("r3", { type: "symbol", value: "", shape: "INFO", tooltip: "Net of refunds" }),
      run("r4", { type: "badge", value: "72", shape: "AUTO", highlights: rule() }),
      run("r5", { type: "progress", value: "7", target: "10", highlights: rule() }));
   draft.cells[0].box = {
      background: null, foreground: null, radius: 0, fill: false,
      padding: { top: 3, left: 8, bottom: 3, right: 8 }
   };
   return draft;
}

// everything a server could send for any host
function previewModel(extra: Partial<RichTitlePreviewModel> = {}): RichTitlePreviewModel {
   return {
      title: {
         width: 300, columnWidths: [], rowHeights: [], columnGap: 0, rowGap: 0, contentHeight: 0,
         laneHeight: 20, offsetY: 0, cells: []
      },
      runs: [], laneWidth: 300, laneHeight: 40, background: "#ffffff", tooTall: false,
      setHeight: 60, sample: true, plainValue: "Sales", flatText: "Sales", dark: false,
      series: SERIES, legendOffer: true, footnoteNote: true, ...extra
   };
}

describe("RichTitleDialog capabilities", () => {
   const COMPARISON = "../api/composer/vs/rich-title/comparison/";
   let comp: ComponentFixture<RichTitleDialog>;
   let dialog: RichTitleDialog;
   let http: HttpTestingController;

   function create(caps: RichTitleCapabilities | null, draft: RichTitleDraft = everyKind(),
                   set: (d: RichTitleDialog) => void = () => {}): void
   {
      comp = TestBed.createComponent(RichTitleDialog);
      dialog = comp.componentInstance;
      dialog.draft = draft;
      dialog.rich = true;
      dialog.runtimeId = "rt1";
      dialog.objectId = "Table1";
      dialog.scriptTreeModel = null;

      if(caps) {
         dialog.caps = caps;
      }

      set(dialog);
      comp.detectChanges();
   }

   function settle(model: RichTitlePreviewModel = previewModel()): void {
      vi.advanceTimersByTime(400);
      http.match(r => r.url.indexOf("/tones") >= 0).forEach(r => r.flush(TONES));
      http.match(r => r.url.indexOf("/preview/") >= 0).filter(r => !r.cancelled)
         .forEach(r => r.flush(model));
      comp.detectChanges();
   }

   function select(id: string): void {
      const cell = dialog.draft.cells.find(c => c.runs.some(r => r.id === id));
      dialog.selectRun(cell, cell.runs.find(r => r.id === id));
      comp.changeDetectorRef.markForCheck();
      comp.detectChanges();
   }

   const el = (): HTMLElement => comp.nativeElement;
   const labels = (within: string): string[] =>
      Array.from(el().querySelectorAll<HTMLButtonElement>(within + " button"))
         .map(b => b.textContent.trim());
   // the texts and the hints
   const words = (): string[] => {
      const found: string[] = [];
      el().querySelectorAll("*").forEach(e => {
         ["title", "aria-label", "tooltip", "placeholder"].forEach(name => {
            if(e.getAttribute(name)) {
               found.push(e.getAttribute(name));
            }
         });
         e.childNodes.forEach(n => {
            if(n.nodeType === Node.TEXT_NODE && n.textContent.trim()) {
               found.push(n.textContent.trim());
            }
         });
      });
      comp.debugElement.queryAll(By.css("dynamic-combo-box"))
         .forEach(d => found.push(d.componentInstance.tooltip || ""));
      return found;
   };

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

   it("is a chart's unless told otherwise", () => {
      create(null);
      expect(dialog.caps).toBe(CHART_TITLE);
   });

   it("asks for the comparison for a chart only", () => {
      create(TABLE_TITLE);
      settle();
      expect(http.match(r => r.url.startsWith(COMPARISON)).length).toBe(0);
      // the output list has nothing to do with a chart
      expect(http.match(r => r.url.indexOf("/text-values/Table1/") >= 0).length).toBe(1);
      comp.destroy();

      create(CHART_TITLE);
      expect(http.match(r => r.url.startsWith(COMPARISON)).length).toBe(1);
   });

   it("leaves the legend and comparison choices out of a table's buttons", () => {
      create(TABLE_TITLE);
      settle();
      expect(labels(".rich-title-run-buttons")).toEqual([
         "_#(js:+ Text)", "_#(js:+ Symbol)", "_#(js:+ Badge)", "_#(js:+ Progress)",
         "_#(js:Move up)", "_#(js:Move down)", "_#(js:Delete)"
      ]);
      expect(el().querySelector("rich-title-comparison-menu")).toBeNull();
      // no empty wrapper stays behind
      el().querySelectorAll(".rich-title-run-buttons > *").forEach(e =>
         expect(e.matches("button") || !!e.querySelector("button")).toBe(true));
   });

   it("offers a chart everything before and after a table", () => {
      for(const caps of [CHART_TITLE, TABLE_TITLE, null, TABLE_TITLE, CHART_TITLE]) {
         create(caps);
         settle();
         const chart = caps !== TABLE_TITLE;
         expect(labels(".rich-title-run-buttons").includes("_#(js:+ Legend)")).toBe(chart);
         expect(!!el().querySelector("rich-title-comparison-menu")).toBe(chart);
         expect(!!el().querySelector("#rich-title-hide-legend")).toBe(chart);
         select("title");
         expect(labels("rich-title-run-pane rich-title-color-field").includes("_#(js:Series)"))
            .toBe(chart);
         select("r3");
         expect(!!el().querySelector("#rich-title-footnote")).toBe(chart);
         comp.destroy();
      }
   });

   it("offers a table neither Hide legend nor its undo, and never sends them", () => {
      create(TABLE_TITLE, everyKind(), d => {
         d.hideColorLegend = true;
         d.legendSymbols = LEGEND;
      });
      settle();
      expect(el().querySelector("#rich-title-hide-legend")).toBeNull();
      expect(el().querySelector("#rich-title-legend-undo")).toBeNull();
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      dialog.ok();
      expect(result.draft).toBe(dialog.draft);
      expect("hideColorLegend" in result).toBe(false);
      expect("legendSymbols" in result).toBe(false);
   });

   it("previews a table without legend edits", () => {
      create(TABLE_TITLE, everyKind(), d => d.legendSymbols = LEGEND);
      vi.advanceTimersByTime(400);
      const requests = http.match(r => r.url.indexOf("/preview/") >= 0);
      expect(requests.length).toBe(1);
      expect("legendSymbols" in requests[0].request.body).toBe(false);
   });

   it("offers no series colour on any of a table's runs, boxes or rules", () => {
      create(TABLE_TITLE);
      settle();

      for(const id of ["title", "r2", "r3", "r4", "r5"]) {
         select(id);
         expect(el().querySelector("rich-title-run-pane"), id).not.toBeNull();
         expect(labels(".rich-title-detail"), id).not.toContain("_#(js:Series)");
      }
   });

   it("keeps every other part for a table", () => {
      create(TABLE_TITLE);
      settle();
      select("title");
      expect(Array.from(el().querySelectorAll<HTMLOptionElement>("#rich-title-type option"))
         .map(o => o.value)).toEqual(["text", "symbol", "badge"]);
      ["rich-title-highlight-pane", "rich-title-cell-pane", "rich-title-box-highlight",
       "rich-title-title-pane", "#rich-title-name", "#rich-title-value", "#rich-title-hide-empty",
       "#rich-title-column", "#rich-title-value-run"]
         .forEach(q => expect(el().querySelector(q), q).not.toBeNull());
      select("r3");
      expect(el().querySelector("#rich-title-tooltip")).not.toBeNull();
      select("r4");
      expect(el().querySelector("#rich-title-polarity")).not.toBeNull();
      expect(el().querySelector("#rich-title-state-word")).not.toBeNull();
      select("r5");
      expect(el().querySelector("#rich-title-target")).not.toBeNull();
      expect(labels(".rich-title-footer")).toContain("_#(js:Convert to plain title...)");
   });

   it("leaves no group empty on a table", () => {
      create(TABLE_TITLE);
      settle();

      for(const id of ["title", "r2", "r3", "r4", "r5"]) {
         select(id);
         const groups = el().querySelectorAll(
            ".rich-title-group, .rich-title-kids, .rich-title-detail [role=group]");
         expect(groups.length).toBeGreaterThan(3);
         groups.forEach(g => expect(
            !!g.querySelector("button, input, select, textarea, .rich-title-why"),
            id + ": " + g.outerHTML.substring(0, 160)).toBe(true));
      }
   });

   it("says table where a chart's dialog says chart", () => {
      create(TABLE_TITLE, draftOf(run("r1")), d => {
         d.scriptSetsTitle = true;
         d.scriptRunNames = ["delta"];
      });
      settle();
      const notes = Array.from(el().querySelectorAll(".rich-title-preview-note"))
         .map(n => n.textContent.trim());
      expect(notes).toContain(TABLE_TITLE.texts.sample);
      expect(notes).toContain(TABLE_TITLE.texts.scriptNote);
      expect(notes).toContain(dialog.scriptRunNamesNote);
      expect(dialog.scriptRunNamesNote).toContain("richTitle.scriptRunNames.table");
      // the footnote note isn't among them
      expect(notes.length).toBe(3);
      select("r1");
      const wrap: RichTitleCellPane =
         comp.debugElement.query(By.directive(RichTitleCellPane)).componentInstance;
      expect(wrap.wrapTitle).toBe("_#(js:Only a cell in a Fill column wraps.)");
      expect(el().querySelector("#rich-title-hide-empty").getAttribute("title"))
         .toBe(TABLE_TITLE.texts.missing);
      expect(Array.from(el().querySelectorAll("rich-title-rule-list [title]"))
         .map(e => e.getAttribute("title"))).toContain(TABLE_TITLE.texts.thresholds);
   });

   it("shows a stored series colour on a table as inherited, and lets it go", () => {
      create(TABLE_TITLE, draftOf(run("r1", { foreground: SERIES_COLOUR, hideWhenEmpty: true })));
      settle();
      select("r1");
      const field = comp.debugElement.query(By.css("rich-title-run-pane rich-title-color-field"));
      const inherit = field.nativeElement.querySelector("button") as HTMLButtonElement;
      expect(inherit.getAttribute("aria-pressed")).toBe("true");
      expect(field.nativeElement.querySelector(".rich-title-series-bound")).toBeNull();
      expect(el().querySelector("#rich-title-add-dot")).toBeNull();
      expect(el().querySelector("label[for=rich-title-hide-empty]").textContent.trim())
         .toBe("_#(js:Hide when the value is missing)");
      expect(dialog.draft.cells[0].runs[0].foreground).toBe(SERIES_COLOUR);
      inherit.click();
      expect(dialog.draft.cells[0].runs[0].foreground).toBeNull();
   });

   it("keeps a stored legend run on a table editable, without the chart's settings", () => {
      create(TABLE_TITLE, draftOf(run("r1"), run("r2", { type: "key", value: "" })));
      settle(previewModel({
         keyEmpty: false,
         legendSymbols: {
            legends: LEGEND.legends, symbolSize: 99, symbolRoundCorners: false, symbolDot: false,
            dotVisible: false, shapeVisible: true
         } as any
      }));
      select("r2");
      expect(el().querySelector("#rich-title-group-symbols")).toBeNull();
      expect(dialog.okBlocked).toBe(false);
      dialog.deleteSelectedRun();
      expect(dialog.draft.cells[0].runs.map(r => r.id)).toEqual(["r1"]);
   });

   it("names a failing expression's effect by host and field", () => {
      const value = { kind: "SCRIPT", field: "VALUE", message: "boom" } as const;
      const lead = "_#(js:This expression failed:) boom";
      expect(findingText(value)).toBe(lead + " " + CHART_TITLE.texts.failure);
      expect(findingText(value, TABLE_TITLE)).toBe(lead + " " + TABLE_TITLE.texts.failure);

      for(const field of ["DRIVER", "TOOLTIP", "LEADING_DRIVER", "TARGET", "NULL_TEXT"] as const) {
         expect(findingText({ ...value, field }, TABLE_TITLE), field).toBe(lead);
         expect(findingText({ ...value, field }), field)
            .toBe(lead + " " + CHART_TITLE.texts.failure);
      }

      expect(findingText({ ...value, rule: "Better" }, TABLE_TITLE)).toBe(lead);
   });

   it("tells a table's author which run failed", () => {
      create(TABLE_TITLE);
      const finding = { kind: "SCRIPT" as const, field: "VALUE" as const, message: "boom" };
      settle(previewModel({
         runs: ["title", "r5"].map(id => ({ id, findings: [finding] } as any)),
         altTextError: "bad"
      }));
      const said = () => Array.from(el().querySelectorAll("rich-title-run-pane [role=note]"))
         .map(n => n.textContent.trim());
      select("title");
      expect(said()).toContain(
         "_#(js:This expression failed:) boom " + TABLE_TITLE.texts.failure);
      // a bar draws no missing text
      select("r5");
      expect(said()).toContain("_#(js:This expression failed:) boom");
      expect(el().querySelector("rich-title-title-pane").textContent)
         .toContain("_#(js:This expression failed:) bad");
      expect(el().textContent).not.toContain("Failed to generate graph");
   });

   describe("in the catalogs", () => {
      const ROOT = join(dirname(fileURLToPath(import.meta.url)), "../../../../../../../..");
      const FILES = [
         "core/src/main/resources/inetsoft/util/srinter.properties",
         ...["en_US", "fr_FR", "ja_JP", "zh_CN"].map(
            l => `community-examples/localize/srinter_${l}.properties`)
      ].map(f => join(ROOT, f));
      // graph, グラフ, チャート, 图表
      const CHART_WORD = /chart|graph|\u30b0\u30e9\u30d5|\u30c1\u30e3\u30fc\u30c8|\u56fe\u8868/i;

      function load(file: string): Map<string, string> {
         const unescape = (s: string) => s.replace(/\\u([0-9a-fA-F]{4})|\\(.)/g,
            (_, hex, ch) => hex ? String.fromCharCode(parseInt(hex, 16)) : ch);
         const entries = new Map<string, string>();

         for(const line of readFileSync(file, "latin1").split(/\r?\n/)) {
            const match = /^((?:\\.|[^=:\\])+)=(.*)$/.exec(line);

            if(match && !line.startsWith("#")) {
               entries.set(unescape(match[1]), unescape(match[2]));
            }
         }

         return entries;
      }

      const keysIn = (text: string): string[] =>
         Array.from(text.matchAll(/_#\((?:js:)?([^)]*)\)/g)).map(m => m[1]);

      it("has every table text in all five, in words that fit a table", () => {
         for(const file of FILES) {
            expect(existsSync(file), file).toBe(true);
            const catalog = load(file);
            const english = /srinter(_en_US)?\.properties$/.test(file);

            for(const text of Object.values(TABLE_TITLE.texts)) {
               // the key ends at the first bracket
               expect(text).toMatch(/^_#\(js:[^()]+\)$/);
               const key = keysIn(text)[0];
               const value = catalog.get(key);
               expect(value, `${file}: ${key}`).toBeTruthy();
               expect(value).not.toMatch(CHART_WORD);
               expect(value === key || key.startsWith("richTitle.")).toBe(
                  english || key.startsWith("richTitle."));
            }
         }
      });

      it("shows a table's author no word for a chart in any language", () => {
         const catalogs = FILES.map(load);
         const chartWords = (caps: RichTitleCapabilities): Set<string> => {
            create(caps, everyKind(), d => {
               d.scriptSetsTitle = true;
               d.scriptRunNames = ["delta"];
            });
            const failed = (field: string) => ({ kind: "SCRIPT", field, message: "m" } as any);
            settle(previewModel({
               tooTall: true, altTextError: "bad",
               runs: ["title", "r2", "r3", "r4", "r5"].map(id => ({
                  id, findings: [failed("VALUE"), failed("DRIVER"), failed("TOOLTIP")]
               } as any))
            }));
            const found = new Set<string>();

            for(const id of ["title", "r2", "r3", "r4", "r5"]) {
               select(id);

               for(const key of words().flatMap(keysIn)) {
                  if(CHART_WORD.test(key) ||
                     catalogs.some(c => CHART_WORD.test(c.get(key) ?? "")))
                  {
                     found.add(key);
                  }
               }
            }

            comp.destroy();
            return found;
         };

         expect(Array.from(chartWords(TABLE_TITLE))).toEqual([]);
         expect(chartWords(CHART_TITLE).size).toBeGreaterThan(5);
      });
   });
});

describe("rich title panes outside a dialog", () => {
   it("are a chart's", () => {
      TestBed.configureTestingModule({
         imports: [RichTitleColorField, RichTitleRunPane, HttpClientTestingModule],
         providers: [{ provide: NgbModal, useValue: { open: vi.fn() } }]
      });
      const field = TestBed.createComponent(RichTitleColorField);
      field.componentInstance.tones = TONES;
      field.componentInstance.series = SERIES;
      field.detectChanges();
      expect(field.nativeElement.textContent).toContain("_#(js:Series)");
      const pane = TestBed.createComponent(RichTitleRunPane);
      expect(pane.componentInstance.titleCaps()).toBe(CHART_TITLE);
   });

   it("name a series only where series apply", () => {
      const bound = run("r1", { foreground: SERIES_COLOUR, hideWhenEmpty: true });
      expect(hideLabel(bound)).toBe("_#(js:Hide when its series isn't in the chart)");
      expect(hideLabel(bound, false)).toBe("_#(js:Hide when the value is missing)");
      expect(driverUsers(bound)).not.toContain("_#(js:Hide when missing)");
      expect(driverUsers(bound, false)).toContain("_#(js:Hide when missing)");
   });
});
