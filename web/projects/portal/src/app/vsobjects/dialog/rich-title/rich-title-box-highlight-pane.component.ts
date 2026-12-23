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
   afterNextRender, Component, ElementRef, EventEmitter, Injector, Input, Output, ViewChild
} from "@angular/core";
import { VSConditionDialogModel } from "../../../common/data/condition/vs-condition-dialog-model";
import { ScriptPaneTreeModel } from "../../../widget/dialog/script-pane/script-pane-tree-model";
import { DynamicComboBox } from "../../../widget/dynamic-combo-box/dynamic-combo-box.component";
import { VSConditionDialog } from "../vs-condition-dialog.component";
import { BadgeColors, RichTitleBadgeColorField } from "./rich-title-badge-color-field.component";
import {
   boxColourAloneHint, followableRuns, followedRun, followNote, followRun, insertBoxStateBadge,
   startBoxRules, useOwnDriver
} from "./rich-title-box-ops";
import { injectTitleCaps } from "./rich-title-capabilities";
import { findingText, shownFindings, TrapKind, trapNotes, trapText } from "./rich-title-checks";
import {
   RichTitleBoxDraft, RichTitleBoxPreview, RichTitleCellDraft, RichTitleDraft, RichTitleFinding,
   RichTitleRuleDraft, RichTitleRunDraft, RichTitleRunPreview, RichTitleTone
} from "./rich-title-draft";
import { capMessage, RICH_TITLE_CAPS, runLabel } from "./rich-title-draft-ops";
import { chipColor, RichTitleRuleChip, RichTitleRuleList } from "./rich-title-rule-list.component";
import { driverNowText } from "./rich-title-rule-ops";

const DRIVER = "Driver";

@Component({
   selector: "rich-title-box-highlight",
   templateUrl: "rich-title-box-highlight-pane.component.html",
   styleUrls: [
      "rich-title-groups.scss", "rich-title-warning-line.scss",
      "rich-title-highlight-pane.component.scss"
   ],
   imports: [DynamicComboBox, RichTitleBadgeColorField, RichTitleRuleList, VSConditionDialog]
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
   @ViewChild(RichTitleRuleList) private list: RichTitleRuleList;
   readonly capTitle = "_#(js:A box can have at most 8 rules.)";
   readonly driverOnly = [DRIVER];
   readonly trapText = trapText;
   // the cell whose last badge insert hit the cell cap
   private blocked: RichTitleCellDraft = null;

   constructor(private host: ElementRef<HTMLElement>, private injector: Injector) {
   }

   get box(): RichTitleBoxDraft | null {
      return this.cell?.box ?? null;
   }

   get conditionModel(): VSConditionDialogModel {
      return this.list?.conditionModel ?? null;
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

   // the preview reads a box only once a rule has a condition
   get driverShown(): boolean {
      return (this.box?.highlights || []).some(r => r.conditions?.length > 0);
   }

   private readonly titleCaps = injectTitleCaps();
   readonly findingText = (finding: RichTitleFinding) => findingText(finding, this.titleCaps());

   get driverFindings(): RichTitleFinding[] {
      return shownFindings(this.preview?.findings).filter(f => f.field === "DRIVER");
   }

   get driverLine(): string {
      return driverNowText(this.preview?.driverText);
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

   readonly chip = (rule: RichTitleRuleDraft): RichTitleRuleChip => {
      const fill = chipColor(rule.background || this.box.background, true, this.tones, this.dark);
      return {
         ink: chipColor(rule.foreground || this.box.foreground, false, this.tones, this.dark),
         fill,
         pill: !!fill
      };
   };

   // the box preview, else the followed run's, until the box preview arrives
   readonly driverType = (): string => {
      const followed = this.cell.box.follow;
      const run = followed ? this.runPreviews?.find(p => p.id === followed) : null;
      return this.preview?.driverType || run?.driverType || "double";
   };

   // an own expression, even an empty one, is kept
   startRules(): void {
      const box = this.box;

      if(!box.highlights?.length && box.driver == null) {
         startBoxRules(box, this.cell);
      }
   }

   add(): void {
      this.list?.add();
   }

   editConditions(rule?: RichTitleRuleDraft): void {
      this.list?.editConditions(rule);
   }

   setColors(rule: RichTitleRuleDraft, colors: BadgeColors): void {
      rule.background = colors.background;
      rule.foreground = colors.foreground;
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
