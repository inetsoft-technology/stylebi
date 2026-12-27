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

// A source check: jsdom lays nothing out, so it can't show where a swipe lands.
describe("table swipe area", () => {
   it.each(["vs-table", "vs-crosstab", "vs-calctable"])(
      "%s listens on its whole table area, once, so a swipe below the rows scrolls too", name => {
         const html = readFileSync(join(__dirname, `${name}.component.html`), "utf-8");
         const listeners = html.match(/<div[^<]*?\btouchScroll\b[^<]*?class="table-wrapper"|<div[^<]*?class="table-wrapper"[^<]*?\btouchScroll\b/g) || [];

         expect(listeners.length).toBe(1);
         expect((html.match(/\btouchScroll\b/g) || []).length).toBe(1);
      });
});
