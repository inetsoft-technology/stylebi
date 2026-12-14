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
package inetsoft.web.wiz.viewsheet;

import inetsoft.report.composition.event.AssetEventUtil;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.SecurityException;
import inetsoft.web.AutoSaveUtils;
import inetsoft.web.composer.model.vs.ColumnOptionDialogModel;
import inetsoft.web.composer.model.vs.EditorModel;
import inetsoft.web.composer.vs.controller.VSLayoutService;
import inetsoft.web.wiz.WizUtil;
import inetsoft.web.wiz.service.ExportCellCapScanner;
import inetsoft.web.wiz.pairing.*;
import inetsoft.web.wiz.viewsheet.model.LayoutModel;
import inetsoft.web.wiz.viewsheet.model.ParameterModel;
import inetsoft.web.wiz.viewsheet.model.ViewsheetModel;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.asset.AssetContent;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.Worksheet;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.uql.viewsheet.GaugeVSAssembly;
import inetsoft.uql.viewsheet.TableDataVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.VSBookmark;
import inetsoft.uql.viewsheet.VSBookmarkInfo;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.report.io.csv.CSVConfig;
import inetsoft.report.io.viewsheet.excel.CSVUtil;
import inetsoft.util.Catalog;
import inetsoft.util.InvalidUserException;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.util.audit.AuditRecordUtils;
import inetsoft.util.audit.BookmarkRecord;
import inetsoft.util.gui.ObjectInfo;
import inetsoft.util.script.ScriptException;
import inetsoft.web.composer.ws.dialog.WorksheetPropertyDialogService;
import inetsoft.web.admin.content.repository.RepletRegistryService;
import inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService;
import inetsoft.web.adhoc.model.FontInfo;
import inetsoft.web.viewsheet.command.MessageCommand;
import inetsoft.web.viewsheet.event.ImmutableVSEditBookmarkEvent;
import inetsoft.web.viewsheet.event.VSEditBookmarkEvent;
import inetsoft.web.viewsheet.model.VSBookmarkInfoModel;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.VSBookmarkService;
import inetsoft.web.viewsheet.service.ExportInProgressException;
import inetsoft.web.viewsheet.controller.AssemblyImageService;
import inetsoft.web.viewsheet.service.ExportResponse;
import inetsoft.web.viewsheet.service.VSExportService;
import inetsoft.web.wiz.script.InFlightViewsheetExport;
import inetsoft.web.wiz.script.ScriptImageService;
import inetsoft.web.wiz.service.WizRenderHoldsExportException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * REST surface for agent-driven viewsheet layout editing.
 *
 * <p>Validation and delegation only — every mutation goes through the Composer's own services
 * via {@link ViewsheetSessionService}, which supplies the capturing dispatcher, the checkpoint,
 * and the browser broadcast.
 */
@RestController
public class ViewsheetAssemblyAgentController {
   private static final Logger LOG = LoggerFactory.getLogger(ViewsheetAssemblyAgentController.class);
   // ported from FormValidators.bookmarkSpecialCharacters (shared/util/form-validators.ts)
   private static final java.util.regex.Pattern BOOKMARK_NAME =
      java.util.regex.Pattern.compile("^[a-zA-Z0-9\\u4e00-\\u9fa5@$& _+\\-]*$");
   private static final java.util.regex.Pattern BOOKMARK_DATE_TIME_NAME =
      java.util.regex.Pattern.compile("^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\w*$");
   private static final java.util.regex.Pattern BOOKMARK_DATE_NAME =
      java.util.regex.Pattern.compile("^\\d{4}-\\d{2}-\\d{2}\\w*$");
   private static final java.util.regex.Pattern BOOKMARK_TIME_NAME =
      java.util.regex.Pattern.compile("^\\d{2}:\\d{2}:\\d{2}\\w*$");

   @Autowired
   public ViewsheetAssemblyAgentController(SheetAgentFeature feature,
                                   SheetJoinService joinService,
                                   SheetSessionService sessionService,
                                   ViewsheetSessionService sessions,
                                   ViewsheetReadService readService,
                                   ViewsheetEditService editService,
                                   ViewsheetFormatService formatService,
                                   ScriptImageService imageService,
                                   AssemblyPropertyService propertyService,
                                   SheetPropertyService sheetPropertyService,
                                   AssemblyHyperlinkService hyperlinkService,
                                   ChartElementService chartElementService,
                                   ChartRegionPropertyService chartRegionService,
                                   ChartTargetLineService chartTargetLineService,
                                   HierarchyDimensionService hierarchyDimensionService,
                                   AssemblyConditionService conditionService,
                                   AssemblyHighlightService highlightService,
                                   DateComparisonService comparisonService,
                                   AssemblyConvertService convertService,
                                   SelectionRuntimeService selectionService,
                                   CalendarDisplayService calendarService,
                                   InputValueService inputService,
                                   AssemblyMaxModeService maxModeService,
                                   SelectionLayoutService selectionLayoutService,
                                   FormTableRowService formTableRowService,
                                   FormTableImportService formTableImportService,
                                   EmbeddedTableCellService embeddedTableCellService,
                                   ColumnOptionService columnOptionService,
                                   ParameterCollectionService parameterCollectionService,
                                   ParameterValueService parameterValueService,
                                   ViewsheetService viewsheetService,
                                   SheetAgentBroadcastService broadcast,
                                   SheetOpenService openService,
                                   LayoutSessionService layoutSessionService,
                                   LayoutReadService layoutReadService,
                                   PrintDeviceLayoutPropertyService printDeviceLayoutPropertyService,
                                   LayoutMutationService layoutMutationService,
                                   LayoutUndoService layoutUndoService,
                                   VSBookmarkService vsBookmarkService,
                                   VSExportService exportService,
                                   SecurityEngine securityEngine,
                                   ViewsheetPropertyDialogService viewsheetPropertyDialogService,
                                   RepletRegistryService repletRegistryService,
                                   ViewsheetImageUploadService imageUploadService)
   {
      this.imageUploadService = imageUploadService;
      this.repletRegistryService = repletRegistryService;
      this.feature = feature;
      this.joinService = joinService;
      this.sessionService = sessionService;
      this.sessions = sessions;
      this.readService = readService;
      this.editService = editService;
      this.formatService = formatService;
      this.imageService = imageService;
      this.propertyService = propertyService;
      this.sheetPropertyService = sheetPropertyService;
      this.hyperlinkService = hyperlinkService;
      this.chartElementService = chartElementService;
      this.chartRegionService = chartRegionService;
      this.chartTargetLineService = chartTargetLineService;
      this.hierarchyDimensionService = hierarchyDimensionService;
      this.conditionService = conditionService;
      this.highlightService = highlightService;
      this.comparisonService = comparisonService;
      this.convertService = convertService;
      this.selectionService = selectionService;
      this.calendarService = calendarService;
      this.inputService = inputService;
      this.outputValueService = new OutputValueService(sessions);
      this.maxModeService = maxModeService;
      this.selectionLayoutService = selectionLayoutService;
      this.formTableRowService = formTableRowService;
      this.formTableImportService = formTableImportService;
      this.embeddedTableCellService = embeddedTableCellService;
      this.columnOptionService = columnOptionService;
      this.parameterCollectionService = parameterCollectionService;
      this.parameterValueService = parameterValueService;
      this.viewsheetService = viewsheetService;
      this.broadcast = broadcast;
      this.openService = openService;
      this.layoutSessionService = layoutSessionService;
      this.layoutReadService = layoutReadService;
      this.printDeviceLayoutPropertyService = printDeviceLayoutPropertyService;
      this.layoutMutationService = layoutMutationService;
      this.layoutUndoService = layoutUndoService;
      this.vsBookmarkService = vsBookmarkService;
      this.exportService = exportService;
      this.securityEngine = securityEngine;
      this.viewsheetPropertyDialogService = viewsheetPropertyDialogService;
   }

   public record JoinRequest(String code) {}
   /**
    * @param sheetType     the runtime's own type, {@code viewsheet} or {@code worksheet} — NOT the
    *                      plugin that asked. Binding and script both drive a viewsheet runtime, and
    *                      without this the client had to label the session from its own name, which is
    *                      how one open viewsheet came to hold several unrelated sessions.
    * @param editorContext the script/formula location this session is scoped to, or {@code null}
    *                      for a whole-sheet ("Connect to Claude" toolbar) session
    * @param sheetLabel    best-effort human-readable label for the sheet (e.g. its Composer tab
    *                      title), sourced from {@code AssetEntry.toView()} — {@code null} if it
    *                      could not be resolved (or, for {@link #openBaseWorksheet}, not resolved
    *                      at all — that path does not go through {@link SheetJoinService#join})
    * @param concurrentSessionCount how many sessions (including this one) are live on the exact
    *                      same runtime right now (PSM-001 Change B) — self-inclusive, so a solo
    *                      join reports {@code 1}, never {@code 0}; advisory only, never a reason
    *                      this join itself would be refused. {@code null} for
    *                      {@link #openBaseWorksheet}/{@link #createViewsheet}, same as
    *                      {@code sheetLabel} — those mint a brand-new runtime directly rather than
    *                      going through {@link SheetJoinService#join}, so there is no co-occupancy
    *                      computation to report (a freshly-minted runtime cannot yet have another
    *                      session on it).
    * @param connectionMode {@code "VIEWER"} when the joined runtime is a portal Viewer runtime
    *                      (the session is read + export only, see {@code ViewerModePolicy}),
    *                      otherwise {@code "PAIRED"}. Always {@code "PAIRED"} on the responses
    *                      that open a brand-new design runtime ({@link #openBaseWorksheet},
    *                      {@link #createViewsheet}). A client that predates the field ignores it.
    */
   public record JoinResponse(String sessionToken, String runtimeId, String ownerIdentity,
                              String sheetType, EditorContext editorContext, String sheetLabel,
                              Integer concurrentSessionCount, String connectionMode) {
      /**
       * Back-compat constructor predating {@code connectionMode} -- defaults it to
       * {@code "PAIRED"} (a design session), the only mode there was, so every hand-built
       * {@code new JoinResponse(...)} that opens a design runtime stays as it was.
       */
      public JoinResponse(String sessionToken, String runtimeId, String ownerIdentity,
                          String sheetType, EditorContext editorContext, String sheetLabel,
                          Integer concurrentSessionCount)
      {
         this(sessionToken, runtimeId, ownerIdentity, sheetType, editorContext, sheetLabel,
              concurrentSessionCount, JoinSession.ConnectionMode.PAIRED.name());
      }
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/join")
   public JoinResponse join(@RequestBody JoinRequest body, Principal user) throws PairingException {
      requireEnabled();
      SheetJoinService.JoinOutcome outcome = joinService.join(body.code(), user);
      JoinSession session = outcome.session();
      return new JoinResponse(session.sessionToken(), session.runtimeId(), session.ownerIdentity(),
                              session.sheetType().name().toLowerCase(), session.editorContext(),
                              outcome.sheetLabel(), outcome.concurrentSessionCount(),
                              session.connectionMode().name());
   }

   /** {@code force} closes a worksheet session already held for this identity instead of
    *  refusing; absent (including a body-less request from a client predating this field) means
    *  false, matching every other {@code force} request record on this controller. */
   public record OpenBaseWorksheetRequest(Boolean force) {}

   /**
    * Opens the base worksheet of the viewsheet paired to {@code sessionToken} and pairs a new
    * session for it. {@link SheetOpenService} performs every guard and the browser broadcast;
    * this endpoint only translates its {@link JoinSession} into the same join shape {@link #join}
    * returns, with {@code sheetType} read off the session rather than assumed by the caller.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/open-base-worksheet")
   public JoinResponse openBaseWorksheet(@PathVariable String sessionToken,
                                          @RequestBody(required = false) OpenBaseWorksheetRequest body,
                                          Principal user)
      throws Exception
   {
      requireEnabled();
      boolean force = body != null && Boolean.TRUE.equals(body.force());
      JoinSession session = openService.openBaseWorksheet(sessionToken, user, force);
      return new JoinResponse(session.sessionToken(), session.runtimeId(), session.ownerIdentity(),
                              session.sheetType().name().toLowerCase(), session.editorContext(), null,
                              null);
   }

   /**
    * Request body for the create-viewsheet endpoint.
    *
    * @param fromSessionToken the already-paired session (worksheet or viewsheet) whose browser
    *                         connection the new session reuses
    * @param path             see {@link AttachBaseWorksheetRequest#path}
    * @param scope            see {@link AttachBaseWorksheetRequest#scope}
    * @param type             see {@link AttachBaseWorksheetRequest#type}; when this and
    *                         {@code path}/{@code datasource}/{@code table} are all {@code null},
    *                         defaults to the acting session's own worksheet (requires the acting
    *                         session to be a worksheet session)
    * @param datasource       see {@link AttachBaseWorksheetRequest#datasource}
    * @param table            see {@link AttachBaseWorksheetRequest#table}
    */
   public record CreateViewsheetRequest(String fromSessionToken, String path, String scope,
                                        String type, String datasource, String table) {}

   /**
    * {@code create_viewsheet}. Mints a brand-new viewsheet, bound to a worksheet/logical
    * model/physical table, and pairs the caller to it directly — no new pairing code needed, and
    * the browser visually follows along in the currently-open Composer window — by reusing the
    * ALREADY-PAIRED session named by {@code fromSessionToken} (worksheet or viewsheet, either is
    * accepted). If none of type/path/datasource/table are given, defaults to the acting session's
    * own worksheet (only valid when that session is a worksheet session that has already been
    * saved).
    *
    * <p>Closes the create half of PVA-007/bug 76332 that {@code attach_base_worksheet} (#4900)
    * explicitly deferred.</p>
    *
    * @throws PairingException naming the specific problem: no acting session, no live browser
    *                          connection on it, an unresolvable data source, or a permission
    *                          failure.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/create")
   public JoinResponse createViewsheet(@RequestBody CreateViewsheetRequest body, Principal user)
      throws Exception
   {
      requireEnabled();

      if(!(user instanceof XPrincipal xp)) {
         throw new PairingException("Cannot create viewsheet: agent principal is not an " +
                                    "XPrincipal (" + user.getClass().getName() + ")");
      }

      AssetEntry dataSource = null;

      if(body != null && (body.type() != null || body.path() != null ||
         body.datasource() != null || body.table() != null))
      {
         try {
            dataSource = resolveDataSourceEntry(body.type(), body.path(), body.scope(),
               body.datasource(), body.table(), xp,
               () -> inetsoft.uql.asset.internal.AssetUtil.getAssetRepository(false));
         }
         catch(PairingException e) {
            throw e;
         }
         catch(Exception e) {
            throw new PairingException("Failed to create viewsheet: " + e.getMessage(), e);
         }
      }

      JoinSession session;

      try {
         session = openService.createViewsheet(
            body == null ? null : body.fromSessionToken(), user, dataSource);
      }
      catch(IllegalArgumentException e) {
         throw new PairingException(e.getMessage(), e);
      }

      // sheetLabel: null, same as openBaseWorksheet -- the newly-created viewsheet is untitled and
      // unsaved, so there is no resolvable human-readable identity for it yet. concurrentSessionCount:
      // null for the same reason as openBaseWorksheet's -- see the field's javadoc above.
      return new JoinResponse(session.sessionToken(), session.runtimeId(), session.ownerIdentity(),
                              session.sheetType().name().toLowerCase(), session.editorContext(),
                              null, null);
   }

   /**
    * Request body for the open-sheet endpoint.
    *
    * @param fromSessionToken the already-paired session (worksheet or viewsheet) whose browser
    *                         connection the opened sheet reuses
    * @param type             {@code viewsheet} or {@code worksheet}
    * @param path             the saved asset's repository path, e.g. {@code "Sales/Dashboard"}
    * @param scope            {@code global} (default) or {@code user}
    * @param force            worksheets only: close the worksheet session already held instead of
    *                         refusing
    */
   public record OpenSheetRequest(String fromSessionToken, String type, String path, String scope,
                                  Boolean force) {}

   /**
    * The {@link JoinResponse} fields plus {@code warnings}: what loading a worksheet reported
    * (an outer mirror that could not be refreshed from its source, a worksheet locked by another
    * user). Empty for a clean open and always empty for a viewsheet.
    */
   public record OpenSheetResponse(String sessionToken, String runtimeId, String ownerIdentity,
                                   String sheetType, EditorContext editorContext,
                                   String sheetLabel, Integer concurrentSessionCount,
                                   List<String> warnings) {}

   /**
    * {@code open_viewsheet} / {@code open_worksheet}. Opens a SAVED viewsheet or worksheet by path
    * into a new runtime and pairs the caller to it through the ALREADY-PAIRED session named by
    * {@code fromSessionToken}, with the same permission checks as the Composer's own Open (see
    * {@link SheetOpenService#openSavedSheet}). The asset is named only by {@code type}, {@code path}
    * and {@code scope}; no identifier string or entry property is accepted from the caller.
    */
   @PostMapping("/api/wiz/v1/agent/sheet/open")
   public OpenSheetResponse openSheet(@RequestBody OpenSheetRequest body, Principal user)
      throws Exception
   {
      requireEnabled();

      if(body == null) {
         throw new PairingException("Provide fromSessionToken, type and path.");
      }

      String type = body.type() == null ? "" : body.type().trim().toLowerCase(Locale.ROOT);
      SheetType sheetType;

      if("viewsheet".equals(type)) {
         sheetType = SheetType.VIEWSHEET;
      }
      else if("worksheet".equals(type)) {
         sheetType = SheetType.WORKSHEET;
      }
      else {
         throw new PairingException(
            "'type' must be \"viewsheet\" or \"worksheet\" (got \"" + body.type() + "\").");
      }

      SheetOpenService.OpenedSheet opened;

      try {
         opened = openService.openSavedSheet(body.fromSessionToken(), user, sheetType, body.path(),
                                             body.scope(), Boolean.TRUE.equals(body.force()));
      }
      catch(IllegalArgumentException e) {
         throw new PairingException(e.getMessage(), e);
      }

      JoinSession session = opened.session();
      return new OpenSheetResponse(session.sessionToken(), session.runtimeId(),
                                   session.ownerIdentity(),
                                   session.sheetType().name().toLowerCase(),
                                   session.editorContext(), body.path().trim(), null,
                                   opened.warnings());
   }

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/model")
   public ViewsheetModel model(@PathVariable String sessionToken, Principal user)
      throws PairingException
   {
      requireEnabled();
      return readService.read(sessions.resolve(sessionToken, user));
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/edit")
   public Map<String, Object> edit(@PathVariable String sessionToken,
                                   @RequestBody EditRequest request,
                                   @RequestParam(required = false, defaultValue = "")
                                      String linkUri,
                                   Principal user)
      throws Exception
   {
      requireEnabled();
      ViewsheetEditService.EditResult result =
         editService.apply(sessionToken, user, request, linkUri);

      // Only op:add yields a name, and only the ops that can re-run a table yield warnings; an
      // edit with neither is the empty 200 it always was.
      if(result.assembly() == null) {
         return ViewsheetSessionService.warningsBody(result.warnings());
      }

      Map<String, Object> body = new LinkedHashMap<>();
      body.put("assembly", result.assembly());
      ViewsheetSessionService.relayWarnings(body, result.warnings());
      return body;
   }

   /**
    * Returns the format call's warnings (bug #77597) instead of an empty 200, so an applied but
    * partly dropped format is visible to the caller. Returned as-is: never dereferenced here.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/format")
   public ViewsheetFormatService.FormatResult format(
      @PathVariable String sessionToken,
      @RequestBody ViewsheetFormatService.FormatRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user)
      throws Exception
   {
      requireEnabled();
      return formatService.setFormat(sessionToken, user, request, linkUri);
   }

   /**
    * Several format writes as one undo step ({@code copy_format}, Bug #82419). Each part is the
    * body of a {@link #format} or {@link #setChartRegionFormat} call and is applied through the
    * same code, but the whole copy adds a single checkpoint; see
    * {@link ViewsheetFormatService#copyFormat}.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/format/copy")
   public ViewsheetFormatService.FormatCopyResult formatCopy(
      @PathVariable String sessionToken,
      @RequestBody ViewsheetFormatService.FormatCopyRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user)
      throws Exception
   {
      requireEnabled();
      return formatService.copyFormat(sessionToken, user, request, linkUri);
   }

   /**
    * Reads back the format stored for one target ({@code get_format}); the read counterpart of
    * {@link #format}.
    */
   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/format/read")
   public Map<String, Object> getFormat(
      @PathVariable String sessionToken,
      @RequestParam(required = false) String assembly,
      @RequestParam(required = false) String target,
      @RequestParam(required = false) String field,
      @RequestParam(required = false) Integer level,
      Principal user)
      throws Exception
   {
      requireEnabled();
      return formatService.getFormat(
         sessionToken, user,
         new ViewsheetFormatService.FormatReadRequest(assembly, target, field, level));
   }

   /** Writes the font/colour of one chart text sub-region (axis labels/title, legend, target). */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/chart/region/format")
   public ViewsheetFormatService.ChartRegionFormatResult setChartRegionFormat(
      @PathVariable String sessionToken,
      @RequestBody ViewsheetFormatService.ChartRegionFormatRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user)
      throws Exception
   {
      requireEnabled();
      return formatService.setChartRegionFormat(sessionToken, user, request, linkUri);
   }

   /** Reads back the effective font/colour of one chart text sub-region. */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/chart/region/format/read")
   public ViewsheetFormatService.ChartRegionFormatResult getChartRegionFormat(
      @PathVariable String sessionToken,
      @RequestBody ViewsheetFormatService.ChartRegionFormatRequest request,
      Principal user)
      throws Exception
   {
      requireEnabled();
      return formatService.getChartRegionFormat(sessionToken, user, request);
   }

   public record ImageResponse(String image, String format, int width, int height, String note,
                               int naturalWidth, int naturalHeight, double scale) {}

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/image")
   public ImageResponse image(@PathVariable String sessionToken,
                              @RequestParam(required = false) String target,
                              @RequestParam(required = false) Integer width,
                              @RequestParam(required = false) Integer height,
                              Principal user)
      throws Exception
   {
      requireEnabled();
      RuntimeViewsheet rvs = sessions.resolve(sessionToken, user);
      ScriptImageService.ChartImage image;

      try {
         image = target == null || target.isBlank()
            ? imageService.getViewsheetImage(rvs, width, height, user)
            : imageService.getAssemblyImage(rvs, target, width, height, user);
      }
      catch(ScriptException e) {
         throw new PairingException(PairingException.Kind.INTERNAL, e.getMessage(), e);
      }
      catch(ExportInProgressException e) {
         throw mapExportInProgress(e, rvs, user);
      }
      catch(InvalidUserException e) {
         throw e;
      }
      catch(MessageException e) {
         throw new PairingException(e.getMessage());
      }

      return new ImageResponse(Base64.getEncoder().encodeToString(image.pngBytes()),
                               image.isPng() ? "png" : "svg",
                               image.width(), image.height(), image.note(),
                               image.naturalWidth(), image.naturalHeight(), image.scale());
   }

   /**
    * One {@code list_bookmarks} entry. {@code ownerAlias} and {@code label} mirror what the
    * Viewer's bookmark pane shows ({@code VSBookmarkService.getBookmarks}); the three times are
    * ISO-8601 UTC instants, null when the store holds no value (Home has none).
    */
   public record BookmarkInfo(String name, String type, String owner, boolean readOnly,
                              boolean isDefault, boolean isCurrent, String ownerAlias,
                              String label, String createdTime, String lastModified,
                              String lastAccessed)
   {
      public BookmarkInfo(String name, String type, String owner, boolean readOnly,
                          boolean isDefault, boolean isCurrent)
      {
         this(name, type, owner, readOnly, isDefault, isCurrent, null, name, null, null, null);
      }
   }

   public record SaveBookmarkRequest(String name, String type, Boolean readOnly,
                                     String onConflict, String owner)
   {
      public SaveBookmarkRequest(String name, String type, Boolean readOnly) {
         this(name, type, readOnly, null, null);
      }
   }

   /**
    * What {@code update_bookmark} detected and did: {@code conflict} is {@code none|modified|
    * deleted} (what the server found before writing), {@code resolution} is {@code none|override|
    * readd} (what {@code onConflict} caused), {@code owner} the bare owner name written under.
    */
   public record UpdateBookmarkResult(String conflict, String resolution, String owner) {}

   public record BookmarkNameRequest(String name) {}

   /**
    * @param discardPending Bug #80876: true to go to the bookmark even though a Form table holds
    *                       pending (not yet applied) edits, which the bookmark's reset drops.
    *                       Null (absent) when the caller does not pass it, as older plugins do.
    */
   public record GotoBookmarkRequest(String name, String owner, Boolean discardPending) {
      public GotoBookmarkRequest(String name, String owner) {
         this(name, owner, null);
      }
   }

   public record RenameBookmarkRequest(String name, String newName, String type, Boolean readOnly,
                                        Boolean confirmed) {}

   /**
    * {@code list_bookmarks}. Reads via {@link #visibleBookmarks} -- the same always-fresh,
    * persistent-store read the native UI's own bookmark panel uses
    * ({@link VSBookmarkService#getBookmarks}, behind {@code /api/vs/bookmark/get-bookmarks}) --
    * rather than {@link RuntimeViewsheet#getBookmarks()}, which only reflects a bookmark another
    * session added/removed once this session's own {@code updateVSBookmark()} runs (today, only
    * on receiving a {@code ViewsheetBookmarkChangedEvent} cluster broadcast; see bug #76844).
    * This tool is a substitute for a UI action, not a new capability with its own semantics, so
    * it must see what the UI sees: {@link #visibleBookmarks} already resolves to the caller's
    * own visible set (their own bookmarks plus any shared/group ones others made visible to
    * them) and injects the synthetic "(Home)" entry the same way -- no separate filtering needed
    * here either.
    */
   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/bookmarks")
   public List<BookmarkInfo> listBookmarks(@PathVariable String sessionToken, Principal user)
      throws Exception
   {
      requireEnabled();
      RuntimeViewsheet rvs = sessions.resolve(sessionToken, user);
      VSBookmark.DefaultBookmark defaultBookmark = rvs.getDefaultBookmark();
      VSBookmarkInfo opened = rvs.getOpenedBookmark();
      boolean security = securityEngine.isSecurityEnabled();
      IdentityID self = ownerOf(user);

      // "(Home)" is reported the way VSBookmarkService.getBookmarks reports it to the native
      // bookmark panel: always shared, and current whenever no other bookmark is opened (a
      // fresh open), not only when the opened bookmark literally is "(Home)".
      return visibleBookmarks(rvs, user).stream()
         .map(info -> {
            boolean home = VSBookmark.HOME_BOOKMARK.equals(info.getName());
            boolean openedMatch = opened != null && info.getName().equals(opened.getName()) &&
               java.util.Objects.equals(info.getOwner(), opened.getOwner());

            // same label rule as VSBookmarkService.getBookmarks: another user's bookmark reads
            // "name(ownerAlias)" when security is enabled, the caller's own and Home read "name"
            String alias = !home && security ? userAlias(info.getOwner()) : null;
            boolean foreign = info.getOwner() != null && !info.getOwner().equals(self);
            String label = home ? Catalog.getCatalog().getString(info.getName()) :
               alias == null || alias.isEmpty() || !foreign ? info.getName() :
               info.getName() + "(" + alias + ")";

            return new BookmarkInfo(
               info.getName(), home ? "shared" : toTypeString(info.getType()),
               info.getOwner() == null ? null : info.getOwner().getName(), info.isReadOnly(),
               defaultBookmark != null && info.getName().equals(defaultBookmark.getName()) &&
                  java.util.Objects.equals(info.getOwner(), defaultBookmark.getOwner()),
               home ? opened == null || openedMatch : openedMatch,
               alias, label, isoTime(home ? -1 : info.getCreateTime()),
               isoTime(home ? -1 : info.getLastModified()),
               isoTime(home ? -1 : info.getLastAccessed()));
         })
         .collect(Collectors.toList());
   }

   /**
    * {@code create_bookmark}. Refuses a name collision itself (checked before the write, per this
    * package's own robustness convention) rather than relying on
    * {@link VSBookmarkService#addBookmarkToViewSheet}'s own {@code confirmed} flag, which exists
    * for an interactive "replace?" dialog this headless caller has no use for -- always writes
    * with {@code confirmed=true} once the collision check has already run.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/bookmarks")
   public void createBookmark(@PathVariable String sessionToken,
                              @RequestBody SaveBookmarkRequest request, Principal user)
      throws Exception
   {
      requireEnabled();
      String name = requireValidNewBookmarkName(request.name(), "create_bookmark", "name");
      int type = toTypeInt(request.type());
      boolean readOnly = request.readOnly() == null || request.readOnly();

      sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         requireBookmarkPermission(user, "create_bookmark");
         requireSharePermission(rvs, type, VSBookmarkInfo.PRIVATE, false, user, "create_bookmark");

         if(rvs.containsBookmark(name, ownerOf(user))) {
            throw new IllegalArgumentException(
               "create_bookmark: a bookmark named '" + name + "' already exists. Use " +
               "update_bookmark to overwrite it, or pick a different name.");
         }

         requireOk(vsBookmarkService.addBookmarkToViewSheet(rvs, name, type, readOnly, true, user),
                   "create_bookmark");
         // same audit trail as the native addBookmark handler (bug #76950)
         AuditRecordUtils.executeBookmarkRecord(rvs.getViewsheet(),
            rvs.getBookmarkInfo(name, ownerOf(user)), BookmarkRecord.ACTION_TYPE_CREATE, null);
      });
   }

   /**
    * {@code update_bookmark}. Refuses when {@code name} does NOT already exist -- the mirror
    * image of {@link #createBookmark}'s own collision guard. Also refuses a concurrent-edit
    * conflict -- {@code bookmarkUpdated}/{@code checkBookmark} are called before
    * {@link #requireOwnBookmark}, since {@code requireOwnBookmark}'s own {@code containsBookmark}
    * call unconditionally refreshes {@code rvs}'s in-memory bookmark baseline for this owner, and
    * running the conflict checks after that would always compare a just-refreshed baseline against
    * itself and never detect anything.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/bookmarks/update")
   public UpdateBookmarkResult updateBookmark(@PathVariable String sessionToken,
                                              @RequestBody SaveBookmarkRequest request,
                                              Principal user)
      throws Exception
   {
      requireEnabled();
      String name = requireBookmarkName(request.name(), "update_bookmark");
      String onConflict = normalizeOnConflict(request.onConflict());
      String ownerArg = requireBareOwner(request.owner(), "update_bookmark");
      AtomicReference<UpdateBookmarkResult> result = new AtomicReference<>();

      sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         result.set(updateBookmarkIn(rvs, name, request, onConflict, ownerArg, user, dispatcher));
      });

      return result.get();
   }

   private UpdateBookmarkResult updateBookmarkIn(RuntimeViewsheet rvs, String name,
                                                 SaveBookmarkRequest request, String onConflict,
                                                 String ownerArg, Principal user,
                                                 CommandDispatcher dispatcher)
      throws Exception
   {
      // Redmine #81326: first, so no override, re-add or "(Home)" dashboard write can precede it.
      requireBookmarkPermission(user, "update_bookmark");
      IdentityID caller = ownerOf(user);
      requireFirstOpenerForHome(rvs, name, caller, "update_bookmark");
      boolean override = "override".equals(onConflict);
      boolean readd = "readd".equals(onConflict);

      // Deleted / Re-add detection runs BEFORE the owner-visibility rule below: a deleted
      // bookmark is no longer in the visible list, so that rule would reject exactly the
      // caller's own name here. The cached baseline is read first, before anything (e.g.
      // bookmarkWritable) refreshes it.
      if(onConflict != null && !VSBookmark.HOME_BOOKMARK.equals(name)) {
         if(ownerArg == null || ownerArg.equals(caller.getName())) {
            VSBookmarkInfo baseline = rvs.getBookmarkInfo(name, caller);

            if(baseline != null && !rvs.checkBookmark(name, caller)) {
               if(readd) {
                  return readdOwnBookmark(rvs, name, baseline, request, caller, user);
               }

               throw new IllegalArgumentException(
                  "update_bookmark: bookmark '" + name + "' was deleted by someone else, so " +
                  "onConflict 'override' does not apply. Pass onConflict:'readd' to restore " +
                  "it with its previous type/readOnly, or use create_bookmark.");
            }
         }

         requireNotDeletedByOtherOwner(rvs, name, ownerArg, caller, user);
      }

      // The in-memory baseline is keyed by the bookmark's real owner (goto_bookmark stamps it
      // there), so the checks must use that owner, resolved from a side-effect-free store read.
      // Prefers the caller's own same-named bookmark, as requireOwnBookmark does.
      List<VSBookmarkInfo> visible = visibleBookmarks(rvs, user);
      IdentityID owner = resolveUpdateOwner(visible, name, ownerArg, caller);
      String conflict = "none";

      if(rvs.bookmarkUpdated(name, owner)) {
         if(!override) {
            throw new IllegalArgumentException(
               "update_bookmark: bookmark '" + name + "' was modified by someone else since it " +
               "was last read. Call goto_bookmark to load its current state before " +
               "overwriting it, or pass onConflict:'override' to overwrite their change" +
               (readd ? " ('readd' only applies to a deleted bookmark)." : "."));
         }

         conflict = "modified";
      }

      if(!rvs.checkBookmark(name, owner)) {
         // checkBookmark alone can't distinguish "deleted since this session last saw it" from
         // "never existed" -- it's a stateless, always-fresh existence check with no reference
         // to this session's own cached baseline. getBookmarkInfo is a side-effect-free read of
         // that cached baseline: non-null means this session did know the name, so a fresh
         // "not found" here means someone else deleted it; null means it falls through to
         // requireOwnBookmark's own generic not-found message below (an ordinary typo, or a
         // name that never existed, must not be misreported as a deletion).
         if(rvs.getBookmarkInfo(name, owner) != null) {
            throw new IllegalArgumentException(
               "update_bookmark: bookmark '" + name + "' was deleted by someone else. Use " +
               "create_bookmark if you want to recreate it" +
               (owner.equals(caller) ? ", or pass onConflict:'readd' to restore it with its " +
                  "previous type/readOnly." : "."));
         }
      }

      IdentityID targetOwner = requireOwnBookmark(rvs, name, user, "update_bookmark",
         "no bookmark named '" + name + "' exists yet. Use create_bookmark for a new one.",
         owner);

      // 'type'/'readOnly' omitted means "leave the existing visibility alone" -- refresh the
      // captured state only. Only defaulted (private/read-only) when there is, unexpectedly,
      // no existing bookmark to read a current value from. Scoped to the RESOLVED TARGET
      // owner (which may be someone else's bookmark being overridden) rather than the
      // caller, so an override without 'type'/'readOnly' inherits the existing shared
      // bookmark's own values, not a nonexistent caller-owned one.
      VSBookmarkInfo existing = visibleBookmarks(rvs, user).stream()
         .filter(b -> b.getName().equals(name) && java.util.Objects.equals(b.getOwner(), targetOwner))
         .findFirst().orElse(null);
      int existingType = existing != null ? existing.getType() : VSBookmarkInfo.PRIVATE;
      boolean existingReadOnly = existing == null || existing.isReadOnly();
      int type = request.type() != null ? toTypeInt(request.type()) : existingType;
      boolean readOnly = request.readOnly() != null ? request.readOnly() : existingReadOnly;

      // Overriding someone else's writable bookmark only refreshes its captured state -- the
      // native Viewer's own "Save Current" resends the bookmark's own type/readOnly, and its
      // Edit dialog (the only place visibility changes) is disabled for non-owners.
      if(!targetOwner.equals(caller) && (type != existingType || readOnly != existingReadOnly)) {
         throw new IllegalArgumentException(
            "update_bookmark: bookmark '" + name + "' is owned by someone else -- only its " +
            "owner can change its type/readOnly. Omit 'type'/'readOnly' to just refresh its " +
            "saved state.");
      }

      requireSharePermission(rvs, type, existingType, readOnly != existingReadOnly, user,
                             "update_bookmark");

      // Write under the resolved target owner (mirroring VSBookmarkService.saveBookmark's own
      // "Override" branch, minus the heavier SRPrincipal construction that branch uses --
      // addBookmarkToViewSheet only ever calls getName() on this owner-principal argument, so
      // a minimal Principal suffices), not unconditionally the caller -- otherwise this would
      // silently create a new, distinct bookmark under the caller's own identity instead of
      // overriding the shared one the guard just approved.
      // Bug #80165: "(Home)" is the dashboard's saved initial view, so (like the Viewer) it is
      // written into the dashboard asset, not only into the caller's own bookmark store.
      // All refusals come first so nothing is written for a caller who may not do this.
      if(VSBookmark.HOME_BOOKMARK.equals(name)) {
         requireOk(vsBookmarkService.checkAddBookmark(
                      rvs, name, true, principalOf(targetOwner), user),
                   "update_bookmark");
         saveHomeAsset(rvs, user, dispatcher);
      }

      requireOk(vsBookmarkService.addBookmarkToViewSheet(
                   rvs, name, type, readOnly, true, principalOf(targetOwner), user),
                "update_bookmark");
      // same audit trail as the native saveBookmark handler (bug #76950)
      AuditRecordUtils.executeBookmarkRecord(rvs.getViewsheet(),
         rvs.getBookmarkInfo(name, targetOwner), BookmarkRecord.ACTION_TYPE_MODIFY, null);

      return new UpdateBookmarkResult(conflict, "modified".equals(conflict) ? "override" : "none",
                                      targetOwner.getName());
   }

   /**
    * Bug #80165: writes the live "(Home)" state into the dashboard asset. The engine's own WRITE
    * check is approved for a wiz principal (Bug #79530), so the caller's real write permission
    * is verified here first, as save_viewsheet does. Engine refusals (lock, validity) are
    * reported by name instead of surfacing as bare server errors.
    */
   private void saveHomeAsset(RuntimeViewsheet rvs, Principal user, CommandDispatcher dispatcher)
      throws Exception
   {
      String prefix = "update_bookmark: '" + VSBookmark.HOME_BOOKMARK + "' is saved into the " +
         "dashboard itself and was not changed: ";

      try {
         if(user instanceof XPrincipal xp) {
            WizUtil.requireSaveWritePermission(viewsheetService.getAssetRepository(),
                                               rvs.getEntry(), xp, "viewsheet");
         }

         if(!vsBookmarkService.saveHomeBookmarkAsset(rvs, user, dispatcher, "", null)) {
            throw new IllegalArgumentException(
               prefix + "the dashboard runtime is no longer available.");
         }

         if(rvs.getOriginalID() == null) {
            // the whole runtime was just stored, so it is no longer an unsaved edit
            rvs.setSavePoint(rvs.getCurrent());
         }
      }
      catch(PairingException e) {
         throw new PairingException(prefix + e.getMessage(), e);
      }
      catch(MessageException e) {
         throw new IllegalArgumentException(prefix + e.getMessage(), e);
      }
   }

   /**
    * Re-add of the caller's OWN deleted bookmark. Deliberately not a flag on the normal flow:
    * {@link #requireOwnBookmark} would refuse a deleted bookmark as not found, and the missing
    * "existing" bookmark would default the type/readOnly to private/read-only, silently changing
    * a shared bookmark's visibility. Type/readOnly come from the cached baseline instead, and the
    * share permission is checked as for a creation. Unlike the Viewer's Readd, this does NOT call
    * {@code rvs.updateVSBookmark()}: it clears every other-owner baseline in the session, so a
    * later update of someone else's shared bookmark would compare fresh against fresh and never
    * detect their change. {@code addBookmark} already re-reads the caller's own store.
    */
   private UpdateBookmarkResult readdOwnBookmark(RuntimeViewsheet rvs, String name,
                                                 VSBookmarkInfo baseline, SaveBookmarkRequest request,
                                                 IdentityID caller, Principal user)
      throws Exception
   {
      int type = request.type() != null ? toTypeInt(request.type()) : baseline.getType();
      boolean readOnly = request.readOnly() != null ? request.readOnly() : baseline.isReadOnly();

      requireSharePermission(rvs, type, VSBookmarkInfo.PRIVATE, false, user, "update_bookmark");
      requireOk(vsBookmarkService.addBookmarkToViewSheet(
                   rvs, name, type, readOnly, true, principalOf(caller), user),
                "update_bookmark");
      AuditRecordUtils.executeBookmarkRecord(rvs.getViewsheet(),
         rvs.getBookmarkInfo(name, caller), BookmarkRecord.ACTION_TYPE_MODIFY, null);

      return new UpdateBookmarkResult("deleted", "readd", caller.getName());
   }

   /**
    * Another owner's deleted bookmark is not re-added (the write would land in that user's store
    * and its writability can no longer be checked), so detect it only to refuse with a named
    * message. Found via the opened bookmark (set by goto) or an explicit {@code owner} that is no
    * longer visible but whose baseline this session still holds.
    */
   private void requireNotDeletedByOtherOwner(RuntimeViewsheet rvs, String name, String ownerArg,
                                              IdentityID caller, Principal user)
      throws Exception
   {
      IdentityID gone = null;
      VSBookmarkInfo opened = rvs.getOpenedBookmark();

      if(opened != null && name.equals(opened.getName()) && opened.getOwner() != null &&
         !opened.getOwner().equals(caller) &&
         (ownerArg == null || ownerArg.equals(opened.getOwner().getName())) &&
         !rvs.checkBookmark(name, opened.getOwner()))
      {
         gone = opened.getOwner();
      }
      else if(ownerArg != null && !ownerArg.equals(caller.getName()) &&
              visibleBookmarks(rvs, user).stream().noneMatch(
                 b -> b.getName().equals(name) && b.getOwner() != null &&
                      b.getOwner().getName().equals(ownerArg)))
      {
         IdentityID id = new IdentityID(ownerArg, caller.getOrgID());

         if(rvs.getBookmarkInfo(name, id) != null && !rvs.checkBookmark(name, id)) {
            gone = id;
         }
      }

      if(gone != null) {
         throw new IllegalArgumentException(
            "update_bookmark: bookmark '" + name + "' was deleted by someone else (its owner " +
            gone.getName() + "); re-adding another user's deleted bookmark is not supported. " +
            "Use create_bookmark to save your own copy.");
      }
   }

   /**
    * Which visible bookmark named {@code name} update_bookmark targets: an explicit bare
    * {@code ownerArg} must match a visible one (or be the caller); omitted, the caller's own wins,
    * a single match is used, and two or more other-owner matches fail loud instead of silently
    * taking whichever the store lists first. No match at all falls back to the caller, so the
    * ordinary not-found message follows.
    */
   private static IdentityID resolveUpdateOwner(List<VSBookmarkInfo> visible, String name,
                                                String ownerArg, IdentityID caller)
   {
      List<VSBookmarkInfo> matches = visible.stream()
         .filter(b -> b.getName().equals(name)).collect(Collectors.toList());

      if(ownerArg != null) {
         return matches.stream()
            .filter(b -> b.getOwner() != null && b.getOwner().getName().equals(ownerArg))
            .findFirst()
            .map(VSBookmarkInfo::getOwner)
            .orElseGet(() -> {
               if(ownerArg.equals(caller.getName())) {
                  return caller;
               }

               throw new IllegalArgumentException(
                  "update_bookmark: no bookmark named '" + name + "' owned by '" + ownerArg +
                  "' is visible to you" + visibleOwners(matches) +
                  ". list_bookmarks reports what exists.");
            });
      }

      if(matches.stream().anyMatch(b -> caller.equals(b.getOwner()))) {
         return caller;
      }

      if(matches.size() > 1) {
         throw new IllegalArgumentException(
            "update_bookmark: more than one visible bookmark is named '" + name + "'" +
            visibleOwners(matches) + ". Pass 'owner' to disambiguate.");
      }

      return matches.isEmpty() || matches.get(0).getOwner() == null ? caller :
         matches.get(0).getOwner();
   }

   private static String visibleOwners(List<VSBookmarkInfo> matches) {
      return matches.isEmpty() ? "" : " (owned by: " + matches.stream()
         .map(b -> b.getOwner() == null ? "(unknown)" : b.getOwner().getName())
         .collect(Collectors.joining(", ")) + ")";
   }

   /** null/blank means omitted; otherwise only override|readd, case and -/_/space insensitive. */
   private static String normalizeOnConflict(String raw) {
      if(raw == null || raw.isBlank()) {
         return null;
      }

      String key = raw.toLowerCase(java.util.Locale.ROOT).replaceAll("[\\s_-]", "");

      if("override".equals(key) || "readd".equals(key)) {
         return key;
      }

      throw new IllegalArgumentException(
         "update_bookmark: 'onConflict' must be 'override' or 'readd', got '" + raw + "'.");
   }

   /** A bare owner name as list_bookmarks reports it, not a "name(alias)" label. */
   private static String requireBareOwner(String raw, String tool) {
      if(raw == null || raw.isBlank()) {
         return null;
      }

      String owner = raw.trim();

      if(owner.matches(".*\\(.*\\)\\s*$")) {
         throw new IllegalArgumentException(
            tool + ": 'owner' looks like a label ('" + raw + "'). Pass the bare owner name from " +
            "list_bookmarks 'owner', not the label or ownerAlias.");
      }

      return owner;
   }

   /**
    * Bug #80112: the native Viewer only lets the first user to open a dashboard update its
    * "(Home)" initial view -- VSBookmarkService.saveBookmark saves the asset with
    * "homeBookmarkSaved" set, and WorksheetEngine.getLockOwner then reports the first runtime
    * sheet open on that entry, which raises "Asset is locked". This agent path writes "(Home)"
    * through addBookmarkToViewSheet and never reaches that check, so apply the same lock rule
    * here. A clone of the entry carries the flag so the shared entry is never left flagged.
    * A caller whose own sheet is the first match, or no other sheet being open, is allowed.
    */
   private void requireFirstOpenerForHome(RuntimeViewsheet rvs, String name, IdentityID caller,
                                          String tool)
   {
      if(!VSBookmark.HOME_BOOKMARK.equals(name) || rvs.getEntry() == null) {
         return;
      }

      AssetEntry probe = (AssetEntry) rvs.getEntry().clone();
      probe.setProperty("homeBookmarkSaved", "true");
      String lockOwner = viewsheetService.getLockOwner(probe);

      if(lockOwner != null && !caller.equals(IdentityID.getIdentityIDFromKey(lockOwner))) {
         throw new IllegalArgumentException(
            tool + ": '" + VSBookmark.HOME_BOOKMARK + "' is the dashboard's initial view and only " +
            "the first user to open the dashboard (currently " +
            IdentityID.getIdentityIDFromKey(lockOwner).getName() + ") may update it. Your own " +
            "bookmarks are unaffected; use create_bookmark with another name.");
      }
   }

   /**
    * {@code delete_bookmark}. Delegates the actual removal to
    * {@link VSBookmarkService#deleteBookmark} (called with {@code confirmed=false}, not because
    * this caller can answer a confirmation prompt, but because that is what makes it run its own
    * schedule-task-usage check -- {@code confirmed=true} skips that check entirely) so the
    * schedule-task guard stays exactly the one the human Viewer's own delete uses, rather than a
    * reimplementation here. Existence itself is checked first: {@code removeBookmark} silently
    * no-ops on an unknown name otherwise.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/bookmarks/delete")
   public void deleteBookmark(@PathVariable String sessionToken,
                              @RequestBody BookmarkNameRequest request,
                              @RequestParam(required = false, defaultValue = "") String linkUri,
                              Principal user)
      throws Exception
   {
      requireEnabled();
      String name = requireBookmarkName(request.name(), "delete_bookmark");

      sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         IdentityID targetOwner = requireOwnBookmark(rvs, name, user, "delete_bookmark",
            "no bookmark named '" + name + "'. list_bookmarks reports what exists.");

         // readOnly:false only lets others OVERWRITE a shared bookmark, never remove it -- the
         // native Viewer's Remove button is disabled for every bookmark the caller doesn't own.
         if(!targetOwner.equals(ownerOf(user))) {
            throw new IllegalArgumentException(
               "delete_bookmark: bookmark '" + name + "' exists but is owned by someone else -- " +
               "only its owner can delete it, even when it is shared as writable.");
         }

         VSEditBookmarkEvent event = ImmutableVSEditBookmarkEvent.builder()
            .vsBookmarkInfoModel(VSBookmarkInfoModel.builder().name(name).owner(targetOwner).build())
            .confirmed(false)
            .build();
         vsBookmarkService.deleteBookmark(runtimeId, event, user, dispatcher, linkUri);
      });
   }

   /** {@code set_default_bookmark}. Requires the viewsheet to already be a saved asset --
    *  {@link RuntimeViewsheet#setDefaultBookmark} persists to the asset's own bookmark store. */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/bookmarks/set-default")
   public void setDefaultBookmark(@PathVariable String sessionToken,
                                  @RequestBody BookmarkNameRequest request, Principal user)
      throws Exception
   {
      requireEnabled();
      String name = requireBookmarkName(request.name(), "set_default_bookmark");

      sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         if(VSBookmarkService.isDefaultOrgAsset(rvs, user)) {
            throw new IllegalArgumentException("set_default_bookmark: " +
               Catalog.getCatalog().getString(VSBookmarkService.DEFAULT_ORG_DENIED_KEY));
         }

         // set_default_bookmark never writes to the target bookmark's own data -- it only points
         // the CALLER's own default pointer at it (mirroring VSBookmarkService.setDefaultBookmark,
         // which performs no ownership/writability check at all) -- so this only needs the
         // bookmark to be visible to the caller, not owned or writable by them.
         IdentityID targetOwner = requireVisibleBookmark(rvs, name, user, "set_default_bookmark",
            "no bookmark named '" + name + "'. list_bookmarks reports what exists.");

         if(rvs.getViewsheet().getRuntimeEntry().getScope() == AssetRepository.TEMPORARY_SCOPE) {
            throw new IllegalArgumentException(
               "set_default_bookmark: the viewsheet must be saved before a default bookmark can " +
               "be set.");
         }

         rvs.setDefaultBookmark(new VSBookmark.DefaultBookmark(name, targetOwner));
      });
   }

   /**
    * {@code goto_bookmark}. Switches the runtime to an existing bookmark's saved state --
    * selections, filter conditions and input values -- unlike update/delete/set_default, this is
    * NOT restricted to the caller's own bookmarks: any bookmark visible via
    * {@link #listBookmarks} (including one shared by another user) can be applied, the same as
    * clicking it in the Viewer's own bookmark dropdown. {@code owner} disambiguates when more
    * than one visible bookmark shares {@code name}; omitted, it resolves to the caller's own
    * bookmark of that name, or the sole visible one if only one exists.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/bookmarks/goto")
   public Map<String, Object> gotoBookmark(@PathVariable String sessionToken,
                                            @RequestBody GotoBookmarkRequest request,
                                            @RequestParam(required = false, defaultValue = "")
                                            String linkUri,
                                            Principal user)
      throws Exception
   {
      requireEnabled();
      String name = requireBookmarkName(request.name(), "goto_bookmark");

      List<String> warnings;

      try {
         warnings = sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
            IdentityID owner = resolveVisibleBookmarkOwner(rvs, name, request.owner(), user);

            // Bug #80876: the bookmark replaces selections, conditions and inputs and then
            // resets the whole sheet (the '(Home)' bookmark too), which drops every Form table's
            // pending edits. Refuse before the runtime is touched, and here rather than in
            // VSBookmarkService, which the Viewer shares.
            FormTableProtection.refuseUnlessDiscardable(
               rvs, request.discardPending(), "bookmark '" + name + "'");

            VSEditBookmarkEvent event = ImmutableVSEditBookmarkEvent.builder()
               .vsBookmarkInfoModel(VSBookmarkInfoModel.builder().name(name).owner(owner).build())
               .confirmed(false)
               .build();
            vsBookmarkService.gotoBookmark(runtimeId, event, user, dispatcher, linkUri);
         });
      }
      catch(MessageException e) {
         // e.g. "(Home)" on an unsaved viewsheet; neither mutate() nor any handler for this
         // controller recognizes MessageException, so it would reach the agent as a bare 500
         throw new PairingException(e.getMessage(), e);
      }

      return ViewsheetSessionService.warningsBody(warnings);
   }

   /**
    * {@code rename_bookmark}. Renames an EXISTING bookmark while PRESERVING its saved state
    * (selections/filters/input values) -- unlike {@link #updateBookmark}, which always overwrites
    * the saved state with a fresh snapshot of the CURRENT runtime under the given name. Delegates
    * to {@link VSBookmarkService#renameBookmarkInViewSheet}, which moves the bookmark's own saved
    * payload via {@link RuntimeViewsheet#editBookmark} rather than re-capturing it (bug #76827).
    * <p>
    * Restricted to bookmarks the caller owns outright -- unlike {@link #updateBookmark}, which
    * also accepts a shared bookmark someone else owns but marked
    * writable via {@link #requireOwnBookmark}'s broader match. {@link RuntimeViewsheet#editBookmark}
    * has no owner parameter of its own; it always operates on this runtime viewsheet's own owning
    * principal's bookmark set, so reusing it on a bookmark actually owned by someone else would
    * silently target the WRONG bookmark (a same-named one of the caller's own, if any exist) or
    * fail with an unrelated "bookmark doesn't exist" message -- rather than the intended shared
    * bookmark. The name-collision and schedule-task-reference pre-checks are done by
    * {@link VSBookmarkService#renameBookmarkInViewSheet} itself, which {@code requireOk} unwraps
    * into a thrown, tool-named error the same way every other bookmark write below does.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/bookmarks/rename")
   public void renameBookmark(@PathVariable String sessionToken,
                              @RequestBody RenameBookmarkRequest request, Principal user)
      throws Exception
   {
      requireEnabled();
      String name = requireBookmarkName(request.name(), "rename_bookmark");
      String newName = requireValidNewBookmarkName(request.newName(), "rename_bookmark", "newName");
      boolean confirmed = request.confirmed() != null && request.confirmed();

      if(VSBookmark.HOME_BOOKMARK.equals(name) || VSBookmark.HOME_BOOKMARK.equals(newName)) {
         throw new IllegalArgumentException(
            "rename_bookmark: the \"" + VSBookmark.HOME_BOOKMARK + "\" bookmark cannot be renamed.");
      }

      sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         IdentityID owner = ownerOf(user);
         IdentityID targetOwner = requireOwnBookmark(rvs, name, user, "rename_bookmark",
            "no bookmark named '" + name + "'. list_bookmarks reports what exists.");

         if(!targetOwner.equals(owner)) {
            throw new IllegalArgumentException(
               "rename_bookmark: bookmark '" + name + "' exists but is owned by someone else -- " +
               "rename_bookmark only works on bookmarks you own outright (a shared writable " +
               "bookmark cannot be renamed through this tool).");
         }

         // 'type'/'readOnly' omitted means "leave the existing visibility alone", same
         // omit-means-unchanged convention update_bookmark already uses.
         VSBookmarkInfo existing = rvs.getBookmarkInfo(name, owner);
         int existingType = existing != null ? existing.getType() : VSBookmarkInfo.PRIVATE;
         int type = request.type() != null ? toTypeInt(request.type()) : existingType;
         boolean readOnly = request.readOnly() != null ? request.readOnly()
            : existing != null ? existing.isReadOnly() : true;

         // A same-name rename whose type/readOnly already equal the stored values is a no-op that
         // would still rewrite the bookmark and write an edit audit record, so refuse it. Checked
         // before the Share Bookmark permission so it is not masked by a permission error.
         if(existing != null && newName.equals(name) && type == existingType &&
            readOnly == existing.isReadOnly())
         {
            throw new IllegalArgumentException(
               "rename_bookmark: 'newName' is the same as 'name' ('" + name + "') and the " +
               "requested 'type'/'readOnly' equal the bookmark's current values -- nothing " +
               "would change. Pass a different 'newName', or a 'type'/'readOnly' that differs " +
               "from the current values.");
         }

         requireSharePermission(rvs, type, existingType,
            existing != null && readOnly != existing.isReadOnly(), user, "rename_bookmark");

         requireOk(vsBookmarkService.renameBookmarkInViewSheet(
                      rvs, newName, name, type, readOnly, confirmed, user),
                   "rename_bookmark");
      });
   }

   private static String requireBookmarkName(String name, String tool) {
      return requireBookmarkName(name, tool, "name");
   }

   private static String requireBookmarkName(String name, String tool, String field) {
      if(name == null || name.isBlank()) {
         throw new IllegalArgumentException(tool + " requires '" + field + "' -- the bookmark's " +
            ("newName".equals(field) ? "new name." : "name."));
      }

      return name;
   }

   /**
    * Validates a name a bookmark is about to be CREATED under (create_bookmark's name,
    * rename_bookmark's newName) the way the native bookmark dialog does: trimmed (its name input
    * carries the {@code trim} directive), then {@code FormValidators.bookmarkSpecialCharacters}.
    * Lookup names (update/delete/goto/set-default, rename's old name) deliberately stay
    * non-blank-only so bookmarks saved under older, looser rules remain reachable.
    *
    * @return the trimmed name.
    */
   private static String requireValidNewBookmarkName(String name, String tool, String field) {
      String trimmed = requireBookmarkName(name, tool, field).trim();
      boolean dateLike = BOOKMARK_DATE_TIME_NAME.matcher(trimmed).matches() ||
         BOOKMARK_DATE_NAME.matcher(trimmed).matches() ||
         BOOKMARK_TIME_NAME.matcher(trimmed).matches();

      if(!dateLike && !BOOKMARK_NAME.matcher(trimmed).matches()) {
         throw new IllegalArgumentException(
            tool + ": '" + field + "' may only contain letters, digits, Chinese characters, " +
            "spaces and @ $ & _ + - (or be a date/time such as 2026-01-31 or 2026-01-31 " +
            "08:00:00), got '" + trimmed + "'.");
      }

      return trimmed;
   }

   /**
    * Share Bookmark / Share to All enforcement, mirroring what the native bookmark dialog lets a
    * user pick: the Shared section is hidden without the {@code ShareBookmark} action permission
    * or on a user-scope (My Dashboards) viewsheet, and "All Users" is hidden without
    * {@code ShareToAll}. Only checked when a shared/group bookmark's type or readOnly actually
    * changes, since the dialog leaves both untouched when that section is hidden. The readOnly
    * checkbox lives in the Shared section too, so changing it needs Share Bookmark; it does not
    * depend on "All Users", so Share to All is only needed when switching the type to shared.
    */
   private void requireSharePermission(RuntimeViewsheet rvs, int type, int existingType,
                                       boolean readOnlyChanged, Principal user, String tool)
      throws SecurityException
   {
      boolean typeChanged = type != existingType;

      if(type == VSBookmarkInfo.PRIVATE || !typeChanged && !readOnlyChanged) {
         return;
      }

      AssetEntry entry = rvs.getEntry();

      if(entry != null && entry.getScope() == AssetRepository.USER_SCOPE) {
         throw new IllegalArgumentException(
            tool + ": bookmarks on a viewsheet in My Dashboards cannot be shared -- use " +
            "type 'private'.");
      }

      if(!hasActionPermission(user, "ShareBookmark")) {
         throw new IllegalArgumentException(
            tool + ": you do not have the Share Bookmark permission -- use type 'private', or " +
            "leave an existing shared bookmark's 'type'/'readOnly' unchanged.");
      }

      if(typeChanged && type == VSBookmarkInfo.ALLSHARE &&
         !hasActionPermission(user, "ShareToAll"))
      {
         throw new IllegalArgumentException(
            tool + ": you do not have the Share to All permission -- use type 'group' or " +
            "'private'.");
      }
   }

   /**
    * Open and Create Bookmark enforcement for {@code create_bookmark} and {@code update_bookmark}
    * (Redmine #81326). The native Viewer refuses to create or overwrite a bookmark for a user
    * without the {@code Bookmark} action permission, in
    * {@link VSBookmarkService#checkAddBookmark} -- the only place that permission is checked on
    * the server. That check is repeated here on the request principal's grants, before
    * anything is written. Opening, listing, deleting and
    * renaming bookmarks stay unchecked, as in the Viewer.
    */
   private void requireBookmarkPermission(Principal user, String tool) throws SecurityException {
      if(!hasActionPermission(user, "Bookmark")) {
         throw new IllegalArgumentException(
            tool + ": you do not have the Open and Create Bookmark permission -- bookmarks " +
            "cannot be created or overwritten without it.");
      }
   }

   /**
    * Evaluates a user-facing viewsheet action ({@code Bookmark}, {@code ShareBookmark},
    * {@code ShareToAll}) against the real user's grants. Every request on this controller
    * carries a wiz principal with the user's real roles, groups and organization.
    */
   private boolean hasActionPermission(Principal user, String resource)
      throws SecurityException
   {
      return securityEngine.checkPermission(user, ResourceType.VIEWSHEET_ACTION,
                                            resource, ResourceAction.READ);
   }

   private static IdentityID ownerOf(Principal user) {
      return IdentityID.getIdentityIDFromKey(user.getName());
   }

   /**
    * The caller's full visible bookmark set for {@code rvs}'s asset -- own bookmarks plus any
    * shared/group ones others made visible to them, "(Home)" included -- read the same
    * always-fresh, persistent-store way the native UI's own bookmark panel does, via
    * {@link VSBookmarkService#getVisibleBookmarks}, not via {@link RuntimeViewsheet#getBookmarks()},
    * whose per-runtime cache only reflects another session's change once this session's own
    * {@code updateVSBookmark()} runs (today, only on receiving a
    * {@code ViewsheetBookmarkChangedEvent} cluster broadcast; see bug #76844). Every
    * {@code list_bookmarks}/{@code goto_bookmark}/{@code update_bookmark}/
    * {@code set_default_bookmark} lookup below reads through this one helper so none of them can
    * drift out of sync with what {@link #listBookmarks} itself would report right now. An
    * instance method (not {@code static}, unlike its neighbors) because it needs the injected
    * {@code vsBookmarkService} collaborator -- deliberately routed through that service rather
    * than calling {@link VSUtil#getBookmarks} directly here, so tests can stub one mockable
    * collaborator method instead of a static utility call.
    */
   private List<VSBookmarkInfo> visibleBookmarks(RuntimeViewsheet rvs, Principal user) {
      return vsBookmarkService.getVisibleBookmarks(rvs.getEntry(), ownerOf(user));
   }

   /** A minimal {@link Principal} standing in for a resolved bookmark owner -- for passing into
    *  {@code addBookmarkToViewSheet}'s owner-principal argument, which only ever reads
    *  {@code getName()} off it, never {@code instanceof}-checks or casts it. */
   private static Principal principalOf(IdentityID owner) {
      return owner::convertToKey;
   }

   /**
    * Guards update_bookmark/delete_bookmark: both only operate on a bookmark the caller either
    * owns outright, or is allowed to write to per {@link RuntimeViewsheet#bookmarkWritable} (a
    * shared/group bookmark whose owner marked it {@code readOnly:false}) -- the same "override a
    * shared bookmark" permission the native Viewer's own save-bookmark dialog grants. Without
    * this, an agent that sees such a bookmark via list_bookmarks and then tries to act on it gets
    * a plain "no bookmark named X" -- indistinguishable from "that name is free" -- and is liable
    * to retry via create_bookmark instead of realizing it simply doesn't own the one it saw.
    * Only update_bookmark actually honors that writable override; delete_bookmark and
    * rename_bookmark additionally refuse any resolved owner other than the caller, as the native
    * Viewer's Remove/Edit buttons do.
    *
    * @return the RESOLVED TARGET OWNER to use for the write/delete that follows -- the caller's
    *         own identity when they already own a same-named bookmark, otherwise the matched
    *         bookmark's actual owner. Callers must thread this value through rather than
    *         defaulting back to the caller's own identity, or the write/delete would silently
    *         land on a different, non-existent {@code (name, caller)} bookmark instead of the
    *         one this guard just approved.
    */
   private IdentityID requireOwnBookmark(RuntimeViewsheet rvs, String name, Principal user,
                                                String tool, String notFoundMessage)
      throws Exception
   {
      return requireOwnBookmark(rvs, name, user, tool, notFoundMessage, null);
   }

   /** @param preferredOwner the owner already resolved by the caller (update_bookmark), or null. */
   private IdentityID requireOwnBookmark(RuntimeViewsheet rvs, String name, Principal user,
                                         String tool, String notFoundMessage,
                                         IdentityID preferredOwner)
      throws Exception
   {
      if((preferredOwner == null || preferredOwner.equals(ownerOf(user))) &&
         rvs.containsBookmark(name, ownerOf(user)))
      {
         return ownerOf(user);
      }

      VSBookmarkInfo matched = visibleBookmarks(rvs, user).stream()
         .filter(b -> b.getName().equals(name) &&
                      (preferredOwner == null || preferredOwner.equals(b.getOwner())))
         .findFirst().orElse(null);

      if(matched == null) {
         throw new IllegalArgumentException(tool + ": " + notFoundMessage);
      }

      if(rvs.bookmarkWritable(name, matched.getOwner())) {
         return matched.getOwner();
      }

      if("update_bookmark".equals(tool)) {
         // update_bookmark DOES work on someone else's writable shared bookmark, so "only works on
         // bookmarks you own" would be false here. Reaching this point means the visible bookmark
         // is not writable for the caller: its owner shared it read-only (the normal case), or it
         // changed/disappeared between the visibility read and this check.
         throw new IllegalArgumentException(
            tool + ": bookmark '" + name + "' is shared read-only by " + matched.getOwner().name +
            " (its owner marked it not writable, or it changed since it was last read) -- only " +
            "its owner can overwrite it.");
      }

      throw new IllegalArgumentException(
         tool + ": bookmark '" + name + "' exists but is owned by someone else -- " + tool +
         " only works on bookmarks you own.");
   }

   /**
    * Resolves which visible bookmark named {@code name} to switch to when more than one owner
    * could match -- goto is deliberately NOT restricted to the caller's own bookmarks (see
    * {@link #gotoBookmark}), so unlike {@link #requireOwnBookmark} this searches the full visible
    * set ({@link #visibleBookmarks}), not just the caller's own.
    */
   private IdentityID resolveVisibleBookmarkOwner(RuntimeViewsheet rvs, String name,
                                                          String ownerArg, Principal user)
   {
      IdentityID self = ownerOf(user);

      if(VSBookmark.HOME_BOOKMARK.equals(name)) {
         return self;
      }

      if(ownerArg != null && !ownerArg.isBlank()) {
         return visibleBookmarks(rvs, user).stream()
            .filter(b -> b.getName().equals(name) && b.getOwner() != null
                       && b.getOwner().getName().equals(ownerArg))
            .findFirst()
            .map(VSBookmarkInfo::getOwner)
            .orElseThrow(() -> new IllegalArgumentException(
               "goto_bookmark: no bookmark named '" + name + "' owned by '" + ownerArg +
               "' is visible to you. list_bookmarks reports what exists."));
      }

      if(rvs.containsBookmark(name, self)) {
         return self;
      }

      List<VSBookmarkInfo> matches = visibleBookmarks(rvs, user).stream()
         .filter(b -> b.getName().equals(name)).collect(Collectors.toList());

      if(matches.isEmpty()) {
         throw new IllegalArgumentException(
            "goto_bookmark: no bookmark named '" + name + "'. list_bookmarks reports what exists.");
      }

      if(matches.size() > 1) {
         String owners = matches.stream()
            .map(b -> b.getOwner() == null ? "(unknown)" : b.getOwner().getName())
            .collect(Collectors.joining(", "));
         throw new IllegalArgumentException(
            "goto_bookmark: more than one visible bookmark is named '" + name +
            "' (owned by: " + owners + "). Pass 'owner' to disambiguate.");
      }

      return matches.get(0).getOwner();
   }

   /**
    * Guards set_default_bookmark: unlike update_bookmark/delete_bookmark, setting a bookmark as
    * the caller's own default never writes to the target bookmark's own data -- it only points
    * the CALLER's own default pointer at it (mirroring {@code VSBookmarkService.setDefaultBookmark},
    * which performs no ownership/writability check on the target at all). So this only requires
    * the bookmark to exist and be visible to the caller (own, shared, or group -- {@code readOnly}
    * or not), never {@link RuntimeViewsheet#bookmarkWritable}.
    *
    * @return the RESOLVED TARGET OWNER, same contract as {@link #requireOwnBookmark}.
    */
   private IdentityID requireVisibleBookmark(RuntimeViewsheet rvs, String name, Principal user,
                                                     String tool, String notFoundMessage)
   {
      if(rvs.containsBookmark(name, ownerOf(user))) {
         return ownerOf(user);
      }

      VSBookmarkInfo matched = visibleBookmarks(rvs, user).stream()
         .filter(b -> b.getName().equals(name))
         .findFirst().orElse(null);

      if(matched == null) {
         throw new IllegalArgumentException(tool + ": " + notFoundMessage);
      }

      return matched.getOwner();
   }

   private static void requireOk(MessageCommand command, String tool) {
      if(command.getType() != MessageCommand.Type.OK) {
         throw new IllegalArgumentException(tool + ": " + command.getMessage());
      }
   }

   /** The owner's display alias as the Viewer shows it; a seam so tests need no security provider. */
   String userAlias(IdentityID owner) {
      return VSUtil.getUserAlias(owner);
   }

   private static String isoTime(long millis) {
      return millis > 0 ? java.time.Instant.ofEpochMilli(millis).toString() : null;
   }

   private static String toTypeString(int type) {
      switch(type) {
         case VSBookmarkInfo.ALLSHARE: return "shared";
         case VSBookmarkInfo.GROUPSHARE: return "group";
         default: return "private";
      }
   }

   private static int toTypeInt(String type) {
      if(type == null || type.isBlank() || "private".equalsIgnoreCase(type)) {
         return VSBookmarkInfo.PRIVATE;
      }

      if("shared".equalsIgnoreCase(type)) {
         return VSBookmarkInfo.ALLSHARE;
      }

      if("group".equalsIgnoreCase(type)) {
         return VSBookmarkInfo.GROUPSHARE;
      }

      throw new IllegalArgumentException(
         "'type' must be one of private, shared, group, got '" + type + "'.");
   }

   /**
    * {@code export_viewsheet}. Produces a real downloadable export file for the live, paired
    * runtime's CURRENT state (whatever filters/selections this session has applied) -- distinct
    * from {@link #image}, which renders a PNG for the calling agent's own inspection, not a
    * user-deliverable file. Delegates to {@link VSExportService#exportViewsheet}, the same
    * primitive {@code WizViewsheetExportController} already uses for a composed dashboard's own
    * export, but against THIS session's already-resolved {@link RuntimeViewsheet} rather than
    * reopening one from an asset identifier.
    *
    * <p>Writes the exported bytes directly to {@code servletResponse} (same
    * {@code Content-Type}/{@code Content-Disposition} shape the human Viewer's own export
    * download gets, and the same direct-servlet-write pattern {@code WizViewsheetExportController}
    * already uses -- see its own comment for why: no combination of this app's registered
    * {@code HttpMessageConverter}s can write an arbitrary byte[]/Resource body as e.g.
    * {@code application/pdf}) rather than base64-encoding into a JSON body. A base64 JSON
    * envelope would force the whole file through the calling agent's own token budget just to
    * relay it to disk -- StyleBI's UI export was already a plain byte stream; this endpoint
    * matches that instead of wrapping it. Returning {@code null} tells Spring MVC the response is
    * already fully handled.
    *
    * <p>{@code target} (a single table/chart assembly) is only supported for {@code format=PNG}
    * (reusing {@link #image}'s own {@link ScriptImageService#getAssemblyImage}) and
    * {@code format=CSV} (via {@link CSVConfig#setExportAssemblies}, the same per-assembly filter
    * StyleBI's own Export dialog's CSV table-select checkbox uses) -- a single table/chart to
    * Excel/PDF/PowerPoint/HTML/Snapshot needs a materially different mechanism
    * ({@code AssemblyImageServiceProxy}'s cluster-aware table/chart export, per
    * {@code ExportController}'s own {@code /export/vs-table}/{@code /export/vs-chart} split) not
    * yet wired here; refused by name rather than silently exporting the whole sheet instead. A CSV
    * {@code target} must be an exportable {@link TableDataVSAssembly}, and a whole-sheet CSV needs
    * at least one exportable table (the Export dialog's own "contains no tables" guard) -- either
    * would otherwise produce an empty zip, so both are refused by name instead. A CSV
    * export forces {@code match=false} regardless of the caller's own {@code match} value --
    * {@code exportAssemblies} scopes CSV to the full table data, and a viewport-clipped export
    * would silently contradict that, mirroring {@code ExportController}/
    * {@code WizExportController}'s own established "always expand tables when export to csv"
    * convention.
    */
   /**
    * Export without the CSV options or a repeated {@code target}; delegates to the full route.
    */
   public ResponseEntity<?> export(String sessionToken, String format, String target,
                                   Boolean match, Boolean expandSelections, Boolean current,
                                   Boolean onlyDataComponents, Boolean exportAllTabbedTables,
                                   String bookmarks, Principal user,
                                   HttpServletResponse servletResponse)
      throws Exception
   {
      return export(sessionToken, format, target == null ? null : List.of(target), match,
                    expandSelections, current, onlyDataComponents, exportAllTabbedTables,
                    bookmarks, null, null, null, null, user, servletResponse);
   }

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/export")
   public ResponseEntity<?> export(@PathVariable String sessionToken,
                                   @RequestParam String format,
                                   @RequestParam(required = false) List<String> target,
                                   @RequestParam(required = false) Boolean match,
                                   @RequestParam(required = false) Boolean expandSelections,
                                   @RequestParam(required = false) Boolean current,
                                   @RequestParam(required = false) Boolean onlyDataComponents,
                                   @RequestParam(required = false) Boolean exportAllTabbedTables,
                                   @RequestParam(required = false) String bookmarks,
                                   @RequestParam(required = false) String delimiter,
                                   @RequestParam(required = false) String quote,
                                   @RequestParam(required = false) Boolean keepHeader,
                                   @RequestParam(required = false) Boolean tabDelimited,
                                   Principal user, HttpServletResponse servletResponse)
      throws Exception
   {
      requireEnabled();

      // Redmine #80497: the wiz principal is approved for everything, so the Export and
      // ExportExpandComponents toolbar actions are evaluated on a copy without the wiz tag (and
      // without the login check, which a toolbar action would otherwise fail). The copy is only
      // used for these checks; the export itself keeps running as the wiz principal.
      Principal permissionUser = user;

      if(!securityEngine.checkPermission(permissionUser, ResourceType.VIEWSHEET_TOOLBAR_ACTION,
                                         "Export", ResourceAction.READ))
      {
         throw new IllegalArgumentException(
            "export_viewsheet: you do not have the Export permission (Dashboard Toolbar > " +
            "Export), so the viewsheet cannot be exported.");
      }

      RuntimeViewsheet rvs = sessions.resolve(sessionToken, user);
      // SVG is a single-assembly image format with no FileFormatInfo export type of its own: it
      // rides the PNG render path with svg=true.
      boolean svg = format != null && format.trim().equalsIgnoreCase("svg");
      int formatType = svg ? FileFormatInfo.EXPORT_TYPE_PNG : toFormatType(format);
      boolean csv = !svg && formatType == FileFormatInfo.EXPORT_TYPE_CSV;
      boolean png = !svg && formatType == FileFormatInfo.EXPORT_TYPE_PNG;
      boolean excel = !svg && formatType == FileFormatInfo.EXPORT_TYPE_EXCEL;

      List<String> csvOptionNames = new ArrayList<>();

      if(delimiter != null) {
         csvOptionNames.add("delimiter");
      }

      if(quote != null) {
         csvOptionNames.add("quote");
      }

      if(keepHeader != null) {
         csvOptionNames.add("keepHeader");
      }

      if(tabDelimited != null) {
         csvOptionNames.add("tabDelimited");
      }

      if(!csv && !csvOptionNames.isEmpty()) {
         throw new IllegalArgumentException(
            "export_viewsheet: " + String.join(", ", csvOptionNames) + " only apply to " +
            "format=CSV, but format is '" + format + "' -- drop " +
            (csvOptionNames.size() == 1 ? "it" : "them") + " or switch to format=CSV.");
      }

      List<String> targets = target == null ? List.of() : target;

      for(String t : targets) {
         if(t == null || t.isBlank()) {
            throw new IllegalArgumentException(
               "export_viewsheet: 'target' must be an assembly name, but one entry is blank.");
         }
      }

      if(svg && targets.isEmpty()) {
         throw new IllegalArgumentException(
            "export_viewsheet: format=SVG exports a single chart or gauge, so 'target' is " +
            "required.");
      }

      if(targets.size() > 1 && !csv) {
         throw new IllegalArgumentException(
            "export_viewsheet: 'target' may be repeated only with format=CSV; '" + format +
            "' exports one assembly at a time.");
      }

      // The failed-query guard rides the config for every format (exporters that read no CSV
      // option ignore the rest): a table whose live query failed would otherwise be exported as
      // the fabricated design-time sample row the failure is swallowed into (bug #80075). The
      // defaults equal what the CSV exporter uses when no config is given.
      CSVConfig csvConfig = new CSVConfig();
      csvConfig.setFailOnFailedQuery(true);

      if(!targets.isEmpty()) {
         if(!csv && !png && !excel && !svg) {
            throw new IllegalArgumentException(
               "export_viewsheet: 'target' is only supported with format=PNG, SVG, Excel or CSV " +
               "for now (a single table/chart export to PowerPoint/PDF/HTML/Snapshot is not yet " +
               "implemented) -- omit 'target' to export the whole viewsheet in '" + format + "', " +
               "or use get_viewsheet_image for a PNG preview of just this assembly.");
         }

         String single = targets.get(0);

         if(png || svg) {
            if(svg) {
               VSAssembly svgAssembly = rvs.getViewsheet().getAssembly(single);

               if(svgAssembly == null) {
                  throw new PairingException("No such assembly \"" + single + "\"");
               }

               if(!(svgAssembly instanceof ChartVSAssembly) &&
                  !(svgAssembly instanceof GaugeVSAssembly))
               {
                  throw new IllegalArgumentException(
                     "export_viewsheet: format=SVG supports only a Chart or Gauge 'target', but \"" +
                     single + "\" is a " + assemblyTypeLabel(svgAssembly) + " -- use format=PNG " +
                     "for this assembly.");
               }
            }

            ScriptImageService.ChartImage image;

            try {
               image = svg ? imageService.getAssemblyImage(rvs, single, null, null, user, true) :
                  imageService.getAssemblyImage(rvs, single, null, null, user);
            }
            catch(ScriptException e) {
               throw new PairingException(PairingException.Kind.INTERNAL, e.getMessage(), e);
            }
            catch(ExportInProgressException e) {
               throw mapExportInProgress(e, rvs, user);
            }
            catch(InvalidUserException e) {
               throw e;
            }
            catch(MessageException e) {
               throw new PairingException(e.getMessage());
            }

            // StyleBI may answer a chart/gauge render with a raster image, so label the bytes
            // from what came back rather than from the format that was asked for.
            if(svg && !image.isPng()) {
               writeAttachment(servletResponse, image.pngBytes(), "image/svg+xml", single + ".svg");
            }
            else {
               writeAttachment(servletResponse, image.pngBytes(), "image/png", single + ".png");
            }

            return null;
         }

         // CSV and Excel both need each target to be an exportable table type. Validated up
         // front -- a target that resolves to no assembly, is not a table type (CSVVSExporter
         // writes table data only; its writeChart is a no-op), or is a table CSV export would
         // skip (hidden, tip/pop component, zero size) would otherwise match nothing in that
         // filter and silently stream an empty zip with a 200, rather than failing loud (bug
         // 76958).
         for(String t : targets) {
            VSAssembly targetAssembly = rvs.getViewsheet().getAssembly(t);

            if(targetAssembly == null) {
               throw new PairingException("No such assembly \"" + t + "\"");
            }

            if(!(targetAssembly instanceof TableDataVSAssembly)) {
               throw new IllegalArgumentException(
                  "export_viewsheet: a " + (excel ? "table" : "CSV") + " 'target' must be a " +
                  "Table, Crosstab or Freehand Table, but \"" + t + "\" is a " +
                  assemblyTypeLabel(targetAssembly) + ", which " + (excel ? "table" : "CSV") +
                  " export does not write -- bind the same fields to a crosstab to export its " +
                  "data, or use format=PNG (or get_viewsheet_image) for this assembly itself.");
            }

            if(csv && !CSVUtil.needExport(targetAssembly)) {
               throw new IllegalArgumentException(
                  "export_viewsheet: \"" + t + "\" is not exportable to CSV in the current " +
                  "view (it is hidden, a tooltip/pop-up component, or has no size), so the CSV " +
                  "export would be empty.");
            }
         }

         if(excel) {
            // Single table to Excel: the table title-bar Export button's own path. It is an xlsx
            // workbook by default but StyleBI switches to CSV for large tables, so the response
            // mime and file name follow what the service returned.
            AssemblyImageService.SheetExportResult result;

            try {
               result = imageService.exportTable(rvs, single, null, user);
            }
            catch(ScriptException e) {
               throw new PairingException(PairingException.Kind.INTERNAL, e.getMessage(), e);
            }
            catch(ExportInProgressException e) {
               throw mapExportInProgress(e, rvs, user);
            }
            catch(InvalidUserException e) {
               throw e;
            }
            catch(MessageException e) {
               throw new PairingException(e.getMessage());
            }

            if(result == null || result.getData() == null) {
               throw new PairingException("Nothing to export for \"" + single + "\" -- the " +
                  "table has no data in the current view.");
            }

            VSExportService.setResponseHeader(new ExportResponse(servletResponse),
               result.getSuffix(), "attachment", result.getFileName(), result.getMime());
            servletResponse.setContentLength(result.getData().length);
            servletResponse.getOutputStream().write(result.getData());
            servletResponse.getOutputStream().flush();
            return null;
         }
      }
      else if(csv) {
         // Whole-sheet CSV: the same guard VSExportService applies to the human Export dialog --
         // a viewsheet with no exportable table would otherwise produce an empty zip (bug 76958).
         Viewsheet vs = rvs.getViewsheet();

         if(vs != null && !exportService.hasCsvExportableTable(vs)) {
            throw new IllegalArgumentException(
               Catalog.getCatalog().getString("common.repletAction.exportFailed.cvs"));
         }
      }

      if(csv && (!targets.isEmpty() || !csvOptionNames.isEmpty())) {
         if(!targets.isEmpty()) {
            csvConfig.setExportAssemblies(new ArrayList<>(targets));
         }

         // an empty quote is legal (no quoting); only an absent value keeps the default
         if(delimiter != null) {
            csvConfig.setDelimiter(delimiter);
         }

         if(quote != null) {
            csvConfig.setQuote(quote);
         }

         if(keepHeader != null) {
            csvConfig.setKeepHeader(keepHeader);
         }

         if(tabDelimited != null) {
            csvConfig.setTabDelimited(tabDelimited);
         }
      }

      ByteArrayOutputStream out = new ByteArrayOutputStream();
      String[] bookmarkNames = resolveExportBookmarks(rvs, user, bookmarks);
      boolean includeCurrent = current == null || current;

      // Mirrors the Export dialog's "not void" rule (export-dialog.component.ts ok()): with the
      // Current View off and no bookmark chosen the workbook/archive would be empty. Snapshot
      // serializes the live state and ignores both options, so it is exempt there too.
      if(!includeCurrent && bookmarkNames.length == 0 &&
         formatType != FileFormatInfo.EXPORT_TYPE_SNAPSHOT)
      {
         throw new IllegalArgumentException(
            "export_viewsheet: nothing to export -- 'current' is false and no 'bookmarks' were " +
            "given, so the " + format + " export would be empty. Pass current:true (the " +
            "default) or name at least one bookmark.");
      }

      // CSV data must always be fully expanded rather than clipped to the on-screen layout,
      // regardless of what the caller asked for via 'match' -- mirrors ExportController /
      // WizExportController's own "always expand tables when export to csv" convention.
      boolean effectiveMatch = formatType == FileFormatInfo.EXPORT_TYPE_CSV ?
         false : match == null || match;

      // Redmine #80497: same rule as VSExportService.exportViewsheet, which the wiz principal
      // always passes. Applied after the CSV override, as in the Viewer (ExportController sets
      // match=false for CSV, then the service turns it back on for a user without the permission).
      if(!effectiveMatch &&
         !securityEngine.checkPermission(permissionUser, ResourceType.VIEWSHEET_TOOLBAR_ACTION,
                                         "ExportExpandComponents", ResourceAction.READ))
      {
         effectiveMatch = true;
      }

      // Bug #80182, #80500: a table cell longer than max.cell.size is cut while it is written,
      // so the export reports it (column and cap) in the same header the worksheet export uses.
      // Registered for every format, not only CSV: an Excel request can be switched to CSV
      // inside the export, and the other table formats are cut the same way. A format that
      // never shows a table to the observer (snapshot) simply reports nothing.
      List<String> cellCapWarnings = new ArrayList<>();
      ExportResponse exportResponse = new ExportResponse(out);

      // read the cap per table, inside the export, not when the request is set up; a table seen
      // again (another bookmark) repeats its warning, so keep each one once
      exportResponse.setTableObserver((name, lens) ->
         ExportCellCapScanner.addDistinct(cellCapWarnings,
            ExportCellCapScanner.scanViewsheetTable(name, lens,
               inetsoft.report.internal.Util.getOrganizationMaxCellSize())));

      try {
         exportService.exportViewsheet(rvs, formatType, effectiveMatch,
            expandSelections != null && expandSelections, includeCurrent, false, false,
            bookmarkNames, false, onlyDataComponents != null && onlyDataComponents, csvConfig,
            exportAllTabbedTables != null && exportAllTabbedTables, exportResponse, user);
      }
      catch(ScriptException e) {
         throw new PairingException(PairingException.Kind.INTERNAL, e.getMessage(), e);
      }
      catch(ExportInProgressException e) {
         throw mapExportInProgress(e, rvs, user);
      }
      catch(InvalidUserException e) {
         throw e;
      }
      catch(MessageException e) {
         throw new PairingException(e.getMessage());
      }

      if(csv) {
         // Always sent for CSV so a client can tell a server that applied its options from an
         // older one that ignored the unknown query parameters.
         servletResponse.setHeader(EXPORT_APPLIED_HEADER,
            exportAppliedHeaderValue(csvConfig, targets.size()));
      }

      String warningsHeader = ExportCellCapScanner.toHeaderValue(cellCapWarnings);

      if(warningsHeader != null) {
         servletResponse.setHeader(ExportCellCapScanner.WARNINGS_HEADER, warningsHeader);
      }

      writeAttachment(servletResponse, out.toByteArray(), VSExportService.getMime(formatType),
         "export." + VSExportService.getSuffix(formatType));
      return null;
   }

   /**
    * Resolves the comma-separated {@code bookmarks} request value to the spellings
    * {@link VSExportService}'s own bookmark filter accepts, refusing any name that is not one of
    * the caller's visible bookmarks. That filter silently drops what it does not recognize, so
    * without this check an unknown (or mis-spelled) name produced a quietly empty or partial
    * export. Accepted: the caller's own bookmark by plain name, "(Home)", and another owner's
    * shared/group bookmark as {@code name(alias)} -- or, forgiving of what {@link #listBookmarks}
    * reports (plain {@code name} plus a separate {@code owner}), as the plain name when exactly
    * one visible bookmark of that name is another owner's; that is normalized to the
    * {@code name(alias)} form the filter needs. A plain name shared by several other owners with
    * no own bookmark of that name is ambiguous and refused, naming the candidates. Blank entries
    * (e.g. a trailing comma) are ignored. An unsaved viewsheet has no bookmarks, so any name is
    * refused rather than passed through the way the filter's own null-entry bypass would.
    */
   /**
    * The export claim of a viewsheet may be held by a whole-viewsheet image render this agent
    * stopped waiting for but did not cancel (Bug #83364). Say so instead of the generic
    * "retry after 2s" refusal, which would be wrong until that render finishes; the same
    * mapping {@code WizExportController} applies on its route.
    *
    * @return the exception to throw for a refused export of {@code rvs}.
    */
   private static ExportInProgressException mapExportInProgress(ExportInProgressException e,
                                                                RuntimeViewsheet rvs,
                                                                Principal user)
   {
      if(!(e instanceof WizRenderHoldsExportException) &&
         InFlightViewsheetExport.isRunning(rvs.getID(), user))
      {
         return new WizRenderHoldsExportException();
      }

      return e;
   }

   private String[] resolveExportBookmarks(RuntimeViewsheet rvs, Principal user, String bookmarks) {
      if(bookmarks == null || bookmarks.isBlank()) {
         return new String[0];
      }

      List<String> requested = java.util.Arrays.stream(bookmarks.split(","))
         .map(String::trim).filter(b -> !b.isEmpty()).collect(Collectors.toList());

      if(requested.isEmpty()) {
         return new String[0];
      }

      IdentityID caller = ownerOf(user);
      List<VSBookmarkInfo> visible = rvs.getEntry() == null ?
         List.of() : visibleBookmarks(rvs, user);
      // accepted spelling -> itself, in the order the filter would report them
      List<String> accepted = new java.util.ArrayList<>();
      // plain name -> the name(alias) spellings of other owners' bookmarks of that name
      Map<String, List<String>> othersByPlainName = new LinkedHashMap<>();
      java.util.Set<String> ownPlainNames = new java.util.HashSet<>();

      for(VSBookmarkInfo info : visible) {
         String name = info.getName();

         if(VSBookmark.HOME_BOOKMARK.equals(name) || info.getOwner() == null ||
            caller.equals(info.getOwner()))
         {
            accepted.add(name);
            ownPlainNames.add(name);
         }
         else {
            String aliased = name + "(" + bookmarkOwnerAlias(info.getOwner()) + ")";
            accepted.add(aliased);
            othersByPlainName.computeIfAbsent(name, k -> new java.util.ArrayList<>()).add(aliased);
         }
      }

      List<String> unknown = new java.util.ArrayList<>();
      List<String> resolved = new java.util.ArrayList<>();

      for(String name : requested) {
         if(accepted.contains(name)) {
            resolved.add(name);
            continue;
         }

         List<String> others = othersByPlainName.get(name);

         if(others == null) {
            unknown.add(name);
         }
         else if(others.size() == 1) {
            resolved.add(others.get(0));
         }
         else {
            throw new IllegalArgumentException(
               "export_viewsheet: bookmark '" + name + "' is ambiguous -- several owners share a " +
               "bookmark of that name; use one of: " + String.join(", ", others) + ".");
         }
      }

      if(!unknown.isEmpty()) {
         throw new IllegalArgumentException(
            "export_viewsheet: unknown bookmark" + (unknown.size() > 1 ? "s " : " ") +
            unknown.stream().map(n -> "'" + n + "'").collect(Collectors.joining(", ")) +
            " -- valid bookmarks: " +
            (accepted.isEmpty() ? "(none)" : String.join(", ", accepted)) + ".");
      }

      return resolved.toArray(new String[0]);
   }

   /** Package-private seam over {@link VSUtil#getUserAlias} (a security-provider lookup) so unit
    *  tests can supply an alias without a live security engine. */
   String bookmarkOwnerAlias(IdentityID owner) {
      return VSUtil.getUserAlias(owner);
   }

   private static void writeAttachment(HttpServletResponse response, byte[] bytes, String mime,
                                       String filename) throws IOException
   {
      response.setContentType(mime);
      response.setHeader("Content-Disposition",
         ContentDisposition.attachment().filename(filename).build().toString());
      response.setContentLength(bytes.length);
      response.getOutputStream().write(bytes);
      response.getOutputStream().flush();
   }

   /**
    * Human-readable assembly type for an error message, e.g. "Chart" for a
    * {@code ChartVSAssembly}.
    */
   private static String assemblyTypeLabel(VSAssembly assembly) {
      String name = assembly.getClass().getSimpleName();
      return name.endsWith("VSAssembly") && name.length() > "VSAssembly".length() ?
         name.substring(0, name.length() - "VSAssembly".length()) : name;
   }

   /** Response header echoing the CSV options an export actually applied. */
   static final String EXPORT_APPLIED_HEADER = "X-Wiz-Export-Applied";

   /**
    * URL-encoded JSON object of the applied CSV options and the number of targets, ASCII-safe
    * like {@link ExportCellCapScanner#WARNINGS_HEADER}.
    */
   static String exportAppliedHeaderValue(CSVConfig config, int targetCount) {
      Map<String, Object> applied = new LinkedHashMap<>();
      applied.put("delimiter", config.getDelimiter());
      applied.put("quote", config.getQuote());
      applied.put("keepHeader", config.isKeepHeader());
      applied.put("tabDelimited", config.isTabDelimited());
      applied.put("targets", targetCount);

      try {
         return URLEncoder.encode(new com.fasterxml.jackson.databind.ObjectMapper()
            .writeValueAsString(applied), StandardCharsets.UTF_8).replace("+", "%20");
      }
      catch(IOException e) {
         throw new IllegalStateException(e);
      }
   }

   private static int toFormatType(String format) {
      if(format != null) {
         switch(format.toLowerCase()) {
            case "excel": return FileFormatInfo.EXPORT_TYPE_EXCEL;
            case "powerpoint": return FileFormatInfo.EXPORT_TYPE_POWERPOINT;
            case "pdf": return FileFormatInfo.EXPORT_TYPE_PDF;
            case "png": return FileFormatInfo.EXPORT_TYPE_PNG;
            case "html": return FileFormatInfo.EXPORT_TYPE_HTML;
            case "csv": return FileFormatInfo.EXPORT_TYPE_CSV;
            case "snapshot": return FileFormatInfo.EXPORT_TYPE_SNAPSHOT;
         }
      }

      throw new IllegalArgumentException(
         "export_viewsheet: 'format' must be one of Excel, PowerPoint, PDF, PNG, SVG, HTML, " +
         "CSV, Snapshot, got '" + format + "'.");
   }

   public record PropertyPatchRequest(String assembly, Map<String, Object> properties) {}

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/properties/list")
   public Map<String, Object> listAssemblyProperties(@PathVariable String sessionToken,
                                                     @RequestParam String assembly,
                                                     Principal user)
      throws Exception
   {
      requireEnabled();
      return propertyService.list(sessionToken, user, assembly);
   }

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/properties")
   public Object getAssemblyProperties(@PathVariable String sessionToken,
                                       @RequestParam String assembly,
                                       @RequestParam(required = false) boolean raw,
                                       Principal user)
      throws Exception
   {
      requireEnabled();
      return propertyService.get(sessionToken, user, assembly, raw);
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/properties")
   public Map<String, Object> setAssemblyProperties(
      @PathVariable String sessionToken,
      @RequestBody PropertyPatchRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user)
      throws Exception
   {
      requireEnabled();
      return ViewsheetSessionService.warningsBody(
         propertyService.set(sessionToken, user, request.assembly(), request.properties(),
                             linkUri));
   }

   /**
    * The viewsheet's <b>own</b> properties — the Composer's Viewsheet Property dialog — as
    * opposed to the assembly trio above. There is no assembly name here: the target is the sheet
    * itself, so {@link SheetPropertyService} is a sibling of {@link AssemblyPropertyService}
    * rather than a fourth assembly type.
    */
   public record ViewsheetPropertyPatchRequest(Map<String, Object> properties) {}

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/vs-properties/list")
   public Map<String, Object> listViewsheetProperties(@PathVariable String sessionToken,
                                                       Principal user)
      throws Exception
   {
      requireEnabled();
      return sheetPropertyService.list(sessionToken, user);
   }

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/vs-properties")
   public Object getViewsheetProperties(@PathVariable String sessionToken,
                                        @RequestParam(required = false) boolean raw,
                                        Principal user)
      throws Exception
   {
      requireEnabled();
      return sheetPropertyService.get(sessionToken, user, raw);
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/vs-properties")
   public Map<String, Object> setViewsheetProperties(
      @PathVariable String sessionToken,
      @RequestBody ViewsheetPropertyPatchRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user)
      throws Exception
   {
      requireEnabled();
      return ViewsheetSessionService.warningsBody(
         sheetPropertyService.set(sessionToken, user, request.properties(), linkUri));
   }

   /**
    * {@code convert_data_source_to_worksheet} (Redmine #76739). The Options dialog's "Convert
    * Source to Worksheet" link, offered there only when the viewsheet's base is a Logical Model.
    * See {@link SheetPropertyService#convertDataSourceToWorksheet} for what this does and does
    * not do — in particular, it only saves the new worksheet asset; call
    * {@link #setDataSource} with the returned path to actually attach it.
    *
    * <p>{@code convertLogicModelToWorksheet}'s own "not a logical model" / "unsaved viewsheet"
    * refusals are plain {@link Exception}s, a type this controller's local
    * {@code @ExceptionHandler(PairingException.class)} does not recognize and neither does
    * {@link inetsoft.web.wiz.WizControllerErrorHandler} — left uncaught, either one reaches the
    * client as an opaque, unhelpful 500 ("unexpected server error") instead of naming the actual
    * problem. Confirmed live (2026-09-16): calling this against a viewsheet whose base was a
    * worksheet, not a logical model, surfaced exactly that opaque 500 before this wrapping was
    * added. Re-thrown as a {@link PairingException} carrying the original message, the same
    * catch-and-rewrap {@link #attachBaseWorksheet}/{@link #createViewsheet} already do for
    * {@code resolveDataSourceEntry}'s failures.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/convert-data-source-to-worksheet")
   public Map<String, Object> convertDataSourceToWorksheet(@PathVariable String sessionToken,
                                                            Principal user) throws Exception
   {
      requireEnabled();

      try {
         return sheetPropertyService.convertDataSourceToWorksheet(sessionToken, user);
      }
      catch(PairingException e) {
         throw e;
      }
      catch(Exception e) {
         throw new PairingException("Failed to convert data source to worksheet: " +
                                    e.getMessage(), e);
      }
   }

   public record HyperlinkRequest(String assembly, Integer row, Integer col, String colName,
                                  Boolean axis, Boolean text, Boolean titleLink,
                                  Boolean emptyPlotLink, Map<String, Object> link) {
      AssemblyHyperlinkService.Region region() {
         return new AssemblyHyperlinkService.Region(
            row, col, colName, Boolean.TRUE.equals(axis), Boolean.TRUE.equals(text),
            Boolean.TRUE.equals(titleLink), Boolean.TRUE.equals(emptyPlotLink));
      }
   }

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/hyperlink")
   public Map<String, Object> getHyperlink(@PathVariable String sessionToken,
                                           @RequestParam String assembly,
                                           @RequestParam(required = false) Integer row,
                                           @RequestParam(required = false) Integer col,
                                           @RequestParam(required = false) String colName,
                                           @RequestParam(required = false) boolean axis,
                                           @RequestParam(required = false) boolean text,
                                           @RequestParam(required = false) boolean titleLink,
                                           @RequestParam(required = false) boolean emptyPlotLink,
                                           Principal user)
      throws Exception
   {
      requireEnabled();
      return hyperlinkService.read(
         sessionToken, user, assembly,
         new AssemblyHyperlinkService.Region(
            row, col, colName, axis, text, titleLink, emptyPlotLink));
   }

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/hyperlink/types")
   public Map<String, Object> hyperlinkTypes(@PathVariable String sessionToken, Principal user)
      throws Exception
   {
      requireEnabled();
      // Static data, so nothing is exposed by skipping this -- but an agent that gets a clean
      // answer here while every other call reports SESSION_EXPIRED has a contradictory picture of
      // its own session to reason from.
      sessions.resolve(sessionToken, user);
      return hyperlinkService.linkTypes();
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/hyperlink")
   public Map<String, Object> setHyperlink(
      @PathVariable String sessionToken,
      @RequestBody HyperlinkRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user)
      throws Exception
   {
      requireEnabled();
      return ViewsheetSessionService.warningsBody(
         hyperlinkService.set(sessionToken, user, request.assembly(), request.region(),
                              request.link(), linkUri));
   }

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/hyperlink/link-targets")
   public Map<String, Object> listHyperlinkTargets(
      @PathVariable String sessionToken,
      @RequestParam(required = false) String folder,
      @RequestParam(required = false) String query,
      @RequestParam(required = false) Integer limit,
      Principal user) throws Exception
   {
      requireEnabled();
      return hyperlinkService.listLinkTargets(sessionToken, user, folder, query, limit);
   }

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/hyperlink/target-details")
   public Map<String, Object> hyperlinkTargetDetails(
      @PathVariable String sessionToken,
      @RequestParam(required = false) String assetLinkPath,
      @RequestParam(required = false) String assetLinkId,
      Principal user) throws Exception
   {
      requireEnabled();
      return hyperlinkService.describeTarget(sessionToken, user, assetLinkPath, assetLinkId);
   }

   public record ElementVisibilityRequest(String assembly, String element, String target,
                                          Boolean visible, Boolean secondary) {}
   public record PlotResizeRequest(String assembly, Double ratio, Boolean vertical,
                                   Boolean reset) {}

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/chart/elements")
   public Map<String, Object> chartElementVocabulary(@PathVariable String sessionToken,
                                                     @RequestParam(required = false)
                                                     String assembly,
                                                     Principal user)
      throws Exception
   {
      requireEnabled();

      // With an assembly the service resolves the runtime itself, to read that chart's real axes.
      if(assembly == null || assembly.isBlank()) {
         sessions.resolve(sessionToken, user);
         return chartElementService.vocabulary();
      }

      return chartElementService.vocabulary(sessionToken, user, assembly);
   }

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/chart/regions")
   public Map<String, Object> chartRegionVocabulary(@PathVariable String sessionToken,
                                                    Principal user)
   {
      requireEnabled();
      return chartRegionService.vocabulary();
   }

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/chart/region-properties")
   public Map<String, Object> listChartRegionProperties(@PathVariable String sessionToken,
                                                        @RequestParam String assembly,
                                                        @RequestParam String region,
                                                        @RequestParam String target,
                                                        @RequestParam(required = false)
                                                        String field,
                                                        Principal user)
      throws Exception
   {
      requireEnabled();
      return chartRegionService.list(sessionToken, user, assembly, region, target, field);
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/chart/region-properties")
   public Map<String, Object> setChartRegionProperties(@PathVariable String sessionToken,
                                        @RequestBody RegionPropertiesRequest request,
                                        @RequestParam(required = false, defaultValue = "")
                                        String linkUri,
                                        Principal user)
      throws Exception
   {
      requireEnabled();
      return ViewsheetSessionService.warningsBody(
         chartRegionService.set(sessionToken, user, request.assembly(), request.region(),
                             request.target(), request.field(), request.properties(), linkUri));
   }

   @GetMapping("/api/wiz/v1/agent/viewsheet/convert/vocabulary")
   public Map<String, Object> convertVocabulary() {
      requireEnabled();
      return convertService.vocabulary();
   }

   /**
    * Changes an assembly's type. Returns what was converted and, for a crosstab, what the
    * conversion discarded — the caller cannot see that from the resulting table.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/convert")
   public Map<String, Object> convertAssembly(@PathVariable String sessionToken,
                                              @RequestBody ConvertRequest request,
                                              @RequestParam(required = false, defaultValue = "")
                                              String linkUri,
                                              Principal user)
      throws Exception
   {
      requireEnabled();
      return convertService.convert(sessionToken, user, request.assembly(), request.to(), linkUri);
   }


   @GetMapping("/api/wiz/v1/agent/viewsheet/selection/vocabulary")
   public Map<String, Object> selectionVocabulary() {
      requireEnabled();
      return selectionService.vocabulary();
   }

   /**
    * Every candidate value of a selection list or selection tree, annotated with its live
    * Association-narrowed state (included/excluded/compatible) -- a pure read, no mutate, no undo
    * checkpoint, same shape as browseConditionValues.
    */
   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/selection/state")
   public Map<String, Object> selectionState(@PathVariable String sessionToken,
                                             @RequestParam String assembly,
                                             Principal user)
      throws Exception
   {
      requireEnabled();
      return selectionService.selectionState(sessionToken, user, assembly);
   }

   /**
    * Sets a selection assembly's state. The response reports how many sort cycles it took and
    * whether an active search string scoped the apply — neither is visible in the dashboard.
    * {@code search} sets that search string first, the same as typing into the widget's search
    * box, before the rest of the request is applied.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/selection")
   public Map<String, Object> setSelection(@PathVariable String sessionToken,
                                           @RequestBody SelectionRequest request,
                                           @RequestParam(required = false, defaultValue = "")
                                           String linkUri,
                                           Principal user)
      throws Exception
   {
      requireEnabled();
      return selectionService.setSelection(sessionToken, user, request.assembly(), request.values(),
                                          request.deselect(), request.sortOrder(),
                                          request.singleSelect(), request.additive(),
                                          request.search(), request.discardPending(), linkUri);
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/selection/clear")
   public Map<String, Object> clearSelection(@PathVariable String sessionToken,
                                             @RequestBody SelectionRequest request,
                                             @RequestParam(required = false, defaultValue = "")
                                             String linkUri,
                                             Principal user)
      throws Exception
   {
      requireEnabled();
      return selectionService.clearSelection(sessionToken, user, request.assembly(),
                                            request.discardPending(), linkUri);
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/selection/subtree")
   public Map<String, Object> selectSubtree(@PathVariable String sessionToken,
                                            @RequestBody SubtreeRequest request,
                                            @RequestParam(required = false, defaultValue = "")
                                            String linkUri,
                                            Principal user)
      throws Exception
   {
      requireEnabled();
      return selectionService.selectSubtree(sessionToken, user, request.assembly(), request.path(),
                                           request.mode(), request.discardPending(), linkUri);
   }

   public record SelectionRequest(String assembly, java.util.List<java.util.List<String>> values,
                                  java.util.List<java.util.List<String>> deselect, String sortOrder,
                                  Boolean singleSelect, Boolean additive, String search,
                                  Boolean discardPending) {}

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/calendar/display")
   public Map<String, Object> setCalendarDisplay(@PathVariable String sessionToken,
                                                 @RequestBody CalendarDisplayRequest request,
                                                 @RequestParam(required = false, defaultValue = "")
                                                 String linkUri,
                                                 Principal user)
      throws Exception
   {
      requireEnabled();
      return calendarService.setDisplay(sessionToken, user, request.assembly(), request.yearView(),
                                       request.doubleCalendar(), request.rangeComparison(),
                                       request.month(), request.secondMonth(), linkUri);
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/calendar/clear")
   public Map<String, Object> clearCalendar(@PathVariable String sessionToken,
                                            @RequestBody CalendarDisplayRequest request,
                                            @RequestParam(required = false, defaultValue = "")
                                            String linkUri,
                                            Principal user)
      throws Exception
   {
      requireEnabled();
      return calendarService.clear(sessionToken, user, request.assembly(), linkUri);
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/calendar/dates")
   public Map<String, Object> setCalendarDates(@PathVariable String sessionToken,
                                               @RequestBody CalendarDatesRequest request,
                                               @RequestParam(required = false, defaultValue = "")
                                               String linkUri,
                                               Principal user)
      throws Exception
   {
      requireEnabled();
      return calendarService.setDates(sessionToken, user, request.assembly(), request.dates(),
                                     linkUri);
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/input/value")
   public Map<String, Object> setInputValue(@PathVariable String sessionToken,
                                            @RequestBody InputValueRequest request,
                                            @RequestParam(required = false, defaultValue = "")
                                            String linkUri,
                                            Principal user)
      throws Exception
   {
      requireEnabled();
      return inputService.setValue(sessionToken, user, request.assembly(), request.value(), linkUri,
                                   Boolean.TRUE.equals(request.submit()));
   }

   /**
    * {@code click_submit}. Clicks a Submit button the way the Viewer does: applies the optional
    * pending input {@code values}, then runs the button's onClick script and its
    * Refresh-after-submit option (or, with {@code confirmed}, the Yes branch of the script's
    * {@code confirm()}).
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/submit/click")
   public Map<String, Object> clickSubmit(@PathVariable String sessionToken,
                                          @RequestBody ClickSubmitRequest request,
                                          @RequestParam(required = false, defaultValue = "")
                                          String linkUri,
                                          Principal user)
      throws Exception
   {
      requireEnabled();
      return inputService.clickSubmit(sessionToken, user, request.assembly(), request.values(),
                                      Boolean.TRUE.equals(request.confirmed()), linkUri);
   }

   /**
    * {@code get_input_value}. Read-only: the value(s) the runtime currently holds for the named
    * input assemblies (every input assembly when none is named). No checkpoint, no script run.
    */
   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/input/value")
   public Map<String, Object> getInputValue(@PathVariable String sessionToken,
                                            @RequestParam(required = false)
                                            List<String> assembly,
                                            Principal user)
      throws Exception
   {
      requireEnabled();
      return inputService.getValues(sessionToken, user, assembly);
   }

   /**
    * {@code get_output_value}. Read-only: the computed value, formatted value and tooltip text of the
    * named output assemblies (every data-bound output assembly when none is named). No checkpoint,
    * no refresh: the value is as of the assembly's last refresh.
    */
   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/output/value")
   public Map<String, Object> getOutputValue(@PathVariable String sessionToken,
                                             @RequestParam(required = false)
                                             List<String> assembly,
                                             Principal user)
      throws Exception
   {
      requireEnabled();
      return outputValueService.getValues(sessionToken, user, assembly);
   }

   /**
    * {@code set_assembly_maximized}. Toggles an assembly's runtime Maximize/Restore state --
    * the title-bar "Show Enlarged"/"Show Actual Size" button -- distinct from the assembly's
    * persisted design-time size ({@code edit(op:"resize")}).
    *
    * @param width  optional override for the maximized size, in place of a fixed default (there
    *               is no real browser viewport for a headless caller to measure). Ignored when
    *               {@code maximized} is false.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/assembly/max-mode")
   public Map<String, Object> setAssemblyMaxMode(@PathVariable String sessionToken,
                                                 @RequestBody MaxModeRequest request,
                                                 @RequestParam(required = false, defaultValue = "")
                                                 String linkUri,
                                                 Principal user)
      throws Exception
   {
      requireEnabled();
      return maxModeService.setMaxMode(sessionToken, user, request.assembly(), request.maximized(),
                                       request.width(), request.height(), linkUri);
   }

   /**
    * {@code set_selection_layout}. A Selection List's column count and the measure text/bar widths
    * -- the Composer sets these only by dragging, so they are in no property-dialog model --
    * plus {@code collapsed} (a list/range slider inside a Selection Container) and
    * {@code expandAll} (a Selection Tree) and {@code titleRatio} (a Selection Container's
    * title / selected-text width split, targeted at the container or a filter inside it).
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/selection/layout")
   public Map<String, Object> setSelectionLayout(@PathVariable String sessionToken,
                                                 @RequestBody SelectionLayoutRequest request,
                                                 @RequestParam(required = false, defaultValue = "")
                                                 String linkUri,
                                                 Principal user)
      throws Exception
   {
      requireEnabled();
      return selectionLayoutService.setLayout(sessionToken, user, request.assembly(),
                                              request.columnCount(), request.measureTextWidth(),
                                              request.measureBarWidth(), request.collapsed(),
                                              request.expandAll(), request.titleRatio(), linkUri);
   }

   /** {@code get_selection_layout}. The stored layout; no checkpoint, no broadcast. */
   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/selection/layout")
   public Map<String, Object> getSelectionLayout(@PathVariable String sessionToken,
                                                 @RequestParam String assembly, Principal user)
      throws Exception
   {
      requireEnabled();
      return selectionLayoutService.getLayout(sessionToken, user, assembly);
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/form-table/insert-row")
   public Map<String, Object> formTableInsertRow(@PathVariable String sessionToken,
                                                 @RequestBody FormTableInsertRowRequest request,
                                                 @RequestParam(required = false, defaultValue = "")
                                                 String linkUri,
                                                 Principal user)
      throws Exception
   {
      requireEnabled();
      boolean append = isFormTableAppendMode(request.mode());
      return formTableRowService.insertRow(sessionToken, user, request.assembly(), request.index(),
                                           append, linkUri);
   }

   /**
    * {@code mode} is the closed set insert/append, case-insensitive; omitted or blank means
    * insert. Anything else is refused rather than silently treated as insert.
    */
   private static boolean isFormTableAppendMode(String mode) {
      String normalized = mode == null ? "" : mode.trim().toLowerCase(Locale.ROOT);

      return switch(normalized) {
         case "", "insert" -> false;
         case "append" -> true;
         default -> throw new IllegalArgumentException(
            "'mode' must be one of insert, append, got '" + mode + "'.");
      };
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/form-table/delete-rows")
   public Map<String, Object> formTableDeleteRows(@PathVariable String sessionToken,
                                                  @RequestBody FormTableDeleteRowsRequest request,
                                                  @RequestParam(required = false, defaultValue = "")
                                                  String linkUri,
                                                  Principal user)
      throws Exception
   {
      requireEnabled();
      return formTableRowService.deleteRows(sessionToken, user, request.assembly(), request.rows(),
                                            linkUri);
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/form-table/set-cell")
   public Map<String, Object> formTableSetCell(@PathVariable String sessionToken,
                                               @RequestBody FormTableSetCellRequest request,
                                               @RequestParam(required = false, defaultValue = "")
                                               String linkUri,
                                               Principal user)
      throws Exception
   {
      requireEnabled();
      return formTableRowService.setCell(sessionToken, user, request.assembly(), request.row(),
                                         request.col(), request.value(), linkUri);
   }

   /**
    * {@code form_table_read}: a checkpoint-free paged read of a Form table's rows with their
    * state and the pending-edit flag. {@code offset} defaults to 0 and {@code limit} to 50.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/form-table/read")
   public Map<String, Object> formTableRead(@PathVariable String sessionToken,
                                            @RequestBody FormTableReadRequest request,
                                            @RequestParam(required = false, defaultValue = "")
                                            String linkUri,
                                            Principal user)
      throws Exception
   {
      requireEnabled();
      return formTableRowService.read(sessionToken, user, request.assembly(),
                                      request.offset() == null ? 0 : request.offset(),
                                      request.limit() == null ? 50 : request.limit(), linkUri);
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/form-table/apply")
   public Map<String, Object> formTableApply(@PathVariable String sessionToken,
                                             @RequestBody FormTableApplyRequest request,
                                             @RequestParam(required = false, defaultValue = "")
                                             String linkUri,
                                             Principal user)
      throws Exception
   {
      requireEnabled();
      return formTableRowService.apply(sessionToken, user, request.assembly(), linkUri);
   }

   /**
    * {@code embedded_table_set_cells}: a batch of cell edits to a plain (non-Form) Embedded Table,
    * the Viewer's {@code changeCellText}. Everything is validated before anything is written; see
    * {@link EmbeddedTableCellService}.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/embedded-table/set-cells")
   public Map<String, Object> embeddedTableSetCells(@PathVariable String sessionToken,
                                                    @RequestBody EmbeddedTableSetCellsRequest request,
                                                    @RequestParam(required = false, defaultValue = "")
                                                    String linkUri,
                                                    Principal user)
      throws Exception
   {
      requireEnabled();
      return embeddedTableCellService.setCells(sessionToken, user, request.assembly(),
                                               request.changes(), linkUri);
   }

   /**
    * {@code form_table_import_excel}: the Viewer's Import Excel for an offline-edited export of
    * the paired dashboard. Replaces the pending rows of the Form tables the file has named ranges
    * for; nothing is committed until {@code form_table_apply}. See {@link FormTableImportService}
    * for what is refused and why.
    */
   @PostMapping(value = "/api/wiz/v1/agent/viewsheet/{sessionToken}/form-table/import-excel",
                consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
   public Map<String, Object> formTableImportExcel(@PathVariable String sessionToken,
                                                   @RequestPart(value = "file", required = false)
                                                   MultipartFile file,
                                                   @RequestParam(required = false) String fileType,
                                                   @RequestParam(required = false)
                                                   Boolean discardPending,
                                                   @RequestParam(required = false, defaultValue = "")
                                                   String linkUri,
                                                   Principal user)
      throws Exception
   {
      requireEnabled();

      if(file == null || file.isEmpty()) {
         throw new IllegalArgumentException("'file' is required and must not be empty.");
      }

      return formTableImportService.importExcel(sessionToken, user, file.getBytes(), fileType,
                                                Boolean.TRUE.equals(discardPending), linkUri);
   }

   /**
    * {@code upload_image}: the Composer's Image assembly &gt; Static Image &gt; Upload. Adds the
    * image to the paired dashboard's uploaded images; any Image assembly can then select it as
    * {@code ^UPLOADED^<name>}. See {@link ViewsheetImageUploadService} for what is refused.
    *
    * @param name the name to store the image under; defaults to the uploaded file's own name
    */
   @PostMapping(value = "/api/wiz/v1/agent/viewsheet/{sessionToken}/images",
                consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
   public Map<String, Object> uploadImage(@PathVariable String sessionToken,
                                          @RequestPart(value = "file", required = false)
                                          MultipartFile file,
                                          @RequestParam(required = false) String name,
                                          Principal user)
      throws Exception
   {
      requireEnabled();

      if(file == null || file.isEmpty()) {
         throw new IllegalArgumentException("'file' is required and must not be empty.");
      }

      String imageName = name != null && !name.isBlank() ? name : file.getOriginalFilename();
      return imageUploadService.upload(sessionToken, user, file.getBytes(), imageName);
   }

   /**
    * {@code get_column_options}. {@code col} is either a 0-based visible-column index or a
    * column name -- see {@link ColumnOptionService} for why that resolution happens there rather
    * than in the wiz plugin.
    */
   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/column-options")
   public ColumnOptionDialogModel getColumnOptions(@PathVariable String sessionToken,
                                                    @RequestParam String assembly,
                                                    @RequestParam String col,
                                                    Principal user)
      throws Exception
   {
      requireEnabled();
      return columnOptionService.get(sessionToken, user, assembly, col);
   }

   public record ColumnOptionsPatchRequest(String assembly, Object col, boolean enableColumnEditing,
                                           String inputControl, EditorModel editor) {}

   /** {@code set_column_options}. */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/column-options")
   public Map<String, Object> setColumnOptions(
      @PathVariable String sessionToken,
      @RequestBody ColumnOptionsPatchRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user)
      throws Exception
   {
      requireEnabled();
      return ViewsheetSessionService.warningsBody(
         columnOptionService.set(sessionToken, user, request.assembly(), request.col(),
                                 request.enableColumnEditing(), request.inputControl(),
                                 request.editor(), linkUri));
   }

   public record SetParametersRequest(Map<String, List<Object>> values) {}

   /**
    * {@code collect_parameters}. Lists the variables the connected viewsheet's source query and
    * viewsheet tree reference -- the same computation StyleBI's own "Parameters" prompt dialog
    * uses, minus anything already bound to an on-canvas input assembly (use set_input_value for
    * those).
    */
   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/parameters")
   public List<ParameterModel> listParameters(
      @PathVariable String sessionToken, Principal user)
      throws Exception
   {
      requireEnabled();
      return parameterCollectionService.list(sessionToken, user);
   }

   /**
    * {@code set_parameters}. Applies the given values and refreshes the viewsheet -- the same
    * effect as answering the "Parameters" prompt dialog and clicking OK.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/parameters")
   public Map<String, Object> setParameters(@PathVariable String sessionToken,
                                            @RequestBody SetParametersRequest request,
                                            @RequestParam(required = false, defaultValue = "")
                                            String linkUri,
                                            Principal user)
      throws Exception
   {
      requireEnabled();
      return parameterValueService.setValues(sessionToken, user, request.values(), linkUri);
   }

   public record CalendarDisplayRequest(String assembly, Boolean yearView, Boolean doubleCalendar,
                                        Boolean rangeComparison, String month,
                                        String secondMonth) {}
   public record CalendarDatesRequest(String assembly, java.util.List<String> dates) {}
   public record ClickSubmitRequest(String assembly,
                                    java.util.List<InputValueService.SubmitValue> values,
                                    Boolean confirmed) {}
   public record InputValueRequest(String assembly, java.util.List<Object> value,
                                   Boolean submit) {}
   public record SelectionLayoutRequest(String assembly, Number columnCount,
                                        Number measureTextWidth, Number measureBarWidth,
                                        Boolean collapsed, Boolean expandAll,
                                        Number titleRatio) {}
   public record MaxModeRequest(String assembly, boolean maximized, Integer width, Integer height) {}

   /** {@code mode}: "insert" (the default -- shifts {@code index} and after down one) or
    *  "append" (inserts after {@code index} instead). Anything else is treated as "insert". */
   public record FormTableInsertRowRequest(String assembly, int index, String mode) {}
   public record FormTableDeleteRowsRequest(String assembly, java.util.List<Integer> rows) {}
   public record FormTableSetCellRequest(String assembly, int row, int col, String value) {}
   public record FormTableApplyRequest(String assembly) {}
   public record FormTableReadRequest(String assembly, Integer offset, Integer limit) {}
   public record EmbeddedTableSetCellsRequest(
      String assembly, java.util.List<EmbeddedTableCellService.CellChange> changes) {}

   public record SubtreeRequest(String assembly, java.util.List<String> path, String mode,
                                Boolean discardPending) {}

   public record ConvertRequest(String assembly, String to) {}

   public record RegionPropertiesRequest(String assembly, String region, String target,
                                         String field, Map<String, Object> properties) {}

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/chart/element-visibility")
   public Map<String, Object> setChartElementVisibility(
      @PathVariable String sessionToken,
      @RequestBody ElementVisibilityRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user) throws Exception
   {
      requireEnabled();

      if(request.visible() == null) {
         throw new IllegalArgumentException(
            "set_chart_element_visibility requires 'visible' — true to show, false to hide. " +
            "Defaulting it either way would guess at the caller's intent.");
      }

      return ViewsheetSessionService.warningsBody(
         chartElementService.setVisibility(sessionToken, user, request.assembly(),
                                        request.element(), request.target(), request.visible(),
                                        Boolean.TRUE.equals(request.secondary()), linkUri));
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/chart/plot-size")
   public Map<String, Object> resizeChartPlot(@PathVariable String sessionToken,
                               @RequestBody PlotResizeRequest request,
                               @RequestParam(required = false, defaultValue = "") String linkUri,
                               Principal user)
      throws Exception
   {
      requireEnabled();
      return ViewsheetSessionService.warningsBody(
         chartElementService.resizePlot(sessionToken, user, request.assembly(), request.ratio(),
                                     Boolean.TRUE.equals(request.vertical()),
                                     Boolean.TRUE.equals(request.reset()), linkUri));
   }

   /**
    * The read half of the plot-size pair. It exists because the write above had no observable at
    * all: the ratio scales the plot's minimum size, which shows up as scrollbars in the browser,
    * and the agent's own render is fitted to the assembly box so it cannot show them.
    */
   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/chart/plot-size")
   public Map<String, Object> getChartPlotSize(@PathVariable String sessionToken,
                                               @RequestParam String assembly,
                                               Principal user)
      throws Exception
   {
      requireEnabled();
      return chartElementService.readPlotSize(sessionToken, user, assembly);
   }

   public record HierarchyDimensionRequest(String assembly, List<String> columns,
                                           List<String> dateLevels) {}

   public record HierarchyDimensionDeleteRequest(String assembly, int index) {}

   public record HierarchyDimensionUpdateRequest(String assembly, int index,
                                                 List<String> columns, List<String> dateLevels) {}

   /**
    * {@code list_hierarchy_dimensions}. A chart or crosstab's custom drill hierarchy dimensions,
    * with the index each one is removed by, plus the columns still free to build one from.
    */
   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/hierarchy/dimensions")
   public Map<String, Object> listHierarchyDimensions(@PathVariable String sessionToken,
                                                       @RequestParam String assembly,
                                                       Principal user)
      throws Exception
   {
      requireEnabled();
      return hierarchyDimensionService.list(sessionToken, user, assembly);
   }

   /**
    * {@code add_hierarchy_dimension}. Appends a dimension whose levels are the given columns, in
    * order -- the write path {@code hierarchyPropertyPaneModel.dimensions} has no other way to
    * reach (bug #76771).
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/hierarchy/dimensions")
   public Map<String, Object> addHierarchyDimension(
      @PathVariable String sessionToken,
      @RequestBody HierarchyDimensionRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user) throws Exception
   {
      requireEnabled();
      return hierarchyDimensionService.add(sessionToken, user, request.assembly(),
                                           request.columns(), request.dateLevels(), linkUri);
   }

   /**
    * {@code remove_hierarchy_dimension}. Removes the dimension at the index
    * {@code list_hierarchy_dimensions} reports.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/hierarchy/dimensions/delete")
   public Map<String, Object> removeHierarchyDimension(
      @PathVariable String sessionToken,
      @RequestBody HierarchyDimensionDeleteRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user) throws Exception
   {
      requireEnabled();
      return hierarchyDimensionService.remove(sessionToken, user, request.assembly(),
                                              request.index(), linkUri);
   }

   /**
    * {@code update_hierarchy_dimension}. Replaces the ordered levels of the dimension at the index
    * {@code list_hierarchy_dimensions} reports, keeping that index.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/hierarchy/dimensions/update")
   public Map<String, Object> updateHierarchyDimension(
      @PathVariable String sessionToken,
      @RequestBody HierarchyDimensionUpdateRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user) throws Exception
   {
      requireEnabled();
      return hierarchyDimensionService.update(sessionToken, user, request.assembly(),
                                              request.index(), request.columns(),
                                              request.dateLevels(), linkUri);
   }

   public record TargetLineRequest(String assembly, String measure, String value, String label,
                                   String lineStyle, String lineColor, String fillAboveColor,
                                   String fillBelowColor) {}

   public record FormulaTargetRequest(String assembly, String measure, String formula,
                                      Boolean entireChart, String label, String lineStyle,
                                      String lineColor, String fillAboveColor,
                                      String fillBelowColor) {}

   public record BandTargetRequest(String assembly, String measure, String from, String to,
                                   String fromLabel, String toLabel, String fillColor,
                                   Boolean entireChart, String lineStyle, String lineColor,
                                   String fillAboveColor, String fillBelowColor) {}

   public record StatisticsTargetRequest(String assembly, String measure, String statistic,
                                         String value, Boolean sample, Boolean entireChart,
                                         String label, String lineStyle, String lineColor,
                                         String fillAboveColor, String fillBelowColor,
                                         String percentageOf) {}

   public record TargetLineDeleteRequest(String assembly, List<Integer> indexes) {}

   /**
    * One request for every kind: the service reads the kind off the existing target and refuses
    * a field that belongs to another one. Null means "keep the current value".
    */
   public record EditTargetRequest(String assembly, Integer index, String measure,
                                   String lineStyle, String lineColor, String fillAboveColor,
                                   String fillBelowColor, Boolean entireChart, String value,
                                   String formula, String label, String from, String to,
                                   String fromLabel, String toLabel, String fillColor,
                                   String statistic, String statisticValue, Boolean sample,
                                   String percentageOf) {}

   /**
    * {@code list_chart_target_lines}. The chart's target (goal) lines, with the index each one is
    * removed by, and what this chart will accept.
    */
   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/chart/target-lines")
   public Map<String, Object> listChartTargetLines(@PathVariable String sessionToken,
                                                   @RequestParam String assembly,
                                                   Principal user)
      throws Exception
   {
      requireEnabled();
      return chartTargetLineService.list(sessionToken, user, assembly);
   }

   /**
    * {@code add_chart_target_line}. Adds a fixed-value target line -- the Targets tab's "line"
    * target, at a constant.
    *
    * <p>Not to be confused with the chart's trend line ({@code trendLineType} et al. through
    * {@code set_assembly_properties}), which is a statistical fit through the data rather than a
    * goal at a value the caller names.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/chart/target-lines")
   public Map<String, Object> addChartTargetLine(
      @PathVariable String sessionToken,
      @RequestBody TargetLineRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user) throws Exception
   {
      requireEnabled();
      return chartTargetLineService.add(sessionToken, user, request.assembly(), request.measure(),
                                        request.value(), request.label(), request.lineStyle(),
                                        request.lineColor(), request.fillAboveColor(),
                                        request.fillBelowColor(), linkUri);
   }

   /**
    * {@code add_chart_target kind:"formula"}. A line target whose value is Average, Min, Max,
    * Median or Sum of the chart's data, optionally over the Entire Chart rather than per facet
    * panel -- the Line panel of the Targets dialog with a formula in the value box.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/chart/target-lines/formula")
   public Map<String, Object> addChartFormulaTarget(
      @PathVariable String sessionToken,
      @RequestBody FormulaTargetRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user) throws Exception
   {
      requireEnabled();
      return chartTargetLineService.addFormulaLine(
         sessionToken, user, request.assembly(), request.measure(), request.formula(),
         request.entireChart(), request.label(), request.lineStyle(), request.lineColor(),
         request.fillAboveColor(), request.fillBelowColor(), linkUri);
   }

   /**
    * {@code add_chart_target kind:"band"}. The Band panel of the Targets dialog: from/to
    * boundaries (numbers or formulas), their labels, and an optional band fill.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/chart/target-lines/band")
   public Map<String, Object> addChartBandTarget(
      @PathVariable String sessionToken,
      @RequestBody BandTargetRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user) throws Exception
   {
      requireEnabled();
      return chartTargetLineService.addBand(
         sessionToken, user, request.assembly(), request.measure(), request.from(), request.to(),
         request.fromLabel(), request.toLabel(), request.fillColor(), request.entireChart(),
         request.lineStyle(), request.lineColor(), request.fillAboveColor(),
         request.fillBelowColor(), linkUri);
   }

   /**
    * {@code add_chart_target kind:"statistics"}. The Statistics panel of the Targets dialog:
    * standard deviation, confidence interval, percentiles, quantiles or percentage.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/chart/target-lines/statistics")
   public Map<String, Object> addChartStatisticsTarget(
      @PathVariable String sessionToken,
      @RequestBody StatisticsTargetRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user) throws Exception
   {
      requireEnabled();
      return chartTargetLineService.addStatistics(
         sessionToken, user, request.assembly(), request.measure(), request.statistic(),
         request.value(), request.sample(), request.entireChart(), request.label(),
         request.lineStyle(), request.lineColor(), request.fillAboveColor(),
         request.fillBelowColor(), request.percentageOf(), linkUri);
   }

   /**
    * {@code remove_chart_target_line}. Removes targets by the indexes
    * {@code list_chart_target_lines} reports -- band and statistics targets as well as lines.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/chart/target-lines/delete")
   public Map<String, Object> removeChartTargetLine(
      @PathVariable String sessionToken,
      @RequestBody TargetLineDeleteRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user) throws Exception
   {
      requireEnabled();
      return chartTargetLineService.remove(sessionToken, user, request.assembly(),
                                           request.indexes(), linkUri);
   }

   /**
    * {@code edit_chart_target}. Changes an existing target in place, by the index
    * {@code list_chart_target_lines} reports -- the Targets tab's Edit button. The target keeps
    * its position and kind; only the fields in the request change.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/chart/target-lines/edit")
   public Map<String, Object> editChartTarget(
      @PathVariable String sessionToken,
      @RequestBody EditTargetRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user) throws Exception
   {
      requireEnabled();
      return chartTargetLineService.edit(
         sessionToken, user, request.assembly(), request.index(),
         new ChartTargetLineService.EditFields(
            request.measure(), request.lineStyle(), request.lineColor(),
            request.fillAboveColor(), request.fillBelowColor(), request.entireChart(),
            request.value(), request.formula(), request.label(), request.from(), request.to(),
            request.fromLabel(), request.toLabel(), request.fillColor(), request.statistic(),
            request.statisticValue(), request.sample(), request.percentageOf()),
         linkUri);
   }

   /**
    * One clause in the flat condition vocabulary. {@code junction} joins it to the NEXT clause,
    * so the last clause must not carry one — {@link ConditionVocabulary} enforces that.
    *
    * <p>{@code equal} turns {@code less_than}/{@code greater_than} into their "or equal to" form.
    * {@code level} is the clause's nesting depth for parenthesization — omitted or {@code null}
    * means flat (level 0), matching the historical behavior.
    *
    * <p>{@code junctionLevel} is the level of the junction to the next clause; see
    * {@link ConditionVocabulary.Clause#junctionLevel()} for when it's needed.
    */
   public record ConditionClause(String field, String operator, List<Object> values,
                                 String junction, Boolean negated, Boolean equal, Integer level,
                                 Integer junctionLevel) {
      ConditionVocabulary.Clause toClause() {
         return new ConditionVocabulary.Clause(field, operator, values, junction,
                                               Boolean.TRUE.equals(negated),
                                               Boolean.TRUE.equals(equal),
                                               level == null ? 0 : level,
                                               junctionLevel);
      }
   }

   public record ConditionRequest(String assembly, List<ConditionClause> conditions) {}

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/condition")
   public Map<String, Object> getCondition(@PathVariable String sessionToken,
                                           @RequestParam String assembly,
                                           Principal user)
      throws Exception
   {
      requireEnabled();
      return conditionService.read(sessionToken, user, assembly);
   }

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/condition/vocabulary")
   public Map<String, Object> conditionVocabulary(@PathVariable String sessionToken,
                                                  Principal user)
      throws Exception
   {
      requireEnabled();
      // vocabulary() is a pure static lookup with no per-sheet-type argument, so this only needs
      // resolve()'s underlying liveness/ownership/pane-scope check, not its VIEWSHEET-hardcoded
      // RuntimeViewsheet lookup -- which made this endpoint unreachable from a worksheet-only
      // session (it would 100% throw "Viewsheet runtime not found or expired", mislabeling a
      // worksheet session as an invalid viewsheet one). requireSession() is the sheet-type-agnostic
      // check resolve() itself calls before doing that VIEWSHEET-specific part.
      sessions.requireSession(sessionToken, user);
      return conditionService.vocabulary();
   }

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/condition/values")
   public Object browseConditionValues(@PathVariable String sessionToken,
                                       @RequestParam String assembly,
                                       @RequestParam String column,
                                       Principal user)
      throws Exception
   {
      requireEnabled();
      return conditionService.browseValues(sessionToken, user, assembly, column);
   }

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/condition/date-ranges")
   public Object conditionDateRanges(@PathVariable String sessionToken, Principal user)
      throws Exception
   {
      requireEnabled();
      return conditionService.dateRanges(sessionToken, user);
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/condition")
   public Map<String, Object> setCondition(
      @PathVariable String sessionToken,
      @RequestBody ConditionRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user) throws Exception
   {
      requireEnabled();
      List<ConditionVocabulary.Clause> clauses = new java.util.ArrayList<>();

      if(request.conditions() != null) {
         for(ConditionClause clause : request.conditions()) {
            clauses.add(clause.toClause());
         }
      }

      AssemblyConditionService.SetResult result =
         conditionService.setWithWarnings(sessionToken, user, request.assembly(), clauses, linkUri);
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("ok", true);
      out.put("conditionCount", result.applied());

      if(!result.warnings().isEmpty()) {
         out.put("warning", String.join(" ", result.warnings()));
      }

      return out;
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/condition/clear")
   public void clearCondition(@PathVariable String sessionToken,
                              @RequestBody ConditionRequest request,
                              @RequestParam(required = false, defaultValue = "") String linkUri,
                              Principal user)
      throws Exception
   {
      requireEnabled();
      conditionService.clear(sessionToken, user, request.assembly(), linkUri);
   }

   /**
    * A minimal, LLM-facing font override for a highlight. Booleans rather than
    * {@link FontInfo}'s CSS-style-string fields (e.g. {@code fontStyle: "italic"}), matching the
    * boolean {@code bold}/{@code italic} shape {@code ApplyHighlightModel.FontInfo} already uses
    * elsewhere in this package for the same concept.
    */
   public record FontRequest(String fontFamily, Integer fontSize, Boolean bold, Boolean italic,
                             Boolean underline, Boolean strikethrough) {
      FontInfo toFontInfo() {
         FontInfo info = new FontInfo();
         info.setFontFamily(fontFamily);
         info.setFontSize(fontSize == null ? null : String.valueOf(fontSize));
         info.setFontWeight(Boolean.TRUE.equals(bold) ? "bold" : "normal");
         info.setFontStyle(Boolean.TRUE.equals(italic) ? "italic" : "normal");
         info.setFontUnderline(Boolean.TRUE.equals(underline) ? "underline" : "normal");
         info.setFontStrikethrough(Boolean.TRUE.equals(strikethrough) ? "strikethrough" : "normal");
         return info;
      }
   }

   public record HighlightRequest(String assembly, Integer row, Integer col, String colName,
                                  Boolean axis, Boolean text,
                                  String name, String foreground, String background,
                                  FontRequest fontInfo,
                                  List<ConditionClause> conditions, Boolean applyRow,
                                  Boolean replace, String newName, Integer position) {
      AssemblyHighlightService.Region region() {
         return highlightRegion(row, col, colName, axis, text);
      }

      AssemblyHighlightService.Highlight highlight() {
         List<ConditionVocabulary.Clause> clauses = new java.util.ArrayList<>();

         if(conditions != null) {
            for(ConditionClause clause : conditions) {
               clauses.add(clause.toClause());
            }
         }

         return new AssemblyHighlightService.Highlight(
            name, foreground, background, fontInfo == null ? null : fontInfo.toFontInfo(),
            clauses, Boolean.TRUE.equals(applyRow));
      }
   }

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/highlights")
   public Map<String, Object> listHighlights(@PathVariable String sessionToken,
                                             @RequestParam String assembly,
                                             @RequestParam(required = false) Integer row,
                                             @RequestParam(required = false) Integer col,
                                             @RequestParam(required = false) String colName,
                                             @RequestParam(required = false) Boolean axis,
                                             @RequestParam(required = false) Boolean text,
                                             Principal user)
      throws Exception
   {
      requireEnabled();
      return highlightService.list(sessionToken, user, assembly,
                                   highlightRegion(row, col, colName, axis, text));
   }

   /**
    * A {@code null} Region means "the caller named no location", which
    * {@link AssemblyHighlightService#list}/{@code set}/{@code delete} read as "fall forward to
    * the first data cell if the default region has nothing to highlight". Building a
    * {@code Region} unconditionally — as this used to — collapses that signal before it arrives:
    * the record's own compact constructor normalizes a null row/col to 0, so every call produced
    * a non-null {@code Region(0, 0, ...)} and the fall-forward became dead code. Omitting
    * {@code row}/{@code col} then always addressed cell (0,0) — a table's header — and was
    * refused for exposing no highlightable fields.
    *
    * <p>{@code colName} is a standalone address, not a qualifier on {@code row}/{@code col} — a
    * chart has no rows or columns, so picking one of its measures to highlight is addressed by
    * {@code colName} alone. Collapsing to {@code null} on {@code row == null && col == null}
    * without also checking {@code colName} silently drops that address: {@code read()} then
    * substitutes {@code Region.whole()}, whose {@code colName} is also null, so
    * {@code HighlightDialogService} resolves no measure and the call is refused for exposing no
    * highlightable fields. Before this method existed the same request worked, because the old
    * unconditional {@code Region(row, col, colName, ...)} construction preserved {@code colName}
    * even while normalizing {@code row}/{@code col} to 0.
    */
   private static AssemblyHighlightService.Region highlightRegion(Integer row, Integer col,
                                                                   String colName, Boolean axis,
                                                                   Boolean text)
   {
      return row == null && col == null && colName == null &&
         axis == null && text == null ? null
         : new AssemblyHighlightService.Region(row, col, colName, Boolean.TRUE.equals(axis),
                                               Boolean.TRUE.equals(text));
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/highlights")
   public Map<String, Object> setHighlight(@PathVariable String sessionToken,
                                           @RequestBody HighlightRequest request,
                                           @RequestParam(required = false, defaultValue = "")
                                           String linkUri,
                                           Principal user)
      throws Exception
   {
      requireEnabled();
      AssemblyHighlightService.SetResult result = highlightService.set(
         sessionToken, user, request.assembly(), request.region(), request.highlight(),
         Boolean.TRUE.equals(request.replace()), linkUri, request.newName(), request.position());
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("ok", true);

      // Echo what was applied so a client can tell this server from one that predates rename/move.
      if(result.appliedName() != null) {
         out.put("renamedTo", result.appliedName());
      }

      if(result.appliedPosition() != null) {
         out.put("position", result.appliedPosition());
      }

      if(!result.warnings().isEmpty()) {
         out.put("warning", String.join(" ", result.warnings()));
      }

      return out;
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/highlights/delete")
   public Map<String, Object> deleteHighlight(@PathVariable String sessionToken,
                               @RequestBody HighlightRequest request,
                               @RequestParam(required = false, defaultValue = "") String linkUri,
                               Principal user)
      throws Exception
   {
      requireEnabled();
      return ViewsheetSessionService.warningsBody(
         highlightService.delete(sessionToken, user, request.assembly(), request.region(),
                                 request.name(), linkUri));
   }

   public record DateComparisonRequest(String assembly, String periods, String level,
                                       String endDate, Boolean endToday, String interval,
                                       Boolean useFacet, Boolean onlyShowMostRecentDate,
                                       String comparisonOption, String shareAssembly,
                                       Boolean toDate, Boolean inclusive,
                                       List<DateComparisonService.CustomPeriod> customPeriods,
                                       String intervalEndDate, Boolean intervalEndToday,
                                       String intervalGranularity,
                                       String intervalContextLevel) {
      DateComparisonService.Comparison comparison() {
         return new DateComparisonService.Comparison(
            periods, level, endDate, Boolean.TRUE.equals(endToday), interval, useFacet,
            onlyShowMostRecentDate, comparisonOption, shareAssembly, toDate, inclusive,
            customPeriods, intervalEndDate, intervalEndToday, intervalGranularity,
            intervalContextLevel);
      }
   }

   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/date-comparison")
   public Map<String, Object> getDateComparison(@PathVariable String sessionToken,
                                                @RequestParam String assembly,
                                                Principal user)
      throws Exception
   {
      requireEnabled();
      return comparisonService.read(sessionToken, user, assembly);
   }

   /**
    * Sets a date comparison. The response reports whether the comparison retargeted a bound
    * date dimension's runtime grouping level to match the comparison period — see
    * {@link DateComparisonService#set}.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/date-comparison")
   public Map<String, Object> setDateComparison(
      @PathVariable String sessionToken,
      @RequestBody DateComparisonRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user) throws Exception
   {
      requireEnabled();
      return comparisonService.set(sessionToken, user, request.assembly(), request.comparison(),
                                   linkUri);
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/date-comparison/clear")
   public Map<String, Object> clearDateComparison(
      @PathVariable String sessionToken,
      @RequestBody DateComparisonRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user) throws Exception
   {
      requireEnabled();
      List<String> sharers =
         comparisonService.sharersOf(sessionToken, user, request.assembly());
      Map<String, Object> body = ViewsheetSessionService.warningsBody(
         comparisonService.clear(sessionToken, user, request.assembly(), linkUri));

      if(sharers == null || sharers.isEmpty()) {
         return body;
      }

      Map<String, Object> out = new LinkedHashMap<>();

      if(body != null) {
         out.putAll(body);
      }

      out.put("sharersCleared", sharers);
      return out;
   }

   // ── Layout: list_layouts, get_layout, set_print_layout, manage_device_layout, ──────────
   // ── edit_layout_objects, set_layout_table_options, layout_undo, layout_redo ────────────
   //
   // Validation and delegation only, exactly like every other family in this file (Global
   // Constraint 3 of the layout implementation plan) -- every hazard this family exists to
   // guard against (Hazard 1's preview-clone isolation, Hazard 2's undo-stack-reset-on-switch,
   // Hazard 3's scaleFont-zero refusal) is handled inside the five services below, never here.
   //
   // edit_layout_objects/set_layout_table_options pass CONTENT as the requested region -- the
   // spec never surfaces "region" (header/footer/content) as a caller-facing concept, and
   // LayoutReadService.get() itself only ever projects VSLayoutService.CONTENT, so this
   // controller passes that same constant through rather than inventing a region parameter
   // nothing else in this plugin family exposes. For a print layout, edit_layout_objects'
   // move_resize and remove fall back to HEADER/FOOTER when the name is not in CONTENT
   // (LayoutMutationService.resolveRegion); set_layout_table_options does not.

   /** {@code list_layouts}. */
   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/layout/list")
   public Map<String, Object> listLayouts(@PathVariable String sessionToken, Principal user)
      throws Exception
   {
      requireEnabled();
      return layoutReadService.list(sessionToken, user);
   }

   /**
    * {@code get_layout}. The name is a query parameter, so a layout named "list" is not
    * shadowed by {@link #listLayouts}.
    */
   @GetMapping(value = "/api/wiz/v1/agent/viewsheet/{sessionToken}/layout", params = "name")
   public LayoutModel getLayoutByName(@PathVariable String sessionToken,
                                      @RequestParam("name") String layoutName, Principal user)
      throws Exception
   {
      requireEnabled();
      return layoutReadService.get(sessionToken, user, layoutName);
   }

   /**
    * {@code get_layout} of older plugins. A layout named "list" can't be read here, because
    * {@link #listLayouts} takes that path.
    */
   @GetMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/layout/{layoutName}")
   public LayoutModel getLayout(@PathVariable String sessionToken,
                                @PathVariable String layoutName, Principal user)
      throws Exception
   {
      requireEnabled();
      return layoutReadService.get(sessionToken, user, layoutName);
   }

   public record LayoutPrintPatchRequest(Map<String, Object> properties) {}

   /** {@code set_print_layout}. */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/layout/print")
   public Map<String, Object> setPrintLayout(
      @PathVariable String sessionToken,
      @RequestBody LayoutPrintPatchRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user)
      throws Exception
   {
      requireEnabled();
      return ViewsheetSessionService.warningsBody(
         printDeviceLayoutPropertyService.setPrintLayout(sessionToken, user,
                                                         request.properties(), linkUri));
   }

   public record LayoutPrintClearRequest(Boolean confirmed) {}

   /** {@code set_print_layout} with {@code clear:true}: remove the print layout. */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/layout/print/clear")
   public PrintDeviceLayoutPropertyService.ClearPrintLayoutResult clearPrintLayout(
      @PathVariable String sessionToken,
      @RequestBody(required = false) LayoutPrintClearRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user)
      throws Exception
   {
      requireEnabled();
      boolean confirmed = request != null && Boolean.TRUE.equals(request.confirmed());
      return printDeviceLayoutPropertyService.clearPrintLayout(sessionToken, user, confirmed,
                                                               linkUri);
   }

   public record LayoutDevicePatchRequest(String action, Map<String, Object> properties) {}

   /** {@code manage_device_layout}. */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/layout/device")
   public Map<String, Object> manageDeviceLayout(
      @PathVariable String sessionToken,
      @RequestBody LayoutDevicePatchRequest request,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user)
      throws Exception
   {
      requireEnabled();
      return ViewsheetSessionService.warningsBody(
         printDeviceLayoutPropertyService.manageDeviceLayout(
            sessionToken, user, request.action(), request.properties(), linkUri));
   }

   public record LayoutObjectsRequest(String layoutName, String op,
                                      List<Map<String, Object>> objects, Boolean confirmed,
                                      String area) {}

   /** {@code edit_layout_objects}. */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/layout/objects")
   public Map<String, Object> editLayoutObjects(@PathVariable String sessionToken,
                                                @RequestBody LayoutObjectsRequest request,
                                                Principal user)
      throws Exception
   {
      requireEnabled();
      return layoutMutationService.editObjects(sessionToken, user, request.layoutName(),
                                               request.op(),
                                               LayoutMutationService.regionForArea(request.area()),
                                               request.objects(),
                                               Boolean.TRUE.equals(request.confirmed()));
   }

   public record LayoutTableOptionsRequest(String layoutName, String objectName,
                                           int tableLayout) {}

   /** {@code set_layout_table_options}. */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/layout/table-options")
   public void setLayoutTableOptions(@PathVariable String sessionToken,
                                     @RequestBody LayoutTableOptionsRequest request,
                                     Principal user)
      throws Exception
   {
      requireEnabled();
      layoutMutationService.setTableLayoutOptions(sessionToken, user, request.layoutName(),
                                                  request.objectName(), VSLayoutService.CONTENT,
                                                  request.tableLayout());
   }

   public record LayoutUndoRedoRequest(String layoutName) {}

   /** {@code layout_undo}. */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/layout/undo")
   public Map<String, Object> layoutUndo(@PathVariable String sessionToken,
                                         @RequestBody LayoutUndoRedoRequest request,
                                         Principal user)
      throws Exception
   {
      requireEnabled();
      return layoutUndoService.layoutUndo(sessionToken, user, request.layoutName());
   }

   /** {@code layout_redo}. */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/layout/redo")
   public Map<String, Object> layoutRedo(@PathVariable String sessionToken,
                                         @RequestBody LayoutUndoRedoRequest request,
                                         Principal user)
      throws Exception
   {
      requireEnabled();
      return layoutUndoService.layoutRedo(sessionToken, user, request.layoutName());
   }

   /**
    * Request body for the save endpoint. Mirrors
    * {@link inetsoft.web.wiz.worksheet.WorksheetAgentController.SaveRequest}.
    *
    * @param name  optional name/path to save the viewsheet as (e.g. {@code "agent_vs_1"} or
    *              {@code "My Folder/agent_vs_1"}). Required when the viewsheet is untitled
    *              (i.e. has not been saved before). When omitted the viewsheet is saved in-place.
    * @param scope optional scope — {@code "global"} (default) for the shared repository,
    *              {@code "user"} for the user's private folder.
    * @param confirmOverwrite {@code true} to proceed when
    *              {@code name} collides with an asset that already exists, mirroring
    *              {@code WorksheetAgentController.SaveRequest}'s own {@code confirmed} field and
    *              {@code SaveViewsheetDialogService.validateSaveViewSheet}'s "already exists,
    *              overwrite?" confirmation. {@code null}/{@code false} (the default) refuses the
    *              save instead of silently overwriting the existing asset. Deliberately a field
    *              distinct from the tool-level pane-session {@code confirmed} gate (an unrelated
    *              confirmation a caller may need at the same time) — see the plugin's own
    *              {@code save_viewsheet} schema.
    */
   public record SaveRequest(String name, String scope, Boolean confirmOverwrite) {
      /** Compatibility constructor for callers built before {@code confirmOverwrite} was added. */
      public SaveRequest(String name, String scope) {
         this(name, scope, null);
      }
   }

   private static boolean isSameSavedAsset(AssetEntry a, AssetEntry b) {
      return a.getType() == b.getType() && a.getScope() == b.getScope() &&
         java.util.Objects.equals(a.getPath(), b.getPath()) &&
         java.util.Objects.equals(a.getUser(), b.getUser()) &&
         java.util.Objects.equals(a.getOrgID(), b.getOrgID());
   }

   /**
    * Counts the other open runtimes of the same asset that hold unsaved edits. The lookup is not
    * scoped to the agent's own principal: a Composer tab belongs to the browser's principal, which
    * is a different principal from the agent's even for the same human user, so a principal-scoped
    * lookup never sees the tab (Redmine #81758 feedback). Copies are matched by owner identity.
    */
   private int countOtherCopiesWithUnsavedEdits(RuntimeViewsheet rvs, AssetEntry entry,
                                                Principal agent)
   {
      Principal owner = rvs.getUser() != null ? rvs.getUser() : agent;
      RuntimeViewsheet[] open = viewsheetService.getRuntimeViewsheets(null);
      int count = 0;

      if(open != null) {
         for(RuntimeViewsheet rs : open) {
            if(rs != null && rs.getEntry() != null && rs.getID() != null &&
               !rs.getID().equals(rvs.getID()) &&
               !rs.getID().contains(ViewsheetService.PREVIEW_VIEWSHEET) &&
               isSameOwner(owner, rs.getUser()) &&
               isSameSavedAsset(entry, rs.getEntry()) && rs.getCurrent() != rs.getSavePoint())
            {
               count++;
            }
         }
      }

      return count;
   }

   private static boolean isSameOwner(Principal a, Principal b) {
      return a != null && b != null && a.getName() != null && a.getName().equals(b.getName());
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/save")
   public Map<String, Object> save(@PathVariable String sessionToken,
                                   @RequestBody(required = false) SaveRequest body,
                                   Principal user) throws PairingException
   {
      requireEnabled();
      RuntimeViewsheet rvs = sessions.resolve(sessionToken, user);
      AssetEntry oldEntry = rvs.getEntry();
      AssetEntry entry = oldEntry;
      String name = body != null && body.name() != null ? body.name().trim() : null;

      // Mirrors save-viewsheet-dialog.component.ts's own client-only validators
      // (FormValidators.assetEntryBannedCharacters / assetNameStartWithCharDigit) -- a
      // pre-existing gap on both the UI's own Java submit path and this agent path, since
      // neither validator exists server-side anywhere. Validated before the runtime is touched,
      // like every other check in this class.
      //
      // Only the LAST path segment is validated: unlike the dialog's own leaf-only alias field
      // (the folder is chosen separately there via selectFolder()), this endpoint's 'name' is
      // documented to accept a full "My Folder/agent_vs_1" path, where '/' is a legal separator
      // rather than a banned character. Reuses WorksheetPropertyDialogService.requireValidAlias
      // rather than a second drifting copy of the same regexes (see its own javadoc); that method
      // already treats null/empty as "not this check's concern", so the more helpful
      // "Viewsheet is unsaved... Provide a 'name'" message below still fires first for that case.
      String leaf = name != null && name.contains("/")
         ? name.substring(name.lastIndexOf('/') + 1) : name;

      try {
         WorksheetPropertyDialogService.requireValidAlias(leaf);
      }
      catch(MessageException e) {
         throw new PairingException(e.getMessage());
      }

      // Bug #78593 (same guard as WorksheetAgentController.save): a leading, trailing or doubled
      // '/' leaves an empty folder/entry name. "Folder/Name" stays legal.
      if(name != null && (name.startsWith("/") || name.endsWith("/") || name.contains("//"))) {
         throw new PairingException(
            "'name' must not start or end with '/' or contain '//' (empty folder name); " +
            "use \"Folder/Name\" for a nested path.");
      }

      boolean wasTemporary = oldEntry.getScope() == AssetRepository.TEMPORARY_SCOPE;

      if(wasTemporary) {
         if(name == null || name.isEmpty()) {
            throw new PairingException(
               "Viewsheet is unsaved (\"" + oldEntry.toView() + "\"). Provide a 'name' to save it " +
               "(e.g. \"agent_vs_1\").");
         }
      }

      if(!(user instanceof XPrincipal xp)) {
         throw new PairingException("Cannot save: agent principal is not an XPrincipal (" +
                                    user.getClass().getName() + ")");
      }

      if(name != null && !name.isEmpty()) {
         IdentityID uname = IdentityID.getIdentityIDFromKey(user.getName());
         int assetScope = WizUtil.resolveAssetScope(body == null ? null : body.scope());
         IdentityID owner = assetScope == AssetRepository.USER_SCOPE ? uname : null;
         entry = new AssetEntry(assetScope, AssetEntry.Type.VIEWSHEET, name, owner, uname.orgID);

         // SaveViewsheetDialogService.validateSaveViewSheet already refuses (pending confirmation)
         // an overwrite of an existing entry via this same isDuplicatedEntry check -- this agent
         // path never called the equivalent, so a second save_viewsheet({name:"X"}) silently
         // overwrote whatever "X" already held with no signal anything collided. Mirrors
         // WorksheetAgentController.save()'s own L2-Group10 fix.
         try {
            if(viewsheetService.isDuplicatedEntry(viewsheetService.getAssetRepository(), entry)
               && !Boolean.TRUE.equals(body.confirmOverwrite()))
            {
               throw new PairingException(
                  "'" + name + "' already exists. Pass confirmOverwrite:true to overwrite it, " +
                  "or choose a different name.");
            }
         }
         catch(PairingException e) {
            throw e;
         }
         catch(Exception e) {
            throw new PairingException("Failed to check for a duplicate name: " + e.getMessage(), e);
         }
      }

      // Bug #81758: an in-place save overwrites any other open copy of the same asset that holds
      // unsaved edits (edited in the Composer or another session), so require confirmation.
      if(!wasTemporary && (entry == oldEntry || isSameSavedAsset(entry, oldEntry)) &&
         !(body != null && Boolean.TRUE.equals(body.confirmOverwrite())))
      {
         int others = countOtherCopiesWithUnsavedEdits(rvs, oldEntry, user);

         if(others > 0) {
            throw new PairingException(
               others + " other open copy(ies) of '" + oldEntry.getPath() + "' with unsaved " +
               "edits (edited in the Composer or another session); saving overwrites them. " +
               "Re-open the asset to attach, or pass confirmOverwrite:true.");
         }
      }

      // Bug #79530: verify the user's write permission here, before ensureParentFolder creates
      // anything and before setViewsheet writes.
      WizUtil.requireSaveWritePermission(viewsheetService.getAssetRepository(), entry, xp,
                                         "viewsheet");

      Map<String, Object> result = new LinkedHashMap<>();

      // Mirrors the Composer UI's audit: a named save (SaveViewsheetDialogService) records a
      // create, success or failure; an in-place save (ComposerViewsheetService) records an edit
      // only after it succeeds. Everything rejected above, the duplicate-name prompt and the
      // write-permission check included, is UI pre-validation and writes no record.
      boolean named = name != null && !name.isEmpty();
      AssetEntry auditParent = entry.getParent();
      String objectName =
         (auditParent != null ? auditParent.getDescription() + "/" : "") + entry.getName();

      try {
         if(entry != oldEntry && ensureParentFolder(entry, xp)) {
            result.put("createdFolder", entry.getParent().getPath());
         }
      }
      catch(PairingException e) {
         auditSave(named, entry, objectName, xp, e.getMessage());
         throw e;
      }

      try {
         viewsheetService.setViewsheet(rvs.getViewsheet(), entry, xp, true, true);
         rvs.setEntry(entry);

         // Propagates a pending binding rename to dependent assets, same as WorksheetAgentController
         // .save()'s own PVA-011 fix. Deliberately unconditional, NOT a mirror of the UI: the UI's
         // own save paths only do this when isUpdateDepend() is true, and otherwise discard the
         // pending rename (clearRenameDep). With no human here to answer that prompt, this path
         // always answers "yes" instead. Safe either way -- both calls are no-ops when nothing is
         // pending for this runtime id.
         viewsheetService.fixRenameDepEntry(rvs.getID(), entry);
         boolean renamesApplied = viewsheetService.needRenameDep(rvs.getID());
         viewsheetService.renameDep(rvs.getID());

         rvs.setSavePoint(rvs.getCurrent());

         // Bug #78662: the pending rename was just applied to STORAGE; this runtime still holds
         // the pre-rename sheet (renameDep never touches it), so a saved runtime would stay
         // bound to the old table/column and look clean. Reload it from the healed storage.
         if(renamesApplied) {
            try {
               if(StaleViewsheetReloader.reload(rvs, viewsheetService.getAssetRepository(), false)) {
                  result.put("reloaded", true);
                  result.put("message", "Viewsheet saved; renamed table/column bindings were " +
                     "applied and the open viewsheet was reloaded from the saved copy (undo " +
                     "history restarted).");
               }
               else {
                  result.put("warning", "Viewsheet saved and renamed bindings were applied to " +
                     "the saved copy, but the open session was not reloaded because its " +
                     "layouts differ from the saved copy; it may still use the old " +
                     "table/column names.");
               }
            }
            catch(Exception e) {
               LOG.warn("Failed to reload viewsheet runtime {} after save", rvs.getID(), e);
               result.put("warning", "Viewsheet saved and renamed bindings were applied to the " +
                  "saved copy, but reloading the open session failed (" + e.getMessage() +
                  "); it may still use the old table/column names.");
            }
         }

         // Mirrors SaveViewsheetDialogService.saveViewsheet(): the old entry's autosave draft is
         // orphaned once this (its first real save) lands, since nothing else ever cleans it up.
         if(wasTemporary) {
            AutoSaveUtils.deleteAutoSaveFile(oldEntry, user);
         }
      }
      catch(Exception e) {
         auditSave(named, entry, objectName, xp, e.getMessage());
         throw new PairingException("Failed to save viewsheet: " + e.getMessage(), e);
      }

      auditSave(named, entry, objectName, xp, null);
      broadcast.broadcastSave(rvs, rvs.getID(), user);

      if(result.get("reloaded") != null && rvs.getSocketSessionId() != null) {
         broadcast.broadcastRefresh(rvs, SheetType.VIEWSHEET, rvs.getID(), user);
      }

      return result;
   }

   /**
    * Writes the save's audit record: a create (success or failure) for a named save, an edit for
    * an in-place save that succeeded. A failed in-place save writes nothing, as in the UI.
    */
   private static void auditSave(boolean named, AssetEntry entry, String objectName,
                                 XPrincipal xp, String error)
   {
      if(!named && error != null) {
         return;
      }

      ActionRecord record = SUtil.getActionRecord(
         xp, named ? ActionRecord.ACTION_NAME_CREATE : ActionRecord.ACTION_NAME_EDIT, objectName,
         AssetEventUtil.getObjectType(entry));

      if(error != null) {
         record.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
         record.setActionError(error);
      }

      Audit.getInstance().auditAction(record, xp);
   }

   /**
    * Creates the parent folder of a dashboard about to be saved when it does not exist yet, so a
    * "Folder/name" save works the way {@code save_worksheet} does. {@code setSheet} only creates
    * a missing parent for non-viewsheets and otherwise fails with an unrelated "Cannot move
    * Dashboard to subfolder" message.
    *
    * <p>A dashboard folder lives in the repository registry and in asset storage; creating it
    * through the registry writes both (the registry's add-folder event writes the storage half),
    * which a bare {@code AssetRepository.addFolder} would not. The registry creates every missing
    * level itself. It does no permission check, so write permission is verified first on the
    * nearest existing ancestor, the same check {@code setSheet} makes next for the new sheet.
    *
    * @return {@code true} if a folder was created.
    */
   boolean ensureParentFolder(AssetEntry entry, XPrincipal xp) throws PairingException {
      AssetEntry parent = entry.getParent();

      if(parent == null || parent.isRoot()) {
         return false;
      }

      String path = parent.getPath();

      try {
         AssetRepository repository = viewsheetService.getAssetRepository();

         if(repository.containsEntry(parent)) {
            return false;
         }

         AssetEntry ancestor = parent.getParent();

         while(ancestor != null && !ancestor.isRoot() && !repository.containsEntry(ancestor)) {
            ancestor = ancestor.getParent();
         }

         // Bug #80043: validate only the segments that are actually about to be newly created
         // (between the nearest already-existing ancestor, exclusive, and 'parent', inclusive) --
         // not the whole path -- so an ordinary re-save into an already-existing, possibly
         // nonconforming, folder never gets refused.
         String existingPrefix = ancestor != null && !ancestor.isRoot() ? ancestor.getPath() : null;
         String newSegments = existingPrefix != null ?
            path.substring(existingPrefix.length() + 1) : path;

         for(String segment : newSegments.split("/")) {
            try {
               WorksheetPropertyDialogService.requireValidAlias(segment);
            }
            catch(MessageException e) {
               throw new PairingException(e.getMessage());
            }
         }

         if(ancestor != null) {
            repository.checkAssetPermission(xp, ancestor, ResourceAction.WRITE);
         }

         boolean userScope = entry.getScope() == AssetRepository.USER_SCOPE;
         IdentityID owner = userScope ? entry.getUser() : null;
         String registryPath = userScope ? Tool.MY_DASHBOARD + "/" + path : path;

         // Bug #80043: ensureParentFolder only checked containsEntry(parent) (same-type, folder
         // vs. folder), so a folder could be created at a path an existing viewsheet/dashboard
         // already occupies. Mirrors RepositoryTreeController's own add-folder checks. Checked on
         // every newly-created accumulated prefix (not just the deepest 'path'), because
         // RepletRegistry.addFolder creates each intermediate segment unconditionally and the
         // ancestor-walk above can't see a wrong-typed asset (e.g. a dashboard) occupying an
         // intermediate segment -- its containsEntry probe is folder-typed only.
         String accumulatedPath = existingPrefix;

         for(String segment : newSegments.split("/")) {
            accumulatedPath = accumulatedPath == null ? segment : accumulatedPath + "/" + segment;
            String accumulatedRegistryPath =
               userScope ? Tool.MY_DASHBOARD + "/" + accumulatedPath : accumulatedPath;

            if(SUtil.isDuplicatedRepositoryPath(accumulatedRegistryPath, owner)) {
               throw new PairingException(
                  "Folder '" + accumulatedPath + "' cannot be created: '" + accumulatedPath +
                  "' already exists as a different asset.");
            }
         }

         repletRegistryService.addRepositoryFolder(registryPath, null, null, owner);

         if(!repository.containsEntry(parent)) {
            throw new PairingException(
               "Folder '" + path + "' was created in the registry but is missing from storage; " +
               "run repair_repository_folders or contact an administrator.");
         }
      }
      catch(PairingException e) {
         throw e;
      }
      catch(Exception e) {
         throw new PairingException("Cannot create folder '" + path + "': " + e.getMessage(), e);
      }

      return true;
   }

   /**
    * Request body for the attach-base-worksheet endpoint.
    *
    * @param path       path of an existing worksheet or logical-model asset to attach as this
    *                   viewsheet's base (e.g. {@code "Sample Queries/customers"} for a worksheet,
    *                   {@code "MyDataSource/MyModel"} for a logical model). Not used for
    *                   {@code type:"physicalTable"} -- use {@code datasource}/{@code table}
    *                   instead.
    * @param scope      optional scope to resolve {@code path} in — {@code "global"} (default) for
    *                   the shared repository, {@code "user"} for the caller's private folder.
    *                   Ignored for {@code type:"physicalTable"}.
    * @param type       {@code "worksheet"} (the default, for backward compatibility with every
    *                   caller that predates this field), {@code "logicalModel"}, or
    *                   {@code "physicalTable"}. {@code "query"} is a deprecated source type and is
    *                   not supported here.
    * @param datasource data source name. Required when {@code type} is {@code "physicalTable"}.
    * @param table      physical table name within {@code datasource}. Required when {@code type}
    *                   is {@code "physicalTable"}.
    * @param force      when the viewsheet already has a base, repoints it to the newly-resolved
    *                   source instead of refusing; existing assembly bindings that do not survive
    *                   on the new source are cleared. Absent (including a body-less/pre-existing
    *                   request) means {@code false}. Ignored when the viewsheet has no base yet.
    */
   public record AttachBaseWorksheetRequest(String path, String scope, String type,
                                            String datasource, String table, Boolean force) {
      /** Backward-compatible 5-arg form: every pre-existing caller implies force:false. */
      public AttachBaseWorksheetRequest(String path, String scope, String type,
                                        String datasource, String table) {
         this(path, scope, type, datasource, table, null);
      }

      /** Backward-compatible 2-arg form: every pre-existing caller implies type:"worksheet". */
      public AttachBaseWorksheetRequest(String path, String scope) {
         this(path, scope, null, null, null, null);
      }
   }

   /**
    * Resolves a caller-named data source into a permission-checked {@link AssetEntry}, for
    * whichever of the three source types the agent surface supports: {@code worksheet} (the
    * default), {@code logicalModel}, or {@code physicalTable}. {@code query}
    * ({@code AssetEntry.Type.QUERY}) is deliberately not supported — it is a deprecated source
    * type. Shared by {@link #attachBaseWorksheet} and {@code create_viewsheet} — do not duplicate
    * this resolution logic elsewhere.
    *
    * <p>A caller-supplied {@code path} (the {@code worksheet}/{@code logicalModel} branches) is
    * refused if it contains a caret, right after that branch's own null/empty check — see
    * {@link WizUtil#requireNoCaret}. The {@code physicalTable} branch does not take a raw path
    * (it resolves by {@code datasource}/{@code table} name instead), so it needs no such check.
    *
    * @throws PairingException naming the specific missing/invalid field or resolution failure —
    *                          never a generic message.
    */
   private AssetEntry resolveDataSourceEntry(String type, String path, String scope,
                                             String datasource, String table, XPrincipal xp,
                                             java.util.function.Supplier<AssetRepository> repSupplier)
      throws Exception
   {
      String effectiveType = type == null || type.isBlank() ? "worksheet" : type;
      IdentityID uname = IdentityID.getIdentityIDFromKey(xp.getName());

      if("worksheet".equals(effectiveType)) {
         if(path == null || path.isBlank()) {
            throw new PairingException(
               "Provide a 'path' naming the worksheet asset to attach " +
               "(e.g. \"Sample Queries/customers\").");
         }

         WizUtil.requireNoCaret(path, "path");

         int assetScope = WizUtil.resolveAssetScope(scope);
         IdentityID owner = assetScope == AssetRepository.USER_SCOPE ? uname : null;
         AssetEntry entry = new AssetEntry(assetScope, AssetEntry.Type.WORKSHEET, path.trim(),
                                           owner, uname.orgID);

         // permission=true so this actually enforces read access, unlike the superficially
         // similar getSheet(entry, null, false, ...) probe used elsewhere in this codebase for
         // freshness checks (e.g. ComposerViewsheetService.checkWorksheetChanged) -- that call
         // deliberately skips the permission check, which would be wrong here: this is a
         // caller-supplied path naming an arbitrary asset, and only checking existence would let
         // an agent confirm a worksheet's presence/absence without being able to read it.
         //
         // repSupplier is not resolved until a validated request actually needs it -- create_
         // viewsheet's caller resolves a repository via a real (non-mocked, non-trivial) static
         // lookup that can itself throw when the server isn't fully up, and that failure must
         // never pre-empt a plain missing-field refusal (confirmed by a failing test: without
         // this, a physicalTable request missing 'table' surfaced a ShutdownException instead of
         // the "requires 'table'" message, because the repository was being fetched unconditionally
         // before any field was even checked).
         AssetRepository rep = repSupplier.get();
         Object resolved;

         try {
            resolved = rep.getSheet(entry, xp, true, AssetContent.ALL, false);
         }
         catch(Exception e) {
            throw new PairingException(
               "no worksheet named '" + path + "' was found, or you lack permission to read it", e);
         }

         if(resolved == null) {
            throw new PairingException(
               "no worksheet named '" + path + "' was found, or you lack permission to read it");
         }

         return entry;
      }
      else if("logicalModel".equals(effectiveType)) {
         if(path == null || path.isBlank()) {
            throw new PairingException(
               "Provide a 'path' naming the logical model, e.g. \"MyDataSource/MyModel\".");
         }

         WizUtil.requireNoCaret(path, "path");

         String trimmedPath = path.trim();
         int sepIdx = trimmedPath.lastIndexOf('/');

         if(sepIdx <= 0 || sepIdx == trimmedPath.length() - 1) {
            throw new PairingException(
               "'path' must be \"<datasource>/<model>\" (e.g. \"MyDataSource/MyModel\"), " +
               "got \"" + path + "\".");
         }

         // The bare AssetEntry constructor below never populates the entry's property map, but
         // AbstractAssetEngine.getQueryEntries's isLogicModel() branch -- the code that
         // rep.getEntries() dispatches into for a LOGIC_MODEL entry -- resolves the data model
         // from entry.getProperty("prefix")/entry.getProperty("source"), not from the entry's
         // path. Populate them the same way getQueryEntries's own isDataSource() branch does when
         // it builds a LOGIC_MODEL entry by walking the tree, splitting on the LAST '/' (the
         // datasource name may itself contain '/', e.g. "Examples/Orders"), so the probe below
         // actually resolves instead of always seeing a null datasource and returning empty.
         String datasourceName = trimmedPath.substring(0, sepIdx);
         String modelName = trimmedPath.substring(sepIdx + 1);

         AssetEntry entry = new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.LOGIC_MODEL,
                                           trimmedPath, null, uname.orgID);
         entry.setProperty("prefix", datasourceName);
         entry.setProperty("source", modelName);
         // The viewsheet dependency handlers recognise a logical-model base entry by this property
         // (as the Composer tree entries carry it); without it the model dependency is not recorded.
         entry.setProperty("mainType", ObjectInfo.LOGICAL_MODEL);
         // Viewsheet.getWorksheet reads this to build a SourceInfo when the viewsheet is opened.
         entry.setProperty("type", XSourceInfo.MODEL + "");

         // Unlike a worksheet/viewsheet, a logical model is not an AbstractSheet -- rep.getSheet()
         // does not apply. rep.getEntries(entry, user, ResourceAction.READ) IS the permission +
         // existence probe here: it is READ-gated by the ResourceAction argument, and an empty/
         // null result means either the model does not exist, has no fields, or the caller cannot
         // read it -- all three collapse to the same refusal, matching the worksheet branch's own
         // "not found or no permission" phrasing rather than distinguishing them.
         AssetRepository rep = repSupplier.get();
         AssetEntry[] probe;

         try {
            probe = rep.getEntries(entry, xp, ResourceAction.READ);
         }
         catch(Exception e) {
            throw new PairingException(
               "no logical model named '" + path + "' was found, or you lack permission to read it", e);
         }

         if(probe == null || probe.length == 0) {
            throw new PairingException(
               "no logical model named '" + path + "' was found, or you lack permission to read it");
         }

         return entry;
      }
      else if("physicalTable".equals(effectiveType)) {
         if(datasource == null || datasource.isBlank()) {
            throw new PairingException(
               "type:\"physicalTable\" requires 'datasource' naming the data source.");
         }

         if(table == null || table.isBlank()) {
            throw new PairingException(
               "type:\"physicalTable\" requires 'table' naming the physical table.");
         }

         return resolvePhysicalTableEntry(datasource.trim(), table.trim(), xp, repSupplier.get());
      }
      else {
         throw new PairingException(
            "Unknown type \"" + type + "\" -- must be \"worksheet\", \"logicalModel\", or " +
            "\"physicalTable\" (\"query\" is a deprecated source type and is not supported here).");
      }
   }

   /**
    * Resolves a physical table by (datasource, table) name to its own {@link AssetEntry}, by
    * BROWSING the datasource's tree via {@link AssetRepository#getEntries} rather than
    * hand-constructing a {@code PHYSICAL_TABLE} entry's {@code SourceInfo} properties
    * (prefix/source/type/catalog/schema/...) — those are populated by the repository's own
    * JDBC-metadata walk (see {@code AbstractAssetEngine.createPhysicalEntry}) and are not safe to
    * reproduce by hand: a hand-built entry with the wrong properties would look accepted and
    * silently render nothing, the same failure class as PWA-006/PWA-007.
    *
    * @throws PairingException if no table named {@code table} is found under {@code datasource},
    *                          or the caller lacks permission to read it
    */
   private AssetEntry resolvePhysicalTableEntry(String datasource, String table, XPrincipal xp,
                                                AssetRepository rep) throws Exception
   {
      AssetEntry root = new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.DATA_SOURCE,
                                       datasource, null);
      root.setProperty("prefix", datasource);
      root.setProperty("source", datasource);
      AssetEntry found = findPhysicalTableEntry(root, table, xp, rep, 0);

      if(found == null) {
         throw new PairingException(
            "no physical table named '" + table + "' was found in data source '" + datasource +
            "', or you lack permission to read it");
      }

      return found;
   }

   /**
    * Recursively walks a physical-table datasource tree (tables may be nested under
    * catalog/schema folders of arbitrary depth) looking for a leaf table entry matching
    * {@code table} by name. {@code depth} bounds the walk against a structurally malformed tree
    * (e.g. a folder reporting itself as its own child) rather than looping forever — a real
    * datasource tree is never this deep.
    */
   private AssetEntry findPhysicalTableEntry(AssetEntry folder, String table, XPrincipal xp,
                                             AssetRepository rep, int depth) throws Exception
   {
      if(depth > 10) {
         throw new PairingException(
            "physical table lookup for '" + table + "' did not terminate within a reasonable " +
            "folder depth");
      }

      AssetEntry[] children = rep.getEntries(folder, xp, ResourceAction.READ);

      if(children == null) {
         return null;
      }

      for(AssetEntry child : children) {
         if(child.isPhysicalTable() &&
            (table.equals(child.getName()) || table.equals(child.getProperty("source"))))
         {
            return child;
         }
      }

      for(AssetEntry child : children) {
         if(child.isFolder() && !child.isPhysicalTable()) {
            AssetEntry found = findPhysicalTableEntry(child, table, xp, rep, depth + 1);

            if(found != null) {
               return found;
            }
         }
      }

      return null;
   }

   /**
    * {@code attach_base_worksheet}. Attaches an existing, named worksheet asset as this paired
    * viewsheet's base, for a viewsheet that currently has none — closing the gap
    * {@code open_base_worksheet} deliberately leaves open (it can only ever follow an
    * already-attached base, never name one). When the viewsheet already has a base, refuses
    * unless {@code force:true} is passed, in which case it repoints to the newly-resolved source
    * and updates existing assembly bindings via
    * {@link ViewsheetPropertyDialogService#updateBoundAssemblies} — the same binding-repair logic
    * the Composer UI's own Viewsheet Properties dialog uses when its data source is changed.
    *
    * <p>This never persists the viewsheet — like every other mutation on this controller, it only
    * updates the paired session's own in-memory {@link Viewsheet}. Call {@code save_viewsheet}
    * separately once ready.</p>
    *
    * <p>The actual write routes through {@link ViewsheetSessionService#mutate}, so a successful (or
    * partially-applied) attach/repoint gets a checkpoint and is undoable via {@code /undo} like
    * every other mutating endpoint here. The hasBase-and-not-forced refusal is a pure no-op and
    * deliberately stays outside {@code mutate} so it does not itself create a checkpoint.</p>
    *
    * <p>On failure this rolls back {@code setBaseEntry}/{@code reloadBaseWorksheet} to the previous
    * base so a failed attach ordinarily leaves the session as it was before this call -- except in
    * the rare case where the restore-reload itself also fails (e.g. a repository-wide outage), in
    * which case the thrown message says so explicitly rather than claiming a clean rollback. This
    * also cannot undo a partial {@link ViewsheetPropertyDialogService#updateBoundAssemblies} run if
    * it throws partway through several assemblies -- that non-atomicity is shared with the Composer
    * UI's own datasource-swap path and tracked separately.</p>
    *
    * @param sessionToken the token obtained at join time
    * @param body         the worksheet path to attach, and whether to force a repoint
    * @param user         the authenticated agent principal
    * @throws PairingException if the session is invalid/expired, the viewsheet already has a
    *                          base and {@code force} was not set, no {@code path} was supplied, or
    *                          {@code path} does not name a worksheet the caller can read
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/attach-base-worksheet")
   public void attachBaseWorksheet(@PathVariable String sessionToken,
                                   @RequestBody AttachBaseWorksheetRequest body,
                                   Principal user) throws Exception
   {
      requireEnabled();

      // Read-only refusal check, deliberately outside sessions.mutate(...): a call that changes
      // nothing must not create a checkpoint or broadcast a refresh, but everything mutate()
      // touches gets both (see its own javadoc) -- appropriate for a partially-applied write, not
      // for a no-op. This resolve is separate from (and in addition to) the one mutate() performs
      // for the actual write below.
      RuntimeViewsheet probeRvs = sessions.resolve(sessionToken, user);
      Viewsheet probeVs = probeRvs.getViewsheet();
      boolean hasBase = probeVs.getBaseEntry() != null;
      boolean force = body != null && Boolean.TRUE.equals(body.force());

      if(hasBase && !force) {
         throw new PairingException(
            "This viewsheet already has a base worksheet (\"" + probeVs.getBaseEntry().toView() +
            "\"). Pass force:true to repoint it to a different source -- existing assembly " +
            "bindings that do not survive on the new source will be cleared -- or use " +
            "open_base_worksheet to inspect the current one.");
      }

      if(!(user instanceof XPrincipal xp)) {
         throw new PairingException("Cannot attach base worksheet: agent principal is not an " +
                                    "XPrincipal (" + user.getClass().getName() + ")");
      }

      RuntimeViewsheet[] rvsHolder = new RuntimeViewsheet[1];

      sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         rvsHolder[0] = rvs;
         Viewsheet vs = rvs.getViewsheet();

         // Recomputed from the actual mutate() target rather than reusing the outer pre-mutate
         // probe's hasBase/oldEntry/oldWs -- those are only valid for the no-op refusal check
         // above (which must stay outside mutate()), not for the write/rollback below.
         boolean hasBaseNow = vs.getBaseEntry() != null;
         AssetEntry oldEntry = hasBaseNow ? vs.getBaseEntry() : null;
         Worksheet oldWs = hasBaseNow ? vs.getBaseWorksheet() : null;

         // The caret check on 'path' lives in resolveDataSourceEntry itself (shared with
         // create_viewsheet), not here -- see that method's javadoc. rep is resolved lazily
         // (only once resolveDataSourceEntry's own field checks pass) so a refusal on a bad field
         // never triggers a real getAssetRepository() call, matching create_viewsheet's own
         // supplier contract for this same shared method.
         AssetRepository[] repHolder = new AssetRepository[1];
         AssetEntry entry;

         try {
            entry = resolveDataSourceEntry(body == null ? null : body.type(),
               body == null ? null : body.path(), body == null ? null : body.scope(),
               body == null ? null : body.datasource(), body == null ? null : body.table(), xp,
               () -> repHolder[0] = rvs.getAssetRepository());
         }
         catch(PairingException e) {
            throw e;
         }
         catch(Exception e) {
            throw new PairingException("Failed to attach base worksheet: " + e.getMessage(), e);
         }

         AssetRepository rep = repHolder[0];
         boolean reloadSucceeded = false;

         try {
            vs.setBaseEntry(entry);
            vs.reloadBaseWorksheet(rep, xp);
            reloadSucceeded = true;

            if(hasBaseNow) {
               // Embedded VIEWSHEET_ASSET child-viewsheet assemblies are out of scope here --
               // they bind to their own separate base, unaffected by the outer sheet's repoint.
               viewsheetPropertyDialogService.updateBoundAssemblies(oldEntry, oldWs, vs);
            }

            // Mirrors the Composer UI's own datasource-swap (ViewsheetPropertyDialogService
            // #setViewsheetInfo): viewsheet.update()'s extra clearCache()/embedded-viewsheet work
            // is unrelated to binding repair and is skipped in favor of the lighter
            // reloadBaseWorksheet(), but ViewsheetSandbox#resetRuntime() is still called since it
            // clears table-metadata caching and script scope that reloadBaseWorksheet() does not
            // touch. Called unconditionally (not gated on hasBaseNow) since it is cheap and a
            // stale sandbox from an earlier, since-cleared base cannot be ruled out.
            rvs.getViewsheetSandbox().ifPresent(ViewsheetSandbox::resetRuntime);
         }
         catch(Exception e) {
            // reloadBaseWorksheet performs its own independent getSheet call and can fail even
            // after the probe above succeeded (a permission change, storage error, or corrupt
            // worksheet XML in the narrow window between the two fetches). Roll back setBaseEntry
            // so a failed attach ordinarily leaves the session as it was before this call --
            // without this, wentry would stay set while the worksheet (ws) never got populated,
            // reproducing this bug's own broken state, and the guard above would then refuse every
            // retry with a misleading "already has a base worksheet" message. For a failed repoint
            // of an already-based viewsheet, roll back to the ORIGINAL base, not null -- otherwise
            // a failed repoint would leave a previously-working viewsheet baseless.
            vs.setBaseEntry(hasBaseNow ? oldEntry : null);

            // setBaseEntry only restores wentry -- if reloadBaseWorksheet had already succeeded
            // before updateBoundAssemblies (or the sandbox reset) threw, ws/originalWs/wnames
            // still point at the NEW worksheet's content. Re-reload the old entry to restore those
            // too. This must never suppress or replace the original exception -- a failure here
            // only appends to the message thrown below.
            String restoreFailureSuffix = "";

            if(hasBaseNow && reloadSucceeded) {
               try {
                  vs.reloadBaseWorksheet(rep, xp);
               }
               catch(Exception restoreEx) {
                  LOG.warn("Failed to restore previous base worksheet (\"{}\") after a failed " +
                           "attach_base_worksheet repoint", oldEntry, restoreEx);
                  restoreFailureSuffix = "; additionally failed to restore the previous base " +
                     "worksheet (\"" + oldEntry + "\") -- this viewsheet's base worksheet " +
                     "reference may not match its cached content until repaired";
               }
            }

            throw new PairingException(
               "Failed to attach base worksheet: " + e.getMessage() + restoreFailureSuffix, e);
         }
      });

      // mutate()'s own finally block already calls broadcast.broadcastRefresh -- no need to
      // repeat it here. broadcastBindingTreeRefresh is specific to this endpoint (refreshing the
      // Data panel/asset tree) and is NOT covered by mutate()'s generic refresh -- see
      // SheetAgentBroadcastService#broadcastBindingTreeRefresh's own javadoc for why.
      RuntimeViewsheet rvs = rvsHolder[0];
      broadcast.broadcastBindingTreeRefresh(rvs, rvs.getID(), user);

      // Bug #76637: neither broadcast above ever writes VSPane's this.vs.baseEntry client-side --
      // only a SetViewsheetInfoCommand does -- so the Composer's bottom status-bar worksheet-path
      // chip stayed blank until a manual refresh. See broadcastViewsheetInfoRefresh's own javadoc.
      broadcast.broadcastViewsheetInfoRefresh(rvs, rvs.getID(), user);
   }

   /**
    * Request body for the set-data-source endpoint.
    *
    * @param clear      {@code true} clears the viewsheet's base entirely, matching the Options
    *                   dialog's "Clear" button. Refused when combined with any other field.
    * @param path       see {@link AttachBaseWorksheetRequest#path}
    * @param scope      see {@link AttachBaseWorksheetRequest#scope}
    * @param type       see {@link AttachBaseWorksheetRequest#type}
    * @param datasource see {@link AttachBaseWorksheetRequest#datasource}
    * @param table      see {@link AttachBaseWorksheetRequest#table}
    */
   public record SetDataSourceRequest(Boolean clear, String path, String scope, String type,
                                      String datasource, String table) {}

   /**
    * {@code set_viewsheet_data_source}. Rebinds or clears the viewsheet's own Data Source — the
    * Composer's Options dialog "Select"/"Clear" buttons
    * ({@code vsOptionsPane.selectDataSourceDialogModel.dataSource}) — the one field of that
    * dialog {@code set_viewsheet_properties} cannot reach, since it needs a resolved
    * {@link AssetEntry} rather than a scalar leaf value (Redmine #76739). See
    * {@link PropertyAliases}'s own comment on why this is a dedicated tool rather than an alias.
    *
    * <p>Unlike {@link #attachBaseWorksheet}, which only ever fills an EMPTY base and refuses
    * otherwise, this always replaces whatever base is currently set (or clears it), matching
    * what the Options dialog itself allows. Reuses {@link #resolveDataSourceEntry} for the exact
    * same asset resolution and read-permission check {@code attach_base_worksheet}/
    * {@code create_viewsheet} already share, then delegates the actual apply to
    * {@link SheetPropertyService#setDataSource} so the dependency-refresh/sandbox-reset side
    * effects run through the same, single, already-tested path as every other viewsheet
    * property write.
    *
    * @throws PairingException naming the specific problem: {@code clear} combined with another
    *                          field, no source fields at all, or an unresolvable/unreadable
    *                          data source.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/set-data-source")
   public Map<String, Object> setDataSource(
      @PathVariable String sessionToken,
      @RequestBody SetDataSourceRequest body,
      @RequestParam(required = false, defaultValue = "") String linkUri,
      Principal user) throws Exception
   {
      requireEnabled();

      // Resolved before any body validation, matching attachBaseWorksheet's own ordering — an
      // invalid/expired session is refused the same way regardless of what the body contains.
      // Kept for the post-write broadcasts below, not touched until the write itself succeeds.
      RuntimeViewsheet rvs = sessions.resolve(sessionToken, user);
      boolean clear = body != null && Boolean.TRUE.equals(body.clear());

      if(clear) {
         if(body.path() != null || body.scope() != null || body.type() != null ||
            body.datasource() != null || body.table() != null)
         {
            throw new PairingException(
               "set_viewsheet_data_source: 'clear' cannot be combined with 'path'/'scope'/" +
               "'type'/'datasource'/'table' -- pass clear:true alone to remove the base, or " +
               "the source fields alone to set one.");
         }

         List<String> warnings = setDataSourceOrRewrap(sessionToken, user, null, linkUri);
         broadcastDataSourceChanged(rvs, user);
         return ViewsheetSessionService.warningsBody(warnings);
      }

      if(body == null || (body.path() == null && body.datasource() == null &&
         body.table() == null && body.type() == null))
      {
         throw new PairingException(
            "set_viewsheet_data_source needs either clear:true, or a 'path' (worksheet/" +
            "logicalModel) / 'datasource'+'table' (physicalTable) naming the new data source.");
      }

      if(!(user instanceof XPrincipal xp)) {
         throw new PairingException("Cannot set data source: agent principal is not an " +
                                    "XPrincipal (" + user.getClass().getName() + ")");
      }

      AssetEntry entry;

      try {
         entry = resolveDataSourceEntry(body.type(), body.path(), body.scope(),
            body.datasource(), body.table(), xp, () -> rvs.getAssetRepository());
      }
      catch(PairingException e) {
         throw e;
      }
      catch(Exception e) {
         throw new PairingException("Failed to set data source: " + e.getMessage(), e);
      }

      List<String> warnings = setDataSourceOrRewrap(sessionToken, user, entry, linkUri);
      broadcastDataSourceChanged(rvs, user);
      return ViewsheetSessionService.warningsBody(warnings);
   }

   /**
    * {@link SheetPropertyService#setDataSource} delegates to
    * {@link inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService#setViewsheetInfo},
    * whose data-source branch calls {@code Viewsheet.update(...)} — declared to throw a plain
    * {@link Exception}, a type neither this controller's local
    * {@code @ExceptionHandler(PairingException.class)} nor
    * {@link inetsoft.web.wiz.WizControllerErrorHandler} recognizes. Left uncaught, that would
    * reach the client as the same opaque 500 confirmed live for
    * {@link #convertDataSourceToWorksheet} (Redmine #76739) rather than a named failure. Rewrapped
    * here for the same reason and the same way.
    */
   private List<String> setDataSourceOrRewrap(String sessionToken, Principal user,
                                              AssetEntry entry, String linkUri)
      throws Exception
   {
      try {
         return sheetPropertyService.setDataSource(sessionToken, user, entry, linkUri);
      }
      catch(PairingException e) {
         throw e;
      }
      catch(Exception e) {
         throw new PairingException("Failed to set data source: " + e.getMessage(), e);
      }
   }

   /**
    * Found live (Redmine #76739 follow-up, 2026-09-17): after a successful data-source change,
    * the Composer's Toolbox/Data panel tree did not refresh to show the new source. {@code
    * ViewsheetPropertyDialogService#setViewsheetInfo}'s data-source branch dispatches only a
    * {@code VSDependencyChangedCommand}, which the human dialog's own client-side handler reacts
    * to by re-requesting the tree itself — a request this agent-driven write has no client-side
    * counterpart to make. {@link #attachBaseWorksheet} hit the identical gap (bug #76637) and
    * fixed it with these same two pushes; {@link SheetPropertyService#setDataSource} goes through
    * {@link ViewsheetSessionService#mutate}, which already broadcasts the per-assembly canvas
    * refresh on its own, so only the two {@code attachBaseWorksheet} adds beyond that are needed
    * here.
    *
    * <p>Called after the write already succeeded, matching {@link #attachBaseWorksheet}'s own
    * ordering — a failure to refresh the browser must never be reported as a failure to change
    * the data source, which is why both pushes below already swallow their own errors.
    */
   private void broadcastDataSourceChanged(RuntimeViewsheet rvs, Principal user) {
      broadcast.broadcastBindingTreeRefresh(rvs, rvs.getID(), user);
      broadcast.broadcastViewsheetInfoRefresh(rvs, rvs.getID(), user);
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/undo")
   public Map<String, Object> undo(@PathVariable String sessionToken, Principal user,
                                   @RequestParam(required = false, defaultValue = "")
                                   String linkUri)
      throws Exception
   {
      requireEnabled();
      RuntimeViewsheet rvs = sessions.resolve(sessionToken, user);
      Viewsheet before = rvs.getViewsheet() == null ? null : rvs.getViewsheet().clone();
      Set<String> drawnBefore = broadcast.drawnAssemblyNames(rvs);
      ViewsheetSessionService.CheckpointRestore restored =
         sessions.restoreCheckpoint(rvs, user, linkUri, true);
      boolean undone = restored.moved();
      broadcastRestored(rvs, user, before, drawnBefore, restored);
      return undoState("undone", undone, rvs);
   }

   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/redo")
   public Map<String, Object> redo(@PathVariable String sessionToken, Principal user,
                                   @RequestParam(required = false, defaultValue = "")
                                   String linkUri)
      throws Exception
   {
      requireEnabled();
      RuntimeViewsheet rvs = sessions.resolve(sessionToken, user);
      Viewsheet before = rvs.getViewsheet() == null ? null : rvs.getViewsheet().clone();
      Set<String> drawnBefore = broadcast.drawnAssemblyNames(rvs);
      ViewsheetSessionService.CheckpointRestore restored =
         sessions.restoreCheckpoint(rvs, user, linkUri, false);
      boolean redone = restored.moved();
      broadcastRestored(rvs, user, before, drawnBefore, restored);
      return undoState("redone", redone, rvs);
   }

   /**
    * Tells the paired browser what an undo/redo changed: the assemblies it removed, the ones it
    * shows again (Bug #81569), then the refresh. The restored tables' cells reach the paired
    * canvas only as LoadTableDataCommand (#81305), so those follow the refresh.
    */
   private void broadcastRestored(RuntimeViewsheet rvs, Principal user, Viewsheet before,
                                  Set<String> drawnBefore,
                                  ViewsheetSessionService.CheckpointRestore restored)
   {
      List<CommandDispatcher.Command> tableData = new ArrayList<>(restored.tableData());

      if(restored.moved()) {
         broadcast.broadcastRemovedAssemblies(rvs, rvs.getID(), user, before);
         tableData.addAll(broadcast.broadcastVisibilityChanges(
            rvs, rvs.getID(), user, drawnBefore, restored.tableData()));
      }

      broadcast.broadcastRefresh(rvs, SheetType.VIEWSHEET, rvs.getID(), user, tableData);
   }

   private static Map<String, Object> undoState(String key, boolean applied, RuntimeViewsheet rvs) {
      Map<String, Object> state = new LinkedHashMap<>();
      state.put(key, applied);
      state.put("checkpoint", rvs.getCurrent());
      state.put("total", rvs.size());
      state.put("savePoint", rvs.getSavePoint());
      return state;
   }

   /**
    * Closes the caller's own pairing session.
    *
    * <p>Resolves the token against the caller first. Without that, this endpoint took a session
    * token and nothing else, so any authenticated caller holding or guessing another user's token
    * could terminate their pairing -- {@code Principal} was accepted and ignored while every other
    * endpoint binds the token through {@code resolve}. Skipping {@code requireEnabled()} is
    * deliberate and stays: disconnecting is always allowed.
    *
    * <p>Also flushes any layout preview-clone runtime {@link LayoutSessionService} is holding for
    * this token. This is the one real detach hook every wiz viewsheet session already closes
    * through (see the class doc), so a layout clone is disposed here rather than through a second,
    * parallel cleanup path.
    */
   @PostMapping("/api/wiz/v1/agent/viewsheet/{sessionToken}/detach")
   public void detach(@PathVariable String sessionToken, Principal user) {
      JoinSession session = sessionService.resolve(sessionToken, agentKey(user));

      if(session != null) {
         sessionService.close(sessionToken);
         layoutSessionService.disposeAll(sessionToken);

         try {
            broadcast.sendAgentInactive(session);
         }
         catch(Exception ex) {
            LOG.warn("Session closed, but notifying the tab bar failed (runtimeId={})",
                     session.runtimeId(), ex);
         }
      }
   }

   private static String agentKey(Principal agent) {
      if(agent instanceof XPrincipal p) {
         IdentityID id = IdentityID.getIdentityIDFromKey(p.getName());
         return id != null ? id.convertToKey() : p.getName();
      }

      return agent != null ? agent.getName() : null;
   }

   private void requireEnabled() {
      if(!feature.isEnabled()) {
         throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                                           "Sheet agent pairing is disabled");
      }
   }

   @ExceptionHandler(PairingException.class)
   public ResponseEntity<Map<String, String>> handlePairingException(PairingException e) {
      HttpStatus status = switch(e.getKind()) {
         case SESSION_EXPIRED -> HttpStatus.NOT_FOUND;
         case USER_MISMATCH, FEATURE_DISABLED, VIEWER_MODE -> HttpStatus.FORBIDDEN;
         case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
         case INTERNAL -> HttpStatus.INTERNAL_SERVER_ERROR;
         default -> HttpStatus.BAD_REQUEST;
      };

      Map<String, String> body = new LinkedHashMap<>();
      body.put("error", e.getMessage());
      body.put("errorCode", e.getKind().name());
      return ResponseEntity.status(status).body(body);
   }

   private final SheetAgentFeature feature;
   private final SheetJoinService joinService;
   private final SheetSessionService sessionService;
   private final ViewsheetSessionService sessions;
   private final ViewsheetReadService readService;
   private final ViewsheetEditService editService;
   private final ViewsheetFormatService formatService;
   private final ScriptImageService imageService;
   private final AssemblyPropertyService propertyService;
   private final SheetPropertyService sheetPropertyService;
   private final AssemblyHyperlinkService hyperlinkService;
   private final ChartElementService chartElementService;
   private final ChartRegionPropertyService chartRegionService;
   private final ChartTargetLineService chartTargetLineService;
   private final HierarchyDimensionService hierarchyDimensionService;
   private final AssemblyConditionService conditionService;
   private final AssemblyHighlightService highlightService;
   private final DateComparisonService comparisonService;
   private final AssemblyConvertService convertService;
   private final SelectionRuntimeService selectionService;
   private final CalendarDisplayService calendarService;
   private final InputValueService inputService;
   private final OutputValueService outputValueService;
   private final AssemblyMaxModeService maxModeService;
   private final SelectionLayoutService selectionLayoutService;
   private final FormTableRowService formTableRowService;
   private final FormTableImportService formTableImportService;
   private final EmbeddedTableCellService embeddedTableCellService;
   private final ColumnOptionService columnOptionService;
   private final ParameterCollectionService parameterCollectionService;
   private final ParameterValueService parameterValueService;
   private final ViewsheetService viewsheetService;
   private final SheetAgentBroadcastService broadcast;
   private final SheetOpenService openService;
   private final LayoutSessionService layoutSessionService;
   private final LayoutReadService layoutReadService;
   private final PrintDeviceLayoutPropertyService printDeviceLayoutPropertyService;
   private final LayoutMutationService layoutMutationService;
   private final LayoutUndoService layoutUndoService;
   private final VSBookmarkService vsBookmarkService;
   private final VSExportService exportService;
   private final SecurityEngine securityEngine;
   private final ViewsheetPropertyDialogService viewsheetPropertyDialogService;
   private final RepletRegistryService repletRegistryService;
   private final ViewsheetImageUploadService imageUploadService;
}
