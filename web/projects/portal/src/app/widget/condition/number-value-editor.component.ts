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
   AfterViewInit, Component, ElementRef, EventEmitter, Input, OnChanges, Output, SimpleChanges,
   ViewChild
} from "@angular/core";
import { XSchema } from "../../common/data/xschema";

@Component({
    selector: "number-value-editor",
    templateUrl: "number-value-editor.component.html",
    imports: []
})
export class NumberValueEditor implements OnChanges, AfterViewInit {
   @Input() type: string;
   @Input() value: number | string;
   @Input() min: number;
   @Output() valueChange: EventEmitter<number | string> = new EventEmitter<number | string>();
   @Output() addValue: EventEmitter<any> = new EventEmitter<any>();
   @ViewChild("inputElement") inputElement: ElementRef<HTMLInputElement>;

   // The last value this editor emitted. The DOM text is written back only for a value that
   // came from outside, so intermediate text such as "-" or "1e" (read as "" by a number
   // input) is never wiped by the echo of the value just emitted.
   private emitted: number | string = undefined;

   ngOnChanges(changes: SimpleChanges): void {
      if(changes["value"] && this.value !== this.emitted) {
         this.writeValue();
      }
   }

   ngAfterViewInit(): void {
      this.writeValue();
   }

   private writeValue(): void {
      if(this.inputElement) {
         this.inputElement.nativeElement.value = this.value == null ? "" : String(this.value);
      }
   }

   onInput(event: Event): void {
      const text = (event.target as HTMLInputElement).value;
      this.value = NumberValueEditor.parseInput(text, this.type);
      this.emitted = this.value;
      this.valueChange.emit(this.value);
   }

   /**
    * Read the typed text. A number input read as a JS number rounds a whole number
    * above 2^53 to a neighbour (9007199254740995 becomes 9007199254740996), so such a
    * long or double value is kept as its text and parsed exactly by the server (bug #82378).
    */
   static parseInput(text: string, type: string): number | string {
      if(text == null || text.trim() === "") {
         return null;
      }

      const num = parseFloat(text);

      if((type == XSchema.LONG || type == XSchema.DOUBLE) && /^[+-]?\d+$/.test(text.trim()) &&
         !Number.isSafeInteger(num))
      {
         return text.trim();
      }

      return num;
   }

   updateValue(): void {
      if(this.min && Number(this.value) < this.min) {
         this.value = this.min;
         this.emitted = this.value;
         this.writeValue();
         this.valueChange.emit(this.value);
      }
   }
}
