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
import { HttpClient } from "@angular/common/http";
import {
   Component, ElementRef, EventEmitter, Injectable, Input, OnInit, Output, ViewChild
} from "@angular/core";
import { Observable, of } from "rxjs";
import { catchError, map, shareReplay } from "rxjs/operators";
import { FixedDropdownDirective } from "../../../widget/fixed-dropdown/fixed-dropdown.directive";
import { ListboxNavDirective } from "../../../widget/listbox-nav/listbox-nav.directive";
import { ICON_NAMES, iconLabel } from "../../../vsobjects/dialog/rich-title/rich-title-icons";

const ICONS_URI = "../api/composer/vs/rich-title/icons";
const COLUMNS = 8;

export interface KpiCardIcon {
   name: string;
   // null: the pictures couldn't be read
   path: string | null;
}

/** The icons with their pictures, read once; a failed read is tried again by the next form. */
@Injectable({ providedIn: "root" })
export class KpiCardIconList {
   private icons: Observable<KpiCardIcon[]> = null;

   constructor(private http: HttpClient) {
   }

   get(): Observable<KpiCardIcon[]> {
      this.icons = this.icons ?? this.http.get<KpiCardIcon[]>(ICONS_URI).pipe(
         map(icons => icons ?? []),
         catchError(() => {
            this.icons = null;
            return of(ICON_NAMES.map(name => ({ name, path: null })));
         }),
         shareReplay(1));
      return this.icons;
   }
}

@Component({
   selector: "kpi-card-icon-picker",
   templateUrl: "kpi-card-icon-picker.component.html",
   styleUrls: ["kpi-card-icon-picker.component.scss"],
   imports: [FixedDropdownDirective, ListboxNavDirective]
})
export class KpiCardIconPicker implements OnInit {
   @Input() icon: string | null = null;
   // id of the button, for its label
   @Input() buttonId: string = null;
   @Input() labelId: string = null;
   @Output() iconChange = new EventEmitter<string | null>();
   @ViewChild("trigger", { read: ElementRef }) trigger: ElementRef<HTMLButtonElement>;
   @ViewChild(FixedDropdownDirective) dropdown: FixedDropdownDirective;
   icons: KpiCardIcon[] = [];
   open: boolean = false;
   readonly nameOf = iconLabel;

   constructor(private list: KpiCardIconList) {
   }

   ngOnInit(): void {
      this.list.get().subscribe(icons => this.icons = icons);
   }

   get path(): string | null {
      return this.icons.find(icon => icon.name === this.icon)?.path ?? null;
   }

   choose(icon: string | null): void {
      this.close();

      if(icon !== this.icon) {
         this.iconChange.emit(icon);
      }
   }

   close(): void {
      this.trigger.nativeElement.focus();
      this.dropdown.close();
   }

   // the list is a grid: the listbox's own arrows would only step one by one
   move(event: KeyboardEvent): void {
      const step = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -COLUMNS, ArrowDown: COLUMNS }[event.key];

      if(!step) {
         return;
      }

      event.preventDefault();
      event.stopPropagation();
      const cells = Array.from((event.currentTarget as HTMLElement).closest("[role=listbox]")
         .querySelectorAll<HTMLElement>("[role=option]"));
      const from = cells.indexOf(event.currentTarget as HTMLElement);
      // None stands alone in the first row
      const to = from === 0 ? (step > 0 ? 1 : 0) : from + step < 1 ? 0 : from + step;
      cells[Math.min(to, cells.length - 1)].focus();
   }
}
