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
   EventEmitter,
   forwardRef,
   Input,
   NgZone,
   OnChanges,
   OnDestroy,
   Output,
   SimpleChanges
} from "@angular/core";
import { Observable } from "rxjs";
import { Tool } from "../../../../../../shared/util/tool";
import { Dimension } from "../../../common/data/dimension";
import { HyperlinkViewModel } from "../../../common/data/hyperlink-model";
import { Rectangle } from "../../../common/data/rectangle";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { UpdateZIndexesCommand } from "../../../composer/gui/vs/command/update-zindexes-command";
import { ActionsContextmenuComponent } from "../../../widget/fixed-dropdown/actions-contextmenu.component";
import { DropdownOptions } from "../../../widget/fixed-dropdown/dropdown-options";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { AbstractVSActions } from "../../action/abstract-vs-actions";
import { AssemblyActionFactory } from "../../action/assembly-action-factory.service";
import { ChartActions } from "../../action/chart-actions";
import { AddVSObjectCommand } from "../../command/add-vs-object-command";
import { RefreshEmbeddedVSCommand } from "../../command/refresh-embeddedvs-command";
import { RefreshVSObjectCommand } from "../../command/refresh-vs-object-command";
import { RemoveVSObjectCommand } from "../../command/remove-vs-object-command";
import { ContextProvider } from "../../context-provider.service";
import { ViewsheetInfo } from "../../data/viewsheet-info";
import { RemoveAnnotationEvent } from "../../event/annotation/remove-annotation-event";
import { BaseTableModel } from "../../model/base-table-model";
import { VSChartModel } from "../../model/vs-chart-model";
import { VSObjectModel } from "../../model/vs-object-model";
import { VSViewsheetModel } from "../../model/vs-viewsheet-model";
import { VSUtil } from "../../util/vs-util";
import { NavigationComponent } from "../abstract-nav-component";
import { DataTipService } from "../data-tip/data-tip.service";
import { DateTipHelper } from "../data-tip/date-tip-helper";
import { PopComponentService } from "../data-tip/pop-component.service";
import { NavigationKeys } from "../navigation-keys";
import { SelectionMobileService } from "../selection/services/selection-mobile.service";
import { VSSelectionBaseModel } from "../../model/vs-selection-base-model";
import { VSCalendarModel } from "../../model/calendar/vs-calendar-model";
import { VSObjectContainer } from "../vs-object-container.component";


declare const window: any;

@Component({
    selector: "vs-viewsheet",
    templateUrl: "vs-viewsheet.component.html",
    styleUrls: ["vs-viewsheet.component.scss"],
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [forwardRef(() => VSObjectContainer)]
})
export class VSViewsheet extends NavigationComponent<VSViewsheetModel> implements OnChanges, OnDestroy {
   @Input() deployed: boolean;
   @Input() variableValues: (objName: string) => string[];
   @Input() public selectedAssemblies: number[];
   @Input() submitted: Observable<boolean>;
   @Input() touchDevice: boolean = false;
   @Input() appSize: Dimension;
   @Input() public containerRef: HTMLElement;
   @Output() public onOpenViewsheet = new EventEmitter<string>();
   @Output() public onEditTable = new EventEmitter<BaseTableModel>();
   @Output() public onEditChart = new EventEmitter<VSChartModel>();
   @Output() onSelectedAssemblyChanged =
      new EventEmitter<[number, AbstractVSActions<any>, MouseEvent]>();
   @Output() maxModeChange = new EventEmitter<{assembly: string, maxMode: boolean}>();
   @Output() onOpenChartFormatPane = new EventEmitter<VSChartModel>();
   @Output() submitClicked = new EventEmitter();
   @Output() onOpenConditionDialog = new EventEmitter<BaseTableModel>();
   @Output() onOpenHighlightDialog = new EventEmitter<BaseTableModel>();
   @Output() onOpenAnnotationDialog = new EventEmitter<MouseEvent>();
   public vsObjectActions: AbstractVSActions<any>[] = [];
   contextMenu: ActionsContextmenuComponent;
   preview: boolean;
   composer: boolean;
   href: string;
   variableValuesFunction: (objName: string) => string[] =
      (objName: string) =>  this.getVariableValues(objName);
   public vsObjects: VSObjectModel[] = [];
   vsInfo0: ViewsheetInfo;
   maxMode: boolean = false;
   mySelectedAssemblies: string[] = [];
   public visible = false;

   constructor(private viewsheetClientService: ViewsheetClientService,
               private actionFactory: AssemblyActionFactory,
               private dropdownService: FixedDropdownService,
               private contextProvider: ContextProvider,
               protected dataTipService: DataTipService,
               zone: NgZone,
               private popComponentService: PopComponentService,
               private selectionMobileService: SelectionMobileService,
               private changeDetector: ChangeDetectorRef)
   {
      super(viewsheetClientService, zone, contextProvider, dataTipService);
      this.preview = this.contextProvider.preview;
      this.composer = this.contextProvider.composer;
   }

   ngOnChanges(changes: SimpleChanges) {
      this.visible = !this.contextProvider.viewer || this.model.visible;

      if(this.vsObjects && this.vsInfo) {
         this.vsInfo0 =
            new ViewsheetInfo(this.vsObjects, this.vsInfo.linkUri, this.vsInfo.metadata,
                              this.vsInfo.runtimeId);

         if(this.model && this.model.hyperlinkModel) {
            const viewModel = HyperlinkViewModel.fromHyperlinkModel(this.model.hyperlinkModel,
               this.vsInfo.linkUri, null);
            this.href = this.viewer && !this.preview ? viewModel.url : undefined;
         }
         else if(this.model) {
            this.href = undefined;
         }
      }

      if(changes["selectedAssemblies"]) {
         const myIndex = this.vsInfo.vsObjects.indexOf(this.model);

         if(!this.selectedAssemblies || !this.selectedAssemblies.includes(myIndex)) {
            this.mySelectedAssemblies = [];
         }
      }
   }

   ngOnDestroy() {
      super.ngOnDestroy();
   }

   protected getZIndex(): number {
      if(this.dataTipService.hasDataTipShowing() &&
         this.dataTipService.dataTipName.startsWith(this.model.absoluteName + ".") ||
         this.popComponentService.hasPopUpComponentShowing() &&
         this.popComponentService.getPopComponent().startsWith(this.model.absoluteName + "."))
      {
         return DateTipHelper.getPopUpSourceZIndex();
      }

      return this.model.objectFormat.zIndex;
   }

   public processAddVSObjectCommand(command: AddVSObjectCommand): void {
      let updated = this.applyRefreshObject(command.model, command.name);

      if(!updated) {
         if(command.model.objectType === "VSGroupContainer") {
            this.vsObjects.unshift(command.model);
            this.vsObjectActions.unshift(this.actionFactory.createActions(command.model));
         }
         else {
            this.vsObjects.push(command.model);
            this.vsObjectActions.push(this.actionFactory.createActions(command.model));
         }
      }

      // see viewer-app
      this.vsObjects.forEach(obj => obj.sheetMaxMode = command.model.sheetMaxMode);

      // Build a map of existing actions before sorting to preserve action instances.
      // Recreating all actions would break subscriptions held by components (e.g. vs-chart)
      // that subscribed to onAssemblyActionEvent on the old instance.
      const actionMap = new Map<string, AbstractVSActions<any>>();
      this.vsObjects.forEach((obj, i) => {
         obj.sheetMaxMode = command.model.sheetMaxMode;
         actionMap.set(obj.absoluteName, this.vsObjectActions[i]);
      })
      this.vsObjects.sort((a, b) => a.objectFormat.zIndex - b.objectFormat.zIndex);
      this.vsObjectActions = this.vsObjects.map(model => {
         let actions = actionMap.get(model.absoluteName) ?? this.actionFactory.createActions(model);

         //ensure contextMenu contains updated actions
         if(this.contextMenu && this.contextMenu?.assemblyName === actions?.getModel()?.absoluteName) {
            this.contextMenu.actions = actions.menuActions;
         }

         return actions;
      });

      this.dataTipService.clearDataTips(command.name);
      this.dataTipService.registerDataTip(command.model.dataTip, command.name);
      this.dataTipService.registerDataTipVisible(command.model.dataTip, true);
      this.popComponentService.registerPopComponent(
         command.model.popComponent, command.name,
         command.model.objectFormat.top, command.model.objectFormat.left,
         command.model.objectFormat.width, command.model.objectFormat.height,
         command.model.absoluteName, command.model, command.model.container);
      this.popComponentService.registerPopComponentVisible(command.model.popComponent, true);

      for(let i = 0; i < this.vsObjects.length; i++) {
         if(!!this.mySelectedAssemblies && this.mySelectedAssemblies.indexOf(this.vsObjects[i].absoluteName) >= 0) {
            const myIndex = this.vsInfo.vsObjects.indexOf(this.model);
            this.onSelectedAssemblyChanged.emit([myIndex, this.vsObjectActions[i], null]);
            break;
         }
      }

      this.changeDetector.detectChanges();
   }

   public processRefreshEmbeddedVSCommand(command: RefreshEmbeddedVSCommand): void {
      const children: string[] = command.assemblies;

      // remove children no longer in the vs
      for(let i = this.vsObjects.length - 1; i >= 0; i--) {
         if(children.indexOf(this.vsObjects[i].absoluteName) < 0) {
            this.vsObjects.splice(i, 1);
            this.vsObjectActions.splice(i, 1);
         }
      }

      this.changeDetector.detectChanges();
   }

   public processRefreshVSObjectCommand(command: RefreshVSObjectCommand): void {
      this.applyRefreshObject(command.info, command.info.absoluteName);
      this.changeDetector.detectChanges();
   }

   private applyRefreshObject(vsObject: VSObjectModel, name: string): boolean {
      let updated: boolean = false;

      // this.model (an OnPush @Input) can still be the pre-refresh object here: this
      // panel's own RefreshVSObjectCommand is applied by the parent as a plain array
      // mutation (ViewerAppComponent.processRefreshVSObjectCommand) and only reaches this
      // component's @Input once Angular re-evaluates the parent's [model] binding, which
      // may not have happened yet if a descendant's command (the one being processed here)
      // arrives in the same batch. vsInfo.vsObjects is the same array instance the parent
      // mutates in place, so read this panel's current bounds from there instead of
      // trusting the (possibly stale) @Input - this avoids permanently baking a wrong
      // offset into the descendant's position (bug #76510).
      let current = this.vsInfo?.vsObjects?.find(
         obj => obj.absoluteName === this.model.absoluteName) as VSViewsheetModel;
      let bounds = current?.bounds ?? this.model.bounds;
      let offsetLeft = bounds.x;
      let offsetTop = bounds.y;

      if((vsObject as any).maxMode === true) {
         // for max mode position, use the object format position
         // include chart, table, selection, rangeSlider now.
         offsetLeft = 0;
         offsetTop = 0;
      }

      // Fix object position
      vsObject.objectFormat.left = vsObject.objectFormat.left - offsetLeft;
      vsObject.objectFormat.top = vsObject.objectFormat.top - offsetTop;

      for(let i = 0; i < this.vsObjects.length; i++) {
         if(this.vsObjects[i].absoluteName === name) {
            updated = true;
            this.vsObjects[i] = VSUtil.replaceObject(Tool.clone(this.vsObjects[i]), vsObject);
            this.vsObjectActions[i].updateModel(this.vsObjects[i]);

            //ensure contextMenu contains updated actions
            if(this.contextMenu && this.contextMenu?.assemblyName === this.vsObjectActions[i]?.getModel()?.absoluteName) {
               this.contextMenu.actions = this.vsObjectActions[i].menuActions;
            }

            if(!!this.mySelectedAssemblies && this.mySelectedAssemblies.indexOf(this.vsObjects[i].absoluteName) >= 0) {
               const myIndex = this.vsInfo.vsObjects.indexOf(this.model);
               this.onSelectedAssemblyChanged.emit([myIndex, this.vsObjectActions[i], null]);
            }

            break;
         }
      }

      return updated;
   }

   private processRemoveVSObjectCommand(command: RemoveVSObjectCommand): void {
      for(let i in this.vsObjects) {
         if(this.vsObjects[i].absoluteName === command.name) {
            this.vsObjects.splice(parseInt(i, 10), 1);
            this.vsObjectActions.splice(parseInt(i, 10), 1);
            break;
         }
      }

      this.changeDetector.detectChanges();
   }
   /**
    * Updates the z-indexes of the listed assemblies.
    * @param command the command.
    */
   private processUpdateZIndexesCommand(command: UpdateZIndexesCommand): void {
      for(let i = 0; i < command.assemblies.length; i++) {
         const idx = this.vsObjects.findIndex((obj) => obj.absoluteName === command.assemblies[i]);

         // Nothing to do if the z-index is the same. Replacing the object gives it to its
         // component as a new model, and a chart asks the server for its chart areas again
         // whenever it gets a new model, so this was a second round trip for every chart of the
         // viewsheet while it was loading.
         if(idx >= 0 && this.vsObjects[idx].objectFormat?.zIndex === command.zIndexes[i]) {
            continue;
         }

         if(idx >= 0) {
            const object = Object.assign({}, this.vsObjects[idx]);
            object.objectFormat.zIndex = command.zIndexes[i];
            this.vsObjects[idx] = object;
            this.vsObjectActions[idx] = this.actionFactory.createActions(object);

            //ensure contextMenu contains updated actions
            if(this.contextMenu && this.contextMenu?.assemblyName === this.vsObjectActions[idx]?.getModel()?.absoluteName) {
               this.contextMenu.actions = this.vsObjectActions[idx].menuActions;
            }
         }
      }

      this.changeDetector.detectChanges();
   }

   openViewsheet(): void {
      if(!this.href) {
         this.onOpenViewsheet.emit(this.model.id);
      }
   }

   // If viewsheet link icon is going to appear above the viewsheet-pane and be hidden, move it
   // down but at most so that it's top edge matches the viewsheet-pane top edge
   get iconHeight(): number {
      return (this.viewer && this._model.iconHeight >= this._model.objectFormat.top) ?
         this._model.iconHeight - this._model.objectFormat.top : this._model.iconHeight;
   }

   /**
    * Show context menus for the objects.
    *
    * @param { actions: AbstractVSActions<any>, event: MouseEvent } payload
    */
   showContextMenu(payload: {
      actions: AbstractVSActions<any>,
      event: MouseEvent }): void
   {
      const event = payload.event;
      let options: DropdownOptions = {
         position: {x: event.clientX, y: event.clientY},
         contextmenu: true
      };

      let dropdownRef = this.dropdownService.open(ActionsContextmenuComponent, options);
      this.contextMenu = dropdownRef.componentInstance;
      this.contextMenu.sourceEvent = event;
      this.contextMenu.actions = payload.actions.menuActions;
      this.contextMenu.assemblyName = payload.actions.getModel().absoluteName;
      event.preventDefault();
   }

   private getVariableValues(objName: string): string[] {
      return this.variableValues(objName)
         .concat(VSUtil.getVariableList(this.vsObjects, objName));
   }

   get showIconContainer(): boolean {
      return !this.deployed && !this.maxMode &&
         (this.model.embeddedIconVisible && this.composer ||
          ((this.viewer || this.preview) &&  this.model.embeddedOpenIconVisible)) &&
         !this.isChildDropdownExpanded();
   }

   private isChildDropdownExpanded(): boolean {
      if(!this.viewer && !this.preview) {
         return false;
      }

      // icon-container height is iconHeight + 5 (see template); relative to
      // embedded VS content top, its bottom edge is at +5
      const iconBottom = 5;
      // must match .icon-container width in vs-viewsheet.component.scss
      const iconRight = 20;

      return this.vsObjects?.some(obj => {
         if(!VSUtil.isInBottomTabContainer(obj, this.vsObjects)) {
            return false;
         }

         if(obj.objectFormat.left >= iconRight) {
            return false;
         }

         if(obj.objectType === "VSSelectionList" || obj.objectType === "VSSelectionTree") {
            const sel = obj as VSSelectionBaseModel;

            if(!sel.dropdown || sel.hidden) {
               return false;
            }

            const cellHeight = this.mobileDevice ? Math.max(40, sel.cellHeight) : sel.cellHeight;
            const expandedTop = sel.objectFormat.top - cellHeight * sel.listHeight;
            return expandedTop < iconBottom;
         }

         if(obj.objectType === "VSCalendar") {
            const cal = obj as VSCalendarModel;

            // a Date field's panel is appended under the page body, so the classic dropdown body shift
            // does not apply to it (Bug #85437)
            if(!cal.dropdownCalendar || !cal.calendarsShown || cal.dateField) {
               return false;
            }

            // match vs-calendar.component.ts topPosition for bottom tabs
            const borderExcess = Tool.getMarginSize(cal.objectFormat.border.bottom)
               + Tool.getMarginSize(cal.objectFormat.border.top);
            const expandedTop = cal.objectFormat.top - VSUtil.CALENDAR_BODY_HEIGHT - borderExcess;
            return expandedTop < iconBottom;
         }

         return false;
      }) ?? false;
   }

   selectViewsheet(payload: [number, AbstractVSActions<any>, MouseEvent]) {
      const [index, , event] = payload;

      if(event && !event.ctrlKey && !event.metaKey && !event.shiftKey) {
         this.vsInfo.clearFocusedAssemblies();

         for(let i = 0; i < this.vsObjects.length; i++) {
            if(i != index) {
               this.vsObjects[i].selectedAnnotations = [];
            }
         }
      }

      if(this.viewer || this.preview) {
         if(this.vsObjects[index].objectType != "VSViewsheet") {
            this.mySelectedAssemblies = [this.vsObjects[index].absoluteName];
            this.selectionMobileService.toggleSelectionMaxMode(this.vsObjects[index]);
         }
      }

      this.vsInfo.selectAssembly(this.model);
      this.model.selectedAnnotations = this.vsObjects[index].selectedAnnotations;

      const myIndex = this.vsInfo.vsObjects.indexOf(this.model);

      if(myIndex >= 0) {
         payload = [myIndex, payload[1], event];
         this.onSelectedAssemblyChanged.emit(payload);
      }
   }

   public removeSelectedAnnotations(): void {
      let selectedIndex = this.mySelectedAssemblies
         .map(name => this.vsObjects.findIndex(obj => obj?.absoluteName === name));
      const event = RemoveAnnotationEvent.create(this.vsObjects, selectedIndex);

      if(event) {
         this.viewsheetClientService.sendEvent(RemoveAnnotationEvent.REMOVE_ANNOTATION_URI, event);
      }
   }

   onMaxModeChanged($event: {assembly: string, maxMode: boolean}) {
      this.maxMode = $event.maxMode;

      // if the max-mode assembly is nested inside a further-embedded viewsheet below this
      // one, flag that viewsheet too so it repositions to (0, 0) instead of leaving the
      // enlarged descendant (and its mini-toolbar) offset by its own un-enlarged position.
      // Reset unconditionally (not just when entering max mode) so the flag doesn't linger
      // on the nested viewsheet after max mode closes.
      this.vsObjects.forEach(obj => {
         if(obj.objectType === "VSViewsheet") {
            (obj as any).maxMode = $event.maxMode && $event.assembly.startsWith(obj.absoluteName + ".");
         }
      });

      this.maxModeChange.emit($event);
   }

   protected clearNavSelection(): void {
      // Do nothing
   }

   protected navigate(key: NavigationKeys): void {
      if(key == NavigationKeys.SPACE) {
         this.openViewsheet();
      }
   }

   getEmbeddedVSBounds() {
      return Rectangle.fromClientRect(<any> this.model.objectFormat);
   }
}
