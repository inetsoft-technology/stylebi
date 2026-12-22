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

/** Strips comments so braces or selectors inside them cannot confuse the parse. */
function stripComments(css: string): string {
   return css.replace(/\/\*[\s\S]*?\*\//g, "").replace(/^\s*\/\/.*$/gm, "");
}

/** Returns the body of the first block whose selector (text before "{") equals `selector`. */
function blockBody(css: string, selector: string): string | null {
   const re = /([^{};]+)\{/g;
   let m: RegExpExecArray;

   while((m = re.exec(css)) !== null) {
      if(m[1].trim().replace(/\s+/g, " ") !== selector) {
         continue;
      }

      let depth = 1;
      let i = re.lastIndex;

      while(i < css.length && depth > 0) {
         depth += css[i] === "{" ? 1 : css[i] === "}" ? -1 : 0;
         i++;
      }

      return css.slice(re.lastIndex, i - 1);
   }

   return null;
}

/**
 * Colour set directly by the rule at `path` (nested selectors, outermost first): a hex, or a
 * var(--token) resolved against _viz-tokens.scss (Bug #84906 moved the literal into a token).
 */
function literalColor(css: string, path: string[]): string | null {
   let body = stripComments(css);

   for(const sel of path) {
      body = body == null ? null : blockBody(body, sel);
   }

   if(body == null) {
      return null;
   }

   // drop nested blocks so only this rule's own declarations are searched
   let own = "";
   let depth = 0;

   for(const ch of body) {
      depth += ch === "{" ? 1 : ch === "}" ? -1 : 0;
      own += depth === 0 && ch !== "}" ? ch : "";
   }

   const m = own.match(/(?:^|[;\s])color:\s*(#[0-9A-Fa-f]{6}|var\(--[\w-]+\))\s*;?/);

   if(!m) {
      return null;
   }

   if(!m[1].startsWith("var(")) {
      return m[1];
   }

   const name = m[1].slice(4, -1);
   const decl = read("scss/_viz-tokens.scss").match(new RegExp(`${name}:\\s*(#[0-9A-Fa-f]{6})\\s*;`));
   return decl ? decl[1] : null;
}

describe("selection dropdown dark summary contrast (#84689)", () => {
   const scss = read("app/vsobjects/objects/selection/vs-selection.component.scss");
   const tokens = read("scss/_viz-tokens.scss");
   const dark = ":host-context(.viz-dark)";

   const expectClears = (color: string | null) => {
      expect(color).not.toBeNull();
      expect(ratio(color, "#252428")).toBeGreaterThanOrEqual(4.5);
      expect(ratio(color, "#26313A")).toBeGreaterThanOrEqual(4.5);
   };

   it("sets the dark .dd-trailing colour to a literal that clears 4.5:1 on surface and hover", () => {
      expectClears(literalColor(scss, [dark, ".selection-list-header.dd-field", ".dd-trailing"]));
   });

   it("sets the dark open-list summary colour to a literal that clears 4.5:1", () => {
      expectClears(literalColor(scss,
         [dark, ".selection-list-header.open-summary-on .open-summary"]));
   });

   it("the fills used in the arithmetic are the dark tokens", () => {
      const all = tokens;
      expect(all).toContain("--inet-viz-surface-dark: #252428");
      expect(all).toContain("--inet-viz-hover-bg-dark: #26313A");
   });
});
