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
   ElementRef,
   HostListener,
   Input,
   Output,
   OnDestroy,
   Directive,
   NgZone,
   ChangeDetectorRef,
   AfterViewInit,
   EventEmitter
} from "@angular/core";
import { DragEvent } from "../../common/data/drag-event";

@Directive({
    selector: "[dropHighlight]",
    standalone: true
})
export class DropHighlightDirective implements AfterViewInit, OnDestroy {
   @Input() disabled: boolean = false;
   // called on each dragover, the transfer is only known during the drag
   @Input() dropAccept: () => boolean;
   elem: HTMLElement;
   oldBorder: string;
   oldBoxShadow: string;
   private active = false;
   private dragOverFn = (event) => this.dragOver(event);

   constructor(element: ElementRef,
               private changeRef: ChangeDetectorRef,
               private zone: NgZone) {
      this.elem = element.nativeElement;
   }

   ngAfterViewInit() {
      this.oldBorder = this.elem.style.border;
      this.oldBoxShadow = this.elem.style.boxShadow;

      if(!this.oldBorder) {
         this.elem.style.border = this.oldBorder = "2px solid transparent";
      }

      this.zone.runOutsideAngular(() => {
         this.elem.addEventListener("dragover", this.dragOverFn);
      });
   }

   ngOnDestroy() {
      this.elem.removeEventListener("dragover", this.dragOverFn);
   }

   addActiveStyle() {
      if(!this.disabled && !this.active) {
         this.active = true;
         this.elem.style.border = "2px solid var(--inet-composer-overlay-stroke, #66DD66)";
         this.elem.style.boxShadow = "0 0 0 2px var(--inet-composer-overlay-halo)";
         this.changeRef.detectChanges();
      }
   }

   removeActiveStyle() {
      this.active = false;
      this.elem.style.border = this.oldBorder;
      this.elem.style.boxShadow = this.oldBoxShadow;
   }

   @HostListener("dragleave", ["$event"])
   dragLeave(event: DragEvent) {
      this.removeActiveStyle();
   }

   dragOver(event: DragEvent) {
      if(this.dropAccept && !this.dropAccept()) {
         this.removeActiveStyle();
      }
      else {
         this.addActiveStyle();
      }
   }

   @HostListener("drop", ["$event"])
   drop(event: DragEvent) {
      event.preventDefault();
      this.removeActiveStyle();
   }
}
