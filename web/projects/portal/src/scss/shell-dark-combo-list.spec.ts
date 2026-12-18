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
 * Guards the SCSS half of Bug #82946: the combo box value list (over 500 labels) on a dark-marked
 * assembly whose format background does not cover it takes a dark surface, with dark row text, in
 * both shells, and a light modern list never takes the dark hover ink of a dark org. The component
 * binds viz-dark on the list only on that dark surface (vs-combo-box.component.spec.ts).
 */
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const shellDark = readFileSync(join(__dirname, "_shell-dark.scss"), "utf-8");
const bootstrapOverride = readFileSync(join(__dirname, "_bootstrap-override.scss"), "utf-8");
const comboScss = readFileSync(
   join(__dirname, "..", "app", "vsobjects", "objects", "combo-box", "vs-combo-box.component.scss"), "utf-8");

describe("dark combo box list styles (Bug #82946)", () => {
   const block = () => {
      // up to the first closing brace at line start; a [^}] class would stop at a #{...} interpolation
      const m = shellDark.match(/^\.vs-combo-box__list\.viz-dark\s*\{[\s\S]*?^\}/m);
      expect(m).not.toBeNull();
      return m[0];
   };

   it("declares the .vs-combo-box__list.viz-dark block outside :root.shell-dark, with a dark surface", () => {
      expect(block()).toMatch(/color-scheme:\s*dark/);
      expect(block()).toMatch(/--inet-dropdown-bg-color:\s*var\(--inet-viz-surface-dark\)/);
      expect(block()).toMatch(/(^|\n)\s*background-color:\s*var\(--inet-viz-surface-dark\)/);
   });

   it("gives the list frame the dark border, which .dropdown-pane draws from --inet-default-border-color", () => {
      expect(block()).toMatch(/--inet-default-border-color:\s*#\{\$dark-border-default\}/);
      expect(bootstrapOverride).toMatch(
         /&\.dropdown-pane,\s*&\.dropdown-menu\s*\{[^}]*border:\s*1px solid var\(--inet-default-border-color\)/);
   });

   it("gives the unselected rows the dark text, which they read from --inet-text-color", () => {
      expect(block()).toMatch(/--inet-text-color:\s*var\(--inet-viz-text-dark\)/);
      expect(comboScss).toMatch(/\.dropdown-item\s*\{[^}]*color:\s*var\(--inet-text-color\)/);
   });

   it("exempts the dark list from the dark shell's light reset", () => {
      expect(shellDark).toMatch(
         /\$content-popup-light:\s*"[^"]*\.vs-combo-box__list:not\(\.viz-dark\)[^"]*"/);
      expect(shellDark).not.toMatch(/\$content-popup-light:\s*"[^"]*\.vs-combo-box__list\s*,/);
   });

   it("pins the hover ink of a light modern list only, not of an unmarked one", () => {
      const m = comboScss.match(/^\.vs-combo-box__list\.viz-modern:not\(\.viz-dark\)\s*\{([^}]*)\}/m);

      expect(m).not.toBeNull();
      expect(m[1]).toMatch(/--inet-viz-hover-text:\s*var\(--inet-text-color\)/);
      expect(comboScss).not.toMatch(/^\.vs-combo-box__list:not\(\.viz-dark\)\s*\{/m);
   });

   it("is in the compiled global.scss, outside the shell-dark scope", () => {
      const web = join(__dirname, "..", "..", "..", "..");
      const css = execFileSync(execPath, [
         join(web, "node_modules", "sass", "sass.js"),
         `--load-path=${web}`,
         `--load-path=${join(web, "node_modules")}`,
         "--no-source-map",
         "--quiet",
         join(__dirname, "..", "global.scss"),
      ], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");
      const m = css.match(/(?:^|\n)\.vs-combo-box__list\.viz-dark\s*\{([^{}]*)\}/);

      expect(m, "no compiled dark list rule").not.toBeNull();
      expect(m[1]).toMatch(/--inet-text-color:\s*var\(--inet-viz-text-dark\)/);
      expect(m[1]).toMatch(/background-color:\s*var\(--inet-viz-surface-dark\)/);
      expect(m[1]).toMatch(/--inet-default-border-color:\s*#49454F/i);
      expect(css).toContain(":root.shell-dark :is(.vs-pane, .viewer-root, .wizard-preview-container " +
         ".assembly-container, .object-view .vs-object-container, .hidden__annotation-tooltip, " +
         ".vs-annotation__tooltip, .vs-combo-box__list:not(.viz-dark), .dropdown-datepicker:not(.viz-dark), " +
         "table-style-preview-pane .table-container, " +
         ".vs-wizard-pane :where(.wizard-object-container:not(.viz-dark)) > .object-border > *)");
   }, 60000);
});
