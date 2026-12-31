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
import { NgTemplateOutlet } from "@angular/common";
import { FormsModule } from "@angular/forms";
import {
   afterNextRender, Component, ElementRef, EventEmitter, Injector, Input, Output, ViewChild
} from "@angular/core";
import { NgbModal, NgbModalOptions } from "@ng-bootstrap/ng-bootstrap";
import { FontInfo, FormatInfoModel } from "../../../common/data/format-info-model";
import { FormulaType } from "../../../common/data/formula-type";
import { ComponentTool } from "../../../common/util/component-tool";
import { FormatTool } from "../../../common/util/format-tool";
import { GuiTool } from "../../../common/util/gui-tool";
import { FormattingPane } from "../../../format/objects/formatting-pane.component";
import { DropdownView } from "../../../widget/dropdown-view/dropdown-view.component";
import { DynamicComboBox } from "../../../widget/dynamic-combo-box/dynamic-combo-box.component";
import { ScriptPaneTreeModel } from "../../../widget/dialog/script-pane/script-pane-tree-model";
import { FontPane } from "../../../widget/font-pane/font-pane.component";
import { CustomSelectOption, CustomSelectComponent } from "../../../widget/custom-select/custom-select.component";
import { NumberStepperComponent } from "../../../widget/number-stepper/number-stepper.component";
import {
   getLegendSymbolShape, LegendSymbolShape, legendSymbolShapeOptions, LegendSymbolShapeModel,
   setLegendSymbolShape
} from "../../../graph/dialog/legend-symbol-shape";
import {
   FormulaEditorDialog
} from "../../../widget/formula-editor/formula-editor-dialog.component";
import {
   RichTitleCellDraft, RichTitleDraft, RichTitleFinding, RichTitleIcon, RichTitleLegendSymbolEdits,
   RichTitleLegendSymbols, RichTitlePolarity, RichTitleRunDraft,
   RichTitleRunType, RichTitleSeriesOption, RichTitleShape, RichTitleTextValue, RichTitleTone,
   RichTitleTrendType
} from "./rich-title-draft";
import { injectDefaultFill, injectTitleCaps } from "./rich-title-capabilities";
import {
   findingText, PointerNote, pointerNote, pointerText, shownFindings, TrapKind, trapNotes, trapText
} from "./rich-title-checks";
import {
   driverFieldShown, driverUsers, hideLabel, isUneditedPair, replaceWithPair, setPolarity,
   showsLeadingDriver, useDirectionSymbol
} from "./rich-title-rule-ops";
import {
   capMessage, convertRun, coveringCell, FOOTER_PLACES, insertSeriesDot, isInfoSymbol,
   isSeriesColor, isShapesRun, LAST_UPDATED, legendSymbolSizeOutOfRange,
   moveRunToColumn, PROGRESS_BAR,
   RICH_TITLE_CAPS, runNameError, SHAPE_SIZES, showsSeriesDot, sourceLabel,
   spansFillColumn, TREND_TYPES
} from "./rich-title-draft-ops";
import { BadgeColors, RichTitleBadgeColorField } from "./rich-title-badge-color-field.component";
import {
   cellInk, RichTitleColorField, shownColor
} from "./rich-title-color-field.component";

import { iconLabel, ICON_NAMES } from "./rich-title-icons";

const FORMAT_TYPE = "inetsoft.web.adhoc.model.FormatInfoModel";

export const SHAPES: { value: RichTitleShape, label: string }[] = [
   { value: "AUTO", label: "_#(js:Auto)" },
   { value: "UP", label: "_#(js:richTitle.shape.up)" },
   { value: "DOWN", label: "_#(js:richTitle.shape.down)" },
   { value: "FLAT", label: "_#(js:Flat)" },
   { value: "DOT", label: "_#(js:Dot)" },
   { value: "INFO", label: "_#(js:Info)" }
];

// an info symbol never leads a badge
const LEADING_SHAPES = SHAPES.filter(s => s.value !== "INFO");

// the sizes of an icon or a trend
export type ShapeSize = keyof typeof SHAPE_SIZES;

export interface RunColumnOption {
   index: number;
   label: string;
   disabled: boolean;
}

@Component({
   selector: "rich-title-run-pane",
   templateUrl: "rich-title-run-pane.component.html",
   styleUrls: [
      "rich-title-warning-line.scss", "rich-title-groups.scss", "rich-title-run-pane.component.scss"
   ],
   imports: [
      DropdownView, DynamicComboBox, FontPane, FormattingPane, FormsModule, NgTemplateOutlet,
      CustomSelectComponent, NumberStepperComponent, RichTitleColorField, RichTitleBadgeColorField
   ]
})
export class RichTitleRunPane {
   // Modern visualization only: font and format open as the Format panel's popups
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   // the Format panel's field labels
   fontLabel(font: FontInfo): string {
      return FormatTool.getFontString(<FormatInfoModel> { font });
   }

   get formatLabel(): string {
      return FormatTool.getFormatString(this.run.format);
   }

   @Input() draft: RichTitleDraft;
   @Input() cell: RichTitleCellDraft;
   private _run: RichTitleRunDraft;

   @Input() set run(run: RichTitleRunDraft) {
      // an opened Driver closes once another run is selected
      if(run !== this._run) {
         this.driverOpenedFor = null;
         this.barRangeNote = null;
         this.shapeRangeNote = null;
      }

      this._run = run;
   }

   get run(): RichTitleRunDraft {
      return this._run;
   }

   @Input() vsId: string;
   @Input() variableValues: string[] = [];
   @Input() scriptTreeModel: ScriptPaneTreeModel = null;

   // a footer has no tooltip
   get shapes(): typeof SHAPES {
      return this.titleCaps().footer ? LEADING_SHAPES : SHAPES;
   }

   readonly sourceLabel = sourceLabel;

   get isTime(): boolean {
      return this.run.source === LAST_UPDATED;
   }

   readonly leadingShapes = LEADING_SHAPES;
   @Input() tones: RichTitleTone[] = [];
   @Input() dark: boolean = false;
   @Input() series: RichTitleSeriesOption[] = null;
   // what a run without a box text colour draws, as #rrggbb
   @Input() titleInk: string | null = null;
   @Input() findings: RichTitleFinding[] = [];
   @Input() textValues: RichTitleTextValue[] = [];
   @Input() objectId: string;
   // the server's icons, empty where they aren't offered
   @Input() icons: RichTitleIcon[] = [];
   // the chart's plot gives the key no entries
   @Input() keyEmpty: boolean = false;
   @Input() legendSymbols: RichTitleLegendSymbols | null = null;
   @Input() symbolEdits: RichTitleLegendSymbolEdits | null = null;
   @Output() symbolEditsChange = new EventEmitter<RichTitleLegendSymbolEdits | null>();
   @Output() changed = new EventEmitter<void>();
   @Output() selectRun = new EventEmitter<{ run: RichTitleRunDraft, focus: boolean }>();
   readonly titleCaps = injectTitleCaps();
   private readonly defaultFill = injectDefaultFill();
   readonly pointerText = pointerText;
   readonly trapText = trapText;
   // the expression field whose Text value list is open
   openMenu: string = null;
   tipsOpen = false;
   // the field whose link row was last used to open or close the tips
   private tipsField: string = null;
   // the text run whose Driver field was opened by hand
   driverOpenedFor: RichTitleRunDraft | null = null;

   get tipsHost(): string | null {
      const shown: string[] = [];

      if(this.run.type !== "symbol" && !this.isShapes && !this.run.source) {
         shown.push("value");
      }

      if(this.isProgress) {
         shown.push("target");
      }

      if(this.run.type === "badge" && showsLeadingDriver(this.run)) {
         shown.push("leadingDriver");
      }

      if(this.driverShown) {
         shown.push("driver");
      }

      return shown.includes(this.tipsField) ? this.tipsField : shown[0] || null;
   }

   get driverShown(): boolean {
      return driverFieldShown(this.run, this.driverOpenedFor === this.run);
   }

   get driverUsersText(): string {
      const users = driverUsers(this.run, this.titleCaps().seriesColours);

      if(users.length > 0) {
         return "_#(js:Used by:) " + users.join(", ");
      }

      // a bar hides on its own data
      if(this.isProgress || this.isTrend) {
         return "_#(js:Highlight rules read this number.)";
      }

      // a text run or an icon has no Auto symbol to read it
      return this.run.type === "text" || this.isIcon ?
         "_#(js:Highlight rules and Hide when missing read this number.)" :
         "_#(js:Highlight rules, Hide when missing and Auto symbols read this number.)";
   }

   get hideText(): string {
      return hideLabel(this.run, this.titleCaps().seriesColours);
   }

   get driverTip(): string {
      if(this.isShapes) {
         return "_#(js:The number that highlight rules check, so the run can react to a value it doesn't show.)";
      }

      return this.isProgress ?
         "_#(js:The number that highlight rules check. Leave it empty to use the ratio of value to target.)" :
         "_#(js:The number that highlight rules, Hide and Auto symbols check, so the run can react to a value it doesn't show.)";
   }

   // a bar hides on its own value and target
   get hideTip(): string {
      return this.isProgress ?
         "_#(js:Missing means the value or the target is empty, NaN, infinite or not a number, or the target is zero or negative. A line or cell left empty takes no space.)" :
         this.titleCaps().texts.missing;
   }

   get polarityNote(): boolean {
      return isUneditedPair(this.run);
   }

   openDriver(): void {
      this.driverOpenedFor = this.run;
      // the button goes with its line, so the field it reveals takes focus
      afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(
         "#rich-title-driver input")?.focus(), { injector: this.injector });
   }

   toggleTips(field: string): void {
      this.tipsField = field;
      this.tipsOpen = !this.tipsOpen;
   }
   @ViewChild("valueBox") valueBox: DynamicComboBox;
   @ViewChild("driverBox") driverBox: DynamicComboBox;
   readonly showsLeadingDriver = showsLeadingDriver;
   // the run whose dot the cap refused
   private dotBlocked: RichTitleRunDraft = null;

   constructor(private modalService: NgbModal, private host: ElementRef<HTMLElement>,
               private injector: Injector)
   {
   }

   get isInfo(): boolean {
      return isInfoSymbol(this.run);
   }

   get isKey(): boolean {
      return this.run?.type === "key";
   }

   get isProgress(): boolean {
      return this.run?.type === "progress";
   }

   get isIcon(): boolean {
      return this.run?.type === "icon";
   }

   get isTrend(): boolean {
      return this.run?.type === "trend";
   }

   get isShapes(): boolean {
      return isShapesRun(this.run);
   }

   readonly iconLabel = iconLabel;
   readonly trendTypes = TREND_TYPES;
   readonly shapeSizes = SHAPE_SIZES;
   // the size whose typed value is out of range, until it is committed
   shapeRangeNote: ShapeSize | null = null;

   // a stored name that isn't in the list stays on offer
   get iconNames(): string[] {
      const names = this.icons.length > 0 ? this.icons.map(icon => icon.name) : ICON_NAMES;
      return names.includes(this.run.icon) ? names : [this.run.icon ?? "", ...names];
   }

   setIcon(name: string): void {
      this.run.icon = name;
      this.changed.emit();
   }

   setIconCircle(on: boolean): void {
      this.run.iconCircle = on;
      this.changed.emit();
   }

   setTrendType(type: string): void {
      this.run.trendType = <RichTitleTrendType> type;
      this.changed.emit();
   }

   setEndDot(on: boolean): void {
      this.run.endDot = on;
      this.changed.emit();
   }

   get trendFixed(): boolean {
      return this.run.trendWidth > 0;
   }

   setTrendWidthMode(mode: string): void {
      this.shapeRangeNote = null;
      this.run.trendWidth = mode === "fixed" ? SHAPE_SIZES.trendWidth.preset : 0;
      this.changed.emit();
   }

   typedShapeSize(size: ShapeSize, text: string): void {
      const value = Number(text);
      const { min, max } = SHAPE_SIZES[size];
      this.shapeRangeNote = text != null && text.trim() !== "" &&
         !(value >= min && value <= max) ? size : null;
   }

   // the stepper commits a number clamped to the range
   setShapeSize(size: ShapeSize, px: number): void {
      this.shapeRangeNote = null;

      if(Number.isFinite(px) && Math.round(px) !== this.run[size]) {
         this.run[size] = Math.round(px);
         this.changed.emit();
      }
   }

   readonly barSizes = PROGRESS_BAR;
   // the bar size whose typed value is out of range, until it is committed
   barRangeNote: "width" | "height" | null = null;

   get barFixed(): boolean {
      return this.run.barWidth > 0;
   }

   // a Fill bar grows only where a Fill column gives way
   get barGrows(): boolean {
      return spansFillColumn(this.draft, this.cell);
   }

   // what an unset bar colour draws
   get barInk(): string {
      return this.defaultFill(this.dark);
   }

   get trackInk(): string | null {
      return shownColor("tone:muted", this.tones, this.dark, "background");
   }

   setTarget(target: string): void {
      this.run.target = target == null ? "" : target;
      this.changed.emit();
   }

   setBarWidthMode(mode: string): void {
      this.barRangeNote = null;
      this.run.barWidth = mode === "fixed" ? PROGRESS_BAR.fixedWidth : 0;
      this.changed.emit();
   }

   typedBarSize(size: "width" | "height", text: string): void {
      const value = Number(text);
      const min = size === "width" ? PROGRESS_BAR.minWidth : PROGRESS_BAR.minHeight;
      const max = size === "width" ? PROGRESS_BAR.maxWidth : PROGRESS_BAR.maxHeight;
      const out = text != null && text.trim() !== "" && (!Number.isFinite(value) ||
         value < min || value > max);
      this.barRangeNote = out ? size : null;
   }

   // the stepper commits a number clamped to the range
   setBarWidth(px: number): void {
      this.barRangeNote = null;

      if(Number.isFinite(px) && Math.round(px) !== this.run.barWidth) {
         this.run.barWidth = Math.round(px);
         this.changed.emit();
      }
   }

   setBarHeight(px: number): void {
      this.barRangeNote = null;

      if(Number.isFinite(px) && Math.round(px) !== this.run.barHeight) {
         this.run.barHeight = Math.round(px);
         this.changed.emit();
      }
   }

   setTrack(color: string | null): void {
      this.run.track = color;
      this.changed.emit();
   }

   get showsLegendSymbols(): boolean {
      return this.titleCaps().legends && this.isKey && !this.keyEmpty &&
         this.legendSymbols?.legends.length > 0;
   }

   get shownSymbolSize(): number {
      return this.symbolEdits?.symbolSize ?? this.legendSymbols?.symbolSize;
   }

   get symbolSizeOutOfRange(): boolean {
      return legendSymbolSizeOutOfRange(this.shownSymbolSize);
   }

   get shownSymbolShape(): LegendSymbolShape {
      return getLegendSymbolShape(this.shownShape());
   }

   get symbolShapeOptions(): CustomSelectOption<LegendSymbolShape>[] {
      return legendSymbolShapeOptions(!!this.legendSymbols?.dotVisible);
   }

   setSymbolSize(value: number): void {
      if(!Number.isFinite(value)) {
         return;
      }

      this.emitSymbolEdits(Math.round(value), this.shownShape());
   }

   setSymbolShape(shape: LegendSymbolShape): void {
      const scratch = this.shownShape();
      setLegendSymbolShape(scratch, shape);
      this.emitSymbolEdits(this.shownSymbolSize, scratch);
   }

   // the shown shape values: the edit, else the stored one
   private shownShape(): LegendSymbolShapeModel {
      return {
         symbolRoundCorners: this.symbolEdits?.symbolRoundCorners ??
            !!this.legendSymbols?.symbolRoundCorners,
         symbolDot: this.symbolEdits?.symbolDot ?? !!this.legendSymbols?.symbolDot,
         symbolDotVisible: !!this.legendSymbols?.dotVisible
      };
   }

   // keeps only the fields that differ from the stored values
   private emitSymbolEdits(size: number, shape: LegendSymbolShapeModel): void {
      const stored = this.legendSymbols;
      const edits: RichTitleLegendSymbolEdits = { legends: stored.legends };
      let changed = false;

      if(size !== stored.symbolSize) {
         edits.symbolSize = size;
         changed = true;
      }

      if(shape.symbolRoundCorners !== !!stored.symbolRoundCorners) {
         edits.symbolRoundCorners = shape.symbolRoundCorners;
         changed = true;
      }

      if(shape.symbolDot !== !!stored.symbolDot) {
         edits.symbolDot = shape.symbolDot;
         changed = true;
      }

      this.symbolEditsChange.emit(changed ? edits : null);
   }

   get valueRunTitle(): string {
      return this.titleCaps().texts.valueRun ??
         "_#(js:For a key number. When there is too little room, text after this run is cut first. Then the run shrinks, but not below the title font size, and a number of 1,000 or more takes a short form such as 4.82M. In an Auto column, a value that still doesn't fit is replaced by an ellipsis.)";
   }

   // Inherit's tooltip
   get inheritTitle(): string | null {
      return this.titleCaps().footer ? null :
         this.titleCaps().texts.inheritedColour ??
         "_#(js:Uses the cell box's text colour if it has one, otherwise the title's text colour.)";
   }

   // what Inherit draws: muted for an info symbol or a key, else the box's or the title's ink
   get inheritedInk(): string | null {
      return this.isInfo || this.isKey ?
         shownColor("tone:muted", this.tones, this.dark, "text") :
         cellInk(this.cell, this.tones, this.dark, this.titleInk);
   }

   // what an empty Driver does to a symbol: no value to fall back on, only a bound series
   get driverNote(): string | null {
      if(this.isShapes) {
         return "_#(js:Empty means no change.)";
      }

      if(this.run.type !== "symbol") {
         return null;
      }

      const series = this.titleCaps().seriesColours && isSeriesColor(this.run.foreground);
      return this.run.hideWhenEmpty && !series ?
         "_#(js:Empty hides the symbol.)" : "_#(js:Empty means no change.)";
   }

   get showsAddDot(): boolean {
      return this.titleCaps().seriesColours && showsSeriesDot(this.cell, this.run);
   }

   get dotCapNote(): string | null {
      const full = !!this.cell && this.cell.runs.length >= RICH_TITLE_CAPS.runsPerCell;
      return full && !!this.dotBlocked && this.dotBlocked === this.run ?
         capMessage("runs") : null;
   }

   get pointer(): PointerNote | null {
      return pointerNote(this.cell, this.run);
   }

   get capText(): string {
      return capMessage("runs");
   }

   pointerButton(note: PointerNote): string {
      switch(note.action) {
      case "leading":
         return "_#(js:Use as leading symbol)";
      case "auto":
         return "+ _#(js:Auto symbol before it)";
      default:
         return note.up ? "_#(js:Use the Up symbol)" : "_#(js:Use the Down symbol)";
      }
   }

   trapKinds(expression: string | null): TrapKind[] {
      return trapNotes(expression);
   }

   // a bar has no text to show in place of its value
   findingText(finding: RichTitleFinding): string {
      return this.isProgress ? findingText(finding, this.titleCaps(), false) :
         findingText(finding, this.titleCaps());
   }

   fieldFindings(field: string): RichTitleFinding[] {
      return shownFindings(this.findings).filter(f => f.field === field && !f.rule);
   }

   fixPointer(): void {
      const next = useDirectionSymbol(this.draft, this.cell, this.run);

      if(next) {
         this.changed.emit();
         // the button goes with its note, so the selected run's field takes focus
         this.selectRun.emit({ run: next, focus: true });
      }
   }

   toggleMenu(field: string): void {
      this.openMenu = this.openMenu === field ? null : field;
   }

   useTextValue(field: "value" | "target" | "driver" | "leadingDriver", name: string): void {
      const expression = "=" + name + ".value";
      this.openMenu = null;

      if(field === "value") {
         this.setValue(expression);
      }
      else if(field === "target") {
         this.setTarget(expression);
      }
      else if(field === "driver") {
         this.setDriver(expression);
      }
      else {
         this.setLeadingDriver(expression);
      }

      // the picked item goes with the menu, so focus returns to the field's toggle
      afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(
         `.rich-title-text-values-link[data-field="${field}"]`)?.focus(),
         { injector: this.injector });
   }

   addDot(): void {
      if(insertSeriesDot(this.draft, this.cell, this.run)) {
         this.dotBlocked = null;
         this.changed.emit();
      }
      else {
         this.dotBlocked = this.run;
      }
   }

   setTooltip(text: string): void {
      this.run.tooltip = text == null || text === "" ? null : text;
      this.changed.emit();
   }

   editTooltip(): void {
      const text = this.run.tooltip || "";
      const options: NgbModalOptions = { windowClass: "formula-dialog", backdrop: "static" };
      const dialog: FormulaEditorDialog = ComponentTool.showDialog(this.modalService,
         FormulaEditorDialog, (result: any) => {
            const expression: string = (result?.expression || "").trim();

            // an empty result keeps literal text and clears an expression
            if(expression === "") {
               if(text.startsWith("=")) {
                  this.setTooltip(null);
               }

               return;
            }

            this.setTooltip(expression.startsWith("=") ? expression : "=" + expression);
         }, options);
      dialog.resizeable = true;
      dialog.vsId = this.vsId;
      dialog.assemblyName = this.objectId;
      // literal text is no expression to start from
      dialog.expression = text.startsWith("=") ? text.substring(1) : "";
      dialog.nameVisible = false;
      dialog.returnTypeVisible = false;
      dialog.isCondition = true;
      dialog.columnTreeRoot = this.scriptTreeModel?.columnTree;
      dialog.functionTreeRoot = this.scriptTreeModel?.functionTree;
      dialog.operatorTreeRoot = this.scriptTreeModel?.operatorTree;
      dialog.scriptDefinitions = this.scriptTreeModel?.scriptDefinitions;
      dialog.formulaType = FormulaType.SCRIPT;
   }

   async setPolarity(select: HTMLSelectElement): Promise<void> {
      const value = select.value;
      const polarity = value === "NONE" ? null : <RichTitlePolarity> value;

      if(setPolarity(this.run, polarity) === "ask") {
         // a dismissed or rejected confirm changes nothing
         const answer = await ComponentTool.showConfirmDialog(this.modalService,
            "_#(js:Polarity)",
            "_#(js:Replace this badge's rules with the Better / Worse pair?)",
            {"yes": "_#(js:Yes)", "no": "_#(js:No)"})
            .catch(() => null);

         if(answer === "yes") {
            replaceWithPair(this.run, polarity);
         }
         else if(answer === "no") {
            this.run.polarity = polarity;
         }
         else {
            select.value = this.run.polarity || "NONE";
            return;
         }
      }

      this.changed.emit();
   }

   // one setting for every info symbol in the title
   setInfoFootnote(on: boolean): void {
      this.draft.infoFootnote = on;
      this.changed.emit();
   }

   setValueRun(on: boolean): void {
      this.run.valueRun = on;
      this.changed.emit();
   }

   setSigned(on: boolean): void {
      if(on) {
         this.run.signed = true;
      }
      else {
         delete this.run.signed;
      }

      this.changed.emit();
   }

   setHideWhenEmpty(on: boolean): void {
      this.run.hideWhenEmpty = on;
      this.changed.emit();
   }

   setLeadingDriver(driver: string): void {
      this.run.leadingDriver = driver == null || driver.trim() === "" ? null : driver;
      this.changed.emit();
   }

   focusValue(select = false): void {
      const box = this.run?.type === "symbol" ? this.driverBox : this.valueBox;
      const input: HTMLElement = box?.textInput?.nativeElement;

      const host = this.host.nativeElement;
      // an expression's input isn't the combo box's text input
      const expression = host.querySelector<HTMLElement>(this.run?.type === "symbol" ?
         "#rich-title-driver input" : "#rich-title-value input");
      // an info symbol shows no driver, a key no value
      const target = input ?? expression ?? host.querySelector<HTMLElement>(
         "#rich-title-shape, #rich-title-icon, #rich-title-trend-type, #rich-title-font-mode");
      target?.focus();

      if(select && input instanceof HTMLInputElement) {
         const apply = () => {
            if(document.activeElement === input) {
               input.select();
            }
         };

         // the combo box writes its value after this call, which would drop the selection
         apply();
         setTimeout(apply);
      }
   }

   get nameError(): string | null {
      return runNameError(this.draft, this.run);
   }

   setName(name: string): void {
      this.run.name = name;
      this.changed.emit();
   }

   trimName(): void {
      this.run.name = this.run.name?.trim() ?? this.run.name;
   }

   setType(type: RichTitleRunType): void {
      convertRun(this.run, type);
      this.changed.emit();
   }

   setShape(shape: string): void {
      this.run.shape = shape === "NONE" ? null : <RichTitleShape> shape;
      this.changed.emit();
   }

   setDriver(driver: string): void {
      this.run.driver = driver == null || driver.trim() === "" ? null : driver;
      // a cleared field stays until another run is selected
      this.driverOpenedFor = this.run;
      this.changed.emit();
   }

   setSizeMode(mode: string): void {
      this.setFontMode(mode === "pixels" ? "custom" : "inherit");
   }

   private static validSize(text: string): number | null {
      const size = Number(text);
      return text.trim() !== "" && Number.isInteger(size) && size >= 1 && size <= 999 ?
         size : null;
   }

   setSize(input: HTMLInputElement): void {
      const size = RichTitleRunPane.validSize(input.value);

      if(size != null && this.run.font) {
         this.run.font.fontSize = String(size);
         this.changed.emit();
      }
   }

   commitSize(input: HTMLInputElement): void {
      // an entry that was ignored while typing shows the stored size again
      if(this.run.font && RichTitleRunPane.validSize(input.value) == null) {
         input.value = this.run.font.fontSize;
      }
   }

   setBadgeColors(colors: BadgeColors): void {
      this.run.background = colors.background;
      this.run.foreground = colors.foreground;
      this.changed.emit();
   }

   get columns(): RunColumnOption[] {
      return this.draft.columns.map((_, index) => {
         const cover = coveringCell(this.draft, this.cell.row, index);
         const target = cover ? null : this.draft.cells.find(
            c => c !== this.cell && c.row === this.cell.row && c.col === index);
         const full = !!target && target.runs.length >= RICH_TITLE_CAPS.runsPerCell;
         const name = (this.titleCaps().footer ? FOOTER_PLACES[index] : null) ?? String(index + 1);

         return {
            index,
            label: cover ?
               `${name} (_#(js:Covered by the cell in row) ${cover.row + 1}, ` +
                  `_#(js:column) ${cover.col + 1})` :
               full ? `${name} (${capMessage("runs")})` : name,
            disabled: !!cover || full
         };
      });
   }

   setValue(value: string): void {
      this.run.value = value == null ? "" : value;
      this.changed.emit();
   }

   setNullText(text: string): void {
      this.run.nullText = text === "" ? null : text;
      this.changed.emit();
   }

   setFormatMode(mode: string): void {
      if(mode === "format" && !this.run.format) {
         this.run.format = <FormatInfoModel> {
            type: FORMAT_TYPE, color: null, backgroundColor: null, font: null, align: null,
            format: null
         };
      }
      else if(mode !== "format") {
         this.run.format = null;
      }

      this.changed.emit();
   }

   setFontMode(mode: string): void {
      if(mode === "custom" && !this.run.font) {
         const font = new FontInfo();
         font.fontFamily = "Default";
         font.fontSize = "11";
         font.fontStyle = "normal";
         font.fontWeight = "normal";
         font.fontUnderline = "normal";
         font.fontStrikethrough = "normal";
         this.run.font = font;
      }
      else if(mode !== "custom") {
         this.run.font = null;
      }

      this.changed.emit();
   }

   setColor(color: string | null): void {
      this.run.foreground = color;
      this.changed.emit();
   }

   setColumn(select: HTMLSelectElement): void {
      if(moveRunToColumn(this.draft, this.cell, this.run, +select.value)) {
         this.cell = this.draft.cells.find(c => c.runs.includes(this.run));
         this.changed.emit();
      }
      else {
         // the run stays put, so show its column again
         select.value = String(this.cell.col);
      }
   }

   setSpaceBefore(on: boolean): void {
      this.run.spaceBefore = on;
      this.changed.emit();
   }

   setBreakBefore(on: boolean): void {
      this.run.breakBefore = on;
      this.changed.emit();
   }
}
