/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
   afterNextRender, Component, ElementRef, EventEmitter, Injector, Input, Output, ViewChild
} from "@angular/core";
import {
   NgbDropdown, NgbDropdownAnchor, NgbDropdownItem, NgbDropdownMenu
} from "@ng-bootstrap/ng-bootstrap";
import { RichTitleComparison, RichTitleComparisonMeasure } from "./rich-title-draft";
import {
   comparisonReason, RichTitleComparisonChoice, RichTitleComparisonKind
} from "./rich-title-comparison-ops";

@Component({
   selector: "rich-title-comparison-menu",
   templateUrl: "rich-title-comparison-menu.component.html",
   styleUrls: ["rich-title-comparison-menu.component.scss"],
   imports: [NgbDropdown, NgbDropdownAnchor, NgbDropdownItem, NgbDropdownMenu]
})
export class RichTitleComparisonMenu {
   @Input() comparison: RichTitleComparison | null = null;
   // false until the server has answered
   @Input() loaded: boolean = false;
   // false when no cell takes a new run
   @Input() canAdd: boolean = false;
   @Input() capMessage: string | null = null;
   @Output() choose = new EventEmitter<RichTitleComparisonChoice>();
   @ViewChild(NgbDropdown) dropdown: NgbDropdown;
   @ViewChild("toggle") toggle: ElementRef<HTMLButtonElement>;
   @ViewChild("menu") menu: ElementRef<HTMLElement>;
   readonly badges: { kind: RichTitleComparisonKind, label: string }[] = [
      { kind: "change", label: "_#(js:richTitle.comparison.change)" },
      { kind: "percentChange", label: "_#(js:richTitle.comparison.percentChange)" }
   ];
   // the badge whose measures are listed
   expanded: RichTitleComparisonKind | null = null;
   reasonShown: boolean = false;

   constructor(private injector: Injector) {
   }

   get reason(): string | null {
      return comparisonReason(this.comparison, this.loaded) ?? this.capMessage;
   }

   get measures(): RichTitleComparisonMeasure[] {
      return this.comparison?.measures ?? [];
   }

   // fixed, so the scrolling pane doesn't clip the menu
   readonly fixedMenu = (options: any): any => ({ ...options, strategy: "fixed" });

   toggleMenu(event: MouseEvent): void {
      if(this.dropdown.isOpen()) {
         this.dropdown.close();
      }
      // a click made by Enter or Space has no detail
      else if(this.openMenu() && event.detail === 0) {
         this.focusItem("first");
      }
   }

   arrow(event: Event, item: "first" | "last"): void {
      event.preventDefault();

      if(this.dropdown.isOpen() || this.openMenu()) {
         this.focusItem(item);
      }
   }

   private openMenu(): boolean {
      if(this.reason || !this.canAdd) {
         return false;
      }

      this.dropdown.open();
      return true;
   }

   private focusItem(item: "first" | "last"): void {
      afterNextRender(() => {
         const items = this.menu.nativeElement.querySelectorAll<HTMLElement>(".dropdown-item");
         items[item === "first" ? 0 : items.length - 1]?.focus({ preventScroll: true });
      }, { injector: this.injector });
   }

   openChanged(open: boolean): void {
      if(!open) {
         this.expanded = null;
      }
   }

   // closes only the menu, the dialog cancels on an Escape that reaches it
   escape(event: Event): void {
      if(this.dropdown.isOpen()) {
         event.stopPropagation();
         event.preventDefault();
         this.dropdown.close();
         this.toggle.nativeElement.focus();
      }
   }

   // a disabled look takes no pointer, so its wrapper passes the click on
   wrapperClicked(event: Event): void {
      if(this.reason && event.target === event.currentTarget) {
         this.toggle.nativeElement.focus();
      }
   }

   chooseLabel(): void {
      this.add("label", null);
   }

   chooseBadge(kind: RichTitleComparisonKind): void {
      if(this.measures.length === 1) {
         this.add(kind, this.measures[0]);
      }
      else if(this.measures.length > 1) {
         this.expanded = this.expanded === kind ? null : kind;
      }
   }

   add(kind: RichTitleComparisonKind, measure: RichTitleComparisonMeasure | null): void {
      this.dropdown.close();
      this.choose.emit({ kind, measure });
   }
}
