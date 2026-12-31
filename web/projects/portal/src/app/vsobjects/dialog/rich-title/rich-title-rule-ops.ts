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
import { DataRef } from "../../../common/data/data-ref";
import {
   RichTitleCellDraft, RichTitleDraft, RichTitlePolarity, RichTitleRuleDraft, RichTitleRunDraft
} from "./rich-title-draft";
import { pointerNote, splitAtTriangles, TrianglePiece } from "./rich-title-checks";
import {
   convertRun, ensureRunNames, isInfoSymbol, isSeriesColor, isShapesRun, newRunId,
   RICH_TITLE_CAPS
} from "./rich-title-draft-ops";

export interface RichTitleRuleOwner {
   highlights?: RichTitleRuleDraft[] | null;
}

export const RICH_TITLE_RULE_CAP = 8;

const GREATER_THAN = 4;
const LESS_THAN = 3;
const BETTER = "Better";
const WORSE = "Worse";

export function driverField(type: string): DataRef {
   return <any> {
      classType: "ColumnRef", name: "Driver", view: "Driver", dataType: type,
      dataRefModel: {
         classType: "AttributeRef", name: "Driver", attribute: "Driver", view: "Driver",
         dataType: type
      }
   };
}

function rule(name: string, operation: number, tone: string): RichTitleRuleDraft {
   return {
      name,
      conditions: [{
         jsonType: "condition", field: driverField("double"), operation,
         values: [{ value: 0, type: "VALUE" }], level: 0, equal: false, negated: false
      }],
      foreground: tone, background: tone, font: null
   };
}

export function ruleDisplayName(name: string): string {
   return name === BETTER ? "_#(js:Better)" : name === WORSE ? "_#(js:Worse)" : name;
}

// what the Driver reads now, for the line under the rules
export function driverNowText(text: string | null | undefined): string {
   return text == null ? "_#(js:Driver is empty)" : "_#(js:Driver now:) " + text;
}

export function seedPair(polarity: RichTitlePolarity): RichTitleRuleDraft[] {
   return polarity === "HIGHER_WORSE" ?
      [rule(WORSE, GREATER_THAN, "tone:bad"), rule(BETTER, LESS_THAN, "tone:good")] :
      [rule(BETTER, GREATER_THAN, "tone:good"), rule(WORSE, LESS_THAN, "tone:bad")];
}

function sameCondition(a: any, b: any): boolean {
   const av = a.values || [];
   const bv = b.values || [];

   return a.operation === b.operation && a.level === b.level && a.equal === b.equal &&
      a.negated === b.negated && av.length === bv.length &&
      av.every((v: any, i: number) => v.value === bv[i].value && v.type === bv[i].type);
}

function sameRule(a: RichTitleRuleDraft, b: RichTitleRuleDraft): boolean {
   const ac = a.conditions || [];
   const bc = b.conditions || [];

   return a.name === b.name && (a.foreground || null) === (b.foreground || null) &&
      (a.background || null) === (b.background || null) && a.font == null && b.font == null &&
      ac.length === bc.length && ac.every((c, i) => sameCondition(c, bc[i]));
}

export function isUneditedPair(run: RichTitleRunDraft): boolean {
   if(!run.polarity || !run.highlights) {
      return false;
   }

   const pair = seedPair(run.polarity);
   return run.highlights.length === pair.length &&
      pair.every((p, i) => sameRule(run.highlights[i], p));
}

export function setPolarity(run: RichTitleRunDraft, polarity: RichTitlePolarity | null)
   : "done" | "ask"
{
   const empty = !run.highlights || run.highlights.length === 0;

   if(polarity == null) {
      if(isUneditedPair(run)) {
         run.highlights = [];
      }

      run.polarity = null;
      return "done";
   }

   if(empty || isUneditedPair(run)) {
      run.highlights = seedPair(polarity);
      run.polarity = polarity;
      return "done";
   }

   return "ask";
}

export function replaceWithPair(run: RichTitleRunDraft, polarity: RichTitlePolarity): void {
   run.highlights = seedPair(polarity);
   run.polarity = polarity;
}

function nameUsed(run: RichTitleRuleOwner, name: string, except: number = -1): boolean {
   return (run.highlights || []).some((r, i) => i !== except && r.name === name);
}

export function addRule(run: RichTitleRuleOwner, name: string): RichTitleRuleDraft | null {
   const rules = run.highlights || [];

   if(rules.length >= RICH_TITLE_RULE_CAP || nameUsed(run, name)) {
      return null;
   }

   const added: RichTitleRuleDraft = {
      name, conditions: [], foreground: null, background: null, font: null
   };
   run.highlights = [...rules, added];
   return added;
}

export function renameRule(run: RichTitleRuleOwner, index: number, name: string): boolean {
   if(!run.highlights || !run.highlights[index] || nameUsed(run, name, index)) {
      return false;
   }

   const current = run.highlights[index].name;

   // the shown text of a seeded rule is not a new name
   if(name !== current && name === ruleDisplayName(current)) {
      return false;
   }

   run.highlights[index].name = name;
   return true;
}

export function moveRule(run: RichTitleRuleOwner, index: number, dir: -1 | 1): void {
   const rules = run.highlights;
   const target = index + dir;

   if(!rules || index < 0 || index >= rules.length || target < 0 || target >= rules.length) {
      return;
   }

   const moved = rules[index];
   rules[index] = rules[target];
   rules[target] = moved;
}

export function deleteRule(run: RichTitleRuleOwner, index: number): void {
   if(run.highlights && index >= 0 && index < run.highlights.length) {
      run.highlights.splice(index, 1);
   }
}

export function driverFieldShown(run: RichTitleRunDraft, opened: boolean): boolean {
   if(isInfoSymbol(run)) {
      return false;
   }

   return (run.type !== "text" && run.type !== "progress") || driverSet(run) || opened;
}

function driverSet(run: RichTitleRunDraft): boolean {
   return !!run.driver && run.driver.trim() !== "";
}

// a rule without a condition never matches
export function hasCondition(rule: RichTitleRuleDraft): boolean {
   return rule.conditions?.length > 0;
}

// a badge gets its state word from a matching rule
export function showsStateWord(run: RichTitleRunDraft): boolean {
   return run.type === "badge" && !!run.showStateWord && (run.highlights || []).some(hasCondition);
}

export function driverUsers(run: RichTitleRunDraft, seriesColours: boolean = true): string[] {
   const users: string[] = [];

   if(run.type === "symbol" && run.shape === "AUTO") {
      users.push("_#(js:Auto shape)");
   }

   if(showsLeadingDriver(run) && !run.leadingDriver) {
      users.push("_#(js:Leading symbol)");
   }

   const rules = (run.highlights || []).filter(hasCondition).length;

   if(rules > 0) {
      users.push("_#(js:Highlight rules) (" + rules + ")");
   }

   // a series colour is checked on its own, the Driver only when one is set; a bar checks its data
   // and a trend never hides
   if(run.hideWhenEmpty && run.type !== "progress" && run.type !== "trend" &&
      (!(seriesColours && isSeriesColor(run.foreground)) || driverSet(run)))
   {
      users.push("_#(js:Hide when missing)");
   }

   return users;
}

export function hideLabel(run: RichTitleRunDraft, seriesColours: boolean = true): string {
   if(run.type === "progress") {
      return "_#(js:Hide when the value or target is missing)";
   }

   const series = seriesColours && isSeriesColor(run.foreground);
   const driver = driverSet(run);

   if(series) {
      return driver ?
         "_#(js:Hide when its series isn't in the chart or the Driver is missing)" :
         "_#(js:Hide when its series isn't in the chart)";
   }

   return driver || run.type === "symbol" || isShapesRun(run) ?
      "_#(js:Hide when the Driver is missing)" :
      "_#(js:Hide when the value is missing)";
}

export function showsLeadingDriver(run: RichTitleRunDraft): boolean {
   return run.type === "badge" && run.shape === "AUTO";
}

// a run that shows the driver's state without colour
function showsState(run: RichTitleRunDraft, driver: string): boolean {
   if(run.driver !== driver) {
      return false;
   }

   return run.type === "symbol" && run.shape === "AUTO" ||
      showsStateWord(run) ||
      showsLeadingDriver(run) && (!run.leadingDriver?.trim() || run.leadingDriver === driver);
}

export function colourAloneHint(cell: RichTitleCellDraft, run: RichTitleRunDraft)
   : "text" | "badge" | null
{
   const rules = (run.highlights || []).filter(hasCondition);

   if(run.type === "badge") {
      return rules.some(r => !!r.foreground || !!r.background) && !run.showStateWord ?
         "badge" : null;
   }

   if(run.type === "text" && rules.some(r => !!r.foreground) && !!run.driver &&
      !cell.runs.some(r => r !== run && showsState(r, run.driver)))
   {
      return "text";
   }

   return null;
}

function copyRule(rule: RichTitleRuleDraft): RichTitleRuleDraft {
   return JSON.parse(JSON.stringify(rule));
}

export function newRun(draft: RichTitleDraft, run: RichTitleRunDraft,
                type: "symbol" | "badge"): RichTitleRunDraft
{
   return {
      type, id: newRunId(draft), value: "", nullText: null, format: null, font: null,
      foreground: null, breakBefore: false, shape: type === "symbol" ? "AUTO" : null,
      driver: run.driver, background: null
   };
}

// A direction symbol takes the run's rules, without background or font.
function directionRules(run: RichTitleRunDraft): RichTitleRuleDraft[] {
   return (run.highlights || []).map(r => {
      const copy = copyRule(r);
      copy.background = null;
      copy.font = null;
      return copy;
   });
}

export function insertDirectionSymbol(draft: RichTitleDraft, cell: RichTitleCellDraft,
                                      run: RichTitleRunDraft): RichTitleRunDraft | null
{
   if(cell.runs.length >= RICH_TITLE_CAPS.runsPerCell) {
      return null;
   }

   const symbol = newRun(draft, run, "symbol");
   symbol.breakBefore = run.breakBefore;
   run.breakBefore = false;
   symbol.highlights = directionRules(run);
   cell.runs.splice(cell.runs.indexOf(run), 0, symbol);
   ensureRunNames(draft);
   return symbol;
}

// A state badge rule takes a tone foreground as its background, otherwise none.
export function stateRules(rules: RichTitleRuleDraft[] | null | undefined): RichTitleRuleDraft[] {
   return (rules || []).map(r => {
      const copy = copyRule(r);
      copy.background = copy.foreground && copy.foreground.startsWith("tone:") ?
         copy.foreground : null;
      return copy;
   });
}

export function insertStateBadge(draft: RichTitleDraft, cell: RichTitleCellDraft,
                                 run: RichTitleRunDraft): RichTitleRunDraft | null
{
   if(cell.runs.length >= RICH_TITLE_CAPS.runsPerCell) {
      return null;
   }

   const badge = newRun(draft, run, "badge");
   badge.showStateWord = true;
   badge.highlights = stateRules(run.highlights);
   cell.runs.splice(cell.runs.indexOf(run) + 1, 0, badge);
   ensureRunNames(draft);
   return badge;
}

function symbolShape(up: boolean): "UP" | "DOWN" {
   return up ? "UP" : "DOWN";
}

// Turns a typed triangle into an up/down symbol; returns the run to select, or null if unchanged.
export function useDirectionSymbol(draft: RichTitleDraft, cell: RichTitleCellDraft,
                                   run: RichTitleRunDraft): RichTitleRunDraft | null
{
   const note = pointerNote(cell, run);

   if(!note || !note.action || note.capped || cell.runs.indexOf(run) < 0) {
      return null;
   }

   if(note.action === "auto") {
      return insertDirectionSymbol(draft, cell, run);
   }

   const value = run.value || "";

   if(note.action === "leading") {
      const trimmed = value.trimStart();
      const first = <{ up: boolean, chars: string }> splitAtTriangles(trimmed)[0];
      run.value = trimmed.substring(first.chars.length).replace(/^\s+/, "");
      run.shape = symbolShape(first.up);
      return run;
   }

   const pieces = splitAtTriangles(value);
   const hideWhenEmpty = !!run.hideWhenEmpty && !!run.driver && run.driver.trim() !== "";
   const template: RichTitleRunDraft = JSON.parse(JSON.stringify(run));
   const out: RichTitleRunDraft[] = [];
   const keep = Math.max(0, pieces.findIndex(p => "text" in p));
   const breakBefore = run.breakBefore;
   const spaceBefore = run.spaceBefore;
   let first: RichTitleRunDraft = null;

   pieces.forEach((piece: TrianglePiece, index: number) => {
      let item: RichTitleRunDraft;

      if("up" in piece) {
         if(index === keep) {
            item = run;
            convertRun(run, "symbol");
            run.value = "";
            run.nullText = null;
            run.format = null;
         }
         else {
            item = newRun(draft, run, "symbol");
            item.font = run.font ? { ...run.font } : null;
            item.foreground = run.foreground;
            item.highlights = directionRules(run);
         }

         item.shape = symbolShape(piece.up);
         item.hideWhenEmpty = hideWhenEmpty;
         first = first || item;
      }
      else if(index === keep) {
         item = run;
         run.value = piece.text;
      }
      else {
         item = JSON.parse(JSON.stringify(template));
         item.id = newRunId(draft);
         item.name = null;
         item.value = piece.text;
      }

      item.breakBefore = index === 0 && breakBefore;
      item.spaceBefore = index === 0 && !!spaceBefore;

      out.push(item);
   });

   cell.runs.splice(cell.runs.indexOf(run), 1, ...out);
   ensureRunNames(draft);
   return first;
}
