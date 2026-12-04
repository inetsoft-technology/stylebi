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

import { encapsulateStyle, parseTemplate } from "@angular/compiler";
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { mkdtempSync, readdirSync, readFileSync, rmSync, statSync } from "fs";
import { tmpdir } from "os";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

// On a dark dashboard the composer pane carries one signal, the class composer-surface--dark, bound from the
// dashboard's guide-line colour on #vsPane. The partial _composer-follow-dashboard.scss reads it, and every
// rule there is gated and scoped to the authoring roots. This spec guards the signal, the grid tokens and the
// host structure the line's badge rules rely on.

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const read = (...p: string[]) => readFileSync(join(...p), "utf-8");

function scssFiles(dir: string): string[] {
   return readdirSync(dir).flatMap(name => {
      const p = join(dir, name);
      return statSync(p).isDirectory() ? scssFiles(p) : p.endsWith(".scss") ? [p] : [];
   });
}

// the block that starts at the first match of `start` and ends at its matching brace
function block(text: string, start: RegExp): string {
   const i = text.search(start);

   // a missing anchor must fail the test, not hand an empty block to a not.toContain
   if(i < 0) {
      throw new Error(`anchor not found: ${start}`);
   }

   let depth = 0;

   for(let j = text.indexOf("{", i); j < text.length; j++) {
      if(text[j] === "{") {
         depth++;
      }
      else if(text[j] === "}" && --depth === 0) {
         return text.slice(i, j + 1);
      }
   }

   return text.slice(i);
}

const app = join(src, "app");
const escape = (s: string) => s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");

// component stylesheets compiled by the sass command line in a node child process (as
// shell-palette.spec.ts does: sass's JS API refuses to compile under jsdom), CSS comments stripped. One sass
// process compiles every file the specs read (sass's many-to-many form, input:output), in beforeAll: a child
// process per file inside one test can exceed vitest's default 5 s timeout on a loaded machine.
const compiled = new Map<string, string>();
const compileAll = (files: string[]): void => {
   const pending = [...new Set(files)].filter(f => !compiled.has(f));

   if(pending.length === 0) {
      return;
   }

   const web = join(src, "..", "..", "..");
   const out = mkdtempSync(join(tmpdir(), "composer-follow-"));

   try {
      execFileSync(execPath, [
         join(web, "node_modules", "sass", "sass.js"),
         `--load-path=${web}`,
         `--load-path=${join(web, "node_modules")}`,
         "--no-source-map",
         "--quiet",
         ...pending.map((f, i) => `${f}:${join(out, `${i}.css`)}`),
      ], { encoding: "utf-8", maxBuffer: 16 * 1024 * 1024 });
      pending.forEach((f, i) =>
         compiled.set(f, readFileSync(join(out, `${i}.css`), "utf-8").replace(/\/\*[\s\S]*?\*\//g, "")));
   }
   finally {
      rmSync(out, { recursive: true, force: true });
   }
};
const compile = (file: string): string => {
   compileAll([file]);
   return compiled.get(file);
};

// the stylesheet as Angular scopes it for the component (emulated encapsulation)
const encapsulated = (file: string): string => encapsulateStyle(compile(file), "c1");

// split a selector list at its top-level commas (:is() and :has() hold commas of their own)
function selectorList(text: string): string[] {
   const out: string[] = [];
   let depth = 0;
   let start = 0;

   for(let i = 0; i < text.length; i++) {
      if(text[i] === "(") {
         depth++;
      }
      else if(text[i] === ")") {
         depth--;
      }
      else if(text[i] === "," && depth === 0) {
         out.push(text.slice(start, i));
         start = i + 1;
      }
   }

   out.push(text.slice(start));
   return out.map(s => s.replace(/\s+/g, " ").trim()).filter(s => s.length > 0);
}

interface Rule {
   selectors: string[];
   body: string;
   index: number;
}

// the innermost rules of flat CSS, in source order
function rules(css: string): Rule[] {
   return [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)]
      .map(m => ({ selectors: selectorList(m[1]), body: m[2], index: m.index }));
}

// the declarations every rule naming exactly `selector` applies to it, in source order
const declarationsOf = (css: string, selector: string): string =>
   rules(css).filter(r => r.selectors.includes(selector)).map(r => r.body).join(";");

// the stylesheet text without its block and line comments
const stripComments = (text: string): string => text.replace(/\/\*[\s\S]*?\*\//g, "").replace(/\/\/.*$/mg, "");

const OVERLAY = join(__dirname, "_composer-overlay.scss");
const GLOBAL = join(src, "global.scss");
const EDITOR = join(app, "composer/gui/vs/editor");
const PANE_HTML = join(EDITOR, "viewsheet-pane.component.html");
const BINDING = `[class.composer-surface--dark]="guideLineColor === '#ffffff'"`;

// every .html file under dir
function htmlFiles(dir: string): string[] {
   return readdirSync(dir).flatMap(name => {
      const p = join(dir, name);
      return statSync(p).isDirectory() ? htmlFiles(p) : p.endsWith(".html") ? [p] : [];
   });
}

describe("composer follows the dashboard", () => {
   it("paneClassFromGuideLineColor", () => {
      const html = read(PANE_HTML);
      const tag = html.match(/<[a-z-]+\s[^>]*#vsPane[^>]*>/)?.[0];
      expect(tag, "the opening tag of #vsPane").toBeDefined();
      expect(tag, "the pane class is bound on #vsPane").toContain(BINDING);
      expect(html.split(BINDING), "bound once in the file").toHaveLength(2);
      expect(read(join(app, "composer/gui/vs/layouts/layout-pane.component.html")), "the layout pane is inside .vs-pane")
         .not.toContain("composer-surface--dark");
   });

   it("onlyOneBinding", () => {
      const texts = htmlFiles(app).map((f): [string, string] => [f, read(f)]);
      const uses = texts.filter(([, text]) => text.includes("composer-surface--dark")).map(([f]) => f);
      expect(uses, "composer-surface--dark appears in one template").toEqual([PANE_HTML]);
      expect(read(PANE_HTML).split("composer-surface--dark"), "once").toHaveLength(2);

      for(const [f, text] of texts) {
         expect(text, `${f}: no line class`).not.toContain("line-icons-position--viz-dark");
         expect(text, `${f}: no line class`).not.toContain("line-setting-icon--viz-dark");
      }
   });

   it("gridTokensInTheGatedBlock", () => {
      const text = stripComments(read(OVERLAY));
      const selector = ":root:where(:not(.custom-theme)) :is(.vs-pane, .binding-editor .object-view)";
      const region = block(text, new RegExp(String.raw`^${escape(selector)}\s*\{`, "m"));
      const all = scssFiles(src).map(f => stripComments(read(f))).join("\n");

      for(const [token, value] of [["light", "#999"], ["dark", "#FFFFFF4D"]]) {
         const name = `--inet-composer-snap-grid-${token}`;
         const declaration = new RegExp(String.raw`${escape(name)}\s*:`, "g");
         expect(all.match(declaration) ?? [], `${name}: declared once in all stylesheets`).toHaveLength(1);
         expect(region.match(new RegExp(String.raw`${escape(name)}\s*:\s*${escape(value)}\s*;`, "g")) ?? [],
            `${name}: ${value}, once in the authoring-roots block`).toHaveLength(1);
      }
   });

   it("followPartialIsImported", () => {
      const lines = read(GLOBAL).split(/\r?\n/);
      const overlay = lines.indexOf("@import './scss/composer-overlay';");
      expect(overlay, "the overlay import").toBeGreaterThan(-1);
      expect(lines[overlay + 1]).toBe("@import './scss/composer-follow-dashboard';");
   });

   // the child selectors for the line's badges need the badges to be the host's direct children
   it("lineItemsAreHostChildren", () => {
      const { nodes, errors } = parseTemplate(read(join(EDITOR, "editable-object-container.component.html")),
                                              "editable-object-container.component.html");
      expect(errors, "template parses").toBeNull();
      const name = (n: any): string => n.name ?? n.tagName ?? "";
      // an element, seen through its structural directive (*ngIf wraps it in a Template node)
      const unwrap = (n: any): any => n.constructor.name === "Template" && name(n) !== "ng-template" ? n.children[0] : n;
      const elements = (list: any[]): any[] => list.map(unwrap).filter(n => n.constructor.name === "Element");
      const classOf = (n: any): string => n.attributes.find((a: any) => a.name === "class")?.value ?? "";
      const has = (n: any, cls: string): boolean => classOf(n).split(/\s+/).includes(cls);

      const lineHost = nodes.find((n: any) => n.constructor.name === "Template" && name(n) === "ng-template"
         && n.inputs.some((i: any) => i.name === "ngIf" && String(i.value.source).includes("== 'VSLine'")));
      expect(lineHost, "the VSLine ng-template is a root node").toBeDefined();
      const kids = elements((lineHost as any).children);
      expect(kids.some(k => name(k) === "i" && has(k, "setting-icon") && has(k, "script-icon-position")),
         "the setting badge is a direct child").toBe(true);
      expect(kids.some(k => name(k) === "div" && has(k, "line-icons-position")),
         "div.line-icons-position is a direct child").toBe(true);

      const root = elements(nodes).find(n => name(n) === "div" && has(n, "object-editor") && has(n, "outline-highlight"));
      expect(root, "div.object-editor.outline-highlight is a root node").toBeDefined();
   });
});
