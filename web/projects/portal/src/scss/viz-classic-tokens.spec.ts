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
