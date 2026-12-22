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
import { Tool } from "../../../../../../shared/util/tool";
import {
   RichTitleCellDraft, RichTitleComparison, RichTitleComparisonMeasure, RichTitleDraft,
   RichTitleRunDraft
} from "./rich-title-draft";
import { addRun } from "./rich-title-draft-ops";
import { setPolarity } from "./rich-title-rule-ops";

export type RichTitleComparisonKind = "label" | "change" | "percentChange";

export interface RichTitleComparisonChoice {
   kind: RichTitleComparisonKind;
   // null for the label
   measure: RichTitleComparisonMeasure | null;
}

/** Why the chart offers no comparison runs, or null when it does. */
export function comparisonReason(comparison: RichTitleComparison | null,
                                 loaded: boolean): string | null
{
   if(!loaded) {
      return "_#(js:Loading)";
   }

   if(comparison?.available) {
      return null;
   }

   switch(comparison?.reason) {
   case "none":
      return "_#(js:richTitle.comparison.none)";
   case "invalid":
      return "_#(js:richTitle.comparison.invalid)";
   case "notApplied":
      return "_#(js:date.comparison.notApplied.chart)";
   default:
      return "_#(js:shelf.tile.unavailable)";
   }
}

/** Adds an ordinary run set up for the choice; null when the cell takes no more. */
export function addComparisonRun(draft: RichTitleDraft,
                                 after: { cell: RichTitleCellDraft, run: RichTitleRunDraft } |
                                    { row: number },
                                 comparison: RichTitleComparison,
                                 choice: RichTitleComparisonChoice): RichTitleRunDraft | null
{
   const label = choice.kind === "label";

   if(!label && !choice.measure) {
      return null;
   }

   const run = addRun(draft, after, label ? "text" : "badge");

   if(!run) {
      return null;
   }

   run.hideWhenEmpty = true;

   if(label) {
      run.value = comparison.labelValue;
      return run;
   }

   const percent = choice.kind === "percentChange";
   const measure = choice.measure;
   run.value = percent ? measure.percentValue : measure.changeValue;
   // a copy, so editing one run leaves the next one alone
   run.format = Tool.clone((percent ? measure.percentFormat : measure.changeFormat) ?? null);
   run.shape = "AUTO";
   run.signed = true;
   setPolarity(run, "HIGHER_BETTER");
   return run;
}
