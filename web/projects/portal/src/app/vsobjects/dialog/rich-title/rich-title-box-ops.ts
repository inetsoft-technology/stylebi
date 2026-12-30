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
   RichTitleBoxDraft, RichTitleCellDraft, RichTitleDraft, RichTitleRunDraft
} from "./rich-title-draft";
import { isLiteralValue } from "./rich-title-checks";
import { ensureRunNames, isInfoSymbol, RICH_TITLE_CAPS } from "./rich-title-draft-ops";
import { hasCondition, newRun, showsStateWord, stateRules } from "./rich-title-rule-ops";

function nonBlank(value: string | null | undefined): boolean {
   return !!value && value.trim() !== "";
}

export function isFollowable(run: RichTitleRunDraft): boolean {
   if(run.type === "text" || run.type === "badge") {
      return nonBlank(run.driver) || !isLiteralValue(run.value);
   }

   return run.type === "symbol" && !isInfoSymbol(run) && nonBlank(run.driver);
}

export function followableRuns(cell: RichTitleCellDraft): RichTitleRunDraft[] {
   return cell.runs.filter(isFollowable);
}

export function followedRun(cell: RichTitleCellDraft): RichTitleRunDraft | null {
   const id = cell.box?.follow;
   const run = id ? cell.runs.find(r => r.id === id) : null;
   return run && isFollowable(run) ? run : null;
}

export function followNote(cell: RichTitleCellDraft, draft: RichTitleDraft)
   : "deleted" | "moved" | "unfollowable" | null
{
   const id = cell.box?.follow;

   if(!id) {
      return null;
   }

   const run = cell.runs.find(r => r.id === id);
   if(!run) {
      const elsewhere = draft.cells.some(c => c !== cell && c.runs.some(r => r.id === id));
      return elsewhere ? "moved" : "deleted";
   }

   return isFollowable(run) ? null : "unfollowable";
}

export function startBoxRules(box: RichTitleBoxDraft, cell: RichTitleCellDraft): void {
   if(!box.follow && !box.driver) {
      box.follow = followableRuns(cell)[0]?.id ?? null;
   }
}

export function followRun(box: RichTitleBoxDraft, cell: RichTitleCellDraft, id?: string): void {
   box.driver = null;
   box.follow = id || followableRuns(cell)[0]?.id || null;
}

export function useOwnDriver(box: RichTitleBoxDraft): void {
   box.follow = null;
   box.driver = "";
}

export function boxDriverExpression(box: RichTitleBoxDraft, cell: RichTitleCellDraft)
   : string | null
{
   if(nonBlank(box.driver)) {
      return box.driver;
   }

   const run = followedRun(cell);

   if(!run) {
      return null;
   }

   return nonBlank(run.driver) ? run.driver : run.value;
}

export function boxColourAloneHint(cell: RichTitleCellDraft): boolean {
   const box = cell.box;

   if(!box || !(box.highlights || []).some(
      r => hasCondition(r) && (!!r.foreground || !!r.background)))
   {
      return false;
   }

   const driver = boxDriverExpression(box, cell);
   return driver != null &&
      !cell.runs.some(r => showsStateWord(r) && r.driver === driver);
}

export function insertBoxStateBadge(draft: RichTitleDraft, cell: RichTitleCellDraft)
   : RichTitleRunDraft | null
{
   if(cell.runs.length >= RICH_TITLE_CAPS.runsPerCell) {
      return null;
   }

   const badge = newRun(draft, <RichTitleRunDraft> { driver: boxDriverExpression(cell.box, cell) },
                        "badge");
   badge.showStateWord = true;
   badge.highlights = stateRules(cell.box.highlights);
   cell.runs.push(badge);
   ensureRunNames(draft);
   return badge;
}
