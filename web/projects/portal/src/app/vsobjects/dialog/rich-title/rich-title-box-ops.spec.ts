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
   RichTitleBoxDraft, RichTitleCellDraft, RichTitleDraft, RichTitleRuleDraft, RichTitleRunDraft
} from "./rich-title-draft";
import { deleteRun, moveRun, moveRunToColumn, RICH_TITLE_CAPS } from "./rich-title-draft-ops";
import {
   boxColourAloneHint, boxDriverExpression, followableRuns, followedRun, followNote, followRun,
   insertBoxStateBadge, isFollowable, startBoxRules, useOwnDriver
} from "./rich-title-box-ops";

function run(id: string, value: string, over: Partial<RichTitleRunDraft> = {}): RichTitleRunDraft {
   return {
      type: "text", id, value, nullText: null, format: null, font: null, foreground: null,
      breakBefore: false, driver: null, ...over
   };
}

function toned(foreground: string | null, background: string | null = null): RichTitleRuleDraft {
   return {
      name: "Bad", conditions: [{ operation: 4 }], foreground, background, font: null
   };
}

function box(over: Partial<RichTitleBoxDraft> = {}): RichTitleBoxDraft {
   return {
      background: null, foreground: null, radius: 0,
      padding: { top: 0, left: 0, bottom: 0, right: 0 }, fill: false, id: null, follow: null,
      driver: null, highlights: [], ...over
   };
}

function ticketsCell(): RichTitleCellDraft {
   return {
      row: 0, col: 0, rowSpan: 1, colSpan: 1, hideWhenNarrow: false, box: box(),
      runs: [
         run("r1", "Open tickets"), run("r2", "=count"),
         run("r3", "muted", { foreground: "muted" })
      ]
   };
}

function slaCell(): RichTitleCellDraft {
   return {
      row: 0, col: 1, rowSpan: 1, colSpan: 1, hideWhenNarrow: false, box: box(),
      runs: [run("r4", "SLA", { type: "badge", driver: "=sla" })]
   };
}

function draftOf(...cells: RichTitleCellDraft[]): RichTitleDraft {
   return { columns: [], rows: [], cells, runIdMark: 10 };
}

describe("isFollowable", () => {
   it("textAndBadgeNeedADriverOrANonLiteralValue", () => {
      expect(isFollowable(run("a", "caption"))).toBe(false);
      expect(isFollowable(run("a", "=x"))).toBe(true);
      expect(isFollowable(run("a", "$(v)"))).toBe(true);
      expect(isFollowable(run("a", "caption", { driver: "=x" }))).toBe(true);
      expect(isFollowable(run("a", "caption", { type: "badge", driver: " " }))).toBe(false);
      expect(isFollowable(run("a", "=x", { type: "badge" }))).toBe(true);
   });

   it("symbolNeedsADriverAndIsNotInfo", () => {
      expect(isFollowable(run("a", "", { type: "symbol", shape: "AUTO" }))).toBe(false);
      expect(isFollowable(run("a", "", { type: "symbol", shape: "AUTO", driver: "=x" })))
         .toBe(true);
      expect(isFollowable(run("a", "", { type: "symbol", shape: "INFO", driver: "=x" })))
         .toBe(false);
   });

   it("keyIsNeverFollowable", () => {
      expect(isFollowable(run("a", "=x", { type: "key", driver: "=x" }))).toBe(false);
   });
});

describe("followableRuns", () => {
   it("listsFollowableRunsInCellOrder", () => {
      expect(followableRuns(ticketsCell()).map(r => r.id)).toEqual(["r2"]);
   });
});

describe("startBoxRules", () => {
   it("followsTheFirstFollowableRun", () => {
      const cell = ticketsCell();
      startBoxRules(cell.box, cell);
      expect(cell.box.follow).toBe("r2");
   });

   it("staysNullWithoutAFollowableRun", () => {
      const cell = ticketsCell();
      cell.runs = [cell.runs[0]];
      startBoxRules(cell.box, cell);
      expect(cell.box.follow).toBeNull();
   });

   it("keepsAnExistingFollowOrDriver", () => {
      const cell = ticketsCell();
      cell.box.driver = "=x";
      startBoxRules(cell.box, cell);
      expect(cell.box.follow).toBeNull();
      cell.box.driver = null;
      cell.box.follow = "r1";
      startBoxRules(cell.box, cell);
      expect(cell.box.follow).toBe("r1");
   });
});

describe("followRun and useOwnDriver", () => {
   it("followRunClearsTheDriver", () => {
      const cell = ticketsCell();
      cell.box.driver = "=x";
      followRun(cell.box, cell);
      expect(cell.box.driver).toBeNull();
      expect(cell.box.follow).toBe("r2");
      followRun(cell.box, cell, "r1");
      expect(cell.box.follow).toBe("r1");
   });

   it("useOwnDriverClearsFollow", () => {
      const cell = ticketsCell();
      followRun(cell.box, cell);
      useOwnDriver(cell.box);
      expect(cell.box.follow).toBeNull();
      expect(cell.box.driver).toBe("");
   });
});

describe("followedRun and followNote", () => {
   it("returnsTheFollowedRun", () => {
      const cell = ticketsCell();
      expect(followedRun(cell)).toBeNull();
      cell.box.follow = "r2";
      expect(followedRun(cell).id).toBe("r2");
      expect(followNote(cell, draftOf(cell))).toBeNull();
   });

   it("deletedRunGivesDeleted", () => {
      const cell = ticketsCell();
      const draft = draftOf(cell);
      cell.box.follow = "r2";
      deleteRun(draft, cell, cell.runs[1]);
      expect(followNote(cell, draft)).toBe("deleted");
      expect(followedRun(cell)).toBeNull();
   });

   it("aRunMovedToAnotherCellGivesMoved", () => {
      const cell = ticketsCell();
      const draft = draftOf(cell);
      draft.columns = [{ width: "FILL", align: "START" }, { width: "AUTO", align: "END" }];
      cell.box.follow = "r2";
      expect(moveRunToColumn(draft, cell, cell.runs[1], 1)).toBe(true);
      expect(followNote(cell, draft)).toBe("moved");
      expect(followedRun(cell)).toBeNull();
   });

   it("aRunMovedByArrowGivesMoved", () => {
      const cell = ticketsCell();
      const below: RichTitleCellDraft = { ...ticketsCell(), row: 1, box: box(), runs: [run("x1", "x")] };
      const draft = draftOf(cell, below);
      draft.rows = [{ height: 0, vAlign: "BASELINE" }, { height: 0, vAlign: "BASELINE" }];
      cell.box.follow = "r3";
      cell.runs[2].value = "=n";
      expect(moveRun(draft, cell, cell.runs[2], 1)).toBe(true);
      expect(followNote(cell, draft)).toBe("moved");
   });

   it("literalValueGivesUnfollowable", () => {
      const cell = ticketsCell();
      cell.box.follow = "r2";
      cell.runs[1].value = "412";
      expect(followNote(cell, draftOf(cell))).toBe("unfollowable");
      expect(followedRun(cell)).toBeNull();
   });

   it("noFollowGivesNoNote", () => {
      const cell = ticketsCell();
      expect(followNote(cell, draftOf(cell))).toBeNull();
   });
});

describe("boxDriverExpression", () => {
   it("followedRunValueThenOwnDriver", () => {
      const cell = ticketsCell();
      followRun(cell.box, cell);
      expect(boxDriverExpression(cell.box, cell)).toBe("=count");
      useOwnDriver(cell.box);
      expect(boxDriverExpression(cell.box, cell)).toBeNull();
      cell.box.driver = "=x";
      expect(boxDriverExpression(cell.box, cell)).toBe("=x");
   });

   it("followedRunDriverWinsOverItsValue", () => {
      const cell = slaCell();
      followRun(cell.box, cell);
      expect(boxDriverExpression(cell.box, cell)).toBe("=sla");
   });
});

describe("boxColourAloneHint", () => {
   it("trueForAColourRuleUntilAStateBadgeShowsTheState", () => {
      const cell = ticketsCell();
      const draft = draftOf(cell);
      followRun(cell.box, cell);
      expect(boxColourAloneHint(cell)).toBe(false);
      cell.box.highlights = [toned("tone:bad")];
      expect(boxColourAloneHint(cell)).toBe(true);
      expect(insertBoxStateBadge(draft, cell)).not.toBeNull();
      expect(boxColourAloneHint(cell)).toBe(false);
   });

   it("trueNextToAStateBadgeThatNoRuleCanFill", () => {
      const cell = ticketsCell();
      followRun(cell.box, cell);
      cell.box.highlights = [toned("tone:bad")];
      const badge = run("r9", "", { type: "badge", showStateWord: true, driver: "=count" });
      cell.runs.push(badge);
      expect(boxColourAloneHint(cell)).toBe(true);
      badge.highlights = [{ ...toned("tone:bad"), conditions: [] }];
      expect(boxColourAloneHint(cell)).toBe(true);
      badge.highlights = [toned("tone:bad")];
      expect(boxColourAloneHint(cell)).toBe(false);
   });

   it("falseForAColourRuleWithoutACondition", () => {
      const cell = ticketsCell();
      followRun(cell.box, cell);
      cell.box.highlights = [{ ...toned("tone:bad"), conditions: [] }];
      expect(boxColourAloneHint(cell)).toBe(false);
   });

   it("falseWithoutADriverAndNoStateBadgeIsOffered", () => {
      const cell = ticketsCell();
      cell.runs = [];
      cell.box.highlights = [toned("tone:bad")];
      expect(boxDriverExpression(cell.box, cell)).toBeNull();
      expect(boxColourAloneHint(cell)).toBe(false);
      cell.runs.push(<RichTitleRunDraft> { type: "badge", showStateWord: true, driver: null });
      expect(boxColourAloneHint(cell)).toBe(false);
   });

   it("falseWhenNoRuleSetsAColour", () => {
      const cell = ticketsCell();
      followRun(cell.box, cell);
      cell.box.highlights = [toned(null)];
      expect(boxColourAloneHint(cell)).toBe(false);
   });
});

describe("insertBoxStateBadge", () => {
   it("appendsABadgeWithTheBoxDriverAndCopiedRules", () => {
      const cell = ticketsCell();
      const draft = draftOf(cell);
      followRun(cell.box, cell);
      cell.box.highlights = [toned("tone:bad"), toned("#ff0000", "tone:good")];
      const badge = insertBoxStateBadge(draft, cell);
      expect(cell.runs[cell.runs.length - 1]).toBe(badge);
      expect(badge.type).toBe("badge");
      expect(badge.id).toBe("r11");
      expect(badge.value).toBe("");
      expect(badge.driver).toBe("=count");
      expect(badge.showStateWord).toBe(true);
      expect(badge.highlights[0].foreground).toBe("tone:bad");
      expect(badge.highlights[0].background).toBe("tone:bad");
      expect(badge.highlights[1].background).toBeNull();
      expect(badge.highlights[0]).not.toBe(cell.box.highlights[0]);
      expect(cell.box.highlights[1].background).toBe("tone:good");
   });

   it("theBadgeGetsTheFirstFreeNameAndTheOthersKeepTheirs", () => {
      const cell = ticketsCell();
      const other = slaCell();
      other.runs[0].name = "badge1";
      const draft = draftOf(cell, other);
      cell.runs.forEach((r, i) => r.name = "n" + i);
      followRun(cell.box, cell);
      expect(insertBoxStateBadge(draft, cell).name).toBe("badge2");
      expect(cell.runs.map(r => r.name)).toEqual(["n0", "n1", "n2", "badge2"]);
      expect(other.runs[0].name).toBe("badge1");
   });

   it("returnsNullAtTheRunCap", () => {
      const cell = ticketsCell();
      const draft = draftOf(cell);
      followRun(cell.box, cell);

      while(cell.runs.length < RICH_TITLE_CAPS.runsPerCell) {
         cell.runs.push(run("x" + cell.runs.length, "t"));
      }

      expect(insertBoxStateBadge(draft, cell)).toBeNull();
      expect(cell.runs.length).toBe(RICH_TITLE_CAPS.runsPerCell);
      expect(draft.runIdMark).toBe(10);
   });
});
