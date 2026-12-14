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

/**
 * Guards the host-side containment of the AI assistant's global CssBaseline (#84070). While
 * <ai-assistant> is mounted the bundle appends `body { color; background-color; font; letter-spacing }`
 * to <head>, which ties with the host body rule on specificity and comes later. jsdom cannot evaluate
 * the cascade or :has(), so this pins the rule text; the computed colours were measured live.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const read = (...p: string[]) => readFileSync(join(...p), "utf-8");

const ruleBody = (text: string, selector: RegExp): string => {
   const m = text.match(selector);

   if(!m) {
      throw new Error(`anchor not found: ${selector}`);
   }

   return m[1].replace(/\s+/g, " ");
};

describe("ai-assistant CssBaseline containment (#84070)", () => {
   it("restores the host body tokens at (0,0,2) only while the component is mounted", () => {
      const rule = ruleBody(read(__dirname, "_themeable.scss"), /\nbody:has\(ai-assistant\) \{([^}]*)\}/);

      expect(rule).toContain("color: var(--inet-text-color);");
      expect(rule).toContain("background-color: var(--inet-main-panel-bg-color);");
      expect(rule).toContain("font-family: var(--inet-font-family);");
      expect(rule).toContain("letter-spacing: normal;");
      expect(rule, "font-size is pinned by the plain body rule").not.toContain("font-size");
   });

   it("gives the component and its body-portaled MUI roots their own light baseline", () => {
      const scss = read(__dirname, "..", "..", "..", "shared", "ai-assistant", "ai-assistant-dialog.component.scss");
      const rule = ruleBody(scss, /::ng-deep ai-assistant,\s*::ng-deep \.MuiDialog-root,[^{]*\{([^}]*)\}/);

      expect(rule).toContain("color: rgba(0, 0, 0, 0.87);");
      expect(rule).toContain("color-scheme: light;");
      expect(scss).toMatch(/::ng-deep \.MuiPopover-root,\s*::ng-deep \.MuiPopper-root,\s*::ng-deep \.MuiModal-root/);
   });
});
