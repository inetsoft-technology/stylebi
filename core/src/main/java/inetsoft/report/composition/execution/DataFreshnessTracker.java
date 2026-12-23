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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
    * Checks whether a table has a query behind it. Embedded (and snapshot) tables have no fetch,
    * and neither has a table built only on them (a mirror of an embedded table).
    */
   public static boolean hasQuery(TableAssembly table) {
      if(table instanceof EmbeddedTableAssembly) {
         return false;
      }

      if(table instanceof ComposedTableAssembly composed) {
         TableAssembly[] children = composed.getTableAssemblies(false);

         if(children == null || children.length == 0) {
            return true;
         }

         for(TableAssembly child : children) {
            if(hasQuery(child)) {
               return true;
            }
         }

         return false;
      }

      return true;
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

      Set<String> names = new LinkedHashSet<>();
      Set<Fetch> fetches = new LinkedHashSet<>();

      for(Assembly obj : vs.getAssemblies()) {
         // one assembly that cannot be inspected must not hide the others
         try {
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

            addTables(assembly, wbox, names);
         }
         catch(Exception ex) {
            LOG.debug("Failed to collect the fetch time of {}", obj, ex);
         }
      }

      addFetches(names, wbox, fetches);
      list.addAll(fetches);
      return list;
   }

   /**
    * Finds the fetch behind the data of one assembly: the oldest of its own and those of its
    * source table and the worksheet tables that one depends on, or its own when a materialized
    * view gave it.
    *
    * @return the fetch, or null when the data has none: no source, or only embedded data.
    */
   public static Fetch of(VSAssembly assembly, AssetQuerySandbox wbox) {
      String table = assembly == null || wbox == null ? null : assembly.getTableName();

      if(table == null || table.isEmpty()) {
         return null;
      }

      Fetch own = wbox.getAssemblyFetchRecord(assembly.getName());

      // a view's data doesn't run the source tables
      if(own != null && own.mv()) {
         return own;
      }

      Worksheet ws = wbox.getWorksheet();
      Set<Fetch> fetches = new LinkedHashSet<>();

      // a record from before the assembly was bound to embedded data is not this data's
      if(own != null && !(ws != null && ws.getAssembly(table) instanceof TableAssembly source &&
         !hasQuery(source)))
      {
         fetches.add(own);
      }

      Set<String> names = new LinkedHashSet<>();
      addTables(assembly, wbox, names);
      addFetches(names, wbox, fetches);
      return fetches.stream().min(Comparator.comparingLong(Fetch::time)).orElse(null);
   }

   private static void addFetches(Set<String> names, AssetQuerySandbox wbox, Set<Fetch> fetches) {
      for(String name : names) {
         Fetch fetch = wbox.getFetchRecord(name);

         if(fetch != null) {
            fetches.add(fetch);
         }
      }
   }

   private static void addTables(VSAssembly assembly, AssetQuerySandbox wbox, Set<String> names) {
      String table = assembly.getTableName();

      if(table != null && !table.isEmpty()) {
         addTables(wbox.getWorksheet(), wbox, table, names);
      }
   }

   private static void addTables(Worksheet ws, AssetQuerySandbox wbox, String table,
                                 Set<String> names)
   {
      if(!names.add(table) || ws == null) {
         return;
      }

      // a table an MV serves does not run its base tables: they are not part of its data
      Fetch own = wbox.getFetchRecord(table);

      if(own != null && own.mv()) {
         return;
      }

      Assembly assembly = ws.getAssembly(table);

      if(assembly == null) {
         return;
      }

      for(AssemblyRef ref : ws.getDependeds(assembly.getAssemblyEntry())) {
         addTables(ws, wbox, ref.getEntry().getName(), names);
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
   private static final Logger LOG = LoggerFactory.getLogger(DataFreshnessTracker.class);
}
