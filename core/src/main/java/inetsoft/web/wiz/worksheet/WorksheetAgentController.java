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
package inetsoft.web.wiz.worksheet;

import inetsoft.report.TableLens;
import inetsoft.report.internal.XNodeMetaTable;
import inetsoft.report.composition.QueryTreeModel;
import inetsoft.report.composition.RuntimeSheet;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.RuntimeWorksheet;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.event.AssetEventUtil;
import inetsoft.report.composition.execution.AssetDataCache;
import inetsoft.report.composition.execution.AssetQuery;
import inetsoft.report.composition.execution.AssetQueryCacheNormalizer;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.execution.BoundQuery;
import inetsoft.report.composition.execution.DataKey;
import inetsoft.report.internal.Util;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.SecurityException;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.asset.sync.DependencyTool;
import inetsoft.uql.asset.sync.DependencyTransformer;
import inetsoft.uql.asset.sync.RenameDependencyInfo;
import inetsoft.uql.asset.sync.RenameTransformHandler;
import inetsoft.uql.erm.*;
import inetsoft.web.portal.controller.database.DataSourceService;
import inetsoft.uql.asset.internal.*;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.jdbc.util.JDBCUtil;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.tabular.PropertyMeta;
import inetsoft.uql.tabular.SelectableTabularQuery;
import inetsoft.uql.tabular.TabularDataSource;
import inetsoft.uql.tabular.TabularQuery;
import inetsoft.uql.tabular.TabularQuerySchema;
import inetsoft.uql.tabular.TabularSchemaExtractor;
import inetsoft.uql.tabular.TabularUtil;
import inetsoft.uql.text.TextOutput;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.xmla.Cube;
import inetsoft.uql.xmla.XMLADataSource;
import inetsoft.uql.util.DefaultMetaDataProvider;
import inetsoft.uql.util.EmptyTableToEmbeddedException;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.table.XSwappableTable;
import inetsoft.uql.util.filereader.CSVLoader;
import inetsoft.uql.util.filereader.DateParseInfo;
import inetsoft.uql.util.filereader.ExcelFileInfo;
import inetsoft.uql.util.filereader.ExcelFileReader;
import inetsoft.uql.util.filereader.ExcelFileSupport;
import inetsoft.uql.util.filereader.TextUtil;
import inetsoft.mv.MVManager;
import inetsoft.util.Catalog;
import inetsoft.util.CoreTool;
import inetsoft.util.FileSystemService;
import inetsoft.util.MessageException;
import inetsoft.util.TimedQueue;
import inetsoft.util.Tool;
import inetsoft.util.UserMessage;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.composer.ws.ConvertEmbeddedService;
import inetsoft.web.composer.ws.LayoutGraphService;
import inetsoft.web.composer.ws.WorksheetControllerService;
import inetsoft.web.composer.ws.assembly.VariableAssemblyModelInfo;
import inetsoft.web.composer.ws.assembly.WorksheetEventUtil;
import inetsoft.web.composer.ws.command.WSCollectVariablesCommand;
import inetsoft.web.composer.ws.dialog.AssemblyConditionDialogServiceProxy;
import inetsoft.web.composer.ws.dialog.ImportCSVDialogService;
import inetsoft.web.composer.ws.dialog.ShowPlanServiceProxy;
import inetsoft.web.composer.ws.event.WSLayoutGraphEvent;
import inetsoft.web.composer.ws.service.SaveWorksheetService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.wiz.WizPermissionDeniedException;
import inetsoft.web.wiz.WizUtil;
import inetsoft.web.wiz.controller.WizCubeController;
import inetsoft.web.wiz.viewsheet.WizStrictValueParser;
import inetsoft.web.wiz.pairing.*;
import inetsoft.web.wiz.service.ExportCellCapScanner;
import inetsoft.web.wiz.service.RawDataService;
import inetsoft.web.wiz.service.TabularProbeCause;
import inetsoft.web.wiz.service.RenderNotReadyException;
import inetsoft.web.wiz.service.RuntimeHeartbeatKeepAlive;
import inetsoft.web.wiz.service.TabularEndpointBindingSupport;
import inetsoft.web.wiz.service.TabularQueryContractSupport;
import inetsoft.web.wiz.script.PaneScopeService;
import inetsoft.web.wiz.viewsheet.SheetOpenService;
import inetsoft.web.wiz.viewsheet.RuntimeDataReset;
import inetsoft.web.wiz.viewsheet.StaleViewsheetReloader;
import inetsoft.web.wiz.worksheet.model.WorksheetModel;
import inetsoft.web.wiz.worksheet.model.WorksheetPropertiesModel;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.awt.*;
import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.nio.file.Files;
import java.security.Principal;
import java.sql.Timestamp;
import java.util.*;
import java.util.List;

/**
 * REST controller that exposes worksheet editing capabilities to the wiz sheet agent.
 *
 * <p>All endpoints except {@link #detach} are protected by the {@link SheetAgentFeature}
 * flag; a disabled flag returns {@code 403 Forbidden}.</p>
 *
 * <p>URL prefix: {@code /api/wiz/v1/agent/worksheet}</p>
 */
@RestController
public class WorksheetAgentController {

   @Autowired
   public WorksheetAgentController(SheetAgentFeature feature,
                                   SheetJoinService joinService,
                                   SheetSessionService sessionService,
                                   WorksheetReadService readService,
                                   WorksheetEditService editService,
                                   WorksheetService worksheetService,
                                   WorksheetPreviewService previewService,
                                   SheetAgentBroadcastService broadcast,
                                   XRepository xrepository,
                                   AssetRepository assetRepository,
                                   inetsoft.web.wiz.service.MetadataApiService metadataApiService,
                                   QueryManagerService queryManagerService,
                                   LayoutGraphService layoutGraphService,
                                   DataSourceService dataSourceService,
                                   SecurityEngine securityEngine,
                                   RenameTransformHandler renameTransformHandler,
                                   SheetOpenService openService,
                                   AssetDataCache assetDataCache,
                                   AssemblyConditionDialogServiceProxy dialogServiceProxy,
                                   ShowPlanServiceProxy showPlanServiceProxy,
                                   RawDataService rawDataService)
   {
      this.feature = feature;
      this.joinService = joinService;
      this.sessionService = sessionService;
      this.readService = readService;
      this.editService = editService;
      this.worksheetService = worksheetService;
      this.previewService = previewService;
      this.broadcast = broadcast;
      this.xrepository = xrepository;
      this.assetRepository = assetRepository;
      this.metadataApiService = metadataApiService;
      this.queryManagerService = queryManagerService;
      this.layoutGraphService = layoutGraphService;
      this.dataSourceService = dataSourceService;
      this.securityEngine = securityEngine;
      this.renameTransformHandler = renameTransformHandler;
      this.openService = openService;
      this.assetDataCache = assetDataCache;
      this.dialogServiceProxy = dialogServiceProxy;
      this.showPlanServiceProxy = showPlanServiceProxy;
      this.rawDataService = rawDataService;
   }

   // ---------------------------------------------------------------------------
   // Endpoints
   // ---------------------------------------------------------------------------

   /**
    * Join a worksheet session using a single-use pairing code.
    *
    * @param code the pairing code minted by the browser-side mint endpoint
    * @param user the authenticated agent principal
    * @return session token and identifying metadata
    * @throws PairingException if the code is invalid/expired, the user doesn't match,
    *                          or the feature flag is off (feature gate throws this first
    *                          via {@link SheetJoinService#join})
    */
   public record JoinRequest(String code) {}

   @PostMapping("/api/wiz/v1/agent/worksheet/join")
   public JoinResponse join(@RequestBody JoinRequest body, Principal user) throws PairingException {
      String code = body.code();
      requireEnabled();
      SheetJoinService.JoinOutcome outcome = joinService.join(code, user);
      JoinSession session = outcome.session();
      return new JoinResponse(session.sessionToken(), session.runtimeId(), session.ownerIdentity(),
                              session.sheetType().name().toLowerCase(), session.editorContext(),
                              outcome.sheetLabel(), outcome.concurrentSessionCount());
   }

   /**
    * Request body for the create-worksheet endpoint.
    *
    * @param fromSessionToken the already-paired session (worksheet or viewsheet) whose browser
    *                         connection the new session reuses
    */
   public record CreateWorksheetRequest(String fromSessionToken) {}

   /**
    * {@code create_worksheet}. Mints a brand-new, blank worksheet runtime and pairs the caller to
    * it directly -- no new pairing code needed, and the browser visually follows along in the
    * currently-open Composer window -- by reusing the ALREADY-PAIRED session named by
    * {@code fromSessionToken} (worksheet or viewsheet, either is accepted). {@link SheetOpenService}
    * performs every guard and the browser broadcast; this endpoint only translates its
    * {@link JoinSession} into the same join shape {@link #join} returns.
    *
    * <p>The worksheet this mints is always blank -- no table, no source. Design it with the
    * existing add_table/add_join/add_calc_field family of tools, then save_worksheet to persist
    * it. If the acting session is a viewsheet with no source of its own, attach_base_worksheet is
    * the tool that connects the saved worksheet back to it.
    *
    * @throws PairingException naming the specific problem: no acting session, no live browser
    *                          connection on it, or a permission failure.
    */
   @PostMapping("/api/wiz/v1/agent/worksheet/create")
   public JoinResponse createWorksheet(@RequestBody CreateWorksheetRequest body, Principal user)
      throws Exception
   {
      requireEnabled();

      JoinSession session;

      try {
         session = openService.createWorksheet(body == null ? null : body.fromSessionToken(), user);
      }
      catch(IllegalArgumentException e) {
         throw new PairingException(e.getMessage(), e);
      }

      return new JoinResponse(session.sessionToken(), session.runtimeId(), session.ownerIdentity(),
                              session.sheetType().name().toLowerCase(), session.editorContext(),
                              null, null);
   }

   /**
    * Answers whether an asset already exists at {@code path} -- session-independent (no
    * {@code sessionToken}, no open runtime): a plain {@link AssetRepository} lookup.
    *
    * <p>Exists so a caller can check for a name collision BEFORE deciding to create a new
    * asset under a name it chose itself, e.g. {@code add_table}'s blank-embedded-table form,
    * which has no {@code datasource}/{@code endpoint}/{@code suffix}/{@code queryParams} to
    * distinguish "genuinely new table" from "meant to reference something that already
    * exists" -- reuses {@link WorksheetService#isDuplicatedEntry}, the same
    * already-proven-cheap existence-check primitive {@link #save} and
    * {@link inetsoft.web.wiz.viewsheet.ViewsheetAssemblyAgentController} already call, rather
    * than {@link #addWorksheetMirror}'s full {@code assetRepository.getSheet(...)} (which
    * loads the whole sheet just to answer a yes/no).</p>
    *
    * <p>The response also reports {@code worksheet}/{@code folder} separately (bug #76956):
    * {@link inetsoft.uql.asset.internal.AssetUtil#isDuplicatedEntry} collapses a WORKSHEET and a
    * FOLDER match into the same {@code exists} boolean, which left {@code add_table} unable to
    * tell "a saved worksheet already has this name" (where {@code add_mirror} is the right
    * remedy) apart from "only a worksheet-tree FOLDER has this name" (which cannot collide with
    * a brand-new embedded table at all). The two new fields are computed with the same per-type
    * {@code containsEntry} checks {@code isDuplicatedEntry} already runs internally, so they cost
    * nothing {@code isDuplicatedEntry} wasn't already paying.</p>
    *
    * @param path  the candidate name/path to check, e.g. {@code "agent_ws_1"} or
    *              {@code "My Folder/agent_ws_1"}.
    * @param type  the asset type to check against, e.g. {@code "WORKSHEET"} (default) or
    *              {@code "VIEWSHEET"} -- matches {@link AssetEntry.Type}'s enum names,
    *              case-insensitively.
    * @param scope optional scope -- {@code "global"} (default) for the shared repository,
    *              {@code "user"} for the caller's own private folder.
    * @param user  the authenticated agent principal
    * @throws PairingException if {@code path} is blank or {@code type} does not name a known
    *                          {@link AssetEntry.Type}
    */
   @GetMapping("/api/wiz/v1/agent/worksheet/asset-exists")
   public AssetExistsResponse assetExists(@RequestParam String path,
                                          @RequestParam(required = false) String type,
                                          @RequestParam(required = false) String scope,
                                          Principal user) throws PairingException
   {
      requireEnabled();

      if(path == null || path.isBlank()) {
         throw new PairingException("path is required for asset-exists.");
      }

      String trimmedPath = path.trim();
      WizUtil.requireNoCaret(trimmedPath, "path");

      AssetEntry.Type assetType = AssetEntry.Type.WORKSHEET;

      if(type != null && !type.isBlank()) {
         try {
            assetType = AssetEntry.Type.valueOf(type.trim().toUpperCase());
         }
         catch(IllegalArgumentException e) {
            throw new PairingException("Unknown asset type: '" + type + "'");
         }
      }

      IdentityID uname = IdentityID.getIdentityIDFromKey(user.getName());
      int assetScope = WizUtil.resolveAssetScope(scope);
      IdentityID owner = assetScope == AssetRepository.USER_SCOPE ? uname : null;
      AssetEntry entry = new AssetEntry(assetScope, assetType, trimmedPath, owner, uname.orgID);

      try {
         AssetRepository repository = worksheetService.getAssetRepository();
         boolean exists = worksheetService.isDuplicatedEntry(repository, entry);
         boolean worksheetMatch = false;
         boolean folderMatch = false;

         // Only WORKSHEET/FOLDER collide with each other in isDuplicatedEntry's own switch --
         // any other requested type (e.g. VIEWSHEET) never has a worksheet/folder counterpart,
         // so leave both false rather than running a containsEntry check that can't apply.
         if(assetType == AssetEntry.Type.WORKSHEET || assetType == AssetEntry.Type.FOLDER) {
            AssetEntry worksheetEntry = new AssetEntry(
               entry.getScope(), AssetEntry.Type.WORKSHEET, entry.getPath(), entry.getUser());
            worksheetEntry.copyProperties(entry);
            worksheetMatch = repository.containsEntry(worksheetEntry);

            AssetEntry folderEntry = new AssetEntry(
               entry.getScope(), AssetEntry.Type.FOLDER, entry.getPath(), entry.getUser());
            folderEntry.copyProperties(entry);
            folderMatch = repository.containsEntry(folderEntry);
         }

         return new AssetExistsResponse(exists, worksheetMatch, folderMatch);
      }
      catch(Exception e) {
         throw new PairingException("Failed to check for an existing asset: " + e.getMessage(), e);
      }
   }

   /**
    * Read the current structural model of the worksheet identified by {@code sessionToken}.
    *
    * @param sessionToken the token obtained at join time
    * @param user         the authenticated agent principal
    * @return a snapshot of tables, columns, filters, aggregates, joins, and sort specs
    * @throws PairingException if the session is invalid/expired or the runtime is not found
    */
   @GetMapping("/api/wiz/v1/agent/worksheet/{sessionToken}/model")
   public WorksheetModel read(@PathVariable String sessionToken, Principal user)
      throws PairingException
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);
      RuntimeWorksheet rws = editService.resolve(sessionToken, user);
      return readService.read(rws);
   }

   /**
    * Apply a single structural mutation to the worksheet.
    *
    * @param sessionToken the token obtained at join time
    * @param req          the edit operation and its parameters
    * @param user         the authenticated agent principal
    * @return {@code 200} with an {@link EditResponse} carrying the resolved assembly name for
    *         ops whose result assembly may be named other than what the caller requested (e.g.
    *         {@code add_table}, {@code convert_to_embedded}; see {@link EditResponse});
    *         {@code 204 No Content} for every other op, matching this endpoint's response before
    *         {@link EditResponse} existed
    * @throws PairingException if the session is invalid/expired, the runtime is not found,
    *                          or the requested operation is unknown
    */
   @PostMapping("/api/wiz/v1/agent/worksheet/{sessionToken}/edit")
   public ResponseEntity<EditResponse> edit(@PathVariable String sessionToken,
                    @RequestBody EditRequest req,
                    Principal user)
      throws Exception
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);
      String[] resolvedNameHolder = new String[2];
      boolean[] madeVisibleHolder = new boolean[1];
      boolean[] sortNoOpHolder = new boolean[1];
      String[] refreshNoteHolder = new String[1];
      PasteAssembliesOutcome[] pasteHolder = new PasteAssembliesOutcome[1];
      editOp(sessionToken, req, user, resolvedNameHolder, madeVisibleHolder, sortNoOpHolder,
             refreshNoteHolder, pasteHolder);

      if(resolvedNameHolder[0] == null && !madeVisibleHolder[0] && !sortNoOpHolder[0] &&
         refreshNoteHolder[0] == null && pasteHolder[0] == null)
      {
         return ResponseEntity.noContent().build();
      }

      return ResponseEntity.ok(new EditResponse(
         resolvedNameHolder[0], resolvedNameHolder[1],
         madeVisibleHolder[0] ? Boolean.TRUE : null,
         sortNoOpHolder[0]
            ? "Column '" + req.field() + "' has no sort on table '" + req.table()
               + "'; nothing was removed."
            : refreshNoteHolder[0],
         pasteHolder[0]));
   }

   /**
    * The op dispatcher itself, WITHOUT the whole-sheet session gate {@link #edit} applies.
    *
    * <p>Exists for exactly one in-process caller: {@link WorksheetScriptService}, the front door
    * for {@code worksheetExpression}/{@code worksheetCondition}. That path is legitimately
    * pane-scoped and has ALREADY run {@code PaneScopeService.check} against the specific
    * {@link inetsoft.web.wiz.script.ScriptTarget} it is writing, which is the narrow check the
    * grant actually authorizes; routing it through {@link #edit} would refuse it on the broad
    * check instead, and reimplementing the write to avoid that would be a second writer -- the
    * one thing that service exists not to be.
    *
    * <p>Not a hole: it is not mapped to any URL, so nothing outside this JVM can reach it, and
    * its one caller is scoped tighter than {@link #edit} is, not looser.
    */
   public void editOp(String sessionToken, EditRequest req, Principal user)
      throws Exception
   {
      editOp(sessionToken, req, user, null, null, null, null, null);
   }

   /** Aggregate-dialog parity for the warn-only trap check (Bug #80958). */
   private static final String AGGREGATE_TRAP_OP = "set_group_aggregate";

   /** Condition-dialog parity for the warn-only trap check (Bug #80958). */
   private static final Set<String> CONDITION_TRAP_OPS =
      Set.of("add_filter", "edit_condition", "edit_condition_expression",
              "set_conditions");

   /**
    * Same as {@link #editOp(String, EditRequest, Principal)}, plus an optional out-param that
    * {@code add_table}'s branches fill with the resolved assembly name (see {@link EditResponse}).
    * Slot 0 is the name; slot 1 is the assembly kind, filled only by {@code add_mirror}.
    * {@code null} for every other op, and accepted as {@code null} here too (the 3-arg overload
    * above passes {@code null} for its one in-process caller, which has no use for the name).
    */
   private void editOp(String sessionToken, EditRequest req, Principal user,
                       String[] resolvedNameHolder, boolean[] madeVisibleHolder,
                       boolean[] sortNoOpHolder, String[] refreshNoteHolder,
                       PasteAssembliesOutcome[] pasteHolder)
      throws Exception
   {
      requireEnabled();

      // paste_assemblies reports the names the pasted assemblies got and what it skipped (see
      // PasteAssembliesOutcome); the caller cannot work out either from the request.
      if("paste_assemblies".equals(req.op())) {
         PasteAssembliesOutcome outcome = editService.pasteAssemblies(
            sessionToken, req.sourceSession(), req.cut() != null && req.cut(), req.tables(),
            req.x(), req.y(), user);

         if(pasteHolder != null) {
            pasteHolder[0] = outcome;
         }

         return;
      }

      // set_sort NONE on a column with no sort changes nothing; the caller is told so (see
      // EditResponse#note) rather than getting a 204 that reads as a removal.
      if("set_sort".equals(req.op()) && sortNoOpHolder != null) {
         editService.apply(sessionToken, user,
                           editor -> sortNoOpHolder[0] =
                              !editor.setSort(req.table(), req.field(), req.direction()));
         return;
      }

      // set_primary_assembly reports whether it made a hidden table visible to viewsheets, so the
      // caller can disclose the side effect (see EditResponse#madeVisible).
      if("set_primary_assembly".equals(req.op()) && madeVisibleHolder != null) {
         editService.apply(sessionToken, user,
                           editor -> madeVisibleHolder[0] = editor.setPrimaryAssembly(req.table()));
         return;
      }

      // add_cube_table builds a worksheet table from an XMLA cube; see addCubeTable.
      if("add_cube_table".equals(req.op())) {
         addCubeTable(sessionToken, req, user, resolvedNameHolder);
         return;
      }

      // add_table's extraProperties requires endpoint/suffix identity and excludes queryParams
      // (which is already its own complete, self-sufficient form) -- checked first, before either
      // of those blocks, for the same reason queryParams's own contradiction checks below are
      // checked first: a request carrying extraProperties in a combination this field doesn't
      // support must get ITS OWN contradiction error, not be silently routed into a form that
      // never reads it.
      if("add_table".equals(req.op()) && req.extraProperties() != null && !req.extraProperties().isEmpty()) {
         boolean hasQueryParams = req.queryParams() != null && !req.queryParams().isEmpty();
         boolean hasEndpoint = req.endpoint() != null && !req.endpoint().isBlank();
         boolean hasSuffix = req.suffix() != null && !req.suffix().isBlank();

         if(hasQueryParams) {
            throw new PairingException("add_table cannot carry extraProperties together with " +
               "queryParams -- queryParams is already its own complete, self-sufficient form.");
         }

         if(!hasEndpoint && !hasSuffix) {
            throw new PairingException("add_table's extraProperties requires endpoint or " +
               "suffix -- use queryParams instead for a datasource addressed without an " +
               "endpoint/suffix identity.");
         }
      }

      // add_table with queryParams binds a TabularTableAssembly via the SAME generic,
      // connector-agnostic path WorksheetTableService.buildTabularTable uses for wiz-services'
      // /ws/table -- see addQueryParamsTable's own doc comment for why this is a fourth,
      // independent add_table form rather than a variant of the endpoint/suffix block below.
      // Checked FIRST, before the endpoint/suffix block, so a request carrying queryParams
      // together with either of those gets ITS OWN contradiction error rather than being
      // silently treated as the endpoint/suffix form.
      if("add_table".equals(req.op()) && req.queryParams() != null && !req.queryParams().isEmpty()) {
         if((req.endpoint() != null && !req.endpoint().isBlank()) ||
            (req.suffix() != null && !req.suffix().isBlank()))
         {
            throw new PairingException("add_table cannot carry queryParams together with " +
               "endpoint or suffix -- choose exactly one add_table form.");
         }

         if(req.parameters() != null && !req.parameters().isEmpty()) {
            throw new PairingException("add_table cannot carry queryParams together with " +
               "parameters -- parameters only applies to the endpoint form.");
         }

         if(req.lookup() != null && !req.lookup().isEmpty()) {
            throw new PairingException("add_table cannot carry queryParams together with " +
               "lookup -- lookup only applies to the endpoint form.");
         }

         if(req.customLookups() != null && !req.customLookups().isEmpty()) {
            throw new PairingException("add_table cannot carry queryParams together with " +
               "customLookups -- customLookups only applies to the suffix form.");
         }

         if(req.datasource() == null || req.datasource().isBlank()) {
            throw new PairingException("datasource is required when queryParams is specified.");
         }

         if(req.logicalModel() != null && !req.logicalModel().isBlank()) {
            throw new PairingException(
               "add_table cannot carry both queryParams and logicalModel -- choose one.");
         }

         if(req.schema() != null || req.catalog() != null) {
            throw new PairingException("add_table cannot carry schema/catalog together with " +
               "queryParams -- those name a physical table; queryParams targets a connector " +
               "property map instead.");
         }

         addQueryParamsTable(sessionToken, req, user, resolvedNameHolder, refreshNoteHolder);
         return;
      }

      // add_table with endpoint (named connector) or suffix (generic/custom REST-JSON) binds a
      // TabularTableAssembly instead of a physical table or logical-model entity. Checked before
      // every other add_table branch below so its own contradiction errors fire first -- in
      // particular before the plain "add_table with a datasource" branch, which would otherwise
      // route a request carrying both datasource and endpoint/suffix into addBoundTable.
      if("add_table".equals(req.op()) &&
         ((req.endpoint() != null && !req.endpoint().isBlank()) ||
          (req.suffix() != null && !req.suffix().isBlank())))
      {
         boolean hasEndpoint = req.endpoint() != null && !req.endpoint().isBlank();
         boolean hasSuffix = req.suffix() != null && !req.suffix().isBlank();

         if(hasEndpoint && hasSuffix) {
            throw new PairingException("add_table cannot carry both endpoint and suffix -- " +
               "choose the named-connector form (endpoint) or the custom form (suffix), not both.");
         }

         if(req.datasource() == null || req.datasource().isBlank()) {
            throw new PairingException(
               "datasource is required when " + (hasEndpoint ? "endpoint" : "suffix") +
               " is specified.");
         }

         if(req.logicalModel() != null && !req.logicalModel().isBlank()) {
            throw new PairingException("add_table cannot carry both " +
               (hasEndpoint ? "endpoint" : "suffix") + " and logicalModel -- choose one.");
         }

         if(req.schema() != null || req.catalog() != null) {
            throw new PairingException("add_table cannot carry schema/catalog together with " +
               (hasEndpoint ? "endpoint" : "suffix") + " -- those name a physical table; " +
               (hasEndpoint ? "an endpoint" : "a custom REST-JSON suffix") +
               " has no schema/catalog.");
         }

         addTabularTable(sessionToken, req, user, resolvedNameHolder, refreshNoteHolder);
         return;
      }

      // add_table with logicalModel requires datasource.
      if("add_table".equals(req.op()) && req.logicalModel() != null
         && !req.logicalModel().isBlank()
         && (req.datasource() == null || req.datasource().isBlank()))
      {
         throw new PairingException(
            "datasource is required when logicalModel is specified.");
      }

      // add_table with a datasource needs RuntimeWorksheet for initColumnSelection.
      if("add_table".equals(req.op()) && req.datasource() != null
         && !req.datasource().isBlank())
      {
         if(req.logicalModel() != null && !req.logicalModel().isBlank()) {
            if(req.schema() != null || req.catalog() != null) {
               throw new PairingException("add_table cannot carry schema/catalog together with " +
                  "logicalModel -- those name a physical table; a logical model entity has no " +
                  "schema/catalog.");
            }

            addLogicalModelTable(sessionToken, req, user, resolvedNameHolder, refreshNoteHolder);
         }
         else {
            addBoundTable(sessionToken, req, user, resolvedNameHolder);
         }
         return;
      }

      // add_named_group with a datasource scopes "Only For" directly to a datasource/logical-model
      // or physical-table path -- matching what a human produces via the Composer's own "Add
      // Grouping" dialog -- rather than attaching to a column on an existing worksheet table.
      // Needs the same permission checks + XLogicalModel/JDBC metadata lookups as add_table, so it
      // is dispatched here rather than through the plain Editor.
      if("add_named_group".equals(req.op()) && req.datasource() != null
         && !req.datasource().isBlank())
      {
         if(req.table() != null || req.column() != null || req.type() != null) {
            throw new PairingException(
               "add_named_group: datasource is mutually exclusive with table/column and type.");
         }

         if(req.sourceTable() == null || req.sourceTable().isBlank()) {
            throw new PairingException(
               "sourceTable is required when datasource is specified for add_named_group.");
         }

         if(req.attribute() == null || req.attribute().isBlank()) {
            throw new PairingException(
               "attribute is required when datasource is specified for add_named_group.");
         }

         addDatasourceScopedNamedGroup(sessionToken, req, user);
         return;
      }

      // edit_named_group with a datasource retargets the grouping's "Only For" scope directly to
      // a datasource/logical-model or physical-table path in place -- mirroring add_named_group's
      // own datasource mode above, and needing the same permission checks + XLogicalModel/JDBC
      // metadata lookups, so it is dispatched here too, not through the plain Editor.
      if("edit_named_group".equals(req.op()) && req.datasource() != null
         && !req.datasource().isBlank())
      {
         if(req.type() != null) {
            throw new PairingException(
               "edit_named_group: 'datasource' and 'type' are mutually exclusive retarget " +
                  "modes -- provide at most one.");
         }

         if(req.sourceTable() == null || req.sourceTable().isBlank()) {
            throw new PairingException(
               "sourceTable is required when datasource is specified for edit_named_group.");
         }

         if(req.attribute() == null || req.attribute().isBlank()) {
            throw new PairingException(
               "attribute is required when datasource is specified for edit_named_group.");
         }

         editDatasourceScopedNamedGroup(sessionToken, req, user);
         return;
      }

      // add_named_group's datasource-scoped fields require 'datasource' -- without this guard,
      // a caller that supplies sourceTable/attribute/logicalModel/schema/catalog but omits (or
      // blanks) datasource would silently fall through to the plain Editor.addNamedGroup(table,
      // column, type, ...) below with table/column/type all null, creating a standalone
      // string-typed grouping and discarding what the caller actually asked for, with no error.
      if("add_named_group".equals(req.op()) &&
         (req.sourceTable() != null || req.attribute() != null || req.logicalModel() != null ||
            req.schema() != null || req.catalog() != null))
      {
         throw new PairingException(
            "add_named_group: sourceTable/attribute/logicalModel/schema/catalog require " +
               "'datasource' to be set.");
      }

      // Same guard as add_named_group's, for edit_named_group's retarget fields.
      if("edit_named_group".equals(req.op()) &&
         (req.sourceTable() != null || req.attribute() != null || req.logicalModel() != null ||
            req.schema() != null || req.catalog() != null))
      {
         throw new PairingException(
            "edit_named_group: sourceTable/attribute/logicalModel/schema/catalog require " +
               "'datasource' to be set.");
      }

      // set_variable_values needs AssetQuerySandbox, not just Editor.
      if("set_variable_values".equals(req.op())) {
         setVariableValues(sessionToken, req, user);
         return;
      }

      // convert_to_embedded needs AssetQuerySandbox for data population.
      if("convert_to_embedded".equals(req.op())) {
         convertToEmbedded(sessionToken, req, user, resolvedNameHolder);
         return;
      }

      // edit_sql_query needs RuntimeWorksheet for SQL parsing and column re-init.
      if("edit_sql_query".equals(req.op())) {
         editSqlQuery(sessionToken, req.table(), req.expression(), user,
                     Boolean.TRUE.equals(req.confirmed()));
         return;
      }

      // edit_table rewrites an existing TabularTableAssembly's own query in place -- needs
      // RuntimeWorksheet for the same live-call + column-reload dance add_table's tabular forms
      // use, so it is dispatched here rather than through the plain Editor.
      if("edit_table".equals(req.op())) {
         editTabularTable(sessionToken, req, user);
         return;
      }

      // update_mirror needs AssetRepository + Principal for the refresh.
      if("update_mirror".equals(req.op())) {
         updateMirror(sessionToken, req, user);
         return;
      }

      // add_mirror's cross-worksheet form (path/scope) needs AssetRepository + RuntimeWorksheet
      // to resolve the source asset and build an outer mirror -- Editor has neither. The
      // same-worksheet form (source only, no path) still goes through the ordinary dispatch
      // switch below, unchanged.
      if("add_mirror".equals(req.op()) && req.path() != null && !req.path().isBlank()) {
         addWorksheetMirror(sessionToken, req, user, resolvedNameHolder);
         return;
      }

      // auto_layout uses mxGraph — needs LayoutGraphService.
      if("auto_layout".equals(req.op())) {
         autoLayout(sessionToken, req, user);
         return;
      }

      // refresh_data clears the query cache and forces re-execution.
      if("refresh_data".equals(req.op())) {
         refreshData(sessionToken, req, user, refreshNoteHolder);
         return;
      }

      // insert_column manipulates XEmbeddedTable directly.
      if("insert_column".equals(req.op())) {
         insertColumn(sessionToken, req, user);
         return;
      }

      // reorder_concat_subtables calls CompositeTableAssembly.reorderTableAssemblies.
      if("reorder_concat_subtables".equals(req.op())) {
         reorderConcatSubtables(sessionToken, req, user);
         return;
      }

      // add_variable needs RuntimeWorksheet to add the assembly.
      if("add_variable".equals(req.op())) {
         addVariableFromEdit(sessionToken, req, user, refreshNoteHolder);
         return;
      }

      // Runtime variable values live in the sandbox's VariableTable, not on the variable
      // assembly, so delete/rename/type-change must also sync that table (Bug #78822).
      if("delete_variable".equals(req.op()) || "rename_variable".equals(req.op()) ||
         "edit_variable".equals(req.op()))
      {
         editVariableAndSyncValues(sessionToken, req, user, refreshNoteHolder);
         return;
      }

      // Bug #79526: a saved viewsheet/worksheet that uses the column must be confirmed first.
      if("remove_column".equals(req.op()) && !Boolean.TRUE.equals(req.confirmed())) {
         RemoveColumnDependentsGuard.requireNoSavedDependents(
            editService.resolve(sessionToken, user), req.table(), req.column());
      }

      // Bug #80035: the same silent data exposure as #79526, reachable through two more ops --
      // hiding a column a saved dependent filters/binds on, and deleting a table one is bound to.
      if("set_column_visibility".equals(req.op()) && !Boolean.TRUE.equals(req.confirmed()) &&
         !(req.visible() != null && req.visible()))
      {
         RemoveColumnDependentsGuard.requireNoSavedDependentsForHide(
            editService.resolve(sessionToken, user), req.table(), req.column());
      }

      if("delete_table".equals(req.op()) && !Boolean.TRUE.equals(req.confirmed())) {
         RemoveColumnDependentsGuard.requireNoSavedDependentsForTable(
            editService.resolve(sessionToken, user), req.table());
      }

      RuntimeWorksheet before = editService.resolve(sessionToken, user);
      java.util.Set<String> declaredBefore =
         declaredVariableNames(before == null ? null : before.getWorksheet());
      WorksheetEditService.Editor[] editorHolder = new WorksheetEditService.Editor[1];
      editService.apply(sessionToken, user, editor -> {
         editorHolder[0] = editor;
         // Bug #80958: warn-only data-model trap check. It must run here, inside the mutation,
         // before apply() refreshes the assemblies; the write itself is never blocked.
         String trapOp = req.op();
         boolean trapCheck = refreshNoteHolder != null && trapOp != null &&
            (AGGREGATE_TRAP_OP.equals(trapOp) || CONDITION_TRAP_OPS.contains(trapOp));
         TableAssembly trapBefore = trapCheck ? editor.trapSnapshot(req.table()) : null;
         dispatch(editor, req, resolvedNameHolder);

         if(trapBefore != null) {
            refreshNoteHolder[0] = WorksheetTrapCheck.newTrap(
               trapBefore, editor.trapTable(req.table()), AGGREGATE_TRAP_OP.equals(trapOp), user)
               .orElse(null);
         }
      });
      // Bug #81450: after apply() returned, so the trap text above stays first.
      String staleNote = editorHolder[0] == null ? null : editorHolder[0].unrevalidatedNote();

      if(refreshNoteHolder != null) {
         refreshNoteHolder[0] = appendNote(refreshNoteHolder[0], staleNote);
      }

      purgeValuesOfRemovedVariables(sessionToken, user, declaredBefore);
   }

   /** Bug #81450: the existing note (e.g. the data-model trap text) stays first. */
   static String appendNote(String existing, String added) {
      if(added == null) {
         return existing;
      }

      return existing == null ? added : existing + "\n\n" + added;
   }

   /**
    * Names (lower-cased) of the variables declared in the worksheet. A runtime value is keyed by
    * the variable's own name, which differs from the assembly name for a mirrored variable
    * (mirror M_RATE / hidden copy OUTER1_0 both declare variable RATE), so the variable name
    * identifies a declaration, whichever kind of variable assembly carries it.
    */
   private static java.util.Set<String> declaredVariableNames(Worksheet ws) {
      java.util.Set<String> names = new java.util.HashSet<>();

      if(ws != null) {
         for(Assembly a : ws.getAssemblies()) {
            if(a instanceof VariableAssembly va && isNamedVariable(va)) {
               names.add(va.getVariable().getName().toLowerCase());
            }
         }
      }

      return names;
   }

   /**
    * Drops the runtime value of every variable that was declared before an edit/undo/redo and is
    * not declared any more (Bug #79001). Runtime values live in the sandbox's VariableTable, not
    * on the assembly, so any operation that removes a variable assembly (delete_table,
    * remove_join, undo of add_variable, ...) would otherwise leave its value behind for a later
    * variable of the same name. Only removed names are touched.
    */
   private void purgeValuesOfRemovedVariables(String sessionToken, Principal user,
                                              java.util.Set<String> declaredBefore)
      throws Exception
   {
      if(declaredBefore.isEmpty()) {
         return;
      }

      editService.applyOnRuntimeNoCheckpoint(sessionToken, user, rws -> {
         purgeRemovedVariableValues(rws, declaredBefore);
         return null;
      });
   }

   private static void purgeRemovedVariableValues(RuntimeWorksheet rws,
                                                  java.util.Set<String> declaredBefore)
   {
      inetsoft.report.composition.execution.AssetQuerySandbox box = rws.getAssetQuerySandbox();

      if(box == null || box.getVariableTable() == null) {
         return;
      }

      java.util.Set<String> declaredAfter = declaredVariableNames(rws.getWorksheet());
      boolean removed = false;

      for(String name : declaredBefore) {
         if(!declaredAfter.contains(name)) {
            removeVariableValue(box.getVariableTable(), name);
            removed = true;
         }
      }

      if(removed) {
         box.reset();
      }
   }

   /**
    * Applies delete_variable / rename_variable / edit_variable and then reconciles the sandbox
    * {@link inetsoft.uql.VariableTable} so a value set for a variable never outlives or
    * mis-attaches to it. Only the affected key is touched (never {@code resetVariableTable()},
    * which would wipe every variable's value), and only after the edit has succeeded, so a
    * refused edit keeps the live value.
    */
   private void editVariableAndSyncValues(String sessionToken, EditRequest req, Principal user,
                                          String[] noteHolder)
      throws Exception
   {
      String name = req.name();
      boolean typeEdit = "edit_variable".equals(req.op()) && req.type() != null;
      String oldType = null;

      if(typeEdit) {
         Assembly a = editService.resolve(sessionToken, user).getWorksheet().getAssembly(name);

         if(a instanceof DefaultVariableAssembly va && va.getVariable() != null &&
            va.getVariable().getTypeNode() != null)
         {
            oldType = va.getVariable().getTypeNode().getType();
         }
      }

      // Must be read before the edit: afterwards the renamed variable itself declares the name.
      boolean targetDeclaredElsewhere = false;

      if("rename_variable".equals(req.op()) && req.newName() != null) {
         targetDeclaredElsewhere = declaredVariableNames(
            editService.resolve(sessionToken, user).getWorksheet())
            .contains(req.newName().toLowerCase());
      }

      boolean newNameOwned = targetDeclaredElsewhere;

      editService.apply(sessionToken, user, editor -> {
         dispatch(editor, req);

         if(noteHolder != null) {
            noteHolder[0] = editor.variableDefaultWarning();
         }
      });

      if("edit_variable".equals(req.op()) && (!typeEdit || oldType == null)) {
         return;
      }

      String previousType = oldType;

      editService.applyOnRuntimeNoCheckpoint(sessionToken, user, rws -> {
         inetsoft.report.composition.execution.AssetQuerySandbox box =
            rws.getAssetQuerySandbox();

         if(box == null || box.getVariableTable() == null) {
            return null;
         }

         inetsoft.uql.VariableTable vtable = box.getVariableTable();

         switch(req.op()) {
         case "delete_variable" -> {
            // A mirror or hidden copy may still declare the same variable name; the live value
            // then belongs to that declaration (Bug #79830).
            if(!declaredVariableNames(rws.getWorksheet()).contains(name.toLowerCase())) {
               removeVariableValue(vtable, name);
            }
         }
         case "rename_variable" -> {
            String newName = req.newName();
            String oldKey = findVariableKey(vtable, name);

            if(oldKey != null) {
               Object value = vtable.get(oldKey);
               boolean asIs = vtable.isAsIs(oldKey);
               boolean oldStillDeclared =
                  declaredVariableNames(rws.getWorksheet()).contains(name.toLowerCase());

               if(!oldStillDeclared) {
                  removeVariableValue(vtable, name);
               }

               // A name another assembly already declared keeps its own live value (Bug #79830).
               if(!newNameOwned) {
                  removeVariableValue(vtable, newName);

                  if(!oldStillDeclared) {
                     vtable.setAsIs(newName, asIs);
                     vtable.put(newName, value);
                  }
               }
            }
            else if(!newNameOwned) {
               removeVariableValue(vtable, newName);
            }
         }
         default -> {
            Assembly a = rws.getWorksheet().getAssembly(name);
            String newType = a instanceof DefaultVariableAssembly va &&
               va.getVariable() != null && va.getVariable().getTypeNode() != null
               ? va.getVariable().getTypeNode().getType() : null;

            if(newType != null && !newType.equals(previousType) &&
               !declaredByAnotherAssembly(rws.getWorksheet(), name))
            {
               removeVariableValue(vtable, name);
            }
         }
         }

         box.reset();
         return null;
      });
   }

   /**
    * True when a variable assembly other than {@code assemblyName} declares the same variable
    * name, so a value keyed by that name is not this assembly's to drop (Bug #79830).
    */
   private static boolean declaredByAnotherAssembly(Worksheet ws, String assemblyName) {
      Assembly self = ws.getAssembly(assemblyName);

      if(!(self instanceof VariableAssembly sva) || !isNamedVariable(sva)) {
         return false;
      }

      String key = sva.getVariable().getName();

      for(Assembly a : ws.getAssemblies()) {
         if(a != self && a instanceof VariableAssembly va && isNamedVariable(va) &&
            va.getVariable().getName().equalsIgnoreCase(key))
         {
            return true;
         }
      }

      return false;
   }

   /**
    * A newly declared variable starts unset: drop any value left in the sandbox under its name
    * by a removal path that did not clean up (Bug #79001 safety net).
    */
   private static void purgeStaleVariableValue(RuntimeWorksheet rws, String name) {
      inetsoft.report.composition.execution.AssetQuerySandbox box = rws.getAssetQuerySandbox();

      if(box != null && box.getVariableTable() != null &&
         findVariableKey(box.getVariableTable(), name) != null)
      {
         removeVariableValue(box.getVariableTable(), name);
         box.reset();
      }
   }

   private static String findVariableKey(inetsoft.uql.VariableTable vtable, String name) {
      java.util.Enumeration<String> keys = vtable.keys();

      while(keys.hasMoreElements()) {
         String key = keys.nextElement();

         if(key.equalsIgnoreCase(name)) {
            return key;
         }
      }

      return null;
   }

   private static void removeVariableValue(inetsoft.uql.VariableTable vtable, String name) {
      String key = findVariableKey(vtable, name);

      if(key != null) {
         vtable.remove(key);
      }
   }

   /**
    * Create a {@link PhysicalBoundTableAssembly} from a datasource table reference.
    *
    * <p>The {@code req.table()} field contains the physical table path (e.g.
    * {@code "schema.tableName"} or just {@code "tableName"}), and {@code req.datasource()}
    * contains the datasource name. A {@link SourceInfo} of type
    * {@link SourceInfo#PHYSICAL_TABLE} is created, the assembly is added to the worksheet,
    * and {@link AssetEventUtil#initColumnSelection} populates the column metadata.</p>
    */
   private void addBoundTable(String sessionToken, EditRequest req, Principal user,
                              String[] resolvedNameHolder)
      throws Exception
   {
      String datasourceName = req.datasource();
      String tablePath = req.table();

      if(tablePath == null || tablePath.isBlank()) {
         throw new PairingException("table is required for add_table.");
      }

      // Validate before any permission or metadata probe so a refusal leaves nothing behind.
      WorksheetEditService.requireNonNegativeMaxRows(req.maxRows());

      // Verify ACCESS permission on physical-table binding ("Visual Composer -> Physical
      // Table"), mirroring the checks in OpenWorksheetController.checkPermission() and
      // TableAssemblyModelFactory.createModelFrom().
      if(!securityEngine.checkPermission(user, ResourceType.PHYSICAL_TABLE, "*", ResourceAction.ACCESS)) {
         throw WizPermissionDeniedException.physicalTableDenied();
      }

      // Verify READ on the datasource BEFORE any JDBC metadata probe. getJDBCDatasource/
      // getTableMetaData do no permission check of their own, so without this an unauthorized
      // datasource would still be probed (getTableDetails below only checks READ afterwards).
      // Mirrors addLogicalModelTable / addSqlQuery.
      if(datasourceName != null &&
         !dataSourceService.checkPermission(datasourceName, ResourceAction.READ, user))
      {
         throw new PairingException(
            "Access denied: no READ permission on datasource " + datasourceName);
      }

      // Get the qualified table name via metadata lookup.
      JDBCDataSource jdbcDs = metadataApiService.getJDBCDatasource(datasourceName);
      XNode tableMetaData = metadataApiService.getTableMetaData(
         jdbcDs, req.catalog(), req.schema(), tablePath);

      if(tableMetaData == null) {
         throw new PairingException("Table not found: " + tablePath +
            " (datasource=" + datasourceName +
            ", schema=" + req.schema() +
            ", catalog=" + req.catalog() + ")");
      }

      String qname = inetsoft.uql.jdbc.util.SQLTypes.getSQLTypes(jdbcDs)
         .getQualifiedName(tableMetaData, jdbcDs);
      String tableType = (String) tableMetaData.getAttribute("type");

      // Get column metadata via the table details endpoint (queries JDBC for columns).
      inetsoft.web.wiz.model.DatabaseTableMeta tableMeta =
         metadataApiService.getTableDetails(datasourceName, tablePath,
            req.catalog(), req.schema(), user);

      ColumnSelection columns = new ColumnSelection();

      for(inetsoft.web.wiz.model.DatabaseTableMeta.ColumnMeta colMeta : tableMeta.getColumns()) {
         AttributeRef attr = new AttributeRef(null, colMeta.getName());
         ColumnRef ref = new ColumnRef(attr);

         if(colMeta.getType() != null) {
            ref.setDataType(colMeta.getType());
         }

         columns.addAttribute(ref);
      }

      editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         String assemblyName = AssetUtil.normalizeTable(tablePath);
         assemblyName = AssetUtil.getNextName(ws, assemblyName, assemblyName);

         if(resolvedNameHolder != null) {
            resolvedNameHolder[0] = assemblyName;
         }

         PhysicalBoundTableAssembly assembly =
            new PhysicalBoundTableAssembly(ws, assemblyName);

         SourceInfo sinfo = new SourceInfo(
            SourceInfo.PHYSICAL_TABLE, datasourceName, qname);
         sinfo.setProperty(SourceInfo.SCHEMA, req.schema());
         sinfo.setProperty(SourceInfo.CATALOG, req.catalog());
         sinfo.setProperty(SourceInfo.TABLE_TYPE, tableType);
         sinfo.setProperty(WorksheetEditService.SOURCE_TABLE_PATH, tablePath);
         assembly.setSourceInfo(sinfo);
         assembly.setColumnSelection(columns);

         if(req.maxRows() != null) {
            WorksheetEditService.applyAssemblyMaxRows(assembly, req.maxRows());
         }

         positionBelowExisting(ws, assembly);
         ws.addAssembly(assembly);
         return null;
      });
   }

   /**
    * Create a {@link CubeTableAssembly} from an XMLA cube ({@code add_cube_table}).
    *
    * <p>{@code req.datasource()} is the XMLA data source and {@code req.cube()} one of its cubes;
    * {@code req.levels()} and/or {@code req.measures()} name the columns with the names
    * {@code get_cube_details} reports, and {@code req.table()} optionally names the new table (the
    * cube's name otherwise; never the reserved {@code ___inetsoft_cube_} prefix, which a saved
    * worksheet may not carry). The data source READ permission and the cube READ permission
    * ({@link AssetEventUtil#getXCube}) are checked here, as the Composer's drop checks them, before
    * the worksheet is touched; the columns are built by {@link WorksheetCubeTableBuilder}.</p>
    */
   private void addCubeTable(String sessionToken, EditRequest req, Principal user,
                             String[] resolvedNameHolder)
      throws Exception
   {
      String datasourceName = req.datasource();

      if(datasourceName == null || datasourceName.isBlank()) {
         throw new PairingException("datasource is required for add_cube_table.");
      }

      if(req.cube() == null || req.cube().isBlank()) {
         throw new PairingException("cube is required for add_cube_table (see list_cubes).");
      }

      String other = req.logicalModel() != null && !req.logicalModel().isBlank() ? "logicalModel" :
         req.schema() != null ? "schema" : req.catalog() != null ? "catalog" :
         req.endpoint() != null ? "endpoint" : req.suffix() != null ? "suffix" :
         req.queryParams() != null ? "queryParams" : null;

      if(other != null) {
         throw new PairingException("add_cube_table cannot carry " + other + " -- it names a " +
            "table form of add_table; a cube table takes datasource, cube, levels and measures.");
      }

      if(!dataSourceService.checkPermission(datasourceName, ResourceAction.READ, user)) {
         throw new PairingException(
            "Access denied: no READ permission on datasource " + datasourceName);
      }

      XDataSource dataSource = xrepository.getDataSource(datasourceName);

      if(dataSource == null) {
         throw new PairingException("datasource: no data source at \"" + datasourceName + "\".");
      }

      if(!(dataSource instanceof XMLADataSource)) {
         throw new PairingException("datasource: \"" + datasourceName + "\" is a " +
            dataSource.getType() + " data source, not an XMLA (cube) data source; use add_table " +
            "for its tables.");
      }

      XDomain domain = xrepository.getDomain(datasourceName);
      List<Cube> readable = new ArrayList<>();

      if(domain != null) {
         for(Enumeration<?> cubes = domain.getCubes(); cubes.hasMoreElements();) {
            Object next = cubes.nextElement();

            // the cube READ permission, the one the Composer's drop applies
            if(next instanceof Cube c && AssetEventUtil.getXCube(
               datasourceName, c.getName(), user) != null)
            {
               readable.add(c);
            }
         }
      }

      Cube cube = WizCubeController.resolveCube(readable, req.cube().trim());

      if(cube == null) {
         List<String> names = new ArrayList<>();
         readable.forEach(c -> names.add(c.getName()));
         throw new PairingException("cube: no cube \"" + req.cube().trim() + "\" in data " +
            "source \"" + datasourceName + "\"; " + (names.isEmpty() ?
            "it has no readable cubes (run refresh_data_source_metadata to load them)" :
            "valid cubes: " + names));
      }

      editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         AbstractTableAssembly table = WorksheetCubeTableBuilder.build(
            ws, user, cube, datasourceName, req.levels(), req.measures(), req.table(),
            sinfo -> queryManagerService.checkSourceReadPermission(sinfo, user));

         if(resolvedNameHolder != null) {
            resolvedNameHolder[0] = table.getName();
         }

         positionBelowExisting(ws, table);
         ws.addAssembly(table);
         return null;
      });
   }

   /**
    * Create a {@link BoundTableAssembly} bound to a logical model.
    *
    * <p>{@code req.datasource()} is the datasource name and {@code req.logicalModel()} the
    * logical model name. Two forms share this builder:</p>
    * <ul>
    *   <li>single entity -- {@code req.table()} is an entity name and every attribute of that
    *       entity is taken;</li>
    *   <li>{@code req.attributes()} -- the listed {@code entity.attribute} refs, of any entities
    *       of the model, in order (Composer's drop of a multi-entity selection);
    *       {@code req.table()} is then optional and names the new worksheet table.</li>
    * </ul>
    * A {@link SourceInfo} of type {@link SourceInfo#MODEL} is created. Like the Composer drop,
    * the columns keep the model attribute's ref type, default formula and description, and a
    * table that is a data-model trap is reported through {@code noteHolder} (warn-only, the
    * table is still added).
    */
   private void addLogicalModelTable(String sessionToken, EditRequest req, Principal user,
                                     String[] resolvedNameHolder, String[] noteHolder)
      throws Exception
   {
      String datasourceName = req.datasource();
      String logicalModelName = req.logicalModel();
      String entityName = req.table();
      List<WorksheetMutationSupport.ModelAttributeSpec> specs = req.attributes();
      boolean byAttributes = specs != null;

      if(byAttributes) {
         if(specs.isEmpty()) {
            throw new PairingException(
               "attributes must list at least one entity.attribute of the logical model.");
         }
      }
      else if(entityName == null || entityName.isBlank()) {
         throw new PairingException("table (entity name) is required for add_table with a logical model.");
      }

      // Validate before any permission or metadata probe so a refusal leaves nothing behind.
      WorksheetEditService.requireNonNegativeMaxRows(req.maxRows());

      // Verify READ permission on the datasource and logical model,
      // mirroring the checks in DatasourceMetaApiController.listLogicalModels().
      if(!dataSourceService.checkPermission(datasourceName, ResourceAction.READ, user)) {
         throw new PairingException("Access denied: no READ permission on datasource " + datasourceName);
      }

      XDataModel dataModel = dataSourceService.getDataModel(datasourceName);

      if(dataModel == null) {
         throw new PairingException("No data model found for datasource: " + datasourceName);
      }

      XLogicalModel lm = dataModel.getLogicalModel(logicalModelName);

      if(lm == null) {
         throw new PairingException("Logical model not found: " + logicalModelName
            + " (datasource=" + datasourceName + ")");
      }

      AssetEntry modelEntry = new AssetEntry(AssetRepository.QUERY_SCOPE,
         AssetEntry.Type.LOGIC_MODEL, datasourceName + "/" + logicalModelName, null);
      modelEntry = dataSourceService.getModelAssetEntry(modelEntry);

      if(modelEntry == null ||
         !dataSourceService.checkPermission(modelEntry, ResourceAction.READ, user))
      {
         throw new PairingException("Access denied: no READ permission on logical model "
            + logicalModelName + " (datasource=" + datasourceName + ")");
      }

      List<ModelAttr> attributes = new ArrayList<>();
      String defaultTableName;

      if(byAttributes) {
         defaultTableName = resolveModelAttributes(
            lm, specs, datasourceName, logicalModelName, user, attributes);

         if(entityName != null && !entityName.isBlank()) {
            defaultTableName = entityName;
         }
      }
      else {
         XEntity entity = lm.getEntity(entityName);

         if(entity == null) {
            throw new PairingException("Entity not found: " + entityName
               + " (logicalModel=" + logicalModelName + ", datasource=" + datasourceName + ")");
         }

         Enumeration<XAttribute> attrEnum = entity.getAttributes();

         while(attrEnum.hasMoreElements()) {
            XAttribute attr = attrEnum.nextElement();
            attributes.add(new ModelAttr(entityName, attr));
         }

         defaultTableName = entityName;
      }

      int max = Util.getOrganizationMaxColumn();

      if(attributes.size() > max) {
         throw new PairingException(Util.getColumnLimitMessage());
      }

      ColumnSelection columns = new ColumnSelection();

      for(ModelAttr ma : attributes) {
         XAttribute attr = ma.attribute();
         AttributeRef attributeRef = new AttributeRef(ma.entity(), attr.getName());
         attributeRef.setRefType(attr.getRefType());
         attributeRef.setDefaultFormula(attr.getDefaultFormula());
         ColumnRef ref = new ColumnRef(attributeRef);

         if(attr.getDataType() != null) {
            ref.setDataType(attr.getDataType());
         }

         ref.setDescription(attr.getDescription());
         // Two entities can share an attribute name (Customer.Company / Supplier.Company); the
         // later column gets the usual unique alias so name-addressed tools can tell them apart.
         ref.setAlias(AssetUtil.findAlias(columns, ref));
         columns.addAttribute(ref);
      }

      String tableName = defaultTableName;

      editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         String assemblyName = AssetUtil.normalizeTable(tableName);
         assemblyName = AssetUtil.getNextName(ws, assemblyName, assemblyName);

         if(resolvedNameHolder != null) {
            resolvedNameHolder[0] = assemblyName;
         }

         BoundTableAssembly assembly = new BoundTableAssembly(ws, assemblyName);

         SourceInfo sinfo = new SourceInfo(
            SourceInfo.MODEL, datasourceName, logicalModelName);
         assembly.setSourceInfo(sinfo);
         assembly.setColumnSelection(columns);

         if(req.maxRows() != null) {
            WorksheetEditService.applyAssemblyMaxRows(assembly, req.maxRows());
         }

         // Checked on the new table before it is added, as Composer's drop does.
         if(noteHolder != null) {
            WorksheetTrapCheck.newTableTrap(assembly, user)
               .ifPresent(note -> noteHolder[0] = note);
         }

         positionBelowExisting(ws, assembly);
         ws.addAssembly(assembly);
         return null;
      });
   }

   /** A logical-model attribute together with the entity it was taken from. */
   private record ModelAttr(String entity, XAttribute attribute) {
   }

   /**
    * Resolves {@code add_table}'s {@code attributes} against the logical model, appending the
    * model's own {@link XAttribute}s (each with its entity set) to {@code out} in request order.
    * Every refusal names the offending list entry.
    *
    * @return the name of the last attribute's entity, the name Composer gives the table it
    *         creates from a drop.
    */
   private static String resolveModelAttributes(
      XLogicalModel lm, List<WorksheetMutationSupport.ModelAttributeSpec> specs,
      String datasourceName, String logicalModelName, Principal user, List<ModelAttr> out)
      throws Exception
   {
      Map<String, Set<String>> visible = new HashMap<>();
      List<List<String>> seen = new ArrayList<>();
      String lastEntity = null;

      for(int i = 0; i < specs.size(); i++) {
         String at = "attributes[" + i + "]";
         WorksheetMutationSupport.ModelAttributeSpec spec = specs.get(i);

         if(spec == null) {
            throw new PairingException(at + " is empty; expected {entity, attribute} or " +
               "\"Entity.Attribute\".");
         }

         boolean hasParts = spec.entity() != null && !spec.entity().isBlank() &&
            spec.attribute() != null && !spec.attribute().isBlank();
         boolean hasRef = spec.ref() != null && !spec.ref().isBlank();

         if(!hasParts && !hasRef) {
            throw new PairingException(at + " needs both entity and attribute (or an " +
               "\"Entity.Attribute\" ref).");
         }

         XEntity entity = null;
         XAttribute attr = null;

         if(hasParts) {
            entity = lm.getEntity(spec.entity());
            attr = entity == null ? null : entity.getAttribute(spec.attribute());

            if(entity == null) {
               throw new PairingException(at + ": entity not found: " + spec.entity()
                  + " (logicalModel=" + logicalModelName + ", datasource=" + datasourceName
                  + "). Entities are listed by list_logical_models.");
            }

            if(attr == null) {
               throw new PairingException(at + ": attribute not found: " + spec.entity() + "."
                  + spec.attribute() + " (logicalModel=" + logicalModelName + ").");
            }
         }
         else {
            // Split at every dot and keep only a split naming a real entity and attribute, so a
            // dotted entity or attribute name is not guessed at.
            String ref = spec.ref();

            for(int d = ref.indexOf('.'); d >= 0; d = ref.indexOf('.', d + 1)) {
               XEntity e = lm.getEntity(ref.substring(0, d));
               XAttribute a = e == null ? null : e.getAttribute(ref.substring(d + 1));

               if(a != null) {
                  if(attr != null) {
                     throw new PairingException(at + ": \"" + ref + "\" is ambiguous; use " +
                        "{entity, attribute}.");
                  }

                  entity = e;
                  attr = a;
               }
            }

            if(attr == null) {
               throw new PairingException(at + ": \"" + ref + "\" is not an entity.attribute of " +
                  "logical model " + logicalModelName + " (datasource=" + datasourceName + ").");
            }
         }

         List<String> key = List.of(entity.getName(), attr.getName());

         if(seen.contains(key)) {
            throw new PairingException(at + " repeats " + entity.getName() + "." + attr.getName()
               + " (already attributes[" + seen.indexOf(key) + "]).");
         }

         // Attributes the user's VPM hides are not offered (Composer skips them in the drop). An
         // entity with nothing visible, or a visibility that cannot be computed, offers nothing.
         Set<String> names = visible.get(entity.getName());

         if(names == null) {
            names = new HashSet<>();

            try {
               for(XAttribute xa : inetsoft.uql.util.XUtil.getAttributes(
                  datasourceName, logicalModelName, entity.getName(), user, true, true))
               {
                  names.add(xa.getName());
               }
            }
            catch(Exception ex) {
               throw new PairingException(at + ": could not check which attributes of "
                  + entity.getName() + " are accessible: " + ex.getMessage());
            }

            visible.put(entity.getName(), names);
         }

         if(!names.contains(attr.getName())) {
            throw new PairingException(at + ": " + entity.getName() + "." + attr.getName()
               + " is not accessible to this user.");
         }

         seen.add(key);
         out.add(new ModelAttr(entity.getName(), attr));
         lastEntity = entity.getName();
      }

      return lastEntity;
   }

   /**
    * Create a {@link TabularTableAssembly} bound either to a named REST/JSON connector's
    * pre-built endpoint (+ optional pre-built lookup chain), or to a generic/custom REST-JSON
    * datasource's hand-authored URL suffix (+ optional hand-authored custom lookup chain).
    *
    * <p>A datasource resolves to exactly one {@code TabularQuery} concrete class via
    * {@link TabularUtil#createQuery}, never both shapes for the same datasource -- so which of
    * the two this method builds is decided by which property the RESOLVED query class actually
    * exposes ({@code pmap.get("endpoint")}), cross-checked against which field the CALLER
    * supplied, rather than trusting the caller's field choice alone: setting {@code suffix}
    * directly on a named connector's query is a silent no-op (its suffix is derived from
    * {@code endpoint} instead), so a caller confusing the two forms is refused here rather than
    * silently building a table against a contract nobody asked for.</p>
    *
    * <p>Shares {@link TabularEndpointBindingSupport} with
    * {@link WorksheetTableService#buildTabularTable} (the wiz-services {@code /ws/table} write
    * path), which already builds the same kind of {@code TabularTableAssembly} from its own
    * {@code TabularSource} request shape.</p>
    */
   private void addTabularTable(String sessionToken, EditRequest req, Principal user,
                                String[] resolvedNameHolder, String[] noteHolder)
      throws Exception
   {
      String dsName = req.datasource();

      if(!dataSourceService.checkPermission(dsName, ResourceAction.READ, user)) {
         throw new PairingException("Access denied: no READ permission on datasource " + dsName);
      }

      XDataSource dataSource = xrepository.getDataSource(dsName);

      if(dataSource == null) {
         throw new PairingException("Data source not found: " + dsName);
      }

      if(!(dataSource instanceof TabularDataSource)) {
         throw new PairingException("'" + dsName + "' is a " + dataSource.getType() +
            " data source, not a tabular/REST one, so it has no endpoints to call. Use " +
            "datasource+schema+table for a physical table, or datasource+logicalModel for a " +
            "logical model entity.");
      }

      TabularQuery query = TabularUtil.createQuery(dsName);

      if(query == null) {
         throw new PairingException("Could not create a query for data source '" + dsName +
            "' -- its connector plugin may not be loaded.");
      }

      Map<String, PropertyMeta> pmap = TabularUtil.getPropertyMap(query.getClass());
      boolean namedConnector = pmap.get("endpoint") != null;
      String suffix;

      if(req.endpoint() != null && !req.endpoint().isBlank()) {
         if(!namedConnector) {
            throw new PairingException("'" + dsName + "' has no predefined endpoint catalogue " +
               "-- use suffix (+ optional customLookups) instead of endpoint.");
         }

         // extraProperties' endpoint-level settings (customEndpt, additionalParameters) shape the
         // URL suffix, so they are applied here, before it is read; see applyEndpointContract.
         suffix = TabularEndpointBindingSupport.applyEndpointContract(query, pmap, req.endpoint(),
            req.parameters(), null, null, null,
            req.extraProperties() == null ? Map.of() : req.extraProperties(), dsName);

         if(req.maxRows() != null) {
            WorksheetEditService.requireNonNegativeMaxRows(req.maxRows());
            query.setMaxRows(req.maxRows());
         }

         TabularEndpointBindingSupport.requireRowCapWhenPaged(query, req.endpoint(), dsName);

         if(req.lookup() != null && !req.lookup().isEmpty()) {
            TabularEndpointBindingSupport.applyLookupChain(query, pmap, req.lookup(),
               req.lookupExpandArrays(), req.lookupTopLevelOnly(), req.endpoint(), dsName);
         }
      }
      else {
         if(namedConnector) {
            throw new PairingException("'" + dsName + "' has a predefined endpoint catalogue -- " +
               "use endpoint (+ optional lookup) instead of suffix; see list_endpoint_lookups.");
         }

         suffix = TabularEndpointBindingSupport.applyCustomSuffix(query, pmap, req.suffix(), null,
            dsName);

         if(req.maxRows() != null) {
            WorksheetEditService.requireNonNegativeMaxRows(req.maxRows());
            query.setMaxRows(req.maxRows());
         }

         TabularEndpointBindingSupport.requireRowCapWhenPaged(query, req.suffix(), dsName);

         if(req.customLookups() != null && !req.customLookups().isEmpty()) {
            TabularEndpointBindingSupport.applyCustomLookupChain(query, pmap, req.customLookups(),
               dsName);
         }
      }

      final String extraApplied;
      final String resolvedSuffix;
      // The endpoint form already applied customEndpt/additionalParameters above.
      final Map<String, Object> contractExtras = req.extraProperties() == null ? null
         : namedConnector ? TabularEndpointBindingSupport.withoutEndpointSettings(
            req.extraProperties())
         : req.extraProperties();

      if(contractExtras != null && !contractExtras.isEmpty()) {
         if(contractExtras.containsKey("endpoint") || contractExtras.containsKey("suffix")) {
            throw new PairingException("add_table's extraProperties cannot set 'endpoint' or " +
               "'suffix' -- their identity is already established by the endpoint/suffix field " +
               "on this call.");
         }

         // applyQueryContract's own required-field check validates presence WITHIN the map it is
         // given, not against the live query -- so the identity value already resolved above via
         // TabularEndpointBindingSupport has to be re-supplied here too, or a connector whose
         // endpoint/suffix property is itself required (e.g. FakeNamedConnectorQuery's endpoint)
         // would be rejected as "missing" what this call already set moments earlier. Re-writing
         // it to the SAME value it already holds is a no-op on the query.
         String identityKey = namedConnector ? "endpoint" : "suffix";
         Map<String, Object> contractParams = new java.util.LinkedHashMap<>(contractExtras);
         contractParams.put(identityKey, namedConnector ? req.endpoint() : req.suffix());

         // A POST endpoint's body was set by applyEndpointContract above; restated here so this
         // call, which resets an omitted body to the template, keeps it.
         if(namedConnector) {
            contractParams = TabularEndpointBindingSupport.withBoundRequestBody(
               query, pmap, contractParams);
         }

         TabularQuerySchema extraSchema =
            new TabularSchemaExtractor().extract(query, dataSource.getType());
         String rawApplied = TabularQueryContractSupport.applyQueryContract(
            query, pmap, extraSchema, contractParams, dsName);

         // rawApplied also reports identityKey (re-supplied above only to satisfy
         // applyQueryContract's required-field check, not something the caller actually sent in
         // extraProperties) -- stripped here so the diagnostic doesn't suggest 'endpoint'/'suffix'
         // are settable through extraProperties, which the check above explicitly forbids.
         extraApplied = java.util.Arrays.stream(rawApplied.split(", "))
            .filter(entry -> !entry.startsWith(identityKey + "="))
            .collect(java.util.stream.Collectors.joining(", "));

         // extraProperties is applied after the row-cap guard below has already run once for the
         // endpoint/suffix form -- if it set a pagination-triggering property (e.g.
         // paginationType), the query only becomes paged now, so the guard must re-run or an
         // uncapped paginated query would slip through untouched.
         TabularEndpointBindingSupport.requireRowCapWhenPaged(
            query, namedConnector ? req.endpoint() : req.suffix(), dsName);

         // For a named connector, "suffix" (reported in the no-columns message below) is DERIVED
         // from endpoint + parameter values -- extraProperties can change parameters (a composite
         // property applyQueryContract's fillNamedSkeleton can write), so the suffix captured
         // before this block can be stale. Re-read it so the message never reports a URL that no
         // longer matches what was actually requested. A NEW variable, not a reassignment of
         // `suffix` -- `suffix` is captured by the lambda below and reassigning it here would
         // break its effectively-final status.
         PropertyMeta suffixProp = pmap.get("suffix");
         Object refreshedSuffix = suffixProp == null ? null : suffixProp.getValue(query);
         resolvedSuffix = refreshedSuffix == null ? suffix : refreshedSuffix.toString();
      }
      else {
         extraApplied = null;
         resolvedSuffix = suffix;
      }

      String tableName = req.table();

      if(tableName == null || tableName.isBlank()) {
         throw new PairingException("table (the desired worksheet table name) is required for " +
            "add_table with endpoint/suffix.");
      }

      String target = namedConnector ? req.endpoint() : req.suffix();

      editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         String normalizedTableName = AssetUtil.normalizeTable(tableName);
         String assemblyName = AssetUtil.getNextName(ws, normalizedTableName, normalizedTableName);

         if(resolvedNameHolder != null) {
            resolvedNameHolder[0] = assemblyName;
         }

         TabularTableAssembly assembly = new TabularTableAssembly(ws, assemblyName);
         TabularTableAssemblyInfo info = (TabularTableAssemblyInfo) assembly.getTableInfo();
         info.setQuery(query);
         info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, dsName, dsName));

         positionBelowExisting(ws, assembly);

         // The live HTTP call -- same call TabularQueryDialogService.setUpTable and
         // WorksheetTableService.buildTabularTable both make; a tabular query has no columns
         // until one response has been parsed.
         TabularProbeCause.beginProbe();
         CoreTool.clearUserMessage();
         assembly.loadColumnSelection(probeVariables(rws), true, null);

         ColumnSelection columns = assembly.getColumnSelection(false);
         Object loadError = query.getProperty("wizLoadColumnsError");

         // A failed probe is refused even when metadata-derived columns exist, so a request that
         // never read data does not become a table of zero rows.
         if(loadError != null || columns == null || columns.getAttributeCount() == 0) {
            // Mirrors WorksheetTableService.buildTabularTable's empty-column check -- checked
            // BEFORE ws.addAssembly so a failed probe never leaves a zero-column assembly in the
            // live worksheet.
            TabularProbeCause cause = TabularProbeCause.read(query, loadError);
            throw new PairingException(emptyColumnsRefusal(
               query, rws, loadError, cause,
               "The request to '" + target + "' of '" + dsName + "' returned no columns",
               ". URL suffix sent: " + resolvedSuffix +
               (extraApplied == null || extraApplied.isBlank() ? "" :
                  ". Extra properties sent: " + extraApplied)));
         }

         if(req.maxRows() != null) {
            WorksheetEditService.applyAssemblyMaxRows(assembly, req.maxRows());
         }

         requireNameStillFreeAfterProbe(assemblyName, ws);
         ws.addAssembly(assembly);

         // A warning the probe raised (e.g. a paged source whose page count did not resolve, so
         // only page 1 was read) is handed back to the caller instead of being dropped.
         if(noteHolder != null) {
            noteHolder[0] = takePendingWarning();
         }

         return null;
      });
   }

   /**
    * Bug #83364 (BUG-150): the name was picked before the live column probe, which can run for
    * minutes and is not serialised against other edits. A caller that timed out client-side keeps
    * running here, so by the time its probe returns the retry may already own the name, and
    * {@link Worksheet#addAssembly} would silently replace the retry's table. Refuse instead.
    */
   private static void requireNameStillFreeAfterProbe(String name, Worksheet ws)
      throws PairingException
   {
      try {
         WorksheetEditService.Editor.requireNoNameCollision(name, ws);
      }
      catch(PairingException e) {
         throw new PairingException(
            "A table named '" + name + "' was created while the data source was being read, so " +
            "nothing was added. An earlier add_table call that timed out on the client may have " +
            "created it. Check read_worksheet_model before retrying, and use a different table " +
            "name if you still need another one.");
      }
   }

   /**
    * Create a {@link TabularTableAssembly} bound to an arbitrary connector's OWN properties,
    * filled via {@link TabularQueryContractSupport#applyQueryContract} -- the SAME
    * connector-agnostic reflection path {@link WorksheetTableService#buildTabularTable}
    * (wiz-services' {@code /api/wiz/ws/table} write path) already uses. Unlike
    * {@link #addTabularTable}, which only knows the two REST-JSON shapes
    * ({@code endpoint}/{@code suffix}), this method makes no assumption about which connector
    * it is talking to -- it is the Composer-side entry point for METADATA (OData, Cassandra,
    * ...), FILE (OneDrive, ServerFile), and Rest.XML, none of which have an
    * {@code endpoint}/{@code suffix} property on their query class.
    */
   private void addQueryParamsTable(String sessionToken, EditRequest req, Principal user,
                                    String[] resolvedNameHolder, String[] noteHolder)
      throws Exception
   {
      String dsName = req.datasource();

      if(!dataSourceService.checkPermission(dsName, ResourceAction.READ, user)) {
         throw new PairingException("Access denied: no READ permission on datasource " + dsName);
      }

      XDataSource dataSource = xrepository.getDataSource(dsName);

      if(dataSource == null) {
         throw new PairingException("Data source not found: " + dsName);
      }

      if(!(dataSource instanceof TabularDataSource)) {
         throw new PairingException("'" + dsName + "' is a " + dataSource.getType() +
            " data source, not a tabular one, so it has no connector properties. Use " +
            "datasource+schema+table for a physical table, or datasource+logicalModel for a " +
            "logical model entity.");
      }

      TabularQuery query = TabularUtil.createQuery(dsName);

      if(query == null) {
         throw new PairingException("Could not create a query for data source '" + dsName +
            "' -- its connector plugin may not be loaded.");
      }

      Map<String, PropertyMeta> pmap = TabularUtil.getPropertyMap(query.getClass());
      TabularQuerySchema schema = new TabularSchemaExtractor().extract(query, dataSource.getType());
      String applied = TabularQueryContractSupport.applyQueryContract(
         query, pmap, schema, req.queryParams(), dsName);

      if(req.maxRows() != null) {
         WorksheetEditService.requireNonNegativeMaxRows(req.maxRows());
         query.setMaxRows(req.maxRows());
      }

      TabularEndpointBindingSupport.requireRowCapWhenPaged(query, null, dsName);

      String tableName = req.table();

      if(tableName == null || tableName.isBlank()) {
         throw new PairingException(
            "table (the desired worksheet table name) is required for add_table with queryParams.");
      }

      editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         String normalizedTableName = AssetUtil.normalizeTable(tableName);
         String assemblyName = AssetUtil.getNextName(ws, normalizedTableName, normalizedTableName);

         if(resolvedNameHolder != null) {
            resolvedNameHolder[0] = assemblyName;
         }

         TabularTableAssembly assembly = new TabularTableAssembly(ws, assemblyName);
         TabularTableAssemblyInfo info = (TabularTableAssemblyInfo) assembly.getTableInfo();
         info.setQuery(query);
         info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, dsName, dsName));

         positionBelowExisting(ws, assembly);

         // The live call -- same one WorksheetTableService.buildTabularTable and
         // addTabularTable above both make; a tabular query has no columns until one response
         // has been parsed.
         TabularProbeCause.beginProbe();
         CoreTool.clearUserMessage();
         assembly.loadColumnSelection(probeVariables(rws), true, null);

         ColumnSelection columns = assembly.getColumnSelection(false);
         Object loadError = query.getProperty("wizLoadColumnsError");

         // A failed probe is refused even when metadata-derived columns exist, so a request that
         // never read data does not become a table of zero rows.
         if(loadError != null || columns == null || columns.getAttributeCount() == 0) {
            // Checked BEFORE ws.addAssembly so a failed probe never leaves a zero-column
            // assembly in the live worksheet -- mirrors WorksheetTableService.buildTabularTable.
            TabularProbeCause cause = TabularProbeCause.read(query, loadError);
            throw new PairingException(emptyColumnsRefusal(
               query, rws, loadError, cause, "The request to '" + dsName + "' returned no columns",
               ". Properties sent: " + applied));
         }

         if(req.maxRows() != null) {
            WorksheetEditService.applyAssemblyMaxRows(assembly, req.maxRows());
         }

         requireNameStillFreeAfterProbe(assemblyName, ws);
         ws.addAssembly(assembly);

         // A warning the probe raised (e.g. a paged source whose page count did not resolve, so
         // only page 1 was read) is handed back to the caller instead of being dropped.
         if(noteHolder != null) {
            noteHolder[0] = takePendingWarning();
         }

         return null;
      });
   }

   /**
    * Rewrites an existing {@link TabularTableAssembly}'s own query in place -- the
    * {@code edit_table} counterpart of {@link #addTabularTable}/{@link #addQueryParamsTable},
    * mirroring the in-place-edit shape {@link #editSqlQuery} already provides for SQL-bound
    * tables (bug #76777: previously the only way to change a tabular table's endpoint/lookup/
    * suffix/queryParams was delete_table + add_table, discarding the assembly's identity and
    * refusing outright if anything depended on it).
    *
    * <p>Accepts exactly one of the same three source forms {@code add_table} does --
    * {@code endpoint} (+ optional {@code parameters}/{@code lookup}/{@code lookupExpandArrays}/
    * {@code lookupTopLevelOnly}), {@code suffix} (+ optional {@code customLookups}), or
    * {@code queryParams} -- plus optional {@code extraProperties}/{@code maxRows}. The target's
    * bound datasource is read from the table's own already-bound query and cannot be changed by
    * this op; a caller wanting a different datasource still has to delete_table + add_table.</p>
    *
    * <p>Everything runs against a scratch clone of the live query and a scratch, never-
    * {@code ws.addAssembly}'d {@link TabularTableAssembly} (so the live one's own column
    * reload is never touched) until the live call has actually returned at least one column and
    * the column-dependency check has passed -- mirrors {@link #editSqlQuery}'s scratch-clone
    * pattern, which exists because {@code applyOnRuntime} mutates the live worksheet with no
    * rollback on a thrown exception.</p>
    */
   private void editTabularTable(String sessionToken, EditRequest req, Principal user)
      throws Exception
   {
      String tableName = req.table();

      if(tableName == null || tableName.isBlank()) {
         throw new PairingException("table is required for edit_table.");
      }

      boolean hasQueryParams = req.queryParams() != null && !req.queryParams().isEmpty();
      boolean hasEndpoint = req.endpoint() != null && !req.endpoint().isBlank();
      boolean hasSuffix = req.suffix() != null && !req.suffix().isBlank();
      boolean hasExtraProperties = req.extraProperties() != null && !req.extraProperties().isEmpty();

      if(!hasQueryParams && !hasEndpoint && !hasSuffix) {
         throw new PairingException("edit_table requires one of queryParams, endpoint, or " +
            "suffix -- nothing to change was supplied.");
      }

      if(hasQueryParams && (hasEndpoint || hasSuffix)) {
         throw new PairingException("edit_table cannot carry queryParams together with " +
            "endpoint or suffix -- choose exactly one edit_table form.");
      }

      if(hasQueryParams && req.parameters() != null && !req.parameters().isEmpty()) {
         throw new PairingException("edit_table cannot carry queryParams together with " +
            "parameters -- parameters only applies to the endpoint form.");
      }

      if(hasQueryParams && req.lookup() != null && !req.lookup().isEmpty()) {
         throw new PairingException("edit_table cannot carry queryParams together with " +
            "lookup -- lookup only applies to the endpoint form.");
      }

      if(hasQueryParams && req.customLookups() != null && !req.customLookups().isEmpty()) {
         throw new PairingException("edit_table cannot carry queryParams together with " +
            "customLookups -- customLookups only applies to the suffix form.");
      }

      if(hasEndpoint && hasSuffix) {
         throw new PairingException("edit_table cannot carry both endpoint and suffix -- " +
            "choose the named-connector form (endpoint) or the custom form (suffix), not both.");
      }

      if(hasExtraProperties && hasQueryParams) {
         throw new PairingException("edit_table cannot carry extraProperties together with " +
            "queryParams -- queryParams is already its own complete, self-sufficient form.");
      }

      if(hasExtraProperties && !hasEndpoint && !hasSuffix) {
         throw new PairingException("edit_table's extraProperties requires endpoint or " +
            "suffix -- use queryParams instead for a datasource addressed without an " +
            "endpoint/suffix identity.");
      }

      if(hasSuffix && req.lookup() != null && !req.lookup().isEmpty()) {
         throw new PairingException("edit_table's 'lookup' is only for the named-connector " +
            "form (endpoint) -- for a custom suffix, use customLookups instead.");
      }

      if(hasEndpoint && req.customLookups() != null && !req.customLookups().isEmpty()) {
         throw new PairingException("edit_table's 'customLookups' is only for the custom form " +
            "(suffix) -- for a named-connector endpoint, use lookup instead.");
      }

      if(req.lookup() != null && req.lookup().size() > 5) {
         throw new PairingException("lookup has " + req.lookup().size() +
            " entries; a chain can be at most 5 levels deep.");
      }

      if(req.customLookups() != null && req.customLookups().size() > 5) {
         throw new PairingException("customLookups has " + req.customLookups().size() +
            " entries; a chain can be at most 5 levels deep.");
      }

      WorksheetEditService.requireNonNegativeMaxRows(req.maxRows());

      editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         Assembly a = ws.getAssembly(tableName);

         if(!(a instanceof TabularTableAssembly liveAssembly)) {
            throw new PairingException("Not a tabular (REST/JSON connector) table: " + tableName);
         }

         TabularTableAssemblyInfo liveInfo = (TabularTableAssemblyInfo) liveAssembly.getTableInfo();
         TabularQuery liveQuery = liveInfo.getQuery();

         if(liveQuery == null) {
            throw new PairingException("Table has no query: " + tableName);
         }

         XDataSource boundDs = liveQuery.getDataSource();
         String dsName = boundDs != null ? boundDs.getFullName() : null;

         if(dsName == null) {
            throw new PairingException("Table '" + tableName + "' has no bound datasource.");
         }

         // Mirrors editSqlQuery: re-check READ on the datasource already bound to the assembly,
         // rather than trusting whatever permission gate ran when the table was first created.
         if(!dataSourceService.checkPermission(dsName, ResourceAction.READ, user)) {
            throw new PairingException(
               "Access denied: no READ permission on datasource " + dsName);
         }

         XDataSource dataSource = xrepository.getDataSource(dsName);

         if(dataSource == null) {
            throw new PairingException("Data source not found: " + dsName);
         }

         // Work on a scratch clone of the live query -- never assigned to the live assembly
         // until every check below has passed. NOTE (code review, PR #5391): unlike
         // JDBCQuery.clone() (which editSqlQuery relies on and which deep-clones its
         // SQLDefinition too), TabularQuery.clone() only deep-copies typemap/fmtmap/extentmap/
         // cols/variableTable -- every connector-specific property (e.g. RestParameters,
         // additionalParameters) is a shallow Object.clone() copy, initially the SAME object
         // reference the live query's field holds. This is safe here only because every shipped
         // named/custom connector's mutable composite properties follow a "fresh object per
         // getter, replace-the-field-in-the-setter" convention (see
         // FakeNamedConnectorQuery.getParameters()/setParameters(), documented as mirroring the
         // real EndpointJsonQuery) -- the getter never hands back the live shared object, so
         // TabularEndpointBindingSupport/TabularQueryContractSupport mutating what a getter
         // returns can't corrupt the live query. A future connector whose property getter DOES
         // return its own live mutable field would break that assumption and silently mutate the
         // live assembly's query out from under this scratch-first pattern.
         TabularQuery scratchQuery = liveQuery.clone();
         Map<String, PropertyMeta> pmap = TabularUtil.getPropertyMap(scratchQuery.getClass());
         boolean namedConnector = pmap.get("endpoint") != null;
         String target;
         String resolvedSuffix = null;
         String applied = null;

         if(hasQueryParams) {
            TabularQuerySchema schema =
               new TabularSchemaExtractor().extract(scratchQuery, dataSource.getType());
            // queryParams restates the whole query: an optional param it omits goes back to the
            // connector default rather than keeping what an earlier call set on the live query.
            TabularQueryContractSupport.resetOmittedToDefaults(
               scratchQuery, pmap, schema, req.queryParams());
            applied = TabularQueryContractSupport.applyQueryContract(
               scratchQuery, pmap, schema, req.queryParams(), dsName);
            // a default derived from other params (ServerFile's delimiter, detected from the
            // file in fileFolder) is only known once the request's own values are applied.
            TabularQueryContractSupport.resetOmittedDerivedDefaults(
               scratchQuery, pmap, schema, req.queryParams());
            target = dsName;

            if(req.maxRows() != null) {
               scratchQuery.setMaxRows(req.maxRows());
            }

            TabularEndpointBindingSupport.requireRowCapWhenPaged(scratchQuery, null, dsName);
         }
         else if(hasEndpoint) {
            if(!namedConnector) {
               throw new PairingException("'" + dsName + "' has no predefined endpoint " +
                  "catalogue -- use suffix (+ optional customLookups) instead of endpoint.");
            }

            // customEndpt/additionalParameters shape the suffix, so they are written here, before
            // it is read. A request without extraProperties does not manage them (null): the
            // clone keeps the saved ones. A request that carries extraProperties restates them,
            // so one that omits additionalParameters clears the saved ones.
            resolvedSuffix = TabularEndpointBindingSupport.applyEndpointContract(
               scratchQuery, pmap, req.endpoint(), req.parameters(), null, null, null,
               hasExtraProperties ? req.extraProperties() : null, dsName);

            if(req.maxRows() != null) {
               scratchQuery.setMaxRows(req.maxRows());
            }

            TabularEndpointBindingSupport.requireRowCapWhenPaged(
               scratchQuery, req.endpoint(), dsName);

            // Called even when 'lookup' is absent/shorter than before (code review, PR #5391,
            // finding B2): scratchQuery is a clone of the LIVE query, so a stale lookup chain from
            // before this edit is still there unless applyLookupChain's own truncation clears it.
            TabularEndpointBindingSupport.applyLookupChain(scratchQuery, pmap,
               req.lookup() != null ? req.lookup() : List.of(),
               req.lookupExpandArrays(), req.lookupTopLevelOnly(), req.endpoint(), dsName);

            target = req.endpoint();
         }
         else {
            if(namedConnector) {
               throw new PairingException("'" + dsName + "' has a predefined endpoint " +
                  "catalogue -- use endpoint (+ optional lookup) instead of suffix; see " +
                  "list_endpoint_lookups.");
            }

            resolvedSuffix = TabularEndpointBindingSupport.applyCustomSuffix(
               scratchQuery, pmap, req.suffix(), null, dsName);

            if(req.maxRows() != null) {
               scratchQuery.setMaxRows(req.maxRows());
            }

            TabularEndpointBindingSupport.requireRowCapWhenPaged(
               scratchQuery, req.suffix(), dsName);

            // Called even when 'customLookups' is absent/shorter than before (code review, PR
            // #5391, finding B2): scratchQuery is a clone of the LIVE query, and nothing resets a
            // custom lookup chain when suffix changes, so applyCustomLookupChain's own truncation
            // must run to clear whatever the prior edit left behind.
            TabularEndpointBindingSupport.applyCustomLookupChain(scratchQuery, pmap,
               req.customLookups() != null ? req.customLookups() : List.of(), dsName);

            target = req.suffix();
         }

         Map<String, Object> contractExtras = !hasExtraProperties ? null
            : namedConnector && hasEndpoint
               ? TabularEndpointBindingSupport.withoutEndpointSettings(req.extraProperties())
               : req.extraProperties();

         if(contractExtras != null && !contractExtras.isEmpty()) {
            if(contractExtras.containsKey("endpoint") ||
               contractExtras.containsKey("suffix"))
            {
               throw new PairingException("edit_table's extraProperties cannot set 'endpoint' " +
                  "or 'suffix' -- their identity is already established by the endpoint/suffix " +
                  "field on this call.");
            }

            String identityKey = namedConnector ? "endpoint" : "suffix";
            Map<String, Object> contractParams = new java.util.LinkedHashMap<>(contractExtras);
            contractParams.put(identityKey, namedConnector ? req.endpoint() : req.suffix());

            // See addTabularTable: keeps the POST body applyEndpointContract set.
            if(namedConnector && hasEndpoint) {
               contractParams = TabularEndpointBindingSupport.withBoundRequestBody(
                  scratchQuery, pmap, contractParams);
            }

            TabularQuerySchema extraSchema =
               new TabularSchemaExtractor().extract(scratchQuery, dataSource.getType());
            String rawApplied = TabularQueryContractSupport.applyQueryContract(
               scratchQuery, pmap, extraSchema, contractParams, dsName);

            applied = java.util.Arrays.stream(rawApplied.split(", "))
               .filter(entry -> !entry.startsWith(identityKey + "="))
               .collect(java.util.stream.Collectors.joining(", "));

            TabularEndpointBindingSupport.requireRowCapWhenPaged(scratchQuery, target, dsName);

            PropertyMeta suffixProp = pmap.get("suffix");
            Object refreshedSuffix = suffixProp == null ? null : suffixProp.getValue(scratchQuery);
            resolvedSuffix = refreshedSuffix == null ? resolvedSuffix : refreshedSuffix.toString();
         }

         // The clone carries the live query's cached column state: SelectableTabularQuery
         // (ServerFile, OneDrive, ...) caches its ColumnDefinition[] and rebuilds its output
         // columns from that cache alone, so a schema-affecting edit (file, delimiter, header
         // row, encoding, ...) would otherwise keep the stale columns. Reset only after every
         // applyQueryContract call above, since those can re-cache columns through enabledMethods.
         // A caller-supplied 'columns' definition is the explicit new state and is kept.
         // Every edit form restates the request (endpoint, suffix or queryParams), so the previous
         // request's output columns must never reach the probe: a probe that fails or returns no
         // rows leaves them untouched, and they would then pass for a successful reload.
         boolean callerSuppliedColumns =
            containsColumnsKey(req.queryParams()) || containsColumnsKey(req.extraProperties());

         if(scratchQuery instanceof SelectableTabularQuery selectable &&
            !callerSuppliedColumns)
         {
            selectable.setColumns(null);
         }

         scratchQuery.setOutputColumns(null);

         // Detached scratch assembly, never registered via ws.addAssembly -- loadColumnSelection
         // reads/writes only its OWN info/column-selection, so this is a pure, side-effect-free
         // test of the new query against the live connector; the live assembly is untouched if
         // anything below still rejects the edit.
         TabularTableAssembly scratchAssembly = new TabularTableAssembly(ws, tableName);
         TabularTableAssemblyInfo scratchInfo =
            (TabularTableAssemblyInfo) scratchAssembly.getTableInfo();
         scratchInfo.setQuery(scratchQuery);

         // Seed the scratch assembly's own column selection AND aggregate info with clones of the
         // LIVE assembly's (code review, PR #5391, finding B1): loadColumnSelection's expression-
         // column preservation logic reads the ASSEMBLY's prior selection, not the query's, to
         // carry forward renames (rename_column), expression columns (add_expression_column), and
         // per-column visibility. A brand-new scratch assembly's prior selection is empty, so
         // without this seed every such customization would be silently dropped when newColumns
         // is committed onto the live assembly below. Mirrors what the human-driven path
         // (TabularQueryDialogService.setUpTable) already does by calling loadColumnSelection on
         // the LIVE assembly directly; cloned so the scratch assembly still cannot touch live
         // state before the edit is accepted.
         //
         // Aggregate info matters too: loadColumnSelection only preserves a GROUPED expression
         // column when its group's own referenced attributes still exist in the new column set
         // (TabularTableAssembly.loadColumnSelection's aggInfo.containsGroup(ref) branch) --
         // without seeding it, the scratch assembly's aggregate info is the empty default every
         // fresh TabularTableAssembly starts with, so containsGroup() is always false and every
         // expression column (including ones that really are grouped) takes the unconditional
         // "not a group" path, silently skipping that dependency check.
         scratchAssembly.setColumnSelection(liveAssembly.getColumnSelection(false).clone(), false);
         scratchAssembly.setAggregateInfo((AggregateInfo) liveAssembly.getAggregateInfo().clone());
         TabularProbeCause.beginProbe();
         scratchAssembly.loadColumnSelection(probeVariables(rws), true, null);

         ColumnSelection newColumns = scratchAssembly.getColumnSelection(false);
         Object reloadError = scratchQuery.getProperty("wizLoadColumnsError");
         // The seeded live selection can satisfy the emptiness check below even when the reload
         // failed, so a failed reload is detected explicitly rather than committed as stale columns.
         // The output columns were cleared before the probe, so null means it produced none.
         boolean reloadFailed = reloadError != null || scratchQuery.getOutputColumns() == null;

         if(reloadFailed || newColumns == null || newColumns.getAttributeCount() == 0) {
            Object loadError = scratchQuery.getProperty("wizLoadColumnsError");
            TabularProbeCause cause = TabularProbeCause.read(scratchQuery, loadError);
            throw new PairingException(emptyColumnsRefusal(
               scratchQuery, rws, loadError, cause,
               "The request to '" + target + "' of '" + dsName + "' returned no columns",
               (resolvedSuffix == null ? "" : ". URL suffix sent: " + resolvedSuffix) +
               (applied == null || applied.isBlank() ? "" : ". Properties sent: " + applied)));
         }

         // Refuse an edit that drops a column a dependent join/composite table still keys on --
         // mirrors editSqlQuery's assertSqlEditAllowsColumnRemoval. Everything above ran against
         // scratchQuery/scratchAssembly (never attached to ws); nothing has been committed to
         // the live assembly yet.
         assertSqlEditAllowsColumnRemoval(
            ws, liveAssembly, liveAssembly.getColumnSelection(false), newColumns,
            "Editing this table would change the type of",
            breaks -> JoinKeyTypeGuard.tabularRemedy(),
            "Editing table '" + tableName + "'", TABULAR_EDIT_LOSS_REMEDY,
            ColumnLossReport.Scope.TABULAR_EDIT);

         // Commit: only now does the live assembly's own query/columns actually change.
         liveInfo.setQuery(scratchQuery);
         liveAssembly.setColumnSelection(newColumns, false);

         if(req.maxRows() != null) {
            WorksheetEditService.applyAssemblyMaxRows(liveAssembly, req.maxRows());
         }

         InFlightTableRefresh.awaitOrRetry(rws, tableName, InFlightTableRefresh.Policy.JOIN_SAME_DEFINITION, () -> {
            WorksheetEventUtil.refreshColumnSelection(rws, tableName, true);
            return null;
         }, TABLE_WARM_MAX_ATTEMPTS * TABLE_WARM_RETRY_SLEEP_MS,
            (int) Math.max(1, (TABLE_WARM_MAX_ATTEMPTS * TABLE_WARM_RETRY_SLEEP_MS) / 1000),
            RenderNotReadyException.Subject.TABLE, null);

         return null;
      });
   }

   static boolean containsColumnsKey(Map<String, ?> params) {
      return params != null &&
         params.keySet().stream().anyMatch(k -> k != null && "columns".equalsIgnoreCase(k.trim()));
   }

   /**
    * Creates a {@link DefaultNamedGroupAssembly} scoped directly to a datasource/logical-model
    * or physical-table attribute -- exactly what a human produces via the Composer's own "Add
    * Grouping" dialog ("Only For" + "Attribute"), independent of any worksheet table. See
    * {@code GroupingAssemblyDialogService#setGroupingAssemblyDialogProperties} for the
    * human-driven equivalent this mirrors, and {@link #addLogicalModelTable}/{@link
    * #addBoundTable} for the permission-check and metadata-lookup patterns reused here.
    *
    * <p>This is a different, orthogonal mode from the {@code table}+{@code column} attached
    * grouping in {@code WorksheetEditService.Editor#addNamedGroup}: that mode intentionally
    * records {@code attachedSource} as the worksheet table's own name -- a convention {@code
    * CalcTableService}/{@code FieldRefFactory} rely on to resolve a chart/table/crosstab/
    * calc-table's {@code field.namedGroup} binding. A grouping created here is attached to the
    * datasource/model attribute instead; {@code WorksheetNamedGroupMatcher} resolves it at
    * binding time by walking the viewsheet's mirror table down to the worksheet table's own
    * {@code SourceInfo} (and, for a logical model, the same entity). A data-type-only grouping
    * is not bindable to a column unless it is made a predefined group.</p>
    */
   private void addDatasourceScopedNamedGroup(String sessionToken, EditRequest req, Principal user)
      throws Exception
   {
      String name = req.name();

      // Same unescaped-CDATA write path as WorksheetEditService.Editor.placeAssembly/
      // renameTable/addJoin/duplicateAssembly/renameVariable/createVariable -- see
      // requireStorableName's javadoc. Checked up front, before the permission checks and
      // datasource/logical-model metadata lookups below, so a doomed name fails fast.
      WorksheetEditService.Editor.requireStorableName(name, "A named group name");

      NamedGroupAttachment attachment = resolveNamedGroupAttachment(req, user);
      SourceInfo sinfo = attachment.source();
      DataRef ref = attachment.ref();

      String conditionType = ref.getDataType() != null ? ref.getDataType() : XSchema.STRING;
      List<WorksheetMutationSupport.GroupMapping> mappings = req.groupMappings();
      boolean groupOthers = req.groupOthers() != null && req.groupOthers();

      editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();

         NamedGroupInfo ngi = new NamedGroupInfo();
         ngi.setOthers(groupOthers ? XConstants.GROUP_OTHERS : XConstants.LEAVE_OTHERS);

         if(mappings != null) {
            for(WorksheetMutationSupport.GroupMapping m : mappings) {
               ngi.setGroupCondition(m.name(),
                  WorksheetMutationSupport.buildGroupConditionList(conditionType, ref, m, ws));
            }
         }

         DefaultNamedGroupAssembly assembly = new DefaultNamedGroupAssembly(ws, name);
         assembly.setNamedGroupInfo(ngi);
         assembly.setAttachedType(AttachedAssembly.COLUMN_ATTACHED);
         assembly.setAttachedSource(sinfo);
         assembly.setAttachedAttribute(ref);

         WorksheetEditService.Editor.requireNoNameCollision(assembly, ws);
         positionBelowExisting(ws, assembly);
         ws.addAssembly(assembly);
         return null;
      });
   }

   /**
    * Retargets an EXISTING named group assembly's attachment in place to a datasource/
    * logical-model or physical-table path, mirroring {@link #addDatasourceScopedNamedGroup} but
    * for {@code edit_named_group} instead of {@code add_named_group} -- reuses the same
    * permission-check/metadata-lookup resolution via {@link #resolveNamedGroupAttachment}.
    *
    * <p>Before writing the new attachment, refuses loud
    * ({@link WorksheetMutationSupport#findNamedGroupRetargetConflict}) if any worksheet-side
    * {@link GroupRef} already referencing this group would silently stop resolving against it --
    * see {@code WorksheetEditService.Editor#editNamedGroup}'s own type-retarget path for the same
    * guard applied to the standalone/{@code DATA_TYPE_ATTACHED} mode.</p>
    */
   private void editDatasourceScopedNamedGroup(String sessionToken, EditRequest req, Principal user)
      throws Exception
   {
      String name = req.name();
      NamedGroupAttachment attachment = resolveNamedGroupAttachment(req, user);
      SourceInfo sinfo = attachment.source();
      DataRef ref = attachment.ref();
      String conditionType = ref.getDataType() != null ? ref.getDataType() : XSchema.STRING;
      List<WorksheetMutationSupport.GroupMapping> mappings = req.groupMappings();
      boolean groupOthers = req.groupOthers() != null && req.groupOthers();

      editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         Assembly a = ws.getAssembly(name);
         WorksheetEditService.Editor.refuseMirrorOrHiddenCopy(
            a, name, "Edit the source worksheet, or delete the mirror with delete_table.");

         if(!(a instanceof DefaultNamedGroupAssembly nga)) {
            throw new PairingException("Named group assembly not found: " + name);
         }

         WorksheetMutationSupport.NamedGroupRetargetConflict conflict =
            WorksheetMutationSupport.findNamedGroupRetargetConflict(
               ws, name, AttachedAssembly.COLUMN_ATTACHED, sinfo, ref, null);

         if(conflict != null) {
            throw new PairingException(
               "Cannot retarget \"" + name + "\" to " + sinfo.getSource() + "." +
               ref.getAttribute() + ": column \"" + conflict.column() + "\" of table \"" +
               conflict.table() + "\" groups by \"" + name + "\" (set_group_aggregate's " +
               "namedGroup) and does not resolve to that source. Retargeting would silently drop " +
               "that grouping with no error. Remove or update that group-by first, or use " +
               "delete_named_group if nothing should reference it after this change.");
         }

         NamedGroupInfo ngi = new NamedGroupInfo();
         ngi.setOthers(groupOthers ? XConstants.GROUP_OTHERS : XConstants.LEAVE_OTHERS);

         if(mappings != null) {
            for(WorksheetMutationSupport.GroupMapping m : mappings) {
               ngi.setGroupCondition(m.name(),
                  WorksheetMutationSupport.buildGroupConditionList(conditionType, ref, m, ws));
            }
         }

         nga.setNamedGroupInfo(ngi);
         nga.setAttachedType(AttachedAssembly.COLUMN_ATTACHED);
         nga.setAttachedSource(sinfo);
         nga.setAttachedAttribute(ref);
         // a previous type-attached mode leaves its data type behind; clear it as the native
         // grouping dialog does on every retarget
         nga.setAttachedDataType(null);

         for(Assembly assembly : ws.getAssemblies()) {
            if(!(assembly instanceof TableAssembly table)) {
               continue;
            }

            AggregateInfo ainfo = table.getAggregateInfo();

            if(ainfo == null) {
               continue;
            }

            for(GroupRef group : ainfo.getGroups()) {
               if(name.equals(group.getNamedGroupAssembly())) {
                  group.update(ws);
               }
            }
         }

         return null;
      });
   }

   /** Resolved attachment (source + column) for a datasource-scoped named group. */
   private record NamedGroupAttachment(SourceInfo source, DataRef ref) {}

   /**
    * Resolves {@code req}'s {@code datasource}/{@code logicalModel}/{@code sourceTable}/
    * {@code attribute} (+ optional {@code schema}/{@code catalog}) fields into a
    * {@link SourceInfo} + {@link DataRef} attachment, exactly like a human's "Add Grouping"
    * dialog pick -- shared by {@link #addDatasourceScopedNamedGroup} (new assembly) and
    * {@link #editDatasourceScopedNamedGroup} (retarget an existing one). See
    * {@link #addLogicalModelTable}/{@link #addBoundTable} for the permission-check and
    * metadata-lookup patterns reused here.
    */
   private NamedGroupAttachment resolveNamedGroupAttachment(EditRequest req, Principal user)
      throws Exception
   {
      String datasourceName = req.datasource();
      String logicalModelName = req.logicalModel();
      String sourceTableName = req.sourceTable();
      String attributeName = req.attribute();

      SourceInfo sinfo;
      DataRef ref;

      if(logicalModelName != null && !logicalModelName.isBlank()) {
         // Mirrors addLogicalModelTable's permission checks and XLogicalModel/XEntity lookup.
         if(!dataSourceService.checkPermission(datasourceName, ResourceAction.READ, user)) {
            throw new PairingException(
               "Access denied: no READ permission on datasource " + datasourceName);
         }

         XDataModel dataModel = dataSourceService.getDataModel(datasourceName);

         if(dataModel == null) {
            throw new PairingException("No data model found for datasource: " + datasourceName);
         }

         XLogicalModel lm = dataModel.getLogicalModel(logicalModelName);

         if(lm == null) {
            throw new PairingException("Logical model not found: " + logicalModelName
               + " (datasource=" + datasourceName + ")");
         }

         AssetEntry modelEntry = new AssetEntry(AssetRepository.QUERY_SCOPE,
            AssetEntry.Type.LOGIC_MODEL, datasourceName + "/" + logicalModelName, null);
         modelEntry = dataSourceService.getModelAssetEntry(modelEntry);

         if(modelEntry == null ||
            !dataSourceService.checkPermission(modelEntry, ResourceAction.READ, user))
         {
            throw new PairingException("Access denied: no READ permission on logical model "
               + logicalModelName + " (datasource=" + datasourceName + ")");
         }

         XEntity entity = lm.getEntity(sourceTableName);

         if(entity == null) {
            throw new PairingException("Entity not found: " + sourceTableName
               + " (logicalModel=" + logicalModelName + ", datasource=" + datasourceName + ")");
         }

         XAttribute attr = entity.getAttribute(attributeName);

         if(attr == null) {
            throw new PairingException("Attribute not found: " + attributeName
               + " (entity=" + sourceTableName + ", logicalModel=" + logicalModelName + ")");
         }

         sinfo = new SourceInfo(SourceInfo.MODEL, datasourceName, logicalModelName);
         AttributeRef attributeRef = new AttributeRef(sourceTableName, attr.getName());
         ColumnRef cref = new ColumnRef(attributeRef);

         if(attr.getDataType() != null) {
            cref.setDataType(attr.getDataType());
         }

         ref = cref;
      }
      else {
         // Mirrors addBoundTable's permission checks and JDBC metadata lookup.
         if(!securityEngine.checkPermission(user, ResourceType.PHYSICAL_TABLE, "*", ResourceAction.ACCESS)) {
            throw WizPermissionDeniedException.physicalTableDenied();
         }

         if(!dataSourceService.checkPermission(datasourceName, ResourceAction.READ, user)) {
            throw new PairingException(
               "Access denied: no READ permission on datasource " + datasourceName);
         }

         JDBCDataSource jdbcDs = metadataApiService.getJDBCDatasource(datasourceName);
         XNode tableMetaData = metadataApiService.getTableMetaData(
            jdbcDs, req.catalog(), req.schema(), sourceTableName);

         if(tableMetaData == null) {
            throw new PairingException("Table not found: " + sourceTableName +
               " (datasource=" + datasourceName +
               ", schema=" + req.schema() +
               ", catalog=" + req.catalog() + ")");
         }

         String qname = inetsoft.uql.jdbc.util.SQLTypes.getSQLTypes(jdbcDs)
            .getQualifiedName(tableMetaData, jdbcDs);
         String tableType = (String) tableMetaData.getAttribute("type");

         inetsoft.web.wiz.model.DatabaseTableMeta tableMeta =
            metadataApiService.getTableDetails(datasourceName, sourceTableName,
               req.catalog(), req.schema(), user);

         inetsoft.web.wiz.model.DatabaseTableMeta.ColumnMeta colMeta = null;

         for(inetsoft.web.wiz.model.DatabaseTableMeta.ColumnMeta cm : tableMeta.getColumns()) {
            if(attributeName.equals(cm.getName())) {
               colMeta = cm;
               break;
            }
         }

         if(colMeta == null) {
            throw new PairingException("Column not found: " + attributeName +
               " (table=" + sourceTableName + ", datasource=" + datasourceName + ")");
         }

         SourceInfo physSinfo = new SourceInfo(SourceInfo.PHYSICAL_TABLE, datasourceName, qname);
         physSinfo.setProperty(SourceInfo.SCHEMA, req.schema());
         physSinfo.setProperty(SourceInfo.CATALOG, req.catalog());
         physSinfo.setProperty(SourceInfo.TABLE_TYPE, tableType);
         sinfo = physSinfo;

         AttributeRef attributeRef = new AttributeRef(null, colMeta.getName());
         ColumnRef cref = new ColumnRef(attributeRef);

         if(colMeta.getType() != null) {
            cref.setDataType(colMeta.getType());
         }

         ref = cref;
      }

      return new NamedGroupAttachment(sinfo, ref);
   }

   /**
    * Positions a newly-created assembly below every existing one on the canvas, left-aligned at
    * the same column every other agent-created assembly starts at. Shared by every {@code add_*}
    * op that builds its own assembly directly (rather than going through {@code Editor}, which
    * has its own {@code placeAssembly}): {@link #addBoundTable}, {@link #addLogicalModelTable},
    * {@link #addDatasourceScopedNamedGroup}, and {@code addSqlQuery}.
    */
   private static void positionBelowExisting(Worksheet ws, AbstractWSAssembly assembly) {
      int maxY = 0;

      for(Assembly a : ws.getAssemblies()) {
         if(!(a instanceof AbstractWSAssembly wa)) {
            continue;
         }

         Point p = wa.getPixelOffset();
         Dimension d = wa.getPixelSize();

         if(p != null && d != null) {
            maxY = Math.max(maxY, p.y + d.height);
         }
      }

      assembly.setPixelOffset(new Point(25, maxY + 40));
   }

   /**
    * Return up to {@code limit} data rows from the named table in the live worksheet,
    * starting after the first {@code offset} rows.
    *
    * @param sessionToken the token obtained at join time
    * @param table        the table assembly name to query
    * @param offset       number of leading data rows to skip; 0-based, defaults to 0
    * @param limit        maximum rows to return (capped at 200; defaults to 50)
    * @param user         the authenticated agent principal
    * @return the preview rows (each keyed by column name) plus any warning raised while
    *         producing them — notably, the organization's column-count limit silently
    *         dropping trailing columns from a wide result, or (WBS-059) a condition bound to a
    *         declared-but-session-value-less variable having been silently dropped from this
    *         query entirely
    * @throws PairingException if the session is invalid/expired, the sandbox is absent,
    *                          or the query fails
    */
   @GetMapping("/api/wiz/v1/agent/worksheet/{sessionToken}/preview")
   public WorksheetPreviewService.PreviewResult preview(
      @PathVariable String sessionToken,
      @RequestParam String table,
      @RequestParam(defaultValue = "0") int offset,
      @RequestParam(defaultValue = "50") int limit,
      Principal user)
      throws PairingException
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);
      RuntimeWorksheet rws = editService.resolve(sessionToken, user);
      WorksheetPreviewService.PreviewResult result =
         previewService.preview(rws, table, offset, Math.min(limit, 200));

      List<String> droppedConditionWarnings = detectDroppedConditionWarnings(rws, table);

      if(droppedConditionWarnings.isEmpty()) {
         return result;
      }

      List<String> warnings = new ArrayList<>(result.warnings());
      warnings.addAll(droppedConditionWarnings);
      return new WorksheetPreviewService.PreviewResult(
         result.rows(), warnings, result.columnLimit(), result.rowLimit());
   }

   /**
    * Warns when the previewed table's own query references a variable that IS declared (a
    * {@link DefaultVariableAssembly} exists) but has no explicit session value yet -- i.e. one of
    * {@link #detectVariablesNeedingSessionValue}'s names. Live-JVM-debugger-confirmed mechanism
    * (WBS-059): {@code JDBCHandler.execute}'s call into {@code XUtil.validateConditions} /
    * {@code removeNoParamConditions} deliberately calls {@code usql.setWhere(null)} -- the
    * condition using that variable is silently dropped from the query entirely, not merely left
    * unfiltered -- whenever the variable resolves to a null parameter. That is intentional,
    * shared product behavior (the same convention as an interactive BI filter showing everything
    * when nothing is selected) and is not changed here; this only surfaces, after the fact, that
    * it happened for this specific preview, so the result isn't mistaken for a genuinely-filtered
    * answer. Best-effort: any failure computing this signal (e.g. the table not resolving to a
    * {@link TableAssembly}) is treated as "nothing to warn about" rather than failing the whole
    * preview, since the preview's own rows were already successfully produced by the time this
    * runs.
    */
   private List<String> detectDroppedConditionWarnings(RuntimeWorksheet rws, String tableName) {
      try {
         Worksheet ws = rws.getWorksheet();
         Assembly assembly = ws.getAssembly(tableName);

         if(!(assembly instanceof TableAssembly table)) {
            return List.of();
         }

         UserVariable[] tableVars = table.getAllVariables();

         if(tableVars == null || tableVars.length == 0) {
            return List.of();
         }

         Set<String> tableVarNames = new LinkedHashSet<>();

         for(UserVariable var : tableVars) {
            if(var != null && var.getName() != null) {
               tableVarNames.add(var.getName());
            }
         }

         List<String> affected = new ArrayList<>();

         for(String name : detectVariablesNeedingSessionValue(rws)) {
            if(tableVarNames.contains(name)) {
               affected.add(name);
            }
         }

         if(affected.isEmpty()) {
            return List.of();
         }

         boolean plural = affected.size() > 1;

         return List.of(
            "Variable" + (plural ? "s " : " ") + String.join(", ", affected)
            + (plural ? " have" : " has") + " no session value yet, so the condition"
            + (plural ? "s" : "") + " referencing " + (plural ? "them" : "it")
            + " " + (plural ? "were" : "was") + " dropped from this query entirely (not applied) "
            + "-- these rows are NOT filtered by " + (plural ? "these variables" : "this variable")
            + ". Call set_variable_values first if you want the filter applied.");
      }
      catch(RuntimeException e) {
         return List.of();
      }
   }

   /**
    * Exports a single worksheet table's full data as a downloadable CSV file, streamed directly
    * to {@code response} (same direct-servlet-write pattern
    * {@link inetsoft.web.wiz.viewsheet.ViewsheetAssemblyAgentController#export} uses). Unlike
    * {@link #preview}, which is capped at 200 rows for verifying a query before saving, this
    * exports every row (up to the server's row cap).
    *
    * <p>Resolves the table against THIS session's live {@link RuntimeWorksheet} -- via
    * {@link RawDataService#writeLiveWorksheetTableCsvStream} -- so the export reflects the
    * table's CURRENT state, including any unsaved edits made in this session, rather than
    * {@code RawDataController}'s existing worksheet-export endpoint, which resolves a persisted
    * asset by identifier and would silently return a stale copy of any worksheet edited (or
    * never saved at all) since its last save.
    *
    * <p>Deliberately does not carry over
    * {@link inetsoft.web.wiz.viewsheet.ViewsheetAssemblyAgentController#export}'s extra
    * {@code VIEWSHEET_TOOLBAR_ACTION}/{@code "Export"} permission check -- there is no
    * worksheet-side equivalent permission primitive to reuse (grepping the codebase for a
    * {@code WORKSHEET_TOOLBAR_ACTION} resource type turns up nothing); this endpoint instead
    * inherits the same {@link #requireWholeSheetSession}/{@code editService.resolve} auth/scope
    * gate every other worksheet-agent endpoint (including {@link #preview}) already uses.
    *
    * @param sessionToken the token obtained at join time
    * @param table        the table assembly name to export
    * @param user         the authenticated agent principal
    * @throws PairingException if the session is invalid/expired or the sandbox is absent
    */
   @GetMapping("/api/wiz/v1/agent/worksheet/{sessionToken}/export")
   public void exportTable(@PathVariable String sessionToken, @RequestParam String table,
                           Principal user, HttpServletResponse response)
      throws Exception
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);
      RuntimeWorksheet rws = editService.resolve(sessionToken, user);
      response.setContentType("text/csv");
      response.setHeader("Content-Disposition",
         ContentDisposition.attachment().filename(table + ".csv").build().toString());
      try {
         rawDataService.writeLiveWorksheetTableCsvStream(
            rws, table, response.getOutputStream(), warnings -> {
               String header = ExportCellCapScanner.toHeaderValue(warnings);

               if(header != null) {
                  response.setHeader(ExportCellCapScanner.WARNINGS_HEADER, header);
               }
            });
      }
      catch(Exception e) {
         // an unhandled RuntimeException is a bare 500 with no body; report the cause instead
         if(response.isCommitted()) {
            throw e;
         }

         response.reset();
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
      }
   }

   /**
    * List the available date ranges (built-in {@link inetsoft.uql.util.DateCondition} names plus
    * any visible {@link inetsoft.uql.erm.DateRangeAssembly} defined on this worksheet) for
    * populating a worksheet-scoped condition editor's date-range dropdown.
    *
    * @param sessionToken the token obtained at join time
    * @param user         the authenticated agent principal
    * @return a {@code BrowseDataModel}-shaped object with both built-in and custom date range names
    * @throws PairingException if the session is invalid/expired or the runtime is not found
    */
   @GetMapping("/api/wiz/v1/agent/worksheet/{sessionToken}/condition/date-ranges")
   public Object conditionDateRanges(@PathVariable String sessionToken, Principal user)
      throws Exception
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);
      WorksheetEditService.ResolvedSession resolved =
         editService.resolveWithSession(sessionToken, user);
      return dialogServiceProxy.getDateRanges(resolved.runtimeId(), user);
   }

   /**
    * List the saved assets (viewsheets, other worksheets) that currently depend on the
    * connected worksheet -- i.e. would need attention or would break if it were removed or
    * structurally changed.
    *
    * <p>Answers "who else uses this worksheet" from the canonical reverse-dependency index
    * ({@link inetsoft.uql.asset.sync.DependencyTool#getDependencies}, the same index-backed
    * lookup used by {@code RepositoryObjectService.checkAssetEntryDependencies} and
    * {@code DependencyTransformer}) rather than from whatever the caller was told, and rather
    * than the legacy per-sheet {@link AssetRepository#getSheetDependencies} scan. It only
    * reports OTHER saved assets that reference this one -- not the tables/joins/columns inside
    * this worksheet itself.
    *
    * <p>An unsaved (temporary-scope) worksheet always reports no dependents: nothing can
    * point at an asset that was never saved, so {@code saved} is {@code false} and
    * {@code dependents} is empty rather than the call failing.
    *
    * @param sessionToken the token obtained at join time
    * @param user         the authenticated agent principal
    * @return whether the worksheet is saved, its path when it is, and every dependent
    *         asset's path and type
    * @throws PairingException if the session is invalid/expired or the runtime is not found
    */
   @GetMapping("/api/wiz/v1/agent/worksheet/{sessionToken}/dependents")
   public Map<String, Object> dependents(@PathVariable String sessionToken, Principal user)
      throws Exception
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);
      RuntimeWorksheet rws = editService.resolve(sessionToken, user);
      AssetEntry entry = rws.getEntry();

      Map<String, Object> result = new LinkedHashMap<>();

      if(entry == null || entry.getScope() == AssetRepository.TEMPORARY_SCOPE) {
         result.put("saved", false);
         result.put("dependents", List.of());
         result.put("summary",
            "This worksheet has never been saved, so nothing else can depend on it.");
         return result;
      }

      result.put("saved", true);
      result.put("path", entry.getPath());

      List<AssetObject> rawDeps = DependencyTool.getDependencies(entry.toIdentifier());
      AssetEntry[] deps = rawDeps.stream()
         .filter(AssetEntry.class::isInstance)
         .map(AssetEntry.class::cast)
         .toArray(AssetEntry[]::new);

      List<Map<String, Object>> dependents = new ArrayList<>();
      StringBuilder paths = new StringBuilder();

      for(AssetEntry dep : deps) {
         Map<String, Object> d = new LinkedHashMap<>();
         d.put("path", dep.getPath());
         d.put("type", dep.getType().name().toLowerCase());
         dependents.add(d);

         if(paths.length() > 0) {
            paths.append(", ");
         }

         paths.append(dep.getPath());
      }

      result.put("dependents", dependents);
      result.put("summary", dependents.isEmpty()
         ? "No saved asset currently depends on this worksheet."
         : dependents.size() + " saved asset(s) depend on this worksheet: " + paths);

      return result;
   }

   /**
    * Request body for the save endpoint.
    *
    * @param name  optional name/path to save the worksheet as (e.g. {@code "agent_ws_1"} or
    *              {@code "My Folder/agent_ws_1"}).  Required when the worksheet is untitled
    *              (i.e. has not been saved before).  When omitted the worksheet is saved in-place.
    * @param scope     optional scope — {@code "global"} (default) for the shared repository,
    *                  {@code "user"} for the user's private folder.
    * @param confirmed L2-Group10: {@code true} to proceed when {@code name} collides with an
    *                  asset that already exists (mirrors
    *                  {@code SaveWorksheetDialogService.process(..., boolean confirmed)}'s
    *                  Save-As "already exists, overwrite?" confirmation). {@code null}/
    *                  {@code false} (the default) refuses the save instead of silently
    *                  overwriting the existing asset.
    */
   public record SaveRequest(String name, String scope, Boolean confirmed) {
      /** Compatibility constructor for callers built before {@code confirmed} was added. */
      public SaveRequest(String name, String scope) {
         this(name, scope, null);
      }
   }

   /**
    * Bug #81366: names of the worksheets and viewsheets whose materialized views are built on
    * {@code entry} (the same lookup the Composer's in-place Save uses), or "" when none.
    */
   private static String mvDependentsMessage(AssetEntry entry) {
      MVManager mvManager = MVManager.getManager();
      StringBuilder sb = new StringBuilder();

      for(String path : mvManager.findSheets(entry, true)) {
         sb.append("   Worksheet: ").append(path).append('\n');
      }

      for(String path : mvManager.findSheets(entry, false)) {
         sb.append("   Viewsheet: ").append(path).append('\n');
      }

      return sb.toString();
   }

   /**
    * Persist the current in-memory worksheet state back to the asset repository.
    *
    * <p>When {@code body.name()} is provided (or the worksheet is still in temporary scope)
    * a new {@link AssetEntry} is created from the supplied name and scope (defaults to
    * {@code GLOBAL_SCOPE}) and the worksheet is saved under that path ("Save As" semantics).
    * The session entry is updated so that subsequent plain saves work without repeating
    * the name.</p>
    *
    * @param sessionToken the token obtained at join time
    * @param body         optional name for save-as
    * @param user         the authenticated agent principal
    * @throws PairingException if the session is invalid/expired, the runtime is not found,
    *                          or the worksheet is untitled and no name was supplied
    */
   @PostMapping("/api/wiz/v1/agent/worksheet/{sessionToken}/save")
   public Map<String, Object> save(@PathVariable String sessionToken,
                                   @RequestBody SaveRequest body,
                                   Principal user) throws PairingException
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);
      WorksheetEditService.ResolvedSession resolved =
         editService.resolveWithSession(sessionToken, user);
      RuntimeWorksheet rws = resolved.rws();
      String runtimeId = resolved.runtimeId();
      AssetEntry oldEntry = rws.getEntry();
      AssetEntry entry = oldEntry;

      // L2-Group10: SaveWorksheetDialogService.process()/process0() both strip control
      // characters via SUtil.removeControlChars(name) before using it -- this agent path only
      // trimmed surrounding whitespace, so an embedded control character (e.g. a literal tab)
      // passed straight through into the saved asset's name.
      String name = body.name() != null ? SUtil.removeControlChars(body.name().trim()) : null;

      WizUtil.requireNoCaret(name, "name");

      // Bug #78593: a leading, trailing or doubled '/' leaves an empty folder/entry name, which
      // setWorksheet() rejects with "Invalid entry found: " and nothing after the colon.
      // "Folder/Name" stays legal.
      if(name != null && (name.startsWith("/") || name.endsWith("/") || name.contains("//"))) {
         throw new PairingException(
            "'name' must not start or end with '/' or contain '//' (empty folder name); " +
            "use \"Folder/Name\" for a nested path.");
      }

      if(entry.getScope() == AssetRepository.TEMPORARY_SCOPE) {
         if(name == null || name.isEmpty()) {
            throw new PairingException(
               "Worksheet is unsaved — provide a 'name' to save it (e.g. \"agent_ws_1\").");
         }
      }

      // Bug #83025: a data source (or other dependency) was moved/renamed while this runtime was
      // open. The server already rewrote the STORED worksheet and only parked the rename on the
      // runtime, which still names the old path. Writing it (in place or as a copy) would put the
      // stale path over the migrated copy, and renameDep() cannot fix that here: the runtime has
      // no in-place reload, so it would stay stale and a second save would corrupt storage again.
      if(worksheetService.needRenameDep(runtimeId)) {
         throw new PairingException(
            "Cannot save worksheet '" + oldEntry.getPath() + "': something it depends on (for " +
            "example a moved or renamed data source) was renamed after it was opened, so this " +
            "open copy still refers to the old name and saving it would break the stored " +
            "worksheet. Do not save. Ask the user to close this worksheet's tab in the " +
            "Composer (or give you a new pairing code), then open it again from storage; " +
            "unsaved edits in it are lost and must be redone.");
      }

      boolean wasTemporary = oldEntry.getScope() == AssetRepository.TEMPORARY_SCOPE;

      // A Save-As (a name given for a worksheet that already had a saved entry, as opposed to a
      // first save out of TEMPORARY_SCOPE) only ever moves this session's own RuntimeWorksheet
      // entry pointer -- nothing here updates a connected viewsheet's Viewsheet.baseEntry, so the
      // viewsheet silently keeps pointing at the pre-Save-As asset (Bug PVA-003). There is no
      // in-place fix for that without a repoint tool, so at minimum, warn. Classified below, once
      // the target entry is built.
      boolean isSaveAs = false;
      List<String> affectedViewsheets = List.of();

      boolean isDuplicatedEntry = false;

      if(name != null && !name.isEmpty()) {
         IdentityID uname = IdentityID.getIdentityIDFromKey(user.getName());
         int assetScope = WizUtil.resolveAssetScope(body.scope());
         IdentityID owner = assetScope == AssetRepository.USER_SCOPE ? uname : null;
         entry = new AssetEntry(assetScope, AssetEntry.Type.WORKSHEET, name,
                                owner, uname.orgID);
         // Bug #76482: the session's own entry (same path, scope, owner and org), not a copy
         boolean sameEntry = entry.equals(oldEntry);

         // L2-Group10: SaveWorksheetDialogService.process0() refuses (pending confirmation)
         // when the target entry already exists in the repository -- this agent path never
         // called the equivalent check, so a second save_worksheet({name:"X"}) silently
         // overwrote whatever "X" already held with no signal anything collided.
         try {
            isDuplicatedEntry =
               worksheetService.isDuplicatedEntry(worksheetService.getAssetRepository(), entry);

            if(isDuplicatedEntry && !Boolean.TRUE.equals(body.confirmed())) {
               throw new PairingException(sameEntry
                  ? "'" + name + "' is this worksheet's own location. Call save_worksheet() " +
                    "with no name to save it in place."
                  : "'" + name + "' already exists. Pass confirmed:true to overwrite it, or " +
                    "choose a different name.");
            }
         }
         catch(PairingException e) {
            throw e;
         }
         catch(Exception e) {
            throw new PairingException("Failed to check for a duplicate name: " + e.getMessage(), e);
         }

         // Bug #76482: a name that resolves to this session's own entry (same path, scope, owner
         // and org) creates no copy -- it is a plain in-place save, so keep the session's entry
         // and let the reset/cascade below run. This deliberately diverges from the Composer UI,
         // whose Save-As dialog refuses an opened asset ("Cannot overwrite an opened asset.",
         // SaveWorksheetDialogService.process0()): with confirmed:true the intent is unambiguous.
         if(sameEntry) {
            entry = oldEntry;
         }
         else if(!wasTemporary) {
            isSaveAs = true;
            // captured before setWorksheet()/rws.setEntry() below move the session to the copy
            affectedViewsheets = connectedViewsheetIds(connectedViewsheets(oldEntry, user));
         }
      }

      if(!(user instanceof XPrincipal xp)) {
         throw new PairingException("Cannot save: agent principal is not an XPrincipal (" +
                                    user.getClass().getName() + ")");
      }

      // Bug #83314: the Composer UI writes a Modification History row for a save
      // (SaveWorksheetService / SaveWorksheetDialogService); the agent path wrote none. A save to
      // a different entry (first save, Save As) is a create, a save of the session's own entry an
      // edit. Refusals before this point and the MV confirmation prompt write no row.
      ActionRecord actionRecord = new ActionRecord(
         SUtil.getUserName(user),
         entry != oldEntry ? ActionRecord.ACTION_NAME_CREATE : ActionRecord.ACTION_NAME_EDIT,
         entry.getDescription(), AssetEventUtil.getObjectType(entry),
         new Timestamp(System.currentTimeMillis()), ActionRecord.ACTION_STATUS_FAILURE, null);
      boolean audited = true;

      try {
         try {
            // Bug #79530: the engine's own WRITE checks are approved for a wiz principal; verify
            // the user's real write permission before anything is written.
            WizUtil.requireSaveWritePermission(worksheetService.getAssetRepository(), entry, xp,
                                               "worksheet");
         }
         catch(PairingException e) {
            actionRecord.setActionError(e.getMessage());
            throw e;
         }

         // Bug #81366: the Composer's in-place Save (SaveWorksheetService.checkMVMessage) refuses
         // to save until the user confirms that materialized views built on this worksheet may
         // need regenerating; this agent path never asked. Placed after the duplicate-name check
         // so a single confirmed:true clears both.
         if(!isSaveAs && !wasTemporary && !Boolean.TRUE.equals(body.confirmed())) {
            String mvMessage = mvDependentsMessage(entry);

            if(!mvMessage.isEmpty()) {
               audited = false;
               throw new PairingException(
                  "Saving worksheet '" + entry.getPath() + "' may leave materialized views out " +
                  "of date; an administrator may need to generate a new materialized view for " +
                  "the following assets:\n" + mvMessage + "\nShow this warning and the " +
                  "dependent assets to the user, and only if the user agrees to save anyway, " +
                  "call save_worksheet again with confirmed:true.");
            }
         }

         // Bug #79733: WorksheetInfo is not serialized; the repository keeps alias/description
         // only on the AssetEntry handed to setWorksheet(), so carry the session's values over.
         copyInfoToEntry(rws.getWorksheet().getWorksheetInfo(), oldEntry, entry);

         try {
            worksheetService.setWorksheet(rws.getWorksheet(), entry, xp, true, true);
            actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_SUCCESS);
            rws.setEntry(entry);
            rws.setEditable(true);
            rws.setSavePoint(rws.getCurrent());
            broadcast.broadcastSave(rws, runtimeId, user);
         }
         catch(Exception e) {
            if(!ActionRecord.ACTION_STATUS_SUCCESS.equals(actionRecord.getActionStatus())) {
               actionRecord.setActionError(e.getMessage());
            }

            throw new PairingException("Failed to save worksheet: " + e.getMessage(), e);
         }
      }
      finally {
         if(audited) {
            try {
               Audit.getInstance().auditAction(actionRecord, user);
            }
            catch(Exception e) {
               LOG.warn("Failed to audit worksheet save", e);
            }
         }
      }

      Map<String, Object> result = new LinkedHashMap<>();
      result.put("ok", true);

      // Only applies to a plain save-in-place: a Save-As writes under a brand-new entry no
      // viewsheet points at yet (see the PVA-003 warning above for that case). A first save out
      // of TEMPORARY_SCOPE is usually a brand-new entry nothing could have been pointing at
      // before too -- EXCEPT when its target name collides with (and, via confirmed:true,
      // overwrites) an asset that is already a connected viewsheet's base entry (bug VBM-005):
      // isDuplicatedEntry is exactly that collision signal, already computed above. Still skip
      // the scan for a genuinely new name (isDuplicatedEntry stays false, cheaply).
      if(!isSaveAs && (!wasTemporary || isDuplicatedEntry)) {
         // Bug PVA-011: the Composer UI's own Save button runs a "Dependencies Changed" cascade
         // after every in-place save (SaveWorksheetService.saveWorksheet(), lines 84-90) that
         // rewrites any already-saved dependent asset's (e.g. a viewsheet's) stored binding to
         // match a renamed table/column. There is no human present in an MCP session to answer
         // that dialog, so default to "yes, update" unconditionally. This only rewrites the
         // STORED dependents: an already-open runtime keeps its in-memory binding, and
         // resetRuntime() never re-reads the viewsheet from storage (Bug #78662), so the loop below reloads
         // clean
         // saved runtimes from storage and reports the rest as stale.
         RenameDependencyInfo dinfo = DependencyTransformer.createRenameInfo(rws);

         if(!dinfo.getDependencyMap().isEmpty()) {
            // Synchronous (waitDone=true), unlike SaveWorksheetService's fire-and-forget call: this
            // tool's callers immediately chain get_binding/list_bindable_fields, and this area has
            // already produced a propagation-lag bug class (PVA-008/PVA-009) from returning success
            // before an async cluster task actually lands.
            renameTransformHandler.addTransformTask(dinfo, true);
            result.put("dependenciesUpdated", true);
            result.put("message",
                       "Worksheet saved; renamed column(s)/table(s) propagated to dependent asset(s).");
         }

         // Bug PVA-002: a connected viewsheet's bindable-fields view (list_bindable_fields) is
         // served from a lazy wall-clock Worksheet.getLastModified() comparison
         // (BindableFieldsService.list() / CubeTreeModelBuilder), re-checked only on the next read
         // -- nothing here previously told a live viewsheet its base worksheet just changed. Reset
         // every connected runtime synchronously so the next read is never stale, instead of
         // leaving it to notice on its own.
         //
         // NOTE: does NOT address PVA-009 (set_table_source/set_chart_source's "Available" guard)
         // -- per docs/teams/2026-08-29-bugs-plugin-composer-corpus/cluster-C/03-escalate-pva008.md,
         // that guard is VSBindingService.createSourceTables, a different code path with no
         // timestamp/cache mechanism this reset touches at all. PVA-009's pairing with PVA-002 is
         // unconfirmed; excluded from this fix pass.
         //
         // Bug #80656: the cascade above never reaches an open viewsheet that is not stored, so a
         // save that renamed something must still name every design session it could not
         // reload; the markers are read here, before initWorksheetOldName resets them below.
         refreshConnectedViewsheets(connectedViewsheets(entry, user),
                                    result.get("dependenciesUpdated") != null,
                                    WorksheetRenameNotice.pendingRenames(
                                       rws.getWorksheet(), entry.toIdentifier()),
                                    result);
      }

      // Bug #78593: a confirmed Save-As onto a different EXISTING worksheet overwrites that
      // target's content, so its connected viewsheets need the same reset as an in-place save.
      // The rename cascade stays skipped: the session's oldName markers describe the old entry's
      // history, not the overwritten target's.
      if(isSaveAs && isDuplicatedEntry) {
         List<RuntimeViewsheet> targetViewsheets = connectedViewsheets(entry, user);
         List<String> resetIds = connectedViewsheetIds(targetViewsheets);
         // reload=false: the rename cascade is skipped here (see above), so no stored dependent
         // was rewritten and there is no storage-vs-runtime divergence to repair; the warning
         // below already says bindings are not rewritten.
         refreshConnectedViewsheets(targetViewsheets, false, List.of(), result);

         if(!resetIds.isEmpty()) {
            result.put("resetViewsheets", resetIds);
            result.put("warnings", List.of("Overwrote existing worksheet \"" + entry.toView() +
               "\"; refreshed " + resetIds.size() + " connected viewsheet(s): " + resetIds +
               ". Bindings to columns absent from the new content are not rewritten."));
         }
      }

      // Bug #78593: exactly once per successful save, after the in-place rename cascade above
      // has consumed the oldName markers (and for the Save-As branches that skip it, so the
      // session's stale markers cannot cascade onto the new entry's dependents on the next save).
      SaveWorksheetService.initWorksheetOldName(rws);

      if(!affectedViewsheets.isEmpty()) {
         if(isDuplicatedEntry) {
            result.put("warning", "This Save-As moved the session to the existing worksheet \"" +
               entry.toView() + "\" (overwritten). The following open viewsheet(s) still point " +
               "at the original worksheet (\"" + oldEntry.toView() + "\") and will not see " +
               "further changes made in this session: " + affectedViewsheets + ".");
         }
         else {
            result.put("warning", "This Save-As created a new copy at \"" + entry.toView() +
               "\". The following open viewsheet(s) still point at the original worksheet (\"" +
               oldEntry.toView() + "\") and will not see this copy's changes: " +
               affectedViewsheets + ".");
         }
      }

      return result;
   }

   /**
    * Every live {@link RuntimeViewsheet} whose {@code Viewsheet.getBaseEntry()} currently
    * matches {@code worksheetEntry} and whose owner is the same logical user as {@code user}.
    *
    * <p>Fetches every live runtime sheet ({@code getRuntimeSheets(null)}) rather than relying on
    * {@code WorksheetService.getRuntimeSheets(user)}'s own {@code Principal.equals()} filter,
    * because a browser-paired viewsheet's owning principal and the calling agent's
    * JWT-reconstructed principal are legitimately different objects for the same logical user
    * (session renewal, a different browser window, or a long-lived cached token -- see
    * {@link PairingUtil#sameLogicalUser(Principal, Principal)}, and
    * {@code SheetRuntimeAccess.grantOwnershipBypass()} for the identical, already-fixed problem
    * elsewhere in this package). Matching is done manually with
    * {@link PairingUtil#sameLogicalUser(Principal, Principal)} instead.
    */
   private List<RuntimeViewsheet> connectedViewsheets(AssetEntry worksheetEntry, Principal user) {
      RuntimeSheet[] sheets = worksheetService.getRuntimeSheets(null);
      List<RuntimeViewsheet> connected = new ArrayList<>();

      if(sheets == null) {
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
    * Brings the connected viewsheet runtimes in line with their base worksheet after a save
    * (Bug #78662). Every cascade that rewrites a stored dependent while an agent holds it open
    * (table rename, column rename, Save-As overwrite) leaves the runtime's in-memory sheet
    * behind, because {@link RuntimeViewsheet#resetRuntime()} never re-reads the viewsheet from
    * storage (it re-reads the base worksheet but keeps the per-assembly data, which
    * {@link RuntimeDataReset} drops).
    *
    * <p>When {@code reload} is set, a saved runtime with no unsaved edits is replaced from
    * storage (same runtime id, undo history restarted, paired browser refreshed). A runtime with
    * edits, or one that was never saved, is kept as is (it only gets the plain reset, which
    * loses nothing) and reported under {@code staleViewsheets}. Otherwise every runtime just gets
    * the plain reset (Bug PVA-002).
    *
    * <p>Bug #80656: when the save renamed something ({@code renames} not empty) but no stored
    * dependent was rewritten, no design session is reloaded from storage (it would still show
    * the old name); each is kept, reset and reported as stale with the rename named.
    */
   private void refreshConnectedViewsheets(List<RuntimeViewsheet> connected, boolean reload,
                                           List<String> renames, Map<String, Object> result)
   {
      List<Map<String, Object>> stale = new ArrayList<>();
      List<String> reloaded = new ArrayList<>();

      for(RuntimeViewsheet rvs : connected) {
         // viewer / preview / binding-editor runtimes are not the agent's design session; they
         // keep the plain reset and are never reloaded or reported
         if(!WorksheetRenameNotice.keepsSessionAndReports(
            StaleViewsheetReloader.isDesignSession(rvs), reload, renames))
         {
            RuntimeDataReset.resetRuntimeAndData(rvs);
            continue;
         }

         String reason = null;

         if(!StaleViewsheetReloader.isReloadable(rvs)) {
            AssetEntry vsEntry = rvs.getEntry();
            reason = vsEntry == null || vsEntry.getScope() == AssetRepository.TEMPORARY_SCOPE ?
               "the viewsheet has never been saved" :
               "the viewsheet has changes since its last save (a refresh, a failed edit or " +
               "a script run also counts as a change)";
         }
         else if(!reload) {
            reason = "the worksheet was renamed by this save but no stored copy of the " +
               "viewsheet was rewritten";
         }
         else {
            try {
               if(!StaleViewsheetReloader.reload(rvs, worksheetService.getAssetRepository())) {
                  reason = "the viewsheet's layouts have edits that are not saved (a saved " +
                     "layout is compared with the stored copy, so only unsaved edits count)";
                  RuntimeDataReset.resetRuntimeAndData(rvs);
                  Map<String, Object> item = new LinkedHashMap<>();
                  item.put("runtimeId", rvs.getID());
                  item.put("name", rvs.getEntry().toView());
                  item.put("reason", reason);
                  stale.add(item);
                  continue;
               }

               reloaded.add(rvs.getID());

               if(rvs.getSocketSessionId() != null) {
                  broadcast.broadcastRefresh(
                     rvs, SheetType.VIEWSHEET, rvs.getID(),
                     rvs.getUser());
               }

               // The reload already reflects every rename; best effort only, since the
               // pending infos are parked asynchronously and may arrive after this call.
               worksheetService.clearRenameDep(rvs.getID());
               continue;
            }
            catch(Exception e) {
               LOG.warn("Failed to reload viewsheet runtime {} after worksheet save",
                        rvs.getID(), e);
               reason = "reloading it from storage failed: " + e.getMessage();
            }
         }

         RuntimeDataReset.resetRuntimeAndData(rvs);
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("runtimeId", rvs.getID());
         item.put("name", rvs.getEntry() == null ? null : rvs.getEntry().toView());
         item.put("reason", reason);
         stale.add(item);
      }

      if(!reloaded.isEmpty()) {
         result.put("reloadedViewsheets", reloaded);
      }

      if(!stale.isEmpty()) {
         result.put("staleViewsheets", stale);
         result.put("warning", WorksheetRenameNotice.staleWarning(
            connectedViewsheetIds(stale), renames));
      }
   }

   private static List<String> connectedViewsheetIds(List<?> connected) {
      List<String> ids = new ArrayList<>();

      for(Object o : connected) {
         ids.add(o instanceof RuntimeViewsheet rvs ? rvs.getID() :
            String.valueOf(((Map<?, ?>) o).get("runtimeId")));
      }

      return ids;
   }

   /**
    * Import CSV data as a new embedded table assembly in the worksheet.
    *
    * @param sessionToken the token obtained at join time
    * @param body         name (optional) and csv string
    * @param user         the authenticated agent principal
    */
   public record ImportCsvRequest(String name, String csv, String encoding, String delimiter,
                                  Boolean delimiterTab, Boolean detectType,
                                  Boolean firstRowAsHeader, Boolean removeQuotes,
                                  Boolean unpivot, Integer headerCols, String replaceTable,
                                  List<String> stringColumns, List<Integer> stringColumnIndexes)
   {
      /**
       * The common case: text plus an optional name, every setting left to its default. Spelling
       * out eleven nulls at each call site would bury which ones a caller actually meant to set.
       */
      public ImportCsvRequest(String name, String csv) {
         this(name, csv, null, null, null, null, null, null, null, null, null, null, null);
      }

      /**
       * Compatibility constructor for callers built before {@code stringColumns}/
       * {@code stringColumnIndexes} were added (L2-Group6) -- defaults both to {@code null}
       * (no per-column override), leaving every existing caller's behavior unchanged.
       */
      public ImportCsvRequest(String name, String csv, String encoding, String delimiter,
                              Boolean delimiterTab, Boolean detectType,
                              Boolean firstRowAsHeader, Boolean removeQuotes,
                              Boolean unpivot, Integer headerCols, String replaceTable)
      {
         this(name, csv, encoding, delimiter, delimiterTab, detectType, firstRowAsHeader,
              removeQuotes, unpivot, headerCols, replaceTable, null, null);
      }
   }
   /**
    * @param columnLimit bug #78526: present only when the import dropped columns past the
    *                    organization's column limit ({@code max.col.count}) -- {@code total} is
    *                    the file's column count and {@code columns} what was kept. Omitted
    *                    otherwise, the same shape preview_worksheet_data reports (#78350).
    */
   @com.fasterxml.jackson.annotation.JsonInclude(
      com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
   public record ImportCsvResponse(String tableName, int rows, int columns,
                                   WorksheetPreviewService.ColumnLimit columnLimit)
   {
      public ImportCsvResponse(String tableName, int rows, int columns) {
         this(tableName, rows, columns, null);
      }

      ImportCsvResponse withColumnLimit(WorksheetPreviewService.ColumnLimit columnLimit) {
         return columnLimit == null
            ? this : new ImportCsvResponse(tableName, rows, columns, columnLimit);
      }
   }

   /**
    * Bug #78526: the import loaders cap a file at the organization's column limit and drop the
    * rest without a word, so the agent saw a 210-column file come back as 200 columns and no
    * reason why. Reports the cap only when it actually dropped something: {@code .xls} files are
    * never capped by their reader, so a file merely wider than the limit is not enough.
    *
    * @param total    the file's column count, read without the cap
    * @param imported the number of columns the loader kept
    */
   private static WorksheetPreviewService.ColumnLimit importColumnLimit(int total, int imported) {
      return total > imported
         ? new WorksheetPreviewService.ColumnLimit(true, Util.getOrganizationMaxColumn(), total)
         : null;
   }

   /**
    * The import settings the Composer's own Import Data File dialog exposes.
    *
    * <p>Normalized once, here, so both transports agree: the JSON endpoint below and the
    * multipart one that follows it hand this to the same loader.
    *
    * @param encoding        charset name to decode the bytes with
    * @param delimiter       the field separator, already resolved from the Tab checkbox
    * @param detectType      convert values to a detected type; when false every column is string
    * @param firstRowAsHeader take column names from line 1; when false they become col0, col1, ...
    * @param removeQuotes    strip a value's surrounding quotes, treating them as escaping only
    * @param unpivot         reshape crosstab-shaped input into a tabular table
    * @param headerCols      with unpivot, how many leading columns stay as row identifiers
    */
   private record CsvSettings(String encoding, String delimiter, boolean detectType,
                              boolean firstRowAsHeader, boolean removeQuotes, boolean unpivot,
                              int headerCols) {}

   /**
    * Whether a charset name can be used to decode with.
    *
    * <p>{@link Charset#isSupported} answers {@code false} only for a name that is well formed but
    * unrecognized; a malformed one -- a name with a space in it, say -- throws
    * {@link IllegalCharsetNameException} instead. Both are the same mistake from the caller's side,
    * so both become the same 400 rather than one of them escaping as a 500.
    */
   private static boolean isSupportedCharset(String name) {
      try {
         return Charset.isSupported(name);
      }
      catch(IllegalCharsetNameException | UnsupportedCharsetException e) {
         return false;
      }
   }

   /**
    * Whether a charset name names UTF-8, by resolving it rather than by comparing strings, so the
    * aliases ("utf8", "UTF-8", "unicode-1-1-utf-8") all count. A name that resolves to nothing is
    * not UTF-8 either, which is the answer the JSON route wants for it.
    */
   private static boolean isUtf8(String name) {
      try {
         return StandardCharsets.UTF_8.equals(Charset.forName(name));
      }
      catch(IllegalCharsetNameException | UnsupportedCharsetException e) {
         return false;
      }
   }

   /**
    * Resolves the dialog's settings, defaulting to what the previous hand-rolled parser did so an
    * existing caller that passes none sees no change: comma-separated, types detected, line 1 as
    * the header, quotes left alone, no unpivot.
    */
   private CsvSettings csvSettings(String encoding, String delimiter, Boolean delimiterTab,
                                   Boolean detectType, Boolean firstRowAsHeader,
                                   Boolean removeQuotes, Boolean unpivot, Integer headerCols)
   {
      String encode = encoding == null || encoding.isBlank() ? "UTF-8" : encoding.trim();

      if(!isSupportedCharset(encode)) {
         throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST, "Unsupported encoding: " + encode);
      }

      String delim;

      if(Boolean.TRUE.equals(delimiterTab)) {
         delim = "\t";
      }
      else if(delimiter == null || delimiter.isEmpty()) {
         delim = ",";
      }
      else if(delimiter.length() > 1) {
         // The dialog's own input is maxlength=1; a multi-character separator would be silently
         // truncated by the loader's splitter rather than honoured.
         throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST,
            "delimiter must be a single character (got \"" + delimiter + "\"). " +
            "For a tab, set delimiterTab instead of passing an escape sequence.");
      }
      else {
         delim = delimiter;
      }

      boolean pivot = Boolean.TRUE.equals(unpivot);
      int hcol = headerCols == null ? 1 : headerCols;

      if(hcol < 0) {
         throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST, "headerCols cannot be negative (got " + hcol + ")");
      }

      return new CsvSettings(encode, delim,
                             detectType == null || detectType,
                             firstRowAsHeader == null || firstRowAsHeader,
                             removeQuotes == null || removeQuotes,
                             pivot, hcol);
   }

   /**
    * Import CSV supplied inline as text.
    *
    * <p>{@code encoding} cannot mean anything on this route: the text arrived already decoded as
    * part of a JSON body, so any mis-decoding happened before the request was built. Anything but
    * UTF-8 is refused rather than quietly ignored -- a caller who set it has a file to re-send to
    * the multipart route, not a setting to drop.
    */
   @PostMapping("/api/wiz/v1/agent/worksheet/{sessionToken}/import-csv")
   public ImportCsvResponse importCsv(@PathVariable String sessionToken,
                                      @RequestBody ImportCsvRequest body,
                                      Principal user) throws Exception
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);

      if(body.csv() == null || body.csv().isBlank()) {
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "csv is required");
      }

      if(body.encoding() != null && !body.encoding().isBlank() &&
         !isUtf8(body.encoding().trim()))
      {
         throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST,
            "encoding cannot be honoured here: the csv text was already decoded before this " +
            "request was built. Post the file's bytes to import-csv-file with encoding=" +
            body.encoding().trim() + " instead.");
      }

      CsvSettings settings = csvSettings(
         "UTF-8", body.delimiter(), body.delimiterTab(), body.detectType(),
         body.firstRowAsHeader(), body.removeQuotes(), body.unpivot(), body.headerCols());

      // The same guard the multipart route gets: a JSON body's csv string is no less capable of
      // driving an unbounded temp-file write and loader scan than an uploaded file is.
      byte[] bytes = body.csv().getBytes(StandardCharsets.UTF_8);
      checkImportFileSize(bytes.length, "CSV", true);

      return importCsvBytes(sessionToken, user, body.name(), body.replaceTable(), bytes, settings,
                            body.stringColumns(), body.stringColumnIndexes());
   }

   /**
    * Import CSV supplied as raw file bytes.
    *
    * <p>Separate from the JSON route rather than a flag on it, because the two differ in what they
    * can honour rather than only in shape: bytes are decoded here with the caller's {@code
    * encoding}, which is the only way a non-UTF-8 file survives the trip at all. Mirrors how
    * {@code import-excel} already takes its file.
    */
   @PostMapping(value = "/api/wiz/v1/agent/worksheet/{sessionToken}/import-csv-file",
                consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
   public ImportCsvResponse importCsvFile(@PathVariable String sessionToken,
                                          @RequestPart(value = "file", required = false)
                                          MultipartFile file,
                                          @RequestParam(required = false) String name,
                                          @RequestParam(required = false) String encoding,
                                          @RequestParam(required = false) String delimiter,
                                          @RequestParam(required = false) Boolean delimiterTab,
                                          @RequestParam(required = false) Boolean detectType,
                                          @RequestParam(required = false) Boolean firstRowAsHeader,
                                          @RequestParam(required = false) Boolean removeQuotes,
                                          @RequestParam(required = false) Boolean unpivot,
                                          @RequestParam(required = false) Integer headerCols,
                                          @RequestParam(required = false) String replaceTable,
                                          @RequestParam(required = false) List<String> stringColumns,
                                          @RequestParam(required = false)
                                          List<Integer> stringColumnIndexes,
                                          Principal user) throws Exception
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);

      if(file == null || file.isEmpty()) {
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "file is required");
      }

      checkImportFileSize(file.getSize(), "CSV", true);

      CsvSettings settings = csvSettings(encoding, delimiter, delimiterTab, detectType,
                                         firstRowAsHeader, removeQuotes, unpivot, headerCols);

      return importCsvBytes(sessionToken, user, name, replaceTable, file.getBytes(), settings,
                            stringColumns, stringColumnIndexes);
   }

   /**
    * The row limit a replace of {@code tableName} is held to: the Composer's own
    * {@link ImportCSVDialogService#getMaxRow}, or 0 (no limit) when the target is unlimited or is
    * not an embedded table, which {@link #replaceEmbeddedTable} then refuses by name.
    */
   private int replaceRowLimit(String sessionToken, Principal user, String tableName,
                               boolean firstRowAsHeader)
      throws Exception
   {
      int limit = editService.applyOnRuntimeNoCheckpoint(sessionToken, user, rws ->
         rws.getWorksheet().getAssembly(tableName) instanceof EmbeddedTableAssembly assembly
            ? ImportCSVDialogService.getMaxRow(false, assembly, firstRowAsHeader) : 0);
      return Math.max(limit, 0);
   }

   /**
    * The one CSV import path, shared by both transports.
    *
    * <p>Delegates to {@link CSVLoader#readCSV}, the same loader the Composer's own import dialog
    * uses, rather than parsing here. The hand-rolled parser this replaced was the origin of a
    * cluster of findings in the L2 test lane -- it could not honour an encoding, a delimiter, a
    * quote-stripping choice or a "first row is data" file at all, and its own type coercion
    * dropped values the loader keeps. A second implementation of a format this fiddly earns
    * nothing.
    *
    * <p>The result is deliberately a plain {@link EmbeddedTableAssembly} and **not** the
    * {@link SnapshotEmbeddedTableAssembly} the dialog builds. An agent-imported table has to stay
    * editable: it is the documented way to get an editable copy of data that arrived as a
    * snapshot, so turning this into a snapshot would quietly remove the only workaround there is.
    */
   private ImportCsvResponse importCsvBytes(String sessionToken, Principal user, String name,
                                            String replaceTable, byte[] bytes, CsvSettings settings,
                                            List<String> stringColumns,
                                            List<Integer> stringColumnIndexes)
      throws Exception
   {
      requireNotBothNameAndReplaceTarget(name, replaceTable);

      // A replace is capped like the Composer's Import Data File caps it; a new table is not.
      int replaceRowLimit = replaceTable != null && !replaceTable.isBlank()
         ? replaceRowLimit(sessionToken, user, replaceTable, settings.firstRowAsHeader()) : 0;

      boolean wantsStringColumns = (stringColumns != null && !stringColumns.isEmpty())
         || (stringColumnIndexes != null && !stringColumnIndexes.isEmpty());

      // L2-Group6: unpivot reshapes the columns entirely (multiple original columns melt into new
      // key/value columns), so "keep this original column as text" has no well-defined post-
      // reshape target. Refuse loudly rather than silently applying to the wrong (or a
      // nonexistent) post-unpivot column.
      if(wantsStringColumns && settings.unpivot()) {
         throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST,
            "stringColumns/stringColumnIndexes cannot be combined with unpivot: column " +
            "positions change shape after unpivoting, so there is no well-defined column to " +
            "keep as text.");
      }

      // The product's cache directory rather than java.io.tmpdir: the bytes are the caller's data,
      // and the system temp dir is shared with whatever else runs on the host, at whatever
      // permissions the umask gives. This is the same convention the import dialog's own file
      // handling follows.
      File temp = FileSystemService.getInstance().getCacheTempFile("wiz-agent-import", "csv");

      if(temp == null) {
         throw new ResponseStatusException(
            HttpStatus.INTERNAL_SERVER_ERROR, "Unable to create a temporary file for the import");
      }

      try {
         Files.write(temp.toPath(), bytes);

         // L2-Group6 (flagship finding): the only lever this method had was the file-wide
         // 'detectType' switch -- forcing one uniformly-numeric-looking column (e.g. a
         // zero-padded ZIP code) to stay text meant either losing its leading zeros
         // (detectType:true) or turning every OTHER column into a string too (detectType:false).
         // 'stringColumns'/'stringColumnIndexes' mirror CSVInfo/DateParseInfo.ignoreTypeColumns,
         // the same per-column override the native Composer's own Import CSV dialog applies
         // (there: only ever populated from the server's own mixed-type detection; here, the
         // caller can name the column proactively instead of waiting for that round trip).
         List<Integer> ignoreColumns = wantsStringColumns
            ? resolveStringColumns(temp, settings.encoding(), settings.delimiter(),
                                   settings.firstRowAsHeader(), settings.removeQuotes(),
                                   Util.getOrganizationMaxColumn(), stringColumns,
                                   stringColumnIndexes)
            : List.of();

         DateParseInfo parseInfo = new DateParseInfo();

         if(!ignoreColumns.isEmpty()) {
            parseInfo.setIgnoreTypeColumns(ignoreColumns);
         }

         List<String> types = new ArrayList<>();
         // oldTypes carries the column types of a table being re-imported over. A fresh import has
         // none -- but the loader reads and writes through this map, so it must be an empty mutable
         // map rather than null.
         Map<Object, String> oldTypes = new HashMap<>();
         XSwappableTable loaded = CSVLoader.readCSV(
            temp, settings.encoding(), settings.removeQuotes(), settings.delimiter(),
            settings.firstRowAsHeader(), settings.unpivot(), oldTypes, types,
            settings.detectType(), null, CSV_TYPE_SCAN_ROWS,
            // One row past the limit, so a file that exceeds it is told apart from one that
            // holds exactly the limit.
            replaceRowLimit > 0 ? replaceRowLimit + 1 : 0,
            Util.getOrganizationMaxColumn(), parseInfo);

         // Row 0 of the loaded table is the header; the data rows follow it.
         if(loaded != null && replaceRowLimit > 0 && loaded.getRowCount() - 1 > replaceRowLimit) {
            loaded.dispose();

            throw new ResponseStatusException(
               HttpStatus.BAD_REQUEST,
               "Replacing table '" + replaceTable + "' is refused: the file has more than " +
               replaceRowLimit + " data rows, the most a replace may import (the Composer's " +
               "Import Data File truncates a replace at the same limit). The table is " +
               "unchanged. Import the file as a new table (omit replaceTable) to keep every " +
               "row, or split the file.");
         }

         if(loaded == null || loaded.getRowCount() < 2) {
            if(loaded != null) {
               // XSwappableTable can have spilled to disk even this small; every other exit from
               // this method disposes, so this one does too.
               loaded.dispose();
            }

            throw new ResponseStatusException(
               HttpStatus.BAD_REQUEST,
               "CSV must have a header row and at least one data row" +
               (settings.firstRowAsHeader()
                  ? "" : " (firstRowAsHeader is false, so line 1 counts as data)"));
         }

         // Bug #78526: taken before unpivot, which reshapes the columns. Only a file the loader
         // capped at the limit can have lost columns, so the uncapped header peek runs only then.
         int importedColumns = loaded.getColCount();
         int colLimit = Util.getOrganizationMaxColumn();
         WorksheetPreviewService.ColumnLimit columnLimit = null;

         if(colLimit > 0 && importedColumns >= colLimit) {
            String[] fields = readCsvHeaderFields(temp, settings.encoding(), settings.delimiter());
            columnLimit = importColumnLimit(fields == null ? 0 : fields.length, importedColumns);
         }

         XEmbeddedTable table;

         if(settings.unpivot()) {
            XSwappableTable pivoted = AssetUtil.unpivot(loaded, settings.headerCols());

            if(pivoted != loaded) {
               loaded.dispose();
            }

            // Unpivoting reshapes the columns, so the type list readCSV produced describes a
            // table that no longer exists. Let XEmbeddedTable derive types from the new shape.
            table = new XEmbeddedTable(pivoted);
         }
         else {
            table = new XEmbeddedTable(types.toArray(new String[0]), loaded);
         }

         ImportCsvResponse response = replaceTable != null && !replaceTable.isBlank()
            ? replaceEmbeddedTable(sessionToken, user, replaceTable, table,
                                   table.getRowCount(), table.getColCount())
            : createEmbeddedTable(sessionToken, user, name, table,
                                  table.getRowCount(), table.getColCount());
         return response.withColumnLimit(columnLimit);
      }
      finally {
         if(!temp.delete()) {
            temp.deleteOnExit();
         }
      }
   }

   /**
    * L2-Group6: resolves {@code stringColumns} (header names) and {@code stringColumnIndexes}
    * (0-based) against the file's actual header row into one combined, deduplicated, validated
    * list of 0-based column indexes ready for {@link DateParseInfo#setIgnoreTypeColumns}.
    *
    * <p>Peeks only at line 1 of the file -- via the same {@link TextUtil#readCSVLine}/
    * {@link TextUtil#split}/{@link CSVLoader#getHeaders} calls {@link CSVLoader#readCSV} itself
    * uses internally to build the exact same header array a few lines later -- rather than
    * running a full second parse, so this stays cheap even for a large file.
    *
    * @throws ResponseStatusException (400) naming the file's actual headers/column count when a
    *                                 requested name is unresolvable or an index is out of range
    */
   private static List<Integer> resolveStringColumns(
      File temp, String encoding, String delimiter, boolean firstRowAsHeader,
      boolean removeQuotes, int colLimit, List<String> stringColumns,
      List<Integer> stringColumnIndexes)
      throws Exception
   {
      String[] fields = readCsvHeaderFields(temp, encoding, delimiter);

      if(fields == null) {
         throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST,
            "Cannot resolve stringColumns/stringColumnIndexes: the file has no header row.");
      }

      Object[] headerObjs = CSVLoader.getHeaders(fields, firstRowAsHeader, colLimit, removeQuotes);
      String[] headers = new String[headerObjs.length];

      for(int i = 0; i < headerObjs.length; i++) {
         headers[i] = String.valueOf(headerObjs[i]);
      }

      return matchStringColumns(headers, stringColumns, stringColumnIndexes);
   }

   /**
    * The fields of the line {@link CSVLoader#readCSV} takes as its first row, uncapped, or
    * {@code null} when the file has none. Like the loader, this skips leading blank lines and a
    * UTF-8 byte-order mark (bug #78526: reading only line 1 counted a blank first line as one
    * field).
    */
   private static String[] readCsvHeaderFields(File temp, String encoding, String delimiter)
      throws Exception
   {
      try(BufferedReader reader = new BufferedReader(
         new InputStreamReader(new FileInputStream(temp), encoding)))
      {
         String line;
         boolean first = true;

         while((line = TextUtil.readCSVLine(reader)) != null) {
            if(first && "UTF-8".equals(encoding) && !line.isEmpty() && line.charAt(0) == 0xFEFF) {
               line = line.substring(1);
            }

            first = false;

            if(!line.isEmpty()) {
               // Mirrors CSVLoader's own private splitLine(String, String), which is exactly this call.
               return TextUtil.split(line, delimiter, false, false, true);
            }
         }
      }

      return null;
   }

   /**
    * L2-Group6: shared name/index-matching logic behind {@link #resolveStringColumns} (CSV,
    * which has to peek the file to get {@code headers} first) and {@link #importExcel} (which
    * already has {@code headers} in hand from its own {@code importHeader} call, for free).
    */
   private static List<Integer> matchStringColumns(
      String[] headers, List<String> stringColumns, List<Integer> stringColumnIndexes)
   {
      Set<Integer> resolved = new LinkedHashSet<>();

      if(stringColumnIndexes != null) {
         for(Integer idx : stringColumnIndexes) {
            if(idx == null || idx < 0 || idx >= headers.length) {
               throw new ResponseStatusException(
                  HttpStatus.BAD_REQUEST,
                  "stringColumnIndexes: " + idx + " is out of range -- this file has " +
                  headers.length + " column(s) (valid indexes: 0-" + (headers.length - 1) + ").");
            }

            resolved.add(idx);
         }
      }

      if(stringColumns != null) {
         for(String name : stringColumns) {
            int idx = -1;

            for(int i = 0; i < headers.length; i++) {
               if(headers[i].equalsIgnoreCase(name)) {
                  idx = i;
                  break;
               }
            }

            if(idx < 0) {
               throw new ResponseStatusException(
                  HttpStatus.BAD_REQUEST,
                  "stringColumns: no column named '" + name + "' -- this file's columns are: " +
                  String.join(", ", headers));
            }

            resolved.add(idx);
         }
      }

      return new ArrayList<>(resolved);
   }

   /**
    * A caller meaning to create a new table has no use for {@code replaceTable}, and a caller
    * meaning to replace one has no use for {@code name} -- the replaced table keeps its existing
    * name. Refused up front rather than silently picking one, the same way csv/filePath
    * exclusivity is refused on the plugin side.
    */
   private void requireNotBothNameAndReplaceTarget(String name, String replaceTable) {
      if(name != null && !name.isBlank() && replaceTable != null && !replaceTable.isBlank()) {
         throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST,
            "Provide either name (to create a new table) or replaceTable (to replace an " +
            "existing table's data in place), not both.");
      }
   }

   /**
    * How many rows {@link CSVLoader#readCSV} may scan while settling a column's type, matching
    * what the Composer's dialog passes for a full import.
    */
   private static final int CSV_TYPE_SCAN_ROWS = 50000;

   /**
    * Import an Excel file (.xls/.xlsx) as a new embedded table assembly in the worksheet.
    *
    * <p>Unlike {@link #importCsv}, column types start from the workbook's own cell types (via
    * {@link ExcelFileReader}, the same POI-backed reader the Composer's "Import Data" dialog
    * uses) rather than inferred from text, so numbers, dates, and booleans round-trip correctly
    * in the common case. That is only true when a column's cells are unambiguous, though --
    * {@link ExcelFileReader}/{@link inetsoft.uql.util.filereader.ExcelLoader} still runs its own
    * per-column type inference on top of the raw cell types (mixed-content columns, numeric-
    * looking text), and can be overridden the same way CSV's can, via {@code stringColumns}/
    * {@code stringColumnIndexes} below.</p>
    *
    * @param sessionToken the token obtained at join time
    * @param file         the uploaded workbook
    * @param fileType     either {@code "XLS"} or {@code "XLSX"}
    * @param sheet        sheet name to import (optional; defaults to the first sheet)
    * @param name         table name (optional; defaults to a generated name)
    * @param stringColumns       L2-Group6: header names to force to STRING type instead of
    *                            letting the reader auto-detect them (e.g. a numeric-looking
    *                            account/ZIP code column that must keep leading zeros). Mirrors
    *                            {@code CSVInfo}/{@code DateParseInfo.ignoreTypeColumns}, the same
    *                            per-column override the native Composer's own Import dialog
    *                            applies.
    * @param stringColumnIndexes same as {@code stringColumns}, keyed by 0-based column index
    *                            instead of header name; the two may be combined
    * @param user         the authenticated agent principal
    */
   @PostMapping(value = "/api/wiz/v1/agent/worksheet/{sessionToken}/import-excel",
                consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
   public ImportCsvResponse importExcel(@PathVariable String sessionToken,
                                        @RequestPart(value = "file", required = false) MultipartFile file,
                                        @RequestParam(required = false) String fileType,
                                        @RequestParam(required = false) String sheet,
                                        @RequestParam(required = false) String name,
                                        @RequestParam(required = false) String replaceTable,
                                        @RequestParam(required = false) List<String> stringColumns,
                                        @RequestParam(required = false)
                                        List<Integer> stringColumnIndexes,
                                        Principal user) throws Exception
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);

      LOG.debug("importExcel: file={}, size={}, fileType={}, sheet={}, name={}, replaceTable={}",
                file != null ? sanitizeForLog(file.getOriginalFilename()) : null,
                file != null ? file.getSize() : null, sanitizeForLog(fileType),
                sanitizeForLog(sheet), sanitizeForLog(name), sanitizeForLog(replaceTable));

      if(file == null || file.isEmpty()) {
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "file is required");
      }

      requireNotBothNameAndReplaceTarget(name, replaceTable);

      boolean xls = "XLS".equalsIgnoreCase(fileType);
      boolean xlsx = "XLSX".equalsIgnoreCase(fileType);

      if(!xls && !xlsx) {
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                           "fileType must be either \"XLS\" or \"XLSX\"");
      }

      checkImportFileSize(file.getSize(), "Excel", false);

      byte[] bytes = file.getBytes();

      ExcelFileReader reader = xls
         ? ExcelFileSupport.getInstance().createXLSReader()
         : ExcelFileSupport.getInstance().createXLSXReader();

      TextOutput output = excelImportOutput(sheet);
      ExcelFileInfo headerInfo = (ExcelFileInfo) output.getHeaderInfo();
      ExcelFileInfo bodyInfo = (ExcelFileInfo) output.getBodyInfo();

      XTypeNode meta;

      int colLimit = Util.getOrganizationMaxColumn() > 0 ? Util.getOrganizationMaxColumn() : -1;

      try {
         meta = reader.importHeader(new ByteArrayInputStream(bytes), "UTF-8", output, 0, colLimit);
      }
      catch(Exception e) {
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                           "Failed to read Excel file: " + e.getMessage());
      }

      int ncols = meta.getChildCount();

      if(ncols == 0) {
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                           "Excel sheet must have a header row and at least one data row");
      }

      // Bug #78526: the capped header can only have lost columns when it reached the limit. The
      // uncapped re-read uses a fresh output, because the reader clamps to the body's end column,
      // which is set to ncols - 1 just below.
      int totalColumns = ncols;

      if(colLimit > 0 && ncols >= colLimit) {
         try {
            totalColumns = reader.importHeader(new ByteArrayInputStream(bytes), "UTF-8",
                                               excelImportOutput(sheet), 0, -1).getChildCount();
         }
         catch(Exception e) {
            LOG.debug("importExcel: could not count the sheet's columns without the limit", e);
         }
      }

      headerInfo.setEndColumn(ncols - 1);
      bodyInfo.setEndColumn(ncols - 1);

      String[] headers = new String[ncols];
      String[] types = new String[ncols];

      for(int c = 0; c < ncols; c++) {
         XTypeNode col = (XTypeNode) meta.getChild(c);
         headers[c] = col.getName();
         types[c] = col.getType();
      }

      // L2-Group6 (flagship finding): mirrors importCsvBytes -- ExcelLoader already has the same
      // per-column ignoreColumnType(...) mechanism CSV's DateParseInfo.ignoreTypeColumns drives
      // (see ExcelLoader.ignoreColumnType/setDateParseInfo), it was just never reachable from
      // this method. headers[] is already known here (unlike the CSV route, which has to peek
      // the file first), so name resolution is free; only when a column is actually being
      // protected do we pay for a second importHeader() call to refresh 'types' before 'read()'
      // runs -- ignoreColumnType only takes effect during parsing, so refreshing 'types' after
      // the fact cannot un-promote a value already read as a number.
      List<Integer> ignoreColumns = (stringColumns != null && !stringColumns.isEmpty())
         || (stringColumnIndexes != null && !stringColumnIndexes.isEmpty())
         ? matchStringColumns(headers, stringColumns, stringColumnIndexes)
         : List.of();

      DateParseInfo parseInfo = null;

      if(!ignoreColumns.isEmpty()) {
         parseInfo = new DateParseInfo();
         parseInfo.setIgnoreTypeColumns(ignoreColumns);

         try {
            meta = reader.importHeader(
               new ByteArrayInputStream(bytes), "UTF-8", output, 0, colLimit, parseInfo);
         }
         catch(Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                              "Failed to read Excel file: " + e.getMessage());
         }

         for(int c = 0; c < ncols; c++) {
            types[c] = ((XTypeNode) meta.getChild(c)).getType();
         }
      }

      List<Object[]> dataRows = new ArrayList<>();
      dataRows.add(headers);

      // +1 to account for the header row, which reader.read() also counts against the row limit
      // since firstRowHeader is true below.
      int rowLimit = Util.getOrganizationMaxRow() > 0 ? Util.getOrganizationMaxRow() + 1 : -1;

      XTableNode excelData = null;

      try {
         excelData = parseInfo == null
            ? reader.read(new ByteArrayInputStream(bytes), "UTF-8", null, output,
                          rowLimit, ncols, true, null, false)
            : reader.read(new ByteArrayInputStream(bytes), "UTF-8", null, output,
                          rowLimit, ncols, true, null, false, parseInfo);

         while(excelData.next()) {
            Object[] row = new Object[ncols];

            for(int c = 0; c < ncols; c++) {
               row[c] = excelData.getObject(c);
            }

            dataRows.add(row);
         }
      }
      catch(Exception e) {
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                           "Failed to read Excel file: " + e.getMessage());
      }
      finally {
         if(excelData != null) {
            excelData.close();
         }
      }

      if(dataRows.size() < 2) {
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                           "Excel sheet must have a header row and at least one data row");
      }

      int nrows = dataRows.size();
      Object[][] data = dataRows.toArray(new Object[0][]);

      ImportCsvResponse response = replaceTable != null && !replaceTable.isBlank()
         ? replaceEmbeddedTable(sessionToken, user, replaceTable,
                                new XEmbeddedTable(types, data), nrows, ncols)
         : createEmbeddedTable(sessionToken, user, name, types, data, nrows, ncols);
      return response.withColumnLimit(importColumnLimit(totalColumns, ncols));
   }

   /**
    * The header (row 0) and body (row 1 on) layout {@link #importExcel} reads a sheet with, every
    * column included.
    */
   private static TextOutput excelImportOutput(String sheet) {
      TextOutput output = new TextOutput();
      ExcelFileInfo headerInfo = new ExcelFileInfo();
      headerInfo.setSheet(sheet);
      headerInfo.setStartRow(0);
      headerInfo.setEndRow(0);
      headerInfo.setStartColumn(0);
      headerInfo.setEndColumn(-1);
      output.setHeaderInfo(headerInfo);

      ExcelFileInfo bodyInfo = new ExcelFileInfo();
      bodyInfo.setSheet(sheet);
      bodyInfo.setStartRow(1);
      bodyInfo.setEndRow(-1);
      bodyInfo.setStartColumn(0);
      bodyInfo.setEndColumn(-1);
      output.setBodyInfo(bodyInfo);
      return output;
   }

   private void checkImportFileSize(long size, String what, boolean csv) {
      String excelImportMax = SreeEnv.getProperty("excel.import.max");
      String csvImportMax = SreeEnv.getProperty("csv.import.max");
      String max = csv ? csvImportMax : excelImportMax;

      // csv max applied to excel if excel max is not defined -- mirrors
      // ImportCSVDialogService.isAboveMaxFileSize
      if(max == null && !csv) {
         max = csvImportMax;
      }

      if(max == null) {
         return;
      }

      long maxBytes;

      try {
         maxBytes = Long.parseLong(max);
      }
      catch(NumberFormatException e) {
         LOG.warn("Ignoring non-numeric excel.import.max/csv.import.max value: {}", max);
         return;
      }

      if(size > maxBytes) {
         long sizeK = maxBytes / 1024;
         long sizeM = sizeK / 1024;
         String sizeStr = sizeM > 0 ? sizeM + "M" : sizeK + "K";
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                           what + " file exceeds the maximum allowed size (" +
                                              sizeStr + ")");
      }
   }

   private static String sanitizeForLog(String value) {
      return value == null ? null : value.replaceAll("[\r\n]", "_");
   }

   /**
    * Shared tail of {@link #importCsv} and {@link #importExcel}: builds a new
    * {@link EmbeddedTableAssembly} from already-typed header+data rows and adds it to the
    * worksheet.
    */
   /**
    * The Excel route's shape: a type array plus a rectangular value block, row 0 being the header.
    */
   private ImportCsvResponse createEmbeddedTable(String sessionToken, Principal user, String name,
                                                 String[] types, Object[][] data, int nrows, int ncols)
      throws Exception
   {
      return createEmbeddedTable(sessionToken, user, name, new XEmbeddedTable(types, data),
                                 nrows, ncols);
   }

   private ImportCsvResponse createEmbeddedTable(String sessionToken, Principal user, String name,
                                                 XEmbeddedTable table, int nrows, int ncols)
      throws Exception
   {
      return editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         String tableName = (name != null && !name.isBlank())
            ? name
            : AssetUtil.getNextName(ws, AbstractSheet.TABLE_ASSET);

         // Unlike add_table's datasource-bound paths (addBoundTable/addLogicalModelTable/
         // addTabularTable), this name comes from the CSV/Excel import's caller-supplied
         // 'name' verbatim -- it is never run through AssetUtil.normalizeTable, so it needs
         // its own check for the same unescaped-CDATA write path. See requireStorableName's
         // javadoc.
         WorksheetEditService.Editor.requireStorableName(tableName, "A table name");

         EmbeddedTableAssembly assembly = new EmbeddedTableAssembly(ws, tableName);
         WorksheetEditService.Editor.requireNoNameCollision(assembly, ws);

         Assembly[] existing = ws.getAssemblies();
         int maxY = 0;
         for(Assembly a : existing) {
            if(!(a instanceof AbstractWSAssembly wa)) {
               continue;
            }

            Point p = wa.getPixelOffset();
            Dimension d = wa.getPixelSize();

            if(p != null && d != null) {
               maxY = Math.max(maxY, p.y + d.height);
            }
         }
         assembly.setPixelOffset(new Point(10, maxY + 10));
         assembly.setPixelSize(new Dimension(AssetUtil.defw, AssetUtil.defh));

         assembly.setEmbeddedData(table);
         ws.addAssembly(assembly);

         try {
            AssetEventUtil.initColumnSelection(rws, assembly);
         }
         catch(Exception e) {
            throw new PairingException("Failed to initialize column selection: " + e.getMessage());
         }

         return new ImportCsvResponse(tableName, nrows - 1, ncols);
      });
   }

   /**
    * Replaces the data of an existing {@link EmbeddedTableAssembly} in place -- the same
    * assembly object keeps its name, position, size, and (when the new file has the same
    * columns) its column selection, so joins, filters and bindings built on top of the table
    * keep working after the swap. Mirrors the {@code !isNewTable} branch of
    * {@link inetsoft.web.composer.ws.dialog.ImportCSVDialogService#importCSV}, which is what the
    * Composer's own "Import Data File" dialog uses to re-import over a table you already have.
    *
    * <p>Two things that branch does are intentionally not ported: reusing the old columns' types
    * as a hint for the new parse ({@code oldTypes}), and the lower 10,000-row / 1,000-column cap
    * the dialog applies only when replacing a plain (non-snapshot) embedded table. Both require
    * resolving the target assembly before the file is parsed, which would mean duplicating the
    * session/runtime lookup {@link WorksheetEditService#applyOnRuntime} already does here; the
    * agent's own table-creation path has neither of those refinements today either, so skipping
    * them is a gap to close later, not a regression.
    *
    * <p>Also not ported: the dialog's {@code syncDataTypes} call, which re-types a
    * {@link SnapshotEmbeddedTableAssembly}'s dependent joins and needs a
    * {@link inetsoft.web.viewsheet.service.CommandDispatcher} this REST endpoint has none of.
    * {@link WorksheetEditService#applyOnRuntime} already reloads every table in the sheet after
    * this mutation returns, which covers a plain {@link EmbeddedTableAssembly}'s dependents -- the
    * only kind of table this agent ever creates or replaces. Nor is
    * {@code SnapshotEmbeddedTableAssembly#setOriginalSTable} -- it takes the raw
    * {@code XSwappableTable} the dialog still has in hand at that point, which this method, taking
    * only the already-built {@link XEmbeddedTable}, has no equivalent of. Replacing a table that
    * happens to be a snapshot (created by the dialog rather than this agent) still lands the new
    * data via {@code setEmbeddedData} below; only {@code getOriginalTable()}'s bookkeeping of the
    * pre-replace import is left stale.
    *
    * @throws PairingException if {@code tableName} does not name an existing embedded table --
    *                          unlike the dialog, which silently does nothing in that case, an
    *                          agent call needs a loud error to act on
    */
   private ImportCsvResponse replaceEmbeddedTable(String sessionToken, Principal user,
                                                   String tableName, XEmbeddedTable table,
                                                   int nrows, int ncols)
      throws Exception
   {
      return editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         Assembly a = ws.getAssembly(tableName);

         if(!(a instanceof EmbeddedTableAssembly assembly)) {
            throw new PairingException(
               "No embedded table named '" + tableName + "' exists in this worksheet to " +
               "replace. Omit replaceTable (optionally passing name) to create a new table " +
               "instead.");
         }

         ColumnSelection oldColumns = assembly.getColumnSelection(false);
         boolean same = isSameColumns(oldColumns, table);
         // Bug #78527: the table's own expression and range columns are not in the file; they
         // are kept across the replace, wherever reorder_columns put them.
         List<ColumnRef> derived = derivedColumns(oldColumns);
         List<String> order = new ArrayList<>();

         for(int i = 0; i < oldColumns.getAttributeCount(); i++) {
            order.add(oldColumns.getAttribute(i).getName());
         }

         if(!same) {
            requireNoDerivedNameCollision(tableName, derived, table);
         }

         // Bug #78346: the import re-detects every column's type from the file, so refuse before
         // any mutation when that retypes a join key into an unmergeable pair.
         requireImportKeepsJoinKeyTypes(ws, assembly, tableName, table);

         // Bug #78357: the same replace can also drop a column by omission; that is as broken
         // for a dependent as a retype, and equally refused before anything is mutated.
         requireImportKeepsReferencedColumns(ws, assembly, tableName, table);

         // Only reset the column selection -- and therefore anything bound to it -- when the
         // shape actually changed; otherwise every join/filter/binding on this table survives
         // the swap untouched, which is the entire point of replacing rather than recreating.
         if(!same) {
            assembly.setColumnSelection(new ColumnSelection(), false);
            assembly.setAggregate(assembly.getAggregateInfo() != null &&
                                     !assembly.getAggregateInfo().isEmpty());
         }

         assembly.setEmbeddedData(table);

         if(same) {
            // refreshColumnType is positional and skips a selection that also holds derived
            // columns, so refresh the data columns' types here.
            List<ColumnRef> data = dataColumns(assembly.getColumnSelection(false));

            for(int i = 0; i < data.size(); i++) {
               data.get(i).setDataType(inetsoft.util.Tool.getDataType(table.getColType(i)));
            }
         }
         else {
            assembly.refreshColumnType(table);
         }

         try {
            AssetEventUtil.initColumnSelection(rws, assembly);
         }
         catch(Exception e) {
            throw new PairingException("Failed to initialize column selection: " + e.getMessage());
         }

         ColumnSelection columns = assembly.getColumnSelection(false);

         if(same) {
            // initColumnSelection rebuilds data-first when it sees the derived columns; a
            // same-shape replace must leave the selection as it was, order included.
            assembly.setColumnSelection(inOrder(columns, order), false);
         }
         else {
            for(ColumnRef column : derived) {
               if(columns.getAttribute(column.getName()) == null) {
                  columns.addAttribute(column);
               }
            }

            assembly.setColumnSelection(columns, false);
         }

         return new ImportCsvResponse(tableName, nrows - 1, ncols);
      });
   }

   /**
    * Bug #78346: refuses a replace-import whose detected column types would break a join keyed
    * on one of the table's columns. Columns are matched the way {@code setEmbeddedData} names
    * them (by index when the shape is unchanged, else by the formatted header), and every
    * conflicting column is reported.
    */
   private static void requireImportKeepsJoinKeyTypes(Worksheet ws, EmbeddedTableAssembly assembly,
                                                      String tableName, XEmbeddedTable table)
      throws PairingException
   {
      ColumnSelection cols = assembly.getColumnSelection(false);
      boolean same = isSameColumns(cols, table);
      // Bug #78527: only data columns come from the file; a derived column is kept, not retyped.
      List<ColumnRef> data = dataColumns(cols);
      List<JoinKeyTypeGuard.Break> breaks = new ArrayList<>();

      for(int i = 0; i < table.getColCount(); i++) {
         ColumnRef old = null;

         if(same) {
            old = data.get(i);
         }
         else {
            String header = AssetUtil.format(inetsoft.uql.util.XUtil.getHeader(table, i));

            for(ColumnRef c : data) {
               if(Objects.equals(c.getName(), header)) {
                  old = c;
                  break;
               }
            }
         }

         if(old != null) {
            JoinKeyTypeGuard.collect(
               ws, assembly, old.getName(), old.getDataType(),
               inetsoft.util.Tool.getDataType(table.getColType(i)), breaks);
         }
      }

      JoinKeyTypeGuard.throwIfAny(
         breaks, tableName, "Replacing the data of this table would change the type of",
         JoinKeyTypeGuard.importRemedy(breaks));
   }

   /**
    * Bug #78357: refuses a replace-import whose new header row no longer has a column that a join,
    * downstream condition/expression/aggregate, or the table's own condition/sort still uses.
    * Columns are matched by their user-visible name, the way {@code setEmbeddedData} derives the
    * new ones from the headers.
    */
   private static void requireImportKeepsReferencedColumns(Worksheet ws,
                                                           EmbeddedTableAssembly assembly,
                                                           String tableName,
                                                           XEmbeddedTable table)
      throws PairingException
   {
      ColumnSelection cols = assembly.getColumnSelection(false);

      if(isSameColumns(cols, table)) {
         return;
      }

      Set<String> kept = new HashSet<>();

      for(int i = 0; i < table.getColCount(); i++) {
         kept.add(AssetUtil.format(inetsoft.uql.util.XUtil.getHeader(table, i)));
      }

      // Bug #78527: the table's own derived columns are kept, so they are not "dropped"; what
      // they read is checked as the table's own dependents.
      for(ColumnRef column : derivedColumns(cols)) {
         kept.add(column.getName());
      }

      List<ColumnRef> old = new ArrayList<>();

      for(int i = 0; i < cols.getAttributeCount(); i++) {
         old.add((ColumnRef) cols.getAttribute(i));
      }

      ColumnLossReport.requireImportKeepsReferencedColumns(ws, assembly, tableName, old, kept);
   }

   /**
    * Whether newly imported data has exactly the existing table's data columns, by name and
    * order. Ported from the private helper of the same name in
    * {@link inetsoft.web.composer.ws.dialog.ImportCSVDialogService}: it decides whether
    * {@link #replaceEmbeddedTable} can leave the column selection alone or must reset it because
    * the shape changed underneath it. Bug #78527: the table's own expression and range columns
    * are not compared, since the file never has them.
    */
   private static boolean isSameColumns(ColumnSelection cols, XEmbeddedTable table) {
      List<ColumnRef> data = dataColumns(cols);

      if(data.size() != table.getColCount()) {
         return false;
      }

      for(int i = 0; i < data.size(); i++) {
         if(!Objects.equals(table.getObject(0, i), data.get(i).getDataRef().getName())) {
            return false;
         }
      }

      return true;
   }

   /** The columns of {@code cols} that come from the embedded data, in selection order. */
   private static List<ColumnRef> dataColumns(ColumnSelection cols) {
      List<ColumnRef> data = new ArrayList<>();

      for(int i = 0; i < cols.getAttributeCount(); i++) {
         ColumnRef col = (ColumnRef) cols.getAttribute(i);

         if(!col.isExpression()) {
            data.add(col);
         }
      }

      return data;
   }

   /**
    * Bug #79593: the variable table a tabular column-discovery probe runs with. Variable values
    * set through {@code set_variable_values} live only in the worksheet's runtime sandbox, so a
    * probe given an empty table substitutes an unquoted {@code $(var)} as {@code null} and the
    * connector rejects the query. A clone is returned so the probe's own hints (and anything a
    * connector writes into the table) never reach the session's variable table.
    */
   static VariableTable probeVariables(RuntimeWorksheet rws) {
      AssetQuerySandbox box = rws.getAssetQuerySandbox();
      VariableTable vars = box == null ? null : box.getVariableTable();
      return vars == null ? new VariableTable() : vars.clone();
   }

   /**
    * Bug #78681: appends the table's own expression and range columns to {@code columns}, the
    * selection a rewritten SQL query produced, so the edit does not drop them. Refuses, naming
    * the column and leaving everything unchanged, when the new query projects a column named
    * like one of them.
    */
   static void carryOwnDerivedColumns(String tableName, ColumnSelection oldColumns,
                                      ColumnSelection columns)
      throws PairingException
   {
      List<ColumnRef> derived = derivedColumns(oldColumns);

      for(ColumnRef column : derived) {
         if(columns.getAttribute(column.getName()) != null) {
            throw new PairingException(
               "Cannot edit the query of '" + tableName + "': it projects a column named \"" +
               column.getName() + "\", which is also the name of this table's " +
               (column.getDataRef() instanceof RangeRef ? "range" : "expression") +
               " column. Rename one of them first. Nothing was changed.");
         }
      }

      for(ColumnRef column : derived) {
         columns.addAttribute(column);
      }
   }

   /**
    * The table's own expression and range columns (a range ref is an expression ref), in
    * selection order.
    */
   private static List<ColumnRef> derivedColumns(ColumnSelection cols) {
      List<ColumnRef> derived = new ArrayList<>();

      for(int i = 0; i < cols.getAttributeCount(); i++) {
         ColumnRef col = (ColumnRef) cols.getAttribute(i);

         if(col.isExpression()) {
            derived.add(col);
         }
      }

      return derived;
   }

   /**
    * Bug #78527: refuses a reshaping replace whose file has a column named like one of the
    * table's own derived columns, which is kept across the replace. Nothing has been mutated
    * when this runs.
    */
   private static void requireNoDerivedNameCollision(String tableName, List<ColumnRef> derived,
                                                     XEmbeddedTable table)
      throws PairingException
   {
      for(int i = 0; i < table.getColCount(); i++) {
         String header = AssetUtil.format(inetsoft.uql.util.XUtil.getHeader(table, i));

         for(ColumnRef column : derived) {
            if(Objects.equals(column.getName(), header)) {
               throw new PairingException(
                  "Cannot replace the data of '" + tableName + "': the file has a column " +
                  "named \"" + header + "\", which is also the name of this table's " +
                  (column.getDataRef() instanceof RangeRef ? "range" : "expression") +
                  " column. Rename one of them first. Nothing was changed.");
            }
         }
      }
   }

   /**
    * {@code cols} in the order of {@code order} (column names), or {@code cols} unchanged when
    * the two don't hold the same columns.
    */
   private static ColumnSelection inOrder(ColumnSelection cols, List<String> order) {
      if(cols.getAttributeCount() != order.size()) {
         return cols;
      }

      boolean inOrder = true;

      for(int i = 0; i < order.size() && inOrder; i++) {
         inOrder = Objects.equals(cols.getAttribute(i).getName(), order.get(i));
      }

      if(inOrder) {
         return cols;
      }

      ColumnSelection ordered = new ColumnSelection();

      for(String name : order) {
         DataRef column = null;

         for(int i = 0; i < cols.getAttributeCount(); i++) {
            if(Objects.equals(cols.getAttribute(i).getName(), name)) {
               column = cols.getAttribute(i);
               break;
            }
         }

         if(column == null) {
            return cols;
         }

         ordered.addAttribute(column);
      }

      return ordered;
   }

   /**
    * Close the agent session.  Always succeeds (no feature-gate check) so the agent can
    * clean up even when the flag is toggled off mid-session.
    *
    * <p>The session is only closed when the calling principal owns it.  Unknown or
    * foreign tokens are silently ignored (no error — idempotent cleanup).</p>
    *
    * @param sessionToken the token to invalidate
    * @param user         the authenticated agent principal
    */
   @PostMapping("/api/wiz/v1/agent/worksheet/{sessionToken}/detach")
   public void detach(@PathVariable String sessionToken, Principal user) {
      JoinSession s = sessionService.resolve(sessionToken, agentKey(user));

      if(s != null) {
         sessionService.close(sessionToken);

         try {
            broadcast.sendAgentInactive(s);
         }
         catch(Exception ex) {
            LOG.warn("Session closed, but notifying the tab bar failed (runtimeId={})",
                     s.runtimeId(), ex);
         }
      }
   }

   // ---------------------------------------------------------------------------
   // Internal helpers
   // ---------------------------------------------------------------------------

   private void requireEnabled() {
      if(!feature.isEnabled()) {
         throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                                           "Sheet agent pairing is disabled");
      }
   }

   /**
    * Refuses a pane-scoped session on this whole-sheet surface (whole-branch review finding 1).
    *
    * <p>Every endpoint here except {@code join} and {@code detach} calls this immediately after
    * {@link #requireEnabled()} and BEFORE any resolution or mutation. {@code join} cannot -- it is
    * where a session is created, pane-scoped or not; {@code detach} must not -- ending a
    * pane-scoped session is precisely what it is for.
    *
    * <p>Resolution here is a deliberate duplicate of the one the endpoint then does through
    * {@code WorksheetEditService}: that service is shared with {@link WorksheetScriptController},
    * the worksheet's SCRIPT surface, where a pane-scoped session is legitimate. Putting the
    * refusal in the shared service would refuse the one surface that is supposed to accept it,
    * so it lives at the surface that is not. The refusal itself is the single shared
    * {@link PaneScopeService#requireWholeSheetSession}, so its wording and rule cannot drift from
    * the viewsheet side's.
    *
    * <p>A token that does not resolve is passed through untouched, so the endpoint's own
    * resolution reports "invalid or expired" rather than this reporting a scope problem the
    * caller does not have.
    */
   private void requireWholeSheetSession(String sessionToken, Principal user)
      throws PairingException
   {
      PaneScopeService.requireWholeSheetSession(
         sessionService.resolve(sessionToken, agentKey(user)));
   }

   /** Derives the agent identity key used by SheetSessionService. */
   private static String agentKey(Principal agent) {
      if(agent instanceof XPrincipal p) {
         IdentityID id = IdentityID.getIdentityIDFromKey(p.getName());
         return id != null ? id.convertToKey() : p.getName();
      }

      return agent != null ? agent.getName() : null;
   }

   /** Reports the created assembly's actual name and kind through the edit out-param. */
   private static void fillResolved(String[] resolvedNameHolder, Assembly created) {
      if(resolvedNameHolder != null) {
         resolvedNameHolder[0] = created.getName();
         resolvedNameHolder[1] = WorksheetEditService.Editor.assemblyKind(created);
      }
   }

   private void dispatch(WorksheetEditService.Editor editor, EditRequest req)
      throws Exception
   {
      dispatch(editor, req, null);
   }

   /**
    * Same as {@link #dispatch(WorksheetEditService.Editor, EditRequest)}, plus the optional
    * out-param described on {@link #editOp(String, EditRequest, Principal, String[], boolean[])}.
    */
   private void dispatch(WorksheetEditService.Editor editor, EditRequest req,
                         String[] resolvedNameHolder)
      throws Exception
   {
      switch(req.op() == null ? "" : req.op()) {
         case "add_column" ->
            editor.addColumn(req.table(), req.name(), req.type());
         case "remove_column" ->
            editor.removeColumn(req.table(), req.column(), Boolean.TRUE.equals(req.confirmed()));
         case "rename_column" ->
            editor.renameColumn(req.table(), req.column(), req.newName());
         case "add_filter" ->
            editor.addFilter(req.table(), req.field(), req.operation(),
                             req.values() != null
                                ? req.values().toArray(new String[0])
                                : new String[0]);
         case "remove_filter" ->
            editor.removeFilter(req.table(), req.field());
         case "set_group_aggregate" ->
            editor.setGroupAggregate(req.table(),
                                     req.groups() != null ? req.groups() : List.of(),
                                     // the spec is passed whole: rebuilding it from a subset
                                     // of its fields silently dropped secondaryColumn and
                                     // percentageOf (Bug #81559)
                                     req.aggregates() != null ? req.aggregates() : List.of(),
                                     Boolean.TRUE.equals(req.crosstab()),
                                     Boolean.TRUE.equals(req.confirmed()));
         case "add_expression_column" -> {
            if(req.name() == null || req.name().isBlank()) {
               throw new PairingException("name is required for add_expression_column.");
            }
            editor.addExpressionColumn(req.table(), req.name(), req.expression(),
                                       req.type(), req.sql());
         }
         case "set_sort" ->
            editor.setSort(req.table(), req.field(), req.direction());
         case "add_join" -> {
            if(req.joinPaths() != null && !req.joinPaths().isEmpty()) {
               editor.addJoin(req.name(), req.joinPaths());
            }
            else {
               editor.addJoin(req.name(), req.leftTable(), req.leftKey(),
                              req.rightTable(), req.rightKey(), req.joinType(),
                              req.leftKeys(), req.rightKeys(), req.joinOperators());
            }
         }
         case "remove_join" ->
            editor.removeJoin(req.name());
         case "add_table" ->
            editor.addTable(req.table(), req.maxRows(), new String[0]);
         case "edit_condition" ->
            editor.editCondition(req.table(), req.field(), req.operation(),
                                 req.values() != null
                                    ? req.values().toArray(new String[0])
                                    : new String[0]);
         case "edit_condition_expression" ->
            editor.editConditionExpression(req.table(), req.field(), req.expression());
         case "edit_expression" -> {
            if(req.name() == null || req.name().isBlank()) {
               throw new PairingException("name is required for edit_expression.");
            }
            editor.editExpression(req.table(), req.name(), req.expression(),
                                  req.type(), req.sql());
         }
         // edit_join/remove_join_edge reuse leftTable/rightTable as the optional edge selector.
         case "edit_join" ->
            editor.editJoin(req.name(), req.leftKey(), req.rightKey(), req.joinType(),
                            req.leftKeys(), req.rightKeys(), req.leftTable(), req.rightTable(),
                            req.joinOperators());
         case "remove_join_edge" ->
            editor.removeJoinEdge(req.name(), req.leftTable(), req.rightTable(),
                                  req.leftKey(), req.rightKey());
         // add_table_to_join reuses add_join's fields with a different meaning: leftTable/
         // leftKey(s) name the EXISTING join's own source (not a new one), rightTable/rightKey(s)
         // name the table being added. Safe to reuse -- this switch keys strictly on req.op(), so
         // no cross-op interference is possible.
         case "add_table_to_join" ->
            editor.addTableToJoin(req.name(), req.leftTable(), req.leftKey(), req.rightTable(),
                                 req.rightKey(), req.joinType(), req.leftKeys(), req.rightKeys());
         case "delete_table" ->
            editor.deleteTable(req.table());
         case "rename_table" ->
            editor.renameTable(req.table(), req.newName());
         case "set_column_visibility" ->
            editor.setColumnVisibility(req.table(), req.column(),
                                       req.visible() != null && req.visible(),
                                       Boolean.TRUE.equals(req.confirmed()));
         case "change_column_type" ->
            // Absent confirmed means force, matching what this op did before the flag existed.
            editor.changeColumnType(req.table(), req.column(), req.type(),
                                    req.confirmed() == null || req.confirmed(), req.format());
         case "add_concatenation" ->
            editor.addConcatenation(req.name(), req.tables(), req.concatType(),
                                    req.concatDistinct());
         case "add_mirror" ->
            fillResolved(resolvedNameHolder, editor.addMirror(req.name(), req.source()));
         case "set_conditions" ->
            editor.setConditions(req.table(), req.conditions());
         case "set_post_conditions" ->
            editor.setPostConditions(req.table(), req.conditions());
         case "set_ranking" ->
            editor.setRanking(req.table(), req.ranking());
         case "set_rankings" ->
            editor.setRankings(req.table(), req.rankings());
         case "set_mv_conditions" ->
            editor.setMVConditions(req.table(), req.mvUpdatePreConditions(),
               req.mvUpdatePostConditions(), req.mvDeletePreConditions(),
               req.mvDeletePostConditions(), req.mvForceAppendUpdates());
         case "add_rotate" ->
            editor.addRotate(req.name(), req.source());
         case "add_unpivot" ->
            editor.addUnpivot(req.name(), req.source(),
                              req.headerColumns() != null ? req.headerColumns() : 1);
         case "add_date_range_column" ->
            editor.addDateRangeColumn(req.table(), req.column(), req.dateOption());
         case "add_numeric_range_column" ->
            editor.addNumericRangeColumn(req.table(), req.column(), req.boundaries(),
               req.labels() != null ? req.labels().toArray(new String[0]) : null,
               req.lessThanMin(), req.greaterThanMax(), req.upperInclusive());
         case "edit_date_range_column" ->
            editor.editDateRangeColumn(req.table(), req.column(), req.dateOption());
         case "edit_numeric_range_column" ->
            editor.editNumericRangeColumn(req.table(), req.column(), req.boundaries(),
               req.labels() != null ? req.labels().toArray(new String[0]) : null,
               req.lessThanMin(), req.greaterThanMax(), req.upperInclusive());
         case "edit_cell" -> {
            if(req.row() == null || req.col() == null) {
               throw new PairingException("edit_cell requires 'row' and 'col' fields");
            }
            editor.editCell(req.table(), req.row(), req.col(), req.value());
         }
         case "insert_row" -> {
            if(req.index() == null) {
               throw new PairingException("insert_row requires an 'index' field");
            }
            editor.insertRow(req.table(), req.index());
         }
         case "delete_row" -> {
            if(req.index() == null) {
               throw new PairingException("delete_row requires an 'index' field");
            }
            editor.deleteRow(req.table(), req.index());
         }
         case "set_table_properties" ->
            // 'alias' is accepted as a spelling of 'newName' rather than dropped: a worksheet table
            // has no display name apart from its name, so an alias request is a rename request. It
            // used to be discarded behind a comment while the call returned success.
            //
            // This looks redundant, because the only client of this endpoint is the composer plugin
            // and that already normalises name/alias to newName before sending. It is here for the
            // version it CANNOT normalise: a plugin bundle predating that change sends alias alone,
            // and dist/bin.js ships inside the repo, so a server can outrun the bundle running
            // against it. Drop this fallback and that pairing silently stops renaming again --
            // which is the whole defect this op was fixed for.
            editor.setTableProperties(
               req.table(), req.newName() != null ? req.newName() : req.alias(),
               req.description(), req.maxRows(), req.distinct(), req.mergeable(),
               req.visibleInViewsheet(), req.rowCount());
         case "add_cross_join" ->
            editor.addCrossJoin(req.name(), req.leftTable(), req.rightTable());
         case "add_merge_join" ->
            editor.addMergeJoin(req.name(),
               req.tables() != null ? req.tables().toArray(new String[0]) : null);
         case "reorder_columns" ->
            editor.reorderColumns(req.table(), req.columnOrder());
         case "add_concat_subtable" ->
            editor.addConcatSubtable(req.table(), req.name());
         case "remove_concat_subtable" ->
            editor.removeConcatSubtable(
               req.table(), req.name(), Boolean.TRUE.equals(req.confirmed()));
         case "edit_concatenation" ->
            editor.editConcatenation(req.table(), req.concatType(), req.concatDistinct());
         case "add_named_group" ->
            editor.addNamedGroup(req.name(), req.table(), req.column(), req.type(),
               req.groupMappings(),
               req.groupOthers() != null && req.groupOthers());
         case "set_column_description" ->
            editor.setColumnDescription(req.table(), req.column(), req.description());
         case "set_mirror_auto_update" ->
            editor.setMirrorAutoUpdate(req.table(),
                                       req.visible() != null && req.visible());
         case "set_assembly_position" ->
            editor.setAssemblyPosition(req.table(),
                                       req.x() != null ? req.x() : 0,
                                       req.y() != null ? req.y() : 0);
         case "duplicate_assembly" ->
            editor.duplicateAssembly(req.table(), req.name());
         case "set_primary_assembly" ->
            editor.setPrimaryAssembly(req.table());
         case "edit_variable" ->
            editor.editVariable(req.name(), req.type(), req.label(), req.defaultValue(),
                                req.choices(), req.defaultValueType(), req.none());
         case "rename_variable" ->
            editor.renameVariable(req.name(), req.newName());
         case "delete_variable" ->
            editor.deleteVariable(req.name());
         case "edit_named_group" ->
            editor.editNamedGroup(req.name(), req.type(), req.groupMappings(),
                                  req.groupOthers() != null && req.groupOthers());
         case "delete_named_group" ->
            editor.deleteNamedGroup(req.name());
         case "set_table_mode" ->
            editor.setTableMode(req.table(), req.mode() != null ? req.mode() : "default");
         case "edit_unpivot" ->
            editor.editUnpivot(req.table(),
                               req.headerColumns() != null ? req.headerColumns() : 1,
                               Boolean.TRUE.equals(req.confirmed()));
         default ->
            throw new PairingException("Unknown op: " + req.op());
      }
   }

   // ---------------------------------------------------------------------------
   // Variable values endpoint
   // ---------------------------------------------------------------------------

   /**
    * Set runtime values for worksheet variables. Uses
    * {@link inetsoft.report.composition.execution.AssetQuerySandbox#refreshVariableTable}
    * to apply the values and refresh dependent assemblies.
    */
   private void setVariableValues(String sessionToken, EditRequest req, Principal user)
      throws Exception
   {
      editService.applyOnRuntime(sessionToken, user, rws -> {
         inetsoft.report.composition.execution.AssetQuerySandbox box =
            rws.getAssetQuerySandbox();

         if(box == null) {
            throw new PairingException(PairingException.Kind.INTERNAL, "No query sandbox available.");
         }

         Worksheet ws = rws.getWorksheet();
         inetsoft.uql.VariableTable vtable = new inetsoft.uql.VariableTable();
         // Bug #79083: variables submitted as a top-level null. refreshVariableTable only ever
         // adds/overwrites keys, so a null must be removed from the live table afterwards;
         // a lingering key->null makes contains() true and hides the variable from the
         // "no session value yet" detection, unlike a variable that was never set.
         java.util.Set<String> toClear = new java.util.LinkedHashSet<>();
         Map<String, String> resolvedKeys = new HashMap<>();

         if(req.variableValues() != null) {
            for(Map.Entry<String, Object> entry : req.variableValues().entrySet()) {
               String reqKey = entry.getKey();

               // L2-Group8: this agent endpoint takes a free-form map, so an unknown/misspelled
               // key must be rejected loudly instead of silently doing nothing (CLAUDE.md
               // tool-misuse guidance: a typo'd variable name must not report {ok:true}).
               AssetVariable declared = resolveSettableVariable(ws, reqKey);

               // A runtime value is read by the variable's own name (parameter.RATE), which
               // differs from the declaring assembly's name for a mirrored variable
               // (mirror M_RATE / hidden copy OUTER1_0 declare variable RATE).
               String vname = declared.getName();
               String previous = resolvedKeys.put(vname, reqKey);

               if(previous != null) {
                  throw new PairingException(
                     "variableValues['" + previous + "'] and variableValues['" + reqKey +
                     "'] both set variable '" + vname + "'. Supply only one of them.");
               }

               Object rawValue = entry.getValue();

               // WBS-029: rawValue is either a plain String (single value, unchanged path) or
               // a List (bug 76502) -- a 1-element list is treated identically to a plain
               // String regardless of display style (unambiguous single-value intent), while a
               // 2+ element list is a genuine multi-value assignment gated behind a
               // list/checkboxes display style and validated per element (fixing the previous
               // whole-joined-string-as-one-candidate bug).
               if(rawValue instanceof List<?> list) {
                  if(list.isEmpty()) {
                     throw new PairingException(
                        "variableValues['" + vname + "'] is an empty list. To clear the " +
                        "variable back to 'no session value yet', pass null; to keep its " +
                        "current value, omit it; otherwise supply at least one value.");
                  }

                  if(list.size() == 1) {
                     // A lone null or "__null__" is the clear request, like a top-level null.
                     Object only = list.get(0) == null ? null : convertAndValidateSingleValue(
                        vname, -1, declared, requireStringElement(vname, 0, list.get(0)));

                     if(only == null) {
                        toClear.add(vname);
                     }
                     else {
                        vtable.put(vname, only);
                     }

                     continue;
                  }

                  int style = declared.getDisplayStyle();

                  if(style != UserVariable.LIST && style != UserVariable.CHECKBOXES) {
                     String styleName = WorksheetMutationSupport.displayStyleName(style);
                     throw new PairingException(
                        "variableValues['" + vname + "'] supplied " + list.size() + " values, " +
                        "but variable '" + vname + "' has display style '" +
                        (styleName != null ? styleName : style) + "'. Only a 'list' or " +
                        "'checkboxes' picker can take more than one value in a single " +
                        "set_variable_values call.");
                  }

                  Object[] values = new Object[list.size()];

                  for(int i = 0; i < list.size(); i++) {
                     // Refused before anything reaches the variable table, so the previous
                     // value stays in effect.
                     values[i] = list.get(i) == null ? null : convertAndValidateSingleValue(
                        vname, i, declared, requireStringElement(vname, i, list.get(i)));

                     if(values[i] == null) {
                        throw new PairingException(
                           "variableValues['" + vname + "'][" + i + "] is null (or the " +
                           "\"__null__\" sentinel). A null cannot be mixed into a multi-value " +
                           "list; pass null alone to clear the variable.");
                     }
                  }

                  vtable.setAsIs(vname, true);
                  vtable.put(vname, values);
                  continue;
               }

               String stringValue = requireStringElement(vname, -1, rawValue);

               if(stringValue == null) {
                  toClear.add(vname);
                  continue;
               }

               // The "__null__" sentinel converts to null: it is the same clear request as a
               // raw null, not a stored key -> null.
               Object converted = convertAndValidateSingleValue(vname, -1, declared, stringValue);

               if(converted == null) {
                  toClear.add(vname);
                  continue;
               }

               vtable.put(vname, converted);
            }
         }

         box.refreshVariableTable(vtable);

         inetsoft.uql.VariableTable live = box.getVariableTable();

         if(live != null) {
            for(String name : toClear) {
               live.remove(name);
            }
         }

         box.reset();
         return null;
      });
   }

   /**
    * Resolves a {@code variableValues} key to the variable it sets. An assembly named
    * {@code key} wins; otherwise the key is matched against the variable names declared by
    * the worksheet's variable assemblies, including mirrored ones, whose assembly names
    * differ from the variable's own name.
    */
   private static AssetVariable resolveSettableVariable(Worksheet ws, String key)
      throws PairingException
   {
      List<VariableAssembly> matches = declaringVariables(ws, key).stream()
         .filter(WorksheetAgentController::isNamedVariable).toList();

      if(matches.isEmpty()) {
         TreeSet<String> settable = new TreeSet<>();

         for(Assembly a : ws.getAssemblies()) {
            if(a instanceof VariableAssembly va && isNamedVariable(va)) {
               settable.add(va.getVariable().getName());
            }
         }

         throw new PairingException(
            "Unknown variable: '" + key + "'. set_variable_values can only set values for " +
            "variables declared in this worksheet, including mirrored ones" +
            (settable.isEmpty() ? " (this worksheet declares none)." :
             "; settable variables: " + String.join(", ", settable) + "."));
      }

      AssetVariable first = matches.get(0).getVariable();

      for(VariableAssembly other : matches) {
         AssetVariable v = other.getVariable();

         if(v.getDisplayStyle() != first.getDisplayStyle() ||
            !Objects.equals(variableType(v), variableType(first)))
         {
            StringBuilder names = new StringBuilder();

            for(VariableAssembly m : matches) {
               names.append(names.length() > 0 ? ", " : "").append(m.getName());
            }

            throw new PairingException(
               "Variable '" + key + "' is declared with different types or display styles by " +
               names + "; set_variable_values cannot tell which one to apply.");
         }
      }

      return first;
   }

   /**
    * The variable assemblies that declare {@code name}: the assembly named {@code name} if it
    * is one, otherwise every one whose variable's own name is {@code name}, mirrored ones
    * included (their assembly names differ from the variable's).
    */
   private static List<VariableAssembly> declaringVariables(Worksheet ws, String name) {
      if(ws.getAssembly(name) instanceof VariableAssembly va) {
         return List.of(va);
      }

      List<VariableAssembly> matches = new ArrayList<>();

      for(Assembly a : ws.getAssemblies()) {
         if(a instanceof VariableAssembly va && isNamedVariable(va) &&
            name.equals(va.getVariable().getName()))
         {
            matches.add(va);
         }
      }

      return matches;
   }

   private static boolean isDeclaredVariable(Worksheet ws, String name) {
      return !declaringVariables(ws, name).isEmpty();
   }

   private static boolean isNamedVariable(VariableAssembly va) {
      return va.getVariable() != null && va.getVariable().getName() != null;
   }

   private static String variableType(AssetVariable v) {
      return v.getTypeNode() == null ? null : v.getTypeNode().getType();
   }

   /**
    * Requires that a {@code variableValues} entry (or one element of one, when {@code index}
    * is 0 or greater) is a plain {@code String}, rejecting any other JSON type (e.g. a number
    * or boolean) with a message naming the field path and the element's actual runtime type.
    * The top-level scalar entry ({@code index == -1}) permits {@code null} (clears the variable
    * back to "no session value yet"; {@link #setVariableValues} removes the key); a
    * {@code null} list element does not, since a list conveys 2+ (or exactly 1) explicit
    * values with no "leave unset" case.
    */
   private static String requireStringElement(String vname, int index, Object raw)
      throws PairingException
   {
      if(raw == null) {
         if(index < 0) {
            return null;
         }

         throw new PairingException(
            "variableValues['" + vname + "'][" + index + "] is null. Every value must be a " +
            "string.");
      }

      if(raw instanceof String s) {
         return s;
      }

      String path = index < 0 ? "variableValues['" + vname + "']"
         : "variableValues['" + vname + "'][" + index + "]";
      throw new PairingException(
         path + " must be a string, but got " + raw.getClass().getSimpleName() + ".");
   }

   /**
    * Converts and validates one submitted value for {@code vname} exactly as the pre-WBS-029
    * scalar path always did: {@link CoreTool#getData} conversion matching
    * {@code VariableInputDialogService.initVariableInfos}, then (when the variable declares a
    * non-{@code NONE} display style and a non-empty {@code values} list) a check that the
    * converted value is one of the declared choices. Used for the plain-string case, the
    * 1-element-list case, and once per element of a 2+-element list.
    */
   private static Object convertAndValidateSingleValue(
      String vname, int index, AssetVariable declared, String rawValue)
      throws PairingException
   {
      if(rawValue == null) {
         return null;
      }

      String declaredType = declared.getTypeNode() != null
         ? declared.getTypeNode().getType() : null;

      try {
         WizStrictValueParser.parse(rawValue, declaredType);
      }
      catch(IllegalArgumentException ex) {
         throw new PairingException(
            "variableValues['" + vname + "']" + (index >= 0 ? "[" + index + "]" : "") +
            ": " + ex.getMessage());
      }

      Object value = CoreTool.getData(declaredType, rawValue, true);

      if(value != null && declared.getDisplayStyle() != UserVariable.NONE
         && declared.getValues() != null && declared.getValues().length > 0)
      {
         boolean found = false;

         for(Object candidate : declared.getValues()) {
            if(java.util.Objects.equals(candidate, value)) {
               found = true;
               break;
            }
         }

         if(!found) {
            throw new PairingException(
               "'" + rawValue + "' is not one of the declared choices for " +
               "variable '" + vname + "'.");
         }
      }

      return value;
   }

   // ---------------------------------------------------------------------------
   // Undo / Redo
   // ---------------------------------------------------------------------------

   /**
    * Undo the last edit operation.
    *
    * @param sessionToken the token obtained at join time
    * @param user         the authenticated agent principal
    * @return whether the undo was successful and the current checkpoint index
    */
   @PostMapping("/api/wiz/v1/agent/worksheet/{sessionToken}/undo")
   public Map<String, Object> undo(@PathVariable String sessionToken, Principal user)
      throws Exception
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);
      return editService.applyOnRuntimeNoCheckpoint(sessionToken, user, rws -> {
         java.util.Set<String> declaredBefore = declaredVariableNames(rws.getWorksheet());
         boolean undone = rws.undo(null);
         purgeRemovedVariableValues(rws, declaredBefore);
         return Map.of("undone", undone, "checkpoint", rws.getCurrent(),
                        "total", rws.size());
      });
   }

   /**
    * Redo the last undone operation.
    *
    * @param sessionToken the token obtained at join time
    * @param user         the authenticated agent principal
    * @return whether the redo was successful and the current checkpoint index
    */
   @PostMapping("/api/wiz/v1/agent/worksheet/{sessionToken}/redo")
   public Map<String, Object> redo(@PathVariable String sessionToken, Principal user)
      throws Exception
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);
      return editService.applyOnRuntimeNoCheckpoint(sessionToken, user, rws -> {
         java.util.Set<String> declaredBefore = declaredVariableNames(rws.getWorksheet());
         boolean redone = rws.redo(null);
         purgeRemovedVariableValues(rws, declaredBefore);
         return Map.of("redone", redone, "checkpoint", rws.getCurrent(),
                        "total", rws.size());
      });
   }

   // ---------------------------------------------------------------------------
   // Edit SQL query on existing table
   // ---------------------------------------------------------------------------

   /**
    * Replace the SQL on an existing {@link SQLBoundTableAssembly}.
    *
    * @return the assembly name and any undeclared {@code $(name)} variables the new SQL
    *         references, mirroring {@link #addSqlQuery}'s response shape.
    */
   private SqlQueryResponse editSqlQuery(String sessionToken, String table, String expression,
                                          Principal user, boolean confirmed)
      throws Exception
   {
      // Verify ACCESS permission on freeform SQL ("Visual Composer -> Free Form SQL"),
      // mirroring the check performed for the SQL query dialog (SQLQueryDialogController /
      // SQLQueryDialogService).
      if(!securityEngine.checkPermission(user, ResourceType.FREE_FORM_SQL, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(
            Catalog.getCatalog().getString("composer.authorization.permissionDenied"));
      }

      if(table == null || table.isBlank()) {
         throw new PairingException("table is required for edit_sql_query.");
      }

      if(expression == null || expression.isBlank()) {
         throw new PairingException("expression (SQL string) is required for edit_sql_query.");
      }

      return editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         Assembly a = ws.getAssembly(table);

         if(!(a instanceof SQLBoundTableAssembly sqlTable)) {
            throw new PairingException("Not a SQL-bound table: " + table);
         }

         SQLBoundTableAssemblyInfo info =
            (SQLBoundTableAssemblyInfo) sqlTable.getInfo();

         if(info.getQuery() == null) {
            throw new PairingException("Table has no query: " + table);
         }

         // Verify READ permission on the datasource this SQL executes against, mirroring
         // addSqlQuery (which checks the datasource named in the request). Here the datasource
         // is the one already bound to the assembly; re-checking it ensures a caller cannot run
         // arbitrary SQL against a datasource they lack READ on (e.g. via a paired-in runtime).
         XDataSource boundDs = info.getQuery().getDataSource();
         String dsName = boundDs != null ? boundDs.getFullName() : null;

         if(dsName != null &&
            !dataSourceService.checkPermission(dsName, ResourceAction.READ, user))
         {
            throw new PairingException(
               "Access denied: no READ permission on datasource " + dsName);
         }

         // Work on a scratch clone of the live query (JDBCQuery.clone() deep-clones its
         // SQLDefinition too) so a rejected edit -- parse failure, or the dependency check
         // further down -- never mutates the assembly's persisted query or column selection.
         // Mirrors SQLQueryDialogService, which builds an entirely new JDBCQuery for the same
         // reason and only assigns it to the live info once the edit is accepted.
         JDBCQuery scratchQuery = info.getQuery().clone();
         UniformSQL sql = (UniformSQL) scratchQuery.getSQLDefinition();

         if(sql == null) {
            sql = new UniformSQL();
            JDBCDataSource ds = (JDBCDataSource) scratchQuery.getDataSource();

            if(ds != null) {
               sql.setDataSource(ds);
            }

            scratchQuery.setSQLDefinition(sql);
         }

         // setSQLString() with parseSQL=true fires an async parse on a background thread
         // and notifies the monitor when done. We wait up to 10s — the same timeout used
         // by SQLQueryDialogService. This does hold the HTTP thread for that duration, but
         // SQL parsing is bounded by the JDBC metadata call and is not a hot path.
         //
         // Known race: if the background thread completes and calls notify() before this
         // thread reaches wait(), the notification is silently lost and the wait() runs
         // for the full 10s. Under normal load this is rare (background parse takes at
         // least a round-trip to the JDBC driver). The subsequent empty-column check
         // will surface a timeout as a descriptive error rather than silently succeeding.
         try {
            synchronized(sql) {
               sql.setParseSQL(true);
               sql.setSQLString(expression, true);
               sql.wait(10_000);
            }
         }
         catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PairingException("SQL parsing was interrupted.");
         }

         // initColumnSelection does NOT work for SQL-edited assemblies (returns empty
         // selection). Use the same path as addSqlQuery / SQLQueryDialogService:
         // fixUniformSQLInfo expands SELECT *, then getColumnSelection reads result metadata.
         Object metaSession =
            new DefaultMetaDataProvider(xrepository).getSession();
         JDBCUtil.fixUniformSQLInfo(
            sql, xrepository, metaSession,
            (JDBCDataSource) scratchQuery.getDataSource());
         ColumnSelection columns = queryManagerService.getColumnSelection(
            scratchQuery, new VariableTable(), sqlTable, metaSession, null);

         if(columns == null || columns.getAttributeCount() == 0) {
            String wildcardMsg = wildcardOverRawTextPlaceholderMessage(expression);

            if(wildcardMsg != null) {
               throw new PairingException(wildcardMsg);
            }

            // Bug #80023, an unresolved wildcard (e.g. its table doesn't exist) forces
            // getParseResult() to PARSE_FAILED too (Bug #77617), so that alone no longer
            // tells a genuine grammar failure apart from this case; fall through to the
            // driver-error/generic branch below instead of the syntax-error message.
            if(sql.getParseResult() == UniformSQL.PARSE_FAILED && !sql.isWildcardUnresolved()) {
               throw new PairingException(
                  "SQL could not be parsed — check syntax (punctuation, keywords, clause structure).");
            }

            Exception driverError = scratchQuery.getLastQueryError();

            if(driverError != null && driverError.getMessage() != null) {
               throw new PairingException(
                  "SQL is syntactically valid but could not be resolved against the datasource: "
                  + driverError.getMessage() + " — check table/column references.");
            }

            throw new PairingException(
               "SQL could not be parsed or no columns detected — check syntax and table references.");
         }

         // Bug #80178: explicit columns over a missing table skip the empty-columns refusal above;
         // the metadata call below is where the driver reports it (cleared first so an earlier
         // error cannot be mistaken for this one).
         scratchQuery.setLastQueryError(null);
         List<String> untypedColumns = WorksheetMutationSupport.applySqlResultTypes(
            columns, scratchQuery, sql, metaSession);
         String missingTable = WorksheetMutationSupport.missingTableRefusal(
            scratchQuery.getLastQueryError(), expression);

         if(missingTable != null) {
            throw new PairingException(missingTable);
         }

         List<String> sqlWarnings = WorksheetMutationSupport.untypedColumnWarnings(untypedColumns);
         WorksheetMutationSupport.sanitizeSqlColumnNames(columns);
         WorksheetMutationSupport.sanitizeSqlSelectionAliases(sql);

         // Bug #78681: the table's own expression and range columns are not in the new SQL's
         // projection and setColumnSelection replaces the selection wholesale, so carry them
         // over first; the checks below then see them as kept columns.
         carryOwnDerivedColumns(table, sqlTable.getColumnSelection(false), columns);

         // Refuse an edit that drops or renames a column a dependent join/composite table
         // still keys on -- mirrors SQLQueryDialogService's guard for the human-driven SQL
         // Query dialog, which reverts rather than applying such an edit. Everything above
         // this point ran against scratchQuery/sql (clones), so nothing has been committed
         // to the live assembly yet, and this throws before anything is.
         assertSqlEditAllowsColumnRemoval(
            ws, sqlTable, sqlTable.getColumnSelection(), columns,
            "This query would change the type of", JoinKeyTypeGuard::sqlRemedy,
            "The new query of '" + table + "'", SQL_EDIT_LOSS_REMEDY);

         // Bug #80035: a dropped column a SAVED viewsheet/worksheet still uses is the same
         // silent data exposure remove_column/delete_table/set_column_visibility already refuse
         // on -- checked here, still against clones, so a refusal still touches nothing.
         if(!confirmed) {
            RemoveColumnDependentsGuard.requireNoSavedDependentsForSqlEdit(
               rws, table, sqlTable.getColumnSelection(), columns);
         }

         info.getQuery().setSQLDefinition(sql);
         sqlTable.setSQLEdited(true);
         sqlTable.setColumnSelection(columns);

         // Bug #76350 follow-on (item A), review round 1: refreshColumnSelection executes the
         // table's query for any crosstab-shaped table (set_group_aggregate works on any
         // TableAssembly by name, including a SQL-bound one) -- unbounded here had the same hang
         // shape as refreshData's own single-table branch (3a) above.
         InFlightTableRefresh.awaitOrRetry(rws, table, InFlightTableRefresh.Policy.JOIN_SAME_DEFINITION, () -> {
            WorksheetEventUtil.refreshColumnSelection(rws, table, true);
            return null;
         }, TABLE_WARM_MAX_ATTEMPTS * TABLE_WARM_RETRY_SLEEP_MS,
            (int) Math.max(1, (TABLE_WARM_MAX_ATTEMPTS * TABLE_WARM_RETRY_SLEEP_MS) / 1000),
            RenderNotReadyException.Subject.TABLE, null);

         return new SqlQueryResponse(table, detectUndeclaredVariables(rws),
            detectVariablesNeedingSessionValue(rws), sqlWarnings);
      });
   }

   /**
    * Refuses a SQL edit that would drop or rename a column a dependent join/composite table
    * still keys on. Mirrors {@code SQLQueryDialogService}'s equivalent check for the
    * human-driven SQL Query dialog, translated into a thrown {@link PairingException} instead
    * of a reverted {@code MessageCommand} -- the wiz plugin has no dialog to revert back into.
    *
    * <p>Bug #78527/#78811: unlike the dialog, names each dependent: a join or composite table
    * keyed on the column, or a downstream condition, ranking, expression or range column that
    * still reads it (e.g. a mirror's {@code field['X']}). A column counts as dropped when no new column has its output name,
    * since that is what a downstream reference resolves by. Aggregates are left to the plugin's
    * accept-and-warn diff (WSQ-009), and the table's own conditions and sort are not checked
    * here. Its own expression and range columns are kept by both edits (Bug #78681), so the
    * columns they read are checked as the table's own dependents.</p>
    *
    * @param ws         the worksheet, for walking dependents
    * @param assembly   the SQL-bound table whose column selection is about to change
    * @param oldColumns the table's column selection before the edit
    * @param newColumns the column selection the new SQL would produce
    * @param lossLead   what the edit is, as the subject of "... would drop column(s) ..."
    * @param lossRemedy what the caller can do instead, ending the dropped-column refusal
    * @throws PairingException naming every dependent (join key, condition, ranking, expression
    *                          or range column) of a column absent from {@code newColumns}
    */
   static void assertSqlEditAllowsColumnRemoval(
      Worksheet ws, TableAssembly assembly, ColumnSelection oldColumns,
      ColumnSelection newColumns, String lead,
      java.util.function.Function<List<JoinKeyTypeGuard.Break>, String> remedy,
      String lossLead, String lossRemedy)
      throws PairingException
   {
      assertSqlEditAllowsColumnRemoval(
         ws, assembly, oldColumns, newColumns, lead, remedy, lossLead, lossRemedy,
         ColumnLossReport.Scope.QUERY_EDIT);
   }

   /**
    * Same as above, checking the dependents in {@code scope}: edit_table passes
    * {@link ColumnLossReport.Scope#TABULAR_EDIT}, which also refuses a downstream aggregate or
    * group-by (Bug #79594).
    */
   static void assertSqlEditAllowsColumnRemoval(
      Worksheet ws, TableAssembly assembly, ColumnSelection oldColumns,
      ColumnSelection newColumns, String lead,
      java.util.function.Function<List<JoinKeyTypeGuard.Break>, String> remedy,
      String lossLead, String lossRemedy, ColumnLossReport.Scope scope)
      throws PairingException
   {
      if(oldColumns == null) {
         return;
      }

      ColumnSelection safeNewColumns = newColumns != null ? newColumns : new ColumnSelection();

      // Bug #78346: a surviving join key whose type changes is as broken as a removed one.
      List<JoinKeyTypeGuard.Break> breaks =
         JoinKeyTypeGuard.findSelectionBreaks(ws, assembly, oldColumns, safeNewColumns);
      JoinKeyTypeGuard.throwIfAny(breaks, assembly.getName(), lead, remedy.apply(breaks));

      // Bug #78527: a downstream condition/expression/range on a dropped column.
      Set<String> keptNames = new HashSet<>();

      for(int i = 0; i < safeNewColumns.getAttributeCount(); i++) {
         keptNames.add(safeNewColumns.getAttribute(i).getName());
      }

      List<ColumnRef> dataColumns = new ArrayList<>();

      for(int i = 0; i < oldColumns.getAttributeCount(); i++) {
         ColumnRef column = (ColumnRef) oldColumns.getAttribute(i);

         if(!column.isExpression()) {
            dataColumns.add(column);
         }
      }

      ColumnLossReport.requireNoDependentLoss(
         ws, assembly, assembly.getName(), dataColumns, keptNames,
         scope, lossLead, lossRemedy);
   }

   // ---------------------------------------------------------------------------
   // Update mirror (manual refresh)
   // ---------------------------------------------------------------------------

   /**
    * Manually refresh a mirror table assembly by calling
    * {@link inetsoft.uql.asset.MirrorAssembly#updateMirror}.
    */
   private void updateMirror(String sessionToken, EditRequest req, Principal user)
      throws Exception
   {
      if(req.table() == null || req.table().isBlank()) {
         throw new PairingException("table is required for update_mirror.");
      }

      editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         Assembly a = ws.getAssembly(req.table());

         if(!(a instanceof MirrorAssembly mirror)) {
            throw new PairingException("Not a mirror assembly: " + req.table());
         }

         MirrorResyncGuard.requireResyncKeepsDependents(
            ws, req.table(), mirror, assetRepository, user, Boolean.TRUE.equals(req.confirmed()));
         java.util.Set<String> declaredBefore = declaredVariableNames(ws);
         mirror.updateMirror(assetRepository, user);
         // The re-copy can drop or replace the hidden copies, and with them a declared variable.
         purgeRemovedVariableValues(rws, declaredBefore);
         return null;
      });
   }

   // ---------------------------------------------------------------------------
   // Add cross-worksheet mirror (add_mirror with path/scope)
   // ---------------------------------------------------------------------------

   /**
    * Adds a SAVED worksheet asset as an outer (cross-worksheet) mirror -- the same construction
    * the native Composer UI performs when a repository-tree worksheet is dropped onto another
    * worksheet's canvas ({@link inetsoft.web.composer.ws.WorksheetOpenAssetService#dropWorksheet},
    * read-only reference here; not called directly since it is
    * CommandDispatcher/interactive-session-shaped and this agent path is headless). Needs
    * {@link AssetRepository} + a real {@link RuntimeWorksheet}, which {@link
    * WorksheetEditService.Editor} has neither of -- same reason {@link #updateMirror} bypasses
    * {@code dispatch} via {@link WorksheetEditService#applyOnRuntime}.
    */
   private void addWorksheetMirror(String sessionToken, EditRequest req, Principal user,
                                   String[] resolvedNameHolder)
      throws Exception
   {
      String name = req.name();

      if(name == null || name.isBlank()) {
         throw new PairingException("name is required for add_mirror.");
      }

      String path = req.path().trim();
      WizUtil.requireNoCaret(path, "path");
      WorksheetEditService.Editor.requireStorableName(name, "An assembly name");

      IdentityID uname = IdentityID.getIdentityIDFromKey(user.getName());
      int assetScope = WizUtil.resolveAssetScope(req.scope());
      IdentityID owner = assetScope == AssetRepository.USER_SCOPE ? uname : null;
      AssetEntry entry = new AssetEntry(assetScope, AssetEntry.Type.WORKSHEET, path, owner,
                                        uname.orgID);

      // Validates existence/permission up front with a clear message, matching
      // resolveDataSourceEntry's "worksheet" branch on the viewsheet side -- copyOuterAssemblies
      // below does its own unchecked lookup (permission=false) and would otherwise surface a
      // generic/internal failure instead of naming the path.
      try {
         if(assetRepository.getSheet(entry, user, true, AssetContent.ALL, false) == null) {
            throw new PairingException(
               "no worksheet named '" + path + "' was found, or you lack permission to read it");
         }
      }
      catch(PairingException e) {
         throw e;
      }
      catch(Exception e) {
         throw new PairingException(
            "no worksheet named '" + path + "' was found, or you lack permission to read it", e);
      }

      editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         // Worksheet.addAssembly replaces a same-kind assembly of this name and refuses another
         // kind, so the name is checked here, before the source worksheet's copies are added.
         WorksheetEditService.Editor.requireNoNameCollision(name, ws);
         java.util.Set<String> declaredBefore = declaredVariableNames(ws);
         WSAssembly[] created = AssetUtil.copyOuterAssemblies(
            assetRepository, entry, user, ws, new Point(25, 25));

         // Any failure from here on removes the copies, so a refused call adds nothing.
         try {
            // The copies are named createPrefix(entry) + n without regard to the mirror's name,
            // so one of them can take it. Registering the mirror would then replace that copy
            // and leave the mirror resolving its source to itself.
            if(ws.getAssembly(name) != null) {
               throw new PairingException(
                  "\"" + name + "\" is the name this add_mirror gives to its copy of a table " +
                  "from '" + path + "'. Choose a different name for the mirror.");
            }

            WSAssembly source = created[created.length - 1];
            WSAssembly mirror = AssetEventUtil.createMirrorAssembly(rws, source, name, entry);
            mirror.setPixelOffset(new Point(25, 25));
            AssetEventUtil.adjustAssemblyPosition(mirror, ws);

            if(!ws.addAssembly(mirror)) {
               throw new PairingException(
                  "The mirror \"" + name + "\" could not be added to the worksheet.");
            }

            fillResolved(resolvedNameHolder, mirror);
         }
         catch(Exception e) {
            for(WSAssembly copy : created) {
               ws.removeAssembly(copy.getName());
            }

            throw e;
         }

         // A variable this mirror newly declares starts unset: drop a value a removal path left
         // under its name. Only after the add succeeded, and never for a name already declared
         // before, whose live value belongs to that declaration.
         for(WSAssembly copy : created) {
            if(copy instanceof VariableAssembly va && isNamedVariable(va) &&
               !declaredBefore.contains(va.getVariable().getName().toLowerCase()))
            {
               purgeStaleVariableValue(rws, va.getVariable().getName());
            }
         }

         return null;
      });
   }

   // ---------------------------------------------------------------------------
   // Auto layout (canvas arrangement via mxGraph)
   // ---------------------------------------------------------------------------

   /**
    * Runs the hierarchical graph layout algorithm on all (or specified) worksheet assemblies,
    * updating their {@code pixelOffset} in-place. Uses the no-dispatcher overload of
    * {@link LayoutGraphService#layoutGraph(Worksheet, WSLayoutGraphEvent)} so no
    * WebSocket commands are needed — the subsequent {@code broadcastRefresh} sends the
    * updated positions to the client.
    */
   private void autoLayout(String sessionToken, EditRequest req, Principal user)
      throws Exception
   {
      editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         Assembly[] assemblies = ws.getAssemblies();

         // Collect the names to lay out — all assemblies if none specified.
         List<String> names = new ArrayList<>();

         for(Assembly a : assemblies) {
            if(a instanceof AbstractWSAssembly) {
               names.add(a.getName());
            }
         }

         if(names.isEmpty()) {
            return null;
         }

         // Use the assembly's existing pixelSize, or a sensible default.
         int[] widths = new int[names.size()];
         int[] heights = new int[names.size()];

         for(int i = 0; i < names.size(); i++) {
            AbstractWSAssembly a = (AbstractWSAssembly) ws.getAssembly(names.get(i));
            Dimension size = a.getPixelSize();

            if(size != null && size.width > 0 && size.height > 0) {
               widths[i] = size.width;
               heights[i] = size.height;
            }
            else {
               widths[i] = 200;
               heights[i] = 120;
            }
         }

         WSLayoutGraphEvent event = new WSLayoutGraphEvent.Builder()
            .names(names.toArray(new String[0]))
            .widths(widths)
            .heights(heights)
            .build();

         // The no-dispatcher overload applies setPixelOffset() directly on assemblies.
         layoutGraphService.layoutGraph(ws, event);
         return null;
      });
   }

   // ---------------------------------------------------------------------------
   // Refresh data (force query re-execution)
   // ---------------------------------------------------------------------------

   /**
    * Forces re-execution of worksheet queries by clearing the query-result cache and
    * resetting the table lens. If {@code req.table()} is specified, only that assembly is
    * refreshed; otherwise all table assemblies are refreshed.
    */
   private void refreshData(String sessionToken, EditRequest req, Principal user,
                            String[] noteHolder)
      throws Exception
   {
      // Bug #79595: drop any message a pooled request thread left pending, so only warnings
      // raised by this refresh are reported back.
      CoreTool.clearUserMessage();

      editService.applyOnRuntimeNoCheckpoint(sessionToken, user, rws -> {
         AssetQuerySandbox box = rws.getAssetQuerySandbox();

         if(box == null) {
            return null;
         }

         Worksheet ws = rws.getWorksheet();

         if(req.table() != null && !req.table().isBlank()) {
            // Refresh a single assembly.
            Assembly assembly = ws.getAssembly(req.table());

            if(assembly == null) {
               throw new PairingException("Table not found: " + req.table());
            }

            // Bug #76711 round 6: computed here, outside the instanceof-pattern block below, so
            // it stays in scope (and effectively final) for the shared reload lambda further down
            // -- the RUNTIME_MODE-forcing call added there needs it too, and that lambda runs
            // after the block below has already closed. -1 for a non-TableAssembly assembly,
            // which the RUNTIME_MODE-forcing call below is guarded to skip anyway.
            final int mode = assembly instanceof TableAssembly modeAssembly
               ? WorksheetEventUtil.getMode(modeAssembly) : -1;

            // Bug #79595: the group/aggregate/sort inputs stored before the columns are
            // re-discovered; the refresh drops the ones whose column vanished without a message.
            final WorksheetColumnLoss.StoredInputs storedBefore =
               assembly instanceof TableAssembly ? WorksheetColumnLoss.StoredInputs.take(ws) : null;

            if(assembly instanceof TableAssembly table) {
               // WSQueryService.runQuery (the UI's own "Run Query" action this tool mirrors) reaches
               // this same validity gate via WorksheetEventUtil.refreshAssembly, which this agent
               // path cannot call directly -- it has no CommandDispatcher for refreshAssembly's own
               // cross-join auto-repair machinery (same, already-documented limitation as
               // replaceEmbeddedTable() above). Call the check directly so an invalid table (e.g. a
               // cross-join cell-count limit) is reported instead of silently proceeding -- same
               // MessageException|ConfirmException-propagates-else-logged distinction refreshAssembly
               // itself makes.
               try {
                  table.checkValidity();
               }
               catch(MessageException | ConfirmException e) {
                  throw new PairingException(
                     "Cannot refresh '" + req.table() + "': " + e.getMessage(), e);
               }
               catch(Exception e) {
                  LOG.warn("Failed to check the worksheet assembly validity: " + req.table(), e);
               }

               // Bug #76711 round 5: XSessionManager.dataCache's key is built from the XQuery's
               // own serialized XML (XHandler.getQueryKey), which includes <maxrows>/<timeout> --
               // so a query built WITH the row-cap hint present and one built with it removed are
               // two DIFFERENT cache entries, confirmed live by printing both keys side by side
               // (docs/teams/.../bug-76711/07-idea-debug-r4.md). preview_worksheet_data (and any
               // other RUNTIME_MODE reader) always executes with the hint removed (maxrows=0). This
               // used to only remove the hint when mode == RUNTIME_MODE (matching WSQueryService.
               // runQuery, which is correct there since the UI's "Run Query" always operates on a
               // table already in RUNTIME_MODE) -- but an ordinary add_table'd table's own mode is
               // DESIGN_MODE (getMode above), so that guard never fired here, and refreshData's own
               // reload kept writing fresh data into the WRONG (row-capped) cache entry -- one
               // preview_worksheet_data never reads -- no matter how thoroughly every other cache
               // layer was invalidated. Remove the hint unconditionally so the reload always targets
               // the same query shape RUNTIME_MODE readers actually consult.
               box.getVariableTable().remove(XQuery.HINT_MAX_ROWS);

               box.resetTableLens(req.table(), mode);

               // WSQueryService.runQuery also clears the cached query result from AssetDataCache
               // before re-executing -- resetTableLens alone leaves that cache holding the
               // pre-refresh result, so a caller reading the table right after refresh_data could
               // still observe stale data.
               DataKey key = AssetDataCache.getCacheKey(table, box, null, mode, true);
               assetDataCache.remove(key);

               // Bug #76711 round 4: every real reader of this table's data outside the Composer
               // UI itself -- preview_worksheet_data (WorksheetPreviewService.java), the CSV
               // export and sample-probe services (RawDataService, WorksheetTableService) -- reads
               // it under a hardcoded AssetQuerySandbox.RUNTIME_MODE, regardless of the table's own
               // design-time isRuntime()/isLiveData()/isEditMode() flags that getMode(table) above
               // is based on. An ordinary add_table'd table has none of those flags set, so mode is
               // DESIGN_MODE here and the invalidation above never touches the RUNTIME_MODE slot in
               // either AssetQuerySandbox.tmap or AssetDataCache -- both keyed by mode -- leaving it
               // to keep serving pre-refresh data indefinitely no matter how many times this table
               // is refreshed. Invalidate the RUNTIME_MODE slot too, in addition to (not instead of)
               // the table's own computed mode: the next real read under either mode is a genuine
               // cache miss and lazily re-executes (AssetQuerySandbox.getTableLens0/executeQuery),
               // reading whatever refreshColumnSelection below just wrote into the deeper,
               // mode-independent XSessionManager.dataCache layer -- no proactive RUNTIME_MODE
               // reload is needed here.
               if(mode != AssetQuerySandbox.RUNTIME_MODE) {
                  box.resetTableLens(req.table(), AssetQuerySandbox.RUNTIME_MODE);
                  DataKey runtimeKey = AssetDataCache.getCacheKey(
                     table, box, null, AssetQuerySandbox.RUNTIME_MODE, true);
                  assetDataCache.remove(runtimeKey);
               }

               // Bug #78940: LIVE/RUNTIME entries are stored under the key of
               // AssetQueryCacheNormalizer's prepared clone (columns name-sorted, all visible,
               // removable aliases dropped), so the keys above miss them whenever that clone
               // differs from the assembly. Must run before loadColumnSelection below, which
               // changes the column selection the stale entry was keyed on.
               clearNormalizedCache(table, box);

               // Dependents' cached results otherwise survive the refresh (bug 76873).
               WorksheetEventUtil.invalidateDependents(ws, table, box, assetDataCache);

               // WSQueryService.runQuery discovers a not-yet-run tabular query's columns before
               // reloading; without it, refresh_data on a query that has never executed in this
               // runtime loads against an empty column selection.
               if(table instanceof TabularTableAssembly tabular) {
                  tabular.loadColumnSelection(box.getVariableTable(), true, box.getQueryManager());
               }

               // Bug #79595: a mirror/join/concat over a tabular source reads that source's STORED
               // column selection, which only loadColumnSelection re-discovers; refreshing just the
               // dependent left it listing a column the source no longer has, so nothing noticed
               // the vanished column.
               loadUpstreamTabularColumns(ws, table, box);

               // WSQueryService.runQuery also drops a BoundQuery/TabularBoundQuery's own
               // XSessionManager cache entry via a fresh AssetQuery.createAssetQuery(...) +
               // BoundQuery.clearQueryCache(...); do it here too, best-effort. NOTE: confirmed
               // live (see bug #76711 archive, 05-idea-debug-r2.md) that this call is a silent
               // no-op in deployments where XSessionManager's underlying service is a JDK dynamic
               // proxy rather than a concrete XEngine -- removeQueryCacheData's `instanceof
               // XEngine` guard can never pass a proxy, so removeQueryCache is never actually
               // invoked. Do NOT rely on this call alone to invalidate the cache; the
               // __refresh_report__ flag below is the mechanism this method's correctness
               // actually depends on. Best-effort per its own description above -- wrapped so a
               // failure here (bug #76711 review, round 6 re-review finding 2) can't fail the
               // whole refresh, matching the bulk branch's own handling of the identical call.
               try {
                  clearBoundQueryCache(box, table, mode);
               }
               catch(Exception e) {
                  LOG.warn("Failed to clear the bound query cache for table: " + req.table(), e);
               }
            }
            else {
               box.resetTableLens(req.table());
            }

            // Bug #76350 follow-on (item A): refreshColumnSelection (not loadTableData) is the
            // call that actually executes a crosstab/grouped table's query, and had no bound —
            // an explicit refresh_data on a table whose query hadn't run yet in this runtime
            // (e.g. a cross-join-grouped crosstab) blocked this request for however long that
            // query took. Bounding both together mirrors ViewsheetEditService.ensureTableDataReady:
            // this is an explicit, caller-requested op, so a timeout throws RenderNotReadyException
            // (mapped to 503/RENDER_NOT_READY by WizControllerErrorHandler) rather than being
            // swallowed — the caller gets a live "not ready, retry" signal instead of a raw hang.
            // WSQueryService.runQuery also sets this flag before reloading, and it is the ONLY
            // mechanism this method's correctness actually depends on (see clearBoundQueryCache's
            // comment above). It must stay set for as long as the reload is actually running, not
            // just for as long as the caller waits: RenderWaitSupport does not cancel the reload
            // on timeout, so removing the flag in a finally scoped to awaitOrRetry's own return
            // (bug #76711, rounds 1 and 2) clears it while that background work is still running,
            // reintroducing the exact stale-read bug. Remove it inside the callable instead, right
            // after the work it guards actually finishes, on whichever thread that turns out to be.
            box.getVariableTable().put("__refresh_report__", "true");

            // Bug #79074: the reload below (and the forced RUNTIME_MODE read inside it) can
            // legitimately take a long time -- the same "slow or multi-round-trip query against
            // a pairing-held runtime" exposure WorksheetPreviewService.preview0 has, see
            // RuntimeHeartbeatKeepAlive's own class comment. RenderWaitSupport.awaitOrRetry does
            // not cancel this work on timeout, so it can keep running on its own virtual thread
            // well past this method's own bounded wait -- the heartbeat must therefore be started
            // here (before the wait) but stopped from INSIDE the callable's own finally, where the
            // real work actually finishes, not merely where this method's wait on it ends.
            TimedQueue.TimedRunnable heartbeat = RuntimeHeartbeatKeepAlive.start(rws);

            try {
               // Bug #81355: an explicit refresh_data wants fresh data, so it cancels a refresh of
               // this table that is still running instead of joining it.
               InFlightTableRefresh.awaitOrRetry(rws, req.table(),
                  InFlightTableRefresh.Policy.SUPERSEDE, () -> {
                  try {
                     // Bug #79595: the reload runs on its own virtual thread and the pending user
                     // messages are thread-local, so they must be read here, on that same thread.
                     CoreTool.clearUserMessage();
                     WorksheetEventUtil.refreshColumnSelection(rws, req.table(), true);

                     if(storedBefore != null) {
                        storedBefore.warnLost(ws);
                     }

                     WorksheetEventUtil.loadTableData(rws, req.table(), true, true);

                     // Bug #76711 round 6: loadTableData above only ever actually EXECUTES the
                     // query under this table's OWN mode (DESIGN_MODE for an ordinary add_table'd
                     // table -- confirmed live via a logged executeQuery(mode=...) call site, see
                     // bug-76711/08-idea-debug-r5.md). Round 4's RUNTIME_MODE cache invalidation
                     // only clears the OUTER AssetQuerySandbox.tmap/AssetDataCache slots for
                     // RUNTIME_MODE -- it never itself runs a query, so it only helps if SOME
                     // later caller's own lazy re-execution reaches a fresh XSessionManager.dataCache
                     // entry. But DESIGN_MODE and RUNTIME_MODE queries are structurally different
                     // XQuery shapes (confirmed live: <maxrows>/<timeout> differ, e.g. 5000/30 vs
                     // 0/0), which XHandler.getQueryKey folds into the XSessionManager.dataCache
                     // key itself -- so the DESIGN_MODE execution above never refreshes the
                     // RUNTIME_MODE-shaped entry preview_worksheet_data (and any other RUNTIME_MODE
                     // reader) actually consults; that entry is only ever populated by whichever
                     // caller FIRST executes under RUNTIME_MODE, and nothing thereafter re-executes
                     // it fresh. Force a real RUNTIME_MODE execution here too, still inside this
                     // __refresh_report__-protected block, so the RUNTIME_MODE-shaped
                     // XSessionManager.dataCache entry is genuinely refreshed, not just the outer
                     // caches around it invalidated and left to some later caller's lazy reload.
                     if(mode >= 0 && mode != AssetQuerySandbox.RUNTIME_MODE) {
                        forceRuntimeRead(box, req.table());
                     }

                     if(noteHolder != null) {
                        noteHolder[0] = takePendingWarning();
                     }
                  }
                  finally {
                     box.getVariableTable().remove("__refresh_report__");
                     RuntimeHeartbeatKeepAlive.stop(heartbeat);
                  }

                  return null;
               }, refreshDataTableWaitMs,
                  (int) Math.max(1, refreshDataTableWaitMs / 1000),
                  RenderNotReadyException.Subject.TABLE_REFRESH, null);
            }
            catch(RenderNotReadyException e) {
               // Timed out waiting, not failed: the reload above is still running in the
               // background and removes the flag (and stops its own heartbeat) itself once it
               // finishes. Do not remove either here, or the flag can go missing -- and the
               // runtime's heartbeat can go stale -- while that work is still in flight.
               throw e;
            }
            catch(Exception e) {
               // Any other failure means the callable either already ran (its own finally above
               // already removed the flag and stopped the heartbeat -- both are then harmless
               // no-ops) or never ran at all, e.g. rejected before being submitted -- the only
               // case these removals are load-bearing.
               box.getVariableTable().remove("__refresh_report__");
               RuntimeHeartbeatKeepAlive.stop(heartbeat);
               throw e;
            }
         }
         else {
            // Refresh all table assemblies. Mirrors the single-assembly branch's cache
            // invalidation (AssetDataCache + the BoundQuery/XSessionManager layer -- bug #76711
            // review Finding 2) for every table, so a later read of ANY table after a bulk
            // refresh_data is a genuine cache miss too, not just resetTableLens's
            // AssetQuerySandbox.tmap layer, which used to be the only thing this branch touched.
            //
            // Bug #76711 round 6 (bulk branch): confirmed live that this branch had the exact
            // same gap as the single-assembly branch did before round 6 -- invalidating the
            // outer AssetQuerySandbox.tmap/AssetDataCache slots alone leaves the deep
            // XSessionManager.dataCache entry preview_worksheet_data (and any other RUNTIME_MODE
            // reader) actually consults untouched, since nothing here ever forced a real
            // RUNTIME_MODE execution. Mirror the single-assembly branch's HINT_MAX_ROWS removal,
            // RUNTIME_MODE slot invalidation, and __refresh_report__-protected forced RUNTIME_MODE
            // read for every table. Deliberately does NOT also wrap each table's forced read in
            // RenderWaitSupport.awaitOrRetry: that would be new behavior this branch never had (up
            // to N sequential timeout-and-retry windows for N tables) -- a plain synchronous call
            // is enough here since this branch was never bounded to begin with.
            //
            // Bug #76711 round 6 re-review finding 1: unlike the single-assembly branch, this
            // branch never calls loadTableData/refreshColumnSelection to execute a query under
            // the table's own mode first -- resetTableLens/AssetDataCache.remove only clear the
            // cache shell, they never run anything. So a table whose own mode is ALREADY
            // RUNTIME_MODE had nothing here that actually re-executes its query: the forced
            // RUNTIME_MODE read below must run unconditionally, not only when
            // mode != RUNTIME_MODE (that guard is correct in the single-assembly branch only
            // because loadTableData there already covers the mode == RUNTIME_MODE case).
            box.getVariableTable().remove(XQuery.HINT_MAX_ROWS);

            // Bug #79074: this loop runs one forced RUNTIME_MODE read per table, sequentially, on
            // this same blocking call -- the same "slow or multi-round-trip query against a
            // pairing-held runtime" exposure WorksheetPreviewService.preview0 has (see
            // RuntimeHeartbeatKeepAlive's own class comment), and more exposed than a single
            // preview: N slow tables compound into one even longer blocking call. Unlike the
            // single-assembly branch above, this one runs entirely synchronously on the calling
            // thread (deliberately not wrapped in RenderWaitSupport.awaitOrRetry, per this
            // branch's own long-standing comment below), so a single start/stop pair around the
            // whole loop is enough -- there is no background-thread handoff to account for here.
            TimedQueue.TimedRunnable heartbeat = RuntimeHeartbeatKeepAlive.start(rws);

            try {
               List<String> failures = new ArrayList<>();
               // Bug #79595: like the single-table refresh, re-discover every tabular source's
               // columns and re-validate its dependents, reporting the stored inputs that lose
               // their column, before the forced reads below execute them.
               WorksheetColumnLoss.StoredInputs storedBefore =
                  WorksheetColumnLoss.StoredInputs.take(ws);
               boolean rediscovered = false;
               // Tabular sources already re-discovered in this pass: a source under several
               // dependents is discovered once, not once per dependent.
               Set<String> discovered = new HashSet<>();

               for(Assembly a : ws.getAssemblies()) {
                  if(a instanceof TableAssembly table) {
                     int mode = WorksheetEventUtil.getMode(table);
                     box.resetTableLens(table.getName(), mode);

                     DataKey key = AssetDataCache.getCacheKey(table, box, null, mode, true);
                     assetDataCache.remove(key);

                     if(mode != AssetQuerySandbox.RUNTIME_MODE) {
                        box.resetTableLens(table.getName(), AssetQuerySandbox.RUNTIME_MODE);
                        DataKey runtimeKey = AssetDataCache.getCacheKey(
                           table, box, null, AssetQuerySandbox.RUNTIME_MODE, true);
                        assetDataCache.remove(runtimeKey);
                     }

                     // Bug #78940: see the single-table branch.
                     clearNormalizedCache(table, box);
                     WorksheetEventUtil.invalidateDependents(ws, table, box, assetDataCache);

                     // Bug #80308: port the single-assembly branch's column-selection refresh
                     // (see above) here too -- forceRuntimeRead below only re-executes the query,
                     // it never touches the TableAssembly's own stored ColumnSelection, so a
                     // TabularTableAssembly's column list never picked up an upstream schema
                     // change via this bulk form (it happened to work for a JDBC-bound table,
                     // whose column list is a side effect of re-reading ResultSetMetaData).
                     // Caught per table, like forceRuntimeRead's own PairingException below, so
                     // one table's failure doesn't abort the refresh of the rest -- unlike
                     // WorksheetEventUtil.refreshColumnSelection, loadColumnSelection actually
                     // throws instead of swallowing.
                     // Bug #79595: this same single discovery also tells the dependents'
                     // column-loss check below that the source was re-discovered.
                     if(table instanceof TabularTableAssembly tabular &&
                        discovered.add(table.getName()))
                     {
                        try {
                           tabular.loadColumnSelection(
                              box.getVariableTable(), true, box.getQueryManager());
                           rediscovered = true;
                        }
                        catch(Exception e) {
                           failures.add(e.getMessage());
                        }
                     }
                     else if(table instanceof TabularTableAssembly) {
                        rediscovered = true;
                     }

                     loadUpstreamTabularColumns(ws, table, box, new HashSet<>(), discovered);

                     try {
                        clearBoundQueryCache(box, table, mode);
                     }
                     catch(Exception e) {
                        LOG.warn("Failed to clear the bound query cache for table: " +
                           table.getName(), e);
                     }
                  }
               }

               if(rediscovered) {
                  box.getVariableTable().put("__refresh_report__", "true");

                  try {
                     for(Assembly a : ws.getAssemblies()) {
                        if(a instanceof TabularTableAssembly tabular) {
                           try {
                              WorksheetEventUtil.refreshColumnSelection(
                                 rws, tabular.getName(), true);
                           }
                           catch(Exception e) {
                              LOG.warn("Failed to refresh the columns below table: " +
                                       tabular.getName(), e);
                           }
                        }
                     }
                  }
                  finally {
                     box.getVariableTable().remove("__refresh_report__");
                     storedBefore.warnLost(ws);
                  }
               }

               for(Assembly a : ws.getAssemblies()) {
                  if(a instanceof TableAssembly table) {
                     box.getVariableTable().put("__refresh_report__", "true");

                     try {
                        // refreshColumnSelection swallows what the sandbox throws, but not a
                        // failure to obtain the sandbox itself; that must not abort the refresh
                        // of the remaining tables.
                        try {
                           WorksheetEventUtil.refreshColumnSelection(rws, table.getName(), true);
                        }
                        catch(Exception e) {
                           LOG.warn("Failed to refresh the columns of table: " +
                                    table.getName(), e);
                        }

                        forceRuntimeRead(box, table.getName());
                     }
                     catch(PairingException e) {
                        failures.add(e.getMessage());
                     }
                     finally {
                        box.getVariableTable().remove("__refresh_report__");
                     }
                  }
               }

               if(noteHolder != null) {
                  noteHolder[0] = takePendingWarning();
               }

               if(!failures.isEmpty()) {
                  throw new PairingException("Refreshed the other tables, but " + failures.size() +
                                             " could not be reloaded: " +
                                             String.join("; ", failures));
               }
            }
            finally {
               RuntimeHeartbeatKeepAlive.stop(heartbeat);
            }
         }

         return null;
      });
   }

   /**
    * Bug #79595: reads and clears the user messages pending on the CURRENT thread, merged into one
    * text, or {@code null} when there are none. Must be called on the thread that did the work.
    */
   private static String takePendingWarning() {
      UserMessage msg = CoreTool.getUserMessage();

      if(msg == null || msg.getMessage() == null || msg.getMessage().isBlank()) {
         return null;
      }

      return msg.getMessage();
   }

   /**
    * Bug #79595: re-discovers the columns of every tabular source below {@code table} (through
    * mirror/join/concat tables), so a column dropped at the source is seen by the dependent
    * table's input check. Best-effort per source, like the rest of the refresh.
    */
   private static void loadUpstreamTabularColumns(Worksheet ws, TableAssembly table,
                                                  AssetQuerySandbox box)
   {
      loadUpstreamTabularColumns(ws, table, box, new HashSet<>(), new HashSet<>());
   }

   /**
    * @param discovered tabular sources already re-discovered by the caller; skipped here and
    *                   added to as they are loaded.
    */
   private static void loadUpstreamTabularColumns(Worksheet ws, TableAssembly table,
                                                  AssetQuerySandbox box, Set<String> visited,
                                                  Set<String> discovered)
   {
      if(!(table instanceof ComposedTableAssembly composed)) {
         return;
      }

      for(String name : composed.getTableNames()) {
         if(name == null || !visited.add(name) || !(ws.getAssembly(name) instanceof TableAssembly source))
         {
            continue;
         }

         if(source instanceof TabularTableAssembly tabular && discovered.add(name)) {
            try {
               tabular.loadColumnSelection(box.getVariableTable(), true, box.getQueryManager());
            }
            catch(Exception e) {
               // Let the caller's own pass over this source retry it, so the failure is reported
               // there instead of only logged here, whatever the assembly order.
               discovered.remove(name);
               LOG.warn("Failed to reload the columns of upstream table: " + name, e);
            }
         }

         loadUpstreamTabularColumns(ws, source, box, visited, discovered);
      }
   }

   /**
    * Bug #79340: the forced RUNTIME_MODE read can throw a raw script error (e.g. a condition
    * script naming a table that no longer exists). Name the table and the cause the way
    * {@code WorksheetPreviewService.preview0} does instead of letting it surface as the generic
    * unexpected-server-error text. {@link RenderNotReadyException} passes through unchanged.
    */
   private static void forceRuntimeRead(AssetQuerySandbox box, String tableName)
      throws PairingException
   {
      XNodeMetaTable.LAST_FAILED_QUERY_MESSAGE.remove();

      try {
         box.getTableLens(tableName, AssetQuerySandbox.RUNTIME_MODE);
      }
      catch(RenderNotReadyException e) {
         throw e;
      }
      catch(Exception e) {
         String cause = XNodeMetaTable.LAST_FAILED_QUERY_MESSAGE.get();

         if(cause == null || cause.isBlank()) {
            cause = e.getMessage();
         }

         throw new PairingException(
            "Failed to execute worksheet query for '" + tableName + "': " + cause, e);
      }
      finally {
         XNodeMetaTable.LAST_FAILED_QUERY_MESSAGE.remove();
      }
   }

   /**
    * Bug #78940: removes the AssetDataCache entries stored under the key of the table's
    * normalized clone (what {@code AssetQuery.doGetTableLens} actually stores for LIVE/RUNTIME
    * reads), in every mode, as {@code WSQueryService.runQuery} does. Best-effort so a failure
    * cannot fail the whole refresh.
    */
   private void clearNormalizedCache(TableAssembly table, AssetQuerySandbox box) {
      try {
         AssetQueryCacheNormalizer.clearCache(table, box);
      }
      catch(Exception e) {
         LOG.warn("Failed to clear the normalized cache entry for table: " + table.getName(), e);
      }
   }

   /**
    * Synchronously drops the {@code XSessionManager.dataCache} entry a {@link BoundQuery}
    * (e.g. a SERVER_FILE tabular table's {@code TabularBoundQuery}) would otherwise keep
    * serving indefinitely -- no time-based expiry in practice, see bug #76711 -- mirroring
    * {@code WSQueryService.runQuery}'s own {@code AssetQuery.createAssetQuery(...)} +
    * {@code BoundQuery.clearQueryCache(...)} call.
    */
   private void clearBoundQueryCache(AssetQuerySandbox box, TableAssembly table, int mode)
      throws Exception
   {
      TableAssembly clone = (TableAssembly) table.clone();
      AssetQuery query = AssetQuery.createAssetQuery(clone, mode, box, false, -1L, true, false);

      if(query instanceof BoundQuery boundQuery) {
         VariableTable vars = box.getVariableTable().clone();
         vars.put(XQuery.HINT_PREVIEW, AssetQuerySandbox.isLiveMode(mode) + "");
         boundQuery.clearQueryCache(vars);
      }
   }

   // ---------------------------------------------------------------------------
   // Insert column into embedded table
   // ---------------------------------------------------------------------------

   /**
    * Inserts a blank column into an embedded table at the specified position.
    *
    * @param req.table  the EmbeddedTableAssembly name
    * @param req.index  0-based column position in the ColumnSelection
    * @param req.insert {@code true} = insert before index; {@code false} = append after index
    */
   private void insertColumn(String sessionToken, EditRequest req, Principal user)
      throws Exception
   {
      if(req.table() == null || req.table().isBlank()) {
         throw new PairingException("table is required for insert_column.");
      }

      editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         Assembly a = ws.getAssembly(req.table());

         if(!(a instanceof EmbeddedTableAssembly assembly)) {
            throw new PairingException("Not an embedded table: " + req.table());
         }

         WorksheetMutationSupport.assertSnapshotAllowsColumnAdd(
            assembly, req.table(), "insert_column");

         XEmbeddedTable data = assembly.getEmbeddedData();
         ColumnSelection columns = assembly.getColumnSelection();
         boolean insertBefore = req.insert() == null || req.insert();
         int count = columns.getAttributeCount();
         int index = req.index() != null ? req.index() : (insertBefore ? 0 : count - 1);
         requireInsertColumnIndexInRange(index, count, insertBefore);
         WorksheetMutationSupport.requireColumnCapacity(
            Math.max(count, data.getColCount()), req.table());

         // Generate a unique column name (col1, col2, ...).
         String colname;
         int i = 1;

         while(true) {
            colname = "col" + i;

            if(columns.getAttribute(colname) == null &&
               AssetUtil.findColumnConflictingWithAlias(columns, null, colname, true) == null)
            {
               break;
            }

            i++;
         }

         // Capture existing column identifiers before insert.
         List<String> identifiers = new ArrayList<>();

         for(int c = 0; c < data.getColCount(); c++) {
            identifiers.add(data.getColumnIdentifier(c));
         }

         // Map ColumnSelection index → XEmbeddedTable column index (skip expressions).
         int dataIndex = findEmbeddedColIndex(data, columns, index, insertBefore);
         int csIndex = insertBefore ? index : index + 1;

         data.insertCol(dataIndex);
         data.setObject(0, dataIndex, colname);
         identifiers.add(dataIndex, colname);

         for(int c = 0; c < data.getColCount(); c++) {
            data.setColumnIdentifier(c, identifiers.get(c));
         }

         AttributeRef attr = new AttributeRef(null, colname);
         ColumnRef column = new ColumnRef(attr);
         String alias = AssetUtil.findAlias(columns, column);
         column.setAlias(alias);
         columns.addAttribute(csIndex, column);
         assembly.setColumnSelection(columns);

         // Bug #76350 follow-on (item A), review round 1: same unbounded shape as refreshData's
         // single-table branch (3a) above -- an embedded table can be made crosstab-shaped by a
         // prior set_group_aggregate(crosstab=true), which makes refreshColumnSelection execute
         // a real query here.
         InFlightTableRefresh.awaitOrRetry(rws, req.table(), InFlightTableRefresh.Policy.JOIN_SAME_DEFINITION, () -> {
            WorksheetEventUtil.refreshColumnSelection(rws, req.table(), true);
            WorksheetEventUtil.loadTableData(rws, req.table(), true, true);
            return null;
         }, TABLE_WARM_MAX_ATTEMPTS * TABLE_WARM_RETRY_SLEEP_MS,
            (int) Math.max(1, (TABLE_WARM_MAX_ATTEMPTS * TABLE_WARM_RETRY_SLEEP_MS) / 1000),
            RenderNotReadyException.Subject.TABLE, null);
         AssetEventUtil.refreshTableLastModified(ws, req.table(), true);
         return null;
      });
   }

   /**
    * {@code insert:true} places the new column before position {@code index} (valid 0..N, N
    * appends); {@code insert:false} places it after (valid 0..N-1). N counts every column-selection
    * entry, hidden and expression columns included.
    */
   private static void requireInsertColumnIndexInRange(int index, int count, boolean insertBefore)
      throws PairingException
   {
      int max = insertBefore ? count : count - 1;

      if(index < 0 || index > max) {
         throw new PairingException(
            "Column index out of range: " + index + " (valid 0.." + max + " with insert:" +
            insertBefore + ", table has " + count + " column(s); insert:true inserts before the " +
            "index and accepts 0.." + count + ", insert:false inserts after it and accepts 0.." +
            (count - 1) + ")");
      }
   }

   /** Maps a ColumnSelection index to the corresponding XEmbeddedTable column index. */
   private int findEmbeddedColIndex(XEmbeddedTable data, ColumnSelection columns,
                                     int index, boolean insertBefore)
   {
      if(insertBefore) {
         int idx = index;

         while(idx < columns.getAttributeCount()) {
            DataRef ref = columns.getAttribute(idx);

            if(!ref.isExpression()) {
               return AssetUtil.findColumn(data, ref);
            }

            idx++;
         }

         return data.getColCount();
      }
      else {
         int idx = index;

         while(idx >= 0) {
            DataRef ref = columns.getAttribute(idx);

            if(!ref.isExpression()) {
               return AssetUtil.findColumn(data, ref) + 1;
            }

            idx--;
         }

         return 0;
      }
   }

   // ---------------------------------------------------------------------------
   // Reorder concat subtables
   // ---------------------------------------------------------------------------

   /**
    * Reorders the subtables of a {@link ConcatenatedTableAssembly} (UNION/INTERSECT/MINUS) or of a
    * join table ({@link AbstractJoinTableAssembly}, not a merge join).
    *
    * <p>Operators are carried over by position inside {@code reorderTableAssemblies}. Do not
    * re-apply them here: writing them back adds the new adjacent pairs without removing the ones
    * the reorder invalidated, and the operator map then holds more pairs than there are
    * subtables — which used to make every subsequent read of the worksheet fail outright.</p>
    *
    * @param req.table    the ConcatenatedTableAssembly name
    * @param req.subtables the subtable names in the desired new order
    * @param req.confirmed proceed although a new first subtable drops state that {@link
    *                      ConcatReorderGuard} reported (join keys are never overridable)
    */
   private void reorderConcatSubtables(String sessionToken, EditRequest req, Principal user)
      throws Exception
   {
      if(req.table() == null || req.table().isBlank()) {
         throw new PairingException("table is required for reorder_concat_subtables.");
      }

      if(req.subtables() == null || req.subtables().size() < 2) {
         throw new PairingException("subtables must contain at least 2 entries.");
      }

      editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         Assembly a = ws.getAssembly(req.table());

         if(a instanceof AbstractJoinTableAssembly join) {
            // Same effect as Composer's "Reorder Tables" on a join (ReorderSubtableService).
            JoinReorderSupport.reorder(ws, join, req.subtables());
            InFlightTableRefresh.awaitOrRetry(rws, req.table(), InFlightTableRefresh.Policy.JOIN_SAME_DEFINITION, () -> {
               WorksheetEventUtil.refreshColumnSelection(rws, req.table(), true);
               WorksheetEventUtil.loadTableData(rws, req.table(), true, true);
               return null;
            }, TABLE_WARM_MAX_ATTEMPTS * TABLE_WARM_RETRY_SLEEP_MS,
               (int) Math.max(1, (TABLE_WARM_MAX_ATTEMPTS * TABLE_WARM_RETRY_SLEEP_MS) / 1000),
               RenderNotReadyException.Subject.TABLE, null);
            return null;
         }

         if(!(a instanceof ConcatenatedTableAssembly table)) {
            throw new PairingException(
               "Not a concatenated or join table assembly: " + req.table());
         }

         TableAssembly[] reordered =
            ConcatReorderGuard.resolvePermutation(ws, table, req.subtables());
         ConcatReorderGuard.requireReorderKeepsState(
            ws, table, reordered, Boolean.TRUE.equals(req.confirmed()));

         if(!table.reorderTableAssemblies(reordered)) {
            throw new PairingException(
               "'" + req.table() + "' did not accept the new subtable order. Nothing was changed.");
         }

         // Bug #76350 follow-on (item A), review round 1: same unbounded shape as refreshData's
         // single-table branch (3a) above -- a concatenated table can be made crosstab-shaped by
         // a prior set_group_aggregate(crosstab=true), which makes refreshColumnSelection
         // execute a real query here.
         InFlightTableRefresh.awaitOrRetry(rws, req.table(), InFlightTableRefresh.Policy.JOIN_SAME_DEFINITION, () -> {
            WorksheetEventUtil.refreshColumnSelection(rws, req.table(), true);
            WorksheetEventUtil.loadTableData(rws, req.table(), true, true);
            return null;
         }, TABLE_WARM_MAX_ATTEMPTS * TABLE_WARM_RETRY_SLEEP_MS,
            (int) Math.max(1, (TABLE_WARM_MAX_ATTEMPTS * TABLE_WARM_RETRY_SLEEP_MS) / 1000),
            RenderNotReadyException.Subject.TABLE, null);
         return null;
      });
   }

   // ---------------------------------------------------------------------------
   // Convert bound table to embedded
   // ---------------------------------------------------------------------------

   /**
    * Converts a bound table assembly to an embedded table by executing the query
    * and storing the result data inline.
    */
   private void convertToEmbedded(String sessionToken, EditRequest req, Principal user,
                                  String[] resolvedNameHolder)
      throws Exception
   {
      if(req.table() == null || req.table().isBlank()) {
         throw new PairingException("table is required for convert_to_embedded.");
      }

      editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         Assembly a = ws.getAssembly(req.table());

         if(!(a instanceof TableAssembly)) {
            throw new PairingException("Not a bound table: " + req.table());
         }

         TableLens lens = rws.getAssetQuerySandbox()
            .getTableLens(req.table(), AssetQuerySandbox.RUNTIME_MODE);

         if(lens != null && ConvertEmbeddedService.exceedsConvertLimit(lens)) {
            throw new PairingException(
               Catalog.getCatalog().getString("common.worksheet.convert.embedded.limit"));
         }

         // replace=false adds the embedded snapshot as a new sibling assembly, leaving
         // the original bound table untouched — matching the Composer UI's own "Convert
         // to Embedded Table" action (ConvertEmbeddedService.convertEmbedded). forceLive=true
         // preserves the RUNTIME_MODE query guarantee that replace=true used to provide
         // implicitly, so the snapshot still freezes the table's live query result rather
         // than a DESIGN_MODE query.
         EmbeddedTableAssembly embedded;

         try {
            embedded = AssetEventUtil.convertEmbeddedTable(
               rws.getAssetQuerySandbox(), (TableAssembly) a,
               false, false, false, true);
         }
         catch(EmptyTableToEmbeddedException e) {
            throw new PairingException(
               "Could not convert '" + req.table() + "' — table has no data to convert.");
         }

         if(embedded == null) {
            throw new PairingException(
               "Could not convert '" + req.table() + "' — table may have no data yet.");
         }

         ws.addAssembly(embedded);

         if(resolvedNameHolder != null) {
            resolvedNameHolder[0] = embedded.getName();
         }

         return null;
      });
   }

   // ---------------------------------------------------------------------------
   // Add variable from edit endpoint
   // ---------------------------------------------------------------------------

   /**
    * Handles {@code add_variable} dispatched through the edit endpoint.
    */
   private void addVariableFromEdit(String sessionToken, EditRequest req, Principal user,
                                    String[] noteHolder)
      throws Exception
   {
      String varName = req.name();

      if(varName == null || varName.isBlank()) {
         throw new PairingException("name is required for add_variable.");
      }

      editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         boolean declaredBefore = declaredVariableNames(ws).contains(varName.toLowerCase());
         String warning = createVariable(ws, varName, req.type(), req.label(),
                                         req.defaultValue(), req.choices(),
                                         req.defaultValueType(), req.none());

         if(noteHolder != null) {
            noteHolder[0] = warning;
         }

         if(!declaredBefore) {
            purgeStaleVariableValue(rws, varName);
         }

         return null;
      });
   }

   /**
    * Shared helper that creates a {@link DefaultVariableAssembly} with the given
    * name, type, label, default value, and (optional) enumerated value picker.
    *
    * @param choices the variable's enumerated "Values" picker (embedded list or query
    *               source), or {@code null} to leave the variable free-form
    */
   /**
    * The character set {@code variable-assembly-dialog.component.ts}'s
    * {@code variableSpecialCharacters} validator allows in a variable name: word characters,
    * fullwidth/CJK ranges, and {@code @ $ & + - } and space.
    */
   private static final java.util.regex.Pattern VARIABLE_NAME_CHARS =
      java.util.regex.Pattern.compile("^[\\w\\uFF00-\\uFFEF\\u4e00-\\u9fa5@$&+\\- ]*$");

   /**
    * L2-Group7: {@code doesNotStartWithNumber}/{@code variableSpecialCharacters} are
    * Angular-only today (no Java match on either the native or agent path) -- reproducing them
    * here so a non-UI caller can no longer create a variable name the Composer's own dialog
    * would refuse.
    */
   private static void requireValidVariableName(String name) throws PairingException {
      if(!VARIABLE_NAME_CHARS.matcher(name).matches()) {
         throw new PairingException(
            "Variable name '" + name + "' contains characters the Composer's own Variable " +
            "dialog does not allow. Use letters, digits, spaces, underscore, or @ $ & + - only.");
      }

      if(name.matches("^\\d.*$")) {
         throw new PairingException(
            "Variable name '" + name + "' cannot start with a digit.");
      }
   }

   /**
    * @return a warning about the default value to surface to the caller (see
    *         {@link WorksheetVariableDefault#LITERAL_EQUALS_WARNING}), or {@code null}
    */
   private String createVariable(Worksheet ws, String name, String type, String label,
                                 String defaultValue,
                                 WorksheetMutationSupport.VariableChoicesSpec choices,
                                 String defaultValueType, Boolean none)
      throws PairingException
   {
      requireValidVariableName(name);

      if(ws.containsAssemblyIgnoreCase(name)) {
         // Fail loud: Worksheet.addAssembly() silently replaces an existing assembly
         // of the same name (or, for a same-name assembly of a different type, silently
         // no-ops). Either way a second add_variable call would destroy or discard state
         // without warning. edit_variable is the explicit path for changing an existing
         // variable's type/label/default value. L2-Group7: matches
         // variable-assembly-dialog.component.ts's FormValidators.exists(..., {ignoreCase:
         // true}) -- names collide case-insensitively, not just on an exact match.
         throw new PairingException(
            "An assembly named '" + name + "' already exists in this worksheet " +
            "(variable names are case-insensitive). Use edit_variable to change its type, " +
            "label, or default value instead.");
      }

      // Same unescaped-CDATA write path as WorksheetEditService.Editor.placeAssembly/
      // renameTable/addJoin/duplicateAssembly/renameVariable -- see requireStorableName's
      // javadoc. This path builds its own DefaultVariableAssembly and adds it directly
      // rather than through Editor, so it needs its own call.
      WorksheetEditService.Editor.requireStorableName(name, "A variable name");

      AssetVariable var = new AssetVariable(name);

      if(label != null) {
         var.setAlias(label);
      }

      if(type != null) {
         // L2-Group7: XSchema.createPrimitiveType returns null, with no exception and no log,
         // for a type string the Composer's own (closed, 12-value) Type dropdown could never
         // submit. Left unchecked, the variable silently ends up with no type node at all.
         XTypeNode typeNode = XSchema.createPrimitiveType(type);

         if(typeNode == null) {
            throw new PairingException(
               "Unrecognized variable type: '" + type + "'. Valid types are: string, " +
               "integer, double, float, character, byte, short, long, date, time, " +
               "timeInstant, boolean.");
         }

         var.setTypeNode(typeNode);
      }

      String warning = WorksheetVariableDefault.apply(
         var, name, type, defaultValue, defaultValueType, none);

      WorksheetMutationSupport.applyVariableChoices(ws, var, choices);

      DefaultVariableAssembly assembly = new DefaultVariableAssembly(ws, name);
      assembly.setVariable(var);
      assembly.setPixelOffset(new Point(25, 25));
      AssetEventUtil.adjustAssemblyPosition(assembly, ws);
      ws.addAssembly(assembly);
      return warning;
   }

   // ---------------------------------------------------------------------------
   // Query execution plan (read-only)
   // ---------------------------------------------------------------------------

   /**
    * Returns the query plan of a worksheet table: the same plan tree the Composer's
    * "Show Plan..." dialog shows (what actually runs, with worksheet conditions, merged
    * joins and the in-memory steps), plus the stored SQL text of a SQL-bound table.
    *
    * @param sessionToken the token obtained at join time
    * @param table        the table assembly name
    * @param user         the authenticated agent principal
    * @return {@code table}; {@code sql}, the stored SQL of a SQL-bound table ({@code ""}
    *         otherwise); {@code plan}, the runtime plan tree or {@code null} when the table
    *         has none (then {@code message}, or {@code planError} when building it failed)
    * @throws ResponseStatusException (404) if the worksheet has no table of that name
    */
   @GetMapping("/api/wiz/v1/agent/worksheet/{sessionToken}/query-plan")
   public Map<String, Object> getQueryPlan(@PathVariable String sessionToken,
                                            @RequestParam String table,
                                            Principal user)
      throws PairingException
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);
      WorksheetEditService.ResolvedSession resolved =
         editService.resolveWithSession(sessionToken, user);
      Worksheet ws = resolved.rws().getWorksheet();
      Assembly a = ws.getAssembly(table);

      if(!(a instanceof TableAssembly)) {
         throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                                           "Table '" + table + "' not found in the worksheet");
      }

      // the stored SQL is cheap and always returned: preview_worksheet_data's failure hint
      // reads it to tell a SQL-bound table from the rest
      String sqlStr = "";

      if(a instanceof SQLBoundTableAssembly sqlTable) {
         SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) sqlTable.getInfo();

         if(info.getQuery() != null && info.getQuery().getSQLDefinition() != null &&
            info.getQuery().getSQLDefinition().getSQLString() != null)
         {
            sqlStr = info.getQuery().getSQLDefinition().getSQLString();
         }
      }

      Map<String, Object> result = new LinkedHashMap<>();
      result.put("table", table);
      result.put("sql", sqlStr);

      // best effort: a table whose plan cannot be built must still answer with its sql
      try {
         // ShowPlanService decodes the name, as the Composer sends it encoded
         QueryTreeModel.QueryNode plan =
            showPlanServiceProxy.showPlan(resolved.runtimeId(), Tool.byteEncode(table), user);
         result.put("plan", plan);

         if(plan == null) {
            result.put("message", "No query plan is available for this table.");
         }
      }
      catch(Exception e) {
         LOG.warn("Failed to build the query plan of table {}", table, e);
         result.put("plan", null);
         result.put("planError", e.getMessage() != null ? e.getMessage() : e.toString());
      }

      return result;
   }

   // ---------------------------------------------------------------------------
   // Worksheet properties endpoint
   // ---------------------------------------------------------------------------

   public record WorksheetPropertiesRequest(String alias, String description) {}

   /**
    * Read worksheet-level properties.
    *
    * <p>The read counterpart of {@link #setProperties}. Without it an agent could set a
    * worksheet's display name or description but never read, verify or report the current value,
    * only overwrite it blindly -- and {@code /model} carries none of these fields.
    *
    * @param sessionToken the token obtained at join time
    * @param user         the authenticated agent principal
    * @return the sheet's name, alias, description and data-source flag
    * @throws PairingException if the session is invalid/expired or the runtime is not found
    */
   @GetMapping("/api/wiz/v1/agent/worksheet/{sessionToken}/properties")
   public WorksheetPropertiesModel getProperties(@PathVariable String sessionToken, Principal user)
      throws PairingException
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);
      RuntimeWorksheet rws = editService.resolve(sessionToken, user);
      return readService.readProperties(rws);
   }

   /**
    * Copies the worksheet's alias/description onto the entry that is about to be saved,
    * mirroring SaveWorksheetDialogService. A null value (never set, or a re-opened worksheet
    * whose info is not persisted) falls back to what the session's own entry carries, so a
    * Save-As of a re-opened worksheet keeps them; for an in-place save the target already is
    * that entry and is left untouched.
    */
   private static void copyInfoToEntry(WorksheetInfo winfo, AssetEntry sessionEntry,
                                       AssetEntry target)
   {
      String alias = winfo == null ? null : winfo.getAlias();
      String description = winfo == null ? null : winfo.getDescription();

      if(alias == null && target != sessionEntry) {
         alias = sessionEntry.getAlias();
      }

      if(description == null && target != sessionEntry) {
         description = sessionEntry.getProperty("description");
      }

      if(alias != null) {
         target.setAlias(alias);
      }

      if(description != null) {
         target.setProperty("description", description);
      }
   }

   /**
    * Update worksheet-level properties (alias and description).
    */
   @PostMapping("/api/wiz/v1/agent/worksheet/{sessionToken}/properties")
   public void setProperties(@PathVariable String sessionToken,
                             @RequestBody WorksheetPropertiesRequest body,
                             Principal user) throws Exception
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);
      editService.applyOnRuntime(sessionToken, user, rws -> {
         WorksheetInfo winfo = rws.getWorksheet().getWorksheetInfo();
         // winfo is not persisted; the toolbar Save writes rws.getEntry(), so keep it in step
         AssetEntry entry = rws.getEntry();

         if(body.alias() != null) {
            // L2-Group9: assetEntryBannedCharacters/assetNameStartWithCharDigit are Angular-
            // only -- not even WorksheetPropertyDialogService.process() re-validates today.
            // Calling the same static guard from both places closes the gap for the native
            // path and this agent path in one change, instead of a wiz-only reimplementation.
            try {
               inetsoft.web.composer.ws.dialog.WorksheetPropertyDialogService
                  .requireValidAlias(body.alias());
            }
            catch(inetsoft.util.MessageException e) {
               throw new PairingException(e.getMessage());
            }

            winfo.setAlias(body.alias());
            entry.setAlias(body.alias());
         }

         if(body.description() != null) {
            winfo.setDescription(body.description());
            entry.setProperty("description", body.description());
         }

         return null;
      });
   }

   // ---------------------------------------------------------------------------
   // Variables endpoint
   // ---------------------------------------------------------------------------

   /**
    * @param choices the variable's enumerated "Values" picker (embedded list or query
    *               source), or {@code null} for a free-form value
    * @param defaultValueType {@code "value"} (or {@code null}) / {@code "expression"}; see
    *               {@link WorksheetVariableDefault}
    * @param none   {@code true} stores no default
    */
   public record VariableRequest(String name, String type, String label, String defaultValue,
                                 WorksheetMutationSupport.VariableChoicesSpec choices,
                                 String defaultValueType, Boolean none)
   {
      public VariableRequest(String name, String type, String label, String defaultValue,
                             WorksheetMutationSupport.VariableChoicesSpec choices)
      {
         this(name, type, label, defaultValue, choices, null, null);
      }
   }

   /**
    * Add a user variable to the worksheet.
    */
   @PostMapping("/api/wiz/v1/agent/worksheet/{sessionToken}/variable")
   public ResponseEntity<EditResponse> addVariable(@PathVariable String sessionToken,
                                                   @RequestBody VariableRequest body,
                                                   Principal user) throws Exception
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);

      if(body.name() == null || body.name().isBlank()) {
         throw new PairingException("Variable name is required.");
      }

      String[] warningHolder = new String[1];

      editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         boolean declaredBefore = declaredVariableNames(ws).contains(body.name().toLowerCase());
         warningHolder[0] = createVariable(ws, body.name(), body.type(), body.label(),
                                           body.defaultValue(), body.choices(),
                                           body.defaultValueType(), body.none());

         if(!declaredBefore) {
            purgeStaleVariableValue(rws, body.name());
         }

         return null;
      });

      // 200 with the warning in the edit response's own "note" channel, else the empty 204 this
      // endpoint always returned.
      return warningHolder[0] == null
         ? ResponseEntity.noContent().build()
         : ResponseEntity.ok(new EditResponse(null, null, null, warningHolder[0], null));
   }

   // ---------------------------------------------------------------------------
   // SQL query table endpoint
   // ---------------------------------------------------------------------------

   /**
    * Request body for creating a SQL query table.
    *
    * @param datasource the JDBC datasource name (must already be configured in StyleBI)
    * @param sql        the SQL query string
    * @param name       optional assembly name (auto-generated if omitted)
    */
   public record SqlQueryRequest(String datasource, String sql, String name) {}

   /**
    * Response from creating a SQL query table.
    *
    * @param tableName               the assembly name of the newly created table
    * @param undeclaredVariables     {@code $(name)} references found in the SQL text that the
    *                                worksheet has no matching variable for yet (L2 parity
    *                                finding: the native SQL Query dialog surfaces these via
    *                                {@code refreshVariables}' collect-variables prompt; this
    *                                agent path has no dialog to prompt, so it reports them here
    *                                instead). Empty when the SQL has none, or when every
    *                                referenced name is already a worksheet variable.
    * @param variablesNeedingValues  {@code $(name)} references that ARE declared worksheet
    *                                variables but have no explicit session value yet (WBS-059,
    *                                live-JVM-debugger-confirmed): a condition bound to one of
    *                                these is silently dropped entirely from the query -- not
    *                                merely left unfiltered -- until {@code set_variable_values}
    *                                is called for it. Distinct from {@code undeclaredVariables},
    *                                which is a real gap (no matching variable exists at all);
    *                                this is expected state for a brand-new variable, but still
    *                                worth surfacing so a subsequent {@code preview_worksheet_data}
    *                                call on this table isn't mistaken for a genuinely-filtered
    *                                result.
    * @param warnings                columns whose data type could not be determined (left as
    *                                string), e.g. computed columns in SQL with {@code $(var)}
    *                                references where result metadata is unavailable. Empty when
    *                                every column was typed.
    */
   public record SqlQueryResponse(String tableName, List<String> undeclaredVariables,
                                   List<String> variablesNeedingValues,
                                   List<String> warnings) {}

   private static final java.util.regex.Pattern SELECT_WILDCARD = java.util.regex.Pattern.compile(
      "(?i)(?:\\bselect|,)\\s*(?:distinct\\s+)?(?:(?:[\\w\"]++|\\$\\(@[^()]++\\))\\.)*+\\*\\s*(?:,|\\bfrom\\b)");

   private static final java.util.regex.Pattern QUOTED_LITERAL =
      java.util.regex.Pattern.compile("'[^']*+(?:''[^']*+)*+'");

   private static final java.util.regex.Pattern SQL_TOKEN = java.util.regex.Pattern.compile(
      "\\$\\(@[^()]*+\\)|\\(|\\)|,|;|[A-Za-z_]+");

   /**
    * True when a {@code $(@var)} sits in a FROM/JOIN table list at any nesting level. A table
    * list runs from FROM/JOIN until a clause keyword; an ON condition ends at the next comma or
    * JOIN at its own level, so a comma-joined table after ON is a table position again.
    */
   private static boolean hasPlaceholderTable(String sql) {
      final int none = 0, table = 1, cond = 2;
      java.util.ArrayDeque<Integer> stack = new java.util.ArrayDeque<>();
      int state = none;
      java.util.regex.Matcher m = SQL_TOKEN.matcher(sql);

      while(m.find()) {
         String t = m.group();

         if(t.startsWith("$(@")) {
            if(state == table) {
               return true;
            }
         }
         else if("(".equals(t)) {
            stack.push(state);
            state = none;
         }
         else if(")".equals(t)) {
            state = stack.isEmpty() ? none : stack.pop();
         }
         else if(",".equals(t)) {
            state = state == cond ? table : state;
         }
         else if(";".equals(t)) {
            state = none;
         }
         else {
            switch(t.toLowerCase()) {
            case "from":
            case "join":
               state = table;
               break;
            case "on":
               state = cond;
               break;
            case "where":
            case "group":
            case "having":
            case "order":
            case "union":
            case "intersect":
            case "except":
            case "limit":
            case "offset":
            case "fetch":
            case "select":
               state = none;
               break;
            default:
               break;
            }
         }
      }

      return false;
   }

   /**
    * Bug #79707: a wildcard select over a {@code $(@var)} raw-text table placeholder cannot be
    * expanded because the table name is unresolved at parse time, so the parse fails and no
    * columns can be derived. Returns a message naming that cause, or null when the SQL is not
    * that shape (so genuine syntax errors keep the generic message).
    */
   static String wildcardOverRawTextPlaceholderMessage(String sql) {
      if(sql == null || !sql.contains("$(@")) {
         return null;
      }

      // Bug #80180: only a placeholder in a table position (FROM/JOIN list) or used as a
      // wildcard qualifier makes the wildcard unexpandable; one in a value position
      // (WHERE x = $(@n)) leaves a literal table that is resolved normally.
      String masked = QUOTED_LITERAL.matcher(sql).replaceAll("''");
      java.util.regex.Matcher wildcard = SELECT_WILDCARD.matcher(masked);
      boolean hasWildcard = false;
      boolean placeholderPosition = false;
      int pos = 0;

      // a match consumes its trailing comma, which the next wildcard needs as its prefix
      while(!placeholderPosition && pos <= masked.length() && wildcard.find(pos)) {
         hasWildcard = true;
         placeholderPosition = wildcard.group().contains("$(@");
         pos = Math.max(wildcard.end() - 1, wildcard.start() + 1);
      }

      if(!hasWildcard) {
         return null;
      }

      placeholderPosition = placeholderPosition || hasPlaceholderTable(masked);

      if(!placeholderPosition) {
         return null;
      }

      return "A wildcard (SELECT * / t.*) cannot be expanded when the table is a raw-text "
         + "$(@var) placeholder, because the table name is not known at parse time. List the "
         + "columns explicitly, or use the literal table name.";
   }

   /**
    * Create a new SQL query table assembly in the worksheet.
    *
    * <p>The agent supplies a JDBC datasource name and a freeform SQL string. The endpoint
    * creates a {@link SQLBoundTableAssembly} with a {@link JDBCQuery}, parses the SQL,
    * initialises column selection, and positions the assembly on the canvas.</p>
    *
    * @param sessionToken the token obtained at join time
    * @param body         datasource, sql, and optional name
    * @param user         the authenticated agent principal
    * @return the assembly name of the new table
    * @throws PairingException if the session is invalid, the datasource is not found,
    *                          or the SQL cannot be parsed
    */
   @PostMapping("/api/wiz/v1/agent/worksheet/{sessionToken}/sql-query")
   public SqlQueryResponse addSqlQuery(@PathVariable String sessionToken,
                                       @RequestBody SqlQueryRequest body,
                                       Principal user) throws Exception
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);

      if(body.datasource() == null || body.datasource().isBlank()) {
         throw new PairingException("datasource is required.");
      }

      if(body.sql() == null || body.sql().isBlank()) {
         throw new PairingException("sql is required.");
      }

      // Verify ACCESS permission on freeform SQL ("Visual Composer -> Free Form SQL"),
      // mirroring the check performed for the SQL query dialog (SQLQueryDialogController /
      // SQLQueryDialogService).
      if(!securityEngine.checkPermission(user, ResourceType.FREE_FORM_SQL, "*", ResourceAction.ACCESS)) {
         throw new SecurityException(
            Catalog.getCatalog().getString("composer.authorization.permissionDenied"));
      }

      // Verify READ permission on the datasource before resolving/querying it,
      // mirroring the check in addLogicalModelTable().
      if(!dataSourceService.checkPermission(body.datasource(), ResourceAction.READ, user)) {
         throw new PairingException(
            "Access denied: no READ permission on datasource " + body.datasource());
      }

      XDataSource xds;

      try {
         xds = xrepository.getDataSource(body.datasource());
      }
      catch(Exception e) {
         throw new PairingException("Datasource not found: " + body.datasource());
      }

      if(xds == null) {
         throw new PairingException("Datasource not found: " + body.datasource());
      }

      if(!(xds instanceof JDBCDataSource)) {
         throw new PairingException(
            "Datasource '" + body.datasource() + "' is not a JDBC datasource.");
      }

      return editService.applyOnRuntime(sessionToken, user, rws -> {
         Worksheet ws = rws.getWorksheet();
         String tableName = body.name() != null && !body.name().isBlank()
            ? body.name()
            : AssetUtil.getNextName(ws, AbstractSheet.TABLE_ASSET);

         // Same caller-supplied-name-used-verbatim gap as createEmbeddedTable: this dedicated
         // /sql-query endpoint's 'name' never goes through AssetUtil.normalizeTable, so it needs
         // its own check for the unescaped-CDATA write path. See requireStorableName's javadoc.
         WorksheetEditService.Editor.requireStorableName(tableName, "A table name");

         SQLBoundTableAssembly assembly = new SQLBoundTableAssembly(ws, tableName);
         WorksheetEditService.Editor.requireNoNameCollision(assembly, ws);

         // Build the JDBCQuery with freeform SQL.
         JDBCQuery query = new JDBCQuery();
         query.setUserQuery(true);

         query.setDataSource(xds);

         UniformSQL sql = new UniformSQL();
         sql.setDataSource((JDBCDataSource) xds);

         // setSQLString() with parseSQL=true fires an async parse on a background thread
         // and notifies the monitor when done. We wait up to 10s — the same timeout used
         // by SQLQueryDialogService. This does hold the HTTP thread for that duration, but
         // SQL parsing is bounded by the JDBC metadata call and is not a hot path.
         //
         // Known race: if the background thread completes and calls notify() before this
         // thread reaches wait(), the notification is silently lost and the wait() runs
         // for the full 10s. Under normal load this is rare (background parse takes at
         // least a round-trip to the JDBC driver). The subsequent empty-column check
         // will surface a timeout as a descriptive error rather than silently succeeding.
         try {
            synchronized(sql) {
               sql.setParseSQL(true);
               sql.setSQLString(body.sql(), true);
               sql.wait(10_000);
            }
         }
         catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PairingException("SQL parsing was interrupted.");
         }

         query.setSQLDefinition(sql);

         SQLBoundTableAssemblyInfo info =
            (SQLBoundTableAssemblyInfo) assembly.getInfo();
         info.setQuery(query);
         info.setSourceInfo(new SourceInfo(
            SourceInfo.PHYSICAL_TABLE, body.datasource(), body.datasource()));

         positionBelowExisting(ws, assembly);
         assembly.setSQLEdited(true);

         // Populate columns from the parsed SQL or by executing the query.
         // initColumnSelection does NOT work for SQL-edited assemblies;
         // we must use QueryManagerService.getColumnSelection() instead
         // (same approach as SQLQueryDialogService.setUpTableWithSQLString).
         // Validate before adding to the worksheet so a broken assembly is
         // never left in the model on failure.
         Object metaSession =
            new DefaultMetaDataProvider(xrepository).getSession();
         JDBCUtil.fixUniformSQLInfo(
            sql, xrepository, metaSession,
            (JDBCDataSource) query.getDataSource());
         ColumnSelection columns = queryManagerService.getColumnSelection(
            query, new VariableTable(), assembly, metaSession, null);

         if(columns == null || columns.getAttributeCount() == 0) {
            String wildcardMsg = wildcardOverRawTextPlaceholderMessage(body.sql());

            if(wildcardMsg != null) {
               throw new PairingException(wildcardMsg);
            }

            // Bug #80023, an unresolved wildcard (e.g. its table doesn't exist) forces
            // getParseResult() to PARSE_FAILED too (Bug #77617), so that alone no longer
            // tells a genuine grammar failure apart from this case; fall through to the
            // driver-error/generic branch below instead of the syntax-error message.
            if(sql.getParseResult() == UniformSQL.PARSE_FAILED && !sql.isWildcardUnresolved()) {
               throw new PairingException(
                  "SQL could not be parsed — check syntax (punctuation, keywords, clause structure).");
            }

            Exception driverError = query.getLastQueryError();

            if(driverError != null && driverError.getMessage() != null) {
               throw new PairingException(
                  "SQL is syntactically valid but could not be resolved against the datasource: "
                  + driverError.getMessage() + " — check table/column references.");
            }

            throw new PairingException(
               "SQL could not be parsed or no columns detected — check syntax and table references.");
         }

         // Bug #80178: see editSqlQuery, same swallow point for explicit columns.
         query.setLastQueryError(null);
         List<String> untypedColumns = WorksheetMutationSupport.applySqlResultTypes(
            columns, query, sql, metaSession);
         String missingTable = WorksheetMutationSupport.missingTableRefusal(
            query.getLastQueryError(), body.sql());

         if(missingTable != null) {
            throw new PairingException(missingTable);
         }

         List<String> sqlWarnings = WorksheetMutationSupport.untypedColumnWarnings(untypedColumns);
         WorksheetMutationSupport.sanitizeSqlColumnNames(columns);
         WorksheetMutationSupport.sanitizeSqlSelectionAliases(sql);
         assembly.setColumnSelection(columns);
         ws.addAssembly(assembly);

         // the variable scans run against the live worksheet, so the new table has to be in it
         // first; a failure there must not leave the half-added table behind
         try {
            return new SqlQueryResponse(tableName, detectUndeclaredVariables(rws),
               detectVariablesNeedingSessionValue(rws), sqlWarnings);
         }
         catch(Throwable e) {
            ws.removeAssembly(tableName);
            throw e;
         }
      });
   }

   /**
    * Request body for editing a SQL query table's SQL text.
    *
    * @param table      the assembly name of the existing SQL-bound table to edit
    * @param expression the new SQL string
    */
   public record EditSqlQueryRequest(String table, String expression, Boolean confirmed) {}

   /**
    * Replace the SQL query on an existing SQL-bound table assembly.
    *
    * <p>Own bespoke endpoint mirroring {@link #addSqlQuery}'s shape, rather than going through
    * the shared void {@link #edit} dispatcher, so the response can carry
    * {@code undeclaredVariables} back to the caller. {@code edit_sql_query} was already
    * dispatched to {@link #editSqlQuery} via its own early-return branch in {@link #editOp}
    * rather than the generic Editor/dispatch pipeline, so this adds no risk to the other ops
    * still served by {@link #edit}.</p>
    *
    * @param sessionToken the token obtained at join time
    * @param body         the existing SQL-bound assembly name, the new SQL string, and whether a
    *                     prior refusal naming a saved dependent (Bug #80035) has been confirmed
    * @param user         the authenticated agent principal
    * @return the assembly name and any undeclared {@code $(name)} variables the new SQL
    *         references
    * @throws PairingException if the session is invalid, the table is not SQL-bound, or the
    *                          SQL cannot be parsed
    */
   @PutMapping("/api/wiz/v1/agent/worksheet/{sessionToken}/sql-query")
   public SqlQueryResponse editSqlQuery(@PathVariable String sessionToken,
                                         @RequestBody EditSqlQueryRequest body,
                                         Principal user) throws Exception
   {
      requireEnabled();
      requireWholeSheetSession(sessionToken, user);
      return editSqlQuery(sessionToken, body.table(), body.expression(), user,
                          Boolean.TRUE.equals(body.confirmed()));
   }

   /**
    * Detects {@code $(name)} references in the worksheet's SQL-bound tables that have no
    * matching declared variable yet, using the same detection the native SQL Query dialog's
    * {@code refreshVariables} call performs (it additionally pops a collect-variables dialog for
    * a human to fill in; there is no dialog here, so the caller gets the names back instead).
    * L2 parity finding: {@code addSqlQuery}/{@code editSqlQuery} previously never called this at
    * all, so a `$(var)` typo or an intentionally-undeclared variable silently filtered nothing
    * with no error or signal of any kind.
    */
   private List<String> detectUndeclaredVariables(RuntimeWorksheet rws) {
      WSCollectVariablesCommand command = WorksheetEventUtil.refreshVariables(
         rws, worksheetService, false);

      if(command == null) {
         return List.of();
      }

      Worksheet ws = rws.getWorksheet();
      List<String> names = new ArrayList<>();

      for(VariableAssemblyModelInfo info : command.varInfos()) {
         String name = info.getName();

         // WSCollectVariablesCommand also lists variables that ARE declared (a
         // DefaultVariableAssembly exists, possibly with a default value) but simply have no
         // explicit value yet in this session's AssetQuerySandbox VariableTable -- that's a
         // "needs set_variable_values before a non-default value is desired" signal, not
         // "undeclared". Only a name with no matching assembly at all is genuinely undeclared
         // (e.g. a typo'd $(name) with no add_variable call behind it).
         if(!isDeclaredVariable(ws, name)) {
            names.add(name);
         }
      }

      return names;
   }

   /**
    * Names of variables referenced by SQL-bound tables that ARE declared (a
    * {@link DefaultVariableAssembly} exists) but have no explicit session value yet in this
    * runtime's {@code AssetQuerySandbox}. Unlike {@link #detectUndeclaredVariables}, these are
    * not reported as an error -- they are the exact opposite half of the same
    * {@link WSCollectVariablesCommand#varInfos()} list. Callers use this to warn that a query
    * condition bound to one of these variables will be silently dropped (not applied) by
    * {@code JDBCHandler}/{@code XUtil.validateConditions} until {@code set_variable_values} is
    * called, rather than falling back to the variable's declared default.
    */
   private List<String> detectVariablesNeedingSessionValue(RuntimeWorksheet rws) {
      WSCollectVariablesCommand command = WorksheetEventUtil.refreshVariables(
         rws, worksheetService, false);

      if(command == null) {
         return List.of();
      }

      Worksheet ws = rws.getWorksheet();
      List<String> names = new ArrayList<>();

      for(VariableAssemblyModelInfo info : command.varInfos()) {
         String name = info.getName();

         if(isDeclaredVariable(ws, name)) {
            names.add(name);
         }
      }

      return names;
   }

   // ---------------------------------------------------------------------------
   // Inner types
   // ---------------------------------------------------------------------------

   /**
    * Minimal response returned by the {@link #join} endpoint.
    *
    * @param sessionToken  reusable token for subsequent calls
    * @param runtimeId     server-side runtime identifier of the worksheet
    * @param ownerIdentity identity key of the browser user who owns the runtime
    */
   /**
    * @param sheetType     the runtime's own type, {@code viewsheet} or {@code worksheet} — NOT the
    *                      plugin that asked. Binding and script both drive a viewsheet runtime, and
    *                      without this the client had to label the session from its own name, which is
    *                      how one open viewsheet came to hold several unrelated sessions.
    * @param editorContext the script/formula location this session is scoped to, or {@code null}
    *                      for a whole-sheet ("Connect to Claude" toolbar) session
    * @param sheetLabel    best-effort human-readable label for the sheet (e.g. its Composer tab
    *                      title), sourced from {@code AssetEntry.toView()} — {@code null} if it
    *                      could not be resolved
    * @param concurrentSessionCount how many sessions (including this one) are live on the exact
    *                      same runtime right now (PSM-001 Change B) — self-inclusive, so a solo
    *                      join reports {@code 1}, never {@code 0}; advisory only, never a reason
    *                      this join itself would be refused
    */
   public record JoinResponse(String sessionToken, String runtimeId, String ownerIdentity,
                              String sheetType, EditorContext editorContext, String sheetLabel,
                              Integer concurrentSessionCount) {}

   // ---------------------------------------------------------------------------
   // Exception handling
   // ---------------------------------------------------------------------------

   @ExceptionHandler(ResponseStatusException.class)
   public ResponseEntity<Map<String, String>> handleResponseStatusException(ResponseStatusException e) {
      String reason = e.getReason() != null ? e.getReason() : e.getMessage();
      LOG.warn("Rejecting request: {} ({})", reason, e.getStatusCode());
      Map<String, String> body = new LinkedHashMap<>();
      body.put("error", reason);
      return ResponseEntity.status(e.getStatusCode()).body(body);
   }

   @ExceptionHandler(PairingException.class)
   public ResponseEntity<Map<String, String>> handlePairingException(PairingException e) {
      HttpStatus status = switch(e.getKind()) {
         case SESSION_EXPIRED  -> HttpStatus.NOT_FOUND;
         case USER_MISMATCH,
              FEATURE_DISABLED,
              VIEWER_MODE      -> HttpStatus.FORBIDDEN;
         case RATE_LIMITED     -> HttpStatus.TOO_MANY_REQUESTS;
         case INTERNAL        -> HttpStatus.INTERNAL_SERVER_ERROR;
         default              -> HttpStatus.BAD_REQUEST;
      };
      Map<String, String> body = new LinkedHashMap<>();
      body.put("error", e.getMessage());
      body.put("errorCode", e.getKind().name());
      return ResponseEntity.status(status).body(body);
   }

   @ExceptionHandler(MaxUploadSizeExceededException.class)
   public ResponseEntity<Map<String, String>> handleMaxUploadSizeException(
      MaxUploadSizeExceededException e)
   {
      Map<String, String> body = new LinkedHashMap<>();
      body.put("error", "Request body too large");
      return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(body);
   }

   // ---------------------------------------------------------------------------
   // Dependencies
   // ---------------------------------------------------------------------------

   private final SheetAgentFeature feature;
   private final SheetJoinService joinService;
   private final SheetSessionService sessionService;
   private final WorksheetReadService readService;
   private final WorksheetEditService editService;
   private final WorksheetService worksheetService;
   private final WorksheetPreviewService previewService;
   private final SheetAgentBroadcastService broadcast;
   private final XRepository xrepository;
   private final AssetRepository assetRepository;
   private final inetsoft.web.wiz.service.MetadataApiService metadataApiService;
   private final QueryManagerService queryManagerService;
   private final LayoutGraphService layoutGraphService;
   private final DataSourceService dataSourceService;
   private final SecurityEngine securityEngine;
   private final RenameTransformHandler renameTransformHandler;
   private final SheetOpenService openService;
   private final AssetDataCache assetDataCache;
   private final AssemblyConditionDialogServiceProxy dialogServiceProxy;
   private final ShowPlanServiceProxy showPlanServiceProxy;
   private final RawDataService rawDataService;
   private static final Logger LOG = LoggerFactory.getLogger(WorksheetAgentController.class);

   // Mirrors ViewsheetEditService.TABLE_WARM_MAX_ATTEMPTS/TABLE_WARM_RETRY_SLEEP_MS: the same
   // "how long is acceptable to make a caller wait before answering retry-after" ceiling used
   // for refreshData's explicit single-table warm-up (see RenderWaitSupport.awaitOrRetry above).
   private static final int TABLE_WARM_MAX_ATTEMPTS = 4;
   private static final long TABLE_WARM_RETRY_SLEEP_MS = 500;

   // Bug #80102: refresh_data {table} clears the table's caches before every attempt, so a retry
   // after a timeout restarts a cold read rather than finding the previous attempt's result. A
   // datasource whose cold read exceeds the shared 2s cap above (e.g. Cassandra, which builds a
   // new CqlSession per query) therefore never converged. This call alone gets a larger bounded
   // wait. It stays under the plugin client's 30s request timeout (wizClient), which also has to
   // cover the uncapped column-selection probe that runs before this wait.
   static final long DEFAULT_REFRESH_DATA_TABLE_WAIT_MS = 15_000;

   // Package-private and mutable only so tests can shrink the wait instead of sleeping 15s.
   static volatile long refreshDataTableWaitMs = DEFAULT_REFRESH_DATA_TABLE_WAIT_MS;

   /** Bug #78527: ends edit_sql_query's dropped-column refusal. */
   private static final String SQL_EDIT_LOSS_REMEDY =
      "Keep these columns, under the same names (an alias is enough), in the query, or remove " +
      "or rewrite those dependents first. Nothing was changed.";

   /** Closes the tabular add_table/edit_table empty-probe refusals when no cause is known. */
   private static final String PROBE_GENERIC_ADVICE =
      "Check the parameter values and datasource credentials -- see the server log for the " +
      "cause.";

   /**
    * The single-line refusal of a tabular add_table/edit_table probe that produced no columns.
    * The three signals that say why are disjoint: a load error is named in the lead, a timeout or
    * connector message closes via {@link TabularProbeCause#advice}, and a request that succeeded
    * with zero rows says so instead of sending the caller to credentials.
    *
    * <p>Bug #79637: when the query references worksheet variables, those are named too. A variable
    * with no value is always called out (an empty substitution can cause a failure of any kind),
    * and the response-shape clause or the connector's own message, when present, is kept after it.
    * A set variable that matched no rows is reported only when nothing else explains the empty
    * result (no load error, no connector message, no timeout): it then replaces the generic
    * credentials advice, which is the only signal a connector that records no response shape
    * (Mongo) gives.</p>
    *
    * @param lead  the caller's subject and "returned no columns".
    * @param echoes what the caller sent, each part starting with ". ".
    */
   static String emptyColumnsRefusal(TabularQuery query, RuntimeWorksheet rws, Object loadError,
                                     TabularProbeCause cause, String lead, String echoes)
   {
      String zeroRows = TabularProbeCause.zeroRowsClause(query, loadError, cause);
      List<String> unset = new ArrayList<>();
      List<String> set = new ArrayList<>();

      if(!cause.isTimeout()) {
         probeVariableState(query, rws, unset, set);
      }

      boolean unexplained = loadError == null && cause.detail().isEmpty() && !cause.isTimeout();
      StringBuilder closing = new StringBuilder();

      if(!unset.isEmpty()) {
         closing.append("The query references worksheet variable(s) ").
            append(String.join(", ", unset)).
            append(" with no value; an unset variable is substituted as an empty value (or null)").
            append(", so the query may match nothing. Call set_variable_values first, then ").
            append("retry. ");
      }

      String setClause = set.isEmpty() ? "" :
         "The query returned no rows with the current variable values " +
         String.join(", ", set) + "; adjust the value(s) or the query.";

      if(zeroRows != null) {
         closing.append("The request ").append(zeroRows).append(cause.detail());

         if(!setClause.isEmpty()) {
            closing.append(" ").append(setClause);
         }
      }
      else if(unexplained && !setClause.isEmpty()) {
         closing.append(setClause);
      }
      else if(unexplained && !unset.isEmpty()) {
         // the unset-variable sentence above already is the explanation
      }
      else {
         closing.append(cause.advice(PROBE_GENERIC_ADVICE));
      }

      return TabularProbeCause.singleLine(
         lead + (loadError == null ? "" : " (" + loadError + ")") + echoes + ". " +
         closing.toString().trim());
   }

   /**
    * Splits the worksheet variables the query references into those with no value in the
    * session's variable table and those with one, formatted as {@code name=value}.
    */
   private static void probeVariableState(TabularQuery query, RuntimeWorksheet rws,
                                          List<String> unset, List<String> set)
   {
      VariableTable vars = probeVariables(rws);

      for(UserVariable var : TabularUtil.findVariables(query, true)) {
         String name = var.getName();
         Object value = null;

         try {
            value = vars.get(name);
         }
         catch(Exception ignore) {
            // an unreadable value is reported like an unset one
         }

         if(value == null) {
            if(!unset.contains(name)) {
               unset.add(name);
            }
         }
         else if(set.stream().noneMatch(e -> e.startsWith(name + "="))) {
            set.add(name + "=" + describeVariableValue(value));
         }
      }
   }

   private static String describeVariableValue(Object value) {
      String text = value instanceof Object[] ? Arrays.toString((Object[]) value) :
         String.valueOf(value);

      return text.length() > 80 ? text.substring(0, 80) + "..." : text;
   }

   /** Bug #78527: ends edit_table's dropped-column refusal. */
   private static final String TABULAR_EDIT_LOSS_REMEDY =
      "Keep these columns, under the same names, in the table's output, or remove or rewrite " +
      "those dependents first. Nothing was changed.";
}
