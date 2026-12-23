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
import { GuiTool } from "../../../common/util/gui-tool";
import { injectTitleCaps } from "./rich-title-capabilities";
import { RichTitleCellDraft, RichTitleSeriesOption, RichTitleTone } from "./rich-title-draft";
import { SERIES_PREFIX } from "./rich-title-draft-ops";

const DEFAULT_COLOR = "#000000";
const TONE_PREFIX = "tone:";
let nextListId = 0;

export interface RichTitleSeriesGroup {
   key: string;
   label: string;
   options: RichTitleSeriesOption[];
}

// measures first, then one group per field and aggregate in list order
function groupSeries(series: RichTitleSeriesOption[]): RichTitleSeriesGroup[] {
   const measures: RichTitleSeriesGroup =
      { key: "measures", label: "_#(js:Measures)", options: [] };
   const fields: RichTitleSeriesGroup[] = [];

   for(const option of series) {
      if(option.measure) {
         measures.options.push(option);
         continue;
      }

      const key = JSON.stringify([option.field, option.aggregate]);
      let group = fields.find(g => g.key === key);

      if(!group) {
         group = {
            key, options: [],
            label: option.aggregate ? `${option.field} · ${option.aggregate}` : option.field
         };
         fields.push(group);
      }

      group.options.push(option);
   }

   return measures.options.length > 0 ? [measures, ...fields] : fields;
}

function decodePart(text: string): string {
   return decodeURIComponent(text.replace(/\+/g, " "));
}

// the value, or else the measure, a stored key names
function storedText(key: string): string {
   try {
      const parts: { [name: string]: string } = {};

      for(const part of key.split(";")) {
         const eq = part.indexOf("=");

         if(eq < 0) {
            return key;
         }

         parts[part.substring(0, eq)] = decodePart(part.substring(eq + 1));
      }

      return parts["v"] ?? parts["m"] ?? key;
   }
   catch(e) {
      return key;
   }
}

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

// a stored colour as #rrggbb in the chart's look, or null for none or an unknown one
export function shownColor(color: string | null, tones: RichTitleTone[], dark: boolean,
                           role: "text" | "background",
                           series: RichTitleSeriesOption[] | null = null): string | null
{
   if(!color) {
      return null;
   }

   if(color.startsWith("#")) {
      return color;
   }

   if(color.startsWith(TONE_PREFIX)) {
      const tone = (tones || []).find(t => t.name === color.substring(TONE_PREFIX.length));

      if(!tone) {
         return null;
      }

      return role === "background" ? (dark ? tone.darkFill : tone.lightFill) :
         (dark ? tone.darkInk : tone.lightInk);
   }

   if(color.startsWith(SERIES_PREFIX)) {
      const key = color.substring(SERIES_PREFIX.length);
      return (series || []).find(s => s.key === key)?.color || null;
   }

   return null;
}

// what a run in the cell inherits: the box's text colour, else the title's
export function cellInk(cell: RichTitleCellDraft | null, tones: RichTitleTone[],
                        dark: boolean, titleInk: string | null): string | null
{
   return shownColor(cell?.box?.foreground ?? null, tones, dark, "text") ?? titleInk;
}

@Component({
   selector: "rich-title-color-field",
   templateUrl: "rich-title-color-field.component.html",
   styleUrls: ["rich-title-groups.scss", "rich-title-color-field.component.scss"],
   imports: [ColorEditor]
})
export class RichTitleColorField {
   // Modern visualization only: the colour popup uses the Format panel look (#84141)
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   // another colour, e.g. another run's, closes the series list
   @Input() set color(color: string | null) {
      if(color !== this._color) {
         this.seriesOpen = false;
      }

      this._color = color;
   }

   get color(): string | null {
      return this._color;
   }

   private _color: string | null = null;
   @Input() nullLabel: string = "";
   // what the null choice falls back to, on hover
   @Input() nullTitle: string = null;
   // the tone an unset colour draws; its chip then stands for unset
   @Input() nullTone: string | null = null;
   @Input() label: string = null;
   @Input() role: "text" | "background" = "text";
   @HostBinding("attr.role") readonly hostRole = null;
   @Input() tones: RichTitleTone[] = [];
   @Input() series: RichTitleSeriesOption[] = null;
   // the chart's look, for the colour custom starts from
   @Input() darkLook: boolean = false;
   // what the null choice draws, as #rrggbb
   @Input() inherited: string | null = null;
   @Output() colorChange = new EventEmitter<string | null>();
   private readonly titleCaps = injectTitleCaps();
   seriesOpen = false;
   readonly listId = "rich-title-series-list-" + (++nextListId);
   private groupsOf: RichTitleSeriesOption[] = null;
   private groups: RichTitleSeriesGroup[] = [];

   get isCustom(): boolean {
      return !!this.color && this.color.startsWith("#");
   }

   // where series don't apply, a stored one draws like no colour and shows as none
   get isSeries(): boolean {
      return this.titleCaps().seriesColours && !!this.color &&
         this.color.startsWith(SERIES_PREFIX);
   }

   get isNull(): boolean {
      return !this.color || (!this.isCustom && !this.isSeries && !this.isTone(this.color));
   }

   get hasSeriesList(): boolean {
      return this.titleCaps().seriesColours && !!this.series && this.series.length > 0;
   }

   // a bound colour shows even when the chart lists no series
   get showsSeries(): boolean {
      return this.hasSeriesList || this.isSeries;
   }

   get seriesGroups(): RichTitleSeriesGroup[] {
      if(this.groupsOf !== this.series) {
         this.groupsOf = this.series;
         this.groups = groupSeries(this.series || []);
      }

      return this.groups;
   }

   private get boundKey(): string | null {
      return this.isSeries ? this.color.substring(SERIES_PREFIX.length) : null;
   }

   get boundSeries(): RichTitleSeriesOption | null {
      const key = this.boundKey;
      return key == null ? null : (this.series || []).find(s => s.key === key) || null;
   }

   get boundLabel(): string {
      const bound = this.boundSeries;
      return bound ? bound.label : storedText(this.boundKey || "");
   }

   isSeriesSelected(option: RichTitleSeriesOption): boolean {
      return this.boundKey === option.key;
   }

   toggleSeries(): void {
      this.seriesOpen = this.hasSeriesList && !this.seriesOpen;
   }

   chooseSeries(option: RichTitleSeriesOption): void {
      this.seriesOpen = false;
      this.colorChange.emit(SERIES_PREFIX + option.key);
   }

   get toneNames(): string[] {
      return this.tones.length > 0 ? this.tones.map(t => t.name) : Object.keys(TONE_LABELS);
   }

   isTone(color: string): boolean {
      return !!color && color.startsWith(TONE_PREFIX) &&
         this.toneNames.includes(color.substring(TONE_PREFIX.length));
   }

   get hasNullTone(): boolean {
      return !!this.nullTone && this.toneNames.includes(this.nullTone);
   }

   isToneSelected(name: string): boolean {
      return this.color === TONE_PREFIX + name ||
         (this.hasNullTone && name === this.nullTone && this.isNull);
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
      this.seriesOpen = false;
      this.colorChange.emit(null);
   }

   chooseTone(name: string): void {
      this.seriesOpen = false;
      this.colorChange.emit(
         this.hasNullTone && name === this.nullTone ? null : TONE_PREFIX + name);
   }

   // starts from the colour the field draws now
   chooseCustom(): void {
      this.seriesOpen = false;

      if(!this.isCustom) {
         const seed = shownColor(this.color, this.tones, this.darkLook, this.role, this.series) ??
            this.inherited;
         this.colorChange.emit(seed?.startsWith("#") ? seed : DEFAULT_COLOR);
      }
   }

   pick(color: string): void {
      this.colorChange.emit(color);
   }
}
