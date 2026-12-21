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
import {
   Component, EventEmitter, Input, Output, TemplateRef, ViewChild
} from "@angular/core";
import { NgbModal, NgbModalOptions } from "@ng-bootstrap/ng-bootstrap";
import { Tool } from "../../../../../../shared/util/tool";
import { VSConditionDialogModel } from "../../../common/data/condition/vs-condition-dialog-model";
import { FontInfo, FormatInfoModel } from "../../../common/data/format-info-model";
import { ComponentTool } from "../../../common/util/component-tool";
import { FormatTool } from "../../../common/util/format-tool";
import { GuiTool } from "../../../common/util/gui-tool";
import { ConditionPipe } from "../../../widget/condition/condition.pipe";
import { JunctionOperatorPipe } from "../../../widget/condition/junction-operator.pipe";
import { DropdownView } from "../../../widget/dropdown-view/dropdown-view.component";
import { FontPane } from "../../../widget/font-pane/font-pane.component";
import { AddHighlightDialog } from "../../../widget/highlight/add-highlight-dialog.component";
import { VSConditionDialog } from "../vs-condition-dialog.component";
import { BadgeColors, RichTitleBadgeColorField } from "./rich-title-badge-color-field.component";
import {
   cellInk, RichTitleColorField, shownColor
} from "./rich-title-color-field.component";
import {
   RichTitleCellDraft, RichTitleDraft, RichTitleFinding, RichTitleRuleDraft, RichTitleRunDraft,
   RichTitleRunPreview, RichTitleSeriesOption, RichTitleTone
} from "./rich-title-draft";
import { findingText } from "./rich-title-checks";
import { capMessage, RICH_TITLE_CAPS } from "./rich-title-draft-ops";
import {
   addRule, colourAloneHint, deleteRule, driverField, insertDirectionSymbol, insertStateBadge,
   moveRule, renameRule, RICH_TITLE_RULE_CAP, ruleDisplayName
} from "./rich-title-rule-ops";

const TONE_PREFIX = "tone:";
const DRIVER = "Driver";

@Component({
   selector: "rich-title-highlight-pane",
   templateUrl: "rich-title-highlight-pane.component.html",
   styleUrls: ["rich-title-groups.scss", "rich-title-warning-line.scss", "rich-title-highlight-pane.component.scss"],
   imports: [DropdownView, FontPane, RichTitleColorField, RichTitleBadgeColorField, VSConditionDialog]
})
export class RichTitleHighlightPane {
   // Modern visualization only: a rule's font opens as the Format panel's popup
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   // the Format panel's font field label
   fontLabel(font: FontInfo): string {
      return FormatTool.getFontString(<FormatInfoModel> { font });
   }

   @Input() draft: RichTitleDraft;
   @Input() cell: RichTitleCellDraft;
   @Input() run: RichTitleRunDraft;
   @Input() tones: RichTitleTone[] = [];
   @Input() dark: boolean = false;
   // what a run without a box text colour draws, as #rrggbb
   @Input() titleInk: string | null = null;
   @Input() series: RichTitleSeriesOption[] = null;
   @Input() preview: RichTitleRunPreview | null = null;
   @Input() findings: RichTitleFinding[] = [];
   @Input() runtimeId: string;
   @Input() objectId: string;
   @Input() variableValues: string[] = [];
   @Output() changed = new EventEmitter<void>();
   @ViewChild("conditionDialog") conditionDialog: TemplateRef<any>;
   readonly capTitle = "_#(js:A run can have at most 8 rules.)";
   readonly driverOnly = [DRIVER];
   conditionModel: VSConditionDialogModel = null;
   private chosen: RichTitleRuleDraft = null;
   // the run whose last hint insert hit the cell cap
   private blocked: RichTitleRunDraft = null;
   private readonly conditionPipe = new ConditionPipe();
   private readonly junctionPipe = new JunctionOperatorPipe();

   constructor(private modalService: NgbModal) {
   }

   get rules(): RichTitleRuleDraft[] {
      return this.run?.highlights || [];
   }

   get selected(): RichTitleRuleDraft | null {
      const rules = this.rules;
      return rules.includes(this.chosen) ? this.chosen : rules[0] || null;
   }

   // what the run draws when no rule colours it
   get boxInk(): string | null {
      return cellInk(this.cell, this.tones, this.dark, this.titleInk);
   }

   get runInk(): string | null {
      return shownColor(this.run?.foreground ?? null, this.tones, this.dark, "text", this.series) ??
         this.boxInk;
   }

   get selectedIndex(): number {
      return this.rules.indexOf(this.selected);
   }

   get atCap(): boolean {
      return this.rules.length >= RICH_TITLE_RULE_CAP;
   }

   get hint(): "text" | "badge" | null {
      return this.cell && this.run ? colourAloneHint(this.cell, this.run) : null;
   }

   get capNote(): string | null {
      const full = !!this.cell && this.cell.runs.length >= RICH_TITLE_CAPS.runsPerCell;
      return full && this.blocked && this.blocked === this.run ? capMessage("runs") : null;
   }

   get driverLine(): string {
      const text = this.preview?.driverText;
      return text == null ? "_#(js:Driver is empty)" : "_#(js:Driver now:) " + text;
   }

   readonly findingText = findingText;
   private readonly ruleKeys = new WeakMap<object, number>();
   private ruleCount = 0;

   ruleKey(rule: RichTitleRuleDraft): number {
      let key = this.ruleKeys.get(rule);

      if(key === undefined) {
         key = ++this.ruleCount;
         this.ruleKeys.set(rule, key);
      }

      return key;
   }

   ruleFindings(rule: RichTitleRuleDraft): RichTitleFinding[] {
      return (this.findings || []).filter(f => f.rule != null && f.rule === rule.name);
   }

   select(rule: RichTitleRuleDraft): void {
      this.chosen = rule;
   }

   displayName(rule: RichTitleRuleDraft): string {
      return ruleDisplayName(rule.name);
   }

   isNow(rule: RichTitleRuleDraft): boolean {
      return this.preview?.match != null && this.preview.match === rule.name;
   }

   conditionText(rule: RichTitleRuleDraft): string {
      const items = rule.conditions || [];

      if(items.length === 0) {
         return "(_#(js:no condition))";
      }

      // conditions at even indexes, junctions between them
      return items.map((item, i) => i % 2 === 0 ?
         this.conditionPipe.transform(item) : this.junctionPipe.transform(item)).join(" ");
   }

   chipInk(rule: RichTitleRuleDraft): string | null {
      const color = rule.foreground || this.run.foreground ||
         (this.run.type === "badge" ? TONE_PREFIX + "neutral" : null);
      return this.resolve(color, false);
   }

   chipFill(rule: RichTitleRuleDraft): string | null {
      return this.run.type !== "badge" ? null :
         this.resolve(rule.background || this.run.background || TONE_PREFIX + "neutral", true);
   }

   private resolve(color: string | null, fill: boolean): string | null {
      if(!color || !color.startsWith(TONE_PREFIX)) {
         return color || null;
      }

      const tone = this.tones.find(t => t.name === color.substring(TONE_PREFIX.length));

      if(!tone) {
         return null;
      }

      return fill ? (this.dark ? tone.darkFill : tone.lightFill) :
         (this.dark ? tone.darkInk : tone.lightInk);
   }

   private ruleNames(run: RichTitleRunDraft): any[] {
      return (run.highlights || []).map(r => ({ name: ruleDisplayName(r.name) }));
   }

   add(): void {
      if(this.atCap) {
         return;
      }

      const run = this.run;
      const dialog = ComponentTool.showDialog(this.modalService, AddHighlightDialog,
         (result: any) => {
            const added = addRule(run, result.name);

            if(added) {
               this.chosen = added;
               this.changed.emit();
               this.editConditions(added);
            }
         }, { backdrop: "static" });
      dialog.renameIndex = -1;
      dialog.highlights = this.ruleNames(run);
   }

   rename(): void {
      const run = this.run;
      const index = this.selectedIndex;

      if(index < 0) {
         return;
      }

      const dialog = ComponentTool.showDialog(this.modalService, AddHighlightDialog,
         (result: any) => {
            if(renameRule(run, index, result.name)) {
               this.changed.emit();
            }
         }, { backdrop: "static" });
      dialog.renameIndex = index;
      dialog.highlights = this.ruleNames(run);
   }

   canMove(dir: -1 | 1): boolean {
      const index = this.selectedIndex;
      return index >= 0 && index + dir >= 0 && index + dir < this.rules.length;
   }

   move(dir: -1 | 1): void {
      if(!this.canMove(dir)) {
         return;
      }

      const rule = this.selected;
      moveRule(this.run, this.selectedIndex, dir);
      this.chosen = rule;
      this.changed.emit();
   }

   deleteSelected(): void {
      const index = this.selectedIndex;

      if(index < 0) {
         return;
      }

      deleteRule(this.run, index);
      const rules = this.rules;
      this.chosen = rules[Math.min(index, rules.length - 1)] || null;
      this.changed.emit();
   }

   editConditions(rule: RichTitleRuleDraft = this.selected): void {
      if(!rule) {
         return;
      }

      const options: NgbModalOptions = {
         size: "lg",
         backdrop: "static",
         windowClass: "condition-dialog"
      };

      // the dialog edits a copy, so cancel leaves the rule as it was
      this.conditionModel = {
         tableName: null,
         fields: [driverField(this.preview?.driverType || "double")],
         conditionList: Tool.clone(rule.conditions || [])
      };

      this.modalService.open(this.conditionDialog, options).result.then(
         (result: VSConditionDialogModel) => {
            rule.conditions = result.conditionList || [];
            this.changed.emit();
         },
         () => {});
   }

   setColor(color: string | null): void {
      this.selected.foreground = color;
      this.changed.emit();
   }

   setBadgeColors(colors: BadgeColors): void {
      this.selected.background = colors.background;
      this.selected.foreground = colors.foreground;
      this.changed.emit();
   }

   setFontMode(mode: string): void {
      const rule = this.selected;

      if(mode === "custom" && !rule.font) {
         rule.font = this.run.font ? Tool.clone(this.run.font) : RichTitleHighlightPane.newFont();
      }
      else if(mode !== "custom") {
         rule.font = null;
      }

      this.changed.emit();
   }

   private static newFont(): FontInfo {
      const font = new FontInfo();
      font.fontFamily = "Default";
      font.fontSize = "11";
      font.fontStyle = "normal";
      font.fontWeight = "normal";
      font.fontUnderline = "normal";
      font.fontStrikethrough = "normal";
      return font;
   }

   insertSymbol(): void {
      this.inserted(insertDirectionSymbol(this.draft, this.cell, this.run));
   }

   insertBadge(): void {
      this.inserted(insertStateBadge(this.draft, this.cell, this.run));
   }

   private inserted(added: RichTitleRunDraft | null): void {
      if(added) {
         this.blocked = null;
         this.changed.emit();
      }
      else {
         this.blocked = this.run;
      }
   }

   get stateWordFindings(): RichTitleFinding[] {
      return (this.findings || []).filter(f => f.field === "STATE_WORD" && !f.rule);
   }

   setStateWord(on: boolean): void {
      this.run.showStateWord = on;
      this.changed.emit();
   }
}
