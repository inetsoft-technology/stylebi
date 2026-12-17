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
   AfterViewInit,
   Component,
   ElementRef,
   Input,
   OnDestroy,
   Output,
   EventEmitter,
   OnChanges,
   SimpleChanges
} from "@angular/core";

import { FormsModule } from "@angular/forms";
import { NgbDropdown, NgbDropdownToggle, NgbDropdownMenu, NgbDropdownItem } from "@ng-bootstrap/ng-bootstrap";
import { EnterSubmitDirective } from "../directive/enter-submit.directive";
import { GuiTool } from "../../common/util/gui-tool";

@Component({
    selector: "format-css-pane",
    templateUrl: "format-css-pane.component.html",
    styleUrls: ["format-css-pane.component.scss", "format-popup-panel.scss"],
    imports: [EnterSubmitDirective, NgbDropdown, FormsModule, NgbDropdownToggle, NgbDropdownMenu, NgbDropdownItem]
})
export class FormatCSSPane implements OnChanges, AfterViewInit, OnDestroy {
   // the Format panel's popup (Bug #84086): with footer on and Modern visualization on, the pane
   // renders the panel variant (card rhythm, a footer with a text Apply button in place of the
   // corner icon); every other host renders the main markup unchanged
   @Input() footer: boolean = false;

   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   get panel(): boolean {
      return this.footer && this.vizShell;
   }

   @Input() cssID: string;
   @Input() cssClass: string;
   @Input() cssIDs: string[] = [];
   @Input() cssClasses: string[] = [];
   @Input() cssType: string;
   @Output() cssIDChange: EventEmitter<string> = new EventEmitter<string>();
   @Output() cssClassChange: EventEmitter<string> = new EventEmitter<string>();
   @Output() onApply: EventEmitter<boolean> = new EventEmitter<boolean>();
   selectedCSSIDIndex: number = -1;
   selectedCSSClassIndexes: number[] = [];
   selectedCSSClassIndex: number = -1;

   // an Esc that closed one of the ID/Class lists (Bug #84144): its keyup must not reach the
   // popup around this pane, so one Esc closes only the list
   private escClosedList = false;
   private removeEscListeners: () => void;

   constructor(private elementRef: ElementRef<HTMLElement>) {
   }

   ngAfterViewInit(): void {
      const root = this.elementRef.nativeElement;
      // capture: this runs before the dropdown directive closes the list on the same keydown
      const down = (e: KeyboardEvent) => {
         this.escClosedList = e.key === "Escape" &&
            !!(e.target as Element)?.closest?.("[ngbDropdown].show");
      };
      const up = (e: KeyboardEvent) => {
         if(e.key === "Escape" && this.escClosedList) {
            this.escClosedList = false;
            e.stopPropagation();
         }
      };
      root.addEventListener("keydown", down, true);
      root.addEventListener("keyup", up, true);
      this.removeEscListeners = () => {
         root.removeEventListener("keydown", down, true);
         root.removeEventListener("keyup", up, true);
      };
   }

   ngOnDestroy(): void {
      this.removeEscListeners?.();
   }

   ngOnChanges(changes: SimpleChanges): void {
      if(!!this.cssIDs && this.cssIDs.length > 0) {
         this.selectedCSSIDIndex = this.cssIDs.indexOf(this.cssID);
      }

      if(!!this.cssClasses && this.cssClasses.length > 0) {
         let selectedCSSClasses = !!this.cssClass ? this.cssClass.split(",") : [];
         this.selectedCSSClassIndexes = selectedCSSClasses.map((val) => this.cssClasses.indexOf(val));
      }
   }

   selectCSSID(choice: string, index: number): void {
      this.selectedCSSIDIndex = index;
      this.cssID = choice;
      this.cssIDChange.emit(choice);
   }

   selectCSSClass(choice: string, index: number): void {
      if(index == -1) {
         this.selectedCSSClassIndexes = [];
      }
      else {
         if(this.selectedCSSClassIndexes.indexOf(index) >= 0) {
            this.selectedCSSClassIndexes.splice(this.selectedCSSClassIndexes.indexOf(index), 1);
         }
         else {
            this.selectedCSSClassIndexes.push(index);
         }
      }

      this.cssClass = this.selectedCSSClassIndexes.filter((i) => i >= 0)
         .map((i) => this.cssClasses[i]).join(",");
      this.cssClassChange.emit(this.cssClass);
   }

   get hasCSSIDs(): boolean {
      return !!this.cssIDs?.length;
   }

   get hasCSSClasses(): boolean {
      return !!this.cssClasses?.length;
   }
}
