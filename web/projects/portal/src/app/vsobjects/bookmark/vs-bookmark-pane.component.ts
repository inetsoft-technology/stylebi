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
import { Component, EventEmitter, Input, OnInit, Output, TemplateRef, ViewChild } from "@angular/core";
import { convertToKey } from "../../../../../em/src/app/settings/security/users/identity-id";
import { GuiTool } from "../../common/util/gui-tool";
import { VSBookmarkInfoModel, VSBookmarkType } from "../model/vs-bookmark-info-model";
import { FixedDropdownDirective } from "../../widget/fixed-dropdown/fixed-dropdown.directive";
import { NgbModal, NgbModalOptions } from "@ng-bootstrap/ng-bootstrap";
import { RemoveAnnotationsCondition } from "../model/remove-annotations-condition";
import { FormsModule } from "@angular/forms";
import { BlockMouseDirective } from "../../widget/mouse-event/block-mouse.directive";
import { EnterClickDirective } from "../../widget/directive/enter-click.directive";
import { DefaultFocusDirective } from "../../widget/directive/default-focus.directive";
import { NgClass, NgTemplateOutlet } from "@angular/common";

enum BookmarkFilter {
   ALL,
   SHARE_BY_OTHERS,
   OWNED_BY_ME
}

@Component({
    selector: "vs-bookmark-pane",
    templateUrl: "./vs-bookmark-pane.component.html",
    styleUrls: ["./vs-bookmark-pane.component.scss"],
    imports: [DefaultFocusDirective, EnterClickDirective, BlockMouseDirective, FormsModule, NgClass, NgTemplateOutlet, FixedDropdownDirective]
})
export class VsBookmarkPaneComponent implements OnInit {
   @Input() preview: boolean;
   @Input() vsBookmarkList: VSBookmarkInfoModel[] = [];
   @Input() securityEnabled: boolean;
   @Input() addBookmarkDisabled;
   @Input() saveCurrentBookmarkDisabled;
   @Input() setDefaultBookmarkDisabled;
   @Input() principal: string;
   @Input() isDefaultOrgAsset: boolean;
   @Output() onSetDefaultBookmark: EventEmitter<VSBookmarkInfoModel> = new EventEmitter<VSBookmarkInfoModel>();
   @Output() onEditBookmark: EventEmitter<VSBookmarkInfoModel> = new EventEmitter<VSBookmarkInfoModel>();
   @Output() onDeleteBookmark: EventEmitter<VSBookmarkInfoModel> = new EventEmitter<VSBookmarkInfoModel>();
   @Output() onDeleteBookmarks = new EventEmitter<any>();
   @Output() onGoToBookmark: EventEmitter<VSBookmarkInfoModel> = new EventEmitter<VSBookmarkInfoModel>();
   @Output() onAddBookmark: EventEmitter<any> = new EventEmitter<any>();
   @Output() onSaveBookmark: EventEmitter<any> = new EventEmitter<any>();
   @ViewChild(FixedDropdownDirective) dropdown: FixedDropdownDirective;
   mobileDevice: boolean = GuiTool.isMobileDevice();
   // Bug #84351: the modern look has its own markup (list rows with a name button and actions);
   // Classic keeps today's. The pane is created on every open, so this is read once.
   vizShell: boolean = GuiTool.isVizShell();
   searchString: string;
   filterByValue: BookmarkFilter = BookmarkFilter.ALL;
   BookmarkFilter = BookmarkFilter;

   constructor(private modalService: NgbModal,) {
   }

   ngOnInit(): void {
   }

   isSetDefaultBookmarkVisible(bookmark: VSBookmarkInfoModel): boolean {
      return !bookmark.defaultBookmark && !this.isDefaultOrgAsset;
   }

   isEditBookmarkDisabled(bookmark: VSBookmarkInfoModel): boolean {
      return this.addBookmarkDisabled || convertToKey(bookmark.owner) !== this.principal;
   }

   /**
    * The reason Edit and Remove are dimmed, only when it is true: the bookmark belongs to someone
    * else (they are also dimmed while bookmarks can not be changed at all, for an own bookmark).
    */
   ownerOnlyReason(bookmark: VSBookmarkInfoModel): string | null {
      return convertToKey(bookmark.owner) !== this.principal ?
         "_#(js:Only the owner can change this bookmark.)" : null;
   }

   /**
    * The owner suffix of the label, "(Owner)", or null. The server builds the label as the name
    * plus "(owner)" for another user's bookmark, so the suffix is what follows the stored name; a
    * name that itself ends with ")" is not mistaken for it.
    */
   ownerSuffix(bookmark: VSBookmarkInfoModel): string | null {
      const label = bookmark.label;
      const name = bookmark.name;

      if(!label || !name || label.length <= name.length || !label.startsWith(name)) {
         return null;
      }

      const rest = label.substring(name.length);
      return rest.length > 2 && rest.startsWith("(") && rest.endsWith(")") ? rest : null;
   }

   /** The label without the owner suffix. */
   labelBase(bookmark: VSBookmarkInfoModel): string {
      const suffix = this.ownerSuffix(bookmark);
      const label = bookmark.label ?? "";
      return suffix ? label.substring(0, label.length - suffix.length) : label;
   }

   /** The Shared tag: a bookmark that is not private, except (Home), which is shared by nature. */
   isSharedTagVisible(bookmark: VSBookmarkInfoModel): boolean {
      return !this.isBookmarkHome(bookmark.name) && bookmark.type != null &&
         bookmark.type !== VSBookmarkType.PRIVATE;
   }

   /** True when a search or filter hides every row. */
   get noBookmarksMatch(): boolean {
      return !!this.vsBookmarkList && this.vsBookmarkList.length > 0 &&
         !this.vsBookmarkList.some(bookmark => this.bookmarkVisible(bookmark));
   }

   get filterActive(): boolean {
      return this.filterByValue !== BookmarkFilter.ALL;
   }

   isEditBookmarkVisible(bookmark: VSBookmarkInfoModel): boolean {
      return !this.isBookmarkHome(bookmark.name);
   }

   isBookmarkHome(name: string): boolean {
      return name == VSBookmarkInfoModel.HOME;
   }

   setDefaultBookmark(bookmark: VSBookmarkInfoModel): void {
      this.onSetDefaultBookmark.emit(bookmark);
   }

   editBookmark(bookmark: VSBookmarkInfoModel): void {
      this.onEditBookmark.emit(bookmark);
   }

   deleteBookmark(bookmark: VSBookmarkInfoModel): void {
      this.onDeleteBookmark.emit(bookmark);
   }

   addBookmark(): void {
      this.onAddBookmark.emit();
   }

   saveBookmark(): void {
      this.onSaveBookmark.emit();
   }

   gotoBookmark(bookmark: VSBookmarkInfoModel) {
      this.onGoToBookmark.emit(bookmark);
   }

   bookmarkVisible(bookmark: VSBookmarkInfoModel): boolean {
      if(this.filterByValue == BookmarkFilter.OWNED_BY_ME && convertToKey(bookmark.owner) != this.principal &&
         !this.isBookmarkHome(bookmark?.name))
      {
         return false;
      }

      if(this.filterByValue == BookmarkFilter.SHARE_BY_OTHERS && convertToKey(bookmark.owner) == this.principal &&
         !this.isBookmarkHome(bookmark?.name))
      {
         return false;
      }

      if(!!!this.searchString || !!!this.searchString.trim()) {
         return true;
      }

      return bookmark.label?.toLowerCase().includes(this.searchString.trim().toLowerCase());
   }

   deleteBookmarks(): void {
      if(!this.principal || this.addBookmarkDisabled) {
         return;
      }

      this.onDeleteBookmarks.emit();
   }

   resetSearchMode() {
      this.searchString = null;
   }

   closeFilterDropDown() {
      if(this.dropdown) {
         this.dropdown.close();
      }
   }
}
