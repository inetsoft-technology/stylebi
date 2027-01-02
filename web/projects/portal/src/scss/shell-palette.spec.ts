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
 * Guards the shell palette (Feature #80673): the shell's own state values live in a shell-only
 * token set, dashboard content keeps today's values, and custom-themed pages keep today's colours.
 * Anchored on selectors and token names, not on computed colours.
 */
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));

// a file under web/projects/portal/src
const read = (relPath: string): string => readFileSync(join(__dirname, "..", relPath), "utf-8");

// a file under the repository root
const readRepo = (relPath: string): string =>
   readFileSync(join(__dirname, "..", "..", "..", "..", "..", relPath), "utf-8");

// the top-level block that opens with `selector {`, up to its closing brace at line start
const block = (src: string, selector: string): string => {
   const escaped = selector.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
   const m = src.match(new RegExp(`^${escaped}\\s*\\{[\\s\\S]*?^\\}`, "m"));
   expect(m, `no top-level ${selector} block`).not.toBeNull();
   return m[0];
};

// custom property declarations in a block, as name -> value
const declarations = (css: string): Map<string, string> => {
   const result = new Map<string, string>();

   for(const m of css.matchAll(/^\s*(--[\w-]+)\s*:\s*([^;]*?)\s*;/gm)) {
      result.set(m[1], m[2]);
   }

   return result;
};

const variables = () => read("scss/_variables.scss");
const runtimeTokens = () => declarations(block(variables(), "@mixin inet-runtime-tokens"));
// every token set emitted on :root: the runtime tokens, the Bootstrap bridge and the legacy viz state
const rootTokens = () => new Map([
   ...runtimeTokens(),
   ...declarations(block(read("scss/_bootstrap-override.scss"), "@mixin inet-bootstrap-bridge")),
   ...declarations(block(read("scss/_viz-tokens.scss"), "@mixin inet-viz-legacy-state-tokens")),
]);

// global.scss compiled, without comments, once per run. Compiled by the sass command line in a node
// child process: the project's test environment is jsdom, where sass's JS API refuses to compile (it
// checks process.release.name on the global), and the global process there has no execPath, so
// node:process supplies it.
let compiledCss: string;
const compiledGlobal = (): string => {
   if(compiledCss == null) {
      const web = join(__dirname, "..", "..", "..", "..");
      compiledCss = execFileSync(execPath, [
         join(web, "node_modules", "sass", "sass.js"),
         `--load-path=${web}`,
         `--load-path=${join(web, "node_modules")}`,
         "--no-source-map",
         "--quiet",
         join(__dirname, "..", "global.scss"),
      ], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");
   }

   return compiledCss;
};

// the bases and every token in `tokens` whose value reads one of them through var(), transitively
const chainOf = (tokens: Map<string, string>, bases: string[]): Set<string> => {
   const chain = new Set(bases);
   let grew = true;

   while(grew) {
      grew = false;

      for(const [name, value] of tokens) {
         const refs = [...value.matchAll(/var\((--[\w-]+)/g)].map(r => r[1]);

         if(!chain.has(name) && refs.some(r => chain.has(r))) {
            chain.add(name);
            grew = true;
         }
      }
   }

   return chain;
};

// the base tokens PR7 gives a shell-only value, and every runtime token that derives from them
const PR7_BASE_TOKENS = [
   "--inet-focus-ring-color",
   "--inet-focus-ring-width",
   "--inet-shell-selected-bg-color",
   "--inet-text-muted-color",
   "--inet-shell-surface-hover",
];
const PR7_CHAIN = [
   ...PR7_BASE_TOKENS,
   // ring
   "--inet-focus-ring",
   // selected
   "--inet-selected-item-bg-color",
   "--inet-table-selected-bg-color",
   "--inet-list-selected-bg-color",
   // muted text
   "--inet-shell-text-muted",
   "--inet-table-heading-text-color",
   "--inet-ui-neutral-color",
   "--inet-button-default-text-color",
   // hover
   "--inet-ui-neutral-hover-bg-color",
   "--inet-hover-primary-bg-color",
   "--inet-hover-secondary-bg-color",
   "--inet-table-hover-bg-color",
   "--inet-list-hover-bg-color",
   "--inet-button-secondary-hover-bg-color",
   "--inet-button-default-hover-bg-color",
   "--inet-button-light-hover-bg-color",
];
// the same chain in the Bootstrap bridge (_bootstrap-override.scss), also declared on :root
const BRIDGE_CHAIN = [
   "--bs-secondary-color",
   "--bs-dropdown-link-hover-bg",
   "--bs-list-group-action-hover-bg",
   "--bs-list-group-active-bg",
];
// and in the legacy viz state tokens (_viz-tokens.scss), which a viz scope replaces
const VIZ_CHAIN = [
   "--inet-viz-selected-bg",
   "--inet-viz-sorted-color",
];
const CONTENT_CHAIN = [...PR7_CHAIN, ...BRIDGE_CHAIN];
// PR19b: the content rule also keeps today's input edge (the runtime alias) and turns the shell's three
// private control-edge tokens off (shell-control-border.spec.ts)
const PR19B_CONTENT = new Map([
   ["--inet-input-border-color", "var(--inet-default-border-color)"],
   ["--inet-control-edge-color", "initial"],
   ["--inet-control-edge-inner", "initial"],
   ["--inet-control-edge-on-fill", "initial"],
]);

const CONTENT_RULE = ":where(:root:not(.custom-theme)) " +
   ":where(#{$dashboard-content}, #{$content-popup}, #{$annotation-tooltip})" +
   ":where(:not(.dropdown-datepicker.viz-dark))";
// the same elements as the dark shell's legacy viz rule, which leaves the annotation tooltips out
const VIZ_RULE = ":where(:root:not(.custom-theme)) " +
   ":where(#{$dashboard-content}, #{$content-popup})" +
   ":where(:not(#{$viz-scopes}):not(:is(#{$viz-scopes}) *))";

describe("shell-only state tokens", () => {
   it("are a mixin of their own", () => {
      expect(variables()).toMatch(/^@mixin inet-shell-state-tokens\s*\{/m);
   });

   it("are included on the root of an unthemed page, after the runtime tokens", () => {
      const src = variables();
      const runtime = block(src, ":root");
      const state = block(src, ":root:where(:not(.custom-theme))");

      expect(runtime).toMatch(/@include inet-runtime-tokens;/);
      expect(state).toMatch(/@include inet-shell-state-tokens;/);
      // same specificity as :root, so it must come later to win
      expect(src.indexOf(state)).toBeGreaterThan(src.indexOf(runtime));
   });

   it("keep :root's own specificity: neither 0,0,0 nor 0,2,0 (which would tie :root.shell-dark)", () => {
      const src = variables();

      expect(src).not.toMatch(/^:where\(:root:not\(\.custom-theme\)\)\s*\{/m);
      expect(src).not.toMatch(/^:root:not\(\.custom-theme\)\s*\{/m);
   });
});

describe("light dashboard content", () => {
   const contentRule = () => block(variables(), CONTENT_RULE);

   it("has $annotation-tooltip in _variables.scss with the rest of the content boundary", () => {
      expect(variables()).toMatch(/^\$annotation-tooltip:\s*"\.hidden__annotation-tooltip, \.vs-annotation__tooltip";/m);
      expect(read("scss/_shell-dark.scss")).not.toMatch(/^\$annotation-tooltip:/m);
   });

   it("lists every :root token that derives from a PR7 base token", () => {
      const chain = chainOf(rootTokens(), PR7_BASE_TOKENS);

      expect([...chain].sort()).toEqual([...CONTENT_CHAIN, ...VIZ_CHAIN].sort());
   });

   it("re-declares the PR7 chain with the :root tokens' own expressions", () => {
      const tokens = rootTokens();
      const declared = declarations(contentRule());

      for(const name of CONTENT_CHAIN) {
         expect(declared.get(name), name).toBe(tokens.get(name));
      }
   });

   it("re-declares only the PR7 chain and PR19b's control edge, never the whole runtime token set", () => {
      const css = contentRule();
      const declared = declarations(css);

      expect([...declared.keys()].sort()).toEqual([...CONTENT_CHAIN, ...PR19B_CONTENT.keys()].sort());

      for(const [name, value] of PR19B_CONTENT) {
         expect(declared.get(name), name).toBe(value);
      }

      expect(css).not.toMatch(/@include inet-runtime-tokens/);
   });

   it("does not take the shell-only state tokens", () => {
      expect(contentRule()).not.toMatch(/@include inet-shell-state-tokens/);
   });

   it("is gated off on custom-themed pages and leaves the dark-marked calendar to its own block", () => {
      // the gate and the exclusion are in the selector the block helper matches
      expect(contentRule()).toContain(CONTENT_RULE);
      expect(CONTENT_RULE).toMatch(/^:where\(:root:not\(\.custom-theme\)\) /);
      expect(CONTENT_RULE).toMatch(/:where\(:not\(\.dropdown-datepicker\.viz-dark\)\)$/);
   });

   it("re-declares the scroll bar color, inherited from <html> where it is computed from the muted token", () => {
      const scrollbar = /^\s*scrollbar-color:\s*([^;]*?)\s*;/m;
      const root = block(read("scss/internal/_html-override.scss"), "html").match(scrollbar);
      const content = contentRule().match(scrollbar);

      expect(root).not.toBeNull();
      expect(root[1]).toMatch(/var\(--inet-text-muted-color\)/);
      expect(content, "no scrollbar-color in the content rule").not.toBeNull();
      expect(content[1]).toBe(root[1]);
   });

   it("re-declares the legacy viz state chain outside viz scopes only, which set their own", () => {
      const tokens = rootTokens();
      const declared = declarations(block(variables(), VIZ_RULE));

      expect([...declared.keys()].sort()).toEqual([...VIZ_CHAIN].sort());

      for(const name of VIZ_CHAIN) {
         expect(declared.get(name), name).toBe(tokens.get(name));
      }
   });

   it("has $viz-scopes in _variables.scss, shared with the dark shell's legacy viz rule", () => {
      expect(variables()).toMatch(/^\$viz-scopes:\s*"\.viz-modern, \.viz-dark, \.viz-shell, \.viz-shell-dark, \[data-viz-theme=\\"v2\\"\]";/m);
      expect(read("scss/_shell-dark.scss")).not.toMatch(/^\$viz-scopes:/m);
   });
});

describe("dark-marked calendar in the light shell", () => {
   const CAL_RULE = ":where(:root:not(.custom-theme):not(.shell-dark)) .dropdown-datepicker.viz-dark";
   // PR19b's own pin for the input edge, modern light only (light classic inherits body's value)
   const PR19B_PIN = ":where(:root:not(.custom-theme):not(.shell-dark)) :where(body:not(.viz-classic)) .dropdown-datepicker.viz-dark";
   const SCROLLBAR = /^\s*scrollbar-color:\s*([^;]*?)\s*;/m;
   // the values :root gave these base tokens before PR7 (284e8fcee4)
   const PRE_PR7_BASES = {
      "--inet-focus-ring-color": "rgba(217, 122, 26, 0.28)",
      "--inet-shell-selected-bg-color": "#E7E2D8",
      "--inet-text-muted-color": "#6A685F",
      "--inet-shell-surface-hover": "#ECE9E2",
   };
   const calRule = () => block(variables(), CAL_RULE);
   const calendarBlock = () => block(read("scss/_shell-dark.scss"), ".dropdown-datepicker.viz-dark");
   // every declaration in a block (custom properties and scrollbar-color), as name -> value
   const props = (css: string): Map<string, string> => {
      const result = declarations(css);
      const scrollbar = css.match(SCROLLBAR);

      if(scrollbar) {
         result.set("scrollbar-color", scrollbar[1]);
      }

      return result;
   };
   // the content rule's value of `name`, with Sass variables and var() references resolved from the
   // same rule (the content values are the pre-PR7 ones); the ring width is unchanged by PR7, so it stays
   const resolved = (name: string): string => {
      const content = props(block(variables(), CONTENT_RULE));
      const resolve = (value: string): string => value
         .replace(/#\{\$([\w-]+)\}/g, (_, v) =>
            variables().match(new RegExp(`^\\$${v}:\\s*([^;]+);`, "m"))[1])
         .replace(/var\((--[\w-]+)\)/g, (ref, token) =>
            token === "--inet-focus-ring-width" ? ref : resolve(content.get(token)));

      return resolve(content.get(name));
   };
   // the content rule's properties the calendar block does not declare itself (PR19b's control edge
   // has its own pin)
   const expectedPins = (): string[] => {
      const own = props(calendarBlock());
      return [...props(block(variables(), CONTENT_RULE)).keys()].filter(name => !own.has(name) && !PR19B_CONTENT.has(name));
   };

   it("is gated off on themed pages and in the dark shell, where the calendar follows the shell", () => {
      // every rule in _variables.scss whose selector ends in the dark calendar's class, whatever its
      // gate: PR7's and PR19b's, each gated off on themed pages and in the dark shell
      const selectors = [...variables().matchAll(/^([^\r\n{]*\.dropdown-datepicker\.viz-dark)\s*\{/gm)]
         .map(m => m[1]);
      expect(selectors).toEqual([PR19B_PIN, CAL_RULE]);
      expect([...declarations(block(variables(), PR19B_PIN)).keys()].sort()).toEqual([...PR19B_CONTENT.keys()].sort());
   });

   it("pins every content-rule property the calendar block does not re-declare, and no other", () => {
      const pins = expectedPins();

      // the calendar declares its own muted text and button hovers, never the ring, selected or scroll bar
      expect(pins).toContain("--inet-focus-ring-color");
      expect(pins).toContain("--inet-shell-selected-bg-color");
      expect(pins).toContain("--inet-ui-neutral-color");
      expect(pins).toContain("scrollbar-color");
      expect(pins).not.toContain("--inet-text-muted-color");
      expect([...props(calRule()).keys()].sort()).toEqual([...pins].sort());
   });

   it("pins each to its pre-PR7 value as a literal, since the calendar's own muted token is dark", () => {
      const pinned = props(calRule());

      for(const [base, value] of Object.entries(PRE_PR7_BASES)) {
         expect(resolved(base), base).toBe(value);
      }

      for(const name of expectedPins()) {
         expect(pinned.get(name), name).not.toMatch(/#\{|var\((?!--inet-focus-ring-width\))/);
         expect(pinned.get(name), name).toBe(resolved(name));
      }

      expect(pinned.get("--inet-ui-neutral-color")).toBe("#6A685F");
      expect(pinned.get("--inet-focus-ring")).toBe("0 0 0 var(--inet-focus-ring-width) rgba(217, 122, 26, 0.28)");
      expect(pinned.get("scrollbar-color")).toBe("color-mix(in srgb, #6A685F 55%, transparent) transparent");
   });

   it("is not folded into the content rule, which still leaves the calendar out", () => {
      expect(CONTENT_RULE).toMatch(/:where\(:not\(\.dropdown-datepicker\.viz-dark\)\)$/);
      expect(block(variables(), CONTENT_RULE)).not.toContain(".dropdown-datepicker.viz-dark {");
   });

   it("is in the compiled global.scss with the same declarations", () => {
      const escaped = CAL_RULE.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
      const m = compiledGlobal().match(new RegExp(`(?:^|\\n)${escaped}\\s*\\{([^{}]*)\\}`));

      expect(m, "no compiled calendar rule").not.toBeNull();
      expect(props(m[1])).toEqual(props(calRule()));
   }, 60000);
});

describe("custom-theme class", () => {
   const html = (src: string): string => {
      const m = src.match(/<html\b[^>]*>/);
      expect(m).not.toBeNull();
      return m[0];
   };

   const templates = [
      "web/projects/portal/src/index.html",
      "core/src/main/resources/inetsoft/web/resources/login.html",
      "core/src/main/resources/inetsoft/web/resources/restricted.html",
      "core/src/main/resources/inetsoft/web/resources/signup.html",
      "core/src/main/resources/inetsoft/web/resources/signupDetail.html",
      "core/src/main/resources/inetsoft/web/resources/error/error-template.html",
   ];

   for(const path of templates) {
      it(`is set from the customTheme model attribute on ${path}`, () => {
         const tag = html(readRepo(path));
         const appends = tag.match(/\b(?:data-th-|th:)classappend="[^"]*"/g) ?? [];

         expect(appends.length).toBe(1);
         expect(appends[0]).toContain("${customTheme} == true ? 'custom-theme'");
      });
   }

   for(const path of templates.slice(0, 2)) {
      it(`shares one classappend with shell-dark on ${path}`, () => {
         const tag = html(readRepo(path));

         expect(tag).toMatch(/classappend="[^"]*\$\{shellDark\} \? 'shell-dark[^"]*custom-theme[^"]*"/);
      });
   }
});

describe("danger button state label", () => {
   const SHELL_RULE = ":where(:root:not(.custom-theme)) .btn.btn-danger#{$outside-content}";
   const override = () => read("scss/_bootstrap-override.scss");
   const shellRule = () => block(override(), SHELL_RULE);
   const baseRule = () => block(override(), ".btn.btn-danger");
   // the state selector list that opens a rule's body
   const states = (css: string) => css.match(/^\s*(&:hover:not[\s\S]*?)\s*\{/m)[1];

   it("a hovered or focused danger button has a white label on the darker danger fill", () => {
      const css = shellRule();

      expect(css).toMatch(/&:hover:not\(:disabled\)/);
      expect(css).toMatch(/&\.focus, &:focus-visible/);
      expect(css).toMatch(/color:\s*#FFFFFF;/);
      expect(css).toMatch(/background-color:\s*var\(--inet-danger-hover-bg-color\);/);
      expect(css).toMatch(/border:\s*1px solid var\(--inet-danger-hover-bg-color\);/);
      expect(variables()).toMatch(/--inet-danger-hover-bg-color:\s*#B03A3A/i);
   });

   it("keeps the hover fill in the shell-only token set, not the runtime tokens", () => {
      const state = declarations(block(variables(), "@mixin inet-shell-state-tokens"));

      expect(state.get("--inet-danger-hover-bg-color")).toBe("#B03A3A");
      expect(runtimeTokens().has("--inet-danger-hover-bg-color")).toBe(false);
   });

   it("is gated off custom-themed pages and leaves dashboard content to the base rule", () => {
      expect(SHELL_RULE).toMatch(/^:where\(:root:not\(\.custom-theme\)\) /);
      expect(shellRule()).toBeTruthy();
      expect(variables()).toContain("$outside-content: \":where(:not(:is(#{$dashboard-content}");
   });

   it("comes after the base rule with the same state selectors, to win on equal specificity", () => {
      const src = override();

      expect(src.indexOf(shellRule())).toBeGreaterThan(src.indexOf(baseRule()));
      expect(states(shellRule())).toBe(states(baseRule()));
   });

   it("keeps the base rule's content look and moves its focus branch to :focus-visible", () => {
      const css = baseRule();

      expect(css).toMatch(/&\.focus, &:focus-visible/);
      expect(css).not.toMatch(/&:focus(?!-visible)/);
      expect(css).toMatch(
         /color:\s*var\(--inet-danger-color-dark\);\s*background-color:\s*var\(--inet-danger-color\);/);
   });
});

describe("solid, keyboard-only focus ring", () => {
   const stateTokens = () => declarations(block(variables(), "@mixin inet-shell-state-tokens"));
   const buttonFocusBlock = () => {
      const m = read("scss/_bootstrap-override.scss").match(
         /^\.btn-secondary, \.btn-default, \.btn-primary\s*\{[\s\S]*?^\}/m);

      expect(m).not.toBeNull();
      return m[0];
   };
   const FILLED_RING = "0 0 0 2px var(--inet-focus-ring-gap-color), " +
      "0 0 0 4px var(--inet-focus-ring-color)";

   it("is a solid orange in the light shell, and the content value stays at .28", () => {
      expect(stateTokens().get("--inet-focus-ring-color")).toBe("#B4610F");
      expect(runtimeTokens().get("--inet-focus-ring-color")).toBe("rgba(217, 122, 26, 0.28)");
      expect(declarations(block(variables(), CONTENT_RULE)).get("--inet-focus-ring-color"))
         .toBe("rgba(217, 122, 26, 0.28)");
   });

   it("is the dark shell's link orange in the dark shell", () => {
      const dark = declarations(block(read("scss/_shell-dark.scss"), ":root.shell-dark"));

      expect(dark.get("--inet-focus-ring-color")).toBe("#{$dark-link}");
   });

   it("draws on :focus-visible, not :focus", () => {
      const css = buttonFocusBlock();

      expect(css).toMatch(/&:focus-visible\s*\{/);
      expect(css).not.toMatch(/&:focus(?!-visible)/);
   });

   it("is not drawn by the press rule", () => {
      const press = read("scss/_bootstrap-override.scss").match(
         /^\.btn\.btn-primary, \.btn\.btn-secondary, \.btn\.btn-default, \.btn-light, \.btn\.btn-light,\s*\.btn\.btn-danger\s*\{[\s\S]*?^\}/m);

      expect(press).not.toBeNull();
      expect(press[0]).toMatch(/filter:\s*brightness\(0\.9\)/);
      expect(press[0]).not.toMatch(/box-shadow/);
   });

   it("leaves a 2px surface gap inside a filled button, outside dashboard content only", () => {
      const css = read("scss/_bootstrap-override.scss");

      expect(css).toMatch(
         /\.btn\.btn-primary#\{\$outside-content\}, \.btn\.btn-danger#\{\$outside-content\} \{\s*&:focus-visible\s*\{\s*box-shadow:\s*0 0 0 2px/);
      expect(css.replace(/\s+/g, " ")).toContain(FILLED_RING);
   });

   it("fills a modern primary button with the ring colour on keyboard focus, outside content, themed pages and the dark shell", () => {
      const css = read("scss/_bootstrap-override.scss").replace(/\s+/g, " ");
      const rule = css.match(
         /:where\(:root:not\(\.custom-theme\):not\(\.shell-dark\)\) \.viz-shell \.btn\.btn-primary#\{\$outside-content\} \{([^}]*\{[^}]*\}|[^}]*)\}/);

      expect(rule).not.toBeNull();
      expect(rule[0]).toContain("&:focus-visible, &:focus-visible:hover:not(:disabled)");
      expect(rule[0]).toContain("background-color: var(--inet-focus-ring-color)");
      expect(rule[0]).toContain("border-color: var(--inet-focus-ring-color)");
      // the label is the default surface, never the gap token, which a beige container re-declares as beige
      expect(rule[0]).toContain("color: var(--inet-shell-surface-default)");
      expect(rule[0]).not.toContain("color: var(--inet-focus-ring-gap-color)");
      expect(rule[0]).toContain("box-shadow: none");
   });

   it("defaults the gap colour to the shell surface for every page", () => {
      expect(runtimeTokens().get("--inet-focus-ring-gap-color"))
         .toBe("var(--inet-shell-surface-default)");
      expect(stateTokens().has("--inet-focus-ring-gap-color")).toBe(false);
   });
});

describe("stronger selected fill and darker shell muted text", () => {
   const stateTokens = () => declarations(block(variables(), "@mixin inet-shell-state-tokens"));
   const sassVar = (src: string, name: string) =>
      src.match(new RegExp(`^\\$${name}:\\s*([^;]+);`, "m"))?.[1];

   it("fills a selected row in the shell with #DFD9CC, a Sass variable of its own", () => {
      expect(sassVar(variables(), "shell-selected-bg-strong")).toBe("#DFD9CC");
      expect(stateTokens().get("--inet-shell-selected-bg-color"))
         .toBe("#{$shell-selected-bg-strong}");
   });

   it("keeps $shell-selected-bg at #E7E2D8, so build-time aliases do not move", () => {
      expect(sassVar(variables(), "shell-selected-bg")).toBe("#E7E2D8");
   });

   it("darkens the shell's muted text to #5F5E56 (light only), and $shell-text-muted stays #6A685F", () => {
      expect(stateTokens().get("--inet-text-muted-color")).toBe("#5F5E56");
      expect(sassVar(variables(), "shell-text-muted")).toBe("#6A685F");
   });

   it("keeps the dark shell's muted text unchanged", () => {
      expect(sassVar(read("scss/_shell-dark.scss"), "dark-text-muted")).toBe("#ADA8B4");
   });

   it("fills a selected row in the dark shell with #4A4750", () => {
      expect(sassVar(read("scss/_shell-dark.scss"), "dark-selected-bg")).toBe("#4A4750");
   });

   it("leaves dashboard content on the old selected fill and muted chain", () => {
      const declared = declarations(block(variables(), CONTENT_RULE));

      expect(declared.get("--inet-shell-selected-bg-color")).toBe("#{$shell-selected-bg}");
      expect(declared.get("--inet-text-muted-color")).toBe("#{$shell-text-muted}");

      for(const name of ["--inet-shell-text-muted", "--inet-table-heading-text-color",
         "--inet-ui-neutral-color", "--inet-button-default-text-color"])
      {
         expect(declared.has(name), name).toBe(true);
      }
   });
});

describe("one hover grey per surface (D7)", () => {
   const dark = () => read("scss/_shell-dark.scss");
   const sassVar = (src: string, name: string) =>
      src.match(new RegExp(`^\\$${name}:\\s*([^;]+);`, "m"))?.[1];
   // a Sass map written one `key: value,` per line, as key -> value
   const sassMap = (src: string, name: string): Map<string, string> => {
      const m = src.match(new RegExp(`^\\$${name}:\\s*\\(([\\s\\S]*?)^\\);`, "m"));
      expect(m, `no $${name} map`).not.toBeNull();
      return new Map([...m[1].matchAll(/^\s*([\w-]+|"[^"]+"):\s*(.+?),?\s*$/gm)]
         .map(e => [e[1].replace(/^"|"$/g, ""), e[2]]));
   };
   const darkRootTokens = () => new Map([...rootTokens(), ...declarations(block(dark(), ":root.shell-dark"))]);
   const lightMixin = () => block(variables(), "@mixin inet-surface-hover-tokens($hover)");
   const darkMixin = () => block(dark(), "@mixin inet-dark-surface-hover-tokens($hover)");
   const HOVER = "--inet-shell-surface-hover";
   const LIGHT_HOVER = { default: "#E9E5DD", canvas: "#E9E5DD", subtle: "#E8E4DB" };
   const DARK_HOVER = { default: "#36343A", canvas: "#2C2A30", subtle: "#3E3B42" };
   // the D7 container table: selector -> the token that paints it, and its surface, in each shell
   const CONTAINERS: [string, string, keyof typeof LIGHT_HOVER, string, keyof typeof DARK_HOVER][] = [
      [".repository-tree-pane, .tab-body .data-tree-pane",
         "--inet-portal-side-panel-bg-color", "subtle", "--inet-portal-side-panel-bg-color", "subtle"],
      [".portal-task-list-items .data-tree-pane",
         "--inet-shell-surface-subtle", "subtle", "--inet-shell-surface-subtle", "subtle"],
      [".data-model-left-top-pane",
         "--inet-portal-side-panel-bg-color", "subtle", "--inet-portal-side-panel-bg-color", "subtle"],
      ["logical-model-property-pane .data-model-left-top-pane",
         "--inet-shell-surface-subtle", "subtle", "--inet-shell-surface-subtle", "subtle"],
      [".viewer-toolbar",
         "--inet-vs-toolbar-bg-color", "subtle", "--inet-vs-toolbar-bg-color", "subtle"],
      [".data-model-header-pane, .physical-graph-toolbar, .ws-composite-table-breadcrumb-container, " +
         ".slide-out-toggle-container, .chart-style-container",
         "--inet-toolbar-bg-color", "subtle", "--inet-toolbar-bg-color", "subtle"],
      [".ws-table-bar",
         "--inet-toolbar-bg-color", "subtle", "--inet-shell-surface-default", "default"],
      [".composer-bottom-tabs",
         "--inet-nav-tabs-bg-color", "subtle", "--inet-nav-tabs-bg-color", "subtle"],
      [".binding-editor .left-container:not(.modal *), .object-wizard-pane .left-container:not(.modal *)",
         "--inet-composer-side-panel-bg-color", "subtle", "--inet-composer-side-panel-bg-color", "subtle"],
   ];

   // a selector list split at its top-level commas, not those inside :is() or :where()
   const selectors = (list: string): string[] => {
      const result = [""];
      let depth = 0;

      for(const c of list) {
         depth += c === "(" ? 1 : c === ")" ? -1 : 0;

         if(c === "," && depth === 0) {
            result.push("");
         }
         else {
            result[result.length - 1] += c;
         }
      }

      return result.map(s => s.trim());
   };

   // the compiled stylesheet's top-level rules, as [selector list, declarations]
   let compiled: [string[], Map<string, string>][];

   beforeAll(() => {
      const css = compiledGlobal();

      compiled =[...css.matchAll(/(?:^|\n)([^{}\n@][^{}]*?)\s*\{([^{}]*)\}/g)]
         .map(r => [selectors(r[1]), declarations(r[2])]);
   }, 60000);

   // the compiled rules with a selector that starts with `prefix` and is followed by $outside-content
   const rulesFor = (prefix: string) =>
      compiled.filter(([sels]) => sels.some(s => s.startsWith(`${prefix}:where(:not(:is(.vs-pane`)));

   it("keeps $shell-surface-hover at #ECE9E2, so the build-time aliases do not move", () => {
      expect(sassVar(variables(), "shell-surface-hover")).toBe("#ECE9E2");
      expect(runtimeTokens().get(HOVER)).toBe("#{$shell-surface-hover}");
   });

   it("sets the light shell's hover to #E9E5DD on white and canvas, and #E8E4DB on beige", () => {
      expect(sassVar(variables(), "shell-hover-default")).toBe(LIGHT_HOVER.default);
      expect(sassVar(variables(), "shell-hover-subtle")).toBe(LIGHT_HOVER.subtle);
      expect(declarations(block(variables(), "@mixin inet-shell-state-tokens")).get(HOVER))
         .toBe("#{$shell-hover-default}");
      expect([...sassMap(variables(), "shell-surface-hovers")]).toEqual([
         ["canvas", "$shell-hover-default"],
         ["default", "$shell-hover-default"],
         ["subtle", "$shell-hover-subtle"],
      ]);
   });

   it("sets the dark shell's hover to #36343A on the default surface, #2C2A30 on canvas, #3E3B42 on subtle", () => {
      expect(sassVar(dark(), "dark-surface-hover")).toBe(DARK_HOVER.default);
      expect(sassVar(dark(), "dark-surface-hover-canvas")).toBe(DARK_HOVER.canvas);
      expect(sassVar(dark(), "dark-surface-hover-subtle")).toBe(DARK_HOVER.subtle);
      expect(declarations(block(dark(), ":root.shell-dark")).get(HOVER)).toBe("#{$dark-surface-hover}");
      expect([...sassMap(dark(), "dark-surface-hovers")]).toEqual([
         ["canvas", "$dark-surface-hover-canvas"],
         ["default", "$dark-surface-hover"],
         ["subtle", "$dark-surface-hover-subtle"],
      ]);
   });

   it("leaves dashboard content on #ECE9E2 in the light shell", () => {
      expect(declarations(block(variables(), CONTENT_RULE)).get(HOVER)).toBe("#{$shell-surface-hover}");
   });

   it("re-declares, in the surface mixin, every :root token in the hover chain with its :root expression", () => {
      const tokens = rootTokens();
      const chain = chainOf(tokens, [HOVER]);
      const declared = declarations(lightMixin());

      expect([...declared.keys()].sort()).toEqual([...chain].sort());
      expect(declared.get(HOVER)).toBe("#{$hover}");

      for(const name of chain) {
         if(name !== HOVER) {
            expect(declared.get(name), name).toBe(tokens.get(name));
         }
      }
   });

   it("adds the dark shell's own hover readers in the dark surface mixin", () => {
      const tokens = darkRootTokens();
      const lightChain = chainOf(rootTokens(), [HOVER]);
      const extras = [...chainOf(tokens, [HOVER])].filter(name => !lightChain.has(name));
      const css = darkMixin();

      expect(css).toMatch(/@include inet-surface-hover-tokens\(\$hover\);/);
      expect(extras.length).toBeGreaterThan(0);
      expect([...declarations(css).keys()].sort()).toEqual([...extras].sort());

      for(const name of extras) {
         expect(declarations(css).get(name), name).toBe(tokens.get(name));
      }
   });

   it("lists the container table in $surface-hover-containers", () => {
      const map = sassMap(variables(), "surface-hover-containers");

      expect([...map]).toEqual(CONTAINERS.map(([sel, light, lightLevel, darkToken, darkLevel]) =>
         [sel, `(light: "${light}" ${lightLevel}, dark: "${darkToken}" ${darkLevel})`]));
   });

   it("(#84664) the .viewer-toolbar row holds outside the Portal viewers (and, #84834, /viewer and the Composer); there it is the cool tint, hovered by a chip", () => {
      const portal = ":where(:root:not(.custom-theme)) body.viz-shell :is(.report-tab-body, .dashboard-tab-container) .viewer-toolbar";
      const row = CONTAINERS.find(c => c[0] === ".viewer-toolbar");
      const mapped = compiled.filter(([sels]) => sels.length === 1 && sels[0] === portal);

      // the row is unchanged: the Composer preview, the embedded viewer and /viewer keep the subtle surface
      expect(row[1]).toBe("--inet-vs-toolbar-bg-color");
      // the Portal viewers' toolbar re-maps its surface token to --inet-shell-surface-toolbar (#F9FAFC, dark
      // #252428), a surface of its own, and hovers its buttons with the translucent chip
      // (--inet-collapse-handle-hover-bg-color), not the one-grey-per-surface hover
      expect(mapped.some(([, d]) => d.get("--inet-vs-toolbar-bg-color") === "var(--inet-shell-surface-toolbar)")).toBe(true);
   });

   for(const [sel, light, lightLevel, darkToken, darkLevel] of CONTAINERS) {
      describe(sel, () => {
         const sels = sel.split(", ");

         it(`hovers with ${LIGHT_HOVER[lightLevel]} in the light shell, off custom-themed pages`, () => {
            for(const s of sels) {
               const rules = rulesFor(`:where(:root:not(.custom-theme)) ${s}`);

               expect(rules.length, s).toBe(1);
               expect(rules[0][1].get(HOVER), s).toBe(LIGHT_HOVER[lightLevel]);
               expect(rules[0][1].get("--inet-ui-neutral-hover-bg-color"), s).toBe(`var(${HOVER})`);
               expect(rules[0][1].has("--inet-focus-ring-gap-color"), s).toBe(false);
            }
         });

         it(`sets the ring gap to var(${light}) on every page`, () => {
            for(const s of sels) {
               const rules = rulesFor(s);

               expect(rules.length, s).toBe(1);
               expect([...rules[0][1]], s).toEqual([["--inet-focus-ring-gap-color", `var(${light})`]]);
            }
         });

         it(`hovers with ${DARK_HOVER[darkLevel]} in the dark shell, with the gap on var(${darkToken})`, () => {
            for(const s of sels) {
               const rules = rulesFor(`:root.shell-dark ${s}`);

               expect(rules.length, s).toBe(1);
               expect(rules[0][1].get(HOVER), s).toBe(DARK_HOVER[darkLevel]);
               expect(rules[0][1].get("--inet-hover-bg-color"), s).toBe(`var(${HOVER})`);
               expect(rules[0][1].get("--inet-focus-ring-gap-color"), s).toBe(`var(${darkToken})`);
            }
         });
      });
   }

   it("declares the hover nowhere else outside :root and dashboard content", () => {
      const hoverRules = compiled.filter(([, d]) => d.has(HOVER));
      const containerRules = CONTAINERS.length * 2;
      // :root, the shell-state root, the dark root, the light and dark content rules, and the
      // dark-marked calendar's light-shell pins
      // (#84646) plus the white left panels' default-hover rules, which have their own describe below
      const panelRules = hoverRules.filter(([sels]) => sels.length === 1 && /body\.viz-shell /.test(sels[0]));
      const others = hoverRules.filter(r => !panelRules.includes(r)
         && !r[0].some(s => /:where\(:not\(:is\(\.vs-pane/.test(s)));

      // four containers, light and dark, and (#84908) the same four again under the cool gate
      expect(panelRules).toHaveLength(12);
      // the container table, in the warm loop, the dark loop and (#84908) the cool loop
      expect(hoverRules.length - others.length - panelRules.length).toBe(containerRules + CONTAINERS.length);
      expect(others.map(([sels]) => sels[0])).toEqual([
         ":root",
         ":root:where(:not(.custom-theme))",
         // (#84908) the cool gate, and its content pin in the chain form and the literal form
         ":root:where(:has(> body.viz-shell):not(.custom-theme):not(.shell-dark))",
         ":where(:root:where(:has(> body.viz-shell)):not(.custom-theme):not(.shell-dark)) :where(.vs-pane, .viewer-root, .wizard-preview-container .assembly-container, .object-view .vs-object-container, .vs-combo-box__list, .dropdown-datepicker, .hidden__annotation-tooltip, .vs-annotation__tooltip):where(:not(.dropdown-datepicker.viz-dark):not(.vs-combo-box__list.viz-dark))",
         ":where(:root:where(:has(> body.viz-shell)):not(.custom-theme):not(.shell-dark)) :where(table-style-preview-pane .table-container, .vs-wizard-pane :where(.wizard-object-container:not(.viz-dark)) > .object-border > *, .dropdown-datepicker.viz-dark, .vs-combo-box__list.viz-dark)",
         // chrome nested in dashboard content takes the cool values back (the viewer Format panel, the mini toolbar)
         ":where(:root:where(:has(> body.viz-shell)):not(.custom-theme):not(.shell-dark)) :where(.viewer-format-pane, .mini-toolbar)",
         ":where(:root:not(.custom-theme)) :where(.vs-pane, .viewer-root, .wizard-preview-container .assembly-container, .object-view .vs-object-container, .vs-combo-box__list, .dropdown-datepicker, .hidden__annotation-tooltip, .vs-annotation__tooltip):where(:not(.dropdown-datepicker.viz-dark))",
         ":where(:root:not(.custom-theme):not(.shell-dark)) .dropdown-datepicker.viz-dark",
         ":root.shell-dark",
         ":root.shell-dark :is(.vs-pane, .viewer-root, .wizard-preview-container .assembly-container, .object-view .vs-object-container, .hidden__annotation-tooltip, .vs-annotation__tooltip, .vs-combo-box__list:not(.viz-dark), .dropdown-datepicker:not(.viz-dark), table-style-preview-pane .table-container, .vs-wizard-pane :where(.wizard-object-container:not(.viz-dark)) > .object-border > *)",
      ]);
   });
});

describe("static pages (Task 6)", () => {
   const CSS = "core/src/main/resources/inetsoft/web/resources/css/";
   const layout = () => readRepo(CSS + "layout.css");
   const login = () => readRepo(CSS + "login.css");

   it("layout.css light root takes the PR7 light values, ungated", () => {
      const light = declarations(block(layout(), ":root"));

      expect(light.get("--inet-focus-ring-color")).toBe("#B4610F");
      expect(light.get("--inet-hover-primary-bg-color")).toBe("#E9E5DD");
      expect(light.get("--inet-ui-neutral-hover-bg-color")).toBe("#E9E5DD");
      expect(light.get("--inet-shell-selected-bg-color")).toBe("#DFD9CC");
      expect(light.get("--inet-text-muted-color")).toBe("#5F5E56");
   });

   it("layout.css dark root takes the PR7 dark values and keeps muted", () => {
      const dark = declarations(block(layout(), ":root.shell-dark"));

      expect(dark.get("--inet-focus-ring-color")).toBe("#F0A75A");
      expect(dark.get("--inet-hover-primary-bg-color")).toBe("#36343A");
      expect(dark.get("--inet-ui-neutral-hover-bg-color")).toBe("#36343A");
      expect(dark.get("--inet-shell-selected-bg-color")).toBe("#4A4750");
      expect(dark.get("--inet-text-muted-color")).toBe("#ADA8B4");
   });

   it("layout.css carries no translucent ring and the tile ring reads the token", () => {
      expect(layout()).not.toMatch(/--inet-focus-ring-color:\s*rgba/);
      expect(layout()).toMatch(
         /\.module-link:focus-visible \.module-tile\s*\{\s*box-shadow: 0 0 0 var\(--inet-focus-ring-width, 1px\) var\(--inet-focus-ring-color\)/);
   });

   it("login.css applies the new values only under :root:not(.custom-theme)", () => {
      const gated = declarations(block(login(), ":root:not(.custom-theme)"));

      expect(gated.get("--ln-focus")).toBe("var(--inet-focus-ring-color, #B4610F)");
      expect(gated.get("--ln-hover")).toBe("var(--inet-ui-neutral-hover-bg-color, #E9E5DD)");
      expect(gated.get("--ln-text-muted")).toBe("var(--inet-text-muted-color, #5F5E56)");
   });

   it("login.css themed-page fallbacks keep .28, #ECE9E2 and #6A685F", () => {
      const base = declarations(block(login(), ":root"));

      expect(base.get("--ln-focus")).toBe("var(--inet-focus-ring-color, rgba(217, 122, 26, 0.28))");
      expect(base.get("--ln-hover")).toBe("var(--inet-ui-neutral-hover-bg-color, #ECE9E2)");
      expect(base.get("--ln-text-muted")).toBe("var(--inet-text-muted-color, #6A685F)");
   });

   it("13a/13b/13f/13g (#84645): the login top bar is the modern band, light and dark, off on themed pages", () => {
      const BAR = ":root:not(.custom-theme) .bg-navbar-top";
      const rules = rulesOf(login()).filter(r => r.selectors.join(", ") === BAR);

      expect(rules.length).toBe(1);
      expect(valueOf(rules[0].body, "background")).toBe("var(--inet-shell-surface-default, #FFFFFF)");
      expect(valueOf(rules[0].body, "color")).toBe("var(--inet-shell-text-default, #35342F)");
      expect(valueOf(rules[0].body, "border-bottom")).toBe("0");
      expect(valueOf(rules[0].body, "box-shadow"))
         .toBe("inset 0 -1px 0 0 var(--inet-shell-border-default, #D9D5CC)");
      // over the base bar and the dark bar's border, whatever the order
      for(const other of [".bg-navbar-top", ":where(.shell-dark) .bg-navbar-top"]) {
         expect(rulesOf(login()).some(r => r.selectors.includes(other)), other).toBe(true);
         expect(compareSpecificity(specificity(BAR), specificity(other)), other).toBeGreaterThan(0);
      }

      // the bar's only text (no custom logo) is the hidden span in the brand link, which inherits
      const fragment = readRepo("core/src/main/resources/inetsoft/web/resources/fragments.html");
      const link = rulesOf(login()).find(r => r.selectors.includes(".auth-brand-link"));

      expect(fragment).toMatch(/<i class="inetsoft-logo[^"]*auth-brand-icon"[^>]*><\/i>\s*<span class="visually-hidden">StyleBI<\/span>/);
      expect(valueOf(link.body, "color")).toBe("inherit");
   });
});

// a selector list split on its top-level commas (not those inside :where(), :is() and the like)
const selectorList = (list: string): string[] => {
   const result = [""];
   let depth = 0;

   for(const c of list) {
      depth += c === "(" ? 1 : c === ")" ? -1 : 0;

      if(c === "," && depth === 0) {
         result.push("");
      }
      else {
         result[result.length - 1] += c;
      }
   }

   return result.map(s => s.replace(/\s+/g, " ").trim());
};

// every plain rule in a stylesheet (comments removed), at any nesting depth, as its selector list and
// its declarations; a rule inside an at-rule is found the same as a top-level one
const rulesOf = (css: string): { selectors: string[], body: string }[] =>
   [...css.replace(/\/\*[\s\S]*?\*\//g, "").matchAll(/([^{}]+)\{([^{}]*)\}/g)].map(m => ({
      selectors: selectorList(m[1]),
      body: m[2],
   }));

// a declaration's value in a rule body
const valueOf = (body: string, property: string): string | undefined =>
   body.match(new RegExp(`(?:^|[;{\\s])${property}\\s*:\\s*([^;]*?)\\s*(?:;|$)`))?.[1]
      ?.replace(/\s+/g, " ");

// a selector's specificity as [ids, classes/attributes/pseudo-classes, elements]; :where() counts zero,
// and :has()/:is()/:not() count their argument (their only use here is a single-selector argument)
const specificity = (selector: string): number[] => {
   let s = selector;

   for(let i = s.indexOf(":where("); i >= 0; i = s.indexOf(":where(")) {
      let depth = 0;
      let j = i + ":where".length;

      for(; j < s.length; j++) {
         depth += s[j] === "(" ? 1 : s[j] === ")" ? -1 : 0;

         if(depth === 0) {
            break;
         }
      }

      s = s.slice(0, i) + s.slice(j + 1);
   }

   s = s.replace(/:(has|is|not)\(/g, " (");

   return [
      (s.match(/#[\w-]+/g) ?? []).length,
      (s.match(/\.[\w-]+|\[[^\]]*\]|:(?!:)[\w-]+/g) ?? []).length,
      (s.replace(/#[\w-]+|\.[\w-]+|\[[^\]]*\]|::?[\w-]+/g, " ").match(/(?:^|[\s>+~(])[a-z][\w-]*/gi) ?? [])
         .length,
   ];
};
const compareSpecificity = (a: number[], b: number[]) => a[0] - b[0] || a[1] - b[1] || a[2] - b[2];

// A token's value on body in the modern shell (Bug #84645), light or dark, from the compiled CSS: the
// :root layers, the shell-state root, the dark root, then the modern body blocks, later layers winning;
// var() is resolved in the merged set (fallbacks taken when the token is unset).
const bandTokens = new Map<boolean, Map<string, string>>();
const bandToken = (name: string, dark: boolean): string => {
   if(!bandTokens.has(dark)) {
      const layers = [":root", ":root:where(:not(.custom-theme))",
         ...(dark ? [":root.shell-dark"] : []),
         ":where(:root:not(.custom-theme)) body.viz-shell",
         ...(dark ? [":where(:root:not(.custom-theme)).shell-dark body.viz-shell"] : [])];
      const merged = new Map<string, string>();
      const rules = rulesOf(compiledGlobal());

      for(const layer of layers) {
         // the first :root follows the @charset statement in the same text run
         rules.filter(r => r.selectors.length === 1 && r.selectors[0].replace(/^.*;\s*/, "") === layer)
            .forEach(r => declarations(r.body).forEach((v, k) => merged.set(k, v)));
      }

      bandTokens.set(dark, merged);
   }

   const tokens = bandTokens.get(dark);
   const resolve = (value: string, depth: number): string => {
      expect(depth, `var() chain of ${name}`).toBeLessThan(20);
      const m = value.match(/^var\((--[\w-]+)(?:,\s*(.*))?\)$/);

      if(!m) {
         return value;
      }

      return tokens.has(m[1]) ? resolve(tokens.get(m[1]), depth + 1) : resolve(m[2], depth + 1);
   };

   expect(tokens.has(name), `${name} on body`).toBe(true);
   return resolve(tokens.get(name), 0);
};

describe("navbar ring: inset and tile-sized; the light shell's in the navbar text colour", () => {
   const LINK_RULE = ".portal-navbar .portal-nav-item > .nav-link:focus-visible";
   const TILE_RULE = ".portal-navbar .portal-nav-item:has(> .nav-link:focus-visible)";
   const LIGHT_GATE = ":where(:root:not(.custom-theme):not(.shell-dark))";
   const MODERN_GATE = ":where(:root:not(.custom-theme)) body.viz-shell";
   const FALLBACK_RULE = `${LIGHT_GATE} ${LINK_RULE}`;
   const compiledRule = (selector: string) => {
      const found = rulesOf(compiledGlobal())
         .filter(r => r.selectors.length === 1 && r.selectors[0] === selector);

      expect(found.length, `compiled rules for ${selector}`).toBe(1);
      return found[0];
   };

   it("draws the ring inset on the tile, ungated, on keyboard focus only", () => {
      expect(valueOf(compiledRule(TILE_RULE).body, "box-shadow"))
         .toBe("inset 0 0 0 var(--inet-focus-ring-width) var(--inet-focus-ring-color)");
   }, 60000);

   it("takes the link's own ring off, over every other nav-link ring, light and dark", () => {
      const link = compiledRule(LINK_RULE);
      const others = rulesOf(compiledGlobal()).flatMap(r =>
         valueOf(r.body, "box-shadow") == null ? [] :
            r.selectors.filter(s => s !== LINK_RULE && s !== FALLBACK_RULE &&
               /\.nav-link:focus-visible(:where\(.*\))?$/.test(s)));

      // the light fallback for browsers without :has() is the one rule at the suppression's own
      // specificity; it yields by coming first (the next test)
      expect(valueOf(link.body, "box-shadow")).toBe("none");
      // Bootstrap's light rule and the dark shell's rule
      expect(others).toContain(".nav-link:focus-visible");
      expect(others.some(s => s.startsWith(":where(.shell-dark) .nav-link:focus-visible"))).toBe(true);

      for(const other of others) {
         expect(compareSpecificity(specificity(LINK_RULE), specificity(other)), other).toBeGreaterThan(0);
      }
   }, 60000);

   // The @supports selector(:has(*)) block that holds the navbar suppression rule, found from that rule and
   // never as the first such block in the file. The suppression is the compiled rule whose selector is
   // exactly LINK_RULE (not preceded by a gate). Its nearest enclosing at-rule must be the :has() @supports.
   // Positions are in `css`, whitespace collapsed: `start` is the block's "{", `end` its "}".
   const supportsHoldingSuppression = (css: string) => {
      const escaped = LINK_RULE.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
      const hits = [...css.matchAll(new RegExp(`(?<=[{}] |^)${escaped} \\{`, "g"))];

      expect(hits.length, "navbar suppression rules in the compiled CSS").toBe(1);

      const at = hits[0].index;
      let depth = 0;
      let start = -1;

      // walk back to the unmatched "{" that opens the block holding the suppression
      for(let i = at - 1; i >= 0; i--) {
         if(css[i] === "}") {
            depth++;
         }
         else if(css[i] === "{") {
            if(depth === 0) {
               start = i;
               break;
            }

            depth--;
         }
      }

      expect(start, "the suppression rule is inside a block").toBeGreaterThanOrEqual(0);

      const before = Math.max(css.lastIndexOf("{", start - 1), css.lastIndexOf("}", start - 1),
                              css.lastIndexOf(";", start - 1));
      expect(css.slice(before + 1, start).trim(), "at-rule enclosing the suppression rule")
         .toBe("@supports selector(:has(*))");

      depth = 0;
      let end = -1;

      for(let i = start; i < css.length; i++) {
         if(css[i] === "{") {
            depth++;
         }
         else if(css[i] === "}" && --depth === 0) {
            end = i;
            break;
         }
      }

      expect(end, "end of the block holding the suppression rule").toBeGreaterThan(at);
      return { start, end, at, body: css.slice(start + 1, end) };
   };

   it("keeps the link's ring where :has() is not supported", () => {
      const supports = supportsHoldingSuppression(compiledGlobal().replace(/\s+/g, " "));

      expect(supports.body).toContain(`${LINK_RULE} {`);
      expect(supports.body).toContain(`${TILE_RULE} {`);
   }, 60000);

   it("draws the light shell's link ring in the navbar text colour where :has() is not supported", () => {
      expect(valueOf(compiledRule(FALLBACK_RULE).body, "box-shadow"))
         .toBe("0 0 0 var(--inet-focus-ring-width) var(--inet-portal-navbar-text-color)");
      // the suppression and this fallback are the only rules on the navbar link itself
      expect(rulesOf(compiledGlobal()).flatMap(r => r.selectors.filter(s => s.endsWith(LINK_RULE))).sort())
         .toEqual([LINK_RULE, FALLBACK_RULE].sort());
   }, 60000);

   it("yields the fallback to the tile ring where :has() is supported, and outranks Bootstrap's ring", () => {
      const css = compiledGlobal().replace(/\s+/g, " ");
      const supports = supportsHoldingSuppression(css);
      const fallbackAt = css.indexOf(`${FALLBACK_RULE} {`);
      const order = compareSpecificity(specificity(FALLBACK_RULE), specificity(LINK_RULE));

      expect(fallbackAt, "fallback rule in the compiled CSS").toBeGreaterThanOrEqual(0);
      expect(css.indexOf(`${FALLBACK_RULE} {`, fallbackAt + 1), "one fallback rule").toBe(-1);
      // outside the @supports block, so it applies where :has() is not supported
      expect(supports.body).not.toContain(FALLBACK_RULE);
      // where :has() is supported the suppression wins: lower specificity, or equal and earlier
      expect(order).toBeLessThanOrEqual(0);

      if(order === 0) {
         // before the block that holds the suppression, so the suppression wins on order
         expect(fallbackAt).toBeLessThan(supports.start);
      }

      // and where it is not, the fallback beats Bootstrap's light ring on the link
      expect(compareSpecificity(specificity(FALLBACK_RULE), specificity(".nav-link:focus-visible")))
         .toBeGreaterThan(0);
   }, 60000);

   it("colours the ring with the navbar text in the light shell only, gated off on themed pages", () => {
      expect(valueOf(compiledRule(`${LIGHT_GATE} ${TILE_RULE}`).body, "--inet-focus-ring-color"))
         .toBe("var(--inet-portal-navbar-text-color)");
      // the third is the modern band's ring (Bug #84645, the next test); the forced-colors outline of the
      // same tile (Bug #84830) is another rule and is left out
      expect(rulesOf(compiledGlobal()).filter(r => valueOf(r.body, "outline") == null &&
                                              r.selectors.some(s => s.endsWith(TILE_RULE)))
         .map(r => r.selectors.join(", ")).sort())
         .toEqual([TILE_RULE, `${LIGHT_GATE} ${TILE_RULE}`, `${MODERN_GATE} ${TILE_RULE}`].sort());
   }, 60000);

   it("5a/5g (#84645): the modern band's tile ring takes the band ring colour over the light re-binding", () => {
      const band = compiledRule(`${MODERN_GATE} ${TILE_RULE}`);

      expect(valueOf(band.body, "--inet-focus-ring-color")).toBe("var(--inet-band-focus-ring-color)");
      expect(valueOf(band.body, "box-shadow"))
         .toBe("inset 0 0 0 2px var(--inet-band-focus-ring-color)");
      expect(compareSpecificity(specificity(`${MODERN_GATE} ${TILE_RULE}`), specificity(`${LIGHT_GATE} ${TILE_RULE}`)))
         .toBeGreaterThan(0);
      // the token the ring reads, on body: #b4610f light, #f0a75a dark
      expect(bandToken("--inet-band-focus-ring-color", false).toLowerCase()).toBe("#b4610f");
      expect(bandToken("--inet-band-focus-ring-color", true).toLowerCase()).toBe("#f0a75a");
   }, 60000);

   it("covers every portal navbar link: each is the direct child of its tile", () => {
      // a comment between a tile and its link does not make the link any less its direct child
      const html = read("app/portal/app.component.html").replace(/<!--[\s\S]*?-->/g, "");
      const links = html.match(/<a\b[^>]*class="nav-link\b/g) ?? [];
      const tileLinks = html.match(
         /<li\b[^>]*class="nav-item portal-nav-item\b[^"]*"[^>]*>\s*<a\b[^>]*class="nav-link\b/g) ?? [];

      expect(links.length).toBeGreaterThan(0);
      expect(tileLinks.length).toBe(links.length);
   });
});

describe("band surface (Bug #84645)", () => {
   const GATE = ":where(:root:not(.custom-theme)) body.viz-shell";
   const DARK_GATE = ":where(:root:not(.custom-theme)).shell-dark body.viz-shell";
   const LIGHT_GATE = ":where(:root:not(.custom-theme):not(.shell-dark)) body.viz-shell";
   const BAND = `${GATE} .composer-btn-toolbar.composer-btn-toolbar:not(.wizard-tool-bar):not(.title-bar)`;
   const COMBO = ":not(.condition-field-combo-toggle.disabled)";
   // the band's rules in the compiled CSS: from the body token block to the open toggle's veil
   const bandRules = () => {
      const css = compiledGlobal();
      const start = css.indexOf(`${GATE} {`);
      const end = css.indexOf("background-color: transparent;", css.indexOf(".dropdown-toggle.dropdown-toggle ::after", start));

      expect(start, "band token block").toBeGreaterThanOrEqual(0);
      expect(end, "band veil rule").toBeGreaterThan(start);
      return rulesOf(css.slice(start, css.indexOf("}", end) + 1));
   };
   // the one compiled rule whose selector list starts with `first`
   const ruleOf = (first: string) => {
      const found = rulesOf(compiledGlobal()).filter(r => r.selectors[0] === first);

      expect(found.length, `compiled rules for ${first}`).toBe(1);
      return found[0];
   };
   const beats = (winner: string, loser: string) =>
      expect(compareSpecificity(specificity(winner), specificity(loser)), `${winner} over ${loser}`)
         .toBeGreaterThan(0);
   // the compiled rule that starts with `first` and sets `prop` (a nested `&, span, i` makes two of them)
   const ruleDeclaring = (first: string, prop: string) => {
      const found = rulesOf(compiledGlobal()).filter(r => r.selectors[0] === first && !!valueOf(r.body, prop));

      expect(found.length, `compiled rules for ${first} setting ${prop}`).toBe(1);
      return found[0];
   };

   it("D1/10: one declaration on body.viz-shell feeds both bands; the shared navbar tokens stay (15a)", () => {
      const tokens = declarations(ruleOf(GATE).body);

      expect(tokens.get("--inet-portal-navbar-bg-color")).toBe("var(--inet-shell-surface-default)");
      expect(tokens.get("--inet-portal-navbar-text-color")).toBe("var(--inet-shell-text-default)");
      expect(tokens.get("--inet-portal-navbar-hover-text-color")).toBe("var(--inet-shell-text-default)");
      expect(tokens.get("--inet-portal-navbar-hover-bg-color")).toBe("var(--inet-shell-surface-hover)");

      for(const part of ["bg-color", "text-color", "hover-text-color", "hover-bg-color"]) {
         expect(tokens.get(`--inet-composer-navbar-${part}`)).toBe(`var(--inet-portal-navbar-${part})`);
      }

      expect([...tokens.keys()].filter(k => k.startsWith("--inet-navbar-"))).toEqual([]);
      expect(runtimeTokens().get("--inet-navbar-bg-color")).toBe("#{$navbar-bg}");
      expect(runtimeTokens().get("--inet-navbar-text-color")).toBe("#{$inet-text-light}");
   }, 60000);

   it("1a/1c/1d/2a/2c/2d/2e/3a/6a, light: surface, rule, label, icon, hover and open fills", () => {
      expect(bandToken("--inet-portal-navbar-bg-color", false)).toBe("#FFFFFF");
      expect(bandToken("--inet-composer-navbar-bg-color", false)).toBe("#FFFFFF");
      expect(bandToken("--inet-shell-border-default", false)).toBe("#D9D5CC");
      expect(bandToken("--inet-composer-navbar-text-color", false)).toBe("#35342F");
      expect(bandToken("--inet-composer-navbar-hover-text-color", false)).toBe("#35342F");
      // N2: the literal muted icon colour, not the shell's darker muted text (#5F5E56)
      expect(bandToken("--inet-icon-color", false)).toBe("#6A685F");
      expect(bandToken("--inet-portal-navbar-hover-bg-color", false)).toBe("#E9E5DD");
      expect(bandToken("--inet-composer-navbar-hover-bg-color", false)).toBe("#E9E5DD");
      // #84664: the Portal navbar's own hover is the cool alpha chip, re-declared on .portal-navbar
      expect(bandToken("--inet-collapse-handle-hover-bg-color", false)).toBe("rgba(0, 0, 0, 0.06)");
      expect(valueOf(ruleOf(`${GATE} .portal-navbar.navbar`).body, "--inet-portal-navbar-hover-bg-color"))
         .toBe("var(--inet-collapse-handle-hover-bg-color)");
      expect(bandToken("--inet-shell-selected-bg-color", false)).toBe("#DFD9CC");
   }, 60000);

   it("1g/1h/1i/2i/2j/3a/6a, dark: surface, rule, label, icon, hover and open fills", () => {
      expect(bandToken("--inet-portal-navbar-bg-color", true)).toBe("#252428");
      expect(bandToken("--inet-composer-navbar-bg-color", true)).toBe("#252428");
      expect(bandToken("--inet-shell-border-default", true)).toBe("#49454F");
      expect(bandToken("--inet-composer-navbar-text-color", true)).toBe("#CAC4D0");
      expect(bandToken("--inet-composer-navbar-hover-text-color", true)).toBe("#CAC4D0");
      expect(bandToken("--inet-icon-color", true)).toBe("#ADA8B4");
      expect(bandToken("--inet-portal-navbar-hover-bg-color", true)).toBe("#36343A");
      // #84664: the Portal navbar's hover chip in the dark shell is the overlay, white at .08
      expect(bandToken("--inet-collapse-handle-hover-bg-color", true)).toBe("rgba(255, 255, 255, 0.08)");
      expect(bandToken("--inet-shell-selected-bg-color", true)).toBe("#4A4750");
   }, 60000);

   it("11/12: every band rule is modern-only and off on themed pages", () => {
      const rules = bandRules();

      expect(rules.length).toBeGreaterThan(10);
      // (#84908) the cool-gate copies of the white panels' hover rules sit in this range; they carry the :has()
      // gate, which is modern-only and off on themed pages too
      const COOL = ":where(:root:where(:has(> body.viz-shell)):not(.custom-theme):not(.shell-dark)) body.viz-shell ";

      rules.flatMap(r => r.selectors).forEach(s => {
         expect(s.startsWith(":where(:root:not(.custom-theme)") || s.startsWith(COOL), s).toBe(true);
         expect(s).toContain("body.viz-shell");
      });
   }, 60000);

   it("1c/2c: one inset rule under both bands, never the excluded bars", () => {
      const rule = ruleOf(`${GATE} .portal-navbar`);

      expect(rule.selectors).toEqual([
         `${GATE} .portal-navbar`,
         `${GATE} .composer-btn-toolbar:not(.wizard-tool-bar):not(.title-bar)`,
      ]);
      // (#84646) the line colour is the cool chrome hairline; dark resolves it to the shell border, as before
      expect(valueOf(rule.body, "box-shadow")).toBe("inset 0 -1px 0 0 var(--inet-shell-border-default)");
   }, 60000);

   it("D5/14: Composer rules repeat .composer-btn-toolbar and skip the wizard toolbar and title bar", () => {
      const composer = bandRules().flatMap(r => r.selectors)
         .filter(s => /\.composer-btn[ .:]/.test(s.slice(GATE.length)) && !s.includes(":is(.wizard-tool-bar"));

      expect(composer.length).toBeGreaterThan(10);
      // the light-only rules (the Layout toggle's open fill) carry the light gate in front of the same band
      const LIGHT_BAND = `${LIGHT_GATE}${BAND.slice(GATE.length)}`;

      composer.forEach(s => expect(s.startsWith(BAND) || s.startsWith(LIGHT_BAND), s).toBe(true));
   }, 60000);

   // Bug #84707: the compact main band. Every rule keeps the band prefix, is keyed on the band's own
   // classes (so the wizard toolbar, title bar and mobile toolbar are never reached), and the muted-icon
   // rule above stays in place for those bars.
   it("84707: compact band geometry, icon colour, Save accent and dividers", () => {
      const CBC = `${BAND}.composer-toolbar-container.composer-band-compact`;
      const LIGHT = `${CBC}:where(:not(:root.shell-dark *))`;
      const DARK = `${CBC}:where(:root.shell-dark *)`;
      const band = ruleOf(CBC);

      expect(valueOf(band.body, "height")).toBe("44px");
      expect(valueOf(band.body, "padding")).toBe("0 12px");
      expect(valueOf(band.body, "flex-wrap")).toBe("nowrap");
      expect(valueOf(band.body, "gap")).toBe("var(--inet-space-2)");

      const button = ruleOf(`${CBC} .composer-btn.btn`);
      expect(valueOf(button.body, "height")).toBe("32px");
      expect(valueOf(button.body, "max-width")).toBe("none");
      expect(valueOf(button.body, "padding")).toBe("0 8px !important");
      expect(valueOf(button.body, "border-radius")).toBe("var(--inet-radius-lg)");
      expect(valueOf(ruleOf(`${CBC} .composer-btn.btn.tb-icon-only`).body, "width")).toBe("32px");
      expect(valueOf(ruleOf(`${CBC} .composer-btn.btn .tb-label`).body, "font-size")).toBe("13px");
      expect(valueOf(ruleOf(`${CBC} .tb-divider`).body, "background-color")).toBe("var(--inet-shell-border-default)");
      expect(valueOf(ruleOf(`${DARK} .tb-divider`).body, "background-color")).toBe("var(--inet-border-strong-color)");

      // C12: enabled icons in the band text colour, over the muted-icon rule kept for the other bars
      const icon = ruleOf(`${CBC} .composer-btn i`);
      expect(valueOf(icon.body, "color")).toBe("var(--inet-composer-navbar-text-color)");
      beats(`${CBC} .composer-btn i`, `${BAND} .composer-btn i`);
      expect(valueOf(ruleOf(`${BAND} .composer-btn i`).body, "color")).toBe("var(--inet-icon-color)");

      // C24/C25: Save
      const save = `.composer-btn.save-button:not(:disabled):not(.disabled)${COMBO}`;
      expect(valueOf(ruleDeclaring(`${LIGHT} ${save}`, "background-color").body, "background-color"))
         .toBe("color-mix(in srgb, var(--inet-primary-color) 35%, var(--inet-shell-surface-default))");
      expect(valueOf(ruleDeclaring(`${LIGHT} ${save}:hover`, "background-color").body, "background-color"))
         .toBe("color-mix(in srgb, var(--inet-primary-color) 50%, var(--inet-shell-surface-default))");
      expect(valueOf(ruleDeclaring(`${LIGHT} ${save}:focus-visible`, "background-color").body, "background-color"))
         .toBe("var(--inet-band-focus-ring-color)");
      expect(valueOf(ruleDeclaring(`${DARK} ${save}`, "background-color").body, "background-color")).toBe("var(--inet-button-primary-bg-color)");
      expect(valueOf(ruleDeclaring(`${DARK} ${save}:focus-visible`, "outline-offset").body, "outline-offset")).toBe("2px");
      // Bug #84848: the folded Save menu toggle shows an open state that differs from closed
      expect(valueOf(ruleDeclaring(`${LIGHT} ${save}[aria-expanded=true]`, "background-color").body, "background-color"))
         .toBe("color-mix(in srgb, var(--inet-primary-color) 75%, var(--inet-shell-surface-default))");
      expect(valueOf(ruleDeclaring(`${DARK} ${save}[aria-expanded=true]`, "background-color").body, "background-color"))
         .toBe("var(--inet-button-primary-hover-bg-color)");
      // C24.a: the 1px edge beats .toolbar-btn's border-width: 0 !important; every Save state keeps the 1px
      // border (transparent when there is no edge) so the button never changes size
      expect(valueOf(ruleDeclaring(`${LIGHT} ${save}`, "border").body, "border")).toBe("1px solid var(--inet-primary-color)");
      expect(valueOf(ruleDeclaring(`${LIGHT} ${save}`, "border-width").body, "border-width")).toBe("1px !important");
      expect(valueOf(ruleDeclaring(`${DARK} ${save}`, "border-width").body, "border-width")).toBe("1px !important");
      expect(valueOf(ruleDeclaring(`${CBC} .composer-btn.save-button:disabled`, "border-width").body, "border-width"))
         .toBe("1px !important");
      // C7.d: the visually hidden name of an icon-only button loses the 84px cap of _layout.scss
      expect(valueOf(ruleOf(`${CBC} .composer-btn.btn > span`).body, "max-width")).toBe("none");
      beats(`${LIGHT} ${save}:hover i`,`${BAND} .composer-btn:hover:not(:disabled):not(.disabled)${COMBO} i`);
      beats(`${LIGHT} ${save}:focus-visible span`,
         `${BAND} .composer-btn:focus-visible:not(:disabled):not(.disabled)${COMBO} span`);
   }, 60000);

   it("14f: the excluded bars get the shipped Composer mapping back", () => {
      const tokens = declarations(ruleOf(`${GATE} :is(.wizard-tool-bar, .title-bar.composer-btn-toolbar)`).body);

      expect(Object.fromEntries(tokens)).toEqual({
         "--inet-composer-navbar-bg-color": "var(--inet-navbar-bg-color)",
         "--inet-composer-navbar-text-color": "var(--inet-navbar-text-color)",
         "--inet-composer-navbar-hover-text-color": "var(--inet-navbar-hover-text-color, var(--inet-navbar-text-color))",
         "--inet-composer-navbar-hover-bg-color": "var(--inet-navbar-hover-bg-color, rgba(255, 255, 255, 0.2))",
      });
      // N3: the excluded bars' leading icons (.viewsheet-icon, .editor-breadcrumb-1) get no band rule
      expect(bandRules().flatMap(r => r.selectors).filter(s => /viewsheet-icon|editor-breadcrumb-1/.test(s)))
         .toEqual([]);
   }, 60000);

   it("1d/1e/3b/4c: Portal icons muted, hovered and selected tiles in the text colour, over the shipped rules", () => {
      const icon = `${GATE} .portal-navbar .portal-nav-item i`;
      const hover = `${GATE} .portal-navbar .portal-nav-item:hover i`;

      expect(valueOf(ruleOf(icon).body, "color")).toBe("var(--inet-icon-color)");
      expect(ruleOf(icon).selectors).toContain(`${GATE} .portal-navbar .home-icon`);
      expect(valueOf(ruleOf(hover).body, "color")).toBe("var(--inet-portal-navbar-text-color)");
      expect(ruleOf(hover).selectors).toContain(`${GATE} .portal-navbar .portal-nav-item.bb-highlight-primary i`);
      beats(icon, ".portal-navbar .portal-nav-item i");
      beats(`${GATE} .portal-navbar .home-icon`, ".portal-navbar .home-icon");
      beats(hover, icon);
      beats(`${GATE} .portal-navbar .portal-nav-item.bb-highlight-primary i`, icon);
   }, 60000);

   it("4b: the light selected underline is the ring orange; dark keeps the shipped brand orange", () => {
      const rule = ruleOf(`${LIGHT_GATE} .portal-navbar .nav-item.bb-highlight-primary`);

      expect(valueOf(rule.body, "border-bottom-color")).toBe("var(--inet-band-focus-ring-color)");
      beats(rule.selectors[0], ".portal-navbar .nav-item.bb-highlight-primary");
      expect(runtimeTokens().get("--inet-navbar-selected-border-color")).toBe("var(--inet-primary-color)");
   }, 60000);

   it("5c/5d/5f: Composer focus is a 2px !important outline in the band ring colour, over the shipped and AI rules", () => {
      const focus = `${BAND} .composer-btn:focus-visible:not(:disabled):not(.disabled)${COMBO}`;
      const rule = ruleOf(focus);

      expect(valueOf(rule.body, "outline")).toBe("2px solid var(--inet-band-focus-ring-color) !important");
      expect(valueOf(rule.body, "outline-offset")).toBe("-2px");
      beats(focus, `.composer-btn-toolbar .composer-btn:focus-visible:not(:disabled):not(.disabled)${COMBO}`);
      beats(focus, "button:focus-visible");
   }, 60000);

   it("2e/2f/7b/7c: Composer labels in the text colour, icons and the leading sheet icon muted", () => {
      const label = `${BAND} .composer-btn span`;
      const icon = `${BAND} .composer-btn i`;

      expect(valueOf(ruleOf(label).body, "color")).toBe("var(--inet-composer-navbar-text-color)");
      expect(valueOf(ruleOf(icon).body, "color")).toBe("var(--inet-icon-color)");
      expect(ruleOf(icon).selectors).toContain(`${BAND} .assets-icon`);
      beats(icon, ".composer-btn-toolbar .composer-btn i");
      beats(`${BAND} .assets-icon`, ".composer-btn-toolbar .assets-icon");
      // D8: the activated-icon cue stays overridden
      beats(icon, ".composer-btn > i.toolbar-icon--activated");
   }, 60000);

   it("3d: Composer hover and focus put label and icon in the text colour", () => {
      const rule = ruleOf(`${BAND} .composer-btn:hover:not(:disabled):not(.disabled)${COMBO} i`);

      expect(valueOf(rule.body, "color")).toBe("var(--inet-composer-navbar-hover-text-color)");
      expect(rule.selectors).toContain(`${BAND} .composer-btn:focus-visible:not(:disabled):not(.disabled)${COMBO} span`);
      beats(rule.selectors[0], `${BAND} .composer-btn i`);
   }, 60000);

   it("8: the AI-assistant glyph is muted (#6A685F / #ADA8B4), in the text colour on hover and focus (#35342F / #CAC4D0)", () => {
      const glyph = `${BAND} .composer-btn.composer-btn.ai-assistant-icon`;
      const hover = `${glyph}:hover:not(:disabled):not(.disabled)${COMBO}`;
      const focus = `${glyph}:focus-visible:not(:disabled):not(.disabled)${COMBO}`;
      const html = read("app/composer/gui/toolbar/composer-toolbar.component.html");

      // the button sits in the band and draws its glyph in its own colour
      expect(html).toMatch(/^<div class="btn-toolbar composer-btn-toolbar composer-toolbar-container"/m);
      expect(html).toMatch(/<button type="button" class="btn-toolbar btn composer-btn ai-assistant-icon"/);
      expect(ruleOf(`${BAND} .composer-btn i`).selectors).toContain(glyph);
      expect(ruleOf(`${BAND} .composer-btn:hover:not(:disabled):not(.disabled)${COMBO} i`).selectors)
         .toEqual(expect.arrayContaining([hover, focus]));
      // the glyph rule beats the shipped hover/focus colour on the button, so the glyph's own hover and
      // focus rules must beat it in turn
      beats(glyph, `.composer-btn-toolbar .composer-btn:hover:not(:disabled):not(.disabled)${COMBO}`);
      beats(hover, glyph);
      beats(focus, glyph);
      expect(bandToken("--inet-icon-color", false)).toBe("#6A685F");
      expect(bandToken("--inet-icon-color", true)).toBe("#ADA8B4");
      expect(bandToken("--inet-composer-navbar-hover-text-color", false)).toBe("#35342F");
      expect(bandToken("--inet-composer-navbar-hover-text-color", true)).toBe("#CAC4D0");
   }, 60000);

   it("6a/6b: the open Composer toggle takes the selected fill without the veil", () => {
      const open = `${BAND} .show > .composer-btn.composer-btn.dropdown-toggle.dropdown-toggle`;

      expect(valueOf(ruleOf(open).body, "background-color"))
         .toBe("var(--inet-band-open-bg-color, var(--inet-shell-selected-bg-color))");
      expect(valueOf(ruleOf(`${open} ::after`).body, "background-color")).toBe("transparent");
      beats(open, ".composer-btn-toolbar .show > .composer-btn.dropdown-toggle");
      beats(`${open} ::after`, ".composer-btn-toolbar .show > .composer-btn.dropdown-toggle ::after");
   }, 60000);

   it("cool hover: the main band and menu rows take the cool chip in the light modern shell only", () => {
      const band = `${LIGHT_GATE} .composer-btn-toolbar.composer-toolbar-container:not(.wizard-tool-bar):not(.title-bar)`;
      const bandBody = ruleOf(band).body;

      expect(valueOf(bandBody, "--inet-composer-navbar-hover-bg-color")).toBe("var(--inet-collapse-handle-hover-bg-color)");
      expect(valueOf(bandBody, "--inet-band-open-bg-color")).toBe("var(--inet-overlay-hover-bg-color)");
      // the body-level band token stays the shell hover (the dark shell, and the toolbars that are not the main band)
      expect(bandToken("--inet-composer-navbar-hover-bg-color", false)).toBe("#E9E5DD");
      expect(bandToken("--inet-composer-navbar-hover-bg-color", true)).not.toMatch(/collapse-handle/);
      // the Layout toggle carries .show on the button itself: light only, so the dark shell keeps its fill
      const layoutOpen = `${LIGHT_GATE} .composer-btn-toolbar.composer-btn-toolbar:not(.wizard-tool-bar):not(.title-bar) .composer-btn.composer-btn.dropdown-toggle.dropdown-toggle.show`;

      expect(valueOf(ruleOf(layoutOpen).body, "background-color")).toBe("var(--inet-band-open-bg-color)");
      // menu rows: the token the rows read is re-declared on the row, light shell, outside dashboard content
      const rows = rulesOf(compiledGlobal()).filter(r => r.selectors[0].startsWith(`${LIGHT_GATE} .dropdown-item:where(`));

      expect(rows.length).toBe(1);
      expect(valueOf(rows[0].body, "--inet-hover-primary-bg-color")).toBe("var(--inet-collapse-handle-hover-bg-color)");
      expect(rows[0].selectors[0]).toContain(".vs-combo-box__list");
      expect(rows[0].selectors[0]).toContain(".viewer-root");
   }, 60000);

   it("6c: an open Portal Create or account dropdown keeps its tile's hover fill", () => {
      const rule = ruleOf(`${GATE}:has(.portal-dropdown .account-user-name) .portal-navbar .portal-nav-item:has(.nav-account-icon-size)`);
      const html = read("app/portal/app.component.html");

      expect(rule.selectors).toContain(`${GATE}:has(.portal-dropdown .database-plus-icon) .portal-navbar .portal-nav-item:has(.creation-icon)`);
      expect(valueOf(rule.body, "background-color")).toBe("var(--inet-portal-navbar-hover-bg-color)");
      // each pane is told apart by content that occurs once in the navbar's template
      expect(html.match(/class="account-user-name\b/g)).toHaveLength(1);
      expect(html.match(/class="database-plus-icon\b/g)).toHaveLength(1);
      expect(html.match(/class="creation-icon\b/g)).toHaveLength(1);
      expect(html.match(/nav-account-icon-size/g)).toHaveLength(1);
   }, 60000);

   it("6d: the Portal Create and account menus are text only in the modern look (Bug #84849)", () => {
      const pane = `${GATE} .portal-dropdown.portal-menu-text-only`;
      const html = read("app/portal/app.component.html");

      expect(valueOf(ruleOf(`${pane} .dropdown-item > i`).body, "display")).toBe("none");
      expect(valueOf(ruleOf(`${pane} .dropdown-item > a`).body, "padding-left")).toBe("0 !important");
      expect(valueOf(ruleOf(`${pane} .account-user-name`).body, "padding-left")).toBe("12px");
      // exactly the two navbar menus carry the marker; the icons stay in the markup for Classic
      expect(html.match(/portal-dropdown portal-menu-text-only\b/g)).toHaveLength(2);
      expect(html.match(/class="database-plus-icon\b/g)).toHaveLength(1);
   }, 60000);

   it("7a/7d: disabled Composer buttons and Portal items at 0.7, over the shipped opacities", () => {
      const composer = `${BAND} .composer-btn:disabled`;
      const portal = `${GATE} .portal-navbar.portal-navbar .nav-item.nav-item.disabled:not(.home)`;

      expect(valueOf(ruleOf(composer).body, "opacity")).toBe("0.7");
      expect(valueOf(ruleOf(portal).body, "opacity")).toBe("0.7");
      beats(composer, ".composer-btn-toolbar .composer-btn:disabled");
      // app.component.scss, with its emulated-encapsulation attributes
      beats(portal, ".portal-navbar[_ngcontent-ng-c0] .nav-item.disabled[_ngcontent-ng-c0]");
      expect(read("app/portal/app.component.scss")).toMatch(/&\.disabled \{\s*opacity: 0\.3;/);
   }, 60000);

   it("9a-9f: the account icon is a tinted circle whose glyph colour holds on hover and selection", () => {
      const account = `${GATE} .portal-navbar .portal-nav-item .nav-account-icon-size.nav-account-icon-size`;
      const rule = ruleOf(account);

      expect(valueOf(rule.body, "background-color")).toBe("var(--inet-account-tint-bg)");
      expect(valueOf(rule.body, "color")).toBe("var(--inet-account-tint-fg)");
      expect(valueOf(rule.body, "border-radius")).toBe("50%");
      expect(valueOf(rule.body, "box-shadow")).toBe("0 0 0 3px var(--inet-account-tint-bg)");
      beats(account, `${GATE} .portal-navbar .portal-nav-item:hover i`);
      beats(account, `${GATE} .portal-navbar .portal-nav-item.bb-highlight-primary i`);
      expect(bandToken("--inet-account-tint-bg", false)).toBe("#FBE6CF");
      expect(bandToken("--inet-account-tint-fg", false).toLowerCase()).toBe("#b4610f");
      expect(bandToken("--inet-account-tint-bg", true)).toBe("rgba(240, 167, 90, 0.2)");
      expect(bandToken("--inet-account-tint-fg", true).toLowerCase()).toBe("#f0a75a");
      expect(ruleOf(DARK_GATE).selectors).toEqual([DARK_GATE]);
   }, 60000);
});

describe("login page filled-button ring gap", () => {
   const login = () => readRepo("core/src/main/resources/inetsoft/web/resources/css/login.css");
   const PRIMARY = [
      "#loginButton.btn-primary",
      ".login-left .btn-primary",
      ".restricted-action-btn--primary",
      "#activeSession .modal-footer .btn-primary",
   ];
   const GAP_RING = "0 0 0 2px var(--ln-focus-gap, var(--ln-card)), 0 0 0 4px var(--ln-focus)";

   it("draws the gap on the filled primary buttons' keyboard focus, ungated", () => {
      const focus = rulesOf(login()).filter(r =>
         r.selectors.join(", ") === PRIMARY.map(s => `${s}:focus-visible`).join(", "));

      expect(focus.length).toBe(1);
      expect(valueOf(focus[0].body, "box-shadow")).toBe(GAP_RING);
   });

   it("gives the gap to no other rule; the default button stays flush", () => {
      const gapRules = rulesOf(login()).filter(r => r.body.includes("var(--ln-focus-gap"));
      const defaultFocus = rulesOf(login()).find(r => r.selectors.includes(".btn-default:focus-visible"));

      expect(gapRules.map(r => r.selectors[0])).toEqual(["#loginButton.btn-primary:focus-visible"]);
      expect(valueOf(defaultFocus.body, "box-shadow")).toBe("0 0 0 var(--ln-focus-width) var(--ln-focus)");
   });

   it("gives the gap the dialog's surface in the active-session dialog", () => {
      const dialog = rulesOf(login()).find(r => r.selectors.join(", ") === "#activeSession .modal-content");

      expect(valueOf(dialog.body, "background")).toBe("var(--ln-dialog-bg)");
      expect(valueOf(dialog.body, "--ln-focus-gap")).toBe("var(--ln-dialog-bg)");
   });
});

describe("modern primary button in the dark shell (PR7a)", () => {
   const GATE = ":where(:not(:root.shell-dark *), :is(#{$dashboard-content}, #{$content-popup}) *)";
   const COMPILED_GATE = ":where(:not(:root.shell-dark *), :is(.vs-pane, .viewer-root, ";
   const override = () => read("scss/_bootstrap-override.scss");
   // a compiled selector list split on its top-level commas (the gate has commas inside parentheses)
   const splitList = (list: string): string[] => {
      const parts: string[] = [];
      let depth = 0;
      let start = 0;

      for(let i = 0; i < list.length; i++) {
         depth += list[i] === "(" ? 1 : list[i] === ")" ? -1 : 0;

         if(list[i] === "," && depth === 0) {
            parts.push(list.slice(start, i).trim());
            start = i + 1;
         }
      }

      return [...parts, list.slice(start).trim()];
   };
   // every compiled selector of a rule that draws the tint (a color-mix of the primary)
   const tintSelectors = (): string[] => [...compiledGlobal().matchAll(/([^{}]+)\{([^{}]*)\}/g)]
      .filter(m => /color-mix\(in srgb, var\(--inet-primary-color\) \d+%/.test(m[2]))
      .flatMap(m => splitList(m[1]))
      .filter(s => s.includes(".viz-shell .btn.btn-primary"));

   it("tints the button only outside the dark shell, or inside dashboard content", () => {
      const rule = block(override(), `.viz-shell .btn.btn-primary${GATE}`);

      expect(rule).toContain("background-color: color-mix(in srgb, var(--inet-primary-color) 35%, var(--inet-shell-surface-default));");
      expect(rule).toContain("background-color: color-mix(in srgb, var(--inet-primary-color) 50%, var(--inet-shell-surface-default));");
      expect(override()).not.toMatch(/^\.viz-shell \.btn\.btn-primary\s*\{/m);
   });

   it("gates every compiled tint selector, the rest state and every hover, press and focus branch", () => {
      const selectors = tintSelectors();

      // the rest rule plus its four state branches
      expect(selectors.length).toBeGreaterThanOrEqual(5);
      selectors.forEach(s => expect(s).toContain(COMPILED_GATE));
   });

   it("keeps the rest rule's specificity: without the :where() gate it is the old selector", () => {
      const rest = tintSelectors().filter(s => !/:hover|:focus|:active|\.focus/.test(s));

      expect(rest).toHaveLength(1);
      const gate = rest[0].indexOf(":where(");
      expect(rest[0].slice(0, gate)).toBe(".viz-shell .btn.btn-primary");
      // the gate is the selector's last part: nothing after its closing parenthesis
      expect(rest[0].endsWith(")")).toBe(true);
      expect(splitList(rest[0].slice(gate + ":where(".length, -1))).toHaveLength(2);
   });

   it("keeps the focus ring in the dark shell: #8774's focus fill is light shell only", () => {
      // in the dark shell the fill would be the hover fill (#F0A75A), so focus and hover would look alike
      const fills = [...compiledGlobal().matchAll(/([^{}]+)\{([^{}]*)\}/g)]
         .filter(m => /background-color:\s*var\(--inet-focus-ring-color\)/.test(m[2]))
         .flatMap(m => splitList(m[1]))
         .filter(sel => sel.includes(".viz-shell .btn.btn-primary"));

      expect(fills.length).toBeGreaterThanOrEqual(1);
      fills.forEach(sel => expect(sel).toMatch(/^:where\(:root:not\(\.custom-theme\):not\(\.shell-dark\)\) /));
   });

   it("gives the base rule the dark shell's solid orange, on-primary label and lighter hover", () => {
      const dark = declarations(block(read("scss/_shell-dark.scss"), ":root.shell-dark"));

      expect(runtimeTokens().get("--inet-button-primary-bg-color")).toBe("var(--inet-primary-color)");
      expect(dark.get("--inet-button-primary-text-color")).toBe("var(--inet-dark-on-primary-text-color)");
      expect(dark.get("--inet-button-primary-hover-bg-color")).toBe("#{$dark-link}");
      expect(dark.has("--inet-button-primary-bg-color")).toBe(false);
   });
});

describe("login session-expired notice in the dark shell (PR7b)", () => {
   const login = () => readRepo("core/src/main/resources/inetsoft/web/resources/css/login.css").replace(/\r\n/g, "\n");
   const html = () => readRepo("core/src/main/resources/inetsoft/web/resources/login.html");
   const DARK = ":where(.shell-dark) .login-left .alert-warning";

   it("is a neutral surface with the shell text, a grey border and a warning-coloured left stripe", () => {
      const rule = block(login(), DARK);

      expect(rule).toMatch(/background:\s*var\(--inet-shell-surface-subtle, #2D2B30\);/);
      expect(rule).toMatch(/color:\s*var\(--ln-text\);/);
      expect(rule).toMatch(/border:\s*1px solid var\(--ln-border\);/);
      expect(rule).toMatch(/border-left:\s*3px solid var\(--ln-warning-dark\);/);
      // no warning tint anywhere in the dark rule: the muddy brown fill is what this replaces
      expect(rule).not.toContain("--ln-warning-light");
   });

   it("marks it with a decorative icon in the stripe colour, hidden from screen readers", () => {
      const icon = block(login(), `${DARK}::before`);

      expect(icon).toContain('content: "!" / "";');
      expect(icon).toMatch(/background:\s*var\(--ln-warning-dark\);/);
      expect(icon).toMatch(/position:\s*absolute;/);
   });

   it("leaves the light shell's warning alert as it was", () => {
      expect(block(login(), ".login-left .alert-warning")).toBe(
         ".login-left .alert-warning {\n" +
         "  background: var(--ln-warning-light);\n" +
         "  color: var(--ln-warning-dark);\n" +
         "  border: 1px solid var(--ln-warning);\n" +
         "}");
   });

   it("comes after the light rule, which it ties on specificity", () => {
      const css = login();

      expect(css.indexOf(`${DARK} {`)).toBeGreaterThan(css.indexOf(".login-left .alert-warning {"));
   });

   it("is still the session-expired notice's class", () => {
      expect(html()).toMatch(/id="sessionExpiredMessage" class="alert alert-warning"/);
   });
});

// Portal header band (Bug #84664): compiled-rule and source checks. The measured values (heights,
// colours, positions) are checked in a browser; these pin the declarations that produce them.
describe("Portal header band (Bug #84664)", () => {
   const GATE = ":where(:root:not(.custom-theme)) body.viz-shell";
   const DARK_GATE = ":where(:root:not(.custom-theme)).shell-dark body.viz-shell";
   const HOST = ":is(.report-tab-body, .dashboard-tab-container)";
   const STRIP = `${HOST} > .portal-sub-navbar`;
   // Bug #84834: the hosts that declare the height and surface, and the non-mobile toolbar of /viewer
   // and the Composer that the second set of toolbar rules is written for
   const DECL_HOST = ":is(.report-tab-body, .dashboard-tab-container, .viewer-view-container, .composer-body)";
   const NEW_HOSTS = ":is(.viewer-view-container, .composer-body)";
   const TB = `${NEW_HOSTS} .viewer-toolbar:not(.mobile)`;
   const css = () => compiledGlobal();
   // the compiled rules whose selector list holds `selector`
   const rulesWith = (selector: string) => rulesOf(css()).filter(r => r.selectors.includes(selector));
   // the forced-colors block repeats some selectors with system colours: those are checked on their own
   const forcedColors = (r: { body: string }) => /CanvasText|Highlight/.test(r.body);
   const one = (selector: string) => {
      const found = rulesWith(selector).filter(r => !forcedColors(r));

      expect(found.length, `compiled rules for ${selector}`).toBe(1);
      return found[0];
   };
   // the same selector with the host list reduced to one class: the specificity is equal
   const spec = (selector: string) => specificity(selector.replace(HOST, ".report-tab-body")
      .replace(NEW_HOSTS, ".viewer-view-container")
      .replace(":is(.history-open, .active)", ".active"));
   const beats = (winner: string, loser: string) =>
      expect(compareSpecificity(spec(winner), spec(loser)), `${winner} over ${loser}`)
         .toBeGreaterThan(0);

   it("[D13] declares --inet-viewer-toolbar-height: 40px once, under the four hosts (Portal, /viewer, Composer) only", () => {
      const declaring = rulesOf(css()).filter(r => valueOf(r.body, "--inet-viewer-toolbar-height") != null);

      expect(declaring.length).toBe(1);
      expect(declaring[0].selectors).toEqual([`${GATE} ${DECL_HOST}`]);
      expect(valueOf(declaring[0].body, "--inet-viewer-toolbar-height")).toBe("40px");
   }, 60000);

   it("[H1c, T40, T41] the toolbar's readers fall back to 33px, and nothing else declares the variable", () => {
      const scss = read("app/vsobjects/viewer-app.component.scss");

      expect(scss).not.toMatch(/--inet-viewer-toolbar-height\s*:/);
      expect(scss).toMatch(/\.expired-vs-mask \{[^}]*top: var\(--inet-viewer-toolbar-height, 33px\);/);
      expect(scss).toMatch(/\.profile-report-banner \{[^}]*top: calc\(var\(--inet-viewer-toolbar-height, 33px\) - 3px\);/);
      expect(scss).toMatch(/\.viewer-toolbar-visible \+ \.viewer-root \{\s*top: var\(--inet-viewer-toolbar-height, 33px\);/);
      expect(scss).toMatch(/\.viewer-toolbar \{[^}]*height: var\(--inet-viewer-toolbar-height, 33px\);/);
   });

   it("[T32a, D14, #84908] --inet-shell-surface-toolbar is #F9FAFC (plain :root) and #252428 (dark), mapped on the viewer toolbars only", () => {
      // (#84908) a plain :root default, so it resolves with or without :has()
      const declaring = rulesOf(css()).filter(r => valueOf(r.body, "--inet-shell-surface-toolbar") != null);

      // the third rule is the dark shell's light-content restore: dashboards in a dark shell take the light value
      expect(declaring.map(r => [r.selectors.map(x => x.slice(0, 18)), valueOf(r.body, "--inet-shell-surface-toolbar")])).toEqual([
         [[":root"], "#F9FAFC"],
         [[":root.shell-dark"], "#252428"],
         [[":root.shell-dark :"], "#F9FAFC"],
      ]);
      // read only by the two toolbar rules below: no other rule reads it
      expect(rulesOf(css()).filter(r => /var\(--inet-shell-surface-toolbar\)/.test(r.body)).length).toBe(2);

      const mapped = rulesOf(css()).filter(r => valueOf(r.body, "--inet-vs-toolbar-bg-color")
         === "var(--inet-shell-surface-toolbar)");

      // the Portal toolbar, and (#84834) the non-mobile toolbar of /viewer and the Composer
      expect(mapped.map(r => r.selectors)).toEqual([[`${GATE} ${HOST} .viewer-toolbar`], [`${GATE} ${TB}`]]);
   }, 60000);

   it("[T32b-c] the toolbar has no border, and a one-pixel inset hairline", () => {
      const rule = one(`${GATE} ${HOST} .viewer-toolbar`);

      expect(valueOf(rule.body, "border-bottom-width")).toBe("0");
      expect(valueOf(rule.body, "box-shadow")).toBe("inset 0 -1px 0 0 var(--inet-shell-border-default)");
      beats(`${GATE} ${HOST} .viewer-toolbar`, ".bb-gray");
   }, 60000);

   it("[T32d, T33, n1] the toolbar's padding and the 4px gap, which is on the two button groups", () => {
      const layout = one(`${GATE} ${HOST} .viewer-toolbar.viewer-toolbar-visible`);
      const groups = one(`${GATE} ${HOST} .viewer-toolbar :is(.viewer-left-toolbar, .viewer-right-toolbar)`);

      expect(valueOf(layout.body, "padding")).toBe("0 12px 0 6px");
      expect(valueOf(layout.body, "align-items")).toBe("center");
      expect(valueOf(groups.body, "gap")).toBe("4px");
      // over the component's .viewer-toolbar.viewer-toolbar-visible, with its encapsulation attributes
      beats(`${GATE} ${HOST} .viewer-toolbar.viewer-toolbar-visible`,
         ".viewer-toolbar[_ngcontent-ng-c0].viewer-toolbar-visible[_ngcontent-ng-c0]");
   }, 60000);

   it("[T37, B20] the toolbar and History button focus rules carry three !important declarations", () => {
      for(const selector of [`${GATE} ${HOST} .viewer-toolbar .viewer-toolbar-btn:focus-visible`,
                             `${GATE} ${STRIP} .history-trigger:focus-visible`])
      {
         const body = one(selector).body.replace(/\s+/g, " ");

         expect(body, selector).toContain("outline: 2px solid var(--inet-band-focus-ring-color) !important;");
         expect(body, selector).toContain("outline-offset: -2px !important;");
         expect(body, selector).toContain("box-shadow: none !important;");
      }

      // over the component's rule, whose box-shadow is !important too: one element selector ahead
      beats(`${GATE} ${HOST} .viewer-toolbar .viewer-toolbar-btn:focus-visible`,
         ".viewer-toolbar[_ngcontent-ng-c0] .viewer-toolbar-btn[_ngcontent-ng-c0]:focus-visible");
      beats(`${GATE} ${HOST} .viewer-toolbar .viewer-toolbar-btn:focus-visible`, ".icon-hover-bg:focus");
      beats(`${GATE} ${HOST} .viewer-toolbar .viewer-toolbar-btn:focus-visible`, ".accessible .icon-hover-bg:focus");
      beats(`${GATE} ${STRIP} .history-trigger:focus-visible`, ".accessible button:focus");
   }, 60000);

   it("[n5, D15] the 2px hover chip of the other hosts is not edited; the Portal hosts get inset 0", () => {
      const rule = one(`${GATE} ${HOST} .viewer-toolbar .viewer-toolbar-btn.icon-hover-bg:not([disabled]):hover::before`);

      expect(valueOf(rule.body, "inset")).toBe("0");
      expect(read("app/vsobjects/viewer-app.component.scss")).toMatch(
         /\.viewer-toolbar-btn\.icon-hover-bg:where\(:not\(:root\.custom-theme \*\)\):not\(\[disabled\]\):hover \{\s*background-color: var\(--inet-vs-toolbar-bg-color\);\s*&::before \{\s*content: "";\s*position: absolute;\s*inset: 2px;/);
   }, 60000);

   it("[T34] toolbar glyphs take the text colour, under the toolbar only", () => {
      expect(valueOf(one(`${GATE} ${HOST} .viewer-toolbar .viewer-toolbar-btn i`).body, "color"))
         .toBe("var(--inet-text-color)");
   }, 60000);

   it("[S5a-c, S5d] the strips: 34px, the shell surface, no border, an inset hairline (on top for a bottom strip)", () => {
      const strip = one(`${GATE} ${STRIP}`);
      const bottom = one(`${GATE} .dashboard-tab-container:not(.top) > .portal-sub-navbar`);

      expect(valueOf(strip.body, "height")).toBe("34px");
      expect(valueOf(strip.body, "background-color")).toBe("var(--inet-shell-surface-default)");
      expect(valueOf(strip.body, "border-bottom-width")).toBe("0");
      expect(valueOf(strip.body, "box-shadow")).toBe("inset 0 -1px 0 0 var(--inet-shell-border-default)");
      expect(valueOf(bottom.body, "box-shadow")).toBe("inset 0 1px 0 0 var(--inet-shell-border-default)");
      expect(valueOf(one(`${DARK_GATE} ${STRIP}`).body, "--inet-strip-hover-chip-bg"))
         .toBe("var(--inet-overlay-hover-bg-color)");
      // (#84908) the chip is the canvas token, not a literal
      expect(valueOf(strip.body, "--inet-strip-hover-chip-bg")).toBe("var(--inet-shell-surface-canvas)");
      // over the writers of 40
      beats(`${GATE} ${STRIP}`, ".portal-sub-navbar[_ngcontent-ng-c0]");
      beats(`${GATE} ${STRIP} .nav-item`, ".portal-sub-navbar[_ngcontent-ng-c0] .nav-item[_ngcontent-ng-c0]");
      beats(`${GATE} ${STRIP} .nav-item`, ".tabs[_ngcontent-ng-c0] .nav-item[_ngcontent-ng-c0]");
      beats(`${GATE} ${STRIP} .nav-link.nav-icon`, ".portal-sub-navbar[_ngcontent-ng-c0] .nav-icon[_ngcontent-ng-c0]");
      // the Pinboard borders and the global hover fill
      beats(`${GATE} ${STRIP} .nav-item`, ".portal-sub-navbar .nav-item.bb-highlight-primary");
      beats(`${GATE} ${STRIP} .nav-item`, ".hover-bg-secondary:not([disabled]):hover");
   }, 60000);

   it("[S6-S11] tab geometry, colours and the 24x2 marker", () => {
      const item = one(`${GATE} ${STRIP} .nav-item`);
      const link = one(`${GATE} ${STRIP} .nav-link`);
      const marker = one(`${GATE} ${STRIP} .nav-item:is(.history-open, .active)::after`);
      const chip = one(`${GATE} ${STRIP} .nav-item::before`);

      expect(valueOf(item.body, "height")).toBe("34px");
      expect(valueOf(item.body, "background")).toBe("transparent");
      expect(valueOf(item.body, "border-bottom-width")).toBe("0");
      expect(valueOf(item.body, "flex")).toBe("0 0 auto");
      expect(valueOf(link.body, "padding")).toBe("0 14px");
      expect(valueOf(link.body, "font-size")).toBe("13px");
      expect(valueOf(link.body, "font-weight")).toBe("500");
      expect(valueOf(link.body, "white-space")).toBe("nowrap");
      expect(valueOf(link.body, "color")).toBe("var(--inet-text-muted-color)");
      expect(["top", "right", "bottom", "left"].map(p => valueOf(chip.body, p))).toEqual(["4px", "2px", "4px", "2px"]);
      expect(valueOf(chip.body, "border-radius")).toBe("var(--inet-radius-lg)");
      expect(valueOf(marker.body, "width")).toBe("24px");
      expect(valueOf(marker.body, "height")).toBe("2px");
      expect(valueOf(marker.body, "bottom")).toBe("0");
      // Bug #84906: the band ring token (#B4610F light, the dark shell's ring orange dark), not a literal
      expect(valueOf(marker.body, "background-color")).toBe("var(--inet-band-focus-ring-color)");
      expect(valueOf(one(`${GATE} .dashboard-tab-container:not(.top) > .portal-sub-navbar .nav-item:is(.history-open, .active)::after`).body, "top")).toBe("0");
      beats(`${GATE} .dashboard-tab-container:not(.top) > .portal-sub-navbar .nav-item:is(.history-open, .active)::after`,
         `${GATE} ${STRIP} .nav-item:is(.history-open, .active)::after`);
   }, 60000);

   it("[F1] the Repository strip's scrolling list hides its scrollbar and keeps overflow-x auto", () => {
      const list = one(`${GATE} .report-tab-body > .portal-sub-navbar > ul.nav`);
      const webkit = one(`${GATE} .report-tab-body > .portal-sub-navbar > ul.nav::-webkit-scrollbar`);

      expect(valueOf(list.body, "scrollbar-width")).toBe("none");
      expect(valueOf(webkit.body, "display")).toBe("none");
      expect(read("app/portal/report/report-tab.component.scss")).toMatch(/\.portal-sub-navbar \.nav \{\s*overflow-x: auto;/);
   }, 60000);

   it("[H3b] the Pinboard tab row never wraps and its tabs do not shrink", () => {
      const tabs = one(`${GATE} .dashboard-tab-container > .portal-sub-navbar .tabs`);

      expect(valueOf(tabs.body, "flex-wrap")).toBe("nowrap");
      expect(valueOf(tabs.body, "min-width")).toBe("0");
      expect(valueOf(tabs.body, "padding-right")).toBe("0");
      // the host may shrink, so a live resize reaches the fold logic; the gear's list does not shrink
      const host = one(`${GATE} .dashboard-tab-container > .portal-sub-navbar > responsive-tabs`);
      expect(valueOf(host.body, "min-width")).toBe("0");
      expect(valueOf(one(`${GATE} .dashboard-tab-container > .portal-sub-navbar > ul`).body, "flex")).toBe("0 0 auto");
   }, 60000);

   it("[B18b, B31, n3, n4] the History button: 28x28, 20px glyph over the !important 24px, wrapper padding over px-2", () => {
      const button = one(`${GATE} ${STRIP} .history-trigger`);
      const glyph = one(`${GATE} ${STRIP} .history-trigger i`);
      const wrap = one(`${GATE} ${STRIP} .history-wrap`);

      expect(valueOf(button.body, "width")).toBe("28px");
      expect(valueOf(button.body, "height")).toBe("28px");
      expect(valueOf(button.body, "border-radius")).toBe("var(--inet-radius-lg)");
      expect(valueOf(glyph.body, "font-size")).toBe("20px !important");
      expect(valueOf(wrap.body, "padding")).toBe("0 8px 0 4px !important");
      expect(css()).toMatch(/\.icon-size-large \{\s*font-size: 24px !important;/);
      // the chip stays while the list is open
      expect(rulesWith(`${GATE} ${STRIP} .history-trigger[aria-expanded=true]`).length).toBe(1);
   }, 60000);

   it("[B31] the button's reset and focus outline are ungated, and the glyph keeps its 24px outside the gate", () => {
      const scss = read("app/portal/report/report-tab.component.scss");
      const m = scss.match(/\.history-trigger \{[\s\S]*?\n\}/)[0];

      expect(m).toContain("background: none;");
      expect(m).toContain("border: 0;");
      expect(m).toContain("padding: 0;");
      expect(m).toContain("color: inherit;");
      expect(m).toContain("line-height: 1;");
      expect(m).toContain("outline: 2px solid var(--inet-focus-ring-color) !important;");
      expect(m).toContain("outline-offset: 2px !important;");
   });

   it("[D16] the selected-tab pill applies only under a custom theme with the modern look", () => {
      const scss = read("app/portal/report/report-tab.component.scss");

      expect(scss).toContain(":host-context(.custom-theme):host-context(.viz-shell) .portal-sub-navbar .nav-item.history-open {");
      expect(scss).not.toMatch(/^:host-context\(\.viz-shell\) \.portal-sub-navbar \.nav-item\.history-open/m);
      expect(scss).toMatch(/height: 28px;\s*border-radius: var\(--inet-radius-xl\);\s*background: var\(--inet-hover-secondary-bg-color\);/);
   });

   it("[B24, n2] the list heading outranks the component's, with its colour declared", () => {
      const selector = ".contextmenu-container:has(> .history-menu__item) > .contextmenu-group-heading";
      const rule = one(selector);

      expect(valueOf(rule.body, "opacity")).toBe("1");
      expect(valueOf(rule.body, "text-transform")).toBe("none");
      expect(valueOf(rule.body, "font-weight")).toBe("500");
      expect(valueOf(rule.body, "font-size")).toBe("12px");
      expect(valueOf(rule.body, "color")).toBe("var(--inet-text-muted-color)");
      beats(selector, ".contextmenu-group-heading[_ngcontent-ng-c0]");
      expect(read("app/widget/fixed-dropdown/actions-contextmenu.component.scss"))
         .toMatch(/\.contextmenu-group-heading \{[^}]*opacity: 0\.6;/);
   }, 60000);

   it("[B21e, B25, B26] list width, item size, and the check mark with empty alternative text", () => {
      const container = one(".contextmenu-container:has(> .history-menu__item)");
      const item = one(".contextmenu-container:has(> .history-menu__item) > .history-menu__item");

      expect(valueOf(container.body, "min-width")).toBe("240px");
      expect(valueOf(container.body, "max-width")).toBe("360px");
      expect(valueOf(item.body, "height")).toBe("32px");
      expect(valueOf(item.body, "padding")).toBe("0 12px 0 28px");
      expect(valueOf(item.body, "font-size")).toBe("13px");
      expect(valueOf(item.body, "font-weight")).toBe("400");
      expect(valueOf(item.body, "text-overflow")).toBe("ellipsis");
      expect(valueOf(item.body, "white-space")).toBe("nowrap");
      expect(valueOf(item.body, "color")).toBe("var(--inet-text-color)");

      const current = rulesOf(css()).filter(r => r.selectors.includes(
         ".contextmenu-container:has(> .history-menu__item) > .history-menu__item.is-current"));

      expect(valueOf(current[0].body, "font-weight")).toBe("500");

      const mark = rulesOf(css()).filter(r => r.selectors.includes(
         ".contextmenu-container:has(> .history-menu__item) > .history-menu__item.is-current::before"))[0];

      expect(mark.body.replace(/\s+/g, "")).toContain('content:"✓"/"";');
   }, 60000);

   it("[shared rules] the strip rule, the global hover fill and the drill tab hover are not edited", () => {
      const shared = one(".portal-sub-navbar");

      expect(shared.selectors).toEqual([".portal-sub-navbar", ".composer-bottom-tabs", ".schedule-navbar",
         ".vpm-navbar", ".viewer-bottom-tabs"]);

      expect(valueOf(shared.body, "border-bottom")).toBe("1px solid var(--inet-default-border-color)");
      expect(valueOf(shared.body, "color")).toBe("var(--inet-nav-tabs-text-color)");

      const hover = one(".hover-bg-neutral:not([disabled]):hover, .hover-bg-secondary:not([disabled]):hover, .overlay-operator:not([disabled]):hover".split(", ")[0]);

      expect(hover.selectors).toEqual([".hover-bg-neutral:not([disabled]):hover",
         ".hover-bg-secondary:not([disabled]):hover", ".overlay-operator:not([disabled]):hover"]);
      expect(valueOf(hover.body, "background")).toBe("var(--inet-hover-secondary-bg-color)");
      expect(read("app/viewer/viewer-view/page-tab.component.scss")).toMatch(
         /&:hover:not\(\.disabled-grayout\) \{\s*background-color: var\(--inet-hover-secondary-bg-color\);/);
      expect(read("app/portal/portal-tab.component.scss")).toMatch(/\.nav-item \{[^}]*height: 40px;/);
      expect(read("app/widget/responsive-tabs/responsive-tabs.component.scss")).toMatch(/\.nav-item \{\s*height: 40px;/);
   }, 60000);

   // ---- Bug #84834: the viewer toolbar in standalone /viewer and the Composer preview and link view.
   // Expected values are the issue's (b) Values table and (c) criteria, not the code under test.
   const NEW_RULES = [
      `${GATE} ${TB}`,
      `${GATE} ${TB}.viewer-toolbar-visible`,
      `${GATE} ${TB} :is(.viewer-left-toolbar, .viewer-right-toolbar)`,
      `${GATE} ${TB} .viewer-toolbar-btn`,
      `${GATE} ${TB} .viewer-toolbar-btn i`,
      `${GATE} ${TB} .viewer-toolbar-btn.icon-hover-bg:not([disabled]):hover::before`,
      `${GATE} ${TB} .viewer-toolbar-btn:focus-visible`
   ];

   it("[T2, 19] every rule that reaches .composer-body or .viewer-view-container starts with the host list and has .viewer-toolbar:not(.mobile) as the first compound after it", () => {
      const text = css();
      const from = text.indexOf("--inet-viewer-toolbar-height: 40px;");
      const to = text.indexOf(".contextmenu-container:has(> .history-menu__item) {", from);
      const selectors = rulesOf(text.slice(from, to)).flatMap(r => r.selectors)
         .map(s => s.replace(/^@media[^{]*\{\s*/, ""))
         .filter(s => s.includes(".composer-body") || s.includes(".viewer-view-container"));

      expect(selectors.length).toBeGreaterThan(NEW_RULES.length);

      for(const s of selectors) {
         // the declaration rule is the one rule that lists the hosts on their own
         if(s === `${GATE} ${DECL_HOST}` || s === `${DARK_GATE} ${DECL_HOST}`) {
            continue;
         }

         const gate = s.startsWith(DARK_GATE) ? DARK_GATE : GATE;

         expect(s.startsWith(`${gate} ${TB}`), s).toBe(true);
      }

      for(const r of NEW_RULES) {
         expect(rulesWith(r).length, r).toBeGreaterThan(0);
      }
   }, 60000);

   it("[T3, 16, N1] the compiled Portal selectors are unchanged; only the declaration rule's host list is wider", () => {
      const text = css();
      const from = text.indexOf("--inet-viewer-toolbar-height: 40px;");
      const to = text.indexOf(".contextmenu-container:has(> .history-menu__item) {", from);
      const portal = rulesOf(text.slice(from, to)).flatMap(r => r.selectors)
         .map(s => s.replace(/^@media[^{]*\{\s*/, ""))
         .filter(s => s.includes(`${HOST} .viewer-toolbar`));

      expect(portal).toEqual([
         `${GATE} ${HOST} .viewer-toolbar`,
         `${GATE} ${HOST} .viewer-toolbar.viewer-toolbar-visible`,
         `${GATE} ${HOST} .viewer-toolbar :is(.viewer-left-toolbar, .viewer-right-toolbar)`,
         // #84847: the narrow-window step closes the gaps and the padding
         `${GATE} ${HOST} .viewer-toolbar.viewer-toolbar-compact-4.viewer-toolbar-visible`,
         `${GATE} ${HOST} .viewer-toolbar.viewer-toolbar-compact-4 :is(.viewer-left-toolbar, .viewer-right-toolbar)`,
         `${GATE} ${HOST} .viewer-toolbar.viewer-toolbar-compact-4`,
         `${GATE} ${HOST} .viewer-toolbar .viewer-toolbar-btn`,
         `${GATE} ${HOST} .viewer-toolbar .viewer-toolbar-btn i`,
         `${GATE} ${HOST} .viewer-toolbar .viewer-toolbar-btn.icon-hover-bg:not([disabled]):hover::before`,
         `${GATE} ${HOST} .viewer-toolbar .viewer-toolbar-btn:focus-visible`,
         `${GATE} ${HOST} .viewer-toolbar`
      ]);
      // the Portal values are the same as before
      expect(valueOf(one(`${GATE} ${HOST} .viewer-toolbar.viewer-toolbar-visible`).body, "padding")).toBe("0 12px 0 6px");
      expect(valueOf(one(`${GATE} ${HOST} .viewer-toolbar`).body, "box-shadow"))
         .toBe("inset 0 -1px 0 0 var(--inet-shell-border-default)");
   }, 60000);

   it("[1-9, 14, D3] the /viewer and Composer toolbar rules carry the issue's values", () => {
      const surface = one(`${GATE} ${TB}`);
      const layout = one(`${GATE} ${TB}.viewer-toolbar-visible`);

      // 2: the surface mapping sits in the :not(.mobile) rule (the mobile toolbar keeps its own surface)
      expect(valueOf(surface.body, "--inet-vs-toolbar-bg-color")).toBe("var(--inet-shell-surface-toolbar)");
      // 3a, 3b
      expect(valueOf(surface.body, "border-bottom-width")).toBe("0");
      expect(valueOf(surface.body, "box-shadow")).toBe("inset 0 -1px 0 0 var(--inet-shell-border-default)");
      // 4a, 4b
      expect(valueOf(layout.body, "padding")).toBe("0 12px 0 6px");
      expect(valueOf(layout.body, "align-items")).toBe("center");
      // 5b, 5d
      expect(valueOf(one(`${GATE} ${TB} :is(.viewer-left-toolbar, .viewer-right-toolbar)`).body, "gap")).toBe("4px");
      expect(valueOf(one(`${GATE} ${TB} .viewer-toolbar-btn`).body, "border-radius")).toBe("var(--inet-radius-lg)");
      // 6
      expect(valueOf(one(`${GATE} ${TB} .viewer-toolbar-btn i`).body, "color")).toBe("var(--inet-text-color)");
      // 7a
      expect(valueOf(one(`${GATE} ${TB} .viewer-toolbar-btn.icon-hover-bg:not([disabled]):hover::before`).body, "inset"))
         .toBe("0");
      // 8
      const focus = one(`${GATE} ${TB} .viewer-toolbar-btn:focus-visible`).body.replace(/\s+/g, " ");

      expect(focus).toContain("outline: 2px solid var(--inet-band-focus-ring-color) !important;");
      expect(focus).toContain("outline-offset: -2px !important;");
      expect(focus).toContain("box-shadow: none !important;");
      // 4a over the component's padding, 8 over the component and global focus rules
      beats(`${GATE} ${TB}.viewer-toolbar-visible`, ".viewer-toolbar[_ngcontent-ng-c0].viewer-toolbar-visible[_ngcontent-ng-c0]");
      beats(`${GATE} ${TB}`, ".bb-gray");
      beats(`${GATE} ${TB} .viewer-toolbar-btn:focus-visible`,
         ".viewer-toolbar[_ngcontent-ng-c0] .viewer-toolbar-btn[_ngcontent-ng-c0]:focus-visible");
      beats(`${GATE} ${TB} .viewer-toolbar-btn:focus-visible`, ".icon-hover-bg:focus");
      beats(`${GATE} ${TB} .viewer-toolbar-btn:focus-visible`, ".accessible .icon-hover-bg:focus");
   }, 60000);

   it("[T5, 3b] the new toolbar hairline is --inet-shell-border-default, and is the only box-shadow the new rules set besides the focus ring", () => {
      const shadows = NEW_RULES.flatMap(r => rulesWith(r).filter(x => !forcedColors(x)))
         .map(r => [r.selectors[0], valueOf(r.body, "box-shadow")])
         .filter(([, v]) => v != null);

      expect(shadows).toEqual([
         [`${GATE} ${TB}`, "inset 0 -1px 0 0 var(--inet-shell-border-default)"],
         [`${GATE} ${TB} .viewer-toolbar-btn:focus-visible`, "none !important"]
      ]);
   }, 60000);

   it("[T4, 13] Classic and custom themes do not match the new rules; no new rule is outside the gate", () => {
      const text = css();
      const from = text.indexOf("--inet-viewer-toolbar-height: 40px;");
      const to = text.indexOf(".contextmenu-container:has(> .history-menu__item) {", from);
      const mine = rulesOf(text.slice(from, to)).flatMap(r => r.selectors)
         .map(s => s.replace(/^@media[^{]*\{\s*/, ""))
         .filter(s => s.includes(".composer-body") || s.includes(".viewer-view-container"));

      for(const s of mine) {
         // the gate is :root without .custom-theme and body.viz-shell: Classic has body.viz-classic
         expect(s.startsWith(":where(:root:not(.custom-theme)"), s).toBe(true);
         expect(s, s).toContain("body.viz-shell");
         expect(s, s).not.toContain("viz-classic");
      }

      // the variable and the surface are declared nowhere outside the gated rules
      for(const name of ["--inet-viewer-toolbar-height"]) {
         for(const r of rulesOf(text).filter(r => valueOf(r.body, name) != null)) {
            expect(r.selectors.every(s => s.startsWith(":where(:root:not(.custom-theme)")), `${name} ${r.selectors}`).toBe(true);
         }
      }
   }, 60000);

   it("[18, T6] the variable is declared once in the sources, in _themeable.scss", () => {
      const scss = read("scss/_themeable.scss");

      expect(scss.match(/--inet-viewer-toolbar-height\s*:/g)?.length).toBe(1);
   });

   it("[X44] forced colors: borders in CanvasText (on top for a bottom strip), the marker in Highlight", () => {
      const text = css();
      const start = text.indexOf(`@media (forced-colors: active) {\n  ${GATE} ${STRIP},`);

      expect(start, "the gated forced-colors block").toBeGreaterThanOrEqual(0);

      const media = text.slice(start, text.indexOf("\n}\n", text.indexOf("Highlight", start)) + 3)
         .replace(/\s+/g, " ");

      expect(media).toContain(`${GATE} ${STRIP}, ${GATE} ${HOST} .viewer-toolbar { border-bottom: 1px solid CanvasText; box-shadow: none; }`);
      // 14 (#84834): the new hosts' toolbar gets the same border, in its own rule
      expect(media).toContain(`${GATE} ${TB} { border-bottom: 1px solid CanvasText; box-shadow: none; }`);
      expect(media).toContain(`${GATE} .dashboard-tab-container:not(.top) > .portal-sub-navbar { border-bottom-width: 0; border-top: 1px solid CanvasText; }`);
      expect(media).toContain("background-color: Highlight; forced-color-adjust: none;");
   }, 60000);

   it("[#84830] the strip controls draw the 2px inset band ring, and forced colors draw it as an outline", () => {
      const text = css().replace(/\s+/g, " ");

      for(const sel of ["li.nav-item[role=tab]:focus-visible", ".nav-link[role=link]:focus-visible",
                        ".nav-link[role=button]:focus-visible"])
      {
         expect(text, sel).toContain(`${GATE} ${STRIP} ${sel}`);
      }

      expect(text).toContain("outline: 2px solid var(--inet-band-focus-ring-color) !important; outline-offset: -2px !important; box-shadow: none !important;");
      expect(text).toContain("outline: 2px solid Highlight !important; outline-offset: -2px !important;");
   }, 60000);

   it("every new header rule is modern-only and off on themed pages", () => {
      const text = css();
      const from = text.indexOf("--inet-viewer-toolbar-height: 40px;");
      const start = text.lastIndexOf(`${GATE} ${DECL_HOST} {`, from);
      const to = text.indexOf(".contextmenu-container:has(> .history-menu__item) {", from);

      expect(start).toBeGreaterThanOrEqual(0);
      expect(to).toBeGreaterThan(start);

      rulesOf(text.slice(start, to)).flatMap(r => r.selectors)
         .map(s => s.replace(/^@media[^{]*\{\s*/, ""))
         .forEach(s => {
            expect(s.startsWith(":where(:root:not(.custom-theme)"), s).toBe(true);
            expect(s).toContain("body.viz-shell");
         });
   }, 60000);
});

// ---------------------------------------------------------------------------------------------------
// Bug #84646: left panels, canvas, backdrop and lines of the modern look. Expected values come from the
// issue's criteria (criteria.md, the "expected + source" column), not from the code under test. A
// custom-property value is compared case-insensitively. Criterion ids (C1..C26) are the issue's numbers.
// ---------------------------------------------------------------------------------------------------
const GATE84646 = ":where(:root:not(.custom-theme)) body.viz-shell";
const LIGHT84646 = ":where(:root:not(.custom-theme):not(.shell-dark)) body.viz-shell";
const DARK84646 = ":where(:root:not(.custom-theme)).shell-dark body.viz-shell";
const lc = (v: string | undefined) => v?.toLowerCase();

// the compiled rules whose selector list is exactly `selectors`
const rulesExactly = (selectors: string[]) =>
   rulesOf(compiledGlobal()).filter(r => r.selectors.length === selectors.length
      && r.selectors.every((s, i) => s === selectors[i]));
const oneRule = (...selectors: string[]) => {
   const found = rulesExactly(selectors);

   expect(found.length, `compiled rules for ${selectors.join(", ")}`).toBe(1);
   return found[0];
};
// every compiled rule that declares `property`
const declaring = (property: string) =>
   rulesOf(compiledGlobal()).filter(r => valueOf(r.body, property) != null);
const wins = (winner: string, loser: string) =>
   expect(compareSpecificity(specificity(winner), specificity(loser)), `${winner} over ${loser}`)
      .toBeGreaterThan(0);

describe("left panels (Bug #84646)", () => {
   const COMPOSER = `${GATE84646} :is(.composer-body, .binding-editor, .object-wizard-pane):not(.modal *)`;
   const REPO = `${GATE84646} .repository-tree-pane`;
   const SIDE_TOKENS = ["--inet-portal-side-panel-bg-color", "--inet-composer-side-panel-bg-color"];

   it("C1/C3: the three Composer containers get the white surface for the Composer side-panel token and the search-row token", () => {
      const body = oneRule(COMPOSER).body;

      expect(lc(valueOf(body, "--inet-composer-side-panel-bg-color"))).toBe("var(--inet-shell-surface-default)");
      expect(lc(valueOf(body, "--inet-repository-tree-toolbar-bg-color"))).toBe("var(--inet-shell-surface-default)");
      // the Portal side-panel token is not declared there (the Data tab and dialogs keep theirs)
      expect(valueOf(body, "--inet-portal-side-panel-bg-color")).toBeUndefined();
   }, 60000);

   it("C1: the Repository pane gets the white surface for the Portal side-panel token and the search-row token only", () => {
      const body = oneRule(REPO).body;

      expect(lc(valueOf(body, "--inet-portal-side-panel-bg-color"))).toBe("var(--inet-shell-surface-default)");
      expect(lc(valueOf(body, "--inet-repository-tree-toolbar-bg-color"))).toBe("var(--inet-shell-surface-default)");
      expect(valueOf(body, "--inet-composer-side-panel-bg-color")).toBeUndefined();
   }, 60000);

   it("C1/C4: the side-panel tokens are declared on :root and on those containers only, never on body or .tab-body", () => {
      const css = compiledGlobal();
      // (#84908) the cool gate and its content pin name body.viz-shell inside :has(); they declare the tokens on
      // <html> and on content scopes, not on body
      const sel = (token: string) => rulesOf(css).filter(r => valueOf(r.body, token) != null)
         .flatMap(r => r.selectors).filter(s => !s.includes(":has(> body.viz-shell)"));

      expect(sel("--inet-portal-side-panel-bg-color").filter(s => s.includes("body.viz-shell")))
         .toEqual([REPO]);
      // (#84646 round 2) plus the reset on dialogs hosted inside the containers
      expect(sel("--inet-composer-side-panel-bg-color").filter(s => s.includes("body.viz-shell")))
         .toEqual([COMPOSER, expect.stringContaining(":is(.modal, .slide-out-wrapper)")]);

      for(const token of [...SIDE_TOKENS, "--inet-repository-tree-toolbar-bg-color"]) {
         for(const s of sel(token)) {
            expect(s, token).not.toMatch(/(^|\s)body(\s|$)(?!.*\.(repository|composer|binding|object))/);
            expect(s, token).not.toMatch(/\.tab-body/);
         }
      }
   }, 60000);

   it("C1: every new panel rule carries the full modern gate", () => {
      for(const s of [COMPOSER, REPO,
         `${GATE84646} p-repository-desktop-view .gutter.gutter-horizontal`,
         `${GATE84646} p-repository-desktop-view .collapse-pane-button:not(:hover)`]) {
         expect(s.startsWith(":where(:root:not(.custom-theme)) body.viz-shell "), s).toBe(true);
         expect(rulesExactly([s]).length, s).toBe(1);
      }
   }, 60000);

   it("C1c/C7: the Repository splitter is white with the hairline on its right edge (a sibling of the pane)", () => {
      const body = oneRule(`${GATE84646} p-repository-desktop-view .gutter.gutter-horizontal`).body;

      expect(lc(valueOf(body, "background-color"))).toBe("var(--inet-shell-surface-default)");
      expect(lc(valueOf(body, "border-right-color"))).toBe("var(--inet-shell-border-default)");
   }, 60000);

   it("C5: the not-hovered Repository handle is opaque white; the hover rule is not beaten", () => {
      const sel = `${GATE84646} p-repository-desktop-view .collapse-pane-button:not(:hover)`;

      expect(lc(valueOf(oneRule(sel).body, "background-color"))).toBe("var(--inet-shell-surface-default)");
      // the rule does not match a hovered handle, so .collapse-pane-button:hover keeps winning
      expect(sel).toContain(":not(:hover)");
      // the Schedule handle is not touched; only the Repository and the Composer handles are gated
      expect(rulesOf(compiledGlobal()).filter(r => r.selectors.some(s => s.includes("collapse-pane-button")
         && s.includes("body.viz-shell")))
         .flatMap(r => r.selectors).every(s => s.includes("p-repository-desktop-view") || s.includes(".composer-body"))).toBe(true);
   }, 60000);

   it("C5b: the Composer rail is the left panel's surface, with a sheet in view and for the handle", () => {
      const gutter = oneRule(`${GATE84646} .composer-body:is(.viewsheet-in-view, .library-in-view) .gutter-horizontal`);
      const handle = oneRule(`${GATE84646} .composer-body .collapse-pane-button:not(:hover)`);

      expect(lc(valueOf(gutter.body, "background-color"))).toBe("var(--inet-composer-side-panel-bg-color)");
      expect(lc(valueOf(handle.body, "background-color"))).toBe("var(--inet-composer-side-panel-bg-color)");
   }, 60000);

   it("C1e: in dark the Composer search row takes the toolbar token, over .bg-white3 (:where(.shell-dark) .composer-body .search-box)", () => {
      const sel = `${DARK84646} .composer-body .search-box`;

      expect(lc(valueOf(oneRule(sel).body, "background-color"))).toBe("var(--inet-repository-tree-toolbar-bg-color)");
      // the shipped dark colouring of .bg-white3 on this element, and the light reader (0,2,0)
      wins(sel, ":where(.shell-dark) .composer-body .search-box");
      wins(sel, ".composer-body .search-box");
      expect(rulesOf(compiledGlobal()).some(r => r.selectors.includes(":where(.shell-dark) .composer-body .search-box")
         && valueOf(r.body, "background-color") === "var(--inet-shell-surface-subtle)")).toBe(true);
   }, 60000);

   it("C3/C4: a dialog or slide-out hosted in a re-declared container gets the :root panel tokens back", () => {
      const HOSTS = [".composer-body", ".binding-editor", ".object-wizard-pane", ".editor-pane-container",
         ".viewer-container", ".viewer-pane", ".dashboard-container"];
      const sel = `${GATE84646} :is(${HOSTS.join(", ")}) :is(.modal, .slide-out-wrapper)`;
      const body = oneRule(sel).body;

      // the :root expressions (_variables.scss 380-393, 431), so a reader inside resolves as before, light and dark
      expect(valueOf(body, "--inet-composer-side-panel-bg-color"))
         .toBe("var(--inet-side-panel-bg-color, var(--inet-toolbar-bg-color))");
      expect(valueOf(body, "--inet-repository-tree-toolbar-bg-color")).toBe("var(--inet-portal-side-panel-bg-color)");
      // (#84908) the main-panel resets are gone: the canvas is the :root token now, so a dialog inherits the
      // same value from its container as the :root expression would give
      expect(valueOf(body, "--inet-portal-main-panel-bg-color")).toBeUndefined();
      expect(valueOf(body, "--inet-composer-main-panel-bg-color")).toBeUndefined();
      // every host the DialogService uses as a container is covered (dialog-service.service.ts)
      const service = read("app/widget/slide-out/dialog-service.service.ts");

      for(const c of [".viewer-container", ".composer-body", ".object-wizard-pane"]) {
         expect(service).toContain(`service.container = "${c}"`);
         expect(HOSTS).toContain(c);
      }

      // same gate as the declarations: Classic and custom themes never get the new tokens or the reset
      expect(sel.startsWith(":where(:root:not(.custom-theme)) body.viz-shell ")).toBe(true);
      // it must sit after the declaring rule to be read in order, and reset values are never the white surface
      expect(body).not.toContain("--inet-shell-surface-default");
   }, 60000);

   it("C6 (N2): the white panels take the default hover in the light shell, the Schedule rail included, under the light gate", () => {
      const CONTAINERS_LIGHT = [".repository-tree-pane", ".binding-editor .left-container:not(.modal *)",
         ".object-wizard-pane .left-container:not(.modal *)", ".portal-task-list-items .data-tree-pane"];

      for(const c of CONTAINERS_LIGHT) {
         const body = oneRule(`${LIGHT84646} ${c}`).body;

         expect(lc(valueOf(body, "--inet-shell-surface-hover")), c).toBe("#e9e5dd");
         expect(valueOf(body, "--inet-ui-neutral-hover-bg-color"), c).toBe("var(--inet-shell-surface-hover)");
         expect(valueOf(body, "--inet-table-hover-bg-color"), c).toBe("var(--inet-ui-neutral-hover-bg-color)");
         expect(valueOf(body, "--inet-list-hover-bg-color"), c).toBe("var(--inet-ui-neutral-hover-bg-color)");
         expect(valueOf(body, "--inet-focus-ring-gap-color"), c).toBe("var(--inet-shell-surface-default)");
      }
   }, 60000);

   it("C6 (N1): in dark the same containers take #36343A with the dark readers, the gap on the default surface", () => {
      for(const c of [".repository-tree-pane", ".binding-editor .left-container:not(.modal *)",
         ".object-wizard-pane .left-container:not(.modal *)", ".portal-task-list-items .data-tree-pane"]) {
         const sel = `${DARK84646} ${c}`;
         const body = oneRule(sel).body;

         expect(lc(valueOf(body, "--inet-shell-surface-hover")), c).toBe("#36343a");
         expect(valueOf(body, "--inet-hover-bg-color"), c).toBe("var(--inet-shell-surface-hover)");
         expect(valueOf(body, "--inet-focus-ring-gap-color"), c).toBe("var(--inet-shell-surface-default)");
         // over the shipped dark container rule, :root.shell-dark <container>:where(...)
         wins(sel, `:root.shell-dark ${c}`);
      }
   }, 60000);
});

describe("canvas, backdrop and lines (Bug #84646)", () => {
   it("C25 (#84908): the parallel chrome tokens are gone; body declares no canvas or hairline token", () => {
      const REMOVED = ["canvas", "hairline", "toolbar"].map(n => `--inet-${"chrome"}-${n}`);
      const css = compiledGlobal();

      for(const token of REMOVED) {
         expect(css, token).not.toContain(token);
         expect(read("scss/_variables.scss"), token).not.toContain(token);
         expect(read("scss/_themeable.scss"), token).not.toContain(token);
      }

      // the cool values are the :root shell tokens now; the body rule declares none of them
      expect(declaring("--inet-shell-surface-canvas").flatMap(r => r.selectors).filter(s => s.includes("body.viz-shell")
         && !s.includes(":has(> body.viz-shell)"))).toEqual([]);
   }, 60000);

   it("phone Repository search toolbar: the canvas token in light, nothing in dark or under a custom theme", () => {
      const rule = oneRule(`${LIGHT84646} p-repository-mobile-view p-repository-tree-view`);

      expect(valueOf(rule.body, "--inet-repository-tree-toolbar-bg-color")).toBe("var(--inet-shell-surface-canvas)");
      // the dark toolbar keeps today's surface, and a custom theme is outside the gate
      expect(rulesExactly([`${DARK84646} p-repository-mobile-view p-repository-tree-view`])).toEqual([]);
      expect(rule.selectors[0]).toContain(":not(.custom-theme)");
   }, 60000);

   it("C8a/C8c (#84908): body, .tab-body and .schedule-content paint the canvas, explicitly", () => {
      const pages = (gate: string) => [`${gate} .tab-body`, `${gate} .schedule-content.schedule-content`, gate];
      const light = oneRule(...pages(LIGHT84646));
      const dark = oneRule(...pages(DARK84646));

      // the light shell paints the canvas value itself, so a browser without :has() still shows it (AC5);
      // the dark shell reads its canvas token
      expect(lc(valueOf(light.body, "background-color"))).toBe("#f3f5f8");
      expect(valueOf(dark.body, "background-color")).toBe("var(--inet-shell-surface-canvas)");
      // over schedule-tab.component.scss:31 (:host > .schedule-content, (0,3,0)) and the body rule (0,0,1)
      for(const gate of [LIGHT84646, DARK84646]) {
         wins(`${gate} .schedule-content.schedule-content`, "[_nghost] > .schedule-content[_ngcontent]");
         wins(`${gate} .tab-body`, ".tab-body");
         wins(gate, "body");
      }
   }, 60000);

   it("C8b/C8c/C11b/C19: the main-panel and float-label tokens are re-declared per element as the canvas", () => {
      const pages = oneRule(`${GATE84646} :is(.welcome-page-container, .portal-schedule-task-list, .portal-task-list-container, .viewer-container, .viewer-pane, .dashboard-container)`);

      expect(valueOf(pages.body, "--inet-portal-main-panel-bg-color")).toBe("var(--inet-shell-surface-canvas)");
      expect(valueOf(pages.body, "--inet-float-label-bg-color")).toBe("var(--inet-shell-surface-canvas)");

      const composer = oneRule(`${GATE84646} :is(.editor-pane-container, .binding-editor)`);

      expect(valueOf(composer.body, "--inet-composer-main-panel-bg-color")).toBe("var(--inet-shell-surface-canvas)");
      expect(valueOf(composer.body, "--inet-float-label-bg-color")).toBe("var(--inet-shell-surface-canvas)");
   }, 60000);

   it("C9f/C8d: only the Schedule list pairs .data-pane with the canvas token, none names the Schedule task editor", () => {
      const css = compiledGlobal();
      // #10149: the right side of the Schedule list sits on the canvas, as the Repository tab's does
      const scheduleListPane = `${GATE84646} .portal-schedule-task-list .portal-task-list-items .data-pane.data-pane`;

      for(const r of rulesOf(css)) {
         if(r.selectors.some(s => /body\.viz-shell/.test(s) && !s.includes(":has(> body.viz-shell)"))
            && (r.body.includes("var(--inet-shell-surface-canvas)") || r.body.includes("#F3F5F8")))
         {
            const others = r.selectors.filter(s => s !== scheduleListPane);
            expect(others.join(", "), r.selectors.join(", ")).not.toMatch(/data-pane/);
            expect(r.selectors.join(", ")).not.toMatch(/schedule-task-editor|task-action|task-condition/);
         }
      }

      // the token is not declared on .schedule-content, so the editor route keeps every value it reads
      expect(rulesOf(css).filter(r => r.selectors.some(s => /\.schedule-content/.test(s)
         && s.includes("body.viz-shell"))).every(r => valueOf(r.body, "--inet-portal-main-panel-bg-color") == null)).toBe(true);
   }, 60000);

   it("C9/C16: the line tokens, with --inet-panel-border-default as a 1px solid shorthand, on Welcome and the Schedule list only", () => {
      const rule = oneRule(`${GATE84646} :is(.welcome-page-container, .portal-schedule-task-list)`);

      // (#84908) --inet-shell-border-default is the :root token now, not re-declared here (it would read itself)
      for(const token of ["--inet-default-border-color", "--inet-table-border-color",
         "--inet-list-border-color", "--inet-ui-neutral-border-color"]) {
         expect(valueOf(rule.body, token), token).toBe("var(--inet-shell-border-default)");
      }

      expect(valueOf(rule.body, "--inet-shell-border-default")).toBeUndefined();

      expect(valueOf(rule.body, "--inet-panel-border-default")).toBe("1px solid var(--inet-shell-border-default)");

      // never on .tab-body, a viewer container or a Composer container
      for(const r of declaring("--inet-default-border-color")) {
         for(const s of r.selectors.filter(s => s.includes("body.viz-shell"))) {
            expect(s).not.toMatch(/\.tab-body|\.viewer-container|\.viewer-pane|\.dashboard-container|\.composer-body|\.editor-pane-container|\.binding-editor/);
         }
      }
   }, 60000);

   it("C9b/C9c: the Schedule rail and gutter declare their variables on the reading element, white", () => {
      const rail = oneRule(`${GATE84646} .portal-task-list-items .data-tree-pane`);
      const gutter = oneRule(`${GATE84646} .portal-task-list-items split-pane .gutter.gutter-horizontal.gutter-horizontal`);

      expect(valueOf(rail.body, "--schedule-task-list-rail-bg")).toBe("var(--inet-shell-surface-default)");
      expect(valueOf(rail.body, "--inet-focus-ring-gap-color")).toBe("var(--inet-shell-surface-default)");
      expect(valueOf(gutter.body, "--schedule-task-list-gutter-bg")).toBe("var(--inet-shell-surface-default)");
   }, 60000);

   it("C9d: the gutter side lines are the hairline in light, the subtle surface (#2D2B30) in dark, at (0,6,2)", () => {
      const tail = ".portal-schedule-task-list .portal-task-list-items split-pane .gutter.gutter-horizontal.gutter-horizontal";
      const light = oneRule(`${LIGHT84646} ${tail}`);
      const dark = oneRule(`${DARK84646} ${tail}`);

      for(const side of ["border-left-color", "border-right-color"]) {
         expect(valueOf(light.body, side)).toBe("var(--inet-shell-border-default)");
         expect(valueOf(dark.body, side)).toBe("var(--inet-shell-surface-subtle)");
      }

      // over the component's `::ng-deep split-pane .gutter.gutter-horizontal` side lines, (0,3,1)
      wins(`${LIGHT84646} ${tail}`, "[_nghost] .a .b split-pane .gutter.gutter-horizontal");
   }, 60000);

   it("C11: the backdrop rule is light only, screen only, matches both inline forms and uses !important", () => {
      const sel = [
         `${LIGHT84646} :is(.viewer-root, .vs-pane-container, .kpi-card-preview__scroll)[style*="rgb(248, 247, 244)"]`,
         `${LIGHT84646} :is(.viewer-root, .vs-pane-container, .kpi-card-preview__scroll)[style*="#f8f7f4" i]`,
      ];
      const rule = oneRule(...sel);

      expect(lc(valueOf(rule.body, "background-color"))).toBe("#f3f5f8 !important");
      // light gate: a dark shell, a dark-marked sheet (rgb(28, 27, 31)) and a classic sheet (#f5f5f5) do not match
      expect(sel.every(s => s.includes(":not(.shell-dark)") && s.includes(":not(.custom-theme)"))).toBe(true);
      expect(rule.selectors.join()).not.toMatch(/28, 27, 31|f5f5f5|1c1b1f/i);
      // no @media print / export route: the value of the stored default stays #F8F7F4 (see the PAGE_BG pin)
   }, 60000);

   it("C17d (static pages): the bar line #E2E5EA under :root:not(.custom-theme):not(.shell-dark) .bg-navbar-top, after the band rule", () => {
      const login = readRepo("core/src/main/resources/inetsoft/web/resources/css/login.css");
      const SEL = ":root:not(.custom-theme):not(.shell-dark) .bg-navbar-top";
      const rules = rulesOf(login);
      const rule = rules.find(r => r.selectors.join() === SEL);

      expect(rule, SEL).toBeDefined();
      expect(lc(valueOf(rule.body, "box-shadow"))).toBe("inset 0 -1px 0 0 #e2e5ea");
      // later than the band rule, and not matching dark: the dark bar keeps today's shadow
      expect(rules.findIndex(r => r === rule)).toBeGreaterThan(rules.findIndex(r => r.selectors.join() === ":root:not(.custom-theme) .bg-navbar-top"));
      wins(SEL, ":root:not(.custom-theme) .bg-navbar-top");
      expect(SEL).toContain(":not(.shell-dark)");
      expect(rules.filter(r => r !== rule && r.selectors.join().includes("shell-dark")
         && r.selectors.join().includes(".bg-navbar-top") && lc(r.body).includes("e2e5ea")).length).toBe(0);
   });

   it("C17a-c: the band, strips and Portal toolbar read the hairline; the forced-colors rules and the excluded bars do not", () => {
      const css = compiledGlobal();
      const readers = rulesOf(css).filter(r => valueOf(r.body, "box-shadow")?.includes("var(--inet-shell-border-default)"));

      // (#84834: the /viewer and Composer toolbar is the fifth reader)
      expect(readers.length).toBe(5);
      expect(rulesOf(css).filter(r => /wizard-tool-bar|title-bar/.test(r.selectors.join()
         .replace(/:not\(\.(wizard-tool-bar|title-bar)\)/g, ""))
         && valueOf(r.body, "box-shadow")?.includes("chrome-hairline")).length).toBe(0);
      expect(css).not.toMatch(/CanvasText[^}]*chrome-hairline/);
   }, 60000);
});

describe("container scoping and the dialog exclusion (Bug #84646)", () => {
   it("C4: no side-panel token on body or .tab-body", () => {
      const css = compiledGlobal();

      for(const token of ["--inet-portal-side-panel-bg-color", "--inet-composer-side-panel-bg-color"]) {
         for(const r of rulesOf(css).filter(r => valueOf(r.body, token) != null)) {
            for(const s of r.selectors.filter(s => s !== ":root" && !s.startsWith(":root"))) {
               expect(s, token).not.toMatch(/body\.viz-shell\s*$/);
               expect(s, token).not.toMatch(/\.tab-body/);
            }
         }
      }
   }, 60000);

   it("C18/C9: no line token on .tab-body, a viewer container or a Composer container", () => {
      for(const token of ["--inet-default-border-color", "--inet-shell-border-default", "--inet-table-border-color",
         "--inet-list-border-color", "--inet-ui-neutral-border-color", "--inet-panel-border-default"]) {
         for(const s of declaring(token).flatMap(r => r.selectors)) {
            expect(s, token).not.toMatch(/\.tab-body|\.viewer-container|\.viewer-pane|\.dashboard-container|\.full-view-container|\.composer-body|\.editor-pane-container|\.binding-editor|\.object-wizard-pane/);
         }
      }
   }, 60000);

   it("C10: the Data tab entry stays subtle; the hover map is not edited", () => {
      const map = read("scss/_variables.scss").match(/^\$surface-hover-containers:\s*\(([\s\S]*?)^\);/m)[1];

      expect(map).toContain('".repository-tree-pane, .tab-body .data-tree-pane": (light: "--inet-portal-side-panel-bg-color" subtle, dark: "--inet-portal-side-panel-bg-color" subtle)');
      // (#84908) the cool counterpart of the map (under :has()) is the same entry, subtle: #E1E5E9
      const tabBody = rulesOf(compiledGlobal()).filter(r => r.selectors.some(s => /body\.viz-shell/.test(s)
         && /\.tab-body \.data-tree-pane/.test(s)))
         .filter(r => valueOf(r.body, "--inet-shell-surface-hover") != null);

      expect(tabBody.filter(r => !r.selectors.some(s => s.includes(":has(> body.viz-shell)"))).length).toBe(0);
   }, 60000);
});

describe("Welcome tiles (Bug #84646)", () => {
   // the component stylesheet compiled on its own, comments removed
   const compiledWelcome = (): { selectors: string[], body: string }[] => {
      const web = join(__dirname, "..", "..", "..", "..");
      const css = execFileSync(execPath, [join(web, "node_modules", "sass", "sass.js"), "--no-source-map", "--quiet",
         join(__dirname, "..", "app", "portal", "report", "welcome", "welcome-page.component.scss")],
      { encoding: "utf-8" });

      return rulesOf(css);
   };
   const GATE = ":host-context(body.viz-shell):host-context(html:not(.custom-theme))";
   // two :host-context() calls, as the light gate: Angular's emulated encapsulation turns a chain of three
   // into an invalid selector (`...:not(.custom-theme)html.shell-dark[_nghost]`) and the browser drops the rule
   const DARK_GATE = ":host-context(body.viz-shell):host-context(html.shell-dark:not(.custom-theme))";
   const CARDS = ".welcome-page-container .landing-cards:not(.landing-cards--designer) > .landing-card";
   // [icon class, hue, light tile, light icon, dark icon] (criterion 21). Bug #84906: the colours are the
   // --inet-welcome-tile-<hue>-bg / -fg tokens, declared on .welcome-page-container in each gate; the dark
   // tile is 16% of the dark icon colour (rgba(143, 184, 238, 0.16) for the blue, as before the tokens).
   const TILES: [string, string, string, string, string][] = [
      ["repository-icon", "blue", "#e6effa", "#2f6fb5", "#8fb8ee"],
      ["datetime-field-icon", "green", "#e3f3ea", "#2e8b57", "#7fd1a0"],
      ["pinboard-icon", "violet", "#efe8f9", "#8a5cc2", "#c3a3ee"],
   ];
   let rules: { selectors: string[], body: string }[];

   beforeAll(() => {
      rules = compiledWelcome();
   }, 60000);

   const find = (sel: string) => {
      const found = rules.filter(r => r.selectors.length === 1 && r.selectors[0] === sel);

      expect(found.length, sel).toBe(1);
      return found[0];
   };

   for(const [icon, hue, lightTile, lightIcon, darkIcon] of TILES) {
      it(`C21a-c: the .${icon} tile is 44px, radius 10, tinted; the icon takes its colour, in light and dark`, () => {
         const tile = `${GATE} ${CARDS} .landing-card__icon-wrap:has(.${icon})`;
         const light = find(tile);
         const bg = `--inet-welcome-tile-${hue}-bg`;
         const fg = `--inet-welcome-tile-${hue}-fg`;

         expect(valueOf(light.body, "width")).toBe("44px");
         expect(valueOf(light.body, "height")).toBe("44px");
         expect(valueOf(light.body, "border-radius")).toBe("10px");
         // the tile rule reads the tokens (no hex), in one rule for both shells
         expect(valueOf(light.body, "background-color")).toBe(`var(${bg})`);
         expect(valueOf(light.body, "color")).toBe(`var(${fg})`);
         expect(valueOf(find(`${tile} .${icon}`).body, "color")).toBe(`var(${fg})`);

         // light token values
         const lightTokens = find(`${GATE} .welcome-page-container`);

         expect(lc(valueOf(lightTokens.body, bg))).toBe(lightTile);
         expect(lc(valueOf(lightTokens.body, fg))).toBe(lightIcon);

         // dark token values: the icon colour, and the tile as 16% of it over the card surface
         const darkTokens = find(`${DARK_GATE} .welcome-page-container`);

         expect(lc(valueOf(darkTokens.body, fg))).toBe(darkIcon);
         expect(valueOf(darkTokens.body, bg)).toBe(`color-mix(in srgb, var(${fg}) 16%, transparent)`);
         // the dark token rule has one more :host-context, so it wins over the light one; the tile rule beats the one-class base
         wins(`${DARK_GATE} .welcome-page-container`, `${GATE} .welcome-page-container`);
         wins(`${GATE} ${CARDS} .landing-card__icon-wrap:has(.${icon}) .${icon}`, ".landing-card__icon-wrap");
      });
   }

   it("C21c: every tile rule chains at most two :host-context() calls, and the dark gate is not themed", () => {
      const tileRules = rules.filter(r => r.selectors.some(s => s.includes("host-context(body.viz-shell)")));

      for(const r of tileRules) {
         expect((r.selectors[0].match(/:host-context\(/g) ?? []).length, r.selectors[0]).toBe(2);
      }

      // dark values of criterion 21: one token rule (the icon colours and the 16% tiles); no dark tile rules
      const dark = tileRules.filter(r => r.selectors[0].includes("html.shell-dark:not(.custom-theme)"));

      expect(dark.length).toBe(1);
      expect(dark.every(r => r.selectors[0].startsWith(DARK_GATE))).toBe(true);
   });

   it("C21e: tiles are chosen by icon class inside .welcome-page-container, never the Design row or the Pinboard empty state", () => {
      const gated = rules.filter(r => r.selectors.some(s => s.includes("host-context(body.viz-shell)")));
      // the two token rules, one per shell; every other gated rule is a tile rule
      const tokenRules = gated.filter(r => !r.selectors[0].includes(":has("));
      const tileRules = gated.filter(r => r.selectors[0].includes(":has("));

      expect(tokenRules.map(r => r.selectors[0])).toEqual([
         `${GATE} .welcome-page-container`,
         `${DARK_GATE} .welcome-page-container`,
      ]);
      expect(tileRules.length).toBe(TILES.length * 2);

      for(const r of tileRules) {
         const s = r.selectors[0];

         expect(s, s).toContain(".welcome-page-container .landing-cards:not(.landing-cards--designer) > .landing-card");
         expect(s, s).toMatch(/:has\(\.(repository-icon|datetime-field-icon|pinboard-icon)\)/);
         expect(s, s).not.toMatch(/nth-child|first-child|nth-of-type/);
         expect(s, s).not.toContain("landing-cards--designer)  ");
      }

      // the Pinboard empty state is another component's stylesheet and is not edited
      expect(read("app/portal/dashboard/landing/dashboard-landing.component.scss")).not.toContain("host-context");
      expect(read("app/portal/dashboard/landing/dashboard-landing.component.scss")).not.toContain("44px");
   });

   it("C21e: the base icon colour rule (one class) is what the tile rules out-rank", () => {
      expect(rules.some(r => r.selectors.join() === ".landing-card__icon-wrap"
         && valueOf(r.body, "color") === "var(--inet-icon-color)")).toBe(true);
   });
});

describe("Composer left panel tab bar (Bug #84837)", () => {
   const COMPOSER = `${GATE84646} :is(.composer-body, .binding-editor, .object-wizard-pane):not(.modal *)`;

   it("B4a: the bar's background is the panel colour in both shells (the list at .composer-bottom-tabs is unchanged)", () => {
      // the modern bar reads the Composer side-panel token ...
      const bar = read("app/composer/gui/composer-main.component.scss");
      const rule = bar.slice(bar.indexOf(".component-pane-container > .composer-tab-content > ul {"));

      expect(rule.slice(0, rule.indexOf("}")))
         .toContain("background-color: var(--inet-composer-side-panel-bg-color, var(--inet-shell-surface-default));");
      // ... which .composer-body (the bar's ancestor) sets to the default surface: white light, #252428 dark
      expect(lc(valueOf(oneRule(COMPOSER).body, "--inet-composer-side-panel-bg-color")))
         .toBe("var(--inet-shell-surface-default)");
      expect(read("scss/_shell-dark.scss")).toMatch(/--inet-shell-surface-default:\s*#\{\$dark-surface-default\}/i);
   }, 60000);
});

describe("chrome nested in dashboard content (Bug #84908 follow-up)", () => {
   const CHROME = ":where(.viewer-format-pane, .mini-toolbar)";

   it("the viewer Format panel and the mini toolbar take the cool bases back, after the derived tokens", () => {
      const rule = rulesOf(compiledGlobal()).find(r => r.selectors.some(s => s.endsWith(` ${CHROME}`)
         && s.includes(":has(> body.viz-shell)")));

      expect(rule, "the chrome rule").toBeDefined();
      // the cascade takes the last declaration in a rule
      const last = (token: string) => [...rule!.body.matchAll(new RegExp(`${token}:\\s*([^;]+);`, "g"))].pop()?.[1];

      expect(lc(last("--inet-shell-surface-subtle"))).toBe("#edeff3");
      expect(lc(last("--inet-text-color"))).toBe("#313439");
      // the pin's warm literals come first in the rule; the cool bases come after and win
      expect(rule!.body.lastIndexOf("--inet-shell-surface-subtle"))
         .toBeGreaterThan(rule!.body.indexOf("--inet-portal-side-panel-bg-color"));
   }, 60000);
});

describe("phone viewer toolbars (modern look)", () => {
   const GATE_PHONE = ":where(:root:not(.custom-theme)) body.viz-shell";

   it("the phone buttons are 44px rounded chips and every phone rule is modern-only", () => {
      const rules = rulesOf(compiledGlobal()).filter(r => r.selectors.some(s => s.includes(".viewer-toolbar.mobile")));
      const button = rules.find(r => valueOf(r.body, "width") === "44px");

      expect(button, "the 44px button rule").toBeDefined();
      expect(valueOf(button!.body, "height")).toBe("44px");
      expect(valueOf(button!.body, "border-radius")).toBe("var(--inet-radius-lg)");

      // the rules that name the phone toolbar here are all gated: Classic and custom themes keep today's look
      rules.flatMap(r => r.selectors).map(s => s.replace(/^@media[^{]*\{\s*/, "")).forEach(s => {
         expect(s.startsWith(GATE_PHONE), s).toBe(true);
      });
   }, 60000);

   it("the entrance is a short fade and slide, off for reduced motion; the band height is declared once with a fallback in the component", () => {
      const css = compiledGlobal();
      const enter = rulesOf(css).find(r => valueOf(r.body, "animation")?.startsWith("inet-mobile-toolbar-in"));

      expect(enter, "the entrance rule").toBeDefined();
      expect(valueOf(enter!.body, "animation")).toBe("inet-mobile-toolbar-in 160ms ease-out");
      expect(css).toMatch(/@media \(prefers-reduced-motion: reduce\)\s*\{[^@]*\.viewer-toolbar\.mobile \.mobile-toolbar\.btn-toolbar\s*\{\s*animation: none;/);

      const declaring = rulesOf(css).filter(r => valueOf(r.body, "--inet-viewer-toolbar-height-mobile") != null);

      expect(declaring.length).toBe(1);
      expect(valueOf(declaring[0].body, "--inet-viewer-toolbar-height-mobile")).toBe("52px");
      expect(read("app/vsobjects/viewer-app.component.scss"))
         .toContain("height: var(--inet-viewer-toolbar-height-mobile, 66px) !important;");
   }, 60000);
});
