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
 * Source guard for the pane stylesheet (#84150, D1, D8, D9 and the Gate): the text action keeps its
 * focus ring, nothing removes it, no second dim layer, and every modern rule stays behind
 * :host-context(.viz-shell) so classic keeps the main look.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
// the sources are checked out with CRLF line endings on Windows, the guards search for "\n"
const read = (name: string) => readFileSync(join(__dirname, name), "utf-8").replace(/\r\n/g, "\n");
const scss = read("file-format-pane.component.scss");
const html = read("file-format-pane.component.html");

// the text of the :host-context(.viz-shell) { ... } block, and the rest
function split(source: string): { modern: string, rest: string } {
   const start = source.indexOf(":host-context(.viz-shell) {");
   expect(start).toBeGreaterThan(-1);
   let depth = 0;
   let end = -1;

   for(let i = source.indexOf("{", start); i < source.length; i++) {
      if(source[i] == "{") {
         depth++;
      }
      else if(source[i] == "}" && --depth == 0) {
         end = i;
         break;
      }
   }

   return { modern: source.substring(start, end + 1),
            rest: source.substring(0, start) + source.substring(end + 1) };
}

// the declarations of the first rule whose selector line contains the text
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

describe("file-format-pane.component.scss source guard (#84150)", () => {
   const { modern, rest } = split(scss);

   it("D1: the text action has a focus-visible ring with the forced-colors fallback", () => {
      const focus = rule(modern, "&:focus-visible {\n      box-shadow: 0 0 0 2px var(--inet-focus-ring-color)");
      expect(focus).toMatch(/box-shadow:\s*0 0 0 2px var\(--inet-focus-ring-color\)/);
      expect(focus).toMatch(/outline:\s*2px solid transparent/);
   });

   it("D1: no box-shadow: none anywhere in the pane stylesheet", () => {
      expect(scss).not.toMatch(/box-shadow:\s*none/);
   });

   it("D8: no .form-check:has(:disabled) opacity rule", () => {
      expect(scss).not.toMatch(/\.form-check:has\(/);
      expect(scss).not.toMatch(/opacity:\s*\.55/);
   });

   it("D8: the disabled text action is not dimmed at .6 (opacity 1, default cursor, no underline)", () => {
      expect(scss).not.toMatch(/opacity:\s*\.6\b/);
      const disabled = rule(modern, ".file-format-pane__text-action.btn.btn-default {");
      expect(disabled).toMatch(/&:disabled\s*\{[^}]*opacity:\s*1;/);
      expect(disabled).toMatch(/&:disabled\s*\{[^}]*cursor:\s*default;/);
      expect(disabled).toMatch(/&:disabled\s*\{[^}]*text-decoration:\s*none;/);
   });

   it("A1.2/A1.4: the focused text action keeps a 2px solid transparent outline that beats the global outline reset", () => {
      const action = rule(modern, ".file-format-pane__text-action.btn.btn-default {");
      expect(action).toMatch(/&:focus-visible\s*\{[^}]*outline:\s*2px solid transparent !important;/);
      expect(action).toMatch(/&:focus-visible\s*\{[^}]*box-shadow:\s*0 0 0 2px var\(--inet-focus-ring-color\)/);
   });

   it("A5.4/A5.5/DR7: the legend is a flex row so no inline whitespace adds to the 8px heading-to-reason gap", () => {
      expect(modern).toMatch(/legend:has\(> \.file-format-pane__reason\)\s*\{[^}]*display:\s*flex;/);
      expect(modern).toMatch(/legend > \.file-format-pane__reason\s*\{[^}]*margin-left:\s*8px;/);
   });

   it("D9: the text action hover no longer uses --inet-link-hover-color", () => {
      expect(scss).not.toContain("--inet-link-hover-color");
      expect(scss).toMatch(/&:hover:not\(:disabled\)\s*\{[^}]*--inet-list-hover-bg-color/);
   });

   it("D8: a disabled option label is the muted token at full opacity", () => {
      expect(modern).toMatch(
         /\.form-check-input:disabled ~ \.form-check-label\s*\{[^}]*opacity:\s*1;[^}]*--inet-text-muted-color/);
   });

   it("Gate/C1: every rule of the modern look is inside :host-context(.viz-shell)", () => {
      const classicOnly = rest.replace(/\/\*[\s\S]*?\*\//g, "").replace(/\/\/.*$/gm, "");
      ["text-action", "__grid", "__reason", "__actions", "__bookmark-row", "[role=option]",
       "__tabbed", "__bookmark-check"].forEach(token => expect(classicOnly).not.toContain(token));
   });

   it("Gate: the else branch of the template keeps the main markup (listitem rows, Clear, no modern classes)", () => {
      const elseAt = html.indexOf("} @else {");
      expect(elseAt).toBeGreaterThan(-1);
      const main = html.substring(elseAt);
      expect(main).toContain('role="listitem"');
      expect(main).toContain("_#(Clear)");
      expect(main).not.toContain("role=\"option\"");
      expect(main).not.toContain("file-format-pane__grid");
      expect(main).not.toContain("_#(Deselect All)");
   });
});
