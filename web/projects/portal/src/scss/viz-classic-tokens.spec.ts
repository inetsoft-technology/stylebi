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
      expect(block).toMatch(/--inet-button-secondary-bg-color:\s*#105e5a/);
      expect(block).toMatch(/--inet-button-secondary-hover-bg-color:\s*#0a3d3b/);
      expect(block).toMatch(/--inet-button-default-bg-color:\s*transparent/);
      expect(block).toMatch(/--inet-button-default-border-color:\s*#105e5a/);
      expect(block).toMatch(/--inet-button-default-hover-text-color:\s*#cdf7f6/);
      expect(block).toMatch(/--inet-button-light-hover-bg-color:\s*#e3e3e3/);
   });

   describe("control sizing (Bug #82528)", () => {
      const override = read("_bootstrap-override.scss").replace(/\r\n/g, "\n");

      // the text of the rule that opens with the selector, up to its closing brace at column 0
      const rule = (selector: string): string => {
         const start = override.indexOf("\n" + selector);
         expect(start, selector).toBeGreaterThan(-1);
         return override.slice(start, override.indexOf("\n}", start));
      };

      it("declares the gate once and exempts a modern-marked assembly", () => {
         expect(override).toContain(
            '$modern-sizing: ":where(:not(body.viz-classic *), .viz-modern, .viz-modern *)";');
      });

      it("keeps the 30px floor, padding and radius out of the ungated form-control rule", () => {
         const open = override.indexOf(".form-control, .form-control[readonly], .form-control.input-group-btn-addon,");
         const ungated = override.slice(open, override.indexOf("\n}", open));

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

   it("gives a classic danger button main's hover and leaves a themed page alone", () => {
      const override = read("_bootstrap-override.scss").replace(/\r\n/g, "\n");
      const start = override.indexOf(":where(:root:not(.custom-theme)) body.viz-classic .btn.btn-danger");

      expect(start).toBeGreaterThan(-1);
      expect(override.slice(start, start + 600))
         .toMatch(/color: var\(--inet-danger-color-dark\);\s+background-color: var\(--inet-danger-color\)/);
   });
});
