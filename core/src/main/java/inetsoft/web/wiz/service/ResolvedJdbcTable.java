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

package inetsoft.web.wiz.service;

import inetsoft.uql.XNode;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.jdbc.JDBCDataSource;

/**
 * A physical JDBC table located from its annotated coordinates: the data source, the table entry the
 * raw-data export would use, and the metadata node whose children are the table's columns.
 */
public record ResolvedJdbcTable(JDBCDataSource dataSource, AssetEntry entry, XNode tableNode) {
   /** The column node named exactly {@code name}, or null. */
   public XNode findColumn(String name) {
      for(int i = 0; i < tableNode.getChildCount(); i++) {
         XNode column = tableNode.getChild(i);

         if(column != null && name.equals(column.getName())) {
            return column;
         }
      }

      return null;
   }
}
