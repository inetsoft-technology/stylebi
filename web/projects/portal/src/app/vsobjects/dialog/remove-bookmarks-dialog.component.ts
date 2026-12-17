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
import { HttpClient, HttpParams } from "@angular/common/http";
import {
   Component, ElementRef, EventEmitter, HostListener, inject, Input, OnDestroy, OnInit, Output,
   ViewChild
} from "@angular/core";
import { Observable, of, Subject, Subscription } from "rxjs";
import { catchError, debounceTime, switchMap, tap } from "rxjs/operators";
import { Tool } from "../../../../../shared/util/tool";
import { GuiTool } from "../../common/util/gui-tool";
import { TimeInstant } from "../../common/data/time-instant";
import { DateTypeFormatter } from "../../../../../shared/util/date-type-formatter";
import { AnnotationFilterOption, RemoveAnnotationsCondition } from "../model/remove-annotations-condition";
import { FormGroup, UntypedFormControl, UntypedFormGroup, Validators, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { FormValidators } from "../../../../../shared/util/form-validators";
import { DatePickerComponent } from "../../widget/date-type-editor/date-picker.component";
import { FixedDropdownDirective } from "../../widget/fixed-dropdown/fixed-dropdown.directive";
import { ModalHeaderComponent } from "../../widget/modal-header/modal-header.component";

@Component({
    selector: "remove-bookmarks-dialog",
    templateUrl: "./remove-bookmarks-dialog.component.html",
    styleUrls: ["./remove-bookmarks-dialog.component.scss"],
    imports: [ModalHeaderComponent, FormsModule, ReactiveFormsModule, FixedDropdownDirective, DatePickerComponent]
})
export class RemoveBookmarksDialog implements OnInit, OnDestroy {
   /** The runtime viewsheet the count is asked of (modern look). */
   @Input() runtimeId: string;
   @Output() onCommit = new EventEmitter<RemoveAnnotationsCondition>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();
   @ViewChild("dropdownInput") dropdownInput: ElementRef;
   format = DateTypeFormatter.ISO_8601_DATE_FORMAT;
   dateTime: TimeInstant;
   condition: RemoveAnnotationsCondition;
   AnnotationFilterOption = AnnotationFilterOption;
   form: FormGroup;
   private filterDateSubscription: Subscription;

   // Bug #84351, modern look: how many bookmarks the filter would delete. Classic neither shows nor
   // asks for it (no request is made).
   vizShell: boolean = GuiTool.isVizShell();
   // 300ms after the option or the date changed, the count is asked again; an answer to an earlier
   // question is dropped (switchMap), so a stale answer never replaces a newer one
   static readonly COUNT_DELAY = 300;
   loading: boolean = false;
   result: { count: number, skippedInSchedule: number } = null;
   pickerOpen: boolean = false;
   menuOpen: boolean = false;
   private readonly http: HttpClient = inject(HttpClient, { optional: true });
   private readonly countRequests = new Subject<void>();
   private countSubscription: Subscription;

   constructor() {
      let date = DateTypeFormatter.currentTimeInstantInFormat(this.format);
      this.dateTime = DateTypeFormatter.toTimeInstant(date, this.format);

      this.condition = {
         filterOption: AnnotationFilterOption.OLDER_THAN,
         filterTime: date
      };

      this.form = new UntypedFormGroup({
         filterDate: new UntypedFormControl(this.condition.filterTime, [
            Validators.required,
            FormValidators.isDate(),
         ])
      });

      this.filterDateSubscription = this.form.controls["filterDate"].valueChanges.subscribe(value => {
         this.condition.filterTime = value;
         this.dateTime = DateTypeFormatter.toTimeInstant(value, this.format);
         this.askCount();
      });
   }

   ngOnInit(): void {
      if(this.vizShell && this.http) {
         this.countSubscription = this.countRequests.pipe(
            debounceTime(RemoveBookmarksDialog.COUNT_DELAY),
            switchMap(() => this.fetchCount())
         ).subscribe(result => {
            this.result = result;
            this.loading = false;
         });
         this.askCount();
      }
   }

   ngOnDestroy(): void {
      this.filterDateSubscription?.unsubscribe();
      this.countSubscription?.unsubscribe();
   }

   // Esc closes the date picker or the match list when one is open, and the dialog only on the next
   // Esc (the modal dismisses on Esc unless the key's default was prevented)
   @HostListener("keydown.escape", ["$event"])
   onEscape(event: KeyboardEvent): void {
      if(this.vizShell && (this.pickerOpen || this.menuOpen)) {
         event.preventDefault();
      }
   }

   private askCount(): void {
      if(!this.vizShell || !this.http) {
         return;
      }

      this.result = null;
      // an invalid date asks nothing; otherwise the count is loading until the answer arrives
      this.loading = this.form.valid;
      this.countRequests.next();
   }

   private fetchCount(): Observable<{ count: number, skippedInSchedule: number }> {
      if(this.form.invalid || !this.runtimeId) {
         this.loading = false;
         return of(null);
      }

      const params = new HttpParams()
         .set("filterOption", AnnotationFilterOption[this.condition.filterOption] as any)
         .set("filterTime", this.condition.filterTime);
      return this.http.get<{ count: number, skippedInSchedule: number }>(
         "../api/vs/bookmark/delete-count/" + Tool.byteEncode(this.runtimeId), { params })
         .pipe(catchError(() => of(null)));
   }

   /** The one line under the fields: the invalid date reason wins over the count. */
   get reasonText(): string {
      if(this.form.invalid) {
         return "_#(js:Enter a valid date.)";
      }

      if(this.loading || !this.result) {
         return "";
      }

      const count = this.result.count;
      const skipped = this.result.skippedInSchedule;
      const kept = skipped > 0 ? Tool.formatCatalogString(
         "_#(js:viewer.viewsheet.bookmark.keptInSchedule)", [skipped]) : "";

      if(count >= 1) {
         const text = Tool.formatCatalogString(count === 1 ?
            "_#(js:viewer.viewsheet.bookmark.deleteCountOne)" :
            "_#(js:viewer.viewsheet.bookmark.deleteCountMany)", [count]);
         return kept ? text + " " + kept : text;
      }

      return kept ? "_#(js:No bookmarks will be deleted.)" + " " + kept :
         "_#(js:No bookmarks match)";
   }

   /** Delete is off for an invalid date, while counting, and when nothing matches and nothing is kept. */
   get deleteDisabled(): boolean {
      return this.form.invalid || this.loading ||
         (!!this.result && this.result.count === 0 && this.result.skippedInSchedule === 0);
   }

   get dropdownWidth(): number {
      return this.dropdownInput && this.dropdownInput.nativeElement
         ? this.dropdownInput.nativeElement.offsetWidth : null;
   }

   get selectedFilterOptionLabel(): string {
      if(!this.condition) {
         return "";
      }

      return this.getFilterOptionLabel(this.condition.filterOption);
   }

   getFilterOptionLabel(option: AnnotationFilterOption): string {
      if(option == AnnotationFilterOption.OLDER_THAN) {
         return "_#(js:Older than)";
      }
      else {
         return "_#(js:Not accessed since)";
      }
   }

   isSelectedOption(option: AnnotationFilterOption) {
      return option == this.condition?.filterOption;
   }

   cancelChanges(): void {
      this.onCancel.emit("cancel");
   }

   commitChanges(): void {
      this.onCommit.emit(this.condition);
   }

   selectOption(option: AnnotationFilterOption) {
      this.condition.filterOption = option;
      this.askCount();
   }

   setFilterDate(value: string) {
      this.condition.filterTime = value;
      this.dateTime = DateTypeFormatter.toTimeInstant(value, this.format);
      this.form.get("filterDate").setValue(value);
   }
}
