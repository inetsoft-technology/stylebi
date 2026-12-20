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
 * The state chips, the state marker and the states popover on a dark-marked (.viz-dark) dashboard
 * (Feature #80673, PR19a, D5). Their glyphs are icon-font elements whose class declares
 * --inet-icon-color at (0,1,0), so a colour on the chip, the marker or the popover never reaches
 * them. On the dark mark's surface that ink measures 2.65-2.76:1. The glyphs take the dark mark's
 * body ink, as the floating strip's do, and the warning glyph keeps its red. The popover's buttons
 * take the same ink, a dark-mark hover fill and a focus ring. Each rule is gated on .viz-dark, so a
 * light-marked dashboard is unchanged in both shells.
 */
import { encapsulateStyle } from "@angular/compiler";
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const web = join(__dirname, "..", "..", "..", "..", "..", "..", "..");
const scssDir = join(web, "projects", "portal", "src", "scss");

// the component stylesheet compiled, without comments, by the sass command line in a node child
// process (sass's JS API refuses to compile in jsdom)
const compileScss = (scssPath: string): string => execFileSync(execPath, [
   join(web, "node_modules", "sass", "sass.js"),
   `--load-path=${web}`,
   `--load-path=${join(web, "node_modules")}`,
   "--no-source-map",
   "--quiet",
   scssPath,
], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");

interface Rule {
   selector: string;
   body: string;
}

// the innermost rules of flat CSS, as (selector, declarations) in source order, whitespace collapsed
const rulesOf = (css: string): Rule[] => [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map(m => ({
   selector: m[1].replace(/\s+/g, " ").trim(),
   body: m[2].replace(/\s+/g, " ").trim(),
}));

// a selector list split at its top-level commas
const alternatives = (selector: string): string[] => {
   const out: string[] = [];
   let depth = 0;
   let current = "";

   for(const ch of selector) {
      depth += ch == "(" ? 1 : ch == ")" ? -1 : 0;

      if(ch == "," && depth == 0) {
         out.push(current.trim());
         current = "";
      }
      else {
         current += ch;
      }
   }

   out.push(current.trim());
   return out;
};

// Selectors-4 specificity of one complex selector with no ids, :is() or :where(): :not() counts its
// argument, every other class, attribute and pseudo-class counts 1, every type selector counts 1
const specificity = (selector: string): [number, number, number] => {
   const flat = selector.replace(/:not\(/g, "(");
   const b = (flat.match(/\.[\w-]+|\[[^\]]+\]|:[\w-]+/g) || []).length;
   const c = (flat.replace(/\[[^\]]+\]/g, "").match(/(^|[\s>+~(])[a-z][\w-]*/gi) || []).length;
   return [0, b, c];
};

const weight = (s: [number, number, number]): number => s[1] * 100 + s[2];

// WCAG 2 contrast of two #rrggbb colours
const contrast = (a: string, b: string): number => {
   const lum = (hex: string) => {
      const [r, g, bl] = [1, 3, 5].map(i => parseInt(hex.substring(i, i + 2), 16) / 255)
         .map(v => v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4));
      return 0.2126 * r + 0.7152 * g + 0.0722 * bl;
   };
   const [hi, lo] = [lum(a), lum(b)].sort((x, y) => y - x);
   return (hi + 0.05) / (lo + 0.05);
};

const INK = "color: var(--inet-viz-text-dark);";
const CHIP = ":host-context(.viz-dark) .mini-toolbar-chip:not(.mini-toolbar-chip-warning) i";
const LEADING = ":host-context(.viz-dark) .mini-toolbar-leading " +
   ".mini-toolbar-leading-item:not(.mini-toolbar-leading-warning) i";
const STATES = ":host-context(.viz-dark) .mini-toolbar-states i, :host-context(.viz-dark) .mini-toolbar-states button";
const HOVER = ":host-context(.viz-dark) .mini-toolbar-states button:hover";
const HOVER_BODY = "background-color: var(--inet-viz-hover-bg-dark); color: var(--inet-viz-hover-text-dark);";
const FOCUS = ":host-context(.viz-dark) .mini-toolbar-states button:focus-visible";
const FOCUS_BODY = "box-shadow: inset 0 0 0 1px var(--inet-viz-active-border-dark), var(--inet-focus-ring); " +
   "outline: var(--inet-focus-ring-outline);";
const WARNING = ".mini-toolbar-chip.mini-toolbar-chip-warning i, " +
   ":host-context(.viz-dark) .mini-toolbar-chip.mini-toolbar-chip-warning i";
const WARNING_BODY = "color: var(--inet-color-danger, #dc3545);";

// one strip with every D5 element: the drill chip, the Date Comparison chip (warning and not), the
// labelled exit chip of an enlarged chart, a bare marker (warning and not) and the states popover
const STRIP = `<mini-toolbar _nghost-c1><div class="mini-toolbar mini-toolbar--has-leading" _ngcontent-c1>` +
   `<div class="mini-toolbar-leading" _ngcontent-c1>` +
   `<span class="mini-toolbar-chip" _ngcontent-c1 id="drill"><button class="btn btn-sm mini-toolbar-chip-body" ` +
   `_ngcontent-c1><i class="filter-active-icon icon-size-small" _ngcontent-c1></i>` +
   `<span class="mini-toolbar-chip-text" _ngcontent-c1>2</span></button></span>` +
   `<span class="mini-toolbar-chip mini-toolbar-chip-info" _ngcontent-c1 id="dc"><button ` +
   `class="btn btn-sm mini-toolbar-chip-body" _ngcontent-c1><i class="compare-icon icon-size-small" ` +
   `_ngcontent-c1></i></button></span>` +
   `<span class="mini-toolbar-chip mini-toolbar-chip-info mini-toolbar-chip-warning" _ngcontent-c1 id="warn">` +
   `<button class="btn btn-sm mini-toolbar-chip-body" _ngcontent-c1><i class="compare-icon icon-size-small" ` +
   `_ngcontent-c1></i></button></span>` +
   `<span class="mini-toolbar-chip mini-toolbar-chip-info" _ngcontent-c1 id="exit"><button ` +
   `class="btn btn-sm mini-toolbar-chip-body" _ngcontent-c1><i class="contract-icon icon-size-small" ` +
   `_ngcontent-c1></i></button></span>` +
   `<button class="btn icon-hover-bg btn-sm mini-toolbar-leading-item" _ngcontent-c1 id="marker">` +
   `<i class="filter-active-icon icon-size-small" _ngcontent-c1></i></button>` +
   `<button class="btn icon-hover-bg btn-sm mini-toolbar-leading-item mini-toolbar-leading-warning" ` +
   `_ngcontent-c1 id="marker-warn"><i class="compare-icon icon-size-small" _ngcontent-c1></i></button>` +
   `<div class="mini-toolbar-states" _ngcontent-c1><div class="mini-toolbar-state-row" _ngcontent-c1>` +
   `<span class="mini-toolbar-state-text" _ngcontent-c1>Region: East</span>` +
   `<button class="btn btn-sm mini-toolbar-state-clear" _ngcontent-c1 id="clear"><i ` +
   `class="close-thin-icon icon-size-small" _ngcontent-c1></i></button></div>` +
   `<button class="btn btn-sm mini-toolbar-state-clear-all" _ngcontent-c1 id="clear-all">Clear all</button>` +
   `</div></div></div></mini-toolbar>`;

describe("D5: state chip and popover glyphs on a dark-marked dashboard (PR19a)", () => {
   const scssPath = join(__dirname, "mini-toolbar.component.scss");
   let css: string;
   let rules: Rule[];
   let scoped: Rule[];

   beforeAll(() => {
      css = compileScss(scssPath);
      rules = rulesOf(css);
      scoped = rulesOf(encapsulateStyle(css, "c1"));
   }, 120000);

   // the encapsulated selector of the one rule whose source selector and body are given
   const encapsulated = (selector: string, body: string): string => {
      expect(rules.filter(r => r.selector === selector && r.body === body).map(r => r.body), selector)
         .toEqual([body]);
      // :host-context(.viz-dark) X becomes .viz-dark[_nghost-c1] X', .viz-dark [_nghost-c1] X'
      const plain = (s: string) => s.replace(/\[_ng(host|content)-c1\]/g, "").replace(/\s+/g, " ").trim();
      const want = alternatives(selector).flatMap(a => {
         const rest = a.replace(":host-context(.viz-dark) ", "");
         return [`.viz-dark ${rest}`, `.viz-dark ${rest}`];
      }).sort();
      const hits = scoped.filter(r => r.body === body &&
         JSON.stringify(alternatives(r.selector).map(plain).sort()) === JSON.stringify(want));
      expect(hits.length, `the encapsulated ${selector}`).toBe(1);
      expect(alternatives(hits[0].selector).filter(s => s.startsWith(".viz-dark[_nghost-c1] ")).length)
         .toBe(alternatives(selector).length);
      return hits[0].selector;
   };

   it("gives the chip, marker and popover glyphs the dark mark's ink, and the popover's buttons too", () => {
      expect(rules.filter(r => r.selector === CHIP).map(r => r.body), "chip glyph").toEqual([INK]);
      expect(rules.filter(r => r.selector === LEADING).map(r => r.body), "marker glyph").toEqual([INK]);
      expect(rules.filter(r => r.selector === STATES).map(r => r.body), "popover glyphs and buttons").toEqual([INK]);
   });

   it("pins a dark-mark hover fill and a focus ring on the popover's buttons", () => {
      expect(rules.filter(r => r.selector === HOVER).map(r => r.body), "hover").toEqual([HOVER_BODY]);
      expect(rules.filter(r => r.selector === FOCUS).map(r => r.body), "focus").toEqual([FOCUS_BODY]);
   });

   it("keeps the warning chip's red glyph rule as it was", () => {
      expect(rules.filter(r => r.selector === WARNING).map(r => r.body)).toEqual([WARNING_BODY]);
   });

   it("outranks the glyph classes, Bootstrap's .btn states and the popover's transparent buttons", () => {
      // the glyph class sets color: var(--inet-icon-color) at (0,1,0); .btn:hover and .btn:focus-visible
      // at (0,2,0); the popover's clear buttons draw background: transparent at (0,4,0) once encapsulated
      const clearAll = scoped.filter(r => r.body.includes("background: transparent") &&
         r.selector.includes(".mini-toolbar-state-clear-all"));
      expect(clearAll.length, "the Clear all rule").toBe(1);
      const clearAllWeight = Math.max(...alternatives(clearAll[0].selector).map(s => weight(specificity(s))));
      expect(clearAllWeight).toBe(400);

      for(const [selector, body, floor] of [
         [CHIP, INK, 401], [LEADING, INK, 401], [STATES, INK, 401],
         [HOVER, HOVER_BODY, clearAllWeight + 1], [FOCUS, FOCUS_BODY, clearAllWeight + 1],
      ] as [string, string, number][])
      {
         for(const alt of alternatives(encapsulated(selector, body))) {
            const w = weight(specificity(alt));
            expect(w, `${alt} ${specificity(alt)}`).toBeGreaterThanOrEqual(floor);
            expect(w, `${alt} over the glyph class and .btn:hover`).toBeGreaterThan(200);
         }
      }
   });

   it("reaches every D5 glyph on a dark-marked dashboard, and none on a light-marked one", () => {
      const chip = encapsulated(CHIP, INK);
      const leading = encapsulated(LEADING, INK);
      const states = encapsulated(STATES, INK);
      const hover = encapsulated(HOVER, HOVER_BODY).replace(/:hover/g, "");
      const focus = encapsulated(FOCUS, FOCUS_BODY).replace(/:focus-visible/g, "");
      const warning = scoped.filter(r => r.body === WARNING_BODY);
      expect(warning.length, "the encapsulated warning rule").toBe(1);

      for(const marked of [true, false]) {
         const wrapper = document.createElement("div");
         wrapper.className = marked ? "vs-object viz-modern viz-dark" : "vs-object viz-modern";
         wrapper.innerHTML = STRIP;
         document.body.appendChild(wrapper);
         const q = (s: string) => wrapper.querySelector(s);
         const what = marked ? "dark-marked" : "light-marked";

         try {
            // the drill chip's funnel, the Date Comparison chip and the enlarged chart's exit chip
            expect(q("#drill i").matches(chip), `${what}: drill chip funnel`).toBe(marked);
            expect(q("#dc i").matches(chip), `${what}: Date Comparison chip`).toBe(marked);
            expect(q("#exit i").matches(chip), `${what}: exit chip contract-icon`).toBe(marked);
            // the bare marker; its warning twin keeps the exclusion
            expect(q("#marker i").matches(leading), `${what}: marker glyph`).toBe(marked);
            expect(q("#marker-warn i").matches(leading), `${what}: warning marker glyph`).toBe(false);
            // the popover's close glyph, the per-state clear and Clear all
            expect(q("#clear i").matches(states), `${what}: popover close glyph`).toBe(marked);
            expect(q("#clear").matches(states), `${what}: per-state clear`).toBe(marked);
            expect(q("#clear-all").matches(states), `${what}: Clear all`).toBe(marked);
            expect(q("#clear-all").matches(hover), `${what}: Clear all hover`).toBe(marked);
            expect(q("#clear-all").matches(focus), `${what}: Clear all focus`).toBe(marked);

            // the warning chip's glyph: only the red rule reaches it, so it stays red
            const warn = q("#warn i");
            expect(warn.matches(warning[0].selector), `${what}: warning glyph keeps the red rule`).toBe(true);

            for(const s of [chip, leading, states, hover, focus]) {
               expect(warn.matches(s), `${what}: no D5 rule reaches the warning glyph`).toBe(false);
            }
         }
         finally {
            wrapper.remove();
         }
      }
   });

   it("draws the ink at 4.5:1 or better at rest and hover, and the ring at 3:1", () => {
      const tokens = readFileSync(join(scssDir, "_viz-tokens.scss"), "utf-8");
      const variables = readFileSync(join(scssDir, "_variables.scss"), "utf-8");
      const shellDark = readFileSync(join(scssDir, "_shell-dark.scss"), "utf-8");
      const token = (name: string): string => {
         const m = tokens.match(new RegExp(`--inet-viz-${name}-dark:\\s*(#[0-9a-fA-F]{6});`));
         expect(m, name).not.toBeNull();
         return m[1];
      };
      const surface = token("surface");
      const ink = token("text");
      const hoverBg = token("hover-bg");
      const hoverInk = token("hover-text");
      expect(tokens).toMatch(/--inet-viz-active-border-dark:\s*var\(--inet-primary-color-dark\);/);

      // the ring's primary-dark: the shell's ($shell-primary-hover via $inet-orange-dark) and the
      // classic palette's, in both shells
      expect(variables).toMatch(/--inet-primary-color-dark: #\{\$primary-dark\};/);
      expect(variables).toMatch(/\$primary-dark: \$inet-orange-dark;/);
      expect(variables).toMatch(/\$inet-orange-dark: \$shell-primary-hover;/);
      const shellPrimaryDark = variables.match(/\$shell-primary-hover: (#[0-9A-Fa-f]{6});/)[1];
      const classicPrimaryDark = variables.match(/--inet-primary-color-dark: (#[0-9a-fA-F]{6});/)[1];
      expect(shellDark).toContain(`--inet-primary-color-dark: ${classicPrimaryDark};`);

      expect(contrast(ink, surface), "glyph and text at rest").toBeGreaterThanOrEqual(9);
      expect(contrast(hoverInk, hoverBg), "Clear all hover text").toBeGreaterThanOrEqual(4.5);
      expect(contrast(ink, hoverBg), "a glyph on the hover fill").toBeGreaterThanOrEqual(4.5);

      for(const ring of [shellPrimaryDark, classicPrimaryDark]) {
         expect(contrast(ring, surface), `ring ${ring} at rest`).toBeGreaterThanOrEqual(3);
         expect(contrast(ring, hoverBg), `ring ${ring} on the hover fill`).toBeGreaterThanOrEqual(3);
      }
   });
});

// #84703: an enlarged selection list's or tree's strip is drawn like the anchored one, with no
// surface of its own over the card, in light and dark
describe("#84703: the enlarged selection strip has no box of its own", () => {
   let rules: Rule[];

   beforeAll(() => {
      rules = rulesOf(compileScss(join(__dirname, "mini-toolbar.component.scss")));
   }, 120000);

   const bodyOf = (selector: RegExp) => rules.filter(r => selector.test(r.selector)).map(r => r.body);

   it("takes the tone rules, which draw no fill, border or radius", () => {
      const containers = bodyOf(/^:host\(\[data-tone\]\) \.mini-toolbar:is\(\.mini-toolbar--anchored, \.mini-toolbar--float-strip\) \.mini-toolbar-container$/);

      expect(containers).toContain("background-color: transparent; border: none; border-radius: 0; overflow: visible;");
      expect(bodyOf(/^:host\(\[data-tone=light\]\) :is\(\.mini-toolbar--anchored, \.mini-toolbar--float-strip\)/).length)
         .toBe(1);
      expect(bodyOf(/^:host\(\[data-tone=dark\]\) :is\(\.mini-toolbar--anchored, \.mini-toolbar--float-strip\)/).length)
         .toBe(1);
   });

   it("gives its kebab the anchored kebab's 22px box, for a fine pointer under modern", () => {
      const kebab = rules.filter(r => r.selector === ":host-context(.viz-modern) .mini-toolbar--float-strip .mini-toolbar-container .mini-toolbar-kebab");

      expect(kebab.length).toBe(1);
      expect(kebab[0].body).toMatch(/width: 22px;.*height: 22px;.*margin: 0 5px 0 0;/);
   });

   it("is left out of the floating strip's dark surface, which would put the box back", () => {
      const surface = rules.filter(r => r.body.includes("background-color: var(--inet-viz-surface-dark)") &&
         r.selector.includes(".mini-toolbar--corner"));

      expect(surface.length).toBe(1);
      expect(surface[0].selector).toContain(":not(.mini-toolbar--anchored):not(.mini-toolbar--float-strip)");
   });
});
