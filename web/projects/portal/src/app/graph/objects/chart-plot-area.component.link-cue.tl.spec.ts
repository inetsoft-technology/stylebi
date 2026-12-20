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
 * ChartPlotArea - hover underline of a linked data label in the modern look (Bug #83492).
 *
 * The client draws a 1 px underline in the label colour under the text of a linked data label
 * while the pointer is on its text region, on the plot's object canvas. Criterion ids
 * (criteria.md) are in the test names: C4a-C4h hover, C5 mark only, C6a-C6h gates, C7 rotated,
 * C14 old model, C15 inline SVG, C16a snap, D-hover-region redraw count, D-overlay.
 *
 * Direct instantiation as in the sibling chart-plot-area specs. The object canvas is a fake 2d
 * context that records its calls. The mocked ChartTool.drawRegions empties the record the way the
 * real one wipes the canvas, records "outline" for the selection it draws, and tells
 * CanvasOverlays that the canvas was drawn on, as the real one does.
 *
 * Globals this file changes (window.matchMedia, window.devicePixelRatio) are restored through
 * their property descriptors (deleted when they were absent), as the specs share one jsdom
 * window.
 */

import { CanvasOverlays } from "../model/chart-canvas-overlay";
import { ChartRegion } from "../model/chart-region";
import { ChartTool } from "../model/chart-tool";
import { createComponent, makeModel, makePlot } from "./chart-plot-area.component.test-helpers";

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
   canvas: any = { width: 400, height: 300 };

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

// metaIdx 0 is a data-label text region, 1 a mark (areaType "vo")
const META = [{ areaType: "text" }, { areaType: "vo" }];

/**
 * A linked data label: its hit region (the text plus margins), and the text baseline and colour
 * the server sends. The baseline is at y = 100, the text from x + 4 to x + w - 4.
 */
function label(index: number, x: number, w: number, over: Partial<ChartRegion> = {}): ChartRegion {
   return {
      index, tipIdx: -1, rowIdx: index, valIdx: -1, noselect: false, metaIdx: 0,
      hyperlinks: [{ name: "link" }], drawn: true,
      textBox: [x + 4, 100, x + w - 4, 100, 0, 12], labelColor: COLOR,
      ...rect(x, 85, w, 22),
      ...over,
   } as any;
}

/** The mark (bar) the label belongs to: linked too, but not a text region. */
function mark(index: number, x: number, w: number): ChartRegion {
   return {
      index, tipIdx: 1, rowIdx: index, valIdx: -1, noselect: false, metaIdx: 1,
      hyperlinks: [{ name: "link" }],
      ...rect(x, 110, w, 150),
   } as any;
}

const LABELS = [label(0, 0, 40), label(1, 60, 40), label(2, 120, 40)];

interface Setup {
   comp: any;
   comps: ReturnType<typeof createComponent>;
   ctx: FakeContext;
   drawRegions: ReturnType<typeof vi.spyOn>;
   hit: (regions: ChartRegion[]) => void;
}

interface Props {
   viewerMode?: boolean;
   previewMode?: boolean;
   panMode?: boolean;
   dataTip?: string;
}

function setup(modelOver: any = {}, props: Props = {}, regions: ChartRegion[] = null): Setup {
   const model = makeModel({
      vizModern: true, regionMetaDictionary: META, ...modelOver
   } as any);
   const plot = makePlot({
      regions: (regions || [...LABELS, mark(3, 0, 40)]).map(r => ({ ...r }))
   });
   const comps = createComponent({ model, plot });
   const comp: any = comps.comp;
   comp.viewerMode = props.viewerMode ?? true;
   comp.previewMode = props.previewMode ?? false;
   comp.panMode = props.panMode ?? false;
   comp.dataTip = props.dataTip;
   const ctx = new FakeContext();
   const canvas = document.createElement("canvas");
   vi.spyOn(canvas, "getContext").mockReturnValue(ctx as any);
   comp._objectCanvas = { nativeElement: canvas };
   // the real clear wipes the canvas
   comps.chartService.clearCanvas.mockImplementation(() => { ctx.calls.length = 0; });
   // the real drawRegions wipes the canvas, draws the selection outline, and tells the overlays
   const drawRegions = vi.spyOn(ChartTool, "drawRegions").mockImplementation(
      (context: any) => {
         ctx.calls.length = 0;
         ctx.calls.push({ fn: "outline", args: [] });
         CanvasOverlays.drawn(ctx.canvas);
      });
   const state = { regions: [] as ChartRegion[] };
   vi.spyOn(comp, "getTreeRegions").mockImplementation(() => state.regions);
   // the snap code reads the index of the regions: the cue specs have none
   comp.findNearestSnap = vi.fn(() => null);
   comp.clearSnapGuideline = vi.fn();
   return { comp, comps, ctx, drawRegions, hit: (r: ChartRegion[]) => state.regions = r };
}

/** The middle of a region's rectangle (the pointer is on the label), else a point. */
function middle(regions: ChartRegion[]): number[] {
   const r: any = (regions.find(x => x.metaIdx == 0) || regions[0])?.pts?.[0]?.[0];
   return r ? [r[0][0] + r[1][0] / 2, r[0][1] + r[1][1] / 2] : [10, 10];
}

function move(s: Setup, regions: ChartRegion[], dx = 0): void {
   s.hit(regions);
   const [x, y] = middle(regions);
   s.comp.onMove({ button: 0, offsetX: x + dx - (s.comp.scrollLeft || 0), offsetY: y - (s.comp.scrollTop || 0) } as any);
}

/** Let the microtask of CanvasOverlays.drawn run. */
async function flush(): Promise<void> {
   await Promise.resolve();
   await Promise.resolve();
}

beforeEach(() => vi.useFakeTimers());

afterEach(() => {
   vi.clearAllTimers();
   vi.useRealTimers();
   vi.restoreAllMocks();
   restoreDescriptors();
   document.body.innerHTML = "";
});

describe("ChartPlotArea link cue - hover underline of a linked data label", () => {
   beforeEach(() => mockMatchMedia([]));

   it("[C4a, C4b, C4c, C4d] draws one 1 px line in the label colour under the hovered label, as long as the text", () => {
      const s = setup();
      const [tx0, , tx1] = LABELS[0].textBox;

      move(s, [LABELS[0]]);

      const rects = s.ctx.of("fillRect");
      expect(rects).toHaveLength(1);
      const [x, y, w, h] = rects[0].args;
      // baseline y 100, the line centre 1.5 px below it: row 101 (one device pixel)
      expect([y, h]).toEqual([101, 1]);
      // from the text start to the text end, not over the 40 px wide hit region
      expect(Math.abs(x - tx0)).toBeLessThanOrEqual(2);
      expect(Math.abs((x + w) - tx1)).toBeLessThanOrEqual(2);
      expect(w).toBeLessThan(40);
      expect(rects[0].style).toBe(COLOR);
   });

   it("[D-target] the line shows only inside the label's own region, not in the band the region lookup adds around a miss", () => {
      const s = setup();
      // the label's region is x 0..40: 3 px inside the edge, then 2 px outside (a lookup hit by
      // the 2 px margin of error, as the real region tree returns it)
      move(s, [LABELS[0]], -17);
      expect(s.ctx.of("fillRect")).toHaveLength(1);

      move(s, [LABELS[0]], -22);
      expect(s.ctx.of("fillRect")).toHaveLength(0);

      move(s, [LABELS[0]], 22);
      expect(s.ctx.of("fillRect")).toHaveLength(0);
   });

   it("[D-target] around the ink of a real label the cue area is 3.5 px on each side (+- 1 px), whatever the label bounds are", () => {
      // "$4,972,310" as the server measured it for the bar chart of the verifier: advance box
      // x 171.78..221.83 (the painted ink is x 172..222, from the pixel scan), the label bounds
      // x 167.5..223.0 put the text off centre (4.3 px left, 1.2 px right of the text box)
      const inkMin = 172;
      const inkMax = 222;
      const real = label(0, 167.5, 55.5, {
         textBox: [171.78, 71.42, 221.83, 71.42, 0, 14], labelColor: COLOR,
         ...rect(167.5, 57, 55.5, 18.5)
      } as any);
      const s = setup({}, {}, [real]);
      const mid = 167.5 + 55.5 / 2;
      const at = (px: number) => {
         move(s, [real], px - mid);
         return s.ctx.of("fillRect").length;
      };

      // 2.5 px from the ink on both sides: on the cue area
      expect(at(inkMin - 3.5 + 1)).toBe(1);
      expect(at(inkMax + 3.5 - 1)).toBe(1);
      // 4.5 px from the ink: off it, although the right one is outside the label bounds too
      expect(at(inkMin - 3.5 - 1)).toBe(0);
      expect(at(inkMax + 3.5 + 1)).toBe(0);
   });

   // the REAL region tree and lookup (ChartTool.getTreeRegions through the component), with
   // the regions shaped as measured on the instance: the label region is the text box (the
   // shared lookup reaches 4 px left and 2 px right of it: x 168.3..223.8 for this label)
   function realLookup(extra: ChartRegion[] = []): { s: Setup, real: ChartRegion } {
      const real = label(0, 171.78, 50.05, {
         textBox: [171.78, 71.42, 221.83, 71.42, 0, 14], labelColor: COLOR,
         ...rect(171.78, 57, 50.05, 18.5)
      } as any);
      const s = setup({}, {}, [real, ...extra]);
      (s.comp.getTreeRegions as any).mockRestore();
      s.comp.updateRegionTree();
      return { s, real };
   }

   function cueAt(s: Setup, x: number, y = 66): number {
      s.comp.onMove({ button: 0, offsetX: x, offsetY: y } as any);
      return s.ctx.of("fillRect").length;
   }

   it("[D-target] the real lookup: the cue covers the text box plus 3.5 px on each side (+- 1) and not 5.5 px", () => {
      const { s } = realLookup();
      const left = 171.78;
      const right = 221.83;

      expect(cueAt(s, left - 3.5 + 1)).toBe(1);
      expect(cueAt(s, right + 3.5 - 1)).toBe(1);
      expect(cueAt(s, left - 5.5)).toBe(0);
      expect(cueAt(s, right + 5.5)).toBe(0);
      // the cursor/tooltip lookup is unchanged: the label region only (plus its small
      // margin of error), so it ends before the cue does on the right
      expect(s.comp.getTreeRegions(right + 5, 66)).toHaveLength(0);
   });

   it("[D-target] the real lookup: of two neighbouring labels the one whose text holds the pointer wins", () => {
      const next = label(1, 228.28, 50.05, {
         textBox: [228.28, 71.42, 278.33, 71.42, 0, 14], labelColor: COLOR,
         ...rect(228.28, 57, 50.05, 18.5)
      } as any);
      const { s } = realLookup([next]);

      // in the 3.5 px margin of the first label's text and 2 px from the second's text box
      cueAt(s, 224.5);
      const first = s.ctx.of("fillRect")[0].args;
      expect(first[0]).toBeLessThan(200);

      // inside the second label's text
      cueAt(s, 250);
      expect(s.ctx.of("fillRect")).toHaveLength(1);
      expect(s.ctx.of("fillRect")[0].args[0]).toBeGreaterThan(220);
   });

   it("[C4f] moving to another linked label moves the line", () => {
      const s = setup();

      move(s, [LABELS[0]]);
      move(s, [LABELS[1]]);

      const rects = s.ctx.of("fillRect");
      expect(rects).toHaveLength(1);
      expect(rects[0].args[0]).toBe(LABELS[1].textBox[0]);
   });

   it("[D-hover-region] redraws only when the hovered label changes", () => {
      const s = setup();
      s.drawRegions.mockClear();

      for(let i = 0; i < 20; i++) {
         move(s, [LABELS[0]]);
      }

      expect(s.drawRegions).toHaveBeenCalledTimes(1);
   });

   it("[C4f] leaving the plot clears the line", () => {
      const s = setup();
      move(s, [LABELS[0]]);
      expect(s.ctx.of("fillRect")).toHaveLength(1);

      s.comp.onLeave({ relatedTarget: null } as any);

      expect(s.ctx.of("fillRect")).toHaveLength(0);
   });

   it("[C4f] moving to a label that is not linked, or onto an empty area, clears the line", () => {
      const s = setup();
      const plain = label(4, 200, 40, { hyperlinks: null });

      move(s, [LABELS[0]]);
      move(s, [plain]);
      expect(s.ctx.of("fillRect")).toHaveLength(0);

      move(s, [LABELS[0]]);
      move(s, []);
      expect(s.ctx.of("fillRect")).toHaveLength(0);
   });

   it("[C4f] a scroll clears the line and keeps the selection outline", () => {
      const s = setup();
      move(s, [LABELS[0]]);
      expect(s.ctx.of("fillRect")).toHaveLength(1);

      s.comp.scrollLeft = 7;
      s.comp.ngOnChanges({ scrollLeft: {} } as any);
      vi.advanceTimersByTime(50);

      expect(s.ctx.of("fillRect")).toHaveLength(0);
   });

   it("[C4f] a new model clears the line", () => {
      const s = setup();
      move(s, [LABELS[0]]);

      s.comp.model = makeModel({ vizModern: true, regionMetaDictionary: META } as any);

      expect(s.comp.hoverRegion).toBeNull();
      expect(CanvasOverlays.get(s.ctx.canvas)).toBeNull();
   });

   it("[C4f] a new chart object clears the line", () => {
      const s = setup();
      move(s, [LABELS[0]]);

      s.comp.chartObject = makePlot({ regions: LABELS.map(r => ({ ...r })) });
      vi.advanceTimersByTime(1);

      expect(s.ctx.of("fillRect")).toHaveLength(0);
      expect(s.comp.hoverRegion).toBeNull();
   });

   it("[C4f] starting a pan clears the line", () => {
      const s = setup();
      move(s, [LABELS[0]]);
      s.comp.panMode = true;

      s.comp.onDown({ which: 1, preventDefault: vi.fn(), stopImmediatePropagation: vi.fn(),
                      clientX: 1, clientY: 1 } as any);

      expect(s.ctx.of("fillRect")).toHaveLength(0);
   });

   it("[C4h] the line is drawn after the selection outline, which stays, and survives the timed redraw", () => {
      const s = setup();

      move(s, [LABELS[0]]);

      expect(s.ctx.calls[0].fn).toBe("outline");
      expect(s.ctx.of("fillRect")).toHaveLength(1);

      // the timed selection redraw wipes the canvas, and the line comes back with it
      s.comp.ngAfterViewInit();
      vi.advanceTimersByTime(1);

      expect(s.ctx.calls[0].fn).toBe("outline");
      expect(s.ctx.of("fillRect")).toHaveLength(1);
   });

   it("[C4h, D-overlay] the canvas keeps an overlay only while a line shows, and it suppresses nothing", () => {
      const s = setup();
      expect(CanvasOverlays.get(s.ctx.canvas)).toBeNull();

      move(s, [LABELS[0]]);
      const overlay = CanvasOverlays.get(s.ctx.canvas);
      expect(overlay).not.toBeNull();
      expect(overlay.suppresses(LABELS[0])).toBe(false);

      s.comp.onLeave({ relatedTarget: null } as any);
      expect(CanvasOverlays.get(s.ctx.canvas)).toBeNull();
   });

   it("[C4h] a direct draw of the selection (ChartTool.drawRegions) does not erase the line", async () => {
      const s = setup();
      move(s, [LABELS[0]]);

      // the chart area's flyover draw, from outside the plot: it wipes the canvas
      ChartTool.drawRegions(s.ctx as any, [], 0, 0);
      expect(s.ctx.of("fillRect")).toHaveLength(0);
      await flush();

      expect(s.ctx.calls[0].fn).toBe("outline");
      expect(s.ctx.of("fillRect")).toHaveLength(1);
   });

   it("[C4h] a new plotScaleInfo (a direct clear and draw) does not erase the line", async () => {
      const s = setup();
      move(s, [LABELS[0]]);

      s.comp.plotScaleInfo = { scale: 1.5, vertical: false, clear: false };
      await flush();

      expect(s.ctx.of("fillRect")).toHaveLength(1);
   });

   it("[C4h] a plotScaleInfo that only clears does not erase the line", async () => {
      const s = setup();
      move(s, [LABELS[0]]);

      s.comp.plotScaleInfo = { scale: 1, vertical: false, clear: true };
      expect(s.ctx.calls).toHaveLength(0);
      await flush();

      expect(s.ctx.of("fillRect")).toHaveLength(1);
   });

   it("[C4h] the line is not painted twice when the area painted it itself", async () => {
      const s = setup();

      move(s, [LABELS[0]]);
      await flush();

      expect(s.ctx.of("fillRect")).toHaveLength(1);
   });

   it("[C4g] the line stays on its label after a scroll: the canvas shift is taken off", () => {
      const s = setup();
      s.comp.scrollLeft = 30;
      s.comp.scrollTop = 5;

      move(s, [LABELS[1]]);

      const [x, y] = s.ctx.of("fillRect")[0].args;
      expect(x).toBe(LABELS[1].textBox[0] - 30);
      expect(y).toBe(101 - 5);
   });

   it("[C4g] at a viewsheet scale of 2 the line is two device rows, scaled with the label", () => {
      const s = setup();
      s.comps.scaleSubject.next(2);
      expect(s.comp.viewsheetScale).toBe(2);

      move(s, [LABELS[0]]);

      const [x, y, w, h] = s.ctx.of("fillRect")[0].args;
      expect(h).toBe(2);
      // centre (100 + 1.5) * 2 = 203 device px, minus half the 2 px thickness
      expect(y).toBe(202);
      expect(x).toBe(LABELS[0].textBox[0] * 2);
      expect(w).toBe((LABELS[0].textBox[2] - LABELS[0].textBox[0]) * 2);
   });

   it("[C4g] a changed viewsheet scale takes the line off until the next move", () => {
      const s = setup();
      move(s, [LABELS[0]]);

      s.comps.scaleSubject.next(1.5);

      expect(s.ctx.of("fillRect")).toHaveLength(0);
      move(s, [LABELS[0]]);
      expect(s.ctx.of("fillRect")).toHaveLength(1);
   });

   it("[C4b] at a device pixel ratio of 2 the flat line is 2 device rows of one colour", () => {
      setDpr(2);
      const s = setup();

      move(s, [LABELS[0]]);

      const [, y, , h] = s.ctx.of("fillRect")[0].args;
      expect(h).toBe(2);
      expect(y).toBe(202);
   });

   it("[C7] a rotated label's line runs along the text baseline at the text angle", () => {
      const rad = -30 * Math.PI / 180;
      // the text climbs to the right, 30 degrees (y down: angle -30), 40 px long
      const rotated = label(0, 0, 60, {
         textBox: [10, 100, 10 + 40 * Math.cos(rad), 100 + 40 * Math.sin(rad), -30, 12]
      });
      const s = setup({}, {}, [rotated]);

      move(s, [rotated]);

      const [m] = s.ctx.of("moveTo");
      const [l] = s.ctx.of("lineTo");
      expect(s.ctx.of("stroke")).toHaveLength(1);
      expect(s.ctx.of("fillRect")).toHaveLength(0);
      expect(Math.hypot(l.args[0] - m.args[0], l.args[1] - m.args[1])).toBeCloseTo(40, 5);
      expect(Math.atan2(l.args[1] - m.args[1], l.args[0] - m.args[0]) * 180 / Math.PI)
         .toBeCloseTo(-30, 5);
      // 1.5 px on the lower side of the baseline: (-sin, cos) * 1.5
      expect(m.args[0]).toBeCloseTo(10 - 1.5 * Math.sin(rad), 5);
      expect(m.args[1]).toBeCloseTo(100 + 1.5 * Math.cos(rad), 5);
   });

   it("[C5] the pointer on the mark outside the label's text region draws nothing", () => {
      const s = setup();

      move(s, [mark(3, 0, 40)]);

      expect(s.ctx.of("fillRect")).toHaveLength(0);
      expect(s.ctx.of("stroke")).toHaveLength(0);
   });

   it("[C5] a mark under the label's region does not hide the label's line", () => {
      const s = setup();

      move(s, [mark(3, 0, 40), LABELS[0]]);

      expect(s.ctx.of("fillRect")).toHaveLength(1);
   });
});

describe("ChartPlotArea link cue - gates", () => {
   beforeEach(() => mockMatchMedia([]));

   function noCue(s: Setup, regions: ChartRegion[] = [LABELS[0]]): void {
      move(s, regions);
      expect(s.ctx.of("fillRect")).toHaveLength(0);
      expect(s.ctx.of("stroke")).toHaveLength(0);
   }

   it("[C6a] draws nothing in the classic look (no vizModern)", () => {
      noCue(setup({ vizModern: false }));
      noCue(setup({ vizModern: undefined }));
   });

   it("[C6b] draws nothing when viewerMode is false (the Composer design mode)", () => {
      noCue(setup({}, { viewerMode: false }));
   });

   it("[C6c] draws nothing in the preview, where viewerMode is true", () => {
      noCue(setup({}, { viewerMode: true, previewMode: true }));
   });

   it("[C6d] draws nothing with hyperlinkIndicator false", () => {
      noCue(setup({ hyperlinkIndicator: false }));
   });

   it("[C6d] a model without hyperlinkIndicator has the indicator on", () => {
      const s = setup();
      move(s, [LABELS[0]]);
      expect(s.ctx.of("fillRect")).toHaveLength(1);
   });

   it("[C6f, C14] draws nothing for an old model: no drawn flag, no text box, no colour, no error", () => {
      for(const over of [{ drawn: undefined }, { textBox: undefined }, { labelColor: undefined },
                         { drawn: false }, { textBox: [1, 2, 3] }])
      {
         const old = label(0, 0, 40, over as any);
         const s = setup({}, {}, [old]);
         expect(() => move(s, [old])).not.toThrow();
         expect(s.ctx.of("fillRect")).toHaveLength(0);
         expect(s.ctx.of("stroke")).toHaveLength(0);
      }
   });

   it("[C6f] draws nothing for a region without hyperlinks", () => {
      noCue(setup(), [label(0, 0, 40, { hyperlinks: null })]);
      noCue(setup(), [label(0, 0, 40, { hyperlinks: [] })]);
   });

   it("[C6g] draws nothing with the snap-to-point tooltip on", () => {
      noCue(setup({ snapTooltip: true }));
   });

   it("[C6g] draws nothing with a data tip", () => {
      noCue(setup({}, { dataTip: "tip1" }));
   });

   it("[C6g] draws nothing in pan mode", () => {
      noCue(setup({}, { panMode: true }));
   });

   /**
    * An inline SVG plot, the modern default (the server sends inlineSvg true for every modern
    * chart), as the plot sees it: its tiles, and a pointer event whose target is not the canvas.
    */
   function inlineSetup(raised: boolean): Setup {
      const s = setup({ inlineSvg: true });
      s.comp.objectCanvas.nativeElement.getBoundingClientRect = () =>
         ({ left: 100, top: 50, width: 400, height: 300 });
      s.comp.inlineSvgTiles = [{
         isRaisedAboveCanvas: () => raised,
         highlightElement: vi.fn(),
         getElementAnchor: () => null
      }];
      return s;
   }

   // a mouse move over an inline SVG tile has the tile as target: no offsetX of the plot, only the
   // client position
   function tileMove(s: Setup, regions: ChartRegion[]): void {
      s.hit(regions);
      // the canvas is at (100, 50) in the viewport
      const [x, y] = middle(regions);
      s.comp.onMove({ button: 0, clientX: 100 + x, clientY: 50 + y } as any);
   }

   it("[C0b, C4a, G-client] draws the line on an inline SVG bar or pie plot (inlineSvg true, tiles under the canvas)", () => {
      const s = inlineSetup(false);

      expect(() => tileMove(s, [LABELS[0]])).not.toThrow();

      const rects = s.ctx.of("fillRect");
      expect(rects).toHaveLength(1);
      expect(rects[0].style).toBe(COLOR);
      expect(rects[0].args[3]).toBe(1);
   });

   it("[C4f] on an inline SVG plot the line moves with the pointer and clears on leave", () => {
      const s = inlineSetup(false);

      tileMove(s, [LABELS[0]]);
      const first = s.ctx.of("fillRect")[0].args[0];
      tileMove(s, [LABELS[1]]);

      expect(s.ctx.of("fillRect")).toHaveLength(1);
      expect(s.ctx.of("fillRect")[0].args[0]).toBeGreaterThan(first);

      tileMove(s, []);
      expect(s.ctx.of("fillRect")).toHaveLength(0);
   });

   it("[C15] draws nothing and throws nothing when an inline SVG tile is raised above the canvas (line, area, radar)", () => {
      const s = inlineSetup(true);

      expect(() => tileMove(s, [LABELS[0]])).not.toThrow();

      expect(s.ctx.of("fillRect")).toHaveLength(0);
      expect(s.ctx.of("stroke")).toHaveLength(0);
   });

   it("[C16a] a gate that turns off while the line shows takes it off at the next redraw", () => {
      const s = setup();
      move(s, [LABELS[0]]);
      expect(s.ctx.of("fillRect")).toHaveLength(1);

      s.comp.model.snapTooltip = true;
      s.comp.ngAfterViewInit();
      vi.advanceTimersByTime(1);

      expect(s.ctx.of("fillRect")).toHaveLength(0);
   });

   it("[C5] the pointer cursor over a linked label is unchanged (the link pointer)", () => {
      const s = setup();
      move(s, [LABELS[0]]);
      expect(s.comp.hostCursor).toBe("pointer");

      const off = setup({ hyperlinkIndicator: false });
      move(off, [LABELS[0]]);
      expect(off.comp.hostCursor).toBe("inherit");
   });
});

describe("ChartPlotArea link cue - touch-only devices", () => {
   it("[C6e, C6h] draws nothing for mouse events on a device whose primary input has no hover, and no dot", () => {
      mockMatchMedia(["(hover: none)"]);
      const s = setup();

      move(s, [LABELS[0]]);
      move(s, [LABELS[1]]);

      expect(s.ctx.of("fillRect")).toHaveLength(0);
      expect(s.ctx.of("stroke")).toHaveLength(0);
      expect(s.ctx.of("arc")).toHaveLength(0);
      expect(s.comp.hoverRegion).toBeNull();
   });

   it("[C6e] asks only the (hover: none) query: a device that answers true to every other query still gets the line", () => {
      const mm = mockMatchMedia(["(resolution: 2dppx)", "(hover: hover)", "(any-hover: none)"]);
      const s = setup();

      move(s, [LABELS[0]]);

      expect(mm).toHaveBeenCalledWith("(hover: none)");
      expect(s.ctx.of("fillRect")).toHaveLength(1);
      expect(s.ctx.of("arc")).toHaveLength(0);
   });

   it("[C6e] a browser without matchMedia is taken to have hover: no throw, the line shows", () => {
      removeMatchMedia();
      const s = setup();

      expect(() => move(s, [LABELS[0]])).not.toThrow();

      expect(s.ctx.of("fillRect")).toHaveLength(1);
   });

   it("[C6e] a matchMedia that throws is taken to have hover", () => {
      saveDescriptor("matchMedia");
      Object.defineProperty(window, "matchMedia", {
         value: () => { throw new Error("no media"); }, configurable: true, writable: true
      });
      const s = setup();

      expect(() => move(s, [LABELS[0]])).not.toThrow();

      expect(s.ctx.of("fillRect")).toHaveLength(1);
   });

   it("restores the matchMedia property it replaced (deletes it when absent)", () => {
      const before = Object.getOwnPropertyDescriptor(window, "matchMedia");
      mockMatchMedia(["(hover: none)"]);
      expect(typeof window.matchMedia).toBe("function");

      restoreDescriptors();

      expect(Object.getOwnPropertyDescriptor(window, "matchMedia")).toEqual(before);
   });
});
