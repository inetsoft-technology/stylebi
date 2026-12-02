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
 * Bug #83092: the veil over a binding editor pane while a dialog from it is open. The pane is
 * appended under body by the fixed dropdown, outside every component host, so the rule must be
 * global and keyed on the body class; a component-scoped :host-context rule can never match it.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));

// a file under web/projects/portal/src
const read = (relPath: string): string => readFileSync(join(__dirname, "..", relPath), "utf-8");

describe("dropdown pane veil (Bug #83092)", () => {
   const layout = read("scss/internal/_layout.scss");

   it("is a global .viz-shell rule on the pane", () => {
      const m = layout.match(/^\.viz-shell \.dropdown-pane--behind-dialog\s*\{[\s\S]*?^\}/m);
      expect(m).not.toBeNull();
      const rule = m[0];
      expect(rule).toMatch(/position:\s*relative/);
      expect(rule).toMatch(/pointer-events:\s*none/);
      expect(rule).toMatch(/&::after\s*\{[\s\S]*content:\s*""/);
      expect(rule).toMatch(/inset:\s*0/);
      expect(rule).toContain(
         "color-mix(in srgb, var(--inet-shell-surface-default) 60%, transparent)");
   });

   it("the surface variable is declared in the light and dark shell", () => {
      expect(read("scss/_variables.scss")).toContain("--inet-shell-surface-default:");
      expect(read("scss/_shell-dark.scss")).toContain("--inet-shell-surface-default:");
   });

   it("is no longer a component-scoped rule that cannot reach a pane under body", () => {
      const comp = read("app/binding/editor/fieldmc.component.scss");
      expect(comp).not.toContain("behind-dialog");
   });
});
