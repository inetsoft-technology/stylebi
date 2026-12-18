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

import { HttpClient, HttpParams } from "@angular/common/http";
import {
   Component,
   EventEmitter,
   Input,
   OnInit,
   Output,
   TemplateRef,
   ViewChild
} from "@angular/core";
import { NgbModal, NgbDropdown, NgbDropdownToggle, NgbDropdownMenu } from "@ng-bootstrap/ng-bootstrap";
import { createAssetEntry } from "../../../../../shared/data/asset-entry";
import { CategoricalColorModel } from "../../common/data/visual-frame-model";
import { GraphPaletteDialog } from "./graph-palette-dialog.component";
import { ColorEditor } from "../color-picker/color-editor.component";
import { ChartPaletteService } from "../color-picker/chart-palette.service";
import { ColorPalette } from "../color-picker/color-classes";
import { GuiTool } from "../../common/util/gui-tool";


@Component({
    selector: "b-categorical-color-pane",
    templateUrl: "b-categorical-color-pane.component.html",
    styleUrls: ["b-categorical-color-pane.component.scss"],
    imports: [NgbDropdown, NgbDropdownToggle, NgbDropdownMenu, ColorEditor, GraphPaletteDialog]
})
export class BCategoricalColorPane implements OnInit {
   // Modern visualization only: colour popups use the Format panel look (#84141)
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @ViewChild("paletteDialog") paletteDialog: TemplateRef<any>;
   @Input() colorModel: CategoricalColorModel;
   @Input() assetId: string = null;
   @Input() label: string = "";
   @Output() colorListChange: EventEmitter<CategoricalColorModel> =
   new EventEmitter<CategoricalColorModel>();
   COLORS_IN_VIEW = 6;
   currentViewIndex = 0;
   currentViewIndices: number[] = this.newView();
   colorPalettes: CategoricalColorModel[] = [];

   constructor(private modalService: NgbModal, private http: HttpClient,
               private chartPaletteService: ChartPaletteService)
   {
   }

   // these editors hold the target's series-like color list, so they offer the series grid
   get palette(): ColorPalette {
      return this.chartPaletteService.chartPalette;
   }

   ngOnInit() {
      this.initPalettes()
   }

   initPalettes(): void {
      let paletteEntry = createAssetEntry(this.assetId);
      const params = new HttpParams()
         .set("orgId", (paletteEntry != null && paletteEntry.organization != null) ?
                        paletteEntry.organization : null);
      this.http.get("../api/composer/chart/colorpalettes", {params: params})
         .subscribe((data: any) => {
               this.colorPalettes = <CategoricalColorModel[]> data;
            },
            (err: any) => {
               //TODO error
            }
         );
   }

   get viewAtBeginning(): boolean {
      return this.currentViewIndex == 0;
   }

   get viewAtEnd(): boolean {
      return !this.colorModel || this.currentViewIndex + this.COLORS_IN_VIEW >= this.colorModel.colors.length;
   }

   shift(n: number): void {
      this.currentViewIndex += n;
      this.currentViewIndices = this.newView();
   }

   newView(): number[] {
      return Array.from(new Array(this.COLORS_IN_VIEW), (x, i) => i + this.currentViewIndex);
   }

   reset(): void {
      if(!this.colorModel || !this.colorModel.colors) {
         return;
      }

      for(let i = 0; i < this.colorModel.colors.length; i++) {
         this.colorModel.colors[i] = this.colorModel.cssColors[i] ?
            this.colorModel.cssColors[i] : this.colorModel.defaultColors[i];
      }
   }

   apply(): void {
      // TODO
      this.colorListChange.emit(this.colorModel);
   }

   get previewColors(): string[] {
      return (this.colorModel?.colors ?? []).slice(0, 3);
   }

   openPalette() {
      this.modalService.open(this.paletteDialog, {size: "sm"}).result.then(
         (result: CategoricalColorModel) => {
            this.colorModel.colors = result.colors;
         },
         (reject) => {});
   }
}
