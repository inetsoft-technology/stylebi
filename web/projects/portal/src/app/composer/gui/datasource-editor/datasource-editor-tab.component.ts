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
   ChangeDetectorRef, Component, ComponentRef, DoCheck, inject, Input, OnDestroy, OnInit, Type, ViewChild,
   ViewContainerRef
} from "@angular/core";
import { Subscription } from "rxjs";
import { DataTreeValidatorService } from "../../../vsobjects/dialog/data-tree-validator.service";
import { DatasourceBrowserService } from "../../../portal/data/data-datasource-browser/datasource-browser.service";
import { DatasourceEditorHost } from "../../../portal/data/data-datasource-browser/datasource-editor-host";
import {
   DataModelBrowserService
} from "../../../portal/data/data-datasource-browser/datasources-database/database-data-model-browser/data-model-browser.service";
import { DataPhysicalModelService } from "../../../portal/data/services/data-physical-model.service";
import { DataModelNameChangeService } from "../../../portal/data/services/data-model-name-change.service";
import { NameChangeModel } from "../../../portal/data/model/name-change-model";
import { FolderChangeService } from "../../../portal/data/services/folder-change.service";
import { DatasourceEditorAsset } from "../../data/datasource-editor-asset";
import { DatasourceEditorKind } from "../../data/datasource-editor-request";
import { DatasourceEditorService } from "../../services/datasource-editor.service";
import { ComposerDatasourceEditorHost } from "./composer-datasource-editor-host";

/** Loads the editor component of each kind when its first tab opens. */
export const DATASOURCE_EDITOR_LOADERS: { [kind in DatasourceEditorKind]: () => Promise<Type<any>> } = {
   datasource: () => import("../../../portal/data/data-datasource-browser/datasources-datasource/datasources-datasource.component")
      .then(m => m.DatasourcesDatasourceComponent),
   database: () => import("../../../portal/data/data-datasource-browser/datasources-database/datasources-database.component")
      .then(m => m.DatasourcesDatabaseComponent),
   xmla: () => import("../../../portal/data/data-datasource-browser/datasources-xmla/datasources-xmla.component")
      .then(m => m.DatasourcesXmlaComponent),
   listing: () => import("../../../portal/data/data-datasource-browser/datasource-selection/datasource-selection-view.component")
      .then(m => m.DatasourceSelectionViewComponent),
   physicalView: () => import("../../../portal/data/data-datasource-browser/datasources-database/database-physical-model/database-physical-model.component")
      .then(m => m.DatabasePhysicalModelComponent),
   logicalModel: () => import("../../../portal/data/data-datasource-browser/datasources-database/database-physical-model/logical-model/logical-model.component")
      .then(m => m.LogicalModelComponent),
   vpm: () => import("../../../portal/data/data-datasource-browser/datasources-database/database-vpm/database-vpm.component")
      .then(m => m.DatabaseVPMComponent),
   modelBrowser: () => import("../../../portal/data/data-datasource-browser/datasources-database/database-data-model-browser/database-data-model-browser.component")
      .then(m => m.DatabaseDataModelBrowserComponent),
   vpmBrowser: () => import("../../../portal/data/data-datasource-browser/datasources-database/database-data-model-browser/database-vpm-browser/database-vpm-browser.component")
      .then(m => m.DatabaseVPMBrowserComponent),
   assetInfo: () => import("./asset-info-tab.component").then(m => m.AssetInfoTabComponent)
};

/**
 * Shows one data source editor of the Portal data tab inside a Composer workspace tab. The
 * editor is the unchanged Portal component; this component only gives it a host that supplies its
 * inputs and handles leaving it, and keeps the tab's modified marker in step with it.
 */
@Component({
   selector: "datasource-editor-tab",
   template: `<ng-container #anchor></ng-container>`,
   styles: [":host { display: block; height: 100%; overflow: auto; }"],
   providers: [
      DataModelNameChangeService,
      DataTreeValidatorService,
      FolderChangeService,
      DataPhysicalModelService,
      DatasourceBrowserService,
      DataModelBrowserService,
      // the editors and their services take the host of this tab; it exists before they are created
      { provide: DatasourceEditorHost, useFactory: () => inject(DatasourceEditorTabComponent).host }
   ],
   standalone: true
})
export class DatasourceEditorTabComponent implements OnInit, DoCheck, OnDestroy {
   @Input() asset: DatasourceEditorAsset;
   @ViewChild("anchor", { read: ViewContainerRef, static: true }) anchor: ViewContainerRef;
   host: ComposerDatasourceEditorHost;
   private componentRef: ComponentRef<any>;
   private subscription = new Subscription();

   constructor(private service: DatasourceEditorService, private changeRef: ChangeDetectorRef,
               private nameChanges: DataModelNameChangeService)
   {
   }

   ngOnInit(): void {
      this.host = new ComposerDatasourceEditorHost(this.asset, this.service);
      this.host.onNameChange = (oldName, newName, kind) =>
         this.nameChanges.emitNameChange(new NameChangeModel(oldName, newName, kind));
      this.asset.host = this.host;
      this.subscription.add(this.service.editorSaved.subscribe(saved => {
         const kind = this.asset.kind;

         if((kind === "modelBrowser" || kind === "vpmBrowser") && saved.key !== this.asset.key &&
            !!saved.database && saved.database === this.asset.database)
         {
            this.host.refresh();
         }
      }));

      DATASOURCE_EDITOR_LOADERS[this.asset.kind]().then(type => this.createEditor(type));
   }

   private createEditor(type: Type<any>): void {
      if(!this.anchor) {
         return;
      }

      this.componentRef = this.anchor.createComponent(type);
      this.host.editor = this.componentRef.instance;
      this.changeRef.markForCheck();
   }

   ngDoCheck(): void {
      if(this.host) {
         this.asset.isModified = this.host.modified;
      }
   }

   ngOnDestroy(): void {
      this.subscription.unsubscribe();

      if(this.asset.host === this.host) {
         this.asset.host = null;
      }

      this.componentRef?.destroy();
   }
}
