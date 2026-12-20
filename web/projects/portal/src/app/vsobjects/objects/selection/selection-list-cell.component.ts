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
   OnDestroy,
   OnInit,
   Output,
   SimpleChanges,
   ViewChild,
   Renderer2
} from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { DomSanitizer, SafeStyle } from "@angular/platform-browser";
import { DragEvent } from "../../../common/data/drag-event";
import { TableTransfer } from "../../../common/data/dnd-transfer";
import { GuiTool } from "../../../common/util/gui-tool";
import { Tool } from "../../../../../../shared/util/tool";
import { SelectionValue } from "../../../composer/data/vs/selection-value";
import { SelectionValueModel } from "../../model/selection-value-model";
import { VSFormatModel } from "../../model/vs-format-model";
import { VSSelectionBaseModel } from "../../model/vs-selection-base-model";
import { VSSelectionTreeModel } from "../../model/vs-selection-tree-model";
import { CellRegion } from "./cell-region";
import { MODE } from "./selection-tree-controller";
import { VSSelection } from "./vs-selection.component";
import { ComponentTool } from "../../../common/util/component-tool";
import { ContextProvider } from "../../context-provider.service";
import { SafeFontDirective } from "../../directives/safe-font.directive";
import { TooltipIfDirective } from "../../../widget/tooltip/tooltip-if.directive";
import { InteractableDirective } from "../../../widget/interact/interactable.directive";
import { NgClass } from "@angular/common";

@Component({
    selector: "selection-list-cell",
    templateUrl: "selection-list-cell.component.html",
    styleUrls: ["selection-list-cell.component.scss"],
    imports: [InteractableDirective, TooltipIfDirective, NgClass, SafeFontDirective]
})
export class SelectionListCell implements OnInit, OnChanges, OnDestroy {
   static INDENT_SIZE = 8;

   @Input() selectionValue: SelectionValueModel;
   @Input() indent: number = 4;
   @Input() measureMax: number;
   @Input() measureMin: number;
   @Input() measureRatio: number;
   @Input() cellWidth: number;
   @Input() barWidth: number;
   @Input() textWidth: number;
   @Input() minWidth: number;
   @Input() isEmbedded: boolean;
   @Input() scrollbarWidth: number;
   @Input() keyNav: boolean = false;
   @Input() maxMode: boolean = false;
   // the owning assembly's own mark (model.vizModern); the label ellipsis is modern-only
   @Input() vizModern: boolean = false;
   @Output() selectionStateChanged = new EventEmitter<any>();
   @Output() resizeCell = new EventEmitter<number>();
   @Output() resizeMeasures = new EventEmitter<{text: number, bar: number}>();
   @Output() resizeCellHeight = new EventEmitter<number>();
   @Output() regionClicked = new EventEmitter<{event: MouseEvent,
      region: CellRegion, selectionValue: SelectionValueModel}>();

   @ViewChild("cell") cell: ElementRef;

   CellRegion = CellRegion;
   cellFormat: VSFormatModel;
   measureTextFormat: VSFormatModel;
   measureBarFormat: VSFormatModel;
   measureNBarFormat: VSFormatModel;
   singleSelection: boolean = false;
   labelWidth: number;
   showText: boolean;
   _textWidth: number;
   textRight: number;
   public valuePadding = SelectionListCell.INDENT_SIZE;
   showBar: boolean;
   _barWidth: number;
   barX: number;
   barY: SafeStyle;
   barSize: number;
   barResizing: boolean = false;
   measureTextSelected: boolean = false;
   measureBarSelected: boolean = false;
   measureNBarSelected: boolean = false;
   labelSelected: boolean = false;
   resizeBorderHeight: number;
   resizeshow: boolean = false;
   bottomMargin: number = 0;
   nodeIndent: number;
   labelLeft: number = 18;
   measureTextHAlign: string;
   measureTextVAlign: string;
   isParentIDTree: boolean = false;
   quickSwitchAllowed: boolean = false;
   // raw label string; Angular's [innerHTML] binding sanitizes it (never bypass)
   htmlLabel: string;
   mobile: boolean = GuiTool.isMobileDevice();

   // Long-press state machine (mobile only).
   // A touch that lasts longer than longPressDuration (ms) is treated as an alt-click:
   // it toggles single/multi-select mode and selects the label, matching the quick-switch
   // button behavior.  touchTimeout holds the pending timer handle so it can be cancelled
   // on touchend/touchcancel before the threshold is reached.
   //
   // After the timer fires (longPressFired = true) the browser synthesizes a real click
   // event when the finger lifts.  suppressNextClick is set at that point so the
   // synthesized click is discarded by click(), toggleFolder(), or selectRegion() —
   // whichever handler the event reaches first — rather than triggering an unintended
   // selection.  Both flags are reset once the synthesized click is consumed or the
   // touch sequence is cancelled by the OS.
   private touchTimeout: any = null;
   private longPressDuration = 500;
   private suppressNextClick = false;
   private longPressFired = false;

   constructor(public vsSelectionComponent: VSSelection,
               private sanitization: DomSanitizer,
               private renderer: Renderer2,
               public contextProvider: ContextProvider,
               private modalService: NgbModal) {
   }

   ngOnInit(): void {
      this.updateModelInfo();
      this.setMeasureWidths();
      this.setTextWidths();
      this.setLabelHeight();
   }

   get vsWizard(): boolean {
      return this.contextProvider.vsWizard;
   }

   private updateModelInfo() {
      let model: VSSelectionBaseModel = this.vsSelectionComponent.model;
      this.cellFormat = this.vsSelectionComponent.controller.getCellFormat(this.selectionValue);
      this.nodeIndent = this.indent + this.selectionValue.level * SelectionListCell.INDENT_SIZE;

      if((<VSSelectionTreeModel>model).singleSelectionLevels != null && model.singleSelection
         && (<VSSelectionTreeModel>model).mode == MODE.COLUMN)
      {
         this.singleSelection = (<VSSelectionTreeModel>model).singleSelectionLevels
            .indexOf(this.selectionValue.level) != -1;
      }
      else {
         this.singleSelection = model.singleSelection;
      }

      this.showText = model.showText && model.measure != null;
      this.showBar = model.showBar && model.measure != null;
      this.measureTextFormat = model.measureFormats["Measure Text" + this.selectionValue.level];
      this.measureBarFormat = model.measureFormats["Measure Bar" + this.selectionValue.level];
      this.measureNBarFormat = model.measureFormats["Measure Bar(-)" + this.selectionValue.level];
      this.bottomMargin = this.cellFormat ? Tool.getMarginSize(this.cellFormat.border.top) : 0;
      this.measureTextHAlign = GuiTool.getFlexHAlign(this.measureTextFormat.hAlign);
      this.measureTextVAlign = GuiTool.getFlexVAlign(this.measureTextFormat.vAlign);
      this.isParentIDTree = model.objectType === "VSSelectionTree" && (<VSSelectionTreeModel> model).mode == MODE.ID;
      this.quickSwitchAllowed = model.quickSwitchAllowed &&
         (model.objectType === "VSSelectionList" || model.objectType === "VSSelectionTree")
         && (this.contextProvider.viewer || this.contextProvider.preview);

      switch(this.measureTextFormat.vAlign) {
      case "top":
         this.barY = this.sanitization.bypassSecurityTrustStyle("2px");
         break;
      case "bottom":
         this.barY = this.sanitization.bypassSecurityTrustStyle("calc(100% - 1em - 1px)");
         break;
      default:
         this.barY = this.sanitization.bypassSecurityTrustStyle("calc(50% - 1em / 2)");
         break;
      }

      this.htmlLabel = this.isHTML(this.selectionValue.label) ?
         this.selectionValue.label : null;
   }

   ngOnDestroy(): void {
      this.cancelLongPress();
      this.vsSelectionComponent.clearQuickSwitchHoverIfOwner(this.cell?.nativeElement ?? null);
   }

   ngOnChanges(changes: SimpleChanges) {
      this.updateModelInfo();
      this.setMeasureWidths();
      this.setTextWidths();
      this.setLabelHeight();
   }

   @Input() set selectedCells(cells: Map<string, Map<number, boolean>>) {
      let identifier: string = this.vsSelectionComponent.getIdentifier(this.selectionValue);

      if(cells && cells.has(identifier)) {
         let cellMap: Map<number, boolean> = cells.get(identifier);
         this.labelSelected = cellMap.get(CellRegion.LABEL);
         this.measureTextSelected = cellMap.get(CellRegion.MEASURE_TEXT);
         this.measureBarSelected = cellMap.get(CellRegion.MEASURE_BAR);
         this.measureNBarSelected = cellMap.get(CellRegion.MEASURE_N_BAR);

         // Focus for Section 508 -- for screen readers. Not in the modern dropdown: its header keeps
         // focus (combobox) and names this cell with aria-activedescendant, see ddKeyActive.
         if(this.keyNav && this.cell && !this.vsSelectionComponent.ddModern) {
            this.cell.nativeElement.focus();
         }
      }
      else {
         this.labelSelected = false;
         this.measureTextSelected = false;
         this.measureBarSelected = false;
         this.measureNBarSelected = false;
      }
   }

   // return the selection box class
   getIconClass(): string {
      let icon: string;

      if(this.selectionValue == null) {
         return null;
      }
      else if(this.selectionValue.others) {
         icon = this.singleSelection ? "select-other-circle-icon" : "select-other-icon icon-size1";
      }
      else if(this.selectionValue.more) {
         icon = "chevron-circle-arrow-right-icon icon-size1";
      }
      else {
         let state: number = this.selectionValue.state & SelectionValue.DISPLAY_STATES;

         switch(state) {
         case SelectionValue.STATE_SELECTED:
         case SelectionValue.STATE_SELECTED | SelectionValue.STATE_INCLUDED:
            icon = this.singleSelection ? "selected-auto-circle-icon icon-size1" : "selected-icon icon-size1";
            break;
         case SelectionValue.STATE_SELECTED | SelectionValue.STATE_EXCLUDED:
            icon = this.singleSelection ? "selected-auto-circle-icon icon-size1 icon-disabled" :
               "selected-icon icon-size1 icon-disabled";
            break;
         case SelectionValue.STATE_INCLUDED:
            icon = this.singleSelection ? "select-empty-circle-icon icon-size1" :
               "selected-auto-icon icon-size1";
            break;
         case SelectionValue.STATE_EXCLUDED:
            icon = this.singleSelection ? "select-excluded-circle-icon icon-size1" :
               "select-excluded-icon icon-size1";
            break;
         default:
            icon = this.singleSelection ? "select-empty-circle-icon icon-size1" :
               "select-empty-icon icon-size1";
            break;
         }
      }

      return icon;
   }

   clickLabel(event: MouseEvent) {
      // toggle checkbox on label if in viewer
      if(this.contextProvider.viewer || this.contextProvider.preview) {
         this.click(event);
      }
   }

   get toggleEnabled(): boolean {
      return this.contextProvider.viewer || this.contextProvider.preview;
   }

   getCellTooltip(): string {
      if(this.toggleEnabled) {
         return "_#(js:viewer.viewsheet.selection.toggleStyle)";
      }
      else {
         return "";
      }
   }

   /**
    * Handles a click on the selection cell icon or the quick-switch button.
    *
    * @param event    The originating mouse event.
    * @param switching When `true`, the click comes from the quick-switch button (or a mobile
    *   long-press). The selection mode is toggled (single ↔ multi) and the clicked cell's label
    *   is selected as the new anchor — identical to alt-click — but {@link selectRegion} is not
    *   called so keyboard-navigation focus is not shifted to this cell.
    */
   click(event: MouseEvent, switching?: boolean) {
      if(event.button != 0 || this.contextProvider.vsWizard) {
         return;
      }

      // After a long-press fires the switching path, mobile browsers emit a real click event
      // when the finger lifts. Suppress that click so it does not also select the item.
      if(!switching && this.suppressNextClick) {
         this.suppressNextClick = false;
         this.longPressFired = false;
         // Prevent the event from bubbling to the label-container's (click) handler,
         // which would otherwise call selectRegion() for this already-suppressed click.
         event.stopPropagation();
         return;
      }

      let toggleAll = false;
      let toggle = false;

      if(this.toggleEnabled) {
         if(switching) {
            // Prevents the button click from bubbling up to clickLabel. No-op for the
            // synthetic MouseEvent produced by the long-press path, which is harmless.
            event.stopPropagation();
            if(this.isParentIDTree) {
               toggleAll = true;
            }
            else {
               toggle = true;
            }

            // Emit the mode-switch (also selects the clicked label as the anchor).
            // Return early so selectRegion is not called and keyboard focus does not shift.
            this.selectionStateChanged.emit({ toggle, toggleAll });
            return;
         }
         else if(event.altKey) {
            if(event.shiftKey || this.isParentIDTree) {
               toggleAll = true;
            }
            else {
               toggle = true;
            }
         }
      }

      this.selectionStateChanged.emit({ toggle, toggleAll });

      // optimistically flip the overlay icon after alt+click, matching onQuickSwitchClick
      if(this.quickSwitchAllowed && (toggle || toggleAll)) {
         this.vsSelectionComponent.setQuickSwitchHover(
            this.cell?.nativeElement ?? null,
            !this.singleSelection,
            () => this.click(new MouseEvent("click"), true)
         );
      }

      this.selectRegion(event, CellRegion.LABEL);
   }

   /**
    * Starts a long-press timer on touch. After {@link longPressDuration} ms the selection mode
    * is toggled (single ↔ multi) via the switching path, identical to alt-click. Only active
    * in max mode on mobile — in non-max mode the component header tap opens max mode first.
    */
   onTouchStart(event: TouchEvent): void {
      if(!event.touches.length || !this.toggleEnabled) {
         return;
      }

      // On mobile, cells can only be interacted with in max mode.
      // In non-max mode a tap on the header opens max mode first.
      if(this.mobile && !this.maxMode) {
         return;
      }

      // Clear any stale flags left over from a previous press sequence.
      this.longPressFired = false;
      this.suppressNextClick = false;

      this.touchTimeout = setTimeout(() => {
         this.longPressFired = true;
         // Tell click() to suppress the real browser click that fires when the finger lifts.
         this.suppressNextClick = true;
         // Route through the switching path so behavior matches the quick-switch button:
         // the mode is toggled and the label is selected, but region focus does not shift.
         this.click(new MouseEvent("click"), true);
      }, this.longPressDuration);
   }

   /** Cancels the long-press timer when the finger is lifted before the threshold. */
   onTouchEnd(): void {
      this.cancelLongPress();
   }

   /** Cancels the long-press timer when the touch point moves (scroll or drag intent). */
   onTouchMove(): void {
      this.cancelLongPress();
   }

   /** Cancels the long-press timer when the touch is interrupted by the system. */
   onTouchCancel(): void {
      if(this.longPressFired) {
         // The OS interrupted the touch sequence after our long-press fired.
         // The browser will not synthesize a click event, so reset the suppression
         // flag that would otherwise persist until the next touch sequence.
         this.suppressNextClick = false;
         this.longPressFired = false;
      }

      this.cancelLongPress();
   }

   onMouseEnter(): void {
      if(!this.quickSwitchAllowed) {
         this.vsSelectionComponent.setQuickSwitchHover(null, false, null);
         return;
      }

      this.vsSelectionComponent.setQuickSwitchHover(
         this.cell?.nativeElement ?? null,
         this.singleSelection,
         () => this.click(new MouseEvent("click"), true)
      );
   }

   onMouseLeave(event: MouseEvent): void {
      const retain = this.vsSelectionComponent.isQuickSwitchRetainTarget(event.relatedTarget as Node | null);

      if(retain) {
         return;
      }

      this.vsSelectionComponent.setQuickSwitchHover(null, false, null);
   }

   private cancelLongPress(): void {
      clearTimeout(this.touchTimeout);
      this.touchTimeout = null;
   }

   // toggle tree node expanded status
   toggleFolder(event: MouseEvent) {
      event.stopPropagation();

      // If a long-press just fired the mode-switch on this cell, the browser synthesizes a
      // click that lands on the tree toggle icon (the element being touched). The click should
      // not also open or close the folder. Reset the stale suppression flag here because
      // this handler does not call click(), so suppressNextClick would otherwise persist
      // until the next touch sequence and wrongly suppress a subsequent mouse click.
      if(this.longPressFired) {
         this.longPressFired = false;
         this.suppressNextClick = false;
         return;
      }

      this.vsSelectionComponent.controller.toggleNode(this.selectionValue);
      this.vsSelectionComponent.folderToggled();
   }

   // tree toggle icon
   getTreeIconClass(): string {
      if(this.vsSelectionComponent.controller.isNodeOpen(this.selectionValue)) {
         return "minus-box-outline-icon icon-size1";
      }
      else {
         return "plus-box-outline-icon icon-size1";
      }
   }

   isFolder(): boolean {
      return this.selectionValue && "selectionList" in this.selectionValue;
   }

   get isList(): boolean {
      return this.vsSelectionComponent.model.objectType === "VSSelectionList";
   }

   onDragStart(event: DragEvent): void {
      if(this.isEmbedded) {
         return;
      }

      const idx = this.selectionValue.level;
      const assemblyName = this.vsSelectionComponent.getAssemblyName();
      let transferData: TableTransfer = new TableTransfer("details", idx, assemblyName);
      transferData.objectType = "vsselection";

      Tool.setTransferData(event.dataTransfer,
         {
            dragName: ["tableBinding"],
            dragSource: transferData
         });

      event.stopPropagation();
   }

   onResizeCellHeightStart(): void {
      if(this.cellFormat.wrapping.wordWrap == "break-word") {
         ComponentTool.showMessageDialog(this.modalService, "_#(js:Error)",
             "_#(js:common.viewsheet.selectionListAndTree.cannotResizeWrapCell)");
      }
      else {
         this.resizeshow = true;
         this.resizeBorderHeight = this.vsSelectionComponent.cellHeight;
      }
   }

   onResizeCellHeight(event: any): void {
      if(this.cellFormat.wrapping.wordWrap == "break-word") {
         return;
      }

      this.resizeBorderHeight += event.deltaRect.bottom;
      this.renderer.setStyle(this.cell.nativeElement, "height", this.resizeBorderHeight + "px");
   }

   onResizeCellHeightEnd(): void {
      if(this.cellFormat.wrapping.wordWrap == "break-word") {
         return;
      }

      this.resizeshow = false;
      this.vsSelectionComponent.model.cellHeight = this.resizeBorderHeight;
      this.vsSelectionComponent.updateCellHeight();
      this.setLabelHeight();
   }

   private setLabelHeight(): void {
      if(!this.cellFormat || this.cellFormat.wrapping.whiteSpace == "nowrap") {
         return;
      }

      const maxLines: number = this.selectionValue.maxLines || 1;
      const labelLength: number = GuiTool.measureText(this.selectionValue.label,
                                                      this.cellFormat.font);
      const lines: number = Math.ceil(labelLength / this.labelWidth);
   }

   onResizeMeasuresMove(event: any, region: number): void {
      if(region === CellRegion.MEASURE_BAR) {
         this.barResizing = true;
         this._barWidth -= event.deltaRect.left;
         this.barX -= event.deltaRect.left;
      }
      else if(region === CellRegion.MEASURE_TEXT) {
         this._textWidth -= event.deltaRect.left;
      }
   }

   onResizeMeasuresEnd(): void {
      this.barResizing = false;
      const maxBarWidth = this.cellWidth - this.labelLeft;
      this._barWidth = (this._barWidth < 0) ? Math.ceil(this.cellWidth * 0.05) :
                          (this._barWidth > maxBarWidth) ? maxBarWidth : this._barWidth;

      const maxTextWidth = maxBarWidth - this._barWidth;
      this._textWidth = (this._textWidth < this.minWidth) ? this.minWidth :
                           (this._textWidth > maxTextWidth) ? maxTextWidth : this._textWidth;

      this.resizeMeasures.emit({text: this._textWidth, bar: this._barWidth});
   }

   selectRegion(event: MouseEvent, region: CellRegion): void {
      // Guard against a synthesized click that fires after a mobile long-press when
      // the click lands directly on this element (e.g. label-container padding, measure
      // text, or bar) without first passing through click() or toggleFolder(), which
      // would have already cleared the flag. Also clears suppressNextClick so it does
      // not persist and wrongly suppress the next real mouse click.
      if(this.longPressFired) {
         this.longPressFired = false;
         this.suppressNextClick = false;
         return;
      }

      if(region == null) {
         region = (this.selectionValue.measureValue < 0) ? CellRegion.MEASURE_N_BAR
            : CellRegion.MEASURE_BAR;
      }

      this.regionClicked.emit({event: event, region: region, selectionValue: this.selectionValue});
   }

   setMenuCell(event: MouseEvent): void {
      this.vsSelectionComponent.model.contextMenuCell = this.selectionValue;
      // right click on cell in viewer should select cell to enable  cell level context menu
      this.selectRegion(event, CellRegion.LABEL);
   }

   private setMeasureWidths(): void {
      this._barWidth = (this.barWidth <= 0 && this.showBar) ? Math.ceil(this.cellWidth / 4) : this.barWidth;
      this._barWidth = Math.min(this.cellWidth, this._barWidth);
      const gap: number = 2;
      const barWidth: number = this._barWidth - gap * 2;
      let innerBarWidth: number = 0;

      if(this.measureMin == this.measureMax) {
         innerBarWidth = barWidth;
      }
      else if(this.measureMax > 0 && this.selectionValue.measureValue < 0) {
         const negativew = -this.measureMin * barWidth / (this.measureMax - this.measureMin);
         innerBarWidth = this.selectionValue.measureValue * negativew;
      }
      else {
         innerBarWidth = this.selectionValue.measureValue * barWidth;
      }

      if(this.measureMin >= 0) {
         this.barX = 0;
         this.barSize = innerBarWidth;
      }
      // has negative and positive
      else if(this.measureMax > 0) {
         const zero = barWidth * -this.measureMin / (this.measureMax - this.measureMin);

         // negative bar
         if(innerBarWidth < 0) {
            this.barSize = -innerBarWidth;
            this.barX = zero + innerBarWidth;
         }
         // positive bar
         else {
            this.barSize = innerBarWidth;
            this.barX = zero;
         }
      }
      // only negative
      else {
         this.barX = barWidth + innerBarWidth;
         this.barSize = -innerBarWidth;
      }

      if(isNaN(this.barSize)) {
         this.barSize = 0;
      }

      this.barX += gap;
   }

   private setTextWidths(): void {
      const textArea = Math.max(0, this.cellWidth - this._barWidth - this.labelLeft -
         this.nodeIndent);
      this._textWidth = (this.textWidth < 0) ?
                           Math.ceil(textArea * this.measureRatio) : this.textWidth;
      this._textWidth = Math.min(this.cellWidth - this._barWidth, this._textWidth);
      this.textRight = this._barWidth;

      if(this.showText) {
         const minimumWidth: number = this.selectionValue.measureLabel  && this.measureTextFormat
            ? Math.ceil(GuiTool.measureText(this.selectionValue.measureLabel,
                                            this.measureTextFormat.font)) + this.valuePadding
            : 0;
         this._textWidth = Math.max(this._textWidth, minimumWidth);
      }

      this.labelWidth = Math.max(0, textArea - this._textWidth);
   }

   get ariaExpanded(): boolean {
      return this.isList || !this.isFolder() ? null :
         !!this.vsSelectionComponent.controller.isNodeOpen(this.selectionValue);
   }

   /**
    * The modern dropdown's active cell: the header keeps focus while the arrow keys move through the
    * open panel, so the cell is marked with a ring instead of taking focus.
    */
   get ddKeyActive(): boolean {
      return !!this.vsSelectionComponent.ddModern && this.keyNav && !!this.labelSelected;
   }

   // an excluded value that is not selected (a selected one keeps its selected look); the modern
   // look dims its label, see selection-list-cell.component.scss
   get isExcluded(): boolean {
      return !this.selectionValue.others && !this.selectionValue.more &&
         (this.selectionValue.state & SelectionValue.DISPLAY_STATES) ===
            SelectionValue.STATE_EXCLUDED;
   }

   get ariaSelected(): boolean {
      let state: number = this.selectionValue.state & SelectionValue.DISPLAY_STATES;

      switch(state) {
      case SelectionValue.STATE_SELECTED:
      case SelectionValue.STATE_SELECTED | SelectionValue.STATE_INCLUDED:
      case SelectionValue.STATE_SELECTED | SelectionValue.STATE_EXCLUDED:
         return true;
      case SelectionValue.STATE_INCLUDED:
      case SelectionValue.STATE_EXCLUDED:
      default:
         return false;
      }
   }

   /**
    * Keyboard operation of the owning list (modern viewer): the cell with the list's tab stop has
    * tabindex 0, the others -1 and a disabled list has none. Classic keeps -1.
    */
   get tabIndex(): number {
      return this.vsSelectionComponent.cellTabIndex ? this.vsSelectionComponent.cellTabIndex(this.selectionValue) : -1;
   }

   get kbRoving(): boolean {
      return !!this.vsSelectionComponent.kbRoving;
   }

   /** A keyboard list is a listbox of options, a tree a tree of treeitems; otherwise as before. */
   get cellRole(): string {
      if(!this.kbRoving) {
         return "listitem";
      }

      return this.isList ? "option" : "treeitem";
   }

   /** Space or Enter on the focused cell: exactly a click on it, unmodified. */
   activate(): void {
      this.click(new MouseEvent("click"));
   }

   startResize(event: MouseEvent) {
      this.vsSelectionComponent.startResize(event);
   }

   get height(): string {
      return this.cellFormat.wrapping.wordWrap == "break-word" ?
         "auto" : this.vsSelectionComponent.cellHeight + "px";
   }

   isHTML(str: string) {
      const doc = new DOMParser().parseFromString(str, "text/html");
      return Array.from(doc.body.childNodes).some(node => node.nodeType === 1);
   }

}
