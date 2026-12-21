/*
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
 * Modern look title text offset (#84709, C5): the 12px text box sits 1px below the centre of its
 * lane, so a table, crosstab, freehand, container, check box, radio button (vs-title) and calendar
 * title reads 12.5 / 16.5 / 20.5 (table card top) and 8.5 / 10.5 / 12.5 (lane top) like the
 * selection list title. The shift is gated on .viz-modern, so Classic and Modern off are unchanged.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const here = dirname(fileURLToPath(import.meta.url));
const read = (rel: string) =>
   readFileSync(join(here, rel), "utf-8").replace(/\/\*[\s\S]*?\*\//g, "").replace(/\/\/.*$/gm, "");
const body = (css: string, selector: string): string | null => {
   const i = css.indexOf(selector);
   return i < 0 ? null : css.substring(css.indexOf("{", i) + 1, css.indexOf("}", i)).replace(/\s+/g, " ").trim();
};

describe("modern title text nudge", () => {
   it("moves the vs-title text 1px down on a modern dashboard only", () => {
      const css = read("vs-title.component.scss");
      expect(body(css, ":host-context(.viz-modern) .vs-title .title-content.non-editable-text .title-text"))
         .toBe("position: relative; top: 1px;");
   });

   it("moves the calendar title text 1px down on a modern dashboard only", () => {
      const css = read("../calendar/vs-calendar.component.scss");
      expect(body(css, ":host-context(.viz-modern) .calendar-title .non-editable-text.title-text"))
         .toBe("position: relative; top: 1px;");
   });
});
