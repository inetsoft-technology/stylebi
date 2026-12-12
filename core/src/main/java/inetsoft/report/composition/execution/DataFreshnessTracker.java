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

import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.web.viewsheet.command.SetDataFreshnessCommand;

import java.util.*;

/**
 * Works out which fetch time the viewer shows (bug #83868) and decides when it is sent: only
 * when the oldest time or the MV flag changes.
 */
public final class DataFreshnessTracker {
   /**
    * The fetch record of one table: when its data was fetched, and whether it came from a
    * materialized view (then the time is the MV creation time).
    */
   public record Fetch(long time, boolean mv) {
   }

   /**
    * Computes the command for the fetches of the tables on screen.
    *
    * @return the command, or null when there is no fetch.
    */
   public static SetDataFreshnessCommand compute(Collection<Fetch> fetches) {
      if(fetches == null || fetches.isEmpty()) {
         return null;
      }

      long oldest = Long.MAX_VALUE;
      long mvOldest = Long.MAX_VALUE;
      boolean allMv = true;

      for(Fetch fetch : fetches) {
         oldest = Math.min(oldest, fetch.time());

         if(fetch.mv()) {
            mvOldest = Math.min(mvOldest, fetch.time());
         }
         else {
            allMv = false;
         }
      }

      return new SetDataFreshnessCommand(oldest, allMv, allMv ? mvOldest : null);
   }

   /**
    * Collects the fetch records of the tables behind the assemblies on screen: the visible
    * assemblies of the viewsheet itself (not of embedded viewsheets, not those in an inactive
    * tab), their source tables and the worksheet tables those depend on.
    */
   public static List<Fetch> collect(Viewsheet vs, AssetQuerySandbox wbox) {
      List<Fetch> list = new ArrayList<>();

      if(vs == null || wbox == null) {
         return list;
      }

      Worksheet ws = wbox.getWorksheet();
      Set<String> names = new LinkedHashSet<>();
      Set<Fetch> fetches = new LinkedHashSet<>();

      for(Assembly obj : vs.getAssemblies()) {
         if(!(obj instanceof VSAssembly assembly) ||
            !vs.isVisible(assembly, Viewsheet.SHEET_RUNTIME_MODE) ||
            !VSUtil.isVisibleInTab(assembly, vs, true))
         {
            continue;
         }

         // the data the assembly itself was given, found whatever its table is called
         Fetch own = wbox.getAssemblyFetchRecord(assembly.getName());

         if(own != null) {
            fetches.add(own);
         }

         String table = assembly.getTableName();

         if(table != null && !table.isEmpty()) {
            addTables(ws, table, names);
         }
      }

      for(String name : names) {
         Fetch fetch = wbox.getFetchRecord(name);

         if(fetch != null) {
            fetches.add(fetch);
         }
      }

      list.addAll(fetches);
      return list;
   }

   private static void addTables(Worksheet ws, String table, Set<String> names) {
      if(!names.add(table) || ws == null) {
         return;
      }

      Assembly assembly = ws.getAssembly(table);

      if(assembly == null) {
         return;
      }

      for(AssemblyRef ref : ws.getDependeds(assembly.getAssemblyEntry())) {
         addTables(ws, ref.getEntry().getName(), names);
      }
   }

   /**
    * Computes the command and returns it only if it differs from the last one returned.
    *
    * @return the command to send, or null when nothing changed or there is no time.
    */
   public synchronized SetDataFreshnessCommand update(Collection<Fetch> fetches) {
      SetDataFreshnessCommand command = compute(fetches);

      if(command == null) {
         return null;
      }

      if(sent != null && Objects.equals(sent.getOldestFetchTime(), command.getOldestFetchTime()) &&
         sent.isMvBacked() == command.isMvBacked() &&
         Objects.equals(sent.getMvTime(), command.getMvTime()))
      {
         return null;
      }

      sent = command;
      return command;
   }

   private SetDataFreshnessCommand sent;
}
