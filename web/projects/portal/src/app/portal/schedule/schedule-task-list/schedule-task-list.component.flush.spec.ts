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

// The task table used to float as a bordered card with 12px of pane around it, which read as a table
// inside a table. In the modern look it runs flush, as the Repository tab's content does.
describe("Schedule task list: flush table in the modern look", () => {
   const scss = read("schedule-task-list.component.scss");
   const m = scss.match(
      /:host-context\(body\.viz-shell\) \.portal-schedule-task-list \.portal-task-list-container \.portal-task-list-items \{([\s\S]*?)\n\}\n/);

   it("has a modern-look block", () => {
      expect(m).not.toBeNull();
   });

   it("drops the pane padding, the card border and the radius", () => {
      const body = m![1];
      expect(body).toMatch(/\.data-pane \{\s*padding: 0 !important;/);
      expect(body).toMatch(
         /\.schedule-task-list-table \{\s*border: 0 !important;\s*border-radius: 0 !important;/);
   });

   it("keeps 12px at the right of the Actions cells", () => {
      expect(m![1]).toMatch(/td\.actiones-container \{[^}]*padding-right: 12px !important;/);
   });

   it("leaves the Classic card rules ungated", () => {
      expect(scss).toMatch(/border: 1px solid var\(--inet-table-border-color\);\s*border-radius: var\(--inet-radius-md\);/);
      expect(scss).toMatch(/\.data-pane \{\s*overflow-y: hidden;\s*display: block;\s*padding: 12px;/);
   });
});
