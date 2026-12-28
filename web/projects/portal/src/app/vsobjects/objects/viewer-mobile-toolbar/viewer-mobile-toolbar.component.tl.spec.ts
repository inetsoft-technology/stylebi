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
 * ViewerMobileToolbarComponent — single pass
 *
 * Risk-first coverage:
 *   Group 1 [Risk 2] — hasMenuAction: correct boolean logic; wrong result hides the
 *                       sandwich menu button or shows it when it should not exist
 *   Group 2 [Risk 2] — showMobileSandwichDropdown: open/close toggle; wrong branch leaves
 *                       the overlay permanently open or permanently closed. Also pins down
 *                       the fix for the unresponsive mobile sandwich menu: the options must
 *                       not pin a z-index, or the menu sits below the paging control
 *   Group 4 [Risk 2] — disabled sandwich menu items (Bug #85042): aria-disabled, click does not
 *                       run the action, and the menu button still opens the menu afterwards
 *
 * Confirmed bugs: pinned zIndex 1000 put the menu below the mobile paging control (fixed)
 *
 *   Group 5 [Risk 2] — one "..." menu: the toolbar overflow and the assembly menu are merged,
 *                       each action once, none that already has a button in the row
 *
 * Out of scope:
 *   actions setter — trivially assigns _actions; no logic to contract-test
 *   null-actions guard — the template calls showingActions getter unconditionally regardless
 *     of whether actions is null; the component crashes before hasMenuAction is reached when
 *     actions is undefined; this is a template bug (not a test isolation issue)
 *   showingActions / moreActions getters — delegate entirely to static ToolbarActionsHandler
 *     methods; no logic owned by this component; require real AbstractVSActions instances or
 *     static method spies with full AssemblyAction trees
 */

import { ElementRef, NO_ERRORS_SCHEMA } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { render } from "@testing-library/angular";

import { ViewerMobileToolbarComponent } from "./viewer-mobile-toolbar.component";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { AbstractVSActions } from "../../action/abstract-vs-actions";
import { AssemblyActionGroup } from "../../../common/action/assembly-action-group";
import { ToolbarActionsHandler } from "../../toolbar-actions-handler";

// Always-valid minimal actions mock — the template calls showingActions getter which accesses
// actions.toolbarActions unconditionally; providing empty arrays prevents the template crash.
function makeActions(menuGroups: AssemblyActionGroup[] = []): Partial<AbstractVSActions<any>> {
   return {
      menuActions: menuGroups,
      toolbarActions: [],
   };
}

const dropdownRefMock = { close: vi.fn() };
const DROPDOWN_SERVICE_MOCK = {
   open: vi.fn().mockReturnValue(dropdownRefMock),
};

beforeEach(() => {
   DROPDOWN_SERVICE_MOCK.open.mockClear();
   dropdownRefMock.close.mockClear();
});

function openSandwich(comp: ViewerMobileToolbarComponent): void {
   comp.mobileSandwichElement = {
      nativeElement: {
         getBoundingClientRect: () => ({ left: 10, top: 20 }),
         offsetHeight: 50,
      },
   } as ElementRef;

   comp.showMobileSandwichDropdown({});
}

async function renderComp(actions: Partial<AbstractVSActions<any>> = makeActions()) {
   const { fixture } = await render(ViewerMobileToolbarComponent, {
      providers: [{ provide: FixedDropdownService, useValue: DROPDOWN_SERVICE_MOCK }],
      schemas: [NO_ERRORS_SCHEMA],
      componentInputs: { actions },
   });
   return { comp: fixture.componentInstance, fixture };
}

// ---------------------------------------------------------------------------
// Group 1: hasMenuAction — visible logic
// ---------------------------------------------------------------------------

describe("ViewerMobileToolbarComponent — hasMenuAction", () => {

   // 🔁 Regression-sensitive: hasMenuAction drives sandwich-button visibility; wrong result
   // hides the menu button for users who have visible menu actions, or shows a non-functional
   // button when all actions are invisible.
   it("should return false when menuActions array is empty", async () => {
      const { comp } = await renderComp(makeActions([]));
      expect(comp.hasMenuAction).toBe(false);
   });

   it("should return false when all menu action groups are invisible", async () => {
      const hiddenGroup = new AssemblyActionGroup([{ visible: () => false } as any]);
      const { comp } = await renderComp(makeActions([hiddenGroup]));
      expect(comp.hasMenuAction).toBe(false);
   });

   it("should return true when at least one menu action group is visible", async () => {
      const visibleGroup = new AssemblyActionGroup([{ id: () => "a", label: () => "a",
         visible: () => true, enabled: () => true } as any]);
      const { comp } = await renderComp(makeActions([visibleGroup]));
      expect(comp.hasMenuAction).toBe(true);
   });
});

// ---------------------------------------------------------------------------
// Group 2: showMobileSandwichDropdown — open / close toggle
// ---------------------------------------------------------------------------

describe("ViewerMobileToolbarComponent — showMobileSandwichDropdown", () => {

   // 🔁 Regression-sensitive: the open branch reads mobileSandwichElement; if it were
   // undefined (e.g. ViewChild not resolved), the call throws. We set it explicitly to
   // verify the open path works end-to-end without a real DOM ViewChild resolution.
   it("open branch: should call dropdownService.open when closed", async () => {
      const { comp } = await renderComp();
      comp.mobileSandwichElement = {
         nativeElement: {
            getBoundingClientRect: () => ({ left: 10, top: 20 }),
            offsetHeight: 50,
         },
      } as ElementRef;

      comp.showMobileSandwichDropdown({});

      expect(DROPDOWN_SERVICE_MOCK.open).toHaveBeenCalledTimes(1);
      expect(DROPDOWN_SERVICE_MOCK.open).toHaveBeenCalledWith(
         {},
         expect.objectContaining({
            position: { x: 10, y: 70 },  // left:10, top:20 + offsetHeight:50
            contextmenu: true,
         })
      );
   });

   it("close branch: should call mobileSandwichRef.close when open", async () => {
      const { comp } = await renderComp();
      comp.mobileSandwichRef = dropdownRefMock as any;

      comp.showMobileSandwichDropdown({});

      expect(dropdownRefMock.close).toHaveBeenCalledTimes(1);
      expect(DROPDOWN_SERVICE_MOCK.open).not.toHaveBeenCalled();
   });

   // 🔁 Regression-sensitive: a pinned zIndex becomes an inline style on the dropdown host
   // and overrides the .fixed-dropdown stylesheet value (999900). The old value of 1000 put
   // this menu below the mobile paging control (z-index 9999, pointer-events: all) that the
   // viewer plants at the tapped cell, so taps on overlapping menu items hit-tested to the
   // control and were silently swallowed.
   it("should not pin a z-index on the dropdown options", async () => {
      const { comp } = await renderComp();
      openSandwich(comp);

      const options = DROPDOWN_SERVICE_MOCK.open.mock.calls[0][1] as any;
      expect(options.zIndex).toBeUndefined();
   });
});

describe("ViewerMobileToolbarComponent — one menu", () => {
   function act(id: string, visible: boolean = true): any {
      return { id: () => id, visible: () => visible, enabled: () => true, label: () => id,
               icon: () => "x-icon", action: () => null };
   }

   const ids = (groups: AssemblyActionGroup[]) => groups.map(g => g.actions.map(a => a.id()));

   it("should list the overflow, then the menu, once each and without the row buttons", async () => {
      vi.stubGlobal("innerWidth", 460);
      try {
         const toolbar = [new AssemblyActionGroup(["chart open-max-mode", "chart brush",
            "chart zoom", "chart group", "chart show-data", "menu actions"].map(id => act(id)))];
         const menu = [
            new AssemblyActionGroup([act("chart properties"), act("chart show-data")]),
            new AssemblyActionGroup([act("chart open-max-mode"), act("chart hidden", false)])
         ];
         const { comp, fixture } = await renderComp({ ...makeActions(menu), toolbarActions: toolbar });

         expect(ids(comp.menuGroups)).toEqual([
            ["chart brush", "chart zoom", "chart group", "chart show-data"],
            ["chart properties"]
         ]);
         expect(fixture.nativeElement.querySelectorAll(".mobile-menu-button")).toHaveLength(1);
      } finally {
         vi.unstubAllGlobals();
      }
   });

   it("should draw no menu button when there is nothing to list", async () => {
      const { fixture } = await renderComp(makeActions([]));
      expect(fixture.nativeElement.querySelector(".mobile-menu-button")).toBeNull();
   });
});

// ---------------------------------------------------------------------------
// Group 4: disabled sandwich menu items (Bug #85042), real FixedDropdownService
// ---------------------------------------------------------------------------

describe("ViewerMobileToolbarComponent — disabled sandwich menu items", () => {
   let comp: ViewerMobileToolbarComponent;

   // FixedDropdownComponent registers its document listeners in a setTimeout(0)
   const tick = () => new Promise<void>((resolve) => setTimeout(resolve, 10));

   function menuItems(): HTMLElement[] {
      return Array.from(document.body.querySelectorAll<HTMLElement>(
         ".fixed-dropdown a[role='menuitem']"));
   }

   async function renderMenu(enabled: boolean) {
      const action = vi.fn();
      const group = new AssemblyActionGroup([{
         id: () => "id",
         label: () => "label",
         icon: () => "icon",
         visible: () => true,
         enabled: () => enabled,
         action
      }]);
      const { fixture } = await render(ViewerMobileToolbarComponent, {
         componentInputs: { actions: makeActions([group]) as AbstractVSActions<any> },
      });
      comp = fixture.componentInstance;

      const click = async (element: HTMLElement) => {
         element.click();
         fixture.detectChanges();
         await tick();
         fixture.detectChanges();
      };
      const menuButton = (fixture.nativeElement as HTMLElement)
         .querySelector(".menu-horizontal-icon").closest("button");
      await click(menuButton);
      expect(menuItems()).toHaveLength(1);

      return { action, click, menuButton };
   }

   afterEach(() => {
      // the dropdown is attached to the body, not to the fixture
      if(comp?.mobileSandwichRef && !comp.mobileSandwichRef.closed) {
         comp.mobileSandwichRef.close();
      }

      comp = null;
   });

   it("should mark a disabled item as aria-disabled and keep its role", async () => {
      await renderMenu(false);
      expect(menuItems()[0].getAttribute("aria-disabled")).toBe("true");
      expect(menuItems()[0].getAttribute("role")).toBe("menuitem");
   });

   it("should not put aria-disabled on an enabled item", async () => {
      await renderMenu(true);
      expect(menuItems()[0].hasAttribute("aria-disabled")).toBe(false);
   });

   it("should not run the action when a disabled item is clicked", async () => {
      const { action, click } = await renderMenu(false);
      await click(menuItems()[0]);
      expect(action).not.toHaveBeenCalled();
   });

   // the item is greyed for any falsy enabled(), so the click must be ignored for the same values
   it("should not run the action when enabled() returns undefined", async () => {
      const { action, click } = await renderMenu(undefined);
      expect(menuItems()[0].getAttribute("aria-disabled")).toBe("true");
      await click(menuItems()[0]);
      expect(action).not.toHaveBeenCalled();
   });

   it("should run the action when an enabled item is clicked", async () => {
      const { action, click } = await renderMenu(true);
      await click(menuItems()[0]);
      expect(action).toHaveBeenCalledTimes(1);
      expect(menuItems()).toHaveLength(0);
   });

   // The dropdown closes itself on any click, a disabled item's too.
   it("should open the menu again after a click on a disabled item", async () => {
      const { click, menuButton } = await renderMenu(false);
      await click(menuItems()[0]);
      expect(menuItems()).toHaveLength(0);
      await click(menuButton);
      expect(menuItems()).toHaveLength(1);
   });

   // a phone's tap: the contextmenu kind of dropdown closes on touchstart, then the click goes to
   // whatever is on top, which must be the layer and not the page or the button under it
   const layer = () => document.body.querySelector<HTMLElement>(".viewer-mobile-menu-backdrop");

   it("takes the tap that closes the menu, so nothing under it gets it", async () => {
      const { click } = await renderMenu(true);
      const page = vi.fn();
      document.body.addEventListener("click", page);
      const cover = layer();
      expect(cover).not.toBeNull();

      cover.dispatchEvent(new Event("touchstart", {bubbles: true}));
      await click(cover);
      document.body.removeEventListener("click", page);

      expect(menuItems()).toHaveLength(0);
      expect(page).not.toHaveBeenCalled();
      expect(layer()).toBeNull();
   });

   it("opens again after being closed that way", async () => {
      const { click, menuButton } = await renderMenu(true);
      layer().dispatchEvent(new Event("touchstart", {bubbles: true}));
      await click(layer());
      await click(menuButton);

      expect(menuItems()).toHaveLength(1);
      await click(layer());
   });

   it("leaves no layer behind after an item is chosen", async () => {
      const { click } = await renderMenu(true);
      await click(menuItems()[0]);

      expect(layer()).toBeNull();
   });
});

// ---------------------------------------------------------------------------
// Group 5 [Risk 2]: close button over an enlarged component
// ---------------------------------------------------------------------------

describe("ViewerMobileToolbarComponent — close button while enlarged", () => {
   function toolbarOf(...ids: string[]): Partial<AbstractVSActions<any>> {
      const actions: any = makeActions();
      actions.toolbarActions = [new AssemblyActionGroup(ids.map(id => ({
         id: () => id,
         label: () => id,
         icon: () => "icon",
         visible: () => true,
         enabled: () => true,
         action: () => {}
      })))];

      return actions;
   }

   async function renderToolbar(...ids: string[]) {
      const { fixture } = await renderComp(toolbarOf(...ids));
      const el: HTMLElement = fixture.nativeElement;

      return {
         close: el.querySelector("button[aria-label=Close]"),
         row: Array.from(el.querySelectorAll("button .visually-hidden")).map(s => s.textContent)
      };
   }

   it("has no close button, so the shrink button is the one way out", async () => {
      const { close, row } = await renderToolbar("table export", "table close-max-mode");

      expect(close).toBeNull();
      expect(row).toContain("table close-max-mode");
   });

   it("keeps the shrink button in the row when the other actions go to the menu", async () => {
      const { row } = await renderToolbar("chart a", "chart b", "chart c", "chart d", "chart e",
         "chart close-max-mode");

      expect(row).toContain("chart close-max-mode");
   });

   it("keeps the close button on a component that is not enlarged", async () => {
      const { close } = await renderToolbar("table export", "table open-max-mode");

      expect(close).not.toBeNull();
   });

   it("has no close button on an enlarged selection list either", async () => {
      const { close } = await renderToolbar("selection-list close-max-mode");

      expect(close).toBeNull();
   });

   it("leads with enlarge and export, whatever a selection adds", async () => {
      const row = async (...ids: string[]) => {
         const { comp } = await renderComp(toolbarOf(...ids));
         const shown = comp.showingActions.reduce(
            (list, g) => list.concat(g.actions.map(a => a.id())), [] as string[]);
         TestBed.resetTestingModule();

         return shown;
      };

      expect(await row("table show-details", "table open-max-mode", "table export"))
         .toEqual(["table open-max-mode", "table export", "table show-details"]);
      // a long list keeps the same two in the row
      expect((await row("chart a", "chart b", "chart c", "chart export", "chart open-max-mode"))
         .slice(0, 2)).toEqual(["chart open-max-mode", "chart export"]);
   });

   it("keeps the multi-select toggle in the row only while the mode is on", async () => {
      const ids = ["chart a", "chart b", "chart c", "chart d", "chart multi-select"];
      const row = async (multiSelect: boolean) => {
         const actions: any = toolbarOf(...ids);
         actions.getModel = () => ({multiSelect});
         const { comp } = await renderComp(actions);

         return comp.showingActions.reduce(
            (list, g) => list.concat(g.actions.map(a => a.id())), [] as string[]);
      };

      expect(await row(true)).toContain("chart multi-select");
      TestBed.resetTestingModule();
      expect(await row(false)).not.toContain("chart multi-select");
   });
});

describe("ViewerMobileToolbarComponent — clear filters", () => {
   const state = {kind: "drill", text: "Category = Seating", scope: "dashboard"};
   const render = async (maxMode: boolean, activeStates: any[]) => {
      const actions: any = makeActions();
      actions.getModel = () => ({maxMode, vizModern: true, activeStates});
      const { comp, fixture } = await renderComp(actions);
      const button = fixture.nativeElement.querySelector(".clear-filters-button");

      return { comp, button };
   };

   it("offers a named button that clears the component's states", async () => {
      const { comp, button } = await render(true, [state]);
      const cleared = vi.fn();
      comp.clearFilters.subscribe(cleared);

      expect(button.textContent).toContain("Clear filters");
      button.click();

      expect(cleared).toHaveBeenCalledWith([state]);
   });

   it("offers it in the dashboard view too, not only enlarged", async () => {
      const { button } = await render(false, [state]);

      expect(button).not.toBeNull();
   });

   it("has no such button when there is nothing to clear", async () => {
      const { button } = await render(true, []);

      expect(button).toBeNull();
   });
});

describe("ViewerMobileToolbarComponent — icon alone only where it is widely read", () => {
   const render = async (ids: string[], model: any = {}) => {
      const actions: any = makeActions();
      actions.getModel = () => model;
      actions.toolbarActions = [new AssemblyActionGroup(ids.map(id => ({
         id: () => id, label: () => "L:" + id, icon: () => "icon",
         visible: () => true, enabled: () => true, action: () => {}
      })))];
      const { comp, fixture } = await renderComp(actions);
      const el: HTMLElement = fixture.nativeElement;
      const texts = Array.from(el.querySelectorAll(".button-text")).map(e => e.textContent);
      const ids_ = (groups: AssemblyActionGroup[]) => groups.reduce(
         (list, g) => list.concat(g.actions.map(a => a.id())), [] as string[]);

      return { row: ids_(comp.showingActions), menu: ids_(comp.moreActions), texts, el };
   };

   it("keeps known icons on the row, names what a state needs, and lists the rest", async () => {
      const { row, menu, texts } = await render(["table show-details", "table open-max-mode",
         "table export", "table multi-select", "table selection-apply", "chart show-data",
         "selection-list sort", "selection-list unselect"]);

      expect(row.slice(0, 2)).toEqual(["table open-max-mode", "table export"]);
      expect(row).toContain("table show-details");
      expect(menu).toEqual(["table multi-select", "chart show-data", "selection-list sort"]);
      expect(texts).toEqual(["L:table show-details", "L:table selection-apply",
         "L:selection-list unselect"]);
   });

   it("says Done selecting while multi-select is on", async () => {
      const { row, texts } = await render(["table multi-select"], {multiSelect: true});

      expect(row).toEqual(["table multi-select"]);
      expect(texts[0]).toContain("Done selecting");
   });

   it("keeps a Close button when every action is in the menu", async () => {
      const { row, el } = await render(["selection-list sort"]);

      expect(row).toEqual([]);
      expect(el.querySelector("button[aria-label=Close]")).not.toBeNull();
   });
});

describe("ViewerMobileToolbarComponent — a row that does not fit", () => {
   let width: PropertyDescriptor;

   beforeEach(() => width = Object.getOwnPropertyDescriptor(window, "innerWidth"));

   afterEach(() => {
      if(width) {
         Object.defineProperty(window, "innerWidth", width);
      }
      else {
         delete (window as any).innerWidth;
      }
   });

   it("puts what does not fit in the menu, and keeps the way out of the enlarged view", async () => {
      Object.defineProperty(window, "innerWidth", {configurable: true, value: 360});
      const actions: any = makeActions();
      actions.getModel = () => ({multiSelect: true, vizModern: true,
         activeStates: [{kind: "drill", text: "x", scope: "dashboard"}]});
      actions.toolbarActions = [new AssemblyActionGroup(["table close-max-mode",
         "table show-details", "table multi-select", "table selection-apply"].map(id => ({
            id: () => id, label: () => "Show Details", icon: () => "icon",
            visible: () => true, enabled: () => true, action: () => {}
         })))];
      const { comp } = await renderComp(actions);
      const ids = (groups: AssemblyActionGroup[]) => groups.reduce(
         (list, g) => list.concat(g.actions.map(a => a.id())), [] as string[]);
      const row = ids(comp.showingActions);
      const menu = ids(comp.moreActions);

      expect(row[0]).toBe("table close-max-mode");
      expect(menu.length).toBeGreaterThan(0);
      expect(row.concat(menu).sort()).toEqual(["table close-max-mode", "table multi-select",
         "table selection-apply", "table show-details"]);
   });
});
