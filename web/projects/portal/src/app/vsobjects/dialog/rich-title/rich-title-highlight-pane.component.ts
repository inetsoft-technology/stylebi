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
import { Component, EventEmitter, Input, Output, ViewChild } from "@angular/core";
import { Tool } from "../../../../../../shared/util/tool";
import { VSConditionDialogModel } from "../../../common/data/condition/vs-condition-dialog-model";
import { FontInfo, FormatInfoModel } from "../../../common/data/format-info-model";
import { FormatTool } from "../../../common/util/format-tool";
import { GuiTool } from "../../../common/util/gui-tool";
import { DropdownView } from "../../../widget/dropdown-view/dropdown-view.component";
import { FontPane } from "../../../widget/font-pane/font-pane.component";
import { VSConditionDialog } from "../vs-condition-dialog.component";
import { BadgeColors, RichTitleBadgeColorField } from "./rich-title-badge-color-field.component";
import {
   cellInk, RichTitleColorField, shownColor
} from "./rich-title-color-field.component";
import {
   RichTitleCellDraft, RichTitleDraft, RichTitleFinding, RichTitleRuleDraft, RichTitleRunDraft,
   RichTitleRunPreview, RichTitleSeriesOption, RichTitleTone
} from "./rich-title-draft";
import { injectDefaultFill, injectTitleCaps } from "./rich-title-capabilities";
import { findingText, shownFindings } from "./rich-title-checks";
import {
   capMessage, hasDefaultFill, RICH_TITLE_CAPS
} from "./rich-title-draft-ops";
import { chipColor, RichTitleRuleChip, RichTitleRuleList } from "./rich-title-rule-list.component";
import {
   colourAloneHint, driverNowText, insertDirectionSymbol, insertStateBadge
} from "./rich-title-rule-ops";

const NEUTRAL = "tone:neutral";
const DRIVER = "Driver";

@Component({
   selector: "rich-title-highlight-pane",
   templateUrl: "rich-title-highlight-pane.component.html",
   styleUrls: ["rich-title-groups.scss", "rich-title-warning-line.scss", "rich-title-highlight-pane.component.scss"],
   imports: [DropdownView, FontPane, RichTitleColorField, RichTitleBadgeColorField, RichTitleRuleList, VSConditionDialog]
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
   @ViewChild(RichTitleRuleList) private list: RichTitleRuleList;
   readonly capTitle = "_#(js:A run can have at most 8 rules.)";
   readonly driverOnly = [DRIVER];
   // the run whose last hint insert hit the cell cap
   private blocked: RichTitleRunDraft = null;

   get conditionModel(): VSConditionDialogModel {
      return this.list?.conditionModel ?? null;
   }

   // what the run draws when no rule colours it
   get boxInk(): string | null {
      return cellInk(this.cell, this.tones, this.dark, this.titleInk);
   }

   get runInk(): string | null {
      return shownColor(this.run?.foreground ?? null, this.tones, this.dark, "text", this.series) ??
         (hasDefaultFill(this.run) ? this.defaultFill(this.dark) :
            this.boxInk);
   }

   // only a run with text has a font
   get hasRuleFont(): boolean {
      return this.run.type !== "symbol" && !hasDefaultFill(this.run);
   }

   get hint(): "text" | "badge" | null {
      return this.cell && this.run ? colourAloneHint(this.cell, this.run) : null;
   }

   get capNote(): string | null {
      const full = !!this.cell && this.cell.runs.length >= RICH_TITLE_CAPS.runsPerCell;
      return full && this.blocked && this.blocked === this.run ? capMessage("runs") : null;
   }

   get driverLine(): string {
      return driverNowText(this.preview?.driverText);
   }

   readonly titleCaps = injectTitleCaps();
   private readonly defaultFill = injectDefaultFill();
   readonly findingText = (finding: RichTitleFinding) => findingText(finding, this.titleCaps());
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
      return shownFindings(this.findings).filter(f => f.rule != null && f.rule === rule.name);
   }

   readonly hasFindings = (rule: RichTitleRuleDraft): boolean => this.ruleFindings(rule).length > 0;

   readonly driverType = (): string => this.preview?.driverType || "double";

   readonly chip = (rule: RichTitleRuleDraft): RichTitleRuleChip => {
      const badge = this.run.type === "badge";
      const ink = rule.foreground || this.run.foreground || (badge ? NEUTRAL :
         hasDefaultFill(this.run) ? this.defaultFill(this.dark) : null);
      const fill = rule.background || this.run.background || NEUTRAL;
      return {
         ink: chipColor(ink, false, this.tones, this.dark),
         fill: badge ? chipColor(fill, true, this.tones, this.dark) : null,
         pill: badge
      };
   };

   add(): void {
      this.list?.add();
   }

   setColor(rule: RichTitleRuleDraft, color: string | null): void {
      rule.foreground = color;
      this.changed.emit();
   }

   setBadgeColors(rule: RichTitleRuleDraft, colors: BadgeColors): void {
      rule.background = colors.background;
      rule.foreground = colors.foreground;
      this.changed.emit();
   }

   setFontMode(rule: RichTitleRuleDraft, mode: string): void {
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
      return shownFindings(this.findings).filter(f => f.field === "STATE_WORD" && !f.rule);
   }

   setStateWord(on: boolean): void {
      this.run.showStateWord = on;
      this.changed.emit();
   }
}
