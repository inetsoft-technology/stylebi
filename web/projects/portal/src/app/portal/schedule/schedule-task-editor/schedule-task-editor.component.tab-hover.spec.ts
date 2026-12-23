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
 * Bug #85060: on a custom-themed page a hovered inactive page tab of the schedule task editor draws no
 * fill, only the default text colour. The cases read the compiled sheet through Angular's style scoping.
 */
import { encapsulateStyle } from "@angular/compiler";
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { JSDOM } from "jsdom";
import { dirname, join } from "path";
import postcss from "postcss";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const web = join(__dirname, "..", "..", "..", "..", "..", "..", "..");

describe("schedule task editor tab hover, modern shell (#85060)", () => {
   let rules: postcss.Rule[];

   beforeAll(() => {
      // compiled by the sass command line: sass's JS API refuses to compile in jsdom
      const text = execFileSync(execPath, [
         join(web, "node_modules", "sass", "sass.js"), "--no-source-map", "--quiet",
         join(__dirname, "schedule-task-editor.component.scss"),
      ], { encoding: "utf-8" }).replace(/\/\*[\s\S]*?\*\//g, "");
      rules = [];
      postcss.parse(encapsulateStyle(text, "c")).walkRules(rule => {
         rules.push(rule);
      });
   }, 60000);

   // the hover declarations of `prop` that reach an inactive tab on a page with this <html> class
   const hovered = (htmlClass: string, prop: string): string[] => {
      const tab = new JSDOM(`<!DOCTYPE html><html class="${htmlClass}"><body class="viz-shell">` +
         '<c-host _nghost-c><ul _ngcontent-c class="nav nav-tabs schedule-task-editor-shell__tabs">' +
         '<li _ngcontent-c class="nav-item"><a _ngcontent-c class="nav-link" data-hover></a></li>' +
         "</ul></c-host></body></html>").window.document.querySelector("a");

      return rules
         .filter(r => r.selector.includes(":hover") &&
            r.selectors.some(s => tab.matches(s.replace(/:hover/g, "[data-hover]"))))
         .flatMap(r => r.nodes)
         .filter((n): n is postcss.Declaration => n.type === "decl" && n.prop === prop)
         .map(d => d.value);
   };

   it("fills a hovered tab off a custom theme only", () => {
      for(const htmlClass of ["", "shell-dark"]) {
         expect(hovered(htmlClass, "background-color"), htmlClass)
            .toEqual(["var(--inet-ui-neutral-hover-bg-color)"]);
      }

      expect(hovered("custom-theme", "background-color")).toEqual([]);
   });

   it("changes the text colour on every page", () => {
      for(const htmlClass of ["", "shell-dark", "custom-theme"]) {
         expect(hovered(htmlClass, "color"), htmlClass).toEqual(["var(--inet-text-color)"]);
      }
   });
});
