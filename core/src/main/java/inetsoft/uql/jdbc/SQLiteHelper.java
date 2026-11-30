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


package inetsoft.uql.jdbc;

/**
 * SQL helper for SQLite. It keeps the type of the default helper, so the rest of the default
 * configuration is unchanged.
 */
public class SQLiteHelper extends SQLHelper {
   /**
    * SQLite has no <tt>op ANY (select ...)</tt> (Bug #82567), a comparison with a sub query is
    * evaluated in memory.
    */
   @Override
   public boolean supportsOperation(String op, String info) {
      if(CONDITION_SUBQUERY_ANY.equals(op)) {
         return false;
      }

      return super.supportsOperation(op, info);
   }
}
