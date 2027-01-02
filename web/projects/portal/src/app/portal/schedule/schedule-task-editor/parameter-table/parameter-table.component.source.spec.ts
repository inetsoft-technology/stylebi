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
const read = (file: string) => readFileSync(join(__dirname, file), "utf-8");
const scss = read("parameter-table.component.scss");

/** The declarations of the rule with exactly this selector, ignoring how it is formatted. */
function declarations(selector: string): string[] {
   const normalize = (text: string) => text.replace(/\s+/g, " ").trim();
   const rules = scss.replace(/\/\*[\s\S]*?\*\/|\/\/.*$/gm, "").matchAll(/([^{}]+)\{([^{}]*)\}/g);
   const rule = Array.from(rules).find(([, head]) => normalize(head) === selector);

   return rule ? rule[2].split(";").map(normalize).filter(Boolean) : [];
}

describe("parameter table row surface (#86385)", () => {
   const gate = ":host-context(body.viz-shell):host-context(html:not(.custom-theme):not(.shell-dark))";

   it("frames the table on the card colour only in the light modern look", () => {
      expect(declarations(`${gate} .parameter-table-shell`)).toEqual(expect.arrayContaining([
         "background-color: var(--inet-card-bg-color)",
         "border: 1px solid var(--inet-table-border-color)"
      ]));
      expect(declarations(".parameter-table-shell")).toEqual([]);
   });

   it("leaves the grid transparent so the frame colour shows through", () => {
      expect(declarations(".parameter-table-grid")).toContain("background-color: transparent");
   });

   it("wraps the grid in the frame", () => {
      const template = new DOMParser()
         .parseFromString(read("parameter-table.component.html"), "text/html");

      expect(template.querySelector(".parameter-table-shell > .parameter-table-grid")).not.toBeNull();
   });
});
