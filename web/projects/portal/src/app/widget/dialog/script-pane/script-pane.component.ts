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
   AfterViewChecked,
   AfterViewInit,
   Component,
   ElementRef,
   EventEmitter,
   HostListener,
   Input,
   NgZone,
   OnChanges,
   OnDestroy,
   OnInit,
   Output,
   Renderer2,
   SimpleChanges,
   ViewChild
} from "@angular/core";
import { DataRef } from "../../../common/data/data-ref";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { EditorContext, isDialogRadioSwitch } from "../../../composer/gui/wiz/editor-context";
import { ConnectToClaudeComponent } from "../../../composer/gui/wiz/connect-to-claude.component";
import { FollowFocusService } from "../../../composer/gui/wiz/services/follow-focus.service";
import { WizAvailabilityService } from "../../../composer/gui/wiz/services/wiz-availability.service";
import { FormulaFunctionAnalyzerService } from "./formula-function-analyzer.service";
import { HelpUrlService } from "../../help-link/help-url.service";
import { TreeNodeModel } from "../../tree/tree-node-model";
import { AnalysisResult } from "./analysis-result";
import { CodemirrorHighlightTextInfo } from "../codemirror-highlight-text-info";
import { TreeTool } from "../../../common/util/tree-tool";
import { GuiTool } from "../../../common/util/gui-tool";
import { CodemirrorService } from "../../../../../../shared/util/codemirror/codemirror.service";
import { ScriptSettingsService } from "./script-settings.service";
import { OutOfZoneDirective } from "../../directive/out-of-zone.directive";
import { NgbTooltip } from "@ng-bootstrap/ng-bootstrap";
import { TreeComponent } from "../../tree/tree.component";
import { VirtualScrollTreeComponent } from "../../tree/virtual-scroll-tree/virtual-scroll-tree.component";


const LINT_MARKERS = "CodeMirror-lint-markers";
const DUPLICATE_CLICK_THRESHOLD = 500;

@Component({
    selector: "script-pane",
    templateUrl: "script-pane.component.html",
    styleUrls: ["script-pane.component.scss"],
    imports: [VirtualScrollTreeComponent, TreeComponent, NgbTooltip, OutOfZoneDirective,
       ConnectToClaudeComponent]
})
export class ScriptPane implements AfterViewInit, AfterViewChecked, OnInit, OnDestroy, OnChanges {
   @Input() columnTreeRoot: TreeNodeModel;
   @Input() columnTreeShowMenu: boolean;
   @Input() columnTreeHasMenuFun: (node: TreeNodeModel) => boolean;
   @Input() columnTreeEnabled: boolean = true;
   @Input() functionOperatorShowRoot: boolean = false;
   @Input() functionTreeEnabled: boolean = true;
   @Input() columnShowRoot: boolean = false;
   @Input() grayedOutFields: DataRef[];
   @Input() showTooltip: boolean = false;
   @Input() required: boolean = true;
   @Input() preventEscape = false;
   @Input() fullContainer: boolean;
   @Input() disabled: boolean = false;
   @Input() showOriginalName: boolean = false;
   @Input() propertyDefinitions: any;
   /** Runtime identifier of the sheet this script pane is editing. Scopes an
    *  agent pairing session to this pane's sheet instance. */
   @Input() runtimeId: string;
   /** Socket connection for the runtime sheet, used to mint a pane-scoped
    *  pairing code. */
   @Input() socketConnection: ViewsheetClientService;
   /** Names this pane's script location (e.g. a viewsheet's onInit script,
    *  or a specific assembly's main/onClick script) so a pairing code minted
    *  from here scopes the agent session to just this location. */
   @Input() editorContext?: EditorContext;
   @Output() expressionChange: EventEmitter<any> = new EventEmitter<any>();
   @Output() analysisResultsChange = new EventEmitter<AnalysisResult[]>();
   @Output() onContextmenu = new EventEmitter<[MouseEvent | any, TreeNodeModel, TreeNodeModel[]]>();
   @ViewChild("scriptEditor") scriptEditor: ElementRef;
   @ViewChild("scriptEditorContainer") scriptEditorContainer: ElementRef;
   /** Present only while [runtimeId] and [socketConnection] are both set (see the template's
    *  guarding @if) -- absent otherwise, e.g. this pane has no runtime to pair against. */
   @ViewChild(ConnectToClaudeComponent) connectToClaude?: ConnectToClaudeComponent;

   private _expression: string;
   private codemirrorInstance: any;
   private _sql: boolean = false;
   private ternServer: any;
   private initialized = false;
   private viewChecked = false;
   private _scriptDefinitions: any;
   private cancelAutocomplete: () => any;
   private init: boolean = true;
   private cursorTopLoaded = false;
   private cursorPositionApplied = false;
   private returnToken = false; // return without function
   private functionOperatorRoot: TreeNodeModel;
   private _functionTreeRoot: TreeNodeModel;
   private _operatorTreeRoot: TreeNodeModel;
   private _analysisResults: AnalysisResult[] = [];
   private cursorTop: boolean = false;
   private lastClickedNode: TreeNodeModel = null;
   private lastClickedTime: number = 0;
   @Input() showHelp: boolean = true;
   helpURL = "";
   needUseVirtualScroll: boolean = true;
   /** Whether this pane's own `pushFocus` call actually took effect (Follow Focus was enabled
    *  for this runtime at the time this pane opened). Only set when true so `ngOnDestroy` knows
    *  it owes a matching `popFocus` -- a pane that never pushed, because Follow Focus was off
    *  when it opened, must not send a spurious pop when it closes. */
   private followFocusPushed = false;

   /**
    * The exact `editorContext` value this pane actually pushed in `ngOnInit`, captured once and
    * reused in `ngOnDestroy` -- NOT re-read live from `this.editorContext` at pop time.
    *
    * `editorContext` is an `@Input()` bound from `ViewsheetScriptPane.editorContext`, a getter
    * derived from `initScriptVisible`, a flag the user flips via the onInit/onRefresh radio
    * buttons on the SAME persistent `<script-pane>` instance (no `*ngIf` recreation). So opening
    * this pane on the onInit tab, switching to onRefresh, then closing pushes `viewsheetOnInit`
    * but would pop `viewsheetOnLoad` if `ngOnDestroy` re-read the live input -- tripping
    * `FollowFocusService.popFocus`'s stack-integrity check for entirely normal tab-switching.
    * Same `mintedEditorContext` pattern `ConnectToClaudeComponent` already uses for the identical
    * live-getter-at-a-later-time hazard.
    */
   private pushedEditorContext: EditorContext | null = null;

   @Input()
   set expression(value: string) {
      this._expression = value;

      if(this.codemirrorInstance && this.codemirrorInstance.getValue() !== value) {
         const pos = this.codemirrorInstance.getCursor("from");
         this.codemirrorInstance.setValue(value || "");
         this.codemirrorInstance.setCursor(pos);
      }

      this.triggerSyntaxAnalyzer();
   }

   get expression(): string {
      return this._expression;
   }

   get analysisResults(): AnalysisResult[] {
      return this._analysisResults;
   }

   @Input()
   set functionTreeRoot(functionTreeRoot: TreeNodeModel) {
      this.functionOperatorRoot = null;
      this.init = true;
      this._functionTreeRoot = functionTreeRoot;
   }

   get functionTreeRoot(): TreeNodeModel {
      return this._functionTreeRoot;
   }

   @Input()
   set operatorTreeRoot(operatorTreeRoot: TreeNodeModel) {
      this.functionOperatorRoot = null;
      this.init = true;
      this._operatorTreeRoot = operatorTreeRoot;
   }

   get operatorTreeRoot(): TreeNodeModel {
      return this._operatorTreeRoot;
   }

   get expressionMissing(): boolean {
      return this.required && (!this.expression || this.expression.trim() === "");
   }

   get returnError(): boolean {
      return !!this._expression && this.returnToken;
   }

   @Input()
   set scriptDefinitions(value: any) {
      this._scriptDefinitions = value;

      if(this.initialized) {
         this.destroyCodeMirror();
         this.initCodeMirror();
      }
   }

   get scriptDefinitions(): any {
      return this._scriptDefinitions;
   }

   @Input()
   set cursor(cursor: { line: number, ch: number }) {
      if(this.codemirrorInstance) {
         this.codemirrorInstance.setCursor(cursor.line, cursor.ch);
      }
   }

   @Input() set sql(sql: boolean) {
      this._sql = sql;

      if(this.initialized) {
         this.destroyCodeMirror();
         this.initCodeMirror();
      }
   }

   get sql(): boolean {
      return this._sql;
   }

   // combined function/operator tree
   get functionOperatorTreeRoot(): TreeNodeModel {
      if(this.functionTreeRoot && this.operatorTreeRoot) {
         if(this.init) {
            this.functionTreeRoot.expanded = this.operatorTreeRoot.expanded = false;
            this.init = false;
         }

         if(this.functionOperatorRoot == null) {
            this.functionOperatorRoot = {
               label: "_#(js:root)",
               children: [...(this.sql ? [this.functionTreeRoot] : this.functionTreeRoot.children),
                  this.operatorTreeRoot]
            };
         }

         return this.functionOperatorRoot;
      }

      return this.functionTreeRoot ? this.functionTreeRoot : this.operatorTreeRoot || {};
   }

   constructor(private codemirrorService: CodemirrorService, private zone: NgZone,
               private analyzerService: FormulaFunctionAnalyzerService,
               private helpService: HelpUrlService,
               private scriptSettingsService: ScriptSettingsService,
               private renderer: Renderer2, private host: ElementRef,
               private followFocusService: FollowFocusService,
               private wizAvailability?: WizAvailabilityService)
   {
   }

   /** Connect to Claude needs a server with the wiz service (wiz migration D34) and pairing on. */
   get pairingOffered(): boolean {
      return !!this.wizAvailability?.pairingOffered;
   }

   ngOnInit(): void {
      if(this.showHelp) {
         this.helpService.getScriptHelpUrl().subscribe((url) => this.helpURL = url);
      }
      this.scriptSettingsService.isCursorTop().subscribe((val) => {
         this.cursorTop = val;

         if(val && this.codemirrorInstance) {
            this.codemirrorInstance.setCursor({line: 0, ch: 0});
         }
         this.cursorTopLoaded = true;
         this.applyCursorPosition();
      });

      // Follow Focus (separate from, and in addition to, the ConnectToClaudeComponent#detach()
      // call in ngOnDestroy below): if the human has opted in, this pane opening pushes an
      // already-live session's target here for the duration this pane is open. A no-op when
      // Follow Focus is off, or when this pane has no runtime/socket/location to push to.
      if(this.runtimeId && this.socketConnection && this.editorContext) {
         // Read ONCE, here, and carry this exact value through to ngOnDestroy -- see
         // pushedEditorContext's doc. The live this.editorContext getter can disagree with this
         // by the time the pane closes.
         const pushedContext = this.editorContext;
         this.followFocusPushed = this.followFocusService.pushFocus(
            this.runtimeId, this.socketConnection, pushedContext);

         if(this.followFocusPushed) {
            this.pushedEditorContext = pushedContext;
         }
      }
   }

   ngOnChanges(changes: SimpleChanges): void {
      // The radio of a dialog that hosts two scripts moved the pane's location: a session Follow
      // Focus pushed here follows it, and the pane's own pop must match what it pushed now.
      if(changes["editorContext"] && this.followFocusPushed &&
         isDialogRadioSwitch(this.pushedEditorContext, this.editorContext))
      {
         const switchedTo = this.editorContext;
         this.followFocusService.switchPane(
            this.runtimeId, this.socketConnection, this.pushedEditorContext, switchedTo);
         this.pushedEditorContext = switchedTo;
      }

      if(this.columnTreeRoot && this.initialized) {
         this.needUseVirtualScroll = TreeTool.needUseVirtualScroll(this.columnTreeRoot);
      }

      if(changes["disabled"] && this.codemirrorInstance) {
         this.codemirrorInstance.setOption("readOnly", this.disabled);
      }
   }

   ngAfterViewInit(): void {
      this.initCodeMirror();

      if(!this.isEditorElementDisplayed()) {
         // created with display:none, need to refresh the code mirror instance when displayed
         setTimeout(() => this.codemirrorInstance.refresh(), 0);
      }
      this.initialized = true;
      this.needUseVirtualScroll = TreeTool.needUseVirtualScroll(this.columnTreeRoot);
   }

   ngAfterViewChecked(): void {
      // if codemirror is refresh when the tab is not visible, sometimes the text won't
      // be visible until clicked. refresh() again to ensure it's shown
      if(!this.viewChecked) {
         this.zone.runOutsideAngular(() => {
            setTimeout(() => {
               if(this.isEditorElementDisplayed()) {
                  this.viewChecked = true;

                  if(this.codemirrorInstance != null) {
                     this.codemirrorInstance.refresh();
                  }
               }
            }, 0);
         });
      }
      else if(!this.isEditorElementDisplayed()) {
         this.viewChecked = false;
      }
   }

   ngOnDestroy(): void {
      this.destroyCodeMirror();
      // A pane session dies with its editor: ends any agent-pairing session paired from this
      // pane's exact editorContext, so cancelling/closing this pane doesn't leave a live write
      // handle behind. No-op when this pane never showed a Connect-to-Claude control, or when
      // it did but editorContext is a whole-sheet (null) mint.
      this.connectToClaude?.detach();

      // Follow Focus's pop is a distinct signal from detach() above, not a replacement for it:
      // detach ends a session THIS pane itself minted; pop restores an already-live session's
      // target to whatever enclosing scope it had before this pane pushed it here. Only fires
      // when ngOnInit's pushFocus actually took effect -- a pane that opened with Follow Focus
      // off owes no pop.
      if(this.followFocusPushed) {
         // pushedEditorContext, not the live this.editorContext -- see its doc.
         this.followFocusService.popFocus(
            this.runtimeId, this.socketConnection, this.pushedEditorContext);
      }
   }

   private isEditorElementDisplayed(): boolean {
      const clientRects = this.scriptEditorContainer.nativeElement.getClientRects();
      return !!clientRects && clientRects.length > 0 && !!clientRects[0];
   }

   private initCodeMirror(): void {
      this.zone.runOutsideAngular(() => {
         const config: any = {
            lineNumbers: true,
            lineWrapping: true,
            mode: this.sql ? "text/x-sql" : "javascript",
            extraKeys: {
               "Ctrl-Space": "autocomplete",
               "Alt-/": "autocomplete",
               "Ctrl-/": "toggleComment"
            },
            foldGutter: true,
            gutters: [
               "CodeMirror-linenumbers",
               "CodeMirror-foldgutter",
               LINT_MARKERS
            ],
            matchBrackets: true,
            theme: "inetsoft",
            readOnly: this.disabled,
            lint: true
         };

         if(this.sql) {
            config.hintOptions = {
               completeSingle: false
            };
            config.extraKeys = {
               "Ctrl-Space": "autocomplete",
               "Alt-/": "autocomplete",
               "Ctrl-/": "toggleComment"
            };
         }
         else {
            config.hintOptions = {
               completeSingle: false
            };
            config.extraKeys = {
               "Ctrl-O": (cm) => this.ternServer?.showDocs(cm, cm.getCursor()),
               "Ctrl-Space": (cm) => this.ternServer?.complete(cm),
               "Alt-/": (cm) => this.ternServer?.complete(cm),
               "Ctrl-/": "toggleComment"
            };

            const defs = this.codemirrorService.getEcmaScriptDefs();

            if(defs) {
               delete (defs[0]["Date"]["prototype"]).toJSON;

               if(this.scriptDefinitions) {
                  defs.push(this.scriptDefinitions);
               }

               this.ternServer = this.codemirrorService.createTernServer({
                  defs: defs,
                  useWorker: false,
                  queryOptions: {completions: {guess: false}}
               });

               this.ternServer.options.typeTip = this.docTooltip;
               this.ternServer.options.hintDelay = 17000;
            }
         }

         this.codemirrorInstance = this.codemirrorService.createCodeMirrorInstance(
            this.scriptEditor.nativeElement, config);

         if(this._expression) {
            this.codemirrorInstance.setValue(this._expression);
         }

         this.codemirrorInstance.focus();
         this.applyCursorPosition();

         this.renderAnalysisResults();

         this.codemirrorInstance.on("change", (doc, obj) => {
            this.zone.run(() => {
               this.expressionChange.emit({
                  expression: this.codemirrorInstance.getValue(),
                  selection: obj
               });
               this.returnToken =
                  this.codemirrorService.hasToken(this.codemirrorInstance, "keyword", "return") &&
                  !this.codemirrorService.hasToken(this.codemirrorInstance, "keyword", "function");
            });
         });

         this.returnToken =
            this.codemirrorService.hasToken(this.codemirrorInstance, "keyword", "return") &&
            !this.codemirrorService.hasToken(this.codemirrorInstance, "keyword", "function");

         if(!this.sql) {
            this.codemirrorInstance.on(
               "cursorActivity", (cm) => this.ternServer?.updateArgHints(cm));
         }

         this.codemirrorInstance.on("inputRead", (cm, changeObj) => {
            if(changeObj.origin == "paste" || changeObj.origin == "cut") {
               return;
            }

            const newText = changeObj.text;

            if(newText.length == 1 && !newText[0].trim()) {
               return;
            }

            if(newText == ")" || newText == "]" || newText == "}") {
               return;
            }

            if(this.sql) {
               this.delayAutocomplete(() => cm.showHint({completeSingle: false}));
            }
            else {
               if(changeObj.origin === "+input" &&
                  changeObj.text.length === 1 && changeObj.text[0] === ".")
               {
                  if(this.cancelAutocomplete) {
                     this.cancelAutocomplete();
                     this.cancelAutocomplete = null;
                  }

                  this.ternServer?.complete(cm);
                  const completion = cm.state.completionActive;

                  if(!completion) {
                     return;
                  }

                  const pick = completion.pick;
                  const select = completion.select;
                  completion.pick = function(data, i) {
                     const str: string = data.list[i].text;
                     pick.apply(completion, [data, i]);

                     const fromLine = data.from.line;
                     const toLine = data.to.line;
                     const fromCh = data.from.ch;
                     const toCh = data.to.ch;

                     // if autocomplete a field as ['fieldname'], need to remove the
                     // dot before ['fieldname'] (45387).
                     if(str.startsWith("[") && str.endsWith("]") &&
                        fromLine == toLine && fromCh == toCh)
                     {
                        cm.replaceRange("", {line: fromLine, ch: fromCh - 1},
                                        {line: fromLine, ch: fromCh});
                     }
                  };
               }
               else {
                  this.delayAutocomplete(() => {
                     this.ternServer?.complete(cm);
                  });
               }
            }
         });
      });
   }

   private docTooltip(data): any {
      let tip1 = document.createElement("span");
      let tip2 = document.createElement("strong");
      tip2.appendChild(document.createTextNode(data.type || "not found"));

      if (data.url) {
         let tip3 = document.createElement("a");
         const link = document.createTextNode("[View Function Help]\n");
         tip3.appendChild(link);
         tip3.style.color = "Blue";
         tip3.style.textDecoration = "underline";

         tip1.appendChild(document.createTextNode(" "));
         let child = tip1.appendChild(tip3);
         child.href = data.url;
         child.target = "_blank";
      }

      tip1.appendChild(tip2);

      return tip1;
   }

   private applyCursorPosition(): void {
      if(!this.codemirrorInstance || !this.cursorTopLoaded || this.cursorPositionApplied) {
         return;
      }

      this.cursorPositionApplied = true;

      if(this.cursorTop) {
         this.codemirrorInstance.setCursor({
            line: 0,
            ch: 0
         });
      }
      else {
         this.codemirrorInstance.setCursor({
            line: this.codemirrorInstance.lineCount(),
            ch: this.codemirrorInstance.getLine(this.codemirrorInstance.lastLine()).length
         });
      }
   }

   private triggerSyntaxAnalyzer(): void {
      let analysisResults = this.analyzerService.syntaxAnalysis(
         this._expression, this.functionTreeRoot);
      this.setAnalysisResults(analysisResults);
   }

   private setAnalysisResults(analysisResults: AnalysisResult[]): void {
      // clear old
      this._analysisResults
         ?.filter((result) => result instanceof CodemirrorHighlightTextInfo)
         .map((analysisResult) => (<CodemirrorHighlightTextInfo> analysisResult))
         .forEach(analysisResult =>
         {
            analysisResult.textMarker?.clear();
         });

      this.codemirrorInstance?.doc?.clearGutter(LINT_MARKERS);

      this._analysisResults = analysisResults;
      this.analysisResultsChange.emit(this._analysisResults);

      // render new
      this.renderAnalysisResults();
   }

   private renderAnalysisResults(): void {
      if(!!this.codemirrorInstance?.doc) {
         this.codemirrorInstance.operation(() => {
            const doc = this.codemirrorInstance.doc;

            this.analysisResults
               ?.filter((result) => result instanceof CodemirrorHighlightTextInfo)
               .map((analysisResult) => (<CodemirrorHighlightTextInfo> analysisResult))
               .forEach(highlightTextInfo => {
               const error = highlightTextInfo.msg;

               highlightTextInfo.textMarker = doc.markText(
                  highlightTextInfo.from, highlightTextInfo.to, {
                     className: "alert-danger cm-error",
                     attributes: {
                        title: error
                     }
                  });

               let marker = document.createElement("div");
               let icon = marker.appendChild(document.createElement("span"));
               icon.className = "cm-error close-circle-icon icon-size-small0";
               marker.setAttribute("title", error);

               doc.setGutterMarker(highlightTextInfo.from.line, LINT_MARKERS, marker);
            });
         });
      }
   }

   private destroyCodeMirror(): void {
      if(this.cancelAutocomplete) {
         this.cancelAutocomplete();
         this.cancelAutocomplete = null;
      }

      if(this.ternServer) {
         this.ternServer.destroy();
         this.ternServer = null;
      }

      if(this.codemirrorInstance) {
         this.codemirrorInstance.toTextArea();
         this.codemirrorInstance = null;
      }
   }

   private delayAutocomplete(fn: () => any): void {
      if(this.cancelAutocomplete) {
         this.cancelAutocomplete();
         this.cancelAutocomplete = null;
      }

      const delay = this.ternServer && this.ternServer.options.hintDelay
         ? this.ternServer.options.hintDelay : 1700;
      const listener = () => {
         if(this.cancelAutocomplete) {
            this.cancelAutocomplete();
         }
      };
      const callbacks = [];

      const timeout = setTimeout(() => {
         this.codemirrorInstance.off("cursorActivity", listener);
         this.codemirrorInstance.off("blur", listener);
         this.codemirrorInstance.off("scroll", listener);
         this.codemirrorInstance.off("setDoc", listener);
         callbacks.forEach((cb) => cb());
         this.cancelAutocomplete = null;
         fn();
      }, delay);

      this.cancelAutocomplete = () => {
         clearTimeout(timeout);
         this.codemirrorInstance.off("cursorActivity", listener);
         this.codemirrorInstance.off("blur", listener);
         this.codemirrorInstance.off("scroll", listener);
         this.codemirrorInstance.off("setDoc", listener);
         callbacks.forEach((cb) => cb());
         this.cancelAutocomplete = null;
      };

      this.codemirrorInstance.on("cursorActivity", listener);
      this.codemirrorInstance.on("blur", listener);
      this.codemirrorInstance.on("scroll", listener);
      this.codemirrorInstance.on("setDoc", listener);
      callbacks.push(this.renderer.listen(this.host.nativeElement, "mousemove", listener));
      callbacks.push(this.renderer.listen(this.host.nativeElement, "mouseout", listener));
   }

   @HostListener("keyup.esc", ["$event"])
   onKeyUp($event: KeyboardEvent): void {
      if(this.preventEscape) {
         $event.preventDefault();
         $event.stopPropagation();
      }
   }

   itemClicked(node: TreeNodeModel, target: string): void {
      // tree selection fires on mousedown, so a double-click (two mousedowns) on the
      // same leaf reaches here twice and would insert the field text twice.
      // Collapse those into a single insertion.
      const now = Date.now();

      if(node === this.lastClickedNode &&
         now - this.lastClickedTime < DUPLICATE_CLICK_THRESHOLD)
      {
         this.lastClickedTime = now;
         return;
      }

      this.lastClickedNode = node;
      this.lastClickedTime = now;

      // make sure focus is on text area
      setTimeout(() => this.codemirrorInstance.focus(), 200);

      this.expressionChange.emit({
         target,
         node,
         expression: this.codemirrorInstance.getValue(),
         selection: {
            from: this.codemirrorInstance.getCursor("from"),
            to: this.codemirrorInstance.getCursor("to")
         }
      });
   }

   /**
    * Method for determining the css class of the tree.
    */
   getCSSIcon(node: any): string {
      let css: string = "";

      if(node.data && node.data.data == "New Aggregate") {
         css += "summary-icon";
      }
      else if(node.data && node.data.useragg == "true") {
         css += "summary-icon";
      }
      else if(node.data && node.data.useragg == "false") {
         css += "summary-icon";
      }
      else if(node.data && node.data.name == "LOGIC_MODEL") {
         css += "db-model-icon";
      }
      else if(node.data && (node.data.isTable == "true" || node.type == "entity" ||
         node.data.name == "TABLE" || node.data.name == "PHYSICAL_TABLE"))
      {
         css += "data-table-icon";
      }
      else if(node.data && (node.data.isField == "true" || node.data.type == "column") ||
         node.type === "field" || node.data && node.data.name == "COLUMN" ||
         node.data && node.data.name == "DATE_COLUMN")
      {
         css += GuiTool.getDataTypeIconClass(node.data?.dataType) ||
            (node.data?.name == "DATE_COLUMN" ? "date-field-icon" : "column-icon");
      }
      else if(node.leaf && typeof node.data === "string" &&
         ["+", "-", "*", "/", "<", "<=", ">", ">=", "=", "<>"].includes(node.data))
      {
         css += "formula-icon";
      }
      else if(node.children && node.children.length > 0) {
         if(node.expanded) {
            css += "folder-open-icon";
         }
         else {
            css += "folder-icon";
         }
      }

      return css;
   }

   public static insertText(expression: string, value: string, selection: any): string {
      let lines = expression.split(/\r?\n/);
      let line = lines[selection.from.line];

      if(selection.from.line == selection.to.line) {
         line = line.substring(0, selection.from.ch) + line.substring(selection.to.ch);
         lines[selection.from.line] = line;
      }
      else {
         lines[selection.from.line] = line.substring(0, selection.from.ch);

         line = lines[selection.to.line];

         if(selection.to.ch < line.length) {
            lines[selection.from.line] += line.substring(selection.to.ch);
         }

         lines.splice(selection.from.line + 1, selection.to.line - selection.from.line);
      }

      line = lines[selection.from.line];
      line = line.substring(0, selection.from.ch) + value +
         line.substring(selection.from.ch);
      lines[selection.from.line] = line;
      return lines.join("\n");
   }

   isGrayedOutField(evt: any): boolean {
      let grayedFields = this.grayedOutFields;
      let name: string = null;

      if(evt && evt.data && evt.data.data) {
         name = evt.data.data.replace(":", ".");
      }

      if(name == null) {
         return false;
      }

      for(let i = 0; grayedFields && i < grayedFields.length; i++) {
         if(name == grayedFields[i] || name == grayedFields[i].name) {
            return true;
         }
      }

      return false;
   }

   blockKeys(event: KeyboardEvent): void {
      switch(event.keyCode) {
      case 46: // Delete key
         event.stopPropagation();
         break;
      case 67: // copy
      case 86: // paste
      case 88: // cut
      case 68: // remove
         if(event.ctrlKey) {
            event.stopPropagation();
         }
      }
   }

   // enable browser context menu to support copy/paste from popup menu
   rightClick(event: Event) {
      event.stopPropagation();
      return true;
   }
}
