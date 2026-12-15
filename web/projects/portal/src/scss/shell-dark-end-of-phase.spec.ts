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
 * Guards the end-of-phase fixes for a classic organization in the dark shell (Feature #80673, shell
 * dark phase 2, PR19). The classic restores of main's light toolbar values stay in the light shell;
 * in the dark shell the classic viewer toolbar band, its bottom rule and the classic wizard
 * mini-toolbar buttons take the shell's own dark toolbar tokens.
 */
import { encapsulateStyle } from "@angular/compiler";
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { existsSync, readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const web = join(src, "..", "..", "..");

const read = (path: string, what: string): string => {
   expect(existsSync(path), `${what} not found at ${path}`).toBe(true);
   return readFileSync(path, "utf-8");
};

// a stylesheet compiled, without comments. Compiled by the sass command line in a node child process
// (sass's JS API refuses to compile in jsdom).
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

// classes, attributes and pseudo-classes: the middle number of a selector's specificity (no ids here;
// pseudo-elements are not counted)
const specificity = (selector: string): number =>
   (selector.replace(/::[\w-]+/g, "").match(/\.[\w-]+|\[[^\]]+\]|:[\w-]+/g) || []).length;

// a selector without its :where() groups, which add nothing to specificity
const withoutWhere = (selector: string): string => {
   let out = selector;
   let i: number;

   while((i = out.indexOf(":where(")) >= 0) {
      let depth = 0;
      let j = i + ":where".length;

      for(; j < out.length; j++) {
         if(out[j] === "(") {
            depth++;
         }
         else if(out[j] === ")" && --depth === 0) {
            break;
         }
      }

      out = out.slice(0, i) + out.slice(j + 1);
   }

   return out;
};

describe("classic viewer toolbar band in the dark shell (PR19, D1)", () => {
   const LIGHT_BAND = ":where(:root:not(.custom-theme)) body.viz-classic";
   const LIGHT_RULE = ":where(:root:not(.custom-theme)) body.viz-classic .viewer-toolbar";
   const DARK_BAND = ":where(:root:not(.custom-theme)).shell-dark body.viz-classic";
   const DARK_RULE = ":where(:root:not(.custom-theme)).shell-dark body.viz-classic .viewer-toolbar";
   let compiled: Rule[];

   beforeAll(() => {
      compiled = rulesOf(compileScss(join(src, "global.scss")));
   }, 120000);

   it("keeps the light classic band and its bottom rule", () => {
      // the block itself, not its @supports companion
      const band = compiled.filter(r => r.selector === LIGHT_BAND && r.body.includes("--inet-primary-color:"));
      expect(band.length, "the light classic token block").toBe(1);
      expect(band[0].body).toContain("--inet-vs-toolbar-bg-color: #fcfcfc;");
      expect(band[0].body).toContain("--inet-primary-color: #ed711c;");

      const rule = compiled.filter(r => r.selector === LIGHT_RULE);
      expect(rule.map(r => r.body), "the light band's bottom rule").toEqual(["border-bottom-color: #e0e0e0;"]);
   });

   it("re-points the band and its bottom rule to the dark toolbar tokens in the dark shell", () => {
      expect(compiled.filter(r => r.selector === DARK_BAND).map(r => r.body), "the dark band")
         .toEqual(["--inet-vs-toolbar-bg-color: var(--inet-toolbar-bg-color);"]);
      expect(compiled.filter(r => r.selector === DARK_RULE).map(r => r.body), "the dark bottom rule")
         .toEqual(["border-bottom-color: var(--inet-default-border-color);"]);

      // they follow the light rules they override
      const lightRule = compiled.findIndex(r => r.selector === LIGHT_RULE);
      expect(compiled.findIndex(r => r.selector === DARK_BAND)).toBeGreaterThan(lightRule);
      expect(compiled.findIndex(r => r.selector === DARK_RULE)).toBeGreaterThan(lightRule);
   });

   it("outranks the light rules: (0,2,1) over (0,1,1) and (0,3,1) over (0,2,1)", () => {
      expect(specificity(withoutWhere(DARK_BAND))).toBe(2);
      expect(specificity(withoutWhere(LIGHT_BAND))).toBe(1);
      expect(specificity(withoutWhere(DARK_BAND))).toBeGreaterThan(specificity(withoutWhere(LIGHT_BAND)));
      expect(specificity(withoutWhere(DARK_RULE))).toBe(3);
      expect(specificity(withoutWhere(DARK_RULE))).toBeGreaterThan(specificity(withoutWhere(LIGHT_RULE)));
   });

   it("is read by the viewer's toolbar buttons too", () => {
      const viewer = read(join(src, "app", "vsobjects", "viewer-app.component.scss"), "viewer-app.component.scss");
      expect(viewer).toMatch(/\.viewer-toolbar-btn\.icon-hover-bg:not\(\[disabled\]\):hover\s*\{\s*background-color:\s*var\(--inet-vs-toolbar-bg-color\);/);
   });
});

describe("classic wizard mini-toolbar buttons in the dark shell (PR19, D6)", () => {
   const scssPath = join(src, "app", "vsobjects", "objects", "mini-toolbar", "mini-toolbar.component.scss");
   const TAIL = ".mini-toolbar .mini-toolbar-container button.bg-white2";
   const GATE = ":host-context(html:not(.custom-theme):not(.shell-dark))";
   const BODY = "--inet-toolbar-bg-color: #fcfcfc; --inet-default-border-color: #e0e0e0;";
   let css: string;

   beforeAll(() => {
      css = compileScss(scssPath);
   }, 120000);

   it("keeps main's fill and border on the classic buttons, gated off the dark shell", () => {
      const restores = rulesOf(css).filter(r => r.selector.endsWith(TAIL));
      expect(restores, "the classic button restore").toEqual([{ selector: `${GATE} ${TAIL}`, body: BODY }]);
   });

   it("matches a classic button in the light shell and not in the dark shell", () => {
      const scoped = rulesOf(encapsulateStyle(css, "c1")).filter(r => r.body === BODY);
      expect(scoped.length, "the encapsulated restore").toBe(1);
      const selector = scoped[0].selector;
      expect(selector.split(",").map(s => s.replace(/\s+/g, " ").trim())).toEqual([
         "html:not(.custom-theme):not(.shell-dark)[_nghost-c1] .mini-toolbar[_ngcontent-c1] " +
            ".mini-toolbar-container[_ngcontent-c1] button.bg-white2[_ngcontent-c1]",
         "html:not(.custom-theme):not(.shell-dark) [_nghost-c1] .mini-toolbar[_ngcontent-c1] " +
            ".mini-toolbar-container[_ngcontent-c1] button.bg-white2[_ngcontent-c1]",
      ]);

      const root = document.documentElement;
      const host = document.createElement("mini-toolbar");
      host.setAttribute("_nghost-c1", "");
      host.innerHTML = `<div class="mini-toolbar" _ngcontent-c1><div class="mini-toolbar-container" _ngcontent-c1>` +
         `<button class="bg-white2 bd-gray" _ngcontent-c1></button></div></div>`;
      document.body.appendChild(host);
      const button = host.querySelector("button");

      try {
         root.classList.remove("shell-dark", "custom-theme");
         expect(button.matches(selector), "light shell").toBe(true);
         root.classList.add("shell-dark");
         expect(button.matches(selector), "dark shell").toBe(false);
         root.classList.remove("shell-dark");
         root.classList.add("custom-theme");
         expect(button.matches(selector), "a themed page").toBe(false);
      }
      finally {
         root.classList.remove("shell-dark", "custom-theme");
         host.remove();
      }
   });
});
