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
 * Guards the selected-state cue of the three Zoom menus (Feature #80673, shell dark phase 2, PR19b): the
 * composer toolbar's, the physical view's (data source graph pane) and the viewer toolbar's. The current
 * zoom level was marked by the selected fill alone. Each level now also draws a check glyph (U+2713, a
 * text character in the item's text colour, so it follows the selected text token: #E6E0E9 on #4A4750 is
 * 7.02 in the dark shell, #35342F on #DFD9CC is 8.87 in the light shell) in a 1.25rem start gutter
 * reserved on every item of those menus, and is announced with aria-current="true". Zoom In and Zoom Out
 * are commands: they keep the gutter but never draw the glyph or carry aria-current.
 *
 * The cue applies everywhere, the default theme, themed pages and the classic look: an accessibility cue
 * carries no theme or classic guard.
 */
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { readFileSync } from "fs";
import { JSDOM } from "jsdom";
import { dirname, join } from "path";
import postcss, { Declaration, Rule } from "postcss";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const web = join(src, "..", "..", "..");
const app = join(src, "app");

// global.scss compiled by the sass command line in a node child process, comments dropped
const compileGlobal = (): string =>
   execFileSync(execPath, [
      join(web, "node_modules", "sass", "sass.js"),
      `--load-path=${web}`,
      `--load-path=${join(web, "node_modules")}`,
      "--no-source-map",
      "--quiet",
      join(src, "global.scss"),
   ], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");

// a CSS string value with its escapes decoded, quotes kept: "\2713" and "✓" read the same
const decode = (value: string): string =>
   value.replace(/\\([0-9a-f]{1,6})\s?/gi, (_, hex) => String.fromCodePoint(parseInt(hex, 16)));

// the top-level parts of a selector list
const selectors = (rule: Rule): string[] => rule.selectors.map(s => s.replace(/\s+/g, " ").trim());

const decls = (rule: Rule): Declaration[] => rule.nodes.filter((n): n is Declaration => n.type === "decl");

const CHECK = "✓";
const GLYPH = ".dropdown-item.zoom-option.selected::before";
const ITEM = ".zoom-menu .dropdown-item";
const GUTTER = ".zoom-menu .dropdown-item::before";
const CUSTOM_ROW = ".zoom-menu .custom-zoom";

describe("shell selected cue: the Zoom menus (PR19b)", () => {
   let root: postcss.Root;

   beforeAll(() => {
      root = postcss.parse(compileGlobal());
   }, 60000);

   // the rules whose selector list names `selector`
   const rulesFor = (selector: string): Rule[] => {
      const out: Rule[] = [];
      root.walkRules(rule => {
         if(selectors(rule).includes(selector)) {
            out.push(rule);
         }
      });

      return out;
   };

   it("draws a check glyph on the selected zoom level", () => {
      const rules = rulesFor(GLYPH);
      expect(rules.length, `one rule names ${GLYPH}`).toBe(1);

      const list = decls(rules[0]);
      const content = list.filter(d => d.prop === "content").map(d => decode(d.value).replace(/\s*\/\s*/, " / "));

      // the plain form first, then the alt-text form: an engine that drops the alt form keeps the plain one
      expect(content, "two content declarations, plain then empty alt text").toEqual([
         `"${CHECK}"`,
         `"${CHECK}" / ""`,
      ]);
      expect(list.find(d => d.prop === "color")?.value, "the glyph takes the item's text colour").toBe("currentColor");
   });

   it("lays every zoom item out as a flex row, so the label starts at the gutter's end", () => {
      // R1 (owner memo r2): an inline-block gutter left a collapsed space before the label (about 0.25em,
      // 3 CSS px in the viewer), so the labels sat right of the viewer's Custom row. As a flex row the
      // gutter is its own item and the label text an anonymous one, whose leading space is dropped.
      const rules = rulesFor(ITEM);
      expect(rules.length, `one rule names ${ITEM}`).toBe(1);
      expect(Object.fromEntries(decls(rules[0]).map(d => [d.prop, d.value]))).toEqual({
         display: "flex",
         "align-items": "baseline",
      });

      // the gutter is a fixed flex item, never inline-block, never floated: no whitespace width in play
      const gutter = Object.fromEntries(decls(rulesFor(GUTTER)[0]).map(d => [d.prop, d.value]));
      expect(gutter.display, "the gutter is not inline-block").toBeUndefined();
      expect(gutter.float, "the gutter is not floated").toBeUndefined();
      expect(gutter.flex, "the gutter neither grows nor shrinks").toBe("none");

      // logical sides only: the item padding is Bootstrap's symmetric padding, the Custom row pads its start
      // side, and a flex row starts at the inline start, so the cue and labels mirror in RTL
      for(const rule of [...rulesFor(ITEM), ...rulesFor(GUTTER), ...rulesFor(CUSTOM_ROW)]) {
         for(const d of decls(rule)) {
            expect(d.prop, `${rule.selector}: no physical side`).not.toMatch(/-(left|right)$|^(left|right)$/);
         }
      }
   });

   it("reserves the gutter on every item of a zoom menu", () => {
      const rules = rulesFor(GUTTER);
      expect(rules.length, `one rule names ${GUTTER}`).toBe(1);

      const list = Object.fromEntries(decls(rules[0]).map(d => [d.prop, d.value]));
      expect(list).toEqual({ content: "\"\"", flex: "none", width: "1.25rem" });

      // the glyph rule outranks the gutter rule on a level item (both draw ::before): 0,3,1 over 0,2,1
      const classes = (s: string) => (s.match(/\.[\w-]+/g) || []).length;
      expect(classes(GLYPH)).toBeGreaterThan(classes(GUTTER));

      // the viewer's Custom row is not an item: the item padding plus the same gutter lines its label up
      const custom = rulesFor(CUSTOM_ROW);
      expect(custom.length, `one rule names ${CUSTOM_ROW}`).toBe(1);
      expect(Object.fromEntries(decls(custom[0]).map(d => [d.prop, d.value]))).toEqual({
         "padding-inline-start": `calc(var(--bs-dropdown-item-padding-x) + ${list.width})`,
      });

      // and no utility class pads its start side (px-3 or ps-* is !important and would win)
      const viewer = new JSDOM(readFileSync(join(app, "vsobjects", "viewer-app.component.html"), "utf-8"))
         .window.document as Document;
      const rows: Element[] = Array.from(viewer.querySelectorAll(".zoom-menu .custom-zoom"));
      expect(rows.length, "one Custom row in the viewer's zoom menu").toBe(1);
      expect(Array.from(rows[0].classList).filter(c => /^p[xs]-/.test(c)), "no start padding utility").toEqual([]);
   });

   it("draws the cue on themed and classic pages too", () => {
      const found: Rule[] = [];
      root.walkRules(rule => {
         if(/zoom-(option|menu)/.test(rule.selector)) {
            found.push(rule);
         }
      });

      expect(found.length, "the item row, the gutter, the Custom row and the glyph rules").toBe(4);

      for(const rule of found) {
         // top level: no @media, @supports or @layer around it
         expect(rule.parent?.type, rule.selector).toBe("root");

         for(const s of selectors(rule)) {
            expect(s, "no theme, classic, shell or host guard").not.toMatch(
               /custom-theme|viz-classic|viz-shell|shell-dark|:root|\bbody\b|:host|:where|:is\(|:not\(/);
         }
      }
   });

   // ---------------------------------------------------------------------------------------------------
   // the templates

   const MENUS = [
      {
         name: "composer toolbar",
         path: join(app, "composer", "gui", "toolbar", "composer-toolbar.component.html"),
         opts: "ZoomOptions",
         levels: ["ZOOM_20", "ZOOM_60", "ZOOM_100", "ZOOM_140", "ZOOM_180"],
      },
      {
         name: "physical graph pane",
         // #85747: a real menu with menu keyboard handling
         menuRoles: true,
         path: join(app, "portal", "data", "data-datasource-browser", "datasources-database",
            "database-physical-model", "physical-graph-pane", "physical-graph-pane.component.html"),
         opts: "ZoomOptions",
         levels: ["ZOOM_40", "ZOOM_60", "ZOOM_100", "ZOOM_140", "ZOOM_160"],
      },
      {
         name: "viewer toolbar",
         path: join(app, "vsobjects", "viewer-app.component.html"),
         opts: "zoomOptions",
         selector: ".zoom-menu:not(.mobile-zoom-menu)",
         levels: ["ZOOM_FIT_WIDTH", "ZOOM_FIT", "ZOOM_40", "ZOOM_60", "ZOOM_100", "ZOOM_140", "ZOOM_160"],
      },
      {
         // #10162: the phone toolbar's own menu, presets only
         name: "viewer mobile toolbar",
         path: join(app, "vsobjects", "viewer-app.component.html"),
         opts: "zoomOptions",
         selector: ".mobile-zoom-menu",
         levels: ["ZOOM_FIT_WIDTH", "ZOOM_FIT", "ZOOM_60", "ZOOM_100", "ZOOM_140"],
      },
   ];

   it("marks the selected level with aria-current", () => {
      for(const menu of MENUS) {
         const doc: Document = new JSDOM(readFileSync(menu.path, "utf-8")).window.document;
         // every .zoom-menu of the template is listed above, so a new one cannot go unchecked
         expect(doc.querySelectorAll(".zoom-menu").length, `${menu.name}: .zoom-menu count`)
            .toBe(MENUS.filter(m => m.path === menu.path).length);
         const zoomMenus: Element[] = Array.from(doc.querySelectorAll(menu.selector ?? ".zoom-menu"));
         expect(zoomMenus.length, `${menu.name}: one menu`).toBe(1);

         const items: Element[] = Array.from(zoomMenus[0].querySelectorAll(".dropdown-item"));
         const option = (el: Element) => (el.getAttribute("(click)") || "").match(/zoomLayout\((\w+)\.(\w+)\)/);
         const levels: string[] = [];

         for(const item of items) {
            const m = option(item);
            expect(m, `${menu.name}: every item zooms`).not.toBeNull();
            expect(m[1]).toBe(menu.opts);
            const level = m[2];
            const ariaAttrs = item.getAttributeNames().filter(a => a.includes("aria-current"));

            if(level === "ZOOM_IN" || level === "ZOOM_OUT") {
               // a command: no aria-current, no glyph
               expect(ariaAttrs, `${menu.name} ${level}: no aria-current`).toEqual([]);
               expect(item.classList.contains("zoom-option"), `${menu.name} ${level}: draws no glyph`).toBe(false);
            }
            else {
               levels.push(level);
               const selected = `isZoomItemSelected(${menu.opts}.${level})`;
               expect(item.classList.contains("zoom-option"), `${menu.name} ${level}: a zoom option`).toBe(true);
               expect(item.getAttribute("[class.selected]"), `${menu.name} ${level}: .selected`).toBe(selected);
               expect(ariaAttrs, `${menu.name} ${level}: one aria-current binding`).toEqual(["[attr.aria-current]"]);
               expect(item.getAttribute("[attr.aria-current]"), `${menu.name} ${level}: aria-current while selected`)
                  .toBe(`${selected} ? 'true' : null`);
            }
         }

         expect(levels, `${menu.name}: the levels`).toEqual(menu.levels);

         // no role anywhere in the menu: no role change against BASE, which has none. The physical graph
         // pane is the exception (#85747 K4): menu, menuitem and menuitemradio
         const all: Element[] = [zoomMenus[0], ...Array.from(zoomMenus[0].querySelectorAll("*"))];
         const roles = all
            .flatMap(el => el.getAttributeNames().filter(a => /^\[?(attr\.)?role\]?$/.test(a)));

         if(menu.menuRoles) {
            expect(zoomMenus[0].getAttribute("role"), menu.name).toBe("menu");
            expect(items.map(el => el.getAttribute("role")), menu.name)
               .toEqual(["menuitem", "menuitem", ...menu.levels.map(() => "menuitemradio")]);
         }
         else {
            expect(roles, `${menu.name}: no role attribute`).toEqual([]);
         }
      }
   });
});

// Bug #84707: in the compact band the Zoom rows live in the merged Layout menu, as radio rows. The Classic
// .zoom-menu above is still in the template for the other looks.
describe("shell selected cue: the merged Layout menu (Bug #84707)", () => {
   const html = readFileSync(join(app, "composer", "gui", "toolbar", "composer-toolbar.component.html"), "utf-8");

   it("C20: the five presets are menuitemradio rows with aria-checked, no aria-current, no .zoom-option", () => {
      const doc: Document = new JSDOM(html).window.document;
      const menu = doc.querySelector(".layout-menu");

      expect(menu.getAttribute("role")).toBe("menu");
      expect(menu.querySelectorAll("[aria-current], [\\[attr\\.aria-current\\]]").length).toBe(0);
      expect(menu.querySelectorAll(".zoom-option").length).toBe(0);

      const radio = menu.querySelector("[role=menuitemradio]");
      expect(radio.getAttribute("[attr.aria-checked]")).toBe("isZoomItemSelected(preset.zoom)");
      expect(radio.getAttribute("[class.selected]")).toBe("isZoomItemSelected(preset.zoom)");
   });

   it("C18: Zoom In and Zoom Out are plain menuitems that never carry the check", () => {
      const doc: Document = new JSDOM(html).window.document;

      for(const cls of [".layout-zoom-in", ".layout-zoom-out"]) {
         const row = doc.querySelector(`.layout-menu ${cls}`);
         expect(row.getAttribute("role")).toBe("menuitem");
         expect(row.getAttributeNames().filter(a => a.includes("aria-checked") || a.includes("selected"))).toEqual([]);
      }
   });
});
