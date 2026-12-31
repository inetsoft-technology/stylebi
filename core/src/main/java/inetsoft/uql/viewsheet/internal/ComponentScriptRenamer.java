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
package inetsoft.uql.viewsheet.internal;

import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.script.ScriptCodeScanner;

import java.util.*;

/**
 * Rewrites the references to a viewsheet component in a script when the component is renamed.
 * Only references that resolve to the component are changed:
 * <ul>
 * <li>the bare identifier, {@code viewsheet.Name}, {@code this.Name} and the bracket forms</li>
 * <li>{@code parameter.Name} and {@code param.Name}, if the component is an input</li>
 * <li>a string that the script API treats as a component name</li>
 * <li>the variable {@code $(Name)} of an input, in code or in a string</li>
 * </ul>
 * Longer names, members of other objects, other strings, comments and regex literals are kept.
 */
public final class ComponentScriptRenamer {
   /**
    * Rename the references to a component in a script.
    *
    * @param oname  the old component name.
    * @param nname  the new component name.
    * @param script the script, may be null.
    * @param vs     the viewsheet of the script, used to find the type of the components. May be null.
    *
    * @return the renamed script.
    */
   public static String rename(String oname, String nname, String script, Viewsheet vs) {
      return rename(oname, nname, script, vs, false);
   }

   /**
    * Rename the references to a component in a script.
    *
    * @param tabScript true if this is the script of a tab, where a bare {@code selectedObject}
    *                  is the name of the selected child.
    *
    * @see #rename(String, String, String, Viewsheet)
    */
   public static String rename(String oname, String nname, String script, Viewsheet vs,
                               boolean tabScript)
   {
      if(script == null || script.isEmpty() || oname == null || nname == null ||
         oname.equals(nname))
      {
         return script;
      }

      return new ComponentScriptRenamer(oname, nname, script, vs, tabScript, false).rename();
   }

   /**
    * Rename the references to a component in a script where the new name alone means something
    * else. The component is then written as {@code viewsheet['Name']}.
    *
    * @see #rename(String, String, String, Viewsheet)
    */
   public static String renameQualified(String oname, String nname, String script, Viewsheet vs) {
      if(script == null || script.isEmpty() || oname == null || nname == null ||
         oname.equals(nname))
      {
         return script;
      }

      return new ComponentScriptRenamer(oname, nname, script, vs, false, true).rename();
   }

   private ComponentScriptRenamer(String oname, String nname, String script, Viewsheet vs,
                                  boolean tabScript, boolean qualified)
   {
      this.oname = oname;
      this.nname = nname;
      this.script = script;
      this.vs = vs;
      this.tabScript = tabScript;
      this.qualified = qualified;

      // $(Name) is substituted as it is written, so the name stays verbatim even if it isn't an
      // identifier. It is held aside so the rules for script references don't apply to it.
      if(isInput()) {
         this.script = script.replace("$(" + oname + ")", VARIABLE);
      }

      this.tokens = tokenize(this.script);
   }

   private String rename() {
      final boolean identifier = isIdentifier(oname);

      for(int i = 0; i < tokens.size(); i++) {
         Token token = tokens.get(i);

         if(!token.text.equals(oname)) {
            continue;
         }

         if(token.string) {
            if(isThisKey(i)) {
               int receiver = is(i - 2, "?.") ? i - 3 : i - 2;
               replace(tokens.get(receiver).start, tokens.get(i + 1).end, qualifiedName());
            }
            else if(isComponentName(i)) {
               replace(token.start + 1, token.end - 1, escape(nname, script.charAt(token.start)));
            }
         }
         else if(identifier) {
            renameIdentifier(i);
         }
      }

      return result.append(script, copied, script.length()).toString()
         .replace(VARIABLE, "$(" + nname + ")");
   }

   private void renameIdentifier(int i) {
      Token token = tokens.get(i);
      final boolean valid = isIdentifier(nname);
      final String key = "['" + escape(nname, '\'') + "']";

      if(isMember(i)) {
         if(!isKeyReceiver(i - 2)) {
            return;
         }

         if(qualified && is(i - 2, "this")) {
            replace(tokens.get(i - 2).start, token.end, qualifiedName());
         }
         else if(valid) {
            replace(token.start, token.end, nname);
         }
         else {
            replace(tokens.get(i - 1).start, token.end, (is(i - 1, "?.") ? "?." : "") + key);
         }
      }
      // {Name: value} is a property name, not a reference
      else if(!(is(i - 1, "{", ",") && is(i + 1, ":"))) {
         // the $(Name) of something that is not an input
         boolean variable = is(i - 1, "(") && is(i - 2, "$");
         replace(token.start, token.end,
                 valid && (!qualified || variable) ? nname : qualifiedName());
      }
   }

   private String qualifiedName() {
      return "viewsheet['" + escape(nname, '\'') + "']";
   }

   /**
    * Check if the string at i is the key of this['Name'] and the name has to be qualified.
    */
   private boolean isThisKey(int i) {
      int receiver = is(i - 2, "?.") ? i - 3 : i - 2;
      return qualified && is(i - 1, "[") && is(i + 1, "]") && is(receiver, "this") &&
         !isMember(receiver);
   }

   private void replace(int start, int end, String text) {
      result.append(script, copied, start).append(text);
      copied = end;
   }

   /**
    * Check if the string at i is used as the name of the component.
    */
   private boolean isComponentName(int i) {
      // a bracket key, viewsheet['Name']
      if(is(i - 1, "[") && is(i + 1, "]")) {
         int receiver = is(i - 2, "?.") ? i - 3 : i - 2;

         if(isKeyReceiver(receiver)) {
            return true;
         }

         // a key of some other object, otherwise it is an array literal
         if(isName(receiver) || is(receiver, ")", "]")) {
            return false;
         }
      }

      if(is(i - 1, "(") && is(i - 2, "setInputSelectedObject") &&
         (!isMember(i - 2) || isOwnObject(i - 4)))
      {
         return true;
      }

      return isComponentPropertyValue(i) || isEventName(i) || isComponentNameCase(i);
   }

   /**
    * Check if the string at i is assigned or compared to a property that holds a component name.
    */
   private boolean isComponentPropertyValue(int i) {
      if(is(i - 1, ASSIGN_OR_COMPARE) && isNameProperty(i - 2) ||
         is(i + 1, COMPARE) && isNameProperty(chainEnd(i + 2)))
      {
         return true;
      }

      // flyoverViews = ['Name', ...]
      int bracket = openBracket(i);

      if(bracket >= 0 && is(bracket - 1, ASSIGN_OR_COMPARE) && is(bracket - 2, "flyoverViews")) {
         return true;
      }

      // tipView = condition ? 'Name' : ''
      if(is(i - 1, "?", ":")) {
         for(int j = i - 2; j >= 0 && !is(j, ";", "{", "}", ","); j--) {
            if(is(j, "=")) {
               return isNameProperty(j - 1);
            }
         }
      }

      return false;
   }

   private boolean isNameProperty(int i) {
      return is(i, "tipView", "popComponent", "flyoverViews") ||
         is(i, "selectedObject") && isTabProperty(i);
   }

   /**
    * Check if the property at i belongs to a tab. Other components use selectedObject for data.
    */
   private boolean isTabProperty(int i) {
      if(!isMember(i)) {
         return tabScript;
      }

      int receiver = i - 2;

      if(is(receiver, "this") && !isMember(receiver)) {
         return tabScript;
      }

      if(isName(receiver) && (!isMember(receiver) || isOwnObject(receiver - 2))) {
         return isTab(tokens.get(receiver).text);
      }

      // viewsheet['Tab1'].selectedObject
      return is(receiver, "]") && isString(receiver - 1) && is(receiver - 2, "[") &&
         isOwnObject(receiver - 3) && isTab(tokens.get(receiver - 1).text);
   }

   /**
    * Check if the string at i is compared with event.name, the name of the source component.
    */
   private boolean isEventName(int i) {
      return is(i - 1, COMPARE) && isEventNameProperty(i - 2) ||
         is(i + 1, COMPARE) && isEventNameProperty(chainEnd(i + 2));
   }

   private boolean isEventNameProperty(int i) {
      return is(i, "name") && is(i - 1, ".", "?.") && is(i - 2, "event") && !isMember(i - 2);
   }

   /**
    * Check if the string at i is a case of a switch on a component name.
    */
   private boolean isComponentNameCase(int i) {
      if(!is(i - 1, "case")) {
         return false;
      }

      int depth = 0;

      for(i -= 2; i >= 0; i--) {
         if(is(i, "}")) {
            depth++;
         }
         else if(is(i, "{") && depth-- == 0) {
            // switch ( subject ) {
            return is(i - 1, ")") && is(openParenthesis(i - 1) - 1, "switch") &&
               (isEventNameProperty(i - 2) || isNameProperty(i - 2));
         }
      }

      return false;
   }

   /**
    * Get the '(' that matches the ')' at i, or -1.
    */
   private int openParenthesis(int i) {
      int depth = 0;

      for(int j = i - 1; j >= 0; j--) {
         if(is(j, ")")) {
            depth++;
         }
         else if(is(j, "(") && depth-- == 0) {
            return j;
         }
      }

      return -1;
   }

   /**
    * Get the last token of the property chain starting at i, or -1 if there is none.
    */
   private int chainEnd(int i) {
      if(!isName(i)) {
         return -1;
      }

      while(true) {
         if(is(i + 1, ".", "?.") && isName(i + 2)) {
            i += 2;
         }
         else if(is(i + 1, "[") && isString(i + 2) && is(i + 3, "]")) {
            i += 3;
         }
         else {
            return i;
         }
      }
   }

   /**
    * Get the '[' of the array or member access that directly contains the token at i, or -1.
    */
   private int openBracket(int i) {
      int depth = 0;

      for(int j = i - 1; j >= 0 && !is(j, ";", "{", "}"); j--) {
         if(is(j, "]")) {
            depth++;
         }
         else if(is(j, "[") && depth-- == 0) {
            return j;
         }
      }

      return -1;
   }

   /**
    * Check if a property of the object at i can be the renamed component.
    */
   private boolean isKeyReceiver(int i) {
      if(isOwnObject(i)) {
         return true;
      }

      // the value of an input is a parameter named after it
      return is(i, "parameter", "param") && (!isMember(i) || isOwnObject(i - 2)) && isInput();
   }

   /**
    * Check if the token at i is an object whose properties are the components of this viewsheet.
    */
   private boolean isOwnObject(int i) {
      return is(i, "viewsheet", "this", "thisViewsheet") && !isMember(i);
   }

   private boolean isMember(int i) {
      return is(i - 1, ".", "?.");
   }

   private boolean isInput() {
      return getAssembly(oname) instanceof InputVSAssembly;
   }

   private boolean isTab(String name) {
      return getAssembly(name) instanceof TabVSAssembly;
   }

   private Assembly getAssembly(String name) {
      if(vs == null) {
         return null;
      }

      // the component may already have its new name
      Assembly assembly = name.equals(oname) ? vs.getAssembly(nname) : null;
      return assembly != null ? assembly : vs.getAssembly(name);
   }

   private boolean is(int i, String... texts) {
      if(i < 0 || i >= tokens.size() || tokens.get(i).string) {
         return false;
      }

      for(String text : texts) {
         if(tokens.get(i).text.equals(text)) {
            return true;
         }
      }

      return false;
   }

   private boolean isString(int i) {
      return i >= 0 && i < tokens.size() && tokens.get(i).string;
   }

   private boolean isName(int i) {
      return i >= 0 && i < tokens.size() && !tokens.get(i).string &&
         isIdentifier(tokens.get(i).text);
   }

   private static boolean isIdentifier(String name) {
      return !name.isEmpty() && Character.isJavaIdentifierStart(name.charAt(0)) &&
         name.chars().allMatch(Character::isJavaIdentifierPart) && !RESERVED.contains(name);
   }

   private static String escape(String name, char quote) {
      String escaped = name.replace("\\", "\\\\").replace(String.valueOf(quote), "\\" + quote);
      return quote == '`' ? escaped.replace("${", "\\${") : escaped;
   }

   /**
    * Split a script into identifiers, operators and string literals. Spaces, comments, regex
    * literals and the text of templates with substitutions are left out.
    */
   private static List<Token> tokenize(String script) {
      final int n = script.length();
      final boolean[] code = new boolean[n];
      final List<int[]> literals = new ArrayList<>();
      ScriptCodeScanner.scan(script, code, new int[n], literals);

      final List<Token> tokens = new ArrayList<>();
      int literal = 0;
      int i = 0;

      while(i < n) {
         if(literal < literals.size() && literals.get(literal)[0] == i) {
            final int end = literals.get(literal++)[1];
            final String value = script.substring(i + 1, end - 1).replaceAll("\\\\(.)", "$1");
            tokens.add(new Token(value, i, end, true));
            i = end;
            continue;
         }

         if(!code[i] || Character.isWhitespace(script.charAt(i))) {
            i++;
            continue;
         }

         int end = i + 1;

         if(Character.isJavaIdentifierPart(script.charAt(i))) {
            while(end < n && code[end] && Character.isJavaIdentifierPart(script.charAt(end))) {
               end++;
            }
         }
         else {
            for(String operator : OPERATORS) {
               if(script.startsWith(operator, i)) {
                  end = i + operator.length();
                  break;
               }
            }
         }

         tokens.add(new Token(script.substring(i, end), i, end, false));
         i = end;
      }

      return tokens;
   }

   private record Token(String text, int start, int end, boolean string) {
   }

   private static final String VARIABLE = "$$renamedVariable$$";
   private static final String[] COMPARE = { "==", "===", "!=", "!==" };
   private static final String[] ASSIGN_OR_COMPARE = { "=", "==", "===", "!=", "!==" };
   // longer operators first, so that a part of one is not read as '=', '.' or '?'
   private static final String[] OPERATORS = {
      "...", "===", "!==", "?.", "??", "==", "!=", "<=", ">=", "=>", "+=", "-=", "*=", "/=", "%=",
      "&=", "|=", "^=", "&&", "||"
   };
   private static final Set<String> RESERVED = Set.of(
      "await", "break", "case", "catch", "class", "const", "continue", "debugger", "default",
      "delete", "do", "else", "enum", "export", "extends", "false", "finally", "for", "function",
      "if", "import", "in", "instanceof", "new", "null", "return", "super", "switch", "this",
      "throw", "true", "try", "typeof", "var", "void", "while", "with", "yield");

   private final String oname;
   private final String nname;
   private String script;
   private final Viewsheet vs;
   private final boolean tabScript;
   private final boolean qualified;
   private final List<Token> tokens;
   private final StringBuilder result = new StringBuilder();
   private int copied = 0;
}
