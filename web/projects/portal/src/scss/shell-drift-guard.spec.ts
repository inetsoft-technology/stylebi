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
 * Bug #84908, drift guard: modern-look chrome must not grow a warm neutral again. In every rule whose
 * selector reaches the modern shell (body.viz-shell, .viz-shell, :host-context(.viz-shell)) a warm hex,
 * a warm rgb()/rgba() or a warm var() fallback fails the build. A warm neutral is one that leans toward
 * yellow (R >= G > B, R - B between 3 and 45) and is not near black; the orange accent and the cool
 * neutrals are not. _shell-dark.scss (the dark shell's light islands) is out of scope. Each allowed
 * entry below carries its one reason.
 */
import { readdirSync, readFileSync, statSync } from "fs";
import { dirname, join, relative } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const projects = join(__dirname, "..", "..", "..");

const sources = (dir: string): string[] => readdirSync(dir).flatMap(f => {
   const p = join(dir, f);
   return statSync(p).isDirectory() ? (f === "node_modules" ? [] : sources(p)) : p.endsWith(".scss") ? [p] : [];
});

type Rgb = [number, number, number];
export const isWarmNeutral = ([r, g, b]: Rgb): boolean =>
   r >= g && g > b && r - b >= 3 && r - b <= 45 && Math.max(r, g, b) >= 0x1a;

export const literalsOf = (text: string): { text: string, rgb: Rgb }[] => {
   const found: { text: string, rgb: Rgb }[] = [];

   for(const m of text.matchAll(/#([0-9a-f]{8}|[0-9a-f]{6}|[0-9a-f]{4}|[0-9a-f]{3})\b/gi)) {
      let h = m[1];
      if(h.length <= 4) {
         h = [...h].map(c => c + c).join("");
      }
      found.push({ text: m[0], rgb: [0, 2, 4].map(i => parseInt(h.slice(i, i + 2), 16)) as Rgb });
   }

   for(const m of text.matchAll(/rgba?\(\s*(\d+)[\s,]+(\d+)[\s,]+(\d+)/g)) {
      found.push({ text: m[0], rgb: [+m[1], +m[2], +m[3]] });
   }

   return found;
};

// [file, selector start, literal] -> reason. Nothing else may be warm in modern scope.
const ALLOWED: [string, RegExp, string, string][] = [
   ["_themeable.scss", /^:where\(:root:not\(\.custom-theme\)\) body\.viz-shell$/, "#FBE6CF",
      "account tint: an orange authoring-state tint, not a neutral"],
   ["_viz-tokens.scss", /^\.viz-shell,/, "#F7F3EA",
      "no-:has() fallback of the context background; the gate in _viz-tokens.scss flips it"],
   ["_viz-tokens.scss", /^\.viz-shell,/, "#C8C2B7",
      "no-:has() fallback of the pinned divider; the gate in _viz-tokens.scss flips it"],
   ["_viz-tokens.scss", /^\.viz-shell,/, "#F8E8CC", "warning fill: authoring-state family, stays warm"],
   ["_viz-tokens.scss", /^\.viz-shell-dark/, "#2E2A22", "dark shell value"],
   ["_viz-tokens.scss", /^\.viz-shell-dark/, "#3A3020", "dark shell filtered fill: authoring-state family"],
   ["_viz-tokens.scss", /^\.viz-shell-dark/, "#3A2E1A", "dark shell warning fill: authoring-state family"],
];

// the rule blocks whose selector reaches the modern shell, with the line they start on
const modernBlocks = (text: string): { selector: string, body: string, line: number }[] => {
   const blanked = text.replace(/\/\*[\s\S]*?\*\//g, m => m.replace(/[^\n]/g, " "));
   const blocks: { selector: string, body: string, line: number }[] = [];
   const re = /[^{};\n]*(?:host-context\(\s*\.viz-shell|\.viz-shell|body\.viz-shell)[^{};]*\{/g;

   for(let m = re.exec(blanked); m != null; m = re.exec(blanked)) {
      let depth = 1;
      let i = re.lastIndex;

      for(; depth > 0 && i < blanked.length; i++) {
         depth += blanked[i] === "{" ? 1 : blanked[i] === "}" ? -1 : 0;
      }

      blocks.push({
         selector: m[0].slice(0, -1).trim(), body: blanked.slice(re.lastIndex, i),
         line: blanked.slice(0, m.index).split("\n").length
      });
   }

   return blocks;
};

const violations = (): string[] => {
   const out: string[] = [];

   for(const file of sources(projects)) {
      const name = relative(projects, file).replace(/\\/g, "/");
      if(name.endsWith("_shell-dark.scss")) {
         continue;   // the dark shell's own values and light islands
      }

      for(const block of modernBlocks(readFileSync(file, "utf-8"))) {
         for(const lit of literalsOf(block.body).filter(l => isWarmNeutral(l.rgb))) {
            const allowed = ALLOWED.some(([f, sel, text]) =>
               name.endsWith(f) && sel.test(block.selector.replace(/\s+/g, " ")) && text.toLowerCase() === lit.text.toLowerCase());
            if(!allowed) {
               out.push(`${name}:${block.line} ${block.selector.slice(0, 60)} has warm ${lit.text}`);
            }
         }
      }
   }

   return out;
};

describe("modern scope has no warm neutral (#84908 drift guard)", () => {
   it("no warm hex, rgb()/rgba() or var() fallback in a modern-scope rule", () => {
      expect(violations()).toEqual([]);
   });

   it("the detector sees a warm hex, rgb() and a var() fallback, and ignores the cool and accent values", () => {
      const probe = ".x { a: #F8F7F4; b: #ece9e2; c: rgb(217, 213, 204); d: rgba(53,52,47,.5); e: var(--inet-border-color, #d9d4c8); }";
      expect(literalsOf(probe).filter(l => isWarmNeutral(l.rgb))).toHaveLength(5);
      expect(literalsOf(".x { a: #F3F5F8; b: #B4610F; c: #fff; d: #000; e: #D97A1A; }")
         .filter(l => isWarmNeutral(l.rgb))).toEqual([]);
      const found = modernBlocks("body.viz-shell .a {\n color: #F8F7F4;\n}\n:host-context(.viz-shell) .b { color: #ece9e2 }");
      expect(found.map(b => b.line)).toEqual([1, 4]);
   });

   it("the guard covers the shell sources, the gate and the component sheets", () => {
      const scanned = sources(projects).filter(f => modernBlocks(readFileSync(f, "utf-8")).length > 0)
         .map(f => relative(projects, f).replace(/\\/g, "/"));
      expect(scanned).toEqual(expect.arrayContaining([
         expect.stringContaining("_themeable.scss"), expect.stringContaining("_viz-tokens.scss"),
         expect.stringContaining("binding-editor.component.scss"), expect.stringContaining("composer-main.component.scss")]));
   });
});
