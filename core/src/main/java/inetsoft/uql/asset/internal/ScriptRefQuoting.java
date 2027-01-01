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
package inetsoft.uql.asset.internal;

/**
 * Writes a renamed column name back into script text so that the script stays valid
 * JavaScript (Bug #86280).
 *
 * <p>The author's quote is kept when the new name does not contain it, so the output for a
 * plain name is byte-identical to the old rename output. A name that contains the author's
 * quote gets the other quote ({@code field['amount']} renamed to {@code Customer's Total}
 * becomes {@code field["Customer's Total"]}, as the formula editor writes it). A dot reference
 * whose new name is not an identifier becomes the bracket form.</p>
 *
 * <p>No backslash escapes are written: the product's other readers of expression text
 * ({@code ExpressionRef} attribute discovery, the SQL push-down in {@code PreAssetQuery}) do not
 * unescape. A name that contains both quote characters keeps the author's quote, as before.</p>
 *
 * <p>This is for script text only. A SQL-mode expression is parsed by {@code PreAssetQuery},
 * which recognizes only {@code field['...']}, so callers keep the old output for it.</p>
 */
public final class ScriptRefQuoting {
   private ScriptRefQuoting() {
   }

   /**
    * The quote character to put around {@code name} in a bracket member read:
    * {@code preferred} unless the name contains it and does not contain the other quote.
    */
   public static char quoteFor(String name, char preferred) {
      char other = preferred == '\'' ? '"' : '\'';

      if(name.indexOf(preferred) >= 0 && name.indexOf(other) < 0) {
         return other;
      }

      return preferred;
   }

   /**
    * The bracket member read of {@code name}, e.g. {@code ['Total']} or
    * {@code ["Customer's Total"]}.
    */
   public static String bracket(String name, char preferred) {
      char quote = quoteFor(name, preferred);
      return "[" + quote + name + quote + "]";
   }

   /**
    * True if {@code name} can be written after a dot ({@code field.name}).
    */
   public static boolean isIdentifier(String name) {
      if(name == null || name.isEmpty() || !Character.isJavaIdentifierStart(name.charAt(0))) {
         return false;
      }

      for(int i = 1; i < name.length(); i++) {
         if(!Character.isJavaIdentifierPart(name.charAt(i))) {
            return false;
         }
      }

      return true;
   }

   /**
    * Appends the ref {@code token} renamed to {@code nname} to {@code sb}, which holds the
    * script text written so far.
    *
    * @param token the ref token being renamed.
    * @param pref  the parent ref of the token, as given by {@link ScriptIterator}.
    * @param nname the new name.
    * @param sql   true if the script is a SQL-mode expression: the token is written with its
    *              original quote, as before, because the SQL push-down only reads
    *              {@code field['...']}.
    */
   public static void appendRenamedRef(StringBuilder sb, ScriptIterator.Token token,
                                       ScriptIterator.Token pref, String nname, boolean sql)
   {
      if(sql || nname == null) {
         sb.append(new ScriptIterator.Token(token.type, nname, token.length));
      }
      else if(token.type == ScriptIterator.Token.SINGLE_REF) {
         sb.append(bracket(nname, '\''));
      }
      else if(token.type == ScriptIterator.Token.DOUBLE_REF) {
         sb.append(bracket(nname, '"'));
      }
      else if(token.type == ScriptIterator.Token.NORMAL_REF && pref != null &&
         !isIdentifier(nname) && removeTrailingDot(sb))
      {
         // x.old -> x['new name']
         sb.append(bracket(nname, '\''));
      }
      else {
         sb.append(nname);
      }
   }

   /**
    * Removes the member dot (and any blanks after it) at the end of {@code sb}.
    *
    * @return true if a dot was removed.
    */
   private static boolean removeTrailingDot(StringBuilder sb) {
      int i = sb.length() - 1;

      while(i >= 0 && sb.charAt(i) <= ' ') {
         i--;
      }

      if(i < 0 || sb.charAt(i) != '.') {
         return false;
      }

      sb.setLength(i);
      return true;
   }
}
