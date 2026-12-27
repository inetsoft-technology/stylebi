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
package inetsoft.util.script;

import java.util.List;

/**
 * Tells code apart from string literals, template text, comments and regex literals in script
 * text, for the renames that must only touch code.
 */
public final class ScriptCodeScanner {
   private ScriptCodeScanner() {
   }

   /**
    * Classify each character of script text as code or not (string literal, template text, comment,
    * regex literal), and record the brace depth at each code character.
    *
    * @param text     the script text.
    * @param code     set to true at each code character; same length as {@code text}.
    * @param depth    the brace depth at each code character; same length as {@code text}.
    * @param literals if not null, receives the {@code [start, end)} range, quotes included, of each
    *                 terminated string literal and of each template literal without substitutions.
    */
   public static void scan(String text, boolean[] code, int[] depth, List<int[]> literals) {
      final int n = text.length();
      final java.util.ArrayDeque<Integer> templates = new java.util.ArrayDeque<>();
      int braces = 0;
      char prev = ';'; // last significant code character, to tell a regex literal from a division
      int i = 0;

      while(i < n) {
         final char c = text.charAt(i);
         final char next = i + 1 < n ? text.charAt(i + 1) : ' ';

         if(c == '/' && next == '/') {
            while(i < n && text.charAt(i) != '\n') {
               i++;
            }
         }
         else if(c == '/' && next == '*') {
            final int end = text.indexOf("*/", i + 2);
            i = end < 0 ? n : end + 2;
         }
         else if(c == '\'' || c == '"') {
            final int start = i;
            i++;

            while(i < n && text.charAt(i) != c && text.charAt(i) != '\n') {
               i += text.charAt(i) == '\\' ? 2 : 1;
            }

            if(literals != null && i < n && text.charAt(i) == c) {
               literals.add(new int[]{ start, i + 1 });
            }

            i++;
            prev = 'a';
         }
         else if(c == '`' || (c == '}' && !templates.isEmpty() && templates.peek() == braces - 1)) {
            if(c == '}') {
               templates.pop();
               braces--;
            }

            final int start = i;
            i++;
            prev = 'a';

            while(i < n) {
               final char t = text.charAt(i);

               if(t == '\\') {
                  i += 2;
               }
               else if(t == '`') {
                  i++;

                  if(literals != null && c == '`') {
                     literals.add(new int[]{ start, i });
                  }

                  break;
               }
               else if(t == '$' && i + 1 < n && text.charAt(i + 1) == '{') {
                  templates.push(braces);
                  braces++;
                  i += 2;
                  prev = '{';
                  break;
               }
               else {
                  i++;
               }
            }
         }
         else if(c == '/' && "(,=:[!&|?{};".indexOf(prev) >= 0) {
            boolean inClass = false;
            i++;

            while(i < n && (inClass || text.charAt(i) != '/') && text.charAt(i) != '\n') {
               final char r = text.charAt(i);

               if(r == '\\') {
                  i++;
               }
               else if(r == '[') {
                  inClass = true;
               }
               else if(r == ']') {
                  inClass = false;
               }

               i++;
            }

            i++;
            prev = 'a';
         }
         else {
            code[i] = true;

            if(c == '{') {
               braces++;
            }
            else if(c == '}') {
               braces--;
            }

            depth[i] = braces;

            if(!Character.isWhitespace(c)) {
               prev = c;
            }

            i++;
         }
      }
   }
}
