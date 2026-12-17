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
      expect(ruleFrom(css, ".nav-tabs .nav-link:not(.active):hover {").replace(/\s+/g, " "))
         .toBe(".nav-tabs .nav-link:not(.active):hover { " +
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

   it("B3: hovering an inactive tab shows the neutral fill and the default text colour", () => {
      const hover = rule(".nav-link:not(.active):hover");

      expect(hover).toMatch(/background-color: var\(--inet-ui-neutral-hover-bg-color\);/);
      expect(hover).toMatch(/color: var\(--inet-text-color\);/);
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
