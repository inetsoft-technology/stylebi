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

// With the User column the percentage widths added up to 100% and the 48px checkbox column came on
// top, so the table was 48px wider than its box and the Actions cell was cut off.
describe("Schedule task list: column widths with the User column", () => {
   const html = read("schedule-task-list.component.html");
   const scss = read("schedule-task-list.component.scss");

   it("marks the grid when the owners are shown", () => {
      expect(html).toContain(
         "[class.schedule-task-list-table__grid--owners]=\"showOwners\"");
   });

   it("shares the width left after the checkbox column, in the modern look above 1100px", () => {
      const m = scss.match(
         /@media \(min-width: 1101px\) \{\s*:host-context\(body\.viz-shell\)[^{]*schedule-task-list-table__grid--owners \{([\s\S]*?)\n  \}\n\}/);
      expect(m).not.toBeNull();
      const body = m![1];
      const fractions = [...body.matchAll(/calc\(\(100% - 48px\) \* ([0-9.]+)\)/g)]
         .map(x => Number(x[1]));
      // rules in order: Name+User, Description, Status+Last Run End, Schedule, Actions
      expect(fractions.length).toBe(5);
      const [tasks, description, shared, schedule, actions] = fractions;
      const total = tasks * 2 + description + shared * 2 + schedule + actions;
      expect(Math.round(total * 100)).toBe(100);
   });
});
