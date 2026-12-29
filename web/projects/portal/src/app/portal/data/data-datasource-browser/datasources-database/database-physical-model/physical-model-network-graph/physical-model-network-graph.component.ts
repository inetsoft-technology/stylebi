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
import { HttpClient } from "@angular/common/http";
import {
  Component, Input, Output, EventEmitter, ElementRef, ViewChild,
  NgZone, OnDestroy, OnInit, Renderer2, AfterViewInit, Inject, OnChanges, AfterViewChecked,
  SimpleChanges, HostListener,
  DOCUMENT
} from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ConnectionMadeEventInfo } from "jsplumb";
import { Observable } from "rxjs";
import { finalize } from "rxjs/operators";
import { AssemblyActionGroup } from "../../../../../../common/action/assembly-action-group";
import { Point } from "../../../../../../common/data/point";
import { Rectangle } from "../../../../../../common/data/rectangle";
import { GuiTool } from "../../../../../../common/util/gui-tool";
import { AssemblyDragScrollHandler } from "../../../../../../composer/gui/ws/editor/assembly-drag-scroll-handler";
import {
   DEPENDENCY_TYPE_OVERLAY_ID
} from "../../../../../../composer/gui/ws/jsplumb/jsplumb-dependency-type-overlays";
import { SelectionBoxEvent, SelectionBoxDirective } from "../../../../../../widget/directive/selection-box.directive";
import { ActionsContextmenuComponent } from "../../../../../../widget/fixed-dropdown/actions-contextmenu.component";
import { DropdownOptions } from "../../../../../../widget/fixed-dropdown/dropdown-options";
import { FixedDropdownService } from "../../../../../../widget/fixed-dropdown/fixed-dropdown.service";
import { DebounceService } from "../../../../../../widget/services/debounce.service";
import { RemoveGraphTableEvent } from "../../../../model/datasources/database/events/remove-graph-table-event";
import { TableJoinInfo } from "../../../../model/datasources/database/physical-model/graph/table-join-info";
import { GraphViewModel } from "../../../../model/datasources/database/physical-model/graph/graph-view-model";
import { GraphModel } from "../../../../model/datasources/database/physical-model/graph/graph-model";
import { GraphNodeModel } from "../../../../model/datasources/database/physical-model/graph/graph-node-model";
import { NodeConnectionInfo } from "../../../../model/datasources/database/physical-model/graph/node-connection-info";
import { Cardinality } from "../../../../model/datasources/database/physical-model/cardinality.enum";
import { JoinModel } from "../../../../model/datasources/database/physical-model/join-model";
import { joinMap } from "../../../../model/datasources/database/physical-model/join-type.config";
import {
   JOIN,
   jspInitGraphMain,
   PHYSICAL_ENDPOINTS, TYPE_PHYSICAL_GRAPH_CONNECTION, TYPE_PHYSICAL_GRAPH_REVERSE_ARROW
} from "../../../../model/datasources/database/physical-model/jsplumb-physical-graph.config";
import {
   DataPhysicalModelService, HighlightInfo
} from "../../../../services/data-physical-model.service";
import { DomService } from "../../../../../../widget/dom-service/dom.service";
import { Tool } from "../../../../../../../../../shared/util/tool";
import { MoveGraphEvent } from "../../../../model/datasources/database/events/move-graph-event";
import { ComponentTool } from "../../../../../../common/util/component-tool";
import { JSPlumbUtil } from "../../../../../../common/util/jsplumb-util";
import { JoinNodeGraphComponent } from "../../common-components/join-node-graph/join-node-graph.component";
import { OutOfZoneDirective } from "../../../../../../widget/directive/out-of-zone.directive";

const OPEN_JOIN_EDIT_PANE_URI = "../api/data/physicalmodel/join-edit/open/";
const MOVE_GRAPH_NODE_URI = "../api/data/physicalmodel/graph/move";
const DELETE_JOINS_URI = "../api/data/physicalmodel/joins/delete";
const GRAPH_TABLE_URI = "../api/data/physicalmodel/table/";
const GRAPH_JOIN_URI = "../api/data/physicalmodel/join/";
const GRAPH_REMOVE_TABLES_URI = "../api/data/physicalmodel/tables/remove";

@Component({
    selector: "physical-model-network-graph",
    templateUrl: "physical-model-network-graph.component.html",
    styleUrls: ["physical-model-network-graph.component.scss",
        "../../../../../../composer/gui/ws/jsplumb/jsplumb-shared.scss"],
    imports: [OutOfZoneDirective, SelectionBoxDirective, JoinNodeGraphComponent, NgClass]
})
export class PhysicalModelNetworkGraphComponent implements OnInit, OnChanges, AfterViewChecked,
   AfterViewInit, OnDestroy
{
   @Input() runtimeId: string;
   @Input() graphViewModel: GraphViewModel;
   @Input() highlightConnections: HighlightInfo[];
   @Input() scrollPoint: Point = new Point();
   @Input() selectedGraphModels: GraphModel[];

   @Output() onCreateAutoAlias = new EventEmitter<string>();
   @Output() onEditInlineView = new EventEmitter<string>();
   @Output() onRefreshPhysicalGraph = new EventEmitter<TableJoinInfo>();
   @Output() onModified: EventEmitter<boolean> = new EventEmitter<boolean>();
   @Output() onNodeSelected: EventEmitter<GraphModel[]> = new EventEmitter<GraphModel[]>();
   @Output() onRemoveTable: EventEmitter<GraphModel[]> = new EventEmitter<GraphModel[]>();
   // emitted when a move of a node is sent to the server, and again when it is saved or fails
   @Output() onNodeMove = new EventEmitter<GraphNodeMove>();

   @ViewChild("jspContainerMain") jspContainerMain: ElementRef<HTMLDivElement>;
   @ViewChild("graphPane") graphPane: ElementRef<HTMLDivElement>;

   jsp: JSPlumb.JSPlumbInstance;
   private readonly dsHandler: AssemblyDragScrollHandler;
   private readonly dragScrollMargin = 15;
   private readonly dragScrollRate = 20;
   private repaintTimeout: any;
   private isDragging: boolean = false; // drag endpoint
   private nodeMoving = false; // drag node
   private dragNodes: GraphModel[] = [];
   // When a selection originates here (click/rubber-band), the parent echoes it back
   // via selectedGraphModels after resolving the tree node -- since auto-alias tables
   // share the same tree path as their source table, that echo can resolve to *every*
   // alias of that source table, not just the one the user selected. This tracks the ids
   // of a self-originated selection so that echo can be recognized (by superset match,
   // since the echo may be delayed by async tree/folder loading or never arrive) and
   // narrowed back down to just the ids selected here, instead of blindly suppressing
   // the next selectedGraphModels change regardless of what it actually contains.
   private pendingSelfSelectionIds: Set<string> | null = null;
   _scale: number = 1.0;

   private nodes: {[sourceIds: string]: GraphModel} = {}; // element id --> node model
   private sourceIds: {[nodeId: string]: string} = {}; // node id --> element id
   // "sourceId>targetId" element ids --> the join info each connection was built from,
   // so a highlight change can restyle the connection without rebuilding the graph
   private connectionJoins: {[connectionKey: string]: ConnectionJoin} = {};

   @Input() set scale(scale: number) {
      this._scale = scale;

      if(!!this.jsp) {
         this.jsp.setZoom(scale);
      }
   }

   get scale(): number {
      return this._scale;
   }

   constructor(private readonly zone: NgZone,
               private readonly http: HttpClient,
               private readonly renderer: Renderer2,
               private readonly modalService: NgbModal,
               private debounceService: DebounceService,
               private domService: DomService,
               @Inject(DOCUMENT) private document: Document,
               private physicalModelService: DataPhysicalModelService,
               private readonly fixedDropdownService: FixedDropdownService)
   {
      this.zone.runOutsideAngular(() => {
         this.jsp = jspInitGraphMain();

         this.zone.run(() => {
            this.jsp.bind("connectionDrag", function(connection: any): void {
               this.isDragging = true;

               if(connection.scope === JOIN) {
                  // show all anchors
                  this.jsp.selectEndpoints({scope: JOIN}).setVisible(true, true, true);
                  this.checkJoinCompatibility(this.nodes[connection.sourceId].node);
               }
               else {
                  for(let id in this.dragNodes) {
                     if(id === connection.targetId) {
                        continue;
                     }

                     if(!this.jsp.isSource(id)) {
                        this.jsp.makeSource(id);
                     }
                  }
               }
            }.bind(this));

            this.jsp.bind("contextmenu", (connectInfo: any, originalEvent: MouseEvent): void => {
               this.zone.run(() => {
                  this.showJoinActions(originalEvent, connectInfo);
               });
            });

            this.jsp.bind("mousedown", (info: any, originalEvent: MouseEvent): void => {
               if(this.isDragging || !!!originalEvent || originalEvent.button !== 0) {
                  return;
               }

               const sourceId = info.sourceId;
               const targetId = info.targetId;
               const source = this.nodes[sourceId];
               const target = this.nodes[targetId];

               this.openJoinEditPane().subscribe((newRuntimeId) => {
                  const joinEditInfo: TableJoinInfo = {
                     sourceTable: this.isAutoAliasNode(source) ? source.node.aliasSource : source.node.id,
                     targetTable: this.isAutoAliasNode(target) ? target.node.aliasSource : target.node.id,
                     runtimeId: newRuntimeId
                  };
                  this.onRefreshPhysicalGraph.emit(joinEditInfo);
               });
            });

            this.jsp.bind("connectionAborted", function(connection: any): void {
               this.isDragging = false;

               this.refreshAnchors(connection);
            }.bind(this));

            // should not create join when source and target is one table in design mode.
            this.jsp.bind("beforeDrop", (info: ConnectionMadeEventInfo) => {
               const sourceId = info.sourceId;
               const targetId = info.targetId;
               const source = this.nodes[sourceId];
               const target = this.nodes[targetId];

               if(!source || !target) {
                  return false;
               }

               if(source.autoAlias && target.autoAlias &&
                  source.node.aliasSource === target.node.aliasSource)
               {
                  return false;
               }

               if(source.autoAliasByOutgoing && target.autoAliasByOutgoing &&
                  source.node.outgoingAliasSource === source.node.outgoingAliasSource)
               {
                  return false;
               }

               return true;
            });

            this.jsp.bind("connection", (info: ConnectionMadeEventInfo, originalEvent: Event) => {
               if(originalEvent == undefined) {
                  // init connection.
                  return;
               }

               this.isDragging = false;
               const sourceId = info.sourceId;
               const targetId = info.targetId;
               const source = this.nodes[sourceId];
               const target = this.nodes[targetId];

               this.openJoinEditPane().subscribe((newRuntimeId) => {
                  const joinEditInfo: TableJoinInfo = {
                     sourceTable: this.isAutoAliasNode(source) ?  source.node.aliasSource : source.node.id,
                     targetTable: this.isAutoAliasNode(target) ? target.node.aliasSource : target.node.id,
                     runtimeId: newRuntimeId,
                     autoCreateColumnJoin: true
                  };
                  this.onRefreshPhysicalGraph.emit(joinEditInfo);
                  this.refreshAnchors(info.connection);
                  // Delete the connection and switch to join edit page,
                  // because whether to create a join is
                  // determined by `Done` or `Cancel` of the join edit pane.
                  this.jsp.deleteConnection(info.connection);
               });
            });
         });
      });

      this.dsHandler = new AssemblyDragScrollHandler(this.dragScrollMargin, this.dragScrollRate);
      this.dsHandler.renderer = renderer;

      this.physicalModelService.onFullScreen.subscribe((fullScreen) => {
         if(!!this.jsp) {
            this.jsp.repaintEverything();
         }
      });
   }

   ngOnInit(): void {
      this.setRepaintTimer(); // waiting jsPlumb auto setting graph id.
   }

   ngOnChanges(changes: SimpleChanges): void {
      if(changes.hasOwnProperty("graphViewModel")) {
         this.sourceIds = {};
         this.nodes = {};
         this.connectionJoins = {};
         this.jsp.deleteEveryConnection();
         this.jsp.deleteEveryEndpoint();
      }

      if(changes["selectedGraphModels"] && this.selectedGraphModels) {
         const incoming = this.selectedGraphModels;
         const pending = this.pendingSelfSelectionIds;
         const isEchoOfOwnSelection = !!pending && pending.size > 0 &&
            Array.from(pending).every(id => incoming.some(g => g.node.id === id));

         if(isEchoOfOwnSelection) {
            // narrow the echoed selection back down to just the ids selected here,
            // instead of taking whatever else it resolved to (e.g. sibling auto-aliases
            // that share the same tree path as the selected table)
            this.dragNodes = incoming.filter(g => pending.has(g.node.id));
         }
         else {
            this.dragNodes = [...incoming];
         }

         // any pending self-selection is now either consumed by its echo above, or
         // superseded by an unrelated selection change -- either way it's no longer pending
         this.pendingSelfSelectionIds = null;
      }

      // a refresh rebuilds every connection with the current highlight in connectNode;
      // otherwise restyle the existing connections in place
      if(changes.hasOwnProperty("highlightConnections") &&
         !changes.hasOwnProperty("graphViewModel"))
      {
         this.updateConnectionHighlight();
      }

      // last, so a selection that arrives in the same pass as a refresh is also resolved
      // against the current model
      if(changes.hasOwnProperty("graphViewModel") || changes["selectedGraphModels"]) {
         this.remapDragNodes();
      }
   }

   ngAfterViewChecked(): void {
      if(this.jsp.isSuspendDrawing()) {
         this.jsp.setSuspendDrawing(false, true);
      }
   }

   ngAfterViewInit(): void {
      if(this.jspContainerMain) {
         this.setContainer(this.jspContainerMain.nativeElement);
      }

      if(this.graphPane) {
         this.graphPane.nativeElement.scrollTo(this.scrollPoint.x, this.scrollPoint.y);
      }
   }

   ngOnDestroy(): void {
      this.jsp.deleteEveryConnection({fireEvent: false});
      this.jsp.reset();
      this.jsp = null;
   }

   scrollPosition() {
      this.domService.requestRead(() => {
         this.scrollPoint.x = this.graphPane ? this.graphPane.nativeElement.scrollLeft : 0;
         this.scrollPoint.y = this.graphPane ? this.graphPane.nativeElement.scrollTop : 0;
      });
   }

   private isAutoAliasNode(graph: GraphModel): boolean {
      return this.physicalModelService.isAutoAliasNode(graph);
   }

   /**
    * Shows the join actions.
    */
   private showJoinActions(event: MouseEvent, connectionInfo: any): void {
      event.preventDefault();
      event.stopPropagation();

      const dropdownOptions: DropdownOptions = {
         autoClose: true,
         closeOnOutsideClick: true,
         contextmenu: true,
         position: new Point(event.clientX, event.clientY),
         closeOnWindowResize: true
      };

      const contextmenu: ActionsContextmenuComponent = this.fixedDropdownService.open(
         ActionsContextmenuComponent, dropdownOptions).componentInstance;

      contextmenu.actions = this.getJoinActions(connectionInfo);
      contextmenu.sourceEvent = event;
   }

   private getJoinActions(connectionInfo: any): AssemblyActionGroup[] {
      const actions: AssemblyActionGroup[] = [];

      actions.push(new AssemblyActionGroup([
         {
            id: () => "physical-view remove-join-condition",
            label: () => "_#(js:Remove Join Condition)",
            icon: () => null,
            enabled: () => true,
            visible: () => this.connectionDeletable(connectionInfo),
            action: () => this.removeJoinCondition(connectionInfo)
         }
      ]));

      return actions;
   }

   /**
    *  Whether connection can be deleted.
    * @param connectionInfo
    */
   private connectionDeletable(connectionInfo: any): boolean {
      const sourceNode = this.nodes[connectionInfo.sourceId];
      const targetNode = this.nodes[connectionInfo.targetId];

      if(sourceNode && sourceNode.node && targetNode && targetNode.node) {
         let sourceId = sourceNode.node.id;
         let targetId = targetNode.node.id;

         if(this.hasBaseJoin(sourceNode.edge.input, sourceId, targetId) ||
            this.hasBaseJoin(sourceNode.edge.output, sourceId, targetId) ||
            this.hasBaseJoin(targetNode.edge.input, sourceId, targetId) ||
            this.hasBaseJoin(targetNode.edge.output, sourceId, targetId))
         {
            return false;
         }
      }

      return true;
   }

   /**
    * Whether have base join.
    * @param conInfos
    * @param checkId
    */
   private hasBaseJoin(conInfos: NodeConnectionInfo[], table1: string, table2: string): boolean {
      if(!conInfos || !table1 || !table2) {
         return false;
      }

      for(let con of conInfos){
         if(!con) {
            continue;
         }

         if((con.id === table1 && con.joinModel && con.joinModel.foreignTable === table2) ||
            (con.id === table2 && con.joinModel && con.joinModel.foreignTable === table1))
         {
            if(con.joinModel.baseJoin) {
               return true;
            }
         }
      }

      return false;
   }

   private removeJoinCondition(connectionInfo: any): void {
      if(!!!connectionInfo) {
         return;
      }

      const sourceId = connectionInfo.sourceId;
      const targetId = connectionInfo.targetId;
      const sourceNode = this.nodes[sourceId];
      const targetNode = this.nodes[targetId];

      const info: TableJoinInfo = {
         runtimeId: this.runtimeId,
         sourceTable: this.isAutoAliasNode(sourceNode) ? sourceNode.node.aliasSource : sourceNode.node.name,
         targetTable: this.isAutoAliasNode(targetNode) ? targetNode.node.aliasSource : targetNode.node.name
      };

      this.http.post(DELETE_JOINS_URI, info).subscribe(() => {
         this.onRefreshPhysicalGraph.emit();
         this.physicalModelService.emitModelChange(true);
         this.onModified.emit(true);
      });
   }

   private deleteNode(sourceId: string) {
      let conns = <any[]>this.jsp.getConnections({target: sourceId});

      for (let conn of conns) {
         this.jsp.deleteConnection(conn);
      }
   }

   private openJoinEditPane(): Observable<string> {
      return this.http.get<string>(OPEN_JOIN_EDIT_PANE_URI
         + Tool.encodeURIComponentExceptSlash(this.runtimeId));
   }

   private refreshAnchors(connection: any): void {
      // hidden all anchors
      this.jsp.selectEndpoints({scope: connection.scope})
         .setVisible(false, true, true);

      // show self anchor
      this.jsp.selectEndpoints({source: connection.sourceId})
         .setVisible(true, true, true);
      this.jsp.unmakeEverySource();
   }

   private setRepaintTimer(): void {
      this.zone.runOutsideAngular(() => {
         if(this.repaintTimeout == null) {
            this.repaintTimeout = setTimeout(() => {
               this.repaintTimeout = null;

               if(this.jsp.isSuspendDrawing()) {
                  this.jsp.setSuspendDrawing(false, true);
               }
            });
         }
      });
   }

   private setContainer(container: any): void {
      this.zone.runOutsideAngular(() => this.jsp.setContainer(container));
      this.dsHandler.container = container;
   }

   private checkJoinCompatibility(sourceTable: GraphNodeModel): void {
      this.jsp.selectEndpoints({scope: JOIN}).setVisible(true, true, true);

      for(const sourceId of Object.keys(this.nodes)) {
         let table = this.nodes[sourceId].node;

         if(!(table.id === sourceTable.id)) {
            return;
         }
      }

      this.physicalModelService.notify({
         type: "warning",
         content: "_#(js:data.physicalview.join.notable)"
      });
   }

   public get graphEndpoints(): Object[] {
      return PHYSICAL_ENDPOINTS;
   }

   /**
    * A graph refresh replaces every GraphModel object, so re-resolve the selection by node
    * id against the new model (keeping a drag in progress, or a pending move, on its tables)
    * and drop the tables the new model no longer has. Builds a new array because dragNodes
    * may be the old model's own graphs array (selectAll()).
    */
   private remapDragNodes(): void {
      if(!this.dragNodes?.length) {
         return;
      }

      const graphs = new Map<string, GraphModel>();
      (this.graphViewModel?.graphs ?? [])
         .filter(graph => !!graph?.node)
         .forEach(graph => graphs.set(graph.node.id, graph));

      this.dragNodes = this.dragNodes
         .map(graph => graphs.get(graph.node.id))
         .filter(graph => !!graph);
   }

   private refreshDragSelection(): void {
      this.jsp.clearDragSelection();
      const elements: string[] = [];
      let changed = false;

      // Match registered nodes by id, not object identity. Nodes register one at a time
      // after a refresh, so a selected node that is not registered yet is kept (tables
      // removed by the refresh were already dropped in remapDragNodes()). Never modify
      // dragNodes in place: it may be the model's own graphs array.
      const selection = this.dragNodes.map(graph => {
         const elemId = this.sourceIds[graph.node.id];
         const registered = elemId != null ? this.nodes[elemId] : null;

         if(!registered) {
            return graph;
         }

         elements.push(elemId);
         changed = changed || registered !== graph;
         return registered;
      });

      if(changed) {
         this.dragNodes = selection;
      }

      this.jsp.addToDragSelection(elements);
   }

   addEndpoint(element: any, endpoint: any): void {
      this.jsp.addEndpoint(element, endpoint).setVisible(false, true, true);
   }

   showEndpoints(params: {element: HTMLElement, [prop: string]: any}): void {
      params.scope = [JOIN];
      const endpoints = this.jsp.selectEndpoints(params);

      endpoints.each(function(endpoint): void {
         if(endpoint.scope === JOIN) {
            endpoint.canvas.title = "_#(js:common.worksheet.graph.join)";
         }
      });

      if(endpoints.length > 0 && !endpoints.get(0).isVisible()) {
         endpoints.setVisible(true, true, true);
      }
   }

   hideEndpoints(params: {element: HTMLElement, [prop: string]: any}): void {
      params.scope = [JOIN];
      const endpoints = this.jsp.selectEndpoints(params);
      endpoints.setVisible(false, true, true);
   }

   /**
    * jsPlumb will setting element id if element without id attribute
    */
   setDraggable(element: any, options: any): void {
      const oldStart = options.start;
      options.start = (params) => {
         this.zone.run(() => {
            this.nodeMoving = true;
         });

         oldStart(params);
         this.dsHandler.addElement({el: params.el});

         if(params.e != null) {
            this.dsHandler.addScrollCallback(() => this.jsp.repaintEverything());
         }
      };

      options.drag = (params: any) => {
         this.zone.run(() => {
            this.nodeMoving = true;
         });

         const event: MouseEvent = params.e;

         if(event != null) {
            this.dsHandler.onDrag(event);
         }
      };

      const oldStop = options.stop;
      options.stop = (params: any) => {
         this.zone.run(() => {
            this.nodeMoving = false;
            this.onModified.emit(true);
         });

         oldStop(params);
         this.dsHandler.reset();
      };

      // Limit the area where graph node can be dragged.
      options.containment = true;

      this.zone.runOutsideAngular(() => this.jsp.draggable(element, options));
   }

   moveNodes(offset: Point): void {
      this.debounceService.debounce("physical-model-graph-move-node", () => {
         this.dragNodes.forEach((graph) => {
            const id = this.sourceIds[graph.node.id];
            const el = this.document.getElementById(id);

            if(el != null) {
               const left = Math.max(graph.bounds.x + offset.x, 0);
               const top = Math.max(graph.bounds.y + offset.y, 0);
               graph.bounds.x = left;
               graph.bounds.y = top;
               const table = this.physicalModelService.getTableName(graph);
               const alias = this.physicalModelService.getAutoAliasName(graph) ?? "";

               let event = new MoveGraphEvent(this.runtimeId, table, alias, graph.bounds);
               const move: GraphNodeMove = {
                  nodeId: graph.node.id,
                  bounds: new Rectangle(left, top, graph.bounds.width, graph.bounds.height)
               };
               this.onNodeMove.emit(move);

               // save position to server
               this.http.put(MOVE_GRAPH_NODE_URI, event)
                  .pipe(finalize(() => {
                     // the same object is emitted again: the pane matches it by identity
                     // to tell whether it is still the node's latest move
                     move.saved = !!move.saved;
                     this.onNodeMove.emit(move);
                  }))
                  .subscribe(() => {
                     move.saved = true;
                     this.onModified.emit(true);
                  });

               this.renderer.setStyle(el, "left", left + "px");
               this.renderer.setStyle(el, "top", top + "px");
            }
         });
      }, 200, null);
   }

   public registerNode(graph: GraphModel, element: any): void {
      let sourceId = element.id;
      this.nodes[sourceId] = graph;
      this.sourceIds[graph.node.id] = sourceId;
      const edge = graph.edge;

      edge.input.forEach(inputInfo => {
         this.connectNode(inputInfo.id, inputInfo.joinModel.foreignTable, inputInfo, edge.input);
      });

      edge.output.forEach(outputInfo => {
         this.connectNode(outputInfo.id, outputInfo.joinModel.foreignTable, outputInfo, edge.output);
      });

      this.refreshDragSelection();
   }

   selectNode(event: MouseEvent, graph: GraphModel) {
      const alreadySelected = this.dragNodes.some(g => g.node.id === graph.node.id);

      if(event.ctrlKey || event.shiftKey) {
         if(alreadySelected) {
            // already part of the selection, nothing to change
            return;
         }

         this.dragNodes.push(graph);
      }
      else if(alreadySelected && this.dragNodes.length === 1) {
         // already the sole selection, nothing to change
         return;
      }
      else {
         // plain click always narrows the selection to just this node, even if it
         // was already part of a stale multi-selection (e.g. synced in from the
         // tree, or left over from a rubber-band/select-all selection)
         this.dragNodes = [graph];
      }

      this.pendingSelfSelectionIds = new Set(this.dragNodes.map(g => g.node.id));
      this.fireSelectedNodesChanged();
      this.refreshDragSelection();
   }

   /**
    * Check the table is auto alias or out going alias from same table.
    * @param table1
    * @param table2
    */
   private isSameTableAutoAlias(table1: GraphModel, table2: GraphModel): boolean {
      if(this.isAutoAliasNode(table1) && this.isAutoAliasNode(table2)) {
         return table1.node.aliasSource === table2.node.aliasSource;
      }
      else if(table1.autoAliasByOutgoing && table2.autoAliasByOutgoing) {
         return table1.outgoingAutoAliasSource === table2.outgoingAutoAliasSource;
      }
      else if(this.isAutoAliasNode(table1) && table2.autoAliasByOutgoing) {
         return table1.node.aliasSource === table2.outgoingAutoAliasSource;
      }
      else if(table1.autoAliasByOutgoing && this.isAutoAliasNode(table2)) {
         return table1.outgoingAutoAliasSource === table2.node.aliasSource;
      }

      return false;
   }

   private fireSelectedNodesChanged(): void {
      this.onNodeSelected.emit(this.dragNodes.filter(node => !!node?.node));
   }

   @HostListener("contextmenu", ["$event"])
   contextMenu(event: MouseEvent): void {
      event.preventDefault();
      event.stopPropagation();

      const options: DropdownOptions = {
         position: {x: event.clientX, y: event.clientY},
         contextmenu: true,
         autoClose: true,
         closeOnOutsideClick: true,
         closeOnWindowResize: true
      };

      const component: ActionsContextmenuComponent =
         this.fixedDropdownService.open(ActionsContextmenuComponent, options).componentInstance;
      component.sourceEvent = event;
      component.actions = this.createActions();
   }

   private createActions(): AssemblyActionGroup[] {
      return [
         new AssemblyActionGroup([
            {
               id: () => "physical-view clear table",
               label: () => "_#(js:Clear Table)",
               icon: () => null,
               enabled: () => this.clearTableEnabled,
               visible: () => true,
               action: () => this.clearTable()
            },
            {
               id: () => "physical-view clear join",
               label: () => "_#(js:Clear Join)",
               icon: () => null,
               enabled: () => this.clearJoinEnabled,
               visible: () => true,
               action: () => this.clearJoin()
            }
         ])
      ];
   }

   get clearTableEnabled(): boolean {
      return this.graphViewModel.graphs.length > 0;
   }

   get clearJoinEnabled(): boolean {
      return this.graphViewModel.graphs
         .some(graph => graph.edge.input.length > 0 || graph.edge.output.length > 0);
   }

   private clearTable(): void {
      this.http.delete(GRAPH_TABLE_URI + Tool.encodeURIComponentExceptSlash(this.runtimeId))
         .subscribe(() => {
         this.onRefreshPhysicalGraph.emit();
         this.physicalModelService.emitModelChange(true);
         this.onModified.emit(true);
      });
   }

   private clearJoin(): void {
      this.http.delete(GRAPH_JOIN_URI + Tool.encodeURIComponentExceptSlash(this.runtimeId))
         .subscribe(() => {
         this.onRefreshPhysicalGraph.emit();
         this.physicalModelService.emitModelChange(true);
         this.onModified.emit(true);
      });
   }

   @HostListener("keydown", ["$event"])
   keydown(event: KeyboardEvent): void {
      if(event.ctrlKey && event.key == "a") {
         event.preventDefault();
         event.stopPropagation();
         this.selectAll();
      }
      else if(event.key == "Delete") {
         event.preventDefault();
         event.stopPropagation();

         this.removeSelectTables();
      }

      // Don't stop propagation anything
   }

   removeSelectTables(): void {
      const tables = [];
      let showConfirm = false;

      this.dragNodes.filter(node => node && !node.baseTable)
          .forEach(node => {
             if(!!node.alias || !!node.sql || node.autoAlias || !!node.node.aliasSource ||
                node.edge.output.length > 0 || node.edge.input.length > 0)
             {
                showConfirm = true;
             }

             tables.push({
                tableName: node.node.tableName,
                fullName: node.autoAlias || node.autoAliasByOutgoing ? node.node.aliasSource :
                    node.node.name
             });
          });

      const removeTableEvent: RemoveGraphTableEvent = {
         runtimeId: this.runtimeId,
         tables
      };

      if(showConfirm) {
         const message: string = "_#(js:data.physicalmodel.confirmRemoveTable)";
         ComponentTool.showConfirmDialog(this.modalService, "_#(js:Warning)", message)
            .then((result) => {
               if("ok" === result) {
                  this.doRemove(removeTableEvent);
               }
            });
      }
      else {
         this.doRemove(removeTableEvent);
      }
   }
   doRemove(event: RemoveGraphTableEvent) {
      this.http.post(GRAPH_REMOVE_TABLES_URI, event).subscribe(() => {
         this.onRefreshPhysicalGraph.emit();
         this.physicalModelService.emitModelChange(true);
         this.onRemoveTable.emit(this.dragNodes);
         this.dragNodes = [];
         this.pendingSelfSelectionIds = null;
         this.fireSelectedNodesChanged();
      });
   }

   selectAll(): void {
      this.dragNodes = this.graphViewModel.graphs;
      this.pendingSelfSelectionIds = new Set(this.dragNodes.map(g => g.node.id));
      this.fireSelectedNodesChanged();
      this.refreshDragSelection();
   }

   onSelectionBox(event: SelectionBoxEvent): void {
      this.dragNodes = this.graphViewModel.graphs.filter((graph) => {
         return new Rectangle(graph.bounds.x, graph.bounds.y,
               graph.bounds.width, graph.bounds.height)
            .intersects(event.box);
      });

      this.pendingSelfSelectionIds = new Set(this.dragNodes.map(g => g.node.id));
      this.fireSelectedNodesChanged();
      this.refreshDragSelection();
   }

   clearSelection(event: MouseEvent): void {
      if(event.target === event.currentTarget && this.dragNodes.length > 0) {
         this.dragNodes = [];
         this.pendingSelfSelectionIds = null;
         this.fireSelectedNodesChanged();
         this.jsp.setSuspendDrawing(false, true);
      }
   }

   /**
    * Whether the node is being dragged now, as the dragged node or as part of the drag
    * selection that moves with it.
    */
   isNodeDragging(graph: GraphModel): boolean {
      return this.nodeMoving && this.dragNodes.some(n => n.node.id === graph.node.id);
   }

   getThumbnailClasses(graph: GraphModel): {[className: string]: boolean} {
      const containsNode = this.dragNodes.some(n => n.node.id === graph.node.id);

      return {
         "ws-assembly-graph-element--selected": containsNode,
         "ws-assembly-graph-element--dimmed": this.nodeMoving && !containsNode
      };
   }

   private connectNode(sourceTableName: string, targetTableName: string,
                       joinInfo: NodeConnectionInfo, joinInfos: NodeConnectionInfo[]): void
   {
      const sourceId = this.sourceIds[sourceTableName];
      const targetId = this.sourceIds[targetTableName];

      if(!!!sourceId || !!!targetId) {
         // if source node or target node has not been registed
         return;
      }

      if(this.jsp.getAllConnections()
         .some(conn => conn.sourceId === sourceId && conn.targetId === targetId
            || conn.sourceId === targetId && conn.targetId === sourceId))
      {
         // has connected
         return;
      }

      if(!joinInfo || !joinInfo.joinModel || !this.isColumnExist(sourceTableName, joinInfo.joinModel.column) ||
         !this.isColumnExist(targetTableName, joinInfo.joinModel.foreignColumn))
      {
         return;
      }

      const sourceNode = this.nodes[sourceId];
      const targetNode = this.nodes[targetId];
      const tooltip = this.getJoinTooltip(sourceId, targetId);

      const overlays = [[
         "Label", {
            // label becomes innerhtml of overlay
            label: this.getJoinOverlayLabel(sourceNode, targetNode, tooltip),
            id: DEPENDENCY_TYPE_OVERLAY_ID,
            cssClass: "physical-graph-type-overlay-container"
         }
      ]];

      const join: ConnectionJoin = { sourceTableName, targetTableName, joinInfos };
      const style = this.getConnectionStyle(sourceId, targetId, join);
      join.styleKey = JSON.stringify(style);
      const connection = {
         source: sourceId,
         target: targetId,
         overlays,
         ...style
      };

      this.connectionJoins[this.getConnectionKey(sourceId, targetId)] = join;
      JSPlumbUtil.setJoinStateClasses(this.jsp.connect(connection), style);
   }

   /**
    * Restyle the existing connections for the current highlightConnections, giving each
    * one the same type and data connectNode would build for it.
    */
   private updateConnectionHighlight(): void {
      if(!this.jsp) {
         return;
      }

      this.jsp.getAllConnections().forEach((conn: any) => {
         const join = this.connectionJoins[this.getConnectionKey(conn.sourceId, conn.targetId)];

         if(!join || !this.nodes[conn.sourceId] || !this.nodes[conn.targetId]) {
            return;
         }

         const style = this.getConnectionStyle(conn.sourceId, conn.targetId, join);
         const styleKey = JSON.stringify(style);

         // setType repaints the connection, so skip the ones whose style is unchanged
         if(styleKey !== join.styleKey) {
            join.styleKey = styleKey;
            conn.setType(style.type, style.data);
            JSPlumbUtil.setJoinStateClasses(conn, style);
         }
      });
   }

   private getConnectionKey(sourceId: string, targetId: string): string {
      return sourceId + ">" + targetId;
   }

   /**
    * The jsPlumb connection type and data for a join connection. The type order matters:
    * jsPlumb merges the types in order, so e.g. a weak join's stroke overrides the
    * highlight color, and a cycle join's red overrides the highlight color.
    */
   private getConnectionStyle(sourceId: string, targetId: string,
                              join: ConnectionJoin): {type: string, data?: any}
   {
      const { sourceTableName, targetTableName, joinInfos } = join;
      const connection: {type: string, data?: any} = {
         type: TYPE_PHYSICAL_GRAPH_CONNECTION
      };

      const sourceNode = this.nodes[sourceId];
      const targetNode = this.nodes[targetId];

      // Highlight Join Connection
      if(this.isHighlight(this.highlightConnections, sourceNode, targetNode)) {
         JSPlumbUtil.makeHighlightJoinConnection(connection);
      }

      const cycle = joinInfos.filter(connInfo => connInfo.id === sourceTableName
               && connInfo.joinModel.foreignTable === targetTableName
            || connInfo.id === targetTableName
               && connInfo.joinModel.foreignTable === sourceTableName)
         .map(connInfo => connInfo.joinModel)
         .some(joinModel => joinModel.cycle);

      if(cycle) {
         JSPlumbUtil.makeCycleJoinConnection(connection);
      }

      const conns = sourceNode.edge.output.filter(outJoin => outJoin.id === sourceTableName
         && outJoin.joinModel.foreignTable === targetTableName);

      // use dash line connect node only some connections is weak
      if(!!conns && conns.length > 0 && conns.some(connInfo => connInfo.joinModel.weak)) {
         JSPlumbUtil.makeWeakJoinConnection(connection);
      }

      // Use double-headed arrow indicates that both nodes are each other's targets:
      // A-->B and B-->A
      if(targetNode.edge.output
         .some((join) => join.joinModel.foreignTable === sourceTableName))
      {
         connection.type += ` ${TYPE_PHYSICAL_GRAPH_REVERSE_ARROW}`;
      }

      return connection;
   }

   private isColumnExist(tableName: string, column: string): boolean {
      if(!this.nodes) {
         return false;
      }

      for(let key of Object.keys(this.nodes)) {
         let node = this.nodes[key];

         if(!!node && !!node.node && node.node.name === tableName) {
            if(!node.cols || node.cols.length == 0) {
               return false;
            }

            for(let col of node.cols) {
               if(!!col && col.name == column) {
                  return true;
               }
            }
         }
      }

      return false;
   }

   private isHighlight(infos: HighlightInfo[], sourceNode: GraphModel,
                       targetNode: GraphModel): boolean
   {
      return infos?.some(info => {
         if(!!!info || !!!info.sourceTable || !!!info.targetTable) {
            return false;
         }

         let sourceNodeName = sourceNode.node.name;
         let targetNodeName = targetNode.node.name;

         if(sourceNode.autoAlias || sourceNode.autoAliasByOutgoing) {
            sourceNodeName = sourceNode.autoAlias ? sourceNode.node.aliasSource :
               sourceNode.node.outgoingAliasSource;
         }

         if(targetNode.autoAlias || targetNode.autoAliasByOutgoing) {
            targetNodeName = targetNode.autoAlias ? targetNode.node.aliasSource :
               targetNode.node.outgoingAliasSource;
         }

         return info.sourceTable === sourceNodeName && info.targetTable === targetNodeName
            || info.targetTable === sourceNodeName && info.sourceTable === targetNodeName;
      });
   }

   private getJoinTooltip(sourceId: string, targetId: string): string {
      const sourceNode: GraphModel = this.nodes[sourceId];
      const targetNode: GraphModel = this.nodes[targetId];
      let tooltip: string = null;
      let singleJoin = "";

      sourceNode.edge.output.map(joinInfo => joinInfo.joinModel).forEach(join => {
         if(join.foreignTable == targetNode.node.name) {
            singleJoin = sourceNode.node.name + "." + join.column
               + " " + joinMap(join.type) + " "
               + targetNode.node.name + "." + join.foreignColumn;
            tooltip = !!tooltip ? tooltip + "\n" + singleJoin : singleJoin;
         }
      });

      targetNode.edge.output.map(joinInfo => joinInfo.joinModel).forEach(join => {
         if(join.foreignTable == sourceNode.node.name) {
            singleJoin = targetNode.node.name + "." + join.column
               + " " + joinMap(join.type) + " "
               + sourceNode.node.name + "." + join.foreignColumn;
            tooltip = !!tooltip ? tooltip + "\n" + singleJoin : singleJoin;
         }
      });

      if(!!tooltip) {
         tooltip = this.convertToHTMLCharacterEntity(tooltip);
      }

      return tooltip;
   }

   private getJoinOverlayLabel(sourceNode: GraphModel, targetNode: GraphModel, tooltip: string): string {
      const cardinalityLabel = this.getJoinCardinalityLabel(sourceNode, targetNode);
      const titleAttr = !!tooltip ? ` title="${tooltip}"` : "";
      const cardinalityHtml = !!cardinalityLabel
         ? `<span class="join-cardinality-label">${cardinalityLabel}</span>`
         : "";

      return `<div class="join-overlay-label"${titleAttr}>
         <div class="join-icon cursor-pointer icon-size-medium"></div>
         ${cardinalityHtml}
      </div>`;
   }

   private getJoinCardinalityLabel(sourceNode: GraphModel, targetNode: GraphModel): string {
      const joinModels = this.getJoinModelsBetweenTables(sourceNode, targetNode);

      if(joinModels.length === 0) {
         return "";
      }

      const firstCardinality = joinModels[0].cardinality;

      if(joinModels.some(join => join.cardinality !== firstCardinality)) {
         return "";
      }

      switch(firstCardinality) {
         case Cardinality.ONE_TO_ONE:
            return "1:1";
         case Cardinality.ONE_TO_MANY:
            return "1:N";
         case Cardinality.MANY_TO_ONE:
            return "N:1";
         case Cardinality.MANY_TO_MANY:
            return "N:N";
         default:
            return "";
      }
   }

   private getJoinModelsBetweenTables(sourceNode: GraphModel, targetNode: GraphModel): JoinModel[] {
      const sourceTableName = sourceNode.node.name;
      const targetTableName = targetNode.node.name;

      return [
         ...sourceNode.edge.output
            .filter(joinInfo => joinInfo.joinModel.foreignTable === targetTableName)
            .map(joinInfo => joinInfo.joinModel),
         ...targetNode.edge.output
            .filter(joinInfo => joinInfo.joinModel.foreignTable === sourceTableName)
            .map(joinInfo => joinInfo.joinModel)
      ];
   }

   /**
    * Encode the ", <, >, ' to html entity.
    * @param str
    */
   private convertToHTMLCharacterEntity(str: string): string {
      let ret: string = "";

      for(let ch of str) {
         if(ch == "<") {
            ch = "&lt;";
         }
         else if(ch == ">") {
            ch = "&gt;";
         }
         else if(ch == "\"") {
            ch = "&quot;";
         }
         else if(ch == "'") {
            ch = "&apos;";
         }

         ret += ch;
      }

      return ret;
   }

   getSelectedNode(currentNode: GraphNodeModel): boolean {
      if(this.dragNodes != null && this.dragNodes.length > 0) {
         return this.dragNodes.some(node => node.node.id === currentNode.id);
      }

      return false;
   }
}

interface ConnectionJoin {
   sourceTableName: string;
   targetTableName: string;
   joinInfos: NodeConnectionInfo[];
   styleKey?: string; // the style the connection has now, see getConnectionStyle
}

/**
 * A node move sent to the server: saved is unset while the request is in flight, then true
 * or false when it completes.
 */
export interface GraphNodeMove {
   nodeId: string;
   bounds: Rectangle;
   saved?: boolean;
}
