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
import { ScriptPaneTreeModel } from "../../../widget/dialog/script-pane/script-pane-tree-model";
import { NumberStepperComponent } from "../../../widget/number-stepper/number-stepper.component";
import { injectTitleCaps } from "./rich-title-capabilities";
import {
   RichTitleBoxPreview, RichTitleCellDraft, RichTitleDraft, RichTitlePaddingDraft, RichTitleRunPreview,
   RichTitleTone
} from "./rich-title-draft";
import { FOOTER_PLACES, isTimed, maxColSpan, maxRowSpan, spansFillColumn } from "./rich-title-draft-ops";
import { RichTitleBoxHighlightPane } from "./rich-title-box-highlight-pane.component";
import { RichTitleColorField } from "./rich-title-color-field.component";

@Component({
   selector: "rich-title-cell-pane",
   templateUrl: "rich-title-cell-pane.component.html",
   styleUrls: ["rich-title-groups.scss", "rich-title-cell-pane.component.scss"],
   imports: [FormsModule, NumberStepperComponent, RichTitleBoxHighlightPane, RichTitleColorField]
})
export class RichTitleCellPane {
   @Input() draft: RichTitleDraft;
   @Input() cell: RichTitleCellDraft;
   @Input() tones: RichTitleTone[] = [];
   @Input() dark: boolean = false;
   // what the box's Inherit and None show, as #rrggbb
   @Input() titleInk: string | null = null;
   @Input() laneBackground: string | null = null;
   @Input() boxPreview: RichTitleBoxPreview | null = null;
   @Input() runPreviews: RichTitleRunPreview[] = [];
   @Input() vsId: string;
   @Input() objectId: string;
   @Input() variableValues: string[] = [];
   @Input() scriptTreeModel: ScriptPaneTreeModel = null;
   @Output() changed = new EventEmitter<void>();

   get scopeNote(): string {
      const place = this.titleCaps().footer ? FOOTER_PLACES[this.cell.col] :
         `_#(js:column) ${this.cell.col + 1}`;
      return `_#(js:row) ${this.cell.row + 1}, ${place} · _#(js:every run in this cell)`;
   }

   get rowSpanMax(): number {
      return maxRowSpan(this.draft, this.cell);
   }

   get colSpanMax(): number {
      return maxColSpan(this.draft, this.cell);
   }

   readonly titleCaps = injectTitleCaps();
   readonly legendWrapHint = "_#(js:The legend takes two lines: entries that don't fit line 1 go to line 2, and \"+N more\" ends line 2. The row is always two lines tall. A fixed-height row too short for two lines keeps one.)";
   readonly hideHintToday = "_#(js:Drops this cell when the title is too narrow for all its columns. The last such cell goes first.)";
   readonly hideHintLegend = "_#(js:Drops this cell when the title is too narrow for all its columns. The last such cell goes first. A legend counts as about eight characters wide in this check, so it shows \"+N more\" before any cell drops.)";
   readonly wrapHint = "_#(js:A too-long line breaks onto a second line, and the row grows to fit it. A fixed-height row too short for two lines keeps one.)";

   get wrapTitle(): string {
      return this.titleCaps().texts.wrap;
   }

   get legendOnly(): boolean {
      const runs = this.cell.runs;
      return runs.length > 0 && runs.every(r => r.type === "key");
   }

   get canWrap(): boolean {
      // a footer is never more than two lines, and a time never moves a break
      if(this.titleCaps().footer && (this.draft.rows.length > 1 || isTimed(this.draft))) {
         return false;
      }

      return spansFillColumn(this.draft, this.cell) || this.legendOnly;
   }

   get wrapHintText(): string {
      return this.legendOnly ? this.legendWrapHint : this.wrapHint;
   }

   get hideHint(): string {
      return this.draft.cells.some(c => c.runs.some(r => r.type === "key"))
         ? this.hideHintLegend : this.titleCaps().texts.narrow ?? this.hideHintToday;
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
