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
 * The composer's snap-grid dots. The colour comes from two CSS tokens (set in
 * _composer-overlay.scss) and the pane's guide line colour, so the grid follows the
 * dashboard background. Without the tokens (a custom-theme page) it stays #999.
 */
export const SNAP_GRID_FALLBACK = "#999";

const LIGHT_TOKEN = "--inet-composer-snap-grid-light";
const DARK_TOKEN = "--inet-composer-snap-grid-dark";

export interface SnapGridColors {
   light: string;
   dark: string;
}

export function readSnapGridColors(el: Element | null | undefined): SnapGridColors {
   if(!(el instanceof Element)) {
      return {light: SNAP_GRID_FALLBACK, dark: SNAP_GRID_FALLBACK};
   }

   const style = getComputedStyle(el);
   const read = (name: string) => style.getPropertyValue(name).trim() || SNAP_GRID_FALLBACK;
   return {light: read(LIGHT_TOKEN), dark: read(DARK_TOKEN)};
}

/**
 * Reads the dot tokens once, from the pane, after it exists. A missing or non-Element
 * pane is not cached, so the next call reads again.
 */
export class SnapGridColorCache {
   private colors: SnapGridColors | null = null;

   get(el: Element | null | undefined): SnapGridColors {
      if(this.colors == null) {
         if(!(el instanceof Element)) {
            return readSnapGridColors(null);
         }

         this.colors = readSnapGridColors(el);
      }

      return this.colors;
   }
}

// GuiTool.getContrastColor returns #ffffff, a light guide line, on a dark background.
export function isDarkGuideLine(guideLineColor: string): boolean {
   return guideLineColor === "#ffffff";
}

export function snapGridDotColor(colors: SnapGridColors, guideLineColor: string): string {
   return isDarkGuideLine(guideLineColor) ? colors.dark : colors.light;
}

export function snapGridBackgroundImage(snapGrid: number, dotColor: string): string {
   return "url" + "(data:image/svg+xml;charset=UTF-8,%3Csvg%20xmlns%3D%22http%3A%2F%2Fwww.w3.org%2F2000%2Fsvg%22%20width%3D%22"
      + snapGrid + "%22%20height%3D%22" + snapGrid + "%22%3E%3Ccircle%20cx%3D%220.5%22%20cy%3D%220.5%22%20r%3D%220.5%22%20stroke-width%3D%220%22%20fill%3D%22"
      + encodeURIComponent(dotColor) + "%22%2F%3E%3C%2Fsvg%3E)";
}
