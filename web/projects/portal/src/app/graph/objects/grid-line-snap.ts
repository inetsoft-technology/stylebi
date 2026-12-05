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

/** The grid and zero lines the server snapped to CSS pixels and marked for the browser. */
export const GRID_LINE_SELECTOR = ".inetsoft-grid line";

/** A line's coordinates as the server wrote them. */
export interface LineCoords {
   x1: number;
   y1: number;
   x2: number;
   y2: number;
}

/**
 * Put both stroke edges of each marked horizontal or vertical line on device pixel boundaries,
 * which the server, snapping in CSS pixels, can't do at a fractional pixel ratio.
 * Always starts from the server coordinates, so a re-snap doesn't drift.
 * @param root the element holding the inline SVG.
 * @param dpr the device pixel ratio.
 * @param origin the server coordinates of the lines seen so far.
 * @return the number of lines snapped.
 */
export function snapGridLines(root: ParentNode, dpr: number,
                              origin: WeakMap<Element, LineCoords>): number
{
   const lines = Array.from(root.querySelectorAll<SVGLineElement>(GRID_LINE_SELECTOR));
   const moves: { line: Element, attrs: [string, string], value: number }[] = [];

   // read every position first, so the writes below don't force a layout per line
   for(const line of lines) {
      const from = serverCoords(line, origin);
      const m = typeof line.getScreenCTM === "function" ? line.getScreenCTM() : null;

      if(!from || !m || m.b !== 0 || m.c !== 0) {
         continue;
      }

      const width = strokeWidth(line);

      if(from.y1 === from.y2 && m.d !== 0) {
         moves.push({ line, attrs: ["y1", "y2"], value: snapAxis(from.y1, m.f, m.d, width, dpr) });
      }
      else if(from.x1 === from.x2 && m.a !== 0) {
         moves.push({ line, attrs: ["x1", "x2"], value: snapAxis(from.x1, m.e, m.a, width, dpr) });
      }
   }

   for(const move of moves) {
      for(const attr of move.attrs) {
         move.line.setAttribute(attr, String(move.value));
      }
   }

   return moves.length;
}

/**
 * The user coordinate that puts both stroke edges on device pixel boundaries.
 * @param v the line's user coordinate across its length.
 * @param offset the screen transform's translation on that axis.
 * @param scale the screen transform's scale on that axis, negative when flipped.
 * @param width the stroke width in user units.
 * @param dpr the device pixel ratio.
 */
function snapAxis(v: number, offset: number, scale: number, width: number, dpr: number): number {
   const centre = (offset + scale * v) * dpr;
   const w = width * Math.abs(scale) * dpr;
   const target = Math.floor(centre - w / 2 + 0.5) + w / 2;

   // the sign of scale undoes a flip
   return v + (target - centre) / (dpr * scale);
}

// the line's server coordinates, kept the first time it is seen
function serverCoords(line: Element, origin: WeakMap<Element, LineCoords>): LineCoords | null {
   let coords = origin.get(line);

   if(!coords) {
      const read = (name: string) => parseFloat(line.getAttribute(name) ?? "0");
      coords = { x1: read("x1"), y1: read("y1"), x2: read("x2"), y2: read("y2") };

      if(![coords.x1, coords.y1, coords.x2, coords.y2].every(isFinite)) {
         return null;
      }

      origin.set(line, coords);
   }

   return coords;
}

// the stroke width in user units, 1 when it can't be read
function strokeWidth(line: Element): number {
   const width = parseFloat(getComputedStyle(line).strokeWidth);
   return width > 0 ? width : 1;
}
