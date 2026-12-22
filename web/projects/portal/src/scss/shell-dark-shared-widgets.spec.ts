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
 * Guards the shared widgets in the dark shell (Feature #80673, shell dark phase 2, PR18): one describe
 * per widget. Every change is a dark-only rule added to an existing stylesheet, so each describe pins
 * the light rules as they are, the dark rules as planned, and that nothing added reaches the light shell.
 * The helpers below compile any scss file (or source) with the sass CLI and split the CSS into rules.
 */
import { encapsulateStyle } from "@angular/compiler";
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { existsSync, readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const web = join(src, "..", "..", "..");
const projects = join(web, "projects");

const DARK = ":host-context(.shell-dark)";

interface Rule {
   selector: string;
   body: string;
}

const read = (path: string, what: string): string => {
   expect(existsSync(path), `${what} not found at ${path}`).toBe(true);
   return readFileSync(path, "utf-8");
};

// scss source compiled, without comments, by the sass command line in a node child process (sass's JS
// API refuses to compile in jsdom). loadDir resolves the source's relative imports.
const compileScssSource = (source: string, loadDir: string): string => execFileSync(execPath, [
   join(web, "node_modules", "sass", "sass.js"),
   `--load-path=${loadDir}`,
   `--load-path=${web}`,
   `--load-path=${join(web, "node_modules")}`,
   "--no-source-map",
   "--quiet",
   "--stdin",
], { input: source, encoding: "utf-8", maxBuffer: 16 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");

// a scss file compiled, without comments
const compileScss = (path: string): string => compileScssSource(read(path, path), dirname(path));

// the innermost rules of flat CSS, as (selector, declarations) in source order, whitespace collapsed.
// A selector list stays one rule (split it with selectorsOf); at-rule wrappers such as @media drop out.
const rulesOf = (css: string): Rule[] => [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map(m => ({
   selector: m[1].replace(/\s+/g, " ").trim(),
   body: m[2].replace(/\s+/g, " ").trim(),
}));

// a selector list split at its top-level commas (commas inside :where(...), :is(...) etc. stay)
const selectorsOf = (selector: string): string[] => {
   const parts: string[] = [];
   let depth = 0;
   let start = 0;

   for(let i = 0; i < selector.length; i++) {
      const c = selector[i];

      if(c === "(" || c === "[") {
         depth++;
      }
      else if(c === ")" || c === "]") {
         depth--;
      }
      else if(c === "," && depth === 0) {
         parts.push(selector.slice(start, i).trim());
         start = i + 1;
      }
   }

   parts.push(selector.slice(start).trim());
   return parts;
};

// classes, attributes and pseudo-classes: the middle number of an encapsulated selector's specificity
// (no ids here; pseudo-elements are not counted)
const specificity = (selector: string): number =>
   (selector.replace(/::[\w-]+/g, "").match(/\.[\w-]+|\[[^\]]+\]|:[\w-]+/g) || []).length;

// the rules of full that base lacks (a multiset difference, in full's order)
const addedRules = (full: Rule[], base: Rule[]): Rule[] => {
   const left = base.map(r => `${r.selector}{${r.body}}`);

   return full.filter(r => {
      const i = left.indexOf(`${r.selector}{${r.body}}`);

      if(i >= 0) {
         left.splice(i, 1);
         return false;
      }

      return true;
   });
};

// the source cut at its dark marker comment, which must occur exactly once
const cutAt = (source: string, marker: string): string => {
   expect(source.split(marker).length - 1, `the marker "${marker}"`).toBe(1);
   return source.slice(0, source.indexOf(marker));
};

describe("AI assistant panel (PR18 Task 1)", () => {
   const scssPath = join(projects, "shared", "ai-assistant", "ai-assistant-panel.component.scss");
   const MARKER = "// Dark shell (PR18):";
   let css: string;
   let compiled: Rule[];

   // the six dark rules A1-A4, order free
   const DARK_RULES: Rule[] = [
      { selector: DARK, body: "--ai-panel-background: var(--inet-main-panel-bg-color);" },
      {
         selector: `${DARK} .ai-assistant-panel.side-mode`,
         body: "border-left-color: var(--inet-default-border-color); " +
            "border-top-color: var(--inet-default-border-color); box-shadow: -4px 0 16px rgba(0, 0, 0, 0.5);",
      },
      {
         selector: `${DARK} .ai-assistant-panel.bottom-mode`,
         body: "border-top-color: var(--inet-default-border-color); box-shadow: 0 -4px 16px rgba(0, 0, 0, 0.5);",
      },
      // AI2: the title takes the shell's text colour back from the vendor's CssBaseline body colour
      {
         selector: `${DARK} .panel-header`,
         body: "border-bottom-color: var(--inet-default-border-color); color: var(--inet-text-color);",
      },
      { selector: `${DARK} .panel-action-btn:hover`, body: "background: var(--inet-overlay-hover-bg-color);" },
      { selector: `${DARK} .resize-handle:hover::after`, body: "background: var(--inet-overlay-hover-bg-color);" },
   ];

   // M1: the action buttons' keyboard focus, the shell's button ring (_bootstrap-override.scss:1133-1138),
   // at full strength (8.47:1 on #1C1B1F): opacity 1 lifts the button's resting .7, as hover does
   const FOCUS_RULE: Rule = {
      selector: `${DARK} .panel-action-btn:focus-visible`,
      body: "box-shadow: 0 0 0 2px var(--inet-focus-ring-color); opacity: 1;",
   };

   // AI2: the vendor's error and loading screens (classless, light DOM); never the chat view #assistant-root
   const VENDOR_RULE: Rule = {
      selector: `${DARK} ::ng-deep ai-assistant > div:not(#assistant-root)`,
      body: "color: var(--inet-text-color);",
   };
   const ALL_DARK: Rule[] = [...DARK_RULES, FOCUS_RULE, VENDOR_RULE];

   const sorted = (rules: Rule[]): Rule[] =>
      [...rules].sort((a, b) => a.selector.localeCompare(b.selector) || a.body.localeCompare(b.body));

   beforeAll(() => {
      css = compileScss(scssPath);
      compiled = rulesOf(css);
   });

   const only = (selector: string): string => {
      const found = compiled.filter(r => r.selector === selector);
      expect(found.length, `rules for ${selector}`).toBe(1);
      return found[0].body;
   };

   it("keeps the light panel", () => {
      // main moved the light colours into var(--ai-panel-*, <light default>) so an app can override them
      // from a global rule; :host no longer declares them. The light look is the fallback value, unchanged.
      expect(only(":host")).not.toContain("--ai-panel-background");
      expect(only(".ai-assistant-panel")).toContain("background: var(--ai-panel-background, white);");
      expect(only(".ai-assistant-panel.side-mode"))
         .toContain("border-left: 1px solid var(--ai-panel-border-color, rgba(0, 0, 0, 0.12));");
      expect(only(".ai-assistant-panel.side-mode"))
         .toContain("border-top: 1px solid var(--ai-panel-border-color-subtle, rgba(0, 0, 0, 0.08));");
      expect(only(".ai-assistant-panel.side-mode")).toContain("box-shadow: -4px 0 16px rgba(0, 0, 0, 0.18);");
      expect(only(".ai-assistant-panel.bottom-mode")).toContain("box-shadow: 0 -4px 16px rgba(0, 0, 0, 0.18);");
      expect(only(".ai-assistant-panel.bottom-mode"))
         .toContain("border-top: 1px solid var(--ai-panel-border-color, rgba(0, 0, 0, 0.12));");
      expect(only(".panel-header"))
         .toContain("border-bottom: 1px solid var(--ai-panel-border-color, rgba(0, 0, 0, 0.12));");
      expect(only(".panel-action-btn:hover"))
         .toBe("background: var(--ai-panel-hover-background, rgba(0, 0, 0, 0.08)); opacity: 1;");
      expect(only(".resize-handle:hover::after"))
         .toBe("background: var(--ai-panel-hover-background, rgba(0, 0, 0, 0.08));");

      // the light shell's missing focus indicator is a both-shell follow-up: no light focus rule here
      expect(compiled.filter(r => !r.selector.includes("shell-dark") && r.selector.includes("focus")),
         "light focus rules").toEqual([]);
   });

   it("gives the dark shell a dark frame", () => {
      const dark = compiled.filter(r => r.selector.includes("shell-dark"));
      expect(sorted(dark), "the rules naming shell-dark").toEqual(sorted(ALL_DARK));
   });

   it("gives the dark action buttons the shell's keyboard focus ring", () => {
      expect(only(FOCUS_RULE.selector)).toBe(FOCUS_RULE.body);
      // --inet-focus-ring-outline resolves to none (_variables.scss), so the ring must be the box-shadow
      expect(css, "never the outline token").not.toContain("--inet-focus-ring-outline");
   });

   it("gives the title and the vendor's error screen the shell's text colour in the dark shell", () => {
      expect(only(VENDOR_RULE.selector)).toBe(VENDOR_RULE.body);
      expect(only(`${DARK} .panel-header`))
         .toBe("border-bottom-color: var(--inet-default-border-color); color: var(--inet-text-color);");

      // the light header sets no colour: the dark one has nothing to outrank but the inherited body colour
      expect(only(".panel-header"), "the light header's colour").not.toMatch(/(^|;\s*)color:/);
      expect(only(".panel-title"), "the light title's colour").not.toMatch(/(^|;\s*)color:/);

      // encapsulated, the vendor rule still needs .shell-dark on (or above) the host and never reaches
      // #assistant-root; ::ng-deep leaves ai-assistant and its div unscoped
      const scoped = rulesOf(encapsulateStyle(css, "c"));
      const vendor = scoped[compiled.findIndex(r => r.selector === VENDOR_RULE.selector)];
      expect(vendor, "the scoped vendor rule").toBeDefined();
      expect(vendor.body).toBe(VENDOR_RULE.body);
      expect(selectorsOf(vendor.selector)).toEqual([
         ".shell-dark[_nghost-c] ai-assistant > div:not(#assistant-root)",
         ".shell-dark [_nghost-c] ai-assistant > div:not(#assistant-root)",
      ]);

      for(const s of selectorsOf(vendor.selector)) {
         expect(s).toContain(".shell-dark");
         expect(s).toContain(":not(#assistant-root)");
         expect(s).not.toContain("ng-deep");
      }
   });

   it("outranks the light rules once encapsulated", () => {
      const scoped = rulesOf(encapsulateStyle(css, "c"));
      expect(scoped.length, "encapsulation keeps one rule per rule").toBe(compiled.length);
      expect(scoped.map(r => r.body), "encapsulation keeps the bodies").toEqual(compiled.map(r => r.body));

      // :host-context(.shell-dark) on its own becomes the host with a .shell-dark class
      const host = scoped[compiled.findIndex(r => r.selector === DARK)];
      expect(host, "the scoped dark :host rule").toBeDefined();
      expect(selectorsOf(host.selector)).toContain(".shell-dark[_nghost-c]");
      const darkRules = compiled.filter(r => r.selector.includes("shell-dark"));
      expect(darkRules.length, "the dark rules").toBe(ALL_DARK.length);

      for(const rule of darkRules) {
         const i = compiled.indexOf(rule);

         // the vendor rule has no light counterpart and outranks only an inherited colour
         if(rule.selector === VENDOR_RULE.selector) {
            for(const s of selectorsOf(scoped[i].selector)) {
               expect(s, "names .shell-dark and the host attribute").toMatch(/\.shell-dark.*\[_nghost-c\]/);
            }

            continue;
         }

         // the focus rule has no light counterpart; it must beat the button's own light rule
         const lightSelector = rule.selector === DARK ? ":host"
            : rule.selector === FOCUS_RULE.selector ? ".panel-action-btn" : rule.selector.slice(DARK.length + 1);
         const j = compiled.findIndex(r => r.selector === lightSelector);
         expect(j, `the light rule ${lightSelector}`).toBeGreaterThanOrEqual(0);

         const lightSpec = Math.max(...selectorsOf(scoped[j].selector).map(specificity));
         const darkSelectors = selectorsOf(scoped[i].selector);

         for(const s of darkSelectors) {
            expect(s, "names .shell-dark and the host attribute").toMatch(/\.shell-dark.*\[_nghost-c\]/);
            expect(specificity(s), `${s} beats ${scoped[j].selector}`).toBeGreaterThan(lightSpec);
         }
      }
   });

   it("adds no rule outside the dark shell", () => {
      // the light set: the same source with the appended dark block cut away at its marker
      const light = rulesOf(compileScssSource(cutAt(read(scssPath, scssPath), MARKER), dirname(scssPath)));
      const added = addedRules(compiled, light);

      expect(addedRules(light, compiled), "the light rules all survive").toEqual([]);
      expect(added.length, "rules added").toBe(ALL_DARK.length);

      for(const rule of added) {
         for(const s of selectorsOf(rule.selector)) {
            expect(s, "each added selector names .shell-dark").toContain(".shell-dark");
         }
      }
   });
});

// full CSS specificity (a, b, c) of one selector, for the unencapsulated Darcula sheet: :where(...) counts
// 0; :not(...), :is(...) and :has(...) count their most specific argument; pseudo-elements and type
// selectors count in c. (specificity above serves encapsulated selectors and counts only b.)
const specificityOf = (selector: string): [number, number, number] => {
   const total: [number, number, number] = [0, 0, 0];
   let rest = "";

   for(let i = 0; i < selector.length; i++) {
      const fn = /^:(where|not|is|has)\(/.exec(selector.slice(i));

      if(!fn) {
         rest += selector[i];
         continue;
      }

      let depth = 1;
      let j = i + fn[0].length;

      for(; j < selector.length && depth > 0; j++) {
         depth += selector[j] === "(" ? 1 : selector[j] === ")" ? -1 : 0;
      }

      if(fn[1] !== "where") {
         const args = selectorsOf(selector.slice(i + fn[0].length, j - 1)).map(specificityOf);
         const max = args.reduce((m, s) => compareSpecificity(s, m) > 0 ? s : m, [0, 0, 0]);
         max.forEach((n, k) => total[k] += n);
      }

      rest += " ";
      i = j - 1;
   }

   const count = (re: RegExp): number => {
      const n = (rest.match(re) || []).length;
      rest = rest.replace(re, " ");
      return n;
   };

   total[2] += count(/::[\w-]+/g);
   total[0] += count(/#[\w-]+/g);
   total[1] += count(/\.[\w-]+|\[[^\]]+\]|:[\w-]+/g);
   total[2] += count(/(^|[\s>+~])[a-zA-Z][\w-]*/g);
   return total;
};

const compareSpecificity = (x: number[], y: number[]): number =>
   x[0] - y[0] || x[1] - y[1] || x[2] - y[2];

// WCAG 2 contrast ratio of two #RRGGBB colours
const contrast = (fg: string, bg: string): number => {
   const lum = (hex: string): number => {
      const [r, g, b] = [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255)
         .map(v => v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4));
      return 0.2126 * r + 0.7152 * g + 0.0722 * b;
   };
   const [hi, lo] = [lum(fg), lum(bg)].sort((a, b) => b - a);
   return (hi + 0.05) / (lo + 0.05);
};

describe("Darcula script theme (PR18 Task 2)", () => {
   const scssPath = join(projects, "shared", "codemirror", "codemirror-darcula.scss");
   const W = ":where(.shell-dark)";
   // the comment that opens the sheet's existing dark block
   const DARK_MARKER = "// In a dark shell this sheet is the default script theme";
   let compiled: Rule[];

   // a compiled selector list: each selector of the list, under the dark block if dark
   const list = (dark: boolean, ...selectors: string[]): string =>
      selectors.map(s => dark ? `${W} ${s}` : s).join(", ");

   const S = ".cm-s-inetsoft";
   const LINENUMBER = list(true, `${S} .CodeMirror-linenumber`);
   const KEYWORD = list(true, `${S} span.cm-keyword`, `${S} span.cm-atom`, `${S} span.cm-link`);
   const STRING = list(true, `${S} span.cm-string`, `${S} span.cm-string-2`, `${S} span.cm-qualifier`);
   const TYPE = list(true, `${S} span.cm-variable-3`);
   const COMMENT = list(true, `${S} span.cm-comment`);
   const BRACKET = list(true, `${S}.CodeMirror span.CodeMirror-nonmatchingbracket`);
   const FOLD = list(true, `${S} .CodeMirror-foldmarker`);
   const SEARCH = list(true, `${S} span.cm-searching`, `${S} span.cm-matchhighlight`);
   const ERROR = list(true, `${S} span.cm-error`, `${S} .CodeMirror-gutter-elt .cm-error`);

   // the base sheets that load after this one, as in node_modules/codemirror:
   // lib/codemirror.css `.CodeMirror-linenumber { ... color: #999; }` and
   // `div.CodeMirror span.CodeMirror-nonmatchingbracket {color: #a22;}`;
   // addon/fold/foldgutter.css `.CodeMirror-foldmarker { color: blue; text-shadow: #b9f ... }`
   const BASE_LINENUMBER = ".CodeMirror-linenumber";
   const BASE_BRACKET = "div.CodeMirror span.CodeMirror-nonmatchingbracket";
   const BASE_FOLD = ".CodeMirror-foldmarker";

   beforeAll(() => {
      compiled = rulesOf(compileScss(scssPath));
   });

   const indexOf = (selector: string): number => {
      const found = compiled.flatMap((r, i) => r.selector === selector ? [i] : []);
      expect(found.length, `rules for ${selector}`).toBe(1);
      return found[0];
   };

   const only = (selector: string): string => compiled[indexOf(selector)].body;

   it("verifies the specificity helper", () => {
      expect(specificityOf(`${W} ${S} span.cm-keyword`)).toEqual([0, 2, 1]);
      expect(specificityOf(BASE_BRACKET)).toEqual([0, 2, 2]);
      expect(specificityOf(":not(.a) b::before")).toEqual([0, 1, 2]);
      expect(specificityOf("#x :is(.a, .b.c)")).toEqual([1, 2, 0]);
   });

   it("keeps light Darcula", () => {
      expect(only(list(false, `${S} span.cm-keyword`))).toContain("color: #CC7832;");
      expect(only(list(false, `${S} span.cm-atom`))).toBe("color: #CC7832;");
      expect(only(list(false, `${S} span.cm-link`))).toBe("color: #CC7832;");
      expect(only(list(false, `${S} span.cm-string`))).toBe("color: #6A8759;");
      expect(only(list(false, `${S} span.cm-comment`))).toBe("color: #61A151; font-style: italic;");
      expect(only(list(false, `${S} .CodeMirrir-linenumber`))).toBe("color: #606366;");

      // the light set: everything before the dark block compiles to exactly the rules outside it
      const light = rulesOf(compileScssSource(cutAt(readFileSync(scssPath, "utf-8"), DARK_MARKER),
                                              dirname(scssPath)));
      const outside = compiled.filter(r => !selectorsOf(r.selector).every(s => s.startsWith(`${W} `)));
      expect(outside, "the rules outside the dark block").toEqual(light);
   });

   it("lifts the dark tokens to 4.5:1", () => {
      expect(only(LINENUMBER)).toBe("color: #A0A0A0;");
      expect(only(KEYWORD)).toBe("color: #CF8E6D;");
      expect(only(STRING)).toBe("color: #6AAB73;");
      expect(only(TYPE)).toBe("color: #A689B6;");
      expect(only(COMMENT)).toBe("color: #8F949B;");
      expect(only(BRACKET)).toBe("color: #FF6B68;");
      expect(only(FOLD)).toBe("color: #A9B7C6; background-color: #3B3E3F; text-shadow: none;");

      const ratios: [string, string, string][] = [
         [LINENUMBER, "#A0A0A0", "#313335"],
         [KEYWORD, "#CF8E6D", "#2B2B2B"],
         [STRING, "#6AAB73", "#2B2B2B"],
         [TYPE, "#A689B6", "#2B2B2B"],
         [COMMENT, "#8F949B", "#2B2B2B"],
         [BRACKET, "#FF6B68", "#2B2B2B"],
         [FOLD, "#A9B7C6", "#3B3E3F"],
      ];

      for(const [selector, fg, bg] of ratios) {
         expect(contrast(fg, bg), `${selector}: ${fg} on ${bg}`).toBeGreaterThanOrEqual(4.5);
      }
   });

   it("outranks the base sheets", () => {
      const beats = (selector: string, base: string) => {
         indexOf(selector);

         for(const s of selectorsOf(selector)) {
            expect(compareSpecificity(specificityOf(s), specificityOf(base)), `${s} beats ${base}`)
               .toBeGreaterThan(0);
         }
      };

      beats(LINENUMBER, BASE_LINENUMBER);
      beats(BRACKET, BASE_BRACKET);
      beats(FOLD, BASE_FOLD);

      // the token rules tie with Darcula's own base rules and come after them
      const ties: [string, string[]][] = [
         [KEYWORD, ["span.cm-keyword", "span.cm-atom", "span.cm-link"]],
         [STRING, ["span.cm-string", "span.cm-string-2", "span.cm-qualifier"]],
         [TYPE, ["span.cm-variable-3"]],
         [COMMENT, ["span.cm-comment"]],
      ];

      for(const [selector, bases] of ties) {
         const dark = selectorsOf(selector);

         bases.forEach((base, k) => {
            const light = list(false, `${S} ${base}`);
            expect(specificityOf(dark[k]), `${dark[k]} ties with ${light}`).toEqual(specificityOf(light));
            expect(indexOf(selector), `${dark[k]} after ${light}`).toBeGreaterThan(indexOf(light));
         });
      }
   });

   it("keeps the error mark colour over the dark tokens", () => {
      // CodeMirror puts the mark's class on the token's own span, so the error colour must follow the
      // dark token colours; inside a search match the white of the last rule still wins
      expect(only(ERROR)).toBe("color: #F2A3A3;");
      const at = indexOf(ERROR);

      for(const token of [KEYWORD, STRING, TYPE, COMMENT]) {
         expect(at, `after ${token}`).toBeGreaterThan(indexOf(token));
      }

      expect(at, "before the search text").toBeLessThan(indexOf(SEARCH));
      expect(specificityOf(selectorsOf(ERROR)[0])).toEqual([0, 2, 1]);
      expect(contrast("#F2A3A3", "#3A1F1F"), "on the dark danger fill").toBeGreaterThanOrEqual(4.5);
   });

   it("keeps the search highlight text white over the dark tokens", () => {
      // CodeMirror puts the search class on the token's own span, so the white must come last
      expect(only(SEARCH)).toBe("color: #FFFFFF;");
      const at = indexOf(SEARCH);
      expect(at, "the last rule of the sheet (the dark block ends it)").toBe(compiled.length - 1);

      for(const token of [LINENUMBER, KEYWORD, STRING, TYPE, COMMENT, BRACKET, FOLD]) {
         expect(at, `after ${token}`).toBeGreaterThan(indexOf(token));
      }

      for(const s of [...selectorsOf(SEARCH), ...[KEYWORD, STRING, TYPE, COMMENT].flatMap(selectorsOf)]) {
         expect(specificityOf(s), s).toEqual([0, 2, 1]);
      }
   });

   it("keeps the matched bracket and the help link", () => {
      expect(only(list(false, `${S} .CodeMirror-matchingbracket`))).toContain("color: #FFEF28 !important;");
      expect(only(list(true, ".CodeMirror-Tern-tooltip a"))).toBe("color: #8DB8DE !important;");
   });
});

describe("colour palette popover (PR18 Task 3)", () => {
   const dir = join(src, "app", "widget", "color-picker");
   const MARKER = "// Dark shell (PR18):";
   const PALETTE = ".color-picker-palette";
   const LIGHT_IN_PANE = ":host-context(.dropdown-pane) .color-picker-palette";
   const LIGHT_BODY = "padding: 0.5rem !important; margin: 2px; box-shadow: 0 2px 2px 0 rgba(0, 0, 0, 0.5);";
   const EDGE = `${DARK} .color-picker-palette`;
   const IN_PANE = ":host-context(.shell-dark .dropdown-pane) .color-picker-palette";

   // each file, with the light rule that follows the dark block (where the light set resumes) and its
   // light palette rules: the colour pane has a 1px edge of its own, except inside a dropdown pane
   const FILES: [string, string, Rule[]][] = [
      ["cp-color-pane.component.scss", ".transparent-swatch {", [
         { selector: PALETTE, body: `${LIGHT_BODY} border: 1px solid var(--inet-default-border-color);` },
         { selector: LIGHT_IN_PANE, body: "border: 0;" },
      ]],
      ["gradient-color-pane.component.scss", ".display-color-pane {", [
         { selector: PALETTE, body: LIGHT_BODY },
      ]],
   ];

   for(const [file, resume, lightRules] of FILES) {
      describe(file, () => {
         const scssPath = join(dir, file);
         let css: string;
         let compiled: Rule[];

         beforeAll(() => {
            css = compileScss(scssPath);
            compiled = rulesOf(css);
         });

         const indexOf = (selector: string): number => {
            const found = compiled.filter(r => r.selector === selector);
            expect(found.length, `rules for ${selector}`).toBe(1);
            return compiled.indexOf(found[0]);
         };

         it("keeps the light palette", () => {
            expect(compiled.filter(r => r.selector === PALETTE || r.selector === LIGHT_IN_PANE))
               .toEqual(lightRules);
         });

         it("gives the dark palette the shell popup edge", () => {
            expect(compiled[indexOf(EDGE)].body)
               .toBe("border: 1px solid var(--inet-default-border-color); box-shadow: var(--inet-shadow-medium);");
         });

         it("leaves palettes inside a dropdown pane to the pane's edge, with no shadow", () => {
            const edge = indexOf(EDGE);
            const inPane = indexOf(IN_PANE);
            // the pane draws the only edge; the restored light shadow smudged inside the dark pane (S6)
            expect(compiled[inPane].body).toBe("border: 0; box-shadow: none;");
            expect(inPane, "the dropdown-pane rule comes after the edge rule").toBeGreaterThan(edge);

            const scoped = rulesOf(encapsulateStyle(css, "c"));
            expect(scoped.length, "encapsulation keeps one rule per rule").toBe(compiled.length);
            expect(scoped.map(r => r.body), "encapsulation keeps the bodies").toEqual(compiled.map(r => r.body));

            // Angular 21.2.24: .shell-dark [_nghost-c] .color-picker-palette[_ngcontent-c] (0,4,0), then
            // .shell-dark .dropdown-pane [_nghost-c] .color-picker-palette[_ngcontent-c] (0,5,0)
            const edgeSelectors = selectorsOf(scoped[edge].selector);
            const paneSelectors = selectorsOf(scoped[inPane].selector);
            expect(edgeSelectors).toContain(".shell-dark [_nghost-c] .color-picker-palette[_ngcontent-c]");
            expect(paneSelectors)
               .toContain(".shell-dark .dropdown-pane [_nghost-c] .color-picker-palette[_ngcontent-c]");

            const max = (selectors: string[]) => selectors.map(specificityOf)
               .reduce((m, s) => compareSpecificity(s, m) > 0 ? s : m, [0, 0, 0]);
            const edgeMax = max(edgeSelectors);

            for(const s of paneSelectors) {
               expect(s, "names .shell-dark .dropdown-pane").toContain(".shell-dark .dropdown-pane");
               expect(compareSpecificity(specificityOf(s), edgeMax), `${s} >= the edge rule`)
                  .toBeGreaterThanOrEqual(0);
            }
         });

         it("adds no rule outside the dark shell", () => {
            // the light set: the source with the dark block (marker up to the next light rule) cut out
            const source = read(scssPath, scssPath);
            expect(source.split(resume).length - 1, `the anchor "${resume}"`).toBe(1);
            const lightSource = cutAt(source, MARKER) + source.slice(source.indexOf(resume));
            expect(source.indexOf(resume), "the dark block sits before the next light rule")
               .toBeGreaterThan(source.indexOf(MARKER));
            const light = rulesOf(compileScssSource(lightSource, dirname(scssPath)));
            const added = addedRules(compiled, light);

            expect(addedRules(light, compiled), "the light rules all survive").toEqual([]);
            expect(added.map(r => r.selector), "rules added").toEqual([EDGE, IN_PANE]);

            for(const rule of added) {
               for(const s of selectorsOf(rule.selector)) {
                  expect(s, "each added selector names .shell-dark").toContain(".shell-dark");
               }
            }
         });
      });
   }
});

describe("console level icons (PR18 Task 4)", () => {
   const scssPath = join(src, "app", "widget", "console-dialog", "console-dialog.component.scss");
   const MARKER = "// Dark shell (PR18):";
   let css: string;
   let compiled: Rule[];

   // each level icon: the light colour it keeps, and the dark alert text role it takes (K1)
   const ICONS: [string, string, string][] = [
      [".message-error-icon", "red", "var(--inet-danger-color-dark)"],
      [".message-warning-icon", "var(--inet-console-warning-color, orange)", "var(--inet-warning-color-dark)"],
      [".annotation-icon", "#0076f6", "var(--inet-info-color-dark)"],
   ];

   beforeAll(() => {
      css = compileScss(scssPath);
      compiled = rulesOf(css);
   });

   const indexOf = (selector: string): number => {
      const found = compiled.filter(r => r.selector === selector);
      expect(found.length, `rules for ${selector}`).toBe(1);
      return compiled.indexOf(found[0]);
   };

   it("keeps the light icons", () => {
      for(const [icon, light] of ICONS) {
         expect(compiled[indexOf(`.level-counter ${icon}`)].body).toBe(`color: ${light};`);
      }
   });

   it("gives the dark icons the dark alert colours", () => {
      for(const [icon, , dark] of ICONS) {
         expect(compiled[indexOf(`${DARK} .level-counter ${icon}`)].body).toBe(`color: ${dark};`);
      }

      expect(compiled.filter(r => r.selector.includes("shell-dark")).length, "the rules naming shell-dark")
         .toBe(ICONS.length);
   });

   it("outranks the light rules once encapsulated", () => {
      const scoped = rulesOf(encapsulateStyle(css, "c"));
      expect(scoped.length, "encapsulation keeps one rule per rule").toBe(compiled.length);
      expect(scoped.map(r => r.body), "encapsulation keeps the bodies").toEqual(compiled.map(r => r.body));

      for(const [icon] of ICONS) {
         const light = scoped[indexOf(`.level-counter ${icon}`)].selector;
         const lightSpec = Math.max(...selectorsOf(light).map(specificity));
         const darkSelectors = selectorsOf(scoped[indexOf(`${DARK} .level-counter ${icon}`)].selector);

         for(const s of darkSelectors) {
            expect(s, "names .shell-dark and the host attribute").toMatch(/\.shell-dark.*\[_nghost-c\]/);
            expect(specificity(s), `${s} beats ${light}`).toBeGreaterThan(lightSpec);
         }
      }
   });

   it("adds no rule outside the dark shell", () => {
      // the light set: the same source with the appended dark block cut away at its marker
      const light = rulesOf(compileScssSource(cutAt(read(scssPath, scssPath), MARKER), dirname(scssPath)));
      const added = addedRules(compiled, light);

      expect(addedRules(light, compiled), "the light rules all survive").toEqual([]);
      expect(added.map(r => r.selector), "rules added")
         .toEqual(ICONS.map(([icon]) => `${DARK} .level-counter ${icon}`));

      for(const rule of added) {
         for(const s of selectorsOf(rule.selector)) {
            expect(s, "each added selector names .shell-dark").toContain(".shell-dark");
         }
      }
   });
});

describe("colour scope toggle (PR18 Task 5)", () => {
   const scssPath = join(src, "app", "binding", "editor", "chart", "aesthetic",
      "categorical-color-pane.component.scss");
   const MARKER = "// Dark shell (PR18):";
   // the light rule that follows the dark block (where the light set resumes)
   const RESUME = ".color-pane__scope-hint {";
   const ON = ".color-pane__scope-option--on";
   const DARK_ON = `${DARK} ${ON}`;
   let css: string;
   let compiled: Rule[];

   beforeAll(() => {
      css = compileScss(scssPath);
      compiled = rulesOf(css);
   });

   const indexOf = (selector: string): number => {
      const found = compiled.filter(r => r.selector === selector);
      expect(found.length, `rules for ${selector}`).toBe(1);
      return compiled.indexOf(found[0]);
   };

   it("keeps the light selected segment", () => {
      expect(compiled[indexOf(ON)].body).toBe("background-color: var(--bs-primary); color: #fff;");
   });

   it("gives the dark selected segment the dark on-primary label and keeps its fill", () => {
      const body = compiled[indexOf(DARK_ON)].body;
      expect(body).toBe("color: var(--inet-dark-on-primary-text-color);");
      expect(body, "no background in the dark rule").not.toContain("background");
      expect(compiled.filter(r => r.selector.includes("shell-dark")).length, "the rules naming shell-dark")
         .toBe(1);
   });

   it("outranks the light rules once encapsulated", () => {
      const scoped = rulesOf(encapsulateStyle(css, "c"));
      expect(scoped.length, "encapsulation keeps one rule per rule").toBe(compiled.length);
      expect(scoped.map(r => r.body), "encapsulation keeps the bodies").toEqual(compiled.map(r => r.body));

      // the selected segment's light label (#fff) and the base option's (inherit)
      const lights = [ON, ".color-pane__scope-option"].map(sel => scoped[indexOf(sel)].selector);
      const lightSpec = Math.max(...lights.flatMap(l => selectorsOf(l).map(specificity)));

      for(const s of selectorsOf(scoped[indexOf(DARK_ON)].selector)) {
         expect(s, "names .shell-dark and the host attribute").toMatch(/\.shell-dark.*\[_nghost-c\]/);
         expect(specificity(s), `${s} beats the light labels`).toBeGreaterThan(lightSpec);
      }
   });

   it("adds no rule outside the dark shell", () => {
      // the light set: the source with the dark block (marker up to the next light rule) cut out
      const source = read(scssPath, scssPath);
      expect(source.split(RESUME).length - 1, `the anchor "${RESUME}"`).toBe(1);
      const lightSource = cutAt(source, MARKER) + source.slice(source.indexOf(RESUME));
      expect(source.indexOf(RESUME), "the dark block sits before the next light rule")
         .toBeGreaterThan(source.indexOf(MARKER));
      const light = rulesOf(compileScssSource(lightSource, dirname(scssPath)));
      const added = addedRules(compiled, light);

      expect(addedRules(light, compiled), "the light rules all survive").toEqual([]);
      expect(added.map(r => r.selector), "rules added").toEqual([DARK_ON]);

      for(const rule of added) {
         for(const s of selectorsOf(rule.selector)) {
            expect(s, "each added selector names .shell-dark").toContain(".shell-dark");
         }
      }
   });
});
