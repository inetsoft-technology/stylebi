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
import {
   Component, DoCheck, ElementRef, EventEmitter, HostListener, Input, NgZone, OnChanges, OnDestroy,
   Optional, Output, Self, SimpleChanges, ViewChild
} from "@angular/core";
import { AssemblyActionGroup } from "../../../common/action/assembly-action-group";
import { GuiTool } from "../../../common/util/gui-tool";
import { AbstractVSActions } from "../../action/abstract-vs-actions";
import { ContextProvider } from "../../context-provider.service";
import { PopComponentService } from "../data-tip/pop-component.service";
import { VSDataTipDirective } from "../data-tip/vs-data-tip.directive";
import { NavigationKeys } from "../navigation-keys";
import { AssemblyAction } from "../../../common/action/assembly-action";
import { Observable, Subscription } from "rxjs";
import { VSObjectModel } from "../../model/vs-object-model";
import { laneControlHeight, MiniToolbarService } from "./mini-toolbar.service";
import { FocusObjectEventModel } from "../../model/focus-object-event-model";
import { ToolbarActionsHandler } from "../../toolbar-actions-handler";
import { MiniToolbarLeadingItem } from "./mini-toolbar-leading-item";
import { ActiveStateModel, stateLabel } from "../../interaction-states";
import { ESCAPE_RETURNED_ATTR } from "../../../widget/fixed-dropdown/actions-contextmenu.component";


/**
 * Mini-toolbar usage: (see vs-calendar.copmonent.html)
 * 1. Include mini-toolbar in the vsobject html.
 *   a. Make sure class 'mini-toolbar' is on the mini-toolbar tag.
 * 2. Add vs-object to the class of the top div of the vsobject.
 * 3. Implement getActions() in the vsobject class.
 */

const NO_ITEMS: MiniToolbarLeadingItem[] = [];

@Component({
    selector: "mini-toolbar",
    templateUrl: "mini-toolbar.component.html",
    styleUrls: ["mini-toolbar.component.scss"],
    imports: []
})
export class MiniToolbar implements OnChanges, DoCheck, OnDestroy {
   @Input() actions: AbstractVSActions<any>;
   @Input() miniToolbarActions: AssemblyActionGroup[];
   // Fallback for hosts that build miniToolbarActions directly rather than holding an
   // AbstractVSActions (e.g. VsWizardObjectComponent), so miniToolbarHeight still has a
   // per-assembly vizModern read to fall back on.
   @Input() vizModern: boolean = false;
   @Input() top: number;
   @Input() left: number;
   @Input() width: number;
   // Overrides the CSS z-index constant on .mini-toolbar. The toolbar is a sibling of the
   // assembly's own ".vs-object-parent-container", whose z-index is server-assigned and can be
   // arbitrarily large (e.g. embedded-viewsheet or max-mode assemblies), so a fixed CSS z-index
   // can end up lower than the assembly's own content and be painted underneath it.
   @Input() zIndex: number = null;
   // Not read directly -- its only purpose is to give ngOnChanges a signal to refresh
   // displayActions when maxMode toggles, since maxMode is set by mutating the shared vsObject
   // model in place (see viewer-app/vs-viewsheet onMaxModeChanged), which doesn't change the
   // `actions` input's object identity and so wouldn't otherwise be observed here.
   @Input() maxMode: boolean = false;
   @Input() assembly: string;
   @Input() forceAbove: boolean = false;
   // Set by the host when the strip is positioned inside the assembly rather than floating above it.
   // The host has already resolved the anchored top/left, so this component must not adjust them.
   @Input() anchorInTitleLane: boolean = false;
   // Set by the host when the assembly has no usable lane, so the kebab sits inside its top-right
   // corner. Positioned like an anchored strip, but not in a lane.
   @Input() cornerKebab: boolean = false;
   // Set by the host for an enlarged selection list or tree: a floating strip drawn like the
   // anchored one, with no box of its own over the card.
   @Input() enlargedStrip: boolean = false;
   // The title lane an enlarged strip centres in; 0 without one. The controls size to it, so a short
   // lane (compact, dense) keeps clear of its borders.
   @Input() laneHeight: number = 0;
   // Where that lane starts below the strip's box: the light card's 1px border, which the dark card
   // does not draw.
   @Input() laneTop: number = 0;
   // Set by the composer canvas so a modern floating strip lies at the card's right end
   @Input() alignEnd: boolean = false;
   // State icons (Date Comparison, drill filter) drawn left of an anchored strip, always visible.
   // Ignored unless the strip is anchored in a title lane on a device that can hover.
   @Input() leadingItems: MiniToolbarLeadingItem[] = [];
   /** A click on the chart pinned the strip open, as hover does until the pointer leaves. */
   @Input() pinned: boolean = false;
   @Output() leadingItemClick = new EventEmitter<MiniToolbarLeadingItem>();
   @Output() stateClear = new EventEmitter<ActiveStateModel>();
   @Output() stateClearAll = new EventEmitter<ActiveStateModel[]>();
   statesOpen: boolean = false;
   // Set by the host when the title lane holds a rich title, so the kebab stays in the hover strip.
   @Input() richTitleLane: boolean = false;
   // How far a rich lane's revealed strip steps left of the lane's end; the box is whole at rest
   @Input() revealShift: number = 0;
   // A rich lane's revealed strip width: the state marker, the gap and the pill, measured as laid
   // out; all are laid out at rest, so this is their width on reveal
   @Output() pillWidthChange = new EventEmitter<number>();
   @ViewChild("pill") set pill(ref: ElementRef<HTMLElement>) {
      this.pillElement = ref?.nativeElement ?? null;
      this.observePill();
   }
   @ViewChild("trail") set trail(ref: ElementRef<HTMLElement>) {
      this.trailElement = ref?.nativeElement ?? null;
      this.observePill();
   }
   @ViewChild("lead") set lead(ref: ElementRef<HTMLElement>) {
      this.leadElement = ref?.nativeElement ?? null;
      this.observePill();
   }
   @Input() visible: boolean = true;
   @Input() forceHide: boolean = false;
   @Input() set forceShow(value: boolean) {
      this.focused = value;

      if(value) {
         this.focusedGroupIndex = 0;
         this.focusedActionIndex = -1;
         this.getNextAction();
      }
      else {
         this.focusedGroupIndex = -1;
         this.focusedActionIndex = -1;
         this.focusedElement = null;
      }
   }
   @Input() set keyNavigation(
      observable: Observable<FocusObjectEventModel>)
   {
      if(!!observable) {
         this.subscription = observable
            .subscribe((data: { focused: VSObjectModel, key: NavigationKeys }) => {
               if(data && data.focused && this.assembly == data.focused.absoluteName &&
                  this.focusedGroupIndex > -1 && this.focusedActionIndex > -1)
               {
                  if(this.focused && (data.key == NavigationKeys.LEFT ||
                        data.key == NavigationKeys.RIGHT ||
                        data.key == NavigationKeys.SPACE))
                  {
                     this.navigate(data.key);
                  }
               }
            });
      }
   }
   displayActions: AssemblyActionGroup[] = [];
   mobileDevice: boolean = GuiTool.isMobileDevice();
   private focusedGroupIndex: number = -1;
   private focusedActionIndex: number = -1;
   private focused: boolean = false;
   private subscription: Subscription;
   private focusedElement: any;
   private pillElement: HTMLElement = null;
   private leadElement: HTMLElement = null;
   private pillObserver: ResizeObserver = null;
   private pillWidth: number;
   private trailElement: HTMLElement = null;
   // a rich lane's pointer watch, and the one that follows the pointer while the pill steps
   // aside for an info button
   private stripListener: (event: MouseEvent) => void = null;
   private asideListener: (event: MouseEvent) => void = null;

   constructor(private contextProvider: ContextProvider,
               private element: ElementRef,
               private miniToolbarService: MiniToolbarService,
               private popComponentService: PopComponentService,
               // Present only when this <mini-toolbar> also carries [VSDataTip][miniToolbar]=true
               // (see vs-object-container.component.html). Injected directly (rather than via
               // DataTipService) so there is a single source of truth for "is this element
               // currently the active, position-owning data tip" shared with the directive's
               // own imperative positioning -- see isActiveDataTip below.
               @Optional() @Self() private dataTipDirective: VSDataTipDirective,
               @Optional() private zone?: NgZone) {
   }

   ngOnChanges(changes: SimpleChanges): void {
      if(changes["actions"] || changes["miniToolbarActions"] || changes["width"] ||
         changes["maxMode"])
      {
         this.displayActions = this.getActions();
      }

      if(changes["richTitleLane"] && !changes["richTitleLane"].firstChange) {
         this.observePill();
      }

      if(changes["richTitleLane"]) {
         this.watchStrip();
      }
   }

   ngDoCheck(): void {
      // The strip of a selection-driven assembly changes with state outside the inputs (a chart's
      // selection); showingActions refills its list in place, so re-reading it is enough.
      if(this.actions?.selectionDriven) {
         this.displayActions = this.getActions();
      }
   }

   ngOnDestroy() {
      if(this.subscription) {
         this.subscription.unsubscribe();
      }

      this.pillObserver?.disconnect();
      this.pillObserver = null;
      this.unwatchStrip();
   }

   /**
    * A rich lane's pill that covers an info button steps aside while the pointer is over the
    * button: it fades and takes no clicks, so the button gets them, and returns when the pointer
    * leaves it. A pill clear of every button never sees one under it. The pointer is watched
    * outside change detection, as the class is set directly.
    */
   private watchStrip(): void {
      if(!this.richTitleLane) {
         this.unwatchStrip();
      }
      else if(!this.stripListener) {
         const host: HTMLElement = this.element.nativeElement;
         this.stripListener = (event: MouseEvent) => {
            if(!this.mobileDevice && !this.asideListener && MiniToolbar.infoButtonAt(event)) {
               this.setInfoAside(true);
            }
         };
         const listen = () => host.addEventListener("mousemove", this.stripListener);

         if(this.zone) {
            this.zone.runOutsideAngular(listen);
         }
         else {
            listen();
         }
      }
   }

   private unwatchStrip(): void {
      if(this.stripListener) {
         this.element.nativeElement.removeEventListener("mousemove", this.stripListener);
         this.stripListener = null;
      }

      this.setInfoAside(false);
   }

   // sets the class directly, so it needs no change detection
   private setInfoAside(aside: boolean): void {
      if(aside === !!this.asideListener) {
         return;
      }

      if(aside) {
         this.asideListener = (event: MouseEvent) => {
            if(!MiniToolbar.infoButtonAt(event)) {
               this.setInfoAside(false);
            }
         };
         document.addEventListener("mousemove", this.asideListener, true);
      }
      else {
         document.removeEventListener("mousemove", this.asideListener, true);
         this.asideListener = null;
      }

      this.element.nativeElement.querySelector(".mini-toolbar")
         ?.classList.toggle("mini-toolbar--info-aside", aside);
   }

   // the hit test passes through a pill that takes no clicks
   private static infoButtonAt(event: MouseEvent): boolean {
      const hits: Element[] = typeof document.elementsFromPoint === "function" ?
         document.elementsFromPoint(event.clientX, event.clientY) : [];
      return hits.some(e => e.classList?.contains("rich-title-info"));
   }

   // only a rich lane's pill and state marker are measured
   private observePill(): void {
      this.pillObserver?.disconnect();
      this.pillObserver = null;

      if(this.richTitleLane && this.pillElement && typeof ResizeObserver !== "undefined") {
         this.pillObserver = new ResizeObserver(() => this.measurePill());
         this.pillObserver.observe(this.pillElement);

         if(this.leadElement) {
            this.pillObserver.observe(this.leadElement);
         }

         if(this.trailElement) {
            this.pillObserver.observe(this.trailElement);
         }
      }
   }

   private measurePill(): void {
      const lead = this.leadElement?.offsetWidth ?? 0;
      // with a marker, the pill's left margin is the gap between them
      const gap = lead > 0 && this.pillElement ?
         parseFloat(getComputedStyle(this.pillElement).marginLeft) || 0 : 0;
      const width = (this.pillElement?.offsetWidth ?? 0) + lead + gap +
         (this.trailElement?.offsetWidth ?? 0);

      if(width > 0 && width !== this.pillWidth) {
         this.pillWidth = width;
         this.pillWidthChange.emit(width);
      }
   }

   getActions(): AssemblyActionGroup[] {
      return this.actions ? this.actions.showingActions :
         this.miniToolbarActions ? this.miniToolbarActions : [];
   }

   /**
    * The action-button groups to render inside the mobile-guarded @for in .mini-toolbar-container.
    *
    * Not anchored: returns displayActions untouched, so template output is byte-identical to
    * before this method existed — any pre-existing overflow kebab (from width alone, on any
    * assembly type) keeps rendering inline as the last button in its group, exactly as before.
    *
    * Anchored (gate on, the anchored set only — see AbstractVSActions.resident): the resident
    * kebab is always the trailing action of the last group, appended by
    * AbstractVSActions.showingActions.
    * Trimming it off here, rather than filtering displayActions itself, keeps every remaining
    * button at the same (i, j) it already had, so isFocused()/getNextAction()/getPreviousAction()
    * — all of which read indices against getActions(), not this getter — need no changes.
    */
   get actionButtonGroups(): AssemblyActionGroup[] {
      return this.kebabApart ? this.kebabSplit.groups : this.displayActions;
   }

   /**
    * The resident kebab action. Rendered as its own button group inside .mini-toolbar-container,
    * alongside the action-button groups but outside their @if (!mobileDevice) guard, so it
    * inherits the container's flex layout, right-alignment, pinned 26px height and button chrome
    * (border/background overrides) instead of Bootstrap's bare btn-sm metrics, and so touch
    * (which never renders the action-button groups) still gets a route to the toolbar. Null when
    * not anchored, or when displayActions doesn't end in the "more actions" action (e.g. below
    * the 32px control floor, where AbstractVSActions.showingActions suppresses all chrome).
    */
   get kebabAction(): AssemblyAction {
      return this.kebabApart ? this.kebabSplit.kebab : null;
   }

   /**
    * Whether .mini-toolbar-container should render at all.
    *
    * An empty container is a bordered, backgrounded pill that goes fully opaque once the
    * assembly-hover reveal fires, so it must not render with nothing in it. AbstractVSActions
    * .showingActions empties the list below the 32px control floor, and per-action suppression via
    * model.actionNames can empty it at any size.
    *
    * Visible content is what is tested, not the number of groups: a group with nothing to show
    * draws no button but would still open an empty pill.
    *
    * The content test is unconditional rather than conditioned on being resident: the non-resident
    * branch used to render regardless of content and drew a sliver above the card. Residency
    * decides only whether mobile suppresses the container, not whether its content is checked.
    */
   get showToolbarContainer(): boolean {
      if(this.mobileDevice && !this.kebabResident) {
         return false;
      }

      return !!this.actionButtonGroups?.some(g => g.visible) || !!this.kebabAction;
   }

   /**
    * Whether the kebab should render split out and resident (visible without a hover), rather than
    * as an ordinary trailing action inside a hover-only strip.
    *
    * Residency is the in-lane design on a device that can hover: geometrically anchored
    * (anchorInTitleLane) and not mobile. Mobile is served by the page-level mobile toolbar
    * (viewer-app's viewer-mobile-toolbar) instead, so it never gets a resident kebab here.
    */
   get shownLeadingItems(): MiniToolbarLeadingItem[] {
      return this.stripItems.filter(item => !item.trailing);
   }

   /** The items drawn right of the strip: the way back from max mode, past the kebab. */
   get shownTrailingItems(): MiniToolbarLeadingItem[] {
      return this.stripItems.filter(item => item.trailing);
   }

   private get stripItems(): MiniToolbarLeadingItem[] {
      return (this.anchorInTitleLane || this.cornerKebab || this.floatStrip) &&
         !this.mobileDevice && this.leadingItems ? this.leadingItems : NO_ITEMS;
   }

   /**
    * The height of an enlarged strip's controls, sized to its lane: 3px of clearance above and
    * below, no taller than 24px and no shorter than 18px. Null without a lane, where the strip keeps
    * its fixed 26px.
    */
   get controlHeight(): number {
      return this.floatStrip && this.laneHeight > 0 ? laneControlHeight(this.laneHeight) : null;
   }

   /**
    * The height of the corner kebab's controls (the kebab, the state icons and the way back): fitted
    * to the title lane when the card has a short one (dense, 20px), so they sit clear of its
    * bottom; null on a card with no title lane, which keeps the 26px circle (#84748).
    */
   get cornerControlHeight(): number {
      return this.cornerKebab && this.toolbarModern && !this.mobileDevice && this.laneHeight > 0 ?
         laneControlHeight(this.laneHeight) : null;
   }

   /**
    * A labelled chip is for the component the state was set on; a component that only receives
    * the state shows the icon, which keeps a dashboard of many filtered components quiet.
    */
   hasOwnState(states: ActiveStateModel[]): boolean {
      return states.some(s => s.own !== false);
   }

   /**
    * Whether an item with a label draws as a labelled chip. A rich lane draws its items as icons,
    * except the way back from max mode, which keeps its label.
    */
   labelled(item: MiniToolbarLeadingItem): boolean {
      return !!item.label && (!this.richLane || item.id === "exit-max-mode");
   }

   /** The chip's text: the value of a single state, or a count when several are active. */
   chipText(states: ActiveStateModel[]): string {
      if(states.length === 1) {
         return states[0].text;
      }

      return states.length + " _#(filters)";
   }

   stateText(state: ActiveStateModel): string {
      return stateLabel(state) + ": " + state.text;
   }

   onLeadingClick(item: MiniToolbarLeadingItem, event: MouseEvent): void {
      event.stopPropagation();

      if(item.states?.length) {
         this.statesOpen = !this.statesOpen;
      }
      else if(item.actionId) {
         this.leadingItemClick.emit(item);
      }
   }

   clearState(state: ActiveStateModel, event: MouseEvent): void {
      event.stopPropagation();
      this.stateClear.emit(state);
      this.statesOpen = false;
   }

   clearAllStates(states: ActiveStateModel[], event: MouseEvent): void {
      event.stopPropagation();
      this.stateClearAll.emit(states);
      this.statesOpen = false;
   }

   @HostListener("document:click", ["$event"])
   onDocumentClick(event: MouseEvent): void {
      if(this.statesOpen &&
         !this.element.nativeElement.querySelector(".mini-toolbar-leading")
            ?.contains(<Node> event.target))
      {
         this.statesOpen = false;
      }
   }

   // a rich lane: the strip is hover-only and its state marker is icons only
   get richLane(): boolean {
      return this.richTitleLane && !this.mobileDevice;
   }

   get kebabResident(): boolean {
      return (this.anchorInTitleLane || this.cornerKebab) && !this.mobileDevice &&
         !this.richTitleLane;
   }

   private get kebabSplit(): { groups: AssemblyActionGroup[], kebab: AssemblyAction } {
      const groups = this.displayActions;
      const lastIndex = groups ? groups.length - 1 : -1;
      const lastGroup = lastIndex >= 0 ? groups[lastIndex] : null;
      const lastActions = lastGroup && lastGroup.actions;

      if(!lastActions || lastActions.length === 0) {
         return { groups, kebab: null };
      }

      const lastAction = lastActions[lastActions.length - 1];

      if(lastAction.id() !== "more actions") {
         return { groups, kebab: null };
      }

      const trimmedGroup = new AssemblyActionGroup(
         lastActions.slice(0, -1), lastGroup.label, lastGroup.icon);
      const trimmedGroups = [...groups.slice(0, lastIndex), trimmedGroup];

      return { groups: trimmedGroups, kebab: lastAction };
   }

   /**
    * Whether the resident kebab occupies the group/action slot current keyboard focus points at.
    * getNextAction()/getPreviousAction() set focusedGroupIndex/focusedActionIndex against
    * getActions() (== displayActions), where the kebab is still the trailing action of the last
    * group, so its slot there — not any index in the trimmed actionButtonGroups — is what the
    * separately-rendered kebab button must check.
    */
   isKebabFocused(): boolean {
      if(!this.kebabAction || !this.displayActions || this.displayActions.length === 0) {
         return false;
      }

      const lastIndex = this.displayActions.length - 1;
      const lastGroup = this.displayActions[lastIndex];

      return this.isFocused(lastIndex, lastGroup.actions.length - 1);
   }

   get binding(): boolean {
      return this.contextProvider.binding;
   }

   get alignLeft(): boolean {
      const width = this.miniToolbarService.getActionsWidth(this.displayActions);
      return this.left + this.width - width < 0;
   }

   /**
    * Whether this strip belongs to a modern assembly. A classic one keeps main's white,
    * gray-bordered action buttons (bg-white2 bd-gray); the modern pill chrome is in the scss.
    */
   get toolbarModern(): boolean {
      return this.actions?.getModel?.()?.vizModern ?? this.vizModern;
   }

   /** An enlarged strip is modern only; a classic one keeps its buttons. */
   get floatStrip(): boolean {
      return this.enlargedStrip && this.toolbarModern && !this.mobileDevice;
   }

   get alignedEnd(): boolean {
      return (this.alignEnd || this.floatStrip) && this.toolbarModern && !this.anchorInTitleLane &&
         !this.cornerKebab;
   }

   /**
    * Whether the kebab is drawn apart from the action buttons, as the resident kebab is: the
    * anchored strip's, and an enlarged strip's, so the kebab keeps one size and place from the
    * card to its enlarged view.
    */
   private get kebabApart(): boolean {
      return this.kebabResident || this.floatStrip;
   }

   get miniToolbarHeight(): number {
      return GuiTool.getMiniToolbarHeight(this.toolbarModern);
   }

   /**
    * Navigate between the toolbar actions.
    * @param {NavigationKeys} key
    */
   navigate(key: NavigationKeys): void {
      if(key == NavigationKeys.LEFT) {
         this.getPreviousAction();
      }
      else if(key == NavigationKeys.RIGHT) {
         this.getNextAction();
      }
      else if(key == NavigationKeys.SPACE) {
         this.getActions()[this.focusedGroupIndex]
            .actions[this.focusedActionIndex].action(null);
      }
   }

   /**
    * Retrieve the visible action before the current selected one.
    */
   private getPreviousAction(): void {
      const actions: AssemblyActionGroup[] = this.getActions();

      for(let i = this.focusedGroupIndex; i >= 0; i--) {
         if(actions[i].visible) {
            const length: number = actions[i].actions.length;

            for(let j = length - 1; j >= 0; j--) {
               const action: AssemblyAction = actions[i].actions[j];

               if(this.focusedGroupIndex != i ||
                  (this.focusedGroupIndex == i && j < this.focusedActionIndex))
               {
                  if(action.visible() && action.enabled()) {
                     this.focusedGroupIndex = i;
                     this.focusedActionIndex = j;
                     this.focusPreviousItem();
                     return;
                  }
               }
            }
         }
      }
   }

   /**
    * Retrieve the next visible action after the current selected one.
    */
   private getNextAction(): void {
      const actions: AssemblyActionGroup[] = this.getActions();
      const groupCount: number = actions.length;

      for(let i = this.focusedGroupIndex; i < groupCount; i++) {
         if(actions[i].visible) {
            const length: number = actions[i].actions.length;

            for(let j = 0; j < length; j++) {
               const action: AssemblyAction = actions[i].actions[j];

               if(this.focusedGroupIndex != i ||
                  (this.focusedGroupIndex == i && j > this.focusedActionIndex))
               {
                  if(action.visible() && action.enabled()) {
                     this.focusedGroupIndex = i;
                     this.focusedActionIndex = j;
                     this.focusNextItem();
                     return;
                  }
               }
            }
         }
      }
   }

   private focusNextItem(): void {
      if(!this.focusedElement || !this.focusedElement.nextElementSibling) {
         setTimeout(() => {
            this.focusedElement =
               this.element.nativeElement.querySelector(".bd-selected-cell");
            this.focusedElement.focus();
         });
      }
      else {
         this.focusedElement = this.focusedElement.nextElementSibling;
         this.focusedElement.focus();
      }
   }

   private focusPreviousItem(): void {
      if(!this.focusedElement || !this.focusedElement.previousElementSibling) {
         setTimeout(() => {
            this.focusedElement =
               this.element.nativeElement.querySelector(".bd-selected-cell");
            this.focusedElement.focus();
         });
      }
      else {
         this.focusedElement = this.focusedElement.previousElementSibling;
      }
   }

   /**
    * Whether the action opens the component's menu (the kebab and the "more" button). Modern
    * only: the strip's markup of a classic assembly stays as on main. The open state of
    * aria-expanded is kept on the button by VSUtil.showDropdownMenus while the menu is open.
    */
   isMenuTrigger(action: AssemblyAction): boolean {
      return this.toolbarModern && (action.id() === "more actions" || action.id() === "menu actions");
   }

   doAction(action: AssemblyAction, event: MouseEvent): void {
      event.stopPropagation();
      action.action(event);
   }

   @HostListener("window:keyup.esc", [])
   onKeyUp() {
      this.statesOpen = false;
      const active = <HTMLElement> document.activeElement;

      // the Escape closed a menu opened from one of this strip's buttons and gave focus back to it:
      // the strip stays, as it does for a resident kebab (below)
      if(active?.getAttribute?.(ESCAPE_RETURNED_ATTR) && this.element.nativeElement.contains(active)) {
         active.removeAttribute(ESCAPE_RETURNED_ATTR);
         return;
      }

      const toolbar = this.element.nativeElement.querySelector(".mini-toolbar");

      if(window.getComputedStyle(toolbar).visibility == "hidden") {
         return;
      }

      // Anchored strips are visibility: visible at rest, so the check above never trips for them
      // and any Esc keyup would dismiss a strip the user never saw. Revealed means the pill is
      // opaque; on a device that cannot hover the resting kebab is the affordance, so never dismiss.
      // Focus inside means the Esc closed the kebab's own menu.
      // The enlarged selection strip (#84703) is revealed the same way, and a mouse-opened menu
      // leaves no escape marker, so it takes the same checks.
      if(this.kebabResident || this.floatStrip) {
         const container = toolbar.querySelector(".mini-toolbar-container");

         if(window.matchMedia?.("(hover: none)")?.matches || !container ||
            window.getComputedStyle(container).opacity === "0" ||
            this.element.nativeElement.contains(document.activeElement))
         {
            return;
         }
      }

      this.miniToolbarService.hideMiniToolbar(this.assembly, true);
   }

   /**
    * Check if the action should be focused on.
    * @param {number} group
    * @param {number} action
    * @returns {boolean}
    */
   isFocused(group: number, action: number): boolean {
      return group == this.focusedGroupIndex && action == this.focusedActionIndex;
   }

   get topY(): number {
      if(this.isPopComponent || this.isActiveDataTip) {
         return Number.NaN;
      }

      // Anchored: the host placed us inside the assembly's title lane, so there is no height to
      // subtract and no viewport clamping to do — an anchored strip cannot leave the assembly.
      if(this.anchorInTitleLane || this.cornerKebab) {
         return this.top;
      }

      // An enlarged strip with a lane centres its controls in it, from where the lane starts.
      if(this.controlHeight != null) {
         return this.laneTop + Math.max(0, Math.floor((this.laneHeight - this.controlHeight) / 2));
      }

      // don't cover resize handle in composer
      const adj = this.contextProvider.composer && !this.contextProvider.vsWizard ? 3 : 0;
      const minTop = 20;
      const above = this.top > minTop || this.forceAbove ? this.top - this.miniToolbarHeight - adj
        : this.top;

      // minTop keeps this branch positive for an assembly sitting low on the canvas, but forceAbove
      // bypasses it. Max mode mounts the strip at top 0 with forceAbove (vs-object-view), so the
      // subtraction lands above the strip's own origin — clipped by that host's overflow-y: hidden,
      // or drawn off-canvas — and the enlarged toolbar never appears. Nothing is floatable above
      // origin, so floor it there.
      return Math.max(0, above);
   }

   // NaN makes the [style.left.px] binding produce an invalid CSS value, which the browser
   // ignores -- leaving whatever position VSDataTipDirective last imperatively set on this
   // same element via Renderer2.setStyle in place, instead of clobbering it back to the
   // static design-time `left`. Mirrors the isPopComponent guard on topY above. Without this,
   // this binding and the directive's setStyle race to own the same style property whenever
   // this.left's value itself changes while a tip is active (e.g. the toolbar's action set,
   // and so its clamped position, changes because an action's visibility changed -- see #76399).
   get leftPx(): number {
      return this.isActiveDataTip ? Number.NaN : this.left;
   }

   get isPopComponent(): boolean {
      return this.popComponentService.isPopComponentShow(this.assembly);
   }

   get isActiveDataTip(): boolean {
      return !!this.dataTipDirective && this.dataTipDirective.isActiveDataTipOwner();
   }
}
