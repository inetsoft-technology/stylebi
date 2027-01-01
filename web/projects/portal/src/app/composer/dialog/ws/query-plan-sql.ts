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

/**
 * Lays out the SQL of a query plan step for reading. Only white space is changed, and only
 * outside of strings, quoted names and comments. The copy button copies the original text.
 */
export interface SqlSegment {
   text: string;
   keyword: boolean;
}

const KEYWORDS = new Set([
   "all", "and", "as", "asc", "between", "by", "case", "cross", "desc", "distinct", "else",
   "end", "except", "exists", "from", "full", "group", "having", "in", "inner", "intersect",
   "is", "join", "left", "like", "limit", "minus", "not", "null", "offset", "on", "or", "order",
   "outer", "right", "select", "then", "union", "when", "where", "with"
]);

const CLAUSES = new Set([
   "select", "from", "where", "group", "having", "order", "union", "intersect", "except",
   "minus", "limit", "offset"
]);

const JOIN_WORDS = new Set(["inner", "left", "right", "full", "cross", "outer", "join"]);

// strings, quoted names, comments, white space, words, any other character
const TOKEN = /'(?:[^']|'')*'?|"(?:[^"]|"")*"?|`[^`]*`?|\[[^\]]*\]?|--[^\n]*|\/\*[\s\S]*?(?:\*\/|$)|\s+|[^\s'"`\[\](),.;+*\/=<>!|-]+|./g;

export function formatSql(sql: string): SqlSegment[] {
   const tokens: string[] = (sql || "").match(TOKEN) || [];
   const segments: SqlSegment[] = [];
   // one entry for each open parenthesis, true if it holds a sub query
   const parens: boolean[] = [];
   const clauses: string[] = [];
   let space = false;
   let previous = "";
   let between = false;
   let lineComment = false;

   const nextSignificant = (from: number) => {
      for(let i = from + 1; i < tokens.length; i++) {
         if(tokens[i].trim()) {
            return tokens[i].toLowerCase();
         }
      }

      return "";
   };

   tokens.forEach((token, i) => {
      if(!token.trim()) {
         space = true;
         return;
      }

      const word = token.toLowerCase();
      const qualified = previous === "." || nextSignificant(i) === ".";
      const keyword = !qualified && KEYWORDS.has(word);
      const layout = parens.length === 0 || parens[parens.length - 1];
      const depth = parens.filter(p => p).length;
      const indent = "  ".repeat(depth);
      const clause = clauses[depth];
      let lineBreak: string = null;

      if(keyword && layout && segments.length > 0) {
         if(CLAUSES.has(word)) {
            lineBreak = indent;
         }
         else if(JOIN_WORDS.has(word) && !JOIN_WORDS.has(previous) &&
            nextSignificant(i) !== "(")
         {
            lineBreak = indent;
         }
         else if((word === "and" && !between || word === "or") &&
            (clause === "where" || clause === "having"))
         {
            lineBreak = indent + "  ";
         }
      }

      if(lineBreak == null && previous === "," && layout && clause === "select") {
         lineBreak = indent + "       ";
      }

      if(lineBreak == null && lineComment) {
         lineBreak = indent;
      }

      if(lineBreak != null) {
         segments.push({text: "\n" + lineBreak, keyword: false});
      }
      else if(space && segments.length > 0) {
         segments.push({text: " ", keyword: false});
      }

      segments.push({text: token, keyword});
      space = false;
      lineComment = token.startsWith("--");

      if(keyword && word === "between") {
         between = true;
      }
      else if(keyword && word === "and") {
         between = false;
      }

      if(keyword && CLAUSES.has(word) && layout) {
         clauses[depth] = word;
      }

      if(token === "(") {
         const subQuery = nextSignificant(i) === "select";
         parens.push(subQuery);

         if(subQuery) {
            clauses[depth + 1] = "";
         }
      }
      else if(token === ")") {
         parens.pop();
      }

      previous = word;
   });

   return segments;
}
