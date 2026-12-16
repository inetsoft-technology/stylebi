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

import inetsoft.uql.util.XUtil;
import inetsoft.util.Tool;

import java.util.HashSet;
import java.util.Set;

/**
 * Helper class of UniformSQL. This class generates SQL statements
 * for a MySQL database.
 *
 * @author  InetSoft Technology
 * @since   6.0
 */
public class MySQLHelper extends SQLHelper {
   /**
    * Get the sql helper type.
    * @return the sql helper type.
    */
   @Override
   public String getSQLHelperType() {
      return "mysql";
   }

   /**
    * Bug #83008: MySQL and MariaDB keep one more (truncated) digit of a DECIMAL division inside
    * a WHERE than the SELECT list shows (CAST(id AS DECIMAL(12,4)) / 3 is 0.33333333 in the
    * select list and 0.333333333 in a condition), so the double of the cell never equals it.
    */
   @Override
   public boolean isCastToDoubleSupported() {
      return true;
   }

   /**
    * The plain comparison is kept as an OR branch, see
    * {@link SQLHelper#isCastToDoubleAlongsidePlain()}.
    */
   @Override
   public boolean isCastToDoubleAlongsidePlain() {
      return true;
   }

   /**
    * Write an expression as the double of its text: the text of a DECIMAL is rounded to the
    * declared scale as in the select list, and "+ 0e0" turns it into a double on every version
    * (CAST(x AS DOUBLE) is a syntax error before MySQL 8.0.17).
    */
   @Override
   protected String castToDoubleSql(String str) {
      return "(CAST(" + str + " AS CHAR)+0e0)";
   }

   /**
    * Check if a word is a keyword.
    * @param word the specified keyword.
    * @return <tt>true</tt> is a keyword, <tt>false</tt> otherwise.
    */
   @Override
   public boolean isKeyword(String word) {
      return super.isKeyword(word) || keywords.contains(word) ||
         (XUtil.isQualifiedName(word) && Tool.containsCJK(word));
   }

   /**
    * Get the quote.
    * @return the quote.
    */
   @Override
   public String getQuote() {
      return "`";
   }

   /**
    * MySQL/MariaDB treat backslash as a string-literal escape character in
    * their default sql_mode.
    */
   @Override
   public boolean isBackslashEscapeChar() {
      return true;
   }

   /**
    * Check if requires alias in having for an expression.
    */
   @Override
   protected boolean requiresAliasInHaving() {
      return true;
   }

   /**
    * Check if supports an operation.
    * @param op the specified operation.
    * @param info the advanced information.
    * @return <tt>true</tt> if supports, <tt>false</tt> otherwise.
    */
   @Override
   public boolean supportsOperation(String op, String info) {
      if(WINDOW_FUNCTION.equals(op)) {
         JDBCDataSource wdx = uniformSql == null ? null : uniformSql.getDataSource();
         String wver = wdx == null ? null : wdx.getProductVersion();

         if(wver == null) {
            return super.supportsOperation(op, info);   // can't prove too old -> permissive
         }

         // MariaDB reports via the MySQL protocol as "5.5.5-10.x.y-MariaDB"; strip the fake
         // 5.5.5- prefix so we read the real major (10), not 5.
         String v = wver.startsWith("5.5.5-") ? wver.substring(6) : wver;

         try {
            int major = Integer.parseInt(v.split("\\.")[0]);
            // MySQL >= 8 and MariaDB >= 10 support window functions.
            return major >= 8;
         }
         catch(Exception ex) {
            return super.supportsOperation(op, info);   // unparseable -> permissive
         }
      }

      if(MAXROWS.equals(op) && WHERE_SUBQUERY.equals(info)) {
         return false;
      }

      if(!CONCATENATION_TABLE.equals(op) || !UNION_TABLE.equals(info)) {
         return super.supportsOperation(op, info);
      }

      JDBCDataSource dx = uniformSql == null ?
         null : uniformSql.getDataSource();
      String version = dx == null ? null : dx.getProductVersion();

      if(version == null) {
         return super.supportsOperation(op, info);
      }

      try {
         float val  = Float.parseFloat(version);
         return val > 4.1;
      }
      catch(Exception ex) {
         // ignore it
      }

      return super.supportsOperation(op, info);
   }

   /**
    * MySQL >= 8 (and MariaDB >= 10, via the version gate on {@link #WINDOW_FUNCTION} above)
    * supports RANGE frames with a numeric or date/time (INTERVAL) value offset, e.g.
    * {@code RANGE BETWEEN INTERVAL 7 DAY PRECEDING AND CURRENT ROW}. The GROUPS frame unit is
    * parsed but not implemented by MySQL; left denied here (falls back to the correct
    * in-memory engine).
    */
   @Override
   public boolean supportsWindowFrame(String mode, boolean hasValueOffset, boolean dateOffset) {
      if(!supportsOperation(WINDOW_FUNCTION)) {
         return false;
      }

      if("RANGE".equals(mode)) {
         return true;   // peer, numeric value, and date INTERVAL offsets all supported
      }

      return super.supportsWindowFrame(mode, hasValueOffset, dateOffset);   // ROWS true, GROUPS false
   }

   /**
    * MySQL's interval literal has no surrounding quotes: {@code INTERVAL 7 DAY}. MySQL happens
    * to support QUARTER natively, but quarter/week are still normalized to month/day first
    * (see {@link SQLHelper#normalizeFrameInterval}) to keep rendering uniform across dialects.
    */
   @Override
   public String formatWindowFrameInterval(int offset, String unit) {
      Object[] normalized = normalizeFrameInterval(offset, unit);
      return "INTERVAL " + normalized[0] + " " + ((String) normalized[1]).toUpperCase();
   }

   /**
    * Get a sql string for replacing the table name so a row limit is added
    * to restrict the number of rows from the table.
    */
   @Override
   protected String getTableWithLimit(String tbl, int maxrows) {
      StringBuilder buffer = new StringBuilder();
      buffer.append("select * from ");
      buffer.append(getQuotedTableName(tbl));
      buffer.append(" limit ");
      buffer.append(maxrows);
      return buffer.toString();
   }

   /**
    * Create a query that limits the output to the specified number of rows.
    */
   @Override
   protected String generateMaxRowsClause(String sql, int maxrows) {
      // Bug #58830, if it's a mariadb query then don't add the limit clause
      // to subqueries unless it's explicitly set by a user
      if(isMariaDB() && uniformSql != null && uniformSql.isSubQuery() &&
         Boolean.FALSE.equals(uniformSql.getHint(UniformSQL.HINT_USER_MAXROWS, false)))
      {
         return sql;
      }

      StringBuilder buffer = new StringBuilder();
      buffer.append("select * from (");
      buffer.append(sql);
      buffer.append(") inner");
      buffer.append(System.currentTimeMillis());
      buffer.append(" limit ");
      buffer.append(maxrows);
      return buffer.toString();
   }

   @Override
   public boolean isApplyMaxRowsToTopLevel() {
      // add limit to top level query since we remove it from subqueries whenever possible
      return isMariaDB();
   }

   private boolean isMariaDB() {
      JDBCDataSource dx = uniformSql.getDataSource();
      return dx != null && "org.mariadb.jdbc.Driver".equalsIgnoreCase(dx.getDriver());
   }

   private static Set keywords = new HashSet(); // keywords

   static {
      keywords.add("analyze");
      keywords.add("asensitive");
      keywords.add("before");
      keywords.add("bigint");
      keywords.add("binary");
      keywords.add("blob");
      keywords.add("call");
      keywords.add("change");
      keywords.add("condition");
      keywords.add("database");
      keywords.add("databases");
      keywords.add("day_hour");
      keywords.add("day_microsecond");
      keywords.add("day_minute");
      keywords.add("day_second");
      keywords.add("delayed");
      keywords.add("deterministic");
      keywords.add("distinctrow");
      keywords.add("div");
      keywords.add("dual");
      keywords.add("each");
      keywords.add("elseif");
      keywords.add("enclosed");
      keywords.add("escaped");
      keywords.add("exit");
      keywords.add("explain");
      keywords.add("float4");
      keywords.add("float8");
      keywords.add("force");
      keywords.add("fulltext");
      keywords.add("high_priority");
      keywords.add("hour_microsecond");
      keywords.add("hour_minute");
      keywords.add("hour_second");
      keywords.add("if");
      keywords.add("ignore");
      keywords.add("infile");
      keywords.add("inout");
      keywords.add("int1");
      keywords.add("int2");
      keywords.add("int3");
      keywords.add("int4");
      keywords.add("int8");
      keywords.add("iterate");
      keywords.add("keys");
      keywords.add("kill");
      keywords.add("label");
      keywords.add("leave");
      keywords.add("limit");
      keywords.add("lines");
      keywords.add("load");
      keywords.add("localtime");
      keywords.add("localtimestamp");
      keywords.add("lock");
      keywords.add("long");
      keywords.add("longblob");
      keywords.add("longtext");
      keywords.add("loop");
      keywords.add("low_priority");
      keywords.add("mediumblob");
      keywords.add("mediumint");
      keywords.add("mediumtext");
      keywords.add("middleint");
      keywords.add("minute_microsecond");
      keywords.add("minute_second");
      keywords.add("mod");
      keywords.add("modifies");
      keywords.add("no_write_to_binlog");
      keywords.add("optimize");
      keywords.add("optionally");
      keywords.add("out");
      keywords.add("outfile");
      keywords.add("purge");
      keywords.add("raid0");
      keywords.add("range");
      keywords.add("reads");
      keywords.add("regexp");
      keywords.add("release");
      keywords.add("rename");
      keywords.add("repeat");
      keywords.add("replace");
      keywords.add("require");
      keywords.add("return");
      keywords.add("rlike");
      keywords.add("schemas");
      keywords.add("second_microsecond");
      keywords.add("sensitive");
      keywords.add("separator");
      keywords.add("show");
      keywords.add("soname");
      keywords.add("spatial");
      keywords.add("specific");
      keywords.add("sql_big_result");
      keywords.add("sql_calc_found_rows");
      keywords.add("sql_small_result");
      keywords.add("sqlexception");
      keywords.add("ssl");
      keywords.add("starting");
      keywords.add("straight_join");
      keywords.add("terminated");
      keywords.add("tinyblob");
      keywords.add("tinyint");
      keywords.add("tinytext");
      keywords.add("trigger");
      keywords.add("undo");
      keywords.add("unlock");
      keywords.add("unsigned");
      keywords.add("upgrade");
      keywords.add("use");
      keywords.add("utc_date");
      keywords.add("utc_time");
      keywords.add("utc_timestamp");
      keywords.add("varbinary");
      keywords.add("varcharacter");
      keywords.add("while");
      keywords.add("x509");
      keywords.add("xor");
      keywords.add("year_month");
      keywords.add("zerofill");
      keywords.add("cume_dist");
      keywords.add("empty");
      keywords.add("first_value");
      keywords.add("grouping");
      keywords.add("groups");
      keywords.add("json_table");
      keywords.add("lag");
      keywords.add("dense_rank");
      keywords.add("last_value");
      keywords.add("lead");
      keywords.add("nth_value");
      keywords.add("ntile");
      keywords.add("over");
      keywords.add("percent_rank");
      keywords.add("rank");
      keywords.add("recursive");
      keywords.add("rank");
      keywords.add("row_number");
      keywords.add("system");
      keywords.add("window");
   }

   /**
    * Match contains / starting with values literally with {@code LIKE ... ESCAPE '!'}.
    */
   @Override
   public Character getLikeEscapeChar() {
      return '!';
   }
}
