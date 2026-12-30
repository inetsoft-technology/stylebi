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
import { LibraryEditorHeaderComponent } from "./library-editor-header.component";

describe("LibraryEditorHeaderComponent", () => {
   let fixture: ComponentFixture<LibraryEditorHeaderComponent>;

   function create(asset: any): HTMLElement {
      fixture = TestBed.createComponent(LibraryEditorHeaderComponent);
      fixture.componentInstance.asset = asset;
      fixture.detectChanges();
      return fixture.nativeElement;
   }

   const texts = (el: HTMLElement) =>
      Array.from(el.querySelectorAll("nav a, .lib-head-current")).map(e => e.textContent.trim());

   it("should show the path of a script and open the page or the tab from its links", () => {
      const el = create({ type: "script", label: "alpha" });
      const locations: string[] = [];
      fixture.componentInstance.navigate.subscribe(l => locations.push(l));
      expect(texts(el)).toEqual(["_#(js:Library)", "_#(js:Scripts)", "alpha"]);
      el.querySelectorAll<HTMLElement>("nav a").forEach(a => a.click());
      expect(locations).toEqual(["", "Scripts"]);
   });

   it("should show the folders of a saved table style, each with its location", () => {
      const el = create({ type: "tableStyle", label: "Clean", styleName: "Blue~Sub~Clean" });
      expect(texts(el)).toEqual(
         ["_#(js:Library)", "_#(js:Table Styles)", "Blue", "Sub", "Clean"]);
      expect(fixture.componentInstance.crumbs.map(c => c.location))
         .toEqual(["", "Table Styles", "Table Styles/Blue", "Table Styles/Blue/Sub", undefined]);
   });

   it("should show no folder for a new table style", () => {
      const el = create({ type: "tableStyle", label: "Untitled-1", newAsset: true,
         styleName: "Blue~Clean" });
      expect(texts(el)).toEqual(["_#(js:Library)", "_#(js:Table Styles)", "Untitled-1"]);
   });

   it("should ask to close from the close button", () => {
      const el = create({ type: "script", label: "alpha" });
      let closed = 0;
      fixture.componentInstance.close.subscribe(() => closed++);
      el.querySelector<HTMLElement>(".lib-head-close").click();
      expect(closed).toBe(1);
   });
});
