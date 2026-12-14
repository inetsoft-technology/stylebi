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
package inetsoft.uql.gdata;

import com.google.api.services.sheets.v4.model.RowData;

/**
 * The one definition of a blank sheet row, shared by the read path
 * ({@link GDataRuntime#runQuery}) and the catalog's describe ({@link GDataCatalog}), so the two
 * cannot disagree about which row is the header.
 */
final class GDataRows {
   private GDataRows() {
   }

   /**
    * A row the read path skips: the Sheets API returns an empty {@code RowData} (no
    * {@code values}) for a row with nothing in it. A row that carries a {@code values} list, even
    * an empty one, is not blank here, exactly as in {@code runQuery}.
    */
   static boolean isBlank(RowData row) {
      return row == null || row.getValues() == null;
   }
}
