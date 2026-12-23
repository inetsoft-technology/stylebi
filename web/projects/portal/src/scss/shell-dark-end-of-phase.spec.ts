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
 * mini-toolbar buttons take the shell's own dark toolbar tokens. Classic mini-toolbars inside
 * dashboard content keep main's light values in both shells.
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
      // the same rule keeps the classic home tile's fill (PR19a, shell-dark-classic-cues.spec.ts)
      expect(compiled.filter(r => r.selector === DARK_BAND).map(r => r.body), "the dark band")
         .toEqual(["--inet-vs-toolbar-bg-color: var(--inet-toolbar-bg-color); " +
            "--inet-navbar-home-bg-color: var(--inet-primary-color); " +
            "--inet-dialog-title-font-size: 1.3125rem;"]);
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

   it("reads a dark --inet-toolbar-bg-color on body: the classic palette block stays off the dark shell", () => {
      // the dark band resolves var(--inet-toolbar-bg-color) on body, so the classic block that sets it
      // to main's #fcfcfc must skip the dark shell, or the band goes back to #fcfcfc under white labels
      const blocks = compiled.filter(r => r.selector.endsWith("body.viz-classic") &&
         r.body.includes("--inet-toolbar-bg-color: #fcfcfc;"));
      expect(blocks.length, "the classic palette block").toBeGreaterThan(0);
      expect(blocks.map(r => r.selector), "the classic palette block's gate")
         .toEqual(blocks.map(() => ":where(:root:not(.custom-theme):not(.shell-dark)) body.viz-classic"));
   });

   it("is read by the viewer's toolbar buttons too", () => {
      const viewer = read(join(src, "app", "vsobjects", "viewer-app.component.scss"), "viewer-app.component.scss");
      expect(viewer).toMatch(/\.viewer-toolbar-btn\.icon-hover-bg:where\(:not\(:root\.custom-theme \*\)\):not\(\[disabled\]\):hover\s*\{\s*background-color:\s*var\(--inet-vs-toolbar-bg-color\);/);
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
      // the light restore, not the dark shell's content restore (the I-1 block below)
      const restores = rulesOf(css).filter(r => r.selector.endsWith(TAIL) && !r.selector.includes("html.shell-dark"));
      expect(restores, "the classic button restore").toEqual([{ selector: `${GATE} ${TAIL}`, body: BODY }]);
   });

   it("matches a classic button in the light shell and not in the dark shell", () => {
      const scoped = rulesOf(encapsulateStyle(css, "c1"))
         .filter(r => r.body === BODY && r.selector.includes(":not(.shell-dark)"));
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

describe("classic mini-toolbars in dashboard content in the dark shell (PR19, I-1)", () => {
   const scssPath = join(src, "app", "vsobjects", "objects", "mini-toolbar", "mini-toolbar.component.scss");
   const TAIL = ".mini-toolbar .mini-toolbar-container button.bg-white2";
   const BODY = "--inet-toolbar-bg-color: #fcfcfc; --inet-default-border-color: #e0e0e0;";
   // $dashboard-content in _variables.scss, which the component stylesheet does not load
   const CONTENT = ".vs-pane, .viewer-root, .wizard-preview-container .assembly-container, " +
      ".object-view .vs-object-container";
   const DARK_GATE = `:host-context(html.shell-dark:not(.custom-theme) :is(${CONTENT}))`;
   const STRIP = `<mini-toolbar _nghost-c1><div class="mini-toolbar" _ngcontent-c1>` +
      `<div class="mini-toolbar-container" _ngcontent-c1><button class="bg-white2 bd-gray" _ngcontent-c1>` +
      `</button></div></div></mini-toolbar>`;
   // where a classic strip is composed: the composer canvas, the portal viewer, an embedded chart, the
   // chart editor's object view, the wizard grid and the object wizard's preview (its strip is a sibling
   // of the preview container, outside its assembly area)
   const HOSTS: { name: string, content: boolean, html: string }[] = [
      { name: "composer canvas", content: true,
        html: `<div class="vs-pane"><editable-object-container>${STRIP}</editable-object-container></div>` },
      { name: "viewer", content: true,
        html: `<div class="viewer-root"><vs-object-container>${STRIP}</vs-object-container></div>` },
      { name: "embedded chart", content: true,
        html: `<embed-chart><div class="viewer-root vs-object-container">${STRIP}</div></embed-chart>` },
      { name: "chart editor object view", content: true,
        html: `<div class="object-view"><vs-object-view><div class="vs-object-container">${STRIP}</div>` +
           `</vs-object-view></div>` },
      { name: "wizard grid", content: false,
        html: `<vs-wizard><div class="vs-wizard-pane"><div class="vs-wizard-pane-container">` +
           `<vs-wizard-object>${STRIP}</vs-wizard-object></div></div></vs-wizard>` },
      { name: "object wizard preview", content: false,
        html: `<wizard-preview-container><div class="wizard-preview-container object-editor">` +
           `<div class="assembly-container"></div></div>${STRIP}</wizard-preview-container>` },
   ];
   let css: string;

   beforeAll(() => {
      css = compileScss(scssPath);
   }, 120000);

   it("restores main's fill and border on classic buttons inside dashboard content in the dark shell", () => {
      const restores = rulesOf(css).filter(r => r.selector.endsWith(TAIL) && r.selector.includes("html.shell-dark"));
      expect(restores, "the dark content restore").toEqual([{ selector: `${DARK_GATE} ${TAIL}`, body: BODY }]);
   });

   it("names the same content containers as $dashboard-content", () => {
      const variables = read(join(src, "scss", "_variables.scss"), "_variables.scss");
      expect(variables).toContain(`$dashboard-content: "${CONTENT}";`);
   });

   it("matches in dashboard content in the dark shell only, never in the wizard pane", () => {
      const scoped = rulesOf(encapsulateStyle(css, "c1")).filter(r => r.body === BODY);
      const light = scoped.filter(r => r.selector.includes(":not(.shell-dark)"));
      const dark = scoped.filter(r => r.selector.includes("html.shell-dark"));
      expect(light.length, "the light restore").toBe(1);
      expect(dark.length, "the dark content restore").toBe(1);
      expect(scoped.length).toBe(2);

      const root = document.documentElement;
      const shells: { name: string, classes: string[] }[] = [
         { name: "light", classes: [] },
         { name: "dark", classes: ["shell-dark"] },
         { name: "themed light", classes: ["custom-theme"] },
         { name: "themed dark", classes: ["shell-dark", "custom-theme"] },
      ];

      try {
         for(const host of HOSTS) {
            const wrapper = document.createElement("div");
            wrapper.innerHTML = host.html;
            document.body.appendChild(wrapper);
            const button = wrapper.querySelector("button");

            try {
               for(const shell of shells) {
                  root.classList.remove("shell-dark", "custom-theme");
                  root.classList.add(...shell.classes);
                  const what = `${host.name}, ${shell.name} shell`;
                  // the light restore is unchanged: every classic strip in the light shell
                  expect(button.matches(light[0].selector), `${what}: light restore`).toBe(shell.name === "light");
                  expect(button.matches(dark[0].selector), `${what}: dark content restore`)
                     .toBe(shell.name === "dark" && host.content);
               }
            }
            finally {
               wrapper.remove();
            }
         }
      }
      finally {
         root.classList.remove("shell-dark", "custom-theme");
      }
   });
});
