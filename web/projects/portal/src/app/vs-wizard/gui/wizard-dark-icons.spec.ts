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
import { readdirSync, readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";
import { WIZARD_DARK_ICON_STEMS, wizardIconSrc } from "./wizard-dark-icons";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..", "..", "..");
const darkDir = join(src, "assets", "shell-dark", "vs-wizard");

// the 50 distinct light icon names the wizard's object-type icon draws, plus the "Click to Add" plus
const component = readFileSync(join(__dirname, "object-wizard", "object-type-icon.component.ts"), "utf-8");
const ICON_NAMES = [...new Set([...component.matchAll(/assets\/vs-wizard\/([\w-]+)\.svg/g)].map(m => m[1]))];
const NAMES = [...ICON_NAMES, "plus"];
const light = (n: string) => `assets/vs-wizard/${n}.svg`;

describe("wizardIconSrc", () => {
   afterEach(() => {
      document.documentElement.classList.remove("shell-dark");
      document.documentElement.classList.remove("viz-shell-dark");
   });

   it("returns every light source unchanged in the light shell", () => {
      expect(ICON_NAMES.length).toBe(50);

      for(const n of NAMES) {
         expect(wizardIconSrc(light(n))).toBe(light(n));
      }

      expect(wizardIconSrc(null)).toBeNull();
   });

   it("returns the twin for the 13 in the dark shell, and the light file for the rest", () => {
      document.documentElement.classList.add("shell-dark");
      const rest = NAMES.filter(n => !WIZARD_DARK_ICON_STEMS.includes(n));
      expect(WIZARD_DARK_ICON_STEMS.length).toBe(13);
      expect(rest.length).toBe(38);

      for(const stem of WIZARD_DARK_ICON_STEMS) {
         expect(wizardIconSrc(light(stem))).toBe(`assets/shell-dark/vs-wizard/${stem}-dark.svg`);
      }

      for(const n of rest) {
         expect(wizardIconSrc(light(n))).toBe(light(n));
      }

      expect(wizardIconSrc("assets/other/plus.svg")).toBe("assets/other/plus.svg");
      expect(wizardIconSrc(null)).toBeNull();
   });

   it("lists exactly the files in the twin folder", () => {
      const files = readdirSync(darkDir).filter(f => f.endsWith("-dark.svg"))
         .map(f => f.slice(0, -"-dark.svg".length)).sort();
      expect(readdirSync(darkDir).length).toBe(files.length);
      expect([...WIZARD_DARK_ICON_STEMS].sort()).toEqual(files);
   });

   it("ignores a lookalike class", () => {
      document.documentElement.classList.add("viz-shell-dark");

      for(const n of NAMES) {
         expect(wizardIconSrc(light(n))).toBe(light(n));
      }
   });
});
