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
import {
   Component, ContentChild, EventEmitter, Input, Output, TemplateRef
} from "@angular/core";
import { NgbModal, NgbModalOptions } from "@ng-bootstrap/ng-bootstrap";
import { Tool } from "../../../../../../shared/util/tool";
import { VSConditionDialogModel } from "../../../common/data/condition/vs-condition-dialog-model";
import { ComponentTool } from "../../../common/util/component-tool";
import { ConditionPipe } from "../../../widget/condition/condition.pipe";
import { JunctionOperatorPipe } from "../../../widget/condition/junction-operator.pipe";
import { AddHighlightDialog } from "../../../widget/highlight/add-highlight-dialog.component";
import { injectTitleCaps } from "./rich-title-capabilities";
import { RichTitleRuleDraft, RichTitleTone } from "./rich-title-draft";
import {
   addRule, deleteRule, driverField, moveRule, renameRule, RICH_TITLE_RULE_CAP, ruleDisplayName,
   RichTitleRuleOwner
} from "./rich-title-rule-ops";

const TONE_PREFIX = "tone:";

// a rule chip's colours as drawn, and whether it is a pill
export interface RichTitleRuleChip {
   ink: string | null;
   fill: string | null;
   pill: boolean;
}

// a stored colour in the chart's look: a tone by its role, anything else as stored
export function chipColor(color: string | null, fill: boolean, tones: RichTitleTone[],
                          dark: boolean): string | null
{
   if(!color || !color.startsWith(TONE_PREFIX)) {
      return color || null;
   }

   const tone = tones.find(t => t.name === color.substring(TONE_PREFIX.length));

   if(!tone) {
      return null;
   }

   return fill ? (dark ? tone.darkFill : tone.lightFill) : (dark ? tone.darkInk : tone.lightInk);
}

@Component({
   selector: "rich-title-rule-list",
   templateUrl: "rich-title-rule-list.component.html",
   styleUrls: ["rich-title-warning-line.scss", "rich-title-rule-list.component.scss"],
   imports: [NgTemplateOutlet]
})
export class RichTitleRuleList {
   @Input() owner: RichTitleRuleOwner;
   @Input() capTitle: string;
   // the rule name the preview matches now
   @Input() match: string | null = null;
   @Input() chip: (rule: RichTitleRuleDraft) => RichTitleRuleChip;
   // a rule to mark as having warnings
   @Input() marked: ((rule: RichTitleRuleDraft) => boolean) | null = null;
   // read as the condition dialog opens
   @Input() driverType: () => string = () => "double";
   @Input() conditionDialog: TemplateRef<any>;
   // Add and Edit conditions sit at the end of their row
   @Input() actionsAtEnd: boolean = false;
   // a new rule's name was given, before the rule is added
   @Output() adding = new EventEmitter<void>();
   @Output() changed = new EventEmitter<void>();
   // the selected rule's fields
   @ContentChild(TemplateRef) ruleFields: TemplateRef<{ $implicit: RichTitleRuleDraft }>;
   conditionModel: VSConditionDialogModel = null;
   private chosen: RichTitleRuleDraft = null;
   private readonly conditionPipe = new ConditionPipe();
   private readonly junctionPipe = new JunctionOperatorPipe();
   private readonly titleCaps = injectTitleCaps();

   constructor(private modalService: NgbModal) {
   }

   get thresholdsTitle(): string {
      return this.titleCaps().texts.thresholds;
   }

   get rules(): RichTitleRuleDraft[] {
      return this.owner?.highlights || [];
   }

   get selected(): RichTitleRuleDraft | null {
      const rules = this.rules;
      return rules.includes(this.chosen) ? this.chosen : rules[0] || null;
   }

   get selectedIndex(): number {
      return this.rules.indexOf(this.selected);
   }

   get atCap(): boolean {
      return this.rules.length >= RICH_TITLE_RULE_CAP;
   }

   select(rule: RichTitleRuleDraft): void {
      this.chosen = rule;
   }

   displayName(rule: RichTitleRuleDraft): string {
      return ruleDisplayName(rule.name);
   }

   isNow(rule: RichTitleRuleDraft): boolean {
      return this.match != null && this.match === rule.name;
   }

   isMarked(rule: RichTitleRuleDraft): boolean {
      return !!this.marked && this.marked(rule);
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

   private ruleNames(): any[] {
      return this.rules.map(r => ({ name: ruleDisplayName(r.name) }));
   }

   add(): void {
      if(this.atCap) {
         return;
      }

      const owner = this.owner;
      const dialog = ComponentTool.showDialog(this.modalService, AddHighlightDialog,
         (result: any) => {
            this.adding.emit();
            const added = addRule(owner, result.name);

            if(added) {
               this.chosen = added;
               this.changed.emit();
               this.editConditions(added);
            }
         }, { backdrop: "static" });
      dialog.renameIndex = -1;
      dialog.highlights = this.ruleNames();
   }

   rename(): void {
      const owner = this.owner;
      const index = this.selectedIndex;

      if(index < 0) {
         return;
      }

      const dialog = ComponentTool.showDialog(this.modalService, AddHighlightDialog,
         (result: any) => {
            if(renameRule(owner, index, result.name)) {
               this.changed.emit();
            }
         }, { backdrop: "static" });
      dialog.renameIndex = index;
      dialog.highlights = this.ruleNames();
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
      moveRule(this.owner, this.selectedIndex, dir);
      this.chosen = rule;
      this.changed.emit();
   }

   deleteSelected(): void {
      const index = this.selectedIndex;

      if(index < 0) {
         return;
      }

      deleteRule(this.owner, index);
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
         fields: [driverField(this.driverType())],
         conditionList: Tool.clone(rule.conditions || [])
      };

      this.modalService.open(this.conditionDialog, options).result.then(
         (result: VSConditionDialogModel) => {
            rule.conditions = result.conditionList || [];
            this.changed.emit();
         },
         () => {});
   }
}
