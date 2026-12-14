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
package inetsoft.uql.viewsheet;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;

import java.awt.Dimension;
import java.io.PrintWriter;
import java.security.Principal;
import java.util.List;
import java.util.Map;

/**
 * The default sheet extension support: a viewsheet has no extension data, nothing is written to
 * or read from the viewsheet XML, and the lifecycle steps do nothing.
 */
@Component
public class DefaultSheetExtensionSupport implements SheetExtensionSupport {
   @Override
   public void writeViewsheetXML(Viewsheet vs, PrintWriter writer) {
      // no extension data
   }

   @Override
   public void readViewsheetXML(Viewsheet vs, Element root) {
      // elements of an extension are ignored
   }

   @Override
   public String getSheetSessionId(Viewsheet vs) {
      return null;
   }

   @Override
   public Map<String, Object> newSheetData(boolean hostSheet, boolean standalone,
                                           String hostRuntimeId, String visualizationSheet,
                                           List<AssetEntry> sources)
   {
      return null;
   }

   @Override
   public void beforeOpenTemporary(AssetEntry entry, Map<String, Object> data) {
      // no entry properties
   }

   @Override
   public void initSheet(Viewsheet vs, Map<String, Object> data) {
      // no extension data
   }

   @Override
   public void enforceLayout(Viewsheet vs) {
      // the layout is used as it is
   }

   @Override
   public void releaseTemporaryResources(Viewsheet vs, Principal user) {
      // no temporary resources
   }

   @Override
   public void setHostRuntimeId(RuntimeViewsheet rvs, String hostRuntimeId) {
      // no host sheet
   }

   @Override
   public void onRefresh(RuntimeViewsheet rvs, String hostRuntimeId, Dimension maxModeSize) {
      // nothing to prepare
   }

   @Override
   public void prepareMaxMode(Viewsheet vs, Dimension maxModeSize) {
      // nothing to prepare
   }

   @Override
   public AssetEntry copyForLinkedOpen(AssetEntry entry, Principal principal) {
      return null;
   }

   @Override
   public void afterLinkedOpen(String hostRuntimeId, String entryId, Principal principal) {
      // no host sheet
   }

   @Override
   public void discardLinkedCopy(AssetEntry copy, Principal principal) {
      // no copy is created
   }

   @Override
   public AssetEntry prepareSaveEntry(RuntimeViewsheet rvs, AssetEntry original,
                                      AssetEntry target, String scope,
                                      AssetRepository repository, Principal principal)
   {
      return target;
   }

   @Override
   public void saveSheet(RuntimeViewsheet rvs, Principal principal, AssetEntry entry,
                         SaveAction save) throws Exception
   {
      save.run();
   }

   @Override
   public void afterSave(RuntimeViewsheet rvs, AssetEntry original, AssetEntry saved,
                         Principal principal)
   {
      // no host sheet
   }
}
