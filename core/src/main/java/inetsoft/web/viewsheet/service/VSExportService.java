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
package inetsoft.web.viewsheet.service;

import inetsoft.analytic.composition.VSPortalHelper;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.report.TableLens;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.io.csv.CSVConfig;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.report.io.viewsheet.VSExporter;
import inetsoft.report.io.viewsheet.excel.CSVUtil;
import inetsoft.report.io.viewsheet.excel.CSVVSExporter;
import inetsoft.report.io.viewsheet.snapshot.SnapshotVSExporter;
import inetsoft.report.io.viewsheet.svg.PNGVSExporter;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.security.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.util.XSessionService;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.vslayout.PrintLayout;
import inetsoft.util.*;
import inetsoft.util.log.LogLevel;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;

import java.awt.Point;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.security.Principal;
import java.util.*;
import java.util.regex.Matcher;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.regex.Pattern;

@Component
public class VSExportService {
   @Autowired
   public VSExportService(ViewsheetService viewsheetService, CoreLifecycleService coreLifecycleService,
                          ParameterService parameterService, SecurityEngine securityEngine,
                          XSessionService sessionService, FileSystemService fileSystemService)
   {
      this.viewsheetService = viewsheetService;
      this.coreLifecycleService = coreLifecycleService;
      this.parameterService = parameterService;
      this.securityEngine = securityEngine;
      this.sessionService = sessionService;
      this.fileSystemService = fileSystemService;
   }

   public void exportViewsheet(String path, int format, boolean match, boolean expandSelections,
                               boolean current, boolean previewPrintLayout, boolean print,
                               String[] bookmarks, String type, ExportResponse response,
                               Map<String, String[]> parameters, String sessionId, String userAgent,
                               Principal principal) throws Exception
   {
      doExport(new ExportRequest(path, format, match, expandSelections, current,
         previewPrintLayout, print, bookmarks, type, false, null, false,
         response, parameters, sessionId, userAgent, principal));
   }

   public void exportViewsheet(String path, int format, boolean match, boolean expandSelections,
                               boolean current, boolean previewPrintLayout, boolean print,
                               String[] bookmarks, String type, boolean onlyDataComponents,
                               ExportResponse response, Map<String, String[]> parameters,
                               String sessionId, String userAgent,
                               Principal principal) throws Exception
   {
      doExport(new ExportRequest(path, format, match, expandSelections, current,
         previewPrintLayout, print, bookmarks, type, onlyDataComponents, null, false,
         response, parameters, sessionId, userAgent, principal));
   }

   public void exportViewsheet(String path, int format, boolean match, boolean expandSelections,
                               boolean current, boolean previewPrintLayout, boolean print,
                               String[] bookmarks, String type, boolean onlyDataComponents,
                               CSVConfig csvConfig, ExportResponse response,
                               Map<String, String[]> parameters, String sessionId, String userAgent,
                               Principal principal) throws Exception
   {
      doExport(new ExportRequest(path, format, match, expandSelections, current,
         previewPrintLayout, print, bookmarks, type, onlyDataComponents, csvConfig, false,
         response, parameters, sessionId, userAgent, principal));
   }

   public void exportViewsheet(String path, int format, boolean match, boolean expandSelections,
                               boolean current, boolean previewPrintLayout, boolean print,
                               String[] bookmarks, String type, boolean onlyDataComponents,
                               CSVConfig csvConfig, boolean exportAllTabbedTables,
                               ExportResponse response, Map<String, String[]> parameters,
                               String sessionId, String userAgent, Principal principal)
      throws Exception
   {
      doExport(new ExportRequest(path, format, match, expandSelections, current,
         previewPrintLayout, print, bookmarks, type, onlyDataComponents, csvConfig,
         exportAllTabbedTables, response, parameters, sessionId, userAgent, principal));
   }

   private void doExport(ExportRequest req) throws Exception {
      int format = req.format;
      boolean match = req.matchLayout;
      String runtimeId;
      boolean exportEnabled = securityEngine.checkPermission(
         req.principal, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "Export", ResourceAction.READ);

      //if there is an outtype param, its value overrides the format value
      if(req.type != null) {
         format = getFormatNumberFromExtension(req.type);

         if(format == FileFormatInfo.EXPORT_TYPE_CSV) {
            match = false;
         }
      }

      if(!isExportAllowed(exportEnabled, req.previewPrintLayout, format)) {
         LOG.error(
            "Failed to export viewsheet since {} have no permission for viewsheet export.",
            req.principal.getName());
         IdentityID identityID = IdentityID.getIdentityIDFromKey(req.principal.getName());
         String user = identityID != null ? identityID.getName() : req.principal.getName();
         throw new MessageException(Catalog.getCatalog().getString(
            "viewer.viewsheet.exporting.failed", user), LogLevel.INFO, false);
      }

      RuntimeViewsheet rvs;
      AssetEntry entry = getPathAssetEntry(req.path, req.principal);
      boolean matchesAssetIdFormat = true;

      if(SUtil.isDefaultVSGloballyVisible() && entry != null) {
         entry = handleAttemptExportGloballyVisibleAsset(entry, format);
      }

      if(entry != null) {
         runtimeId = openForExport(entry, req.principal, req.parameters, req.sessionId,
                                   req.userAgent);
         rvs = viewsheetService.getViewsheet(runtimeId, req.principal);
      }
      else {
         runtimeId = req.path;
         matchesAssetIdFormat = false;
         rvs = viewsheetService.getViewsheet(runtimeId, req.principal);
      }

      Viewsheet vs = rvs.getViewsheet();

      if("CSV".equals(req.type) && vs != null && !hasCsvExportableTable(vs)) {
         throw new MessageException(Catalog.getCatalog().getString(
            "common.repletAction.exportFailed.cvs"));
      }

      resetTableDataMaps(rvs);

      boolean embedded = "embed".equalsIgnoreCase(SreeEnv.getProperty("pdf.output.attachment")) &&
         !matchesAssetIdFormat;

      try {
         exportViewsheet(
            rvs, format, match, req.expandSelections, req.current, req.previewPrintLayout,
            req.print, req.bookmarks, embedded, req.onlyDataComponents, req.csvConfig,
            req.exportAllTabbedTables, req.response, req.principal);
      }
      catch(Exception ex) {
         LOG.warn("Unable to complete export for {}", runtimeId);
         throw ex;
      }
      finally {
         if(matchesAssetIdFormat ||
            rvs != null && "true".equals(rvs.getProperty("_CLOSE_AFTER_EXPORT_")))
         {
            viewsheetService.closeViewsheet(runtimeId, req.principal);
         }
      }
   }

   /**
    * Opens the viewsheet the way an export needs it: through the Viewer open lifecycle, with MV
    * on demand off, and refreshed so every assembly holds its data. The runtime is closed again
    * if the refresh fails.
    *
    * @return the runtime id; the caller closes it.
    */
   public String openForExport(AssetEntry entry, Principal principal,
                               Map<String, String[]> paramMap, String sessionId,
                               String userAgent)
      throws Exception
   {
      String runtimeId = openViewsheet(entry, principal, paramMap, sessionId, userAgent);

      try {
         RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
         // disable mv on demand for exporting
         rvs.getViewsheet().getViewsheetInfo().setMVOnDemand(false);

         CommandDispatcher.withDummyDispatcher(principal, d -> {
            ChangedAssemblyList clist = this.coreLifecycleService.createList(false, d, rvs, null);
            coreLifecycleService.refreshViewsheet(rvs, rvs.getID(), null, d, false, true, true, clist);
            return null;
         });
      }
      catch(Exception | Error ex) {
         viewsheetService.closeViewsheet(runtimeId, principal);
         throw ex;
      }

      return runtimeId;
   }

   /**
    * Tables need to be reset as they may contain old format. The tables will be reloaded after
    * the css is updated in AbstractVSExporter.
    */
   public void resetTableDataMaps(RuntimeViewsheet rvs) {
      for(Assembly assembly : rvs.getViewsheet().getAssemblies()) {
         if(assembly instanceof TableDataVSAssembly) {
            rvs.getViewsheetSandbox().ifPresent(
               b -> b.resetDataMap(assembly.getAbsoluteName()));
         }
      }
   }

   public String openViewsheet(AssetEntry entry, Principal principal,
                               Map<String, String[]> paramMap, String sessionId, String userAgent)
      throws Exception
   {
      OpenViewsheetEvent openViewsheetEvent = new OpenViewsheetEvent();
      openViewsheetEvent.setViewer(true);
      openViewsheetEvent.setEntryId(entry.toIdentifier());
      openViewsheetEvent.setUserAgent(userAgent);

      StompHeaderAccessor stompHeaderAccessor = StompHeaderAccessor.create(StompCommand.SEND);
      stompHeaderAccessor.setUser(principal);
      stompHeaderAccessor.setSessionId(sessionId);
      VariableTable vt = parameterService.readParameters(paramMap);
      String execSessionId =
         sessionService.createSessionID(XSessionService.EXPORE_VIEW, entry.getName());

      return CommandDispatcher.withDummyDispatcher(principal, d -> {
         CoreLifecycleService.ProcessSheetResult result = coreLifecycleService.openViewsheet(
            viewsheetService, openViewsheetEvent, principal, null, null, entry, d, null,
            null, true, openViewsheetEvent.getDrillFrom(), vt,
            openViewsheetEvent.getFullScreenId(), execSessionId);
         return result.getId();
      });
   }

   /**
    * Whether a CSV export of the viewsheet would contain anything, i.e. it has at least one
    * table-data assembly CSV export writes. CSV export writes table data only, so without one
    * it produces an empty archive.
    */
   public boolean hasCsvExportableTable(Viewsheet vs) {
      return VSUtil.getTableDataAssemblies(vs, true)
         .stream()
         .anyMatch(CSVUtil::needExport);
   }

   public void exportViewsheet(RuntimeViewsheet rvs, int format, boolean match,
                               boolean expandSelections, boolean current,
                               boolean previewPrintLayout, boolean print, String[] bookmarks,
                               boolean embedded, ExportResponse response, Principal principal)
      throws Exception
   {
      exportViewsheet(rvs, format, match, expandSelections, current, previewPrintLayout, print,
         bookmarks, embedded, false, response, principal);
   }

   public void exportViewsheet(RuntimeViewsheet rvs, int format, boolean match,
                               boolean expandSelections, boolean current,
                               boolean previewPrintLayout, boolean print, String[] bookmarks,
                               boolean embedded, boolean onlyDataComponents,
                               ExportResponse response, Principal principal)
      throws Exception
   {
      exportViewsheet(rvs, format, match, expandSelections, current, previewPrintLayout, print,
         bookmarks, embedded, onlyDataComponents, null, response, principal);
   }

   public void exportViewsheet(RuntimeViewsheet rvs, int format, boolean match,
                               boolean expandSelections, boolean current,
                               boolean previewPrintLayout, boolean print, String[] bookmarks,
                               boolean embedded, boolean onlyDataComponents, CSVConfig csvConfig,
                               ExportResponse response, Principal principal)
      throws Exception
   {
      exportViewsheet(rvs, format, match, expandSelections, current, previewPrintLayout, print,
         bookmarks, embedded, onlyDataComponents, csvConfig, false, response, principal);
   }

   public void exportViewsheet(RuntimeViewsheet rvs, int format, boolean match,
                               boolean expandSelections, boolean current,
                               boolean previewPrintLayout, boolean print, String[] bookmarks,
                               boolean embedded, boolean onlyDataComponents, CSVConfig csvConfig,
                               boolean exportAllTabbedCrosstab, ExportResponse response,
                               Principal principal)
      throws Exception
   {
      beginExport(rvs, principal);

      try {
         // backstop for callers that already hold a runtime viewsheet, e.g. the public API
         // (Bug #81183); doExport() and the controller refuse earlier with the same message
         boolean exportEnabled = securityEngine.checkPermission(
            principal, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "Export", ResourceAction.READ);

         if(!isExportAllowed(exportEnabled, previewPrintLayout, format)) {
            LOG.error(
               "Failed to export viewsheet since {} have no permission for viewsheet export.",
               principal.getName());
            IdentityID identityID = IdentityID.getIdentityIDFromKey(principal.getName());
            String user = identityID != null ? identityID.getName() : principal.getName();
            throw new MessageException(Catalog.getCatalog().getString(
               "viewer.viewsheet.exporting.failed", user), LogLevel.INFO, false);
         }

         boolean expandEnabled = securityEngine.checkPermission(
            principal, ResourceType.VIEWSHEET_TOOLBAR_ACTION, "ExportExpandComponents",
            ResourceAction.READ);

         if(!match && !expandEnabled) {
            match = true;
         }

         doExportViewsheet(
            rvs, format, match, expandSelections, current, previewPrintLayout, print, bookmarks,
            embedded, onlyDataComponents, csvConfig, exportAllTabbedCrosstab, response, principal);
      }
      finally {
         rvs.endExport();
      }
   }

   /**
    * Claims the export of a runtime viewsheet, rejecting the request if another export of
    * it is already in progress (Bug #77227). Shared with ExportControllerService so the
    * viewer and API export paths cannot overlap on one runtime viewsheet. On success the
    * caller must call {@link RuntimeViewsheet#endExport()} in a finally.
    *
    * @throws ExportInProgressException if another export of this runtime viewsheet holds the
    *         claim. It is a {@code MessageException}, typed so a caller can report it as
    *         retryable (Bug #77597).
    */
   public static void beginExport(RuntimeViewsheet rvs, Principal principal) {
      if(!rvs.beginExport()) {
         throw new ExportInProgressException(Catalog.getCatalog(principal).getString(
            "viewer.viewsheet.exporting"), LogLevel.INFO, false);
      }
   }

   private void doExportViewsheet(RuntimeViewsheet rvs, int format, boolean match,
                                  boolean expandSelections, boolean current,
                                  boolean previewPrintLayout, boolean print, String[] bookmarks,
                                  boolean embedded, boolean onlyDataComponents, CSVConfig csvConfig,
                                  boolean exportAllTabbedCrosstab, ExportResponse response,
                                  Principal principal)
      throws Exception
   {
      PrintLayout tempLayout = rvs.getViewsheet().getLayoutInfo().getPrintLayout();
      boolean excelToCSV = false;
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return;
      }

      // update css format before executing the vs
      rvs.getViewsheet().updateCSSFormat(AbstractVSExporter.getFileType(format), null, box.get());

      String exportType = AbstractVSExporter.getFileType(format);

      // execute the vs to ensure script variable is available(variable is isolated for threads).
      // see code VSAScriptable#varMap
      CommandDispatcher.withDummyDispatcher(principal, d -> {
         ChangedAssemblyList clist = this.coreLifecycleService.createList(false, d, rvs, null);
         // do not reset the form table.
         ViewsheetSandbox.exportRefresh.set(true);
         // an export must not wait for an on-demand MV build: with the export format set the
         // sandbox falls back to a live query, same as the scheduled export.
         String prevFormat = box.get().getExportFormat();
         box.get().setExportFormat(exportType);

         try {
            coreLifecycleService.refreshViewsheet(rvs, rvs.getID(), null, d, false, true, true, clist);
         }
         finally {
            // Must clear even when refreshViewsheet throws -- otherwise this ThreadLocal is left
            // stuck true (PSM-004), which TableDataVSAScriptable/ViewsheetSandbox both read.
            ViewsheetSandbox.exportRefresh.set(false);
            box.get().setExportFormat(prevFormat);
         }

         return null;
      });

      if(format == FileFormatInfo.EXPORT_TYPE_EXCEL && CSVUtil.hasLargeDataTable(rvs)) {
         format = FileFormatInfo.EXPORT_TYPE_CSV;
         excelToCSV = true;
      }

      if(VsToReportConverter.getTempLayout(rvs.getID()) != null) {
         VsToReportConverter.removeTempLayout(rvs.getID());
      }

      VsToReportConverter.addTempLayout(rvs.getID(), tempLayout);

      String mime = getMime(format);
      String suffix = getSuffix(format);

      PrintLayout printLayout = null;
      bookmarks = filterBookmarks(bookmarks, rvs, principal);

      try {
         if(previewPrintLayout) {
            Viewsheet vs = rvs.getViewsheet();
            printLayout = vs.getLayoutInfo().getPrintLayout();
            PrintLayout temp = VsToReportConverter.getTempLayout(rvs.getID());
            vs.getLayoutInfo().setPrintLayout(temp);
         }

         if(response.isHttp()) {
            writeViewsheetExport(
               rvs, response, principal, format, previewPrintLayout, print,
               match, expandSelections, current, embedded, mime, suffix, bookmarks, onlyDataComponents,
               excelToCSV, csvConfig, exportAllTabbedCrosstab);
         }
         else {
            writeViewsheetExport(
               rvs, response.getOutputStream(), principal, format, previewPrintLayout, print, match,
               expandSelections, current, bookmarks, onlyDataComponents, csvConfig, null,
               response.getTableObserver(),
               excelToCSV, exportAllTabbedCrosstab, response.isAuditExport(),
               response.isFitCharts(), response::setImageOrigin);
         }
      }
      finally {
         // set back the vs printlayout, and remove the temp printlayout
         // of the rvs viewsheet.
         if(printLayout != null && previewPrintLayout) {
            rvs.getViewsheet().getLayoutInfo().setPrintLayout(printLayout);
            VsToReportConverter.removeTempLayout(rvs.getID());
         }

         if(!rvs.isDisposed()) {
            rvs.getViewsheetSandbox().ifPresent(
               b -> rvs.getViewsheet().updateCSSFormat(null, null, b));
         }
      }
   }

   private String[] filterBookmarks(String[] bookmarks, RuntimeViewsheet rvs, Principal principal) {
      if(bookmarks == null || bookmarks.length == 0) {
         return new String[0];
      }

      if(rvs.getEntry() == null) {
         return bookmarks;
      }

      VSBookmarkInfo[] allBookmarks =
         VSUtil.getBookmarks(rvs.getEntry().toIdentifier(),
         IdentityID.getIdentityIDFromKey(principal.getName()));
      List<String> allBookmarkNames = new ArrayList<>();

      for(VSBookmarkInfo vsBookmarkInfo : allBookmarks) {
         if(vsBookmarkInfo.getName().equals(VSBookmark.HOME_BOOKMARK)) {
            allBookmarkNames.add(vsBookmarkInfo.getName());
         }
         else if(vsBookmarkInfo.getOwner() == null ||
            principal != null && Tool.equals(vsBookmarkInfo.getOwner().convertToKey(), principal.getName()))
         {
            allBookmarkNames.add(vsBookmarkInfo.getName());
         }
         else {
            allBookmarkNames.add(vsBookmarkInfo.getName() + "(" +
                                    VSUtil.getUserAlias(vsBookmarkInfo.getOwner()) + ")");
         }
      }

      return Arrays.stream(bookmarks)
         .filter(Objects::nonNull)
         .filter(b -> allBookmarkNames.contains(b))
         .toArray(String[]::new);
   }

   /**
    * Attempting to export globally visible viewsheets requires passing underlying assetEntry
    */
   public AssetEntry handleAttemptExportGloballyVisibleAsset(AssetEntry entry, int format) throws MessageException {
      String curOrg = OrganizationManager.getInstance().getCurrentOrgID();
      boolean isSnapshot = Tool.equals(format, FileFormatInfo.EXPORT_TYPE_SNAPSHOT);
      boolean snapShotProhibited = false;

      try {
         if(Tool.equals(entry.getOrgID(), curOrg)) {
            if(!viewsheetService.getAssetRepository().containsEntry(entry)) {
               String defOrgFolder = OrganizationManager.getGlobalDefOrgFolderName();

               if(entry.getPath().contains(defOrgFolder)) {
                  String defOrgPath = entry.getPath()
                     .replace(defOrgFolder + "/", "");

                  AssetEntry globallyVisibleAssetEntry = new AssetEntry(
                     entry.getScope(), entry.getType(), defOrgPath, null, Organization.getDefaultOrganizationID());

                  if(viewsheetService.getAssetRepository().containsEntry(globallyVisibleAssetEntry)) {
                     if(!isSnapshot) {
                        return globallyVisibleAssetEntry;
                     }
                     else {
                        snapShotProhibited = true;
                     }
                  }
               }
            }

         }
      }
      catch(Exception e){
         //ignore
      }

      if(snapShotProhibited) {
         throw new MessageException(Catalog.getCatalog().getString(
            "deny.access.export.vso.globally.visible", entry), LogLevel.INFO, false);
      }

      return entry;
   }

   public static String getViewsheetFileName(AssetEntry entry) {
      return getFileName(entry, "ExportedViewsheet");
   }

   public static String getFileName(AssetEntry entry, String defaultName) {
      String name;

      if(entry != null && entry.getAlias() != null && !entry.getAlias().trim().isEmpty()) {
         name = entry.getAlias();
      }
      else if(entry != null && entry.getName() != null && !entry.getName().trim().isEmpty()) {
         name = entry.getName();
      }
      else {
         name = defaultName;
      }

      return name;
   }

   private static final int MAX_FILE_NAME_LENGTH = 60;

   public static void setResponseHeader(ExportResponse response, String suffix,
                                  String disposition, String name, String mime)
   {
      // file name too long will cause problem in office 2010
      // @see bug1393467998696
      // the limit applies to the decoded name (incl. extension) in code points, not to the
      // percent-encoded string, so CJK names are not cut to a few characters (bug #79670)
      String name0 = name;
      String decoded = Tool.normalizeFileName(name0 + "." + suffix, true);

      while(decoded.codePointCount(0, decoded.length()) > MAX_FILE_NAME_LENGTH) {
         int count = name0.codePointCount(0, name0.length());

         if(count <= 1) {
            break;
         }

         name0 = name0.substring(0, name0.offsetByCodePoints(0, count - 1));
         decoded = Tool.normalizeFileName(name0 + "." + suffix, true);
      }

      // encode once, with the same flags whether or not the name was cut
      String fileName = Tool.encodeURL(decoded).replaceAll("'", "%27");

      response.setHeader("Content-disposition", StringUtils.normalizeSpace(disposition) +
         "; filename*=utf-8''" + StringUtils.normalizeSpace(fileName) +
         "; filename=\"" + StringUtils.normalizeSpace(fileName) + "\"");

      response.setHeader("extension", StringUtils.normalizeSpace(suffix));
      // @by yuz, avoid IE bugs for MS Office
      response.setHeader("Cache-Control", "");
      response.setHeader("Pragma", "");
      response.setContentType(mime);
   }

   /**
    * Test of path matches one of the path patterns:
    * /assetId
    * /user/{username}/path
    * /global/path
    * @param path the path to be tested and used to create AssetEntry
    * @return new AssetEntry if path matches specified format otherwise null
    */
   public static AssetEntry getPathAssetEntry(String path, Principal principal) {
      AssetEntry entry = null;
      Matcher matcher;

      if(path.matches("[14]\\Q^\\E128\\Q^\\E.+\\Q^\\E.+")) {
         //get user from the runtimeId
         entry = AssetEntry.createAssetEntry(path, ((XPrincipal) principal).getOrgId());
      }
      else if((matcher = GLOBAL_PATH_PATTERN.matcher(path)).matches()) { // NOSONAR
         entry = new AssetEntry(
            AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, matcher.group(1), null);
      }
      else if((matcher = USER_PATH_PATTERN.matcher(path)).matches()) { // NOSONAR
         // must be 'user', {username}, and {path} components
         entry = new AssetEntry(
            AssetRepository.USER_SCOPE, AssetEntry.Type.VIEWSHEET, matcher.group(2),
            IdentityID.getIdentityIDFromKey(matcher.group(1)));
      }

      return entry;
   }


   public static String getMime(int format) {
      String mime = "application/octet-stream";

      switch(format) {
      case FileFormatInfo.EXPORT_TYPE_EXCEL:
         return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
      case FileFormatInfo.EXPORT_TYPE_POWERPOINT:
         return "application/vnd.openxmlformats-officedocument.presentationml.presentation";
      case FileFormatInfo.EXPORT_TYPE_PDF:
         return "application/pdf";
      case FileFormatInfo.EXPORT_TYPE_PNG:
         return "image/png";
      case FileFormatInfo.EXPORT_TYPE_SNAPSHOT:
         break;
      case FileFormatInfo.EXPORT_TYPE_HTML:
         break;
      case FileFormatInfo.EXPORT_TYPE_CSV:
            break;
      default:
         throw new RuntimeException("Unsupport file format: " + format);
      }

      return mime;
   }

   public static String getSuffix(int format) {
      switch(format) {
      case FileFormatInfo.EXPORT_TYPE_EXCEL:
         return "xlsx";
      case FileFormatInfo.EXPORT_TYPE_POWERPOINT:
         return "pptx";
      case FileFormatInfo.EXPORT_TYPE_PDF:
         return "pdf";
      case FileFormatInfo.EXPORT_TYPE_PNG:
         return "png";
      case FileFormatInfo.EXPORT_TYPE_SNAPSHOT:
         return "vso";
      case FileFormatInfo.EXPORT_TYPE_HTML:
         return "html";
      case FileFormatInfo.EXPORT_TYPE_CSV:
         return "zip";
      default:
         throw new RuntimeException("Unsupport file format: " + format);
      }
   }

   /**
    * Gets the Content-disposition value for an export. Shared with
    * ExportControllerService.exportViewsheet() so the viewer and Composer export paths
    * cannot disagree about whether a PDF opens in the browser or downloads.
    *
    * @param format   the export format, one of the FileFormatInfo.EXPORT_TYPE_* constants.
    * @param preview  <tt>true</tt> if the viewsheet is being previewed.
    * @param embedded <tt>true</tt> if the "pdf.output.attachment" property is "embed" and the
    *                 export is not addressed by asset ID.
    * @param print    <tt>true</tt> if this export feeds the print flow.
    *
    * @return "inline" or "attachment".
    */
   public static String getContentDisposition(int format, boolean preview, boolean embedded,
                                              boolean print)
   {
      return !preview && FileFormatInfo.EXPORT_TYPE_PDF == format &&
         embedded || print ? "inline" : "attachment";
   }

   private void writeViewsheetExport(RuntimeViewsheet rvs, ExportResponse response,
                                     Principal principal, int format, boolean previewPrintLayout,
                                     boolean print, boolean match, boolean expandSelections,
                                     boolean current, boolean embedded, String mime, String suffix,
                                     String[] bookmarks, boolean onlyDataComponents,
                                     boolean excelToCSV, CSVConfig csvConfig,
                                     boolean exportAllTabbedCrosstab)
      throws Exception
   {
      String name = getViewsheetFileName(rvs.getEntry());
      String disposition = getContentDisposition(format, rvs.isPreview(), embedded, print);

      if(!print) {
         setResponseHeader(response, suffix, disposition, name, mime);
      }
      else {
         response.setContentType(mime);
      }

      if(format == FileFormatInfo.EXPORT_TYPE_SNAPSHOT) {
         // @by Chris Spagnoli, for Bug #7141
         // Set Content-disposition for snapshot exports, otherwise certain browsers
         // (Chrome, Safari, older IE) will mangle any special characters in file name.
         response.setHeader("extension", "vso");
      }

      // When excel data is large, export excel first and add it to csv zip.
      if(excelToCSV) {
         int fmt = FileFormatInfo.EXPORT_TYPE_EXCEL;
         File tmpDir = this.createTmpDir();
         String excel = rvs.getEntry().getName() + ".xlsx";
         File excelFile = fileSystemService.getFile(tmpDir.getPath(), excel);

         // export to excel.
         try(OutputStream out = new FileOutputStream(excelFile)) {
            writeViewsheetExport(rvs, out, principal, fmt, previewPrintLayout, print, match,
               expandSelections,  current, bookmarks, onlyDataComponents, csvConfig, null, null, true,
               false, true, response.isFitCharts());
         }

         // export to csv. add the excel file to csv zip.
         try(TempFile tempFile = new TempFile(rvs.getID(), fileSystemService)) {
            tempFile.write(out -> {
               writeViewsheetExport(rvs, out, principal, format,  previewPrintLayout, print,
                  false, expandSelections, current, bookmarks, onlyDataComponents, csvConfig,
                     excelFile, null, true, false, true, response.isFitCharts());
            });

            response.setContentLength(tempFile.getLength());
            tempFile.copyTo(response);
         }

         return;
      }

      try(TempFile tempFile = new TempFile(rvs.getID(), fileSystemService)) {
         tempFile.write(out -> {
            writeViewsheetExport(
                    rvs, out, principal, format,  previewPrintLayout, print, match,
                    expandSelections, current, bookmarks, onlyDataComponents, csvConfig,
                    null, null, false, exportAllTabbedCrosstab, true, response.isFitCharts());
         });

         response.setContentLength(tempFile.getLength());
         tempFile.copyTo(response);
      }
   }

   private File createTmpDir() throws IOException {
      String uuid =  UUID.randomUUID().toString();
      String dir = fileSystemService.getCacheDirectory() + File.separator + uuid;
      File tmpDir = fileSystemService.getFile(dir);

      if(!tmpDir.mkdir()) {
         LOG.warn(
                 "Failed to create temporary directory: " + tmpDir);
      }

      return tmpDir;
   }

   private void writeViewsheetExport(RuntimeViewsheet rvs, OutputStream out, Principal principal,
                                     int format, boolean previewPrintLayout, boolean print,
                                     boolean match, boolean expandSelections, boolean current,
                                     String[] bookmarks, boolean onlyDataComponents,
                                     CSVConfig csvConfig, File excelFile,
                                     BiConsumer<String, TableLens> tableObserver,
                                     boolean excelToCSV,
                                     boolean exportAllTabbedTables)
      throws Exception
   {
      writeViewsheetExport(rvs, out, principal, format, previewPrintLayout, print, match,
         expandSelections, current, bookmarks, onlyDataComponents, csvConfig, excelFile,
         tableObserver, excelToCSV, exportAllTabbedTables, true, false);
   }

   private void writeViewsheetExport(RuntimeViewsheet rvs, OutputStream out, Principal principal,
                                     int format, boolean previewPrintLayout, boolean print,
                                     boolean match, boolean expandSelections, boolean current,
                                     String[] bookmarks, boolean onlyDataComponents,
                                     CSVConfig csvConfig, File excelFile,
                                     BiConsumer<String, TableLens> tableObserver,
                                     boolean excelToCSV,
                                     boolean exportAllTabbedTables, boolean audit,
                                     boolean fitCharts)
      throws Exception
   {
      writeViewsheetExport(rvs, out, principal, format, previewPrintLayout, print, match,
         expandSelections, current, bookmarks, onlyDataComponents, csvConfig, excelFile,
         tableObserver, excelToCSV, exportAllTabbedTables, audit, fitCharts, null);
   }

   private void writeViewsheetExport(RuntimeViewsheet rvs, OutputStream out, Principal principal,
                                     int format, boolean previewPrintLayout, boolean print,
                                     boolean match, boolean expandSelections, boolean current,
                                     String[] bookmarks, boolean onlyDataComponents,
                                     CSVConfig csvConfig, File excelFile,
                                     BiConsumer<String, TableLens> tableObserver,
                                     boolean excelToCSV,
                                     boolean exportAllTabbedTables, boolean audit,
                                     boolean fitCharts, Consumer<Point> imageOriginConsumer)
      throws Exception
   {
      if(format == FileFormatInfo.EXPORT_TYPE_SNAPSHOT) {
         writeSnapshotExport(rvs, out);
      }
      else {
         VSExporter exporter = AbstractVSExporter.getVSExporter(
                    format, PortalThemesManager.getColorTheme(), out, print, csvConfig);

         // mirrors ExportControllerService: the guard is opt-in so the Viewer, Composer and
         // scheduler exports are unchanged; the external-service routes ask for it through the config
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

         if(tableObserver != null && exporter instanceof AbstractVSExporter) {
            ((AbstractVSExporter) exporter).setTableObserver(tableObserver);
         }

         if(fitCharts && exporter instanceof AbstractVSExporter) {
            ((AbstractVSExporter) exporter).setFitCharts(true);
         }

         writeViewsheetExport(rvs, exporter, principal, match, expandSelections, current, bookmarks,
            onlyDataComponents, previewPrintLayout, audit);

         // the images of several states are stacked, so no single origin applies to them
         if(imageOriginConsumer != null && exporter instanceof PNGVSExporter &&
            (current ? 1 : 0) + bookmarks.length == 1)
         {
            imageOriginConsumer.accept(((PNGVSExporter) exporter).getImageOrigin());
         }
      }
   }

   private void writeSnapshotExport(RuntimeViewsheet rvs, OutputStream out) throws Exception {
      SnapshotVSExporter sexporter = new SnapshotVSExporter(rvs);
      sexporter.setLogExport(true);
      sexporter.write(out);
   }

   private void writeViewsheetExport(RuntimeViewsheet rvs, VSExporter exporter, Principal principal,
                                     boolean match, boolean expandSelections,
                                     boolean current, String[] bookmarks,
                                     boolean onlyDataComponents, boolean previewPrintLayout)
      throws Exception
   {
      writeViewsheetExport(rvs, exporter, principal, match, expandSelections, current, bookmarks,
         onlyDataComponents, previewPrintLayout, true);
   }

   private void writeViewsheetExport(RuntimeViewsheet rvs, VSExporter exporter, Principal principal,
                                     boolean match, boolean expandSelections,
                                     boolean current, String[] bookmarks,
                                     boolean onlyDataComponents, boolean previewPrintLayout,
                                     boolean audit)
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

      // an internal render (ExportResponse.setAuditExport(false)) is not a requested export, so
      // it leaves no execution or Export History record
      exporter.setLogExecution(audit);
      exporter.setLogExport(audit);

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
                        exportBox = new ViewsheetSandbox(null, cviewsheet, vmode, rbox.get().getUser(),
                           false, rbox.get().getAssetEntry(), null);
                        createdBoxes.add(exportBox);

                        if(exportBox.getAssetQuerySandbox() != null) {
                           exportBox.getAssetQuerySandbox().refreshVariableTable(rbox.get().getVariableTable());
                        }

                        exportBox.reset(new ChangedAssemblyList());
                        exportBox.prepareMVCreation();
                        exportBox.getScope().prepareVariables(rbox.get().getVariableTable());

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
                     // rvs.setViewsheet() (unlike the sandbox-level setViewsheet() call directly
                     // above, which was deliberately passed resetRuntime=false) has no resetRuntime
                     // parameter and unconditionally forces ViewsheetSandbox.resetRuntime() --
                     // clearing parametersApplied even though the viewsheet content itself is back
                     // to where it started. Left alone, the next input-assembly refresh
                     // (VSInputService.refreshVS0 -> reset(clist), initing=true) would treat that as
                     // "not yet initialized" and let applyParameterToInput() silently reapply a
                     // stale VariableTable snapshot over a selection change that already landed
                     // correctly -- same class of bug as #74220 (see markParametersApplied()'s own
                     // javadoc), just triggered by this export swap instead of an undo/redo
                     // restore. Restore the latch immediately after, exactly as
                     // RuntimeViewsheet.restoreCheckpoint0() does for #74220.
                     // (Redmine #76699 VFO-017 mechanism 2)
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
      // overwrite bookmark-restored assembly selections (checkbox, radio button, etc.).
      // Also clear the bare variable-name key used by $(varname)-bound assemblies. (74212)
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

   /**
    * Whether a viewsheet export may proceed. The Export toolbar action is required, except
    * that the print preview flag exempts a PDF export (the viewer Print button and the
    * composer print layout preview send only the default PDF format). Any other effective
    * format (after the outtype override) needs Export even when the flag is set.
    */
   public static boolean isExportAllowed(boolean exportEnabled, boolean previewPrintLayout,
                                         int format)
   {
      return exportEnabled || previewPrintLayout && format == FileFormatInfo.EXPORT_TYPE_PDF;
   }

   public static int getFormatNumberFromExtension(String ext) {
      if(ext == null) {
         throw new RuntimeException("Unsupported output type: null");
      }

      switch(ext.toLowerCase()) {
      case "xlsx":
      case "xls":
         return FileFormatInfo.EXPORT_TYPE_EXCEL;
      case "pptx":
      case "ppt":
         return FileFormatInfo.EXPORT_TYPE_POWERPOINT;
      case "pdf":
         return FileFormatInfo.EXPORT_TYPE_PDF;
      case "vso":
         return FileFormatInfo.EXPORT_TYPE_SNAPSHOT;
      case "html":
         return FileFormatInfo.EXPORT_TYPE_HTML;
      case "png":
         return FileFormatInfo.EXPORT_TYPE_PNG;
      case "csv":
         return FileFormatInfo.EXPORT_TYPE_CSV;
      default:
         throw new RuntimeException("Unsupported output type: " + ext);
      }
   }

   // keep cases in sync with getFormatNumberFromExtension
   public static boolean isSupportedExportType(String ext) {
      if(ext == null) {
         return false;
      }

      switch(ext.toLowerCase()) {
      case "xlsx":
      case "xls":
      case "pptx":
      case "ppt":
      case "pdf":
      case "vso":
      case "html":
      case "png":
      case "csv":
         return true;
      default:
         return false;
      }
   }

   public static final int EXCEL_MAX_ROW = 50000;
   public static final int EXCEL_LIMIT_ROW = 5000;
   private final ViewsheetService viewsheetService;
   private final CoreLifecycleService coreLifecycleService;
   private final ParameterService parameterService;
   private final SecurityEngine securityEngine;
   private final XSessionService sessionService;
   private final FileSystemService fileSystemService;

   private static final Logger LOG = LoggerFactory.getLogger(VSExportService.class);
   private static final Pattern USER_PATH_PATTERN = Pattern.compile("^user/([^/]+)/(.+)$");
   private static final Pattern GLOBAL_PATH_PATTERN = Pattern.compile("^global/(.+)$");

   private static final class TempFile implements Closeable {
      TempFile(String id, FileSystemService fileSystemService) {
         this.fileSystemService = fileSystemService;
         file = fileSystemService.getCacheTempFile(Tool.normalizeFileName(id), "export");
      }

      public void write(IOConsumer fn) throws Exception {
         try(OutputStream output = new FileOutputStream(file)) {
            fn.write(output);
         }
      }

      public OutputStream getOutputStream() throws IOException {
         return new FileOutputStream(file);
      }

      public int getLength() {
         return (int) file.length();
      }

      public void copyTo(ExportResponse response) throws IOException {
         try(OutputStream output = response.getOutputStream()) {
            Files.copy(file.toPath(), output);
         }
         catch(IOException ioe) {
            String msg = ioe.getMessage();

            if(msg != null &&
               !msg.contains("ClientAbortException") &&
               !ioe.getClass().getName().contains("ClientAbortException"))
            {
               LOG.debug("Failed to write response data", ioe);
            }
            else {
               throw ioe;
            }
         }
      }

      @Override
      public void close() throws IOException {
         try {
            fileSystemService.deleteFile(file.getAbsolutePath());
         }
         catch(NoSuchFileException ex) {
            // ignore
         }
      }

      private final FileSystemService fileSystemService;
      private final File file;
   }

   @FunctionalInterface
   private interface IOConsumer {
      void write(OutputStream output) throws Exception;
   }
}
