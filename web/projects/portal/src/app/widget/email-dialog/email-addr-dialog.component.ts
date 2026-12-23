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
   AfterViewInit,
   ChangeDetectorRef,
   Component,
   EventEmitter,
   Input,
   OnChanges,
   Output,
   SimpleChanges,
   ViewChild,
} from "@angular/core";
import { UntypedFormGroup, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { NgbNav, NgbNavItem, NgbNavLink, NgbNavLinkBase, NgbNavContent, NgbNavOutlet, NgbNavChangeEvent } from "@ng-bootstrap/ng-bootstrap";
import { EmailAddrDialogModel } from "./email-addr-dialog-model";
import { EmbeddedEmailPane } from "./embedded-email-pane.component";
import { QueryEmailPane } from "./query-email-pane.component";
import { EnterSubmitDirective } from "../directive/enter-submit.directive";
import { GuiTool } from "../../common/util/gui-tool";

import { ModalHeaderComponent } from "../modal-header/modal-header.component";

export interface EmailDialogData {
   emails?: string;
   type?: string;
}

@Component({
    selector: "email-addr-dialog",
    templateUrl: "email-addr-dialog.component.html",
    imports: [ModalHeaderComponent, EnterSubmitDirective, FormsModule, ReactiveFormsModule, EmbeddedEmailPane, NgbNav, NgbNavItem, NgbNavLink, NgbNavLinkBase, NgbNavContent, QueryEmailPane, NgbNavOutlet]
})
export class EmailAddrDialog implements OnChanges, AfterViewInit {
   @Input() embeddedOnly: boolean = true;
   @Input() model: EmailAddrDialogModel;
   @Input() addresses: string = "";
   @Output() onCommit: EventEmitter<EmailDialogData> = new EventEmitter<EmailDialogData>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();
   @ViewChild("embeddedEmailPane") emailPane: EmbeddedEmailPane;
   @ViewChild("nav") tabs: NgbNav;
   queryType: string = null;
   queryAddress: string = null;
   embeddedAddress: string = null;
   selectedTabIndex: number = 0;
   form: UntypedFormGroup;
   formValid = () => !!this.form && this.form.valid;

   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   /** The modern look's footer line: why OK is disabled, or null while it is enabled. */
   get footerReason(): string | null {
      if(this.formValid()) {
         return null;
      }

      const errors = this.form?.get("emailForm.otherEmail")?.errors;

      if(errors && errors["email"]) {
         return "_#(js:viewer.mailto.invalidToEmail)";
      }

      if(errors && errors["duplicateTokens"]) {
         return "_#(js:viewer.schedule.action.email.duplicateEmail)";
      }

      // any other invalid state: a neutral, always true reason
      return "_#(js:schedule.page.fixFields)";
   }

   /**
    * Enter submits only from the dialog itself or from the Others box. Enter on a user or group
    * row, in a Search box, in the tree or in the Query tab belongs to that control (it selects,
    * searches or expands) and must not close the dialog.
    */
   canEnterSubmit = (): boolean => {
      if(!this.formValid()) {
         return false;
      }

      const active = document.activeElement as HTMLElement;

      return !active || active.classList.contains("modal-body") ||
         active.matches("input[formcontrolname='otherEmail']");
   };

   constructor(private changeDetectorRef: ChangeDetectorRef) {
      this.form = new UntypedFormGroup({
         emailForm: new UntypedFormGroup({}),
      });
   }

   ngOnChanges(changes: SimpleChanges): void {
      if(changes["addresses"]) {
         const items: string[] = this.addresses == null ? [] : this.addresses.split(",");
         let queryTab = items.length > 0 && items[0].startsWith("query: ");
         this.selectedTabIndex = !queryTab ? 0 : 1;

         if(queryTab) {
            this.queryAddress = this.addresses;
         }
         else {
            this.embeddedAddress = this.addresses;
         }
      }
   }

   ngAfterViewInit() {
      if(this.addresses) {
         if(this.selectedTabIndex == 1) {
            this.queryAddress = this.addresses;
            this.setTab(false);
         }
         else {
            this.embeddedAddress = this.addresses;
            this.setTab(true);
         }
      }

      this.changeDetectorRef.detectChanges();
   }

   private setTab(embedded: boolean): void {
      if(this.tabs) {
         const tab: string = embedded ? "embedded-email-tab" : "query-email-tab";
         this.tabs.select(tab);
      }
   }

   close(): void {
      this.onCancel.emit("cancel");
   }

   ok(): void {
      // the Others box commits on a debounce; take its current text before reading addresses
      this.emailPane?.flushOtherEmail();

      // query not changed, don't submit with an empty queryType
      if(this.queryType == null && this.addresses.startsWith("query:")) {
         this.close();
      }
      else {
         this.onCommit.emit(<EmailDialogData>{emails: this.addresses, type: this.queryType});
      }
   }

   reset(): void {
      if(this.emailPane) {
         this.emailPane.reset();
      }
   }

   changeTab(event: NgbNavChangeEvent<string>): void {
      this.selectedTabIndex = event && event.nextId == "embedded-email-tab" ? 0 : 1;
   }

   updateEmbeddedAddressString(addresses: string): void {
      if(this.selectedTabIndex == 1) {
         return;
      }

      this.addresses = this.embeddedAddress = addresses;
   }

   changeAddressString(result: EmailDialogData): void {
      this.addresses = result.emails;
      this.queryType = result.type;
   }
}
