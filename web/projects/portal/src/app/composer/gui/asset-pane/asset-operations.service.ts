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
import { Injectable } from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { AssetEntry, createAssetEntry } from "../../../../../../shared/data/asset-entry";
import { dashboardInfoKey } from "../../data/datasource-editor-request";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { FormValidators } from "../../../../../../shared/util/form-validators";
import { ComponentTool } from "../../../common/util/component-tool";
import { MessageCommand } from "../../../common/viewsheet-client/message-command";
import { InputNameDialog } from "../../../widget/dialog/input-name-dialog/input-name-dialog.component";
import { ModelService } from "../../../widget/services/model.service";
import { DatasourceEditorService } from "../../services/datasource-editor.service";
import { ComposerTabModel } from "../composer-tab-model";
import { AddFolderEvent } from "./add-folder-event";
import { ChangeAssetEvent } from "./change-asset-event";
import { RemoveAssetEvent } from "./remove-asset-event";
import { RenameAssetEvent } from "./rename-asset-event";

export const ADD_FOLDER_URI = "../api/composer/asset-tree/add-folder";
export const REMOVE_ASSET_URI = "../api/composer/asset-tree/remove-asset";
export const RENAME_ASSET_URI = "../api/composer/asset-tree/rename-asset";
export const CHANGE_ASSET_URI = "../api/composer/asset-tree/change-asset";

const ASSET_ENTRY_BANNED_CHARS_MESSAGE = "_#(js:composer.sheet.checkSpeChar)";
const START_WITH_CHART_DIGIT_MESSAGE = "_#(js:asset.tree.checkStart)";
const INVALID_JS_FUNCTION_NAME_MESSAGE = "_#(js:common.sree.internal.invalidCharInName)";

/**
 * Who calls the service: the tree pane or a root page. The tree answers "is this asset open"
 * from its own tree lookups; a page does not give `isOpened` and `openedTabs` and gets the
 * path-prefix test on folder boundaries.
 */
export interface AssetOperationsContext {
   /** The tabs that are open now. */
   openTabs(): ComposerTabModel[];
   /** Close a tab (the pane's tab-close output, or the page's). */
   closeTab(tab: ComposerTabModel): void;
   /** A refusal or a server message. Default: the Error box. */
   message?(text: string): void;
   /** The tree's own answer; absent for a page. */
   isOpened?(entry: AssetEntry): boolean;
   /** The tree's own answer; absent for a page. */
   openedTabs?(entry: AssetEntry): ComposerTabModel[];
}

export interface RenameHooks {
   /** The rename is about to be sent. */
   start?: () => void;
   /** Any answer arrived, before it is looked at. */
   answered?: () => void;
   /** The server refused, or the confirmation was cancelled. */
   failed?: () => void;
   /** The server accepted. */
   done?: () => void;
}

/** The asset type is a dashboard (viewsheet) kind. */
function isViewsheetKind(type: AssetType): boolean {
   return type === AssetType.VIEWSHEET || type === AssetType.VIEWSHEET_SNAPSHOT ||
      type === AssetType.VIEWSHEET_BOOKMARK || type === AssetType.REPOSITORY_FOLDER;
}

/** An asset path is inside a folder path (or equal), compared on "/" boundaries. */
export function pathInside(path: string, folder: string): boolean {
   if(!path || !folder) {
      return false;
   }

   return path === folder || path.startsWith(folder + "/");
}

/**
 * Rename, delete, move and the server confirmation of Composer assets (the composer asset
 * events), shared by the Assets tree pane and the root pages.
 */
@Injectable({ providedIn: "root" })
export class AssetOperationsService {
   constructor(private modelService: ModelService, private modalService: NgbModal,
               private editors: DatasourceEditorService)
   {
   }

   showMessage(message: string): void {
      ComponentTool.showMessageDialog(this.modalService, "_#(js:Error)", message,
                                      {"ok": "_#(js:OK)"}, {backdrop: false });
   }

   confirm(message: string, onOk: Function, onCancel: Function = null): void {
      ComponentTool.showMessageDialog(this.modalService, "_#(js:Confirm)", message,
         {"ok": "_#(js:OK)", "cancel": "_#(js:Cancel)"}, {backdrop: false})
         .then((buttonClicked: string) => {
            if(buttonClicked === "ok") {
               onOk();
            }
            else if(buttonClicked === "cancel" && onCancel) {
               onCancel();
            }
         }, () => {
            if(onCancel != null) {
               onCancel();
            }
         });
   }

   private message(ctx: AssetOperationsContext, text: string): void {
      if(ctx.message) {
         ctx.message(text);
      }
      else {
         this.showMessage(text);
      }
   }

   // ---- open assets --------------------------------------------------------------------

   /** The tabs of assets that are the entry or inside it. */
   containsOpenedLibraryAssets(entry: AssetEntry, ctx: AssetOperationsContext): ComposerTabModel[] {
      if(ctx.openedTabs) {
         return ctx.openedTabs(entry);
      }

      return (ctx.openTabs() || []).filter(tab => this.tabInside(tab, entry));
   }

   isAssetOpened(entry: AssetEntry, ctx: AssetOperationsContext): boolean {
      if(ctx.isOpened) {
         return ctx.isOpened(entry);
      }

      return (ctx.openTabs() || []).some(tab => this.tabInside(tab, entry));
   }

   /**
    * The tab's asset is the entry, or is inside the entry when that is a folder. The path test is
    * on "/" boundaries (Examples2 is not inside Examples) and within the same scope.
    */
   private tabInside(tab: ComposerTabModel, entry: AssetEntry): boolean {
      const id = tab.asset?.id;

      if(!id) {
         return false;
      }

      if(id === entry.identifier) {
         return true;
      }

      const open = createAssetEntry(id);

      if(!open) {
         return false;
      }

      if(entry.type === AssetType.SCRIPT) {
         // scripts are one flat list: the folder in the id differs between the tree and the
         // listing ("Script Function/x", "Scripts/x"), the name does not
         const name = (path: string) => path.substring(path.lastIndexOf("/") + 1);
         return open.scope === entry.scope && open.type === entry.type &&
            name(open.path) === name(entry.path);
      }

      if(!entry.folder && entry.type !== AssetType.FOLDER) {
         return open.scope === entry.scope && open.type === entry.type && open.path === entry.path;
      }

      // a worksheet folder and a dashboard folder share the scope and the names ("Examples"): a
      // folder action reaches the open sheets of its own kind only
      if(isViewsheetKind(open.type) !== (entry.type === AssetType.REPOSITORY_FOLDER) &&
         (entry.type === AssetType.REPOSITORY_FOLDER || entry.type === AssetType.FOLDER))
      {
         return false;
      }

      return open.scope === entry.scope && pathInside(open.path, entry.path);
   }

   // ---- delete -------------------------------------------------------------------------

   /**
    * Send a remove request. `settled` runs once the answer is final: true when the asset was
    * deleted (no message body), false when the server refused or the user cancelled a CONFIRM.
    */
   dispatchRemoveAssetEvent(entry: AssetEntry, confirmed: boolean = false,
                            ctx: AssetOperationsContext = null,
                            settled?: (deleted: boolean) => void): void
   {
      const event = new RemoveAssetEvent(entry, confirmed);

      this.modelService.sendModel<MessageCommand>(REMOVE_ASSET_URI, event)
         .subscribe((res) => {
            if(!!res.body) {
               const messageCommand = res.body;

               if(messageCommand.type !== "CONFIRM") {
                  this.message(ctx ?? <any> {}, messageCommand.message);
                  settled?.(false);
               }
               else if(!confirmed) {
                  this.confirm(messageCommand.message, () => {
                     this.dispatchRemoveAssetEvent(entry, true, ctx, settled);
                  }, () => settled?.(false));
               }
               else {
                  settled?.(false);
               }
            }
            else {
               settled?.(true);
            }
         });
   }

   /**
    * Ask "Delete the selected asset(s)?" (or the folder text), then close the tabs of the deleted
    * items and ask the server. `after` runs once, when every request has its final answer, with
    * true when at least one asset was deleted (nothing changed when it is false).
    */
   deleteAssets(entries: AssetEntry[], ctx: AssetOperationsContext,
                after?: (deleted: boolean) => void): void
   {
      let hasFolder = false;

      for(const entry of entries) {
         // if(this.isAssetOpened(entry)) {
         //    this.showMessage("_#(js:common.tree.deleteForbidden)");
         //    return;
         // }

         if(entry.folder) {
            hasFolder = true;
         }
      }

      const message = hasFolder ? "_#(js:common.tree.removeFolder)" :
         "_#(js:common.tree.deleteSelected)";

      this.confirm(message, () => {
         let pending = entries.length;
         let any = false;
         const settled = (deleted: boolean) => {
            any = any || deleted;

            if(--pending === 0) {
               after?.(any);
            }
         };

         entries.forEach((entry) => {
            const openedtabs = this.containsOpenedLibraryAssets(entry, ctx);

            if(openedtabs) {
               openedtabs.forEach(tab => ctx.closeTab(tab));
            }

            if(entry.type === AssetType.WORKSHEET) {
               this.editors.closeInfoFor(entry.path);
            }

            if(entry.type === AssetType.VIEWSHEET) {
               this.editors.closeInfoFor(dashboardInfoKey(entry.scope, entry.path));
            }

            this.dispatchRemoveAssetEvent(entry, false, ctx, settled);
         });
      });
   }

   // ---- rename -------------------------------------------------------------------------

   showRenameAssetDialog(currentName: string, onName: (name: string) => void,
                         script: boolean = false): void {
      const dialog = ComponentTool.showDialog(this.modalService, InputNameDialog,
         (name: string) => {
            if(currentName == name) {
               return;
            }

            onName(name);
         }, {backdrop: "static"});

      dialog.title = "_#(js:Rename Asset)";
      dialog.label = "_#(js:Asset Name)";
      dialog.value = currentName;
      dialog.helpLinkKey = "RenameAsset";
      if(script) {
         dialog.validators = [
            FormValidators.required,
            FormValidators.invalidJSFunctionName
         ];
         dialog.validatorMessages = [
            {validatorName: "required", message: "_#(js:asset.tree.nameValid)"},
            {validatorName: "invalidJSFunctionName", message: INVALID_JS_FUNCTION_NAME_MESSAGE}
         ];
      }
      else {
         dialog.validators = [
            FormValidators.required,
            FormValidators.assetEntryBannedCharacters,
            FormValidators.assetNameStartWithCharDigit
         ];
         dialog.validatorMessages = [
            {validatorName: "required", message: "_#(js:asset.tree.nameValid)"},
            {validatorName: "assetEntryBannedCharacters", message: ASSET_ENTRY_BANNED_CHARS_MESSAGE},
            {validatorName: "assetNameStartWithCharDigit", message: START_WITH_CHART_DIGIT_MESSAGE}
         ];
      }

   }

   /**
    * A script tab that was opened by Save As carries an id without the "Script Function" folder;
    * before a rename its id gets the folder, so the open-asset test finds it. (The tree pane
    * always did this before any rename; a page calls it before it renames a script.)
    */
   rewriteScriptTabIds(ctx: AssetOperationsContext): void {
      for(const tab of ctx.openTabs() || []) {
         const index = tab.type == "script" ? tab.asset.id.indexOf("^" + tab.asset.label + "^") : -1;

         // an id that names the script with no folder; one with the folder (Script Function/x,
         // Scripts/x) is left alone
         if(index >= 0) {
            tab.asset.id = tab.asset.id.slice(0, index + 1) + "Script Function/" +
               tab.asset.id.slice(index + 1);
         }
      }
   }

   /** The refusal text for an open asset; null when the asset is not open. */
   renameRefusal(entry: AssetEntry, ctx: AssetOperationsContext): string {
      if(!this.isAssetOpened(entry, ctx)) {
         return null;
      }

      return entry.type == "SCRIPT" ? "_#(js:repository.tree.renameForbidden)" :
         "_#(js:common.tree.renameForbidden)";
   }

   /**
    * Rename: refused (the message, nothing sent) when the asset or something inside it is open;
    * otherwise `start` runs and the rename request is sent.
    *
    * @return true when the request was sent.
    */
   renameAsset(entry: AssetEntry, name: string, ctx: AssetOperationsContext,
               hooks: RenameHooks = {}): boolean
   {
      const refusal = this.renameRefusal(entry, ctx);

      if(refusal) {
         this.message(ctx, refusal);
         return false;
      }

      hooks.start?.();
      this.dispatchRenameAssetEvent(entry, name, ctx, hooks);
      return true;
   }

   dispatchRenameAssetEvent(entry: AssetEntry, name: string, ctx: AssetOperationsContext,
                            hooks: RenameHooks = {},
                            confirmed: boolean = false): void
   {
      const event = new RenameAssetEvent(entry, name, confirmed);
      this.modelService.sendModel<MessageCommand>(RENAME_ASSET_URI, event)
         .subscribe((res) => {
            hooks.answered?.();

            if(!!res.body) {
               const messageCommand = res.body;

               if(messageCommand.type !== "CONFIRM") {
                  this.message(ctx, messageCommand.message);
                  hooks.failed?.();
               }
               else if(!confirmed) {
                  this.confirm(messageCommand.message,
                     () => this.dispatchRenameAssetEvent(entry, name, ctx, hooks, true),
                     () => hooks.failed?.());
               }
            }
            else {
               if(entry.type === AssetType.WORKSHEET) {
                  this.editors.closeInfoFor(entry.path);
               }

               if(entry.type === AssetType.VIEWSHEET) {
                  this.editors.closeInfoFor(dashboardInfoKey(entry.scope, entry.path));
               }

               hooks.done?.();
            }
         });
   }

   // ---- move ---------------------------------------------------------------------------

   /**
    * Move assets into a parent folder. A table style that is open is refused with a warning
    * (`onBlocked`). `answered` runs after a plain answer (no confirmation pending).
    */
   dispatchChangeAssetEvent(parent: AssetEntry, entries: AssetEntry[], ctx: AssetOperationsContext,
                            hooks: { blocked?: () => void, answered?: () => void,
                                     cancelled?: () => void } = {},
                            confirmed: boolean = false): void
   {
      const event = new ChangeAssetEvent(parent, entries, confirmed);

      for(const entry of entries) {
         if(entry.type === "TABLE_STYLE" && this.isAssetOpened(entry, ctx)) {
            ComponentTool.showConfirmDialog(this.modalService,
               "_#(js:Warning)", "_#(js:common.tree.changeFolderForbidden)",
               {"ok": "_#(js:OK)"}).then(() => false);
            hooks.blocked?.();
            return;
         }
      }

      this.modelService.sendModel<MessageCommand>(CHANGE_ASSET_URI, event)
         .subscribe((res) => {
            if(!!res.body) {
               const messageCommand = res.body;

               if(messageCommand.type !== "CONFIRM") {
                  this.message(ctx, messageCommand.message);
                  hooks.cancelled?.();
               }
               else if(!confirmed) {
                  this.confirm(messageCommand.message, () => {
                     this.dispatchChangeAssetEvent(parent, entries, ctx, hooks, true);
                  }, () => hooks.cancelled?.());
               }
            }
            else {
               hooks.cancelled?.();
            }

            hooks.answered?.();
         });
   }

   // ---- folders ------------------------------------------------------------------------

   /** The name dialog of New Folder; `onName` gets the name. */
   showNewFolderDialog(onName: (name: string) => void,
                       helpLinkKey: string = "CreateNewAssetFolder"): void
   {
      const dialog = ComponentTool.showDialog(this.modalService, InputNameDialog, onName,
         { backdrop: "static" });

      dialog.title = "_#(js:Create New Folder)";
      dialog.label = "_#(js:Folder Name)";
      dialog.helpLinkKey = helpLinkKey;
      dialog.validators = [
         FormValidators.required,
         FormValidators.assetEntryBannedCharacters,
         FormValidators.assetNameStartWithCharDigit
      ];
      dialog.validatorMessages = [
         { validatorName: "required", message: "_#(js:folder.required)" },
         { validatorName: "assetEntryBannedCharacters", message: ASSET_ENTRY_BANNED_CHARS_MESSAGE },
         { validatorName: "assetNameStartWithCharDigit", message: START_WITH_CHART_DIGIT_MESSAGE }
      ];
   }

   /** New Folder: the tree's add-folder call. */
   sendAddFolderEvent(parent: AssetEntry, name: string, ctx: AssetOperationsContext = null,
                      done?: () => void): void
   {
      const event = new AddFolderEvent();
      event.setName(name);
      event.setParent(parent);
      this.modelService.sendModel<MessageCommand>(ADD_FOLDER_URI, event)
         .subscribe((res) => {
            if(!!res.body) {
               this.message(ctx ?? <any> {}, res.body.message);
            }

            done?.();
         });
   }
}
