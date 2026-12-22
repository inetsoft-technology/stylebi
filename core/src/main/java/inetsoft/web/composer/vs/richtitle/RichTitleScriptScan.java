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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds out whether a chart's script writes the chart's title, and which title runs it names.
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
            if(isOwned(tokens, i, chartName)) {
               return true;
            }
         }
         else if(!DECLARATIONS.contains(prev)) {
            return true;
         }
      }

      return false;
   }

   /**
    * @return the run names the chart's script passes to <tt>titleRun</tt>, each once and in
    *         order; none when the script is disabled or blank.
    */
   public static List<String> runNames(ChartVSAssemblyInfo info) {
      return info == null || !info.isScriptEnabled() ? new ArrayList<>() :
         runNames(info.getScript(), info.getName());
   }

   /**
    * @return the literal names given to <tt>titleRun</tt>, <tt>this.titleRun</tt> or
    *         <tt>chartName.titleRun</tt>, each once and in order.
    */
   static List<String> runNames(String script, String chartName) {
      Set<String> names = new LinkedHashSet<>();

      if(script != null && !script.isBlank()) {
         List<String> tokens = tokenize(script);

         for(int i = 0; i < tokens.size(); i++) {
            String name = at(tokens, i + 2);

            if("titleRun".equals(tokens.get(i)) && "(".equals(at(tokens, i + 1)) &&
               name.startsWith("\"") && ")".equals(at(tokens, i + 3)) &&
               (!".".equals(at(tokens, i - 1)) || isOwned(tokens, i, chartName)))
            {
               names.add(name.substring(1));
            }
         }
      }

      return new ArrayList<>(names);
   }

   /**
    * @return true if the member at the index is the chart's own: <tt>this.member</tt> or
    *         <tt>chartName.member</tt>.
    */
   private static boolean isOwned(List<String> tokens, int index, String chartName) {
      String owner = at(tokens, index - 2);
      return ("this".equals(owner) || chartName != null && chartName.equals(owner)) &&
         !".".equals(at(tokens, index - 3));
   }

   private static String at(List<String> tokens, int index) {
      return index >= 0 && index < tokens.size() ? tokens.get(index) : "";
   }

   // identifiers, operators and punctuation; a string is a quote followed by its content, and a
   // template with an expression in it is a lone backquote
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
            int start = ++i;
            boolean expression = false;

            while(i < n && s.charAt(i) != c) {
               expression = expression || c == '`' && s.startsWith("${", i);
               i += s.charAt(i) == '\\' ? 2 : 1;
            }

            String text = s.substring(start, Math.min(i, n));
            i++;
            tokens.add(expression ? "`" : '"' + unescape(text));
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

   // what a string literal means; a malformed escape loses only its backslash
   private static String unescape(String text) {
      if(text.indexOf('\\') < 0) {
         return text;
      }

      return ESCAPE.matcher(text).replaceAll(match -> {
         String code = match.group(1) != null ? match.group(1) :
            match.group(2) != null ? match.group(2) : match.group(3);
         String value;

         if(code != null) {
            int point = Integer.parseInt(code, 16);
            value = Character.isValidCodePoint(point) ? Character.toString(point) :
               match.group().substring(1);
         }
         else {
            String escaped = match.group().substring(1);
            int simple = escaped.length() == 1 ? "ntrbfv0".indexOf(escaped) : -1;
            value = "\n".equals(escaped) || "\r\n".equals(escaped) || escaped.isEmpty() ? "" :
               simple < 0 ? escaped : String.valueOf("\n\t\r\b\f\u000b\0".charAt(simple));
         }

         return Matcher.quoteReplacement(value);
      });
   }

   private static final Pattern ESCAPE = Pattern.compile(
      "\\\\(?:x(\\p{XDigit}{2})|u(\\p{XDigit}{4})|u\\{(\\p{XDigit}{1,6})}|\\r\\n|.|$)",
      Pattern.DOTALL);
   private static final String[] OPERATORS = {
      ">>>=", "===", "!==", "**=", "<<=", ">>=", "&&=", "||=", "??=", "==", "!=", "<=", ">=",
      "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "=>", "++", "--"
   };
   private static final Set<String> ASSIGNMENTS = Set.of(
      "=", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<=", ">>=", ">>>=", "**=", "&&=",
      "||=", "??=");
   private static final Set<String> DECLARATIONS = Set.of("var", "let", "const");
}
