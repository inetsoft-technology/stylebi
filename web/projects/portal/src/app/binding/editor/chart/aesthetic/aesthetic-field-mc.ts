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
import { GuiTool } from "../../../../common/util/gui-tool";
import { Input, Output, OnInit, OnChanges, SimpleChanges, ViewChildren, ViewChild, QueryList,
         Directive, EventEmitter } from "@angular/core";
import { ConditionOperation } from "../../../../common/data/condition/condition-operation";
import { DragEvent } from "../../../../common/data/drag-event";
import { StaticShapeModel, VisualFrameModel } from "../../../../common/data/visual-frame-model";
import { DndService } from "../../../../common/dnd/dnd.service";
import { GraphTypes } from "../../../../common/graph-types";
import { Tool } from "../../../../../../../shared/util/tool";
import { XConstants } from "../../../../common/util/xconstants";
import { AestheticInfo } from "../../../data/chart/aesthetic-info";
import { ChartAggregateRef } from "../../../data/chart/chart-aggregate-ref";
import { ChartBindingModel } from "../../../data/chart/chart-binding-model";
import { ChartDimensionRef } from "../../../data/chart/chart-dimension-ref";
import { ChartRef } from "../../../../common/data/chart-ref";
import { ChartAestheticDropTarget } from "../../../data/chart/chart-transfer";
import { ObjectType } from "../../../../common/data/dnd-transfer";
import { ChartEditorService } from "../../../services/chart/chart-editor.service";
import { GraphUtil } from "../../../util/graph-util";
import { UIContextService } from "../../../../common/services/ui-context.service";
import { FixedDropdownDirective } from "../../../../widget/fixed-dropdown/fixed-dropdown.directive";
import { TooltipDirective } from "../../../../widget/tooltip/tooltip.directive";

/** One measure of the shelf tile, in frame order: what the tooltip and the aria-label list. */
export interface TileRow {
   name: string;
   frame: VisualFrameModel;
   /** A waterfall summary or a direction (Up/Down, Increase/Decrease/Total) row. */
   special?: boolean;
}

/** The tooltip and the aria-label list at most this many measures, then "and k more". */
export const TILE_LIST_CAP = 30;

@Directive()
export abstract class AestheticFieldMc implements OnInit, OnChanges {
   @Input() vsId: string;
   @Input() assetId: string;
   @Input() assemblyName: string;
   @Input() objectType: string;
   @Input() aggr: ChartAggregateRef;
   @Input() bindingModel: ChartBindingModel;
   @Input() grayedOutValues: string[] = [];
   @Input() targetField: string;
   @Input() targetFrame: string;
   @Output() onChange = new EventEmitter<any>();
   @ViewChildren(FixedDropdownDirective) dropdowns: QueryList<FixedDropdownDirective>;
   // the tooltip of the Color and Shape tile (the Size and Text tiles have none)
   @ViewChild(TooltipDirective) tileTooltip: TooltipDirective;

   // org-level modern switch: with it off the tile keeps the main branch look
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   _isEnabled: boolean;
   _isEditEnabled: boolean;
   _isMixed: boolean;
   field: AestheticInfo;
   frames: VisualFrameModel[];
   framesMap: any[];
   editPaneId: string;
   protected oframes: string;
   dialogOpened: boolean = false;
   dropdownOpen: boolean = false;

   // The shelf summary tile (Modern look, Bug #83489)
   tileRows: TileRow[] = [];
   // the header of the per-measure tooltip: "Edit Color (per measure, 3)", or the plain form
   // when a row is a direction or summary row
   tipHeader: string = null;
   // the rows the tooltip lists (at most 30) and its "and k more" line
   tipRows: TileRow[] = [];
   tipMore: string = null;
   // the native title on the tile (the second line says what the state is), the screen-reader name
   tileTitle: string = null;
   tileLabel: string = null;
   // set by keydown of Enter or Space on the tile, consumed by the matching keyup
   keyArmed: string = null;
   // whether the pop-up in view was opened from the keyboard: focus goes into it, and back to the
   // tile when it closes
   openedByKeyboard: boolean = false;
   private tileElement: HTMLElement = null;
   private shelfPane: HTMLElement = null;
   private paneKeydown: (e: KeyboardEvent) => void = null;

   get frameColor(): string {
      return !!this.frames && !!this.frames.length && !!this.frames[0] ?
         (this.frames[0] as any).color : null;
   }

   get shapeFrame(): StaticShapeModel {
      return !!this.frames && !!this.frames.length && !!this.frames[0] ?
         (this.frames[0] as StaticShapeModel) : null;
   }

   constructor(public editorService: ChartEditorService, public dservice: DndService,
               protected uiContextService: UIContextService)
   {
   }

   get isVS(): boolean {
      return this.uiContextService.isVS();
   }

   ngOnInit() {
      this.ngOnChanges(null);
   }

   ngOnChanges(changes: SimpleChanges) {
      this._isEnabled = this.isEnabled();
      this._isMixed = this.isMixed();
      this.field = this.getField();
      this.frames = this.getFrames();
      this.framesMap = this.getFramesMap();
      this.editPaneId = this.getEditPaneId();
      this._isEditEnabled = this.isEditEnabled();
      this.updateTile();
   }

   /** The name of the pop-up and of the tile ("Edit Color"); null for a tile that has no list. */
   get paneLabel(): string {
      return null;
   }

   /** Whether the tile can be used: focusable, and it opens its pop-up. */
   get tileEnabled(): boolean {
      return this._isEditEnabled;
   }

   /**
    * A Color or Shape shelf with two or more measures: the tile shows the first two and a count,
    * the tooltip lists them all, and the Combined pane edits them.
    */
   get isPerMeasure(): boolean {
      return !this.field && !!this.frames && this.frames.length > 1 && this._isEditEnabled;
   }

   /** How many cells the per-measure tile draws, at most 2. */
   get shownCells(): number {
      return this.isPerMeasure ? Math.min(2, this.frames.length) : 0;
   }

   /** The k of the "+k" label: the frames beyond the two cells. */
   get moreCount(): number {
      return this.isPerMeasure && this.frames.length > 2 ? this.frames.length - 2 : 0;
   }

   /** The native title the state adds to "Edit Color" / "Edit Shape", one line per \n; or null. */
   protected stateTitle(): string {
      return null;
   }

   /** Whether stateTitle() is the title of the tile (else a cell inside carries its own). */
   protected stateTitleOnTile(): boolean {
      return true;
   }

   protected updateTile(): void {
      const edit = this.paneLabel;
      this.tileRows = [];
      this.tipRows = [];
      this.tipMore = null;
      this.tipHeader = null;
      this.tileTitle = null;
      this.tileLabel = null;

      if(!edit) {
         return;
      }

      const unavailable = "_#(js:shelf.tile.unavailable)";

      if(!this._isEditEnabled) {
         this.tileTitle = edit + "\n" + unavailable;
         this.tileLabel = edit + ", " + unavailable;
         return;
      }

      if(this.isPerMeasure) {
         this.tileRows = this.computeTileRows();
         const rows = this.tileRows;
         const plain = rows.some(r => r.special);
         this.tipHeader = plain ? edit :
            Tool.formatCatalogString("_#(js:shelf.tile.perMeasure)", [edit, this.frames.length]);
         this.tipRows = rows.slice(0, TILE_LIST_CAP);
         const rest = rows.length - this.tipRows.length;

         if(rest > 0) {
            this.tipMore = Tool.formatCatalogString("_#(js:shelf.tile.moreMeasures)", [rest]);
         }

         this.tileLabel = this.tipHeader + ": " + this.tipRows.map(r => r.name)
            .concat(this.tipMore ? [this.tipMore] : []).join(", ");
         return;
      }

      const state = this.stateTitle();
      this.tileTitle = state && this.stateTitleOnTile() ? state : null;
      this.tileLabel = state ? state.split("\n").join(", ") : edit;
   }

   /**
    * The measure names of the frames, in frame order. The names are already on framesMap (the
    * Combined pane uses them); when the two do not line up, the row falls back to its number.
    */
   protected computeTileRows(): TileRow[] {
      const frames = this.frames || [];
      const map = this.framesMap || [];
      const summary = "_#(js:Summary)";
      const direction = !this.field && this.isDirectionShelf();

      if(!direction && this.aggr) {
         // multi-styles: the frames are the aggregate's own, then its waterfall summary frame
         const view = this.aggr.view || this.aggr.fullName || "1";

         return frames.map((frame, i) => i == 0 ? {name: view, frame} :
            {name: view + " (" + summary + ")", frame, special: true});
      }

      const aligned = map.length === frames.length;
      const rows: TileRow[] = [];

      frames.forEach((frame, i) => {
         const item = aligned ? map[i] : null;

         if(!item || item.frame !== frame) {
            rows.push({name: (i + 1) + "", frame});
            return;
         }

         let name: string = item.name || this.measureFullName(frame) || (i + 1) + "";

         if(direction) {
            rows.push({name, frame, special: true});
         }
         else if(item.summary && i > 0) {
            rows.push({name: rows[i - 1].name + " (" + summary + ")", frame, special: true});
         }
         else {
            rows.push({name, frame});
         }
      });

      return rows;
   }

   /** Up/Down or Increase/Decrease/Total: the Color frames are named by role, not by measure. */
   protected isDirectionShelf(): boolean {
      return this.getFieldType() == GraphUtil.COLOR_FIELD && !!this.bindingModel &&
         !!this.bindingModel.upColorFrame && !!this.bindingModel.downColorFrame;
   }

   private measureFullName(frame: VisualFrameModel): string {
      const refs = this.bindingModel ? GraphUtil.getModelRefs(this.bindingModel) : [];
      const ref = refs.find(r => !!r && Object.keys(r).some(k => (<any> r)[k] === frame));

      return ref ? (<any> ref).fullName : null;
   }

   /** Enter or Space on a tile act on keyup, after a keydown on the tile itself. */
   onTileKeydown(event: KeyboardEvent): void {
      const key = this.tileKey(event);

      if(!key) {
         return;
      }

      // a held key must not toggle the pop-up repeatedly; Space must not scroll the panel
      if(!event.repeat) {
         this.keyArmed = key;
      }

      event.preventDefault();
   }

   onTileKeyup(event: KeyboardEvent): void {
      const key = this.tileKey(event);

      if(!key || this.keyArmed !== key) {
         return;
      }

      this.keyArmed = null;

      if(!this.tileEnabled) {
         return;
      }

      const tile = <HTMLElement> event.currentTarget;
      this.tileElement = tile;
      // a tile with a pop-up: focus goes into it, and back to the tile when it closes
      this.openedByKeyboard = !!this.dropdowns && this.dropdowns.length > 0;
      tile.click();

      // the click opens the pop-up at once; if it did not (nothing to open), nothing is pending
      if(this.openedByKeyboard && !this.dropdownOpen) {
         this.openedByKeyboard = false;
      }
   }

   private tileKey(event: KeyboardEvent): string {
      if(!this.vizShell || event.target !== event.currentTarget) {
         return null;
      }

      if(event.key === "Enter") {
         return "Enter";
      }

      return event.key === " " || event.key === "Spacebar" ? " " : null;
   }

   private focusShelfPane(): boolean {
      if(!this.openedByKeyboard || this.shelfPane) {
         return true;
      }

      const panes = document.body.querySelectorAll("[data-shelf-pane]");
      const pane = <HTMLElement> panes[panes.length - 1];

      if(!pane) {
         return false;
      }

      this.shelfPane = pane;
      pane.focus({preventScroll: true});
      this.paneKeydown = (e: KeyboardEvent) => this.paneTab(e, pane);
      pane.addEventListener("keydown", this.paneKeydown);

      return true;
   }

   /**
    * The pane is appended to the body, so after its last control Tab would leave the document
    * order. Tab past the last control, or Shift+Tab before the first, closes it and goes back to
    * the tile, so the next Tab continues after the tile. A nested pop-up or modal lives outside
    * the pane, so a key typed in it never gets here.
    */
   private paneTab(e: KeyboardEvent, pane: HTMLElement): void {
      if(e.key !== "Tab" || !this.openedByKeyboard) {
         return;
      }

      const sel = "a[href], button, input, select, textarea, [tabindex]";
      const items = Array.from(pane.querySelectorAll<HTMLElement>(sel)).filter(el =>
         !(<any> el).disabled && el.getAttribute("tabindex") !== "-1" &&
         el.getAttribute("type") !== "hidden" && !el.closest("[hidden]") &&
         getComputedStyle(el).display !== "none");
      const active = <HTMLElement> e.target;
      const out = e.shiftKey ? active === pane || active === items[0] :
         items.length == 0 || active === items[items.length - 1];

      if(out) {
         e.preventDefault();
         this.dropdowns.forEach(d => d.close());
      }
   }

   private returnFocusToTile(pane: HTMLElement, paneKeydown: (e: KeyboardEvent) => void): void {
      if(pane && paneKeydown) {
         pane.removeEventListener("keydown", paneKeydown);
      }

      const active = document.activeElement;
      const tile = this.tileElement;

      if(tile && (!active || active === document.body || !!pane && pane.contains(active))) {
         // the tile is focused by code: its tooltip must not pop up over the user's next move
         this.tileTooltip?.suppressNextFocusTip();
         tile.focus({preventScroll: true});
      }
   }

   abstract syncAllChartAggregateInfo(): void;
   abstract setAestheticRef(ref: AestheticInfo): void;
   abstract getFieldType(): string;
   protected abstract getField(): AestheticInfo;

   getChartType(): number {
      return GraphUtil.getChartType(this.aggr, this.bindingModel);
   }

   protected getFrames(): VisualFrameModel[] {
      return new Array<VisualFrameModel>();
   }

   protected getBindingRefs(): ChartRef[] {
      return GraphUtil.getAllBindingRefs(this.bindingModel, false);
   }

   /**
    * get name : frame map for combined pane.
    */
   protected getFramesMap(): any[] {
      let propertyName: string = null;

      switch(this.getFieldType()) {
         case GraphUtil.COLOR_FIELD:
            propertyName = "colorFrame"; break;
         case GraphUtil.SHAPE_FIELD:
            propertyName = "shapeFrame"; break;
         case GraphUtil.SIZE_FIELD:
            propertyName = "sizeFrame"; break;
         case GraphUtil.TEXT_FIELD:
            propertyName = "textFrame"; break;
         default:
            propertyName = null; break;
      }

      return GraphUtil.getVisualFrames(propertyName, this.bindingModel, this.aggr);
   }

   protected getEditPaneId(): string {
      return "";
   }

   protected isEditEnabled(): boolean {
      if(!this.isEnabled() || this.isMixedField()) {
         return false;
      }

      if(!this.field && this.getBindingRefs().length == 0) {
         return false;
      }

      return true;
   }

   /**
    * Check if the pane is enabled.
    */
   protected isEnabled(): boolean {
      if(!this.bindingModel) {
         return false;
      }

      let chartType: number = this.getChartType();

      if(GraphUtil.isMultiAesthetic(this.bindingModel) &&
         GraphUtil.isAllChartAggregate(this.aggr) &&
         GraphUtil.getAestheticAggregateRefs(this.bindingModel, true).length == 0)
      {
         return false;
      }

      if(chartType == GraphTypes.CHART_MEKKO) {
         return this.getFieldType() != GraphUtil.SIZE_FIELD;
      }

      if(chartType == GraphTypes.CHART_STOCK) {
         return this.getFieldType() == GraphUtil.COLOR_FIELD ||
            this.getFieldType() == GraphUtil.TEXT_FIELD;
      }

      return true;
   }

   protected isMixed(): boolean {
      return this.isMixedField();
   }

   protected isMixedField(): boolean {
      if(!GraphUtil.isAllChartAggregate(this.aggr)) {
         return false;
      }

      switch(this.getFieldType()) {
         case GraphUtil.COLOR_FIELD:
            return this.isMixedValue("colorField");
         case GraphUtil.SHAPE_FIELD:
            return this.isMixedValue("shapeField");
         case GraphUtil.SIZE_FIELD:
            return this.isMixedValue("sizeField");
         case GraphUtil.TEXT_FIELD:
            return this.isMixedValue("textField");
         default:
            return false;
      }
   }

   /**
    * Check if the property contains different values from aggregates.
    * @param propertyName, 'colorField', 'colorFrame'...
    */
   protected isMixedValue(propertyName: string): boolean {
      if(!this.bindingModel || !GraphUtil.isMultiAesthetic(this.bindingModel) ||
         !GraphUtil.isAllChartAggregate(this.aggr))
      {
         return false;
      }

      let aggrs: ChartRef[] = GraphUtil.getAestheticAggregateRefs(this.bindingModel)
         .filter(value => !(<ChartAggregateRef> value).discrete);
      let obj: any = null;
      const equals: (v1, v2) => boolean = (v1, v2) => {
         if(propertyName == "rtchartType") {
            // ignore stack difference
            return (v1 | 0x20) == (v2 | 0x20);
         }
         else {
            return Tool.isEquals(v1, v2);
         }
      };

      for(let i in aggrs) {
         if(aggrs.hasOwnProperty(i)) {
            let aggr: ChartAggregateRef = <ChartAggregateRef> aggrs[i];
            let obj2: any = aggr[propertyName];
            let isAestheticRef: boolean =
               GraphUtil.isAestheticRef(obj) && GraphUtil.isAestheticRef(obj2);

            if(parseInt(i, 10) == 0) {
               obj = obj2;
            }
            else if(isAestheticRef &&
                    !this.isEqualAestheticInfo(<AestheticInfo> obj, <AestheticInfo> obj2) ||
                    !isAestheticRef && !equals(obj, obj2))
            {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * Check if the two aestheticinfos are considered as equals in aesthetic gui.
    */
   private isEqualAestheticInfo(aref: AestheticInfo, aref2: AestheticInfo): boolean {
      if(!this.isEqualVisualFrame(aref.frame, aref2.frame)) {
         return false;
      }

      let ref1: ChartRef = aref.dataInfo;
      let ref2: ChartRef = aref2.dataInfo;

      if(GraphUtil.isDimensionRef(ref1) && GraphUtil.isDimensionRef(ref2)) {
         let dim1: ChartDimensionRef = <ChartDimensionRef>ref1;
         let dim2: ChartDimensionRef = <ChartDimensionRef>ref2;

         return this.isEqualDimension(dim1, dim2);
      }

      let copyaref: AestheticInfo = Tool.clone(aref);
      let copyaref2: AestheticInfo = Tool.clone(aref2);

      if(copyaref.dataInfo) {
         copyaref.dataInfo["original"] = null;
      }

      if(copyaref2.dataInfo) {
         copyaref2.dataInfo["original"] = null;
      }

      return Tool.isEquals(copyaref, copyaref2);
   }

   /**
    * Check if the two visualframes are considered as equals in aesthetic gui.
    */
   private isEqualVisualFrame(obj1: VisualFrameModel, obj2: VisualFrameModel): boolean {
      return Tool.isEquals(obj1, obj2);
   }

   /**
    * Check if the two dimensioninfos are considered as equals in aesthetic gui.
    */
   private isEqualDimension(obj1: ChartDimensionRef, obj2: ChartDimensionRef): boolean {
      if(obj1 == null && obj2 == null) {
         return true;
      }

      if(obj1 && !obj2 || !obj1 && obj2) {
         return false;
      }

      if(obj1.columnValue != obj2.columnValue ||
         obj1.fullName != obj2.fullName ||
         obj1.timeSeries && obj2.timeSeries &&
         obj1.dateLevel != obj2.dateLevel ||
         obj1.rankingOption != obj2.rankingOption ||
         obj1.order != obj2.order)
      {
         return false;
      }

      if((obj1.rankingOption == ConditionOperation.TOP_N + "" ||
         obj1.rankingOption == ConditionOperation.BOTTOM_N + "") &&
         (obj1.others != obj2.others ||
            obj1.groupOthers != obj2.groupOthers ||
            obj1.rankingN != obj2.rankingN ||
            obj1.rankingCol != obj2.rankingCol)) {
         return false;
      }

      if(!Tool.isEquals(obj1.namedGroupInfo, obj2.namedGroupInfo)) {
         return false;
      }

      if(!Tool.isEquals(obj1.manualOrder, obj2.manualOrder)) {
         return false;
      }

      if(obj1.namedGroupInfo && obj1.others != obj2.others) {
         return false;
      }

      if(obj1.order == XConstants.SORT_VALUE_ASC || obj1.order == XConstants.SORT_VALUE_DESC) {
         return obj1.sortByCol == obj2.sortByCol;
      }

      return true;
   }

   doSubmit(isOpen: boolean) {
      if(!isOpen) {
         if(GraphUtil.isAllChartAggregate(this.aggr)) {
            this.syncAllChartAggregateInfo();
         }

         this.onChange.emit(this.frames);
         this.editorService.changeChartAesthetic(this.getFieldType());
      }
   }

   public dragFieldMCComplete = (index: number) => {
      this.setAestheticRef(null);
   };

   public dragOver(event: DragEvent): void {
      event.preventDefault();
      this.dservice.setDragOverStyle(event, this.isDropPaneAccept());
   }

   readonly dropAccept = () => this.isDropPaneAccept();

   public drop(event: any) {
      event.preventDefault();

      if(!this.isDropPaneAccept()) {
         return;
      }

      let dropType: number = this.editorService.getDNDType(this.getFieldType());

      if(dropType < 0) {
         return;
      }

      let dtarget: ChartAestheticDropTarget = new ChartAestheticDropTarget(
         dropType + "", false, this.aggr, Tool.byteEncode(this.assemblyName, false),
            <ObjectType> this.objectType, this.targetField);
      this.dservice.processOnDrop(event, dtarget);
   }

   convert(event: any): void {
      if(GraphUtil.isAllChartAggregate(this.aggr)) {
         this.syncAllChartAggregateInfo();
      }

      this.editorService.convert(event.name, event.type, this.bindingModel);
   }

   openChanged(open: boolean): void {
      this.dropdownOpen = open;
      // a dialog from the popup cannot outlive it, and a lost dialogOpened(false) would leave the
      // veiled popup inert
      this.dialogOpened = false;

      if(open) {
         this.oframes = JSON.stringify(this.frames);

         if(this.openedByKeyboard) {
            // the pane does not exist yet: the directive emits this before it opens it, in the
            // same click. Its marker is a binding, set when the view next refreshes, so if the
            // pane is not marked yet, once more after that
            queueMicrotask(() => {
               if(!this.focusShelfPane()) {
                  setTimeout(() => this.focusShelfPane());
               }
            });
         }
      }
      else {
         // this runs two or three times for one close (closing the dropdowns emits it again), so
         // the keyboard state is taken first, and only the first run moves the focus
         const byKeyboard = this.openedByKeyboard;
         const pane = this.shelfPane;
         const paneKeydown = this.paneKeydown;
         this.openedByKeyboard = false;
         this.shelfPane = null;
         this.paneKeydown = null;
         this.dropdowns.forEach(d => d.close());
         this.submitIfChanged();

         if(byKeyboard) {
            this.returnFocusToTile(pane, paneKeydown);
         }
      }
   }

   submitIfChanged() {
      if(this.oframes != JSON.stringify(this.frames)) {
         this.oframes = JSON.stringify(this.frames);
         this.doSubmit(false);
      }
   }

   protected isDropPaneAccept(): boolean {
      let accept = this._isEnabled && this.editorService.isDropPaneAccept(
         this.dservice, this.bindingModel, this.getFieldType(), this.getChartType());

      if(accept && GraphUtil.isAllChartAggregate(this.aggr)) {
         accept = this.bindingModel.xfields.concat(this.bindingModel.yfields)
            .filter(f => GraphUtil.isAggregateRef(f))
            .every(f => this.editorService.isDropPaneAccept(this.dservice, this.bindingModel,
               this.getFieldType(), (<ChartAggregateRef> f).chartType));
      }

      return accept;
   }
}
