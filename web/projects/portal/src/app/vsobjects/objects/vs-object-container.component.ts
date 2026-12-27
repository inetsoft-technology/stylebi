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
   AfterViewInit,
   ChangeDetectorRef,
   Component,
   ElementRef,
   EventEmitter,
   forwardRef,
   HostListener,
   Input,
   OnChanges,
   OnDestroy,
   Output,
   SimpleChanges,
   ViewChild
} from "@angular/core";
import { Observable, Subject, Subscription } from "rxjs";
import { Tool } from "../../../../../shared/util/tool";
import { AssemblyActionGroup } from "../../common/action/assembly-action-group";
import { Dimension } from "../../common/data/dimension";
import { Rectangular } from "../../common/data/rectangle";
import { GuiTool } from "../../common/util/gui-tool";
import { ViewsheetClientService } from "../../common/viewsheet-client";
import { PlaceholderDragElementModel } from "../../widget/placeholder-drag-element/placeholder-drag-element-model";
import { ScaleService } from "../../widget/services/scale/scale-service";
import { AbstractVSActions } from "../action/abstract-vs-actions";
import { ContextProvider } from "../context-provider.service";
import { ViewsheetInfo } from "../data/viewsheet-info";
import { BaseTableModel } from "../model/base-table-model";
import { FocusObjectEventModel } from "../model/focus-object-event-model";
import { GuideBounds } from "../model/layout/guide-bounds";
import { VSAnnotationModel } from "../model/annotation/vs-annotation-model";
import { VSCalendarModel } from "../model/calendar/vs-calendar-model";
import { VSChartModel } from "../model/vs-chart-model";
import { VSObjectModel } from "../model/vs-object-model";
import { VSSelectionBaseModel } from "../model/vs-selection-base-model";
import { VSUtil } from "../util/vs-util";
import { ScrollViewportRect } from "../viewer-app.component";
import { AdhocFilterService } from "./data-tip/adhoc-filter.service";
import { DataTipService } from "./data-tip/data-tip.service";
import { DateTipHelper } from "./data-tip/date-tip-helper";
import { PopComponentService } from "./data-tip/pop-component.service";
import { anchoredLaneHeight, CORNER_KEBAB_INSET, isAnchoredChromeSuppressed, isAnchoredResident,
         isCornerKebab, laneControlHeight, MiniToolbarService }
   from "./mini-toolbar/mini-toolbar.service";
import { StripGlyphTone, stripGlyphTone } from "./mini-toolbar/strip-glyph-tone";
import { tableTitleLift } from "./table/table-content-rect";
import { NavigationKeys } from "./navigation-keys";
import { SelectionBaseController } from "./selection/selection-base-controller";
import { infoButtonBoxes, richLaneToolbarWidth, RichTitled, richTitleContentLeft } from "./title/rich-title-info";
import { PlaceholderDragElement } from "../../widget/placeholder-drag-element/placeholder-drag-element.component";
import { MiniToolbar } from "./mini-toolbar/mini-toolbar.component";
import { MiniToolbarLeadingItem } from "./mini-toolbar/mini-toolbar-leading-item";
import { AssemblyActionEvent } from "../../common/action/assembly-action-event";
import {
   ActiveStateModel, clearState, clearStates, stateLabel
} from "../interaction-states";

const NO_LEADING_ITEMS: MiniToolbarLeadingItem[] = [];

/** The 1px border of a selection list, tree or calendar card, above its flush title lane. */
const CARD_BORDER = 1;
import { VSViewsheet } from "./viewsheet/vs-viewsheet.component";
import { VSThermometer } from "./thermometer/vs-thermometer.component";
import { VSTextInput } from "./text-input/vs-text-input.component";
import { VSText } from "./output/text/vs-text.component";
import { VSTable } from "./table/vs-table.component";
import { VSTab } from "./tab/vs-tab.component";
import { VSSubmit } from "./submit/vs-submit.component";
import { VSSpinner } from "./spinner/vs-spinner.component";
import { VSSlidingScale } from "./sliding-scale/vs-sliding-scale.component";
import { VSSlider } from "./slider/vs-slider.component";
import { VSSelectionContainerChildren } from "./selection/vs-selection-container-children.component";
import { VSSelectionContainer } from "./selection/vs-selection-container.component";
import { VSSelection } from "./selection/vs-selection.component";
import { VSRangeSlider } from "./range-slider/vs-range-slider.component";
import { VSRectangle } from "./shape/vs-rectangle.component";
import { VSRadioButton } from "./radio-button/vs-radio-button.component";
import { VSOval } from "./shape/vs-oval.component";
import { VSLine } from "./shape/vs-line.component";
import { VSImage } from "./output/image/vs-image.component";
import { VSGroupContainer } from "./group/vs-group-container.component";
import { VSGauge } from "./output/gauge/vs-gauge.component";
import { VSCylinder } from "./cylinder/vs-cylinder.component";
import { VSCrosstab } from "./table/vs-crosstab.component";
import { VSComboBox } from "./combo-box/vs-combo-box.component";
import { VSCheckBox } from "./check-box/vs-check-box.component";
import { horizontalPlotResizerShown } from "./chart/plot-resizer-length";
import { VSChart } from "./chart/vs-chart.component";
import { VSCalendar } from "./calendar/vs-calendar.component";
import { VSCalcTable } from "./table/vs-calctable.component";
import { VSAnnotation } from "./annotation/vs-annotation.component";
import { VSPopComponentDirective } from "./data-tip/vs-pop-component.directive";
import { VSDataTipDirective } from "./data-tip/vs-data-tip.directive";


@Component({
    selector: "vs-object-container",
    templateUrl: "vs-object-container.component.html",
    styleUrls: ["vs-object-container.component.scss"],
    imports: [VSDataTipDirective, VSPopComponentDirective, VSAnnotation, VSCalcTable, VSCalendar, VSChart, VSCheckBox, VSComboBox, VSCrosstab, VSCylinder, VSGauge, VSGroupContainer, VSImage, VSLine, VSOval, VSRadioButton, VSRectangle, VSRangeSlider, VSSelection, VSSelectionContainer, VSSelectionContainerChildren, VSSlider, VSSlidingScale, VSSpinner, VSSubmit, VSTab, VSTable, VSText, VSTextInput, VSThermometer, forwardRef(() => VSViewsheet), MiniToolbar, PlaceholderDragElement]
})
export class VSObjectContainer implements AfterViewInit, OnChanges, OnDestroy {
   @Input() public vsInfo: ViewsheetInfo;
   @Input() public vsObjectActions: AbstractVSActions<any>[];
   @Input() public activeName: string;
   @Input() public containerRef: HTMLElement;
   @Input() public touchDevice: boolean = false;
   @Input() public selectedAssemblies: number[];
   @Input() embeddedVS: boolean = false;
   @Input() embeddedVSBounds: Rectangular;
   @Input() variableValues = (objName: string) => this.getVariablesValues(objName);
   @Input() scaleToScreen = false;
   @Input() appSize: Dimension;
   @Input() allAssemblyBounds: {top: number, left: number, bottom: number, right: number} = null;
   @Input() focusedObject: VSObjectModel;
   @Input() guideType: GuideBounds = GuideBounds.GUIDES_NONE;
   @Input() submitted: Subject<boolean>;
   @Input() hideMiniToolbar: boolean = false;
   @Input() globalLoadingIndicator: boolean = false;
   @Input() virtualScrolling = false;
   @Input() viewsheetLoading = false;
   @Output() public openContextMenu = new EventEmitter<{
      actions: AbstractVSActions<any>,
      event: MouseEvent
   }>();
   @Output() onEditTable = new EventEmitter<BaseTableModel>();
   @Output() onEditChart = new EventEmitter<VSChartModel>();
   @Output() onOpenChartFormatPane = new EventEmitter<VSChartModel>();
   @Output() onOpenConditionDialog = new EventEmitter<BaseTableModel>();
   @Output() onOpenHighlightDialog = new EventEmitter<BaseTableModel>();
   @Output() onOpenAnnotationDialog = new EventEmitter<MouseEvent>();
   @Output() onOpenViewsheet = new EventEmitter<string>();
   @Output() onLoadFormatModel = new EventEmitter<VSChartModel>();
   @Output() onSelectedAssemblyChanged =
      new EventEmitter<[number, AbstractVSActions<any>, MouseEvent]>();
   @Output() removeAnnotations = new EventEmitter<void>();
   @Output() maxModeChange = new EventEmitter<{assembly: string, maxMode: boolean}>();
   @Output() onSubmit = new EventEmitter<any>();
   @Output() onToggleDoubleCalendar = new EventEmitter<boolean>();
   @Output() onLoadingStateChanged = new EventEmitter<{ name: string, loading: boolean }>();
   @ViewChild("popUpDim") popUpDim: ElementRef;

   @Input() set keyNavigation(obs: Observable<FocusObjectEventModel>) {
      this._keyNavigation = obs;

      if(obs) {
         this.focusSub = obs.subscribe((data: FocusObjectEventModel) => {
            if(data && data.focused && data.index < 0 && (data.key == NavigationKeys.TAB ||
               data.key == NavigationKeys.SHIFT_TAB))
            {
               const assembly: any = this.element.nativeElement
                  .querySelector("." + this.getAssemblyAsClass(data.focused));

               if(!!assembly) {
                  assembly.focus();
               }
            }
         });
      }
   }

   get keyNavigation(): Observable<FocusObjectEventModel> {
      return this._keyNavigation;
   }

   @Input()
   get scrollViewport(): ScrollViewportRect {
      return this._scrollViewport;
   }

   set scrollViewport(value: ScrollViewportRect) {
      if(!value && !!this._scrollViewport || !!value && !this._scrollViewport ||
         !!value && !!this._scrollViewport && (value.top !== this._scrollViewport.top ||
         value.left !== this._scrollViewport.left || value.width !== this._scrollViewport.width ||
         value.height !== this._scrollViewport.height))
      {
         this._scrollViewport = value;
         this.updateRendered();
      }
   }

   public menuActions: AssemblyActionGroup[];
   public placeholderDragElementModel: PlaceholderDragElementModel = <PlaceholderDragElementModel> {
      top: 0,
      left: 0,
      width: 0,
      height: 0,
      text: "",
      visible: false
   };
   public containerBounds: DOMRectInit;
   public containerScrollLeft = 0;
   public containerHasVerticalScrollbar = true;
   private subscriptions = new Subscription();
   public forceShowMiniToolbar: boolean = false;
   // absoluteName of the embedded viewsheet (VSViewsheet) the pointer is currently inside, if
   // any -- see getContainerZIndex/isHoveredEmbeddedViewsheet.
   private hoveredEmbeddedVS: string = null;
   protected maxZIndex: number;
   private _keyNavigation: Observable<FocusObjectEventModel>;
   private focusSub: Subscription;
   mobile: boolean = GuiTool.isMobileDevice();
   private scale: number;
   private popDimDrew: boolean;
   private renderedObjects = new Map<string, boolean>();
   private pillWidths = new Map<string, number>();
   private _scrollViewport: ScrollViewportRect;

   constructor(public miniToolbarService: MiniToolbarService,
               protected dataTipService: DataTipService,
               protected context: ContextProvider,
               protected adhocFilterService: AdhocFilterService,
               protected popService: PopComponentService,
               private changeDetectorRef: ChangeDetectorRef,
               private scaleService: ScaleService,
               private element: ElementRef,
               private viewsheetClient: ViewsheetClientService)
   {
      this.subscriptions.add(this.scaleService.getScale()
         .subscribe((scale) => this.scale = scale));

      this.subscriptions.add(this.popService.componentPop.subscribe((name) => {
         this.resetAssemblyAction(name);
         this.changeDetectorRef.detectChanges();
      }));

      this.subscriptions.add(this.dataTipService.showHideDataTip.subscribe(() => {
         this.changeDetectorRef.detectChanges();
      }));
   }

   ngAfterViewInit(): void {
      this.updateRendered();
   }

   ngOnChanges(changes: SimpleChanges) {
      if(changes.containerRef) {
         this.subscriptions.add(this.miniToolbarService.addContainerEvents(
            this.containerRef,
            (e) => {
               this.containerScrollLeft = e.target.scrollLeft;
               this.verticalScrollbarCache = null;
               this.containerHasVerticalScrollbar = this.checkContainerHasVerticalScrollbar();
               this.changeDetectorRef.detectChanges();
            },
            () => {
               this.containerBounds = this.containerRef.getBoundingClientRect();
               this.verticalScrollbarCache = null;
               this.containerHasVerticalScrollbar = this.checkContainerHasVerticalScrollbar();
            }
         ));

         this.containerBounds = this.containerRef.getBoundingClientRect();
      }

      this.updateRendered();
   }

   /**
    * Modern charts and tables: a plain click on the component pins its strip open (hover is a peek, click is a
    * commitment) until a click outside the chart and its strip, or Esc. A drag that brushes or
    * resizes ends in a click too, so a pointer that moved between press and release does not pin.
    */
   pinnedToolbar: string = null;
   private pressX = 0;
   private pressY = 0;
   private pinClickHandled = false;

   onObjectMouseDown(event: MouseEvent): void {
      this.pressX = event.clientX;
      this.pressY = event.clientY;
   }

   onObjectClick(object: VSObjectModel, event: MouseEvent): void {
      this.pinClickHandled = true;
      const moved = Math.abs(event.clientX - this.pressX) > 4 ||
         Math.abs(event.clientY - this.pressY) > 4;

      if(!moved && object.vizModern && VSObjectContainer.pinsToolbar(object) &&
         this.isToolbarAnchored(object))
      {
         this.pinnedToolbar = object.absoluteName;
      }
      else if(!moved) {
         this.pinnedToolbar = null;
      }
   }

   /** The components whose click pins the strip open: the chart and the table family. */
   private static pinsToolbar(object: VSObjectModel): boolean {
      return ["VSChart", "VSTable", "VSCrosstab", "VSCalcTable"].indexOf(object.objectType) >= 0;
   }

   @HostListener("document:click", ["$event"])
   onDocumentClickUnpin(event: MouseEvent): void {
      const handled = this.pinClickHandled;
      this.pinClickHandled = false;

      if(this.pinnedToolbar && !handled &&
         !(<Element> event.target)?.closest?.("mini-toolbar"))
      {
         this.pinnedToolbar = null;
      }
   }

   @HostListener("document:keydown.escape")
   onEscapeUnpin(): void {
      this.pinnedToolbar = null;
   }

   ngOnDestroy() {
      this.subscriptions.unsubscribe();

      if(!!this.focusSub) {
         this.focusSub.unsubscribe();
      }
   }

   isAssemblyVisible(model: VSObjectModel): boolean {
      return !(this.context.viewer || this.context.preview) && !this.embeddedVS ||
         model.visible && (!!model.container && model.active || !model.container) || !!(<any> model).adhocFilter ||
         this.dataTipService.isDataTipVisible(model.absoluteName) ||
         (!!model.container && this.dataTipService.isDataTipVisible(model.container));
   }

   isFilterInMaxModeView(model: VSObjectModel): boolean {
      if(!this.viewer || !(<any> model).adhocFilter) {
         return false;
      }

      return !!this.vsInfo?.vsObjects.find(v => v["maxMode"]);
   }

   isMiniToolbarVisible(model: VSObjectModel): boolean {
      if(model.containerType === "VSSelectionContainer" ||
         (<any> model).dropdown || (<any> model).dropdownCalendar)
      {
         return false;
      }

      // the horizontal slider takes the toolbar's row, so test that it is drawn rather than
      // showPlotResizers, which can be set on a plot too small to carry one
      if(model.objectType == "VSChart" && horizontalPlotResizerShown(<VSChartModel> model)) {
         return false;
      }

      if(this.embeddedVS && !this.viewer) {
         return false;
      }

      return (model.objectType === "VSSelectionContainer" ||
              model.objectType === "VSCalcTable" ||
              model.objectType === "VSCalendar" ||
              model.objectType === "VSChart" ||
              model.objectType === "VSCrosstab" ||
              model.objectType === "VSSelectionList" ||
              model.objectType === "VSSelectionTree" ||
              model.objectType === "VSTable" ||
              model.objectType === "VSRangeSlider");
   }

   toolbarForceHidden(model: VSObjectModel): boolean {
      return this.miniToolbarService.isMiniToolbarHidden(model?.absoluteName);
   }

   /**
    * Track by function that returns the absolute name of the provided object model.
    *
    * @param index the index of the item.
    * @param item  the item.
    *
    * @returns the absolute name of the assembly.
    */
   public trackByName(index: number, item: VSObjectModel): any {
      return item.absoluteName;
   }

   public showContextMenu(event: MouseEvent, actions: AbstractVSActions<any>): void {
      if(!this.touchDevice) {
         event.stopPropagation();
         this.openContextMenu.emit({
            actions,
            event
         });
      }
   }

   public getVariablesValues(name: string): string[] {
      return VSUtil.getVariableList(this.vsInfo.vsObjects, name);
   }

   get viewer(): boolean {
      return this.context.viewer || this.context.preview;
   }

   /**
    * Select an assembly by index in the vsobject array
    */
   public select(index: number, event: MouseEvent): void {
      // selecting embedded viewsheet causes children in the embedded vs not selected
      if(this.viewer && this.vsInfo.vsObjects[index].objectType == "VSViewsheet") {
         return;
      }

      if(this.dataTipService.isDataTip(this.vsInfo.vsObjects[index].absoluteName) &&
         this.dataTipService.dataTipName && !this.mobile)
      {
         return;
      }

      this.onSelectedAssemblyChanged.emit([index, this.vsObjectActions[index], event]);
   }

   /**
    * Check if a vsobject is selected
    */
   public isSelected(index: number): boolean {
      return this.selectedAssemblies && this.selectedAssemblies.indexOf(index) > -1;
   }

   isAtBottom(index: number, scaleToScreenOnly: boolean) {
      if(!this.scaleToScreen && scaleToScreenOnly || !this.allAssemblyBounds) {
         return false;
      }

      const {top, height} = this.vsInfo.vsObjects[index].objectFormat;
      return top + height === this.allAssemblyBounds.bottom;
   }

   submitClicked(name: string) {
      this.onSubmit.emit();
   }

   onMaxModeChange($event: {assembly: string, maxMode: boolean}): void {
      this.maxModeChange.emit($event);
   }

   isMaxModeHidden(model: VSObjectModel): boolean {
      if(!this.vsInfo || !model || !model.sheetMaxMode) {
         return false;
      }

      let maxObj = this.vsInfo.vsObjects.find(v => v["maxMode"]);

      if(maxObj == null) {
         return false;
      }

      const maxObjName = maxObj.absoluteName;

      if(model.objectType === "VSViewsheet" && !!maxObjName &&
         maxObjName.startsWith(model.absoluteName + "."))
      {
         return false;
      }

      if((model.objectType === "VSChart" || model.objectType === "VSTable" ||
          model.objectType == "VSCalcTable" || model.objectType == "VSCrosstab" ||
          model.objectType == "VSSelectionList" || model.objectType == "VSSelectionTree" ||
          model.objectType == "VSRangeSlider" || model.objectType == "VSSelectionContainer" ||
          model.objectType === "VSViewsheet") && model.absoluteName === maxObjName)
      {
         return false;
      }

      let containerName = model.container;

      while(!!containerName) {
         let container: VSObjectModel = this.vsInfo.vsObjects.find(
               (vso) => vso.absoluteName === containerName);

         if(!!container && containerName == maxObj.dataTip &&
            !(<any> container).adhocFilter)
         {
            return false;
         }

         containerName = container != null ? container.container : null;
      }

      return model.absoluteName !== maxObj.dataTip && !(<any> model).adhocFilter;
   }

   get popupShowing(): boolean {
      return this.dataTipService.isDataTipVisible(this.dataTipService.dataTipName) &&
         !!this.dataTipService.dataTipName || this.adhocFilterService.adhocFilterShowing ||
         !!this.popService.getPopComponent();
   }

   isPopupShowing(vsobj: VSObjectModel): boolean {
      return this.dataTipService.isDataTipVisible(this.dataTipService.dataTipName) &&
         this.dataTipService.dataTipName == vsobj.dataTip && !!vsobj.dataTip ||
         this.popService.getPopComponent() == vsobj.popComponent && !!vsobj.popComponent;
   }

   /**
    * Return whether the given object is being focused on by keyboard nav.
    * @param {VSObjectModel} object
    * @returns {boolean}
    */
   /**
    * A phone outlines the selected component, whose toolbar has replaced the dashboard's; without
    * it a tap on a header or border changes the toolbar with nothing to show why. An enlarged one
    * fills the screen and needs none.
    */
   isSelectionOutlined(object: VSObjectModel, index: number): boolean {
      return this.mobile && this.isSelected(index) && !(<any> object).maxMode &&
         this.vsObjectActions[index]?.toolbarActions.length > 0;
   }

   isFocused(object: VSObjectModel): boolean {
      return !!this.focusedObject && this.focusedObject.absoluteName == object.absoluteName;
   }

   /**
    * Setter for whether to force show the mini toolbar or not.
    * @param {boolean} show
    */
   showToolbar(show: boolean): void {
      this.forceShowMiniToolbar = show;
   }

   getAssemblyAsClass(object: VSObjectModel): string {
      return object.absoluteName.replace(/ /g, "-");
   }

   getAssemblyDivId(object: VSObjectModel): string {
      return this.dataTipService.getVSObjectId(object.absoluteName);
   }

   // Delegates to isAnchoredResident, the one anchored-set definition in mini-toolbar.service.ts. See
   // chart-card-design/Anchoring beyond charts - discussion.md.
   // Excluded only for the selection family in max mode (isMaxModeSelection below): those models
   // abandon objectFormat positioning there (see VSSelection.topPosition) and put padding constants
   // in objectFormat.top/left instead, so the lane origin the anchored geometry assumes doesn't
   // exist. Chart and table objectFormat is rewritten to true coordinates in max mode, so anchoring
   // still works for them there. isKebabResident below is the type+gate+lane condition alone, without
   // this method's selection-max-mode exclusion — it is what keeps the kebab reachable on touch
   // once this method stops anchoring it.
   public isToolbarAnchored(object: VSObjectModel): boolean {
      return this.isKebabResident(object) && !VSObjectContainer.isMaxModeSelection(object);
   }

   // A rich title fills its lane, so the strip keeps the kebab as an ordinary hover action.
   public hasRichTitleLane(object: VSObjectModel): boolean {
      return this.isToolbarAnchored(object) && (object as RichTitled).richTitle != null;
   }

   /**
    * Whether the anchored strip draws this assembly's drill filter and Date Comparison tips, in
    * place of the bare icons the chart or crosstab otherwise draws at its top right. True only
    * where the strip itself renders in a title lane (the conditions of the strip's own mount in the
    * template), so the tips are never drawn twice and never lost.
    */
   public stripCarriesTips(object: VSObjectModel): boolean {
      return (this.stripInLane(object) || this.stateIconsInCorner(object)) &&
         VSObjectContainer.isTipType(object);
   }

   /**
    * Whether a card with no usable title lane draws its state markers (Date Comparison, drill
    * filter) as icons beside the corner kebab, in place of the bare legacy icons. Same mount
    * conditions as the corner kebab itself.
    */
   private stateIconsInCorner(object: VSObjectModel): boolean {
      return !!object.vizModern && !this.mobile && !this.hideMiniToolbar && !!object.enabled &&
         this.isMiniToolbarVisible(object) && !this.isChromeSuppressed(object) &&
         !this.isToolbarAnchored(object) && this.isCornerKebab(object) && !(<any> object).maxMode;
   }

   /**
    * Whether this assembly's strip renders in its title lane, under the same conditions as the
    * strip's mount in the template.
    */
   private stripInLane(object: VSObjectModel): boolean {
      return !!object.vizModern && !this.mobile && !this.hideMiniToolbar && !!object.enabled &&
         this.isMiniToolbarVisible(object) && !this.isChromeSuppressed(object) &&
         this.isToolbarAnchored(object);
   }

   private static isTipType(object: VSObjectModel): boolean {
      return Tool.equalsIgnoreCase(object.objectType, "VSChart") ||
         Tool.equalsIgnoreCase(object.objectType, "VSCrosstab");
   }

   /**
    * The state icons the strip draws left of itself: Date Comparison first, then the drill filter.
    * Mirrors the conditions of the bare icons in vs-chart and vs-crosstab.
    */
   /**
    * The date comparison and drill descriptions are the HTML of their tooltips. A chip and a title
    * attribute show plain text: block tags become line breaks (a tooltip then reads as a short list,
    * one item per line), other tags are dropped, entities are decoded, spaces are collapsed.
    */
   private static plainText(html: string): string {
      if(!html) {
         return html;
      }

      return html.replace(/<\/?(p|br|div|li)[^>]*>/gi, "\n").replace(/<[^>]*>/g, "")
         .replace(/&nbsp;/g, " ").replace(/&lt;/g, "<").replace(/&gt;/g, ">")
         .replace(/&quot;/g, "\"").replace(/&amp;/g, "&")
         .split("\n").map(line => line.replace(/\s+/g, " ").trim()).filter(line => !!line)
         .join("\n");
   }

   public getLeadingItems(object: VSObjectModel): MiniToolbarLeadingItem[] {
      const inLane = this.stripInLane(object);
      const model = <any> object;
      if(!inLane && !this.stateIconsInCorner(object)) {
         return NO_LEADING_ITEMS;
      }

      const items: MiniToolbarLeadingItem[] = [];
      const tips = VSObjectContainer.isTipType(object);
      const chart = Tool.equalsIgnoreCase(object.objectType, "VSChart");
      const dc: string = tips ? VSObjectContainer.plainText(model.dateComparisonDescription) : null;
      const notApplied = !!model.dateComparisonDefined && !model.appliedDateComparison;

      if(dc && !this.dataTipService.isDataTipVisible(object.absoluteName)) {
         items.push({
            id: "date-comparison",
            icon: "calendar-double-icon",
            tooltip: notApplied ?
               "_#(js:Date comparison is defined but not in effect.)\n" +
               "_#(js:Drill filters are unavailable while a date comparison is defined.)" : dc,
            label: inLane ? "_#(js:Date Comparison)" : undefined,
            warning: notApplied,
            actionId: (chart ? "chart" : "crosstab") + " date-comparison"
         });
      }

      // The state marker. It extends the drill filter funnel: one icon for everything active on
      // the component, opening a popover that can clear each state.
      if(object.activeStates?.length) {
         items.push({
            id: "states", icon: "filter-active-icon",
            tooltip: object.activeStates.map(s => stateLabel(s) + ": " + s.text).join("\n"),
            states: object.activeStates
         });
      }
      else if(tips && object.drillTip) {
         items.push({ id: "drill-filter", icon: "filter-active-icon", tooltip: VSObjectContainer.plainText(object.drillTip) });
      }

      return items;
   }

   public onStateClear(state: ActiveStateModel): void {
      clearState(this.viewsheetClient, this.vsInfo.vsObjects, state);
   }

   public onStateClearAll(states: ActiveStateModel[]): void {
      clearStates(this.viewsheetClient, this.vsInfo.vsObjects, states);
   }

   /** The action that ends an enlarged view, for the components whose strip has one. */
   private static MAX_MODE_ACTIONS: { [type: string]: string } = {
      VSChart: "chart close-max-mode",
      VSTable: "table close-max-mode",
      VSCrosstab: "crosstab close-max-mode",
      VSCalcTable: "calc-table close-max-mode",
      VSSelectionList: "selection-list close-max-mode",
      VSSelectionTree: "selection-tree close-max-mode",
      VSSelectionContainer: "selection-container close-max-mode"
   };

   /**
    * An enlarged selection list or tree on a pointer device. It has no lane and no corner kebab, so
    * its way back is drawn as its own pill beside the floating strip.
    */
   public isFloatingMaxModeSelection(object: VSObjectModel): boolean {
      return !this.mobile && VSObjectContainer.isMaxModeSelection(object);
   }

   /**
    * Whether an enlarged selection list or tree draws its floating kebab over its title, under the
    * strip's own mount conditions, so the title keeps clear of it.
    */
   public hasFloatingKebab(object: VSObjectModel): boolean {
      return !!object.vizModern && !this.hideMiniToolbar && !!object.enabled &&
         this.isMiniToolbarVisible(object) && !this.isChromeSuppressed(object) &&
         this.isFloatingMaxModeSelection(object);
   }

   /**
    * How far the title of an enlarged selection list or tree stays clear of its floating strip:
    * the strip's width, from its buttons, and a gap. Never less than the lone kebab's 48px.
    */
   public getFloatingReserve(object: VSObjectModel, i: number): number {
      return Math.max(48, this.getFloatingStripWidth(i) + 8);
   }

   private getFloatingStripWidth(i: number): number {
      const actions = this.vsObjectActions[i]?.showingActions;
      return actions ? this.miniToolbarService.getEnlargedStripWidth(actions) : 0;
   }

   /**
    * The enlarged strip's positioning box: the card itself, so the strip right-aligns to the card's
    * right edge. An enlarged card fills the view from the origin; the stored left (20) is the
    * padding constant, so the box starts at 0 (getToolbarLeft) and takes the card's true width.
    */
   public getFloatingToolbarWidth(object: VSObjectModel): number {
      return object.realWidth || object.objectFormat.width;
   }

   /**
    * The title lane the enlarged selection strip centres itself in: the title's height, zero when
    * the title is hidden (the strip then keeps its fixed place at the card's top).
    */
   public getStripLaneHeight(object: VSObjectModel): number {
      return anchoredLaneHeight(object);
   }

   public hasMaxModeAction(object: VSObjectModel): boolean {
      return !!VSObjectContainer.MAX_MODE_ACTIONS[object.objectType];
   }

   private emitExitMaxMode(object: VSObjectModel): void {
      this.onLeadingItemClick(object, {
         id: "exit-max-mode", actionId: VSObjectContainer.MAX_MODE_ACTIONS[object.objectType]
      } as any);
   }

   /**
    * The enlarged component that can be returned to the dashboard, or null when none. Only a
    * modern component qualifies: its action menu words the same action "Back to dashboard",
    * where a classic one says "Show Actual Size", and the strip chip is modern-only too.
    */
   public getExitableMaxModeObject(): VSObjectModel | null {
      const object = this.vsInfo?.vsObjects.find(v => (<any> v).maxMode && v.vizModern &&
         this.hasMaxModeAction(v));
      return object || null;
   }

   /**
    * Returns the enlarged component to the dashboard, for the viewer toolbar's back button and
    * the Escape key. Returns whether there was a component to return.
    */
   public exitActiveMaxMode(): boolean {
      const object = this.getExitableMaxModeObject();

      if(!object) {
         return false;
      }

      this.emitExitMaxMode(object);
      return true;
   }

   /**
    * The action that closes an enlarged component for a phone's Back. Unlike the toolbar's way
    * back it is for any look, and covers the range slider.
    */
   private backCloseAction(object: VSObjectModel): string {
      return object.objectType === "VSRangeSlider" ? "range-slider close-max-mode" :
         VSObjectContainer.MAX_MODE_ACTIONS[object.objectType];
   }

   /**
    * Whether Back can close this component once it is enlarged. One inside an embedded viewsheet
    * is not among these objects and cannot.
    */
   public canCloseOnBack(name: string): boolean {
      return !!this.vsInfo?.vsObjects.some(
         v => v.absoluteName === name && !!this.backCloseAction(v));
   }

   /** Closes the enlarged component for Back. */
   public closeMaxModeOnBack(): void {
      const object = this.vsInfo?.vsObjects.find(
         v => (<any> v).maxMode && !!this.backCloseAction(v));

      if(object) {
         this.onLeadingItemClick(object, {
            id: "exit-max-mode", actionId: this.backCloseAction(object)
         } as any);
      }
   }

   public onLeadingItemClick(object: VSObjectModel, item: MiniToolbarLeadingItem): void {
      const index = this.vsInfo.vsObjects.indexOf(object);
      const actions = index >= 0 ? this.vsObjectActions[index] : null;

      if(actions && item.actionId) {
         actions.onAssemblyActionEvent.emit(new AssemblyActionEvent(item.actionId, object, null));
      }
   }

   /**
    * Whether this assembly type carries the resident/kebab-only design at all, regardless of
    * whether it can currently be geometrically anchored to a title lane (isToolbarAnchored above).
    * Touch has no hover, so a kebab that is resident only while anchored would be unreachable in
    * max mode, where anchoring is off — there is no lane — but the type still carries the design.
    * A lane too short to hold the strip opts out of the strip, measured by anchoredLaneHeight
    * against ANCHORED_LANE_MIN: it gets the corner kebab (isCornerKebab below) or, on a card
    * under ACTION_FLOOR, nothing — see isChromeSuppressed below. Neither falls back to the
    * floating strip.
    */
   public isKebabResident(object: VSObjectModel): boolean {
      return isAnchoredResident(object.objectType, object.vizModern, anchoredLaneHeight(object));
   }

   /**
    * Whether the kebab sits inside the card's top-right corner because the assembly has no usable
    * title lane: a hidden title or a lane under ANCHORED_LANE_MIN, on a card tall enough to hold
    * a control. Touch gets no corner kebab, and a max-mode selection list or tree keeps its
    * floating strip.
    */
   public isCornerKebab(object: VSObjectModel): boolean {
      return !this.mobile && this.isMiniToolbarVisible(object) &&
         !VSObjectContainer.isMaxModeSelection(object) &&
         isCornerKebab(object.objectType, object.vizModern, anchoredLaneHeight(object),
                       object.objectFormat.height);
   }

   /**
    * Whether covered controls keep clear of the corner: only where the kebab can draw, under the
    * same hideMiniToolbar and enabled gates as the strip's mount.
    */
   public hasCornerReserve(object: VSObjectModel): boolean {
      return !this.hideMiniToolbar && !!object.enabled && this.isCornerKebab(object);
   }

   /**
    * Whether the resident kebab draws inside this assembly's title lane, so the title keeps clear
    * of it: the strip's own mount conditions with an anchored, non-rich lane. False for a corner
    * kebab (no lane), a floating max-mode strip, a container child, a dropdown and touch, where the
    * title keeps its width. Drives the viz-lane-kebab class and its reserve.
    */
   public hasLaneKebab(object: VSObjectModel): boolean {
      return this.stripInLane(object) && !this.hasRichTitleLane(object);
   }

   /**
    * Whether an anchored type draws no chrome at all — no strip, no kebab, right-click only —
    * rather than falling back to the floating placement. That is a card too short to hold a
    * control (below ACTION_FLOOR) with no usable lane, and, on touch, a laneless card that would
    * otherwise carry the corner kebab: touch has no hover and takes the page-level mobile toolbar.
    *
    * Asked here rather than in the action layer because this is the only mount site that puts the
    * strip in a lane: the composer, the binding pane, both wizard panes and the embedded chart
    * overlay it on the assembly instead, and a rule about lane fit must not reach them.
    */
   public isChromeSuppressed(object: VSObjectModel): boolean {
      const lane = anchoredLaneHeight(object);
      const height = object.objectFormat.height;

      return isAnchoredChromeSuppressed(object.objectType, object.vizModern, lane, height) ||
         this.mobile && isCornerKebab(object.objectType, object.vizModern, lane, height);
   }

   /**
    * The glyph treatment for this assembly's anchored strip: which of the two inks reads against
    * the colour the strip sits on, and at what alpha. Memoized in the resolver, so calling this
    * from the template costs a map lookup per pass.
    */
   public getStripGlyphTone(object: VSObjectModel): StripGlyphTone {
      return stripGlyphTone(object);
   }

   /**
    * Selection list/tree in max mode: objectFormat.top/left hold VSSelectionBaseModel's
    * TOP_PADDING/LEFT_PADDING constants (30/20), not the assembly's true origin — the assembly's
    * own rendering ignores them too (see isToolbarAnchored above) and fills the container instead.
    * Floating top math already lands correctly off that stale top (see getToolbarTop); only
    * getToolbarLeft still needs an override, to compensate for the stale left.
    */
   private static isMaxModeSelection(object: VSObjectModel): boolean {
      return !!(<any> object).maxMode &&
         (Tool.equalsIgnoreCase(object.objectType, "VSSelectionList") ||
            Tool.equalsIgnoreCase(object.objectType, "VSSelectionTree"));
   }

   /**
    * The card inset the title lane sits inside. An assembly without a card has none, and neither
    * does a selection list or tree, whose card inset moves only its body under a flush title lane.
    */
   private static getLaneInset(object: VSObjectModel): { top: number, left: number, right: number } {
      const none = { top: 0, left: 0, right: 0, bottom: 0 };

      if(Tool.equalsIgnoreCase(object.objectType, "VSSelectionList") ||
         Tool.equalsIgnoreCase(object.objectType, "VSSelectionTree"))
      {
         return none;
      }

      return object.padding ?? none;
   }

   /**
    * The card's own border above a flush title lane. A selection list, tree or calendar draws its
    * lane inside a 1px card border and takes no inset above it, so the strip, centred in the lane,
    * starts one pixel lower than the object's top; every other type's lane starts at the inset it
    * already adds. Zero in max mode, where the card fills the view.
    */
   private static getLaneBorder(object: VSObjectModel): number {
      const type = object.objectType;

      if(!object.vizModern || (<any> object).maxMode ||
         !(Tool.equalsIgnoreCase(type, "VSSelectionList") ||
            Tool.equalsIgnoreCase(type, "VSSelectionTree") ||
            Tool.equalsIgnoreCase(type, "VSCalendar")))
      {
         return 0;
      }

      return CARD_BORDER;
   }

   /**
    * How far a marked table's card draws below objectFormat.top, as the table published it; zero
    * in max mode, where the card fills the view.
    */
   private static getCardTopShift(object: VSObjectModel): number {
      return !object.vizModern || (<any> object).maxMode ? 0 :
         (<BaseTableModel> object).cardTopShift || 0;
   }

   private static getTableTitleLift(object: VSObjectModel): number {
      const type = object.objectType;

      if(!object.vizModern || (type !== "VSTable" && type !== "VSCrosstab" &&
                                type !== "VSCalcTable"))
      {
         return 0;
      }

      return tableTitleLift(object.padding, (<BaseTableModel> object).titleVisible,
                            (<BaseTableModel> object).richTitle);
   }

   public getToolbarTop(object: VSObjectModel, i: number): number {
      if(this.isCornerKebab(object)) {
         // Where the strip of the same assembly with its title shown would sit: centred in the
         // title lane (a hidden title keeps its configured height), from the card inset. A chart's
         // top label room is part of padding.top but not of that inset, so it is left out. With no
         // configured lane the kebab keeps the corner inset.
         const lane = Math.round((<any> object).titleFormat?.height || 0);
         const maxOffset = Math.max(CORNER_KEBAB_INSET, object.objectFormat.height -
            GuiTool.MINI_TOOLBAR_HEIGHT_MODERN - CORNER_KEBAB_INSET);
         // A visible title lane under the strip's 26px (dense, 20px) takes controls fitted to it, so
         // the kebab sits clear of the lane's bottom; a hidden title keeps the 26px circle.
         const visibleLane = anchoredLaneHeight(object);
         const control = visibleLane > 0 ? laneControlHeight(visibleLane) :
            GuiTool.MINI_TOOLBAR_HEIGHT_MODERN;
         const centring = lane > 0 ?
            Math.min(maxOffset, Math.floor(Math.max(0, lane - control) / 2)) :
            CORNER_KEBAB_INSET;
         const overhang = (<VSChartModel> object).topLabelOverhang || 0;

         return object.objectFormat.top + VSObjectContainer.getCardTopShift(object) +
            VSObjectContainer.getLaneInset(object).top + VSObjectContainer.getLaneBorder(object) -
            overhang + centring;
      }

      if(this.isToolbarAnchored(object)) {
         // Inside the assembly, at the lane's top inset. The inset is the assembly's own card
         // inset — what vs-title already positions against. Centre the fixed-height strip in
         // whatever lane it has.
         // A rich lane centres it on the first row instead, clear of the rows below.
         const band = this.hasRichTitleLane(object) ?
            ((<RichTitled> object).richTitle.rowHeights?.[0] ?? 0) : anchoredLaneHeight(object);
         const slack = band - GuiTool.MINI_TOOLBAR_HEIGHT_MODERN;
         const centring = Math.floor(Math.max(0, slack) / 2);

         // a shrunk table in bottom tabs draws its card below objectFormat.top; a table's lane is
         // lifted with its title (see tableTitleLift)
         return object.objectFormat.top + VSObjectContainer.getCardTopShift(object) +
            VSObjectContainer.getLaneInset(object).top + VSObjectContainer.getLaneBorder(object) +
            centring - VSObjectContainer.getTableTitleLift(object);
      }

      let actionHeight = 28;
      let top = object.objectFormat.top;

      if(Tool.equalsIgnoreCase(object.objectType, "VSRangeSlider") && top < actionHeight) {
         top = top + object.objectFormat.height + actionHeight;
      }

      return top;
   }

   public getActionsWidth(object: VSObjectModel, i: number): number {
      return this.miniToolbarService.getActionsWidth(this.vsObjectActions[i].toolbarActions);
   }

   public getToolbarLeft(object: VSObjectModel, i: number): number {
      let left: number;

      // 1. the left property of max mode has setting to 0 in server
      // 2. some max mode assembly has not start from 0. e.g. selection list.
      left = object.objectFormat.left;

      if(i >= this.vsObjectActions.length) {
         return left;
      }

      if(this.isToolbarAnchored(object) || this.isCornerKebab(object)) {
         // The lane's left inset. The strip's own box spans the whole lane (see
         // getAnchoredToolbarWidth) and the pill right-aligns itself inside it with margin-left:
         // auto, so the right inset is reached by layout rather than by subtracting an estimated
         // strip width here — an estimate that would drift with theme tokens, count buttons touch
         // never renders, and disagree with the cached markup after a band-crossing resize.
         // No viewport clamping: an anchored strip is inside the assembly, so there are no
         // viewport bounds to clamp against.
         return left + VSObjectContainer.getLaneInset(object).left;
      }

      // .mini-toolbar-container is width: fit-content !important, so its true rendered width is not
      // knowable here — there is no way to compute the real right edge directly. left + width
      // deliberately overshoots it instead (objectFormat.left/width both carry the padding
      // constants), and getToolbarLeft's overflow-viewport clamp below right-aligns the strip
      // against that overshoot. Leaning on the clamp as an alignment primitive is the mechanism.
      // The enlarged strip right-aligns itself inside a box that spans the card (see
      // getFloatingToolbarWidth), so nothing here is estimated.
      if(this.hasFloatingKebab(object)) {
         return 0;
      }

      if(VSObjectContainer.isMaxModeSelection(object)) {
         left = object.objectFormat.left + object.objectFormat.width;
      }

      return this.miniToolbarService.getToolbarLeft(left, this.containerBounds,
         this.scaleService.getCurrentScale(),
         this.containerScrollLeft, this.checkContainerHasVerticalScrollbar(),
         this.vsObjectActions[i].showingActions, this.embeddedVSBounds, (<any> object).maxMode);
   }

   /**
    * The anchored strip's positioning box: the title lane itself, inset to inset. It becomes the
    * host's inline width, giving the pill (width: fit-content) the free space its margin-left:
    * auto absorbs to right-align. The host is pointer-events: none and .mini-toolbar-bottom is
    * transparent and pointer-events: none too, so a lane-wide box adds no hit target over the plot.
    * A shrunk table's card is narrower than its design width; realWidth carries it.
    * On a rich lane the box ends left of an info button on row 1 that the pill would cover,
    * unless the title keeps a lead clear for the marker: the box then stays whole, so the marker
    * rests there, and only the revealed strip steps aside (getRevealShift).
    */
   public getAnchoredToolbarWidth(object: VSObjectModel): number {
      const box = this.getAnchoredBox(object);
      return box.lead ? box.lane : box.width;
   }

   /**
    * How far a rich lane's revealed strip steps left of the lane's end to clear a row 1 info
    * button, when the title keeps a lead clear for the marker at rest; 0 otherwise.
    */
   public getRevealShift(object: VSObjectModel): number {
      const box = this.getAnchoredBox(object);
      return box.lead ? box.lane - box.width : 0;
   }

   private getAnchoredBox(object: VSObjectModel): { lane: number, width: number, lead: boolean } {
      const inset = VSObjectContainer.getLaneInset(object);
      const lane = (object.realWidth || object.objectFormat.width) - inset.left - inset.right;
      const pill = this.pillWidths.get(object.absoluteName);

      if(pill > 0 && this.hasRichTitleLane(object)) {
         const titled = <RichTitled> object;
         const width = richLaneToolbarWidth(lane, pill, infoButtonBoxes(titled.richTitle),
                                            richTitleContentLeft(titled.titleFormat));
         return { lane, width, lead: titled.richTitle.lead > 0 };
      }

      return { lane, width: lane, lead: false };
   }

   // the measured width of a rich lane's pill
   setPillWidth(object: VSObjectModel, width: number): void {
      if(this.pillWidths.get(object.absoluteName) !== width) {
         this.pillWidths.set(object.absoluteName, width);
         this.changeDetectorRef.detectChanges();
      }
   }

   /**
    * The corner kebab's positioning box: the card's width inside its insets, less the corner
    * offset so the pill clears the card's right edge by as much as it clears the top.
    */
   public getCornerToolbarWidth(object: VSObjectModel): number {
      return this.getAnchoredToolbarWidth(object) - CORNER_KEBAB_INSET;
   }

   public getToolbarWidth(object: VSObjectModel): number {
      return this.miniToolbarService.getToolbarWidth(object, this.containerBounds,
                                                     this.scaleService.getCurrentScale(),
                                                     this.containerScrollLeft,
                                                     this.checkContainerHasVerticalScrollbar(),
                                                     this.embeddedVSBounds);
   }

   // Reading scrollHeight/clientHeight forces a synchronous layout, and the template asks for
   // this on every change detection tick, once per object. While a viewsheet is loading there is
   // a tick for every message, each after a DOM change, so each ask re-did the layout of the
   // whole page. A scrollbar only appears or goes away when the content or the window is
   // resized, so the answer is kept for a short time; scroll and resize events refresh it.
   private verticalScrollbarCache: boolean = null;
   private verticalScrollbarCheckedAt = 0;

   private checkContainerHasVerticalScrollbar(): boolean {
      const now = performance.now();

      if(this.verticalScrollbarCache == null ||
         now - this.verticalScrollbarCheckedAt > VSObjectContainer.SCROLLBAR_CHECK_INTERVAL)
      {
         this.verticalScrollbarCache =
            this.containerRef.scrollHeight > this.containerRef.clientHeight;
         this.verticalScrollbarCheckedAt = now;
      }

      return this.verticalScrollbarCache;
   }

   private static readonly SCROLLBAR_CHECK_INTERVAL = 200;

   openWizardPane(evt: any) {
      if(!!evt) {
         this.onEditChart.emit(evt.objectModel);
      }
   }

   isActivePopComponent(vsObject: VSObjectModel): boolean {
      const popComponent = this.popService.getPopComponent();

      if(!popComponent) {
         return false;
      }

      if(this.popService.isPopComponent(vsObject.absoluteName) &&
         popComponent === vsObject.absoluteName)
      {
         return true;
      }

      // Also boost the z-index of the children of a group container when the group
      // container itself is the active pop component -- otherwise the children remain
      // stacked below the container's own boosted, opaque background image/border and
      // the pop-up appears blank. Mirrors DataTipService.isCurrentDataTip's
      // container-match arm (see needsZIndexBoost's dataTip check just below). Walk the
      // full container ancestor chain (mirrors zIndex()'s loop below) so a grandchild
      // nested through an intermediate Tab/GroupContainer is still boosted.
      for(let container = vsObject.container; container; ) {
         if(this.popService.isPopComponent(container) && popComponent === container) {
            return true;
         }

         const containerObj = this.vsInfo.vsObjects.find(v => v.absoluteName === container);
         container = containerObj ? containerObj.container : null;
      }

      return false;
   }

   private isOpenDropdownCalendar(vsObject: VSObjectModel): boolean {
      const calendar = vsObject as VSCalendarModel;
      return this.viewer && vsObject.objectType === "VSCalendar" &&
         !!calendar.dropdownCalendar && !!calendar.calendarsShown;
   }

   // An expanded dropdown selection list/tree, detected the same way VSSelection.disPlayZIndex
   // raises its own body (+9999).
   private isOpenDropdownSelection(vsObject: VSObjectModel): boolean {
      const selection = vsObject as VSSelectionBaseModel;
      return this.viewer &&
         (vsObject.objectType === "VSSelectionList" || vsObject.objectType === "VSSelectionTree") &&
         !!selection.dropdown && !SelectionBaseController.isHidden(selection);
   }

   needsZIndexBoost(vsObject: VSObjectModel): boolean {
      // Boost the z-index of a max-mode assembly (or an embedded viewsheet containing one)
      // so its stacking context escapes any ancestor's local z-order and renders above
      // page-level chrome, mirroring the datatip/pop-component cases below.
      if((<any> vsObject).maxMode) {
         return true;
      }

      if(this.isActiveDataTipBoost(vsObject)) {
         return true;
      }

      // Boost the z-index of any embedded viewsheet that contains the active pop component
      // so it renders above the dim canvas (mirrors the datatip case above).
      // Guard with hasPopUpComponentShowing() to avoid using stale getPopComponent() state
      // when no pop component is actually visible (which could incorrectly boost an embedded
      // VS with a higher natural z-index than the datatip, covering the datatip).
      if(vsObject.objectType === "VSViewsheet" && this.popService.hasPopUpComponentShowing()) {
         const popComponent = this.popService.getPopComponent();
         return !!popComponent && popComponent.startsWith(vsObject.absoluteName + ".");
      }

      return false;
   }

   // True when vsObject is boosted specifically because it is the active Data Tip's own
   // content (or an embedded viewsheet containing it) -- split out from needsZIndexBoost()
   // so getContainerZIndex() can give this case a strictly higher tier than a merely-max-mode
   // (or pop-component) boost. Independent of whether vsObject also happens to be max-mode.
   private isActiveDataTipBoost(vsObject: VSObjectModel): boolean {
      if(!this.dataTipService.dataTipName) {
         return false;
      }

      if(this.dataTipService.isCurrentDataTip(vsObject.absoluteName, vsObject.container)) {
         return true;
      }

      // Any embedded viewsheet that contains the active datatip, so the popup and its
      // overflow content render above the dim canvas.
      return vsObject.objectType === "VSViewsheet" &&
         this.dataTipService.dataTipName.startsWith(vsObject.absoluteName + ".");
   }

   popUpContentZIndex(vsObject: VSObjectModel): number {
      return DateTipHelper.getPopUpContentZIndex(this.zIndex(vsObject));
   }

   // The actual stacking-context z-index used for vsObject's own ".vs-object-parent-container"
   // (see the [style.z-index] binding on that element in the template). The mini-toolbar is a
   // sibling of that element, not a child, so it must be given a z-index derived from this same
   // value (rather than a fixed CSS constant) to reliably stack above the assembly's own content
   // -- assembly z-index values are server-assigned and can be arbitrarily large (e.g. for
   // embedded-viewsheet or max-mode assemblies), easily exceeding any hardcoded CSS z-index.
   getContainerZIndex(vsObject: VSObjectModel): number {
      if(!this.isActivePopComponent(vsObject) && !this.needsZIndexBoost(vsObject)) {
         // The mini-toolbar of an assembly *inside* an embedded viewsheet is painted above that
         // viewsheet's own box (MiniToolbar.topY subtracts MINI_TOOLBAR_HEIGHT, and the
         // forceAbove binding forces that even for an assembly at the embedded viewsheet's very
         // top) while still being ranked inside this element's stacking context. It therefore
         // cannot escape this context no matter how large getMiniToolbarZIndex() makes it, so an
         // outer assembly with a higher z-index paints over it (#75916 follow-up). Lift the whole
         // embedded viewsheet while it is hovered. Only while hovered: outer assemblies are
         // legitimately authored above an embedded viewsheet, and permanently reordering them
         // would break those layouts. The boost stays well below popUpContentBoostZIndex so it
         // never competes with the max-mode/pop-component/data-tip tiers below.
         if(this.isOpenDropdownCalendar(vsObject) || this.isOpenDropdownSelection(vsObject)) {
            // Bug #78478: in the viewer every assembly is its own stacking context, so the
            // +9999 the calendar applies to itself (vs-calendar.component.html) stays trapped
            // inside this wrapper. Raise the wrapper too, or a later, higher-z-index assembly
            // paints over the open date grid and takes the clicks. Same boost the composer
            // already gives it. An open dropdown selection list/tree has the same problem
            // (VSSelection.disPlayZIndex); in a tab or group it used to be lifted only by the
            // container z-index the client no longer adds (Bug #81981).
            return this.zIndex(vsObject) + 9999;
         }

         return this.isHoveredEmbeddedViewsheet(vsObject)
            ? this.zIndex(vsObject) + GuiTool.MINI_TOOLBAR_MIN_ZINDEX
            : this.zIndex(vsObject);
      }

      const isDataTipBoost = this.isActiveDataTipBoost(vsObject);

      // An active Data Tip (or an embedded viewsheet containing one) must render above a
      // merely-max-mode (or pop-component) boosted sibling -- otherwise "Show Maximized" on one
      // assembly can hide a completely different assembly's Data Tip popup behind it (#76461,
      // #76458). Doubling the boost for this case mirrors the existing extra "+1000 while
      // popShowing" tier already applied on top of this same constant in
      // VSDataTipDirective.ngDoCheck(). This wins as long as the two assemblies' own base
      // zIndex() values differ by less than popUpContentBoostZIndex (99999) -- true for any
      // realistic nesting depth given this codebase's z-index gaps (Viewsheet.NORMAL_ZINDEX_GAP/
      // CONTAINER_ZINDEX_GAP/VIEWSHEET_ZINDEX_GAP are 1/50/1000), but not an absolute guarantee:
      // zIndex() can add +5000 for an assembly with annotations or +getPopUpContentBoostZIndex()
      // for an adhoc filter, which does eat into that margin.
      // Both tiers go through the pop-content clamp so neither can cross the
      // .fixed-dropdown layer; the ceiling is far above any realistic zIndex(), so the
      // data tip still outranks a merely-max-mode sibling.
      return isDataTipBoost
         ? DateTipHelper.getPopUpContentZIndex(
              this.zIndex(vsObject) + DateTipHelper.getPopUpContentBoostZIndex())
         : this.popUpContentZIndex(vsObject);
   }

   // The mini-toolbar's z-index (see [zIndex] binding on <mini-toolbar> in the template) is
   // getContainerZIndex(vsObject) + 1 -- it only needs to outrank its own assembly's stacking
   // context, not unrelated sibling assemblies elsewhere on the canvas. Clamp it to the same
   // floor as the toolbar's base CSS z-index so it still beats ordinary siblings with a higher
   // server-assigned z-index (e.g. #75948), while preserving the larger boosted value for
   // max-mode/embedded/datatip cases where the server z-index can exceed that floor.
   getMiniToolbarZIndex(vsObject: VSObjectModel): number {
      return Math.max(this.getContainerZIndex(vsObject) + 1, GuiTool.MINI_TOOLBAR_MIN_ZINDEX);
   }

   zIndex(vsObject: VSObjectModel): number {
      const adhocFilter = (<any> vsObject).adhocFilter;

      if(!adhocFilter && (this.popService.isPopSource(vsObject.absoluteName) ||
         this.dataTipService.isDataTipSource(vsObject.absoluteName)))
      {
         return DateTipHelper.getPopUpSourceZIndex();
      }

      // The server already sends absolute z-indexes for container children: a container's
      // children are renumbered from the container's own z-index (container + 1, ...), and all
      // assemblies of the viewsheet are painted as flat siblings in one stacking context. So the
      // ancestors' z-index must NOT be added again here -- doing so lifts a group/tab child above
      // top-level objects that the server stacks over it (#81981). This also keeps a max-mode
      // assembly below its own adhoc filter popup (#75990).
      let zIndex = vsObject.objectFormat.zIndex;

      // Assemblies with visible assembly annotations must appear above all regular objects.
      // Without this, another assembly's stacking context (position:relative + z-index) can
      // trap the annotation inside, making it invisible behind the overlapping assembly.
      // Data annotations are rendered in the chart-annotation-overlay so they don't need this boost.
      if(vsObject.assemblyAnnotationModels?.length > 0) {
         zIndex += 5000;
      }

      // Adhoc filters are temporary VS objects, not VSPopComponent content, but they
      // still need to paint above the source table/crosstab while preserving container order.
      if(adhocFilter) {
         zIndex += DateTipHelper.getPopUpContentBoostZIndex();
      }

      return zIndex;
   }

   getVsObjectPosition(obj: VSObjectModel, i, top: boolean): number {
      if(obj.objectType === "VSCalcTable" || obj.objectType === "VSTable" ||
         obj.objectType === "VSCrosstab")
      {
         if(!(this.viewer || this.embeddedVS) || (<any> obj).maxMode) {
            return null;
         }

         return top ? obj?.objectFormat?.top + VSObjectContainer.getCardTopShift(obj)
            : obj?.objectFormat?.left;
      }
      else if(obj.objectType === "VSChart") {
         // an enlarged chart in the Portal viewer sits at the offset of its box (written to its
         // object format by the chart component), otherwise at the origin
         return (<any> obj).maxMode ? ((<any> obj).maxBox ? (top ? obj.objectFormat.top : obj.objectFormat.left) : 0)
            : (this.viewer || obj.inEmbeddedViewsheet && !this.context.binding
            ? top ? obj?.objectFormat?.top : obj?.objectFormat?.left : 0);
      }
      else if(obj.objectType === "VSViewsheet") {
         // an embedded viewsheet containing a max-mode descendant is flagged via the same
         // (obj as any).maxMode marker (see viewer-app/vs-viewsheet onMaxModeChanged) so its
         // focus overlay lines up with the descendant filling the viewport from (0, 0).
         return (<any> obj).maxMode ? 0 : (top ? obj?.objectFormat?.top : obj?.objectFormat?.left);
      }
      else if(obj.objectType === "VSRangeSlider") {
         (this.viewer || this.embeddedVS) && obj.containerType !== "VSSelectionContainer" ?
            top ? obj?.objectFormat?.top : obj?.objectFormat?.left : null;
      }
      else if(obj.objectType === "VSSelectionTree" || obj.objectType === "VSSelectionList") {
         if(top) {
            if((this.viewer || this.embeddedVS) && !(<VSSelectionBaseModel> obj).maxMode
               && obj.containerType !== "VSSelectionContainer")
            {
               const bottomTab = VSUtil.getBottomTabContainer(obj, this.vsInfo?.vsObjects);
               const inBottomTab = !!bottomTab;
               const selModel = <VSSelectionBaseModel> obj;

               if(this.isAtBottom(i, true) && selModel.dropdown &&
                  !SelectionBaseController.isHidden(selModel) &&
                  !inBottomTab)
               {
                  let bodyHeight = this.getSelectionBodyHeight(selModel);
                  let popDown = this.containerBounds?.height - obj?.objectFormat?.top -
                     selModel?.titleFormat?.height - bodyHeight > 0;

                  return popDown ? obj?.objectFormat?.top : obj?.objectFormat?.top - bodyHeight;
               }
               else if(selModel.dropdown && inBottomTab) {
                  // applies whether the dropdown is collapsed or expanded; the collapsed
                  // case is critical because it's where objectFormat.top would be stale
                  // when bottomTabs is toggled via script.
                  const expanded = !SelectionBaseController.isHidden(selModel);
                  return VSUtil.computeBottomTabSelectionTop(
                     bottomTab.objectFormat.top, selModel.titleFormat.height,
                     expanded, this.getSelectionBodyHeight(selModel), selModel.searchDisplayed);
               }
               else {
                  return obj?.objectFormat?.top;
               }
            }

            return null;
         }
         else {
            if((this.viewer || this.embeddedVS) && obj.containerType !== "VSSelectionContainer"
               && !(<any> obj).maxMode)
            {
               if(!(<any> obj)?.maxMode) {
                  return obj?.objectFormat?.left;
               }

               return obj?.objectFormat?.left / (this.scale ?? 1);
            }
            else {
               return null;
            }
         }
      }
      else if(obj.objectType === "VSCalendar") {
         if(top && (this.viewer || this.embeddedVS)
            && VSUtil.isInBottomTabContainer(obj, this.vsInfo?.vsObjects))
         {
            const borderExcess = Tool.getMarginSize(obj?.objectFormat?.border?.bottom)
               + Tool.getMarginSize(obj?.objectFormat?.border?.top);

            // a Date field's panel is appended under the page body: no dropdown body shift (Bug #85437)
            if((<any> obj).dropdownCalendar && !(<any> obj).dateField) {
               if((<any> obj).calendarsShown) {
                  return obj?.objectFormat?.top - VSUtil.CALENDAR_BODY_HEIGHT - borderExcess;
               }

               return obj?.objectFormat?.top - borderExcess;
            }

            return obj?.objectFormat?.top - borderExcess;
         }
      }

      return top ? obj?.objectFormat?.top : obj?.objectFormat?.left;
   }

   private getSelectionBodyHeight(obj: VSSelectionBaseModel): number {
      const titleBorders = obj.titleFormat.border;
      const objectBorders = obj.objectFormat.border;
      let topMarginTitle = 0;

      if(obj.containerType === "VSSelectionContainer") {
         if(obj.dropdown) {
            objectBorders.bottom = null;
         }

         topMarginTitle = -(Tool.getMarginSize(titleBorders.top) +
            Tool.getMarginSize(objectBorders.top));
      }
      else {
         topMarginTitle = -Tool.getMarginSize(titleBorders.top);
      }

      const bottomMargin: number = Tool.getMarginSize(obj.objectFormat.border.bottom);
      const topMargin: number = Tool.getMarginSize(obj.objectFormat.border.top);
      const offset = Math.max(0, bottomMargin + topMargin + topMarginTitle);
      return obj.containerType === "VSSelectionContainer" ?
         obj.objectFormat.height - obj.titleFormat.height :
         obj.dropdown && !obj.maxMode ? this.getSelectionCellHeight(obj) * obj.listHeight
            : obj.objectFormat.height -
            (!this.viewer || obj.titleVisible ? obj.titleFormat.height : 0) - offset;
   }

   private getSelectionCellHeight(obj: VSSelectionBaseModel): number {
      return this.mobile ? Math.max(40, obj.cellHeight) : obj.cellHeight;
   }

   private resetAssemblyAction(name: string) {
      if(!name || !this.vsInfo?.vsObjects) {
         return;
      }

      for(let i = 0; i < this.vsInfo.vsObjects.length; i++) {
         if(this.vsInfo.vsObjects[i].absoluteName === name) {
            this.vsObjectActions[i].resetAssemblyMenuActions();
         }
      }
   }

   showingPopUpOrDataTip(): boolean {
      // Only the top-level container renders the dim canvas; embedded viewsheet containers
      // rely on z-index ordering relative to the top-level canvas instead
      if(this.embeddedVS) {
         return false;
      }

      let showingPop = this.popService.hasPopUpComponentShowing() || this.dataTipService.hasDataTipShowing();

      if(showingPop && !this.popDimDrew) {
         setTimeout(() => this.drawPopDim());
         this.popDimDrew = true;
      }

      if(!showingPop) {
         this.popDimDrew = false;
      }

      return showingPop;
   }

   getPopDimZIndex(): number {
      return DateTipHelper.getPopUpBackgroundZIndex();
   }

   private drawPopDim(): void {
      if(this.popUpDim?.nativeElement && this.vsInfo?.vsObjects) {
         let context = this.popUpDim.nativeElement.getContext("2d");
         context.clearRect(0, 0, this.popUpDim.nativeElement.width, this.popUpDim.nativeElement.height);
         context.fillStyle = DateTipHelper.popDimColor;
         context.fillRect(0, 0, this.getPopDimWidth(), this.getPopDimHeight());
      }
   }

   getPopDimWidth(): number {
      return this.embeddedVS ? this.embeddedVSBounds?.width : this.containerRef.scrollWidth;
   }

   getPopDimHeight(): number {
      return this.embeddedVS ? this.embeddedVSBounds?.height : this.containerRef.scrollHeight;
   }

   getActualWidth(vsObject: VSObjectModel): number {
      return this.dataTipService.isDataTip(vsObject.absoluteName) && !!vsObject.realWidth ?
         vsObject.realWidth : vsObject.objectFormat.width;
   }

   /**
    * The focus outline's height; a shifted card keeps its bottom on the design bottom.
    */
   getVsObjectHeight(vsObject: VSObjectModel): number {
      const shift = VSObjectContainer.getCardTopShift(vsObject);

      return shift > 0 ? vsObject.objectFormat.height - shift
         : (<any> vsObject).objectHeight || vsObject.objectFormat.height;
   }

   onMouseEnter(vsObject: VSObjectModel, event: any): void {
      this.miniToolbarService.handleMouseEnter(vsObject?.absoluteName, event);

      if(vsObject?.objectType === "VSViewsheet") {
         this.hoveredEmbeddedVS = vsObject.absoluteName;
      }
   }

   // Paired with onMouseEnter's VSViewsheet arm. The mini-toolbars of the assemblies inside an
   // embedded viewsheet are DOM descendants of that assembly's ".vs-object-parent-container",
   // so moving the pointer from the embedded content onto one of those toolbars does not fire
   // mouseleave here -- the boost survives long enough to click a toolbar button.
   onMouseLeave(vsObject: VSObjectModel): void {
      if(vsObject?.objectType === "VSViewsheet" &&
         this.hoveredEmbeddedVS === vsObject.absoluteName)
      {
         this.hoveredEmbeddedVS = null;
      }
   }

   // True while the pointer is inside this embedded viewsheet (or one of its assemblies'
   // mini-toolbars). See getContainerZIndex for why that has to lift the whole subtree.
   isHoveredEmbeddedViewsheet(vsObject: VSObjectModel): boolean {
      return !!this.hoveredEmbeddedVS && this.hoveredEmbeddedVS === vsObject.absoluteName;
   }

   getChartDataAnnotations(vsObject: VSObjectModel): VSAnnotationModel[] {
      return (vsObject as VSChartModel).dataAnnotationModels || [];
   }

   annotationMouseSelect(event: [VSAnnotationModel, MouseEvent], vsObject: VSObjectModel): void {
      const [ann, mouseEvent] = event;

      if((mouseEvent.ctrlKey || mouseEvent.button === 2) && vsObject.selectedAnnotations) {
         const currentIndex = vsObject.selectedAnnotations.indexOf(ann.absoluteName);

         if(currentIndex === -1) {
            vsObject.selectedAnnotations.push(ann.absoluteName);
         }
      }
      else {
         vsObject.selectedAnnotations = [ann.absoluteName];
      }

      if(mouseEvent.button === 2) {
         const vsObjectIndex = this.vsInfo.vsObjects.indexOf(vsObject);

         if(vsObjectIndex >= 0 && this.vsObjectActions[vsObjectIndex]) {
            this.showContextMenu(mouseEvent, this.vsObjectActions[vsObjectIndex]);
         }
      }
   }

   isChartAnnotationSelected(ann: VSAnnotationModel, vsObject: VSObjectModel): boolean {
      return ann && vsObject.selectedAnnotations &&
         vsObject.selectedAnnotations.indexOf(ann.absoluteName) > -1;
   }

   removeAnnotationFromOverlay(ann: VSAnnotationModel, vsObject: VSObjectModel): void {
      this.removeAnnotations.emit();
      vsObject.selectedAnnotations = (vsObject.selectedAnnotations || [])
         .filter(name => name !== ann.absoluteName);
   }

   getChartAnnotationTetherTo(vsObject: VSObjectModel): Rectangular {
      const fmt = vsObject.objectFormat;
      return { x: fmt.left, y: fmt.top, width: fmt.width, height: fmt.height };
   }

   getChartAnnotationRestrictTo(vsObject: VSObjectModel): Rectangular {
      const chart = vsObject as VSChartModel;
      const contentBounds = chart.plot.layoutBounds;
      const fmt = vsObject.objectFormat;
      const titleHeight = chart.titleVisible ? chart.titleFormat.height : 0;
      return {
         x: fmt.left + contentBounds.x + (chart.padding?.left || 0),
         y: fmt.top + contentBounds.y + (chart.padding?.top || 0) + titleHeight,
         width: contentBounds.width,
         height: contentBounds.height
      };
   }

   isObjectRendered(vsObject: VSObjectModel) {
      return !this.virtualScrolling || this.renderedObjects.get(vsObject.absoluteName) === true;
   }

   private updateRendered(): void {
      if(this.virtualScrolling && !!this.scrollViewport &&
         this.isRectInitialized(this.scrollViewport))
      {
         this.vsInfo.vsObjects.forEach((vsObject, index) => {
            const rendered = this.renderedObjects.get(vsObject.absoluteName);

            if(!rendered) {
               const height = ((vsObject as any).objectHeight as number) || vsObject.objectFormat.height;
               const rect = {
                  top: this.getVsObjectPosition(vsObject, index, true),
                  left: this.getVsObjectPosition(vsObject, index, false),
                  width: this.getActualWidth(vsObject),
                  height
               };

               if(this.isRectInitialized(rect)) {
                  const newRendered = this.isInScrollViewport(rect);

                  if(newRendered && rendered == undefined &&
                     (vsObject.objectType === "VSCalcTable" ||
                        vsObject.objectType === "VSCrosstab"  ||
                        vsObject.objectType === "VSTable" ||
                        vsObject.objectType === "VSViewsheet"))
                  {
                     const event = {
                        vsRuntimeId: this.vsInfo.runtimeId,
                        assemblyName: vsObject.absoluteName
                     };
                     this.viewsheetClient.sendEvent("/events/vs/refresh/assembly/view", event);
                  }

                  if(newRendered) {
                     this.renderedObjects.set(vsObject.absoluteName, newRendered);
                  }
               }
            }
         });
      }
   }

   private isRectInitialized(rect: ScrollViewportRect): boolean {
      return rect.top > 0 || rect.left > 0 || rect.width > 0 || rect.height > 0;
   }

   private isInScrollViewport(bounds: ScrollViewportRect): boolean {
      if(bounds.left + bounds.width < this.scrollViewport.left ||
         this.scrollViewport.left + this.scrollViewport.width < bounds.left)
      {
         return false;
      }

      if(bounds.top + bounds.height < this.scrollViewport.top ||
         this.scrollViewport.top + this.scrollViewport.height < bounds.top)
      {
         return false;
      }

      return true;
   }
}
