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
import { Component, EventEmitter, Input, Output } from "@angular/core";
import { RichTitleTone } from "./rich-title-draft";
import { RichTitleColorField, toneLabel } from "./rich-title-color-field.component";

const TONE_PREFIX = "tone:";
const BADGE_TONES = ["good", "bad", "warning", "muted"];

export interface BadgeColors {
   background: string | null;
   foreground: string | null;
}

@Component({
   selector: "rich-title-badge-color-field",
   templateUrl: "rich-title-badge-color-field.component.html",
   imports: [RichTitleColorField]
})
export class RichTitleBadgeColorField {
   @Input() background: string | null = null;
   @Input() foreground: string | null = null;
   @Input() tones: RichTitleTone[] = [];
   @Input() dark: boolean = false;
   @Output() colorsChange = new EventEmitter<BadgeColors>();
   readonly toneNames = BADGE_TONES;
   readonly toneLabel = toneLabel;

   get isNeutral(): boolean {
      return !this.background && !this.foreground;
   }

   get isCustom(): boolean {
      return !this.isNeutral && !this.toneNames.some(n => this.isToneSelected(n));
   }

   isToneSelected(name: string): boolean {
      const tone = TONE_PREFIX + name;
      return this.background === tone && this.foreground === tone;
   }

   chooseNeutral(): void {
      this.colorsChange.emit({ background: null, foreground: null });
   }

   chooseTone(name: string): void {
      const tone = TONE_PREFIX + name;
      this.colorsChange.emit({ background: tone, foreground: tone });
   }

   chooseCustom(): void {
      if(this.isCustom) {
         return;
      }

      const name = this.isNeutral ? "neutral" : this.background.substring(TONE_PREFIX.length);
      const tone = this.tones.find(t => t.name === name);
      const fill = tone ? (this.dark ? tone.darkFill : tone.lightFill) : null;
      const ink = tone ? (this.dark ? tone.darkInk : tone.lightInk) : null;
      this.colorsChange.emit({
         background: fill || (this.isHex(this.background) ? this.background : "#ffffff"),
         foreground: ink || (this.isHex(this.foreground) ? this.foreground : "#000000")
      });
   }

   private isHex(color: string | null): boolean {
      return !!color && color.startsWith("#");
   }
   setBackground(background: string | null): void {
      this.colorsChange.emit({ background, foreground: this.foreground });
   }

   setForeground(foreground: string | null): void {
      this.colorsChange.emit({ background: this.background, foreground });
   }
}
