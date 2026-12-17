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
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const read = (name: string): string => readFileSync(join(__dirname, name), "utf-8").replace(/\r\n/g, "\n");

// the rule body opens at the first brace that is not a Sass interpolation (#{)
function opening(text: string, from: number): number {
   let i = text.indexOf("{", from);

   while(i > 0 && text[i - 1] === "#") {
      i = text.indexOf("{", i + 1);
   }

   return i;
}

// the index just after the brace that closes the one at `open`
function closing(text: string, open: number): number {
   let depth = 0;

   for(let i = open; i < text.length; i++) {
      if(text[i] === "{") {
         depth++;
      }
      else if(text[i] === "}" && --depth === 0) {
         return i + 1;
      }
   }

   return text.length;
}

// the body (between the braces) of the first rule whose selector line is `selector`
function body(text: string, selector: string): string {
   const start = text.indexOf(selector);
   expect(start, selector).toBeGreaterThan(-1);
   const open = opening(text, start);
   return text.slice(open + 1, closing(text, open) - 1);
}

/**
 * Bug #84400, modern look: a field's label stands above its box and the number stepper is one box.
 * The rules are source-guarded: computed styles need the compiled stylesheet in a real browser.
 */
describe("label above the box, modern shell (#84400)", () => {
   const override = read("_bootstrap-override.scss");
   const start = override.indexOf(" * Modern shell: label above the box (#84400)");
   const shell = override.slice(start, override.indexOf("/* comparable to when invalid feedback"));

   it("has the modern-shell block", () => {
      expect(start).toBeGreaterThan(-1);
      expect(shell.length).toBeGreaterThan(500);
   });

   it("criteria 1 and 2: the label is a 12px, 500, 1.4 line, not scaled, in the muted colour", () => {
      const label = body(shell, "#{$field-label-selector} {");

      expect(label).toMatch(/font-size: 12px;/);
      expect(label).toMatch(/font-weight: 500;/);
      expect(label).toMatch(/line-height: 1\.4;/);
      expect(label).toMatch(/text-transform: none;/);
      expect(label).toMatch(/color: var\(--inet-text-muted-color\);/);
      expect(label).toMatch(/transform: none;/);
      expect(label).toMatch(/padding: 0;/);
      expect(label).toMatch(/border: 0;/);
      expect(label).toMatch(/background: none;/);
      // no hard-coded colour
      expect(label).not.toMatch(/#[0-9a-f]{3,8}\b|rgba?\(/i);
   });

   it("criterion 2: the label chip pseudo-elements are not rendered", () => {
      expect(body(shell, "&::before,")).toMatch(/content: none;/);
   });

   it("criterion 1: the label lane is 16.8px plus the 4px gap, in the field's own top border", () => {
      expect(shell).toMatch(/\$field-label-offset: 20\.8px;/);
      expect(body(shell, ".form-floating:has(> label:not(.no-float-label)):not(.form-control):not(.list-group-item):not(#{$plain-label-host} .form-floating) {")).toMatch(/border-top: \$field-label-offset solid transparent;/);
      // the label stands in the lane, so its bottom is 4px above the box
      const label = body(shell, "#{$field-label-selector} {");

      expect(label).toMatch(/top: -\$field-label-offset;/);
      // the static position: the content edge, also inside a column with gutter padding
      expect(label).toMatch(/left: auto;/);
   });

   it("criterion 1: Banding / Max Rows / Layout labels and the Padding labels share the style", () => {
      const plain = body(shell, ".d-flex.flex-column > label.form-label,");

      expect(shell).toContain(".d-flex.flex-column > label.field-label-above {");
      expect(plain).toMatch(/order: -1;/);
      expect(plain).toMatch(/margin: 0 0 4px;/);
      expect(plain).toMatch(/font-size: 12px;/);
      expect(plain).toMatch(/font-weight: 500;/);
      expect(plain).toMatch(/color: var\(--inet-text-muted-color\);/);
   });

   it("keeps the start-time editor's own plain captions: no lane, no absolute label (Schedule dialog)", () => {
      // only the viewer dialog: the Schedule page's editor gets the normal modern label
      expect(shell).toContain('$plain-label-host: "simple-schedule-dialog w-start-time-editor";');
      expect(shell).toMatch(/\$field-label-selector: "\.form-floating:not\(#\{\$plain-label-host\} \.form-floating\) > label/);
   });

   it("lane only for a field that has a label; a card or combo trigger takes it as an outer margin", () => {
      expect(body(shell, ".form-floating.form-control:has(> label:not(.no-float-label)),"))
         .toMatch(/margin-top: \$field-label-offset;/);
      expect(shell).toContain(".form-floating.list-group-item:has(> label:not(.no-float-label)) {");
   });

   it("a column beside a labelled field without a field of its own drops by the lane", () => {
      const col = body(shell, '> :is(.col, [class*="col-"]):not(.form-floating):not(:has(> .form-floating, > * > .form-floating, .stepper-float-label > .stepper-float-label__text)) {');

      expect(col).toMatch(/margin-top: \$field-label-offset;/);
      expect(shell).toContain('.row:has(> :is(.col, [class*="col-"]) > .form-floating > label:not(.no-float-label))');
      // a column that is itself the field (.col.form-floating) is never a target; "col" is not matched loosely
      expect(shell).not.toContain('[class*="col"]');
   });

   it("a column that holds a .stepper-float-label (its own lane) is not dropped a second time", () => {
      expect(shell).toContain(", .stepper-float-label > .stepper-float-label__text)) {");
   });

   it("classic: the label rule keeps the base's descendant combinator (label at any depth)", () => {
      expect(override).toContain(":where(body:not(.viz-shell)) & label:not(.no-float-label) {");
      expect(override).not.toContain("& > label:not(.no-float-label) {\n    width: auto;");
   });

   it("the old margins that made room for the floating label are zero in the shell", () => {
      for(const f of ["../app/composer/dialog/vs/input-label-pane.component.scss",
         "../app/composer/dialog/vs/viewsheet-options-pane.component.scss"]) {
         expect(read(f)).toMatch(/:host-context\(body\.viz-shell\) [^{]*\.form-floating \{\s*margin-top: 0;/);
      }

      expect(read("../app/vsobjects/dialog/graph/chart-line-pane.component.scss"))
         .toMatch(/:host-context\(body\.viz-shell\) \.chart-line-pane__for-measures \{\s*margin-top: 0;/);
   });

   it("Project Forward's own label stands in the lane above its stepper, like the other labels", () => {
      const rule = body(shell, ".stepper-float-label:has(> .stepper-float-label__text) {");

      expect(rule).toMatch(/margin-top: \$field-label-offset;/);
      expect(body(rule, ".stepper-float-label__text {")).toMatch(/top: -\$field-label-offset;/);
      expect(body(rule, ".stepper-float-label__text {")).toMatch(/font-weight: 500;/);
   });

   it("chart line pane: side-by-side columns start at the same top and the colour button sits on the box", () => {
      const scss = read("../app/vsobjects/dialog/graph/chart-line-pane.component.scss");

      expect(scss).toMatch(/:host-context\(body\.viz-shell\) \.row\.shell-form-row--field \{\s*align-items: flex-start;/);
      expect(scss).toMatch(/:host-context\(body\.viz-shell\) \.line-combo-container \{\s*align-items: flex-end;/);
   });

   it("keeps a disabled field's label subtle", () => {
      const disabled = body(shell, ".form-floating > :disabled ~ label");

      expect(disabled).toMatch(/color: var\(--inet-text-subtle-color\);/);
   });

   it("criterion 7: the error text is a line in the flow, 4px under the box, 11px", () => {
      const error = body(shell, ".form-floating > span.invalid-feedback {");

      expect(error).toMatch(/position: static;/);
      expect(error).toMatch(/float: none;/);
      expect(error).toMatch(/margin: 4px 0 0;/);
      expect(error).toMatch(/font-size: var\(--inet-feedback-font-size\);/);
      // the existing error colour (the dark text token falls back to the danger token in light)
      expect(error).toMatch(/color: var\(--inet-dark-danger-text-color, var\(--inet-danger-color\)\);/);
   });

   it("criterion 6: 12px between fields in property windows and the docked Format pane", () => {
      const gap = body(shell, ".property-dialog-window .shell-form-row--field,");

      expect(shell).toContain("vs-formats-pane .shell-form-row--field,");
      expect(shell).toContain("formats-pane .shell-form-row--field {");
      expect(gap).toMatch(/margin-bottom: 12px;/);
      // the modal default stays the 16px of .shell-form-row--field
      expect(read("_themeable.scss")).toMatch(/\.shell-form-row--field \{\s*align-items: center;\s*margin-bottom: 1rem;/);
      expect(read("../app/binding/editor/formats-pane.component.scss")).toMatch(
         /\.shell-form-row--field \{\s*margin-bottom: 12px;/);
   });

   it("criterion 5: the radius add-on is hidden in the modern shell, so px shows once", () => {
      expect(body(shell, "radius-dropdown .input-group > .input-group-text {")).toMatch(/display: none;/);
   });

   it("criterion 11: every rule that floats or paints the classic label stays outside the modern shell", () => {
      const floating = override.slice(override.indexOf("/* overwrite bootstrap-float-label */"), start);
      const wrapped = ":where(body:not(.viz-shell))";

      // each of these selectors is only ever written behind the :where() wrapper
      for(const selector of ["> span.invalid-feedback {", "> span , ", "> *:not(:placeholder-shown) ~ label,",
         "> .form-select ~ label", ".form-control-sm:placeholder-shown:not(:focus) + * {"]) {
         const at = floating.indexOf(selector);
         expect(at, selector).toBeGreaterThan(-1);
         expect(floating.slice(floating.lastIndexOf("\n", at) + 1, at), selector).toMatch(
            new RegExp("^\\s*" + wrapped.replace(/[()]/g, "\\$&") + " &\\s*$"));
      }

      expect(floating).toContain(":where(body:not(.viz-shell)) .form-floating {");
      expect(floating).toContain(":where(body:not(.viz-shell)) .row {");
      expect(floating.match(/scale\(\.85\)/g)).toHaveLength(1);
   });

   it("criterion 11: the classic offsets of the date and dynamic-value labels apply to classic only", () => {
      expect(read("../app/widget/date-type-editor/date-picker.component.scss"))
         .toMatch(/:host-context\(body:not\(\.viz-shell\)\) \.row>\.form-floating>label \{\s*margin-left: -1\.25rem;/);
      expect(read("../app/widget/date-type-editor/dynamic-value-editor.component.scss"))
         .toMatch(/:host-context\(body:not\(\.viz-shell\)\) \.dynamic-value-editor-dropdown ::ng-deep \.month-year-row \.form-floating \{\s*label \{\s*margin-left: -8px;/);
   });
});

describe("number stepper, one box in the modern shell (#84400)", () => {
   const scss = read("../app/widget/number-stepper/number-stepper.component.scss");
   const marker = scss.indexOf("// ── Modern shell: one box (#84400)");
   const modern = scss.slice(marker);
   const SHELL = ":host-context(body.viz-shell)";

   it("keeps every new rule behind the modern-shell host context", () => {
      expect(marker).toBeGreaterThan(-1);

      // every rule opened in the modern section starts with the host context
      for(const line of modern.split("\n")) {
         if(/\{\s*$/.test(line) && !line.startsWith(" ") && !line.startsWith("//")) {
            expect(line, line).toMatch(/^:host-context\(body\.viz-shell/);
         }
      }
   });

   it("criterion 3: the host is the one 142 x 30 box with the only outer border", () => {
      const host = body(modern, `${SHELL} {`);
      const md = body(modern, `${SHELL}:not(.sm):not(.lg) {`);

      expect(host).toMatch(/box-sizing: border-box;/);
      expect(host).toMatch(/border: 1px solid var\(--inet-input-border-color\);/);
      expect(host).toMatch(/border-radius: var\(--inet-radius-md\);/);
      expect(host).toMatch(/overflow: hidden;/);
      expect(md).toMatch(/width: 142px;/);
      expect(md).toMatch(/height: var\(--inet-control-height-md\);/);
   });

   it("criterion 3: exactly two dividers, one on the inner side of each button, no border on the value", () => {
      expect(body(modern, ".ns-btn {")).toMatch(/border: 0;/);
      expect(body(modern, ".ns-btn:first-child {")).toMatch(/border-right: 1px solid var\(--inet-input-border-color\);/);
      expect(body(modern, ".ns-btn:last-child {")).toMatch(/border-left: 1px solid var\(--inet-input-border-color\);/);
      expect(body(modern, ".form-control {")).toMatch(/border: 0;/);
   });

   it("criterion 4: hover token, one primary border on focus, danger border, opacity once", () => {
      expect(body(modern, ".ns-btn:not(:disabled):hover {")).toMatch(/background: var\(--inet-ui-neutral-hover-bg-color\);/);
      expect(body(modern, `${SHELL}:focus-within {`)).toMatch(/border-color: var\(--inet-primary-color\);/);
      expect(body(modern, `${SHELL}.is-invalid {`)).toMatch(/border-color: var\(--inet-danger-color\);/);

      const disabled = body(modern, `${SHELL}.disabled {`);

      expect(disabled).toMatch(/opacity: var\(--inet-input-disabled-opacity\);/);
      expect(body(disabled, ".ns-btn,")).toMatch(/opacity: 1;/);
      expect(body(disabled, ".ns-btn.at-limit {")).toMatch(/opacity: 0\.6;/);
   });

   it("criterion 11: the classic block is the one of the epic base", () => {
      const start = scss.indexOf("\n:host-context(body.viz-classic) {");
      const classic = scss.slice(start, closing(scss, opening(scss, start)));

      expect(classic).toMatch(/\.ns-btn\s*\{\s*display: none;/);
      expect(classic).not.toContain("viz-shell");
      expect(scss.indexOf("\n:host-context(body.viz-classic) {")).toBeLessThan(marker);
   });
});
