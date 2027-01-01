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
import { readFileSync } from "node:fs";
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

describe("selected table rows carry an accent bar (#86386)", () => {
   beforeAll(() => { rules(); }, 60000);

   const GATE = ":where(:root:not(.custom-theme)) body.viz-shell";
   const ROOT = ":root:where(:has(> body.viz-shell):not(.custom-theme))";
   const TOKEN = "--inet-table-selected-cue-color";
   const PADDING = "--inet-table-selected-cue-first-padding";
   const CELLS = [
      `${GATE} .table.table-selected-cue tbody tr.selected > :first-child`,
      `${GATE} .table.table-selected-cue.filters-table tbody td.selected`,
      `${GATE} .table-data__row.highlighted > .table-data__cell--first-column`,
   ];
   const BARS = CELLS.map(c => `${c}::before`);
   const declsOf = (selector: string) =>
      rules().filter(([selectors]) => selectors.includes(selector)).map(([, d]) => d);
   const app = (file: string) =>
      readFileSync(join(__dirname, "..", "app", file), "utf-8").replace(/\r\n/g, "\n");

   // criteria 1a, 3, 18a, 18c, D1, D5, D16
   it.each(BARS)("draws the bar under the gate: %s", (bar) => {
      const base = declsOf(bar)[0];

      expect(Object.fromEntries(base)).toMatchObject({
         content: '""', position: "absolute", left: "1px", top: "6px", bottom: "6px", width: "3px",
         "border-radius": "2px", "background-color": `var(${TOKEN})`, "pointer-events": "none",
      });
      expect(declsOf(bar.replace("::before", ""))[0].get("position")).toBe("relative");
   });

   // criterion 18c: 3px from the top and bottom of a 21px grid row
   it("shortens the bar's inset on the worksheet grid", () => {
      const grid = declsOf(BARS[2]);

      expect(grid[1].get("top")).toBe("3px");
      expect(grid[1].get("bottom")).toBe("3px");
   });

   // criteria 1a, 2a, 11, D4
   it.each([
      [ROOT, "#B4610F"],
      [`${ROOT}.shell-dark`, "#F0A75A"],
   ])("declares the opaque bar colour at %s", (root, colour) => {
      const found = declsOf(root).filter(d => d.has(TOKEN));

      expect(found).toHaveLength(1);
      expect(found[0].get(TOKEN).toUpperCase()).toBe(colour);
   });

   it("sets the bar colour nowhere else", () => {
      expect(rules().filter(([, d]) => d.has(TOKEN))).toHaveLength(2);
   });

   // criteria 15a, 20a, T5
   it.each(BARS)("draws the bar in the system highlight under forced colors: %s", (bar) => {
      const colours = declsOf(bar).map(d => d.get("background-color")).filter(v => v != null);

      expect(colours).toEqual([`var(${TOKEN})`, "Highlight"]);
   });

   // criteria 6a, D8, T6
   it("pads the first column of the marked tables by 12px, header and body", () => {
      const found = declsOf(`${GATE} .table.table-selected-cue tr > :first-child`);

      expect(found).toHaveLength(1);
      expect(found[0].get("padding-left")).toBe("var(--inet-space-5)");
      expect(found[0].get(PADDING)).toBe("var(--inet-space-5)");
   });

   // criterion D18
   it("keeps the alias table's sticky header above the selected cell", () => {
      const found = declsOf(`${GATE} .alias-pane-table-container .table.table-selected-cue thead`);

      expect(found[0].get("z-index")).toBe("1");
   });

   // criteria 6a, 12, D17, T7: these component rules outrank the global one
   it.each([
      ["widget/dialog/value-range-selectable-list/value-range-selectable-list.component.scss", 2],
      ["widget/dialog/auto-drill-dialog/auto-drill-dialog.component.scss", 1],
      ["portal/data/data-datasource-browser/datasources-database/datasources-database.component.scss", 1],
   ])("falls back to the present padding outside the gate: %s", (file, count) => {
      const reads = app(file).match(/padding-left: var\([^;]+;/g);

      expect(reads).toEqual(Array(count).fill(`padding-left: var(${PADDING}, var(--inet-space-4));`));
      expect(app(file)).not.toContain(`${PADDING}:`);
   });

   // criteria D12, D15, T3: eleven <table> tags, the value range list's header and body both
   it.each([
      ["widget/dialog/value-range-selectable-list/value-range-selectable-list", 2],
      ["widget/dialog/variable-list-dialog/variable-list-editor/variable-list-editor", 1],
      ["composer/dialog/vs/filters-pane", 2],
      ["composer/dialog/vs/localization-pane", 1],
      ["widget/dialog/auto-drill-dialog/auto-drill-dialog", 1],
      ["portal/data/data-datasource-browser/datasources-database/datasources-database", 1],
      ["graph/dialog/alias-pane", 1],
      ["composer/dialog/vs/tab-list-pane", 1],
      ["binding/editor/chart/field/geo-mapping-dialog", 1],
   ])("marks the tables of %s", (component, count) => {
      const tables = app(`${component}.component.html`).match(/<table\b[^>]*>/g);

      expect(tables.filter(t => /class="[^"]*\btable-selected-cue\b/.test(t))).toHaveLength(count);
      expect(tables).toHaveLength(count);
   });
});
