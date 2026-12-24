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
// Feature #85352: the dark surface of a dark-marked or host-themed embedded object. The embed CSS is
// compiled as gulp makes it (gulp/elements.js): global.css concatenated, imported inside the host
// rule of elements.scss, compiled, then the "<tag> :root" and "<tag> body" replaces. jsdom cannot
// show the stylesheet, so the compiled selector text is what is asserted (criteria D1-D4, B1).
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "fs";
import { tmpdir } from "os";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const web = join(src, "..", "..", "..");
const app = join(src, "app");

const read = (path: string): string => {
   expect(existsSync(path), `not found: ${path}`).toBe(true);
   return readFileSync(path, "utf-8");
};

const compileScss = (scssPath: string, loadPaths: string[] = [web, join(web, "node_modules")]): string =>
   execFileSync(execPath, [
      join(web, "node_modules", "sass", "sass.js"),
      ...loadPaths.map(p => `--load-path=${p}`),
      "--no-source-map",
      "--quiet",
      scssPath,
   ], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");

const TAGS = ["inetsoft-chart", "inetsoft-crosstab", "inetsoft-table",
   "inetsoft-gauge", "inetsoft-text", "inetsoft-image"];

interface Rule { selector: string; body: string; }

const rulesOf = (css: string): Rule[] => [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map(m => ({
   // sass writes an attribute value that is a plain identifier without its quotes
   selector: m[1].replace(/\s+/g, " ").replace(/\[theme="dark" i\]/g, "[theme=dark i]").trim(),
   body: m[2].replace(/\s+/g, " ").trim()
}));

// the selectors of one rule, split on top-level commas
const selectorsOf = (rule: Rule): string[] => rule.selector.split(/,(?![^\[]*\])/).map(s => s.trim());

// (ids, classes+attributes+pseudo-classes, types) of a compound-selector chain without :is/:where
const specificity = (selector: string): [number, number, number] => {
   // :not(:where(x)) counts as nothing: the argument of :where has zero specificity
   selector = selector.replace(/:not\(:where\([^)]*\)\)/g, "");
   const ids = (selector.match(/#[\w-]+/g) ?? []).length;
   const classes = (selector.match(/\.[\w-]+|\[[^\]]+\]/g) ?? []).length;
   const types = (selector.replace(/\[[^\]]*\]/g, "").match(/(^|[\s>+~])[a-z][\w-]*/g) ?? []).length;
   return [ids, classes, types];
};

describe("embed dark surface (#85352)", () => {
   let elementsCss: string;
   let themeable: string;

   beforeAll(() => {
      const globalCss = compileScss(join(src, "global.scss"));
      const tmp = mkdtempSync(join(tmpdir(), "embed-dark-"));

      try {
         const dir = join(tmp, "target", "generated-resources", "gulp", "inetsoft", "web", "resources", "elements");
         mkdirSync(dir, { recursive: true });
         writeFileSync(join(dir, "_concat-elements.scss"),
            globalCss.replace(/(@font-face[^}]*})/g, "@at-root{$1}"));
         elementsCss = TAGS.reduce(
            (css, tag) => css.replaceAll(`${tag} :root`, tag).replaceAll(`${tag} body`, tag),
            compileScss(join(src, "elements.scss"), [tmp, web, join(web, "node_modules")]));
      }
      finally {
         rmSync(tmp, { recursive: true, force: true });
      }

      themeable = read(join(__dirname, "_themeable.scss"));
   }, 300000);

   const selectorRule = (selector: string): Rule | undefined =>
      rulesOf(elementsCss).find(r => selectorsOf(r).includes(selector));

   it.each(TAGS)("D1: %s gets the mark selector, scoped under the tag", (tag) => {
      const rule = selectorRule(`${tag} .viewer-container.viz-modern.viz-dark`);

      expect(rule, "the mark rule in elements.css").toBeDefined();
      expect(rule!.body).toContain("background-color: var(--inet-viz-paper-dark)");
      expect(rule!.body).toContain("color-scheme: dark");
      expect(rule!.body).not.toContain("!important");
   });

   it.each(TAGS)("D2/B1: %s gets the attribute selector as a host selector, not a tag inside a tag", (tag) => {
      const rule = selectorRule(`${tag}[theme=dark i]:not(:where([theme-ignored])) .viewer-container`);

      expect(rule, "the attribute rule in elements.css").toBeDefined();
      expect(rule!.body).toContain("background-color: var(--inet-viz-paper-dark)");
      expect(rule!.body).toContain("color-scheme: dark");
      expect(rule!.body).not.toContain("!important");
   });

   it("8a: the attribute rule stops matching once the host carries theme-ignored; a change clears it", () => {
      const tag = "inetsoft-table";
      const css = `${tag}[theme=dark i]:not(:where([theme-ignored])) .viewer-container`;
      const host = document.createElement(tag);
      const inner = document.createElement("div");
      inner.className = "viewer-container";
      host.appendChild(inner);
      document.body.appendChild(host);

      try {
         host.setAttribute("theme", "dark");
         expect(inner.matches(css)).toBe(true);
         host.setAttribute("theme-ignored", "");
         expect(inner.matches(css)).toBe(false);
         host.removeAttribute("theme-ignored");
         expect(inner.matches(css)).toBe(true);
         host.setAttribute("theme", "DARK");
         expect(inner.matches(css)).toBe(true);
         host.setAttribute("theme", "light");
         expect(inner.matches(css)).toBe(false);
      }
      finally {
         host.remove();
      }
   });

   it.each(TAGS)("4g: %s error text on the dark surface is #F2A3A3, 8.6:1 on #1C1B1F (needs 4.5:1)", (tag) => {
      const lum = (hex: string) => {
         const c = [0, 2, 4].map(i => parseInt(hex.substr(i, 2), 16) / 255)
            .map(x => x <= 0.03928 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4));
         return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
      };
      const ratio = (a: string, b: string) => {
         const [hi, lo] = [lum(a), lum(b)].sort((x, y) => y - x);
         return (hi + 0.05) / (lo + 0.05);
      };
      expect(ratio("F2A3A3", "1C1B1F")).toBeGreaterThanOrEqual(4.5);

      const mark = selectorRule(`${tag} .viewer-container.viz-modern.viz-dark .txt-danger`);
      const attr = selectorRule(`${tag}[theme=dark i]:not(:where([theme-ignored])) .viewer-container .txt-danger`);
            expect(mark, "mark rule").toBeDefined();
      expect(attr, "attribute rule").toBeDefined();
      expect(mark!.body.toLowerCase()).toContain("color: var(--inet-dark-danger-text-color, #f2a3a3)");
      expect(attr!.body.toLowerCase()).toContain("color: var(--inet-dark-danger-text-color, #f2a3a3)");

      // the light surface is not touched
      expect(rulesOf(elementsCss).flatMap(selectorsOf)
         .filter(sel => sel.includes(".txt-danger") && sel.startsWith(tag + " ")
            && !sel.includes("viz-dark") && !sel.includes("theme=dark")
            && sel.includes(".viewer-container"))).toEqual([]);
   });

   it("B1: no compiled selector nests one embed tag inside another", () => {
      const nested = rulesOf(elementsCss).flatMap(selectorsOf)
         .filter(s => TAGS.some(a => TAGS.some(b => new RegExp(`${a}(\\[[^\\]]*\\])? ${b}\\[theme`).test(s))));
      expect(nested).toEqual([]);
   });

   it("D3: specificity - existing (0,1,1), attribute (0,2,1), mark (0,3,1)", () => {
      const tag = "inetsoft-table";
      expect(specificity(`${tag} .viewer-container`)).toEqual([0, 1, 1]);
      expect(specificity(`${tag}[theme="dark" i]:not(:where([theme-ignored])) .viewer-container`)).toEqual([0, 2, 1]);
      expect(specificity(`${tag} .viewer-container.viz-modern.viz-dark`)).toEqual([0, 3, 1]);

      // and the rule they beat is the one that paints the light canvas under the tag
      const base = selectorRule(`${tag} .viewer-container`);
      expect(base, "the existing viewer-container rule").toBeDefined();
      expect(base!.body).toContain("background-color: var(--inet-portal-main-panel-bg-color)");
   });

   it("D4: the surface is the viz paper token, never the shell canvas", () => {
      const rule = themeable.slice(themeable.indexOf(".viewer-container.viz-modern.viz-dark {"));
      const body = rule.slice(0, rule.indexOf("}"));

      expect(body).toContain("var(--inet-viz-paper-dark)");
      expect(body).not.toContain("--inet-shell-surface-canvas");

      const elements = read(join(src, "elements.scss"));
      const attr = elements.slice(elements.indexOf('&[theme="dark" i]:not(:where([theme-ignored])) .viewer-container {'));
      expect(attr.slice(0, attr.indexOf("}"))).not.toContain("--inet-shell-surface-canvas");
      expect(attr.slice(0, attr.indexOf("}"))).toContain("var(--inet-viz-paper-dark)");
   });

   it("C15: the dark surface follows the mark, not a custom theme: no :root gate on the rule", () => {
      const rule = themeable.slice(themeable.indexOf(".viewer-container.viz-modern.viz-dark {") - 20,
         themeable.indexOf(".viewer-container.viz-modern.viz-dark {") + 10);
      expect(rule).not.toContain(":where(:root");
   });

   it("D6/17: the portal viewer's .viewer-container carries neither mark class", () => {
      const html = read(join(app, "vsobjects", "viewer-app.component.html"));
      const open = html.indexOf('class="viewer-container');
      expect(open).toBeGreaterThan(-1);
      const tag = html.slice(html.lastIndexOf("<div", open), html.indexOf(">", open));

      expect(tag).not.toMatch(/viz-modern|viz-dark/);
   });

   it("the portal bundle's rule is the same one, unscoped: it can only match a marked .viewer-container", () => {
      const globalCss = compileScss(join(src, "global.scss"));
      const rule = rulesOf(globalCss).find(r => selectorsOf(r).includes(".viewer-container.viz-modern.viz-dark"));
      expect(rule).toBeDefined();
      // the attribute rule exists only in the elements bundle
      expect(globalCss).not.toContain('[theme="dark" i]');
   });
});
