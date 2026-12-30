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
package inetsoft.uql.asset.sync;

import inetsoft.uql.viewsheet.internal.kpicard.KpiCardNames;
import inetsoft.util.script.ScriptCodeScanner;

import java.util.*;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renames columns in the {@code field['x']} reads of a KPI card's expression, which mean the
 * card's own row whatever else has the same name.
 */
final class CardFieldRenamer {
   private CardFieldRenamer() {
   }

   /**
    * Runs a rename over the rest of an expression and renames a column in its field reads.
    * @param oname the column, or null when no column of the card's row is renamed.
    * @param nname the new name of the column.
    * @param rename the rename of everything else.
    */
   static String rename(String script, String oname, String nname, UnaryOperator<String> rename) {
      if(script == null || !script.contains(KpiCardNames.FIELD)) {
         return rename.apply(script);
      }

      boolean[] code = new boolean[script.length()];
      ScriptCodeScanner.scan(script, code, new int[script.length()], null);
      char mark = FIRST_MARK;

      while(script.indexOf(mark) >= 0) {
         mark++;
      }

      Matcher matcher = FIELD.matcher(script);
      StringBuilder masked = new StringBuilder();
      Deque<String> reads = new ArrayDeque<>();
      int done = 0;

      while(matcher.find()) {
         if(code[matcher.start()]) {
            masked.append(script, done, matcher.start()).append(mark);
            reads.add(renameRead(matcher, oname, nname));
            done = matcher.end();
         }
      }

      if(reads.isEmpty()) {
         return rename.apply(script);
      }

      String renamed = rename.apply(masked.append(script.substring(done)).toString());

      if(renamed == null) {
         return null;
      }

      StringBuilder restored = new StringBuilder();

      for(char c : renamed.toCharArray()) {
         if(c == mark && !reads.isEmpty()) {
            restored.append(reads.remove());
         }
         else {
            restored.append(c);
         }
      }

      return restored.toString();
   }

   private static String renameRead(Matcher read, String oname, String nname) {
      String literal = read.group(3);
      String column = literal == null ? read.group(2) :
         ESCAPE.matcher(literal.substring(1, literal.length() - 1)).replaceAll("$1");

      if(oname == null || !oname.equals(column)) {
         return read.group();
      }

      if(literal == null && IDENTIFIER.matcher(nname).matches()) {
         return read.group().substring(0, read.start(2) - read.start()) + nname;
      }

      char quote = literal == null ? '\'' : literal.charAt(0);
      String key = quote + nname.replace("\\", "\\\\").replace(quote + "", "\\" + quote) + quote;
      return literal == null ? read.group(1) + "[" + key + "]" :
         read.group().substring(0, read.start(3) - read.start()) + key +
            read.group().substring(read.end(3) - read.start());
   }

   // a character Unicode keeps for internal use
   private static final char FIRST_MARK = '\uFDD0';
   private static final String NAME =
      "\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+";
   // field.name or field['name']
   private static final Pattern FIELD = Pattern.compile(
      "(?<![\\p{javaJavaIdentifierPart}.])((?:this\\s*\\.\\s*)?" + KpiCardNames.FIELD + ")\\s*(?:" +
      "(?:\\?\\.|\\.)\\s*(" + NAME + ")|(?:\\?\\.)?\\s*\\[\\s*" +
      "('(?:[^'\\\\\\r\\n]|\\\\.)*+'|\"(?:[^\"\\\\\\r\\n]|\\\\.)*+\")\\s*])");
   private static final Pattern IDENTIFIER = Pattern.compile(NAME);
   // names are written with these two escapes only
   private static final Pattern ESCAPE = Pattern.compile("\\\\(['\"\\\\])");
}
