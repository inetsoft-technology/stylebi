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
 * Redmine 84689: the dark modern dropdown summary text must reach 4.5:1 on both header fills
 * (WCAG relative luminance).
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const read = (rel: string) => readFileSync(join(__dirname, "..", rel), "utf-8");

function lum(hex: string): number {
   const c = [1, 3, 5].map(i => parseInt(hex.substr(i, 2), 16) / 255)
      .map(v => v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4));
   return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
}

function ratio(a: string, b: string): number {
   const x = lum(a), y = lum(b);
   return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
}

describe("selection dropdown dark summary contrast (#84689)", () => {
   const scss = read("app/vsobjects/objects/selection/vs-selection.component.scss");
   const tokens = read("scss/_viz-tokens.scss");

   it("sets the dark .dd-trailing colour to a literal that clears 4.5:1 on surface and hover", () => {
      const dark = scss.slice(scss.search(/:host-context\(\.viz-dark\) \{\s*\.selection-list-header\.dd-field/));
      const m = dark.match(/\.dd-trailing\s*\{\s*color:\s*(#[0-9A-Fa-f]{6})/);
      expect(m).not.toBeNull();
      expect(ratio(m[1], "#252428")).toBeGreaterThanOrEqual(4.5);
      expect(ratio(m[1], "#26313A")).toBeGreaterThanOrEqual(4.5);
   });

   it("the fills used in the arithmetic are the dark tokens", () => {
      const all = tokens;
      expect(all).toContain("--inet-viz-surface-dark: #252428");
      expect(all).toContain("--inet-viz-hover-bg-dark: #26313A");
   });
});
