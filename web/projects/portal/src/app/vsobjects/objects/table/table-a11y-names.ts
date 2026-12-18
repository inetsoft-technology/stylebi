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

import { Tool } from "../../../../../../shared/util/tool";

/**
 * Modern look only (#84551). In a crosstab a row header and a column header can carry the same
 * text ("2022" as a year in the rows and in the columns), so the name of their controls would not
 * tell them apart. The name keeps "<verb> <text>" first and adds the field the header belongs to,
 * or "row" / "column" when the field adds nothing. A plain table has no row headers and keeps the
 * short name.
 */
export function controlName(plain: string, withWhere: string,
                            table: { headerRowCount?: number, headerColCount?: number },
                            cell: { field?: string, row?: number, col?: number },
                            text: string): string
{
   if((table?.headerColCount || 0) <= 0) {
      return Tool.formatCatalogString(plain, [text]);
   }

   const field = String(cell?.field ?? "").trim();
   const rowHeader = cell.col < table.headerColCount && cell.row >= (table.headerRowCount || 0);
   const where = field && field !== text ? field :
      rowHeader ? Tool.formatCatalogString("_#(js:row)", []) :
         Tool.formatCatalogString("_#(js:column)", []);

   return Tool.formatCatalogString(withWhere, [text, where]);
}
