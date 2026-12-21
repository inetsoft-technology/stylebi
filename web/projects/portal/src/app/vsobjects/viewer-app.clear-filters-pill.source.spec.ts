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

/*
 * Source guard for the viewer toolbar's Clear filters pill at the narrow steps (#84846): the
 * narrowest step must not squeeze it to the shared 28px square, and with the label hidden at step 1
 * the button still needs its own accessible name.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const read = (f: string) => readFileSync(join(__dirname, f), "utf-8").replace(/\r\n/g, "\n");
const html = read("viewer-app.component.html");
const scss = read("viewer-app.component.scss");

describe("viewer toolbar Clear filters pill (#84846)", () => {
   it("is excluded from the 28px square of the narrowest compact step", () => {
      const rule = scss.match(/\.viewer-toolbar-compact-3 [^{]*\{[^}]*\}/g) || [];
      const square = rule.filter(r => /width:\s*28px/.test(r));

      expect(square).toHaveLength(1);
      expect(square[0]).toContain(":not(.viewer-clear-all-button)");
      expect(square[0]).toContain(":not(.viewer-back-to-dashboard-button)");
   });

   it("keeps its own auto width", () => {
      const block = scss.substring(scss.indexOf("\n.viewer-clear-all-button {"));

      expect(block.substring(0, block.indexOf("\n}"))).toMatch(/width:\s*auto/);
   });

   it("has an aria-label with its name, as the label text is hidden at compact step 1", () => {
      const at = html.substring(html.lastIndexOf("<button", html.indexOf("viewer-clear-all-button")),
                                html.indexOf("</button>", html.indexOf("viewer-clear-all-button")));

      expect(html.match(/viewer-clear-all-button/g)).toHaveLength(1);
      expect(at).toContain("aria-label=\"_#(Clear filters)\"");
      expect(at).toContain("title=\"_#(Clear all filters, highlights and zoom on this dashboard)\"");
   });

   it("leaves the Back, Full Screen and bookmark rules alone", () => {
      expect(scss).toMatch(/\.viewer-toolbar-compact-2 \{[^]*?\.viewer-full-screen-button:not\(:has\(\.collapse-icon\)\) \{\s*display: none;/);
      expect(scss).toContain(".viewer-toolbar-compact-3 .viewer-toolbar-btn:not(.viewer-back-to-dashboard-button)");
   });
});
