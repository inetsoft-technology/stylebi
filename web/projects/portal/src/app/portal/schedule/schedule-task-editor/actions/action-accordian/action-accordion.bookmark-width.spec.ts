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
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const read = (name: string): string =>
   readFileSync(join(__dirname, name), "utf-8").replace(/\r\n/g, "\n");

// The Bookmark select used to fill the whole card (a bare `.col` is flex: 1 0 0) while every other
// field of the Action pane is capped at 600px and the bookmark list under it at 540px.
describe("Schedule action pane: Bookmark select width", () => {
   const html = read("action-accordion.component.html");
   const scss = read("action-accordion.component.scss");

   it("marks the wrapper of the Bookmark select", () => {
      expect(html).toMatch(
         /<div class="col form-floating action-accordion-bookmark-select">\s*@if \(action\.actionType == 'ViewsheetAction'\) \{\s*<custom-select id="bookmark"/);
   });

   it("caps the select to the width of the bookmark list, in the modern look only", () => {
      const m = scss.match(
         /:host-context\(\.viz-shell\) \.action-accordion-bookmark-select \{([^}]*)\}/);
      expect(m).not.toBeNull();
      expect(m![1]).toContain("flex: 0 0 auto;");
      expect(m![1]).toContain("width: min(100%, 540px);");
      expect(m![1]).toContain("max-width: min(100%, 540px);");
      // no ungated rule on the class, so Classic keeps its full-width select
      const ungated = scss.replace(m![0], "");
      expect(ungated).not.toMatch(/\.action-accordion-bookmark-select\s*\{/);
   });

   it("matches the width of the bookmark list column", () => {
      expect(scss).toMatch(/\.action-accordion-bookmark-list-col \{[^}]*width: min\(100%, 540px\);/);
   });
});
