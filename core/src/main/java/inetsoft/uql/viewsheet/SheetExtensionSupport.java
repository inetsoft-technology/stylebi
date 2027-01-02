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
import java.util.Set;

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
    * Gets the extension properties that are sent to the client with the viewsheet info, in
    * addition to the properties of the viewsheet info command.
    *
    * @param vs the viewsheet, may be {@code null}.
    *
    * @return the properties by name; empty if there are none. Values may be {@code null}.
    */
   Map<String, Object> getViewsheetInfoProperties(Viewsheet vs);

   /**
    * Gets the extension properties that are sent to the client with the principal of the user
    * when the Composer or the viewer starts, in addition to the properties of the principal
    * command.
    *
    * @param principal the current user.
    *
    * @return the properties by name; empty if there are none. Values may be {@code null}.
    */
   Map<String, Object> getPrincipalProperties(Principal principal);

   /**
    * Prepares a new temporary viewsheet requested by the client.
    *
    * @param attributes the extension attributes of the request.
    * @param sources    the data sources of the request, may be {@code null}.
    * @param principal  the current user.
    *
    * @return how to create the viewsheet, or {@code null} to create an ordinary viewsheet bound to
    *         the first of the data sources.
    */
   NewSheetSetup prepareNewSheet(Map<String, Object> attributes, List<AssetEntry> sources,
                                 Principal principal);

   /**
    * Called after a new temporary viewsheet requested by the client was opened.
    *
    * @param rvs        the runtime viewsheet.
    * @param attributes the extension attributes of the request.
    */
   void afterNewSheet(RuntimeViewsheet rvs, Map<String, Object> attributes);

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
    * Called when an opened viewsheet is refreshed for the first time.
    *
    * @param rvs         the runtime viewsheet.
    * @param attributes  the extension attributes of the open request.
    * @param maxModeSize the max mode size sent by the client, may be {@code null}.
    */
   void onRefresh(RuntimeViewsheet rvs, Map<String, Object> attributes, Dimension maxModeSize);

   /**
    * Applies a max mode size sent by the client before a viewsheet is refreshed.
    *
    * @param vs          the viewsheet.
    * @param maxModeSize the max mode size.
    */
   void prepareMaxMode(Viewsheet vs, Dimension maxModeSize);

   /**
    * Called before a viewsheet is opened at the request of the client. The extension may create
    * a working copy of the viewsheet to open instead of the requested one.
    *
    * @param attributes the extension attributes of the request.
    * @param entryId    the identifier of the requested viewsheet entry, may be {@code null}.
    * @param principal  the current user.
    *
    * @return the entry of the copy to open, or {@code null} to open the requested entry.
    */
   AssetEntry beforeOpen(Map<String, Object> attributes, String entryId, Principal principal)
      throws Exception;

   /**
    * Called after a viewsheet was opened at the request of the client.
    *
    * @param attributes the extension attributes of the request.
    * @param entryId    the identifier of the opened viewsheet entry.
    * @param principal  the current user.
    */
   void afterOpen(Map<String, Object> attributes, String entryId, Principal principal)
      throws Exception;

   /**
    * Removes a working copy returned by {@link #beforeOpen} after opening it failed.
    *
    * @param copy      the entry of the copy.
    * @param principal the current user.
    */
   void discardOpenCopy(AssetEntry copy, Principal principal) throws Exception;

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
    * How to create a new temporary viewsheet, as prepared by {@link #prepareNewSheet}. The
    * viewsheet is not bound to a base data source.
    *
    * @param sheetData the data to pass to
    *                  {@link inetsoft.analytic.composition.ViewsheetService#openTemporaryViewsheet(String, AssetEntry, Principal, Map)},
    *                  may be {@code null}.
    * @param sources   the data sources the user must be allowed to bind the new viewsheet to,
    *                  checked only if {@code sheetData} is not {@code null}; may be
    *                  {@code null}.
    */
   record NewSheetSetup(Map<String, Object> sheetData, List<AssetEntry> sources) {
   }

   /**
    * A save operation.
    */
   @FunctionalInterface
   interface SaveAction {
      void run() throws Exception;
   }

   /**
    * Gets the names of the asset entry properties of a viewsheet or worksheet that are data of
    * the asset itself, so they have to travel with it through an export and import. The entry
    * properties are stored in the parent folder, not in the sheet XML. An export records these
    * properties of each sheet in the jar info, and an import sets them on the imported entry,
    * keeping the values of the entry it overwrites where the jar has none.
    */
   default Set<String> getPortableEntryProperties() {
      return Set.of();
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
