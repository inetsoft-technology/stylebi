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

/**
 * Bug #74727: the AI assistant title bar stayed white under a dark portal theme because
 * .bg-white2 is a build-time literal. jsdom does not resolve var(), so this checks the sources.
 */
describe("AI assistant panel header theme (Bug #74727)", () => {
   const projects = join(dirname(fileURLToPath(import.meta.url)), "..", "..", "..");
   const read = (...path: string[]) => readFileSync(join(projects, ...path), "utf8");

   it("paints the header from the portal side panel colour", () => {
      const rule = /\nai-assistant-panel \.panel-header\.bg-white2 \{\s*background-color: var\(--inet-portal-side-panel-bg-color\);\s*\}/;

      expect(read("portal", "src", "scss", "_themeable.scss")).toMatch(rule);
      expect(read("shared", "ai-assistant", "ai-assistant-panel.component.html"))
         .toContain("class=\"panel-header bg-white2\"");
   });

   // main's light default equals .bg-white2. On this shell it does not: the side panel token is
   // the subtle surface, and the header follows it like every other side panel (#74727, #80673)
   it("takes the shell's side panel surface as its light default", () => {
      expect(read("portal", "src", "scss", "_variables.scss")).toContain(
         "--inet-portal-side-panel-bg-color: var(--inet-side-panel-bg-color, var(--inet-shell-surface-subtle));");
   });
});
