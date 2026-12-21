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
import { HttpClient } from "@angular/common/http";
import {
   AfterViewChecked,
   AfterViewInit,
   ChangeDetectionStrategy,
   ChangeDetectorRef,
   Component,
   ElementRef,
   EventEmitter,
   HostListener,
   Input,
   NgZone,
   OnInit,
   OnDestroy,
   Output,
   QueryList,
   Renderer2,
   ViewChild,
   ViewChildren,
   Optional,
} from "@angular/core";
import { Observable, Subscription } from "rxjs";
import { Tool } from "../../../../../../shared/util/tool";
import { AssemblyAction } from "../../../common/action/assembly-action";
import { AssemblyActionGroup } from "../../../common/action/assembly-action-group";
import { DragEvent } from "../../../common/data/drag-event";
import { TableDataPath } from "../../../common/data/table-data-path";
import { DataPathConstants } from "../../../common/util/data-path-constants";
import { GuiTool } from "../../../common/util/gui-tool";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { SelectionValue } from "../../../composer/data/vs/selection-value";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { ScaleService } from "../../../widget/services/scale/scale-service";
import { AbstractVSActions } from "../../action/abstract-vs-actions";
import { ExpandTreeNodesCommand } from "../../command/expand-tree-nodes-command";
import { ContextProvider } from "../../context-provider.service";
import { ChangeVSObjectTextEvent } from "../../event/change-vs-object-text-event";
import { MaxObjectEvent } from "../../event/table/max-object-event";
import { VSObjectEvent } from "../../event/vs-object-event";
import { VSSetCellHeightEvent } from "../../event/vs-set-cell-height-event";
import { VSSetMeasuresEvent } from "../../event/vs-set-measures-event";
import { isCompositeSelectionValue, SelectionValueModel } from "../../model/selection-value-model";
import { TablePadding } from "../../model/vs-object-model";
import { VSFormatModel } from "../../model/vs-format-model";
import { VSSelectionBaseModel } from "../../model/vs-selection-base-model";
import { VSSelectionListModel } from "../../model/vs-selection-list-model";
import { VSSelectionTreeModel } from "../../model/vs-selection-tree-model";
import { CompositeSelectionValueModel } from "../../model/composite-selection-value-model";
import { CheckFormDataService } from "../../util/check-form-data.service";
import { VSUtil } from "../../util/vs-util";
import { NavigationComponent } from "../abstract-nav-component";
import { AdhocFilterService } from "../data-tip/adhoc-filter.service";
import { DataTipService } from "../data-tip/data-tip.service";
import { MiniMenu } from "../mini-toolbar/mini-menu.component";
import { NavigationKeys } from "../navigation-keys";
import { CellRegion } from "./cell-region";
import { SelectionBaseController, SelectionStateModel } from "./selection-base-controller";
import { SelectionListController } from "./selection-list-controller";
import { MODE, SelectionTreeController } from "./selection-tree-controller";
import { GlobalSubmitService } from "../../util/global-submit.service";
import { SelectionListModel } from "../../model/selection-list-model";
import { SelectionMobileService } from "./services/selection-mobile.service";
import { PopComponentService } from "../data-tip/pop-component.service";
import { VSSelectionContainerModel } from "../../model/vs-selection-container-model";
import { VSLoadingDisplay } from "../vs-loading-display/vs-loading-display.component";
import { SelectionListCell } from "./selection-list-cell.component";
import { TouchScrollDirective } from "../../../widget/scroll/touch-scroll.directive";
import { FormsModule } from "@angular/forms";
import { TooltipDirective } from "../../../widget/tooltip/tooltip.directive";
import { InteractableDirective } from "../../../widget/interact/interactable.directive";
import { TitleCell } from "../title-cell/title-cell.component";
import { CollapseToggleButton } from "./collapse-toggle-button.component";

import { SafeFontDirective } from "../../directives/safe-font.directive";
import { OutOfZoneDirective } from "../../../widget/directive/out-of-zone.directive";
import { VSPopComponentDirective } from "../data-tip/vs-pop-component.directive";
import { VSDataTipDirective } from "../data-tip/vs-data-tip.directive";

const URI_UPDATE_CELL_HEIGHT: string = "/events/composer/viewsheet/selectionList/updateCellHeight/";
const URI_UPDATE_MEASURE_SIZE: string = "/events/composer/viewsheet/selectionList/updateMeasureSize/";
const URI_CHANGE_COL_COUNT: string = "/events/composer/viewsheet/selectionList/changeColCount/";
const URI_UPDATE_TITLE_RATIO: string = "/events/composer/viewsheet/currentSelection/titleRatio/";
const SELECTION_MAX_MODE_URL: string = "/events/vs/assembly/max-mode/toggle";
const URI_CHANGE_TITLE: string = "/events/composer/viewsheet/objects/changeTitle";
const ZERO_INSET: TablePadding = Object.freeze({ top: 0, left: 0, bottom: 0, right: 0 });

export enum FocusRegions {
   NONE = -5,
   SEARCH_BAR = -4,
   CLEAR_SEARCH = -3,
   MENU = -2,
   DROPDOWN = -1
}

/** A selected leaf of a selection list or tree: a path key and the label shown. */
interface SelectedEntry {
   key: string;
   label: string;
}

@Component({
    selector: "vs-selection",
    templateUrl: "vs-selection.component.html",
    styleUrls: ["vs-selection.component.scss"],
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [VSDataTipDirective, VSPopComponentDirective, OutOfZoneDirective, SafeFontDirective, MiniMenu, CollapseToggleButton, TitleCell, InteractableDirective, TooltipDirective, FormsModule, TouchScrollDirective, SelectionListCell, VSLoadingDisplay]
})
export class VSSelection extends NavigationComponent<VSSelectionBaseModel>
   implements OnInit, OnDestroy, AfterViewInit, AfterViewChecked
{
   @Output() onTitleResizeMove = new EventEmitter<number>();
   @Output() onTitleResizeEnd = new EventEmitter<void>();
   @Input() atBottom = false;
   @Input() container: Element;
   @Input() isWizard = false;
   @Input() popupShowing = false; // used to force change detection
   @Input() objectContainerHeight: number;
   @Input() submittedSelections: Observable<boolean>;
   @Input() containerSelected: boolean;
   @Input() set selected(value: boolean) {
      this._selected = value;

      if(!value) {
         this.showOutsideResizeHandle = false;
         this.clearMap();

         if(this.model) {
            this.model.contextMenuCell = null;
         }
      }

      this.calcCellWidth();
   }
   get selected(): boolean {
      return this._selected;
   }

   @Output() public maxModeChange = new EventEmitter<{assembly: string, maxMode: boolean}>();
   @Output() removeChild = new EventEmitter();
   @Output() onOpenFormatPane = new EventEmitter<VSSelectionBaseModel>();
   @ViewChild("selectionListSearchInput") selectionListSearchInputElementRef: ElementRef;
   @ViewChild("scrollBody") scrollBody: ElementRef;
   @ViewChild("verticalScrollWrapper") verticalScrollWrapper: ElementRef;
   @ViewChild("menu", { read: ElementRef }) miniMenu: ElementRef;
   @ViewChild("menu") miniMenuComponent: MiniMenu;
   @ViewChild("clearSearch") clearSearch: ElementRef;
   @ViewChild("dropdownToggleRef", { read: ElementRef }) dropdownToggleRef: ElementRef;
   @ViewChild("ddHeader", { read: ElementRef }) ddHeader: ElementRef<HTMLElement>;
   @ViewChild("ddSearchInput", { read: ElementRef }) ddSearchInput: ElementRef<HTMLInputElement>;
   @ViewChild("cellContent") cellContent: ElementRef;
   @ViewChildren(SelectionListCell) cellComponents: QueryList<SelectionListCell>;
   @ViewChild("quickSwitchOverlay") quickSwitchOverlay: ElementRef<HTMLButtonElement>;
   @ViewChild("quickSwitchOverlayIcon") quickSwitchOverlayIcon: ElementRef<HTMLElement>;

   _controller: SelectionBaseController<any>;
   listSelectedString: string = null;
   bodyScrollTop = 0;
   resizeColumns: Array<number> = [];
   selectedCells: Map<string, Map<number, boolean>> = new Map<string, Map<number, boolean>>();
   selectionValues: SelectionValueModel[] = [];
   selectionValuesTable: SelectionValueModel[][] = [];
   // Max number of cells to show in vs-selection
   visibleValues: number = VSSelection.MAX_VALUES_DISPLAYED_INCREMENT * 5;
   private _actions: AbstractVSActions<VSSelectionBaseModel>;
   private actionSubscription: Subscription;
   private _selected: boolean = false;
   private unApplySubscription: Subscription;
   private updateViewSubscription: Subscription;
   private subscriptions: Subscription = new Subscription();
   measureMin: number;
   measureMax: number;
   measureRatio: number;
   minTextWidth: number;
   cellWidth: number;
   topMarginTitle: number = 0;
   leftMarginTitle: number = 0;
   leftMargin: number = 0;
   rightMargin: number = 0;
   scrollbarVisible: boolean;
   scrollbarWidth: number = GuiTool.measureScrollbars();
   editingTitle: boolean = false;
   private adhocFilterListener: () => any;
   position = "absolute";
   private scriptApplied = false;
   private mouseUpListener: Function;
   private searchTimer: any;
   private miniMenuOpen: boolean = false;
   FocusRegions = FocusRegions;
   keyNavFocused: boolean = false;
   scale = 1;

   resizeCellTop: number;
   resizeCellHeight: number = 0;
   resizeCellLeft: number;
   resizeCellWidth: number = 0;
   resizeHandleTop: number = 0;
   showResizeBorder: boolean = false;
   showOutsideResizeHandle: boolean = false;
   lastCellSelectedIndex: number = FocusRegions.NONE;
   prevMouseX: number = -1;
   mouseMoveResizeListener: Function;
   mouseUpResizeListener: Function;
   submitOnChange: boolean = true;
   headerBorderBottomColor: string;
   headerSeparatorBorderColor: string;
   private searchPending: boolean = false;
   /** Selected values of the last model, so a search that hides them keeps the summary. */
   private selectedCache: SelectedEntry[] = [];
   // the keyboard tab stop of the list body (roving tabindex): a cell's identifier, or KB_MORE / KB_OTHERS
   private kbStopId: string = null;
   private kbTypeBuffer: string = "";
   private kbTypeAt: number = 0;
   private static readonly TYPE_AHEAD_MS = 700;
   // the stop a key just activated, while the server's answer may still replace the drawn cells
   // (a single-selection list redraws every row, which drops the focused element)
   private kbRefocusId: string = null;
   private kbRefocusUntil: number = 0;
   // document listeners that exist only while a refocus is armed
   private kbRefocusUnlisten: (() => void)[] = null;
   mobile: boolean = GuiTool.isMobileDevice();

   // Number of values displayed when the selection list is first loaded as well as the number
   // of values to show when click 'More' to show values not displayed
   public static MAX_VALUES_DISPLAYED_INCREMENT: number = 100;

   public static LIST_INDENT: number = 4;
   public static TREE_INDENT: number = 16;
   // .selection-list-cell-container's margin-left
   public static CELL_CONTAINER_MARGIN: number = 2;

   // Title/selected-values width split for a STANDALONE dropdown -- the same value
   // VSSelectionListModel falls back to for a contained list whose container ratio is NaN, so a
   // dropdown splits its title row identically whether or not it sits in a container. There is no
   // server-side titleRatio for a standalone control (the model's own default is 1, which would
   // collapse the selected-values half to zero width).
   public static STANDALONE_TITLE_RATIO: number = 0.5;

   private _quickSwitchClickCallback: (() => void) | null = null;
   private _overlayMouseLeaveUnlisten: (() => void) | null = null;
   private _overlayWheelUnlisten: (() => void) | null = null;
   private _scrollbarMouseLeaveUnlisten: (() => void) | null = null;
   private _currentHoverElement: Element | null = null;
   private _currentSingleSelection: boolean = false;

   get topPosition(): number {
      const bottomTab = VSUtil.getBottomTabContainer(this.model, this.vsInfo?.vsObjects);
      const inBottomTab = !!bottomTab;

      if((this.viewer || this.embeddedVS) && !this.model.maxMode && (!this.inContainer || inBottomTab)) {
         if(this.atBottom && this.model.dropdown &&
            !SelectionBaseController.isHidden(this.model) && !inBottomTab)
         {
            let bodyHeight = this.getBodyHeight() + this.ddPanelExtra;
            let popDown = this.objectContainerHeight - this.model.objectFormat.top -
               this.model.titleFormat.height - bodyHeight > 0;

            return popDown ? this.model.objectFormat.top : this.model.objectFormat.top - bodyHeight;
         }
         else if(this.model.dropdown && inBottomTab) {
            // applies whether the dropdown is collapsed or expanded; the collapsed
            // case is critical because it's where objectFormat.top would be stale
            // when bottomTabs is toggled via script. Also reached when inContainer=true
            // (selection inside a tab container with bottomTabs enabled).
            const expanded = !SelectionBaseController.isHidden(this.model);
            return VSUtil.computeBottomTabSelectionTop(
               bottomTab.objectFormat.top, this.model.titleFormat.height,
               expanded, this.getBodyHeight() + this.ddPanelExtra, this.searchRowDisplayed);
         }
         else if(!this.inContainer) {
            return this.model.objectFormat.top;
         }
      }

      // composer mode: shift up relative to wrapper.
      // non-dropdown case is handled by editable-object-container.getTopPosition()
      if(!(this.viewer || this.embeddedVS) && this.model.dropdown && inBottomTab) {
         const expanded = !SelectionBaseController.isHidden(this.model);
         const searchBarHeight = this.model.searchDisplayed ? this.model.titleFormat.height : 0;

         // collapsed-with-search still needs an upward shift because the search bar
         // ([hidden], not *ngIf) renders below the title and would overlap the tab strip.
         if(expanded || searchBarHeight > 0) {
            const bodyHeight = expanded ? this.getBodyHeight() : 0;
            return -bodyHeight - searchBarHeight;
         }
      }

      return null;
   }

   get bottomTabFlipped(): boolean {
      return VSUtil.isInBottomTabContainer(this.model, this.vsInfo?.vsObjects);
   }

   get controller(): SelectionBaseController<any> {
      return this._controller;
   }

   set controller(controller: SelectionBaseController<any>) {
      if(this.unApplySubscription) {
         this.unApplySubscription.unsubscribe();
      }

      if(this.updateViewSubscription) {
         this.updateViewSubscription.unsubscribe();
      }

      if(controller) {
         this.unApplySubscription = controller.unappliedSubject.subscribe(unApply => {
            this.globalSubmitService.updateState(this.model.absoluteName, unApply);
         });

         this.updateViewSubscription = controller.updateViewSubject.subscribe(() => this.changeDetectorRef.detectChanges());
      }

      this._controller = controller;
   }

   constructor(protected viewsheetClient: ViewsheetClientService,
               private formDataService: CheckFormDataService,
               private renderer: Renderer2,
               private adhocFilterService: AdhocFilterService,
               private elementRef: ElementRef,
               protected changeDetectorRef: ChangeDetectorRef,
               private zone: NgZone,
               private scaleService: ScaleService,
               protected context: ContextProvider,
               protected dataTipService: DataTipService,
               private dropdownService: FixedDropdownService,
               private globalSubmitService: GlobalSubmitService,
               private popService: PopComponentService,
               private http: HttpClient,
               @Optional() private selectionMobileService?: SelectionMobileService)
   {
      super(viewsheetClient, zone, context, dataTipService);
      this.subscriptions.add(this.scaleService.getScale().subscribe((scale) => {
         this.scale = scale;

         if(this.model?.maxMode) {
            this.changeDetectorRef.detectChanges();
         }
      }));

      if(GuiTool.isMobileDevice() && this.selectionMobileService) {
         this.subscriptions.add(this.selectionMobileService.maxSelectionChanged().subscribe(({obj, max}) => {
            if(obj?.objectType == this.model?.objectType && obj?.absoluteName == this.model.absoluteName) {
               if(this.model.maxMode != max) {
                  this.toggleMaxMode();
               }
            }
         }));
      }
   }

   @Input() set model(value: VSSelectionBaseModel) {
      // if search string has not been submitted, don't refresh otherwise the pending
      // search string is discarded
      if(this._model && this.searchPending) {
         return;
      }

      if(this.model) {
         value.selectedRegions = this.model.selectedRegions;
      }

      let hidden: boolean = this.getHidden(value.dropdown);
      let treeItemChanged = value?.objectType === "VSSelectionTree" &&
          !Tool.isEquals((value as VSSelectionTreeModel)?.root, (this._model as VSSelectionTreeModel)?.root);
      this._model = value;
      this.selectedCache = this.mergeSelectedEntries(this.selectedCache, value);
      this._model.hidden = value.dropdown ? hidden : false;
      this.submitOnChange = this._model.submitOnChange;
      this._model.objectHeight = this._model.dropdown
         ? this._model.titleFormat.height : this._model.objectFormat.height;

      // Reset number of values displayed when the model updates
      this.visibleValues = value.objectType == "VSSelectionList"
         ? VSSelection.MAX_VALUES_DISPLAYED_INCREMENT * 5 : 10000;

      if(value) {
         if(value.objectType === "VSSelectionTree" && (<VSSelectionTreeModel> value).root) {
            this.fillValue((<VSSelectionTreeModel> value).root);
         }
         else if((<VSSelectionListModel> value).selectionList &&
            (<VSSelectionListModel> value).selectionList.selectionValues != null)
         {
            (<VSSelectionListModel> value).selectionList.selectionValues
               .forEach(a => this.fillValue(a));
         }
      }

      if(!this.controller || this.controller.model.absoluteName != value.absoluteName) {
         if(value && value.objectType === "VSSelectionTree") {
            let treeModel: VSSelectionTreeModel = <VSSelectionTreeModel> value;
            let tree: SelectionTreeController = new SelectionTreeController(
               this.viewsheetClient, this.formDataService, value.absoluteName);
            tree.model = treeModel;
            this.controller = tree;
         }
         else {
            let listModel: VSSelectionListModel = <VSSelectionListModel> value;
            let list: SelectionListController = new SelectionListController(
               this.viewsheetClient, this.formDataService, value.absoluteName, this.http);
            list.model = listModel;
            this.controller = list;

            if(!this.adhocFilterListener && listModel.adhocFilter && !listModel.container) {
               this.adhocFilterListener = this.adhocFilterService.showFilter(
                  this.elementRef, listModel.absoluteName, () => this.adhocFilterListener = null,
                  () => !this.model.maxMode);
            }
         }
      }
      else {
         this.controller.model = value;
         // if model is refreshed, do not save unapplied selections
         this.controller.unappliedSelections = [];
      }

      let selectionModel = this.controller?.model;

      if(selectionModel?.objectType === "VSSelectionTree" && selectionModel?.expandAll &&
         (!this.scriptApplied || this.viewer || treeItemChanged))
      {
         (<SelectionTreeController> this.controller).expandAllNodes();
         this.scriptApplied = true;
      }

      this.controller.indent = this.controller.model.levels > 1 ?
         VSSelection.TREE_INDENT : VSSelection.LIST_INDENT;

      this.controller.hideExcludedValues();
      this.updateSelectionValues();
      this.updateListSelectedString();
      this.calcCellWidth();
      // Add non-positive margin to title cell and selection cells so that their border
      // appears on top
      const titleBorders = this._model.titleFormat.border;
      const objectBorders = this._model.objectFormat.border;

      if(this.inContainer) {
         if(value.dropdown) {
            objectBorders.bottom = null;
         }

         this.topMarginTitle = -(Tool.getMarginSize(titleBorders.top) +
            Tool.getMarginSize(objectBorders.top));
         this.leftMarginTitle = -(Tool.getMarginSize(titleBorders.left) +
            Tool.getMarginSize(objectBorders.left));
      }
      else {
         this.topMarginTitle = -Tool.getMarginSize(titleBorders.top);
         this.leftMarginTitle = -Math.min(Tool.getMarginSize(titleBorders.left),
            Tool.getMarginSize(objectBorders.left));
      }

      if(this.selectionValues && this.selectionValues.length) {
         const cellFormat: VSFormatModel = this.controller.getCellFormat(this.selectionValues[0]);

         if(cellFormat) {
            let margin = Math.min(Tool.getMarginSize(cellFormat.border.left),
               Tool.getMarginSize(objectBorders.left));
            this.leftMargin = margin === 0 ? 0 : -margin;
            margin = -Math.min(Tool.getMarginSize(cellFormat.border.right),
               Tool.getMarginSize(objectBorders.right));
            this.rightMargin = margin === 0 ? 0 : -margin;
         }
      }

      this.updatePosition();

      const totalCellHeight: number = this.selectionValues.length * this.cellHeight;
      this.scrollbarVisible = totalCellHeight > this.getBodyHeight();

      if(this.inContainer) {
         this.model.objectFormat.height = this.height;
      }

      // set context menu cell when set model, for 'menu actions' button.
      this.setContextMenuCell();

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

   get model(): VSSelectionBaseModel {
      return this._model;
   }

   get disPlayZIndex(): number {
      if(!this.viewer) {
         return null;
      }

      if(this.model.dropdown && !this.isHidden) {
         return this.model.objectFormat.zIndex + 9999;
      }

      let pop = this.popService.isCurrentPopComponent(this.model?.absoluteName, this.model?.container);

      if(pop && this.model.maxMode && this.mobileDevice) {
         return this.model.objectFormat.zIndex + (this.model.container ? 9999 : 9998);
      }

      return this.model.objectFormat.zIndex;
   }

   // optimization, fill in default values omitted in json
   private fillValue(value: SelectionValueModel) {
      if(value.level == null) {
         value.level = 0;
      }

      if(value.label == null) {
         value.label = value.value;
      }

      if(value.formatIndex == null) {
         value.formatIndex = 0;
      }

      if(value.state == null) {
         value.state = SelectionValue.STATE_COMPATIBLE;
      }

      if((<any> value).selectionList) {
         (<CompositeSelectionValueModel> value).selectionList.selectionValues
            .forEach(a => this.fillValue(a));
      }
   }

   setContextMenuCell(): void {
      if(this.selectedCells.size == 1 && this.selectionValues.length > 0) {
         for(let cell of this.selectionValues) {
            let identifier: string = this.getIdentifier(cell);

            if(this.selectedCells.has(identifier)) {
               this.model.contextMenuCell = cell;

               return;
            }
         }
      }
   }

   get showScroll(): boolean {
      return !this.isHidden &&
         // hide scrollbar in selection container so the right resize handle is not covered.
         (this.selectedCells.size == 0 || !this.inContainer || this.context.preview || this.context.viewer) &&
         this.getBodyHeight() < this.scrollHeight;
   }

   get isHidden(): boolean {
      return SelectionBaseController.isHidden(this.model);
   }

   get height(): number {
      return this.model.dropdown && SelectionBaseController.isHidden(this.model) ?
         this.model.titleFormat.height : this.model.objectFormat.height;
   }

   get width(): number {
      return this.model.objectFormat.width -
         // see editable-object-container.component.html style.width
         (this.selected && this.model.containerType == "VSSelectionContainer" ? 2 : 0);
   }

   @Input()
   get actions(): AbstractVSActions<VSSelectionBaseModel> {
      return this._actions;
   }

   set actions(value: AbstractVSActions<VSSelectionBaseModel>) {
      if(this.actionSubscription) {
         this.actionSubscription.unsubscribe();
         this.actionSubscription = null;
      }

      this._actions = value;

      if(value) {
         this.actionSubscription = value.onAssemblyActionEvent.subscribe((event) => {
            switch(event.id) {
            case "selection-list unselect":
            case "selection-tree unselect":
               this.onUnselect();
               break;
            case "selection-list hide":
            case "selection-tree hide":
               this.onHide();
               break;
            case "selection-list show":
            case "selection-tree show":
               this.onShow();
               break;
            case "selection-list reverse":
            case "selection-tree reverse":
               this.onReverse();
               break;
            case "selection-list sort":
            case "selection-list sort-asc":
            case "selection-list sort-desc":
            case "selection-tree sort":
            case "selection-tree sort-asc":
            case "selection-tree sort-desc":
               this.onSort();
               break;
            case "selection-list search":
            case "selection-tree search":
               this.toggleSearchDisplay();
               break;
            case "selection-list open-max-mode":
            case "selection-list close-max-mode":
            case "selection-tree open-max-mode":
            case "selection-tree close-max-mode":
               this.toggleMaxMode();
               break;
            case "selection-list apply":
            case "selection-tree apply":
               this.controller.applySelections();
               break;
            case "selection-list viewer-remove-from-container":
               this.removeChild.emit();
               break;
            case "selection-tree select-subtree":
               this.onSelectSubtree();
               break;
            case "selection-tree clear-subtree":
               this.onClearSubtree();
               break;
            case "selection-list select-all":
            case "selection-tree select-all":
               this.onSelectAll();
               break;
            case "menu actions":
               let hiddenItem: string[] = [];

               if(this.viewer) {
                  hiddenItem.push("selection-tree select-subtree");
                  hiddenItem.push("selection-tree clear-subtree");
               }

               VSUtil.showDropdownMenus(event.event, this.getMenuActions(),
                                        this.dropdownService, hiddenItem, false, this.model.vizModern);
               break;
            case "selection-list show-format-pane":
            case "selection-tree show-format-pane":
               this.onOpenFormatPane.emit(this.model);
               break;
            case "more actions":
               VSUtil.showDropdownMenus(event.event, this.getMoreActions(),
                  this.dropdownService, [], this.model.vizModern, this.model.vizModern);
               break;
            }
         });
      }
   }

   ngAfterViewInit(): void {
      this.zone.runOutsideAngular(() => {
         const btn = this.quickSwitchOverlay.nativeElement;

         this._overlayMouseLeaveUnlisten = this.renderer.listen(
            btn, "mouseleave", (event: MouseEvent) => {
               if(!this.isQuickSwitchRetainTarget(event.relatedTarget as Node | null)) {
                  this._hideOverlay();
               }
            }
         );

         // The button (z-index 200, pointer-events: auto) sits above scrollBody and consumes
         // wheel events before they reach the (wheel) binding on scrollBody.
         this._overlayWheelUnlisten = this.renderer.listen(
            btn, "wheel", (event: WheelEvent) => {
               this.wheelScrollHandler(event);
            }
         );
      });
   }

   ngOnInit() {
      if(!!this.globalSubmitService) {
         this.subscriptions.add(this.globalSubmitService.globalSubmit()
            .subscribe(eventSource => {
               if(!this.model.submitOnChange) {
                  this.controller.applySelections(eventSource);
               }
         }));

         this.subscriptions.add(this.globalSubmitService.updateSelections()
            .subscribe(changes => {
               let changeCells = changes.get(this.model.absoluteName);

               if(!changeCells || changeCells.length == 0) {
                  return;
               }

               if(this.model.submitOnChange) {
                  this.controller.unappliedSelections.push(...changeCells);
                  this.controller.applySelections();
               }
               else {
                  this.controller.updateStatusByValues(changeCells);
                  this.changeDetectorRef.detectChanges();
               }
            }));
      }
   }

   ngOnDestroy(): void {
      if(this.actionSubscription) {
         this.actionSubscription.unsubscribe();
         this.actionSubscription = null;
      }

      this.adhocFilterListener?.();
      this.kbDisarmRefocus();

      if(this.subscriptions) {
         this.subscriptions.unsubscribe();
         this.subscriptions = null;
      }

      if(this.unApplySubscription) {
         this.unApplySubscription.unsubscribe();
         this.unApplySubscription = null;
      }

      this._overlayMouseLeaveUnlisten?.();
      this._overlayMouseLeaveUnlisten = null;
      this._overlayWheelUnlisten?.();
      this._overlayWheelUnlisten = null;
      // Clears _scrollbarMouseLeaveUnlisten and the inline width on .selection-list
      // in one place rather than duplicating that cleanup here.
      this._hideOverlay();

      super.ngOnDestroy();
   }

   public setQuickSwitchHover(
      cellElement: Element | null,
      singleSelection: boolean,
      clickCallback: (() => void) | null
   ): void {
      this.zone.runOutsideAngular(() => {
         if(!cellElement) {
            this._hideOverlay();
            return;
         }

         const btn = this.quickSwitchOverlay?.nativeElement;

         if(!btn) {
            return;
         }

         this._quickSwitchClickCallback = clickCallback;
         this._currentHoverElement = cellElement;
         this._currentSingleSelection = singleSelection;

         // Show the icon representing the mode the user will switch TO:
         //   currently single → clicking switches to multi  → show select-multi-icon
         //   currently multi  → clicking switches to single → show select-single-icon
         const icon = this.quickSwitchOverlayIcon?.nativeElement;

         if(icon) {
            this.renderer.removeClass(icon, singleSelection ? "select-single-icon" : "select-multi-icon");
            this.renderer.addClass(icon, singleSelection ? "select-multi-icon" : "select-single-icon");
         }

         const switchTip = singleSelection ? "_#(js:multi.switchTip)" : "_#(js:single.switchTip)";
         this.renderer.setAttribute(btn, "title", switchTip);
         this.renderer.setAttribute(btn, "aria-label", switchTip);

         // Render button at natural width so offsetWidth can be measured.
         this.renderer.setStyle(btn, "display", "flex");

         const listEl = (this.elementRef.nativeElement as Element)
            .querySelector(".selection-list");

         if(!listEl) {
            return;
         }
         // Reset the locked width before measuring so getBoundingClientRect returns the
         // natural width rather than the previously-locked value.
         this.renderer.removeStyle(listEl, "width");

         const listRect = listEl.getBoundingClientRect();
         const cellRect = cellElement.getBoundingClientRect();
         const btnWidth = btn.offsetWidth;
         // getBoundingClientRect() returns viewport px; offsetWidth returns CSS layout px.
         // Divide by scale to convert viewport px → CSS px when setting inline styles.
         const scale = this.scale || 1;
         const scrollbarAdjust = this.showScroll ? this.scrollbarWidth : 0;
         const listWidthCss = listRect.width / scale;

         // Float the button over the hovered cell using its semi-transparent background.
         // Cells with a measure (text/bar): anchor at the start of the measure area
         // (.selection-list-cell-label's right edge) so the label stays fully visible —
         // .selection-list-cell-content collapses to 0px width because its children are
         // absolutely positioned, so its own bounding rect cannot be used.  Label-only
         // cells: anchor at the right edge of the hovered cell, clamped to the list's right
         // edge (minus scrollbar) so the button stays in bounds for indented tree cells and
         // last-column cells alike.
         //
         // labelEl is rendered unconditionally in selection-list-cell.component.html, so
         // the (measureContentEl && !labelEl) case is unreachable; the else branch's
         // cell-rect math is the safe fallback if a future template change ever changes
         // that.
         const measureContentEl = cellElement.querySelector(".selection-list-cell-content");
         const labelEl = cellElement.querySelector(".selection-list-cell-label") as HTMLElement | null;
         let leftCss: number;

         if(measureContentEl && labelEl) {
            leftCss = (labelEl.getBoundingClientRect().right - listRect.left) / scale;
         }
         else {
            const cellRightCss = (cellRect.right - listRect.left) / scale;
            leftCss = Math.min(cellRightCss - btnWidth, listWidthCss - scrollbarAdjust - btnWidth);
         }

         this.renderer.setStyle(btn, "left", Math.max(0, leftCss) + "px");
         this.renderer.setStyle(btn, "right", "auto");
         // Lock the list width so the button's containing block stays stable between
         // synchronous positioning and the next paint frame.  Without this the list can
         // collapse to 0px and resolve the button's left offset against the wrong width.
         this.renderer.setStyle(listEl, "width", listWidthCss + "px");

         this.renderer.setStyle(btn, "top", (cellRect.top - listRect.top) / scale + "px");
         this.renderer.setStyle(btn, "height", cellRect.height / scale + "px");

         // Hide the overlay when the mouse leaves the scrollbar to outside the list.
         this._scrollbarMouseLeaveUnlisten?.();
         const scrollbarEl = this.verticalScrollWrapper?.nativeElement;

         if(scrollbarEl) {
            this._scrollbarMouseLeaveUnlisten = this.renderer.listen(
               scrollbarEl, "mouseleave", (ev: MouseEvent) => {
                  if(!this.isQuickSwitchRetainTarget(ev.relatedTarget as Node | null)) {
                     this._hideOverlay();
                  }
               }
            );
         }
      });
   }

   private _hideOverlay(): void {
      const btn = this.quickSwitchOverlay?.nativeElement;

      if(!btn) {
         return;
      }

      this.renderer.removeStyle(btn, "display");
      this.renderer.removeStyle(btn, "top");
      this.renderer.removeStyle(btn, "height");
      this.renderer.removeStyle(btn, "left");
      this.renderer.removeStyle(btn, "right");
      const listEl = (this.elementRef.nativeElement as Element).querySelector(".selection-list");

      if(listEl) {
         this.renderer.removeStyle(listEl, "width");
      }

      this._quickSwitchClickCallback = null;
      this._currentHoverElement = null;
      this._currentSingleSelection = false;
      this._scrollbarMouseLeaveUnlisten?.();
      this._scrollbarMouseLeaveUnlisten = null;
   }

   public clearQuickSwitchHoverIfOwner(cellElement: Element | null): void {
      if(cellElement && cellElement === this._currentHoverElement) {
         this._hideOverlay();
      }
   }

   // Returns true when a mouseleave relatedTarget should keep the overlay visible
   // (moved to the overlay button, a list cell, or the scrollbar).
   public isQuickSwitchRetainTarget(node: Node | null): boolean {
      if(!node) {
         return false;
      }

      // Keep the overlay visible as long as the pointer stays within this component.
      // This covers the scroll body, the overlay button itself, the scrollbar, and also
      // the selection list header buttons (sort/filter/menu) that the pointer may pass
      // through on the way to the overlay button.
      return (this.elementRef.nativeElement as Element).contains(node);
   }

   public onQuickSwitchClick(event: MouseEvent): void {
      event.stopPropagation();

      if(this._quickSwitchClickCallback) {
         this._quickSwitchClickCallback();
         // Refresh the button optimistically with the toggled state. model.singleSelection is
         // only updated after the server responds, so we cannot read it here.
         if(this._currentHoverElement) {
            this.setQuickSwitchHover(
               this._currentHoverElement, !this._currentSingleSelection, this._quickSwitchClickCallback
            );
         }
      }
   }

   // Get the hidden state if the selection is being displayed as a dropdown
   // If the model is not set or the "Show As" was just changed from list to dropdown,
   // hidden is true
   // Otherwise hidden is the same as it was before the model changed
   private getHidden(newDropdownState: boolean): boolean {
      if(this._model) {
         if(newDropdownState && !this._model.dropdown) {
            return true;
         }

         return this._model.hidden;
      }

      return newDropdownState;
   }

   getTitleHeight(): number {
      const height = this.model.titleFormat.height;

      // closed standalone dropdown is all header; keep it inside the object's own border
      if(this.closedStandaloneDropdownWithBottomBorder) {
         return height - Tool.getMarginSize(this._model.objectFormat.border.top) -
            Tool.getMarginSize(this._model.objectFormat.border.bottom);
      }

      return height;
   }

   private get closedStandaloneDropdownWithBottomBorder(): boolean {
      return !this.inContainer && !!this.model.dropdown && this.isHidden &&
         Tool.getMarginSize(this.model.objectFormat?.border?.bottom) > 0;
   }

   getTitleWidth(): number {
      const leftMargin: number = Tool.getMarginSize(this._model.objectFormat.border.left);
      const rightMargin: number = Tool.getMarginSize(this._model.objectFormat.border.right);
      const rightTitleMargin: number = Tool.getMarginSize(this._model.titleFormat.border.right);
      const leftTitleMargin: number = Tool.getMarginSize(this._model.titleFormat.border.left);
      const titlew: number = this.model.titleFormat.width;

      if(leftMargin == 0 && rightMargin == 0) {
         return this.inContainer ? titlew - 2 : titlew;
      }
      else {
         let titleWidth = titlew - leftMargin - rightMargin;
         titleWidth += (rightMargin != 0 ? rightTitleMargin : 0);
         titleWidth += (leftMargin != 0 ? leftTitleMargin : 0);
         return titleWidth;
      }
   }

   getTitleCellHeight(): number {
      const bottomMargin: number = Tool.getMarginSize(this.headerBorderBottomEffective) || 0;
      const topMargin: number = Tool.getMarginSize(this.model.titleFormat.border.top);
      return this.getTitleHeight() - bottomMargin - topMargin;
   }

   /**
    * The card inset the rows sit inside, per axis, or zero where this assembly takes none. The
    * dropdown panel is sized from the cell height rather than from the card, so vertically it has
    * no card band to sit inside; its width still comes off the card and keeps the inset. A
    * container takes no inset of its own, so a child inside one insets exactly as it would
    * standing alone. Both the body's size and its origin read this one answer, so the body can
    * never be shrunk by a band it is not also moved into - that would leave the rows flush to the
    * border with dead space opposite, which is the complaint the inset exists to remove.
    */
   private getBodyInset(): TablePadding {
      const inset = this._model?.padding;

      if(!inset || this.ddModern) {
         return ZERO_INSET;
      }

      return this.model.dropdown && !this.model.maxMode
         ? { top: 0, left: inset.left, bottom: 0, right: inset.right } : inset;
   }

   /** The body's left origin inside the card: exactly what getBodyWidth() takes off. */
   getContentLeft(): number {
      return this.getBodyInset().left;
   }

   /**
    * The title text's left padding, over the first row's leading glyph: a multi-level tree's root
    * toggle, else the checkbox. Null keeps today's title on a legacy list, a container child and
    * a centered or right-aligned title.
    */
   getTitleTextLeft(): number {
      const hAlign = this.model.titleFormat?.hAlign;

      if(!this.model.vizModern || this.inContainer || hAlign === "center" || hAlign === "right") {
         return null;
      }

      // the modern dropdown's title sits inside its field, not over the panel's checkboxes
      if(this.ddModern) {
         return VSSelection.DD_FIELD_TEXT_LEFT;
      }

      const indent = this.controller.indent === VSSelection.TREE_INDENT ?
         0 : VSSelection.LIST_INDENT;
      return this.getContentLeft() + VSSelection.CELL_CONTAINER_MARGIN + indent;
   }

   /** The body's top origin under the title: exactly what getBodyHeight() takes off. */
   getContentTop(): number {
      return this.getBodyInset().top;
   }

   getBodyHeight(): number {
      const bottomMargin: number = Tool.getMarginSize(this._model.objectFormat.border.bottom);
      const topMargin: number = Tool.getMarginSize(this._model.objectFormat.border.top);
      const offset = Math.max(0, bottomMargin + topMargin + this.topMarginTitle);
      const searchOffset = this.searchRowDisplayed ? this.model.titleFormat.height : 0;
      const inset = this.getBodyInset();
      const insetY = inset.top + inset.bottom;
      return this.inContainer ?
         this.model.objectFormat.height - this.model.titleFormat.height - searchOffset - insetY :
         this.model.dropdown && !this.model.maxMode
            ? this.cellHeight * this.model.listHeight - searchOffset
            : this.model.objectFormat.height -
            (!this.viewer || this.model.titleVisible ? this.model.titleFormat.height : 0) - offset - searchOffset -
            insetY;
   }

   getBodyWidth(): number {
      const bodyw: number = this.model.objectFormat.width -
         Tool.getMarginSize(this.model.objectFormat.border.right) -
         Tool.getMarginSize(this.model.objectFormat.border.left) -
         this.leftMargin - this.rightMargin;
      const inset = this.getBodyInset();
      const insetX = inset.left + inset.right;

      if(this.leftMargin == 0 && this.rightMargin == 0 && this.inContainer) {
         return bodyw - 2 - (this.selected ? 2 : 0) - insetX;
      }

      return bodyw - insetX;
   }

   calcCellWidth(): void {
      if(!this.model) {
         return;
      }

      let width: number = this.getBodyWidth();
      let cols: number = 1;

      if(this.model.objectType === "VSSelectionList") {
         cols = (<VSSelectionListModel> this.model).numCols; // User defined cols
         const maxCols: number = this.selectionValues && this.selectionValues.length || 0;
         cols = Math.max(1, Math.min(cols, maxCols));
      }

      this.cellWidth = Math.floor(width / cols);
   }

   updateListSelectedString(): void {
      this.listSelectedString = null;

      if(this.model.objectType === "VSSelectionList") {
         let selectionValues = this.controller.model.selectionList.selectionValues;

         for(let i = 0; i < selectionValues.length; i++) {
            let v = selectionValues[i];
            if(v.state == 1 || v.state == 9 || v.state == 10) {
               let label = v.label == undefined ? "" : v.label;

               if(this.listSelectedString == null) {
                  this.listSelectedString = label;
               }
               else {
                  this.listSelectedString += ", " + label;
               }
            }
         }
      }

      if(this.listSelectedString == null) {
         this.listSelectedString = "(none)";
      }
   }

   /**
    * Whether the title row shows the CURRENT SELECTION beside the title.
    *
    * A list inside a VSSelectionContainer has always shown it. A standalone DROPDOWN now does too:
    * dropdown mode collapses the whole control to its title row, so with this hidden the user sees
    * "Customer" and nothing at all telling them two customers are ticked -- the selection is only
    * discoverable by re-opening the popup. It is the same one-line summary the container already
    * renders, produced by the same updateListSelectedString() (which already ran unconditionally on
    * every model refresh, container or not, so nothing here can go stale as the selection changes).
    *
    * Deliberately NOT extended to a standalone list in LIST mode: there the values are visible in
    * the list itself, so a summary would be redundant and would only steal width from the title.
    */
   get selectedTextVisible(): boolean {
      return !!this.listSelectedString && (!!this.model.container || this.model.dropdown);
   }

   /**
    * The share of the title row's width given to the title, the rest going to the selected values.
    *
    * VSSelectionBaseModel defaults titleRatio to 1 and only VSSelectionListModel overwrites it (with
    * 0.5) when the list is inside a CurrentSelectionVSAssembly -- there is no server-side knob for a
    * standalone control. Un-gating the selected-values div without this would therefore render it at
    * width 0 / max-width 0%, i.e. invisible, which looks exactly like the feature not working.
    * STANDALONE_TITLE_RATIO is the same 0.5 the container path falls back to, so both cases split
    * the row the same way.
    */
   get effectiveTitleRatio(): number {
      return this.model.container ? this.model.titleRatio : VSSelection.STANDALONE_TITLE_RATIO;
   }

   updateTitle(newTitle: string): void {
      if(!this.viewer) {
         this.model.title = newTitle;
         let event: ChangeVSObjectTextEvent = new ChangeVSObjectTextEvent(
            this.model.absoluteName, this.model.title);

         this.viewsheetClient.sendEvent(URI_CHANGE_TITLE, event);
      }
   }

   get pendingSubmit(): boolean {
      return this.controller.unappliedSelections.length > 0;
   }

   // Add asterisk to end of displayed title if selection is set as a dropdown and at least one
   // selection list cell is selected
   getTitle(): string {
      return this.model.title || "";
   }

   onSelectSubtree() {
      const state = this.model.contextMenuCell.state | SelectionValue.STATE_SELECTED;
      (<SelectionTreeController> this.controller).selectSubtree(this.model.contextMenuCell, state);

      if(!this.model.submitOnChange) {
         this.changeDetectorRef.detectChanges();
      }
   }

   onClearSubtree(): void {
      const state = this.model.contextMenuCell.state & ~SelectionValue.STATE_SELECTED;

      if(this.isParentIDTree()) {
         (<SelectionTreeController> this.controller).selectSubtree(this.model.contextMenuCell,
            state);
      }
      else {
         if(this.isCompositeValue(this.model.contextMenuCell) &&
            this.isValueSingleSelection(this.model.contextMenuCell))
         {
            (<SelectionTreeController> this.controller)
               .clearSingleCellSubTree(<CompositeSelectionValueModel> this.model.contextMenuCell);
         }
         else {
            (<SelectionTreeController> this.controller).setSubtree(this.model.contextMenuCell,
               state);
         }
      }

      if(!this.model.submitOnChange) {
         this.changeDetectorRef.detectChanges();
      }
   }

   toggleMaxMode(): void {
      let event: MaxObjectEvent = new MaxObjectEvent(this.model.absoluteName,
         this.model.maxMode ? null : this.container);

      this.viewsheetClient.sendEvent(SELECTION_MAX_MODE_URL, event);
      this.maxModeChange.emit(
         {assembly: this.model.absoluteName, maxMode: !this.model.maxMode});

      if(this.isHidden && !this.model.maxMode) {
         this.controller.showSelf();
      }
   }

   onSearch() {
      this.clearNavSelection();
      this.lastCellSelectedIndex = FocusRegions.SEARCH_BAR;
      this.updateMiniToolbarFocus(false);
      this.changeDetectorRef.detectChanges();
      let elementRef = this.selectionListSearchInputElementRef;

      setTimeout(function() {
         elementRef.nativeElement.focus();
      }, 200);
   }

   toggleSearchDisplay() {
      this.model.searchDisplayed = !this.model.searchDisplayed;

      if(this.model.searchDisplayed) {
         this.onSearch();
      }
      else {
         this.changeDetectorRef.detectChanges();
      }
   }

   onSearchKeyUp() {
      clearTimeout(this.searchTimer);
      this.searchPending = true;
      this.searchTimer = setTimeout(() => {
         this.searchPending = false;
         this.controller.searchSelections(this.model.searchString);
      }, 500);
   }

   preventPropagation(event: KeyboardEvent) {
      if(event.keyCode === 32) {
         event.stopPropagation();
      }
   }

   /** Escape in the search field closes the search bar, as the menu's Show Search Bar toggle does. */
   onSearchEscape(event: Event) {
      if(this.model.searchDisplayed) {
         event.stopPropagation();
         this.toggleSearchDisplay();
      }
   }

   onCloseSearch() {
      this.controller.searchSelections("");
   }

   onSort() {
      this.controller.sortSelections();
   }

   onReverse() {
      if(this.submitOnChange) {
         this.controller.reverseSelections();
      }
      else {
         let submitOnchange = this.model.submitOnChange;
         this.model.submitOnChange = false;
         let selectionList: SelectionListModel = this.getSelectionList();

         if(!selectionList || !selectionList.selectionValues) {
            return;
         }

         if(this.model.objectType === "VSSelectionList") {
            this.reverseSelectionList(selectionList.selectionValues);
         }
         else if(this.model.objectType === "VSSelectionTree") {
            this.reverseSelectionTree(selectionList.selectionValues);
         }

         this.model.submitOnChange = submitOnchange;
         this.changeDetectorRef.detectChanges();
      }
   }

   onUnselect() {
      if(this.submitOnChange) {
         this.controller.clearSelections();
         this.controller.unappliedSelections = [];
      }
      else {
         let selectionList: SelectionListModel = this.getSelectionList();

         if(!selectionList || !selectionList.selectionValues) {
            return;
         }

         this.selectAll(selectionList.selectionValues, false, true);
         this.changeDetectorRef.detectChanges();
      }
   }

   private getSelectionList(): SelectionListModel {
      let selectionList: SelectionListModel;

      if(this.model && this.model.objectType === "VSSelectionList") {
         selectionList = (<VSSelectionListModel> this.model).selectionList;
      }
      else {
         let root: CompositeSelectionValueModel = (
             <VSSelectionTreeModel> this.model).root;

         if(!root || !root.selectionList) {
            return null;
         }

         selectionList = root.selectionList;
      }

      return selectionList;
   }

   private reverseSelectionList(selectionValues: SelectionValueModel[]): void {
      for(let i = 0; i < selectionValues.length; i++) {
         const selectionValue = selectionValues[i];
         this.updateSelectionState(selectionValue);
      }
   }

   private reverseSelectionTree(selectionValues: SelectionValueModel[]) {
      let reverseSelected: SelectionValueModel[] = [];
      this.reverseSelectionTree0(selectionValues, reverseSelected);

      reverseSelected.forEach(reverse => {
         let state = reverse.state;
         state = state & ~SelectionValue.STATE_SELECTED;
         this.controller.selectionStateUpdated(reverse, state);
      });

      this.changeDetectorRef.detectChanges();
   }

   private reverseSelectionTree0(selectionValues: SelectionValueModel[] ,
                                 reverseSelected: SelectionValueModel[]): SelectionValueModel[]
   {
      let reverse: SelectionValueModel[] = [];

      for(let i = 0; i < selectionValues.length; i++) {
         const selectionValue = selectionValues[i];
         let state = selectionValue.state;

         if(!SelectionValue.isSelected(state)) {
            if(SelectionValue.isExcluded(state)) {
               state = SelectionValue.applyWasExcluded(state);
            }

            state = state & ~SelectionValue.STATE_EXCLUDED;
            state = state | SelectionValue.STATE_SELECTED;
            this.controller.selectionStateUpdated(selectionValue, state);
            reverse.push(selectionValue);

            if(isCompositeSelectionValue(selectionValue) &&
                selectionValue.selectionList.selectionValues &&
                selectionValue.selectionList.selectionValues.length > 0)
            {
               this.selectAll(selectionValue.selectionList.selectionValues, true);
            }
         }
         else {
            if(isCompositeSelectionValue(selectionValue) &&
                selectionValue.selectionList.selectionValues &&
                selectionValue.selectionList.selectionValues.length > 0)
            {
               selectionValue.selectionList.selectionValues
                   .forEach(v => v.parentNode = selectionValue);
               let reverseChildren =
                   this.reverseSelectionTree0(selectionValue.selectionList.selectionValues,
                       reverseSelected);

               if(reverseChildren.length > 0) {
                  reverse.push(selectionValue);
               }
               else {
                  reverseSelected.push(selectionValue);
               }
            }
            else {
               reverseSelected.push(selectionValue);
            }
         }
      }

      return reverse;
   }

   onHide() {
      if(this.inContainer) {
         this.controller.hideChild();
      }
      else {
         this.controller.hideSelf();
      }
   }

   onShow() {
      if(this.inContainer) {
         this.controller.showChild();
      }
      else {
         this.controller.showSelf();

         // Listen for mouseup if the mousedown was not on the viewsheet-pane or
         // viewer-app scrollbar
         this.mouseUpListener = this.renderer.listen(
            "document", "mousedown", (event: MouseEvent) => {
               if(GuiTool.parentContainsClass(<any> event.target, "fixed-dropdown") ||
                  GuiTool.parentContainsClass(<any> event.target, "mobile-toolbar"))
               {
                  return;
               }

               if(!this.elementRef.nativeElement.contains(event.target)) {
                  this.onHide();
                  this.mouseUpListener();
               }
            });
      }
   }

   getActions(): AssemblyActionGroup[] {
      return this._actions ? this._actions.toolbarActions : [];
   }

   getMenuActions(): AssemblyActionGroup[] {
      return this._actions ? this._actions.menuActions : [];
   }

   getMoreActions(): AssemblyActionGroup[] {
      return this._actions ? this._actions.getMoreActions() : [];
   }

   startResize(event: MouseEvent): void {
      if(event.button != 0) {
         return;
      }

      let newWidth: number = this.cellWidth;
      this.prevMouseX = event.pageX;

      this.mouseMoveResizeListener = this.renderer.listen("document", "mousemove",
         (evt: MouseEvent) => {
            let diff: number = evt.pageX - this.prevMouseX;
            newWidth += diff;
            this.resizeCells(diff);
         });

      this.mouseUpResizeListener = this.renderer.listen("document", "mouseup",
         (evt: MouseEvent) => {
            this.cellWidth = newWidth;
            this.mouseMoveResizeListener();
            this.mouseUpResizeListener();
         });
      event.stopPropagation();
      event.preventDefault();
   }

   resizeCells(diff: number): void {
      if(this.viewer) {
         return;
      }

      // user-set number of columns
      const cols: number = (<VSSelectionListModel> this.model).numCols;
      const bodyWidth = this.getBodyWidth();
      const curWidth: number = Math.floor(bodyWidth / cols);
      const width: number = curWidth + diff;

      if(width < 0 || width > bodyWidth) {
         return;
      }

      let columns: number = Math.round(bodyWidth / width);
      columns = Math.min(columns, this.selectionValues && this.selectionValues.length || 0);
      this.resizeColumns = Array(columns).fill(width);
      this.showResizeBoundary(width, false);
   }

   get resizeColumnWidth(): number {
      return Math.floor(this.getBodyWidth() / this.resizeColumns.length);
   }

   @HostListener("document: mouseup")
   onMouseUp() {
      if(!this.viewer && this.resizeColumns.length > 0) {
         let cols: number = this.resizeColumns.length;
         this.updateColumns(cols);
      }

      this.resizeColumns = [];
   }

   onKeyDown(event: KeyboardEvent) {
      if(event.keyCode == 17) {
         this.model.submitOnChange = false;
      }
      else if(event.key === "Escape" && this.ddOpen) {
         this.ddClose(this.elementRef.nativeElement.contains(document.activeElement));
      }
   }

   @HostListener("document: keyup", ["$event"])
   onKeyUp(event: KeyboardEvent) {
      if(event.keyCode == 17) {
         this.model.submitOnChange = this.submitOnChange;

         if(this.submitOnChange) {
            this.controller.applySelections();
         }
      }
   }

   /**
    * Updates the selection state of a cell in response to a user interaction.
    *
    * When `event.toggle` or `event.toggleAll` is `true` (alt-click, quick-switch button, or
    * mobile long-press), the selection mode is toggled (single ↔ multi) and the clicked
    * cell's label is selected as the new anchor. All other cells are cleared. This intentional
    * coupling means the user always has a well-defined anchor cell after a mode switch.
    */
   updateSelectionState(value: SelectionValueModel, event?: {toggle: boolean, toggleAll: boolean}) {
      if(this.mobileDevice && !this.isMaxMode()) {
         return;
      }

      let state: number = value.state;
      const cellSelected = SelectionValue.isSelected(state);
      const toggle: boolean = !!event?.toggle;
      const toggleAll = !!event?.toggleAll;
      let old_singleSelection = this.isValueSingleSelection(value);
      this.updateSingleSelection(value, toggle, toggleAll);
      let curr_singleSelection = this.isValueSingleSelection(value);

      // when toggle and click the selected cell, should keep the selected state.
      if((curr_singleSelection || old_singleSelection) && !cellSelected) {
         state = this.selectCell(state);
      }
      // if not toggle, change cell the state.
      else if(!curr_singleSelection && !old_singleSelection) {
         state = this.updateCellState(cellSelected, state);
      }

      this.controller.selectionStateUpdated(value, state, toggle, toggleAll);

      if(!this.model.submitOnChange && (curr_singleSelection || toggle || toggleAll)) {
         this.updateSelectionValues();
      }

      if(this.model.dropdown && curr_singleSelection && !this.model.maxMode && !toggle && !toggleAll) {
         this.controller.hideSelf();
      }

      if(this.model.submitOnChange) {
         this.changeDetectorRef.detectChanges();
      }
   }

   private updateCellState(cellSelected: boolean, state: number) {
      return cellSelected ? this.unSelectCell(state) : this.selectCell(state);
   }

   private selectCell(state) {
      if(SelectionValue.isExcluded(state)) {
         state = SelectionValue.applyWasExcluded(state);
      }

      state = state & ~SelectionValue.STATE_EXCLUDED;
      state = state | SelectionValue.STATE_SELECTED;

      return state;
   }

   private unSelectCell(state) {
      state = state & ~SelectionValue.STATE_SELECTED;

      if(SelectionValue.wasExcluded(state)) {
         state = state | SelectionValue.STATE_EXCLUDED;
         state = SelectionValue.applyWasNotExcluded(state);
      }

      return state;
   }

   private updateSingleSelection(value: SelectionValueModel, toggle: boolean, toggleAll: boolean) {
      if(!toggle && !toggleAll) {
         return;
      }

      if(this.model.objectType == "VSSelectionList") {
         this.model.singleSelection = !this.model.singleSelection;
      }
      else if(this.model.objectType == "VSSelectionTree") {
         let selectTreeModel = <VSSelectionTreeModel> this.model;

         if(!selectTreeModel.singleSelectionLevels) {
            selectTreeModel.singleSelectionLevels = [];
         }

         let singleSelectionLevels = selectTreeModel.singleSelectionLevels;
         let idx = singleSelectionLevels.indexOf(value.level);

         if(idx == -1) {
            singleSelectionLevels.push(value.level);
         }
         else {
            singleSelectionLevels.splice(idx, 1);
         }

         this.model.singleSelection = singleSelectionLevels.length != 0;
      }
   }

   selectRegion(event: any, index: number, region: CellRegion,
                selectionValue: SelectionValueModel): void
   {
      if(!this.selected && !this.viewer && this.vsInfo && !this.vsInfo.formatPainterMode) {
         return;
      }

      this.lastCellSelectedIndex = index;
      let cell: SelectionValueModel = this.selectionValues[index];
      let identifier: string = this.getIdentifier(cell);

      if(event.ctrlKey || event.shiftKey) {
         if(this.selectedCells.has(identifier)) {
            this.selectedCells.get(identifier).set(region, true);
         }
         else {
            this.selectedCells.set(identifier, new Map<number, boolean>());
            this.selectedCells.get(identifier).set(region, true);
         }
      }
      else {
         // if measure text/bar is already selected, clicking on it again selects the
         // entire cell so it can be selected/resized more easily.
         if(this.selectedCells.has(identifier) && region != CellRegion.LABEL) {
            if(this.selectedCells.get(identifier).get(region)) {
               region = CellRegion.LABEL;
            }
         }

         this.clearMap();
         this.clearSelectedRegion();
         this.selectedCells.set(identifier, new Map<number, boolean>());
         this.selectedCells.get(identifier).set(region, true);
         this.model.contextMenuCell = selectionValue;
      }

      this.selectedCellsChanged();
      this.addDataPath(cell, region);
      this.setOutsideHandlePosition();
   }

   selectTitle(event: MouseEvent): void {
      // select vsobject before select parts
      if(!this.selected && !this.vsInfo.formatPainterMode || this.viewer) {
         return;
      }

      this.model.contextMenuCell = null;
      this.vsInfo.selectAssembly(this.model);

      if(!event.shiftKey && !event.ctrlKey) {
         this.clearMap();
         this.clearSelectedRegion();
         this.model.selectedRegions.push(DataPathConstants.TITLE);
      }
      else if(this.model.selectedRegions.indexOf(DataPathConstants.TITLE) == -1) {
         this.model.selectedRegions.push(DataPathConstants.TITLE);
      }
   }

   isTitleSelected(): boolean {
      return this.model.selectedRegions
         && this.model.selectedRegions.indexOf(DataPathConstants.TITLE) != -1;
   }

   clearSelectedRegion() {
      if(this.model.selectedRegions != null) {
         this.model.selectedRegions.splice(0, this.model.selectedRegions.length);
      }
      else {
         this.model.selectedRegions = [];
      }
   }

   showAllValues(event: MouseEvent): void {
      event.stopPropagation();
      this.controller.showOther = false;
      this.controller.showAllValues();
      this.updateSelectionValues();
      this.updateTable();
   }

   updateSelectionValues(): void {
      const activeId = this.keyActiveIdentifier();
      this.selectionValues = this.controller.visibleValues;
      this.updateTable();
      this.resyncKeyActiveIndex(activeId);

      if(this.controller.model.selectionList) {
         this.measureMin = this.controller.model.selectionList.measureMin;
         this.measureMax = this.controller.model.selectionList.measureMax;
      }
      else if(this.controller.model.root) {
         this.measureMin = this.controller.model.root.selectionList.measureMin;
         this.measureMax = this.controller.model.root.selectionList.measureMax;
      }

      this.measureRatio = this.getMeasureRatio();
      this.selectedCellsChanged();
   }

   public folderToggled() {
      this.updateSelectionValues();
   }

   // Returns a stable key per row/item so Angular's @for reconciler avoids
   // re-rendering unchanged cells. For array rows the first item's value is the
   // key; this assumes selectionValues has no duplicate value strings (true for
   // well-formed dimension data). Falls back to index when value is null/undefined.
   public override trackByIdx(index: number, item: any): any {
      if(Array.isArray(item)) {
         return item[0]?.value ?? index;
      }

      return item?.value ?? index;
   }

   // force selected status to be updated in cells
   private selectedCellsChanged() {
      this.selectedCells = Tool.clone(this.selectedCells);
   }

   get numCols(): number {
      return this.model.objectType === "VSSelectionList" ?
         (<VSSelectionListModel> this.model).numCols : 1;
   }

   getIndex(row: number, col: number): number {
      return row * this.numCols + col;
   }

   updateTable(): void {
      const table: SelectionValueModel[][] = [];
      const ncol = this.numCols;

      if(ncol > 0) {
         const nrow = Math.ceil(this.selectionValues.length / this.numCols);
         let row: SelectionValueModel[] = [];
         let index: number;

         for(let r = 0; r < nrow; r++) {
            for(let c = 0; c < ncol; c++) {
               index = r * ncol + c;
               row.push(this.selectionValues[index]);
            }

            if(row.length > 0) {
               table.push(row);
               row = [];
            }

            if(index >= this.visibleValues) {
               break;
            }
         }
      }

      this.selectionValuesTable = table;
      this.calcCellWidth();
   }

   getMeasureRatio(): number {
      if(this.selectionValues == null || this.selectionValues.length == 0) {
         return null;
      }

      let label: number = 0; // max label length
      let measure: number = 0; // max measure text length
      let measureText: string = ""; // longest measure label

      for(let value of this.selectionValues) {
         label = Math.max(label, value.label.length);

         if(value.measureLabel && value.measureLabel.length > measure) {
            measureText = value.measureLabel;
            measure = value.measureLabel.length;
         }
      }

      // the cell's measure box carries valuePadding as padding-right (#79566)
      this.minTextWidth = measureText
         ? Math.ceil(GuiTool.measureText(measureText, this.model.objectFormat.font)) +
            SelectionListCell.INDENT_SIZE
         : 0;
      const ratio = measure / (label + measure);
      return Math.max(0.25, ratio);
   }

   private setOutsideHandlePosition(): void {
      if(this.model.objectType === "VSSelectionList" && !this.viewer) {
         const numCols = (<VSSelectionListModel> this.model).numCols;
         this.showOutsideResizeHandle = ((this.lastCellSelectedIndex + 1) % numCols) == 0;

         const row = Math.floor(this.lastCellSelectedIndex / numCols);
         this.resizeHandleTop = this.model.titleFormat.height - 4
            + (row + 0.5) * this.cellHeight - this.scrollBody.nativeElement.scrollTop;
      }
   }

   showResizeBoundary(dim: number, heightChange: boolean) {
      this.showResizeBorder = true;
      const numCols = this.model.objectType === "VSSelectionList" ?
         (<VSSelectionListModel> this.model).numCols : 1;
      const row = Math.floor(this.lastCellSelectedIndex / numCols);
      const col = this.lastCellSelectedIndex % numCols;

      this.resizeCellTop = this.cellHeight * row;
      this.resizeCellLeft = this.cellWidth * col;
      this.resizeCellHeight = heightChange ? dim : this.cellHeight;
      this.resizeCellWidth = heightChange ? this.cellWidth : dim;
      this.changeDetectorRef.detectChanges();
   }

   updateCellHeight(): void {
      this.showResizeBorder = false;

      let vsEvent: VSSetCellHeightEvent =
         new VSSetCellHeightEvent(this.model.absoluteName, this.model.cellHeight);
      this.viewsheetClient.sendEvent(URI_UPDATE_CELL_HEIGHT, vsEvent);
      this.changeDetectorRef.detectChanges();
   }

   updateMeasures(event: {text: number, bar: number}): void {
      let vsEvent: VSSetMeasuresEvent =
         new VSSetMeasuresEvent(this.model.absoluteName, event.text, event.bar);
      this.viewsheetClient.sendEvent(URI_UPDATE_MEASURE_SIZE, vsEvent);
   }

   updateColumns(cols: number): void {
      this.showResizeBorder = false;
      (<VSSelectionListModel> this.model).numCols = cols;
      this.setOutsideHandlePosition();
      this.changeDetectorRef.detectChanges();

      let event: VSObjectEvent = new VSObjectEvent(this.model.absoluteName);
      this.viewsheetClient.sendEvent(URI_CHANGE_COL_COUNT + cols, event);
      this.changeDetectorRef.detectChanges();
   }

   updateTitleRatio(ratio: number): void {
      let event: VSObjectEvent = new VSObjectEvent(this.model.container);
      this.viewsheetClient.sendEvent(URI_UPDATE_TITLE_RATIO + ratio, event);
   }

   private addDataPath(cell: SelectionValueModel, region: CellRegion): void {
      let path: TableDataPath;
      let isFolder: boolean = cell && "selectionList" in cell;

      if(region == CellRegion.MEASURE_TEXT) {
         path = Tool.clone(DataPathConstants.MEASURE_TEXT);
         path.level = cell.level;
      }
      else if(region == CellRegion.MEASURE_BAR) {
         path = Tool.clone(DataPathConstants.MEASURE_BAR);
         path.level = cell.level;
      }
      else if(region == CellRegion.MEASURE_N_BAR) {
         path = Tool.clone(DataPathConstants.MEASURE_N_BAR);
         path.level = cell.level;
      }
      else if(isFolder) {
         path = Tool.clone(DataPathConstants.GROUP_HEADER_CELL);
         path.level = cell.level;
      }
      else {
         path = Tool.clone(DataPathConstants.DETAIL);
      }

      if(this.model.selectedRegions && this.model.selectedRegions.indexOf(path) == -1) {
         this.model.selectedRegions.push(path);
      }
   }

   private getSingleSelection(): SelectionStateModel {
      if(this.model.singleSelection) {
         const firstSelection = this.selectionValues[0];

         if(isCompositeSelectionValue(firstSelection)) {
            const value: string[] = [];
            let selection: SelectionValueModel = firstSelection;

            while(isCompositeSelectionValue(selection) && selection.selectionList.selectionValues.length > 0) {
               value.push(selection.value);
               selection = selection.selectionList.selectionValues[0];
            }

            value.push(selection.value);
            return {value, selected: SelectionValue.isSelected(firstSelection.state)};
         }
         else {
            return {
               value: [firstSelection.value],
               selected: SelectionValue.isSelected(this.selectionValues[0].state)
            };
         }
      }

      return null;
   }

   private clearMap(): void {
      this.selectedCells = new Map<string, Map<number, boolean>>();
   }

   expandList(event: MouseEvent): void {
      event.stopPropagation();
      this.visibleValues += VSSelection.MAX_VALUES_DISPLAYED_INCREMENT;
      this.updateTable();
   }

   private updatePosition(): void {
      if(!this.viewer) {
         this.position = "relative";
      }
      else if(!this.model || !this.model.container ||
              this.model.inEmbeddedViewsheet && !this.model.container)
      {
         this.position = "absolute";
      }
      else {
         this.position = "relative";
      }
   }

   titleResizeMove(height: number): void {
      this.onTitleResizeMove.emit(height);
   }

   titleResizeEnd(): void {
      this.onTitleResizeEnd.emit();
   }

   title2ResizeMove(event: any): void {
      const width: number = event.rect.width;
      const objwidth: number = this.model.objectFormat.width;
      this.model.titleRatio = (objwidth - width) / objwidth;
   }

   title2ResizeEnd(): void {
      this.updateTitleRatio(this.model.titleRatio);
   }

   processExpandTreeNodesCommand(command: ExpandTreeNodesCommand): void {
      if(command.scriptChanged && command.expand && this.controller) {
         (<SelectionTreeController> this.controller).expandAllNodes();
         this.scriptApplied = true;
         this.updateSelectionValues();
      }
   }

   get othersFormat(): VSFormatModel {
      return this.controller.getCellFormat(<SelectionValueModel> { formatIndex: -1 });
   }

   dragStart(event: DragEvent) {
      if(this.editingTitle) {
         event.stopPropagation();
         event.preventDefault();
      }
   }

   /**
    * Keyboard navigation for this component.
    * @param {NavigationKeys} key
    */
   protected navigate(key: NavigationKeys): void {
      this.keyNavFocused = true;

      if(this.miniMenuOpen || key == null) {
         return;
      }

      let index: number = 0;
      const list: boolean = this.model.objectType === "VSSelectionList";
      let step: number = 1;

      if(this.lastCellSelectedIndex == FocusRegions.SEARCH_BAR) {
         if(key == NavigationKeys.RIGHT) {
            index = FocusRegions.CLEAR_SEARCH;
            this.lastCellSelectedIndex = index;

            if(!!this.clearSearch) {
               this.clearSearch.nativeElement.focus();
            }
         }
         else if(key == NavigationKeys.DOWN) {
            index = this.model.dropdown || this.inContainer ? FocusRegions.MENU : 0;
         }
      }
      else if(this.lastCellSelectedIndex == FocusRegions.CLEAR_SEARCH) {
         if(key == NavigationKeys.LEFT) {
            index = FocusRegions.SEARCH_BAR;

            if(!!this.selectionListSearchInputElementRef) {
               this.selectionListSearchInputElementRef.nativeElement.focus();
            }
         }
         else if(key == NavigationKeys.SPACE) {
            this.onCloseSearch();
            index = FocusRegions.CLEAR_SEARCH;
         }
         else if(key == NavigationKeys.DOWN) {
            index = this.model.dropdown || this.inContainer ? FocusRegions.MENU : 0;
         }
      }
      else if(!list && (key == NavigationKeys.LEFT || key == NavigationKeys.RIGHT)) {
         index = this.lastCellSelectedIndex;
         let cell: SelectionValueModel = this.selectionValues[this.lastCellSelectedIndex];

         if(key == NavigationKeys.LEFT && this.controller.isNodeOpen(cell)) {
            this.controller.toggleNode(cell);
            this.updateSelectionValues();
         }
         else if(key == NavigationKeys.RIGHT && !this.controller.isNodeOpen(cell)) {
            this.controller.toggleNode(cell);
            this.updateSelectionValues();
         }
      }
      else if(key == NavigationKeys.SPACE) {
         index = this.lastCellSelectedIndex;

         if(this.lastCellSelectedIndex == FocusRegions.MENU) {
            if(!!this.miniMenu) {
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
               this.miniMenuOpen = true;
            }
         }
         else if(this.lastCellSelectedIndex == FocusRegions.DROPDOWN){
            this.model.hidden ? this.onShow() : this.onHide();
         }
         else {
            let cell: SelectionValueModel = this.selectionValues[this.lastCellSelectedIndex];
            this.updateSelectionState(cell);
         }
      }
      else {
         if(key == NavigationKeys.DOWN) {
            this.updateMiniToolbarFocus(false);
         }

         if(list && (key == NavigationKeys.DOWN || key == NavigationKeys.UP)) {
            step = (<VSSelectionListModel> this.model).numCols;
         }

         if(!!this.selectedCells && this.selectedCells.size != 0) {
            if(key == NavigationKeys.DOWN || key == NavigationKeys.RIGHT) {
               this.lastCellSelectedIndex += step;
               index = this.lastCellSelectedIndex;

               if(index >= this.selectionValues.length) {
                  this.lastCellSelectedIndex = this.selectionValues.length - 1;
                  return;
               }
            }
            else if(key == NavigationKeys.UP || key == NavigationKeys.LEFT) {
               this.lastCellSelectedIndex -= step;
               index = this.lastCellSelectedIndex;

               if(index < 0 && key == NavigationKeys.UP) {
                  this.clearNavSelection();

                  if(this.model.dropdown || this.inContainer) {
                     this.keyNavFocused = true;
                     this.lastCellSelectedIndex =
                        this.ddModern ? FocusRegions.DROPDOWN : FocusRegions.MENU;
                  }
                  else {
                     this.lastCellSelectedIndex = FocusRegions.NONE;
                     this.updateMiniToolbarFocus(true);
                  }

                  return;
               }
               else if(index < 0) {
                  index = 0;
                  this.lastCellSelectedIndex = 0;
               }
            }
         }
         else if(this.model.dropdown || this.inContainer) {
            const open: boolean = !this.model.hidden;

            if(this.model.hidden && key != null &&
               this.lastCellSelectedIndex == FocusRegions.NONE)
            {
               index = this.ddModern ? FocusRegions.DROPDOWN : FocusRegions.MENU;
            }
            else if(!this.model.hidden && key != null &&
               this.lastCellSelectedIndex == FocusRegions.NONE)
            {
               index = 0;
            }
            else if(this.lastCellSelectedIndex == FocusRegions.MENU &&
               key == NavigationKeys.RIGHT)
            {
               index = FocusRegions.DROPDOWN;
            }
            else if(this.lastCellSelectedIndex == FocusRegions.DROPDOWN &&
               key == NavigationKeys.LEFT)
            {
               index = FocusRegions.MENU;
            }
            else if(open && (this.lastCellSelectedIndex == FocusRegions.DROPDOWN ||
                  this.lastCellSelectedIndex == FocusRegions.MENU) &&
               key == NavigationKeys.DOWN)
            {
               index = 0;
            }
            else {
               return;
            }
         }
      }

      if(index >= 0) {
         let cell: SelectionValueModel = this.selectionValues[index];
         let identifier: string = this.getIdentifier(cell);

         this.clearMap();
         this.selectedCells.set(identifier, new Map<number, boolean>());
         this.selectedCells.get(identifier).set(CellRegion.LABEL, true);

         this.scrollNavCellIntoView(index, step);
      }

      if(index == FocusRegions.MENU && !!this.miniMenu) {
         this.miniMenu.nativeElement.focus();
      }
      else if(index == FocusRegions.DROPDOWN && !!this.dropdownToggleRef) {
         this.dropdownToggleRef.nativeElement.focus();
      }

      this.lastCellSelectedIndex = index;
   }

   /** If the cell at `index` is out of view, scrolls the body to it; `step` is the cells per row. */
   private scrollNavCellIntoView(index: number, step: number): void {
      if(!this.scrollBody) {
         return;
      }

      const row: number = Math.ceil((index + 1) / step);
      const height: number = this.cellHeight * row;

      const containerHeight: number = this.getBodyHeight();
      const visible: number =
         containerHeight + this.scrollBody.nativeElement.scrollTop;

      if(visible < height) {
         this.scrollBody.nativeElement.scrollTop = height - containerHeight;
      }
      else if((visible - containerHeight) >= (height - this.cellHeight)) {
         this.scrollBody.nativeElement.scrollTop = height - this.cellHeight;
      }
   }

   public getIdentifier(cell: SelectionValueModel) {
      let id: string = cell.value;

      while(cell.parentNode) {
         cell = cell.parentNode;
         id += ":" + cell.value;
      }

      return id;
   }

   /**
    * Clear selection make by navigating.
    */
   protected clearNavSelection(): void {
      this.clearMap();
      this.lastCellSelectedIndex = FocusRegions.NONE;
      this.keyNavFocused = false;
   }

   miniMenuClosed(): void {
      this.miniMenuOpen = false;
   }

   onSelectAll(): void {
      let submitOnChange = this.model.submitOnChange;

      this.model.submitOnChange = false;
      this.selectAll(this.selectionValues);
      this.model.submitOnChange = submitOnChange;

      if(this.submitOnChange) {
         this.controller.applySelections();
      }
      else {
         this.changeDetectorRef.detectChanges();
      }
   }

   private selectAll(selectionValues: SelectionValueModel[], select: boolean = true,
                     force: boolean = false)
   {
      for(let i = 0; i < selectionValues.length; i++) {
         const selectionValue = selectionValues[i];

         if(force || SelectionValue.isIncluded(selectionValue.state) ||
            SelectionValue.isCompatible(selectionValue.state))
         {
            let stateValue = selectionValue.state & ~SelectionValue.DISPLAY_STATES;

            if(select) {
               stateValue = stateValue | SelectionValue.STATE_SELECTED;
            }
            else {
               stateValue = stateValue & ~SelectionValue.STATE_SELECTED;
            }

            this.controller.selectionStateUpdated(selectionValue, stateValue);
         }

         if(isCompositeSelectionValue(selectionValue) &&
            selectionValue.selectionList.selectionValues)
         {
            selectionValue.selectionList.selectionValues
               .forEach(v => v.parentNode = selectionValue);
            this.selectAll(selectionValue.selectionList.selectionValues, select);
         }
      }
   }

   public resized(): void {
      super.resized();
      this.model.titleFormat.width = this.model.objectFormat.width;
      // OnPush so we need to explicitly call change detection
      // to make sure the table is redrawn to match the new size during resizing
      this.changeDetectorRef.detectChanges();
   }

   // expand cell height on mobile for easier click (matches combobox behavior on mobile)
   public get cellHeight(): number {
      return this.mobileDevice ? Math.max(40, this.model.cellHeight) : this.model.cellHeight;
   }

   // toggle dropdown on entire header on mobile (usability)
   public headerClick() {
      if(this.ddModern) {
         this.ddToggle();
         return;
      }

      if(this.mobileDevice && this.model.dropdown && this.isMaxMode()) {
         if(this.model.hidden) {
            this.onShow();
         }
         else {
            this.onHide();
         }
      }
   }

   private isMaxMode(): boolean {
      if(this.model.maxMode) {
         return true;
      }

      let selectionContainer = this.model.container;
      let containerObj = this.vsInfo.vsObjects.find(obj => obj?.absoluteName === selectionContainer);

      return this.model?.maxMode || !!containerObj && containerObj.objectType === "VSSelectionContainer" &&
         !!(<VSSelectionContainerModel> containerObj).maxMode;
   }

   private isParentIDTree(): boolean {
      return this.model.objectType === "VSSelectionTree" && (<VSSelectionTreeModel> this.model).mode === MODE.ID;
   }

   private isValueSingleSelection(selection: SelectionValueModel) {
      if(this.model.objectType == "VSSelectionList") {
         return this.model.singleSelection;
      }
      else if(this.model.objectType == "VSSelectionTree") {
         return (<VSSelectionTreeModel> this.model).singleSelectionLevels?.indexOf(selection.level) >= 0;
      }

      return false;
   }

   private isCompositeValue(cell: SelectionValueModel): boolean {
      return cell && "selectionList" in cell;
   }

   get leftPos(): number {
      if(!this.model?.maxMode) {
         return this.model.objectFormat.left;
      }

      return this.model.objectFormat.left / (this.scale ?? 1);
   }

   get verticalScrollbarTop(): number {
      const searchOffset = this.searchRowDisplayed ? this.model.titleFormat.height : 0;
      // the track scrolls the body, so it follows the body into the inset
      return (this.model.titleVisible ? this.model.titleFormat.height : 0) + searchOffset +
         this.ddPanelExtra + this.getContentTop();
   }

   /**
    * Calculates the total height of the selection items
    */
   get scrollHeight(): number {
      let h: number = this.cellHeight * Math.ceil(Math.min(this.visibleValues + 2,
         this.selectionValues.length) / this.numCols);

      let othersContainerHeight = (this.selectionValues.length > this.visibleValues &&
         this.model.objectType == "VSSelectionList") || this.controller.showOther ?
         this.cellHeight : 0;

      h = !!this.cellContent ? this.cellContent.nativeElement.clientHeight : h;
      return h + othersContainerHeight;
   }

   /**
    * Match scroll in selection list body to the scrollbar outside
    *
    * @param event the mouse event, an 'any' type to support the scrolltop property
    *              that's not listed in the typescript definition
    */
   public verticalScrollHandler(event: number) {
      if(this._currentHoverElement) {
         this._hideOverlay();
      }

      this.scrollBody.nativeElement.scrollTop = this.verticalScrollWrapper.nativeElement.scrollTop;
   }

   public touchVScroll(delta: number) {
      if(this._currentHoverElement) {
         this._hideOverlay();
      }

      this.scrollBody.nativeElement.scrollTop = Math.max(0, this.scrollBody.nativeElement.scrollTop - delta);

      if(!!this.verticalScrollWrapper && !!this.verticalScrollWrapper.nativeElement) {
         this.verticalScrollWrapper.nativeElement.scrollTop = Math.max(0, this.verticalScrollWrapper.nativeElement.scrollTop - delta);
      }
   }

   /**
    * Calculates the wheel scroll value and changes scroll bar deltaY
    * @param event
    */
   public wheelScrollHandler(event: any): void {
      if(this._currentHoverElement) {
         this._hideOverlay();
      }

      if(!!this.verticalScrollWrapper && !!this.verticalScrollWrapper.nativeElement) {
         this.verticalScrollWrapper.nativeElement.scrollTop += event.deltaY;
      }

      event.preventDefault();
   }
   get inContainer(): boolean {
      return this.model.containerType == "VSSelectionContainer";
   }
   /**
    * Bottom border of the selected-values half of the title row. It must follow the title border
    * (no stylesheet default), otherwise a title with its border set to none still shows a line.
    */
   get selectedTextBorderBottom(): string {
      return this.headerBorderBottomEffective || "none";
   }

   /**
    * A closed standalone dropdown is all header, so its own bottom border would draw a second
    * line next to the object's border. The title's default bottom border is always set, so it is
    * dropped whatever its value.
    */
   get headerBorderBottomEffective(): string {
      return this.closedStandaloneDropdownWithBottomBorder ? "none" : this.headerBorderBottom;
   }


   /** Height of the dropdown panel's top row (search field, All, Clear, sort). */
   static readonly DD_PANEL_HEAD_HEIGHT = 36;
   /** Below this panel width the actions drop to their own row under the search field. */
   static readonly DD_NARROW_WIDTH = 260;
   static readonly DD_ACTIONS_ROW_HEIGHT = 30;
   /** Gap between the dropdown field and its panel. */
   static readonly DD_PANEL_GAP = 4;
   /** Left padding of the title text inside the dropdown field. */
   static readonly DD_FIELD_TEXT_LEFT = 10;
   private static ddPanelCount = 0;
   readonly ddPanelId = "vs-selection-dd-panel-" + (VSSelection.ddPanelCount++);

   /**
    * The modern-look dropdown: the header is a bordered field with a summary and a chevron, and
    * the opened list is a panel with its own search row. Viewer and preview only (the composer
    * keeps the mini menu for Properties and Format), not on a touch device (cells are not
    * selectable there outside max mode), not enlarged and not inside a selection container.
    */
   get ddModern(): boolean {
      return !!this._model && !!this._model.vizModern && this._model.dropdown &&
         !this._model.maxMode && !this.inContainer && !this.mobileDevice &&
         (this.viewer || this.embeddedVS);
   }

   get ddOpen(): boolean {
      return this.ddModern && !this.isHidden;
   }

   /** The old search bar row is replaced by the panel's own search field in the modern dropdown. */
   get searchRowDisplayed(): boolean {
      return !!this.model.searchDisplayed && !this.ddModern;
   }

   /** Height the open panel adds above its list: the gap and the top row. */
   get ddPanelExtra(): number {
      return this.ddOpen ? VSSelection.DD_PANEL_GAP + this.ddPanelHeadHeight : 0;
   }

   get ddPanelGap(): number {
      return VSSelection.DD_PANEL_GAP;
   }

   /** True when the panel is too narrow for the search field and the actions on one row. */
   get ddNarrow(): boolean {
      return this.ddSearchVisible && this.getBodyWidth() < VSSelection.DD_NARROW_WIDTH;
   }

   get ddPanelHeadHeight(): number {
      return VSSelection.DD_PANEL_HEAD_HEIGHT +
         (this.ddNarrow ? VSSelection.DD_ACTIONS_ROW_HEIGHT : 0);
   }

   /**
    * The accessible name of the closed field: the title and the full selection, which the visible
    * summary may truncate, then the count when several values are selected.
    */
   get ddAriaLabel(): string {
      const count = this.ddCount;
      return (this.model.title || "") + ": " + this.ddSummary +
         (count > 1 ? ", " + Tool.formatCatalogString("_#(js:{0} selected)", [count]) : "");
   }

   /**
    * The labels of the selected values, in list order. A tree contributes its selected leaves.
    * While a search is active the server sends only the matching rows, so the selected values it
    * hides are kept from the last model that showed them (selectedCache).
    */
   get ddSelectedLabels(): string[] {
      return this.mergeSelectedEntries(this.selectedCache).map(e => e.label);
   }

   /** The selected leaves, and the unselected ones, of the rows the model holds now. */
   private collectLeafEntries(model: VSSelectionBaseModel): { selected: SelectedEntry[], unselected: Set<string> } {
      const selected: SelectedEntry[] = [];
      const unselected = new Set<string>();
      // the server omits a label equal to the value, and fillValue() supplies it only after the
      // model setter has run, so fall back to the value here; the key uses the value alone so it is
      // the same before and after that
      const collect = (values: SelectionValueModel[], path: string) => {
         for(const v of values || []) {
            const text = v.label ?? v.value ?? "";

            if(isCompositeSelectionValue(v) && v.selectionList?.selectionValues?.length) {
               collect(v.selectionList.selectionValues, path + (v.value ?? text) + "\u0001");
            }
            else {
               const key = path + (v.value ?? text);
               // a selected value whose text is empty is shown as Empty, never as a blank
               const label = text === "" ? "_#(js:Empty)" : text;

               if(SelectionValue.isSelected(v.state)) {
                  selected.push({ key, label });
               }
               else {
                  unselected.add(key);
               }
            }
         }
      };

      const root = (<VSSelectionTreeModel> model)?.root;
      collect(root?.selectionList?.selectionValues || (<VSSelectionListModel> model)?.selectionList?.selectionValues, "");
      return { selected, unselected };
   }

   /**
    * The selected entries to show: the model's own when no search is active, else the earlier ones
    * that the search hides (still selected) followed by newly selected visible ones.
    */
   private mergeSelectedEntries(cache: SelectedEntry[],
                                model: VSSelectionBaseModel = this.controller?.model || this._model): SelectedEntry[]
   {
      const { selected, unselected } = this.collectLeafEntries(model);

      if(!model?.searchString) {
         return selected;
      }

      const keys = new Set(selected.map(e => e.key));
      const kept = cache.filter(e => !keys.has(e.key) && !unselected.has(e.key));
      return kept.concat(selected);
   }

   /**
    * The selection summary shown in the closed field: "All" when nothing is selected, the value
    * for exactly one, and for several the values in order, comma separated. The field truncates
    * the text to the room it has and shows the count apart (ddCount), so the full list is also
    * the tooltip.
    */
   get ddSummary(): string {
      const labels = this.ddSelectedLabels;
      return labels.length == 0 ? "_#(js:All)" : labels.join(", ");
   }

   /** The number of selected values when there are several, else 0 (nothing to count). */
   get ddCount(): number {
      const count = this.ddSelectedLabels.length;
      return count > 1 ? count : 0;
   }

   /**
    * The modern open list or tree (not the dropdown, not inside a container) may show the selection
    * summary beside its title: the same values and count as the dropdown's closed field
    * (ddSummary, ddCount). Viewer and preview only, with a visible title.
    */
   get openSummaryEnabled(): boolean {
      return !!this._model && !!this._model.vizModern && !this._model.dropdown &&
         !this.inContainer && !this.mobileDevice && !!this._model.titleVisible &&
         (this.viewer || this.embeddedVS);
   }

   /**
    * True when a selected value is not in view: scrolled out, below the "More" cut-off, inside a
    * collapsed tree node, or clipped by the card. When every selected value is on screen the
    * highlighted rows already say it, and the title stays plain.
    */
   get openSummaryVisible(): boolean {
      if(!this.openSummaryEnabled || this.isHidden) {
         return false;
      }

      const total = this.ddSelectedLabels.length;

      if(total == 0) {
         return false;
      }

      return this.visibleSelectedLeafCount() < total;
   }

   /** Selected leaves whose row is rendered and lies wholly inside the body's viewport. */
   private visibleSelectedLeafCount(): number {
      const cellHeight = this.cellHeight;
      const ncol = Math.max(1, this.numCols);
      const rendered = (this.selectionValuesTable || []).length;
      const top = this.bodyScrollTop;
      const bottom = top + this.getBodyHeight();
      let count = 0;

      if(!(cellHeight > 0)) {
         return 0;
      }

      (this.selectionValues || []).forEach((v, index) => {
         const leaf = !(isCompositeSelectionValue(v) && v.selectionList?.selectionValues?.length);

         if(!leaf || !SelectionValue.isSelected(v.state)) {
            return;
         }

         const row = Math.floor(index / ncol);

         // one pixel of slack for sub-pixel scroll positions
         if(row < rendered && row * cellHeight >= top - 1 &&
            (row + 1) * cellHeight <= bottom + 1)
         {
            count++;
         }
      });

      return count;
   }

   /** The accessible name of the summary: the count, then every selected value in full. */
   openSummaryLabel(): string {
      return Tool.formatCatalogString("_#(js:{0} selected)", [this.ddSelectedLabels.length]) +
         ": " + this.ddSummary;
   }

   /** The body scrolled (wheel, scrollbar, keys): the summary may need to appear or go. */
   onBodyScroll(): void {
      const top = this.scrollBody?.nativeElement?.scrollTop || 0;

      if(top === this.bodyScrollTop) {
         return;
      }

      this.bodyScrollTop = top;

      if(this.openSummaryEnabled) {
         this.changeDetectorRef.detectChanges();
      }
   }

   /** The viewer action with one of the id suffixes, when it is visible (author permissions). */
   private ddAction(...suffixes: string[]): AssemblyAction {
      if(!this._actions) {
         return null;
      }

      const groups = [...(this._actions.toolbarActions || []), ...(this._actions.menuActions || [])];

      for(const group of groups) {
         for(const action of group.actions || []) {
            const id = action?.id();

            if(id && suffixes.some(s => id.endsWith(" " + s)) && action.visible()) {
               return action;
            }
         }
      }

      return null;
   }

   get ddSearchVisible(): boolean {
      return !!this.ddAction("search");
   }

   get ddSelectAllVisible(): boolean {
      return !!this.ddAction("select-all");
   }

   get ddClearVisible(): boolean {
      return !!this.ddAction("unselect");
   }

   get ddReverseAction(): AssemblyAction {
      return this.ddAction("reverse");
   }

   get ddSortAction(): AssemblyAction {
      return this.ddAction("sort", "sort-asc", "sort-desc");
   }

   get ddApplyVisible(): boolean {
      return !!this.ddAction("apply");
   }

   isDdSelected(value: SelectionValueModel): boolean {
      return !!value && SelectionValue.isSelected(value.state);
   }

   ddApply(): void {
      this.controller.applySelections();
   }

   ddClose(returnFocus: boolean): void {
      if(!this.isHidden) {
         this.onHide();
         this.clearNavSelection();
         this.changeDetectorRef.detectChanges();
      }

      if(returnFocus) {
         this.ddHeader?.nativeElement.focus();
      }
   }

   ddEscape(event: Event): void {
      if(this.ddOpen) {
         event.stopPropagation();
         event.preventDefault();
         this.ddClose(true);
      }
   }

   ddToggle(): void {
      if(this.isHidden) {
         this.onShow();
      }
      else {
         this.ddClose(false);
      }

      this.changeDetectorRef.detectChanges();
   }

   /** Keyboard on the field: Enter/Space/Down open, Escape closes, arrows move through the items. */
   ddHeaderKeydown(event: KeyboardEvent): void {
      if(!this.ddModern || event.target !== this.ddHeader?.nativeElement) {
         return;
      }

      const open = this.ddOpen;
      let key: NavigationKeys = null;
      const values = this.selectionValues || [];

      if(open && values.length > 0 && VSSelection.isTypeAheadKey(event) &&
         (event.key !== " " || this.kbTypeActive()))
      {
         // type-ahead moves the active cell; a Space inside the typed prefix is part of it
         const cur = this.lastCellSelectedIndex >= 0 ? this.lastCellSelectedIndex : -1;
         const index = this.kbTypeAhead(event.key, values.map(v => VSSelection.kbLabel(v)), cur);

         if(index >= 0) {
            this.ddJump(index);
         }

         event.stopPropagation();
         event.preventDefault();
         return;
      }

      if(open && VSSelection.isSelectAllKey(event)) {
         if(this.kbSelectAllAvailable()) {
            event.stopPropagation();
            event.preventDefault();
            this.onSelectAll();
         }

         return;
      }

      if(!(open && VSSelection.isTypeAheadKey(event) && (event.key !== " " || this.kbTypeActive()))) {
         this.kbTypeReset();
      }

      switch(event.key) {
      case "PageUp":
      case "PageDown": {
         if(!open || values.length == 0 || event.ctrlKey || event.metaKey || event.altKey ||
            event.shiftKey)
         {
            return;
         }

         const list = this.model.objectType === "VSSelectionList";
         const cols = list ? (<VSSelectionListModel> this.model).numCols : 1;
         const from = this.lastCellSelectedIndex >= 0 ? this.lastCellSelectedIndex : -1;
         this.ddJump(this.kbPageTarget(from, values.length, cols, event.key === "PageDown" ? 1 : -1));
         break;
      }
      case "Enter":
      case " ":
         if(open && this.lastCellSelectedIndex >= 0) {
            key = NavigationKeys.SPACE;
         }
         else {
            this.ddToggle();
         }

         break;
      case "Escape":
         if(open) {
            this.ddClose(true);
         }
         else {
            return;
         }

         break;
      case "ArrowDown":
         if(!open) {
            this.ddToggle();
         }

         this.ddNavigate(NavigationKeys.DOWN);
         break;
      case "ArrowUp":
         this.ddNavigate(NavigationKeys.UP);
         break;
      case "ArrowLeft":
         this.ddNavigate(NavigationKeys.LEFT);
         break;
      case "ArrowRight":
         this.ddNavigate(NavigationKeys.RIGHT);
         break;
      case "Home":
      case "End":
         if(!open || this.selectionValues.length == 0) {
            return;
         }

         this.ddJump(event.key == "Home" ? 0 : this.selectionValues.length - 1);
         break;
      default:
         return;
      }

      // the document-level key handlers must not act on the same key
      event.stopPropagation();
      event.preventDefault();

      if(key != null) {
         this.ddNavigate(key);
      }
   }

   /** Identifier of the cell the arrow keys are on, or null when the keys are on the field or nowhere. */
   private keyActiveIdentifier(): string {
      const cell = this.lastCellSelectedIndex >= 0 ?
         (this.selectionValues || [])[this.lastCellSelectedIndex] : null;
      const id = cell ? this.getIdentifier(cell) : null;
      return id != null && this.selectedCells?.has(id) ? id : null;
   }

   /**
    * The values were refreshed or re-sorted (a selected value moves to the top): the active cell is
    * followed by identifier, so the index, aria-activedescendant and the next arrow key agree with
    * the ring.
    */
   private resyncKeyActiveIndex(id: string): void {
      if(id == null) {
         return;
      }

      const index = (this.selectionValues || []).findIndex(v => this.getIdentifier(v) === id);

      if(index >= 0) {
         this.lastCellSelectedIndex = index;
      }
   }

   /** Home and End in the open panel: the active cell is the first or the last one, focus stays on the field. */
   private ddJump(index: number): void {
      const cell = this.selectionValues[index];
      const identifier = this.getIdentifier(cell);
      const list = this.model.objectType === "VSSelectionList";

      this.keyNavFocused = true;
      this.clearMap();
      this.selectedCells.set(identifier, new Map<number, boolean>());
      this.selectedCells.get(identifier).set(CellRegion.LABEL, true);
      this.scrollNavCellIntoView(index, list ? (<VSSelectionListModel> this.model).numCols : 1);
      this.lastCellSelectedIndex = index;
      this.changeDetectorRef.detectChanges();
   }

   /** Id of the option element of the cell at `index`, named by the field's aria-activedescendant. */
   ddOptionId(index: number): string {
      return this.ddPanelId + "-option-" + index;
   }

   /** The cell the arrow keys are on, while the panel is open; null when the field itself is. */
   get ddActiveDescendant(): string {
      return this.ddOpen && this.lastCellSelectedIndex >= 0 &&
         this.lastCellSelectedIndex < this.selectionValues.length ?
         this.ddOptionId(this.lastCellSelectedIndex) : null;
   }

   private ddNavigate(key: NavigationKeys): void {
      if(!this.ddOpen) {
         return;
      }

      if(this.lastCellSelectedIndex == FocusRegions.NONE) {
         this.lastCellSelectedIndex = FocusRegions.DROPDOWN;
      }

      this.navigate(key);
      this.changeDetectorRef.detectChanges();
   }

   /** Down from the panel's search field moves to the first item, focus on the field. */
   ddSearchDown(event: Event): void {
      event.preventDefault();
      this.lastCellSelectedIndex = FocusRegions.DROPDOWN;
      this.ddHeader?.nativeElement.focus();
      this.ddNavigate(NavigationKeys.DOWN);
   }

   /** Rows that follow the cells and take part in the keyboard order of a modern list. */
   private static readonly KB_MORE = "\u0000more";
   private static readonly KB_OTHERS = "\u0000others";

   /**
    * Modern viewer and preview list or tree body: one Tab stop with arrow-key navigation (roving
    * tabindex). The dropdown field keeps its own combobox keys, a touch device its tap model, and
    * Classic its markup.
    */
   get kbRoving(): boolean {
      return !!this._model && !!this._model.vizModern && !this.ddModern && !this.mobileDevice &&
         this.viewer;
   }

   /** Keyboard operation is on: a disabled list takes no focus and no keys. */
   get kbActive(): boolean {
      return this.kbRoving && this.model.enabled !== false;
   }

   /**
    * The header row of a child list in a selection container is a Tab stop of its own in both
    * states (the cells of an expanded child keep theirs): Enter and Space open or close the child.
    */
   get kbHeaderStop(): boolean {
      return this.kbActive && this.inContainer;
   }

   kbHeaderKeydown(event: KeyboardEvent): void {
      if(!this.kbHeaderStop || event.target !== event.currentTarget ||
         (event.key !== "Enter" && event.key !== " ") ||
         event.ctrlKey || event.altKey || event.metaKey)
      {
         return;
      }

      event.preventDefault();
      this.model.hidden ? this.onShow() : this.onHide();
   }

   get kbBodyRole(): string {
      return this.kbRoving ? (this.model.objectType === "VSSelectionTree" ? "tree" : "listbox") : null;
   }

   /**
    * The More and Others rows sit inside the listbox or tree, which allows only options (or
    * treeitems) as children, so they are options of it that announce themselves as buttons.
    */
   get kbExtraRole(): string {
      return !this.kbRoving ? null : this.model.objectType === "VSSelectionTree" ? "treeitem" : "option";
   }

   /** The cells in the order they are drawn (the table has trailing gaps in its last row). */
   private kbCells(): SelectionValueModel[] {
      return (this.selectionValuesTable || []).reduce((all, row) => all.concat(row), [])
         .filter(v => !!v);
   }

   private kbHasMoreRow(): boolean {
      return this.selectionValues.length > this.visibleValues && this.model.objectType == "VSSelectionList";
   }

   /** Stop ids in tab order: the cells, then the More and Others rows when they are drawn. */
   private kbStops(): string[] {
      const stops = this.kbCells().map(v => this.getIdentifier(v));

      if(this.kbHasMoreRow()) {
         stops.push(VSSelection.KB_MORE);
      }

      if(this.controller?.showOther) {
         stops.push(VSSelection.KB_OTHERS);
      }

      return stops;
   }

   /** The id that holds the tab stop: the last focused one while it is still drawn, else the first. */
   private kbTabStopId(): string {
      const stops = this.kbStops();
      return this.kbStopId != null && stops.indexOf(this.kbStopId) >= 0 ? this.kbStopId : stops[0];
   }

   /** tabindex of a cell: 0 on the tab stop, -1 on the rest, none on a disabled list, -1 in Classic. */
   cellTabIndex(value: SelectionValueModel): number {
      if(!this.kbRoving) {
         return -1;
      }
      else if(!this.kbActive) {
         return null;
      }

      return this.getIdentifier(value) === this.kbTabStopId() ? 0 : -1;
   }

   /** tabindex of the More and Others rows; they are the stop only when there is no cell. */
   kbExtraTabIndex(kind: "more" | "others"): number {
      if(!this.kbRoving) {
         return null;
      }

      const id = kind === "more" ? VSSelection.KB_MORE : VSSelection.KB_OTHERS;
      return this.kbActive ? (this.kbTabStopId() === id ? 0 : -1) : null;
   }

   private kbElements(): HTMLElement[] {
      const body: HTMLElement = this.scrollBody?.nativeElement;
      return !body ? [] :
         Array.from(body.querySelectorAll<HTMLElement>(".selection-list-cell, .show-others"));
   }

   /** The mouse or Tab moved focus onto a stop: it is now the tab stop. Resyncs the custom scrollbar. */
   onBodyFocusIn(event: FocusEvent): void {
      if(!this.kbActive) {
         return;
      }

      const elements = this.kbElements();
      const index = elements.findIndex(e => e.contains(event.target as Node));
      const stops = this.kbStops();

      if(index >= 0 && index < stops.length) {
         this.kbStopId = stops[index];
      }

      // the browser scrolls a focused element into view inside the clipped body
      this.kbSyncScrollbar();
   }

   private kbSyncScrollbar(): void {
      const body: HTMLElement = this.scrollBody?.nativeElement;
      const bar: HTMLElement = this.verticalScrollWrapper?.nativeElement;

      if(body && bar && bar.scrollTop !== body.scrollTop) {
         bar.scrollTop = body.scrollTop;
      }
   }

   /**
    * Keys on the list body: Up/Down (a grid list also Left/Right) move between cells, Home/End jump
    * to the first and last cell, Space and Enter toggle the focused cell as a click does. A tree
    * opens a folder with Right and closes it with Left. Anything else, Tab included, is left alone.
    */
   onBodyKeydown(event: KeyboardEvent): void {
      if(event.key === "Tab") {
         // focus is leaving on its own: a later redraw must not pull it back (#84661)
         this.kbDisarmRefocus();
         this.kbTypeReset();
         return;
      }

      const typing = VSSelection.isTypeAheadKey(event);
      const selectAllKey = VSSelection.isSelectAllKey(event);

      if(!this.kbActive || this.keyNavFocused || event.defaultPrevented || event.isComposing ||
         (!typing && !selectAllKey &&
          (event.altKey || event.ctrlKey || event.metaKey || event.shiftKey)))
      {
         return;
      }

      if(!(typing && (event.key !== " " || this.kbTypeActive()))) {
         // any key but a character of the prefix ends type-ahead
         this.kbTypeReset();
      }

      const elements = this.kbElements();
      const stops = this.kbStops();
      const cur = elements.findIndex(e => e.contains(event.target as Node));

      if(cur < 0 || elements.length != stops.length) {
         return;
      }

      const cells = this.kbCells();
      const list = this.model.objectType === "VSSelectionList";
      const cols = list ? Math.max(1, (<VSSelectionListModel> this.model).numCols || 1) : 1;
      const onCell = cur < cells.length;
      const value = onCell ? cells[cur] : null;
      let target = -1;

      if(selectAllKey) {
         // Ctrl+A / Cmd+A runs the select-all action of a multi-select list; otherwise the browser's
         if(this.kbSelectAllAvailable()) {
            event.preventDefault();
            event.stopPropagation();

            if(onCell) {
               this.kbArmRefocus(stops[cur]);
            }

            this.onSelectAll();
         }

         return;
      }

      if(typing && (event.key !== " " || this.kbTypeActive())) {
         target = this.kbTypeAhead(event.key, cells.map(v => VSSelection.kbLabel(v)),
                                   onCell ? cur : -1);
         event.preventDefault();
         event.stopPropagation();

         if(target >= 0) {
            this.kbFocus(target);
         }

         return;
      }

      switch(event.key) {
      case "PageDown":
      case "PageUp":
         if(cells.length == 0) {
            return;
         }

         target = this.kbPageTarget(onCell ? cur : cells.length - 1, cells.length, cols,
                                    event.key === "PageDown" ? 1 : -1);
         break;
      case "ArrowDown":
         target = !onCell ? Math.min(cur + 1, stops.length - 1) :
            cur + cols < cells.length ? cur + cols : (stops.length > cells.length ? cells.length : cur);
         break;
      case "ArrowUp":
         target = !onCell ? (cur > cells.length ? cur - 1 : cells.length - 1) : Math.max(cur - cols, 0);
         break;
      case "ArrowRight":
         if(!onCell) {
            return;
         }
         else if(list) {
            if(cols < 2) {
               return;
            }

            target = Math.min(cur + 1, cells.length - 1);
         }
         else if(this.isCompositeValue(value) && !this.controller.isNodeOpen(value)) {
            this.kbToggleNode(value);
            target = cur;
         }
         else {
            target = this.isCompositeValue(value) ? Math.min(cur + 1, cells.length - 1) : -1;
         }
         break;
      case "ArrowLeft":
         if(!onCell) {
            return;
         }
         else if(list) {
            if(cols < 2) {
               return;
            }

            target = Math.max(cur - 1, 0);
         }
         else if(this.isCompositeValue(value) && this.controller.isNodeOpen(value)) {
            this.kbToggleNode(value);
            target = cur;
         }
         else {
            target = value.parentNode ? cells.indexOf(value.parentNode) : -1;
         }
         break;
      case "Home":
         target = cells.length > 0 ? 0 : -1;
         break;
      case "End":
         target = cells.length > 0 ? cells.length - 1 : -1;
         break;
      case "Enter":
      case " ":
         this.kbActivate(cur, cells, stops, event);
         event.preventDefault();
         event.stopPropagation();
         return;
      default:
         return;
      }

      // a key that has a meaning here is not also the page's or the viewer's
      event.preventDefault();
      event.stopPropagation();

      if(target >= 0) {
         this.kbFocus(target);
      }
   }

   /** A printable character with no ctrl, alt or meta; Shift+Space stays ignored as before. */
   private static isTypeAheadKey(event: KeyboardEvent): boolean {
      if(!event.key || event.key.length !== 1 || event.metaKey ||
         (event.key === " " && event.shiftKey))
      {
         return false;
      }

      // AltGr reports ctrl+alt on Windows: a character typed with it is text, a real Ctrl or Alt
      // shortcut is not
      const altGr = typeof event.getModifierState === "function" &&
         event.getModifierState("AltGraph");
      return altGr || (!event.ctrlKey && !event.altKey);
   }

   /** Ctrl+A or Cmd+A, with no other modifier. */
   private static isSelectAllKey(event: KeyboardEvent): boolean {
      return !!event.key && event.key.toLowerCase() === "a" && (event.ctrlKey !== event.metaKey) &&
         !event.altKey && !event.shiftKey;
   }

   private static kbLabel(value: SelectionValueModel): string {
      return String(value?.label ?? value?.value ?? "").trimStart().toLowerCase();
   }

   /** Select all is offered here: a multi-select list whose select-all action is visible. */
   private kbSelectAllAvailable(): boolean {
      return this.model.objectType === "VSSelectionList" && !this.model.singleSelection &&
         this.model.enabled !== false && this.ddSelectAllVisible;
   }

   /** The typed characters are still a prefix being built: a Space then belongs to it. */
   private kbTypeActive(): boolean {
      return this.kbTypeBuffer !== "" && Date.now() - this.kbTypeAt <= VSSelection.TYPE_AHEAD_MS;
   }

   /**
    * Type-ahead: adds the key to the buffer (which resets after a pause) and returns the index of
    * the next label, after `cur` and wrapping, that starts with it; typing the same letter again
    * cycles through the labels of that letter. -1 when none matches.
    */
   private kbTypeAhead(key: string, labels: string[], cur: number): number {
      const now = Date.now();

      if(now - this.kbTypeAt > VSSelection.TYPE_AHEAD_MS) {
         this.kbTypeBuffer = "";
      }

      const previousAt = this.kbTypeAt;
      this.kbTypeAt = now;
      this.kbTypeBuffer += key.toLowerCase();
      const buffer = this.kbTypeBuffer;
      const cycle = buffer.length > 1 && Array.from(buffer).every(c => c === buffer[0]);
      const prefix = cycle ? buffer[0] : buffer;
      const from = buffer.length === 1 || cycle ? cur + 1 : Math.max(cur, 0);
      const n = labels.length;

      for(let i = 0; i < n; i++) {
         const index = (from + i) % n;

         if(labels[index].startsWith(prefix)) {
            return index;
         }
      }

      // a letter that matches nothing does not extend the window in which Space joins the prefix
      this.kbTypeAt = previousAt;
      return -1;
   }

   /**
    * Focus left an element of the body. Type-ahead moves focus from cell to cell inside the body,
    * which must not end the prefix; it ends only when focus goes outside (a null relatedTarget is
    * the page or window).
    */
   onBodyFocusOut(event: FocusEvent): void {
      const body: HTMLElement = this.scrollBody?.nativeElement;
      const next = event.relatedTarget as Node;

      if(!body || !next || !body.contains(next)) {
         this.kbTypeReset();
      }
   }

   /** Forgets the typed prefix: a navigation key, or focus leaving the list, ends type-ahead. */
   kbTypeReset(): void {
      this.kbTypeBuffer = "";
      this.kbTypeAt = 0;
   }

   /** Cells in one visible page of the body: rows that fit, times the columns of a grid list. */
   private kbPageSize(cols: number): number {
      const rows = Math.max(1, Math.floor(this.getBodyHeight() / Math.max(1, this.cellHeight)) || 1);
      return rows * Math.max(1, cols || 1);
   }

   /** Index one page from `cur` in direction `dir`, kept inside the `count` cells. */
   private kbPageTarget(cur: number, count: number, cols: number, dir: number): number {
      const target = Math.max(0, Math.min(count - 1, cur + dir * this.kbPageSize(cols)));
      return Number.isFinite(target) ? target : Math.max(0, cur);
   }

   private kbToggleNode(value: SelectionValueModel): void {
      this.controller.toggleNode(value);
      this.updateSelectionValues();
      this.changeDetectorRef.detectChanges();
   }

   ngAfterViewChecked(): void {
      this.kbRestoreFocus();
   }

   /**
    * A key activation sends the change to the server; when the answer redraws the rows, the focused
    * element is gone and focus falls to the page. Put it back on the same value, once, if nothing
    * else has taken focus since.
    */
   private kbRestoreFocus(): void {
      if(this.kbRefocusId == null) {
         return;
      }

      if(Date.now() > this.kbRefocusUntil || !this.kbActive) {
         this.kbDisarmRefocus();
         return;
      }

      if(document.activeElement && document.activeElement !== document.body) {
         return;
      }

      const index = this.kbStops().indexOf(this.kbRefocusId);
      const element = index >= 0 ? this.kbElements()[index] : null;

      if(element) {
         this.kbDisarmRefocus();
         element.focus({ preventScroll: true });
      }
   }

   /**
    * Remembers the value to refocus and listens for the events that make it stale. The listeners
    * exist only while a refocus is pending, so an idle list costs no document-level handler. They
    * run outside the zone: they only clear state the template does not read.
    */
   private kbArmRefocus(id: string): void {
      this.kbRefocusId = id;
      this.kbRefocusUntil = Date.now() + 5000;

      if(!this.kbRefocusUnlisten) {
         this.kbRefocusUnlisten = this.zone.runOutsideAngular(() => [
            this.renderer.listen("document", "mousedown", () => this.kbCancelRefocus()),
            this.renderer.listen("document", "focusin",
                                 (event: FocusEvent) => this.kbOnDocumentFocusIn(event))
         ]);
      }
   }

   /** Forgets the pending refocus and removes its document listeners. */
   private kbDisarmRefocus(): void {
      this.kbRefocusId = null;
      this.kbRefocusUnlisten?.forEach(unlisten => unlisten());
      this.kbRefocusUnlisten = null;
   }

   kbCancelRefocus(): void {
      this.kbDisarmRefocus();
   }

   /** Focus legitimately moved to an element outside the list body: the remembered value is stale. */
   kbOnDocumentFocusIn(event: FocusEvent): void {
      if(this.kbRefocusId != null) {
         const body: HTMLElement = this.scrollBody?.nativeElement;

         if(!body || !body.contains(event.target as Node)) {
            this.kbDisarmRefocus();
         }
      }
   }

   /** Makes the stop at `index` the tab stop, focuses it and scrolls it into view. */
   private kbFocus(index: number): void {
      const stops = this.kbStops();
      const element = this.kbElements()[index];

      if(!element || index >= stops.length) {
         return;
      }

      this.kbStopId = stops[index];
      this.changeDetectorRef.detectChanges();
      element.focus({ preventScroll: true });
      this.kbScrollIntoView(element);
   }

   /**
    * Scrolls the clipped body, not the page, by the least amount that shows the element, and moves
    * the custom scrollbar with it. The rects are in screen pixels, the scroll in layout pixels.
    */
   private kbScrollIntoView(element: HTMLElement): void {
      const body: HTMLElement = this.scrollBody?.nativeElement;

      if(!body) {
         return;
      }

      const bodyRect = body.getBoundingClientRect();
      const rect = element.getBoundingClientRect();
      const ratio = body.offsetHeight > 0 && bodyRect.height > 0 ? bodyRect.height / body.offsetHeight : 1;
      let delta = 0;

      if(rect.top < bodyRect.top) {
         delta = (rect.top - bodyRect.top) / ratio;
      }
      else if(rect.bottom > bodyRect.bottom) {
         delta = Math.min((rect.bottom - bodyRect.bottom) / ratio, (rect.top - bodyRect.top) / ratio);
      }

      if(delta != 0) {
         body.scrollTop = Math.max(0, body.scrollTop + delta);
         this.kbSyncScrollbar();
      }
   }

   /** Space or Enter: a cell toggles as a click on it does; More and Others open as their icons do. */
   private kbActivate(cur: number, cells: SelectionValueModel[], stops: string[],
                      event: KeyboardEvent): void
   {
      const opened = new Set(stops);

      if(cur < cells.length) {
         this.kbArmRefocus(stops[cur]);
         this.cellComponents?.find(c => c.selectionValue === cells[cur])?.activate();
      }
      else if(stops[cur] === VSSelection.KB_MORE) {
         this.expandList(<any> event);
      }
      else if(stops[cur] === VSSelection.KB_OTHERS) {
         this.showAllValues(<any> event);
      }

      this.changeDetectorRef.detectChanges();
      const after = this.kbElements();
      const body: HTMLElement = this.scrollBody?.nativeElement;

      // the Others or More row opened more values: focus the first one that was not there before, also
      // while the More row survives (the revealed values can sort in among the old ones) (#84676)
      const revealed = cur >= cells.length && body ?
         this.kbStops().findIndex(id => !opened.has(id)) : -1;

      if(revealed >= 0) {
         this.kbFocus(revealed);
      }
      // the row that had focus went away (the More row, a hidden cell): keep focus in the list
      else if(body && after.length > 0 && !body.contains(document.activeElement)) {
         this.kbFocus(Math.min(cur, after.length - 1));
      }
   }

   /**
    * Header corners that meet the card's corners are at least as round as the card's, or they draw
    * square over it. A title that sets a rounder corner keeps it. A collapsed dropdown is all
    * header, so its bottom corners meet the card's too.
    */
   get headerBorderRadius(): string {
      const card = this.model.objectFormat.roundCorner ?? 0;
      const title = this.model.titleFormat.roundCorner ?? 0;
      const top = card > 0 ? Math.max(card, title) : title;
      const bottom = card > 0 && this.model.dropdown && this.isHidden ? Math.max(card, title) : title;
      return `${top}px ${top}px ${bottom}px ${bottom}px`;
   }

   get headerBorderBottom(): string {
      if(this.model?.titleFormat?.border?.bottom) {
         return this.model.titleFormat.border.bottom;
      }

      return this.model.containerType === "VSSelectionContainer" ?
         "1px solid " + this.headerBorderBottomColor : "";
   }
}
