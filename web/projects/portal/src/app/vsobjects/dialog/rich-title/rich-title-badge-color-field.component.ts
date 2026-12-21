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
import { RichTitleColorField, shownColor, toneLabel } from "./rich-title-color-field.component";

const TONE_PREFIX = "tone:";
const NEUTRAL = TONE_PREFIX + "neutral";
const BADGE_TONES = ["good", "bad", "warning", "muted"];
const BOX_TONES = ["neutral", ...BADGE_TONES];

export interface BadgeColors {
   background: string | null;
   foreground: string | null;
}

@Component({
   selector: "rich-title-badge-color-field",
   templateUrl: "rich-title-badge-color-field.component.html",
   styleUrls: ["rich-title-groups.scss", "rich-title-color-field.component.scss"],
   imports: [RichTitleColorField]
})
export class RichTitleBadgeColorField {
   @Input() background: string | null = null;
   @Input() foreground: string | null = null;
   @Input() tones: RichTitleTone[] = [];
   @Input() dark: boolean = false;
   @Input() noneLabel: string | null = null;
   // offers the neutral tone as its own chip beside the none chip
   @Input() neutralTone: boolean = false;
   // names the choice group for screen readers
   @Input() label: string = null;
   // the run's inherited text colour, drawn by automatic text on a fixed fill
   @Input() inherited: string | null = null;
   // the run's own colours, which a rule's null keeps
   @Input() baseBackground: string | null = null;
   @Input() baseForeground: string | null = null;
   @Output() colorsChange = new EventEmitter<BadgeColors>();
   readonly toneLabel = toneLabel;

   get toneNames(): string[] {
      return this.neutralTone ? BOX_TONES : BADGE_TONES;
   }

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

   swatchFill(name: string, darkLook: boolean): string | null {
      const tone = this.findTone(name);
      return !tone ? null : darkLook ? tone.darkFill : tone.lightFill;
   }

   // the pill's ink as a 1px inner border
   swatchInk(name: string, darkLook: boolean): string | null {
      const tone = this.findTone(name);
      return !tone ? null : `inset 0 0 0 1px ${darkLook ? tone.darkInk : tone.lightInk}`;
   }

   toneTitle(name: string): string | null {
      const tone = this.findTone(name);
      return !tone ? null :
         `${toneLabel(name)}: _#(js:Light) ${tone.lightInk}/${tone.lightFill} · ` +
         `_#(js:Dark) ${tone.darkInk}/${tone.darkFill}`;
   }

   private findTone(name: string): RichTitleTone | undefined {
      return this.tones.find(t => t.name === name);
   }

   chooseNeutral(): void {
      this.colorsChange.emit({ background: null, foreground: null });
   }

   chooseTone(name: string): void {
      const tone = TONE_PREFIX + name;
      this.colorsChange.emit({ background: tone, foreground: tone });
   }

   // starts from the fill and ink the pill draws now
   chooseCustom(): void {
      if(this.isCustom) {
         return;
      }

      this.colorsChange.emit({
         background: this.fillOf(this.background) || "#ffffff",
         foreground: this.inkOf(this.background, this.foreground) || "#000000"
      });
   }

   // what each custom field's null choice draws
   get nullFill(): string | null {
      return this.fillOf(null);
   }

   get nullInk(): string | null {
      return this.inkOf(this.background, null);
   }

   private fillOf(background: string | null): string | null {
      return shownColor(background ?? this.baseBackground, this.tones, this.dark, "background") ??
         shownColor(NEUTRAL, this.tones, this.dark, "background");
   }

   // text without a colour follows the fill: its tone, neutral, or the run's on a fixed fill
   private inkOf(background: string | null, foreground: string | null): string | null {
      const bg = background ?? this.baseBackground;
      const ink = shownColor(foreground ?? this.baseForeground, this.tones, this.dark, "text");

      if(ink) {
         return ink;
      }

      if(this.isHex(bg)) {
         return this.inherited;
      }

      return shownColor(bg, this.tones, this.dark, "text") ??
         shownColor(NEUTRAL, this.tones, this.dark, "text");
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
