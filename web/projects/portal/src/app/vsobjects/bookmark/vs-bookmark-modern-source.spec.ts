/*!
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
 * Source guard (#84351, rework 1): the global unscoped `button:focus-visible { outline: none
 * !important }` and `.icon-size-small { font-size: 18px !important }` beat plain component rules,
 * and the Zoom and Filter popups are rendered outside the component hosts. A jsdom run cannot show
 * either, so the stylesheets are read.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const dir = dirname(fileURLToPath(import.meta.url));
const read = (p: string) => readFileSync(join(dir, p), "utf-8");
const pane = read("vs-bookmark-pane.component.scss");

describe("bookmark modern stylesheets (#84351 rework 1)", () => {
   it("the pane ring is an !important outline", () => {
      expect(pane).toMatch(/@mixin bookmark-ring[^}]*outline: 2px solid var\(--inet-focus-ring-color\) !important/);
   });

   it("the dialog rings are !important outlines", () => {
      for(const f of ["../dialog/remove-bookmarks-dialog.component.scss",
                      "../dialog/bookmark-property-dialog.component.scss",
                      "../../widget/dialog/message-dialog/message-dialog.component.scss"])
      {
         const css = read(f);
         expect(css).toMatch(/outline: 2px solid var\(--inet-focus-ring-color\) !important/);
         expect(css).not.toMatch(/outline: 2px solid var\(--inet-focus-ring-color\);/);
      }
   });

   it("the row icon sizes win over .icon-size-small", () => {
      expect(pane).toMatch(/\.bookmark-default-icon \{[^}]*font-size: 14px !important/);
      expect(pane).toMatch(/i \{\s*font-size: 16px !important/);
   });

   it("the Filter popup rows are styled outside the host", () => {
      expect(pane).toMatch(/::ng-deep body\.viz-shell \.bookmark-filter-group \{/);
   });

   it("the Zoom pane dividers are set from the body class on the Zoom pane only", () => {
      const scss = read("../viewer-app.component.scss");
      expect(scss).toMatch(/::ng-deep body\.viz-shell \.dropdown-pane\.view-zoom\.view-zoom-pane \{\s*--bs-dropdown-divider-bg/);
      expect(read("../viewer-app.component.html")).toContain("dropdown-pane view-zoom view-zoom-pane");
   });
});
