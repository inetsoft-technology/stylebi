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
 * Guards the shared widgets in the dark shell (Feature #80673, shell dark phase 2, PR18): one describe
 * per widget. Every change is a dark-only rule added to an existing stylesheet, so each describe pins
 * the light rules as they are, the dark rules as planned, and that nothing added reaches the light shell.
 * The helpers below compile any scss file (or source) with the sass CLI and split the CSS into rules.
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
const projects = join(web, "projects");

const DARK = ":host-context(.shell-dark)";

interface Rule {
   selector: string;
   body: string;
}

const read = (path: string, what: string): string => {
   expect(existsSync(path), `${what} not found at ${path}`).toBe(true);
   return readFileSync(path, "utf-8");
};

// scss source compiled, without comments, by the sass command line in a node child process (sass's JS
// API refuses to compile in jsdom). loadDir resolves the source's relative imports.
const compileScssSource = (source: string, loadDir: string): string => execFileSync(execPath, [
   join(web, "node_modules", "sass", "sass.js"),
   `--load-path=${loadDir}`,
   `--load-path=${web}`,
   `--load-path=${join(web, "node_modules")}`,
   "--no-source-map",
   "--quiet",
   "--stdin",
], { input: source, encoding: "utf-8", maxBuffer: 16 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");

// a scss file compiled, without comments
const compileScss = (path: string): string => compileScssSource(read(path, path), dirname(path));

// the innermost rules of flat CSS, as (selector, declarations) in source order, whitespace collapsed.
// A selector list stays one rule (split it with selectorsOf); at-rule wrappers such as @media drop out.
const rulesOf = (css: string): Rule[] => [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map(m => ({
   selector: m[1].replace(/\s+/g, " ").trim(),
   body: m[2].replace(/\s+/g, " ").trim(),
}));

// a selector list split at its top-level commas (commas inside :where(...), :is(...) etc. stay)
const selectorsOf = (selector: string): string[] => {
   const parts: string[] = [];
   let depth = 0;
   let start = 0;

   for(let i = 0; i < selector.length; i++) {
      const c = selector[i];

      if(c === "(" || c === "[") {
         depth++;
      }
      else if(c === ")" || c === "]") {
         depth--;
      }
      else if(c === "," && depth === 0) {
         parts.push(selector.slice(start, i).trim());
         start = i + 1;
      }
   }

   parts.push(selector.slice(start).trim());
   return parts;
};

// classes, attributes and pseudo-classes: the middle number of an encapsulated selector's specificity
// (no ids here; pseudo-elements are not counted)
const specificity = (selector: string): number =>
   (selector.replace(/::[\w-]+/g, "").match(/\.[\w-]+|\[[^\]]+\]|:[\w-]+/g) || []).length;

// the rules of full that base lacks (a multiset difference, in full's order)
const addedRules = (full: Rule[], base: Rule[]): Rule[] => {
   const left = base.map(r => `${r.selector}{${r.body}}`);

   return full.filter(r => {
      const i = left.indexOf(`${r.selector}{${r.body}}`);

      if(i >= 0) {
         left.splice(i, 1);
         return false;
      }

      return true;
   });
};

// the source cut at its dark marker comment, which must occur exactly once
const cutAt = (source: string, marker: string): string => {
   expect(source.split(marker).length - 1, `the marker "${marker}"`).toBe(1);
   return source.slice(0, source.indexOf(marker));
};

describe("AI assistant panel (PR18 Task 1)", () => {
   const scssPath = join(projects, "shared", "ai-assistant", "ai-assistant-panel.component.scss");
   const MARKER = "// Dark shell (PR18):";
   let css: string;
   let compiled: Rule[];

   // the six dark rules A1-A4, order free
   const DARK_RULES: Rule[] = [
      { selector: DARK, body: "--ai-panel-background: var(--inet-main-panel-bg-color);" },
      {
         selector: `${DARK} .ai-assistant-panel.side-mode`,
         body: "border-left-color: var(--inet-default-border-color); " +
            "border-top-color: var(--inet-default-border-color); box-shadow: -4px 0 16px rgba(0, 0, 0, 0.5);",
      },
      {
         selector: `${DARK} .ai-assistant-panel.bottom-mode`,
         body: "border-top-color: var(--inet-default-border-color); box-shadow: 0 -4px 16px rgba(0, 0, 0, 0.5);",
      },
      { selector: `${DARK} .panel-header`, body: "border-bottom-color: var(--inet-default-border-color);" },
      { selector: `${DARK} .panel-action-btn:hover`, body: "background: var(--inet-overlay-hover-bg-color);" },
      { selector: `${DARK} .resize-handle:hover::after`, body: "background: var(--inet-overlay-hover-bg-color);" },
   ];

   const sorted = (rules: Rule[]): Rule[] =>
      [...rules].sort((a, b) => a.selector.localeCompare(b.selector) || a.body.localeCompare(b.body));

   beforeAll(() => {
      css = compileScss(scssPath);
      compiled = rulesOf(css);
   });

   const only = (selector: string): string => {
      const found = compiled.filter(r => r.selector === selector);
      expect(found.length, `rules for ${selector}`).toBe(1);
      return found[0].body;
   };

   it("keeps the light panel", () => {
      expect(only(":host")).toContain("--ai-panel-background: white;");
      expect(only(".ai-assistant-panel.side-mode")).toContain("border-left: 1px solid rgba(0, 0, 0, 0.12);");
      expect(only(".ai-assistant-panel.side-mode")).toContain("border-top: 1px solid rgba(0, 0, 0, 0.08);");
      expect(only(".ai-assistant-panel.side-mode")).toContain("box-shadow: -4px 0 16px rgba(0, 0, 0, 0.18);");
      expect(only(".ai-assistant-panel.bottom-mode")).toContain("box-shadow: 0 -4px 16px rgba(0, 0, 0, 0.18);");
      expect(only(".ai-assistant-panel.bottom-mode")).toContain("border-top: 1px solid rgba(0, 0, 0, 0.12);");
      expect(only(".panel-header")).toContain("border-bottom: 1px solid rgba(0, 0, 0, 0.12);");
      expect(only(".panel-action-btn:hover")).toBe("background: rgba(0, 0, 0, 0.08); opacity: 1;");
      expect(only(".resize-handle:hover::after")).toBe("background: rgba(0, 0, 0, 0.08);");
   });

   it("gives the dark shell a dark frame", () => {
      const dark = compiled.filter(r => r.selector.includes("shell-dark"));
      expect(sorted(dark), "the rules naming shell-dark").toEqual(sorted(DARK_RULES));
   });

   it("outranks the light rules once encapsulated", () => {
      const scoped = rulesOf(encapsulateStyle(css, "c"));
      expect(scoped.length, "encapsulation keeps one rule per rule").toBe(compiled.length);
      expect(scoped.map(r => r.body), "encapsulation keeps the bodies").toEqual(compiled.map(r => r.body));

      // :host-context(.shell-dark) on its own becomes the host with a .shell-dark class
      const host = scoped[compiled.findIndex(r => r.selector === DARK)];
      expect(host, "the scoped dark :host rule").toBeDefined();
      expect(selectorsOf(host.selector)).toContain(".shell-dark[_nghost-c]");
      const darkRules = compiled.filter(r => r.selector.includes("shell-dark"));
      expect(darkRules.length, "the dark rules").toBe(DARK_RULES.length);

      for(const rule of darkRules) {
         const i = compiled.indexOf(rule);
         const lightSelector = rule.selector === DARK ? ":host" : rule.selector.slice(DARK.length + 1);
         const j = compiled.findIndex(r => r.selector === lightSelector);
         expect(j, `the light rule ${lightSelector}`).toBeGreaterThanOrEqual(0);

         const lightSpec = Math.max(...selectorsOf(scoped[j].selector).map(specificity));
         const darkSelectors = selectorsOf(scoped[i].selector);

         for(const s of darkSelectors) {
            expect(s, "names .shell-dark and the host attribute").toMatch(/\.shell-dark.*\[_nghost-c\]/);
            expect(specificity(s), `${s} beats ${scoped[j].selector}`).toBeGreaterThan(lightSpec);
         }
      }
   });

   it("adds no rule outside the dark shell", () => {
      // the light set: the same source with the appended dark block cut away at its marker
      const light = rulesOf(compileScssSource(cutAt(read(scssPath, scssPath), MARKER), dirname(scssPath)));
      const added = addedRules(compiled, light);

      expect(addedRules(light, compiled), "the light rules all survive").toEqual([]);
      expect(added.length, "rules added").toBe(DARK_RULES.length);

      for(const rule of added) {
         for(const s of selectorsOf(rule.selector)) {
            expect(s, "each added selector names .shell-dark").toContain(".shell-dark");
         }
      }
   });
});
