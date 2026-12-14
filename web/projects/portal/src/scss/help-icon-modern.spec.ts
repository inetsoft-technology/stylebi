/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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

// The help link directive puts help-question-mark-icon on every help button. Under the modern shell
// that class takes the thinner help-circle glyph; classic keeps the original.
describe("modern help icon", () => {
   const icons = readFileSync(join(__dirname, "_icons.scss"), "utf-8");
   const variables = readFileSync(
      join(__dirname, "..", "assets", "ineticons", "variables.scss"), "utf-8");

   it("swaps the glyph only under the viz-shell scope", () => {
      expect(icons).toMatch(
         /\.viz-shell \.help-question-mark-icon::before\s*\{[^}]*help-circle-icon[^}]*\}/);
      expect(icons).not.toMatch(/(^|\n)\.help-question-mark-icon::before\s*\{[^}]*help-circle/);
   });

   it("has the help-circle glyph in the icon font", () => {
      expect(variables).toMatch(/\$help-circle-icon:\s*"\\[0-9a-f]+";/);
      expect(variables).toMatch(/\$help-question-mark-icon:\s*"\\[0-9a-f]+";/);
   });
});
