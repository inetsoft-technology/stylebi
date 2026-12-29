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

/**
 * PhysicalGraphPane — display: the physical view's Zoom menu (Feature #80673, PR19b, R6 of owner memo r2).
 *
 * Renders the real component with its zoom toolbar button; the menu is that button's fixedDropdown
 * template. The service that opens it is mocked, so the template is stamped here, as the dropdown would.
 * The network graph, join-edit pane and loading pane are not under test: the component's imports are
 * narrowed to the dropdown directive and unknown elements are allowed.
 *
 *   - only the selected level carries aria-current="true", .selected and so the check cue
 *     (.zoom-option.selected); the other levels carry .zoom-option alone; Zoom In and Zoom Out neither
 *   - a scale no level matches marks nothing
 *   - every item is a flex row of the gutter and its label (R1), checked against the compiled global rules
 */

import { NO_ERRORS_SCHEMA } from "@angular/core";
import { HttpClient } from "@angular/common/http";
import { By } from "@angular/platform-browser";
import { fireEvent, render } from "@testing-library/angular";
import { installZoomMenuCss, mountInFixedDropdown, zoomItemLayoutFailures } from "../../../../../../../scss/zoom-menu.test-helpers";
import { ZoomOptions } from "../../../../../../vsobjects/model/layout/zoom-options";
import { FixedDropdownDirective } from "../../../../../../widget/fixed-dropdown/fixed-dropdown.directive";
import { FixedDropdownService } from "../../../../../../widget/fixed-dropdown/fixed-dropdown.service";
import { DebounceService } from "../../../../../../widget/services/debounce.service";
import { DataPhysicalModelService } from "../../../../services/data-physical-model.service";
import { PhysicalGraphPane } from "./physical-graph-pane.component";
import {
   createMockDebounceService,
   createMockHttpClient,
   createMockPhysicalModelService,
   makeJoinGraphModel,
} from "./physical-graph-pane.component.test-helpers";

// removes the stamped menu after each test, also when an assertion failed
let cleanup: () => void = null;

afterEach(() => {
   cleanup?.();
   cleanup = null;
   vi.restoreAllMocks();
});

async function renderPane(scale: number) {
   const result = await render(PhysicalGraphPane, {
      componentInputs: { physicalView: "v", datasource: "ds", runtimeId: "rt", selectedGraphModels: [] },
      componentImports: [FixedDropdownDirective],
      providers: [
         // the graph POST answers with a graph model that is not in join edit, so the zoom button shows
         { provide: HttpClient, useValue: createMockHttpClient({ postResponse: makeJoinGraphModel({ joinEdit: false }) }) },
         { provide: DebounceService, useValue: createMockDebounceService(false) },
         { provide: DataPhysicalModelService, useValue: createMockPhysicalModelService() },
         { provide: FixedDropdownService, useValue: { open: vi.fn() } },
      ],
      schemas: [NO_ERRORS_SCHEMA],
   });

   const comp = result.fixture.componentInstance as PhysicalGraphPane;
   comp.scale = scale;
   result.fixture.detectChanges();

   const zoomButton = result.fixture.debugElement.queryAll(By.directive(FixedDropdownDirective))
      .find(de => de.nativeElement.querySelector(".zoom-in-icon"));
   expect(zoomButton, "the zoom toolbar button").toBeTruthy();

   const view = zoomButton.injector.get(FixedDropdownDirective).fixedDropdown.createEmbeddedView({});
   // destroyed after the test even if the menu check below fails
   cleanup = () => view.destroy();
   view.detectChanges();
   const menu = (view.rootNodes as Node[]).find((n): n is HTMLElement =>
      n instanceof HTMLElement && n.classList.contains("zoom-menu"));
   expect(menu, "the zoom menu").toBeTruthy();
   // the template is stamped detached; computed styles need it in the document
   const unmount = mountInFixedDropdown(menu);

   const items = Array.from(menu.querySelectorAll(".dropdown-item")) as HTMLElement[];
   cleanup = () => {
      unmount();
      view.destroy();
   };

   return { comp, items };
}

const label = (el: HTMLElement) => el.textContent.trim();

describe("PhysicalGraphPane — display: the Zoom menu's selected cue (PR19b)", () => {
   it("marks only the current level, with aria-current and the cue classes", async () => {
      const { items } = await renderPane(ZoomOptions.ZOOM_100);

      expect(items.map(label)).toEqual(["_#(Zoom In)", "_#(Zoom Out)", "40%", "60%", "100%", "140%", "160%"]);

      // aria-current on the selected level only, with the value "true"
      expect(items.filter(el => el.hasAttribute("aria-current")).map(label)).toEqual(["100%"]);
      expect(items.find(el => label(el) === "100%").getAttribute("aria-current")).toBe("true");

      // the cue: .zoom-option on every level, .selected on the current one; the glyph rule draws on both
      expect(items.filter(el => el.classList.contains("zoom-option")).map(label))
         .toEqual(["40%", "60%", "100%", "140%", "160%"]);
      expect(items.filter(el => el.matches(".zoom-option.selected")).map(label)).toEqual(["100%"]);
      expect(items.filter(el => el.classList.contains("selected")).map(label)).toEqual(["100%"]);

      // Zoom In and Zoom Out are commands: no cue, no aria-current
      for(const command of items.slice(0, 2)) {
         expect(command.classList.contains("zoom-option"), label(command)).toBe(false);
         expect(command.hasAttribute("aria-current"), label(command)).toBe(false);
      }

      // #85747 K4: commands are menu items, the levels announce which is checked
      expect(items.map(el => el.getAttribute("role")))
         .toEqual(["menuitem", "menuitem", ...Array(5).fill("menuitemradio")]);
      expect(items.filter(el => el.getAttribute("aria-checked") === "true").map(label)).toEqual(["100%"]);
   });

   it("moves the mark with the scale", async () => {
      const { items } = await renderPane(ZoomOptions.ZOOM_40);

      expect(items.filter(el => el.hasAttribute("aria-current")).map(label)).toEqual(["40%"]);
      expect(items.filter(el => el.matches(".zoom-option.selected")).map(label)).toEqual(["40%"]);
   });

   it("marks no level when the scale matches none", async () => {
      const { items } = await renderPane(1.2);

      expect(items.length).toBe(7);
      expect(items.filter(el => el.hasAttribute("aria-current"))).toEqual([]);
      expect(items.filter(el => el.classList.contains("selected"))).toEqual([]);
   });

   // R1 (owner memo r2): every item, selected or not, is a flex row of the gutter and its label
   it("lays every item out as a flex row of the gutter and the label", async () => {
      const removeCss = installZoomMenuCss();

      try {
         const { items } = await renderPane(ZoomOptions.ZOOM_100);
         expect(items.length).toBe(7);
         const fails = zoomItemLayoutFailures(items);
         expect(fails, fails.join("\n")).toEqual([]);
      }
      finally {
         removeCss();
      }
   }, 60000);
});

// #85747 K4: keyboard in the Zoom menu
describe("PhysicalGraphPane - Zoom menu keyboard (#85747)", () => {
   it("[K4] wraps with Up and Down, jumps with Home and End, and Escape refocuses the button", async () => {
      const { comp, items } = await renderPane(ZoomOptions.ZOOM_100);
      (comp as any).menu = { nativeElement: items[0].closest(".zoom-menu") };
      const trigger = document.body.appendChild(document.createElement("button"));
      const dropdown = { close: vi.fn() } as any;
      const press = (from: HTMLElement, key: string) => {
         from.focus();
         comp.onMenuKeydown({ key, target: from, preventDefault: vi.fn(), stopPropagation: vi.fn() } as any,
            dropdown, trigger);
         return label(document.activeElement as HTMLElement);
      };
      // the first item, Zoom In, is disabled at no scale here; 100% leaves both commands enabled
      const first = items[0];
      const last = items[items.length - 1];

      expect(press(last, "ArrowDown")).toBe(label(first));
      expect(press(first, "ArrowUp")).toBe(label(last));
      expect(press(last, "Home")).toBe(label(first));
      expect(press(first, "End")).toBe(label(last));
      expect(dropdown.close).not.toHaveBeenCalled();

      first.focus();
      comp.onMenuKeydown({ key: "Escape", target: first, preventDefault: vi.fn(),
         stopPropagation: vi.fn() } as any, dropdown, trigger);

      expect(document.activeElement).toBe(trigger);
      expect(dropdown.close).toHaveBeenCalledTimes(1);
      trigger.remove();
   });
});

// #85747: the two menu buttons after a mouse open and close (Classic, where the flag is not reset)
describe("PhysicalGraphPane - menu buttons and the keyboard (#85747)", () => {
   async function renderZoomButton() {
      const open = vi.fn(() => ({
         closed: false, close: () => true, closeEvent: { subscribe: () => ({ unsubscribe: () => {} }) }
      }));
      const { fixture } = await render(PhysicalGraphPane, {
         componentInputs: { physicalView: "v", datasource: "ds", runtimeId: "rt", selectedGraphModels: [] },
         componentImports: [FixedDropdownDirective],
         providers: [
            { provide: HttpClient, useValue: createMockHttpClient({ postResponse: makeJoinGraphModel({ joinEdit: false }) }) },
            { provide: DebounceService, useValue: createMockDebounceService(false) },
            { provide: DataPhysicalModelService, useValue: createMockPhysicalModelService() },
            { provide: FixedDropdownService, useValue: { open } },
         ],
         schemas: [NO_ERRORS_SCHEMA],
      });
      fixture.detectChanges();
      const button = fixture.nativeElement.querySelector(".zoom-in-icon").closest("button") as HTMLButtonElement;
      const click = (detail: number) => {
         if(detail) {
            fireEvent.mouseDown(button);
         }

         fireEvent.click(button, { detail });
         fixture.detectChanges();
      };

      return { open, button, click, fixture };
   }

   it("[K4] Enter or Space opens the menu after the mouse opened and closed it, and closes an open one", async () => {
      const { open, button, click } = await renderZoomButton();

      click(1);
      click(1);
      expect(button.getAttribute("aria-expanded")).toBe("false");

      click(0);
      expect(open).toHaveBeenCalledTimes(2);
      expect(button.getAttribute("aria-expanded")).toBe("true");

      click(0);
      expect(open).toHaveBeenCalledTimes(2);
      expect(button.getAttribute("aria-expanded")).toBe("false");
   });

   it("[K4] Tab from the button closes a menu opened with the mouse", async () => {
      const { button, click, fixture } = await renderZoomButton();

      click(1);
      fireEvent.keyDown(button, { key: "Tab" });
      fixture.detectChanges();

      expect(button.getAttribute("aria-expanded")).toBe("false");
   });
});
