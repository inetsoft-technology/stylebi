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
 * ChartAxisArea - link cue of a linked axis label in the modern look (Bug #83490).
 *
 * The underline is no longer in the axis tile; the client draws a hover underline (desktop) or a
 * dot after the label (touch-only) on the axis object canvas. Criterion ids (criteria.md) are in
 * the test names: 5a-5g hover cue, 8 indicator off, 9 dots, 10 preview, 11 classic, 14 length,
 * 15 drawn flag, 16 touch hover path, 17d no colour, 20 redraw on scroll, D9 matchMedia.
 *
 * Same direct instantiation as the sibling chart-axis-area specs. The object canvas is a fake
 * 2d context that records its calls; the mocked ChartTool.drawRegions empties the record the way
 * the real one wipes the canvas, and records "outline" for the selection it draws, so the tests
 * see whether the cue survives the wipe and sits on top of the outline.
 *
 * Globals this file changes (window.matchMedia, window.devicePixelRatio) are restored through
 * their property descriptors (deleted when they were absent), as the specs share one jsdom
 * window.
 */

import { ChartTool } from "../model/chart-tool";
import { ChartRegion } from "../model/chart-region";
import { createComponent, makeAxis, makeModel } from "./chart-axis-area.component.test-helpers";

interface Call {
   fn: string;
   args: any[];
   style?: any;
}

class FakeContext {
   calls: Call[] = [];
   fillStyle: any = "";
   strokeStyle: any = "";
   lineWidth = 1;
   lineCap = "";
   canvas = { width: 300, height: 40 };

   private rec(fn: string, args: any[]): void {
      this.calls.push({ fn, args, style: this.fillStyle });
   }

   save(): void { this.rec("save", []); }
   restore(): void { this.rec("restore", []); }
   setTransform(...a: any[]): void { this.rec("setTransform", a); }
   fillRect(...a: any[]): void { this.rec("fillRect", a); }
   beginPath(): void { this.rec("beginPath", []); }
   moveTo(...a: any[]): void { this.rec("moveTo", a); }
   lineTo(...a: any[]): void { this.rec("lineTo", a); }
   stroke(): void { this.rec("stroke", []); }
   arc(...a: any[]): void { this.rec("arc", a); }
   fill(): void { this.rec("fill", []); }

   of(fn: string): Call[] {
      return this.calls.filter(c => c.fn === fn);
   }
}

const COLOR = "#6a685f";
const savedDescriptors = new Map<string, PropertyDescriptor | undefined>();

function saveDescriptor(name: string): void {
   if(!savedDescriptors.has(name)) {
      savedDescriptors.set(name, Object.getOwnPropertyDescriptor(window, name));
   }
}

function restoreDescriptors(): void {
   savedDescriptors.forEach((desc, name) => {
      if(desc) {
         Object.defineProperty(window, name, desc);
      }
      else {
         delete (window as any)[name];
      }
   });

   savedDescriptors.clear();
}

/** Answer matchMedia per query string: only the queries in `matching` match. */
function mockMatchMedia(matching: string[]): ReturnType<typeof vi.fn> {
   saveDescriptor("matchMedia");
   const fn = vi.fn((query: string) => ({
      matches: matching.includes(query),
      media: query,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
   }));
   Object.defineProperty(window, "matchMedia", { value: fn, configurable: true, writable: true });
   return fn;
}

function removeMatchMedia(): void {
   saveDescriptor("matchMedia");
   Object.defineProperty(window, "matchMedia", { value: undefined, configurable: true,
                                                 writable: true });
}

function setDpr(value: number): void {
   saveDescriptor("devicePixelRatio");
   Object.defineProperty(window, "devicePixelRatio", { value, configurable: true,
                                                       writable: true });
}

function rect(x: number, y: number, w: number, h: number): any {
   return { segTypes: [[8]], pts: [[[[x, y], [w, h]]]] };
}

/** A linked axis label: hit rectangle, and the text baseline the server sends. */
function label(index: number, x: number, w: number, over: Partial<ChartRegion> = {}): ChartRegion {
   return {
      index, tipIdx: -1, rowIdx: index, valIdx: -1, noselect: false,
      hyperlinks: [{ name: "link" }], drawn: true,
      // baseline at y = 20, text from x + 5 to x + w - 15
      textBox: [x + 5, 20, x + w - 15, 20, 0, 14],
      ...rect(x, 0, w, 30),
      ...over,
   } as any;
}

const LABELS = [label(0, 0, 100), label(1, 100, 100), label(2, 200, 100)];

interface Setup {
   comp: any;
   ctx: FakeContext;
   drawRegions: ReturnType<typeof vi.spyOn>;
   hit: (regions: ChartRegion[]) => void;
   comps: ReturnType<typeof createComponent>;
}

function setup(modelOver: any = { vizModern: true }, axisOver: any = {},
               props: { supportHyperlink?: boolean, previewMode?: boolean } = {}): Setup
{
   const comps = createComponent({
      model: makeModel(modelOver),
      axis: makeAxis({ labelColor: COLOR, regions: LABELS.map(r => ({ ...r })), ...axisOver }),
   });
   const comp: any = comps.comp;
   comp.supportHyperlink = props.supportHyperlink ?? true;
   comp.previewMode = props.previewMode ?? false;
   const ctx = new FakeContext();
   const canvas = document.createElement("canvas");
   vi.spyOn(canvas, "getContext").mockReturnValue(ctx as any);
   comp._objectCanvas = { nativeElement: canvas };
   // the real drawRegions wipes the canvas, then draws the selection outline
   const drawRegions = vi.spyOn(ChartTool, "drawRegions").mockImplementation(() => {
      ctx.calls.length = 0;
      ctx.calls.push({ fn: "outline", args: [] });
   });
   const state = { regions: [] as ChartRegion[] };
   vi.spyOn(comp, "getTreeRegions").mockImplementation(() => state.regions);
   return { comp, ctx, drawRegions, comps, hit: (regions: ChartRegion[]) => state.regions = regions };
}

function move(s: Setup, regions: ChartRegion[]): void {
   s.hit(regions);
   s.comp.onMove({ target: { className: "" }, offsetX: 10, offsetY: 10 } as any);
}

beforeEach(() => vi.useFakeTimers());

afterEach(() => {
   vi.clearAllTimers();
   vi.useRealTimers();
   vi.restoreAllMocks();
   restoreDescriptors();
   document.body.innerHTML = "";
});

describe("ChartAxisArea link cue - hover underline on desktop", () => {
   beforeEach(() => mockMatchMedia([]));

   it("[5a, 14] draws one 1 px underline in the label colour under the hovered label, as long as the text", () => {
      const s = setup();
      const [tx0, , tx1] = LABELS[0].textBox;

      move(s, [LABELS[0]]);

      const rects = s.ctx.of("fillRect");
      expect(rects).toHaveLength(1);
      const [x, y, w, h] = rects[0].args;
      // baseline y 20, the line centre 1.5 px below it: row 21 (of one device pixel)
      expect([y, h]).toEqual([21, 1]);
      // from the text start to the text end, not over the 100 px wide hit region
      expect(Math.abs(x - tx0)).toBeLessThanOrEqual(2);
      expect(Math.abs((x + w) - tx1)).toBeLessThanOrEqual(2);
      expect(w).toBeLessThan(100);
      expect(rects[0].style).toBe(COLOR);
   });

   it("[5b] moving to another linked label moves the underline", () => {
      const s = setup();

      move(s, [LABELS[0]]);
      move(s, [LABELS[1]]);

      const rects = s.ctx.of("fillRect");
      expect(rects).toHaveLength(1);
      expect(rects[0].args[0]).toBe(LABELS[1].textBox[0]);
   });

   it("[5g] redraws only when the hovered label changes", () => {
      const s = setup();
      s.drawRegions.mockClear();

      for(let i = 0; i < 20; i++) {
         move(s, [LABELS[0]]);
      }

      expect(s.drawRegions).toHaveBeenCalledTimes(1);
   });

   it("[5c] leaving the axis clears the underline", () => {
      const s = setup();
      move(s, [LABELS[0]]);
      expect(s.ctx.of("fillRect")).toHaveLength(1);

      s.comp.onLeave({ relatedTarget: null } as any);

      expect(s.ctx.of("fillRect")).toHaveLength(0);
   });

   it("[5c, D7] moving to a label that is not linked, or onto empty axis, clears it", () => {
      const s = setup();
      const plain = label(3, 300, 100, { hyperlinks: null });

      move(s, [LABELS[0]]);
      move(s, [plain]);
      expect(s.ctx.of("fillRect")).toHaveLength(0);

      move(s, [LABELS[0]]);
      move(s, []);
      expect(s.ctx.of("fillRect")).toHaveLength(0);
   });

   it("[5d] scrolling the axis clears the underline and keeps the selection outline", () => {
      const s = setup();
      move(s, [LABELS[0]]);
      expect(s.ctx.of("fillRect")).toHaveLength(1);

      s.comp.scrollLeft = 7;

      expect(s.ctx.of("fillRect")).toHaveLength(0);
      expect(s.ctx.of("outline")).toHaveLength(1);
   });

   it("[5e] a new model clears the underline", () => {
      const s = setup();
      move(s, [LABELS[0]]);

      s.comp.model = makeModel({ vizModern: true } as any);

      expect(s.ctx.of("fillRect")).toHaveLength(0);
   });

   it("[5e] a new chart object clears the underline", () => {
      const s = setup();
      move(s, [LABELS[0]]);

      s.comp.chartObject = makeAxis({ labelColor: COLOR, regions: LABELS.map(r => ({ ...r })) });
      vi.advanceTimersByTime(1);

      expect(s.ctx.of("fillRect")).toHaveLength(0);
   });

   it("[5f, D4] the underline is drawn after the selection outline, which stays, and survives the timed redraw", () => {
      const s = setup();

      move(s, [LABELS[0]]);

      expect(s.ctx.calls[0].fn).toBe("outline");
      expect(s.ctx.of("fillRect")).toHaveLength(1);

      // the debounced / timed selection redraw wipes the canvas, and the cue comes back with it
      s.comp.ngAfterViewInit();
      vi.advanceTimersByTime(1);

      expect(s.ctx.calls[0].fn).toBe("outline");
      expect(s.ctx.of("fillRect")).toHaveLength(1);
   });

   it("[15a] a label the tile does not draw gets no underline", () => {
      const s = setup();

      move(s, [label(0, 0, 100, { drawn: false })]);

      expect(s.ctx.of("fillRect")).toHaveLength(0);
   });

   it("[15a, 12a] a label without a text box (for example a mekko top axis) gets no underline", () => {
      const s = setup();

      move(s, [label(0, 0, 100, { textBox: undefined })]);

      expect(s.ctx.of("fillRect")).toHaveLength(0);
   });

   it("[6] a rotated label's underline runs along the text baseline at the text angle", () => {
      const s = setup();
      // 30 degrees, 40 px long
      const rad = 30 * Math.PI / 180;
      const rotated = label(0, 0, 100, {
         textBox: [20, 20, 20 + 40 * Math.cos(rad), 20 + 40 * Math.sin(rad), 30, 14]
      });

      move(s, [rotated]);

      const [m] = s.ctx.of("moveTo");
      const [l] = s.ctx.of("lineTo");
      expect(s.ctx.of("stroke")).toHaveLength(1);
      expect(Math.hypot(l.args[0] - m.args[0], l.args[1] - m.args[1])).toBeCloseTo(40, 5);
      expect(Math.atan2(l.args[1] - m.args[1], l.args[0] - m.args[0]) * 180 / Math.PI)
         .toBeCloseTo(30, 5);
      // 1.5 px on the lower side of the baseline: (-sin, cos) * 1.5
      expect(m.args[0]).toBeCloseTo(20 - 1.5 * Math.sin(rad), 5);
      expect(m.args[1]).toBeCloseTo(20 + 1.5 * Math.cos(rad), 5);
   });

   it("[D5] at a device pixel ratio of 2 the flat line is 2 device rows of one colour", () => {
      setDpr(2);
      const s = setup();

      move(s, [LABELS[0]]);

      const [x, y, w, h] = s.ctx.of("fillRect")[0].args;
      expect(h).toBe(2);
      // centre (20 + 1.5) * 2 = 43 device px, minus half the 2 px thickness
      expect(y).toBe(42);
      expect(x).toBe(LABELS[0].textBox[0] * 2);
      expect(w).toBe((LABELS[0].textBox[2] - LABELS[0].textBox[0]) * 2);
   });
});

describe("ChartAxisArea link cue - gates", () => {
   beforeEach(() => mockMatchMedia([]));

   function noCue(s: Setup): void {
      move(s, [LABELS[0]]);
      expect(s.ctx.of("fillRect")).toHaveLength(0);
      expect(s.ctx.of("stroke")).toHaveLength(0);
   }

   it("[D6, 10a] draws nothing without supportHyperlink (the Composer design mode)", () => {
      noCue(setup({ vizModern: true }, {}, { supportHyperlink: false }));
   });

   it("[D6, 10b] draws nothing in the Composer preview, where supportHyperlink is true", () => {
      noCue(setup({ vizModern: true }, {}, { supportHyperlink: true, previewMode: true }));
   });

   it("[11, D6] draws nothing in the classic look", () => {
      noCue(setup({ vizModern: false }));
   });

   it("[8b] draws nothing with hyperlinkIndicator false", () => {
      noCue(setup({ vizModern: true, hyperlinkIndicator: false }));
   });

   it("[D3] a model without hyperlinkIndicator has the indicator on", () => {
      const s = setup({ vizModern: true });
      move(s, [LABELS[0]]);
      expect(s.ctx.of("fillRect")).toHaveLength(1);
   });

   it("[17d] draws nothing for an old model whose axis has no labelColor", () => {
      noCue(setup({ vizModern: true }, { labelColor: undefined }));
   });
});

describe("ChartAxisArea link cue - pointer and click with the indicator off", () => {
   beforeEach(() => mockMatchMedia([]));

   it("[8d, 11] shows the pointer over a linked label with the indicator on, and in the classic look", () => {
      const modern = setup({ vizModern: true });
      move(modern, [LABELS[0]]);
      expect(modern.comp.isShowPointer).toBe(true);

      const classic = setup({ vizModern: false, hyperlinkIndicator: false });
      move(classic, [LABELS[0]]);
      expect(classic.comp.isShowPointer).toBe(true);
   });

   it("[8d, 8f] shows no pointer with the indicator off, but a click on the label still emits showHyperlink", () => {
      const s = setup({ vizModern: true, hyperlinkIndicator: false });
      const emitted: any[] = [];
      s.comp.showHyperlink.subscribe((v: any) => emitted.push(v));

      move(s, [LABELS[0]]);
      expect(s.comp.isShowPointer).toBe(false);

      s.comp.onClick({ offsetX: 10, offsetY: 10 } as any);
      expect(emitted).toHaveLength(1);
   });

   it("[8d, 8f] a script link (links) shows no pointer with the indicator off but still clicks", () => {
      const s = setup({ vizModern: true, hyperlinkIndicator: false });
      const plain = label(0, 0, 100, { hyperlinks: null, rowIdx: 4 });
      vi.spyOn(ChartTool, "colIdx").mockReturnValue(2);
      s.comp.links = ["x/2/4"];
      const emitted: any[] = [];
      s.comp.showHyperlink.subscribe((v: any) => emitted.push(v));

      move(s, [plain]);
      expect(s.comp.isShowPointer).toBe(false);

      s.comp.onClick({ offsetX: 10, offsetY: 10 } as any);
      expect(emitted).toHaveLength(1);
   });

   it("[8g] a click away from a link still emits nothing", () => {
      const s = setup({ vizModern: true, hyperlinkIndicator: false });
      const emitted: any[] = [];
      s.comp.showHyperlink.subscribe((v: any) => emitted.push(v));

      move(s, [label(0, 0, 100, { hyperlinks: null })]);
      s.comp.onClick({ offsetX: 10, offsetY: 10 } as any);

      expect(emitted).toHaveLength(0);
   });
});

describe("ChartAxisArea link cue - touch-only dots", () => {
   beforeEach(() => mockMatchMedia(["(hover: none)"]));

   it("[9a-9c, 9d] draws a 4 px dot in the label colour after each linked, drawn label, raised 70 percent of the text height, 2 px after the text", () => {
      const s = setup();
      s.comp.ngAfterViewInit();
      vi.advanceTimersByTime(1);

      const arcs = s.ctx.of("arc");
      expect(arcs).toHaveLength(3);
      const [cx, cy, r] = arcs[0].args;
      const [, , tx1] = LABELS[0].textBox;
      expect(r).toBe(2);
      // 2 px gap, then the dot: its centre is gap + radius after the text end
      expect(cx).toBeCloseTo(tx1 + 2 + 2, 5);
      // 70 percent of the 14 px text height above the baseline at y 20
      expect(cy).toBeCloseTo(20 - 0.7 * 14, 5);
      expect(s.ctx.of("fill")).toHaveLength(3);
      expect(s.comp.dotStats).toEqual({ drawn: 3, skippedEdge: 0, skippedNeighbor: 0 });
      expect(s.ctx.calls.find(c => c.fn === "arc").style).toBe(COLOR);
   });

   it("[9e, 15a] draws no dot for an unlinked label or a label the tile does not draw", () => {
      const s = setup({ vizModern: true }, {
         regions: [label(0, 0, 100, { hyperlinks: null }), label(1, 100, 100, { drawn: false }),
                   label(2, 200, 100)]
      });
      s.comp.ngAfterViewInit();
      vi.advanceTimersByTime(1);

      expect(s.ctx.of("arc")).toHaveLength(1);
   });

   it("[16a] mouse-move events draw no hover underline", () => {
      const s = setup();
      move(s, [LABELS[0]]);
      expect(s.ctx.of("fillRect")).toHaveLength(0);
   });

   it("[9f, 8c] draws no dots with hyperlinkIndicator false", () => {
      const s = setup({ vizModern: true, hyperlinkIndicator: false });
      s.comp.ngAfterViewInit();
      vi.advanceTimersByTime(1);
      expect(s.ctx.of("arc")).toHaveLength(0);
   });

   it("[9g, 11] draws no dots in the classic look", () => {
      const s = setup({ vizModern: false });
      s.comp.ngAfterViewInit();
      vi.advanceTimersByTime(1);
      expect(s.ctx.of("arc")).toHaveLength(0);
   });

   it("[9h, 10] draws no dots in the Composer design mode or its preview", () => {
      const design = setup({ vizModern: true }, {}, { supportHyperlink: false });
      design.comp.ngAfterViewInit();
      const preview = setup({ vizModern: true }, {}, { supportHyperlink: true, previewMode: true });
      preview.comp.ngAfterViewInit();
      vi.advanceTimersByTime(1);

      expect(design.ctx.of("arc")).toHaveLength(0);
      expect(preview.ctx.of("arc")).toHaveLength(0);
   });

   it("[17d] draws no dots for an old model without labelColor", () => {
      const s = setup({ vizModern: true }, { labelColor: undefined });
      s.comp.ngAfterViewInit();
      vi.advanceTimersByTime(1);
      expect(s.ctx.of("arc")).toHaveLength(0);
   });

   it("[9i] skips a dot that would fall on a neighbouring label and counts it", () => {
      // the first label's text runs to the edge of its slot, so the dot lands in the second
      const crowded = label(0, 0, 100, { textBox: [5, 20, 98, 20, 0, 14] });
      const s = setup({ vizModern: true }, { regions: [crowded, label(1, 100, 100)] });
      s.comp.ngAfterViewInit();
      vi.advanceTimersByTime(1);

      expect(s.ctx.of("arc")).toHaveLength(1);
      expect(s.comp.dotStats).toEqual({ drawn: 1, skippedEdge: 0, skippedNeighbor: 1 });
   });

   it("[9i] skips a dot past the edge of the canvas and still draws the others", () => {
      const last = label(1, 200, 100, { textBox: [205, 20, 297, 20, 0, 14] });
      const s = setup({ vizModern: true }, { regions: [label(0, 0, 100), last] });
      s.comp.ngAfterViewInit();
      vi.advanceTimersByTime(1);

      expect(s.ctx.of("arc")).toHaveLength(1);
      expect(s.comp.dotStats).toEqual({ drawn: 1, skippedEdge: 1, skippedNeighbor: 0 });
   });

   describe("vertical (Y) axis", () => {
      // a left Y axis 76 px wide: labels right-aligned, 38.75 px slots, the axis edge at x 74
      const ySlot = (i: number, textEnd: number): ChartRegion => label(i, 1, 67, {
         textBox: [textEnd - 40, 62.125 + 38.75 * i, textEnd, 62.125 + 38.75 * i, 0, 14],
         ...rect(1, 38.75 * (i + 1), 67, 38.75),
      });
      const edge = (w: number): ChartRegion => ({
         ...rect(74, 0, w, 155), noselect: true, hyperlinks: null,
      } as any);

      function setupY(regions: ChartRegion[]): Setup {
         const s = setup({ vizModern: true }, { areaName: "left_y_axis", axisType: "y", regions });
         s.ctx.canvas = { width: 76, height: 155 + 40 };
         s.comp.ngAfterViewInit();
         vi.advanceTimersByTime(1);
         return s;
      }

      it("[9a] draws a dot after each of three spaced labels, the resize edges are no neighbour", () => {
         const s = setupY([ySlot(0, 68), ySlot(1, 68), ySlot(2, 68), edge(3), edge(4)]);

         expect(s.ctx.of("arc")).toHaveLength(3);
         expect(s.comp.dotStats).toEqual({ drawn: 3, skippedEdge: 0, skippedNeighbor: 0 });
      });

      it("[9a] the axis line strip (it has an axis field) is no neighbour, as the server marks it", () => {
         const line = { ...edge(3), noselect: false, metaIdx: 1 } as any;
         const s = setup({ vizModern: true, regionMetaDictionary: [{}, { axisFldIdx: 0 }] },
                         { areaName: "left_y_axis", axisType: "y",
                           regions: [ySlot(0, 68), ySlot(1, 68), ySlot(2, 68), line] });
         s.ctx.canvas = { width: 76, height: 195 };
         s.comp.ngAfterViewInit();
         vi.advanceTimersByTime(1);

         expect(s.comp.dotStats).toEqual({ drawn: 3, skippedEdge: 0, skippedNeighbor: 0 });
      });

      it("[9i] skips the dot of a label that abuts the label below it", () => {
         // the first label's slot is 8 px high and the dot (raised 9.8 px) lands in the next slot
         const first = label(0, 1, 67, {
            textBox: [28, 60, 68, 60, 0, 14], ...rect(1, 38, 67, 8),
         });
         const next = label(1, 1, 67, {
            textBox: [28, 80, 68, 80, 0, 14], ...rect(1, 46, 75, 40),
         });
         const s = setupY([first, next]);

         expect(s.comp.dotStats.skippedNeighbor).toBe(1);
      });
   });

   it("[9k] a rotated label's dot follows the baseline direction", () => {
      const rad = 90 * Math.PI / 180;
      // text running down the screen (angle 90), baseline x = 50
      const rotated = label(0, 0, 100, { textBox: [50, 10, 50, 30, 90, 14] });
      const s = setup({ vizModern: true }, { regions: [rotated] });
      s.comp.ngAfterViewInit();
      vi.advanceTimersByTime(1);

      const [cx, cy] = s.ctx.of("arc")[0].args;
      // after the end (50, 30) along +y by gap + radius, raised (to +x for this direction)
      expect(cy).toBeCloseTo(30 + 4 * Math.sin(rad), 5);
      expect(cx).toBeCloseTo(50 + 0.7 * 14 * Math.sin(rad), 5);
   });

   it("[20] a scroll redraws the dots and the selection outline in the same callback, not after the 500 ms debounce", () => {
      const s = setup();

      s.comp.scrollLeft = 12;

      // no timer has run
      expect(s.ctx.of("outline")).toHaveLength(1);
      expect(s.ctx.of("arc").length).toBeGreaterThan(0);
   });

   it("[20] a changed viewsheet scale redraws the dots", () => {
      const s = setup();

      s.comps.scaleSubject.next(1.25);
      vi.advanceTimersByTime(1);

      expect(s.comp.viewsheetScale).toBe(1.25);
      expect(s.ctx.of("arc").length).toBeGreaterThan(0);
   });
});

describe("ChartAxisArea link cue - matchMedia (D9)", () => {
   it("[D9, 16b] asks only the (hover: none) query: a device that answers true to every other query still gets the hover cue and no dots", () => {
      const mm = mockMatchMedia(["(resolution: 2dppx)", "(hover: hover)", "(any-hover: none)"]);
      const s = setup();

      move(s, [LABELS[0]]);

      expect(mm).toHaveBeenCalledWith("(hover: none)");
      expect(s.ctx.of("fillRect")).toHaveLength(1);
      expect(s.ctx.of("arc")).toHaveLength(0);
   });

   it("[D9] only the (hover: none) query makes a device touch-only", () => {
      mockMatchMedia(["(hover: none)", "(resolution: 2dppx)"]);
      const s = setup();

      s.comp.ngAfterViewInit();
      vi.advanceTimersByTime(1);

      expect(s.ctx.of("arc")).toHaveLength(3);
   });

   it("[D9] a browser without matchMedia is taken to have hover: no throw, the hover cue works", () => {
      removeMatchMedia();
      const s = setup();

      expect(() => move(s, [LABELS[0]])).not.toThrow();

      expect(s.ctx.of("fillRect")).toHaveLength(1);
      expect(s.ctx.of("arc")).toHaveLength(0);
   });

   it("[D9] restores the matchMedia property it replaced (deletes it when absent)", () => {
      const before = Object.getOwnPropertyDescriptor(window, "matchMedia");
      mockMatchMedia(["(hover: none)"]);
      expect(typeof window.matchMedia).toBe("function");

      restoreDescriptors();

      expect(Object.getOwnPropertyDescriptor(window, "matchMedia")).toEqual(before);
   });
});

describe("ChartTool.drawLinkDots - neighbour test scales with the labels", () => {
   // the rule written out the plain way: a dot is left out when it would fall off the canvas, or
   // on a corner or the centre of another label's rectangle
   function bruteForce(regions: ChartRegion[], width: number, height: number): any {
      const stats = { drawn: 0, skippedEdge: 0, skippedNeighbor: 0 };
      const r = ChartTool.LINK_DOT_DIAMETER / 2;
      const inside = (reg: ChartRegion, x: number, y: number) => {
         const [[rx, ry], [rw, rh]] = (<any> reg).pts[0][0];
         return x >= rx && x <= rx + rw && y >= ry && y <= ry + rh;
      };

      for(const region of regions) {
         const [, , ex, ey, angle, h] = region.textBox;
         const rad = angle * Math.PI / 180;
         const cx = ex + Math.cos(rad) * (ChartTool.LINK_DOT_GAP + r) +
            Math.sin(rad) * ChartTool.LINK_DOT_RISE * h;
         const cy = ey + Math.sin(rad) * (ChartTool.LINK_DOT_GAP + r) -
            Math.cos(rad) * ChartTool.LINK_DOT_RISE * h;

         if(Math.min(cx - r, ex) < 0 || Math.min(cy - r, ey) < 0 ||
            Math.max(cx + r, ex) > width || Math.max(cy + r, ey) > height)
         {
            stats.skippedEdge++;
            continue;
         }

         const corners = [[cx, cy], [cx - r, cy - r], [cx + r, cy - r], [cx - r, cy + r],
                          [cx + r, cy + r]];
         const hit = regions.some(o => o !== region && corners.some(([x, y]) => inside(o, x, y)));
         hit ? stats.skippedNeighbor++ : stats.drawn++;
      }

      return stats;
   }

   // labels of 40 px; every third one's text runs to the end of its slot, so its dot lands on
   // the next label, and the last ones run off the canvas
   function row(count: number): ChartRegion[] {
      return Array.from({ length: count }, (_, i) =>
         label(i, i * 40, 40, { textBox: [i * 40 + 2, 20, i * 40 + (i % 3 == 0 ? 39 : 20), 20, 0, 14] }));
   }

   it("[perf] a small row gives the same counts as the plain test of every label against every other", () => {
      const regions = row(12);
      const ctx = new FakeContext();
      ctx.canvas = { width: 12 * 40 - 20, height: 60 };

      const stats = ChartTool.drawLinkDots(ctx as any, regions, COLOR, 0, 0, 1);

      expect(stats).toEqual(bruteForce(regions, 12 * 40 - 20, 60));
      expect(stats.skippedNeighbor).toBeGreaterThan(0);
      expect(stats.skippedEdge).toBeGreaterThan(0);
      expect(stats.drawn).toBeGreaterThan(0);
      expect(ctx.of("arc")).toHaveLength(stats.drawn);
   });

   it("[perf] a few hundred labels are drawn quickly and give the plain test's counts", () => {
      const count = 800;
      const regions = row(count);
      const ctx = new FakeContext();
      ctx.canvas = { width: count * 40 - 20, height: 60 };
      const expected = bruteForce(regions, count * 40 - 20, 60);

      const start = performance.now();
      const stats = ChartTool.drawLinkDots(ctx as any, regions, COLOR, 0, 0, 1);
      const elapsed = performance.now() - start;

      expect(stats).toEqual(expected);
      expect(stats.skippedNeighbor).toBeGreaterThan(100);
      expect(elapsed).toBeLessThan(250);
   });

   it("[D9] mouse moves between redraws do not ask matchMedia again", () => {
      const mm = mockMatchMedia([]);
      const s = setup();

      move(s, [LABELS[0]]);
      mm.mockClear();
      move(s, [LABELS[1]]);
      move(s, [LABELS[2]]);
      move(s, [LABELS[0]]);

      // each of these moves changes the hover label and so redraws once: one query per redraw
      expect(mm.mock.calls.length).toBeLessThanOrEqual(3);
   });
});
