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
import { Component } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { ResponsiveTabsComponent } from "./responsive-tabs.component";
import { GuiTool } from "../../common/util/gui-tool";

@Component({
   selector: "tabs-host",
   standalone: true,
   imports: [ResponsiveTabsComponent],
   template: `<responsive-tabs [tabs]="tabs" [(selectedIndex)]="selected"></responsive-tabs>`
})
class TabsHost {
   tabs = ["One", "Two", "Three", "Four"];
   selected = 1;
}

// Bug #84830: the Pinboard and Custom tab row is a tab set in the modern look
describe("ResponsiveTabsComponent keyboard (Bug #84830)", () => {
   let fixture: ComponentFixture<TabsHost>;

   function setup(modern: boolean) {
      vi.spyOn(GuiTool, "isVizShell").mockReturnValue(modern);
      fixture = TestBed.createComponent(TabsHost);
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
   }

   afterEach(() => {
      fixture?.destroy();
      vi.restoreAllMocks();
      TestBed.resetTestingModule();
   });

   const tabs = () =>
      Array.from(fixture.nativeElement.querySelectorAll("li.tab")) as HTMLElement[];
   const press = (key: string) => {
      const event = new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true });
      (document.activeElement as HTMLElement).dispatchEvent(event);
      fixture.detectChanges();
      return event;
   };

   beforeEach(() => TestBed.configureTestingModule({ imports: [TabsHost] }));

   it("gives the tab row the tab roles, with the selected tab the one Tab stop", () => {
      setup(true);
      const ul = fixture.nativeElement.querySelector("ul.tabs") as HTMLElement;
      expect(ul.getAttribute("role")).toBe("tablist");
      expect(tabs().map(t => t.getAttribute("role"))).toEqual(["tab", "tab", "tab", "tab"]);
      expect(tabs().map(t => t.getAttribute("aria-selected")))
         .toEqual(["false", "true", "false", "false"]);
      expect(tabs().map(t => t.getAttribute("tabindex"))).toEqual(["-1", "0", "-1", "-1"]);
   });

   it("keeps Classic markup: no roles, no tabindex", () => {
      setup(false);
      const ul = fixture.nativeElement.querySelector("ul.tabs") as HTMLElement;
      expect(ul.hasAttribute("role")).toBe(false);
      tabs().forEach(t => {
         expect(t.hasAttribute("role")).toBe(false);
         expect(t.hasAttribute("tabindex")).toBe(false);
         expect(t.hasAttribute("aria-selected")).toBe(false);
      });
   });

   it("moves focus with Left, Right, Home and End, with no wrap, and selects nothing", () => {
      setup(true);
      tabs()[1].focus();
      press("ArrowRight");
      expect(document.activeElement).toBe(tabs()[2]);
      press("End");
      expect(document.activeElement).toBe(tabs()[3]);
      press("ArrowRight");
      expect(document.activeElement).toBe(tabs()[3]);
      press("Home");
      expect(document.activeElement).toBe(tabs()[0]);
      press("ArrowLeft");
      expect(document.activeElement).toBe(tabs()[0]);
      expect(fixture.componentInstance.selected).toBe(1);
      // the focused tab holds the Tab stop while focus is in the row
      expect(tabs().map(t => t.getAttribute("tabindex"))).toEqual(["0", "-1", "-1", "-1"]);
   });

   it("selects the focused tab with Enter or Space", () => {
      setup(true);
      tabs()[1].focus();
      press("ArrowRight");
      const space = press(" ");
      expect(space.defaultPrevented).toBe(true);
      expect(fixture.componentInstance.selected).toBe(2);
      press("ArrowLeft");
      press("Enter");
      expect(fixture.componentInstance.selected).toBe(1);
      expect(tabs()[1].getAttribute("aria-selected")).toBe("true");
   });

   it("ignores the keys in Classic", () => {
      setup(false);
      tabs()[1].focus();
      const event = press("ArrowRight");
      expect(event.defaultPrevented).toBe(false);
      expect(fixture.componentInstance.selected).toBe(1);
   });

   it("gives the more toggle the button role, a name and a Tab stop outside the tab roles", () => {
      setup(true);
      const tabsComp = fixture.debugElement.children[0].componentInstance as ResponsiveTabsComponent;
      tabsComp.firstTabDropdownIndex = 2;
      fixture.detectChanges();
      expect(tabs().filter(t => t.getAttribute("role") === "tab").length).toBe(2);
      const more = fixture.nativeElement.querySelector("a.menu-horizontal-icon") as HTMLElement;
      expect(more.getAttribute("role")).toBe("button");
      expect(more.getAttribute("tabindex")).toBe("0");
      expect(more.getAttribute("aria-haspopup")).toBe("menu");
      expect(more.getAttribute("aria-expanded")).toBe("false");
      expect(more.getAttribute("aria-label")).toContain("More");
      expect(more.closest("li").getAttribute("role")).toBe("presentation");
      // Space on the toggle clicks it, as a button does
      const click = vi.fn();
      more.addEventListener("click", click);
      more.focus();
      const space = new KeyboardEvent("keydown", { key: " ", bubbles: true, cancelable: true });
      more.dispatchEvent(space);
      fixture.detectChanges();
      expect(space.defaultPrevented).toBe(true);
      expect(click).toHaveBeenCalledTimes(1);
      document.querySelectorAll("fixed-dropdown").forEach(e => e.remove());
   });

   it("keeps the more toggle as it was in Classic", () => {
      setup(false);
      const tabsComp = fixture.debugElement.children[0].componentInstance as ResponsiveTabsComponent;
      tabsComp.firstTabDropdownIndex = 2;
      fixture.detectChanges();
      const more = fixture.nativeElement.querySelector("a.menu-horizontal-icon") as HTMLElement;
      ["role", "tabindex", "aria-label", "aria-haspopup", "aria-expanded"]
         .forEach(a => expect(more.hasAttribute(a)).toBe(false));
   });
});
