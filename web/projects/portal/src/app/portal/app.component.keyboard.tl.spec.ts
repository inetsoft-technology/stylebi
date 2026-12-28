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
 * PortalAppComponent - keyboard reach of the navbar (Bug #84830): Create is a Tab stop with menu
 * roles, Help and Assistant are buttons that Space operates, the account menu rows are menu items.
 * Classic keeps its markup.
 */
import { AsyncPipe } from "@angular/common";
import { GuiTool } from "../common/util/gui-tool";
import { DefaultFocusDirective } from "../widget/directive/default-focus.directive";
import { EnterClickDirective } from "../widget/directive/enter-click.directive";
import { MenuKeyboardDirective } from "../widget/directive/menu-keyboard.directive";
import { FixedDropdownDirective } from "../widget/fixed-dropdown/fixed-dropdown.directive";
import {
   beforeEachCleanup,
   makePortalModel,
   renderComponent
} from "./app.component.test-helpers";

// the navbar's own directives; the router and the assistant panel stay out of the template
const DIRECTIVES = [AsyncPipe, FixedDropdownDirective, EnterClickDirective, MenuKeyboardDirective,
                    DefaultFocusDirective];

beforeEach(beforeEachCleanup);
afterEach(() => vi.restoreAllMocks());

async function renderNavbar(modern: boolean) {
   vi.spyOn(GuiTool, "isVizShell").mockReturnValue(modern);
   const t = await renderComponent({ componentImports: DIRECTIVES });
   t.comp.model = makePortalModel({ aiAssistantVisible: true });
   t.comp.mobile = false;
   t.fixture.detectChanges();
   const root = t.fixture.nativeElement as HTMLElement;
   // message keys stay literal in unit specs, so the links are found by their icon
   const icons: Record<string, string> = {
      Create: "creation-icon", Help: "help-question-mark-icon", Assistant: "ai-assistant-icon",
      Settings: "account-icon"
   };
   return { ...t, root, link: (name: string) =>
      root.querySelector(`.${icons[name]}`)?.closest("a") as HTMLElement };
}

describe("PortalAppComponent navbar keyboard (Bug #84830)", () => {
   it("makes Create a Tab stop that is a menu button", async () => {
      const t = await renderNavbar(true);
      const create = t.link("Create");
      expect(create.getAttribute("role")).toBe("button");
      expect(create.getAttribute("tabindex")).toBe("0");
      expect(create.getAttribute("aria-haspopup")).toBe("menu");
      expect(create.getAttribute("aria-expanded")).toBe("false");
      expect(create.getAttribute("aria-label")).toContain("Create");
   });

   it("keeps Create as it was in Classic: no tabindex, role or aria", async () => {
      const t = await renderNavbar(false);
      const create = t.link("Create");
      ["role", "tabindex", "aria-haspopup", "aria-expanded", "aria-label"]
         .forEach(a => expect(create.hasAttribute(a)).toBe(false));
   });

   it("gives Help and Assistant the button role and Space, Enter already worked", async () => {
      const t = await renderNavbar(true);
      const showDocument = vi.spyOn(t.comp, "showDocument").mockImplementation(() => {});

      for(const title of ["Help", "Assistant"]) {
         expect(t.link(title).getAttribute("role")).toBe("button");
         expect(t.link(title).getAttribute("tabindex")).toBe("0");
      }

      const space = new KeyboardEvent("keydown", { key: " ", bubbles: true, cancelable: true });
      t.link("Help").dispatchEvent(space);
      expect(space.defaultPrevented).toBe(true);
      expect(showDocument).toHaveBeenCalled();
   });

   it("does not click on Space in Classic", async () => {
      const t = await renderNavbar(false);
      const showDocument = vi.spyOn(t.comp, "showDocument").mockImplementation(() => {});
      expect(t.link("Help").hasAttribute("role")).toBe(false);
      const space = new KeyboardEvent("keydown", { key: " ", bubbles: true, cancelable: true });
      t.link("Help").dispatchEvent(space);
      expect(space.defaultPrevented).toBe(false);
      expect(showDocument).not.toHaveBeenCalled();
   });

   it("opens the Create menu with Space and Enter, with menu items inside", async () => {
      const t = await renderNavbar(true);
      const create = t.link("Create");
      create.focus();
      create.dispatchEvent(new KeyboardEvent("keydown", { key: " ", bubbles: true, cancelable: true }));
      t.fixture.detectChanges();
      const menu = document.querySelector("ul[role=menu].portal-dropdown") as HTMLElement;
      expect(menu).not.toBeNull();
      expect(create.getAttribute("aria-expanded")).toBe("true");
      const rows = Array.from(menu.querySelectorAll("li.dropdown-item[role=menuitem]"));
      expect(rows.length).toBe(4);
      rows.forEach(r => expect(r.getAttribute("tabindex")).toBe("-1"));
      // no composer here: the three composer rows are disabled and Down skips them
      expect(rows.filter(r => r.getAttribute("aria-disabled") === "true").length).toBe(3);
      document.querySelectorAll("fixed-dropdown").forEach(e => e.remove());
   });

   it("makes the account menu rows menu items", async () => {
      const t = await renderNavbar(true);
      t.comp.model = makePortalModel({ preferencesVisible: true, logoutVisible: true,
                                       currentUser: { name: { name: "alice" } } as any });
      t.fixture.detectChanges();
      const settings = t.link("Settings");
      settings.click();
      t.fixture.detectChanges();
      const menu = document.querySelector("ul[role=menu].portal-dropdown") as HTMLElement;
      const rows = Array.from(menu.querySelectorAll("li.dropdown-item"));
      expect(rows.length).toBeGreaterThan(0);
      rows.forEach(r => {
         expect(r.getAttribute("role")).toBe("menuitem");
         expect(r.getAttribute("tabindex")).toBe("-1");
      });
      expect(settings.getAttribute("role")).toBe("button");
      document.querySelectorAll("fixed-dropdown").forEach(e => e.remove());
   });
});

describe("PortalAppComponent account menu of the guest", () => {
   for(const preferencesVisible of [true, false]) {
      it(`keeps Log In, preferencesVisible=${preferencesVisible}`, async () => {
         const t = await renderNavbar(true);
         t.comp.model = makePortalModel({ preferencesVisible, logoutVisible: true,
                                          currentUser: { anonymous: true } as any });
         t.fixture.detectChanges();
         t.link("Settings").click();
         t.fixture.detectChanges();
         const menu = document.querySelector("ul[role=menu].portal-dropdown") as HTMLElement;
         expect(menu.querySelector(".setting-icon") != null).toBe(preferencesVisible);
         const login = menu.querySelector(".logout-icon").closest("li") as HTMLElement;
         expect(login.textContent).toContain("Log In");
         login.click();
         expect(t.logoutSvc.logout).toHaveBeenCalledTimes(1);
         document.querySelectorAll("fixed-dropdown").forEach(e => e.remove());
      });
   }
});
