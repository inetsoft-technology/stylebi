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

// A source check: jsdom draws no scrollbars. A phone swipes the chart itself, so the plot's scroll
// container must not scroll natively there, selected or not, or its scrollbar lies over the data.
describe("chart plot scroll container on a phone", () => {
   it("is never turned back to native scrolling", () => {
      const scss = readFileSync(join(__dirname, "chart-plot-area.component.scss"), "utf-8")
         .replace(/\/\/.*$/gm, "");
      const mobileRules = [...scss.matchAll(/([^{}]*\.mobile[^{}]*scroll-container[^{}]*)\{([^}]*)\}/g)];

      expect(mobileRules.length).toBe(1);
      expect(mobileRules[0][2]).toContain("overflow: hidden");
   });
});
