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
   ChangeDetectorRef,
   Component,
   ElementRef,
   EventEmitter,
   Input,
   Output,
   ViewChild
} from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Observable } from "rxjs";
import { GuiTool } from "../../../../common/util/gui-tool";
import { FIXED_DROPDOWN_REFIT_EVENT } from "../../../../widget/fixed-dropdown/fixed-dropdown.component";
import { UIContextService } from "../../../../common/services/ui-context.service";
import { Tool } from "../../../../../../../shared/util/tool";
import { ModelService } from "../../../../widget/services/model.service";
import {
   CalcConstant,
   CalculateInfo,
   ChangeCalcInfo,
   CompoundGrowthCalcInfo,
   MovingCalcInfo,
   PercentCalcInfo,
   RunningTotalCalcInfo,
   ValueOfCalcInfo
} from "../../../data/chart/calculate-info";
import { ChartAggregateRef } from "../../../data/chart/chart-aggregate-ref";
import { BindingService } from "../../../services/binding.service";
import { AggregateFormula } from "../../../util/aggregate-formula";
import { AssetUtil } from "../../../util/asset-util";
import { CalculatePaneDialog } from "./calculate-pane-dialog.component";
import { DimensionInfo } from "../../../data/dimension-info";
import { ComponentTool } from "../../../../common/util/component-tool";
import { CalculatorConstants } from "./calculator-constants";
import { StyleConstants } from "../../../../common/util/style-constants";
import { CrosstabBindingModel } from "../../../data/table/crosstab-binding-model";
import { CustomSelectOption, CustomSelectComponent } from "../../../../widget/custom-select/custom-select.component";

import { FormsModule } from "@angular/forms";

let nextSectionId = 0;

@Component({
    selector: "calculate-pane",
    templateUrl: "calculate-pane.component.html",
    styleUrls: ["./calculate-pane.component.scss"],
    imports: [FormsModule, CustomSelectComponent, CalculatePaneDialog]
})
export class CalculatePane {
   @Input() enabled: boolean = true;
   @Input() variables: any;
   @Input() percentageDirection: string;
   @Input() cube: boolean = false;
   @Input() supportPercentageDirection: boolean = false;
   @Output() onCalcChanged: EventEmitter<any> = new EventEmitter<any>();
   // the Calculation dialog is open (true) or closed (false), by OK, Cancel, the X or Esc
   @Output() dialogOpen = new EventEmitter<boolean>();
   // modern shell: the inline Calculation section was expanded (true) or collapsed (false)
   @Output() expandedChange = new EventEmitter<boolean>();
   @ViewChild("trendSelect") trendSelect: CustomSelectComponent;
   @ViewChild("section") section: CalculatePaneDialog;
   @ViewChild("sectionHost") sectionHost: ElementRef<HTMLElement>;
   formulas: AggregateFormula[] = AssetUtil.getDefaultFormulas();
   baseCalcs: Array<any>;
   defaultCalcs: Array<any>;
   customCalc: CalculateInfo;
   agg: ChartAggregateRef;

   // modern shell: the Calculation section below the Trend row. Collapsed on every open of the
   // pane; rendered (and its lists loaded) from the first expand on, and kept, hidden, when collapsed
   expanded: boolean = false;
   everExpanded: boolean = false;
   readonly sectionId = `calculate-section-${nextSectionId++}`;
   // the section's working copy when it is created; it is never rebound, reseeds go through
   // section.reseed()
   sectionSeed: CalculateInfo = null;
   percOfDims: Array<DimensionInfo>;
   percOfLevels: Array<DimensionInfo>;
   valueOfDatas: Array<DimensionInfo>;
   breakByDims: Array<DimensionInfo>;
   movingDims: Array<DimensionInfo>;
   supportResetMap: Map<string, boolean>;
   resetOptsMap: Map<string, Array<any>>;
   private loaded: boolean = false;

   @Input() set aggregate(aggRef: ChartAggregateRef) {
      if(this.agg !== aggRef) {
         this.expanded = false;
         this.everExpanded = false;
         this.loaded = false;
         this.sectionSeed = null;
      }

      this.agg = aggRef;
      this.initBuildInCalcs();
   }

   get aggregate(): ChartAggregateRef {
      return this.agg;
   }

   get calculateSelectOptions(): CustomSelectOption<CalculateInfo>[] {
      return (this.defaultCalcs || []).map((calc) => ({
         value: calc.data,
         label: calc.label
      }));
   }

   constructor(private dialogService: NgbModal,
               private modelService: ModelService,
               private bindingService: BindingService,
               private uiContextService: UIContextService,
               private changeRef: ChangeDetectorRef,
               private elementRef: ElementRef)
   {
   }

   // with the organization's modern switch on the Calculation fields are an inline section; with
   // it off Edit opens the Calculation dialog as on the main branch
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   get isVs(): boolean {
      return this.uiContextService.isVS();
   }

   get runtimeId(): string {
      return this.bindingService.runtimeId;
   }

   get assemblyName(): string {
      return this.bindingService.assemblyName;
   }

   get DIMS_URL(): string {
      return "../api/composer/dims";
   }

   get SUPPORT_RESET_URL(): string {
      return "../api/composer/supportReset";
   }

   get RESET_OPTIONS_URL(): string {
      return "../api/composer/resetOptions";
   }

   get isCrosstab(): boolean {
      return this.bindingService.objectType == "VSCrosstab" ||
         this.bindingService.objectType == "crosstab";
   }

   initBuildInCalcs() {
      let calcs = this.aggregate && this.aggregate.buildInCalcs ?
         this.aggregate.buildInCalcs : [];
      this.baseCalcs = [];

      for(let i = 0; i < calcs.length; i++) {
         let calc = Tool.clone(calcs[i]);
         this.baseCalcs.push(
            { label: (calcs[i] ? calc.name : "_#(js:None)"), data: calc });
      }

      this.calcChanged();
   }

   get calculateValue(): CalculateInfo {
      return this.customCalc ? this.customCalc
         : this.aggregate.calculateInfo;
   }

   set calculateValue(calc: CalculateInfo) {
      let isNull: boolean = calc == null;

      if(!isNull && typeof calc === "string") {
         let reg = /: null$/;
         isNull = reg.test(<any> calc);

         if(isNull) {
            calc = null;
         }
      }

      this.customCalc = !isNull && calc.classType === "CUSTOM"
         ? calc : null;
      this.aggregate.calculateInfo = this.customCalc ? null : calc;

      if(!this.customCalc) {
         this.onCalcChanged.emit({
            aggr: this.aggregate,
            percentageDirection: this.percentageDirection
         });
      }
   }

   openCalculateDialog() {
      this.dialogOpen.emit(true);
      let calculateDialog = ComponentTool.showDialog(this.dialogService, CalculatePaneDialog,
         (result: any) => {
            this.dialogOpen.emit(false);

            if(!!result) {
               this.aggregate.calculateInfo = result.calc;
               this.percentageDirection = result.percentageDirection;
               this.customCalc = null;
               this.calcChanged();
               this.onCalcChanged.emit({
                  aggr: this.aggregate,
                  percentageDirection: this.percentageDirection
               });
            }
         }, {}, () => this.dialogOpen.emit(false));

      calculateDialog.calculator = Tool.clone(this.aggregate.calculateInfo);
      calculateDialog.aggreName = this.getAggregateName();
      calculateDialog.crosstab = this.isCrosstab;
      calculateDialog.hasRow = this.hasRow();
      calculateDialog.hasCol = this.hasCol();
      calculateDialog.isVs = this.uiContextService.isVS();
      calculateDialog.runtimeId = this.bindingService.runtimeId;
      calculateDialog.variables = this.variables;
      calculateDialog.assemblyName = this.bindingService.assemblyName;
      calculateDialog.percentageDirection = this.percentageDirection;
      calculateDialog.supportPercentageDirection = this.supportPercentageDirection;
      calculateDialog.cube = this.cube;

      this.getDimensions().subscribe((data: Map<String, Array<DimensionInfo>>) => {
         if(!data) {
            return;
         }

         calculateDialog.percOfDims = data[CalculatorConstants.PERCENT_DIMS_TAG];
         calculateDialog.percOfLevels = data[CalculatorConstants.PERCENT_LEVEL_TAG];
         calculateDialog.valueOfDatas = data[CalculatorConstants.VALUE_OF_TAG];
         calculateDialog.breakByDims = data[CalculatorConstants.BREAK_BY_TAG];
         calculateDialog.movingDims = data[CalculatorConstants.MOVING_TAG];
      });

      this.isSupportReset().subscribe((data: any) => {
         calculateDialog.supportResetMap = data;
      });

      this.getResetOptions().subscribe((data: Map<string, Array<any>>) => {
         let map = new Map<string, Array<any>>();
         let arr = [
            CalculatorConstants.INNER_DIMENSION,
            CalculatorConstants.ROW_INNER_DIMENSION,
            CalculatorConstants.COLUMN_INNER_DIMENSION
         ];

         for(let key of arr) {
            let vars: Array<any> = data[key];
            let resetOptsData: Array<any> = new Array<any>();

            for(let i = 0; !!vars && i < vars.length; i++) {
               let opts: Array<any> = vars[i];
               resetOptsData.push({label: opts[0], data: parseInt(opts[1], 10)});
            }

            map.set(key, resetOptsData);
         }

         calculateDialog.resetOptsMap = map;
      });
   }

   /**
    * Write a calculation edited in the inline section: what the dialog's OK does. Called only
    * from the section's controls (and Custom...), never from change detection, expand or reseed.
    */
   applyCalc(result: any): void {
      this.aggregate.calculateInfo = result.calc;
      this.percentageDirection = result.percentageDirection;
      this.customCalc = null;
      this.calcChanged();
      this.onCalcChanged.emit({
         aggr: this.aggregate,
         percentageDirection: this.percentageDirection
      });
   }

   toggleSection(): void {
      if(this.expanded) {
         this.collapse();
      }
      else {
         this.expand();
      }
   }

   private expand(): void {
      this.expanded = true;

      if(!this.everExpanded) {
         this.everExpanded = true;
         this.sectionSeed = Tool.clone(this.aggregate.calculateInfo);
         this.loadSectionData();
      }

      this.expandedChange.emit(true);
      this.changeRef.detectChanges();
      // the content grew because the user asked: the pane may shift up to keep its footer in view
      this.elementRef.nativeElement.dispatchEvent(
         new CustomEvent(FIXED_DROPDOWN_REFIT_EVENT, {bubbles: true}));
      this.focusCalculateSelect();
   }

   private collapse(): void {
      if(this.expanded) {
         this.expanded = false;
         this.expandedChange.emit(false);
      }
   }

   /**
    * The Trend select picked something. The existing setter runs first; then None collapses the
    * section, Custom... expands it and writes the default Percent calculation, and a preset
    * replaces the section's working copy (n = 1, unwritten edits dropped).
    */
   onTrendChange(calc: CalculateInfo): void {
      this.calculateValue = calc;

      if(this.calculateValue == null) {
         this.collapse();
         this.section?.reseed(null);
         this.trendSelect?.triggerRef?.nativeElement?.focus();
      }
      else if(this.customCalc) {
         // the section opens on the default Percent calculation, which is written now
         if(!this.expanded) {
            this.expand();
         }

         if(this.section) {
            this.section.reseed(null);
            this.applyCalc(this.section.buildResult());
         }
      }
      else {
         this.section?.reseed(Tool.clone(this.aggregate.calculateInfo));
      }
   }

   private focusCalculateSelect(): void {
      const trigger = this.sectionHost?.nativeElement
         ?.querySelector<HTMLElement>("custom-select#calculateClassType button");
      trigger?.focus();
   }

   // the lists of the section are loaded once, at the first expand
   private loadSectionData(): void {
      if(this.loaded) {
         return;
      }

      this.loaded = true;

      this.getDimensions().subscribe((data: Map<String, Array<DimensionInfo>>) => {
         if(!data) {
            return;
         }

         this.percOfDims = data[CalculatorConstants.PERCENT_DIMS_TAG];
         this.percOfLevels = data[CalculatorConstants.PERCENT_LEVEL_TAG];
         this.valueOfDatas = data[CalculatorConstants.VALUE_OF_TAG];
         this.breakByDims = data[CalculatorConstants.BREAK_BY_TAG];
         this.movingDims = data[CalculatorConstants.MOVING_TAG];
      });

      this.isSupportReset().subscribe((data: any) => {
         this.supportResetMap = data;
      });

      this.getResetOptions().subscribe((data: Map<string, Array<any>>) => {
         let map = new Map<string, Array<any>>();
         let arr = [
            CalculatorConstants.INNER_DIMENSION,
            CalculatorConstants.ROW_INNER_DIMENSION,
            CalculatorConstants.COLUMN_INNER_DIMENSION
         ];

         for(let key of arr) {
            let vars: Array<any> = !!data ? data[key] : null;
            let resetOptsData: Array<any> = new Array<any>();

            for(let i = 0; !!vars && i < vars.length; i++) {
               let opts: Array<any> = vars[i];
               resetOptsData.push({label: opts[0], data: parseInt(opts[1], 10)});
            }

            map.set(key, resetOptsData);
         }

         this.resetOptsMap = map;
      });
   }

   private getDimensions(): Observable<any> {
      let params = this.bindingService.getURLParams();
      return this.modelService.getModel(this.DIMS_URL, params);
   }

   private isSupportReset(): Observable<any> {
      let params = this.bindingService.getURLParams();
      params = params.set("aggreName", this.getAggregateName());

      return this.modelService.getModel(this.SUPPORT_RESET_URL, params);
   }

   private getResetOptions(): Observable<any> {
      let params = this.bindingService.getURLParams();
      params = params.set("aggreName", this.getAggregateName());

      return this.modelService.getModel(this.RESET_OPTIONS_URL, params);
   }

   private calcChanged(): void {
      this.defaultCalcs = Tool.clone(this.baseCalcs);
      let dcalc: CalculateInfo = this.aggregate.calculateInfo;

      if(!dcalc || !this.defaultCalcs) {
         return;
      }

      let index = 0;

      for(let i = 0; i < this.defaultCalcs.length; i++) {
         if(this.isCalcEquals(dcalc, this.defaultCalcs[i].data)) {
            index = i;
            break;
         }
      }

      if(index == 0) {
         let label = this.toView(dcalc);
         let idx = label.indexOf("(");

         if(idx != -1) {
            let label0 = label.substring(0, idx);
            let label1 = label.substring(idx + 1, label.length - 1);
            let idx0 = label1.indexOf(",");

            if(idx0 != -1) {
               label1 = label1.substring(0, idx0) + "," + label1.substring(idx0 + 1);
               label = label0 + "(" + label1 + ")";
            }
         }

         this.defaultCalcs[this.defaultCalcs.length - 1].label = label;
         this.defaultCalcs[this.defaultCalcs.length - 1].data = dcalc;
         index = this.defaultCalcs.length - 1;
      }

      this.aggregate.calculateInfo = this.defaultCalcs[index].data;
   }

   private isCalcEquals(calc0: CalculateInfo, calc1: CalculateInfo): boolean {
      if(calc0 != null && calc1 == null || calc0 == null && calc1 != null) {
         return false;
      }

      if(calc0 == null && calc1 == null) {
         return true;
      }

      let calcInfo: CalculateInfo = null;

      if(calc0.classType == "PERCENT") {
         calcInfo = new PercentCalcInfo();
      }
      else if(calc0.classType == "CHANGE") {
         calcInfo = new ChangeCalcInfo();
      }
      else if(calc0.classType == "MOVING") {
         calcInfo = new MovingCalcInfo();
      }
      else if(calc0.classType == "RUNNINGTOTAL") {
         calcInfo = new RunningTotalCalcInfo();
      }
      else if(calc0.classType == "VALUE") {
         calcInfo = new ValueOfCalcInfo();
      }
      else if(calc0.classType == "COMPOUNDGROWTH") {
         calcInfo = new CompoundGrowthCalcInfo();
      }

      if(calcInfo != null) {
         Object.assign(calcInfo, calc0);
         return calcInfo.equals(calc1);
      }

      return Tool.isEquals(calc0, calc1);
   }

   private getColumnView(column: string): string {
      if(!column || CalcConstant.COLUMN_INNER == column || CalcConstant.ROW_INNER == column) {
         return null;
      }

      return column;
   }

   private toView(calc: CalculateInfo): string {
      if(calc.classType == "PERCENT") {
         let calc0 = <PercentCalcInfo>calc;
         let prefix = "_#(js:Percent of) ";
         let columm = this.getColumnView(calc0.columnName);

         if(!!columm) {
            return prefix + calc0.columnName;
         }

         return prefix +
            (calc0.level == StyleConstants.SUB_TOTAL ? "_#(js:Subtotal)" : "_#(js:Grand Total)");
      }
      else if(calc.classType == "CHANGE") {
         let calc0 = <ChangeCalcInfo>calc;
         let str: string;
         let fromVal: number = parseInt(calc0.from + "", 10);

         switch(fromVal) {
         case 0:
            str = "_#(js:Change from first)";
            break;
         case 1:
            str = "_#(js:Change from previous)";
            break;
         case 2:
            str = "_#(js:Change from next)";
            break;
         case 3:
            str = "_#(js:Change from last)";
            break;
         case 4:
            str = "_#(js:Change from previous year of)";
            break;
         case 5:
            str = "_#(js:Change from previous quarter of)";
            break;
         default:
            break;
         }

         if(calc0.asPercent) {
            str = "% " + str;
         }

         let columm = this.getColumnView(calc0.columnName);

         if(!!columm) {
            str += calc0.columnName != "null" ? " " + calc0.columnName : "";
         }

         return str;
      }
      else if(calc.classType == "VALUE") {
         let calc0 = <ValueOfCalcInfo>calc;
         let str: string;
         let fromVal: number = parseInt(calc0.from + "", 10);

         switch(fromVal) {
            case 0:
               str = "_#(js:Value of first)";
               break;
            case 1:
               str = "_#(js:Value of previous)";
               break;
            case 2:
               str = "_#(js:Value of next)";
               break;
            case 3:
               str = "_#(js:Value of last)";
               break;
            case 4:
               str = "_#(js:Value of previous year of)";
               break;
            case 5:
               str = "_#(js:Value of previous quarter of)";
               break;
            case 6:
               str = "_#(js:Value of previous week of)";
               break;
            default:
               break;
         }

         let columm = this.getColumnView(calc0.columnName);

         if(!!columm) {
            str += calc0.columnName != "null" ? " " + calc0.columnName : "";
         }

         return str;
      }
      else if(calc.classType == "MOVING") {
         let calc0 = <MovingCalcInfo> calc;
         return "_#(js:Moving) " + this.getCalcsLable(calc0) + " _#(js:calculationOf) " +
            (calc0.previous + calc0.next + (calc0.includeCurrentValue ? 1 : 0));
      }
      else if(calc.classType == "RUNNINGTOTAL" || calc.classType == "COMPOUNDGROWTH") {
         let calc0 = <RunningTotalCalcInfo>calc;
         let str: string = calc.classType == "COMPOUNDGROWTH" ? "_#(js:Compound Growth)" :
            "_#(js:Running) " + this.getCalcsLable(calc0);
         let level: number = parseInt(calc0.resetLevel + "", 10);

         switch(level) {
            case 0:
               str += " _#(js:of year)";
               break;
            case 1:
               str += " _#(js:of quarter)";
               break;
            case 2:
               str += " _#(js:of month)";
               break;
            case 3:
               str += " _#(js:of week)";
               break;
            case 4:
               str += " _#(js:of day)";
               break;
            case 5:
               str += " _#(js:of hour)";
               break;
            case 6:
               str += " _#(js:of minute)";
               break;
            case -1:
               break;
            default:
               break;
         }

         return str;
      }

      return "";
   }

   private getCalcsLable(calculator: MovingCalcInfo | RunningTotalCalcInfo): string {
      let formulas = this.formulas;
      let oagg: string = calculator.aggregate;
      let agg: string = oagg;

      let left = agg.indexOf("(");
      let right = agg.indexOf(")");

      if(left > -1 && Tool.isNumber(+agg.substring(left + 1, right))) {
         agg = agg.substring(0, left);
      }

      for(let i = 0; i < formulas.length; i++) {
         if(agg == formulas[i].formulaName) {
            return oagg.replace(agg, formulas[i].label);
         }
      }

      return "";
   }

   getAggregateName(): string {
      return this.aggregate ? this.aggregate.name : null;
   }

   hasRow(): boolean {
      return this.isCrosstab &&
         (<CrosstabBindingModel> this.bindingService.bindingModel).rows.length > 0;
   }

   hasCol(): boolean {
      return this.isCrosstab &&
         (<CrosstabBindingModel> this.bindingService.bindingModel).cols.length > 0;
   }
}
