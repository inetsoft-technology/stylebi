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
   AfterViewInit,
   Directive,
   ElementRef,
   inject,
   Input,
   OnChanges,
   OnDestroy
} from "@angular/core";

/** The forms of a location, from the full one to the shortest. */
export function locationForms(parts: string[]): string[] {
   const forms = [parts.join(" › ")];

   if(parts.length > 2) {
      forms.push(parts[0] + " › … › " + parts[parts.length - 1]);
   }

   if(parts.length > 1) {
      forms.push("… › " + parts[parts.length - 1]);
   }

   return forms;
}

/** Bug #86431: writes the longest form of a location that fits; CSS cuts the last one. */
@Directive({selector: "[wsInsertLocation]"})
export class WSInsertLocation implements AfterViewInit, OnChanges, OnDestroy {
   @Input("wsInsertLocation") parts: string[];
   private readonly element = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
   private observer: ResizeObserver;

   ngAfterViewInit(): void {
      if(typeof ResizeObserver !== "undefined") {
         this.observer = new ResizeObserver(() => this.fit());
         this.observer.observe(this.element);
      }

      this.fit();
   }

   ngOnChanges(): void {
      this.fit();
   }

   ngOnDestroy(): void {
      this.observer?.disconnect();
   }

   fit(): void {
      for(const form of locationForms(this.parts)) {
         this.element.textContent = form;

         if(this.element.scrollWidth <= this.element.clientWidth) {
            break;
         }
      }
   }
}
