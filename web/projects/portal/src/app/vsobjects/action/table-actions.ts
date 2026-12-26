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
import { VSTableModel } from "../model/vs-table-model";
import { ActionStateProvider } from "./action-state-provider";
import { AssemblyActionGroup } from "../../common/action/assembly-action-group";
import { BaseTableActions } from "./base-table-actions";
import { DataTipService } from "../objects/data-tip/data-tip.service";
import { PopComponentService } from "../objects/data-tip/pop-component.service";
import { SourceInfoType } from "../../binding/data/source-info-type";
import { MiniToolbarService } from "../objects/mini-toolbar/mini-toolbar.service";

export class TableActions extends BaseTableActions<VSTableModel> {
   constructor(model: VSTableModel, contextProvider: ContextProvider,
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
            id: () => "table properties",
            label: () => "_#(js:Properties)...",
            icon: () => "place-holder-icon icon-properties",
            enabled: () => true,
            visible: () => !this.annotationsSelected && (this.composerBinding || this.composer)
         },
         {
            id: () => "table show-format-pane",
            label: () => "_#(js:Format)...",
            icon: () => "format-icon",
            enabled: () => true,
            visible: () => !this.annotationsSelected && (this.binding || this.composer)
         },
      ]));
      groups.push(new AssemblyActionGroup([
         this.richTitleAction("table"),
         {
            id: () => "table hyperlink",
            label: () => "_#(js:Hyperlink)...",
            icon: () => "place-holder-icon icon-hyperlink",
            enabled: () => true,
            visible: () => this.hyperlinkVisible && !this.annotationsSelected
         },
         {
            id: () => "table highlight",
            label: () => "_#(js:Highlight)...",
            icon: () => "place-holder-icon, icon-hightlight",
            enabled: () => true,
            visible: () => this.highlightVisible && !this.annotationsSelected
         },
         {
            id: () => "table copy-highlight",
            label: () => "_#(js:Copy Highlight)",
            icon: () => "copy-icon",
            enabled: () => true,
            visible: () => this.copyHighlightVisible && !this.annotationsSelected
         },
         {
            id: () => "table paste-highlight",
            label: () => "_#(js:Paste Highlight)",
            icon: () => "place-holder-icon icon-highlight",
            enabled: () => true,
            visible: () => this.pasteHighlightVisible && !this.annotationsSelected
         },
         {
            id: () => "table cell size",
            label: () => "_#(js:Set Cell Size)",
            icon: () => "place-holder-icon icon-edit",
            enabled: () => true,
            visible: () => this.oneCellSelected && this.isActionVisibleInViewer("Set Cell Size")
         },
      ]));
      groups.push(new AssemblyActionGroup([
         {
            id: () => "table conditions",
            label: () => "_#(js:Conditions)...",
            icon: () => "place-holder-icon icon-conditions",
            enabled: () => true,
            visible: () => this.conditionsVisible && !this.annotationsSelected &&
               (!this.model.cubeType || this.model.worksheetCube)
         },
         {
            id: () => "table reset-table-layout",
            label: () => "_#(js:Reset Table Layout)",
            icon: () => "place-holder-icon icon-reset-layout",
            enabled: () => true,
            visible: () => this.resetTableLayoutVisible && !this.annotationsSelected
         },
         {
            id: () => "table convert-to-freehand-table",
            label: () => "_#(js:Convert to Freehand Table)",
            icon: () => "place-holder-icon icon-convert-freehand",
            enabled: () => !this.model.form,
            visible: () => this.convertVisible && !this.annotationsSelected
         },
         {
            id: () => "table annotate title",
            label: () => "_#(js:Annotate Component)",
            icon: () => "edit-icon",
            enabled: () => true,
            visible: () => !this.annotationsSelected
               && (!this.vsWizardPreview && this.viewer || this.preview) &&
               !this.model.maxMode && this.model.enabled && this.securityEnabled &&
               !this.cellSelected && !this.mobileDevice &&
               this.isActionVisibleInViewer("Annotate Component") &&
               (!this.stateProvider || this.stateProvider.isActionVisible("Annotation", this.model))
         },
         {
            id: () => "table annotate cell",
            label: () => "_#(js:Annotate Cell)",
            icon: () => "edit-icon",
            enabled: () => true,
            visible: () => !this.annotationsSelected && !this.mobileDevice &&
               !this.model.maxMode &&
               (!this.vsWizardPreview && this.viewer || this.preview) && this.securityEnabled &&
               !this.model.form && this.cellSelected &&
               this.isActionVisibleInViewer("Annotate Cell") &&
               (!this.stateProvider || this.stateProvider.isActionVisible("Annotation", this.model))
         },
         {
            id: () => "table filter",
            label: () => "_#(js:Filter)",
            icon: () => "place-holder-icon icon-filter",
            enabled: () => true,
            visible: () => this.filterVisible && !this.annotationsSelected
         }
      ]));
      groups.push(new AssemblyActionGroup([
         {
            id: () => "table insert-row",
            label: () => "_#(js:Insert Row)",
            icon: () => "place-holder-icon icon-insert-row",
            enabled: () => true,
            visible: () => this.addRowsVisible && !this.mobileDevice &&
                  this.isActionVisibleInViewer("Insert Row") && !this.annotationsSelected
         },
         {
            id: () => "table append-row",
            label: () => "_#(js:Append Row)",
            icon: () => "place-holder-icon icon-append-row",
            enabled: () => true,
            visible: () => this.addRowsVisible && !this.mobileDevice &&
               this.isActionVisibleInViewer("Append Row") && !this.annotationsSelected
         },
         {
            id: () => "table delete-rows",
            label: () => "_#(js:Delete Rows)",
            icon: () => "place-holder-icon icon-delete-row",
            enabled: () => true,
            visible: () => this.deleteRowsVisible && !this.annotationsSelected &&
               !this.mobileDevice
         },
         {
            id: () => "table delete-columns",
            label: () => "_#(js:Delete Columns)",
            icon: () => "place-holder-icon",
            enabled: () => true,
            visible: () => this.removeColumnsVisible && !this.annotationsSelected &&
               !this.mobileDevice
         },
         {
            id: () => "table column-options",
            label: () => "_#(js:Column Options)...",
            icon: () => "place-holder-icon",
            enabled: () => true,
            visible: () => this.columnOptionsVisible && !this.annotationsSelected &&
               !this.mobileDevice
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

      // open-max-mode, close-max-mode, show-details, export and Edit were toolbar-only, so
      // right-click could not reach any of them — max mode in particular, whose whole purpose is
      // rescuing an assembly too small to read, and Edit, which is the viewer's only route into
      // the binding editor and so has to survive a title lane too short to draw a strip. Predicates
      // are shared with createToolbarActions; the menu renders labels only, so no icon. Appended
      // last so the positional assertions in table-actions.spec.ts do not shift.
      groups.push(new AssemblyActionGroup([
         {
            id: () => "table open-max-mode",
            label: () => "_#(js:Show Enlarged)",
            icon: () => null,
            enabled: () => true,
            visible: () => this.openMaxModeVisible
         },
         {
            id: () => "table close-max-mode",
            label: () => this.model.vizModern ? "_#(js:Back to dashboard)" : "_#(js:Show Actual Size)",
            icon: () => null,
            enabled: () => true,
            visible: () => this.closeMaxModeVisible
         },
         {
            id: () => "table show-details",
            label: () => "_#(js:Show Details)",
            icon: () => null,
            enabled: () => true,
            visible: () => this.showDetailsVisible
         },
         {
            id: () => "table export",
            label: () => "_#(js:Export)",
            icon: () => null,
            enabled: () => true,
            visible: () => !this.vsWizardPreview && this.isActionVisibleInViewer("Export")
         },
         {
            id: () => "table edit",
            label: () => "_#(js:Binding)...",
            icon: () => null,
            enabled: () => true,
            visible: () => this.editVisible
         }
      ]));

      return this.model.vizModern ? this.scopeGroups(super.createMenuActions(groups)) :
         super.createMenuActions(groups);
   }

   protected createToolbarActions(groups: AssemblyActionGroup[]): AssemblyActionGroup[] {
      const openMaxMode = {
         id: () => "table open-max-mode",
         label: () => "_#(js:Show Enlarged)",
         icon: () => "expand-icon",
         enabled: () => true,
         visible: () => this.openMaxModeVisible
      };
      const closeMaxMode = {
         id: () => "table close-max-mode",
         label: () => this.model.vizModern ? "_#(js:Back to dashboard)" : "_#(js:Show Actual Size)",
         icon: () => "contract-icon",
         enabled: () => true,
         // the viewer toolbar's Back to dashboard is the way back on a modern strip (#84760)
         visible: () => this.closeMaxModeVisible && !this.exitInToolbar
      };
      const showDetails = {
         id: () => "table show-details",
         label: () => "_#(js:Show Details)",
         icon: () => "show-detail-icon",
         visible: () => this.showDetailsVisible,
         enabled: () => true
      };
      const exportAction = {
         id: () => "table export",
         label: () => "_#(js:Export)",
         icon: () => "export-icon",
         visible: () => !this.vsWizardPreview && this.isActionVisibleInViewer("Export"),
         enabled: () => true
      };
      const multiSelect = {
         id: () => "table multi-select",
         label: () => this.model.multiSelect ? "_#(js:Change to Single-select)"
            : "_#(js:Change to Multi-select)",
         icon: () => this.model.multiSelect ? "select-multi-icon" : "select-single-icon",
         enabled: () => true,
         visible: () => this.mobileDevice && this.multiSelectUseful &&
            this.isActionVisibleInViewer("Change to Single-select") &&
            this.isActionVisibleInViewer("Change to Multi-select")
      };
      const edit = {
         id: () => "table edit",
         label: () => "_#(js:Binding)...",
         icon: () => "edit-icon",
         visible: () => this.editVisible,
         enabled: () => true
      };

      // Source order is arbitrary gate-off: it is emission order in one array literal and nothing
      // reads position. Under the gate it becomes load-bearing, because the cap of three shows the
      // first three *visible* actions — and show-details is contextual (selectedData.size > 0), so
      // with show-details ahead of export the strip reshuffles under the pointer on every cell
      // selection.
      const stableFirst = [openMaxMode, closeMaxMode, exportAction, showDetails, multiSelect, edit];
      const legacyOrder = [openMaxMode, closeMaxMode, showDetails, exportAction, multiSelect, edit];

      const mainGroup = new AssemblyActionGroup(
         this.model.vizModern ? stableFirst : legacyOrder);
      this.registerSelectionOrder(mainGroup, stableFirst, [showDetails]);
      groups.push(mainGroup);
      groups.push(new AssemblyActionGroup([
         {
            id: () => "table selection-reset",
            label: () => "_#(js:Reset)",
            icon: () => "reset-icon",
            visible: () => this.selectionApplyVisible && this.isActionVisibleInViewer("Reset"),
            enabled: () => true
         },
         {
            id: () => "table selection-apply",
            label: () => "_#(js:Apply)",
            icon: () => "submit-icon",
            visible: () => this.selectionApplyVisible && this.isActionVisibleInViewer("Apply"),
            enabled: () => true
         }
      ]));
      groups.push(new AssemblyActionGroup([
         {
            id: () => "table form-apply",
            label: () => "_#(js:Apply)",
            icon: () => "submit-icon",
            visible: () => this.formApplyVisible && this.isActionVisibleInViewer("Form Apply"),
            enabled: () => true
         }
      ]));

      return super.createToolbarActions(groups, true);
   }

   protected getEditScriptActionId(): string {
      return "table edit-script";
   }

   private get openMaxModeVisible():  boolean {
      return !this.model.maxMode && !this.binding && !this.composer &&
         this.isActionVisibleInViewer("Open Max Mode")
         && this.isActionVisibleInViewer("Maximize") && !this.isDataTip() &&
         !this.isPopComponent() && this.isActionVisibleInViewer("Show Enlarged");
   }

   private get closeMaxModeVisible():  boolean {
      return this.model.maxMode &&
         (!this.binding && this.model.maxMode &&
         this.isActionVisibleInViewer("Close Max Mode") && !this.isDataTip() &&
         !this.isPopComponent()) && this.isActionVisibleInViewer("Show Actual Size");
   }

   /**
    * Selected cells feed only Show Details (a summary table that is not a form) and flyovers.
    * Without either, selecting several cells leads nowhere.
    */
   private get multiSelectUseful(): boolean {
      return this.model.summary && !this.model.form || this.model.hasFlyover;
   }

   private get showDetailsVisible(): boolean {
      return this.model.summary && this.detailCellsSelected &&
         this.isActionVisibleInViewer("Show Details");
   }

   /**
    * Whether the selection is something Show Details can act on: at least one data cell, on a
    * table that is not a form. Selecting a header does not qualify - vs-table clears
    * selectedData when a header is picked. Split out of showDetailsVisible and protected so
    * subclasses can reuse the selection rule without copying it; EmbedTableActions does exactly
    * that, and deliberately leaves out the model.summary half.
    */
   protected get detailCellsSelected(): boolean {
      return !this.model.form && !!this.model.selectedData && this.model.selectedData.size > 0;
   }

   /**
    * Edit opens the binding editor and is the viewer's only route into it, so the toolbar and the
    * right-click menu both carry it and must agree on when.
    */
   private get editVisible(): boolean {
      return !this.vsWizardPreview && !this.isPopComponent() && !this.embed &&
         (!this.preview && !this.composer && !this.mobileDevice &&
          !this.binding && this.model.enableAdhoc && this.isActionVisibleInViewer("Edit")
          || this.composer && !this.annotationsSelected);
   }

   private get selectionApplyVisible(): boolean {
      // For form and embed table, when preview, the apply only submit to ws data, can
      // not reset data.
      if(this.viewer || this.preview) {
         if(this.model.embedded && this.model.form) {
            return false;
         }
      }

      return this.model.embedded && !this.model.submitOnChange && !this.formApplyVisible;
   }

   private get formApplyVisible(): boolean {
      return this.model.form &&
         this.model.writeBack && this.model.formChanged;
   }

   private get filterVisible(): boolean {
      return !this.binding && (!this.viewer && !this.preview || this.model.adhocFilterEnabled) &&
         !this.model.titleSelected && this.oneCellSelected &&
         !this.model.form && !this.model.embedded &&
         this.model.sourceType !== SourceInfoType.VS_ASSEMBLY;
   }

   private get addRowsVisible(): boolean {
      return (this.viewer || this.preview) && this.model.form && this.model.formVisible
         && this.model.insert && !this.model.titleSelected && !this.headerCellSelected
         && this.dataCellSelected;
   }

   private get deleteRowsVisible(): boolean {
      return (this.viewer || this.preview) && this.model.form && this.model.formVisible
         && this.model.del && !this.model.titleSelected && !this.headerCellSelected
         && this.dataCellSelected && this.isActionVisibleInViewer("Delete Rows");
   }

   private get hideColumnsVisible(): boolean {
      return !this.viewer && !this.preview && !this.model.selectedHeaders &&
         !this.model.selectedData && this.model.form;
   }

   private get removeColumnsVisible(): boolean {
      return !this.viewer && !this.preview && !this.model.titleSelected &&
         this.model.selectedHeaders &&
         (!this.model.selectedData || this.model.selectedData.size == 0);
   }

   private get columnOptionsVisible(): boolean {
      return !this.viewer && !this.preview && !this.model.titleSelected &&
         this.model.selectedHeaders && !this.model.selectedData && this.model.form;
   }

   private get conditionsVisible(): boolean {
      return (this.composer || (this.viewer || this.preview) && this.model.enableAdvancedFeatures
         && this.isActionVisible("Condition")) && !this.model.embedded
         && !this.model.selectedHeaders && !this.model.selectedData;
   }

   private get resetTableLayoutVisible(): boolean {
      return (this.composer && !this.model.selectedHeaders &&
              !this.model.selectedData || this.binding) && this.model.explicitTableWidth;
   }

   private get convertVisible(): boolean {
      return this.composer && !this.model.selectedHeaders && !this.model.selectedData;
   }

   private get hyperlinkVisible(): boolean {
      if(!this.composer) {
         return false;
      }

      if(this.model.titleSelected || !this.oneCellSelected) {
         return false;
      }

      if(this.model.form) {
         return false;
      }

      return !this.model.embedded;
   }

   private get highlightVisible(): boolean {
      return (this.composer || (this.viewer || this.preview)
         && this.model.enableAdvancedFeatures && this.isActionVisible("Highlight"))
         && !this.model.titleSelected && this.oneCellSelected;
   }

   private get copyHighlightVisible(): boolean {
      return this.composer && !this.model.titleSelected && this.oneCellSelected
         && this.hasHighlight;
   }

   private get pasteHighlightVisible(): boolean {
      return this.composer && !this.model.titleSelected && this.oneCellSelected &&
         this.model.isHighlightCopied;
   }
}
