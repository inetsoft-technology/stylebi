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
 * For the rendered Zoom menu specs (PR19b): the Zoom menu rules as global.scss compiles them, and every
 * display declaration of global.scss (Bootstrap's included), so a rendered menu is checked against the
 * shipped cascade: a later, stronger display on the items fails the layout tests. The tests run from web/ (ng run
 * portal:test-tl or vitest), so paths start at the working directory, not at the bundled spec.
 *
 * Only display is checked. A rule that keeps the items flex but moves the label (justify-content, gap,
 * flex-direction, or hiding the gutter) passes here; the live capture measures the label's start.
 *
 * Two limits of the cascade here, each of which can pass a menu a browser breaks:
 * - jsdom 29 ranks a rule by the strongest selector in its list, not by the one that matched, so a flex rule
 *   grouped with a stronger selector can outrank a display rule the browser would apply instead;
 * - @media and @supports blocks are flattened (their rules always apply), so a display set at some widths
 *   only counts at every width.
 * Neither occurs in global.scss today: the zoom flex rule is a lone selector, and no conditional block sets
 * display on .dropdown-item.
 */
import { execFileSync } from "node:child_process";
import { existsSync } from "node:fs";
import { cwd, execPath } from "node:process";
import { join } from "node:path";
import postcss, { AtRule } from "postcss";

let cached: string;

/**
 * The compiled global rules a zoom item's layout depends on, in their order, as one style sheet: the rules
 * naming a zoom menu class whole, and the display declarations of every other rule. Conditional blocks are
 * flattened, so a display set at some widths only counts too; print rules are left out.
 */
export function zoomMenuCss(): string {
   if(cached == null) {
      const web = cwd();
      const global = join(web, "projects", "portal", "src", "global.scss");

      if(!existsSync(global)) {
         throw new Error(`zoomMenuCss: run from web/ (no ${global})`);
      }

      const css = execFileSync(execPath, [
         join(web, "node_modules", "sass", "sass.js"),
         `--load-path=${web}`,
         `--load-path=${join(web, "node_modules")}`,
         "--no-source-map",
         "--quiet",
         global,
      ], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 });

      const rules: string[] = [];
      postcss.parse(css).walkRules(rule => {
         const outer = rule.parent.type === "atrule" ? rule.parent as AtRule : null;

         if(outer && (/keyframes$/.test(outer.name) || outer.name === "media" && /\bprint\b/.test(outer.params))) {
            return;
         }

         if(/zoom-(menu|option)/.test(rule.selector)) {
            rules.push(rule.toString());
            return;
         }

         const display = rule.nodes.filter(n => n.type === "decl" && n.prop === "display");

         if(display.length) {
            rules.push(`${rule.selector} { ${display.map(d => d.toString()).join("; ")} }`);
         }
      });

      cached = rules.join("\n");
   }

   return cached;
}

/** Adds the rules of zoomMenuCss() to the test document; returns a function that removes them. */
export function installZoomMenuCss(): () => void {
   const style = document.createElement("style");
   style.setAttribute("data-zoom-menu-css", "");
   style.textContent = zoomMenuCss();
   document.head.appendChild(style);
   return () => style.remove();
}

/**
 * Puts a menu stamped from its dropdown template in the document, inside the host element of the
 * fixed dropdown that opens it, so rules scoped to that match; returns a function that removes it.
 */
export function mountInFixedDropdown(menu: HTMLElement): () => void {
   const host = document.createElement("fixed-dropdown");
   host.className = "fixed-dropdown";
   host.appendChild(menu);
   document.body.appendChild(host);
   return () => host.remove();
}

/**
 * Checks what R1 (owner memo r2) needs of every zoom item and jsdom can see: its computed display is
 * flex, and it holds no child element, only the label text (the gutter is its ::before). It does not
 * check where the label starts. Returns the failures, one line each.
 */
export function zoomItemLayoutFailures(items: HTMLElement[]): string[] {
   return items.flatMap(el => {
      const label = el.textContent.trim();
      const out: string[] = [];
      const style = window.getComputedStyle(el);

      if(style.display !== "flex") {
         out.push(`${label}: display ${style.display}, want flex`);
      }

      if(el.children.length !== 0) {
         out.push(`${label}: ${el.children.length} child elements, want the label text only`);
      }

      return out;
   });
}
