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
 * Bug #84908: contrast of the cool light-shell tokens, unrounded, against the issue's table. Values are the
 * token values the gate declares (checked in shell-palette-closure.spec.ts); the ratios must not drop.
 * Two shortfalls are kept on purpose (owner decision): placeholder/meta text-subtle on white (2.97:1, 2.99
 * today) and dashboard muted text on a selected row (4.33:1).
 */
const lum = (hex: string): number => {
   const c = [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255)
      .map(x => x <= 0.03928 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4));
   return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
};
const ratio = (a: string, b: string): number => {
   const [hi, lo] = [lum(a), lum(b)].sort((x, y) => y - x);
   return (hi + 0.05) / (lo + 0.05);
};

const WHITE = "#FFFFFF", CANVAS = "#F3F5F8", HOVER = "#E3E6EB", SELECTED = "#D6DAE0", ROW_SELECTED = "#E3E6EB", ROW_HOVER = "#EDEFF3";
const STRONG = "#1D1F23", TEXT = "#313439", MUTED = "#5A5E63", SUBTLE = "#92969C", ICON = "#65686E";
const EDGE = "#808489", HAIRLINE = "#E2E5EA", STRONG_LINE = "#D2D6DB";

// [name, foreground, background, issue's ratio, minimum]
const CASES: [string, string, string, number, number][] = [
   ["text strong on white", STRONG, WHITE, 16.50, 7],
   ["text strong on canvas", STRONG, CANVAS, 15.11, 7],
   ["text on white", TEXT, WHITE, 12.49, 7],
   ["text on canvas", TEXT, CANVAS, 11.44, 7],
   ["text muted on white", MUTED, WHITE, 6.53, 4.5],
   ["text muted on canvas", MUTED, CANVAS, 5.98, 4.5],
   ["text muted on hover", MUTED, HOVER, 5.22, 4.5],
   ["text muted on selected", MUTED, SELECTED, 4.65, 4.5],
   ["text on selected", TEXT, SELECTED, 8.90, 7],
   ["icon on white", ICON, WHITE, 5.59, 3],
   ["icon on hover", ICON, HOVER, 4.47, 3],
   ["icon on selected", ICON, SELECTED, 3.98, 3],
   // list and tree rows: the lighter selected fill and its hover (the list-row rule in _variables.scss)
   ["text muted on list row selected", MUTED, ROW_SELECTED, 5.22, 4.5],
   ["text on list row selected", TEXT, ROW_SELECTED, 9.99, 7],
   ["icon on list row selected", ICON, ROW_SELECTED, 4.47, 3],
   ["text muted on list row hover", MUTED, ROW_HOVER, 5.67, 4.5],
   ["control edge on white", EDGE, WHITE, 3.76, 3],
   ["control edge on canvas", EDGE, CANVAS, 3.45, 3],
   ["control edge on hover", EDGE, HOVER, 3.01, 3.00],
   // the hairline is decorative (not a control edge): the issue's approved weight, pinned so it is not lightened
   ["hairline on white", HAIRLINE, WHITE, 1.26, 1.2],
   ["hairline on canvas", HAIRLINE, CANVAS, 1.16, 1.1],
   ["strong line on white", STRONG_LINE, WHITE, 1.46, 1.4],
   // kept shortfall
   ["text subtle on white (kept shortfall)", SUBTLE, WHITE, 2.97, 2.97],
];

describe("cool light-shell contrast (#84908)", () => {
   it.each(CASES)("%s", (_name, fg, bg, issue, min) => {
      const r = ratio(fg, bg);
      expect(Math.abs(r - issue), `${fg} on ${bg} = ${r}`).toBeLessThan(0.01);
      expect(r).toBeGreaterThanOrEqual(min);
   });

   it("every control edge stays 3:1 or better on every shell surface it meets", () => {
      for(const bg of [WHITE, CANVAS, "#EDEFF3", HOVER]) {
         expect(ratio(EDGE, bg), bg).toBeGreaterThanOrEqual(3.0);
      }
   });
});
