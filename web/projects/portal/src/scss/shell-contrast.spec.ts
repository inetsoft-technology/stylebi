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
 * Guards Bug #85041 (contrast in the modern shell, WCAG 1.4.3 and 1.4.11): the rules of
 * _shell-contrast.scss, the gates that keep them off every other look, and the component rules
 * that read a token with their earlier value as the fallback. Ratios are computed from the CSS
 * values; nothing is rendered.
 */
import { execFileSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { execPath } from "node:process";
import { join, dirname } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const web = join(__dirname, "..", "..", "..", "..");
const app = join(__dirname, "..", "app");

const LIGHT = ":where(:root:not(.custom-theme):not(.shell-dark)) body.viz-shell";
const MODERN = ":where(:root:not(.custom-theme)) body.viz-shell";
const DARK = ":where(:root.shell-dark:not(.custom-theme)) body.viz-shell";
// the no-fill, light-text editor on a dark dashboard, whose box is the dark viz surface
const DARK_EDITOR_BOX = ".component-input--no-fill.component-input--light-text";
const DARK_EDITOR = `${DARK} .component-input:not(.component-input--dark-fill, ` +
   `.vs-pane.composer-surface--dark ${DARK_EDITOR_BOX})`;

interface Rule {
   selectors: string[];
   body: string;
}

// compiled by the sass command line in a node child process (sass's JS API refuses to compile in
// jsdom), comments stripped
function compile(file: string): string {
   return execFileSync(execPath, [
      join(web, "node_modules", "sass", "sass.js"),
      `--load-path=${web}`,
      `--load-path=${join(web, "node_modules")}`,
      "--no-source-map",
      "--quiet",
      file,
   ], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");
}

// split a selector list at its top-level commas
function split(head: string): string[] {
   const result: string[] = [];
   let depth = 0;
   let from = 0;

   for(let i = 0; i < head.length; i++) {
      if(head[i] === "(") {
         depth++;
      }
      else if(head[i] === ")") {
         depth--;
      }
      else if(head[i] === "," && depth === 0) {
         result.push(head.substring(from, i));
         from = i + 1;
      }
   }

   result.push(head.substring(from));
   return result.map(s => s.replace(/\s+/g, " ").trim());
}

function parse(css: string): Rule[] {
   return [...css.matchAll(/([^{};]+)\{([^{}]*)\}/g)].map(m => ({
      selectors: split(m[1]),
      body: m[2].replace(/\s+/g, " ").trim(),
   }));
}

function luminance(hex: string): number {
   const channel = (i: number): number => {
      const c = parseInt(hex.substring(i, i + 2), 16) / 255;
      return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
   };

   return 0.2126 * channel(1) + 0.7152 * channel(3) + 0.0722 * channel(5);
}

function contrast(a: string, b: string): number {
   const x = luminance(a);
   const y = luminance(b);
   return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
}

describe("modern shell contrast (#85041)", () => {
   let rules: Rule[];

   beforeAll(() => {
      rules = parse(compile(join(__dirname, "..", "global.scss")));
   }, 120000);

   // the declarations of every rule that lists the selector, joined
   const bodyOf = (selector: string): string =>
      rules.filter(r => r.selectors.includes(selector)).map(r => r.body).join(" ");

   it("declares the tokens in the light modern shell only", () => {
      const tokens = bodyOf(LIGHT);

      for(const declaration of [
         "--inet-accent-text-color: color-mix(in srgb, var(--inet-primary-color) 72%, black);",
         "--inet-accent-edge-color: #B4610F;",
         "--inet-shelf-hint-opacity: 0.75;",
         "--inet-shelf-accent-hint-opacity: 1;",
         "--inet-inline-editor-focus-color: #B4610F;",
         "--inet-drag-ghost-edge: #65686E;",
         "--inet-console-warning-color: #B7791F;",
      ]) {
         expect(tokens).toContain(declaration);
      }

      // declared under no other gate, so every var() reader keeps its fallback elsewhere; the editor's focus border
      // also has its dark shell rule
      const names = /--inet-(accent-text|accent-edge|shelf-|inline-editor|drag-ghost|console-warning)/;
      const others = rules.filter(r => !r.selectors.includes(LIGHT) && new RegExp(names.source + "[\\w-]*:")
         .test(r.body));
      expect(others.map(r => r.selectors)).toEqual([[DARK_EDITOR]]);
   });

   // Bug #85233: the dark shell takes the light shell's focus border on a light editor box, and keeps the template's
   // fallback on a dark one
   it("gives the dark shell's in-place text editor a focus border that reads on its box", () => {
      expect(bodyOf(DARK_EDITOR)).toBe("--inet-inline-editor-focus-color: #B4610F;");

      const html = readFileSync(join(app, "widget/auto-complete/auto-complete-text.component.html"), "utf-8");
      expect(html).toContain(`[class.component-input--dark-fill]="darkFill"`);
      const fallback = html.match(/var\(--inet-inline-editor-focus-color, (#[0-9a-f]{6})\)/)[1];
      const focus = token(DARK_EDITOR, "--inet-inline-editor-focus-color");

      // the excluded box is the one the composer paints dark
      const darkBox = rules.filter(r => r.selectors.some(s => s.endsWith(`.component-input${DARK_EDITOR_BOX}`)));
      expect(darkBox.map(r => r.body)).toEqual(["background-color: var(--inet-viz-surface-dark) !important;"]);

      // light boxes: the white default and a light author fill
      for(const box of ["#FFFFFF", "#FFF4E5"]) {
         expect(contrast(focus, box), `${focus} on ${box}`).toBeGreaterThanOrEqual(3);
      }

      // dark boxes: the dark viz surface and a dark author fill keep the better colour
      for(const box of [token(":root", "--inet-viz-surface-dark"), "#1F3A5F", "#333333"]) {
         expect(contrast(fallback, box), `${fallback} on ${box}`).toBeGreaterThanOrEqual(3);
         expect(contrast(fallback, box), box).toBeGreaterThan(contrast(focus, box));
      }
   });

   it.each([
      [`${LIGHT} .chart-style-pane--modern .multi-style-pane`, "opacity: 1; color: var(--inet-text-color);"],
      [`${LIGHT} .color-pane__scope-option.color-pane__scope-option--on`,
         "color: var(--inet-button-primary-text-color);"],
      [`${LIGHT} wizard-new-object .wizard-add`, "opacity: 1;"],
      [`${LIGHT} wizard-new-object .wizard-add.wizard-add--accent`, "color: var(--inet-accent-text-color);"],
      [`${LIGHT} .object-sub-type-pane .object-sub-type.bd-primary`, "border-color: var(--inet-accent-edge-color);"],
      [`${LIGHT} .tooltip.fade.show`, "opacity: var(--bs-tooltip-opacity, 0.9);"],
      [`${LIGHT} .search-result.txt-primary`, "color: inherit; border-color: var(--inet-accent-edge-color);"],
      [`${LIGHT} .search-result.txt-primary:not(.bd-highlight-med)`,
         "outline-color: var(--inet-accent-edge-color) !important;"],
      [`${LIGHT} .ws-assembly-graph-pane .ws-assembly-graph-element--dimmed .ws-assembly-connector-arrow`,
         "fill: var(--inet-ws-connection-muted); stroke: var(--inet-ws-connection-muted);"],
      [`${LIGHT} .ws-assembly-graph-pane .ws-assembly-graph-element--dimmed ` +
         ".ws-assembly-connector-arrow--composition-warning",
         "fill: var(--inet-ws-connection-muted); stroke: var(--inet-ws-connection-muted);"],
      [`${LIGHT} .ws-assembly-graph-pane .ws-graph-thumbnail.ws-assembly-graph-element--dimmed` +
         ".ws-assembly-graph-element--primary .ws-assembly-thumbnail-image",
         "background-color: transparent; color: var(--inet-accent-edge-color);"],
      [`${LIGHT} .ws-assembly-graph-pane`, "--inet-ws-connection-muted: var(--inet-shell-border-control);"],
      [`${LIGHT} .ws-assembly-graph-pane .ws-assembly-graph-element--dimmed`, "opacity: 1;"],
      [`${LIGHT} .ws-assembly-graph-pane .ws-graph-thumbnail.ws-assembly-graph-element--dimmed ` +
         ".ws-graph-thumbnail__title", "color: var(--inet-text-muted-color);"],
      [`${LIGHT} .sqp-section-label`, "color: var(--inet-text-muted-color);"],
      [`${LIGHT} .sqp-empty-text.sqp-empty-text--warn`, "color: var(--inet-warning-color-dark);"],
      [`${LIGHT} .sqp-condition-edit-hint`, "color: var(--inet-accent-text-color);"],
      [`${LIGHT} .chart-area__axis-surface:not(.chart-area__axis-surface--static) .label.txt-primary:not(.viz-dark *)`,
         "color: var(--inet-accent-text-color);"],
      [`${LIGHT} .CodeMirror-linenumber`, "color: var(--inet-text-muted-color);"],
      [`${MODERN} .viewer-clear-all-badge`, "--inet-clear-badge-text: var(--inet-button-primary-text-color);"],
      [`${MODERN} .vs-pane .object-editor.moving-resizing`, "opacity: 1;"],
      [`${MODERN} .vs-pane .object-editor.moving-resizing > .object`, "opacity: 0.5 !important;"],
      [`${MODERN} .object-editor:not(.viz-dark) > .lock-icon`,
         "background: var(--inet-toolbar-bg-color); opacity: 0.8;"],
   ])("%s", (selector, declarations) => {
      expect(bodyOf(selector)).toContain(declarations);
   });

   it("rings the wizard's selected object and clears the frame colour under it", () => {
      const head = `${LIGHT} .vs-wizard-pane .wizard-object-container .object-border.selected-bd`;
      expect(bodyOf(head)).toBe("border-color: transparent !important;");
      expect(bodyOf(head + "::after")).toContain("border: 1px solid var(--inet-accent-edge-color);");
   });

   it("colours links in the shell and gives dashboard content today's colours back", () => {
      const shell = bodyOf(LIGHT);
      const content = rules.filter(r => r.selectors.some(s => s.startsWith(`${LIGHT} :where(.vs-pane,`)));
      expect(content.length).toBe(1);

      for(const scope of [".viewer-root", ".vs-combo-box__list", ".vs-annotation__tooltip",
                          ".layout-pane .object-container", ".ck-editor__editable"]) {
         expect(content[0].selectors[0]).toContain(scope);
      }

      for(const name of ["--inet-link-color", "--inet-link-hover-color", "--bs-link-color", "--bs-link-hover-color"]) {
         expect(shell).toContain(`${name}: #9C5813;`);
         expect(content[0].body).toContain(`${name}: #C96F12;`);
      }

      expect(shell).toContain("--bs-link-color-rgb: 156, 88, 19;");
      expect(content[0].body).toContain("--bs-link-color-rgb: 201, 111, 18;");
      expect(content[0].body).toContain("--bs-link-hover-color-rgb: 201, 111, 18;");
   });

   // the last declared value of a token among the rules listing the selector
   const token = (selector: string, name: string): string => {
      const found = [...bodyOf(selector).matchAll(new RegExp(`(?:^|[;\\s])${name}:\\s*([^;]+);`, "g"))];
      expect(found.length, `${name} under ${selector}`).toBeGreaterThan(0);
      return found[found.length - 1][1].trim();
   };

   it("meets the ratios between the compiled tokens", () => {
      // the light modern surfaces and lines (#84908), and the base tokens
      const cool = ":root:where(:has(> body.viz-shell):not(.custom-theme):not(.shell-dark))";
      const root = ":root";
      const canvas = token(cool, "--inet-shell-surface-canvas");
      const subtle = token(cool, "--inet-shell-surface-subtle");
      const surfaces = ["#FFFFFF", canvas, subtle];

      // accent text: the primary mixed with black, as declared
      const share = Number(token(LIGHT, "--inet-accent-text-color").match(/ (\d+)%, black\)$/)[1]) / 100;
      const primary = token(root, "--inet-primary-color");
      const accentText = "#" + [1, 3, 5].map(i => Math.round(parseInt(primary.substring(i, i + 2), 16) * share)
         .toString(16).padStart(2, "0")).join("");

      for(const surface of surfaces) {
         expect(contrast(accentText, surface), `accent text on ${surface}`).toBeGreaterThanOrEqual(4.5);
         expect(contrast(token(LIGHT, "--inet-link-color"), surface), `link on ${surface}`)
            .toBeGreaterThanOrEqual(4.5);
      }

      // accent edge: also the wizard paper and a dark-marked object
      for(const surface of [...surfaces, "#F8F7F4", "#1C1B1F"]) {
         expect(contrast(token(LIGHT, "--inet-accent-edge-color"), surface), `edge on ${surface}`)
            .toBeGreaterThanOrEqual(3);
      }

      // muted text on the dimmed worksheet node; the control border line on the canvas
      expect(contrast(token(cool, "--inet-text-muted-color"), token(root, "--inet-composer-dimmed-bg")))
         .toBeGreaterThanOrEqual(4.5);
      expect(contrast(token(cool, "--inet-shell-border-control"), canvas)).toBeGreaterThanOrEqual(3);
      expect(contrast(token(LIGHT, "--inet-drag-ghost-edge"), "#FFFFFF")).toBeGreaterThanOrEqual(3);
      expect(contrast(token(LIGHT, "--inet-console-warning-color"), "#FFFFFF")).toBeGreaterThanOrEqual(3);
   });

   it.each([
      ["binding/editor/data-editor.component.scss", ".field-mc-hint",
         "opacity: var(--inet-shelf-hint-opacity, 0.5);"],
      ["binding/editor/data-editor.component.scss", ".field-mc-hint.txt-primary",
         "color: var(--inet-accent-text-color, var(--inet-primary-color)); " +
         "opacity: var(--inet-shelf-accent-hint-opacity, 0.5);"],
      ["widget/console-dialog/console-dialog.component.scss", ".level-counter .message-warning-icon",
         "color: var(--inet-console-warning-color, orange);"],
      ["vsobjects/viewer-app.component.scss", "viewer-clear-all-badge", "color: var(--inet-clear-badge-text, #fff);"],
      ["composer/gui/toolbox/toolbox-pane.component.scss",
         ":host-context(body.viz-shell):host-context(html:not(.custom-theme)) .toolbox-components__head:focus-visible",
         "outline: 2px solid var(--inet-focus-ring-color) !important; outline-offset: -2px;"],
      ["widget/dialog/sql-query-dialog/sql-query-dialog.component.scss", ".sqd-datasource",
         "flex: 0 1 240px; min-width: 0;"],
      ["widget/dialog/sql-query-dialog/sql-query-dialog.component.scss", ".sqd-name-field",
         "flex: 1; max-width: 360px; min-width: 180px;"],
   ])("%s %s", (file, selector, declarations) => {
      const found = parse(compile(join(app, file)))
         .filter(r => r.selectors.some(s => s === selector || s.endsWith(selector)))
         .map(r => r.body).join(" ");
      expect(found).toContain(declarations);
   }, 60000);

   // the primary label keeps full opacity: its rule ties .field-mc-hint.txt-primary and follows it
   it("orders the shelf hint rules so the primary label stays opaque", () => {
      const heads = parse(compile(join(app, "binding/editor/data-editor.component.scss")))
         .map(r => r.selectors[0]);
      expect(heads.indexOf(".txt-primary.primary-label"))
         .toBeGreaterThan(heads.indexOf(".field-mc-hint.txt-primary"));
   }, 60000);
});
