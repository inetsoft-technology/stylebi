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
import { Tool } from "../../../../../shared/util/tool";
import { SourceInfoType } from "../../binding/data/source-info-type";
import { AssemblyAction } from "../../common/action/assembly-action";
import { AssemblyActionGroup } from "../../common/action/assembly-action-group";
import { XSchema } from "../../common/data/xschema";
import { GraphTypes } from "../../common/graph-types";
import { DrillLevel } from "../../composer/data/vs/drill-level";
import { Axis } from "../../graph/model/axis";
import { AxisDrillField, drillLevelLabel, getAxisDrillFields } from "../../graph/model/axis-drill";
import { ChartRegion } from "../../graph/model/chart-region";
import { ChartTool } from "../../graph/model/chart-tool";
import { Legend } from "../../graph/model/legend";
import { ContextProvider } from "../context-provider.service";
import { VSChartModel } from "../model/vs-chart-model";
import { DataTipService } from "../objects/data-tip/data-tip.service";
import {
   horizontalPlotResizerFits,
   verticalPlotResizerFits
} from "../objects/chart/plot-resizer-length";
import { PopComponentService } from "../objects/data-tip/pop-component.service";
import { AbstractVSActions } from "./abstract-vs-actions";
import { ActionStateProvider } from "./action-state-provider";
import { AnnotatableActions } from "./annotatable-actions";
import { Plot } from "../../graph/model/plot";
import { MiniToolbarService } from "../objects/mini-toolbar/mini-toolbar.service";

export class ChartActions extends AbstractVSActions<VSChartModel> implements AnnotatableActions {
   constructor(model: VSChartModel,
               popService: PopComponentService,
               contextProvider: ContextProvider,
               securityEnabled: boolean = false,
               protected stateProvider: ActionStateProvider = null,
               dataTipService: DataTipService = null,
               miniToolbarService: MiniToolbarService = null)
   {
      super(model, contextProvider, securityEnabled, stateProvider,
            dataTipService, popService, miniToolbarService);
   }

   protected createMenuActions(groups: AssemblyActionGroup[]): AssemblyActionGroup[] {
      groups.push(new AssemblyActionGroup([
         {
            id: () => "chart axis-properties",
            label: () => "_#(js:Axis Properties)...",
            icon: () => "setting-icon",
            enabled: () => true,
            visible: () => this.axisSelected && !this.isPopComponent() && !this.mobileDevice &&
               this.isActionVisibleInViewer("Axis Properties") && !this.annotationsSelected &&
               !this.hideEditActions
         },
         {
            id: () => "chart legend-properties",
            label: () => "_#(js:Legend Properties)...",
            icon: () => this.model.vizModern ? "setting-icon" : "slider-icon",
            enabled: () => true,
            visible: () => this.legendSelected && !this.isPopComponent() && !this.mobileDevice &&
               this.isActionVisibleInViewer("Legend Properties") && !this.annotationsSelected &&
               !this.hideEditActions
         },
         {
            id: () => "chart properties",
            label: () => this.model.vizModern ? "_#(js:Chart Properties)..." : "_#(js:Properties)...",
            icon: () => this.model.vizModern ? "setting-icon" : "slider-icon",
            enabled: () => true,
            visible: () => this.isActionVisibleInViewer("Properties") && !this.annotationsSelected
               && !this.isPopComponent() && !this.mobileDevice && !this.hideEditActions
         },
         {
            id: () => "chart title-properties",
            label: () => "_#(js:Title Properties)...",
            icon: () => "setting-icon",
            enabled: () => true,
            visible: () => this.titleSelected && !this.isPopComponent() && !this.mobileDevice &&
               this.isActionVisibleInViewer("Title Properties") && !this.annotationsSelected &&
               !this.hideEditActions
         },
         {
            id: () => "chart show-format-pane",
            label: () => "_#(js:Format)...",
            icon: () => "format-icon",
            enabled: () => true,
            visible: () => !this.preview && !this.isPopComponent() && !this.mobileDevice &&
               this.isActionVisibleInViewer("Format") && !this.annotationsSelected &&
               !this.showFormatPaneDisabled() && !this.embed
         },
         {
            id: () => "chart hide-title",
            label: () => "_#(js:Hide Title)",
            icon: () => "eye-off-icon",
            enabled: () => true,
            visible: () => (this.titleSelected || this.model.titleSelected) && !this.isPopComponent() && !this.mobileDevice &&
               this.isActionVisibleInViewer("Hide Title") && !this.annotationsSelected
         },
         {
            id: () => "chart show-title",
            label: () => "_#(js:Show Chart Title)",
            icon: () => this.model.vizModern ? "eye-icon" : "eye-off-icon",
            enabled: () => true,
            visible: () => !this.model.titleVisible && !this.model.titleHidden && !this.isPopComponent() && !this.mobileDevice &&
               this.isActionVisibleInViewer("Show Title") && !this.annotationsSelected
         },
         {
            id: () => "chart hide-axis",
            label: () => "_#(js:Hide Axis)",
            icon: () => "eye-off-icon",
            enabled: () => true,
            visible: () => this.axisSelected && !this.isPopComponent() && !this.mobileDevice &&
               this.isActionVisibleInViewer("Hide Axis") && !this.annotationsSelected &&
               this.isNotSelectedPeriod
         },
         {
            id: () => "chart hide-legend",
            label: () => "_#(js:Hide Legend)",
            icon: () => "eye-off-icon",
            enabled: () => true,
            visible: () => this.legendSelected && !this.isPopComponent() && !this.mobileDevice &&
               this.isActionVisibleInViewer("Hide Legend") && !this.annotationsSelected
         },
         {
            id: () => "chart save-image-as",
            label: () => "_#(js:Save as Image)",
            icon: () => "save-icon",
            enabled: () => true,
            visible: () => !this.binding && !this.composer &&
               this.isActionVisibleInViewer("Save Image As") && !this.annotationsSelected
         },
         {
            id: () => "chart resize-plot",
            label: () => "_#(js:Resize Plot)",
            icon: () => "plus-icon",
            enabled: () => true,
            visible: () => !this.model.showPlotResizers && !this.isPopComponent() &&
               this.plotResizersFit && !this.annotationsSelected &&
               this.isActionVisible("Resize Plot")
         },
         {
            id: () => "chart show-titleHyperlink",
            label: () => "_#(js:Show Hyperlinks)",
            icon: () => "share-link-icon",
            enabled: () => true,
            visible: () => this.model.titleSelected && this.model.titleLinkModel &&
                              this.isActionVisibleInViewer("Show Hyperlinks") && this.mobileDevice
         },
         {
            id: () => "chart show-emptyPlotHyperlink",
            label: () => "_#(js:Show Hyperlinks)",
            icon: () => "share-link-icon",
            enabled: () => true,
            visible: () => this.model.emptyPlotLinkModel &&
               this.model.chartSelection?.regions?.length == 0 &&
               this.model.chartSelection?.chartObject?.areaName === "plot_area" &&
               !this.model.titleSelected &&
               this.isActionVisibleInViewer("Show Hyperlinks") && this.mobileDevice
         },
         {
            id: () => "chart reset-size",
            label: () => "_#(js:Reset Size)",
            icon: () => "reset-icon",
            enabled: () => true,
            visible: () => !this.isDataTip() && this.model.resized &&
               this.plotResizable && !this.isPopComponent() &&
               (!GraphTypes.isPolar(this.model.chartType) ||
                this.model.facets && this.model.facets.length > 0) &&
               this.isActionVisible("Reset Size") && !this.annotationsSelected
         },
         {
            id: () => "chart title-hyperlink",
            label: () => "_#(js:Hyperlink Title)",
            icon: () => "share-link-icon",
            enabled: () => true,
            visible: () => this.chartTitleHyperlinkVisible()
         },
         {
            id: () => "chart rich-title",
            label: () => "_#(js:Rich Title)...",
            icon: () => "text-size-icon",
            enabled: () => true,
            visible: () => this.chartRichTitleVisible()
         },
         {
            id: () => "chart footer",
            label: () => "_#(js:chartFooter.menu)",
            icon: () => "text-size-icon",
            enabled: () => true,
            visible: () => this.chartFooterVisible()
         }
      ]));
      groups.push(new AssemblyActionGroup([
         {
            id: () => "chart axis-hyperlink",
            label: () => this.axisHyperlinkLabel,
            icon: () => "share-link-icon",
            enabled: () => true,
            visible: () => this.axisHyperlinkVisible &&
               this.isActionVisibleInViewer(this.axisHyperlinkLabel) && !this.annotationsSelected
         },
         {
            id: () => "chart plot-hyperlink",
            label: () => this.plotHyperlinkLabel,
            icon: () => "share-link-icon",
            enabled: () => true,
            visible: () => this.chartHyperlinkVisible()
         },
         {
            id: () => "chart emptyPlot-hyperlink",
            label: () => "_#(js:Hyperlink Empty Plot Area)",
            icon: () => "share-link-icon",
            enabled: () => true,
            visible: () => this.chartEmptyPlotHyperlinkVisible()
         },
         {
            id: () => "chart highlight",
            label: () => this.highlightLabel,
            icon: () => this.model.vizModern ? "highlight-values-icon" : "filter-conditions-icon",
            enabled: () => true,
            visible: () => this.chartHighlightVisible()
         },
         {
            id: () => "chart clear-zoom",
            label: () => "_#(js:View All Data)",
            icon: () => "eye-plus-icon",
            enabled: () => true,
            visible: () => this.model.zoomed && this.isActionVisibleInViewer("Clear Zoom")
               && !this.isPopComponent()
         },
         {
            id: () => "chart clear-brush",
            label: () => "_#(js:Clear Brushing)",
            icon: () => "brush-no-icon",
            enabled: () => true,
            visible: () => this.model.brushed && this.isActionVisibleInViewer("Clear Brush") &&
               !this.isPopComponent()
         }
      ]));
      groups.push(new AssemblyActionGroup([
         {
            id: () => "chart conditions",
            label: () => "_#(js:Conditions)...",
            icon: () => "filter-conditions-icon",
            enabled: () => true,
            visible: () => this.composer && !this.annotationsSelected && !this.isPopComponent() &&
               (!this.model.cubeType || this.model.worksheetCube)
         },
         {
            id: () => "chart filter",
            label: () => "_#(js:Filter)",
            icon: () => this.model.vizModern ? "chart-funnel-icon" : "filter-conditions-icon",
            enabled: () => this.filterEnabled,
            visible: () => this.filterVisible && !this.isPopComponent() &&
               this.isActionVisibleInViewer("Filter") && !this.annotationsSelected
         },
         {
            id: () => "chart date-comparison",
            label: () => "_#(js:Date Comparison)...",
            icon: () => this.model.vizModern ? "calendar-double-icon" : "filter-conditions-icon",
            enabled: () => true,
            visible: () => this.dateComparisonVisible() && !this.annotationsSelected &&
               !this.isPopComponent() && this.isActionVisibleInViewer("Date Comparison")
         },
      ]));

      groups.push(new AssemblyActionGroup([
         {
            id: () => "chart group",
            label: () => "_#(js:Group Items)...",
            icon: () => "grouping-icon",
            enabled: () => true,
            visible: () => this.groupFieldsVisible && !this.isPopComponent() &&
               !this.mobileDevice &&
               this.isActionVisibleInViewer("Group Items") && !this.annotationsSelected
         },
         {
            id: () => "chart rename",
            label: () => "_#(js:Rename Group)...",
            icon: () => "edit-icon",
            enabled: () => true,
            visible: () => this.ungroupFieldsVisible && !this.isPopComponent() &&
               !this.mobileDevice &&
               this.isActionVisibleInViewer("Rename Group") && !this.annotationsSelected
         },
         {
            id: () => "chart ungroup",
            label: () => "_#(js:Ungroup Items)",
            icon: () => "ungrouping-icon",
            enabled: () => true,
            visible: () => this.ungroupFieldsVisible && !this.isPopComponent() &&
               !this.mobileDevice &&
               this.isActionVisibleInViewer("Ungroup Items") && !this.annotationsSelected
         }
      ]));
      groups.push(new AssemblyActionGroup([
         {
            id: () => "chart show-titles",
            label: () => "_#(js:Show All Titles)",
            icon: () => "eye-icon",
            enabled: () => true,
            visible: () => this.model.titleHidden && !this.isPopComponent() &&
               this.isActionVisibleInViewer("Show All Titles") && !this.annotationsSelected
         },
         {
            id: () => "chart show-axes",
            label: () => "_#(js:Show All Axes)",
            icon: () => "eye-icon",
            enabled: () => true,
            visible: () => this.model.axisHidden && !this.isPopComponent() &&
               this.isActionVisibleInViewer("Show All Axes") && !this.annotationsSelected
         },
         {
            id: () => "chart show-legends",
            label: () => "_#(js:Show Legend)",
            icon: () => "eye-icon",
            enabled: () => true,
            visible: () => this.model.legendHidden && !this.isPopComponent() &&
               this.isActionVisibleInViewer("Show Legend") && !this.annotationsSelected
         }
      ]));
      groups.push(new AssemblyActionGroup([
         {
            id: () => "chart annotate",
            label: () => this.plotPointSelected ? "_#(js:Annotate Point)" : "_#(js:Annotate Component)",
            icon: () => "edit-icon",
            enabled: () => this.securityEnabled,
            visible: () => !this.annotationsSelected && (this.viewer || this.preview) &&
               this.securityEnabled && !this.model.maxMode && !this.isPopComponent() &&
               this.model.enabled && !this.mobileDevice && this.model.chartType != GraphTypes.CHART_SCATTER_CONTOUR &&
               this.isActionVisibleInViewer(this.plotPointSelected ? "Annotate Point" : "Annotate Component") &&
               (!this.stateProvider || this.stateProvider.isActionVisible("Annotation", this.model))
         }
      ]));
      groups.push(this.createDefaultEditMenuActions());
      groups.push(this.createDefaultOrderMenuActions());
      groups.push(this.createDefaultAnnotationMenuActions());

      groups.push(new AssemblyActionGroup([
         {
            id: () => "chart MenuAction HelperText",
            label: () => "_#(js:composer.vs.action.helperText.menuAction.chart)",
            icon: () => "edit-icon",
            enabled: () => false,
            visible: () => !this.mobileDevice && this.menuActionHelperTextVisible && !this.model.vizModern,
            classes: () => "helper-text"
         }
      ]));

      // before the group below, which stays the last one
      groups.push(new AssemblyActionGroup(this.axisDrillActions(false)));

      // show-data, the max-mode pair and Edit were toolbar-only, so right-click could not reach
      // them — max-mode in particular, whose whole purpose is rescuing a chart too small to read,
      // and Edit, which is the viewer's only route into the binding editor and so has to survive a
      // title lane too short to draw a strip. Predicates are copied verbatim from
      // createToolbarActions, or shared with it where one already exists; the menu renders labels
      // only, so no icon. Appended as the last group so the positional assertions in
      // chart-actions.spec.ts do not shift.
      groups.push(new AssemblyActionGroup([
         {
            id: () => "chart show-data",
            label: () => "_#(js:Show Summary Data)",
            icon: () => null,
            enabled: () => true,
            visible: () => this.isActionVisibleInViewer("Show Data") &&
               this.isActionVisibleInViewer("Show Summary Data")
         },
         {
            id: () => "chart open-max-mode",
            label: () => "_#(js:Show Enlarged)",
            icon: () => null,
            enabled: () => true,
            visible: () => !this.model.maxMode && !this.vsWizardPreview &&
               (this.binding || this.isActionVisibleInViewer("Open Max Mode")
                && this.isActionVisibleInViewer("Maximize") && !this.isDataTip() &&
                !this.isPopComponent()) && this.isActionVisibleInViewer("Show Enlarged")
         },
         {
            id: () => "chart close-max-mode",
            label: () => this.model.vizModern ? "_#(js:Back to dashboard)" : "_#(js:Show Actual Size)",
            icon: () => null,
            enabled: () => true,
            visible: () => this.model.maxMode && !this.vsWizardPreview &&
               (this.binding || this.model.maxMode &&
                this.isActionVisibleInViewer("Close Max Mode") && !this.isDataTip() &&
                !this.isPopComponent()) && this.isActionVisibleInViewer("Show Actual Size")
         },
         {
            id: () => "chart edit",
            label: () => "_#(js:Binding)...",
            icon: () => null,
            enabled: () => true,
            visible: () => this.editVisible
         }
      ]));

      return this.model.vizModern ? this.arrangeModernMenu(super.createMenuActions(groups)) :
         super.createMenuActions(groups);
   }

   /**
    * Modern: right-click and the kebab sort what can be done by scope. What the click landed on
    * comes first, verbs first and that target's own Properties last; the whole chart's commands
    * follow, split by function with dividers; the toolbar's own setting is last. The selection
    * verbs are added with the ids of their strip twins, so whatever the strip already shows is
    * left out of the kebab. Classic menus are untouched.
    */
   private arrangeModernMenu(groups: AssemblyActionGroup[]): AssemblyActionGroup[] {
      const verbs = this.createSelectionVerbs();
      const verbGroup = new AssemblyActionGroup([
         verbs.drillDown, verbs.drillUp, verbs.brush, verbs.zoom, verbs.excludeData,
         verbs.showDetails
      ]);

      return this.scopeGroups([verbGroup, ...groups]);
   }

   protected arrangeKebab(groups: AssemblyActionGroup[]): AssemblyActionGroup[] {
      return this.model.vizModern ? this.scopeGroups(groups) : groups;
   }

   /**
    * Regroups every action by the scope it acts on: the clicked target (selection verbs, axis
    * drills, Format, hide and the target's own Properties), the whole chart (data, view, edit,
    * export, each its own divided group under one "Chart" heading), then the toolbar setting.
    * Anything not named as chart-level or toolbar-level acts on the target, so a new
    * target action lands in the right place without being listed here.
    */
   private scopeGroups(groups: AssemblyActionGroup[]): AssemblyActionGroup[] {
      const verbIds = ["chart drill-down", "chart drill-up", "chart brush", "chart zoom",
                       "chart exclude-data", "chart show-details"];
      const propertyIds = ["chart axis-properties", "chart legend-properties",
                           "chart title-properties"];
      const chartLevel: string[][] = [
         ["chart show-data", "chart date-comparison", "chart clear-zoom", "chart clear-brush"],
         ["chart open-max-mode", "chart close-max-mode", "chart resize-plot", "chart reset-size",
          "chart show-title", "chart show-titles", "chart show-axes", "chart show-legends"],
         ["chart properties", "chart edit"],
         ["chart save-image-as"]
      ];
      const settingsIds = ["vs-assembly hide-mini-toolbar"];
      const verbs: AssemblyAction[] = [];
      const axisDrills: AssemblyAction[] = [];
      const target: AssemblyAction[] = [];
      const chart: AssemblyAction[][] = chartLevel.map(() => []);
      const settings: AssemblyAction[] = [];

      groups.forEach(g => g.actions.forEach(a => {
         const id = a.id();
         const bucket = chartLevel.findIndex(ids => ids.indexOf(id) >= 0);

         if(settingsIds.indexOf(id) >= 0) {
            settings.push(a);
         }
         else if(bucket >= 0) {
            chart[bucket].push(a);
         }
         else if(verbIds.indexOf(id) >= 0) {
            verbs.push(a);
         }
         else if(id.indexOf("chart axis-drill-") === 0) {
            axisDrills.push(a);
         }
         else {
            target.push(a);
         }
      }));

      const within = (list: string[]) => (a: AssemblyAction, b: AssemblyAction) =>
         list.indexOf(a.id()) - list.indexOf(b.id());
      const isProperty = (a: AssemblyAction) => propertyIds.indexOf(a.id()) >= 0;

      verbs.sort(within(verbIds));
      // the target's other actions keep the order they came in; its own Properties go last
      target.sort((a, b) => Number(isProperty(a)) - Number(isProperty(b)) ||
                  (isProperty(a) ? within(propertyIds)(a, b) : 0));
      chart.forEach((list, i) => list.sort(within(chartLevel[i])));

      const result: AssemblyActionGroup[] = [];
      // the verbs, the axis drill pair and the rest are divided, all of the target's scope
      const targetGroup = new AssemblyActionGroup(verbs);

      // named only while a selection is active; with nothing selected the target is the chart
      Object.defineProperty(targetGroup, "heading", {
         get: () => this.selectionVerbs && this.selectionVerbs.some(a => a.visible()) ?
            "_#(js:Selection)" : null,
         configurable: true, enumerable: true
      });
      result.push(targetGroup, new AssemblyActionGroup(axisDrills), new AssemblyActionGroup(target));

      const chartGroups = chart.map(list => new AssemblyActionGroup(list))
         .filter(g => g.actions.length > 0);

      if(chartGroups.length > 0) {
         chartGroups[0].heading = "_#(js:Chart)";
      }

      result.push(...chartGroups);

      const settingsGroup = new AssemblyActionGroup(settings);
      settingsGroup.heading = "_#(js:Settings)";
      result.push(settingsGroup);

      return result.filter(g => g.actions.length > 0);
   }

   /**
    * Edit opens the binding editor and is the viewer's only route into it, so the toolbar and the
    * right-click menu both carry it and must agree on when.
    */
   private get editVisible(): boolean {
      return !this.vsWizardPreview && !this.binding && !this.embed &&
         (this.viewer && this.model.enableAdhoc && !this.mobileDevice &&
          this.isActionVisibleInViewer("Edit") && !this.isDataTip() && !this.isPopComponent()
          || this.composer && !this.annotationsSelected && !this.isPopComponent());
   }

   private chartHyperlinkVisible(): boolean {
      let plotMeasure = this.model?.chartSelection?.regions?.some(r =>
         ChartTool.getMea(this.model, r) != null && ChartTool.areaType(this.model, r) == "axis");

      if(GraphTypes.isRadar(this.model.chartType) && plotMeasure) {
         return false;
      }

      return !this.annotationsSelected && this.composer &&
         this.model.plotHighlightEnabled &&
         (this.model.mapInfo && ChartTool.isPlotSelected(this.model) ||
            ChartTool.isPlotMeasureSelected(this.model, true));
   }

   private chartTitleHyperlinkVisible(): boolean {
      return this.composer && this.model?.titleSelected;
   }

   private chartRichTitleVisible(): boolean {
      return this.composer && !this.contextProvider.vsWizard &&
         !this.vsWizardPreview &&
         !!this.model?.titleSelected && !!this.model?.vizModern;
   }

   private chartFooterVisible(): boolean {
      return this.composer && !this.contextProvider.vsWizard && !this.vsWizardPreview &&
         !this.annotationsSelected && !!this.model?.vizModern;
   }

   private chartEmptyPlotHyperlinkVisible(): boolean {
      return this.composer && this.model?.chartSelection?.regions?.length == 0
         && this.model?.chartSelection?.chartObject?.areaName === "plot_area"
         && !this.model?.titleSelected && !GraphTypes.isMekko(this.model.chartType)
         && this.model.chartType !== GraphTypes.CHART_TREEMAP
         && this.model.chartType !== GraphTypes.CHART_ICICLE;
   }

   private chartHighlightVisible(): boolean {
      const textSelected = this.model?.chartSelection?.regions &&
         this.model.chartSelection.regions.some(r => ChartTool.areaType(this.model, r) == "text");
      return !this.annotationsSelected && this.composer && ChartTool.isHighlightable(this.model);
   }

   private stableOrder: AssemblyAction[];
   private selectionOrder: AssemblyAction[];
   private selectionVerbs: AssemblyAction[];
   private toolbarGroup: AssemblyActionGroup;

   /**
    * The strip's content follows the selection, so the mini-toolbar refreshes it on every check.
    */
   get selectionDriven(): boolean {
      return !!this.model.vizModern;
   }

   get showingActions(): AssemblyActionGroup[] {
      this.orderBySelection();
      return super.showingActions;
   }

   getMoreActions(): AssemblyActionGroup[] {
      this.orderBySelection();
      return super.getMoreActions();
   }

   /**
    * Modern only. Puts the selection verbs first while any of them is visible (a data mark, axis
    * label or legend item that can be acted on is selected), the stable chart-level actions first
    * otherwise. Reordering in place keeps every action object and id, so de-duplication in the
    * kebab and the strip's positional tracking are unaffected.
    */
   private orderBySelection(): void {
      if(!this.model.vizModern || !this.toolbarGroup) {
         return;
      }

      const selected = this.selectionVerbs.some(a => a.visible());
      const order = selected ? this.selectionOrder : this.stableOrder;

      if(this.toolbarGroup.actions !== order) {
         this.toolbarGroup.actions = order;
      }
   }

   /**
    * The selection verbs, as fresh objects each call: the toolbar and the modern right-click menu
    * each need their own, since the action handler is attached to the object. Ids and predicates
    * are the same in both, so the kebab's de-duplication by id holds.
    */
   private createSelectionVerbs() {
      const drillDown = {
         id: () => "chart drill-down",
         label: () => "_#(js:Drill Down Filter)",
         tooltip: () => this.model.vizModern ?
            "_#(js:Drills down on the selected values, here and in related components)" : "",
         icon: () => this.model.vizModern ? "drill-down-filter-modern-icon" : "drill-down-filter-icon",
         suffix: () => this.model.vizModern ? "_#(js:related components)" : "",
         enabled: () => true,
         visible: () => this.drillDownVisible() && this.isActionVisibleInViewer("Drill Down Filter")
            && !this.isDataTip() && !this.isPopComponent()
      };
      const drillUp = {
         id: () => "chart drill-up",
         label: () => "_#(js:Drill Up Filter)",
         tooltip: () => this.model.vizModern ?
            "_#(js:Drills up one level on the selected values, here and in related components)" : "",
         icon: () => this.model.vizModern ? "drill-up-filter-modern-icon" : "drill-up-filter-icon",
         suffix: () => this.model.vizModern ? "_#(js:related components)" : "",
         enabled: () => true,
         visible: () => this.drillUpVisible() && this.isActionVisibleInViewer("Drill Up Filter")
            && !this.isDataTip() && !this.isPopComponent()
      };
      const brush = {
         id: () => "chart brush",
         label: () => "_#(js:Brush Chart)",
         tooltip: () => this.model.vizModern ?
            "_#(js:Highlights the selection in related charts and filters related tables)" : "",
         icon: () => "brush-icon",
         suffix: () => this.model.vizModern ? "_#(js:related components)" : "",
         enabled: () => true,
         visible: () => this.brushable && this.isActionVisibleInViewer("Brush") &&
            !this.isDataTip() && !this.isPopComponent() && this.isNotSelectedPeriod
      };
      const zoom = {
         id: () => "chart zoom",
         label: () => this.model.vizModern ? "_#(js:Zoom to Selection)" : "_#(js:Zoom Chart)",
         tooltip: () => this.model.vizModern ?
            "_#(js:Zooms this chart to the selected values)" : "",
         icon: () => this.model.vizModern ? "zoom-selection-icon" : "zoom-in-icon",
         suffix: () => this.model.vizModern ? "_#(js:this chart)" : "",
         enabled: () => true,
         visible: () => this.brushable && this.isActionVisibleInViewer("Zoom Chart") &&
            !this.isDataTip() && !this.isPopComponent() && this.isNotSelectedPeriod
      };
      const excludeData = {
         id: () => "chart exclude-data",
         label: () => "_#(js:Exclude Data)",
         tooltip: () => this.model.vizModern ?
            "_#(js:Removes the selected values from this chart)" : "",
         icon: () => "eye-off-icon",
         suffix: () => this.model.vizModern ? "_#(js:this chart)" : "",
         enabled: () => true,
         visible: () => this.brushable && this.isActionVisibleInViewer("Exclude Data") &&
            !this.isDataTip() && !this.isPopComponent() && this.isNotSelectedPeriod
      };
      const showDetails = {
         id: () => "chart show-details",
         label: () => "_#(js:Show Details)",
         icon: () => "show-detail-icon",
         enabled: () => true,
         visible: () => this.dataAreaSelected && !this.model.changedByScript &&
            this.isActionVisibleInViewer("Show Details") && this.isNotSelectedPeriod
      };
      return { drillDown, drillUp, brush, zoom, excludeData, showDetails };
   }

   protected createToolbarActions(groups: AssemblyActionGroup[]): AssemblyActionGroup[] {
      const { drillDown, drillUp, brush, zoom, excludeData, showDetails } =
         this.createSelectionVerbs();
      const clearBrush = {
         id: () => "chart clear-brush",
         label: () => "_#(js:Clear Brush)",
         icon: () => "brush-no-icon",
         enabled: () => true,
         visible: () => !this.model.vizModern &&
            this.model.brushed && this.isActionVisibleInViewer("Clear Brush")
            && !this.isDataTip() && !this.isPopComponent()
      };
      const clearZoom = {
         id: () => "chart clear-zoom",
         label: () => "_#(js:Clear Zoom)",
         icon: () => "zoom-no-icon",
         enabled: () => true,
         visible: () => !this.model.vizModern &&
            this.model.zoomed && this.isActionVisibleInViewer("Clear Zoom") &&
            !this.isDataTip() && !this.isPopComponent()
      };
      const showData = {
         id: () => "chart show-data",
         label: () => "_#(js:Show Summary Data)",
         icon: () => "show-summary-icon",
         enabled: () => true,
         visible: () => this.isActionVisibleInViewer("Show Data") &&
            this.isActionVisibleInViewer("Show Summary Data")
      };
      const openMaxMode = {
         id: () => "chart open-max-mode",
         label: () => "_#(js:Show Enlarged)",
         icon: () => "expand-icon",
         enabled: () => true,
         visible: () => !this.model.maxMode && !this.vsWizardPreview &&
            (this.binding || this.isActionVisibleInViewer("Open Max Mode")
             && this.isActionVisibleInViewer("Maximize") && !this.isDataTip() &&
             !this.isPopComponent()) && this.isActionVisibleInViewer("Show Enlarged")
      };
      const closeMaxMode = {
         id: () => "chart close-max-mode",
         label: () => this.model.vizModern ? "_#(js:Back to dashboard)" : "_#(js:Show Actual Size)",
         icon: () => "contract-icon",
         enabled: () => true,
         // the viewer toolbar's Back to dashboard is the way back on a modern strip (#84760)
         visible: () => this.model.maxMode && !this.vsWizardPreview && !this.exitInToolbar &&
            (this.binding || this.model.maxMode &&
             this.isActionVisibleInViewer("Close Max Mode") && !this.isDataTip() &&
             !this.isPopComponent()) && this.isActionVisibleInViewer("Show Actual Size")
      };
      const propertiesToolbar = {
         // Same id as the menu entry, so the flattened kebab lists Properties once.
         id: () => "chart properties",
         label: () => this.model.vizModern ? "_#(js:Chart Properties)..." : "_#(js:Properties)...",
         icon: () => "setting-icon",
         enabled: () => true,
         // Predicate copied verbatim from the menu entry (chart properties). Do not paraphrase:
         // !annotationsSelected is what keeps Properties out of the strip while an annotation is
         // selected. Gated — this is a new button in the strip. Excluded from the two hosts that
         // give the action nowhere to dispatch: the binding pane routes no chart toolbar actions,
         // and the object wizard's preview leaves its onAssemblyActionEvent output unsubscribed.
         visible: () => this.model.vizModern && !this.binding && !this.vsWizardPreview &&
            this.isActionVisibleInViewer("Properties") && !this.annotationsSelected
            && !this.isPopComponent() && !this.mobileDevice
      };
      const manualRefresh = {
         id: () => "chart manual-refresh",
         label: () => "_#(js:Enable Auto Refresh)",
         icon: () => "shape-filled-circle-icon auto-refresh-false",
         enabled: () => true,
         visible: () => this.binding && this.manualVisible &&
            this.isActionVisibleInViewer("Enable Auto Refresh") && !this.isDataTip()
      };
      const autoRefresh = {
         id: () => "chart auto-refresh",
         label: () => "_#(js:Enable Manual Refresh)",
         icon: () => "shape-filled-circle-icon auto-refresh-true",
         enabled: () => true,
         visible: () => this.binding && this.autoVisible &&
            this.isActionVisibleInViewer("Enable Manual Refresh")
      };
      const refresh = {
         id: () => "chart refresh",
         label: () => "_#(js:Refresh)",
         icon: () => "refresh-icon",
         enabled: () => true,
         visible: () => this.binding && this.manualVisible &&
            this.isActionVisibleInViewer("Refresh") && !this.isDataTip() &&
            !this.isPopComponent()
      };
      const multiSelect = {
         id: () => "chart multi-select",
         label: () => this.model.multiSelect ? "_#(js:Change to Single-select)"
            : "_#(js:Change to Multi-select)",
         icon: () => this.model.multiSelect ? "select-multi-icon" : "select-single-icon",
         enabled: () => true,
         visible: () => this.mobileDevice &&
            this.isActionVisibleInViewer("Change to Single-select") &&
            this.isActionVisibleInViewer("Change to Multi-select")
      };
      const edit = {
         id: () => "chart edit",
         label: () => "_#(js:Binding)...",
         icon: () => "edit-icon",
         enabled: () => true,
         visible: () => this.editVisible
      };

      // Source order is arbitrary today: it is emission order in one array literal and nothing reads
      // position. Under the gate it becomes load-bearing, because the cap of three shows the first
      // three *visible* actions — so the stable, chart-level actions have to come first or the strip
      // reshuffles under the pointer on every selection.
      // Composer's primary action is Edit — it opens the binding editor — so it leads the pair
      // there. Legacy put Edit on the strip and never rendered Properties at all (its predicate
      // requires the mark), so the gate had demoted the composer's main action without meaning to.
      // In the viewer the pair reverses: Edit is adhoc-only, Properties is the general one. Moving
      // edit up from last changes nothing in the viewer, where Properties always takes the third
      // slot under the gate and edit overflows either way.
      const primary = this.composer ? [edit, propertiesToolbar] : [propertiesToolbar, edit];
      const stableFirst = [
         showData, openMaxMode, closeMaxMode, ...primary,
         drillDown, drillUp, brush, clearBrush, zoom, clearZoom, excludeData,
         showDetails, manualRefresh, autoRefresh, refresh, multiSelect
      ];
      const legacyOrder = [
         drillDown, drillUp, brush, clearBrush, zoom, clearZoom, excludeData,
         showData, showDetails, openMaxMode, closeMaxMode, manualRefresh, autoRefresh,
         refresh, multiSelect, edit, propertiesToolbar
      ];

      // Modern: with a selectable mark selected, the selection verbs lead (classic order, drill
      // first) and the chart-level actions follow into the kebab. selectionOrder is swapped in by
      // orderBySelection() each time the strip is asked for.
      const selectionVerbs = [drillDown, drillUp, brush, zoom, excludeData, showDetails];
      this.stableOrder = stableFirst;
      this.selectionOrder = [
         ...selectionVerbs, ...stableFirst.filter(a => selectionVerbs.indexOf(a) < 0)
      ];
      this.selectionVerbs = [drillDown, drillUp, brush, zoom, excludeData];
      this.toolbarGroup = new AssemblyActionGroup(
         this.model.vizModern ? stableFirst : legacyOrder);

      groups.push(this.toolbarGroup);

      // its own group, so the toolbar draws the pair apart from the other buttons
      groups.push(new AssemblyActionGroup(this.axisDrillActions(true)));

      return super.createToolbarActions(groups, true);
   }

   /**
    * How many drillable axis fields have an action. The lists are built once, so each field has a
    * fixed slot that reads the model when it is asked; a chart with more has the rest drilled by
    * the axis buttons.
    */
   static readonly AXIS_DRILL_SLOTS = 4;

   private axisDrillFields(): AxisDrillField[] {
      return getAxisDrillFields(this.model.axes);
   }

   /**
    * Where the axis drill buttons are not shown, the actions are not either. They are modern-only:
    * a classic chart keeps the main action lists (its axis drill stays on the axis hover buttons).
    */
   private axisDrillAllowed(): boolean {
      return this.model.vizModern && !this.vsWizardPreview && !this.contextProvider.vsWizard &&
         !this.model.dateComparisonDefined && !this.isDataTip() && !this.isPopComponent();
   }

   /**
    * Drill up and drill down of the axis fields, not to be confused with the drill filter actions,
    * which drill the selection. A single field is in the toolbar and in the menu; several are in the
    * menu only, each named after its field.
    *
    * @param toolbar true for the toolbar actions: those of a single field only.
    */
   private axisDrillActions(toolbar: boolean): AssemblyAction[] {
      const actions: AssemblyAction[] = [];

      for(let slot = 0; slot < ChartActions.AXIS_DRILL_SLOTS; slot++) {
         if(toolbar && slot > 0) {
            break;
         }

         for(const up of [true, false]) {
            const sign = up ? "-" : "+";

            actions.push({
               id: () => "chart axis-drill-" + (up ? "up" : "down") + ":" + slot,
               label: () => this.axisDrillLabel(slot, up),
               // the menu renders labels only
               icon: () => !toolbar ? null : up ? "minus-box-outline-icon" : "plus-box-outline-icon",
               enabled: () => true,
               visible: () => {
                  const fields = this.axisDrillFields();
                  return !!fields[slot] && fields[slot].op.includes(sign) &&
                     (!toolbar || fields.length === 1) && this.axisDrillAllowed();
               }
            });
         }
      }

      return actions;
   }

   private axisDrillLabel(slot: number, up: boolean): string {
      const fields = this.axisDrillFields();
      const field = fields[slot];
      const level = field ? drillLevelLabel(up ? field.up : field.down) : "";
      const text = level
         ? (up ? "_#(js:Drill Up to)" : "_#(js:Drill Down to)") + " " + level
         : (up ? "_#(js:Drill Up Axis)" : "_#(js:Drill Down Axis)");

      return field && fields.length > 1 ? field.label + ": " + text : text;
   }

   protected drillDownVisible(): boolean {
      if(this.vsWizardPreview || this.binding || this.model.changedByScript ||
         this.model.dateComparisonDefined)
      {
         return false;
      }

      for(let level of this.getDrillLevels()) {
         if(level != DrillLevel.None) {
            return true;
         }
      }

      return false;
   }

   protected drillUpVisible(): boolean {
      if(this.vsWizardPreview || this.binding || this.model.changedByScript ||
         this.model.dateComparisonDefined)
      {
         return false;
      }

      // if drill down is not allowed (e.g. column is dynamic), it means drill-down happend
      // from other assembly and drilling is not supported on this chart.
      if(this.hasDrillFilter() && this.drillDownVisible()) {
         return true;
      }

      for(let level of this.getDrillLevels()) {
         if(level == DrillLevel.Leaf || level == DrillLevel.Middle) {
            return true;
         }
      }

      return false;
   }

   private hasDrillFilter(): boolean {
      if(!this.model.chartSelection || Tool.isEmpty(this.model.chartSelection.regions)) {
         return false;
      }

      let chartSelection = this.model.chartSelection;
      let areaName = chartSelection.chartObject ? chartSelection.chartObject.areaName : null;
      let selectObject = chartSelection.chartObject;

      if(areaName == "plot_area" && this.drillFilterPlotSupport()) {
         return (<Plot> selectObject).drillFilter;
      }
      else if(areaName === "bottom_x_axis" ||
              areaName === "top_x_axis" ||
              areaName === "left_y_axis" ||
              areaName === "right_y_axis")
      {
         return (<Axis> selectObject).drillFilter;
      }
      else if(areaName === "legend_content") {
         return (<Legend> selectObject).drillFilter;
      }

      return false;
   }

   private getDrillLevels(): DrillLevel[] {
      if(!this.model || this.model.sourceType == SourceInfoType.VS_ASSEMBLY
         || !this.model.chartSelection
         || Tool.isEmpty(this.model.chartSelection.regions))
      {
         return [];
      }

      let selectObject = this.model.chartSelection.chartObject;
      let areaName = selectObject ? selectObject.areaName : null;

      if(!this.drillFilterPlotSupport()) {
         return [];
      }

      if(ChartTool.isPlotAreaSelected(this.model)) {
         return this.model.plot.drillLevels;
      }
      else if(areaName === "bottom_x_axis" ||
              areaName === "top_x_axis" ||
              areaName === "left_y_axis" ||
              areaName === "right_y_axis")
      {
         if(this.model.axes?.length == 0) {
            return [];
         }

         let columnName = ChartTool.getSelectedAxisColumnName(this.model);
         let axis: Axis = (<Axis> selectObject);
         let index: number = axis.axisFields.indexOf(columnName);

         return index != -1 ? [axis.drillLevels[index]] : [];
      }
      else if(areaName === "legend_content") {
         return (selectObject as Legend).drillLevels;
      }

      return [];
   }

   private drillFilterPlotSupport(): boolean {
      return !GraphTypes.isHistogram(this.model);
   }

   protected createClickAction(): AssemblyAction {
      if(!this.viewer && !this.preview) {
         return null;
      }

      return {
         id: () => "chart show-hyperlink",
         label: () => "_#(js:Show Hyperlinks)",
         icon: () => "share-link-icon",
         enabled: () => true,
         visible: () => !!this.model.hyperlinks && (this.viewer || this.preview) &&
            this.isActionVisibleInViewer("Show Hyperlinks")
      };
   }

   protected getEditScriptActionId(): string {
      return "chart edit-script";
   }

   protected get groupFieldsVisible(): boolean {
      if(this.model.cubeType != null) {
         return false;
      }

      // a relation chart node color/size field is not a grouping column of the chart
      // query, so its legend items can't be grouped (78481)
      if((<Legend> this.model.chartSelection?.chartObject)?.nodeAesthetic) {
         return false;
      }

      return !!this.model.chartSelection && !!this.model.chartSelection.regions
         && this.model.chartSelection.regions.length > 1
         && ChartTool.dimIdx(this.model, this.model.chartSelection.regions[0]) > -1
         && ChartTool.dataType(this.model, this.model.chartSelection.regions[0]) != XSchema.DATE
         && ChartTool.dataType(this.model, this.model.chartSelection.regions[0]) != XSchema.TIME
         && ChartTool.dataType(this.model, this.model.chartSelection.regions[0]) != XSchema.TIME_INSTANT
         && ChartTool.dataType(this.model, this.model.chartSelection.regions[0]) != XSchema.BOOLEAN
         && !this.model.chartSelection.regions[0].isAggr;
   }

   protected get ungroupFieldsVisible(): boolean {
      if(this.model.chartSelection && this.model.chartSelection.regions) {
         let group: ChartRegion = this.model.chartSelection.regions.find((column) => {
            return column.grouped;
         });

         return !!group;
      }

      return false;
   }

   private get selectedAxisRegions(): ChartRegion[] {
      return ChartTool.getSelectedAxisRegions(this.model);
   }

   protected get legendSelected(): boolean {
      return ChartTool.legendSelected(this.model);
   }

   private get legendContentSelected(): boolean {
      return ChartTool.getSelectedRegions(this.model.chartSelection, "legend_content").length > 0;
   }

   protected get axisSelected(): boolean {
      return ChartTool.axisSelected(this.model);
   }

   protected get titleSelected(): boolean {
      return ChartTool.titleSelected(this.model);
   }

   private get plotSelected(): boolean {
      return ChartTool.plotSelected(this.model);
   }

   private get plotAreaSelected(): boolean {
      return ChartTool.isPlotAreaSelected(this.model);
   }

   private get plotPointSelected(): boolean {
      return ChartTool.isPlotPointSelected(this.model);
   }

   private get axisHyperlinkLabel(): string {
      let label: string = "_#(js:Hyperlink)";
      const regions = this.selectedAxisRegions;

      if(regions && regions.length > 0) {
         label += "-" + ChartTool.getDim(this.model, regions[0]) + "...";
      }

      return label;
   }

   private get axisHyperlinkVisible(): boolean {
      if(!this.composer) {
         return false;
      }

      if(!this.axisSelected) {
         return false;
      }

      if(ChartTool.isScatterPlotAxisSelected(this.model)) {
         return false;
      }

      const regions = this.selectedAxisRegions;

      // top x axis of mekko chart
      if(ChartTool.isGanttMeasureSelected(this.model) || GraphTypes.isMekko(this.model.chartType) &&
         this.model.chartSelection.chartObject.areaName == "top_x_axis")
      {
         return false;
      }

      if(regions && regions.length > 0) {
         return !!ChartTool.getDim(this.model, regions[0]);
      }

      return false;
   }

   private get plotHyperlinkLabel(): string {
      let label: string = "_#(js:Hyperlink)";

      if(this.model.mapInfo) {
         return label + "...";
      }

      const regions = ChartTool.getSelectedRegions(
         this.model.chartSelection, "plot_area");

      if(regions && regions.length > 0) {
         let measure = ChartTool.getMea(this.model, regions[0]);

         if(!measure) {
            measure = ChartTool.getDim(this.model, regions[0]);
         }

         label = this.getLabel(label, measure);
      }
      // @by changhongyang 2017-10-16, some charts have no selectable regions in plot_area.
      // Or no region is selected when right clicking the chart plot_area
      // Therefore, get the measure name from the plot_area region if available
      // Otherwise, get the measure name from the main y-axis
      else {
         label = this.getLabel(label, ChartTool.getFirstAvailableMeasure(this.model));
      }

      return label;
   }

   private get highlightLabel(): string {
      let label: string = "_#(js:Highlight)";

      if(this.model.mapInfo && !ChartTool.isAxisHighlightVisible(this.model)) {
         return label + "...";
      }

      const regions = ChartTool.getSelectedRegions(this.model.chartSelection, "plot_area");

      if(regions && regions.length > 0) {
         let measure = ChartTool.getMea(this.model, regions[0]);

         if(!measure) {
            measure = ChartTool.getDim(this.model, regions[0]);
         }

         label = this.getLabel(label, measure);
      }
      else if(this.model.chartSelection.chartObject.areaName === "plot_area") {
         for(let region of this.model.chartSelection.chartObject.regions) {
            if(ChartTool.hasMeasure(this.model, region)) {
               label = this.getLabel(label, ChartTool.getMea(this.model, region));
               break;
            }
         }
      }
      else if(ChartTool.isAxisHighlightVisible(this.model)) {
         label = this.getLabel(label, ChartTool.getSelectedAxisField(this.model));
      }

      return label;
   }

   private getLabel(prefix: string, measure: string): string {
      // strip off waterfall all-header prefix
      if(measure && measure.startsWith("__text__")) {
         measure = measure.substring(8);
      }

      if(!measure) {
         return prefix + "...";
      }

      return prefix + "-" + measure + "...";
   }

   private get filterEnabled(): boolean {
      if(this.composer) {
         if(!this.model.chartSelection || !this.model.chartSelection.regions ||
            this.model.chartSelection.regions.length < 1 ||
            (ChartTool.dimIdx(this.model, this.model.chartSelection.regions[0]) == -1 &&
             ChartTool.meaIdx(this.model, this.model.chartSelection.regions[0]) == -1))
         {
            return false;
         }
      }
      return true;
   }

   private get filterVisible(): boolean {
      if(this.binding || !this.model.chartSelection ||
         !this.model.chartSelection.regions ||
         (!this.composer || this.model.scatterMatrix) && !this.model.adhocFilterEnabled ||
         ChartTool.isRegionAreaTypePresent(this.model, this.model.chartSelection, "text") &&
         !GraphTypes.isRelation(this.model.chartType) ||
         this.model.sourceType === SourceInfoType.VS_ASSEMBLY)
      {
         return false;
      }

      if(this.model.dateComparisonEnabled && this.model.appliedDateComparison &&
         this.model.customPeriod && (this.selectedCustomDcRangeRef || this.selectedCustomDcMergeRef))
      {
         return false;
      }

      if((!this.model.plotHighlightEnabled || GraphTypes.isBoxplot(this.model.chartType)) &&
         ChartTool.isRegionAreaTypePresent(this.model, this.model.chartSelection, "vo"))
      {
         return false;
      }

      if(this.model.cubeType != null && !this.model.worksheetCube &&
         this.plotAreaSelected && ChartTool.isPlotMeasureSelected(this.model, true) &&
         !GraphTypes.isTreemap(this.model.chartType) &&
         !GraphTypes.isRelation(this.model.chartType))
      {
         return false;
      }

      if(this.model.cubeType != null && this.model.chartType == GraphTypes.CHART_MEKKO &&
         this.model.chartSelection.regions[0].isAggr)
      {
         return false;
      }

      return (this.axisSelected || this.legendContentSelected)
         && ChartTool.dimIdx(this.model, this.model.chartSelection.regions[0]) > -1
         && !ChartTool.hasMeasure(this.model, this.model.chartSelection.regions[0])
         && !this.titleSelected
         || this.plotAreaSelected && ChartTool.isPlotMeasureSelected(this.model, true)
         || ChartTool.isRegionAreaTypePresent(this.model, this.model.chartSelection, "vo")
            && !this.model.maxMode
            && this.model.plotHighlightEnabled
         && ChartTool.meaIdx(this.model, this.model.chartSelection.regions[0]) > -1
            && this.isAxisDefined();
   }

   private isAxisDefined(): boolean {
      const colName: string = ChartTool.getMea(this.model, this.model.chartSelection.regions[0]);
      return this.model.axes.map(a => a.axisFields)
         .some(axisFields => axisFields.some(af => af == colName));
   }

   private get selectedCustomDcRangeRef(): boolean {
      return this.model?.chartSelection?.chartObject?.containsCustomDcRangeRef;
   }

   private get selectedCustomDcMergeRef(): boolean {
      return this.model?.chartSelection?.chartObject?.containsCustomDcMergeRef;
   }

   protected get brushable(): boolean {
      return ChartTool.isBrushable(this.model) && this.isMekkoSupported();
   }

   protected get autoVisible(): boolean {
      return !this.model.notAuto;
   }

   protected get manualVisible(): boolean {
      return this.model.notAuto;
   }

   protected get dataAreaSelected(): boolean {
      if(!this.isMekkoSupported()) {
         return false;
      }

      const regions = ChartTool.getSelectedRegions(this.model.chartSelection);

      if(regions.length == 0) {
         return false;
      }

      if(this.model.cubeType == null &&
         (this.model.chartSelection.chartObject.areaName == "legend_content" ||
         this.model.chartSelection.chartObject.areaName.indexOf("_axis") >= 0))
      {
         return regions.some(r => ChartTool.dimIdx(this.model, r) >= 0);
      }

      if(this.model.chartSelection.chartObject.areaName != "plot_area") {
         return false;
      }

      // ignore axis label in plot (radar labels)
      return regions.some(r => r.rowIdx >= 0 &&
         (ChartTool.areaType(this.model, r) != "axis"
            || this.model.plotHighlightEnabled));
   }

   protected get plotResizable(): boolean {
      return this.model.verticallyResizable || this.model.horizontallyResizable;
   }

   // narrower than plotResizable: a plot can be resizable and still be too small to carry a
   // slider, in which case Resize Plot would draw nothing. Reset Size deliberately keeps the
   // wider test, since an already-resized plot must stay resettable at any size.
   protected get plotResizersFit(): boolean {
      return horizontalPlotResizerFits(this.model) || verticalPlotResizerFits(this.model);
   }

   private isMekkoSupported(): boolean {
      return !GraphTypes.isMekko(this.model.chartType) || !!!this.model.chartSelection
            || !!!this.model.chartSelection.chartObject
         ?  true
         : this.model.chartSelection.chartObject.areaName != "top_x_axis";
   }

   protected get isNotSelectedPeriod(): boolean {
      if(!this.model) {
         return false;
      }

      let regions = ChartTool.getSelectedAxisRegions(this.model);

      if(!regions || regions.length == 0) {
         return true;
      }

      return regions.every((region) => !region.period);
   }

   private dateComparisonVisible(): boolean {
      return !this.mobileDevice && this.model && this.model.dateComparisonEnabled;
   }

   private showFormatPaneDisabled(): boolean {
      return this.model.chartSelection && this.model.chartSelection.chartObject &&
         this.model.chartSelection.regions.length > 0 && ChartTool.isNonEditableVOSelected(this.model);
   }
}
