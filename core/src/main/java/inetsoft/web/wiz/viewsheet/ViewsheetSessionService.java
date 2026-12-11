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

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.security.IdentityID;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.InvalidDependencyException;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.web.binding.controller.ModifyCalculateFieldService;
import inetsoft.web.viewsheet.command.LoadTableDataCommand;
import inetsoft.web.viewsheet.controller.UndoRedoServiceProxy;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.wiz.dispatch.CapturingCommandDispatcher;
import inetsoft.web.wiz.dispatch.CommandErrorException;
import inetsoft.web.wiz.dispatch.ConsoleMessageCapture;
import inetsoft.web.wiz.pairing.*;
import inetsoft.web.wiz.script.PaneScopeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Resolves a pairing session to a live viewsheet runtime and runs mutations against it.
 *
 * <p>Mirrors {@code ScriptEditService.resolve}, including the socket-session plumbing that
 * makes broadcasts reach the browser.
 *
 * <p>Mutations run under a {@link CapturingCommandDispatcher} rather than a dummy one:
 * composer services report failure by dispatching a {@code MessageCommand} of
 * {@code Type.ERROR} and returning normally, so a dispatcher that drops commands turns every
 * such failure into a silent success.
 */
@Service
public class ViewsheetSessionService {
   private static final Logger LOG = LoggerFactory.getLogger(ViewsheetSessionService.class);

   @Autowired
   public ViewsheetSessionService(SheetSessionService sessions,
                                  SheetRuntimeAccess runtimeAccess,
                                  SheetAgentBroadcastService broadcast,
                                  UndoRedoServiceProxy undoRedoService)
   {
      this.sessions = sessions;
      this.runtimeAccess = runtimeAccess;
      this.broadcast = broadcast;
      this.undoRedoService = undoRedoService;
   }

   /**
    * Resolves {@code sessionToken} for whole-sheet work, refusing a pane-scoped session.
    *
    * <p>The one resolution every endpoint of {@code ViewsheetAssemblyAgentController} and
    * {@code BindingAgentController} funnels through -- {@link #resolve}, {@link #runtimeId} and
    * {@link #mutate} all start here, and so does every binding/property/condition service they
    * delegate to. Putting the pane-scope refusal here rather than at ~30 endpoints is what makes
    * it impossible for a NEW endpoint on either controller to be added without it: there is no
    * other way in.
    *
    * <p>Deliberately refuses reads as well as writes. A pane grant names one script location; on
    * these surfaces there is no target to check it against, so "read-only" is not a narrower
    * grant, just an unenforced one -- and the read paths here ({@code runtimeId} in particular)
    * hand the runtime id straight to composer services that write.
    *
    * @see PaneScopeService#requireWholeSheetSession
    */
   public JoinSession requireSession(String sessionToken, Principal agent) throws PairingException {
      JoinSession session = requireSessionAllowingPaneScope(sessionToken, agent);
      PaneScopeService.requireWholeSheetSession(session);
      return session;
   }

   /**
    * Resolves {@code sessionToken} WITHOUT the pane-scope refusal {@link #requireSession}
    * applies.
    *
    * <p>Exactly two callers: {@link SheetOpenService}, which must inspect a pane-scoped session
    * in order to refuse it with a message naming {@code open_base_worksheet} specifically -- see
    * that class -- and {@link #requireCellSession}, the ONE helper through which the three
    * {@code calc/cell} endpoints serve a {@code calcTableCell} session, and which always applies
    * {@link PaneScopeService#requireCellGrant} (so a calcField or assemblyMain grant is still
    * refused there). Anything else that reaches for this instead of {@link #requireSession} is
    * re-opening the hole: a pane token is not a whole-sheet handle, and the name says so.
    */
   public JoinSession requireSessionAllowingPaneScope(String sessionToken, Principal agent)
      throws PairingException
   {
      JoinSession session = sessions.resolve(sessionToken, agentKey(agent));

      if(session == null) {
         // A viewer session that ended with its page says so (same kind, so the plugin's reaper
         // still clears it); every other end keeps the generic text.
         if(SheetSessionService.VIEWER_CLOSED.equals(sessions.endedReason(sessionToken))) {
            throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
                                       ViewerModePolicy.VIEWER_CLOSED_TEXT);
         }

         throw SheetSessionService.notLive(
            sessions, sessionToken,
            "Invalid or expired viewsheet session: " + sessionToken +
            ". Ask the user for a fresh pairing code and run connect_sheet again.");
      }

      return session;
   }

   /**
    * Moves the runtime one checkpoint back ({@code undo}) or forward, and reports whether it moved.
    *
    * <p>Runs the native {@code UndoRedoService} rather than only {@code RuntimeViewsheet#undo}: a
    * checkpoint holds the sheet definition only, and the runtime state outside it (a Form table's
    * pending edited/added/deleted rows in its cached {@code FormTableLens}) is dropped by the
    * refresh the native service runs after restoring the checkpoint. Restoring the checkpoint
    * alone reported {@code undone:true} while a pending Form edit survived (Bug #81307). The
    * commands the native service dispatches are captured; the caller's own broadcast is what
    * reaches the paired browser, except for the {@code LoadTableDataCommand}s, which are returned
    * in {@link CheckpointRestore#tableData()} for the caller to forward: table, crosstab and calc
    * table cells reach the client only through that command, never through the object model the
    * broadcast carries, so without it a restored table keeps painting the state it had before the
    * undo (Bug #81305). Every other captured command is dropped on purpose -- a
    * {@code RemoveVSObjectCommand} is already sent by {@code broadcastRemovedAssemblies}.
    * Restoring a checkpoint discards the pending edits of every Form table on the sheet, not only
    * the one the undone step touched.
    *
    * <p>An ERROR the refresh dispatches (a table of the restored state that fails to execute) is
    * logged, not thrown: the checkpoint pointer has already moved by then, so failing the call
    * would skip the caller's broadcast and invite a retry that undoes one more step.
    */
   public CheckpointRestore restoreCheckpoint(RuntimeViewsheet rvs, Principal agent,
                                              String linkUri, boolean undo)
      throws Exception
   {
      int before = rvs.getCurrent();
      List<CommandDispatcher.Command> tableData = new ArrayList<>();

      CapturingCommandDispatcher.withCapturingDispatcher(agent, dispatcher -> {
         int mark = dispatcher.capturedCount();

         try {
            if(undo) {
               undoRedoService.undo(rvs.getID(), agent, linkUri, dispatcher);
            }
            else {
               undoRedoService.redo(rvs.getID(), agent, linkUri, dispatcher);
            }
         }
         finally {
            for(String error : dispatcher.consumeErrorsSince(mark)) {
               LOG.warn("The viewsheet refresh after {} reported: {}", undo ? "undo" : "redo",
                        error);
            }

            for(CommandDispatcher.Command command : dispatcher.getCapturedCommands()) {
               if(command != null && command.getCommand() instanceof LoadTableDataCommand) {
                  tableData.add(command);
               }
            }
         }

         return null;
      });

      return new CheckpointRestore(rvs.getCurrent() != before, tableData);
   }

   /**
    * The outcome of {@link #restoreCheckpoint}.
    *
    * @param moved     whether the checkpoint pointer moved
    * @param tableData the {@code LoadTableDataCommand}s the native refresh dispatched, to be
    *                  forwarded to the paired browser
    */
   public record CheckpointRestore(boolean moved, List<CommandDispatcher.Command> tableData) {
   }

   public RuntimeViewsheet resolve(String sessionToken, Principal agent) throws PairingException {
      return open(requireSession(sessionToken, agent), agent);
   }

   private RuntimeViewsheet open(JoinSession session, Principal agent) throws PairingException {
      RuntimeViewsheet rvs = (RuntimeViewsheet) runtimeAccess.getSheetForPairing(
         SheetType.VIEWSHEET, session.runtimeId(), agent);
      applySocketSession(rvs, session);
      return rvs;
   }

   /**
    * Resolves {@code sessionToken} for work on ONE cell of a freehand table: a whole-sheet session
    * passes as it always did, and a {@code calcTableCell} session passes only for the cell it was
    * paired at ({@link PaneScopeService#requireCellGrant}). Every other pane grant is refused.
    *
    * <p>The single funnel for the cell-scoped exemption -- {@link #resolveForCell},
    * {@link #readForCell} and {@link #mutateForCell} all start here, so no caller can reach a cell
    * grant without the cell comparison.
    */
   public JoinSession requireCellSession(String sessionToken, Principal agent, String assembly,
                                         int row, int col)
      throws PairingException
   {
      JoinSession session = requireSessionAllowingPaneScope(sessionToken, agent);
      PaneScopeService.requireCellGrant(session, assembly, row, col);
      return session;
   }

   /** {@link #resolve} for a cell-addressed read; see {@link #requireCellSession}. */
   public RuntimeViewsheet resolveForCell(String sessionToken, Principal agent, String assembly,
                                          int row, int col)
      throws PairingException
   {
      return open(requireCellSession(sessionToken, agent, assembly, row, col), agent);
   }

   /**
    * Whether {@code sessionToken} still names a live session, with no owner/pane-scope check --
    * a pure liveness probe for {@code LayoutSessionService}'s own scheduled cleanup sweep, which
    * has no {@code Principal} to check against and no need for one: it is deciding whether to
    * free a preview-clone resource, not authorizing an action. Do not use this for anything that
    * needs an authorization decision -- use {@link #resolve} for that.
    */
   public boolean isSessionLive(String sessionToken) {
      return sessions.isLive(sessionToken);
   }

   /**
    * The runtime id for a paired session.
    *
    * <p>Grants the ownership bypass as a side effect, because every caller of this method hands the
    * id to a <em>composer</em> service, which re-resolves the sheet and enforces ownership against
    * the agent's principal. Without it those services fail with {@code InvalidUserException} while
    * the ones that go through {@link #resolve} or {@link #mutate} succeed — an inconsistency with
    * no visible cause, since both look like ordinary reads from the outside.
    */
   public String runtimeId(String sessionToken, Principal agent) throws PairingException {
      String runtimeId = requireSession(sessionToken, agent).runtimeId();
      runtimeAccess.grantOwnershipBypass(SheetType.VIEWSHEET, runtimeId, agent);
      return runtimeId;
   }

   /**
    * Resolve, run the mutation under a capturing dispatcher, checkpoint, broadcast.
    *
    * <p>One checkpoint per call, matching what a single Composer dialog OK does, so the
    * human's Ctrl+Z steps back through agent edits one at a time.
    *
    * @return the messages of any {@code MessageCommand}s of {@code Type.WARNING} the mutation
    *         dispatched, plus {@link SheetAgentBroadcastService#SESSION_GONE_NOTICE} when the
    *         paired browser's socket session no longer exists and so was not refreshed, plus
    *         any script-execution failure it reported as an INFO (see
    *         {@link CapturingCommandDispatcher#getScriptFailures()}) -- e.g. a best-effort post-write refresh step that was contained rather
    *         than allowed to fail the whole call. Empty when nothing warned. Unlike an ERROR
    *         (which fails the call via {@link CommandErrorException}), a WARNING does not stop
    *         the write from being reported as a success; the caller decides whether/how to
    *         surface these to the agent.
    */
   public List<String> mutate(String sessionToken, Principal agent, Mutation mutation)
      throws Exception
   {
      return mutate(requireSession(sessionToken, agent), agent,
                    (rvs, runtimeId, dispatcher, cellScoped) ->
                       mutation.run(rvs, runtimeId, dispatcher), true);
   }

   /**
    * {@link #mutate} for a call that changes nothing the user could take back, such as the
    * whole-sheet refresh (Bug #83824). Everything else is the same (capture, write-revision bump,
    * broadcast to the paired browser), but no undo checkpoint is added, so the human's Ctrl+Z
    * still reverts their last real edit instead of the invisible refresh.
    */
   public List<String> mutateWithoutCheckpoint(String sessionToken, Principal agent,
                                               Mutation mutation)
      throws Exception
   {
      return mutate(requireSession(sessionToken, agent), agent,
                    (rvs, runtimeId, dispatcher, cellScoped) ->
                       mutation.run(rvs, runtimeId, dispatcher), false);
   }

   /**
    * {@link #mutate} for a cell-addressed write; see {@link #requireCellSession}. The mutation is
    * told whether the session is cell-scoped, because a cell grant may write only the cell's
    * formula and the caller has to hold the write to that.
    */
   public List<String> mutateForCell(String sessionToken, Principal agent, String assembly,
                                     int row, int col, CellMutation mutation)
      throws Exception
   {
      return mutate(requireCellSession(sessionToken, agent, assembly, row, col), agent, mutation,
                    true);
   }

   private List<String> mutate(JoinSession session, Principal agent, CellMutation mutation,
                               boolean checkpoint)
      throws Exception
   {
      RuntimeViewsheet rvs = open(session, agent);

      // refused before any write, including persistCalcFieldAggregates below (Bug #82612)
      try(ExportWriteGuard guard = ExportWriteGuard.begin(rvs, agent)) {
         return mutateGuarded(session, agent, mutation, rvs, checkpoint);
      }
   }

   private List<String> mutateGuarded(JoinSession session, Principal agent,
                                      CellMutation mutation, RuntimeViewsheet rvs,
                                      boolean checkpoint)
      throws Exception
   {
      boolean cellScoped = PaneScopeService.isCellGrant(session.editorContext());
      // set when a refused dependency cycle was rolled back, so no undo step is added for it
      boolean rolledBack = false;

      List<String> warnings = List.of();
      // set by the broadcast in the finally block below when the browser's socket session is gone
      String notDelivered = null;
      // LoadTableDataCommands the mutation dispatched; the capturing dispatcher swallows them, so
      // they are forwarded to the paired browser after the refresh (Bug #80736)
      List<CommandDispatcher.Command> producedCommands = new ArrayList<>();

      // The checkpoint and the broadcast happen even when the mutation fails. A composer service
      // partially applies before it ERRORs -- that is precisely why it ERRORs rather than throwing
      // -- so on failure the runtime holds a half-applied edit. Letting the exception escape first
      // meant no checkpoint and no broadcast: the human's Composer kept rendering pre-edit state
      // while the runtime had moved, the next agent edit built on that divergence, and Ctrl+Z had
      // no step for the partial change. The partial edit is real, so it gets an undo step and the
      // browser is told about it.
      persistCalcFieldAggregates(rvs);
      // inside a batch (see #batch) this write defers its checkpoint and broadcast to the end
      MutationBatch batch = BATCH.get();
      batch = batch != null && batch.runtimeId.equals(session.runtimeId()) ? batch : null;
      // what the paired viewer draws before the edit, so an assembly the edit shows again is
      // added to it instead of refreshed (the viewer ignores a refresh for an object it removed)
      Set<String> drawnBefore = batch != null && batch.drawnBefore != null ?
         batch.drawnBefore : broadcast.drawnAssemblyNames(rvs);

      try {
         // the console scope also installs the ASSET_EXCEPTIONS list a failing assembly script is
         // recorded into (Bug #82316)
         warnings = ConsoleMessageCapture.scope(session.runtimeId(), () ->
            CapturingCommandDispatcher.withCapturingDispatcher(agent, dispatcher -> {
               try {
                  mutation.run(rvs, session.runtimeId(), dispatcher, cellScoped);
               }
               finally {
                  producedCommands.addAll(dispatcher.getCapturedCommands());
               }

               return dispatcher.getWarnings();
            }));
      }
      catch(CommandErrorException e) {
         CommandErrorException noted = new CommandErrorException(
            e.getErrors(),
            "the edit may be partially applied; the runtime and your Composer have been " +
            "refreshed to match, and one undo step covers whatever was applied");
         noted.initCause(e.getCause());
         throw noted;
      }
      catch(InvalidDependencyException | IllegalArgumentException e) {
         // A refused dependency cycle (Bug #81884): the service applied the edit before the
         // check threw, and the native Composer rolls back to the last checkpoint here. Without
         // it the runtime kept the invalid binding and later calls failed on it.
         // An IllegalArgumentException is a refusal of the request (Bug #82429): the whole call
         // is undone, so a refused write leaves no empty undo step and no half-applied part.
         try {
            // The current checkpoint, not the newest: after an undo they differ.
            rvs.restoreCurrentCheckpoint();
         }
         catch(RuntimeException restoreFailure) {
            LOG.warn("Could not restore the checkpoint after a refused dependency", restoreFailure);
         }

         rolledBack = true;
         throw e;
      }
      finally {
         Viewsheet vs = rvs.getViewsheet();

         if(batch != null && checkpoint) {
            // the batch adds the one checkpoint and does the one broadcast when it ends
            batch.record(drawnBefore, producedCommands);
         }
         else if(vs != null && !rolledBack) {
            // also covers a binder this very mutation added, and puts it in the undo snapshot
            persistCalcFieldAggregates(rvs);

            if(checkpoint) {
               rvs.addCheckpoint(vs.prepareCheckpoint());
            }

            // a table that shows an aggregate calc field depends on aggregates bound in other
            // assemblies, and the native edit loads only the written one (Bug #82590); a batch
            // writes formats only, so it is left out
            DependentTableCells.produce(rvs, agent, producedCommands);
         }

         // Every mutation through this method is a write to the live viewsheet, whether or not
         // it fully succeeded (see the partial-apply reasoning above the checkpoint call, which
         // applies identically here) -- and every one of the 20+ Composer dialogs that embed a
         // script pane, or otherwise commit through VSObjectPropertyService/
         // VSConditionDialogService/ViewsheetPropertyDialogService, checks this counter before
         // committing its own stale snapshot. Without this bump, an agent write that lands
         // through this seam (chart binding, aesthetics, table binding, calc layout -- anything
         // that does not go through one of those three services directly) is invisible to that
         // check: a human's dialog, opened before the agent's write and read at a now-stale
         // revision, would still match on commit and silently overwrite it. See
         // 2026-08-17-write-coordination-design.md / -implementation.md.
         rvs.bumpWriteRevision();

         if(batch == null || !checkpoint) {
            producedCommands.addAll(
               broadcast.broadcastVisibilityChanges(rvs, session.runtimeId(), agent, drawnBefore,
                                                       producedCommands));
            notDelivered = broadcast.broadcastRefresh(rvs, SheetType.VIEWSHEET,
                                                      session.runtimeId(), agent,
                                                      producedCommands);
         }
      }

      // Reached only when the mutation did not throw: a failed edit (the finally block above
      // already refreshed the browser) must not move the user's tab (Bug #80379).
      if(batch == null || !checkpoint) {
         broadcast.focusSheet(rvs, session.runtimeId());
      }

      if(notDelivered != null) {
         // the dispatcher's list may be immutable
         warnings = new ArrayList<>(warnings);
         warnings.add(notDelivered);
      }

      return warnings;
   }

   /**
    * Runs {@code body}, which makes any number of {@link #mutate} calls for this session, as ONE
    * undo step (Bug #82419: a Format Painter copy writes many parts, and the human's Ctrl+Z
    * must revert the copy as a whole, the way one painter click does in the Composer).
    *
    * <p>Each inner mutate runs exactly as it does alone -- same capture, same warnings, same
    * write-revision bump -- except that it neither adds a checkpoint nor broadcasts. When the body
    * ends, normally or by exception, the batch adds one checkpoint and does one broadcast, but
    * only if some inner mutate ran (a body that wrote nothing leaves no undo step). A mutate of
    * another runtime, or one made on another thread, is not part of the batch.
    *
    * @return the body's value and the number of checkpoints added
    */
   public <T> BatchResult<T> batch(String sessionToken, Principal agent, BatchBody<T> body)
      throws Exception
   {
      JoinSession session = requireSession(sessionToken, agent);
      RuntimeViewsheet rvs = open(session, agent);

      if(BATCH.get() != null) {
         throw new IllegalStateException("A mutation batch cannot be nested.");
      }

      MutationBatch batch = new MutationBatch(session.runtimeId());
      BATCH.set(batch);
      boolean completed = false;
      T value = null;

      try {
         value = body.run();
         completed = true;
      }
      finally {
         BATCH.remove();
         commitBatch(batch, rvs, agent, completed);
      }

      return new BatchResult<>(value, batch.checkpoints, batch.notDelivered);
   }

   private void commitBatch(MutationBatch batch, RuntimeViewsheet rvs, Principal agent,
                            boolean completed)
   {
      if(!batch.dirty) {
         return;
      }

      Viewsheet vs = rvs.getViewsheet();

      if(vs != null) {
         persistCalcFieldAggregates(rvs);
         rvs.addCheckpoint(vs.prepareCheckpoint());
         batch.checkpoints = 1;
      }

      batch.commands.addAll(
         broadcast.broadcastVisibilityChanges(rvs, batch.runtimeId, agent, batch.drawnBefore,
                                              batch.commands));
      batch.notDelivered = broadcast.broadcastRefresh(rvs, SheetType.VIEWSHEET, batch.runtimeId,
                                                      agent, batch.commands);

      if(completed) {
         broadcast.focusSheet(rvs, batch.runtimeId);
      }
   }

   /** The work {@link #batch} runs under one checkpoint. */
   @FunctionalInterface
   public interface BatchBody<T> {
      T run() throws Exception;
   }

   /**
    * @param value         what the body returned
    * @param checkpoints   undo steps added: 1 when at least one write ran, else 0
    * @param notDelivered  {@link SheetAgentBroadcastService#SESSION_GONE_NOTICE} when the paired
    *                      browser was not refreshed, else null
    */
   public record BatchResult<T>(T value, int checkpoints, String notDelivered) {
   }

   /** The state of the batch open on this thread; see {@link #batch}. */
   private static final class MutationBatch {
      MutationBatch(String runtimeId) {
         this.runtimeId = runtimeId;
      }

      void record(Set<String> drawn, List<CommandDispatcher.Command> produced) {
         dirty = true;

         if(drawnBefore == null) {
            drawnBefore = drawn;
         }

         commands.addAll(produced);
      }

      final String runtimeId;
      final List<CommandDispatcher.Command> commands = new ArrayList<>();
      Set<String> drawnBefore;
      boolean dirty;
      int checkpoints;
      String notDelivered;
   }

   private static final ThreadLocal<MutationBatch> BATCH = new ThreadLocal<>();

   /**
    * Keeps the aggregates an aggregate calc field reads alive after the assembly binding them
    * is removed or re-bound (Bug #78969). Best effort: a failure here must never fail or alter
    * the user's mutation.
    */
   private static void persistCalcFieldAggregates(RuntimeViewsheet rvs) {
      try {
         Viewsheet vs = rvs.getViewsheet();

         if(vs != null) {
            ModifyCalculateFieldService.persistUsedAggregateRefs(vs);
         }
      }
      catch(Exception e) {
         LOG.warn("Could not persist the aggregates used by calc fields", e);
      }
   }

   /**
    * Pushes the just-written text of a script/calc-field expression to the browser holding
    * {@code rvs}'s paired session -- see {@code SheetAgentBroadcastService.broadcastScriptRefresh}
    * (which this delegates to verbatim) for the full rationale and the client-side clobber guard
    * it depends on.
    *
    * <p>A thin pass-through rather than folding this into {@link #mutate} itself: unlike the
    * unconditional per-mutation {@code broadcastRefresh} call {@link #mutate}'s own
    * {@code finally} block already makes, this one needs the written target's identity
    * (kind/assembly/name) and new text, which only the caller's mutation lambda -- not this
    * generic method -- knows. {@code CalcFieldAgentService.modify} is the one caller today.
    */
   public void broadcastScriptRefresh(RuntimeViewsheet rvs, String runtimeId, Principal agent,
                                      String kind, String assembly, String name, String text)
   {
      broadcast.broadcastScriptRefresh(rvs, runtimeId, agent, kind, assembly, name, text);
   }

   /**
    * Pushes a fully-populated {@code SetViewsheetInfoCommand} to the browser holding {@code rvs}'s
    * paired session (Bug #81549). The dispatcher handed to a {@link #mutate} lambda only captures
    * commands for the agent's response, so a command sent through it never reaches the Composer;
    * this pass-through uses the paired socket, like {@code broadcastRefresh} does, so the Layout
    * dropdown learns the layouts the agent just wrote.
    */
   public void broadcastViewsheetInfo(RuntimeViewsheet rvs, String runtimeId, Principal agent) {
      broadcast.broadcastViewsheetInfoRefresh(rvs, runtimeId, agent);
   }

   /**
    * Adds the messages {@link #mutate} returned to a response under {@code "warnings"}, the
    * field every warning-relaying wiz endpoint uses. Leaves the response untouched when there
    * are none, so an unwarned call reads exactly as it did before.
    */
   public static void relayWarnings(Map<String, Object> response, List<String> warnings) {
      if(warnings != null && !warnings.isEmpty()) {
         response.put("warnings", warnings);
      }
   }

   /**
    * The body for an endpoint with no payload of its own: {@code null} (an empty 200, as before)
    * when nothing warned, else {@code {"warnings": [...]}}.
    */
   public static Map<String, Object> warningsBody(List<String> warnings) {
      if(warnings == null || warnings.isEmpty()) {
         return null;
      }

      return Map.of("warnings", warnings);
   }

   /**
    * Resolve and run a <b>read</b> under a capturing dispatcher — no checkpoint, no broadcast.
    *
    * <p>Some composer services return their result by <em>dispatching a command</em> rather than
    * returning a value: {@code VSTableLayoutService.getCellScript} and {@code getNamedGroup} both
    * do. Reading those needs the capturing dispatcher, which {@link #resolve} does not supply.
    *
    * <p>{@link #mutate} would supply one, but it also opens a checkpoint and broadcasts — so
    * using it for a read would put a stray Ctrl+Z step in the user's history for having
    * <em>looked</em> at something, and tell their Composer to refresh for a change that never
    * happened. Hence a third entry point rather than a flag on the second.
    */
   public <T> T read(String sessionToken, Principal agent, Read<T> read) throws Exception {
      return read(requireSession(sessionToken, agent), agent, read);
   }

   /** {@link #read} for a cell-addressed read; see {@link #requireCellSession}. */
   public <T> T readForCell(String sessionToken, Principal agent, String assembly, int row,
                            int col, Read<T> read)
      throws Exception
   {
      return read(requireCellSession(sessionToken, agent, assembly, row, col), agent, read);
   }

   private <T> T read(JoinSession session, Principal agent, Read<T> read) throws Exception {
      RuntimeViewsheet rvs = open(session, agent);

      return ConsoleMessageCapture.scope(session.runtimeId(), () ->
         CapturingCommandDispatcher.withCapturingDispatcher(
            agent, dispatcher -> read.run(rvs, session.runtimeId(), dispatcher)));
   }

   @FunctionalInterface
   public interface Mutation {
      void run(RuntimeViewsheet rvs, String runtimeId, CapturingCommandDispatcher dispatcher)
         throws Exception;
   }

   /** A {@link Mutation} that also learns whether the session is scoped to one freehand cell. */
   @FunctionalInterface
   public interface CellMutation {
      void run(RuntimeViewsheet rvs, String runtimeId, CapturingCommandDispatcher dispatcher,
               boolean cellScoped)
         throws Exception;
   }

   /** A read that needs the capturing dispatcher to see a command-delivered result. */
   @FunctionalInterface
   public interface Read<T> {
      T run(RuntimeViewsheet rvs, String runtimeId, CapturingCommandDispatcher dispatcher)
         throws Exception;
   }

   /**
    * Carry the browser's socket session onto the runtime, filling it in ONLY when the runtime
    * does not already have one. Without this at all, a runtime opened by a path with no live
    * browser socket (e.g. {@code open_composer_asset}) would leave
    * {@code SheetAgentBroadcastService} with no socket session to address, silently skipping
    * every broadcast.
    *
    * <p>Deliberately NOT unconditional. {@link JoinSession#socketSessionId()} is captured once
    * at pairing-mint time and never refreshed for the rest of that token's life --
    * {@code SheetSessionService.resolve()} (called on every single agent call under this
    * session) copies the same frozen value forward, it never re-derives it from anywhere live.
    * If this method re-applied that frozen value on every call, it would silently UNDO a
    * human's own later recovery: a manual Composer Refresh re-stamps the runtime's socket
    * unconditionally from a live dispatcher (see {@code CoreLifecycleService}/
    * {@code VSLifecycleControllerService}), and the very next agent call on the same
    * un-re-paired token would stomp that fresh value right back to the stale one this session
    * has always carried -- re-breaking the broadcast, now caused by the agent's own call rather
    * than the original staleness. {@link SheetJoinService#join} is the one place allowed to
    * apply a grant's socket values unconditionally, exactly once per pairing, because that is
    * the one moment those values are provably fresh (captured from the live STOMP mint request
    * that is happening right now, not replayed from an old one).
    */
   private void applySocketSession(RuntimeViewsheet rvs, JoinSession session) {
      if(session.socketSessionId() != null && rvs.getSocketSessionId() == null) {
         rvs.setSocketSessionId(session.socketSessionId());
      }

      if(rvs.getSocketUserName() == null && session.socketUserName() != null) {
         rvs.setSocketUserName(session.socketUserName());
      }
   }

   private String agentKey(Principal agent) {
      if(agent instanceof XPrincipal p) {
         IdentityID id = IdentityID.getIdentityIDFromKey(p.getName());
         return id != null ? id.convertToKey() : p.getName();
      }

      return agent != null ? agent.getName() : null;
   }

   private final SheetSessionService sessions;
   private final SheetRuntimeAccess runtimeAccess;
   private final SheetAgentBroadcastService broadcast;
   private final UndoRedoServiceProxy undoRedoService;
}
