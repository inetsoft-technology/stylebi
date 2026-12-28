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
   Component, EventEmitter, Input, Output, ElementRef, ViewChild,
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
export class ViewerMobileToolbarComponent {
   /** Up to this many visible actions all stay in the row. */
   private static readonly ROW_LIMIT = 4;
   private static readonly PRIMARY =
      /(^| )(open-max-mode|close-max-mode|export|clear-brush|clear-zoom)$/;
   /**
    * These lead the row in this order, so what a selection adds comes after them and never moves
    * them.
    */
   private static readonly LEADING = [/(^| )(open|close)-max-mode$/, /(^| )export$/];
   private static readonly EXIT_MAX_MODE = /close-max-mode$/;

   _actions: AbstractVSActions<any>;
   @Output() closeMobileToolbar: EventEmitter<any> = new EventEmitter<any>();
   /** The states to clear, of the enlarged component. */
   @Output() clearFilters: EventEmitter<ActiveStateModel[]> =
      new EventEmitter<ActiveStateModel[]>();
   @ViewChild("mobileSandwichButton") mobileSandwichElement: ElementRef;
   @ViewChild("closeButton") closeButtonElement: ElementRef;
   /** The menu was open when the button was pressed; see onMenuButtonDown(). */
   private menuWasOpen: boolean = false;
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
    * The close button only clears the selection. Over an enlarged component that would leave it
    * enlarged under the dashboard's toolbar, so the shrink button is the one way out.
    */
   /**
    * The drill filter, brush and zoom on an enlarged component. The dashboard toolbar, which
    * clears them otherwise, is not on screen then.
    */
   get enlargedStates(): ActiveStateModel[] {
      const model: any = this.actions?.getModel?.();
      return model?.maxMode && model.vizModern ? distinctStates([model]) : [];
   }

   get showCloseButton(): boolean {
      return (this.hasMenuAction || this.hasToolbarActions) && !this.hasEnlargedExit;
   }

   private get hasEnlargedExit(): boolean {
      return !!this.actions?.toolbarActions.some(group => group.actions.some(
         a => ViewerMobileToolbarComponent.EXIT_MAX_MODE.test(a.id()) && a.visible()));
   }

   /**
    * The dropdown closes itself on the document's mousedown, before the button's click, so what
    * the click should do is read here, ahead of that.
    */
   onMenuButtonDown(): void {
      this.menuWasOpen = this.menuOpen;
   }

   /** Asks the dropdown, which also closes on its own, instead of remembering what was done. */
   private get menuOpen(): boolean {
      return !!this.mobileSandwichRef && !this.mobileSandwichRef.closed;
   }

   showMobileSandwichDropdown(component: any): void {
      const wasOpen = this.menuWasOpen || this.menuOpen;
      this.menuWasOpen = false;

      if(!wasOpen) {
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
      }
      else {
         this.mobileSandwichRef.close();
      }
   }

   private rowRank(action: AssemblyAction): number {
      const rank = ViewerMobileToolbarComponent.LEADING.findIndex(r => r.test(action.id()));
      return rank < 0 ? ViewerMobileToolbarComponent.LEADING.length : rank;
   }

   allowedActionsNum(): number {
      let defaultButtons = 1;

      if(this.hasMenuAction) {
         defaultButtons++;
      }

      const byWidth = Math.floor(window.innerWidth / ToolbarActionsHandler.MOBILE_BUTTON_WIDTH) -
         defaultButtons;
      const groups = this.rowActions();

      if(groups[0].actions.filter(a => a.visible()).length <=
         ViewerMobileToolbarComponent.ROW_LIMIT)
      {
         return byWidth;
      }

      const primary = groups[0].actions.filter(a => a.visible() &&
         this.isPrimary(a)).length;

      // one more slot is the "..." button itself
      return Math.min(byWidth, primary + 1);
   }

   /**
    * The row's actions as one group, the leading ones first. A few all stay in the row. Of a long
    * list only the primary ones do, while they apply, and the rest go in the "..." text menu: no
    * icon has to be recognised to be found.
    */
   private rowActions(): AssemblyActionGroup[] {
      const visible = ToolbarActionsHandler.getVisibleToolbarActions(this.actions?.toolbarActions)
         .reduce((list, group) => list.concat(group.actions), [] as AssemblyAction[])
         .sort((a, b) => this.rowRank(a) - this.rowRank(b));

      if(visible.length <= ViewerMobileToolbarComponent.ROW_LIMIT) {
         return [new AssemblyActionGroup(visible)];
      }

      const primary = visible.filter(a => this.isPrimary(a));
      const rest = visible.filter(a => !this.isPrimary(a));

      return [new AssemblyActionGroup(primary.concat(rest))];
   }

   /** Whether an action keeps its place in the row when the others go to the "..." menu. */
   private isPrimary(action: AssemblyAction): boolean {
      // the multi-select toggle stays while the mode is on, so the mode is not hidden in the menu
      return ViewerMobileToolbarComponent.PRIMARY.test(action.id()) ||
         action.id().endsWith(" multi-select") && !!this.actions?.getModel?.()?.["multiSelect"];
   }

   get showingActions(): AssemblyActionGroup[] {
      const actions = ToolbarActionsHandler.getShowingActions(this.rowActions(),
         this.allowedActionsNum());
      ToolbarActionsHandler.copyActions(actions, this.showing);
      this.hasToolbarActions = actions.some(group =>
         group.actions.filter(action => action.visible()).length > 0);

      return this.showing;
   }

   get moreActions(): AssemblyActionGroup[] {
      const actions = ToolbarActionsHandler.getMoreActions(this.rowActions(),
         this.allowedActionsNum());
      ToolbarActionsHandler.copyActions(actions, this.more);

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
