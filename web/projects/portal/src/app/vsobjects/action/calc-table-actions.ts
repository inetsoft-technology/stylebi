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
import { ContextProvider } from "../context-provider.service";
import { VSCalcTableModel } from "../model/vs-calctable-model";
import { ActionStateProvider } from "./action-state-provider";
import { AssemblyActionGroup } from "../../common/action/assembly-action-group";
import { BaseTableActions } from "./base-table-actions";
import { DataTipService } from "../objects/data-tip/data-tip.service";
import { PopComponentService } from "../objects/data-tip/pop-component.service";
import { SourceInfoType } from "../../binding/data/source-info-type";
import { CellBindingInfo } from "../../binding/data/table/cell-binding-info";
import { MiniToolbarService } from "../objects/mini-toolbar/mini-toolbar.service";

export class CalcTableActions extends BaseTableActions<VSCalcTableModel> {
   public inBindingPane = false;

   constructor(model: VSCalcTableModel, contextProvider: ContextProvider,
               securityEnabled: boolean = false,
               protected stateProvider: ActionStateProvider = null,
               dataTipService: DataTipService = null,
               popService: PopComponentService = null,
               miniToolbarService: MiniToolbarService = null)
   {
      super(model, contextProvider, securityEnabled, stateProvider,
            dataTipService, popService, miniToolbarService);
   }

   protected createMenuActions(groups: AssemblyActionGroup[]): AssemblyActionGroup[] {
      groups.push(new AssemblyActionGroup([
         {
            id: () => "calc-table properties",
            label: () => "_#(js:Properties)...",
            icon: () => "setting-icon",
            enabled: () => true,
            visible: () => (this.composer || this.composerBinding) && !this.annotationsSelected
         },
         {
            id: () => "calc-table show-format-pane",
            label: () => "_#(js:Format)...",
            icon: () => "format-icon",
            enabled: () => true,
            visible: () => (this.composer || this.composerBinding) && !this.annotationsSelected
         },
         {
            id: () => "calc-table conditions",
            label: () => "_#(js:Conditions)...",
            icon: () => "filter-conditions-icon",
            enabled: () => true,
            visible: () => (this.composer || (this.viewer || this.preview) &&
                            this.model.enableAdvancedFeatures &&
                            this.isActionVisibleInViewer("Condition")) &&
               !this.model.selectedHeaders && !this.model.selectedData &&
               !this.annotationsSelected && (!this.model.cubeType || this.model.worksheetCube)
         },
         {
            id: () => "calc-table reset-table-layout",
            label: () => "_#(js:Reset Table Layout)",
            icon: () => "undo-icon",
            enabled: () => true,
            visible: () => this.resetTableLayoutVisible && !this.annotationsSelected
         },
         {
            id: () => "calc-table annotate",
            label: () => this.oneCellSelected ? "_#(js:Annotate Cell)" : "_#(js:Annotate Component)",
            icon: () => "edit-icon",
            enabled: () => this.securityEnabled,
            visible: () => !this.annotationsSelected && (this.viewer || this.preview) &&
               !this.model.maxMode &&
               this.securityEnabled && this.model.enabled && !this.mobileDevice &&
               this.isActionVisibleInViewer(this.oneCellSelected ? "Annotate Cell" : "Annotate Component") &&
               (!this.stateProvider || this.stateProvider.isActionVisible("Annotation", this.model))
         },
         {
            id: () => "calc-table filter",
            label: () => "_#(js:Filter)",
            icon: () => "filter-conditions-icon",
            enabled: () => true,
            visible: () => !this.annotationsSelected &&
               !this.binding && !this.model.titleSelected && this.oneCellSelected &&
               (!(this.viewer || this.preview) || this.model.adhocFilterEnabled) &&
               this.model.sourceType !== SourceInfoType.VS_ASSEMBLY &&
               this.selectedCellBindingType === 2 // not text nor formula
         }
      ]));
      groups.push(new AssemblyActionGroup([
         {
            id: () => "calc-table sorting",
            label: () => "_#(js:Sorting)...",
            icon: () => "sort-icon",
            enabled: () => true,
            visible: () => !this.annotationsSelected &&
               this.composer && !this.model.selectedHeaders && !this.model.selectedData
         }
      ]));
      groups.push(new AssemblyActionGroup([
         this.richTitleAction("calc-table"),
         {
            id: () => "calc-table hyperlink",
            label: () => "_#(js:Hyperlink)...",
            icon: () => "share-link-icon",
            enabled: () => true,
            visible: () => !this.annotationsSelected &&
               this.composer && !this.model.titleSelected && this.oneCellSelected
         },
         {
            id: () => "calc-table highlight",
            label: () => "_#(js:Highlight)...",
            icon: () => "filter-conditions-icon",
            enabled: () => true,
            visible: () => !this.annotationsSelected &&
               (this.composer || (this.viewer || this.preview) &&
                  this.model.enableAdvancedFeatures && this.isActionVisibleInViewer("Highlight")) &&
               !this.model.titleSelected && this.oneCellSelected
         },
         {
            id: () => "table cell size",
            label: () => "_#(js:Set Cell Size)",
            icon: () => "place-holder-icon icon-edit",
            enabled: () => true,
            visible: () => this.oneCellSelected && !this.inBindingPane && this.isActionVisibleInViewer("Set Cell Size")
         },
      ]));
      groups.push(new AssemblyActionGroup([
         {
            id: () => "calc-table merge-cells",
            label: () => "_#(js:Merge Cells)",
            icon: () => "add-icon",
            enabled: () => this.isStateEnabled("calc-table merge-cells", false),
            visible: () => this.binding && !this.annotationsSelected
         },
         {
            id: () => "calc-table split-cells",
            label: () => "_#(js:Split Cells)",
            icon: () => "add-icon",
            enabled: () => this.isStateEnabled("calc-table split-cells", false),
            visible: () => this.binding && !this.annotationsSelected
         },
         {
            id: () => "calc-table insert-rows-columns",
            label: () => "_#(js:Insert Rows/Columns)",
            icon: () => "add-icon",
            enabled: () => this.cellSelected,
            visible: () => this.binding && !this.annotationsSelected
         }
      ]));
      groups.push(new AssemblyActionGroup([
         {
            id: () => "calc-table insert-row",
            label: () => "_#(js:Insert Row)",
            icon: () => "add-icon",
            enabled: () => this.cellSelected,
            visible: () => this.binding && !this.annotationsSelected && !this.mobileDevice
         },
         {
            id: () => "calc-table append-row",
            label: () => "_#(js:Append Row)",
            icon: () => "add-icon",
            enabled: () => this.cellSelected,
            visible: () => this.binding && !this.annotationsSelected && !this.mobileDevice
         },
         {
            id: () => "calc-table delete-row",
            label: () => "_#(js:Delete Row)",
            icon: () => "add-icon",
            enabled: () => this.isStateEnabled("calc-table delete-row", false) &&
               this.cellSelected,
            visible: () => this.binding && !this.annotationsSelected && !this.mobileDevice
         }
      ]));
      groups.push(new AssemblyActionGroup([
         {
            id: () => "calc-table insert-column",
            label: () => "_#(js:Insert Column)",
            icon: () => "add-icon",
            enabled: () => this.cellSelected,
            visible: () => this.binding && !this.annotationsSelected
         },
         {
            id: () => "calc-table append-column",
            label: () => "_#(js:Append Column)",
            icon: () => "add-icon",
            enabled: () => this.cellSelected,
            visible: () => this.binding && !this.annotationsSelected
         },
         {
            id: () => "calc-table delete-column",
            label: () => "_#(js:Delete Column)",
            icon: () => "add-icon",
            enabled: () => this.isStateEnabled("calc-table delete-column", false) &&
               this.cellSelected,
            visible: () => this.binding && !this.annotationsSelected
         }
      ]));
      groups.push(new AssemblyActionGroup([
         {
            id: () => "calc-table copy-cell",
            label: () => "_#(js:Copy)",
            icon: () => "add-icon",
            enabled: () => this.cellSelected,
            visible: () => this.binding && !this.annotationsSelected
         },
         {
            id: () => "calc-table cut-cell",
            label: () => "_#(js:Cut)",
            icon: () => "add-icon",
            enabled: () => this.cellSelected,
            visible: () => this.binding && !this.annotationsSelected
         },
         {
            id: () => "calc-table paste-cell",
            label: () => "_#(js:Paste)",
            icon: () => "add-icon",
            enabled: () => this.cellSelected,
            visible: () => this.binding && !this.annotationsSelected
         },
         {
            id: () => "calc-table remove-cell",
            label: () => "_#(js:Remove)",
            icon: () => "add-icon",
            enabled: () => this.cellSelected,
            visible: () => this.binding && !this.annotationsSelected
         }
      ]));
      groups.push(this.createDefaultEditMenuActions(
         // copy enabled, visible
         () => true,
         () => !this.annotationsSelected && this.composer && !this.cellSelected,
         // cut enabled, visible
         () => true,
         () => !this.annotationsSelected && this.composer && !this.cellSelected,
         // remove enabled, visible
         () => true,
         () => !this.annotationsSelected && this.composer && !this.cellSelected,
         // group enabled, visible
         () => this.isStateEnabled("vs-object group"),
         () => !this.annotationsSelected && this.composer && !this.cellSelected,
         // ungroup enabled, visible
         () => this.isStateEnabled("vs-object ungroup"),
         () => !this.annotationsSelected && this.composer && !this.cellSelected
      ));
      groups.push(this.createDefaultOrderMenuActions(
         () => this.isStateEnabled("vs-object bring-to-front"),
         () => !this.annotationsSelected && this.composer && !this.cellSelected,
         () => this.isStateEnabled("vs-object send-to-back"),
         () => !this.annotationsSelected && this.composer && !this.cellSelected
      ));
      groups.push(this.createDefaultAnnotationMenuActions());

      groups.push(new AssemblyActionGroup([
         {
            id: () => "chart MenuAction HelperText",
            label: () => "_#(js:composer.vs.action.helperText.menuAction.table)",
            icon: () => "edit-icon",
            enabled: () => false,
            visible: () => !this.mobileDevice && this.menuActionHelperTextVisible && !this.model.vizModern,
            classes: () => "helper-text"
         }
      ]));

      // open-max-mode, close-max-mode, show-details and export were toolbar-only, so right-click
      // could not reach any of them — max mode in particular, whose whole purpose is rescuing an
      // assembly too small to read. Predicates are copied verbatim from createToolbarActions; the
      // menu renders labels only, so no icon. Appended last so the positional assertions in
      // calc-table-actions.spec.ts do not shift.
      groups.push(new AssemblyActionGroup([
         {
            id: () => "calc-table open-max-mode",
            label: () => "_#(js:Show Enlarged)",
            icon: () => null,
            enabled: () => true,
            visible: () => this.openMaxModeVisible
         },
         {
            id: () => "calc-table close-max-mode",
            label: () => this.model.vizModern ? "_#(js:Back to dashboard)" : "_#(js:Show Actual Size)",
            icon: () => null,
            enabled: () => true,
            visible: () => this.closeMaxModeVisible
         },
         {
            id: () => "calc-table show-details",
            label: () => "_#(js:Show Details)",
            icon: () => null,
            enabled: () => true,
            visible: () => this.showDetailsVisible
         },
         {
            id: () => "calc-table export",
            label: () => "_#(js:Export)",
            icon: () => null,
            enabled: () => true,
            visible: () => this.isActionVisibleInViewer("Export")
         }
      ]));

      return this.model.vizModern ? this.scopeGroups(super.createMenuActions(groups)) :
         super.createMenuActions(groups);
   }

   protected createToolbarActions(groups: AssemblyActionGroup[]): AssemblyActionGroup[] {
      const openMaxMode = {
         id: () => "calc-table open-max-mode",
         label: () => "_#(js:Show Enlarged)",
         icon: () => "expand-icon",
         enabled: () => true,
         visible: () => this.openMaxModeVisible
      };
      const closeMaxMode = {
         id: () => "calc-table close-max-mode",
         label: () => this.model.vizModern ? "_#(js:Back to dashboard)" : "_#(js:Show Actual Size)",
         icon: () => "contract-icon",
         enabled: () => true,
         // the viewer toolbar's Back to dashboard is the way back on a modern strip (#84760)
         visible: () => this.closeMaxModeVisible && !this.exitInToolbar
      };
      const showDetails = {
         id: () => "calc-table show-details",
         label: () => "_#(js:Show Details)",
         icon: () => "show-detail-icon",
         visible: () => this.showDetailsVisible,
         enabled: () => true
      };
      const exportAction = {
         id: () => "calc-table export",
         label: () => "_#(js:Export)",
         icon: () => "export-icon",
         visible: () => this.isActionVisibleInViewer("Export"),
         enabled: () => true
      };
      const multiSelect = {
         id: () => "calc-table multi-select",
         label: () => this.model.multiSelect ? "_#(js:Change to Single-select)"
            : "_#(js:Change to Multi-select)",
         icon: () => this.model.multiSelect ? "select-multi-icon" : "select-single-icon",
         enabled: () => true,
         visible: () => this.mobileDevice && this.multiSelectUseful &&
            this.isActionVisibleInViewer("Change to Single-select") &&
            this.isActionVisibleInViewer("Change to Multi-select")
      };
      const edit = {
         id: () => "calc-table edit",
         label: () => "_#(js:Edit)...",
         icon: () => "edit-icon",
         enabled: () => true,
         visible: () => !this.isPopComponent() && this.composer && !this.annotationsSelected
      };

      // Source order is arbitrary gate-off: it is emission order in one array literal and nothing
      // reads position. Under the gate it becomes load-bearing, because the cap of three shows the
      // first three *visible* actions — and show-details is contextual (cellSelected), so with
      // show-details ahead of export the strip reshuffles under the pointer on every cell
      // selection.
      const stableFirst = [openMaxMode, closeMaxMode, exportAction, showDetails, multiSelect, edit];
      const legacyOrder = [openMaxMode, closeMaxMode, showDetails, exportAction, multiSelect, edit];

      const mainGroup = new AssemblyActionGroup(
         this.model.vizModern ? stableFirst : legacyOrder);
      this.registerSelectionOrder(mainGroup, stableFirst, [showDetails]);
      groups.push(mainGroup);
      return super.createToolbarActions(groups, true);
   }

   protected getEditScriptActionId(): string {
      return "calc-table edit-script";
   }

   private get openMaxModeVisible():  boolean {
      return !this.model.maxMode && !this.binding &&
         !this.composer && this.isActionVisibleInViewer("Open Max Mode") &&
         this.isActionVisibleInViewer("Maximize") && !this.isDataTip() &&
         !this.isPopComponent() && this.isActionVisibleInViewer("Show Enlarged");
   }

   private get closeMaxModeVisible():  boolean {
      return this.model.maxMode &&
         (this.binding || this.model.maxMode &&
         this.isActionVisibleInViewer("Close Max Mode") && !this.isDataTip() &&
         !this.isPopComponent()) && this.isActionVisibleInViewer("Show Actual Size");
   }

   private get showDetailsVisible(): boolean {
      return !this.binding && this.cellSelected && !this.isBindingTypeSelected(CellBindingInfo.BIND_TEXT)
         && this.isActionVisibleInViewer("Show Details");
   }

   /**
    * Selected cells feed only flyovers and Show Details, which takes any cell but a text one. A
    * freehand table's model doesn't say what its cells are until one is selected, so the toggle
    * appears with a selection that can be used, and stays while the mode is on.
    */
   private get multiSelectUseful(): boolean {
      return this.model.hasFlyover || this.model.multiSelect ||
         this.cellSelected && !this.isBindingTypeSelected(CellBindingInfo.BIND_TEXT);
   }

   private get selectedCellBindingType(): number {
      if(this.oneCellSelected && this.model.selectedRegions &&
         this.model.selectedRegions.length === 1)
      {
         return this.model.selectedRegions[0].bindingType;
      }

      return undefined;
   }

   private isBindingTypeSelected(bindingType: number): boolean {
      return !!this.model.selectedRegions &&
         this.model.selectedRegions
            .filter(region => region.bindingType == bindingType).length > 0;
   }

   private get resetTableLayoutVisible(): boolean {
      return this.composer && !this.model.selectedHeaders && !this.model.selectedData &&
         this.model.explicitTableWidth === true;
   }
}
