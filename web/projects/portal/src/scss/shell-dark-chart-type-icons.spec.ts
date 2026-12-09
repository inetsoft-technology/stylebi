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
 * Guards the dark chart-type icon set (Feature #80673, shell dark phase 2, PR14). Each light picker
 * icon `assets/<stem>.svg` (named by a light rule of chart-style-pane.component.scss) has a dark twin
 * `assets/shell-dark/chart-type/<stem>-dark.svg`. The basename must differ from the light one: Angular
 * emits component-style url() resources unhashed as `media/[name]`, so two `auto.svg` files collide.
 *
 * Recipe. A dark icon is its light icon through this neutral map, and nothing else (series colours
 * keep their bytes; every match is case-insensitive and asserts its exact count):
 *   - the frame `stroke="#F0F0F0"` -> `stroke="#49454F"` ($dark-border-default), once per file;
 *   - auto.svg's wand `fill="#646464"` -> `fill="#ADA8B4"` ($dark-text-muted), 4 times;
 *   - the grey neutrals `fill="#C8C8C8"` -> `fill="#5E5A66"` ($dark-border-strong): radar 3,
 *     filled_radar 3, circle_packing 1, icicle 1, mekko 1, every other file 0;
 *   - circle-network.svg: the white disc over the green ring becomes a real hole, one even-odd path
 *     `<path fill="#62A640" fill-rule="evenodd" d="<ring> <disc>"/>`;
 *   - treemap.svg: the 1px white gap in the blue tile becomes a real gap, the tile split into
 *     height 14 at y 8.5 and height 8 at y 23.5, and the white rect removed.
 * The Inkscape `<sodipodi:namedview …>` block (which may span lines) draws nothing and is copied as is.
 *
 * When a light icon changes or a chart type is added, regenerate its dark twin from this spec: the
 * twin is exactly `derive(stem, light)` below, written unchanged (it keeps the light file's line
 * endings) to assets/shell-dark/chart-type/<stem>-dark.svg. `must` and `derive` import nothing, so
 * they run as a plain node script once the type annotations are dropped. A new chart type also needs
 * its class in PINNED, its entry in chart-style-pane.component.scss's $chart-type-icons map, and the
 * counts of 40 raised. If the map itself must change, change `derive` and the list above together.
 */
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { existsSync, readdirSync, readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const assets = join(src, "assets");
const darkDir = join(assets, "shell-dark", "chart-type");
const read = (...p: string[]) => readFileSync(join(...p), "utf-8");

const REGEN = "regenerate it as derive(<stem>, light) from this spec, written to assets/shell-dark/chart-type/<stem>-dark.svg (see the header)";

// the 40 (class, stem) pairs, read from the light rules only: the dark rules' `#{$class}` is not [\w-]+
const paneScss = read(src, "app", "binding", "widget", "chart-style-pane.component.scss");
const pairs = [...paneScss.matchAll(
   /\.chart-style-img-([\w-]+)\s*\{\s*background-image:\s*url\('\.\.\/\.\.\/\.\.\/assets\/([^']+)\.svg'\)/g)]
   .map(m => ({ cls: m[1], stem: m[2] }));
const stems = pairs.map(p => p.stem);

// the 40 light (class, stem) pairs, pinned in the light rules' order (chart-style-pane.component.scss)
const PINNED: [string, string][] = [
   ["auto", "auto"], ["bar", "bar"], ["3dbar", "3d_bar"], ["line", "line"], ["area", "area"],
   ["point", "point"], ["pie", "pie"], ["donut", "donut"], ["sunburst", "sunburst"],
   ["treemap", "treemap"], ["circle-pack", "circle_packing"], ["icicle", "icicle"], ["3dpie", "3d_pie"],
   ["radar", "radar"], ["filledRadar", "filled_radar"], ["stock", "stock"], ["candle", "candle"],
   ["boxplot", "boxplot"], ["mekko", "mekko"], ["tree", "tree"], ["network", "network"],
   ["circle-network", "circle-network"], ["gantt", "gantt"], ["funnel", "funnel"],
   ["waterfall", "waterfall"], ["pareto", "pareto"], ["map", "map"], ["stackBar", "stack_bar"],
   ["stack3DBar", "stack_3d_bar"], ["stackLine", "stack_line"], ["stackArea", "stack_area"],
   ["stackPoint", "stack_point"], ["step", "step"], ["stack-step", "stack-step"], ["jump", "jump"],
   ["step-area", "step-area"], ["stack-step-area", "stack-step-area"], ["interval", "interval"],
   ["scatter-contour", "scatter-contour"], ["map-contour", "map-contour"],
];

// the component scss compiled, without comments. Compiled by the sass command line in a node child
// process (sass's JS API refuses to compile in jsdom), once, from the describe's beforeAll.
const compiledPane = (): string => {
   const web = join(src, "..", "..", "..");
   return execFileSync(execPath, [
      join(web, "node_modules", "sass", "sass.js"),
      `--load-path=${web}`,
      `--load-path=${join(web, "node_modules")}`,
      "--no-source-map",
      "--quiet",
      join(src, "app", "binding", "widget", "chart-style-pane.component.scss"),
   ], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");
};

const FRAME = ["#F0F0F0", "#49454F"];   // $dark-border-default
const GLYPH = ["#646464", "#ADA8B4"];   // $dark-text-muted
const NEUTRAL = ["#C8C8C8", "#5E5A66"]; // $dark-border-strong
const C8: { [stem: string]: number } =
   { radar: 3, filled_radar: 3, circle_packing: 1, icicle: 1, mekko: 1 };

const NAMEDVIEW = /<sodipodi:namedview[\s\S]*?>/g;
const stripNamedview = (s: string) => s.replace(NAMEDVIEW, "");
const norm = (s: string) => s.replace(/\r\n/g, "\n");
const darkFile = (stem: string) => join(darkDir, `${stem}-dark.svg`);

// replace every match of `re` (global) by `rep`, asserting exactly `n` matches
function must(s: string, re: RegExp, rep: string, n: number, label: string): string {
   const hits = (s.match(re) || []).length;

   if(hits !== n) {
      throw new Error(`${label}: expected ${n} match(es), got ${hits}`);
   }

   return s.replace(re, rep);
}

// the neutral map, light -> dark
function derive(stem: string, light: string): string {
   const eol = /\r\n/.test(light) ? "\r\n" : "\n";
   let d = must(light, /stroke="#F0F0F0"/gi, `stroke="${FRAME[1]}"`, 1, `${stem} frame`);

   if(stem === "auto") {
      d = must(d, /fill="#646464"/gi, `fill="${GLYPH[1]}"`, 4, `${stem} wand`);
   }

   d = must(d, /fill="#C8C8C8"/gi, `fill="${NEUTRAL[1]}"`, C8[stem] || 0, `${stem} neutral`);

   if(stem === "circle-network") {
      const ring = /<path fill="#62A640" d="([^"]+)"\/>\s*<path fill="#FFFFFF" d="([^"]+)"\/>/g;
      d = must(d, ring, `<path fill="#62A640" fill-rule="evenodd" d="$1 $2"/>`, 1, `${stem} ring`);
   }

   if(stem === "treemap") {
      d = must(d, /<rect x="17.5" y="8.5" fill="#518DB9" width="8" height="23"\/>/g,
         `<rect x="17.5" y="8.5" fill="#518DB9" width="8" height="14"/>${eol}\t` +
         `<rect x="17.5" y="23.5" fill="#518DB9" width="8" height="8"/>`, 1, `${stem} tile`);
      d = must(d, /\s*<rect x="17.5" y="22.5" fill="#FFFFFF" width="8" height="1"\/>/g, "", 1,
         `${stem} gap`);
   }

   return d;
}

// the #rrggbb colours drawn (outside the namedview), upper-cased
const colours = (s: string) =>
   (stripNamedview(s).match(/#[0-9a-f]{6}\b/gi) || []).map(c => c.toUpperCase());

// WCAG 2.x contrast ratio
function luminance(hex: string): number {
   const [r, g, b] = [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255)
      .map(c => c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
   return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

function ratio(a: string, b: string): number {
   const [l1, l2] = [luminance(a), luminance(b)].sort((x, y) => y - x);
   return (l1 + 0.05) / (l2 + 0.05);
}

// exactly 40 distinct light rules
function expectFortyLightRules(): void {
   expect(pairs.length, "light chart-style-img rules (adding a chart type: see the header)").toBe(40);
   expect(new Set(stems).size, "distinct light stems").toBe(40);
}

// within ±0.01 of the planned ratio
function expectRatio(actual: number, planned: number, label: string): void {
   expect(Math.abs(actual - planned), `${label}: ${actual.toFixed(3)} vs ${planned}`).toBeLessThanOrEqual(0.01);
}

describe("dark chart-type icons (PR14)", () => {
   it("has a dark twin for each of the 40 light icons", () => {
      expectFortyLightRules();
      expect(existsSync(darkDir), `${darkDir} is missing: ${REGEN}`).toBe(true);

      for(const stem of stems) {
         expect(existsSync(darkFile(stem)), `${stem}-dark.svg is missing: ${REGEN}`).toBe(true);
      }

      expect(readdirSync(darkDir).sort()).toEqual(stems.map(s => `${s}-dark.svg`).sort());

      const light = new Set(readdirSync(assets));

      for(const f of readdirSync(darkDir)) {
         expect(light.has(f), `${f} shares a basename with a light asset`).toBe(false);
      }
   });

   it("derives each dark icon from its light icon through the neutral map only", () => {
      for(const stem of stems) {
         const light = read(assets, `${stem}.svg`);
         const dark = readFileSync(darkFile(stem), "utf-8");
         expect(norm(dark), `${stem}-dark.svg is stale: ${REGEN}`).toBe(norm(derive(stem, light)));
      }
   });

   it("leaves no light neutral drawn in a dark icon", () => {
      for(const stem of stems) {
         const drawn = stripNamedview(readFileSync(darkFile(stem), "utf-8"));

         for(const c of ["#F0F0F0", "#646464", "#C8C8C8", "#FFFFFF"]) {
            expect(new RegExp(c, "i").test(drawn), `${stem}-dark.svg draws ${c}`).toBe(false);
         }
      }
   });

   it("strips the multi-line Inkscape block", () => {
      for(const stem of ["interval", "jump"]) {
         const light = read(assets, `${stem}.svg`);
         expect(light, stem).toMatch(/#ffffff/i);
         expect(light, stem).toMatch(/#666666/i);

         const drawn = stripNamedview(light);
         expect(drawn, stem).not.toMatch(/#ffffff/i);
         expect(drawn, stem).not.toMatch(/#666666/i);
      }

      // interval.svg's block spans lines: pagecolor and bordercolor sit on lines of their own
      expect(read(assets, "interval.svg")).toMatch(/<sodipodi:namedview\s*\r?\n/);
   });

   it("keeps every series colour", () => {
      const neutralsL = new Set([FRAME[0], GLYPH[0], NEUTRAL[0], "#FFFFFF", "#000000"]);
      const neutralsD = new Set([FRAME[1], GLYPH[1], NEUTRAL[1], "#000000"]);

      expectFortyLightRules();

      for(const stem of stems) {
         const lightAll = colours(read(assets, `${stem}.svg`));
         // the frame is always drawn, so a parse that finds nothing is broken
         expect(lightAll, stem).toContain(FRAME[0]);

         if(!existsSync(darkFile(stem))) {
            continue;
         }

         const series = lightAll.filter(c => !neutralsL.has(c)).sort();
         const dark = colours(readFileSync(darkFile(stem), "utf-8")).filter(c => !neutralsD.has(c));

         if(stem === "treemap") {
            const i = dark.indexOf("#518DB9");
            expect(i, "treemap's split adds one #518DB9").toBeGreaterThanOrEqual(0);
            dark.splice(i, 1);
         }

         expect(dark.sort(), `${stem}: series colours changed`).toEqual(series);
      }
   });

   it("uses the dark shell's own literals and surface", () => {
      const shellDark = read(src, "scss", "_shell-dark.scss");
      expect(shellDark).toContain(`$dark-border-default: ${FRAME[1]};`);
      expect(shellDark).toContain(`$dark-border-strong: ${NEUTRAL[1]};`);
      expect(shellDark).toContain(`$dark-text-muted: ${GLYPH[1]};`);
      expect(shellDark).toContain("$dark-surface-default: #252428;");
      expect(shellDark).toContain("--inet-shell-surface-default: #{$dark-surface-default};");

      const variables = read(src, "scss", "_variables.scss");
      expect(variables).toContain("--inet-dropdown-bg-color: var(--inet-shell-surface-default);");
   });

   it("meets the planned ratios on the dark dropdown surface", () => {
      const shellDark = read(src, "scss", "_shell-dark.scss");
      const surface = shellDark.match(/\$dark-surface-default:\s*(#[0-9A-Fa-f]{6});/)[1];

      expectRatio(ratio(FRAME[1], surface), 1.65, "V1 frame");     // accepted: decorative, mirrors light
      expectRatio(ratio(GLYPH[1], surface), 6.64, "V2 wand");      // 1.4.11 non-text: 3.0
      expectRatio(ratio(NEUTRAL[1], surface), 2.30, "V3 neutrals"); // accepted: decorative, mirrors light
   });

   describe("in the picker's component styles", () => {
      // the compiled rules, as (selector, declarations) in source order
      let compiled: { selector: string, body: string }[];
      let css: string;

      beforeAll(() => {
         css = compiledPane();
         compiled = [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map(m => ({
            selector: m[1].replace(/\s+/g, " ").trim(),
            body: m[2].replace(/\s+/g, " ").trim(),
         }));
      });

      it("maps every light class to its dark twin, one to one", () => {
         // keys and values quoted: 3dbar and 3dpie would otherwise parse as numbers with units
         const map = paneScss.match(/\$chart-type-icons:\s*\(([\s\S]*?)\);/);
         expect(map, "no $chart-type-icons map in the component scss").not.toBeNull();

         const entries = [...map[1].matchAll(/"([^"]+)":\s*"([^"]+)"/g)].map(m => ({ cls: m[1], stem: m[2] }));
         const rest = map[1].replace(/"([^"]+)":\s*"([^"]+)"/g, "").replace(/\/\/[^\n]*/g, "");
         expect(rest.replace(/[\s,]/g, ""), "an unquoted map entry").toBe("");

         expectFortyLightRules();
         expect(entries.length, "map entries (adding a chart type: see the header)").toBe(40);
         expect(entries).toEqual(pairs);
      });

      it("chooses the dark files only under :host-context(.shell-dark)", () => {
         const dark = compiled.filter(r => r.body.includes("shell-dark/chart-type"));
         const expected = pairs.map(p => ({
            selector: `:host-context(.shell-dark) .chart-style-img-${p.cls}`,
            body: `background-image: url("../../../assets/shell-dark/chart-type/${p.stem}-dark.svg");`,
         }));

         expectFortyLightRules();
         expect(dark).toEqual(expected);
         expect(css.split("shell-dark/chart-type").length - 1, "other rules naming the dark folder").toBe(40);
      });

      it("leaves the 40 light rules as they were", () => {
         const light = compiled
            .filter(r => /^\.chart-style-img-[\w-]+$/.test(r.selector))
            .map(r => [r.selector, r.body]);

         expect(light).toEqual(PINNED.map(([cls, stem]) => [
            `.chart-style-img-${cls}`, `background-image: url("../../../assets/${stem}.svg");`,
         ]));
         expect(pairs.map(p => [p.cls, p.stem])).toEqual(PINNED);
      });
   });
});
