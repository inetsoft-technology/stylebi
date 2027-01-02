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
package inetsoft.uql.asset.sync;

import inetsoft.report.LayoutTool;
import inetsoft.report.script.formula.NamedCellRange;
import inetsoft.util.Tool;
import inetsoft.util.script.ScriptCodeScanner;

import java.util.*;
import java.util.function.UnaryOperator;

/**
 * Renames a worksheet table or one of its columns in the text of a script.
 * <p>
 * Only a reference that is certain to be the table is changed: the name in a
 * <code>runQuery</code> call, <code>worksheet['T']</code>, <code>viewsheet['T']</code> and the
 * plain name <code>T</code>, unless the script or the viewsheet uses that name for something else.
 * This holds in the expressions of a template string too, but never in its text.
 * A column is only changed where it is read directly from such a reference, from a sub-table of
 * its rows (<code>T['*']</code>), or from a variable that is assigned once, from such a reference,
 * before it is read. In a cell range (<code>T['col@group:value?condition']</code>) the column and
 * the group columns are changed, but not the values or the condition. Everything else keeps the
 * old name.
 */
final class ScriptTableRenamer {
   /**
    * A worksheet table, as the scripts of a viewsheet see it.
    *
    * @param name  the name of the table in the script.
    * @param base  <tt>true</tt> if the table is in the base worksheet of the viewsheet. Otherwise
    *              only <code>runQuery</code> can refer to it.
    * @param taken the names the viewsheet uses for something else, see {@link #getAssignedNames}.
    * @param query gets the table named by the argument of a <code>runQuery</code> call, or null if
    *              it doesn't name the worksheet of the table.
    */
   record Table(String name, boolean base, Set<String> taken, UnaryOperator<String> query) {
   }

   private ScriptTableRenamer(String script, Table table) {
      this.script = script;
      this.table = table;
      tokenize();
      matchBrackets();
      findBoundNames();
   }

   /**
    * Rename a table.
    */
   static String renameTable(String script, Table table, String nname) {
      if(!mayRefer(script, table)) {
         return script;
      }

      ScriptTableRenamer renamer = new ScriptTableRenamer(script, table);
      renamer.renameQueries(nname);

      for(Reference ref : renamer.getReferences()) {
         renamer.renameReference(ref, nname);
      }

      return renamer.applyEdits();
   }

   /**
    * Rename a column of a table.
    */
   static String renameColumn(String script, Table table, String oname, String nname) {
      if(!mayRefer(script, table)) {
         return script;
      }

      ScriptTableRenamer renamer = new ScriptTableRenamer(script, table);

      for(Reference ref : renamer.getReferences()) {
         renamer.renameColumn(ref.last(), oname, nname);
         String variable = renamer.getVariable(ref);

         if(variable != null) {
            renamer.renameVariableColumns(variable, ref, oname, nname);
         }
      }

      return renamer.applyEdits();
   }

   /**
    * Get the values of the string literals of a script.
    */
   static List<String> getLiterals(String script) {
      return parse(script).tokens.stream()
         .filter(token -> token.type == Type.LITERAL)
         .map(Token::value)
         .toList();
   }

   /**
    * Replace the string literals of a script.
    *
    * @param value gets the new value of a literal, or null to keep it.
    */
   static String replaceLiterals(String script, UnaryOperator<String> value) {
      ScriptTableRenamer renamer = parse(script);

      for(Token token : renamer.tokens) {
         String nvalue = token.type == Type.LITERAL ? value.apply(token.value) : null;

         if(nvalue != null) {
            renamer.replaceLiteral(token, nvalue);
         }
      }

      return renamer.applyEdits();
   }

   private static ScriptTableRenamer parse(String script) {
      return new ScriptTableRenamer(script, new Table("", false, Set.of(), text -> null));
   }

   /**
    * Get the names that a script assigns or declares, which other scripts of the viewsheet see.
    */
   static Set<String> getAssignedNames(String script) {
      if(script == null || script.isEmpty()) {
         return Set.of();
      }

      ScriptTableRenamer renamer = parse(script);
      Set<String> names = new HashSet<>(renamer.assignments.keySet());
      names.addAll(renamer.declared);
      return names;
   }

   private static boolean mayRefer(String script, Table table) {
      return script != null && table.name() != null && !table.name().isEmpty() &&
         (script.contains(RUN_QUERY) ||
          // the name may be written with escapes
          table.base() && (script.contains(table.name()) || script.indexOf('\\') >= 0));
   }

   /**
    * Rename the table in every literal with the text of a <code>runQuery</code> argument, because
    * the argument may be held in a variable too.
    */
   private void renameQueries(String nname) {
      Map<String, String> queries = new HashMap<>();

      for(int i = 0; i < tokens.size(); i++) {
         String query = getQuery(i);

         if(query != null) {
            queries.computeIfAbsent(query, k -> getNewQuery(k, nname));
         }
      }

      if(queries.isEmpty()) {
         return;
      }

      for(Token token : tokens) {
         String nquery = token.type == Type.LITERAL ? queries.get(token.value) : null;

         if(nquery != null) {
            replaceLiteral(token, nquery);
         }
      }
   }

   private String getNewQuery(String query, String nname) {
      String name = table.name();
      String quote = "";

      if(!query.endsWith(":" + name)) {
         // a name with a colon is quoted
         quote = query.substring(query.length() - 1);

         if(!query.endsWith(":" + quote + name + quote)) {
            return null;
         }
      }

      String prefix = query.substring(0, query.length() - name.length() - 2 * quote.length());

      // quote the new name only if it is not read back without it
      for(String q : new String[] { quote, "'", "\"" }) {
         if(nname.equals(table.query().apply(prefix + q + nname + q))) {
            return prefix + q + nname + q;
         }
      }

      return null;
   }

   /**
    * Get the text of a <code>runQuery</code> argument that names the table.
    */
   private String getQuery(int index) {
      if(!isName(index, RUN_QUERY) || !isPunctuation(index + 1, "(") ||
         !isType(index + 2, Type.LITERAL) ||
         !isPunctuation(index + 3, ")") && !isPunctuation(index + 3, ","))
      {
         return null;
      }

      String text = tokens.get(index + 2).value;
      return table.name().equals(table.query().apply(text)) ? text : null;
   }

   /**
    * Find the expressions that are the table.
    */
   private List<Reference> getReferences() {
      List<Reference> refs = new ArrayList<>();

      if(ambiguous) {
         return refs;
      }

      boolean plain = table.base() && isFree(table.name());

      for(int i = 0; i < tokens.size(); i++) {
         // the text of a template string is no name, but its expressions are code
         if(tokens.get(i).type != Type.NAME) {
            continue;
         }

         if(getQuery(i) != null) {
            if(match[i + 1] > 0 && !isBound(RUN_QUERY)) {
               refs.add(new Reference(getExpressionStart(i), match[i + 1], -1));
            }
         }
         else if(table.base() && isSheetReference(i)) {
            boolean dot = isPunctuation(i + 1, ".");
            refs.add(new Reference(i, dot ? i + 2 : i + 3, i + 2));
         }
         else if(plain && isPlainName(i) && tokens.get(i).value.equals(table.name())) {
            refs.add(new Reference(i, i, i));
         }
      }

      return refs;
   }

   // the object a function is called on belongs to the expression
   private int getExpressionStart(int index) {
      while(isPunctuation(index - 1, ".") && isType(index - 2, Type.NAME)) {
         index -= 2;
      }

      return index;
   }

   /**
    * Check for worksheet['T'], viewsheet['T'], worksheet.T and viewsheet.T.
    */
   private boolean isSheetReference(int index) {
      String sheet = tokens.get(index).value;

      if(!WORKSHEET.equals(sheet) && !VIEWSHEET.equals(sheet) || !isPlainName(index) ||
         isBound(sheet) || table.taken().contains(sheet) ||
         // the viewsheet has its assemblies and own members before the tables
         VIEWSHEET.equals(sheet) && isViewsheetMember(table.name()))
      {
         return false;
      }

      if(isPunctuation(index + 1, ".")) {
         return isName(index + 2, table.name()) && !isPunctuation(index + 3, "(");
      }

      return isPunctuation(index + 1, "[") && isPunctuation(index + 3, "]") &&
         isType(index + 2, Type.LITERAL) && tokens.get(index + 2).value.equals(table.name());
   }

   private boolean isViewsheetMember(String name) {
      return table.taken().contains(name) || VIEWSHEET_NAMES.contains(name) ||
         // the variables of a script are found in the viewsheet too
         assignments.containsKey(name) || declared.contains(name);
   }

   private void renameReference(Reference ref, String nname) {
      if(ref.name() < 0) {
         return;
      }

      Token token = tokens.get(ref.name());

      if(ref.first() < ref.name()) {
         // the viewsheet would return its own member
         if(isName(ref.first(), VIEWSHEET) && isViewsheetMember(nname)) {
            replace(tokens.get(ref.first()), WORKSHEET);
         }

         if(token.type == Type.LITERAL) {
            replaceLiteral(token, nname);
         }
         else {
            replaceProperty(ref.name(), nname);
         }
      }
      else if(isFree(nname)) {
         replace(token, nname);
      }
      else {
         String sheet = isViewsheetMember(nname) || isBound(VIEWSHEET) ||
            table.taken().contains(VIEWSHEET) ? WORKSHEET : VIEWSHEET;

         if(!isBound(sheet) && !table.taken().contains(sheet)) {
            replace(token, sheet + "['" + escape(nname, '\'') + "']");
         }
      }
   }

   /**
    * Rename the column read from the expression that ends at a token, with or without a row.
    * Without a row, the table reads the name as a cell range,
    * <code>column[@group:value[;group:value]*][?condition]</code>, and a name that starts with
    * <code>*</code> is a sub-table of the rows, see <code>NamedCellRange</code> and
    * <code>TableArray</code>. A row reads the column by its name.
    */
   private void renameColumn(int last, String oname, String nname) {
      int index = last + 1;

      // T['*'], T['*@group:value']: a sub-table, from which columns are read the same way
      while(isLiteralMember(index) && tokens.get(index + 1).value.startsWith("*")) {
         renameCellRange(tokens.get(index + 1), false, oname, nname);
         index += 3;
      }

      boolean row = isPunctuation(index, "[") && match[index] > 0 && !isLiteralMember(index);

      if(row) {
         index = match[index] + 1;
      }

      // the number of rows or columns
      if("length".equals(oname) || !row && "size".equals(oname)) {
         return;
      }

      if(isPunctuation(index, ".")) {
         if(isName(index + 1, oname) && !isPunctuation(index + 2, "(") &&
            (row || isCellRangeName(nname)))
         {
            replaceProperty(index + 1, row ? nname : escapeCellRange(nname));
         }
      }
      else if(isLiteralMember(index)) {
         if(!row) {
            renameCellRange(tokens.get(index + 1), true, oname, nname);
         }
         else if(tokens.get(index + 1).value.equals(oname)) {
            replaceLiteral(tokens.get(index + 1), nname);
         }
      }
   }

   // [literal]
   private boolean isLiteralMember(int index) {
      return isPunctuation(index, "[") && match[index] == index + 2 &&
         isType(index + 1, Type.LITERAL);
   }

   /**
    * Rename the column and the group columns of a cell range. The group values, the condition and
    * an expression (<code>=expr</code>, <code>{Sum(col)}</code>) are kept.
    *
    * @param column <tt>false</tt> to rename only the group columns of a sub-table.
    */
   private void renameCellRange(Token token, boolean column, String oname, String nname) {
      String range = token.value;
      int at = indexOfUnescaped(range, '@', 0);
      int end = at >= 0 ? at : indexOfUnescaped(range, '?', 0);
      end = end < 0 ? range.length() : end;
      List<int[]> names = new ArrayList<>();

      if(column) {
         int[] name = trim(range, 0, end);
         String text = NamedCellRange.encodeEscaped(range.substring(name[0], name[1]));

         if(!text.startsWith("=") && !(text.startsWith("{") && text.endsWith("}")) &&
            oname.equals(decodeCellRangeName(text)))
         {
            names.add(name);
         }
      }

      if(at >= 0) {
         int condition = indexOfUnescaped(range, '?', at + 1);
         int groups = condition < 0 ? range.length() : condition;

         for(int start = at + 1; start < groups;) {
            int next = indexOfUnescaped(range, ';', start);
            next = next < 0 || next > groups ? groups : next;
            int colon = indexOfUnescaped(range, ':', start);

            if(colon < 0 || colon > next) {
               // a group without a value is no cell range
               if(trim(range, start, next)[0] < next) {
                  return;
               }
            }
            else {
               int[] name = trim(range, start, colon);

               if(oname.equals(decodeCellRangeName(
                  NamedCellRange.encodeEscaped(range.substring(name[0], name[1])))))
               {
                  names.add(name);
               }
            }

            start = next + 1;
         }
      }

      // only a literal that is written back as it is, so that nothing else changes
      char quote = script.charAt(token.start);

      if(names.isEmpty() || !isCellRangeName(nname) ||
         !script.substring(token.start + 1, token.end - 1).equals(escape(range, quote)))
      {
         return;
      }

      StringBuilder value = new StringBuilder();
      int last = 0;

      for(int[] name : names) {
         value.append(range, last, name[0]).append(escapeCellRange(nname));
         last = name[1];
      }

      replaceLiteral(token, value.append(range.substring(last)).toString());
   }

   // the index of a character that is not escaped with a backslash, or -1
   private static int indexOfUnescaped(String text, char c, int from) {
      for(int i = 0; i < text.length(); i++) {
         char ch = text.charAt(i);

         if(ch == '\\' && i + 1 < text.length()) {
            i++;
         }
         else if(ch == c && i >= from) {
            return i;
         }
      }

      return -1;
   }

   // the range of a part of a cell range without the spaces around it, which are not read
   private static int[] trim(String text, int start, int end) {
      int first = end;
      int last = end;

      for(int i = start; i < end; i++) {
         boolean escaped = text.charAt(i) == '\\' && i + 1 < text.length();

         if(escaped || text.charAt(i) > ' ') {
            first = Math.min(first, i);
            i += escaped ? 1 : 0;
            last = i + 1;
         }
      }

      return new int[] { first, Math.max(first, last) };
   }

   // as NamedCellRange reads a column name
   private static String decodeCellRangeName(String encoded) {
      return NamedCellRange.decodeEscaped(
         Tool.replaceAll(encoded, LayoutTool.SCRIPT_ESCAPED_COLON, ":"));
   }

   /**
    * Check if a name can be written in a cell range: one that starts or ends with a space, or
    * starts as a sub-table, an expression or a position, is read as something else.
    */
   private static boolean isCellRangeName(String name) {
      return !name.isEmpty() && name.charAt(0) > ' ' && name.charAt(name.length() - 1) > ' ' &&
         !name.startsWith("*") && !name.startsWith("=") &&
         !(name.startsWith("{") && name.endsWith("}")) &&
         !(name.startsWith("[") && name.endsWith("]"));
   }

   // escape the characters that are a part of a cell range
   private static String escapeCellRange(String name) {
      StringBuilder text = new StringBuilder();

      for(int i = 0; i < name.length(); i++) {
         char c = name.charAt(i);

         if("@?:;\\^".indexOf(c) >= 0) {
            text.append('\\');
         }

         text.append(c);
      }

      return text.toString();
   }

   /**
    * Get the variable that is assigned a reference and nothing else in the script, or null.
    */
   private String getVariable(Reference ref) {
      int index = ref.first() - 2;

      if(!isPunctuation(index + 1, "=") || !isType(index, Type.NAME) || !isPlainName(index) ||
         !isStatementEnd(ref.last() + 1))
      {
         return null;
      }

      String name = tokens.get(index).value;
      return assignments.get(name) == 1 && !shadowed.contains(name) &&
         !SCOPE_NAMES.contains(name) ? name : null;
   }

   /**
    * Rename a column where it is read from a variable. A variable that the script declares for
    * itself is the reference or undefined. Another script may set any other variable too, so it
    * only holds the reference after the assignment, in the same block.
    */
   private void renameVariableColumns(String variable, Reference ref, String oname, String nname) {
      if(ownVariables.contains(variable)) {
         getUses(variable).forEach(i -> renameColumn(i, oname, nname));
         return;
      }

      int start = getStatement(ref.first() - 2);

      if(start < 0) {
         return;
      }

      int end = opener[start] < 0 ? tokens.size() : match[opener[start]];

      for(int i : getUses(variable)) {
         if(i > ref.last() && i < end && !isInEarlierCall(i, start)) {
            renameColumn(i, oname, nname);
         }
      }
   }

   /**
    * Get the start of the statement that assigns a variable, or -1 if the statement may be skipped
    * while the rest of its block runs.
    */
   private int getStatement(int index) {
      int start = declarators.getOrDefault(index, index);

      // for(var a = 1, b = 2; ...)
      if(start != index && isPunctuation(start - 1, "(") && isName(start - 2, "for")) {
         start -= 2;
      }

      int block = opener[start];

      if(block >= 0 && (!isPunctuation(block, "{") || isControl(block - 1, Set.of("switch")))) {
         return -1;
      }

      Token previous = getToken(start - 1);
      return previous == null ||
         previous.type == Type.PUNCTUATION && ";{}".contains(previous.value) ||
         tokens.get(start).newLine && isValueEnd(start - 1) && !isControl(start - 1, CONTROLS) ?
         start : -1;
   }

   /**
    * Check if a token is in a function that is declared after a statement, but may be called
    * before it.
    */
   private boolean isInEarlierCall(int index, int statement) {
      int depth = 0;

      for(int i = opener[index]; i > statement; i = opener[i]) {
         if(++depth > MAX_DEPTH) {
            return true;
         }

         int name = isPunctuation(i, "{") && isPunctuation(i - 1, ")") ? match[i - 1] - 1 : -1;

         if(isType(name, Type.NAME) &&
            (isName(name - 1, "function") || isPunctuation(name - 1, "*")) &&
            getUses(tokens.get(name).value).stream().limit(1).anyMatch(use -> use < statement))
         {
            return true;
         }
      }

      return false;
   }

   // the end of if(...) or another statement that decides if the next one runs
   private boolean isControl(int index, Set<String> controls) {
      return isPunctuation(index, ")") && isType(match[index] - 1, Type.NAME) &&
         controls.contains(tokens.get(match[index] - 1).value);
   }

   private boolean isStatementEnd(int index) {
      Token next = getToken(index);
      return next == null || next.type == Type.PUNCTUATION && ";,}".contains(next.value) ||
         next.newLine && next.type == Type.NAME && !OPERATORS.contains(next.value);
   }

   private List<Integer> getUses(String variable) {
      if(uses == null) {
         uses = new HashMap<>();

         for(int i = 0; i < tokens.size(); i++) {
            if(isPlainName(i)) {
               uses.computeIfAbsent(tokens.get(i).value, k -> new ArrayList<>()).add(i);
            }
         }
      }

      return uses.getOrDefault(variable, List.of());
   }

   /**
    * Check if a plain name can only be a table.
    */
   private boolean isFree(String name) {
      return isIdentifier(name) && !SCOPE_NAMES.contains(name) &&
         !table.taken().contains(name) && !isBound(name) && !called.contains(name);
   }

   private boolean isBound(String name) {
      return assignments.containsKey(name) || declared.contains(name) || shadowed.contains(name);
   }

   private static boolean isIdentifier(String name) {
      return !name.isEmpty() && !KEYWORDS.contains(name) && !OPERATORS.contains(name) &&
         isIdentifierStart(name.codePointAt(0)) &&
         name.codePoints().allMatch(ScriptTableRenamer::isIdentifierPart);
   }

   private static boolean isIdentifierStart(int c) {
      return c == '$' || c == '_' || Character.isUnicodeIdentifierStart(c);
   }

   private static boolean isIdentifierPart(int c) {
      return c == '$' || Character.isUnicodeIdentifierPart(c);
   }

   /**
    * Split the script into names, literals and punctuation, without the comments.
    */
   private void tokenize() {
      int length = script.length();
      boolean[] code = new boolean[length];
      List<int[]> literals = new ArrayList<>();
      ScriptCodeScanner.scan(script, code, new int[length], literals);
      int literal = 0;
      boolean newLine = false;

      for(int i = 0; i < length;) {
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
            end = end < i + 2 ? length : end;
            newLine |= script.substring(i, end).indexOf('\n') >= 0;
            i = end;
            continue;
         }
         else if(!code[i]) {
            type = Type.OTHER;
            int next = literal < literals.size() ? literals.get(literal)[0] : length;

            while(end < next && !code[end]) {
               end++;
            }

            // the flags of a regular expression
            while(c == '/' && end < next && isIdentifierPart(script.charAt(end))) {
               end++;
            }
         }
         else if(Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '\uFEFF') {
            newLine |= c == '\n' || c == '\r';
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
               script.charAt(end) == '.' && Character.isDigit(script.charAt(end - 1))))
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

         String text = script.substring(i, end);

         if(type == Type.LITERAL) {
            text = unescape(text.substring(1, text.length() - 1));
         }

         tokens.add(new Token(type, i, end, text, newLine));
         newLine = false;
         i = end;
      }
   }

   private void matchBrackets() {
      match = new int[tokens.size()];
      opener = new int[tokens.size()];
      Deque<Integer> open = new ArrayDeque<>();

      for(int i = 0; i < tokens.size(); i++) {
         Token token = tokens.get(i);
         opener[i] = open.isEmpty() ? -1 : open.peek();

         if(token.type != Type.PUNCTUATION) {
            continue;
         }

         int closer = "([{".indexOf(token.value);

         if(closer >= 0) {
            open.push(i);
         }
         else if(")]}".contains(token.value)) {
            if(open.isEmpty() || !tokens.get(open.peek()).value.equals(
               "([{".substring(")]}".indexOf(token.value), ")]}".indexOf(token.value) + 1)))
            {
               ambiguous = true;
               return;
            }

            match[i] = open.pop();
            match[match[i]] = i;
            opener[i] = opener[match[i]];
         }
      }

      ambiguous |= !open.isEmpty();
   }

   /**
    * Find the names the script uses for something of its own: a variable, a parameter, a function,
    * an object key.
    */
   private void findBoundNames() {
      // +1 at the start and -1 after the end of a range of names
      int[] assigned = new int[tokens.size() + 1];
      int[] parameters = new int[tokens.size() + 1];

      for(int i = 0; i < tokens.size(); i++) {
         Token token = tokens.get(i);

         if(token.type == Type.NAME) {
            findBoundName(i, assigned, parameters);
         }
         else if(token.type == Type.LITERAL) {
            // viewsheet['T'] = 1
            if(isPunctuation(i - 1, "[") && isName(i - 2, VIEWSHEET) && isPunctuation(i + 1, "]") &&
               isAssignment(i + 2))
            {
               declareMember(token.value);
            }
         }
         else if(token.type == Type.PUNCTUATION) {
            findBoundRange(i, assigned, parameters);
         }

         ambiguous |= isAmbiguous(i);
      }

      int assignedDepth = 0;
      int parameterDepth = 0;

      for(int i = 0; i < tokens.size(); i++) {
         assignedDepth += assigned[i];
         parameterDepth += parameters[i];

         if(isPlainName(i)) {
            String name = tokens.get(i).value;

            if(assignedDepth > 0) {
               declared.add(name);
               shadowed.add(name);
            }

            if(parameterDepth > 0) {
               shadowed.add(name);
            }
         }
      }
   }

   private void findBoundName(int index, int[] assigned, int[] parameters) {
      String name = tokens.get(index).value;

      if(!isPlainName(index)) {
         // viewsheet.T = 1
         if(isName(index - 2, VIEWSHEET) && isAssignment(index + 1)) {
            declareMember(name);
         }

         return;
      }

      if(isAssignment(index + 1) || isPunctuation(index - 1, "++") ||
         isPunctuation(index - 1, "--"))
      {
         assignments.merge(name, 1, Integer::sum);
      }

      if(DECLARATIONS.contains(name)) {
         findDeclared(index, assigned);
      }
      else if("function".equals(name)) {
         int i = isPunctuation(index + 1, "*") ? index + 2 : index + 1;

         if(isType(i, Type.NAME)) {
            declared.add(tokens.get(i).value);
            shadowed.add(tokens.get(i).value);
            i++;
         }

         markGroup(i, parameters);
      }
      else if("class".equals(name) && isType(index + 1, Type.NAME)) {
         declared.add(tokens.get(index + 1).value);
         shadowed.add(tokens.get(index + 1).value);
      }
      else if("catch".equals(name)) {
         markGroup(index + 1, parameters);
      }
      else if(isLoopVariable(index)) {
         assignments.merge(name, 1, Integer::sum);
         shadowed.add(name);
      }
      else if(isKey(index) || isLabel(index) || isPunctuation(index + 1, "=>")) {
         shadowed.add(name);
      }
      else if(isPunctuation(index + 1, "(")) {
         called.add(name);
      }
   }

   private void declareMember(String name) {
      assignments.merge(name, 1, Integer::sum);
      shadowed.add(name);
   }

   private void findBoundRange(int index, int[] assigned, int[] parameters) {
      String value = tokens.get(index).value;

      if(match[index] >= index || !")]}".contains(value)) {
         return;
      }

      int start = match[index];
      Token before = getToken(start - 1);

      if(")".equals(value)) {
         // an arrow function, or a method of an object or class
         if(isPunctuation(index + 1, "=>") || isPunctuation(index + 1, "{") && before != null &&
            (before.type == Type.NAME && !CONTROLS.contains(before.value) ||
             before.type == Type.LITERAL || isPunctuation(start - 1, "]")))
         {
            markGroup(start, parameters);
         }
      }
      // [a, b] = c, but not a[b] = c
      else if((isAssignment(index + 1) || isName(index + 1, "of") || isName(index + 1, "in")) &&
         ("}".equals(value) || !isValueEnd(start - 1)))
      {
         markGroup(start, assigned);
      }
   }

   private void markGroup(int start, int[] marks) {
      if(isPunctuation(start) && match[start] > start) {
         marks[start]++;
         marks[match[start]]--;
      }
   }

   /**
    * Find the names in the list of a var, let or const statement.
    */
   private void findDeclared(int index, int[] assigned) {
      boolean start = true;

      for(int i = index + 1; i < tokens.size(); i++) {
         Token token = tokens.get(i);
         boolean group = token.type == Type.PUNCTUATION && "([{".contains(token.value);

         if(start) {
            if(token.type == Type.NAME) {
               declared.add(token.value);
               declarators.put(i, index);

               if(opener[index] < 0) {
                  ownVariables.add(token.value);
               }
            }
            else if(group) {
               markGroup(i, assigned);
            }
         }
         else if(token.type == Type.NAME && STATEMENTS.contains(token.value) &&
            // a function may be the value
            (isValueEnd(i - 1) || !"function".equals(token.value)) ||
            token.type == Type.PUNCTUATION && ";)]}".contains(token.value))
         {
            return;
         }

         start = isPunctuation(i, ",");

         if(group) {
            if(match[i] <= i) {
               return;
            }

            i = match[i];
         }
      }
   }

   private boolean isKey(int index) {
      return opener[index] >= 0 && "{".equals(tokens.get(opener[index]).value) &&
         (isPunctuation(index - 1, "{") || isPunctuation(index - 1, ",")) &&
         (isPunctuation(index + 1, ":") || isPunctuation(index + 1, ",") ||
          isPunctuation(index + 1, "}"));
   }

   private boolean isLabel(int index) {
      Token previous = getToken(index - 1);
      return isPunctuation(index + 1, ":") && (previous == null ||
         previous.type == Type.PUNCTUATION && ";{})".contains(previous.value));
   }

   private boolean isLoopVariable(int index) {
      return isName(index + 1, "of") || isName(index + 1, "in") &&
         (isPunctuation(index - 1, "(") && isName(index - 2, "for") || isDeclaration(index - 1));
   }

   private boolean isDeclaration(int index) {
      return isType(index, Type.NAME) && DECLARATIONS.contains(tokens.get(index).value);
   }

   private boolean isAssignment(int index) {
      return isPunctuation(index) && ASSIGNMENTS.contains(tokens.get(index).value);
   }

   // a value is followed by an operator, an operator by a value
   private boolean isValueEnd(int index) {
      Token token = getToken(index);
      return token != null && (token.type == Type.PUNCTUATION ? ")]}".contains(token.value) :
         token.type != Type.NAME || !KEYWORDS.contains(token.value) &&
            !OPERATORS.contains(token.value) && !DECLARATIONS.contains(token.value) ||
            "this".equals(token.value) || isPunctuation(index - 1, "."));
   }

   /**
    * Check for code that can't be told apart by its characters: a regular expression that was read
    * as divisions, or a with statement, which gives names another meaning.
    */
   private boolean isAmbiguous(int index) {
      Token token = tokens.get(index);

      if(token.type == Type.NAME) {
         return "with".equals(token.value) && isPlainName(index) && isPunctuation(index + 1, "(");
      }

      if(token.type == Type.OTHER) {
         // a division that was read as a regular expression
         return token.value.startsWith("/") && isPunctuation(index - 1, "}");
      }

      if(token.type != Type.PUNCTUATION || !token.value.startsWith("/") ||
         isPunctuation(index - 1, "++") || isPunctuation(index - 1, "--"))
      {
         return false;
      }

      return !isValueEnd(index - 1) || isControl(index - 1, CONTROLS);
   }

   // a name that is not a property of something
   private boolean isPlainName(int index) {
      return isType(index, Type.NAME) && !isPunctuation(index - 1, ".") &&
         !isPunctuation(index - 1, "?.") && !isPunctuation(index - 1, "#");
   }

   private Token getToken(int index) {
      return index >= 0 && index < tokens.size() ? tokens.get(index) : null;
   }

   private boolean isType(int index, Type type) {
      Token token = getToken(index);
      return token != null && token.type == type;
   }

   private boolean isName(int index, String name) {
      return isType(index, Type.NAME) && tokens.get(index).value.equals(name);
   }

   private boolean isPunctuation(int index) {
      return isType(index, Type.PUNCTUATION);
   }

   private boolean isPunctuation(int index, String value) {
      return isPunctuation(index) && tokens.get(index).value.equals(value);
   }

   private void replaceProperty(int index, String nname) {
      Token token = tokens.get(index);

      if(isIdentifier(nname)) {
         replace(token, nname);
      }
      else {
         // the dot goes too
         edits.put(tokens.get(index - 1).start,
                   new Edit(token.end, "['" + escape(nname, '\'') + "']"));
      }
   }

   private void replaceLiteral(Token token, String value) {
      char quote = script.charAt(token.start);
      replace(token, quote + escape(value, quote) + quote);
   }

   private void replace(Token token, String text) {
      edits.put(token.start, new Edit(token.end, text));
   }

   private String applyEdits() {
      if(edits.isEmpty()) {
         return script;
      }

      StringBuilder result = new StringBuilder();
      int last = 0;

      for(Map.Entry<Integer, Edit> edit : edits.entrySet()) {
         result.append(script, last, edit.getKey()).append(edit.getValue().text());
         last = edit.getValue().end();
      }

      return result.append(script, last, script.length()).toString();
   }

   private static String escape(String value, char quote) {
      StringBuilder text = new StringBuilder();

      for(int i = 0; i < value.length(); i++) {
         char c = value.charAt(i);

         switch(c) {
         case '\n' -> text.append("\\n");
         case '\r' -> text.append("\\r");
         default -> {
            if(c == '\\' || c == quote || quote == '`' && value.startsWith("${", i)) {
               text.append('\\');
            }

            text.append(c);
         }
         }
      }

      return text.toString();
   }

   private static String unescape(String text) {
      if(text.indexOf('\\') < 0) {
         return text;
      }

      StringBuilder value = new StringBuilder();

      for(int i = 0; i < text.length(); i++) {
         char c = text.charAt(i);

         if(c != '\\' || i + 1 == text.length()) {
            value.append(c);
            continue;
         }

         c = text.charAt(++i);

         switch(c) {
         case 'n' -> value.append('\n');
         case 'r' -> value.append('\r');
         case 't' -> value.append('\t');
         default -> {
            // not read, so that it is never taken for another name
            if(Character.isLetterOrDigit(c)) {
               value.append('\\');
            }

            value.append(c);
         }
         }
      }

      return value.toString();
   }

   private enum Type { NAME, LITERAL, PUNCTUATION, OTHER }

   /**
    * @param value    the text, or the value of a literal.
    * @param newLine  <tt>true</tt> if there is a line break before it.
    */
   private record Token(Type type, int start, int end, String value, boolean newLine) {
   }

   /**
    * An expression that is the table, as token indexes. The name is negative in a query call.
    */
   private record Reference(int first, int last, int name) {
   }

   private record Edit(int end, String text) {
   }

   private final String script;
   private final Table table;
   private final List<Token> tokens = new ArrayList<>();
   private final SortedMap<Integer, Edit> edits = new TreeMap<>();
   private final Map<String, Integer> assignments = new HashMap<>();
   private final Set<String> declared = new HashSet<>();
   private final Set<String> shadowed = new HashSet<>();
   private final Set<String> called = new HashSet<>();
   // declared outside all blocks and functions
   private final Set<String> ownVariables = new HashSet<>();
   // the index of var, let or const by that of the variable
   private final Map<Integer, Integer> declarators = new HashMap<>();
   private Map<String, List<Integer>> uses;
   private int[] match;
   private int[] opener;
   private boolean ambiguous;

   private static final int MAX_DEPTH = 100;
   private static final String RUN_QUERY = "runQuery";
   private static final String WORKSHEET = "worksheet";
   private static final String VIEWSHEET = "viewsheet";

   // longest first
   private static final String[] PUNCTUATION = {
      ">>>=", "===", "!==", "**=", "<<=", ">>=", "&&=", "||=", "??=", "...", "=>", "==", "!=",
      "<=", ">=", "++", "--", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "&&", "||", "??",
      "?."
   };
   private static final Set<String> ASSIGNMENTS = Set.of(
      "=", "+=", "-=", "*=", "/=", "%=", "**=", "<<=", ">>=", ">>>=", "&=", "|=", "^=", "&&=",
      "||=", "??=", "++", "--");
   private static final Set<String> DECLARATIONS = Set.of("var", "let", "const");
   private static final Set<String> CONTROLS =
      Set.of("if", "for", "while", "switch", "with", "catch");
   private static final Set<String> OPERATORS = Set.of("in", "of", "instanceof");
   private static final Set<String> STATEMENTS = Set.of(
      "var", "let", "const", "function", "if", "for", "while", "do", "return", "switch", "try",
      "throw");
   private static final Set<String> KEYWORDS = Set.of(
      "await", "break", "case", "catch", "class", "const", "continue", "debugger", "default",
      "delete", "do", "else", "enum", "export", "extends", "false", "finally", "for", "function",
      "if", "implements", "import", "interface", "let", "new", "null", "package", "private",
      "protected", "public", "return", "static", "super", "switch", "this", "throw", "true", "try",
      "typeof", "var", "void", "while", "with", "yield", "in", "instanceof");

   // the members of the viewsheet scope, found before a table of the worksheet
   static final Set<String> VIEWSHEET_NAMES = Set.of(
      "addImage", "appendRow", "confirmEvent", "createConnection", "delayVisibility",
      "exportFormat", "isCancelled", "param", "parameter", "refreshData", "runQuery",
      "saveWorksheet", "setCellValue", "thisViewsheet", "toList", "viewsheetAlias",
      "viewsheetPath", "viewsheetUser", "event", "OLD", "CHANGED", "ADDED", "DELETED");

   // the names a script sees before a table of the worksheet, and those of the language
   static final Set<String> SCOPE_NAMES = getScopeNames();

   private static Set<String> getScopeNames() {
      Set<String> names = new HashSet<>(VIEWSHEET_NAMES);
      Collections.addAll(
         names, WORKSHEET, VIEWSHEET, "pviewsheet", "_viewsheet", "thisParameter",
         // all assemblies
         "taskName", "background", "foreground", "alpha", "borderColors", "borders", "font",
         "format", "formatSpec", "alignment", "visible", "enabled", "size", "position",
         "scaledPosition", "scaledSize", "isActionVisible", "setActionVisible", "scheduleAction",
         "addAction", "attr",
         // freehand table
         "layoutInfo", "fillBlankWithZero", "sortOthersLast", "setHyperlink", "setPresenter",
         "setColumnWidth", "setColumnWidthAll", "setRowHeight", "cellFormat", "colFormat",
         "wrapping", "shrink", "title", "titleVisible", "tableStyle", "tipView", "tipAlpha",
         "flyoverViews", "flyOnClick", "tipOnClick", "keepRowHeightOnPrint", "value", "field",
         "row", "col", "table", "tablelens", "data", "highlighted", "dataConditions",
         // selections
         "query", "queries", "fields", "measure", "formula", "showText", "showBar", "dropdown",
         "singleSelection", "singleSelectionLevels", "selectFirstItemOnLoad", "selectedObjects",
         "sortType", "submitOnChange", "suppressBlank", "quickSwitchAllowed", "drillMember",
         "drillMembers", "expandAll", "minVisible", "maxVisible", "currentVisible", "tickVisible",
         "logScale", "upperInclusive", "composite", "length", "min", "max", "rangeMin", "rangeMax",
         "rangeType", "rangeSize", "maxRangeSize", "daySelection", "period", "yearView",
         "doubleCalendar", "weekFormat", "showCurrentSelection", "adhocEnabled", "empty",
         // date fields and rich titles
         "dateControl", "defaultQuickRange", "fiscalYearStartDay", "fiscalYearStartMonth",
         "quickRange", "quickRangeEntries", "quickRanges", "titleAltText", "titleCell", "titleRun",
         // viewsheet
         "updateTime", "viewsheetName", "refresh", "setInputSelectedObject", "currentBookmark",
         // language
         "arguments", "undefined", "NaN", "Infinity", "globalThis", "eval", "isNaN", "isFinite",
         "parseInt", "parseFloat", "encodeURI", "encodeURIComponent", "decodeURI",
         "decodeURIComponent", "escape", "unescape", "Array", "BigInt", "Boolean", "Date", "Error",
         "Function", "Intl", "JSON", "Map", "Math", "Number", "Object", "Promise", "Proxy",
         "RangeError", "Reflect", "RegExp", "Set", "String", "Symbol", "SyntaxError", "TypeError",
         "WeakMap", "WeakSet", "Java", "Packages", "java", "javax", "inetsoft", "CALC", "Chart",
         "StyleConstant", "StyleConstants", "XUtil", "print", "alert", "log");
      return Collections.unmodifiableSet(names);
   }
}
