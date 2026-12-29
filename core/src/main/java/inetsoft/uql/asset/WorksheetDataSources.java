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
package inetsoft.uql.asset;

import inetsoft.uql.util.XSourceInfo;

import java.util.*;

/**
 * Finds the data sources that the assemblies of a worksheet are bound to.
 */
public final class WorksheetDataSources {
   private WorksheetDataSources() {
   }

   /**
    * Gets the data sources used by the assemblies of a worksheet. An assembly copied from another
    * worksheet by an auto-updated mirror is left out: it is copied again when the worksheet is
    * opened, so the data source it names here doesn't matter.
    *
    * @param ws the worksheet.
    *
    * @return the full name of each data source, with the names of the assemblies bound to it.
    */
   public static Map<String, List<String>> find(Worksheet ws) {
      Map<String, List<String>> used = new LinkedHashMap<>();

      for(Assembly assembly : ws.getAssemblies()) {
         if(assembly instanceof WSAssembly wsAssembly && wsAssembly.isOuter() &&
            !ws.isFrozenOuterAssembly(wsAssembly))
         {
            continue;
         }

         SourceInfo source = null;

         if(assembly instanceof BoundTableAssembly bound) {
            source = bound.getSourceInfo();
         }
         else if(assembly instanceof AttachedAssembly attached) {
            source = attached.getAttachedSource();
         }

         String dataSource = getDataSource(source);

         if(dataSource != null) {
            used.computeIfAbsent(dataSource, k -> new ArrayList<>()).add(assembly.getName());
         }
      }

      return used;
   }

   private static String getDataSource(SourceInfo source) {
      if(source == null) {
         return null;
      }

      int type = source.getType();

      // the prefix of another source type is empty or isn't a data source
      if(type != XSourceInfo.MODEL && type != XSourceInfo.PHYSICAL_TABLE &&
         type != XSourceInfo.CUBE && type != XSourceInfo.DATASOURCE)
      {
         return null;
      }

      String prefix = source.getPrefix();
      return prefix == null || prefix.isEmpty() ? null : prefix;
   }
}
