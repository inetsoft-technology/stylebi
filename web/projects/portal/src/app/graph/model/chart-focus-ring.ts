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
import { ChartRegion } from "./chart-region";

/**
 * The keyboard focus ring of a linked axis label and the keyboard order of the labels (Bug #83491).
 *
 * Everything here is a pure function of its inputs, so the free-distance rule can be tested with
 * synthetic gaps. All distances of the rule are screen css px (model distance x dashboard scale).
 */
export namespace ChartFocusRing {
   /** The corner radius of the centre line of the ring, in css px. */
   export const RADIUS = 2;
   /** The stroke of the ring, in css px, at every dashboard scale. */
   export const STROKE = 2;
   /** The stroke of a side with little room, in css px. */
   export const REDUCED_STROKE = 1;
   /** The lowest contrast of the ring colour against the background that keeps the plain ring. */
   export const MIN_CONTRAST = 3;
   /** The room kept between a scrolled-to ring and the edge of the axis, in css px. */
   export const SCROLL_MARGIN = 8;
   /** The room a full fallback band needs on a side: 1 px clearance, 2 px line, 2 px ring. */
   export const BAND_ROOM = 5;
   /** The text region reaches this fraction of the line height above the baseline. */
   export const ASCENT = 0.7;
   /** The descent used when the server did not send one, as a fraction of the line height. */
   export const DEFAULT_DESCENT = 0.2;

   export type Direction = "top" | "right" | "bottom" | "left";
   const SIDES: Direction[] = ["top", "right", "bottom", "left"];

   /** One side of the ring as the free-distance rule decides it. All distances in css px. */
   export interface Side {
      /** whether the side has a stroke */
      drawn: boolean;
      /** the stroke width; for the bottom line it is one device px */
      stroke: number;
      /** the centre line of the stroke from the text region */
      centre: number;
      /** the room between the inner edge of the stroke and the text region */
      clearance: number;
      /** the 1 device px line on the last row of the canvas (bottom edge exception) */
      bottomLine: boolean;
   }

   /**
    * The wanted centre line of the stroke at a dashboard scale: 3 x s beside the text and 2 x s
    * above and below it, never under 2.
    */
   export function wantedCentre(direction: Direction, scale: number): number {
      const s = scale > 0 ? scale : 1;
      return Math.max((direction === "left" || direction === "right" ? 3 : 2) * s, 2);
   }

   /**
    * Decide one side of the ring from the free distance G, in css px, on that side.
    *
    * @param g          the free distance perpendicular to the side to the nearest obstacle.
    * @param wanted     the wanted centre line, see {@link wantedCentre}.
    * @param dpr        the device pixel ratio. G is first rounded down to whole device px, and a
    *                   stroke is a whole number of device px (at least 1).
    * @param canvasEdge true for the bottom side of a bottom x axis when the canvas edge is its
    *                   obstacle: below 2 px it is a 1 device px line on the last row of the
    *                   canvas instead of nothing.
    */
   export function ringSide(g: number, wanted: number, dpr: number = 1,
                            canvasEdge: boolean = false): Side
   {
      const ratio = dpr > 0 ? dpr : 1;
      const gd = Math.floor(Math.max(g, 0) * ratio + 1e-9) / ratio;
      const full = Math.max(1, Math.round(STROKE * ratio)) / ratio;
      const reduced = Math.max(1, Math.round(REDUCED_STROKE * ratio)) / ratio;

      if(gd >= wanted + 1) {
         return { drawn: true, stroke: full, centre: wanted, clearance: wanted - full / 2,
                  bottomLine: false };
      }

      if(gd >= 3) {
         return { drawn: true, stroke: full, centre: gd - full / 2, clearance: gd - full,
                  bottomLine: false };
      }

      if(gd >= 2) {
         return { drawn: true, stroke: reduced, centre: 1 + reduced / 2, clearance: 1,
                  bottomLine: false };
      }

      if(canvasEdge) {
         return { drawn: true, stroke: 1 / ratio, centre: 0, clearance: 0, bottomLine: true };
      }

      return { drawn: false, stroke: 0, centre: 0, clearance: 0, bottomLine: false };
   }

   // ------------------------------------------------------------------------------------------
   // colour

   /** Parse #rgb or #rrggbb (or rgb(r, g, b)); null when it is none of them. */
   export function parseColor(value: string): number[] {
      if(!value) {
         return null;
      }

      const text = value.trim();
      let m = /^#([0-9a-f]{6})$/i.exec(text);

      if(m) {
         const n = parseInt(m[1], 16);
         return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
      }

      m = /^#([0-9a-f]{3})$/i.exec(text);

      if(m) {
         return m[1].split("").map(c => parseInt(c + c, 16));
      }

      m = /^rgba?\(\s*(\d+)[\s,]+(\d+)[\s,]+(\d+)/i.exec(text);
      return m ? [Number(m[1]), Number(m[2]), Number(m[3])] : null;
   }

   /** The WCAG relative luminance of a colour. */
   export function luminance(rgb: number[]): number {
      const [r, g, b] = rgb.map(v => {
         const c = v / 255;
         return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
      });

      return 0.2126 * r + 0.7152 * g + 0.0722 * b;
   }

   /** The WCAG contrast ratio of two colours. */
   export function contrast(a: number[], b: number[]): number {
      const la = luminance(a);
      const lb = luminance(b);
      return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
   }

   export interface Colors {
      /** the colour of the ring */
      ring: string;
      /** the contrasting inner line of the fallback band; null when the plain ring is used */
      inner: string | null;
      /**
       * A black and a white line side by side (the outer one first), where the background is not
       * known and a single line could vanish into it; else null.
       */
      pair: string[] | null;
   }

   /**
    * The colours of the ring. It is drawn in the label colour when that has at least 3:1 against
    * the flat background behind the axis. Otherwise (low contrast, no background colour, a colour
    * that cannot be read) it gets a black or white inner line, whichever contrasts more with the
    * background. With no background to test (its own page colour, an image, a gradient, an old
    * model) there is no way to tell which one contrasts, so both are drawn side by side (pair):
    * the one that contrasts more with the ring outermost, against the ring, the other inside it.
    * A band too narrow for the pair gets the one that contrasts more with the ring, alone.
    */
   export function colors(labelColor: string, backgroundColor: string): Colors {
      const ring = parseColor(labelColor);
      const bg = parseColor(backgroundColor);

      if(ring && bg && contrast(ring, bg) >= MIN_CONTRAST) {
         return { ring: labelColor, inner: null, pair: null };
      }

      const black = [0, 0, 0];
      const white = [255, 255, 255];
      let inner: string;

      if(bg) {
         inner = contrast(black, bg) >= contrast(white, bg) ? "#000000" : "#ffffff";
      }
      else {
         const blackFirst = !ring || contrast(black, ring) >= contrast(white, ring);
         inner = blackFirst ? "#000000" : "#ffffff";
         return { ring: labelColor, inner, pair: [inner, blackFirst ? "#ffffff" : "#000000"] };
      }

      return { ring: labelColor, inner, pair: null };
   }

   // ------------------------------------------------------------------------------------------
   // the text region of a label and the free distances around it

   /** The text region of a label in its own frame, in region units. */
   export interface TextRegion {
      /** the start of the last line's baseline */
      x: number;
      y: number;
      /** the text direction in degrees (y down, clockwise positive) */
      angle: number;
      /** along the text direction; 0 is the start of the baseline */
      a0: number;
      a1: number;
      /** across (the normal points below the text); 0 is the baseline */
      c0: number;
      c1: number;
   }

   /**
    * The text region the ring frames, from the text box the server sends: [startX, startY, endX,
    * endY, angle, height, descent, lineCount, widestLineWidth, lastLineOffset]. Along the
    * baseline from its start to its end, and across it from 0.7 x height above the baseline to
    * the descent below it. A label of several lines is framed around all lines, across its
    * widest. Without the last four values the label is one line, and without the descent it is
    * 0.2 x height.
    */
   export function textRegion(box: number[]): TextRegion {
      const [sx, sy, ex, ey, angle, height] = box;
      const descent = box.length >= 7 ? box[6] : DEFAULT_DESCENT * height;
      const lines = box.length >= 10 && box[7] >= 1 ? box[7] : 1;
      let a0 = 0;
      let a1 = Math.hypot(ex - sx, ey - sy);

      if(box.length >= 10 && lines > 1) {
         a0 = -box[9];
         a1 = a0 + box[8];
      }

      return { x: sx, y: sy, angle, a0, a1,
               c0: -(ASCENT * height + (lines - 1) * height), c1: descent };
   }

   /** The corners of a region (a rectangle or polygon) as polygons, in region units. */
   export function regionPolygons(region: ChartRegion): number[][][] {
      const result: number[][][] = [];

      (region.pts || []).forEach((sub, n) => (sub || []).forEach((poly) => {
         const types = region.segTypes?.[n] || [];

         if(types.length == 1 && types[0] == 8 && poly.length >= 2) {
            const [x, y] = poly[0];
            const [w, h] = poly[1];
            result.push([[x, y], [x + w, y], [x + w, y + h], [x, y + h]]);
         }
         else {
            result.push(poly);
         }
      }));

      return result;
   }

   /** The canvas as a box in region units. */
   export interface Box {
      x0: number;
      y0: number;
      x1: number;
      y1: number;
   }

   export interface Frees {
      /** the free distance on each side, in region units */
      top: number;
      right: number;
      bottom: number;
      left: number;
      /** whether the canvas edge is the nearest obstacle of a side */
      canvasTop: boolean;
      canvasRight: boolean;
      canvasBottom: boolean;
      canvasLeft: boolean;
   }

   function rayToBox(px: number, py: number, dx: number, dy: number, box: Box): number {
      let best = Infinity;

      if(dx > 1e-9) {
         best = Math.min(best, (box.x1 - px) / dx);
      }
      else if(dx < -1e-9) {
         best = Math.min(best, (box.x0 - px) / dx);
      }

      if(dy > 1e-9) {
         best = Math.min(best, (box.y1 - py) / dy);
      }
      else if(dy < -1e-9) {
         best = Math.min(best, (box.y0 - py) / dy);
      }

      return Math.max(0, best);
   }

   /**
    * The free distance on each side of a text region: measured perpendicular to the side, to the
    * nearest obstacle. An obstacle is another polygon whose extent along the side overlaps it,
    * or the canvas edge.
    *
    * @param region    the text region of the label
    * @param obstacles the polygons of the other labels, and of the axis line of a y axis
    * @param canvas    the visible canvas in region units
    */
   export function freeDistances(region: TextRegion, obstacles: number[][][], canvas: Box): Frees {
      const rad = region.angle * Math.PI / 180;
      const ux = Math.cos(rad);
      const uy = Math.sin(rad);
      const nx = -uy;
      const ny = ux;
      const eps = 1e-6;
      let top = Infinity;
      let right = Infinity;
      let bottom = Infinity;
      let left = Infinity;

      for(const poly of obstacles) {
         let aMin = Infinity;
         let aMax = -Infinity;
         let cMin = Infinity;
         let cMax = -Infinity;

         for(const p of poly) {
            const dx = p[0] - region.x;
            const dy = p[1] - region.y;
            const a = dx * ux + dy * uy;
            const c = dx * nx + dy * ny;
            aMin = Math.min(aMin, a);
            aMax = Math.max(aMax, a);
            cMin = Math.min(cMin, c);
            cMax = Math.max(cMax, c);
         }

         const alongOverlap = aMax > region.a0 + eps && aMin < region.a1 - eps;
         const acrossOverlap = cMax > region.c0 + eps && cMin < region.c1 - eps;

         if(alongOverlap && cMax <= region.c0 + eps) {
            top = Math.min(top, region.c0 - cMax);
         }

         if(alongOverlap && cMin >= region.c1 - eps) {
            bottom = Math.min(bottom, cMin - region.c1);
         }

         if(acrossOverlap && aMax <= region.a0 + eps) {
            left = Math.min(left, region.a0 - aMax);
         }

         if(acrossOverlap && aMin >= region.a1 - eps) {
            right = Math.min(right, aMin - region.a1);
         }
      }

      const point = (a: number, c: number) =>
         [region.x + a * ux + c * nx, region.y + a * uy + c * ny];
      const edge = (a: number, c: number, dirA: number, dirC: number) => {
         const [px, py] = point(a, c);
         return rayToBox(px, py, dirA * ux + dirC * nx, dirA * uy + dirC * ny, canvas);
      };
      const canvasTop = Math.min(edge(region.a0, region.c0, 0, -1),
                                 edge(region.a1, region.c0, 0, -1));
      const canvasBottom = Math.min(edge(region.a0, region.c1, 0, 1),
                                    edge(region.a1, region.c1, 0, 1));
      const canvasLeft = Math.min(edge(region.a0, region.c0, -1, 0),
                                  edge(region.a0, region.c1, -1, 0));
      const canvasRight = Math.min(edge(region.a1, region.c0, 1, 0),
                                   edge(region.a1, region.c1, 1, 0));

      return {
         top: Math.min(top, canvasTop), right: Math.min(right, canvasRight),
         bottom: Math.min(bottom, canvasBottom), left: Math.min(left, canvasLeft),
         canvasTop: canvasTop <= top, canvasRight: canvasRight <= right,
         canvasBottom: canvasBottom <= bottom, canvasLeft: canvasLeft <= left
      };
   }

   // ------------------------------------------------------------------------------------------
   // layout and drawing

   /** One coloured frame: an outer and an inner rectangle in device px, in the label's frame. */
   export interface Band {
      color: string;
      outer: { l: number, t: number, r: number, b: number };
      inner: { l: number, t: number, r: number, b: number };
      /** the corner radius of the outer edge, device px, per corner: tl, tr, br, bl */
      outerRadius: number[];
      innerRadius: number[];
   }

   export interface Layout {
      /** the point the label's frame starts at (start of the baseline), device px */
      originX: number;
      originY: number;
      /** the rotation of the frame in radians; 0 is flat */
      rotation: number;
      bands: Band[];
      sides: { [d in Direction]: Side };
      /** the outer corners of the ring in canvas device px, for the menu anchor and scrolling */
      corners: number[][];
   }

   export interface LayoutInput {
      region: TextRegion;
      frees: Frees;
      /** device pixel ratio */
      dpr: number;
      /** the dashboard scale */
      scale: number;
      /** the canvas offset in region units */
      offsetX: number;
      offsetY: number;
      /** the canvas size in device px */
      canvasWidth: number;
      canvasHeight: number;
      labelColor: string;
      backgroundColor: string;
      /** whether the label is on a bottom x axis, where the bottom edge exception applies */
      bottomXAxis: boolean;
   }

   interface Stroke {
      color: string;
      /** distance of the inner edge from the text region and the stroke width, css px */
      from: number;
      width: number;
   }

   interface SideLayers {
      side: Side;
      layers: Stroke[];
      /** the bottom line on the last row of the canvas */
      bottomLine: boolean;
   }

   /** The strokes of one side: the plain ring, or the fallback band, or the line alone. */
   function sideLayers(side: Side, g: number, dpr: number, palette: Colors): SideLayers {
      const strokes: Stroke[] = [];

      if(!side.drawn) {
         return { side, layers: strokes, bottomLine: false };
      }

      const lineColor = palette.inner;

      if(side.bottomLine) {
         strokes.push({ color: lineColor || palette.ring, from: 0, width: side.stroke });
         return { side, layers: strokes, bottomLine: true };
      }

      if(!lineColor) {
         strokes.push({ color: palette.ring, from: side.clearance, width: side.stroke });
      }
      else if(Math.floor(g * dpr + 1e-9) / dpr >= BAND_ROOM) {
         if(palette.pair) {
            // the 2 px line as two 1 px lines, the one that contrasts with the ring on the outside
            strokes.push({ color: palette.pair[1], from: 1, width: 1 });
            strokes.push({ color: palette.pair[0], from: 2, width: 1 });
         }
         else {
            strokes.push({ color: lineColor, from: 1, width: 2 });
         }

         strokes.push({ color: palette.ring, from: 3, width: 2 });
      }
      else {
         // the band does not fit: the contrasting line alone, at the stroke and position of the
         // rule
         strokes.push({ color: lineColor, from: side.clearance, width: side.stroke });
      }

      return { side, layers: strokes, bottomLine: false };
   }

   /**
    * Lay the ring out in device px. A flat label's edges are whole device px, the inner edge
    * rounded away from the text; a rotated label's frame is the same rectangle rotated, drawn
    * with anti-aliasing.
    */
   export function layout(input: LayoutInput): Layout {
      const { region, frees, dpr, scale } = input;
      const ratio = dpr > 0 ? dpr : 1;
      const k = ratio * (scale > 0 ? scale : 1);
      const flat = Math.abs(Math.sin(region.angle * Math.PI / 180)) < 1e-6;
      const palette = colors(input.labelColor, input.backgroundColor);
      // the free distances in screen css px
      const gScreen = (g: number) => g * (scale > 0 ? scale : 1);
      const decide = (d: Direction, g: number, edge: boolean) =>
         ringSide(gScreen(g), wantedCentre(d, scale), ratio, edge);
      const bottomEdge = input.bottomXAxis && flat && frees.canvasBottom;
      const sides = {
         top: decide("top", frees.top, false),
         right: decide("right", frees.right, false),
         bottom: decide("bottom", frees.bottom, bottomEdge),
         left: decide("left", frees.left, false)
      };
      const layers = {
         top: sideLayers(sides.top, gScreen(frees.top), ratio, palette),
         right: sideLayers(sides.right, gScreen(frees.right), ratio, palette),
         bottom: sideLayers(sides.bottom, gScreen(frees.bottom), ratio, palette),
         left: sideLayers(sides.left, gScreen(frees.left), ratio, palette)
      };
      const originX = (region.x - input.offsetX) * k;
      const originY = (region.y - input.offsetY) * k;
      // the text region in device px, in the frame of the label
      const text = { l: region.a0 * k, r: region.a1 * k, t: region.c0 * k, b: region.c1 * k };
      // a flat frame is positioned on the canvas, so snap in canvas px
      const snap = (v: number, origin: number, up: boolean) => !flat ? v :
         (up ? Math.ceil(origin + v - 1e-6) : Math.floor(origin + v + 1e-6)) - origin;
      const colorsUsed: string[] = [];

      Object.values(layers).forEach(l => l.layers.forEach(s => {
         if(!colorsUsed.includes(s.color)) {
            colorsUsed.push(s.color);
         }
      }));

      // the edges of one stroke of a side, in device px relative to the text region edge
      const edges = (d: Direction, stroke: Stroke, previousOuter: number | null) => {
         const horizontal = d === "left" || d === "right";
         const origin = horizontal ? originX : originY;
         const outward = d === "right" || d === "bottom";
         const towards = (outward ? 1 : -1);
         const base = d === "left" ? text.l : d === "right" ? text.r : d === "top" ? text.t : text.b;
         let inner = previousOuter != null ? previousOuter :
            base + towards * stroke.from * ratio;
         // the inner edge is rounded away from the text
         inner = previousOuter != null ? inner : snap(inner, origin, outward);
         const width = Math.max(1, Math.round(stroke.width * ratio));
         return { inner, outer: inner + towards * width };
      };

      const bands: Band[] = [];

      for(const color of colorsUsed) {
         const o = { l: 0, t: 0, r: 0, b: 0 };
         const i = { l: 0, t: 0, r: 0, b: 0 };
         const drawn: { [d in Direction]: boolean } =
            { top: false, right: false, bottom: false, left: false };
         const widths: { [d in Direction]: number } = { top: 0, right: 0, bottom: 0, left: 0 };

         for(const d of SIDES) {
            const sl = layers[d];
            const key = d === "left" ? "l" : d === "right" ? "r" : d === "top" ? "t" : "b";
            let prior: number | null = null;
            let found: { inner: number, outer: number } = null;

            for(const stroke of sl.layers) {
               const e = edges(d, stroke, prior);
               prior = e.outer;

               if(stroke.color === color) {
                  found = e;
               }
            }

            if(sl.bottomLine && found) {
               // the last device pixel row of the canvas, in the frame of the label
               found = { inner: input.canvasHeight - 1 - originY, outer: input.canvasHeight - originY };
            }

            if(found) {
               i[key] = found.inner;
               o[key] = found.outer;
               drawn[d] = true;
               widths[d] = Math.abs(found.outer - found.inner);
            }
            else {
               // no stroke of this colour here: both edges on the text side of it
               const edge = d === "left" ? text.l : d === "right" ? text.r :
                  d === "top" ? text.t : text.b;
               const sign = d === "right" || d === "bottom" ? 1 : -1;
               const dist = sl.layers.length ? sl.layers[0].from * ratio : 0;
               const first = sl.layers.length ? edges(d, sl.layers[0], null).inner : edge + sign * dist;
               i[key] = first;
               o[key] = first;
            }
         }

         if(!SIDES.some(d => drawn[d])) {
            continue;
         }

         const r = RADIUS * ratio;
         const corner = (a: Direction, b: Direction) => drawn[a] && drawn[b] ?
            Math.max(widths[a], widths[b]) : -1;
         const cs = [corner("top", "left"), corner("top", "right"), corner("bottom", "right"),
                     corner("bottom", "left")];

         bands.push({
            color, outer: o, inner: i,
            outerRadius: cs.map(w => w < 0 ? 0 : r + w / 2),
            innerRadius: cs.map(w => w < 0 ? 0 : Math.max(0, r - w / 2))
         });
      }

      // the outline of the ring: the outer edge of the outermost band of each side
      const outerEdge = (key: "l" | "t" | "r" | "b") => {
         const vals = bands.map(b => b.outer[key]);
         return key === "l" || key === "t" ? Math.min(...vals) : Math.max(...vals);
      };
      const hull = bands.length ? { l: outerEdge("l"), t: outerEdge("t"), r: outerEdge("r"),
                                    b: outerEdge("b") } : text;
      const rotation = flat ? 0 : region.angle * Math.PI / 180;
      const cos = Math.cos(rotation);
      const sin = Math.sin(rotation);
      const corners = [[hull.l, hull.t], [hull.r, hull.t], [hull.r, hull.b], [hull.l, hull.b]]
         .map(([x, y]) => [originX + x * cos - y * sin, originY + x * sin + y * cos]);

      return { originX, originY, rotation, bands, sides, corners };
   }

   function roundedPath(ctx: CanvasRenderingContext2D,
                        r: { l: number, t: number, r: number, b: number }, radius: number[]): void
   {
      const [tl, tr, br, bl] = radius;
      ctx.moveTo(r.l + tl, r.t);
      ctx.lineTo(r.r - tr, r.t);

      if(tr > 0) {
         ctx.arcTo(r.r, r.t, r.r, r.t + tr, tr);
      }

      ctx.lineTo(r.r, r.b - br);

      if(br > 0) {
         ctx.arcTo(r.r, r.b, r.r - br, r.b, br);
      }

      ctx.lineTo(r.l + bl, r.b);

      if(bl > 0) {
         ctx.arcTo(r.l, r.b, r.l, r.b - bl, bl);
      }

      ctx.lineTo(r.l, r.t + tl);

      if(tl > 0) {
         ctx.arcTo(r.l, r.t, r.l + tl, r.t, tl);
      }

      ctx.closePath();
   }

   /**
    * Draw a laid-out ring on the canvas, on top of what is there: nothing is cleared.
    */
   export function draw(ctx: CanvasRenderingContext2D, layout: Layout): void {
      ctx.save();
      ctx.setTransform(1, 0, 0, 1, 0, 0);
      ctx.translate(layout.originX, layout.originY);

      if(layout.rotation) {
         ctx.rotate(layout.rotation);
      }

      ctx.setLineDash?.([]);

      for(const band of layout.bands) {
         ctx.fillStyle = band.color;
         ctx.beginPath();
         roundedPath(ctx, band.outer, band.outerRadius);
         roundedPath(ctx, band.inner, band.innerRadius);
         ctx.fill("evenodd");
      }

      ctx.restore();
   }

   // ------------------------------------------------------------------------------------------
   // the labels the keyboard reaches

   /** A label the keyboard reaches. */
   export interface Label {
      region: ChartRegion;
      /** metaIdx + rowIdx + valIdx: the label across a refresh */
      key: string;
      /** the position along the axis, from the text box */
      pos: number;
      /** the row (x axis) or column (y axis) of the label; 0 is the one nearest the plot */
      line: number;
      /** the position among the reachable labels of the axis, from 0 */
      index: number;
   }

   export interface Grid {
      /** the labels by row (x axis) or column (y axis), each in visual order along the axis */
      lines: Label[][];
      /** every label, row by row, nearest the plot first */
      all: Label[];
   }

   /** The identity of a label that survives a refresh. */
   export function labelKey(region: ChartRegion): string {
      return (region.metaIdx || 0) + "/" + region.rowIdx + "/" + region.valIdx;
   }

   /**
    * Whether the keyboard can reach a label: it has a link, the tile draws it, and the server
    * gave the text box. The axis line and its resize edge are not labels (isAxisLine), and a label
    * with no drawn flag (lightweight charts, the top axis of a marimekko) is not reachable.
    */
   export function isReachable(region: ChartRegion, isAxisLine: (r: ChartRegion) => boolean):
      boolean
   {
      return !!region && !!region.hyperlinks && region.hyperlinks.length > 0 &&
         region.drawn === true && !!region.textBox && region.textBox.length >= 6 &&
         !isAxisLine(region);
   }

   /**
    * Arrange the reachable labels of an axis. Labels are ordered along the axis by text position
    * (rotated labels as well). The rows of a multi-field x axis (columns of a y axis) are the
    * labels of one field, ordered with the one nearest the plot first: for a bottom x axis the top
    * one, for a top x axis the bottom one, for a left y axis the right one, and for a right y axis
    * the left one.
    *
    * @param field the dimension of a label, "" when unknown
    * @param areaName bottom_x_axis, top_x_axis, left_y_axis or right_y_axis
    */
   export function arrange(regions: ChartRegion[], areaName: string,
                           field: (r: ChartRegion) => string): Grid
   {
      const horizontal = areaName === "bottom_x_axis" || areaName === "top_x_axis";
      const groups = new Map<string, { label: Label, cross: number }[]>();

      for(const region of regions) {
         const [sx, sy, ex, ey] = region.textBox;
         const pos = horizontal ? (sx + ex) / 2 : (sy + ey) / 2;
         const cross = horizontal ? (sy + ey) / 2 : (sx + ex) / 2;
         const name = field(region) || "";
         const list = groups.get(name) || [];
         list.push({ label: { region, key: labelKey(region), pos, line: 0, index: 0 }, cross });
         groups.set(name, list);
      }

      const lines = Array.from(groups.values()).map(list => ({
         labels: list.map(l => l.label).sort((a, b) => a.pos - b.pos),
         cross: list.reduce((sum, l) => sum + l.cross, 0) / list.length
      }));
      // nearest the plot first: a bottom x axis has the plot above it, a left y axis to its right
      const nearestFirstAscending = areaName === "bottom_x_axis" || areaName === "right_y_axis";
      lines.sort((a, b) => nearestFirstAscending ? a.cross - b.cross : b.cross - a.cross);
      const all: Label[] = [];

      lines.forEach((line, i) => line.labels.forEach(label => {
         label.line = i;
         label.index = all.length;
         all.push(label);
      }));

      return { lines: lines.map(l => l.labels), all };
   }

   export type Move = "next" | "previous" | "across-forward" | "across-back" | "first" | "last";

   /**
    * The label a key moves to, or null when there is none (no wrap). Along the axis moves within
    * the row or column; across it moves to the next row or column in the direction of the key and
    * keeps the nearest position along the axis (the first of two equally near).
    *
    * @param towardsFirstLine for the across moves: whether "forward" reaches the line that is
    *                         earlier in grid.lines (nearer the plot)
    */
   export function move(grid: Grid, current: Label, move: Move,
                        towardsFirstLine: boolean = false): Label
   {
      const line = grid.lines[current.line];
      const at = line.indexOf(current);

      switch(move) {
      case "next":
         return line[at + 1] || null;
      case "previous":
         return line[at - 1] || null;
      case "first":
         return line[0];
      case "last":
         return line[line.length - 1];
      default: {
         const forward = move === "across-forward";
         const step = forward === towardsFirstLine ? -1 : 1;
         const target = grid.lines[current.line + step];

         if(!target || target.length == 0) {
            return null;
         }

         return target.reduce((best, l) =>
            Math.abs(l.pos - current.pos) < Math.abs(best.pos - current.pos) ? l : best);
      }
      }
   }
}
