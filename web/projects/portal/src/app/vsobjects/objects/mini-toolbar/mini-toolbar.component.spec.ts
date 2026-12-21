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
import { Component, DebugElement } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { Subject } from "rxjs";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AssemblyAction } from "../../../common/action/assembly-action";
import { AssemblyActionGroup } from "../../../common/action/assembly-action-group";
import { ContextProvider } from "../../context-provider.service";
import { DebounceService } from "../../../widget/services/debounce.service";
import { DataTipService } from "../data-tip/data-tip.service";
import { PopComponentService } from "../data-tip/pop-component.service";
import { VSDataTipDirective } from "../data-tip/vs-data-tip.directive";
import { NavigationKeys } from "../navigation-keys";
import { MiniToolbar } from "./mini-toolbar.component";
import { ESCAPE_RETURNED_ATTR } from "../../../widget/fixed-dropdown/actions-contextmenu.component";
import { MiniToolbarService } from "./mini-toolbar.service";
import { StripGlyphTone } from "./strip-glyph-tone";

// Mirrors the real composition in vs-object-container.component.html: a <mini-toolbar> that
// also carries [VSDataTip][miniToolbar]=true, plus the assembly's own main element (looked up
// by id inside VSDataTipDirective.ngDoCheck) that the data tip popup is positioned relative to.
@Component({
   standalone: true,
   imports: [MiniToolbar, VSDataTipDirective],
   template: `
      <div id="Tip1_main"></div>
      <mini-toolbar VSDataTip [dataTipName]="'Tip1'" [miniToolbar]="true"
         [assembly]="'Tip1'" [top]="500" [left]="500" [width]="200">
      </mini-toolbar>
   `
})
class TestApp {
}

@Component({
   standalone: true,
   imports: [MiniToolbar],
   template: `
      <mini-toolbar [anchorInTitleLane]="true" [richTitleLane]="true" [width]="200"></mini-toolbar>
   `
})
class RichLaneHostComponent {
}

@Component({
   standalone: true,
   imports: [MiniToolbar],
   template: `
      <mini-toolbar [anchorInTitleLane]="true" [richTitleLane]="richTitleLane" [width]="200"
         [actions]="actions" [leadingItems]="leadingItems" [revealShift]="revealShift"
         (pillWidthChange)="widths.push($event)"></mini-toolbar>
   `
})
class PillHostComponent {
   richTitleLane = true;
   leadingItems: any[] = [];
   revealShift = 0;
   actions: any = { showingActions: [new AssemblyActionGroup([makeAction("chart show-data")])] };
   widths: number[] = [];
}

describe("MiniToolbar Tests", () => {
   let fixture: ComponentFixture<TestApp>;
   let miniToolbarDebugEl: DebugElement;
   let dataTipService: any;

   function toolbarDiv(): HTMLElement {
      return miniToolbarDebugEl.nativeElement.querySelector(".mini-toolbar");
   }

   beforeEach(() => {
      dataTipService = {
         isDataTip: vi.fn((name: string) => name === "Tip1"),
         isCurrentDataTip: vi.fn(() => false),
         isDataTipVisible: vi.fn(() => false),
         isFrozen: vi.fn(() => false),
         getVSObjectId: vi.fn(() => "Tip1_main"),
         dataTipX: 100,
         dataTipY: 200,
         dataTipName: "Tip1",
         dataTipAlpha: 1,
         scrolled: new Subject<void>(),
         viewerOffset: {width: 1000, height: 1000, scrollLeft: 0, scrollTop: 0}
      };

      TestBed.configureTestingModule({
         imports: [TestApp],
         providers: [
            {provide: DataTipService, useValue: dataTipService},
            {
               provide: PopComponentService,
               useValue: {
                  getPopComponent: vi.fn(() => null),
                  hasPopUpComponentShowing: vi.fn(() => false),
                  getPopInfo: vi.fn(() => null),
                  isPopComponentShow: vi.fn(() => false)
               }
            },
            {provide: DebounceService, useValue: {debounce: vi.fn(), cancel: vi.fn()}},
            {
               provide: ContextProvider,
               useValue: {composer: false, vsWizard: false, binding: false}
            },
            MiniToolbarService
         ]
      });

      fixture = TestBed.createComponent(TestApp);
      miniToolbarDebugEl = fixture.debugElement.query(By.directive(MiniToolbar));
   });

   // Bug #76399: while this mini-toolbar is the active, visible data tip, VSDataTipDirective
   // (co-located via [VSDataTip][miniToolbar]=true) imperatively owns its position. Before the
   // fix, MiniToolbar's own [style.top.px]/[style.left.px] template bindings independently wrote
   // the static `top`/`left` Inputs to the same element and -- because MiniToolbar's child view
   // refreshes after the parent-view directive's ngDoCheck on the very same change detection
   // pass -- clobbered the directive's correct value back to the static one whenever the static
   // binding's own value changed (e.g. because a toolbar action's visibility changed the
   // computed `left`). This asserts the directive's mouse-tracked value wins and stays applied,
   // not the static `top`/`left` Inputs (500/500), when the tip is active.
   it("lets VSDataTipDirective own the position while this is the active data tip", () => {
      dataTipService.isCurrentDataTip.mockReturnValue(true);
      dataTipService.isDataTipVisible.mockReturnValue(true);

      fixture.detectChanges();

      const div = toolbarDiv();
      expect(div.style.left).toBe("101px");
      expect(div.style.top).toBe("173px");
      expect(div.style.left).not.toBe("500px");
   });

   // Control: when this mini-toolbar is not an active data tip (the ordinary case for the vast
   // majority of mini-toolbars), the static top/left Inputs still drive its position exactly as
   // before this fix.
   it("uses the static top/left Inputs when not an active data tip", () => {
      fixture.detectChanges();

      const div = toolbarDiv();
      expect(div.style.left).toBe("500px");
      // topY = top - miniToolbarHeight(28, gate off) since top(500) > minTop(20)
      expect(div.style.top).toBe("472px");
   });
});

// The topY math is pure and depends only on `top`, the context flags, and the pop-component check,
// so we construct the component directly with light mocks rather than through TestBed.
function makeToolbar(): MiniToolbar {
   const contextProvider: any = { composer: false, vsWizard: false, binding: false };
   // getNextAction()/getPreviousAction() defer focus-moving to a setTimeout that queries
   // ".bd-selected-cell" and calls .focus() on it; stub both so that deferred callback (which
   // fires after the test body returns) does not throw against a bare {}.
   const element: any = { nativeElement: { querySelector: () => ({ focus: () => {} }) } };
   const miniToolbarService: any = {};
   const popComponentService: any = { isPopComponentShow: () => false };
   // No co-located [VSDataTip] directive, so isActiveDataTip is false and topY stays numeric.
   const comp = new MiniToolbar(contextProvider, element, miniToolbarService, popComponentService,
                                null);
   comp.assembly = "Chart1";
   return comp;
}

function makeAction(id: string, overrides: Partial<AssemblyAction> = {}): AssemblyAction {
   return {
      id: () => id,
      label: () => id,
      icon: () => "icon",
      visible: () => true,
      enabled: () => true,
      action: vi.fn(),
      ...overrides
   };
}

// Bypasses the AbstractVSActions contract entirely: MiniToolbar.getActions() only ever reads
// showingActions off whatever is assigned to `actions`, so a bare object with that property is
// sufficient and keeps these tests decoupled from AbstractVSActions' own fit-ladder logic
// (covered separately in abstract-vs-actions.spec.ts).
function setShowingActions(comp: MiniToolbar, groups: AssemblyActionGroup[]): void {
   comp.actions = { showingActions: groups } as any;
   comp.ngOnChanges({ actions: {} as any });
}

describe("MiniToolbar.topY", () => {
   it("positions the toolbar 28px above the object when the gate is off", () => {
      const comp = makeToolbar();
      comp.top = 100;
      expect(comp.topY).toBe(72); // 100 - 28 - 0
   });

   it("positions the toolbar 26px above the object under the assembly's own vizModern", () => {
      const comp = makeToolbar();
      comp.actions = { getModel: () => ({ vizModern: true }) } as any;
      comp.top = 100;
      expect(comp.topY).toBe(74); // 100 - 26 - 0
   });

   it("stops subtracting its own height when anchored", () => {
      const comp = makeToolbar();
      comp.top = 200;
      comp.anchorInTitleLane = true;

      expect(comp.topY).toBe(200);
   });

   it("still floats above the assembly when not anchored", () => {
      const comp = makeToolbar();
      comp.top = 200;
      comp.anchorInTitleLane = false;

      expect(comp.topY).toBeLessThan(200);
   });

   // Max mode mounts the strip through vs-object-view with [top]="0" [forceAbove]="true". forceAbove
   // bypasses the minTop guard that otherwise keeps this branch positive, so the strip lands above
   // its own origin — clipped by the host's overflow-y: hidden, or drawn off-canvas. Either way the
   // enlarged toolbar never appears. There is no space above origin to float into, so floor it.
   it("never positions the strip above its own origin (max mode: top 0 with forceAbove)", () => {
      const comp = makeToolbar();
      comp.top = 0;
      comp.forceAbove = true;

      expect(comp.topY).toBe(0);
   });

   it("floors at the origin under the gate too", () => {
      const comp = makeToolbar();
      comp.actions = { getModel: () => ({ vizModern: true }) } as any;
      comp.top = 0;
      comp.forceAbove = true;

      expect(comp.topY).toBe(0);
   });

   it("still floats above a low assembly that has room, rather than flooring everything", () => {
      const comp = makeToolbar();
      comp.top = 40;
      comp.forceAbove = true;

      expect(comp.topY).toBe(12); // 40 - 28 - 0, unchanged by the floor
   });
});

// isFocused(i, j) and doAction() key off the group/action indices produced by the two @for loops
// in the template (displayActions -> group index i, group.actions -> action index j). Written
// before the Step 8 template restructure (splitting the kebab out of the mobile-guarded button
// container into its own element) specifically because that restructure changes what gets
// iterated — if it ever renumbers the surviving action buttons, these break and catch it.
describe("MiniToolbar focus indices", () => {
   it("reports isFocused only for the exact group/action landed on by forward navigation", () => {
      const comp = makeToolbar();
      setShowingActions(comp, [
         new AssemblyActionGroup([makeAction("chart show-data"), makeAction("chart open-max-mode")]),
         new AssemblyActionGroup([makeAction("more actions")])
      ]);

      comp.forceShow = true; // group 0, action 0
      comp.navigate(NavigationKeys.RIGHT); // group 0, action 1
      comp.navigate(NavigationKeys.RIGHT); // group 1, action 0 - the trailing kebab action

      expect(comp.isFocused(1, 0)).toBe(true);
      expect(comp.isFocused(0, 1)).toBe(false);
      expect(comp.isFocused(0, 0)).toBe(false);
   });

   it("keeps the kebab's index stable when it shares a group with an action button", () => {
      const comp = makeToolbar();
      setShowingActions(comp, [
         new AssemblyActionGroup([makeAction("chart show-data")]),
         new AssemblyActionGroup([makeAction("chart open-max-mode"), makeAction("more actions")])
      ]);

      comp.forceShow = true; // group 0, action 0
      comp.navigate(NavigationKeys.RIGHT); // group 1, action 0
      comp.navigate(NavigationKeys.RIGHT); // group 1, action 1 - the kebab, second in its group

      expect(comp.isFocused(1, 1)).toBe(true);
      expect(comp.isFocused(1, 0)).toBe(false);
   });

   it("skips invisible and disabled actions when navigating backward onto the kebab", () => {
      const comp = makeToolbar();
      setShowingActions(comp, [
         new AssemblyActionGroup([
            makeAction("chart show-data", { visible: () => false }),
            makeAction("chart open-max-mode", { enabled: () => false })
         ]),
         new AssemblyActionGroup([makeAction("more actions")])
      ]);

      comp.forceShow = true; // lands on group 1, action 0: the only visible+enabled action

      expect(comp.isFocused(1, 0)).toBe(true);
   });

   it("doAction stops the click from propagating and invokes the action", () => {
      const comp = makeToolbar();
      const action = makeAction("more actions");
      const event: any = { stopPropagation: vi.fn() };

      comp.doAction(action, event);

      expect(event.stopPropagation).toHaveBeenCalledTimes(1);
      expect(action.action).toHaveBeenCalledWith(event);
   });
});

// #84579: the kebab and the "more" button announce the menu they open, for a modern assembly only
describe("MiniToolbar.isMenuTrigger (#84579)", () => {
   it("is true for the kebab and the menu button of a modern assembly", () => {
      const comp = makeToolbar();
      comp.actions = { getModel: () => ({ vizModern: true }) } as any;

      expect(comp.isMenuTrigger(makeAction("more actions"))).toBe(true);
      expect(comp.isMenuTrigger(makeAction("menu actions"))).toBe(true);
      expect(comp.isMenuTrigger(makeAction("chart show-data"))).toBe(false);
   });

   it("is false for a classic assembly, so its markup stays as on main", () => {
      const comp = makeToolbar();
      comp.actions = { getModel: () => ({ vizModern: false }) } as any;

      expect(comp.isMenuTrigger(makeAction("more actions"))).toBe(false);
      expect(comp.isMenuTrigger(makeAction("menu actions"))).toBe(false);
   });
});

describe("MiniToolbar kebab split (Step 8)", () => {
   it("does not split when not anchored, so non-chart/gate-off rendering is untouched", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = false;
      setShowingActions(comp, [
         new AssemblyActionGroup([makeAction("chart show-data"), makeAction("more actions")])
      ]);

      expect(comp.kebabAction).toBeNull();
      expect(comp.actionButtonGroups).toBe(comp.displayActions);
   });

   it("splits the trailing kebab out of the last group when anchored", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = true;
      setShowingActions(comp, [
         new AssemblyActionGroup([makeAction("chart show-data")]),
         new AssemblyActionGroup([makeAction("chart open-max-mode"), makeAction("more actions")])
      ]);

      expect(comp.kebabAction.id()).toBe("more actions");
      const ids = comp.actionButtonGroups
         .reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);
      expect(ids).toEqual(["chart show-data", "chart open-max-mode"]);
   });

   it("leaves earlier groups untouched and only trims the last one", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = true;
      const group0 = new AssemblyActionGroup([makeAction("chart show-data")]);
      setShowingActions(comp, [
         group0,
         new AssemblyActionGroup([makeAction("more actions")])
      ]);

      expect(comp.actionButtonGroups[0]).toBe(group0);
   });

   it("finds no kebab when anchored but the last action isn't the resident kebab", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = true;
      setShowingActions(comp, [
         new AssemblyActionGroup([makeAction("chart show-data"), makeAction("chart edit")])
      ]);

      expect(comp.kebabAction).toBeNull();
      expect(comp.actionButtonGroups).toBe(comp.displayActions);
   });

   it("finds no kebab when anchored and displayActions is empty (below the 32px floor)", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = true;
      setShowingActions(comp, []);

      expect(comp.kebabAction).toBeNull();
      expect(comp.actionButtonGroups).toEqual([]);
   });

   it("isKebabFocused tracks focus landing on the kebab's slot in the untrimmed list", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = true;
      setShowingActions(comp, [
         new AssemblyActionGroup([makeAction("chart show-data")]),
         new AssemblyActionGroup([makeAction("more actions")])
      ]);

      expect(comp.isKebabFocused()).toBe(false);

      comp.forceShow = true; // group 0, action 0
      comp.navigate(NavigationKeys.RIGHT); // group 1, action 0 - the kebab

      expect(comp.isKebabFocused()).toBe(true);
   });

   it("a rich title lane keeps the kebab in the strip", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = true;
      comp.richTitleLane = true;
      setShowingActions(comp, [
         new AssemblyActionGroup([makeAction("chart show-data")]),
         new AssemblyActionGroup([makeAction("chart open-max-mode"), makeAction("more actions")])
      ]);

      expect(comp.kebabResident).toBe(false);
      expect(comp.kebabAction).toBeNull();
      const last = comp.actionButtonGroups[comp.actionButtonGroups.length - 1];
      expect(last.actions[last.actions.length - 1].id()).toBe("more actions");
   });

   describe("rich lane host class", () => {
      function richLaneHost(mobileDevice: boolean): HTMLElement {
         TestBed.configureTestingModule({
            imports: [RichLaneHostComponent],
            providers: [
               { provide: ContextProvider, useValue: { composer: false, vsWizard: false, binding: false } },
               { provide: MiniToolbarService, useValue: {} },
               { provide: PopComponentService, useValue: { isPopComponentShow: () => false } }
            ]
         });
         const fixture = TestBed.createComponent(RichLaneHostComponent);
         const toolbar = fixture.debugElement.query(By.directive(MiniToolbar))
            .componentInstance as MiniToolbar;
         toolbar.mobileDevice = mobileDevice;
         fixture.detectChanges();
         return fixture.nativeElement.querySelector(".mini-toolbar");
      }

      it("marks the strip on a device that can hover", () => {
         expect(richLaneHost(false).classList.contains("mini-toolbar--rich-lane")).toBe(true);
      });

      it("a rich title lane on a mobile device changes nothing", () => {
         expect(richLaneHost(true).classList.contains("mini-toolbar--rich-lane")).toBe(false);
      });
   });

   describe("rich lane pill width", () => {
      let observed: { callback: () => void, target: Element }[];

      beforeEach(() => {
         observed = [];
         vi.stubGlobal("ResizeObserver", class {
            constructor(private readonly callback: () => void) {
            }

            observe(target: Element): void {
               observed.push({ callback: this.callback, target });
            }

            unobserve(): void {
            }

            disconnect(): void {
               observed = observed.filter(o => o.callback !== this.callback);
            }
         });
      });

      afterEach(() => {
         vi.unstubAllGlobals();
      });

      function pillHost(richTitleLane: boolean): ComponentFixture<PillHostComponent> {
         TestBed.configureTestingModule({
            imports: [PillHostComponent],
            providers: [
               { provide: ContextProvider, useValue: { composer: false, vsWizard: false, binding: false } },
               { provide: MiniToolbarService, useValue: { getActionsWidth: () => 0 } },
               { provide: PopComponentService, useValue: { isPopComponentShow: () => false } }
            ]
         });
         const fixture = TestBed.createComponent(PillHostComponent);
         fixture.componentInstance.richTitleLane = richTitleLane;
         fixture.detectChanges();
         return fixture;
      }

      it("emits the measured pill width on a rich lane", () => {
         const fixture = pillHost(true);
         const pill = fixture.nativeElement.querySelector(".mini-toolbar-container");
         Object.defineProperty(pill, "offsetWidth", { configurable: true, value: 72 });

         expect(observed.map(o => o.target)).toEqual([pill]);
         observed[0].callback();
         observed[0].callback();
         expect(fixture.componentInstance.widths).toEqual([72]);

         fixture.destroy();
         expect(observed).toEqual([]);
      });

      it("adds the state marker's width and the gap before the pill, as both show on reveal", () => {
         const fixture = pillHost(true);
         fixture.componentInstance.leadingItems = [
            { id: "states", icon: "filter-active-icon", tooltip: "Brush: Region = North",
              states: [{ kind: "brush", text: "Region = North", scope: "dashboard", own: true }] }
         ];
         fixture.detectChanges();
         const pill = fixture.nativeElement.querySelector(".mini-toolbar-container");
         const lead = fixture.nativeElement.querySelector(".mini-toolbar-leading");
         Object.defineProperty(pill, "offsetWidth", { configurable: true, value: 72 });
         Object.defineProperty(lead, "offsetWidth", { configurable: true, value: 28 });
         pill.style.marginLeft = "4px";

         expect(observed.map(o => o.target)).toEqual([pill, lead]);
         observed[0].callback();
         expect(fixture.componentInstance.widths).toEqual([104]);

         // the marker goes when its states are cleared, and the gap with it
         fixture.componentInstance.leadingItems = [];
         fixture.detectChanges();
         expect(observed.map(o => o.target)).toEqual([pill]);
         observed[0].callback();
         expect(fixture.componentInstance.widths).toEqual([104, 72]);
         fixture.destroy();
      });

      it("counts the labelled way back from max mode in the marker's width", () => {
         const fixture = pillHost(true);
         fixture.componentInstance.leadingItems = [
            { id: "states", icon: "filter-active-icon", tooltip: "Brush: Region = North",
              states: [{ kind: "brush", text: "Region = North", scope: "dashboard", own: true }] },
            { id: "exit-max-mode", icon: "contract-icon", tooltip: "Back to dashboard (Esc)",
              label: "Back to dashboard", trailing: true, actionId: "chart close-max-mode" }
         ];
         fixture.detectChanges();
         const pill = fixture.nativeElement.querySelector(".mini-toolbar-container");
         const lead: HTMLElement = fixture.nativeElement.querySelector(".mini-toolbar-leading");
         const trail: HTMLElement = fixture.nativeElement.querySelector(".mini-toolbar-trailing");

         // the chip is right of the strip and measured with it, so its label widens the strip
         expect(trail.querySelector(".mini-toolbar-chip-text").textContent).toBe("Back to dashboard");
         expect(lead.querySelector(".mini-toolbar-chip-text")).toBeNull();
         expect(pill.nextElementSibling).toBe(trail);
         expect(observed.map(o => o.target)).toEqual([pill, lead, trail]);

         Object.defineProperty(pill, "offsetWidth", { configurable: true, value: 72 });
         Object.defineProperty(lead, "offsetWidth", { configurable: true, value: 28 });
         Object.defineProperty(trail, "offsetWidth", { configurable: true, value: 132 });
         pill.style.marginLeft = "4px";
         observed[1].callback();
         expect(fixture.componentInstance.widths).toEqual([236]);
         fixture.destroy();
      });

      it("does not measure a strip outside a rich lane", () => {
         const fixture = pillHost(false);

         expect(fixture.nativeElement.querySelector(".mini-toolbar-container")).not.toBeNull();
         expect(observed).toEqual([]);
      });

      it("hands the revealed strip's step aside to its styles, and nothing without one", () => {
         const fixture = pillHost(true);
         const host: HTMLElement = fixture.nativeElement.querySelector(".mini-toolbar");

         expect(host.style.getPropertyValue("--mini-toolbar-reveal-shift")).toBe("");
         expect(host.getAttribute("style")).not.toContain("reveal-shift");

         fixture.componentInstance.revealShift = 120;
         fixture.detectChanges();
         expect(host.style.getPropertyValue("--mini-toolbar-reveal-shift")).toBe("120px");
         // the box stays the width it is given
         expect(host.style.width).toBe("200px");

         fixture.componentInstance.revealShift = 0;
         fixture.detectChanges();
         expect(host.style.getPropertyValue("--mini-toolbar-reveal-shift")).toBe("");
         fixture.destroy();
      });
   });

   describe("rich lane pill over an info button", () => {
      let hits: Element[];
      let saved: PropertyDescriptor | undefined;
      let info: HTMLElement;

      beforeEach(() => {
         hits = [];
         saved = Object.getOwnPropertyDescriptor(document, "elementsFromPoint");
         Object.defineProperty(document, "elementsFromPoint", {
            configurable: true, value: () => hits
         });
         info = document.createElement("button");
         info.className = "rich-title-info";
      });

      afterEach(() => {
         if(saved) {
            Object.defineProperty(document, "elementsFromPoint", saved);
         }
         else {
            delete (document as any).elementsFromPoint;
         }
      });

      function pillHost(richTitleLane: boolean): ComponentFixture<PillHostComponent> {
         TestBed.configureTestingModule({
            imports: [PillHostComponent],
            providers: [
               { provide: ContextProvider, useValue: { composer: false, vsWizard: false, binding: false } },
               { provide: MiniToolbarService, useValue: { getActionsWidth: () => 0 } },
               { provide: PopComponentService, useValue: { isPopComponentShow: () => false } }
            ]
         });
         const fixture = TestBed.createComponent(PillHostComponent);
         fixture.componentInstance.richTitleLane = richTitleLane;
         fixture.debugElement.query(By.directive(MiniToolbar))
            .componentInstance.mobileDevice = false;
         fixture.detectChanges();
         return fixture;
      }

      function aside(fixture: ComponentFixture<PillHostComponent>): boolean {
         return fixture.nativeElement.querySelector(".mini-toolbar")
            .classList.contains("mini-toolbar--info-aside");
      }

      function moveOverPill(fixture: ComponentFixture<PillHostComponent>): void {
         fixture.nativeElement.querySelector(".mini-toolbar-container button")
            .dispatchEvent(new MouseEvent("mousemove", { bubbles: true, clientX: 40, clientY: 8 }));
      }

      it("steps aside while the pointer is over an info button under it", () => {
         const fixture = pillHost(true);

         moveOverPill(fixture);
         expect(aside(fixture)).toBe(false);

         hits = [info];
         moveOverPill(fixture);
         expect(aside(fixture)).toBe(true);

         // still over the info button
         document.dispatchEvent(new MouseEvent("mousemove", { clientX: 41, clientY: 8 }));
         expect(aside(fixture)).toBe(true);

         // the pointer leaves it
         hits = [];
         document.dispatchEvent(new MouseEvent("mousemove", { clientX: 90, clientY: 8 }));
         expect(aside(fixture)).toBe(false);

         fixture.destroy();
      });

      it("returns when the strip goes", () => {
         const fixture = pillHost(true);
         hits = [info];
         moveOverPill(fixture);
         expect(aside(fixture)).toBe(true);
         const remove = vi.spyOn(document, "removeEventListener");

         try {
            fixture.destroy();
            expect(remove).toHaveBeenCalledWith("mousemove", expect.any(Function), true);
         }
         finally {
            remove.mockRestore();
         }
      });

      it("a lane that stops being rich steps back and stops watching", () => {
         const fixture = pillHost(true);
         hits = [info];
         moveOverPill(fixture);
         expect(aside(fixture)).toBe(true);

         fixture.componentInstance.richTitleLane = false;
         fixture.detectChanges();
         expect(aside(fixture)).toBe(false);

         moveOverPill(fixture);
         expect(aside(fixture)).toBe(false);
         fixture.destroy();
      });

      it("a strip outside a rich lane never steps aside", () => {
         const fixture = pillHost(false);
         hits = [info];

         moveOverPill(fixture);

         expect(aside(fixture)).toBe(false);
         fixture.destroy();
      });
   });
});

// Important 3: below the 32px control floor, AbstractVSActions.showingActions leaves both
// actionButtonGroups and kebabAction empty for an anchored strip. Without a guard,
// .mini-toolbar-container would still render — bordered, backgrounded, and (once the
// assembly-hover reveal fires) fully opaque — the one rung the fit ladder says should show no
// chrome at all.
//
// The same emptiness reaches the container off the anchored path, which is what dense does:
// isAnchoredResident() is false there, so the host passes anchorInTitleLane false while
// isAnchoredChromeSuppressed() empties the action list. The guard therefore cannot be conditioned
// on being anchored.
describe("MiniToolbar.showToolbarContainer", () => {
   // This read "mirrors !mobileDevice when not anchored, regardless of content" until 2026-08-20,
   // which recorded the pre-existing behaviour rather than a rule. Dense disproved it: an anchored
   // type at dense is un-anchored by the host *and* has its whole action list suppressed, so
   // "regardless of content" drew an empty bordered pill above the card.
   it("hides the container when not anchored and there is nothing to show", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = false;
      comp.mobileDevice = false;
      setShowingActions(comp, []);

      expect(comp.showToolbarContainer).toBe(false);
   });

   it("shows the container when not anchored and actions survive", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = false;
      comp.mobileDevice = false;
      setShowingActions(comp, [new AssemblyActionGroup([makeAction("chart show-data")])]);

      expect(comp.showToolbarContainer).toBe(true);
   });

   it("stays hidden on mobile off the anchored path even with actions", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = false;
      comp.mobileDevice = true;
      setShowingActions(comp, [new AssemblyActionGroup([makeAction("chart show-data")])]);

      expect(comp.showToolbarContainer).toBe(false);
   });

   it("hides the container when anchored with nothing to show (below the floor)", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = true;
      comp.mobileDevice = false;
      setShowingActions(comp, []);

      expect(comp.showToolbarContainer).toBe(false);
   });

   it("shows the container when anchored and only the kebab survives (32-56px band)", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = true;
      setShowingActions(comp, [new AssemblyActionGroup([makeAction("more actions")])]);

      expect(comp.showToolbarContainer).toBe(true);
   });

   it("hides the container on mobile even when anchored -- mobile has its own toolbar", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = true;
      comp.mobileDevice = true;
      setShowingActions(comp, [new AssemblyActionGroup([makeAction("more actions")])]);

      expect(comp.showToolbarContainer).toBe(false);
   });

   it("shows the container when anchored with action buttons present", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = true;
      setShowingActions(comp, [
         new AssemblyActionGroup([makeAction("chart show-data"), makeAction("more actions")])
      ]);

      expect(comp.showToolbarContainer).toBe(true);
   });
});

// The way back from max mode sits at the strip's right end and an enlarged selection strip sizes
// its controls to the lane (#84716).
describe("MiniToolbar trailing item and lane-sized controls", () => {
   const exit = { id: "exit-max-mode", icon: "contract-icon", tooltip: "Back to dashboard (Esc)",
      label: "Back to dashboard", trailing: true, actionId: "selection-list close-max-mode" };
   const state = { id: "drill-filter", icon: "filter-active-icon", tooltip: "t" };

   function strip(): MiniToolbar {
      const comp = makeToolbar();
      comp.mobileDevice = false;
      return comp;
   }

   it("splits the trailing item from the leading ones, on every strip that draws chrome", () => {
      for(const set of [(c: MiniToolbar) => c.anchorInTitleLane = true,
                        (c: MiniToolbar) => c.cornerKebab = true])
      {
         const comp = strip();
         set(comp);
         comp.leadingItems = [state, exit];

         expect(comp.shownLeadingItems).toEqual([state]);
         expect(comp.shownTrailingItems).toEqual([exit]);
      }

      const float = strip();
      float.enlargedStrip = true;
      float.alignEnd = true;
      float.vizModern = true;
      float.leadingItems = [exit];
      expect(float.floatStrip).toBe(true);
      expect(float.shownTrailingItems).toEqual([exit]);
   });

   it("draws nothing on a strip with no chrome or on touch", () => {
      const plain = strip();
      plain.leadingItems = [exit];
      expect(plain.shownTrailingItems).toEqual([]);

      const touch = strip();
      touch.anchorInTitleLane = true;
      touch.mobileDevice = true;
      touch.leadingItems = [exit];
      expect(touch.shownTrailingItems).toEqual([]);
   });

   it("sizes an enlarged strip's controls to its lane: 3px clear, 18px to 24px", () => {
      const comp = strip();
      comp.enlargedStrip = true;
      comp.vizModern = true;

      expect(comp.controlHeight).toBeNull();
      const heights: number[][] = [];

      for(const lane of [20, 26, 30, 40]) {
         comp.laneHeight = lane;
         heights.push([comp.controlHeight, comp.topY]);
      }

      // lane 20 floors at 18, 26 takes 20, 30 and up cap at 24; each row is centred in its lane
      expect(heights).toEqual([[18, 1], [20, 3], [24, 3], [24, 8]]);

      // a lane that starts below a 1px card border takes the controls down with it
      comp.laneHeight = 26;
      comp.laneTop = 1;
      expect(comp.topY).toBe(4);
   });

   it("fits the corner kebab's controls to a short title lane, and keeps 26px where there is none", () => {
      const comp = strip();
      comp.cornerKebab = true;
      comp.vizModern = true;

      // no title lane: the 26px circle stays
      expect(comp.cornerControlHeight).toBeNull();

      const heights: number[] = [];

      for(const lane of [20, 22, 25]) {
         comp.laneHeight = lane;
         heights.push(comp.cornerControlHeight);
      }

      // 3px clear above and below, 18px to 24px (the dense lane is 20px)
      expect(heights).toEqual([18, 18, 19]);

      // the corner strip is positioned by the host; only the size is the strip's
      expect(comp.controlHeight).toBeNull();

      comp.mobileDevice = true;
      expect(comp.cornerControlHeight).toBeNull();
   });

   it("leaves a classic corner kebab and a non-corner strip at their fixed height", () => {
      const classic = strip();
      classic.cornerKebab = true;
      classic.vizModern = false;
      classic.laneHeight = 20;
      expect(classic.cornerControlHeight).toBeNull();

      const anchored = strip();
      anchored.anchorInTitleLane = true;
      anchored.vizModern = true;
      anchored.laneHeight = 20;
      expect(anchored.cornerControlHeight).toBeNull();
   });

   it("leaves an anchored strip and a lane-less one at their fixed height", () => {
      const anchored = strip();
      anchored.anchorInTitleLane = true;
      anchored.laneHeight = 26;
      expect(anchored.controlHeight).toBeNull();

      const laneless = strip();
      laneless.enlargedStrip = true;
      laneless.vizModern = true;
      expect(laneless.controlHeight).toBeNull();
   });
});

describe("MiniToolbar.labelled", () => {
   const dateComparison = { id: "date-comparison", icon: "calendar-double-icon", tooltip: "t",
      label: "Date Comparison", actionId: "chart date-comparison" };
   const exitMaxMode = { id: "exit-max-mode", icon: "contract-icon", tooltip: "Back to dashboard (Esc)",
      label: "Back to dashboard", actionId: "chart close-max-mode" };

   function toolbar(richTitleLane: boolean): MiniToolbar {
      const comp = makeToolbar();
      comp.anchorInTitleLane = true;
      comp.richTitleLane = richTitleLane;
      comp.mobileDevice = false;
      return comp;
   }

   it("labels every item with a label on a plain lane", () => {
      const comp = toolbar(false);

      expect(comp.labelled(dateComparison)).toBe(true);
      expect(comp.labelled(exitMaxMode)).toBe(true);
   });

   it("keeps only the way back from max mode labelled on a rich lane", () => {
      const comp = toolbar(true);

      expect(comp.labelled(dateComparison)).toBe(false);
      expect(comp.labelled(exitMaxMode)).toBe(true);
   });

   it("never labels an item without a label", () => {
      const item = { id: "exit-max-mode", icon: "contract-icon", tooltip: "t" };

      expect(toolbar(false).labelled(item)).toBe(false);
      expect(toolbar(true).labelled(item)).toBe(false);
   });
});

// Mobile is excluded from residency entirely: it has its own page-level toolbar
// (viewer-mobile-toolbar), so a resident kebab here would duplicate it.
describe("MiniToolbar.kebabResident", () => {
   it("is true when anchored on a device that can hover", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = true;
      comp.mobileDevice = false;

      expect(comp.kebabResident).toBe(true);
   });

   it("is false when anchored on mobile", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = true;
      comp.mobileDevice = true;

      expect(comp.kebabResident).toBe(false);
   });

   it("is false off the anchored path on desktop", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = false;
      comp.mobileDevice = false;

      expect(comp.kebabResident).toBe(false);
   });

   it("is false off the anchored path on mobile", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = false;
      comp.mobileDevice = true;

      expect(comp.kebabResident).toBe(false);
   });
});

// #84703: an enlarged selection list's or tree's strip is a floating strip that draws like the
// anchored one: its kebab apart from the buttons, right-aligned to the card, modern and pointer only.
describe("MiniToolbar enlarged strip (#84703)", () => {
   const strip = (modern = true, mobile = false) => {
      const comp = makeToolbar();
      comp.enlargedStrip = true;
      comp.vizModern = modern;
      comp.mobileDevice = mobile;
      setShowingActions(comp, [new AssemblyActionGroup([
         makeAction("selection-list search"), makeAction("selection-list sort"),
         makeAction("selection-list unselect"), makeAction("more actions")])]);
      return comp;
   };

   it("splits the kebab from the three buttons and right-aligns to the card", () => {
      const comp = strip();

      expect(comp.floatStrip).toBe(true);
      expect(comp.kebabResident).toBe(false);
      expect(comp.kebabAction.id()).toBe("more actions");
      expect(comp.actionButtonGroups[0].actions.map(a => a.id())).toEqual([
         "selection-list search", "selection-list sort", "selection-list unselect"]);
      expect(comp.alignedEnd).toBe(true);
   });

   it("leaves Classic, touch and a plain floating strip as they were", () => {
      expect(strip(false).floatStrip).toBe(false);
      expect(strip(false).kebabAction).toBeNull();
      expect(strip(true, true).floatStrip).toBe(false);
      expect(strip(true, true).kebabAction).toBeNull();

      const plain = makeToolbar();
      plain.vizModern = true;
      setShowingActions(plain, [new AssemblyActionGroup([
         makeAction("a"), makeAction("more actions")])]);
      expect(plain.floatStrip).toBe(false);
      expect(plain.alignedEnd).toBe(false);
      expect(plain.kebabAction).toBeNull();
   });
});

// Important 2: for an anchored strip, the host .mini-toolbar is visibility: visible at rest (see
// mini-toolbar.component.scss), so the pre-existing "is the host hidden" guard never trips for
// it. Without a second, anchored-specific check, any Esc keyup anywhere in the app — closing an
// unrelated dialog, leaving a selection — would silently dismiss an arbitrary chart's strip.
// Real DOM elements with inline styles stand in for the compiled SCSS cascade here (that cascade
// itself, including the visibility: hidden fix for the button click-trap, is exercised against
// the real stylesheet in mini-toolbar.component.tl.spec.ts); this file only pins onKeyUp's own
// branching logic against getComputedStyle.
describe("MiniToolbar.onKeyUp", () => {
   afterEach(() => {
      document.body.innerHTML = "";
   });

   // Mirrors the actual DOM shape onKeyUp queries: element.nativeElement is the <mini-toolbar>
   // host tag, a *container* of the .mini-toolbar div (its template's root), which may itself
   // contain a .mini-toolbar-container holding the action-button groups. The reveal signal is the
   // container's opacity (0 at rest on a device that can hover, 1 on reveal).
   function makeElement(hostVisibility: string, groupDisplay?: string): { nativeElement: HTMLElement } {
      const hostTag = document.createElement("div");
      const toolbar = document.createElement("div");
      toolbar.className = "mini-toolbar";
      toolbar.style.visibility = hostVisibility;
      hostTag.appendChild(toolbar);

      const container = document.createElement("div");
      container.className = "mini-toolbar-container";
      toolbar.appendChild(container);

      // The kebab's own group is always in layout, so its display is not the reveal signal.
      const kebabGroup = document.createElement("div");
      kebabGroup.className = "mini-toolbar-button-group mini-toolbar-kebab-group";
      kebabGroup.style.display = "inline-flex";
      container.appendChild(kebabGroup);

      const kebab = document.createElement("button");
      kebab.className = "mini-toolbar-kebab";
      kebabGroup.appendChild(kebab);

      if(groupDisplay !== undefined) {
         const group = document.createElement("div");
         group.className = "mini-toolbar-button-group";
         group.style.display = groupDisplay;
         container.appendChild(group);
      }

      document.body.appendChild(hostTag);
      return { nativeElement: hostTag };
   }

   function wire(comp: MiniToolbar, element: { nativeElement: HTMLElement }): ReturnType<typeof vi.fn> {
      const hideMiniToolbar = vi.fn();
      (comp as any).element = element;
      (comp as any).miniToolbarService = { hideMiniToolbar };
      return hideMiniToolbar;
   }

   it("does nothing when the host itself is visibility: hidden", () => {
      const comp = makeToolbar();
      const hideMiniToolbar = wire(comp, makeElement("hidden"));

      comp.onKeyUp();

      expect(hideMiniToolbar).not.toHaveBeenCalled();
   });

   it("dismisses a non-anchored strip that is genuinely showing", () => {
      const comp = makeToolbar();
      const hideMiniToolbar = wire(comp, makeElement("visible"));

      comp.onKeyUp();

      expect(hideMiniToolbar).toHaveBeenCalledWith("Chart1", true);
   });

   function setOpacity(element: { nativeElement: HTMLElement }, opacity: string): void {
      (element.nativeElement.querySelector(".mini-toolbar-container") as HTMLElement)
         .style.opacity = opacity;
   }

   it("does not dismiss an anchored strip whose pill is transparent", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = true;
      const element = makeElement("visible", "inline-flex");
      setOpacity(element, "0");
      const hideMiniToolbar = wire(comp, element);

      comp.onKeyUp();

      expect(hideMiniToolbar).not.toHaveBeenCalled();
   });

   it("dismisses a revealed kebab-only strip", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = true;
      const element = makeElement("visible");
      setOpacity(element, "1");
      const hideMiniToolbar = wire(comp, element);
      const outside = document.createElement("button");
      document.body.appendChild(outside);
      outside.focus();

      comp.onKeyUp();

      expect(element.nativeElement.contains(document.activeElement)).toBe(false);
      expect(hideMiniToolbar).toHaveBeenCalledWith("Chart1", true);
   });

   // Esc that closes the kebab's own menu must not dismiss the strip under the focused kebab
   it("does not dismiss a revealed kebab-only strip whose kebab has focus", () => {
      const comp = makeToolbar();
      comp.anchorInTitleLane = true;
      const element = makeElement("visible");
      setOpacity(element, "1");
      const hideMiniToolbar = wire(comp, element);
      const kebab = element.nativeElement.querySelector(".mini-toolbar-kebab") as HTMLElement;
      kebab.focus();

      comp.onKeyUp();

      expect(document.activeElement).toBe(kebab);
      expect(hideMiniToolbar).not.toHaveBeenCalled();
   });

   // #84703: the enlarged selection strip is not kebab-resident, and a mouse-opened menu sets no
   // escape marker, so the Esc that closes its menu must not leave it hidden for good
   it("keeps an enlarged selection strip whose kebab has focus after its menu closed (#84703)", () => {
      const comp = makeToolbar();
      comp.enlargedStrip = true;
      comp.vizModern = true;
      const element = makeElement("visible", "inline-flex");
      const hideMiniToolbar = wire(comp, element);
      (element.nativeElement.querySelector(".mini-toolbar-kebab") as HTMLElement).focus();

      comp.onKeyUp();

      expect(hideMiniToolbar).not.toHaveBeenCalled();
   });

   it("still dismisses a revealed enlarged selection strip when focus is elsewhere (#84703)", () => {
      const comp = makeToolbar();
      comp.enlargedStrip = true;
      comp.vizModern = true;
      const hideMiniToolbar = wire(comp, makeElement("visible", "inline-flex"));
      const outside = document.createElement("button");
      document.body.appendChild(outside);
      outside.focus();

      comp.onKeyUp();

      expect(hideMiniToolbar).toHaveBeenCalledWith("Chart1", true);
   });

   it("still dismisses a focused non-anchored strip", () => {
      const comp = makeToolbar();
      const element = makeElement("visible");
      const hideMiniToolbar = wire(comp, element);
      (element.nativeElement.querySelector(".mini-toolbar-kebab") as HTMLElement).focus();

      comp.onKeyUp();

      expect(hideMiniToolbar).toHaveBeenCalledWith("Chart1", true);
   });

   // #84579: an Escape in a keyboard-operated menu gives focus back to the button it was opened
   // from and marks it; the key-up that follows must not dismiss the strip, once
   it("keeps a strip whose button an Escape in its menu gave focus back to (#84579)", () => {
      const comp = makeToolbar();
      const element = makeElement("visible");
      const hideMiniToolbar = wire(comp, element);
      const button = element.nativeElement.querySelector(".mini-toolbar-kebab") as HTMLElement;
      button.setAttribute(ESCAPE_RETURNED_ATTR, "true");
      button.focus();

      comp.onKeyUp();

      expect(hideMiniToolbar).not.toHaveBeenCalled();
      expect(button.hasAttribute(ESCAPE_RETURNED_ATTR)).toBe(false);

      // the mark is consumed: the next Escape dismisses the strip as before
      comp.onKeyUp();
      expect(hideMiniToolbar).toHaveBeenCalledWith("Chart1", true);
   });

   it("never dismisses an anchored strip on a device that cannot hover", () => {
      const original = window.matchMedia;
      window.matchMedia = vi.fn().mockReturnValue({ matches: true }) as any;

      try {
         const comp = makeToolbar();
         comp.anchorInTitleLane = true;
         const element = makeElement("visible");
         setOpacity(element, "1");
         const hideMiniToolbar = wire(comp, element);

         comp.onKeyUp();

         expect(window.matchMedia).toHaveBeenCalledWith("(hover: none)");
         expect(hideMiniToolbar).not.toHaveBeenCalled();
      }
      finally {
         window.matchMedia = original;
      }
   });
});

@Component({
   standalone: true,
   imports: [MiniToolbar],
   template: `<mini-toolbar [assembly]="'Chart1'"
      [attr.data-tone]="glyphTone?.tone"
      [style.--viz-strip-glyph-a]="glyphTone?.alpha">
   </mini-toolbar>`
})
class GlyphToneHostComponent {
   glyphTone: StripGlyphTone = null;
}

// The host binds data-tone/--viz-strip-glyph-a exactly as vs-object-container.component.html
// does: both driven by one nullable StripGlyphTone, null whenever the strip is not geometrically
// anchored. This exercises the real Angular attribute/style binding behaviour rather than
// asserting it, which is what the floating-strip case below actually depends on.
describe("MiniToolbar host tone bindings (resolver-to-CSS wiring)", () => {
   function createFixture(): ComponentFixture<GlyphToneHostComponent> {
      TestBed.configureTestingModule({
         imports: [GlyphToneHostComponent],
         providers: [
            { provide: ContextProvider, useValue: { composer: false, vsWizard: false, binding: false } },
            { provide: MiniToolbarService, useValue: {} },
            { provide: PopComponentService, useValue: { isPopComponentShow: () => false } }
         ]
      });

      return TestBed.createComponent(GlyphToneHostComponent);
   }

   it("sets data-tone and --viz-strip-glyph-a on the host of an anchored strip", () => {
      const fixture = createFixture();
      fixture.componentInstance.glyphTone = { tone: "dark", alpha: 0.8 };
      fixture.detectChanges();
      const host: HTMLElement = fixture.nativeElement.querySelector("mini-toolbar");

      expect(host.getAttribute("data-tone")).toBe("dark");
      expect(host.style.getPropertyValue("--viz-strip-glyph-a")).toBe("0.8");
   });

   it("carries neither attribute on a non-anchored (floating) strip", () => {
      const fixture = createFixture();
      fixture.componentInstance.glyphTone = null;
      fixture.detectChanges();
      const host: HTMLElement = fixture.nativeElement.querySelector("mini-toolbar");

      expect(host.hasAttribute("data-tone")).toBe(false);
      expect(host.style.getPropertyValue("--viz-strip-glyph-a")).toBe("");
   });
});
