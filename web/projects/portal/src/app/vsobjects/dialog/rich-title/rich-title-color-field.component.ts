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
import { Component, EventEmitter, HostBinding, Input, Output } from "@angular/core";
import { ColorEditor } from "../../../widget/color-picker/color-editor.component";
import { RichTitleTone } from "./rich-title-draft";

const DEFAULT_COLOR = "#000000";
const TONE_PREFIX = "tone:";

const TONE_LABELS: { [name: string]: string } = {
   good: "_#(js:Good)",
   bad: "_#(js:Bad)",
   warning: "_#(js:Warning)",
   neutral: "_#(js:Neutral)",
   muted: "_#(js:Muted)"
};

export function toneLabel(name: string): string {
   return TONE_LABELS[name] || name;
}

@Component({
   selector: "rich-title-color-field",
   templateUrl: "rich-title-color-field.component.html",
   styleUrls: ["rich-title-color-field.component.scss"],
   imports: [ColorEditor]
})
export class RichTitleColorField {
   @Input() color: string | null = null;
   @Input() nullLabel: string = "";
   @Input() label: string = null;
   @Input() role: "text" | "background" = "text";
   @HostBinding("attr.role") readonly hostRole = null;
   @Input() tones: RichTitleTone[] = [];
   @Output() colorChange = new EventEmitter<string | null>();

   get isCustom(): boolean {
      return !!this.color && this.color.startsWith("#");
   }

   get isNull(): boolean {
      return !this.color || (!this.isCustom && !this.isTone(this.color));
   }

   get toneNames(): string[] {
      return this.tones.length > 0 ? this.tones.map(t => t.name) : Object.keys(TONE_LABELS);
   }

   isTone(color: string): boolean {
      return !!color && color.startsWith(TONE_PREFIX) &&
         this.toneNames.includes(color.substring(TONE_PREFIX.length));
   }

   isToneSelected(name: string): boolean {
      return this.color === TONE_PREFIX + name;
   }

   toneText(name: string): string {
      return toneLabel(name);
   }

   light(name: string): string | null {
      const tone = this.tones.find(t => t.name === name);
      return !tone ? null : this.role === "background" ? tone.lightFill : tone.lightInk;
   }

   dark(name: string): string | null {
      const tone = this.tones.find(t => t.name === name);
      return !tone ? null : this.role === "background" ? tone.darkFill : tone.darkInk;
   }

   toneTitle(name: string): string | null {
      const light = this.light(name);
      return light == null ? null :
         `${toneLabel(name)}: _#(js:Light) ${light} · _#(js:Dark) ${this.dark(name)}`;
   }

   chooseNull(): void {
      this.colorChange.emit(null);
   }

   chooseTone(name: string): void {
      this.colorChange.emit(TONE_PREFIX + name);
   }

   chooseCustom(): void {
      if(!this.isCustom) {
         this.colorChange.emit(DEFAULT_COLOR);
      }
   }

   pick(color: string): void {
      this.colorChange.emit(color);
   }
}
