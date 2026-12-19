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
import {
   createEnvironmentInjector, EnvironmentInjector, inject, Injectable, Injector
} from "@angular/core";
import { convertToParamMap, NavigationExtras, ParamMap } from "@angular/router";
import { Observable, of, Subject } from "rxjs";
import { checkDatasourceEditorAccess } from "./datasource-editor-access";
import { DatasourceEditorHost } from "../../portal/data/data-datasource-browser/datasource-editor-host";
import {
   DataModelBrowserService
} from "../../portal/data/data-datasource-browser/datasources-database/database-data-model-browser/data-model-browser.service";
import { DatasourceEditorAsset } from "../data/datasource-editor-asset";
import {
   buildDatasourceEditorRequest, DatasourceEditorOptions, DatasourceEditorRequest,
   parseDatasourceEditorNavigation
} from "../data/datasource-editor-request";

/** A data source or model change made in a hosted editor. */
export interface DatasourceEditorSaved {
   kind: string;
   key: string | null;
   database?: string;
}

/** The host for the dialogs of a create flow that has no editor tab yet. */
class LauncherHost extends DatasourceEditorHost {
   constructor(private service: DatasourceEditorService) {
      super();
   }

   get paramMap(): Observable<ParamMap> {
      return of(convertToParamMap({}));
   }

   get queryParamMap(): Observable<ParamMap> {
      return of(convertToParamMap({}));
   }

   get inTab(): boolean {
      return true;
   }

   async navigate(commands: any[], extras?: NavigationExtras): Promise<boolean> {
      const target = parseDatasourceEditorNavigation(commands, extras?.queryParams);

      if(target?.type === "open") {
         this.service.openRequest(target.request);
         return true;
      }

      return false;
   }
}

/**
 * The hosting API for data source editors in Composer. The Data Sources manager calls
 * {@link open} from New data source and Edit; Composer shows the editor as a workspace tab.
 * Nothing here changes the browser address.
 */
@Injectable({
   providedIn: "root"
})
export class DatasourceEditorService {
   private readonly environment = inject(EnvironmentInjector);
   private readonly injector = inject(Injector);
   private readonly openSubject = new Subject<DatasourceEditorRequest>();
   private readonly closeSubject = new Subject<DatasourceEditorAsset>();
   private readonly focusSubject = new Subject<DatasourceEditorRequest>();
   private readonly savedSubject = new Subject<DatasourceEditorSaved>();

   /** Open an editor, or focus the tab that already holds it. */
   open(options: DatasourceEditorOptions): void {
      this.openRequest(buildDatasourceEditorRequest(options));
   }

   /**
    * "New data model...": the chooser (physical view, logical model, VPM) and then the name
    * dialog, and then the editor tab of the new model.
    */
   newDataModel(database: string, folder?: string): void {
      const injector = createEnvironmentInjector(
         [DataModelBrowserService, { provide: DatasourceEditorHost, useValue: new LauncherHost(this) }],
         this.environment);
      injector.get(DataModelBrowserService).addPhysicalView(database, folder);
   }

   /**
    * Whether the user may open the editor: the Portal route guards of its page, with the same
    * refusal. A tab opens only on true.
    */
   checkAccess(request: DatasourceEditorRequest): Observable<boolean> {
      return checkDatasourceEditorAccess(request, this.injector);
   }

   /** Open an editor from route-style input. */
   openRequest(request: DatasourceEditorRequest): void {
      this.openSubject.next(request);
   }

   /** Focus the tab of an editor if it is open; never opens one. */
   focusIfOpen(request: DatasourceEditorRequest): void {
      this.focusSubject.next(request);
   }

   /** Close a tab, the editor having already been allowed to leave. */
   closeTab(asset: DatasourceEditorAsset): void {
      this.closeSubject.next(asset);
   }

   /** Called by a hosted editor after a save, create, rename, move or delete. */
   notifySaved(asset: DatasourceEditorAsset): void {
      this.savedSubject.next({ kind: asset.kind, key: asset.key, database: asset.database });
   }

   /** Emits when a hosted editor saved, so the tree and the manager can refresh. */
   get editorSaved(): Observable<DatasourceEditorSaved> {
      return this.savedSubject.asObservable();
   }

   /** For the Composer main component. */
   get openRequests(): Observable<DatasourceEditorRequest> {
      return this.openSubject.asObservable();
   }

   get focusRequests(): Observable<DatasourceEditorRequest> {
      return this.focusSubject.asObservable();
   }

   get closeRequests(): Observable<DatasourceEditorAsset> {
      return this.closeSubject.asObservable();
   }
}
