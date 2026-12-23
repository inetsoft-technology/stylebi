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
 * Source guard (#85221): the viewer toolbar's Zoom button shows only an icon, so like its siblings it
 * needs visually hidden text for its accessible name, and the icon is hidden from assistive technology.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(__dirname, "viewer-app.component.html"), "utf-8")
   .replace(/\r\n/g, "\n");

describe("viewer toolbar Zoom button (#85221)", () => {
   it("has hidden text and a hidden icon", () => {
      const start = html.lastIndexOf("<button", html.indexOf("[fixedDropdown]=\"dropdownMenu\""));
      const button = html.substring(start, html.indexOf("</button>", start));

      expect(button).toContain("<span class=\"visually-hidden\">_#(viewer.help.report.zoom)</span>");
      expect(button).toContain("zoom-in-icon viewer-toolbar-icon-align\" aria-hidden=\"true\"");
      expect(button).toContain("type=\"button\"");
   });
});
