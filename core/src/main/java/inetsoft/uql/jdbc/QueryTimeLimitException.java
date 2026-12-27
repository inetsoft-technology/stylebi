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

import java.sql.SQLException;
import java.sql.SQLTimeoutException;

/**
 * Marks a driver exception as the result of StyleBI's own query time limit. The driver usually
 * reports only a cancelled statement, the same as for any other cancel. The message, SQL state
 * and vendor code of the driver exception are kept.
 */
public class QueryTimeLimitException extends SQLTimeoutException {
   public QueryTimeLimitException(SQLException cause, int limitSeconds) {
      super(cause.getMessage(), cause.getSQLState(), cause.getErrorCode(), cause);
      this.limitSeconds = limitSeconds;
   }

   /**
    * The time limit the query exceeded, in seconds.
    */
   public int getLimitSeconds() {
      return limitSeconds;
   }

   private final int limitSeconds;
}
