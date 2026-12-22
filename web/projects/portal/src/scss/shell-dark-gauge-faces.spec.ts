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
 * Guards the gauge face tiles (Feature #80673, shell dark phase 2, PR14). In the dark shell each face
 * thumbnail in Gauge Properties > General > Face sits on the page background of the dashboard the
 * gauge is on: modern light, modern dark-marked or classic. The server draws the faces with fixed
 * colours and no background, the same for every mark, so the tile is the paper the face really sits
 * on. The papers are the server's page defaults (VSObjectChromeDefaults PAGE_BG / PAGE_BG_DARK and
 * ViewsheetVSAssemblyInfo's classic #f5f5f5); this spec reads the Java so a change on either side
 * fails here. The face image is content: no rule selects it, filters it or fades it.
 */
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { existsSync, readFileSync } from "fs";
import { dirname, join, resolve } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const web = join(src, "..", "..", "..");
const repo = resolve(__dirname, "../../../../..");
const vsDialog = join(src, "app", "composer", "dialog", "vs");
const paneScssPath = join(vsDialog, "face-pane.component.scss");

const read = (path: string, what: string): string => {
   expect(existsSync(path), `${what} not found at ${path}`).toBe(true);
   return readFileSync(path, "utf-8");
};

// the component scss compiled, without comments. Compiled by the sass command line in a node child
// process (sass's JS API refuses to compile in jsdom), once, from the describe's beforeAll.
const compiledPane = (): string => execFileSync(execPath, [
   join(web, "node_modules", "sass", "sass.js"),
   `--load-path=${web}`,
   `--load-path=${join(web, "node_modules")}`,
   "--no-source-map",
   "--quiet",
   paneScssPath,
], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");

const DARK = ":host-context(.shell-dark)";
const TD = ".gauge-face-container > td";

// the three papers: selector -> the planned value
const PAPERS = {
   // Bug #84906: each paper is a --inet-viz-paper-* token (_viz-tokens.scss) that mirrors the server value
   light: { selector: `${DARK} ${TD}`, value: "#F8F7F4", token: "--inet-viz-paper-modern" },
   classic: { selector: `${DARK} .face-pane--classic ${TD}`, value: "#F5F5F5", token: "--inet-viz-paper-classic" },
   dark: { selector: `${DARK} .face-pane--dark ${TD}`, value: "#1C1B1F", token: "--inet-viz-paper-dark" },
};

// the base face-pane rules, as at the base 369343362b (the light shell compiles them unchanged)
const BASE = [
   { selector: ".face-pane", body: "max-height: 112px;" },
   { selector: ".gauge-face-container", body: "display: inline-block; margin: 3px; width: 104px; height: 104px;" },
   { selector: TD, body: "height: 100px; width: 100px; vertical-align: middle; text-align: center;" },
];

describe("gauge face tiles (PR14)", () => {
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

   // the value of a --inet-viz-paper-* token as _viz-tokens.scss declares it
   const tokenValue = (token: string): string => {
      const decl = read(join(src, "scss", "_viz-tokens.scss"), "_viz-tokens.scss")
         .match(new RegExp(`${token}:\\s*(#[0-9A-Fa-f]{6})\\s*;`));
      expect(decl, `${token} in _viz-tokens.scss`).not.toBeNull();
      return decl[1];
   };

   // the background-color of the one rule with this selector: the var() it reads
   const paperVarOf = (selector: string): string => {
      const rules = compiled.filter(r => r.selector === selector);
      expect(rules.length, `rules for ${selector}`).toBe(1);
      const m = rules[0].body.match(/^background-color: var\((--[\w-]+)\);$/);
      expect(m, `${selector} sets only a background-color token, got "${rules[0].body}"`).not.toBeNull();
      return m[1];
   };

   // the paper colour: that token's value
   const paperOf = (selector: string): string => tokenValue(paperVarOf(selector));

   it("lays each face on its dashboard's paper in the dark shell only", () => {
      for(const paper of Object.values(PAPERS)) {
         expect(paperVarOf(paper.selector), paper.selector).toBe(paper.token);
         expect(paperOf(paper.selector).toUpperCase(), paper.selector).toBe(paper.value);
      }
   });

   it("takes the papers from the server's page defaults", () => {
      const chromePath = join(repo, "core", "src", "main", "java", "inetsoft", "uql", "viewsheet",
         "internal", "VSObjectChromeDefaults.java");
      const vsInfoPath = join(repo, "core", "src", "main", "java", "inetsoft", "uql", "viewsheet",
         "internal", "ViewsheetVSAssemblyInfo.java");
      const chrome = read(chromePath, "VSObjectChromeDefaults.java");
      const vsInfo = read(vsInfoPath, "ViewsheetVSAssemblyInfo.java");

      const pageBg = chrome.match(/\bPAGE_BG\s*=\s*new Color\(0x([0-9A-Fa-f]{6})\)/);
      const pageBgDark = chrome.match(/\bPAGE_BG_DARK\s*=\s*new Color\(0x([0-9A-Fa-f]{6})\)/);
      const classic = vsInfo.match(
         /ctx\.modern\s*\?\s*VSObjectChromeDefaults\.pageBackgroundCss\(ctx\)\s*:\s*"(#[0-9A-Fa-f]{6})"/);

      expect(pageBg, "PAGE_BG in VSObjectChromeDefaults.java").not.toBeNull();
      expect(pageBgDark, "PAGE_BG_DARK in VSObjectChromeDefaults.java").not.toBeNull();
      expect(classic, "the classic page background in ViewsheetVSAssemblyInfo.java").not.toBeNull();

      expect(paperOf(PAPERS.light.selector).toUpperCase(), "PAGE_BG").toBe(`#${pageBg[1].toUpperCase()}`);
      expect(paperOf(PAPERS.dark.selector).toUpperCase(), "PAGE_BG_DARK")
         .toBe(`#${pageBgDark[1].toUpperCase()}`);
      expect(paperOf(PAPERS.classic.selector).toUpperCase(), "classic #f5f5f5")
         .toBe(classic[1].toUpperCase());
   });

   it("passes the paper from the gauge to the face pane", () => {
      const handler = read(join(src, "app", "composer", "gui", "vs", "action",
         "gauge-action-handler.directive.ts"), "gauge-action-handler.directive.ts");
      expect(handler.includes("dialog.dashboardPaper = dashboardPaper(this.model);"), "the handler sets the paper")
         .toBe(true);

      const dialogHtml = read(join(vsDialog, "gauge-property-dialog.component.html"),
         "gauge-property-dialog.component.html");
      expect(/<gauge-general-pane\b[^>]*\[dashboardPaper\]="dashboardPaper"/.test(dialogHtml),
         "the dialog binds the paper on <gauge-general-pane>").toBe(true);

      const generalHtml = read(join(vsDialog, "gauge-general-pane.component.html"),
         "gauge-general-pane.component.html");
      expect(/<face-pane\b[^>]*\[dashboardPaper\]="dashboardPaper"/.test(generalHtml),
         "the general pane binds the paper on <face-pane>").toBe(true);

      const paneHtml = read(join(vsDialog, "face-pane.component.html"), "face-pane.component.html");
      expect(paneHtml.includes(`[class.face-pane--classic]="dashboardPaper === 'classic'"`), "face-pane--classic bound")
         .toBe(true);
      expect(paneHtml.includes(`[class.face-pane--dark]="dashboardPaper === 'dark'"`), "face-pane--dark bound")
         .toBe(true);
   });

   it("keeps the base face rules and the image untouched", () => {
      const scss = read(paneScssPath, "face-pane.component.scss");
      const parts = (selector: string) => selector.split(",").map(s => s.trim());

      // the base rules, unchanged, and the only rules outside the dark shell
      const light = compiled.filter(r => !parts(r.selector).every(s => s.startsWith(`${DARK} `)));
      expect(light).toEqual(BASE);

      // no rule selects the image
      expect(compiled.filter(r => /(^|[\s>+~,(])img\b/.test(r.selector)), "rules selecting img")
         .toEqual([]);

      // nothing filters or fades anything
      for(const prop of ["filter", "mix-blend-mode", "opacity"]) {
         expect(new RegExp(`(^|[^\\w-])${prop}\\s*:`).test(scss), `${prop} in the scss`).toBe(false);
         expect(new RegExp(`(^|[^\\w-])${prop}\\s*:`).test(css), `${prop} in the compiled css`).toBe(false);
      }

      // the paper classes only inside the dark shell
      const outside = compiled.flatMap(r => parts(r.selector))
         .filter(s => s.includes("face-pane--") && !s.startsWith(`${DARK} `));
      expect(outside, "face-pane--* outside :host-context(.shell-dark)").toEqual([]);
   });

   it("marks the selected face with an orange outline and a gap in the dark shell", () => {
      const selector = `${DARK} .gauge-face-container.bd-selected`;
      const rules = compiled.filter(r => r.selector === selector);
      expect(rules.length, `rules for ${selector}`).toBe(1);
      expect(rules[0].body).toBe(
         "border-color: transparent; outline: 2px solid var(--inet-primary-color); outline-offset: 0;");

      // no other rule sets an outline; hover keeps the shared .hover-bd-selectable border
      const outlined = compiled.filter(r => /(^|[\s;])outline(-[\w-]+)?\s*:/.test(r.body));
      expect(outlined.map(r => r.selector), "rules setting outline").toEqual([selector]);

      // V9b: the outline against the dialog on both sides (the gap is the dialog), 3:1 non-text
      // (WCAG 1.4.11). The colours come from source: the primary (modern and classic) and the dark
      // dialog surface, through the custom-property chain checked below.
      const vars = read(join(src, "scss", "_variables.scss"), "_variables.scss");
      const darkScss = read(join(src, "scss", "_shell-dark.scss"), "_shell-dark.scss");
      const modern = vars.match(/^\$shell-primary:\s*(#[0-9A-Fa-f]{6});/m);
      const classic = vars.match(/body\.viz-classic \{\s*--inet-primary-color:\s*(#[0-9A-Fa-f]{6});/);
      const surface = darkScss.match(/^\$dark-surface-default:\s*(#[0-9A-Fa-f]{6});/m);
      expect(modern, "$shell-primary in _variables.scss").not.toBeNull();
      expect(classic, "the body.viz-classic --inet-primary-color in _variables.scss").not.toBeNull();
      expect(surface, "$dark-surface-default in _shell-dark.scss").not.toBeNull();

      // the chain: the primary is $shell-primary (classic overrides it), the dialog is the shell surface
      for(const link of ["$inet-orange: $shell-primary;", "--inet-primary-color: #{$inet-orange};",
         "--inet-dialog-bg-color: var(--inet-shell-surface-default);"]) {
         expect(vars.includes(link), `${link} in _variables.scss`).toBe(true);
      }
      expect(darkScss.includes("--inet-shell-surface-default: #{$dark-surface-default};"),
         "--inet-shell-surface-default: #{$dark-surface-default}; in _shell-dark.scss").toBe(true);
      // only classic content re-declares it (PR19a, K), to main's classic orange, never the shell's
      const kHead = ":where(:root:not(.custom-theme)).shell-dark body.viz-classic :is(#{$dashboard-content}, #{$annotation-tooltip}";
      const kAt = darkScss.indexOf(kHead);
      expect(kAt, "K in _shell-dark.scss").toBeGreaterThanOrEqual(0);
      const kEnd = darkScss.slice(kAt).search(/\r?\n\}\r?\n/);
      expect(kEnd, "the end of K").toBeGreaterThan(0);
      const kBlock = darkScss.slice(kAt, kAt + kEnd);
      expect([...kBlock.matchAll(/--inet-primary-color\s*:[^;]*;/g)].map(m => m[0])).toEqual(["--inet-primary-color: #ed711c;"]);
      expect(/--inet-primary-color\s*:/.test(darkScss.replace(kBlock, "")), "the dark shell keeps the primary").toBe(false);

      const dialog = surface[1].toUpperCase();
      const oranges: [string, number][] = [[modern[1].toUpperCase(), 4.96], [classic[1].toUpperCase(), 5.13]];
      for(const [orange, expected] of oranges) {
         const r = ratio(orange, dialog);
         expect(Math.abs(r - expected) <= 0.01, `${orange} on ${dialog} = ${r.toFixed(4)}, planned ${expected}`)
            .toBe(true);
         expect(r).toBeGreaterThanOrEqual(3);
      }
   });

   it("lets the face pane fit the selected outline in the dark shell", () => {
      // 120px: the last row's outline, scrolled to the end, needs 119.75px (measured live); light keeps 112px
      expect(compiled.filter(r => r.selector === `${DARK} .face-pane`))
         .toEqual([{ selector: `${DARK} .face-pane`, body: "max-height: 120px;" }]);
      expect(compiled.filter(r => r.selector === ".face-pane"))
         .toEqual([{ selector: ".face-pane", body: "max-height: 112px;" }]);
   });

   it("has exactly the dark rules PR14 plans", () => {
      const dark = compiled.filter(r => r.selector.includes("shell-dark")).map(r => r.selector);
      expect(dark).toEqual([
         PAPERS.light.selector,
         PAPERS.classic.selector,
         PAPERS.dark.selector,
         `${DARK} .gauge-face-container.bd-selected`,
         `${DARK} .face-pane`,
      ]);
   });
});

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
