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
import { convertToParamMap, NavigationExtras, ParamMap } from "@angular/router";
import { BehaviorSubject, Observable } from "rxjs";
import { DatasourceEditorHost } from "../../../portal/data/data-datasource-browser/datasource-editor-host";
import { DatasourceEditorAsset } from "../../data/datasource-editor-asset";
import {
   describeDatasourceEditor, DatasourceEditorRequest, parseDatasourceEditorNavigation
} from "../../data/datasource-editor-request";
import { DatasourceEditorService } from "../../services/datasource-editor.service";

/** The part of an editor component the host talks to. */
export interface HostedDatasourceEditor {
   isModified?: boolean;
   canDeactivate?(): Observable<boolean> | Promise<boolean> | boolean;
}

/**
 * The host of an editor in a Composer workspace tab. The inputs come from the tab's request, and
 * leaving the page closes the tab or opens the tab of another page, so nothing reads or changes the
 * browser address. A page that moves to another editor page leaves its own tab open and
 * opens or focuses the tab of the other page.
 */
export class ComposerDatasourceEditorHost extends DatasourceEditorHost {
   private readonly params: BehaviorSubject<ParamMap>;
   private readonly queryParams: BehaviorSubject<ParamMap>;
   editor: HostedDatasourceEditor = null;
   /** Set by the tab to pass a rename on to the editor. */
   onNameChange: (oldName: string, newName: string, kind?: string) => void = null;

   constructor(readonly asset: DatasourceEditorAsset, private service: DatasourceEditorService) {
      super();
      this.params = new BehaviorSubject(convertToParamMap(asset.request.params || {}));
      this.queryParams = new BehaviorSubject(convertToParamMap(asset.request.queryParams || {}));
   }

   get paramMap(): Observable<ParamMap> {
      return this.params.asObservable();
   }

   get queryParamMap(): Observable<ParamMap> {
      return this.queryParams.asObservable();
   }

   get inTab(): boolean {
      return true;
   }

   get modified(): boolean {
      return !!this.editor && this.editor.isModified === true;
   }

   nameChanged(oldName: string, newName: string, kind?: string): void {
      this.onNameChange?.(oldName, newName, kind);
   }

   /** The info tab shows another item: new inputs for the page that is already open. */
   update(request: DatasourceEditorRequest): void {
      this.asset.request = request;
      this.params.next(convertToParamMap(request.params || {}));
      this.queryParams.next(convertToParamMap(request.queryParams || {}));
   }

   saved(): void {
      this.service.notifySaved(this.asset);
   }

   /**
    * Ask the editor whether it may be left, with the same unsaved changes question as in the
    * Portal. Declining keeps the tab.
    */
   async canLeave(): Promise<boolean> {
      if(!this.editor?.canDeactivate) {
         return true;
      }

      return !!(await Promise.resolve(this.toPromise(this.editor.canDeactivate())));
   }

   private toPromise(result: Observable<boolean> | Promise<boolean> | boolean): Promise<boolean> {
      if(result instanceof Observable) {
         return new Promise<boolean>((resolve, reject) => {
            let last = true;
            result.subscribe({
               next: value => last = value,
               error: reject,
               complete: () => resolve(last)
            });
         });
      }

      return Promise.resolve(result);
   }

   async navigate(commands: any[], extras?: NavigationExtras): Promise<boolean> {
      const target = parseDatasourceEditorNavigation(commands, extras?.queryParams);

      if(!target) {
         return false;
      }

      if(target.type === "exit") {
         return this.leave();
      }

      const request = target.request;
      const own = this.asset.request;
      const next = describeDatasourceEditor(request);

      if(request.kind === own.kind && next.key != null && next.key === this.asset.key) {
         // the same page again, for example a model browser changing folder
         this.params.next(convertToParamMap({ ...own.params, ...request.params }));
         this.queryParams.next(convertToParamMap(request.queryParams || {}));
         return true;
      }

      if(request.kind === "modelBrowser" || request.kind === "vpmBrowser") {
         // back to the browser of the model: leave this page and show the browser if it is open
         if(await this.leave()) {
            this.service.focusIfOpen(request);
            return true;
         }

         return false;
      }

      this.service.openRequest(request);

      if(own.kind === "listing") {
         // the chooser is only a step towards the editor
         this.service.closeTab(this.asset);
      }

      return true;
   }

   /** Reload what a browser page lists, after an editor changed it. */
   refresh(): void {
      this.queryParams.next(this.queryParams.value);
   }

   /** Leave the page: close the tab unless the editor refuses. */
   async leave(): Promise<boolean> {
      if(await this.canLeave()) {
         this.service.closeTab(this.asset);
         return true;
      }

      return false;
   }
}
