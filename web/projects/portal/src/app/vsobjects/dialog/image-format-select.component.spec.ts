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
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { ImageFormatSelectComponent } from "./image-format-select.component";

// Redmine #84570: the Save as Image footer has two outcome buttons. In the modern look the order is
// Cancel, SVG, PNG with PNG the primary and rightmost; the main look keeps SVG, PNG, Cancel.
describe("Save as Image footer", () => {
   let fixture: ComponentFixture<ImageFormatSelectComponent>;

   const buttons = (): string[] => Array.from<HTMLButtonElement>(
      fixture.nativeElement.querySelectorAll(".modal-footer button"))
      .map(b => b.textContent.trim().replace(/^_#\((.*)\)$/, "$1") + (b.classList.contains("btn-primary") ? "*" : ""));

   const render = (shell: boolean) => {
      document.body.classList.toggle("viz-shell", shell);
      fixture = TestBed.createComponent(ImageFormatSelectComponent);
      fixture.detectChanges();
   };

   beforeEach(() => TestBed.configureTestingModule({ imports: [ImageFormatSelectComponent] }));
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("modern look: Cancel, SVG, PNG with PNG the only primary", () => {
      render(true);
      expect(buttons()).toEqual(["Cancel", "SVG", "PNG*"]);
   });

   it("main look: SVG, PNG, Cancel as before", () => {
      render(false);
      expect(buttons()).toEqual(["SVG*", "PNG*", "Cancel"]);
   });

   it("each button still fires its output", () => {
      render(true);
      const comp = fixture.componentInstance;
      const commits: boolean[] = [];
      let cancels = 0;
      comp.onCommit.subscribe((svg: boolean) => commits.push(svg));
      comp.onCancel.subscribe(() => cancels++);
      Array.from<HTMLButtonElement>(fixture.nativeElement.querySelectorAll(".modal-footer button"))
         .forEach(b => b.click());
      expect(cancels).toBe(1);
      expect(commits).toEqual([true, false]);
   });
});
