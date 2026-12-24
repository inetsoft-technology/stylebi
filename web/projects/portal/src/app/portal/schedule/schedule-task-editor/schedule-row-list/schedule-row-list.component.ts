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
import { Component, ElementRef, EventEmitter, Input, Output } from "@angular/core";
import { fillTemplate, RowSummary } from "../schedule-row-summary";

/** One row of the list: the summary and whether the row is incomplete. */
export interface ScheduleRowItem {
   summary: RowSummary;
   attention: boolean;
}

/**
 * Returns the previous array when the next one holds the same rows, so a getter that rebuilds the rows
 * on every change-detection pass hands the list a stable input.
 */
export function stableRows(previous: ScheduleRowItem[], next: ScheduleRowItem[]): ScheduleRowItem[] {
   if(previous && previous.length === next.length &&
      previous.every((row, i) => row.summary.lead === next[i].summary.lead &&
         row.summary.rest === next[i].summary.rest && row.attention === next[i].attention))
   {
      return previous;
   }

   return next;
}

let nextId = 0;

/**
 * The modern look's list of a task's schedules (Condition tab) or actions (Action tab), under the
 * editor. Presentational: it draws the rows and reports what the user did; the pane owns the model.
 * A section labelled by its heading holds a ul of li; each li has a select button and, when there is
 * more than one row, a sibling delete button. Tab and Shift+Tab only: no arrow, Home, End or
 * Delete handling.
 */
@Component({
   selector: "schedule-row-list",
   templateUrl: "./schedule-row-list.component.html",
   styleUrls: ["./schedule-row-list.component.scss"]
})
export class ScheduleRowList {
   /** "condition" names the rows schedules, "action" actions. */
   @Input() kind: "condition" | "action" = "condition";
   @Input() rows: ScheduleRowItem[] = [];
   @Input() selectedIndex = 0;
   /** The editor is saving: select, Add and Delete do nothing and report it (aria-disabled). */
   @Input() isSaving = false;
   @Output() selectRow = new EventEmitter<number>();
   @Output() addRow = new EventEmitter<void>();
   @Output() deleteRow = new EventEmitter<number>();
   /** An action was refused because the task is being saved. */
   @Output() blocked = new EventEmitter<void>();

   readonly titleId = "schedule-row-list-title-" + (nextId++);
   announcement = "";
   private announceCount = 0;

   constructor(private host: ElementRef<HTMLElement>) {
   }

   get condition(): boolean {
      return this.kind === "condition";
   }

   get title(): string {
      return fillTemplate(this.condition ? "_#(js:Schedules ({0}\\))" : "_#(js:Actions ({0}\\))",
                          this.rows.length);
   }

   get addLabel(): string {
      return this.condition ? "_#(js:Add schedule)" : "_#(js:Add action)";
   }

   get deleteLabel(): string {
      return this.condition ? "_#(js:Delete schedule)" : "_#(js:Delete action)";
   }

   onSelect(index: number): void {
      if(this.isSaving) {
         this.blocked.emit();
         return;
      }

      this.selectRow.emit(index);
   }

   onAdd(): void {
      if(this.isSaving) {
         this.blocked.emit();
         return;
      }

      this.addRow.emit();
   }

   onDelete(index: number): void {
      if(this.isSaving) {
         this.blocked.emit();
         return;
      }

      this.deleteRow.emit(index);
   }

   /** Says something in the polite live region. */
   announce(text: string): void {
      // a repeated sentence is read again when the region's text really changes
      this.announcement = text + (this.announceCount++ % 2 ? "\u200b" : "");
   }

   focusSelect(index: number): void {
      const focus = () =>
         this.query<HTMLElement>(`.schedule-row-list__select[data-row="${index}"]`)?.focus();
      focus();

      // A confirm dialog that is still closing gives focus back to the control that opened it when its
      // window goes away, and the rows are tracked by index, so that control can be the delete button
      // of the row now at this position. Focus the select button again once the dialog is gone.
      const doc = this.host.nativeElement.ownerDocument;
      let tries = 0;
      const again = () => {
         if(doc.querySelector("ngb-modal-window") && tries++ < 50) {
            setTimeout(again, 30);
         }
         else {
            // only when focus is still where the closing dialog left it; never steal a move of the user's
            const active = doc.activeElement;

            if(!active || active === doc.body || active.classList.contains("schedule-row-list__del")) {
               focus();
            }
         }
      };

      if(doc.querySelector("ngb-modal-window")) {
         setTimeout(again, 30);
      }
   }

   focusDelete(index: number): void {
      this.query<HTMLElement>(`.schedule-row-list__del[data-row="${index}"]`)?.focus();
   }

   /** Scrolls the selected row into view, only as far as needed. */
   scrollSelectedIntoView(): void {
      const row = this.query<HTMLElement>(`.schedule-row-list__row[data-row="${this.selectedIndex}"]`);
      row?.scrollIntoView?.({block: "nearest"});
   }

   private query<T extends Element>(selector: string): T | null {
      return this.host.nativeElement.querySelector<T>(selector);
   }
}
