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
import { NgClass } from "@angular/common";
import {
   ChangeDetectorRef,
   Component,
   HostBinding,
   inject,
   Input,
   NgZone,
   OnChanges,
   OnDestroy,
   DoCheck,
   OnInit,
   Optional,
   SimpleChanges
} from "@angular/core";
import { Tool } from "../../../../../../shared/util/tool";
import { DragService } from "../../../widget/services/drag.service";
import { DragEvent } from "../../../common/data/drag-event";
import { DataRef } from "../../../common/data/data-ref";
import { GuiTool } from "../../../common/util/gui-tool";
import { DomService } from "../../../widget/dom-service/dom.service";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { Viewsheet } from "../../data/vs/viewsheet";
import { ComposerObjectService } from "../vs/composer-object.service";
import { toolbox, toolboxDeployed, toolboxWithCard } from "./toolbox.config";
import { map } from "rxjs/operators";
import { Subscription } from "rxjs";
import { TreeTool } from "../../../common/util/tree-tool";
import { VirtualScrollTreeDatasource } from "../../../widget/tree/virtual-scroll-tree-datasource";
import { TreeComponent } from "../../../widget/tree/tree.component";
import { ComposerBindingTree } from "./composer-binding-tree.component";
import { BindingTreeService } from "../../../binding/widget/binding-tree/binding-tree.service";
import { isModernLeftPanel } from "../modern-left-panel";

@Component({
    selector: "composer-toolbox-pane",
    templateUrl: "toolbox-pane.component.html",
    styleUrls: ["toolbox-pane.component.scss"],
    imports: [ComposerBindingTree, NgClass, TreeComponent]
})
export class ToolboxPane implements OnChanges, OnInit, DoCheck, OnDestroy {
   @HostBinding("hidden")
   @Input() inactive: boolean;
   @Input() deployed: boolean;
   @Input() focusedViewsheet: Viewsheet;
   @Input() grayedOutFields: DataRef[];
   @Input() containerView: any;
   useVirtualScroll: boolean = true;
   toolbox: TreeNodeModel = toolbox;
   private vScrollSubscription = Subscription.EMPTY;
   private bindingTreeSubscription = Subscription.EMPTY;
   private combinationTreeRoot: TreeNodeModel;
   private bindingRoot: TreeNodeModel;
   // whether combinationTreeRoot was built for the modern shell (components not in the tree)
   private treeBuiltForVizShell: boolean;
   private doNotShowNodes: TreeNodeModel[] = [];
   virtualTop = 0;
   virtualBot = 0;
   virtualMid = 0;
   virtualScrollTreeDatasource: VirtualScrollTreeDatasource = new VirtualScrollTreeDatasource();
   // whether the pinned components section is folded to its header; remembered per browser
   componentsCollapsed = false;
   private readonly dragService = inject(DragService);
   private readonly composerObjectService = inject(ComposerObjectService);
   private static readonly COLLAPSED_KEY = "inetsoft.composer.toolbox.componentsCollapsed";
   // the margin, in canvas pixels, around an object added by a click
   private static readonly ADD_GAP = 10;

   constructor(private cd: ChangeDetectorRef,
               private zone: NgZone,
               private domService: DomService,
               private treeService: BindingTreeService){
   }

   ngOnInit() {
      this.toolbox = this.currentToolbox;
      TreeTool.expandAllNodes(this.toolbox);

      try {
         this.componentsCollapsed = localStorage.getItem(ToolboxPane.COLLAPSED_KEY) === "true";
      }
      catch(e) {
         // storage can be blocked; the section then starts open
      }

      // Consume the (replaying) binding tree here rather than via the child's output, so that
      // useVirtualScroll is settled before this view is first checked (avoids NG0100).
      this.bindingTreeSubscription = this.treeService.bindingTreeChanged()
         .subscribe((root) => this.treeNodesLoaded(root));
   }

   /**
    * Modern shell only: the components are pinned tiles. With the organization's modern switch off
    * (classic) the pane keeps the main branch's component tree. The body class is set when the
    * portal model arrives, which can be after this pane has loaded its tree.
    */
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   /**
    * Bug #84837: the Components and Data headings of the modern look (no custom theme). A custom-theme
    * page keeps the pinned tiles under the "Toolbox" heading. Read on every change detection.
    */
   get modernPanel(): boolean {
      return isModernLeftPanel();
   }

   ngDoCheck(): void {
      const current = this.currentToolbox;
      const toolboxChanged = this.toolbox !== current;

      if(toolboxChanged) {
         this.copyExpanded(this.toolbox, current);
         this.toolbox = current;
      }

      if(this.combinationTreeRoot &&
         (toolboxChanged || this.treeBuiltForVizShell !== this.vizShell))
      {
         this.treeNodesLoaded(this.bindingRoot);
      }
   }

   private get currentToolbox(): TreeNodeModel {
      if(this.deployed) {
         return toolboxDeployed;
      }

      return this.focusedViewsheet?.newObjectsModern ? toolboxWithCard : toolbox;
   }

   private copyExpanded(from: TreeNodeModel, to: TreeNodeModel): void {
      to.expanded = from.expanded;
      to.children.forEach((group, i) => group.expanded = from.children[i]?.expanded);
   }

   ngOnChanges(changes: SimpleChanges) {
      if(this.inactive) {
         this.cd.detach();
      }
      else {
         if(changes["inactive"]) {
            this.subscribeVScroll();
         }

         this.cd.reattach();
      }

      if(changes["containerView"] && changes["containerView"].currentValue) {
         this.subscribeVScroll();
      }
   }

   ngOnDestroy(): void {
      this.virtualScrollTreeDatasource.cleanup();

      if(this.vScrollSubscription) {
         this.vScrollSubscription.unsubscribe();
      }

      this.bindingTreeSubscription.unsubscribe();
   }

   nodeDrag(event: DragEvent): void {
      const textData = event.dataTransfer.getData("text");

      if(textData) {
         const jsonData = JSON.parse(textData);
         const labels = jsonData.dragName.map(n => this.findLabel(n));
         const elem = GuiTool.createDragImage(labels, jsonData.dragName);
         GuiTool.setDragImage(event, elem, this.zone, this.domService);
      }
   }

   /**
    * The component groups to show as tiles: the toolbox's groups (Data View, Filter, ...), or, for
    * the deployed toolbox, which has no groups, its components in one unlabelled row.
    */
   get componentGroups(): { label: string, items: TreeNodeModel[] }[] {
      const children = this.toolbox?.children || [];

      if(children.every(c => c.leaf)) {
         return [{ label: null, items: children }];
      }

      return children.map(g => ({ label: g.label, items: g.children || [] }));
   }

   toggleComponents(): void {
      this.componentsCollapsed = !this.componentsCollapsed;

      try {
         localStorage.setItem(ToolboxPane.COLLAPSED_KEY, String(this.componentsCollapsed));
      }
      catch(e) {
         // storage can be blocked; the choice then lasts until reload
      }
   }

   /**
    * Start dragging a component tile, with the same transfer data the toolbox tree set for its leaf
    * nodes, so the canvas drops it as before.
    */
   tileDragStarted(event: any, item: TreeNodeModel): void {
      this.dragService.reset();
      const dragData = [item.dragData || item.data];
      const data: any = { dragName: [item.dragName] };
      data[item.dragName] = dragData;
      Tool.setTransferData(event.dataTransfer, data);
      this.dragService.put(item.dragName, JSON.stringify(dragData));

      const elem = GuiTool.createDragImage([item.label], [item.dragName]);
      GuiTool.setDragImage(event, elem, this.zone, this.domService);
   }

   /**
    * Tooltip of a tile: the component's name, and that it can be clicked as well as dragged.
    */
   tileTitle(item: TreeNodeModel): string {
      return item.label + " — _#(js:Click to add, or drag onto the canvas)";
   }

   /**
    * Add a component to the canvas without a drag: click a tile, or press Enter or Space on it.
    * It is placed under the lowest existing object, or in the top-left corner of an empty canvas,
    * so it never lands on top of another object.
    */
   addComponent(item: TreeNodeModel, event?: Event): void {
      // Space would otherwise scroll the sidebar
      event?.preventDefault();
      const vs = this.focusedViewsheet;

      if(!vs || vs.preview || !item?.dragName) {
         return;
      }

      let bottom = 0;

      for(const obj of vs.vsObjects || []) {
         // objects inside a container are positioned relative to it
         if(obj.container || !obj.objectFormat) {
            continue;
         }

         bottom = Math.max(bottom, (obj.objectFormat.top || 0) + (obj.objectFormat.height || 0));
      }

      const y = bottom > 0 ? bottom + ToolboxPane.ADD_GAP : ToolboxPane.ADD_GAP;
      this.composerObjectService.addNewObject(vs, item.dragName, ToolboxPane.ADD_GAP, y, null);
      // the object lands below the lowest one, possibly outside the visible part of the canvas
      this.composerObjectService.revealNextAddedObject(vs);
   }

   expandNode(node: TreeNodeModel) {
      this.virtualScrollTreeDatasource.nodeExpanded(this.combinationTreeRoot, node, this.doNotShowNodes);
   }

   collapseNode(node: TreeNodeModel) {
      this.virtualScrollTreeDatasource.nodeCollapsed(this.combinationTreeRoot, node, this.doNotShowNodes);
   }

   treeNodesLoaded(bindingRoot: TreeNodeModel) {
      let combinationTree = <TreeNodeModel> {
         children: [],
         expanded: true
      };

      this.doNotShowNodes = [];
      this.bindingRoot = bindingRoot;
      this.treeBuiltForVizShell = this.vizShell;

      if(bindingRoot) {
         combinationTree.children.push(bindingRoot);
         this.doNotShowNodes.push(bindingRoot);
      }

      // modern shell: the components are tiles above the tree, not rows of it
      if(!this.treeBuiltForVizShell) {
         combinationTree.children.push(this.toolbox);
      }

      this.combinationTreeRoot = combinationTree;
      this.useVirtualScroll = TreeTool.needUseVirtualScroll(this.combinationTreeRoot);
      this.virtualScrollTreeDatasource.refreshByRoot(this.combinationTreeRoot, undefined, this.doNotShowNodes);
   }

   private findLabel(dragName: string): string {
      const label = this.findLabel0(this.toolbox, dragName);
      return label ? label : dragName;
   }

   private findLabel0(root: TreeNodeModel, dragName: string): string {
      if(root.dragName == dragName) {
         return root.label;
      }

      if(root.children) {
         for(let child of root.children) {
            const label = this.findLabel0(child, dragName);

            if(label) {
               return label;
            }
         }
      }

      return null;
   }

   private subscribeVScroll(): void {
      if(!this.containerView) {
         return;
      }

      if(this.vScrollSubscription) {
         this.vScrollSubscription.unsubscribe();
      }

      this.vScrollSubscription = this.virtualScrollTreeDatasource.registerScrollContainer(this.containerView, this.zone)
         .pipe(map(nodes => this.calculateBounds(nodes)))
         .subscribe(nodes => {
            this.virtualScrollTreeDatasource.fireVirtualScroll(nodes);
         });
   }

   private calculateBounds(nodes: TreeNodeModel[]): TreeNodeModel[] {
      const nodeHeight = TreeTool.TREE_NODE_HEIGHT;

      if(!this.useVirtualScroll) {
         this.virtualTop = 0;
         this.virtualBot = 0;
         this.virtualMid = nodes.length * nodeHeight;

         return nodes;
      }

      const clientRect = this.containerView.getBoundingClientRect();
      const scrollTop = this.containerView.scrollTop;
      const nodesInView = Math.min(nodes.length, Math.round(clientRect.height / nodeHeight) + 5);
      let row = Math.max(Math.round(scrollTop / nodeHeight) - 1, 0);
      row = Math.min(nodes.length - nodesInView, row);
      this.virtualTop = row * nodeHeight;
      this.virtualBot = nodeHeight * (nodes.length - nodesInView - row);
      this.virtualMid = nodeHeight * nodesInView;

      return nodes.slice(row, row + nodesInView);
   }
}
