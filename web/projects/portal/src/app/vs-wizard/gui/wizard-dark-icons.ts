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

// Dark shell: 18 wizard icons have light-tuned neutrals and get a twin (assets/shell-dark/vs-wizard, scss/shell-dark-wizard-icons.spec.ts). shell-dark is written by the server and changes only on reload (as profiling-dialog.component.ts reads it); a themed page never has it. Light returns its input.
export const WIZARD_DARK_ICON_STEMS: readonly string[] = [
   "chart-histogram", "chart-icicle", "chart-radar", "chart-scatter-matrix", "chart-circle-packing",
   "gauge-10120", "gauge-10220", "gauge-10910", "gauge-10920", "gauge-13000",
   "gauge-11000", "gauge-11010", "gauge-11040", "gauge-11060", "gauge-11070",
   "selection-list", "selection-tree", "plus"
];

const LIGHT_PREFIX = "assets/vs-wizard/";
const SUFFIX = ".svg";

export function wizardIconSrc(src: string | null): string | null {
   if(src == null || !document.documentElement.classList.contains("shell-dark") ||
      !src.startsWith(LIGHT_PREFIX) || !src.endsWith(SUFFIX))
   {
      return src;
   }

   const stem = src.slice(LIGHT_PREFIX.length, -SUFFIX.length);

   return WIZARD_DARK_ICON_STEMS.includes(stem) ? `assets/shell-dark/vs-wizard/${stem}-dark.svg` : src;
}
