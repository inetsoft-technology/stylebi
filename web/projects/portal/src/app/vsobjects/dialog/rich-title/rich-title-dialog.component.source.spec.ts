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
 * Source guard for the dialog stylesheet, since jsdom has no layout to measure: the font pane's
 * Bootstrap row keeps no gutter in the detail pane, so its negative margins don't scroll it.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const scss = readFileSync(join(__dirname, "rich-title-dialog.component.scss"), "utf-8");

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

describe("rich-title-dialog.component.scss source guard", () => {
   it("the font pane's row has no gutter in the detail pane", () => {
      expect(rule(scss, ".rich-title-detail font-pane .row")).toMatch(/--bs-gutter-x:\s*0;/);
   });
});

describe("rich-title-dialog.component.scss narrow pane guard", () => {
   it("the font pane's row wraps and its columns take their own width", () => {
      const row = rule(scss, ".rich-title-detail font-pane .row");
      expect(row).toMatch(/flex-wrap:\s*wrap;/);
      expect(row).toMatch(/row-gap:\s*var\(--inet-space-2\);/);
      expect(row).toMatch(/>\s*\.col\s*\{\s*width:\s*auto;\s*\}/);
   });

   it("the formatting pane's popup editor shrinks to the pane", () => {
      expect(rule(scss, ".rich-title-detail formatting-pane .popup-editor__container"))
         .toMatch(/max-width:\s*100%;/);
   });
});
