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
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));

// Bug #83157: the chart axis sort pill and drill pill are drawn with one stroke weight, one ink and one
// divider color. jsdom cannot measure a stroke, so these read the component's source. Every expected
// value is the one the issue states (the criterion id is in the test name). The text is read without its
// comments, which may mention the old values.
const raw = readFileSync(
   join(__dirname, "../app/graph/objects/chart-axis-area.component.scss"), "utf-8");
const scss = raw.replace(/\r\n/g, "\n").replace(/\/\*[\s\S]*?\*\//g, "").replace(/^\s*\/\/.*$/gm, "");

// the rules that start a line with .axis__sort-icon--surface (the pill, then its chevrons and divider;
// not the shared color and face rule)
const SORT_PILL = /^\.axis__sort-icon--surface \{/m;

// the text of the block whose header starts at the first match of `header`, braces balanced; for a
// RegExp the bodies of every matching block, joined
function block(text: string, header: string | RegExp): string {
   if(typeof header !== "string") {
      let out = "";
      let rest = text;
      let m: RegExpExecArray | null;

      while((m = header.exec(rest)) !== null) {
         const body = block(rest.substring(m.index), m[0]);
         out += body + " ";
         rest = rest.substring(m.index + m[0].length + body.length);
      }

      return out;
   }

   const start = text.indexOf(header);

   if(start < 0) {
      return "";
   }

   const open = text.indexOf("{", start);
   let depth = 0;

   for(let i = open; i < text.length; i++) {
      if(text[i] === "{") {
         depth++;
      }
      else if(text[i] === "}" && --depth === 0) {
         return text.substring(open + 1, i);
      }
   }

   return "";
}

const squash = (s: string) => s.replace(/\s+/g, " ");

describe("chart axis pills: one stroke, one ink (Bug #83157)", () => {
   const hostVars = squash(block(scss, ":host {"));

   it("D2.1a declares the ink, divider, face and hover variables on :host", () => {
      expect(hostVars).toContain("--axis-ink: var(--inet-text-color, currentColor);");
      expect(hostVars).toContain(
         "--axis-icon-border: color-mix(in srgb, var(--axis-ink) 55%, transparent);");
      expect(hostVars).toContain("--axis-face: var(--inet-shell-surface-default);");
      expect(hostVars).toContain("--axis-hover-bg: var(--inet-viz-hover-bg-modern);");
   });

   it("D2.1b gives both pills one ink and one face, with no leftover surface background", () => {
      const shared = squash(block(scss, ".axis-drill-pill,\n.axis__sort-icon--surface {"));
      expect(shared).toContain("color: var(--axis-ink);");
      expect(shared).toContain("background: var(--axis-face);");
      expect(scss).not.toMatch(/background:\s*var\(--inet-shell-surface-default\)/);
   });

   it("1.T makes the sort chevron span inherit the pill's ink", () => {
      const surface = block(scss, SORT_PILL);
      const icon = squash(block(surface, ".floating-icon {"));
      expect(icon).toContain("color: inherit;");
      expect(icon).toContain("background: none;");
      expect(icon).toContain("display: block;");
   });

   it("D2.4 turns both pills dark on a dark-marked chart", () => {
      const dark = squash(block(scss, ":host-context(.viz-dark) {"));
      expect(dark).toContain("--axis-ink: var(--inet-viz-text-dark);");
      expect(dark).toContain("--axis-face: var(--inet-viz-surface-dark);");
      expect(dark).toContain("--axis-hover-bg: var(--inet-viz-hairline-dark);");
   });

   it("2.4 has no 1.5px stroke, no gradient and no centring translate", () => {
      expect(scss).not.toContain("1.5px");
      expect(scss).not.toContain("gradient");
      expect(scss).not.toContain("translate(-50%, -50%)");
      expect(scss).not.toMatch(/flex:\s*1 1 0/);
      expect(scss).not.toContain("space-around");
      expect(scss).not.toMatch(/translateY\(-?1px\)/);
   });

   it("2.4 keeps the shadow on the pills but draws none on the sort chevrons", () => {
      expect(scss.match(/box-shadow:\s*0 1px 2px rgba\(0, 0, 0, 0\.18\);/g)?.length).toBe(2);

      const surface = block(scss, SORT_PILL);
      expect(block(surface, ".floating-icon {")).not.toContain("box-shadow");
      expect(scss).not.toMatch(/\.floating-icon[^{]*::(before|after)[^{]*\{[^}]*box-shadow/);
   });

   it("2.4 draws the plus bars, minus bar and chevron strokes as 2px borders", () => {
      const btn = squash(block(scss, ".axis-drill-pill .axis-drill-pill__btn {"));
      expect(btn).toContain("border-top: 2px solid currentColor;");
      expect(btn).toContain("border-left: 2px solid currentColor;");

      const chevrons = squash(block(block(scss, SORT_PILL), ".floating-icon {"));
      expect(chevrons).toContain("border-left: 2px solid currentColor;");
      expect(chevrons).toContain("border-top: 2px solid currentColor;");
      expect(chevrons).toContain("border-right: 2px solid currentColor;");
      expect(chevrons).toContain("border-bottom: 2px solid currentColor;");
      expect(chevrons).toContain("transform: rotate(45deg);");
   });

   it("2.4 sizes the drill buttons 18px and 20px", () => {
      const btn = squash(block(scss, ".axis-drill-pill .axis-drill-pill__btn {"));
      expect(btn).toMatch(/&--plus \{ flex: 0 0 18px; \}/);
      expect(btn).toMatch(/&--minus \{ flex: 0 0 20px;/);
   });

   it("D2.2d offsets the x axis drill glyphs", () => {
      const horizontal = squash(
         block(scss, ".axis-drill-pill:not(.axis-drill-pill--vertical) .axis-drill-pill__btn {"));
      expect(horizontal).toContain("&--plus::before { left: 4px; top: 7px; }");
      expect(horizontal).toContain("&--plus::after { left: 8px; top: 3px; }");
      expect(horizontal).toContain("&--minus::before { left: 5px; top: 7px; }");
   });

   it("D2.3c offsets the x axis chevrons at top 6px and 4px, after the vertical ones", () => {
      const s = squash(scss);
      const up = s.indexOf(".axis__sort-icon--horizontal .floating-icon::before { left: 6px; top: 6px; }");
      const down = s.indexOf(".axis__sort-icon--horizontal .floating-icon::after { left: 25px; top: 4px; }");
      const verticalDown = s.indexOf("top: 23px;");
      const surface = s.indexOf(" .axis__sort-icon--surface { &::before");
      const dividerH = s.indexOf(".axis__sort-icon--horizontal::before");
      const hitH = s.indexOf(".axis__sort-icon--horizontal::after");

      expect(up).toBeGreaterThan(-1);
      expect(down).toBeGreaterThan(-1);
      expect(surface).toBeGreaterThan(-1);
      expect(verticalDown).toBeGreaterThan(surface);
      expect(dividerH).toBeGreaterThan(verticalDown);
      expect(hitH).toBeGreaterThan(verticalDown);
      expect(up).toBeGreaterThan(verticalDown);
      expect(down).toBeGreaterThan(verticalDown);
   });

   it("2.6 gives the sort pill and the drill buttons a larger click target", () => {
      const surface = squash(block(scss, SORT_PILL));
      expect(surface).toContain("&::after { content: \"\"; position: absolute; top: -1px; bottom: -1px; left: -1px; right: -7px; }");
      expect(squash(block(scss, ".axis-drill-pill__hit {"))).toContain("position: absolute;");
      expect(squash(block(scss, ".axis-drill-pill {"))).not.toContain("overflow");
   });

   it("12.T draws the hover tints only inside @media (hover: hover)", () => {
      const media = block(scss, "@media (hover: hover) {");
      expect(squash(media)).toContain(
         ".axis-drill-pill .axis-drill-pill__btn:hover:not(.axis-drill-pill__off) { background: var(--axis-hover-bg); }");
      expect(squash(media)).toContain(".axis__sort-icon--surface:hover { background: var(--axis-hover-bg); }");

      // no hover tint outside the media blocks
      const outside = scss.replace("@media (hover: hover) {" + media + "}", "")
         .replace(/@media \(forced-colors: active\) and \(hover: hover\) \{[\s\S]*$/m, "");
      expect(outside).not.toContain(":hover:not(.axis-drill-pill__off)");
      expect(outside).not.toContain(".axis__sort-icon--surface:hover");
   });

   it("7.T draws the hover in the forced colors", () => {
      const forced = squash(block(scss, "@media (forced-colors: active) and (hover: hover) {"));
      expect(forced).toContain(
         ".axis-drill-pill .axis-drill-pill__btn:hover:not(.axis-drill-pill__off) { background: Highlight;");
      expect(forced).toContain("border-color: HighlightText;");
      expect(forced).toContain(".axis__sort-icon--surface:hover { background: Highlight;");
      expect(forced).toContain(".floating-icon::before, .floating-icon::after { border-color: HighlightText; }");
   });
});
