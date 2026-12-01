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

import { encapsulateStyle } from "@angular/compiler";
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { readdirSync, readFileSync, statSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

// Drop feedback on the composer canvas takes the two-tone overlay pair from PR8
// (_composer-overlay.scss): the drop zone and drop target outlines, the wash over a drop target,
// and the selection-container insertion bars with their terminal dot.

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const read = (...p: string[]) => readFileSync(join(...p), "utf-8");

function scssFiles(dir: string): string[] {
   return readdirSync(dir).flatMap(name => {
      const p = join(dir, name);
      return statSync(p).isDirectory() ? scssFiles(p) : p.endsWith(".scss") ? [p] : [];
   });
}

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

// a global rule in _themeable.scss, anchored at the start of a line so a longer selector such as
// `.x .bg-highlight-color {` cannot satisfy it; pinned by content, so an insertion above it changes nothing
const globalRuleStart = (selector: string) => new RegExp(String.raw`^${escape(selector)}\s*\{`, "m");
const globalRuleCount = (text: string, selector: string) =>
   (text.match(new RegExp(globalRuleStart(selector).source, "gm")) || []).length;

const app = join(src, "app");
const EDITOR = join(app, "composer/gui/vs/editor/editable-object-container.component.scss");
const CHILDREN = join(app, "composer/gui/vs/objects/selection/composer-selection-container-children.component.scss");
const VIEWER_CHILDREN = join(app, "vsobjects/objects/selection/vs-selection-container-children.component.scss");
const CHILDREN_HTML = join(app, "composer/gui/vs/objects/selection/composer-selection-container-children.component.html");
// N: the smallest paddingHeight at which every bottom-edge dot is whole without the last-row nudge (measured live:
// the padding row's and the editor's dots need 6px, the last child's and the last title row's 4px). Below it the
// padding div carries .padding-tight and the nudges apply
const N = 6;
const TIGHT_BINDING = `[class.padding-tight]="paddingHeight < ${N}"`;

const GATE = ":host-context(:root:where(:not(.custom-theme)))";
const PREFIX = ":root:where(:not(.custom-theme))";
// the descendant form: whitespace before [_nghost-c1], so the host is matched as an element and not as the root.
// Covers `PREFIX [_nghost-c1] X` and the :host-context(GATE-selector <ancestor>) form `PREFIX <ancestor> [_nghost-c1] X`
const DESCENDANT_GATE = /^:root:where\(:not\(\.custom-theme\)\)\s+(?:[^\[]*?\s)?\[_nghost-c1\]/;
const escape = (s: string) => s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
const STROKE_BAR = /2px solid var\(--inet-composer-overlay-stroke,\s*var\(--inet-drag-drop-highlight-color\)\)\s*!important/;

// a component stylesheet compiled by the sass command line in a node child process (as
// shell-palette.spec.ts does: sass's JS API refuses to compile under jsdom), CSS comments stripped
const compiled = new Map<string, string>();
const compile = (file: string): string => {
   if(!compiled.has(file)) {
      const web = join(src, "..", "..", "..");
      compiled.set(file, execFileSync(execPath, [
         join(web, "node_modules", "sass", "sass.js"),
         `--load-path=${web}`,
         `--load-path=${join(web, "node_modules")}`,
         "--no-source-map",
         "--quiet",
         file,
      ], { encoding: "utf-8", maxBuffer: 16 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, ""));
   }

   return compiled.get(file);
};

// the stylesheet as Angular scopes it for the component (emulated encapsulation)
const encapsulated = (file: string): string => encapsulateStyle(compile(file), "c1");

// split a selector list at its top-level commas (:is() and :has() hold commas of their own)
function selectorList(text: string): string[] {
   const out: string[] = [];
   let depth = 0;
   let start = 0;

   for(let i = 0; i < text.length; i++) {
      if(text[i] === "(") {
         depth++;
      }
      else if(text[i] === ")") {
         depth--;
      }
      else if(text[i] === "," && depth === 0) {
         out.push(text.slice(start, i));
         start = i + 1;
      }
   }

   out.push(text.slice(start));
   return out.map(s => s.replace(/\s+/g, " ").trim()).filter(s => s.length > 0);
}

interface Rule {
   selectors: string[];
   body: string;
   index: number;
}

// the innermost rules of flat CSS, in source order
function rules(css: string): Rule[] {
   return [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)]
      .map(m => ({ selectors: selectorList(m[1]), body: m[2], index: m.index }));
}

// the declarations every rule naming exactly `selector` applies to it, in source order
const declarationsOf = (css: string, selector: string): string =>
   rules(css).filter(r => r.selectors.includes(selector)).map(r => r.body).join(";");

// the number of GATE selectors in the source, line comments left out. The gate is counted by its opening
// (up to the :where() close), so :host-context(GATE-selector <ancestor>) forms, which carry the same
// gate plus a required ancestor (the first-child editor dot), count too
const sourceGates = (file: string): number =>
   (read(file).replace(/\/\/.*$/mg, "").match(new RegExp(escape(GATE.slice(0, -1)), "g")) || []).length;

const prefixes = (css: string): number => (css.match(new RegExp(escape(PREFIX), "g")) || []).length;

// the stylesheet text without its block and line comments
const stripComments = (text: string): string => text.replace(/\/\*[\s\S]*?\*\//g, "").replace(/\/\/.*$/mg, "");

describe("composer drop feedback", () => {
   it("dropZoneIsTwoToneWithTodaysFallback", () => {
      const zone = declarationsOf(compile(EDITOR), ".object.bd-highlight-med");
      expect(zone, "the drop zone outline is the stroke, falling back to today's colour")
         .toMatch(/outline:\s*2px solid var\(--inet-composer-overlay-stroke,\s*var\(--inet-drag-drop-highlight-color\)\) !important/);
      expect(zone, "the drop zone halo has no fallback, so a themed page computes none")
         .toMatch(/box-shadow:\s*0 0 0 4px var\(--inet-composer-overlay-halo\) !important/);
   });

   it("dropTargetKeepsDottedOnThemedPages", () => {
      const css = compile(EDITOR);
      expect(declarationsOf(css, ".drop-target:not(.object-editor)").trim(), "the ungated dotted drop target stays")
         .toBe("outline: 2px dotted;");
      const solid = rules(css).filter(r => r.selectors.some(s => s.includes("drop-target")) &&
         /outline:\s*2px solid/.test(r.body));
      expect(solid, "exactly one rule sets a solid drop-target outline").toHaveLength(1);
      expect(solid[0].selectors.every(s => s.startsWith(GATE)), "the solid drop-target outline is gated").toBe(true);
      expect(solid[0].body, "the solid drop-target outline carries the !important halo")
         .toMatch(/box-shadow:\s*0 0 0 4px var\(--inet-composer-overlay-halo\) !important/);
   });

   it("washIsAGatedOverlay", () => {
      const css = compile(EDITOR);
      const washes = rules(css).filter(r => r.selectors.some(s => s.includes("::after")) && /content:/.test(r.body));
      expect(washes.flatMap(r => r.selectors), "exactly the two gated wash selectors").toEqual([
         `${GATE} .object-editor:has(> .object.drop-target)::after`,
         `${GATE} .object-editor:has(> .object.bd-highlight-med)::after`,
      ]);
      const wash = washes[0].body;
      expect(wash).toMatch(/content:\s*""/);
      expect(wash).toMatch(/position:\s*absolute/);
      expect(wash).toMatch(/inset:\s*0/);
      expect(wash, "the wash never takes the drop").toMatch(/pointer-events:\s*none/);
      expect(wash, "below the handles (200), above the object content").toMatch(/z-index:\s*150\b/);
      const percent = Number(wash.match(
         /background:\s*color-mix\(in srgb,\s*var\(--inet-composer-overlay-halo\)\s*([\d.]+)%,\s*transparent\)/)[1]);
      expect(percent, "the owner's 12-15% wash").toBeGreaterThanOrEqual(12);
      expect(percent, "the owner's 12-15% wash").toBeLessThanOrEqual(15);
   });

   it("insertionBarsAreTwoTone", () => {
      const editor = encapsulated(EDITOR);
      const children = encapsulated(CHILDREN);
      const bars: [string, string, "top" | "bottom"][] = [
         [editor, ".object.bt-highlight-med[_ngcontent-c1]", "top"],
         [editor, ".object.bb-highlight-med[_ngcontent-c1]", "bottom"],
         [children, "editable-object-container.bt-highlight-med[_ngcontent-c1]", "top"],
         [children, "editable-object-container.bb-highlight-med[_ngcontent-c1]", "bottom"],
         [children, "current-selection.bt-highlight-med[_ngcontent-c1]", "top"],
         [children, "current-selection.bb-highlight-med[_ngcontent-c1]", "bottom"],
         [children, ".scrollbar-vertical-padding.bt-highlight-med[_ngcontent-c1]", "top"],
      ];

      for(const [css, selector, side] of bars) {
         const bar = declarationsOf(css, selector);
         expect(bar, `${selector}: a 2px stroke bar over the global !important one`)
            .toMatch(new RegExp(`border-${side}:\\s*${STROKE_BAR.source}`));
         // the outer edge sits outside the bar, the inner edge inside it; no fallback, so a themed page
         // computes none
         const halo = side === "top"
            ? /box-shadow:\s*0 -1px 0 var\(--inet-composer-overlay-halo\),\s*inset 0 1px 0 var\(--inet-composer-overlay-halo\)\s*!important/
            : /box-shadow:\s*0 1px 0 var\(--inet-composer-overlay-halo\),\s*inset 0 -1px 0 var\(--inet-composer-overlay-halo\)\s*!important/;
         expect(bar, `${selector}: a halo edge on each side of the bar`).toMatch(halo);
      }

      const raise = rules(compile(CHILDREN)).filter(r => r.selectors.includes(
         `${GATE} :is(editable-object-container, current-selection, .scrollbar-vertical-padding):is(.bt-highlight-med, .bb-highlight-med)`));
      expect(raise, "one gated rule raises a row that carries a bar").toHaveLength(1);
      expect(raise[0].body).toMatch(/position:\s*relative/);
      expect(raise[0].body, "above container-drop-target's 1000").toMatch(/z-index:\s*1001\b/);
   });

   it("terminalDotIsGated", () => {
      const dots = (file: string) => rules(compile(file))
         // a dot rule is a ::before rule whose body sets content:. The first- and last-row nudges set only an offset
         // and drop out on their own (firstRowDotMovesInsideTheScroller, firstChildEditorDotMovesInsideTheScroller
         // and lastRowDotMovesInsideTheScroller cover them), so a future full dot rule written with :first-child
         // or :has(+ .scrollbar-vertical-padding) still has to be in the list
         .filter(r => r.selectors.some(s => s.includes("::before")) && /(^|[;\s])content\s*:/.test(r.body));
      const expected: [string, string, string, string][] = [
         [EDITOR, `${GATE} .object-editor:has(> .object.bt-highlight-med)::before`, "top: -3px", "151"],
         [EDITOR, `${GATE} .object-editor:has(> .object.bb-highlight-med)::before`, "bottom: -3px", "151"],
         [CHILDREN, `${GATE} .scrollbar-vertical-padding.bt-highlight-med::before`, "top: -5px", "1001"],
         [CHILDREN, `${GATE} editable-object-container.bt-highlight-med::before`, "top: -5px", "1001"],
         [CHILDREN, `${GATE} editable-object-container.bb-highlight-med::before`, "bottom: -5px", "1001"],
         [CHILDREN, `${GATE} current-selection.bt-highlight-med::before`, "top: -5px", "1001"],
         [CHILDREN, `${GATE} current-selection.bb-highlight-med::before`, "bottom: -5px", "1001"],
      ];

      for(const file of [EDITOR, CHILDREN]) {
         expect(dots(file).flatMap(r => r.selectors).sort(), "exactly these dot rules")
            .toEqual(expected.filter(e => e[0] === file).map(e => e[1]).sort());
      }

      for(const [file, selector, offset, z] of expected) {
         const dot = declarationsOf(compile(file), selector);
         expect(dot).toMatch(/content:\s*""/);
         expect(dot).toMatch(/position:\s*absolute/);
         expect(dot, `${selector}: 8px`).toMatch(/width:\s*8px/);
         expect(dot, `${selector}: 8px`).toMatch(/height:\s*8px/);
         expect(dot).toMatch(/border-radius:\s*50%/);
         expect(dot, `${selector}: the stroke fill`).toMatch(/background:\s*var\(--inet-composer-overlay-stroke\)/);
         expect(dot, `${selector}: the 1px halo ring`).toMatch(/box-shadow:\s*0 0 0 1px var\(--inet-composer-overlay-halo\)/);
         expect(dot).toMatch(/pointer-events:\s*none/);
         expect(dot, `${selector}: inside the scroller's clip (R4-1)`).toMatch(/left:\s*1px/);
         expect(dot, `${selector}: centred on the bar (R4-4)`).toMatch(new RegExp(`(^|[;\\s])${offset};`));
         // a dot sets one side only: a top dot with a bottom offset (or the reverse) would stretch or move it
         const other = offset.startsWith("top") ? "bottom" : "top";
         expect(dot, `${selector}: no ${other} offset`).not.toMatch(new RegExp(`(^|[;\\s])${other}:`));
         expect(dot, `${selector}: z-index ${z}`).toMatch(new RegExp(`z-index:\\s*${z};`));
      }
   });

   // intentional pin: the viewer's selection container must stay pixel-identical, so PR9 changes
   // neither its stylesheet nor the global bar and drop-zone rules; passes before and after
   it("viewerSelectionContainerUntouched", () => {
      expect(read(VIEWER_CHILDREN)).not.toContain("highlight-med");
      const themeable = read(__dirname, "_themeable.scss").replace(/\r\n/g, "\n");
      const globalRules: [string, string][] = [
         [".bt-highlight-med", ".bt-highlight-med {\n  border-top: 2px solid var(--inet-drag-drop-highlight-color) !important;\n}"],
         [".bb-highlight-med", ".bb-highlight-med {\n  border-bottom: 2px solid var(--inet-drag-drop-highlight-color) !important;\n}"],
         [".bd-highlight-med", ".bd-highlight-med {\n  outline: 2px solid var(--inet-drag-drop-highlight-color) !important;\n}"],
      ];

      for(const [selector, expected] of globalRules) {
         expect(globalRuleCount(themeable, selector), `the global ${selector} rule the viewer keeps: exactly one`).toBe(1);
         expect(block(themeable, globalRuleStart(selector)), `the global ${selector} rule the viewer keeps: unchanged`)
            .toBe(expected);
      }
   });

   it("dropOutlineBeatsSelectedOutline", () => {
      const all = rules(encapsulated(EDITOR));
      const drop = all.filter(r => r.selectors.some(s => s.includes(".object.drop-target")) && /outline:/.test(r.body));
      expect(drop.length, "a drop-target outline rule on the .object").toBeGreaterThan(0);
      drop.forEach(r => {
         expect(r.body, "the drop-target outline is !important").toMatch(/outline:[^;]*!important/);
         expect(r.body, "the drop-target halo is !important").toMatch(/box-shadow:[^;]*!important/);
      });
      // .active .object, .active.viz-modern .object and .active.viz-dark .object must not answer with
      // an !important outline of their own
      const selected = all.filter(r => r.selectors.some(s => /\.active\b.*\.object\b/.test(s)) &&
         /outline[\w-]*:[^;]*!important/.test(r.body));
      expect(selected).toEqual([]);
   });

   it("containerChildDropHasNoOutwardHalo", () => {
      const all = rules(encapsulated(EDITOR));
      const child = ".container-child[_ngcontent-c1] > .object.bd-highlight-med[_ngcontent-c1]";
      const none = all.filter(r => r.selectors.includes(child));
      expect(none, "one rule takes the outward halo off a container child's drop zone").toHaveLength(1);
      expect(none[0].body).toMatch(/box-shadow:\s*none !important/);
      expect(none[0].selectors.join(","), "it names neither the drop target nor a bar")
         .not.toMatch(/drop-target|b[tb]-highlight-med/);
      const zone = all.find(r => r.selectors.includes(".object.bd-highlight-med[_ngcontent-c1]"));
      expect(zone, "the drop-zone rule").toBeDefined();
      expect(none[0].index, "after the drop-zone rule").toBeGreaterThan(zone.index);
   });

   it("childDropZoneFrameIsDrawnOnTheWash", () => {
      const frame = `${GATE} .object-editor.container-child:has(> .object.bd-highlight-med)::after`;
      const css = compile(EDITOR);
      const mine = rules(css).filter(r => r.selectors.includes(frame));
      expect(mine, "one gated frame rule on the container child's wash").toHaveLength(1);
      expect(mine[0].body.replace(/\s+/g, " ")).toContain(
         "box-shadow: inset 0 0 0 2px var(--inet-composer-overlay-stroke), inset 0 0 0 4px var(--inet-composer-overlay-halo)");
      const wash = rules(css).find(r => r.selectors.includes(
         `${GATE} .object-editor:has(> .object.bd-highlight-med)::after`));
      expect(mine[0].index, "after the wash rule").toBeGreaterThan(wash.index);
      const out = encapsulated(EDITOR);
      expect(out, "the frame survives encapsulation behind the gate").toMatch(
         /:root:where\(:not\(\.custom-theme\)\)[^{]*container-child[^{]*:has\(> \.object\.bd-highlight-med[^{]*::after\s*\{[^}]*inset 0 0 0 4px/);
   });

   it("firstRowDotMovesInsideTheScroller", () => {
      const css = compile(CHILDREN);
      const generic = `${GATE} current-selection.bt-highlight-med::before`;
      const first = `${GATE} :is(current-selection, editable-object-container, .scrollbar-vertical-padding):first-child.bt-highlight-med::before`;
      const all = rules(css);
      const g = all.find(r => r.selectors.includes(generic));
      const f = all.filter(r => r.selectors.includes(first));
      expect(g.body).toMatch(/top:\s*-5px/);
      expect(f, "one gated first-child rule naming all three row types").toHaveLength(1);
      expect(f[0].body).toMatch(/top:\s*-1px/);
      expect(f[0].index, "wins by coming later with higher specificity").toBeGreaterThan(g.index);
      // the other dot rules are all before it, so none of them can override it
      for(const r of all.filter(r => r.selectors.some(s => s.includes(".bt-highlight-med::before")))) {
         expect(r.index).toBeLessThanOrEqual(f[0].index);
      }
   });

   it("firstChildEditorDotMovesInsideTheScroller", () => {
      const sel = `${GATE.slice(0, -1)} .scrollbar-container-inner > editable-object-container:first-child) .object-editor:has(> .object.bt-highlight-med)::before`;
      const f = rules(compile(EDITOR)).filter(r => r.selectors.includes(sel));
      expect(f, "one gated first-child editor dot rule").toHaveLength(1);
      expect(f[0].body).toMatch(/top:\s*1px/);
      const generic = rules(compile(EDITOR)).find(r => r.selectors.includes(`${GATE} .object-editor:has(> .object.bt-highlight-med)::before`));
      expect(f[0].index).toBeGreaterThan(generic.index);
      const out = encapsulated(EDITOR);
      expect(out, "survives encapsulation as a first-child host under the scroller").toMatch(
         /:root:where\(:not\(\.custom-theme\)\)\s+\.scrollbar-container-inner\s+>\s+editable-object-container:first-child\[_nghost-c1\]\s+[^{]*\.object-editor[^{]*::before\s*\{[^}]*top:\s*1px/);
   });

   it("lastRowDotMovesInsideTheScroller", () => {
      // the last child host, the last title row and the padding row are at or near the bottom of the clipping
      // scroller only when the container is nearly full (paddingHeight < N, the padding div carries .padding-tight),
      // so only then do their dots move inward (upward), as the first row's move down; otherwise the dot stays
      // centred on the bar. An overflowing container clamps paddingHeight to 0, so the class applies there too,
      // which is right when its last row is scrolled flush with the bottom
      const children = rules(compile(CHILDREN));
      const at = (all: Rule[], selector: string) => all.filter(r => r.selectors.includes(selector));
      const offsetOnly = (r: Rule, offset: RegExp) => {
         // a nudge sets one offset and nothing else: no content, so it can't draw a dot of its own
         const declarations = r.body.split(";").map(d => d.trim()).filter(d => d.length > 0);
         expect(declarations, `${r.selectors.join(", ")}: a single declaration`).toHaveLength(1);
         expect(declarations[0], `${r.selectors.join(", ")}: the offset`).toMatch(offset);
      };

      // B1: the reorder bar under the last child (the padding row always follows it, so not :last-child)
      const lastHost = `${GATE} editable-object-container:has(+ .scrollbar-vertical-padding.padding-tight).bb-highlight-med::before`;
      const b1 = at(children, lastHost);
      expect(b1, "one gated last-child host dot rule, under .padding-tight").toHaveLength(1);
      offsetOnly(b1[0], /^bottom:\s*-1px$/);
      const hostDot = at(children, `${GATE} editable-object-container.bb-highlight-med::before`)[0];
      expect(hostDot.body).toMatch(/bottom:\s*-5px/);
      expect(b1[0].index, "after the generic -5px (and more specific), so it wins").toBeGreaterThan(hostDot.index);

      // m7: the reorder bar under the last title row of a container with no children (the padding row follows it)
      const lastTitle = `${GATE} current-selection:has(+ .scrollbar-vertical-padding.padding-tight).bb-highlight-med::before`;
      const m7 = at(children, lastTitle);
      expect(m7, "one gated last-title-row dot rule, under .padding-tight").toHaveLength(1);
      offsetOnly(m7[0], /^bottom:\s*-1px$/);
      const titleDot = at(children, `${GATE} current-selection.bb-highlight-med::before`)[0];
      expect(titleDot.body).toMatch(/bottom:\s*-5px/);
      expect(m7[0].index, "after the generic -5px (and more specific), so it wins").toBeGreaterThan(titleDot.index);

      // M1: the padding row's bar when the padding row is not first (an empty container keeps top: -1px)
      const padding = `${GATE} .scrollbar-vertical-padding.padding-tight:not(:first-child).bt-highlight-med::before`;
      const m1 = at(children, padding);
      expect(m1, "one gated padding-row dot rule for a nearly full container with rows").toHaveLength(1);
      offsetOnly(m1[0], /^top:\s*-9px$/);
      const paddingDot = at(children, `${GATE} .scrollbar-vertical-padding.bt-highlight-med::before`)[0];
      expect(paddingDot.body).toMatch(/top:\s*-5px/);
      expect(m1[0].index, "after the generic -5px (and more specific), so it wins").toBeGreaterThan(paddingDot.index);
      // it and the first-row rule can't both apply: one needs :first-child, the other :not(:first-child)
      const first = children.find(r => r.selectors.some(s => s.includes(":first-child.bt-highlight-med::before") &&
         !s.includes(":not(:first-child)")));
      expect(first.selectors[0]).toContain(".scrollbar-vertical-padding):first-child.bt-highlight-med::before");
      expect(m1[0].selectors[0]).toContain(".scrollbar-vertical-padding.padding-tight:not(:first-child).bt-highlight-med::before");

      // B2: the field-insert bar under the last child, on the editor: its host is the row before the padding row
      const lastEditor = `${GATE.slice(0, -1)} .scrollbar-container-inner > editable-object-container:has(+ .scrollbar-vertical-padding.padding-tight)) .object-editor:has(> .object.bb-highlight-med)::before`;
      const editor = rules(compile(EDITOR));
      const b2 = at(editor, lastEditor);
      expect(b2, "one gated last-child editor dot rule, under .padding-tight").toHaveLength(1);
      // measured: 3px clips none of the ring at padding 0 and still touches the visible stroke at padding N - 1
      offsetOnly(b2[0], /^bottom:\s*3px$/);
      const editorDot = at(editor, `${GATE} .object-editor:has(> .object.bb-highlight-med)::before`)[0];
      expect(editorDot.body).toMatch(/bottom:\s*-3px/);
      expect(b2[0].index, "after the generic -3px (and more specific), so it wins").toBeGreaterThan(editorDot.index);

      // encapsulation: the host attribute lands on the last row, in both the compound and descendant forms
      const scopedChildren = encapsulated(CHILDREN);
      expect(scopedChildren).toMatch(
         /:root:where\(:not\(\.custom-theme\)\)\s+\[_nghost-c1\]\s+editable-object-container\[_ngcontent-c1\]:has\(\+ \.scrollbar-vertical-padding\.padding-tight\)\.bb-highlight-med::before\s*\{\s*bottom:\s*-1px/);
      expect(scopedChildren).toMatch(
         /:root:where\(:not\(\.custom-theme\)\)\s+\[_nghost-c1\]\s+current-selection\[_ngcontent-c1\]:has\(\+ \.scrollbar-vertical-padding\.padding-tight\)\.bb-highlight-med::before\s*\{\s*bottom:\s*-1px/);
      expect(scopedChildren).toMatch(
         /:root:where\(:not\(\.custom-theme\)\)\s+\[_nghost-c1\]\s+\.scrollbar-vertical-padding\.padding-tight\[_ngcontent-c1\]:not\(:first-child\)\.bt-highlight-med::before\s*\{\s*top:\s*-9px/);
      expect(encapsulated(EDITOR), "survives encapsulation as the host before a tight padding row").toMatch(
         /:root:where\(:not\(\.custom-theme\)\)\s+\.scrollbar-container-inner\s+>\s+editable-object-container:has\(\+ \.scrollbar-vertical-padding\.padding-tight\)\s+\[_nghost-c1\]\s+\.object-editor\[_ngcontent-c1\]:has\(> \.object\.bb-highlight-med\)::before\s*\{\s*bottom:\s*3px/);
   });

   it("bottomEdgeNudgeOnlyWhenNearlyFull", () => {
      // a bottom-edge nudge is a dot rule on a last-row or padding-row selector whose top/bottom differs from the
      // generic one (rows -5px, editor -3px). None may exist without both the gate and .padding-tight. The first
      // row's nudges (:first-child, not :not(:first-child)) are top-edge and out of this check
      const firstRow = /(?<!:not\():first-child/;
      const nudges: string[] = [];

      for(const [file, generic] of [[CHILDREN, "-5px"], [EDITOR, "-3px"]]) {
         for(const r of rules(compile(file))) {
            const edge = r.selectors.filter(s => s.includes("::before") && !firstRow.test(s) &&
               (s.includes("bb-highlight-med") || s.includes("scrollbar-vertical-padding")));
            const offsets = [...r.body.matchAll(/(?:^|[;\s])(?:top|bottom):\s*([^;]+)/g)].map(m => m[1].trim());

            if(edge.length === 0 || offsets.every(o => o === generic)) {
               continue;
            }

            for(const s of edge) {
               nudges.push(s);
               expect(s.startsWith(GATE.slice(0, -1)), `${s}: gated`).toBe(true);
               expect(s, `${s}: only when nearly full`).toContain(".scrollbar-vertical-padding.padding-tight");
            }
         }
      }

      // the padding row, the last child host, the last title row and the last child's editor
      expect(nudges, "the four bottom-edge nudges").toHaveLength(4);
   });

   it("paddingTightBindsBelowN", () => {
      const html = read(CHILDREN_HTML);
      expect(html.split(TIGHT_BINDING).length - 1, `${TIGHT_BINDING}: exactly once`).toBe(1);
      const padding = html.slice(html.indexOf('<div class="scrollbar-vertical-padding"'));
      expect(padding.slice(0, padding.indexOf(">")), "on the padding row").toContain(TIGHT_BINDING);
   });

   it("dropTargetHidesHandles", () => {
      const hidden = rules(compile(EDITOR)).filter(r => r.selectors.includes(`${GATE} .handle.bg-highlight-color:not(.move)`));
      expect(hidden, "one gated rule hides the handles of a drop target").toHaveLength(1);
      expect(hidden[0].body.trim()).toBe("display: none;");
   });

   it("themedPageKeepsTodaysDropHandles", () => {
      // the scan is flat: a nested `&.bg-highlight-color` inside a `.handle {}` block would not be counted
      // every rule in src/ that names .bg-highlight-color on a .handle: without the count, "every such
      // rule is gated" would pass on none
      const onHandle = scssFiles(src).flatMap(file => rules(stripComments(read(file)))
         .filter(r => r.selectors.some(s => s.includes(".handle") && s.includes(".bg-highlight-color"))));
      expect(onHandle, "exactly one rule hides a drop target's handles").toHaveLength(1);

      const scoped = rules(encapsulated(EDITOR)).filter(r => r.selectors.some(s => s.includes(".bg-highlight-color")));
      expect(scoped).toHaveLength(1);
      expect(scoped[0].selectors.every(s => s.startsWith(PREFIX) && s.includes("[_nghost-c1]")),
         "it keeps the bare ancestor gate, so a themed page never matches it").toBe(true);

      // the global rule a themed page keeps: content pinned to the epic's (9d673f2596), line endings normalised
      const themeable = read(__dirname, "_themeable.scss").replace(/\r\n/g, "\n");
      expect(globalRuleCount(themeable, ".bg-highlight-color"),
         "the global .bg-highlight-color rule a themed page keeps: exactly one").toBe(1);
      expect(block(themeable, globalRuleStart(".bg-highlight-color")),
         "the global .bg-highlight-color rule a themed page keeps: unchanged").toBe(
         ".bg-highlight-color {\n" +
         "  background-color: var(--inet-drag-drop-highlight-color);\n" +
         "}");
   });

   it("lineSnapIsTwoToneAndThemedKeepsGreen", () => {
      const snap = declarationsOf(compile(EDITOR), ".dragover-handle-border");
      expect(snap, "the outline is the token, falling back to the whole old shorthand")
         .toMatch(/outline:\s*var\(--inet-composer-drop-snap,\s*#00FF00 solid thick\)/);
      expect(snap, "the halo has no fallback, so a themed page computes none")
         .toMatch(/box-shadow:\s*0 0 0 4px var\(--inet-composer-overlay-halo\)\s*(;|$)/);
   });

   it("dropTokensDeclaredOnceBehindTheGate", () => {
      const tokens = ["--inet-composer-drop-snap", "--inet-composer-drop-region-stroke",
                      "--inet-composer-drop-region-halo"];
      const overlay = join(__dirname, "_composer-overlay.scss");
      const overlayText = stripComments(read(overlay));
      const gated = block(overlayText, /^:root:where\(:not\(\.custom-theme\)\) \{/m);
      const regionBlock = block(overlayText, new RegExp(String.raw`^${escape(
         ":root:where(:not(.custom-theme)) :is(.vs-pane, .binding-editor .object-view)")}\s*\{`, "m"));

      for(const token of tokens) {
         const declaration = new RegExp(String.raw`${escape(token)}\s*:`, "g");
         const found = scssFiles(src).filter(f => stripComments(read(f)).search(declaration) >= 0);
         expect(found, `${token}: declared only in _composer-overlay.scss`).toEqual([overlay]);
         expect(overlayText.match(declaration), `${token}: declared once`).toHaveLength(1);
         const own = token.includes("drop-region") ? regionBlock : gated;
         expect(own.match(declaration), `${token}: inside its own gated block`).toHaveLength(1);
         expect(overlayText, `${token}: not under .shell-dark or in a mixin`)
            .not.toMatch(new RegExp(String.raw`(\.shell-dark|@mixin)[^{]*\{[^}]*${escape(token)}\s*:`));
      }
   });

   it("dropRegionTokensOnlyOnAuthoringRoots", () => {
      const text = stripComments(read(join(__dirname, "_composer-overlay.scss")));
      const selector = ":root:where(:not(.custom-theme)) :is(.vs-pane, .binding-editor .object-view)";
      const region = block(text, new RegExp(String.raw`^${escape(selector)}\s*\{`, "m"));

      for(const [token, value] of [["stroke", "overlay-stroke"], ["halo", "overlay-halo"]]) {
         const declaration = new RegExp(
            String.raw`--inet-composer-drop-region-${token}\s*:\s*var\(--inet-composer-${value}\)\s*;`, "g");
         expect(region.match(declaration), `${token}: declared once in the authoring-roots block`).toHaveLength(1);
         expect(text.match(new RegExp(String.raw`--inet-composer-drop-region-${token}\s*:`, "g")),
            `${token}: declared once`).toHaveLength(1);
      }

      expect(text, "never under .shell-dark or in a mixin")
         .not.toMatch(/(\.shell-dark|@mixin)[^{]*\{[^}]*--inet-composer-drop-region/);
   });

   it("composerGatesSurviveEncapsulation", () => {
      const sheets: [string, string, number][] = [
         // the row raise rule, the padding dot, the child-host dot pair, the title-row dot pair, the first row's dot,
         // and the last rows' dots in a nearly full container (the padding row in a container with rows, the last
         // child host, and the last title row of a container with no children, added in r4: 9 to 10)
         ["children", CHILDREN, 10],
         // the drop-target outline, the wash pair, the editor dot pair, Task 3's hidden handles and the child zone frame,
         // the first child's dot and the last child's dot
         ["editor", EDITOR, 9],
      ];

      for(const [, file] of sheets) {
         const out = encapsulated(file);
         expect(out, "no gate scoped onto the content attribute").not.toMatch(/\[_ngcontent-[^\]]*\]:root/);

         for(const s of rules(out).flatMap(r => r.selectors).filter(sel => sel.includes(PREFIX))) {
            expect(s.startsWith(PREFIX) && s.includes("[_nghost-c1]"), `${s}: a bare ancestor gate`).toBe(true);
         }

         // the compound form (:root…[_nghost-c1] X) never matches on the page, since the host is never the
         // root: every gated source selector must also yield the descendant form (:root… [_nghost-c1] X).
         // Encapsulation maps rules one to one, so the rules line up by position.
         const source = rules(compile(file));
         const scoped = rules(out);
         expect(scoped.length, "encapsulation keeps one rule per source rule").toBe(source.length);
         source.forEach((r, i) => {
            // GATE.slice(0, -1) also takes :host-context(GATE-selector <ancestor>), the first-child editor dot
            const gated = r.selectors.filter(sel => sel.startsWith(GATE.slice(0, -1))).length;
            const descendant = scoped[i].selectors.filter(sel => DESCENDANT_GATE.test(sel)).length;
            expect(descendant, `${r.selectors.join(", ")}: the descendant gate form per gated selector`)
               .toBe(gated);
         });
      }

      for(const [name, file, count] of sheets) {
         // soft, so a failing count still reports the other one
         expect.soft(sourceGates(file), `${name}: GATE selectors in the source`).toBe(count);
         expect.soft(prefixes(encapsulated(file)), `${name}: gate prefixes after encapsulation`).toBe(2 * count);
      }
   });
});
