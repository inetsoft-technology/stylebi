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
 * The reason sentences are localization tags. The server (LocalizationService.localize) ends a
 * tag at the first unescaped ")", so a bracket inside the key must be written \) (Bug #84567).
 * The component specs compare unlocalized markup and cannot see this, so this spec runs every
 * tag literal of date-comparison-utill.ts through a port of that parser and checks the key it
 * yields against srinter.properties and the wording of the issue.
 */
import { readFileSync } from "fs";
import { join } from "path";

// mirrors LocalizationService.localize(): "\" is dropped and marks the next ")" as literal
function tagKeys(source: string): string[] {
   const keys: string[] = [];
   let i = 0;

   while((i = source.indexOf("_#(", i)) >= 0) {
      i += 3;
      let buffer = "";
      let escaped = false;

      for(; i < source.length; i++) {
         const c = source.charAt(i);

         if(c === "\\") {
            escaped = true;
         }
         else if(c === ")" && !escaped) {
            break;
         }
         else {
            escaped = false;
            buffer += c;
         }
      }

      keys.push(buffer.replace(/^js:/, ""));
   }

   return keys;
}

describe("date comparison reason sentences as localization tags", () => {
   // source text: "\\)" in the TypeScript literal is the two characters \) in the tag
   const source = readFileSync(join(__dirname, "date-comparison-utill.ts"), "utf-8");
   const properties = readFileSync(
      join(__dirname, "../../../../../../../../core/src/main/resources/inetsoft/util/srinter.properties"),
      "utf-8").replace(/\r\n/g, "\n");
   const defined = new Set(properties.split("\n").map(line => {
      const m = /^((?:\\.|[^=\\])*)=/.exec(line);
      return m ? m[1].replace(/\\(.)/g, "$1") : "";
   }));

   it("yields the three bracketed sentences exactly as the issue words them", () => {
      const keys = tagKeys(source);
      expect(keys).toContain("Enter a valid range end date (yyyy-mm-dd).");
      expect(keys).toContain("Enter a valid interval end date (yyyy-mm-dd).");
      expect(keys).toContain("Enter valid start and end dates (yyyy-mm-dd).");
   });

   it("writes the closing bracket of those sentences escaped in the tag", () => {
      expect(source).toContain("_#(js:Enter a valid range end date (yyyy-mm-dd\\\\).)");
      expect(source).toContain("_#(js:Enter a valid interval end date (yyyy-mm-dd\\\\).)");
      expect(source).toContain("_#(js:Enter valid start and end dates (yyyy-mm-dd\\\\).)");
   });

   it("finds every tag key in srinter.properties", () => {
      const missing = tagKeys(source).filter(k => !defined.has(k));
      expect(missing).toEqual([]);
   });

   it("the parser port sees an unescaped bracket as the end of the tag", () => {
      expect(tagKeys("_#(js:Enter a valid range end date (yyyy-mm-dd).)"))
         .toEqual(["Enter a valid range end date (yyyy-mm-dd"]);
   });
});
