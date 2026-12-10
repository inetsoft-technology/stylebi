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
const read = (name: string): string => readFileSync(join(__dirname, name), "utf-8");

// the rule body opens at the first brace that is not a Sass interpolation (#{)
function opening(text: string, from: number): number {
   let i = text.indexOf("{", from);

   while(i > 0 && text[i - 1] === "#") {
      i = text.indexOf("{", i + 1);
   }

   return i;
}

// the index of the brace that closes the one at `open`
function closing(text: string, open: number): number {
   let depth = 0;

   for(let i = open; i < text.length; i++) {
      if(text[i] === "{") {
         depth++;
      }
      else if(text[i] === "}" && --depth === 0) {
         return i + 1;
      }
   }

   return text.length;
}

/**
 * An organization with the Modern Visualization switch off (body.viz-classic) keeps the main
 * branch's primary orange and thin orange focus ring (Bug #82528). The rules are source-guarded,
 * since computed tokens need the compiled stylesheet in a real browser.
 */
describe("body.viz-classic tokens", () => {
   const variables = read("_variables.scss");
   const block = variables.slice(variables.indexOf(":where(:root:not(.custom-theme)) body.viz-classic {"));

   it("restores main's primary colour and the derived primary tokens", () => {
      expect(block).toMatch(/--inet-primary-color:\s*#ed711c/);
      expect(block).toMatch(/--inet-primary-color-dark:\s*#d25f11/);
      expect(block).toMatch(/--inet-button-primary-bg-color:\s*var\(--inet-primary-color\)/);
      expect(block).toMatch(/--inet-button-primary-hover-bg-color:\s*var\(--inet-primary-color-hover\)/);
   });

   it("restores main's thin primary-coloured focus ring and recomposes the ring token", () => {
      expect(block).toMatch(/--inet-focus-ring-width:\s*1px/);
      expect(block).toMatch(/--inet-focus-ring-color:\s*var\(--inet-primary-color\)/);
      expect(block).toMatch(/--inet-focus-ring:\s*0 0 0 var\(--inet-focus-ring-width\)/);
   });

   it("does not touch a themed page, and is only set for a classic organization", () => {
      expect(block.startsWith(":where(:root:not(.custom-theme)) body.viz-classic")).toBe(true);
      expect(variables).toMatch(/:where\(:root:not\(\.custom-theme\)\) body\.viz-classic/);
   });

   it("gives classic buttons the thin ring, not the 2px ring and gap", () => {
      const override = read("_bootstrap-override.scss");
      const classic = override.slice(override.lastIndexOf("body.viz-classic {"));

      expect(classic).toMatch(/\.btn-primary\s*\{[^}]*&:focus-visible\s*\{[^}]*box-shadow:\s*var\(--inet-focus-ring\)/);
   });

   it("restores main's secondary, default and light button tokens (Bug #82528)", () => {
      const start = variables.indexOf(":where(:root:not(.custom-theme):not(.shell-dark)) body.viz-classic {");
      const palette = variables.slice(start, closing(variables, variables.indexOf("{", start)));
      const primary = variables.slice(variables.indexOf(":where(:root:not(.custom-theme)) body.viz-classic {"),
         closing(variables, variables.indexOf("{", variables.indexOf(":where(:root:not(.custom-theme)) body.viz-classic {"))));

      // outside the dark shell, where the light fills would be low contrast
      expect(palette).toMatch(/--inet-button-secondary-bg-color:\s*#105e5a/);
      expect(palette).toMatch(/--inet-button-light-bg-color:\s*#fff/);
      expect(primary).not.toMatch(/--inet-button-(secondary|default|light)-/);
      expect(block).toMatch(/--inet-button-secondary-bg-color:\s*#105e5a/);
      expect(block).toMatch(/--inet-button-secondary-hover-bg-color:\s*#0a3d3b/);
      expect(block).toMatch(/--inet-button-default-bg-color:\s*transparent/);
      expect(block).toMatch(/--inet-button-default-border-color:\s*#105e5a/);
      expect(block).toMatch(/--inet-button-default-hover-text-color:\s*#cdf7f6/);
      expect(block).toMatch(/--inet-button-light-hover-bg-color:\s*#e3e3e3/);
   });

   describe("control sizing (Bug #82528)", () => {
      const override = read("_bootstrap-override.scss").replace(/\r\n/g, "\n");

      // the text of the rule that opens with the selector, up to its matching closing brace
      const rule = (selector: string): string => {
         const start = override.indexOf("\n" + selector);
         expect(start, selector).toBeGreaterThan(-1);
         return override.slice(start, closing(override, opening(override, start)));
      };

      it("declares the gate once and exempts a modern-marked assembly", () => {
         expect(override).toContain(
            '$modern-sizing: ":where(:not(body.viz-classic *), .viz-modern, .viz-modern *)";');
      });

      it("keeps the 30px floor, padding and radius out of the ungated form-control rule", () => {
         const open = override.indexOf(".form-control, .form-control[readonly], .form-control.input-group-btn-addon,");
         const ungated = override.slice(open, closing(override, opening(override, open)));

         expect(open).toBeGreaterThan(-1);
         expect(ungated).not.toMatch(/min-height|padding-inline|border-radius|height:/);
         expect(ungated).toMatch(/background-color: var\(--inet-input-bg-color\)/);
         expect(ungated).toMatch(/&:focus/);
      });

      it("puts the form-control sizing behind the gate", () => {
         const gated = rule(".form-control#{$modern-sizing}");

         expect(gated).toMatch(/\.input-group > \.input-group-btn-addon#\{\$modern-sizing\}/);
         expect(gated).toMatch(/min-height: var\(--inet-control-height-md\)/);
         expect(gated).toMatch(/padding-inline: var\(--inet-space-4\)/);
         expect(gated).toMatch(/height: var\(--inet-control-height-md\)/);
      });

      it("puts the input-group-text and primary/secondary/default button sizing behind the gate", () => {
         expect(rule(".input-group-text#{$modern-sizing}")).toMatch(/min-height: var\(--inet-control-height-md\)/);

         const btn = rule(".btn.btn-primary#{$modern-sizing}, .btn.btn-secondary#{$modern-sizing}");
         expect(btn).toMatch(/\.btn\.btn-default#\{\$modern-sizing\}/);
         expect(btn).toMatch(/padding: 0 var\(--inet-space-5\)/);
         expect(btn).toMatch(/line-height: 1;/);
         expect(override).not.toMatch(/^\.btn\.btn-primary, \.btn\.btn-secondary, \.btn\.btn-default \{/m);
      });
   });

   it("gates the floating-label control height, the input-group select and the modal padding (Bug #82528)", () => {
      const override = read("_bootstrap-override.scss").replace(/\r\n/g, "\n");

      // main's height stays in the ungated rule; the shell's is the gated one
      expect(override).toMatch(/\.form-floating \{[\s\S]*?\.form-control:not\(textarea\) \{\s*height: calc\(1\.5em \+ \.75rem \+ 2px\);/);
      expect(override).toMatch(/\.form-floating \.form-control:not\(textarea\)#\{\$modern-sizing\} \{\s*height: var\(--inet-control-height-md\);/);
      expect(override).toMatch(/^\.input-group select\.form-control:not\(\[size\]\):not\(\[multiple\]\) \{\s*height: unset;/m);
      expect(override).toMatch(/^\.input-group select\.form-control:not\(\[size\]\):not\(\[multiple\]\)#\{\$modern-sizing\} \{\s*height: var\(--inet-control-height-md\);/m);
      expect(override).toMatch(/^\.modal-header#\{\$modern-sizing\} \{\s*padding: var\(--inet-modal-header-padding\);/m);
      expect(override).toMatch(/^\.modal-body#\{\$modern-sizing\} \{\s*padding: var\(--inet-modal-body-padding\);/m);
      expect(override).toMatch(/^\.modal-footer#\{\$modern-sizing\} \{\s*padding: var\(--inet-modal-footer-padding\);/m);
   });

   it("restores main's base palette tokens outside the dark shell and themed pages (Bug #82528)", () => {
      const start = variables.indexOf(":where(:root:not(.custom-theme):not(.shell-dark)) body.viz-classic {");
      expect(start).toBeGreaterThan(-1);
      const palette = variables.slice(start, closing(variables, variables.indexOf("{", start)));

      expect(palette).toMatch(/--inet-text-color:\s*#212529/);
      expect(palette).toMatch(/--inet-input-bg-color:\s*transparent/);
      expect(palette).toMatch(/--inet-input-border-color:\s*#e0e0e0/);
      expect(palette).toMatch(/--inet-default-border-color:\s*#e0e0e0/);
      expect(palette).toMatch(/--inet-main-panel-bg-color:\s*white/);
      expect(palette).toMatch(/--inet-dialog-title-font-size:\s*1\.3125rem/);
      expect(palette).toMatch(/--inet-danger-color-light:\s*#fff3f5/);
      expect(palette).toMatch(/--inet-danger-color-dark:\s*#85646c/);
      expect(palette).toMatch(/--inet-secondary-color:\s*#105e5a/);
   });

   it("gives a classic danger button main's hover, themed or not (Bug #83155)", () => {
      const override = read("_bootstrap-override.scss").replace(/\r\n/g, "\n");
      const start = override.indexOf("\nbody.viz-classic .btn.btn-danger#{$outside-content} {");

      expect(start).toBeGreaterThan(-1);
      // no :not(.custom-theme) guard: with it a themed classic page took the shell's white-on-darker hover
      expect(override).not.toContain(":where(:root:not(.custom-theme)) body.viz-classic .btn.btn-danger");
      const rule = override.slice(start, closing(override, opening(override, start)));

      expect(rule).toMatch(/&\.focus, &:focus\s*\{/);
      expect(rule).toMatch(/color: var\(--inet-danger-color-dark\);\s+background-color: var\(--inet-danger-color\)/);
      // the shell rules stay as they were: themed pages keep the derived fill outside classic
      expect(override).toContain(":where(:root.custom-theme) .btn.btn-danger#{$outside-content}");
   });

   describe("main's corner radii (Bug #83155)", () => {
      const override = read("_bootstrap-override.scss").replace(/\r\n/g, "\n");
      const rule = (selector: string): string => {
         const start = override.indexOf("\n" + selector);
         expect(start, selector).toBeGreaterThan(-1);
         return override.slice(start, closing(override, opening(override, start)));
      };

      it("restores the four Bootstrap radius variables for a classic page, themed or not", () => {
         const start = variables.indexOf("\nbody.viz-classic {");
         expect(start).toBeGreaterThan(-1);
         const radii = variables.slice(start, closing(variables, opening(variables, start)));

         expect(radii).toMatch(/--bs-border-radius:\s*\.25rem;/);
         expect(radii).toMatch(/--bs-border-radius-sm:\s*\.25rem;/);
         expect(radii).toMatch(/--bs-border-radius-lg:\s*\.5rem;/);
         expect(radii).toMatch(/--bs-border-radius-xl:\s*1rem;/);
      });

      it("lets a modern-marked assembly keep the shell radii", () => {
         const start = variables.indexOf("\nbody.viz-classic .viz-modern {");
         expect(start).toBeGreaterThan(-1);
         const optBack = variables.slice(start, closing(variables, opening(variables, start)));

         expect(optBack).toMatch(/--bs-border-radius:\s*var\(--inet-radius-md\)/);
         expect(optBack).toMatch(/--bs-border-radius-lg:\s*var\(--inet-radius-lg\)/);
      });

      it("gates the explicit shell radii main did not have", () => {
         expect(rule(".modal-content#{$modern-sizing}")).toMatch(/border-radius: var\(--inet-radius-xl\)/);
         expect(rule(".modal-content {")).not.toMatch(/border-radius/);
         expect(override).toMatch(
            /&\.dropdown-pane#\{\$modern-sizing\},\s*&\.dropdown-menu#\{\$modern-sizing\} \{\s*border-radius: var\(--inet-radius-lg\)/);
      });

      it("gives .btn-xs main's radius, and the shell's only behind the gate", () => {
         expect(rule(".btn-xs {")).toMatch(/border-radius: 0\.2rem/);
         expect(rule(".btn-xs#{$modern-sizing}")).toMatch(/border-radius: var\(--inet-radius-sm\)/);
      });
   });

   it("gives a classic default button main's resting border (Bug #83155)", () => {
      const override = read("_bootstrap-override.scss").replace(/\r\n/g, "\n");
      const start = override.indexOf("\n:where(:root:not(.shell-dark):not(.custom-theme)) body.viz-classic .btn.btn-default {");

      // gated like the token block that sets #105e5a: a themed page has no such token
      expect(start).toBeGreaterThan(-1);
      expect(override.slice(start, closing(override, opening(override, start))))
         .toMatch(/border-color: var\(--inet-button-default-border-color\)/);
   });

   it("switches the number-stepper to main's plain number field for a classic page (Bug #83155)", () => {
      const scss = read("../app/widget/number-stepper/number-stepper.component.scss").replace(/\r\n/g, "\n");
      const start = scss.indexOf("\n:host-context(body.viz-classic) {");

      expect(start).toBeGreaterThan(-1);
      const classic = scss.slice(start, closing(scss, opening(scss, start)));

      expect(classic).toMatch(/\.ns-btn\s*\{\s*display: none;/);
      expect(classic).toMatch(/height: auto;/);
      expect(classic).toMatch(/border-radius: var\(--bs-border-radius\)/);
      expect(classic).toMatch(/\.ns-unit\s*\{\s*position: static;/);
      expect(classic).toMatch(/&:focus\s*\{\s*box-shadow: var\(--inet-focus-ring\)/);
      // the host ring is dropped as well: the input draws the focus ring
      expect(scss).toMatch(/:host-context\(body\.viz-classic\):focus-within\s*\{\s*box-shadow: none;/);
   });

   // Bug #82971
   it("gives the classic viewer's top toolbar band main's fill and border", () => {
      // a derived token resolves where it is declared, so the derived one is redeclared on body
      expect(block).toMatch(/--inet-vs-toolbar-bg-color:\s*#fcfcfc/);
      expect(variables).toMatch(
         /:where\(:root:not\(\.custom-theme\)\) body\.viz-classic \.viewer-toolbar\s*\{\s*border-bottom-color:\s*#e0e0e0/);
   });

   it("keeps main's solid-triangle select caret inside classic dashboard content only", () => {
      const override = read("internal/_html-override.scss");
      const rule = override.slice(override.indexOf(":is(.vs-pane"));
      const selector = rule.slice(0, rule.indexOf("{"));

      // the scope is the content boundary ($dashboard-content), spelled out in this file
      const boundary = variables.match(/^\$dashboard-content:\s*"([^"]+)";/m);
      expect(boundary).not.toBeNull();
      expect(selector).toContain(`:is(${boundary[1]})`);
      // modern assemblies, their trigger class and the opt-in shell select keep the epic's chevron
      expect(selector).toContain(":not(.viz-modern *)");
      expect(selector).toContain(":not(.vs-combo-box-trigger)");
      expect(selector).toContain(":not(.native-select-shell)");
      expect(rule.slice(rule.indexOf("{"), rule.indexOf("}"))).toMatch(
         /linear-gradient\(45deg, transparent 50%[^;]*linear-gradient\(135deg[^;]*;[^}]*background-size:\s*0\.5em 0\.4em/);
   });
});
