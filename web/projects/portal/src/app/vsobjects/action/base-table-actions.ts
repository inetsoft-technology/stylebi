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
import { XConstants } from "../../common/util/xconstants";
import { ContextProvider } from "../context-provider.service";
import { BaseTableModel } from "../model/base-table-model";
import { AbstractVSActions } from "./abstract-vs-actions";
import { ActionStateProvider } from "./action-state-provider";
import { AnnotatableActions } from "./annotatable-actions";
import { TableDataPath } from "../../common/data/table-data-path";
import { Tool } from "../../../../../shared/util/tool";
import { DataTipService } from "../objects/data-tip/data-tip.service";
import { PopComponentService } from "../objects/data-tip/pop-component.service";
import { MiniToolbarService } from "../objects/mini-toolbar/mini-toolbar.service";
import { AssemblyAction } from "../../common/action/assembly-action";
import { AssemblyActionGroup } from "../../common/action/assembly-action-group";

export abstract class BaseTableActions<T extends BaseTableModel> extends AbstractVSActions<T>
   implements AnnotatableActions
{
   constructor(model: T, contextProvider: ContextProvider, securityEnabled: boolean,
               protected stateProvider: ActionStateProvider,
               dataTipService: DataTipService = null,
               popService: PopComponentService = null,
               miniToolbarService: MiniToolbarService = null)
   {
      super(model, contextProvider, securityEnabled, stateProvider,
            dataTipService, popService, miniToolbarService);
   }

   protected get cellSelected(): boolean {
      return this.headerCellSelected || this.dataCellSelected;
   }

   protected get headerCellSelected(): boolean {
      return !!this.model.selectedHeaders && this.model.selectedHeaders.size > 0;
   }

   protected get dataCellSelected(): boolean {
      return !!this.model.selectedData && this.model.selectedData.size > 0;
   }

   protected get oneCellSelected(): boolean {
      if(this.model.selectedHeaders && this.model.selectedData) {
         return false;
      }

      const map: Map<number, number[]> = this.model.selectedHeaders || this.model.selectedData;

      if(map && map.size === 1) {
         const columns = map.values().next().value;
         return columns && columns.length == 1;
      }

      return false;
   }

   protected get hasHighlight(): boolean {
      const selectedCell: TableDataPath = Object.assign( {}, this.model.selectedRegions[0]);

      if(selectedCell) {
         const paths: TableDataPath[] = this.model.highlightedCells;

         for(let i = 0; i < paths.length; i++) {
            selectedCell.dataType = paths[i].dataType;
            if(Tool.isEquals(paths[i], selectedCell)) {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * The entry that edits a modern table's title, shown while the title is selected.
    */
   protected richTitleAction(prefix: "table" | "crosstab" | "calc-table"): AssemblyAction {
      return {
         id: () => prefix + " rich-title",
         label: () => "_#(js:Rich Title)...",
         icon: () => "text-size-icon",
         enabled: () => true,
         visible: () => !!this.composer && !this.contextProvider.vsWizard &&
            !this.vsWizardPreview && !!this.model?.titleSelected && !!this.model?.vizModern
      };
   }

   protected get sortIcon(): string {
      let icon: string;
      const sortValue: number = this.model.sortInfo ? this.model.sortInfo.sortValue : 0;

      switch(sortValue) {
      case XConstants.SORT_ASC:
         icon = "sort-ascending-icon";
         break;
      case XConstants.SORT_DESC:
         icon = "sort-descending-icon";
         break;
      case XConstants.SORT_VALUE_ASC:
         icon = "sort-value-ascending-icon";
         break;
      case XConstants.SORT_VALUE_DESC:
         icon = "sort-value-descending-icon";
         break;
      default:
         icon = "sort-icon";
         break;
      }

      return icon;
   }

   private stableOrder: AssemblyAction[];
   private selectionOrder: AssemblyAction[];
   private selectionLead: AssemblyAction[];
   private toolbarGroup: AssemblyActionGroup;

   /**
    * Modern: the strip follows the cell selection, as a chart's follows its mark selection, so the
    * mini-toolbar re-reads it on every check.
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
    * Registers the strip's main group. While any of the selection actions (those acting on the
    * selected cells, such as Show Details) is visible they lead and the rest follow; otherwise
    * the stable order applies. Reordering in place keeps every action object and id.
    */
   protected registerSelectionOrder(group: AssemblyActionGroup, stable: AssemblyAction[],
                                    lead: AssemblyAction[]): void
   {
      this.toolbarGroup = group;
      this.stableOrder = stable;
      this.selectionLead = lead;
      this.selectionOrder = [...lead, ...stable.filter(a => lead.indexOf(a) < 0)];
   }

   private orderBySelection(): void {
      if(!this.model.vizModern || !this.toolbarGroup) {
         return;
      }

      const order = this.selectionLead.some(a => a.visible()) ?
         this.selectionOrder : this.stableOrder;

      if(this.toolbarGroup.actions !== order) {
         this.toolbarGroup.actions = order;
      }
   }

   /** Table-level (not cell-level) action names, without the "table "/"crosstab " prefix. */
   private static readonly TABLE_LEVEL: string[][] = [
      ["conditions", "reset-table-layout", "convert-to-freehand-table", "annotate title"],
      ["open-max-mode", "close-max-mode"],
      ["properties", "edit", "export", "selection-reset", "selection-apply", "form-apply",
       "multi-select"]
   ];

   private static actionName(a: AssemblyAction): string {
      const id = a.id();
      const i = id.indexOf(" ");
      return i < 0 ? id : id.substring(i + 1);
   }

   /**
    * Modern: right-click and the kebab sort what can be done by scope, as the chart's do. What the
    * clicked cells can do comes first (headed "Selection" while cells are selected), the whole
    * table's commands follow under a "Table" heading, split by function, and the toolbar's own
    * setting is last. Anything not named as table-level acts on the selection, so a new cell action
    * lands in the right place without being listed. Classic menus are untouched.
    */
   protected scopeGroups(groups: AssemblyActionGroup[]): AssemblyActionGroup[] {
      const target: AssemblyAction[] = [];
      const table: AssemblyAction[][] = BaseTableActions.TABLE_LEVEL.map(() => []);
      const settings: AssemblyAction[] = [];

      groups.forEach(g => g.actions.forEach(a => {
         const id = a.id();
         const name = BaseTableActions.actionName(a);
         const bucket = BaseTableActions.TABLE_LEVEL.findIndex(names => names.indexOf(name) >= 0);

         if(id === "vs-assembly hide-mini-toolbar") {
            settings.push(a);
         }
         else if(bucket >= 0) {
            table[bucket].push(a);
         }
         else {
            target.push(a);
         }
      }));

      table.forEach((list, i) => list.sort((a, b) =>
         BaseTableActions.TABLE_LEVEL[i].indexOf(BaseTableActions.actionName(a)) -
         BaseTableActions.TABLE_LEVEL[i].indexOf(BaseTableActions.actionName(b))));

      const targetGroup = new AssemblyActionGroup(target);

      Object.defineProperty(targetGroup, "heading", {
         get: () => this.cellSelected ? "_#(js:Selection)" : null,
         configurable: true, enumerable: true
      });

      const result: AssemblyActionGroup[] = [targetGroup];
      const tableGroups = table.map(list => new AssemblyActionGroup(list))
         .filter(g => g.actions.length > 0);

      if(tableGroups.length > 0) {
         tableGroups[0].heading = "_#(js:Table)";
      }

      result.push(...tableGroups);

      const settingsGroup = new AssemblyActionGroup(settings);
      settingsGroup.heading = "_#(js:Settings)";
      result.push(settingsGroup);

      return result.filter(g => g.actions.length > 0);
   }

   protected arrangeKebab(groups: AssemblyActionGroup[]): AssemblyActionGroup[] {
      return this.model.vizModern ? this.scopeGroups(groups) : groups;
   }
}
