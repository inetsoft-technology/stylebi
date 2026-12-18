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
import { Component, EventEmitter, Input, OnChanges, OnInit, Output, SimpleChanges } from "@angular/core";
import { TableStyleUtil } from "../../../../common/util/table-style-util";
import { StyleConstants } from "../../../../common/util/style-constants";

import { GuiTool } from "../../../../common/util/gui-tool";
import { FixedDropdownDirective } from "../../../../widget/fixed-dropdown/fixed-dropdown.directive";

@Component({
    selector: "style-border-pane",
    templateUrl: "style-border-pane.component.html",
    styleUrls: ["table-style-format-pane.component.scss"],
    imports: [
    FixedDropdownDirective
]
})
export class StyleBorderPaneComponent implements OnInit, OnChanges {
   @Input() borderStyle: number = StyleConstants.THIN_LINE;
   @Output() borderChange: EventEmitter<number> = new EventEmitter<number>();
   styles: Array<{ label: string, value: number, cssClass: string }> = [];
   cssClass: string;
   styleLabel: string = "";

   // Modern visualization only: the trigger takes the shared select look
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   ngOnInit() {
      this.styles = TableStyleUtil.STYLE_BORDER_STYLES;
      this.updateParameters();
   }

   ngOnChanges(changes: SimpleChanges): void {
      if(!!this.styles && this.styles.length > 0) {
         this.updateParameters();
      }
   }

   updateParameters(): void {
      this.cssClass = this.getStyleCssClass();
      this.styleLabel = this.getStyleLabel();
   }

   getStyleLabel(): string {
      if(this.borderStyle == StyleConstants.THIN_LINE) {
         return this.styles[0].label;
      }

      for(let i = 0; i < this.styles.length; i++) {
         if(this.styles[i].value == this.borderStyle) {
            return this.styles[i].label;
         }
      }

      return this.styles[0].label;
   }

   getStyleCssClass(): string {
      for(let i = 0; i < this.styles.length; i++) {
         if(this.styles[i].value == this.borderStyle) {
            return this.styles[i].cssClass;
         }
      }

      return this.styles[0].cssClass;
   }

   setBorderStyle(style: number, cssClass: string) {
      this.borderStyle = style;
      this.borderChange.emit(style);
      this.cssClass = cssClass;
      this.styleLabel = this.getStyleLabel();
   }
}

