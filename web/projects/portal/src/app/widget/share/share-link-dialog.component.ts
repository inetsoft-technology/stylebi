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
import { Component, EventEmitter, Input, OnDestroy, OnInit, Output, ViewChild } from "@angular/core";
import { ShareService } from "./share.service";
import { NotificationsComponent } from "../notifications/notifications.component";

import { ClipboardModule } from "ngx-clipboard";
import { FormsModule } from "@angular/forms";
import { EnterSubmitDirective } from "../directive/enter-submit.directive";
import { ModalHeaderComponent } from "../modal-header/modal-header.component";
import { GuiTool } from "../../common/util/gui-tool";

@Component({
    selector: "share-link-dialog",
    templateUrl: "share-link-dialog.component.html",
    styleUrls: ["share-link-dialog.component.scss"],
    imports: [ModalHeaderComponent, EnterSubmitDirective, FormsModule, ClipboardModule, NotificationsComponent]
})
export class ShareLinkDialog implements OnInit, OnDestroy {
   @Input() viewsheetId: string;
   @Input() archive: boolean = false;
   @Input() archiveParameters: string;
   @Output() onCommit = new EventEmitter<void>();
   @Output() onCancel = new EventEmitter<void>();
   @ViewChild("notifications") notifications: NotificationsComponent;
   link: string;
   iframe: string;
   copied: boolean = false;
   // Modern look: which Copy button is in the "Copied" state, and the text announced for it.
   copiedKey: "link" | "embed" | null = null;
   copiedText: string = "_#(js:Copied)";
   private copiedTimer: any = null;

   constructor(private shareService: ShareService) {
   }

   ngOnInit(): void {
      if(this.viewsheetId) {
         this.shareService.getViewsheetLinkAsync(this.viewsheetId).subscribe((link) => {
            this.link = link;
            this.iframe = `<iframe src="${this.link}"></iframe>`;
         });
      }
      else {
         this.iframe = `<iframe src="${this.link}"></iframe>`;
      }
   }

   ngOnDestroy(): void {
      clearTimeout(this.copiedTimer);
   }

   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   // The newest click wins: only the clicked button shows Copied and the 2 s timer restarts.
   markCopied(key: "link" | "embed"): void {
      clearTimeout(this.copiedTimer);
      this.copiedKey = key;
      this.copiedTimer = setTimeout(() => {
         this.copiedKey = null;
         this.copiedTimer = null;
      }, 2000);
   }

   enter() {
      return () => this.ok();
   }

   showNotification() {
      this.notifications.success("_#(js:em.settings.share.linkCopied)");
   }

   ok(): void {
      this.onCommit.emit();
   }

   cancel(): void {
      this.onCancel.emit();
   }
}
