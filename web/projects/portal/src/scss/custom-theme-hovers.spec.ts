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
 * Guards the custom-theme gate of the shell's hover, focus and selected colours (Feature #85031). On a
 * custom-themed page (<html class="custom-theme">) every colour is the theme's, so the colours that
 * Feature #80673 gave these states don't apply there: an element keeps the look it had before, and a
 * keyboard-focused one still draws the focus ring. Every other page draws what it drew before.
 *
 * The gate is a :where() on the styled element, so it adds no specificity. The G numbers are the groups
 * of gated rules (there is no G6); removing any one gate fails a case here.
 *
 * The cases run a small cascade resolver (as in shell-control-border.spec.ts) over the compiled CSS:
 * global.scss, then styles.scss, then the component's sheet through Angular's style scoping. It orders
 * declarations by importance, specificity and order. A state is a fixture attribute, so an element can be
 * hovered or focused. Rules inside @media are skipped: none of the rules read here is in one.
 */
import { encapsulateStyle } from "@angular/compiler";
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { JSDOM } from "jsdom";
import { dirname, join } from "path";
import postcss from "postcss";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const web = join(src, "..", "..", "..");
const app = join(src, "app");
const browser = join(app, "portal", "data", "data-datasource-browser", "datasource-selection");

const NOT_THEMED = ":where(:not(:root.custom-theme *))";
const THEMED = ":where(:root.custom-theme *)";

// ---------------------------------------------------------------------------------------------------
// the compiled sheets

const SHEETS = {
   global: join(src, "global.scss"),
   styles: join(src, "styles.scss"),
   field: join(app, "binding", "editor", "fieldmc.component.scss"),
   detailOption: join(app, "binding", "editor", "table", "detail-option.component.scss"),
   alignment: join(app, "format", "objects", "binding-alignment-pane.component.scss"),
   wsHeader: join(app, "composer", "gui", "ws", "editor", "ws-header-cell.component.scss"),
   reorder: join(app, "composer", "dialog", "ws", "reorder-columns-dialog.component.scss"),
   apply: join(app, "widget", "slide-out", "apply-button.component.scss"),
   font: join(app, "widget", "font-pane", "font-pane.component.scss"),
   tip: join(app, "vsobjects", "dialog", "graph", "tip-pane.component.scss"),
   viewer: join(app, "vsobjects", "viewer-app.component.scss"),
   category: join(browser, "datasource-category-pane", "datasource-category-pane.component.scss"),
   search: join(browser, "datasource-search", "datasource-search.component.scss"),
   dataTree: join(app, "portal", "data", "data-navigation-tree", "data-sources-tree-view.component.scss"),
   customSelect: join(app, "widget", "custom-select", "custom-select.component.scss"),
   gridLine: join(app, "widget", "format", "grid-line-dropdown.component.scss"),
   taskCondition: join(app, "portal", "schedule", "schedule-task-editor", "conditions", "task-condition-pane.component.scss"),
   rowList: join(app, "portal", "schedule", "schedule-task-editor", "schedule-row-list", "schedule-row-list.component.scss"),
   vpm: join(app, "portal", "dialog", "vpm-condition-dialog", "vpm-condition-pane", "vpm-condition-item-pane",
      "vpm-condition-editor", "vpm-condition-editor.component.scss"),
};
type Sheet = keyof typeof SHEETS;
const COMPONENTS: Sheet[] = (Object.keys(SHEETS) as Sheet[]).filter(s => !["global", "styles"].includes(s));

// a stylesheet compiled once, without comments, a component's through Angular's scoping. Compiled by the
// sass command line in a node child process (sass's JS API refuses to compile in jsdom).
const compiled = new Map<Sheet, string>();
const css = (sheet: Sheet): string => {
   if(!compiled.has(sheet)) {
      const text = execFileSync(execPath, [
         join(web, "node_modules", "sass", "sass.js"),
         `--load-path=${web}`,
         `--load-path=${join(web, "node_modules")}`,
         `--load-path=${src}`,
         "--no-source-map",
         "--quiet",
         SHEETS[sheet],
      ], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");
      compiled.set(sheet, COMPONENTS.includes(sheet) ? encapsulateStyle(text, "c") : text);
   }

   return compiled.get(sheet);
};

// ---------------------------------------------------------------------------------------------------
// selectors

// the content of the parenthesis that opens at s[open]
const parenAt = (s: string, open: number): string => {
   let depth = 0;

   for(let i = open; i < s.length; i++) {
      depth += s[i] === "(" ? 1 : s[i] === ")" ? -1 : 0;

      if(depth === 0) {
         return s.slice(open + 1, i);
      }
   }

   return s.slice(open + 1);
};

// the parts of a selector outside parentheses and brackets, split at the characters in `at`
const splitTop = (s: string, at: string): string[] => {
   const out = [""];
   let depth = 0;

   for(const c of s) {
      depth += "([".includes(c) ? 1 : ")]".includes(c) ? -1 : 0;

      if(depth === 0 && at.includes(c)) {
         out.push("");
      }
      else {
         out[out.length - 1] += c;
      }
   }

   return out;
};

type Spec = [number, number, number];
const add = (a: Spec, b: Spec): Spec => [a[0] + b[0], a[1] + b[1], a[2] + b[2]];
const cmp = (a: Spec, b: Spec): number => a[0] - b[0] || a[1] - b[1] || a[2] - b[2];

// Selectors Level 4 specificity: :where() adds nothing; :is(), :not() and :has() add their most specific
// argument; types and pseudo-elements count in the last place
const specificity = (selector: string): Spec => {
   const token = /#[\w-]+|\.(?:[\w-]|\\.)+|\[[^\]]*\]|::?[\w-]+|[a-zA-Z][\w-]*|[\s\S]/y;
   let total: Spec = [0, 0, 0];
   let m: RegExpExecArray;
   token.lastIndex = 0;

   while((m = token.exec(selector)) !== null) {
      const t = m[0];

      if(t[0] === "#" && t.length > 1) {
         total = add(total, [1, 0, 0]);
      }
      else if(t[0] === "." && t.length > 1 || t[0] === "[") {
         total = add(total, [0, 1, 0]);
      }
      else if(t.startsWith("::") || t === ":before" || t === ":after") {
         total = add(total, [0, 0, 1]);
      }
      else if(t[0] === ":" && t.length > 1) {
         let args: string = null;

         if(selector[token.lastIndex] === "(") {
            args = parenAt(selector, token.lastIndex);
            token.lastIndex += args.length + 2;
         }

         if(t !== ":where") {
            total = add(total, [":is", ":not", ":has"].includes(t)
               ? splitTop(args, ",").map(specificity).reduce((a, b) => cmp(b, a) > 0 ? b : a)
               : [0, 1, 0]);
         }
      }
      else if(/[a-zA-Z]/.test(t[0])) {
         total = add(total, [0, 0, 1]);
      }
   }

   return total;
};

// ---------------------------------------------------------------------------------------------------
// the cascade

interface Decl {
   prop: string;
   value: string;
   important: boolean;
   selector: string;
   match: string;
   pseudo: string;
   spec: Spec;
   cls: string;
}

// user-action states are fixture attributes
const forMatching = (selector: string): string =>
   selector.replace(/:(hover|focus-visible|focus-within|focus|active)(?![\w-])/g, "[data-s-$1]");

// the declarations of a sheet in source order; @supports applies, @media and other at-rules don't
const declsOf = (text: string): Decl[] => {
   const out: Decl[] = [];

   postcss.parse(text).walkRules(rule => {
      for(let p: postcss.Node = rule.parent; p && p.type !== "root"; p = p.parent) {
         if((p as postcss.AtRule).name !== "supports") {
            return;
         }
      }

      const parts = rule.selectors.map(s => {
         const selector = s.replace(/\s+/g, " ").trim();
         const pseudo = selector.match(/::?(?:before|after)$|::[\w-]+(?:\([^)]*\))?.*$/);
         const element = pseudo ? selector.slice(0, pseudo.index) : selector;
         const subject = splitTop(splitTop(element.trim(), " >+~").pop(), ":")[0];
         return {
            selector,
            match: forMatching(element) || "*",
            pseudo: pseudo ? pseudo[0].replace(/^::?/, "") : "",
            spec: specificity(selector),
            // the first class the subject must have, to skip most selectors cheaply
            cls: (subject.match(/\.([\w-]+)(?!\\)/) || [])[1] || "",
         };
      });

      rule.each(node => {
         if(node.type === "decl") {
            const value = node.value.replace(/\s+/g, " ");
            parts.forEach(p => out.push({ ...p, prop: node.prop, value, important: !!node.important }));
         }
      });
   });

   return out;
};

const declsCache = new Map<Sheet, Decl[]>();
const sheetDecls = (sheet: Sheet): Decl[] => {
   if(!declsCache.has(sheet)) {
      declsCache.set(sheet, declsOf(css(sheet)));
   }

   return declsCache.get(sheet);
};

// what a case reads, with the properties that can set it
const READS = {
   fill: ["background-color", "background"],
   border: ["border-color", "border", "border-top-color", "border-top"],
   borderBottom: ["border-color", "border", "border-bottom-color", "border-bottom"],
   shadow: ["box-shadow"],
   outline: ["outline"],
   color: ["color"],
   cursor: ["cursor"],
   radius: ["border-radius"],
   weight: ["font-weight", "font"],
   iconToken: ["--inet-icon-color"],
   hoverBorderToken: ["--bs-btn-hover-border-color"],
};
type Read = keyof typeof READS;

// the declaration that wins on the element (or on its pseudo-element)
const winner = (decls: Decl[], el: Element, read: Read, pseudo = ""): Decl => {
   let best: Decl;

   for(const d of decls) {
      if(d.pseudo !== pseudo || !READS[read].includes(d.prop) || d.cls && !el.classList.contains(d.cls)) {
         continue;
      }

      if(best && (Number(d.important) - Number(best.important) || cmp(d.spec, best.spec)) < 0) {
         continue;
      }

      if(el.matches(d.match)) {
         best = d;
      }
   }

   return best;
};

// ---------------------------------------------------------------------------------------------------
// the pages

const PLAIN = {
   "light modern": ["", "viz-shell"],
   "light classic": ["", "viz-classic"],
   "dark modern": ["shell-dark", "viz-shell"],
};
const CUSTOM = {
   "themed modern": ["custom-theme", "viz-shell"],
   "themed classic": ["custom-theme", "viz-classic"],
};

// a page with the fixture; a component's fixture sits in its host, scoped as Angular scopes it
const page = ([html, body]: string[], fixture: string, scoped: boolean): Document => {
   const inner = scoped
      ? `<c-host _nghost-c>${fixture.replace(/<(\w[\w-]*)(?=[\s>])/g, "<$1 _ngcontent-c")}</c-host>` : fixture;
   return new JSDOM(`<!DOCTYPE html><html class="${html}"><body class="${body}">${inner}</body></html>`)
      .window.document;
};

const NEUTRAL = "var(--inet-ui-neutral-hover-bg-color)";
const LIST = "var(--inet-list-hover-bg-color)";
const INK = "var(--inet-hover-text-color)";
const PRIMARY_HOVER = "var(--inet-hover-primary-bg-color)";
const RING = "var(--inet-focus-ring)";
const SELECTED = "var(--inet-selected-item-bg-color)";
const SELECTED_TEXT = "var(--inet-selected-item-text-color)";
// the same declaration wins as without the state: the state changes nothing
const REST = "as at rest";
// no rule sets it
const NONE: string = undefined;
const chip = (spread: string) => `0 0 0 ${spread} ${NEUTRAL}`;
const chipRing = (spread: string) =>
   `${chip(spread)}, 0 0 0 calc(${spread} + var(--inet-focus-ring-width)) var(--inet-focus-ring-color)`;
const GHOST = "var(--icon-btn-ghost-spread)";

// a value, or a value and the specificity it must win with
type Want = Partial<Record<Read, string | [string, string]>>;

interface Case {
   name: string;
   sheet?: Sheet;
   // #t takes the states; the reads are of #g when there is one, else of #t
   html: string;
   on: string[];
   pseudo?: string;
   // the rule is for the modern look only (.viz-shell)
   modern?: boolean;
   themed: Want;
   plain: Want;
}

const HOVER = ["hover"];
const FOCUS = ["focus", "focus-visible"];
const BOTH = [...HOVER, ...FOCUS];

const check = (c: Case, scope: string[], want: Want) => {
   const doc = page(scope, c.html, !!c.sheet);
   const decls = [...sheetDecls("global"), ...sheetDecls("styles"), ...(c.sheet ? sheetDecls(c.sheet) : [])];
   const target = doc.getElementById("t");
   const el = doc.getElementById("g") || target;
   const reads = Object.keys(want) as Read[];
   const rest = reads.map(r => winner(decls, el, r, c.pseudo));
   c.on.forEach(s => target.setAttribute(`data-s-${s}`, ""));

   reads.forEach((r, i) => {
      const w = winner(decls, el, r, c.pseudo);
      const from = `${r}, set by ${w?.selector}`;
      const [value, spec] = [want[r]].flat();

      if(value === REST) {
         expect(w?.selector, from).toBe(rest[i]?.selector);
         expect(w?.value, from).toBe(rest[i]?.value);
      }
      else {
         expect(w?.value, from).toBe(value);
      }

      if(spec) {
         expect(w?.spec.join(","), from).toBe(spec);
      }
   });
};

const TAB = "<ul class=\"nav nav-tabs\"><li class=\"nav-item\"><a id=\"t\" class=\"nav-link\"></a></li></ul>";
// the chart type picker carries .fieldEditIcon on its host element; the other field icons are buttons
const FIELD_HOST = "<chart-type-button id=\"t\" class=\"fieldEditIcon\"></chart-type-button>";
const FIELD = "<button id=\"t\" class=\"fieldEditIcon\"><i id=\"g\" class=\"dimension-setting-icon\"></i></button>";
const APPLY = "<div class=\"input-group\"><button id=\"t\" class=\"btn btn-default input-group-btn\"></button></div>";

// a selected option of each dropdown, with the classes its template gives it
const OPTIONS: [Sheet, string][] = [
   ["customSelect", "<button id=\"t\" class=\"dropdown-item custom-select-option selected\"></button>"],
   ["gridLine", "<div id=\"t\" class=\"dropdown-item custom-select-option selected\"></div>"],
   ["vpm", "<li id=\"t\" class=\"dropdown-item custom-select-option editor-container__type-option selected\"></li>"],
];

// a type pill of the schedule task's Condition tab
const pill = (cls = "") => "<ul class=\"condition-edit-view__type-nav nav nav-pills mb-1\"><li class=\"nav-item\">" +
   `<button id="t" class="href-style nav-link condition-edit-view__type-link ${cls}"></button></li></ul>`;
const PILL_MARK = "var(--inet-nav-tabs-selected-border-color)";
const ROW_SELECTED = "var(--inet-shell-selected-bg-color)";
const ROW_BAR = "inset 3px 0 0 var(--inet-focus-ring-color)";

const CASES: Record<string, Case[]> = {
   "G1 icon button": [
      {
         name: "hover", html: "<i id=\"t\" class=\"help-icon icon-btn-ghost icon-btn-ghost--glyph\"></i>", on: HOVER,
         themed: { fill: REST, shadow: REST, color: REST },
         plain: { fill: [NEUTRAL, "0,6,0"], shadow: [chip(GHOST), "0,6,0"], color: [INK, "0,7,0"] },
      },
      {
         name: "the glyph inside, on hover",
         html: "<button id=\"t\" class=\"icon-btn-ghost\"><i id=\"g\" class=\"icon-color-default\"></i></button>", on: HOVER,
         themed: { color: REST },
         plain: { color: [INK, "0,7,1"] },
      },
      {
         name: "keyboard focus", html: "<button id=\"t\" class=\"icon-btn-ghost\"></button>", on: FOCUS,
         themed: { fill: REST, shadow: RING, outline: "none", color: REST },
         plain: { fill: [NEUTRAL, "0,2,0"], shadow: [chipRing(GHOST), "0,2,0"], outline: "none", color: REST },
      },
      {
         name: "keyboard focus and hover", html: "<button id=\"t\" class=\"icon-btn-ghost\"></button>", on: BOTH,
         themed: { fill: REST, shadow: RING, outline: "none", color: REST },
         plain: { fill: NEUTRAL, shadow: [chipRing(GHOST), "0,7,0"], outline: "none", color: INK },
      },
   ],
   "G2 dialog close": [
      {
         name: "hover", html: "<div class=\"modal-header\"><button id=\"t\" class=\"btn-close\"></button></div>", on: HOVER,
         themed: { fill: REST, shadow: REST, iconToken: REST },
         plain: { fill: [NEUTRAL, "0,4,0"], shadow: [chip("3px"), "0,4,0"], iconToken: [INK, "0,4,0"] },
      },
      {
         name: "keyboard focus", html: "<div class=\"modal-header\"><button id=\"t\" class=\"btn-close\"></button></div>",
         on: FOCUS,
         themed: { fill: REST, shadow: RING, outline: "none", iconToken: REST },
         plain: { fill: [NEUTRAL, "0,4,0"], shadow: [chipRing("3px"), "0,4,0"], outline: "none", iconToken: REST },
      },
      {
         name: "keyboard focus and hover",
         html: "<div class=\"modal-header\"><button id=\"t\" class=\"btn-close\"></button></div>", on: BOTH,
         themed: { fill: REST, shadow: RING, outline: "none", iconToken: REST },
         plain: { fill: NEUTRAL, shadow: [chipRing("3px"), "0,5,0"], outline: "none", iconToken: INK },
      },
   ],
   "G3 tab": [
      {
         name: "an inactive tab, hover", html: TAB, on: HOVER,
         themed: { fill: REST, border: ["var(--inet-default-border-color)", "0,3,0"] },
         plain: { fill: [NEUTRAL, "0,4,0"], border: ["transparent", "0,4,0"] },
      },
      {
         name: "the active tab keeps its look, hover", html: TAB.replace("nav-link", "nav-link active"), on: HOVER,
         themed: { fill: REST, border: REST },
         plain: { fill: REST, border: REST },
      },
   ],
   "G4 calendar day": [
      {
         name: "hover", on: HOVER,
         html: "<div class=\"ngb-dp-day\"><div id=\"t\" ngbDatepickerDayView class=\"btn-light\"></div></div>",
         themed: {
            fill: "var(--inet-button-light-hover-bg-color)",
            border: "1px solid var(--inet-button-light-hover-border-color)",
            outline: REST,
         },
         plain: { fill: [NEUTRAL, "0,4,0"], border: "transparent", outline: "none" },
      },
   ],
   "G5 worksheet details row": [
      {
         name: "hover", html: "<div id=\"t\" class=\"table-data__row\"></div>", on: HOVER,
         themed: { fill: [PRIMARY_HOVER, "0,2,0"], color: "inherit" },
         plain: { fill: [NEUTRAL, "0,3,0"], color: "inherit" },
      },
      {
         name: "an even row, hover", html: "<div></div><div id=\"t\" class=\"table-data__row\"></div>", on: HOVER,
         themed: { fill: PRIMARY_HOVER },
         plain: { fill: NEUTRAL },
      },
      {
         name: "a highlighted row keeps its fill, hover", on: HOVER,
         html: "<div></div><div id=\"t\" class=\"table-data__row highlighted\"></div>",
         themed: { fill: ["var(--inet-ws-row-selected-bg)", "0,2,0"] },
         plain: { fill: ["var(--inet-ws-row-selected-bg)", "0,2,0"] },
      },
   ],
   "G7 icon in a hovered row": [
      {
         name: "hover", html: "<i id=\"t\" class=\"icon-btn-in-row\"></i>", on: HOVER,
         themed: { color: REST },
         plain: { color: [INK, "0,6,0"] },
      },
   ],
   "G9 viewer toolbar button": [
      {
         name: "hover", sheet: "viewer", on: HOVER,
         html: "<button id=\"t\" class=\"viewer-toolbar-btn icon-hover-bg\"></button>",
         themed: { fill: [PRIMARY_HOVER, "0,3,0"] },
         plain: { fill: "var(--inet-vs-toolbar-bg-color)" },
      },
      {
         name: "the chip, hover", sheet: "viewer", on: HOVER, pseudo: "before",
         html: "<button id=\"t\" class=\"viewer-toolbar-btn icon-hover-bg\"></button>",
         themed: { fill: REST },
         plain: { fill: "var(--inet-collapse-handle-hover-bg-color)" },
      },
   ],
   "G10 worksheet header button": [
      {
         name: "hover", sheet: "wsHeader", on: HOVER,
         html: "<div class=\"column-buttons\"><button id=\"t\" class=\"column-button hover-bg-primary\"></button></div>",
         themed: { fill: PRIMARY_HOVER },
         plain: { fill: "var(--inet-overlay-hover-bg-color)" },
      },
   ],
   "G11 field edit icon": [
      {
         name: "hover", sheet: "field", html: FIELD_HOST, on: HOVER, modern: true,
         themed: { fill: REST },
         plain: { fill: NEUTRAL },
      },
      {
         name: "the glyph, hover", sheet: "field", html: FIELD, on: HOVER, modern: true,
         themed: { color: REST },
         plain: { color: INK },
      },
      ...["focus", "focus-visible", "focus-within"].map((state): Case => ({
         name: state, sheet: "field", html: FIELD_HOST, on: [state], modern: true,
         themed: { fill: REST, shadow: RING, border: "var(--inet-primary-color)" },
         plain: { fill: NEUTRAL, shadow: RING, border: "var(--inet-primary-color)" },
      })),
      {
         name: "open menu", sheet: "field", on: [], modern: true,
         html: FIELD_HOST.replace("fieldEditIcon", "fieldEditIcon fieldEditIcon--open"),
         themed: { fill: undefined, shadow: RING },
         plain: { fill: NEUTRAL, shadow: RING },
      },
   ],
   "G12 table option button": [
      {
         name: "hover", sheet: "detailOption", html: "<button id=\"t\"></button>", on: HOVER,
         themed: { fill: REST, color: REST },
         plain: { fill: NEUTRAL, color: INK },
      },
      {
         name: "keyboard focus", sheet: "detailOption", html: "<button id=\"t\"></button>", on: FOCUS,
         themed: { fill: REST, shadow: RING, outline: "none" },
         plain: { fill: NEUTRAL, shadow: RING, outline: "none" },
      },
   ],
   "G13 alignment toggle": [
      {
         name: "hover", sheet: "alignment", html: "<button id=\"t\" class=\"toggleButton\"></button>", on: HOVER,
         themed: { fill: REST },
         plain: { fill: NEUTRAL },
      },
      {
         name: "the glyph, hover", sheet: "alignment", on: HOVER,
         html: "<button id=\"t\" class=\"toggleButton\"><i id=\"g\" class=\"align-left-icon\"></i></button>",
         themed: { color: REST },
         plain: { color: INK },
      },
      {
         name: "keyboard focus", sheet: "alignment", html: "<button id=\"t\" class=\"toggleButton\"></button>", on: FOCUS,
         themed: { fill: REST, shadow: RING, outline: "none" },
         plain: { fill: NEUTRAL, shadow: RING, outline: "none" },
      },
   ],
   "G14 Apply button half": [
      {
         name: "keyboard focus", sheet: "apply", html: APPLY, on: FOCUS,
         themed: { fill: "var(--inet-button-default-hover-bg-color)", shadow: RING },
         plain: { fill: NEUTRAL, shadow: RING },
      },
   ],
   "G15 font list row": [
      {
         name: "hover", sheet: "font", html: "<li id=\"t\" class=\"font-option\"></li>", on: HOVER,
         themed: { fill: REST, cursor: "pointer" },
         plain: { fill: LIST, cursor: "pointer" },
      },
   ],
   "G16 flyover list row": [
      {
         name: "hover", sheet: "tip", on: HOVER,
         html: "<div id=\"t\" class=\"flyover-item\"><input type=\"checkbox\" class=\"form-check-input\"></div>",
         themed: { fill: REST, radius: REST },
         plain: { fill: LIST, radius: "var(--inet-radius-sm)" },
      },
   ],
   "G17 reorder list row": [
      {
         name: "hover", sheet: "reorder", html: "<div class=\"cdk-virtual-scroll-content-wrapper\"><div id=\"t\"></div></div>",
         on: HOVER,
         themed: { fill: REST },
         plain: { fill: LIST },
      },
   ],
   "G18 data source category row": [
      {
         name: "hover", sheet: "category", html: "<div id=\"t\" class=\"datasource-category-option\"></div>", on: HOVER,
         themed: { fill: PRIMARY_HOVER },
         plain: { fill: NEUTRAL },
      },
   ],
   "G19 data source search button and Data tab switch": [
      {
         name: "search button, hover", sheet: "search", on: HOVER,
         html: "<button id=\"t\" class=\"datasource-search-field__button\"></button>",
         themed: { fill: REST, color: REST },
         plain: { fill: NEUTRAL, color: INK },
      },
      {
         name: "search glyph, hover", sheet: "search", on: HOVER,
         html: "<button id=\"t\" class=\"datasource-search-field__button\"><i id=\"g\" class=\"icon-color-default\"></i></button>",
         themed: { color: REST },
         plain: { color: INK },
      },
      {
         name: "search button, keyboard focus", sheet: "search", on: FOCUS,
         html: "<button id=\"t\" class=\"datasource-search-field__button\"></button>",
         themed: { fill: REST, shadow: RING, outline: "none" },
         plain: { fill: NEUTRAL, shadow: RING, outline: "none" },
      },
      {
         name: "tab switch, hover", sheet: "dataTree", html: "<button id=\"t\" class=\"data-tree-switch__button\"></button>",
         on: HOVER,
         themed: { fill: REST, color: REST },
         plain: { fill: NEUTRAL, color: "var(--inet-text-color)" },
      },
   ],
   "G20 selected option": OPTIONS.flatMap(([sheet, html]) => [[], HOVER, FOCUS].map((on): Case => ({
      name: [sheet, ...on].join(", "), sheet, html, on,
      themed: { fill: SELECTED, color: SELECTED_TEXT },
      plain: {
         fill: "var(--inet-shell-selected-bg-color)",
         color: sheet === "gridLine" ? SELECTED_TEXT : "var(--inet-text-color)",
      },
   }))),
   "G21 small popup button": [
      {
         name: "hover border", html: "<button id=\"t\" class=\"popup-editor__button btn\"></button>", on: HOVER,
         themed: { hoverBorderToken: "var(--inet-default-border-color)" },
         plain: { hoverBorderToken: "transparent" },
      },
   ],
   "G22 selected menu item": ["bg-selected", "bg-bold-selected"].flatMap(cls => [
      ...["hover", "focus", "active"].map((state): Case => ({
         name: `${cls}, ${state}`, html: `<button id="t" class="dropdown-item ${cls}"></button>`, on: [state],
         themed: { fill: PRIMARY_HOVER },
         plain: { fill: ["var(--inet-shell-selected-bg-color)", "0,3,0"] },
      })),
      {
         name: `${cls}, the keyboard ring`, html: `<button id="t" class="dropdown-item ${cls}"></button>`, on: FOCUS,
         pseudo: "after",
         themed: { shadow: "inset 0 0 0 var(--inet-focus-ring-width) var(--inet-focus-ring-color)" },
         plain: { shadow: "inset 0 0 0 var(--inet-focus-ring-width) var(--inet-focus-ring-color)" },
      },
   ]),
   "schedule condition type pills (#85978)": [
      {
         name: "the strip", sheet: "taskCondition", on: [],
         html: "<ul id=\"t\" class=\"condition-edit-view__type-nav nav nav-pills mb-1\"></ul>",
         themed: { fill: NONE },
         plain: { fill: "var(--inet-shell-surface-subtle)" },
      },
      {
         name: "an unselected pill", sheet: "taskCondition", html: pill(), on: [],
         themed: { fill: "transparent", color: "var(--inet-text-color)", weight: "500", border: "1px solid transparent" },
         plain: { fill: "transparent", color: "var(--inet-text-muted-color)", weight: "500", border: "1px solid transparent" },
      },
      {
         name: "an unselected pill, hover", sheet: "taskCondition", html: pill(), on: HOVER,
         themed: { fill: REST, color: "var(--inet-text-color)" },
         plain: { fill: NEUTRAL, color: "var(--inet-text-color)" },
      },
      ...[[], HOVER].map((on): Case => ({
         name: ["the selected pill", ...on].join(", "), sheet: "taskCondition", html: pill("selected"), on,
         themed: { fill: "transparent", color: "var(--inet-text-color)", weight: "600", border: PILL_MARK },
         plain: {
            fill: on.length ? NEUTRAL : ROW_SELECTED, color: "var(--inet-text-color)", weight: "500",
            border: "1px solid transparent",
         },
      })),
   ],
   "schedule and action list (#85978)": [
      {
         name: "the header", sheet: "rowList", modern: true, on: [],
         html: "<header id=\"t\" class=\"schedule-row-list__head\"></header>",
         themed: { fill: NONE },
         plain: { fill: "var(--inet-shell-surface-subtle)" },
      },
      {
         name: "Add, hover", sheet: "rowList", modern: true, on: HOVER,
         html: "<button id=\"t\" class=\"schedule-row-list__add\"></button>",
         themed: { fill: REST, color: REST },
         plain: { fill: NEUTRAL, color: REST },
      },
      {
         name: "a row, hover", sheet: "rowList", modern: true, on: HOVER,
         html: "<li id=\"t\" class=\"schedule-row-list__row\"></li>",
         themed: { fill: NONE },
         plain: { fill: NEUTRAL },
      },
      ...[[], HOVER].map((on): Case => ({
         name: ["the selected row", ...on].join(", "), sheet: "rowList", modern: true, on,
         html: "<li id=\"t\" class=\"schedule-row-list__row is-selected\"></li>",
         themed: { fill: NONE, shadow: ROW_BAR },
         plain: { fill: ROW_SELECTED, shadow: ROW_BAR },
      })),
      {
         name: "Needs attention", sheet: "rowList", modern: true, on: [],
         html: "<span id=\"t\" class=\"schedule-row-list__status\"></span>",
         themed: { color: "var(--inet-text-color)" },
         plain: { color: "var(--inet-dark-danger-text-color, var(--inet-danger-color-dark))" },
      },
      {
         name: "the Needs attention icon", sheet: "rowList", modern: true, on: [],
         html: "<span id=\"t\" class=\"schedule-row-list__status\"><i id=\"g\" class=\"alert-circle-icon icon-size1\"></i></span>",
         themed: { color: "var(--inet-text-color)" },
         plain: { color: "var(--inet-icon-color)" },
      },
      {
         name: "delete, hover", sheet: "rowList", modern: true, on: HOVER,
         html: "<button id=\"t\" class=\"schedule-row-list__del\"></button>",
         themed: { fill: REST, color: "var(--inet-text-color)" },
         plain: { fill: NEUTRAL, color: "var(--inet-text-color)" },
      },
   ],
};

describe("custom-themed pages keep their theme's hover, focus and selected colours (Feature #85031)", () => {
   beforeAll(() => {
      (Object.keys(SHEETS) as Sheet[]).forEach(sheetDecls);
   }, 240000);

   for(const [group, cases] of Object.entries(CASES)) {
      describe(group, () => {
         for(const c of cases) {
            const applies = ([, scope]: [string, string[]]) => !c.modern || scope[1] === "viz-shell";

            for(const [name, scope] of Object.entries(CUSTOM).filter(applies)) {
               it(`${name}: ${c.name}`, () => check(c, scope, c.themed));
            }

            for(const [name, scope] of Object.entries(PLAIN).filter(applies)) {
               it(`${name}: ${c.name}`, () => check(c, scope, c.plain));
            }
         }
      });
   }

   describe("G8 collapse handle hover", () => {
      const TOKEN = "--inet-collapse-handle-hover-bg-color";
      const onRoot = (scope: string[], theme = ""): string => {
         const root = page(scope, "", false).documentElement;
         let best: Decl;

         for(const d of [...sheetDecls("global"), ...declsOf(theme)]) {
            if(d.prop === TOKEN && root.matches(d.match) && !(best && cmp(d.spec, best.spec) < 0)) {
               best = d;
            }
         }

         return best.value;
      };

      it("is the shared overlay on a themed page, and a theme's own value still wins", () => {
         for(const scope of Object.values(CUSTOM)) {
            expect(onRoot(scope)).toBe("var(--inet-overlay-hover-bg-color)");
            expect(onRoot(scope, `:root { ${TOKEN}: red; }`)).toBe("red");
         }
      });

      it("keeps the light shell's lighter value on other pages", () => {
         expect(onRoot(PLAIN["light modern"])).toBe("rgba(0, 0, 0, 0.06)");
         expect(onRoot(PLAIN["light classic"])).toBe("rgba(0, 0, 0, 0.06)");
         expect(onRoot(PLAIN["dark modern"])).toBe("var(--inet-overlay-hover-bg-color)");
      });
   });

   // -------------------------------------------------------------------------------------------------
   // neighbours

   // these read many elements in one case, so a busy machine needs longer than the default 5 s
   const NEIGHBOUR_TIMEOUT = 60000;
   const ALL = Object.entries({ ...CUSTOM, ...PLAIN });
   const read = (scope: string[], html: string, on: string[], what: Read, theme = ""): Decl => {
      const t = page(scope, html, false).getElementById("t");
      on.forEach(s => t.setAttribute(`data-s-${s}`, ""));
      return winner([...sheetDecls("global"), ...sheetDecls("styles"), ...declsOf(theme)], t, what);
   };

   it("fills a hovered modern dialog tab (#84399) on an unthemed page only, and colours its text on all (#85060)", () => {
      const dialogTab = `<div class="modal-body">${TAB}</div>`;

      for(const [name, scope] of ALL.filter(([, s]) => s[1] === "viz-shell")) {
         const fill = read(scope, dialogTab, HOVER, "fill");
         const color = read(scope, dialogTab, HOVER, "color");
         // the block's own resting fill wins on a themed page, so a theme that sets the token gets no fill either
         expect(fill.value, name).toBe(name in CUSTOM ? "transparent" : NEUTRAL);
         expect(fill.selector, name).toContain(".viz-shell .modal-body .nav-tabs");
         expect(color.value, name).toBe("var(--inet-text-color)");
         expect(color.selector, name).toContain(".viz-shell .modal-body .nav-tabs");
         expect(read(scope, dialogTab, HOVER, "borderBottom").value, name)
            .toBe(read(scope, dialogTab, [], "borderBottom").value);
      }
   }, NEIGHBOUR_TIMEOUT);

   it("lets a theme's own hover rule, written at the weight of main's, win", () => {
      const theme = ".nav-tabs .nav-link:hover { border-color: red; background-color: blue; }";
      const row = "<div id=\"t\" class=\"table-data__row\"></div>";
      const button = "<button id=\"t\" class=\"viewer-toolbar-btn icon-hover-bg\"></button>";

      for(const [name, scope] of Object.entries(CUSTOM)) {
         expect(read(scope, TAB, HOVER, "border", theme).value, name).toBe("red");
         expect(read(scope, TAB, HOVER, "fill", theme).value, name).toBe("blue");
         expect(read(scope, row, HOVER, "fill", ".table-data__row:hover { background-color: red; }").value, name).toBe("red");
         expect(read(scope, button, HOVER, "fill",
            ".icon-hover-bg:not([disabled]):hover { background-color: red; }").value, name).toBe("red");
      }
   }, NEIGHBOUR_TIMEOUT);

   // a value with its variables replaced; none of the ones read here is declared below <html>
   const resolve = (decls: Decl[], root: Element, value: string): string => {
      const m = value.match(/^var\((--[\w-]+)\)$/);

      if(!m) {
         return value.toLowerCase();
      }

      const own = decls.filter(d => d.prop === m[1] && !d.pseudo && root.matches(d.match));
      return resolve(decls, root, own.reduce((a, b) => cmp(b.spec, a.spec) >= 0 ? b : a).value);
   };

   it("pairs a selected option's text with its fill, whatever the theme sets", () => {
      const luminance = (hex: string) => [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255)
         .map(c => c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4))
         .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i], 0);
      const themes = {
         "a dark fill and white text":
            ":root { --inet-selected-item-bg-color: #1f4e79; --inet-selected-item-text-color: #ffffff; }",
         "neither colour": ":root { --inet-primary-color: #123456; }",
      };

      for(const [name, scope] of Object.entries(CUSTOM)) {
         for(const [theme, text] of Object.entries(themes)) {
            const decls = [...sheetDecls("global"), ...declsOf(text)];

            for(const [sheet, html] of OPTIONS) {
               const t = page(scope, html, true).getElementById("t");
               const all = [...decls, ...sheetDecls(sheet)];
               const [fill, ink] = (["fill", "color"] as Read[])
                  .map(r => resolve(decls, t.ownerDocument.documentElement, winner(all, t, r).value));
               const [hi, lo] = [luminance(fill), luminance(ink)].sort((a, b) => b - a);
               expect((hi + 0.05) / (lo + 0.05), `${name}, ${theme}, ${sheet}: ${ink} on ${fill}`)
                  .toBeGreaterThanOrEqual(4.5);
            }
         }
      }
   }, NEIGHBOUR_TIMEOUT);

   it("gives a disabled icon button nothing", () => {
      for(const [name, scope] of ALL) {
         for(const html of ["<button id=\"t\" class=\"icon-btn-ghost\" disabled></button>",
                            "<button id=\"t\" class=\"icon-btn-ghost disabled\"></button>"])
         {
            for(const what of ["fill", "shadow", "color"] as Read[]) {
               expect(read(scope, html, HOVER, what)?.selector, `${name} ${what}`)
                  .toBe(read(scope, html, [], what)?.selector);
            }
         }
      }
   }, NEIGHBOUR_TIMEOUT);

   it("stays out of dashboard content, themed or not", () => {
      for(const [name, scope] of ALL) {
         for(const html of ["<div class=\"viewer-root\"><i id=\"t\" class=\"icon-btn-ghost\"></i></div>",
                            "<div class=\"viewer-root\"><div class=\"modal-header\"><button id=\"t\" class=\"btn-close\">" +
                            "</button></div></div>"])
         {
            for(const what of ["fill", "iconToken"] as Read[]) {
               expect(read(scope, html, BOTH, what)?.selector, `${name} ${what}`)
                  .toBe(read(scope, html, [], what)?.selector);
            }

            expect(read(scope, html, BOTH, "shadow")?.value || "", name).not.toMatch(/neutral|--inet-focus-ring\b/);
         }
      }
   }, NEIGHBOUR_TIMEOUT);

   // -------------------------------------------------------------------------------------------------
   // the gate itself

   it("adds no specificity, and a themed rule draws only theme variables", () => {
      expect(specificity(NOT_THEMED)).toEqual([0, 0, 0]);
      expect(specificity(THEMED)).toEqual([0, 0, 0]);

      // a weight is not a colour (the selected schedule type pill, #85978)
      const themed = (Object.keys(SHEETS) as Sheet[]).flatMap(sheetDecls)
         .filter(d => d.selector.includes(THEMED) && d.prop !== "font-weight");
      expect(themed.length).toBeGreaterThan(0);

      for(const d of themed) {
         expect(d.value, d.selector).toMatch(/^var\(--inet-[\w-]+\)$/);
      }
   });

   it("is on every hover or focus rule of these elements that draws one of the shell's hover fills", () => {
      // the other rules here that read one of the fills, and why they carry no gate
      const KNOWN = [
         / button\.fieldEditIcon\S*:hover:not\(:disabled\)/, // the field icon drawn as a button, #8503
         / \.popup-editor__container--panel\S* \.font-option/, // the Format panel's Font popup, #84086
      ];
      const FILLS = /--inet-(ui-neutral-hover|list-hover|collapse-handle-hover|overlay-hover)-bg-color/;
      const ELEMENTS = /\.(icon-btn-ghost|icon-btn-in-row|btn-close|nav-tabs|nav-pills|table-data__row|ngb-dp-day|dropdown-item)(?![\w-])/;
      const open: string[] = [];

      for(const sheet of ["global", ...COMPONENTS] as Sheet[]) {
         for(const d of sheetDecls(sheet)) {
            if(FILLS.test(d.value) && !d.prop.startsWith("--") && /:hover|:focus/.test(d.selector) &&
               (sheet !== "global" || ELEMENTS.test(d.selector)) && !/custom-theme|\.shell-dark/.test(d.selector) &&
               !KNOWN.some(k => k.test(d.selector)))
            {
               open.push(`${sheet}: ${d.selector}`);
            }
         }
      }

      expect(open).toEqual([]);
   });
});
