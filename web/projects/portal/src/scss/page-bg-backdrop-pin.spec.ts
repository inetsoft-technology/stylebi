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

/*
 * Bug #84646: the light-shell backdrop rule in _themeable.scss matches the inline sheet background by
 * its text, `rgb(248, 247, 244)` (how Chrome writes it) or `#f8f7f4`. That text is the default sheet
 * background the server seeds, VSObjectChromeDefaults.PAGE_BG (0xF8F7F4). A later change of the Java
 * constant must break this spec, so the rule is changed with it (or the spec is updated on purpose).
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const readRepo = (relPath: string): string =>
   readFileSync(join(__dirname, "..", "..", "..", "..", "..", relPath), "utf-8");

describe("backdrop rule and VSObjectChromeDefaults.PAGE_BG (Bug #84646)", () => {
   const JAVA = "core/src/main/java/inetsoft/uql/viewsheet/internal/VSObjectChromeDefaults.java";

   it("pins PAGE_BG to 0xF8F7F4, the colour the backdrop rule matches", () => {
      const m = readRepo(JAVA).match(/private static final Color PAGE_BG\s*=\s*new Color\(0x([0-9A-Fa-f]{6})\)\s*;/);

      expect(m, "PAGE_BG constant").not.toBeNull();
      expect(m[1].toUpperCase()).toBe("F8F7F4");

      const r = parseInt(m[1].slice(0, 2), 16);
      const g = parseInt(m[1].slice(2, 4), 16);
      const b = parseInt(m[1].slice(4, 6), 16);
      const css = readRepo("web/projects/portal/src/scss/_themeable.scss");

      // the two forms the rule matches, both derived from the constant
      expect(`rgb(${r}, ${g}, ${b})`).toBe("rgb(248, 247, 244)");
      expect(css).toContain(`[style*="rgb(${r}, ${g}, ${b})"]`);
      expect(css).toContain(`[style*="#${m[1].toLowerCase()}" i]`);
   });

   it("pins the dark default (0x1C1B1F) away from the rule: a dark-marked sheet is never matched", () => {
      expect(readRepo(JAVA)).toMatch(/PAGE_BG_DARK\s*=\s*new Color\(0x1C1B1F\)/);

      const css = readRepo("web/projects/portal/src/scss/_themeable.scss");

      expect(css).not.toMatch(/\[style\*="[^"]*(28, 27, 31|1c1b1f)/i);
   });
});
