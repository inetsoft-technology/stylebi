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
import java.util.Collections;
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
   public Map<String, Object> getViewsheetInfoProperties(Viewsheet vs) {
      return Collections.emptyMap();
   }

   @Override
   public Map<String, Object> getPrincipalProperties(Principal principal) {
      return Collections.emptyMap();
   }

   @Override
   public NewSheetSetup prepareNewSheet(Map<String, Object> attributes, List<AssetEntry> sources,
                                        Principal principal)
   {
      return null;
   }

   @Override
   public void afterNewSheet(RuntimeViewsheet rvs, Map<String, Object> attributes) {
      // nothing to set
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
   public void onRefresh(RuntimeViewsheet rvs, Map<String, Object> attributes,
                         Dimension maxModeSize)
   {
      // nothing to prepare
   }

   @Override
   public void prepareMaxMode(Viewsheet vs, Dimension maxModeSize) {
      // nothing to prepare
   }

   @Override
   public AssetEntry beforeOpen(Map<String, Object> attributes, String entryId,
                                Principal principal)
   {
      return null;
   }

   @Override
   public void afterOpen(Map<String, Object> attributes, String entryId, Principal principal) {
      // nothing to do
   }

   @Override
   public void discardOpenCopy(AssetEntry copy, Principal principal) {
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
