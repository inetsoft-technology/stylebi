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
 * Guards #84907 (prep for the base-colour flip, #84895): the shell neutrals are read through
 * var(--inet-shell-*), not through compile-time Sass aliases, so a later redeclaration of the tokens
 * reaches the rule. A plain property that reads one of the aliases below fails this spec unless it is
 * on the named exceptions list. Token declarations (`--x: #{$alias}`), Sass assignments
 * (`$x: $alias`), var() fallbacks and comments are not reads.
 *
 * Exceptions, each with the reason it stays (the flip issue picks these up):
 *  - .bd-outer-indicator / .bd-inner-indicator: no dark override, so a token read would change dark.
 *  - .schema-column-incompatible: the light shell's --inet-shell-text-muted is #5F5E56, the alias is #6A685F.
 *  - the wizard object border: a light literal inside the dark shell, not proven to sit in a light island.
 */
import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, relative, sep } from "node:path";

const ALIAS = /\$(inet-gray[1-4]|inet-offwhite[1-4]|inet-gray-border|inet-default-icon-color|inet-text-dark|shell-(surface|border|text)-(?!hovers\b)[a-z-]+)\b/;

const EXCEPTIONS: string[] = [
   "_themeable.scss|border: 3px solid $inet-gray4;",
   "_themeable.scss|border: 3px solid $inet-offwhite1;",
   "_themeable.scss|background-color: $inet-offwhite4;",
   "_themeable.scss|color: $inet-gray3;",
   "_shell-dark.scss|background-color: $shell-surface-canvas;",
];

function scssFiles(dir: string, out: string[] = []): string[] {
   for(const name of readdirSync(dir)) {
      const full = join(dir, name);

      if(name === "node_modules") {
         continue;
      }

      if(statSync(full).isDirectory()) {
         scssFiles(full, out);
      }
      else if(name.endsWith(".scss")) {
         out.push(full);
      }
   }

   return out;
}

function reads(file: string): string[] {
   const found: string[] = [];

   for(const raw of readFileSync(file, "utf-8").split(/\r?\n/)) {
      const line = raw.trim();

      if(!ALIAS.test(line) || /^(\/\/|\/\*|\*)/.test(line) || /^\$[\w-]+\s*:/.test(line) ||
         /^--[\w-]+\s*:/.test(line))
      {
         continue;
      }

      // a read that sits only inside a var() fallback is not a plain read
      const stripped = line.replace(/var\([^)]*#\{[^}]*\}\)/g, "");

      if(ALIAS.test(stripped)) {
         found.push(line);
      }
   }

   return found;
}

describe("shell neutral reads", () => {
   const projects = join(__dirname, "..", "..", "..");
   const files = ["portal", "shared"].flatMap(p => scssFiles(join(projects, p)));

   it("scans the portal and shared stylesheets", () => {
      expect(files.length).toBeGreaterThan(50);
   });

   it("has no plain read of a neutral alias outside the exceptions", () => {
      const unexpected: string[] = [];

      for(const f of files) {
         const base = relative(projects, f).split(sep).pop();

         for(const line of reads(f)) {
            if(!EXCEPTIONS.includes(`${base}|${line}`)) {
               unexpected.push(`${relative(projects, f)}: ${line}`);
            }
         }
      }

      expect(unexpected).toEqual([]);
   });

   it("keeps every exception live, so a fixed one leaves the list", () => {
      const all = files.flatMap(f => reads(f).map(l => `${relative(projects, f).split(sep).pop()}|${l}`));
      expect(EXCEPTIONS.filter(e => !all.includes(e))).toEqual([]);
   });
});
