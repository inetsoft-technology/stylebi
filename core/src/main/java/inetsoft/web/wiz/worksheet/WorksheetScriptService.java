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

import inetsoft.report.composition.RuntimeWorksheet;
import inetsoft.sree.SreeEnv;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.ConditionListWrapper;
import inetsoft.uql.HierarchyItem;
import inetsoft.uql.XCondition;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.AggregateInfo;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.SQLBoundTableAssembly;
import inetsoft.uql.asset.TableAssembly;
import inetsoft.uql.asset.Worksheet;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.util.script.ScriptEnv;
import inetsoft.util.script.ScriptEnvRepository;
import inetsoft.web.wiz.pairing.SheetAgentBroadcastService;
import inetsoft.web.wiz.pairing.EditorContext;
import inetsoft.web.wiz.pairing.JoinSession;
import inetsoft.web.wiz.pairing.PairingException;
import inetsoft.web.wiz.pairing.SheetPairingService;
import inetsoft.web.wiz.pairing.SheetType;
import inetsoft.web.wiz.script.DraftText;
import inetsoft.web.wiz.script.PaneScopeService;
import inetsoft.web.wiz.script.ScriptTarget;
import inetsoft.web.wiz.script.model.ScriptInfo;
import inetsoft.web.wiz.script.model.ScriptTargetInfo;
import inetsoft.web.wiz.script.model.ScriptWriteResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Lands {@link ScriptTarget.Kind#WORKSHEET_EXPRESSION}/{@link ScriptTarget.Kind#WORKSHEET_CONDITION}
 * (G2 Task 8) as a thin front door onto {@link WorksheetAgentController}'s existing
 * {@code edit_expression}/{@code edit_condition} ops.
 *
 * <p><b>A front door, not a second writer.</b> The actual mutation always goes through
 * {@link WorksheetAgentController#editOp}, the same op dispatcher {@link
 * WorksheetAgentController#edit} runs, exactly as every other worksheet edit does, so undo/redo
 * and the refresh broadcast stay coherent with the rest of the worksheet. This class only:
 * <ol>
 *   <li>enforces {@link PaneScopeService} so a whole-sheet ("Connect to Claude" toolbar) session
 *       can never reach these two kinds — they have no name or identity at that level, which is
 *       exactly what {@link ScriptTarget.Kind#requiresPaneSession()} encodes;</li>
 *   <li>translates the pane's single free-text edit into the existing op's structured request
 *       (reading the column's current {@code sql}/type flags first, for
 *       {@code worksheetExpression}, so a text-only edit cannot silently flip them); and</li>
 *   <li>refuses — loudly, redirecting to worksheet-chat — any attempt to also change
 *       {@code type}, {@code sql}, or the column's existence, since only the expression/condition
 *       TEXT of the paired location is writable through a pane-scoped session.</li>
 * </ol>
 *
 * <p><b>G2 Task 8b</b> wires this service to {@link WorksheetScriptController}'s real HTTP
 * endpoints and adds its read side: {@link #list} enumerates worksheetExpression/
 * worksheetCondition targets (mirroring {@code ScriptReadService#list(RuntimeViewsheet,
 * JoinSession)}'s whole-sheet-sees-everything / pane-scoped-sees-its-own-grant split), and
 * {@link #read} reads one target's current text, enforcing the exact same three gates {@link
 * #write} does. Before Task 8b, this class had no caller in {@code core/src/main/java} outside
 * itself, so the "front door, not second writer" guarantee above was proven only against a
 * Mockito stub of {@link WorksheetAgentController}.
 */
@Service
public class WorksheetScriptService {

   @Autowired
   public WorksheetScriptService(WorksheetEditService editService,
                                 WorksheetAgentController worksheetController,
                                 SheetAgentBroadcastService broadcast)
   {
      this.editService = editService;
      this.worksheetController = worksheetController;
      this.broadcast = broadcast;
   }

   /** Convenience overload — no other fields were sent alongside {@code text}. */
   public ScriptWriteResult write(JoinSession session, Principal agent, ScriptTarget target,
                                  String text)
      throws Exception
   {
      return write(session, agent, target, text, Map.of());
   }

   /**
    * Writes {@code text} at {@code target} through the worksheet's own edit ops.
    *
    * @param extras any OTHER fields the caller also sent (e.g. {@code type}, {@code sql}, a
    *               rename) — always refused. Pass {@link Map#of()}, or use the 4-arg overload,
    *               when there are none.
    * @return {@code null} for an ordinary edit of an existing location. For a PENDING
    *         (Create Expression) session nothing is written: the text is pushed to the user's
    *         open dialog as a draft and the result says so
    * @throws PairingException if {@code session} may not act on {@code target} (see
    *                          {@link PaneScopeService#check}), {@code target} is not one of the
    *                          two kinds this service serves, {@code extras} is non-empty, the
    *                          targeted expression column does not already exist
    *                          ({@code worksheetExpression}), or {@code text} does not parse as a
    *                          condition ({@code worksheetCondition}).
    */
   public ScriptWriteResult write(JoinSession session, Principal agent, ScriptTarget target,
                                  String text, Map<String, Object> extras)
      throws Exception
   {
      return write(session, agent, target, text, null, null, extras);
   }

   /**
    * Like {@link #write(JoinSession, Principal, ScriptTarget, String, Map)}, also accepting the
    * dialog's SQL/Script switch and return data type.
    *
    * <p>Either of those makes the whole call a DRAFT push into the user's open dialog, for an
    * existing location as much as a pending one: the switch and the return type are dialog state
    * the user confirms with OK, so applying them to the worksheet here would bypass the dialog
    * (and survive its Cancel). {@code text} is then optional; omitted, the dialog keeps its text.
    *
    * @param sql        {@code true} for SQL, {@code false} for Script, {@code null} to leave the
    *                   switch alone. Served for worksheetExpression and worksheetConditionValue
    * @param returnType the return data type, {@code null} to leave it alone. Served for
    *                   worksheetExpression only (a condition value has no return type)
    */
   public ScriptWriteResult write(JoinSession session, Principal agent, ScriptTarget target,
                                  String text, Boolean sql, String returnType,
                                  Map<String, Object> extras)
      throws Exception
   {
      requireServedKind(target);
      requireWorksheetSession(session);
      requirePaneScope(session, target);
      rejectExtras(extras);

      if(sql != null || returnType != null) {
         return pushModeDraft(session, agent, target, text, sql, returnType);
      }

      if(target.kind().isDraftOnly()) {
         return writeDraft(session, agent, target, text);
      }

      // Decided from the grant alone, before any column lookup: a pending session is ALWAYS
      // draft-only, even if a column of that name has since appeared (another session added
      // it), so it can never edit an unrelated column.
      if(isPendingExpression(session, target)) {
         return pushPendingDraft(session, agent, target, text);
      }

      if(text == null) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
                                    "text is required (omit it only when setting 'sql' or 'type').");
      }

      EditRequest req = switch(target.kind()) {
         case WORKSHEET_EXPRESSION -> expressionEditRequest(session, agent, target, text);
         case WORKSHEET_CONDITION -> conditionEditRequest(target, text);
         case WORKSHEET_CONDITION_VALUE -> conditionValueEditRequest(session, agent, target, text);
         // Unreachable: requireServedKind above already refused every other Kind.
         default -> throw new PairingException(
            "'" + target.kind().wireName() + "' is not servable by WorksheetScriptService.");
      };

      // editOp, not edit: edit() is the whole-sheet HTTP surface and now refuses a pane-scoped
      // session outright (whole-branch review finding 1). This call is already narrowed by
      // requirePaneScope above, against the exact target being written -- see editOp's javadoc.
      worksheetController.editOp(session.sessionToken(), req, agent);

      if(target.kind() == ScriptTarget.Kind.WORKSHEET_EXPRESSION ||
         target.kind() == ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE)
      {
         // editOp only repaints the worksheet canvas. An open Edit Expression dialog holds the
         // old text as client state and its OK sends that stale text back over this write, so
         // push the new text for the dialog to show (it parks it behind its own clobber guard if
         // the user has typed). Best effort: the write already succeeded.
         RuntimeWorksheet rws = editService.resolve(session.sessionToken(), agent);

         if(rws != null) {
            stampSocketSession(rws, session);
            broadcast.broadcastScriptRefresh(rws, session.runtimeId(), agent,
                                             target.kind().wireName(), target.assemblyName(),
                                             target.name(), text);
         }
      }

      return null;
   }

   /**
    * The write of a draft-only kind (a variable default or a query's SQL): nothing on the
    * worksheet is touched, the text is pushed into the dialog the user has open. For the SQL kind
    * the Free Form SQL permission is checked FIRST, before the text is looked at, so a user
    * without it learns nothing and nothing is pushed.
    */
   private ScriptWriteResult writeDraft(JoinSession session, Principal agent, ScriptTarget target,
                                        String text)
      throws Exception
   {
      boolean sql = target.kind() == ScriptTarget.Kind.WORKSHEET_SQL_QUERY;

      // Resolved first so the gate can judge the runtime OWNER. This is not a probe: resolve only
      // proves the session belongs to the agent's user and names no table.
      RuntimeWorksheet rws = editService.resolve(session.sessionToken(), agent);

      if(rws == null) {
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
                                    "Runtime not found or expired: " + session.runtimeId());
      }

      if(sql) {
         requireFreeFormSql(rws);
      }

      DraftText.Prepared prepared = sql
         ? DraftText.prepare(text, DraftText.EqualsMode.NONE, null)
         : DraftText.prepare(text, DraftText.EqualsMode.STRIP, this::syntaxProblem);

      stampSocketSession(rws, session);
      boolean sent = broadcast.pushScriptRefresh(rws, session.runtimeId(), agent,
                                                 target.kind().wireName(), target.assemblyName(),
                                                 target.name(), prepared.text());

      if(!sent) {
         throw new PairingException(sql
            ? "The Database Query dialog for '" + target.assemblyName() + "' is not reachable " +
              "(closed or disconnected), so nothing was pushed. Ask the user to reopen the " +
              "dialog, edit the SQL directly and click Connect to Claude next to the SQL box."
            : "The formula dialog for the default value of variable '" + target.assemblyName() +
              "' is not reachable (closed or disconnected), so nothing was pushed. Ask the user " +
              "to reopen the formula dialog and click Connect to Claude.");
      }

      boolean pendingVariable = session.editorContext() != null && session.editorContext().pending();
      String note = sql ? WorksheetDraftTargets.sqlWriteNote(target)
         : WorksheetDraftTargets.variableWriteNote(target, pendingVariable,
                                                   prepared.changedEquals());

      return new ScriptWriteResult(true, true, note, null);
   }

   /**
    * The Free Form SQL gate of the {@code worksheetSqlQuery} kind (design: the permission is a
    * function of a principal, so it lives here and in {@code SheetPairingService}, not in the
    * principal-free {@link PaneScopeService#matchesGrant}). The same text for every denial.
    *
    * <p>The principal is the runtime OWNER ({@code rws.getUser()}), the real browser-session
    * principal, never the agent principal: {@code WizServiceAuthenticationFilter} tags every
    * agent/JWT principal {@code wiz=true}, which makes {@code WizDelegatingCheckPermissionStrategy}
    * bypass every permission check for it (accepted trust boundary, Redmine #76630), so a check on
    * the agent would always be true. {@code editService.resolve} has already proven that the owner
    * is the agent's user.
    */
   private void requireFreeFormSql(RuntimeWorksheet rws) throws PairingException {
      if(!sqlAllowedFor(rws)) {
         throw new PairingException(PairingException.Kind.USER_MISMATCH,
                                    SheetPairingService.FREE_FORM_SQL_DENIED);
      }
   }

   /** The single place the runtime owner is judged; no runtime or no owner is denied. */
   private boolean sqlAllowedFor(RuntimeWorksheet rws) {
      return rws != null && freeFormSqlAllowed(rws.getUser());
   }

   /**
    * Overridable seam: whether {@code user} holds the Free Form SQL permission. Production fails
    * closed; a test injects allow/deny without a security engine.
    */
   boolean freeFormSqlAllowed(Principal user) {
      return SheetPairingService.isFreeFormSqlAllowed(user);
   }

   /** Overridable seam: the script engine is not initialised in unit tests. */
   String syntaxProblem(String text) {
      return DraftText.jsSyntaxProblem(text);
   }

   /** The return data types the formula dialog's Return Data Type select offers. */
   private static final Set<String> RETURN_TYPES = new LinkedHashSet<>(List.of(
      "string", "boolean", "float", "double", "character", "byte", "short", "integer", "long",
      "timeInstant", "date", "time"));

   /**
    * Pushes a SQL/Script switch and/or return data type (and optionally text) into the user's open
    * formula dialog as a draft. The worksheet is never touched; the user's OK applies it.
    */
   private ScriptWriteResult pushModeDraft(JoinSession session, Principal agent,
                                           ScriptTarget target, String text, Boolean sql,
                                           String returnType)
      throws Exception
   {
      boolean expression = target.kind() == ScriptTarget.Kind.WORKSHEET_EXPRESSION;

      if(!expression && target.kind() != ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE) {
         throw new PairingException(
            PairingException.Kind.INVALID_ARGUMENT,
            "'sql' (SQL/Script mode) and 'type' (return type) can only be set on a " +
            "worksheetExpression or worksheetConditionValue target, not on '" +
            target.kind().wireName() + "'.");
      }

      if(returnType != null && !expression) {
         throw new PairingException(
            PairingException.Kind.INVALID_ARGUMENT,
            "'type' (return type) is not available on a worksheetConditionValue target: a " +
            "condition value has no return type, only the SQL/Script mode ('sql').");
      }

      String canonicalType = null;

      if(returnType != null) {
         canonicalType = RETURN_TYPES.stream()
            .filter(t -> t.equalsIgnoreCase(returnType.trim())).findFirst().orElse(null);

         if(canonicalType == null) {
            throw new PairingException(
               PairingException.Kind.INVALID_ARGUMENT,
               "Unknown return type '" + returnType + "'. Expected one of " +
               String.join(", ", RETURN_TYPES) + ".");
         }
      }

      RuntimeWorksheet rws = editService.resolve(session.sessionToken(), agent);

      if(rws == null) {
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
                                    "Runtime not found or expired: " + session.runtimeId());
      }

      stampSocketSession(rws, session);
      boolean sent = broadcast.pushScriptDraft(rws, session.runtimeId(), agent,
                                               target.kind().wireName(), target.assemblyName(),
                                               target.name(), text, sql, canonicalType);

      if(!sent) {
         throw new PairingException(
            "The formula dialog for '" + target.name() + "' on '" + target.assemblyName() +
            "' is not reachable (closed or disconnected), so nothing was changed. Ask the user " +
            "to reopen it and click Connect Agent.");
      }

      List<String> parts = new ArrayList<>();

      if(sql != null) {
         parts.add("mode " + (sql ? "SQL" : "Script"));
      }

      if(canonicalType != null) {
         parts.add("return type " + canonicalType);
      }

      if(text != null) {
         parts.add("text");
      }

      return new ScriptWriteResult(
         true, true,
         "Pushed " + String.join(" and ", parts) + " to the open formula dialog for '" +
         target.name() + "' on '" + target.assemblyName() + "' as a draft. Nothing is applied " +
         "to the worksheet until the user clicks OK (Cancel discards it), and the server cannot " +
         "see whether the dialog showed it: if the user had already changed that setting, the " +
         "draft waits behind the dialog's reload prompt instead. Do not retry or read back to " +
         "verify.",
         null);
   }

   private static boolean isPendingExpression(JoinSession session, ScriptTarget target) {
      EditorContext grant = session.editorContext();

      return target.kind() == ScriptTarget.Kind.WORKSHEET_EXPRESSION && grant != null &&
         grant.pending() &&
         ScriptTarget.Kind.WORKSHEET_EXPRESSION.wireName().equals(grant.kind());
   }

   /**
    * The pending session's write: validate, then push {@code text} into the open Create
    * Expression dialog. The worksheet is never touched, so Cancel leaves it unchanged.
    */
   private ScriptWriteResult pushPendingDraft(JoinSession session, Principal agent,
                                              ScriptTarget target, String text)
      throws Exception
   {
      if(text == null) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
                                    "text is required.");
      }

      RuntimeWorksheet rws = editService.resolve(session.sessionToken(), agent);

      if(rws == null) {
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
                                    "Runtime not found or expired: " + session.runtimeId());
      }

      stampSocketSession(rws, session);
      boolean sent = broadcast.pushScriptRefresh(rws, session.runtimeId(), agent,
                                                 target.kind().wireName(), target.assemblyName(),
                                                 target.name(), text);

      if(!sent) {
         throw new PairingException(
            "The Create Expression dialog for '" + target.name() + "' on '" +
            target.assemblyName() + "' is not reachable (closed or disconnected), so nothing " +
            "was written. Ask the user to reopen Create Expression and click Connect Agent.");
      }

      return new ScriptWriteResult(
         true, true,
         "Pushed to the open Create Expression dialog for the NEW column '" + target.name() +
         "' on '" + target.assemblyName() + "' as a draft. Nothing exists on the worksheet until " +
         "the user clicks OK (Cancel discards the draft), and the server cannot see whether the " +
         "dialog showed it: if the user had already typed, the draft waits behind the dialog's " +
         "reload prompt instead. Do not retry or read back to verify; after OK, " +
         "read_worksheet_model shows the column.",
         draftSyntaxWarning(target.name(), text));
   }

   /**
    * A JavaScript syntax warning for the draft, or null. Only a warning: the dialog also holds
    * the SQL/JavaScript choice, which the server cannot see, and valid SQL (a CASE expression)
    * does not parse as JavaScript.
    */
   private static String draftSyntaxWarning(String name, String text) {
      if(text.isBlank()) {
         return null;
      }

      try {
         ScriptEnv env = ScriptEnvRepository.getScriptEnv();

         if(env != null) {
            env.checkFunction(name, ExpressionRef.getSQLExpression(false, text));
         }

         return null;
      }
      catch(Exception ex) {
         return "The draft does not parse as a JavaScript expression (" + ex.getMessage() +
            "). Ignore this if the expression is SQL; otherwise fix it before the user clicks OK.";
      }
   }

   /** Same stamping as {@code WorksheetEditService.applySocketSession}, for a path that skips it. */
   private static void stampSocketSession(RuntimeWorksheet rws, JoinSession session) {
      if(session.socketSessionId() != null && rws.getSocketSessionId() == null) {
         rws.setSocketSessionId(session.socketSessionId());
      }

      if(rws.getSocketUserName() == null && session.socketUserName() != null) {
         rws.setSocketUserName(session.socketUserName());
      }
   }

   // ---------------------------------------------------------------------------
   // Discovery (G2 Task 8b) -- targets/read, the companions write() already had
   // ---------------------------------------------------------------------------

   /**
    * Enumerates every worksheetExpression/worksheetCondition target on {@code rws}, scoped to
    * {@code session}'s own grant.
    *
    * <p>Mirrors {@code ScriptReadService.list(RuntimeViewsheet, JoinSession)}: a whole-sheet
    * session ({@code session} is {@code null} or carries no {@link JoinSession#editorContext()})
    * sees the full enumeration -- discovery only, since {@link #write}/{@link #read} still refuse
    * it per-target via {@link PaneScopeService}, exactly as a whole-sheet viewsheet session can
    * see every {@code calcField} in {@code list_script_targets} without being able to write one.
    * A pane-scoped session sees only the target(s) {@link PaneScopeService#matchesGrant} lets it
    * act on.
    *
    * <p>One target per expression column found (any table), and one target per FIELD carrying an
    * existing pre-condition (any filterable table) -- not one per possible column, since
    * {@code editCondition} adding a condition to a field with none is legitimate but a "every
    * column on every table is a target" enumeration would explode into a list nobody asked for.
    */
   public List<ScriptTargetInfo> list(RuntimeWorksheet rws, JoinSession session) {
      EditorContext draftGrant = session == null ? null : session.editorContext();

      if(draftGrant != null && (EditorContext.WORKSHEET_VARIABLE_DEFAULT.equals(draftGrant.kind()) ||
                                EditorContext.WORKSHEET_SQL_QUERY.equals(draftGrant.kind())))
      {
         // The value is the user's open dialog draft, so no enumerated target can match it: the
         // table enumeration is skipped and the one synthetic target comes from the grant. A
         // session whose Free Form SQL permission was revoked after mint lists nothing (a mint
         // would already have been refused).
         if(EditorContext.WORKSHEET_SQL_QUERY.equals(draftGrant.kind()) && !sqlAllowedFor(rws)) {
            return List.of();
         }

         ScriptTargetInfo draft = WorksheetDraftTargets.targetInfo(draftGrant);
         return draft == null ? List.of() : List.of(draft);
      }

      List<ScriptTargetInfo> all = new ArrayList<>();
      Worksheet ws = rws == null ? null : rws.getWorksheet();

      if(ws != null) {
         for(Assembly a : ws.getAssemblies()) {
            if(a instanceof TableAssembly t) {
               collectExpressionTargets(t, all);
               collectConditionTargets(t, all);
            }
         }
      }

      if(session == null || session.editorContext() == null) {
         return all;
      }

      EditorContext grant = session.editorContext();

      if(grant.pending() &&
         ScriptTarget.Kind.WORKSHEET_EXPRESSION.wireName().equals(grant.kind()))
      {
         return pendingTargets(grant);
      }

      return all.stream()
         .filter(info -> matchesGrant(grant, info))
         .toList();
   }

   /**
    * The single synthetic target of a pending (Create Expression) session. The column does not
    * exist yet, so no enumerated target matches the grant and a listing would otherwise be empty
    * and read as "nothing to write". Any real column that later takes the same name is
    * deliberately not listed: a pending session never reaches it.
    */
   private static List<ScriptTargetInfo> pendingTargets(EditorContext grant) {
      String table = grant.table() != null && !grant.table().isBlank()
         ? grant.table() : grant.assembly();

      ScriptTarget target;

      try {
         target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_EXPRESSION, table, grant.name());
      }
      catch(PairingException ex) {
         return List.of();
      }

      return List.of(new ScriptTargetInfo(
         target.id(), ScriptTarget.Kind.WORKSHEET_EXPRESSION.wireName(), table, grant.name(),
         null, null,
         "NEW worksheet expression column '" + grant.name() + "' on " + table +
         " -- not created until the user clicks OK in Create Expression; update_script pushes a " +
         "draft into that dialog",
         "when the user clicks OK in Create Expression",
         false, true,
         "worksheetExpression:" + table + ":" + grant.name(),
         "worksheet", null, null, Boolean.TRUE));
   }

   /** Decodes {@code info}'s own id back into a {@link ScriptTarget} to test it against grant. */
   private static boolean matchesGrant(EditorContext grant, ScriptTargetInfo info) {
      try {
         return PaneScopeService.matchesGrant(grant, ScriptTarget.fromId(info.id()));
      }
      catch(PairingException ex) {
         // A target whose own id fails to decode cannot be addressed anyway; exclude it from a
         // scoped listing rather than let a malformed id leak past the filter.
         return false;
      }
   }

   private static void collectExpressionTargets(TableAssembly t, List<ScriptTargetInfo> out) {
      ColumnSelection cs = t.getColumnSelection(false);

      for(int i = 0; i < cs.getAttributeCount(); i++) {
         DataRef ref = cs.getAttribute(i);

         if(!(ref instanceof ColumnRef cr) || !(cr.getDataRef() instanceof ExpressionRef er)) {
            continue;
         }

         String name = er.getName() != null ? er.getName() : er.getAttribute();
         ScriptTarget target;

         try {
            target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_EXPRESSION, t.getName(), name);
         }
         catch(PairingException ex) {
            // Unreachable: t.getName() and name are both non-blank here.
            continue;
         }

         out.add(new ScriptTargetInfo(
            target.id(), ScriptTarget.Kind.WORKSHEET_EXPRESSION.wireName(), t.getName(), name,
            cr.isSQL(), null,
            "Worksheet expression column '" + name + "' on " + t.getName(),
            "each time " + t.getName() + " is queried",
            true,                            // an expression column always has a body (may be "")
            true,                            // no per-column enable flag exists
            "worksheetExpression:" + t.getName() + ":" + name,
            "worksheet", null,              // no legacy delimited form
            null));                          // expression: calc fields only
      }
   }

   private static void collectConditionTargets(TableAssembly t, List<ScriptTargetInfo> out) {
      ConditionListWrapper wrapper = t.getPreConditionList();

      if(wrapper == null || wrapper.isEmpty()) {
         return;
      }

      ConditionList cl = wrapper.getConditionList();
      Set<String> seen = new LinkedHashSet<>();

      for(int i = 0; i < cl.getSize(); i++) {
         HierarchyItem hi = cl.getItem(i);

         if(!(hi instanceof ConditionItem ci)) {
            continue;
         }

         DataRef attr = ci.getAttribute();
         String name = attr.getAttribute() != null && !attr.getAttribute().isEmpty()
            ? attr.getAttribute() : attr.getName();

         if(name == null || !seen.add(name)) {
            continue; // one target per field, even when several ANDed conditions share it
         }

         ScriptTarget target;

         try {
            target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION, t.getName(), name);
         }
         catch(PairingException ex) {
            continue; // unreachable: t.getName() and name are both non-blank here
         }

         out.add(new ScriptTargetInfo(
            target.id(), ScriptTarget.Kind.WORKSHEET_CONDITION.wireName(), t.getName(), name,
            null, null,
            "Worksheet condition on '" + t.getName() + "." + name + "'",
            "each time " + t.getName() + " is queried",
            true, true,
            "worksheetCondition:" + t.getName() + ":" + name,
            "worksheet", null, null));
      }
   }

   /**
    * Reads the current text of {@code target} -- the read-side companion to {@link #write},
    * enforcing the same three gates (served kind, worksheet session, pane scope) since a read of
    * an expression-level location leaks the same identity a write would.
    */
   public ScriptInfo read(JoinSession session, Principal agent, ScriptTarget target)
      throws PairingException
   {
      requireServedKind(target);
      requireWorksheetSession(session);
      requirePaneScope(session, target);

      if(target.kind().isDraftOnly()) {
         return readDraft(session, agent, target);
      }

      if(isPendingExpression(session, target)) {
         return new ScriptInfo(
            target.toString(), "", true, Boolean.TRUE,
            "NEW expression column '" + target.name() + "' on '" + target.assemblyName() +
            "': it does not exist until the user clicks OK in Create Expression, so there is no " +
            "text to read. The draft lives only in the user's open dialog and the server cannot " +
            "see it. The empty text is NOT an empty expression and NOT a failed write.");
      }

      RuntimeWorksheet rws = editService.resolve(session.sessionToken(), agent);
      Worksheet ws = rws == null ? null : rws.getWorksheet();
      Assembly a = ws == null ? null : ws.getAssembly(target.assemblyName());

      if(!(a instanceof TableAssembly t)) {
         throw new PairingException("Table not found in worksheet: " + target.assemblyName());
      }

      return switch(target.kind()) {
         case WORKSHEET_EXPRESSION -> readExpression(t, target);
         case WORKSHEET_CONDITION -> readCondition(t, target);
         case WORKSHEET_CONDITION_VALUE -> readConditionValue(t, target);
         // Unreachable: requireServedKind above already refused every other Kind.
         default -> throw new PairingException(
            "'" + target.kind().wireName() + "' is not servable by WorksheetScriptService.");
      };
   }

   /**
    * The read of a draft-only kind, answered BEFORE any table lookup (a variable is not a table).
    * A variable default has nothing on the server to read: an empty pending draft. A query table's
    * SQL is read from the worksheet when the table exists (the same text the shipped
    * {@code get_query_plan} returns) and is empty for a query that does not exist yet. The Free
    * Form SQL gate runs first and is stricter than {@code get_query_plan}, which has no check.
    */
   private ScriptInfo readDraft(JoinSession session, Principal agent, ScriptTarget target)
      throws PairingException
   {
      boolean pending = session.editorContext() != null && session.editorContext().pending();

      if(target.kind() == ScriptTarget.Kind.WORKSHEET_VARIABLE_DEFAULT) {
         return WorksheetDraftTargets.readVariable(target, pending);
      }

      // Resolved first so the gate can judge the runtime OWNER (see requireFreeFormSql); the
      // worksheet itself is not looked at before the gate.
      RuntimeWorksheet rws = editService.resolve(session.sessionToken(), agent);

      if(rws == null) {
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
                                    "Runtime not found or expired: " + session.runtimeId());
      }

      requireFreeFormSql(rws);

      if(pending) {
         return WorksheetDraftTargets.readPendingSql(target);
      }

      Worksheet ws = rws.getWorksheet();
      Assembly a = ws == null ? null : ws.getAssembly(target.assemblyName());

      if(!(a instanceof SQLBoundTableAssembly sqlTable)) {
         throw new PairingException(
            "Not a SQL-bound table: " + target.assemblyName() + ". Open the Database Query " +
            "dialog of a SQL query table and click Connect to Claude there.");
      }

      String sql = "";

      if(sqlTable.getInfo() instanceof SQLBoundTableAssemblyInfo info &&
         info.getQuery() != null && info.getQuery().getSQLDefinition() != null)
      {
         String applied = info.getQuery().getSQLDefinition().getSQLString();
         sql = applied == null ? "" : applied;
      }

      return WorksheetDraftTargets.readAppliedSql(target, sql);
   }

   private static ScriptInfo readExpression(TableAssembly t, ScriptTarget target)
      throws PairingException
   {
      ColumnSelection cs = t.getColumnSelection(false);

      for(int i = 0; i < cs.getAttributeCount(); i++) {
         DataRef ref = cs.getAttribute(i);

         if(ref instanceof ColumnRef cr && cr.getDataRef() instanceof ExpressionRef er) {
            if(target.name().equals(er.getName()) || target.name().equals(er.getAttribute())) {
               String text = er.getExpression();
               return new ScriptInfo(target.toString(), text == null ? "" : text, true);
            }
         }
      }

      throw new PairingException(
         "No expression column '" + target.name() + "' exists on '" + target.assemblyName() +
         "'.");
   }

   private static ScriptInfo readCondition(TableAssembly t, ScriptTarget target) {
      Condition c = findCondition(t, target.name());

      // No condition set on this field yet -- not an error; editCondition() can add one.
      return c == null
         ? new ScriptInfo(target.toString(), "", true)
         : new ScriptInfo(target.toString(), formatCondition(c), true);
   }

   /**
    * The read-side companion to {@link #conditionValueEditRequest}: the existing condition's
    * VALUE alone, with no operator prefix -- e.g. {@code "0"}, never {@code "> 0"} -- matching
    * what {@code ExpressionEditor} actually displays and edits. Refuses for the same operators
    * {@link #conditionValueEditRequest} refuses, so a read never advertises a value slot the
    * write side would then reject.
    */
   private static ScriptInfo readConditionValue(TableAssembly t, ScriptTarget target)
      throws PairingException
   {
      Condition c = findCondition(t, target.name());

      if(c == null) {
         // Bug #81557: no condition exists yet, so the dialog's value is a draft only the user's
         // browser holds. Same shape as a pending Create Expression read.
         return new ScriptInfo(
            target.toString(), "", true, Boolean.TRUE,
            "NO condition exists yet on '" + t.getName() + "." + target.name() + "': the value " +
            "lives only in the user's open dialog until they click OK, so there is no text to " +
            "read. The empty text is NOT an empty expression. Create the condition first with " +
            "edit_condition; this pane may then edit its single value.", null);
      }

      requireSingleValueOperator(c, target);
      Object v = c.getValueCount() > 0 ? c.getValue(0) : null;
      // Bug #81556: an Expression value reads back as its own text, what the dialog shows, not the
      // display string "Expression[Javascript:...]". Bug #81557: and says which kind it is, the
      // dialog's Script/SQL switch.
      if(v instanceof ExpressionValue ev) {
         String type = ExpressionValue.SQL.equals(ev.getType()) ? "sql" : "script";
         return new ScriptInfo(target.toString(), String.valueOf(ev.getExpression()), true, null,
                               null, type);
      }

      return new ScriptInfo(target.toString(), v == null ? "" : String.valueOf(v), true, null, null,
                            "literal");
   }

   /** The existing {@link Condition} on {@code field}, or {@code null} if none is set yet. */
   private static Condition findCondition(TableAssembly t, String field) {
      ConditionListWrapper wrapper = t.getPreConditionList();

      if(wrapper == null || wrapper.isEmpty()) {
         return null;
      }

      ConditionList cl = wrapper.getConditionList();

      for(int i = 0; i < cl.getSize(); i++) {
         HierarchyItem hi = cl.getItem(i);

         if(hi instanceof ConditionItem ci) {
            DataRef attr = ci.getAttribute();

            if(field.equals(attr.getAttribute()) || field.equals(attr.getName())) {
               return (Condition) ci.getXCondition();
            }
         }
      }

      return null;
   }

   /**
    * The inverse of {@link #parseConditionText}: renders a {@link Condition} back into the same
    * free-text vocabulary a caller would write, e.g. {@code "> 0"}, {@code "BETWEEN 1 AND 10"},
    * {@code "ONE_OF a,b,c"}, or {@code "NULL"}, so a round-trip read/write sees the same grammar.
    */
   private static String formatCondition(Condition c) {
      List<String> values = new ArrayList<>();

      for(int i = 0; i < c.getValueCount(); i++) {
         Object v = c.getValue(i);
         values.add(v == null ? "" : String.valueOf(v));
      }

      String first = values.isEmpty() ? "" : values.get(0);
      String symbol = operatorSymbol(c);

      return switch(c.getOperation()) {
         case XCondition.NULL -> symbol; // no value: "NULL"/"NOT_NULL" alone
         case XCondition.BETWEEN -> symbol + " " + first + " AND " +
            (values.size() > 1 ? values.get(1) : "");
         case XCondition.ONE_OF -> symbol + " " + String.join(",", values);
         default -> symbol + " " + first; // every single-value operator, incl. the EQUAL_TO fallback
      };
   }

   /**
    * The bare operator token {@link #CONDITION_OPERATORS} recognizes for {@code c}'s operation --
    * negation and the equal-inclusive flag folded in exactly as {@code editCondition} itself
    * interprets them (e.g. {@code LESS_THAN} + {@code isEqual()} -> {@code "<="}), with no value
    * appended. Shared by {@link #formatCondition}, which appends the value(s) in its own
    * operator-specific shape, and {@link #requireSingleValueOperator}/
    * {@link #conditionValueEditRequest}, which only need to name or preserve the operator.
    */
   private static String operatorSymbol(Condition c) {
      boolean negated = c.isNegated();

      return switch(c.getOperation()) {
         case XCondition.NULL -> negated ? "NOT_NULL" : "NULL";
         case XCondition.BETWEEN -> "BETWEEN";
         case XCondition.ONE_OF -> negated ? "NOT_ONE_OF" : "ONE_OF";
         case XCondition.STARTING_WITH -> "STARTING_WITH";
         case XCondition.CONTAINS -> "CONTAINS";
         case XCondition.LIKE -> "LIKE";
         case XCondition.LESS_THAN -> c.isEqual() ? "<=" : "<";
         case XCondition.GREATER_THAN -> c.isEqual() ? ">=" : ">";
         default -> negated ? "!=" : "="; // XCondition.EQUAL_TO and any other fallback
      };
   }

   private static final Set<ScriptTarget.Kind> SERVED_KINDS = EnumSet.of(
      ScriptTarget.Kind.WORKSHEET_EXPRESSION, ScriptTarget.Kind.WORKSHEET_CONDITION,
      ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE, ScriptTarget.Kind.WORKSHEET_VARIABLE_DEFAULT,
      ScriptTarget.Kind.WORKSHEET_SQL_QUERY);

   private static void requireServedKind(ScriptTarget target) throws PairingException {
      ScriptTarget.Kind kind = target.kind();

      if(!SERVED_KINDS.contains(kind)) {
         throw new PairingException(
            "WorksheetScriptService only serves worksheetExpression/worksheetCondition/" +
            "worksheetConditionValue/worksheetVariableDefault/worksheetSqlQuery, not '" +
            kind.wireName() + "'.");
      }
   }

   /**
    * A worksheetExpression/worksheetCondition target only makes sense against a worksheet
    * runtime -- their table+field addressing has no viewsheet meaning. Guards against a session
    * minted for the wrong sheet type ever reaching {@link WorksheetAgentController#editOp}.
    */
   private static void requireWorksheetSession(JoinSession session) throws PairingException {
      if(session == null || session.sheetType() != SheetType.WORKSHEET) {
         throw new PairingException(
            "worksheetExpression/worksheetCondition/worksheetConditionValue/" +
            "worksheetVariableDefault/worksheetSqlQuery require a session " +
            "joined to a worksheet runtime, not " +
            (session == null ? "no session" : session.sheetType()) + ".");
      }
   }

   /**
    * Reads the strict posture fresh from {@code SreeEnv} on every call (never cached), mirroring
    * {@code ViewsheetAgentController#requirePaneScope} — an administrator flipping
    * {@code wiz.agent.script.require.script.pane} takes effect immediately.
    */
   private void requirePaneScope(JoinSession session, ScriptTarget target) throws PairingException {
      boolean strict = SreeEnv.getBooleanProperty(PaneScopeService.STRICT_FLAG);
      new PaneScopeService(strict).check(session, target);
   }

   private static void rejectExtras(Map<String, Object> extras) throws PairingException {
      if(extras != null && !extras.isEmpty()) {
         throw new PairingException(
            "Only the expression/condition text is writable through this pane-scoped session (" +
            String.join(", ", extras.keySet()) + " may not be changed here). Use " +
            "worksheet-chat's edit_expression/edit_condition tools directly for type, sql, or " +
            "other structural changes.");
      }
   }

   // ---------------------------------------------------------------------------
   // worksheetExpression
   // ---------------------------------------------------------------------------

   private EditRequest expressionEditRequest(JoinSession session, Principal agent,
                                             ScriptTarget target, String text)
      throws PairingException
   {
      String table = target.assemblyName();
      String name = target.name();
      Boolean currentSql = currentSqlFlag(session, agent, table, name);

      if(currentSql == null) {
         throw new PairingException(
            "No expression column '" + name + "' exists on '" + table + "' yet. This " +
            "pane-scoped session may only edit an EXISTING expression's text; use " +
            "worksheet-chat's add_expression_column to create one first.");
      }

      refuseHiddenPreGroupingColumn(resolveTable(session, agent, table), table, name);

      return new EditRequest(
         "edit_expression",   // op
         table,                // table
         null,                 // column
         name,                 // name
         null,                 // type -- null means "leave unchanged" (WorksheetMutationSupport)
         null,                 // newName
         null,                 // field
         null,                 // operation
         null,                 // values
         null,                 // direction
         null,                 // groups
         null,                 // aggregates
         text,                 // expression -- the only field this pane may change
         currentSql,           // sql -- preserved from the existing column, never caller-supplied
         null, null, null, null, null,   // leftTable, leftKey, rightTable, rightKey, joinType
         null, null, null, null,         // visible, tables, source, concatType
         null, null, null, null, null,   // conditions, ranking, headerColumns, dateOption, boundaries
         null, null, null, null,         // datasource, schema, catalog, logicalModel
         null, null,                     // leftKeys, rightKeys
         null, null, null, null,         // row, col, value, index
         null, null, null, null,         // alias, description, maxRows, distinct
         null, null, null, null,         // columnOrder, groupMappings, groupOthers, variableValues
         null, null, null, null,         // x, y, label, defaultValue
         null, null, null,               // mode, insert, subtables
         null, null,                     // sourceTable, attribute
         null, null, null, null, null, null, null  // endpoint, parameters, lookup, lookupExpandArrays,
                                              // lookupTopLevelOnly, suffix, customLookups
      );
   }

   /**
    * A grouped table's query only outputs group keys and aggregate formulas, so an expression
    * column that is neither never reaches the output; editing it would report success while
    * the grouped result stays unchanged. Mirrors the plugin's edit_expression guard, which a
    * pane-scoped session cannot reach (the worksheet model read is whole-sheet only).
    */
   private static void refuseHiddenPreGroupingColumn(TableAssembly t, String table, String name)
      throws PairingException
   {
      AggregateInfo aggregate = t.getAggregateInfo();

      if(aggregate == null || aggregate.isEmpty() ||
         ColumnLossReport.aggregateLosesColumn(aggregate, attr -> name.equals(attr)))
      {
         return;
      }

      throw new PairingException(
         PairingException.Kind.INVALID_ARGUMENT,
         "Table '" + table + "' has a group/aggregate applied (set_group_aggregate), and a " +
         "grouped table's query only outputs columns that are a group key or an aggregate " +
         "formula -- expression column '" + name + "' is neither, so editing it would not " +
         "change the grouped output. Two ways to fix it: mirror this table first (add_mirror) " +
         "and edit the expression on the mirror instead, or, if '" + name + "' should behave " +
         "as another group key, add it to the groups list via a follow-up set_group_aggregate " +
         "call.");
   }

   /**
    * The existing column's {@code sql} flag, or {@code null} if no expression column named
    * {@code name} exists on {@code table} yet.
    *
    * <p>A read, not a write — resolves the same {@link RuntimeWorksheet}
    * {@link WorksheetEditService#resolve} already exposes for read-only callers, so this does
    * not touch the worksheet or its undo history.
    */
   private Boolean currentSqlFlag(JoinSession session, Principal agent, String table, String name)
      throws PairingException
   {
      TableAssembly t = resolveTable(session, agent, table);
      ColumnSelection cs = t.getColumnSelection(false);

      for(int i = 0; i < cs.getAttributeCount(); i++) {
         DataRef ref = cs.getAttribute(i);

         if(ref instanceof ColumnRef cr && cr.getDataRef() instanceof ExpressionRef er) {
            if(name.equals(er.getName()) || name.equals(er.getAttribute())) {
               return cr.isSQL();
            }
         }
      }

      return null;
   }

   /**
    * Resolves {@code table} against {@code session}'s runtime worksheet. Shared by every method
    * here that needs to inspect EXISTING state before writing (or instead of writing) -- never
    * caches, since each call reflects whatever the worksheet's undo history looks like right now.
    */
   private TableAssembly resolveTable(JoinSession session, Principal agent, String table)
      throws PairingException
   {
      RuntimeWorksheet rws = editService.resolve(session.sessionToken(), agent);
      Worksheet ws = rws == null ? null : rws.getWorksheet();
      Assembly a = ws == null ? null : ws.getAssembly(table);

      if(!(a instanceof TableAssembly t)) {
         throw new PairingException("Table not found in worksheet: " + table);
      }

      return t;
   }

   // ---------------------------------------------------------------------------
   // worksheetCondition
   // ---------------------------------------------------------------------------

   private static EditRequest conditionEditRequest(ScriptTarget target, String text)
      throws PairingException
   {
      ParsedCondition parsed = parseConditionText(text);

      return new EditRequest(
         "edit_condition",     // op
         target.assemblyName(), // table
         null,                  // column
         null,                  // name
         null,                  // type
         null,                  // newName
         target.name(),         // field -- the paired column; never caller-supplied
         parsed.operation(),    // operation
         parsed.values(),       // values
         null, null, null,      // direction, groups, aggregates
         null, false,           // expression, sql
         null, null, null, null, null,   // leftTable, leftKey, rightTable, rightKey, joinType
         null, null, null, null,         // visible, tables, source, concatType
         null, null, null, null, null,   // conditions, ranking, headerColumns, dateOption, boundaries
         null, null, null, null,         // datasource, schema, catalog, logicalModel
         null, null,                     // leftKeys, rightKeys
         null, null, null, null,         // row, col, value, index
         null, null, null, null,         // alias, description, maxRows, distinct
         null, null, null, null,         // columnOrder, groupMappings, groupOthers, variableValues
         null, null, null, null,         // x, y, label, defaultValue
         null, null, null,               // mode, insert, subtables
         null, null,                     // sourceTable, attribute
         null, null, null, null, null, null, null  // endpoint, parameters, lookup, lookupExpandArrays,
                                              // lookupTopLevelOnly, suffix, customLookups
      );
   }

   /**
    * The operator vocabulary {@code editCondition} accepts — exactly
    * {@code WorksheetModel.FilterModel}'s documented set, so a caller inspecting
    * {@code read_worksheet_model}'s existing conditions and one written here see the same
    * grammar.
    */
   private static final Set<String> CONDITION_OPERATORS = Set.of(
      "=", "!=", "<", "<=", ">", ">=", "BETWEEN", "ONE_OF", "NOT_ONE_OF",
      "STARTING_WITH", "CONTAINS", "LIKE", "NULL", "NOT_NULL");

   private record ParsedCondition(String operation, List<String> values) {}

   // ---------------------------------------------------------------------------
   // worksheetConditionValue
   // ---------------------------------------------------------------------------

   /**
    * The subset of {@link #CONDITION_OPERATORS} with exactly one value slot -- the only shape
    * {@link ScriptTarget.Kind#WORKSHEET_CONDITION_VALUE} may write. {@code BETWEEN} (two slots),
    * {@code ONE_OF}/{@code NOT_ONE_OF} (a list), and {@code NULL}/{@code NOT_NULL} (none) all have
    * no single "the value" this kind could mean -- see that constant's javadoc.
    */
   private static final Set<String> SINGLE_VALUE_OPERATORS = Set.of(
      "=", "!=", "<", "<=", ">", ">=", "STARTING_WITH", "CONTAINS", "LIKE");

   /**
    * Writes {@code text} as the sole value of the EXISTING condition on {@code target}, preserving
    * its operator untouched -- the whole reason this kind exists instead of routing through
    * {@link #conditionEditRequest}, which would treat {@code text} as a brand-new operator+values
    * pair and replace the condition wholesale. See {@link ScriptTarget.Kind#WORKSHEET_CONDITION_VALUE}.
    */
   private EditRequest conditionValueEditRequest(JoinSession session, Principal agent,
                                                 ScriptTarget target, String text)
      throws PairingException
   {
      String table = target.assemblyName();
      String field = target.name();
      TableAssembly t = resolveTable(session, agent, table);
      Condition current = findCondition(t, field);

      if(current == null) {
         throw new PairingException(
            "No condition exists yet on '" + table + "." + field + "'. This pane-scoped " +
            "session may only edit an EXISTING single-value condition's value; use " +
            "worksheet-chat's edit_condition to create one first.");
      }

      requireSingleValueOperator(current, target);

      // Bug #81556: the pane edits an Expression value. Keep it an Expression of the same type
      // (JavaScript/SQL) instead of storing the text as a literal.
      boolean expressionValue =
         current.getValueCount() > 0 && current.getValue(0) instanceof ExpressionValue;

      if(expressionValue &&
         ExpressionValue.JAVASCRIPT.equals(((ExpressionValue) current.getValue(0)).getType()))
      {
         String problem = syntaxProblem(text);

         if(problem != null) {
            throw new PairingException(problem);
         }
      }

      return new EditRequest(
         expressionValue ? "edit_condition_expression" : "edit_condition",   // op
         table,                     // table
         null,                      // column
         null,                      // name
         null,                      // type
         null,                      // newName
         field,                     // field -- the paired column; never caller-supplied
         operatorSymbol(current),   // operation -- preserved from the EXISTING condition
         expressionValue ? null : List.of(text), // values -- the only field this pane may change
         null, null, null,          // direction, groups, aggregates
         expressionValue ? text : null, false,   // expression (Expression value text), sql
         null, null, null, null, null,   // leftTable, leftKey, rightTable, rightKey, joinType
         null, null, null, null,         // visible, tables, source, concatType
         null, null, null, null, null,   // conditions, ranking, headerColumns, dateOption, boundaries
         null, null, null, null,         // datasource, schema, catalog, logicalModel
         null, null,                     // leftKeys, rightKeys
         null, null, null, null,         // row, col, value, index
         null, null, null, null,         // alias, description, maxRows, distinct
         null, null, null, null,         // columnOrder, groupMappings, groupOthers, variableValues
         null, null, null, null,         // x, y, label, defaultValue
         null, null, null,               // mode, insert, subtables
         null, null,                     // sourceTable, attribute
         null, null, null, null, null, null, null  // endpoint, parameters, lookup, lookupExpandArrays,
                                              // lookupTopLevelOnly, suffix, customLookups
      );
   }

   /**
    * Refuses {@code c} when its operator has no single value slot -- see
    * {@link #SINGLE_VALUE_OPERATORS}. Checked on both the read and write side, so a read never
    * advertises a value the write side would then reject, and so a write refuses even if the
    * operator changed to a multi-value one between mint time and this call.
    */
   private static void requireSingleValueOperator(Condition c, ScriptTarget target)
      throws PairingException
   {
      String symbol = operatorSymbol(c);

      if(!SINGLE_VALUE_OPERATORS.contains(symbol)) {
         throw new PairingException(
            "'" + target.assemblyName() + "." + target.name() + "' has a " + symbol + " " +
            "condition, which has no single value this pane can edit. Use worksheet-chat's " +
            "edit_condition for BETWEEN/ONE_OF/NOT_ONE_OF/NULL/NOT_NULL conditions.");
      }
   }

   /**
    * Parses a single free-text condition edit, e.g. {@code "> 0"}, {@code "BETWEEN 1 AND 10"},
    * {@code "ONE_OF a,b,c"}, or {@code "NULL"}, into the operator/values pair
    * {@code editCondition} needs.
    *
    * <p>Deliberately narrow: a compound or multi-field condition tree is out of scope for a
    * single pane's text box and is refused with a redirect to worksheet-chat's
    * {@code set_conditions}, rather than this method growing a junction grammar of its own.
    */
   private static ParsedCondition parseConditionText(String text) throws PairingException {
      if(text == null || text.isBlank()) {
         throw new PairingException(
            "worksheetCondition text is required, e.g. \"> 0\", \"BETWEEN 1 AND 10\", " +
            "\"ONE_OF a,b,c\", or \"NULL\".");
      }

      String trimmed = text.trim();
      int sp = trimmed.indexOf(' ');
      String opToken = (sp < 0 ? trimmed : trimmed.substring(0, sp)).toUpperCase();
      String rest = sp < 0 ? "" : trimmed.substring(sp + 1).trim();

      if(!CONDITION_OPERATORS.contains(opToken)) {
         throw new PairingException(
            "Unrecognized worksheetCondition operator '" + opToken + "' in \"" + text + "\". " +
            "Expected one of " + String.join(", ", CONDITION_OPERATORS.stream().sorted().toList()) +
            "; for compound or multi-field conditions, use worksheet-chat's set_conditions " +
            "instead.");
      }

      if("NULL".equals(opToken) || "NOT_NULL".equals(opToken)) {
         return new ParsedCondition(opToken, List.of());
      }

      if("BETWEEN".equals(opToken)) {
         String[] parts = rest.split("(?i)\\s+AND\\s+", 2);

         if(parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            throw new PairingException(
               "'BETWEEN' requires \"BETWEEN <a> AND <b>\": \"" + text + "\"");
         }

         return new ParsedCondition(opToken, List.of(parts[0].trim(), parts[1].trim()));
      }

      if("ONE_OF".equals(opToken) || "NOT_ONE_OF".equals(opToken)) {
         List<String> values = Arrays.stream(rest.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .toList();

         if(values.isEmpty()) {
            throw new PairingException(
               "'" + opToken + "' requires at least one value: \"" + text + "\"");
         }

         return new ParsedCondition(opToken, values);
      }

      if(rest.isBlank()) {
         throw new PairingException("'" + opToken + "' requires a value: \"" + text + "\"");
      }

      return new ParsedCondition(opToken, List.of(rest));
   }

   private final WorksheetEditService editService;
   private final WorksheetAgentController worksheetController;
   private final SheetAgentBroadcastService broadcast;
}
