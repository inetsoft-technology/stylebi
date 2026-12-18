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
 * headings read as the context menu's, nested settings hang on a rail under their trigger's
 * label, and rows keep an even gap around them.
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
   });

   // an opacity on small uppercase text falls below the contrast a label needs
   it("a group heading is muted by colour, not opacity", () => {
      const heading = rule(scss, ".rich-title-group-heading");
      expect(heading).toMatch(/color:\s*var\(--inet-text-muted-color\);/);
      expect(heading).not.toMatch(/opacity/);
   });

   // the first field's floating label sits above its box
   it("a group heading leaves room for the first field's floating label", () => {
      expect(rule(scss, ".rich-title-group-heading")).toMatch(/margin-bottom:\s*var\(--inet-space-5\);/);
   });

   it("a nested block hangs on a rail at its left", () => {
      expect(rule(scss, ".rich-title-kids")).toMatch(/border-left:\s*2px solid var\(--inet-default-border-color\);/);
   });

   // 8px margin, 2px rail and 12px padding put the children under the trigger's label text
   it("a nested block's children start under the trigger's label text", () => {
      const kids = rule(scss, ".rich-title-kids");
      expect(kids).toMatch(/margin-left:\s*var\(--inet-space-4\);/);
      expect(kids).toMatch(/padding-left:\s*var\(--inet-space-5\);/);
   });

   // a field row's own bottom margin is 1rem
   it("the row after a nested block sits as far from it as two field rows", () => {
      expect(rule(scss, ".rich-title-kids")).toMatch(/margin-bottom:\s*1rem;/);
   });

   it("a field row after a check box row leaves room for its floating label", () => {
      expect(rule(scss, ".form-check + .shell-form-row--field"))
         .toMatch(/margin-top:\s*var\(--inet-space-4\);/);
   });

   // the check box row is a nowrap flex line, so an inline reason would widen it
   it("a reason in a check box's row wraps to its own line", () => {
      expect(rule(scss, ".form-check:has(> .rich-title-why)")).toMatch(/flex-wrap:\s*wrap;/);
      expect(rule(scss, ".form-check > .rich-title-why")).toMatch(/flex-basis:\s*100%;/);
   });

   it("a reason after a check box row is no flex item", () => {
      expect(rule(scss, ".form-check + .rich-title-why")).not.toMatch(/flex-basis/);
   });
});

describe("rich-title-groups.scss shell and wrapping guard", () => {
   it("a long check box label wraps", () => {
      expect(rule(scss, ".form-check-label {")).toMatch(/white-space:\s*normal;/);
   });

   it("only the classic shell spaces a floating-label row under a band", () => {
      const classic = rule(scss, ":host-context(body:not(.viz-shell)) .rich-title-scope + .shell-form-row--field:has(> .form-floating)");
      expect(classic).toMatch(/margin-top:\s*var\(--inet-space-5\);/);
   });

   it("only the modern shell styles a plain label above its box", () => {
      const modern = rule(scss, ":host-context(body.viz-shell) .shell-form-row--field > label.form-label");
      expect(scss).toContain(":host-context(body.viz-shell) .rich-title-kids > label.form-label");
      expect(modern).toMatch(/display:\s*block;/);
      expect(modern).toMatch(/margin:\s*0 0 4px;/);
      expect(modern).toMatch(/font-size:\s*12px;/);
      expect(modern).toMatch(/font-weight:\s*500;/);
      expect(modern).toMatch(/line-height:\s*1\.4;/);
      expect(modern).toMatch(/color:\s*var\(--inet-text-muted-color\);/);
   });
});

describe("rich-title-run-pane.component.scss source guard", () => {
   const runScss = readFileSync(join(__dirname, "rich-title-run-pane.component.scss"), "utf-8");

   // Used by sits right under the Driver field, which keeps a field row's 1rem margin
   it("Used by is pulled up by a field row's bottom margin", () => {
      expect(rule(runScss, ".shell-form-row--field + #rich-title-driver-users"))
         .toMatch(/margin-top:\s*calc\(var\(--inet-space-1\) - 1rem\);/);
   });
});

describe("rich-title-cell-pane.component.scss source guard", () => {
   const cellScss = readFileSync(join(__dirname, "rich-title-cell-pane.component.scss"), "utf-8");

   it("the padding grid is one column below 800px", () => {
      const media = rule(cellScss, "@media (max-width: 799.98px)");
      expect(rule(media.slice(1), ".rich-title-padding-grid"))
         .toMatch(/grid-template-columns:\s*max-content;/);
   });

   it("the cell pane keeps the gap above its band that the other panes have", () => {
      expect(rule(cellScss, ".rich-title-cell-pane {")).toMatch(/margin-top:\s*0\.75rem;/);
   });
});
