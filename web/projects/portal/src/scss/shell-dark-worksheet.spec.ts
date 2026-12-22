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
 * Guards the worksheet editor in the dark shell (Feature #80673, shell dark mode phase 2): the
 * worksheet graph's endpoint discs and concatenation operator icon read their own role,
 * --inet-graph-endpoint-color, teal in both shells, with a dark glyph on the dark shell's disc. Dimmed
 * nodes and connections keep full opacity, nodes with the composer's dimmed surface and border and
 * the subtle text, and the database query dialog's rail, section labels and joins warning reach 4.5:1.
 */
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const read = (name: string): string => readFileSync(join(__dirname, name), "utf-8");
const variables = read("_variables.scss");
const shellDark = read("_shell-dark.scss");
const directives = read(join("internal", "_directives.scss"));

// global.scss compiled once, without comments, by the sass command line in a node child process
// (as shell-dark-combo-list.spec.ts)
let compiledCss: string;

beforeAll(() => {
   const web = join(__dirname, "..", "..", "..", "..");
   compiledCss = execFileSync(execPath, [
      join(web, "node_modules", "sass", "sass.js"),
      `--load-path=${web}`,
      `--load-path=${join(web, "node_modules")}`,
      "--no-source-map",
      "--quiet",
      join(__dirname, "..", "global.scss"),
   ], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");
}, 60000);

interface Rule {
   // the selector list, whitespace-normalised, joined by ", "
   selector: string;
   // the declarations, whitespace-normalised, joined by "; ", no trailing semicolon
   body: string;
   // the enclosing at-rule preludes, outermost first; empty for a top-level rule
   at: string[];
   // the rule's position in the compiled CSS
   index: number;
}

const normSelector = (s: string): string => s.trim().replace(/\s*,\s*/g, ", ").replace(/\s+/g, " ");
// splits on every ";": fine for the simple declarations these tests compare (no ";" inside a value)
const normBody = (s: string): string => s.split(";").map(d => d.trim().replace(/\s+/g, " ")
   .replace(/^([\w-]+)\s*:\s*/, "$1: ")).filter(d => d.length > 0).join("; ");

// every style rule of a compiled CSS, with its at-rule context; strings are skipped
const parseRules = (css: string): Rule[] => {
   const result: Rule[] = [];
   const stack: { prelude: string, start: number, at: boolean }[] = [];
   let start = 0;

   for(let i = 0; i < css.length; i++) {
      const c = css[i];

      if(c === "\"" || c === "'") {
         for(i++; i < css.length && css[i] !== c; i++) {
            if(css[i] === "\\") {
               i++;
            }
         }
      }
      else if(c === "{") {
         const prelude = css.slice(start, i).trim();
         stack.push({ prelude, start: i + 1, at: prelude.startsWith("@") });
         start = i + 1;
      }
      else if(c === "}") {
         const open = stack.pop();

         if(open != null && !open.at) {
            const at = stack.filter(s => s.at).map(s => s.prelude);
            const nested = stack.some(s => !s.at);

            if(!nested) {
               result.push({ selector: normSelector(open.prelude), body: normBody(css.slice(open.start, i)),
                  at, index: css.lastIndexOf(open.prelude, open.start) });
            }
         }

         start = i + 1;
      }
      else if(c === ";" && (stack.length === 0 || stack[stack.length - 1].at)) {
         // a statement at-rule (@charset, @import) at the top level or in a block at-rule
         start = i + 1;
      }
   }

   return result;
};

// every style rule of the compiled global.scss
let parsedRules: Rule[];
const rules = (): Rule[] => parsedRules ??= parseRules(compiledCss);

const ruleNamed = (selector: string): Rule[] => rules().filter(r => r.selector === normSelector(selector));
const sameBody = (a: string, b: string): boolean => normBody(a).toLowerCase() === normBody(b).toLowerCase();
const declares = (r: Rule, decl: string): boolean =>
   r.body.toLowerCase().split("; ").includes(normBody(decl).toLowerCase());
const selectorsOf = (r: Rule): string[] => r.selector.split(", ");

// a scss variable's hex value, read by name
const hexOf = (scss: string, name: string): string => {
   const m = scss.match(new RegExp(`^\\$${name}:\\s*(#[0-9a-fA-F]{6});`, "m"));
   expect(m, `$${name}`).not.toBeNull();
   return m[1];
};

// WCAG 2.x contrast ratio of two #rrggbb colours
const luminance = (hex: string): number => {
   const [r, g, b] = [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255)
      .map(c => c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
   return 0.2126 * r + 0.7152 * g + 0.0722 * b;
};
const contrast = (a: string, b: string): number => {
   const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x);
   return (hi + 0.05) / (lo + 0.05);
};
const expectRatio = (a: string, b: string, expected: number, label: string) => {
   const ratio = contrast(a, b);
   expect(ratio, label).toBeGreaterThanOrEqual(3);
   expect(Math.abs(ratio - expected), `${label}: ${ratio.toFixed(3)} vs ${expected}`).toBeLessThanOrEqual(0.01);
};

const LIGHT_ENDPOINT = "#105E5A";
const DARK_ENDPOINT = "#4FB3BC";

describe("worksheet endpoint discs and concatenation icon (E1, E2, C2, G)", () => {
   it("names the endpoint colour in both shells", () => {
      expect(variables).toMatch(/^\$graph-endpoint-color:\s*#105E5A;/m);
      expect(shellDark).toMatch(/^\$dark-graph-endpoint:\s*#4FB3BC;/m);
   });

   it("declares the role on the root, dark and themed pages", () => {
      const root = ruleNamed(":root").filter(r => r.body.includes("--inet-graph-connection-color:"));

      expect(root.length, "the runtime-token :root rule").toBeGreaterThan(0);

      for(const r of root) {
         expect(declares(r, `--inet-graph-endpoint-color: ${LIGHT_ENDPOINT}`), "the :root runtime tokens")
            .toBe(true);
      }

      const dark = ruleNamed(":root.shell-dark")
         .filter(r => declares(r, `--inet-graph-endpoint-color: ${DARK_ENDPOINT}`));
      expect(dark.length).toBe(1);
   });

   it("keeps a themed page's secondary, next to its collapse handle hover (Feature #85031)", () => {
      const themed = ruleNamed(":root:where(.custom-theme)");
      const plain = themed.filter(r => r.at.length === 0);
      const guarded = themed.filter(r => r.at.some(a => a.startsWith("@supports")));

      expect(plain.length).toBe(1);
      expect(sameBody(plain[0].body, "--inet-graph-endpoint-color: var(--inet-secondary-color); " +
         "--inet-collapse-handle-hover-bg-color: var(--inet-overlay-hover-bg-color)"),
         plain[0].body).toBe(true);
      expect(guarded.length).toBeGreaterThan(0);
      expect(plain[0].index).toBeGreaterThan(guarded[0].index);
      // shell-contrast-gaps.spec.ts finds the guarded rule as the first occurrence
      expect(compiledCss.indexOf(":root:where(.custom-theme)")).toBe(guarded[0].index);
   });

   it("fills the discs and the operator icon from the role", () => {
      const expected: [string, string][] = [
         [".table-endpoint-join", "fill: var(--inet-graph-endpoint-color)"],
         [".table-endpoint-concat--valid", "fill: var(--inet-graph-endpoint-color)"],
         [".concat-icon-stroke-fill",
            "stroke: var(--inet-composer-main-panel-bg-color); fill: var(--inet-graph-endpoint-color)"],
      ];

      for(const [selector, body] of expected) {
         const found = ruleNamed(selector).filter(r => r.at.length === 0);
         expect(found.length, selector).toBe(1);
         expect(sameBody(found[0].body, body), `${selector} { ${found[0].body} }`).toBe(true);
      }
   });

   it("keeps hover orange and the error discs red", () => {
      const hover = ruleNamed(".table-endpoint--hover");
      expect(hover.length).toBe(1);
      expect(sameBody(hover[0].body, "fill: var(--inet-primary-color)")).toBe(true);

      // the disc rules that read the role; hover wins over them at equal specificity by coming later
      for(const disc of [".table-endpoint-join", ".table-endpoint-concat--valid"]) {
         const found = ruleNamed(disc).filter(r => sameBody(r.body, "fill: var(--inet-graph-endpoint-color)"));
         expect(found.length, disc).toBe(1);
         expect(hover[0].index, disc).toBeGreaterThan(found[0].index);
      }

      for(const error of [".table-endpoint-concat--invalid", ".table-endpoint-concat--indeterminate"]) {
         const found = ruleNamed(error);
         expect(found.length, error).toBe(1);
         expect(sameBody(found[0].body, "fill: var(--inet-danger-color)"), error).toBe(true);
      }

      for(const r of rules()) {
         if(!/(^|;\s)fill:/.test(r.body)) {
            continue;
         }

         for(const s of selectorsOf(r)) {
            if(s.includes(".shell-dark") && s.includes("table-endpoint")) {
               expect(s, `${r.selector} { ${r.body} }`).toContain(".jtk-dragging");
            }
         }
      }
   });

   it("draws a dark glyph on the teal disc, dark shell only", () => {
      const glyphSelectors = [
         ".shell-dark .table-endpoint-join::before",
         ".shell-dark .table-endpoint-concat--valid::before",
         ".shell-dark .table-endpoint--hover::before",
      ];
      const glyph = rules().filter(r => {
         const s = selectorsOf(r);
         const rest = s.filter(x => !glyphSelectors.includes(x));
         return glyphSelectors.every(x => s.includes(x)) &&
            (rest.length === 0 || rest.length === 1 && rest[0] === ".shell-dark .table-endpoint-concat.jtk-dragging::before");
      });

      expect(glyph.length).toBe(1);
      expect(glyph[0].at.length).toBe(0);
      expect(sameBody(glyph[0].body, "color: #1C1B1F"), glyph[0].body).toBe(true);

      for(const r of rules()) {
         for(const s of selectorsOf(r)) {
            if(s.includes(".shell-dark")) {
               expect(s).not.toMatch(/table-endpoint-concat--(invalid|indeterminate)/);
            }
         }
      }

      // the light glyph stays white, in the file only styles.scss loads
      for(const block of ["table-endpoint-join", "table-endpoint-concat"]) {
         const m = directives.match(new RegExp(`^\\.${block}\\s*\\{\\s*&::before\\s*\\{([^}]*)\\}`, "m"));
         expect(m, block).not.toBeNull();
         expect(m[1]).toMatch(/(^|\s)color:\s*white;/);
      }
   });

   it("leaves the secondary colour alone", () => {
      // only classic content re-declares it (PR19a, K), to main's classic teal; the worksheet is not content
      const kHead = ":where(:root:not(.custom-theme)).shell-dark body.viz-classic :is(#{$dashboard-content}, #{$annotation-tooltip}";
      const kAt = shellDark.indexOf(kHead);
      expect(kAt, "K in _shell-dark.scss").toBeGreaterThanOrEqual(0);
      const kEnd = shellDark.slice(kAt).search(/\r?\n\}\r?\n/);
      expect(kEnd, "the end of K").toBeGreaterThan(0);
      const kBlock = shellDark.slice(kAt, kAt + kEnd);
      expect([...kBlock.matchAll(/--inet-secondary-color\s*:[^;]*;/g)].map(m => m[0])).toEqual(["--inet-secondary-color: #105e5a;"]);
      expect(shellDark.replace(kBlock, "")).not.toMatch(/--inet-secondary-color\s*:/);
      expect(variables).toContain("--inet-secondary-color: #{$secondary};");
   });

   it("keeps the discs readable", () => {
      const light: [string, number][] = [
         ["shell-surface-canvas", 7.07], ["shell-surface-default", 7.58],
         ["composer-selected-bg", 6.49], ["composer-context-bg", 6.55],
      ];

      for(const [name, ratio] of light) {
         expectRatio(LIGHT_ENDPOINT, hexOf(variables, name), ratio, `light role on $${name}`);
      }

      expectRatio("#FFFFFF", LIGHT_ENDPOINT, 7.58, "white glyph on the light role");

      const dark: [string, number][] = [
         ["dark-surface-canvas", 6.94], ["dark-surface-default", 6.25],
         ["dark-composer-selected-bg", 4.92], ["dark-composer-context-bg", 5.79],
         ["dark-fourth-soft", 5.50],
      ];

      for(const [name, ratio] of dark) {
         expectRatio(DARK_ENDPOINT, hexOf(shellDark, name), ratio, `dark role on $${name}`);
      }

      const glyph = hexOf(shellDark, "dark-surface-canvas");
      expectRatio(glyph, DARK_ENDPOINT, 6.94, "dark glyph on the dark role");
      expectRatio(glyph, hexOf(variables, "shell-primary"), 5.51, "dark glyph on the hovered disc");
   });
});

describe("dimmed worksheet nodes and connections, dark shell (D, T, K; Q5 A)", () => {
   const N = ".shell-dark .ws-assembly-graph-pane .ws-graph-thumbnail.ws-assembly-graph-element--dimmed";

   // exactly one compiled rule with this selector list, and its body is exactly the given one
   const expectOnly = (selector: string, body: string) => {
      const found = ruleNamed(selector);
      expect(found.length, selector).toBe(1);
      expect(sameBody(found[0].body, body), `${selector} { ${found[0].body} }`).toBe(true);
   };

   it("draws dimmed graph elements at full opacity in the dark shell", () => {
      expectOnly(".shell-dark .ws-assembly-graph-pane .ws-assembly-graph-element--dimmed", "opacity: 1");
   });

   it("gives a dimmed node the dimmed set", () => {
      expectOnly(N, "border-color: var(--inet-composer-dimmed-border)");
      expectOnly(`${N} .ws-graph-thumbnail__title, ${N} .ws-assembly-thumbnail-info`,
         "color: var(--inet-text-subtle-color)");
      expectOnly(`${N} .ws-assembly-thumbnail-info`, "background-color: var(--inet-composer-dimmed-bg)");
   });

   it("turns a dimmed primary tile into an orange glyph", () => {
      expectOnly(`${N}.ws-assembly-graph-element--primary .ws-assembly-thumbnail-image`,
         "background-color: transparent; color: var(--inet-primary-color)");
   });

   it("draws dimmed connections in the dimmed text colour", () => {
      expect(shellDark).toMatch(/^\$dark-ws-connection-muted:\s*\$dark-composer-dimmed-text;/m);
      const dark = ruleNamed(":root.shell-dark")
         .filter(r => declares(r, "--inet-ws-connection-muted: #6F6B76"));
      expect(dark.length).toBeGreaterThan(0);
   });

   it("draws a dimmed connection's arrowhead in the dimmed colour", () => {
      // jsPlumb's Arrow overlay path sits inside the connection's svg and carries only its own
      // cssClass, so the dimmed class reaches it from the svg; the warning arrow follows its line
      const D = ".shell-dark .ws-assembly-graph-pane .ws-assembly-graph-element--dimmed";
      expectOnly(`${D} .ws-assembly-connector-arrow, ${D} .ws-assembly-connector-arrow--composition-warning`,
         "fill: var(--inet-ws-connection-muted); stroke: var(--inet-ws-connection-muted)");
   });

   it("leaves the physical and query graphs and the light dim alone", () => {
      expect(directives).toMatch(/^\.ws-assembly-graph-element--dimmed\s*\{\s*opacity:\s*0\.5;/m);

      for(const r of rules()) {
         for(const s of selectorsOf(r)) {
            if(s.includes(".shell-dark") && s.includes("ws-assembly-graph-element--dimmed")) {
               expect(s).toContain(".ws-assembly-graph-pane");
               expect(s).not.toMatch(/physical-graph|join-node-graph/);
            }
         }
      }
   });

   it("keeps the dimmed node readable", () => {
      const dimmedBg = hexOf(shellDark, "dark-composer-dimmed-bg");
      const subtle = contrast(hexOf(shellDark, "dark-text-subtle"), dimmedBg);
      expect(subtle, "subtle text on the dimmed body").toBeGreaterThanOrEqual(4.5);
      expectRatio(hexOf(shellDark, "dark-text-subtle"), dimmedBg, 5.15, "subtle text on the dimmed body");
      expectRatio(hexOf(variables, "shell-primary"), dimmedBg, 5.25, "orange glyph on the dimmed body");
      expectRatio(hexOf(shellDark, "dark-composer-dimmed-text"), hexOf(shellDark, "dark-surface-canvas"), 3.30,
         "dimmed connection on the canvas");
   });
});

describe("the database query dialog, dark shell (S1, S2, W, L)", () => {
   const web = join(__dirname, "..", "..", "..", "..");
   const scssPath = join(__dirname, "..", "app", "widget", "dialog", "sql-query-dialog",
      "simple-query-pane.component.scss");
   let paneRules: Rule[];

   // the component scss compiled once, without comments, by the sass command line in a node child
   // process (as shell-dark-wizard-add.spec.ts)
   beforeAll(() => {
      paneRules = parseRules(execFileSync(execPath, [
         join(web, "node_modules", "sass", "sass.js"),
         `--load-path=${web}`,
         `--load-path=${join(web, "node_modules")}`,
         "--no-source-map",
         "--quiet",
         scssPath,
      ], { encoding: "utf-8", maxBuffer: 16 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, ""));
   }, 60000);

   const isDark = (r: Rule): boolean => r.selector.includes(".shell-dark");

   // exactly one compiled rule with this selector list, and its body is exactly the given one
   const expectOnly = (selector: string, body: string) => {
      const found = paneRules.filter(r => r.selector === normSelector(selector));
      expect(found.length, selector).toBe(1);
      expect(found[0].at.length, selector).toBe(0);
      expect(sameBody(found[0].body, body), `${selector} { ${found[0].body} }`).toBe(true);
   };

   it("lifts the rail and the section labels to the muted text in the dark shell", () => {
      expectOnly(".shell-dark .sqp-rail-header, .shell-dark .sqp-rail-hint, .shell-dark .sqp-section-label",
         "color: var(--inet-text-muted-color)");
      expectOnly(".shell-dark .sqp-rail-hint", "opacity: 1");
   });

   it("draws the joins warning in the dark warning text", () => {
      expectOnly(".shell-dark .sqp-empty-text--warn", "color: var(--inet-warning-color-dark)");
   });

   it("leaves the light rules and the Edit hint alone", () => {
      // the compiled rules at BASE (7992d29f66), in order
      const base: [string, string][] = [
         [":host", "display: block; height: 100%; min-height: 0; overflow: hidden"],
         [".simple-query-pane-container", "display: flex; flex-direction: column; width: 100%; height: 100%"],
         [".simple-query-pane-container .simple-query-nav-outlet.tab-content",
            "flex: 1 1 404px; min-height: 350px; min-width: 0; width: 100%; display: flex; flex-direction: column"],
         [".simple-query-pane-container .simple-query-nav-outlet.tab-content > .tab-pane",
            "min-height: 0; min-width: 0; width: 100%"],
         [".simple-query-pane-container .simple-query-nav-outlet.tab-content > .tab-pane.active",
            "flex: 1 1 auto; min-height: 0; min-width: 0; display: flex; flex-direction: column"],
         [".sqp-edit-body", "display: flex; flex: 1 1 auto; overflow: hidden; min-height: 350px"],
         [".sqp-left-rail", "width: 240px; flex: none; display: flex; flex-direction: column; " +
            "background: var(--inet-toolbar-bg-color); border-right: 1px solid var(--inet-default-border-color)"],
         [".sqp-rail-header", "flex-shrink: 0; display: flex; align-items: baseline; " +
            "justify-content: space-between; padding: 10px var(--inet-space-5) var(--inet-space-4); " +
            "font-size: 11px; font-weight: 600; text-transform: uppercase; letter-spacing: 0.05em; " +
            "color: var(--inet-text-subtle-color)"],
         [".sqp-rail-hint", "font-size: 10px; font-weight: 400; text-transform: none; letter-spacing: 0; " +
            "color: var(--inet-text-subtle-color); opacity: 0.8"],
         [".sqp-tree-area", "flex: 1 1 auto; min-height: 0; overflow: auto; " +
            "padding: 0 var(--inet-space-3) var(--inet-space-4)"],
         [".sqp-tree-area tree", "display: block; width: 100%; height: 100%"],
         [".sqp-loading", "width: 100%; text-align: center; padding: var(--inet-space-4)"],
         [".sqp-right-pane", "display: flex; flex-direction: column; flex: 1 1 auto; min-width: 0; " +
            "min-height: 0; overflow-y: auto; overflow-x: hidden"],
         [".sqp-section", "padding: 14px var(--inet-space-6) 0"],
         [".sqp-section--sep", "border-top: 1px solid var(--inet-default-border-color); margin-top: 14px"],
         [".sqp-section--sql", "display: flex; flex-direction: column; flex: 1 1 auto; min-height: 0; " +
            "padding-bottom: var(--inet-space-6)"],
         [".sqp-section-header", "display: flex; align-items: center; justify-content: space-between; " +
            "margin-bottom: var(--inet-space-4)"],
         [".sqp-section-header-left", "display: flex; align-items: center; gap: var(--inet-space-3)"],
         [".sqp-section-label", "font-size: 11px; font-weight: 600; text-transform: uppercase; " +
            "letter-spacing: 0.05em; color: var(--inet-text-subtle-color)"],
         [".sqp-count-pill", "font-size: 10px; font-weight: 600; color: var(--inet-text-muted-color); " +
            "background: var(--inet-ui-neutral-hover-bg-color); border-radius: 999px; padding: 1px 7px; " +
            "white-space: nowrap"],
         [".sqp-section-meta", "font-size: 11px; color: var(--inet-text-subtle-color)"],
         [".sqp-manual-edit-btn", "align-self: flex-start"],
         [".sqp-section-btn", "height: 26px; font-size: 12px; font-weight: 500; padding: 0 var(--inet-space-4); " +
            "line-height: 24px"],
         [".sqp-list", "display: block"],
         [".sqp-drag-hint", "font-size: 12px; color: var(--inet-text-subtle-color); " +
            "padding: var(--inet-space-2) 0 0; pointer-events: none"],
         [".sqp-empty-text", "font-size: var(--inet-font-size-base); color: var(--inet-text-subtle-color); " +
            "padding: var(--inet-space-3) 0"],
         [".sqp-empty-text--warn", "color: var(--inet-warning-color, var(--inet-accent-color, #D97A1A)); " +
            "display: flex; align-items: flex-start; gap: var(--inet-space-2)"],
         [".sqp-warn-icon", "flex-shrink: 0; font-size: 14px; line-height: 1.4"],
         [".sqp-condition-item", "display: flex; align-items: center; " +
            "min-height: var(--inet-control-height-md); padding: 0 var(--inet-space-3); " +
            "font-size: var(--inet-font-size-base); cursor: pointer; " +
            "transition: background-color 120ms ease, color 120ms ease"],
         [".sqp-condition-item:not(.selected):hover", "background-color: var(--inet-list-hover-bg-color)"],
         [".sqp-condition-item.selected", "background-color: var(--inet-list-selected-bg-color)"],
         [".sqp-condition-empty-state", "display: flex; align-items: center; gap: var(--inet-space-4); " +
            "padding: 0.875rem var(--inet-space-5); font-size: var(--inet-font-size-base); " +
            "color: var(--inet-text-muted-color)"],
         [".sqp-condition-edit-hint", "color: var(--inet-primary-color); font-weight: 500"],
         [".sqp-sql-pre", "background: var(--inet-toolbar-bg-color); " +
            "border: 1px solid var(--inet-default-border-color); border-radius: var(--inet-radius-md); " +
            "font-size: 12px; line-height: 1.6; color: var(--inet-text-color); " +
            "padding: 10px var(--inet-space-5); min-height: 64px; white-space: pre-wrap; " +
            "word-break: break-all; margin: 0"],
         [".sqp-sql-textarea", "flex: 1 1 auto; min-height: 200px; resize: none; font-size: 12px; " +
            "font-family: var(--bs-font-monospace, \"SFMono-Regular\", Menlo, Consolas, monospace)"],
         [".sqp-parse-row", "display: flex; align-items: center; gap: var(--inet-space-4); flex-shrink: 0; " +
            "font-size: 12px"],
         [".sqp-status-badge", "display: inline-flex; align-items: center; font-size: 11px; font-weight: 500; " +
            "padding: var(--inet-space-1) var(--inet-space-4); border-radius: 999px; " +
            "color: var(--inet-text-muted-color); background: var(--inet-ui-neutral-hover-bg-color)"],
         [".sqp-status-badge.sqp-status-badge--success",
            "color: var(--inet-success-color-dark); background: var(--inet-success-color-light)"],
         [".sqp-status-badge.sqp-status-badge--error",
            "color: var(--inet-danger-color-dark); background: var(--inet-danger-color-light)"],
         [".preview-tab-container", "display: flex; flex: 1 1 auto; min-height: 0; min-width: 0; width: 100%; " +
            "height: 100%"],
      ];

      expect(paneRules.filter(r => !isDark(r)).map(r => [r.selector, r.body])).toEqual(base);

      for(const r of paneRules.filter(isDark)) {
         expect(r.selector, `${r.selector} { ${r.body} }`).not.toContain("sqp-condition-edit-hint");
      }
   });

   it("keeps the rail, labels and warning readable", () => {
      const expectText = (fg: string, bg: string, expected: number, label: string) => {
         expect(contrast(hexOf(shellDark, fg), hexOf(shellDark, bg)), label).toBeGreaterThanOrEqual(4.5);
         expectRatio(hexOf(shellDark, fg), hexOf(shellDark, bg), expected, label);
      };

      expectText("dark-text-muted", "dark-surface-subtle", 6.03, "rail header and hint on the rail");
      expectText("dark-text-muted", "dark-surface-default", 6.64, "section labels on the dialog");
      expectText("dark-warning-text", "dark-surface-default", 9.19, "joins warning on the dialog");
   });
});
