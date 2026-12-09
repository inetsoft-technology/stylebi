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
import { ChartFocusRing as R } from "./chart-focus-ring";
import { ChartRegion } from "./chart-region";

/*
 * Bug #83491: the focus ring of a linked axis label. Pure functions, so the free-distance rule is
 * checked with synthetic gaps. Criterion ids (criteria.md) are in the test names. Every expected
 * value is the issue's own: the rule table (4.8), W = max(3 x s, 2) / max(2 x s, 2) (4.11), the
 * stroke of 2 css px at every dpr (4.10), the contrast ratios of the issue's table (5.1, 5.4).
 */
describe("ChartFocusRing rule table (4.8)", () => {
   // left and right at scale 1: W = 3; top and bottom: W = 2
   it("[4.8] G >= W + 1: 2 px stroke with its centre line at W", () => {
      const side = R.ringSide(4, R.wantedCentre("left", 1));
      expect(side).toMatchObject({ drawn: true, stroke: 2, centre: 3, clearance: 2 });
      expect(R.ringSide(100, R.wantedCentre("left", 1)).centre).toBe(3);
      const top = R.ringSide(3, R.wantedCentre("top", 1));
      expect(top).toMatchObject({ drawn: true, stroke: 2, centre: 2, clearance: 1 });
   });

   it("[4.8] 3 <= G < W + 1: 2 px stroke with its centre line at G - 1 (outer edge on the obstacle)", () => {
      // a synthetic W of 5 so the row has room: G from 3 up to 6
      expect(R.ringSide(3, 5)).toMatchObject({ stroke: 2, centre: 2, clearance: 1 });
      expect(R.ringSide(4, 5)).toMatchObject({ stroke: 2, centre: 3, clearance: 2 });
      expect(R.ringSide(5.9, 5)).toMatchObject({ stroke: 2, centre: 4, clearance: 3 });
      // outer edge = centre + 1 = floor(G)
      expect(R.ringSide(5.9, 5).centre + 1).toBe(5);
   });

   it("[4.8] 2 <= G < 3: 1 px stroke at 1.5, clearance 1", () => {
      expect(R.ringSide(2, 3)).toMatchObject({ drawn: true, stroke: 1, centre: 1.5, clearance: 1 });
      expect(R.ringSide(2.99, 3)).toMatchObject({ drawn: true, stroke: 1, centre: 1.5, clearance: 1 });
   });

   it("[4.8] G < 2: the side is not drawn", () => {
      expect(R.ringSide(1.99, 3).drawn).toBe(false);
      expect(R.ringSide(0, 3).drawn).toBe(false);
      expect(R.ringSide(-1, 3).drawn).toBe(false);
   });

   it("[4.8] bottom edge of the canvas: G >= 2 follows the table, below it any G is a 1 device px line", () => {
      expect(R.ringSide(2, 2, 1, true)).toMatchObject({ drawn: true, bottomLine: false });
      expect(R.ringSide(5, 2, 1, true)).toMatchObject({ drawn: true, stroke: 2, centre: 2 });

      for(const g of [1.99, 1, 0.5, 0, -0.5]) {
         expect(R.ringSide(g, 2, 1, true)).toMatchObject({ drawn: true, bottomLine: true, stroke: 1 });
      }
   });

   it("[4.8] without the canvas edge exception a G below 2 never draws a line", () => {
      expect(R.ringSide(1, 2, 1, false)).toMatchObject({ drawn: false, bottomLine: false });
   });

   it("[4.11] W = max(3 x s, 2) beside the text and max(2 x s, 2) above and below", () => {
      expect(R.wantedCentre("left", 1)).toBe(3);
      expect(R.wantedCentre("right", 1)).toBe(3);
      expect(R.wantedCentre("top", 1)).toBe(2);
      expect(R.wantedCentre("bottom", 1)).toBe(2);
      // scale 0.5: 1.5 and 1 are lifted to the floor of 2 on all four sides
      for(const d of ["left", "right", "top", "bottom"] as R.Direction[]) {
         expect(R.wantedCentre(d, 0.5)).toBe(2);
      }

      expect(R.wantedCentre("left", 2)).toBe(6);
      expect(R.wantedCentre("top", 2)).toBe(4);
   });

   it("[4.11] at scale 0.5 a far side is 2 px at centre 2 (clearance 1)", () => {
      expect(R.ringSide(60 * 0.5, R.wantedCentre("left", 0.5))).toMatchObject(
         { drawn: true, stroke: 2, centre: 2, clearance: 1 });
   });

   it("[4.10] at dpr 2 the stroke is 4 device px, a reduced side 2 and the bottom line 1", () => {
      // sizes are css px: x2 = device px
      expect(R.ringSide(10, 3, 2).stroke * 2).toBe(4);
      expect(R.ringSide(2.5, 3, 2).stroke * 2).toBe(2);
      expect(R.ringSide(0.5, 2, 2, true).stroke * 2).toBe(1);
   });

   it("[4.10] G is rounded down to whole device px before the rule applies", () => {
      // 2.9 css px at dpr 2 is 5.8 device px = 5 device px = 2.5 css px: still the 2 <= G < 3 row
      expect(R.ringSide(2.9, 3, 2).stroke).toBe(1);
      // 1.99 css px at dpr 2 is 3.98 -> 3 device px = 1.5 css px: not drawn
      expect(R.ringSide(1.99, 3, 2).drawn).toBe(false);
      // a fractional dpr rounds the stroke to a whole device px, at least 1
      expect(R.ringSide(10, 3, 1.5).stroke * 1.5).toBe(3);
   });
});

describe("ChartFocusRing colours (5.1, 5.3, 5.4)", () => {
   const LIGHT_CARD = "#ecebe9"; // rgb(236,235,233), the issue's light card
   const DARK_CARD = "#313034"; // rgb(49,48,52)

   it("[5.1] the contrast ratios of the issue's table", () => {
      const c = (a: string, b: string) => R.contrast(R.parseColor(a), R.parseColor(b));
      expect(c("#6A685F", LIGHT_CARD)).toBeCloseTo(4.69, 2);
      expect(c("#6A685F", "#ffffff")).toBeCloseTo(5.59, 2);
      expect(c("#6A685F", "#F8F7F4")).toBeCloseTo(5.22, 2);
      expect(c("#CAC4D0", DARK_CARD)).toBeCloseTo(7.685, 2);
      expect(c("#CAC4D0", "#252428")).toBeCloseTo(9.05, 2);
      expect(c("#6A685F", DARK_CARD)).toBeCloseTo(2.345, 2);
      expect(c("#CAC4D0", LIGHT_CARD)).toBeCloseTo(1.43, 2);
      expect(c("#ffffff", DARK_CARD)).toBeCloseTo(13.10, 2);
      expect(c("#000000", LIGHT_CARD)).toBeCloseTo(17.63, 2);
   });

   it("[5.1] the label colour is the ring colour when it has 3:1 against the background", () => {
      expect(R.colors("#6A685F", LIGHT_CARD)).toEqual({ ring: "#6A685F", inner: null, pair: null });
      expect(R.colors("#CAC4D0", DARK_CARD)).toEqual({ ring: "#CAC4D0", inner: null, pair: null });
   });

   it("[5.3, 5.4] below 3:1 the fallback gets the black or white line that contrasts more", () => {
      // #6A685F on a mid grey is 1.27:1; black gives 4.76:1
      expect(R.colors("#6A685F", "#787878").inner).toBe("#000000");
      expect(R.contrast([0, 0, 0], R.parseColor("#787878"))).toBeCloseTo(4.76, 2);
      // the label colour of the light look on the dark card is under 3:1: white
      expect(R.colors("#6A685F", DARK_CARD).inner).toBe("#ffffff");
      expect(R.colors("#CAC4D0", LIGHT_CARD).inner).toBe("#000000");
   });

   it("[5.4] the better of black and white is at least 4.58:1 on any flat background", () => {
      let worst = Infinity;

      for(let v = 0; v <= 255; v++) {
         const bg = [v, v, v];
         const best = Math.max(R.contrast([0, 0, 0], bg), R.contrast([255, 255, 255], bg));
         worst = Math.min(worst, best);
      }

      expect(worst).toBeGreaterThanOrEqual(4.58);
   });

   it("[5.6] a missing or unreadable background always gets the fallback", () => {
      expect(R.colors("#6A685F", undefined).inner).not.toBeNull();
      expect(R.colors("#6A685F", "not a colour").inner).not.toBeNull();
      expect(R.colors("#6A685F", null).inner).not.toBeNull();
   });
});

describe("ChartFocusRing unknown background: black and white pair (5.6, review finding 3)", () => {
   const input = (over: any = {}) => ({
      region: R.textRegion([10, 18, 40, 18, 0, 14, 3, 1, 30, 0]),
      frees: { top: 8.2, right: 60, bottom: 1, left: 10, canvasTop: false, canvasRight: true,
               canvasBottom: true, canvasLeft: true },
      dpr: 1, scale: 1, offsetX: 0, offsetY: 0, canvasWidth: 100, canvasHeight: 22,
      labelColor: "#6a685f", backgroundColor: "#ecebe9", bottomXAxis: true, ...over
   });

   it("[5.6] review finding 3: the pair is only for an unknown background", () => {
      // known flat backgrounds keep the single line
      expect(R.colors("#6A685F", "#787878").pair).toBeNull();
      expect(R.colors("#6A685F", "#313034").pair).toBeNull();
      expect(R.colors("#6A685F", "#ecebe9").pair).toBeNull();
      // unknown: black and white, the one that contrasts more with the ring on the outside
      expect(R.colors("#6A685F", undefined).pair).toEqual(["#ffffff", "#000000"]);
      expect(R.colors("#6A685F", "not a colour").pair).toEqual(["#ffffff", "#000000"]);
      expect(R.colors("#CAC4D0", null).pair).toEqual(["#000000", "#ffffff"]);
   });

   it("[5.6] review finding 3: the band is 1 px clearance, 1 px black, 1 px white, 2 px ring", () => {
      const roomy = R.layout(input({
         labelColor: "#6a685f", backgroundColor: undefined, bottomXAxis: false, canvasHeight: 60,
         frees: { top: 8.2, right: 60, bottom: 20, left: 10, canvasTop: false, canvasRight: false,
                  canvasBottom: false, canvasLeft: false } }));
      expect(roomy.bands.map(b => b.color).sort()).toEqual(["#000000", "#6a685f", "#ffffff"]);
      const at = (c: string) => roomy.bands.find(b => b.color === c);
      const ox = roomy.originX;
      expect([ox + at("#000000").inner.l, ox + at("#000000").outer.l]).toEqual([9, 8]);
      expect([ox + at("#ffffff").inner.l, ox + at("#ffffff").outer.l]).toEqual([8, 7]);
      expect([ox + at("#6a685f").inner.l, ox + at("#6a685f").outer.l]).toEqual([7, 5]);
   });

   it("[5.5] review finding 3: where a pair does not fit, one line, the one that contrasts more with the label colour", () => {
      const tight = R.layout(input({
         labelColor: "#6a685f", backgroundColor: undefined, bottomXAxis: false, canvasHeight: 60,
         frees: { top: 8.2, right: 4, bottom: 20, left: 10, canvasTop: false, canvasRight: false,
                  canvasBottom: false, canvasLeft: false } }));
      const white = tight.bands.find(b => b.color === "#ffffff");
      expect(Math.abs(white.outer.r - white.inner.r)).toBe(2);
      const black = tight.bands.find(b => b.color === "#000000");
      expect(black.outer.r).toBe(black.inner.r);
      // the bottom exception line is 1 device px, in the same colour
      const edge = R.layout(input({ backgroundColor: undefined }));
      const line = edge.bands.find(b => b.color === "#ffffff");
      expect(Math.abs(line.outer.b - line.inner.b)).toBe(1);
   });
});

describe("ChartFocusRing text region (4.2, 4.7)", () => {
   it("[4.2] a single line: along the baseline, 0.7 x H above it to D below it", () => {
      const t = R.textRegion([10, 18, 40, 18, 0, 14, 3, 1, 30, 0]);
      expect(t).toMatchObject({ a0: 0, a1: 30, c1: 3 });
      expect(t.c0).toBeCloseTo(-9.8, 5);
   });

   it("[4.2] without the appended values: one line and D = 0.2 x H", () => {
      const t = R.textRegion([10, 18, 40, 18, 0, 14]);
      expect(t.a1).toBe(30);
      expect(t.c0).toBeCloseTo(-9.8, 5);
      expect(t.c1).toBeCloseTo(2.8, 5);
   });

   it("[4.7] several lines: from the first line's top to D below the last baseline, across the widest", () => {
      // two lines, the last one 8 px wide inside a 30 px widest line, starting 11 px in
      const t = R.textRegion([21, 30, 29, 30, 0, 14, 3, 2, 30, 11]);
      expect(t.a0).toBe(-11);
      expect(t.a1).toBe(19);
      expect(t.c0).toBeCloseTo(-(9.8 + 14), 5);
      expect(t.c1).toBe(3);
   });
});

describe("ChartFocusRing free distance", () => {
   const text = R.textRegion([10, 18, 40, 18, 0, 14, 3, 1, 30, 0]);
   const canvas = { x0: 0, y0: 0, x1: 100, y1: 22 };
   const rect = (x0: number, y0: number, x1: number, y1: number) =>
      [[x0, y0], [x1, y0], [x1, y1], [x0, y1]];

   it("[4.4] the canvas edge and a neighbour label are the obstacles", () => {
      const f = R.freeDistances(text, [rect(46, 8, 80, 21)], canvas);
      expect(f.left).toBeCloseTo(10, 5);
      expect(f.right).toBeCloseTo(6, 5);
      expect(f.top).toBeCloseTo(18 - 9.8, 5);
      expect(f.bottom).toBeCloseTo(1, 5);
      expect(f.canvasBottom).toBe(true);
      expect(f.canvasRight).toBe(false);
   });

   it("[4.4] a neighbour that does not overlap along the side is no obstacle", () => {
      // above the text but to the right of its end
      const f = R.freeDistances(text, [rect(60, 0, 90, 5)], canvas);
      expect(f.top).toBeCloseTo(18 - 9.8, 5);
   });

   it("[4.9] a rotated label measures perpendicular to its own sides", () => {
      const t = R.textRegion([50, 50, 50 + 30 * Math.SQRT1_2, 50 + 30 * Math.SQRT1_2, 45, 14, 3,
                              1, 30, 0]);
      const f = R.freeDistances(t, [], { x0: 0, y0: 0, x1: 200, y1: 200 });
      expect(f.top).toBeGreaterThan(0);
      expect(f.top).toBeLessThan(200);
      expect(f.canvasTop).toBe(true);
   });
});

describe("ChartFocusRing layout (4.1-4.3, 4.10)", () => {
   const input = (over: any = {}) => ({
      region: R.textRegion([10, 18, 40, 18, 0, 14, 3, 1, 30, 0]),
      frees: { top: 8.2, right: 60, bottom: 1, left: 10, canvasTop: false, canvasRight: true,
               canvasBottom: true, canvasLeft: true },
      dpr: 1, scale: 1, offsetX: 0, offsetY: 0, canvasWidth: 100, canvasHeight: 22,
      labelColor: "#6a685f", backgroundColor: "#ecebe9", bottomXAxis: true, ...over
   });

   it("[4.2, 4.3] left and right 2 px with centre 3 px out, top 2 px at centre 2, bottom the last row", () => {
      const layout = R.layout(input());
      expect(layout.bands.length).toBe(1);
      const band = layout.bands[0];
      expect(band.color).toBe("#6a685f");
      const ox = layout.originX;
      const oy = layout.originY;
      // text region: x 10..40, y 8.2..21. left: inner edge 2 px from the text (8), outer 6
      expect([ox + band.inner.l, ox + band.outer.l]).toEqual([8, 6]);
      expect([ox + band.inner.r, ox + band.outer.r]).toEqual([42, 44]);
      // top: 1 px clearance, 2 px stroke; the inner edge is rounded away from the text
      expect([oy + band.inner.t, oy + band.outer.t]).toEqual([7, 5]);
      // bottom: one device px on the last pixel row of the canvas
      expect([oy + band.inner.b, oy + band.outer.b]).toEqual([21, 22]);
      expect(layout.sides.bottom.bottomLine).toBe(true);
      expect(layout.sides.left.clearance).toBe(2);
      expect(layout.sides.top.clearance).toBe(1);
   });

   it("[4.1] the corner radius of the centre line is 2 css px", () => {
      expect(R.RADIUS).toBe(2);
      const band = R.layout(input()).bands[0];
      // outer = centre line radius + half the stroke, inner = centre line radius - half the stroke
      expect(band.outerRadius).toEqual([3, 3, 3, 3]);
      expect(band.innerRadius).toEqual([1, 1, 1, 1]);
   });

   it("[4.10] at dpr 2 the strokes are 4 device px on whole device px", () => {
      const layout = R.layout(input({ dpr: 2, canvasWidth: 200, canvasHeight: 44 }));
      const band = layout.bands[0];
      const ox = layout.originX;
      expect(Math.abs(band.outer.l - band.inner.l)).toBe(4);
      expect(Number.isInteger(ox + band.inner.l)).toBe(true);
      expect(Number.isInteger(ox + band.outer.l)).toBe(true);
      // the bottom exception line is 1 device px
      expect(Math.abs(band.outer.b - band.inner.b)).toBe(1);
   });

   it("[4.4, 4.8] a side with under 2 px free is left open", () => {
      const layout = R.layout(input({
         frees: { top: 8.2, right: 1.5, bottom: 8, left: 10, canvasTop: false, canvasRight: false,
                  canvasBottom: false, canvasLeft: true },
         bottomXAxis: false, canvasHeight: 40 }));
      expect(layout.sides.right.drawn).toBe(false);
      const band = layout.bands[0];
      expect(band.outer.r).toBe(band.inner.r);
   });

   it("[4.9] a rotated label's ring is the same rectangle rotated by the text angle", () => {
      const angle = 45;
      const region = R.textRegion([50, 50, 50 + 30 * Math.SQRT1_2, 50 + 30 * Math.SQRT1_2, angle,
                                   14, 3, 1, 30, 0]);
      const layout = R.layout(input({
         region, frees: { top: 20, right: 20, bottom: 20, left: 20, canvasTop: false,
                          canvasRight: false, canvasBottom: false, canvasLeft: false },
         canvasWidth: 200, canvasHeight: 200, bottomXAxis: true }));
      expect(layout.rotation).toBeCloseTo(Math.PI / 4, 8);
      // no exception on a rotated label; every side is a 2 px stroke
      expect(layout.sides.bottom.bottomLine).toBe(false);
      const band = layout.bands[0];
      expect(Math.abs(band.outer.t - band.inner.t)).toBe(2);
      expect(Math.abs(band.outer.b - band.inner.b)).toBe(2);
   });

   it("[5.3, 5.5] a low contrast label colour gets the band where there is room, the line alone where not", () => {
      const roomy = R.layout(input({
         labelColor: "#6a685f", backgroundColor: "#787878", bottomXAxis: false, canvasHeight: 60,
         frees: { top: 8.2, right: 60, bottom: 20, left: 10, canvasTop: false, canvasRight: false,
                  canvasBottom: false, canvasLeft: false } }));
      expect(roomy.bands.map(b => b.color).sort()).toEqual(["#000000", "#6a685f"]);
      const line = roomy.bands.find(b => b.color === "#000000");
      const ring = roomy.bands.find(b => b.color === "#6a685f");
      const ox = roomy.originX;
      // left: 1 px clearance, 2 px line, 2 px ring: 5 px from the text in all
      expect([ox + line.inner.l, ox + line.outer.l]).toEqual([9, 7]);
      expect([ox + ring.inner.l, ox + ring.outer.l]).toEqual([7, 5]);

      // top has 8.2 px but the right side has only 4: the line alone, at the table's stroke
      const tight = R.layout(input({
         labelColor: "#6a685f", backgroundColor: "#787878", bottomXAxis: false, canvasHeight: 60,
         frees: { top: 8.2, right: 4, bottom: 20, left: 10, canvasTop: false, canvasRight: false,
                  canvasBottom: false, canvasLeft: false } }));
      const tightLine = tight.bands.find(b => b.color === "#000000");
      expect(Math.abs(tightLine.outer.r - tightLine.inner.r)).toBe(2);
      // the ring colour has no stroke on the right
      const tightRing = tight.bands.find(b => b.color === "#6a685f");
      expect(tightRing.outer.r).toBe(tightRing.inner.r);
   });

   it("[5.5] the bottom exception line is drawn in the contrasting colour when the fallback applies", () => {
      const layout = R.layout(input({ backgroundColor: "#787878" }));
      const line = layout.bands.find(b => b.color === "#000000");
      expect(line).toBeDefined();
      expect(Math.abs(line.outer.b - line.inner.b)).toBe(1);
      expect(layout.originY + line.outer.b).toBe(22);
   });
});

function label(index: number, sx: number, sy: number, ex: number, ey: number,
               extra: Partial<ChartRegion> = {}): ChartRegion
{
   return { index, rowIdx: index, valIdx: index, metaIdx: 1, tipIdx: -1, noselect: false,
            hyperlinks: [{ name: "a" } as any], drawn: true,
            textBox: [sx, sy, ex, ey, 0, 14, 3, 1, ex - sx, 0], segTypes: [[8]],
            pts: [[[[sx, 0], [ex - sx, 20]]]], ...extra } as any;
}

describe("ChartFocusRing reachable labels and keyboard order (1.6, 2)", () => {
   const noLine = () => false;

   it("[1.6] reachable: a link, the drawn flag, the text box, and not the axis line", () => {
      const ok = label(0, 0, 18, 30, 18);
      expect(R.isReachable(ok, noLine)).toBe(true);
      expect(R.isReachable({ ...ok, hyperlinks: [] } as any, noLine)).toBe(false);
      expect(R.isReachable({ ...ok, hyperlinks: null } as any, noLine)).toBe(false);
      // thinned or not drawn
      expect(R.isReachable({ ...ok, drawn: false } as any, noLine)).toBe(false);
      // lightweight charts and the marimekko top axis send no flag
      expect(R.isReachable({ ...ok, drawn: undefined } as any, noLine)).toBe(false);
      // a composite label has no text box
      expect(R.isReachable({ ...ok, textBox: undefined } as any, noLine)).toBe(false);
      expect(R.isReachable(ok, () => true)).toBe(false);
   });

   it("[2.1, 2.2] along an x axis the order is by text position, with no wrap", () => {
      const grid = R.arrange([label(2, 200, 18, 240, 18), label(0, 0, 18, 30, 18),
                              label(1, 100, 18, 130, 18)], "bottom_x_axis", () => "Cat");
      expect(grid.all.map(l => l.region.rowIdx)).toEqual([0, 1, 2]);
      const [a, b, c] = grid.all;
      expect(R.move(grid, a, "next")).toBe(b);
      expect(R.move(grid, b, "previous")).toBe(a);
      expect(R.move(grid, a, "previous")).toBeNull();
      expect(R.move(grid, c, "next")).toBeNull();
      expect(R.move(grid, b, "first")).toBe(a);
      expect(R.move(grid, b, "last")).toBe(c);
   });

   it("[2.3] rotated labels are ordered along the axis", () => {
      const rot = (i: number, x: number) => label(i, x, 40, x + 20, 60, {
         textBox: [x, 40, x + 20, 60, 45, 14, 3, 1, 28, 0] });
      const grid = R.arrange([rot(1, 120), rot(0, 20), rot(2, 220)], "bottom_x_axis", () => "");
      expect(grid.all.map(l => l.region.rowIdx)).toEqual([0, 1, 2]);
   });

   it("[2.4] rows of a multi-field x axis: the row nearest the plot first, the nearest position kept", () => {
      const inner = [label(0, 10, 18, 40, 18, { valIdx: 10 }), label(1, 100, 18, 130, 18, { valIdx: 11 })];
      const outer = [label(2, 40, 40, 70, 40, { valIdx: 20 }), label(3, 90, 40, 120, 40, { valIdx: 21 })];
      const field = (r: ChartRegion) => r.valIdx < 20 ? "A" : "B";
      const grid = R.arrange([...outer, ...inner], "bottom_x_axis", field);
      // the plot is above a bottom axis: the row with the smaller y is first
      expect(grid.lines[0].map(l => l.region.rowIdx)).toEqual([0, 1]);
      expect(grid.lines[1].map(l => l.region.rowIdx)).toEqual([2, 3]);
      // Down (away from the plot) from the second label of the first row: nearest position
      expect(R.move(grid, grid.lines[0][1], "across-forward", false).region.rowIdx).toBe(3);
      // Up from the first of the second row goes back to the nearest in the first row
      expect(R.move(grid, grid.lines[1][0], "across-back", false).region.rowIdx).toBe(0);
      // no wrap across rows
      expect(R.move(grid, grid.lines[1][0], "across-forward", false)).toBeNull();
      expect(R.move(grid, grid.lines[0][0], "across-back", false)).toBeNull();
   });

   it("[2.5] left y axis: down/up move along the column, right/left change the column", () => {
      const col = (i: number, y: number, x: number, v: number) =>
         label(i, x, y, x + 30, y, { valIdx: v });
      const labels = [col(0, 20, 100, 1), col(1, 60, 100, 2), col(2, 20, 10, 11),
                      col(3, 60, 10, 12)];
      const grid = R.arrange(labels, "left_y_axis", (r) => r.valIdx < 10 ? "inner" : "outer");
      // the plot is to the right of a left axis: the column with the larger x is first
      expect(grid.lines[0].map(l => l.region.rowIdx)).toEqual([0, 1]);
      expect(R.move(grid, grid.lines[0][0], "next").region.rowIdx).toBe(1);
      expect(R.move(grid, grid.lines[0][1], "next")).toBeNull();
      // Left goes away from the plot: the later column; Right goes back
      expect(R.move(grid, grid.lines[0][0], "across-forward", true)).toBeNull();
      expect(R.move(grid, grid.lines[0][0], "across-back", true).region.rowIdx).toBe(2);
   });

   it("[1.4] the labels are indexed 1 of M across the axis (aria-posinset)", () => {
      const grid = R.arrange([label(0, 0, 18, 30, 18), label(1, 100, 18, 130, 18)],
                             "bottom_x_axis", () => "");
      expect(grid.all.map(l => l.index)).toEqual([0, 1]);
      expect(R.labelKey(grid.all[1].region)).toBe("1/1/1");
   });
});
