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
package inetsoft.report.composition.execution;

import inetsoft.uql.asset.DataTableAssembly;
import inetsoft.uql.asset.EmbeddedTableAssembly;
import inetsoft.uql.asset.TableAssembly;

import java.util.Objects;

/**
 * Why the source of a query is not mergeable, for the Query Plan dialog. A query only records
 * it where it already decides that it is not mergeable; nothing reads it to decide anything.
 *
 * @param key        the message key of the check that failed, without the common.plan.why prefix.
 * @param suggestion the message key of the change to suggest, without the prefix, or null.
 * @param names      the tables named by the messages.
 */
record MergeReason(String key, String suggestion, String... names) {
   /**
    * A base table which cannot be merged into one query.
    *
    * @param type "join", "concat" or "mirror".
    */
   static MergeReason ofChild(String type, TableAssembly child) {
      return new MergeReason(
         type + (isDataInWorksheet(child) ? ".notInDatabase" : ".child"), null, child.getName());
   }

   /**
    * The base tables of a join or a concatenation which have no common source.
    *
    * @param type "join" or "concat".
    *
    * @return null if the tables do not tell why.
    */
   static MergeReason ofSources(TableAssembly[] tables, String type) {
      for(TableAssembly table : tables) {
         if(table.getSource() == null) {
            if(!isDataInWorksheet(table)) {
               return ofChild(type, table);
            }

            // "store it there" only makes sense if all the other tables are in one place
            String suggestion = isInOneSource(tables, table) ? type + ".store" : null;
            return new MergeReason(type + ".notInDatabase", suggestion, table.getName());
         }
      }

      for(int i = 1; i < tables.length; i++) {
         if(!Objects.equals(tables[0].getSource(), tables[i].getSource())) {
            return ofDataSources(type, tables[0], tables[i]);
         }
      }

      return null;
   }

   static MergeReason ofDataSources(String type, TableAssembly first, TableAssembly second) {
      return new MergeReason(
         type + ".dataSources", type + ".oneDataSource", first.getName(), second.getName());
   }

   private static boolean isDataInWorksheet(TableAssembly table) {
      return table instanceof EmbeddedTableAssembly || table instanceof DataTableAssembly;
   }

   private static boolean isInOneSource(TableAssembly[] tables, TableAssembly except) {
      String source = null;

      for(TableAssembly table : tables) {
         if(table == except) {
            continue;
         }

         if(table.getSource() == null || source != null && !source.equals(table.getSource())) {
            return false;
         }

         source = table.getSource();
      }

      return source != null;
   }
}
