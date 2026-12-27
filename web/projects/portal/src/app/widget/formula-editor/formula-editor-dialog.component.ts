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
   Component,
   ElementRef,
   EventEmitter,
   Input, OnDestroy,
   OnInit,
   Output,
   Renderer2,
   TemplateRef,
   ViewChild
} from "@angular/core";
import { UntypedFormControl, UntypedFormGroup, Validators, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { AssemblyActionGroup } from "../../common/action/assembly-action-group";
import { AggregateRef } from "../../common/data/aggregate-ref";
import { AttributeRef } from "../../common/data/attribute-ref";
import { ConditionOperation } from "../../common/data/condition/condition-operation";
import { ExpressionType } from "../../common/data/condition/expression-type";
import { DataRef } from "../../common/data/data-ref";
import { FormulaType } from "../../common/data/formula-type";
import { XSchema } from "../../common/data/xschema";
import { Tool } from "../../../../../shared/util/tool";
import { GuiTool } from "../../common/util/gui-tool";
import { AnalysisResult } from "../dialog/script-pane/analysis-result";
import { NewAggrDialogModel } from "../dialog/new-aggr-dialog/new-aggr-dialog-model";
import { ScriptPane } from "../dialog/script-pane/script-pane.component";
import { FormValidators } from "../../../../../shared/util/form-validators";
import { ActionsContextmenuComponent } from "../fixed-dropdown/actions-contextmenu.component";
import { DropdownOptions } from "../fixed-dropdown/dropdown-options";
import { FixedDropdownService } from "../fixed-dropdown/fixed-dropdown.service";
import { CustomSelectOption, CustomSelectComponent } from "../custom-select/custom-select.component";
import { TreeNodeModel } from "../tree/tree-node-model";
import { FormulaEditorDialogModel } from "./formula-editor-dialog-model";
import { FormulaEditorService } from "./formula-editor.service";
import { ScriptTreeNodeData } from "./script-tree-node-data";
import { ComponentTool } from "../../common/util/component-tool";
import { AggregateFormula } from "../../binding/util/aggregate-formula";
import { BaseResizeableDialogComponent } from "../../vsobjects/dialog/base-resizeable-dialog.component";
import { FormulaField } from "../../common/data/formula-field";
import { Subscription } from "rxjs";
import { DynamicDate } from "../../portal/schedule/schedule-task-editor/dynamic-date";
import { NewAggrDialog } from "../dialog/new-aggr-dialog/new-aggr-dialog.component";
import { InputTrimDirective } from "../directive/input-trim.directive";

import { BlockMouseDirective } from "../mouse-event/block-mouse.directive";
import { ModalHeaderComponent } from "../modal-header/modal-header.component";
import { ViewsheetClientService, ViewsheetCommandMessage } from "../../common/viewsheet-client";
import { EditorContext, VSConditionPairingScope, vsConditionValueName } from "../../composer/gui/wiz/editor-context";
import { ConnectToClaudeComponent } from "../../composer/gui/wiz/connect-to-claude.component";
import { FollowFocusService } from "../../composer/gui/wiz/services/follow-focus.service";
import { WizAvailabilityService } from "../../composer/gui/wiz/services/wiz-availability.service";
import { matchesAgentScriptRefresh, shouldApplyAgentScriptPush } from "../../composer/gui/wiz/agent-script-refresh";
import { RefreshAgentScriptCommand } from "../../vsobjects/command/refresh-agent-script-command";

const DATE_PARTS: any[] = [
   { label: "_#(js:Year)", data: "year" },
   { label: "_#(js:QuarterOfYear)", data: "quarter" },
   { label: "_#(js:MonthOfYear)", data: "month" },
   { label: "_#(js:DayOfMonth)", data: "day" },
   { label: "_#(js:DayOfWeek)", data: "weekday" }];

const TIME_PARTS: any[] = [
   { label: "_#(js:HourOfDay)", data: "hour" },
   { label: "_#(js:MinuteOfHour)", data: "minute" },
   { label: "_#(js:SecondOfMinute)", data: "second" }];

const DATE_TIME_PARTS: any[] = [
   { label: "_#(js:Year)", data: "year" },
   { label: "_#(js:QuarterOfYear)", data: "quarter" },
   { label: "_#(js:MonthOfYear)", data: "month" },
   { label: "_#(js:DayOfMonth)", data: "day" },
   { label: "_#(js:DayOfWeek)", data: "weekday" },
   { label: "_#(js:HourOfDay)", data: "hour" },
   { label: "_#(js:MinuteOfHour)", data: "minute" },
   { label: "_#(js:SecondOfMinute)", data: "second" }];

@Component({
    selector: "formula-editor-dialog",
    templateUrl: "formula-editor-dialog.component.html",
    styleUrls: ["formula-editor-dialog.component.scss"],
    imports: [ModalHeaderComponent, BlockMouseDirective, FormsModule, ReactiveFormsModule, InputTrimDirective, ScriptPane, NewAggrDialog, CustomSelectComponent, ConnectToClaudeComponent]
})
export class FormulaEditorDialog extends BaseResizeableDialogComponent implements
   OnInit, OnDestroy, AfterViewInit
{
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() expression: string;
   @Input() formulaType: any;
   @Input() formulaName: string;
   @Input() dataType: string;
   @Input() dynamicDates: TreeNodeModel = null;

   @Input() set columnTreeRoot(columnRoot: TreeNodeModel) {
      this._columnTreeRoot = columnRoot;
      this.originalColumnTreeRoot = columnRoot;
   }

   get columnTreeRoot(): TreeNodeModel {
      return this._columnTreeRoot;
   }

   @Input() vsId: string;
   @Input() isCube: boolean = false;
   @Input() assemblyName: string;
   @Input() isVSContext: boolean = true;
   @Input() isHighlight: boolean = false;
   @Input() isCalcTable: boolean = false;
   /** The single selected cell a calc-table (Freehand) dialog is editing, as row/col. Mints
    *  a pairing code scoped to that one cell. Unset when more than one cell is selected, which
    *  hides the Connect button: a cell grant cannot honestly cover a multi-cell edit. */
   @Input() contextCell: {row: number, col: number} = null;

   /** Runtime identifier of the sheet hosting the expression this dialog is
    *  editing. Scopes an agent pairing session to this expression's sheet
    *  instance rather than the whole sheet. */
   @Input() runtimeId: string;
   /** Socket connection for the runtime sheet, used to mint a pane-scoped
    *  pairing code. */
   @Input() socketConnection: ViewsheetClientService;
   /** The table this expression belongs to, for editorContext's `assembly` field only.
    *  A separate input from `assemblyName` on purpose: `assemblyName` already feeds
    *  populateColumnTree/populateScriptDefinitions HTTP calls (see below), and several
    *  callers of this dialog (e.g. editing a worksheet column's formula, or creating a
    *  viewsheet calc field) know the owning table but never set `assemblyName` today —
    *  repurposing it would change those existing HTTP call parameters. editorContext
    *  prefers this field and falls back to `assemblyName` when it is absent. */
   @Input() contextTable?: string;
   /** The property of a dynamic value (a dynamic-combo-box in Expression mode) this dialog is
    *  editing: the `name` of a "dynamicValue" pairing target, on `contextTable ?? assemblyName`.
    *  Without it a dynamic value has no pairing target and the button stays hidden. */
   @Input() dynamicProperty?: string;
   /** The exact pairing target of a host that knows its own location (a hyperlink region, a
    *  worksheet variable default). It wins over every flag above: `deriveEditorContext` returns
    *  it as is, so a host never depends on the flag combination that happens to select its kind. */
   @Input() pairingContext?: EditorContext | null;

   @Input() availableFields: DataRef[];
   @Input() availableCells: string[];
   @Input() columns: DataRef[] = [];
   @Input() sqlMergeable: boolean = true;

   @Input() submitCallback: (_?: FormulaEditorDialogModel) => Promise<boolean> =
      () => Promise.resolve(true);

   @Input() nameVisible: boolean = true;
   @Input() returnTypeVisible: boolean = true;
   @Input() columnTreeEnabled: boolean = true;
   @Input() functionTreeEnabled: boolean = true;
   @Input() isCondition: boolean = false;
   /** The condition's own comparison operator, for `editorContext` only -- this dialog
    *  otherwise never needs to know it. Distinguishes `worksheetConditionValue` (single-value
    *  operators, where this pane genuinely edits "the value") from every other operator, which
    *  has no single value slot this pane could safely mean -- see
    *  `ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE`'s javadoc. Negation/equal-inclusive
    *  (`!=` vs `=`, `<=` vs `<`) don't change the value COUNT, so the raw `ConditionOperation`
    *  enum is enough to classify this without needing the resolved symbol string the server
    *  uses. For a viewsheet condition (`vsConditionValue`) it only has to tell "has a value
    *  slot" from NULL/NOT_NULL, which have none. Absent means neither check passes. */
   @Input() conditionOperation?: ConditionOperation;
   /** Which viewsheet condition list this dialog's value belongs to, for `vsConditionValue`:
    *  the owning assembly and the highlight name (null for the filter). Unset outside the
    *  viewsheet Conditions/Highlight dialogs, which hides the Connect button for a
    *  viewsheet-hosted condition -- there is then no scope to pair to. */
   @Input() vsConditionScope?: VSConditionPairingScope;

   @Input() grayedOutFields: DataRef[];
   @Input() userAggNames: string[] = [];
   @Input() selfVisible: boolean = true;
   @Input() checkDuplicatesInColumnTree: boolean = true;

   // input for create and edit calc field
   @Input() isCalc: boolean = false;
   @Input() createCalcField: boolean = false;
   /**
    * True only when this dialog is authoring a brand-new calc field (opened via
    * `VsBindingTreeActions.openCalculationDialog()`) rather than editing an existing one --
    * unlike `createCalcField` above, which is set `true` on the edit path too and is not a
    * reliable create-vs-edit signal. Threaded into `deriveEditorContext()`'s `calcField` case
    * as `pending`, so mint validation can accept the pre-assigned name (e.g. "CalcField1")
    * this dialog opens with, which intentionally does not exist on the runtime yet.
    */
   @Input() isNewCalcField: boolean = false;
   /**
    * True only when the worksheet Create Expression dialog is authoring a brand-new expression
    * column rather than editing one. Threaded into `deriveEditorContext()`'s `worksheetExpression`
    * case as `pending`, so mint validation accepts the pre-assigned name (e.g. "Expression1"),
    * which intentionally does not exist on the worksheet until the user clicks OK.
    */
   @Input() isNewExpression: boolean = false;
   @Input() calcType: string;
   @Input() calcFieldsGroup: string[] = [];

   @Input() isHyperLink: boolean = false;
   @Input() showFunctionTree: boolean = true;
   @Input() isLMHierarchy: boolean = false;
   @Input() reportEleId: string;
   @Input() formulaFields: FormulaField[];
   @Input() showOriginalName: boolean = false;
   @Input() reportWorksheetSource: boolean = false;
   @Input() task: boolean = false;

   _columnTreeRoot: TreeNodeModel;

   oname: string = null;
   aggrModel: NewAggrDialogModel;
   functionTreeRoot: TreeNodeModel;
   operatorTreeRoot: TreeNodeModel;

   originalColumnTreeRoot: TreeNodeModel;
   analysisResults: AnalysisResult[] = [];
   form: UntypedFormGroup;
   NEW_AGGREGATE: string = "New Aggregate";
   cursor: {line: number, ch: number};
   returnTypes: {label: string, data: string}[];
   get returnTypeSelectOptions(): CustomSelectOption<string>[] {
      return this.returnTypes?.map((type) => ({
         label: type.label,
         value: type.data
      })) ?? [];
   }
   @Output() onCommit: EventEmitter<FormulaEditorDialogModel> =
      new EventEmitter<FormulaEditorDialogModel>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();
   /** Fires when an agent write to this dialog's location was received while the dialog is
    *  open, so the host can refresh any cached state of the edited location. */
   @Output() agentScriptPushed: EventEmitter<string> = new EventEmitter<string>();
   @Output() aggregateModify: EventEmitter<any> = new EventEmitter<any>();
   @Output() aggregateDelete: EventEmitter<any> = new EventEmitter<any>();
   @ViewChild("newAggrDialog") newAggrDialog: TemplateRef<any>;
   @ViewChild("formElement") formElementRef: ElementRef<HTMLFormElement>;
   /** Present only while [canPair] is true (see the template's guarding @if) -- absent
    *  otherwise, e.g. this dialog has no runtime/socket to pair against. */
   @ViewChild(ConnectToClaudeComponent) connectToClaude?: ConnectToClaudeComponent;
   private _scriptDefinitions: any = null;
   _aggregates: DataRef[] = [];
   public static DATE_PART_COLUMN: string = "date_part_column";
   subscriptions: Subscription = new Subscription();
   private init: boolean = false;
   /** Whether this dialog's own `pushFocus` call actually took effect (Follow Focus was enabled
    *  for this runtime when this dialog opened). Only set when true so `ngOnDestroy` knows it
    *  owes a matching `popFocus` -- see `ScriptPane`'s identical field for the full rationale. */
   private followFocusPushed = false;

   /**
    * The exact `editorContext` value this dialog actually pushed in `ngOnInit`, captured once
    * and reused in `ngOnDestroy` -- NOT re-read live from `this.editorContext` at pop time.
    *
    * `editorContext`'s getter derives from `deriveEditorContext()`, which reads `this.formulaName`
    * -- editable via the form while this dialog is open. So editing a calc field named "OldName"
    * with Follow Focus on (pushing `{kind: "calcField", ..., name: "OldName"}`), renaming it via
    * the form, then closing would pop with the NEW name if `ngOnDestroy` re-read the live getter
    * -- tripping `FollowFocusService.popFocus`'s stack-integrity check for an entirely normal
    * rename. Same `mintedEditorContext` pattern `ConnectToClaudeComponent` already uses, and the
    * same fix `ScriptPane` needed for its own live-getter-at-pop-time hazard.
    */
   private pushedEditorContext: EditorContext | null = null;

   /** The text last known to match the server -- set at open and whenever an agent's push is
    *  actually applied. Compared against `expression` to detect a local, unsaved edit; never
    *  updated by the human simply typing. */
   private lastKnownExpression: string;

   /** Set when a `RefreshAgentScriptCommand` arrives for this exact `editorContext` while
    *  `expression` already diverges from `lastKnownExpression` -- applying it would silently
    *  overwrite unsaved local text. Holds the pushed text; `reloadStaleExpression()` is the
    *  explicit, human-driven way to accept it anyway. See `shouldApplyAgentScriptPush`. */
   staleExpression: string | null = null;

   /** The text-less counterparts of lastKnownExpression/staleExpression, for the SQL/Script
    *  switch and the return data type an agent can also draft. */
   private lastKnownFormulaType: any;
   private lastKnownDataType: string;
   staleFormulaType: any = null;
   staleDataType: string | null = null;

   get title(): string {
      return this.isCube ? "_#(js:Create Measure)" : this.isCalc ? "_#(js:Edit Calculated Field)" :
         "_#(js:Formula Editor)";
   }

   get aggregateOnly(): boolean {
      return this.calcType == "aggregate";
   }

   /**
    * Whether to offer the Connect Agent button at all.
    *
    * Also requires that the location this dialog would mint is ADDRESSABLE -- see
    * `isAddressable`. Suppressing beats minting a code that cannot be joined usefully, which is
    * the precedent `script-edit-pane` already sets, and it is the browser half of the whole-branch
    * review's finding 3: the server now refuses such a mint, and a button whose only outcome is a
    * server error is worse than no button.
    */
   get canPair(): boolean {
      const context = this.deriveEditorContext();

      return this.hasPairingTransport && !!context && FormulaEditorDialog.isAddressable(context);
   }

   /** A runtime and a socket to mint against. Necessary for pairing, not sufficient -- see
    *  `canPair`, which also requires the location to be addressable. */
   private get hasPairingTransport(): boolean {
      return !!this.runtimeId && !!this.socketConnection;
   }

   /** Derives the script location this dialog is editing from its own inputs
    *  so a pairing code minted from here scopes the agent session to just
    *  this expression rather than the whole sheet. A viewsheet-hosted
    *  condition (isVSContext) binds to that one condition value of the
    *  Conditions/Highlight dialog (`vsConditionValue`); a worksheet-hosted
    *  condition binds to the worksheet condition value. */
   get editorContext(): EditorContext | null {
      // Gated on the transport, NOT on canPair: this getter answers "which location is this
      // dialog editing", which is still a fact when the location happens not to be addressable.
      // canPair answers the separate question of whether a code minted for it could be joined,
      // and it is canPair that the template's @if uses -- so an unaddressable location never
      // reaches this binding in practice.
      return this.hasPairingTransport ? this.deriveEditorContext() : null;
   }

   /** The derivation itself, without `canPair`'s own guard -- `canPair` calls this, so the two
    *  cannot be mutually recursive. */
   private deriveEditorContext(): EditorContext | null {
      // contextTable, when the caller supplied it, over assemblyName -- see contextTable's
      // doc comment for why they're not the same field.
      const assembly = this.contextTable ?? this.assemblyName;

      // A host that names its own location (see pairingContext) is the most specific statement
      // there is, so it is returned before any flag is read. That also keeps a host that must
      // keep a flag for another reason (the hyperlink editor's isCondition only selects the
      // condition script palette) from being mistaken for the kind that flag normally means.
      if(this.pairingContext) {
         return this.pairingContext;
      }

      // The cube Create/Edit Measure dialog edits an MDX text the worksheet script path cannot
      // serve, so it has no pairing target and must not fall through to calcField.
      if(this.isCube) {
         return null;
      }

      // A dynamic value names the property it edits. An explicit property is the most specific
      // statement this dialog can make, so it wins over isCondition (a dynamic combo may still be
      // in condition mode for the script palette) and every other flag. A blank property or
      // assembly stays a dynamicValue context, which `isAddressable` refuses: it must never fall
      // through to the whole-assembly script.
      if(this.dynamicProperty != null) {
         return { kind: "dynamicValue", assembly, name: this.dynamicProperty };
      }

      // A freehand cell formula is addressed by (calc table, row/col), not by the table
      // assembly script it would otherwise be mistaken for.
      if(this.isCalcTable) {
         return { kind: "calcTableCell", assembly,
                  name: this.contextCell ? `${this.contextCell.row},${this.contextCell.col}`
                     : undefined };
      }

      if(this.isCalc) {
         return { kind: "calcField", assembly, name: this.formulaName,
                  pending: this.isNewCalcField };
      }

      if(this.isCondition) {
         // A viewsheet-hosted condition is ONE value slot of the Conditions/Highlight dialog, never
         // the assembly's script. `vsConditionScope` names the owning assembly and which list;
         // without it, or when it disagrees with `isHighlight` (the BETWEEN/ONE_OF editors
         // forward both, but fail closed rather than mislabel filter vs highlight), or for an
         // operator with no value slot, `name` is omitted and `isAddressable` hides the button.
         if(this.isVSContext) {
            const scope = this.vsConditionScope;
            const consistent = !!scope && (scope.highlightName != null) === this.isHighlight;

            return consistent && FormulaEditorDialog.hasVSValueSlot(this.conditionOperation)
               ? { kind: "vsConditionValue", assembly: scope.assembly,
                   name: vsConditionValueName(scope) }
               : { kind: "vsConditionValue", assembly: scope?.assembly };
         }

         // A worksheet-hosted condition: this dialog is ExpressionEditor's, which edits a
         // condition's VALUE only, never its operator -- so it mints `worksheetConditionValue`,
         // not `worksheetCondition` (whole-condition replace; see that Kind's javadoc for why
         // the two are not interchangeable). Only a single-value operator has one value slot
         // this pane could mean; every other operator (BETWEEN/ONE_OF/NOT_ONE_OF/NULL/NOT_NULL,
         // or one this dialog was never told about) omits `name`, which `isAddressable` below
         // already refuses -- suppressing Connect Agent rather than minting a code the server
         // would reject.
         return FormulaEditorDialog.SINGLE_VALUE_OPERATIONS.indexOf(this.conditionOperation) >= 0
            ? { kind: "worksheetConditionValue", assembly, name: this.formulaName }
            : { kind: "worksheetConditionValue", assembly };
      }

      if(!this.isVSContext && this.isNewExpression) {
         return { kind: "worksheetExpression", assembly, name: this.formulaName, pending: true };
      }

      // A viewsheet-hosted dialog that is none of the cases above has no pairing target of its own
      // (a dynamic value, hyperlink, ... that was handed a transport). It must not fall back to
      // `assemblyMain`: that would let an agent overwrite the assembly's whole main script. Null
      // also keeps agent pushes (`matchesAgentScriptRefresh`) from matching this dialog.
      return this.isVSContext ? null
         : { kind: "worksheetExpression", assembly, name: this.formulaName };
   }

   /**
    * Kinds addressed by (table, field) rather than by assembly alone. A grant of one of these
    * carrying no `name` matches NO target -- the server compares the grant's null name against
    * every target's real one -- so pairing appears to succeed and then refuses every edit.
    *
    * The reachable case is "new expression column"/"new calculated field": the formula editor
    * opens with an empty `formulaName`, because the user has not named the thing yet.
    */
   private static readonly COLUMN_ADDRESSED_KINDS =
      ["calcField", "worksheetExpression", "worksheetCondition", "worksheetConditionValue",
       "calcTableCell", "vsConditionValue", "dynamicValue", "vsHyperlinkExpression"];

   /** Kinds addressed by the assembly alone (a worksheet variable has exactly one default). A
    *  blank assembly must hide the button; a kind in neither list is always addressable. */
   private static readonly ASSEMBLY_ADDRESSED_KINDS = ["worksheetVariableDefault"];

   /**
    * The operations with exactly one value slot -- the only shape `worksheetConditionValue` may
    * address. Mirrors `WorksheetScriptService.SINGLE_VALUE_OPERATORS` on the server (which
    * enforces the same check independently, against the resolved symbol, at write time; this
    * list only decides whether to offer Connect Agent at all, never the authority itself).
    */
   private static readonly SINGLE_VALUE_OPERATIONS = [
      ConditionOperation.EQUAL_TO, ConditionOperation.LESS_THAN, ConditionOperation.GREATER_THAN,
      ConditionOperation.STARTING_WITH, ConditionOperation.CONTAINS, ConditionOperation.LIKE
   ];

   /**
    * Whether a viewsheet condition with this operator has a value slot an expression can sit in.
    * Every operator does (single-value, BETWEEN's two slots, ONE_OF/NOT_ONE_OF) except NULL and
    * NOT_NULL, which have none and cannot be switched to an Expression. An unknown operator
    * fails closed.
    */
   private static hasVSValueSlot(operation: ConditionOperation | undefined): boolean {
      return operation != null && operation !== ConditionOperation.NONE &&
         operation !== ConditionOperation.NULL;
   }

   private static isAddressable(context: EditorContext): boolean {
      if(FormulaEditorDialog.ASSEMBLY_ADDRESSED_KINDS.indexOf(context.kind) >= 0) {
         return !!context.assembly && !context.name;
      }

      if(FormulaEditorDialog.COLUMN_ADDRESSED_KINDS.indexOf(context.kind) < 0) {
         return true;
      }

      return !!context.assembly && !!context.name;
   }

   @Input()
   set aggregates(value: DataRef[]) {
      this._aggregates = value;

      if(this.init) {
         this.populateColumnTree();
      }
   }

   get aggregates() {
      return this._aggregates;
   }

   @Input()
   set scriptDefinitions(value: any) {
      this._scriptDefinitions = value;
   }

   get scriptDefinitions(): any {
      return this.isSqlType() ? null : this._scriptDefinitions;
   }

   constructor(private editorService: FormulaEditorService,
               private modalService: NgbModal,
               protected renderer: Renderer2,
               protected element: ElementRef,
               private dropdownService: FixedDropdownService,
               private followFocusService: FollowFocusService,
               private wizAvailability?: WizAvailabilityService)
   {
      super(renderer, element);
   }

   /** Connect to Claude needs a server with the wiz service (wiz migration D34) and pairing on. */
   get pairingOffered(): boolean {
      return !!this.wizAvailability?.pairingOffered;
   }

   ngOnInit(): void {
      this.initForm();
      this.populateTrees();
      this.oname = this.formulaName;
      this.returnTypes = FormulaEditorService.returnTypes;
      this.init = true;
      this.lastKnownExpression = this.expression;
      this.lastKnownFormulaType = this.currentFormulaType();
      this.lastKnownDataType = this.form.contains("dataType") ?
         this.form.get("dataType").value : this.dataType;

      if(this.hasPairingTransport && this.socketConnection.commands) {
         this.subscriptions.add(this.socketConnection.commands.subscribe(
            (message: ViewsheetCommandMessage) => {
               if(message.type === "RefreshAgentScriptCommand") {
                  this.onAgentScriptRefresh(message.command as RefreshAgentScriptCommand);
               }
            }));
      }

      // Follow Focus (separate from, and in addition to, the ConnectToClaudeComponent#detach()
      // call in ngOnDestroy below): if the human has opted in, this dialog opening pushes an
      // already-live session's target here for as long as it stays open. Gated on `canPair`,
      // not just `editorContext` being truthy -- `editorContext` answers "which location is
      // this dialog editing" even when that location is not addressable (see its own getter's
      // doc comment); pushing an unaddressable context would retarget the session to a place no
      // tool call could ever resolve against.
      if(this.canPair) {
         // Read ONCE, here, and carry this exact value through to ngOnDestroy -- see
         // pushedEditorContext's doc. The live this.editorContext getter can disagree with this
         // by the time the dialog closes, since it derives from the editable formulaName.
         const pushedContext = this.editorContext;
         this.followFocusPushed = this.followFocusService.pushFocus(
            this.runtimeId, this.socketConnection, pushedContext);

         if(this.followFocusPushed) {
            this.pushedEditorContext = pushedContext;
            // A session retargeted here never minted a code from this dialog, so the connect
            // component reports nothing for it; the switch is reported for the pushed context.
            this.reportPushedPaneState();
         }
      }
   }

   /** Reports the SQL/Script switch for the context Follow Focus pushed, when there is one. */
   private reportPushedPaneState(): void {
      const sql = this.paneSqlMode;

      if(this.pushedEditorContext && sql !== undefined) {
         this.followFocusService.reportPaneState(
            this.runtimeId, this.socketConnection, this.pushedEditorContext, sql,
            this.paneAggregateMode === true, this.paneReturnType);
      }
   }

   ngOnDestroy(): void {
      // A pane session dies with its editor: ends any agent-pairing session paired from this
      // dialog's exact editorContext, so cancelling/closing it doesn't leave a live write
      // handle behind. No-op when this dialog never showed a Connect-to-Claude control, or when
      // it did but editorContext is a whole-sheet (null) mint.
      this.connectToClaude?.detach();

      // Follow Focus's pop is a distinct signal from detach() above, not a replacement for it --
      // see ScriptPane.ngOnDestroy for the same distinction. Only fires when ngOnInit's
      // pushFocus actually took effect.
      if(this.followFocusPushed) {
         // pushedEditorContext, not the live this.editorContext -- see its doc.
         this.followFocusService.popFocus(
            this.runtimeId, this.socketConnection, this.pushedEditorContext);
      }

      if(!!this.subscriptions) {
         this.subscriptions.unsubscribe();
         this.subscriptions = null;
      }
   }

   ngAfterViewInit() {
      // TODO remove timeout if https://github.com/angular/angular/issues/15634 is implemented
      Promise.resolve(null).then(() => {
         if(this.form.contains("formulaType")) {
            this.checkValid();
         }
      });

      super.ngAfterViewInit();
   }

   initForm() {
      this.form = new UntypedFormGroup({});

      if(this.nameVisible) {
         this.form.addControl("formulaName", new UntypedFormControl(this.formulaName, [
            Validators.required,
            FormValidators.calcSpecialCharacters]));
      }

      if(this.returnTypeVisible) {
         this.form.addControl("formulaType", new UntypedFormControl(this.formulaType));
         this.form.addControl("dataType", new UntypedFormControl(this.dataType));
         this.form.get("dataType").valueChanges.forEach(() => this.reportPushedPaneState());
         this.form.get("formulaType").valueChanges.forEach((value) => {
            this.populateTrees();
            this.checkValid();
            this.reportPushedPaneState();
            // Need to do this because message dialog causes blur and modifies formControl.touched
            this.form.get("formulaType").markAsTouched();
         });
      }

      if(this.isCalc) {
         this.form.addControl("calcType", new UntypedFormControl(this.calcType, [
            Validators.required
         ]));

         this.subscriptions.add(this.form.get("calcType").valueChanges.subscribe((value) => {
            this.calcType = value;
            this.form.get("dataType").setValue(this.calcType == "aggregate" ? "double" : "string");
            this.form.get("formulaType").setValue(FormulaType.SCRIPT);
            this.reportPushedPaneState();
         }));
      }
   }

   isDuplicateFormulaName(node: TreeNodeModel, fname: string): boolean {
      if(node == null || node.children == null || node.children.length == 0) {
         return false;
      }

      for(let child of node.children) {
         if(child != null && child.label != this.formulaName &&
            child.label?.toLowerCase() == fname?.toLowerCase() ||
            this.isDuplicateFormulaName(child, fname))
         {
            return true;
         }
      }

      if(this.availableFields && this.availableFields.length > 0) {
         let flds = this.availableFields;

         for(let i = 0; i < flds.length; i++) {
            if(flds[i].attribute != this.formulaName && flds[i].attribute == fname) {
               return true;
            }
         }
      }

      return false;
   }

   ok(): void {
      let model: FormulaEditorDialogModel = {
         expression: this.expression,
         oname: this.oname
      };

      model.formulaName = this.form.contains("formulaName") ?
         this.form.get("formulaName").value : this.formulaName;

      if(this.isCalc && this.calcFieldsGroup &&
         this.calcFieldsGroup.indexOf(model.formulaName) > -1)
      {
         ComponentTool.showMessageDialog(this.modalService, "_#(js:Error)", "_#(js:Duplicate Name)!");
         return;
      }

      if(this.checkDuplicatesInColumnTree &&
         this.isDuplicateFormulaName(this.columnTreeRoot, model.formulaName))
      {
         ComponentTool.showMessageDialog(this.modalService, "_#(js:Error)",
            "_#(js:viewer.formulaNameInUseError)!");
         return;
      }

      if(this.isCycle()) {
         ComponentTool.showMessageDialog(this.modalService, "_#(js:Error)",
            "_#(js:viewer.formulaUseSelf)!");
         return;
      }

      model.formulaType = this.form.contains("formulaType") ?
         this.form.get("formulaType").value : this.formulaType;
      model.dataType = this.form.contains("dataType") ?
         this.form.get("dataType").value : this.dataType;
      model.calcType = this.form.contains("calcType") ?
         this.form.get("calcType").value : this.calcType;

      this.submitCallback(model).then((valid) => {
         if(valid) {
            this.onCommit.emit(model);
         }
      });
   }

   isCycle(): boolean {
      if(this.formulaFields == null || this.formulaFields.length == 0) {
         return false;
      }

      return this.checkExpression(this.formulaName, this.expression);
   }

   checkExpression(fname: string, exp: string): boolean {
      let script = "field['" + fname + "']";

      if(exp.indexOf(script) != -1) {
         return true;
      }

      for(let formula of this.formulaFields) {
         if(formula != null && formula.exp != null) {
            let cscript = "field['" + formula.name + "']";

            if(exp.indexOf(cscript) != -1) {
               if(this.checkExpression(fname, formula.exp)) {
                  return true;
               }
            }
         }
      }

      return false;
   }

   isDuplicateName(): boolean {
      if(!this.formulaFields) {
         return false;
      }

      return this.formulaFields
         .filter(field => field.name != this.formulaName)
         .some(field => field.name == this.form.get("formulaName").value);
   }

   cancel(): void {
      this.onCancel.emit("cancel");
   }

   /**
    * Applies (or, if the human has an unsaved local edit, defers) an agent's just-written
    * expression text for the exact location this dialog is editing. Pushes for any other
    * location (a different calc field, a different assembly's condition, ...) are ignored.
    */
   private onAgentScriptRefresh(command: RefreshAgentScriptCommand): void {
      if(!matchesAgentScriptRefresh(command, this.editorContext)) {
         return;
      }

      if(command.text != null) {
         this.agentScriptPushed.emit(command.text);

         if(!shouldApplyAgentScriptPush(this.expression, this.lastKnownExpression)) {
            this.staleExpression = command.text;
         }
         else {
            this.expression = command.text;
            this.lastKnownExpression = command.text;
            this.staleExpression = null;
         }
      }

      // The SQL/Script switch and the return type are drafts of the same kind as the text: they
      // reach the worksheet only through this dialog's OK, and are parked behind the same Reload
      // prompt when the human has already changed that setting.
      if(command.sql != null) {
         const wanted = this.formulaTypeFor(command.sql);

         if(shouldApplyAgentScriptPush(this.currentFormulaType(), this.lastKnownFormulaType)) {
            this.setFormulaType(wanted);
            this.lastKnownFormulaType = wanted;
            this.staleFormulaType = null;
         }
         else {
            this.staleFormulaType = wanted;
         }
      }

      if(command.returnType != null) {
         if(!this.form.contains("dataType")) {
            console.warn("Agent pushed a return type to a formula dialog without one: " +
                         command.returnType);
         }
         else if(shouldApplyAgentScriptPush(this.form.get("dataType").value,
                                            this.lastKnownDataType))
         {
            this.form.get("dataType").setValue(command.returnType);
            this.lastKnownDataType = command.returnType;
            this.staleDataType = null;
         }
         else {
            this.staleDataType = command.returnType;
         }
      }
   }

   /** Whether an agent push is parked behind the Reload prompt. */
   get hasStalePush(): boolean {
      return this.staleExpression != null || this.staleFormulaType != null ||
         this.staleDataType != null;
   }

   /** The SQL/Script switch's value: the radio's string, or a condition's ExpressionType. */
   private currentFormulaType(): any {
      return this.form.contains("formulaType") ? this.form.get("formulaType").value :
         this.formulaType;
   }

   /** The value of the switch for `sql`, in the representation this dialog is holding. */
   private formulaTypeFor(sql: boolean): any {
      if(this.form.contains("formulaType")) {
         return sql ? FormulaType.SQL : FormulaType.SCRIPT;
      }

      return sql ? ExpressionType.SQL : ExpressionType.JS;
   }

   private setFormulaType(value: any): void {
      if(this.form.contains("formulaType")) {
         this.form.get("formulaType").setValue(value);
      }
      else {
         this.formulaType = value;
         this.populateTrees();
      }
   }

   /** The human's explicit choice to accept a deferred push, discarding their own local edit. */
   reloadStaleExpression(): void {
      if(this.staleExpression != null) {
         this.expression = this.staleExpression;
         this.lastKnownExpression = this.staleExpression;
         this.staleExpression = null;
      }

      if(this.staleFormulaType != null) {
         this.setFormulaType(this.staleFormulaType);
         this.lastKnownFormulaType = this.staleFormulaType;
         this.staleFormulaType = null;
      }

      if(this.staleDataType != null && this.form.contains("dataType")) {
         this.form.get("dataType").setValue(this.staleDataType);
         this.lastKnownDataType = this.staleDataType;
         this.staleDataType = null;
      }
   }

   populateTrees(): void {
      this.populateColumnTree();
      this.populateFunctionTree();
      this.populateOperatorTree();
      this.populateScriptDefinitions();
   }

   analysisResultsChange(analysisResults: AnalysisResult[]): void {
      this.analysisResults = analysisResults;
   }

   expressionChange(obj: any): void {
      let fexpress: string = obj.expression;
      let target: string = obj.target;
      let node: TreeNodeModel = <TreeNodeModel> obj.node;
      let scriptData: ScriptTreeNodeData = <ScriptTreeNodeData> obj.data || obj.node;

      if(node) {
         if(!node.leaf) {
            return;
         }

         if(scriptData.data.data == this.NEW_AGGREGATE) {
            this.showAggregateDialog();

            return;
         }

         fexpress = scriptData.expression;
         const dot = scriptData.data.dot;
         let suffix: string = scriptData.data.suffix || "";
         let isDateField: boolean = node.type === FormulaEditorDialog.DATE_PART_COLUMN;
         let datePart: string = null;

         if(fexpress == null || fexpress.length == 0) {
            if(typeof scriptData.data == "object") {
               fexpress = this.isCube ? scriptData.data.properties.attribute
                  : <string> scriptData.data.data;
            }
            else {
               fexpress = <string> scriptData.data;
            }

            if(isDateField && fexpress.indexOf("(") > 0) {
               let idx = fexpress.indexOf("(");
               datePart = fexpress.substring(0, idx);
               fexpress = fexpress.substring(idx + 1, fexpress.length - 1);
            }
         }

         if(target) {
            if(fexpress != null && fexpress.length > 0 && fexpress !== "[]" &&
               fexpress.charAt(0) == "[" && fexpress.charAt(fexpress.length - 1) == "]")
            {
               fexpress = fexpress.substring(1, fexpress.length - 1);
            }

            const quote: string = (fexpress.indexOf("'") >= 0) ? '"' : "'";

            if(target == "columnTree") {
               if((!this.isSqlType() || this.isHighlight) && this.isVSContext) {
                  if(scriptData.data.parentData && scriptData.data.parentName == "component") {
                     if(fexpress != null && fexpress.indexOf(".") != -1) {
                        fexpress = scriptData.data.parentLabel +
                           "[" + quote + fexpress + quote + "]" + suffix;
                     }
                     else {
                        fexpress = scriptData.data.parentLabel + "." + fexpress + suffix;
                     }
                  }
                  else if(scriptData.data.name == "bindingInfo") {
                     fexpress = scriptData.data.parentLabel + ".bindingInfo." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "layoutInfo") {
                     fexpress = scriptData.data.parentLabel + ".layoutInfo." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "yAxis") {
                     fexpress = scriptData.data.parentLabel + ".yAxis." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "yA2xis") {
                     fexpress = scriptData.data.parentLabel + ".yA2xis." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "xAxis") {
                     fexpress = scriptData.data.parentLabel + ".xAxis." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "axis") {
                     fexpress = scriptData.data.parentLabel + ".axis[]." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "valueFormats") {
                     fexpress = scriptData.data.parentLabel + ".valueFormats[]." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "colorLegends") {
                     fexpress = scriptData.data.parentLabel + ".colorLegends[]." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "shapeLegends") {
                     fexpress = scriptData.data.parentLabel + ".shapeLegends[]." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "sizeLegends") {
                     fexpress = scriptData.data.parentLabel + ".sizeLegends[]." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "colorLegend") {
                     fexpress = scriptData.data.parentLabel + ".colorLegend." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "shapeLegend") {
                     fexpress = scriptData.data.parentLabel + ".shapeLegend." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "sizeLegend") {
                     fexpress = scriptData.data.parentLabel + ".sizeLegend." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "xTitle") {
                     fexpress = scriptData.data.parentLabel + ".xTitle." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "x2Title") {
                     fexpress = scriptData.data.parentLabel + ".x2Title." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "yTitle") {
                     fexpress = scriptData.data.parentLabel + ".yTitle." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "y2Title") {
                     fexpress = scriptData.data.parentLabel + ".y2Title." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "highlighted") {
                     fexpress = scriptData.data.parentLabel + ".highlighted." + fexpress + suffix;
                  }
                  else if(scriptData.data.name === "graph") {
                     fexpress = scriptData.data.parentLabel + ".graph." + fexpress + suffix;
                  }
                  else if(scriptData.data.parentData && scriptData.data.parentName == "parameter") {
                     fexpress = !Tool.isIdentifier(fexpress) ?
                        `${scriptData.data.parentData}[${quote}${fexpress}${quote}]` :
                        `${scriptData.data.parentData}.${fexpress}`;
                  }
                  else if(scriptData.data.name === "COLUMN" &&
                     (scriptData.data.parentName === "TABLE" ||
                     scriptData.data.parentName === "PHYSICAL_TABLE"))
                  {
                     const pname = scriptData.data.parentData;

                     if(!Tool.isIdentifier(pname)) {
                        fexpress = `viewsheet[${quote}${pname}${quote}][${quote}${fexpress}${quote}]`;
                     }
                     else {
                        fexpress = `${pname}[${quote}${fexpress}${quote}]`;
                     }
                  }
                  else if(scriptData.data.parentName == "cell") {
                     fexpress = "$" + fexpress;
                  }
                  else if(this.isCube) {
                     fexpress = "[Measures].[" + fexpress + "]";
                  }
                  else if(this.isHyperLink) {
                     fexpress = "field[" + quote + fexpress + quote + "]";
                  }
                  else if((scriptData.data.parentData || !this.isCalc) &&
                          scriptData.data.parentName == "field")
                  {
                     fexpress = "data[" + quote + fexpress + quote + "]";
                  }
                  else if(scriptData.data.name == "field") {
                     fexpress = "data[" + quote + fexpress + quote + "]";
                  }
                  else if(scriptData.data.name === "axis"
                     || scriptData.data.name === "valueFormats"
                     || scriptData.data.name === "colorLegends"
                     || scriptData.data.name === "shapeLegends"
                     || scriptData.data.name === "sizeLegends"
                  ) {
                     fexpress = `${scriptData.data.parentLabel}.${scriptData.data.name}[].${fexpress}`;
                  }
                  else if(!fexpress.startsWith("field[") && scriptData.data.parentName != DynamicDate.DYNAMIC_DATES) {
                     fexpress = "field[" + quote + fexpress + quote + "]";

                     if(isDateField) {
                        fexpress = datePart + "(" + fexpress + ")";
                     }
                  }
               }
               else {
                  const parameterIndex = fexpress.indexOf("parameter.");

                  if(parameterIndex === 0 && this.isSqlType()) {
                     const variableName = fexpress.substring("parameter.".length);
                     fexpress = `$(${variableName})`;
                  }
                  else if(parameterIndex === 0 && !this.isSqlType()) {
                     const variableName = fexpress.substring("parameter.".length);

                     if(!/^[a-zA-Z0-9]+$/.test(variableName)) {
                        fexpress = "parameter['" + variableName + "']";
                     }
                  }
                  else if(parameterIndex !== 0 && fexpress.indexOf("MV.") !== 0 &&
                     !fexpress.startsWith("field["))
                  {
                     fexpress = "field[" + quote + fexpress + quote + "]";

                     if(isDateField) {
                        fexpress = datePart + "(" + fexpress + ")";
                     }
                  }
               }
            }

            let len = fexpress.length;
            fexpress = ScriptPane.insertText(this.expression || "", fexpress, obj.selection);

            this.cursor = {
               line: obj.selection.from.line,
               ch: obj.selection.from.ch + len
            };
         }

         this.expression = fexpress;
      }
      else {
         this.expression = fexpress;
      }
   }

   get validExpression(): boolean {
      if(!this.form.valid || !!this.expression === false) {
         return false;
      }

      return (!this.showFunctionTree || Tool.isEmpty(this.analysisResults)) && !this.isDuplicateName();
   }

   get validFunctionRoot(): TreeNodeModel {
      return this.showFunctionTree ? this.functionTreeRoot : null;
   }

   getGrayedOutValues(): string[] {
      if(this.columns == null || this.grayedOutFields == null) {
         return [];
      }

      let grayedOutFlds = this.grayedOutFields;
      let values: string[] = [];

      if(grayedOutFlds == null) {
         return values;
      }

      let isModel = this.columns != null && this.columns.length > 1 &&
         this.columns[1].name.indexOf(":") > 0;

      for(let i = 0; i < grayedOutFlds.length; i++) {
         let modelColName: string = grayedOutFlds[i].name.replace(".", ":");
         values.push(isModel ? modelColName : grayedOutFlds[i].attribute);
      }

      return values;
   }

   showAggregateDialog(): void {
      let fields: string[] = [];
      let fieldsType: string[] = [];

      for(let column of this.columns) {
         fields.push(column.name);
         fieldsType.push(column.dataType);
      }

      this.aggrModel = <NewAggrDialogModel> {
         id: "1",
         aggregate: fields.length > 0 && XSchema.isNumericType(fieldsType[0]) ? "Sum" : "Count",
         fields: fields,
         fieldsType: fieldsType,
         field: (fields.length > 0 ? fields[0] : null),
         grayedOutValues: this.getGrayedOutValues()
      };

      this.modalService.open(this.newAggrDialog).result.then(
         (result: any) => {
            let attributeRef: AttributeRef = new AttributeRef();
            attributeRef.classType = "AttributeRef";
            attributeRef.attribute = result.field;
            attributeRef.name = result.field;

            let aggregateRef: AggregateRef = <AggregateRef> {
               name: result.field,
               classType: "AggregateRef",
               ref: attributeRef,
               formulaName: result.aggregate
            };

            if(result.with) {
               aggregateRef.ref2 = this.getDataRef(result.with);
            }

            aggregateRef.n = parseInt(result.numValue, 10);
            let columnNode: TreeNodeModel =
               this.columnTreeRoot.children[this.columnTreeRoot.children.length - 1];
            const properties = {
               parent: "fields",
               parentTarget: "fields",
               currentTarget: "field_" + columnNode.children.length,
               useragg: "true",
               data: this.getAggrExpression(aggregateRef)
            };

            this.userAggNames.push(this.getFullName(aggregateRef));
            let anode: TreeNodeModel = this.createTreeNode(
               this.getFullName(aggregateRef), properties, true, null);

            const isExist: boolean = columnNode.children.some(n => n.label == anode.label);

            if(!isExist) {
               let newAggrNode = columnNode.children[columnNode.children.length - 1];
               columnNode.children[columnNode.children.length - 1] = anode;
               columnNode.children.push(newAggrNode);
               // force virtual scroll to update, or the new node will not be visible. (49972)
               this._columnTreeRoot = Tool.clone(this.columnTreeRoot);

               this.aggregateModify.emit({nref: aggregateRef, oref: null});
            }

            this.checkValid();
         },
         (reject) => {});
   }

   private createTreeNode(label: string, data: any, leaf: boolean, children: any): TreeNodeModel {
      return <TreeNodeModel> {
         label: label,
         data: data,
         leaf: leaf,
         children: children
      };
   }


   private getDataRef(name: string): DataRef {
      for(let column of this.columns) {
         if(column.name === name) {
            return (<any> column).dataRefModel;
         }
      }

      return null;
   }

   private populateColumnTree(): void {
      let oldRoot = Tool.clone(this._columnTreeRoot);

      if(!this.isCube && this.vsId) {
         this.editorService.getColumnTreeNode(this.vsId, this.assemblyName,
            this.isCondition).subscribe((data: TreeNodeModel) => {
               this._columnTreeRoot = this.getColumnTree(data);
               this.keepNodeExpands(oldRoot, this._columnTreeRoot);
            },
            (error) => {
               ComponentTool.showMessageDialog(this.modalService, "_#(js:Error)", error);
            });
      }
      else {
         if(this.columnTreeRoot != null && this.columnTreeRoot.children.length == 3 &&
            this.columnTreeRoot.children[2].data.data == "table")
         {
            this._columnTreeRoot.children.splice(2);
         }
         else {
            this._columnTreeRoot = Tool.clone(this.originalColumnTreeRoot);

            if(this.isSqlType() && this._columnTreeRoot != null) {
               this.removeDateParts(this._columnTreeRoot);
            }
         }

         if(this._columnTreeRoot != null && this._columnTreeRoot.children.length == 1 &&
            this.isCube && !this.selfVisible)
         {
            this._columnTreeRoot.children[0].children = this._columnTreeRoot.children[0].children
               .filter((node) => node.label != this.formulaName);
         }

         this.keepNodeExpands(oldRoot, this._columnTreeRoot);
      }
   }

   private keepNodeExpands(sourceNode: TreeNodeModel, targetNode: TreeNodeModel) {
      if(!sourceNode || !targetNode) {
         return;
      }

      let expandNodes: TreeNodeModel[] = [];
      this.getExpandNodes(sourceNode, expandNodes);

      expandNodes.forEach(expandNode => {
         let findNode =
            GuiTool.findNode(targetNode, n => Tool.isEquals(expandNode.data, n.data));

         if(findNode) {
            findNode.expanded = true;
         }
      });
   }

   private getExpandNodes(node: TreeNodeModel, expandNodes: TreeNodeModel[]) {
      if(!node?.expanded) {
         return;
      }

      expandNodes.push(node);

      if(node.children) {
         node.children.forEach(n => {
            this.getExpandNodes(n, expandNodes);
         });
      }
   }

   private removeDateParts(root: TreeNodeModel) {
      let nodes: TreeNodeModel[] = root.children;

      if(nodes == null) {
         return;
      }

      for(let i = 0; i < nodes.length; i++) {
         let node = nodes[i];

         if(node.leaf && node.icon == "column-icon" && node.children != null &&
            node.children.length > 0)
         {
            node.children = [];
            continue;
         }

         this.removeDateParts(node);
      }
   }

   private getTreeNodeChildren(nodes: any[]): TreeNodeModel[] {
      let nnodes: TreeNodeModel[] = [];

      for(let i = 0; i < nodes.length; i++) {
         let node: any = nodes[i];
         let children: TreeNodeModel[] = this.getTreeNodeChildren(node.nodes);
         let nnode: TreeNodeModel;

         if(children.length > 0) {
            nnode = <TreeNodeModel> {
               label: node.title,
               children: children,
               leaf: false
            };
         }
         else {
            nnode = <TreeNodeModel> {
               label: node.title,
               data: node.title,
               leaf: true
            };
         }

         nnodes.push(nnode);
      }

      return nnodes;
   }

   private getColumnTree(data: TreeNodeModel): TreeNodeModel {
      if(this.isCalcTable) {
         if(data != null && data.children.length > 2 && data.children[2].data.data == "table") {
            data.children.splice(2);
         }
      }

      if(this.availableCells && this.availableCells.length > 0) {
         let cellNode: TreeNodeModel = this.createCellNode();
         data.children.push(cellNode);
      }

      if(this.createCalcField || this.isHyperLink) {
         let columnNode: TreeNodeModel = this.createColumnNode();

         if(this.isSqlType()) {
            let children: TreeNodeModel[] = [];
            children.push(columnNode);
            data.children = children;
         }
         else {
            data.children.push(columnNode);
         }
      }
      else if(this.availableFields && this.availableFields.length > 0) {
         let columnNode: TreeNodeModel = this.createColumnNode();
         data.children.push(columnNode);
      }

      return data;
   }

   private createColumnNode(): TreeNodeModel {
      let column: TreeNodeModel = {
         label: "_#(js:Fields)",
         leaf: false,
         data: {
            name: "field",
            parentName: "data",
            parentLabel: "Data",
            isTable: "true"
         }
      };

      let children: TreeNodeModel[] = [];
      let aflds: DataRef[] = this.aggregateOnly ? this.aggregates : this.columns;

      for(let i = 0; i < aflds.length; i++) {
         let field: DataRef = aflds[i];

         if(!this.selfVisible && this.getFullName(field) == this.formulaName) {
            continue;
         }

         if(!this.isSqlType() && XSchema.isDateType(field.dataType)) {
            children.push(this.getDateNode(field, column, i));
            continue;
         }

         let child: TreeNodeModel = {
            label: this.getFullName(field),
            leaf: true,
            tooltip: this.getColumnNodeTooltip(field),
            data: {
               data: this.getFullName(field),
               name: "folder_0_field_" + i,
               parentName: column.data.name,
               parentLabel: column.label,
               parentData: column.data.data,
               isField: "true"
            }
         };

         let aggreagteChild: TreeNodeModel = {
            label: this.getFullName(field),
            leaf: true,
            tooltip: this.getColumnNodeTooltip(field),
            data: {
               data: this.getAggrExpression(field),
               name: "folder_0_field_" + i,
               parentName: column.data.name,
               parentLabel: column.label,
               parentData: column.data.data,
               useragg: this.userAggNames?.indexOf(this.getFullName(field)) >= 0 ? "true" : "false"
            }
         };

         children.push(this.aggregateOnly ? aggreagteChild : child);
      }

      if(this.aggregateOnly) {
         let aggr: TreeNodeModel = {
            label: "_#(js:New Aggregate)",
            leaf: true,
            data: {
               data: this.NEW_AGGREGATE,
               name: "folder_0_field_" + children.length,
               expression: this.NEW_AGGREGATE,
               parentName: column.data.name,
               parentLabel: column.label,
               parentData: column.data.data
            }
         };

         children.push(aggr);
      }

      column.children = children;

      return column;
   }

   private getDateNode(field: DataRef, column: TreeNodeModel, index: number): TreeNodeModel {
      let children: TreeNodeModel[] = [];
      let dataType = field.dataType;
      let dateFolder: TreeNodeModel = {
         label: this.getFullName(field),
         leaf: true,
         tooltip: this.getColumnNodeTooltip(field),

         data: {
            data: this.getFullName(field),
            name: this.getFullName(field),
            parentName: column.data.name,
            parentLabel: column.label,
            parentData: column.data.data,
            isField: "true",
            useragg: this.aggregateOnly ? "true" : null
         }
      };

      this.addDateNodes(field, children, dateFolder);
      dateFolder.children = children;

      return dateFolder;
   }

   private addDateNodes(fld: DataRef, children: TreeNodeModel[], parent: TreeNodeModel) {
      let dataType = fld.dataType;

      if(dataType == XSchema.DATE) {
         this.addDateTimeNodes(fld, children, parent, DATE_PARTS);
      }
      if(dataType == XSchema.TIME) {
         this.addDateTimeNodes(fld, children, parent, TIME_PARTS);
      }
      else if(dataType == XSchema.TIME_INSTANT) {
         this.addDateTimeNodes(fld, children, parent, DATE_TIME_PARTS);
      }
   }

   private addDateTimeNodes(fld: DataRef, children: TreeNodeModel[], parent: TreeNodeModel, dateLevels) {
      for(let i: number = 0; i < dateLevels.length; i++) {
         let childName = this.getFullName(fld);
         let label = dateLevels[i].label + "(" + childName + ")";
         let data = dateLevels[i].data + "(" + childName + ")";

         let child: TreeNodeModel = {
            label: label,
            leaf: true,
            tooltip: childName,
            type: FormulaEditorDialog.DATE_PART_COLUMN,

            data: {
               data: data,
               name: childName,
               parentName: parent.data.name,
               parentLabel: parent.label,
               parentData: parent.data.data,
               isField: "true",
            }
         };

         children.push(child);
      }
   }

   private getColumnNodeTooltip(fld: any): string {
      return !fld ? null : fld.description;
   }

   private createCellNode(): TreeNodeModel {
      let column: TreeNodeModel = {
         label: "_#(js:Cell)",
         leaf: false,
         data: {
            name: "cell",
            parentName: "data",
            parentLabel: "Data",
            isTable: "true"
         }
      };

      let children: TreeNodeModel[] = [];

      for(let i = 0; i < this.availableCells.length; i++) {
         let cell: string = this.availableCells[i];

         let child: TreeNodeModel = {
            label: cell,
            leaf: true,
            data: {
               data: cell,
               name: "cell" + i,
               parentName: column.data.name,
               parentLabel: column.label,
               parentData: column.data.data,
               isField: "true"
            }
         };

         children.push(child);
      }

      if(this.aggregateOnly) {
         let aggr: TreeNodeModel = {
            label: "_#(js:New Aggregate)",
            leaf: true,
            data: {
               data: this.NEW_AGGREGATE,
               name: "folder_0_field_" + children.length,
               expression: this.NEW_AGGREGATE,
               parentName: column.data.name,
               parentLabel: column.label,
               parentData: column.data.data
            }
         };

         children.push(aggr);
      }

      column.children = children;

      return column;
   }

   private populateFunctionTree(): void {
      let functionTreeNodes: TreeNodeModel[] = [];

      if(this.isCube) {
         return;
      }

      if(this.isSqlType()) {
         for(let i = 0; i < FormulaEditorService.sqlFunctions.length; i++) {
            let fnode: TreeNodeModel = <TreeNodeModel> {
               label: FormulaEditorService.sqlFunctions[i].label,
               data: FormulaEditorService.sqlFunctions[i].data,
               leaf: true
            };

            functionTreeNodes.push(fnode);
         }

         this.functionTreeRoot = <TreeNodeModel> {
            label: "_#(js:Functions)",
            children: functionTreeNodes,
            leaf: false
         };
      }
      else {
         this.editorService.getFunctionTreeNode(this.vsId, this.task).subscribe((data: TreeNodeModel) => {
            this.functionTreeRoot = data;
         });
      }
   }

   private populateOperatorTree(): void {
      let operatorTreeNodes: TreeNodeModel[] = [];

      if(this.isSqlType() || this.isCube) {
         for(let i = 0; i < FormulaEditorService.sqlOperators.length; i++) {
            let onode: TreeNodeModel = <TreeNodeModel> {
               label: FormulaEditorService.sqlOperators[i].label,
               data: FormulaEditorService.sqlOperators[i].data,
               leaf: true
            };

            operatorTreeNodes.push(onode);
         }

         this.operatorTreeRoot = <TreeNodeModel> {
            label: "_#(js:Operators)",
            children: operatorTreeNodes,
            leaf: false,
            expanded: this.isCube
         };
      }
      else {
         this.editorService.getOperationTreeNode(this.vsId, this.task).subscribe((data: TreeNodeModel) => {
            this.operatorTreeRoot = data;
         });
      }
   }

   private populateScriptDefinitions(): void {
      if(this.task) {
         this.editorService.getTaskScriptDefinitions().subscribe(defs => this.scriptDefinitions = defs);
      }
      if(!this.isSqlType()) {
         if(this.vsId) {
            this.editorService.getScriptDefinitions(this.vsId, this.assemblyName, this.isCondition)
               .subscribe((defs) => {
                  this.scriptDefinitions = defs;
               });
         }
      }
   }

   /**
    * The SQL/Script switch as the paired agent must see it: a calculated field formula, a
    * worksheet expression column and a worksheet condition's Expression value have the switch
    * (the other locations this dialog serves are always script), so every other location reports
    * nothing. The user can flip it after pairing, hence an input of its own rather than part of
    * {@link #editorContext}, which the server matches for equality. Bug #81557: the worksheet
    * kinds report it too, so `get_pane_context` can tell a Script from a SQL value.
    */
   get paneSqlMode(): boolean | undefined {
      const kind = this.editorContext?.kind;

      return kind != null && FormulaEditorDialog.SQL_SWITCH_KINDS.indexOf(kind) >= 0
         ? this.isSqlType() : undefined;
   }

   /** The pairing kinds whose dialog has the SQL/Script switch. */
   private static readonly SQL_SWITCH_KINDS =
      ["calcField", "worksheetExpression", "worksheetConditionValue"];

   /**
    * The "Calculate Field From" choice as the paired agent must see it (Aggregate vs Detail): only
    * a calculated field formula has it, so every other location reports nothing. An input of its
    * own for the same reason as {@link #paneSqlMode}.
    */
   get paneAggregateMode(): boolean | undefined {
      return this.editorContext?.kind === "calcField" ? this.calcType == "aggregate" : undefined;
   }

   /**
    * The Return Type the worksheet Edit/Create Expression dialog currently shows, as the paired
    * agent must see it (bug #81789): the user can change it without clicking OK, and the server
    * only holds the applied type. Only a worksheet expression column has the choice, so every
    * other location reports nothing.
    */
   get paneReturnType(): string | undefined {
      return this.editorContext?.kind === "worksheetExpression" && this.form?.contains("dataType")
         ? this.form.get("dataType").value : undefined;
   }

   isSqlType(): boolean {
      const formulaType = this.form.contains("formulaType") ?
         this.form.get("formulaType").value : this.formulaType;

      return formulaType === FormulaType.SQL || formulaType === ExpressionType.SQL;
   }

   private getFullName(ref: any): string {
      let name: string = ref.name;

      if(ref.ref) {
         name = ref.ref.name;
      }

      let formulaName: string = ref.formulaName;

      if(formulaName != null) {
         const formula: AggregateFormula = AggregateFormula.getFormula(formulaName);

         if(formula && formula.twoColumns && ref.ref2) {
            name = `${formulaName}(${name}, ${ref.ref2.name})`;
         }
         else if(formula && formula.hasN && ref.n > 0) {
            name = `${formulaName}([${name}], ${ref.n})`;
         }
         else {
            name = `${formulaName}(${name})`;
         }
      }

      return name;
   }

   private getAggrExpression(ref: any): string {
      let name: string = ref.ref ? ref.ref.name : ref.name;
      let formulaName: string = ref.formulaName;

      if(ref.formulaName != null) {
         const formula: AggregateFormula = AggregateFormula.getFormula(ref.formulaName);

         if(formula && formula.twoColumns && ref.ref2) {
            name = `${formulaName}([${name}], [${ref.ref2.name}])`;
         }
         else if(formula && formula.hasN && ref.n > 0) {
            name = `${formulaName}([${name}], ${ref.n})`;
         }
         else {
            name = `${formulaName}([${name}])`;
         }
      }

      return name;
   }

   private checkValid() {
      // Aggregate calc field don't support sql expression, don't disable but
      // pop up a warning
      if(this.aggregateOnly && this.form.get("formulaType").value === "SQL") {
         let message = "_#(js:common.calcfieldAggrSqlUnsupport)";
         ComponentTool.showMessageDialog(this.modalService, "_#(js:Warning)", message,
                                         {"ok": "_#(js:OK)"}, {
            backdrop: false,
         }).then(() => false);
      }
      // pop up a warning if "SQL" is selected when invalid.
      else if(this.sqlMergeable === false && this.form.get("formulaType").value === "SQL") {
         let message = "_#(js:common.formulaDataUnmergeable)";
         ComponentTool.showMessageDialog(this.modalService, "_#(js:Warning)", message,
                                         {"ok": "_#(js:OK)"}, {
            backdrop: false,
         }).then(() => false);
      }
   }

   hasMenu(): any {
      return (node) => {
         return "true" == node?.data?.useragg;
      };
   }

   showContextMenu(event: [MouseEvent, TreeNodeModel, TreeNodeModel[]]) {
      let options: DropdownOptions = {
         position: {x: event[0].clientX + 2, y: event[0].clientY + 2},
         contextmenu: true,
         container: this.formElementRef.nativeElement,
      };

      let contextmenu: ActionsContextmenuComponent = this.dropdownService
         .open(ActionsContextmenuComponent, options).componentInstance;
      contextmenu.sourceEvent = event[0];
      contextmenu.actions = this.createActions(event[1])
   }

   private createActions(node: TreeNodeModel): AssemblyActionGroup[] {
      return [
         new AssemblyActionGroup([
            {
               id: () => "delete user aggregate",
               label: () => "_#(js:Delete)",
               icon: () => null,
               enabled: () => true,
               visible: () => node?.data?.useragg == "true",
               action: () => this.deleteAggregate(node)
            }
         ])
      ];
   }

   private deleteAggregate(node: TreeNodeModel) {
      if(!this.aggregates) {
         return;
      }

      let index = this.aggregates.findIndex((agg) => {
         return this.getFullName(agg) == node.label;
      });

      let currentAgg = this.aggregates[index];

      if(currentAgg) {
         if(!currentAgg.classType) {
            currentAgg.classType = "AggregateRef";
         }

         this.aggregateDelete.emit({nref: null, oref: currentAgg});
      }
   }
}
