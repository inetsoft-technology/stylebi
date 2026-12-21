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
import { Injectable, NgZone, OnDestroy } from "@angular/core";
import { ResizeSensor } from "css-element-queries";
import { fromEvent, Observable, Subscription, TeardownLogic } from "rxjs";
import { AssemblyActionGroup } from "../../../common/action/assembly-action-group";
import { Rectangular } from "../../../common/data/rectangle";
import { GuiTool } from "../../../common/util/gui-tool";
import { VSCalendarModel } from "../../model/calendar/vs-calendar-model";
import { VSObjectModel } from "../../model/vs-object-model";
import { VSSelectionBaseModel } from "../../model/vs-selection-base-model";

/**
 * The assembly types whose toolbar is anchored into the title lane, with the strip's height bands
 * and the resident kebab. A subset of hasMiniToolbar() below, which enumerates the types that get a
 * strip at all, and the two now differ by exactly one entry: the range slider, which declares no
 * titleVisible and so has no lane to anchor into. See
 * chart-card-design/Anchoring beyond charts - discussion.md, Case 4.
 *
 * PERMANENT. This was the rollout boundary while the slices landed; all five have, so it is now the
 * anchored set. Do not delete it and leave the .viz-modern gate as the only condition — an earlier
 * revision of this comment promised exactly that, and it is unsafe. Every laneless assembly under
 * the gate (text, gauge, image, spinner, and the rest resolve to a zero lane) would then satisfy
 * isAnchoredChromeSuppressed, so vs-object-container would stop drawing their toolbars, and would
 * satisfy isAnchoredDesign, so the cap of three would reach types that were never designed for it.
 */
const ANCHORED_ASSEMBLY_TYPES: ReadonlySet<string> = new Set<string>([
   "vschart",
   // Slice 2, the table family. Table and calc table already emitted their stable actions first;
   // crosstab was reordered to match. All three inherit the chart's treatment unchanged, and take
   // the lane inside their card inset — flush and full width when they carry none.
   "vstable",
   "vscrosstab",
   "vscalctable",
   // Slice 3, the selection family — anchored but not capped: AbstractVSActions.kebabOnly makes the
   // kebab the whole strip at any width.
   "vsselectionlist",
   "vsselectiontree",
   // Slice 4, the container. Kebab-only like the rest of its family, so its header is no denser
   // than its children's. Its lane is full width, not titleRatio-split, and isMiniToolbarVisible
   // already keeps its children from drawing strips of their own.
   "vsselectioncontainer",
   // Slice 5, the calendar. The table treatment unmodified: six toolbar actions is the largest set
   // in the rollout, so a strip that surfaces three of them earns its space. Its dropdown variant
   // mounts an inline mini-menu instead and is excluded by isMiniToolbarVisible, so the two never
   // co-render.
   "vscalendar"
]);

/**
 * Whether an assembly type is in the anchored set. Lowercases its argument because the two call
 * sites this replaces (abstract-vs-actions.ts and vs-object-container.component.ts) used
 * Tool.equalsIgnoreCase; a bare Set.has() would narrow the match. A third site,
 * AbstractVSActions's mobile relaxation, was never a literal — it already delegated to
 * this.resident, so it picks up the change for free.
 */
export function isAnchoredAssemblyType(objectType: string): boolean {
   return !!objectType && ANCHORED_ASSEMBLY_TYPES.has(objectType.toLowerCase());
}

/** The shortest lane that can hold the 26px strip; the 18px glyph inside the 26px control provides breathing room. */
export const ANCHORED_LANE_MIN = 26;

/**
 * The lane available to the strip: the title's height when it has one, zero otherwise. A hidden
 * title has no lane, so it resolves to zero and fails the same comparison a too-short lane does.
 *
 * Rounded here, the one place a measured height becomes a fit decision: the composer's title drag
 * assigns an unrounded interact.js rect to titleFormat.height, so a lane dragged to the minimum
 * would otherwise fail the comparison by a fraction of a pixel.
 */
export function anchoredLaneHeight(model: VSObjectModel): number {
   const titled = <any> model;
   return titled?.titleVisible ? Math.round(titled.titleFormat?.height || 0) : 0;
}

/**
 * Whether this assembly carries the modern strip design at all: the gate is on and the type is in
 * the anchored set. A property of the assembly, not of where a strip is mounted — it holds
 * wherever the strip is drawn, so the shape of the strip (the cap of three plus the kebab, the
 * flattened kebab) is the same in the composer's floating mount as in the viewer's lane.
 *
 * The two predicates below add the lane term to it. Only the mount site that actually anchors —
 * vs-object-container — asks those; a host that floats the strip has no lane to fit it into.
 */
export function isAnchoredDesign(objectType: string, vizModern: boolean): boolean {
   return vizModern && isAnchoredAssemblyType(objectType);
}

/**
 * Whether the strip can anchor into this assembly's lane: the modern design plus a lane that can
 * hold the 26px strip, measured by comparing anchoredLaneHeight against ANCHORED_LANE_MIN. Asked
 * by VSObjectContainerComponent.isKebabResident.
 */
export function isAnchoredResident(objectType: string, vizModern: boolean,
                                   laneHeight: number): boolean
{
   return isAnchoredDesign(objectType, vizModern) && laneHeight >= ANCHORED_LANE_MIN;
}

/** The shortest assembly height that fits a 26px control with 4px of clearance above and below. */
export const ACTION_FLOOR = 34;

/**
 * The height of a strip control that has to fit a title lane shorter than the 26px strip: 3px of
 * clearance above and below, no taller than 24px and no shorter than 18px (#84716, #84748).
 */
export function laneControlHeight(laneHeight: number): number {
   return Math.min(24, Math.max(18, laneHeight - 6));
}

/** Distance from the card's top and right edges to the corner kebab. */
export const CORNER_KEBAB_INSET = 4;

/**
 * An anchored type whose lane cannot hold the strip (hidden or under the minimum) but whose card
 * is tall enough for a control: the kebab takes the card's top-right corner instead of the lane,
 * and opens the whole flattened inventory. Applied by VSObjectContainerComponent alone — the
 * floating mount sites overlay the strip and never occupy the lane.
 */
export function isCornerKebab(objectType: string, vizModern: boolean, laneHeight: number,
                              objectHeight: number): boolean
{
   return isAnchoredDesign(objectType, vizModern) && laneHeight < ANCHORED_LANE_MIN &&
      objectHeight >= ACTION_FLOOR;
}

/**
 * The remainder of the laneless case: an anchored type whose lane cannot hold the strip and whose
 * card is shorter than ACTION_FLOOR draws no chrome at all — no strip, no kebab, right-click
 * only. It is not a fallback to the floating strip.
 *
 * A lane rule, so it belongs to the mount site that puts the strip in a lane. Applied by
 * VSObjectContainerComponent alone — the five floating mount sites (composer, binding pane, both
 * wizard panes, embedded chart) overlay the strip on the assembly and never occupy the lane, so
 * the fit this measures does not arise there. Applying it in the shared action layer instead
 * emptied their toolbars too.
 *
 * Deliberately a separate predicate rather than !isCornerKebab or !isAnchoredResident: those would
 * be true for every non-anchored type and gate-off, stripping toolbars users have today.
 */
export function isAnchoredChromeSuppressed(objectType: string, vizModern: boolean,
                                           laneHeight: number, objectHeight: number): boolean
{
   return isAnchoredDesign(objectType, vizModern) && laneHeight < ANCHORED_LANE_MIN &&
      objectHeight < ACTION_FLOOR;
}

@Injectable()
export class MiniToolbarService implements OnDestroy {
   private rootFontSize: number;
   private rootFontSizeListener: () => void = null;
   private listeners = new Map<HTMLElement, Observable<any>>();
   private scrollbarWidth = GuiTool.measureScrollbars();
   private hideMiniToolbarAssembly: string;
   private hideMiniToolbarFreeze: boolean = false;
   private mouseVisited: boolean = false;
   private unfreezeTimer: any;

   constructor(private zone: NgZone) {
   }

   ngOnDestroy(): void {
      if(this.rootFontSizeListener) {
         window.removeEventListener("resize", this.rootFontSizeListener);
         this.rootFontSizeListener = null;
      }
   }

   hideMiniToolbar(assemblyName: string, visited: boolean = false) {
      this.hideMiniToolbarAssembly = assemblyName;
      this.hideMiniToolbarFreeze = false;
      this.mouseVisited = visited;
   }

   isMiniToolbarHidden(assemblyName: string): boolean {
      return this.hideMiniToolbarAssembly == assemblyName;
   }

   hiddenFreeze(assembly: string) {
      if(!this.isMiniToolbarHidden(assembly)) {
         return;
      }

      clearTimeout(this.unfreezeTimer);
      this.hideMiniToolbarFreeze = true;
   }

   hiddenUnfreeze(assembly: string, waitUI: boolean = true) {
      if(!this.isMiniToolbarHidden(assembly)) {
         return;
      }

      clearTimeout(this.unfreezeTimer);

      if(waitUI) {
         this.unfreezeTimer = setTimeout(() => this.hideMiniToolbarFreeze = false, 300);
      }
      else {
         this.hideMiniToolbarFreeze = false;
      }
   }

   isMouseVisited(): boolean {
      return this.mouseVisited;
   }

   mouseVisit() {
      this.mouseVisited = true;
   }

   handleMouseEnter(assembly: string, event: any) {
      if(this.isNonExistElement(event.fromElement)) {
         return;
      }

      if(this.isMiniToolbarHidden(assembly)) {
         if(this.isMouseVisited()) {
            this.resetMiniToolbarHidden(assembly);
         }

         this.mouseVisit();
      }
   }

   isNonExistElement(ele: any): boolean {
      if(!ele) {
         return false;
      }

      let {top, left, bottom, right, width, height} = GuiTool.getElementRect(ele);

      return top == 0 && left == 0 && bottom == 0 && right == 0 && width == 0 && height == 0;
   }

   private resetMiniToolbarHidden(assemblyName: string) {
      if(assemblyName == this.hideMiniToolbarAssembly && !this.hideMiniToolbarFreeze) {
         this.hideMiniToolbarAssembly = null;
         this.mouseVisited = false;
      }
   }

   /**
    * Add the scroll and resize listeners to the target
    * @param {HTMLElement} target the target that gets the event listeners
    * @param {(e) => void} scrollCallback triggered with UIEvent on scroll
    * @param {() => void} resizeCallback triggered on resize
    * @return {Subscription} used to clean up the listeners when unsubscribe is called
    */
   public addContainerEvents(target: HTMLElement,
                             scrollCallback: (e) => void,
                             resizeCallback: () => void): Subscription
   {
      if(target == null) {
         throw new TypeError("Toolbar container target shouldn't be null");
      }

      // add returns the teardown parameter instead of 'this' so we shouldn't chain
      const subscription = new Subscription();
      subscription.add(this.addScrollListener(target, scrollCallback));
      subscription.add(() => this.listeners.delete(target));
      subscription.add(this.addResizeListener(target, resizeCallback));
      return subscription;
   }

   public getToolbarWidth(vsObject: VSObjectModel, bounds: DOMRectInit, scale: number,
                          scrollLeft: number, includeScrollbar: boolean,
                          embeddedVSBounds?: Rectangular): number
   {
      const width = vsObject.realWidth ? vsObject.realWidth : vsObject.objectFormat.width;

      if(!bounds) {
         return width;
      }

      // now chart left and top do not be changed, when it is max mode and in embedded vs,
      // so need not fix the left with embeddedVSBounds. see vs-viewsheet.applyRefreshObject.
      //const embeddedVSLeftBound = embeddedVSBounds ? embeddedVSBounds.x : 0;
      const left = vsObject.objectFormat.left;
      const containerRightEdge = (bounds.width + scrollLeft) / scale - left;
      const scrollbarOffset = includeScrollbar ? this.scrollbarWidth / scale : 0;
      return Math.min(width, containerRightEdge - scrollbarOffset);
   }

   public getToolbarLeft(left: number, bounds: DOMRectInit, scale: number, boundsScrollLeft: number,
                         includeScrollbar: boolean, actions: AssemblyActionGroup[],
                         embeddedVSBounds?: Rectangular, maxMode?: boolean): number
   {
      const actionsWidth: number = this.getActionsWidth(actions);
      const embeddedVSLeftBound = embeddedVSBounds && !maxMode ? embeddedVSBounds.x : 0;
      const scrollbarOffset = includeScrollbar ? this.scrollbarWidth / scale : 0;
      const containerRightBound = (bounds.width + boundsScrollLeft - scrollbarOffset) / scale;

      if(left + embeddedVSLeftBound + actionsWidth > containerRightBound) {
         return containerRightBound - actionsWidth - embeddedVSLeftBound;
      }

      return left;
   }

   /**
    * The root font size. getComputedStyle() forces a style recalculation of the whole page when
    * the DOM has changed, and getActionsWidth() is called from templates for every object on
    * every change detection, so on a page whose charts are replacing their pictures the calls
    * alone took most of the time (14 s of 27 s when brushing a 28-chart dashboard). The value
    * only changes with the root font size, so it is kept until the window is resized.
    */
   private getRootFontSize(): number {
      if(this.rootFontSize === undefined) {
         this.rootFontSize = parseInt(
            getComputedStyle(window.document.documentElement)["font-size"], 10);

         // browser zoom and the font-size setting both show up as a window resize
         if(!this.rootFontSizeListener) {
            this.rootFontSizeListener = () => this.rootFontSize = undefined;
            window.addEventListener("resize", this.rootFontSizeListener);
         }
      }

      return this.rootFontSize;
   }

   public getActionsWidth(actions: AssemblyActionGroup[]) {
      let count = 0;
      let groupCount = 0;
      let actionIconSize = 18; // see .icon-size-small.
      let actionsIconPadding = 2; // see .mini-toolbar .mini-toolbar-container button i.
      let buttonPaddingRem = 0.5; // see .btn-group-sm>.btn, .btn-sm
      let buttonBorder = 1; // see .bd-gray
      let actionWidth = 40;
      const rootFontSize = this.getRootFontSize();

      if(rootFontSize) {
         actionWidth = actionIconSize + 2 * actionsIconPadding +
            2 * buttonPaddingRem * rootFontSize + buttonBorder * 2;
      }

      actions.filter(g => g.visible)
         .forEach(g => {
            let visibleCount = g.actions.filter(a => a.visible()).length;
            count += visibleCount;

            if(visibleCount != 0) {
               ++groupCount;
            }
         });

      // Currently, subsequent buttons overlap the previous button by 1px.
      const overlap = Math.max(0, count - 1);
      return count * actionWidth - overlap + groupCount - 1;
   }

   /**
    * The width of an enlarged selection list's or tree's floating strip: its buttons, each as wide
    * as a modern strip button (the icon, its padding and the button's own, with no border), then the
    * kebab's 22px box and its 5px right inset. The strip right-aligns itself to the card (see
    * MiniToolbar.alignedEnd), so this is only used to keep other things clear of it.
    */
   public getEnlargedStripWidth(actions: AssemblyActionGroup[]): number {
      const button = 18 + 2 * 2 + 2 * 0.5 * (this.getRootFontSize() || 16);
      let buttons = 0;
      let kebab = false;

      actions.filter(g => g.visible).forEach(g => g.actions.filter(a => a.visible()).forEach(a => {
         if(a.id() === "more actions") {
            kebab = true;
         }
         else {
            buttons++;
         }
      }));

      return buttons * button + (kebab ? 22 + 5 : 0);
   }

   public getActionCount(actions: AssemblyActionGroup[]): number {
      let count: number = 0;
      actions.filter(g => g.visible)
         .forEach(g => {
            let visibleCount = g.actions.filter(a => a.visible()).length;
            count += visibleCount;
         });

      return count;
   }

   /**
    * Observe the scroll events on a target Element
    */
   private addScrollListener(target: HTMLElement, callback: (e) => void): Subscription {
      if(!this.listeners.has(target)) {
         this.listeners.set(target, fromEvent(target, "scroll"));
      }

      return this.zone.runOutsideAngular(() => this.listeners.get(target).subscribe(callback));
   }

   /**
    * Observe the resize events on a target Element. Uses the ResizeSensor.
    */
   private addResizeListener(target: HTMLElement, callback: () => void): TeardownLogic {
      const ev = this.zone.runOutsideAngular(() => callback);
      new ResizeSensor(target, ev);
      return () => ResizeSensor.detach(target, ev);
   }

   public isMiniToolbarVisible(vsObject: VSObjectModel): boolean {
      return !!vsObject && vsObject.enabled &&
         !(vsObject as VSSelectionBaseModel).dropdown &&
         !(vsObject as VSCalendarModel).dropdownCalendar &&
         vsObject.containerType !== "VSSelectionContainer";
   }

   public hasMiniToolbar(vsObject: VSObjectModel): boolean {
      return !!vsObject && (vsObject.objectType == "VSCalcTable" ||
         vsObject.objectType == "VSCalendar" ||
         vsObject.objectType == "VSChart" ||
         vsObject.objectType == "VSCrosstab" ||
         vsObject.objectType == "VSSelectionList" ||
         vsObject.objectType == "VSSelectionTree" ||
         vsObject.objectType == "VSTable" ||
         vsObject.objectType == "VSSelectionContainer" ||
         vsObject.objectType == "VSRangeSlider" &&
         (<any> vsObject).adhocFilter);
   }
}
