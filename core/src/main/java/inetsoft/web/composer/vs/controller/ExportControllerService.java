/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

package inetsoft.web.composer.vs.controller;

import inetsoft.analytic.composition.VSPortalHelper;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.cluster.*;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.io.csv.CSVConfig;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.report.io.viewsheet.VSExporter;
import inetsoft.report.io.viewsheet.excel.CSVUtil;
import inetsoft.report.io.viewsheet.excel.CSVVSExporter;
import inetsoft.report.io.viewsheet.snapshot.SnapshotVSExporter;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.AbstractSheet;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.AnnotationVSUtil;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.internal.VizModernizeUtil;
import inetsoft.util.*;
import inetsoft.util.cachefs.BinaryTransfer;
import inetsoft.web.service.BinaryTransferService;
import inetsoft.web.viewsheet.service.*;
import org.apache.commons.io.output.DeferredFileOutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.*;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
@ClusterProxy
public class ExportControllerService {

   public ExportControllerService(ViewsheetService viewsheetService,
                                  CoreLifecycleService coreLifecycleService,
                                  BinaryTransferService binaryTransferService)
   {
      this.viewsheetService = viewsheetService;
      this.coreLifecycleService = coreLifecycleService;
      this.binaryTransferService = binaryTransferService;
   }

   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public ViewsheetExportResult exportViewsheet(@ClusterProxyKey String runtimeId, int format, String type, boolean matchesAssetIdFormat,
                                                boolean match, boolean expandSelections, boolean current,
                                                boolean previewPrintLayout, boolean print, String[] bookmarks,
                                                boolean onlyDataComponents, boolean exportAllTabbedTables,
                                                CSVConfig csvConfig, Principal principal) throws Exception
   {
      return exportViewsheet(runtimeId, format, type, matchesAssetIdFormat, match,
                             expandSelections, current, previewPrintLayout, print, bookmarks,
                             onlyDataComponents, exportAllTabbedTables, false, csvConfig,
                             principal);
   }

   /**
    * @param lightExport true to export dark content in light colors. A format that doesn't
    *                    support it ignores it. Always on for a print preview of dark content.
    */
   @ClusterWriteMethod
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public ViewsheetExportResult exportViewsheet(@ClusterProxyKey String runtimeId, int format, String type, boolean matchesAssetIdFormat,
                                                boolean match, boolean expandSelections, boolean current,
                                                boolean previewPrintLayout, boolean print, String[] bookmarks,
                                                boolean onlyDataComponents, boolean exportAllTabbedTables,
                                                boolean lightExport,
                                                CSVConfig csvConfig, Principal principal) throws Exception
   {

      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      rvs.getViewsheet().getViewsheetInfo().setMVOnDemand(false);

      // Bug #76576: guard the export with __EXPORTING__ so that
      // ViewsheetEngine.closeViewsheet() (called below, and possibly by a concurrent request
      // for the same runtime viewsheet) defers disposing this rvs via _CLOSE_AFTER_EXPORT_
      // instead of closing it out from under an export still in the synchronized(rvs) block
      // in writeViewsheetExport(), which otherwise NPEs on the now-null viewsheet.
      // Bug #77217: set it before the refresh so that export/check reports the export as in
      // progress (keeping the viewer's exporting tip up and blocking a second export) while
      // the viewsheet is still being refreshed.
      // Bug #77227: claim the export atomically, before the refresh, and reject a concurrent
      // export (or print) of the same runtime viewsheet instead of letting both reset and
      // refresh the shared sandbox. This is outside the try so a rejected request neither
      // clears the running export's flag nor closes its viewsheet.
      VSExportService.beginExport(rvs, principal);

      try {
         CommandDispatcher.withDummyDispatcher(principal, d -> {
            ChangedAssemblyList clist = this.coreLifecycleService.createList(false, d, rvs, null);
            // do not reset the form table.
            ViewsheetSandbox.exportRefresh.set(true);

            try {
               coreLifecycleService.refreshViewsheet(rvs, rvs.getID(), null, d, false, true, true, clist);
            }
            finally {
               ViewsheetSandbox.exportRefresh.set(false);
            }

            return null;
         });

         Viewsheet vs = rvs.getViewsheet();

         if("CSV".equalsIgnoreCase(type) && vs != null) {
            boolean foundTable = VSUtil.getTableDataAssemblies(vs, true).stream()
               .anyMatch(CSVUtil::needExport);

            if(!foundTable) {
               throw new MessageException(Catalog.getCatalog().getString("common.repletAction.exportFailed.cvs"));
            }
         }

         Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

         if(box.isPresent() && vs != null) {
            for(Assembly assembly : vs.getAssemblies()) {
               if(assembly instanceof TableDataVSAssembly) {
                  box.get().resetDataMap(assembly.getAbsoluteName());
               }
            }
         }

         boolean embedded = "embed".equalsIgnoreCase(SreeEnv.getProperty("pdf.output.attachment"))
            && !matchesAssetIdFormat;
         // shared with VSExportService so the two export paths cannot disagree
         String disposition =
            VSExportService.getContentDisposition(format, rvs.isPreview(), embedded, print);

         String key = "/" + ExportControllerService.class.getName() + "_" + runtimeId + "_" + format;
         BinaryTransfer data = binaryTransferService.createBinaryTransfer(key);
         DeferredFileOutputStream out = binaryTransferService.createOutputStream(data);

         writeViewsheetExport(rvs, out, principal, format, previewPrintLayout, print, match,
                              expandSelections, current, bookmarks, onlyDataComponents,
                              csvConfig, null, false, exportAllTabbedTables,
                              isLightExport(lightExport, previewPrintLayout, vs));
         binaryTransferService.closeOutputStream(data, out);

         String fileName = VSExportService.getViewsheetFileName(rvs.getEntry());
         String suffix = VSExportService.getSuffix(format);
         String mime = VSExportService.getMime(format);

         return new ViewsheetExportResult(data, fileName, mime, suffix, disposition);
      }
      catch(Exception ex) {
         LOG.warn("Unable to complete export for {}", runtimeId);
         throw ex;
      }
      finally {
         rvs.endExport();

         if(!previewPrintLayout && (matchesAssetIdFormat ||
            "true".equals(rvs.getProperty("_CLOSE_AFTER_EXPORT_"))))
         {
            viewsheetService.closeViewsheet(runtimeId, principal);
         }
      }
   }


   /**
    * Whether to draw dark content in light colors: when the request asks for it, and always for the
    * viewer's Print and the Composer's print layout preview, which are meant for paper (#85586).
    */
   static boolean isLightExport(boolean lightExport, boolean previewPrintLayout, Viewsheet vs) {
      return lightExport || previewPrintLayout && VizModernizeUtil.hasDarkContent(vs);
   }

   private void writeViewsheetExport(RuntimeViewsheet rvs, OutputStream out, Principal principal,
                                     int format, boolean previewPrintLayout, boolean print,
                                     boolean match, boolean expandSelections, boolean current,
                                     String[] bookmarks, CSVConfig csvConfig,
                                     boolean excelToCSV) throws Exception
   {
      writeViewsheetExport(rvs, out, principal, format, previewPrintLayout, print, match,
                           expandSelections, current, bookmarks, false, csvConfig, null, excelToCSV, false,
                           false);
   }

   private void writeViewsheetExport(RuntimeViewsheet rvs, OutputStream out, Principal principal,
                                     int format, boolean previewPrintLayout, boolean print,
                                     boolean match, boolean expandSelections, boolean current,
                                     String[] bookmarks, boolean onlyDataComponents,
                                     CSVConfig csvConfig, File excelFile, boolean excelToCSV,
                                     boolean exportAllTabbedTables, boolean lightExport)
      throws Exception
   {
      if(format == FileFormatInfo.EXPORT_TYPE_SNAPSHOT) {
         writeSnapshotExport(rvs, out);
      }
      else {
         VSExporter exporter = AbstractVSExporter.getVSExporter(
            format, PortalThemesManager.getColorTheme(), out, print, csvConfig);
         exporter.setLightExport(lightExport);

         if(csvConfig != null && csvConfig.isFailOnFailedQuery() &&
            exporter instanceof AbstractVSExporter)
         {
            ((AbstractVSExporter) exporter).setFailOnFailedQuery(true);
         }

         if(exporter instanceof ExcelVSExporter) {
            ((ExcelVSExporter) exporter).setExcelToCSV(excelToCSV);
            ((ExcelVSExporter) exporter).setExportAllTabbedTables(exportAllTabbedTables);
         }

         if(!onlyDataComponents && exporter instanceof CSVVSExporter) {
            ((CSVVSExporter) exporter).setExcelFile(excelFile);
         }

         writeViewsheetExport(rvs, exporter, principal, match, expandSelections, current, bookmarks,
                              onlyDataComponents, previewPrintLayout);
      }
   }

   private void writeViewsheetExport(RuntimeViewsheet rvs, VSExporter exporter, Principal principal,
                                     boolean match, boolean expandSelections,
                                     boolean current, String[] bookmarks,
                                     boolean onlyDataComponents, boolean previewPrintLayout)
      throws Exception
   {
      exporter.setExpandSelections(expandSelections);
      exporter.setMatchLayout(match);
      exporter.setAssetEntry(rvs.getEntry());
      exporter.setOnlyDataComponents(onlyDataComponents && !match);

      Optional<ViewsheetSandbox> rbox = rvs.getViewsheetSandbox();

      if(rbox.isEmpty()) {
         return;
      }

      exporter.setSandbox(rbox.get());

      int vmode = Viewsheet.SHEET_RUNTIME_MODE;
      Viewsheet viewsheet = rvs.getViewsheet();

      if(viewsheet == null) {
         throw new RuntimeException("Can not find viewsheet: " + rvs.getID());
      }

      exporter.setLogExecution(true);
      exporter.setLogExport(true);

      // Bug #77609: dispose every sandbox created here (each bookmark box and the design-mode
      // export box), but only after write(). A print-layout PDF export renders its queued
      // reports in write() from these sandboxes' own table lenses. Never dispose rbox.get(),
      // which belongs to the runtime viewsheet.
      List<ViewsheetSandbox> createdBoxes = new ArrayList<>();
      // Bug #78131: a PDF decides whether to use an inherited print layout over all states,
      // so it needs every bookmark's sandbox before the current view is exported. Other
      // formats keep creating each bookmark's sandbox after the previous state is exported.
      boolean prepareStates = exporter.isPrepareStatesRequired();
      List<ViewsheetSandbox> bookmarkBoxes = new ArrayList<>();
      // Bug #85228: a refresh with a bookmark open replaces the viewsheet exported here
      rvs.lockExportGate();

      try {
         if(prepareStates) {
            for(String bookmark : bookmarks) {
               bookmarkBoxes.add(createBookmarkSandbox(rvs, bookmark, vmode, principal,
                                                       rbox.get(), createdBoxes));
            }
         }

         if(current) {
            // Bug #76576: the live ViewsheetSandbox is mutated in place below (setViewsheet()
            // is not synchronized), so overlapping exports of the same runtime viewsheet can
            // swap each other's cloned viewsheet mid-export, producing null table lenses (NPE
            // in the exporters) and leaving in-flight queries waiting on stale assembly state
            // (perceived as a hang). Serialize this swap/export/restore per runtime viewsheet.
            // The export lock keeps emails and bookmark exports out as well. It comes before the
            // monitor, see RuntimeViewsheet.getExportLock (#85033).
            synchronized(RuntimeViewsheet.getExportLock(rvs)) {
               synchronized(rvs) {
                  Viewsheet originalViewsheet = rvs.getViewsheet();
                  Viewsheet cviewsheet = originalViewsheet.clone();
                  rvs.setViewsheet(cviewsheet);

                  try {
                     // don't use the scale-to-screen size for export
                     VSEventUtil.clearScale(cviewsheet);
                     Assembly[] assemblies = cviewsheet.getAssemblies(false);

                     for(int i = 0; rbox != null && i < assemblies.length; i++) {
                        VSAssembly assembly = (VSAssembly) assemblies[i];

                        if(assembly instanceof CalcTableVSAssembly) {
                           continue;
                        }

                        AnnotationVSUtil.refreshAllAnnotations(rvs, assembly, null, null);
                     }

                     ViewsheetSandbox exportBox = rbox.get();

                     if(previewPrintLayout && rbox.get().getMode() == AbstractSheet.SHEET_DESIGN_MODE) {
                        exportBox =
                           new ViewsheetSandbox(cviewsheet, vmode, rbox.get().getUser(), rbox.get().getAssetEntry());
                        createdBoxes.add(exportBox);
                        exportBox.prepareMVCreation();

                        // a failing script is skipped, logged and marked on the document by the
                        // exporter; the skip is forgotten when its export ends (Bug #81796)
                        try(ViewsheetSandbox.ExportScriptSkip skip =
                               ViewsheetSandbox.skipScriptErrorsForExport())
                        {
                           for(int i = 0; i < assemblies.length; i++) {
                              VSAssembly assembly = (VSAssembly) assemblies[i];
                              exportBox.executeScript(assembly);
                           }
                        }

                        final AssetQuerySandbox assetQuerySandbox = exportBox.getAssetQuerySandbox();

                        if(assetQuerySandbox != null) {
                           assetQuerySandbox.refreshVariableTable(rbox.get().getVariableTable());
                        }
                     }
                     else {
                        exportBox.setViewsheet(cviewsheet, false);
                     }
                     Catalog catalog = Catalog.getCatalog(principal);
                     exporter.setSandbox(exportBox);

                     if(exporter instanceof AbstractVSExporter) {
                        ((AbstractVSExporter) exporter).setRuntimeViewsheet(rvs);
                     }

                     if(prepareStates) {
                        List<ViewsheetSandbox> states = new ArrayList<>();
                        states.add(exportBox);
                        states.addAll(bookmarkBoxes);
                        exporter.prepareStates(states);
                     }

                     exporter.export(exportBox, catalog.getString("Current View"), new VSPortalHelper());
                  }
                  finally {
                     rbox.get().setViewsheet(originalViewsheet, false);
                     // See VSExportService.writeViewsheetExport's identical fix (Redmine #76699
                     // VFO-017 mechanism 2): rvs.setViewsheet() unconditionally forces
                     // ViewsheetSandbox.resetRuntime(), clearing parametersApplied even though the
                     // sandbox-level setViewsheet() call directly above was deliberately passed
                     // resetRuntime=false. Left alone, the next input-assembly refresh would let
                     // applyParameterToInput() silently reapply a stale VariableTable snapshot over
                     // a selection change that already landed correctly -- same class of bug as
                     // #74220.
                     rvs.setViewsheet(originalViewsheet);
                     rbox.get().markParametersApplied();
                  }
               }
            }
         }
         else if(prepareStates) {
            exporter.prepareStates(bookmarkBoxes);
         }

         for(int i = 0; i < bookmarks.length; i++) {
            ViewsheetSandbox sandbox = prepareStates ? bookmarkBoxes.get(i) :
               createBookmarkSandbox(rvs, bookmarks[i], vmode, principal, rbox.get(),
                                     createdBoxes);
            bookmarks[i] = Tool.replaceAll(bookmarks[i], ":", "-");

            if(exporter instanceof AbstractVSExporter) {
               ((AbstractVSExporter) exporter).setRuntimeViewsheet(rvs);
            }

            exporter.export(sandbox, bookmarks[i], (i + 1), new VSPortalHelper());
         }

         exporter.setLogExecution(false);
         exporter.write();
      }
      finally {
         rvs.unlockExportGate();

         for(ViewsheetSandbox box : createdBoxes) {
            box.dispose();
         }
      }
   }

   /**
    * Create the sandbox of a bookmark to export and add it to createdBoxes.
    */
   private ViewsheetSandbox createBookmarkSandbox(RuntimeViewsheet rvs, String bookmark,
                                                  int vmode, Principal principal,
                                                  ViewsheetSandbox rbox,
                                                  List<ViewsheetSandbox> createdBoxes)
      throws Exception
   {
      Catalog catalog = Catalog.getCatalog(principal);

      if(catalog.getString("(Home)").equals(bookmark)) {
         bookmark = "(Home)";
      }

      rvs.getViewsheet().getRuntimeEntry().setProperty("keepAnnoVis", "true");
      Viewsheet vs;

      try {
         vs = rvs.getOriginalBookmark(bookmark, rvs.getEntry().getOrgID());
      }
      finally {
         rvs.getViewsheet().getRuntimeEntry().setProperty("keepAnnoVis", null);
      }

      if(vs == null) {
         throw new MessageException("Cannot export bookmark '" + bookmark +
                                    "': the bookmark state could not be found.");
      }

      VSEventUtil.clearScale(vs);
      ViewsheetSandbox sandbox = new ViewsheetSandbox(vs, vmode, principal, false, rvs.getEntry());
      createdBoxes.add(sandbox);
      AssetQuerySandbox abox = sandbox.getAssetQuerySandbox();

      if(abox != null) {
         abox.refreshVariableTable(rbox.getVariableTable());
      }

      // Clear input assembly variables from the sandbox variable table before reset.
      // During reset, applyParameterToInput() reads from this table and would otherwise
      // overwrite bookmark-restored assembly selections (checkbox, radio button, etc.)
      VariableTable sandboxVars = sandbox.getVariableTable();

      if(sandboxVars != null) {
         for(Assembly assembly : vs.getAssemblies()) {
            if(assembly instanceof InputVSAssembly inputAssembly) {
               sandboxVars.remove(assembly.getName());
               String varKey = inputAssembly.getVariableTableKey();

               if(varKey != null) {
                  sandboxVars.remove(varKey);
               }
            }
         }
      }

      try {
         sandbox.processOnInit();
         sandbox.reset(null, vs.getAssemblies(),
                       new ChangedAssemblyList(), true, true, null);
      }
      catch(Exception ex) {
         LOG.error("Failed to execute onInit() and onLoad() scripts", ex);
      }

      return sandbox;
   }

   private void writeSnapshotExport(RuntimeViewsheet rvs, OutputStream out) throws Exception {
      SnapshotVSExporter sexporter = new SnapshotVSExporter(rvs);
      sexporter.setLogExport(true);
      sexporter.write(out);
   }

   private final ViewsheetService viewsheetService;
   private final CoreLifecycleService coreLifecycleService;
   private final BinaryTransferService binaryTransferService;
   private static final Logger LOG = LoggerFactory.getLogger(ExportControllerService.class);

   public static final class ViewsheetExportResult implements Serializable {
      private final BinaryTransfer data;
      private final String fileName;
      private final String mime;
      private final String suffix;
      private final String disposition;

      public ViewsheetExportResult(BinaryTransfer data, String fileName, String mime, String suffix) {
         this(data, fileName, mime, suffix, "attachment");
      }

      public ViewsheetExportResult(BinaryTransfer data, String fileName, String mime, String suffix,
                                   String disposition)
      {
         this.data = data;
         this.fileName = fileName;
         this.mime = mime;
         this.suffix = suffix;
         this.disposition = disposition;
      }

      public BinaryTransfer getData() { return data; }
      public String getFileName() { return fileName; }
      public String getMime() { return mime; }
      public String getSuffix() { return suffix; }
      public String getDisposition() { return disposition; }
   }
}
