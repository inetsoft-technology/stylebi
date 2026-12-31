/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
import { NgTemplateOutlet } from "@angular/common";
import { Component, DoCheck, EventEmitter, Input, OnDestroy, OnInit, Output } from "@angular/core";
import { FormsModule } from "@angular/forms";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Tool } from "../../../../../../shared/util/tool";
import { AggregateFormula } from "../../../binding/util/aggregate-formula";
import { XSchema } from "../../../common/data/xschema";
import { GuiTool } from "../../../common/util/gui-tool";
import { DynamicValueModel, ValueTypes } from "../../../vsobjects/model/dynamic-value-model";
import { ColorEditor } from "../../../widget/color-picker/color-editor.component";
import { CustomSelectComponent, CustomSelectOption } from "../../../widget/custom-select/custom-select.component";
import { DynamicValueEditorComponent } from "../../../widget/date-type-editor/dynamic-value-editor.component";
import { DynamicComboBox } from "../../../widget/dynamic-combo-box/dynamic-combo-box.component";
import { DropdownStackService } from "../../../widget/fixed-dropdown/dropdown-stack.service";
import { NumberStepperComponent } from "../../../widget/number-stepper/number-stepper.component";
import { DataOutputPaneModel } from "../../data/vs/data-output-pane-model";
import {
   KPI_CARD_LIMITS, KpiCardChangeDisplay, KpiCardComparison, KpiCardLayout, KpiCardMode, KpiCardModel,
   KpiCardPaneModel, KpiCardPeriod, KpiCardPolarity, KpiCardStripe, KpiCardTargetDisplay, KpiCardThisPeriod, KpiCardTrend
} from "../../data/vs/kpi-card-model";
import { KpiCardPreviewModel } from "../../data/vs/kpi-card-preview-model";
import { TextGeneralPaneModel } from "../../data/vs/text-general-pane-model";
import {
   cardErrors, comparisonOn, hasOwnRules, hasOwnText, isCubeTable, isRow, isShown, KpiCardBlock, KpiCardErrors,
   KpiCardField, KpiCardNumber, missingAt, periodBlock, readTarget, rollingUnits, showNumber, targetOn,
   trendUnitOf, usesN, usesSecondColumn
} from "./kpi-card-checks";
import {
   aggregatesOf, columnOptions, findColumn, isDateColumn, isNumberColumn, keepStored, KpiCardColumnLoader,
   KpiCardColumns, tableOptions, trendAggregatesOf
} from "./kpi-card-columns";
import { KpiCardIconPicker } from "./kpi-card-icon-picker.component";
import { KpiCardLayouts } from "./kpi-card-layouts.component";
import {
   awaitsColumns, changeComparison, changeMode, chooseColumn, completeAggregate, finishTable, finishTrendTable,
   KpiCardMemory, leaveTable, leaveTrendTable, newMemory, settle
} from "./kpi-card-memory";
import { KpiCardPreview } from "./kpi-card-preview.component";

let nextPaneId = 0;

const NONE = "_#(js:None)";

const PERIODS: CustomSelectOption<KpiCardPeriod>[] = [
   { label: "_#(js:Day)", value: "DAY" },
   { label: "_#(js:Week)", value: "WEEK" },
   { label: "_#(js:Month)", value: "MONTH" },
   { label: "_#(js:Quarter)", value: "QUARTER" },
   { label: "_#(js:Year)", value: "YEAR" }
];

// a catalog key can't be put together at run time, so each is written out
const PIECE_LABELS: Record<string, string> = {
   label: "_#(js:composer.vs.kpiCard.piece.label)",
   icon: "_#(js:composer.vs.kpiCard.piece.icon)",
   value: "_#(js:composer.vs.kpiCard.piece.value)",
   unit: "_#(js:composer.vs.kpiCard.piece.unit)",
   direction: "_#(js:composer.vs.kpiCard.piece.direction)",
   change: "_#(js:composer.vs.kpiCard.piece.change)",
   percent: "_#(js:composer.vs.kpiCard.piece.percent)",
   compareLabel: "_#(js:composer.vs.kpiCard.piece.compareLabel)",
   trend: "_#(js:composer.vs.kpiCard.piece.trend)",
   target: "_#(js:composer.vs.kpiCard.piece.target)",
   targetLabel: "_#(js:composer.vs.kpiCard.piece.targetLabel)"
};

const BLOCK_HINTS: Record<KpiCardBlock, string> = {
   cube: "_#(js:composer.vs.kpiCard.hint.cube)",
   dateField: "_#(js:composer.vs.kpiCard.hint.dateField)",
   aggregate: "_#(js:composer.vs.kpiCard.hint.aggregate)"
};

@Component({
   selector: "kpi-card-pane",
   templateUrl: "kpi-card-pane.component.html",
   styleUrls: ["kpi-card-pane.component.scss"],
   providers: [KpiCardColumnLoader],
   imports: [
      NgTemplateOutlet, FormsModule, CustomSelectComponent, DynamicComboBox, DynamicValueEditorComponent, NumberStepperComponent,
      ColorEditor, KpiCardIconPicker, KpiCardPreview, KpiCardLayouts
   ]
})
export class KpiCardPane implements OnInit, DoCheck, OnDestroy {
   @Input() pane: KpiCardPaneModel;
   @Input() data: DataOutputPaneModel;
   // size and padding, for the preview
   @Input() general: TextGeneralPaneModel | null = null;
   // outlives this pane, which goes with its tab
   @Input() memory: KpiCardMemory = newMemory();
   @Input() runtimeId: string;
   @Input() assemblyName: string;
   @Input() variableValues: string[] = [];
   // the card's title is worked out, before Advanced opens or after its OK
   @Input() busy: boolean = false;
   // Advanced was asked for and could not be opened
   @Input() advancedFailed: boolean = false;
   @Output() openAdvanced = new EventEmitter<void>();

   readonly uid = "kpi-card-" + (++nextPaneId) + "-";
   readonly limits = KPI_CARD_LIMITS;
   readonly XSchema = XSchema;

   readonly comparisonLabels: CustomSelectOption<KpiCardComparison>[] = [
      { label: NONE, value: "NONE" },
      { label: "_#(js:composer.vs.kpiCard.previousPeriod)", value: "PREVIOUS_PERIOD" },
      { label: "_#(js:composer.vs.kpiCard.lastPeriods)", value: "LAST_N" },
      { label: "_#(js:composer.vs.kpiCard.lastYear)", value: "LAST_YEAR" }
   ];
   readonly thisPeriods: CustomSelectOption<KpiCardThisPeriod>[] = [
      { label: "_#(js:composer.vs.kpiCard.follow)", value: "FOLLOW" },
      { label: "_#(js:Today)", value: "TODAY" },
      { label: "_#(js:composer.vs.kpiCard.setDate)", value: "DATE" }
   ];
   readonly changeDisplays: CustomSelectOption<KpiCardChangeDisplay>[] = [
      { label: "_#(js:Percent)", value: "PERCENT" },
      { label: "_#(js:composer.vs.kpiCard.difference)", value: "DIFFERENCE" },
      { label: "_#(js:composer.vs.kpiCard.both)", value: "BOTH" }
   ];
   readonly targetDisplays: CustomSelectOption<KpiCardTargetDisplay>[] = [
      { label: "_#(js:composer.vs.kpiCard.progress)", value: "PROGRESS" },
      { label: "_#(js:composer.vs.kpiCard.difference)", value: "DIFFERENCE" }
   ];
   readonly polarities: CustomSelectOption<KpiCardPolarity>[] = [
      { label: "_#(js:composer.vs.kpiCard.higher)", value: "HIGHER_BETTER" },
      { label: "_#(js:composer.vs.kpiCard.lower)", value: "HIGHER_WORSE" }
   ];
   readonly trendLabels: CustomSelectOption<KpiCardTrend>[] = [
      { label: NONE, value: "NONE" },
      { label: "_#(js:richTitle.trend.line)", value: "LINE" },
      { label: "_#(js:richTitle.trend.area)", value: "AREA" },
      { label: "_#(js:richTitle.trend.bars)", value: "BARS" }
   ];
   readonly scales: CustomSelectOption<number>[] = [
      { label: "_#(js:As Is)", value: 1 },
      { label: "_#(js:Thousands)", value: 1000 },
      { label: "_#(js:Millions)", value: 1000000 },
      { label: "_#(js:Billions)", value: 1000000000 }
   ];
   readonly sides: { value: KpiCardStripe, label: string }[] = [
      { value: "TOP", label: "_#(js:Top)" },
      { value: "LEFT", label: "_#(js:Left)" },
      { value: "BOTTOM", label: "_#(js:Bottom)" },
      { value: "RIGHT", label: "_#(js:Right)" }
   ];
   readonly periods = PERIODS;

   // null while a table's columns are read
   columns: KpiCardColumns | null = null;
   trendColumns: KpiCardColumns | null = null;
   tables: CustomSelectOption<string>[] = [];
   trendTables: CustomSelectOption<string>[] = [];
   valueColumns: CustomSelectOption<string>[] = [];
   secondColumns: CustomSelectOption<string>[] = [];
   aggregates: CustomSelectOption<string>[] = [];
   dateFields: CustomSelectOption<string>[] = [];
   previousColumns: CustomSelectOption<string>[] = [];
   targetColumns: CustomSelectOption<string>[] = [];
   trendDates: CustomSelectOption<string>[] = [];
   trendMeasures: CustomSelectOption<string>[] = [];
   trendAggregates: CustomSelectOption<string>[] = [];
   comparisons: CustomSelectOption<KpiCardComparison>[] = [];
   trends: CustomSelectOption<KpiCardTrend>[] = [];
   grayedOut: string[] = [];
   // the preview's answer: the table has more rows than the one that is read
   moreRows: boolean = false;
   // the preview's answer: what the card has too little of to draw its trend
   trendRoom: KpiCardPreviewModel["trendRoom"] | null = null;
   errors: KpiCardErrors = {};
   block: KpiCardBlock | null = null;
   cube: boolean = false;
   date: DynamicValueModel;
   // what the target's field shows; the text being typed isn't fed back to it
   targetText: string | null = null;
   private seenCard: KpiCardModel = null;

   // Esc closes an open list or the window above; without this the dialog would close with it
   private escForList: boolean = false;
   private readonly onEscDown = (event: KeyboardEvent) => {
      if(event.key === "Escape") {
         this.escForList = this.dropdowns.isDropdownOpened() || this.modals.hasOpenModals();
      }
   };
   private readonly onEscUp = (event: KeyboardEvent) => {
      if(event.key === "Escape" && this.escForList) {
         this.escForList = false;
         event.preventDefault();
      }
   };

   constructor(private loader: KpiCardColumnLoader, private dropdowns: DropdownStackService,
               private modals: NgbModal)
   {
   }

   ngOnInit(): void {
      this.fixStoredNulls();
      this.memory.scale = this.memory.scale || (this.data.magnitude ?? 1) !== 1;
      this.readCard();
      this.loadColumns();
      this.loadTrendColumns();
      document.addEventListener("keydown", this.onEscDown, true);
      document.addEventListener("keyup", this.onEscUp, true);
   }

   ngOnDestroy(): void {
      document.removeEventListener("keydown", this.onEscDown, true);
      document.removeEventListener("keyup", this.onEscUp, true);
   }

   // the settings are replaced as a whole when Advanced hands its title back
   ngDoCheck(): void {
      if(this.pane.card !== this.seenCard) {
         this.readCard();
      }
   }

   private readCard(): void {
      const target = this.seenCard?.target;
      this.seenCard = this.pane.card;
      settle(this.pane, this.memory, this.card);
      this.date = dynamicValue(this.card.date);

      // the same target can be half typed
      if(this.card.target !== target) {
         this.targetText = showNumber(this.card.target, this.pane.locale);
      }

      this.refresh();
   }

   // the server sends an unset value as the text "null"
   private fixStoredNulls(): void {
      for(const key of ["table", "column", "aggregate", "with"] as const) {
         if(this.data[key] === "null" || this.data[key] === "") {
            this.data[key] = null;
         }
      }
   }

   get card(): KpiCardModel {
      return this.pane.card;
   }

   get row(): boolean {
      return isRow(this.card);
   }

   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   // ---- what is shown

   get awaitsColumns(): boolean {
      return awaitsColumns(this.memory, this.card);
   }

   get comparisonOn(): boolean {
      return comparisonOn(this.card);
   }

   get targetOn(): boolean {
      return targetOn(this.card);
   }

   get secondColumnShown(): boolean {
      return !this.row && usesSecondColumn(this.data, this.cube);
   }

   get numberShown(): boolean {
      return !this.row && usesN(this.data, this.cube);
   }

   get numberValid(): boolean {
      return Tool.isDynamic(this.data.num) || parseInt(this.data.num, 10) > 0;
   }

   get numberLabel(): string {
      return AggregateFormula.getNPLabel(this.data.aggregate);
   }

   get aggregateDisabled(): boolean {
      return !this.data.table || !this.data.column || !!this.columns && !this.columns.sqlProvider ||
         this.calcField;
   }

   private get calcField(): boolean {
      return !!findColumn(this.columns, this.data.column)?.aggregateCalcField;
   }

   get blockHint(): string | null {
      return !this.row && this.block ? BLOCK_HINTS[this.block] : null;
   }

   get noDates(): boolean {
      return !this.row && !this.cube && !!this.data.table && !!this.columns && !this.columns.failed &&
         !this.columns.columns.some(isDateColumn);
   }

   get filterHint(): boolean {
      return !this.row && !!this.card.dateField &&
         (this.card.comparison !== "NONE" || this.card.trend !== "NONE");
   }

   get comparisonDisabled(): boolean {
      return !!this.block && this.card.comparison === "NONE";
   }

   get trendDisabled(): boolean {
      return !this.row && !!this.block && this.card.trend === "NONE";
   }

   // with a wrong field the preview is still the one before
   get trendRoomHint(): boolean {
      return !!this.trendRoom && !this.invalid;
   }

   get trendFromIncomplete(): boolean {
      return this.row && this.card.trend !== "NONE" &&
         !(this.card.trendTable && this.card.trendDateField && this.card.trendMeasure);
   }

   get comparisonUnits(): CustomSelectOption<KpiCardPeriod>[] {
      return this.card.comparison === "LAST_N" ?
         PERIODS.filter(period => rollingUnits().includes(period.value)) : PERIODS;
   }

   get trendUnit(): KpiCardPeriod {
      return trendUnitOf(this.card);
   }

   get targetPolarity(): KpiCardPolarity {
      return this.card.targetPolarity ?? this.card.polarity;
   }

   get accent(): string {
      return this.card.accent ?? this.pane.defaultAccent;
   }

   missingAt(field: KpiCardField): string[] {
      return missingAt(this.pane, field);
   }

   ownText(field: KpiCardField): boolean {
      return hasOwnText(this.pane, field);
   }

   ownRules(field: KpiCardField): boolean {
      return hasOwnRules(this.pane, field);
   }

   pieceLabel(piece: string): string {
      return PIECE_LABELS[piece] ?? piece;
   }

   get invalid(): boolean {
      return Object.keys(this.errors).length > 0;
   }

   describedBy(...parts: [any, string][]): string | null {
      return parts.filter(([shown]) => shown).map(([, id]) => this.uid + id).join(" ") || null;
   }

   // ---- edits

   private edit(change: () => void): void {
      const before = { ...this.card };
      change();
      settle(this.pane, this.memory, before);

      // out of sight, a wrong value was replaced by the last valid one
      if(!isShown(this.card, "target")) {
         this.targetText = showNumber(this.card.target, this.pane.locale);
      }

      if(!isShown(this.card, "date") && this.date.value !== this.card.date) {
         this.date = dynamicValue(this.card.date);
      }

      this.refresh();
   }

   set<K extends keyof KpiCardModel>(key: K, value: KpiCardModel[K]): void {
      this.edit(() => this.card[key] = value);
   }

   // the new layout has every piece, and the former one is as Advanced left it
   setLayout(layout: KpiCardLayout): void {
      this.edit(() => {
         this.card.layout = layout;
         this.pane.restored = [];
      });
   }

   setText(key: "label" | "unit" | "compareLabel", value: string): void {
      this.set(key, value || null);
   }

   // the stepper itself tells of a typed number only when it is left
   typeNumber(key: KpiCardNumber, event: Event): void {
      const text = (event.target as HTMLInputElement).value;
      this.setNumber(key, text === "" ? null : Number(text));
   }

   setNumber(key: KpiCardNumber, value: number | null): void {
      if(value !== this.card[key]) {
         this.set(key, value);
      }
   }

   takeAnswer(preview: KpiCardPreviewModel): void {
      this.moreRows = !!preview.moreRows;
      this.trendRoom = preview.trendRoom ?? null;
   }

   // it was about another table
   private forgetAnswer(): void {
      this.moreRows = false;
      this.trendRoom = null;
   }

   setMode(mode: KpiCardMode): void {
      const table = this.data.table;
      this.forgetAnswer();
      this.edit(() => changeMode(this.card, this.data, this.memory, mode, this.cube, this.calcField));

      if(this.data.table !== table || this.memory.left[mode]) {
         this.loadColumns();
      }
   }

   setTable(table: string | null): void {
      if((table || null) === (this.data.table || null)) {
         return;
      }

      this.forgetAnswer();
      this.edit(() => leaveTable(this.card, this.data, this.memory, table, this.columns));
      this.loadColumns();
   }

   setColumn(column: string | null): void {
      this.edit(() => {
         const first = this.columns?.columns[0]?.value ?? null;
         chooseColumn(this.card, this.data, column ?? first, this.columns);
         completeAggregate(this.card, this.data, this.cube, this.columns);
      });
   }

   setAggregate(aggregate: string | null): void {
      this.edit(() => {
         this.data.aggregate = aggregate ?? this.aggregates[0]?.value ?? null;
         completeAggregate(this.card, this.data, this.cube, this.columns);

         if(this.numberShown && !this.data.num) {
            this.data.num = "1";
         }
      });
   }

   setSecondColumn(column: string | null): void {
      this.edit(() => this.data.with = column ?? this.secondColumns[0]?.value ?? null);
   }

   setNum(text: string | null, commit: boolean): void {
      this.edit(() => this.data.num = !commit || Tool.isDynamic(text) ? text :
         String(Math.max(1, parseInt(text, 10) || 1)));
   }

   setScale(scale: number): void {
      this.data.magnitude = scale;
   }

   setComparison(comparison: KpiCardComparison): void {
      this.edit(() => changeComparison(this.card, this.memory, comparison));
   }

   setDate(): void {
      this.set("date", this.date.value || null);
   }

   typeTarget(text: string): void {
      this.set("target", readTarget(text, this.pane.locale));
   }

   setTarget(text: string | null): void {
      this.typeTarget(text);
      this.targetText = showNumber(this.card.target, this.pane.locale);
   }

   setTrendUnit(unit: KpiCardPeriod): void {
      this.set("trendUnit", unit === this.card.comparisonUnit ? null : unit);
   }

   setTrendTable(table: string | null): void {
      if((table || null) === (this.card.trendTable || null)) {
         return;
      }

      this.edit(() => leaveTrendTable(this.card, this.memory, table));
      this.loadTrendColumns();
   }

   setStripe(side: KpiCardStripe, on: boolean): void {
      this.set("stripes", this.sides.map(({ value }) => value)
         .filter(value => value === side ? on : this.card.stripes.includes(value)));
   }

   setAccent(color: string | null): void {
      this.set("accent", color || null);
   }

   restore(piece: string, on: boolean): void {
      this.pane.restored = this.pane.restored.filter(id => id !== piece).concat(on ? [piece] : []);
   }

   // ---- lists

   // goes on when the form is left for another tab, so that a change of table is always finished
   private loadColumns(): void {
      const table = this.data.table;
      this.columns = null;
      this.cube = isCubeTable(this.data.targetTree, table);
      this.refresh();
      this.loader.load(this.runtimeId, table, this.cube).subscribe(columns => {
         if(this.data.table !== table) {
            return;
         }

         this.columns = columns;

         if(this.memory.left[this.card.mode]) {
            this.edit(() => finishTable(this.card, this.data, this.memory, this.cube, columns));
            return;
         }

         // what is saved with the binding depends on the column's own type
         const column = findColumn(columns, this.data.column);

         if(column && !this.cube) {
            this.data.columnType = column.type;
         }

         this.refresh();
      });
   }

   private loadTrendColumns(): void {
      const table = this.card.trendTable;
      this.trendColumns = null;
      this.refresh();
      this.loader.load(this.runtimeId, table, false).subscribe(columns => {
         if(this.card.trendTable !== table) {
            return;
         }

         this.trendColumns = columns;

         if(this.memory.leftTrend) {
            this.edit(() => finishTrendTable(this.card, this.memory, columns));
         }
         else {
            this.refresh();
         }
      });
   }

   /** Works out again everything that hangs on the settings. */
   refresh(): void {
      const { card, data } = this;
      const none = [{ label: NONE, value: null }];
      this.cube = isCubeTable(data.targetTree, data.table);
      this.errors = cardErrors(card);
      this.block = this.row ? null : periodBlock(card, data, this.cube, this.calcField);
      this.grayedOut = this.grayedOutNames();
      this.tables = none.concat(keepStored(tableOptions(data.targetTree, !this.row), data.table, true));
      this.trendTables = none.concat(keepStored(tableOptions(data.targetTree, false), card.trendTable, true));

      const all = this.columns?.columns ?? [];
      const known = !!this.columns && !this.columns.failed;
      const plain = all.filter(column => !column.aggregateCalcField);
      const list = (from: typeof all, stored: string | null) =>
         keepStored(columnOptions(from, this.grayedOut), stored, known);
      this.valueColumns = list(this.row ? plain : all, data.column);
      this.secondColumns = list(plain, data.with);
      this.dateFields = none.concat(list(plain.filter(isDateColumn), card.dateField));
      this.previousColumns = none.concat(list(plain.filter(isNumberColumn), card.previousColumn));
      this.targetColumns = [{ label: "_#(js:composer.vs.kpiCard.targetTyped)", value: null }]
         .concat(list(plain.filter(isNumberColumn), card.targetColumn));
      this.aggregates = keepStored(aggregatesOf(findColumn(this.columns, data.column)), data.aggregate, false);

      const trendColumns = this.trendColumns?.columns ?? [];
      const trendKnown = !!this.trendColumns && !this.trendColumns.failed;
      this.trendDates = keepStored(
         columnOptions(trendColumns.filter(isDateColumn)), card.trendDateField, trendKnown);
      this.trendMeasures = keepStored(
         columnOptions(trendColumns.filter(isNumberColumn)), card.trendMeasure, trendKnown);
      this.trendAggregates = keepStored(
         trendAggregatesOf(findColumn(this.trendColumns, card.trendMeasure)), card.trendAggregate, false);

      this.comparisons = this.comparisonLabels.map(option => ({
         ...option, disabled: !!this.block && option.value !== "NONE" && option.value !== card.comparison
      }));
      this.trends = this.trendLabels.map(option => ({
         ...option, disabled: !!this.block && option.value !== "NONE" && option.value !== card.trend
      }));
   }

   private grayedOutNames(): string[] {
      return (this.data.grayedOutFields ?? [])
         .filter(field => this.data.logicalModel || field.entity === this.data.table)
         .map(field => this.data.logicalModel ? field.name.replace(".", ":") : field.attribute);
   }
}

function dynamicValue(value: string | null): DynamicValueModel {
   return {
      value, type: value?.startsWith("$(") ? ValueTypes.VARIABLE :
         value?.startsWith("=") ? ValueTypes.EXPRESSION : ValueTypes.VALUE
   };
}
