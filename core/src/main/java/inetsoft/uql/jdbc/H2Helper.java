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
package inetsoft.uql.jdbc;

import java.util.HashSet;
import java.util.Set;

/**
 * @author  InetSoft Technology
 * @since   12.2
 */
public class H2Helper extends SQLHelper {
   /**
    * Check if the default LIKE of this database product is case sensitive. This is
    * per product, not per database: a case-insensitive collation or column type
    * (e.g. H2 IGNORECASE/varchar_ignorecase, Oracle NLS_COMP/NLS_SORT, PostgreSQL
    * citext) can make a particular database behave differently.
    *
    * @return TRUE if LIKE is case sensitive by default.
    */
   @Override
   public Boolean getLikeCaseSensitivity() {
      return Boolean.TRUE;
   }

   @Override
   public String getSQLHelperType() {
      return "h2";
   }

   /**
    * Bug #83008: H2 compares a Double with a decimal expression in decimal space.
    */
   @Override
   public boolean isCastToDoubleSupported() {
      return true;
   }

   /**
    * Write an expression as a double, so that it is compared in double space.
    */
   @Override
   protected String castToDoubleSql(String str) {
      return "CAST(" + str + " AS DOUBLE PRECISION)";
   }

   /**
    * Create a query that limits the output to the specified number of rows.
    */
   @Override
   protected String generateMaxRowsClause(String sql, int maxrows) {
      StringBuilder buffer = new StringBuilder();
      buffer.append("select * from (");
      buffer.append(sql);
      buffer.append(") inner");
      buffer.append(System.currentTimeMillis());
      buffer.append(" limit ");
      buffer.append(maxrows);
      return buffer.toString();
   }

   /**
    * Check if a word is a keyword.
    * @param word the specified keyword.
    * @return <tt>true</tt> is a keyword, <tt>false</tt> otherwise.
    */
   @Override
   public boolean isKeyword(String word) {
      return super.isKeyword(word) || keywords.contains(word);
   }

   private static Set keywords = new HashSet();

   static {
      keywords.add("top");
   }

   /**
    * Match contains / starting with values literally with {@code LIKE ... ESCAPE '!'}.
    */
   @Override
   public Character getLikeEscapeChar() {
      return '!';
   }
}
