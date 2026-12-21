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

/*
 * Source guard for the viewer toolbar's Back to dashboard control (#84760): while a component is
 * enlarged it is the one way back, in the right group before the bookmark, and not at the far left.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(__dirname, "viewer-app.component.html"), "utf-8").replace(/\r\n/g, "\n");

describe("viewer toolbar Back to dashboard control", () => {
   const left = html.indexOf("viewer-left-toolbar");
   const right = html.indexOf("viewer-right-toolbar");
   const button = html.indexOf("viewer-back-to-dashboard-button");
   const bookmark = html.indexOf("#bookmarkDropdownBtn");

   it("is a single button, in the right group and not the left one", () => {
      expect(html.match(/viewer-back-to-dashboard-button/g)).toHaveLength(1);
      expect(left).toBeGreaterThan(-1);
      expect(button).toBeGreaterThan(right);
   });

   it("sits immediately before the bookmark control", () => {
      expect(bookmark).toBeGreaterThan(button);
      const between = html.substring(button, bookmark);
      expect(between.match(/<button/g)).toHaveLength(1);
   });

   it("keeps the pill look, the shrink icon, the accessible name and the toolbar focus handling", () => {
      const at = html.substring(html.lastIndexOf("<button", button), html.indexOf("</button>", button));

      expect(at).toContain("*ngIf=\"isMaxModeBackShown()\"");
      expect(at).toContain("(click)=\"exitMaxMode()\"");
      expect(at).toContain("aria-label=\"_#(Back to dashboard) (Esc)\"");
      expect(at).toContain("title=\"_#(Back to dashboard) (Esc)\"");
      expect(at).toContain("contract-icon");
      expect(at).toContain("(vsToolbarButton)=\"onToolbarButtonFocus($event)\"");
      expect(at).toContain("_#(Back to dashboard)</span>");
   });

   // the strip's own Back button stays wherever this control is not drawn (#84760)
   it("tells the enlarged card's actions whether the toolbar draws the control", () => {
      const ts = readFileSync(join(__dirname, "viewer-app.component.ts"), "utf-8").replace(/\r\n/g, "\n");
      const body = ts.substring(ts.indexOf("isMaxModeBackShown(): boolean {"));
      const end = body.substring(0, body.indexOf("\n   }"));

      for(const term of ["!this.hideToolbar", "this.toolbarVisible", "!this.mobileDevice",
                         "!this.mobileToolbarVisible", "this.isMaxModeExitVisible()"])
      {
         expect(end).toContain(term);
      }

      expect(ts).toContain("this.contextProvider.maxModeBackInToolbar = () => this.isMaxModeBackShown();");
   });

   // #84827: the labelled pill pushed Undo, Redo, Edit, Refresh and Email off the left edge. The width
   // is measured (viewer-toolbar-fit.ts), so the styles hang off classes, not a media query.
   it("drops its label, and keeps its accessible name, in the first compact step", () => {
      const scss = readFileSync(join(__dirname, "viewer-app.component.scss"), "utf-8").replace(/\r\n/g, "\n");
      const step = scss.substring(scss.indexOf(".viewer-toolbar-compact-1 {"),
                                  scss.indexOf(".viewer-toolbar-compact-2 {"));

      expect(scss).not.toContain("max-width: 479.98px");
      expect(step).toMatch(/\.viewer-back-to-dashboard-label\s*\{\s*display:\s*none;/);
      expect(step).toContain("width: 26px;");
      // the name comes from the button, not from the hidden label
      expect(html).toContain("aria-label=\"_#(Back to dashboard) (Esc)\"");
      expect(html).toContain("title=\"_#(Back to dashboard) (Esc)\"");
   });

   it("never hides Full Screen while it is the way out of full screen", () => {
      const scss = readFileSync(join(__dirname, "viewer-app.component.scss"), "utf-8").replace(/\r\n/g, "\n");
      expect(scss).toContain(".viewer-full-screen-button:not(:has(.collapse-icon))");
   });
});
