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
   AfterViewChecked,
   AfterViewInit,
   Component,
   Input, OnDestroy,
   OnInit,
   ViewChild
} from "@angular/core";
import { NgbDropdown, NgbDropdownToggle, NgbTooltip, NgbDropdownMenu } from "@ng-bootstrap/ng-bootstrap";
import { Subject } from "rxjs";
import { takeUntil } from "rxjs/operators";
import { DropdownObserver } from "../../services/dropdown-observer.service";
import { ToolbarActionGroup } from "../toolbar-action-group";
import { ToolbarAction } from "../toolbar-action";
import { FormsModule } from "@angular/forms";
import { NgClass } from "@angular/common";

@Component({
    selector: "toolbar-group",
    templateUrl: "toolbar-group.component.html",
    styleUrls: ["toolbar-group.component.scss"],
    imports: [NgbDropdown, NgbDropdownToggle, NgbTooltip, NgClass, NgbDropdownMenu, FormsModule]
})
export class ToolbarGroup implements OnInit, AfterViewInit, OnDestroy {
   @Input() asMenu: boolean = false;
   @Input() actionGroup: ToolbarActionGroup;
   @Input() mergeActionGroup: ToolbarActionGroup;
   @Input() snapToObjects: boolean = false;
   @Input() snapToGrid: boolean = false;
   @Input() childGroupToolbar: boolean = false;
   @Input() placeOnRight: boolean = false;
   @Input() showTooltips: boolean = false;
   // Bug #84707: the compact Composer band (modern look). Default off keeps today's markup. On: actions
   // render icon-only (label kept visually hidden as the accessible name) unless action.iconOnly is
   // false, labels get an ellipsis box, and actions of different sections get a divider.
   @Input() iconOnly: boolean = false;
   @ViewChild(NgbDropdown) dropdown: NgbDropdown;

   private static counter = 0;
   dropdownId: string;
   private destroy$ = new Subject<void>();

   constructor(private dropdownObserver: DropdownObserver) {}

   ngOnInit(): void {
      // a counter, not the clock: instances created in the same millisecond got the same id
      this.dropdownId = "toolbar-group-" + (++ToolbarGroup.counter);
   }

   ngAfterViewInit(): void {
      if(this.dropdown) {
         this.dropdown.openChange
            .pipe(takeUntil(this.destroy$))
            .subscribe(open => {
               if(open) {
                  this.dropdownObserver.onDropdownOpened();
               }
               else {
                  this.dropdownObserver.onDropdownClosed();
               }
            });
      }
   }

   ngOnDestroy(): void {
      if(this.dropdown && this.dropdown.isOpen()) {
         this.dropdownObserver.onDropdownClosed();
      }

      this.destroy$.next();
      this.destroy$.unsubscribe();
   }

   getStyle(secondLevelParent: number) {
      let butClass: string = "";

      switch(secondLevelParent){
         case 0:
            butClass = this.childGroupToolbar ? "dropdown-item" :
               "btn composer-btn toolbar-btn pb-1 ps-1 pe-1";
            break;
         case 1:
            butClass = this.childGroupToolbar ? "left" : this.bottomPlacement;
            break;
         case 2:
            butClass = this.childGroupToolbar ? "second-dropdown-item" : "dropdown-item";
            break;
         case 3:
            butClass = this.childGroupToolbar ? "second-item-label" : "item-label";
            break;
      }

      return butClass;
   }

   get bottomPlacement(): string {
      return this.placeOnRight ? "bottom-right" : "bottom-left";
   }

   click(event: any) {
      if(this.childGroupToolbar) {
         event.stopPropagation();
      }
   }

   hasVisibleAction(): boolean {
      return !!this.actionGroup && (this.actionGroup.actions || []).some((a: ToolbarAction) => a.visible());
   }

   isIconOnly(action: ToolbarAction): boolean {
      return this.iconOnly && action.iconOnly !== false;
   }

   iconOnlyTooltip(action: ToolbarAction): string {
      return (!!action.tooltip && action.tooltip()) || action.label;
   }

   // a divider goes between two visible actions of different sections, never first or last
   dividerBefore(action: ToolbarAction, index: number): boolean {
      if(!action.section) {
         return false;
      }

      const actions: ToolbarAction[] = this.actionGroup.actions || [];

      for(let i = index - 1; i >= 0; i--) {
         if(actions[i].visible()) {
            return !!actions[i].section && actions[i].section !== action.section;
         }
      }

      return false;
   }

   isCheckboxInput(action: ToolbarAction) {
      return action.iconClass === "form-check-input";
   }

   getSnapToModel(action: ToolbarAction): boolean {
      return action.label === "Snap to grid" ? this.snapToGrid : this.snapToObjects;
   }
}
