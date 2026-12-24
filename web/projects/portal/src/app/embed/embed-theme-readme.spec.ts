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
// Feature #85352 criterion 18: the embed package README lists all six tags and the viewer and
// documents theme: its values, the warnings and the runtime-id limit.
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";
import { EMBED_THEME_CLASSIC_WARNING, EMBED_THEME_RUNTIME_ID_WARNING, embedThemeInvalidWarning } from "./embed-theme";

const web = join(dirname(fileURLToPath(import.meta.url)), "..", "..", "..", "..", "..");
const readme = readFileSync(join(web, "embed-package", "README.md"), "utf-8");

describe("embed package README (#85352)", () => {
   it.each(["chart", "table", "crosstab", "gauge", "text", "image", "viewer"])("lists inetsoft-%s", (kind) => {
      expect(readme).toContain("- `inetsoft-" + kind + "`");
   });

   it("documents the theme attribute and its values", () => {
      expect(readme).toContain("theme");
      expect(readme).toContain("`light`");
      expect(readme).toContain("`dark`");
      expect(readme).toMatch(/ignoring case/);
      expect(readme).toMatch(/Any other value/);
   });

   it("quotes the three warnings verbatim", () => {
      expect(readme).toContain(embedThemeInvalidWarning("<value>"));
      expect(readme).toContain(EMBED_THEME_CLASSIC_WARNING);
      expect(readme).toContain(EMBED_THEME_RUNTIME_ID_WARNING);
   });

   it("documents the runtime id limit", () => {
      expect(readme).toMatch(/runtime id\) ignores `theme`/);
   });
});
