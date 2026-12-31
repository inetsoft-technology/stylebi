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
import { CHART_TITLE, RichTitleCapabilities } from "./rich-title-capabilities";
import { RichTitleCellDraft, RichTitleFinding, RichTitleRunDraft } from "./rich-title-draft";
import { RICH_TITLE_CAPS } from "./rich-title-draft-ops";

export const POINTER_UP: ReadonlySet<number> =
   new Set([0x25B2, 0x25B3, 0x25B4, 0x25B5, 0x23F6, 0x1F53A, 0x1F53C]);
export const POINTER_DOWN: ReadonlySet<number> =
   new Set([0x25BC, 0x25BD, 0x25BE, 0x25BF, 0x23F7, 0x1F53B, 0x1F53D]);

function isVariationSelector(cp: number): boolean {
   return cp >= 0xFE00 && cp <= 0xFE0F;
}

export type PointerAction = "convert" | "split" | "leading" | "auto" | null;

export interface PointerNote {
   kind: "pointer" | "expression";
   up: boolean;
   chars: string;
   action: PointerAction;
   capped: boolean;
   badgeNote: boolean;
}

export type TrapKind = "aggregate" | "sumif";

export type TrianglePiece = { text: string } | { up: boolean, chars: string };

const AGGREGATES = new Set([
   "average", "count", "countDistinct", "first", "last", "max", "median", "min", "mode",
   "nthLargest", "nthMostFrequent", "nthSmallest", "product", "pthPercentile", "sum"
]);

interface Token {
   type: "string" | "ident" | "punct";
   text: string;
}

export function isLiteralValue(value: string | null): boolean {
   return value != null && !value.startsWith("=") && !value.includes("$(");
}

function isTriangle(cp: number): boolean {
   return POINTER_UP.has(cp) || POINTER_DOWN.has(cp);
}

function isIdentChar(ch: string): boolean {
   return /[A-Za-z0-9_$]/.test(ch);
}

function tokenize(text: string): Token[] {
   const tokens: Token[] = [];
   let i = 0;

   while(i < text.length) {
      const ch = text[i];

      if(ch === "'" || ch === "\"") {
         let content = "";
         i++;

         while(i < text.length && text[i] !== ch) {
            if(text[i] === "\\" && i + 1 < text.length) {
               i++;
            }

            content += text[i++];
         }

         i++;
         tokens.push({ type: "string", text: content });
      }
      else if(ch === "/" && text[i + 1] === "/") {
         while(i < text.length && text[i] !== "\n") {
            i++;
         }
      }
      else if(ch === "/" && text[i + 1] === "*") {
         const end = text.indexOf("*/", i + 2);
         i = end < 0 ? text.length : end + 2;
      }
      else if(isIdentChar(ch)) {
         const start = i;

         while(i < text.length && isIdentChar(text[i])) {
            i++;
         }

         tokens.push({ type: "ident", text: text.substring(start, i) });
      }
      else {
         if(!/\s/.test(ch)) {
            tokens.push({ type: "punct", text: ch });
         }

         i++;
      }
   }

   return tokens;
}

export function quotedStrings(expression: string): string[] {
   return tokenize(expression || "").filter(t => t.type === "string").map(t => t.text);
}

// Distinct triangles in first-seen order; up is the first one's direction.
function distinctTriangles(text: string): { chars: string, up: boolean } | null {
   let chars = "";
   let up = false;

   for(const ch of text) {
      const cp = ch.codePointAt(0);

      if(isTriangle(cp) && !chars.includes(ch)) {
         up = chars === "" ? POINTER_UP.has(cp) : up;
         chars += ch;
      }
   }

   return chars === "" ? null : { chars, up };
}

export function splitAtTriangles(value: string): TrianglePiece[] {
   const pieces: TrianglePiece[] = [];
   const cps = Array.from(value || "");
   let text = "";

   const flush = (trimEnd: boolean) => {
      const t = trimEnd ? text.replace(/\s+$/, "") : text;
      text = "";

      if(t !== "") {
         pieces.push({ text: t });
      }
   };

   for(let i = 0; i < cps.length; i++) {
      const cp = cps[i].codePointAt(0);

      if(!isTriangle(cp)) {
         text += cps[i];
         continue;
      }

      flush(true);
      let chars = cps[i];

      if(i + 1 < cps.length && isVariationSelector(cps[i + 1].codePointAt(0))) {
         chars += cps[++i];
      }

      pieces.push({ up: POINTER_UP.has(cp), chars });

      while(i + 1 < cps.length && /\s/.test(cps[i + 1])) {
         i++;
      }
   }

   flush(false);
   return pieces;
}

export function pointerNote(cell: RichTitleCellDraft | null,
                            run: RichTitleRunDraft): PointerNote | null
{
   if(run.type !== "text" && run.type !== "badge") {
      return null;
   }

   const value = run.value || "";
   const runCount = cell ? cell.runs.length : 0;
   const found = value.startsWith("=") ? distinctTriangles(quotedStrings(value).join("")) :
      distinctTriangles(value);

   if(!found) {
      return null;
   }

   const note = (kind: PointerNote["kind"], action: PointerAction, capped: boolean,
                 badgeNote: boolean): PointerNote =>
      ({ kind, up: found.up, chars: found.chars, action, capped, badgeNote });

   if(value.startsWith("=")) {
      return note("expression", "auto", !!cell && runCount >= RICH_TITLE_CAPS.runsPerCell, false);
   }

   if(!isLiteralValue(value)) {
      return note("pointer", null, false, false);
   }

   if(run.type === "badge") {
      const first = Array.from(value.trimStart())[0];
      const leading = !!first && isTriangle(first.codePointAt(0)) && !run.shape;
      return note("pointer", leading ? "leading" : null, false, !leading);
   }

   const pieces = splitAtTriangles(value);
   const action = pieces.every(p => "up" in p) ? "convert" : "split";
   const capped = !!cell && runCount - 1 + pieces.length > RICH_TITLE_CAPS.runsPerCell;
   return note("pointer", action, capped, false);
}

export function trapNotes(expression: string | null): TrapKind[] {
   if(!expression || !expression.startsWith("=")) {
      return [];
   }

   const tokens = tokenize(expression);
   const kinds: TrapKind[] = [];

   for(let i = 0; i + 1 < tokens.length; i++) {
      const token = tokens[i];

      if(token.type !== "ident" || tokens[i + 1].text !== "(" ||
         i > 0 && tokens[i - 1].text === ".")
      {
         continue;
      }

      if(token.text === "sumif") {
         if(!kinds.includes("sumif")) {
            kinds.push("sumif");
         }
      }
      else if(AGGREGATES.has(token.text) && !kinds.includes("aggregate") &&
         hasStringAfterFirstArgument(tokens, i + 2))
      {
         kinds.push("aggregate");
      }
   }

   return kinds;
}

// Looks for a string argument after the first top-level comma of a call.
function hasStringAfterFirstArgument(tokens: Token[], start: number): boolean {
   let depth = 1;
   let commas = 0;

   for(let i = start; i < tokens.length && depth > 0; i++) {
      const token = tokens[i];

      if(token.type === "punct") {
         if("([{".includes(token.text)) {
            depth++;
         }
         else if(")]}".includes(token.text)) {
            depth--;
         }
         else if(token.text === "," && depth === 1) {
            commas++;
         }
      }
      else if(token.type === "string" && depth === 1 && commas > 0) {
         return true;
      }
   }

   return false;
}

export function hasClientNotes(run: RichTitleRunDraft): boolean {
   return pointerNote(null, run) != null ||
      [run.value, run.target, run.driver, run.leadingDriver, run.tooltip]
         .some(v => trapNotes(v).length > 0);
}

export function missingFontText(family: string, title: boolean, titleLead?: string): string {
   const lead = title ? titleLead ?? "_#(js:This server doesn't have the title font)" :
      "_#(js:This server doesn't have the font)";
   const fallback = "_#(js:Exports use a fallback font, so widths, ellipsis and height may differ from the screen.)";
   return join(lead, family) + ". " + fallback;
}

/** The findings with something to say; a kind this page doesn't know shows its message. */
export function shownFindings(findings: RichTitleFinding[] | null | undefined)
   : RichTitleFinding[]
{
   return (findings || []).filter(f => findingText(f) !== "");
}

/**
 * What a finding says. Where a failure stays in its own run, only a value has a missing text to
 * show, so a failing Driver, rule or tooltip says just that it failed.
 *
 * @param showsMissingText whether the failing field draws its missing text.
 */
export function findingText(finding: RichTitleFinding, caps: RichTitleCapabilities = CHART_TITLE,
                            showsMissingText: boolean = finding.field === "VALUE" &&
                               !finding.rule): string
{
   const family = finding.family || "";

   switch(finding.kind) {
   case "FONT":
      return missingFontText(family, false);
   case "GLYPH": {
      const chars = finding.chars || "";

      return Array.from(chars).length > 1 ?
         join(chars, "_#(js:draw as empty boxes in exports: the server's font)", family,
              "_#(js:can't draw them. The screen may still show them.)") :
         join(chars, "_#(js:draws as an empty box in exports: the server's font)", family,
              "_#(js:can't draw it. The screen may still show it.)");
   }
   case "SCRIPT":
      return join(finding.message ?
                     join("_#(js:This expression failed:)", finding.message) :
                     "_#(js:The expression failed.)",
                  caps.failureStopsHost || showsMissingText ? caps.texts.failure : "");
   default:
      return finding.message || "";
   }
}

export function pointerText(note: PointerNote): string {
   if(note.kind === "expression") {
      return "_#(js:This expression writes up/down triangles as text. An Auto symbol driven by the same value draws in every output and is read as up or down.)";
   }

   const direction = note.up ?
      "_#(js:The Up symbol draws everywhere, can take a tone, and is read as) \"_#(js:up)\"." :
      "_#(js:The Down symbol draws everywhere, can take a tone, and is read as) \"_#(js:down)\".";
   const asText = "_#(js:is a text character: some server fonts draw it as an empty box in exports, and screen readers read out its character name.)";

   return join(note.chars, asText, direction);
}

export function trapText(kind: TrapKind): string {
   return kind === "aggregate" ?
      join("_#(js:In dashboards, this form ignores the column and condition, so sum gives 0. Use)",
           "sum(Orders['Amount?Status == \"open\"'])",
           "_#(js:or a Text bound to one aggregate.)") :
      join("_#(js:sumif only matches numbers in its criteria range; text criteria never match. For a sum by a text field use)",
           "sum(Table['col?Field == \"value\"']).");
}

function join(...pieces: string[]): string {
   return pieces.filter(p => p !== "").join(" ");
}
