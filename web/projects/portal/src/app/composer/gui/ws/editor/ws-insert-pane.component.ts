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
import { Component, Input, OnInit } from "@angular/core";
import { ComposerToolbarComponent } from "../../toolbar/composer-toolbar.component";

/**
 * Bug #86265: the Insert tab of a worksheet (modern look). It lists what the toolbar's Add menu
 * lists and opens the same dialogs: the toolbar owns the dialog templates, the data source lists
 * and the rules, so this pane only calls into it.
 */
@Component({
   selector: "ws-insert-pane",
   templateUrl: "ws-insert-pane.component.html",
   styleUrls: ["ws-insert-pane.component.scss"]
})
export class WSInsertPane implements OnInit {
   @Input() toolbar: ComposerToolbarComponent;

   // the pane is created each time the tab is shown, so a data source added meanwhile appears
   ngOnInit(): void {
      this.toolbar.loadDataSources();
   }

   get disabled(): boolean {
      return this.toolbar.worksheetOperationsDisabled;
   }

   get hasQueries(): boolean {
      return !!this.toolbar.databaseDataSources?.length ||
         !!this.toolbar.tabularDataSourceTypes?.some(type => type.exists);
   }
}
