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
const scss = readFileSync(join(__dirname, "_themeable.scss"), "utf-8").replace(/\r\n/g, "\n");

// The Repository splitter has a single line on its right; the Schedule splitter drew one on each side,
// which looked like a framed rail that the Repository tab does not have.
describe("Schedule splitter gutter", () => {
   it("drops the left line in the modern look only", () => {
      const m = scss.match(
         /:where\(:root:not\(\.custom-theme\)\) body\.viz-shell \.portal-schedule-task-list \.portal-task-list-items split-pane \.gutter\.gutter-horizontal\.gutter-horizontal \{\s*border-left-width: 0;\s*\}/);
      expect(m).not.toBeNull();
   });

   it("keeps the right line", () => {
      expect(scss).toMatch(/\.gutter\.gutter-horizontal\.gutter-horizontal \{\s*border-left-color: var\(--inet-shell-border-default\);\s*border-right-color: var\(--inet-shell-border-default\);/);
   });

   it("puts the right side of the list on the canvas, as the Repository tab does", () => {
      expect(scss).toMatch(
         /body\.viz-shell \.portal-schedule-task-list \.portal-task-list-items \.data-pane\.data-pane \{\s*background-color: var\(--inet-shell-surface-canvas\);/);
   });

   it("keeps the band white on hover and adds only the shared edge shadow", () => {
      const m = scss.match(
         /\.portal-schedule-task-list \.portal-task-list-items split-pane \.gutter\.gutter-horizontal\.gutter-horizontal:is\(:hover, :active\) \{([^}]*)\}/);
      expect(m).not.toBeNull();
      expect(m![1]).toContain("background-color: var(--inet-shell-surface-default);");
      expect(m![1]).toContain("box-shadow: 3px 0 3px 0 var(--inet-default-border-color);");
   });

   it("has no line under the Show as List button, in the modern look only", () => {
      expect(scss).toMatch(
         /\.portal-task-list-items \.data-tree-pane \.schedule-view-toggle \{\s*border-bottom-width: 0;\s*\}/);
   });
});
