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
import { HttpClientTestingModule, HttpTestingController } from "@angular/common/http/testing";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { Tool } from "../../../../../../shared/util/tool";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import {
   CHART_FOOTER, CHART_TITLE, KPI_CARD, RichTitleCapabilities, TABLE_TITLE
} from "./rich-title-capabilities";
import { RichTitleDialog, RichTitleDialogResult } from "./rich-title-dialog.component";
import { RichTitleDraft, RichTitleRunDraft } from "./rich-title-draft";
import { RichTitleHighlightPane } from "./rich-title-highlight-pane.component";
import { RichTitleRunPane } from "./rich-title-run-pane.component";
import { TONES } from "./rich-title-test-tones";

function run(id: string, extra: Partial<RichTitleRunDraft> = {}): RichTitleRunDraft {
   return {
      type: "text", id, name: id, value: "Sales", nullText: null, format: null, font: null, foreground: null,
      breakBefore: false, highlights: [{ name: "Better", conditions: [{ operation: 4 }], foreground: null, background: null, font: null }],
      ...extra
   };
}

// a piece of every kind a card has, and what an author can add
function cardDraft(): RichTitleDraft {
   return {
      columns: Array.from({ length: 4 }, () => ({ width: "AUTO" as const, align: "START" as const })),
      rows: Array.from({ length: 6 }, () => ({ height: 0, vAlign: "BASELINE" as const })), runIdMark: 9,
      cells: [{
         row: 0, col: 0, rowSpan: 1, colSpan: 1, hideWhenNarrow: false,
         box: { background: null, foreground: null, radius: 0, fill: false, padding: { top: 0, left: 0, bottom: 0, right: 0 } },
         runs: [
            run("label"), run("value", { value: "=card.value", valueRun: true }), run("icon", { type: "icon", icon: "coin", iconSize: 16 }),
            run("direction", { type: "symbol", value: "", shape: "AUTO", driver: "=card.change" }),
            run("trend", { type: "trend", trendType: "LINE", trendWidth: 0, trendHeight: 32 }),
            run("target", { type: "progress", value: "=card.value", target: "=card.target" }),
            run("info", { type: "symbol", value: "", shape: "INFO", tooltip: "Net" }), run("badge", { type: "badge", value: "new" })
         ]
      }]
   };
}

describe("RichTitleDialog of a card", () => {
   const PREVIEW = "../api/composer/vs/kpi-card/advanced-preview/";
   let comp: ComponentFixture<RichTitleDialog>;
   let dialog: RichTitleDialog;
   let http: HttpTestingController;
   let previews: any[];
   let urls: string[];

   function create(caps: RichTitleCapabilities = KPI_CARD, extra: Partial<RichTitleDialog> = {}): void {
      comp = TestBed.createComponent(RichTitleDialog);
      dialog = comp.componentInstance;
      previews = [];
      urls = [];
      Object.assign(dialog, { draft: cardDraft(), rich: true, runtimeId: "rt", objectId: "Text1", caps, ...extra });
      settle();
   }

   function settle(extra: any = {}): void {
      comp.changeDetectorRef.markForCheck();
      comp.detectChanges();
      vi.advanceTimersByTime(400);
      http.match(() => true).filter(r => !r.cancelled).forEach(r => {
         const url = r.request.url;
         urls.push(url);

         if(url.includes("preview/")) {
            previews.push(r.request);
         }

         r.flush(url.includes("/tones") ? TONES : url.includes("/icons") ? [{ name: "coin", path: "M0 0" }] :
            !url.includes("preview/") ? [] : {
               title: { width: 200, columnWidths: [], rowHeights: [], columnGap: 0, rowGap: 0, contentHeight: 0, laneHeight: 20, offsetY: 0, cells: [] },
               runs: [{ id: "value", findings: [{ kind: "SCRIPT", field: "VALUE", message: "boom" }], match: null, driverType: "double", driverText: null }],
               laneWidth: 200, laneHeight: 90, background: "#fff", tooTall: true, setHeight: 60, sample: true, plainValue: "", flatText: "flat",
               dark: false, series: [], legendOffer: true, footnoteNote: true, missingTitleFont: "Foo", ...extra
            });
      });
      comp.changeDetectorRef.markForCheck();
      comp.detectChanges();
   }

   const el = (): HTMLElement => comp.nativeElement;
   const buttons = (): string[] => Array.from(el().querySelectorAll("button")).map(b => b.textContent.trim());

   function select(id: string): void {
      const cell = dialog.draft.cells[0];
      dialog.selectRun(cell, cell.runs.find(r => r.id === id));
      settle();
   }

   /** Every text and hint shown with each piece, a row and a column selected. */
   function words(): Set<string> {
      const found = new Set<string>();
      const read = () => {
         el().querySelectorAll("*").forEach(e => {
            ["title", "aria-label", "placeholder"].forEach(name => found.add(e.getAttribute(name) ?? ""));
            e.childNodes.forEach(n => found.add(n.nodeType === Node.TEXT_NODE ? n.textContent.trim() : ""));
         });
         found.add((el().querySelector("modal-header") as any)?.title ?? "");
      };
      dialog.draft.cells[0].runs.forEach(r => {
         select(r.id);
         read();
      });
      dialog.selectRow(0);
      settle();
      read();
      dialog.selectColumn(0);
      settle();
      read();
      return found;
   }

   beforeEach(() => {
      vi.useFakeTimers();
      TestBed.configureTestingModule({
         imports: [RichTitleDialog, HttpClientTestingModule], providers: [{ provide: NgbModal, useValue: { open: vi.fn() } }]
      });
      http = TestBed.inject(HttpTestingController);
   });

   afterEach(() => {
      vi.restoreAllMocks();
      comp?.destroy();
      vi.useRealTimers();
   });

   it("should offer icon and trend, and nothing of a chart", () => {
      create();
      const names = buttons();
      expect(names).toEqual(expect.arrayContaining(["_#(js:+ Text)", "_#(js:+ Symbol)", "_#(js:+ Badge)", "_#(js:+ Progress)",
         "_#(js:+ Icon)", "_#(js:+ Trend)"]));
      expect(names.filter(name => /Legend|legend|plain/.test(name))).toEqual([]);
      expect(el().querySelector("rich-title-comparison-menu")).toBeNull();
      expect(urls.some(url => url.includes("/comparison/"))).toBe(false);
      select("info");
      expect(el().querySelector("#rich-title-footnote")).toBeNull();
   });

   it("should have no way back to a plain title, which the others keep", () => {
      create();
      expect(buttons()).not.toContain("_#(js:Convert to plain title...)");

      for(const caps of [CHART_TITLE, TABLE_TITLE]) {
         create(caps);
         expect(buttons()).toContain("_#(js:Convert to plain title...)");
      }
   });

   it("should preview the draft with the unsaved settings, at an address of its own", () => {
      const overrides: any = { pane: { card: { accent: "#123456" } }, data: { table: "T" }, width: 220, followContent: true };
      create(KPI_CARD, { overrides });
      expect(previews.length).toBe(1);
      expect(previews[0].url).toBe(PREVIEW + "Text1/rt");
      expect(previews[0].body).toEqual({ draft: dialog.draft, ...overrides, openedPlain: false });

      for(const caps of [CHART_TITLE, TABLE_TITLE, CHART_FOOTER]) {
         create(caps);
         expect(previews[0].url).toBe("../api/composer/vs/rich-title/preview/Text1/rt");
      }
   });

   it("should ask once more after a cancelled read of the card's data", () => {
      create();
      const last = dialog.preview;
      const cancelled = () => {
         vi.advanceTimersByTime(400);
         const sent = http.match(r => r.url.includes("preview/")).filter(r => !r.cancelled);
         sent.forEach(r => r.flush(null, { status: 204, statusText: "No Content" }));
         return sent.map(r => r.request.body);
      };
      dialog.edited();
      const [first] = cancelled();
      expect(dialog.previewError).toBeNull();
      expect(cancelled()).toEqual([first]);
      expect(cancelled()).toEqual([]);
      expect([dialog.preview, dialog.previewError]).toEqual([last, "_#(js:The preview is not available.)"]);

      // the second try is answered
      dialog.edited();
      cancelled();
      settle();
      expect(dialog.previewError).toBeNull();
      expect(dialog.preview).not.toBe(last);
   });

   it("should have a heading of its own", () => {
      const heading = () => comp.debugElement.query(By.css("modal-header")).componentInstance.title;
      create();
      expect(heading()).toBe("_#(js:composer.vs.kpiCard.advanced.heading)");
      create(TABLE_TITLE);
      expect(heading()).toBe("_#(js:Rich Title)");
      create(CHART_FOOTER);
      expect(heading()).toBe("_#(js:chartFooter.title)");
   });

   it("should speak of the card, never of a title, a chart or a table", () => {
      create(KPI_CARD, { scriptSetsTitle: true, scriptRunNames: ["gone"] });
      const said = Array.from(words());
      expect(said.length).toBeGreaterThan(100);
      // keys of texts that name no object
      const neutral = /^(row|column) |richTitle\.|_#\(js:(Chart Bar|Title Case)/;
      expect(said.filter(word => /\btitle|\bchart|\btable/i.test(word) && !neutral.test(word))).toEqual([]);

      for(const key of ["heading", "scriptNote", "scriptRunNames", "failure", "font", "size", "place", "whole", "spokenHint", "rowCap",
         "columnCap", "columnWidth", "valueRun", "narrow", "inheritedColour", "missingFont", "tooTall", "inside"])
      {
         expect(said.some(word => word.includes(`composer.vs.kpiCard.advanced.${key})`)) || key === "heading", key).toBe(true);
      }
   });

   it("should tell the room inside the card, and draw the preview in it", () => {
      vi.spyOn(Tool, "formatCatalogString");
      create();
      const header = () => el().querySelector(".rich-title-preview-header").textContent;
      const box = el().querySelector<HTMLElement>(".rich-title-preview-box").style;
      expect(header()).toContain("_#(js:composer.vs.kpiCard.advanced.inside)");
      expect(header()).not.toContain("_#(js:Width)");
      expect(Tool.formatCatalogString).toHaveBeenCalledWith("_#(js:composer.vs.kpiCard.advanced.inside)", [200, 90]);
      expect([box.width, box.height]).toEqual(["200px", "90px"]);

      for(const caps of [CHART_TITLE, TABLE_TITLE, CHART_FOOTER]) {
         create(caps);
         expect(header()).toContain("_#(js:Width) 200 px · _#(js:height) 90 px");
      }
   });

   it("should start an added run with the style of the card's own lines, and of no other object's", () => {
      const add = (kind: string) => {
         dialog.draft.cells[0].runs.splice(1);
         select("label");
         Array.from(el().querySelectorAll("button")).find(b => b.textContent.trim() === `_#(js:+ ${kind})`).click();
         settle();
         const { type, font, foreground } = dialog.draft.cells[0].runs[1];
         return [type, font && [font.fontFamily, font.fontSize, font.fontWeight], foreground];
      };
      const plain = ["Default", "12", "normal"];
      create();
      expect(["Text", "Symbol", "Badge", "Icon", "Trend", "Progress"].map(add)).toEqual([
         ["text", plain, "tone:muted"], ["symbol", plain, null], ["badge", plain, null], ["icon", plain, null],
         ["trend", plain, null], ["progress", null, null]
      ]);

      // in an empty row too, and each with a font of its own
      dialog.selectRow(5);
      settle();
      dialog.addText();
      const added = dialog.draft.cells.find(cell => cell.row === 5).runs[0];
      expect([added.font.fontSize, added.foreground]).toEqual(["12", "tone:muted"]);
      expect(added.font).not.toBe(KPI_CARD.runStyle.font);

      for(const caps of [CHART_TITLE, TABLE_TITLE]) {
         create(caps);
         expect(["Text", "Symbol", "Badge"].map(add)).toEqual([["text", null, null], ["symbol", null, null], ["badge", null, null]]);
      }
   });

   it("should show the card's accent where a bar, an icon or a trend has no colour", () => {
      const inks = () => ["target", "icon", "trend"].map(id => {
         select(id);
         return [comp.debugElement.query(By.directive(RichTitleRunPane)).componentInstance.barInk,
            comp.debugElement.query(By.directive(RichTitleHighlightPane)).componentInstance.runInk,
            comp.debugElement.query(By.directive(RichTitleHighlightPane)).componentInstance.chip({ name: "x" }).ink];
      });
      create(KPI_CARD, { accent: "#9a2ddc" });
      expect(new Set(inks().flat())).toEqual(new Set(["#9a2ddc"]));
      create(TABLE_TITLE);
      expect(new Set(inks().flat())).toEqual(new Set(["#0490ff"]));
   });

   it("should hand back an unedited title as it came", () => {
      create();
      const results: RichTitleDialogResult[] = [];
      dialog.onCommit.subscribe(result => results.push(result));
      dialog.ok();
      settle();
      expect(results).toEqual([{ draft: cardDraft(), toPlain: false, plainValue: null, flatText: "flat" }]);
   });
});
