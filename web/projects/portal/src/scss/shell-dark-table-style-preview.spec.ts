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
 * Guards PR16 (Feature #80673): the Table Style editor's sample table is content drawn in the style
 * being edited, so in the dark shell it gets the light content tokens a dashboard gets, and nothing
 * else in the editor does.
 */
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const shellDark = readFileSync(join(__dirname, "_shell-dark.scss"), "utf-8");
const variables = readFileSync(join(__dirname, "_variables.scss"), "utf-8");

let compiled: string;

// global.scss compiled once, comments stripped
function css(): string {
   if(compiled == null) {
      const web = join(__dirname, "..", "..", "..", "..");
      compiled = execFileSync(execPath, [
         join(web, "node_modules", "sass", "sass.js"),
         `--load-path=${web}`,
         `--load-path=${join(web, "node_modules")}`,
         "--no-source-map",
         "--quiet",
         join(__dirname, "..", "global.scss"),
      ], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");
   }

   return compiled;
}

const RESTORE_HEAD = ":root.shell-dark :is(.vs-pane, .viewer-root, .wizard-preview-container " +
   ".assembly-container, .object-view .vs-object-container, .hidden__annotation-tooltip, " +
   ".vs-annotation__tooltip, .vs-combo-box__list:not(.viz-dark), .dropdown-datepicker:not(.viz-dark), " +
   "table-style-preview-pane .table-container, " +
   ".vs-wizard-pane :where(.wizard-object-container:not(.viz-dark)) > .object-border > *)";

// the dark card of a dark-default org (Task 2b)
const DARK_CARD = ":root.shell-dark body.viz-shell-dark table-style-preview-pane .table-container";
const DARK_CARD_SELECTORS = [DARK_CARD, DARK_CARD + " .selected", DARK_CARD + " .hover"];
// PR19b: the light shell's pin that keeps the preview's input edge at today's value (shell-control-border.spec.ts)
const CONTROL_EDGE_PIN = ":where(:root:not(.custom-theme):not(.shell-dark)) :where(body:not(.viz-classic)) " +
   "table-style-preview-pane .table-container";

// the body of the rule starting at the given index, up to its matching closing brace
function ruleBody(text: string, start: number): string {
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

   throw new Error("unbalanced rule at " + start);
}

// every compiled selector, and every keyframe step (from, to, 50%), split at top-level commas (not
// those inside :is() and the like)
function selectors(text: string): string[] {
   const result: string[] = [];
   const prelude = /([^{};]+)\{/g;
   let m: RegExpExecArray;

   while((m = prelude.exec(text)) != null) {
      const head = m[1].trim();

      if(head.startsWith("@")) {
         continue;
      }

      let depth = 0;
      let from = 0;

      for(let i = 0; i < head.length; i++) {
         if(head[i] === "(") {
            depth++;
         }
         else if(head[i] === ")") {
            depth--;
         }
         else if(head[i] === "," && depth === 0) {
            result.push(head.substring(from, i).trim());
            from = i + 1;
         }
      }

      result.push(head.substring(from).trim());
   }

   return result;
}

// the quoted value of a SCSS list variable
function scssString(text: string, name: string): string {
   const m = text.match(new RegExp("^\\$" + name + ":\\s*\"((?:[^\"\\\\]|\\\\.)*)\";", "m"));
   expect(m, "no $" + name).not.toBeNull();
   return m[1];
}

describe("the Table Style preview restores the light content tokens (PR16 Task 1)", () => {
   it("names the preview container as light content", () => {
      // the scope lists live in _variables.scss since #84908 (the cool-gate content pin reads them too)
      expect(variables).toMatch(/^\$content-preview-light:\s*"table-style-preview-pane \.table-container";/m);
   });

   it("restores the light tokens in the preview, dark shell only", () => {
      expect(shellDark).toContain(":root.shell-dark :is(#{$dashboard-content}, #{$annotation-tooltip}, " +
         "#{$content-popup-light}, #{$content-preview-light}, #{$wizard-content-light})");

      const text = css();
      expect(text).toContain(RESTORE_HEAD);
      const start = text.indexOf(RESTORE_HEAD + " {");
      expect(start, "no compiled restore rule").toBeGreaterThanOrEqual(0);
      const body = ruleBody(text, start);

      expect(body).toMatch(/--inet-main-panel-bg-color:\s*var\(--inet-shell-surface-canvas\)/i);
      expect(body).toMatch(/--inet-shell-surface-canvas:\s*#F8F7F4/i);
      expect(body).toMatch(/--inet-text-color:\s*#35342F/i);
      expect(body).toMatch(/--inet-selected-item-text-color:\s*#1F1F1B/i);
      expect(body).not.toContain("!important");
   }, 60000);

   it("restores nothing else in the editor", () => {
      const all = selectors(css());
      const preview = all.filter(s => s.includes("table-style-preview-pane"));
      // #84908: the cool-gate content pin names the preview too (literal form, light shell only)
      const COOL_PIN = /^:where\(:root:where\(:has\(> body\.viz-shell\)\)/;
      const others = preview.filter(s => s !== RESTORE_HEAD && !DARK_CARD_SELECTORS.includes(s) && s !== CONTROL_EDGE_PIN &&
         !COOL_PIN.test(s));

      expect(others, "only the content restore, the three Task 2b dark-card rules and PR19b's control-edge pin " +
         "may name table-style-preview-pane").toEqual([]);
      expect(preview.filter(s => s === RESTORE_HEAD).length).toBeLessThanOrEqual(1);
      expect(preview.filter(s => s === CONTROL_EDGE_PIN).length, "PR19b's pin").toBe(1);

      for(const s of DARK_CARD_SELECTORS) {
         expect(preview.filter(p => p === s).length, s).toBeLessThanOrEqual(1);
      }

      for(const pane of ["table-style-format-pane", "style-tree-pane", "style-pane"]) {
         expect(all.filter(s => new RegExp("(^|[^\\w-])" + pane + "(?![\\w-])").test(s)), pane)
            .toEqual([]);
      }
   }, 60000);

   it("keeps the preview out of the other content lists", () => {
      expect(scssString(variables, "dashboard-content")).not.toContain("table-style");
      expect(scssString(shellDark, "content-popup-light")).not.toContain("table-style");
      expect(scssString(variables, "outside-content")).not.toContain("table-style");
      expect(scssString(variables, "outside-content")).not.toContain("content-preview-light");

      const vizLegacy = shellDark.match(
         /^:root\.shell-dark :is\(#\{\$dashboard-content\}, #\{\$content-popup-light\}, #\{\$wizard-content-light\}\):not\(.*$/m);
      expect(vizLegacy, "no viz-legacy head").not.toBeNull();
      expect(vizLegacy[0]).not.toContain("content-preview-light");

      const where = shellDark.match(/^:where\(\.shell-dark\) :where\(#\{\$dashboard-content\}.*$/m);
      expect(where, "no :where head").not.toBeNull();
      expect(where[0]).not.toContain("content-preview-light");
   });
});

// the preview pane's component scss
const previewScssPath = join(__dirname, "..", "app", "composer", "gui", "tablestyle", "editor",
   "table-style-preview-pane.component.scss");

// the component scss compiled, without comments. Compiled by the sass command line in a node child
// process (sass's JS API refuses to compile in jsdom), once, from the describe's beforeAll.
const compiledPreview = (): string => {
   const web = join(__dirname, "..", "..", "..", "..");
   return execFileSync(execPath, [
      join(web, "node_modules", "sass", "sass.js"),
      `--load-path=${web}`,
      `--load-path=${join(web, "node_modules")}`,
      "--no-source-map",
      "--quiet",
      previewScssPath,
   ], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");
};

const CARD = ":host-context(.shell-dark) .table-container";
const CARD_ROOM = ":host-context(.shell-dark) .table-wrapper";

// the highlight gates (Bug #85041): classic and themed pages fill the cells, the modern shell rings
// them, and the dark-default card, which has fills of its own, takes no ring
const CLASSIC = ":host-context(body:not(.viz-shell))";
const THEMED = ":host-context(html.custom-theme)";
const MODERN = ":host-context(html:not(.custom-theme) body.viz-shell)";
const MODERN_DARK_CARD = ":host-context(html.shell-dark body.viz-shell-dark)";

// the base preview-pane rules, as at the base 4227fb6fd2 except the highlights (#85041)
const PREVIEW_BASE = [
   { selector: "th", body: "text-align: center;" },
   { selector: "table", body: "height: 230px; width: 750px;" },
   { selector: ".style-table", body: "height: 205px; width: 666px;" },
   { selector: ".style-cell", body: "height: 20px; width: 110px; white-space: nowrap; overflow: hidden;" },
   { selector: ".table-wrapper",
     body: "display: flex; justify-content: center; align-items: center; height: 360px; min-width: 750px;" },
   { selector: ".table-container", body: "display: flex; justify-content: center; align-items: center;" },
   { selector: `${CLASSIC} .selected, ${THEMED} .selected`, body: "background-color: #8bccf8 !important;" },
   { selector: `${CLASSIC} .hover, ${THEMED} .hover`, body: "background-color: #dcf396 !important;" },
   { selector: `${MODERN} th, ${MODERN} .style-cell`, body: "padding-inline: 4px;" },
   { selector: `${MODERN} .hover`,
     body: "box-shadow: inset 0 0 0 1px var(--inet-composer-overlay-stroke), " +
        "inset 0 0 0 2px var(--inet-composer-overlay-halo);" },
   { selector: `${MODERN} .selected`,
     body: "background-color: transparent; color: inherit; " +
        "box-shadow: inset 0 0 0 2px var(--inet-composer-overlay-stroke), " +
        "inset 0 0 0 4px var(--inet-composer-overlay-halo);" },
   { selector: `${MODERN_DARK_CARD} .hover, ${MODERN_DARK_CARD} .selected`, body: "box-shadow: none;" },
   { selector: `${MODERN_DARK_CARD} .selected`, body: "color: var(--inet-selected-item-text-color);" },
   { selector: ".border-row", body: "width: 750px; display: flex; justify-content: center;" },
   { selector: ".border-col",
     body: "display: flex; height: 205px; flex-direction: column; justify-content: center;" },
   { selector: ".margin-top-right", body: "margin-right: 130px; margin-top: -10px;" },
];

describe("the Table Style preview sits on a light card in the dark shell (PR16 Task 2)", () => {
   // the compiled rules, as (selector, declarations) in source order
   let rules: { selector: string, body: string }[];

   beforeAll(() => {
      rules = [...compiledPreview().matchAll(/([^{}]+)\{([^{}]*)\}/g)].map(m => ({
         selector: m[1].replace(/\s+/g, " ").trim(),
         body: m[2].replace(/\s+/g, " ").trim(),
      }));
   }, 60000);

   it("lays the preview on the restored light paper in the dark shell", () => {
      const card = rules.filter(r => r.selector === CARD);
      expect(card.length, `rules for ${CARD}`).toBe(1);
      expect(card[0].body).toBe(
         "background-color: var(--inet-main-panel-bg-color); padding: 24px; border-radius: 4px; " +
         "margin-inline: auto;");
   });

   it("gives the card room in the pane", () => {
      const room = rules.filter(r => r.selector === CARD_ROOM);
      expect(room.length, `rules for ${CARD_ROOM}`).toBe(1);
      expect(room[0].body, "the sample table renders wider than 750px, so the card can overflow the " +
         "798px room; an over-wide card must start at the wrapper's left (its auto margins become 0 when " +
         "it overflows, and a centred wrapper would split the overflow and push the card's left edge to a " +
         "negative offset, out of scroll reach), so the card needs margin-inline: auto and the wrapper " +
         "justify-content: flex-start").toBe("min-width: 798px; justify-content: flex-start;");
   });

   it("keeps the light rules, with the highlights gated by look (#85041)", () => {
      expect(rules.filter(r => r.selector !== CARD && r.selector !== CARD_ROOM)).toEqual(PREVIEW_BASE);
   });
});

const vizTokens = readFileSync(join(__dirname, "_viz-tokens.scss"), "utf-8");

// the declarations of every compiled rule whose whole head is the given selector, whitespace
// normalised and split at the top-level semicolons
function declarationsOf(text: string, head: string): string[][] {
   const result: string[][] = [];
   let from = 0;
   let at: number;

   while((at = text.indexOf(head + " {", from)) >= 0) {
      from = at + head.length;

      // a whole head only: the selector starts the prelude
      if(at > 0 && !/[{};]\s*$/.test(text.substring(Math.max(0, at - 200), at))) {
         continue;
      }

      result.push(ruleBody(text, at).split(";").map(d => d.replace(/\s+/g, " ").trim())
         .filter(d => d.length > 0));
   }

   return result;
}

// the hex value of a CSS custom property or SCSS variable declared once in the given text
function hexOf(text: string, name: string): string {
   const all = [...text.matchAll(new RegExp("^\\s*" + name.replace(/\$/g, "\\$") +
      ":\\s*(#[0-9A-Fa-f]{6});", "gm"))];
   expect(all.length, name + " declared once").toBe(1);
   return all[0][1];
}

// WCAG 2 contrast ratio of two #RRGGBB colours
function contrast(a: string, b: string): number {
   const lum = (hex: string) => {
      const [r, g, bl] = [1, 3, 5].map(i => parseInt(hex.substring(i, i + 2), 16) / 255)
         .map(c => c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
      return 0.2126 * r + 0.7152 * g + 0.0722 * bl;
   };
   const [hi, lo] = [lum(a), lum(b)].sort((x, y) => y - x);
   return (hi + 0.05) / (lo + 0.05);
}

describe("an org whose dashboards are dark by default sees the preview on a dark card (PR16 Task 2b)", () => {
   it("gives a dark-default org a dark card in the dark shell", () => {
      const card = declarationsOf(css(), DARK_CARD);
      expect(card.length, `rules for ${DARK_CARD}`).toBe(1);

      const body = card[0];
      expect(body.filter(d => /^border\b/.test(d)),
         "the dark card's outline must not widen the card past the wrapper's 798px").toEqual([]);
      expect(body.filter(d => /^min-width\b/.test(d))).toEqual([]);
      expect(body.filter(d => d.includes("!important"))).toEqual([]);
      expect(body).toEqual([
         "color-scheme: dark",
         "color: var(--inet-viz-text-emphasis-dark)",
         "--inet-text-color: var(--inet-viz-text-emphasis-dark)",
         "--inet-icon-color: var(--inet-viz-text-subtle-dark)",
         "--inet-selected-item-text-color: var(--inet-viz-selected-text-dark)",
         "--inet-main-panel-bg-color: #1C1B1F",
         "box-shadow: inset 0 0 0 1px #49454F",
      ]);
   }, 60000);

   it("gives the dark card its own highlights", () => {
      const text = css();
      const selected = declarationsOf(text, DARK_CARD + " .selected");
      const hover = declarationsOf(text, DARK_CARD + " .hover");

      expect(selected).toEqual([["background-color: #1F5C68 !important"]]);
      expect(hover).toEqual([["background-color: var(--inet-viz-hover-bg-dark) !important"]]);

      // hover wins over selected by source order, as in light
      expect(text.indexOf(DARK_CARD + " .hover {"))
         .toBeGreaterThan(text.indexOf(DARK_CARD + " .selected {"));
   }, 60000);

   it("leaves a light-default org and the light shell alone", () => {
      const all = selectors(css());
      const outside = all.filter(s => s.includes("viz-shell-dark") && s.includes("table-style") &&
         !s.startsWith(":root.shell-dark "));

      expect(outside).toEqual([]);
      expect(all.filter(s => s === RESTORE_HEAD).length).toBe(1);
   }, 60000);

   it("ties the dark card's selected fill to the composer's selected border", () => {
      expect(hexOf(shellDark, "$dark-composer-selected-border"),
         "the Table Style preview's dark selected fill reads $dark-composer-selected-border; that token " +
         "changed, so choose the preview's selected fill deliberately (keep the token, or give the " +
         "preview its own value) and update this spec").toBe("#1F5C68");
   });

   it("keeps the dark card's text readable", () => {
      const text = hexOf(vizTokens, "--inet-viz-text-emphasis-dark");
      const paper = hexOf(shellDark, "$dark-surface-canvas");
      const hover = hexOf(vizTokens, "--inet-viz-hover-bg-dark");
      const selected = hexOf(shellDark, "$dark-composer-selected-border");
      const selectedText = hexOf(vizTokens, "--inet-viz-selected-text-dark");

      expect([text, paper, hover, selected, selectedText])
         .toEqual(["#E6E0E9", "#1C1B1F", "#26313A", "#1F5C68", "#A8EEF5"]);

      // W3 unset text on the paper, W4 text on the hover fill, W5 selected text on the selected
      // fill, W6 hover against selected (plan values 13.22, 10.24, 5.81, 1.76)
      const w3 = contrast(text, paper);
      const w4 = contrast(text, hover);
      const w5 = contrast(selectedText, selected);
      const w6 = contrast(hover, selected);

      expect(w3, "W3").toBeGreaterThanOrEqual(4.5);
      expect(w4, "W4").toBeGreaterThanOrEqual(4.5);
      expect(w5, "W5").toBeGreaterThanOrEqual(4.5);
      expect(w6, "W6").toBeGreaterThanOrEqual(1.5);
      expect(Math.abs(w3 - 13.22), "W3 " + w3).toBeLessThanOrEqual(0.01);
      expect(Math.abs(w4 - 10.24), "W4 " + w4).toBeLessThanOrEqual(0.01);
      expect(Math.abs(w5 - 5.81), "W5 " + w5).toBeLessThanOrEqual(0.01);
      expect(Math.abs(w6 - 1.76), "W6 " + w6).toBeLessThanOrEqual(0.01);

      // selected text under the pointer: hover wins the fill, the selected text colour stays
      const hoveredSelected = contrast(selectedText, hover);

      expect(hoveredSelected, "hovered and selected").toBeGreaterThanOrEqual(4.5);
      expect(Math.abs(hoveredSelected - 10.24), "hovered and selected " + hoveredSelected)
         .toBeLessThanOrEqual(0.01);
   });
});
