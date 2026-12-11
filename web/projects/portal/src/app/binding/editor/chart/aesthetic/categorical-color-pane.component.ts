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
import { NgClass } from "@angular/common";
import { HttpParams } from "@angular/common/http";
import {
   Component,
   EventEmitter,
   Input,
   OnInit,
   Output,
   TemplateRef,
   ViewChild
} from "@angular/core";
import { NgbModal, NgbModalOptions } from "@ng-bootstrap/ng-bootstrap";
import { Observable } from "rxjs";
import { filter, map, tap } from "rxjs/operators";
import { assetEntryOrgId } from "../../../../../../../shared/data/asset-entry";
import { ColorMap } from "../../../../common/data/color-map";
import {
   CategoricalColorModel,
   VisualFrameModel
} from "../../../../common/data/visual-frame-model";
import { UIContextService } from "../../../../common/services/ui-context.service";
import { Tool } from "../../../../../../../shared/util/tool";
import { GuiTool } from "../../../../common/util/gui-tool";
import { ComponentTool } from "../../../../common/util/component-tool";
import { ModelService } from "../../../../widget/services/model.service";
import { AestheticInfo } from "../../../data/chart/aesthetic-info";
import { ChartDimensionRef } from "../../../data/chart/chart-dimension-ref";
import { ColorMappingDialogModel } from "../../../data/chart/color-mapping-dialog-model";
import { GraphUtil } from "../../../util/graph-util";
import { ColorMappingDialog } from "../color-mapping-dialog.component";
import { PaletteDialog } from "../palette-dialog.component";
import { CategoricalFramePane } from "./categorical-frame-pane";
import { ChartEditorService } from "../../../services/chart/chart-editor.service";
import { StaticColorEditor } from "./static-color-editor.component";
import { FormsModule } from "@angular/forms";

const COLOR_PALETTES_URI: string = "../api/composer/chart/colorpalettes";
const COLOR_MAPPING_URI: string = "../api/composer/vs/getColorMappingDialogModel";

@Component({
    selector: "categorical-color-pane",
    templateUrl: "categorical-color-pane.component.html",
    styleUrls: ["categorical-pane.scss", "categorical-color-pane.component.scss"],
    imports: [FormsModule, NgClass, StaticColorEditor, PaletteDialog]
})
export class CategoricalColorPane extends CategoricalFramePane implements OnInit {
   @Input() vsId: string;
   @Input() assetId: string;
   @Input() assemblyName: string;
   @Input() frameModel: CategoricalColorModel;
   @Input() field: AestheticInfo;
   @Input() isDC: boolean = false;
   @ViewChild("paletteDialog") paletteDialog: TemplateRef<any>;
   colorMappingDialogModel: ColorMappingDialogModel;
   colorPalettes: CategoricalColorModel[];
   @Output() openDialog: EventEmitter<boolean> = new EventEmitter<boolean>();
   @Output() apply: EventEmitter<any> = new EventEmitter<any>();
   @Output() resetted: EventEmitter<any> = new EventEmitter<any>();
   customChartFrames: string[];
   // null until the user opens or closes "More colors"; then it follows moreColorsOpen
   private moreColorsToggled: boolean | null = null;
   // on the Shared side: joining only follows the shared colors, assigning edits them. Never
   // saved, so the pane always opens on joining and nothing is published by accident.
   sharedMode: "join" | "assign" = "join";
   private assignSnapshot: { colors: string[], globalColorMaps: ColorMap[] } | null = null;

   constructor(private modalService: NgbModal, private modelService: ModelService,
               private uiContextService: UIContextService,
               private editorService: ChartEditorService)
   {
      super();
      editorService.getCustomChartFrames()
         .subscribe((types: string[]) => this.customChartFrames = types);
   }

   get isVS(): boolean {
      return this.uiContextService.isVS();
   }

   ngOnInit() {
      this.getColorPalettes().subscribe((data: CategoricalColorModel[]) => {
         this.colorPalettes = data;
      });
   }

   /**
    * load color mapping dialog method, this is only for composer.
    */
   private getColorMappingDialog(): Observable<any> {
      const params = new HttpParams()
         .set("vsId", this.vsId)
         .set("assemblyName", this.assemblyName)
         .set("dimensionName", this.field.dataInfo.fullName);
      return this.modelService.sendModel(COLOR_MAPPING_URI, this.frameModel, params);
   }

   /**
    * load color palettes.
    */
   private getColorPalettes(): Observable<any> {
      let params = new HttpParams();
      const orgId = assetEntryOrgId(this.assetId);

      // send the organization only when the asset ID carries one
      if(orgId) {
         params = params.set("orgId", orgId);
      }

      if(this.vsId) {
         params = params.set("vsId", this.vsId);
      }

      if(this.assemblyName) {
         params = params.set("assemblyName", this.assemblyName);
      }

      return this.modelService.getModel(COLOR_PALETTES_URI, params);
   }

   clickPaletteButton() {
      let modalOptions: NgbModalOptions = {
         backdrop: "static",
         size: "sm"
      };

      this.openDialog.emit(true);
      const dialog = ComponentTool.showDialog(this.modalService, PaletteDialog,
         (result: CategoricalColorModel) => {
            this.frameModel.colors = result.colors;
            setTimeout(() => this.openDialog.emit(false), 0);
         }, modalOptions, () => {
            setTimeout(() => this.openDialog.emit(false), 0);
         });

      dialog.colorPalettes = this.colorPalettes;
      dialog.currPalette = this.frameModel;
   }

   clickColorMappingButton() {
      if(this.colorMappingDialogModel) {
         this.openColorMappingDialog();
      }
      else {
         this.getColorMappingDialogModel().subscribe(() => this.openColorMappingDialog());
      }
   }

   private getColorMappingDialogModel(): Observable<ColorMappingDialogModel> {
      return this.getColorMappingDialog().pipe(
         filter(data => data.body != null),
         map(data => data.body),
         tap((model) => this.colorMappingDialogModel = model),
      );
   }

   private openColorMappingDialog() {
      let modalOptions: NgbModalOptions = {
         backdrop: "static",
      };

      const currentColorMaps = this.colorMappingDialogModel.colorMaps;
      this.openDialog.emit(true);
      const dialog = ComponentTool.showDialog(
         this.modalService, ColorMappingDialog, (maps: ColorMap[]) => {
            const useGlobal = this.colorMappingDialogModel.useGlobal;

            // color mapping changed, clear out oframes to force submit. (57425)
            if(!Tool.isEquals(currentColorMaps, maps)) {
               this.resetted.emit();
            }

            if(useGlobal) {
               this.frameModel.globalColorMaps = maps;
            }
            else {
               this.frameModel.colorMaps = maps;
            }

            this.frameModel.useGlobal = this.colorMappingDialogModel.useGlobal;
            const dataRef = this.field.dataInfo;

            if(GraphUtil.isDimensionRef(dataRef)) {
               const dim = <ChartDimensionRef> dataRef;
               this.frameModel.dateFormat = !!maps && maps.length > 0 ?
                  parseInt(dim.dateLevel, 10) : null;
            }

            setTimeout(() => this.openDialog.emit(false), 0);
         }, modalOptions, () => {
            setTimeout(() => this.openDialog.emit(false), 0);
         });

      dialog.model = this.colorMappingDialogModel;
      dialog.field = this.field;
   }

   reset() {
      if(!this.frameModel || !this.frameModel.colors) {
         return;
      }

      for(let i = 0; i < this.frameModel.colors.length; i++) {
         this.frameModel.colors[i] = this.frameModel.cssColors[i] ?
            this.frameModel.cssColors[i] : this.frameModel.defaultColors[i];
      }
   }

   isResetted() {
      if(!this.frameModel || !this.frameModel.colors) {
         return false;
      }

      for(let i = 0; i < this.frameModel.colors.length; i++) {
         let ocolor = this.frameModel.cssColors[i] ? this.frameModel.cssColors[i] :
            this.frameModel.defaultColors[i];

         if(ocolor != this.frameModel.colors[i]) {
            return false;
         }
      }

      return true;
   }

   getNumItems(): number {
      if(!this.frameModel || !this.frameModel.colors) {
         return 0;
      }

      return this.frameModel.colors.length;
   }

   // org-level modern switch: with it off the pane keeps the main branch layout (icon toolbar
   // and paged editors)
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   /**
    * The swatches that are always shown: the first NUM_EDITORS colors. A modern palette designs
    * these; the rest of its list is derived from them.
    */
   get baseIndices(): number[] {
      return this.range(0, Math.min(this.NUM_EDITORS, this.getNumItems()));
   }

   /** The swatches behind the "More colors" row. */
   get moreIndices(): number[] {
      return this.range(this.NUM_EDITORS, this.getNumItems());
   }

   get hasMoreColors(): boolean {
      return this.getNumItems() > this.NUM_EDITORS;
   }

   /** The positions the "More colors" row covers, e.g. "9–40". */
   get moreColorsRange(): string {
      return (this.NUM_EDITORS + 1) + "–" + this.getNumItems();
   }

   /**
    * Whether the "More colors" swatches are shown. Closed unless the user opened it, but open by
    * itself when a color past the first NUM_EDITORS has been customized, so it can be edited or
    * reset.
    */
   get moreColorsOpen(): boolean {
      return this.moreColorsToggled ?? this.hasCustomMoreColors();
   }

   toggleMoreColors(): void {
      this.moreColorsToggled = !this.moreColorsOpen;
   }

   /** True when a color past the first NUM_EDITORS differs from the palette's own. */
   hasCustomMoreColors(): boolean {
      if(!this.frameModel || !this.frameModel.colors) {
         return false;
      }

      for(let i = this.NUM_EDITORS; i < this.frameModel.colors.length; i++) {
         const ocolor = this.frameModel.cssColors?.[i] ?
            this.frameModel.cssColors[i] : this.frameModel.defaultColors?.[i];

         if(ocolor != this.frameModel.colors[i]) {
            return true;
         }
      }

      return false;
   }

   private range(from: number, to: number): number[] {
      return Array.from({ length: Math.max(0, to - from) }, (_, i) => from + i);
   }

   changeColor(ncolor: string, idx: number) {
      if(this.frameModel) {
         this.frameModel.colors[idx] = ncolor;
      }
   }

   getFrame(): VisualFrameModel {
      return this.frameModel;
   }

   isDimension(): boolean {
      return GraphUtil.isDimensionRef(this.field.dataInfo) ||
         GraphUtil.isGeoRef(this.field.dataInfo);
   }

   applyClick() {
      // only assigning changes the shared palette; joining and applying leaves it as it is
      this.frameModel.assignSharedPalette =
         this.sharingUi && !!this.frameModel.shareColors && this.sharedView === "assign";
      this.apply.emit(false);
      this.sharedMode = "join";
      this.assignSnapshot = null;
   }

   /** Whether the Shared / This chart switch and its explanation are shown. */
   get sharingUi(): boolean {
      return !this.isDC && this.isVS && !this.frameModel?.colorValueFrame;
   }

   /** Whether any chart has assigned shared colors for this field yet, a palette or mappings. */
   get hasShared(): boolean {
      return (this.frameModel?.sharedColors?.length ?? 0) > 0 ||
         !!this.frameModel?.globalColorMaps?.some(m => !!m.color);
   }

   /**
    * What the Shared side shows. Joining needs something to join, so until colors have been
    * shared the only choice is to assign them.
    */
   get sharedView(): "join" | "assign" {
      return this.hasShared ? this.sharedMode : "assign";
   }

   /**
    * Whether the swatches and mapping can be edited. Not while only joining the shared colors:
    * there is nothing to change then.
    */
   get colorsEditable(): boolean {
      return !this.sharingUi || !this.frameModel.shareColors || this.sharedView === "assign";
   }

   /** The first few shared colors, as the preview of joining. */
   get sharedPreview(): string[] {
      return (this.frameModel?.sharedColors || []).slice(0, this.NUM_EDITORS);
   }

   setSharedMode(mode: "join" | "assign") {
      if(mode === this.sharedMode) {
         return;
      }

      if(mode === "assign") {
         // edit the shared palette from where it is now, not from this chart's own colors
         this.assignSnapshot = {
            colors: [...(this.frameModel.colors || [])],
            globalColorMaps: [...(this.frameModel.globalColorMaps || [])]
         };
         const shared = this.frameModel.sharedColors || [];

         for(let i = 0; i < shared.length && i < this.frameModel.colors.length; i++) {
            this.frameModel.colors[i] = shared[i];
         }
      }
      else if(this.assignSnapshot) {
         // back to join drops what was edited while assigning
         this.frameModel.colors = this.assignSnapshot.colors;
         this.frameModel.globalColorMaps = this.assignSnapshot.globalColorMaps;
         this.assignSnapshot = null;
      }

      this.sharedMode = mode;
   }

   setShareColors(share: boolean) {
      if(!!this.frameModel.shareColors !== share) {
         this.frameModel.shareColors = share;
         // joining always starts as joining
         this.sharedMode = "join";
         this.assignSnapshot = null;
         this.shareColorsChange(share);
      }
   }

   shareColorsChange(share: boolean) {
      this.frameModel.useGlobal = share;
      this.frameModel.shareColors = share;

      // joining the shared colors adopts what the dashboard already has, loaded below. This
      // chart's own mappings are not sent as the shared ones, only an edit made while shared
      // is. Leaving keeps a copy of the shared colors as this chart's own.
      if(!share) {
         this.frameModel.colorMaps = this.frameModel.globalColorMaps;
      }

      this.getColorMappingDialogModel().subscribe(() => {
         this.colorMappingDialogModel.shareColors = share;
         this.colorMappingDialogModel.useGlobal = share;
         this.frameModel.globalColorMaps = this.colorMappingDialogModel.globalModel.colorMaps;
         this.frameModel.colorMaps = this.colorMappingDialogModel.colorMaps;
      });
   }

   showColorValueFrame(): boolean {
      return this.customChartFrames && this.customChartFrames.includes("ColorValueColorFrame");
   }
}
