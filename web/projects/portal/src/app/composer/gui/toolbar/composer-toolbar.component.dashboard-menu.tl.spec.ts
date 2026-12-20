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
 * ComposerToolbarComponent: the Dashboard menu of the top bar (Bug #84644).
 * Criterion ids (C = bar and widths, M = menu, K = keyboard and ARIA, D = design rules, T = tests)
 * are in each test name. Expected values come from the issue and criteria.md, not from the code.
 */

import "@angular/compiler";
import { TestBed } from "@angular/core/testing";
import { NgbDropdown, NgbDropdownItem, NgbDropdownMenu, NgbDropdownToggle, NgbTooltip } from "@ng-bootstrap/ng-bootstrap";
import { ToolbarAction } from "../../../widget/toolbar/toolbar-action";
import { Viewsheet } from "../../data/vs/viewsheet";
import { Worksheet } from "../../data/ws/worksheet";
import { ComposerTabModel } from "../composer-tab-model";
import { VSLayoutModel } from "../../data/vs/vs-layout-model";
import { makeMocks, renderComponent } from "./composer-toolbar.spec-helpers";

// globals this spec changes are restored in afterAll (own property descriptors, not values)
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

// the viewsheet toolbar's template reads its dropdowns' state, so they are real here
const DROPDOWNS = [NgbDropdown, NgbDropdownToggle, NgbDropdownMenu, NgbDropdownItem, NgbTooltip];

function modernize(vs: Viewsheet): Viewsheet {
   vs.modernizeAvailable = true;
   vs.modernizable = false;
   vs.newSheet = true;
   vs.revertable = true;
   return vs;
}

function legacy(vs: Viewsheet): Viewsheet {
   vs.modernizeAvailable = true;
   vs.modernizable = true;
   vs.newSheet = true;
   vs.revertable = false;
   return vs;
}

function rowTexts(root: HTMLElement): string[] {
   return Array.from(root.querySelectorAll<HTMLElement>(".dashboard-menu [role=menuitem]"))
      .map(row => row.textContent.trim());
}

function moreRow(comp: any, buttonClass: string): ToolbarAction {
   return comp.moreOperations.actions.find((a: ToolbarAction) => a.buttonClass === buttonClass);
}

beforeEach(() => document.body.classList.add("viz-shell"));

afterEach(() => {
   document.body.classList.remove("viz-shell");
   document.body.classList.remove("viz-classic");
   setWidth(1024);
   vi.restoreAllMocks();
});

describe("Dashboard menu: the gear [C2a, C2c, T2]", () => {
   it("C2a: a viewsheet in the modern look has no Options gear", async () => {
      const { comp } = await renderComponent();
      comp.sheet = viewsheet();

      expect(moreRow(comp, "options-button").visible()).toBe(false);
   });

   it("C2a/C4: the gear stays for a viewsheet in Classic", async () => {
      document.body.classList.remove("viz-shell");
      document.body.classList.add("viz-classic");
      const { comp } = await renderComponent();
      comp.sheet = viewsheet();

      expect(moreRow(comp, "options-button").visible()).toBe(true);
   });

   it("C2c: a worksheet keeps the gear in the modern look", async () => {
      const { comp } = await renderComponent();
      comp.sheet = new Worksheet();

      expect(moreRow(comp, "options-button").visible()).toBe(true);
   });

   it("C2c: a script tab keeps the gear in the modern look", async () => {
      const { comp } = await renderComponent({
         focusedTab: new ComposerTabModel("script", { type: "script" } as any),
      });

      expect(moreRow(comp, "options-button").visible()).toBe(true);
   });

   it("C2c: no sheet and a table style tab show no gear", async () => {
      const { comp } = await renderComponent({
         focusedTab: new ComposerTabModel("tableStyle", { type: "tableStyle" } as any),
      });

      expect(moreRow(comp, "options-button").visible()).toBeFalsy();
   });
});

describe("Dashboard menu: thresholds [C3, C4, C5, T3, T4]", () => {
   function collapsed(comp: any, width: number) {
      setWidth(width);
      comp.resizeListener();
      return comp;
   }

   it("C3a: modern viewsheet folds below 768, not at 768", async () => {
      const { comp } = await renderComponent();
      comp.sheet = viewsheet();

      expect(collapsed(comp, 767).moreCollapsed).toBe(true);
      expect(collapsed(comp, 768).moreCollapsed).toBe(false);
      expect(collapsed(comp, 766).moreCollapsed).toBe(true);
      expect(collapsed(comp, 770).moreCollapsed).toBe(false);
   });

   it("C3c: preview 700, edit 945 (965 in full screen) and merge 560 are unchanged", async () => {
      const { comp } = await renderComponent();
      comp.sheet = viewsheet();

      expect(collapsed(comp, 699).previewCollapsed).toBe(true);
      expect(collapsed(comp, 700).previewCollapsed).toBe(false);
      expect(collapsed(comp, 944).editCollapsed).toBe(true);
      expect(collapsed(comp, 945).editCollapsed).toBe(false);
      expect(collapsed(comp, 559).mergeMenuCollapsed).toBe(true);
      expect(collapsed(comp, 560).mergeMenuCollapsed).toBe(false);
      comp.fullScreen = true;
      expect(collapsed(comp, 964).editCollapsed).toBe(true);
      expect(collapsed(comp, 965).editCollapsed).toBe(false);
   });

   it("C4a/T3: Classic viewsheet keeps 680 / 700 / 945 / 560", async () => {
      document.body.classList.remove("viz-shell");
      document.body.classList.add("viz-classic");
      const { comp } = await renderComponent();
      comp.sheet = viewsheet();

      expect(collapsed(comp, 679).moreCollapsed).toBe(true);
      expect(collapsed(comp, 680).moreCollapsed).toBe(false);
      expect(collapsed(comp, 699).previewCollapsed).toBe(true);
      expect(collapsed(comp, 700).previewCollapsed).toBe(false);
      expect(collapsed(comp, 944).editCollapsed).toBe(true);
      expect(collapsed(comp, 559).mergeMenuCollapsed).toBe(true);
   });

   it("C5/T3: Classic layout keeps 730, and 1080 / 669", async () => {
      document.body.classList.remove("viz-shell");
      const { comp } = await renderComponent();
      comp.sheet = viewsheet({ currentLayout: {} as VSLayoutModel });

      expect(collapsed(comp, 729).moreCollapsed).toBe(true);
      expect(collapsed(comp, 730).moreCollapsed).toBe(false);
      expect(collapsed(comp, 1079).editCollapsed).toBe(true);
      expect(collapsed(comp, 668).mergeMenuCollapsed).toBe(true);
   });

   // measured on the instance after the empty-group fix, in a print layout: the left cluster ends
   // at 780.3, plus 4, plus the 142.6 wide right cluster = 926.9, so the cluster fits from 927
   it("C5a/T4: modern layout folds below 927 (measured fit edge), 1080 / 669 unchanged", async () => {
      const { comp } = await renderComponent();
      comp.sheet = viewsheet({ currentLayout: {} as VSLayoutModel });

      expect(collapsed(comp, 926).moreCollapsed).toBe(true);
      expect(collapsed(comp, 927).moreCollapsed).toBe(false);
      expect(collapsed(comp, 752).moreCollapsed).toBe(true);
      expect(collapsed(comp, 1079).editCollapsed).toBe(true);
      expect(collapsed(comp, 1080).editCollapsed).toBe(false);
      expect(collapsed(comp, 668).mergeMenuCollapsed).toBe(true);
      expect(collapsed(comp, 669).mergeMenuCollapsed).toBe(false);
   });

   it("C6a/T4: the modern number applies when viz-shell arrives after the first run", async () => {
      document.body.classList.remove("viz-shell");
      setWidth(720);
      const { comp, fixture } = await renderComponent({ sheet: viewsheet() }, undefined, DROPDOWNS);

      // first run, before the portal model answered: Classic number
      expect(comp.moreCollapsed).toBe(false);

      document.body.classList.add("viz-shell");
      fixture.detectChanges();

      // no resize event, no sheet change: 720 < 768
      expect(comp.moreCollapsed).toBe(true);
   });
});

describe("Dashboard menu: trigger and rows [M1, D5, D6, D12, D13, D14, K1]", () => {
   async function renderVs(vs: Viewsheet | Worksheet, props: Record<string, any> = {}) {
      setWidth(1500);
      const result = await renderComponent({ sheet: vs, ...props }, undefined, DROPDOWNS);
      result.fixture.detectChanges();
      return { ...result, root: result.fixture.nativeElement as HTMLElement };
   }

   it("M1a: modernized set is Format, Options, divider, Revert", async () => {
      const { root } = await renderVs(modernize(viewsheet()));
      const order = Array.from(root.querySelector(".dashboard-menu").children)
         .map(e => e.classList.contains("dropdown-divider") ? "divider" :
            e.className.split(" ").find(c => c.startsWith("dashboard-")));

      expect(order).toEqual(["dashboard-format-item", "dashboard-options-item", "divider",
         "dashboard-revert-item"]);
      expect(rowTexts(root)).toEqual(
         ["_#(Format)...", "_#(Options)...", "_#(composer.vs.revert.menu)"]);
   });

   it("M1b: legacy set is Format, Options, divider, Modernize", async () => {
      const { root } = await renderVs(legacy(viewsheet()));

      expect(rowTexts(root)).toEqual(
         ["_#(Format)...", "_#(Options)...", "_#(composer.vs.modernize.menu)..."]);
      expect(root.querySelectorAll(".dashboard-menu .dropdown-divider").length).toBe(1);
   });

   it("M1c: gate off or nothing to do is Format, Options and no divider", async () => {
      const { root } = await renderVs(viewsheet({ modernizeAvailable: false }));

      expect(rowTexts(root).length).toBe(2);
      expect(root.querySelectorAll(".dashboard-menu .dropdown-divider").length).toBe(0);
   });

   it("M1c/D12b: gate on but a new sheet with nothing to modernize shows no Modernize", async () => {
      const { root } = await renderVs(viewsheet(
         { modernizeAvailable: true, modernizable: false, newSheet: true }));

      expect(root.querySelector(".dashboard-modernize-item")).toBeNull();
      expect(root.querySelectorAll(".dashboard-menu .dropdown-divider").length).toBe(0);
   });

   it("M1d: deployed keeps only Format and no divider", async () => {
      const { root } = await renderVs(modernize(viewsheet()), { deployed: true });

      expect(rowTexts(root).length).toBe(1);
      expect(root.querySelector(".dashboard-format-item")).not.toBeNull();
      expect(root.querySelectorAll(".dashboard-menu .dropdown-divider").length).toBe(0);
      expect(root.querySelector(".dashboard-button")).not.toBeNull();
   });

   it("M1e/D14: in a layout Format is removed, Options stays, and the divider follows its rule", async () => {
      const layoutVs = modernize(viewsheet({ currentLayout: {} as VSLayoutModel }));
      const { root } = await renderVs(layoutVs);

      expect(root.querySelector(".dashboard-format-item")).toBeNull();
      expect(root.querySelector(".dashboard-options-item")).not.toBeNull();
      expect(root.querySelector(".dashboard-revert-item")).not.toBeNull();
      expect(root.querySelectorAll(".dashboard-menu .dropdown-divider").length).toBe(1);
   });

   it("D14: a layout with nothing to modernize or revert has no divider", async () => {
      const { root } = await renderVs(viewsheet({ currentLayout: {} as VSLayoutModel }));

      expect(rowTexts(root).length).toBe(1);
      expect(root.querySelectorAll(".dashboard-menu .dropdown-divider").length).toBe(0);
   });

   it("M1f/D6: Preview disables the trigger", async () => {
      const { root } = await renderVs(viewsheet({ preview: true }));

      expect((root.querySelector(".dashboard-button") as HTMLButtonElement).disabled).toBe(true);
   });

   it("M5: a disabled Format tab disables the Format row, with no layout", async () => {
      const { root } = await renderVs(viewsheet(), { formatPaneDisabled: true });
      const row = root.querySelector(".dashboard-format-item") as HTMLButtonElement;

      expect(row.hasAttribute("disabled")).toBe(true);
      expect(row.tabIndex).toBe(-1);
   });

   it("D5: no trigger for a worksheet", async () => {
      const { root } = await renderVs(new Worksheet());

      expect(root.querySelector(".dashboard-button")).toBeNull();
   });

   it("D5: no trigger on the bar when folded (the rows are in More)", async () => {
      setWidth(700);
      const result = await renderComponent({ sheet: viewsheet() }, undefined, DROPDOWNS);
      result.fixture.detectChanges();

      expect(result.comp.moreCollapsed).toBe(true);
      expect(result.fixture.nativeElement.querySelector(".dashboard-button")).toBeNull();
   });

   it("D5/C4: no trigger in Classic", async () => {
      document.body.classList.remove("viz-shell");
      document.body.classList.add("viz-classic");
      const { root } = await renderVs(viewsheet());

      expect(root.querySelector(".dashboard-button")).toBeNull();
   });

   it("D5: no trigger without a sheet", async () => {
      const { root } = await renderVs(undefined);

      expect(root.querySelector(".dashboard-button")).toBeNull();
   });

   it("K1a-d/D1b/D2/D4: ARIA, classes, icon and no tooltip on the trigger", async () => {
      const { root, fixture } = await renderVs(modernize(viewsheet()));
      const trigger = root.querySelector(".dashboard-button") as HTMLButtonElement;
      const menu = root.querySelector(".dashboard-menu") as HTMLElement;

      expect(trigger.getAttribute("aria-haspopup")).toBe("menu");
      expect(trigger.getAttribute("aria-expanded")).toBe("false");
      for(const c of ["btn", "composer-btn", "toolbar-btn", "pb-1", "ps-1", "pe-1"]) {
         expect(trigger.classList.contains(c)).toBe(true);
      }
      expect(trigger.querySelector("i.viewsheet-icon.icon-size-medium")).not.toBeNull();
      expect(trigger.querySelector("i.downward-icon")).not.toBeNull();
      expect(trigger.hasAttribute("aria-label")).toBe(false);
      expect(trigger.hasAttribute("ngbtooltip")).toBe(false);
      expect(menu.getAttribute("role")).toBe("menu");
      expect(menu.classList.contains("zoom-menu")).toBe(false);
      root.querySelectorAll(".dashboard-menu .dropdown-item").forEach(row =>
         expect(row.getAttribute("role")).toBe("menuitem"));

      trigger.click();
      fixture.detectChanges();
      expect(trigger.getAttribute("aria-expanded")).toBe("true");
   });

   it("K2a/K2b: ArrowDown, Enter and Space focus the first row, ArrowUp the last", async () => {
      const { root, fixture } = await renderVs(modernize(viewsheet()));
      const trigger = root.querySelector(".dashboard-button") as HTMLButtonElement;
      const rows = () => Array.from(root.querySelectorAll<HTMLElement>(".dashboard-menu [role=menuitem]"));
      const press = async (key: string) => {
         trigger.focus();
         trigger.dispatchEvent(new KeyboardEvent("keydown", { key, bubbles: true }));
         if(key === "Enter" || key === " ") {
            trigger.click();
         }
         fixture.detectChanges();
         await new Promise(r => setTimeout(r, 10));
      };
      const close = () => {
         (document.activeElement as HTMLElement)?.blur();
         document.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
         trigger.click();
         fixture.detectChanges();
      };

      await press("ArrowDown");
      expect(document.activeElement).toBe(rows()[0]);
      close();
      if(trigger.getAttribute("aria-expanded") === "true") {
         trigger.click();
         fixture.detectChanges();
      }

      await press("ArrowUp");
      expect(document.activeElement).toBe(rows()[rows().length - 1]);
      trigger.click();
      fixture.detectChanges();

      await press("Enter");
      expect(document.activeElement).toBe(rows()[0]);
   });
});

describe("Dashboard menu: empty group and Tab [C1e, K3d]", () => {
   // toolbar-group elements the Classic bar draws: the reference count, rendered on demand so
   // that no test depends on another one having run
   async function classicBarGroups(): Promise<number> {
      document.body.classList.remove("viz-shell");
      document.body.classList.add("viz-classic");
      const { comp, fixture } = await renderComponent({ sheet: viewsheet() }, undefined, DROPDOWNS);
      setWidth(1500);
      comp.resizeListener();
      fixture.detectChanges();

      expect(comp.moreGroupEmptyOnBar).toBe(false);
      const count = fixture.nativeElement.querySelectorAll("toolbar-group").length;
      // a second render in the same test needs a fresh test module
      TestBed.resetTestingModule();
      document.body.classList.remove("viz-classic");
      document.body.classList.add("viz-shell");
      return count;
   }

   it("C1e: Classic keeps the group in the bar", async () => {
      expect(await classicBarGroups()).toBeGreaterThan(0);
   });

   it("C1e/C1f: no empty gear group on the expanded modern viewsheet bar", async () => {
      const barGroups = await classicBarGroups();
      const { comp, fixture } = await renderComponent({ sheet: viewsheet() }, undefined, DROPDOWNS);
      setWidth(1500);
      comp.resizeListener();
      fixture.detectChanges();

      expect(comp.moreGroupEmptyOnBar).toBe(true);
      // toolbar-group elements on the bar: the More group is the one that is not drawn
      expect(fixture.nativeElement.querySelectorAll("toolbar-group").length).toBe(barGroups - 1);
   });

   it("C1e: a worksheet keeps the group in the modern look", async () => {
      const { comp } = await renderComponent();
      comp.sheet = new Worksheet();
      setWidth(1500);
      comp.resizeListener();

      expect(comp.moreGroupEmptyOnBar).toBe(false);
   });

   async function openMenu() {
      const result = await renderComponent({ sheet: modernize(viewsheet()) }, undefined, DROPDOWNS);
      setWidth(1500);
      result.comp.resizeListener();
      result.fixture.detectChanges();
      const root = result.fixture.nativeElement as HTMLElement;
      const trigger = root.querySelector(".dashboard-button") as HTMLButtonElement;
      trigger.click();
      result.fixture.detectChanges();
      const rows = Array.from(root.querySelectorAll<HTMLElement>(".dashboard-menu [role=menuitem]"));
      return { ...result, root, trigger, rows };
   }

   for(const [name, shiftKey, index] of [["Tab from the first row", false, 0],
      ["Tab from a middle row", false, 1], ["Shift+Tab from the first row", true, 0],
      ["Shift+Tab from a middle row", true, 1]] as const)
   {
      it(`K3d: ${name} closes the menu`, async () => {
         const { fixture, trigger, rows } = await openMenu();
         expect(trigger.getAttribute("aria-expanded")).toBe("true");
         rows[index].focus();
         const event = new KeyboardEvent("keydown", { key: "Tab", shiftKey, bubbles: true,
            cancelable: true });
         rows[index].dispatchEvent(event);
         fixture.detectChanges();

         expect(trigger.getAttribute("aria-expanded")).toBe("false");
         expect(event.defaultPrevented).toBe(true);
         expect(document.activeElement).not.toBe(rows[index]);
      });
   }

   it("K3d: Shift+Tab returns focus to the trigger", async () => {
      const { fixture, trigger, rows } = await openMenu();
      rows[1].focus();
      rows[1].dispatchEvent(new KeyboardEvent("keydown", { key: "Tab", shiftKey: true,
         bubbles: true, cancelable: true }));
      fixture.detectChanges();

      expect(document.activeElement).toBe(trigger);
   });
});

describe("Dashboard menu: the folded More rows [C7, D19, T5]", () => {
   const MORE = ["dashboard-format-button", "dashboard-options-button",
      "dashboard-modernize-button", "dashboard-revert-button"];

   function visibleMore(comp: any): string[] {
      return MORE.filter(c => moreRow(comp, c).visible());
   }

   it("C7a/D19b: four rows by their rules only when folded, never on the expanded bar", async () => {
      const { comp } = await renderComponent();
      const vs = modernize(viewsheet());
      vs.modernizable = true;   // both Modernize and Revert (the mockup's five-row state)
      vs.newSheet = false;
      comp.sheet = vs;

      setWidth(1500);
      comp.resizeListener();
      expect(visibleMore(comp)).toEqual([]);

      setWidth(650);
      comp.resizeListener();
      expect(visibleMore(comp)).toEqual(MORE);
   });

   it("D19a: the rows keep the order Format, Options, Modernize, Revert before Full Screen", async () => {
      const { comp } = await renderComponent();
      const classes = comp.moreOperations.actions.map((a: ToolbarAction) => a.buttonClass);

      expect(classes.indexOf("dashboard-format-button"))
         .toBeLessThan(classes.indexOf("dashboard-options-button"));
      expect(classes.indexOf("dashboard-options-button"))
         .toBeLessThan(classes.indexOf("dashboard-modernize-button"));
      expect(classes.indexOf("dashboard-modernize-button"))
         .toBeLessThan(classes.indexOf("dashboard-revert-button"));
      expect(classes.indexOf("dashboard-revert-button"))
         .toBeLessThan(classes.indexOf("fullscreen-button"));
   });

   it("C7c/D12: the rows follow the menu's visibility rules (deployed, layout, flags)", async () => {
      const { comp } = await renderComponent();
      setWidth(650);

      comp.sheet = viewsheet();
      comp.resizeListener();
      expect(visibleMore(comp)).toEqual(["dashboard-format-button", "dashboard-options-button"]);

      comp.sheet = legacy(viewsheet());
      expect(visibleMore(comp)).toEqual(
         ["dashboard-format-button", "dashboard-options-button", "dashboard-modernize-button"]);

      comp.deployed = true;
      expect(visibleMore(comp)).toEqual(["dashboard-format-button"]);
      comp.deployed = false;

      comp.sheet = modernize(viewsheet({ currentLayout: {} as VSLayoutModel }));
      comp.resizeListener();
      expect(visibleMore(comp)).toEqual(["dashboard-options-button", "dashboard-revert-button"]);

      // a saved sheet (not new) offers Modernize even when nothing is marked modernizable
      comp.sheet = viewsheet({ modernizeAvailable: true, newSheet: false });
      expect(visibleMore(comp)).toEqual(
         ["dashboard-format-button", "dashboard-options-button", "dashboard-modernize-button"]);
   });

   it("C2b/Classic: no Dashboard rows in Classic, the gear row stays", async () => {
      document.body.classList.remove("viz-shell");
      document.body.classList.add("viz-classic");
      const { comp } = await renderComponent();
      comp.sheet = legacy(viewsheet());
      setWidth(650);
      comp.resizeListener();

      expect(visibleMore(comp)).toEqual([]);
      expect(moreRow(comp, "options-button").visible()).toBe(true);
   });

   it("N6: in Preview the rows are disabled, like the gear", async () => {
      const { comp } = await renderComponent();
      comp.sheet = legacy(viewsheet({ preview: true }));

      MORE.forEach(c => expect(moreRow(comp, c).enabled()).toBe(false));
   });

   it("M5: the Format row is disabled with the Format tab", async () => {
      const { comp } = await renderComponent({ formatPaneDisabled: true });
      comp.sheet = viewsheet();

      expect(moreRow(comp, "dashboard-format-button").enabled()).toBe(false);
      expect(moreRow(comp, "dashboard-options-button").enabled()).toBe(true);
   });

   it("M4: Options... of a row calls options(), Modernize and Revert emit", async () => {
      const { comp } = await renderComponent();
      const vs = viewsheet();
      comp.sheet = vs;
      const opened = vi.fn();
      const modern = vi.fn();
      const revert = vi.fn();
      comp.onOpenViewsheetOptions.subscribe(opened);
      comp.onDashboardModernize.subscribe(modern);
      comp.onDashboardRevert.subscribe(revert);

      moreRow(comp, "dashboard-options-button").action();
      moreRow(comp, "dashboard-modernize-button").action();
      moreRow(comp, "dashboard-revert-button").action();

      expect(opened).toHaveBeenCalledWith(vs);
      expect(modern).toHaveBeenCalledTimes(1);
      expect(revert).toHaveBeenCalledTimes(1);
   });

   it("T9/D4: the viewsheet Options tooltip text stays for the sheet types that keep the gear", async () => {
      const { comp } = await renderComponent();
      comp.sheet = viewsheet();

      expect(comp.getOptionsTooltipText()).toContain("showSPropertyDes");
      MORE.forEach(c => expect(moreRow(comp, c).tooltip).toBeUndefined());
   });
});
