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
const read = (file: string) => readFileSync(join(__dirname, file), "utf-8").replace(/\r\n/g, "\n");

/**
 * Source checks for the Schedule page look (#84939). The rendered footer, Dashboard and Name behaviour is
 * in schedule-task-editor.component.page-look.tl.spec.ts; these pin the scss rules a jsdom render cannot
 * compute (selectors under the modern gate, tokens, commented !important).
 */
describe("Schedule page look scss", () => {
   const list = read("schedule-task-list/schedule-task-list.component.scss");
   const editor = read("schedule-task-editor/schedule-task-editor.component.scss");
   const accordion = read("schedule-task-editor/actions/action-accordian/action-accordion.component.scss");
   const modernList = list.slice(list.indexOf(":host-context(.viz-shell) {\n  .portal-schedule-task-list {"));

   it("page tabs take the dialog underline style only under the modern gate", () => {
      const modern = editor.slice(editor.indexOf(":host-context(.viz-shell)"));

      expect(modern).toContain(".schedule-task-editor-shell__tabs");
      expect(modern).toContain("border-bottom: 2px solid transparent");
      expect(modern).toContain("border-bottom-color: var(--inet-nav-tabs-selected-border-color)");
      expect(modern).toContain("font-weight: 600");
      expect(modern).toContain("border-radius: var(--inet-radius-md)");
      // the main rules above the gate carry no tab restyle
      expect(editor.slice(0, editor.indexOf(":host-context(.viz-shell)"))).not.toContain("border-bottom-color");
   });

   it("the selected task row gets a 3px accent bar and weight 600 under the modern gate", () => {
      expect(modernList).toContain("tr.task-row--selected > td.select-container");
      expect(modernList).toContain("width: 3px");
      // #86386 criteria D10, 15b, 17b: the shared cue colour, the theme primary where the token is unset
      expect(modernList).toContain("background: var(--inet-table-selected-cue-color, var(--inet-primary-color))");
      expect(modernList).toMatch(
         /@media \(forced-colors: active\) \{\s+&:where\(:not\(:root\.custom-theme \*\)\)::before \{\s+background: Highlight;/);
      expect(modernList).toContain("td.tasks-container {\n        font-weight: 600;");
   });

   it("the header buttons are 30px / 13px / 500 with the radius token, the toggle at natural width", () => {
      expect(modernList).toContain("min-height: var(--inet-control-height-md)");
      expect(modernList).toContain("font-size: 13px");
      expect(modernList).toContain("font-weight: 500");
      expect(modernList).toContain("border-radius: var(--inet-radius-md)");
      expect(modernList).toMatch(/schedule-view-toggle__button \{\s+min-width: 0;\s+width: auto;/);
   });

   it("has no hard-coded fallback colour in the task list", () => {
      expect(list).not.toMatch(/#f6f4ed/i);
   });

   it("every remaining !important in the Schedule scss has a comment on the line above", () => {
      const files = [
         "schedule-task-list/schedule-task-list.component.scss",
         "schedule-task-editor/schedule-task-editor.component.scss",
         "schedule-task-editor/actions/task-action-pane.component.scss",
         "schedule-task-editor/conditions/task-condition-pane.component.scss",
         "schedule-task-editor/actions/action-accordian/action-accordion.component.scss",
         "schedule-task-editor/parameter-table/parameter-table.component.scss",
      ];

      for(const file of files) {
         const lines = read(file).split("\n");
         lines.forEach((line, i) => {
            if(line.includes("!important") && !line.trim().startsWith("//")) {
               // a comment block (or the block's first rule) within the 10 lines above, or a shared note above a group
               const above = lines.slice(Math.max(0, i - 10), i).join("\n");
               expect(above, `${file}:${i + 1} !important without a comment`).toContain("//");
            }
         });
      }
   });

   it("the accordion headings take the flat caption under the modern gate", () => {
      const modern = accordion.slice(accordion.indexOf(":host-context(.viz-shell)"));

      expect(modern).toContain("font-size: 11px");
      expect(modern).toContain("letter-spacing: .06em");
      expect(modern).toContain("text-transform: uppercase");
      expect(modern).toContain("color: var(--inet-text-muted-color)");
   });

   it("A1d: at 480px and narrower a footer reason takes its own full-width first line", () => {
      const css = readFileSync(join(__dirname, "../../../scss/_bootstrap-override.scss"), "utf-8")
         .replace(/\r\n/g, "\n");
      const footer = css.slice(css.indexOf(".viz-shell .schedule-page-footer {"));
      const media = footer.slice(footer.indexOf("@media (max-width: 480px)"));

      expect(media.slice(0, media.indexOf("\n  }\n"))).toMatch(
         /> \.dialog-footer-reason:not\(:empty\) \{\s*flex: 0 0 100%;\s*order: -1;/);
   });
});
