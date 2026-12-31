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
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const read = (name: string): string => readFileSync(join(__dirname, name), "utf-8").replace(/\r\n/g, "\n");
const stripComments = (css: string): string =>
   css.replace(/\/\*[\s\S]*?\*\//g, "").replace(/^\s*\/\/.*$/gm, "");

// the text from `marker` to the brace that closes the rule it opens
function ruleFrom(text: string, marker: string): string {
   const start = text.indexOf(marker);
   expect(start, marker).toBeGreaterThan(-1);
   const open = text.indexOf("{", start);
   let depth = 0;

   for(let i = open; i < text.length; i++) {
      if(text[i] === "{") {
         depth++;
      }
      else if(text[i] === "}" && --depth === 0) {
         return text.slice(start, i + 1);
      }
   }

   return text.slice(start);
}

/**
 * Bug #84399, modern look: dialog and slide-out tab bars use an underline style.
 * Source-guarded: computed styles need the compiled stylesheet in a real browser.
 */
describe("dialog tabs underline, modern shell (#84399)", () => {
   const override = read("_bootstrap-override.scss");
   const variables = read("_variables.scss");
   const gate = ".viz-shell .modal-body .nav-tabs:not(.tabs-bottom):not(.query-tabs):not(query-grouping-pane .nav-tabs)";
   const block = ruleFrom(stripComments(override), gate + " {");
   const rule = (selector: string): string => ruleFrom(block, selector + " {");

   it("H2: every new tab rule sits under the .viz-shell gate, scoped to dialogs", () => {
      expect(block.startsWith(gate + " {")).toBe(true);
      // the gate selector appears once: all other new rules are nested in it
      expect(stripComments(override).split(gate).length - 1).toBe(1);
   });

   it("H2: the base .nav-tabs / .nav-link blocks are unchanged", () => {
      const css = stripComments(override);

      expect(ruleFrom(css, ".nav-tabs {").replace(/\s+/g, " "))
         .toBe(".nav-tabs { border-bottom: 1px solid var(--inet-default-border-color); }");
      expect(ruleFrom(css, ".nav-tabs .nav-link {").replace(/\s+/g, " ")).toBe(
         ".nav-tabs .nav-link { display: flex; align-items: center; justify-content: center; " +
         "min-height: var(--inet-tab-height); font-size: var(--inet-font-size-base); " +
         "font-weight: 500; line-height: 1; }");
      expect(ruleFrom(css, ".nav-tabs .nav-item.show .nav-link, .nav-tabs .nav-link.active {")
         .replace(/\s+/g, " ")).toBe(
         ".nav-tabs .nav-item.show .nav-link, .nav-tabs .nav-link.active { " +
         "color: var(--inet-text-color); background-color: var(--inet-shell-surface-default); " +
         "border-color: var(--inet-default-border-color) var(--inet-default-border-color) " +
         "var(--inet-shell-surface-default); }");
      // behind the custom-theme gate (Feature #85031), whose braces would end the rule early
      const gated = css.replaceAll("#{$not-themed}", "<not-themed>");
      expect(ruleFrom(gated, ".nav-tabs .nav-link:not(.active)<not-themed>:hover {").replace(/\s+/g, " "))
         .toBe(".nav-tabs .nav-link:not(.active)<not-themed>:hover { " +
            "background-color: var(--inet-ui-neutral-hover-bg-color); border-color: transparent; }");
   });

   it("A1/A2: the active tab has a 2px accent underline, no box, no side or top border", () => {
      const active = rule(".nav-item.show .nav-link,\n  .nav-link.active");

      expect(active).toMatch(/border-bottom-color: var\(--inet-nav-tabs-selected-border-color\);/);
      expect(active).toMatch(/background-color: transparent;/);
      // the 2px bottom border is declared for every tab; side and top width is 0
      const link = rule(".nav-link");

      expect(link).toMatch(/border-width: 0;/);
      expect(link).toMatch(/border-bottom: 2px solid transparent;/);
      expect(link).toMatch(/border-radius: 0;/);
      expect(link).toMatch(/margin-bottom: -1px;/);
   });

   it("A3/A4: the active text is the default colour at weight 600", () => {
      const active = rule(".nav-item.show .nav-link,\n  .nav-link.active");

      expect(active).toMatch(/color: var\(--inet-text-color\);/);
      expect(active).toMatch(/font-weight: 600;/);
   });

   it("B1/B2: an inactive tab has no box and the muted text colour", () => {
      const link = rule(".nav-link");

      expect(link).toMatch(/background-color: transparent;/);
      expect(link).toMatch(/color: var\(--inet-text-muted-color\);/);
   });

   it("B3: hovering an inactive tab shows the default text colour, and the neutral fill unless themed (#85060)", () => {
      expect(rule(".nav-link:not(.active):hover").replace(/\s+/g, " "))
         .toBe(".nav-link:not(.active):hover { color: var(--inet-text-color); }");
      // behind the custom-theme gate, whose braces would end the rule early
      const gated = block.replaceAll("#{$not-themed}", "<not-themed>");
      expect(ruleFrom(gated, ".nav-link:not(.active)<not-themed>:hover {").replace(/\s+/g, " "))
         .toBe(".nav-link:not(.active)<not-themed>:hover { " +
            "background-color: var(--inet-ui-neutral-hover-bg-color); }");
   });

   it("B5: a disabled tab is dimmed so it differs from an inactive one", () => {
      expect(rule(".nav-link.disabled")).toMatch(/opacity: 0\.5;/);
   });

   it("D1/D2/E1: the height token, font size and focus ring are not touched", () => {
      expect(block).not.toMatch(/min-height|font-size|line-height|height:/);
      expect(block).not.toMatch(/outline|box-shadow|focus/);
      expect(block).not.toMatch(/font-weight: 500/);
   });

   it("I1: the gate excludes tabs-bottom", () => {
      expect(gate).toContain(":not(.tabs-bottom)");
   });

   it("I1/I2: the gate text excludes tabs-bottom, query-tabs and the query grouping bar", () => {
      expect(gate).toContain(":not(.tabs-bottom)");
      expect(gate).toContain(":not(.query-tabs)");
      expect(gate).toContain(":not(query-grouping-pane .nav-tabs)");
   });

   describe("what the gate reaches (rendered on DOM fixtures)", () => {
      const selector = gate;
      let host: HTMLElement;

      beforeEach(() => {
         host = document.createElement("div");
         document.body.appendChild(host);
      });

      afterEach(() => {
         host.remove();
         document.body.classList.remove("viz-shell");
      });

      // a body with the shell class, a modal-body and the given markup inside it
      const bar = (shell: boolean, markup: string, wrap = (s: string) => s): HTMLElement => {
         document.body.classList.toggle("viz-shell", shell);
         host.innerHTML = '<div class="modal-body">' + wrap(markup) + "</div>";
         return host.querySelector("ul") as HTMLElement;
      };
      const reaches = (el: HTMLElement): boolean => el.matches(selector);

      it("A1/H2: a dialog ul.nav-tabs inside .modal-body matches in the shell", () => {
         expect(reaches(bar(true, '<ul class="nav-tabs"></ul>'))).toBe(true);
      });

      it("H1/H2: without .viz-shell nothing matches", () => {
         expect(reaches(bar(false, '<ul class="nav-tabs"></ul>'))).toBe(false);
      });

      it("I1: a tabs-bottom bar does not match", () => {
         expect(reaches(bar(true, '<ul class="nav nav-tabs tabs-bottom"></ul>'))).toBe(false);
      });

      it("I2: Database Query's ul.query-tabs inside .modal-body does not match", () => {
         expect(reaches(bar(true, '<ul class="nav-tabs query-tabs"></ul>'))).toBe(false);
      });

      it("I2: the query grouping-pane bar inside .modal-body does not match", () => {
         const el = bar(true, '<ul class="nav-tabs"></ul>',
            (s) => "<query-grouping-pane><div>" + s + "</div></query-grouping-pane>");

         expect(reaches(el)).toBe(false);
      });

      it("I2: a page bar outside any .modal-body does not match", () => {
         document.body.classList.add("viz-shell");
         host.innerHTML = '<ul class="nav-tabs"></ul>';

         expect(reaches(host.querySelector("ul") as HTMLElement)).toBe(false);
      });
   });

   it("J1: the --inet-nav-tabs-* tokens keep their declarations", () => {
      expect(variables).toMatch(/--inet-nav-tabs-text-color: var\(--inet-text-color\);/);
      expect(variables).toMatch(/--inet-nav-tabs-bg-color: var\(--inet-shell-surface-subtle\);/);
      expect(variables).toMatch(/--inet-nav-tabs-selected-border-color: var\(--inet-primary-color\);/);
      expect(block).not.toMatch(/--inet-nav-tabs-[a-z-]+:/);
   });

   it("no hard-coded colours: existing tokens only", () => {
      expect(block).not.toMatch(/#[0-9a-f]{3,8}\b|rgba?\(|hsla?\(/i);
      const tokens = block.match(/var\(--[a-z-]+\)/g) ?? [];

      expect(tokens.length).toBeGreaterThan(0);

      for(const token of new Set(tokens)) {
         const name = token.slice(4, -1);
         expect(variables.includes(name + ":") || override.includes(name + ":"), name).toBe(true);
      }
   });
});

/**
 * Bug #84837, modern look: the Composer left panel tab bar. Source-guarded and rendered on DOM
 * fixtures; the modern rules in composer-main.component.scss are all scoped to the bar of the left
 * panel, so the dialog gate above and these rules never meet.
 */
describe("left panel tab gate (#84837)", () => {
   const scss = stripComments(read("../app/composer/gui/composer-main.component.scss"));
   const MODERN = ":host-context(body.viz-shell):host-context(html:not(.custom-theme)) {";
   // the modern block follows the unconditional .tabs-bottom-split rules (the 44px band has the same gate)
   const modern = ruleFrom(scss.slice(scss.indexOf(".tabs-bottom-split > li > a {")), MODERN);
   const BAR = ".component-pane-container > .composer-tab-content > ul";
   const selector = BAR;
   let host: HTMLElement;

   beforeEach(() => {
      host = document.createElement("div");
      document.body.appendChild(host);
   });

   afterEach(() => host.remove());

   it("every modern tab rule is scoped to the left panel bar", () => {
      const rules = Array.from(modern.matchAll(/^ {2}(\S[^{\n]*)\{/gm)).map(m => m[1].trim());

      expect(rules.length).toBeGreaterThan(0);

      for(const rule of rules) {
         expect(rule.startsWith(".component-pane-container > .composer-tab-content"), rule).toBe(true);
      }

      expect(modern).toContain(BAR + " {");
   });

   it("the specificity chain of the candidate is not shipped", () => {
      expect(scss).not.toMatch(/:not\(\.b[1-5]\)/);
   });

   it("the old bottom bar rules apply only outside the modern gate", () => {
      const old = ruleFrom(scss, ":host-context(body:not(.viz-shell)),");

      expect(old).toContain(":host-context(html.custom-theme)");
      expect(old).toMatch(/padding-bottom: 33px;/);
      expect(old).toMatch(/padding-left: 3px;/);
      // the unconditional rules keep neither the padding nor the link padding
      const unconditional = ruleFrom(scss, ".component-pane-container > .composer-tab-content {");
      expect(unconditional).not.toMatch(/padding/);
   });

   it("the Classic base rule is unconditional and the modern rule overrides it", () => {
      const base = ruleFrom(scss, BAR + ".tabs-bottom-split {");

      expect(base.replace(/\s+/g, " ")).toBe(
         BAR + ".tabs-bottom-split { position: absolute; bottom: 0; left: 0; right: 0; }");
      expect(ruleFrom(modern, BAR + " {")).toMatch(/top: 0;\s+bottom: auto;/);
   });

   it("the link is a block container so that text-overflow paints an ellipsis (BLK1)", () => {
      const link = ruleFrom(modern, "> li.nav-item > a.nav-link {");

      expect(link).toMatch(/display: block;/);
      expect(link).not.toMatch(/display: flex/);
      expect(link).toMatch(/overflow: hidden;/);
      expect(link).toMatch(/text-overflow: ellipsis;/);
      expect(link).toMatch(/line-height: 31px;/);
      expect(link).toMatch(/padding: 0 8px;/);
   });

   it("the bar reaches the left panel bar and no other tab bar", () => {
      const reaches = (markup: string, find: string): boolean => {
         host.innerHTML = markup;
         return (host.querySelector(find) as HTMLElement).matches(selector);
      };
      const left = '<div class="component-pane-container"><div class="composer-tab-content">' +
         '<ul class="nav nav-tabs tabs-bottom composer-bottom-tabs tabs-bottom-split"></ul>' +
         '<div class="composer-tab-content-body"></div></div></div>';

      // the left bar
      expect(reaches(left, "ul")).toBe(true);
      // the bottom sheet tabs (editor pane)
      expect(reaches('<div class="editor-pane-container"><div class="composer-tab-content">' +
         '<ul class="nav nav-tabs tabs-bottom composer-bottom-tabs"></ul></div></div>', "ul")).toBe(false);
      // the binding-editor tabs (Data Source, Format)
      expect(reaches('<div class="component-pane-container"><div class="composer-tab-content">' +
         '<div class="composer-tab-content-body"><div class="tab-body">' +
         '<ul class="nav nav-tabs tabs-bottom composer-bottom-tabs tabs-bottom-split"></ul>' +
         "</div></div></div></div>", "ul")).toBe(false);
      // the viewer page tabs
      expect(reaches('<div class="viewer-bottom-tabs"><div class="viewer-bottom-tabs-scroller">' +
         '<ul class="nav nav-tabs tabs-bottom"></ul></div></div>', "ul")).toBe(false);
   });

   it("the dialog gate does not reach the left bar", () => {
      document.body.classList.add("viz-shell");
      host.innerHTML = '<div class="component-pane-container"><div class="composer-tab-content">' +
         '<ul class="nav nav-tabs tabs-bottom tabs-bottom-split"></ul></div></div>';

      expect((host.querySelector("ul") as HTMLElement)
         .matches(".viz-shell .modal-body .nav-tabs:not(.tabs-bottom)")).toBe(false);
      document.body.classList.remove("viz-shell");
   });

   it("every colour is a token", () => {
      expect(modern).not.toMatch(/#[0-9a-f]{3,8}\b|rgba?\(|hsla?\(/i);
   });
});
