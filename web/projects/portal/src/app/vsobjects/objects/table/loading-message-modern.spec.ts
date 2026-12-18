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
 * #84572: the "Loading data..." chip of a table, crosstab and freehand table. A modern-marked
 * assembly gets tokens, an opaque surface and a status role; the rule that the classic and unmarked
 * looks use stays as it was.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const read = (name: string): string => readFileSync(join(__dirname, name), "utf-8");

const block = (css: string, selector: string): string => {
   const start = css.indexOf(selector + " {");
   expect(start, selector).toBeGreaterThanOrEqual(0);
   return css.substring(start, css.indexOf("}", start));
};

describe("table loading message (#84572)", () => {
   const scss = read("base-table.scss");

   it("keeps the classic rule as it was", () => {
      const rule = block(scss, "\n.loading-message");
      expect(rule).toContain("background: rgba(255,255,255,0.8)");
      expect(rule).toContain("color: rgba(0,0,0,0.35)");
      expect(rule).toContain("border: 1px solid rgba(0,0,0,0.2)");
      expect(rule).toContain("width: 70%");
   });

   it("restyles only under the modern mark, from tokens, on an opaque fill", () => {
      const rule = block(scss, ":host-context(.viz-modern) .loading-message");
      expect(rule).toContain("background: var(--inet-shell-surface-default)");
      expect(rule).toContain("color: var(--inet-text-color)");
      expect(rule).toContain("var(--inet-default-border-color)");
      expect(rule).toContain("border-radius: var(--inet-radius-md)");
      expect(rule).not.toMatch(/rgba?\(/);
   });

   it("follows the dark mark with the viz dark tokens", () => {
      const rule = block(scss, ":host-context(.viz-dark) .loading-message");
      expect(rule).toContain("background: var(--inet-viz-surface-dark)");
      expect(rule).toContain("color: var(--inet-viz-text-dark)");
      expect(rule).toContain("border-color: var(--inet-viz-hairline-dark)");
      expect(rule).not.toMatch(/rgba?\(|#[0-9a-f]{3,6}/i);
   });

   it("announces loading as a status on a modern table only", () => {
      for(const file of ["vs-table.component.html", "vs-crosstab.component.html",
         "vs-calctable.component.html"])
      {
         const html = read(file);
         const tag = html.match(/<div #loadingMessage[^>]*>/)[0];
         expect(tag, file).toContain("[attr.role]=\"model?.vizModern ? 'status' : null\"");
      }
   });
});
