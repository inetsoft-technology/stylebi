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
import { TestBed } from "@angular/core/testing";
import { MultiSelect } from "./multi-select.component";

describe("MultiSelect ids and popup state", () => {
   function create(): MultiSelect {
      const fixture = TestBed.createComponent(MultiSelect);
      fixture.componentInstance.items = ["a", "b"];
      fixture.componentInstance.selectedItems = [];
      fixture.detectChanges();
      return fixture.componentInstance;
   }

   afterEach(() => document.body.classList.remove("viz-shell"));

   it("modern: two instances never share a checkbox id", () => {
      document.body.classList.add("viz-shell");
      const a = create();
      const b = create();
      expect(a.itemId(0)).not.toEqual(b.itemId(0));
   });

   it("classic: ids stay item<i>", () => {
      const a = create();
      expect(a.itemId(1)).toEqual("item1");
   });

   it("modern trigger announces popup state, classic has no aria attributes", () => {
      const fixture = TestBed.createComponent(MultiSelect);
      fixture.detectChanges();
      const btn: HTMLElement = fixture.nativeElement.querySelector("button");
      expect(btn.hasAttribute("aria-haspopup")).toBe(false);
      expect(btn.hasAttribute("aria-expanded")).toBe(false);

      document.body.classList.add("viz-shell");
      fixture.detectChanges();
      expect(btn.getAttribute("aria-haspopup")).toBe("true");
      expect(btn.getAttribute("aria-expanded")).toBe("false");
      fixture.componentInstance.handleOpenChange(true);
      fixture.detectChanges();
      expect(btn.getAttribute("aria-expanded")).toBe("true");
   });
});
