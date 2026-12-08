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

import { TEXTURE_PATTERN_NAMES, TEXTURE_PATTERNS, TexturePatternTile } from "./texture-patterns";

/**
 * The preview strips of the Linear texture pop-up in a modern chart (Bug #83518): four 12 px
 * swatches per row, low to high, drawn by the same rule as the chart's legend swatch. Keep the
 * rule in step with GTexture.swatchOffsets and LinearTextureFrame.swatchLines (the drift test
 * compares them over one shared list of values).
 */

/** The side of a strip swatch, fixed (not author-settable like the legend's). */
export const STRIP_SWATCH_SIZE = 12;

/** The positions in the legend scale of the four swatches of a strip, low to high. */
export const STRIP_RATIOS: number[] = [0, 1 / 3, 2 / 3, 1];

/** The left edge of each swatch: 14.5 px pitch, rounded half up (the strip is 56 px wide). */
export const STRIP_X: number[] = STRIP_RATIOS.map((_, i) => Math.floor(i * 14.5 + 0.5));

export const STRIP_WIDTH = STRIP_X[STRIP_X.length - 1] + STRIP_SWATCH_SIZE;

/** The pattern numbers of the five Orientation tiles, low to high ink (see OrientationTextureFrame). */
export const ORIENTATION_TILES: number[] = [8, 6, 16, 11, 3];

export type LinearTextureRow = "leftTilt" | "rightTilt" | "grid" | "orientation";

/**
 * Half the width of the white band along the swatch outline that keeps the pattern clear of it:
 * min(2, 0.12 x side), as the server's band (GTexture) for a swatch of side 12.
 */
export const STRIP_BAND = Math.min(2, 0.12 * STRIP_SWATCH_SIZE);

/** The corner radius of a swatch: 0.3 x S. */
export const STRIP_RADIUS = 0.3 * STRIP_SWATCH_SIZE;

export interface StripSwatch {
   x: number;
   /** Offsets of the vertical lines from the inner edge of the outline at the left edge. */
   vertical: number[];
   /** Offsets of the horizontal lines from the inner edge of the outline at the bottom edge. */
   horizontal: number[];
   /** The Orientation tile, or null for a line style. */
   tile: TexturePatternTile | null;
   tileName: string | null;
   /** Where the Orientation tile is drawn, in the swatch: from its bottom-left, less the band. */
   tiles: { x: number, y: number }[];
}

/** The position of a value in the scale: NaN is 1, clamped to 0..1, as the server does. */
function ramp(r: number): number {
   return isNaN(r) ? 1 : Math.max(0, Math.min(1, r));
}

/** Lines per direction of a swatch: floor(3r + 1/2) + 1, so 1 to 4. */
export function swatchLineCount(r: number): number {
   return Math.floor(3 * ramp(r) + 0.5) + 1;
}

/**
 * The offsets d_i = round(i x S / (k + 1)) - 1 (half up) of the k lines of a swatch of side S,
 * from the inner edge of the outline; k is capped to floor((S - 2) / 2).
 */
export function swatchOffsets(size: number, lines: number): number[] {
   const k = Math.min(lines, Math.floor((size - 2) / 2));
   const offsets: number[] = [];

   for(let i = 1; i <= k; i++) {
      // floor(i x S / (k + 1) + 1/2) - 1, in integers
      offsets.push(Math.floor((2 * i * size + (k + 1)) / (2 * (k + 1))) - 1);
   }

   return offsets;
}

/** The index (0 to 4) of the Orientation tile: round(4r), half up. */
export function orientationIndex(r: number): number {
   return Math.floor(4 * ramp(r) + 0.5);
}

/** The name of the Orientation tile at the position r. */
export function orientationTileName(r: number): string {
   return TEXTURE_PATTERN_NAMES[ORIENTATION_TILES[orientationIndex(r)]];
}

/**
 * The tiles that reach a swatch, anchored at its bottom-left less the band, as a chart anchors
 * them (the swatch clips the ones that stick out).
 */
function tilePlacements(tile: TexturePatternTile): { x: number, y: number }[] {
   const placements: { x: number, y: number }[] = [];
   const span = STRIP_SWATCH_SIZE - STRIP_BAND;
   const cols = Math.ceil(span / tile.w);
   const rows = Math.ceil(span / tile.h);

   for(let r = 0; r < rows; r++) {
      for(let c = 0; c < cols; c++) {
         placements.push({
            x: STRIP_BAND + c * tile.w,
            y: STRIP_SWATCH_SIZE - STRIP_BAND - (r + 1) * tile.h
         });
      }
   }

   return placements;
}

/** The swatch of a row at the position r, with its left edge x. */
export function stripSwatch(row: LinearTextureRow, r: number, x: number = 0): StripSwatch {
   if(row === "orientation") {
      const pattern = ORIENTATION_TILES[orientationIndex(r)];
      return {
         x, vertical: [], horizontal: [],
         tile: TEXTURE_PATTERNS[pattern], tileName: TEXTURE_PATTERN_NAMES[pattern],
         tiles: tilePlacements(TEXTURE_PATTERNS[pattern])
      };
   }

   const offsets = swatchOffsets(STRIP_SWATCH_SIZE, swatchLineCount(r));

   return {
      x,
      // left tilt is horizontal lines, right tilt vertical, grid both
      vertical: row === "leftTilt" ? [] : offsets,
      horizontal: row === "rightTilt" ? [] : offsets,
      tile: null, tileName: null, tiles: []
   };
}

/** The four swatches of a row's strip, low to high. */
export function stripSwatches(row: LinearTextureRow): StripSwatch[] {
   return STRIP_RATIOS.map((r, i) => stripSwatch(row, r, STRIP_X[i]));
}
