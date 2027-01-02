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

import inetsoft.report.LayoutTool;
import inetsoft.util.Tool;
import inetsoft.util.script.ScriptCodeScanner;

import java.util.*;
import java.util.function.UnaryOperator;

/**
 * Renames columns and cells in the formula of a freehand table cell.
 * <p>
 * A column is renamed where the formula reads it from the data of the table: in the key of
 * <code>data['key']</code> (either quote) and in <code>data.name</code>. The key has the syntax
 * of {@link inetsoft.report.script.formula.NamedCellRange},
 * <code>column[@group:value(;group:value)*][?condition]</code>. The column, each group name and
 * the columns that the condition reads are renamed, and so are the columns read by a column or a
 * group name that is an <code>=expression</code>. Group values, other string literals, members
 * after a dot and other arrays are kept, and so are <code>data.length</code> and
 * <code>data.size</code>, the row and column count of the table. A formula that declares
 * <code>data</code> or has a parameter of that name is kept whole. A cell is renamed where the
 * formula refers to it as <code>$name</code>.
 * <p>
 * The key is a script literal whose text is parsed again as a range, and a condition is a script
 * again, so a name is read and written through each of these layers. Only the renamed parts of
 * the formula are replaced; every other character is kept.
 */
final class CellFormulaRenamer {
   private CellFormulaRenamer(UnaryOperator<String> columns, Map<String, String> cells) {
      this.columns = columns;
      this.cells = cells;
   }

   /**
    * Rename the columns that a formula reads from the data of its table.
    *
    * @param columns gets the new name of a column, or the same name if it is not renamed.
    */
   static String renameColumns(String formula, UnaryOperator<String> columns) {
      if(formula == null || !formula.contains(DATA)) {
         return formula;
      }

      return new CellFormulaRenamer(columns, Map.of()).renameFormula(formula);
   }

   /**
    * Rename the cells that a formula refers to as $name.
    *
    * @param cells the new names of the cells by their old names.
    */
   static String renameCells(String formula, Map<String, String> cells) {
      if(formula == null || cells.isEmpty() || formula.indexOf('$') < 0) {
         return formula;
      }

      return new CellFormulaRenamer(UnaryOperator.identity(), cells).renameFormula(formula);
   }

   private String renameFormula(String formula) {
      List<Token> tokens = tokenize(formula);
      List<Edit> edits = new ArrayList<>();
      // a formula that declares or assigns data has a data of its own
      boolean table = !isDeclared(tokens, DATA);

      for(int i = 0; i < tokens.size(); i++) {
         Token token = tokens.get(i);

         if(token.type != Type.NAME || isMember(tokens, i)) {
            continue;
         }

         if(table && DATA.equals(token.text)) {
            // data?.['key'] and data?.name read the same as data['key'] and data.name
            int next = isPunctuation(tokens, i + 1, "?.") ? i + 2 : i + 1;

            if(isLiteralIndex(tokens, next)) {
               Token key = tokens.get(next + 1);
               Decoded text = decodeScript(formula, key.start + 1, key.end - 1);

               List<Edit> keyEdits = TABLE_MEMBERS.contains(text.text) ?
                  List.of() : renameKey(text.text);

               // a key renamed to length or size would read the row or column count
               if(!TABLE_MEMBERS.contains(apply(text.text, new ArrayList<>(keyEdits)))) {
                  map(keyEdits, text, Tool::escapeJavascript, edits);
               }
            }
            else if(isPunctuation(tokens, i + 1, ".") || isPunctuation(tokens, i + 1, "?.")) {
               if(isType(tokens, i + 2, Type.NAME) && !isPunctuation(tokens, i + 3, "(") &&
                  !TABLE_MEMBERS.contains(tokens.get(i + 2).text))
               {
                  renameMember(tokens.get(i + 1), tokens.get(i + 2), edits);
               }
            }
         }
         else {
            renameCell(token, edits);
         }
      }

      return apply(formula, edits);
   }

   /**
    * Rename data.name. A new name that is not an identifier is written as data['name'].
    */
   private void renameMember(Token dot, Token name, List<Edit> edits) {
      String nname = columns.apply(name.text);

      // data.length and data.size are the row and column count, not a column
      if(!nname.equals(name.text) && !TABLE_MEMBERS.contains(nname)) {
         // data?.name is written as data?.['name']
         String optional = "?.".equals(dot.text) ? "?." : "";
         edits.add(isIdentifier(nname) ? new Edit(name.start, name.end, nname) :
                      new Edit(dot.start, name.end, optional + "['" +
                         Tool.escapeJavascript(LayoutTool.escapeColNameInRange(nname)) + "']"));
      }
   }

   private void renameCell(Token token, List<Edit> edits) {
      String cell = token.text.startsWith("$") ? cells.get(token.text.substring(1)) : null;

      if(cell != null) {
         edits.add(new Edit(token.start, token.end, "$" + cell));
      }
   }

   /**
    * Rename the columns and cells in the text of a range, as NamedCellRange splits it: at the
    * first @, at the first ? after it, and at each ; and the first : of a group, none of them
    * escaped.
    */
   private List<Edit> renameKey(String key) {
      List<Edit> edits = new ArrayList<>();
      int length = key.length();
      int at = indexOf(key, '@', 0, length);
      int question = indexOf(key, '?', Math.max(0, at), length);
      renameColumn(key, 0, at >= 0 ? at : question >= 0 ? question : length, edits);

      if(at >= 0) {
         int end = question >= 0 ? question : length;

         for(int start = at + 1; start <= end; ) {
            int semicolon = indexOf(key, ';', start, end);
            int groupEnd = semicolon < 0 ? end : semicolon;
            renameGroup(key, start, groupEnd, edits);
            start = groupEnd + 1;
         }
      }

      if(question >= 0) {
         renameExpression(key, question + 1, length, false, edits);
      }

      return edits;
   }

   /**
    * Rename the column of a range: a name, {name} for a summary, or =expression.
    */
   private void renameColumn(String key, int start, int end, List<Edit> edits) {
      int[] range = trim(key, start, end);
      start = range[0];
      end = range[1];

      if(start >= end) {
         return;
      }

      if(end - start >= 2 && key.charAt(start) == '{' && key.charAt(end - 1) == '}') {
         renameName(key, start + 1, end - 1, false, edits);
      }
      else if(key.charAt(start) == '=') {
         renameExpression(key, start + 1, end, true, edits);
      }
      else {
         renameName(key, start, end, key.substring(start, end).contains(COLON), edits);
      }
   }

   /**
    * Rename a group:value of a range. The group is a name or =expression, the value is data
    * unless it is a $cell.
    */
   private void renameGroup(String key, int start, int end, List<Edit> edits) {
      int colon = indexOf(key, ':', start, end);

      if(colon < 0) {
         return;
      }

      int[] name = trim(key, start, colon);

      if(name[0] < name[1] && key.charAt(name[0]) == '=') {
         renameExpression(key, name[0] + 1, name[1], true, edits);
      }
      else if(name[0] < name[1]) {
         renameName(key, name[0], name[1], true, edits);
      }

      int[] value = trim(key, colon + 1, end);

      if(value[0] < value[1] && key.charAt(value[0]) == '$') {
         String cell = cells.get(key.substring(value[0] + 1, value[1]));

         if(cell != null) {
            edits.add(new Edit(value[0] + 1, value[1], cell));
         }
      }
   }

   /**
    * Rename a column name of a range.
    *
    * @param colon <tt>true</tt> to write a colon as the ^_^ marker, as a group name has it.
    */
   private void renameName(String key, int start, int end, boolean colon, List<Edit> edits) {
      String name = decodeRange(key, start, end, true).text;
      String nname = columns.apply(name);

      if(!nname.equals(name)) {
         edits.add(new Edit(start, end, escapeRange(nname, colon)));
      }
   }

   /**
    * Rename the columns and cells in a condition or =expression of a range.
    *
    * @param colon <tt>true</tt> if the ^_^ marker stands for a colon in this part of the range.
    */
   private void renameExpression(String key, int start, int end, boolean colon,
                                 List<Edit> edits)
   {
      Decoded text = decodeRange(key, start, end, colon);
      map(renameExpression(text.text), text, value -> escapeRange(value, colon), edits);
   }

   /**
    * Rename the columns and cells in a script that is run on a row of the table: a plain name,
    * rowValue['name'] and field['name'].
    */
   private List<Edit> renameExpression(String script) {
      List<Token> tokens = tokenize(script);
      List<Edit> edits = new ArrayList<>();
      // FormulaEvaluator leaves Date to the global scope only in a script that has new Date(
      boolean builtinDate = script.contains("new Date(");

      for(int i = 0; i < tokens.size(); i++) {
         Token token = tokens.get(i);

         if(token.type != Type.NAME || isMember(tokens, i)) {
            continue;
         }

         if((ROW_VALUE.equals(token.text) || FIELD.equals(token.text)) &&
            isLiteralIndex(tokens, i + 1))
         {
            Token literal = tokens.get(i + 2);
            String name = decodeScript(script, literal.start + 1, literal.end - 1).text;
            String nname = columns.apply(name);

            // TableRow reads length as the column count, never as a column
            if(!nname.equals(name) && !ROW_MEMBERS.contains(name) &&
               !ROW_MEMBERS.contains(nname))
            {
               edits.add(new Edit(literal.start + 1, literal.end - 1,
                                  Tool.escapeJavascript(nname)));
            }
         }
         else if(token.text.startsWith("$")) {
            renameCell(token, edits);
         }
         else if(isColumnName(tokens, i, builtinDate) && !isDeclared(tokens, token.text)) {
            String nname = columns.apply(token.text);

            // a new name that the row scope does not read as a column is not written
            if(!nname.equals(token.text) && !isRowReserved(nname, builtinDate)) {
               edits.add(new Edit(token.start, token.end, isIdentifier(nname) ? nname :
                  ROW_VALUE + "[\"" + Tool.escapeJavascript(nname) + "\"]"));
            }
         }
      }

      return edits;
   }

   /**
    * Check if a name in a script run on a row reads a column of the row: it is read as a value,
    * or its value is indexed or has a member read, and it is not called, declared or used as a
    * key. The row scope (TableRowScope) finds a column before a name of the outer scope, except
    * for the builtins that it leaves to the global scope and for length, the column count of the
    * row (TableRow); field, rowValue and parameter are read as objects of their own.
    *
    * @param builtinDate <tt>true</tt> if the script has new Date(, so Date is the global.
    */
   private static boolean isColumnName(List<Token> tokens, int index, boolean builtinDate) {
      String name = tokens.get(index).text;

      if(KEYWORDS.contains(name) || isRowReserved(name, builtinDate)) {
         return false;
      }

      Token next = index + 1 < tokens.size() ? tokens.get(index + 1) : null;

      if(next != null && next.type == Type.PUNCTUATION && NOT_VALUE.contains(next.text)) {
         return false;
      }

      if(next != null && next.type == Type.PUNCTUATION && MEMBER_ACCESS.contains(next.text) &&
         ROW_OBJECTS.contains(name))
      {
         return false;
      }

      // a key of an object literal
      return !(next != null && ":".equals(next.text) &&
         (isPunctuation(tokens, index - 1, "{") || isPunctuation(tokens, index - 1, ",")));
   }

   /**
    * Check if a name in a script run on a row never reads a column: length (TableRow) and the
    * builtins that TableRowScope leaves to the global scope, Array, Math and, in a script that
    * has new Date(, Date.
    */
   private static boolean isRowReserved(String name, boolean builtinDate) {
      return ROW_MEMBERS.contains(name) || "Array".equals(name) || "Math".equals(name) ||
         builtinDate && "Date".equals(name);
   }

   /**
    * Check if a script declares or assigns a name.
    */
   private static boolean isDeclared(List<Token> tokens, String name) {
      for(int i = 0; i < tokens.size(); i++) {
         Token token = tokens.get(i);

         if(token.type != Type.NAME || !name.equals(token.text) || isMember(tokens, i)) {
            continue;
         }

         Token previous = i > 0 ? tokens.get(i - 1) : null;
         Token next = i + 1 < tokens.size() ? tokens.get(i + 1) : null;

         if(previous != null && previous.type == Type.NAME &&
            DECLARATIONS.contains(previous.text) ||
            next != null && next.type == Type.PUNCTUATION && ASSIGNMENTS.contains(next.text) ||
            isParameter(tokens, i))
         {
            return true;
         }
      }

      return false;
   }

   /**
    * Check if a name is in a parameter list: function [*][name](...), catch(...), (...) => or a
    * method name(...) {, or in a destructuring pattern ({...} or [...]) of a parameter list or
    * of a var, let or const. A name in a default value counts too, which only keeps more of the
    * formula unchanged.
    */
   private static boolean isParameter(List<Token> tokens, int index) {
      for(int open = enclosing(tokens, index); open >= 0; open = enclosing(tokens, open)) {
         if(isPunctuation(tokens, open, "(")) {
            return isParameterList(tokens, open);
         }

         Token previous = open > 0 ? tokens.get(open - 1) : null;

         if(previous != null && previous.type == Type.NAME &&
            PATTERN_DECLARATIONS.contains(previous.text))
         {
            return true;
         }

         // only a pattern nested in a parameter list or in another pattern is looked through,
         // not a block or a function body
         if(previous == null || previous.type != Type.PUNCTUATION ||
            !PATTERN_PREFIXES.contains(previous.text))
         {
            return false;
         }
      }

      return false;
   }

   /**
    * Get the bracket that encloses a token, or -1.
    */
   private static int enclosing(List<Token> tokens, int index) {
      int open = index - 1;

      for(int depth = 0; open >= 0; open--) {
         Token token = tokens.get(open);

         if(token.type != Type.PUNCTUATION) {
            continue;
         }

         if(CLOSE.contains(token.text)) {
            depth++;
         }
         else if(OPEN.contains(token.text) && depth-- == 0) {
            break;
         }
      }

      return open;
   }

   /**
    * Check if a ( opens a parameter list.
    */
   private static boolean isParameterList(List<Token> tokens, int open) {
      if(isName(tokens, open - 1, "function") || isName(tokens, open - 1, "catch") ||
         isType(tokens, open - 1, Type.NAME) && isName(tokens, open - 2, "function") ||
         // a generator: function*(...), function* name(...)
         isPunctuation(tokens, open - 1, "*") && isName(tokens, open - 2, "function") ||
         isType(tokens, open - 1, Type.NAME) && isPunctuation(tokens, open - 2, "*") &&
         isName(tokens, open - 3, "function"))
      {
         return true;
      }

      int close = open + 1;

      for(int depth = 0; close < tokens.size(); close++) {
         Token token = tokens.get(close);

         if(token.type != Type.PUNCTUATION) {
            continue;
         }

         if(OPEN.contains(token.text)) {
            depth++;
         }
         else if(CLOSE.contains(token.text) && depth-- == 0) {
            break;
         }
      }

      if(!isPunctuation(tokens, close, ")")) {
         return false;
      }

      // (...) =>, or a method name(...) { that is not if(...) {, while(...) { and so on
      return isPunctuation(tokens, close + 1, "=>") ||
         isPunctuation(tokens, close + 1, "{") && isType(tokens, open - 1, Type.NAME) &&
         !KEYWORDS.contains(tokens.get(open - 1).text);
   }

   private static boolean isName(List<Token> tokens, int index, String text) {
      return isType(tokens, index, Type.NAME) && text.equals(tokens.get(index).text);
   }

   // a name after a dot is a member of something else
   private static boolean isMember(List<Token> tokens, int index) {
      return isPunctuation(tokens, index - 1, ".") || isPunctuation(tokens, index - 1, "?.");
   }

   // [ 'literal' ]
   private static boolean isLiteralIndex(List<Token> tokens, int index) {
      if(!isPunctuation(tokens, index, "[") || !isType(tokens, index + 1, Type.LITERAL) ||
         !isPunctuation(tokens, index + 2, "]"))
      {
         return false;
      }

      char quote = tokens.get(index + 1).text.charAt(0);
      return quote == '\'' || quote == '"';
   }

   private static boolean isType(List<Token> tokens, int index, Type type) {
      return index >= 0 && index < tokens.size() && tokens.get(index).type == type;
   }

   private static boolean isPunctuation(List<Token> tokens, int index, String text) {
      return isType(tokens, index, Type.PUNCTUATION) && text.equals(tokens.get(index).text);
   }

   private static boolean isIdentifier(String name) {
      return !name.isEmpty() && !KEYWORDS.contains(name) &&
         isIdentifierStart(name.codePointAt(0)) &&
         name.codePoints().allMatch(CellFormulaRenamer::isIdentifierPart);
   }

   private static boolean isIdentifierStart(int c) {
      return c == '$' || c == '_' || Character.isUnicodeIdentifierStart(c);
   }

   private static boolean isIdentifierPart(int c) {
      return c == '$' || Character.isUnicodeIdentifierPart(c);
   }

   /**
    * Find a character of a range that is not escaped with a backslash.
    *
    * @param start the start of the search, which must not be an escaped character.
    */
   private static int indexOf(String key, char c, int start, int end) {
      for(int i = start; i < end; i++) {
         char ch = key.charAt(i);

         if(ch == '\\') {
            i++;
         }
         else if(ch == c) {
            return i;
         }
      }

      return -1;
   }

   private static int[] trim(String text, int start, int end) {
      while(start < end && text.charAt(start) <= ' ') {
         start++;
      }

      while(end > start && text.charAt(end - 1) <= ' ') {
         end--;
      }

      return new int[] { start, end };
   }

   /**
    * Escape a column name, or a part of a condition, for the text of a range.
    */
   private static String escapeRange(String text, boolean colon) {
      String escaped = LayoutTool.escapeColNameInRange(text);
      return colon ? escaped.replace(":", COLON) : escaped;
   }

   /**
    * Get the text of a part of a range as NamedCellRange reads it: a backslash escapes the next
    * character, and ^_^ is a colon in the column and in the group names.
    */
   private static Decoded decodeRange(String key, int start, int end, boolean colon) {
      StringBuilder text = new StringBuilder();
      int[] positions = new int[end - start + 1];
      int count = 0;

      for(int i = start; i < end; ) {
         positions[count++] = i;

         if(key.charAt(i) == '\\' && i + 1 < end) {
            text.append(key.charAt(i + 1));
            i += 2;
         }
         else if(colon && key.startsWith(COLON, i) && i + COLON.length() <= end) {
            text.append(':');
            i += COLON.length();
         }
         else {
            text.append(key.charAt(i));
            i++;
         }
      }

      positions[count] = end;
      return new Decoded(text.toString(), Arrays.copyOf(positions, count + 1));
   }

   /**
    * Get the value of the text of a script literal, between its quotes.
    */
   private static Decoded decodeScript(String script, int start, int end) {
      StringBuilder text = new StringBuilder();
      int[] positions = new int[end - start + 1];
      int count = 0;

      for(int i = start; i < end; ) {
         int position = i;
         char c = script.charAt(i++);

         if(c == '\\' && i < end) {
            char escaped = script.charAt(i++);

            switch(escaped) {
            case 'n' -> c = '\n';
            case 'r' -> c = '\r';
            case 't' -> c = '\t';
            case 'b' -> c = '\b';
            case 'f' -> c = '\f';
            case 'v' -> c = '\u000B';
            case '0' -> c = '\0';
            case 'x', 'u' -> {
               int digits = escaped == 'x' ? 2 : 4;

               if(i + digits <= end && isHex(script, i, i + digits)) {
                  c = (char) Integer.parseInt(script.substring(i, i + digits), 16);
                  i += digits;
               }
               else {
                  c = escaped;
               }
            }
            case '\r', '\n', '\u2028', '\u2029' -> {
               // a line continuation has no value
               if(escaped == '\r' && i < end && script.charAt(i) == '\n') {
                  i++;
               }

               continue;
            }
            default -> c = escaped;
            }
         }

         positions[count++] = position;
         text.append(c);
      }

      positions[count] = end;
      return new Decoded(text.toString(), Arrays.copyOf(positions, count + 1));
   }

   private static boolean isHex(String text, int start, int end) {
      for(int i = start; i < end; i++) {
         if(Character.digit(text.charAt(i), 16) < 0) {
            return false;
         }
      }

      return true;
   }

   /**
    * Add the edits of a decoded text to the text it was decoded from.
    */
   private static void map(List<Edit> edits, Decoded text, UnaryOperator<String> escape,
                           List<Edit> result)
   {
      for(Edit edit : edits) {
         result.add(new Edit(text.positions[edit.start], text.positions[edit.end],
                             escape.apply(edit.text)));
      }
   }

   private static String apply(String text, List<Edit> edits) {
      if(edits.isEmpty()) {
         return text;
      }

      edits.sort(Comparator.comparingInt(Edit::start));
      StringBuilder result = new StringBuilder();
      int last = 0;

      for(Edit edit : edits) {
         result.append(text, last, edit.start).append(edit.text);
         last = edit.end;
      }

      return result.append(text, last, text.length()).toString();
   }

   /**
    * Split a script into names, literals and punctuation, without the comments and spaces.
    */
   private static List<Token> tokenize(String script) {
      int length = script.length();
      boolean[] code = new boolean[length];
      List<int[]> literals = new ArrayList<>();
      ScriptCodeScanner.scan(script, code, new int[length], literals);
      List<Token> tokens = new ArrayList<>();
      int literal = 0;

      for(int i = 0; i < length; ) {
         while(literal < literals.size() && literals.get(literal)[0] < i) {
            literal++;
         }

         char c = script.charAt(i);
         int end = i + 1;
         Type type = Type.PUNCTUATION;

         if(literal < literals.size() && literals.get(literal)[0] == i) {
            type = Type.LITERAL;
            end = literals.get(literal)[1];
         }
         else if(!code[i] && (script.startsWith("//", i) || script.startsWith("/*", i))) {
            end = script.charAt(i + 1) == '*' ?
               script.indexOf("*/", i + 2) + 2 : script.indexOf('\n', i);
            i = end < i + 2 ? length : end;
            continue;
         }
         else if(!code[i]) {
            // template text, a regular expression or an unterminated literal
            type = Type.OTHER;
            int next = literal < literals.size() ? literals.get(literal)[0] : length;

            while(end < next && !code[end]) {
               end++;
            }
         }
         else if(Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '\uFEFF') {
            i++;
            continue;
         }
         else if(isIdentifierStart(script.codePointAt(i))) {
            type = Type.NAME;
            end = i + Character.charCount(script.codePointAt(i));

            while(end < length && code[end] && isIdentifierPart(script.codePointAt(end))) {
               end += Character.charCount(script.codePointAt(end));
            }
         }
         else if(Character.isDigit(c) || c == '.' && end < length &&
            Character.isDigit(script.charAt(end)))
         {
            type = Type.OTHER;

            while(end < length && code[end] && (Character.isLetterOrDigit(script.charAt(end)) ||
               script.charAt(end) == '.'))
            {
               end++;
            }
         }
         else {
            for(String punctuation : PUNCTUATION) {
               if(script.startsWith(punctuation, i)) {
                  end = i + punctuation.length();
                  break;
               }
            }
         }

         tokens.add(new Token(type, i, end, script.substring(i, end)));
         i = end;
      }

      return tokens;
   }

   private enum Type { NAME, LITERAL, PUNCTUATION, OTHER }

   private record Token(Type type, int start, int end, String text) {
   }

   private record Edit(int start, int end, String text) {
   }

   /**
    * A decoded text, and for each of its characters the position in the text it was decoded
    * from. The last position is the end of that text.
    */
   private record Decoded(String text, int[] positions) {
   }

   private final UnaryOperator<String> columns;
   private final Map<String, String> cells;

   private static final String DATA = "data";
   private static final String ROW_VALUE = "rowValue";
   private static final String FIELD = "field";
   private static final String COLON = LayoutTool.SCRIPT_ESCAPED_COLON;
   // longest first
   private static final String[] PUNCTUATION = {
      ">>>=", "===", "!==", "**=", "<<=", ">>=", "&&=", "||=", "??=", "...", "=>", "==", "!=",
      "<=", ">=", "++", "--", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "&&", "||", "??",
      "?."
   };
   private static final Set<String> ASSIGNMENTS = Set.of(
      "=", "+=", "-=", "*=", "/=", "%=", "**=", "<<=", ">>=", ">>>=", "&=", "|=", "^=", "&&=",
      "||=", "??=", "++", "--", "=>");
   // a name before one of these is called or a parameter
   private static final Set<String> NOT_VALUE = Set.of("(", "=>");
   // a name before one of these has its value indexed or a member of it read
   private static final Set<String> MEMBER_ACCESS = Set.of("[", ".", "?.");
   // names that a script run on a row reads as something other than a column when it reads
   // a member of them (see isColumnName); Date is one only with new Date( (isRowReserved)
   private static final Set<String> ROW_OBJECTS =
      Set.of(FIELD, ROW_VALUE, "parameter", "Array", "Math");
   // the members of the data of a table that are not columns (TableArray): the row count and
   // the column count
   private static final Set<String> TABLE_MEMBERS = Set.of("length", "size");
   // the member of a row that is not a column (TableRow): the column count
   private static final Set<String> ROW_MEMBERS = Set.of("length");
   // the declarations that may have a destructuring pattern
   private static final Set<String> PATTERN_DECLARATIONS = Set.of("var", "let", "const");
   // the tokens before a destructuring pattern in a parameter list or in another pattern
   private static final Set<String> PATTERN_PREFIXES = Set.of("(", ",", "{", "[", ":", "...");
   private static final Set<String> OPEN = Set.of("(", "[", "{");
   private static final Set<String> CLOSE = Set.of(")", "]", "}");
   private static final Set<String> DECLARATIONS = Set.of("var", "let", "const", "function");
   private static final Set<String> KEYWORDS = Set.of(
      "await", "break", "case", "catch", "class", "const", "continue", "debugger", "default",
      "delete", "do", "else", "enum", "export", "extends", "false", "finally", "for", "function",
      "if", "implements", "import", "in", "instanceof", "interface", "let", "new", "null", "of",
      "package", "private", "protected", "public", "return", "static", "super", "switch", "this",
      "throw", "true", "try", "typeof", "var", "void", "while", "with", "yield", "undefined",
      "NaN", "Infinity", "arguments");
}
