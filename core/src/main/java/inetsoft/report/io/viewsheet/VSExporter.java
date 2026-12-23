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
package inetsoft.report.io.viewsheet;

import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.SelectionBaseVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TableDataVSAssemblyInfo;
import inetsoft.util.XPortalHelper;

import java.awt.Insets;
import java.io.IOException;
import java.util.List;

/**
 * The interface is for both excel and powerpoint.
 *
 * @version 8.5, 7/19/2006
 * @author InetSoft Technology Corp
 */
public interface VSExporter {
   /**
    * Max export chart size.
    */
   double EXPORT_SIZE = 1000;

   /**
    * Gets the file format type constant.
    *
    * @return the type.
    *
    * @see inetsoft.uql.viewsheet.FileFormatInfo
    */
   default int getFileFormatType() {
      return -1;
   }

   /**
    * Export one single viewsheet to in-mem document (workbook or show).
    */
   void export(ViewsheetSandbox box, String sheetName,
               XPortalHelper helper)
	 throws Exception;

   /**
    * Export one single viewsheet to in-mem document (workbook or show).
    * To fix bug1205749332140, this is poi bug for ppt2007
    */
   void export(ViewsheetSandbox box, String sheetName, int index,
               XPortalHelper helper)
	 throws Exception;

   /**
    * Write the in-mem document (workbook or show) to OutputStream.
    */
   void write() throws IOException;

   /**
    * Check if matches layout.
    * @return <tt>true</tt> if matches layout, <tt>false</tt> otherwise.
    */
   boolean isMatchLayout();

   /**
    * The inset between a table's card edge and its grid in this format: the table's padding,
    * or zero where the format cannot represent one. Never null; the caller owns the copy.
    */
   default Insets getTableCardInset(TableDataVSAssemblyInfo info) {
      return new Insets(0, 0, 0, 0);
   }

   /**
    * The height this format gives a table's rich title. Only asked for an active rich title.
    * @param cardWidth the width of the table's card.
    * @param gridWidth the width of the drawn columns, or the card's when they aren't known.
    * @param maxHeight the room inside the card.
    */
   default int getRichTitleHeight(TableDataVSAssemblyInfo info, int cardWidth, int gridWidth,
                                  int maxHeight)
   {
      return Math.max(0, Math.min(info.getTitleHeight(cardWidth, true), maxHeight));
   }

   /**
    * The inset between a selection-family card edge and its rows in this format, or zero where
    * the format cannot represent one. Never null; the caller owns the copy.
    */
   default Insets getSelectionCardInset(VSAssemblyInfo info) {
      return new Insets(0, 0, 0, 0);
   }

   /**
    * The left padding, in pixels, that starts a selection's title text over its rows in this
    * format, or 0 where the title keeps its own.
    */
   default int getSelectionTitleIndent(SelectionBaseVSAssemblyInfo info) {
      return 0;
   }

   /**
    * Set whether matches layout.
    * @param match <tt>true</tt> if matches layout, <tt>false</tt> otherwise.
    */
   void setMatchLayout(boolean match);

   /**
    * Check whether to expand selection list/tree.
    */
   boolean isExpandSelections();

   /**
    * Check whether to only export data components.
    */
   boolean isOnlyDataComponents();

   /**
    * Set whether to only export data components.
    */
   void setOnlyDataComponents(boolean onlyDataComponents);

   /**
    * Set whether to expand selection list/tree. It's on used if matchLayout is false.
    */
   void setExpandSelections(boolean expandSelections);

   /**
    * Check if should log execution.
    * @return <tt>true</tt> if should log, <tt>false</tt> otherwise.
    */
   boolean isLogExecution();

   /**
    * Set whether should log execution.
    * @param log <tt>true</tt> if should log, <tt>false</tt> otherwise.
    */
   void setLogExecution(boolean log);
   
   /**
    * Check if should log export.
    * @return <tt>true</tt> if should log, <tt>false</tt> otherwise.
    */
   boolean isLogExport();

   /**
    * Set whether should log export.
    * @param match <tt>true</tt> if should log, <tt>false</tt> otherwise.
    */
   void setLogExport(boolean log);

   /**
    * Get the corresponding asset entry of the viewsheet.
    * @return asset entry.
    */
   AssetEntry getAssetEntry();

   /**
    * Set the corresponding asset entry of the viewsheet.
    * @param entry the specified asset entry.
    */
   void setAssetEntry(AssetEntry entry);

   /**
    * Get the viewsheet for exporting.
    */
   Viewsheet getViewsheet();

   /**
    * Set the ViewsheetSandbox that the exporter will use.
    * @param exportBox the sandbox the exporter will use.
    */
   void setSandbox(ViewsheetSandbox exportBox);

   /**
    * Set whether MODERN_DARK content is exported with the MODERN_LIGHT look. Only PDF supports it;
    * every other format ignores it. (#85033)
    * @param light <tt>true</tt> to export dark content light, <tt>false</tt> to export as designed.
    */
   default void setLightExport(boolean light) {
   }

   /**
    * Check if this exporter must see every exported state before the first one is exported.
    * A caller that exports several states (the current view and bookmarks) into one exporter
    * must then create the sandboxes of all of them first, pass them to
    * {@link #prepareStates(List)}, and only then call <tt>export()</tt> for each. (#78131)
    * @return <tt>true</tt> if {@link #prepareStates(List)} has to be called.
    */
   default boolean isPrepareStatesRequired() {
      return false;
   }

   /**
    * Let the exporter make the decisions that must be the same for every exported state.
    * Called once, before the first <tt>export()</tt>, with the sandbox of each state in export
    * order. The sandboxes must be the instances that are later passed to <tt>export()</tt>.
    * @param boxes the sandboxes of every state exported into this exporter.
    */
   default void prepareStates(List<ViewsheetSandbox> boxes) {
   }
}
