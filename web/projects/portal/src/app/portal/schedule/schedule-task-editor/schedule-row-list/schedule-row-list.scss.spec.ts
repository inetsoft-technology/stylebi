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
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const read = (file: string) => readFileSync(join(__dirname, file), "utf-8").replace(/\r\n/g, "\n");

/**
 * Source checks for the list's styles (Redmine #85302): what a jsdom render cannot compute. Each value
 * is the issue's (A3, A4, B1-B5, D5), not read from the render.
 */
describe("schedule row list scss", () => {
   const scss = read("schedule-row-list.component.scss");
   const rule = (selector: string): string => {
      const start = scss.indexOf(selector + " {");
      return start < 0 ? "" : scss.slice(start, scss.indexOf("\n  }\n", start) + 5);
   };

   it("every rule sits under the modern gate", () => {
      expect(scss.indexOf(":host-context(.viz-shell) {")).toBeGreaterThan(-1);
      expect(scss.replace(/\/\/.*\n/g, "").split(":host-context(.viz-shell) {").length).toBe(2);
      expect(scss.slice(scss.indexOf(":host-context(.viz-shell) {") + 30).includes("\n:host")).toBe(false);
   });

   it("the card is 1px border, radius 8px and the card background (A3a)", () => {
      const card = rule(".schedule-row-list");
      expect(card).toContain("border: 1px solid var(--inet-default-border-color)");
      expect(card).toContain("border-radius: 8px");
      expect(card).toContain("background-color: var(--inet-card-bg-color)");
   });

   it("the header is 36px on the subtle surface with the issue's padding and a 13px/600 title (A3b)", () => {
      const head = rule(".schedule-row-list__head");
      expect(head).toContain("height: 36px");
      expect(head).toContain("background-color: var(--inet-shell-surface-subtle)");
      expect(head).toContain("padding: 0 var(--inet-space-4, 8px) 0 var(--inet-space-5, 12px)");
      expect(head).toContain("border-bottom: 1px solid var(--inet-default-border-color)");
      const title = rule(".schedule-row-list__title");
      expect(title).toContain("font-size: 13px");
      expect(title).toContain("font-weight: 600");
      expect(title).toContain("color: var(--inet-text-color)");
   });

   it("Add is 28px high, 13px, 500, in the text colour (A3c)", () => {
      const add = rule(".schedule-row-list__add");
      expect(add).toContain("height: 28px");
      expect(add).toContain("font-size: 13px");
      expect(add).toContain("font-weight: 500");
      expect(add).toContain("color: var(--inet-text-color)");
   });

   it("rows are 40px (44px coarse), 13px/400 on an 18px line, clamped to two lines (A4)", () => {
      expect(scss).toContain("--sl-row-h: 40px");
      expect(scss).toMatch(/@media \(pointer: coarse\) \{[\s\S]*?--sl-row-h: 44px;[\s\S]*?--sl-hit: 44px/);
      const select = rule(".schedule-row-list__select");
      expect(select).toContain("font-size: 13px");
      expect(select).toContain("font-weight: 400");
      expect(select).toContain("line-height: 18px");
      expect(select).toContain("min-height: var(--sl-row-h)");
      expect(scss).toContain("-webkit-line-clamp: 2");
      expect(rule(".schedule-row-list__row")).toContain("border-top: 1px solid var(--inet-default-border-color)");
   });

   it("selected: neutral fill, a 3px inset bar in the focus ring colour, weight 600, after the hover rule (B1)", () => {
      expect(scss).toContain("background-color: var(--inet-shell-selected-bg-color)");
      expect(scss).not.toContain("--inet-primary-soft-color");
      expect(scss).toContain("box-shadow: inset 3px 0 0 var(--inet-focus-ring-color)");
      const gate = ":where(:not(:root.custom-theme *))"; // a themed page draws neither fill (#85978)
      const hover = scss.indexOf(`&${gate}:hover {\n      background-color: var(--inet-ui-neutral-hover-bg-color)`,
         scss.indexOf(".schedule-row-list__row {"));
      expect(hover).toBeGreaterThan(-1);
      expect(scss.indexOf(`&.is-selected${gate} {\n      background-color: var(--inet-shell-selected-bg-color)`)).toBeGreaterThan(hover);
      expect(scss).toMatch(/&\.is-selected \.schedule-row-list__summary \{\s+font-weight: 600;/);
   });

   it("hover uses the neutral hover token (B2)", () => {
      expect(scss).toContain("background-color: var(--inet-ui-neutral-hover-bg-color)");
   });

   it("the focus ring is 2px, inset, !important with a comment, with a forced-colors fallback (B3, D5b, N7)", () => {
      expect(scss).toContain("outline: 2px solid var(--inet-focus-ring-color) !important;");
      expect(scss).toContain("outline-offset: -2px;");
      expect(scss).toContain("!important beats the global");
      expect(scss).toMatch(/@media \(forced-colors: active\) \{[\s\S]*?outline: 2px solid Highlight !important/);
      expect(scss.replace(/\/\/.*\n/g, "")).not.toContain("--inet-focus-ring-width");
   });

   it("Needs attention is 12px/500 in the dark danger text token with the fallback (B4b)", () => {
      const status = rule(".schedule-row-list__status");
      expect(status).toContain("font-size: 12px");
      expect(status).toContain("font-weight: 500");
      expect(status).toContain("color: var(--inet-dark-danger-text-color, var(--inet-danger-color-dark))");
      expect(status).toContain("flex: 0 0 auto");
   });

   it("the delete button is a 16px glyph in the muted colour on a 36px hit area, radius token (B5)", () => {
      const del = rule(".schedule-row-list__del");
      expect(del).toContain("width: var(--sl-hit)");
      expect(del).toContain("color: var(--inet-text-muted-color)");
      expect(del).toContain("border-radius: var(--inet-radius-md)");
      expect(del).toMatch(/i \{\s+width: 16px;\s+height: 16px;\s+font-size: 16px/);
      expect(scss).toContain("--sl-hit: 36px");
   });

   it("uses only existing tokens: no hard-coded colour", () => {
      expect(scss.replace(/\/\/.*\n/g, "")).not.toMatch(/#[0-9a-fA-F]{3,8}\b/);
   });

   it("the list has no scroll of its own", () => {
      expect(rule(".schedule-row-list")).not.toMatch(/overflow(-y)?: (auto|scroll)/);
      expect(rule(".schedule-row-list__rows")).not.toMatch(/overflow/);
   });

   it("B5: the delete glyph takes the button's muted token, not the icon font's own colour", () => {
      const del = rule(".schedule-row-list__del");
      expect(del).toContain("color: var(--inet-text-muted-color)");
      expect(del).toMatch(/i \{[\s\S]*?color: inherit;/);
   });
});

describe("pane scss: the one scroll region (A2)", () => {
   const condition = read("../conditions/task-condition-pane.component.scss");
   const action = read("../actions/task-action-pane.component.scss");
   const accordion = read("../actions/action-accordian/action-accordion.component.scss");

   it("the Condition region holds pills, card and list, scrolls, and the card stops growing", () => {
      const start = condition.indexOf(":host-context(.viz-shell) > .condition-edit-view > .condition-edit-view__scroll");
      expect(start).toBeGreaterThan(-1);
      const block = condition.slice(start, condition.indexOf("\n}\n", start));
      expect(block).toContain("overflow-y: auto");
      expect(block).toContain("gap: 12px");
      expect(block).toContain("padding: 3px 3px 12px");
      expect(block).toMatch(/> \.card \{\s+flex: 0 0 auto;\s+overflow: visible;/);
   });

   it("the Action region holds form and list, and the accordion does not scroll inside it", () => {
      const start = action.indexOf(":host-context(.viz-shell) > .task-action-pane > .task-action-pane__scroll");
      expect(start).toBeGreaterThan(-1);
      expect(action.slice(start, action.indexOf("\n}\n", start))).toContain("overflow-y: auto");
      expect(accordion).toMatch(/:host-context\(\.task-action-pane__scroll\) \.action-accordion-form \{\s+height: auto;\s+flex-grow: 0;\s+overflow: visible;/);
   });
});

