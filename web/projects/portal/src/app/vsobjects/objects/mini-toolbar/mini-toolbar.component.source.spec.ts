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
 * Source guard for the strip's labelled chip and its reveal, since jsdom has no layout to measure:
 * the assembly-hover reveal steps the strip aside as the strip's own reveals do.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const read = (path: string) => readFileSync(join(__dirname, path), "utf-8").replace(/\r\n/g, "\n");
const scss = read("mini-toolbar.component.scss");
const html = read("mini-toolbar.component.html");
const icons = read("../../../../scss/_icons.scss");
const moving = read("../../../../scss/internal/_moving-resize.scss");

// the block of the first rule whose selector contains the text, nested rules included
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

// a block's own declarations, without its nested rules
function own(block: string): string {
   let depth = 0;
   let out = "";

   for(const ch of block.substring(1, block.length - 1)) {
      depth += ch == "{" ? 1 : 0;
      out += depth == 0 && ch != "}" ? ch : "";
      depth -= ch == "}" ? 1 : 0;
   }

   return out;
}

// a declaration's px lengths, 0 for a bare 0
function px(declarations: string, property: string): number[] {
   const m = new RegExp("(?:^|[;\\s])" + property + ":\\s*([^;]+);").exec(declarations);
   expect(m).not.toBeNull();
   return m[1].trim().split(/\s+/)
      .filter(v => /^(\d+(\.\d+)?px|0)$/.test(v))
      .map(v => parseFloat(v));
}

// the left and right of a padding or margin shorthand
function sides(values: number[]): { left: number, right: number } {
   const right = values.length > 1 ? values[1] : values[0];
   return { left: values.length > 3 ? values[3] : right, right };
}

describe("mini-toolbar.component.scss source guard", () => {
   // one icon and one label, so one gap
   it("the labelled chip holds the small icon and its label", () => {
      const at = html.indexOf("@else if(labelled(item) && !cornerKebab)");
      expect(at).toBeGreaterThan(-1);
      const chip = html.substring(at, html.indexOf("</span>\n", html.indexOf("</button>", at)));

      expect(chip).toContain("class=\"btn btn-sm mini-toolbar-chip-body mini-toolbar-chip-body-solo\"");
      expect(chip.match(/<i /g)).toHaveLength(1);
      expect(chip).toContain("[class]=\"item.icon + ' icon-size-small'\"");
      expect(chip.match(/<span class="mini-toolbar-chip-text">/g)).toHaveLength(1);
   });
});

describe("_moving-resize.scss source guard", () => {
   const reveal = () => rule(moving,
      ".vs-object-parent-container:not(.popup-showing):hover + mini-toolbar > .mini-toolbar--rich-lane");

   it("the assembly-hover and focus reveal steps the strip aside by the shift it is given", () => {
      expect(own(reveal())).toMatch(/(^|\n)\s*padding-right:\s*var\(--mini-toolbar-reveal-shift,\s*0px\);/);
   });

   it("the states popover follows the revealed strip", () => {
      expect(own(rule(reveal(), ".mini-toolbar-states {")))
         .toMatch(/right:\s*var\(--mini-toolbar-reveal-shift,\s*0px\);/);
   });

   it("reads the custom property the strip host sets", () => {
      expect(html).toContain("[style.--mini-toolbar-reveal-shift]=");
   });
});
