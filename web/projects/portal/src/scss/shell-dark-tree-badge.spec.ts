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
 * Guards the binding tree's used-count badge (#9443) in the dark shell (Feature #80673, shell dark
 * phase 2). The badge's rule is keyed on .viz-shell (on body) and .shell-dark is on html, so the dark
 * value comes from a value swap, PR13's pattern: each declaration reads an existing dark-only role
 * with today's light value as the fallback. The dark shell gets a neutral pill (strong border fill,
 * strong text) in place of the brown primary mix; the light shell compiles identically, and inside
 * content the roles are reset to initial so the fallback applies there too.
 *
 * The pill edge is under 3:1 against the tree surfaces. That is accepted: the count text carries the
 * meaning (#E6E0E9 on #5E5A66, 5.18, 1.4.3); the pill is decorative.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const app = join(src, "app");
const read = (...p: string[]) => readFileSync(join(...p), "utf-8");

// the block that starts at the first match of `start` and ends at its matching brace
function block(text: string, start: RegExp): string {
   const i = text.search(start);

   // a missing anchor must fail the test, not hand an empty block to a not.toContain
   if(i < 0) {
      throw new Error(`anchor not found: ${start}`);
   }

   let depth = 0;

   for(let j = text.indexOf("{", i); j < text.length; j++) {
      if(text[j] === "{") {
         depth++;
      }
      else if(text[j] === "}" && --depth === 0) {
         return text.slice(i, j + 1);
      }
   }

   return text.slice(i);
}

// the declarations of a flat block, whitespace collapsed
const declarations = (body: string): string[] =>
   body.slice(body.indexOf("{") + 1, body.lastIndexOf("}"))
      .replace(/\/\/[^\n]*/g, "")
      .split(";").map(d => d.replace(/\s+/g, " ").trim()).filter(d => d.length > 0);

// the literal a `$name: #rrggbb;` Sass variable holds
function sassLiteral(text: string, name: string): string {
   const m = text.match(new RegExp(`^\\$${name}:\\s*(#[0-9a-f]{6});`, "im"));

   if(!m) {
      throw new Error(`no literal for $${name}`);
   }

   return m[1].toUpperCase();
}

// sRGB channels of #rrggbb
function channels(color: string): number[] {
   const hex = color.trim().match(/^#([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})$/i);

   if(!hex) {
      throw new Error(`unparsed colour: ${color}`);
   }

   return hex.slice(1).map(h => parseInt(h, 16));
}

// WCAG 2.x relative luminance
const luminance = (color: string): number => {
   const [r, g, b] = channels(color).map(c => {
      const s = c / 255;
      return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
   });

   return 0.2126 * r + 0.7152 * g + 0.0722 * b;
};

// WCAG 2.x contrast ratio
const contrast = (fg: string, bg: string): number => {
   const [hi, lo] = [luminance(fg), luminance(bg)].sort((a, b) => b - a);
   return (hi + 0.05) / (lo + 0.05);
};

// a ratio pinned to two places, by an explicit difference
const expectRatio = (actual: number, expected: number, what: string) =>
   expect(Math.abs(actual - expected), `${what}: ${actual.toFixed(3)} vs ${expected}`).toBeLessThanOrEqual(0.01);

const TREE_NODE = join(app, "widget", "tree", "tree-node.component.scss");

describe("shell dark tree badge (#9443)", () => {
   it("gives the used-count badge a neutral dark pill", () => {
      const badge = declarations(block(read(TREE_NODE), /:host-context\(\.viz-shell\) \.tree-node-used\s*\{/));
      const colours = badge.filter(d => /^(background|color)\s*:/.test(d));

      expect(colours, "the two colour declarations swap to dark-only roles, today's values the fallback").toEqual([
         "background: var(--inet-dark-border-strong-color, color-mix(in srgb, var(--inet-primary-color) 35%, " +
            "var(--inet-shell-surface-default)))",
         "color: var(--inet-dark-stroke-color, var(--inet-primary-text-color))",
      ]);
      expect(badge.filter(d => /--inet-dark-|shell-dark/.test(d)), "no other declaration reads a dark role")
         .toHaveLength(2);

      // the roles: defined for the dark shell, listed as dark-only, reset to initial inside content
      const dark = read(src, "scss", "_shell-dark.scss");
      expect(dark).toContain("--inet-dark-border-strong-color: var(--inet-shell-border-strong);");
      expect(dark).toContain("--inet-shell-border-strong: #{$dark-border-strong};");
      expect(dark).toContain("--inet-dark-stroke-color: var(--inet-text-strong-color);");
      expect(dark).toContain("--inet-text-strong-color: #{$dark-text-strong};");

      const onlyList = dark.match(/\$dark-only-tokens:([^;]*);/);
      expect(onlyList, "the dark-only token list").not.toBeNull();
      const only = onlyList![1].split(",").map(t => t.trim());
      expect(only).toContain("border-strong-color");
      expect(only).toContain("stroke-color");
      expect(dark, "inside content each dark-only role falls back to the light value")
         .toMatch(/@each \$role in \$dark-only-tokens \{\s*--inet-dark-#\{\$role\}: initial;/);

      // the colours, read from _shell-dark.scss: pill $dark-border-strong, text $dark-text-strong; the
      // tree is $dark-surface-default (--inet-shell-surface-default), the left container
      // $dark-surface-subtle (--inet-shell-surface-subtle), a selected row $dark-selected-bg
      // (--inet-shell-selected-bg-color)
      const pill = sassLiteral(dark, "dark-border-strong");
      const text = sassLiteral(dark, "dark-text-strong");
      const tree = sassLiteral(dark, "dark-surface-default");
      const left = sassLiteral(dark, "dark-surface-subtle");
      const selected = sassLiteral(dark, "dark-selected-bg");
      expect([pill, text, tree, left, selected]).toEqual(["#5E5A66", "#E6E0E9", "#252428", "#2D2B30", "#4A4750"]);

      expectRatio(contrast(text, pill), 5.18, "count text on the pill (1.4.3)");
      expect(contrast(text, pill)).toBeGreaterThanOrEqual(4.5);
      expectRatio(contrast(pill, tree), 2.30, "pill against the tree");
      expectRatio(contrast(pill, left), 2.09, "pill against the left container");
      expectRatio(contrast(pill, selected), 1.36, "pill against a selected row");

      // before, for the record: #F6C590 ($dark-primary-text) on the brown mix #644223
      expect(sassLiteral(dark, "dark-primary-text")).toBe("#F6C590");
      expectRatio(contrast("#F6C590", "#644223"), 5.67, "today's text on the brown pill");
      expectRatio(contrast("#644223", tree), 1.72, "today's brown pill against the tree");
   });
});
