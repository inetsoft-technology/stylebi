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
import { Component, ElementRef, EventEmitter, HostBinding, Input, Output, ViewChild } from "@angular/core";
import { FixedDropdownDirective } from "../fixed-dropdown/fixed-dropdown.directive";
import { GuiTool } from "../../common/util/gui-tool";
import { DropdownStackService } from "../fixed-dropdown/dropdown-stack.service";
import { BlockMouseDirective } from "../mouse-event/block-mouse.directive";

@Component({
    selector: "dropdown-view",
    templateUrl: "dropdown-view.component.html",
    styleUrls: ["dropdown-view.component.scss"],
    imports: [BlockMouseDirective, FixedDropdownDirective]
})
export class DropdownView {
   @Input() label: string;
   @Input() isOk: boolean = false;
   @Input() disabled: boolean = false;
   @Input() zIndex: number;
   // "bottom" (Modern visualization only, Bug #84086): the popup opens under anchorElement, 4 px
   // below it, flips above when it does not fit and closes when an ancestor scrolls. The default
   // keeps the popup at the mouse position.
   @Input() placement: "mouse" | "bottom" = "mouse";
   // the element whose box the "bottom" popup is placed against; default: the trigger button
   @Input() anchorElement: Element = null;
   // opt-in (default false), "bottom" only: the open popup moves with anchorElement when the
   // layout around it moves it
   @Input() followAnchor: boolean = false;
   @Output() onToggle = new EventEmitter<string>();
   @Output() closed = new EventEmitter<boolean>();
   @ViewChild(FixedDropdownDirective) dropdown: FixedDropdownDirective;
   @ViewChild("trigger", { read: ElementRef }) triggerRef: ElementRef<HTMLButtonElement>;
   @HostBinding("class.custom-select") readonly customSelectClass = true;
   @HostBinding("class.is-open") open: boolean = false;
   private restoreFocusOnClose: boolean = false;

   get bottomPlacement(): boolean {
      return this.placement === "bottom" && GuiTool.isVizShell();
   }

   constructor(private stackService: DropdownStackService) {
   }

   public close(): void {
      this.restoreFocusOnClose = true;
      this.dropdown.close();
   }

   public focusTrigger(): void {
      this.triggerRef?.nativeElement?.focus();
   }

   public toggled(open: boolean): void {
      this.open = open;

      if(open && this.triggerRef) {
         // blockMouse on the trigger wrapper keeps this trigger's mousedown from reaching the
         // document listener that closes the other open dropdowns, so close them here
         // (Bug #84145). A parent popup holding this dropdown-view stays open.
         this.stackService.closeUnrelated(this.triggerRef.nativeElement);
      }

      this.onToggle.emit(open.toString());

      if(!open) {
         const shouldRestoreFocus = this.restoreFocusOnClose;
         this.restoreFocusOnClose = false;
         this.closed.emit(true);

         if(shouldRestoreFocus && !this.disabled) {
            setTimeout(() => this.focusTrigger());
         }
      }
   }
}
