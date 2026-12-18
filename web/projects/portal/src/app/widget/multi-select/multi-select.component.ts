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
   OnChanges,
   Output,
   SimpleChanges,
   ViewChild
} from "@angular/core";
import { FormsModule } from "@angular/forms";
import { GuiTool } from "../../common/util/gui-tool";
import { FixedDropdownDirective } from "../fixed-dropdown/fixed-dropdown.directive";

let nextInstanceId = 0;

@Component({
    selector: "multi-select",
    templateUrl: "multi-select.component.html",
    styleUrls: ["multi-select.component.scss"],
    imports: [FixedDropdownDirective, FormsModule]
})
export class MultiSelect implements OnChanges {
   @Input() items: any[] = [];
   @Input() selectedItems: any[] = [];
   @Input() disabled: boolean = false;
   @Output() selectedItemsChange: EventEmitter<any[]> = new EventEmitter<any[]>();
   @ViewChild("trigger", { read: ElementRef }) triggerRef: ElementRef<HTMLElement>;
   readonly instanceId = nextInstanceId++;
   open: boolean = false;
   label: string = "";

   ngOnChanges(changes: SimpleChanges): void {
      if(changes["selectedItems"]) {
         this.label = this.selectedItems ? this.selectedItems.join(",") : "";
      }
   }

   changed(event) {
      if(event.target.checked) {
         this.selectedItems.push(event.target.value);
      }
      else {
         this.selectedItems = this.selectedItems.filter(s => s != event.target.value);
      }

      this.label = this.selectedItems ? this.selectedItems.join(",") : "";
      this.selectedItemsChange.emit(this.selectedItems);
      setTimeout(() => this.triggerRef?.nativeElement?.focus());
   }

   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   // modern look: ids unique per instance so a label never toggles another instance
   itemId(i: number): string {
      return this.vizShell ? "multi-select-" + this.instanceId + "-item" + i : "item" + i;
   }

   isSelected(item: any): boolean {
      return this.selectedItems.indexOf(item) >= 0;
   }

   handleOpenChange(open: boolean): void {
      this.open = open;
   }
}
