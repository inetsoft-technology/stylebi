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
 * The Format tab header as a programmatic focus target (Bug #83489, criterion C8j / D24): the Text
 * tile moves the focus there after it switches to the Format tab. Modern look only.
 */
import { TestBed } from "@angular/core/testing";
import { DataEditorTabPane, SidebarTab } from "./data-editor-tab-pane.component";

describe("DataEditorTabPane focusFormatTab [#83489 C8j]", () => {
   afterEach(() => document.body.classList.remove("viz-shell"));

   function render(modern: boolean) {
      document.body.classList.toggle("viz-shell", modern);
      const fixture = TestBed.createComponent(DataEditorTabPane);
      fixture.detectChanges();
      const links = fixture.nativeElement.querySelectorAll("a.nav-link") as NodeListOf<HTMLElement>;
      return { fixture, format: links[1] };
   }

   it("C8j: focuses the Format tab header in the Modern look", () => {
      const { fixture, format } = render(true);
      expect(format.getAttribute("tabindex")).toBe("-1");
      document.body.appendChild(fixture.nativeElement);
      fixture.componentInstance.focusFormatTab();
      expect(document.activeElement).toBe(format);
      fixture.nativeElement.remove();
   });

   it("C8j: the Classic look keeps its markup, no tabindex, and takes no focus", () => {
      const { fixture, format } = render(false);
      expect(format.hasAttribute("tabindex")).toBe(false);
      document.body.appendChild(fixture.nativeElement);
      fixture.componentInstance.focusFormatTab();
      expect(document.activeElement).not.toBe(format);
      fixture.nativeElement.remove();
   });
});

describe("DataEditorTabPane unavailable Format tab [#85041]", () => {
   afterEach(() => document.body.classList.remove("viz-shell"));

   function render(modern: boolean, disabled: boolean) {
      document.body.classList.toggle("viz-shell", modern);
      const fixture = TestBed.createComponent(DataEditorTabPane);
      fixture.componentRef.setInput("formatPaneDisabled", disabled);
      const switched: SidebarTab[] = [];
      fixture.componentInstance.onSwitchTab.subscribe(tab => switched.push(tab));
      fixture.detectChanges();
      const links = fixture.nativeElement.querySelectorAll("a.nav-link") as NodeListOf<HTMLElement>;
      return { fixture, data: links[0], format: links[1], switched };
   }

   it("is inert and says so in the Modern look", () => {
      const { fixture, format, switched } = render(true, true);
      expect(format.getAttribute("aria-disabled")).toBe("true");
      format.click();
      expect(switched).toEqual([]);
      expect(fixture.componentInstance.selectedTab).toBe(SidebarTab.BINDING_TREE);
   });

   it("leaves the Data Source tab usable while it is inert", () => {
      const { data, switched } = render(true, true);
      data.click();
      expect(switched).toEqual([SidebarTab.BINDING_TREE]);
   });

   it("switches when the pane is available, with no aria-disabled", () => {
      const { format, switched } = render(true, false);
      expect(format.hasAttribute("aria-disabled")).toBe(false);
      format.click();
      expect(switched).toEqual([SidebarTab.FORMAT_PANE]);
   });

   it("keeps the Classic markup and click", () => {
      const { format, switched } = render(false, true);
      expect(format.hasAttribute("aria-disabled")).toBe(false);
      format.click();
      expect(switched).toEqual([SidebarTab.FORMAT_PANE]);
   });
});
