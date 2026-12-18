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
import { Component, EventEmitter, HostBinding, Input, OnInit, Output, ViewChild,
         ElementRef } from "@angular/core";
import { LineStyle } from "../../common/data/line-style";

import { GuiTool } from "../../common/util/gui-tool";
import { FixedDropdownDirective } from "../fixed-dropdown/fixed-dropdown.directive";
import { ListboxNavDirective } from "../listbox-nav/listbox-nav.directive";
import { LINE_STYLE_NAMES, lineStyleTriggerName } from "./line-style-names";

@Component({
    selector: "style-dropdown",
    templateUrl: "style-dropdown.component.html",
    styleUrls: ["style-dropdown.component.scss"],
    imports: [FixedDropdownDirective, ListboxNavDirective]
})
export class StyleDropdown implements OnInit {
   @Input() style: string;
   @Input() color: string;
   @Input() noneAvailable: boolean = true;
   @Output() styleChange: EventEmitter<string> = new EventEmitter<string>();
   @Input() isPresenter: boolean = false;
   // the field label: the picker's accessible name (modern look, Bug #84563)
   @Input() ariaLabel: string;
   @ViewChild("dropdownBody") dropdownBody: ElementRef;
   @ViewChild(FixedDropdownDirective) dropdown: FixedDropdownDirective;
   @HostBinding("class.custom-select") readonly customSelectClass = true;
   @HostBinding("class.is-open") open: boolean = false;
   public LineStyle = LineStyle;
   public lineStyles: string[];

   ngOnInit(): void {
      const lineStyles = this.noneAvailable ? [LineStyle.NONE] : [];

      if(this.isPresenter) {
         this.lineStyles = lineStyles.concat([
            LineStyle.ULTRA_THIN_LINE,
            LineStyle.THIN_THIN_LINE,
            LineStyle.THIN_LINE,
            LineStyle.MEDIUM_LINE,
            LineStyle.THICK_LINE,
            LineStyle.DOUBLE_LINE,
            LineStyle.DOT_LINE,
            LineStyle.DASH_LINE,
            LineStyle.MEDIUM_DASH,
            LineStyle.LARGE_DASH,
            LineStyle.RAISED_3D,
            LineStyle.LOWERED_3D,
            LineStyle.DOUBLE_3D_RAISED,
            LineStyle.DOUBLE_3D_LOWERED
         ]);
      }
      else {
         this.lineStyles = lineStyles.concat([
            LineStyle.THIN_LINE,
            LineStyle.MEDIUM_LINE,
            LineStyle.THICK_LINE,
            LineStyle.DOUBLE_LINE,
            LineStyle.DOT_LINE,
            LineStyle.DASH_LINE,
            LineStyle.MEDIUM_DASH,
            LineStyle.LARGE_DASH
         ]);
      }
   }

   choose(style: string): void {
      this.style = style;
      this.styleChange.emit(style);

      // a choice made from the keyboard closes the list and returns to the trigger (modern look)
      if(this.vizShell) {
         this.dropdown?.close();
         setTimeout(() => this.dropdownBody?.nativeElement?.focus());
      }
   }

   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   getStyleName(style: string): string {
      return LINE_STYLE_NAMES[style] ?? style;
   }

   get triggerLabel(): string {
      return lineStyleTriggerName(this.ariaLabel, this.getStyleName(this.style));
   }

   handleOpenChange(open: boolean): void {
      this.open = open;
   }

   get dropdownMinWidth(): number {
      return this.dropdownBody && this.dropdownBody.nativeElement
         ? this.dropdownBody.nativeElement.offsetWidth : null;
   }
}
