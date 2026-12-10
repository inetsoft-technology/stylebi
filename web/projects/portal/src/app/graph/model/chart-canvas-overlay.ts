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
 * Something an area keeps on top of its object canvas while the chart code clears and draws on the
 * canvas from several places (the keyboard focus ring of an axis label, Bug #83491). It is set
 * on a canvas only while the area has something to keep, so a canvas without one is drawn on
 * exactly as before.
 */
export interface CanvasOverlay {
   /** Draw the overlay only, on top of what is on the canvas, and nothing else. */
   paint(): void;

   /** Whether a selected region is left out of a direct draw of the selection. */
   suppresses(region: ChartRegion): boolean;
}

interface Entry {
   overlay: CanvasOverlay;
   // set when the canvas was cleared or drawn on and the overlay has not been painted since
   dirty: boolean;
}

const overlays = new WeakMap<object, Entry>();

export namespace CanvasOverlays {
   export function set(canvas: object, overlay: CanvasOverlay | null): void {
      if(!canvas) {
         return;
      }

      if(overlay) {
         const entry = overlays.get(canvas);

         if(entry) {
            entry.overlay = overlay;
         }
         else {
            overlays.set(canvas, { overlay, dirty: false });
         }
      }
      else {
         overlays.delete(canvas);
      }
   }

   export function get(canvas: object): CanvasOverlay | null {
      return canvas ? overlays.get(canvas)?.overlay || null : null;
   }

   /** Called by a path that cleared or drew on the canvas directly (not through its area). */
   export function drawn(canvas: object): void {
      const entry = canvas ? overlays.get(canvas) : null;

      if(!entry) {
         return;
      }

      entry.dirty = true;

      // after the direct draw that follows a clear in the same task, so the overlay is last
      queueMicrotask(() => {
         if(entry.dirty && overlays.get(canvas) === entry) {
            entry.dirty = false;
            entry.overlay.paint();
         }
      });
   }

   /** Called when the overlay was painted by the area itself: nothing is left to repaint. */
   export function painted(canvas: object): void {
      const entry = canvas ? overlays.get(canvas) : null;

      if(entry) {
         entry.dirty = false;
      }
   }
}
