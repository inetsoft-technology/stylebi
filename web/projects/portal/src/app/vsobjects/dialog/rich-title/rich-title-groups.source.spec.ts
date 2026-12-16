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

/**
 * Source guard for the shared group stylesheet, since jsdom has no layout to measure: group
 * headings read as the context menu's, and nested settings hang on a rail.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const scss = readFileSync(join(__dirname, "rich-title-groups.scss"), "utf-8");

// the declarations of the first rule whose selector contains the text
function rule(source: string, selector: string): string {
   const at = source.indexOf(selector);
   expect(at).toBeGreaterThan(-1);
   let depth = 0;

   for(let i = source.indexOf("{", at), start = i; i < source.length; i++) {
      if(source[i] == "{") {
         depth++;
      }
      else if(source[i] == "}" && --depth == 0) {
         return source.substring(start, i + 1);
      }
   }

   return "";
}

describe("rich-title-groups.scss source guard", () => {
   it("a group heading copies the context menu's group heading", () => {
      const heading = rule(scss, ".rich-title-group-heading");
      expect(heading).toMatch(/font-size:\s*0\.75em;/);
      expect(heading).toMatch(/font-weight:\s*600;/);
      expect(heading).toMatch(/text-transform:\s*uppercase;/);
      expect(heading).toMatch(/opacity:\s*0\.6;/);
   });

   it("a nested block hangs on a rail at its left", () => {
      expect(rule(scss, ".rich-title-kids")).toMatch(/border-left:\s*2px solid var\(--inet-default-border-color\);/);
   });

   // the check box row is a nowrap flex line, so an inline reason would widen it
   it("a reason in a check box's row wraps to its own line", () => {
      expect(rule(scss, ".form-check:has(> .rich-title-why)")).toMatch(/flex-wrap:\s*wrap;/);
      expect(rule(scss, ".form-check > .rich-title-why")).toMatch(/flex-basis:\s*100%;/);
   });
});
