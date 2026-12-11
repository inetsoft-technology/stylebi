/*!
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
 * The geometry of a selection container's children body, all in px.
 */
export interface SelectionContainerClipSpec {
   /** The body's outer width (border box). */
   bodyWidth: number;
   /** The body's outer height (border box). */
   bodyHeight: number;
   /** The container's Round Corner. */
   radius: number;
   /** Border widths actually drawn on the body. */
   borderTop: number;
   borderRight: number;
   borderBottom: number;
   borderLeft: number;
   /** True when the body starts at the container's top, so its top corners are rounded too. */
   roundTop: boolean;
   /** The width of the hover scrollbar that is drawn at the right edge of the scroll container. */
   scrollbarWidth: number;
}

/**
 * Builds the clip-path for the body's scroll container (.scrollbar-container): the body's padding
 * box with the container's corners (the inner radius, i.e. radius minus the border width), plus a
 * strip to the right of it so the hover scrollbar, drawn outside the body's right edge, is kept.
 *
 * The clip is on the scrolling element itself rather than its content, so it does not scroll away
 * with the content, and it clips the children (rows, first child's header) that would otherwise
 * cover the border's arcs. Returns null for a square container.
 */
export function selectionContainerClipPath(spec: SelectionContainerClipSpec): string {
   if(!spec || !(spec.radius > 0)) {
      return null;
   }

   const w = Math.max(0, spec.bodyWidth - spec.borderLeft - spec.borderRight);
   const h = Math.max(0, spec.bodyHeight - spec.borderTop - spec.borderBottom);
   const total = spec.bodyWidth + spec.scrollbarWidth;
   // like CSS border-radius, scale all radii down when adjacent ones would overlap on a side
   const scale = Math.min(1,
      spec.bodyWidth > 0 ? spec.bodyWidth / (2 * spec.radius) : 0,
      spec.bodyHeight > 0 ? spec.bodyHeight / ((spec.roundTop ? 2 : 1) * spec.radius) : 0);
   const r = spec.radius * scale;
   const inner = (side: number, vert: number) =>
      [Math.max(0, r - side), Math.max(0, r - vert)];
   const [tlx, tly] = spec.roundTop ? inner(spec.borderLeft, spec.borderTop) : [0, 0];
   const [trx, tr_y] = spec.roundTop ? inner(spec.borderRight, spec.borderTop) : [0, 0];
   const [blx, bly] = inner(spec.borderLeft, spec.borderBottom);
   const [brx, bry] = inner(spec.borderRight, spec.borderBottom);

   return `path('M ${tlx} 0 H ${w - trx} A ${trx} ${tr_y} 0 0 1 ${w} ${tr_y} ` +
      `V ${h - bry} A ${brx} ${bry} 0 0 1 ${w - brx} ${h} H ${blx} ` +
      `A ${blx} ${bly} 0 0 1 0 ${h - bly} V ${tly} A ${tlx} ${tly} 0 0 1 ${tlx} 0 Z ` +
      `M ${w} 0 H ${total} V ${h} H ${w} Z')`;
}
