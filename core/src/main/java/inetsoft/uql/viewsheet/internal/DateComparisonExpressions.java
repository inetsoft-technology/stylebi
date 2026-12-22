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
package inetsoft.uql.viewsheet.internal;

import inetsoft.report.filter.Highlight;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.uql.*;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.internal.richtitle.*;

import java.util.*;
import java.util.function.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds, finds and rewrites the expressions of a chart's rich title that read the chart's
 * <tt>dateComparison</tt> script object. A value written by a script is a result, never an
 * expression, so every method that takes a title needs the stored one, not a runtime copy.
 */
public final class DateComparisonExpressions {
   /**
    * The name of the script object.
    */
   public static final String NAME = "dateComparison";

   private DateComparisonExpressions() {
   }

   /**
    * @return the run value that shows what the chart compares with.
    */
   public static String labelValue() {
      return "=this." + NAME + "." + LABEL + "()";
   }

   /**
    * @param measure the name of the measure, see SeriesNames.comparedName.
    *
    * @return the run value that shows the change of a measure.
    */
   public static String changeValue(String measure) {
      return "=this." + NAME + "." + CHANGE + "(" + quote(measure, '\'') + ")";
   }

   /**
    * @param measure the name of the measure, see SeriesNames.comparedName.
    *
    * @return the run value that shows the change of a measure as a fraction.
    */
   public static String percentChangeValue(String measure) {
      return "=this." + NAME + "." + PERCENT_CHANGE + "(" + quote(measure, '\'') + ")";
   }

   /**
    * @return true if any expression of the title reads a date comparison: a run's value, target,
    *         driver, leading driver or tooltip, a box's driver, a rule's threshold or the alt text.
    */
   public static boolean uses(RichTitle title) {
      return title != null && expressions(title).stream().anyMatch(e -> mentions(e.get()));
   }

   /**
    * @return true if any expression of the run reads a date comparison.
    */
   public static boolean uses(TitleRun run) {
      return run != null && expressions(run).stream().anyMatch(e -> mentions(e.get()));
   }

   /**
    * @return true if the design value is an expression that reads a date comparison.
    */
   public static boolean uses(DynamicValue value) {
      return value != null && isScript(value) && mentions(value.getDValue());
   }

   /**
    * @param chart the name of the title's chart.
    *
    * @return true if the design value is an expression that reads that chart's date comparison.
    */
   public static boolean uses(DynamicValue value, String chart) {
      return uses(value) && calls(value.getDValue()).stream().anyMatch(call -> call.isOn(chart));
   }

   /**
    * Renames a column in the measures the title's calls name. Only the calls on the title's own
    * chart are changed: another chart may have another source.
    * @param chart the name of the title's chart, or null for only bare calls and <tt>this</tt>.
    *
    * @return true if some expression changed.
    */
   public static boolean renameColumn(RichTitle title, String chart, String oname, String nname) {
      return title != null && oname != null && nname != null &&
         rewrite(title, text -> renameColumn(text, chart, oname, nname));
   }

   /**
    * Renames a column as {@link #renameColumn(RichTitle, String, String, String)} in one
    * expression, with or without its leading equals sign.
    */
   public static String renameColumn(String expression, String chart, String oname, String nname) {
      return renameArguments(expression, chart, measure -> columnRenamed(measure, oname, nname));
   }

   /**
    * Replaces the measures the title's calls on its own chart name.
    * @param chart the name of the title's chart, or null for only bare calls and <tt>this</tt>.
    * @param renames the old full names of measures to their new ones, applied once.
    *
    * @return true if some expression changed.
    */
   public static boolean renameMeasures(RichTitle title, String chart,
                                        Map<String, String> renames)
   {
      return title != null && !renames.isEmpty() &&
         rewrite(title, text -> renameMeasures(text, chart, renames));
   }

   /**
    * Replaces measures as {@link #renameMeasures(RichTitle, String, Map)} in one expression, with
    * or without its leading equals sign.
    */
   public static String renameMeasures(String expression, String chart,
                                       Map<String, String> renames)
   {
      return renameArguments(expression, chart, measure -> renames.getOrDefault(measure, measure));
   }

   /**
    * Runs a rename of an assembly over the title and keeps the text of its date comparison calls,
    * which that rename would change wherever the assembly's name is a part of it. The name of
    * another chart before a call, and an argument that is not a string, are renamed.
    */
   public static void keepCalls(RichTitle title, Runnable rename) {
      Map<Expression, Kept> kept = new LinkedHashMap<>();

      if(title != null) {
         for(Expression expression : expressions(title)) {
            Kept texts = mentions(expression.get()) ? Kept.of(expression.get()) : null;

            if(texts != null) {
               kept.put(expression, texts);
            }
         }
      }

      try {
         kept.forEach((expression, texts) -> expression.set(texts.masked));
         rename.run();
      }
      finally {
         kept.forEach((expression, texts) -> expression.set(texts.restore(expression.get())));
      }
   }

   /**
    * Keeps the calls as {@link #keepCalls(RichTitle, Runnable)} in one expression, with or
    * without its leading equals sign.
    */
   public static String keepCalls(String expression, UnaryOperator<String> rename) {
      Kept texts = mentions(expression) ? Kept.of(expression) : null;

      if(texts == null) {
         return rename.apply(expression);
      }

      String renamed = rename.apply(texts.masked);
      return renamed == null ? null : texts.restore(renamed);
   }

   private static boolean rewrite(RichTitle title, UnaryOperator<String> change) {
      boolean changed = false;

      for(Expression expression : expressions(title)) {
         String text = expression.get();
         String ntext = change.apply(text);

         if(!Objects.equals(text, ntext)) {
            expression.set(ntext);
            changed = true;
         }
      }

      return changed;
   }

   private static String renameArguments(String text, String chart, UnaryOperator<String> rename) {
      if(!mentions(text)) {
         return text;
      }

      StringBuilder result = new StringBuilder();
      int done = 0;

      for(Call call : calls(text)) {
         if(call.argument == null || !call.isOn(chart)) {
            continue;
         }

         String measure = call.argument.literal(text);
         String nmeasure = rename.apply(measure);

         if(!measure.equals(nmeasure)) {
            result.append(text, done, call.argument.start)
               .append(quote(nmeasure, text.charAt(call.argument.start)));
            done = call.argument.end;
         }
      }

      return done == 0 ? text : result.append(text, done, text.length()).toString();
   }

   private static String columnRenamed(String measure, String oname, String nname) {
      // an aggregate that is an input or an expression has brackets of its own
      int open = measure.startsWith("$(") ? measure.indexOf(")(") + 1 :
         measure.startsWith("=") ? measure.lastIndexOf('(') : 0;

      if(open == 0 && measure.startsWith("$(")) {
         return measure;
      }

      if(open > 0) {
         return measure.substring(0, open) +
            columnRenamed("f" + measure.substring(open), oname, nname).substring(1);
      }

      SeriesKey key = SeriesKey.measure(measure);
      return key == null ? measure : key.renameColumn(oname, nname).getAggregate();
   }

   private static boolean mentions(String text) {
      return text != null && MENTION.matcher(text).find();
   }

   private static boolean isScript(DynamicValue value) {
      return VSUtil.isScriptValue(value.getDValue());
   }

   private static List<Expression> expressions(RichTitle title) {
      List<Expression> list = new ArrayList<>();
      add(list, title.getDynamicValues());

      for(TitleRun run : title.getRuns()) {
         add(list, run.getHighlightGroup());
      }

      for(TitleCell cell : title.getCells()) {
         if(cell.getBox() != null) {
            add(list, cell.getBox().getHighlightGroup());
         }
      }

      return list;
   }

   private static List<Expression> expressions(TitleRun run) {
      List<Expression> list = new ArrayList<>();
      add(list, run.getDynamicValues());
      add(list, run.getHighlightGroup());
      return list;
   }

   private static void add(List<Expression> list, List<DynamicValue> values) {
      for(DynamicValue value : values) {
         if(value != null && isScript(value)) {
            list.add(new Expression(value::getDValue, value::setDValue));
         }
      }
   }

   // the thresholds of the rules that are expressions
   private static void add(List<Expression> list, HighlightGroup group) {
      if(group == null) {
         return;
      }

      for(String name : group.getNames()) {
         Highlight rule = group.getHighlight(name);
         ConditionList conditions = rule == null ? null : rule.getConditionGroup();

         for(int i = 0; conditions != null && i < conditions.getSize(); i++) {
            ConditionItem item = conditions.getConditionItem(i);

            if(item == null || !(item.getXCondition() instanceof Condition condition)) {
               continue;
            }

            for(Object value : condition.getValues()) {
               if(value instanceof ExpressionValue threshold) {
                  list.add(new Expression(threshold::getExpression, threshold::setExpression));
               }
            }
         }
      }
   }

   /**
    * @return the text as a script string.
    */
   private static String quote(String text, char quote) {
      StringBuilder result = new StringBuilder().append(quote);

      for(int i = 0; i < text.length(); i++) {
         char c = text.charAt(i);

         if(c == '\\' || c == quote || c == '$' && quote == '`') {
            result.append('\\').append(c);
         }
         else if(c == '\n') {
            result.append("\\n");
         }
         else if(c == '\r') {
            result.append("\\r");
         }
         else if(c == '\t') {
            result.append("\\t");
         }
         else if(Character.isISOControl(c) || c == '\u2028' || c == '\u2029') {
            result.append(String.format("\\u%04x", (int) c));
         }
         else {
            result.append(c);
         }
      }

      return result.append(quote).toString();
   }

   // what a script string means; a malformed escape loses only its backslash
   private static String unescape(String text) {
      return text.indexOf('\\') < 0 ? text : ESCAPE.matcher(text).replaceAll(match -> {
         String code = match.group(1) != null ? match.group(1) :
            match.group(2) != null ? match.group(2) : match.group(3);
         String escaped = match.group().substring(1);

         if(code != null) {
            int point = Integer.parseInt(code, 16);
            return Matcher.quoteReplacement(
               Character.isValidCodePoint(point) ? Character.toString(point) : escaped);
         }

         int simple = escaped.length() == 1 ? "ntrbfv0".indexOf(escaped) : -1;
         boolean joined = escaped.isEmpty() || "\r\n\u2028\u2029".contains(escaped);
         return Matcher.quoteReplacement(
            joined ? "" : simple < 0 ? escaped :
            String.valueOf("\n\t\r\b\f\u000b\0".charAt(simple)));
      });
   }

   /**
    * @return every use of the object in the script, in order.
    */
   private static List<Call> calls(String text) {
      List<Token> tokens = new Scanner(text).scan();
      List<Call> calls = new ArrayList<>();

      for(int i = 0; i < tokens.size(); i++) {
         Token token = tokens.get(i);
         boolean bracket = token.type == Type.STRING;

         if(bracket ? !isMember(tokens, i, text) || !NAME.equals(token.literal(text)) :
            token.type != Type.WORD || !NAME.equals(token.text(text)))
         {
            continue;
         }

         // the token before the dot or the bracket, or the one before a bare name
         int before = bracket ? i - 2 : i - 1;
         boolean owned = bracket;

         if(before >= 0 && isDot(tokens.get(before), text)) {
            before--;
            owned = true;
         }

         String owner = !owned ? "" : before < 0 || tokens.get(before).type != Type.WORD ||
            before > 0 && isDot(tokens.get(before - 1), text) ? null :
            tokens.get(before).text(text);
         int start = "this".equals(owner) ? tokens.get(before).start :
            bracket ? tokens.get(i - 1).start : token.start;
         int next = bracket ? i + 2 : i + 1;
         int end = tokens.get(next - 1).end;
         String member = null;

         if(next + 1 < tokens.size() && isDot(tokens.get(next), text) &&
            tokens.get(next + 1).type == Type.WORD)
         {
            member = tokens.get(next + 1).text(text);
            next += 2;
         }
         else if(isMember(tokens, next + 1, text)) {
            member = tokens.get(next + 1).literal(text);
            next += 3;
         }

         if(member != null && MEMBERS.contains(member)) {
            end = tokens.get(next - 1).end;
         }

         Token argument = null;

         if((CHANGE.equals(member) || PERCENT_CHANGE.equals(member)) &&
            next + 2 < tokens.size() && tokens.get(next).is("(", text) &&
            tokens.get(next + 1).type == Type.STRING &&
            (tokens.get(next + 2).is(")", text) || tokens.get(next + 2).is(",", text)))
         {
            argument = tokens.get(next + 1);
         }

         calls.add(new Call(start, end, owner, argument));
      }

      return calls;
   }

   // a string in brackets that follow a value
   private static boolean isMember(List<Token> tokens, int index, String text) {
      if(index < 2 || index + 1 >= tokens.size() || tokens.get(index).type != Type.STRING ||
         !tokens.get(index - 1).is("[", text) || !tokens.get(index + 1).is("]", text))
      {
         return false;
      }

      Token before = tokens.get(index - 2);
      return before.type == Type.WORD || before.is(")", text) || before.is("]", text) ||
         isDot(before, text);
   }

   private static boolean isDot(Token token, String text) {
      return token.is(".", text) || token.is("?.", text);
   }

   /**
    * One use of the object.
    * @param start the start of the text to keep: of <tt>this</tt>, else of the name.
    * @param end the end of the object's name, or of its function's.
    * @param owner the word the object belongs to, empty for a bare name, or null for anything
    *              else.
    * @param argument the string the function names the measure with, or null.
    */
   private record Call(int start, int end, String owner, Token argument) {
      boolean isOn(String chart) {
         return owner != null &&
            (owner.isEmpty() || "this".equals(owner) || owner.equals(chart));
      }
   }

   private enum Type { WORD, STRING, OTHER }

   private record Token(Type type, int start, int end) {
      String text(String script) {
         return script.substring(start, end);
      }

      String literal(String script) {
         return unescape(script.substring(start + 1, end - 1));
      }

      boolean is(String symbol, String script) {
         return type == Type.OTHER && end - start == symbol.length() &&
            script.startsWith(symbol, start);
      }
   }

   /**
    * Splits a script into words, whole strings and symbols. Comments and regular expressions are
    * skipped, the expressions in a template are read.
    */
   private static final class Scanner {
      Scanner(String script) {
         this.script = script;
      }

      List<Token> scan() {
         // the open braces of each template expression being read
         Deque<Integer> templates = new ArrayDeque<>();
         int n = script.length();
         int i = 0;

         while(i < n) {
            char c = script.charAt(i);
            int start = i;

            if(Character.isWhitespace(c)) {
               i++;
            }
            else if(script.startsWith("//", i)) {
               while(i < n && script.charAt(i) != '\n' && script.charAt(i) != '\r') {
                  i++;
               }
            }
            else if(script.startsWith("/*", i)) {
               int end = script.indexOf("*/", i + 2);
               i = end < 0 ? n : end + 2;
            }
            else if(c == '"' || c == '\'') {
               i = skip(i + 1, c);
               add(i <= n ? Type.STRING : Type.OTHER, start, Math.min(i, n));
            }
            else if(c == '`' || c == '}' && !templates.isEmpty() && templates.peek() == 0) {
               if(c == '}') {
                  templates.pop();
               }

               i = skip(i + 1, '`');

               if(i <= n && script.charAt(i - 1) == '{') {
                  templates.push(0);
                  add(Type.OTHER, start, i);
               }
               else {
                  add(c == '`' && i <= n ? Type.STRING : Type.OTHER, start, Math.min(i, n));
               }
            }
            else if(Character.isJavaIdentifierPart(c)) {
               while(i < n && Character.isJavaIdentifierPart(script.charAt(i))) {
                  i++;
               }

               add(Type.WORD, start, i);
            }
            else if(c == '/' && isRegexNext()) {
               i = skipRegex(i + 1);
               add(Type.OTHER, start, i);
            }
            else {
               i += script.startsWith("?.", i) ? 2 : 1;
               add(Type.OTHER, start, i);

               if(!templates.isEmpty() && (c == '{' || c == '}')) {
                  templates.push(templates.pop() + (c == '{' ? 1 : -1));
               }
            }
         }

         return tokens;
      }

      private void add(Type type, int start, int end) {
         tokens.add(new Token(type, start, end));
      }

      // the index after the closing quote or, in a template, after "${"; past the end if neither
      private int skip(int i, char quote) {
         int n = script.length();

         while(i < n) {
            char c = script.charAt(i);

            if(c == quote) {
               return i + 1;
            }

            if(quote == '`' && script.startsWith("${", i)) {
               return i + 2;
            }

            i += c == '\\' ? 2 : 1;
         }

         return n + 1;
      }

      private int skipRegex(int i) {
         boolean set = false;

         while(i < script.length()) {
            char c = script.charAt(i);

            if(c == '\n' || c == '/' && !set) {
               return i + 1;
            }

            set = c == '[' || c != ']' && set;
            i += c == '\\' ? 2 : 1;
         }

         return script.length();
      }

      // a slash divides after a value and starts a regular expression elsewhere
      private boolean isRegexNext() {
         if(tokens.isEmpty()) {
            return true;
         }

         Token last = tokens.get(tokens.size() - 1);
         return last.type == Type.WORD ? REGEX_WORDS.contains(last.text(script)) :
            last.type == Type.OTHER &&
            ")]}`".indexOf(script.charAt(last.end - 1)) < 0;
      }

      private final String script;
      private final List<Token> tokens = new ArrayList<>();
   }

   /**
    * A place in the title that holds an expression.
    */
   private record Expression(Supplier<String> getter, Consumer<String> setter) {
      String get() {
         return getter.get();
      }

      void set(String text) {
         setter.accept(text);
      }
   }

   /**
    * An expression with a mark in place of each text to keep.
    */
   private record Kept(String masked, char mark, List<String> texts) {
      // null when there is nothing to keep
      static Kept of(String text) {
         char mark = FIRST_MARK;

         while(text.indexOf(mark) >= 0) {
            mark++;
         }

         StringBuilder masked = new StringBuilder();
         List<String> texts = new ArrayList<>();
         int done = 0;

         for(Call call : calls(text)) {
            masked.append(text, done, call.start).append(mark);
            texts.add(text.substring(call.start, call.end));
            done = call.end;

            if(call.argument != null) {
               masked.append(text, done, call.argument.start).append(mark);
               texts.add(call.argument.text(text));
               done = call.argument.end;
            }
         }

         return texts.isEmpty() ? null :
            new Kept(masked.append(text, done, text.length()).toString(), mark, texts);
      }

      String restore(String renamed) {
         StringBuilder text = new StringBuilder();
         Iterator<String> next = texts.iterator();

         for(char c : renamed.toCharArray()) {
            if(c == mark && next.hasNext()) {
               text.append(next.next());
            }
            else {
               text.append(c);
            }
         }

         return text.toString();
      }
   }

   private static final String LABEL = "label";
   private static final String CHANGE = "change";
   private static final String PERCENT_CHANGE = "percentChange";
   private static final Set<String> MEMBERS = Set.of(LABEL, CHANGE, PERCENT_CHANGE);
   // a character Unicode keeps for internal use
   private static final char FIRST_MARK = '\uFDD0';
   private static final Set<String> REGEX_WORDS = Set.of(
      "return", "typeof", "case", "in", "of", "delete", "void", "throw", "new", "else", "do");
   private static final Pattern MENTION = Pattern.compile(
      "(?<!\\p{javaJavaIdentifierPart})" + NAME + "(?!\\p{javaJavaIdentifierPart})");
   private static final Pattern ESCAPE = Pattern.compile(
      "\\\\(?:x(\\p{XDigit}{2})|u(\\p{XDigit}{4})|u\\{(\\p{XDigit}{1,6})}|\\r\\n|.|$)",
      Pattern.DOTALL);
}
