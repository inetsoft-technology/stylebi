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
 * The chart type popup's selected card in the dark shell (Feature #80673; the modern popup is #9548).
 * The light rule tints the card with the shared --inet-primary-soft-color, which is the brown
 * $dark-primary-soft in the dark shell. In the dark shell only, the card (at rest and hovered) takes the
 * neutral selected fill --inet-shell-selected-bg-color, as PR13's chart toolbar toggles do; the orange
 * border, the inset, the bold label and the check badge stay, so "selected" does not rest on colour alone.
 */
import { encapsulateStyle } from "@angular/compiler";
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const read = (...p: string[]) => readFileSync(join(...p), "utf-8");
const PANE = join(src, "app", "binding", "widget", "chart-style-pane.component.scss");

// the component scss compiled by the sass command line in a node child process (sass's JS API
// refuses to compile under jsdom), CSS comments stripped
const compilePane = (): string => {
   const web = join(src, "..", "..", "..");
   return execFileSync(execPath, [
      join(web, "node_modules", "sass", "sass.js"),
      `--load-path=${web}`,
      `--load-path=${join(web, "node_modules")}`,
      "--no-source-map",
      "--quiet",
      PANE,
   ], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");
};

interface Rule { selectors: string[]; body: string }

// the flat rules as (selector list, declarations) in source order
const rules = (css: string): Rule[] =>
   [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map(m => ({
      selectors: m[1].split(",").map(s => s.replace(/\s+/g, " ").trim()),
      body: m[2].replace(/\s+/g, " ").trim(),
   }));

// a literal of _shell-dark.scss / _variables.scss
const literal = (text: string, name: string): string => {
   const m = text.match(new RegExp(String.raw`\$${name}:\s*(#[0-9A-Fa-f]{6});`));

   if(!m) {
      throw new Error(`$${name} not found`);
   }

   return m[1].toUpperCase();
};

// WCAG 2.x relative luminance and contrast ratio
function luminance(hex: string): number {
   const [r, g, b] = [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255)
      .map(c => c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
   return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

function ratio(a: string, b: string): number {
   const [l1, l2] = [luminance(a), luminance(b)].sort((x, y) => y - x);
   return (l1 + 0.05) / (l2 + 0.05);
}

function expectRatio(actual: number, planned: number, label: string): void {
   expect(Math.abs(actual - planned), `${label}: ${actual.toFixed(3)} vs ${planned}`).toBeLessThanOrEqual(0.01);
}

const LIGHT_SELECTED = ".chart-style-pane--modern .chart-style-item--selected";
const DARK_SELECTED = `:host-context(.shell-dark) ${LIGHT_SELECTED}`;
const DARK_BODY = "background: var(--inet-shell-selected-bg-color);";

describe("dark chart type popup: the selected card (#9548)", () => {
   let css: string;
   let compiled: Rule[];
   let scoped: Rule[];

   beforeAll(() => {
      css = compilePane();
      compiled = rules(css);
      scoped = rules(encapsulateStyle(css, "c1"));
   });

   describe("in the compiled component styles", () => {
      it("gives the selected card, at rest and hovered, the neutral selected fill in the dark shell", () => {
         const dark = compiled.filter(r => r.selectors.some(s => s.startsWith(DARK_SELECTED)));

         expect(dark).toEqual([{ selectors: [DARK_SELECTED, `${DARK_SELECTED}:hover`], body: DARK_BODY }]);
      });

      it("outranks the light rule and its hover once scoped (shell-dark on <html>)", () => {
         const light = ".chart-style-pane--modern[_ngcontent-c1] .chart-style-item--selected[_ngcontent-c1]";
         const darkRule = scoped.find(r => r.body === DARK_BODY);
         expect(darkRule, "no scoped dark rule").toBeDefined();

         // :host-context(.shell-dark) scopes to the host carrying the class, or any ancestor of it
         expect(darkRule.selectors).toEqual([
            `.shell-dark[_nghost-c1] ${light}`,
            `.shell-dark [_nghost-c1] ${light}`,
            `.shell-dark[_nghost-c1] ${light}:hover`,
            `.shell-dark [_nghost-c1] ${light}:hover`,
         ]);

         // specificity in classes and attributes: light 4 (5 hovered), dark 6 (7 hovered)
         const weight = (s: string) => (s.match(/\.[\w-]+|\[[^\]]+\]|:hover/g) || []).length;
         const lightRule = scoped.find(r => r.selectors.includes(light));
         const lightHover = scoped.find(r => r.selectors.includes(`${light}:hover`));
         expect(weight(light)).toBe(4);
         expect(weight(`${light}:hover`)).toBe(5);
         darkRule.selectors.filter(s => !s.endsWith(":hover")).forEach(s => expect(weight(s), s).toBe(6));
         darkRule.selectors.filter(s => s.endsWith(":hover")).forEach(s => expect(weight(s), s).toBe(7));

         // and it follows them in source order as well
         expect(scoped.indexOf(darkRule)).toBeGreaterThan(scoped.indexOf(lightRule));
         expect(scoped.indexOf(darkRule)).toBeGreaterThan(scoped.indexOf(lightHover));
      });

      it("leaves the light selected card as it was", () => {
         const find = (sel: string) => compiled.filter(r => r.selectors.length === 1 && r.selectors[0] === sel);

         expect(find(LIGHT_SELECTED).map(r => r.body)).toEqual([
            "border-color: var(--inet-primary-color); background: var(--inet-primary-soft-color); " +
            "box-shadow: 0 0 0 1px var(--inet-primary-color) inset;",
         ]);
         expect(find(`${LIGHT_SELECTED}:hover`).map(r => r.body))
            .toEqual(["background: var(--inet-primary-soft-color);"]);
         expect(find(`${LIGHT_SELECTED} .chart-style-label`).map(r => r.body)).toEqual(["font-weight: 600;"]);

         const badge = find(`${LIGHT_SELECTED}::after`).map(r => r.body);
         expect(badge.length).toBe(1);
         expect(badge[0]).toContain("background-color: var(--inet-primary-color);");
         expect(badge[0]).toContain("stroke='white'");
      });

      it("names shell-dark only in PR14's 40 icon rules and this one", () => {
         const dark = compiled.filter(r => r.selectors.some(s => /\.shell-dark(?![\w-])/.test(s)));
         const icons = dark.filter(r => /^:host-context\(\.shell-dark\) \.chart-style-img-[\w-]+$/.test(r.selectors[0]));

         expect(icons.length).toBe(40);
         expect(dark.filter(r => !icons.includes(r))).toEqual([
            { selectors: [DARK_SELECTED, `${DARK_SELECTED}:hover`], body: DARK_BODY },
         ]);
      });

      it("changes no token", () => {
         const shellDark = read(src, "scss", "_shell-dark.scss");
         expect(shellDark).toContain("$dark-primary-soft: #3D2A15;");
         expect(shellDark).toContain("--inet-primary-soft-color: #{$dark-primary-soft};");
         expect(shellDark).toContain("--inet-shell-selected-bg-color: #{$dark-selected-bg};");
         expect(css).not.toMatch(/--inet-(primary-soft-color|shell-selected-bg-color)\s*:/);
      });
   });

   describe("values, from the _shell-dark.scss literals", () => {
      const shellDark = read(src, "scss", "_shell-dark.scss");
      const variables = read(src, "scss", "_variables.scss");
      const FILL = literal(shellDark, "dark-selected-bg");           // #4A4750, the new fill
      const BROWN = literal(shellDark, "dark-primary-soft");         // #3D2A15, the old fill
      const CARD = literal(shellDark, "dark-surface-default");       // the card and the popup (#252428)
      const HOVER = literal(shellDark, "dark-surface-hover");        // an unselected hovered card
      const TEXT = literal(shellDark, "dark-text-default");          // the dark --inet-text-color
      const ORANGE = literal(variables, "shell-primary");            // --inet-primary-color, both shells
      const CLASSIC = (variables.match(/body\.viz-classic \{\s*--inet-primary-color:\s*(#[0-9a-f]{6});/i) || [])[1];

      it("reads the literals it pins", () => {
         expect([FILL, BROWN, CARD, HOVER, TEXT, ORANGE]).toEqual(
            ["#4A4750", "#3D2A15", "#252428", "#36343A", "#CAC4D0", "#D97A1A"]);
         expect(CLASSIC?.toUpperCase()).toBe("#ED711C");
         expect(shellDark).toContain("--inet-text-color: #{$dark-text-default};");
         expect(shellDark).toContain("--inet-shell-surface-default: #{$dark-surface-default};");
         expect(variables).toContain("--inet-dropdown-bg-color: var(--inet-shell-surface-default);");
      });

      it("meets the planned ratios", () => {
         // accepted: the fill is not the only cue (orange border, inset, bold label, check badge);
         // it is the same step as the neutral selected rows and PR13's toolbar toggles
         expectRatio(ratio(FILL, CARD), 1.70, "fill vs card and popup");
         // accepted: same reason; hover on a neighbour is a transient state
         expectRatio(ratio(FILL, HOVER), 1.35, "fill vs an unselected hovered card");
         expectRatio(ratio(TEXT, FILL), 5.34, "label on the fill");          // 1.4.3 text: 4.5
         // accepted: the border sits on both the fill and the card (4.96:1 on #252428) and is
         // doubled by the inset; the check badge carries the state as well
         expectRatio(ratio(ORANGE, FILL), 2.92, "border vs fill");
         expectRatio(ratio(CLASSIC, FILL), 3.02, "classic border vs fill"); // 1.4.11 non-text: 3.0
         expectRatio(ratio(ORANGE, CARD), 4.96, "border and badge vs card");  // 1.4.11 non-text: 3.0
         expectRatio(ratio("#FFFFFF", ORANGE), 3.11, "white check on the badge"); // 1.4.11 non-text: 3.0
         // the label met 4.5:1 on the brown too (8.00:1); the change is about the brown itself
         expectRatio(ratio(TEXT, BROWN), 8.00, "label on the old brown fill");
      });
   });
});
