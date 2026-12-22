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
   Component,
   ElementRef,
   EventEmitter,
   HostListener,
   Input,
   OnInit,
   Output,
   ViewChild
} from "@angular/core";
import { DebounceService } from "../services/debounce.service";
import { GuiTool } from "../../common/util/gui-tool";
import { FixedDropdownDirective } from "../fixed-dropdown/fixed-dropdown.directive";
import { EnterClickDirective } from "../directive/enter-click.directive";
import { MenuKeyboardDirective } from "../directive/menu-keyboard.directive";


const DROPDOWN_TAB_WIDTH = 50;

@Component({
    selector: "responsive-tabs",
    templateUrl: "responsive-tabs.component.html",
    styleUrls: ["responsive-tabs.component.scss"],
    imports: [FixedDropdownDirective, EnterClickDirective, MenuKeyboardDirective]
})
export class ResponsiveTabsComponent implements OnInit {
   @ViewChild("tabSet") tabSet: ElementRef;
   @Input() selectedIndex: number = -1;
   @Input() labelFunction: (tab: any) => string;
   @Output() selectedIndexChange = new EventEmitter<number>();
   _tabs: any[];
   firstTabDropdownIndex: number = -1;
   mobile: boolean;
   // the tab that holds the one Tab stop while focus is inside the tab row (modern look, #84830)
   private rovingIndex: number = -1;

   constructor(private debounceService: DebounceService, private elementRef: ElementRef) {
   }

   ngOnInit(): void {
      this.mobile = GuiTool.isMobileDevice();

      Promise.resolve(null).then(() => {
         this.updateView();
      });
   }

   // Bug #84830: tab pattern with a roving tabindex in the modern look; Classic keeps its markup
   get modern(): boolean {
      return GuiTool.isVizShell();
   }

   /** The tab that is the Tab stop: the focused one, else the selected one, else the first. */
   get tabStop(): number {
      const visible = this.firstTabDropdownIndex === -1 ? (this._tabs || []).length :
         this.firstTabDropdownIndex;

      if(this.rovingIndex >= 0 && this.rovingIndex < visible) {
         return this.rovingIndex;
      }

      if(this.selectedIndex >= 0 && this.selectedIndex < visible) {
         return this.selectedIndex;
      }

      return visible > 0 ? 0 : -1;
   }

   onTabFocus(index: number): void {
      this.rovingIndex = index;
   }

   onTabBlur(event: FocusEvent): void {
      const next = <Element> event.relatedTarget;

      if(!next?.closest || !next.closest("li[role=tab]")) {
         this.rovingIndex = -1;
      }
   }

   /**
    * Left, Right, Home and End move focus between the tabs with no wrap; Enter and Space select the
    * focused tab (manual activation: selecting loads a dashboard).
    */
   onTabsKeydown(event: KeyboardEvent): void {
      const tab = <HTMLElement> event.target;

      if(!this.modern || event.altKey || event.ctrlKey || event.metaKey ||
         !tab?.matches?.("li[role=tab]"))
      {
         return;
      }

      const tabs = Array.from(
         this.tabSet.nativeElement.querySelectorAll("li[role=tab]")) as HTMLElement[];
      const index = tabs.indexOf(tab);
      let next = -1;

      switch(event.key) {
      case "ArrowRight":
         next = Math.min(tabs.length - 1, index + 1);
         break;
      case "ArrowLeft":
         next = Math.max(0, index - 1);
         break;
      case "Home":
         next = 0;
         break;
      case "End":
         next = tabs.length - 1;
         break;
      case "Enter":
      case " ":
         event.preventDefault();
         this.selectTab(index);
         return;
      default:
         return;
      }

      event.preventDefault();
      tabs[next]?.focus();
   }

   selectTab(index: number) {
      this.rovingIndex = -1;
      this.selectedIndex = index;
      this.selectedIndexChange.emit(index);
   }

   @Input()
   set tabs(tabs: any[]) {
      this._tabs = tabs;
      Promise.resolve(null).then(() => {
         this.updateView();
      });
   }

   get tabs(): any[] {
      return this._tabs;
   }

   private updateView(): void {
      if(!this.tabSet) {
         return;
      }

      // need to unhide the tabs to figure out if they can fit in cases where
      // the window size gets larger
      if(this.firstTabDropdownIndex !== -1) {
         this.firstTabDropdownIndex = -1;
         setTimeout(() => {
            this.updateView();
         }, 10);
         return;
      }

      const width = this.elementRef.nativeElement.getBoundingClientRect().width;
      const tabs = this.tabSet.nativeElement.querySelectorAll("li.tab");
      let totalWidth = 0;

      for(let i = 0; i < tabs.length; i++) {
         const tabWidth = tabs[i].getBoundingClientRect().width;
         totalWidth += tabWidth;

         if(totalWidth > width) {
            this.firstTabDropdownIndex = i;

            // if there is no space for the dropdown tab then put the previous
            // tab inside of the dropdown as well
            if(totalWidth - tabWidth + DROPDOWN_TAB_WIDTH > width) {
               this.firstTabDropdownIndex--;
            }

            return;
         }
      }
   }

   @HostListener("window:resize", ["$event"])
   onResize(event) {
      this.updateView();
   }

   getTabLabel(tab: any): string {
      return this.labelFunction ? this.labelFunction(tab) : tab;
   }
}
