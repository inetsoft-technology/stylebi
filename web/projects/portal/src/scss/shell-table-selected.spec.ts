/*!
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
 * Bug #86326: a selected table row has the same fill as a selected tree or list row. The two tokens had
 * drifted apart (#10079 moved only the list one), so the values are resolved from the compiled sheet and
 * compared. A jsdom run cannot show the cascade, so the stylesheets are read.
 */
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const web = join(__dirname, "..", "..", "..", "..");

const TABLE_SELECTED = "--inet-table-selected-bg-color";
const LIST_SELECTED = "--inet-list-selected-bg-color";
const TABLE_HOVER = "--inet-table-hover-bg-color";
const LIST_HOVER = "--inet-list-hover-bg-color";

// every rule of the compiled global sheet as [selectors, declarations], in source order
let compiled: [string[], Map<string, string>][];
const rules = (): [string[], Map<string, string>][] => {
   if(compiled == null) {
      const css = execFileSync(execPath, [
         join(web, "node_modules", "sass", "sass.js"), `--load-path=${web}`,
         `--load-path=${join(web, "node_modules")}`, "--no-source-map", "--quiet",
         join(__dirname, "..", "global.scss"),
      ], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");

      compiled = [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map(m => [
         m[1].split(";").pop().split(",").map(s => s.replace(/\s+/g, " ").trim()),
         new Map([...m[2].matchAll(/([\w-]+)\s*:\s*([^;]+?)\s*(?:;|$)/gm)].map(d => [d[1], d[2]])),
      ]);
   }

   return compiled;
};

// the root rules that match a modern, unthemed, light page; all have :root's specificity, so later wins
const MODERN_LIGHT_ROOTS = [
   ":root",
   ":root:where(:not(.custom-theme))",
   ":root:where(:has(> body.viz-shell):not(.custom-theme):not(.shell-dark))",
];

const modernLight = (token: string): string => {
   const tokens = new Map<string, string>();

   for(const [selectors, decls] of rules()) {
      if(selectors.some(s => MODERN_LIGHT_ROOTS.includes(s))) {
         decls.forEach((value, name) => tokens.set(name, value));
      }
   }

   let value = tokens.get(token);

   for(let ref = value?.match(/^var\((--[\w-]+)\)$/); ref; ref = value?.match(/^var\((--[\w-]+)\)$/)) {
      value = tokens.get(ref[1]);
   }

   expect(value, token).toMatch(/^#[0-9a-f]{6}$/i);
   return value.toUpperCase();
};

describe("table rows select like list rows (#86326)", () => {
   // one sass compile of the whole sheet, which can pass the default 5 s on a loaded machine
   beforeAll(() => { rules(); }, 60000);

   it("resolves the table and list selected tokens to one fill in the modern light look", () => {
      expect(modernLight(TABLE_SELECTED)).toBe(modernLight(LIST_SELECTED));
   });

   it("hovers a table row with the list hover, which is not the selected fill", () => {
      expect(modernLight(TABLE_HOVER)).toBe(modernLight(LIST_HOVER));
      expect(modernLight(TABLE_HOVER)).not.toBe(modernLight(TABLE_SELECTED));
   });

   // dashboard content, the dark-marked calendar and any later scope
   it.each([
      ["selected", TABLE_SELECTED, LIST_SELECTED],
      ["hover", TABLE_HOVER, LIST_HOVER],
   ])("never declares one %s token without the same value for the other", (_, tableToken, listToken) => {
      const scopes = rules().filter(([, d]) => d.has(tableToken) || d.has(listToken));
      expect(scopes.length).toBeGreaterThan(2);

      for(const [selectors, decls] of scopes) {
         const table = decls.get(tableToken);
         const list = decls.get(listToken);
         // the alias counts only where the list token is declared beside it
         expect(list != null && (table === list || table === `var(${listToken})`),
            `${selectors.join(", ")}: table ${table}, list ${list}`).toBe(true);
      }
   });

   // their hover is the default #E3E6EB, which is also the list rows' selected fill
   it.each([
      ".repository-tree-pane",
      ".binding-editor .left-container:not(.modal *)",
      ".object-wizard-pane .left-container:not(.modal *)",
      ".portal-task-list-items .data-tree-pane",
   ])("#86388 selects with a stronger fill than hover in the white left panel %s", (panel) => {
      const gate = ":where(:root:where(:has(> body.viz-shell)):not(.custom-theme):not(.shell-dark))";
      const found = rules().filter(([selectors, decls]) => decls.has(LIST_SELECTED) &&
         selectors.some(s => s.startsWith(`${gate} ${panel}:where(`)));

      expect(found, panel).toHaveLength(1);
      expect(found[0][1].get(LIST_SELECTED).toUpperCase()).toBe("#D6DAE0");
      expect(found[0][1].get(TABLE_SELECTED)).toBe(`var(${LIST_SELECTED})`);
   });

   it.each([
      ".table.table-hover tbody tr.selected > *",
      ".table.table-hover tbody tr.table-active > *",
      ".table.filters-table tbody td.selected",
   ])("keeps the selected fill under the Bootstrap hover shadow: %s", (target) => {
      const selector = `:where(:root:not(.custom-theme)) body.viz-shell ${target}`;
      const found = rules().filter(([selectors]) => selectors.includes(selector));

      expect(found, selector).toHaveLength(1);
      expect(found[0][1].get("--bs-table-bg-state")).toBe(`var(${TABLE_SELECTED})`);
   });
});
