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
   NgZone,
   OnChanges,
   OnInit,
   OnDestroy,
   Output,
   Renderer2,
   SimpleChanges,
   ViewChild
} from "@angular/core";
import { Subscription } from "rxjs";
import { Tool } from "../../../../../../shared/util/tool";
import { AssemblyActionGroup } from "../../../common/action/assembly-action-group";
import { DragEvent } from "../../../common/data/drag-event";
import { ComponentTool } from "../../../common/util/component-tool";
import { DataPathConstants } from "../../../common/util/data-path-constants";
import { GuiTool } from "../../../common/util/gui-tool";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { GetVSObjectModelEvent } from "../../../vsview/event/get-vs-object-model-event";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { DebounceService } from "../../../widget/services/debounce.service";
import { ModelService } from "../../../widget/services/model.service";
import { DialogService } from "../../../widget/slide-out/dialog-service.service";
import { RangeSliderActions } from "../../action/range-slider-actions";
import { ContextProvider } from "../../context-provider.service";
import { RangeSliderEditDialog, TIME_BASE_DATE, TIME_OF_DAY_INCREMENT }
   from "../../dialog/range-slider-edit-dialog.component";
import { RangeSliderPropertyDialog } from "../../dialog/range-slider-property-dialog.component";
import { ApplySelectionListEvent } from "../../event/apply-selection-list-event";
import { ChangeVSObjectTextEvent } from "../../event/change-vs-object-text-event";
import { HideTimeSliderEvent } from "../../event/hide-time-slider-event";
import { MaxObjectEvent } from "../../event/table/max-object-event";
import { VSObjectEvent } from "../../event/vs-object-event";
import { RangeSliderPropertyDialogModel } from "../../model/range-slider-property-dialog-model";
import { VSRangeSliderModel } from "../../model/vs-range-slider-model";
import { TablePadding } from "../../model/vs-object-model";
import { CheckFormDataService } from "../../util/check-form-data.service";
import { VSUtil } from "../../util/vs-util";
import { NavigationComponent } from "../abstract-nav-component";
import { AdhocFilterService } from "../data-tip/adhoc-filter.service";
import { DataTipService } from "../data-tip/data-tip.service";
import { MiniMenu } from "../mini-toolbar/mini-menu.component";
import { NavigationKeys } from "../navigation-keys";
import { FocusRegions } from "../selection/vs-selection.component";
import { SlideOutOptions } from "../../../widget/slide-out/slide-out-options";
import { GlobalSubmitService } from "../../util/global-submit.service";
import { XSchema } from "../../../common/data/xschema";
import { TooltipDirective } from "../../../widget/tooltip/tooltip.directive";
import { InteractableDirective } from "../../../widget/interact/interactable.directive";
import { DefaultFocusDirective } from "../../../widget/directive/default-focus.directive";
import { FormsModule } from "@angular/forms";
import { TooltipIfDirective } from "../../../widget/tooltip/tooltip-if.directive";
import { CollapseToggleButton } from "../selection/collapse-toggle-button.component";

import { SafeFontDirective } from "../../directives/safe-font.directive";
import { VSPopComponentDirective } from "../data-tip/vs-pop-component.directive";
import { VSDataTipDirective } from "../data-tip/vs-data-tip.directive";

const RANGESLIDER_PROPERTY_URI: string = "composer/vs/range-slider-property-dialog-model/";
const URI_UPDATE_TITLE_RATIO: string = "/events/composer/viewsheet/currentSelection/titleRatio/";
const RANGE_SLIDER_MAX_MODE_URL: string = "/events/vs/assembly/max-mode/toggle";
enum Handle { Left, Middle, Right, None }
let nextInstanceId: number = 0;

@Component({
    selector: "vs-range-slider",
    templateUrl: "vs-range-slider.component.html",
    styleUrls: ["vs-range-slider.component.scss"],
    imports: [VSDataTipDirective, VSPopComponentDirective, SafeFontDirective, CollapseToggleButton, MiniMenu, TooltipIfDirective, FormsModule, DefaultFocusDirective, InteractableDirective, TooltipDirective]
})
export class VSRangeSlider extends NavigationComponent<VSRangeSliderModel>
   implements OnInit, OnDestroy, OnChanges
{
   @Input() selected: boolean = false;
   @Input() viewsheetScale: number = 1;
   @Output() sliderChanged = new EventEmitter();
   @Output() removeChild = new EventEmitter();
   @Input() container: Element;
   @Output() public maxModeChange = new EventEmitter<{assembly: string, maxMode: boolean}>();
   @ViewChild("leftHandle") leftHandle: ElementRef;
   @ViewChild("rightHandle") rightHandle: ElementRef;
   @ViewChild("middleHandle") middleHandle: ElementRef;
   @ViewChild("rangeSliderContainer") rangeSliderContainer: ElementRef;
   @ViewChild("menu", { read: ElementRef }) miniMenu: ElementRef;
   @ViewChild("menu") miniMenuComponent: MiniMenu;
   @ViewChild("collapseButton", { read: ElementRef }) collapseButtonRef: ElementRef;
   handleType = Handle; // for template
   ticks: number[] = [];
   sliderTop: number;
   headerBorderBottomColor: string;
   headerSeparatorBorderColor: string;
   readonly tickOffset: number = 5;
   readonly isMobile: boolean = GuiTool.isMobileDevice();

   // Cached computed values — updated in ngOnChanges (model change) and at mutation sites
   minLabel: string = "";
   maxLabel: string = "";
   bodyHeight: number = 0;
   currentLabel: string = "";
   containerLabel: string = "";

   mouseHandle: Handle = Handle.None;
   private startingXPosition: number;
   private _isMouseDown: boolean = false;
   private _actions: RangeSliderActions;
   private actionSubscription: Subscription;
   private adhocFilterListener: () => any;
   private textSize: number = 0;
   private startingLeftSliderPosition: number = 0;
   private startingRightSliderPosition: number = 0;
   public editingTitle: boolean = false;

   // Positions on handles from the left
   private _leftHandlePosition: number;
   private _rightHandlePosition: number;

   private timeHandleClicked: number = 0;
   private clickTime: number = 200;
   private startingSelectStart: number;
   private startingSelectEnd: number;
   // a range change by a drag or a pending key send, the labels/values it was made on, and the
   // server range of a refresh during the change
   private keyPending: boolean = false;
   private keyStartRange: {start: number, end: number};
   private changeLabels: string[];
   private changeValues: string[];
   private refreshedRange: {start: number, end: number};
   private removeDragListeners: () => void;
   // unique per instance, another slider with the same name must not cancel this one's send
   private readonly applyDebounceKey: string = `VSRangeSlider.ApplyEvent.${nextInstanceId++}`;

   get mobilePadding(): number {
      return this.hasMobilePadding ? 10 : 0;
   }

   get leftHandlePosition(): number {
      return this._leftHandlePosition - this.mobilePadding;
   }

   get rightHandlePosition(): number {
      return this._rightHandlePosition - this.mobilePadding;
   }

   get hasMobilePadding(): boolean {
      return this.context.viewer && this.isMobile;
   }

   // Offset cause by the handle image (should usually be half the the image)
   pointerOffset: number = 4;

   // Width of the selected portion of the range
   rangeLineWidth: number;

   // Width between each label/tick with respect to current width
   widthBetweenTicks: number;

   // To reduce number of visible ticks. Value came from vs html may change later.
   minWidthBetweenTicks: number;

   // show toolbar if in a selection container or used as an adhoc filter
   showToolbar: boolean = false;

   // For focusing on mini menu
   menuFocus: number = FocusRegions.NONE;
   miniMenuDropdownOpen: boolean = false;
   keyNav: boolean = false;
   FocusRegions = FocusRegions;
   _unappliedSelections: {start: number, end: number};
   private submitSubscription: Subscription;

   constructor(protected viewsheetClient: ViewsheetClientService,
               private formDataService: CheckFormDataService,
               private renderer: Renderer2,
               private elementRef: ElementRef,
               private modelService: ModelService,
               private modalService: DialogService,
               private adhocFilterService: AdhocFilterService,
               private zone: NgZone,
               protected context: ContextProvider,
               protected dataTipService: DataTipService,
               private debounceService: DebounceService,
               private dropdownService: FixedDropdownService,
               private globalSubmitService: GlobalSubmitService)
   {
      super(viewsheetClient, zone, context, dataTipService);
   }

   ngOnInit() {
      if(!!this.globalSubmitService) {
         this.submitSubscription = this.globalSubmitService.globalSubmit()
            .subscribe(eventSource => {
               if(!this.model.submitOnChange) {
                  if(!!this._unappliedSelections) {
                     this.updateSelections0(this._unappliedSelections.start,
                        this._unappliedSelections.end, eventSource);
                  }
               }
            });
      }
   }

   @Input()
   set model(model: VSRangeSliderModel) {
      let rebase: boolean = false;

      // a refresh during a range change keeps the changed range until it's applied
      if(this.isChangingRange() && this._model && model && model !== this._model) {
         if(Tool.isEquals(this.changeLabels, model.labels) &&
            Tool.isEquals(this.changeValues, model.values))
         {
            this.refreshedRange = {start: model.selectStart, end: model.selectEnd};
            model.selectStart = this._model.selectStart;
            model.selectEnd = this._model.selectEnd;
         }
         else {
            // the changed indexes don't apply to different labels, continue from the refresh
            rebase = true;
         }
      }

      this._model = model;

      if(rebase) {
         this.rebaseRangeChange();
      }

      this.setTopPositions();

      if(!this.adhocFilterListener && this._model.adhocFilter && !this._model.container) {
         this.adhocFilterListener = () => {};
         this.adhocFilterListener = this.adhocFilterService.showFilter(
            this.elementRef, this._model.absoluteName, () => this.adhocFilterListener = null,
            () => !this.model.maxMode);
      }

      this.showToolbar = model.adhocFilter ||
         (model.container && model.containerType === "VSSelectionContainer");

      this.headerBorderBottomColor = this.model?.titleFormat?.border?.bottom ?
         this.model.titleFormat.border.bottom.split(" ")[2] : "#c0c0c0";
      this.headerSeparatorBorderColor = "#c0c0c0";

      // there is no setting for the border color of the separator so just use the border color
      // of the first border that's not null
      const borders = [this.model?.titleFormat?.border?.left,
         this.model?.titleFormat?.border?.right,
         this.model?.titleFormat?.border?.top,
         this.model?.titleFormat?.border?.bottom];

      for(let border of borders) {
         if(!border) {
            continue;
         }

         this.headerSeparatorBorderColor = border.split(" ")[2];
         break;
      }
   }

   get model(): VSRangeSliderModel {
      return this._model;
   }

   @Input()
   set actions(value: RangeSliderActions) {
      if(this.actionSubscription) {
         this.actionSubscription.unsubscribe();
         this.actionSubscription = null;
      }

      this._actions = value;

      if(value) {
         this.actionSubscription = value.onAssemblyActionEvent.subscribe((event) => {
            switch(event.id) {
            case "range-slider open-max-mode":
            case "range-slider close-max-mode":
               this.toggleMaxMode();
               break;
            case "range-slider unselect":
               this.updateSelections();
               break;
            case "range-slider viewer-remove-from-container":
               this.removeChild.emit();
               break;
            case "range-slider viewer-advanced-pane":
               this.showAdvancedPaneDialog();
               break;
            case "range-slider edit-range":
               this.showRangeSliderEditDialog();
               break;
            case "menu actions":
               VSUtil.showDropdownMenus(event.event, this._actions ? this._actions.menuActions : [],
                  this.dropdownService, undefined, false, this.model.vizModern);
               break;
            case "more actions":
               VSUtil.showDropdownMenus(event.event, this._actions ? this._actions.getMoreActions() : [],
                  this.dropdownService, undefined, false, this.model.vizModern);
               break;
            }
         });
      }
   }

   get actions(): RangeSliderActions {
      if(this.mobileDevice) {
         return null;
      }

      return this._actions;
   }

   set isMouseDown(value: boolean) {
      if(value) {
         this.startingLeftSliderPosition = this.model.selectStart;
         this.startingRightSliderPosition = this.model.selectEnd;
      }
      else {
         this.startingLeftSliderPosition = 0;
         this.startingRightSliderPosition = 0;
      }

      this._isMouseDown = value;
   }

   get isMouseDown(): boolean {
      return this._isMouseDown;
   }

   ngOnDestroy(): void {
      super.ngOnDestroy();
      this.endDragListeners();

      this.debounceService.cancel(this.applyDebounceKey);

      if(this.actionSubscription) {
         this.actionSubscription.unsubscribe();
         this.actionSubscription = null;
      }

      if(this.adhocFilterListener) {
         this.adhocFilterListener();
         this.adhocFilterListener = null;
      }
   }

   ngOnChanges(changes: SimpleChanges) {
      // don't move the handles during a range change, they're recalculated when it ends
      if(!this.isChangingRange()) {
         this.calculatePositions();
      }

      if(changes["selected"] && !this.selected) {
         this.editingTitle = false;
      }
   }

   private isChangingRange(): boolean {
      return this.isMouseDown || this.keyPending;
   }

   private startRangeChange(): void {
      this.changeLabels = this.model.labels;
      this.changeValues = this.model.values;
      this.refreshedRange = null;
   }

   private rebaseRangeChange(): void {
      if(this.keyPending) {
         this.debounceService.cancel(this.applyDebounceKey);
         this.keyPending = false;
      }

      if(this.isMouseDown) {
         this.startingSelectStart = this.model.selectStart;
         this.startingSelectEnd = this.model.selectEnd;
      }

      this.startRangeChange();
      this.calculatePositions();
   }

   private updateLabels(): void {
      if(!this.model || !this.model.labels) {
         this.minLabel = "";
         this.maxLabel = "";
         this.bodyHeight = 0;
         this.currentLabel = "";
         this.containerLabel = "";
         return;
      }

      this.minLabel = this.getMinLabel();
      this.maxLabel = this.getMaxLabel();
      this.bodyHeight = this.getBodyHeight();
      this.currentLabel = this.getCurrentLabel();
      this.containerLabel = this.getContainerLabel();
   }

   calculatePositions(): void {
      this.rangeLineWidth = this.model.maxRangeBarWidth - (2 * this.pointerOffset) - 1;
      this.widthBetweenTicks = this.getWidthBetweenTicks();
      this.minWidthBetweenTicks = this.rangeLineWidth / 10;
      this._rightHandlePosition = this.model.labels.length > 1 ? this.getRightHandlePosition()
         : this.rangeLineWidth;
      this._leftHandlePosition = this.model.labels.length > 1 ? this.getLeftHandlePosition() : 0;
      this.ticks = this.getTicks();
      this.updateLabels();
      this.textSize = GuiTool.measureText(this.currentLabel, this.model.objectFormat.font);
   }

   private getWidthBetweenTicks(): number {
      return this.rangeLineWidth / (this.model.labels.length - 1);
   }

   private getLeftHandlePosition(): number {
      return this.model.selectStart * this.widthBetweenTicks;
   }

   private getRightHandlePosition(): number {
      return this.model.selectEnd * this.widthBetweenTicks;
   }

   get bodyInset(): TablePadding {
      return this.model.padding || { top: 0, left: 0, bottom: 0, right: 0 };
   }

   private get spaced(): boolean {
      return !!this.model.vizModern && !this.model.adhocFilter;
   }

   get rangeValueOffset(): number {
      return this.spaced ? 15 : 10;
   }

   get currentValueGap(): number {
      return this.spaced ? 6 : 0;
   }

   /**
    * Header corners that meet the card's corners take the card's radius, or they draw square over
    * it. A collapsed slider is all header, so its bottom corners meet the card's too.
    */
   get headerBorderRadius(): string {
      if(!this.model.vizModern) {
         const own = this.model.objectFormat.roundCorner;
         return own == null ? null : own + "px";
      }

      const card = this.model.objectFormat.roundCorner ?? 0;
      const title = this.model.titleFormat.roundCorner ?? 0;
      const top = card > 0 ? card : title;
      const bottom = card > 0 && this.model.container && this.model.hidden ? card : title;
      return `${top}px ${top}px ${bottom}px ${bottom}px`;
   }

   getLabelPosition(): number {
      const inset = this.bodyInset;
      const objectWidth = this.model.objectFormat.width - inset.left - inset.right;
      const centerPosition = (this._rightHandlePosition - this._leftHandlePosition) / 2
         + this._leftHandlePosition - objectWidth / 2 + 4;
      const leftOverflow = this._rightHandlePosition - this.textSize;
      const rightOverflow = objectWidth - this._leftHandlePosition - this.textSize;

      if(leftOverflow < 0) {
         return centerPosition - leftOverflow / 2;
      }
      else if(rightOverflow < 0) {
         return centerPosition + rightOverflow / 2;
      }

      return centerPosition;
   }

   // get the label for the current range
   getCurrentLabel(): string {
      if(!this.model.labels || this.model.labels.length == 0) {
         return "";
      }
      else if(this.model.labels.length == 1) {
         return this.model.labels[0];
      }
      else {
         return this.model.labels[this.model.selectStart] +
                (this.model.upperInclusive ? ".." : "->") +
                this.model.labels[this.model.selectEnd];
      }
   }

   // get the label for the selection being applied when in a selection container
   getContainerLabel(): string {
      return (this.model.container && this.model.selectStart == 0
              && this.model.selectEnd == this.model.labels.length - 1) ?
                 "(none)" : this.getCurrentLabel();
   }

   // get the tick positions (css left)
   private getTicks(): number[] {
      let ticks: number[] = [];
      let i: number;

      for(i = 0; i < this.model.labels.length; i++) {
         let position: number = this.pointerOffset + (i * this.widthBetweenTicks);

         if(i == 0 || (position - ticks[ticks.length - 1] > this.minWidthBetweenTicks)) {
            ticks.push(position);
         }
      }

      return ticks;
   }

   getMinLabel(): string {
      return this.model.labels[0];
   }

   getMaxLabel(): string {
      return this.model.labels[this.model.labels.length - 1];
   }

   getBodyHeight(): number {
      return this.model.containerType === "VSSelectionContainer" ?
         this.model.objectFormat.height - this.model.titleFormat.height :
         this.model.objectFormat.height;
   }

   onClick(event: MouseEvent) {
      if(this.vsWizard) {
         return;
      }

      this.sliderChanged.emit(this.model.absoluteName);
   }

   setMaxRange() {
      this.updateSelections(0, this.model.labels.length - 1);
   }

   mouseDown(event: MouseEvent|TouchEvent, handle: Handle) {
      // a drag whose release was never seen must not keep its range
      this.cancelDrag();

      if(this.model.selectEnd == this.model.selectStart || this.vsWizard) {
         return;
      }

      // end a pending key change now, so the drag starts from it and isn't overwritten by it
      if(this.keyPending) {
         this.endKeyChange(this.model.selectStart, this.model.selectEnd);
      }

      this.timeHandleClicked = Date.now();
      this.startingSelectStart = this.model.selectStart;
      this.startingSelectEnd = this.model.selectEnd;
      this.startRangeChange();

      if(GuiTool.isButton1(event)) {
         this.mouseHandle = handle;
         this.startingXPosition = GuiTool.pageX(event) * (1 / this.viewsheetScale);
         this.isMouseDown = true;

         if(!this.mobileDevice) {
            event.preventDefault();
         }

         if(this.mouseHandle != Handle.None) {
            const listeners: (() => void)[] = [];

            if(!GuiTool.isTouch(event)) {
               listeners.push(this.renderer.listen(
                  "document", "mousemove", (evt: MouseEvent) => {
                     this.mouseMove(evt);
                  }));

               listeners.push(this.renderer.listen(
                  "document", "mouseup", (evt: MouseEvent) => {
                     this.mouseUp(evt);
                  }));
            }

            // a release outside the window is never seen, end the drag when it loses focus
            listeners.push(this.renderer.listen("window", "blur", () => this.cancelDrag()));
            this.removeDragListeners = () => listeners.forEach(listener => listener());
         }
      }
   }

   /**
    * Ends a drag without applying it, e.g. on touchcancel or when the release is missed.
    */
   cancelDrag(): void {
      this.endDragListeners();

      if(!this.isMouseDown) {
         return;
      }

      const range = this.refreshedRange ||
         {start: this.startingSelectStart, end: this.startingSelectEnd};
      this.model.selectStart = range.start;
      this.model.selectEnd = range.end;
      this.refreshedRange = null;
      this.mouseHandle = Handle.None;
      this.isMouseDown = false;
      this.calculatePositions();
   }

   private endDragListeners(): void {
      if(this.removeDragListeners) {
         this.removeDragListeners();
         this.removeDragListeners = null;
      }
   }

   mouseMove(event: MouseEvent|TouchEvent) {
      let movement: number = GuiTool.pageX(event) * (1 / this.viewsheetScale)
         - this.startingXPosition;

      switch(this.mouseHandle) {
      case Handle.Left:
         let oldLeftPos = this._leftHandlePosition;
         this._leftHandlePosition = this.handleMoved(movement, this._leftHandlePosition);
         this.model.selectStart = this.getIndex(this._leftHandlePosition);

         if(this.model.selectStart >= this.model.selectEnd) {
            this.model.selectStart -= 1;
            this._leftHandlePosition = oldLeftPos;
         }

         break;
      case Handle.Right:
         let oldRightPos = this._rightHandlePosition;
         this._rightHandlePosition = this.handleMoved(movement, this._rightHandlePosition);
         this.model.selectEnd = this.getIndex(this._rightHandlePosition);

         if(this.model.selectStart >= this.model.selectEnd) {
            this.model.selectEnd += 1;
            this._rightHandlePosition = oldRightPos;
         }

         break;
      case Handle.Middle:
         this.moveMiddle(movement);
         break;
      default:
      }

      if(this.mouseHandle != Handle.None) {
         event.preventDefault();
         event.stopPropagation();
      }

      this.startingXPosition = GuiTool.pageX(event) * (1 / this.viewsheetScale);
      this.updateLabels();
   }

   mouseUp(event: MouseEvent|TouchEvent): void {
      this.endDragListeners();
      const handle = this.mouseHandle;
      let moved: boolean = handle != Handle.None;
      const selectionChanged = this.model.selectStart !== this.startingSelectStart ||
         this.model.selectEnd !== this.startingSelectEnd;
      const refreshedRange = this.isMouseDown ? this.refreshedRange : null;
      let send: boolean = moved && selectionChanged;
      this.refreshedRange = null;

      if(refreshedRange) {
         // the model was refreshed during the drag (with the same labels, see the model setter).
         // Keep the refreshed range unless the drag changed the range.
         if(!send) {
            this.model.selectStart = refreshedRange.start;
            this.model.selectEnd = refreshedRange.end;
            send = false;
         }
         else {
            send = this.model.selectStart !== refreshedRange.start ||
               this.model.selectEnd !== refreshedRange.end;
         }
      }

      if(this.isMouseDown) {
         this.mouseHandle = Handle.None;

         if(refreshedRange) {
            this.calculatePositions();
         }
         else if(moved) {
            this._leftHandlePosition = this.model.selectStart * this.widthBetweenTicks;
            this._rightHandlePosition = this.model.selectEnd * this.widthBetweenTicks;
         }

         if(send) {
            this.updateSelections(this.model.selectStart, this.model.selectEnd);
         }
      }

      const timeHeld = Date.now() - this.timeHandleClicked;

      if (timeHeld < this.clickTime && !selectionChanged &&
            (handle === Handle.Left || handle === Handle.Right) &&
            this.context && (this.context.viewer || this.context.preview)) {
         event.preventDefault();
         event.stopPropagation();
         this.showRangeSliderEditDialog();
      }

      this.isMouseDown = false;
   }

   handleMoved(movement: number, handlePosition: number): number {
      handlePosition += movement;

      if(handlePosition < 0) {
         handlePosition = 0;
      }
      else if(handlePosition > this.rangeLineWidth) {
         handlePosition = this.rangeLineWidth;
      }

      return handlePosition;
   }

   moveMiddle(movement: number): void {
      this._leftHandlePosition += movement;
      this._rightHandlePosition += movement;

      // If either handle hits the edge, backtrack to last viable position
      if(this._leftHandlePosition < 0) {
         this._rightHandlePosition -= this._leftHandlePosition;
         this._leftHandlePosition -= this._leftHandlePosition;
      }
      else if(this._rightHandlePosition > this.rangeLineWidth) {
         this._leftHandlePosition -= this._rightHandlePosition - this.rangeLineWidth;
         this._rightHandlePosition -= this._rightHandlePosition - this.rangeLineWidth;
      }

      this.model.selectStart = this.getIndex(this._leftHandlePosition);
      this.model.selectEnd = this.getIndex(this._rightHandlePosition);
      this.updateLabels();
   }

   // get the index (in selection list) of the mouse position
   private getIndex(handlePosition: number): number {
      return Math.round(handlePosition / this.widthBetweenTicks);
   }

   snapToSide(event: MouseEvent): void {
      if(this.vsWizard) {
         return;
      }

      const range: number = this._rightHandlePosition - this._leftHandlePosition;

      if(event.offsetX < this._leftHandlePosition) {
         this.moveMiddle(-range);
      }
      else if(event.offsetX > this._rightHandlePosition) {
         this.moveMiddle(range);
      }

      this.updateSelections(this.model.selectStart, this.model.selectEnd);
   }

   updateTitle(newTitle: string): void {
      if(!this.viewer) {
         this.model.title = newTitle;
         let event: ChangeVSObjectTextEvent = new ChangeVSObjectTextEvent(
            this.model.absoluteName, this.model.title);

         this.viewsheetClient.sendEvent("/events/composer/viewsheet/objects/changeTitle", event);
      }
   }

   private toggleMaxMode(): void {
      let event: MaxObjectEvent = new MaxObjectEvent(this.model.absoluteName,
         this.model.maxMode ? null : this.container);

      this.viewsheetClient.sendEvent(RANGE_SLIDER_MAX_MODE_URL, event);
      this.maxModeChange.emit(
         {assembly: this.model.absoluteName, maxMode: !this.model.maxMode});
   }

   private updateSelections(start?: number, end?: number) {
      // a newer range replaces a pending keyboard range, which must not be sent after it
      this.debounceService.cancel(this.applyDebounceKey);
      this.keyPending = false;

      if(this.model.submitOnChange) {
         this.updateSelections0(start, end, this.model.absoluteName);
         this._unappliedSelections = null;
      }
      else {
         this._unappliedSelections = {start: start, end: end};
         this.globalSubmitService.updateState(this.model.absoluteName,
            [this._unappliedSelections]);
      }
   }

   private updateSelections0(start?: number, end?: number, eventSource?: string) {
      this.formDataService.checkFormData(
         this.viewsheetClient.runtimeId, this.model.absoluteName, null,
         () => {
            this.viewsheetClient.sendEvent(
               "/events/selectionList/update/" + this.model.absoluteName,
               new ApplySelectionListEvent(null, ApplySelectionListEvent.APPLY,
                  start, end, eventSource));
         },
         () => {
            let event: GetVSObjectModelEvent =
               new GetVSObjectModelEvent(this.model.absoluteName);
            this.viewsheetClient.sendEvent("/events/vsview/object/model", event);
         }
      );
   }

   onHide() {
      this.viewsheetClient.sendEvent(
         "/events/selectionContainer/update/" + this.model.absoluteName,
         new HideTimeSliderEvent(true));
   }

   onShow() {
      this.viewsheetClient.sendEvent(
         "/events/selectionContainer/update/" + this.model.absoluteName,
         new HideTimeSliderEvent(false));
   }

   getActions(): AssemblyActionGroup[] {
      return this._actions ? this._actions.toolbarActions : [];
   }

   private showAdvancedPaneDialog(): void {
      let options: SlideOutOptions = {windowClass: "property-dialog-window"};
      this.fixSlideOutOptions(options);
      const modelUri: string = "../api/" + RANGESLIDER_PROPERTY_URI +
         Tool.encodeURIPath(this.model.absoluteName) + "/" +
         Tool.encodeURIPath(this.viewsheetClient.runtimeId);
      this.modelService.getModel(modelUri).subscribe((data: RangeSliderPropertyDialogModel) => {
         const dialog: RangeSliderPropertyDialog = ComponentTool.showDialog(
            this.modalService, RangeSliderPropertyDialog,
            (result: RangeSliderPropertyDialogModel) => {
               const eventUri: string =
                  "/events/" + RANGESLIDER_PROPERTY_URI + this.model.absoluteName;
               this.viewsheetClient.sendEvent(eventUri, result);
            }, options);
         dialog.model = data;
         dialog.advancedPaneOnly = true;
         dialog.scriptTreeModel = data[1];
         dialog.variableValues = null;
         dialog.runtimeId = this.viewsheetClient.runtimeId;
         dialog.socketConnection = this.viewsheetClient;
         dialog.assemblyName = this.model.absoluteName;
      });
   }

   private showRangeSliderEditDialog(): void {
      let options: SlideOutOptions = {windowClass: ""};
      this.fixSlideOutOptions(options);
      const editDialog: RangeSliderEditDialog = ComponentTool.showDialog(
         this.modalService, RangeSliderEditDialog,
         ({min, max}) => {
            let minFound: boolean = false;
            let maxFound: boolean = false;
            const numLabels = this.model.labels.length;
            if (this.model.dataType && XSchema.isDateType(this.model.dataType)) {
               const timeIncrement = editDialog.timeIncrement;

               const minTime = this.toIncrementTimestamp(timeIncrement, min as Date);
               const maxTime = this.toIncrementTimestamp(timeIncrement, max as Date);

               for(let index: number = 0; index < numLabels && !maxFound; index++){
                  const labelTime = this.labelToTimestamp(timeIncrement, this.model.values[index]);

                  if(minTime <= labelTime && !minFound) {
                     this.model.selectStart = minTime === labelTime ? index : Math.max(0, index - 1);
                     minFound = true;
                  }

                  if(maxTime <= labelTime && minFound) {
                     this.model.selectEnd = Math.max(this.model.selectStart + 1,
                                                     maxTime === labelTime ? index : index - 1);
                     maxFound = true;
                  }
               }
            } else {
               min = +min;
               max = +max;

               for(let index: number = 0; index < numLabels && !maxFound; index++) {
                  const labelValue = parseFloat(this.model.values[index]);

                  if(min <= labelValue && !minFound) {
                     this.model.selectStart = min === labelValue ? index : Math.max(0, index - 1);
                     minFound = true;
                  }

                  if(max <= labelValue && minFound) {
                     this.model.selectEnd = Math.max(this.model.selectStart + 1,
                                                     max === labelValue ? index : index - 1);
                     maxFound = true;
                  }
               }
            }

            this.updateLabels();
            this.updateSelections(this.model.selectStart, this.model.selectEnd);
         }, options);
      if (this.model.dataType && XSchema.isDateType(this.model.dataType)) {

         const timeIncrement = this.extractTimeIncrement(this.model.values[this.model.selectStart]);
         editDialog.timeIncrement = timeIncrement;

         const { currMinStr, currMaxStr, rangeMinStr, rangeMaxStr } = this.getDateStrings(
                                          timeIncrement,
                                          this.model.values[this.model.selectStart],
                                          this.model.values[this.model.selectEnd],
                                          this.model.values[0],
                                          this.model.values[this.model.labels.length - 1]);

         const normalizeStr = (s: string) =>
            timeIncrement === TIME_OF_DAY_INCREMENT ? `${TIME_BASE_DATE}T${s}` :
            timeIncrement === "t" ? s.replace(" ", "T") : s + "T00:00";

         editDialog.currentMin = new Date(normalizeStr(currMinStr));
         editDialog.currentMax = new Date(normalizeStr(currMaxStr));
         editDialog.rangeMin = new Date(normalizeStr(rangeMinStr));
         editDialog.rangeMax = new Date(normalizeStr(rangeMaxStr));
         editDialog.initForm();
      } else {
         editDialog.currentMin = parseFloat(
            this.model.values[this.model.selectStart]?.replace(/,/g, ""));
         editDialog.currentMax = parseFloat(
            this.model.values[this.model.selectEnd]?.replace(/,/g, ""));
         editDialog.rangeMin = parseFloat(this.model.values[0]?.replace(/,/g, ""));
         editDialog.rangeMax = parseFloat(
            this.model.values[this.model.labels.length - 1]?.replace(/,/g, ""));
         editDialog.initForm();
      }
   }

   private extractTimeIncrement(value: string): string {
      const typeMatch = value.match(/^\{([a-zA-Z]+)\s+'/);
      if(typeMatch) {
         // the server writes the tick values as y/m/d (date levels), t (time of day) or
         // ts (timestamp). t and ts must be kept apart, they need different input types.
         switch(typeMatch[1]) {
         case "t":
            return TIME_OF_DAY_INCREMENT;
         case "ts":
            return "t";
         default:
            return typeMatch[1].charAt(0);
         }
      }
      const sanitized = value.replace(/[a-zA-Z'"{}]/g, "").trim();
      const dashCount = (sanitized.match(/-/g) || []).length;
      if(sanitized.includes(":")) {
         return dashCount === 0 ? TIME_OF_DAY_INCREMENT : "t";
      }
      return dashCount === 0 ? "y" : dashCount === 1 ? "m" : "d";
   }

   private toIncrementTimestamp(timeIncrement: string, date: Date): number {
      switch (timeIncrement) {
         case "y":
            return new Date(date.getFullYear(), 0, 1).getTime();
         case "m":
            return new Date(date.getFullYear(), date.getMonth(), 1).getTime();
         case "d":
            return new Date(date.getFullYear(), date.getMonth(), date.getDate()).getTime();
         case "t":
         case TIME_OF_DAY_INCREMENT:
            return date.getTime();
         default:
            throw new Error(`Unrecognised timeIncrement value: "${timeIncrement}"`);
      }
   }

   private labelToTimestamp(timeIncrement: string, value: string): number {
      const match = value.match(/\{[a-zA-Z]+\s+'(.+)'\s*}/);
      const sanitized = match ? match[1] : value.replace(/[a-zA-Z'"{}]/g, "").trim();

      if (timeIncrement === TIME_OF_DAY_INCREMENT) {
         return new Date(`${TIME_BASE_DATE}T${sanitized}`).getTime();
      }

      if (timeIncrement === "t") {
         return new Date(sanitized.replace(" ", "T")).getTime();
      }

      const parts = sanitized.split("-").map(p => parseInt(p, 10));

      switch (timeIncrement) {
         case "y":
            return new Date(parts[0], 0, 1).getTime();
         case "m":
            return new Date(parts[0], parts[1] - 1, 1).getTime();
         case "d":
            return new Date(parts[0], parts[1] - 1, parts[2]).getTime();
         default:
            throw new Error(`Unrecognised timeIncrement value: "${timeIncrement}"`);
      }
   }

   private getDateStrings(
      timeIncrement: string,
      selectStart: string,
      selectEnd: string,
      rangeMin: string,
      rangeMax: string): {
         currMinStr: string;
         currMaxStr: string;
         rangeMinStr: string;
         rangeMaxStr: string;
   } {
      switch (timeIncrement) {
         case "y": {
            let { currMinStr, currMaxStr, rangeMinStr, rangeMaxStr} = this.sanitizeDateLabels(
                                                        selectStart, selectEnd, rangeMin, rangeMax);
            currMinStr += "-01-01";
            currMaxStr += "-12-31";
            rangeMinStr += "-01-01";
            rangeMaxStr += "-12-31";
            return { currMinStr, currMaxStr, rangeMinStr, rangeMaxStr };
         }
         case "m": {
            let { currMinStr, currMaxStr, rangeMinStr, rangeMaxStr} = this.sanitizeDateLabels(
                                                        selectStart, selectEnd, rangeMin, rangeMax);
            currMinStr += "-01";
            currMaxStr += "-01";
            const currMaxDate = new Date(currMaxStr + "T00:00");
            const currMaxMonthDays =  new Date(currMaxDate.getFullYear(),
                                                currMaxDate.getMonth() + 1, 0).getDate();
            currMaxStr = currMaxStr.slice(0, -2) + currMaxMonthDays;
            rangeMinStr += "-01";
            rangeMaxStr += "-01";
            const rangeMaxDate = new Date(rangeMaxStr + "T00:00");
            const rangeMaxMonthDays = new Date(rangeMaxDate.getFullYear(),
                                                   rangeMaxDate.getMonth() + 1, 0).getDate();
            rangeMaxStr = rangeMaxStr.slice(0, -2) + rangeMaxMonthDays;
            return { currMinStr, currMaxStr, rangeMinStr, rangeMaxStr };
         }
         case "d":
         case "t":
         case TIME_OF_DAY_INCREMENT: {
            return this.sanitizeDateLabels(selectStart, selectEnd, rangeMin, rangeMax);
         }
         default : {
            throw new Error(`Unrecognised timeIncrement value: "${timeIncrement}"`);
         }
      }
   }

   private sanitizeDateLabels(
      selectStart: string,
      selectEnd: string,
      rangeMin: string,
      rangeMax: string): {
         currMinStr: string,
         currMaxStr: string,
         rangeMinStr: string,
         rangeMaxStr: string
      } {
      const sanitize = (val: string) => {
         const match = val.match(/\{[a-zA-Z]+\s+'(.+)'\s*}/);
         return match ? match[1] : val.replace(/[a-zA-Z'"{}]/g, "").trim();
      };
      return {
         currMinStr: sanitize(selectStart),
         currMaxStr: sanitize(selectEnd),
         rangeMinStr: sanitize(rangeMin),
         rangeMaxStr: sanitize(rangeMax)
      }
   }

   private fixSlideOutOptions(options: SlideOutOptions): void {
      // viewer may be embedded in iframe, and also often shown on mobile, slide out pane
      // is not very easy to use on those media
      if(options.popup == null && this.context && (this.context.viewer || this.context.preview)) {
         options.popup = true;
      }
   }

   selectTitle(event: MouseEvent, sel: boolean): void {
      // select vsobject before select parts
      if(!this.selected && !(this.vsInfo && this.vsInfo.formatPainterMode)) {
         return;
      }

      if(!this._model.selectedRegions || !sel) {
         this._model.selectedRegions = [];
      }

      //Determine whether the title was selected before drag
      if(sel && !this.isTitleSelected()) {
         this._model.selectedRegions.push(DataPathConstants.TITLE);
         event.stopPropagation();
      }

      if(sel && this.isTitleSelected()) {
         event.stopPropagation();
      }
   }

   isTitleSelected(): boolean {
      return this._model.selectedRegions
         && this._model.selectedRegions.indexOf(DataPathConstants.TITLE) != -1;
   }

   isInSelectionContainer(): boolean {
      return this.model.container && this.model.containerType === "VSSelectionContainer" ||
         this.model.adhocFilter;
   }

   private setTopPositions(): void {
      const sliderHeight: number = this.isInSelectionContainer()
         ? this.model.objectFormat.height - this.model.titleFormat.height
         : this.model.objectFormat.height;
      const inset = this.bodyInset;
      this.sliderTop = Math.ceil((sliderHeight - inset.top - inset.bottom) / 2) - 4;
   }

   dragStart(event: DragEvent) {
      event.stopPropagation();
      event.preventDefault();
   }

   /**
    * Keyboard navigation for this component.
    * @param {NavigationKeys} key
    */
   protected navigate(key: NavigationKeys): void {
      this.keyNav = true;

      if(this.mouseHandle === Handle.None &&
         this.menuFocus == FocusRegions.NONE &&
         key != NavigationKeys.SPACE)
      {
         if(this.isInSelectionContainer() && this.model.hidden && this.miniMenu) {
            this.menuFocus = FocusRegions.MENU;
            this.miniMenu.nativeElement.focus();
         }
         else {
            this.mouseHandle = Handle.Left;
            this.rangeSliderContainer.nativeElement.focus();
         }

         return;
      }

      const hasMiniMenu: boolean = !!this.actions && this.isInSelectionContainer();
      const miniMenuFocus: boolean = this.menuFocus != FocusRegions.NONE;

      if(miniMenuFocus && key == NavigationKeys.DOWN) {
         this.menuFocus = FocusRegions.NONE;
         this.mouseHandle = Handle.Left;
         this.rangeSliderContainer.nativeElement.focus();
      }
      else if(key == NavigationKeys.DOWN) {
         this.mouseHandle++;

         if(this.mouseHandle > 2) {
            this.mouseHandle = Handle.Left;
         }

         this.focusSelectedHandle();
      }
      else if(hasMiniMenu && !miniMenuFocus &&
         this.miniMenu && key == NavigationKeys.UP)
      {
         this.mouseHandle = Handle.None;
         this.menuFocus = FocusRegions.MENU;
         this.miniMenu.nativeElement.focus();
      }
      else if(key == NavigationKeys.UP) {
         this.mouseHandle--;

         if(this.mouseHandle < 0) {
            this.mouseHandle = Handle.Right;
         }

         this.focusSelectedHandle();
      }
      else if(this.menuFocus == FocusRegions.DROPDOWN) {
         if(key == NavigationKeys.LEFT && this.miniMenu) {
            this.mouseHandle = Handle.None;
            this.menuFocus = FocusRegions.MENU;
            this.miniMenu.nativeElement.focus();
         }
         else if(key == NavigationKeys.SPACE) {
            this.model.hidden ? this.onShow() : this.onHide();
         }
      }
      else if(this.menuFocus == FocusRegions.MENU) {
         if(key == NavigationKeys.RIGHT && this.collapseButtonRef) {
            this.mouseHandle = Handle.None;
            this.menuFocus = FocusRegions.DROPDOWN;
            this.collapseButtonRef.nativeElement.focus();
         }
         else if(key == NavigationKeys.SPACE  && this.miniMenu) {
            const box: ClientRect =
               this.miniMenu.nativeElement.getBoundingClientRect();
            const x: number = box.left;
            const y: number = box.top + box.height;
            const event: MouseEvent = new MouseEvent("click", {
               bubbles: true,
               clientX: x,
               clientY: y
            });
            this.miniMenuComponent.openMenu(event);
            this.miniMenuDropdownOpen = true;
         }
      }
      else if(key == NavigationKeys.LEFT || key == NavigationKeys.RIGHT) {
         const movement: number = key == NavigationKeys.RIGHT ?
            this.widthBetweenTicks : -this.widthBetweenTicks;

         const oldStart: number = this.model.selectStart;
         const oldEnd: number = this.model.selectEnd;

         switch(this.mouseHandle) {
         case Handle.Left:
            this._leftHandlePosition = this.handleMoved(movement, this._leftHandlePosition);
            this.model.selectStart = this.getIndex(this._leftHandlePosition);
            this.updateLabels();
            break;
         case Handle.Right:
            this._rightHandlePosition = this.handleMoved(movement, this._rightHandlePosition);
            this.model.selectEnd = this.getIndex(this._rightHandlePosition);
            this.updateLabels();
            break;
         case Handle.Middle:
            this.moveMiddle(movement);
            break;
         default:
         }

         if(!this.keyPending) {
            // a key that doesn't change the range (e.g. at the end of the bar) starts nothing
            if(this.model.selectStart === oldStart && this.model.selectEnd === oldEnd) {
               return;
            }

            this.startRangeChange();
            this.keyStartRange = {start: oldStart, end: oldEnd};
         }

         // send the range chosen by the keys, a refresh during the wait keeps the local range
         // (see the model setter) and the next key continues from it
         const callback: (start: number, end: number) => void = (start, end) => {
            this.zone.run(() => {
               this.endKeyChange(start, end);
               this.focusSelectedHandle();
            });
         };
         this.keyPending = true;
         this.debounceService.debounce(this.applyDebounceKey, callback, 300,
            [this.model.selectStart, this.model.selectEnd]);
      }
   }

   /**
    * Ends a pending key change. Sends the range chosen by the keys, or, like a drag that ends
    * where it started, keeps the range of a refresh during the wait if the keys made no net change.
    */
   private endKeyChange(start: number, end: number): void {
      const refreshedRange = this.refreshedRange;
      this.debounceService.cancel(this.applyDebounceKey);
      this.keyPending = false;
      this.refreshedRange = null;

      if(start !== this.keyStartRange.start || end !== this.keyStartRange.end) {
         this.updateSelections(start, end);
      }
      else if(refreshedRange) {
         this.model.selectStart = refreshedRange.start;
         this.model.selectEnd = refreshedRange.end;
      }

      // apply the rest of a refresh that arrived during the wait (e.g. the bar width)
      if(refreshedRange) {
         this.calculatePositions();
      }
   }

   private focusSelectedHandle(): void {
      if(this.mouseHandle === Handle.Left) {
         this.leftHandle.nativeElement.blur();
         this.leftHandle.nativeElement.focus();
      }
      else if(this.mouseHandle === Handle.Right) {
         this.rightHandle.nativeElement.blur();
         this.rightHandle.nativeElement.focus();
      }
      else if(this.mouseHandle === Handle.Middle) {
         this.middleHandle.nativeElement.blur();
         this.middleHandle.nativeElement.focus();
      }
   }

   /**
    * Clear selection made by navigating.
    */
   protected clearNavSelection(): void {
      this.mouseHandle = Handle.None;
      this.menuFocus = FocusRegions.NONE;
      this.keyNav = false;
   }

   title2ResizeMove(event: any): void {
      const width: number = event.rect.width;
      const objwidth: number = this.model.objectFormat.width;
      this.model.titleRatio = (objwidth - width) / objwidth;
   }

   title2ResizeEnd(): void {
      this.updateTitleRatio(this.model.titleRatio);
   }

   updateTitleRatio(ratio: number): void {
      let event: VSObjectEvent = new VSObjectEvent(this.model.container);
      this.viewsheetClient.sendEvent(URI_UPDATE_TITLE_RATIO + ratio, event);
   }

   miniMenuClosed(): void {
      this.miniMenuDropdownOpen = false;
   }
}
