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

import java.util.List;

/**
 * What the Composer shows about a database table that was clicked in the asset tree.
 *
 * @param columns     the columns the user may see.
 * @param rowsStatus  whether there are sample rows, and if not, why.
 * @param headers     the column names of the rows.
 * @param rows        the sample rows, formatted as text.
 */
public record TablePreviewModel(String catalog, String schema, String tableType,
                                List<Column> columns, RowsStatus rowsStatus,
                                List<String> headers, List<List<String>> rows)
{
   public record Column(String name, String type) {
   }

   public enum RowsStatus {
      OK, NOT_PERMITTED, UNAVAILABLE
   }
}
