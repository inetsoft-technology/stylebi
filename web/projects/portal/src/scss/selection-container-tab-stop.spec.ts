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

// Redmine 84662: a collapsed container child gets a focus ring in modern light and dark, and only
// under .viz-modern, so Classic output is unchanged.

const __dirname = dirname(fileURLToPath(import.meta.url));
const web = join(__dirname, "..", "..", "..", "..");
const FILE = join(__dirname, "..",
   "app/vsobjects/objects/selection/vs-selection-container-children.component.scss");
let css = "";

beforeAll(() => {
   const out = mkdtempSync(join(tmpdir(), "selection-container-tab-"));

   try {
      execFileSync(execPath, [
         join(web, "node_modules", "sass", "sass.js"),
         `--load-path=${web}`,
         `--load-path=${join(web, "node_modules")}`,
         "--no-source-map",
         "--quiet",
         `${FILE}:${join(out, "children.css")}`,
      ], { encoding: "utf-8", maxBuffer: 16 * 1024 * 1024 });
      css = readFileSync(join(out, "children.css"), "utf-8").replace(/\/\*[\s\S]*?\*\//g, "");
   }
   finally {
      rmSync(out, { recursive: true, force: true });
   }
}, 60000);

const bodyOf = (selector: string): string => {
   const m = [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)]
      .filter(x => x[1].split(",").map(s => s.replace(/\s+/g, " ").trim()).includes(selector));
   expect(m.length, `rule not found: ${selector}`).toBe(1);
   return m[0][2].replace(/\s+/g, " ").trim();
};

describe("selection container collapsed child Tab stop (#84662)", () => {
   const STOP = "vs-selection.kb-collapsed-stop";

   it("draws the modern focus ring inset, from the outline token", () => {
      const b = bodyOf(`:host-context(.viz-modern) ${STOP}:focus-visible`);

      expect(b).toContain("outline: 2px solid var(--inet-viz-assembly-outline-modern)");
      expect(b).toContain("outline-offset: -2px");
   });

   it("switches the ring colour in dark", () => {
      expect(bodyOf(`:host-context(.viz-dark) ${STOP}:focus-visible`))
         .toBe("outline-color: var(--inet-viz-assembly-outline-dark);");
   });

   it("applies only under .viz-modern or .viz-dark (as the cell rules), never bare", () => {
      const selectors = [...css.matchAll(/([^{}]+)\{/g)].map(m => m[1]).join(",");

      for(const s of selectors.split(",").filter(x => x.includes("kb-collapsed-stop"))) {
         expect(s).toMatch(/\.viz-(modern|dark)/);
      }
   });
});
