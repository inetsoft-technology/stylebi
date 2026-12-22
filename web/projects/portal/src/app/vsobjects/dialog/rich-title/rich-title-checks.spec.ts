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
import {
   findingText, hasClientNotes, isLiteralValue, missingFontText, POINTER_DOWN, POINTER_UP, pointerNote, shownFindings,
   pointerText, quotedStrings, splitAtTriangles, trapNotes, trapText
} from "./rich-title-checks";
import { RichTitleCellDraft, RichTitleRunDraft } from "./rich-title-draft";

const UP = "▲";
const DOWN = "▼";
const RED_UP = "\u{1F53A}";

function run(type: "text" | "badge", value: string,
             extra: Partial<RichTitleRunDraft> = {}): RichTitleRunDraft
{
   return {
      type, id: "r1", value, nullText: null, format: null, font: null, foreground: null,
      breakBefore: false, ...extra
   };
}

function cell(runs: RichTitleRunDraft[]): RichTitleCellDraft {
   return { row: 0, col: 0, rowSpan: 1, colSpan: 1, hideWhenNarrow: false, box: null, runs };
}

function cellOf(count: number, target: RichTitleRunDraft): RichTitleCellDraft {
   const runs = [target];

   for(let i = 1; i < count; i++) {
      runs.push(run("text", "x"));
   }

   return cell(runs);
}

describe("rich title checks", () => {
   it("detectsEveryTriangle", () => {
      const ups = [0x25B2, 0x25B3, 0x25B4, 0x25B5, 0x23F6, 0x1F53A, 0x1F53C];
      const downs = [0x25BC, 0x25BD, 0x25BE, 0x25BF, 0x23F7, 0x1F53B, 0x1F53D];
      expect(Array.from(POINTER_UP)).toEqual(ups);
      expect(Array.from(POINTER_DOWN)).toEqual(downs);

      for(const cp of ups) {
         const note = pointerNote(null, run("text", "a" + String.fromCodePoint(cp)));
         expect(note.up).toBe(true);
         expect(note.chars).toBe(String.fromCodePoint(cp));
      }

      for(const cp of downs) {
         const note = pointerNote(null, run("text", "a" + String.fromCodePoint(cp)));
         expect(note.up).toBe(false);
         expect(note.chars).toBe(String.fromCodePoint(cp));
      }
   });

   it("emojiCountsOnce", () => {
      const note = pointerNote(null, run("text", RED_UP + "️ 5%"));
      expect(note.chars).toBe(RED_UP);
      expect(note.action).toBe("split");
   });

   it("charsKeepDistinctOrderAndFirstDirection", () => {
      const note = pointerNote(null, run("text", `a${DOWN}b${UP}c${DOWN}`));
      expect(note.chars).toBe(DOWN + UP);
      expect(note.up).toBe(false);
   });

   it("casesAndActions", () => {
      const act = (r: RichTitleRunDraft) => pointerNote(null, r);

      expect(act(run("text", UP)).action).toBe("convert");
      expect(act(run("text", `${UP} ${DOWN}`)).action).toBe("convert");
      expect(act(run("text", `Revenue ${UP} 12%`)).action).toBe("split");
      expect(act(run("text", `${UP} 12%`)).action).toBe("split");

      const leading = act(run("badge", `${UP} 12%`));
      expect(leading.action).toBe("leading");
      expect(leading.badgeNote).toBe(false);

      const shaped = act(run("badge", `${UP} 12%`, { shape: "UP" }));
      expect(shaped.action).toBeNull();
      expect(shaped.badgeNote).toBe(true);

      const trailing = act(run("badge", `12% ${UP}`));
      expect(trailing.action).toBeNull();
      expect(trailing.badgeNote).toBe(true);

      const expr = act(run("text", `='${UP}'`));
      expect(expr.kind).toBe("expression");
      expect(expr.action).toBe("auto");

      const embedded = act(run("text", `$(v) ${UP}`));
      expect(embedded.kind).toBe("pointer");
      expect(embedded.action).toBeNull();
      expect(embedded.badgeNote).toBe(false);

      expect(act(run("text", "Revenue"))).toBeNull();
      expect(act(run("text", `=a ${UP} b`))).toBeNull();
      expect(act({ ...run("text", UP), type: "symbol" })).toBeNull();
   });

   it("capped", () => {
      const split = (n: number) => {
         const r = run("text", `a${UP}b${DOWN}`);
         return pointerNote(cellOf(n, r), r);
      };

      expect(split(10).capped).toBe(true);
      expect(split(9).capped).toBe(false);

      const auto = (n: number) => {
         const r = run("text", `='${UP}'`);
         return pointerNote(cellOf(n, r), r);
      };

      expect(auto(12).capped).toBe(true);
      expect(auto(11).capped).toBe(false);

      const lead = run("badge", `${UP} 1`);
      expect(pointerNote(cellOf(12, lead), lead).capped).toBe(false);
   });

   it("splitsInOrder", () => {
      expect(splitAtTriangles(`Rev${UP}12%${DOWN}3`)).toEqual([
         { text: "Rev" }, { up: true, chars: UP }, { text: "12%" },
         { up: false, chars: DOWN }, { text: "3" }]);
      expect(splitAtTriangles(` ${UP}  ${DOWN} `)).toEqual([
         { up: true, chars: UP }, { up: false, chars: DOWN }]);
      expect(splitAtTriangles(`a ${RED_UP}️ b`)).toEqual([
         { text: "a" }, { up: true, chars: RED_UP + "️" }, { text: "b" }]);
   });

   it("literalValues", () => {
      expect(isLiteralValue("Revenue")).toBe(true);
      expect(isLiteralValue("")).toBe(true);
      expect(isLiteralValue(null)).toBe(false);
      expect(isLiteralValue("=a")).toBe(false);
      expect(isLiteralValue("x $(v)")).toBe(false);
   });

   it("quotedStringsSkipCommentsAndEscapes", () => {
      expect(quotedStrings("='a\\'b' + \"c\" // 'd'")).toEqual(["a'b", "c"]);
      expect(quotedStrings("='a' /* 'b' */ + 'c'")).toEqual(["a", "c"]);
   });

   it("traps", () => {
      expect(trapNotes("=sum(Orders, 'Amount', 'x > 1')")).toEqual(["aggregate"]);
      expect(trapNotes("=sum(Orders['Amount'])")).toEqual([]);
      expect(trapNotes("=Math.max(a, 'b')")).toEqual([]);
      expect(trapNotes("=CALC.sum(a, 'b')")).toEqual([]);
      expect(trapNotes("='sum(a, \"b\")'")).toEqual([]);
      expect(trapNotes("=sumif(a, 'x', b)")).toEqual(["sumif"]);
      expect(trapNotes("sum(a, 'b')")).toEqual([]);
      expect(trapNotes(null)).toEqual([]);
      expect(trapNotes("=sum(a, 'b') + sum(c, 'd') + sumif(a, 1, b)"))
         .toEqual(["aggregate", "sumif"]);
      expect(trapNotes("=sum(a, f(b, 'c'))")).toEqual([]);
   });

   it("clientNotes", () => {
      expect(hasClientNotes(run("text", "Revenue"))).toBe(false);
      expect(hasClientNotes(run("text", `a ${UP}`))).toBe(true);
      expect(hasClientNotes(run("text", "Revenue", { tooltip: "=sumif(a, 'x', b)" })))
         .toBe(true);
      expect(hasClientNotes(run("text", "Revenue", { driver: "=sum(T, 'c', 'd')" })))
         .toBe(true);
      expect(hasClientNotes(run("text", "Revenue", { leadingDriver: "=Text1.value" })))
         .toBe(false);
   });

   describe("progress run", () => {
      function bar(value: string, target: string | null): RichTitleRunDraft {
         return {
            type: "progress", id: "p1", value, target, nullText: null, format: null, font: null,
            foreground: null, breakBefore: false, barWidth: 0, barHeight: 8, track: null
         };
      }

      it("aTrapInTheTargetMarksTheRunLikeOneInTheValue", () => {
         expect(hasClientNotes(bar("=Text1.value", "=sum(T, 'c', 'd')"))).toBe(true);
         expect(hasClientNotes(bar("=Text1.value", "=sumif(a, 'x', b)"))).toBe(true);
         expect(hasClientNotes(bar("=sum(T, 'c', 'd')", "100"))).toBe(true);
         expect(hasClientNotes(bar("=Text1.value", "=Text2.value"))).toBe(false);
         expect(hasClientNotes(bar("=Text1.value", null))).toBe(false);
      });
   });

   it("variationSelectorsStayWithTheTriangle", () => {
      expect(splitAtTriangles(`${UP}\uFE0E 5%`)).toEqual([
         { up: true, chars: UP + "\uFE0E" }, { text: "5%" }]);
      expect(pointerNote(null, run("text", `${UP}\uFE0E`)).action).toBe("convert");
      expect(pointerNote(null, run("text", `${UP}\uFE0E`)).chars).toBe(UP);
   });

   it("findingTexts", () => {
      const fallback = "_#(js:Exports use a fallback font, so widths, ellipsis and height may differ from the screen.)";
      const check = "\u2713";

      expect(missingFontText("Foo", false)).toBe(
         "_#(js:This server doesn't have the font) Foo. " + fallback);
      expect(missingFontText("Foo", true)).toBe(
         "_#(js:This server doesn't have the title font) Foo. " + fallback);
      expect(findingText({ kind: "FONT", field: "FONT", family: "Foo" })).toBe(
         missingFontText("Foo", false));
      expect(findingText({ kind: "GLYPH", field: "VALUE", chars: check, family: "Bar" }))
         .toBe(check + " _#(js:draws as an empty box in exports: the server's font) Bar _#(js:can't draw it. The screen may still show it.)");
      expect(findingText({ kind: "GLYPH", field: "VALUE", chars: check + RED_UP,
                           family: "Bar" }))
         .toBe(check + RED_UP + " _#(js:draw as empty boxes in exports: the server's font) Bar _#(js:can't draw them. The screen may still show them.)");
      expect(findingText({ kind: "SCRIPT", field: "VALUE", message: "boom" }))
         .toBe("_#(js:This expression failed:) boom"
         + " _#(js:Until it's fixed, the chart shows \"Failed to generate graph\" in the viewer and the composer. Exports skip it.)");
      expect(findingText({ kind: "SCRIPT", field: "VALUE" }))
         .toBe("_#(js:The expression failed.)"
         + " _#(js:Until it's fixed, the chart shows \"Failed to generate graph\" in the viewer and the composer. Exports skip it.)");
   });

   it("a finding of an unknown kind shows its message, or nothing", () => {
      const said: any = { kind: "COMPARISON", field: "VALUE", message: "Date comparison is off." };
      const silent: any = { kind: "LATER", field: "VALUE" };
      const font: any = { kind: "FONT", field: "FONT", family: "Foo" };
      expect(findingText(said)).toBe("Date comparison is off.");
      expect(findingText(silent)).toBe("");
      expect(shownFindings([said, silent, font])).toEqual([said, font]);
      expect(shownFindings(null)).toEqual([]);
   });

   it("noteTexts", () => {
      const up = pointerNote(null, run("text", `a ${UP}`));
      expect(pointerText(up)).toBe(UP + " _#(js:is a text character: some server fonts draw it as an empty box in exports, and screen readers read out its character name.) _#(js:The Up symbol draws everywhere, can take a tone, and is read as) \"_#(js:up)\".");
      expect(pointerText(pointerNote(null, run("text", `a ${DOWN}`)))).toContain(
         "_#(js:The Down symbol draws everywhere, can take a tone, and is read as) \"_#(js:down)\".");
      expect(pointerText(pointerNote(null, run("text", `='${UP}'`)))).toBe(
         "_#(js:This expression writes up/down triangles as text. An Auto symbol driven by the same value draws in every output and is read as up or down.)");
      expect(trapText("aggregate")).toBe(
         "_#(js:In dashboards, this form ignores the column and condition, so sum gives 0. Use) sum(Orders['Amount?Status == \"open\"']) _#(js:or a Text bound to one aggregate.)");
      expect(trapText("sumif")).toBe(
         "_#(js:sumif only matches numbers in its criteria range; text criteria never match. For a sum by a text field use) sum(Table['col?Field == \"value\"']).");
   });
});
