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
import { newRunId, RICH_TITLE_CAPS } from "./rich-title-draft-ops";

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

function nameUsed(run: RichTitleRunDraft, name: string, except: number = -1): boolean {
   return (run.highlights || []).some((r, i) => i !== except && r.name === name);
}

export function addRule(run: RichTitleRunDraft, name: string): RichTitleRuleDraft | null {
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

export function renameRule(run: RichTitleRunDraft, index: number, name: string): boolean {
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

export function moveRule(run: RichTitleRunDraft, index: number, dir: -1 | 1): void {
   const rules = run.highlights;
   const target = index + dir;

   if(!rules || index < 0 || index >= rules.length || target < 0 || target >= rules.length) {
      return;
   }

   const moved = rules[index];
   rules[index] = rules[target];
   rules[target] = moved;
}

export function deleteRule(run: RichTitleRunDraft, index: number): void {
   if(run.highlights && index >= 0 && index < run.highlights.length) {
      run.highlights.splice(index, 1);
   }
}

// a rule counts only once it has a condition
function hasRules(run: RichTitleRunDraft): boolean {
   return (run.highlights || []).some(r => r.conditions?.length > 0);
}

export function showsDriver(run: RichTitleRunDraft): boolean {
   const forced = hasRules(run) || !!run.hideWhenEmpty;

   if(run.type === "text") {
      return forced;
   }

   return run.shape === "AUTO" || forced;
}

export function showsLeadingDriver(run: RichTitleRunDraft): boolean {
   return run.type === "badge" && run.shape === "AUTO";
}

export function colourAloneHint(cell: RichTitleCellDraft, run: RichTitleRunDraft)
   : "text" | "badge" | null
{
   const rules = run.highlights || [];

   if(run.type === "badge") {
      return rules.some(r => !!r.foreground || !!r.background) && !run.showStateWord ?
         "badge" : null;
   }

   if(run.type === "text" && rules.some(r => !!r.foreground) && !!run.driver &&
      !cell.runs.some(r => r !== run && r.type !== "text" && r.driver === run.driver))
   {
      return "text";
   }

   return null;
}

function copyRule(rule: RichTitleRuleDraft): RichTitleRuleDraft {
   return JSON.parse(JSON.stringify(rule));
}

function newRun(draft: RichTitleDraft, run: RichTitleRunDraft,
                type: "symbol" | "badge"): RichTitleRunDraft
{
   return {
      type, id: newRunId(draft), value: "", nullText: null, format: null, font: null,
      foreground: null, breakBefore: false, shape: type === "symbol" ? "AUTO" : null,
      driver: run.driver, background: null
   };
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
   symbol.highlights = (run.highlights || []).map(r => {
      const copy = copyRule(r);
      copy.background = null;
      copy.font = null;
      return copy;
   });
   cell.runs.splice(cell.runs.indexOf(run), 0, symbol);
   return symbol;
}

export function insertStateBadge(draft: RichTitleDraft, cell: RichTitleCellDraft,
                                 run: RichTitleRunDraft): RichTitleRunDraft | null
{
   if(cell.runs.length >= RICH_TITLE_CAPS.runsPerCell) {
      return null;
   }

   const badge = newRun(draft, run, "badge");
   badge.showStateWord = true;
   badge.highlights = (run.highlights || []).map(r => {
      const copy = copyRule(r);

      if(copy.foreground && copy.foreground.startsWith("tone:")) {
         copy.background = copy.foreground;
      }
      else {
         copy.background = null;
      }

      return copy;
   });
   cell.runs.splice(cell.runs.indexOf(run) + 1, 0, badge);
   return badge;
}
