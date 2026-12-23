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
 * Source guard: in the cool light shell the list row hover is one step lighter than the list selected fill
 * (_variables.scss, the list-row rule), while the global hover (--inet-ui-neutral-hover-bg-color,
 * .hover-bg-primary:hover) equals that selected fill. A list that sits on the selected token must hover with
 * the list token, or a hovered row looks the same as the selected one. A jsdom run cannot show the cascade,
 * so the stylesheets are read.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const dir = dirname(fileURLToPath(import.meta.url));
const read = (p: string) => readFileSync(join(dir, "..", "app", p), "utf-8");

const FOLDER_LISTS = [
   "portal/data/asset-item-list-view/asset-item-list-view.component.scss",
   "portal/data/data-folder-browser/data-folder-list-view/data-folder-list-view.component.scss",
];

describe("list rows hover with the list token (cool light shell)", () => {
   it.each(FOLDER_LISTS)("%s overrides the global row hover with the list hover", (path) => {
      const css = read(path);
      // the :not chain repeats the global .hover-bg-primary rule's, so this rule outranks it
      expect(css).toMatch(
         /\.hover-bg-primary\.folder-list-item:not\(\[disabled\]\):not\(\.bg-selected\):not\(\.bg-node-selected\):hover\s*\{\s*background-color:\s*var\(--inet-list-hover-bg-color\);/);
      expect(css).toMatch(/\.folder-list-item\.bg-selected\s*\{\s*background-color:\s*var\(--inet-list-selected-bg-color\);/);
   });

   it("the VPM condition list hovers with the list token and keeps the selected fill after it", () => {
      const css = read("portal/dialog/vpm-condition-dialog/vpm-condition-pane/vpm-condition-pane.component.scss");
      const hover = css.indexOf(".condition-builder__list-item:hover");
      const selected = css.indexOf(".condition-builder__list-item--selected");

      expect(css.slice(hover, selected)).toContain("background: var(--inet-list-hover-bg-color);");
      expect(css.slice(selected, selected + 120)).toContain("var(--inet-list-selected-bg-color)");
      expect(hover).toBeGreaterThan(-1);
      expect(selected).toBeGreaterThan(hover);
   });
});
