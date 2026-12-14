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
package inetsoft.web.composer.vs.richtitle;

import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Finds out whether a chart's script writes the chart's title.
 */
public final class RichTitleScriptScan {
   private RichTitleScriptScan() {
   }

   /**
    * @return true if the chart's script is enabled and sets the title.
    */
   public static boolean setsTitle(ChartVSAssemblyInfo info) {
      if(info == null || !info.isScriptEnabled()) {
         return false;
      }

      String script = info.getScript();
      return script != null && !script.isBlank() && setsTitle(script, info.getName());
   }

   /**
    * @return true if the script assigns to <tt>title</tt>, <tt>this.title</tt> or
    *         <tt>chartName.title</tt>.
    */
   public static boolean setsTitle(String script, String chartName) {
      if(script == null || script.isBlank()) {
         return false;
      }

      List<String> tokens = tokenize(script);

      for(int i = 0; i < tokens.size(); i++) {
         if(!"title".equals(tokens.get(i)) || !ASSIGNMENTS.contains(at(tokens, i + 1))) {
            continue;
         }

         String prev = at(tokens, i - 1);

         if(".".equals(prev)) {
            String owner = at(tokens, i - 2);

            if(("this".equals(owner) || chartName != null && chartName.equals(owner)) &&
               !".".equals(at(tokens, i - 3)))
            {
               return true;
            }
         }
         else if(!DECLARATIONS.contains(prev)) {
            return true;
         }
      }

      return false;
   }

   private static String at(List<String> tokens, int index) {
      return index >= 0 && index < tokens.size() ? tokens.get(index) : "";
   }

   // identifiers, operators and punctuation; strings become one placeholder token
   private static List<String> tokenize(String s) {
      List<String> tokens = new ArrayList<>();
      int n = s.length();
      int i = 0;

      while(i < n) {
         char c = s.charAt(i);

         if(Character.isWhitespace(c)) {
            i++;
         }
         else if(c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
            while(i < n && s.charAt(i) != '\n') {
               i++;
            }
         }
         else if(c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
            int end = s.indexOf("*/", i + 2);
            i = end < 0 ? n : end + 2;
         }
         else if(c == '"' || c == '\'' || c == '`') {
            i++;

            while(i < n && s.charAt(i) != c) {
               i += s.charAt(i) == '\\' ? 2 : 1;
            }

            i++;
            tokens.add("\"\"");
         }
         else if(Character.isJavaIdentifierStart(c) || Character.isDigit(c)) {
            int start = i;

            while(i < n && (Character.isJavaIdentifierPart(s.charAt(i)) || s.charAt(i) == '.' &&
               Character.isDigit(c)))
            {
               i++;
            }

            tokens.add(s.substring(start, i));
         }
         else {
            String op = String.valueOf(c);

            for(String candidate : OPERATORS) {
               if(s.startsWith(candidate, i)) {
                  op = candidate;
                  break;
               }
            }

            tokens.add(op);
            i += op.length();
         }
      }

      return tokens;
   }

   private static final String[] OPERATORS = {
      ">>>=", "===", "!==", "**=", "<<=", ">>=", "&&=", "||=", "??=", "==", "!=", "<=", ">=",
      "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "=>", "++", "--"
   };
   private static final Set<String> ASSIGNMENTS = Set.of(
      "=", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<=", ">>=", ">>>=", "**=", "&&=",
      "||=", "??=");
   private static final Set<String> DECLARATIONS = Set.of("var", "let", "const");
}
