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
 * The touch kebab of an anchored strip under the modern look (Bug #84835). Under a coarse pointer
 * the strip is as tall as the touch floor (44px) while getToolbarTop centres a 26px strip on the
 * lane, so the kebab hung 9px below the lane centre, and the modern container rule's 30px button
 * min-width beat the 44px floor, leaving it 38px wide. Source-text check of the two rules; the
 * measured result (44 x 44, centre equal to the lane centre at Dense, Compact and Comfortable) is
 * in the pull request.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const scss = readFileSync(join(__dirname, "mini-toolbar.component.scss"), "utf-8")
   .replace(/\r\n/g, "\n");

// the body of the (pointer: coarse) block that carries the touch floor, to its closing brace
function coarseBlock(): string {
   const start = scss.indexOf("// Coarse pointer: the kebab takes the hit-target floor");
   const open = scss.indexOf("@media (pointer: coarse) {", start);
   let depth = 0;

   for(let i = scss.indexOf("{", open); i < scss.length; i++) {
      if(scss[i] === "{") {
         depth++;
      }
      else if(scss[i] === "}" && --depth === 0) {
         return scss.substring(open, i + 1);
      }
   }

   return "";
}

describe("mini-toolbar touch kebab (#84835)", () => {
   const block = coarseBlock();

   it("finds the coarse-pointer block", () => {
      expect(block).toContain("min-height: var(--inet-control-height-touch);");
   });

   it("repeats the 44px width floor at the specificity of the modern 30px button rule", () => {
      expect(block).toMatch(
         /:host-context\(\.viz-modern\) \.mini-toolbar--anchored:not\(\.hidden-mini-toolbar\) \.mini-toolbar-container \.mini-toolbar-kebab \{\s*min-width: var\(--inet-control-height-touch\);\s*\}/);
   });

   it("lifts the strip by half of (touch floor - strip control height) so the kebab centres on the lane", () => {
      expect(block).toMatch(
         /:host-context\(\.viz-modern\) \.mini-toolbar--anchored:not\(\.hidden-mini-toolbar\) \.mini-toolbar-container \{\s*margin-top: calc\(\(var\(--mini-toolbar-ctl, 26px\) - var\(--inet-control-height-touch\)\) \/ 2\);\s*\}/);
   });

   it("does not move the strip of a fine pointer", () => {
      const outside = scss.replace(block, "");

      expect(outside).not.toContain("margin-top: calc((var(--mini-toolbar-ctl");
   });
});
