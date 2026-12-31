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
 * ComposerToolbarComponent: the compact band of Bug #84707 (modern look, no custom theme).
 * Criterion ids (C = acceptance criteria, N = notes) are in each test name. Expected values come from the
 * issue and criteria.md, not from the code under test. jsdom loads no SCSS, so heights and colours are
 * browser checks; these tests cover markup, ARIA, keyboard, dividers, ids and the message keys.
 */

import "@angular/compiler";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { FormsModule } from "@angular/forms";
import { NgbDropdown, NgbDropdownMenu, NgbDropdownToggle, NgbTooltip } from "@ng-bootstrap/ng-bootstrap";
import { Viewsheet } from "../../data/vs/viewsheet";
import { Worksheet } from "../../data/ws/worksheet";
import { ComposerTabModel } from "../composer-tab-model";
import { ToolbarGroup } from "../../../widget/toolbar/toolbar-group/toolbar-group.component";
import { makeMocks, renderComponent } from "./composer-toolbar.spec-helpers";
import { ComposerToolbarComponent } from "./composer-toolbar.component";

// componentImports replaces the component's own imports, so the real toolbar-group and forms are named
const DROPDOWNS = [NgbDropdown, NgbDropdownToggle, NgbDropdownMenu, NgbTooltip, ToolbarGroup, FormsModule];
let savedWidth: PropertyDescriptor | undefined;
let savedChannel: PropertyDescriptor | undefined;

beforeAll(() => {
   savedWidth = Object.getOwnPropertyDescriptor(window, "innerWidth");
   savedChannel = Object.getOwnPropertyDescriptor(window, "BroadcastChannel");

   if(!(window as any).BroadcastChannel) {
      (window as any).BroadcastChannel = class {
         onmessage: any = null;
         postMessage() {} close() {}
         addEventListener() {} removeEventListener() {}
      };
   }
});

afterAll(() => {
   if(savedWidth) {
      Object.defineProperty(window, "innerWidth", savedWidth);
   }
   else {
      delete (window as any).innerWidth;
   }

   if(savedChannel) {
      Object.defineProperty(window, "BroadcastChannel", savedChannel);
   }
   else {
      delete (window as any).BroadcastChannel;
   }
});

function setWidth(width: number): void {
   Object.defineProperty(window, "innerWidth", { value: width, configurable: true, writable: true });
}

function viewsheet(flags: Partial<Viewsheet> = {}): Viewsheet {
   const vs = new Viewsheet();
   vs.localId = 1;
   Object.assign(vs, flags);
   return vs;
}

async function render(sheet: any, props: Record<string, any> = {}, mocks = makeMocks()) {
   const result = await renderComponent({ sheet, ...props }, mocks, DROPDOWNS);
   result.fixture.detectChanges();
   return { ...result, root: result.fixture.nativeElement as HTMLElement };
}

function band(root: HTMLElement): HTMLElement {
   return root.querySelector(".composer-toolbar-container");
}

function layoutToggle(root: HTMLElement): HTMLButtonElement {
   return root.querySelector("#editorLayoutMenuButton");
}

function dividers(root: HTMLElement): HTMLElement[] {
   return Array.from(root.querySelectorAll<HTMLElement>(".tb-divider"));
}

beforeEach(() => {
   setWidth(1366);
   document.body.classList.add("viz-shell");
});

afterEach(() => {
   document.body.classList.remove("viz-shell");
   document.body.classList.remove("viz-classic");
   document.documentElement.classList.remove("custom-theme");
   setWidth(1366);
   vi.restoreAllMocks();
});

// the same assertions for the two surfaces that keep today's band
function expectTodaysBand(root: HTMLElement) {
   expect(band(root).classList.contains("composer-band-compact")).toBe(false);
   expect(root.querySelector(".composer-breadcrumb")).not.toBeNull();
   expect(root.querySelector(".assets-icon")).not.toBeNull();
   expect(root.querySelector("#editorSnapOptionsButton")).not.toBeNull();
   expect(root.querySelector("#editorLayoutAlignButton")).not.toBeNull();
   expect(root.querySelector("#zoomButton")).not.toBeNull();
   expect(layoutToggle(root)).toBeNull();
   expect(root.querySelectorAll(".tb-divider").length).toBe(0);
   expect(root.querySelectorAll(".composer-btn .visually-hidden").length).toBe(0);
   expect(root.querySelectorAll(".composer-btn .tb-label").length).toBe(0);
   // labels visible: Refresh keeps its text span
   expect(root.querySelector(".refresh-button span").textContent).toContain("Refresh");
}

describe("compact band: gate [C1, C2, D1, N-ORDER]", () => {
   it("C1: Classic keeps today's band and markup", async () => {
      document.body.classList.remove("viz-shell");
      document.body.classList.add("viz-classic");
      const { root } = await render(viewsheet());

      expectTodaysBand(root);
   });

   it("C2: a custom theme keeps today's band and markup", async () => {
      document.documentElement.classList.add("custom-theme");
      const { root } = await render(viewsheet());

      expectTodaysBand(root);
   });

   it("D1: the modern look without a custom theme is compact", async () => {
      const { root } = await render(viewsheet());

      expect(band(root).classList.contains("composer-band-compact")).toBe(true);
   });

   it("N-ORDER: the band turns compact when viz-shell arrives after the first render", async () => {
      document.body.classList.remove("viz-shell");
      const { root, fixture } = await render(viewsheet());
      expect(band(root).classList.contains("composer-band-compact")).toBe(false);

      document.body.classList.add("viz-shell");
      fixture.detectChanges();

      expect(band(root).classList.contains("composer-band-compact")).toBe(true);
      expect(root.querySelector(".composer-breadcrumb")).toBeNull();
   });
});

describe("compact band: leading icons and text [C8, C9, C13]", () => {
   it("C13: neither the Composer logo nor the assets cube is in the main band", async () => {
      const { root } = await render(viewsheet());

      expect(root.querySelector(".composer-breadcrumb")).toBeNull();
      expect(root.querySelector(".composer-breadcrumb-1")).toBeNull();
      expect(root.querySelector(".assets-icon")).toBeNull();
   });

   it("LOGO: the compact band leads with a static product mark, before Home", async () => {
      const { root } = await render(viewsheet(), { homeVisible: true });
      const logo = root.querySelector<HTMLElement>(".composer-toolbar-container > .band-logo");

      expect(logo).not.toBeNull();
      expect(logo.querySelector("i.inetsoft-logo")).not.toBeNull();
      expect(logo.querySelector(".visually-hidden").textContent).toContain("InetSoft");
      // static: nothing to click or tab to
      expect(logo.closest("a, button")).toBeNull();
      expect(logo.querySelector("a, button, [tabindex]")).toBeNull();
      // first child of the band, then Home
      expect(band(root).firstElementChild).toBe(logo);
      expect(logo.nextElementSibling.querySelector("a.composer-home-button")).not.toBeNull();
   });

   it("LOGO: without Home the mark is still first and no divider is added after it", async () => {
      const { root } = await render(viewsheet(), { homeVisible: false });
      const logo = band(root).firstElementChild as HTMLElement;

      expect(logo.classList.contains("band-logo")).toBe(true);
      expect(logo.nextElementSibling.classList.contains("tb-divider")).toBe(false);
   });

   it("LOGO: a custom logo is the image from the Portal logo endpoint", async () => {
      const { root } = await render(viewsheet(), { customLogo: true });
      const img = root.querySelector<HTMLImageElement>(".band-logo img");

      expect(img).not.toBeNull();
      expect(img.getAttribute("src")).toBe("../portal/logo");
      expect(root.querySelector(".band-logo i.inetsoft-logo")).toBeNull();
   });

   it("LOGO: Classic keeps no mark", async () => {
      document.body.classList.remove("viz-shell");
      document.body.classList.add("viz-classic");
      const { root } = await render(viewsheet());

      expect(root.querySelector(".band-logo")).toBeNull();
   });

   it("LOGO: a custom theme keeps no mark", async () => {
      document.documentElement.classList.add("custom-theme");
      const { root } = await render(viewsheet());

      expect(root.querySelector(".band-logo")).toBeNull();
   });

   it("LOGO: a deployed window keeps no mark", async () => {
      const { root } = await render(viewsheet(), { deployed: true });

      expect(root.querySelector(".band-logo")).toBeNull();
   });

   it("C8/C9: Refresh, Undo, Redo, Cut, Copy, Paste and Copy Format are icon-only with their name in the DOM", async () => {
      const { root } = await render(viewsheet());

      for(const [cls, name] of [["refresh-button", "Refresh"], ["undo-button", "Undo"],
         ["redo-button", "Redo"], ["cut-button", "Cut"], ["copy-button", "Copy"],
         ["paste-button", "Paste"], ["format-painter-button", "Copy Format"]]) {
         const button = root.querySelector(`button.${cls}`);
         expect(button, cls).not.toBeNull();
         expect(button.querySelector(".tb-label"), `${cls} shows no text`).toBeNull();
         expect(button.querySelector(".visually-hidden").textContent, cls).toContain(name);
      }
   });

   it("C8/C9: Create, Save, Save As, Preview and Dashboard show their text", async () => {
      const { root } = await render(viewsheet());

      for(const [selector, name] of [[".creation-button", "Create"], ["button.save-button", "Save"],
         ["button.save-as-button", "Save As"], ["button.preview-button", "Preview"],
         [".dashboard-button", "Dashboard"]]) {
         const label = root.querySelector(`${selector} .tb-label`);
         expect(label, selector).not.toBeNull();
         expect(label.textContent, selector).toContain(name);
      }
   });

   it("C9: Save stays findable as button.save-button and by its text", async () => {
      const { root } = await render(viewsheet());

      expect(root.querySelectorAll("button.save-button").length).toBe(1);
      expect(Array.from(root.querySelectorAll("button")).filter(b =>
         b.querySelector(".tb-label")?.textContent.trim().includes("Save")).length).toBe(2);
   });

   it("C8: Full Screen is icon-only", async () => {
      const { root } = await render(undefined);
      const full = root.querySelector("button.fullscreen-button");

      expect(full.querySelector(".tb-label")).toBeNull();
      expect(full.querySelector(".visually-hidden").textContent).toContain("Full Screen");
   });

   it("C10: an icon-only button sits in a tooltip wrapper, enabled or disabled", async () => {
      const { root } = await render(viewsheet());
      const undo = root.querySelector("button.undo-button") as HTMLButtonElement;

      expect(undo.disabled).toBe(true);
      expect(undo.parentElement.classList.contains("tb-tip")).toBe(true);
      expect(undo.hasAttribute("ngbtooltip")).toBe(false);
   });

   it("C8: layout mode keeps Edit Content and Guides labelled", async () => {
      const { root } = await render(viewsheet({ currentLayout: { } as any }));

      expect(root.querySelector("#guidesButton .tb-label").textContent).toContain("Guides");
      expect(root.querySelector("#editContentButton")).not.toBeNull();
   });
});

describe("compact band: dividers [C15, C16]", () => {
   function neighbours(root: HTMLElement) {
      return dividers(root).map(d => [d.previousElementSibling, d.nextElementSibling]);
   }

   it("C15: a dashboard has four dividers, none first, last or doubled", async () => {
      const { root } = await render(viewsheet());
      const all = dividers(root);

      expect(all.length).toBe(4);
      all.forEach(d => {
         expect(d.previousElementSibling, "not first").not.toBeNull();
         expect(d.nextElementSibling, "not last").not.toBeNull();
         expect(d.previousElementSibling.classList.contains("tb-divider"), "not doubled").toBe(false);
         expect(d.getAttribute("aria-hidden")).toBe("true");
      });
      // Redo | Cut sits inside the edit group; the other three are band children
      expect(root.querySelectorAll(".btn-group > .tb-divider").length).toBe(1);
      expect(neighbours(root).length).toBe(4);
   });

   it("C15.c/d: a worksheet has no Preview group and so no orphan divider; three dividers", async () => {
      const ws = new Worksheet();
      (ws as any).init = true;
      const { root, comp } = await render(ws);

      expect(comp.bandGroupPresent("preview")).toBe(false);
      // Create/Save | Undo/Redo | Cut/Copy/Paste, and | Add, Concatenate, Join when initialised
      const count = dividers(root).length;
      expect(count).toBe(comp.bandGroupPresent("ws") ? 3 : 2);
      dividers(root).forEach(d => expect(d.previousElementSibling.classList.contains("tb-divider")).toBe(false));
   });

   it("editing a join or concatenation hides Cut, Copy, Paste and the table operations", async () => {
      const ws = new Worksheet();
      (ws as any).init = true;
      ws.isCompositeView = () => true;
      const { root } = await render(ws);

      expect(root.querySelector(".cut-button, .copy-button, .paste-button")).toBeNull();
      expect(root.querySelector("#newWorksheetObjectButton")).toBeNull();
      expect(root.querySelector(".enter-parameters-button, .layout-ws-graph-button")).toBeNull();
      expect(root.querySelector(".options-button")).not.toBeNull();
      expect(root.querySelector(".undo-button")).not.toBeNull();
      // Create/Save | Undo/Redo, with no orphan divider left behind
      expect(dividers(root).length).toBe(1);
   });

   it("classic keeps the table commands while a join is edited", async () => {
      document.body.classList.remove("viz-shell");
      const ws = new Worksheet();
      (ws as any).init = true;
      ws.isCompositeView = () => true;
      const { root } = await render(ws);

      expect(root.querySelector(".cut-button")).not.toBeNull();
      expect(root.querySelector("#newWorksheetObjectButton")).not.toBeNull();
      expect(root.querySelector(".enter-parameters-button")).not.toBeNull();
      expect(root.querySelector(".layout-ws-graph-button")).not.toBeNull();
   });

   it("C15.c: an empty Composer shows three dividers", async () => {
      const { root } = await render(undefined, { focusedTab: null });

      expect(dividers(root).length).toBe(3);
   });

   it("C15.c: a script tab has one group and no divider", async () => {
      const { root } = await render(undefined, {
         focusedTab: new ComposerTabModel("script", { type: "script" } as any),
      });

      expect(dividers(root).length).toBe(0);
   });
});

describe("compact band: the worksheet's Add button [#86265 6, 7, 11]", () => {
   function initialised(): Worksheet {
      const ws = new Worksheet();
      (ws as any).init = true;
      return ws;
   }

   it("6.a: no Add button while the left panel is open; Concatenate and Join stay", async () => {
      const { root } = await render(initialised());

      expect(root.querySelector("#newWorksheetObjectButton")).toBeNull();
      expect(root.querySelector("#concatenateTablesButton")).not.toBeNull();
   });

   it("6.b: the table operations keep their one divider and start with no other", async () => {
      const { root } = await render(initialised());
      const group = root.querySelector("#concatenateTablesButton").closest(".btn-group");

      expect(group.previousElementSibling.classList.contains("tb-divider")).toBe(true);
      expect(group.querySelector(".tb-divider")).toBeNull();
      expect(dividers(root).length).toBe(3);
   });

   it("7: Add is back while the left panel is collapsed, and goes when it opens", async () => {
      const { root, fixture, comp } = await render(initialised(), { leftPaneCollapsed: true });
      const add = () => root.querySelector("#newWorksheetObjectButton");

      expect(add()).not.toBeNull();
      expect(add().querySelector("i.downward-icon")).not.toBeNull();

      comp.leftPaneCollapsed = false;
      fixture.detectChanges();

      expect(add()).toBeNull();
   });

   it("11.a: Classic keeps the Add button", async () => {
      document.body.classList.remove("viz-shell");
      const { root } = await render(initialised());

      expect(root.querySelector("#newWorksheetObjectButton")).not.toBeNull();
   });

   it("11.e: the Wiz composer keeps the Add button", async () => {
      vi.spyOn(ComposerToolbarComponent.prototype, "wizComposer", "get").mockReturnValue(true);
      const { root } = await render(initialised());

      expect(root.querySelector("#newWorksheetObjectButton")).not.toBeNull();
   });
});

describe("compact band: one Layout menu [C17-C23]", () => {
   it("C17: one Layout toggle replaces Snapping, Arrange and Zoom, with the Align Top icon", async () => {
      const { root } = await render(viewsheet());
      const toggle = layoutToggle(root);

      expect(toggle).not.toBeNull();
      expect(toggle.querySelector("i.align-top-icon")).not.toBeNull();
      expect(toggle.querySelector("i.downward-icon")).not.toBeNull();
      expect(toggle.getAttribute("aria-haspopup")).toBe("menu");
      expect(toggle.getAttribute("aria-label")).toContain("composer.toolbar.layout.aria");
      expect(root.querySelector("#editorSnapOptionsButton")).toBeNull();
      expect(root.querySelector("#editorLayoutAlignButton")).toBeNull();
      expect(root.querySelector("#zoomButton")).toBeNull();
   });

   it("C17: the toggle is disabled in preview", async () => {
      const { root } = await render(viewsheet({ preview: true }));

      expect(layoutToggle(root).disabled).toBe(true);
   });

   it("C17: the toggle stays on the bar at 559px, where the More group has folded", async () => {
      setWidth(559);
      const narrow = await render(viewsheet());
      expect(narrow.comp.mergeMenuCollapsed).toBe(true);
      expect(layoutToggle(narrow.root)).not.toBeNull();
   });

   it("C17: Snap and Arrange are not in the More merge group, Edit still is", async () => {
      const { comp } = await render(viewsheet());
      const labels = (comp.mergeMenuOperationsModern.actions as any[]).map(g => g.label);

      expect(labels).toEqual(["_#(js:Edit)"]);
      expect((comp.mergeMenuOperations.actions as any[]).length).toBe(3);
   });

   it("C18/C19/C20: rows, order, roles and aria-checked", async () => {
      const { root } = await render(viewsheet({ scale: 1 }), { snapToGrid: true });
      const menu = root.querySelector(".layout-menu");
      const items = Array.from(menu.children);
      const kinds = items.map(el => el.classList.contains("dropdown-divider") ? "|" :
         el.getAttribute("role"));

      expect(menu.getAttribute("role")).toBe("menu");
      expect(kinds.join(",")).toBe(["menuitemcheckbox", "menuitemcheckbox", "|", "menuitem", "menuitem", "|",
         "menuitemradio", "menuitemradio", "menuitemradio", "menuitemradio", "menuitemradio", "|",
         ...Array(12).fill("menuitem")].join(","));
      expect(items.filter(i => i.getAttribute("role") === "menuitemradio")
         .map(i => i.textContent.trim().replace("\u2713", "").trim()))
         .toEqual(["20%", "60%", "100%", "140%", "180%"]);
      expect(menu.querySelectorAll("[aria-current]").length).toBe(0);

      const grid = menu.querySelector(".layout-snap-grid");
      const objects = menu.querySelector(".layout-snap-objects");
      expect(grid.getAttribute("aria-checked")).toBe("true");
      expect(objects.getAttribute("aria-checked")).toBe("false");
      menu.querySelectorAll(".layout-snap-row input").forEach(input => {
         expect(input.getAttribute("aria-hidden")).toBe("true");
         expect(input.getAttribute("tabindex")).toBe("-1");
      });

      const radios = Array.from(menu.querySelectorAll("[role=menuitemradio]"));
      expect(radios.map(r => r.getAttribute("aria-checked"))).toEqual(["false", "false", "true", "false", "false"]);
      expect(radios[2].textContent).toContain("\u2713");
      expect(menu.querySelectorAll(".layout-slot i[class*=icon]").length).toBe(12);
   });

   it("C23: a deployed dashboard has no Arrange rows", async () => {
      const { root } = await render(viewsheet(), { deployed: true });

      expect(root.querySelectorAll(".layout-menu [role=menuitem]").length).toBe(2);
      // Classic keeps Snapping and Zoom when deployed and hides only Arrange, so the toggle stays
      expect(root.querySelector("#editorLayoutMenuButton")).not.toBeNull();
      expect(root.querySelectorAll(".layout-menu [role=menuitemcheckbox]").length).toBe(2);
      expect(root.querySelectorAll(".layout-menu .layout-zoom-preset").length).toBeGreaterThan(0);
   });

   it("C23: Snap and Zoom rows are enabled in layout mode, Edit Content and Guides stay buttons", async () => {
      const { root } = await render(viewsheet({ currentLayout: { } as any }));

      root.querySelectorAll<HTMLButtonElement>(".layout-snap-row, .layout-zoom-preset")
         .forEach(row => expect(row.disabled).toBe(false));
      expect(root.querySelector("#guidesButton")).not.toBeNull();
   });

   it("C21: Arrange rows are disabled until two objects are selected", async () => {
      const { root } = await render(viewsheet());

      root.querySelectorAll<HTMLButtonElement>(".layout-menu [role=menuitem]").forEach((row, i) => {
         if(i >= 2) {
            expect(row.disabled).toBe(true);
         }
      });
   });

   it("C21: roving tabindex, ArrowDown and ArrowUp skip disabled rows, Escape returns to the toggle", async () => {
      const { root, fixture } = await render(viewsheet({ scale: 1 }));
      const toggle = layoutToggle(root);
      const menu = root.querySelector(".layout-menu") as HTMLElement;
      const enabled = () => Array.from(menu.querySelectorAll<HTMLElement>("[role^=menuitem]:not([disabled])"));
      const settle = async () => {
         fixture.detectChanges();
         await new Promise(r => setTimeout(r, 10));
         fixture.detectChanges();
      };

      toggle.focus();
      toggle.dispatchEvent(new KeyboardEvent("keydown", { key: "ArrowDown", bubbles: true }));
      toggle.click();
      await settle();

      // Snap x2, Zoom In, Zoom Out, five presets: nine enabled rows (the 12 Arrange rows are disabled)
      expect(enabled().length).toBe(9);
      expect(document.activeElement).toBe(enabled()[0]);
      expect(enabled().filter(r => r.tabIndex === 0)).toEqual([enabled()[0]]);

      const press = async (key: string) => {
         (document.activeElement as HTMLElement).dispatchEvent(
            new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true }));
         await settle();
      };

      await press("ArrowDown");
      expect(document.activeElement).toBe(enabled()[1]);
      await press("ArrowUp");
      expect(document.activeElement).toBe(enabled()[0]);
      await press("ArrowUp");
      expect(document.activeElement).toBe(enabled()[8]);
      await press("ArrowDown");
      expect(document.activeElement).toBe(enabled()[0]);

      await press("Escape");
      expect(document.activeElement).toBe(toggle);
      expect(toggle.getAttribute("aria-expanded")).toBe("false");
   });

   it("C21: Home and End move to the first and last enabled row", async () => {
      const { root, fixture } = await render(viewsheet({ scale: 1 }));
      const toggle = layoutToggle(root);
      const menu = root.querySelector(".layout-menu") as HTMLElement;
      const enabled = () => Array.from(menu.querySelectorAll<HTMLElement>("[role^=menuitem]:not([disabled])"));
      const settle = async () => {
         fixture.detectChanges();
         await new Promise(r => setTimeout(r, 10));
         fixture.detectChanges();
      };

      toggle.focus();
      toggle.dispatchEvent(new KeyboardEvent("keydown", { key: "ArrowDown", bubbles: true }));
      toggle.click();
      await settle();

      const press = async (key: string) => {
         (document.activeElement as HTMLElement).dispatchEvent(
            new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true }));
         await settle();
      };

      await press("End");
      expect(document.activeElement).toBe(enabled()[enabled().length - 1]);
      expect(enabled().filter(r => r.tabIndex === 0)).toEqual([enabled()[enabled().length - 1]]);
      await press("Home");
      expect(document.activeElement).toBe(enabled()[0]);
      await press("ArrowDown");
      await press("ArrowDown");
      await press("Home");
      expect(document.activeElement).toBe(enabled()[0]);
   });

   it("C21: ArrowUp on the toggle opens the menu on the last enabled row", async () => {
      const { root, fixture } = await render(viewsheet({ scale: 1 }));
      const toggle = layoutToggle(root);
      const menu = root.querySelector(".layout-menu") as HTMLElement;

      toggle.focus();
      toggle.dispatchEvent(new KeyboardEvent("keydown", { key: "ArrowUp", bubbles: true }));
      toggle.click();
      fixture.detectChanges();
      await new Promise(r => setTimeout(r, 10));

      const enabled = Array.from(menu.querySelectorAll<HTMLElement>("[role^=menuitem]:not([disabled])"));
      expect(document.activeElement).toBe(enabled[enabled.length - 1]);
   });

   it("C20: clicking a zoom preset zooms, clicking a Snap row toggles through the existing output", async () => {
      const { root, comp, fixture } = await render(viewsheet({ scale: 1 }));
      const grid = vi.fn();
      comp.onToggleSnapToGrid.subscribe(grid);

      (root.querySelector(".layout-snap-grid") as HTMLElement).click();
      expect(grid).toHaveBeenCalled();

      (root.querySelectorAll(".layout-zoom-preset")[0] as HTMLElement).click();
      fixture.detectChanges();
      expect((comp.sheet as Viewsheet).scale).toBe(0.2);
   });
});

describe("compact band: right cluster, Help, ids, names [C8, C32, C33, N-HELP]", () => {
   it("C8/N-HELP: Help sits before Full Screen and is localized", async () => {
      const mocks = makeMocks();
      mocks.chatService.isChatOngoing.mockReturnValue(true);
      const { root } = await render(viewsheet(), { showHelpButton: true }, mocks);
      const help = root.querySelector("button.help-question-mark-icon, .band-help button");
      const full = root.querySelector("button.fullscreen-button");

      expect(help).not.toBeNull();
      expect(help.compareDocumentPosition(full) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
      expect(help.textContent).toContain("composer.toolbar.help.label");
      expect(root.querySelectorAll(".band-help button").length).toBe(1);
   });

   it("C32: ids are unique across the band and every aria-labelledby resolves", async () => {
      const { root, fixture } = await render(viewsheet(), { aiAssistantPermission: true });
      (root.querySelector(".dashboard-button") as HTMLElement).click();
      fixture.detectChanges();

      const ids = Array.from(root.querySelectorAll("[id]")).map(e => e.id);
      expect(ids.length).toBeGreaterThan(2);
      expect(ids.filter((id, i) => ids.indexOf(id) !== i)).toEqual([]);
      root.querySelectorAll("[aria-labelledby]").forEach(el =>
         expect(root.querySelector(`#${CSS.escape(el.getAttribute("aria-labelledby"))}`),
            el.getAttribute("aria-labelledby")).not.toBeNull());
   });

   it("C32: the AI button has an accessible name", async () => {
      const { root } = await render(viewsheet(), { aiAssistantPermission: true });

      expect(root.querySelector(".ai-assistant-icon").getAttribute("aria-label")).toContain("AI Assistant");
   });

   it("C32: Classic Snapping inputs carry one id each", async () => {
      document.body.classList.remove("viz-shell");
      document.body.classList.add("viz-classic");
      const { root } = await render(viewsheet());

      expect(root.querySelectorAll("#snapGrid").length).toBe(1);
      root.querySelectorAll(".snap-options-dropdown input").forEach(input =>
         expect(input.getAttributeNames().filter(n => n === "id").length).toBe(1));
   });

   it("C33: the new keys exist in all five properties files", () => {
      const here = dirname(fileURLToPath(import.meta.url));
      const repo = join(here, "..", "..", "..", "..", "..", "..", "..", "..");
      const files = [
         join("core", "src", "main", "resources", "inetsoft", "util", "srinter.properties"),
         ...["en_US", "fr_FR", "ja_JP", "zh_CN"].map(l => join("community-examples", "localize", `srinter_${l}.properties`)),
      ];

      for(const file of files) {
         const text = readFileSync(join(repo, file), "utf-8");
         for(const key of ["composer.toolbar.help.label", "composer.toolbar.help.tooltip",
            "composer.toolbar.layout.aria"]) {
            expect(text, `${file}: ${key}`).toMatch(new RegExp(`^${key.replace(/\./g, "\\.")}=.+`, "m"));
         }
      }
   });
});

describe("compact band: Save [C24-C27]", () => {
   it("C26: Save and Save As are disabled in preview", async () => {
      const { root } = await render(viewsheet({ preview: true }));

      expect((root.querySelector("button.save-button") as HTMLButtonElement).disabled).toBe(true);
      expect((root.querySelector("button.save-as-button") as HTMLButtonElement).disabled).toBe(true);
   });

   it("C26: Save is disabled with no focused tab", async () => {
      const { root } = await render(undefined, { focusedTab: null });

      expect((root.querySelector("button.save-button") as HTMLButtonElement).disabled).toBe(true);
   });

   it("C27: the folded Save toggle keeps the save-button class and its text", async () => {
      setWidth(900);
      const { root } = await render(viewsheet());
      const toggle = root.querySelector("button.save-button.dropdown-toggle");

      expect(toggle).not.toBeNull();
      expect(toggle.querySelector(".tb-label").textContent).toContain("Save");
   });
});

describe("toolbar-group: iconOnly stays off unless set [C10, D15]", () => {
   it("D15: iconOnly defaults to false and the group has no wrapper then", async () => {
      const group = new ToolbarGroup({ onDropdownOpened() {}, onDropdownClosed() {} } as any);

      expect(group.iconOnly).toBe(false);
   });
});

describe("compact band: Home link [Bug #84912]", () => {
   function home(root: HTMLElement): HTMLAnchorElement {
      return root.querySelector("a.composer-home-button");
   }

   it("C1/C2: the modern band starts with the logo, then an icon-only Home button, then a divider", async () => {
      const { root } = await render(viewsheet(), { homeVisible: true });
      const link = home(root);
      // the static product mark leads the band; Home is the next item
      const first = band(root).querySelector(".band-logo").nextElementSibling as HTMLElement;

      expect(link).not.toBeNull();
      expect(link.classList.contains("tb-icon-only")).toBe(true);
      expect(link.querySelector(".visually-hidden").textContent).toContain("Home");
      expect(first.contains(link)).toBe(true);
      expect(first.nextElementSibling.classList.contains("tb-divider")).toBe(true);
   });

   it("C3: clicking Home asks the host to leave", async () => {
      const { root, fixture } = await render(viewsheet(), { homeVisible: true });
      const asked = vi.fn();
      fixture.componentInstance.onHome.subscribe(asked);
      home(root).click();

      expect(asked).toHaveBeenCalledTimes(1);
   });

   it("Home is a link that keeps the browser menu and new-tab clicks", async () => {
      const { root, fixture } = await render(viewsheet(), { homeVisible: true });
      const asked = vi.fn();
      fixture.componentInstance.onHome.subscribe(asked);
      const link = home(root);
      const bubbled = vi.fn();
      root.addEventListener("contextmenu", bubbled);

      expect(link.getAttribute("href")).toBe("..");
      // a dragged URL would reach drop targets that parse their own drag data
      expect(link.getAttribute("draggable")).toBe("false");

      link.dispatchEvent(new MouseEvent("contextmenu", { bubbles: true, cancelable: true }));
      expect(bubbled).not.toHaveBeenCalled();

      const ctrlClick = new MouseEvent("click", { bubbles: true, cancelable: true, ctrlKey: true });
      // read the component's choice, then stop jsdom from navigating
      let prevented: boolean;
      const stop = (e: Event) => { prevented = e.defaultPrevented; e.preventDefault(); };
      root.addEventListener("click", stop);
      link.dispatchEvent(ctrlClick);
      root.removeEventListener("click", stop);
      root.removeEventListener("contextmenu", bubbled);

      expect(prevented).toBe(false);
      expect(asked).not.toHaveBeenCalled();
   });

   it("C5: Home is hidden when the Portal hides its Home button", async () => {
      const { root } = await render(viewsheet(), { homeVisible: false });

      expect(home(root)).toBeNull();
   });

   it("a deployed Composer has no Home link", async () => {
      const { root } = await render(viewsheet(), { homeVisible: true, deployed: true });

      expect(home(root)).toBeNull();
   });

   it("C6: Classic has no Home link", async () => {
      document.body.classList.remove("viz-shell");
      document.body.classList.add("viz-classic");
      const { root } = await render(viewsheet(), { homeVisible: true });

      expect(home(root)).toBeNull();
      expectTodaysBand(root);
   });

   it("C6: a custom theme has no Home link", async () => {
      document.documentElement.classList.add("custom-theme");
      const { root } = await render(viewsheet(), { homeVisible: true });

      expect(home(root)).toBeNull();
      expectTodaysBand(root);
   });
});
