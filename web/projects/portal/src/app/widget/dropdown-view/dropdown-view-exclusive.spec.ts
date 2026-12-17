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

/**
 * Bug #84145, opening a dropdown-view must close the other open dropdowns. Its trigger wrapper
 * blocks mouse events, so the open dropdown's document mousedown listener never sees the click.
 * These specs render real dropdown-views (no mocks) and fire real mouse event sequences.
 */

import { Component } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { FixedDropdownDirective } from "../fixed-dropdown/fixed-dropdown.directive";
import { DropdownView } from "./dropdown-view.component";

@Component({
   selector: "dropdown-view-exclusive-host",
   imports: [DropdownView, FixedDropdownDirective],
   template: `
     <dropdown-view class="font-view" label="Font">
       <div class="font-pane">font</div>
     </dropdown-view>
     <dropdown-view class="format-view" label="Format" [zIndex]="1039">
       <div class="format-pane">format</div>
     </dropdown-view>
     <button class="plain-toggle" type="button" [fixedDropdown]="plainMenu">Plain</button>
     <ng-template #plainMenu>
       <div class="plain-pane">plain</div>
     </ng-template>
     <button class="parent-toggle" type="button" [fixedDropdown]="parentMenu"
             [autoClose]="false">Parent</button>
     <ng-template #parentMenu>
       <div class="parent-pane">
         <dropdown-view class="nested-view" label="Nested">
           <div class="nested-pane">nested</div>
         </dropdown-view>
       </div>
     </ng-template>
   `
})
class ExclusiveHost {
}

const tick = (ms: number = 0) => new Promise<void>((resolve) => setTimeout(resolve, ms));

describe("DropdownView closes other open dropdowns (Bug #84145)", () => {
   let fixture: ComponentFixture<ExclusiveHost>;

   function pane(cls: string): Element {
      return document.body.querySelector("." + cls);
   }

   // a real mouse press on the element: mousedown, mouseup, click
   async function press(selector: string): Promise<void> {
      const el = document.body.querySelector(selector) as HTMLElement;

      for(const type of ["mousedown", "mouseup", "click"]) {
         el.dispatchEvent(new MouseEvent(type, { bubbles: true, cancelable: true, button: 0 }));
      }

      fixture.detectChanges();
      await tick(10);
      fixture.detectChanges();
   }

   const trigger = (view: string) => `.${view} button.dropdown-button`;

   beforeEach(() => {
      TestBed.configureTestingModule({ imports: [ExclusiveHost] });
      fixture = TestBed.createComponent(ExclusiveHost);
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
   });

   afterEach(() => {
      fixture.destroy();
      document.body.querySelectorAll("fixed-dropdown").forEach((e) => e.remove());
      fixture.nativeElement.remove();
   });

   it("closes an open dropdown-view when another dropdown-view is opened", async () => {
      await press(trigger("font-view"));
      expect(pane("font-pane")).not.toBeNull();

      await press(trigger("format-view"));
      expect(pane("format-pane")).not.toBeNull();
      expect(pane("font-pane")).toBeNull();

      // and back the other way
      await press(trigger("font-view"));
      expect(pane("font-pane")).not.toBeNull();
      expect(pane("format-pane")).toBeNull();
   });

   it("closes an open plain fixedDropdown when a dropdown-view is opened", async () => {
      await press(".plain-toggle");
      expect(pane("plain-pane")).not.toBeNull();

      await press(trigger("format-view"));
      expect(pane("format-pane")).not.toBeNull();
      expect(pane("plain-pane")).toBeNull();
   });

   it("still closes a dropdown-view when a plain fixedDropdown is opened", async () => {
      await press(trigger("font-view"));
      await press(".plain-toggle");
      expect(pane("plain-pane")).not.toBeNull();
      expect(pane("font-pane")).toBeNull();
   });

   it("toggles the same dropdown-view closed on a second press", async () => {
      await press(trigger("font-view"));
      expect(pane("font-pane")).not.toBeNull();

      await press(trigger("font-view"));
      expect(pane("font-pane")).toBeNull();
   });

   it("keeps the parent popup open when a dropdown-view nested in it is opened", async () => {
      await press(".parent-toggle");
      expect(pane("parent-pane")).not.toBeNull();

      await press(".nested-view button.dropdown-button");
      expect(pane("nested-pane")).not.toBeNull();
      expect(pane("parent-pane")).not.toBeNull();
   });

   it("closes an unrelated dropdown but keeps the parent when opening the nested one",
      async () => {
         await press(".plain-toggle");
         await press(".parent-toggle");
         expect(pane("plain-pane")).toBeNull();
         expect(pane("parent-pane")).not.toBeNull();

         await press(".nested-view button.dropdown-button");
         expect(pane("nested-pane")).not.toBeNull();
         expect(pane("parent-pane")).not.toBeNull();
      });
});
