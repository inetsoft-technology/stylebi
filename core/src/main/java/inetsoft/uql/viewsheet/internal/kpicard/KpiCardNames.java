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
package inetsoft.uql.viewsheet.internal.kpicard;

import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.ComponentScriptRenamer;
import inetsoft.util.script.ScriptCodeScanner;

import java.util.*;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The names a KPI card fixes: the IDs of its pieces, and the objects its own expressions, rules
 * and script read the values from. They are saved in dashboards.
 */
public final class KpiCardNames {
   private KpiCardNames() {
   }

   /**
    * @return true if the name means an object of the card inside its own expressions.
    */
   public static boolean isOwnObject(String name) {
      return CARD.equals(name) || FIELD.equals(name);
   }

   /**
    * @return the expression of a card value, such as {@code =card.value}.
    */
   public static String cardValue(String name) {
      return "=" + CARD + "." + name;
   }

   /**
    * @return the expression of a column of the card's row, such as {@code =field['Total']}.
    */
   public static String fieldValue(String column) {
      return "=" + FIELD + "['" + column.replace("\\", "\\\\").replace("'", "\\'") + "']";
   }

   /**
    * Runs a rename over an expression and keeps its card values, which a rename of a column or an
    * assembly of the same name would change. A {@code field['x']} is not kept: it holds a column.
    * @param script the expression, with or without its leading equals sign.
    */
   public static String keepNames(String script, UnaryOperator<String> rename) {
      return renameAround(script, CARD_NAME, Matcher::group, rename);
   }

   /**
    * @return true if one of the names of a rename is that of an object of the card.
    */
   public static boolean isNamesake(String oname, String nname) {
      return isOwnObject(oname) || isOwnObject(nname);
   }

   /**
    * Renames an assembly or an input that has or gets the name of an object of the card, in an
    * expression or a script of the card. The bare old name is the card's own object and stays;
    * what names the other one, such as {@code viewsheet['field']} or {@code $(field)}, follows.
    * The bare new name would be the card's object, so {@code viewsheet['field']} is written.
    * @param script the script, without a leading equals sign.
    */
   public static String renameNamesake(String oname, String nname, String script, Viewsheet vs) {
      UnaryOperator<String> rename = text -> isOwnObject(nname) ?
         ComponentScriptRenamer.renameQualified(oname, nname, text, vs) :
         ComponentScriptRenamer.rename(oname, nname, text, vs);
      return isOwnObject(oname) ? renameAround(
         script, CARD.equals(oname) ? OWN_CARD : OWN_FIELD, Matcher::group, rename) :
         rename.apply(script);
   }

   /**
    * Runs a rename over a script and leaves out some of its code.
    * @param kept   what to leave out, where it isn't in a string or a comment.
    * @param put    what to write in the place of each match.
    * @param rename the rename of everything else.
    * @return the script, or null when the rename gives null.
    */
   public static String renameAround(String script, Pattern kept, Function<Matcher, String> put,
                                     UnaryOperator<String> rename)
   {
      Matcher matcher = script == null ? null : kept.matcher(script);

      if(matcher == null || !matcher.find()) {
         return rename.apply(script);
      }

      boolean[] code = new boolean[script.length()];
      ScriptCodeScanner.scan(script, code, new int[script.length()], null);
      char mark = FIRST_MARK;

      while(script.indexOf(mark) >= 0) {
         mark++;
      }

      StringBuilder masked = new StringBuilder();
      Deque<String> parts = new ArrayDeque<>();
      int done = 0;

      do {
         if(code[matcher.start()]) {
            masked.append(script, done, matcher.start()).append(mark);
            parts.add(put.apply(matcher));
            done = matcher.end();
         }
      }
      while(matcher.find());

      if(parts.isEmpty()) {
         return rename.apply(script);
      }

      String renamed = rename.apply(masked.append(script.substring(done)).toString());

      if(renamed == null) {
         return null;
      }

      StringBuilder restored = new StringBuilder();

      for(char c : renamed.toCharArray()) {
         if(c == mark && !parts.isEmpty()) {
            restored.append(parts.remove());
         }
         else {
            restored.append(c);
         }
      }

      return restored.toString();
   }

   // the IDs of the pieces
   public static final String LABEL_RUN = "label";
   public static final String ICON_RUN = "icon";
   public static final String VALUE_RUN = "value";
   public static final String UNIT_RUN = "unit";
   public static final String DIRECTION_RUN = "direction";
   public static final String CHANGE_RUN = "change";
   public static final String PERCENT_RUN = "percent";
   public static final String COMPARE_LABEL_RUN = "compareLabel";
   public static final String TREND_RUN = "trend";
   public static final String TARGET_RUN = "target";
   public static final String TARGET_LABEL_RUN = "targetLabel";
   /**
    * The ID of every piece, in the order the layouts build them.
    */
   public static final List<String> RUN_IDS = List.of(
      ICON_RUN, LABEL_RUN, VALUE_RUN, UNIT_RUN, DIRECTION_RUN, CHANGE_RUN, PERCENT_RUN,
      COMPARE_LABEL_RUN, TREND_RUN, TARGET_RUN, TARGET_LABEL_RUN);

   /**
    * The object that holds the card's values.
    */
   public static final String CARD = "card";
   /**
    * The object that holds the columns of the card's row.
    */
   public static final String FIELD = "field";

   // the members of the card object
   public static final String VALUE = "value";
   public static final String PREVIOUS = "previous";
   public static final String CHANGE = "change";
   public static final String PERCENT_CHANGE = "percentChange";
   public static final String TARGET = "target";
   public static final String TARGET_CHANGE = "targetChange";
   public static final String TARGET_PERCENT = "targetPercent";
   public static final String PERIOD = "period";
   public static final String COMPARE_LABEL = "compareLabel";
   public static final String TARGET_LABEL = "targetLabel";
   /**
    * Every member of the card object.
    */
   public static final List<String> VALUES = List.of(
      VALUE, PREVIOUS, CHANGE, PERCENT_CHANGE, TARGET, TARGET_CHANGE, TARGET_PERCENT, PERIOD,
      COMPARE_LABEL, TARGET_LABEL);

   // a character Unicode keeps for internal use
   private static final char FIRST_MARK = '\uFDD0';
   private static final Pattern CARD_NAME = Pattern.compile(
      "(?<![\\p{javaJavaIdentifierPart}.])(?:this\\s*\\.\\s*)?" + CARD + "\\s*(?:" +
      "(?:\\?\\.|\\.)\\s*\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*+|" +
      "(?:\\?\\.)?\\s*\\[\\s*(?:'[^'\\\\\\r\\n]*'|\"[^\"\\\\\\r\\n]*\")\\s*])");
   private static final Pattern OWN_CARD = ownObject(CARD);
   private static final Pattern OWN_FIELD = ownObject(FIELD);

   // the bare name, also after a spread, not a member of another object and not a variable
   private static Pattern ownObject(String name) {
      return Pattern.compile(
         "(?<![\\p{javaJavaIdentifierPart}])(?:(?<!\\.\\s{0,9})|(?<=\\.{3}\\s{0,9}))" +
         "(?<!\\$\\()(?:this\\s*\\.\\s*)?" +
         name + "(?!\\p{javaJavaIdentifierPart})");
   }
}
