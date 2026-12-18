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
import { FormsModule } from "@angular/forms";
import { NumberStepperComponent } from "../../../widget/number-stepper/number-stepper.component";
import {
   RichTitleCellDraft, RichTitleDraft, RichTitlePaddingDraft, RichTitleTone
} from "./rich-title-draft";
import { maxColSpan, maxRowSpan, spansFillColumn } from "./rich-title-draft-ops";
import { RichTitleColorField } from "./rich-title-color-field.component";

@Component({
   selector: "rich-title-cell-pane",
   templateUrl: "rich-title-cell-pane.component.html",
   styleUrls: ["rich-title-groups.scss", "rich-title-cell-pane.component.scss"],
   imports: [FormsModule, NumberStepperComponent, RichTitleColorField]
})
export class RichTitleCellPane {
   @Input() draft: RichTitleDraft;
   @Input() cell: RichTitleCellDraft;
   @Input() tones: RichTitleTone[] = [];
   @Input() dark: boolean = false;
   // what the box's Inherit and None show, as #rrggbb
   @Input() titleInk: string | null = null;
   @Input() laneBackground: string | null = null;
   @Output() changed = new EventEmitter<void>();

   get scopeNote(): string {
      return `_#(js:row) ${this.cell.row + 1}, _#(js:column) ${this.cell.col + 1} · _#(js:every run in this cell)`;
   }

   get rowSpanMax(): number {
      return maxRowSpan(this.draft, this.cell);
   }

   get colSpanMax(): number {
      return maxColSpan(this.draft, this.cell);
   }

   readonly wrapTitle = "_#(js:Only cells in a Fill column wrap.)";
   readonly wrapHint = "_#(js:A too-long line breaks onto a second line, and the row grows to fit it. A fixed-height row too short for two lines keeps one.)";

   get canWrap(): boolean {
      return spansFillColumn(this.draft, this.cell);
   }

   setWrap(on: boolean): void {
      this.cell.wrap = on;
      this.changed.emit();
   }

   setBox(on: boolean): void {
      this.cell.box = on ? {
         background: null, foreground: null, radius: 0,
         padding: { top: 3, left: 8, bottom: 3, right: 8 }, fill: false
      } : null;
      this.changed.emit();
   }

   setBackground(color: string | null): void {
      this.cell.box.background = color;
      this.changed.emit();
   }

   setForeground(color: string | null): void {
      this.cell.box.foreground = color;
      this.changed.emit();
   }

   setRadius(radius: number): void {
      this.cell.box.radius = radius;
      this.changed.emit();
   }

   setPadding(side: keyof RichTitlePaddingDraft, value: number): void {
      this.cell.box.padding[side] = value;
      this.changed.emit();
   }

   setFill(on: boolean): void {
      this.cell.box.fill = on;
      this.changed.emit();
   }

   setRowSpan(span: number): void {
      this.cell.rowSpan = span;
      this.changed.emit();
   }

   setColSpan(span: number): void {
      this.cell.colSpan = span;
      this.changed.emit();
   }

   readonly alignHint = "_#(js:Auto follows the column. A cell spanning columns follows its first column.)";
   readonly vAlignHint = "_#(js:Auto follows the row; a cell spanning rows sits at the top. Top, Center and Bottom place the cell in the rows it spans, apart from the row's baseline.)";

   get autoAlign(): string {
      const col = this.draft.columns[this.cell.col];
      let word = "_#(js:richTitle.align.start)";

      if(col?.align === "CENTER") {
         word = "_#(js:Center)";
      }
      else if(col?.align === "END") {
         word = "_#(js:richTitle.align.end)";
      }

      return `_#(js:Auto) (${word})`;
   }

   get autoVAlign(): string {
      const span = Math.min(this.cell.rowSpan, this.draft.rows.length - this.cell.row);
      const row = this.draft.rows[this.cell.row];
      let word = "_#(js:Baseline)";

      if(span > 1 || row?.vAlign === "START") {
         word = "_#(js:Top)";
      }
      else if(row?.vAlign === "CENTER") {
         word = "_#(js:Center)";
      }
      else if(row?.vAlign === "END") {
         word = "_#(js:Bottom)";
      }

      return `_#(js:Auto) (${word})`;
   }

   setAlign(value: string): void {
      this.cell.align = value ? value as RichTitleCellDraft["align"] : null;
      this.changed.emit();
   }

   setVAlign(value: string): void {
      this.cell.vAlign = value ? value as RichTitleCellDraft["vAlign"] : null;
      this.changed.emit();
   }

   setHideWhenNarrow(on: boolean): void {
      this.cell.hideWhenNarrow = on;
      this.changed.emit();
   }
}
