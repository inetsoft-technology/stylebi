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
package inetsoft.web.wiz.script;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.IdentityID;
import inetsoft.uql.XPrincipal;
import inetsoft.web.wiz.WizUtil;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.web.wiz.pairing.*;
import inetsoft.web.wiz.script.model.FunctionSignature;
import inetsoft.web.wiz.script.model.ScriptContext;
import inetsoft.web.wiz.script.model.ScriptExecResult;
import inetsoft.web.wiz.script.model.ScriptInfo;
import inetsoft.web.wiz.script.model.ScriptTargetsResponse;
import inetsoft.web.wiz.script.model.ScriptWriteResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * REST controller that exposes viewsheet script editing capabilities to the wiz sheet agent.
 *
 * <p>Mirrors {@code WorksheetAgentController}'s shape, scoped to script read/write/execute
 * instead of worksheet structural mutation. All endpoints except {@link #detach} are protected
 * by the {@link SheetAgentFeature} flag; a disabled flag returns {@code 403 Forbidden}.</p>
 *
 * <p>URL prefix: {@code /api/wiz/v1/agent/script}</p>
 */
@RestController
public class ViewsheetAgentController {
   private static final Logger LOG = LoggerFactory.getLogger(ViewsheetAgentController.class);

   @Autowired
   public ViewsheetAgentController(SheetAgentFeature feature,
                                   SheetJoinService joinService,
                                   SheetSessionService sessionService,
                                   ScriptEditService editService,
                                   ScriptReadService readService,
                                   ScriptExecuteService executeService,
                                   ScriptStateRefreshService stateRefreshService,
                                   ScriptContextService contextService,
                                   ScriptApiService apiService,
                                   ScriptImageService imageService,
                                   ViewsheetService viewsheetService,
                                   SheetAgentBroadcastService broadcast)
   {
      this.feature = feature;
      this.joinService = joinService;
      this.sessionService = sessionService;
      this.editService = editService;
      this.readService = readService;
      this.executeService = executeService;
      this.stateRefreshService = stateRefreshService;
      this.contextService = contextService;
      this.apiService = apiService;
      this.imageService = imageService;
      this.viewsheetService = viewsheetService;
      this.broadcast = broadcast;
   }

   // ---------------------------------------------------------------------------
   // Endpoints
   // ---------------------------------------------------------------------------

   /**
    * Join a viewsheet script session using a single-use pairing code.
    *
    * <p>Note: {@code code} is a query param (not a JSON body) — the wiz-services proxy calls
    * this with {@code POST ...?code=...}.</p>
    */
   @PostMapping("/api/wiz/v1/agent/script/join")
   public JoinResponse join(@RequestParam(required = false) String code, Principal user) throws PairingException {
      requireEnabled();
      SheetJoinService.JoinOutcome outcome = joinService.join(code, user);
      JoinSession session = outcome.session();
      return new JoinResponse(session.sessionToken(), session.runtimeId(), session.ownerIdentity(),
                              session.sheetType().name().toLowerCase(), session.editorContext(),
                              outcome.sheetLabel(), outcome.concurrentSessionCount());
   }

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

   /**
    * @param editorContext the session's CURRENT scope -- {@code null} for whole-sheet -- read
    *                      fresh from the live {@link JoinSession} on every call, never cached.
    * @param followFocusEnabled whether Follow Focus is opted in for this session (see
    *                      {@code SheetSessionService.setFollowFocus}).
    * @param unsavedChanges {@code true} when the runtime viewsheet's undo position differs from
    *                      its save point (the test behind the Composer tab's "*"), or when the
    *                      sheet has never been saved (temporary scope), so the Viewer still shows
    *                      the last saved version, or nothing. Reads only the viewsheet's own undo
    *                      stack: an edit made solely in a print or device layout uses a separate
    *                      stack and is not reflected.
    */
   public record SessionInfo(String runtimeId, String sheetType, EditorContext editorContext,
                             boolean followFocusEnabled, boolean unsavedChanges) {}

   /**
    * Reports this session's OWN current scope, resolved fresh from the live {@link JoinSession}
    * on every call.
    *
    * <p>Exists because Follow Focus ({@code SheetSessionService.retarget}/{@code popFocus}) can
    * move a session's target without the agent doing anything -- there is no server-to-agent
    * push channel a headless HTTP client can listen on, unlike the browser's STOMP
    * {@code focusChanged} broadcast (see {@code SheetAgentBroadcastService.sendFocusChanged}).
    * A plugin that cached {@code editorContext} from {@code join}'s response and never refreshed
    * it would silently drift from the truth the instant a browser retargets the session out from
    * under it -- this endpoint is the one place an agent-side client can ask "what is my scope
    * RIGHT NOW" and get a live answer, independent of whatever it minted or cached at connect
    * time. Requires no pane-scope check of its own: a session is always entitled to know its own
    * scope, whole-sheet or pane-scoped alike.
    *
    * <p>Also verifies the runtime the pairing names still exists (mirrors {@link #targets}) --
    * {@link #resolveSession} alone only checks the in-memory pairing record, not whether the
    * {@link RuntimeViewsheet} it points at has since been evicted independently. Without this, a
    * pairing that outlives its runtime read back as {@code valid} here while every other endpoint
    * on this controller correctly reported the session as expired.
    */
   @GetMapping("/api/wiz/v1/agent/script/{sessionToken}/session")
   public SessionInfo session(@PathVariable String sessionToken, Principal user)
      throws PairingException
   {
      requireEnabled();
      RuntimeViewsheet rvs = editService.resolve(sessionToken, user);
      JoinSession session = resolveSession(sessionToken, user);
      return new SessionInfo(session.runtimeId(), session.sheetType().name().toLowerCase(),
                             session.editorContext(), session.followFocusEnabled(),
                             hasUnsavedChanges(rvs));
   }

   /**
    * Whether the runtime viewsheet differs from what is saved: its undo position is not its save
    * point (a save point discarded by an edit after an undo reads {@code -1}, so it stays unsaved
    * until the next save), or it is a never-saved sheet, whose position and save point both start
    * at the same index even though nothing exists in the repository (the same test {@code save}
    * uses to ask for a name).
    */
   private static boolean hasUnsavedChanges(RuntimeViewsheet rvs) {
      if(rvs == null) {
         return false;
      }

      AssetEntry entry = rvs.getEntry();
      return rvs.getCurrent() != rvs.getSavePoint() ||
         entry != null && entry.getScope() == AssetRepository.TEMPORARY_SCOPE;
   }

   /**
    * Enumerates every scriptable target on the joined viewsheet, with the grammar it speaks.
    *
    * <p>Not excluded from pane scoping just because it takes no single {@code target} to check —
    * a pane-scoped session's listing is narrowed to its own grant (see
    * {@link ScriptReadService#list(RuntimeViewsheet, JoinSession)}), so {@code list_script_targets}
    * cannot be used to discover locations the session could not act on anyway.
    */
   @GetMapping("/api/wiz/v1/agent/script/{sessionToken}/targets")
   public ScriptTargetsResponse targets(@PathVariable String sessionToken, Principal user)
      throws PairingException
   {
      requireEnabled();
      RuntimeViewsheet rvs = editService.resolve(sessionToken, user);
      JoinSession session = resolveSession(sessionToken, user);
      return new ScriptTargetsResponse(ScriptGrammar.VERSION, ScriptGrammar.supportedKinds(),
                                       readService.list(rvs, session));
   }

   /** Reads the current text + enabled-state of {@code target}. */
   @GetMapping("/api/wiz/v1/agent/script/{sessionToken}/script")
   public ScriptInfo readScript(@PathVariable String sessionToken,
                                @RequestParam(required = false) String target,
                                @RequestParam(required = false) String id,
                                @RequestParam(required = false) String kind,
                                @RequestParam(required = false) String assembly,
                                @RequestParam(required = false) String name,
                                Principal user)
      throws PairingException
   {
      requireEnabled();
      RuntimeViewsheet rvs = editService.resolve(sessionToken, user);
      ScriptTarget t = target(rvs, id, kind, assembly, name, target);
      requirePaneScope(sessionToken, user, t);
      return readService.read(rvs, t);
   }

   public record WriteScriptRequest(String target, String id, String kind, String assembly,
                                    String name, String text) {}

   /**
    * Overwrites the script text at {@code target} and broadcasts a refresh.
    *
    * <p>Returns {@code null} (an empty 200) for every script kind. A draft-only target
    * ({@code vsConditionValue}, {@code dynamicValue}) is branched off BEFORE
    * {@code editService.apply}: it is a draft pushed into the user's open dialog, and
    * {@code apply} would bump the write revision (failing the user's own OK with a write
    * conflict), add an undo checkpoint and broadcast a refresh.
    */
   @PostMapping("/api/wiz/v1/agent/script/{sessionToken}/script")
   public ScriptWriteResult writeScript(@PathVariable String sessionToken,
                                        @RequestBody WriteScriptRequest req, Principal user)
      throws Exception
   {
      requireEnabled();
      RuntimeViewsheet draftRvs = editService.resolve(sessionToken, user);
      ScriptTarget draftTarget =
         target(draftRvs, req.id(), req.kind(), req.assembly(), req.name(), req.target());

      if(draftTarget.kind().isDraftOnly()) {
         requirePaneScope(sessionToken, user, draftTarget);
         return editService.writeDraft(draftRvs, user, draftTarget, req.text());
      }

      if(draftTarget.kind() == ScriptTarget.Kind.CALC_FIELD) {
         requirePaneScope(sessionToken, user, draftTarget);
         JoinSession session = resolveSession(sessionToken, user);

         // The "New Calculated Field" dialog names its field before the user clicks OK, so the
         // field does not exist yet: the text is a draft for that dialog, not a runtime write.
         if(editService.isPendingCalcFieldDraft(draftRvs, session, draftTarget)) {
            return editService.writeCalcFieldDraft(draftRvs, user, session, draftTarget,
                                                   req.text());
         }
      }

      editService.apply(sessionToken, user, rvs -> {
         ScriptTarget t = target(rvs, req.id(), req.kind(), req.assembly(), req.name(), req.target());
         requirePaneScope(sessionToken, user, t);
         editService.write(rvs, user, t, req.text());
      });

      return null;
   }

   public record SetEnabledRequest(String target, String id, String kind, String assembly,
                                   String name, boolean enabled) {}

   /** Toggles whether the script at {@code target} is enabled and broadcasts a refresh. */
   @PostMapping("/api/wiz/v1/agent/script/{sessionToken}/enable")
   public SetEnabledResult setEnabled(@PathVariable String sessionToken,
                                      @RequestBody SetEnabledRequest req, Principal user)
      throws Exception
   {
      requireEnabled();
      List<ScriptEditService.SharedFlagTarget> siblings = new ArrayList<>();
      editService.apply(sessionToken, user, rvs -> {
         ScriptTarget t = target(rvs, req.id(), req.kind(), req.assembly(), req.name(), req.target());
         requirePaneScope(sessionToken, user, t);
         editService.setEnabled(rvs, t, req.enabled());
         // Named from the written location, not from a grant-scoped listing, so a pane-scoped
         // session is told about a sibling it is not allowed to list.
         siblings.addAll(editService.flagSiblings(rvs, t, req.enabled()));
      });
      return new SetEnabledResult(siblings);
   }

   /** Targets that share the written target's enable flag and so changed with it. */
   public record SetEnabledResult(List<ScriptEditService.SharedFlagTarget> alsoChanged) {}

   public record ExecuteRequest(String target, String id, String kind, String assembly,
                                String name) {}

   /**
    * Dry-runs the script currently saved at {@code target} (see {@link ScriptExecuteService}).
    *
    * <p>Broadcasts a refresh whenever script execution was attempted against the live runtime
    * (i.e. unless the destructive-globals check refused it with {@code requiresConfirmation}).
    * Dry-run has no isolated clone, so a script that isn't caught by that check can mutate live
    * state, including partially: writes that precede an unrecognized write or a thrown error
    * stay applied even though {@code changed} is empty/null. Without the broadcast, the owning
    * browser session would never learn that happened.</p>
    */
   @PostMapping("/api/wiz/v1/agent/script/{sessionToken}/execute")
   public ScriptExecResult execute(@PathVariable String sessionToken,
                                   @RequestBody ExecuteRequest req, Principal user)
      throws Exception
   {
      requireEnabled();
      return editService.applyOnRuntimeIfChanged(sessionToken, user,
         rvs -> {
            ScriptTarget t =
               target(rvs, req.id(), req.kind(), req.assembly(), req.name(), req.target());
            requirePaneScope(sessionToken, user, t);
            ScriptExecuteService.requireRunnable(t);
            return stateRefreshService.runAndRefresh(
               rvs, user, "", () -> executeService.dryRun(rvs, t));
         },
         result -> !result.requiresConfirmation());
   }

   public record ExecuteLiveRequest(String target, String id, String kind, String assembly,
                                    String name, boolean confirmed) {}

   /** Runs the script currently saved at {@code target} live and broadcasts a refresh. */
   @PostMapping("/api/wiz/v1/agent/script/{sessionToken}/execute-live")
   public ScriptExecResult executeLive(@PathVariable String sessionToken,
                                       @RequestBody ExecuteLiveRequest req, Principal user)
      throws Exception
   {
      requireEnabled();
      return editService.applyOnRuntime(sessionToken, user,
         rvs -> {
            ScriptTarget t =
               target(rvs, req.id(), req.kind(), req.assembly(), req.name(), req.target());
            requirePaneScope(sessionToken, user, t);
            ScriptExecuteService.requireRunnable(t);
            return stateRefreshService.runAndRefresh(
               rvs, user, "", () -> executeService.runLive(rvs, t, req.confirmed()));
         });
   }

   /** Live introspection of the joined viewsheet's scriptable surface, scoped to a target. */
   @GetMapping("/api/wiz/v1/agent/script/{sessionToken}/context")
   public ScriptContext context(@PathVariable String sessionToken,
                                @RequestParam(required = false) String target,
                                @RequestParam(required = false) String id,
                                @RequestParam(required = false) String kind,
                                @RequestParam(required = false) String assembly,
                                @RequestParam(required = false) String name,
                                Principal user)
      throws PairingException
   {
      requireEnabled();
      RuntimeViewsheet rvs = editService.resolve(sessionToken, user);
      // CONTROLLER RULING 5 — note the `&& isBlank(assembly)`, which this brief originally omitted.
      // Without it, `?assembly=Chart1` with no `kind` is treated as "no target at all" and silently
      // returns the whole-viewsheet context instead of erroring on an incomplete dialect. Including
      // it routes that case to resolve(), which throws the error naming all three dialects.
      boolean noTarget = isBlank(target) && isBlank(id) && isBlank(kind) && isBlank(assembly);
      ScriptTarget t = noTarget ? null : target(rvs, id, kind, assembly, name, target);

      if(t != null) {
         requirePaneScope(sessionToken, user, t);
      }

      return contextService.context(rvs, t);
   }

   /**
    * @param note non-null when a requested assembly couldn't be rendered on its own and this
    *        image is the whole viewsheet instead — see {@link ScriptImageService.ChartImage}.
    */
   public record ChartImageResponse(String image, String format, int width, int height, String note,
                                    int naturalWidth, int naturalHeight, double scale) {}

   /**
    * Renders {@code target}'s current state to a PNG snapshot — lets the agent actually see the
    * effect of a script it just ran, instead of relying on the user to describe it. When
    * {@code target} is omitted, renders the whole viewsheet instead of one assembly (see
    * {@link ScriptImageService#getViewsheetImage}). {@code target}, when given, must be an
    * assembly target (not {@code vs-init}/{@code vs-load}/onClick, which aren't visual).
    *
    * <p>Base64-encoded JSON, matching every other endpoint on this controller (rather than a raw
    * {@code image/png} body) — the consumer here is an MCP tool call whose result becomes part of
    * a structured tool response, not a browser {@code <img>} tag.</p>
    */
   @GetMapping("/api/wiz/v1/agent/script/{sessionToken}/image")
   public ChartImageResponse image(@PathVariable String sessionToken,
                                   @RequestParam(required = false) String target,
                                   @RequestParam(required = false) String id,
                                   @RequestParam(required = false) String kind,
                                   @RequestParam(required = false) String assembly,
                                   @RequestParam(required = false) String name,
                                   @RequestParam(required = false) Integer width,
                                   @RequestParam(required = false) Integer height,
                                   Principal user)
      throws Exception
   {
      requireEnabled();
      RuntimeViewsheet rvs = editService.resolve(sessionToken, user);
      boolean noTarget = isBlank(target) && isBlank(id) && isBlank(kind) && isBlank(assembly);
      ScriptImageService.ChartImage img;

      if(noTarget) {
         img = imageService.getViewsheetImage(rvs, width, height, user);
      }
      else {
         ScriptTarget t = target(rvs, id, kind, assembly, name, target);
         requirePaneScope(sessionToken, user, t);

         if(t.location() != ScriptTarget.Location.ASSEMBLY) {
            throw new PairingException(
               "image renders an assembly (kind 'assemblyMain'), or the whole viewsheet when no " +
               "target is given. '" + t.kind().wireName() + "' is not visual.");
         }

         img = imageService.getAssemblyImage(rvs, t.assemblyName(), width, height, user);
      }

      String base64 = Base64.getEncoder().encodeToString(img.pngBytes());
      return new ChartImageResponse(base64, img.isPng() ? "png" : "svg", img.width(), img.height(),
                                    img.note(), img.naturalWidth(), img.naturalHeight(),
                                    img.scale());
   }

   private static boolean isBlank(String s) {
      return s == null || s.isBlank();
   }

   /**
    * Best-effort static API metadata lookup (Layer A). Not session-scoped — mirrors
    * wiz-services' {@code GET /v1/agent/script/signature?name=} (no {@code sessionToken}).
    */
   @GetMapping("/api/wiz/v1/agent/script/signature")
   public FunctionSignature signature(@RequestParam String name) {
      requireEnabled();
      return apiService.lookup(name);
   }

   /**
    * Persists the joined viewsheet as-is (no save-as; the wiz-services proxy sends no body).
    * Mirrors {@code WorksheetAgentController#save}'s persist + broadcast pattern.
    */
   @PostMapping("/api/wiz/v1/agent/script/{sessionToken}/save")
   public void save(@PathVariable String sessionToken, Principal user) throws PairingException {
      requireEnabled();
      RuntimeViewsheet rvs = editService.resolve(sessionToken, user);
      AssetEntry entry = rvs.getEntry();

      if(entry.getScope() == AssetRepository.TEMPORARY_SCOPE) {
         throw new PairingException(
            "Viewsheet is unsaved (\"" + entry.toView() + "\"). Save it with a name in the " +
            "StyleBI Composer first (there is no save-as through this tool), then call " +
            "save_viewsheet again.");
      }

      if(!(user instanceof XPrincipal xp)) {
         throw new PairingException("Cannot save: agent principal is not an XPrincipal (" +
                                    user.getClass().getName() + ")");
      }

      // Bug #79530: the engine's own WRITE check is approved for a wiz principal; verify the
      // user's real write permission before overwriting.
      WizUtil.requireSaveWritePermission(viewsheetService.getAssetRepository(), entry, xp,
                                         "viewsheet");

      try {
         viewsheetService.setViewsheet(rvs.getViewsheet(), entry, xp, true, true);
         rvs.setSavePoint(rvs.getCurrent());
      }
      catch(Exception e) {
         throw new PairingException("Failed to save viewsheet: " + e.getMessage(), e);
      }

      broadcast.broadcastSave(rvs, rvs.getID(), user);
   }

   /**
    * Invalidate a session. Idempotent — a foreign/expired token is silently ignored, matching
    * {@code WorksheetAgentController#detach}. Not feature-gated (always allowed to disconnect).
    */
   @PostMapping("/api/wiz/v1/agent/script/{sessionToken}/detach")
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
    * Enforces {@link PaneScopeService} for {@code target} against the joined session.
    *
    * <p>Reads {@code wiz.agent.script.require.script.pane} fresh from {@code SreeEnv} on every
    * call (never cached) so the strict posture can be toggled by an administrator without a
    * restart, mirroring {@link #requireEnabled}'s own {@link SheetAgentFeature#isEnabled} call.
    */
   private void requirePaneScope(String sessionToken, Principal user, ScriptTarget target)
      throws PairingException
   {
      JoinSession session = resolveSession(sessionToken, user);
      boolean strict = SreeEnv.getBooleanProperty(PaneScopeService.STRICT_FLAG);
      new PaneScopeService(strict).check(session, target);
   }

   /**
    * Resolves the joined session itself, not just its runtime — for callers that need
    * {@link JoinSession#editorContext()}: {@link #requirePaneScope} and {@link #targets}.
    */
   private JoinSession resolveSession(String sessionToken, Principal user)
      throws PairingException
   {
      JoinSession session = sessionService.resolve(sessionToken, agentKey(user));

      if(session == null) {
         throw new PairingException(
            PairingException.Kind.SESSION_EXPIRED, "Invalid or expired session: " + sessionToken);
      }

      return session;
   }

   /** Resolves a target against the joined viewsheet, so the exact-name fix applies everywhere. */
   private ScriptTarget target(RuntimeViewsheet rvs, String id, String kind, String assembly,
                               String name, String legacyTarget)
      throws PairingException
   {
      return ScriptTarget.resolve(rvs == null ? null : rvs.getViewsheet(), id, kind, assembly,
                                  name, legacyTarget);
   }

   static String agentKey(Principal agent) {
      if(agent instanceof XPrincipal p) {
         IdentityID id = IdentityID.getIdentityIDFromKey(p.getName());
         return id != null ? id.convertToKey() : p.getName();
      }

      return agent != null ? agent.getName() : null;
   }

   // ---------------------------------------------------------------------------
   // Exception handling
   // ---------------------------------------------------------------------------

   @ExceptionHandler(PairingException.class)
   public ResponseEntity<Map<String, String>> handlePairingException(PairingException e) {
      return pairingResponse(e);
   }

   /** The HTTP answer for a {@link PairingException}; shared with {@link PaneContextController}. */
   static ResponseEntity<Map<String, String>> pairingResponse(PairingException e) {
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

   // ---------------------------------------------------------------------------
   // Dependencies
   // ---------------------------------------------------------------------------

   private final SheetAgentFeature feature;
   private final SheetJoinService joinService;
   private final SheetSessionService sessionService;
   private final ScriptEditService editService;
   private final ScriptReadService readService;
   private final ScriptExecuteService executeService;
   private final ScriptStateRefreshService stateRefreshService;
   private final ScriptContextService contextService;
   private final ScriptApiService apiService;
   private final ScriptImageService imageService;
   private final ViewsheetService viewsheetService;
   private final SheetAgentBroadcastService broadcast;
}
