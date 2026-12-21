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
// forced colours turn the bar's inline backgrounds Canvas
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

interface Block {
   head: string;
   body: string;
}

const here = dirname(fileURLToPath(import.meta.url));
const scss = readFileSync(join(here, "vs-rich-title.component.scss"), "utf-8")
   .replace(/\/\*[\s\S]*?\*\//g, "").replace(/\/\/.*$/gm, "");
const norm = (text: string) => text.replace(/\s+/g, " ").trim();

// top-level blocks only
const blocks = (css: string): Block[] => {
   const out: Block[] = [];
   let start = 0;

   for(let i = 0; i < css.length; i++) {
      if(css[i] === "{") {
         let depth = 1;
         let j = i + 1;

         for(; j < css.length && depth > 0; j++) {
            if(css[j] === "{") {
               depth++;
            }
            else if(css[j] === "}") {
               depth--;
            }
         }

         out.push({ head: norm(css.substring(start, i)), body: css.substring(i + 1, j - 1) });
         i = j - 1;
         start = j;
      }
      else if(css[i] === ";") {
         start = i + 1;
      }
   }

   return out;
};

const rule = (css: string, head: string): string | null => {
   const found = blocks(css).filter(b => b.head === head);
   return found.length === 1 ? norm(found[0].body) : null;
};

const forcedColors = () => {
   const media = blocks(scss).filter(b => b.head === "@media (forced-colors: active)");
   return media.length === 1 ? media[0].body : null;
};

describe("vs-rich-title progress bar in forced-colours mode", () => {
   it("has one forced-colours block", () => {
      expect(forcedColors()).not.toBeNull();
   });

   it("frames the track with a CanvasText outline inside its own box", () => {
      expect(rule(forcedColors() ?? "", ".rich-title-progress"))
         .toBe("outline: 1px solid CanvasText; outline-offset: -1px;");
   });

   it("paints the fill Highlight over the inline colour and opts the fill out of forcing", () => {
      expect(rule(forcedColors() ?? "", ".rich-title-progress-fill"))
         .toBe("forced-color-adjust: none; background: Highlight !important;");
   });

   it("leaves the normal track and fill rules unchanged", () => {
      expect(rule(scss, ".rich-title-progress")).toBe("overflow: hidden;");
      expect(rule(scss, ".rich-title-progress-fill")).toBe("position: absolute; left: 0; top: 0;");
   });
});
