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

import { RichTitleCellDraft, RichTitleRuleDraft, RichTitleRunDraft } from "./rich-title-draft";
import { RICH_TITLE_CAPS } from "./rich-title-draft-ops";
import {
   addRule, colourAloneHint, deleteRule, driverField, insertDirectionSymbol, insertStateBadge,
   isUneditedPair, moveRule, renameRule, replaceWithPair, RICH_TITLE_RULE_CAP, ruleDisplayName,
   seedPair,
   setPolarity, showsDriver, showsLeadingDriver
} from "./rich-title-rule-ops";

const SEEDED_PAIR = [{"name":"Better","conditions":[{"jsonType":"condition","field":{"classType":"ColumnRef","name":"Driver","view":"Driver","dataType":"double","dataRefModel":{"classType":"AttributeRef","name":"Driver","attribute":"Driver","view":"Driver","dataType":"double"}},"operation":4,"values":[{"value":0,"type":"VALUE"}],"level":0,"equal":false,"negated":false}],"foreground":"tone:good","background":"tone:good","font":null},
 {"name":"Worse","conditions":[{"jsonType":"condition","field":{"classType":"ColumnRef","name":"Driver","view":"Driver","dataType":"double","dataRefModel":{"classType":"AttributeRef","name":"Driver","attribute":"Driver","view":"Driver","dataType":"double"}},"operation":3,"values":[{"value":0,"type":"VALUE"}],"level":0,"equal":false,"negated":false}],"foreground":"tone:bad","background":"tone:bad","font":null}];

function run(type: "text" | "symbol" | "badge" = "text"): RichTitleRunDraft {
   return {
      type, id: "r1", value: "v", nullText: null, format: null, font: null, foreground: null,
      breakBefore: false, shape: type === "text" ? undefined : "AUTO", driver: null,
      background: null
   };
}

function cellOf(...runs: RichTitleRunDraft[]): RichTitleCellDraft {
   return { row: 0, col: 0, rowSpan: 1, colSpan: 1, hideWhenNarrow: false, box: null, runs };
}

function draftOf(cell: RichTitleCellDraft): any {
   return { columns: [], rows: [], cells: [cell], runIdMark: 10 };
}

describe("rich title rule ops", () => {
   it("seedPairMatchesTheServerFixture", () => {
      const pair = seedPair("HIGHER_BETTER");
      expect(pair[0].name).toBe("Better");
      expect(pair[1].name).toBe("Worse");
      expect(pair).toEqual(SEEDED_PAIR);
   });

   it("seededRulesAreUneditedUntilRenamed", () => {
      const r = run("badge");
      setPolarity(r, "HIGHER_BETTER");
      expect(isUneditedPair(r)).toBe(true);
      expect(renameRule(r, 0, "Great")).toBe(true);
      expect(isUneditedPair(r)).toBe(false);
   });

   it("renamingToTheDisplayedTextOfASeededRuleChangesNothing", () => {
      const r = run("badge");
      setPolarity(r, "HIGHER_BETTER");
      expect(renameRule(r, 0, "_#(js:Better)")).toBe(false);
      expect(r.highlights[0].name).toBe("Better");
      expect(isUneditedPair(r)).toBe(true);
   });

   it("ruleDisplayNameTranslatesOnlySeededWords", () => {
      expect(ruleDisplayName("Better")).toBe("_#(js:Better)");
      expect(ruleDisplayName("Worse")).toBe("_#(js:Worse)");
      expect(ruleDisplayName("Behind")).toBe("Behind");
   });

   it("higherIsWorseSwapsTones", () => {
      const pair = seedPair("HIGHER_WORSE");
      expect(pair[0].name).toBe("Worse");
      expect(pair[0].foreground).toBe("tone:bad");
      expect(pair[0].conditions[0].operation).toBe(4);
      expect(pair[1].name).toBe("Better");
      expect(pair[1].foreground).toBe("tone:good");
      expect(pair[1].conditions[0].operation).toBe(3);
   });

   it("aNewDirectionSeedsAndSwitchingReseeds", () => {
      const r = run("badge");
      expect(setPolarity(r, "HIGHER_BETTER")).toBe("done");
      expect(r.polarity).toBe("HIGHER_BETTER");
      expect(r.highlights[0].name).toBe("Better");
      expect(setPolarity(r, "HIGHER_WORSE")).toBe("done");
      expect(r.polarity).toBe("HIGHER_WORSE");
      expect(r.highlights[0].name).toBe("Worse");
   });

   it("editedRulesAsk", () => {
      const r = run("badge");
      setPolarity(r, "HIGHER_BETTER");
      expect(renameRule(r, 0, "Great")).toBe(true);
      expect(isUneditedPair(r)).toBe(false);
      expect(setPolarity(r, "HIGHER_WORSE")).toBe("ask");
      expect(r.polarity).toBe("HIGHER_BETTER");
      expect(r.highlights[0].name).toBe("Great");
      replaceWithPair(r, "HIGHER_WORSE");
      expect(r.polarity).toBe("HIGHER_WORSE");
      expect(r.highlights).toEqual(seedPair("HIGHER_WORSE"));
   });

   it("noneRemovesOnlyAnUneditedPair", () => {
      const r = run("badge");
      setPolarity(r, "HIGHER_BETTER");
      expect(setPolarity(r, null)).toBe("done");
      expect(r.highlights).toEqual([]);
      expect(r.polarity).toBeNull();

      setPolarity(r, "HIGHER_BETTER");
      renameRule(r, 1, "Poor");
      expect(setPolarity(r, null)).toBe("done");
      expect(r.highlights.length).toBe(2);
      expect(r.polarity).toBeNull();
   });

   it("addRuleRefusesDuplicatesAndTheCap", () => {
      const r = run();
      expect(addRule(r, "a")).toEqual(
         { name: "a", conditions: [], foreground: null, background: null, font: null });
      expect(addRule(r, "a")).toBeNull();

      for(let i = 1; i < RICH_TITLE_RULE_CAP; i++) {
         expect(addRule(r, "n" + i)).not.toBeNull();
      }

      expect(r.highlights.length).toBe(8);
      expect(addRule(r, "ninth")).toBeNull();
      expect(r.highlights.length).toBe(8);
   });

   it("renameMoveDelete", () => {
      const r = run();
      addRule(r, "a");
      addRule(r, "b");
      addRule(r, "c");
      expect(renameRule(r, 0, "b")).toBe(false);
      expect(renameRule(r, 0, "a")).toBe(true);
      expect(renameRule(r, 0, "z")).toBe(true);
      moveRule(r, 0, 1);
      expect(r.highlights.map(h => h.name)).toEqual(["b", "z", "c"]);
      moveRule(r, 0, -1);
      expect(r.highlights.map(h => h.name)).toEqual(["b", "z", "c"]);
      moveRule(r, 2, 1);
      expect(r.highlights.map(h => h.name)).toEqual(["b", "z", "c"]);
      deleteRule(r, 1);
      expect(r.highlights.map(h => h.name)).toEqual(["b", "c"]);
   });

   it("driverVisibilityFollowsTheTable", () => {
      const rule = seedPair("HIGHER_BETTER")[0];

      const text = run("text");
      expect(showsDriver(text)).toBe(false);
      text.highlights = [rule];
      expect(showsDriver(text)).toBe(true);
      text.highlights = [];
      text.hideWhenEmpty = true;
      expect(showsDriver(text)).toBe(true);

      const symbol = run("symbol");
      expect(showsDriver(symbol)).toBe(true);
      symbol.shape = "UP";
      expect(showsDriver(symbol)).toBe(false);
      symbol.highlights = [rule];
      expect(showsDriver(symbol)).toBe(true);
      symbol.highlights = null;
      symbol.hideWhenEmpty = true;
      expect(showsDriver(symbol)).toBe(true);

      const badge = run("badge");
      expect(showsDriver(badge)).toBe(true);
      badge.shape = "UP";
      expect(showsDriver(badge)).toBe(false);
      badge.highlights = [rule];
      expect(showsDriver(badge)).toBe(true);
      badge.highlights = null;
      badge.hideWhenEmpty = true;
      expect(showsDriver(badge)).toBe(true);
   });

   it("aRuleWithoutAConditionDoesNotShowTheDriver", () => {
      const empty = (): RichTitleRuleDraft => ({
         name: "a", conditions: [], foreground: "#ff0000", background: null, font: null
      });
      const withCondition = seedPair("HIGHER_BETTER")[0];

      const text = run("text");
      text.highlights = [empty()];
      expect(showsDriver(text)).toBe(false);
      text.highlights = [empty(), withCondition];
      expect(showsDriver(text)).toBe(true);

      const symbol = run("symbol");
      symbol.shape = "UP";
      symbol.highlights = [empty()];
      expect(showsDriver(symbol)).toBe(false);
      symbol.highlights = [withCondition];
      expect(showsDriver(symbol)).toBe(true);

      const badge = run("badge");
      badge.shape = "UP";
      badge.highlights = [empty()];
      expect(showsDriver(badge)).toBe(false);
      badge.highlights = [withCondition];
      expect(showsDriver(badge)).toBe(true);
   });

   it("showsLeadingDriverIsABadgeWithAutoShape", () => {
      const badge = run("badge");
      expect(showsLeadingDriver(badge)).toBe(true);
      badge.shape = "UP";
      expect(showsLeadingDriver(badge)).toBe(false);
      expect(showsLeadingDriver(run("symbol"))).toBe(false);
      expect(showsLeadingDriver(run("text"))).toBe(false);
   });

   it("theHintAsksForASecondCue", () => {
      const text = run("text");
      text.driver = "=delta";
      text.highlights = [{ name: "x", conditions: [], foreground: "tone:bad", background: null,
                           font: null }];
      const cell = cellOf(text);
      expect(colourAloneHint(cell, text)).toBe("text");

      const symbol = run("symbol");
      symbol.driver = "=delta";
      cell.runs.push(symbol);
      expect(colourAloneHint(cell, text)).toBeNull();
      expect(colourAloneHint(cell, symbol)).toBeNull();

      const noDriver = run("text");
      noDriver.highlights = text.highlights;
      expect(colourAloneHint(cellOf(noDriver), noDriver)).toBeNull();

      const badge = run("badge");
      badge.highlights = [{ name: "x", conditions: [], foreground: null, background: "tone:bad",
                            font: null }];
      expect(colourAloneHint(cellOf(badge), badge)).toBe("badge");
      badge.showStateWord = true;
      expect(colourAloneHint(cellOf(badge), badge)).toBeNull();
   });

   it("insertDirectionSymbolKeepsTheLine", () => {
      const r = run("text");
      r.id = "r5";
      r.driver = "=delta";
      r.breakBefore = true;
      r.highlights = [{ name: "Up", conditions: [{ k: 1 }], foreground: "tone:good",
                        background: "tone:good", font: { fontFamily: "Arial" } as any }];
      const cell = cellOf(r);
      const sym = insertDirectionSymbol(draftOf(cell), cell, r);
      expect(cell.runs).toEqual([sym, r]);
      expect(sym.type).toBe("symbol");
      expect(sym.shape).toBe("AUTO");
      expect(sym.driver).toBe("=delta");
      expect(sym.breakBefore).toBe(true);
      expect(r.breakBefore).toBe(false);
      expect(sym.highlights.length).toBe(1);
      expect(sym.highlights[0].foreground).toBe("tone:good");
      expect(sym.highlights[0].background).toBeNull();
      expect(sym.highlights[0].font).toBeNull();
      expect(sym.highlights[0].conditions).toEqual([{ k: 1 }]);
      expect(sym.highlights[0].conditions).not.toBe(r.highlights[0].conditions);
      expect(r.highlights[0].background).toBe("tone:good");
   });

   it("insertStateBadgeCopiesRules", () => {
      const r = run("text");
      r.driver = "=delta";
      const font = { fontFamily: "Arial" } as any;
      r.highlights = [
         { name: "Bad", conditions: [], foreground: "tone:bad", background: null, font },
         { name: "Custom", conditions: [], foreground: "#123456", background: null, font: null }
      ];
      const cell = cellOf(r);
      const badge = insertStateBadge(draftOf(cell), cell, r);
      expect(cell.runs).toEqual([r, badge]);
      expect(badge.type).toBe("badge");
      expect(badge.value).toBe("");
      expect(badge.driver).toBe("=delta");
      expect(badge.showStateWord).toBe(true);
      expect(badge.highlights[0].background).toBe("tone:bad");
      expect(badge.highlights[0].foreground).toBe("tone:bad");
      expect(badge.highlights[0].font).toEqual(font);
      expect(badge.highlights[1].foreground).toBe("#123456");
      expect(badge.highlights[1].background).toBeNull();
   });

   it("insertsRespectTheCap", () => {
      const runs: RichTitleRunDraft[] = [];

      for(let i = 0; i < RICH_TITLE_CAPS.runsPerCell; i++) {
         runs.push(run("text"));
      }

      const cell = cellOf(...runs);
      expect(insertDirectionSymbol(draftOf(cell), cell, runs[0])).toBeNull();
      expect(insertStateBadge(draftOf(cell), cell, runs[0])).toBeNull();
      expect(cell.runs.length).toBe(12);
   });

   it("driverFieldIsTyped", () => {
      const field = driverField("date");
      expect(field.dataType).toBe("date");
      expect((<any> field).dataRefModel.dataType).toBe("date");
   });
});

