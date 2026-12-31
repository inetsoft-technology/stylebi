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
package inetsoft.uql.asset.sync;

import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.util.IndexedStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.*;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.*;

/**
 * Renames in the bookmarks of the dashboards that embed a renamed one, at any depth. A bookmark
 * holds the state of the embedded assemblies, while the document of the host reads them from the
 * embedded dashboard. The host need not depend on the renamed source, so it may not be in the task.
 */
class HostBookmarkTransformer {
   /**
    * @param dinfo     the task, whose assets are transformed already.
    * @param unchanged the assets of the task whose documents could not be transformed.
    */
   HostBookmarkTransformer(RenameDependencyInfo dinfo, Set<AssetObject> unchanged) {
      this.dinfo = dinfo;
      this.unchanged = unchanged;
   }

   /**
    * @param stopOnInterrupt <tt>true</tt> to stop before the next host once the thread is
    *                        interrupted, and report the rest as failed.
    */
   void transform(boolean stopOnInterrupt) {
      if(!dinfo.isUpdateStorage()) {
         return;
      }

      // an unchanged dashboard counts too, a stopped task may be replayed after it was renamed
      for(AssetObject asset : dinfo.getAssetObjects()) {
         if(asset instanceof AssetEntry entry && entry.isViewsheet() &&
            dinfo.getAssetFile(asset) == null && !unchanged.contains(asset))
         {
            addHosts(entry);
         }
      }

      // all renames of a host in one pass, swapped names can't be renamed twice
      for(Map.Entry<AssetEntry, Map<String, RenameInfo>> host : hostRenames.entrySet()) {
         if(stopOnInterrupt && Thread.currentThread().isInterrupted()) {
            DependencyTransformer.assetFailed();
            return;
         }

         Map<String, RenameInfo> renames = host.getValue();
         dinfo.getRenameInfo(host.getKey()).forEach(info -> renames.remove(getKey(info)));

         if(!renames.isEmpty()) {
            AssetDependencyTransformer.renameBookmarks(host.getKey(),
                                                       new ArrayList<>(renames.values()));
         }
      }
   }

   private void addHosts(AssetEntry viewsheet) {
      Map<String, RenameInfo> renames = new LinkedHashMap<>();
      dinfo.getRenameInfo(viewsheet).stream().filter(VSBookmarkRenamer::isInBookmark)
         .forEach(info -> renames.putIfAbsent(getKey(info), info));

      if(renames.isEmpty()) {
         return;
      }

      Set<AssetEntry> visited = new HashSet<>(Set.of(viewsheet));
      Deque<AssetEntry> embedded = new ArrayDeque<>(visited);

      while(!embedded.isEmpty()) {
         for(AssetEntry host : hosts.computeIfAbsent(embedded.remove(), this::findHosts)) {
            if(visited.add(host)) {
               embedded.add(host);
               Map<String, RenameInfo> list =
                  hostRenames.computeIfAbsent(host, k -> new LinkedHashMap<>());
               renames.forEach(list::putIfAbsent);
            }
         }
      }
   }

   private List<AssetEntry> findHosts(AssetEntry viewsheet) {
      List<AssetEntry> list = new ArrayList<>();

      // a dependent may also be a link to the dashboard
      for(AssetObject dependent : DependencyTool.getDependencies(viewsheet.toIdentifier())) {
         if(dependent instanceof AssetEntry entry && entry.isViewsheet() &&
            isEmbedded(viewsheet, entry))
         {
            list.add(entry);
         }
      }

      return list;
   }

   private static boolean isEmbedded(AssetEntry viewsheet, AssetEntry host) {
      try {
         IndexedStorage storage = AssetUtil.getAssetRepository(false).getStorage(host);
         Document doc;

         synchronized(storage) {
            doc = storage.getDocument(host.toIdentifier(), host.getOrgID());
         }

         if(doc == null) {
            return false;
         }

         NodeList entries = DependencyTransformer.getChildNodes(
            doc.getDocumentElement(),
            "./assemblies/oneAssembly/assembly/viewsheetEntry/assetEntry");

         for(int i = 0; i < entries.getLength(); i++) {
            AssetEntry entry = AssetEntry.createAssetEntry((Element) entries.item(i));
            entry.setOrgID(host.getOrgID());

            if(entry.toIdentifier(true).equals(viewsheet.toIdentifier(true))) {
               return true;
            }
         }
      }
      catch(Exception e) {
         LOG.warn("Failed to read {}, its bookmarks may keep old names", host, e);
         DependencyTransformer.assetFailed();
      }

      return false;
   }

   /**
    * Get all that is stored of a rename, to find the same one in the list of another dashboard.
    */
   private static String getKey(RenameInfo info) {
      StringWriter text = new StringWriter();
      PrintWriter writer = new PrintWriter(text);
      info.writeXML(writer);
      writer.flush();
      return text.toString();
   }

   private final RenameDependencyInfo dinfo;
   private final Set<AssetObject> unchanged;
   private final Map<AssetEntry, List<AssetEntry>> hosts = new HashMap<>();
   private final Map<AssetEntry, Map<String, RenameInfo>> hostRenames = new LinkedHashMap<>();
   private static final Logger LOG = LoggerFactory.getLogger(HostBookmarkTransformer.class);
}
