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
import { Component, EventEmitter, Input, OnInit, Output, ViewChild } from "@angular/core";
import { MatTabChangeEvent, MatTabGroup, MatTab } from "@angular/material/tabs";
import { Tool } from "../../../../../../../shared/util/tool";
import { CustomThemeModel } from "../custom-theme-model";
import { ThemeCssEditorModel } from "../theme-css-view/theme-css-editor-model";
import { ThemeCssViewComponent } from "../theme-css-view/theme-css-view.component";
import { ThemePropertiesModel } from "../theme-properties-view/theme-properties-model";
import { MatButton } from "@angular/material/button";
import { ThemePropertiesViewComponent } from "../theme-properties-view/theme-properties-view.component";
import { EditorPanelComponent } from "../../../../common/util/editor-panel/editor-panel.component";


@Component({
    selector: "em-theme-editor-view",
    templateUrl: "./theme-editor-view.component.html",
    styleUrls: ["./theme-editor-view.component.scss"],
    imports: [EditorPanelComponent, MatTabGroup, MatTab, ThemePropertiesViewComponent, ThemeCssViewComponent, MatButton]
})
export class ThemeEditorViewComponent implements OnInit {
   @Input() get theme(): CustomThemeModel {
      return this._theme;
   }

   set theme(value: CustomThemeModel) {
      this._theme = value;
   }

   @Input() themeNames: string[] = [];
   @Input() smallDevice: boolean = false;
   @Input() isSiteAdmin: boolean = false;
   @Input() isMultiTenant: boolean = false;
   @Input() orgId: string;

   @Input() get themeModified(): boolean {
      return this._themeModified;
   }

   set themeModified(value: boolean) {
      this._themeModified = value;

      if(!value) {
         this.propertiesValid = true;
         this.cssValid = true;
      }
   }

   @Output() themeChanged = new EventEmitter<CustomThemeModel>();
   @Output() themeSaved = new EventEmitter<CustomThemeModel>();
   @Output() themeReset = new EventEmitter<void>();
   @Output() cancel = new EventEmitter<void>();
   @ViewChild("cssView", { static: false }) cssView: ThemeCssViewComponent;
   @ViewChild("editorPanel") editorPanel: EditorPanelComponent;

   selectedTab = 0;
   selectedTabLabel: string;

   private propertiesValid = true;
   private cssValid = true;
   private _themeModified = false;
   private _theme: CustomThemeModel;

   get themeValid(): boolean {
      return this.themeModified && this.propertiesValid && this.cssValid;
   }

   constructor() {
   }

   ngOnInit(): void {
   }

   onSelectedTabChanged(event: MatTabChangeEvent): void {
      this.selectedTab = event.index;
      this.selectedTabLabel = event.tab.textLabel;
   }

   onThemePropertiesChanged(model: ThemePropertiesModel): void {
      if(!!model && !!this.theme) {
         this.propertiesValid = model.valid;

         this.themeChanged.emit({
            id: this.theme.id,
            name: model.name,
            global: model.globalTheme,
            defaultThemeGlobal: model.defaultThemeGlobal,
            defaultThemeOrg: model.defaultThemeOrg,
            jar: model.jar,
            portalCss: this.theme?.portalCss,
            emCss: this.theme?.emCss
         });
      }
   }

   onThemeCssChanged(model: ThemeCssEditorModel): void {
      if(!!model && !!this.theme) {
         this.cssValid = model.valid;

         this.themeChanged.emit({
            id: this.theme.id,
            name: this.theme.name,
            global: this.theme.global,
            defaultThemeGlobal: this.theme.defaultThemeGlobal,
            defaultThemeOrg: this.theme.defaultThemeOrg,
            jar: this.theme.jar,
            portalCss:  model.portalCss,
            emCss: model.emCss
         });
      }
   }

   clearCss(): void {
      if(!!this.cssView) {
         this.cssView.clear();
      }
   }

   /**
    * The editor panel disables apply when it is clicked and only re-enables it when the
    * applyDisabled binding changes, which does not happen when the save is rejected or when
    * edits made during the save are still unsaved after it.
    */
   restoreApplyState(): void {
      this.editorPanel?.changeApplyDisabledState(!this.themeValid);
   }

   reset(): void {
      if(this.smallDevice) {
         this.cancel.emit();
      }

      this.themeReset.emit();
   }
}
