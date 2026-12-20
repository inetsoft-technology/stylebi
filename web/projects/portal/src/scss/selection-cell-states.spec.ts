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

import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { mkdtempSync, readFileSync, rmSync } from "fs";
import { tmpdir } from "os";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

// Bug #84634: the selection list and tree cell (one component, selection-list-cell.component.scss) takes a
// modern hover fill, a viewer selected overlay, a keyboard focus ring and a token baseline, each with a dark value
// and all gated on .viz-modern. Classic output must not change.

const __dirname = dirname(fileURLToPath(import.meta.url));
const web = join(__dirname, "..", "..", "..", "..");
const FILE = join(__dirname, "..", "app/vsobjects/objects/selection/selection-list-cell.component.scss");

// compiled by the sass command line (sass's JS API refuses to compile under jsdom), comments stripped
let css = "";

beforeAll(() => {
   const out = mkdtempSync(join(tmpdir(), "selection-cell-states-"));

   try {
      execFileSync(execPath, [
         join(web, "node_modules", "sass", "sass.js"),
         `--load-path=${web}`,
         `--load-path=${join(web, "node_modules")}`,
         "--no-source-map",
         "--quiet",
         `${FILE}:${join(out, "cell.css")}`,
      ], { encoding: "utf-8", maxBuffer: 16 * 1024 * 1024 });
      css = readFileSync(join(out, "cell.css"), "utf-8").replace(/\/\*[\s\S]*?\*\//g, "");
   }
   finally {
      rmSync(out, { recursive: true, force: true });
   }
}, 60000);

interface Rule {
   selectors: string[];
   body: string;
}

const rules = (): Rule[] => [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map(m => ({
   selectors: m[1].split(",").map(s => s.replace(/\s+/g, " ").trim()).filter(s => s.length > 0),
   body: m[2].replace(/\s+/g, " ").trim()
}));

// the body of the rule whose only selector is exactly `selector`
const bodyOf = (selector: string): string => {
   const r = rules().filter(x => x.selectors.length === 1 && x.selectors[0] === selector);
   expect(r.length, `rule not found: ${selector}`).toBe(1);
   return r[0].body;
};

const MODERN = ":host-context(.viz-modern) .selection-list-cell";
const DARK = ":host-context(.viz-dark) .selection-list-cell";
const HOVER = ".cell-live:not(.cell-selected):hover::before";
const SELECTED = ".cell-live.cell-selected:not(.has-format-bg)::before";

describe("selection list and tree cell states (#84634)", () => {
   it("should draw the hover fill from the modern hover token, on a non-selected live cell", () => {
      expect(bodyOf(`${MODERN}${HOVER}`)).toBe("background-color: var(--inet-viz-hover-bg-modern);");
   });

   it("should draw the selected overlay from the modern selected token, with no left bar (#84696)", () => {
      const b = bodyOf(`${MODERN}${SELECTED}`);

      expect(b).toBe("background-color: var(--inet-viz-selected-bg-modern);");
      expect(b).not.toContain("box-shadow");
   });

   it("should let a format background win: the selected overlay excludes .has-format-bg", () => {
      // the hover rule names ".cell-selected" only inside :not(), so keep the selected overlay rules
      const overlays = rules().flatMap(r => r.selectors).filter(s => /\.cell-live\.cell-selected/.test(s));

      expect(overlays.length).toBe(2);
      overlays.forEach(s => expect(s).toContain(":not(.has-format-bg)"));
   });

   it("should keep the overlay under the content: its own stacking context and a negative z-index", () => {
      expect(bodyOf(MODERN)).toContain("isolation: isolate");
      expect(bodyOf(`${MODERN}::before`)).toMatch(/inset: 0;.*z-index: -1;.*pointer-events: none/);
   });

   it("should draw a keyboard focus ring from the focus token, as a visible outline", () => {
      const b = bodyOf(`${MODERN}:focus-visible`);

      expect(b).toContain("outline: 2px solid var(--inet-viz-assembly-outline-modern)");
      expect(b).toContain("var(--inet-focus-ring-width) var(--inet-focus-ring-color)");
   });

   it("should have dark values for hover, selected and focus from the -dark tokens", () => {
      // #84652: the cell's own dark hover step, not the shared --inet-viz-hover-bg-dark
      expect(bodyOf(`${DARK}${HOVER}`)).toBe("background-color: var(--inet-viz-cell-hover-bg-dark);");
      const sel = bodyOf(`${DARK}${SELECTED}`);

      // #84680: the cell's own dark selected step, not the shared --inet-viz-selected-bg-dark
      expect(sel).toContain("background-color: var(--inet-viz-cell-selected-bg-dark)");
      expect(sel).not.toContain("var(--inet-viz-selected-bg-dark)");
      // #84696: no left bar in dark either; the checkmark and the fill are the cues
      expect(sel).toBe("background-color: var(--inet-viz-cell-selected-bg-dark);");
      expect(sel).not.toContain("box-shadow");
      expect(bodyOf(`${DARK}:focus-visible`)).toContain("outline-color: var(--inet-viz-assembly-outline-dark)");
   });

   it("should draw the bar baseline from a token in the modern look and keep today's grey for Classic", () => {
      expect(bodyOf(".selection-list-bar-baseline")).toContain("border-right: 1px solid #CFCFCF");
      expect(bodyOf(":host-context(.viz-modern) .selection-list-bar-baseline"))
         .toBe("border-right-color: var(--inet-viz-pinned-divider);");
   });

   it("should gate every new rule on .viz-modern or .viz-dark, so Classic output is unchanged", () => {
      const NEW = /cell-live|cell-selected|has-format-bg|focus-visible|::before|isolation|baseline/;
      const all = rules().filter(r => r.selectors.some(s => NEW.test(s)) || /isolation|var\(--inet-viz/.test(r.body));

      expect(all.length).toBeGreaterThan(5);
      all.forEach(r => r.selectors.forEach(s => {
         if(s === ".selection-list-bar-baseline") {
            // today's rule: its colour stays the literal grey
            expect(r.body).not.toContain("var(");
         }
         else {
            expect(s, s).toMatch(/^:host-context\(\.viz-(modern|dark)\) /);
         }
      }));
   });

   it("should not size the row from density: the model cell height drives scroll and virtual rows", () => {
      expect(css).not.toContain("--inet-viz-row-height");
      expect(css).not.toMatch(/(^|[^-])height:\s*var\(--inet-viz/);
   });

   it("should dim only the label of an excluded row, from per-theme opacity tokens (#84650)", () => {
      expect(bodyOf(`${MODERN}.cell-excluded .selection-list-cell-label`))
         .toBe("opacity: var(--inet-viz-excluded-label-opacity-modern);");
      expect(bodyOf(`${DARK}.cell-excluded .selection-list-cell-label`))
         .toBe("opacity: var(--inet-viz-excluded-label-opacity-dark);");

      // the state icon is not the label, and the overlays are not touched by the excluded class
      const excluded = rules().flatMap(r => r.selectors).filter(s => s.includes("cell-excluded"));

      expect(excluded.length).toBe(2);
      excluded.forEach(s => {
         expect(s).toMatch(/^:host-context\(\.viz-(modern|dark)\) /);
         expect(s).toMatch(/ \.selection-list-cell-label$/);
         expect(s).not.toContain("icon");
         expect(s).not.toContain("::before");
      });
   });

   it("should not paint any state by colour alone: no state rule recolours text", () => {
      rules().filter(r => /cell-selected|cell-live/.test(r.selectors.join(",")))
         .forEach(r => expect(r.body).not.toMatch(/(^|[ ;])color:/));
   });
});
