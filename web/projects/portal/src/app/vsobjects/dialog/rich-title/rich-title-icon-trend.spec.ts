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
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";
import { CHART_FOOTER, CHART_TITLE, RichTitleCapabilities, TABLE_TITLE } from "./rich-title-capabilities";
import { hasClientNotes } from "./rich-title-checks";
import { RichTitleColorField } from "./rich-title-color-field.component";
import { RichTitleDialog, RichTitleDialogResult } from "./rich-title-dialog.component";
import {
   RichTitleDraft, RichTitlePreviewModel, RichTitleRuleDraft, RichTitleRunDraft, RichTitleRunType
} from "./rich-title-draft";
import {
   addRun, deleteRun, ensureRunNames, hasDefaultFill, isShapesRun, RICH_TITLE_CAPS, runLabel,
   SHAPE_SIZES, showsSeriesDot, TREND_TYPES
} from "./rich-title-draft-ops";
import { ICON_NAMES, iconLabel } from "./rich-title-icons";
import { colourAloneHint, driverFieldShown, driverUsers, hideLabel } from "./rich-title-rule-ops";
import { TONES } from "./rich-title-test-tones";

const CARD: RichTitleCapabilities = {
   ...TABLE_TITLE, icons: true, trend: true
};
const OFFERS_NEITHER = { chart: CHART_TITLE, table: TABLE_TITLE, footer: CHART_FOOTER, none: null };
const ICONS_URI = "../api/composer/vs/rich-title/icons";
const ADD_ICON = "_#(js:+ Icon)";
const ADD_TREND = "_#(js:+ Trend)";

function run(id: string, extra: Partial<RichTitleRunDraft> = {}): RichTitleRunDraft {
   return {
      type: "text", id, value: "Sales", nullText: null, format: null, font: null,
      foreground: null, breakBefore: false, ...extra
   };
}

// as the server sends them
const iconRun = (id: string, extra: Partial<RichTitleRunDraft> = {}) => run(id, {
   type: "icon", value: "", icon: "mail", iconSize: 16, iconCircle: false, driver: null,
   highlights: [], hideWhenEmpty: false, ...extra
});
const trendRun = (id: string, extra: Partial<RichTitleRunDraft> = {}) => run(id, {
   type: "trend", value: "", trendType: "AREA", endDot: true, trendWidth: 0, trendHeight: 32,
   driver: null, highlights: [], hideWhenEmpty: false, ...extra
});

const rule = (extra: Partial<RichTitleRuleDraft> = {}): RichTitleRuleDraft => ({
   name: "Better", conditions: [{ operation: 4 }], foreground: "tone:good", background: null,
   font: null, ...extra
});

function draftOf(...runs: RichTitleRunDraft[]): RichTitleDraft {
   return {
      columns: [{ width: "AUTO", align: "START" }, { width: "FILL", align: "START" }],
      rows: [{ height: 0, vAlign: "BASELINE" }],
      cells: [{ row: 0, col: 0, rowSpan: 1, colSpan: 1, hideWhenNarrow: false, box: null, runs }],
      runIdMark: 9
   };
}

const copy = <T>(value: T): T => JSON.parse(JSON.stringify(value));

describe("rich title icon and trend drafts", () => {
   it("a new icon and a new trend take the server's defaults and their own names", () => {
      const draft = draftOf(run("title"));
      const icon = addRun(draft, { row: 0 }, "icon");
      const trend = addRun(draft, { row: 0 }, "trend");
      expect(icon).toEqual(iconRun("r10", { name: "icon1", highlights: null }));
      expect(trend).toEqual(trendRun("r11", { name: "trend1", highlights: null }));
      expect(addRun(draft, { row: 0 }, "icon").name).toBe("icon2");
   });

   it("unnamed stored runs are numbered by kind", () => {
      const draft = draftOf(iconRun("a"), trendRun("b"), iconRun("c"));
      ensureRunNames(draft);
      expect(draft.cells[0].runs.map(r => r.name)).toEqual(["icon1", "trend1", "icon2"]);
   });

   it("both count toward the cell cap and can be deleted", () => {
      const draft = draftOf(...Array.from({ length: RICH_TITLE_CAPS.runsPerCell - 1 },
                                          (_, i) => run("c" + i)));
      const cell = draft.cells[0];
      const added = addRun(draft, { cell, run: cell.runs[0] }, "trend");
      expect(cell.runs[1]).toBe(added);
      expect(addRun(draft, { cell, run: cell.runs[0] }, "icon")).toBeNull();
      deleteRun(draft, cell, added);
      expect(addRun(draft, { cell, run: cell.runs[0] }, "icon")).not.toBeNull();
   });

   it("a text after a trend keeps a space, one after an icon has the icon's", () => {
      for(const [type, spaced] of [["trend", true], ["icon", undefined]] as const) {
         const draft = draftOf(run("title"));
         addRun(draft, { row: 0 }, type);
         const cell = draft.cells.find(c => c.runs.some(r => r.type === type));
         const text = addRun(draft, { cell, run: cell.runs[cell.runs.length - 1] }, "text");
         expect(text.spaceBefore, type).toBe(spaced);
      }
   });

   it("the run list names the icon and the kind of trend", () => {
      const label = (r: RichTitleRunDraft) => runLabel(r, 0);
      expect(label(iconRun("a", { icon: "truck" })))
         .toBe("_#(js:Col) 1 · _#(js:richTitle.run.icon) _#(js:richTitle.icon.truck)");
      expect(label(iconRun("a", { icon: "no-such" })))
         .toBe("_#(js:Col) 1 · _#(js:richTitle.run.icon) no-such");
      expect(label(trendRun("a", { trendType: "BARS" })))
         .toBe("_#(js:Col) 1 · _#(js:richTitle.run.trend) _#(js:richTitle.trend.bars)");
   });

   it("both draw shapes in a colour of their own, never a series", () => {
      const other: RichTitleRunType[] = ["text", "symbol", "badge", "key"];
      expect(other.some(type => isShapesRun(run("a", { type })) ||
         hasDefaultFill(run("a", { type })))).toBe(false);
      const bar = run("a", { type: "progress" });
      expect([isShapesRun(bar), hasDefaultFill(bar)]).toEqual([false, true]);

      for(const r of [iconRun("a"), trendRun("a")]) {
         expect([isShapesRun(r), hasDefaultFill(r)]).toEqual([true, true]);
         r.foreground = "series:f=Region;v=East";
         expect(showsSeriesDot(draftOf(r).cells[0], r)).toBe(false);
      }
   });

   it("both read a Driver for their rules, and only an icon hides on it", () => {
      for(const r of [iconRun("a"), trendRun("a")]) {
         expect(driverFieldShown(r, false)).toBe(true);
         r.hideWhenEmpty = true;
         r.highlights = [rule()];
         const users = ["_#(js:Highlight rules) (1)"];
         expect(driverUsers(r)).toEqual(
            r.type === "icon" ? [...users, "_#(js:Hide when missing)"] : users);
         expect(colourAloneHint(draftOf(r).cells[0], r)).toBeNull();
         expect(hasClientNotes(r)).toBe(false);
      }

      expect(hideLabel(iconRun("a"))).toBe("_#(js:Hide when the Driver is missing)");
   });
});

describe("rich title icon list", () => {
   const root = join(dirname(fileURLToPath(import.meta.url)), "../../../../../../../..");

   it("is the server's, in its order", () => {
      const java = readFileSync(join(root,
         "core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/IconShape.java"), "utf-8");
      const constants = /public enum IconShape \{([^;]+);/.exec(java)[1].split(",")
         .map(name => name.trim().toLowerCase().replace(/_/g, "-"));
      expect(constants.length).toBe(40);
      expect(ICON_NAMES).toEqual(constants);
   });

   it("has a catalog key for each, and shows an unknown name as it is", () => {
      ICON_NAMES.forEach(name => expect(iconLabel(name)).toBe(`_#(js:richTitle.icon.${name})`));
      expect(iconLabel("no-such")).toBe("no-such");
      expect(iconLabel("toString")).toBe("toString");
      expect(iconLabel(null)).toBe("");
   });

   it("has every new text of the dialog in every catalog, and no key ends early", () => {
      const here = dirname(fileURLToPath(import.meta.url));
      const texts = ["rich-title-run-pane.component.html", "rich-title-run-pane.component.ts",
                     "rich-title-dialog.component.html", "rich-title-draft-ops.ts",
                     "rich-title-icons.ts"]
         .map(f => readFileSync(join(here, f), "utf-8")).join("\n");
      const keys = Array.from(new Set(Array.from(texts.matchAll(/_#\(js:([^)]*)\)/g))
         .map(m => m[1])));
      expect(keys.filter(k => k.startsWith("richTitle.icon.")).length).toBe(40);

      for(const file of ["core/src/main/resources/inetsoft/util/srinter.properties",
                         ...["en_US", "fr_FR", "ja_JP", "zh_CN"].map(
                            l => `community-examples/localize/srinter_${l}.properties`)])
      {
         const stored = new Set(readFileSync(join(root, file), "latin1").split(/\r?\n/)
            .map(line => /^((?:\\.|[^=:\\])+)=./.exec(line)?.[1].replace(/\\(.)/g, "$1")));
         expect(keys.filter(key => !stored.has(key)), file).toEqual([]);
      }
   });
});

describe("rich title dialog with icon and trend runs", () => {
   let comp: ComponentFixture<RichTitleDialog>;
   let dialog: RichTitleDialog;
   let http: HttpTestingController;

   function create(caps: RichTitleCapabilities | null, draft: RichTitleDraft): void {
      comp = TestBed.createComponent(RichTitleDialog);
      dialog = comp.componentInstance;
      dialog.draft = draft;
      dialog.rich = true;
      dialog.runtimeId = "rt1";
      dialog.objectId = "Text1";
      dialog.scriptTreeModel = null;

      if(caps) {
         dialog.caps = caps;
      }

      comp.detectChanges();
   }

   function settle(): void {
      vi.advanceTimersByTime(400);
      http.match(r => r.url.indexOf("/tones") >= 0).forEach(r => r.flush(TONES));
      http.match(r => r.url.indexOf("/preview/") >= 0).filter(r => !r.cancelled)
         .forEach(r => r.flush({
            title: {
               width: 300, columnWidths: [], rowHeights: [], columnGap: 0, rowGap: 0,
               contentHeight: 0, laneHeight: 20, offsetY: 0, cells: []
            },
            runs: [], laneWidth: 300, laneHeight: 40, background: "#ffffff", tooTall: false,
            setHeight: 60, sample: false, plainValue: "Sales", flatText: "Sales", dark: false
         } as RichTitlePreviewModel));
      refresh();
   }

   function refresh(): void {
      comp.changeDetectorRef.markForCheck();
      comp.detectChanges();
   }

   function select(id: string): RichTitleRunDraft {
      const cell = dialog.draft.cells.find(c => c.runs.some(r => r.id === id));
      const found = cell.runs.find(r => r.id === id);
      dialog.selectRun(cell, found);
      refresh();
      return found;
   }

   function confirmed(): RichTitleDialogResult {
      let result: RichTitleDialogResult = null;
      dialog.onCommit.subscribe(r => result = r);
      button("_#(js:OK)").click();
      settle();
      return result;
   }

   const el = (): HTMLElement => comp.nativeElement;
   const find = <T extends HTMLElement>(id: string) => el().querySelector<T>("#" + id);
   const buttons = (): string[] =>
      Array.from(el().querySelectorAll(".rich-title-run-buttons button"))
         .map(b => b.textContent.trim());
   const button = (label: string): HTMLButtonElement =>
      Array.from(el().querySelectorAll("button")).find(b => b.textContent.trim() === label);
   const options = (id: string): string[] =>
      Array.from(find<HTMLSelectElement>(id).options).map(o => o.value);
   const headings = (): string[] =>
      Array.from(el().querySelectorAll("rich-title-run-pane .rich-title-group-heading"))
         .map(h => h.textContent.trim());

   function choose(id: string, value: string): void {
      const field = find<HTMLSelectElement>(id);
      field.value = value;
      field.dispatchEvent(new Event("change"));
      refresh();
   }

   function step(id: string, text: string): void {
      const field = find<HTMLInputElement>(id);
      field.value = text;
      field.dispatchEvent(new Event("input", { bubbles: true }));
      refresh();
   }

   // a stepper takes its model after a tick
   async function tick(): Promise<void> {
      await vi.advanceTimersByTimeAsync(1);
      refresh();
   }

   // it commits when left
   function commit(id: string): void {
      find(id).dispatchEvent(new Event("blur"));
      refresh();
   }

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

   describe("where they aren't offered", () => {
      it.each(Object.entries(OFFERS_NEITHER))("%s: no button, no request, no word of them",
         (name, caps) => {
            create(caps, draftOf(run("title"), run("r2", { type: "symbol", shape: "UP" })));
            expect([dialog.caps.icons, dialog.caps.trend]).toEqual([false, false]);
            expect(http.match(r => r.url.startsWith(ICONS_URI)).length).toBe(0);
            settle();
            expect(buttons()).not.toContain(ADD_ICON);
            expect(buttons()).not.toContain(ADD_TREND);

            for(const id of ["title", "r2"]) {
               select(id);
               expect(options("rich-title-type")).toEqual(
                  name === "footer" ? ["text", "symbol"] : ["text", "symbol", "badge"]);
               expect(el().innerHTML).not.toMatch(/richTitle\.(run\.)?(icon|trend)|Icon\)|Trend\)/);
            }

            expect(http.match(r => r.url.startsWith(ICONS_URI)).length).toBe(0);
         });

      it.each(Object.entries(OFFERS_NEITHER).filter(([name]) => name !== "footer"))(
         "%s: OK without an edit keeps stored ones as they came", (_, caps) => {
            const stored = draftOf(
               run("title", { name: "title" }),
               iconRun("r1", {
                  name: "mark", icon: "no-such", iconSize: 24, iconCircle: true,
                  foreground: "tone:bad", driver: "=1", hideWhenEmpty: true, breakBefore: true,
                  highlights: [rule()], font: { fontFamily: "Roboto", fontSize: "13" } as any
               }),
               trendRun("r2", {
                  name: "line", trendType: "LINE", endDot: false, trendWidth: 120,
                  trendHeight: 48, foreground: "#123456", highlights: [rule()]
               }));
            create(caps, copy(stored));
            settle();
            expect(confirmed().draft).toEqual(stored);
            comp.destroy();

            // also when each was looked at
            create(caps, copy(stored));
            settle();

            for(const id of ["r1", "r2"]) {
               select(id);
               expect(el().querySelector("rich-title-run-pane"), id).not.toBeNull();
               expect(el().querySelector("rich-title-highlight-pane"), id).not.toBeNull();
               expect(el().querySelector("rich-title-run-pane [role=note]"), id).toBeNull();
            }

            settle();
            expect(confirmed().draft).toEqual(stored);
            expect(http.match(r => r.url.startsWith(ICONS_URI)).length).toBe(0);
         });

      it("an unnamed stored run only gets its default name", () => {
         create(CHART_TITLE, draftOf(iconRun("r1"), trendRun("r2")));
         settle();
         expect(confirmed().draft.cells[0].runs)
            .toEqual([iconRun("r1", { name: "icon1" }), trendRun("r2", { name: "trend1" })]);
      });
   });

   describe("where they are offered", () => {
      it("each has its own switch", () => {
         for(const [icons, trend] of [[true, true], [true, false], [false, true]]) {
            create({ ...CARD, icons, trend }, draftOf(run("title")));
            settle();
            expect(buttons().includes(ADD_ICON)).toBe(icons);
            expect(buttons().includes(ADD_TREND)).toBe(trend);
            const asked = http.match(r => r.url === ICONS_URI);
            expect(asked.map(r => r.request.method)).toEqual(icons ? ["GET"] : []);
            comp.destroy();
         }
      });

      it("come after the bar", () => {
         create(CARD, draftOf(run("title")));
         settle();
         expect(buttons().slice(0, 6)).toEqual([
            "_#(js:+ Text)", "_#(js:+ Symbol)", "_#(js:+ Badge)", "_#(js:+ Progress)",
            ADD_ICON, ADD_TREND
         ]);
      });

      it.each([
         [ADD_ICON, "icon", "rich-title-icon"], [ADD_TREND, "trend", "rich-title-trend-type"]
      ])("%s adds one, selects it, focuses its first field and OK sends it",
         (label, type, field) => {
            create(CARD, draftOf(run("title", { name: "title" })));
            settle();
            document.body.appendChild(el());
            expect(button(label).disabled).toBe(true);
            select("title");
            button(label).click();
            refresh();
            expect(dialog.selectedRun.run.type).toBe(type);
            expect(document.activeElement).toBe(find(field));
            settle();
            const added = confirmed().draft.cells[0].runs[1];
            expect(added).toEqual(type === "icon" ?
               iconRun("r10", { name: "icon1", highlights: null }) :
               trendRun("r10", { name: "trend1", highlights: null }));
            // undone by Delete
            button("_#(js:Delete)").click();
            expect(dialog.draft.cells[0].runs.map(r => r.id)).toEqual(["title"]);
         });

      it("follow the cap of a cell", () => {
         create(CARD, draftOf(...Array.from({ length: 12 }, (_, i) => run("c" + i))));
         settle();
         select("c0");

         for(const label of [ADD_ICON, ADD_TREND]) {
            expect(button(label).disabled).toBe(true);
            expect(button(label).parentElement.title).toBe("_#(js:A cell can have at most 12 runs.)");
         }
      });

      it("a failed icon list leaves the built-in names", () => {
         create(CARD, draftOf(iconRun("r1")));
         http.expectOne(ICONS_URI).flush("no", { status: 500, statusText: "x" });
         settle();
         select("r1");
         expect(options("rich-title-icon")).toEqual(ICON_NAMES);
      });
   });

   describe("the pane of an icon", () => {
      it("shows its name, size, circle, checks, colour and place, and no text field", () => {
         create(CARD, draftOf(iconRun("r1")));
         settle();
         select("r1");
         expect(headings()).toEqual([
            "_#(js:richTitle.run.icon)", "_#(js:Data checks)", "_#(js:Colour)",
            "_#(js:Place in title)"
         ]);

         for(const id of ["rich-title-type", "rich-title-value", "rich-title-font-mode",
                          "rich-title-format-mode", "rich-title-null-text", "rich-title-trend-type",
                          "rich-title-space-before", "rich-title-value-run", "rich-title-signed"])
         {
            expect(find(id), id).toBeNull();
         }
      });

      it("writes each field", async () => {
         create(CARD, draftOf(iconRun("r1")));
         settle();
         const r = select("r1");
         expect(find<HTMLSelectElement>("rich-title-icon").value).toBe("mail");
         choose("rich-title-icon", "truck");
         find("rich-title-icon-circle").click();
         expect([r.icon, r.iconCircle]).toEqual(["truck", true]);
         await tick();
         step("rich-title-icon-size", "24");
         commit("rich-title-icon-size");
         expect(r.iconSize).toBe(24);
      });

      it("offers the server's list, and a stored name that isn't in it", () => {
         create(CARD, draftOf(iconRun("r1"), iconRun("r2", { icon: "no-such" })));
         http.expectOne(ICONS_URI).flush([{ name: "mail", path: "M0 0Z" },
                                          { name: "newer", path: "M0 0Z" }]);
         settle();
         select("r1");
         expect(options("rich-title-icon")).toEqual(["mail", "newer"]);
         const r = select("r2");
         expect(options("rich-title-icon")).toEqual(["no-such", "mail", "newer"]);
         expect(find<HTMLSelectElement>("rich-title-icon").value).toBe("no-such");
         choose("rich-title-icon", "mail");
         expect(r.icon).toBe("mail");
         expect(options("rich-title-icon")).toEqual(["mail", "newer"]);
      });

      it("hides on its Driver", () => {
         create(CARD, draftOf(iconRun("r1")));
         settle();
         const r = select("r1");
         expect(find("rich-title-driver")).not.toBeNull();
         expect(find("rich-title-driver-users").textContent.trim())
            .toBe("_#(js:Highlight rules and Hide when missing read this number.)");
         expect(el().querySelector("label[for=rich-title-hide-empty]").textContent.trim())
            .toBe("_#(js:Hide when the Driver is missing)");
         find("rich-title-hide-empty").click();
         expect(r.hideWhenEmpty).toBe(true);
      });
   });

   describe("the pane of a trend", () => {
      it("shows its type, sizes, checks, colour and place, and no text field", () => {
         create(CARD, draftOf(trendRun("r1")));
         settle();
         select("r1");
         expect(headings()).toEqual([
            "_#(js:richTitle.run.trend)", "_#(js:Data checks)", "_#(js:Colour)",
            "_#(js:Place in title)"
         ]);

         for(const id of ["rich-title-type", "rich-title-value", "rich-title-font-mode",
                          "rich-title-icon", "rich-title-trend-width", "rich-title-hide-empty"])
         {
            expect(find(id), id).toBeNull();
         }

         expect(options("rich-title-trend-type")).toEqual(TREND_TYPES.map(t => t.value));
         expect(find("rich-title-driver-users").textContent.trim())
            .toBe("_#(js:Highlight rules read this number.)");
      });

      it("writes each field, and bars have no end dot", async () => {
         create(CARD, draftOf(trendRun("r1")));
         settle();
         const r = select("r1");
         expect(find<HTMLInputElement>("rich-title-end-dot").checked).toBe(true);
         find("rich-title-end-dot").click();
         expect(r.endDot).toBe(false);
         choose("rich-title-trend-type", "BARS");
         expect(r.trendType).toBe("BARS");
         expect(find("rich-title-end-dot")).toBeNull();
         // kept for the way back
         expect(r.endDot).toBe(false);

         choose("rich-title-trend-width-mode", "fixed");
         expect(r.trendWidth).toBe(96);
         await tick();
         step("rich-title-trend-width", "120");
         commit("rich-title-trend-width");
         expect(r.trendWidth).toBe(120);
         choose("rich-title-trend-width-mode", "fill");
         expect(r.trendWidth).toBe(0);
         step("rich-title-trend-height", "48");
         commit("rich-title-trend-height");
         expect(r.trendHeight).toBe(48);
      });

      it("says that it stays narrow in an Auto column", () => {
         const draft = draftOf(trendRun("r1"));
         draft.cells.push({ ...draft.cells[0], col: 1, runs: [trendRun("r2")] });
         create(CARD, draft);
         settle();
         select("r1");
         expect(find("rich-title-trend-auto-note")).not.toBeNull();
         choose("rich-title-trend-width-mode", "fixed");
         expect(find("rich-title-trend-auto-note")).toBeNull();
         select("r2");
         expect(find("rich-title-trend-auto-note")).toBeNull();
      });
   });

   it.each([
      ["iconSize", "rich-title-icon-size", iconRun("r1"), "_#(js:From 8 to 64 px.)"],
      ["trendWidth", "rich-title-trend-width", trendRun("r1", { trendWidth: 96 }),
       "_#(js:From 24 to 1000 px.)"],
      ["trendHeight", "rich-title-trend-height", trendRun("r1"), "_#(js:From 12 to 200 px.)"]
   ] as const)("%s is kept in the server's range and says so", async (size, id, stored, note) => {
      create(CARD, draftOf(copy(stored)));
      settle();
      const r = select("r1");
      await tick();
      const { min, max } = SHAPE_SIZES[size];
      expect(note).toBe(`_#(js:From ${min} to ${max} px.)`);

      for(const [typed, kept] of [[max + 1, max], [min - 1, min]]) {
         step(id, String(typed));
         expect(el().textContent).toContain(note);
         commit(id);
         await tick();
         expect(r[size]).toBe(kept);
         expect(el().textContent).not.toContain(note);
      }

      step(id, String(min));
      expect(el().textContent).not.toContain(note);
   });

   it("a range note goes with the run it was for", () => {
      create(CARD, draftOf(iconRun("r1"), iconRun("r2")));
      settle();
      select("r1");
      step("rich-title-icon-size", "900");
      expect(el().textContent).toContain("_#(js:From 8 to 64 px.)");
      select("r2");
      expect(el().textContent).not.toContain("_#(js:From 8 to 64 px.)");
   });

   it.each([["icon", iconRun], ["trend", trendRun]] as const)(
      "the colour and the rules of an %s are plain colours over the default fill",
      (_, make) => {
         create({ ...CHART_TITLE, icons: true, trend: true },
                draftOf(make("r1", { highlights: [rule(), rule({ name: "Plain", foreground: null })] })));
         settle();
         const r = select("r1");
         const fields = () => comp.debugElement.queryAll(By.directive(RichTitleColorField))
            .map(f => f.componentInstance as RichTitleColorField)
            .filter(f => f.label === "_#(js:Colour)");
         const own = comp.debugElement.query(By.css("#rich-title-shapes-colour")).componentInstance;
         expect([own.nullLabel, own.inherited, own.series])
            .toEqual(["_#(js:Default)", "#0490ff", null]);
         const pane = el().querySelector("rich-title-highlight-pane");
         expect(pane.textContent).not.toContain("_#(js:Series)");
         expect(pane.querySelector("#rich-title-rule-font-mode")).toBeNull();
         const ruled = comp.debugElement.query(
            By.css("rich-title-highlight-pane rich-title-color-field")).componentInstance;
         expect(fields()).toContain(ruled);
         expect(ruled.inherited).toBe("#0490ff");
         expect(Array.from(pane.querySelectorAll<HTMLElement>(".rich-title-rule-chip"))
            .map(c => c.style.color)[1]).toBe("rgb(4, 144, 255)");
         own.colorChange.emit("tone:bad");
         ruled.colorChange.emit("#ffb000");
         expect(r.foreground).toBe("tone:bad");
         expect(r.highlights[0].foreground).toBe("#ffb000");
      });
});
