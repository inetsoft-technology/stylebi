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
   afterNextRender, Component, ElementRef, EventEmitter, Injector, Input, Output, TemplateRef,
   ViewChild
} from "@angular/core";
import { NgbModal, NgbModalOptions } from "@ng-bootstrap/ng-bootstrap";
import { Tool } from "../../../../../../shared/util/tool";
import { VSConditionDialogModel } from "../../../common/data/condition/vs-condition-dialog-model";
import { ComponentTool } from "../../../common/util/component-tool";
import { ConditionPipe } from "../../../widget/condition/condition.pipe";
import { JunctionOperatorPipe } from "../../../widget/condition/junction-operator.pipe";
import { ScriptPaneTreeModel } from "../../../widget/dialog/script-pane/script-pane-tree-model";
import { DynamicComboBox } from "../../../widget/dynamic-combo-box/dynamic-combo-box.component";
import { AddHighlightDialog } from "../../../widget/highlight/add-highlight-dialog.component";
import { VSConditionDialog } from "../vs-condition-dialog.component";
import { BadgeColors, RichTitleBadgeColorField } from "./rich-title-badge-color-field.component";
import {
   boxColourAloneHint, followableRuns, followedRun, followNote, followRun, insertBoxStateBadge,
   startBoxRules, useOwnDriver
} from "./rich-title-box-ops";
import { findingText, TrapKind, trapNotes, trapText } from "./rich-title-checks";
import {
   RichTitleBoxDraft, RichTitleBoxPreview, RichTitleCellDraft, RichTitleDraft, RichTitleFinding,
   RichTitleRuleDraft, RichTitleRunDraft, RichTitleRunPreview, RichTitleTone
} from "./rich-title-draft";
import { capMessage, RICH_TITLE_CAPS, runLabel } from "./rich-title-draft-ops";
import {
   addRule, deleteRule, driverField, moveRule, renameRule, RICH_TITLE_RULE_CAP, ruleDisplayName
} from "./rich-title-rule-ops";

const TONE_PREFIX = "tone:";
const DRIVER = "Driver";

@Component({
   selector: "rich-title-box-highlight",
   templateUrl: "rich-title-box-highlight-pane.component.html",
   styleUrls: [
      "rich-title-groups.scss", "rich-title-warning-line.scss",
      "rich-title-highlight-pane.component.scss"
   ],
   imports: [DynamicComboBox, RichTitleBadgeColorField, VSConditionDialog]
})
export class RichTitleBoxHighlightPane {
   @Input() draft: RichTitleDraft;
   @Input() cell: RichTitleCellDraft;
   @Input() tones: RichTitleTone[] = [];
   @Input() dark: boolean = false;
   // what the cell's runs draw without a box text colour, as #rrggbb
   @Input() titleInk: string | null = null;
   @Input() preview: RichTitleBoxPreview | null = null;
   @Input() runPreviews: RichTitleRunPreview[] = [];
   @Input() vsId: string;
   @Input() objectId: string;
   @Input() variableValues: string[] = [];
   @Input() scriptTreeModel: ScriptPaneTreeModel = null;
   @Output() changed = new EventEmitter<void>();
   @ViewChild("conditionDialog") conditionDialog: TemplateRef<any>;
   readonly capTitle = "_#(js:A box can have at most 8 rules.)";
   readonly driverOnly = [DRIVER];
   readonly trapText = trapText;
   conditionModel: VSConditionDialogModel = null;
   private chosen: RichTitleRuleDraft = null;
   // the cell whose last badge insert hit the cell cap
   private blocked: RichTitleCellDraft = null;
   private readonly conditionPipe = new ConditionPipe();
   private readonly junctionPipe = new JunctionOperatorPipe();

   constructor(private modalService: NgbModal, private host: ElementRef<HTMLElement>,
               private injector: Injector)
   {
   }

   get box(): RichTitleBoxDraft | null {
      return this.cell?.box ?? null;
   }

   get followable(): RichTitleRunDraft[] {
      return followableRuns(this.cell);
   }

   get followed(): RichTitleRunDraft | null {
      return followedRun(this.cell);
   }

   // an own expression, or nothing in the cell to follow
   get ownDriver(): boolean {
      return this.box.driver != null || !this.box.follow && this.followable.length === 0;
   }

   get followNoteText(): string | null {
      switch(followNote(this.cell, this.draft)) {
      case "deleted":
         return "_#(js:The run this box followed was deleted. Pick a run or use a different number.)";
      case "moved":
         return "_#(js:The run this box followed is now in another cell. Pick a run or use a different number.)";
      case "unfollowable":
         return "_#(js:The run this box followed can no longer be followed. Pick a run or use a different number.)";
      default:
         return null;
      }
   }

   get trapKinds(): TrapKind[] {
      return trapNotes(this.box.driver ?? null);
   }

   get rules(): RichTitleRuleDraft[] {
      return this.box?.highlights || [];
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

   // the preview reads a box only once a rule has a condition
   get driverShown(): boolean {
      return this.rules.some(r => r.conditions?.length > 0);
   }

   readonly findingText = findingText;

   get driverFindings(): RichTitleFinding[] {
      return (this.preview?.findings || []).filter(f => f.field === "DRIVER");
   }

   get driverLine(): string {
      const text = this.preview?.driverText;
      return text == null ? "_#(js:Driver is empty)" : "_#(js:Driver now:) " + text;
   }

   get hint(): boolean {
      return boxColourAloneHint(this.cell);
   }

   get capNote(): string | null {
      const full = this.cell.runs.length >= RICH_TITLE_CAPS.runsPerCell;
      return full && this.blocked === this.cell ? capMessage("runs") : null;
   }

   runText(run: RichTitleRunDraft): string {
      const text = this.runPreviews?.find(p => p.id === run.id)?.text;
      return text ? text : runLabel(run, this.cell.col);
   }

   follow(id?: string): void {
      const fromField = this.ownDriver;
      followRun(this.box, this.cell, id);
      this.changed.emit();

      // the link goes with the field, so the select takes focus
      if(fromField) {
         this.focus("#rich-title-box-follow");
      }
   }

   useOwn(): void {
      useOwnDriver(this.box);
      this.changed.emit();
      // the link goes with the select, so the field takes focus
      this.focus("#rich-title-box-driver input");
   }

   private focus(selector: string): void {
      afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(selector)?.focus(),
                      { injector: this.injector });
   }

   // a cleared field keeps the own expression
   setDriver(driver: string): void {
      this.box.driver = driver == null || driver.trim() === "" ? "" : driver;
      this.changed.emit();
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
      return this.resolve(rule.foreground || this.box.foreground, false);
   }

   chipFill(rule: RichTitleRuleDraft): string | null {
      return this.resolve(rule.background || this.box.background, true);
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

   private ruleNames(): any[] {
      return this.rules.map(r => ({ name: ruleDisplayName(r.name) }));
   }

   add(): void {
      if(this.atCap) {
         return;
      }

      const box = this.box;
      const cell = this.cell;
      const dialog = ComponentTool.showDialog(this.modalService, AddHighlightDialog,
         (result: any) => {
            // an own expression, even an empty one, is kept
            if(!box.highlights?.length && box.driver == null) {
               startBoxRules(box, cell);
            }

            const added = addRule(box, result.name);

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
      const box = this.box;
      const index = this.selectedIndex;

      if(index < 0) {
         return;
      }

      const dialog = ComponentTool.showDialog(this.modalService, AddHighlightDialog,
         (result: any) => {
            if(renameRule(box, index, result.name)) {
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
      moveRule(this.box, this.selectedIndex, dir);
      this.chosen = rule;
      this.changed.emit();
   }

   deleteSelected(): void {
      const index = this.selectedIndex;

      if(index < 0) {
         return;
      }

      deleteRule(this.box, index);
      const rules = this.rules;
      this.chosen = rules[Math.min(index, rules.length - 1)] || null;
      this.changed.emit();
   }

   // the box preview, else the followed run's, until the box preview arrives
   private driverType(): string {
      const followed = this.cell.box.follow;
      const run = followed ? this.runPreviews?.find(p => p.id === followed) : null;
      return this.preview?.driverType || run?.driverType || "double";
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

   setColors(colors: BadgeColors): void {
      this.selected.background = colors.background;
      this.selected.foreground = colors.foreground;
      this.changed.emit();
   }

   insertBadge(): void {
      if(insertBoxStateBadge(this.draft, this.cell)) {
         this.blocked = null;
         this.changed.emit();
      }
      else {
         this.blocked = this.cell;
      }
   }
}
