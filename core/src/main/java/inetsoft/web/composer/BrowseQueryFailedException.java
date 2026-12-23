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
package inetsoft.web.composer;

/**
 * The query behind a column browse failed, so the column has no values to list. The message is
 * fixed: the underlying cause can carry the query text and the data source address, and is
 * only logged on the server.
 *
 * @see BrowseDataController#setFailOnFailedQuery(boolean)
 */
public class BrowseQueryFailedException extends RuntimeException {
   public BrowseQueryFailedException() {
      super("The column's values could not be read from the data source.");
   }
}
