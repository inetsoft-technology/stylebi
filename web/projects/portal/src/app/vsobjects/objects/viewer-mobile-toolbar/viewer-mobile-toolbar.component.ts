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
   Component, EventEmitter, Input, Output, ElementRef, ViewChild, OnDestroy,
} from "@angular/core";
import { AbstractVSActions } from "../../action/abstract-vs-actions";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { DropdownOptions } from "../../../widget/fixed-dropdown/dropdown-options";
import { DropdownRef } from "../../../widget/fixed-dropdown/fixed-dropdown-ref";
import { AssemblyAction } from "../../../common/action/assembly-action";
import { AssemblyActionGroup } from "../../../common/action/assembly-action-group";
import { ToolbarActionsHandler } from "../../toolbar-actions-handler";
import { ActiveStateModel, distinctStates } from "../../interaction-states";


@Component({
    selector: "viewer-mobile-toolbar",
    templateUrl: "viewer-mobile-toolbar.component.html",
    styleUrls: ["viewer-mobile-toolbar.component.scss"]
})
export class ViewerMobileToolbarComponent implements OnDestroy {
   // An icon stands alone only where it is widely read the same way. Anything else is named: on
   // the row while it matters to the state on screen, and otherwise in the "..." menu.
   private static readonly ICON_ONLY =
      /(^| )(open-max-mode|close-max-mode|export|search|refresh)$/;
   /** Named on the row, while the component offers them. */
   private static readonly NAMED_IN_ROW =
      /[ -](show-details|apply|reset|clear|unselect|unselect-all|clear-brush|clear-zoom)$/;
   /**
    * These lead the row in this order, so what a selection adds comes after them and never moves
    * them.
    */
   private static readonly LEADING = [/(^| )(open|close)-max-mode$/, /(^| )export$/];
   private static readonly EXIT_MAX_MODE = /close-max-mode$/;
   private static readonly ICON_WIDTH = 46;

   _actions: AbstractVSActions<any>;
   @Output() closeMobileToolbar: EventEmitter<any> = new EventEmitter<any>();
   /** The states to clear, of the selected component. */
   @Output() clearFilters: EventEmitter<ActiveStateModel[]> =
      new EventEmitter<ActiveStateModel[]>();
   @ViewChild("mobileSandwichButton") mobileSandwichElement: ElementRef;
   @ViewChild("closeButton") closeButtonElement: ElementRef;
   /** Takes the tap that closes the menu; see coverPage(). */
   private backdrop: HTMLElement = null;
   mobileSandwichRef: DropdownRef;
   hasToolbarActions: boolean;
   showing: AssemblyActionGroup[] = [];
   more: AssemblyActionGroup[] = [];

   /**
    * Determines if mobile toolbar actions will fit across the screen,
    * if this returns false, the buttons should be compressed
    */
   @Input() set actions(actions: AbstractVSActions<any>) {
      this._actions = actions;
   }

   get actions(): AbstractVSActions<any> {
      return this._actions;
   }

   constructor(private dropdownService: FixedDropdownService) {
   }

   get hasMenuAction(): boolean {
      return this.actions && this.actions.menuActions.some(m => m.visible);
   }

   /**
    * The drill filter, brush and zoom on the selected component. The dashboard toolbar, which
    * clears them otherwise, is not on screen while this one is.
    */
   get componentStates(): ActiveStateModel[] {
      const model: any = this.actions?.getModel?.();
      return model?.vizModern ? distinctStates([model]) : [];
   }

   /**
    * The close button only clears the selection. Over an enlarged component that would leave it
    * enlarged under the dashboard's toolbar, so the shrink button is the one way out.
    */
   get showCloseButton(): boolean {
      return (this.hasMenuAction || this.hasToolbarActions) && !this.hasEnlargedExit;
   }

   private get hasEnlargedExit(): boolean {
      return !!this.actions?.toolbarActions.some(group => group.actions.some(
         a => ViewerMobileToolbarComponent.EXIT_MAX_MODE.test(a.id()) && a.visible()));
   }

   /** Asks the dropdown, which also closes on its own, instead of remembering what was done. */
   private get menuOpen(): boolean {
      return !!this.mobileSandwichRef && !this.mobileSandwichRef.closed;
   }

   /**
    * The dropdown closes as soon as a finger lands outside it, and the same tap would then go on
    * to whatever is there, selecting or deselecting. A see-through layer under the menu takes the
    * tap instead. It goes away with the tap's click, or with the menu when it closes otherwise.
    */
   private coverPage(): void {
      this.uncoverPage();
      const layer = document.createElement("div");
      layer.className = "viewer-mobile-menu-backdrop";
      // just under .fixed-dropdown
      layer.style.cssText = "position:fixed;inset:0;z-index:999899;touch-action:none";
      let touched = false;
      const uncover = () => layer.remove();
      layer.addEventListener("touchstart", () => touched = true, {passive: true});
      layer.addEventListener("mousedown", () => touched = true);
      layer.addEventListener("click", event => {
         event.stopPropagation();
         uncover();
      });
      // a drag or a long press ends without a click
      layer.addEventListener("touchcancel", uncover);
      layer.addEventListener("touchend", () => setTimeout(uncover, 400));
      // where the menu itself goes: in full screen, nothing outside that element is hit
      (this.dropdownService.container || document.body).appendChild(layer);
      this.backdrop = layer;
      this.mobileSandwichRef.dropdownInstance?.onClose.subscribe(() => {
         if(!touched) {
            uncover();
         }
      });
   }

   closeMenu(): void {
      this.mobileSandwichRef.close();
      this.uncoverPage();
   }

   private uncoverPage(): void {
      this.backdrop?.remove();
      this.backdrop = null;
   }

   ngOnDestroy(): void {
      if(this.menuOpen) {
         this.mobileSandwichRef.close();
      }

      this.uncoverPage();
   }

   showMobileSandwichDropdown(component: any): void {
      if(!this.menuOpen) {
         const bounds = this.mobileSandwichElement.nativeElement.getBoundingClientRect();
         let options: DropdownOptions = {
            position: {
               x: bounds.left,
               y: bounds.top + this.mobileSandwichElement.nativeElement.offsetHeight
            },
            contextmenu: true,
            autoClose: true,
            closeOnOutsideClick: true
            // don't pin a z-index: an inline style overrides the .fixed-dropdown
            // stylesheet value (999900) and the pinned 1000 put this menu *below* the
            // mobile paging control (z-index 9999, pointer-events: all), which the
            // viewer plants at the tapped cell. Taps on menu items that overlapped it
            // hit-tested to the control instead and were silently swallowed.
         } as DropdownOptions;
         this.mobileSandwichRef = this.dropdownService.open(component, options);
         this.coverPage();
      }
      else {
         this.closeMenu();
      }
   }

   private rowRank(action: AssemblyAction): number {
      const rank = ViewerMobileToolbarComponent.LEADING.findIndex(r => r.test(action.id()));
      return rank < 0 ? ViewerMobileToolbarComponent.LEADING.length : rank;
   }

   /** The visible toolbar actions, the leading ones first. */
   private visibleActions(): AssemblyAction[] {
      return ToolbarActionsHandler.getVisibleToolbarActions(this.actions?.toolbarActions)
         .reduce((list, group) => list.concat(group.actions), [] as AssemblyAction[])
         .sort((a, b) => this.rowRank(a) - this.rowRank(b));
   }

   private inRow(action: AssemblyAction): boolean {
      // Clear filters stands for these two while it is shown
      if(/ clear-(brush|zoom)$/.test(action.id())) {
         return this.componentStates.length === 0;
      }

      return ViewerMobileToolbarComponent.ICON_ONLY.test(action.id()) ||
         ViewerMobileToolbarComponent.NAMED_IN_ROW.test(action.id()) ||
         this.isMultiSelecting(action);
   }

   private isMultiSelecting(action: AssemblyAction): boolean {
      return action.id().endsWith(" multi-select") &&
         !!this.actions?.getModel?.()?.["multiSelect"];
   }

   /** A button's width, near enough to decide what fits; a CJK character is about twice as wide. */
   private buttonWidth(text: string): number {
      return !text ? ViewerMobileToolbarComponent.ICON_WIDTH :
         Array.from(text).reduce((w, ch) => w + (ch.charCodeAt(0) > 0x2e80 ? 13 : 7), 18);
   }

   /**
    * The actions that are on the row. It cannot scroll and grows off the left edge, so what does
    * not fit beside Clear filters, "..." and Close goes to the menu, where it is named anyway.
    */
   private rowContents(): AssemblyAction[] {
      let room = window.innerWidth - 8 - 2 * ViewerMobileToolbarComponent.ICON_WIDTH -
         (this.componentStates.length ? this.buttonWidth("_#(js:Clear filters)") : 0);

      return this.visibleActions().filter(a => this.inRow(a)).filter(a => {
         const width = this.buttonWidth(this.buttonText(a));
         const fits = width <= room || /close-max-mode$/.test(a.id());
         room -= fits ? width : 0;

         return fits;
      });
   }

   /** The name beside or instead of the icon, or null for a button that is its icon alone. */
   buttonText(action: AssemblyAction): string {
      if(ViewerMobileToolbarComponent.ICON_ONLY.test(action.id())) {
         return null;
      }

      return this.isMultiSelecting(action) ? "_#(js:Done selecting)" : action.label();
   }

   get showingActions(): AssemblyActionGroup[] {
      const visible = this.visibleActions();
      this.hasToolbarActions = visible.length > 0;
      ToolbarActionsHandler.copyActions(
         [new AssemblyActionGroup(this.rowContents())], this.showing);

      return this.showing;
   }

   get moreActions(): AssemblyActionGroup[] {
      // a clear-brush or clear-zoom that Clear filters stands for is in neither place
      const row = new Set(this.rowContents().map(a => a.id()));
      const rest = this.visibleActions().filter(
         a => !row.has(a.id()) && (this.inRow(a) || !/ clear-(brush|zoom)$/.test(a.id())));
      ToolbarActionsHandler.copyActions([new AssemblyActionGroup(rest)], this.more);

      return this.more;
   }

   /**
    * The contents of the single "..." menu: the toolbar actions that are not in the row, then the
    * assembly's menu. The menu carries copies of some toolbar actions, so each id is listed once,
    * and not at all while its button is in the row.
    */
   get menuGroups(): AssemblyActionGroup[] {
      const seen = new Set<string>(this.showingActions
         .reduce((ids, group) => ids.concat(group.actions.map(a => a.id())), [] as string[]));
      // the "menu actions" wrapper stands for the menu, which is listed here itself
      seen.add("menu actions");

      return [...this.moreActions, ...(this.actions?.menuActions ?? [])]
         .map(group => new AssemblyActionGroup(group.actions.filter(action => {
            if(!action.visible() || seen.has(action.id())) {
               return false;
            }

            seen.add(action.id());
            return true;
         })))
         .filter(group => group.actions.length > 0);
   }
}
