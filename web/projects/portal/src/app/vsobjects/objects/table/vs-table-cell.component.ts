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
   ChangeDetectorRef,
   Component,
   ElementRef,
   EventEmitter,
   HostBinding,
   HostListener,
   Input,
   NgZone,
   OnChanges,
   OnDestroy,
   OnInit,
   Optional,
   Output,
   Renderer2,
   SimpleChanges,
   ViewChild
} from "@angular/core";
import { NgbDateStruct } from "@ng-bootstrap/ng-bootstrap";
import { Tool } from "../../../../../../shared/util/tool";
import { controlName } from "./table-a11y-names";
import { HyperlinkModel } from "../../../common/data/hyperlink-model";
import { TableDataPathTypes } from "../../../common/data/table-data-path-types";
import { GuiTool } from "../../../common/util/gui-tool";
import { ViewsheetClientService } from "../../../common/viewsheet-client/viewsheet-client.service";
import { Viewsheet } from "../../../composer/data/vs/viewsheet";
import { DropdownOptions } from "../../../widget/fixed-dropdown/dropdown-options";
import { DropdownRef } from "../../../widget/fixed-dropdown/fixed-dropdown-ref";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { DebounceService } from "../../../widget/services/debounce.service";
import {
   presenterImageScale,
   presenterScaleParam
} from "../../../widget/services/scale/presenter-image-scale";
import { ScaleService } from "../../../widget/services/scale/scale-service";
import { Subscription } from "rxjs";
import { distinctUntilChanged, map } from "rxjs/operators";
import { ContextProvider } from "../../context-provider.service";
import { VSAnnotationModel } from "../../model/annotation/vs-annotation-model";
import { BaseTableCellModel } from "../../model/base-table-cell-model";
import { BaseTableModel } from "../../model/base-table-model";
import { ColumnOptionType } from "../../model/column-option-type";
import { DataTipService } from "../data-tip/data-tip.service";
import { PopComponentService } from "../data-tip/pop-component.service";
import { VSTableCellCalendar } from "./vs-table-cell-calendar.component";
import { CellBindingInfo } from "../../../binding/data/table/cell-binding-info";
import { XSchema } from "../../../common/data/xschema";
import { VSHiddenAnnotation } from "../annotation/vs-hidden-annotation.component";
import { DefaultFocusDirective } from "../../../widget/directive/default-focus.directive";
import { FormsModule } from "@angular/forms";
import { OutOfZoneDirective } from "../../../widget/directive/out-of-zone.directive";
import { NgClass } from "@angular/common";

export enum CellType {
   TEXT,
   HTML,
   IMAGE,
   PRESENTER,
   HTML_PRESENTER,
   INPUT
}

/**
 * Represents a cell on a table for interactions. Needs to use an attribute selector
 * because display table-cell doesn't let you use certain td attributes like rowspan
 * and colspan which we require
 */
/* eslint-disable */
/** Header columns narrower than this show the sort icon and the drill chip only on hover. */
export const NARROW_HEADER_ICON_WIDTH = 100;

/** Room a modern crosstab header keeps for its capsule: one segment, or the drill chip and the sort arrow. */
export const CAPSULE_ROOM_ONE = 28;
export const CAPSULE_ROOM_TWO = 50;

// TEMPORARY tap diagnostics, shown only when the page was opened with ?tapdebug=1
const TAP_DEBUG = /[?&]tapdebug=1/.test(window.location.search);
const tapDebugLines: string[] = [];

function tapDebug(line: string): void {
   if(!TAP_DEBUG) {
      return;
   }

   let box = document.getElementById("tap-debug-box");

   if(!box) {
      box = document.createElement("div");
      box.id = "tap-debug-box";
      box.style.cssText = "position:fixed;left:0;right:0;bottom:0;z-index:2147483647;" +
         "background:rgba(0,0,0,.8);color:#0f0;font:11px monospace;padding:4px;" +
         "pointer-events:none;white-space:pre";
      document.body.appendChild(box);
   }

   tapDebugLines.push(line);

   if(tapDebugLines.length > 8) {
      tapDebugLines.shift();
   }

   box.textContent = tapDebugLines.join("\n");
}

@Component({
    selector: "vs-table-cell,[vs-table-cell]",
    templateUrl: "vs-table-cell.component.html",
    styleUrls: ["vs-table-cell.component.scss"],
    changeDetection: ChangeDetectionStrategy.OnPush,
    exportAs: "vsTableCell",
    imports: [OutOfZoneDirective, FormsModule, DefaultFocusDirective, VSHiddenAnnotation, NgClass]
})
/* eslint-enable */
export class VSTableCell implements OnInit, OnChanges, OnDestroy {
   @Input() cell: BaseTableCellModel;
   @Input() table: BaseTableModel;
   @Input() viewsheet: Viewsheet;
   @Input() cellAnnotations: VSAnnotationModel[];
   @Input() isHeader: boolean = false;
   @Input() isForm: boolean = false;
   @Input() formVisible: boolean = false;
   @Input() columnEditorEnabled: boolean = false;
   @Input() isWrapped: boolean = false;
   @Input() dataTip: string = null;
   @Input() dataTipOnClick: boolean = false;
   @Input() isFlyOnClick: boolean = false;
   @Input() width: number = 0;
   /** Room the sort icon takes from the header text: none, always or hover. */
   @Input() sortSpace: string = "none";
   @Input() height: number = 0;
   @Input() lastStart: number = 0;
   @Input() linkUri: string;
   @Input() isRendered: boolean = true;
   @Input() selectedDataIndex;
   @Input() dataCellIndex;
   @Input() aggregateNames: string[];
   @Input() displayColSpan: number | null;
   @Input() dateComparisonDefined: boolean;
   @Output() nextCellChanged = new EventEmitter<BaseTableCellModel>();
   @Output() onLinkClicked: EventEmitter<{
      hyperlinks: HyperlinkModel[],
      xPos: number,
      yPos: number,
      numLinks: number,
      /** set when the keyboard opened the link: the menu takes focus, Escape returns it here */
      keyboardMenu?: { returnFocus: HTMLElement }
   }> = new EventEmitter<any>();
   @Output() drillClicked = new EventEmitter<void>();
   @Output() resizeColumn = new EventEmitter<number>();
   @Output() resizeRow = new EventEmitter<number>();
   @Output() rename = new EventEmitter<string>();
   @Output() formInputChanged = new EventEmitter<string>();
   @Output() onFlyover = new EventEmitter<MouseEvent>();
   @Output() onSelectCell = new EventEmitter<MouseEvent|TouchEvent>();
   @Output() focusNext = new EventEmitter<KeyboardEvent>();
   @ViewChild("staticHeaderContent") staticHeaderContent: ElementRef;
   @ViewChild("cellContent") cellContent: ElementRef;
   @ViewChild("drillIcon") drillIcon: ElementRef;
   @ViewChild("cellInput") cellInput: ElementRef;
   date: NgbDateStruct;
   editing: boolean; // editor showing
   private dropdownRef: DropdownRef;
   private otext: string;
   hBorderWidth: number;
   vBorderWidth: number;
   public numLinks: number = 0;
   public ColumnOptionType = ColumnOptionType;
   public showResizeZone: boolean = true;
   public alignItems: string;
   public justifyContent: string;
   public nameable = false;
   static readonly debounceKey: string = "table_dataTipEvent";
   isEmbedded: boolean = false;
   tableName: string;
   enabled: boolean = true;
   hasFlyover: boolean = false;
   cellType: CellType = CellType.TEXT;
   readonly CellType0 = CellType;
   resizeLabel: string = null;
   htmlText: string;
   formBgColor: string;
   private _selected: boolean = false;
   private safari: boolean = GuiTool.isSafari();
   private mobile: boolean = GuiTool.isMobileDevice();
   currentTimeout: any;
   private scaleSubscription: Subscription;

   get selected(): boolean {
      return this._selected;
   }

   @Input()
   set selected(selected: boolean) {
      this._selected = selected;
   }

   // Modern look: a selected range is drawn as one outline around the set of selected cells. Each
   // selected cell draws only the sides that face an unselected cell (or the table edge), so
   // touching cells share no edge and a Ctrl-click set outlines every group. See _themeable.scss.
   private selectionEdges(): { top: boolean, right: boolean, bottom: boolean, left: boolean } {
      if(!this.selected || !this.cell || !this.table?.vizModern) {
         return null;
      }

      const map = this.isHeader ? this.table.selectedHeaders : this.table.selectedData;
      return selectionOutlineEdges(map, this.cell.row, this.cell.col, this.cell.rowSpan,
                                   this.cell.colSpan, selectedSpans(this.table, this.isHeader));
   }

   // A selected spanned cell is stored in the selection map only at its top-left position, so
   // its neighbours need its span to know the grid positions it covers. Host bindings run after
   // every cell's inputs are set, so the registry is complete when the edges are read.
   private registerSelectedSpan(): void {
      if(!this.table?.vizModern || !this.cell) {
         return;
      }

      const rs = this.cell.rowSpan > 1 ? this.cell.rowSpan : 1;
      const cs = this.cell.colSpan > 1 ? this.cell.colSpan : 1;

      if(rs > 1 || cs > 1) {
         selectedSpans(this.table, this.isHeader).set(
            this.cell.row + "," + this.cell.col, {row: this.cell.row, col: this.cell.col, rs, cs});
      }
   }

   @HostBinding("class.sel-edge-t") get selEdgeTop(): boolean {
      return !!this.selectionEdges()?.top;
   }

   @HostBinding("class.sel-edge-r") get selEdgeRight(): boolean {
      return !!this.selectionEdges()?.right;
   }

   @HostBinding("class.sel-edge-b") get selEdgeBottom(): boolean {
      return !!this.selectionEdges()?.bottom;
   }

   @HostBinding("class.sel-edge-l") get selEdgeLeft(): boolean {
      return !!this.selectionEdges()?.left;
   }

   constructor(private renderer: Renderer2,
               private elementRef: ElementRef,
               private dropdownService: FixedDropdownService,
               private viewsheetClientService: ViewsheetClientService,
               private dataTipService: DataTipService,
               private contextProvider: ContextProvider,
               private debounceService: DebounceService,
               private changeDetectionRef: ChangeDetectorRef,
               private popComponentService: PopComponentService,
               private zone: NgZone,
               @Optional() private scaleService?: ScaleService)
   {
   }

   ngOnInit() {
      this.updateCellInfo();
      this.updateCellType();
   }

   updateCellType() {
      const ocellType = this.cellType;
      this.cellType = CellType.TEXT;
      this.htmlText = typeof this.cell.cellLabel == "string" ? <string> this.cell.cellLabel : null;

      if(this.htmlText && this.htmlText.includes("\n")) {
         this.htmlText = this.htmlText.replace(/\n/g, "<br>");
      }

      if((this.viewer || this.preview || !this.isHeader) && !this.vsWizard) {
         if(this.selected && this.editing && (this.isEmbedded || this.isHeader) && this.nameable) {
            this.cellType = CellType.INPUT;
         }
      }
      else if(!this.vsWizard && !this.preview && this.selected && this.editing &&
         (this.isEmbedded || this.isHeader) && this.nameable)
      {
         this.cellType = CellType.INPUT;
      }

      if(this.cellType != CellType.INPUT) {
         if(this.cell.isImage) {
            this.cellType = CellType.IMAGE;
         }
         else if(this.cell.presenter) {
            this.cellType = this.cell.presenter == "H" ? CellType.HTML_PRESENTER
               : CellType.PRESENTER;
         }
         else if(this.htmlText != this.cell.cellLabel) {
            this.cellType = CellType.HTML;
         }
         else {
            const label = this.cell.cellLabel + "";

            if(/<[a-zA-Z]+>/.test(label)) {
               this.cellType = CellType.HTML;
            }
         }
      }

      this.updatePresenterScaleSubscription();

      if(ocellType != this.cellType) {
         this.changeDetectionRef.detectChanges();
      }
   }

   /**
    * The presenter image is requested at a scale that depends on the viewsheet zoom, and
    * this OnPush cell is not checked when the zoom changes, so follow the zoom while the cell
    * shows a presenter image (and only then, as a table has many cells).
    */
   private updatePresenterScaleSubscription() {
      const needed = !!this.scaleService && (this.cellType == CellType.IMAGE ||
         this.cellType == CellType.PRESENTER || this.isForm && !!this.cell.presenter);

      if(needed && !this.scaleSubscription) {
         this.scaleSubscription = this.scaleService.getScale().pipe(
            map(zoom => presenterImageScale(zoom)),
            distinctUntilChanged())
            .subscribe(() => this.changeDetectionRef.markForCheck());
      }
      else if(!needed && this.scaleSubscription) {
         this.scaleSubscription.unsubscribe();
         this.scaleSubscription = null;
      }
   }

   ngOnDestroy() {
      if(this.touchStartInfo) {
         tapDebug("cell DESTROYED during touch r" + this.cell?.row + "c" + this.cell?.col);
      }

      this.scaleSubscription?.unsubscribe();
      this.scaleSubscription = null;

      if(this.dropdownRef) {
         this.dropdownRef.close();
      }
   }

   ngOnChanges(changes: SimpleChanges) {
      this.registerSelectedSpan();

      if(changes["cell"] || changes["table"]) {
         if(this.cell && this.isForm && this.cell.editable &&
            this.cell.editorType === ColumnOptionType.DATE)
         {
            let date: Date = new Date(this.cell.cellData as string);
            date = !this.isValidDate(date, this.cell) ? new Date() : date;

            this.date = {
               year: date.getFullYear(),
               month: date.getMonth() + 1,
               day: date.getDate()
            };
         }

         const dataPath = this.cell.dataPath;
         const path = dataPath ? dataPath.path : "";
         const dtype = dataPath ? dataPath.type : null;
         this.nameable = dtype != TableDataPathTypes.GROUP_HEADER || this.aggregateNames &&
            path.length === 1 && (this.aggregateNames.indexOf(path[0]) > -1 ||
            path[0] == this.aggregateNames.join("/"));
         this.updateCellInfo();
      }

      if(this.cellAnnotations && this.cellAnnotations.length > 0) {
         this.cellAnnotations = this.cellAnnotations.filter((annotation) => {
            return annotation.row === this.cell.row && annotation.col === this.cell.col;
         });
      }

      const dataRowCount = this.table.rowCount - this.table.headerRowCount;
      const dataColCount = this.table.colCount - this.table.headerColCount;

      //Cell will be focused on enter key if it's the first one below current selected data cell
      if(changes.selectedDataIndex && this.selectedDataIndex && this.dataCellIndex) {
         if(this.selectedDataIndex.row - this.lastStart + 1 == this.dataCellIndex.row &&
            this.selectedDataIndex.column == this.dataCellIndex.column)
         {
            this.nextCellChanged.emit(this.cell);
         }
         // last row
         else if(this.selectedDataIndex.row == dataRowCount - 1 &&
                 this.dataCellIndex.row == 0)
         {
            if(this.selectedDataIndex.column + 1 == this.dataCellIndex.column ||
               this.selectedDataIndex.column == dataColCount - 1 &&
               this.dataCellIndex.column == 0)
            {
               this.nextCellChanged.emit(this.cell);
            }
         }
      }

      if(changes.selected && this.selected && !!this.cellInput &&
         (!this.viewsheet || !this.viewsheet.formatPainterMode))
      {
         this.editing = this.table.editing = true;
         this.startEditing();
      }

      // if the width of the column is 0 then remove the padding
      if(this.width < 3) {
         this.renderer.setStyle(this.elementRef.nativeElement, "padding", this.width + "px");
         this.showResizeZone = false;

         // disable borders so column can be hidden
         if(this.width < 1) {
            this.renderer.setStyle(this.elementRef.nativeElement, "border", "none");
         }
      }

      this.updateCellType();
   }

   isLinkedCell() {
      return this.cell.underline && this.numLinks > 0;
   }

   private updateCellInfo() {
      const nativeElement = this.elementRef.nativeElement;
      this.numLinks = 0;
      this.otext = this.cell.cellData as string;
      this.tableName = this.table.absoluteName;
      this.isEmbedded = (<any> this.table).embedded;
      this.enabled = this.table.enabled;
      this.hasFlyover = this.table.hasFlyover;

      if(this.cell.hyperlinks) {
         this.numLinks = this.cell.hyperlinks.length;
      }

      if(this.cell.vsFormatModel) {
         this.renderer.setStyle(nativeElement, "color", this.cell.vsFormatModel.foreground);
         this.alignItems = this.cell.vsFormatModel.alignItems;
         this.justifyContent = this.cell.vsFormatModel.justifyContent;
         this.formBgColor = GuiTool.getContrastColor(this.cell.vsFormatModel.foreground);
      }

      if(this.cell.rowSpan != 1) {
         this.renderer.setAttribute(nativeElement, "rowspan", this.cell.rowSpan + "");
      }
      else {
         this.renderer.removeAttribute(nativeElement, "rowspan");
      }

      if(this.cell.colSpan != 1 || this.displayColSpan != null) {
         const colSpan = this.displayColSpan != null ? this.displayColSpan : this.cell.colSpan;
         this.renderer.setAttribute(nativeElement, "colspan", colSpan + "");
      }
      else {
         this.renderer.removeAttribute(nativeElement, "colspan");
      }

      if(this.cell.vsFormatModel && this.cell.vsFormatModel.border && this.height > 0) {
         // border collapse accounts for 1 pixel. others need to be subtracted from the height.
         // otherwise the calc table header-column and detail cells will have different
         // heights due to the difference of height calculation for <table> and <td>
         const bottomWidth = Tool.getMarginSize(this.cell.vsFormatModel.border.bottom);
         const topWidth = Tool.getMarginSize(this.cell.vsFormatModel.border.top);

         if(this.table.objectType === "VSCalcTable" &&
            (bottomWidth === 0 || topWidth === 0) &&
            this.cell.row >= this.table.headerRowCount &&
            this.cell.col < this.table.headerColCount)
         {
            // handle edge case, lb-table on calc table doesn't collapse borders
            this.vBorderWidth = bottomWidth + topWidth;
         }
         else {
            let vWidth = (bottomWidth + topWidth) / 2;

            if(Tool.getBorderStyle(this.cell.vsFormatModel.border.bottom) == "double" ||
               Tool.getBorderStyle(this.cell.vsFormatModel.border.top) == "double")
            {
               vWidth = bottomWidth + topWidth - 1;
            }

            // account for no-border on one side. (26621)
            this.vBorderWidth = Math.max(0, vWidth);
         }

         this.hBorderWidth = Math.max(
            0, Tool.getMarginSize(this.cell.vsFormatModel.border.left) +
               Tool.getMarginSize(this.cell.vsFormatModel.border.right) - 1);
      }
      else {
         this.vBorderWidth = 0;
         this.hBorderWidth = 0;
      }
   }

   onEnter(event: MouseEvent): void {
      if(this.hasFlyover && !this.isFlyOnClick && this.enabled) {
         this.onFlyover.emit(event);
      }

      if(this.viewer || this.preview) {
         if(this.dataTip && !this.dataTipOnClick) {
            this.showDataTip(event);
         }
         else if(this.table.dataTip && !this.dataTipOnClick) {
            this.debounceService.debounce(DataTipService.DEBOUNCE_KEY, () => {
               this.zone.run(() => this.dataTipService.hideDataTip());
            }, 100, []);
         }
      }
   }

   @HostListener("contextmenu", ["$event"])
   onContextMenu(event: any) {
      this.zone.run(() => {
         this.onSelectCell.emit(event);
      });
   }

   // A finger that lands on a cell may be starting a scroll, so a touch selects the cell only
   // when it ends as a short press that has hardly moved.
   private static readonly TAP_MAX_MOVE = 10;
   private static readonly TAP_MAX_MS = 500;
   private touchStartInfo: {event: TouchEvent, x: number, y: number, time: number} = null;

   @HostListener("touchstart", ["$event"])
   onTouchStart(event: TouchEvent): void {
      const touch = event.touches?.[0];
      this.touchStartInfo = touch
         ? {event, x: touch.clientX, y: touch.clientY, time: Date.now()} : null;

      tapDebug("start touches=" + (event.touches?.length) + " x=" +
         Math.round(touch?.clientX) + " y=" + Math.round(touch?.clientY));

      if(TAP_DEBUG) {
         const once = (e: TouchEvent) => {
            const path = (e.composedPath?.() || []).slice(0, 7)
               .map((n: any) => (n.tagName || "?").toLowerCase()).join("<");
            tapDebug("DOC " + e.type + " cancelable=" + e.cancelable + " path=" + path +
               " inHost=" + this.elementRef.nativeElement.contains(e.target as Node));
            const host = this.elementRef.nativeElement as HTMLElement;
            const native = (ne: Event) => tapDebug("HOST native " + ne.type +
               " defaultPrevented=" + ne.defaultPrevented);
            host.addEventListener("touchend", native, {once: true});
            setTimeout(() => host.removeEventListener("touchend", native), 300);
            document.removeEventListener("touchend", once, true);
            document.removeEventListener("touchcancel", once, true);
         };
         document.addEventListener("touchend", once, true);
         document.addEventListener("touchcancel", once, true);
      }

      if(!touch) {
         this.onDown(event);
      }
   }

   @HostListener("touchend", ["$event"])
   onTouchEnd(event: TouchEvent): void {
      const start = this.touchStartInfo;
      this.touchStartInfo = null;
      const touch = event.changedTouches?.[0];

      if(start && touch) {
         tapDebug("end dx=" + Math.round(touch.clientX - start.x) + " dy=" +
            Math.round(touch.clientY - start.y) + " ms=" + (Date.now() - start.time) +
            " limit=" + VSTableCell.TAP_MAX_MOVE + "px/" + VSTableCell.TAP_MAX_MS + "ms");
      }
      else {
         tapDebug("end without start, start=" + !!start + " touch=" + !!touch);
      }

      if(start && touch &&
         Math.hypot(touch.clientX - start.x, touch.clientY - start.y) <=
            VSTableCell.TAP_MAX_MOVE &&
         Date.now() - start.time <= VSTableCell.TAP_MAX_MS)
      {
         this.onDown(start.event);
      }
   }

   @HostListener("touchcancel")
   onTouchCancel(): void {
      tapDebug("CANCEL");
      this.touchStartInfo = null;
   }

   @HostListener("click", ["$event"])
   onDown(event: MouseEvent|TouchEvent): void {
      tapDebug("onDown " + event.type + " table.selected=" + (this.table as any)?.selected);
      if(!(this.drillIcon && event.target === this.drillIcon.nativeElement
           || event instanceof MouseEvent && GuiTool.isMobileDevice()))
      {
         this.zone.run(() => {
            this.onSelectCell.emit(event);
         });
      }

      if(this.dataTipOnClick && this.dataTip && (this.viewer || this.preview) &&
         event instanceof MouseEvent)
      {
         const hasLinks = this.numLinks > 0;

         if(!hasLinks || event.ctrlKey || event.metaKey) {
            this.dataTipService.unfreeze();

            if(this.cell.bindingType != CellBindingInfo.BIND_TEXT &&
               this.cell.dataPath?.type != TableDataPathTypes.HEADER &&
               !this.cell.grandTotalHeaderCell)
            {
               this.dataTipService.showDataTip(
                  this.tableName, this.dataTip, event.clientX, event.clientY,
                  this.cell.row + "X" + this.cell.col, this.table.dataTipAlpha);
               this.changeDetectionRef.detectChanges();
            }

            setTimeout(() => this.dataTipService.freeze(), 0);
         }
      }
   }

   private startEditing(): void {
      setTimeout(() => {
         if(!!this.cellInput) {
            this.cellInput.nativeElement.focus();
         }
      }, 200);
   }

   @HostListener("dblclick", ["$event"])
   @HostListener("touchend", ["$event"])
   turnOnEditMode(event: MouseEvent): void {
      this.editing = this.table.editing = this.nameable;
      this.updateCellType();
   }

   get selectedOption(): any {
      let idx = -1;

      if(this.cell.options && this.cell.options.length > 0) {
         idx = this.cell.options.indexOf(<string> this.cell.cellData);

         if(idx < 0) {
            idx = this.cell.options.indexOf(<string> this.cell.cellLabel);
         }

         if(idx < 0 && !this.cell.cellData) {
            this.changeFormInput(this.cell.options[0]);
         }
      }

      return idx >= 0 ? this.cell.options[idx] : this.cell.cellData;
   }

   get isShowLinkedHeader(): boolean {
      if(this.numLinks == 0) {
         return false;
      }

      if(this.viewer || !this.editing) {
         return !this.isEmbedded || !this.selected;
      }

      return !this.selected;
   }

   get boundingClientRect(): ClientRect {
      return this.elementRef.nativeElement.getBoundingClientRect();
   }

   get nativeElement(): HTMLTableDataCellElement {
      return this.elementRef.nativeElement;
   }

   clickLink(event: MouseEvent): void {
      if(this.isShowLinkedHeader && (this.viewer || this.preview) && event.button === 0 &&
         !event.ctrlKey && !event.metaKey && !event.shiftKey)
      {
         event.preventDefault();

         this.onLinkClicked.emit({
            hyperlinks: this.cell.hyperlinks,
            xPos: event.clientX,
            yPos: event.clientY,
            numLinks: this.numLinks
         });
      }
   }

   changeColumnWidth(event: MouseEvent | TouchEvent): void {
      let pageX: number;

      if(!this.mobile && event instanceof MouseEvent) {
         let mouseEvent: MouseEvent = <MouseEvent> event;

         if(mouseEvent.button != 0) {
            return;
         }

         pageX = event.pageX;
      }
      else if(event instanceof TouchEvent) {
         pageX = (<TouchEvent> event).targetTouches[0].pageX;
      }

      event.stopPropagation();
      event.preventDefault();
      this.resizeColumn.emit(pageX);
   }

   changeRowHeight(event: MouseEvent): void {
      if(event.button != 0) {
         return;
      }

      if(this.editing && this.otext != this.cell.cellData) {
         this.changeCellText(null);
      }
      else {
         event.stopPropagation();
         event.preventDefault();
         this.resizeRow.emit(event.pageY);
      }
   }

   changeCellText(event: KeyboardEvent): void {
      if(event && event.keyCode !== 13) {
         return;
      }

      // avoid committing twice (from onenter and focusout)
      if(this.otext != this.cell.cellData) {
         this.rename.emit(this.otext = this.cell.cellData as string);
      }

      this.editing = this.table.editing = false;
      this.updateCellType();

      if(!!event && (event.keyCode === 13 || event.which === 13)) {
         this.focusNext.emit(event);
      }
   }

   updateDate(date: any): void {
      this.date = date;
      let newDate: Date = new Date(this.date.year, this.date.month - 1, this.date.day, 0, 0, 0, 0);
      this.formInputChanged.emit(newDate.getTime() + "");
   }

   changeFormInput(value: Object, editorType?: string): void {
      let ntext = value as string;

      if(!!editorType && editorType == ColumnOptionType.INTEGER) {
         ntext = Math.round(Number(ntext)) + "";
      }

      if(this.isEmbedded && !(this.preview || this.viewer)) {
         this.rename.emit(this.otext = ntext);
         return;
      }

      this.formInputChanged.emit(ntext);
   }

   openCalendar(event: MouseEvent): void {
      const options: DropdownOptions = {
         position: {x: event.pageX, y: event.pageY},
         contextmenu: false,
         closeOnOutsideClick: true,
         autoClose: false
      };

      this.dropdownRef = this.dropdownService.open(VSTableCellCalendar, options);
      const calendar: VSTableCellCalendar = this.dropdownRef.componentInstance;
      calendar.date = this.date;
      calendar.vizModern = !!this.table?.vizModern;
      calendar.vizDark = !!this.table?.vizDark;

      const sub = calendar.onDateChange.subscribe((date) => {
         sub.unsubscribe();

         if(!Tool.isEquals(date, this.date)) {
            this.updateDate(date);
         }

         this.dropdownRef.close();
         this.dropdownRef = null;
      });
   }

   // The image has to fit inside the cell's padding. A cell with padding of its own, as a
   // modern table's cells have, is padded by that, and its content box clips an overflowing
   // image (cell-padding-defined), so the image also leaves room for the cell's borders
   // (hBorderWidth, vBorderWidth, the same amounts the template takes off); without that the
   // last pixel column of a right-aligned check box was cut off. Any other cell, a classic
   // table's, keeps the stylesheet's default of 2px on each side and 1px above and below, does
   // not clip, and keeps the image size it always had. The same size is requested from the
   // server (presenter) and set on the img element.
   get presenterWidth(): number {
      const padding = this.cell.vsFormatModel?.padding;
      const horizontal = padding ? padding.left + padding.right + (this.hBorderWidth || 0) : 4;
      return Math.max(1, Math.floor(this.width - horizontal));
   }

   get presenterHeight(): number {
      const padding = this.cell.vsFormatModel?.padding;
      const vertical = padding ? padding.top + padding.bottom + (this.vBorderWidth || 0) : 2;
      return Math.max(1, Math.floor(this.height - vertical));
   }

   get presenter(): string {
      return this.linkUri + "vs/table/presenter/" +
         encodeURIComponent(this.tableName) + "/"
         + this.cell.row + "/" + this.cell.col
         + "/" + this.presenterWidth + "/" + this.presenterHeight + "/"
         + Tool.encodeURIPath(this.viewsheetClientService.runtimeId)
         // Force reload in case image changes.
         + "?" + this.table.genTime
         // The bitmap is requested at the device pixel ratio times the viewsheet zoom.
         + presenterScaleParam(presenterImageScale(this.scaleService?.getCurrentScale()));
   }

   get viewer(): boolean {
      return this.contextProvider.viewer;
   }

   get preview(): boolean {
      return this.contextProvider.preview;
   }

   get composer(): boolean {
      return this.contextProvider.composer;
   }

   get binding(): boolean {
      return this.contextProvider.binding;
   }

   get vsWizard(): boolean {
      return this.contextProvider.vsWizard;
   }

   get vsWizardPreview(): boolean {
      return this.contextProvider.vsWizardPreview;
   }

   get popComponentShow(): boolean {
      return (this.viewer || this.preview) &&
         this.popComponentService.isPopComponent(this.tableName) &&
         this.popComponentService.isPopComponentVisible(this.tableName);
   }

   /**
    * Show the cell data tip
    *
    * @param {MouseEvent} event the event that indicates where to show the datatip
    */
   private showDataTip(event: MouseEvent): void {
      this.debounceService.debounce(DataTipService.DEBOUNCE_KEY, () => {
         if(!this.dataTipService.isFrozen()) {
            this.dataTipService.hideDataTip();
         }

         //fix bug#38622 hide data tip when calc table cell is bound to text
         if(this.cell.bindingType == CellBindingInfo.BIND_TEXT ||
            this.cell.dataPath?.type == TableDataPathTypes.HEADER ||
            this.cell.grandTotalHeaderCell)
         {
            return;
         }

         this.dataTipService.showDataTip(
            this.tableName, this.dataTip, event.clientX, event.clientY,
            this.cell.row + "X" + this.cell.col, this.table.dataTipAlpha);

         this.changeDetectionRef.detectChanges();
      }, 100, []);
   }

   getCellHeight(px: boolean): string {
      return !px && this.safari ? "100%" : ((this.height - this.vBorderWidth) + "px");
   }

   /**
    * Modern look, crosstab header with a drill chip: the room its icon capsule needs, so the
    * label is cut with an ellipsis before the capsule instead of running under it. In a wide
    * column the room is kept at rest (the label never moves on hover); in a narrow column
    * (below NARROW_HEADER_ICON_WIDTH) the capsule is only on hover, so is the room, the same rule
    * as the sort icon. Null when there is nothing to reserve (classic look, no drill chip).
    */
   get capsuleRoom(): { rest: number, hover: number } {
      if(!this.table?.vizModern || !this.drillVisible) {
         return null;
      }

      const full = this.sortSpace === "none" ? CAPSULE_ROOM_ONE : CAPSULE_ROOM_TWO;
      const narrow = this.width < NARROW_HEADER_ICON_WIDTH;
      return { rest: narrow ? 2 : full, hover: full };
   }

   /** Modern look only (#84551): the drill chip is a keyboard-reachable, named control. */
   get a11yControls(): boolean {
      return !!this.table?.vizModern;
   }

   /** "Expand <value>" or "Collapse <value>" (a drill-down opens the level below). */
   get drillLabel(): string {
      if(!this.a11yControls) {
         return null;
      }

      const value = String(this.cell?.cellLabel ?? this.cell?.cellData ?? "").trim();
      return this.cell.drillOp === "+" ?
         controlName("_#(js:Expand {0})", "_#(js:Expand {0}, {1})", this.table, this.cell, value) :
         controlName("_#(js:Collapse {0})", "_#(js:Collapse {0}, {1})", this.table, this.cell, value);
   }

   onDrillKey(event: Event): void {
      if(!this.a11yControls) {
         return;
      }

      // the same action as the click; Space must not scroll the page
      event.preventDefault();
      this.drillClicked.emit();
   }

   /** Modern look only (#84551): a hyperlinked cell is a keyboard-reachable link. */
   get linkFocusable(): boolean {
      return this.a11yControls && this.isShowLinkedHeader && (this.viewer || this.preview);
   }

   /** The link's name is the cell's text. */
   get linkLabel(): string {
      return String(this.cell?.cellLabel ?? this.cell?.cellData ?? "").trim();
   }

   /**
    * Enter and Space open the link as a click does. A cell with one link follows it, one with
    * several shows its menu under the cell, taking focus and handing it back to the cell on Escape.
    */
   onLinkKey(event: KeyboardEvent): void {
      // a key on a nested control (the drill chip) is that control's, not the link's
      if(!this.linkFocusable || event.target !== event.currentTarget ||
         event.key !== "Enter" && event.key !== " " ||
         event.altKey || event.ctrlKey || event.metaKey || event.shiftKey)
      {
         return;
      }

      event.preventDefault();
      const returnFocus = event.currentTarget as HTMLElement;
      const rect = this.nativeElement.getBoundingClientRect();
      this.onLinkClicked.emit({
         hyperlinks: this.cell.hyperlinks,
         xPos: rect.left,
         yPos: rect.bottom,
         numLinks: this.numLinks,
         keyboardMenu: { returnFocus }
      });
   }

   get drillVisible(): boolean {
      if(this.cell.cellData == "" && this.table.cubeType != null) {
         return false;
      }

      return this.cell.drillOp && !this.cell.period && !this.vsWizard &&
         !this.vsWizardPreview && (!(<any> this.table)?.dateComparisonDefined ||
            !(<any> this.table)?.dateComparisonEnabled);
   }

   isValidDate(date: Date, cell: BaseTableCellModel): boolean {
      return date instanceof Date && !isNaN(date.getTime()) &&
         (XSchema.isDateType(cell.dataPath.dataType) || cell.dataPath.dataType == "Long" ||
         cell.editorType == ColumnOptionType.DATE);
   }
}


const spanRegistry = new WeakMap<object, { header: Map<string, SelectedSpan>, data: Map<string, SelectedSpan> }>();

export interface SelectedSpan {
   row: number;
   col: number;
   rs: number;
   cs: number;
}

function selectedSpans(table: object, header: boolean): Map<string, SelectedSpan> {
   let entry = spanRegistry.get(table);

   if(!entry) {
      entry = {header: new Map(), data: new Map()};
      spanRegistry.set(table, entry);
   }

   return header ? entry.header : entry.data;
}

/**
 * For a selected cell at (row, col) spanning rowSpan x colSpan, which sides face a cell that is
 * not in the selection map (row -> columns). spans lists the spanned cells seen so far, so a
 * position covered by a selected spanned cell counts as selected.
 */
export function selectionOutlineEdges(map: Map<number, number[]>, row: number, col: number,
                                      rowSpan: number = 1, colSpan: number = 1,
                                      spans?: Map<string, SelectedSpan>)
   : { top: boolean, right: boolean, bottom: boolean, left: boolean }
{
   const rs = rowSpan > 0 ? rowSpan : 1;
   const cs = colSpan > 0 ? colSpan : 1;
   const direct = (r: number, c: number) => !!map && !!map.get(r) && map.get(r).indexOf(c) >= 0;
   const has = (r: number, c: number) => {
      if(direct(r, c)) {
         return true;
      }

      if(spans) {
         for(const sp of spans.values()) {
            if(r >= sp.row && r < sp.row + sp.rs && c >= sp.col && c < sp.col + sp.cs &&
               direct(sp.row, sp.col))
            {
               return true;
            }
         }
      }

      return false;
   };
   const side = (rows: number[], cols: number[]) => !rows.every(r => cols.every(c => has(r, c)));
   const rowRange = Array.from({length: rs}, (_, i) => row + i);
   const colRange = Array.from({length: cs}, (_, i) => col + i);

   return {
      top: side([row - 1], colRange),
      bottom: side([row + rs], colRange),
      left: side(rowRange, [col - 1]),
      right: side(rowRange, [col + cs])
   };
}
