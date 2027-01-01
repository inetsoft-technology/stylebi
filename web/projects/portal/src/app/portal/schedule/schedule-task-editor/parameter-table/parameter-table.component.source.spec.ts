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
 * Source guard for #86385: in the light modern look the parameter rows sit on the card colour, so
 * hover shows; Classic, custom themes and the dark shell keep the transparent grid.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const scss = readFileSync(join(__dirname, "parameter-table.component.scss"), "utf-8")
   .replace(/\r\n/g, "\n");

describe("parameter table row surface (#86385)", () => {
   it("paints the grid with the card colour only in the light modern look", () => {
      const gate = ":host-context(body.viz-shell):host-context(html:not(.custom-theme):not(.shell-dark))";

      expect(scss).toContain(
         `${gate} .parameter-table-grid {\n    background-color: var(--inet-card-bg-color);\n}`);
   });

   it("leaves the ungated grid transparent", () => {
      expect(scss).toMatch(/\n\.parameter-table-grid \{[^}]*background-color: transparent;/);
   });
});
