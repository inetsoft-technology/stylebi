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
import { By } from "@angular/platform-browser";
import { ColorEditor } from "../../../widget/color-picker/color-editor.component";
import { RichTitleColorField } from "./rich-title-color-field.component";

describe("RichTitleColorField", () => {
   let comp: ComponentFixture<RichTitleColorField>;
   let emitted: (string | null)[];

   function create(color: string | null): void {
      comp = TestBed.createComponent(RichTitleColorField);
      comp.componentInstance.color = color;
      comp.componentInstance.nullLabel = "_#(js:Inherit)";
      emitted = [];
      comp.componentInstance.colorChange.subscribe(c => emitted.push(c));
      comp.detectChanges();
   }

   beforeEach(() => {
      TestBed.configureTestingModule({ imports: [RichTitleColorField] });
   });

   it("choosing the null option emits null", () => {
      create("#336699");
      const select: HTMLSelectElement = comp.nativeElement.querySelector("select");
      expect(Array.from(select.options).map(o => o.textContent.trim()))
         .toEqual(["_#(js:Inherit)", "_#(js:Colour)"]);
      select.value = "none";
      select.dispatchEvent(new Event("change"));
      expect(emitted).toEqual([null]);
   });

   it("emits the colour the editor picks", () => {
      create("#336699");
      comp.debugElement.query(By.directive(ColorEditor)).componentInstance
         .colorChange.emit("tone:accent");
      expect(emitted).toEqual(["tone:accent"]);
   });

   it("shows no editor while the colour is null", () => {
      create(null);
      expect(comp.debugElement.query(By.directive(ColorEditor))).toBeNull();
   });
});
