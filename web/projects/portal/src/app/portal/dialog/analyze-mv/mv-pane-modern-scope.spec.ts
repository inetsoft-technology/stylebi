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
 * Classic must not be reached by the modern pane styles (Bug #84403): the markup of Classic uses
 * the class mv-table too, so the shared partial may only style it below the modern shell.
 */
import { existsSync, readFileSync } from "fs";

describe("_mv-pane-modern.scss", () => {
   it("has no rule that reaches a bare .mv-table (Classic markup)", () => {
      const rel = "portal/src/app/portal/dialog/analyze-mv/_mv-pane-modern.scss";
      const path = ["projects/", "", "../projects/"].map(p => p + rel).find(p => existsSync(p));
      const css = readFileSync(path, "utf8");
      const selectors = css.replace(/\/\/.*$/gm, "").match(/^[^\s{}][^{}]*(?=\{)/gm) || [];
      const bare = selectors.filter(sel => /\.mv-table/.test(sel) && !/\.mv-shell\s+\.mv-table/.test(sel));
      expect(bare).toEqual([]);
   });
});
