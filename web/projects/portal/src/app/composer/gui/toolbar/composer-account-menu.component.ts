/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
import { Component, Input } from "@angular/core";
import {
   NgbDropdown, NgbDropdownItem, NgbDropdownMenu, NgbDropdownToggle, NgbModal
} from "@ng-bootstrap/ng-bootstrap";
import { LogoutService } from "../../../../../../shared/util/logout.service";
import { ComponentTool } from "../../../common/util/component-tool";
import { PreferencesDialog } from "../../../portal/dialog/preferences-dialog.component";
import { PortalModel } from "../../../portal/portal-model";

/**
 * The signed-in user's menu at the right of Composer's toolbar, with the Portal's items and
 * show/hide settings.
 */
@Component({
   selector: "composer-account-menu",
   templateUrl: "composer-account-menu.component.html",
   styleUrls: ["composer-account-menu.component.scss"],
   imports: [NgbDropdown, NgbDropdownToggle, NgbDropdownMenu, NgbDropdownItem]
})
export class ComposerAccountMenu {
   @Input() model: PortalModel;

   constructor(private modalService: NgbModal, private logoutService: LogoutService) {
   }

   get guest(): boolean {
      return !this.model.currentUser || this.model.currentUser.anonymous;
   }

   get userName(): string {
      return this.guest ? "_#(js:Guest)" :
         this.model.currentUser.alias || this.model.currentUser.name?.name;
   }

   get logoutShown(): boolean {
      return this.model.logoutVisible && !!this.model.currentUser;
   }

   showPreferences(): void {
      ComponentTool.showDialog(this.modalService, PreferencesDialog, () => {},
         { size: "lg", backdrop: "static" });
   }

   // unsaved sheets are asked about by the composer's beforeunload handler
   logOut(): void {
      this.logoutService.setLogoutUrl(this.model.logoutUrl);
      this.logoutService.logout();
   }
}
