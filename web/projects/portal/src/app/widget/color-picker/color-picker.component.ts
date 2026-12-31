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
import { Component, ElementRef, EventEmitter, Input, Output, ViewChild } from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ColorPalette, RecentColorPalette } from "./color-classes";
import { GuiTool } from "../../common/util/gui-tool";
import { DefaultPalette } from "./default-palette";
import { RecentColorService } from "./recent-color.service";
import { ColorPane } from "./cp-color-pane.component";
import { DropdownRef } from "../fixed-dropdown/fixed-dropdown-ref";
import { DropdownOptions } from "../fixed-dropdown/dropdown-options";
import { FixedDropdownDirective } from "../fixed-dropdown/fixed-dropdown.directive";
import { NgClass } from "@angular/common";

@Component({
    selector: "cp-color-picker",
    templateUrl: "color-picker.component.html",
    styleUrls: ["color-picker.component.scss"],
    imports: [NgClass, FixedDropdownDirective, ColorPane]
})
export class ColorPicker {
   @Input() color: string = "#000000";
   @Input() display: boolean = true;
   @Input() palette: ColorPalette = DefaultPalette.picker;
   @Input() recent: RecentColorPalette = null;
   @Input() enabled: boolean = true;
   @Input() label: string = null;
   @Input() isTableStyle: boolean = false;
   // opt-in (Bug #84086, Format panel popups, Modern visualization only): the popup opens under
   // this element (4 px below it, flips above when it does not fit, closes when an ancestor
   // scrolls) instead of at the mouse position; framed gives it the card look. A framed picker
   // with no popupAnchor opens under its own trigger (Bug #84141).
   @Input() popupAnchor: Element = null;
   @Input() framed: boolean = false;
   // opt-in: the popup takes the focus as it opens
   @Input() focusOnOpen: boolean = false;
   @Output() colorChanged: EventEmitter<string> = new EventEmitter<string>();
   @ViewChild(FixedDropdownDirective) dropdown: FixedDropdownDirective;
   @ViewChild("trigger", { read: ElementRef }) triggerRef: ElementRef<HTMLButtonElement>;
   open: boolean = false;
   private restoreFocusOnClose: boolean = false;

   // org-level modern switch: with it off the picker keeps the main branch look
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   get anchored(): boolean {
      return (!!this.popupAnchor || this.framed) && this.vizShell;
   }

   selectColor(value: string): void {
      this.color = value;
      this.restoreFocusOnClose = true;
      this.dropdown.close();
      this.colorChanged.emit(value);
   }

   toggleDropdown() {
      this.dropdown.toggleDropdown(null);
   }

   dialogOpened(opened: boolean) {
      if(this.dropdown) {
         this.dropdown.closeOnOutsideClick = !opened;
      }
   }

   handleOpenChange(open: boolean): void {
      this.open = open;

      if(!open) {
         const shouldRestoreFocus = this.restoreFocusOnClose;
         this.restoreFocusOnClose = false;

         if(shouldRestoreFocus && this.enabled) {
            setTimeout(() => this.triggerRef?.nativeElement?.focus());
         }
      }
   }

   get colorString(): string {
      let str: string = this.color;

      if(str && str.charAt(0) != "#") {
         let radix = str.startsWith("0x") ? 16 : 10;
         str = "000000" + (parseInt(str, radix) & 0xffffff).toString(16);
         str = "#" + str.substring(str.length - 6);
      }

      return str;
   }
}
