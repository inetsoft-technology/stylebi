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
import { Component, ElementRef, EventEmitter, Input, OnInit, Output, QueryList, ViewChildren } from "@angular/core";
import { ClipboardService } from "ngx-clipboard";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { QueryNode } from "../../data/ws/query-node";
import { FormsModule } from "@angular/forms";
import { TreeComponent } from "../../../widget/tree/tree.component";
import { GuiTool } from "../../../common/util/gui-tool";

import { ModalHeaderComponent } from "../../../widget/modal-header/modal-header.component";
import { Tool } from "../../../../../../shared/util/tool";
import { formatSql, SqlSegment } from "./query-plan-sql";

export interface QueryPlanStep {
   node: QueryNode;
   level: number;
   icon: string;
}

@Component({
    selector: "query-plan-dialog",
    templateUrl: "query-plan-dialog.component.html",
    styleUrls: ["query-plan-dialog.component.scss"],
    imports: [ModalHeaderComponent, TreeComponent, FormsModule]
})
export class QueryPlanDialog implements OnInit {
   @Input() runtimeId: string;
   @Input() tableName: string;
   root: TreeNodeModel;
   focusedQueryNode: QueryNode;
   // modern look: every step of the plan, in tree order, and the one whose details show
   steps: QueryPlanStep[] = [];
   selectedStep = 0;
   sqlSegments: SqlSegment[] = [];
   parameters: string;
   copied = false;
   @ViewChildren("stepItem") stepItems: QueryList<ElementRef<HTMLElement>>;
   @Output() onCommit = new EventEmitter<string>();
   @Output() onCancel = new EventEmitter<string>();

   constructor(private clipboardService: ClipboardService) {
   }

   // Modern look (Modern visualization on): a read-only dialog closes with "Close".
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   ngOnInit(): void {
      this.root = this.convertToTreeNodeModel(this.focusedQueryNode);
      this.steps = [];
      this.addSteps(this.focusedQueryNode, 1);
      this.selectStep(0);
   }

   get summary(): string {
      return this.steps[0]?.node.summary;
   }

   get step(): QueryNode {
      return this.steps[this.selectedStep]?.node;
   }

   get sqlTitle(): string {
      return Tool.formatCatalogString("_#(js:common.plan.sqlFor)", [this.step.name]);
   }

   selectStep(index: number): void {
      this.selectedStep = index;
      this.copied = false;
      this.sqlSegments = formatSql(this.step?.sqlText);
      this.parameters = this.step?.parameters ?
         Tool.transformDate(this.step.parameters) : null;
   }

   onStepKeydown(event: KeyboardEvent, index: number): void {
      const last = this.steps.length - 1;
      let next: number;

      switch(event.key) {
      case "ArrowUp":
         next = Math.max(index - 1, 0);
         break;
      case "ArrowDown":
         next = Math.min(index + 1, last);
         break;
      case "Home":
         next = 0;
         break;
      case "End":
         next = last;
         break;
      case "Enter":
      case " ":
         next = index;
         break;
      default:
         return;
      }

      event.preventDefault();
      this.selectStep(next);
      this.stepItems.get(next)?.nativeElement.focus();
   }

   /**
    * Copy the SQL of the selected step as the server sent it.
    *
    * @param container where the temporary text area is put, inside the dialog so that it can
    *                  take the focus.
    * @param button    gets the focus back.
    */
   copySql(container: HTMLElement, button: HTMLElement): void {
      this.copied = this.clipboardService.copyFromContent(this.step.sqlText, container);
      // removed at once, it must not stay in the tab order of the dialog
      this.clipboardService.destroy(container);
      button.focus();
   }

   private addSteps(node: QueryNode, level: number): void {
      this.steps.push({node, level, icon: this.getStepIcon(node)});
      node.nodes.forEach(child => this.addSteps(child, level + 1));
   }

   /**
    * The icon of a step in the modern list. A table without a type of its own, such as a query
    * on a logical model, gets a table rather than the question mark of the Classic tree.
    */
   private getStepIcon(node: QueryNode): string {
      if(node.iconPath?.indexOf("unpivot.png") > 0) {
         return "unpivot-icon";
      }

      const icon = this.convertNodeIcon(node);
      return icon === "data-block-type-query-icon" ? "table-icon" : icon;
   }

   private getNodeLabel(node: QueryNode): string {
      if(node == null)
      {
         return null;
      }
      else {
         const relation = node.relation ? `: [${node.relation}]` : "";
         return node.name + relation;
      }
   }

   private convertNodeIcon(node: QueryNode): string {
      if(node == null) {
         return null;
      }

      const iconPath: string = node.iconPath;
      let name: string;

      if(!iconPath) {
         name = "query";
      }
      else if(iconPath.indexOf("concanate.png") > 0) {
         name = "concat";
      }
      else if(iconPath.indexOf("mv.png") > 0) {
         name = "mv";
      }
      else if(iconPath.indexOf("embedded.png") > 0) {
         name = "embedded";
      }
      else if(iconPath.indexOf("join.png") > 0) {
         name = "join";
      }
      else if(iconPath.indexOf("mirror.png") > 0) {
         name = "mirror";
      }
      else if(iconPath.indexOf("physical.png") > 0) {
         name = "bound";
      }
      else if(iconPath.indexOf("rotate.png") > 0) {
         name = "rotated";
      }
      else {
         name = "query";
      }

      return `data-block-type-${name}-icon`;
   }

   private convertToTreeNodeModel(node: QueryNode): TreeNodeModel {
      const root: TreeNodeModel = {};
      root.data = node;
      root.children = [];
      root.leaf = node.nodes.length === 0;
      root.label = this.getNodeLabel(node);
      root.cssClass = node.sql ? "" : "non-sql-query-node";
      root.icon = this.convertNodeIcon(node);
      root.tooltip = node.tooltip;

      for(let child of node.nodes) {
         root.children.push(this.convertToTreeNodeModel(child));
      }

      return root;
   }

   public nodeSelected(e: TreeNodeModel) {
      this.focusedQueryNode = e.data;
   }

   cancel(): void {
      this.onCancel.emit("cancel");
   }
}
