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

import inetsoft.report.composition.RuntimeSheet;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.web.wiz.pairing.PairingUtil;
import inetsoft.web.wiz.pairing.SheetAgentBroadcastService;
import inetsoft.web.wiz.pairing.SheetType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;
import java.util.*;

/**
 * Keeps the open viewsheet runtimes in line with a base worksheet that was just rewritten in
 * storage (Bug #83939).
 *
 * <p>A runtime viewsheet holds its own in-memory copy of its base worksheet, and its sandbox
 * caches both the worksheet query lenses and the per-assembly data. Writing the worksheet with
 * {@code AssetRepository.setSheet} touches none of them, so a chart opened before the write
 * keeps computing over the old worksheet. A refresh needs three steps:
 * {@link RuntimeViewsheet#resetRuntime()} (re-reads the worksheet from storage and resets the
 * worksheet sandbox), then dropping the per-assembly data map and chart graph, which
 * {@code resetRuntime()} leaves in place.
 */
public final class ConnectedViewsheetRefresher {
   private ConnectedViewsheetRefresher() {
   }

   /**
    * What a refresh did.
    *
    * @param refreshed runtime ids that were refreshed
    * @param stale     runtime ids whose refresh failed and may still read the old worksheet
    */
   public record Result(List<String> refreshed, List<String> stale) {
   }

   /**
    * Every live {@link RuntimeViewsheet} whose base entry is {@code worksheetEntry} and whose
    * owner is the same logical user as {@code user}. Runtimes of other users are not returned.
    *
    * <p>Fetches every live runtime ({@code getRuntimeSheets(null)}) and matches the owner with
    * {@link PairingUtil#sameLogicalUser(Principal, Principal)}: a browser-paired viewsheet's
    * principal and the calling agent's JWT-reconstructed principal are different objects for the
    * same logical user.
    */
   public static List<RuntimeViewsheet> connectedViewsheets(WorksheetService service,
                                                            AssetEntry worksheetEntry,
                                                            Principal user)
   {
      RuntimeSheet[] sheets = service.getRuntimeSheets(null);
      List<RuntimeViewsheet> connected = new ArrayList<>();

      if(sheets == null || worksheetEntry == null) {
         return connected;
      }

      for(RuntimeSheet sheet : sheets) {
         if(!(sheet instanceof RuntimeViewsheet rvs)) {
            continue;
         }

         Viewsheet vs = rvs.getViewsheet();

         if(vs != null && worksheetEntry.equals(vs.getBaseEntry()) &&
            PairingUtil.sameLogicalUser(rvs.getUser(), user))
         {
            connected.add(rvs);
         }
      }

      return connected;
   }

   /**
    * Refresh every connected runtime of {@code worksheetEntry}. One runtime failing is logged
    * and reported under {@link Result#stale()}; it never stops the others and never throws, so
    * the worksheet write that triggered it is not failed.
    *
    * @param broadcast repaints a paired browser; may be {@code null}
    */
   public static Result refresh(WorksheetService service, SheetAgentBroadcastService broadcast,
                                AssetEntry worksheetEntry, Principal user)
   {
      return refresh(service, broadcast, worksheetEntry, user, Set.of());
   }

   /**
    * Same as {@link #refresh(WorksheetService, SheetAgentBroadcastService, AssetEntry,
    * Principal)} but leaves the runtimes in {@code excludeIds} alone, for a caller that keeps the
    * runtime it is working on in line itself.
    */
   public static Result refresh(WorksheetService service, SheetAgentBroadcastService broadcast,
                                AssetEntry worksheetEntry, Principal user,
                                Set<String> excludeIds)
   {
      List<String> refreshed = new ArrayList<>();
      List<String> stale = new ArrayList<>();
      List<RuntimeViewsheet> connected;

      try {
         connected = connectedViewsheets(service, worksheetEntry, user);
      }
      catch(Exception e) {
         LOG.warn("Failed to list the runtimes connected to worksheet {}", worksheetEntry, e);
         return new Result(refreshed, stale);
      }

      for(RuntimeViewsheet rvs : connected) {
         if(excludeIds.contains(rvs.getID())) {
            continue;
         }

         try {
            refreshOne(rvs);
            refreshed.add(rvs.getID());

            if(broadcast != null && rvs.getSocketSessionId() != null) {
               broadcast.broadcastRefresh(rvs, SheetType.VIEWSHEET, rvs.getID(), rvs.getUser());
            }
         }
         catch(Exception e) {
            LOG.warn("Failed to refresh viewsheet runtime {} after worksheet {} changed",
                     rvs.getID(), worksheetEntry, e);
            stale.add(rvs.getID());
         }
      }

      return new Result(refreshed, stale);
   }

   private static void refreshOne(RuntimeViewsheet rvs) {
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
      box.ifPresent(ViewsheetSandbox::lockWrite);

      try {
         rvs.resetRuntime();

         // resetRuntime() keeps the per-assembly data map and chart graphs; they were computed
         // from the old worksheet.
         Viewsheet vs = rvs.getViewsheet();

         if(vs != null && box.isPresent()) {
            for(Assembly assembly : vs.getAssemblies(true)) {
               String name = assembly.getAbsoluteName();
               box.get().resetDataMap(name);
               box.get().clearGraph(name);
            }
         }
      }
      finally {
         box.ifPresent(ViewsheetSandbox::unlockWrite);
      }
   }

   private static final Logger LOG = LoggerFactory.getLogger(ConnectedViewsheetRefresher.class);
}
