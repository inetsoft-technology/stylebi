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
import { Component, Input, Output, EventEmitter, ViewChildren, ElementRef,
         AfterViewInit, QueryList } from "@angular/core";
import { NgbProgressbar } from "@ng-bootstrap/ng-bootstrap";
import { ExpandStringDirective } from "../../expand-string/expand-string.directive";
import { GuiTool } from "../../../common/util/gui-tool";

import { BlockMouseDirective } from "../../mouse-event/block-mouse.directive";

/**
 * Component that display a simple message or confirmation dialog.
 */
@Component({
    selector: "message-dialog",
    templateUrl: "message-dialog.component.html",
    styleUrls: ["message-dialog.component.scss"],
    imports: [BlockMouseDirective, ExpandStringDirective, NgbProgressbar]
})
export class MessageDialog implements AfterViewInit {
   @Input() title = "";
   @Input() message = "";
   @Input() options: DialogOption[] = [];
   @Input() showProgress = false;
   @Input() expandValues: string[] = [];
   /**
    * Modern look only: the first button removes something (Delete), so it is drawn as a danger
    * button and the safe button takes the initial focus.
    */
   @Input() destructive = false;
   @Output() onCommit = new EventEmitter<string>();
   @ViewChildren("btn") buttons: QueryList<ElementRef>;

   static lastMessage: string;
   static lastMessageTS: number = 0;

   ngAfterViewInit() {
      if(this.buttons && this.buttons.first) {
         // The default button takes focus so Enter answers the dialog. In the modern shell this is
         // not keyboard navigation: without focusVisible:false the browser treats it as keyboard
         // focus and the primary button opens in its filled focus look, which changes back to its
         // normal look at the first click elsewhere. A key press that moves focus still shows the
         // focus look. Browsers without the option ignore it and keep the old behaviour. A classic
         // organization (the Modern Visualization switch off) keeps the main branch's plain focus().
         const button = this.focusTarget().nativeElement;

         if(GuiTool.isVizShell()) {
            button.focus({ focusVisible: false } as FocusOptions);
         }
         else {
            button.focus();
         }
      }
   }

   clickButton(symbol: string) {
      this.onCommit.emit(symbol);
   }

   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   // A destructive confirm opens on its safe button (the last one, Cancel), so Enter cannot delete.
   private focusTarget(): ElementRef {
      return this.vizShell && this.destructive && this.buttons.length > 1 ?
         this.buttons.last : this.buttons.first;
   }

   // Modern look keyboard model, bound on the blockMouse element in the template (that element
   // stops keydown from reaching the host).
   onKeydown(event: KeyboardEvent): void {
      if(!this.vizShell) {
         return;
      }

      if(event.key === "Escape") {
         this.onEscape(event);
      }
      else if(event.key === "Tab") {
         this.keepFocusInDialog(event);
      }
   }

   // Escape answers a confirm dialog with its Cancel button. The dialogs are opened with a static
   // backdrop, which makes the modal ignore Escape. Only a dialog with an explicit "cancel" option
   // reacts: a message with one OK button, a Trap choice and a Yes/No question keep ignoring it
   // ("no" often means "discard", so it is never chosen for the user).
   private onEscape(event: Event): void {
      const cancel = this.options?.find(o => o.symbol === "cancel");

      if(cancel) {
         event.stopPropagation();
         this.clickButton(cancel.symbol);
      }
   }

   // Tab and Shift+Tab wrap between the dialog's own buttons instead of moving to the page behind
   // the modal.
   private keepFocusInDialog(event: KeyboardEvent): void {
      const buttons: HTMLElement[] = this.buttons?.map(b => b.nativeElement) ?? [];

      if(buttons.length === 0) {
         return;
      }

      const first = buttons[0];
      const last = buttons[buttons.length - 1];
      const active = document.activeElement;

      // only wrap at the ends; focus on anything else (a link in the message) moves as usual
      if(event.shiftKey && active === first) {
         event.preventDefault();
         last.focus();
      }
      else if(!event.shiftKey && active === last) {
         event.preventDefault();
         first.focus();
      }
   }

   errorSource(): string {
      let url: string = "assets/error.png";
      return url;
   }
}

export interface DialogOption {
   symbol: string;
   label: string;
}
