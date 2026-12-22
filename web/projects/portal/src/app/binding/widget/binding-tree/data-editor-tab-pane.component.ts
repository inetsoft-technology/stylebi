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
import {
   Component,
   ElementRef,
   EventEmitter,
   Input,
   OnDestroy,
   OnInit,
   AfterViewInit,
   Output,
   ViewChild
} from "@angular/core";
import { Subscription } from "rxjs";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { map } from "rxjs/operators";
import { GuiTool } from "../../../common/util/gui-tool";

export enum SidebarTab {
   BINDING_TREE,
   FORMAT_PANE
}

@Component({
    selector: "data-editor-tab-pane",
    templateUrl: "data-editor-tab-pane.component.html",
    styleUrls: ["data-editor-tab-pane.component.scss", "../../../composer/gui/tab-selector/tab-selector-shared.scss"],
    standalone: true
})
export class DataEditorTabPane  {
   SidebarTab = SidebarTab;
   @Input() formatPaneDisabled: boolean;
   @Output() onSwitchTab: EventEmitter<SidebarTab> = new EventEmitter<SidebarTab>();
   @Input() selectedTab: SidebarTab = SidebarTab.BINDING_TREE;
   @ViewChild("formatLink") formatLink: ElementRef<HTMLElement>;

   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   /**
    * In the Modern look the Format tab is inert while the pane is unavailable, so its dimmed
    * label is an inactive control (Bug #85041). Classic keeps the click.
    */
   get formatTabInactive(): boolean {
      return this.vizShell && !!this.formatPaneDisabled;
   }

   /**
    * Moves the focus to the Format tab header, after a keyboard activation of the Text tile
    * switched to it (Bug #83489 C8j). The header is a programmatic focus target (tabindex -1) in
    * the Modern look only, so the Classic markup and tab order are unchanged.
    */
   focusFormatTab(): void {
      if(this.vizShell) {
         this.formatLink?.nativeElement.focus({preventScroll: true});
      }
   }

   onTabClick(tab: SidebarTab): void {
      if(tab === SidebarTab.FORMAT_PANE && this.formatTabInactive) {
         return;
      }

      this.onSwitchTab.emit(this.selectedTab = tab);
   }
}
