/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
import { RichTitleDraft } from "./rich-title-draft";
import { draftFromPlain } from "./rich-title-draft-ops";
import { RichTitleRowPane } from "./rich-title-row-pane.component";

describe("RichTitleRowPane", () => {
   let comp: ComponentFixture<RichTitleRowPane>;
   let pane: RichTitleRowPane;
   let draft: RichTitleDraft;

   function create(): void {
      draft = draftFromPlain("Revenue");
      comp = TestBed.createComponent(RichTitleRowPane);
      pane = comp.componentInstance;
      pane.draft = draft;
      pane.row = 0;
      comp.detectChanges();
   }

   beforeEach(() => {
      TestBed.configureTestingModule({ imports: [RichTitleRowPane] });
   });

   afterEach(() => comp?.nativeElement.remove());

   it("shows the row band", () => {
      create();
      const band = comp.nativeElement.querySelector(".rich-title-scope");
      expect(band.querySelector(".rich-title-scope-title").textContent.trim())
         .toBe("_#(js:Row) 1");
      expect(band.querySelector(".rich-title-scope-note").textContent.trim())
         .toBe("_#(js:every cell in this row)");
   });

   it("nests Height under the Auto height check", () => {
      create();
      expect(comp.nativeElement.querySelector("#rich-title-row-height")).toBeNull();
      const auto: HTMLInputElement = comp.nativeElement.querySelector("#rich-title-row-auto");
      auto.checked = false;
      auto.dispatchEvent(new Event("change"));
      comp.detectChanges();
      const kids = auto.closest(".form-check").nextElementSibling;
      expect(kids.classList.contains("rich-title-kids")).toBe(true);
      expect(kids.querySelector("#rich-title-row-height")).not.toBeNull();
   });
});
