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
import inetsoft.util.ConfigurationContext;
import org.w3c.dom.Element;

import java.awt.Dimension;
import java.io.PrintWriter;
import java.security.Principal;
import java.util.List;
import java.util.Map;

/**
 * Extension point for the data that an extension keeps on a viewsheet, and for the steps of the
 * viewsheet lifecycle that depend on that data: opening a temporary viewsheet, refreshing,
 * saving and closing it. The data is stored with {@link Viewsheet#setExtensionData} and
 * {@link RuntimeViewsheet#setExtensionAttribute}; only the extension knows its keys and its
 * XML representation.
 *
 * <p>The default implementation keeps no data: nothing is written to or read from the viewsheet
 * XML, and every lifecycle step does nothing.
 */
public interface SheetExtensionSupport {
   /**
    * Writes the extension data of a viewsheet to its XML. Called after the layout info.
    *
    * @param vs     the viewsheet.
    * @param writer the writer.
    */
   void writeViewsheetXML(Viewsheet vs, PrintWriter writer);

   /**
    * Reads the extension data of a viewsheet from its XML. Elements the extension does not know
    * are ignored.
    *
    * @param vs   the viewsheet.
    * @param root the root element of the viewsheet XML.
    */
   void readViewsheetXML(Viewsheet vs, Element root);

   /**
    * Gets the session id that is sent to the client with the viewsheet info.
    *
    * @param vs the viewsheet.
    *
    * @return the session id or {@code null}.
    */
   String getSheetSessionId(Viewsheet vs);

   /**
    * Creates the data for a new temporary viewsheet requested by the client.
    *
    * @param hostSheet          {@code true} to create a host sheet; {@code false} to create a
    *                           linked visualization.
    * @param standalone         {@code true} if a linked visualization has no host sheet.
    * @param hostRuntimeId      the runtime id of the host sheet of a linked visualization.
    * @param visualizationSheet the visualization sheet of a linked visualization.
    * @param sources            the data sources of a linked visualization.
    *
    * @return the data to pass to {@link inetsoft.analytic.composition.ViewsheetService#openTemporaryViewsheet(String, AssetEntry, Principal, Map)},
    *         or {@code null}.
    */
   Map<String, Object> newSheetData(boolean hostSheet, boolean standalone, String hostRuntimeId,
                                    String visualizationSheet, List<AssetEntry> sources);

   /**
    * Called before a temporary viewsheet is opened, to set the properties of its entry.
    *
    * @param entry the entry of the temporary viewsheet.
    * @param data  the data passed to open the viewsheet, may be {@code null}.
    */
   void beforeOpenTemporary(AssetEntry entry, Map<String, Object> data);

   /**
    * Initializes a new temporary viewsheet, before it is updated.
    *
    * @param vs   the new viewsheet.
    * @param data the data passed to open the viewsheet, may be {@code null}.
    */
   void initSheet(Viewsheet vs, Map<String, Object> data);

   /**
    * Called after a viewsheet layout was applied when a viewsheet is opened.
    *
    * @param vs the viewsheet that the layout was applied to.
    */
   void enforceLayout(Viewsheet vs);

   /**
    * Releases the temporary resources that belong to a viewsheet that was closed or expired.
    *
    * @param vs   the viewsheet, may be {@code null}.
    * @param user the user of the viewsheet.
    */
   void releaseTemporaryResources(Viewsheet vs, Principal user);

   /**
    * Sets the host sheet runtime id of a new linked visualization.
    *
    * @param rvs           the runtime viewsheet of the visualization.
    * @param hostRuntimeId the runtime id of the host sheet.
    */
   void setHostRuntimeId(RuntimeViewsheet rvs, String hostRuntimeId);

   /**
    * Called when an opened viewsheet is refreshed for the first time.
    *
    * @param rvs           the runtime viewsheet.
    * @param hostRuntimeId the runtime id of the host sheet sent by the client.
    * @param maxModeSize   the max mode size sent by the client.
    */
   void onRefresh(RuntimeViewsheet rvs, String hostRuntimeId, Dimension maxModeSize);

   /**
    * Applies a max mode size sent by the client before a viewsheet is refreshed.
    *
    * @param vs          the viewsheet.
    * @param maxModeSize the max mode size.
    */
   void prepareMaxMode(Viewsheet vs, Dimension maxModeSize);

   /**
    * Creates the working copy that a linked visualization is opened from.
    *
    * @param entry     the viewsheet entry requested by the client, may be {@code null}.
    * @param principal the current user.
    *
    * @return the entry of the copy, or {@code null} to open the requested entry.
    */
   AssetEntry copyForLinkedOpen(AssetEntry entry, Principal principal) throws Exception;

   /**
    * Called after a linked visualization was opened.
    *
    * @param hostRuntimeId the runtime id of the host sheet.
    * @param entryId       the identifier of the opened viewsheet entry.
    * @param principal     the current user.
    */
   void afterLinkedOpen(String hostRuntimeId, String entryId, Principal principal)
      throws Exception;

   /**
    * Removes a working copy created by {@link #copyForLinkedOpen} after opening it failed.
    *
    * @param copy      the entry of the copy.
    * @param principal the current user.
    */
   void discardLinkedCopy(AssetEntry copy, Principal principal) throws Exception;

   /**
    * Prepares the entry that a viewsheet is saved to.
    *
    * @param rvs        the runtime viewsheet.
    * @param original   the current entry of the viewsheet.
    * @param target     the entry to save to.
    * @param scope      the visualization scope chosen by the client, may be {@code null}.
    * @param repository the asset repository.
    * @param principal  the current user.
    *
    * @return the entry to save to.
    */
   AssetEntry prepareSaveEntry(RuntimeViewsheet rvs, AssetEntry original, AssetEntry target,
                               String scope, AssetRepository repository, Principal principal)
      throws Exception;

   /**
    * Saves a viewsheet.
    *
    * @param rvs       the runtime viewsheet.
    * @param principal the current user.
    * @param entry     the entry the viewsheet is saved to.
    * @param save      the save operation.
    */
   void saveSheet(RuntimeViewsheet rvs, Principal principal, AssetEntry entry, SaveAction save)
      throws Exception;

   /**
    * Called after a viewsheet was saved with the save dialog.
    *
    * @param rvs       the runtime viewsheet.
    * @param original  the entry of the viewsheet before it was saved.
    * @param saved     the entry the viewsheet was saved to.
    * @param principal the current user.
    */
   void afterSave(RuntimeViewsheet rvs, AssetEntry original, AssetEntry saved,
                  Principal principal) throws Exception;

   /**
    * A save operation.
    */
   @FunctionalInterface
   interface SaveAction {
      void run() throws Exception;
   }

   SheetExtensionSupport DEFAULT = new DefaultSheetExtensionSupport();

   /**
    * Gets the sheet extension support.
    *
    * @return the registered implementation, or the default one.
    */
   static SheetExtensionSupport get() {
      SheetExtensionSupport bean = ConfigurationContext.getContext()
         .getOptionalSpringBean(SheetExtensionSupport.class);
      return bean != null ? bean : DEFAULT;
   }
}
