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
 * The modern worksheet graph canvas (Feature #85795): every rule of _ws-graph-modern.scss is gated
 * to the modern shell without a custom theme and scoped to the worksheet graph pane.
 */
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const MODERN = ":where(:root:not(.custom-theme)) body.viz-shell .ws-assembly-graph-pane";
const DARK = ":where(:root.shell-dark:not(.custom-theme)) body.viz-shell .ws-assembly-graph-pane";
const NODE = `${MODERN} .ws-graph-thumbnail.ws-assembly-graph-element`;

let css: string;
let rules: {selectors: string[], body: string, index: number}[];

beforeAll(() => {
   const web = join(__dirname, "..", "..", "..", "..");
   css = execFileSync(execPath, [
      join(web, "node_modules", "sass", "sass.js"), "--no-source-map",
      join(__dirname, "_ws-graph-modern.scss"),
   ], { encoding: "utf-8" }).replace(/\/\*[\s\S]*?\*\//g, "");
   // the innermost blocks; a comma inside :is() does not split a selector list
   rules = [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map(m => ({
      selectors: m[1].trim().split(/,\s*(?![^()]*\))/).map(s => s.replace(/\s+/g, " ").trim()),
      body: m[2].replace(/\s+/g, " ").trim(),
      index: m.index
   }));
}, 60000);

const bodyOf = (selector: string): string => {
   const found = rules.filter(r => r.selectors.includes(selector));
   expect(found.length, selector).toBeGreaterThan(0);
   return found.map(r => r.body).join(" ");
};

describe("modern worksheet graph canvas styles (Feature #85795)", () => {
   it("gates and scopes every rule (criteria 20, 21)", () => {
      expect(rules.length).toBeGreaterThan(30);

      for(const selector of rules.flatMap(r => r.selectors)) {
         expect(selector.startsWith(MODERN) || selector.startsWith(DARK), selector).toBe(true);
      }
   });

   it("is loaded after the dark shell rules", () => {
      const global = readFileSync(join(__dirname, "..", "global.scss"), "utf-8");
      expect(global.indexOf("scss/ws-graph-modern")).toBeGreaterThan(global.indexOf("scss/shell-dark"));
   });

   it("frames the node card (criterion 1)", () => {
      const body = bodyOf(NODE);
      expect(body).toContain("border: 1px solid var(--inet-shell-border-control);");
      expect(body).toContain("border-radius: var(--inet-radius-lg);");
      expect(body).toContain("box-shadow: none;");
   });

   it("keeps the selected ring while hovered (criterion 7)", () => {
      expect(bodyOf(`${NODE}.ws-assembly-graph-element--selected:hover`))
         .toContain("0 0 0 1px var(--inet-graph-endpoint-color), var(--inet-shadow-medium)");
   });

   it("writes the forced-colours outline before the focus outline (criteria 8, 19)", () => {
      expect(bodyOf(`${NODE}:focus-visible`))
         .toBe("outline: 2px solid var(--inet-focus-ring-color); outline-offset: 3px;");
      expect(css.indexOf("forced-colors: active")).toBeGreaterThan(0);
      expect(css.indexOf("forced-colors: active")).toBeLessThan(css.indexOf(":focus-visible"));
   });

   it("moves the handles out: left and top 2px, right and bottom 4px (criterion 12)", () => {
      expect(bodyOf(`${MODERN} .table-endpoint-left`)).toBe("margin-left: -2px;");
      expect(bodyOf(`${MODERN} .table-endpoint-top`)).toBe("margin-top: -2px;");
      expect(bodyOf(`${MODERN} .table-endpoint-right`)).toBe("margin-left: 4px;");
      expect(bodyOf(`${MODERN} .table-endpoint-bottom`)).toBe("margin-top: 4px;");
   });

   it("draws an unbroken hollow dot (criterion 15)", () => {
      const body = bodyOf(`${MODERN} .ws-assembly-connector-endpoint circle`);
      expect(body).toContain("r: 4.25px;");
      expect(body).toContain("stroke-width: 1.5px;");
      expect(body).toContain("stroke-dasharray: none;");
   });

   it("uses the warning token in light and today's orange in dark (criterion 17)", () => {
      expect(bodyOf(MODERN)).toContain("--inet-graph-connection-warning-color: var(--inet-warning-color);");
      expect(bodyOf(DARK)).toContain("--inet-graph-connection-warning-color: #EEA555;");
   });
});
