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
      return KpiCardNames.renameAround(
         script, FIELD, read -> renameRead(read, oname, nname), rename);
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
