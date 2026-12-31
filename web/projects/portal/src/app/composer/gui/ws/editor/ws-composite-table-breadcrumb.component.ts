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
   ChangeDetectionStrategy,
   Component,
   EventEmitter,
   Input,
   Output
} from "@angular/core";

import { GuiTool } from "../../../../common/util/gui-tool";
import { Worksheet } from "../../../data/ws/worksheet";
import { WSCompositeBreadcrumb } from "../../../data/ws/ws-composite-breadcrumb";
import { HelpLinkDirective } from "../../../../widget/help-link/help-link.directive";


@Component({
    selector: "ws-composite-table-breadcrumb",
    templateUrl: "ws-composite-table-breadcrumb.component.html",
    styleUrls: ["ws-composite-table-breadcrumb.component.scss"],
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [HelpLinkDirective]
})
export class WSCompositeTableBreadcrumbComponent {
   @Input() worksheet: Worksheet;
   @Input() breadcrumbs: WSCompositeBreadcrumb[];
   @Input() selectedBreadcrumb: WSCompositeBreadcrumb;
   @Output() onSelectBreadcrumb: EventEmitter<WSCompositeBreadcrumb> =
      new EventEmitter<WSCompositeBreadcrumb>();
   @Output() onClose: EventEmitter<void> = new EventEmitter<void>();
   @Output() onCancel: EventEmitter<void> = new EventEmitter<void>();

   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   // merge and relational joins are both "join"
   get concatenation(): boolean {
      return this.selectedBreadcrumb?.compositeTable?.tableClassType === "ConcatenatedTableAssembly";
   }

   selectBreadcrumb(breadcrumb: WSCompositeBreadcrumb) {
      this.onSelectBreadcrumb.emit(breadcrumb);
   }

   close() {
      this.onClose.emit();
   }

   cancel() {
      this.onCancel.emit();
   }
}