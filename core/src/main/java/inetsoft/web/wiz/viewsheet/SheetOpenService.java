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

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeSheet;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.RuntimeWorksheet;
import inetsoft.report.composition.WorksheetService;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityProvider;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.Worksheet;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.util.UserMessage;
import inetsoft.web.composer.command.OpenComposerAssetCommand;
import inetsoft.web.viewsheet.command.MessageCommand;
import inetsoft.web.wiz.WizUtil;
import inetsoft.web.wiz.pairing.JoinSession;
import inetsoft.web.wiz.pairing.PairingException;
import inetsoft.web.wiz.pairing.PairingUtil;
import inetsoft.web.wiz.pairing.SheetAgentBroadcastService;
import inetsoft.web.wiz.pairing.SheetJoinService;
import inetsoft.web.wiz.pairing.SheetRuntimeAccess;
import inetsoft.web.wiz.pairing.SheetSessionService;
import inetsoft.web.wiz.pairing.SheetType;
import inetsoft.web.wiz.pairing.ViewerModePolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Opens the base worksheet of the viewsheet already paired to a session, for the
 * {@code open_base_worksheet} agent tool.
 *
 * <p>This is the first tool that reaches a <b>second</b> sheet from a paired session — every
 * other property/binding tool operates on the sheet a human paired directly. Because of that, the
 * refusal guards carry most of this feature's value: each one must name the specific thing that
 * is wrong (the actual base type, the held runtime id, the tool to call next) so that an agent
 * that hits one can act on it rather than retry the same call.
 *
 * <p>The happy path opens the worksheet runtime server-side, mints a paired session for it that
 * carries the <b>viewsheet</b> session's socket identifiers (not the agent's), and pushes an
 * {@link OpenComposerAssetCommand} carrying the new runtime id so the browser attaches to the
 * runtime the server just created instead of opening a second one of its own.
 */
@Service
public class SheetOpenService {
   private static final Logger LOG = LoggerFactory.getLogger(SheetOpenService.class);

   @Autowired
   public SheetOpenService(ViewsheetSessionService viewsheetSessions,
                            SheetSessionService sheetSessions,
                            WorksheetService worksheetService,
                            SecurityProvider securityProvider,
                            SheetAgentBroadcastService broadcast,
                            ViewsheetService viewsheetService,
                            SheetRuntimeAccess runtimeAccess)
   {
      this.viewsheetSessions = viewsheetSessions;
      this.sheetSessions = sheetSessions;
      this.worksheetService = worksheetService;
      this.securityProvider = securityProvider;
      this.broadcast = broadcast;
      this.viewsheetService = viewsheetService;
      this.runtimeAccess = runtimeAccess;
   }

   /**
    * Open the base worksheet of the viewsheet paired to {@code sessionToken}, for {@code user}.
    *
    * @throws IllegalArgumentException on every refusal, with a message naming the specific
    *                                  problem and, where there is one, the next tool to call.
    */
   public JoinSession openBaseWorksheet(String sessionToken, Principal user) throws Exception {
      return openBaseWorksheet(sessionToken, user, false);
   }

   /**
    * Open the base worksheet of the viewsheet paired to {@code sessionToken}, for {@code user}.
    *
    * @param force when {@code true} and a worksheet session is already held for this identity,
    *              close it and proceed instead of refusing -- the recovery path for a session
    *              orphaned by a client that lost the local pointer needed to name it for
    *              {@code detach_sheet} (e.g. a prior {@code connect_sheet(force:true)} that
    *              predates that client releasing what it replaces server-side).
    *
    * @throws IllegalArgumentException on every refusal, with a message naming the specific
    *                                  problem and, where there is one, the next tool to call.
    */
   public JoinSession openBaseWorksheet(String sessionToken, Principal user, boolean force)
      throws Exception
   {
      JoinSession vsSession =
         viewsheetSessions.requireSessionAllowingPaneScope(sessionToken, user);

      // A viewer session (a portal Viewer dashboard) reads and exports; it never opens another
      // sheet. Same place and reason as the pane-scope guard below: before the runtime is touched.
      ViewerModePolicy.requireNotViewer(vsSession, runtimeAccess);

      // Whole-branch review finding 1 (CRITICAL). This guard must come FIRST -- before the
      // runtime is touched, before the worksheet is opened, before any grant is minted.
      //
      // A pane-scoped session is a write handle for ONE script location. Opening a second sheet
      // from it used to mint a whole-sheet worksheet session (editorContext = null), which
      // LAUNDERED the narrow grant into an unscoped one: strictly more authority than the code
      // the user minted, on a runtime the pane's grant never named, and one that socketClosed
      // will not even reap because reaping keys on the editorContext this new session no longer
      // has. The reasoning for the null was right about the VALUE -- an editorContext naming a
      // viewsheet location is meaningless on a worksheet runtime -- and blind to the
      // CONSEQUENCE, which is what authority the new session then carries. The answer is that it
      // must not be created at all.
      if(vsSession.editorContext() != null) {
         throw new IllegalArgumentException(
            "This session is scoped to one script location, not to the whole viewsheet, so it " +
            "cannot open the base worksheet: doing so would turn a single-expression grant into " +
            "a whole-sheet write handle. Ask the user to re-pair from the sheet toolbar " +
            "('Connect to Claude') and call open_base_worksheet from that session.");
      }

      RuntimeViewsheet rvs = viewsheetSessions.resolve(sessionToken, user);
      Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
      AssetEntry baseEntry = vs == null ? null : vs.getBaseEntry();

      if(baseEntry == null) {
         throw new IllegalArgumentException(
            "This viewsheet has no base worksheet to open.");
      }

      if(!baseEntry.isWorksheet()) {
         throw new IllegalArgumentException(
            "The connected viewsheet's base is a " + baseEntry.getType() + ", not a worksheet, " +
            "and cannot be opened with open_base_worksheet.");
      }

      boolean canWorksheet = securityProvider.checkPermission(
         user, ResourceType.WORKSHEET, "*", ResourceAction.ACCESS);

      if(!canWorksheet) {
         throw new IllegalArgumentException(
            "You do not have permission to open this Data Worksheet in Visual Composer.");
      }

      releaseHeldWorksheetSession(vsSession.ownerIdentity(), force, "open_base_worksheet");

      if(vsSession.socketSessionId() == null) {
         throw new IllegalArgumentException(
            "The connected viewsheet session has no active browser connection to open the " +
            "worksheet in; ask the user to re-pair (run connect_sheet again) before calling " +
            "open_base_worksheet.");
      }

      // Owned by the BROWSER's principal, not the agent's. WorksheetEngine.getSheet refuses a
      // principal that does not match the runtime's owner unless it carries pairedAgent or
      // supportLogin: the agent has pairedAgent, the browser has neither. Opening as the agent
      // makes the user's own browser the outsider and its attach dies on "Invalid user found",
      // two principals for the same user differing only by session. A paired viewsheet is already
      // browser-owned with the agent reaching in through the flag; this matches it.
      String runtimeId = worksheetService.openWorksheet(baseEntry, rvs.getUser());
      linkViewsheetSandbox(runtimeId, rvs);

      // The base worksheet is a distinct runtime from the viewsheet script pane that opened
      // it -- any editorContext on vsSession names a location on the VIEWSHEET, not this new
      // worksheet, so the new session is opened whole-sheet (null), matching how a base
      // worksheet has always been opened.
      JoinSession wsSession = sheetSessions.open(runtimeId, vsSession.ownerIdentity(),
                                                  SheetType.WORKSHEET,
                                                  vsSession.socketSessionId(),
                                                  vsSession.socketUserName(), null);

      // Tells the Composer tab bar an agent is now attached to this runtime -- carried on the
      // OpenComposerAssetCommand below, not a separate sendAgentActive push, since the browser has
      // no subscriber for that push's per-runtime channel until it processes THIS command. See
      // OpenComposerAssetCommand.agentActive()'s own doc for why.
      OpenComposerAssetCommand command = OpenComposerAssetCommand.builder()
         .assetId(baseEntry.toIdentifier())
         .viewsheet(false)
         .runtimeId(runtimeId)
         .agentActive(true)
         .agentOwnerLabel(PairingUtil.label(wsSession.ownerIdentity()))
         .build();

      // The Composer's own channel, not the paired sheet's: this command is handled by
      // composer-main, which subscribes to /user/composer-client. See sendToComposer.
      broadcast.sendToComposer(vsSession.socketSessionId(), command);

      return wsSession;
   }

   /**
    * Closes the worksheet session already held for {@code ownerIdentity}, when {@code force} is
    * set, or refuses naming it. Shared by every open path that mints a worksheet session, so a
    * second open can never silently strand the first one.
    *
    * @param toolName the tool to name in the refusal, so the caller knows which call to repeat
    */
   private void releaseHeldWorksheetSession(String ownerIdentity, boolean force, String toolName) {
      JoinSession held = sheetSessions.findOpen(ownerIdentity, SheetType.WORKSHEET);

      if(held == null) {
         return;
      }

      if(!force) {
         throw new IllegalArgumentException(
            "A worksheet session is already open (runtimeId=" + held.runtimeId() + "). Call " +
            "detach_sheet to close it, or -- if detach_sheet reports nothing connected because " +
            "this held session is not in this client's local state -- call " + toolName +
            " again with force:true to close it and open this one instead.");
      }

      // Best-effort: the caller is discarding this session either way, so a session the server
      // has already forgotten (or that close() otherwise cannot fully act on) must not block
      // the open that follows.
      sheetSessions.close(held.sessionToken());

      // close() does not broadcast (controllers do), so the discarded session's Composer tab
      // would keep its agent icon until the session TTL. Bug #80372.
      try {
         broadcast.sendAgentInactive(held);
      }
      catch(Exception ex) {
         LOG.warn("Held session closed, but notifying the tab bar failed (runtimeId={})",
                  held.runtimeId(), ex);
      }
   }

   /**
    * {@code open_viewsheet} / {@code open_worksheet}. Opens a SAVED viewsheet or worksheet,
    * named by {@code path}/{@code scope}, into a new runtime and pairs the caller to it by reusing
    * the ACTING session's already-live browser socket -- the mechanism {@link #createViewsheet}
    * and {@link #createWorksheet} use, applied to an existing asset instead of a blank one.
    *
    * <p><b>Security model.</b> Unlike {@link #openBaseWorksheet}, which can only follow a viewsheet
    * to its own base, this lets the caller name any asset. The gate is therefore the same pair the
    * Composer's own Open applies, and nothing the caller supplies can weaken it:
    * <ul>
    *   <li>the acting session is resolved for the agent's own identity (the pairing proved the
    *       agent is the same logical user as the sheet's owner);</li>
    *   <li>{@code WORKSHEET}/{@code VIEWSHEET} {@code ACCESS} is required for the type;</li>
    *   <li>the {@link AssetEntry} is built HERE from (type, path, scope) only -- never parsed from
    *       a client-supplied identifier -- so the entry properties that switch the per-asset READ
    *       check off ({@code isDashboard}, {@code openAutoSaved}) can never be set by a caller;</li>
    *   <li>{@code scope=user} always resolves to the CALLER's own private tree and organization;</li>
    *   <li>the open itself ({@code getSheet(permission=true)}) enforces per-asset READ.</li>
    * </ul>
    *
    * <p>An asset the browser already has open is attached to (see {@link #findOpenRuntime}); only
    * an asset that is not open gets a new runtime. Two copies of one asset would be edited
    * independently, with the Composer tab showing only one of them.
    *
    * @param fromSessionToken the already-paired session (worksheet or viewsheet) whose browser
    *                         connection the new session reuses
    * @param type             {@link SheetType#VIEWSHEET} or {@link SheetType#WORKSHEET}
    * @param path             the asset's repository path, e.g. {@code "Sales/Dashboard"}
    * @param scope            {@code "global"} (default) or {@code "user"}
    * @param force            worksheets only: close a worksheet session already held for this
    *                         identity instead of refusing
    * @throws IllegalArgumentException on every refusal, with a message naming the specific
    *                                  problem and, where there is one, the next tool to call.
    */
   public OpenedSheet openSavedSheet(String fromSessionToken, Principal user, SheetType type,
                                     String path, String scope, boolean force) throws Exception
   {
      if(type == null) {
         throw new IllegalArgumentException("The sheet type must be viewsheet or worksheet.");
      }

      String typeName = type.name().toLowerCase();
      String toolName = "open_" + typeName;

      if(path == null || path.isBlank()) {
         throw new IllegalArgumentException(
            "Provide a 'path' naming the saved " + typeName + " to open " +
            "(e.g. \"Sales/Dashboard\").");
      }

      WizUtil.requireNoCaret(path, "path");
      int assetScope = WizUtil.resolveAssetScope(scope);
      String assetPath = normalizeAssetPath(path);

      JoinSession actingSession = sheetSessions.resolveActing(fromSessionToken, agentKey(user));
      requireComposerStillOpen(actingSession, fromSessionToken);

      if(actingSession == null) {
         throw new IllegalArgumentException(
            "Invalid or expired session: " + fromSessionToken + ". Open the " + typeName +
            " from another connected sheet's session, or ask the user for a fresh pairing code " +
            "and run connect_sheet again.");
      }

      // A viewer session never opens another sheet -- without this, open_viewsheet from a
      // viewer-paired session minted an editable design runtime (spike item 6), a mode escape.
      ViewerModePolicy.requireNotViewer(actingSession, runtimeAccess);
      requireComposerConnected(actingSession);

      // Same laundering hazard createViewsheet/createWorksheet guard against: a pane-scoped
      // session is a write handle for ONE script location and must not mint a whole-sheet one.
      if(actingSession.editorContext() != null) {
         throw new IllegalArgumentException(
            "This session is scoped to one script location, not to the whole sheet, so it " +
            "cannot open another " + typeName + ": doing so would turn a single-expression grant " +
            "into a whole-sheet write handle. Ask the user to re-pair from the sheet toolbar " +
            "('Connect to Claude') and call " + toolName + " from that session.");
      }

      if(actingSession.socketSessionId() == null) {
         throw new IllegalArgumentException(
            "The connected session has no active browser connection to open the " + typeName +
            " in; ask the user to re-pair (run connect_sheet again) before calling " +
            toolName + ".");
      }

      boolean isViewsheet = type == SheetType.VIEWSHEET;
      boolean canOpen = securityProvider.checkPermission(
         user, isViewsheet ? ResourceType.VIEWSHEET : ResourceType.WORKSHEET, "*",
         ResourceAction.ACCESS);

      if(!canOpen) {
         throw new IllegalArgumentException(
            "You do not have permission to open a " +
            (isViewsheet ? "viewsheet" : "Data Worksheet") + " in Visual Composer.");
      }

      IdentityID caller = IdentityID.getIdentityIDFromKey(agentKey(user));

      if(caller == null) {
         throw new IllegalArgumentException("Cannot resolve the calling user's identity.");
      }

      // Built from scratch, with no property map: see the security model above. The user-scope
      // owner and the organization are the caller's own, never taken from the request.
      AssetEntry entry = new AssetEntry(
         assetScope, isViewsheet ? AssetEntry.Type.VIEWSHEET : AssetEntry.Type.WORKSHEET,
         assetPath, assetScope == AssetRepository.USER_SCOPE ? caller : null, caller.orgID);

      if(!isViewsheet) {
         releaseHeldWorksheetSession(actingSession.ownerIdentity(), force, toolName);
      }

      // Open as the BROWSER's principal, not the agent's (see openBaseWorksheet): the browser's
      // later attach to the runtime dies on "Invalid user found" otherwise. An expired acting
      // runtime does not matter here -- the asset is named explicitly -- so fall back to the
      // agent's own principal, as createWorksheet does.
      RuntimeSheet actingSheet = null;

      try {
         if(!SheetSessionService.isComposer(actingSession)) {
            actingSheet = runtimeAccess.getSheetForPairing(
               actingSession.sheetType(), actingSession.runtimeId(), user);
         }
      }
      catch(PairingException e) {
         if(e.getKind() != PairingException.Kind.SESSION_EXPIRED) {
            throw e;
         }

         actingSheet = null;
      }

      Principal browserUser = browserPrincipal(actingSession, actingSheet, user);
      String runtimeId;
      List<String> warnings = List.of();
      // The Composer allows one tab per asset, so a second runtime of an asset the browser
      // already holds would be edited out of sight while the tab switches to the first one.
      RuntimeSheet existingRuntime = findOpenRuntime(entry, isViewsheet, browserUser);
      List<String> staleNotes = new ArrayList<>();

      if(existingRuntime != null) {
         // Bug #82106: a data source move/rename rewrites the STORED sheet but only parks the
         // rename on an open runtime; attaching as is would keep the old data source path.
         existingRuntime = applyPendingRename(existingRuntime, isViewsheet, staleNotes);
      }

      String existingRuntimeId = existingRuntime == null ? null : existingRuntime.getID();

      try {
         if(existingRuntimeId != null) {
            runtimeId = existingRuntimeId;
         }
         else if(isViewsheet) {
            // Read the lock before the open: a normal open never records the lock on the new
            // runtime (only a sync open does), and once it exists it is itself a lock holder.
            warnings = viewsheetLockWarnings(entry, browserUser);
            runtimeId = viewsheetService.openViewsheet(entry, browserUser, false);
         }
         else {
            // Loading a worksheet records what it could not do (an outer mirror that cannot be
            // refreshed, a worksheet locked by another user) as user messages on this thread,
            // which the Composer shows in a dialog. Start from an empty list so nothing raised
            // earlier in this request is reported as part of this open.
            Tool.clearUserMessage();
            runtimeId = worksheetService.openWorksheet(entry, browserUser);
            warnings = drainOpenWarnings();
         }
      }
      catch(Exception e) {
         // Missing asset, no READ permission and an asset of the other type all land here and are
         // deliberately indistinguishable, so the call cannot be used to probe for assets the
         // caller may not read.
         LOG.debug("Unable to open saved {} '{}' (scope={})", typeName, assetPath, assetScope, e);
         throw new IllegalArgumentException(
            "no " + typeName + " named '" + assetPath + "' was found in the " +
            (assetScope == AssetRepository.USER_SCOPE ? "user" : "global") +
            " scope, or you lack permission to read it. Use " +
            (isViewsheet ? "list_viewsheets" : "list_worksheets") + " to see what you can open.",
            e);
      }

      if(runtimeId == null) {
         throw new IllegalArgumentException(
            "no " + typeName + " named '" + assetPath + "' could be opened.");
      }

      if(existingRuntime != null && !isViewsheet) {
         // An attach loads nothing, so nothing would report an outer mirror that can no longer be
         // refreshed; find that out the way a load would.
         warnings = previewMirrorUpdate(existingRuntime, browserUser);
      }

      if(!staleNotes.isEmpty()) {
         List<String> merged = new ArrayList<>(staleNotes);
         merged.addAll(warnings);
         warnings = List.copyOf(merged);
      }

      // Checked before the session below binds the runtime to the agent. A runtime an agent
      // session already holds has no tab of the user's own (a page reload leaves exactly that
      // behind), so the tab this attach creates for it is the only thing that can end it.
      boolean attachedToAgentRuntime = existingRuntimeId != null &&
         !sheetSessions.findAllOnRuntime(existingRuntimeId).isEmpty();

      JoinSession session = sheetSessions.open(runtimeId, actingSession.ownerIdentity(), type,
                                               actingSession.socketSessionId(),
                                               actingSession.socketUserName(), null);

      OpenComposerAssetCommand command = OpenComposerAssetCommand.builder()
         .assetId(entry.toIdentifier())
         .viewsheet(isViewsheet)
         .runtimeId(runtimeId)
         .agentActive(true)
         // A runtime that is the user's own tab keeps that tab's own close behavior, so closing
         // it is not tied to the agent pairing. A runtime this call created, or one only an agent
         // session held (Redmine #81753 feedback), is closed with the tab the Composer opens for
         // it: otherwise closing that tab leaves the runtime alive and later edits go to it unseen.
         .closeRuntimeOnTabClose(existingRuntimeId == null || attachedToAgentRuntime)
         .agentOwnerLabel(PairingUtil.label(session.ownerIdentity()))
         .build();

      broadcast.sendToComposer(actingSession.socketSessionId(), command);

      return new OpenedSheet(session, warnings);
   }

   /**
    * Brings an open runtime in line with storage before an agent attaches to it (Bug #82106).
    * Moving or renaming a data source (or any dependency) rewrites the stored dependent sheets
    * and only parks the rename on the sheets that are open; the Composer applies it when its
    * user answers the "dependency changed" prompt, which an agent never does. Attaching as is
    * leaves the agent on a sheet that still names the old path and fails to run queries.
    *
    * <p>A viewsheet is re-read from storage in place (same runtime id). A worksheet has no such
    * in-place reload, so a clean one that no session is bound to is closed and
    * {@code null} is returned, which makes the caller load it from storage. A runtime with
    * unsaved edits, or one other sessions use, is kept (nothing is discarded behind the user's
    * back) and a note says that it still names the old path.
    *
    * @return the runtime to attach to, or {@code null} when it was discarded and the sheet must
    *         be loaded from storage.
    */
   private RuntimeSheet applyPendingRename(RuntimeSheet runtime, boolean isViewsheet,
                                           List<String> notes)
   {
      String id = runtime.getID();
      WorksheetService service = isViewsheet ? viewsheetService : worksheetService;

      try {
         if(!service.needRenameDep(id)) {
            return runtime;
         }

         String name = runtime.getEntry().getPath();

         if(isViewsheet) {
            if(runtime instanceof RuntimeViewsheet rvs && StaleViewsheetReloader.isReloadable(rvs) &&
               StaleViewsheetReloader.reload(rvs, service.getAssetRepository()))
            {
               service.clearRenameDep(id);
               return runtime;
            }
         }
         else if(runtime.getSavePoint() == runtime.getCurrent() &&
            sheetSessions.findAllOnRuntime(id).isEmpty())
         {
            service.closeWorksheet(id, runtime.getUser());
            service.clearRenameDep(id);
            return null;
         }

         // Bug #83025: saving heals a viewsheet (the agent save applies the rename and reloads),
         // but a worksheet save would write the stale old name over the migrated stored copy and
         // is refused while the rename is pending, so a worksheet must be closed instead.
         notes.add("The open " + (isViewsheet ? "viewsheet" : "worksheet") + " '" + name +
                   "' has a pending rename of something it depends on (for example a moved or " +
                   "renamed data source) that was not applied because it has unsaved edits or " +
                   "is in use elsewhere. It may still refer to the old name; " +
                   (isViewsheet ? "save or close it, then open it again."
                                : "do not save it. Ask the user to close this worksheet's tab in the " +
                                  "Composer (or give you a new pairing code), then open it " +
                                  "again; unsaved edits in it are lost."));
      }
      catch(Exception e) {
         LOG.warn("Unable to apply the pending rename to the open sheet {}", id, e);
         notes.add("The open sheet could not be refreshed after a rename of something it " +
                   "depends on (" + e.getMessage() + "); it may still refer to the old name.");
      }

      return runtime;
   }

   /**
    * Finds the runtime of the same saved asset the browser principal already has open, so
    * {@code open_viewsheet}/{@code open_worksheet} attach to it instead of minting a hidden
    * second copy (Redmine #81753). A runtime no agent session is bound to is the user's own tab
    * and wins over one an agent session already holds (for example the one orphaned by a page
    * reload); among equals the most recently accessed is taken.
    *
    * @return the runtime, or {@code null} when the asset is not open for this user.
    */
   private RuntimeSheet findOpenRuntime(AssetEntry entry, boolean isViewsheet, Principal browserUser) {
      RuntimeSheet[] open = isViewsheet ? viewsheetService.getRuntimeViewsheets(browserUser) :
         worksheetService.getRuntimeSheets(browserUser);

      if(open == null) {
         return null;
      }

      RuntimeSheet best = null;
      boolean bestFree = false;
      long bestAccess = Long.MIN_VALUE;

      for(RuntimeSheet rs : open) {
         if(rs == null || rs.getEntry() == null || rs.getID() == null ||
            rs.getID().contains(ViewsheetService.PREVIEW_VIEWSHEET) ||
            // Bug #82583: a portal Viewer runtime is read-only to an agent session
            ViewerModePolicy.isViewerRuntime(rs) ||
            isViewsheet != (rs instanceof RuntimeViewsheet) ||
            !isViewsheet && !(rs instanceof RuntimeWorksheet) ||
            !isSameAsset(entry, rs.getEntry()))
         {
            continue;
         }

         boolean free = sheetSessions.findAllOnRuntime(rs.getID()).isEmpty();
         long access = rs.getLastAccessed();

         if(best == null || free && !bestFree || free == bestFree && access > bestAccess) {
            best = rs;
            bestFree = free;
            bestAccess = access;
         }
      }

      return best;
   }

   /**
    * Reports a lock another user holds on a viewsheet about to be opened, with the text the
    * Composer's own open and {@code open_worksheet} use. The lock is only reported, the open still
    * succeeds (the edit is refused later, at save). The same user holding the asset in another
    * place is not reported here: that case is guarded when saving (Redmine #81758).
    */
   private List<String> viewsheetLockWarnings(AssetEntry entry, Principal browserUser) {
      String lockOwner;

      try {
         // a copy, the lookup consumes properties of the entry it is given
         lockOwner = viewsheetService.getLockOwner((AssetEntry) entry.clone());
      }
      catch(Exception e) {
         LOG.warn("Unable to read the lock state of viewsheet {}", entry.getPath(), e);
         return List.of("Could not check whether this dashboard is locked by another user: " +
                        e.getMessage());
      }

      if(lockOwner == null || browserUser == null || browserUser.getName() == null ||
         IdentityID.getIdentityIDFromKey(lockOwner)
            .equals(IdentityID.getIdentityIDFromKey(browserUser.getName())))
      {
         return List.of();
      }

      // The same catalog entry the Composer's own lock warning uses.
      return List.of(Catalog.getCatalog().getString(
         "common.worksheetLocked.warning", entry.getPath(),
         IdentityID.getIdentityIDFromKey(lockOwner).getName(),
         IdentityID.getIdentityIDFromKey(browserUser.getName()).getName()));
   }

   /**
    * Reports what loading the worksheet of an already open runtime would report about its outer
    * mirrors, by re-copying them on a scratch copy of the worksheet; the open runtime is not
    * touched. Nothing is copied when no outer mirror is refreshed on load, and a failure of the
    * check itself yields no warnings, so it can neither fail nor block the attach.
    */
   private List<String> previewMirrorUpdate(RuntimeSheet runtime, Principal browserUser) {
      if(!(runtime instanceof RuntimeWorksheet worksheetRuntime)) {
         return List.of();
      }

      boolean started = false;

      try {
         Worksheet live = worksheetRuntime.getWorksheet();

         if(live == null || !live.hasUpdatableOuterMirror()) {
            return List.of();
         }

         Worksheet scratch = (Worksheet) live.clone();

         if(scratch == null) {
            return List.of();
         }

         Tool.clearUserMessage();
         started = true;
         scratch.updateMirrors(worksheetService.getAssetRepository(), browserUser,
                               worksheetRuntime.getEntry());
         return drainOpenWarnings();
      }
      catch(Exception e) {
         LOG.warn("Unable to check the outer mirrors of the open worksheet {}", runtime.getID(), e);

         if(started) {
            Tool.clearUserMessage();
         }

         return List.of();
      }
   }

   private static boolean isSameAsset(AssetEntry wanted, AssetEntry candidate) {
      return wanted.getType() == candidate.getType() && wanted.getScope() == candidate.getScope() &&
         Objects.equals(wanted.getPath(), candidate.getPath()) &&
         Objects.equals(wanted.getUser(), candidate.getUser()) &&
         Objects.equals(wanted.getOrgID(), candidate.getOrgID());
   }

   /**
    * Takes the warning and error user messages the worksheet load left on this thread, and clears
    * the thread's messages so none outlives the open. Informational messages are dropped. A node
    * that loads the worksheet on behalf of a remote caller does not hand its messages back, the
    * same as the Composer's own open.
    */
   private static List<String> drainOpenWarnings() {
      Set<String> texts = new LinkedHashSet<>();

      try {
         for(MessageCommand.Type level : List.of(MessageCommand.Type.WARNING,
                                                 MessageCommand.Type.ERROR))
         {
            for(UserMessage message : Tool.getUserMessages(level)) {
               String text = message.getMessage();

               if(text != null && !text.isBlank()) {
                  texts.add(text.trim());
               }
            }
         }
      }
      finally {
         Tool.clearUserMessage();
      }

      return List.copyOf(texts);
   }

   /**
    * The outcome of {@link #openSavedSheet}: the new session plus what the load reported.
    *
    * @param session  the session paired to the opened sheet
    * @param warnings warning and error messages raised while loading a worksheet, such as an
    *                 outer mirror whose source could not be copied; empty for a clean open and
    *                 always empty for a viewsheet
    */
   public record OpenedSheet(JoinSession session, List<String> warnings) {}

   /**
    * Trims the path, accepts either separator and a leading one, and refuses a {@code ..} segment,
    * so a path can only name a descendant of the scope root it is resolved under.
    */
   private static String normalizeAssetPath(String path) {
      String normalized = path.trim().replace('\\', '/');

      while(normalized.startsWith("/")) {
         normalized = normalized.substring(1);
      }

      for(String segment : normalized.split("/")) {
         if("..".equals(segment)) {
            throw new IllegalArgumentException("'path' must not contain '..' segments.");
         }
      }

      if(normalized.isEmpty()) {
         throw new IllegalArgumentException("'path' must name an asset, not the repository root.");
      }

      return normalized;
   }

   /**
    * Links the new base worksheet's sandbox to the viewsheet's, as the Edit Data / status-bar open
    * does in WorksheetEventService, so a script expression such as {@code worksheet[k].value} can
    * resolve viewsheet assemblies. A failure here never fails the open.
    */
   private void linkViewsheetSandbox(String wsRuntimeId, RuntimeViewsheet rvs) {
      try {
         RuntimeWorksheet rws = worksheetService.getWorksheet(wsRuntimeId, rvs.getUser());

         if(rws != null) {
            rvs.getViewsheetSandbox()
               .ifPresent(box -> rws.getAssetQuerySandbox().setViewsheetSandbox(box));
         }
      }
      catch(Exception e) {
         LOG.debug("Unable to link worksheet {} sandbox to its viewsheet", wsRuntimeId, e);
      }
   }

   /**
    * {@code create_viewsheet}. Mints a brand-new viewsheet runtime bound to {@code dataSource}
    * (or, when {@code null}, defaults to the acting session's own worksheet), and pairs the
    * caller to it directly by reusing the ACTING session's already-live browser socket -- the
    * exact mechanism {@link #openBaseWorksheet} already uses to avoid a second pairing code,
    * applied in the reverse (worksheet/either sheet type -> new viewsheet) direction.
    *
    * <p>Unlike {@link #openBaseWorksheet}, the acting session may be EITHER sheet type -- a
    * worksheet or a viewsheet -- so it is resolved through the generic, type-agnostic
    * {@link SheetSessionService#resolve}, not {@link ViewsheetSessionService}.
    *
    * @param fromSessionToken the already-paired session (worksheet or viewsheet) whose browser
    *                         connection the new session reuses
    * @param dataSource       the worksheet/logical-model/physical-table entry to build from, or
    *                         {@code null} to default to the acting session's own worksheet (only
    *                         valid when the acting session IS a worksheet session)
    * @throws IllegalArgumentException on every refusal, with a message naming the specific
    *                                  problem and, where there is one, the next tool to call.
    */
   public JoinSession createViewsheet(String fromSessionToken, Principal user,
                                      AssetEntry dataSource) throws Exception
   {
      JoinSession actingSession = sheetSessions.resolveActing(fromSessionToken, agentKey(user));
      requireComposerStillOpen(actingSession, fromSessionToken);

      if(actingSession == null) {
         throw new IllegalArgumentException(
            "Invalid or expired session: " + fromSessionToken + ". Ask the user for a fresh " +
            "pairing code and run connect_sheet again.");
      }

      // A viewer session never creates a sheet (see openSavedSheet).
      ViewerModePolicy.requireNotViewer(actingSession, runtimeAccess);
      requireComposerConnected(actingSession);

      // Same class of bug openBaseWorksheet guards against (see its own guard and comment
      // above): a pane-scoped session is a write handle for ONE script location, and minting a
      // new whole-sheet (editorContext = null) session from it -- as the code below does --
      // would launder that narrow grant into unscoped whole-sheet authority on a runtime the
      // pane's grant never named. Must come before the runtime is touched or any grant is minted.
      if(actingSession.editorContext() != null) {
         throw new IllegalArgumentException(
            "This session is scoped to one script location, not to the whole sheet, so it cannot " +
            "create a new viewsheet: doing so would turn a single-expression grant into a whole-sheet " +
            "write handle. Ask the user to re-pair from the sheet toolbar ('Connect to Claude') and " +
            "call create_viewsheet from that session.");
      }

      if(actingSession.socketSessionId() == null) {
         throw new IllegalArgumentException(
            "The connected session has no active browser connection to create a viewsheet in; " +
            "ask the user to re-pair (run connect_sheet again) before calling create_viewsheet.");
      }

      // Same reason as openBaseWorksheet's rvs.getUser() (see its own comment): the new
      // runtime must be opened as the BROWSER's principal, not the agent's, or the browser's
      // own later attach to it dies on "Invalid user found" -- two principals for the same
      // user differing only by session.
      RuntimeSheet actingSheet = null;

      try {
         if(!SheetSessionService.isComposer(actingSession)) {
            actingSheet = runtimeAccess.getSheetForPairing(
               actingSession.sheetType(), actingSession.runtimeId(), user);
         }
      }
      catch(PairingException e) {
         // actingSession (a JoinSession, its own 30-minute-TTL store) can outlive its own
         // underlying runtime, which has an independent cache lifecycle -- so a still-valid
         // paired session can hit SESSION_EXPIRED here even though nothing is actually wrong
         // with the request. An explicit dataSource never depended on the acting runtime before
         // this method started fetching it (only for the browser principal, above); don't newly
         // require it to be alive just for that. Defaulting to the acting worksheet's own entry
         // genuinely needs it, so let that case keep failing loud, exactly as it did before.
         if(dataSource == null || e.getKind() != PairingException.Kind.SESSION_EXPIRED) {
            throw e;
         }

         actingSheet = null;
      }

      if(dataSource == null) {
         if(SheetSessionService.isComposer(actingSession)) {
            throw new IllegalArgumentException(
               "No data source was given, and a Composer session has no worksheet of its own to " +
               "default to. Pass type/path (and datasource/table for a physical table) naming " +
               "the source to build the new viewsheet from, or pass the session of a connected " +
               "worksheet.");
         }

         if(actingSession.sheetType() != SheetType.WORKSHEET) {
            throw new IllegalArgumentException(
               "No data source was given and the connected session is not a worksheet, so " +
               "there is nothing to default to. Pass type/path (and datasource/table for a " +
               "physical table) naming the source to build the new viewsheet from.");
         }

         dataSource = actingSheet == null ? null : actingSheet.getEntry();

         if(dataSource == null || dataSource.getPath() == null) {
            throw new IllegalArgumentException(
               "The connected worksheet has not been saved yet, so it has no path to build a " +
               "viewsheet from. Save it first (save_worksheet), or pass type/path explicitly.");
         }
      }

      boolean canCreate = securityProvider.checkPermission(
         user, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS);

      if(!canCreate) {
         throw new IllegalArgumentException(
            "You do not have permission to create a viewsheet in the Visual Composer.");
      }

      Principal browserUser = browserPrincipal(actingSession, actingSheet, user);
      String runtimeId = viewsheetService.openTemporaryViewsheet(null, dataSource, browserUser, null);

      // openTemporaryViewsheet already assigned this runtime its own temporary AssetEntry
      // (TEMPORARY_SCOPE, Type.VIEWSHEET, "Untitled-N") -- fetch it so the browser gets told
      // to open THAT, not dataSource's own identifier below. dataSource is a LOGIC_MODEL/
      // DATA_SOURCE/WORKSHEET entry, never Type.VIEWSHEET, so VSLifecycleService.openViewsheet's
      // entry.isViewsheet() check would otherwise always reject the browser's own re-open of it.
      RuntimeViewsheet newRvs = viewsheetService.getViewsheet(runtimeId, browserUser);
      AssetEntry newVsEntry = newRvs == null ? dataSource : newRvs.getEntry();

      // The acting session's own socket/owner, exactly like openBaseWorksheet mints the reverse
      // direction -- no new pairing code, and the new session is opened whole-sheet (null
      // editorContext), matching how a freshly-created viewsheet has always been opened.
      JoinSession vsSession = sheetSessions.open(runtimeId, actingSession.ownerIdentity(),
                                                  SheetType.VIEWSHEET,
                                                  actingSession.socketSessionId(),
                                                  actingSession.socketUserName(), null);

      // Tells the Composer tab bar an agent is now attached to this runtime -- carried on the
      // OpenComposerAssetCommand below, same as openBaseWorksheet's attach path (see its own
      // comment and OpenComposerAssetCommand.agentActive()'s doc for why a separate
      // sendAgentActive push does not work for a runtime the browser has not opened yet).
      OpenComposerAssetCommand command = OpenComposerAssetCommand.builder()
         .assetId(newVsEntry.toIdentifier())
         .viewsheet(true)
         .runtimeId(runtimeId)
         .agentActive(true)
         .closeRuntimeOnTabClose(true)
         .agentOwnerLabel(PairingUtil.label(vsSession.ownerIdentity()))
         .build();

      broadcast.sendToComposer(actingSession.socketSessionId(), command);

      return vsSession;
   }

   /**
    * {@code create_worksheet}. Mints a brand-new, BLANK worksheet runtime, and pairs the caller
    * to it directly by reusing the ACTING session's already-live browser socket -- the exact
    * mechanism {@link #createViewsheet} already uses in the reverse direction (worksheet/
    * viewsheet -> new viewsheet), applied here to worksheet/viewsheet -> new worksheet.
    *
    * <p>Unlike {@link #openBaseWorksheet}, which always follows a viewsheet down to ITS OWN base
    * (never an arbitrary target), the acting session here may be EITHER sheet type, exactly like
    * {@link #createViewsheet} -- resolved through the generic, type-agnostic
    * {@link SheetSessionService#resolve}, not {@link ViewsheetSessionService}.
    *
    * <p>Unlike {@link #createViewsheet}, there is no data source to resolve: the new worksheet is
    * always blank. Callers design it with the add_table/add_join/add_calc_field family of tools,
    * then save_worksheet to persist it. If the acting session is a viewsheet with no source of
    * its own, attach_base_worksheet is the tool that connects the saved worksheet back to it.
    *
    * @param fromSessionToken the already-paired session (worksheet or viewsheet) whose browser
    *                         connection the new session reuses
    * @throws IllegalArgumentException on every refusal, with a message naming the specific
    *                                  problem and, where there is one, the next tool to call.
    */
   public JoinSession createWorksheet(String fromSessionToken, Principal user) throws Exception {
      JoinSession actingSession = sheetSessions.resolveActing(fromSessionToken, agentKey(user));
      requireComposerStillOpen(actingSession, fromSessionToken);

      if(actingSession == null) {
         throw new IllegalArgumentException(
            "Invalid or expired session: " + fromSessionToken + ". Ask the user for a fresh " +
            "pairing code and run connect_sheet again.");
      }

      // A viewer session never creates a sheet (see openSavedSheet).
      ViewerModePolicy.requireNotViewer(actingSession, runtimeAccess);
      requireComposerConnected(actingSession);

      // Same class of bug openBaseWorksheet/createViewsheet guard against: a pane-scoped session
      // is a write handle for ONE script location, and minting a new whole-sheet
      // (editorContext = null) session from it would launder that narrow grant into unscoped
      // whole-sheet authority on a runtime the pane's grant never named. Must come before the
      // runtime is touched or any grant is minted.
      if(actingSession.editorContext() != null) {
         throw new IllegalArgumentException(
            "This session is scoped to one script location, not to the whole sheet, so it " +
            "cannot create a new worksheet: doing so would turn a single-expression grant into " +
            "a whole-sheet write handle. Ask the user to re-pair from the sheet toolbar " +
            "('Connect to Claude') and call create_worksheet from that session.");
      }

      if(actingSession.socketSessionId() == null) {
         throw new IllegalArgumentException(
            "The connected session has no active browser connection to create a worksheet in; " +
            "ask the user to re-pair (run connect_sheet again) before calling create_worksheet.");
      }

      boolean canCreate = securityProvider.checkPermission(
         user, ResourceType.WORKSHEET, "*", ResourceAction.ACCESS);

      if(!canCreate) {
         throw new IllegalArgumentException(
            "You do not have permission to create a Data Worksheet in Visual Composer.");
      }

      // Same reason as createViewsheet's actingSheet/browserUser resolution (see its own
      // comment): the new runtime must be opened as the BROWSER's principal, not the agent's,
      // or the browser's own later attach to it dies on "Invalid user found" -- two principals
      // for the same user differing only by session.
      RuntimeSheet actingSheet = null;

      try {
         if(!SheetSessionService.isComposer(actingSession)) {
            actingSheet = runtimeAccess.getSheetForPairing(
               actingSession.sheetType(), actingSession.runtimeId(), user);
         }
      }
      catch(PairingException e) {
         // Unlike createViewsheet, this method has no dataSource to default from the acting
         // runtime -- the new worksheet is always blank -- so actingSheet is used here ONLY to
         // resolve the browser principal, never for content. That is exactly the case
         // createViewsheet's own comment tolerates unconditionally (an explicit dataSource never
         // depended on the acting runtime before it started fetching it just for the principal),
         // so there is no "genuinely needs it" branch here to fail loud on: a still-valid
         // JoinSession whose underlying runtime cache already expired must not block minting a
         // brand-new, unrelated worksheet. Fall back to the agent's own principal and proceed.
         if(e.getKind() != PairingException.Kind.SESSION_EXPIRED) {
            throw e;
         }

         actingSheet = null;
      }

      Principal browserUser = browserPrincipal(actingSession, actingSheet, user);
      String runtimeId = viewsheetService.openTemporaryWorksheet(browserUser, null);

      // Bug #76738: openTemporaryWorksheet(browserUser, null) does NOT leave the runtime
      // entry-less -- WorksheetEngine.openTemporaryWorksheet falls back to
      // getTemporaryAssetEntry(user, WORKSHEET) internally when handed a null entry, exactly
      // mirroring openTemporaryViewsheet's own getTemporaryAssetEntry(user, VIEWSHEET) fallback.
      // The runtime already has a real (TEMPORARY_SCOPE, "Untitled-N") identity; fetch it back the
      // same way createViewsheet already does for its own runtime, instead of assuming (wrongly)
      // that a still-unsaved worksheet has none. Sending assetId(null) here previously fed a
      // literal null all the way down to OpenWorksheetEvent.id() -- a non-@Nullable field -- which
      // failed to even deserialize server-side (HttpMessageNotReadableException, 400) the moment
      // the browser tried to actually open the tab.
      //
      // Fetch with browserUser, not the raw agent user: the runtime was just registered under
      // browserUser (immediately above), and WorksheetEngine.getSheet enforces rs.matches(user)
      // -- full Principal equality -- before falling back to the pairedAgent bypass. Passing the
      // raw agent principal would only happen to work because getSheetForPairing (above) already
      // set that bypass flag as a side effect of resolving the ACTING session -- it would NOT work
      // (Invalid user found, this bug's own mechanism, at this new call site) if that incidental
      // flag were ever absent. createViewsheet's equivalent fetch
      // (viewsheetService.getViewsheet(runtimeId, browserUser)) already uses browserUser for
      // exactly this reason -- match that established, self-sufficient pattern.
      AssetEntry newWsEntry = worksheetService.getWorksheet(runtimeId, browserUser).getEntry();

      // The acting session's own socket/owner, exactly like createViewsheet mints in the reverse
      // direction -- no new pairing code, and the new session is opened whole-sheet (null
      // editorContext), matching how a freshly-created worksheet has always been opened.
      JoinSession wsSession = sheetSessions.open(runtimeId, actingSession.ownerIdentity(),
                                                  SheetType.WORKSHEET,
                                                  actingSession.socketSessionId(),
                                                  actingSession.socketUserName(), null);

      // Tells the Composer tab bar an agent is now attached to this runtime -- carried on the
      // OpenComposerAssetCommand below, same as openBaseWorksheet/createViewsheet's attach paths
      // (see OpenComposerAssetCommand.agentActive()'s doc for why a separate sendAgentActive push
      // does not work for a runtime the browser has not opened yet).
      OpenComposerAssetCommand command = OpenComposerAssetCommand.builder()
         .assetId(newWsEntry.toIdentifier())
         .viewsheet(false)
         .runtimeId(runtimeId)
         .agentActive(true)
         .closeRuntimeOnTabClose(true)
         .agentOwnerLabel(PairingUtil.label(wsSession.ownerIdentity()))
         .build();

      broadcast.sendToComposer(actingSession.socketSessionId(), command);

      return wsSession;
   }

   /**
    * One sheet tab open in a Composer browser tab, as {@link #listOpenSheets} reports it.
    *
    * @param runtimeId     the runtime the tab shows; pass it to {@link #attachOpenSheet}
    * @param sheetType     {@code viewsheet} or {@code worksheet}
    * @param label         the tab's name
    * @param path          the saved asset's repository path, or {@code null} for a sheet that was
    *                      never saved
    * @param modified      whether the tab has changes not saved yet
    * @param agentAttached whether an agent session is already bound to the runtime
    */
   public record OpenSheetTab(String runtimeId, String sheetType, String label, String path,
                              boolean modified, boolean agentAttached) {}

   /**
    * The sheet tabs open in the Composer browser tab that Composer session {@code token} pairs
    * (Bug #82242): the design runtimes of the session's own user that were opened on that page's
    * socket (any socket the page has used, so a reconnect does not hide them). Saved or not.
    *
    * @throws IllegalArgumentException when {@code token} is not a live Composer session of the
    *                                  caller
    */
   public List<OpenSheetTab> listOpenSheets(String token, Principal user) throws Exception {
      JoinSession composer = requireComposerSession(token, user, "attach_open_sheet");
      List<OpenSheetTab> tabs = new ArrayList<>();

      for(RuntimeSheet rs : composerTabRuntimes(composer)) {
         AssetEntry entry = rs.getEntry();
         boolean saved = entry != null && entry.getScope() != AssetRepository.TEMPORARY_SCOPE;
         String label = entry == null ? rs.getID()
            : entry.getName() != null ? entry.getName() : entry.toView();
         tabs.add(new OpenSheetTab(
            rs.getID(), rs instanceof RuntimeViewsheet ? "viewsheet" : "worksheet", label,
            saved ? entry.getPath() : null, rs.getSavePoint() != rs.getCurrent(),
            !sheetSessions.findAllOnRuntime(rs.getID()).isEmpty()));
      }

      return tabs;
   }

   /**
    * Pairs the caller to a sheet tab already open in the Composer tab that Composer session
    * {@code token} pairs (Bug #82242), with its live, unsaved state: a whole-sheet session on that
    * runtime, bound to the page's socket like a sheet opened through it. Only a runtime
    * {@link #listOpenSheets} lists can be attached, so the runtime is the session user's own,
    * a design runtime, and on this page.
    *
    * @param force worksheets only: close a worksheet session already held for this identity on a
    *              different worksheet instead of refusing
    * @throws IllegalArgumentException naming the problem and the next call
    */
   public JoinSession attachOpenSheet(String token, Principal user, String runtimeId,
                                      boolean force)
      throws Exception
   {
      JoinSession composer = requireComposerSession(token, user, "attach_open_sheet");

      if(runtimeId == null || runtimeId.isBlank()) {
         throw new IllegalArgumentException(
            "Provide the runtimeId of the open sheet to attach to; call attach_open_sheet " +
            "without arguments to list the sheets open in the Composer.");
      }

      RuntimeSheet target = null;

      for(RuntimeSheet rs : composerTabRuntimes(composer)) {
         if(runtimeId.trim().equals(rs.getID())) {
            target = rs;
            break;
         }
      }

      if(target == null) {
         throw new IllegalArgumentException(
            "No sheet with runtimeId '" + runtimeId.trim() + "' is open in the connected " +
            "Composer tab. Call attach_open_sheet without arguments to list the open sheets, or " +
            "open a saved one with open_viewsheet / open_worksheet.");
      }

      boolean isViewsheet = target instanceof RuntimeViewsheet;
      SheetType type = isViewsheet ? SheetType.VIEWSHEET : SheetType.WORKSHEET;

      if(!isViewsheet) {
         JoinSession held = sheetSessions.findOpen(composer.ownerIdentity(), SheetType.WORKSHEET);

         if(held != null && target.getID().equals(held.runtimeId()) && held.editorContext() == null) {
            // already attached to this very worksheet: hand back the session it has
            return held;
         }

         releaseHeldWorksheetSession(composer.ownerIdentity(), force, "attach_open_sheet");
      }

      JoinSession session = sheetSessions.open(target.getID(), composer.ownerIdentity(), type,
                                               composer.socketSessionId(),
                                               composer.socketUserName(), null);

      // the runtime now pushes to the page's current socket, whichever one it was opened on
      target.setSocketSessionId(composer.socketSessionId());

      if(composer.socketUserName() != null) {
         target.setSocketUserName(composer.socketUserName());
      }

      try {
         broadcast.sendAgentActive(session);
      }
      catch(Exception ex) {
         LOG.warn("Open sheet attached, but notifying the browser failed (runtimeId={})",
                  target.getID(), ex);
      }

      return session;
   }

   /**
    * The live Composer session {@code token} names, for the caller.
    *
    * @throws IllegalArgumentException when it is not one, saying why
    */
   private JoinSession requireComposerSession(String token, Principal user, String toolName)
      throws PairingException
   {
      JoinSession composer = sheetSessions.peekComposer(token, agentKey(user));
      requireComposerStillOpen(composer, token);

      if(composer == null) {
         throw new IllegalArgumentException(
            "No connected Composer session: " + token + ". " + toolName + " needs a Composer " +
            "pairing; ask the user to click the link icon in the Composer toolbar and run " +
            "connect_sheet with the code.");
      }

      JoinSession acting = sheetSessions.resolveActing(token, agentKey(user));
      requireComposerStillOpen(acting, token);

      if(acting == null) {
         throw new IllegalArgumentException(
            "No connected Composer session: " + token + ". " + toolName + " needs a Composer " +
            "pairing; ask the user to click the link icon in the Composer toolbar and run " +
            "connect_sheet with the code.");
      }

      requireComposerConnected(acting);
      return acting;
   }

   /**
    * The design runtimes open on the page of {@code composer}, owned by its own user. Matched by
    * every socket id the page has used, since a runtime keeps the id it was opened on until
    * something re-stamps it.
    */
   private List<RuntimeSheet> composerTabRuntimes(JoinSession composer) {
      Principal browser = sheetSessions.composerBrowser(composer.sessionToken());

      if(browser == null) {
         return List.of();
      }

      Set<String> sockets = sheetSessions.composerSocketIds(composer.sessionToken());
      Map<String, RuntimeSheet> byId = new LinkedHashMap<>();
      RuntimeSheet[] viewsheets = viewsheetService.getRuntimeViewsheets(browser);
      RuntimeSheet[] worksheets = worksheetService.getRuntimeSheets(browser);

      for(RuntimeSheet[] group : Arrays.asList(viewsheets, worksheets)) {
         if(group == null) {
            continue;
         }

         for(RuntimeSheet rs : group) {
            if(rs == null || rs.getID() == null || byId.containsKey(rs.getID()) ||
               rs.getID().contains(ViewsheetService.PREVIEW_VIEWSHEET) ||
               ViewerModePolicy.isViewerRuntime(rs) ||
               !(rs instanceof RuntimeViewsheet || rs instanceof RuntimeWorksheet) ||
               rs.getSocketSessionId() == null || !sockets.contains(rs.getSocketSessionId()) ||
               rs.getUser() == null ||
               !PairingUtil.sameLogicalUser(composer.ownerIdentity(), rs.getUser()))
            {
               continue;
            }

            byId.put(rs.getID(), rs);
         }
      }

      return new ArrayList<>(byId.values());
   }

   /**
    * The principal a sheet opened or created through {@code actingSession} is opened as: the
    * browser's, so the browser can attach to the new runtime. A sheet session takes it from its
    * runtime's owner, a Composer session (Bug #82242) from the page that minted it. Falls back to
    * the agent's own principal when neither is known, as before.
    */
   private Principal browserPrincipal(JoinSession actingSession, RuntimeSheet actingSheet,
                                      Principal user)
   {
      if(actingSheet != null) {
         return actingSheet.getUser();
      }

      Principal browser = SheetSessionService.isComposer(actingSession)
         ? sheetSessions.composerBrowser(actingSession.sessionToken()) : null;
      return browser == null ? user : browser;
   }

   /**
    * Refuses to act through a Composer session whose page connection is gone and may still come
    * back (its reconnect grace): an open or create would be pushed to a socket nobody listens on,
    * reported as a success while no tab shows it (Bug #82242).
    */
   private void requireComposerConnected(JoinSession acting) {
      if(SheetSessionService.isComposer(acting) &&
         sheetSessions.isComposerDisconnected(acting.sessionToken()))
      {
         throw new IllegalArgumentException(
            "The Composer tab's connection to the server dropped and has not come back yet. " +
            "Wait a few seconds and retry; if it still fails, the tab was reloaded or closed and " +
            "the user needs to click the link icon for a new code.");
      }
   }

   /**
    * Refuses a token whose Composer session ended with its tab (Bug #82242) with the text that
    * says so, rather than the generic "invalid or expired session".
    */
   private void requireComposerStillOpen(JoinSession actingSession, String token)
      throws PairingException
   {
      if(actingSession == null &&
         SheetSessionService.COMPOSER_CLOSED.equals(sheetSessions.endedReason(token)))
      {
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
                                    SheetJoinService.COMPOSER_CLOSED_TEXT);
      }

      // the sheet token an open_*/create_* call was driven by can be a session the user's
      // Disconnect ended along with the Composer's
      if(actingSession == null &&
         SheetSessionService.USER_DISCONNECTED.equals(sheetSessions.endedReason(token)))
      {
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
                                    SheetSessionService.USER_DISCONNECTED_TEXT);
      }
   }

   private static String agentKey(Principal agent) {
      if(agent instanceof XPrincipal p) {
         IdentityID id = IdentityID.getIdentityIDFromKey(p.getName());
         return id != null ? id.convertToKey() : p.getName();
      }

      return agent != null ? agent.getName() : null;
   }

   private final ViewsheetSessionService viewsheetSessions;
   private final SheetSessionService sheetSessions;
   private final WorksheetService worksheetService;
   private final SecurityProvider securityProvider;
   private final SheetAgentBroadcastService broadcast;
   private final ViewsheetService viewsheetService;
   private final SheetRuntimeAccess runtimeAccess;
}
