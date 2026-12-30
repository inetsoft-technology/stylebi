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
   addRule, colourAloneHint, deleteRule, driverFieldShown, driverField, driverUsers, hideLabel,
   insertDirectionSymbol, insertStateBadge,
   isUneditedPair, moveRule, renameRule, replaceWithPair, RICH_TITLE_RULE_CAP, ruleDisplayName,
   seedPair,
   setPolarity, showsLeadingDriver, useDirectionSymbol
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

const CONDITION = { operation: 4 };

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
      text.highlights = [{ name: "x", conditions: [CONDITION], foreground: "tone:bad",
                           background: null, font: null }];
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
      badge.highlights = [{ name: "x", conditions: [CONDITION], foreground: null,
                            background: "tone:bad", font: null }];
      expect(colourAloneHint(cellOf(badge), badge)).toBe("badge");
      badge.showStateWord = true;
      expect(colourAloneHint(cellOf(badge), badge)).toBeNull();
   });

   it("aRuleWithoutAConditionNeedsNoSecondCue", () => {
      const text = run("text");
      text.driver = "=delta";
      text.highlights = [{ name: "x", conditions: [], foreground: "tone:bad", background: null,
                           font: null }];
      expect(colourAloneHint(cellOf(text), text)).toBeNull();
      const badge = run("badge");
      badge.highlights = text.highlights;
      expect(colourAloneHint(cellOf(badge), badge)).toBeNull();
   });

   it("theInsertedStateBadgeRemovesTheHint", () => {
      const text = run("text");
      text.driver = "=delta";
      text.highlights = seedPair("HIGHER_BETTER");
      const cell = cellOf(text);
      expect(colourAloneHint(cell, text)).toBe("text");
      insertStateBadge(draftOf(cell), cell, text);
      expect(colourAloneHint(cell, text)).toBeNull();
   });

   describe("colourAloneHint with another run on the same Driver", () => {
      const RULE = { name: "x", conditions: [CONDITION], foreground: "tone:bad", background: null,
                     font: null };

      function hintWith(...others: Partial<RichTitleRunDraft>[]): "text" | "badge" | null {
         const text = run("text");
         text.driver = "=delta";
         text.highlights = [RULE];
         const runs = others.map(o => ({ ...run(), driver: "=delta", ...o } as RichTitleRunDraft));
         const shown = colourAloneHint(cellOf(text, ...runs), text);
         expect(colourAloneHint(cellOf(...runs, text), text)).toBe(shown);
         return shown;
      }

      const BAR: Partial<RichTitleRunDraft> = { type: "progress", target: "100" };
      const SYMBOL: Partial<RichTitleRunDraft> = { type: "symbol", shape: "AUTO" };
      const BADGE: Partial<RichTitleRunDraft> = { type: "badge", shape: null };

      it("a run that shows no state keeps the hint", () => {
         expect(hintWith(BAR)).toBe("text");
         expect(hintWith({ ...BAR, highlights: [{ name: "x", conditions: [],
            foreground: "tone:bad", background: null, font: null }] })).toBe("text");
         expect(hintWith({ type: "text" })).toBe("text");
         expect(hintWith({ type: "key" })).toBe("text");
         expect(hintWith({ ...SYMBOL, shape: "UP" })).toBe("text");
         expect(hintWith(BADGE)).toBe("text");
         expect(hintWith({ ...BADGE, shape: "DOT" })).toBe("text");
         expect(hintWith({ ...BADGE, shape: "AUTO", leadingDriver: "=other" })).toBe("text");
      });

      it("a state word that no rule can show keeps the hint", () => {
         expect(hintWith({ ...BADGE, showStateWord: true })).toBe("text");
         expect(hintWith({ ...BADGE, showStateWord: true, highlights: [] })).toBe("text");
         expect(hintWith({ ...BADGE, showStateWord: true,
                           highlights: [{ ...RULE, conditions: [] }] })).toBe("text");
      });

      it("an Auto symbol or a badge that shows the state removes the hint", () => {
         expect(hintWith(SYMBOL)).toBeNull();
         expect(hintWith({ ...BADGE, showStateWord: true, highlights: [RULE] })).toBeNull();
         expect(hintWith({ ...BADGE, shape: "AUTO" })).toBeNull();
         expect(hintWith({ ...BADGE, shape: "AUTO", leadingDriver: " " })).toBeNull();
         expect(hintWith({ ...BADGE, shape: "AUTO", leadingDriver: "=delta" })).toBeNull();
         expect(hintWith(BAR, SYMBOL)).toBeNull();
         expect(hintWith(BAR, { ...BADGE, showStateWord: true, highlights: [RULE] })).toBeNull();
      });

      it("a run with another Driver keeps the hint", () => {
         for(const other of [BAR, SYMBOL, { ...BADGE, showStateWord: true, highlights: [RULE] }]) {
            expect(hintWith({ ...other, driver: "=other" })).toBe("text");
         }
      });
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

   describe("useDirectionSymbol", () => {
      const UP = "\u25B2";
      const DOWN = "\u25BC";
      const rule1 = (): RichTitleRuleDraft => ({
         name: "Better", conditions: [], foreground: "tone:good", background: "tone:good",
         font: { family: "x" } as any
      });

      function textRun(value: string, id = "r1"): RichTitleRunDraft {
         const r = run("text");
         r.id = id;
         r.value = value;
         return r;
      }

      function fill(cell: RichTitleCellDraft, n: number) {
         for(let i = 0; i < n; i++) {
            cell.runs.push(textRun("x", "f" + i));
         }
      }

      it("onlyATriangleConverts", () => {
         const r = textRun(UP);
         r.font = { family: "Arial" } as any;
         r.foreground = "tone:good";
         r.highlights = [rule1()];
         r.driver = "=d";
         r.hideWhenEmpty = true;
         const cell = cellOf(r);
         expect(useDirectionSymbol(draftOf(cell), cell, r)).toBe(r);
         expect(cell.runs).toEqual([r]);
         expect(r.id).toBe("r1");
         expect(r.type).toBe("symbol");
         expect(r.shape).toBe("UP");
         expect(r.value).toBe("");
         expect(r.font).toEqual({ family: "Arial" } as any);
         expect(r.foreground).toBe("tone:good");
         expect(r.highlights.length).toBe(1);
         expect(r.highlights[0].background).toBe("tone:good");
         expect(r.driver).toBe("=d");
         expect(r.hideWhenEmpty).toBe(true);
      });

      it("aConvertedRunWithoutADriverDropsHideWhenEmpty", () => {
         const r = textRun(DOWN);
         r.hideWhenEmpty = true;
         const cell = cellOf(r);
         useDirectionSymbol(draftOf(cell), cell, r);
         expect(r.shape).toBe("DOWN");
         expect(r.hideWhenEmpty).toBe(false);
      });

      it("splitKeepsTheHeadAndCopiesTheTail", () => {
         const r = textRun("Revenue " + UP + " 12%");
         r.breakBefore = true;
         r.valueRun = true;
         r.format = { format: "Decimal", formatSpec: "#" } as any;
         r.font = { family: "Arial" } as any;
         r.highlights = [rule1()];
         const cell = cellOf(r);
         const symbol = useDirectionSymbol(draftOf(cell), cell, r);
         expect(cell.runs.length).toBe(3);
         expect(cell.runs[0]).toBe(r);
         expect(r.value).toBe("Revenue");
         expect(r.breakBefore).toBe(true);
         expect(symbol).toBe(cell.runs[1]);
         expect(symbol.type).toBe("symbol");
         expect(symbol.shape).toBe("UP");
         expect(symbol.id).not.toBe("r1");
         expect(symbol.breakBefore).toBe(false);
         expect(symbol.font).toEqual({ family: "Arial" } as any);
         expect(symbol.font).not.toBe(r.font);
         expect(symbol.highlights[0].background).toBeNull();
         expect(symbol.highlights[0].font).toBeNull();
         const tail = cell.runs[2];
         expect(tail.type).toBe("text");
         expect(tail.value).toBe("12%");
         expect(tail.id).not.toBe("r1");
         expect(tail.id).not.toBe(symbol.id);
         expect(tail.format).toEqual(r.format);
         expect(tail.valueRun).toBe(true);
         expect(tail.breakBefore).toBe(false);
      });

      it("onlyTheFirstPieceKeepsSpaceBefore", () => {
         const r = textRun("a" + UP + "b");
         r.spaceBefore = true;
         const cell = cellOf(r);
         useDirectionSymbol(draftOf(cell), cell, r);
         expect(cell.runs.map(x => !!x.spaceBefore)).toEqual([true, false, false]);
      });

      it("aTextRunStartingWithATriangle", () => {
         const r = textRun(UP + " 12%");
         r.breakBefore = true;
         const cell = cellOf(r);
         const symbol = useDirectionSymbol(draftOf(cell), cell, r);
         expect(cell.runs.length).toBe(2);
         expect(cell.runs[0]).toBe(symbol);
         expect(symbol.shape).toBe("UP");
         expect(symbol.breakBefore).toBe(true);
         expect(cell.runs[1]).toBe(r);
         expect(r.value).toBe("12%");
         expect(r.id).toBe("r1");
         expect(r.breakBefore).toBe(false);
         expect(r.type).toBe("text");
      });

      it("mixedDirectionsSplitInOrder", () => {
         const r = textRun("Rev" + UP + "12%" + DOWN + "3");
         const cell = cellOf(r);
         useDirectionSymbol(draftOf(cell), cell, r);
         expect(cell.runs.map(x => x.type === "symbol" ? x.shape : x.value))
            .toEqual(["Rev", "UP", "12%", "DOWN", "3"]);
         expect(new Set(cell.runs.map(x => x.id)).size).toBe(5);

         const r2 = textRun("Rev" + UP + "12%" + DOWN + "3");
         const full = cellOf(r2);
         fill(full, 9);
         expect(useDirectionSymbol(draftOf(full), full, r2)).toBeNull();
         expect(full.runs.length).toBe(10);
         expect(r2.value).toBe("Rev" + UP + "12%" + DOWN + "3");
      });

      it("aLeadingTriangleBecomesTheLeadingSymbol", () => {
         const r = run("badge");
         r.value = DOWN + " 3 pts";
         r.shape = null;
         const cell = cellOf(r);
         expect(useDirectionSymbol(draftOf(cell), cell, r)).toBe(r);
         expect(r.value).toBe("3 pts");
         expect(r.shape).toBe("DOWN");
         expect(r.type).toBe("badge");
      });

      it("emojiFixReplacesBothCodePoints", () => {
         const r = textRun("\u{1F53A}\uFE0F 5%");
         const cell = cellOf(r);
         useDirectionSymbol(draftOf(cell), cell, r);
         expect(cell.runs.length).toBe(2);
         expect(cell.runs[0].shape).toBe("UP");
         expect(cell.runs[1].value).toBe("5%");
         expect(cell.runs.some(x => x.value.includes("\uFE0F"))).toBe(false);
      });

      it("anExpressionGetsAnAutoSymbolBefore", () => {
         const r = textRun("='" + UP + "'");
         const cell = cellOf(r);
         const symbol = useDirectionSymbol(draftOf(cell), cell, r);
         expect(cell.runs[0]).toBe(symbol);
         expect(symbol.shape).toBe("AUTO");
         expect(cell.runs[1]).toBe(r);
         expect(r.value).toBe("='" + UP + "'");
      });

      it("doesNothingWithoutATriangle", () => {
         const r = textRun("plain");
         const cell = cellOf(r);
         expect(useDirectionSymbol(draftOf(cell), cell, r)).toBeNull();
         expect(cell.runs).toEqual([r]);
      });

      it("doesNothingForARunOutsideTheCell", () => {
         const r = textRun("a " + UP + " b");
         const other = textRun("z", "z1");
         const cell = cellOf(other);
         expect(useDirectionSymbol(draftOf(cell), cell, r)).toBeNull();
         expect(r.value).toBe("a " + UP + " b");
         expect(cell.runs).toEqual([other]);
      });
   });
});

describe("progress run rule helpers", () => {
   function progressRun(): RichTitleRunDraft {
      return {
         type: "progress", id: "p1", value: "=Text1.value", target: "100", nullText: null,
         format: null, font: null, foreground: null, breakBefore: false, barWidth: 0,
         barHeight: 8, track: null, driver: null, highlights: null, hideWhenEmpty: false
      };
   }

   it("theDriverFieldShowsOnlyWhenSetOrOpened", () => {
      const r = progressRun();
      expect(driverFieldShown(r, false)).toBe(false);
      expect(driverFieldShown(r, true)).toBe(true);
      r.driver = "=x";
      expect(driverFieldShown(r, false)).toBe(true);
      r.driver = "  ";
      expect(driverFieldShown(r, false)).toBe(false);
   });

   it("hideWhenMissingNeverReadsTheDriver", () => {
      const r = progressRun();
      r.hideWhenEmpty = true;
      expect(driverUsers(r)).toEqual([]);
      r.driver = "=x";
      expect(driverUsers(r)).toEqual([]);
   });

   it("rulesWithConditionsReadTheDriver", () => {
      const r = progressRun();
      r.hideWhenEmpty = true;
      r.highlights = seedPair("HIGHER_BETTER");
      expect(driverUsers(r)).toEqual(["_#(js:Highlight rules) (2)"]);
   });

   it("theHideLabelNamesTheValueOrTargetWhateverTheDriver", () => {
      const label = "_#(js:Hide when the value or target is missing)";
      const r = progressRun();
      expect(hideLabel(r)).toBe(label);
      r.driver = "=x";
      expect(hideLabel(r)).toBe(label);
   });

   it("aColouredRuleGetsNoColourAloneHint", () => {
      const r = progressRun();
      r.driver = "=x";
      r.highlights = [{ ...seedPair("HIGHER_BETTER")[0], background: null }];
      expect(colourAloneHint(cellOf(r), r)).toBeNull();
   });

   it("aNewRuleStartsEmptyOnABar", () => {
      const r = progressRun();
      const added = addRule(r, "Good");
      expect(r.highlights).toEqual([added]);
      expect(added).toEqual({
         name: "Good", conditions: [], foreground: null, background: null, font: null
      });
   });
});

describe("driver helpers", () => {
   const SERIES = "series:f=Region;v=East";

   function symbolRun(shape: string): RichTitleRunDraft {
      const r = run("symbol");
      r.shape = <any> shape;
      return r;
   }

   function badgeRun(shape: string | null): RichTitleRunDraft {
      const r = run("badge");
      r.shape = <any> shape;
      return r;
   }

   it("driverFieldShownHidesForInfoSymbols", () => {
      expect(driverFieldShown(symbolRun("INFO"), true)).toBe(false);
   });

   it("driverFieldShownAlwaysForSymbolsAndBadges", () => {
      expect(driverFieldShown(symbolRun("UP"), false)).toBe(true);
      expect(driverFieldShown(badgeRun(null), false)).toBe(true);
   });

   it("driverFieldShownForTextOnlyWhenSetOrOpened", () => {
      const r = run("text");
      expect(driverFieldShown(r, false)).toBe(false);
      expect(driverFieldShown(r, true)).toBe(true);
      r.driver = "=x";
      expect(driverFieldShown(r, false)).toBe(true);
   });

   it("driverFieldShownTreatsABlankDriverAsUnset", () => {
      const r = run("text");
      r.driver = "  ";
      expect(driverFieldShown(r, false)).toBe(false);
   });

   it("driverUsersListsAutoShape", () => {
      expect(driverUsers(symbolRun("AUTO"))).toEqual(["_#(js:Auto shape)"]);
   });

   it("driverUsersListsLeadingSymbolUntilItHasItsOwnDriver", () => {
      const r = badgeRun("AUTO");
      r.leadingDriver = null;
      expect(driverUsers(r)).toEqual(["_#(js:Leading symbol)"]);
      r.leadingDriver = "=q";
      expect(driverUsers(r)).toEqual([]);
   });

   it("driverUsersCountsOnlyRulesWithConditions", () => {
      const r = run("text");
      r.highlights = seedPair("HIGHER_BETTER");
      expect(driverUsers(r)).toEqual(["_#(js:Highlight rules) (2)"]);
      r.highlights = [...r.highlights, { ...r.highlights[0], name: "Empty", conditions: [] }];
      expect(driverUsers(r)).toEqual(["_#(js:Highlight rules) (2)"]);
   });

   it("driverUsersListsHideWhenMissingUnlessSeriesHandlesIt", () => {
      const r = run("text");
      r.hideWhenEmpty = true;
      expect(driverUsers(r)).toEqual(["_#(js:Hide when missing)"]);
      r.foreground = SERIES;
      expect(driverUsers(r)).toEqual([]);
      r.driver = "=x";
      expect(driverUsers(r)).toEqual(["_#(js:Hide when missing)"]);
   });

   it("driverUsersKeepsOrder", () => {
      const r = symbolRun("AUTO");
      r.highlights = seedPair("HIGHER_BETTER");
      r.hideWhenEmpty = true;
      expect(driverUsers(r)).toEqual(
         ["_#(js:Auto shape)", "_#(js:Highlight rules) (2)", "_#(js:Hide when missing)"]);
   });

   it("hideLabelFollowsTypeDriverAndSeries", () => {
      const value = "_#(js:Hide when the value is missing)";
      const driver = "_#(js:Hide when the Driver is missing)";
      const text = run("text");
      expect(hideLabel(text)).toBe(value);
      text.driver = "=x";
      expect(hideLabel(text)).toBe(driver);
      expect(hideLabel(badgeRun("UP"))).toBe(value);
      expect(hideLabel(symbolRun("UP"))).toBe(driver);

      const series = run("text");
      series.foreground = SERIES;
      expect(hideLabel(series)).toBe("_#(js:Hide when its series isn't in the chart)");

      const both = symbolRun("UP");
      both.foreground = SERIES;
      both.driver = "=x";
      expect(hideLabel(both)).toBe(
         "_#(js:Hide when its series isn't in the chart or the Driver is missing)");
   });
});

describe("names of inserted runs", () => {
   function named(value: string): RichTitleRunDraft {
      const r = run("text");
      r.value = value;
      r.name = "delta";
      return r;
   }

   it("splitting at a triangle keeps the name on the head and names the copies", () => {
      const r = named("Revenue \u25B2 12%");
      const cell = cellOf(r);
      useDirectionSymbol(draftOf(cell), cell, r);
      expect(r.value).toBe("Revenue");
      expect(cell.runs[0]).toBe(r);
      expect(cell.runs.map(x => x.name)).toEqual(["delta", "symbol1", "text1"]);
   });

   it("the split leaves the names in other cells alone", () => {
      const r = named("Revenue \u25B2 12%");
      const cell = cellOf(r);
      const other = cellOf({ ...run("text"), id: "r2", name: "text1" });
      other.col = 1;
      const draft = draftOf(cell);
      draft.cells.push(other);
      useDirectionSymbol(draft, cell, r);
      expect(cell.runs.map(x => x.name)).toEqual(["delta", "symbol1", "text2"]);
      expect(other.runs[0].name).toBe("text1");
   });

   it("a triangle turned into a symbol keeps its name", () => {
      const r = named("\u25B2");
      const cell = cellOf(r);
      useDirectionSymbol(draftOf(cell), cell, r);
      expect(r.type).toBe("symbol");
      expect(r.name).toBe("delta");
   });

   it("a direction symbol and a state badge get their own names", () => {
      const r = named("5");
      const cell = cellOf(r);
      const draft = draftOf(cell);
      expect(insertDirectionSymbol(draft, cell, r).name).toBe("symbol1");
      expect(insertStateBadge(draft, cell, r).name).toBe("badge1");
      expect(r.name).toBe("delta");
   });
});
