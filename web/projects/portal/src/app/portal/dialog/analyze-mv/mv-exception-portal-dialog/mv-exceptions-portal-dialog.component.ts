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
   Component,
   ElementRef,
   EventEmitter,
   OnDestroy,
   Output,
   ViewChild
} from "@angular/core";
import { GuiTool } from "../../../../common/util/gui-tool";
import { MVExceptionModel } from "../../../../../../../shared/util/model/mv/mv-exception-model";
import { DialogButtonsDirective } from "../../../../widget/standard-dialog/dialog-buttons.directive";

import { ScrollableFlexTableDirective } from "../../../../widget/scrollable-table/scrollable-flex-table.directive";
import { DialogContentDirective } from "../../../../widget/standard-dialog/dialog-content.directive";
import { StandardDialogComponent } from "../../../../widget/standard-dialog/standard-dialog.component";

@Component({
    selector: "mv-exceptions-portal-dialog",
    templateUrl: "./mv-exceptions-portal-dialog.component.html",
    styleUrls: ["./mv-exceptions-portal-dialog.component.scss"],
    imports: [StandardDialogComponent, DialogContentDirective, ScrollableFlexTableDirective, DialogButtonsDirective]
})
export class MVExceptionsPortalDialogComponent implements AfterViewInit, OnDestroy {
   @Output() onCommit: EventEmitter<string> = new EventEmitter<string>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();
   @ViewChild(StandardDialogComponent, {read: ElementRef}) dialogElement: ElementRef<HTMLElement>;
   exceptions: MVExceptionModel[];
   submitOnEnter = () => true;
   private escapeListener = (event: KeyboardEvent) => this.onEscapeCapture(event);

   // Modern look (Modern visualization on).
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   ngAfterViewInit(): void {
      // Escape cancels (the body's enter-submit directive would swallow it), capture phase
      this.dialogElement?.nativeElement.addEventListener("keydown", this.escapeListener, true);

      if(this.vizShell) {
         // initial focus is Proceed
         setTimeout(() => this.dialogElement?.nativeElement
            .querySelector<HTMLElement>(".mv-proceed-btn")?.focus({ focusVisible: false } as FocusOptions));
      }
   }

   ngOnDestroy(): void {
      this.dialogElement?.nativeElement.removeEventListener("keydown", this.escapeListener, true);
   }

   private onEscapeCapture(event: KeyboardEvent): void {
      if(this.vizShell && event.key === "Escape") {
         event.preventDefault();
         event.stopPropagation();
         this.closeDialog();
      }
   }

   okClicked(): void {
      this.onCommit.emit("ok");
   }

   closeDialog(): void {
      this.onCancel.emit("cancel");
   }
}
